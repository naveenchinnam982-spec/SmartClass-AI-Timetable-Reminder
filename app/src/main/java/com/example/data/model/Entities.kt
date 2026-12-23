package com.example.data.model

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import java.util.UUID

@Entity(tableName = "timetables")
data class TimetableEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val sourceType: String, // "AI_IMAGE", "AI_PDF", "AI_EXCEL", "AI_TEXT", "MANUAL"
    val createdAtEpochMs: Long = System.currentTimeMillis(),
    val updatedAtEpochMs: Long = System.currentTimeMillis(),
    val isActive: Boolean = true
)

@Entity(
    tableName = "periods",
    foreignKeys = [
        ForeignKey(
            entity = TimetableEntity::class,
            parentColumns = ["id"],
            childColumns = ["timetableId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["timetableId"]),
        Index(value = ["timetableId", "dayOfWeek"])
    ]
)
data class PeriodEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timetableId: Long,
    val dayOfWeek: Int, // 1 = Monday .. 7 = Sunday
    val periodNumber: Int,
    val subjectName: String,
    val facultyName: String = "",
    val roomNumber: String = "",
    val startMinutes: Int, // 0..1439
    val endMinutes: Int, // 0..1439
    val type: String = PeriodType.CLASS.name,
    val colorIndex: Int = 0,
    val notes: String = "",
    val isReminderEnabled: Boolean = true
) {
    val periodType: PeriodType get() = PeriodType.fromString(type)
    val dayType: DayOfWeekType get() = DayOfWeekType.fromIso(dayOfWeek)
    val displayRoom: String get() = RoomFormatUtils.displayRoom(roomNumber)
}

object RoomFormatUtils {
    const val NOT_ASSIGNED = "Not assigned"

    fun normalizeRoom(raw: String?): String {
        val cleaned = raw?.trim().orEmpty()
        if (cleaned.isEmpty()) return ""
        val lower = cleaned.lowercase()
        return if (lower == "null" || lower == "n/a" || lower == "na" || lower == "none" || lower == "-") {
            ""
        } else {
            cleaned
        }
    }

    fun displayRoom(raw: String?): String = normalizeRoom(raw).ifEmpty { NOT_ASSIGNED }
}

@Entity(tableName = "holidays")
data class HolidayEntity(
    @PrimaryKey val dateKey: String, // YYYY-MM-DD
    val label: String
)

data class DraftPeriod(
    val localId: String = UUID.randomUUID().toString(),
    val dayOfWeek: Int,
    val periodNumber: Int,
    val subjectName: String,
    val facultyName: String = "",
    val roomNumber: String = "",
    val startMinutes: Int?, // null if AI couldn't read time safely
    val endMinutes: Int?,
    val periodType: PeriodType = PeriodType.CLASS,
    val aiWarning: String? = null,
    val isSelected: Boolean = true
) {
    val displayRoom: String get() = RoomFormatUtils.displayRoom(roomNumber)
}

data class PeriodValidationIssue(
    val localId: String,
    val message: String,
    val isBlocking: Boolean
)

data class ExtractedTimetableDraft(
    val suggestedTitle: String,
    val sourceType: String,
    val periods: List<DraftPeriod>,
    val extractionNotes: String = ""
)

object ScheduleValidator {
    fun validateDrafts(periods: List<DraftPeriod>): Map<String, List<PeriodValidationIssue>> {
        val result = mutableMapOf<String, MutableList<PeriodValidationIssue>>()
        fun addIssue(id: String, message: String, blocking: Boolean) {
            result.getOrPut(id) { mutableListOf() }.add(PeriodValidationIssue(id, message, blocking))
        }

        val active = periods.filter { it.isSelected }
        for (p in active) {
            if (p.subjectName.isBlank()) {
                addIssue(p.localId, "Missing subject name", true)
            }
            if (p.startMinutes == null || p.endMinutes == null) {
                addIssue(p.localId, "Missing start or end time — please enter manually", true)
            } else if (p.endMinutes <= p.startMinutes) {
                addIssue(p.localId, "End time must be after start time", true)
            }
            if (!p.aiWarning.isNullOrBlank()) {
                addIssue(p.localId, p.aiWarning, false)
            }
        }

        active.groupBy { it.dayOfWeek }.forEach { (_, dayItems) ->
            val timed = dayItems.filter { it.startMinutes != null && it.endMinutes != null && it.endMinutes > it.startMinutes }
                .sortedBy { it.startMinutes }
            for (i in 0 until timed.size - 1) {
                val curr = timed[i]
                val next = timed[i + 1]
                if (curr.startMinutes == next.startMinutes &&
                    curr.endMinutes == next.endMinutes &&
                    curr.subjectName.equals(next.subjectName, ignoreCase = true)
                ) {
                    addIssue(curr.localId, "Duplicate period on this day", false)
                    addIssue(next.localId, "Duplicate period on this day", false)
                } else if (curr.endMinutes!! > next.startMinutes!!) {
                    addIssue(curr.localId, "Overlaps with ${next.subjectName.ifBlank { "next period" }}", false)
                    addIssue(next.localId, "Overlaps with ${curr.subjectName.ifBlank { "previous period" }}", false)
                }
            }
        }
        return result
    }

    fun checkSinglePeriodConflict(
        existing: List<PeriodEntity>,
        candidateId: Long,
        dayOfWeek: Int,
        startMinutes: Int,
        endMinutes: Int
    ): String? {
        val conflict = existing.firstOrNull {
            it.id != candidateId &&
                it.dayOfWeek == dayOfWeek &&
                startMinutes < it.endMinutes &&
                endMinutes > it.startMinutes
        } ?: return null
        return "Overlaps with ${conflict.subjectName} (${TimeFormatUtils.formatMinutes12h(conflict.startMinutes)}–${TimeFormatUtils.formatMinutes12h(conflict.endMinutes)})"
    }

    fun colorIndexForSubject(subjectName: String, type: PeriodType): Int {
        if (type == PeriodType.SHORT_BREAK || type == PeriodType.LUNCH_BREAK) return 6
        if (type == PeriodType.FREE_PERIOD) return 7
        val hash = subjectName.trim().lowercase().hashCode()
        return (hash and 0x7FFFFFFF) % 6
    }
}
