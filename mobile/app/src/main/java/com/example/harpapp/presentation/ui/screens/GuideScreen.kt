package com.example.harpapp.presentation.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.example.harpapp.presentation.ui.components.TuningCatalogErrorNotice
import com.example.harpapp.presentation.ui.components.guide.GuideTab
import com.example.harpapp.presentation.ui.components.guide.GuideTabs
import com.example.harpapp.presentation.ui.components.guide.HarpGuideContent
import com.example.harpapp.presentation.ui.components.guide.ScalesGuideContent
import com.example.harpapp.presentation.ui.components.guide.TuningCatalogSection
import com.example.harpapp.presentation.ui.theme.HARPAppTheme
import com.example.harpapp.presentation.viewmodel.TuningCatalogUiState

@Composable
fun GuideScreen(tuningCatalog: TuningCatalogUiState, onRetryTuningCatalog: () -> Unit) {
    var selectedTab by rememberSaveable { mutableStateOf(GuideTab.HARP) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 600.dp)
                .fillMaxWidth()
                .padding(start = 16.dp, top = 16.dp, end = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            GuideTabs(selectedTab = selectedTab, onTabSelect = { selectedTab = it })
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                when (selectedTab) {
                    GuideTab.HARP -> HarpGuideContent()
                    GuideTab.SCALES -> {
                        val tunings = (tuningCatalog as? TuningCatalogUiState.Ready)?.tunings.orEmpty()
                        ScalesGuideContent(tunings)
                        when (tuningCatalog) {
                            TuningCatalogUiState.Loading -> LinearProgressIndicator(Modifier.fillMaxWidth())
                            is TuningCatalogUiState.Ready -> TuningCatalogSection(tunings)
                            is TuningCatalogUiState.Error -> TuningCatalogErrorNotice(tuningCatalog.code, onRetryTuningCatalog)
                        }
                    }
                }
            }
        }
    }
}

@Preview(showBackground = true)
@Composable
fun GuideScreenPreview() {
    HARPAppTheme {
        GuideScreen(TuningCatalogUiState.Ready(emptyList()), onRetryTuningCatalog = {})
    }
}
