package com.example

import android.app.AlarmManager
import android.app.Application
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.PreferencesRepository
import com.example.data.local.SmartClassDatabase
import com.example.data.local.ThemeMode
import com.example.data.local.UserPreferences
import com.example.data.model.DayOfWeekType
import com.example.data.model.DraftPeriod
import com.example.data.model.PeriodEntity
import com.example.data.model.PeriodType
import com.example.data.model.ScheduleValidator
import com.example.data.model.TimeFormatUtils
import com.example.data.repository.TimetableRepository
import com.example.notification.AlarmScheduler
import com.example.notification.BootAndTimeChangeReceiver
import com.example.notification.NotificationHelper
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.util.Calendar

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SmartClassAuditTest {

    private lateinit var context: Application
    private lateinit var database: SmartClassDatabase
    private lateinit var repo: TimetableRepository
    private lateinit var prefsRepo: PreferencesRepository
    private lateinit var scheduler: AlarmScheduler

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, SmartClassDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repo = TimetableRepository(database.timetableDao())
        prefsRepo = PreferencesRepository(context)
        scheduler = AlarmScheduler(context, repo, prefsRepo)

        // Ensure notification permission granted in Robolectric shadow where needed
        Shadows.shadowOf(context).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun `TEST 1 and 2 - TimeFormatUtils parses valid formats and rejects missing times`() {
        assertEquals(8 * 60 + 30, TimeFormatUtils.parseTimeToMinutes("8:30 AM"))
        assertEquals(13 * 60 + 15, TimeFormatUtils.parseTimeToMinutes("1:15 PM"))
        assertEquals(0, TimeFormatUtils.parseTimeToMinutes("12:00 AM"))
        assertEquals(12 * 60, TimeFormatUtils.parseTimeToMinutes("12:00 PM"))
        assertEquals(14 * 60 + 45, TimeFormatUtils.parseTimeToMinutes("14:45"))
        assertEquals(9 * 60 + 5, TimeFormatUtils.parseTimeToMinutes("09.05"))

        // Must never invent missing or invalid times
        assertNull(TimeFormatUtils.parseTimeToMinutes(""))
        assertNull(TimeFormatUtils.parseTimeToMinutes(null))
        assertNull(TimeFormatUtils.parseTimeToMinutes("TBD"))
        assertNull(TimeFormatUtils.parseTimeToMinutes("25:99"))

        assertEquals("05:00", TimeFormatUtils.formatCountdown(300))
        assertEquals("1h 05m 02s", TimeFormatUtils.formatCountdown(3902))
    }

    @Test
    fun `TEST 3 and 4 - ScheduleValidator flags missing times duplicates and overlaps`() {
        val valid = DraftPeriod(
            dayOfWeek = 1,
            periodNumber = 1,
            subjectName = "Mathematics",
            startMinutes = 510,
            endMinutes = 560,
            periodType = PeriodType.CLASS
        )
        val missingTime = DraftPeriod(
            dayOfWeek = 1,
            periodNumber = 2,
            subjectName = "Data Science",
            startMinutes = null,
            endMinutes = null,
            periodType = PeriodType.CLASS
        )
        val overlap = DraftPeriod(
            dayOfWeek = 1,
            periodNumber = 3,
            subjectName = "Java Programming",
            startMinutes = 540,
            endMinutes = 600,
            periodType = PeriodType.CLASS
        )
        val duplicate = valid.copy(localId = "dup-1")

        val issues = ScheduleValidator.validateDrafts(listOf(valid, missingTime, overlap, duplicate))
        assertTrue(issues[missingTime.localId].orEmpty().any { it.isBlocking })
        assertTrue(issues[overlap.localId].orEmpty().any { it.message.contains("Overlaps") })
        assertTrue(issues[duplicate.localId].orEmpty().any { it.message.contains("Duplicate") })
    }

    @Test
    fun `TEST 5 and 6 - Room persists weekly timetable CRUD holidays and multiple versions`() = runBlocking {
        val drafts = listOf(
            DraftPeriod(
                dayOfWeek = DayOfWeekType.MONDAY.isoValue,
                periodNumber = 1,
                subjectName = "Mathematics",
                facultyName = "Dr. Rao",
                roomNumber = "R-101",
                startMinutes = 8 * 60 + 30,
                endMinutes = 9 * 60 + 20,
                periodType = PeriodType.CLASS
            ),
            DraftPeriod(
                dayOfWeek = DayOfWeekType.MONDAY.isoValue,
                periodNumber = 2,
                subjectName = "Java Programming",
                facultyName = "Prof. Nair",
                roomNumber = "Lab-2",
                startMinutes = 9 * 60 + 20,
                endMinutes = 10 * 60 + 10,
                periodType = PeriodType.LAB
            ),
            DraftPeriod(
                dayOfWeek = DayOfWeekType.TUESDAY.isoValue,
                periodNumber = 0,
                subjectName = "Lunch Break",
                startMinutes = 12 * 60 + 30,
                endMinutes = 13 * 60 + 15,
                periodType = PeriodType.LUNCH_BREAK
            )
        )

        val ttId = repo.saveExtractedTimetable("CSE Sem 4", "AI_IMAGE", drafts, replaceActive = false)
        assertTrue(ttId > 0)

        val saved = repo.getActivePeriodsOnce()
        assertEquals(3, saved.size)
        assertEquals(2, repo.getActivePeriodsForDayOnce(DayOfWeekType.MONDAY.isoValue).size)
        assertEquals(1, repo.getActivePeriodsForDayOnce(DayOfWeekType.TUESDAY.isoValue).size)

        // Update period
        val first = saved.first()
        repo.upsertPeriod(first.copy(subjectName = "Applied Mathematics", roomNumber = "B-204"))
        val updated = repo.getPeriodById(first.id)
        assertEquals("Applied Mathematics", updated?.subjectName)
        assertEquals("B-204", updated?.roomNumber)

        // Holiday persistence
        repo.addHoliday("2026-12-25", "Christmas Day")
        assertEquals("Christmas Day", repo.isHoliday("2026-12-25")?.label)
        repo.removeHoliday("2026-12-25")
        assertNull(repo.isHoliday("2026-12-25"))

        // Delete period
        repo.deletePeriodById(first.id)
        assertEquals(2, repo.getActivePeriodsOnce().size)

        // Delete entire timetable
        repo.deleteTimetable(ttId)
        assertTrue(repo.getAllTimetablesOnce().isEmpty())
        assertTrue(repo.getActivePeriodsOnce().isEmpty())
    }

    @Test
    fun `TEST 7 and 18 - DataStore preferences persist setup flag theme and paused weekdays`() = runBlocking {
        prefsRepo.completeOnboarding("Alex")
        prefsRepo.setInitialSetupCompleted(true)
        prefsRepo.updateThemeMode(ThemeMode.DARK)
        prefsRepo.updateMorningTime(7, 30)
        prefsRepo.setDayTemporarilyDisabled(DayOfWeekType.FRIDAY.isoValue, true)

        val p = prefsRepo.getCurrent()
        assertEquals("Alex", p.studentName)
        assertTrue(p.onboardingCompleted)
        assertTrue(p.initialSetupCompleted)
        assertEquals(ThemeMode.DARK, p.themeMode)
        assertEquals(7, p.morningHour)
        assertEquals(30, p.morningMinute)
        assertTrue(DayOfWeekType.FRIDAY.isoValue in p.disabledDaysIso)

        prefsRepo.restoreAllDisabledDays()
        assertTrue(prefsRepo.getCurrent().disabledDaysIso.isEmpty())
    }

    @Test
    fun `TEST 8 to 12 - NotificationHelper posts morning no-class before-5 start and break notifications`() {
        val nm = context.getSystemService(NotificationManager::class.java)
        val shadowNm = Shadows.shadowOf(nm)
        val prefs = UserPreferences(
            studentName = "Alex",
            notificationsEnabled = true,
            morningSummaryEnabled = true,
            noClassNotificationEnabled = true,
            beforeFiveMinEnabled = true,
            exactStartEnabled = true,
            breakNotificationsEnabled = true
        )

        val javaClass = PeriodEntity(
            id = 10,
            timetableId = 1,
            dayOfWeek = DayOfWeekType.MONDAY.isoValue,
            periodNumber = 2,
            subjectName = "Java Programming",
            facultyName = "Prof. Nair",
            roomNumber = "CS-202",
            startMinutes = 9 * 60 + 20,
            endMinutes = 10 * 60 + 10,
            type = PeriodType.CLASS.name
        )
        val lunch = PeriodEntity(
            id = 11,
            timetableId = 1,
            dayOfWeek = DayOfWeekType.MONDAY.isoValue,
            periodNumber = 0,
            subjectName = "Lunch Break",
            startMinutes = 12 * 60 + 30,
            endMinutes = 13 * 60 + 15,
            type = PeriodType.LUNCH_BREAK.name
        )

        NotificationHelper.showMorningSummaryNotification(
            context, prefs, DayOfWeekType.MONDAY, listOf(javaClass, lunch), holidayLabel = null
        )
        NotificationHelper.showMorningSummaryNotification(
            context, prefs, DayOfWeekType.SUNDAY, emptyList(), holidayLabel = null
        )
        NotificationHelper.showBeforePeriodNotification(context, prefs, javaClass, 5)
        NotificationHelper.showPeriodStartNotification(context, prefs, javaClass)
        NotificationHelper.showBreakNotification(context, prefs, lunch)

        val allPosted = shadowNm.allNotifications
        val individual = allPosted.filter { nm.activeNotifications.any { a -> a.id != NotificationHelper.NOTIFICATION_ID_SUMMARY && a.notification === it } }
        assertTrue("Expected at least 5 notifications posted, got ${allPosted.size}", allPosted.size >= 5)

        val titles = allPosted.map { it.extras.getCharSequence("android.title")?.toString().orEmpty() }
        assertTrue("Expected SMARTCLASS morning title in $titles", titles.any { it.contains("SMARTCLASS") })
        assertTrue("Expected No Classes Today in $titles", titles.any { it.contains("No Classes Today") })
        assertTrue("Expected Upcoming Class! in $titles", titles.any { it.contains("Upcoming Class!") })
        assertTrue("Expected It's Class Time! in $titles", titles.any { it.contains("It's Class Time!") })
        assertTrue("Expected Break Time! in $titles", titles.any { it.contains("Break Time!") })
        assertTrue(individual.size <= 5)
    }

    @Test
    fun `TEST 13 and 15 - AlarmScheduler schedules midnight morning and period alarms deterministically and skips paused days`() = runBlocking {
        repo.saveExtractedTimetable(
            title = "Weekly",
            sourceType = "MANUAL",
            drafts = listOf(
                DraftPeriod(dayOfWeek = 1, periodNumber = 1, subjectName = "Math", startMinutes = 510, endMinutes = 560, periodType = PeriodType.CLASS),
                DraftPeriod(dayOfWeek = 5, periodNumber = 1, subjectName = "Physics", startMinutes = 510, endMinutes = 560, periodType = PeriodType.CLASS),
                DraftPeriod(dayOfWeek = 1, periodNumber = 0, subjectName = "Lunch Break", startMinutes = 750, endMinutes = 795, periodType = PeriodType.LUNCH_BREAK)
            ),
            replaceActive = true
        )

        prefsRepo.updateNotificationsEnabled(true)
        prefsRepo.updateMorningSummaryEnabled(true)
        prefsRepo.updateBeforeFiveMinEnabled(true)
        prefsRepo.updateBeforeTenMinEnabled(false)
        prefsRepo.updateExactStartEnabled(true)
        prefsRepo.updateBreakNotificationsEnabled(true)
        prefsRepo.restoreAllDisabledDays()

        val totalActive = scheduler.rescheduleAll()
        // 1 midnight + 7 mornings + 2*2 class alarms (before5 + start) + 1 break = 13
        assertEquals(13, totalActive)

        val am = context.getSystemService(AlarmManager::class.java)
        val scheduledAlarms = Shadows.shadowOf(am).scheduledAlarms
        assertEquals(13, scheduledAlarms.size)

        // Disable Friday -> Friday morning (1) + Friday class alarms (2) = 3 fewer alarms
        prefsRepo.setDayTemporarilyDisabled(DayOfWeekType.FRIDAY.isoValue, true)
        val pausedCount = scheduler.rescheduleAll()
        assertEquals(10, pausedCount)

        // Turn notifications completely off -> 0 alarms
        prefsRepo.updateNotificationsEnabled(false)
        assertEquals(0, scheduler.rescheduleAll())

        // Verify deterministic unique request codes
        assertNotEquals(
            AlarmScheduler.periodRequestCode(1, 0),
            AlarmScheduler.periodRequestCode(1, 1)
        )
        assertNotEquals(
            AlarmScheduler.morningRequestCode(1),
            AlarmScheduler.morningRequestCode(2)
        )

        // Midnight trigger is strictly in the future
        assertTrue(AlarmScheduler.nextMidnightTriggerMillis() > System.currentTimeMillis())
    }

    @Test
    fun `TEST 17 - NotificationHelper respects denied POST_NOTIFICATIONS permission gracefully`() {
        Shadows.shadowOf(context).denyPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        val posted = NotificationHelper.showTestNotification(context, UserPreferences())
        assertFalse(posted)
    }

    @Test
    fun `TEST 13b - BootAndTimeChangeReceiver accepts reboot date and timezone intents without crashing`() {
        val receiver = BootAndTimeChangeReceiver()
        listOf(
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_DATE_CHANGED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            Intent.ACTION_MY_PACKAGE_REPLACED
        ).forEach { action ->
            receiver.onReceive(context, Intent(action))
        }
        assertNotNull(Calendar.getInstance())
    }
}
