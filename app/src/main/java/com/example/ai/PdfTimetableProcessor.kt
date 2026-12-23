package com.example.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.util.Log
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import java.util.zip.Inflater

private const val PDF_TAG = "PdfTimetableProcessor"

data class PdfRenderedPage(
    val pageNumber: Int, // 1-indexed
    val imageBytes: ByteArray,
    val mimeType: String,
    val width: Int,
    val height: Int
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is PdfRenderedPage) return false
        return pageNumber == other.pageNumber &&
            mimeType == other.mimeType &&
            width == other.width &&
            height == other.height &&
            imageBytes.contentEquals(other.imageBytes)
    }

    override fun hashCode(): Int {
        var result = pageNumber
        result = 31 * result + mimeType.hashCode()
        result = 31 * result + width
        result = 31 * result + height
        result = 31 * result + imageBytes.contentHashCode()
        return result
    }
}

sealed interface PdfContentMode {
    data class SelectableText(
        val extractedText: String,
        val totalPages: Int,
        val previewBitmap: Bitmap?
    ) : PdfContentMode

    data class ScannedPages(
        val pages: List<PdfRenderedPage>,
        val totalPages: Int,
        val blankPagesSkipped: Int,
        val unprocessedPages: Int,
        val previewBitmap: Bitmap?
    ) : PdfContentMode

    data class RawPdfFallback(
        val pdfBytes: ByteArray,
        val totalPages: Int,
        val previewBitmap: Bitmap?
    ) : PdfContentMode
}

object PdfTimetableProcessor {
    internal const val MAX_RENDERED_PAGES = 4
    internal const val MAX_INSPECT_PAGES = 12
    internal const val MAX_RAW_PDF_BYTES = 20 * 1024 * 1024 // 20 MB read limit
    internal const val MAX_RAW_FALLBACK_BYTES = 8 * 1024 * 1024 // Safe inline PDF fallback cap
    private const val RENDER_MAX_DIM = 1536
    private const val PREVIEW_MAX_DIM = 720
    private const val MAX_PAGE_IMAGE_BYTES = 950 * 1024
    private const val MAX_SINGLE_STREAM_INFLATE = 2 * 1024 * 1024
    private const val MAX_TOTAL_EXTRACTED_CHARS = 36_000

    private val TIMETABLE_HINT_KEYWORDS = listOf(
        "monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday",
        "mon", "tue", "wed", "thu", "fri", "sat",
        "timetable", "time table", "schedule", "period", "subject", "faculty",
        "room", "lab", "lunch", "break", "am", "pm"
    )
    private val TIME_PATTERN_REGEX = Regex("\\b\\d{1,2}[:.]\\d{2}\\b")
    private val STREAM_REGEX = Regex("stream\\r?\\n", RegexOption.IGNORE_CASE)
    private val ENDSTREAM_BYTES = "endstream".toByteArray(Charsets.ISO_8859_1)

    fun isValidPdfHeader(bytes: ByteArray): Boolean {
        if (bytes.size < 5) return false
        return bytes[0] == '%'.code.toByte() &&
            bytes[1] == 'P'.code.toByte() &&
            bytes[2] == 'D'.code.toByte() &&
            bytes[3] == 'F'.code.toByte() &&
            bytes[4] == '-'.code.toByte()
    }

