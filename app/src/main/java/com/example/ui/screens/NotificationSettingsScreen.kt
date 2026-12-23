package com.example.ui.screens

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.BatteryAlert
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Coffee
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RocketLaunch
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.NotificationSoundMode
import com.example.data.local.UserPreferences
import com.example.data.local.VibrationPattern
import com.example.data.model.DayOfWeekType
import com.example.data.model.PeriodEntity
import com.example.data.model.TimeFormatUtils
import com.example.notification.NotificationSystemStatus
import com.example.notification.PermissionUtils
import com.example.ui.components.SmartClassTimePickerDialog
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.SuccessGreen

private val BrandBlue = Color(0xFF2B46E5)
private val BrandPurple = Color(0xFF7C3AED)
private val BrandIndigo = Color(0xFF4F46E5)
private val BreakAmber = Color(0xFFD97706)
private val LEAD_MINUTE_OPTIONS = listOf(5, 10, 15, 20)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NotificationSettingsScreen(
    preferences: UserPreferences,
    activePeriods: List<PeriodEntity>,
    systemStatus: NotificationSystemStatus,
    scheduledAlarmCount: Int,
    onToggleAll: (Boolean) -> Unit,
    onToggleMorning: (Boolean) -> Unit,
    onMorningTimeChanged: (hour: Int, minute: Int) -> Unit,
    onToggleNoClass: (Boolean) -> Unit,
    onToggleBefore5: (Boolean) -> Unit,
    onReminderMinutesChanged: (Int) -> Unit,
    onToggleBefore10: (Boolean) -> Unit,
    onToggleExactStart: (Boolean) -> Unit,
    onToggleBreaks: (Boolean) -> Unit,
    onSoundModeChanged: (NotificationSoundMode) -> Unit,
    onCustomSoundPicked: (uri: String, title: String) -> Unit,
    onVibrationPatternChanged: (VibrationPattern) -> Unit,
    onToggleHighPriority: (Boolean) -> Unit,
    onTestNotification: () -> Unit,
    onPreviewMorningNotification: () -> Unit,
    onSyncNow: () -> Unit,
    onRefreshStatus: () -> Unit,
    onOpenAppSettings: () -> Unit
) {
    val context = LocalContext.current
    var showMorningPicker by remember { mutableStateOf(false) }
    var previewTab by remember { mutableIntStateOf(0) } // 0=Morning, 1=Upcoming, 2=Started, 3=Break

    val notifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { onRefreshStatus() }

    val ringtonePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val uri: Uri? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                result.data?.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI, Uri::class.java)
            } else {
                @Suppress("DEPRECATION")
                result.data?.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
            }
            if (uri != null) {
                val title = runCatching {
                    RingtoneManager.getRingtone(context, uri)?.getTitle(context)
                }.getOrNull()?.takeIf { it.isNotBlank() } ?: "Custom Tone"
                onCustomSoundPicked(uri.toString(), title)
            } else {
                onSoundModeChanged(NotificationSoundMode.SILENT)
            }
        }
    }

    fun openDeviceRingtonePicker() {
        runCatching {
            val intent = Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
                putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_NOTIFICATION)
                putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
                putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, true)
                putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, "Choose SmartClass Alert Tone")
                if (preferences.customSoundUri.isNotBlank()) {
                    putExtra(
                        RingtoneManager.EXTRA_RINGTONE_EXISTING_URI,
                        Uri.parse(preferences.customSoundUri)
                    )
                }
            }
            ringtonePickerLauncher.launch(intent)
        }.onFailure {
            onSoundModeChanged(NotificationSoundMode.DEFAULT)
        }
    }

    val today = DayOfWeekType.today()
    val todayPeriods = remember(activePeriods, today) {
        activePeriods.filter { it.dayOfWeek == today.isoValue }.sortedBy { it.startMinutes }
    }
    val allHealthy = systemStatus.postNotificationsGranted && systemStatus.exactAlarmsAllowed

    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 720.dp),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Header
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Notification Center",
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Text(
                            text = "Styled alerts powered by your saved timetable",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(
                        onClick = onOpenAppSettings,
                        modifier = Modifier.testTag("notif_open_app_settings")
                    ) {
                        Icon(Icons.Outlined.Settings, contentDescription = "Application settings")
                    }
                }
            }

            // Premium Gradient Hero Card
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(26.dp))
                        .background(
                            Brush.linearGradient(
                                colors = if (preferences.notificationsEnabled) {
                                    listOf(BrandBlue, BrandIndigo, BrandPurple)
                                } else {
                                    listOf(Color(0xFF475569), Color(0xFF334155))
                                }
                            )
                        )
                ) {
                    // Subtle layered decorative glow
                    Box(
                        modifier = Modifier
                            .size(140.dp)
                            .align(Alignment.TopEnd)
                            .offset(x = 32.dp, y = (-32).dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.10f))
                    )
                    Box(
                        modifier = Modifier
                            .size(96.dp)
                            .align(Alignment.BottomStart)
                            .offset(x = (-24).dp, y = 28.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.08f))
                    )

                    Column(
                        modifier = Modifier.padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(50.dp)
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(Color.White.copy(alpha = 0.18f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = if (preferences.notificationsEnabled) {
                                        Icons.Rounded.NotificationsActive
                                    } else {
                                        Icons.Rounded.NotificationsOff
                                    },
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(26.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(14.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (preferences.notificationsEnabled) "Smart Reminders Active" else "Reminders Paused",
                                    style = MaterialTheme.typography.titleLarge,
                                    color = Color.White
                                )
                                Text(
                                    text = "$scheduledAlarmCount alarms armed • ${if (allHealthy) "Healthy" else "Check permissions"}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color.White.copy(alpha = 0.85f)
                                )
                            }
                            Switch(
                                checked = preferences.notificationsEnabled,
                                onCheckedChange = onToggleAll,
                                modifier = Modifier.testTag("switch_all_notifications")
                            )
                        }

                        // Channel status chips inside hero
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            HeroPill("Daily Schedule", preferences.morningSummaryEnabled && preferences.notificationsEnabled)
                            HeroPill("Upcoming", preferences.beforeFiveMinEnabled && preferences.notificationsEnabled)
                            HeroPill("Class Started", preferences.exactStartEnabled && preferences.notificationsEnabled)
                            HeroPill("Breaks", preferences.breakNotificationsEnabled && preferences.notificationsEnabled)
                        }
                    }
                }
            }

            // Live Notification Shade Preview Card
            item {
                NotificationLivePreviewCard(
                    selectedTab = previewTab,
                    onSelectTab = { previewTab = it },
                    preferences = preferences,
                    day = today,
                    todayPeriods = todayPeriods,
                    onSendMorningPreview = onPreviewMorningNotification,
                    onSendTestAlert = onTestNotification
                )
            }

            // System Delivery Health Card
            item {
                PremiumSectionCard(
                    icon = Icons.Rounded.Alarm,
                    iconTint = BrandBlue,
                    title = "Background Reliability",
                    subtitle = "Ensures alerts fire when closed or locked"
                ) {
                    SystemStatusRow(
                        ok = systemStatus.postNotificationsGranted,
                        label = "Notification Permission",
                        detail = if (systemStatus.postNotificationsGranted) "Allowed" else "Required to show reminders",
                        actionLabel = "Grant",
                        onAction = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            } else {
                                PermissionUtils.openNotificationSettings(context)
                            }
                        }
                    )
                    HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                    SystemStatusRow(
                        ok = systemStatus.exactAlarmsAllowed,
                        label = "Exact Alarm Permission",
                        detail = if (systemStatus.exactAlarmsAllowed) "Minute-accurate delivery active" else "Using approximate fallback",
                        actionLabel = "Enable",
                        onAction = { PermissionUtils.openExactAlarmSettings(context) }
                    )
                    HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                    SystemStatusRow(
                        ok = systemStatus.ignoringBatteryOptimizations,
                        label = "Battery Optimization",
                        detail = if (systemStatus.ignoringBatteryOptimizations) "Unrestricted background delivery" else "May delay alerts in deep sleep",
                        actionLabel = "Allow",
                        onAction = { PermissionUtils.openBatteryOptimizationSettings(context) }
                    )
                }
            }

            // Morning Full-Day Schedule Card
            item {
                PremiumSectionCard(
                    icon = Icons.Rounded.WbSunny,
                    iconTint = BreakAmber,
                    title = "Morning Full-Day Schedule",
                    subtitle = "Expanded InboxStyle list of today's classes"
                ) {
                    SettingsSwitchRow(
                        title = "Daily Morning Notification",
                        subtitle = "Send complete weekday timetable every morning",
                        checked = preferences.morningSummaryEnabled,
                        enabled = preferences.notificationsEnabled,
                        onCheckedChange = onToggleMorning,
                        testTag = "switch_morning_summary"
                    )
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 4.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable(enabled = preferences.notificationsEnabled && preferences.morningSummaryEnabled) {
                                showMorningPicker = true
                            }
                            .padding(horizontal = 4.dp, vertical = 14.dp)
                            .testTag("morning_time_row"),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Morning Notification Time", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "Default is 8:30 AM • Tap to change",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.primaryContainer
                        ) {
                            Text(
                                text = TimeFormatUtils.formatMinutes12h(
                                    preferences.morningHour * 60 + preferences.morningMinute
                                ),
                                style = MaterialTheme.typography.titleSmall.copy(
                                    fontFamily = MonoFontFamily,
                                    fontWeight = FontWeight.Bold
                                ),
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                            )
                        }
                    }
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 4.dp))
                    SettingsSwitchRow(
                        title = "No-Class Day Greeting",
                        subtitle = "\"Enjoy your day! No classes scheduled today.\"",
                        checked = preferences.noClassNotificationEnabled,
                        enabled = preferences.notificationsEnabled && preferences.morningSummaryEnabled,
                        onCheckedChange = onToggleNoClass
                    )
                }
            }

            // Period & Break Reminders Card
            item {
                PremiumSectionCard(
                    icon = Icons.Rounded.Schedule,
                    iconTint = BrandPurple,
                    title = "Period & Break Alerts",
                    subtitle = "Automatic alerts from your saved weekly timetable"
                ) {
                    SettingsSwitchRow(
                        title = "Upcoming Class Reminder",
                        subtitle = "Countdown alert ${preferences.reminderMinutesBefore} min before every period",
                        checked = preferences.beforeFiveMinEnabled,
                        enabled = preferences.notificationsEnabled,
                        onCheckedChange = onToggleBefore5,
                        testTag = "switch_before_5"
                    )

                    AnimatedVisibility(visible = preferences.notificationsEnabled && preferences.beforeFiveMinEnabled) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 4.dp, vertical = 6.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "Reminder timing before class",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                LEAD_MINUTE_OPTIONS.forEach { mins ->
                                    FilterChip(
                                        selected = preferences.reminderMinutesBefore == mins,
                                        onClick = { onReminderMinutesChanged(mins) },
                                        label = { Text("$mins min") },
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .testTag("lead_minutes_${mins}"),
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                            selectedLabelColor = MaterialTheme.colorScheme.primary
                                        )
                                    )
                                }
                            }
                        }
                    }

                    HorizontalDivider(modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp))
                    SettingsSwitchRow(
                        title = "Bonus 10-Min Earlier Alert",
                        subtitle = "Extra reminder for walking between campus blocks",
                        checked = preferences.beforeTenMinEnabled,
                        enabled = preferences.notificationsEnabled && preferences.reminderMinutesBefore != 10,
                        onCheckedChange = onToggleBefore10,
                        testTag = "switch_before_10"
                    )
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 4.dp))
                    SettingsSwitchRow(
                        title = "At Period Start Time",
                        subtitle = "\"It's Class Time! 🚀\" when class begins",
                        checked = preferences.exactStartEnabled,
                        enabled = preferences.notificationsEnabled,
                        onCheckedChange = onToggleExactStart,
                        testTag = "switch_exact_start"
                    )
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 4.dp))
                    SettingsSwitchRow(
                        title = "Break & Lunch Reminders",
                        subtitle = "\"Break Time! ☕\" with next-class preview",
                        checked = preferences.breakNotificationsEnabled,
                        enabled = preferences.notificationsEnabled,
                        onCheckedChange = onToggleBreaks,
                        testTag = "switch_breaks"
                    )
                }
            }

            // Sound & Vibration Customization Card
            item {
                PremiumSectionCard(
                    icon = Icons.Rounded.MusicNote,
                    iconTint = BrandIndigo,
                    title = "Sound, Vibration & Style",
                    subtitle = "Creates dedicated Android 8+ notification channels"
                ) {
                    Text(
                        text = "Alert Sound",
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.padding(start = 4.dp, top = 4.dp, bottom = 6.dp)
                    )
                    FlowRow(
                        modifier = Modifier.padding(horizontal = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        NotificationSoundMode.entries.forEach { mode ->
                            val selected = preferences.soundMode == mode
                            FilterChip(
                                selected = selected,
                                enabled = preferences.notificationsEnabled,
                                onClick = {
                                    if (mode == NotificationSoundMode.CUSTOM) {
                                        openDeviceRingtonePicker()
                                    } else {
                                        onSoundModeChanged(mode)
                                    }
                                },
                                label = { Text(mode.label) },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("sound_mode_${mode.name.lowercase()}")
                            )
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 4.dp, top = 6.dp, bottom = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val activeTone = when (preferences.soundMode) {
                            NotificationSoundMode.CUSTOM -> preferences.customSoundTitle.ifBlank { "Custom device tone" }
                            else -> preferences.soundMode.subtitle
                        }
                        Text(
                            text = "Active: $activeTone",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(
                            onClick = { openDeviceRingtonePicker() },
                            enabled = preferences.notificationsEnabled,
                            modifier = Modifier.testTag("pick_custom_sound_button")
                        ) {
                            Text("Browse Tones")
                        }
                    }

                    HorizontalDivider(modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp))

                    Row(
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Rounded.Vibration,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Vibration Pattern", style = MaterialTheme.typography.titleSmall)
                    }
                    FlowRow(
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        VibrationPattern.entries.forEach { pattern ->
                            FilterChip(
                                selected = preferences.vibrationPattern == pattern,
                                enabled = preferences.notificationsEnabled,
                                onClick = { onVibrationPatternChanged(pattern) },
                                label = { Text(pattern.label) },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("vibration_pattern_${pattern.name.lowercase()}")
                            )
                        }
                    }

                    HorizontalDivider(modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp))
                    SettingsSwitchRow(
                        title = "Heads-Up Priority Banner",
                        subtitle = "Pop over active apps and lock screen",
                        checked = preferences.highPriorityEnabled,
                        enabled = preferences.notificationsEnabled,
                        onCheckedChange = onToggleHighPriority
                    )
                }
            }

            // Bottom Actions
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = onPreviewMorningNotification,
                            shape = RoundedCornerShape(16.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = BrandIndigo),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 50.dp)
                                .testTag("preview_morning_btn")
                        ) {
                            Icon(Icons.Rounded.WbSunny, null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Preview Day")
                        }
                        Button(
                            onClick = onTestNotification,
                            shape = RoundedCornerShape(16.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = BrandPurple),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 50.dp)
                                .testTag("test_notification_btn")
                        ) {
                            Icon(Icons.Rounded.NotificationsActive, null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Test Alert")
                        }
                    }
                    OutlinedButton(
                        onClick = onSyncNow,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("sync_alarms_btn")
                    ) {
                        Icon(Icons.Rounded.Refresh, null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Reschedule All Weekly Alarms Now")
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(16.dp)) }
        }
    }

    if (showMorningPicker) {
        SmartClassTimePickerDialog(
            title = "Morning Schedule Time",
            initialHour = preferences.morningHour,
            initialMinute = preferences.morningMinute,
            onDismiss = { showMorningPicker = false },
            onConfirm = { h, m ->
                onMorningTimeChanged(h, m)
                showMorningPicker = false
            }
        )
    }
}

