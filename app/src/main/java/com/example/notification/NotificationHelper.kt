package com.example.notification

import android.app.NotificationChannel
import android.app.NotificationChannelGroup
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.example.MainActivity
import com.example.R
import com.example.data.local.NotificationSoundMode
import com.example.data.local.UserPreferences
import com.example.data.local.VibrationPattern
import com.example.data.model.DayOfWeekType
import com.example.data.model.PeriodEntity
import com.example.data.model.TimeFormatUtils
import java.util.Calendar

private const val TAG = "NotificationHelper"

object NotificationHelper {
    private const val CHANNEL_GROUP_ID = "smartclass_group"
    private const val CHANNEL_GROUP_NAME = "SmartClass Reminders"
    private const val CHANNEL_PREFIX = "smartclass_v2"
    private const val GROUP_KEY_SMARTCLASS = "com.example.smartclass.REMINDERS"

    const val EXTRA_OPEN_DAY = "extra_open_day"
    const val EXTRA_OPEN_DAILY_VIEW = "extra_open_daily_view"

    const val CATEGORY_DAILY = "daily_schedule"
    const val CATEGORY_UPCOMING = "upcoming_classes"
    const val CATEGORY_STARTED = "class_started"
    const val CATEGORY_BREAK = "break_reminders"

    const val NOTIFICATION_ID_SUMMARY = 900_000
    const val NOTIFICATION_ID_TEST = 999_999

    // Brand accent palette for notification icon tint & action highlights
    private const val COLOR_DAILY = 0xFF4F46E5.toInt()     // Indigo-Violet
    private const val COLOR_UPCOMING = 0xFF2B46E5.toInt()  // Cobalt Blue
    private const val COLOR_STARTED = 0xFF7C3AED.toInt()   // Royal Purple
    private const val COLOR_BREAK = 0xFFD97706.toInt()     // Warm Amber

    @Volatile
    private var cachedBrandIcon: Bitmap? = null

    internal fun resolveChannelId(category: String, prefs: UserPreferences): String {
        val pri = if (category == CATEGORY_BREAK) "df" else if (prefs.highPriorityEnabled || category == CATEGORY_DAILY) "hi" else "df"
        val soundKey = when (prefs.soundMode) {
            NotificationSoundMode.CUSTOM -> "cust_${prefs.customSoundUri.hashCode()}"
            else -> prefs.soundMode.name.lowercase()
        }
        val vibKey = prefs.vibrationPattern.name.lowercase()
        return "${CHANNEL_PREFIX}_${category}_${pri}_${soundKey}_${vibKey}"
    }

    internal fun resolveSoundUri(prefs: UserPreferences): Uri? {
        if (!prefs.soundEnabled || prefs.soundMode == NotificationSoundMode.SILENT) return null
        return when (prefs.soundMode) {
            NotificationSoundMode.DEFAULT -> RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            NotificationSoundMode.ALARM -> RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            NotificationSoundMode.RINGTONE -> RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            NotificationSoundMode.CUSTOM -> prefs.customSoundUri.takeIf { it.isNotBlank() }?.let {
                runCatching { Uri.parse(it) }.getOrNull()
            } ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            NotificationSoundMode.SILENT -> null
        }
    }

    fun ensureChannels(context: Context, prefs: UserPreferences) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return

        manager.createNotificationChannelGroup(
            NotificationChannelGroup(CHANNEL_GROUP_ID, CHANNEL_GROUP_NAME)
        )

        val soundUri = resolveSoundUri(prefs)
        val vibPattern = prefs.vibrationPattern

        val dailyId = resolveChannelId(CATEGORY_DAILY, prefs)
        val upcomingId = resolveChannelId(CATEGORY_UPCOMING, prefs)
        val startedId = resolveChannelId(CATEGORY_STARTED, prefs)
        val breakId = resolveChannelId(CATEGORY_BREAK, prefs)

        val activeIds = setOf(dailyId, upcomingId, startedId, breakId)

