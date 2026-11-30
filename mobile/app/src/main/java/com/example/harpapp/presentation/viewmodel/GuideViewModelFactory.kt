package com.example.harpapp.presentation.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.example.harpapp.domain.usecase.GetTuningsUseCase

class GuideViewModelFactory(
    private val getTuningsUseCase: GetTuningsUseCase
) : ViewModelProvider.Factory {
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(GuideViewModel::class.java)) {
            @Suppress("UNCHECKED_CAST")
            return GuideViewModel(getTuningsUseCase) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class")
    }
}