    /**
     * Single-pass PDF analyzer:
     * 1. Validates %PDF- header and size.
     * 2. Attempts fast pure-Kotlin selectable text extraction (< 100ms for text PDFs).
     * 3. Uses a temporary cache file (deleted in finally) to count pages and render only
     *    relevant non-blank scanned pages with crisp text resolution.
     */
    fun processPdfBytes(
        context: Context,
        fileName: String,
        pdfBytes: ByteArray,
        onPageProgress: (String) -> Unit = {}
    ): PdfContentMode {
        val startMs = System.currentTimeMillis()
        if (pdfBytes.isEmpty()) {
            throw TimetableExtractionException(
                ExtractionErrorCategory.FILE_UNREADABLE,
                "The selected PDF \"$fileName\" is empty (0 bytes)."
            )
        }
        if (pdfBytes.size > MAX_RAW_PDF_BYTES) {
            throw TimetableExtractionException(
                ExtractionErrorCategory.FILE_TOO_LARGE,
                "\"$fileName\" is ${pdfBytes.size / (1024 * 1024)} MB (limit is ${MAX_RAW_PDF_BYTES / (1024 * 1024)} MB). Please split or export only the timetable pages."
            )
        }
        if (!isValidPdfHeader(pdfBytes)) {
            throw TimetableExtractionException(
                ExtractionErrorCategory.UNSUPPORTED_DOCUMENT,
                "\"$fileName\" is not a valid PDF document. It may be corrupted or renamed."
            )
        }

        onPageProgress("Reading PDF text content...")
        val estimatedPages = estimatePageCountFromBytes(pdfBytes)
        val extractedText = runCatching { extractSelectableText(pdfBytes) }
            .onFailure { Log.w(PDF_TAG, "Selectable text scan failed for $fileName: ${it.message}") }
            .getOrDefault("")
        val hasUsefulText = isUsefulTimetableText(extractedText)
        Log.d(
            PDF_TAG,
            "PDF text scan: name=$fileName, bytes=${pdfBytes.size}, extractedChars=${extractedText.length}, " +
                "useful=$hasUsefulText, estPages=$estimatedPages"
        )

        var tempFile: File? = null
        var pfd: ParcelFileDescriptor? = null
        var renderer: PdfRenderer? = null
        try {
            tempFile = File.createTempFile("smartclass_pdf_", ".pdf", context.cacheDir)
            FileOutputStream(tempFile).use { it.write(pdfBytes) }
            pfd = ParcelFileDescriptor.open(tempFile, ParcelFileDescriptor.MODE_READ_ONLY)
            renderer = PdfRenderer(pfd)
            val totalPages = renderer.pageCount
            if (totalPages <= 0) {
                throw TimetableExtractionException(
                    ExtractionErrorCategory.UNSUPPORTED_DOCUMENT,
                    "\"$fileName\" has no readable pages."
                )
            }

            if (hasUsefulText) {
                val preview = renderPageBitmapSafe(renderer, 0, PREVIEW_MAX_DIM)
                Log.i(
                    PDF_TAG,
                    "PDF fast-path TEXT selected: pages=$totalPages, textChars=${extractedText.length}, " +
                        "ms=${System.currentTimeMillis() - startMs}"
                )
                return PdfContentMode.SelectableText(
                    extractedText = extractedText,
                    totalPages = totalPages,
                    previewBitmap = preview
                )
            }

            // Scanned or image-based PDF: inspect up to MAX_INSPECT_PAGES with tiny thumbnails to skip blanks
            val inspectCount = minOf(totalPages, MAX_INSPECT_PAGES)
            val candidateScores = mutableListOf<Pair<Int, Float>>()
            var blankCount = 0

            for (index in 0 until inspectCount) {
                onPageProgress("Inspecting PDF page ${index + 1} of $totalPages...")
                val density = measurePageInkDensity(renderer, index)
                if (density < 0.004f) {
                    blankCount += 1
                } else {
                    candidateScores.add(index to density)
                }
            }

            val selectedIndices = when {
                candidateScores.isEmpty() -> listOf(0)
                totalPages <= MAX_RENDERED_PAGES -> candidateScores.map { it.first }
                else -> {
                    // Prioritize pages with highest content density, keeping original page order
                    candidateScores
                        .sortedByDescending { it.second }
                        .take(MAX_RENDERED_PAGES)
                        .map { it.first }
                        .sorted()
                }
            }

            val renderedPages = mutableListOf<PdfRenderedPage>()
            var previewBitmap: Bitmap? = null
            for ((idxPos, pageIndex) in selectedIndices.withIndex()) {
                onPageProgress("Rendering PDF page ${pageIndex + 1} of $totalPages (${idxPos + 1}/${selectedIndices.size})...")
                val bitmap = renderPageBitmapSafe(renderer, pageIndex, RENDER_MAX_DIM) ?: continue
                if (previewBitmap == null) {
                    previewBitmap = bitmap
                }
                val bytes = compressPageBitmap(bitmap)
                if (bytes.isNotEmpty()) {
                    renderedPages.add(
                        PdfRenderedPage(
                            pageNumber = pageIndex + 1,
                            imageBytes = bytes,
                            mimeType = "image/jpeg",
                            width = bitmap.width,
                            height = bitmap.height
                        )
                    )
                }
                if (bitmap !== previewBitmap) {
                    bitmap.recycle()
                }
            }

            if (renderedPages.isNotEmpty()) {
                val totalOptBytes = renderedPages.sumOf { it.imageBytes.size }
                val unprocessed = (totalPages - renderedPages.size - blankCount).coerceAtLeast(0)
                Log.i(
                    PDF_TAG,
                    "PDF scanned-pages path: total=$totalPages, rendered=${renderedPages.size}, " +
                        "blankSkipped=$blankCount, unprocessed=$unprocessed, optBytes=$totalOptBytes, " +
                        "ms=${System.currentTimeMillis() - startMs}"
                )
                return PdfContentMode.ScannedPages(
                    pages = renderedPages,
                    totalPages = totalPages,
                    blankPagesSkipped = blankCount,
                    unprocessedPages = unprocessed,
                    previewBitmap = previewBitmap
                )
            }

            // Fallback if PdfRenderer couldn't produce bitmaps
            return fallbackOrReject(fileName, pdfBytes, totalPages, null)
        } catch (se: SecurityException) {
            throw TimetableExtractionException(
                ExtractionErrorCategory.UNSUPPORTED_DOCUMENT,
                "\"$fileName\" is password-protected. Please remove the password or upload screenshots of the timetable.",
                se
            )
        } catch (te: TimetableExtractionException) {
            throw te
        } catch (e: Exception) {
            Log.w(PDF_TAG, "PdfRenderer unavailable/failed for $fileName (${e.message}); using fallback path")
            if (hasUsefulText) {
                return PdfContentMode.SelectableText(
                    extractedText = extractedText,
                    totalPages = estimatedPages.coerceAtLeast(1),
                    previewBitmap = null
                )
            }
            return fallbackOrReject(fileName, pdfBytes, estimatedPages.coerceAtLeast(1), null)
        } finally {
            runCatching { renderer?.close() }
            runCatching { pfd?.close() }
            runCatching { tempFile?.delete() }
        }
    }

