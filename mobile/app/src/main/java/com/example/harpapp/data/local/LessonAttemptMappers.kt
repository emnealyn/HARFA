package com.example.harpapp.data.local

import com.example.harpapp.domain.model.Difficulty
import com.example.harpapp.domain.model.LessonAttempt
import com.example.harpapp.domain.model.LessonAttemptStatus

fun LessonAttemptEntity.toDomain(): LessonAttempt {
    return LessonAttempt(
        id = id,
        songId = songId,
        difficulty = Difficulty.valueOf(difficulty),
        totalSteps = totalSteps,
        hits = hits,
        misses = misses,
        activeDurationMs = activeDurationMs,
        status = LessonAttemptStatus.valueOf(status),
        startedAt = startedAt,
        updatedAt = updatedAt,
        completedAt = completedAt
    )
}

fun LessonAttempt.toEntity(): LessonAttemptEntity {
    return LessonAttemptEntity(
        id = id,
        songId = songId,
        difficulty = difficulty.name,
        totalSteps = totalSteps,
        hits = hits,
        misses = misses,
        activeDurationMs = activeDurationMs,
        status = status.name,
        startedAt = startedAt,
        updatedAt = updatedAt,
        completedAt = completedAt
    )
}
