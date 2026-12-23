# SmartClass – AI Timetable & Period Reminder

SmartClass is an Android application built with Kotlin, Jetpack Compose (Material 3), Room Database, DataStore, WorkManager, AlarmManager, and Firebase AI Logic (Gemini).

Upload your college timetable **once**—as an image, screenshot, PDF, Excel (`.xlsx`/`.csv`), or pasted text—review and correct the extracted periods, and save. SmartClass stores everything locally and runs automatically every day with morning schedule summaries, before-period reminders, exact-time alerts, and break notifications even when the app is closed or the phone is locked.

## Audit Fixes & Features Implemented

- **One-Time Setup & Permanent Daily Operation:**
  - First-time users follow **Splash → Onboarding → One-Time Timetable Setup → Preview & Verify → Dashboard**.
  - Returning users with a saved timetable launch directly onto the **Dashboard** showing today's schedule automatically with **Home**, **Weekly**, **Alerts**, and **Settings** tabs.
  - Added `initialSetupCompleted` persistence in DataStore plus deterministic startup loading (`isStartupReady`) so returning users never flash onboarding or re-upload screens.
  - Added explicit **Edit Timetable** button on the Dashboard and a **Replace Timetable?** confirmation dialog inside Settings.
- **Automatic Midnight Day-Switch:**
  - Added a daily `00:00:05` `TYPE_MIDNIGHT` rollover alarm plus `ACTION_DATE_CHANGED` handling in `BootAndTimeChangeReceiver`, alongside live date-change detection in `SmartClassViewModel`.
- **Temporarily Disable a Day & Restore Normal Timetable:**
  - Pause/restore any individual weekday from the **Weekly Timetable** tab, restore today right from the **Dashboard**, or tap **Restore All** inside **Settings**.
  - Both `AlarmScheduler` and `PeriodAlarmReceiver` skip paused weekdays automatically.
- **Notification Delivery & Reliability:**
  - Formatted upcoming alerts as `"SmartClass – Upcoming Class"` / `"Your <Subject> period starts in <N> minutes."` / `"Time: <start> – <end>"`, and exact-start alerts as `"SmartClass – Class Started"`.
  - Morning complete schedule (`BigTextStyle`), no-class day message (`"Enjoy your day! No classes scheduled today."`), holiday pause, and break alerts.
  - Dynamic Android 8+ notification channels honoring sound, vibration, and priority settings.
  - `MainActivity.onNewIntent` handles tapping a notification while the app is already running.
  - Deterministic `PendingIntent` registry prevents duplicate or ghost alarms; falls back to `setAndAllowWhileIdle` if Exact Alarm permission isn't granted.
- **Database, Offline & Security:**
  - Room Database stores all timetables, periods, and holidays locally with an explicit `ALL_MIGRATIONS` hook to preserve user data across future schema updates.
  - Race-free `getAllTimetablesOnce()` query on timetable deletion.
  - Gemini AI extraction runs exclusively through **Firebase AI Logic + App Check** (`gemini-4-hydrogen` with `ThinkingLevel.LOW` and transient failover to `gemini-3.5-flash-lite`) with zero hardcoded API keys.
  - Removed deprecated `MenuAnchorType` alias in favor of `ExposedDropdownMenuAnchorType`.
- **Premium Android Notification System:**
  - Upgraded to 4 grouped Android 8+ channels (**Daily Schedule**, **Upcoming Classes**, **Class Started**, **Break Reminders**) with customizable alert sound (including real system `RingtoneManager` picker), 4 vibration patterns (`Gentle`, `Standard`, `Triple Pulse`, `Off`), brand gradient large icon, notification grouping with summary, action buttons (`View Today`/`Open Class`/`Dismiss`), and swipe dismissal handling via `NotificationActionReceiver`.
  - Morning full-day schedule defaults to **8:30 AM** using `NotificationCompat.InboxStyle` populated exclusively from the user's saved Room database timetable, with `"SMARTCLASS ☀️"`, `"GOOD MORNING!"`, numbered class timings, and total count.
  - Added customizable before-period reminder timing (`5`, `10`, `15`, `20` min) with live ticking countdown header (`setUsesChronometer` + `setChronometerCountDown`), `"Upcoming Class! 📚"`, `"It's Class Time! 🚀"`, and `"Break Time! ☕"` with next-class preview.
  - Tapping any notification opens **today's complete Daily Timetable** screen directly (`EXTRA_OPEN_DAILY_VIEW`).
  - Redesigned **Notification Center** settings screen with a blue-to-purple gradient hero card, live in-app preview of all 4 alert types using real saved data, sound/vibration chips, lead-time selector, **Preview Day**, and **Test Alert** actions.
