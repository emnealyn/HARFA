package com.example.harpapp.domain.usecase

import com.example.harpapp.domain.model.Difficulty
import com.example.harpapp.domain.model.Lesson
import com.example.harpapp.domain.model.LessonAttempt
import com.example.harpapp.domain.model.LessonAttemptStatus
import com.example.harpapp.domain.model.LessonProgress
import com.example.harpapp.domain.model.LessonStatus
import java.util.UUID

interface LessonAttemptClock {
    fun currentTimeMillis(): Long

    fun elapsedRealtimeMillis(): Long
}

object SystemLessonAttemptClock : LessonAttemptClock {
    override fun currentTimeMillis(): Long = System.currentTimeMillis()

    override fun elapsedRealtimeMillis(): Long = System.nanoTime() / NANOS_PER_MILLISECOND

    private const val NANOS_PER_MILLISECOND = 1_000_000L
}

class LessonAttemptTracker(
    private val clock: LessonAttemptClock = SystemLessonAttemptClock,
    private val attemptIdGenerator: () -> String = { UUID.randomUUID().toString() }
) {
    private data class ActiveAttempt(
        val attempt: LessonAttempt,
        val activeSinceElapsedMs: Long?
    )

    private var activeAttempt: ActiveAttempt? = null
    private var timingPaused = false

    fun hasActiveAttemptFor(songId: String): Boolean {
        return activeAttempt?.attempt?.songId == songId
    }

    fun start(
        lesson: Lesson,
        difficulty: Difficulty,
        progress: LessonProgress
    ): LessonAttempt {
        check(activeAttempt == null) {
            "Nie można rozpocząć nowej próby przed zamknięciem poprzedniej"
        }
        require(progress.lesson.songId == lesson.songId) {
            "Postęp musi dotyczyć rozpoczynanej lekcji"
        }

        val now = clock.currentTimeMillis()
        val attempt = LessonAttempt(
            id = attemptIdGenerator(),
            songId = lesson.songId,
            difficulty = difficulty,
            totalSteps = lesson.steps.size,
            hits = progress.hits,
            misses = progress.misses,
            activeDurationMs = 0L,
            status = progress.status.toAttemptStatus(),
            startedAt = now,
            updatedAt = now,
            completedAt = now.takeIf { progress.isCompleted }
        )
        timingPaused = false
        activeAttempt = attempt.asActiveAttempt()
        return attempt
    }

    fun pauseTiming(): LessonAttempt? {
        val current = activeAttempt ?: return null
        if (timingPaused) return null

        val paused = snapshot(current)
        timingPaused = true
        activeAttempt = ActiveAttempt(paused, activeSinceElapsedMs = null)
        return paused
    }

    fun resumeTiming(shouldRun: Boolean): LessonAttempt? {
        val current = activeAttempt ?: return null
        if (!timingPaused) return null

        timingPaused = false
        val resumed = current.attempt.copy(updatedAt = clock.currentTimeMillis())
        activeAttempt = ActiveAttempt(
            attempt = resumed,
            activeSinceElapsedMs = clock.elapsedRealtimeMillis().takeIf {
                shouldRun && resumed.status == LessonAttemptStatus.IN_PROGRESS
            }
        )
        return resumed
    }

    fun update(progress: LessonProgress): LessonAttempt? {
        val current = activeAttempt ?: return null
        if (current.attempt.songId != progress.lesson.songId) return null

        val nowWallClock = clock.currentTimeMillis()
        val nowElapsed = clock.elapsedRealtimeMillis()
        val activeDuration = current.attempt.activeDurationMs +
            current.activeSinceElapsedMs
                ?.let { (nowElapsed - it).coerceAtLeast(0L) }
                .orZero()
        val status = progress.status.toAttemptStatus()
        val updated = current.attempt.copy(
            hits = progress.hits,
            misses = progress.misses,
            activeDurationMs = activeDuration,
            status = status,
            updatedAt = nowWallClock,
            completedAt = nowWallClock.takeIf { progress.isCompleted }
                ?: current.attempt.completedAt.takeIf { status == LessonAttemptStatus.COMPLETED }
        )

        activeAttempt = updated.asActiveAttempt(nowElapsed)
        if (updated.status == LessonAttemptStatus.COMPLETED) {
            timingPaused = false
        }
        return updated
    }

    fun abandon(progress: LessonProgress? = null): LessonAttempt? {
        val current = activeAttempt ?: return null
        val snapshot = if (progress != null) {
            update(progress) ?: snapshot(current)
        } else {
            snapshot(current)
        }

        if (snapshot.status == LessonAttemptStatus.COMPLETED) {
            activeAttempt = null
            timingPaused = false
            return snapshot
        }

        val abandoned = snapshot.copy(
            status = LessonAttemptStatus.ABANDONED,
            updatedAt = clock.currentTimeMillis(),
            completedAt = null
        )
        activeAttempt = null
        timingPaused = false
        return abandoned
    }

    private fun snapshot(active: ActiveAttempt): LessonAttempt {
        val nowElapsed = clock.elapsedRealtimeMillis()
        val activeDuration = active.attempt.activeDurationMs +
            active.activeSinceElapsedMs
                ?.let { (nowElapsed - it).coerceAtLeast(0L) }
                .orZero()
        return active.attempt.copy(
            activeDurationMs = activeDuration,
            updatedAt = clock.currentTimeMillis()
        )
    }

    private fun LessonAttempt.asActiveAttempt(
        nowElapsed: Long = clock.elapsedRealtimeMillis()
    ): ActiveAttempt? {
        return if (status == LessonAttemptStatus.COMPLETED) {
            null
        } else {
            ActiveAttempt(
                attempt = this,
                activeSinceElapsedMs = nowElapsed.takeIf {
                    status == LessonAttemptStatus.IN_PROGRESS && !timingPaused
                }
            )
        }
    }

    private fun LessonStatus.toAttemptStatus(): LessonAttemptStatus {
        return when (this) {
            LessonStatus.IN_PROGRESS -> LessonAttemptStatus.IN_PROGRESS
            LessonStatus.PAUSED -> LessonAttemptStatus.PAUSED
            LessonStatus.COMPLETED -> LessonAttemptStatus.COMPLETED
        }
    }

    private fun Long?.orZero(): Long = this ?: 0L
}
