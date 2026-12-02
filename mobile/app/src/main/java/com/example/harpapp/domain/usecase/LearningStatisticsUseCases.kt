package com.example.harpapp.domain.usecase

import com.example.harpapp.domain.model.Difficulty
import com.example.harpapp.domain.model.GlobalLearningStatistics
import com.example.harpapp.domain.model.LessonAttempt
import com.example.harpapp.domain.model.LessonAttemptStatus
import com.example.harpapp.domain.model.SongLearningStatistics
import com.example.harpapp.domain.repository.LearningStatisticsRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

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

class ObserveGlobalLearningStatisticsUseCase(
    private val repository: LearningStatisticsRepository
) {
    operator fun invoke(): Flow<GlobalLearningStatistics> {
        return repository.observeAttempts().map { attempts ->
            attempts.toGlobalLearningStatistics()
        }
    }
}

class ObserveSongLearningStatisticsUseCase(
    private val repository: LearningStatisticsRepository
) {
    operator fun invoke(songId: String): Flow<SongLearningStatistics> {
        return repository.observeAttemptsForSong(songId).map { attempts ->
            attempts.toSongLearningStatistics(songId)
        }
    }
}

class SaveLessonAttemptUseCase(
    private val repository: LearningStatisticsRepository
) {
    suspend operator fun invoke(attempt: LessonAttempt) {
        repository.saveAttempt(attempt)
    }
}

private fun List<LessonAttempt>.toGlobalLearningStatistics(): GlobalLearningStatistics {
    val completedAttempts = filter { it.status == LessonAttemptStatus.COMPLETED }
    val completedSongsByDifficulty = Difficulty.entries.associateWith { difficulty ->
        completedAttempts
            .asSequence()
            .filter { it.difficulty == difficulty }
            .map { it.songId }
            .distinct()
            .count()
    }

    return GlobalLearningStatistics(
        completedLessons = completedAttempts.size,
        uniqueCompletedSongs = completedAttempts.map { it.songId }.distinct().count(),
        hits = completedAttempts.sumOf { it.hits },
        misses = completedAttempts.sumOf { it.misses },
        activeDurationMs = completedAttempts.sumOf { it.activeDurationMs },
        completedLessonTimestamps = completedAttempts.mapNotNull { it.completedAt }.toSet(),
        completedSongsByDifficulty = completedSongsByDifficulty
    )
}

private fun List<LessonAttempt>.toSongLearningStatistics(
    songId: String
): SongLearningStatistics {
    val completedAttempts = filter { it.status == LessonAttemptStatus.COMPLETED }

    return SongLearningStatistics(
        songId = songId,
        completedLessons = completedAttempts.size,
        hits = completedAttempts.sumOf { it.hits },
        misses = completedAttempts.sumOf { it.misses },
        activeDurationMs = completedAttempts.sumOf { it.activeDurationMs }
    )
}
