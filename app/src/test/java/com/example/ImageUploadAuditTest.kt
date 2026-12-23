package com.example

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.ai.GeminiTimetableExtractor
import com.example.ai.TimetableFileParser
import com.example.ai.UploadInputKind
import com.example.data.local.SmartClassDatabase
import com.example.data.model.DayOfWeekType
import com.example.data.model.PeriodType
import com.example.data.repository.TimetableRepository
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ImageUploadAuditTest {

    private lateinit var context: Application
    private lateinit var database: SmartClassDatabase
    private lateinit var repo: TimetableRepository
    private lateinit var extractor: GeminiTimetableExtractor

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, SmartClassDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repo = TimetableRepository(database.timetableDao())
        extractor = GeminiTimetableExtractor(context)
    }

    @After
    fun tearDown() {
        database.close()
    }

    private fun createEncodedImage(width: Int, height: Int, format: Bitmap.CompressFormat, quality: Int = 92): ByteArray {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(Color.WHITE)
        val out = ByteArrayOutputStream()
        val compressed = bmp.compress(format, quality, out)
        assertTrue("Expected Bitmap.compress to succeed for $format", compressed)
        bmp.recycle()
        return out.toByteArray()
    }

    @Test
    fun parseImageBytes_acceptsValidJpegAndPreservesMimeAndData() {
        val jpgBytes = createEncodedImage(640, 480, Bitmap.CompressFormat.JPEG)

        val payload = TimetableFileParser.parseImageBytes(
            fileName = "timetable.jpg",
            rawBytes = jpgBytes,
            hintMime = "image/jpeg"
        )

        assertEquals("timetable.jpg", payload.fileName)
        assertEquals("image/jpeg", payload.mimeType)
        assertTrue(payload.imageBytes.isNotEmpty())
        assertEquals(payload.imageBytes.size.toLong(), payload.sizeBytes)
        assertEquals(640, payload.width)
        assertEquals(480, payload.height)
    }

    @Test
    fun parseImageBytes_acceptsValidPngScreenshot() {
        val pngBytes = createEncodedImage(800, 1200, Bitmap.CompressFormat.PNG)

        val payload = TimetableFileParser.parseImageBytes(
            fileName = "screenshot.png",
            rawBytes = pngBytes,
            hintMime = null
        )

        assertEquals("image/png", payload.mimeType)
        assertTrue(payload.imageBytes.isNotEmpty())
        assertEquals(800, payload.width)
        assertEquals(1200, payload.height)
    }

    @Test
    fun sniffImageMimeType_detectsJpegPngAndWebpHeaders() {
        val jpg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte())
        val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0x00)
        val webp = "RIFF\u0024\u0000\u0000\u0000WEBPVP8 ".toByteArray(Charsets.ISO_8859_1)
        val unknown = "HELLO WORLD".toByteArray(Charsets.UTF_8)

        assertEquals("image/jpeg", TimetableFileParser.sniffImageMimeType(jpg))
        assertEquals("image/png", TimetableFileParser.sniffImageMimeType(png))
        assertEquals("image/webp", TimetableFileParser.sniffImageMimeType(webp))
        assertNull(TimetableFileParser.sniffImageMimeType(unknown))
    }

    @Test
    fun parseImageBytes_sniffsMimeWhenProviderReturnsOctetStream() {
        val jpgBytes = createEncodedImage(400, 300, Bitmap.CompressFormat.JPEG)

        val payload = TimetableFileParser.parseImageBytes(
            fileName = "download_no_ext",
            rawBytes = jpgBytes,
            hintMime = "application/octet-stream"
        )

        assertEquals("image/jpeg", payload.mimeType)
        assertTrue(payload.imageBytes.isNotEmpty())
    }

    @Test
    fun parseImageBytes_resizesOversizedImageWithinMaxDimAndSizeLimit() {
        val largeBytes = createEncodedImage(3200, 2400, Bitmap.CompressFormat.JPEG, quality = 85)

        val payload = TimetableFileParser.parseImageBytes(
            fileName = "huge_photo.jpg",
            rawBytes = largeBytes,
            hintMime = "image/jpeg"
        )

        assertTrue("Expected width <= ${TimetableFileParser.MAX_IMAGE_DIM}, got ${payload.width}", payload.width <= TimetableFileParser.MAX_IMAGE_DIM)
        assertTrue("Expected height <= ${TimetableFileParser.MAX_IMAGE_DIM}, got ${payload.height}", payload.height <= TimetableFileParser.MAX_IMAGE_DIM)
        assertTrue("Expected aspect ratio preserved (~4:3)", payload.width > payload.height)
        assertTrue(payload.imageBytes.isNotEmpty())
        assertTrue(payload.imageBytes.size < TimetableFileParser.MAX_GEMINI_IMAGE_BYTES)
    }

    @Test
    fun parseImageBytes_rejectsEmptyBytesWithClearMessage() {
        try {
            TimetableFileParser.parseImageBytes("empty.jpg", ByteArray(0), "image/jpeg")
            fail("Expected TimetableExtractionException for empty image bytes")
        } catch (e: RuntimeException) {
            assertTrue(e.message.orEmpty().contains("empty", ignoreCase = true))
        }
    }

    @Test
    fun parseImageBytes_rejectsCorruptBytesClaimingToBeImage() {
        val fakeBytes = "Not actually an image file!".toByteArray(Charsets.UTF_8)
        try {
            TimetableFileParser.parseImageBytes("fake.jpg", fakeBytes, "image/jpeg")
            fail("Expected TimetableExtractionException for corrupt image data")
        } catch (e: RuntimeException) {
            assertTrue(
                "Expected clear decode error, got: ${e.message}",
                e.message.orEmpty().contains("decode", ignoreCase = true) ||
                    e.message.orEmpty().contains("corrupt", ignoreCase = true) ||
                    e.message.orEmpty().contains("unsupported", ignoreCase = true)
            )
        }
    }

    @Test
    fun loadImage_readsRealFileUriOnceAndHandlesMissingFileGracefully() = runBlocking {
        val tempFile = File.createTempFile("smartclass_test_", ".png", context.cacheDir)
        try {
            tempFile.writeBytes(createEncodedImage(500, 350, Bitmap.CompressFormat.PNG))
            val uri = Uri.fromFile(tempFile)

            val okResult = TimetableFileParser.loadImage(context, uri)
            assertTrue("Expected loadImage success: ${okResult.exceptionOrNull()}", okResult.isSuccess)
            val payload = okResult.getOrThrow()
            assertEquals("image/png", payload.mimeType)
            assertTrue(payload.imageBytes.isNotEmpty())

            val missingFile = File(context.cacheDir, "does_not_exist_12345.jpg")
            val missingResult = TimetableFileParser.loadImage(context, Uri.fromFile(missingFile))
            assertTrue("Expected failure for missing file", missingResult.isFailure)
            assertNotNull(missingResult.exceptionOrNull()?.message)
        } finally {
            tempFile.delete()
        }
    }

    @Test
    fun parseExtractedJson_parsesValidWeeklyScheduleAndFlagsMissingTimesWithoutInventing() {
        val json = """
            ```json
            {
              "suggestedTitle": "CSE Sem 5",
              "extractionNotes": "Friday last slot time was blurry.",
              "periods": [
                {
                  "weekday": "MONDAY",
                  "periodNumber": 1,
                  "subjectName": "Operating Systems",
                  "facultyName": "Dr. Nair",
                  "roomNumber": "C-101",
                  "startTime24h": "09:00",
                  "endTime24h": "09:50",
                  "periodType": "CLASS",
                  "warning": ""
                },
                {
                  "weekday": "MONDAY",
                  "periodNumber": 0,
                  "subjectName": "Lunch Break",
                  "facultyName": "",
                  "roomNumber": "",
                  "startTime24h": "12:30",
                  "endTime24h": "13:15",
                  "periodType": "LUNCH_BREAK",
                  "warning": ""
                },
                {
                  "weekday": "FRIDAY",
                  "periodNumber": 6,
                  "subjectName": "AI Lab",
                  "facultyName": "Prof. Rao",
                  "roomNumber": "Lab-2",
                  "startTime24h": "",
                  "endTime24h": "",
                  "periodType": "LAB",
                  "warning": "Blurry timing"
                }
              ]
            }
            ```
        """.trimIndent()

        val draft = extractor.parseExtractedJson(json, UploadInputKind.IMAGE.sourceTag)
        assertEquals("CSE Sem 5", draft.suggestedTitle)
        assertEquals(UploadInputKind.IMAGE.sourceTag, draft.sourceType)
        assertEquals(3, draft.periods.size)

        val mondayClass = draft.periods.first { it.subjectName == "Operating Systems" }
        assertEquals(DayOfWeekType.MONDAY.isoValue, mondayClass.dayOfWeek)
        assertEquals(540, mondayClass.startMinutes)
        assertEquals(590, mondayClass.endMinutes)
        assertEquals(PeriodType.CLASS, mondayClass.periodType)
        assertNull(mondayClass.aiWarning)

        val lunch = draft.periods.first { it.subjectName == "Lunch Break" }
        assertEquals(PeriodType.LUNCH_BREAK, lunch.periodType)

        val blurryLab = draft.periods.first { it.subjectName == "AI Lab" }
        assertNull("Missing time must stay null rather than invented", blurryLab.startMinutes)
        assertNull("Missing time must stay null rather than invented", blurryLab.endMinutes)
        assertNotNull(blurryLab.aiWarning)
        assertTrue(blurryLab.aiWarning!!.contains("Blurry timing"))
    }

    @Test
    fun parseExtractedJson_throwsReadableErrorOnMalformedJson() {
        try {
            extractor.parseExtractedJson("not valid json {{{", UploadInputKind.IMAGE.sourceTag)
            fail("Expected TimetableExtractionException for malformed JSON")
        } catch (e: RuntimeException) {
            assertTrue(e.message.orEmpty().contains("JSON", ignoreCase = true))
        }
    }

    @Test
    fun extractedDraft_savesAndPersistsInRoomDatabase() = runBlocking {
        val json = """
            {
              "suggestedTitle": "ECE Sem 3",
              "extractionNotes": "Clear image",
              "periods": [
                {
                  "weekday": "TUESDAY",
                  "periodNumber": 1,
                  "subjectName": "Signals & Systems",
                  "facultyName": "Dr. Mehta",
                  "roomNumber": "E-202",
                  "startTime24h": "10:00",
                  "endTime24h": "10:50",
                  "periodType": "CLASS",
                  "warning": ""
                },
                {
                  "weekday": "WEDNESDAY",
                  "periodNumber": 2,
                  "subjectName": "Digital Electronics",
                  "facultyName": "Prof. Das",
                  "roomNumber": "E-105",
                  "startTime24h": "11:00",
                  "endTime24h": "11:50",
                  "periodType": "CLASS",
                  "warning": ""
                }
              ]
            }
        """.trimIndent()

        val draft = extractor.parseExtractedJson(json, UploadInputKind.IMAGE.sourceTag)
        repo.saveExtractedTimetable(
            title = draft.suggestedTitle,
            sourceType = draft.sourceType,
            drafts = draft.periods,
            replaceActive = true
        )

        val savedTimetable = repo.getActiveTimetableOnce()
        val savedPeriods = repo.getActivePeriodsOnce()
        assertNotNull(savedTimetable)
        assertEquals("ECE Sem 3", savedTimetable!!.name)
        assertEquals(2, savedPeriods.size)
        assertEquals("Signals & Systems", savedPeriods.first { it.dayOfWeek == DayOfWeekType.TUESDAY.isoValue }.subjectName)
        assertEquals("Digital Electronics", savedPeriods.first { it.dayOfWeek == DayOfWeekType.WEDNESDAY.isoValue }.subjectName)
    }
}
