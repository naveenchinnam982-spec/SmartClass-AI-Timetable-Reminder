package com.example.ai

enum class ExtractionStage(val stepNumber: Int, val label: String) {
    READING_FILE(1, "Reading timetable..."),
    PREPARING_CONTENT(2, "Preparing timetable content"),
    SENDING_TO_AI(3, "Sending content to Gemini AI"),
    ANALYZING_TIMETABLE(4, "Analyzing timetable layout"),
    EXTRACTING_DETAILS(5, "Extracting timetable information..."),
    VALIDATING_SCHEDULE(6, "Validating periods..."),
    COMPLETED(7, "Analysis completed");

    companion object {
        val ALL_STAGES: List<ExtractionStage> = entries.toList()
    }
}

enum class ExtractionErrorCategory(
    val title: String,
    val isRetryable: Boolean
) {
    NO_INTERNET("No internet connection", true),
    FILE_UNREADABLE("File could not be read", false),
    UNSUPPORTED_DOCUMENT("Unsupported document", false),
    FILE_TOO_LARGE("File is too large", false),
    AUTH_FAILED("AI authentication failed", false),
    QUOTA_EXCEEDED("AI quota limit reached", true),
    MODEL_UNAVAILABLE("AI service temporarily unavailable", true),
    TIMEOUT("Request timed out", true),
    EMPTY_RESPONSE("AI returned an empty response", true),
    UNRECOGNIZED_TIMETABLE("Timetable could not be recognized", false),
    MALFORMED_JSON("Response validation failed", true),
    INVALID_REQUEST("Document could not be accepted", false),
    NETWORK_ERROR("Network connection interrupted", true),
    UNKNOWN("Conversion failed", true)
}

class TimetableExtractionException(
    val category: ExtractionErrorCategory,
    override val message: String,
    cause: Throwable? = null
) : RuntimeException(message, cause)

data class ExtractionProgress(
    val stage: ExtractionStage,
    val detail: String = stage.label,
    val pagesInfo: String? = null
)

data class StageMetrics(
    val inputKind: String,
    val processingMode: String,
    val originalBytes: Long,
    val optimizedBytes: Long,
    val readMs: Long = 0L,
    val optimizeMs: Long = 0L,
    val aiMs: Long = 0L,
    val parseMs: Long = 0L,
    val totalMs: Long = 0L,
    val pageCount: Int = 1,
    val processedPages: Int = 1,
    val modelUsed: String = "",
    val retryCount: Int = 0
) {
    fun toLogSummary(): String = buildString {
        append("mode=").append(processingMode)
        append(", kind=").append(inputKind)
        append(", origKB=").append(originalBytes / 1024)
        append(", optKB=").append(optimizedBytes / 1024)
        if (originalBytes > 0L) {
            val pct = ((optimizedBytes.toDouble() / originalBytes.toDouble()) * 100.0).toInt()
            append(" (").append(pct).append("%)")
        }
        append(", pages=").append(processedPages).append('/').append(pageCount)
        append(", readMs=").append(readMs)
        append(", optMs=").append(optimizeMs)
        append(", aiMs=").append(aiMs)
        append(", parseMs=").append(parseMs)
        append(", totalMs=").append(totalMs)
        if (modelUsed.isNotBlank()) append(", model=").append(modelUsed)
        append(", retries=").append(retryCount)
    }
}
