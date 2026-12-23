package com.example.ui.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.data.model.DayOfWeekType
import com.example.ui.screens.AiProcessingScreen
import com.example.ui.screens.AppSettingsScreen
import com.example.ui.screens.DailyTimetableScreen
import com.example.ui.screens.DashboardScreen
import com.example.ui.screens.NotificationSettingsScreen
import com.example.ui.screens.OnboardingScreen
import com.example.ui.screens.PeriodDetailsScreen
import com.example.ui.screens.SplashScreen
import com.example.ui.screens.TimetablePreviewScreen
import com.example.ui.screens.UploadTimetableScreen
import com.example.ui.screens.WeeklyTimetableScreen
import com.example.ui.viewmodel.SmartClassViewModel

object AppRoutes {
    const val SPLASH = "splash"
    const val ONBOARDING = "onboarding"
    const val DASHBOARD = "dashboard"
    const val UPLOAD = "upload"
    const val INITIAL_UPLOAD = "initial_upload"
    const val AI_PROCESSING = "ai_processing"
    const val PREVIEW = "timetable_preview"
    const val WEEKLY = "weekly_timetable"
    const val DAILY = "daily_timetable/{dayIso}"
    const val PERIOD_DETAILS = "period_details/{periodId}/{defaultDayIso}"
    const val NOTIFICATION_SETTINGS = "notification_settings"
    const val APP_SETTINGS = "app_settings"

    fun daily(dayIso: Int) = "daily_timetable/$dayIso"
    fun periodDetails(periodId: Long, defaultDayIso: Int) = "period_details/$periodId/$defaultDayIso"
}

