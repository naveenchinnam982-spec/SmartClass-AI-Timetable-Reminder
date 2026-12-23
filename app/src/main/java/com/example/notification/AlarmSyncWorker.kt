package com.example.notification

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.example.SmartClassApp

class AlarmSyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        return try {
            val app = applicationContext as? SmartClassApp ?: return Result.failure()
            val count = app.alarmScheduler.rescheduleAll(force = false)
            Log.d("AlarmSyncWorker", "Background health check synced $count alarms.")
            Result.success()
        } catch (e: Exception) {
            Log.e("AlarmSyncWorker", "Background alarm sync failed", e)
            Result.retry()
        }
    }
}
