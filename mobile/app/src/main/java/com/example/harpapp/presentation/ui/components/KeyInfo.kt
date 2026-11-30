package com.example.harpapp.presentation.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.example.harpapp.R
import com.example.harpapp.domain.model.Accidental
import com.example.harpapp.domain.model.HarpLayout
import com.example.harpapp.domain.model.LocalizedText
import com.example.harpapp.domain.model.NoteName
import com.example.harpapp.domain.model.OctaveShift
import com.example.harpapp.domain.model.Tuning
import com.example.harpapp.domain.model.TuningInfo
import com.example.harpapp.domain.model.TuningType
import com.example.harpapp.presentation.ui.components.harp.octaveRangeText
import com.example.harpapp.presentation.ui.components.harp.octaveShiftLabel

@Composable
fun KeyInfoButton(
    tunings: List<Tuning>,
    onLearnMore: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showDialog by remember { mutableStateOf(false) }
    InfoIconButton(
        contentDescription = stringResource(R.string.key_info_open),
        onClick = { showDialog = true },
        modifier = modifier
    )
    if (showDialog) {
        KeyInfoDialog(
            tunings = tunings,
            onLearnMore = {
                showDialog = false
                onLearnMore()
            },
            onDismiss = { showDialog = false }
        )
    }
}

@Composable
fun OctaveInfoButton(
    currentShift: OctaveShift,
    baseOctave: Int,
    onLearnMore: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showDialog by remember { mutableStateOf(false) }
    InfoIconButton(
        contentDescription = stringResource(R.string.octave_info_open),
        onClick = { showDialog = true },
        modifier = modifier
    )
    if (showDialog) {
        OctaveInfoDialog(
            currentShift = currentShift,
            baseOctave = baseOctave,
            onLearnMore = {
                showDialog = false
                onLearnMore()
            },
            onDismiss = { showDialog = false }
        )
    }
}

@Composable
private fun InfoIconButton(
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    IconButton(onClick = onClick, modifier = modifier) {
        Icon(
            imageVector = Icons.Outlined.Info,
            contentDescription = contentDescription,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp)
        )
    }
}

@Composable
private fun InfoDialog(
    title: String,
    onLearnMore: () -> Unit,
    onDismiss: () -> Unit,
    content: @Composable () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.large,
            color = colors.surfaceContainerHigh,
            tonalElevation = 6.dp
        ) {
            Column {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = colors.surfaceVariant.copy(alpha = 0.5f),
                    contentColor = colors.primary
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 18.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Info,
                            contentDescription = null,
                            modifier = Modifier.size(24.dp)
                        )
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
                HorizontalDivider(color = colors.outlineVariant)
                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 24.dp, vertical = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    content()
                }
                HorizontalDivider(color = colors.outlineVariant)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = onLearnMore) {
                        Text(stringResource(R.string.key_info_learn_more))
                    }
                    Button(onClick = onDismiss) {
                        Text(stringResource(R.string.ok))
                    }
                }
            }
        }
    }
}

