package com.example.harpapp.data.repository

import com.example.harpapp.data.local.LessonAttemptDao
import com.example.harpapp.data.local.toDomain
import com.example.harpapp.data.local.toEntity
import com.example.harpapp.domain.model.LessonAttempt
import com.example.harpapp.domain.repository.LearningStatisticsRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class LearningStatisticsRepositoryImpl(
    private val lessonAttemptDao: LessonAttemptDao
) : LearningStatisticsRepository {
    override suspend fun getAttempt(attemptId: String): LessonAttempt? {
        return lessonAttemptDao.getAttempt(attemptId)?.toDomain()
    }

    override fun observeAttempts(): Flow<List<LessonAttempt>> {
        return lessonAttemptDao.observeAttempts().map { attempts ->
            attempts.map { it.toDomain() }
        }
    }

    override fun observeAttemptsForSong(songId: String): Flow<List<LessonAttempt>> {
        return lessonAttemptDao.observeAttemptsForSong(songId).map { attempts ->
            attempts.map { it.toDomain() }
        }
    }

    override suspend fun saveAttempt(attempt: LessonAttempt) {
        lessonAttemptDao.saveAttempt(attempt.toEntity())
    }
}