    private fun fallbackOrReject(
        fileName: String,
        pdfBytes: ByteArray,
        totalPages: Int,
        preview: Bitmap?
    ): PdfContentMode {
        if (pdfBytes.size <= MAX_RAW_FALLBACK_BYTES) {
            return PdfContentMode.RawPdfFallback(
                pdfBytes = pdfBytes,
                totalPages = totalPages,
                previewBitmap = preview
            )
        }
        throw TimetableExtractionException(
            ExtractionErrorCategory.FILE_TOO_LARGE,
            "\"$fileName\" could not be converted into page images and is too large (${pdfBytes.size / (1024 * 1024)} MB) to send directly. Export only the timetable pages as a smaller PDF or screenshot."
        )
    }

    internal fun isUsefulTimetableText(text: String): Boolean {
        val trimmed = text.trim()
        if (trimmed.length < 40) return false
        val alnumCount = trimmed.count { it.isLetterOrDigit() }
        if (alnumCount < 30) return false
        val readableRatio = trimmed.count { it.code in 32..126 || it == '\n' || it == '\t' }.toFloat() / trimmed.length
        if (readableRatio < 0.72f) return false

        val lower = trimmed.lowercase(Locale.US)
        val keywordHits = TIMETABLE_HINT_KEYWORDS.count { it in lower }
        val timeHits = TIME_PATTERN_REGEX.findAll(lower).count()
        return (keywordHits >= 2 && (timeHits >= 1 || alnumCount >= 60)) ||
            (timeHits >= 3 && alnumCount >= 50) ||
            (alnumCount >= 180 && keywordHits >= 1)
    }

