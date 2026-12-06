package com.example.harpapp.domain.usecase

import com.example.harpapp.domain.model.Difficulty
import com.example.harpapp.domain.model.HarpLayout
import com.example.harpapp.domain.model.Lesson
import com.example.harpapp.domain.model.LessonAttemptStatus
import com.example.harpapp.domain.model.LessonProgress
import com.example.harpapp.domain.model.LessonStatus
import com.example.harpapp.domain.model.LessonStep
import com.example.harpapp.domain.model.StringId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LessonAttemptTrackerTest {

    private val clock = FakeLessonAttemptClock()
    private val tracker = LessonAttemptTracker(
        clock = clock,
        attemptIdGenerator = { "attempt-1" }
    )
    private val lesson = Lesson(
        songId = "song-1",
        title = "Test",
        steps = listOf(
            LessonStep(0, "la", HarpLayout.basePitch(StringId.of(2)!!)),
            LessonStep(1, "la", HarpLayout.basePitch(StringId.of(4)!!))
        )
    )

    @Test
    fun activeDurationExcludesPausedTimeAndCompletionStoresCounters() {
        val started = tracker.start(
            lesson = lesson,
            difficulty = Difficulty.EASY,
            progress = LessonProgress.start(lesson)
        )

        assertEquals(LessonAttemptStatus.IN_PROGRESS, started.status)
        clock.advance(1_000)
        tracker.update(LessonProgress.start(lesson).copy(currentIndex = 1, hits = 1))

        clock.advance(5_000)
        val paused = tracker.update(
            LessonProgress.start(lesson).copy(
                currentIndex = 1,
                hits = 1,
                status = LessonStatus.PAUSED
            )
        )
        assertNotNull(paused)
        assertEquals(6_000L, paused!!.activeDurationMs)
        assertEquals(LessonAttemptStatus.PAUSED, paused.status)

        clock.advance(2_000)
        tracker.update(
            LessonProgress.start(lesson).copy(
                currentIndex = 1,
                hits = 1
            )
        )
        clock.advance(3_000)
        val completed = tracker.update(
            LessonProgress.start(lesson).copy(
                currentIndex = 2,
                hits = 2,
                status = LessonStatus.COMPLETED
            )
        )

        assertNotNull(completed)
        assertEquals(LessonAttemptStatus.COMPLETED, completed!!.status)
        assertEquals(2, completed.hits)
        assertEquals(9_000L, completed.activeDurationMs)
        assertEquals(12_000L, completed.completedAt)
        assertFalse(tracker.hasActiveAttemptFor(lesson.songId))
    }

    @Test
    fun abandoningAttemptMarksItAndAllowsStartingAnotherOne() {
        tracker.start(
            lesson = lesson,
            difficulty = Difficulty.EASY,
            progress = LessonProgress.start(lesson)
        )
        clock.advance(500)

        val abandoned = tracker.abandon(LessonProgress.start(lesson))

        assertNotNull(abandoned)
        assertEquals(LessonAttemptStatus.ABANDONED, abandoned!!.status)
        assertEquals(500L, abandoned.activeDurationMs)
        assertFalse(tracker.hasActiveAttemptFor(lesson.songId))

        val restarted = tracker.start(
            lesson = lesson,
            difficulty = Difficulty.EASY,
            progress = LessonProgress.start(lesson)
        )
        assertEquals(LessonAttemptStatus.IN_PROGRESS, restarted.status)
        assertTrue(tracker.hasActiveAttemptFor(lesson.songId))
    }

    @Test
    fun timingPauseDoesNotCountReferencePlaybackTime() {
        tracker.start(
            lesson = lesson,
            difficulty = Difficulty.EASY,
            progress = LessonProgress.start(lesson)
        )
        clock.advance(1_000)

        tracker.pauseTiming()
        clock.advance(5_000)
        tracker.update(
            LessonProgress.start(lesson).copy(
                currentIndex = 1,
                hits = 1
            )
        )
        tracker.resumeTiming(shouldRun = true)
        clock.advance(3_000)

        val completed = tracker.update(
            LessonProgress.start(lesson).copy(
                currentIndex = 2,
                hits = 2,
                status = LessonStatus.COMPLETED
            )
        )

        assertNotNull(completed)
        assertEquals(4_000L, completed!!.activeDurationMs)
    }

    private class FakeLessonAttemptClock(
        private var wallTimeMs: Long = 1_000L,
        private var elapsedRealtimeMs: Long = 0L
    ) : LessonAttemptClock {
        override fun currentTimeMillis(): Long = wallTimeMs

        override fun elapsedRealtimeMillis(): Long = elapsedRealtimeMs

        fun advance(durationMs: Long) {
            wallTimeMs += durationMs
            elapsedRealtimeMs += durationMs
        }
    }
}
