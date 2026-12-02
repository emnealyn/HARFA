package com.example.harpapp.domain.model

enum class LessonAttemptStatus {
    IN_PROGRESS,
    PAUSED,
    COMPLETED,
    ABANDONED
}

data class LessonAttempt(
    val id: String,
    val songId: String,
    val difficulty: Difficulty,
    val totalSteps: Int,
    val hits: Int,
    val misses: Int,
    val activeDurationMs: Long,
    val status: LessonAttemptStatus,
    val startedAt: Long,
    val updatedAt: Long,
    val completedAt: Long? = null
) {
    init {
        require(id.isNotBlank()) { "Identyfikator próby nie może być pusty" }
        require(songId.isNotBlank()) { "Identyfikator utworu nie może być pusty" }
        require(totalSteps > 0) { "Próba musi zawierać co najmniej jeden krok" }
        require(hits >= 0) { "Liczba trafień nie może być ujemna" }
        require(misses >= 0) { "Liczba pomyłek nie może być ujemna" }
        require(activeDurationMs >= 0) { "Czas nauki nie może być ujemny" }
        require(
            (status == LessonAttemptStatus.COMPLETED) == (completedAt != null)
        ) {
            "Data ukończenia musi odpowiadać statusowi próby"
        }
    }
}
