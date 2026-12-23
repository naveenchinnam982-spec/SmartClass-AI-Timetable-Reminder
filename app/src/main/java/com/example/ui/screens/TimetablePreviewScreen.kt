package com.example.ui.screens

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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.model.DayOfWeekType
import com.example.data.model.DraftPeriod
import com.example.data.model.PeriodType
import com.example.data.model.PeriodValidationIssue
import com.example.data.model.TimeFormatUtils
import com.example.ui.components.DraftPeriodEditorDialog
import com.example.ui.theme.MonoFontFamily
import com.example.ui.viewmodel.DraftPreviewState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimetablePreviewScreen(
    state: DraftPreviewState,
    hasExistingTimetable: Boolean,
    onTitleChanged: (String) -> Unit,
    onReplaceActiveChanged: (Boolean) -> Unit,
    onToggleSelected: (String) -> Unit,
    onUpsertDraft: (DraftPeriod) -> Unit,
    onDeleteDraft: (String) -> Unit,
    onSaveApproved: () -> Unit,
    onBack: () -> Unit
) {
    var editingDraft by remember { mutableStateOf<DraftPeriod?>(null) }
    var isNewDraft by remember { mutableStateOf(false) }

    val grouped = remember(state.periods) {
        state.periods.groupBy { it.dayOfWeek }.toSortedMap()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Review & Correct") },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("preview_back_btn")) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(
                        onClick = {
                            isNewDraft = true
                            editingDraft = DraftPeriod(
                                dayOfWeek = DayOfWeekType.MONDAY.isoValue,
                                periodNumber = 1,
                                subjectName = "",
                                startMinutes = 8 * 60 + 30,
                                endMinutes = 9 * 60 + 20,
                                periodType = PeriodType.CLASS
                            )
                        },
                        modifier = Modifier.testTag("preview_add_period_btn")
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = "Add missing period")
                    }
                }
            )
        },
        bottomBar = {
            Surface(
                tonalElevation = 4.dp,
                shadowElevation = 8.dp,
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (state.blockingCount > 0) {
                        Text(
                            text = "Fix ${state.blockingCount} period(s) with missing subject or timing to save.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    } else if (state.saveError != null) {
                        Text(
                            text = state.saveError,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                    Button(
                        onClick = onSaveApproved,
                        enabled = state.canSave,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .testTag("approve_save_timetable_btn")
                    ) {
                        if (state.isSaving) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                        } else {
                            Icon(Icons.Rounded.CheckCircle, contentDescription = null, modifier = Modifier.size(20.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Approve & Save (${state.selectedCount} periods)",
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 720.dp),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    OutlinedTextField(
                        value = state.title,
                        onValueChange = onTitleChanged,
                        label = { Text("Timetable name") },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth().testTag("preview_title_input")
                    )
                }

                if (hasExistingTimetable) {
                    item {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = state.replaceActive,
                                onClick = { onReplaceActiveChanged(true) },
                                label = { Text("Replace current") }
                            )
                            FilterChip(
                                selected = !state.replaceActive,
                                onClick = { onReplaceActiveChanged(false) },
                                label = { Text("Save as new version") }
                            )
                        }
                    }
                }

                if (state.extractionNotes.isNotBlank()) {
                    item {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "AI Note: ${state.extractionNotes}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                    }
                }

                if (state.blockingCount > 0 || state.warningCount > 0) {
                    item {
                        val isError = state.blockingCount > 0
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = if (isError) {
                                MaterialTheme.colorScheme.error.copy(alpha = 0.12f)
                            } else {
                                MaterialTheme.colorScheme.tertiaryContainer
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = if (isError) Icons.Rounded.ErrorOutline else Icons.Rounded.Warning,
                                    contentDescription = null,
                                    tint = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.tertiary
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(
                                    text = buildString {
                                        if (state.blockingCount > 0) append("${state.blockingCount} missing detail(s) need correction. ")
                                        if (state.warningCount > 0) append("${state.warningCount} warning(s) to double-check.")
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onTertiaryContainer
                                )
                            }
                        }
                    }
                }

                if (state.periods.isEmpty()) {
                    item {
                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text("No periods detected", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    "You can add periods manually here or go back and upload a clearer image.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                OutlinedButton(onClick = {
                                    isNewDraft = true
                                    editingDraft = DraftPeriod(
                                        dayOfWeek = DayOfWeekType.MONDAY.isoValue,
                                        periodNumber = 1,
                                        subjectName = "",
                                        startMinutes = 8 * 60 + 30,
                                        endMinutes = 9 * 60 + 20
                                    )
                                }) {
                                    Icon(Icons.Rounded.Add, contentDescription = null)
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Add Period")
                                }
                            }
                        }
                    }
                } else {
                    grouped.forEach { (dayIso, dayItems) ->
                        val day = DayOfWeekType.fromIso(dayIso)
                        item(key = "header_$dayIso") {
                            Text(
                                text = "${day.displayName} (${dayItems.size})",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(top = 6.dp)
                            )
                        }
                        items(dayItems, key = { it.localId }) { draft ->
                            val issues = state.validationIssues[draft.localId].orEmpty()
                            DraftPeriodCard(
                                draft = draft,
                                issues = issues,
                                onToggle = { onToggleSelected(draft.localId) },
                                onEdit = {
                                    isNewDraft = false
                                    editingDraft = draft
                                },
                                onDelete = { onDeleteDraft(draft.localId) }
                            )
                        }
                    }
                }

                item { Spacer(modifier = Modifier.height(16.dp)) }
            }
        }
    }

    editingDraft?.let { current ->
        DraftPeriodEditorDialog(
            initial = current,
            onDismiss = { editingDraft = null },
            onSave = { updated ->
                onUpsertDraft(updated)
                editingDraft = null
            },
            onDelete = if (isNewDraft) null else {
                {
                    onDeleteDraft(current.localId)
                    editingDraft = null
                }
            }
        )
    }
}