- **Image Upload & Gemini Vision Pipeline Fixes:**
  - Single-pass `ContentResolver` byte reading eliminates double-open failures on one-shot `content://` URIs from Gallery, Downloads, and Files apps, with safe `takePersistableUriPermission` handling.
  - Added magic-byte MIME verification (`JPG`/`JPEG`/`PNG`/`WEBP`), corrupt/empty/HEIC/PDF-as-image rejection, EXIF orientation correction, `OutOfMemoryError` retry decoding, and crisp resizing up to `2048 px` with controlled compression (`inlineData(imageBytes, mimeType)`).
  - Updated `UploadTimetableScreen` with safe Photo Picker → `ACTION_OPEN_DOCUMENT` fallback, dedicated **Browse Image from Files / Downloads** option, undistorted `ContentScale.Fit` preview with filename/format/dimensions/size metadata, and explicit **Change Image** / **Remove Image** controls.
  - Updated Gemini extraction prompt and added readable error handling for malformed JSON, network errors, App Check (403), payload limits (413), and truncated responses.
- **Subject Name & Classroom Number in Every Automatic Notification:**
  - Every notification—morning `InboxStyle` summary, before-period reminder, exact-start alert, and break next-class preview—now displays the actual **Subject**, **Room**, and **Time** from the Room Database, keeping `roomNumber` stored separately from subject and faculty names.
  - Added `RoomFormatUtils` normalization so empty, blank, `"null"`, or `"N/A"` rooms safely display `Room: Not assigned`, with inline editing in both timetable preview and period details.
  - Strengthened Gemini extraction instructions to preserve exact room codes (e.g., `H202`, `H204`, `LAB-01`, `C301`) without inventing rooms or confusing faculty names with classrooms.
  - Morning `InboxStyle` summaries display up to 5 period lines with subject, room, and timing plus an overflow count line linking to the full daily timetable.
- **Image & PDF Speed Optimization and Gemini Error Fixes:**
  - **Root causes fixed:** Eliminated double `content://` URI opens on PDFs (single-pass read + temp cache file for `PdfRenderer`), replaced raw 15 MB PDF uploads with fast selectable-text extraction and density-filtered scanned page rendering (up to 4 non-blank pages at `1536 px` crisp JPEG), tightened image compression (`1600 px` standard / `2048 px` panoramic, `~1.4 MB` target instead of `4–6 MB` PNG/JPEG), fixed untracked duplicate Gemini coroutine launches, and ensured explicit HTTP `401/403/429/503/400` errors are never masked as `NO_INTERNET`.
  - **Measured JVM / Robolectric optimization benchmarks (`UploadOptimizationAndErrorTest`):** `9.57 MB` camera JPG (`3600×2700`) → `865 KB` (`1600×1200`) in `975 ms`; `15.76 MB` PNG screenshot (`1440×2800`) → `1.07 MB` JPEG in `410 ms`; `8 KB` JPG passthrough in `22 ms`; compressed `FlateDecode` PDF text extraction in `2 ms`.
  - **7-stage processing UI & smart errors:** Real stage-by-stage checklist (Reading → Preparing → Sending → Analyzing → Extracting → Validating → Completed) with zero fake percentages, slow-network note after `10 s`, working **Cancel** button, bounded failover (`gemini-4-hydrogen` LOW → `gemini-3.5-flash-lite` MINIMAL + 1 exponential-backoff retry for transient blips), and **Retry** shown only for retryable errors (`AUTH_FAILED`, `UNSUPPORTED_DOCUMENT`, `FILE_TOO_LARGE`, `INVALID_REQUEST`, and `UNRECOGNIZED_TIMETABLE` never loop on "Try again").
  - **Security:** All Gemini requests continue using **Firebase AI Logic + App Check** with zero API keys stored in the APK.
- **Notification Timing, Deduplication & Live PDF Page Progress Fixes:**
  - **Root causes fixed:** `PeriodAlarmReceiver` previously fired/re-armed stale alarms without checking active timetable ID, weekday, invalid times, or `minutesOfDay`, and `editor.clear()` at `> 60` keys could wipe today's dedupe guard; `AlarmScheduler` used async `.apply()` on the alarm registry and blindly re-registered identical alarms on restarts/periodic syncs.
  - **Fixes:** Added strict active-timetable, weekday, valid-range, and exact-minute verification before firing or re-arming any alarm; date-aware pruning of only prior-day dedupe keys with synchronous `.commit()`; SHA-256 schedule fingerprinting (`rescheduleAll(force = false)`) with persistent alarm metadata to prevent duplicate rescheduling; explicit `cancelPeriodAlarms(existingId)` before editing existing periods; and live PDF page-by-page inspection/rendering progress on the upload screen.

## Installation & Setup

