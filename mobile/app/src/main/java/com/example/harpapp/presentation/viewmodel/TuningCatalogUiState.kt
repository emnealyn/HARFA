package com.example.harpapp.presentation.viewmodel

import com.example.harpapp.domain.model.CatalogErrorCode
import com.example.harpapp.domain.model.CatalogLoadException
import com.example.harpapp.domain.model.Tuning
import com.example.harpapp.domain.usecase.GetTuningsUseCase
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.transform

sealed interface TuningCatalogUiState {
    data object Loading : TuningCatalogUiState
    data class Ready(val tunings: List<Tuning>) : TuningCatalogUiState
    data class Error(val code: CatalogErrorCode) : TuningCatalogUiState
}

internal fun Flow<Int>.loadTuningCatalog(getTunings: GetTuningsUseCase): Flow<TuningCatalogUiState> = transform {
    emit(TuningCatalogUiState.Loading)
    val state = try {
        TuningCatalogUiState.Ready(getTunings())
    } catch (failure: CatalogLoadException) {
        TuningCatalogUiState.Error(failure.code)
    }
    emit(state)
}