        // Remove obsolete older channels so OS notification settings remain tidy
        runCatching {
            manager.notificationChannels
                .filter { ch ->
                    (ch.id.startsWith("smartclass_ch_") || ch.id.startsWith("${CHANNEL_PREFIX}_")) &&
                        ch.id !in activeIds
                }
                .forEach { old -> manager.deleteNotificationChannel(old.id) }
        }

        createChannel(
            manager = manager,
            id = dailyId,
            name = "Daily Schedule",
            description = "Your full-day SmartClass timetable every morning.",
            highPriority = true,
            soundUri = soundUri,
            vibrationPattern = vibPattern,
            accentColor = COLOR_DAILY
        )
        createChannel(
            manager = manager,
            id = upcomingId,
            name = "Upcoming Classes",
            description = "Countdown reminders before each class period starts.",
            highPriority = prefs.highPriorityEnabled,
            soundUri = soundUri,
            vibrationPattern = vibPattern,
            accentColor = COLOR_UPCOMING
        )
        createChannel(
            manager = manager,
            id = startedId,
            name = "Class Started",
            description = "Alerts right when a scheduled period begins.",
            highPriority = prefs.highPriorityEnabled,
            soundUri = soundUri,
            vibrationPattern = vibPattern,
            accentColor = COLOR_STARTED
        )
        createChannel(
            manager = manager,
            id = breakId,
            name = "Break Reminders",
            description = "Notifications when lunch and short breaks begin.",
            highPriority = false,
            soundUri = soundUri,
            vibrationPattern = vibPattern,
            accentColor = COLOR_BREAK
        )
    }

    private fun createChannel(
        manager: NotificationManager,
        id: String,
        name: String,
        description: String,
        highPriority: Boolean,
        soundUri: Uri?,
        vibrationPattern: VibrationPattern,
        accentColor: Int
    ) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val importance = if (highPriority) {
            NotificationManager.IMPORTANCE_HIGH
        } else {
            NotificationManager.IMPORTANCE_DEFAULT
        }
        val channel = NotificationChannel(id, name, importance).apply {
            this.description = description
            group = CHANNEL_GROUP_ID
            enableLights(true)
            lightColor = accentColor
            setShowBadge(true)
            lockscreenVisibility = NotificationCompat.VISIBILITY_PUBLIC

            val vibrateOn = vibrationPattern != VibrationPattern.OFF && vibrationPattern.timings.isNotEmpty()
            enableVibration(vibrateOn)
            if (vibrateOn) {
                this.vibrationPattern = vibrationPattern.timings
            }

            if (soundUri != null) {
                val attrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION_EVENT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                setSound(soundUri, attrs)
            } else {
                setSound(null, null)
            }
        }
        manager.createNotificationChannel(channel)
    }

    private fun getOrCreateBrandLargeIcon(): Bitmap {
        cachedBrandIcon?.let { if (!it.isRecycled) return it }
        val size = 128
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, size.toFloat(), size.toFloat(),
                intArrayOf(COLOR_UPCOMING, COLOR_STARTED),
                null,
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRoundRect(RectF(0f, 0f, size.toFloat(), size.toFloat()), 32f, 32f, bgPaint)

        // Subtle inner shine
        val shinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(38, 255, 255, 255)
        }
        canvas.drawCircle(size * 0.25f, size * 0.2f, size * 0.38f, shinePaint)

        // Minimal crisp white bell glyph
        val glyphPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.FILL
        }
        val bellPath = Path().apply {
            moveTo(64f, 28f)
            cubicTo(46f, 28f, 36f, 42f, 36f, 60f)
            lineTo(36f, 76f)
            lineTo(26f, 88f)
            lineTo(102f, 88f)
            lineTo(92f, 76f)
            lineTo(92f, 60f)
            cubicTo(92f, 42f, 82f, 28f, 64f, 28f)
            close()
        }
        canvas.drawPath(bellPath, glyphPaint)
        canvas.drawCircle(64f, 96f, 8f, glyphPaint)

        cachedBrandIcon = bitmap
        return bitmap
    }

    private fun contentPendingIntent(context: Context, dayIso: Int, openDaily: Boolean = true): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_DAY, dayIso)
            putExtra(EXTRA_OPEN_DAILY_VIEW, openDaily)
        }
        val reqCode = 50_000 + dayIso * 2 + if (openDaily) 1 else 0
        return PendingIntent.getActivity(
            context,
            reqCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun dismissPendingIntent(context: Context, notificationId: Int, swipe: Boolean): PendingIntent {
        val action = if (swipe) {
            NotificationActionReceiver.ACTION_DISMISSED_SWIPE
        } else {
            NotificationActionReceiver.ACTION_DISMISS
        }
        val intent = Intent(context, NotificationActionReceiver::class.java).apply {
            this.action = action
            putExtra(NotificationActionReceiver.EXTRA_NOTIFICATION_ID, notificationId)
        }
        val reqCode = 70_000 + (notificationId and 0x0FFF) + if (swipe) 10_000 else 0
        return PendingIntent.getBroadcast(
            context,
            reqCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun postNotification(
        context: Context,
        prefs: UserPreferences,
        notificationId: Int,
        category: String,
        title: String,
        shortText: String,
        subText: String,
        accentColor: Int,
        style: NotificationCompat.Style,
        dayIso: Int,
        actionLabel: String = "View Schedule",
        countdownTargetEpochMs: Long? = null,
        summaryLineForGroup: String = title,
        includeInGroup: Boolean = true
    ): Boolean {
        val status = PermissionUtils.getSystemStatus(context)
        if (!status.postNotificationsGranted) {
            Log.w(TAG, "Skipping notification because POST_NOTIFICATIONS is not granted.")
            return false
        }

        val channelId = resolveChannelId(category, prefs)
        val highPriority = if (category == CATEGORY_BREAK) false else (prefs.highPriorityEnabled || category == CATEGORY_DAILY)
        val soundUri = resolveSoundUri(prefs)
        val vibPattern = prefs.vibrationPattern
        val openIntent = contentPendingIntent(context, dayIso, openDaily = true)

        val builder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_notification_bell)
            .setLargeIcon(runCatching { getOrCreateBrandLargeIcon() }.getOrNull())
            .setColor(accentColor)
            .setContentTitle(title)
            .setContentText(shortText)
            .setSubText(subText)
            .setStyle(style)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(openIntent)
            .setDeleteIntent(dismissPendingIntent(context, notificationId, swipe = true))
            .setPriority(
                if (highPriority) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT
            )
            .addAction(0, actionLabel, openIntent)
            .addAction(0, "Dismiss", dismissPendingIntent(context, notificationId, swipe = false))

        if (includeInGroup) {
            builder
                .setGroup(GROUP_KEY_SMARTCLASS)
                .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_CHILDREN)
        }

        if (countdownTargetEpochMs != null && countdownTargetEpochMs > System.currentTimeMillis()) {
            builder
                .setWhen(countdownTargetEpochMs)
                .setShowWhen(true)
                .setUsesChronometer(true)
                .setChronometerCountDown(true)
        }

        if (soundUri == null) {
            builder.setSilent(true)
        } else if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            builder.setSound(soundUri)
        }

        if (vibPattern != VibrationPattern.OFF && vibPattern.timings.isNotEmpty() && Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            builder.setVibrate(vibPattern.timings)
        }

        return try {
            val nm = NotificationManagerCompat.from(context)
            nm.notify(notificationId, builder.build())
            if (includeInGroup) {
                maybePostGroupSummary(context, prefs, dayIso, summaryLineForGroup)
            }
            true
        } catch (e: SecurityException) {
            Log.e(TAG, "SecurityException posting notification", e)
            false
        }
    }

    private fun maybePostGroupSummary(
        context: Context,
        prefs: UserPreferences,
        dayIso: Int,
        latestLine: String
    ) {
        val sysNm = context.getSystemService(NotificationManager::class.java) ?: return
        val activeChildren = runCatching {
            sysNm.activeNotifications.count {
                it.id != NOTIFICATION_ID_SUMMARY && it.notification.group == GROUP_KEY_SMARTCLASS
            }
        }.getOrDefault(0)
        if (activeChildren < 2) return

        val summary = NotificationCompat.Builder(context, resolveChannelId(CATEGORY_UPCOMING, prefs))
            .setSmallIcon(R.drawable.ic_notification_bell)
            .setColor(COLOR_UPCOMING)
            .setContentTitle("SmartClass")
            .setContentText("$activeChildren class alerts waiting")
            .setSubText("Reminders")
            .setStyle(
                NotificationCompat.InboxStyle()
                    .setBigContentTitle("SmartClass Alerts ($activeChildren)")
                    .addLine(latestLine)
                    .setSummaryText("Tap to open today's timetable")
            )
            .setGroup(GROUP_KEY_SMARTCLASS)
            .setGroupSummary(true)
            .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_CHILDREN)
            .setAutoCancel(true)
            .setContentIntent(contentPendingIntent(context, dayIso, openDaily = true))
            .build()

        runCatching { NotificationManagerCompat.from(context).notify(NOTIFICATION_ID_SUMMARY, summary) }
    }

    private fun startEpochTodayFor(minutesOfDay: Int): Long {
        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, (minutesOfDay / 60).coerceIn(0, 23))
            set(Calendar.MINUTE, (minutesOfDay % 60).coerceIn(0, 59))
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        return cal.timeInMillis
    }

    fun showBeforePeriodNotification(
        context: Context,
        prefs: UserPreferences,
        period: PeriodEntity,
        minutesBefore: Int
    ): Boolean {
        ensureChannels(context, prefs)
        val timeRange = "${TimeFormatUtils.formatMinutes12h(period.startMinutes)} – ${TimeFormatUtils.formatMinutes12h(period.endMinutes)}"
        val roomLabel = period.displayRoom
        val title = "Upcoming Class! \uD83D\uDCDA"
        val shortText = "${period.subjectName} • Room: $roomLabel • $timeRange"
        val bigText = buildString {
            append("Subject: ${period.subjectName}\n")
            append("Room: $roomLabel\n")
            append("Time: $timeRange\n")
            if (period.facultyName.isNotBlank()) append("Faculty: ${period.facultyName}\n")
            append("\nYour class starts in $minutesBefore minutes. Get ready!")
        }

        val targetStart = startEpochTodayFor(period.startMinutes)
        return postNotification(
            context = context,
            prefs = prefs,
            notificationId = 200_000 + (period.id.toInt() and 0xFFFF) * 4 + if (minutesBefore == prefs.reminderMinutesBefore) 1 else 2,
            category = CATEGORY_UPCOMING,
            title = title,
            shortText = shortText,
            subText = "Room: $roomLabel • In ${minutesBefore}m",
            accentColor = COLOR_UPCOMING,
            style = NotificationCompat.BigTextStyle()
                .setBigContentTitle("SMARTCLASS \uD83D\uDCDA • UPCOMING CLASS!")
                .bigText(bigText)
                .setSummaryText("${period.dayType.displayName} • Period ${period.periodNumber.takeIf { it > 0 } ?: "-"}"),
            dayIso = period.dayOfWeek,
            actionLabel = "Open Class",
            countdownTargetEpochMs = targetStart,
            summaryLineForGroup = "${period.subjectName} • Room: $roomLabel ($minutesBefore min)"
        )
    }

    fun showPeriodStartNotification(
        context: Context,
        prefs: UserPreferences,
        period: PeriodEntity
    ): Boolean {
        ensureChannels(context, prefs)
        val timeRange = "${TimeFormatUtils.formatMinutes12h(period.startMinutes)} – ${TimeFormatUtils.formatMinutes12h(period.endMinutes)}"
        val roomLabel = period.displayRoom
        val title = "It's Class Time! \uD83D\uDE80"
        val shortText = "${period.subjectName} • Room: $roomLabel • $timeRange"
        val bigText = buildString {
            append("Subject: ${period.subjectName}\n")
            append("Room: $roomLabel\n")
            append("Time: $timeRange\n")
            if (period.facultyName.isNotBlank()) append("Faculty: ${period.facultyName}\n")
            append("\nYour ${period.subjectName} period has started. Please reach your classroom!")
        }

        return postNotification(
            context = context,
            prefs = prefs,
            notificationId = 200_000 + (period.id.toInt() and 0xFFFF) * 4,
            category = CATEGORY_STARTED,
            title = title,
            shortText = shortText,
            subText = "Room: $roomLabel • Live Now",
            accentColor = COLOR_STARTED,
            style = NotificationCompat.BigTextStyle()
                .setBigContentTitle("SMARTCLASS \uD83D\uDE80 • IT'S CLASS TIME!")
                .bigText(bigText)
                .setSummaryText("${period.dayType.displayName} • Period ${period.periodNumber.takeIf { it > 0 } ?: "-"}"),
            dayIso = period.dayOfWeek,
            actionLabel = "Open Schedule",
            summaryLineForGroup = "${period.subjectName} • Room: $roomLabel (Now)"
        )
    }

    fun showBreakNotification(
        context: Context,
        prefs: UserPreferences,
        period: PeriodEntity,
        nextClass: PeriodEntity? = null
    ): Boolean {
        ensureChannels(context, prefs)
        val durationMin = (period.endMinutes - period.startMinutes).coerceAtLeast(1)
        val endStr = TimeFormatUtils.formatMinutes12h(period.endMinutes)
        val timeRange = "${TimeFormatUtils.formatMinutes12h(period.startMinutes)} – $endStr"
        val title = "Break Time! \u2615"
        val shortText = if (nextClass != null) {
            "${period.subjectName} ($durationMin min) • Next: ${nextClass.subjectName} (Room: ${nextClass.displayRoom})"
        } else {
            "${period.subjectName} ($timeRange) • Relax and recharge!"
        }
        val bigText = buildString {
            append("${period.subjectName} has started ($durationMin min).\n")
            append("Time: $timeRange\n")
            append("Relax and recharge!")
            if (nextClass != null) {
                append("\n\nNext Class:\n")
                append("Subject: ${nextClass.subjectName}\n")
                append("Room: ${nextClass.displayRoom}\n")
                append("Time: ${TimeFormatUtils.formatMinutes12h(nextClass.startMinutes)} – ${TimeFormatUtils.formatMinutes12h(nextClass.endMinutes)}")
            }
        }

        return postNotification(
            context = context,
            prefs = prefs,
            notificationId = 200_000 + (period.id.toInt() and 0xFFFF) * 4 + 3,
            category = CATEGORY_BREAK,
            title = title,
            shortText = shortText,
            subText = "${durationMin}m Break",
            accentColor = COLOR_BREAK,
            style = NotificationCompat.BigTextStyle()
                .setBigContentTitle("SMARTCLASS \u2615 • BREAK TIME!")
                .bigText(bigText)
                .setSummaryText("${period.dayType.displayName}"),
            dayIso = period.dayOfWeek,
            actionLabel = "View Day",
            summaryLineForGroup = "${period.subjectName} ($durationMin min)"
        )
    }

    fun showMorningSummaryNotification(
        context: Context,
        prefs: UserPreferences,
        day: DayOfWeekType,
        dayPeriods: List<PeriodEntity>,
        holidayLabel: String?
    ): Boolean {
        ensureChannels(context, prefs)
        val classesOnly = dayPeriods.filter { it.periodType.isClassLike }.sortedBy { it.startMinutes }

        if (holidayLabel != null || classesOnly.isEmpty()) {
            if (!prefs.noClassNotificationEnabled) return false
            val title = if (holidayLabel != null) "Holiday: $holidayLabel \uD83C\uDF89" else "No Classes Today \u2600\uFE0F"
            val body = if (holidayLabel != null) {
                "Enjoy your day! $holidayLabel — no classes scheduled today."
            } else {
                "Enjoy your day! No classes scheduled today."
            }
            return postNotification(
                context = context,
                prefs = prefs,
                notificationId = 100_000 + day.isoValue,
                category = CATEGORY_DAILY,
                title = title,
                shortText = body,
                subText = "Daily Schedule",
                accentColor = COLOR_DAILY,
                style = NotificationCompat.BigTextStyle()
                    .setBigContentTitle(title)
                    .bigText(body)
                    .setSummaryText("SmartClass • ${day.displayName}"),
                dayIso = day.isoValue,
                actionLabel = "View Day",
                includeInGroup = false
            )
        }

        val greeting = if (prefs.studentName.isNotBlank()) {
            "GOOD MORNING, ${prefs.studentName.uppercase()}!"
        } else {
            "GOOD MORNING!"
        }

        val maxVisibleLines = 5
        val visibleClasses = classesOnly.take(maxVisibleLines)
        val remainingCount = (classesOnly.size - maxVisibleLines).coerceAtLeast(0)

        val inboxStyle = NotificationCompat.InboxStyle()
            .setBigContentTitle("$greeting \u2600\uFE0F")
            .addLine("TODAY'S ${day.displayName.uppercase()} CLASS SCHEDULE")

        visibleClasses.forEachIndexed { index, p ->
            val timeRange = "${TimeFormatUtils.formatMinutes12h(p.startMinutes)} – ${TimeFormatUtils.formatMinutes12h(p.endMinutes)}"
            inboxStyle.addLine("${index + 1}. ${p.subjectName} • Room: ${p.displayRoom} • $timeRange")
        }

        if (remainingCount > 0) {
            inboxStyle.addLine("+$remainingCount more period(s) — tap to view full timetable")
        } else {
            inboxStyle.addLine("Total periods: ${classesOnly.size} • Have a productive day!")
        }
        inboxStyle.setSummaryText("${day.displayName} • Total periods: ${classesOnly.size}")

        val first = classesOnly.first()
        val firstTime = "${TimeFormatUtils.formatMinutes12h(first.startMinutes)} – ${TimeFormatUtils.formatMinutes12h(first.endMinutes)}"
        val collapsed = "${first.subjectName} • Room: ${first.displayRoom} • $firstTime (${classesOnly.size} total)"

        return postNotification(
            context = context,
            prefs = prefs,
            notificationId = 100_000 + day.isoValue,
            category = CATEGORY_DAILY,
            title = "SMARTCLASS \u2600\uFE0F",
            shortText = collapsed,
            subText = "${day.displayName} • ${classesOnly.size} periods",
            accentColor = COLOR_DAILY,
            style = inboxStyle,
            dayIso = day.isoValue,
            actionLabel = "View Today",
            includeInGroup = false
        )
    }

    fun showTestNotification(context: Context, prefs: UserPreferences): Boolean {
        ensureChannels(context, prefs)
        val soundLabel = when (prefs.soundMode) {
            NotificationSoundMode.CUSTOM -> prefs.customSoundTitle.ifBlank { "Custom Tone" }
            else -> prefs.soundMode.label
        }
        val body = "Your reminders use $soundLabel • Vibration: ${prefs.vibrationPattern.label} • " +
            "Lead time: ${prefs.reminderMinutesBefore} min before class."
        return postNotification(
            context = context,
            prefs = prefs,
            notificationId = NOTIFICATION_ID_TEST,
            category = CATEGORY_UPCOMING,
            title = "SmartClass Reminder Active \u2728",
            shortText = "Notifications are styled and ready on this device.",
            subText = "Preview",
            accentColor = COLOR_UPCOMING,
            style = NotificationCompat.BigTextStyle()
                .setBigContentTitle("SmartClass Reminder Active \u2728")
                .bigText(body)
                .setSummaryText("Morning schedule at ${TimeFormatUtils.formatMinutes12h(prefs.morningHour * 60 + prefs.morningMinute)}"),
            dayIso = DayOfWeekType.today().isoValue,
            actionLabel = "Open Today",
            includeInGroup = false
        )
    }
}