1. Open the project in Android Studio (AGP 9.1+, `minSdk = 24`, `targetSdk = 37`).
2. Firebase AI Logic is pre-configured via `app/google-services.json` and `app/src/main/res/values/firebase_applet_config.xml` — no `GEMINI_API_KEY` is needed.
3. Build and run the debug APK on an Android device/emulator:
   ```bash
   ./gradlew :app:assembleDebug
   ```
4. On first launch on Android 13+, grant the **Notifications** permission. On Android 12+, optionally grant **Exact Alarms** and set battery usage to **Unrestricted** in **Alerts / Settings** for minute-accurate locked-screen delivery.

## Automated Test Report (Executed via `./gradlew :app:testDebugUnitTest`)

Tests run on JVM with **Robolectric 4.16.1** (`@Config(sdk = [36])`).

| Area / Test Case | Result | Notes |
| --- | --- | --- |
| Time parsing & missing-time rejection (no invented timings) | **PASS** | Verified 12h, 24h, AM/PM, dots, empty/invalid → `null`, countdown formatting |
| Draft validation (missing time, duplicates, overlaps) | **PASS** | `ScheduleValidator` accurately flags blocking & warning issues |
| Room CRUD, holidays, multi-version & delete persistence | **PASS** | Verified save, read by day, update, delete, holiday add/remove, timetable delete |
| DataStore preferences (setup flag, theme, morning time, paused days) | **PASS** | Verified persistence & `restoreAllDisabledDays()` |
| Morning, no-class, before-period, start & break notifications | **PASS** | Verified all 5 real `Notification` objects posted with premium titles |
| Alarm scheduling (midnight, morning, period, break, paused days, disable all) | **PASS** | Verified 13 alarms → 10 when Friday paused → 0 when disabled, unique request codes |
| Denied `POST_NOTIFICATIONS` permission graceful skip | **PASS** | Verified `showTestNotification` returns `false` without crashing |
| Reboot / date / time / timezone / package-replaced receiver | **PASS** | Verified `BootAndTimeChangeReceiver.onReceive` across all 5 actions |
| Premium channels, InboxStyle morning summary, actions, dismiss, sound/vibration prefs, dedupe & edits | **PASS** | `PremiumNotificationAuditTest` (8/8 passed): 8:30 AM default, 4 grouped channels, all 5 Monday classes & no Tuesday leak, live tap `PendingIntent`, `ACTION_DISMISS`, DataStore sound/vibration/lead-time persistence, no duplicate 10-min alarm |
| Image upload validation, MIME sniffing, resize, JSON parse & Room save | **PASS** | `ImageUploadAuditTest` (11/11 passed): JPG/PNG/WEBP sniffing, octet-stream downloads, `3200×2400` → `≤2048 px` resize, empty/corrupt rejection, URI read & missing file, JSON fence/malformed/missing-time handling, Room save |
| Subject, room number & timing in notifications, missing-room fallback & Gemini room extraction | **PASS** | `RoomNumberNotificationTest` (4/4 passed): `RoomFormatUtils` normalization, `H202`/`H204`/`LAB-01`/`C301` extraction & separation, `Room: Not assigned` fallback, 7-period morning overflow, room edits, delete/cancel alarms, `BOOT_COMPLETED` |
| Image/PDF optimization, FlateDecode text PDF, error classification, retry rules & Room persistence | **PASS** | `UploadOptimizationAndErrorTest` (5/5 passed): small/large/panoramic JPG, large PNG (`15.76 MB → 1.07 MB`), RIFF/WEBP sniffing, `FlateDecode` PDF (`2 ms`), corrupt/HEIC/empty rejection, `401/403/400/413` non-retryable vs `429/503/timeout` retryable, 7 stages, Room persistence |
| Alarm fingerprint dedupe, stale/inactive suppression, safe key pruning & reboot sync | **PASS** | `NotificationReliabilityFixTest` (3/3 passed): SHA-256 dedupe, exact 8:30 AM / 5-min / start metadata, invalid/disabled period exclusion, stale time/morning rejection, inactive timetable suppression, 70 prior-day key pruning without losing today's dedupe key, `BOOT_COMPLETED` reschedule |

### Not Executable in This Cloud Environment (Physical Device Verification Required)
- Audible custom ringtone playback, physical vibration motor feel, and visual shade rendering on OEM skins (Android 7–16).
- Interactive system Gallery / Photo Picker / Files / Downloads UI selection on a physical device or emulator.
- Live Gemini AI extraction on a real camera photo, screenshot, PDF, or `.xlsx` upload (requires live network + Firebase App Check attestation on device/emulator).
- Actual locked-screen / Doze / killed-app alarm firing delay and full device reboot (`BOOT_COMPLETED`) timing on physical hardware.
- Interactive Compose screen rendering and TalkBack inspection on the streaming emulator.
