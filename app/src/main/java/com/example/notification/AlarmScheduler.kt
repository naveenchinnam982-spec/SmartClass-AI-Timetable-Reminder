package com.example.notification

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.example.data.local.PreferencesRepository
import com.example.data.local.UserPreferences
import com.example.data.model.DayOfWeekType
import com.example.data.model.PeriodEntity
import com.example.data.repository.TimetableRepository
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.security.MessageDigest
import java.util.Calendar
import java.util.TimeZone
import java.util.concurrent.TimeUnit

private const val TAG = "AlarmScheduler"
private const val REGISTRY_PREFS = "smartclass_alarm_registry"
private const val KEY_REQUEST_CODES = "registered_request_codes"
private const val KEY_ALARM_METADATA = "registered_alarm_metadata"
private const val KEY_SCHEDULE_FINGERPRINT = "schedule_fingerprint"
private const val SYNC_WORK_NAME = "smartclass_alarm_health_sync"

object AlarmActionTypes {
    const val TYPE_MORNING = "MORNING"
    const val TYPE_BEFORE_5 = "BEFORE_5"
    const val TYPE_BEFORE_10 = "BEFORE_10"
    const val TYPE_START = "START"
    const val TYPE_BREAK = "BREAK"
    const val TYPE_MIDNIGHT = "MIDNIGHT"

    const val EXTRA_TYPE = "extra_alarm_type"
    const val EXTRA_PERIOD_ID = "extra_period_id"
    const val EXTRA_DAY_ISO = "extra_day_iso"
    const val EXTRA_MINUTES_OF_DAY = "extra_minutes_of_day"
    const val EXTRA_REQUEST_CODE = "extra_request_code"
    const val EXTRA_LEAD_MINUTES = "extra_lead_minutes"
}