    internal fun extractSelectableText(pdfBytes: ByteArray): String {
        // Fast pure-Kotlin extraction of text operators inside FlateDecode or uncompressed PDF streams.
        val rawLatin1 = String(pdfBytes, Charsets.ISO_8859_1)
        val collected = StringBuilder()
        var totalInflated = 0

        var searchStart = 0
        while (searchStart < rawLatin1.length && collected.length < MAX_TOTAL_EXTRACTED_CHARS) {
            val match = STREAM_REGEX.find(rawLatin1, searchStart) ?: break
            val streamDataStart = match.range.last + 1
            val endStreamIndex = indexOfBytes(pdfBytes, ENDSTREAM_BYTES, streamDataStart)
            if (endStreamIndex < 0) break

            val headerStart = (match.range.first - 320).coerceAtLeast(0)
            val dictHeader = rawLatin1.substring(headerStart, match.range.first)

            // Skip obvious binary image/font/metadata streams for speed
            val isSkippedStream = dictHeader.contains("/Subtype /Image", ignoreCase = true) ||
                dictHeader.contains("/Subtype/Image", ignoreCase = true) ||
                dictHeader.contains("/Type /Metadata", ignoreCase = true) ||
                dictHeader.contains("/Type/Metadata", ignoreCase = true)

            if (!isSkippedStream) {
                var streamEnd = endStreamIndex
                while (streamEnd > streamDataStart && (pdfBytes[streamEnd - 1] == '\n'.code.toByte() || pdfBytes[streamEnd - 1] == '\r'.code.toByte())) {
                    streamEnd--
                }
                val sliceLen = streamEnd - streamDataStart
                if (sliceLen in 1..(MAX_SINGLE_STREAM_INFLATE * 2)) {
                    val isFlate = dictHeader.contains("/FlateDecode", ignoreCase = true)
                    val decodedStreamBytes = if (isFlate) {
                        val remainingBudget = (MAX_SINGLE_STREAM_INFLATE * 4 - totalInflated).coerceAtMost(MAX_SINGLE_STREAM_INFLATE)
                        if (remainingBudget <= 0) break
                        inflateSafe(pdfBytes, streamDataStart, sliceLen, remainingBudget)?.also {
                            totalInflated += it.size
                        }
                    } else {
                        pdfBytes.copyOfRange(streamDataStart, streamEnd)
                    }

                    if (decodedStreamBytes != null && decodedStreamBytes.isNotEmpty()) {
                        val textChunk = parsePdfTextOperators(String(decodedStreamBytes, Charsets.ISO_8859_1))
                        if (textChunk.isNotBlank()) {
                            if (collected.isNotEmpty()) collected.append('\n')
                            collected.append(textChunk)
                        }
                    }
                }
            }
            searchStart = (endStreamIndex + ENDSTREAM_BYTES.size).coerceAtLeast(streamDataStart + 1)
        }

        return collected.toString()
            .replace(Regex("[ \\t]{2,}"), " ")
            .replace(Regex("\\n{3,}"), "\n\n")
            .trim()
            .take(MAX_TOTAL_EXTRACTED_CHARS)
    }

    private fun parsePdfTextOperators(streamText: String): String {
        // Quick guard: only scan streams containing BT..ET or text show operators
        if (!streamText.contains("Tj") && !streamText.contains("TJ")) return ""
        val out = StringBuilder()
        var i = 0
        val len = streamText.length
        while (i < len) {
            val ch = streamText[i]
            when (ch) {
                '(' -> {
                    val sb = StringBuilder()
                    i++
                    var depth = 1
                    while (i < len && depth > 0) {
                        val c = streamText[i]
                        if (c == '\\' && i + 1 < len) {
                            i++
                            when (val esc = streamText[i]) {
                                'n' -> sb.append('\n')
                                'r' -> sb.append(' ')
                                't' -> sb.append(' ')
                                'b', 'f' -> Unit
                                '(', ')', '\\' -> sb.append(esc)
                                in '0'..'7' -> {
                                    var octal = esc.digitToInt()
                                    var digits = 1
                                    while (digits < 3 && i + 1 < len && streamText[i + 1] in '0'..'7') {
                                        i++
                                        octal = octal * 8 + streamText[i].digitToInt()
                                        digits++
                                    }
                                    if (octal in 32..126) sb.append(octal.toChar())
                                }
                                else -> sb.append(esc)
                            }
                        } else if (c == '(') {
                            depth++
                            sb.append(c)
                        } else if (c == ')') {
                            depth--
                            if (depth > 0) sb.append(c)
                        } else {
                            sb.append(c)
                        }
                        i++
                    }
                    val token = sb.toString()
                    if (token.isNotBlank()) {
                        out.append(token).append(' ')
                    }
                }
                'T' -> {
                    if (i + 1 < len && (streamText[i + 1] == 'd' || streamText[i + 1] == 'D' || streamText[i + 1] == '*')) {
                        if (out.isNotEmpty() && out.last() != '\n') out.append('\n')
                        i += 2
                    } else {
                        i++
                    }
                }
                else -> i++
            }
        }
        return out.toString().trim()
    }

