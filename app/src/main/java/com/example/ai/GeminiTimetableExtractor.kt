package com.example.ai

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.Log
import com.example.data.model.DayOfWeekType
import com.example.data.model.DraftPeriod
import com.example.data.model.ExtractedTimetableDraft
import com.example.data.model.PeriodType
import com.example.data.model.RoomFormatUtils
import com.example.data.model.TimeFormatUtils
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.ResponseStoppedException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

private const val TAG = "GeminiTimetable"
private const val PRIMARY_MODEL_NAME = "gemini-4-hydrogen"
private const val FALLBACK_MODEL_NAME = "gemini-3.5-flash-lite"
private const val PRIMARY_TIMEOUT_MS = 30_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L
private const val FALLBACK_RETRY_TIMEOUT_MS = 25_000L
private const val TRANSIENT_RETRY_BACKOFF_MS = 1_500L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|500|502|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403|404|413)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded",
    "temporarily"
)

private const val SYSTEM_INSTRUCTIONS = """
You are a precise academic timetable extraction engine for the SmartClass student app.
Your job is to extract structured weekly timetable entries from images, screenshots, PDFs, spreadsheet grids, or pasted text.

CRITICAL ACCURACY RULES:
1. NEVER invent, guess, or fabricate subjects, faculty names, room numbers, or start/end timings.
2. If a timing is unreadable, ambiguous, or missing, return empty string "" for startTime24h and/or endTime24h and add a clear warning explaining it needs manual correction.
3. Convert readable times into 24-hour HH:mm format (for example, "8:30 AM" -> "08:30", "1:15 PM" -> "13:15").
4. Identify periodType accurately as one of: CLASS, LAB, SHORT_BREAK, LUNCH_BREAK, FREE_PERIOD.
5. Map weekday strictly to one of: MONDAY, TUESDAY, WEDNESDAY, THURSDAY, FRIDAY, SATURDAY, SUNDAY.
6. If a single column or time slot applies across multiple days (like a lunch break shown once), include it for each day it applies to.
7. Extract faculty name and classroom/room number SEPARATELY and only if explicitly present; otherwise leave them as "". Preserve exact room codes (for example, "H202", "H204", "LAB-01", "C301"). NEVER confuse faculty names with room numbers, and NEVER merge room numbers into subjectName.
8. Preserve period numbering starting at 1 per day if shown; otherwise use sequential order within the day (0 for breaks if unnumbered).
9. If the image or document is NOT a timetable or is completely unreadable, return an empty periods array and explain why in extractionNotes.
"""

data class ExtractionExecutionResult(
    val draft: ExtractedTimetableDraft,
    val metrics: StageMetrics
)

class GeminiTimetableExtractor(private val context: Context) {

    private val timetableSchema = Schema.obj(
        properties = mapOf(
            "suggestedTitle" to Schema.string(description = "Short descriptive title of the timetable if visible, e.g. CSE Semester 4 Timetable"),
            "extractionNotes" to Schema.string(description = "Helpful summary of extraction confidence, unreadable regions, or why extraction was incomplete"),
            "periods" to Schema.array(
                description = "All extracted schedule periods and breaks across weekdays",
                items = Schema.obj(
                    properties = mapOf(
                        "weekday" to Schema.enumeration(
                            values = listOf("MONDAY", "TUESDAY", "WEDNESDAY", "THURSDAY", "FRIDAY", "SATURDAY", "SUNDAY"),
                            description = "Weekday for this period"
                        ),
                        "periodNumber" to Schema.integer(description = "Period number on that day (1, 2, 3...) or 0 for breaks"),
                        "subjectName" to Schema.string(description = "Exact subject/course name WITHOUT room number or faculty name, or break label such as Lunch Break"),
                        "facultyName" to Schema.string(description = "Faculty/professor name if shown (never a room code), otherwise empty string"),
                        "roomNumber" to Schema.string(description = "Exact classroom/lab code if shown (e.g. H202, H204, LAB-01, C301), otherwise empty string"),
                        "startTime24h" to Schema.string(description = "Start time in HH:mm 24-hour format, or empty string if missing/unreadable"),
                        "endTime24h" to Schema.string(description = "End time in HH:mm 24-hour format, or empty string if missing/unreadable"),
                        "periodType" to Schema.enumeration(
                            values = listOf("CLASS", "LAB", "SHORT_BREAK", "LUNCH_BREAK", "FREE_PERIOD"),
                            description = "Category of slot"
                        ),
                        "warning" to Schema.string(description = "Any uncertainty or missing detail warning for manual correction, otherwise empty string")
                    ),
                    optionalProperties = listOf("facultyName", "roomNumber", "warning")
                )
            )
        ),
        optionalProperties = listOf("extractionNotes")
    )

