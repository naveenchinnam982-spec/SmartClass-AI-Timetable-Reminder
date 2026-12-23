package com.example.data.local

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.dataStore by preferencesDataStore(name = "smartclass_prefs")

enum class ThemeMode(val label: String) {
    SYSTEM("System"),
    LIGHT("Light"),
    DARK("Dark");

    companion object {
        fun fromString(value: String?): ThemeMode =
            entries.firstOrNull { it.name == value } ?: SYSTEM
    }
}

enum class NotificationSoundMode(val label: String, val subtitle: String) {
    DEFAULT("System Default", "Device notification chime"),
    ALARM("Alarm Tone", "Clearer alert for noisy rooms"),
    RINGTONE("Classic Ring", "Longer ring-style chime"),
    CUSTOM("Custom Tone", "Picked from device sounds"),
    SILENT("Silent", "Visual banner & vibration only");

    companion object {
        fun fromString(value: String?): NotificationSoundMode =
            entries.firstOrNull { it.name == value } ?: DEFAULT
    }
}

enum class VibrationPattern(val label: String, val subtitle: String, val timings: LongArray) {
    GENTLE("Gentle", "Two soft taps", longArrayOf(0, 180, 110, 180)),
    STANDARD("Standard", "Clear balanced pulse", longArrayOf(0, 320, 160, 320)),
    PULSE("Triple Pulse", "Distinct urgent pattern", longArrayOf(0, 120, 80, 120, 80, 260)),
    OFF("Off", "No vibration", longArrayOf());

    companion object {
        fun fromString(value: String?): VibrationPattern =
            entries.firstOrNull { it.name == value } ?: GENTLE
    }
}

data class UserPreferences(
    val studentName: String = "",
    val onboardingCompleted: Boolean = false,
    val initialSetupCompleted: Boolean = false,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val notificationsEnabled: Boolean = true,
    val morningSummaryEnabled: Boolean = true,
    val morningHour: Int = 8,
    val morningMinute: Int = 30,
    val noClassNotificationEnabled: Boolean = true,
    val beforeFiveMinEnabled: Boolean = true,
    val reminderMinutesBefore: Int = 5,
    val beforeTenMinEnabled: Boolean = false,
    val exactStartEnabled: Boolean = true,
    val breakNotificationsEnabled: Boolean = true,
    val soundEnabled: Boolean = true,
    val soundMode: NotificationSoundMode = NotificationSoundMode.DEFAULT,
    val customSoundUri: String = "",
    val customSoundTitle: String = "",
    val vibrationEnabled: Boolean = true,
    val vibrationPattern: VibrationPattern = VibrationPattern.GENTLE,
    val highPriorityEnabled: Boolean = true,
    val disabledDaysIso: Set<Int> = emptySet(),
    val lastAlarmSyncEpochMs: Long = 0L
)

class PreferencesRepository(private val context: Context) {
    private object Keys {
        val STUDENT_NAME = stringPreferencesKey("student_name")
        val ONBOARDING_COMPLETED = booleanPreferencesKey("onboarding_completed")
        val INITIAL_SETUP_COMPLETED = booleanPreferencesKey("initial_setup_completed")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val NOTIFICATIONS_ENABLED = booleanPreferencesKey("notifications_enabled")
        val MORNING_SUMMARY_ENABLED = booleanPreferencesKey("morning_summary_enabled")
        val MORNING_HOUR = intPreferencesKey("morning_hour")
        val MORNING_MINUTE = intPreferencesKey("morning_minute")
        val NO_CLASS_NOTIFICATION_ENABLED = booleanPreferencesKey("no_class_notification_enabled")
        val BEFORE_FIVE_MIN_ENABLED = booleanPreferencesKey("before_five_min_enabled")
        val REMINDER_MINUTES_BEFORE = intPreferencesKey("reminder_minutes_before")
        val BEFORE_TEN_MIN_ENABLED = booleanPreferencesKey("before_ten_min_enabled")
        val EXACT_START_ENABLED = booleanPreferencesKey("exact_start_enabled")
        val BREAK_NOTIFICATIONS_ENABLED = booleanPreferencesKey("break_notifications_enabled")
        val SOUND_ENABLED = booleanPreferencesKey("sound_enabled")
        val SOUND_MODE = stringPreferencesKey("sound_mode")
        val CUSTOM_SOUND_URI = stringPreferencesKey("custom_sound_uri")
        val CUSTOM_SOUND_TITLE = stringPreferencesKey("custom_sound_title")
        val VIBRATION_ENABLED = booleanPreferencesKey("vibration_enabled")
        val VIBRATION_PATTERN = stringPreferencesKey("vibration_pattern")
        val HIGH_PRIORITY_ENABLED = booleanPreferencesKey("high_priority_enabled")
        val DISABLED_DAYS_ISO = stringSetPreferencesKey("disabled_days_iso")
        val LAST_ALARM_SYNC = longPreferencesKey("last_alarm_sync_ms")
    }

