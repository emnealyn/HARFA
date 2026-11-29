package com.example.harpapp.presentation.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.harpapp.domain.model.GlobalLearningStatistics
import com.example.harpapp.domain.usecase.ObserveGlobalLearningStatisticsUseCase
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn

class LearningStatisticsViewModel(
    observeGlobalLearningStatisticsUseCase: ObserveGlobalLearningStatisticsUseCase
) : ViewModel() {

    val globalStatistics: StateFlow<GlobalLearningStatistics> =
        observeGlobalLearningStatisticsUseCase().stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = GlobalLearningStatistics()
        )
}
