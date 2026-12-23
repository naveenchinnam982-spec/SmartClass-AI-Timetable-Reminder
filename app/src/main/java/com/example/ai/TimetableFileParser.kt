package com.example.ai

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import android.util.Xml
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.FileNotFoundException
import java.io.InputStream
import java.util.zip.ZipInputStream

private const val PARSER_TAG = "TimetableFileParser"

enum class UploadInputKind(val label: String, val sourceTag: String) {
    IMAGE("Image / Screenshot", "AI_IMAGE"),
    PDF("PDF Document", "AI_PDF"),
    EXCEL("Excel / CSV", "AI_EXCEL"),
    TEXT("Timetable Text", "AI_TEXT")
}

sealed class ParsedUploadPayload {
    data class ImagePayload(
        val fileName: String,
        val bitmap: Bitmap,
        val imageBytes: ByteArray,
        val mimeType: String,
        val width: Int = bitmap.width,
        val height: Int = bitmap.height,
        val sizeBytes: Long = imageBytes.size.toLong(),
        val originalSizeBytes: Long = sizeBytes,
        val readMs: Long = 0L,
        val optimizeMs: Long = 0L
    ) : ParsedUploadPayload() {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is ImagePayload) return false
            return fileName == other.fileName &&
                mimeType == other.mimeType &&
                width == other.width &&
                height == other.height &&
                sizeBytes == other.sizeBytes &&
                imageBytes.contentEquals(other.imageBytes)
        }

        override fun hashCode(): Int {
            var result = fileName.hashCode()
            result = 31 * result + mimeType.hashCode()
            result = 31 * result + width
            result = 31 * result + height
            result = 31 * result + sizeBytes.hashCode()
            result = 31 * result + imageBytes.contentHashCode()
            return result
        }
    }

    data class PdfPayload(
        val fileName: String,
        val contentMode: PdfContentMode,
        val originalSizeBytes: Long,
        val readMs: Long = 0L,
        val optimizeMs: Long = 0L
    ) : ParsedUploadPayload() {
        val previewBitmap: Bitmap?
            get() = when (contentMode) {
                is PdfContentMode.SelectableText -> contentMode.previewBitmap
                is PdfContentMode.ScannedPages -> contentMode.previewBitmap
                is PdfContentMode.RawPdfFallback -> contentMode.previewBitmap
            }

        val totalPages: Int
            get() = when (contentMode) {
                is PdfContentMode.SelectableText -> contentMode.totalPages
                is PdfContentMode.ScannedPages -> contentMode.totalPages
                is PdfContentMode.RawPdfFallback -> contentMode.totalPages
            }

        val processedPages: Int
            get() = when (contentMode) {
                is PdfContentMode.SelectableText -> contentMode.totalPages
                is PdfContentMode.ScannedPages -> contentMode.pages.size
                is PdfContentMode.RawPdfFallback -> contentMode.totalPages
            }

        val optimizedSizeBytes: Long
            get() = when (contentMode) {
                is PdfContentMode.SelectableText -> contentMode.extractedText.toByteArray(Charsets.UTF_8).size.toLong()
                is PdfContentMode.ScannedPages -> contentMode.pages.sumOf { it.imageBytes.size.toLong() }
                is PdfContentMode.RawPdfFallback -> contentMode.pdfBytes.size.toLong()
            }

        val processingSummary: String
            get() = when (contentMode) {
                is PdfContentMode.SelectableText ->
                    "$totalPages page${if (totalPages == 1) "" else "s"} • Selectable text extracted"
                is PdfContentMode.ScannedPages -> {
                    val skippedNote = if (contentMode.blankPagesSkipped > 0) ", ${contentMode.blankPagesSkipped} blank skipped" else ""
                    "${contentMode.pages.size} of $totalPages page${if (totalPages == 1) "" else "s"} scanned$skippedNote"
                }
                is PdfContentMode.RawPdfFallback ->
                    "$totalPages page${if (totalPages == 1) "" else "s"} • Direct PDF upload"
            }
    }

    data class TextPayload(
        val fileName: String,
        val kind: UploadInputKind,
        val extractedText: String,
        val originalSizeBytes: Long = extractedText.toByteArray(Charsets.UTF_8).size.toLong(),
        val readMs: Long = 0L
    ) : ParsedUploadPayload()
}

