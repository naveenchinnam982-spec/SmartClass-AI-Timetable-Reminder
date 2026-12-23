package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.model.DayOfWeekType
import com.example.data.model.PeriodEntity
import com.example.data.model.PeriodType
import com.example.data.model.ScheduleValidator
import com.example.data.model.TimeFormatUtils
import com.example.ui.components.SmartClassTimePickerDialog

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PeriodDetailsScreen(
    periodId: Long,
    defaultDayIso: Int,
    allPeriods: List<PeriodEntity>,
    onLoadPeriod: suspend (Long) -> PeriodEntity?,
    onSave: (
        existingId: Long,
        dayOfWeek: Int,
        periodNumber: Int,
        subjectName: String,
        facultyName: String,
        roomNumber: String,
        startMinutes: Int,
        endMinutes: Int,
        periodType: PeriodType,
        notes: String,
        reminderEnabled: Boolean
    ) -> Unit,
    onDelete: (Long) -> Unit,
    onBack: () -> Unit
) {
    val isEditing = periodId > 0L

    var subject by remember { mutableStateOf("") }
    var faculty by remember { mutableStateOf("") }
    var room by remember { mutableStateOf("") }
    var notes by remember { mutableStateOf("") }
    var periodNo by remember(periodId, defaultDayIso) {
        val nextNum = if (isEditing) 1 else (allPeriods.filter { it.dayOfWeek == defaultDayIso && it.periodType.isClassLike }.maxOfOrNull { it.periodNumber } ?: 0) + 1
        mutableStateOf(nextNum.toString())
    }
    var selectedDay by remember { mutableStateOf(DayOfWeekType.fromIso(defaultDayIso)) }
    var selectedType by remember { mutableStateOf(PeriodType.CLASS) }
    var startMin by remember { mutableIntStateOf(8 * 60 + 30) }
    var endMin by remember { mutableIntStateOf(9 * 60 + 20) }
    var reminderEnabled by remember { mutableStateOf(true) }

    var dayMenuExpanded by remember { mutableStateOf(false) }
    var typeMenuExpanded by remember { mutableStateOf(false) }
    var showStartPicker by remember { mutableStateOf(false) }
    var showEndPicker by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var formError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(periodId) {
        if (isEditing) {
            onLoadPeriod(periodId)?.let { p ->
                subject = p.subjectName
                faculty = p.facultyName
                room = p.roomNumber
                notes = p.notes
                periodNo = if (p.periodNumber > 0) p.periodNumber.toString() else ""
                selectedDay = p.dayType
                selectedType = p.periodType
                startMin = p.startMinutes
                endMin = p.endMinutes
                reminderEnabled = p.isReminderEnabled
            }
        }
    }

    val conflictWarning = remember(allPeriods, periodId, selectedDay, startMin, endMin) {
        if (endMin > startMin) {
            ScheduleValidator.checkSinglePeriodConflict(allPeriods, periodId, selectedDay.isoValue, startMin, endMin)
        } else null
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (isEditing) "Edit Period" else "Add Period") },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("period_details_back")) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    if (isEditing) {
                        IconButton(
                            onClick = { showDeleteConfirm = true },
                            modifier = Modifier.testTag("period_delete_btn")
                        ) {
                            Icon(
                                Icons.Rounded.DeleteOutline,
                                contentDescription = "Delete period",
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 640.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                OutlinedTextField(
                    value = subject,
                    onValueChange = { subject = it; formError = null },
                    label = { Text("Subject / Label *") },
                    placeholder = { Text("e.g., Data Science or Lunch Break") },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth().testTag("period_subject_input")
                )

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ExposedDropdownMenuBox(
                        expanded = dayMenuExpanded,
                        onExpandedChange = { dayMenuExpanded = it },
                        modifier = Modifier.weight(1f)
                    ) {
                        OutlinedTextField(
                            value = selectedDay.displayName,
                            onValueChange = {},
                            readOnly = true,
                            label = { Text("Weekday") },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(dayMenuExpanded) },
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                        )
                        ExposedDropdownMenu(
                            expanded = dayMenuExpanded,
                            onDismissRequest = { dayMenuExpanded = false }
                        ) {
                            DayOfWeekType.entries.forEach { d ->
                                DropdownMenuItem(
                                    text = { Text(d.displayName) },
                                    onClick = { selectedDay = d; dayMenuExpanded = false }
                                )
                            }
                        }
                    }

                    OutlinedTextField(
                        value = periodNo,
                        onValueChange = { periodNo = it.filter { ch -> ch.isDigit() }.take(2) },
                        label = { Text("Period #") },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.width(104.dp)
                    )
                }

                ExposedDropdownMenuBox(
                    expanded = typeMenuExpanded,
                    onExpandedChange = { typeMenuExpanded = it },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    OutlinedTextField(
                        value = selectedType.label,
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("Period Type") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(typeMenuExpanded) },
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                    )
                    ExposedDropdownMenu(
                        expanded = typeMenuExpanded,
                        onDismissRequest = { typeMenuExpanded = false }
                    ) {
                        PeriodType.entries.forEach { t ->
                            DropdownMenuItem(
                                text = { Text(t.label) },
                                onClick = { selectedType = t; typeMenuExpanded = false }
                            )
                        }
                    }
                }

                // Start & End time buttons
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(
                        onClick = { showStartPicker = true },
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.weight(1f).height(52.dp).testTag("period_start_time_btn")
                    ) {
                        Icon(Icons.Rounded.Schedule, null, modifier = Modifier.padding(end = 6.dp))
                        Text("Start: ${TimeFormatUtils.formatMinutes12h(startMin)}")
                    }
                    OutlinedButton(
                        onClick = { showEndPicker = true },
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.weight(1f).height(52.dp).testTag("period_end_time_btn")
                    ) {
                        Icon(Icons.Rounded.Schedule, null, modifier = Modifier.padding(end = 6.dp))
                        Text("End: ${TimeFormatUtils.formatMinutes12h(endMin)}")
                    }
                }

                if (conflictWarning != null) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.tertiaryContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Rounded.Warning, null, tint = MaterialTheme.colorScheme.tertiary)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = conflictWarning,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onTertiaryContainer
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = faculty,
                    onValueChange = { faculty = it },
                    label = { Text("Faculty name (optional)") },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth().testTag("period_faculty_input")
                )

                OutlinedTextField(
                    value = room,
                    onValueChange = { room = it },
                    label = { Text("Classroom / Room number") },
                    placeholder = { Text("e.g., H202, H204, LAB-01, C301") },
                    supportingText = {
                        Text("Shown in every notification. Leave blank to display \"Room: Not assigned\".")
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth().testTag("period_room_input")
                )

                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text("Notes (optional)") },
                    minLines = 2,
                    maxLines = 4,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Enable Reminder", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "Send automatic notification for this period",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = reminderEnabled,
                            onCheckedChange = { reminderEnabled = it },
                            modifier = Modifier.testTag("period_reminder_switch")
                        )
                    }
                }

                if (formError != null) {
                    Text(
                        text = formError!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }

                Spacer(modifier = Modifier.height(4.dp))

                Button(
                    onClick = {
                        when {
                            subject.isBlank() -> formError = "Please enter a subject or break name."
                            endMin <= startMin -> formError = "End time must be after start time."
                            else -> onSave(
                                if (isEditing) periodId else 0L,
                                selectedDay.isoValue,
                                periodNo.toIntOrNull() ?: 0,
                                subject,
                                faculty,
                                room,
                                startMin,
                                endMin,
                                selectedType,
                                notes,
                                reminderEnabled
                            )
                        }
                    },
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                        .testTag("period_save_btn")
                ) {
                    Text(
                        text = if (isEditing) "Update Period & Reschedule" else "Save Period & Schedule",
                        fontWeight = FontWeight.SemiBold
                    )
                }

                Spacer(modifier = Modifier.height(20.dp))
            }
        }
    }

    if (showStartPicker) {
        SmartClassTimePickerDialog(
            title = "Start Time",
            initialHour = startMin / 60,
            initialMinute = startMin % 60,
            onDismiss = { showStartPicker = false },
            onConfirm = { h, m ->
                startMin = h * 60 + m
                if (endMin <= startMin) {
                    endMin = (startMin + 50).coerceAtMost(1439)
                }
                formError = null
                showStartPicker = false
            }
        )
    }

    if (showEndPicker) {
        SmartClassTimePickerDialog(
            title = "End Time",
            initialHour = endMin / 60,
            initialMinute = endMin % 60,
            onDismiss = { showEndPicker = false },
            onConfirm = { h, m ->
                endMin = h * 60 + m
                formError = null
                showEndPicker = false
            }
        )
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("Delete period?") },
            text = { Text("This removes $subject from ${selectedDay.displayName} and cancels its scheduled alarm.") },
            confirmButton = {
                Button(onClick = { showDeleteConfirm = false; onDelete(periodId) }) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text("Cancel") }
            }
        )
    }
}
