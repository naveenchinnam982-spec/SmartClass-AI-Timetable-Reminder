package com.example

import android.app.AlarmManager
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.NotificationSoundMode
import com.example.data.local.PreferencesRepository
import com.example.data.local.SmartClassDatabase
import com.example.data.local.UserPreferences
import com.example.data.local.VibrationPattern
import com.example.data.model.DayOfWeekType
import com.example.data.model.DraftPeriod
import com.example.data.model.PeriodEntity
import com.example.data.model.PeriodType
import com.example.data.repository.TimetableRepository
import com.example.notification.AlarmScheduler
import com.example.notification.NotificationActionReceiver
import com.example.notification.NotificationHelper
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PremiumNotificationAuditTest {

    private lateinit var context: Application
    private lateinit var database: SmartClassDatabase
    private lateinit var repo: TimetableRepository
    private lateinit var prefsRepo: PreferencesRepository
    private lateinit var scheduler: AlarmScheduler
    private lateinit var nm: NotificationManager

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, SmartClassDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repo = TimetableRepository(database.timetableDao())
        prefsRepo = PreferencesRepository(context)
        scheduler = AlarmScheduler(context, repo, prefsRepo)
        nm = context.getSystemService(NotificationManager::class.java)
        Shadows.shadowOf(context).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun defaults_morningScheduleIs830AmWith5MinLead() {
        val defaults = UserPreferences()
        assertEquals(8, defaults.morningHour)
        assertEquals(30, defaults.morningMinute)
        assertEquals(5, defaults.reminderMinutesBefore)
        assertEquals(NotificationSoundMode.DEFAULT, defaults.soundMode)
        assertEquals(VibrationPattern.GENTLE, defaults.vibrationPattern)
    }

    @Test
    fun ensureChannels_createsFourDedicatedGroupedChannelsWithSoundAndVibration() {
        val prefs = UserPreferences(
            soundMode = NotificationSoundMode.ALARM,
            vibrationPattern = VibrationPattern.PULSE,
            highPriorityEnabled = true
        )
        NotificationHelper.ensureChannels(context, prefs)

        val names = nm.notificationChannels.map { it.name.toString() }.toSet()
        assertTrue(names.contains("Daily Schedule"))
        assertTrue(names.contains("Upcoming Classes"))
        assertTrue(names.contains("Class Started"))
        assertTrue(names.contains("Break Reminders"))

        val upcomingId = NotificationHelper.resolveChannelId(NotificationHelper.CATEGORY_UPCOMING, prefs)
        val upcoming = nm.getNotificationChannel(upcomingId)
        assertNotNull("Expected Upcoming Classes channel with id=$upcomingId", upcoming)
        assertEquals("Upcoming Classes", upcoming!!.name.toString())
        assertEquals(NotificationManager.IMPORTANCE_HIGH, upcoming.importance)
        assertTrue(upcoming.shouldVibrate())
        assertArrayEquals(VibrationPattern.PULSE.timings, upcoming.vibrationPattern)

        val breaksId = NotificationHelper.resolveChannelId(NotificationHelper.CATEGORY_BREAK, prefs)
        val breaks = nm.getNotificationChannel(breaksId)
        assertNotNull("Expected Break Reminders channel with id=$breaksId", breaks)
        assertEquals(NotificationManager.IMPORTANCE_DEFAULT, breaks!!.importance)
    }

    @Test
    fun morningNotification_usesInboxStyleWithAllActualRoomPeriods() = runBlocking {
        val drafts = listOf(
            DraftPeriod(dayOfWeek = 1, periodNumber = 1, subjectName = "Mathematics", roomNumber = "R-101", startMinutes = 510, endMinutes = 560, periodType = PeriodType.CLASS),
            DraftPeriod(dayOfWeek = 1, periodNumber = 2, subjectName = "Data Science", startMinutes = 560, endMinutes = 610, periodType = PeriodType.CLASS),
            DraftPeriod(dayOfWeek = 1, periodNumber = 3, subjectName = "Java Programming", startMinutes = 610, endMinutes = 660, periodType = PeriodType.CLASS),
            DraftPeriod(dayOfWeek = 1, periodNumber = 4, subjectName = "Computer Networks", startMinutes = 675, endMinutes = 725, periodType = PeriodType.CLASS),
            DraftPeriod(dayOfWeek = 1, periodNumber = 5, subjectName = "Operating Systems", startMinutes = 725, endMinutes = 775, periodType = PeriodType.CLASS),
            DraftPeriod(dayOfWeek = 2, periodNumber = 1, subjectName = "Compiler Design", startMinutes = 510, endMinutes = 560, periodType = PeriodType.CLASS)
        )
        repo.saveExtractedTimetable("Real Weekly", "AI_IMAGE", drafts, replaceActive = true)
        val mondayPeriods = repo.getActivePeriodsForDayOnce(DayOfWeekType.MONDAY.isoValue)

        val posted = NotificationHelper.showMorningSummaryNotification(
            context = context,
            prefs = UserPreferences(studentName = "Sam"),
            day = DayOfWeekType.MONDAY,
            dayPeriods = mondayPeriods,
            holidayLabel = null
        )
        assertTrue(posted)

        val notif = Shadows.shadowOf(nm).allNotifications.single()
        assertEquals("SMARTCLASS ☀️", notif.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString())

        val inboxLines = notif.extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
            ?.map { it.toString() }.orEmpty()
        assertTrue("Expected all 5 Monday subjects in InboxStyle lines: $inboxLines", inboxLines.any { it.contains("Mathematics") })
        assertTrue(inboxLines.any { it.contains("Data Science") })
        assertTrue(inboxLines.any { it.contains("Java Programming") })
        assertTrue(inboxLines.any { it.contains("Computer Networks") })
        assertTrue(inboxLines.any { it.contains("Operating Systems") })
        assertTrue(inboxLines.any { it.contains("Total periods: 5") })
        assertFalse("Tuesday subject must not appear in Monday notification", inboxLines.any { it.contains("Compiler Design") })
        assertNotNull("Large brand icon should be set", notif.getLargeIcon())
        assertNotNull("Swipe delete intent should be set", notif.deleteIntent)
        assertTrue("Expected View Today + Dismiss actions", notif.actions.size == 2)
    }

    @Test
    fun periodAndBreakNotifications_includeActionsAndNextClassContext() {
        val prefs = UserPreferences(reminderMinutesBefore = 15)
        val math = PeriodEntity(
            id = 42, timetableId = 1, dayOfWeek = 1, periodNumber = 1,
            subjectName = "Mathematics", facultyName = "Dr. Rao", roomNumber = "A-12",
            startMinutes = 510, endMinutes = 560, type = PeriodType.CLASS.name
        )
        val nextPhysics = PeriodEntity(
            id = 43, timetableId = 1, dayOfWeek = 1, periodNumber = 2,
            subjectName = "Quantum Physics", startMinutes = 580, endMinutes = 630, type = PeriodType.CLASS.name
        )
        val lunch = PeriodEntity(
            id = 44, timetableId = 1, dayOfWeek = 1, periodNumber = 0,
            subjectName = "Lunch Break", startMinutes = 560, endMinutes = 580, type = PeriodType.LUNCH_BREAK.name
        )

        NotificationHelper.showBeforePeriodNotification(context, prefs, math, 15)
        NotificationHelper.showPeriodStartNotification(context, prefs, math)
        NotificationHelper.showBreakNotification(context, prefs, lunch, nextPhysics)

        val notifications = Shadows.shadowOf(nm).allNotifications
        val upcoming = notifications.first {
            it.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.contains("Upcoming Class!") == true
        }
        val upcomingText = upcoming.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        val upcomingSubText = upcoming.extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString().orEmpty()
        val upcomingBigText = upcoming.extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString().orEmpty()
        assertTrue("Expected subject in upcoming text: $upcomingText", upcomingText.contains("Mathematics"))
        assertTrue("Expected room in upcoming text: $upcomingText", upcomingText.contains("Room: A-12"))
        assertTrue("Expected countdown in subtext: $upcomingSubText", upcomingSubText.contains("15m"))
        assertTrue("Expected 15-minute countdown in big text: $upcomingBigText", upcomingBigText.contains("15 minutes"))
        assertTrue("Expected room in big text: $upcomingBigText", upcomingBigText.contains("Room: A-12"))
        assertEquals(NotificationCompat.CATEGORY_REMINDER, upcoming.category)
        assertEquals(2, upcoming.actions.size)

        val started = notifications.first {
            it.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.contains("It's Class Time!") == true
        }
        val startedText = started.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        assertTrue(startedText.contains("Mathematics"))
        assertTrue(startedText.contains("Room: A-12"))

        val breakNotif = notifications.first {
            it.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.contains("Break Time!") == true
        }
        val breakBigText = breakNotif.extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString().orEmpty()
        assertTrue("Expected next class preview in break notification", breakBigText.contains("Quantum Physics"))
    }

    @Test
    fun tapPendingIntent_targetsDailyViewForCorrectWeekday() {
        val prefs = UserPreferences()
        val wedClass = PeriodEntity(
            id = 9, timetableId = 1, dayOfWeek = DayOfWeekType.WEDNESDAY.isoValue, periodNumber = 1,
            subjectName = "DBMS", startMinutes = 600, endMinutes = 650, type = PeriodType.CLASS.name
        )
        NotificationHelper.showMorningSummaryNotification(
            context, prefs, DayOfWeekType.WEDNESDAY, listOf(wedClass), holidayLabel = null
        )
        val notif = Shadows.shadowOf(nm).allNotifications.single()
        val startedIntent = Shadows.shadowOf(notif.contentIntent).savedIntent
        assertEquals(DayOfWeekType.WEDNESDAY.isoValue, startedIntent.getIntExtra(NotificationHelper.EXTRA_OPEN_DAY, -1))
        assertTrue(startedIntent.getBooleanExtra(NotificationHelper.EXTRA_OPEN_DAILY_VIEW, false))
    }

    @Test
    fun dismissActionReceiver_cancelsActiveNotification() {
        NotificationHelper.showTestNotification(context, UserPreferences())
        assertTrue(Shadows.shadowOf(nm).allNotifications.isNotEmpty())

        val dismissIntent = Intent(context, NotificationActionReceiver::class.java).apply {
            action = NotificationActionReceiver.ACTION_DISMISS
            putExtra(NotificationActionReceiver.EXTRA_NOTIFICATION_ID, NotificationHelper.NOTIFICATION_ID_TEST)
        }
        NotificationActionReceiver().onReceive(context, dismissIntent)
        assertTrue(Shadows.shadowOf(nm).allNotifications.isEmpty())
    }

    @Test
    fun preferencesPersistSoundVibrationAndLeadMinutes() = runBlocking {
        prefsRepo.updateMorningTime(8, 30)
        prefsRepo.updateReminderMinutesBefore(15)
        prefsRepo.updateCustomSound("content://media/internal/audio/media/99", "Soft Chime")
        prefsRepo.updateVibrationPattern(VibrationPattern.STANDARD)

        val p = prefsRepo.getCurrent()
        assertEquals(8, p.morningHour)
        assertEquals(30, p.morningMinute)
        assertEquals(15, p.reminderMinutesBefore)
        assertEquals(NotificationSoundMode.CUSTOM, p.soundMode)
        assertEquals("Soft Chime", p.customSoundTitle)
        assertTrue(p.soundEnabled)
        assertEquals(VibrationPattern.STANDARD, p.vibrationPattern)
        assertTrue(p.vibrationEnabled)

        prefsRepo.updateSoundMode(NotificationSoundMode.SILENT)
        assertNull(NotificationHelper.resolveSoundUri(prefsRepo.getCurrent()))
    }

    @Test
    fun alarmScheduler_avoidsDuplicate10MinAlarmAndUpdatesWhenTimetableEdited() = runBlocking {
        repo.saveExtractedTimetable(
            title = "V1",
            sourceType = "MANUAL",
            drafts = listOf(
                DraftPeriod(dayOfWeek = 1, periodNumber = 1, subjectName = "Math", startMinutes = 540, endMinutes = 590, periodType = PeriodType.CLASS)
            ),
            replaceActive = true
        )
        prefsRepo.updateNotificationsEnabled(true)
        prefsRepo.updateMorningSummaryEnabled(true)
        prefsRepo.updateBeforeFiveMinEnabled(true)
        prefsRepo.updateReminderMinutesBefore(10)
        prefsRepo.updateBeforeTenMinEnabled(true) // Same as primary 10m -> must NOT duplicate!
        prefsRepo.updateExactStartEnabled(true)
        prefsRepo.updateBreakNotificationsEnabled(false)

        // 1 midnight + 7 mornings + 1 primary before-10 + 1 start = 10 (NOT 11!)
        assertEquals(10, scheduler.rescheduleAll())

        // Edit timetable: add a second class -> alarms increase cleanly
        val ttId = repo.getActiveTimetableOnce()!!.id
        repo.upsertPeriod(
            PeriodEntity(
                timetableId = ttId, dayOfWeek = 1, periodNumber = 2,
                subjectName = "Physics", startMinutes = 600, endMinutes = 650, type = PeriodType.CLASS.name
            )
        )
        val afterEdit = scheduler.rescheduleAll()
        assertEquals(12, afterEdit)
        val am = context.getSystemService(AlarmManager::class.java)
        assertEquals(12, Shadows.shadowOf(am).scheduledAlarms.size)
    }
}
