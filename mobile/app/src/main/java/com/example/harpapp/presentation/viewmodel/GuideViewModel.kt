package com.example.harpapp.presentation.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.harpapp.domain.model.Tuning
import com.example.harpapp.domain.usecase.GetTuningsUseCase
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class GuideViewModel(
    private val getTuningsUseCase: GetTuningsUseCase
) : ViewModel() {
    private val _tunings = MutableStateFlow<List<Tuning>>(emptyList())
    val tunings: StateFlow<List<Tuning>> = _tunings.asStateFlow()

    init {
        viewModelScope.launch {
            _tunings.value = getTuningsUseCase()
        }
    }
}
