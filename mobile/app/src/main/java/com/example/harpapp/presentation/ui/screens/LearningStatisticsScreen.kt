package com.example.harpapp.presentation.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.GpsFixed
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.ThumbDown
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.harpapp.R
import com.example.harpapp.domain.model.Difficulty
import com.example.harpapp.domain.model.GlobalLearningStatistics
import com.example.harpapp.presentation.ui.components.statistics.LearningActivityCalendar
import com.example.harpapp.presentation.ui.theme.HARPAppTheme
import com.example.harpapp.presentation.ui.theme.extendedColors
import com.example.harpapp.presentation.viewmodel.LearningStatisticsViewModel
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun LearningStatisticsScreen(
    viewModel: LearningStatisticsViewModel,
    modifier: Modifier = Modifier
) {
    val statistics by viewModel.globalStatistics.collectAsState()

    LearningStatisticsContent(
        statistics = statistics,
        modifier = modifier
    )
}

@Composable
fun LearningStatisticsContent(
    statistics: GlobalLearningStatistics,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.TopCenter
    ) {
        if (statistics.completedLessons == 0) {
            EmptyLearningStatistics()
        } else {
            Column(modifier = Modifier.fillMaxSize()) {
                LearningActivityCalendar(
                    completedLessonTimestamps = statistics.completedLessonTimestamps,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                )

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.TopCenter
                ) {
                    LearningStatisticsSummary(statistics = statistics)
                }
            }
        }
    }
}

@Composable
private fun EmptyLearningStatistics() {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .fillMaxHeight()
            .widthIn(max = 600.dp)
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = Icons.Default.School,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(56.dp)
        )
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = stringResource(R.string.progress_empty_title),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onBackground
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.progress_empty_message),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun LearningStatisticsSummary(
    statistics: GlobalLearningStatistics
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(max = 600.dp)
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        StatisticsRow {
            StatisticsCard(
                label = stringResource(R.string.progress_completed_lessons),
                value = statistics.completedLessons.toString(),
                icon = Icons.Default.CheckCircle,
                modifier = Modifier.weight(1f)
            )
            StatisticsCard(
                label = stringResource(R.string.progress_unique_songs),
                value = statistics.uniqueCompletedSongs.toString(),
                icon = Icons.Default.MusicNote,
                modifier = Modifier.weight(1f)
            )
        }

        StatisticsRow {
            StatisticsCard(
                label = stringResource(R.string.progress_hits),
                value = statistics.hits.toString(),
                icon = Icons.Default.ThumbUp,
                modifier = Modifier.weight(1f)
            )
            StatisticsCard(
                label = stringResource(R.string.progress_misses),
                value = statistics.misses.toString(),
                icon = Icons.Default.ThumbDown,
                modifier = Modifier.weight(1f)
            )
        }

        StatisticsRow {
            StatisticsCard(
                label = stringResource(R.string.progress_accuracy),
                value = stringResource(
                    R.string.progress_accuracy_value,
                    (statistics.accuracy * 100).roundToInt()
                ),
                icon = Icons.Default.GpsFixed,
                modifier = Modifier.weight(1f)
            )
            StatisticsCard(
                label = stringResource(R.string.progress_active_time),
                value = formatActiveDuration(statistics.activeDurationMs),
                icon = Icons.Default.Timer,
                maxValueFontScale = 1.25f,
                modifier = Modifier.weight(1f)
            )
        }

        DifficultyBreakdown(statistics = statistics)
    }
}

@Composable
private fun StatisticsRow(
    content: @Composable RowScope.() -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        content = content
    )
}