    private fun inflateSafe(source: ByteArray, offset: Int, length: Int, maxOutputBytes: Int): ByteArray? {
        val inflater = Inflater()
        return try {
            inflater.setInput(source, offset, length)
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            var total = 0
            while (!inflater.finished()) {
                val count = inflater.inflate(buffer)
                if (count == 0) {
                    if (inflater.needsInput() || inflater.needsDictionary()) break
                }
                total += count
                if (total > maxOutputBytes) {
                    return null
                }
                output.write(buffer, 0, count)
            }
            output.toByteArray()
        } catch (_: Exception) {
            null
        } finally {
            inflater.end()
        }
    }

    private fun indexOfBytes(haystack: ByteArray, needle: ByteArray, startIndex: Int): Int {
        if (needle.isEmpty() || startIndex >= haystack.size) return -1
        val lastStart = haystack.size - needle.size
        outer@ for (i in startIndex..lastStart) {
            for (j in needle.indices) {
                if (haystack[i + j] != needle[j]) continue@outer
            }
            return i
        }
        return -1
    }

    private fun estimatePageCountFromBytes(bytes: ByteArray): Int {
        val text = String(bytes, Charsets.ISO_8859_1)
        val count = Regex("/Type\\s*/Page(?!s)\\b").findAll(text).count()
        return count.coerceAtLeast(1)
    }

    private fun measurePageInkDensity(renderer: PdfRenderer, pageIndex: Int): Float {
        return runCatching {
            renderer.openPage(pageIndex).use { page ->
                val maxEdge = 160f
                val scale = maxEdge / maxOf(page.width, page.height).coerceAtLeast(1)
                val w = (page.width * scale).toInt().coerceAtLeast(1)
                val h = (page.height * scale).toInt().coerceAtLeast(1)
                val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                try {
                    bmp.eraseColor(Color.WHITE)
                    page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    val pixels = IntArray(w * h)
                    bmp.getPixels(pixels, 0, w, 0, 0, w, h)
                    var darkCount = 0
                    for (px in pixels) {
                        val r = Color.red(px)
                        val g = Color.green(px)
                        val b = Color.blue(px)
                        if (r < 242 || g < 242 || b < 242) darkCount++
                    }
                    darkCount.toFloat() / pixels.size.coerceAtLeast(1)
                } finally {
                    bmp.recycle()
                }
            }
        }.getOrDefault(1f)
    }

    private fun renderPageBitmapSafe(renderer: PdfRenderer, pageIndex: Int, maxDim: Int): Bitmap? {
        return runCatching {
            renderer.openPage(pageIndex).use { page ->
                val scale = maxDim.toFloat() / maxOf(page.width, page.height).coerceAtLeast(1)
                val w = (page.width * scale).toInt().coerceAtLeast(1)
                val h = (page.height * scale).toInt().coerceAtLeast(1)
                val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                bmp.eraseColor(Color.WHITE)
                page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                bmp
            }
        }.onFailure { err ->
            Log.w(PDF_TAG, "Failed rendering PDF page ${pageIndex + 1}: ${err.message}")
        }.getOrNull()
    }

    private fun compressPageBitmap(bitmap: Bitmap): ByteArray {
        for (quality in listOf(84, 76, 68)) {
            val out = ByteArrayOutputStream()
            if (bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)) {
                val bytes = out.toByteArray()
                if (bytes.isNotEmpty() && (bytes.size <= MAX_PAGE_IMAGE_BYTES || quality == 68)) {
                    return bytes
                }
            }
        }
        return ByteArray(0)
    }
}
