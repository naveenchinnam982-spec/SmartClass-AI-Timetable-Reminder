package com.example

import android.app.AlarmManager
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import com.example.data.model.DayOfWeekType
import com.example.data.model.DraftPeriod
import com.example.data.model.PeriodEntity
import com.example.data.model.PeriodType
import com.example.data.model.TimeFormatUtils
import com.example.notification.AlarmActionTypes
import com.example.notification.AlarmScheduler
import com.example.notification.BootAndTimeChangeReceiver
import com.example.notification.PeriodAlarmReceiver
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
class NotificationReliabilityFixTest {

    private lateinit var app: SmartClassApp
    private lateinit var nm: NotificationManager
    private lateinit var am: AlarmManager

    @Before
    fun setup() {
        app = ApplicationProvider.getApplicationContext<Application>() as SmartClassApp
        nm = app.getSystemService(NotificationManager::class.java)
        am = app.getSystemService(AlarmManager::class.java)
        Shadows.shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        app.getSharedPreferences("smartclass_fired_log", Context.MODE_PRIVATE).edit().clear().commit()
        app.getSharedPreferences("smartclass_alarm_registry", Context.MODE_PRIVATE).edit().clear().commit()
        nm.cancelAll()
        runBlocking {
            app.preferencesRepository.restoreAllDisabledDays()
            app.preferencesRepository.updateNotificationsEnabled(true)
            app.preferencesRepository.updateMorningSummaryEnabled(true)
            app.preferencesRepository.updateMorningTime(8, 30)
            app.preferencesRepository.updateBeforeFiveMinEnabled(true)
            app.preferencesRepository.updateReminderMinutesBefore(5)
            app.preferencesRepository.updateBeforeTenMinEnabled(false)
            app.preferencesRepository.updateExactStartEnabled(true)
            app.preferencesRepository.updateBreakNotificationsEnabled(false)
            app.timetableRepository.getAllTimetablesOnce().forEach {
                app.timetableRepository.deleteTimetable(it.id)
            }
        }
    }

