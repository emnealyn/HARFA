package com.example.harpapp.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "lesson_attempts",
    indices = [
        Index(value = ["songId"]),
        Index(value = ["status"])
    ]
)
data class LessonAttemptEntity(
    @PrimaryKey
    val id: String,
    val songId: String,
    val difficulty: String,
    val totalSteps: Int,
    val hits: Int,
    val misses: Int,
    val activeDurationMs: Long,
    val status: String,
    val startedAt: Long,
    val updatedAt: Long,
    val completedAt: Long?
)
