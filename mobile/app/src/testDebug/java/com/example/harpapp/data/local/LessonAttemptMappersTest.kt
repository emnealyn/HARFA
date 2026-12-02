package com.example.harpapp.data.local

import com.example.harpapp.domain.model.Difficulty
import com.example.harpapp.domain.model.LessonAttempt
import com.example.harpapp.domain.model.LessonAttemptStatus
import org.junit.Assert.assertEquals
import org.junit.Test

class LessonAttemptMappersTest {
    @Test
    fun domainAttemptRoundTripsThroughEntity() {
        val attempt = LessonAttempt(
            id = "attempt-1",
            songId = "song-1",
            difficulty = Difficulty.HARD,
            totalSteps = 12,
            hits = 8,
            misses = 3,
            activeDurationMs = 45_000L,
            status = LessonAttemptStatus.PAUSED,
            startedAt = 1_000L,
            updatedAt = 46_000L
        )

        assertEquals(attempt, attempt.toEntity().toDomain())
    }

    @Test
    fun completedAttemptPreservesCompletionDate() {
        val attempt = LessonAttempt(
            id = "attempt-2",
            songId = "song-2",
            difficulty = Difficulty.EASY,
            totalSteps = 4,
            hits = 4,
            misses = 0,
            activeDurationMs = 12_000L,
            status = LessonAttemptStatus.COMPLETED,
            startedAt = 1_000L,
            updatedAt = 13_000L,
            completedAt = 13_000L
        )

        assertEquals(13_000L, attempt.toEntity().completedAt)
        assertEquals(attempt, attempt.toEntity().toDomain())
    }
}
