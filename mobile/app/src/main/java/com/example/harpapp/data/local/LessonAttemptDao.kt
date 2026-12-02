package com.example.harpapp.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface LessonAttemptDao {
    @Query("SELECT * FROM lesson_attempts WHERE id = :attemptId LIMIT 1")
    suspend fun getAttempt(attemptId: String): LessonAttemptEntity?

    @Query("SELECT * FROM lesson_attempts ORDER BY startedAt DESC")
    fun observeAttempts(): Flow<List<LessonAttemptEntity>>

    @Query(
        "SELECT * FROM lesson_attempts WHERE songId = :songId ORDER BY startedAt DESC"
    )
    fun observeAttemptsForSong(songId: String): Flow<List<LessonAttemptEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveAttempt(attempt: LessonAttemptEntity)
}