@Composable
private fun HeroPill(label: String, active: Boolean) {
    val bg by animateColorAsState(
        targetValue = if (active) Color.White.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.08f),
        animationSpec = spring(),
        label = "hero_pill_bg"
    )
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = bg,
        border = BorderStroke(1.dp, Color.White.copy(alpha = if (active) 0.35f else 0.14f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(if (active) Color(0xFF4ADE80) else Color.White.copy(alpha = 0.45f))
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = Color.White.copy(alpha = if (active) 1f else 0.65f)
            )
        }
    }
}

@Composable
private fun PremiumSectionCard(
    icon: ImageVector,
    iconTint: Color,
    title: String,
    subtitle: String,
    content: @Composable () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        tonalElevation = 1.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(bottom = 10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(iconTint.copy(alpha = 0.12f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(20.dp))
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column {
                    Text(title, style = MaterialTheme.typography.titleMedium)
                    Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            content()
        }
    }
}

@Composable
private fun NotificationLivePreviewCard(
    selectedTab: Int,
    onSelectTab: (Int) -> Unit,
    preferences: UserPreferences,
    day: DayOfWeekType,
    todayPeriods: List<PeriodEntity>,
    onSendMorningPreview: () -> Unit,
    onSendTestAlert: () -> Unit
) {
    val classesOnly = todayPeriods.filter { it.periodType.isClassLike }
    val firstClass = classesOnly.firstOrNull()
    val firstBreak = todayPeriods.firstOrNull { it.periodType.isBreak }
    val tabLabels = listOf("Morning", "Upcoming", "Started", "Break")

    Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Live Notification Preview", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = "Real saved data",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                tabLabels.forEachIndexed { idx, label ->
                    FilterChip(
                        selected = selectedTab == idx,
                        onClick = { onSelectTab(idx) },
                        label = { Text(label) },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("preview_tab_${label.lowercase()}")
                    )
                }
            }

            AnimatedContent(
                targetState = selectedTab,
                transitionSpec = { fadeIn(spring()) togetherWith fadeOut(spring()) },
                label = "notif_preview_switch"
            ) { tab ->
                val (accent, badgeIcon, title, subText, lines, footer) = when (tab) {
                    0 -> PreviewSpec(
                        accent = BrandIndigo,
                        icon = Icons.Rounded.WbSunny,
                        title = "SMARTCLASS \u2600\uFE0F",
                        subText = "${day.displayName} • ${TimeFormatUtils.formatMinutes12h(preferences.morningHour * 60 + preferences.morningMinute)}",
                        lines = if (classesOnly.isEmpty()) {
                            listOf("No saved classes for ${day.displayName} yet — upload or add periods to preview your schedule.")
                        } else {
                            val visible = classesOnly.take(5)
                            val rem = (classesOnly.size - 5).coerceAtLeast(0)
                            listOf("TODAY'S ${day.displayName.uppercase()} CLASS SCHEDULE") +
                                visible.mapIndexed { i, p ->
                                    "${i + 1}. ${p.subjectName} • Room: ${p.displayRoom} • ${TimeFormatUtils.formatMinutes12h(p.startMinutes)} – ${TimeFormatUtils.formatMinutes12h(p.endMinutes)}"
                                } +
                                if (rem > 0) {
                                    listOf("+$rem more period(s) — tap to view full timetable")
                                } else {
                                    listOf("Total periods: ${classesOnly.size} • Have a productive day!")
                                }
                        },
                        footer = "View Today  •  Dismiss"
                    )
                    1 -> PreviewSpec(
                        accent = BrandBlue,
                        icon = Icons.Rounded.Schedule,
                        title = "Upcoming Class! \uD83D\uDCDA",
                        subText = if (firstClass != null) "Room: ${firstClass.displayRoom} • In ${preferences.reminderMinutesBefore}m" else "In ${preferences.reminderMinutesBefore} min",
                        lines = if (firstClass != null) {
                            listOf(
                                "Subject: ${firstClass.subjectName}",
                                "Room: ${firstClass.displayRoom}",
                                "Time: ${TimeFormatUtils.formatMinutes12h(firstClass.startMinutes)} – ${TimeFormatUtils.formatMinutes12h(firstClass.endMinutes)}",
                                "Your class starts in ${preferences.reminderMinutesBefore} minutes. Get ready!"
                            )
                        } else {
                            listOf("Add a class period to preview live countdown alerts with your subject and room.")
                        },
                        footer = "Open Class  •  Dismiss"
                    )
                    2 -> PreviewSpec(
                        accent = BrandPurple,
                        icon = Icons.Rounded.RocketLaunch,
                        title = "It's Class Time! \uD83D\uDE80",
                        subText = if (firstClass != null) "Room: ${firstClass.displayRoom} • Live Now" else "Live Now",
                        lines = if (firstClass != null) {
                            listOf(
                                "Subject: ${firstClass.subjectName}",
                                "Room: ${firstClass.displayRoom}",
                                "Time: ${TimeFormatUtils.formatMinutes12h(firstClass.startMinutes)} – ${TimeFormatUtils.formatMinutes12h(firstClass.endMinutes)}",
                                "Your ${firstClass.subjectName} period has started. Please reach your classroom!"
                            )
                        } else {
                            listOf("Add a class period to see your exact start-time alert preview.")
                        },
                        footer = "Open Schedule  •  Dismiss"
                    )
                    else -> PreviewSpec(
                        accent = BreakAmber,
                        icon = Icons.Rounded.Coffee,
                        title = "Break Time! \u2615",
                        subText = "Break",
                        lines = if (firstBreak != null) {
                            val dur = (firstBreak.endMinutes - firstBreak.startMinutes).coerceAtLeast(1)
                            val next = classesOnly.firstOrNull { it.startMinutes >= firstBreak.endMinutes }
                            buildList {
                                add("${firstBreak.subjectName} ($dur min) • Ends at ${TimeFormatUtils.formatMinutes12h(firstBreak.endMinutes)}")
                                if (next != null) {
                                    add("Next: ${next.subjectName} • Room: ${next.displayRoom}")
                                } else {
                                    add("Relax and recharge!")
                                }
                            }
                        } else {
                            listOf("Your class break has started. Relax and recharge! Add a break slot to customize its time.")
                        },
                        footer = "View Day  •  Dismiss"
                    )
                }

                // Simulated Android notification card (matches real system hierarchy)
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f),
                    border = BorderStroke(1.dp, accent.copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(24.dp)
                                    .clip(RoundedCornerShape(7.dp))
                                    .background(accent),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(badgeIcon, null, tint = Color.White, modifier = Modifier.size(14.dp))
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "SmartClass",
                                style = MaterialTheme.typography.labelMedium,
                                color = accent,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "  •  $subText",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        lines.forEach { line ->
                            Text(
                                text = line,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(modifier = Modifier.height(2.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = footer,
                                style = MaterialTheme.typography.labelMedium,
                                color = accent,
                                fontWeight = FontWeight.SemiBold
                            )
                            TextButton(
                                onClick = if (tab == 0) onSendMorningPreview else onSendTestAlert
                            ) {
                                Text("Send to Shade")
                            }
                        }
                    }
                }
            }
        }
    }
}

private data class PreviewSpec(
    val accent: Color,
    val icon: ImageVector,
    val title: String,
    val subText: String,
    val lines: List<String>,
    val footer: String
)

@Composable
private fun SettingsSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean = true,
    testTag: String? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(enabled = enabled) { onCheckedChange(!checked) }
            .padding(horizontal = 4.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (enabled) 1f else 0.48f)
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = if (enabled) 1f else 0.48f)
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = enabled,
            modifier = if (testTag != null) Modifier.testTag(testTag) else Modifier
        )
    }
}

@Composable
private fun SystemStatusRow(
    ok: Boolean,
    label: String,
    detail: String,
    actionLabel: String,
    onAction: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = if (ok) Icons.Rounded.CheckCircle else if (label.contains("Battery")) Icons.Rounded.BatteryAlert else Icons.Rounded.Warning,
            contentDescription = null,
            tint = if (ok) SuccessGreen else MaterialTheme.colorScheme.tertiary,
            modifier = Modifier.size(20.dp)
        )
        Spacer(modifier = Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.titleSmall)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (!ok) {
            OutlinedButton(
                onClick = onAction,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text(actionLabel, style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}
