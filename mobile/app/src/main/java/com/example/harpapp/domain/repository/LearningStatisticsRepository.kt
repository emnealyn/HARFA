package com.example.harpapp.domain.repository

import com.example.harpapp.domain.model.LessonAttempt
import kotlinx.coroutines.flow.Flow

interface LearningStatisticsRepository {
    suspend fun getAttempt(attemptId: String): LessonAttempt?

    fun observeAttempts(): Flow<List<LessonAttempt>>

    fun observeAttemptsForSong(songId: String): Flow<List<LessonAttempt>>

    suspend fun saveAttempt(attempt: LessonAttempt)
}
