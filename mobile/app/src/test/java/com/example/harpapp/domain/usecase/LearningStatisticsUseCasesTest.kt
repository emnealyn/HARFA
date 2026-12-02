package com.example.harpapp.domain.usecase

import com.example.harpapp.domain.model.Difficulty
import com.example.harpapp.domain.model.LessonAttempt
import com.example.harpapp.domain.model.LessonAttemptStatus
import com.example.harpapp.domain.repository.LearningStatisticsRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class LearningStatisticsUseCasesTest {

    @Test
    fun globalStatisticsAggregateAttemptsAndCountUniqueCompletedSongs() = runTest {
        val repository = FakeLearningStatisticsRepository(
            attempts = listOf(
                attempt(
                    id = "completed-1",
                    songId = "song-1",
                    difficulty = Difficulty.EASY,
                    hits = 8,
                    misses = 2,
                    activeDurationMs = 1_000L,
                    status = LessonAttemptStatus.COMPLETED
                ),
                attempt(
                    id = "completed-2",
                    songId = "song-1",
                    difficulty = Difficulty.EASY,
                    hits = 5,
                    misses = 5,
                    activeDurationMs = 2_000L,
                    status = LessonAttemptStatus.COMPLETED
                ),
                attempt(
                    id = "abandoned-1",
                    songId = "song-2",
                    difficulty = Difficulty.HARD,
                    hits = 3,
                    misses = 1,
                    activeDurationMs = 500L,
                    status = LessonAttemptStatus.ABANDONED
                )
            )
        )

        val statistics = ObserveGlobalLearningStatisticsUseCase(repository)().first()

        assertEquals(2, statistics.completedLessons)
        assertEquals(1, statistics.uniqueCompletedSongs)
        assertEquals(13, statistics.hits)
        assertEquals(7, statistics.misses)
        assertEquals(3_000L, statistics.activeDurationMs)
        assertEquals(setOf(2_000L), statistics.completedLessonTimestamps)
        assertEquals(13.0 / 20.0, statistics.accuracy, 0.0001)
        assertEquals(1, statistics.completedSongsByDifficulty[Difficulty.EASY])
        assertEquals(0, statistics.completedSongsByDifficulty[Difficulty.MEDIUM])
        assertEquals(0, statistics.completedSongsByDifficulty[Difficulty.HARD])
    }

    @Test
    fun songStatisticsReturnEmptyStateForNewSong() = runTest {
        val repository = FakeLearningStatisticsRepository()

        val statistics = ObserveSongLearningStatisticsUseCase(repository)("new-song").first()

        assertEquals("new-song", statistics.songId)
        assertEquals(0, statistics.completedLessons)
        assertEquals(0, statistics.hits)
        assertEquals(0, statistics.misses)
        assertEquals(0L, statistics.activeDurationMs)
        assertEquals(0.0, statistics.accuracy, 0.0)
    }

    @Test
    fun songStatisticsAggregateOnlyRequestedSongAttempts() = runTest {
        val repository = FakeLearningStatisticsRepository(
            attempts = listOf(
                attempt(
                    id = "song-1-attempt",
                    songId = "song-1",
                    difficulty = Difficulty.MEDIUM,
                    hits = 4,
                    misses = 1,
                    activeDurationMs = 1_500L,
                    status = LessonAttemptStatus.COMPLETED
                ),
                attempt(
                    id = "song-1-abandoned",
                    songId = "song-1",
                    difficulty = Difficulty.MEDIUM,
                    hits = 2,
                    misses = 0,
                    activeDurationMs = 500L,
                    status = LessonAttemptStatus.ABANDONED
                ),
                attempt(
                    id = "song-2-attempt",
                    songId = "song-2",
                    difficulty = Difficulty.HARD,
                    hits = 9,
                    misses = 1,
                    activeDurationMs = 9_000L,
                    status = LessonAttemptStatus.COMPLETED
                )
            )
        )

        val statistics = ObserveSongLearningStatisticsUseCase(repository)("song-1").first()

        assertEquals(1, statistics.completedLessons)
        assertEquals(4, statistics.hits)
        assertEquals(1, statistics.misses)
        assertEquals(1_500L, statistics.activeDurationMs)
        assertEquals(4.0 / 5.0, statistics.accuracy, 0.0001)
    }

    private fun attempt(
        id: String,
        songId: String,
        difficulty: Difficulty,
        hits: Int,
        misses: Int,
        activeDurationMs: Long,
        status: LessonAttemptStatus
    ) = LessonAttempt(
        id = id,
        songId = songId,
        difficulty = difficulty,
        totalSteps = 10,
        hits = hits,
        misses = misses,
        activeDurationMs = activeDurationMs,
        status = status,
        startedAt = 1_000L,
        updatedAt = 2_000L,
        completedAt = if (status == LessonAttemptStatus.COMPLETED) 2_000L else null
    )

    private class FakeLearningStatisticsRepository(
        private val attempts: List<LessonAttempt> = emptyList()
    ) : LearningStatisticsRepository {
        override suspend fun getAttempt(attemptId: String): LessonAttempt? {
            return attempts.firstOrNull { it.id == attemptId }
        }

        override fun observeAttempts(): Flow<List<LessonAttempt>> = flowOf(attempts)

        override fun observeAttemptsForSong(songId: String): Flow<List<LessonAttempt>> {
            return flowOf(attempts.filter { it.songId == songId })
        }

        override suspend fun saveAttempt(attempt: LessonAttempt) = Unit
    }
}