private data class TopTabItem(
    val route: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

private val returningUserTabs = listOf(
    TopTabItem(AppRoutes.DASHBOARD, "Home", Icons.Rounded.Home, Icons.Outlined.Home, "nav_home"),
    TopTabItem(AppRoutes.WEEKLY, "Weekly", Icons.Rounded.CalendarMonth, Icons.Outlined.CalendarMonth, "nav_weekly"),
    TopTabItem(AppRoutes.NOTIFICATION_SETTINGS, "Alerts", Icons.Rounded.Notifications, Icons.Outlined.Notifications, "nav_alerts"),
    TopTabItem(AppRoutes.APP_SETTINGS, "Settings", Icons.Rounded.Settings, Icons.Outlined.Settings, "nav_settings")
)

private val firstTimeTabs = listOf(
    TopTabItem(AppRoutes.DASHBOARD, "Home", Icons.Rounded.Home, Icons.Outlined.Home, "nav_home"),
    TopTabItem(AppRoutes.WEEKLY, "Weekly", Icons.Rounded.CalendarMonth, Icons.Outlined.CalendarMonth, "nav_weekly"),
    TopTabItem(AppRoutes.UPLOAD, "Upload", Icons.Rounded.UploadFile, Icons.Outlined.UploadFile, "nav_upload"),
    TopTabItem(AppRoutes.NOTIFICATION_SETTINGS, "Alerts", Icons.Rounded.Notifications, Icons.Outlined.Notifications, "nav_alerts")
)

@Composable
fun SmartClassNavHost(
    viewModel: SmartClassViewModel,
    initialOpenDayIso: Int? = null,
    openDailyViewToken: Int = 0
) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route

    val preferences by viewModel.preferences.collectAsStateWithLifecycle()
    val isStartupReady by viewModel.isStartupReady.collectAsStateWithLifecycle()
    val startupHasTimetable by viewModel.startupHasTimetable.collectAsStateWithLifecycle()
    val activeTimetable by viewModel.activeTimetable.collectAsStateWithLifecycle()
    val allTimetables by viewModel.allTimetables.collectAsStateWithLifecycle()
    val activePeriods by viewModel.activePeriods.collectAsStateWithLifecycle()
    val holidays by viewModel.holidays.collectAsStateWithLifecycle()
    val selectedWeekDay by viewModel.selectedWeekDay.collectAsStateWithLifecycle()
    val now by viewModel.currentTimeTick.collectAsStateWithLifecycle()
    val uploadState by viewModel.uploadState.collectAsStateWithLifecycle()
    val aiState by viewModel.aiState.collectAsStateWithLifecycle()
    val draftPreview by viewModel.draftPreview.collectAsStateWithLifecycle()
    val systemStatus by viewModel.systemStatus.collectAsStateWithLifecycle()
    val scheduledAlarmCount by viewModel.scheduledAlarmCount.collectAsStateWithLifecycle()
    val isOnline by viewModel.isOnline.collectAsStateWithLifecycle()
    val toastMsg by viewModel.statusToastMessage.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(toastMsg) {
        val msg = toastMsg ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearToast()
    }

    LaunchedEffect(initialOpenDayIso, openDailyViewToken, isStartupReady) {
        if (initialOpenDayIso != null && initialOpenDayIso in 1..7) {
            viewModel.selectWeekDay(DayOfWeekType.fromIso(initialOpenDayIso))
            if (openDailyViewToken > 0 && isStartupReady) {
                navController.navigate(AppRoutes.daily(initialOpenDayIso)) {
                    launchSingleTop = true
                }
            }
        }
    }

    // Once a timetable is permanently saved, hide the Upload tab so returning users
    // go straight to Home / Weekly / Alerts / Settings and only replace explicitly.
    val hasSavedTimetable = preferences.initialSetupCompleted || startupHasTimetable || activePeriods.isNotEmpty()
    val activeTabs = if (hasSavedTimetable) returningUserTabs else firstTimeTabs
    val topBarRoutes = remember(activeTabs) { activeTabs.map { it.route }.toSet() }
    val showBottomNav = currentRoute in topBarRoutes

    fun navigateTopLevel(route: String) {
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp && showBottomNav

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            bottomBar = {
                if (showBottomNav && !useRail) {
                    NavigationBar {
                        activeTabs.forEach { tab ->
                            val selected = currentRoute == tab.route
                            NavigationBarItem(
                                selected = selected,
                                onClick = { navigateTopLevel(tab.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = tab.label
                                    )
                                },
                                label = { Text(tab.label) },
                                modifier = Modifier.testTag(tab.testTag)
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useRail) {
                    NavigationRail {
                        activeTabs.forEach { tab ->
                            val selected = currentRoute == tab.route
                            NavigationRailItem(
                                selected = selected,
                                onClick = { navigateTopLevel(tab.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = tab.label
                                    )
                                },
                                label = { Text(tab.label) },
                                modifier = Modifier.testTag(tab.testTag)
                            )
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f)) {
                    NavHost(
                        navController = navController,
                        startDestination = AppRoutes.SPLASH
                    ) {
                        composable(AppRoutes.SPLASH) {
                            SplashScreen(
                                isReady = isStartupReady,
                                onFinished = {
                                    val dest = when {
                                        hasSavedTimetable -> AppRoutes.DASHBOARD
                                        !preferences.onboardingCompleted -> AppRoutes.ONBOARDING
                                        else -> AppRoutes.INITIAL_UPLOAD
                                    }
                                    navController.navigate(dest) {
                                        popUpTo(AppRoutes.SPLASH) { inclusive = true }
                                    }
                                }
                            )
                        }

                        composable(AppRoutes.ONBOARDING) {
                            OnboardingScreen(
                                onComplete = { name ->
                                    viewModel.completeOnboarding(name) {
                                        val next = if (hasSavedTimetable) AppRoutes.DASHBOARD else AppRoutes.INITIAL_UPLOAD
                                        navController.navigate(next) {
                                            popUpTo(AppRoutes.ONBOARDING) { inclusive = true }
                                        }
                                    }
                                }
                            )
                        }

                        // One-time setup upload screen (never shown again once timetable is saved)
                        composable(AppRoutes.INITIAL_UPLOAD) {
                            UploadTimetableScreen(
                                uploadState = uploadState,
                                isOnline = isOnline,
                                isInitialSetup = true,
                                onImagePicked = viewModel::onImagePicked,
                                onDocumentPicked = viewModel::onDocumentPicked,
                                onPickerError = viewModel::onPickerError,
                                onManualTextChanged = viewModel::updateManualText,
                                onClearSelection = viewModel::clearSelectedUpload,
                                onExtractClicked = { useText ->
                                    viewModel.startAiExtraction(useText) {
                                        navController.navigate(AppRoutes.AI_PROCESSING)
                                    }
                                },
                                onAddManualOffline = {
                                    navController.navigate(AppRoutes.periodDetails(0L, selectedWeekDay.isoValue))
                                },
                                onSkipSetup = {
                                    navController.navigate(AppRoutes.DASHBOARD) {
                                        popUpTo(AppRoutes.INITIAL_UPLOAD) { inclusive = true }
                                    }
                                }
                            )
                        }

                        composable(AppRoutes.DASHBOARD) {
                            DashboardScreen(
                                preferences = preferences,
                                activeTimetableName = activeTimetable?.name,
                                allPeriods = activePeriods,
                                now = now,
                                holidayLabel = viewModel.todayHolidayLabel(now),
                                isTodayPaused = DayOfWeekType.today(now).isoValue in preferences.disabledDaysIso,
                                systemStatus = systemStatus,
                                scheduledAlarmCount = scheduledAlarmCount,
                                onUploadClick = { navController.navigate(AppRoutes.UPLOAD) },
                                onEditTimetable = { navigateTopLevel(AppRoutes.WEEKLY) },
                                onRestoreToday = { viewModel.setDayTemporarilyDisabled(DayOfWeekType.today(now), false) },
                                onAddManualPeriod = { dayIso ->
                                    navController.navigate(AppRoutes.periodDetails(0L, dayIso))
                                },
                                onOpenPeriodDetails = { id ->
                                    navController.navigate(AppRoutes.periodDetails(id, DayOfWeekType.today(now).isoValue))
                                },
                                onOpenDailyView = { dayIso ->
                                    navController.navigate(AppRoutes.daily(dayIso))
                                },
                                onOpenNotificationSettings = { navigateTopLevel(AppRoutes.NOTIFICATION_SETTINGS) },
                                onOpenAppSettings = { navigateTopLevel(AppRoutes.APP_SETTINGS) },
                                onPermissionChanged = { viewModel.refreshSystemStatus() }
                            )
                        }

                        // Explicit replacement upload flow (only opened intentionally by the user)
                        composable(AppRoutes.UPLOAD) {
                            UploadTimetableScreen(
                                uploadState = uploadState,
                                isOnline = isOnline,
                                isInitialSetup = !hasSavedTimetable,
                                onImagePicked = viewModel::onImagePicked,
                                onDocumentPicked = viewModel::onDocumentPicked,
                                onPickerError = viewModel::onPickerError,
                                onManualTextChanged = viewModel::updateManualText,
                                onClearSelection = viewModel::clearSelectedUpload,
                                onExtractClicked = { useText ->
                                    viewModel.startAiExtraction(useText) {
                                        navController.navigate(AppRoutes.AI_PROCESSING)
                                    }
                                },
                                onAddManualOffline = {
                                    navController.navigate(AppRoutes.periodDetails(0L, selectedWeekDay.isoValue))
                                }
                            )
                        }

                        composable(AppRoutes.AI_PROCESSING) {
                            AiProcessingScreen(
                                aiState = aiState,
                                onExtractionSuccess = {
                                    viewModel.resetAiState()
                                    navController.navigate(AppRoutes.PREVIEW) {
                                        popUpTo(AppRoutes.AI_PROCESSING) { inclusive = true }
                                    }
                                },
                                onCancel = {
                                    viewModel.cancelAiExtraction()
                                    navController.popBackStack()
                                },
                                onRetry = {
                                    val useText = uploadState.payload == null && uploadState.manualText.isNotBlank()
                                    viewModel.startAiExtraction(useText, forceRetry = true) {}
                                },
                                onAddManually = {
                                    viewModel.resetAiState()
                                    navController.navigate(AppRoutes.periodDetails(0L, selectedWeekDay.isoValue)) {
                                        popUpTo(AppRoutes.AI_PROCESSING) { inclusive = true }
                                    }
                                },
                                onBack = {
                                    viewModel.resetAiState()
                                    navController.popBackStack()
                                }
                            )
                        }

                        composable(AppRoutes.PREVIEW) {
                            TimetablePreviewScreen(
                                state = draftPreview,
                                hasExistingTimetable = activeTimetable != null,
                                onTitleChanged = viewModel::updateDraftTitle,
                                onReplaceActiveChanged = viewModel::updateDraftReplaceActive,
                                onToggleSelected = viewModel::toggleDraftPeriodSelected,
                                onUpsertDraft = viewModel::upsertDraftPeriod,
                                onDeleteDraft = viewModel::deleteDraftPeriod,
                                onSaveApproved = {
                                    viewModel.saveDraftTimetable {
                                        navController.navigate(AppRoutes.DASHBOARD) {
                                            popUpTo(navController.graph.id) { inclusive = true }
                                        }
                                    }
                                },
                                onBack = { navController.popBackStack() }
                            )
                        }

                        composable(AppRoutes.WEEKLY) {
                            WeeklyTimetableScreen(
                                selectedDay = selectedWeekDay,
                                allPeriods = activePeriods,
                                disabledDaysIso = preferences.disabledDaysIso,
                                onSelectDay = viewModel::selectWeekDay,
                                onToggleDayDisabled = viewModel::setDayTemporarilyDisabled,
                                onAddPeriod = { dayIso ->
                                    navController.navigate(AppRoutes.periodDetails(0L, dayIso))
                                },
                                onOpenPeriodDetails = { id ->
                                    navController.navigate(AppRoutes.periodDetails(id, selectedWeekDay.isoValue))
                                },
                                onOpenDailyView = { dayIso ->
                                    navController.navigate(AppRoutes.daily(dayIso))
                                },
                                onUploadClick = { navController.navigate(AppRoutes.UPLOAD) }
                            )
                        }

                        composable(
                            route = AppRoutes.DAILY,
                            arguments = listOf(navArgument("dayIso") { type = NavType.IntType })
                        ) { entry ->
                            val dayIso = entry.arguments?.getInt("dayIso") ?: DayOfWeekType.today().isoValue
                            DailyTimetableScreen(
                                day = DayOfWeekType.fromIso(dayIso),
                                allPeriods = activePeriods,
                                onChangeDay = { newDay ->
                                    navController.navigate(AppRoutes.daily(newDay.isoValue)) {
                                        popUpTo(AppRoutes.DAILY) { inclusive = true }
                                    }
                                },
                                onAddPeriod = { d ->
                                    navController.navigate(AppRoutes.periodDetails(0L, d))
                                },
                                onOpenPeriodDetails = { id ->
                                    navController.navigate(AppRoutes.periodDetails(id, dayIso))
                                },
                                onBack = { navController.popBackStack() }
                            )
                        }

                        composable(
                            route = AppRoutes.PERIOD_DETAILS,
                            arguments = listOf(
                                navArgument("periodId") { type = NavType.LongType },
                                navArgument("defaultDayIso") { type = NavType.IntType }
                            )
                        ) { entry ->
                            val periodId = entry.arguments?.getLong("periodId") ?: 0L
                            val defaultDay = entry.arguments?.getInt("defaultDayIso") ?: DayOfWeekType.today().isoValue
                            PeriodDetailsScreen(
                                periodId = periodId,
                                defaultDayIso = defaultDay,
                                allPeriods = activePeriods,
                                onLoadPeriod = viewModel::loadPeriodForEdit,
                                onSave = { id, day, num, subj, fac, room, start, end, type, notes, rem ->
                                    viewModel.savePeriod(
                                        id, day, num, subj, fac, room, start, end, type, notes, rem
                                    ) {
                                        navController.popBackStack()
                                    }
                                },
                                onDelete = { id ->
                                    viewModel.deletePeriod(id) {
                                        navController.popBackStack()
                                    }
                                },
                                onBack = { navController.popBackStack() }
                            )
                        }

                        composable(AppRoutes.NOTIFICATION_SETTINGS) {
                            NotificationSettingsScreen(
                                preferences = preferences,
                                activePeriods = activePeriods,
                                systemStatus = systemStatus,
                                scheduledAlarmCount = scheduledAlarmCount,
                                onToggleAll = viewModel::updateNotificationsEnabled,
                                onToggleMorning = viewModel::updateMorningSummaryEnabled,
                                onMorningTimeChanged = viewModel::updateMorningTime,
                                onToggleNoClass = viewModel::updateNoClassNotificationEnabled,
                                onToggleBefore5 = viewModel::updateBeforeFiveMinEnabled,
                                onReminderMinutesChanged = viewModel::updateReminderMinutesBefore,
                                onToggleBefore10 = viewModel::updateBeforeTenMinEnabled,
                                onToggleExactStart = viewModel::updateExactStartEnabled,
                                onToggleBreaks = viewModel::updateBreakNotificationsEnabled,
                                onSoundModeChanged = viewModel::updateSoundMode,
                                onCustomSoundPicked = viewModel::updateCustomSound,
                                onVibrationPatternChanged = viewModel::updateVibrationPattern,
                                onToggleHighPriority = viewModel::updateHighPriorityEnabled,
                                onTestNotification = viewModel::sendTestNotification,
                                onPreviewMorningNotification = viewModel::sendMorningPreviewNotification,
                                onSyncNow = viewModel::syncAlarmsNow,
                                onRefreshStatus = viewModel::refreshSystemStatus,
                                onOpenAppSettings = { navigateTopLevel(AppRoutes.APP_SETTINGS) }
                            )
                        }

                        composable(AppRoutes.APP_SETTINGS) {
                            AppSettingsScreen(
                                preferences = preferences,
                                timetables = allTimetables,
                                holidays = holidays,
                                onUpdateName = viewModel::updateStudentName,
                                onUpdateTheme = viewModel::updateThemeMode,
                                onActivateTimetable = viewModel::activateTimetableVersion,
                                onRenameTimetable = viewModel::renameTimetableVersion,
                                onDeleteTimetable = viewModel::deleteTimetableVersion,
                                onAddHoliday = viewModel::addHoliday,
                                onRemoveHoliday = viewModel::removeHoliday,
                                onRestoreNormalTimetable = viewModel::restoreNormalTimetable,
                                onUploadNewTimetable = {
                                    navController.navigate(AppRoutes.UPLOAD)
                                },
                                onBack = {
                                    if (!navController.popBackStack()) {
                                        navigateTopLevel(AppRoutes.DASHBOARD)
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}