@Composable
private fun StatisticsCard(
    label: String,
    value: String,
    icon: ImageVector,
    maxValueFontScale: Float? = null,
    modifier: Modifier = Modifier
) {
    val valueStyle = MaterialTheme.typography.titleLarge.let { style ->
        maxValueFontScale?.let { maxScale ->
            val fontScale = LocalDensity.current.fontScale
            val cappedScale = minOf(fontScale, maxScale)
            style.copy(
                fontSize = (style.fontSize.value * cappedScale / fontScale).sp,
                lineHeight = (style.lineHeight.value * cappedScale / fontScale).sp
            )
        } ?: style
    }

    Card(
        modifier = modifier.fillMaxHeight(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = value,
                    modifier = Modifier.weight(1f),
                    style = valueStyle,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )

                Surface(
                    modifier = Modifier.requiredSize(36.dp),
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.requiredSize(24.dp)
                        )
                    }
                }
            }
            Text(
                text = label,
                modifier = Modifier.fillMaxWidth(),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun DifficultyBreakdown(
    statistics: GlobalLearningStatistics
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = stringResource(R.string.progress_completed_songs_by_difficulty),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(8.dp))

            val totalCompletedSongs = statistics.completedSongsByDifficulty.values.sum()
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Difficulty.entries.forEach { difficulty ->
                    val completedSongs =
                        statistics.completedSongsByDifficulty[difficulty] ?: 0
                    if (completedSongs > 0 && totalCompletedSongs > 0) {
                        DifficultyBar(
                            difficulty = difficulty,
                            completedSongs = completedSongs,
                            fraction = completedSongs.toFloat() / totalCompletedSongs
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DifficultyBar(
    difficulty: Difficulty,
    completedSongs: Int,
    fraction: Float
) {
    val label = when (difficulty) {
        Difficulty.EASY -> R.string.difficulty_easy
        Difficulty.MEDIUM -> R.string.difficulty_medium
        Difficulty.HARD -> R.string.difficulty_hard
    }
    val color = when (difficulty) {
        Difficulty.EASY -> MaterialTheme.extendedColors.difficultyEasy
        Difficulty.MEDIUM -> MaterialTheme.extendedColors.difficultyMedium
        Difficulty.HARD -> MaterialTheme.extendedColors.difficultyHard
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .weight(1f)
                .height(30.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(
                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f)
                )
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(fraction)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(12.dp))
                    .background(color.copy(alpha = 0.15f)),
                contentAlignment = Alignment.CenterStart
            ) {
                Text(
                    text = stringResource(label),
                    style = MaterialTheme.typography.labelSmall.copy(
                        lineHeight = MaterialTheme.typography.labelSmall.fontSize
                    ),
                    fontWeight = FontWeight.Bold,
                    color = color,
                    modifier = Modifier.padding(horizontal = 12.dp),
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Start
                )
            }
        }
        Text(
            text = completedSongs.toString(),
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

private fun formatActiveDuration(durationMs: Long): String {
    val totalSeconds = durationMs.coerceAtLeast(0L) / 1_000L
    val hours = totalSeconds / 3_600L
    val minutes = (totalSeconds % 3_600L) / 60L
    val seconds = totalSeconds % 60L

    return String.format(
        Locale.ROOT,
        "%02d:%02d:%02d",
        hours,
        minutes,
        seconds
    )
}

@Preview(name = "Empty progress", showBackground = true)
@Composable
private fun EmptyLearningStatisticsPreview() {
    HARPAppTheme {
        LearningStatisticsContent(
            statistics = GlobalLearningStatistics()
        )
    }
}

@Preview(name = "Progress summary", showBackground = true)
@Composable
private fun LearningStatisticsSummaryPreview() {
    HARPAppTheme {
        LearningStatisticsContent(
            statistics = GlobalLearningStatistics(
                completedLessons = 7,
                uniqueCompletedSongs = 4,
                hits = 42,
                misses = 8,
                activeDurationMs = 3_726_000L,
                completedSongsByDifficulty = mapOf(
                    Difficulty.EASY to 2,
                    Difficulty.MEDIUM to 1,
                    Difficulty.HARD to 1
                )
            )
        )
    }
}
