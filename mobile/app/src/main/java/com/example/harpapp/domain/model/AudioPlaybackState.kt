package com.example.harpapp.domain.model

sealed interface AudioPlaybackState {
    data object Idle : AudioPlaybackState

    data class Preparing(
        val assetPath: String
    ) : AudioPlaybackState

    data class Playing(
        val assetPath: String
    ) : AudioPlaybackState

    data class Paused(
        val assetPath: String
    ) : AudioPlaybackState

    data class Error(val reason: AudioPlaybackError) : AudioPlaybackState
}

enum class AudioPlaybackError {
    MISSING_FILE,
    READ_FAILED,
    INVALID_MIDI,
    INVALID_DURATION,
    PREPARE_FAILED,
    AUDIO_FOCUS_DENIED,
    PLAYBACK_FAILED,
    SEEK_FAILED
}
