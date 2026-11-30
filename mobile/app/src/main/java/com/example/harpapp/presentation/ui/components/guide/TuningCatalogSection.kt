package com.example.harpapp.presentation.ui.components.guide

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.harpapp.R
import com.example.harpapp.domain.model.Tuning
import com.example.harpapp.domain.model.TuningType
import com.example.harpapp.presentation.ui.components.TuningInfoSection
import com.example.harpapp.presentation.ui.components.displayNote

@Composable
fun TuningCatalogSection(tunings: List<Tuning>) {
    val types = TuningType.entries.filter { type -> tunings.any { it.type == type } }
    if (types.isEmpty()) return
    var selectedType by rememberSaveable { mutableStateOf(types.first()) }
    if (selectedType !in types) selectedType = types.first()

    GroupTitle(stringResource(R.string.key_info_catalog_title))
    TuningTypeFilter(types = types, selectedType = selectedType, onTypeSelect = { selectedType = it })
    tunings.filter { it.type == selectedType }.forEach { tuning ->
        key(tuning.id) {
            TuningRow(tuning)
        }
    }
}

@Composable
private fun TuningTypeFilter(
    types: List<TuningType>,
    selectedType: TuningType,
    onTypeSelect: (TuningType) -> Unit
) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        types.forEach { type ->
            FilterChip(
                selected = type == selectedType,
                onClick = { onTypeSelect(type) },
                label = { Text(stringResource(tuningTypeTitle(type))) }
            )
        }
    }
}

@Composable
private fun TuningRow(tuning: Tuning) {
    ExpandableCard(
        header = {
            Text(
                text = tuning.name,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
            tuning.info?.let { info ->
                Text(
                    text = info.notes.joinToString(" ") { displayNote(it) },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }
        }
    ) {
        TuningInfoSection(tuning, showHeader = false)
    }
}

private fun tuningTypeTitle(type: TuningType): Int = when (type) {
    TuningType.MAJOR -> R.string.key_info_group_major
    TuningType.MINOR -> R.string.key_info_group_minor
    TuningType.MODAL -> R.string.key_info_group_modal
}