    val preferences: Flow<UserPreferences> = context.dataStore.data
        .catch { e ->
            if (e is IOException) emit(emptyPreferences()) else throw e
        }
        .map { p ->
            val soundEnabled = p[Keys.SOUND_ENABLED] ?: true
            val resolvedSoundMode = p[Keys.SOUND_MODE]?.let { NotificationSoundMode.fromString(it) }
                ?: if (soundEnabled) NotificationSoundMode.DEFAULT else NotificationSoundMode.SILENT
            val vibrationEnabled = p[Keys.VIBRATION_ENABLED] ?: true
            val resolvedVibrationPattern = p[Keys.VIBRATION_PATTERN]?.let { VibrationPattern.fromString(it) }
                ?: if (vibrationEnabled) VibrationPattern.GENTLE else VibrationPattern.OFF

            UserPreferences(
                studentName = p[Keys.STUDENT_NAME].orEmpty(),
                onboardingCompleted = p[Keys.ONBOARDING_COMPLETED] ?: false,
                initialSetupCompleted = p[Keys.INITIAL_SETUP_COMPLETED] ?: false,
                themeMode = ThemeMode.fromString(p[Keys.THEME_MODE]),
                notificationsEnabled = p[Keys.NOTIFICATIONS_ENABLED] ?: true,
                morningSummaryEnabled = p[Keys.MORNING_SUMMARY_ENABLED] ?: true,
                morningHour = p[Keys.MORNING_HOUR] ?: 8,
                morningMinute = p[Keys.MORNING_MINUTE] ?: 30,
                noClassNotificationEnabled = p[Keys.NO_CLASS_NOTIFICATION_ENABLED] ?: true,
                beforeFiveMinEnabled = p[Keys.BEFORE_FIVE_MIN_ENABLED] ?: true,
                reminderMinutesBefore = (p[Keys.REMINDER_MINUTES_BEFORE] ?: 5).coerceIn(1, 60),
                beforeTenMinEnabled = p[Keys.BEFORE_TEN_MIN_ENABLED] ?: false,
                exactStartEnabled = p[Keys.EXACT_START_ENABLED] ?: true,
                breakNotificationsEnabled = p[Keys.BREAK_NOTIFICATIONS_ENABLED] ?: true,
                soundEnabled = resolvedSoundMode != NotificationSoundMode.SILENT,
                soundMode = resolvedSoundMode,
                customSoundUri = p[Keys.CUSTOM_SOUND_URI].orEmpty(),
                customSoundTitle = p[Keys.CUSTOM_SOUND_TITLE].orEmpty(),
                vibrationEnabled = resolvedVibrationPattern != VibrationPattern.OFF,
                vibrationPattern = resolvedVibrationPattern,
                highPriorityEnabled = p[Keys.HIGH_PRIORITY_ENABLED] ?: true,
                disabledDaysIso = p[Keys.DISABLED_DAYS_ISO]?.mapNotNull { it.toIntOrNull() }?.toSet().orEmpty(),
                lastAlarmSyncEpochMs = p[Keys.LAST_ALARM_SYNC] ?: 0L
            )
        }

    suspend fun getCurrent(): UserPreferences = preferences.first()

    suspend fun completeOnboarding(studentName: String) {
        context.dataStore.edit {
            it[Keys.STUDENT_NAME] = studentName.trim()
            it[Keys.ONBOARDING_COMPLETED] = true
        }
    }

    suspend fun setInitialSetupCompleted(completed: Boolean) {
        context.dataStore.edit {
            it[Keys.INITIAL_SETUP_COMPLETED] = completed
        }
    }

