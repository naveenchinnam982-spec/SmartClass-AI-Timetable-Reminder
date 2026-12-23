package com.example

import android.app.Application
import com.example.ai.GeminiTimetableExtractor
import com.example.data.local.PreferencesRepository
import com.example.data.local.SmartClassDatabase
import com.example.data.repository.TimetableRepository
import com.example.notification.AlarmScheduler
import com.example.notification.NotificationHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class SmartClassApp : Application() {
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val database: SmartClassDatabase by lazy { SmartClassDatabase.getInstance(this) }
    val preferencesRepository: PreferencesRepository by lazy { PreferencesRepository(this) }
    val timetableRepository: TimetableRepository by lazy { TimetableRepository(database.timetableDao()) }
    val alarmScheduler: AlarmScheduler by lazy {
        AlarmScheduler(this, timetableRepository, preferencesRepository)
    }
    val aiExtractor: GeminiTimetableExtractor by lazy { GeminiTimetableExtractor(this) }

    override fun onCreate() {
        super.onCreate()
        // Note: Firebase App Check is strictly initialized in MainActivity.onCreate(intent), never here.
        appScope.launch {
            val prefs = preferencesRepository.getCurrent()
            NotificationHelper.ensureChannels(this@SmartClassApp, prefs)
            alarmScheduler.enqueuePeriodicHealthSync()
        }
    }
}
