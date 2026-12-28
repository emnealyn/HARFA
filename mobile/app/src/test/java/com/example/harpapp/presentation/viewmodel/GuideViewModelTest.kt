package com.example.harpapp.presentation.viewmodel

import com.example.harpapp.domain.model.Accidental
import com.example.harpapp.domain.model.CatalogErrorCode
import com.example.harpapp.domain.model.CatalogKind
import com.example.harpapp.domain.model.CatalogLoadException
import com.example.harpapp.domain.model.NoteName
import com.example.harpapp.domain.model.Tuning
import com.example.harpapp.domain.model.TuningType
import com.example.harpapp.domain.repository.TuningRepository
import com.example.harpapp.domain.usecase.GetTuningsUseCase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class GuideViewModelTest {

    private val cMajor = Tuning(
        id = "c-major",
        name = "C-dur",
        type = TuningType.MAJOR,
        levers = NoteName.entries.associateWith { Accidental.NATURAL }
    )

    private class FakeTuningRepository(private val tunings: List<Tuning>) : TuningRepository {
        var failure: CatalogLoadException? = null
        override suspend fun getTuning(tuningId: String): Tuning? = tunings.firstOrNull { it.id == tuningId }
        override suspend fun getTunings(): List<Tuning> = failure?.let { throw it } ?: tunings
    }

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `poradnik wczytuje liste tonacji z katalogu`() {
        val viewModel = GuideViewModel(GetTuningsUseCase(FakeTuningRepository(listOf(cMajor))))

        assertEquals(TuningCatalogUiState.Ready(listOf(cMajor)), viewModel.tuningCatalog.value)
    }

    @Test
    fun `blad katalogu jest widoczny i mozna ponowic odczyt`() {
        val repository = FakeTuningRepository(listOf(cMajor)).apply {
            failure = CatalogLoadException(CatalogKind.TUNINGS, CatalogErrorCode.MISSING_FILE)
        }
        val viewModel = GuideViewModel(GetTuningsUseCase(repository))

        assertEquals(TuningCatalogUiState.Error(CatalogErrorCode.MISSING_FILE), viewModel.tuningCatalog.value)
        repository.failure = null
        viewModel.retryTuningCatalog()

        assertEquals(TuningCatalogUiState.Ready(listOf(cMajor)), viewModel.tuningCatalog.value)
    }
}