    suspend fun updateStudentName(name: String) {
        context.dataStore.edit { it[Keys.STUDENT_NAME] = name.trim() }
    }

    suspend fun updateThemeMode(mode: ThemeMode) {
        context.dataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun updateNotificationsEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.NOTIFICATIONS_ENABLED] = enabled }
    }

    suspend fun updateMorningSummaryEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.MORNING_SUMMARY_ENABLED] = enabled }
    }

    suspend fun updateMorningTime(hour: Int, minute: Int) {
        context.dataStore.edit {
            it[Keys.MORNING_HOUR] = hour.coerceIn(0, 23)
            it[Keys.MORNING_MINUTE] = minute.coerceIn(0, 59)
        }
    }

    suspend fun updateNoClassNotificationEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.NO_CLASS_NOTIFICATION_ENABLED] = enabled }
    }

    suspend fun updateBeforeFiveMinEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.BEFORE_FIVE_MIN_ENABLED] = enabled }
    }

    suspend fun updateReminderMinutesBefore(minutes: Int) {
        context.dataStore.edit {
            it[Keys.REMINDER_MINUTES_BEFORE] = minutes.coerceIn(1, 60)
        }
    }

    suspend fun updateBeforeTenMinEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.BEFORE_TEN_MIN_ENABLED] = enabled }
    }

    suspend fun updateExactStartEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.EXACT_START_ENABLED] = enabled }
    }

    suspend fun updateBreakNotificationsEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.BREAK_NOTIFICATIONS_ENABLED] = enabled }
    }

    suspend fun updateSoundEnabled(enabled: Boolean) {
        context.dataStore.edit {
            it[Keys.SOUND_ENABLED] = enabled
            it[Keys.SOUND_MODE] = if (enabled) {
                val existing = it[Keys.CUSTOM_SOUND_URI].orEmpty()
                if (existing.isNotBlank()) NotificationSoundMode.CUSTOM.name else NotificationSoundMode.DEFAULT.name
            } else {
                NotificationSoundMode.SILENT.name
            }
        }
    }

    suspend fun updateSoundMode(mode: NotificationSoundMode) {
        context.dataStore.edit {
            it[Keys.SOUND_MODE] = mode.name
            it[Keys.SOUND_ENABLED] = mode != NotificationSoundMode.SILENT
        }
    }

    suspend fun updateCustomSound(uri: String, title: String) {
        context.dataStore.edit {
            it[Keys.CUSTOM_SOUND_URI] = uri
            it[Keys.CUSTOM_SOUND_TITLE] = title
            it[Keys.SOUND_MODE] = if (uri.isNotBlank()) {
                NotificationSoundMode.CUSTOM.name
            } else {
                NotificationSoundMode.DEFAULT.name
            }
            it[Keys.SOUND_ENABLED] = true
        }
    }

    suspend fun updateVibrationEnabled(enabled: Boolean) {
        context.dataStore.edit {
            it[Keys.VIBRATION_ENABLED] = enabled
            it[Keys.VIBRATION_PATTERN] = if (enabled) {
                VibrationPattern.GENTLE.name
            } else {
                VibrationPattern.OFF.name
            }
        }
    }

    suspend fun updateVibrationPattern(pattern: VibrationPattern) {
        context.dataStore.edit {
            it[Keys.VIBRATION_PATTERN] = pattern.name
            it[Keys.VIBRATION_ENABLED] = pattern != VibrationPattern.OFF
        }
    }

    suspend fun updateHighPriorityEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.HIGH_PRIORITY_ENABLED] = enabled }
    }

    suspend fun setDayTemporarilyDisabled(dayIso: Int, disabled: Boolean) {
        context.dataStore.edit { prefs ->
            val current = prefs[Keys.DISABLED_DAYS_ISO]?.toMutableSet() ?: mutableSetOf()
            if (disabled) current.add(dayIso.toString()) else current.remove(dayIso.toString())
            prefs[Keys.DISABLED_DAYS_ISO] = current
        }
    }

    suspend fun restoreAllDisabledDays() {
        context.dataStore.edit { it.remove(Keys.DISABLED_DAYS_ISO) }
    }

    suspend fun recordAlarmSync(epochMs: Long = System.currentTimeMillis()) {
        context.dataStore.edit { it[Keys.LAST_ALARM_SYNC] = epochMs }
    }
}
