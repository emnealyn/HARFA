package com.example.harpapp.presentation.ui.components.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.harpapp.R
import com.example.harpapp.domain.model.Difficulty
import com.example.harpapp.presentation.ui.theme.extendedColors

@Composable
fun DifficultyBadge(
    difficulty: Difficulty,
    modifier: Modifier = Modifier
) {
    val (difficultyText, difficultyColor) = when (difficulty) {
        Difficulty.EASY -> stringResource(R.string.difficulty_easy) to MaterialTheme.extendedColors.difficultyEasy
        Difficulty.MEDIUM -> stringResource(R.string.difficulty_medium) to MaterialTheme.extendedColors.difficultyMedium
        Difficulty.HARD -> stringResource(R.string.difficulty_hard) to MaterialTheme.extendedColors.difficultyHard
    }
    val fontScale = LocalDensity.current.fontScale
    val badgeFontSize = (11f / maxOf(1f, fontScale)).sp

    Box(
        modifier = modifier
            .wrapContentWidth()
            .height(26.dp)
            .background(
                color = difficultyColor.copy(alpha = 0.15f),
                shape = RoundedCornerShape(12.dp)
            ),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = difficultyText,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = badgeFontSize,
                lineHeight = badgeFontSize
            ),
            fontWeight = FontWeight.Bold,
            color = difficultyColor,
            modifier = Modifier.padding(horizontal = 12.dp),
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Clip
        )
    }
}