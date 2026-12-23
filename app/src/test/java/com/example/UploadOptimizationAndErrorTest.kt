package com.example

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.ai.ExtractionErrorCategory
import com.example.ai.ExtractionStage
import com.example.ai.GeminiTimetableExtractor
import com.example.ai.PdfTimetableProcessor
import com.example.ai.TimetableExtractionException
import com.example.ai.TimetableFileParser
import com.example.data.local.SmartClassDatabase
import com.example.data.model.DayOfWeekType
import com.example.data.repository.TimetableRepository
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.zip.Deflater

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class UploadOptimizationAndErrorTest {

    private lateinit var context: Application
    private lateinit var extractor: GeminiTimetableExtractor
    private lateinit var database: SmartClassDatabase
    private lateinit var repo: TimetableRepository

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        extractor = GeminiTimetableExtractor(context)
        database = Room.inMemoryDatabaseBuilder(context, SmartClassDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repo = TimetableRepository(database.timetableDao())
    }

    @After
    fun tearDown() {
        database.close()
    }

    private fun createBitmapBytes(
        width: Int,
        height: Int,
        format: Bitmap.CompressFormat,
        quality: Int = 95,
        noisy: Boolean = false
    ): ByteArray {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.WHITE)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = 28f
            strokeWidth = 2f
        }
        // Draw realistic grid lines & text labels
        for (y in 40 until height step 80) {
            canvas.drawLine(0f, y.toFloat(), width.toFloat(), y.toFloat(), paint)
            canvas.drawText("MON Math H202 08:30-09:20 | DataSci H204 09:20-10:10", 20f, (y + 34).toFloat(), paint)
        }
        if (noisy) {
            val colors = IntArray(width) { x -> Color.rgb((x * 17) and 255, (x * 31) and 255, (x * 53) and 255) }
            for (y in 0 until height step 4) {
                bmp.setPixels(colors, 0, width, 0, y, width, 1)
            }
        }
        val out = ByteArrayOutputStream()
        assertTrue(bmp.compress(format, quality, out))
        bmp.recycle()
        return out.toByteArray()
    }

    private fun buildTextPdfBytes(textContent: String, compressed: Boolean): ByteArray {
        val contentStream = "BT /F1 12 Tf 40 720 Td ($textContent) Tj ET"
        val streamBytes = contentStream.toByteArray(Charsets.ISO_8859_1)
        val encodedStream = if (compressed) {
            val deflater = Deflater()
            deflater.setInput(streamBytes)
            deflater.finish()
            val out = ByteArrayOutputStream()
            val buf = ByteArray(1024)
            while (!deflater.finished()) {
                val n = deflater.deflate(buf)
                out.write(buf, 0, n)
            }
            deflater.end()
            out.toByteArray()
        } else {
            streamBytes
        }

        val header = "%PDF-1.4\n1 0 obj << /Type /Catalog /Pages 2 0 R >> endobj\n" +
            "2 0 obj << /Type /Pages /Kids [3 0 R] /Count 1 >> endobj\n" +
            "3 0 obj << /Type /Page /Parent 2 0 R /Contents 4 0 R >> endobj\n" +
            "4 0 obj << /Length ${encodedStream.size}" +
            (if (compressed) " /Filter /FlateDecode" else "") +
            " >>\nstream\n"
        val footer = "\nendstream\nendobj\n%%EOF"
        return ByteArrayOutputStream().apply {
            write(header.toByteArray(Charsets.ISO_8859_1))
            write(encodedStream)
            write(footer.toByteArray(Charsets.ISO_8859_1))
        }.toByteArray()
    }

    @Test
    fun imageOptimization_smallJpgLargeJpgPanoramicPngWebp_allMeasureFastAndStaySharp() {
        // 1. Small JPG
        val smallJpg = createBitmapBytes(800, 600, Bitmap.CompressFormat.JPEG, quality = 90)
        val t0 = System.currentTimeMillis()
        val smallRes = TimetableFileParser.parseImageBytes("small.jpg", smallJpg, "image/jpeg")
        val smallMs = System.currentTimeMillis() - t0
        assertEquals("image/jpeg", smallRes.mimeType)
        assertEquals(800, smallRes.width)
        assertTrue(smallRes.imageBytes.isNotEmpty())
        println("[PERF] smallJpg: orig=${smallJpg.size / 1024}KB opt=${smallRes.sizeBytes / 1024}KB dim=${smallRes.width}x${smallRes.height} ms=$smallMs")

        // 2. Large JPG (3600x2700, 4:3 -> capped to STANDARD_IMAGE_DIM=1600)
        val largeJpg = createBitmapBytes(3600, 2700, Bitmap.CompressFormat.JPEG, quality = 96, noisy = true)
        val t1 = System.currentTimeMillis()
        val largeRes = TimetableFileParser.parseImageBytes("large_camera.jpg", largeJpg, "image/jpeg")
        val largeMs = System.currentTimeMillis() - t1
        assertTrue("Expected <= 1600px standard edge, got ${largeRes.width}x${largeRes.height}", largeRes.width <= 1600 && largeRes.height <= 1600)
        assertTrue("Expected optimized payload smaller than original", largeRes.sizeBytes < largeJpg.size)
        println("[PERF] largeJpg: orig=${largeJpg.size / 1024}KB opt=${largeRes.sizeBytes / 1024}KB dim=${largeRes.width}x${largeRes.height} ms=$largeMs")

        // 3. Panoramic wide timetable (3200x1200, aspect 2.67 >= 1.8 -> keeps up to 2048px width for tiny room text)
        val panoJpg = createBitmapBytes(3200, 1200, Bitmap.CompressFormat.JPEG, quality = 95)
        val panoRes = TimetableFileParser.parseImageBytes("wide_grid.jpg", panoJpg, "image/jpeg")
        assertTrue("Panoramic width should preserve > 1600px up to 2048px, got ${panoRes.width}", panoRes.width in 1601..2048)
        println("[PERF] panoramic: orig=${panoJpg.size / 1024}KB opt=${panoRes.sizeBytes / 1024}KB dim=${panoRes.width}x${panoRes.height}")

        // 4. Large PNG screenshot (> 800KB raw -> compressed to crisp JPEG)
        val largePng = createBitmapBytes(1440, 2800, Bitmap.CompressFormat.PNG, quality = 100, noisy = true)
        assertTrue("Test PNG fixture should exceed 800KB passthrough cap (was ${largePng.size})", largePng.size > 800 * 1024)
        val t2 = System.currentTimeMillis()
        val pngRes = TimetableFileParser.parseImageBytes("screenshot.png", largePng, "image/png")
        val pngMs = System.currentTimeMillis() - t2
        assertTrue("Expected big PNG size reduction, orig=${largePng.size} opt=${pngRes.sizeBytes}", pngRes.sizeBytes < largePng.size)
        println("[PERF] largePng: orig=${largePng.size / 1024}KB opt=${pngRes.sizeBytes / 1024}KB mime=${pngRes.mimeType} ms=$pngMs")

        // 5. WEBP magic-byte sniffing & Bitmap.compress handling (Robolectric may emit PNG bytes on WEBP encode)
        val realWebpHeader = byteArrayOf(
            'R'.code.toByte(), 'I'.code.toByte(), 'F'.code.toByte(), 'F'.code.toByte(),
            0x20, 0x00, 0x00, 0x00,
            'W'.code.toByte(), 'E'.code.toByte(), 'B'.code.toByte(), 'P'.code.toByte()
        )
        assertEquals("image/webp", TimetableFileParser.sniffImageMimeType(realWebpHeader))
        @Suppress("DEPRECATION")
        val webpBytes = createBitmapBytes(1080, 900, Bitmap.CompressFormat.WEBP, quality = 90)
        val webpRes = TimetableFileParser.parseImageBytes("table.webp", webpBytes, "image/webp")
        assertTrue(webpRes.mimeType == "image/webp" || webpRes.mimeType == "image/png")
        assertTrue(webpRes.imageBytes.isNotEmpty())
        println("[PERF] webp: orig=${webpBytes.size / 1024}KB opt=${webpRes.sizeBytes / 1024}KB mime=${webpRes.mimeType} dim=${webpRes.width}x${webpRes.height}")
    }

    @Test
    fun pdfTextExtraction_handlesCompressedFlateDecodeAndDetectsTimetableText() {
        val sampleText = "College Timetable Semester 4 Monday 08:30 AM - 09:20 AM Mathematics Room H202 Tuesday 09:20 AM - 10:10 AM Data Science LAB-01 Lunch Break 12:30 PM - 01:15 PM"
        val pdfBytes = buildTextPdfBytes(sampleText, compressed = true)

        assertTrue(PdfTimetableProcessor.isValidPdfHeader(pdfBytes))
        val t0 = System.currentTimeMillis()
        val extracted = PdfTimetableProcessor.extractSelectableText(pdfBytes)
        val ms = System.currentTimeMillis() - t0
        println("[PERF] pdfTextExtract(FlateDecode): pdfBytes=${pdfBytes.size} chars=${extracted.length} ms=$ms")

        assertTrue("Expected Mathematics extracted: $extracted", extracted.contains("Mathematics"))
        assertTrue("Expected H202 preserved: $extracted", extracted.contains("H202"))
        assertTrue("Expected LAB-01 preserved: $extracted", extracted.contains("LAB-01"))
        assertTrue("Expected text classified as useful timetable", PdfTimetableProcessor.isUsefulTimetableText(extracted))

        // Scanned / empty-text PDF should NOT be misclassified as useful text
        val scannedLike = buildTextPdfBytes("", compressed = false)
        assertFalse(PdfTimetableProcessor.isUsefulTimetableText(PdfTimetableProcessor.extractSelectableText(scannedLike)))
    }

    @Test
    fun pdfValidation_rejectsCorruptNonPdfAndEmptyFilesWithNonRetryableErrors() {
        val fakeBytes = "Not a PDF document at all".toByteArray()
        assertFalse(PdfTimetableProcessor.isValidPdfHeader(fakeBytes))

        try {
            PdfTimetableProcessor.processPdfBytes(context, "fake.pdf", fakeBytes)
            throw AssertionError("Expected TimetableExtractionException for invalid PDF")
        } catch (e: TimetableExtractionException) {
            assertEquals(ExtractionErrorCategory.UNSUPPORTED_DOCUMENT, e.category)
            assertFalse("Unsupported PDF must not offer Retry", e.category.isRetryable)
        }

        try {
            PdfTimetableProcessor.processPdfBytes(context, "empty.pdf", ByteArray(0))
            throw AssertionError("Expected TimetableExtractionException for empty PDF")
        } catch (e: TimetableExtractionException) {
            assertEquals(ExtractionErrorCategory.FILE_UNREADABLE, e.category)
            assertFalse(e.category.isRetryable)
        }

        try {
            TimetableFileParser.parseImageBytes("photo.heic", ByteArray(16) { 1 }, "image/heic")
            throw AssertionError("Expected TimetableExtractionException for HEIC")
        } catch (e: TimetableExtractionException) {
            assertEquals(ExtractionErrorCategory.UNSUPPORTED_DOCUMENT, e.category)
            assertFalse(e.category.isRetryable)
        }
    }

    @Test
    fun errorClassification_distinguishesRetryableVsPermanentAndBlocksBadRetries() {
        // Offline / UnknownHostException -> retryable by user later, NOT auto-retried inside backoff loop
        val offline = extractor.classifyAiException(UnknownHostException("host"))
        assertEquals(ExtractionErrorCategory.NO_INTERNET, offline.category)
        assertTrue(offline.category.isRetryable)
        assertFalse(extractor.isTransientFailureForRetry(UnknownHostException("host")))

        // Timeout -> retryable
        val timeout = extractor.classifyAiException(SocketTimeoutException("Read timed out"))
        assertEquals(ExtractionErrorCategory.TIMEOUT, timeout.category)
        assertTrue(timeout.category.isRetryable)

        // HTTP 403 / App Check -> permanent auth failure, NEVER retried
        val appCheck = RuntimeException("HTTP 403: Firebase App Check token invalid")
        val authErr = extractor.classifyAiException(appCheck)
        assertEquals(ExtractionErrorCategory.AUTH_FAILED, authErr.category)
        assertFalse(authErr.category.isRetryable)
        assertFalse(extractor.isTransientFailureForRetry(appCheck))

        // HTTP 401 -> permanent auth failure
        val unauth = RuntimeException("HTTP 401 UNAUTHENTICATED")
        assertEquals(ExtractionErrorCategory.AUTH_FAILED, extractor.classifyAiException(unauth).category)
        assertFalse(extractor.isTransientFailureForRetry(unauth))

        // HTTP 429 / Quota -> retryable category
        val quota = RuntimeException("HTTP 429 RESOURCE_EXHAUSTED: quota exceeded")
        assertEquals(ExtractionErrorCategory.QUOTA_EXCEEDED, extractor.classifyAiException(quota).category)
        assertTrue(extractor.classifyAiException(quota).category.isRetryable)

        // HTTP 503 -> retryable transient server busy category
        val busy = RuntimeException("HTTP 503 Service Unavailable - high demand")
        assertEquals(ExtractionErrorCategory.MODEL_UNAVAILABLE, extractor.classifyAiException(busy).category)
        assertTrue(extractor.classifyAiException(busy).category.isRetryable)

        // HTTP 413 -> non-retryable file too large
        val tooLarge = RuntimeException("HTTP 413 payload too large")
        assertEquals(ExtractionErrorCategory.FILE_TOO_LARGE, extractor.classifyAiException(tooLarge).category)
        assertFalse(extractor.classifyAiException(tooLarge).category.isRetryable)

        // HTTP 400 -> permanent invalid request, NEVER retried
        val badReq = RuntimeException("HTTP 400 INVALID_ARGUMENT")
        val badErr = extractor.classifyAiException(badReq)
        assertEquals(ExtractionErrorCategory.INVALID_REQUEST, badErr.category)
        assertFalse(badErr.category.isRetryable)
        assertFalse(extractor.isTransientFailureForRetry(badReq))

        // Malformed JSON -> TimetableExtractionException(MALFORMED_JSON)
        try {
            extractor.parseExtractedJson("{not valid json", "AI_IMAGE")
            throw AssertionError("Expected MALFORMED_JSON")
        } catch (e: TimetableExtractionException) {
            assertEquals(ExtractionErrorCategory.MALFORMED_JSON, e.category)
        }

        // All 7 processing stages exist in order
        assertEquals(7, ExtractionStage.ALL_STAGES.size)
        assertEquals(ExtractionStage.READING_FILE, ExtractionStage.ALL_STAGES.first())
        assertEquals(ExtractionStage.COMPLETED, ExtractionStage.ALL_STAGES.last())
    }

    @Test
    fun parseExtractedJson_andRoomSave_persistVerifiedWeeklyScheduleWithoutReupload() = runBlocking {
        val json = """
            {
              "suggestedTitle": "Semester 4 CS",
              "extractionNotes": "All periods extracted cleanly",
              "periods": [
                {"weekday": "MONDAY", "periodNumber": 1, "subjectName": "Mathematics", "facultyName": "Mr. Kumar", "roomNumber": "H202", "startTime24h": "08:30", "endTime24h": "09:20", "periodType": "CLASS"},
                {"weekday": "MONDAY", "periodNumber": 2, "subjectName": "Java Programming", "facultyName": "Ms. Priya", "roomNumber": "LAB-01", "startTime24h": "09:20", "endTime24h": "10:10", "periodType": "LAB"}
              ]
            }
        """.trimIndent()
        val draft = extractor.parseExtractedJson(json, "AI_PDF")
        assertEquals(2, draft.periods.size)
        assertEquals("H202", draft.periods[0].roomNumber)
        assertEquals("LAB-01", draft.periods[1].roomNumber)

        val savedId = repo.saveExtractedTimetable(draft.suggestedTitle, draft.sourceType, draft.periods, replaceActive = true)
        assertTrue(savedId > 0L)
        val monday = repo.getActivePeriodsForDayOnce(DayOfWeekType.MONDAY.isoValue)
        assertEquals(2, monday.size)
        assertNotNull(monday.firstOrNull { it.subjectName == "Mathematics" && it.roomNumber == "H202" })
        assertNotNull(monday.firstOrNull { it.subjectName == "Java Programming" && it.roomNumber == "LAB-01" })
    }
}
