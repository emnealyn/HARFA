package com.example.harpapp.presentation.ui.components.guide

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.example.harpapp.R
import com.example.harpapp.domain.model.Tuning
import com.example.harpapp.domain.model.TuningType

@Composable
fun ScalesGuideContent(tunings: List<Tuning>) {
    GroupTitle(stringResource(R.string.key_info_theory_title))
    TextSection(
        title = stringResource(R.string.key_info_scale_what_title),
        paragraphs = listOf(
            stringResource(R.string.key_info_scale_what_body),
            stringResource(R.string.key_info_scale_key_body)
        ),
        initiallyExpanded = true
    )
    TextSection(
        title = stringResource(R.string.key_info_scale_major_title),
        paragraphs = listOf(stringResource(R.string.key_info_scale_major_body))
    )
    TextSection(
        title = stringResource(R.string.key_info_scale_minor_title),
        paragraphs = listOf(stringResource(R.string.key_info_scale_minor_body))
    )
    TextSection(
        title = stringResource(R.string.key_info_scale_modal_title),
        paragraphs = listOfNotNull(
            stringResource(R.string.key_info_scale_modal_body),
            if (tunings.isNotEmpty() && tunings.none { it.type == TuningType.MODAL }) {
                stringResource(R.string.key_info_scale_modal_none)
            } else {
                null
            }
        )
    )
    TextSection(
        title = stringResource(R.string.key_info_relative_title),
        paragraphs = listOf(
            stringResource(R.string.key_info_relative_body),
            stringResource(R.string.key_info_relative_examples)
        )
    )
    TuningCatalogSection(tunings)
}