    private fun createConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = timetableSchema
        maxOutputTokens = 8192
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    private val primaryModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = PRIMARY_MODEL_NAME,
            generationConfig = createConfig(ThinkingLevel.LOW),
            systemInstruction = content { text(SYSTEM_INSTRUCTIONS) }
        )
    }

    private val fallbackModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = FALLBACK_MODEL_NAME,
            generationConfig = createConfig(ThinkingLevel.MINIMAL),
            systemInstruction = content { text(SYSTEM_INSTRUCTIONS) }
        )
    }

    fun isNetworkAvailable(): Boolean {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return true
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    suspend fun extractTimetableWithMetrics(
        payload: ParsedUploadPayload,
        onProgress: (ExtractionProgress) -> Unit
    ): ExtractionExecutionResult {
        val totalStartMs = System.currentTimeMillis()
        if (!isNetworkAvailable()) {
            throw TimetableExtractionException(
                ExtractionErrorCategory.NO_INTERNET,
                "No internet connection detected. Connect to Wi-Fi or mobile data to run AI extraction, or enter your timetable manually offline."
            )
        }

        val pagesInfo = if (payload is ParsedUploadPayload.PdfPayload) payload.processingSummary else null
        onProgress(
            ExtractionProgress(
                stage = ExtractionStage.PREPARING_CONTENT,
                detail = when (payload) {
                    is ParsedUploadPayload.ImagePayload -> "Optimized image ready (${payload.imageBytes.size / 1024} KB)"
                    is ParsedUploadPayload.PdfPayload -> payload.processingSummary
                    is ParsedUploadPayload.TextPayload -> "Preparing ${payload.extractedText.length} characters of text"
                },
                pagesInfo = pagesInfo
            )
        )

        val (promptContent, processingMode, optimizedBytes, originalBytes, pageCount, processedPages, extraNotes) =
            buildPromptContent(payload)

        val sourceType = when (payload) {
            is ParsedUploadPayload.ImagePayload -> UploadInputKind.IMAGE.sourceTag
            is ParsedUploadPayload.PdfPayload -> UploadInputKind.PDF.sourceTag
            is ParsedUploadPayload.TextPayload -> payload.kind.sourceTag
        }

        val readMs = when (payload) {
            is ParsedUploadPayload.ImagePayload -> payload.readMs
            is ParsedUploadPayload.PdfPayload -> payload.readMs
            is ParsedUploadPayload.TextPayload -> payload.readMs
        }
        val optimizeMs = when (payload) {
            is ParsedUploadPayload.ImagePayload -> payload.optimizeMs
            is ParsedUploadPayload.PdfPayload -> payload.optimizeMs
            is ParsedUploadPayload.TextPayload -> 0L
        }

        onProgress(
            ExtractionProgress(
                stage = ExtractionStage.SENDING_TO_AI,
                detail = "Sending ${maxOf(1L, optimizedBytes / 1024)} KB to Gemini AI...",
                pagesInfo = pagesInfo
            )
        )

        val aiStartMs = System.currentTimeMillis()
        var modelUsed = PRIMARY_MODEL_NAME
        var retryCount = 0

        val rawJson = try {
            runWithSmartFailover(
                onAttemptStart = { attemptModel, isFallback, attemptRetry ->
                    modelUsed = attemptModel
                    retryCount = attemptRetry
                    val detail = when {
                        attemptRetry > 0 -> "Retrying briefly with fast backup model..."
                        isFallback -> "Switching to fast backup model ($FALLBACK_MODEL_NAME)..."
                        else -> "Analyzing timetable layout with Gemini AI..."
                    }
                    onProgress(
                        ExtractionProgress(
                            stage = ExtractionStage.ANALYZING_TIMETABLE,
                            detail = detail,
                            pagesInfo = pagesInfo
                        )
                    )
                }
            ) { model ->
                val buffer = StringBuilder()
                var reportedExtracting = false
                model.generateContentStream(promptContent).collect { chunk ->
                    currentCoroutineContext().ensureActive()
                    val delta = chunk.text
                    if (!delta.isNullOrEmpty()) {
                        buffer.append(delta)
                        if (!reportedExtracting || buffer.length % 220 < delta.length) {
                            reportedExtracting = true
                            onProgress(
                                ExtractionProgress(
                                    stage = ExtractionStage.EXTRACTING_DETAILS,
                                    detail = "Extracting subjects, timings & room numbers...",
                                    pagesInfo = pagesInfo
                                )
                            )
                        }
                    }
                }
                buffer.toString()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: TimetableExtractionException) {
            Log.e(TAG, "Extraction failed [${e.category}]: ${e.message}", e)
            throw e
        } catch (e: Exception) {
            val mapped = classifyAiException(e)
            Log.e(TAG, "Gemini extraction failed [${mapped.category}] after ${System.currentTimeMillis() - aiStartMs}ms", e)
            throw mapped
        }

        val aiMs = System.currentTimeMillis() - aiStartMs
        if (rawJson.isBlank()) {
            throw TimetableExtractionException(
                ExtractionErrorCategory.EMPTY_RESPONSE,
                "Gemini AI returned an empty response. Try a clearer crop or retry in a moment."
            )
        }

        onProgress(
            ExtractionProgress(
                stage = ExtractionStage.VALIDATING_SCHEDULE,
                detail = "Validating periods, timings & room numbers...",
                pagesInfo = pagesInfo
            )
        )

        val parseStartMs = System.currentTimeMillis()
        val parsedDraft = parseExtractedJson(rawJson, sourceType).let { draft ->
            if (extraNotes != null) {
                val mergedNotes = listOf(draft.extractionNotes, extraNotes)
                    .filter { it.isNotBlank() }
                    .joinToString("\n")
                draft.copy(extractionNotes = mergedNotes)
            } else {
                draft
            }
        }
        val parseMs = System.currentTimeMillis() - parseStartMs

        if (parsedDraft.periods.isEmpty()) {
            val noteHint = parsedDraft.extractionNotes.takeIf { it.isNotBlank() }
                ?: "No readable class schedule was found in this file."
            throw TimetableExtractionException(
                ExtractionErrorCategory.UNRECOGNIZED_TIMETABLE,
                "Timetable text could not be recognized. $noteHint"
            )
        }

        val metrics = StageMetrics(
            inputKind = sourceType,
            processingMode = processingMode,
            originalBytes = originalBytes,
            optimizedBytes = optimizedBytes,
            readMs = readMs,
            optimizeMs = optimizeMs,
            aiMs = aiMs,
            parseMs = parseMs,
            totalMs = System.currentTimeMillis() - totalStartMs,
            pageCount = pageCount,
            processedPages = processedPages,
            modelUsed = modelUsed,
            retryCount = retryCount
        )
        Log.i(TAG, "Extraction COMPLETED: ${metrics.toLogSummary()}, periods=${parsedDraft.periods.size}")

        onProgress(
            ExtractionProgress(
                stage = ExtractionStage.COMPLETED,
                detail = "Extracted ${parsedDraft.periods.size} periods!",
                pagesInfo = pagesInfo
            )
        )

        return ExtractionExecutionResult(draft = parsedDraft, metrics = metrics)
    }

    private data class PreparedPrompt(
        val content: Content,
        val modeLabel: String,
        val optimizedBytes: Long,
        val originalBytes: Long,
        val pageCount: Int,
        val processedPages: Int,
        val extraNotes: String?
    )

    private fun buildPromptContent(payload: ParsedUploadPayload): PreparedPrompt = when (payload) {
        is ParsedUploadPayload.ImagePayload -> {
            if (payload.imageBytes.isEmpty()) {
                throw TimetableExtractionException(
                    ExtractionErrorCategory.FILE_UNREADABLE,
                    "Selected image has no readable data. Please pick the image again."
                )
            }
            if (payload.mimeType !in TimetableFileParser.SUPPORTED_IMAGE_MIME_TYPES) {
                throw TimetableExtractionException(
                    ExtractionErrorCategory.UNSUPPORTED_DOCUMENT,
                    "Unsupported image MIME type (${payload.mimeType}). Use JPG, PNG, or WEBP."
                )
            }
            if (payload.imageBytes.size > TimetableFileParser.MAX_GEMINI_IMAGE_BYTES) {
                throw TimetableExtractionException(
                    ExtractionErrorCategory.FILE_TOO_LARGE,
                    "Image is too large for AI upload. Please crop or take a screenshot."
                )
            }
            val prompt = content {
                text(
                    "Analyze this college timetable image. Extract all weekdays, subjects, classroom/room numbers (such as H202, H204, LAB-01, C301), period numbers, " +
                        "start times, end times, faculty names and breaks. Keep room numbers strictly separate from subjects and faculty names. " +
                        "Preserve the original timetable structure and room codes exactly as written. Return structured JSON. Do not invent missing information. Mark unclear values for manual correction."
                )
                inlineData(payload.imageBytes, payload.mimeType)
            }
            PreparedPrompt(
                content = prompt,
                modeLabel = "IMAGE_${payload.mimeType.substringAfter('/').uppercase()}",
                optimizedBytes = payload.imageBytes.size.toLong(),
                originalBytes = payload.originalSizeBytes,
                pageCount = 1,
                processedPages = 1,
                extraNotes = null
            )
        }

        is ParsedUploadPayload.PdfPayload -> when (val mode = payload.contentMode) {
            is PdfContentMode.SelectableText -> {
                val prompt = content {
                    text(
                        "Analyze the following text extracted from a ${mode.totalPages}-page PDF college timetable. " +
                            "Extract every weekday, period number, subject, classroom/room code (such as H202, H204, LAB-01, C301), faculty name, start/end time, lunch break, short break, and free period. " +
                            "Keep room codes strictly separate from subject names and faculty names. Do not invent missing values.\n\n" +
                            mode.extractedText
                    )
                }
                PreparedPrompt(
                    content = prompt,
                    modeLabel = "PDF_TEXT_FAST",
                    optimizedBytes = mode.extractedText.toByteArray(Charsets.UTF_8).size.toLong(),
                    originalBytes = payload.originalSizeBytes,
                    pageCount = mode.totalPages,
                    processedPages = mode.totalPages,
                    extraNotes = "Fast text mode used on ${mode.totalPages}-page PDF."
                )
            }

            is PdfContentMode.ScannedPages -> {
                val prompt = content {
                    val pageNums = mode.pages.joinToString(", ") { "Page ${it.pageNumber}" }
                    text(
                        "Analyze these ${mode.pages.size} scanned college timetable PDF page(s) ($pageNums of ${mode.totalPages}). " +
                            "Extract all weekdays, subjects, classroom/room numbers (such as H202, H204, LAB-01, C301), period numbers, " +
                            "start times, end times, faculty names and breaks across all provided pages. Keep room codes strictly separate from subjects and faculty names. Do not invent missing values."
                    )
                    mode.pages.forEach { page ->
                        text("Page ${page.pageNumber}:")
                        inlineData(page.imageBytes, page.mimeType)
                    }
                }
                val note = if (mode.unprocessedPages > 0) {
                    "Processed ${mode.pages.size} of ${mode.totalPages} pages (${mode.unprocessedPages} page(s) not processed to stay fast). If remaining pages contain more classes, upload them separately."
                } else if (mode.blankPagesSkipped > 0) {
                    "Processed ${mode.pages.size} content page(s) (${mode.blankPagesSkipped} blank page(s) skipped)."
                } else null
                PreparedPrompt(
                    content = prompt,
                    modeLabel = "PDF_SCANNED_PAGES",
                    optimizedBytes = mode.pages.sumOf { it.imageBytes.size.toLong() },
                    originalBytes = payload.originalSizeBytes,
                    pageCount = mode.totalPages,
                    processedPages = mode.pages.size,
                    extraNotes = note
                )
            }

            is PdfContentMode.RawPdfFallback -> {
                if (mode.pdfBytes.isEmpty()) {
                    throw TimetableExtractionException(
                        ExtractionErrorCategory.FILE_UNREADABLE,
                        "Selected PDF has no readable data. Please pick the PDF again."
                    )
                }
                val prompt = content {
                    text("Analyze this PDF college timetable document carefully. Extract every visible day, period number, subject, classroom/room number (such as H202, H204, LAB-01, C301), faculty, start/end time, lunch break, short break, and free period strictly without inventing missing values.")
                    inlineData(mode.pdfBytes, "application/pdf")
                }
                PreparedPrompt(
                    content = prompt,
                    modeLabel = "PDF_RAW_FALLBACK",
                    optimizedBytes = mode.pdfBytes.size.toLong(),
                    originalBytes = payload.originalSizeBytes,
                    pageCount = mode.totalPages,
                    processedPages = mode.totalPages,
                    extraNotes = null
                )
            }
        }

        is ParsedUploadPayload.TextPayload -> {
            if (payload.extractedText.isBlank()) {
                throw TimetableExtractionException(
                    ExtractionErrorCategory.FILE_UNREADABLE,
                    "Timetable text is empty. Paste your timetable before extracting."
                )
            }
            val prompt = content {
                text(
                    "Analyze the following college timetable text/spreadsheet content carefully. " +
                        "Extract every weekday, period number, subject, classroom/room code (such as H202, H204, LAB-01, C301), faculty, start/end time, lunch break, short break, and free period strictly without inventing missing values.\n\n" +
                        payload.extractedText
                )
            }
            val bytes = payload.extractedText.toByteArray(Charsets.UTF_8).size.toLong()
            PreparedPrompt(
                content = prompt,
                modeLabel = payload.kind.sourceTag,
                optimizedBytes = bytes,
                originalBytes = payload.originalSizeBytes,
                pageCount = 1,
                processedPages = 1,
                extraNotes = null
            )
        }
    }

    internal fun parseExtractedJson(jsonString: String, sourceType: String): ExtractedTimetableDraft {
        val cleaned = jsonString
            .trim()
            .removePrefix("```json")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()

        val root = try {
            JSONObject(cleaned)
        } catch (e: JSONException) {
            Log.e(TAG, "Malformed JSON from Gemini (length=${jsonString.length})", e)
            throw TimetableExtractionException(
                ExtractionErrorCategory.MALFORMED_JSON,
                "AI returned an unreadable JSON format. Please retry with a clearer image or enter periods manually.",
                e
            )
        }

        val title = root.optString("suggestedTitle").trim().ifBlank { "My Timetable" }
        val notes = root.optString("extractionNotes").trim()
        val array = root.optJSONArray("periods")
            ?: throw TimetableExtractionException(
                ExtractionErrorCategory.MALFORMED_JSON,
                "AI response did not include a periods list. Please retry or edit manually."
            )

        val drafts = mutableListOf<DraftPeriod>()
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val dayStr = obj.optString("weekday")
            val day = DayOfWeekType.fromString(dayStr) ?: continue
            val subject = obj.optString("subjectName").trim()
            val faculty = RoomFormatUtils.normalizeRoom(obj.optString("facultyName"))
            val room = RoomFormatUtils.normalizeRoom(obj.optString("roomNumber"))
            val periodNo = obj.optInt("periodNumber", 0)
            val startRaw = obj.optString("startTime24h").trim()
            val endRaw = obj.optString("endTime24h").trim()
            val typeStr = obj.optString("periodType")
            val warningRaw = obj.optString("warning").trim()

            val startMin = TimeFormatUtils.parseTimeToMinutes(startRaw)
            val endMin = TimeFormatUtils.parseTimeToMinutes(endRaw)
            val warning = buildString {
                if (warningRaw.isNotBlank()) append(warningRaw)
                if (startRaw.isBlank() || endRaw.isBlank()) {
                    if (isNotEmpty()) append(" • ")
                    append("Timing missing in source")
                } else if (startMin == null || endMin == null) {
                    if (isNotEmpty()) append(" • ")
                    append("Could not parse time ($startRaw – $endRaw)")
                }
            }.ifBlank { null }

            drafts.add(
                DraftPeriod(
                    dayOfWeek = day.isoValue,
                    periodNumber = periodNo,
                    subjectName = subject,
                    facultyName = faculty,
                    roomNumber = room,
                    startMinutes = startMin,
                    endMinutes = endMin,
                    periodType = PeriodType.fromString(typeStr.ifBlank { subject }),
                    aiWarning = warning,
                    isSelected = true
                )
            )
        }

        val sorted = drafts.sortedWith(
            compareBy<DraftPeriod> { it.dayOfWeek }
                .thenBy { it.startMinutes ?: Int.MAX_VALUE }
                .thenBy { it.periodNumber }
        )

        return ExtractedTimetableDraft(
            suggestedTitle = title,
            sourceType = sourceType,
            periods = sorted,
            extractionNotes = notes
        )
    }

    internal fun classifyAiException(e: Exception): TimetableExtractionException {
        if (e is TimetableExtractionException) return e
        val raw = e.message.orEmpty()
        val lower = raw.lowercase()
        return when {
            e is ResponseStoppedException -> TimetableExtractionException(
                ExtractionErrorCategory.MALFORMED_JSON,
                "AI output stopped before finishing (timetable may be very dense). Try cropping one clear page or splitting days.",
                e
            )
            e is TimeoutCancellationException || e is RequestTimeoutException || e is SocketTimeoutException -> TimetableExtractionException(
                ExtractionErrorCategory.TIMEOUT,
                "Gemini AI timed out waiting for a response. Check your internet speed and retry, or upload a tighter screenshot.",
                e
            )
            "app check" in lower || "403" in lower || "401" in lower || "unauthenticated" in lower || "permission_denied" in lower -> TimetableExtractionException(
                ExtractionErrorCategory.AUTH_FAILED,
                "Gemini authentication failed (HTTP 401/403). Verify Firebase App Check is configured for this app build.",
                e
            )
            e is QuotaExceededException || "429" in lower || "resource_exhausted" in lower || "quota" in lower || "rate limit" in lower -> TimetableExtractionException(
                ExtractionErrorCategory.QUOTA_EXCEEDED,
                "Gemini AI quota or rate limit was reached. Please wait a minute and retry.",
                e
            )
            "413" in lower || "payload too large" in lower || "too large" in lower -> TimetableExtractionException(
                ExtractionErrorCategory.FILE_TOO_LARGE,
                "The uploaded file payload is too large for Gemini AI. Crop the timetable tightly or upload fewer PDF pages.",
                e
            )
            "model" in lower && ("not found" in lower || "404" in lower || "unsupported" in lower) -> TimetableExtractionException(
                ExtractionErrorCategory.MODEL_UNAVAILABLE,
                "The requested Gemini model is currently unavailable. Please update the app or retry shortly.",
                e
            )
            "503" in lower || "504" in lower || "502" in lower || "overloaded" in lower || "high demand" in lower || "unavailable" in lower -> TimetableExtractionException(
                ExtractionErrorCategory.MODEL_UNAVAILABLE,
                "Gemini AI servers are temporarily busy. Please retry in a few moments.",
                e
            )
            "invalid argument" in lower || "400" in lower -> TimetableExtractionException(
                ExtractionErrorCategory.INVALID_REQUEST,
                "Gemini AI could not accept this document format. Try saving or taking a JPG/PNG screenshot of the timetable.",
                e
            )
            e is UnknownHostException || ((e is IOException || "network" in lower) && !isNetworkAvailable()) -> TimetableExtractionException(
                ExtractionErrorCategory.NO_INTERNET,
                "No internet connection available. Reconnect and retry, or enter your timetable manually offline.",
                e
            )
            e is IOException || "network" in lower || "connection reset" in lower -> TimetableExtractionException(
                ExtractionErrorCategory.NETWORK_ERROR,
                "Your network connection dropped while communicating with Gemini AI. Check your signal and retry.",
                e
            )
            else -> TimetableExtractionException(
                ExtractionErrorCategory.UNKNOWN,
                raw.ifBlank { "AI could not process this timetable. Retry or enter periods manually." },
                e
            )
        }
    }

    internal fun isTransientFailureForRetry(e: Exception): Boolean {
        if (e is UnknownHostException || !isNetworkAvailable()) {
            return false
        }
        if (e is RequestTimeoutException || e is QuotaExceededException ||
            e is SocketTimeoutException || e is IOException
        ) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { it in message }
        }
        return false
    }

    private suspend fun <T> runWithSmartFailover(
        onAttemptStart: (modelName: String, isFallback: Boolean, retryCount: Int) -> Unit,
        block: suspend (GenerativeModel) -> T
    ): T {
        // Attempt 1: Primary model (gemini-4-hydrogen, ThinkingLevel.LOW)
        try {
            onAttemptStart(PRIMARY_MODEL_NAME, false, 0)
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primaryModel) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; switching to fallback")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientFailureForRetry(e)) {
                throw e
            }
            Log.w(TAG, "Primary model transient failure (${e.javaClass.simpleName}); switching to fallback", e)
        }

        // Attempt 2: Fast fallback model (gemini-3.5-flash-lite, ThinkingLevel.MINIMAL)
        try {
            onAttemptStart(FALLBACK_MODEL_NAME, true, 0)
            return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallbackModel) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            throw e
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientFailureForRetry(e) || e is QuotaExceededException) {
                throw e
            }
            Log.w(TAG, "Fallback attempt hit transient blip (${e.javaClass.simpleName}); retrying once after ${TRANSIENT_RETRY_BACKOFF_MS}ms", e)
        }

        // Attempt 3: Single exponential-backoff retry on fast fallback for brief network/503 blips
        delay(TRANSIENT_RETRY_BACKOFF_MS)
        currentCoroutineContext().ensureActive()
        onAttemptStart(FALLBACK_MODEL_NAME, true, 1)
        return withTimeout(FALLBACK_RETRY_TIMEOUT_MS) { block(fallbackModel) }
    }
}
