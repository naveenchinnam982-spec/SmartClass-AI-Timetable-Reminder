package com.example

import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Intent
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.ai.GeminiTimetableExtractor
import com.example.ai.UploadInputKind
import com.example.data.local.PreferencesRepository
import com.example.data.local.SmartClassDatabase
import com.example.data.local.UserPreferences
import com.example.data.model.DayOfWeekType
import com.example.data.model.DraftPeriod
import com.example.data.model.PeriodType
import com.example.data.model.RoomFormatUtils
import com.example.data.repository.TimetableRepository
import com.example.notification.AlarmScheduler
import com.example.notification.BootAndTimeChangeReceiver
import com.example.notification.NotificationHelper
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RoomNumberNotificationTest {

    private lateinit var context: Application
    private lateinit var database: SmartClassDatabase
    private lateinit var repo: TimetableRepository
    private lateinit var prefsRepo: PreferencesRepository
    private lateinit var scheduler: AlarmScheduler
    private lateinit var nm: NotificationManager
    private lateinit var extractor: GeminiTimetableExtractor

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
        extractor = GeminiTimetableExtractor(context)
        Shadows.shadowOf(context).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun roomFormatUtils_normalizesEmptyNullAndNaValuesSafely() {
        assertEquals("H202", RoomFormatUtils.displayRoom("H202"))
        assertEquals("LAB-01", RoomFormatUtils.displayRoom("  LAB-01  "))
        assertEquals("Not assigned", RoomFormatUtils.displayRoom(""))
        assertEquals("Not assigned", RoomFormatUtils.displayRoom("   "))
        assertEquals("Not assigned", RoomFormatUtils.displayRoom(null))
        assertEquals("Not assigned", RoomFormatUtils.displayRoom("null"))
        assertEquals("Not assigned", RoomFormatUtils.displayRoom("N/A"))
        assertEquals("", RoomFormatUtils.normalizeRoom("none"))
    }

    @Test
    fun geminiJsonParser_preservesRoomCodesSeparatelyFromSubjectAndFaculty() {
        val json = """
            {
              "suggestedTitle": "CSE Timetable",
              "periods": [
                {
                  "weekday": "MONDAY",
                  "periodNumber": 1,
                  "subjectName": "Mathematics",
                  "facultyName": "Mr. Kumar",
                  "roomNumber": "H202",
                  "startTime24h": "08:30",
                  "endTime24h": "09:20",
                  "periodType": "CLASS",
                  "warning": ""
                },
                {
                  "weekday": "MONDAY",
                  "periodNumber": 2,
                  "subjectName": "Data Science",
                  "facultyName": "Dr. Rao",
                  "roomNumber": "H204",
                  "startTime24h": "09:20",
                  "endTime24h": "10:10",
                  "periodType": "CLASS",
                  "warning": ""
                },
                {
                  "weekday": "MONDAY",
                  "periodNumber": 3,
                  "subjectName": "Java Programming",
                  "facultyName": "Prof. Nair",
                  "roomNumber": "LAB-01",
                  "startTime24h": "10:10",
                  "endTime24h": "11:00",
                  "periodType": "LAB",
                  "warning": ""
                },
                {
                  "weekday": "TUESDAY",
                  "periodNumber": 1,
                  "subjectName": "Computer Networks",
                  "facultyName": "Dr. Sen",
                  "roomNumber": "N/A",
                  "startTime24h": "08:30",
                  "endTime24h": "09:20",
                  "periodType": "CLASS",
                  "warning": ""
                }
              ]
            }
        """.trimIndent()

        val draft = extractor.parseExtractedJson(json, UploadInputKind.IMAGE.sourceTag)
        val math = draft.periods.first { it.subjectName == "Mathematics" }
        val ds = draft.periods.first { it.subjectName == "Data Science" }
        val java = draft.periods.first { it.subjectName == "Java Programming" }
        val cn = draft.periods.first { it.subjectName == "Computer Networks" }

        assertEquals("H202", math.roomNumber)
        assertEquals("Mr. Kumar", math.facultyName)
        assertEquals("H204", ds.roomNumber)
        assertEquals("LAB-01", java.roomNumber)
        assertEquals("", cn.roomNumber)
        assertEquals("Not assigned", cn.displayRoom)
    }

    @Test
    fun beforeStartAndMorningNotifications_showCorrectSubjectRoomAndTimeFromRoomDb() = runBlocking {
        repo.saveExtractedTimetable(
            title = "Sem 4",
            sourceType = "AI_IMAGE",
            drafts = listOf(
                DraftPeriod(dayOfWeek = 1, periodNumber = 1, subjectName = "Mathematics", facultyName = "Mr. Kumar", roomNumber = "H202", startMinutes = 510, endMinutes = 560, periodType = PeriodType.CLASS),
                DraftPeriod(dayOfWeek = 1, periodNumber = 2, subjectName = "Data Science", roomNumber = "H204", startMinutes = 560, endMinutes = 610, periodType = PeriodType.CLASS),
                DraftPeriod(dayOfWeek = 1, periodNumber = 3, subjectName = "Java Programming", roomNumber = "LAB-01", startMinutes = 610, endMinutes = 660, periodType = PeriodType.LAB),
                DraftPeriod(dayOfWeek = 2, periodNumber = 1, subjectName = "Mathematics", roomNumber = "C301", startMinutes = 510, endMinutes = 560, periodType = PeriodType.CLASS)
            ),
            replaceActive = true
        )

        val mondayPeriods = repo.getActivePeriodsForDayOnce(DayOfWeekType.MONDAY.isoValue)
        val tuesdayPeriods = repo.getActivePeriodsForDayOnce(DayOfWeekType.TUESDAY.isoValue)
        val mathMonday = mondayPeriods.first { it.subjectName == "Mathematics" }
        val mathTuesday = tuesdayPeriods.first { it.subjectName == "Mathematics" }
        val prefs = UserPreferences()

        // 5-min before-period notification
        NotificationHelper.showBeforePeriodNotification(context, prefs, mathMonday, 5)
        // Exact start notification
        NotificationHelper.showPeriodStartNotification(context, prefs, mathMonday)
        // Morning full-day notification
        NotificationHelper.showMorningSummaryNotification(context, prefs, DayOfWeekType.MONDAY, mondayPeriods, null)
        // Tuesday different room notification
        NotificationHelper.showPeriodStartNotification(context, prefs, mathTuesday)

        val all = Shadows.shadowOf(nm).allNotifications
        val beforeBig = all.first {
            it.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.contains("Upcoming Class!") == true
        }.extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString().orEmpty()
        assertTrue(beforeBig.contains("Subject: Mathematics"))
        assertTrue(beforeBig.contains("Room: H202"))
        assertTrue(beforeBig.contains("8:30 AM – 9:20 AM"))
        assertTrue(beforeBig.contains("starts in 5 minutes"))

        val mondayStartBig = all.first {
            it.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.contains("It's Class Time!") == true &&
                it.extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.contains("H202") == true
        }.extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString().orEmpty()
        assertTrue(mondayStartBig.contains("Subject: Mathematics"))
        assertTrue(mondayStartBig.contains("Room: H202"))
        assertTrue(mondayStartBig.contains("Please reach your classroom!"))

        val tuesdayStartBig = all.first {
            it.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.contains("It's Class Time!") == true &&
                it.extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.contains("C301") == true
        }.extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString().orEmpty()
        assertTrue(tuesdayStartBig.contains("Room: C301"))

        val morningLines = all.first {
            it.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.contains("SMARTCLASS") == true
        }.extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.map { it.toString() }.orEmpty()
        assertTrue(morningLines.any { it.contains("Mathematics") && it.contains("Room: H202") })
        assertTrue(morningLines.any { it.contains("Data Science") && it.contains("Room: H204") })
        assertTrue(morningLines.any { it.contains("Java Programming") && it.contains("Room: LAB-01") })
        assertTrue(morningLines.any { it.contains("Total periods: 3") })
        assertFalse(morningLines.any { it.contains("C301") })
    }

    @Test
    fun editRoomNumber_missingRoomFallback_andMorningOverflow() = runBlocking {
        repo.saveExtractedTimetable(
            title = "Large Day",
            sourceType = "MANUAL",
            drafts = (1..7).map { i ->
                DraftPeriod(
                    dayOfWeek = 3,
                    periodNumber = i,
                    subjectName = "Subject $i",
                    roomNumber = if (i == 1) "" else "R-10$i",
                    startMinutes = 480 + i * 50,
                    endMinutes = 520 + i * 50,
                    periodType = PeriodType.CLASS
                )
            },
            replaceActive = true
        )

        val wedPeriods = repo.getActivePeriodsForDayOnce(3)
        val first = wedPeriods.first { it.periodNumber == 1 }
        assertEquals("Not assigned", first.displayRoom)

        NotificationHelper.showBeforePeriodNotification(context, UserPreferences(), first, 5)
        NotificationHelper.showMorningSummaryNotification(context, UserPreferences(), DayOfWeekType.WEDNESDAY, wedPeriods, null)

        val all = Shadows.shadowOf(nm).allNotifications
        val missingRoomBig = all.first {
            it.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.contains("Upcoming Class!") == true
        }.extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString().orEmpty()
        assertTrue(missingRoomBig.contains("Room: Not assigned"))

        val overflowLines = all.first {
            it.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.contains("SMARTCLASS") == true
        }.extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.map { it.toString() }.orEmpty()
        assertTrue("Expected overflow indicator for 7 periods: $overflowLines", overflowLines.any { it.contains("+2 more period(s)") })

        // Update room number and verify persistence in DB
        repo.upsertPeriod(first.copy(roomNumber = "H305"))
        assertEquals("H305", repo.getPeriodById(first.id)?.roomNumber)

        // Delete period and confirm alarm cleanup works without error
        scheduler.rescheduleAll()
        scheduler.cancelPeriodAlarms(first.id)
        repo.deletePeriodById(first.id)
        assertEquals(6, repo.getActivePeriodsForDayOnce(3).size)

        // Verify reboot receiver handles restoration intent safely
        BootAndTimeChangeReceiver().onReceive(context, Intent(Intent.ACTION_BOOT_COMPLETED))
    }
}
