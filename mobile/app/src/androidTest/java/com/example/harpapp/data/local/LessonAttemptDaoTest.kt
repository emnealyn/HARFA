package com.example.harpapp.data.local

import android.content.Context
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.harpapp.domain.model.Difficulty
import com.example.harpapp.domain.model.LessonAttempt
import com.example.harpapp.domain.model.LessonAttemptStatus
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LessonAttemptDaoTest {
    private lateinit var database: AppDatabase

    @Before
    fun setUp() {
        val context: Context =
            InstrumentationRegistry.getInstrumentation().targetContext
        database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun savesAndLoadsLessonAttempt() = runBlocking {
        val attempt = LessonAttempt(
            id = "attempt-1",
            songId = "song-1",
            difficulty = Difficulty.MEDIUM,
            totalSteps = 8,
            hits = 5,
            misses = 2,
            activeDurationMs = 30_000L,
            status = LessonAttemptStatus.IN_PROGRESS,
            startedAt = 1_000L,
            updatedAt = 31_000L
        )

        database.lessonAttemptDao().saveAttempt(attempt.toEntity())

        assertEquals(
            attempt,
            database.lessonAttemptDao().getAttempt(attempt.id)?.toDomain()
        )
    }

    @Test
    fun savingSameAttemptIdDoesNotCreateDuplicateHistoryEntries() = runBlocking {
        val attempt = LessonAttempt(
            id = "attempt-1",
            songId = "song-1",
            difficulty = Difficulty.MEDIUM,
            totalSteps = 8,
            hits = 5,
            misses = 2,
            activeDurationMs = 30_000L,
            status = LessonAttemptStatus.COMPLETED,
            startedAt = 1_000L,
            updatedAt = 31_000L,
            completedAt = 31_000L
        )

        database.lessonAttemptDao().saveAttempt(attempt.toEntity())
        database.lessonAttemptDao().saveAttempt(attempt.toEntity())

        val savedAttempts = database.lessonAttemptDao().observeAttempts().first()

        assertEquals(1, savedAttempts.size)
        assertEquals(attempt, savedAttempts.single().toDomain())
    }
}
