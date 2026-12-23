package com.example.harpapp.presentation.ui.components.statistics

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.harpapp.R
import com.example.harpapp.presentation.ui.theme.HARPAppTheme
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.TemporalAdjusters
import java.util.Locale

@Composable
fun LearningActivityCalendar(
    completedLessonTimestamps: Set<Long>,
    modifier: Modifier = Modifier
) {
    val zoneId = remember { ZoneId.systemDefault() }
    val today = remember(zoneId) { LocalDate.now(zoneId) }
    val currentMonth = remember(today) { YearMonth.from(today) }
    val locale = LocalConfiguration.current.locales[0]
    val activityDates = remember(completedLessonTimestamps, zoneId) {
        completedLessonTimestamps.toLocalDates(zoneId)
    }

    var showMonthDialog by remember { mutableStateOf(false) }
    var selectedMonth by remember { mutableStateOf(currentMonth) }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            text = stringResource(R.string.progress_calendar_completed_lessons_this_week),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        WeeklyActivityStrip(
            today = today,
            activityDates = activityDates,
            locale = locale,
            onClick = {
                selectedMonth = currentMonth
                showMonthDialog = true
            }
        )
    }

    if (showMonthDialog) {
        MonthlyActivityDialog(
            month = selectedMonth,
            currentMonth = currentMonth,
            today = today,
            activityDates = activityDates,
            locale = locale,
            onMonthChange = { selectedMonth = it },
            onDismiss = { showMonthDialog = false }
        )
    }
}

@Composable
private fun WeeklyActivityStrip(
    today: LocalDate,
    activityDates: Set<LocalDate>,
    locale: Locale,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val weekStart = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    val weekDays = (0L..6L).map { weekStart.plusDays(it) }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .clickable(
                role = Role.Button,
                onClick = onClick
            ),
        shape = MaterialTheme.shapes.large,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f)
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            weekDays.forEach { day ->
                WeeklyActivityDay(
                    day = day,
                    isActive = day in activityDates,
                    isToday = day == today,
                    locale = locale,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun WeeklyActivityDay(
    day: LocalDate,
    isActive: Boolean,
    isToday: Boolean,
    locale: Locale,
    modifier: Modifier = Modifier
) {
    val dayLabel = day.dayOfWeek
        .getDisplayName(TextStyle.NARROW, locale)
        .uppercase(locale)

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = dayLabel,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.size(6.dp))
        Surface(
            modifier = Modifier.size(38.dp),
            shape = CircleShape,
            color = if (isActive) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.surface
            },
            border = if (isToday) {
                BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
            } else {
                null
            }
        ) {
            Box(contentAlignment = Alignment.Center) {
                if (isActive) {
                    Icon(
                        imageVector = Icons.Default.MusicNote,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(20.dp)
                    )
                } else {
                    Text(
                        text = day.dayOfMonth.toString(),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }
    }
}

@Composable
private fun MonthlyActivityDialog(
    month: YearMonth,
    currentMonth: YearMonth,
    today: LocalDate,
    activityDates: Set<LocalDate>,
    locale: Locale,
    onMonthChange: (YearMonth) -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        MonthlyActivityCard(
            month = month,
            currentMonth = currentMonth,
            today = today,
            activityDates = activityDates,
            locale = locale,
            onMonthChange = onMonthChange,
            onDismiss = onDismiss
        )
    }
}

@Composable
private fun MonthlyActivityCard(
    month: YearMonth,
    currentMonth: YearMonth,
    today: LocalDate,
    activityDates: Set<LocalDate>,
    locale: Locale,
    onMonthChange: (YearMonth) -> Unit,
    onDismiss: () -> Unit
) {
    val monthTitle = DateTimeFormatter
        .ofPattern("LLLL yyyy", locale)
        .format(month.atDay(1))

    Surface(
        modifier = Modifier
            .fillMaxWidth(0.94f)
            .widthIn(max = 420.dp),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 8.dp
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = { onMonthChange(month.minusMonths(1)) }
                ) {
                    Icon(
                        imageVector = Icons.Default.ChevronLeft,
                        contentDescription = stringResource(
                            R.string.progress_calendar_previous_month
                        )
                    )
                }
                Text(
                    text = monthTitle,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurface
                )
                IconButton(
                    enabled = month < currentMonth,
                    onClick = { onMonthChange(month.plusMonths(1)) }
                ) {
                    Icon(
                        imageVector = Icons.Default.ChevronRight,
                        contentDescription = stringResource(
                            R.string.progress_calendar_next_month
                        )
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = stringResource(
                            R.string.progress_calendar_close
                        )
                    )
                }
            }

            MonthlyCalendarGrid(
                month = month,
                today = today,
                activityDates = activityDates,
                locale = locale,
                onSwipe = { direction ->
                    val nextMonth = month.plusMonths(direction)
                    if (nextMonth <= currentMonth) {
                        onMonthChange(nextMonth)
                    }
                }
            )
        }
    }
}

