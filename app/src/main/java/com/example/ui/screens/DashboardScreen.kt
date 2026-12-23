package com.example.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarToday
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BeachAccess
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.UserPreferences
import com.example.data.model.DayOfWeekType
import com.example.data.model.PeriodEntity
import com.example.data.model.TimeFormatUtils
import com.example.notification.NotificationSystemStatus
import com.example.ui.components.EmptyScheduleCard
import com.example.ui.components.NotificationHealthBanner
import com.example.ui.components.PeriodLiveStatus
import com.example.ui.components.PeriodTimelineCard
import com.example.ui.components.SectionHeader
import com.example.ui.theme.IndigoDeep
import com.example.ui.theme.IndigoPrimary
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.TealSecondary
import java.util.Calendar

@Composable
fun DashboardScreen(
    preferences: UserPreferences,
    activeTimetableName: String?,
    allPeriods: List<PeriodEntity>,
    now: Calendar,
    holidayLabel: String?,
    isTodayPaused: Boolean = false,
    systemStatus: NotificationSystemStatus,
    scheduledAlarmCount: Int,
    onUploadClick: () -> Unit,
    onEditTimetable: () -> Unit,
    onRestoreToday: () -> Unit = {},
    onAddManualPeriod: (dayIso: Int) -> Unit,
    onOpenPeriodDetails: (periodId: Long) -> Unit,
    onOpenDailyView: (dayIso: Int) -> Unit,
    onOpenNotificationSettings: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onPermissionChanged: () -> Unit
) {
    val today = DayOfWeekType.today(now)
    val nowMin = TimeFormatUtils.currentMinutesOfDay(now)
    val nowSec = TimeFormatUtils.currentSecondsOfDay(now)

    val todayAll = remember(allPeriods, today) {
        allPeriods.filter { it.dayOfWeek == today.isoValue }.sortedBy { it.startMinutes }
    }
    val todayClasses = remember(todayAll) {
        todayAll.filter { it.periodType.isClassLike }
    }

    val ongoingPeriod = if (holidayLabel == null) {
        todayClasses.firstOrNull { nowMin in it.startMinutes until it.endMinutes }
    } else null

    val nextPeriod = if (holidayLabel == null) {
        todayClasses.firstOrNull { it.startMinutes > nowMin }
    } else null

    val completedCount = if (holidayLabel != null) 0 else todayClasses.count { nowMin >= it.endMinutes }
    val remainingCount = if (holidayLabel != null) 0 else (todayClasses.size - completedCount).coerceAtLeast(0)

    val greeting = remember(preferences.studentName, now.get(Calendar.HOUR_OF_DAY)) {
        val hour = now.get(Calendar.HOUR_OF_DAY)
        val timeGreeting = when {
            hour < 12 -> "Good morning"
            hour < 17 -> "Good afternoon"
            else -> "Good evening"
        }
        if (preferences.studentName.isNotBlank()) "$timeGreeting, ${preferences.studentName}" else timeGreeting
    }

    val notifLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { onPermissionChanged() }

    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 720.dp),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Top Header
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "${today.displayName} • ${TimeFormatUtils.formatFriendlyDate(now)}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = greeting,
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onBackground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(
                        onClick = onOpenAppSettings,
                        modifier = Modifier.testTag("dashboard_settings_button")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Settings,
                            contentDescription = "Application settings",
                            tint = MaterialTheme.colorScheme.onBackground
                        )
                    }
                }
            }

            // Notification Health Banner
            item {
                val allGood = preferences.notificationsEnabled &&
                    systemStatus.postNotificationsGranted &&
                    systemStatus.exactAlarmsAllowed
                when {
                    !systemStatus.postNotificationsGranted -> {
                        NotificationHealthBanner(
                            isHealthy = false,
                            title = "Notifications are blocked",
                            subtitle = "Allow notifications so class alerts can ring on time.",
                            actionLabel = "Allow",
                            onActionClick = {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                    notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                } else {
                                    onOpenNotificationSettings()
                                }
                            }
                        )
                    }
                    !preferences.notificationsEnabled -> {
                        NotificationHealthBanner(
                            isHealthy = false,
                            title = "Reminders paused",
                            subtitle = "Turn notifications back on to resume daily alerts.",
                            actionLabel = "Enable",
                            onActionClick = onOpenNotificationSettings
                        )
                    }
                    !systemStatus.exactAlarmsAllowed -> {
                        NotificationHealthBanner(
                            isHealthy = false,
                            title = "Approximate alarm mode",
                            subtitle = "Enable Exact Alarms for minute-accurate period alerts.",
                            actionLabel = "Fix",
                            onActionClick = onOpenNotificationSettings
                        )
                    }
                    isTodayPaused -> {
                        NotificationHealthBanner(
                            isHealthy = false,
                            title = "${today.displayName} is temporarily paused",
                            subtitle = "Reminders are off for today until you restore them.",
                            actionLabel = "Restore",
                            onActionClick = onRestoreToday
                        )
                    }
                    else -> {
                        NotificationHealthBanner(
                            isHealthy = true,
                            title = if (scheduledAlarmCount > 0) "$scheduledAlarmCount reminders active" else "Reminders ready",
                            subtitle = if (preferences.morningSummaryEnabled) {
                                "Morning summary at ${TimeFormatUtils.formatMinutes12h(preferences.morningHour * 60 + preferences.morningMinute)}"
                            } else {
                                "Period notifications armed in background"
                            },
                            actionLabel = "Manage",
                            onActionClick = onOpenNotificationSettings
                        )
                    }
                }
            }

            // Hero Current / Next Period Card
            item {
                HeroStatusCard(
                    holidayLabel = holidayLabel,
                    hasAnyTimetable = allPeriods.isNotEmpty(),
                    ongoingPeriod = ongoingPeriod,
                    nextPeriod = nextPeriod,
                    nowSec = nowSec,
                    todayClassCount = todayClasses.size,
                    onUploadClick = onUploadClick,
                    onPeriodClick = onOpenPeriodDetails
                )
            }

            // Quick Stats Row
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    DashboardStatTile(
                        label = "Total",
                        value = todayClasses.size.toString(),
                        icon = Icons.Outlined.CalendarToday,
                        accent = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.weight(1f)
                    )
                    DashboardStatTile(
                        label = "Done",
                        value = completedCount.toString(),
                        icon = Icons.Rounded.CheckCircle,
                        accent = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.weight(1f)
                    )
                    DashboardStatTile(
                        label = "Remaining",
                        value = remainingCount.toString(),
                        icon = Icons.Rounded.Schedule,
                        accent = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // Active Permanent Timetable Header + Edit Timetable button
            if (activeTimetableName != null || allPeriods.isNotEmpty()) {
                item {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = activeTimetableName ?: "Saved Timetable",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "Auto-daily schedule active • Saved offline",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.secondary
                                )
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.primaryContainer,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable(onClick = onEditTimetable)
                                    .testTag("dashboard_edit_timetable_btn")
                            ) {
                                Text(
                                    text = "Edit Timetable",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                                )
                            }
                        }
                    }
                }
            }

            // Today's Schedule Header
            item {
                SectionHeader(
                    title = "Today's Schedule",
                    actionLabel = if (todayAll.isNotEmpty()) "Full View" else null,
                    onActionClick = { onOpenDailyView(today.isoValue) }
                )
            }

            if (allPeriods.isEmpty()) {
                item {
                    EmptyScheduleCard(
                        icon = Icons.Rounded.AutoAwesome,
                        title = "No timetable uploaded yet",
                        subtitle = "Upload a photo, screenshot, PDF, Excel sheet, or paste text — Gemini AI extracts your weekly schedule in seconds.",
                        primaryButtonLabel = "Upload Timetable with AI",
                        onPrimaryClick = onUploadClick,
                        secondaryButtonLabel = "Add First Period Manually",
                        onSecondaryClick = { onAddManualPeriod(today.isoValue) }
                    )
                }
            } else if (holidayLabel != null) {
                item {
                    EmptyScheduleCard(
                        icon = Icons.Rounded.BeachAccess,
                        title = "Holiday: $holidayLabel",
                        subtitle = "Enjoy your day! Period notifications are automatically paused for today."
                    )
                }
            } else if (todayAll.isEmpty()) {
                item {
                    EmptyScheduleCard(
                        icon = Icons.Rounded.NotificationsActive,
                        title = "No classes today",
                        subtitle = "Enjoy your day off! You can still add extra classes or review other days from the Weekly tab.",
                        primaryButtonLabel = "Add a Period for ${today.shortName}",
                        onPrimaryClick = { onAddManualPeriod(today.isoValue) }
                    )
                }
            } else {
                items(todayAll, key = { it.id }) { period ->
                    val status = when {
                        nowMin >= period.endMinutes -> PeriodLiveStatus.COMPLETED
                        nowMin in period.startMinutes until period.endMinutes -> PeriodLiveStatus.ONGOING
                        nextPeriod?.id == period.id -> PeriodLiveStatus.NEXT
                        else -> PeriodLiveStatus.UPCOMING
                    }
                    PeriodTimelineCard(
                        period = period,
                        status = status,
                        onClick = { onOpenPeriodDetails(period.id) }
                    )
                }
            }
        }
    }
}

