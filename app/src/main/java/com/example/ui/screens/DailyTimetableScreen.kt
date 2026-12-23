package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.EventAvailable
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.model.DayOfWeekType
import com.example.data.model.PeriodEntity
import com.example.data.model.TimeFormatUtils
import com.example.ui.components.EmptyScheduleCard
import com.example.ui.components.PeriodTimelineCard
import com.example.ui.theme.MonoFontFamily

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DailyTimetableScreen(
    day: DayOfWeekType,
    allPeriods: List<PeriodEntity>,
    onChangeDay: (DayOfWeekType) -> Unit,
    onAddPeriod: (dayIso: Int) -> Unit,
    onOpenPeriodDetails: (periodId: Long) -> Unit,
    onBack: () -> Unit
) {
    val dayPeriods = remember(allPeriods, day) {
        allPeriods.filter { it.dayOfWeek == day.isoValue }.sortedBy { it.startMinutes }
    }
    val classes = remember(dayPeriods) { dayPeriods.filter { it.periodType.isClassLike } }
    val breaks = remember(dayPeriods) { dayPeriods.filter { it.periodType.isBreak } }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("${day.displayName} Schedule") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(
                        onClick = {
                            val prev = if (day.isoValue == 1) 7 else day.isoValue - 1
                            onChangeDay(DayOfWeekType.fromIso(prev))
                        }
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, contentDescription = "Previous day")
                    }
                    IconButton(
                        onClick = {
                            val next = if (day.isoValue == 7) 1 else day.isoValue + 1
                            onChangeDay(DayOfWeekType.fromIso(next))
                        }
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = "Next day")
                    }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = { onAddPeriod(day.isoValue) },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.testTag("daily_add_period_fab")
            ) {
                Icon(Icons.Rounded.Add, contentDescription = "Add period")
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
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column {
                                Text("Classes", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(classes.size.toString(), style = MaterialTheme.typography.headlineSmall.copy(fontFamily = MonoFontFamily))
                            }
                            Column {
                                Text("Breaks", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(breaks.size.toString(), style = MaterialTheme.typography.headlineSmall.copy(fontFamily = MonoFontFamily))
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text("Hours", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                val span = if (dayPeriods.isNotEmpty()) {
                                    "${TimeFormatUtils.formatMinutes12h(dayPeriods.first().startMinutes)} – ${TimeFormatUtils.formatMinutes12h(dayPeriods.last().endMinutes)}"
                                } else "—"
                                Text(span, style = MaterialTheme.typography.labelMedium.copy(fontFamily = MonoFontFamily))
                            }
                        }
                    }
                }

                if (dayPeriods.isEmpty()) {
                    item {
                        EmptyScheduleCard(
                            icon = Icons.Rounded.EventAvailable,
                            title = "Enjoy your day!",
                            subtitle = "No classes scheduled for ${day.displayName}.",
                            primaryButtonLabel = "Add a Period",
                            onPrimaryClick = { onAddPeriod(day.isoValue) }
                        )
                    }
                } else {
                    items(dayPeriods, key = { it.id }) { period ->
                        PeriodTimelineCard(
                            period = period,
                            onClick = { onOpenPeriodDetails(period.id) }
                        )
                    }
                }
            }
        }
    }
}
