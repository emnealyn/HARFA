package com.example.harpapp.presentation.viewmodel

import com.example.harpapp.domain.model.Accidental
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
        override suspend fun getTuning(tuningId: String): Tuning? = tunings.firstOrNull { it.id == tuningId }
        override suspend fun getTunings(): List<Tuning> = tunings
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

        assertEquals(listOf(cMajor), viewModel.tunings.value)
    }

    @Test
    fun `pusty katalog daje pusta liste`() {
        val viewModel = GuideViewModel(GetTuningsUseCase(FakeTuningRepository(emptyList())))

        assertEquals(emptyList<Tuning>(), viewModel.tunings.value)
    }
}
