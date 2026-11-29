package com.example.harpapp.domain.model

data class GlobalLearningStatistics(
    val completedLessons: Int = 0,
    val uniqueCompletedSongs: Int = 0,
    val hits: Int = 0,
    val misses: Int = 0,
    val activeDurationMs: Long = 0L,
    val completedLessonTimestamps: Set<Long> = emptySet(),
    val completedSongsByDifficulty: Map<Difficulty, Int> =
        Difficulty.entries.associateWith { 0 }
) {
    val accuracy: Double
        get() = calculateAccuracy(hits, misses)
}

data class SongLearningStatistics(
    val songId: String,
    val completedLessons: Int = 0,
    val hits: Int = 0,
    val misses: Int = 0,
    val activeDurationMs: Long = 0L
) {
    init {
        require(songId.isNotBlank()) { "Identyfikator utworu nie może być pusty" }
    }

    val accuracy: Double
        get() = calculateAccuracy(hits, misses)
}

private fun calculateAccuracy(hits: Int, misses: Int): Double {
    val totalAttempts = hits + misses
    return if (totalAttempts == 0) 0.0 else hits.toDouble() / totalAttempts
}
