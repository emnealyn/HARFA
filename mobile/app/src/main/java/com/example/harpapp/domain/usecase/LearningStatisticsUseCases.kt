package com.example.harpapp.domain.usecase

import com.example.harpapp.domain.model.LessonAttempt
import com.example.harpapp.domain.repository.LearningStatisticsRepository
import kotlinx.coroutines.flow.Flow

class GetLessonAttemptUseCase(
    private val repository: LearningStatisticsRepository
) {
    suspend operator fun invoke(attemptId: String): LessonAttempt? {
        return repository.getAttempt(attemptId)
    }
}

class ObserveLessonAttemptsUseCase(
    private val repository: LearningStatisticsRepository
) {
    operator fun invoke(): Flow<List<LessonAttempt>> {
        return repository.observeAttempts()
    }
}

class ObserveSongLessonAttemptsUseCase(
    private val repository: LearningStatisticsRepository
) {
    operator fun invoke(songId: String): Flow<List<LessonAttempt>> {
        return repository.observeAttemptsForSong(songId)
    }
}

class SaveLessonAttemptUseCase(
    private val repository: LearningStatisticsRepository
) {
    suspend operator fun invoke(attempt: LessonAttempt) {
        repository.saveAttempt(attempt)
    }
}