@Composable
private fun HeroStatusCard(
    holidayLabel: String?,
    hasAnyTimetable: Boolean,
    ongoingPeriod: PeriodEntity?,
    nextPeriod: PeriodEntity?,
    nowSec: Int,
    todayClassCount: Int,
    onUploadClick: () -> Unit,
    onPeriodClick: (Long) -> Unit
) {
    val gradient = Brush.linearGradient(
        colors = listOf(IndigoDeep, IndigoPrimary, TealSecondary)
    )

    Surface(
        shape = RoundedCornerShape(26.dp),
        color = Color.Transparent,
        shadowElevation = 6.dp,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("dashboard_hero_card")
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(gradient)
                .padding(20.dp)
        ) {
            when {
                !hasAnyTimetable -> {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = "WELCOME TO SMARTCLASS",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.8f)
                        )
                        Text(
                            text = "Scan your timetable once to automate every morning",
                            style = MaterialTheme.typography.headlineSmall,
                            color = Color.White
                        )
                        Text(
                            text = "Works offline with Room Database & AlarmManager after saving.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White.copy(alpha = 0.82f)
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Button(
                            onClick = onUploadClick,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color.White,
                                contentColor = IndigoDeep
                            ),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.testTag("hero_upload_button")
                        ) {
                            Icon(Icons.Rounded.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Upload Timetable", fontWeight = FontWeight.Bold)
                        }
                    }
                }
                holidayLabel != null -> {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "TODAY IS A HOLIDAY",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.8f)
                        )
                        Text(
                            text = holidayLabel,
                            style = MaterialTheme.typography.headlineMedium,
                            color = Color.White
                        )
                        Text(
                            text = "Enjoy your day! No classes scheduled today.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White.copy(alpha = 0.85f)
                        )
                    }
                }
                ongoingPeriod != null -> {
                    val totalSec = ((ongoingPeriod.endMinutes - ongoingPeriod.startMinutes) * 60).coerceAtLeast(1)
                    val elapsedSec = (nowSec - ongoingPeriod.startMinutes * 60).coerceIn(0, totalSec)
                    val remainingSec = (totalSec - elapsedSec).coerceAtLeast(0)
                    val progress = elapsedSec.toFloat() / totalSec.toFloat()

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onPeriodClick(ongoingPeriod.id) },
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Color.White.copy(alpha = 0.18f))
                                    .padding(horizontal = 10.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(7.dp)
                                        .clip(CircleShape)
                                        .background(Color(0xFF4ADE80))
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "IN PROGRESS",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White
                                )
                            }
                            Text(
                                text = "${TimeFormatUtils.formatCountdown(remainingSec)} left",
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontFamily = MonoFontFamily,
                                    fontWeight = FontWeight.Bold
                                ),
                                color = Color(0xFFFDE68A)
                            )
                        }

                        Text(
                            text = ongoingPeriod.subjectName,
                            style = MaterialTheme.typography.headlineMedium,
                            color = Color.White,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )

                        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            if (ongoingPeriod.roomNumber.isNotBlank()) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Outlined.LocationOn, null, tint = Color.White.copy(0.85f), modifier = Modifier.size(15.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Room ${ongoingPeriod.roomNumber}", style = MaterialTheme.typography.bodySmall, color = Color.White.copy(0.9f))
                                }
                            }
                            if (ongoingPeriod.facultyName.isNotBlank()) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Outlined.Person, null, tint = Color.White.copy(0.85f), modifier = Modifier.size(15.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(ongoingPeriod.facultyName, style = MaterialTheme.typography.bodySmall, color = Color.White.copy(0.9f))
                                }
                            }
                        }

                        LinearProgressIndicator(
                            progress = { progress },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(3.dp)),
                            color = Color.White,
                            trackColor = Color.White.copy(alpha = 0.25f)
                        )

                        if (nextPeriod != null) {
                            Text(
                                text = "Up next: ${nextPeriod.subjectName} at ${TimeFormatUtils.formatMinutes12h(nextPeriod.startMinutes)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White.copy(alpha = 0.85f)
                            )
                        }
                    }
                }
                nextPeriod != null -> {
                    val secsUntil = (nextPeriod.startMinutes * 60 - nowSec).coerceAtLeast(0)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onPeriodClick(nextPeriod.id) },
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Color.White.copy(alpha = 0.18f))
                                    .padding(horizontal = 10.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Rounded.Timer, null, tint = Color.White, modifier = Modifier.size(14.dp))
                                Spacer(modifier = Modifier.width(5.dp))
                                Text(
                                    text = "NEXT CLASS",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White
                                )
                            }
                            Text(
                                text = TimeFormatUtils.formatMinutes12h(nextPeriod.startMinutes),
                                style = MaterialTheme.typography.labelMedium.copy(fontFamily = MonoFontFamily),
                                color = Color.White.copy(alpha = 0.9f)
                            )
                        }

                        Text(
                            text = nextPeriod.subjectName,
                            style = MaterialTheme.typography.headlineMedium,
                            color = Color.White,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(
                                    text = "Starts in",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White.copy(alpha = 0.78f)
                                )
                                Text(
                                    text = TimeFormatUtils.formatCountdown(secsUntil),
                                    style = MaterialTheme.typography.headlineSmall.copy(
                                        fontFamily = MonoFontFamily,
                                        fontWeight = FontWeight.Bold
                                    ),
                                    color = Color(0xFFFDE68A)
                                )
                            }
                            if (nextPeriod.roomNumber.isNotBlank() || nextPeriod.facultyName.isNotBlank()) {
                                Column(horizontalAlignment = Alignment.End) {
                                    if (nextPeriod.roomNumber.isNotBlank()) {
                                        Text(
                                            text = "Room ${nextPeriod.roomNumber}",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = Color.White
                                        )
                                    }
                                    if (nextPeriod.facultyName.isNotBlank()) {
                                        Text(
                                            text = nextPeriod.facultyName,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = Color.White.copy(alpha = 0.85f)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                else -> {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = if (todayClassCount == 0) "FREE DAY" else "ALL DONE FOR TODAY",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.8f)
                        )
                        Text(
                            text = if (todayClassCount == 0) "Enjoy your day!" else "Great work today!",
                            style = MaterialTheme.typography.headlineMedium,
                            color = Color.White
                        )
                        Text(
                            text = if (todayClassCount == 0) {
                                "No classes are scheduled today. Tomorrow's morning reminder is ready."
                            } else {
                                "All $todayClassCount classes for today are complete."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White.copy(alpha = 0.86f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DashboardStatTile(
    label: String,
    value: String,
    icon: ImageVector,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier.padding(vertical = 14.dp, horizontal = 12.dp),
            horizontalAlignment = Alignment.Start
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.headlineMedium.copy(fontFamily = MonoFontFamily),
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