class AlarmScheduler(
    private val context: Context,
    private val timetableRepository: TimetableRepository,
    private val preferencesRepository: PreferencesRepository
) {
    private val mutex = Mutex()

    private fun alarmManager(): AlarmManager? =
        context.getSystemService(AlarmManager::class.java)

    private fun registryPrefs() =
        context.getSharedPreferences(REGISTRY_PREFS, Context.MODE_PRIVATE)

    /**
     * Rebuilds all AlarmManager alarms atomically from saved Room + DataStore state.
     * When [force] is false, skips cancel/re-register if the active schedule, preferences,
     * timezone, and exact-alarm permission fingerprint are unchanged (prevents duplicate
     * rescheduling on app restarts and periodic WorkManager health checks).
     */
    suspend fun rescheduleAll(force: Boolean = true): Int = mutex.withLock {
        val prefs = preferencesRepository.getCurrent()
        val periods = timetableRepository.getActivePeriodsOnce()
        val activeTimetableId = timetableRepository.getActiveTimetableOnce()?.id ?: -1L
        val canExact = canScheduleExact()
        val fingerprint = computeFingerprint(activeTimetableId, prefs, periods, canExact)

        NotificationHelper.ensureChannels(context, prefs)

        if (!force) {
            val savedFingerprint = registryPrefs().getString(KEY_SCHEDULE_FINGERPRINT, null)
            val savedCodes = registryPrefs().getStringSet(KEY_REQUEST_CODES, emptySet()).orEmpty()
            if (savedFingerprint == fingerprint && (savedCodes.isNotEmpty() || !prefs.notificationsEnabled)) {
                Log.d(TAG, "Alarm schedule unchanged (fingerprint match, ${savedCodes.size} alarms active) — skipping redundant reschedule.")
                return savedCodes.size
            }
        }

        // Always cancel previously registered alarms before creating updated ones.
        cancelAllRegisteredLocked()

        if (!prefs.notificationsEnabled) {
            registryPrefs().edit()
                .putStringSet(KEY_REQUEST_CODES, emptySet())
                .putStringSet(KEY_ALARM_METADATA, emptySet())
                .putString(KEY_SCHEDULE_FINGERPRINT, fingerprint)
                .commit()
            preferencesRepository.recordAlarmSync()
            Log.d(TAG, "Notifications disabled — all alarms cleared.")
            return 0
        }

        val scheduledCodes = mutableSetOf<String>()
        val metadataEntries = mutableSetOf<String>()

        fun registerAlarm(
            requestCode: Int,
            triggerAtMillis: Long,
            type: String,
            periodId: Long,
            dayIso: Int,
            minutesOfDay: Int,
            leadMinutes: Int = 5
        ) {
            scheduleSingle(
                requestCode = requestCode,
                triggerAtMillis = triggerAtMillis,
                type = type,
                periodId = periodId,
                dayIso = dayIso,
                minutesOfDay = minutesOfDay,
                leadMinutes = leadMinutes,
                canExact = canExact
            )
            scheduledCodes.add(requestCode.toString())
            metadataEntries.add("$requestCode|$type|$periodId|$dayIso|$minutesOfDay|$leadMinutes|$triggerAtMillis")
        }

        // 0. Daily midnight rollover alarm (00:00:05) to automatically refresh the new weekday schedule
        registerAlarm(
            requestCode = MIDNIGHT_REQUEST_CODE,
            triggerAtMillis = nextMidnightTriggerMillis(),
            type = AlarmActionTypes.TYPE_MIDNIGHT,
            periodId = -1L,
            dayIso = DayOfWeekType.today().isoValue,
            minutesOfDay = 0
        )

        // 1. Morning daily summary alarms (default 8:30 AM, skipping temporarily disabled weekdays)
        if (prefs.morningSummaryEnabled) {
            val morningMinutes = (prefs.morningHour.coerceIn(0, 23) * 60) + prefs.morningMinute.coerceIn(0, 59)
            for (day in DayOfWeekType.entries) {
                if (day.isoValue in prefs.disabledDaysIso) continue
                registerAlarm(
                    requestCode = morningRequestCode(day.isoValue),
                    triggerAtMillis = nextWeeklyTriggerMillis(day, morningMinutes),
                    type = AlarmActionTypes.TYPE_MORNING,
                    periodId = -1L,
                    dayIso = day.isoValue,
                    minutesOfDay = morningMinutes
                )
            }
        }

        // 2. Period and break alarms (only valid active periods with reminders enabled)
        for (period in periods) {
            if (!period.isReminderEnabled) continue
            if (period.dayOfWeek in prefs.disabledDaysIso) continue
            if (period.endMinutes <= period.startMinutes) continue
            if (period.startMinutes !in 0..1439) continue
            val day = period.dayType

            if (period.periodType.isClassLike) {
                val primaryLead = prefs.reminderMinutesBefore.coerceIn(1, 60)
                if (prefs.beforeFiveMinEnabled) {
                    val m = period.startMinutes - primaryLead
                    if (m >= 0) {
                        registerAlarm(
                            requestCode = periodRequestCode(period.id, 1),
                            triggerAtMillis = nextWeeklyTriggerMillis(day, m),
                            type = AlarmActionTypes.TYPE_BEFORE_5,
                            periodId = period.id,
                            dayIso = day.isoValue,
                            minutesOfDay = m,
                            leadMinutes = primaryLead
                        )
                    }
                }
                if (prefs.beforeTenMinEnabled && (!prefs.beforeFiveMinEnabled || primaryLead != 10)) {
                    val m = period.startMinutes - 10
                    if (m >= 0) {
                        registerAlarm(
                            requestCode = periodRequestCode(period.id, 2),
                            triggerAtMillis = nextWeeklyTriggerMillis(day, m),
                            type = AlarmActionTypes.TYPE_BEFORE_10,
                            periodId = period.id,
                            dayIso = day.isoValue,
                            minutesOfDay = m,
                            leadMinutes = 10
                        )
                    }
                }
                if (prefs.exactStartEnabled) {
                    registerAlarm(
                        requestCode = periodRequestCode(period.id, 0),
                        triggerAtMillis = nextWeeklyTriggerMillis(day, period.startMinutes),
                        type = AlarmActionTypes.TYPE_START,
                        periodId = period.id,
                        dayIso = day.isoValue,
                        minutesOfDay = period.startMinutes
                    )
                }
            } else if (period.periodType.isBreak && prefs.breakNotificationsEnabled) {
                registerAlarm(
                    requestCode = periodRequestCode(period.id, 3),
                    triggerAtMillis = nextWeeklyTriggerMillis(day, period.startMinutes),
                    type = AlarmActionTypes.TYPE_BREAK,
                    periodId = period.id,
                    dayIso = day.isoValue,
                    minutesOfDay = period.startMinutes
                )
            }
        }

        // Use synchronous commit() so registry cannot be lost if process is killed right after receiver finishes.
        registryPrefs().edit()
            .putStringSet(KEY_REQUEST_CODES, scheduledCodes)
            .putStringSet(KEY_ALARM_METADATA, metadataEntries)
            .putString(KEY_SCHEDULE_FINGERPRINT, fingerprint)
            .commit()
        preferencesRepository.recordAlarmSync()
        Log.d(TAG, "Scheduled ${scheduledCodes.size} SmartClass alarms (exact=$canExact).")
        return scheduledCodes.size
    }

    fun cancelPeriodAlarms(periodId: Long) {
        val am = alarmManager() ?: return
        val existing = registryPrefs().getStringSet(KEY_REQUEST_CODES, emptySet()).orEmpty().toMutableSet()
        val existingMeta = registryPrefs().getStringSet(KEY_ALARM_METADATA, emptySet()).orEmpty().toMutableSet()
        val cancelledCodes = mutableSetOf<String>()
        for (slot in 0..3) {
            val rc = periodRequestCode(periodId, slot)
            val pi = buildPendingIntent(rc, AlarmActionTypes.TYPE_START, periodId, 1, 0, create = false)
            if (pi != null) {
                am.cancel(pi)
                pi.cancel()
            }
            existing.remove(rc.toString())
            cancelledCodes.add("$rc|")
        }
        existingMeta.removeAll { entry -> cancelledCodes.any { prefix -> entry.startsWith(prefix) } }
        registryPrefs().edit()
            .putStringSet(KEY_REQUEST_CODES, existing)
            .putStringSet(KEY_ALARM_METADATA, existingMeta)
            .remove(KEY_SCHEDULE_FINGERPRINT)
            .commit()
    }

    fun rescheduleNextWeekOccurrence(
        requestCode: Int,
        type: String,
        periodId: Long,
        dayIso: Int,
        minutesOfDay: Int,
        leadMinutes: Int = 5
    ) {
        val day = DayOfWeekType.fromIso(dayIso)
        val triggerAt = nextWeeklyTriggerMillis(day, minutesOfDay, forceNextWeekIfClose = true)
        scheduleSingle(requestCode, triggerAt, type, periodId, dayIso, minutesOfDay, leadMinutes, canScheduleExact())
    }

    fun canScheduleExact(): Boolean {
        val am = alarmManager() ?: return false
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            am.canScheduleExactAlarms()
        } else {
            true
        }
    }

    fun getScheduledAlarmMetadata(): Set<String> =
        registryPrefs().getStringSet(KEY_ALARM_METADATA, emptySet()).orEmpty()

    private fun cancelAllRegisteredLocked() {
        val am = alarmManager() ?: return
        val saved = registryPrefs().getStringSet(KEY_REQUEST_CODES, emptySet()).orEmpty()
        for (raw in saved) {
            val rc = raw.toIntOrNull() ?: continue
            val pi = buildPendingIntent(rc, AlarmActionTypes.TYPE_START, -1L, 1, 0, create = false)
            if (pi != null) {
                am.cancel(pi)
                pi.cancel()
            }
        }
        registryPrefs().edit()
            .remove(KEY_REQUEST_CODES)
            .remove(KEY_ALARM_METADATA)
            .remove(KEY_SCHEDULE_FINGERPRINT)
            .commit()
    }

    private fun scheduleSingle(
        requestCode: Int,
        triggerAtMillis: Long,
        type: String,
        periodId: Long,
        dayIso: Int,
        minutesOfDay: Int,
        leadMinutes: Int = 5,
        canExact: Boolean = canScheduleExact()
    ) {
        val am = alarmManager() ?: return
        val pendingIntent = buildPendingIntent(
            requestCode = requestCode,
            type = type,
            periodId = periodId,
            dayIso = dayIso,
            minutesOfDay = minutesOfDay,
            leadMinutes = leadMinutes,
            create = true
        ) ?: return

        try {
            if (canExact) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pendingIntent)
            } else {
                // Graceful fallback when exact alarm permission is unavailable on Android 12+
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pendingIntent)
            }
        } catch (e: SecurityException) {
            Log.w(TAG, "Exact alarm denied, falling back to setAndAllowWhileIdle", e)
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pendingIntent)
        }
    }

    private fun buildPendingIntent(
        requestCode: Int,
        type: String,
        periodId: Long,
        dayIso: Int,
        minutesOfDay: Int,
        leadMinutes: Int = 5,
        create: Boolean
    ): PendingIntent? {
        val intent = Intent(context, PeriodAlarmReceiver::class.java).apply {
            action = "com.example.smartclass.ALARM_$requestCode"
            putExtra(AlarmActionTypes.EXTRA_TYPE, type)
            putExtra(AlarmActionTypes.EXTRA_PERIOD_ID, periodId)
            putExtra(AlarmActionTypes.EXTRA_DAY_ISO, dayIso)
            putExtra(AlarmActionTypes.EXTRA_MINUTES_OF_DAY, minutesOfDay)
            putExtra(AlarmActionTypes.EXTRA_REQUEST_CODE, requestCode)
            putExtra(AlarmActionTypes.EXTRA_LEAD_MINUTES, leadMinutes)
        }
        val flags = if (create) {
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        } else {
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        }
        return PendingIntent.getBroadcast(context, requestCode, intent, flags)
    }

    private fun computeFingerprint(
        activeTimetableId: Long,
        prefs: UserPreferences,
        periods: List<PeriodEntity>,
        canExact: Boolean
    ): String {
        val raw = buildString {
            append("tt=").append(activeTimetableId)
            append("|tz=").append(TimeZone.getDefault().id)
            append("|ex=").append(canExact)
            append("|en=").append(prefs.notificationsEnabled)
            append("|ms=").append(prefs.morningSummaryEnabled)
            append("|mh=").append(prefs.morningHour).append(':').append(prefs.morningMinute)
            append("|b5=").append(prefs.beforeFiveMinEnabled).append(':').append(prefs.reminderMinutesBefore)
            append("|b10=").append(prefs.beforeTenMinEnabled)
            append("|st=").append(prefs.exactStartEnabled)
            append("|br=").append(prefs.breakNotificationsEnabled)
            append("|dis=").append(prefs.disabledDaysIso.sorted().joinToString(","))
            periods.sortedBy { it.id }.forEach { p ->
                append("|p=").append(p.id)
                    .append(':').append(p.dayOfWeek)
                    .append(':').append(p.startMinutes)
                    .append(':').append(p.endMinutes)
                    .append(':').append(p.type)
                    .append(':').append(p.isReminderEnabled)
                    .append(':').append(p.subjectName)
                    .append(':').append(p.roomNumber)
            }
        }
        return runCatching {
            val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
            digest.joinToString("") { "%02x".format(it) }
        }.getOrDefault(raw.hashCode().toString())
    }

    fun getScheduledAlarmCount(): Int =
        registryPrefs().getStringSet(KEY_REQUEST_CODES, emptySet())?.size ?: 0

    fun enqueuePeriodicHealthSync() {
        runCatching {
            val request = PeriodicWorkRequestBuilder<AlarmSyncWorker>(12, TimeUnit.HOURS).build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                SYNC_WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request
            )
        }.onFailure { err ->
            Log.w(TAG, "Skipping periodic WorkManager enqueue: ${err.message}")
        }
    }

    companion object {
        const val MIDNIGHT_REQUEST_CODE = 99_999

        fun morningRequestCode(dayIso: Int): Int = 100_000 + dayIso

        fun nextMidnightTriggerMillis(): Long {
            val target = Calendar.getInstance().apply {
                add(Calendar.DAY_OF_YEAR, 1)
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 5)
                set(Calendar.MILLISECOND, 0)
            }
            return target.timeInMillis
        }

        fun periodRequestCode(periodId: Long, slot: Int): Int {
            val safeId = (periodId and 0x0FFFFFL).toInt()
            return 1_000_000 + safeId * 4 + slot
        }

        fun nextWeeklyTriggerMillis(
            day: DayOfWeekType,
            minutesOfDay: Int,
            forceNextWeekIfClose: Boolean = false
        ): Long {
            val now = Calendar.getInstance()
            val target = Calendar.getInstance().apply {
                set(Calendar.DAY_OF_WEEK, day.toCalendarDay())
                set(Calendar.HOUR_OF_DAY, (minutesOfDay / 60).coerceIn(0, 23))
                set(Calendar.MINUTE, (minutesOfDay % 60).coerceIn(0, 59))
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            val threshold = if (forceNextWeekIfClose) now.timeInMillis + 60_000L else now.timeInMillis + 2_000L
            if (target.timeInMillis <= threshold) {
                target.add(Calendar.WEEK_OF_YEAR, 1)
            }
            return target.timeInMillis
        }
    }
}
