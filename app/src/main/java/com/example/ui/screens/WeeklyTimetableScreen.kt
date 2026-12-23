package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.model.DayOfWeekType
import com.example.data.model.PeriodEntity
import com.example.ui.components.EmptyScheduleCard
import com.example.ui.components.PeriodTimelineCard
import com.example.ui.theme.MonoFontFamily

@Composable
fun WeeklyTimetableScreen(
    selectedDay: DayOfWeekType,
    allPeriods: List<PeriodEntity>,
    disabledDaysIso: Set<Int> = emptySet(),
    onSelectDay: (DayOfWeekType) -> Unit,
    onToggleDayDisabled: (DayOfWeekType, Boolean) -> Unit = { _, _ -> },
    onAddPeriod: (dayIso: Int) -> Unit,
    onOpenPeriodDetails: (periodId: Long) -> Unit,
    onOpenDailyView: (dayIso: Int) -> Unit,
    onUploadClick: () -> Unit
) {
    val today = DayOfWeekType.today()
    val countsByDay = remember(allPeriods) {
        allPeriods.filter { it.periodType.isClassLike }.groupingBy { it.dayOfWeek }.eachCount()
    }
    val dayPeriods = remember(allPeriods, selectedDay) {
        allPeriods.filter { it.dayOfWeek == selectedDay.isoValue }.sortedBy { it.startMinutes }
    }

    Scaffold(
        floatingActionButton = {
            FloatingActionButton(
                onClick = { onAddPeriod(selectedDay.isoValue) },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.testTag("weekly_add_period_fab")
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
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 760.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "Weekly Timetable",
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Text(
                            text = "${allPeriods.count { it.periodType.isClassLike }} weekly classes scheduled",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(
                        onClick = { onOpenDailyView(selectedDay.isoValue) },
                        modifier = Modifier.testTag("open_daily_view_btn")
                    ) {
                        Icon(Icons.Rounded.OpenInFull, contentDescription = "Open daily view")
                    }
                }

                // Weekday strip
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    DayOfWeekType.entries.forEach { day ->
                        val isSelected = day == selectedDay
                        val isToday = day == today
                        val count = countsByDay[day.isoValue] ?: 0
                        Surface(
                            modifier = Modifier
                                .clip(RoundedCornerShape(16.dp))
                                .clickable { onSelectDay(day) }
                                .testTag("weekday_chip_${day.shortName.lowercase()}"),
                            shape = RoundedCornerShape(16.dp),
                            color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
                            border = BorderStroke(
                                width = if (isToday && !isSelected) 1.5.dp else 1.dp,
                                color = when {
                                    isSelected -> MaterialTheme.colorScheme.primary
                                    isToday -> MaterialTheme.colorScheme.secondary
                                    else -> MaterialTheme.colorScheme.outlineVariant
                                }
                            )
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(
                                    text = day.shortName,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (isSelected) Color.White else MaterialTheme.colorScheme.onSurface
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = if (count == 0) "Free" else "$count",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontFamily = MonoFontFamily,
                                        fontWeight = FontWeight.SemiBold
                                    ),
                                    color = if (isSelected) Color.White.copy(0.85f) else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    item {
                        val isPaused = selectedDay.isoValue in disabledDaysIso
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = selectedDay.displayName + if (selectedDay == today) " (Today)" else "",
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.onBackground
                            )
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = if (isPaused) MaterialTheme.colorScheme.tertiaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { onToggleDayDisabled(selectedDay, !isPaused) }
                                    .testTag("toggle_pause_day_btn")
                            ) {
                                Text(
                                    text = if (isPaused) "Paused • Restore" else "Pause Day",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (isPaused) MaterialTheme.colorScheme.onTertiaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }

                    if (dayPeriods.isEmpty()) {
                        item {
                            EmptyScheduleCard(
                                icon = Icons.Rounded.CalendarMonth,
                                title = "No classes on ${selectedDay.displayName}",
                                subtitle = "Add a period manually for ${selectedDay.displayName} or upload a complete weekly timetable with AI.",
                                primaryButtonLabel = "Add Period",
                                onPrimaryClick = { onAddPeriod(selectedDay.isoValue) },
                                secondaryButtonLabel = "Upload Timetable",
                                onSecondaryClick = onUploadClick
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
}