@Composable
private fun DraftPeriodCard(
    draft: DraftPeriod,
    issues: List<PeriodValidationIssue>,
    onToggle: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val hasBlocking = issues.any { it.isBlocking }
    val hasWarning = issues.any { !it.isBlocking }
    val borderColor = when {
        hasBlocking -> MaterialTheme.colorScheme.error
        hasWarning -> MaterialTheme.colorScheme.tertiary
        else -> MaterialTheme.colorScheme.outlineVariant
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(if (hasBlocking || hasWarning) 1.5.dp else 1.dp, borderColor),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onEdit)
            .testTag("draft_card_${draft.localId}")
    ) {
        Column(modifier = Modifier.padding(vertical = 8.dp, horizontal = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(
                    checked = draft.isSelected,
                    onCheckedChange = { onToggle() }
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = draft.subjectName.ifBlank { "(Missing subject name)" },
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = if (draft.subjectName.isBlank()) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
                    )
                    val timeText = if (draft.startMinutes != null && draft.endMinutes != null) {
                        "${TimeFormatUtils.formatMinutes12h(draft.startMinutes)} – ${TimeFormatUtils.formatMinutes12h(draft.endMinutes)}"
                    } else {
                        "Timing missing — tap to set"
                    }
                    Text(
                        text = timeText,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                        color = if (draft.startMinutes == null || draft.endMinutes == null) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                    val extras = buildList {
                        add(draft.periodType.label)
                        if (draft.periodType.isClassLike) {
                            add("Room: ${draft.displayRoom}")
                        } else if (draft.roomNumber.isNotBlank()) {
                            add("Room: ${draft.roomNumber}")
                        }
                        if (draft.facultyName.isNotBlank()) add(draft.facultyName)
                    }.joinToString(" • ")
                    Text(
                        text = extras,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = onEdit) {
                    Icon(Icons.Rounded.Edit, contentDescription = "Edit period", modifier = Modifier.size(18.dp))
                }
                IconButton(onClick = onDelete) {
                    Icon(
                        Icons.Rounded.DeleteOutline,
                        contentDescription = "Delete period",
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            if (issues.isNotEmpty()) {
                Column(
                    modifier = Modifier
                        .padding(start = 48.dp, end = 10.dp, bottom = 6.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(
                            if (hasBlocking) MaterialTheme.colorScheme.error.copy(alpha = 0.1f)
                            else MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.7f)
                        )
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    issues.forEach { issue ->
                        Text(
                            text = "• ${issue.message}",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (issue.isBlocking) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onTertiaryContainer
                        )
                    }
                }
            }
        }
    }
}
