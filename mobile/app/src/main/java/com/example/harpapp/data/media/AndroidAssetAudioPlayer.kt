package com.example.harpapp.data.media

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.example.harpapp.domain.model.AudioPlaybackError
import com.example.harpapp.domain.model.AudioPlaybackProgress
import com.example.harpapp.domain.model.AudioPlaybackState
import com.example.harpapp.domain.repository.AudioPlayer
import java.io.FileNotFoundException
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class AndroidAssetAudioPlayer(context: Context) : AudioPlayer {
    private data class Track(val songId: String, val assetPath: String)

    private enum class Stage { OPEN, PREPARE, FOCUS, PLAY, PAUSE, SEEK, PROGRESS }

    private val appContext = context.applicationContext
    private val audioManager = requireNotNull(appContext.getSystemService(AudioManager::class.java))
    private val preparationScope = CoroutineScope(Dispatchers.Main.immediate)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val progressTicker = PlaybackProgressTicker(
        scheduler = HandlerProgressPollingScheduler(mainHandler),
        onTick = ::updateCurrentPlaybackProgress,
        intervalMs = PROGRESS_UPDATE_INTERVAL_MS
    )
    private val audioFocusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build()
        )
        .setOnAudioFocusChangeListener(::handleAudioFocusChange, mainHandler)
        .setWillPauseWhenDucked(true)
        .build()

    private val _playbackState = MutableStateFlow<AudioPlaybackState>(AudioPlaybackState.Idle)
    override val playbackState: StateFlow<AudioPlaybackState> = _playbackState.asStateFlow()

    private val _playbackProgress = MutableStateFlow(AudioPlaybackProgress.EMPTY)
    override val playbackProgress: StateFlow<AudioPlaybackProgress> = _playbackProgress.asStateFlow()

    private var preparationJob: Job? = null
    private var mediaPlayer: MediaPlayer? = null
    private var currentTrack: Track? = null
    private var completionCallback: (() -> Unit)? = null
    private var seekPending = false
    private var shouldResumeAfterFocusGain = false
    private var audioFocusHeld = false

    override fun toggle(songId: String, assetPath: String, onCompleted: () -> Unit): Boolean {
        val requestedTrack = Track(songId, assetPath)
        val track = currentTrack
        if (track != null && track == requestedTrack) {
            completionCallback = onCompleted
            when (playbackState.value) {
                is AudioPlaybackState.Playing -> {
                    val player = mediaPlayer ?: return false
                    pause(player, track)
                    return false
                }
                is AudioPlaybackState.Preparing -> {
                    release()
                    return false
                }
                is AudioPlaybackState.Paused -> {
                    val player = mediaPlayer ?: return false
                    return startPrepared(player, track)
                }
                AudioPlaybackState.Idle, is AudioPlaybackState.Error -> Unit
            }
        }

        resetPlayer()
        currentTrack = requestedTrack
        completionCallback = onCompleted
        _playbackState.value = AudioPlaybackState.Preparing(assetPath)
        preparationJob = preparationScope.launch {
            val validationError = withContext(Dispatchers.IO) { validateAsset(assetPath) }
            if (currentTrack !== requestedTrack) return@launch
            if (validationError == null) {
                prepare(requestedTrack)
            } else {
                val stage = if (validationError == AudioPlaybackError.INVALID_MIDI) Stage.PREPARE else Stage.OPEN
                fail(requestedTrack, stage, validationError)
            }
        }
        return true
    }

    override fun release() {
        resetPlayer()
        _playbackState.value = AudioPlaybackState.Idle
    }

    override fun seekTo(positionMs: Long): Boolean {
        val player = mediaPlayer ?: return false
        val track = currentTrack ?: return false
        if (playbackState.value !is AudioPlaybackState.Playing && playbackState.value !is AudioPlaybackState.Paused) {
            return false
        }

        val progress = _playbackProgress.value
        val targetPositionMs = positionMs.coerceIn(0L, progress.durationMs)
        return try {
            seekPending = true
            player.seekTo(targetPositionMs.toInt())
            _playbackProgress.value = progress.copy(positionMs = targetPositionMs)
            true
        } catch (_: RuntimeException) {
            fail(track, Stage.SEEK, AudioPlaybackError.SEEK_FAILED)
            false
        }
    }

    private fun validateAsset(assetPath: String): AudioPlaybackError? = try {
        appContext.assets.open(assetPath).use { input ->
            if (hasValidMidiFileStructure(input)) null else AudioPlaybackError.INVALID_MIDI
        }
    } catch (_: FileNotFoundException) {
        AudioPlaybackError.MISSING_FILE
    } catch (_: IOException) {
        AudioPlaybackError.READ_FAILED
    } catch (_: SecurityException) {
        AudioPlaybackError.READ_FAILED
    }

    private fun prepare(track: Track) {
        try {
            appContext.assets.openFd(track.assetPath).use { descriptor ->
                val player = MediaPlayer().also { mediaPlayer = it }
                player.setOnPreparedListener { handlePrepared(it, track) }
                player.setOnCompletionListener { handleCompletion(it, track) }
                player.setOnSeekCompleteListener { if (mediaPlayer === it) seekPending = false }
                player.setOnErrorListener { failedPlayer, what, extra ->
                    if (mediaPlayer === failedPlayer) handlePlatformError(track, what, extra)
                    true
                }
                try {
                    player.setDataSource(descriptor.fileDescriptor, descriptor.startOffset, descriptor.length)
                } catch (_: IOException) {
                    // The resource was readable but the decoder could not open it.
                    fail(track, Stage.PREPARE, AudioPlaybackError.INVALID_MIDI)
                    return
                }
                player.prepareAsync()
            }
        } catch (_: IOException) {
            fail(track, Stage.OPEN, AudioPlaybackError.READ_FAILED)
        } catch (_: RuntimeException) {
            fail(track, Stage.PREPARE, AudioPlaybackError.PREPARE_FAILED)
        }
    }

    private fun handlePrepared(player: MediaPlayer, track: Track) {
        if (mediaPlayer !== player) return

        val duration = try {
            player.duration.toLong()
        } catch (_: RuntimeException) {
            fail(track, Stage.PREPARE, AudioPlaybackError.PREPARE_FAILED)
            return
        }
        if (duration <= 0L) {
            fail(track, Stage.PREPARE, AudioPlaybackError.INVALID_DURATION)
            return
        }
        _playbackProgress.value = AudioPlaybackProgress(durationMs = duration)
        startPrepared(player, track)
    }

    private fun startPrepared(player: MediaPlayer, track: Track): Boolean {
        val focusGranted = try {
            requestAudioFocus()
        } catch (_: RuntimeException) {
            false
        }
        if (!focusGranted) {
            fail(track, Stage.FOCUS, AudioPlaybackError.AUDIO_FOCUS_DENIED)
            return false
        }

        return try {
            player.start()
            shouldResumeAfterFocusGain = false
            _playbackState.value = AudioPlaybackState.Playing(track.assetPath)
            progressTicker.start()
            true
        } catch (_: RuntimeException) {
            fail(track, Stage.PLAY, AudioPlaybackError.PLAYBACK_FAILED)
            false
        }
    }

    private fun pause(player: MediaPlayer, track: Track, resumeOnFocusGain: Boolean = false) {
        try {
            player.pause()
            progressTicker.stop()
            shouldResumeAfterFocusGain = resumeOnFocusGain
            if (!resumeOnFocusGain) abandonAudioFocus()
            if (!seekPending) updatePlaybackPosition(player)
            _playbackState.value = AudioPlaybackState.Paused(track.assetPath)
        } catch (_: RuntimeException) {
            fail(track, Stage.PAUSE, AudioPlaybackError.PLAYBACK_FAILED)
        }
    }

    private fun handleCompletion(player: MediaPlayer, track: Track) {
        if (mediaPlayer !== player) return

        progressTicker.stop()
        shouldResumeAfterFocusGain = false
        abandonAudioFocus()
        if (seekTo(0L)) {
            _playbackState.value = AudioPlaybackState.Paused(track.assetPath)
            completionCallback?.invoke()
        }
    }

    private fun handlePlatformError(track: Track, what: Int, extra: Int) {
        val stage = when {
            playbackState.value is AudioPlaybackState.Preparing -> Stage.PREPARE
            seekPending -> Stage.SEEK
            else -> Stage.PLAY
        }
        val reason = when {
            isFormatError(what) || isFormatError(extra) -> AudioPlaybackError.INVALID_MIDI
            stage == Stage.PREPARE -> AudioPlaybackError.PREPARE_FAILED
            stage == Stage.SEEK -> AudioPlaybackError.SEEK_FAILED
            else -> AudioPlaybackError.PLAYBACK_FAILED
        }
        fail(track, stage, reason, what, extra)
    }

    private fun isFormatError(code: Int): Boolean =
        code == MediaPlayer.MEDIA_ERROR_MALFORMED || code == MediaPlayer.MEDIA_ERROR_UNSUPPORTED

    private fun fail(
        track: Track,
        stage: Stage,
        reason: AudioPlaybackError,
        what: Int? = null,
        extra: Int? = null
    ) {
        if (currentTrack !== track) return
        Log.e(TAG, buildString {
            append("event=midi_playback_failed stage=${stage.name.lowercase()} reason=${reason.name.lowercase()}")
            track.songId.takeIf(SAFE_SONG_ID::matches)?.let { append(" song_id=$it") }
            what?.let { append(" what=$it") }
            extra?.let { append(" extra=$it") }
        })
        resetPlayer()
        _playbackState.value = AudioPlaybackState.Error(reason)
    }

    private fun resetPlayer() {
        preparationJob?.cancel()
        preparationJob = null
        progressTicker.stop()
        seekPending = false
        shouldResumeAfterFocusGain = false
        completionCallback = null

        val player = mediaPlayer
        mediaPlayer = null
        currentTrack = null
        abandonAudioFocus()
        player?.release()
        _playbackProgress.value = AudioPlaybackProgress.EMPTY
    }

    private fun updatePlaybackPosition(player: MediaPlayer) {
        val progress = _playbackProgress.value
        _playbackProgress.value = progress.copy(
            positionMs = player.currentPosition.toLong().coerceIn(0L, progress.durationMs)
        )
    }

    private fun updateCurrentPlaybackProgress() {
        if (seekPending || playbackState.value !is AudioPlaybackState.Playing) return
        val player = mediaPlayer ?: return
        val track = currentTrack ?: return
        try {
            updatePlaybackPosition(player)
        } catch (_: RuntimeException) {
            fail(track, Stage.PROGRESS, AudioPlaybackError.PLAYBACK_FAILED)
        }
    }

    private fun handleAudioFocusChange(focusChange: Int) {
        if (!audioFocusHeld) return
        val player = mediaPlayer ?: return
        val track = currentTrack ?: return
        when (focusChange) {
            AudioManager.AUDIOFOCUS_GAIN -> {
                if (shouldResumeAfterFocusGain && playbackState.value is AudioPlaybackState.Paused) {
                    startPrepared(player, track)
                }
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                if (playbackState.value is AudioPlaybackState.Playing) pause(player, track, resumeOnFocusGain = true)
            }
            AudioManager.AUDIOFOCUS_LOSS -> release()
        }
    }

    private fun requestAudioFocus(): Boolean {
        if (!audioFocusHeld) {
            audioFocusHeld = audioManager.requestAudioFocus(audioFocusRequest) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        }
        return audioFocusHeld
    }

    private fun abandonAudioFocus() {
        if (!audioFocusHeld) return
        audioFocusHeld = false
        audioManager.abandonAudioFocusRequest(audioFocusRequest)
    }

    private companion object {
        const val TAG = "HarfaAudio"
        const val PROGRESS_UPDATE_INTERVAL_MS = 100L
        val SAFE_SONG_ID = Regex("[a-zA-Z0-9_-]{1,64}")
    }
}
