package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.ai.ExtractionErrorCategory
import com.example.ai.ExtractionStage
import com.example.ui.theme.IndigoPrimary
import com.example.ui.theme.TealSecondary
import com.example.ui.viewmodel.AiExtractionUiState
import kotlinx.coroutines.delay

@Composable
fun AiProcessingScreen(
    aiState: AiExtractionUiState,
    onExtractionSuccess: () -> Unit,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onAddManually: () -> Unit,
    onBack: () -> Unit
) {
    BackHandler {
        if (aiState is AiExtractionUiState.Processing) {
            onCancel()
        } else {
            onBack()
        }
    }

    LaunchedEffect(aiState) {
        if (aiState is AiExtractionUiState.Success) {
            delay(350L)
            onExtractionSuccess()
        }
    }

    var elapsedSeconds by remember(aiState is AiExtractionUiState.Processing) { mutableLongStateOf(0L) }
    LaunchedEffect(aiState) {
        if (aiState is AiExtractionUiState.Processing) {
            while (true) {
                elapsedSeconds = ((System.currentTimeMillis() - aiState.startedAtEpochMs) / 1000L).coerceAtLeast(0L)
                delay(1_000L)
            }
        }
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(
                modifier = Modifier
                    .widthIn(max = 500.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                when (aiState) {
                    is AiExtractionUiState.Error -> {
                        val icon = when (aiState.errorCategory) {
                            ExtractionErrorCategory.NO_INTERNET,
                            ExtractionErrorCategory.NETWORK_ERROR -> Icons.Rounded.CloudOff
                            ExtractionErrorCategory.AUTH_FAILED -> Icons.Rounded.Lock
                            ExtractionErrorCategory.TIMEOUT -> Icons.Rounded.Schedule
                            else -> Icons.Rounded.ErrorOutline
                        }
                        Box(
                            modifier = Modifier
                                .size(82.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.error.copy(alpha = 0.14f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = icon,
                                contentDescription = aiState.errorTitle,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(40.dp)
                            )
                        }
                        Spacer(modifier = Modifier.height(18.dp))
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = if (aiState.isRetryable) {
                                MaterialTheme.colorScheme.tertiaryContainer
                            } else {
                                MaterialTheme.colorScheme.errorContainer
                            }
                        ) {
                            Text(
                                text = if (aiState.isRetryable) "Temporary issue • Can retry" else "Action needed",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (aiState.isRetryable) {
                                    MaterialTheme.colorScheme.onTertiaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onErrorContainer
                                },
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                            )
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = aiState.errorTitle,
                            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                            textAlign = TextAlign.Center,
                            modifier = Modifier.testTag("ai_error_title")
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = aiState.message,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.testTag("ai_error_message")
                        )
                        if (aiState.fileName.isNotBlank()) {
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = "File: ${aiState.fileName}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                                textAlign = TextAlign.Center
                            )
                        }
                        Spacer(modifier = Modifier.height(26.dp))
                        if (aiState.isRetryable) {
                            Button(
                                onClick = onRetry,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 50.dp)
                                    .testTag("ai_retry_button")
                            ) {
                                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Retry Conversion")
                            }
                            Spacer(modifier = Modifier.height(10.dp))
                        }
                        OutlinedButton(
                            onClick = onBack,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("ai_choose_another_button")
                        ) {
                            Text("Choose Another File")
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        TextButton(
                            onClick = onAddManually,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("ai_manual_fallback_button")
                        ) {
                            Text("Enter Timetable Manually")
                        }
                    }

                    else -> {
                        val currentStage = when (aiState) {
                            is AiExtractionUiState.Processing -> aiState.currentStage
                            is AiExtractionUiState.Success -> ExtractionStage.COMPLETED
                            else -> ExtractionStage.READING_FILE
                        }
                        val statusText = when (aiState) {
                            is AiExtractionUiState.Processing -> aiState.statusMessage
                            is AiExtractionUiState.Success -> {
                                val secText = if (aiState.durationMs > 0L) {
                                    " in ${String.format(java.util.Locale.US, "%.1f", aiState.durationMs / 1000.0)}s"
                                } else ""
                                "Extracted ${aiState.periodCount} periods$secText! Opening preview..."
                            }
                            else -> "Preparing Gemini AI extraction..."
                        }

                        val pulse = rememberInfiniteTransition(label = "pulse")
                        val scale by pulse.animateFloat(
                            initialValue = 0.93f,
                            targetValue = 1.07f,
                            animationSpec = infiniteRepeatable(
                                animation = tween(900, easing = LinearEasing),
                                repeatMode = RepeatMode.Reverse
                            ),
                            label = "pulseScale"
                        )

                        Box(contentAlignment = Alignment.Center) {
                            Box(
                                modifier = Modifier
                                    .size(104.dp)
                                    .scale(if (currentStage == ExtractionStage.COMPLETED) 1f else scale)
                                    .clip(CircleShape)
                                    .background(
                                        Brush.radialGradient(
                                            listOf(
                                                if (currentStage == ExtractionStage.COMPLETED) {
                                                    TealSecondary.copy(alpha = 0.25f)
                                                } else {
                                                    IndigoPrimary.copy(alpha = 0.25f)
                                                },
                                                TealSecondary.copy(alpha = 0.05f)
                                            )
                                        )
                                    )
                            )
                            if (currentStage == ExtractionStage.COMPLETED) {
                                Icon(
                                    imageVector = Icons.Rounded.CheckCircle,
                                    contentDescription = "Conversion completed",
                                    tint = TealSecondary,
                                    modifier = Modifier.size(56.dp)
                                )
                            } else {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(80.dp),
                                    strokeWidth = 4.dp,
                                    color = IndigoPrimary
                                )
                                Icon(
                                    imageVector = Icons.Rounded.AutoAwesome,
                                    contentDescription = "Analyzing with Gemini AI",
                                    tint = IndigoPrimary,
                                    modifier = Modifier.size(32.dp)
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(22.dp))

                        Text(
                            text = if (currentStage == ExtractionStage.COMPLETED) {
                                "Conversion completed"
                            } else {
                                "Converting your timetable"
                            },
                            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = statusText,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.primary,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.testTag("ai_status_message")
                        )

                        if (aiState is AiExtractionUiState.Processing) {
                            Spacer(modifier = Modifier.height(10.dp))
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        Icons.Rounded.Description,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    val info = buildString {
                                        append(aiState.fileName)
                                        if (!aiState.pagesInfo.isNullOrBlank()) {
                                            append(" • ").append(aiState.pagesInfo)
                                        }
                                    }
                                    Text(
                                        text = info,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2,
                                        textAlign = TextAlign.Center
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(20.dp))

                        // Real 7-stage checklist (no fake percentage progress)
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("ai_stage_checklist")
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                ExtractionStage.ALL_STAGES.forEach { stage ->
                                    val isDone = stage.stepNumber < currentStage.stepNumber ||
                                        currentStage == ExtractionStage.COMPLETED
                                    val isActive = stage == currentStage &&
                                        currentStage != ExtractionStage.COMPLETED
                                    StageRow(
                                        stage = stage,
                                        isDone = isDone,
                                        isActive = isActive
                                    )
                                }
                            }
                        }

                        AnimatedVisibility(visible = aiState is AiExtractionUiState.Processing && elapsedSeconds >= 10L) {
                            Column {
                                Spacer(modifier = Modifier.height(14.dp))
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = "Still working (${elapsedSeconds}s). Detailed or multi-page schedules can take a bit longer on slower networks — SmartClass will switch to a faster backup model automatically if needed.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                                    )
                                }
                            }
                        }

                        if (aiState is AiExtractionUiState.Processing) {
                            Spacer(modifier = Modifier.height(18.dp))
                            OutlinedButton(
                                onClick = onCancel,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("ai_cancel_button")
                            ) {
                                Icon(Icons.Rounded.Close, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Cancel")
                            }
                        }

                        Spacer(modifier = Modifier.height(14.dp))
                        Text(
                            text = "SmartClass won't invent missing subjects, rooms, or timings. You can verify and edit everything before saving.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StageRow(
    stage: ExtractionStage,
    isDone: Boolean,
    isActive: Boolean
) {
    val textColor = when {
        isDone -> MaterialTheme.colorScheme.onSurface
        isActive -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier.size(22.dp),
            contentAlignment = Alignment.Center
        ) {
            when {
                isDone -> Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = "Done",
                    tint = TealSecondary,
                    modifier = Modifier.size(19.dp)
                )
                isActive -> CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.primary
                )
                else -> Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.outlineVariant)
                )
            }
        }
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = "${stage.stepNumber}. ${stage.label}",
            style = MaterialTheme.typography.bodyMedium.copy(
                fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Normal
            ),
            color = textColor
        )
    }
}