object TimetableFileParser {
    internal const val MAX_IMAGE_DIM = 2048 // Upper cap for very wide/tall dense timetables
    internal const val STANDARD_IMAGE_DIM = 1600 // Crisp text-sharp target for typical photos & screenshots
    private const val MAX_RAW_IMAGE_BYTES = 25 * 1024 * 1024 // 25 MB raw read limit
    private const val MAX_PASSTHROUGH_JPG_WEBP_BYTES = 900 * 1024 // Fast untouched passthrough under 900 KB
    private const val MAX_PASSTHROUGH_PNG_BYTES = 800 * 1024 // Keep small crisp PNG screenshots lossless
    private const val MAX_TARGET_UPLOAD_IMAGE_BYTES = 1400 * 1024 // ~1.4 MB target keeps text razor-sharp & fast
    internal const val MAX_GEMINI_IMAGE_BYTES = 19 * 1024 * 1024 // Safely below 20 MB inline limit
    private const val MAX_SPREADSHEET_BYTES = 15 * 1024 * 1024

    val SUPPORTED_IMAGE_MIME_TYPES = setOf("image/jpeg", "image/png", "image/webp")

    fun getDisplayName(context: Context, uri: Uri): String {
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (idx >= 0) {
                            val name = cursor.getString(idx)
                            if (!name.isNullOrBlank()) return name
                        }
                    }
                }
        }.onFailure { err ->
            Log.w(PARSER_TAG, "Could not query display name for uri scheme=${uri.scheme}: ${err.message}")
        }
        return uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() } ?: "Selected file"
    }

    private fun tryTakePersistableReadPermission(context: Context, uri: Uri) {
        if (uri.scheme != "content") return
        try {
            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        } catch (_: SecurityException) {
            // Normal for PickVisualMedia and temporary one-shot URIs; read immediately via ContentResolver.
        } catch (_: UnsupportedOperationException) {
            // Provider does not support persistable permissions.
        } catch (_: IllegalArgumentException) {
            // Ignore provider-specific argument issues.
        }
    }

    suspend fun loadImage(context: Context, uri: Uri): Result<ParsedUploadPayload.ImagePayload> =
        withContext(Dispatchers.IO) {
            try {
                val readStart = System.currentTimeMillis()
                tryTakePersistableReadPermission(context, uri)
                val fileName = getDisplayName(context, uri)
                val hintMime = runCatching { context.contentResolver.getType(uri) }.getOrNull()

                val rawBytes = readUriBytes(context, uri, MAX_RAW_IMAGE_BYTES, "image")
                val readMs = System.currentTimeMillis() - readStart

                val optStart = System.currentTimeMillis()
                val payload = parseImageBytes(
                    fileName = fileName,
                    rawBytes = rawBytes,
                    hintMime = hintMime,
                    readMs = readMs
                ).let { parsed ->
                    parsed.copy(optimizeMs = System.currentTimeMillis() - optStart)
                }

                Log.i(
                    PARSER_TAG,
                    "loadImage done: mime=${payload.mimeType}, dim=${payload.width}x${payload.height}, " +
                        "origKB=${rawBytes.size / 1024}, optKB=${payload.imageBytes.size / 1024}, " +
                        "readMs=$readMs, optMs=${payload.optimizeMs}"
                )
                Result.success(payload)
            } catch (oom: OutOfMemoryError) {
                Log.e(PARSER_TAG, "OutOfMemoryError loading image from uri scheme=${uri.scheme}", oom)
                Result.failure(
                    TimetableExtractionException(
                        ExtractionErrorCategory.FILE_TOO_LARGE,
                        "This image is too large to process in memory. Try a screenshot or lower-resolution image.",
                        oom
                    )
                )
            } catch (e: SecurityException) {
                Log.e(PARSER_TAG, "Permission denied reading image URI", e)
                Result.failure(
                    TimetableExtractionException(
                        ExtractionErrorCategory.FILE_UNREADABLE,
                        "Permission denied to read this image. Please select it again from Gallery or Files.",
                        e
                    )
                )
            } catch (e: FileNotFoundException) {
                Log.e(PARSER_TAG, "Selected image file not found or inaccessible", e)
                Result.failure(
                    TimetableExtractionException(
                        ExtractionErrorCategory.FILE_UNREADABLE,
                        "This image could not be found or was moved/deleted. Please pick another image.",
                        e
                    )
                )
            } catch (e: Exception) {
                Log.e(PARSER_TAG, "Failed to load image: ${e.message}", e)
                Result.failure(e)
            }
        }

    internal fun parseImageBytes(
        fileName: String,
        rawBytes: ByteArray,
        hintMime: String? = null,
        readMs: Long = 0L
    ): ParsedUploadPayload.ImagePayload {
        if (rawBytes.isEmpty()) {
            throw TimetableExtractionException(
                ExtractionErrorCategory.FILE_UNREADABLE,
                "The selected image file is empty (0 bytes). Please choose another image."
            )
        }
        if (rawBytes.size > MAX_RAW_IMAGE_BYTES) {
            throw TimetableExtractionException(
                ExtractionErrorCategory.FILE_TOO_LARGE,
                "Image is too large (limit is ${MAX_RAW_IMAGE_BYTES / (1024 * 1024)} MB). Try a screenshot or smaller image."
            )
        }

        val sniffedMime = sniffImageMimeType(rawBytes)
        val normalizedHint = normalizeImageMime(hintMime, fileName)
        if (sniffedMime == null) {
            val (category, detail) = when {
                hintMime?.lowercase()?.contains("heic") == true ||
                    hintMime?.lowercase()?.contains("heif") == true ||
                    fileName.lowercase().endsWith(".heic") ||
                    fileName.lowercase().endsWith(".heif") ->
                    ExtractionErrorCategory.UNSUPPORTED_DOCUMENT to
                        "HEIC/HEIF photos are not supported directly. Please take a screenshot or convert \"$fileName\" to JPG/PNG."
                PdfTimetableProcessor.isValidPdfHeader(rawBytes) ||
                    hintMime?.lowercase() == "application/pdf" ||
                    fileName.lowercase().endsWith(".pdf") ->
                    ExtractionErrorCategory.UNSUPPORTED_DOCUMENT to
                        "\"$fileName\" is a PDF document. Please select it using the PDF Document button instead."
                normalizedHint != null ->
                    ExtractionErrorCategory.FILE_UNREADABLE to
                        "Could not verify \"$fileName\" as a valid image. The file may be corrupted or not actually a JPG/PNG/WEBP."
                else ->
                    ExtractionErrorCategory.UNSUPPORTED_DOCUMENT to
                        "Unsupported image format for \"$fileName\". Please choose a JPG, JPEG, PNG, or WEBP timetable image."
            }
            throw TimetableExtractionException(category, detail)
        }

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, bounds)
        val outMime = normalizeImageMime(bounds.outMimeType, null)
        val resolvedMime = outMime ?: sniffedMime

        if (resolvedMime !in SUPPORTED_IMAGE_MIME_TYPES) {
            throw TimetableExtractionException(
                ExtractionErrorCategory.UNSUPPORTED_DOCUMENT,
                "Format \"$resolvedMime\" is not directly supported. Please save or screenshot your timetable as JPG, PNG, or WEBP."
            )
        }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            throw TimetableExtractionException(
                ExtractionErrorCategory.FILE_UNREADABLE,
                "Could not decode \"$fileName\" as an image. The file may be corrupted or unsupported."
            )
        }

        // Preserve extra resolution on very wide/tall panoramic timetable grids so tiny room codes stay crisp
        val maxSide = maxOf(bounds.outWidth, bounds.outHeight)
        val minSide = minOf(bounds.outWidth, bounds.outHeight).coerceAtLeast(1)
        val aspectRatio = maxSide.toFloat() / minSide.toFloat()
        val targetMaxDim = if (aspectRatio >= 1.8f) MAX_IMAGE_DIM else STANDARD_IMAGE_DIM

        var sampleSize = 1
        while (bounds.outWidth / (sampleSize * 2) >= targetMaxDim ||
            bounds.outHeight / (sampleSize * 2) >= targetMaxDim
        ) {
            sampleSize *= 2
        }

        val decoded = decodeBitmapWithOomRetry(rawBytes, sampleSize)
        val oriented = applyExifOrientation(decoded, rawBytes)
        val wasRotated = oriented !== decoded
        val scaled = scaleBitmapIfNeeded(oriented, targetMaxDim)
        val wasScaled = scaled !== oriented || bounds.outWidth != scaled.width || bounds.outHeight != scaled.height

        if (oriented !== decoded && oriented !== scaled) {
            decoded.recycle()
        }
        if (scaled !== oriented && oriented !== decoded) {
            oriented.recycle()
        }

        val (uploadBytes, finalMime) = prepareGeminiImageBytes(
            bitmap = scaled,
            rawBytes = rawBytes,
            resolvedMime = resolvedMime,
            wasModified = wasRotated || wasScaled
        )

        if (uploadBytes.isEmpty()) {
            throw TimetableExtractionException(
                ExtractionErrorCategory.FILE_UNREADABLE,
                "Failed to prepare image data for AI analysis. Please try another image."
            )
        }
        if (uploadBytes.size > MAX_GEMINI_IMAGE_BYTES) {
            throw TimetableExtractionException(
                ExtractionErrorCategory.FILE_TOO_LARGE,
                "Processed image is still too large for upload (${uploadBytes.size / (1024 * 1024)} MB). Please crop tighter or take a screenshot."
            )
        }

        return ParsedUploadPayload.ImagePayload(
            fileName = fileName,
            bitmap = scaled,
            imageBytes = uploadBytes,
            mimeType = finalMime,
            width = scaled.width,
            height = scaled.height,
            sizeBytes = uploadBytes.size.toLong(),
            originalSizeBytes = rawBytes.size.toLong(),
            readMs = readMs
        )
    }

    internal fun sniffImageMimeType(bytes: ByteArray): String? {
        if (bytes.size >= 3 &&
            (bytes[0].toInt() and 0xFF) == 0xFF &&
            (bytes[1].toInt() and 0xFF) == 0xD8 &&
            (bytes[2].toInt() and 0xFF) == 0xFF
        ) {
            return "image/jpeg"
        }
        if (bytes.size >= 8 &&
            (bytes[0].toInt() and 0xFF) == 0x89 &&
            bytes[1] == 0x50.toByte() &&
            bytes[2] == 0x4E.toByte() &&
            bytes[3] == 0x47.toByte() &&
            bytes[4] == 0x0D.toByte() &&
            bytes[5] == 0x0A.toByte() &&
            bytes[6] == 0x1A.toByte() &&
            bytes[7] == 0x0A.toByte()
        ) {
            return "image/png"
        }
        if (bytes.size >= 12 &&
            bytes[0] == 'R'.code.toByte() &&
            bytes[1] == 'I'.code.toByte() &&
            bytes[2] == 'F'.code.toByte() &&
            bytes[3] == 'F'.code.toByte() &&
            bytes[8] == 'W'.code.toByte() &&
            bytes[9] == 'E'.code.toByte() &&
            bytes[10] == 'B'.code.toByte() &&
            bytes[11] == 'P'.code.toByte()
        ) {
            return "image/webp"
        }
        return null
    }

    private fun normalizeImageMime(mime: String?, fileName: String?): String? {
        val cleanMime = mime?.lowercase()?.trim().orEmpty()
        when (cleanMime) {
            "image/jpeg", "image/jpg", "image/pjpeg" -> return "image/jpeg"
            "image/png", "image/x-png" -> return "image/png"
            "image/webp" -> return "image/webp"
        }
        val lower = fileName?.lowercase().orEmpty()
        return when {
            lower.endsWith(".jpg") || lower.endsWith(".jpeg") -> "image/jpeg"
            lower.endsWith(".png") -> "image/png"
            lower.endsWith(".webp") -> "image/webp"
            else -> null
        }
    }

    private fun decodeBitmapWithOomRetry(rawBytes: ByteArray, initialSampleSize: Int): Bitmap {
        var sample = initialSampleSize.coerceAtLeast(1)
        var useRgb565 = false
        repeat(3) { attempt ->
            try {
                val opts = BitmapFactory.Options().apply {
                    inSampleSize = sample
                    inPreferredConfig = if (useRgb565) Bitmap.Config.RGB_565 else Bitmap.Config.ARGB_8888
                }
                return BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, opts)
                    ?: throw TimetableExtractionException(
                        ExtractionErrorCategory.FILE_UNREADABLE,
                        "Failed to decode image pixels. Please try a different JPG, PNG, or WEBP image."
                    )
            } catch (oom: OutOfMemoryError) {
                if (attempt == 0) {
                    Log.w(PARSER_TAG, "OOM decoding bitmap sampleSize=$sample; retrying with sampleSize=${sample * 2}")
                    sample *= 2
                } else if (attempt == 1) {
                    Log.w(PARSER_TAG, "OOM decoding ARGB_8888; retrying with RGB_565")
                    useRgb565 = true
                } else {
                    throw TimetableExtractionException(
                        ExtractionErrorCategory.FILE_TOO_LARGE,
                        "Image is too large for device memory. Try capturing a screenshot instead.",
                        oom
                    )
                }
            }
        }
        throw TimetableExtractionException(
            ExtractionErrorCategory.FILE_UNREADABLE,
            "Failed to decode the selected image."
        )
    }

    private fun applyExifOrientation(bitmap: Bitmap, rawBytes: ByteArray): Bitmap {
        return runCatching {
            val exif = ExifInterface(ByteArrayInputStream(rawBytes))
            val orientation = exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
            val matrix = Matrix()
            when (orientation) {
                ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
                ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
                ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
                ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.preScale(-1f, 1f)
                ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.preScale(1f, -1f)
                ExifInterface.ORIENTATION_TRANSPOSE -> {
                    matrix.postRotate(90f)
                    matrix.preScale(-1f, 1f)
                }
                ExifInterface.ORIENTATION_TRANSVERSE -> {
                    matrix.postRotate(270f)
                    matrix.preScale(-1f, 1f)
                }
                else -> return bitmap
            }
            Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        }.getOrElse { bitmap }
    }

    private fun prepareGeminiImageBytes(
        bitmap: Bitmap,
        rawBytes: ByteArray,
        resolvedMime: String,
        wasModified: Boolean
    ): Pair<ByteArray, String> {
        // Fast passthrough when already compact and correctly oriented/sized
        if (!wasModified && resolvedMime == "image/png" && rawBytes.size <= MAX_PASSTHROUGH_PNG_BYTES) {
            return rawBytes to "image/png"
        }
        if (!wasModified &&
            (resolvedMime == "image/jpeg" || resolvedMime == "image/webp") &&
            rawBytes.size <= MAX_PASSTHROUGH_JPG_WEBP_BYTES
        ) {
            return rawBytes to resolvedMime
        }

        // High-quality JPEG balances sharp subject/room text with fast mobile upload (typically 200-700 KB)
        for (quality in listOf(88, 82, 75, 68)) {
            val jpgOut = ByteArrayOutputStream()
            if (bitmap.compress(Bitmap.CompressFormat.JPEG, quality, jpgOut)) {
                val jpgBytes = jpgOut.toByteArray()
                if (jpgBytes.isNotEmpty() && (jpgBytes.size <= MAX_TARGET_UPLOAD_IMAGE_BYTES || quality == 68)) {
                    return jpgBytes to "image/jpeg"
                }
            }
        }

        return rawBytes to resolvedMime
    }

    private fun readUriBytes(context: Context, uri: Uri, maxBytes: Int, kindLabel: String): ByteArray {
        val stream = context.contentResolver.openInputStream(uri)
            ?: throw TimetableExtractionException(
                ExtractionErrorCategory.FILE_UNREADABLE,
                "Could not open the selected $kindLabel. Try selecting it from Gallery or Files."
            )
        val bytes = stream.use { readBytesLimited(it, maxBytes) }
        if (bytes.isEmpty()) {
            throw TimetableExtractionException(
                ExtractionErrorCategory.FILE_UNREADABLE,
                "The selected $kindLabel appears to be empty (0 bytes)."
            )
        }
        return bytes
    }

    suspend fun loadDocument(
        context: Context,
        uri: Uri,
        onProgress: (String) -> Unit = {}
    ): Result<ParsedUploadPayload> =
        withContext(Dispatchers.IO) {
            try {
                val readStart = System.currentTimeMillis()
                onProgress("Reading timetable...")
                tryTakePersistableReadPermission(context, uri)
                val fileName = getDisplayName(context, uri)
                val mime = runCatching { context.contentResolver.getType(uri)?.lowercase().orEmpty() }.getOrDefault("")
                val lowerName = fileName.lowercase()
                Log.d(PARSER_TAG, "loadDocument started: mime=$mime, scheme=${uri.scheme}")

                val payload: ParsedUploadPayload = when {
                    mime.startsWith("image/") ||
                        lowerName.endsWith(".jpg") ||
                        lowerName.endsWith(".jpeg") ||
                        lowerName.endsWith(".png") ||
                        lowerName.endsWith(".webp") -> {
                        loadImage(context, uri).getOrThrow()
                    }
                    mime == "application/pdf" || lowerName.endsWith(".pdf") -> {
                        // Single-pass read! Never re-open content:// URI for PdfRenderer.
                        val bytes = readUriBytes(context, uri, PdfTimetableProcessor.MAX_RAW_PDF_BYTES, "PDF file")
                        val readMs = System.currentTimeMillis() - readStart
                        val optStart = System.currentTimeMillis()
                        val contentMode = PdfTimetableProcessor.processPdfBytes(context, fileName, bytes, onProgress)
                        val optMs = System.currentTimeMillis() - optStart
                        ParsedUploadPayload.PdfPayload(
                            fileName = fileName,
                            contentMode = contentMode,
                            originalSizeBytes = bytes.size.toLong(),
                            readMs = readMs,
                            optimizeMs = optMs
                        )
                    }
                    lowerName.endsWith(".xlsx") || mime.contains("spreadsheetml") -> {
                        val bytes = readUriBytes(context, uri, MAX_SPREADSHEET_BYTES, "Excel file")
                        val readMs = System.currentTimeMillis() - readStart
                        val tableText = parseXlsxToText(bytes)
                        if (tableText.isBlank()) {
                            throw TimetableExtractionException(
                                ExtractionErrorCategory.FILE_UNREADABLE,
                                "No readable spreadsheet cells were found in this Excel file."
                            )
                        }
                        ParsedUploadPayload.TextPayload(
                            fileName = fileName,
                            kind = UploadInputKind.EXCEL,
                            extractedText = tableText,
                            originalSizeBytes = bytes.size.toLong(),
                            readMs = readMs
                        )
                    }
                    lowerName.endsWith(".xls") -> {
                        throw TimetableExtractionException(
                            ExtractionErrorCategory.UNSUPPORTED_DOCUMENT,
                            "Legacy binary .xls files aren't supported directly. Please save as .xlsx, .csv, or PDF — or paste the timetable text."
                        )
                    }
                    lowerName.endsWith(".csv") || lowerName.endsWith(".tsv") || lowerName.endsWith(".txt") || mime.startsWith("text/") -> {
                        val text = context.contentResolver.openInputStream(uri)?.use {
                            it.bufferedReader(Charsets.UTF_8).readText()
                        } ?: throw TimetableExtractionException(
                            ExtractionErrorCategory.FILE_UNREADABLE,
                            "Could not read text file."
                        )
                        val readMs = System.currentTimeMillis() - readStart
                        if (text.isBlank()) {
                            throw TimetableExtractionException(
                                ExtractionErrorCategory.FILE_UNREADABLE,
                                "The selected file is empty."
                            )
                        }
                        ParsedUploadPayload.TextPayload(
                            fileName = fileName,
                            kind = if (lowerName.endsWith(".txt")) UploadInputKind.TEXT else UploadInputKind.EXCEL,
                            extractedText = text.take(40_000),
                            readMs = readMs
                        )
                    }
                    else -> {
                        // Some Downloads/Files providers return application/octet-stream for real images or PDFs.
                        val bytes = readUriBytes(context, uri, MAX_RAW_IMAGE_BYTES, "file")
                        val readMs = System.currentTimeMillis() - readStart
                        val optStart = System.currentTimeMillis()
                        when {
                            sniffImageMimeType(bytes) != null -> {
                                parseImageBytes(fileName = fileName, rawBytes = bytes, hintMime = mime, readMs = readMs)
                                    .copy(optimizeMs = System.currentTimeMillis() - optStart)
                            }
                            PdfTimetableProcessor.isValidPdfHeader(bytes) -> {
                                val contentMode = PdfTimetableProcessor.processPdfBytes(context, fileName, bytes, onProgress)
                                ParsedUploadPayload.PdfPayload(
                                    fileName = fileName,
                                    contentMode = contentMode,
                                    originalSizeBytes = bytes.size.toLong(),
                                    readMs = readMs,
                                    optimizeMs = System.currentTimeMillis() - optStart
                                )
                            }
                            else -> {
                                throw TimetableExtractionException(
                                    ExtractionErrorCategory.UNSUPPORTED_DOCUMENT,
                                    "Unsupported file type ($fileName). Choose JPG, JPEG, PNG, WEBP, PDF, XLSX, CSV, or TXT."
                                )
                            }
                        }
                    }
                }
                Result.success(payload)
            } catch (oom: OutOfMemoryError) {
                Log.e(PARSER_TAG, "OutOfMemoryError loading document", oom)
                Result.failure(
                    TimetableExtractionException(
                        ExtractionErrorCategory.FILE_TOO_LARGE,
                        "This file is too large to process in memory. Try a smaller file or screenshot.",
                        oom
                    )
                )
            } catch (e: SecurityException) {
                Log.e(PARSER_TAG, "Permission denied reading document URI", e)
                Result.failure(
                    TimetableExtractionException(
                        ExtractionErrorCategory.FILE_UNREADABLE,
                        "Permission denied to read this file. Please select it again.",
                        e
                    )
                )
            } catch (e: FileNotFoundException) {
                Log.e(PARSER_TAG, "Document file not found", e)
                Result.failure(
                    TimetableExtractionException(
                        ExtractionErrorCategory.FILE_UNREADABLE,
                        "This file could not be found or is no longer accessible.",
                        e
                    )
                )
            } catch (e: Exception) {
                Log.e(PARSER_TAG, "Failed to load document: ${e.message}", e)
                Result.failure(e)
            }
        }

    private fun readBytesLimited(input: InputStream, maxBytes: Int): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        var total = 0
        while (true) {
            val read = input.read(buffer)
            if (read <= 0) break
            total += read
            if (total > maxBytes) {
                throw TimetableExtractionException(
                    ExtractionErrorCategory.FILE_TOO_LARGE,
                    "File is too large (limit is ${maxBytes / (1024 * 1024)} MB). Try compressing or capturing a screenshot."
                )
            }
            output.write(buffer, 0, read)
        }
        return output.toByteArray()
    }

    private fun scaleBitmapIfNeeded(bitmap: Bitmap, maxDim: Int): Bitmap {
        val w = bitmap.width
        val h = bitmap.height
        if (w <= maxDim && h <= maxDim) return bitmap
        val ratio = maxDim.toFloat() / maxOf(w, h).toFloat()
        val newW = (w * ratio).toInt().coerceAtLeast(1)
        val newH = (h * ratio).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, newW, newH, true)
    }

    /**
     * Lightweight pure-Kotlin OOXML (.xlsx) parser reading sharedStrings.xml and worksheets/sheet*.xml.
     */
    private fun parseXlsxToText(xlsxBytes: ByteArray): String {
        val entries = mutableMapOf<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(xlsxBytes)).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                val name = entry.name
                if (!entry.isDirectory && (name == "xl/sharedStrings.xml" || (name.startsWith("xl/worksheets/sheet") && name.endsWith(".xml")))) {
                    entries[name] = zis.readBytes()
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }

        val sharedStrings = entries["xl/sharedStrings.xml"]?.let { parseSharedStrings(it) }.orEmpty()
        val sheetNames = entries.keys.filter { it.startsWith("xl/worksheets/sheet") }.sorted()
        val result = StringBuilder()

        for (sheetName in sheetNames) {
            val bytes = entries[sheetName] ?: continue
            val sheetLabel = sheetName.substringAfterLast('/').removeSuffix(".xml")
            val sheetRows = parseWorksheetRows(bytes, sharedStrings)
            if (sheetRows.isNotEmpty()) {
                result.append("=== Sheet: $sheetLabel ===\n")
                sheetRows.forEach { row ->
                    result.append(row.joinToString(" | ")).append('\n')
                }
                result.append('\n')
            }
        }
        return result.toString().trim().take(40_000)
    }

    private fun parseSharedStrings(bytes: ByteArray): List<String> {
        val list = mutableListOf<String>()
        val parser = Xml.newPullParser()
        parser.setInput(ByteArrayInputStream(bytes), "UTF-8")
        var inSi = false
        var inT = false
        val current = StringBuilder()
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> when (parser.name) {
                    "si" -> { inSi = true; current.setLength(0) }
                    "t" -> if (inSi) inT = true
                }
                XmlPullParser.TEXT -> if (inSi && inT) current.append(parser.text.orEmpty())
                XmlPullParser.END_TAG -> when (parser.name) {
                    "t" -> inT = false
                    "si" -> { list.add(current.toString()); inSi = false }
                }
            }
            event = parser.next()
        }
        return list
    }

    private fun parseWorksheetRows(bytes: ByteArray, sharedStrings: List<String>): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        val parser = Xml.newPullParser()
        parser.setInput(ByteArrayInputStream(bytes), "UTF-8")

        var currentRow = mutableListOf<Pair<Int, String>>()
        var cellColIndex = 0
        var cellType = ""
        var inValue = false
        var inInlineT = false
        val textBuffer = StringBuilder()

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> when (parser.name) {
                    "row" -> currentRow = mutableListOf()
                    "c" -> {
                        val ref = parser.getAttributeValue(null, "r").orEmpty()
                        cellColIndex = columnIndexFromRef(ref).coerceAtLeast(currentRow.size)
                        cellType = parser.getAttributeValue(null, "t").orEmpty()
                        textBuffer.setLength(0)
                    }
                    "v" -> inValue = true
                    "t" -> inInlineT = true
                }
                XmlPullParser.TEXT -> {
                    if (inValue || inInlineT) textBuffer.append(parser.text.orEmpty())
                }
                XmlPullParser.END_TAG -> when (parser.name) {
                    "v" -> inValue = false
                    "t" -> inInlineT = false
                    "c" -> {
                        val raw = textBuffer.toString().trim()
                        val value = if (cellType == "s") {
                            raw.toIntOrNull()?.let { sharedStrings.getOrNull(it) } ?: raw
                        } else {
                            raw
                        }
                        if (value.isNotBlank()) {
                            currentRow.add(cellColIndex to value.replace('\n', ' '))
                        }
                    }
                    "row" -> {
                        if (currentRow.isNotEmpty()) {
                            val maxCol = currentRow.maxOf { it.first }.coerceAtMost(20)
                            val dense = Array(maxCol + 1) { "" }
                            currentRow.forEach { (idx, v) -> if (idx <= maxCol) dense[idx] = v }
                            if (dense.any { it.isNotBlank() }) {
                                rows.add(dense.toList())
                            }
                        }
                    }
                }
            }
            event = parser.next()
        }
        return rows
    }

    private fun columnIndexFromRef(cellRef: String): Int {
        var col = 0
        for (ch in cellRef) {
            if (ch in 'A'..'Z') {
                col = col * 26 + (ch - 'A' + 1)
            } else if (ch in 'a'..'z') {
                col = col * 26 + (ch - 'a' + 1)
            } else {
                break
            }
        }
        return col - 1
    }
}