    private fun waitForNotificationCount(expected: Int, timeoutMs: Long = 3_000L): Int {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val count = Shadows.shadowOf(nm).allNotifications.size
            if (count >= expected) return count
            Thread.sleep(40L)
        }
        return Shadows.shadowOf(nm).allNotifications.size
    }

    private fun waitForAlarmCount(expected: Int, timeoutMs: Long = 3_000L): Int {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val count = app.alarmScheduler.getScheduledAlarmCount()
            if (count == expected) return count
            Thread.sleep(40L)
        }
        return app.alarmScheduler.getScheduledAlarmCount()
    }

    @Test
    fun rescheduleAll_fingerprintDedupe_skipsUnchangedAndUpdatesOnEdit() = runBlocking {
        app.timetableRepository.saveExtractedTimetable(
            title = "Weekly CS",
            sourceType = "AI_IMAGE",
            drafts = listOf(
                DraftPeriod(dayOfWeek = 1, periodNumber = 1, subjectName = "Mathematics", roomNumber = "H202", startMinutes = 510, endMinutes = 560, periodType = PeriodType.CLASS)
            ),
            replaceActive = true
        )

        // 1 midnight + 7 morning (8:30 AM) + 1 before-5 + 1 exact start = 10 alarms
        val firstCount = app.alarmScheduler.rescheduleAll(force = true)
        assertEquals(10, firstCount)
        assertEquals(10, app.alarmScheduler.getScheduledAlarmMetadata().size)

        // Verify exact 8:30 AM morning trigger and 5-min-before (08:25 = 505) + exact start (08:30 = 510) metadata
        val meta = app.alarmScheduler.getScheduledAlarmMetadata()
        assertTrue(meta.any { it.contains("|MORNING|-1|1|510|") })
        assertTrue(meta.any { it.contains("|BEFORE_5|") && it.contains("|1|505|5|") })
        assertTrue(meta.any { it.contains("|START|") && it.contains("|1|510|") })

        // Calling with force = false on unchanged state must return same count without clearing/churning metadata
        val secondCount = app.alarmScheduler.rescheduleAll(force = false)
        assertEquals(10, secondCount)
        assertEquals(meta, app.alarmScheduler.getScheduledAlarmMetadata())

        // Add an invalid/reversed period + a reminder-disabled period -> neither should schedule alarms!
        val ttId = app.timetableRepository.getActiveTimetableOnce()!!.id
        app.timetableRepository.upsertPeriod(
            PeriodEntity(timetableId = ttId, dayOfWeek = 1, periodNumber = 2, subjectName = "InvalidSlot", startMinutes = 600, endMinutes = 550, type = PeriodType.CLASS.name, isReminderEnabled = true)
        )
        app.timetableRepository.upsertPeriod(
            PeriodEntity(timetableId = ttId, dayOfWeek = 1, periodNumber = 3, subjectName = "DisabledSlot", startMinutes = 600, endMinutes = 650, type = PeriodType.CLASS.name, isReminderEnabled = false)
        )
        val afterInvalid = app.alarmScheduler.rescheduleAll(force = false)
        assertEquals(10, afterInvalid)
    }

    @Test
    fun periodAlarmReceiver_blocksStaleEditedInactiveAndDuplicateAlarms() = runBlocking {
        // Save an active timetable with Math at 08:30 AM in H202
        val activeId = app.timetableRepository.saveExtractedTimetable(
            title = "Active TT",
            sourceType = "AI_IMAGE",
            drafts = listOf(
                DraftPeriod(dayOfWeek = 1, periodNumber = 1, subjectName = "Mathematics", roomNumber = "H202", startMinutes = 510, endMinutes = 560, periodType = PeriodType.CLASS)
            ),
            replaceActive = true
        )
        val math = app.timetableRepository.getActivePeriodsForDayOnce(1).single()

        // 1. Stale BEFORE_5 alarm (sent with old start time 09:00 -> 535 instead of 505) MUST be ignored!
        val staleIntent = Intent(app, PeriodAlarmReceiver::class.java).apply {
            putExtra(AlarmActionTypes.EXTRA_TYPE, AlarmActionTypes.TYPE_BEFORE_5)
            putExtra(AlarmActionTypes.EXTRA_PERIOD_ID, math.id)
            putExtra(AlarmActionTypes.EXTRA_DAY_ISO, 1)
            putExtra(AlarmActionTypes.EXTRA_MINUTES_OF_DAY, 535)
            putExtra(AlarmActionTypes.EXTRA_REQUEST_CODE, AlarmScheduler.periodRequestCode(math.id, 1))
            putExtra(AlarmActionTypes.EXTRA_LEAD_MINUTES, 5)
        }
        PeriodAlarmReceiver().onReceive(app, staleIntent)
        Thread.sleep(300L)
        assertEquals("Stale time-mismatched alarm must NOT fire", 0, Shadows.shadowOf(nm).allNotifications.size)

        // 2. Stale morning alarm (09:00 instead of 08:30) MUST be ignored!
        val staleMorning = Intent(app, PeriodAlarmReceiver::class.java).apply {
            putExtra(AlarmActionTypes.EXTRA_TYPE, AlarmActionTypes.TYPE_MORNING)
            putExtra(AlarmActionTypes.EXTRA_PERIOD_ID, -1L)
            putExtra(AlarmActionTypes.EXTRA_DAY_ISO, 1)
            putExtra(AlarmActionTypes.EXTRA_MINUTES_OF_DAY, 540)
            putExtra(AlarmActionTypes.EXTRA_REQUEST_CODE, AlarmScheduler.morningRequestCode(1))
        }
        PeriodAlarmReceiver().onReceive(app, staleMorning)
        Thread.sleep(300L)
        assertEquals("Stale morning alarm must NOT fire", 0, Shadows.shadowOf(nm).allNotifications.size)

        // 3. Seed 70 old-date dedupe entries to verify today's dedupe keys are NEVER wiped!
        val firedPrefs = app.getSharedPreferences("smartclass_fired_log", Context.MODE_PRIVATE)
        val editor = firedPrefs.edit()
        for (i in 1..70) {
            editor.putBoolean("START_${i}_1_2020-01-01", true)
        }
        editor.commit()

        // Valid BEFORE_5 alarm fires once
        val validBefore = Intent(app, PeriodAlarmReceiver::class.java).apply {
            putExtra(AlarmActionTypes.EXTRA_TYPE, AlarmActionTypes.TYPE_BEFORE_5)
            putExtra(AlarmActionTypes.EXTRA_PERIOD_ID, math.id)
            putExtra(AlarmActionTypes.EXTRA_DAY_ISO, 1)
            putExtra(AlarmActionTypes.EXTRA_MINUTES_OF_DAY, 505)
            putExtra(AlarmActionTypes.EXTRA_REQUEST_CODE, AlarmScheduler.periodRequestCode(math.id, 1))
            putExtra(AlarmActionTypes.EXTRA_LEAD_MINUTES, 5)
        }
        PeriodAlarmReceiver().onReceive(app, validBefore)
        assertEquals(1, waitForNotificationCount(1))

        val posted = Shadows.shadowOf(nm).allNotifications.single()
        val text = posted.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        assertTrue(text.contains("Mathematics"))
        assertTrue(text.contains("H202"))

        // Verify old 2020 keys were pruned and today's key is preserved
        val todayKey = "BEFORE_5_${math.id}_1_${TimeFormatUtils.formatDateKey()}"
        assertTrue("Today's dedupe key must stay preserved", firedPrefs.getBoolean(todayKey, false))
        assertFalse("Old 2020 dedupe keys should have been pruned", firedPrefs.all.keys.any { it.endsWith("2020-01-01") })

        // Re-delivering the exact same valid alarm on the same day must NOT post a duplicate!
        PeriodAlarmReceiver().onReceive(app, validBefore)
        Thread.sleep(300L)
        assertEquals("Duplicate same-day alarm must be suppressed", 1, Shadows.shadowOf(nm).allNotifications.size)

        // 4. Switching active timetable invalidates alarms for the old timetable
        app.timetableRepository.saveExtractedTimetable(
            title = "New TT",
            sourceType = "MANUAL",
            drafts = listOf(
                DraftPeriod(dayOfWeek = 2, periodNumber = 1, subjectName = "Physics", roomNumber = "C301", startMinutes = 600, endMinutes = 650, periodType = PeriodType.CLASS)
            ),
            replaceActive = false
        )
        val oldStart = Intent(app, PeriodAlarmReceiver::class.java).apply {
            putExtra(AlarmActionTypes.EXTRA_TYPE, AlarmActionTypes.TYPE_START)
            putExtra(AlarmActionTypes.EXTRA_PERIOD_ID, math.id)
            putExtra(AlarmActionTypes.EXTRA_DAY_ISO, 1)
            putExtra(AlarmActionTypes.EXTRA_MINUTES_OF_DAY, 510)
            putExtra(AlarmActionTypes.EXTRA_REQUEST_CODE, AlarmScheduler.periodRequestCode(math.id, 0))
        }
        PeriodAlarmReceiver().onReceive(app, oldStart)
        Thread.sleep(300L)
        assertEquals("Inactive timetable alarm must NOT fire", 1, Shadows.shadowOf(nm).allNotifications.size)
        assertTrue(app.timetableRepository.getActiveTimetableOnce()!!.id != activeId)

        // 5. Reboot receiver reschedules alarms for the new active timetable cleanly
        BootAndTimeChangeReceiver().onReceive(app, Intent(Intent.ACTION_BOOT_COMPLETED))
        // 1 midnight + 7 morning + 1 before-5 + 1 start = 10
        assertEquals(10, waitForAlarmCount(10))
    }

    @Test
    fun midnightTrigger_isAlwaysAfterMidnightAndInFuture() {
        val nextMidnight = AlarmScheduler.nextMidnightTriggerMillis()
        val now = System.currentTimeMillis()
        assertTrue(nextMidnight > now)
        val cal = Calendar.getInstance().apply { timeInMillis = nextMidnight }
        assertEquals(0, cal.get(Calendar.HOUR_OF_DAY))
        assertEquals(0, cal.get(Calendar.MINUTE))
        assertEquals(5, cal.get(Calendar.SECOND))
    }
}
