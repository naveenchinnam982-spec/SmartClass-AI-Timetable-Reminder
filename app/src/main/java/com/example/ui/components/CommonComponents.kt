package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.rounded.FreeBreakfast
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.model.DayOfWeekType
import com.example.data.model.DraftPeriod
import com.example.data.model.PeriodEntity
import com.example.data.model.PeriodType
import com.example.data.model.TimeFormatUtils
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.SubjectPalette
import com.example.ui.theme.SuccessGreen

enum class PeriodLiveStatus(val label: String) {
    COMPLETED("Done"),
    ONGOING("Live Now"),
    NEXT("Up Next"),
    UPCOMING("Later")
}

@Composable
fun PeriodTimelineCard(
    period: PeriodEntity,
    status: PeriodLiveStatus? = null,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    darkTheme: Boolean = isSystemInDarkTheme()
) {
    val colorToken = SubjectPalette.forIndex(period.colorIndex)
    val bgTint = if (darkTheme) colorToken.darkBg else colorToken.lightBg
    val isOngoing = status == PeriodLiveStatus.ONGOING
    val isDone = status == PeriodLiveStatus.COMPLETED

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .testTag("period_card_${period.id}"),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = if (isOngoing) 3.dp else 0.dp,
        border = BorderStroke(
            width = if (isOngoing) 1.5.dp else 1.dp,
            color = if (isOngoing) colorToken.accent else MaterialTheme.colorScheme.outlineVariant
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Time column
            Column(
                modifier = Modifier.width(72.dp),
                horizontalAlignment = Alignment.Start
            ) {
                Text(
                    text = TimeFormatUtils.formatMinutes12h(period.startMinutes),
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontFamily = MonoFontFamily,
                        fontWeight = FontWeight.SemiBold
                    ),
                    color = if (isDone) MaterialTheme.colorScheme.onSurfaceVariant else colorToken.accent
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = TimeFormatUtils.formatMinutes12h(period.endMinutes),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // Accent vertical bar
            Box(
                modifier = Modifier
                    .width(4.dp)
                    .height(48.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(if (isDone) colorToken.accent.copy(alpha = 0.35f) else colorToken.accent)
            )

            Spacer(modifier = Modifier.width(12.dp))

            // Details column
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (period.periodNumber > 0 && period.periodType.isClassLike) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(bgTint)
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = "P${period.periodNumber}",
                                style = MaterialTheme.typography.labelSmall,
                                color = colorToken.accent
                            )
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                    } else if (period.periodType != PeriodType.CLASS) {
                        val icon = when (period.periodType) {
                            PeriodType.LUNCH_BREAK -> Icons.Rounded.Restaurant
                            PeriodType.SHORT_BREAK -> Icons.Rounded.FreeBreakfast
                            PeriodType.LAB -> Icons.Rounded.Science
                            else -> Icons.Outlined.Schedule
                        }
                        Icon(
                            imageVector = icon,
                            contentDescription = period.periodType.label,
                            tint = colorToken.accent,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                    }

                    Text(
                        text = period.subjectName,
                        style = MaterialTheme.typography.titleMedium,
                        color = if (isDone) {
                            MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                val metaParts = buildList {
                    if (period.facultyName.isNotBlank()) add(period.facultyName)
                    if (period.roomNumber.isNotBlank()) add("Room ${period.roomNumber}")
                    if (isEmpty() && period.periodType.isBreak) {
                        val dur = (period.endMinutes - period.startMinutes).coerceAtLeast(1)
                        add("$dur min break")
                    }
                }
                if (metaParts.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (period.facultyName.isNotBlank()) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Outlined.Person,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(13.dp)
                                )
                                Spacer(modifier = Modifier.width(3.dp))
                                Text(
                                    text = period.facultyName,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        if (period.roomNumber.isNotBlank()) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Outlined.LocationOn,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(13.dp)
                                )
                                Spacer(modifier = Modifier.width(2.dp))
                                Text(
                                    text = period.roomNumber,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.width(8.dp))

            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (status != null) {
                    val pillBg = when (status) {
                        PeriodLiveStatus.ONGOING -> colorToken.accent
                        PeriodLiveStatus.NEXT -> MaterialTheme.colorScheme.tertiaryContainer
                        PeriodLiveStatus.COMPLETED -> MaterialTheme.colorScheme.surfaceVariant
                        PeriodLiveStatus.UPCOMING -> Color.Transparent
                    }
                    val pillFg = when (status) {
                        PeriodLiveStatus.ONGOING -> Color.White
                        PeriodLiveStatus.NEXT -> MaterialTheme.colorScheme.onTertiaryContainer
                        PeriodLiveStatus.COMPLETED -> MaterialTheme.colorScheme.onSurfaceVariant
                        PeriodLiveStatus.UPCOMING -> MaterialTheme.colorScheme.onSurfaceVariant
                    }
                    if (status != PeriodLiveStatus.UPCOMING) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(pillBg)
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                        ) {
                            Text(
                                text = status.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = pillFg
                            )
                        }
                    }
                }

                Icon(
                    imageVector = if (period.isReminderEnabled) {
                        Icons.Outlined.NotificationsActive
                    } else {
                        Icons.Outlined.NotificationsOff
                    },
                    contentDescription = if (period.isReminderEnabled) "Reminder active" else "Reminder muted",
                    tint = if (period.isReminderEnabled) colorToken.accent.copy(alpha = 0.8f) else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

@Composable
fun SectionHeader(
    title: String,
    actionLabel: String? = null,
    onActionClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onBackground
        )
        if (actionLabel != null && onActionClick != null) {
            TextButton(onClick = onActionClick) {
                Text(text = actionLabel, style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

@Composable
fun EmptyScheduleCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    primaryButtonLabel: String? = null,
    onPrimaryClick: (() -> Unit)? = null,
    secondaryButtonLabel: String? = null,
    onSecondaryClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(28.dp)
                )
            }
            Spacer(modifier = Modifier.height(14.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (primaryButtonLabel != null && onPrimaryClick != null) {
                Spacer(modifier = Modifier.height(16.dp))
                Button(
                    onClick = onPrimaryClick,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("empty_primary_button")
                ) {
                    Text(primaryButtonLabel)
                }
            }
            if (secondaryButtonLabel != null && onSecondaryClick != null) {
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedButton(
                    onClick = onSecondaryClick,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("empty_secondary_button")
                ) {
                    Text(secondaryButtonLabel)
                }
            }
        }
    }
}

@Composable
fun NotificationHealthBanner(
    isHealthy: Boolean,
    title: String,
    subtitle: String,
    actionLabel: String,
    onActionClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val bg = if (isHealthy) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.tertiaryContainer
    val fg = if (isHealthy) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onTertiaryContainer
    val iconColor = if (isHealthy) SuccessGreen else MaterialTheme.colorScheme.tertiary

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onActionClick)
            .testTag("notification_health_banner"),
        shape = RoundedCornerShape(16.dp),
        color = bg
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = if (isHealthy) Icons.Rounded.NotificationsActive else Icons.Rounded.Warning,
                contentDescription = null,
                tint = iconColor,
                modifier = Modifier.size(22.dp)
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(text = title, style = MaterialTheme.typography.titleSmall, color = fg)
                Text(text = subtitle, style = MaterialTheme.typography.bodySmall, color = fg.copy(alpha = 0.85f))
            }
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = actionLabel,
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                color = iconColor
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SmartClassTimePickerDialog(
    title: String,
    initialHour: Int,
    initialMinute: Int,
    onDismiss: () -> Unit,
    onConfirm: (hour: Int, minute: Int) -> Unit
) {
    val state = rememberTimePickerState(
        initialHour = initialHour.coerceIn(0, 23),
        initialMinute = initialMinute.coerceIn(0, 59),
        is24Hour = false
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, style = MaterialTheme.typography.titleLarge) },
        text = {
            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                TimePicker(state = state)
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(state.hour, state.minute) },
                modifier = Modifier.testTag("time_picker_confirm")
            ) {
                Text("Set Time")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DraftPeriodEditorDialog(
    initial: DraftPeriod,
    onDismiss: () -> Unit,
    onSave: (DraftPeriod) -> Unit,
    onDelete: (() -> Unit)? = null
) {
    var subject by remember { mutableStateOf(initial.subjectName) }
    var faculty by remember { mutableStateOf(initial.facultyName) }
    var room by remember { mutableStateOf(initial.roomNumber) }
    var periodNo by remember { mutableStateOf(if (initial.periodNumber > 0) initial.periodNumber.toString() else "") }
    var selectedDay by remember { mutableStateOf(DayOfWeekType.fromIso(initial.dayOfWeek)) }
    var selectedType by remember { mutableStateOf(initial.periodType) }
    var startMin by remember { mutableStateOf(initial.startMinutes) }
    var endMin by remember { mutableStateOf(initial.endMinutes) }
    var dayExpanded by remember { mutableStateOf(false) }
    var typeExpanded by remember { mutableStateOf(false) }
    var showStartPicker by remember { mutableStateOf(false) }
    var showEndPicker by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = if (onDelete == null) "Add Period" else "Edit Period",
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = subject,
                    onValueChange = { subject = it; errorMsg = null },
                    label = { Text("Subject / Label *") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("draft_subject_input")
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ExposedDropdownMenuBox(
                        expanded = dayExpanded,
                        onExpandedChange = { dayExpanded = it },
                        modifier = Modifier.weight(1f)
                    ) {
                        OutlinedTextField(
                            value = selectedDay.shortName,
                            onValueChange = {},
                            readOnly = true,
                            label = { Text("Day") },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = dayExpanded) },
                            modifier = Modifier.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                        )
                        ExposedDropdownMenu(expanded = dayExpanded, onDismissRequest = { dayExpanded = false }) {
                            DayOfWeekType.entries.forEach { d ->
                                DropdownMenuItem(
                                    text = { Text(d.displayName) },
                                    onClick = { selectedDay = d; dayExpanded = false }
                                )
                            }
                        }
                    }

                    OutlinedTextField(
                        value = periodNo,
                        onValueChange = { periodNo = it.filter { ch -> ch.isDigit() }.take(2) },
                        label = { Text("Period #") },
                        singleLine = true,
                        modifier = Modifier.width(88.dp)
                    )
                }

                ExposedDropdownMenuBox(
                    expanded = typeExpanded,
                    onExpandedChange = { typeExpanded = it },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    OutlinedTextField(
                        value = selectedType.label,
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("Type") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = typeExpanded) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                    )
                    ExposedDropdownMenu(expanded = typeExpanded, onDismissRequest = { typeExpanded = false }) {
                        PeriodType.entries.forEach { t ->
                            DropdownMenuItem(
                                text = { Text(t.label) },
                                onClick = { selectedType = t; typeExpanded = false }
                            )
                        }
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { showStartPicker = true },
                        modifier = Modifier.weight(1f).testTag("draft_start_time_btn")
                    ) {
                        Text(startMin?.let { TimeFormatUtils.formatMinutes12h(it) } ?: "Start *")
                    }
                    OutlinedButton(
                        onClick = { showEndPicker = true },
                        modifier = Modifier.weight(1f).testTag("draft_end_time_btn")
                    ) {
                        Text(endMin?.let { TimeFormatUtils.formatMinutes12h(it) } ?: "End *")
                    }
                }

                OutlinedTextField(
                    value = faculty,
                    onValueChange = { faculty = it },
                    label = { Text("Faculty (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = room,
                    onValueChange = { room = it },
                    label = { Text("Classroom / Room number") },
                    placeholder = { Text("e.g., H202, H204, LAB-01, C301") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("draft_room_input")
                )

                if (errorMsg != null) {
                    Text(
                        text = errorMsg!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    when {
                        subject.isBlank() -> errorMsg = "Enter a subject or break name."
                        startMin == null || endMin == null -> errorMsg = "Choose both start and end times."
                        endMin!! <= startMin!! -> errorMsg = "End time must be after start time."
                        else -> onSave(
                            initial.copy(
                                dayOfWeek = selectedDay.isoValue,
                                periodNumber = periodNo.toIntOrNull() ?: 0,
                                subjectName = subject.trim(),
                                facultyName = faculty.trim(),
                                roomNumber = room.trim(),
                                startMinutes = startMin,
                                endMinutes = endMin,
                                periodType = selectedType,
                                aiWarning = null,
                                isSelected = true
                            )
                        )
                    }
                },
                modifier = Modifier.testTag("draft_save_btn")
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            Row {
                if (onDelete != null) {
                    TextButton(onClick = onDelete) {
                        Text("Delete", color = MaterialTheme.colorScheme.error)
                    }
                }
                TextButton(onClick = onDismiss) {
                    Text("Cancel")
                }
            }
        }
    )

    if (showStartPicker) {
        val base = startMin ?: (8 * 60 + 30)
        SmartClassTimePickerDialog(
            title = "Start Time",
            initialHour = base / 60,
            initialMinute = base % 60,
            onDismiss = { showStartPicker = false },
            onConfirm = { h, m ->
                startMin = h * 60 + m
                if (endMin == null) endMin = (h * 60 + m + 50).coerceAtMost(1439)
                errorMsg = null
                showStartPicker = false
            }
        )
    }
    if (showEndPicker) {
        val base = endMin ?: ((startMin ?: 510) + 50).coerceAtMost(1439)
        SmartClassTimePickerDialog(
            title = "End Time",
            initialHour = base / 60,
            initialMinute = base % 60,
            onDismiss = { showEndPicker = false },
            onConfirm = { h, m ->
                endMin = h * 60 + m
                errorMsg = null
                showEndPicker = false
            }
        )
    }
}
