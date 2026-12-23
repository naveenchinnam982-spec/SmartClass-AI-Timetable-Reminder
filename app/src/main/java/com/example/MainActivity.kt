package com.example

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ai.configureAppCheck
import com.example.data.local.ThemeMode
import com.example.notification.NotificationHelper
import com.example.ui.navigation.SmartClassNavHost
import com.example.ui.theme.SmartClassTheme
import com.example.ui.viewmodel.SmartClassViewModel

class MainActivity : ComponentActivity() {
    private val viewModel: SmartClassViewModel by viewModels()
    private var openDayIsoState by mutableStateOf<Int?>(null)
    private var openDailyViewToken by mutableStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // STEP 1: Configure Firebase App Check with launch intent before any UI or Firebase operations.
        configureAppCheck(this, intent)

        enableEdgeToEdge()

        consumeNotificationIntent(intent)

        setContent {
            val prefs by viewModel.preferences.collectAsStateWithLifecycle()
            val darkTheme = when (prefs.themeMode) {
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }

            // Refresh notification/exact-alarm/battery status whenever user returns from Settings.
            val lifecycleOwner = LocalLifecycleOwner.current
            DisposableEffect(lifecycleOwner) {
                val observer = LifecycleEventObserver { _, event ->
                    if (event == Lifecycle.Event.ON_RESUME) {
                        viewModel.refreshSystemStatus()
                    }
                }
                lifecycleOwner.lifecycle.addObserver(observer)
                onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
            }

            SmartClassTheme(darkTheme = darkTheme) {
                SmartClassNavHost(
                    viewModel = viewModel,
                    initialOpenDayIso = openDayIsoState,
                    openDailyViewToken = openDailyViewToken
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        consumeNotificationIntent(intent)
    }

    private fun consumeNotificationIntent(intent: Intent?) {
        val dayIso = intent?.getIntExtra(NotificationHelper.EXTRA_OPEN_DAY, -1)?.takeIf { it in 1..7 }
        if (dayIso != null) {
            openDayIsoState = dayIso
            if (intent.getBooleanExtra(NotificationHelper.EXTRA_OPEN_DAILY_VIEW, false)) {
                openDailyViewToken += 1
            }
        }
    }
}