@Composable
fun KeyInfoDialog(
    tunings: List<Tuning>,
    onLearnMore: () -> Unit,
    onDismiss: () -> Unit
) {
    InfoDialog(
        title = stringResource(R.string.key_info_title),
        onLearnMore = onLearnMore,
        onDismiss = onDismiss
    ) {
        if (tunings.isEmpty()) {
            Text(
                text = stringResource(R.string.key_info_unknown_key),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        tunings.forEachIndexed { index, tuning ->
            if (index > 0) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
            TuningInfoSection(tuning)
        }
    }
}

@Composable
internal fun TuningInfoSection(tuning: Tuning, showHeader: Boolean = true) {
    val language = LocalConfiguration.current.locales[0].language
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (showHeader) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = tuning.name,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary
                )
                TuningTypeBadge(tuning.type)
            }
        }
        tuning.info?.let { info ->
            Text(
                text = info.description.forLanguage(language),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                InfoLabel(stringResource(R.string.key_info_notes_label))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    info.notes.forEachIndexed { index, note ->
                        NoteChip(
                            note = displayNote(note),
                            isTonic = index == 0,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
            info.enharmonic?.let { enharmonic ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    InfoLabel(stringResource(R.string.key_info_enharmonic_label))
                    Text(
                        text = enharmonic,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }
    }
}

@Composable
private fun InfoLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

@Composable
private fun TuningTypeBadge(type: TuningType) {
    val label = when (type) {
        TuningType.MAJOR -> R.string.key_info_type_major
        TuningType.MINOR -> R.string.key_info_type_minor
        TuningType.MODAL -> R.string.key_info_type_modal
    }
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.secondary.copy(alpha = 0.15f),
        contentColor = MaterialTheme.colorScheme.secondary
    ) {
        Text(
            text = stringResource(label),
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
        )
    }
}

@Composable
private fun NoteChip(note: String, isTonic: Boolean, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.small,
        color = if (isTonic) colors.primary.copy(alpha = 0.06f) else colors.surfaceVariant.copy(alpha = 0.5f),
        contentColor = if (isTonic) colors.primary else colors.onSurfaceVariant,
        border = if (isTonic) BorderStroke(1.5.dp, colors.primary) else null
    ) {
        Box(
            modifier = Modifier.padding(vertical = 6.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = note,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (isTonic) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

internal fun displayNote(note: String): String =
    note.take(1) + note.drop(1).replace("#", "♯").replace("b", "♭")

@Composable
fun OctaveInfoDialog(
    currentShift: OctaveShift,
    baseOctave: Int,
    onLearnMore: () -> Unit,
    onDismiss: () -> Unit
) {
    InfoDialog(
        title = stringResource(R.string.key_info_octave_title),
        onLearnMore = onLearnMore,
        onDismiss = onDismiss
    ) {
        Text(
            text = stringResource(R.string.key_info_octave_body),
            style = MaterialTheme.typography.bodyMedium
        )
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            OctaveShift.entries.forEach { shift ->
                OctaveRangeRow(
                    shift = shift,
                    baseOctave = baseOctave,
                    isCurrent = shift == currentShift
                )
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = stringResource(R.string.octave_info_how_to_title),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary
            )
            Text(
                text = stringResource(R.string.octave_info_how_to_body),
                style = MaterialTheme.typography.bodyMedium
            )
        }
    }
}

@Composable
private fun OctaveRangeRow(shift: OctaveShift, baseOctave: Int, isCurrent: Boolean) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = if (isCurrent) colors.primary.copy(alpha = 0.10f) else colors.surfaceContainerHigh
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                shape = CircleShape,
                color = if (isCurrent) colors.primary else colors.secondary.copy(alpha = 0.15f),
                contentColor = if (isCurrent) colors.onPrimary else colors.secondary,
                modifier = Modifier.size(36.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = octaveShiftLabel(shift),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
            Text(
                text = octaveRangeText(shift, baseOctave),
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                color = if (isCurrent) colors.primary else colors.onSurface,
                modifier = Modifier.weight(1f)
            )
            if (isCurrent) {
                Text(
                    text = stringResource(R.string.key_info_octave_current),
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.primary,
                    modifier = Modifier.padding(end = 8.dp)
                )
            }
        }
    }
}

@Preview
@Composable
fun KeyInfoDialogPreview() {
    KeyInfoDialog(
        tunings = listOf(
            Tuning(
                id = "g-major",
                name = "G-dur",
                type = TuningType.MAJOR,
                levers = NoteName.entries.associateWith { Accidental.NATURAL } + (NoteName.F to Accidental.SHARP),
                info = TuningInfo(
                    description = LocalizedText(
                        "Jasna, pogodna tonacja z jednym krzyżykiem (F♯).",
                        "A bright key with one sharp (F♯)."
                    ),
                    notes = listOf("G", "A", "B", "C", "D", "E", "F#"),
                    enharmonic = null
                )
            )
        ),
        onLearnMore = {},
        onDismiss = {}
    )
}

@Preview
@Composable
fun KeyInfoDialogUnknownPreview() {
    KeyInfoDialog(tunings = emptyList(), onLearnMore = {}, onDismiss = {})
}

@Preview
@Composable
fun OctaveInfoDialogPreview() {
    OctaveInfoDialog(
        currentShift = OctaveShift.NONE,
        baseOctave = HarpLayout.BASE_OCTAVE,
        onLearnMore = {},
        onDismiss = {}
    )
}
