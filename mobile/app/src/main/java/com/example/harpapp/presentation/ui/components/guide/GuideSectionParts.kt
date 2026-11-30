package com.example.harpapp.presentation.ui.components.guide

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

@Composable
fun GroupTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 4.dp, top = 8.dp, bottom = 4.dp)
    )
}

@Composable
fun TextSection(
    title: String,
    paragraphs: List<String>,
    bullets: List<String> = emptyList(),
    labeledItems: List<Pair<String, String>> = emptyList(),
    initiallyExpanded: Boolean = false
) {
    ExpandableCard(
        initiallyExpanded = initiallyExpanded,
        header = {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
        }
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            paragraphs.forEach { paragraph ->
                Text(
                    text = paragraph,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            if (bullets.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    bullets.forEach { bullet ->
                        Text(
                            text = "• $bullet",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
            if (labeledItems.isNotEmpty()) {
                LabeledList(labeledItems)
            }
        }
    }
}

@Composable
private fun LabeledList(
    items: List<Pair<String, String>>,
    columnGap: Dp = 12.dp,
    rowGap: Dp = 4.dp
) {
    Layout(
        content = {
            items.forEach { (label, value) ->
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = value,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }
    ) { measurables, constraints ->
        val looseConstraints = constraints.copy(minWidth = 0, minHeight = 0)
        val labels = measurables.filterIndexed { index, _ -> index % 2 == 0 }
            .map { it.measure(looseConstraints) }
        val labelWidth = labels.maxOf { it.width }
        val gap = columnGap.roundToPx()
        val valueWidth = (constraints.maxWidth - labelWidth - gap).coerceAtLeast(0)
        val values = measurables.filterIndexed { index, _ -> index % 2 == 1 }
            .map { it.measure(looseConstraints.copy(maxWidth = valueWidth)) }
        val rowSpacing = rowGap.roundToPx()
        val rowHeights = labels.indices.map { maxOf(labels[it].height, values[it].height) }
        val height = rowHeights.sum() + rowSpacing * (rowHeights.size - 1).coerceAtLeast(0)

        layout(constraints.maxWidth, height) {
            var y = 0
            labels.indices.forEach { index ->
                labels[index].place(0, y)
                values[index].place(labelWidth + gap, y)
                y += rowHeights[index] + rowSpacing
            }
        }
    }
}
