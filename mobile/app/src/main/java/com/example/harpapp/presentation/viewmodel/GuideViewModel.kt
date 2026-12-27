package com.example.harpapp.presentation.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.harpapp.domain.usecase.GetTuningsUseCase
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update

class GuideViewModel(
    getTuningsUseCase: GetTuningsUseCase
) : ViewModel() {
    private val tuningCatalogRequests = MutableStateFlow(0)
    val tuningCatalog = tuningCatalogRequests.loadTuningCatalog(getTuningsUseCase)
        .stateIn(viewModelScope, SharingStarted.Eagerly, TuningCatalogUiState.Loading)

    fun retryTuningCatalog() {
        tuningCatalogRequests.update { it + 1 }
    }
}
