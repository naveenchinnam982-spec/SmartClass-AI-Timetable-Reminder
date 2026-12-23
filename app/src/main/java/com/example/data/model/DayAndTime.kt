package com.example.data.model

import java.util.Calendar
import java.util.Locale

enum class DayOfWeekType(val isoValue: Int, val displayName: String, val shortName: String) {
    MONDAY(1, "Monday", "Mon"),
    TUESDAY(2, "Tuesday", "Tue"),
    WEDNESDAY(3, "Wednesday", "Wed"),
    THURSDAY(4, "Thursday", "Thu"),
    FRIDAY(5, "Friday", "Fri"),
    SATURDAY(6, "Saturday", "Sat"),
    SUNDAY(7, "Sunday", "Sun");

    fun toCalendarDay(): Int = when (this) {
        MONDAY -> Calendar.MONDAY
        TUESDAY -> Calendar.TUESDAY
        WEDNESDAY -> Calendar.WEDNESDAY
        THURSDAY -> Calendar.THURSDAY
        FRIDAY -> Calendar.FRIDAY
        SATURDAY -> Calendar.SATURDAY
        SUNDAY -> Calendar.SUNDAY
    }

    companion object {
        fun fromIso(iso: Int): DayOfWeekType = entries.firstOrNull { it.isoValue == iso } ?: MONDAY

        fun fromCalendarDay(calendarDay: Int): DayOfWeekType = when (calendarDay) {
            Calendar.MONDAY -> MONDAY
            Calendar.TUESDAY -> TUESDAY
            Calendar.WEDNESDAY -> WEDNESDAY
            Calendar.THURSDAY -> THURSDAY
            Calendar.FRIDAY -> FRIDAY
            Calendar.SATURDAY -> SATURDAY
            Calendar.SUNDAY -> SUNDAY
            else -> MONDAY
        }

        fun today(calendar: Calendar = Calendar.getInstance()): DayOfWeekType =
            fromCalendarDay(calendar.get(Calendar.DAY_OF_WEEK))

        fun fromString(raw: String): DayOfWeekType? {
            val cleaned = raw.trim().lowercase(Locale.ROOT)
            return when {
                cleaned.startsWith("mon") -> MONDAY
                cleaned.startsWith("tue") -> TUESDAY
                cleaned.startsWith("wed") -> WEDNESDAY
                cleaned.startsWith("thu") -> THURSDAY
                cleaned.startsWith("fri") -> FRIDAY
                cleaned.startsWith("sat") -> SATURDAY
                cleaned.startsWith("sun") -> SUNDAY
                else -> null
            }
        }
    }
}

enum class PeriodType(val label: String, val isClassLike: Boolean, val isBreak: Boolean) {
    CLASS("Class", true, false),
    LAB("Lab", true, false),
    SHORT_BREAK("Short Break", false, true),
    LUNCH_BREAK("Lunch Break", false, true),
    FREE_PERIOD("Free Period", false, false);

    companion object {
        fun fromString(raw: String?): PeriodType {
            val value = raw?.trim()?.uppercase(Locale.ROOT).orEmpty()
            return when {
                value.contains("LUNCH") -> LUNCH_BREAK
                value.contains("SHORT") || value.contains("BREAK") || value.contains("RECESS") || value.contains("TEA") -> SHORT_BREAK
                value.contains("FREE") || value.contains("LIBRARY") || value.contains("IDLE") || value.contains("EMPTY") -> FREE_PERIOD
                value.contains("LAB") || value.contains("PRACTICAL") -> LAB
                else -> CLASS
            }
        }
    }
}

object TimeFormatUtils {
    /**
     * Parses "08:30", "8:30 AM", "14:15", "2:30 PM", "09.15", etc. into minutes from midnight (0..1439).
     * Returns null if unparseable or invalid so the app never invents missing timings.
     */
    fun parseTimeToMinutes(raw: String?): Int? {
        if (raw.isNullOrBlank()) return null
        val cleaned = raw.trim().uppercase(Locale.ROOT).replace('.', ':')
        val isPm = cleaned.contains("PM")
        val isAm = cleaned.contains("AM")
        val digitsOnly = cleaned
            .replace("AM", "")
            .replace("PM", "")
            .trim()

        val match = Regex("^(\\d{1,2}):(\\d{2})$").find(digitsOnly) ?: return null
        var hour = match.groupValues[1].toIntOrNull() ?: return null
        val minute = match.groupValues[2].toIntOrNull() ?: return null

        if (minute !in 0..59) return null
        if (isPm || isAm) {
            if (hour !in 1..12) return null
            if (isAm && hour == 12) hour = 0
            if (isPm && hour < 12) hour += 12
        } else if (hour !in 0..23) {
            return null
        }
        return hour * 60 + minute
    }

    fun formatMinutes12h(minutes: Int): String {
        val clamped = minutes.coerceIn(0, 1439)
        val hour24 = clamped / 60
        val min = clamped % 60
        val amPm = if (hour24 < 12) "AM" else "PM"
        val hour12 = when {
            hour24 == 0 -> 12
            hour24 > 12 -> hour24 - 12
            else -> hour24
        }
        return String.format(Locale.ROOT, "%d:%02d %s", hour12, min, amPm)
    }

    fun formatMinutes24h(minutes: Int): String {
        val clamped = minutes.coerceIn(0, 1439)
        return String.format(Locale.ROOT, "%02d:%02d", clamped / 60, clamped % 60)
    }

    fun currentMinutesOfDay(calendar: Calendar = Calendar.getInstance()): Int =
        calendar.get(Calendar.HOUR_OF_DAY) * 60 + calendar.get(Calendar.MINUTE)

    fun currentSecondsOfDay(calendar: Calendar = Calendar.getInstance()): Int =
        currentMinutesOfDay(calendar) * 60 + calendar.get(Calendar.SECOND)

    fun formatCountdown(secondsRemaining: Int): String {
        if (secondsRemaining <= 0) return "00:00"
        val hours = secondsRemaining / 3600
        val minutes = (secondsRemaining % 3600) / 60
        val seconds = secondsRemaining % 60
        return if (hours > 0) {
            String.format(Locale.ROOT, "%dh %02dm %02ds", hours, minutes, seconds)
        } else {
            String.format(Locale.ROOT, "%02d:%02d", minutes, seconds)
        }
    }

    fun formatDateKey(calendar: Calendar = Calendar.getInstance()): String = String.format(
        Locale.ROOT,
        "%04d-%02d-%02d",
        calendar.get(Calendar.YEAR),
        calendar.get(Calendar.MONTH) + 1,
        calendar.get(Calendar.DAY_OF_MONTH)
    )

    fun formatFriendlyDate(calendar: Calendar = Calendar.getInstance()): String {
        val months = arrayOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")
        val day = calendar.get(Calendar.DAY_OF_MONTH)
        val month = months[calendar.get(Calendar.MONTH).coerceIn(0, 11)]
        val year = calendar.get(Calendar.YEAR)
        return "$month $day, $year"
    }
}
