package com.example.notification

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.example.SmartClassApp
import com.example.data.model.DayOfWeekType
import com.example.data.model.TimeFormatUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

private const val TAG = "PeriodAlarmReceiver"
private const val FIRED_LOG_PREFS = "smartclass_fired_log"

class PeriodAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val type = intent.getStringExtra(AlarmActionTypes.EXTRA_TYPE) ?: return
        val periodId = intent.getLongExtra(AlarmActionTypes.EXTRA_PERIOD_ID, -1L)
        val dayIso = intent.getIntExtra(AlarmActionTypes.EXTRA_DAY_ISO, 1)
        val minutesOfDay = intent.getIntExtra(AlarmActionTypes.EXTRA_MINUTES_OF_DAY, 0)
        val requestCode = intent.getIntExtra(AlarmActionTypes.EXTRA_REQUEST_CODE, 0)
        val leadMinutesExtra = intent.getIntExtra(AlarmActionTypes.EXTRA_LEAD_MINUTES, -1)

        val app = context.applicationContext as? SmartClassApp ?: return
        val pendingResult = goAsync()

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val prefs = app.preferencesRepository.getCurrent()
                val dateKey = TimeFormatUtils.formatDateKey()

                if (type == AlarmActionTypes.TYPE_MIDNIGHT) {
                    Log.d(TAG, "Midnight rollover triggered — syncing new weekday schedule alarms.")
                    pruneOldFiredKeys(context, dateKey)
                    app.alarmScheduler.rescheduleAll(force = true)
                    return@launch
                }

                // Duplicate guard: never deliver the same alarm twice on the same date.
                val dedupeKey = "${type}_${periodId}_${dayIso}_$dateKey"
                val firedPrefs = context.getSharedPreferences(FIRED_LOG_PREFS, Context.MODE_PRIVATE)
                val alreadyFired = firedPrefs.getBoolean(dedupeKey, false)

                var shouldRearmNextWeek = false

                if (prefs.notificationsEnabled && dayIso !in prefs.disabledDaysIso) {
                    val holiday = app.timetableRepository.isHoliday(dateKey)
                    val today = DayOfWeekType.fromIso(dayIso)
                    val activeTimetableId = app.timetableRepository.getActiveTimetableOnce()?.id

                    when (type) {
                        AlarmActionTypes.TYPE_MORNING -> {
                            val expectedMorningMinutes = (prefs.morningHour.coerceIn(0, 23) * 60) + prefs.morningMinute.coerceIn(0, 59)
                            val isTimeMatch = minutesOfDay == expectedMorningMinutes
                            if (prefs.morningSummaryEnabled && isTimeMatch) {
                                shouldRearmNextWeek = true
                                if (!alreadyFired) {
                                    val todayPeriods = app.timetableRepository.getActivePeriodsForDayOnce(dayIso)
                                    val posted = NotificationHelper.showMorningSummaryNotification(
                                        context = context,
                                        prefs = prefs,
                                        day = today,
                                        dayPeriods = todayPeriods,
                                        holidayLabel = holiday?.label
                                    )
                                    if (posted) markFired(firedPrefs, dedupeKey, dateKey)
                                }
                            } else {
                                Log.d(TAG, "Skipping stale morning alarm (expected=$expectedMorningMinutes, got=$minutesOfDay, enabled=${prefs.morningSummaryEnabled})")
                            }
                        }

                        AlarmActionTypes.TYPE_BEFORE_5 -> {
                            if (prefs.beforeFiveMinEnabled && periodId > 0 && activeTimetableId != null) {
                                val period = app.timetableRepository.getPeriodById(periodId)
                                val mins = if (leadMinutesExtra > 0) leadMinutesExtra else prefs.reminderMinutesBefore.coerceIn(1, 60)
                                val expectedMin = period?.let { it.startMinutes - mins }
                                val isValid = period != null &&
                                    period.timetableId == activeTimetableId &&
                                    period.isReminderEnabled &&
                                    period.periodType.isClassLike &&
                                    period.dayOfWeek == dayIso &&
                                    period.endMinutes > period.startMinutes &&
                                    minutesOfDay == expectedMin
                                if (isValid) {
                                    shouldRearmNextWeek = true
                                    if (holiday == null && !alreadyFired) {
                                        val posted = NotificationHelper.showBeforePeriodNotification(context, prefs, period, mins)
                                        if (posted) markFired(firedPrefs, dedupeKey, dateKey)
                                    }
                                } else {
                                    Log.d(TAG, "Skipping stale/inactive BEFORE_5 alarm for periodId=$periodId")
                                }
                            }
                        }

                        AlarmActionTypes.TYPE_BEFORE_10 -> {
                            if (prefs.beforeTenMinEnabled && periodId > 0 && activeTimetableId != null) {
                                val period = app.timetableRepository.getPeriodById(periodId)
                                val expectedMin = period?.let { it.startMinutes - 10 }
                                val isValid = period != null &&
                                    period.timetableId == activeTimetableId &&
                                    period.isReminderEnabled &&
                                    period.periodType.isClassLike &&
                                    period.dayOfWeek == dayIso &&
                                    period.endMinutes > period.startMinutes &&
                                    minutesOfDay == expectedMin
                                if (isValid) {
                                    shouldRearmNextWeek = true
                                    if (holiday == null && !alreadyFired) {
                                        val posted = NotificationHelper.showBeforePeriodNotification(context, prefs, period, 10)
                                        if (posted) markFired(firedPrefs, dedupeKey, dateKey)
                                    }
                                } else {
                                    Log.d(TAG, "Skipping stale/inactive BEFORE_10 alarm for periodId=$periodId")
                                }
                            }
                        }

                        AlarmActionTypes.TYPE_START -> {
                            if (prefs.exactStartEnabled && periodId > 0 && activeTimetableId != null) {
                                val period = app.timetableRepository.getPeriodById(periodId)
                                val isValid = period != null &&
                                    period.timetableId == activeTimetableId &&
                                    period.isReminderEnabled &&
                                    period.periodType.isClassLike &&
                                    period.dayOfWeek == dayIso &&
                                    period.endMinutes > period.startMinutes &&
                                    minutesOfDay == period.startMinutes
                                if (isValid) {
                                    shouldRearmNextWeek = true
                                    if (holiday == null && !alreadyFired) {
                                        val posted = NotificationHelper.showPeriodStartNotification(context, prefs, period)
                                        if (posted) markFired(firedPrefs, dedupeKey, dateKey)
                                    }
                                } else {
                                    Log.d(TAG, "Skipping stale/inactive START alarm for periodId=$periodId")
                                }
                            }
                        }

                        AlarmActionTypes.TYPE_BREAK -> {
                            if (prefs.breakNotificationsEnabled && periodId > 0 && activeTimetableId != null) {
                                val period = app.timetableRepository.getPeriodById(periodId)
                                val isValid = period != null &&
                                    period.timetableId == activeTimetableId &&
                                    period.isReminderEnabled &&
                                    period.periodType.isBreak &&
                                    period.dayOfWeek == dayIso &&
                                    period.endMinutes > period.startMinutes &&
                                    minutesOfDay == period.startMinutes
                                if (isValid) {
                                    shouldRearmNextWeek = true
                                    if (holiday == null && !alreadyFired) {
                                        val nextClass = app.timetableRepository.getActivePeriodsForDayOnce(dayIso)
                                            .filter { it.periodType.isClassLike && it.startMinutes >= period.endMinutes }
                                            .minByOrNull { it.startMinutes }
                                        val posted = NotificationHelper.showBreakNotification(context, prefs, period, nextClass)
                                        if (posted) markFired(firedPrefs, dedupeKey, dateKey)
                                    }
                                } else {
                                    Log.d(TAG, "Skipping stale/inactive BREAK alarm for periodId=$periodId")
                                }
                            }
                        }
                    }
                }

                // Only re-arm next week's occurrence if this alarm is still valid in the active timetable & settings!
                if (shouldRearmNextWeek && requestCode > 0) {
                    app.alarmScheduler.rescheduleNextWeekOccurrence(
                        requestCode = requestCode,
                        type = type,
                        periodId = periodId,
                        dayIso = dayIso,
                        minutesOfDay = minutesOfDay,
                        leadMinutes = if (leadMinutesExtra > 0) leadMinutesExtra else prefs.reminderMinutesBefore
                    )
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error handling alarm $type for period $periodId", e)
            } finally {
                pendingResult.finish()
            }
        }
    }

    private fun markFired(prefs: android.content.SharedPreferences, dedupeKey: String, todayDateKey: String) {
        val editor = prefs.edit()
        // Prune only stale entries from prior days — never wipe today's dedupe keys!
        prefs.all.keys.forEach { key ->
            val keyDate = key.substringAfterLast('_')
            if (keyDate.length == 10 && keyDate != todayDateKey) {
                editor.remove(key)
            }
        }
        editor.putBoolean(dedupeKey, true).commit()
    }

    private fun pruneOldFiredKeys(context: Context, todayDateKey: String) {
        val prefs = context.getSharedPreferences(FIRED_LOG_PREFS, Context.MODE_PRIVATE)
        val editor = prefs.edit()
        var removed = false
        prefs.all.keys.forEach { key ->
            val keyDate = key.substringAfterLast('_')
            if (keyDate.length == 10 && keyDate != todayDateKey) {
                editor.remove(key)
                removed = true
            }
        }
        if (removed) editor.commit()
    }
}
