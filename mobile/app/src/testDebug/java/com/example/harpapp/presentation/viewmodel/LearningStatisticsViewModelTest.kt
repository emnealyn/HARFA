package com.example.harpapp.presentation.viewmodel

import com.example.harpapp.domain.model.Difficulty
import com.example.harpapp.domain.model.LessonAttempt
import com.example.harpapp.domain.model.LessonAttemptStatus
import com.example.harpapp.domain.repository.LearningStatisticsRepository
import com.example.harpapp.domain.usecase.ObserveGlobalLearningStatisticsUseCase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LearningStatisticsViewModelTest {

    private val dispatcher = UnconfinedTestDispatcher()
    private lateinit var attempts: MutableStateFlow<List<LessonAttempt>>
    private lateinit var viewModel: LearningStatisticsViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        attempts = MutableStateFlow(emptyList())
        viewModel = LearningStatisticsViewModel(
            observeGlobalLearningStatisticsUseCase = ObserveGlobalLearningStatisticsUseCase(
                FakeLearningStatisticsRepository(attempts)
            )
        )
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun startsWithEmptyGlobalStatistics() = runTest {
        val statistics = viewModel.globalStatistics.first()

        assertEquals(0, statistics.completedLessons)
        assertEquals(0, statistics.uniqueCompletedSongs)
        assertEquals(0, statistics.hits)
        assertEquals(0, statistics.misses)
        assertEquals(0L, statistics.activeDurationMs)
    }

    @Test
    fun emitsUpdatedStatisticsWhenAttemptsChange() = runTest {
        viewModel.globalStatistics.first()
        val updatedStatistics = async {
            viewModel.globalStatistics.first { it.completedLessons == 1 }
        }
        runCurrent()

        attempts.value = listOf(
            LessonAttempt(
                id = "attempt-1",
                songId = "song-1",
                difficulty = Difficulty.MEDIUM,
                totalSteps = 10,
                hits = 8,
                misses = 2,
                activeDurationMs = 2_000L,
                status = LessonAttemptStatus.COMPLETED,
                startedAt = 1_000L,
                updatedAt = 3_000L,
                completedAt = 3_000L
            )
        )

        val statistics = updatedStatistics.await()

        assertEquals(1, statistics.completedLessons)
        assertEquals(1, statistics.uniqueCompletedSongs)
        assertEquals(8, statistics.hits)
        assertEquals(2, statistics.misses)
        assertEquals(2_000L, statistics.activeDurationMs)
    }

    private class FakeLearningStatisticsRepository(
        private val attempts: MutableStateFlow<List<LessonAttempt>>
    ) : LearningStatisticsRepository {
        override suspend fun getAttempt(attemptId: String): LessonAttempt? {
            return attempts.value.firstOrNull { it.id == attemptId }
        }

        override fun observeAttempts(): Flow<List<LessonAttempt>> = attempts

        override fun observeAttemptsForSong(songId: String): Flow<List<LessonAttempt>> {
            return attempts.map { values ->
                values.filter { it.songId == songId }
            }
        }

        override suspend fun saveAttempt(attempt: LessonAttempt) {
            this.attempts.value = this.attempts.value + attempt
        }
    }
}
