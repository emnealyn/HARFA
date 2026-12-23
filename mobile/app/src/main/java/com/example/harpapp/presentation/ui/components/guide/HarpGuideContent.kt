package com.example.harpapp.presentation.ui.components.guide

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.example.harpapp.R
import com.example.harpapp.domain.model.HarpLayout
import com.example.harpapp.domain.model.OctaveShift
import com.example.harpapp.presentation.ui.components.harp.octaveRangeText

@Composable
fun HarpGuideContent() {
    TextSection(
        title = stringResource(R.string.key_info_classic_harp_title),
        paragraphs = listOf(
            stringResource(R.string.key_info_classic_harp_body),
            stringResource(R.string.key_info_classic_harp_levers)
        ),
        initiallyExpanded = true
    )
    TextSection(
        title = stringResource(R.string.key_info_strings_title),
        paragraphs = listOf(stringResource(R.string.key_info_strings_body))
    )
    TextSection(
        title = stringResource(R.string.key_info_levers_title),
        paragraphs = listOf(stringResource(R.string.key_info_levers_body)),
        labeledItems = listOf(
            stringResource(R.string.key_info_levers_flat_position) to stringResource(R.string.key_info_levers_flat),
            stringResource(R.string.key_info_levers_natural_position) to stringResource(R.string.key_info_levers_natural),
            stringResource(R.string.key_info_levers_sharp_position) to stringResource(R.string.key_info_levers_sharp)
        )
    )
    TextSection(
        title = stringResource(R.string.key_info_octave_title),
        paragraphs = listOf(stringResource(R.string.key_info_octave_body)),
        labeledItems = listOf(
            stringResource(R.string.key_info_octave_down_position) to octaveRangeText(OctaveShift.DOWN, HarpLayout.BASE_OCTAVE),
            stringResource(R.string.key_info_octave_none_position) to octaveRangeText(OctaveShift.NONE, HarpLayout.BASE_OCTAVE),
            stringResource(R.string.key_info_octave_up_position) to octaveRangeText(OctaveShift.UP, HarpLayout.BASE_OCTAVE)
        ),
        alignLabelsToEnd = true
    )
    TextSection(
        title = stringResource(R.string.key_info_changes_title),
        paragraphs = listOf(stringResource(R.string.key_info_changes_body))
    )
}
