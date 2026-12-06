package com.example.harpapp.presentation.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.example.harpapp.domain.usecase.ObserveGlobalLearningStatisticsUseCase

class LearningStatisticsViewModelFactory(
    private val observeGlobalLearningStatisticsUseCase: ObserveGlobalLearningStatisticsUseCase
) : ViewModelProvider.Factory {
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(LearningStatisticsViewModel::class.java)) {
            @Suppress("UNCHECKED_CAST")
            return LearningStatisticsViewModel(
                observeGlobalLearningStatisticsUseCase = observeGlobalLearningStatisticsUseCase
            ) as T
        }

        throw IllegalArgumentException("Unknown ViewModel class")
    }
}