@Composable
private fun MonthlyCalendarGrid(
    month: YearMonth,
    today: LocalDate,
    activityDates: Set<LocalDate>,
    locale: Locale,
    onSwipe: (Long) -> Unit
) {
    val firstDay = month.atDay(1)
    val leadingDays = firstDay.dayOfWeek.value - DayOfWeek.MONDAY.value
    val totalCells = ((leadingDays + month.lengthOfMonth() + 6) / 7) * 7
    val weekCount = totalCells / 7

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .pointerInput(month) {
                var dragDistance = 0f
                detectHorizontalDragGestures(
                    onHorizontalDrag = { _, amount ->
                        dragDistance += amount
                    },
                    onDragEnd = {
                        when {
                            dragDistance < -60f -> onSwipe(1)
                            dragDistance > 60f -> onSwipe(-1)
                        }
                    }
                )
            }
    ) {
        // Keep calendar rows from being forced into square cells when the dialog
        // has limited height (for example, in landscape orientation).
        val rowHeight = minOf(
            maxWidth / 7,
            ((maxHeight - 28.dp).coerceAtLeast(0.dp) / weekCount)
        )
        val daySize = minOf(44.dp, rowHeight)

        Column {
            WeekdayHeader(locale = locale)

            (0 until totalCells step 7).forEach { rowStart ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(rowHeight)
                ) {
                    (0 until 7).forEach { column ->
                        val dayNumber = rowStart + column - leadingDays + 1
                        if (dayNumber in 1..month.lengthOfMonth()) {
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight(),
                                contentAlignment = Alignment.Center
                            ) {
                                CalendarDay(
                                    date = month.atDay(dayNumber),
                                    today = today,
                                    isActive = month.atDay(dayNumber) in activityDates,
                                    modifier = Modifier.size(daySize)
                                )
                            }
                        } else {
                            Spacer(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WeekdayHeader(locale: Locale) {
    Row(modifier = Modifier.fillMaxWidth()) {
        (1..7).forEach { dayNumber ->
            Text(
                text = DayOfWeek.of(dayNumber)
                    .getDisplayName(TextStyle.NARROW, locale)
                    .uppercase(locale),
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.labelMedium,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
    Spacer(modifier = Modifier.size(6.dp))
}

@Composable
private fun CalendarDay(
    date: LocalDate,
    today: LocalDate,
    isActive: Boolean,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .aspectRatio(1f)
            .padding(2.dp),
        shape = CircleShape,
        color = if (isActive) {
            MaterialTheme.colorScheme.primary
        } else {
            Color.Transparent
        },
        border = if (date == today) {
            BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
        } else {
            null
        }
    ) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            if (isActive) {
                Icon(
                    imageVector = Icons.Default.MusicNote,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(20.dp)
                )
            } else {
                Text(
                    text = date.dayOfMonth.toString(),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}

private fun Set<Long>.toLocalDates(zoneId: ZoneId): Set<LocalDate> {
    return map { timestamp ->
        Instant.ofEpochMilli(timestamp)
            .atZone(zoneId)
            .toLocalDate()
    }.toSet()
}

@Preview(name = "Activity calendar", showBackground = true, widthDp = 420, heightDp = 130)
@Composable
private fun LearningActivityCalendarPreview() {
    val today = LocalDate.now()
    val zoneId = ZoneId.systemDefault()

    HARPAppTheme {
        LearningActivityCalendar(
            completedLessonTimestamps = setOf(
                today.minusDays(1),
                today.minusDays(3),
                today.minusDays(5)
            ).mapTo(mutableSetOf()) { date ->
                date.atStartOfDay(zoneId).toInstant().toEpochMilli()
            }
        )
    }
}

@Preview(
    name = "Monthly activity calendar",
    showBackground = true,
    widthDp = 420,
    heightDp = 520
)
@Composable
private fun MonthlyActivityDialogPreview() {
    val today = LocalDate.of(2026, 11, 29)
    val month = YearMonth.from(today)

    HARPAppTheme {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            MonthlyActivityCard(
                month = month,
                currentMonth = month,
                today = today,
                activityDates = setOf(
                    LocalDate.of(2026, 11, 3),
                    LocalDate.of(2026, 11, 10),
                    LocalDate.of(2026, 11, 26),
                    LocalDate.of(2026, 11, 27)
                ),
                locale = Locale.forLanguageTag("pl"),
                onMonthChange = {},
                onDismiss = {}
            )
        }
    }
}
