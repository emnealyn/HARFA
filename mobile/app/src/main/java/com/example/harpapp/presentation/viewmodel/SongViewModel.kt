package com.example.harpapp.presentation.viewmodel

import android.util.Log
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.harpapp.device.bluetooth.BleDiagnostics
import com.example.harpapp.domain.model.AudioPlaybackProgress
import com.example.harpapp.domain.model.AudioPlaybackState
import com.example.harpapp.domain.model.AudioPlaybackError
import com.example.harpapp.domain.model.CatalogIssue
import com.example.harpapp.domain.model.CatalogErrorCode
import com.example.harpapp.domain.model.CatalogLoadException
import com.example.harpapp.domain.model.ConnectionState
import com.example.harpapp.domain.model.InstrumentEvent
import com.example.harpapp.domain.model.InstrumentState
import com.example.harpapp.domain.model.Lesson
import com.example.harpapp.domain.model.LessonAttempt
import com.example.harpapp.domain.model.LessonProgress
import com.example.harpapp.domain.model.LessonStatus
import com.example.harpapp.domain.model.LessonValidation
import com.example.harpapp.domain.model.NoteEvent
import com.example.harpapp.domain.model.Pitch
import com.example.harpapp.domain.model.Song
import com.example.harpapp.domain.model.StepOutcome
import com.example.harpapp.domain.model.Tuning
import com.example.harpapp.domain.model.TuningAnalysis
import com.example.harpapp.domain.repository.AudioPlayer
import com.example.harpapp.domain.repository.InstrumentRepository
import com.example.harpapp.domain.usecase.AnalyzeTuningUseCase
import com.example.harpapp.domain.usecase.DeleteSongProgressUseCase
import com.example.harpapp.domain.usecase.GetSongProgressUseCase
import com.example.harpapp.domain.usecase.GetSongTuningUseCase
import com.example.harpapp.domain.usecase.GetSongUseCase
import com.example.harpapp.domain.usecase.InstrumentLessonController
import com.example.harpapp.domain.usecase.LessonAttemptClock
import com.example.harpapp.domain.usecase.LessonAttemptTracker
import com.example.harpapp.domain.usecase.LessonCommandFailure
import com.example.harpapp.domain.usecase.PrepareLessonUseCase
import com.example.harpapp.domain.usecase.SaveLessonAttemptUseCase
import com.example.harpapp.domain.usecase.SaveSongProgressUseCase
import com.example.harpapp.domain.usecase.SystemLessonAttemptClock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch

sealed interface SongUiState {
    data object Loading : SongUiState
    data class Ready(val song: Song) : SongUiState
    data object NotFound : SongUiState
    data class Error(val cause: Throwable) : SongUiState
}

data class StepTuningHint(
    val pitch: Pitch,
    val analysis: TuningAnalysis
)

enum class LessonPauseError { COMMAND, INSTRUMENT }

class SongViewModel(
    private val getSongUseCase: GetSongUseCase,
    private val prepareLessonUseCase: PrepareLessonUseCase,
    private val getSongProgressUseCase: GetSongProgressUseCase,
    private val deleteSongProgressUseCase: DeleteSongProgressUseCase,
    private val saveSongProgressUseCase: SaveSongProgressUseCase,
    private val audioPlayer: AudioPlayer,
    private val instrumentRepository: InstrumentRepository,
    private val getSongTuningUseCase: GetSongTuningUseCase,
    private val analyzeTuningUseCase: AnalyzeTuningUseCase,
    private val saveLessonAttemptUseCase: SaveLessonAttemptUseCase,
    lessonAttemptClock: LessonAttemptClock = SystemLessonAttemptClock,
    private val logDataFailure: (String) -> Unit = { Log.e(TAG, it) },
    private val logLessonCommandFailure: (LessonCommandFailure) -> Unit = BleDiagnostics()::recordLessonCommandFailure
) : ViewModel() {

    private val _uiState = mutableStateOf<SongUiState>(SongUiState.Loading)
    val uiState: State<SongUiState> = _uiState

    private val lessonController =
        InstrumentLessonController.Factory(instrumentRepository)
            .create(viewModelScope, ::handleLessonCommandFailure)
    val song: State<Song?> = derivedStateOf {
        (_uiState.value as? SongUiState.Ready)?.song
    }

    private val _audioPlaybackState = mutableStateOf<AudioPlaybackState>(
        AudioPlaybackState.Idle
    )
    val audioPlaybackState: State<AudioPlaybackState> = _audioPlaybackState
    private val _audioPlaybackProgress = mutableStateOf(AudioPlaybackProgress.EMPTY)
    val audioPlaybackProgress: State<AudioPlaybackProgress> = _audioPlaybackProgress
    val isPlaying: State<Boolean> = derivedStateOf {
        _audioPlaybackState.value is AudioPlaybackState.Playing
    }
    val isPreparingAudio: State<Boolean> = derivedStateOf {
        _audioPlaybackState.value is AudioPlaybackState.Preparing
    }
    val audioPlaybackError: State<AudioPlaybackError?> = derivedStateOf {
        (_audioPlaybackState.value as? AudioPlaybackState.Error)?.reason
    }

    private val _progress = mutableStateOf<LessonProgress?>(null)
    val progress: State<LessonProgress?> = _progress
    private val _resumableProgress = mutableStateOf<LessonProgress?>(null)
    val canResumeLearning: State<Boolean> = derivedStateOf {
        _resumableProgress.value != null
    }
    private val _showResumeChoices = mutableStateOf(false)
    val showResumeChoices: State<Boolean> = _showResumeChoices

    private val _lessonIssues = mutableStateOf<List<CatalogIssue>>(emptyList())
    val lessonIssues: State<List<CatalogIssue>> = _lessonIssues

    private val _pausedByUser = mutableStateOf(false)
    private val _lessonPauseError = mutableStateOf<LessonPauseError?>(null)
    private var connectionPausedSongId: String? = null
    private val _lessonFeedbackErrors = Channel<Unit>(Channel.CONFLATED)
    val lessonFeedbackErrors = _lessonFeedbackErrors.receiveAsFlow()
    private val _lessonWriteErrors = Channel<LessonWriteNotice>(Channel.BUFFERED)
    val lessonWriteErrors = _lessonWriteErrors.receiveAsFlow()
    private val lessonWrites = LessonWrites(viewModelScope, logDataFailure) { _lessonWriteErrors.trySend(it) }

    private var lastConnectionState: ConnectionState = ConnectionState.DISCONNECTED

    val isLearningMode: State<Boolean> = derivedStateOf { _progress.value != null }
    val currentNoteIndex: State<Int> = derivedStateOf { _progress.value?.currentIndex ?: 0 }
    val learningComplete: State<Boolean> = derivedStateOf { _progress.value?.isCompleted == true }

    val isLessonPaused: State<Boolean> =
        derivedStateOf { _progress.value?.status == LessonStatus.PAUSED }

    val isPausedByConnection: State<Boolean> = derivedStateOf {
        _progress.value?.status == LessonStatus.PAUSED &&
            !_pausedByUser.value && _lessonPauseError.value == null
    }

    val lessonPauseError: State<LessonPauseError?> = derivedStateOf {
        _lessonPauseError.value.takeIf { _progress.value?.status == LessonStatus.PAUSED }
    }

    val canToggleLessonPause: State<Boolean> = derivedStateOf {
        when (_progress.value?.status) {
            LessonStatus.IN_PROGRESS -> true
            LessonStatus.PAUSED -> if (_lessonPauseError.value != null) _isConnected.value else _pausedByUser.value
            LessonStatus.COMPLETED, null -> false
        }
    }

    private data class PendingStart(
        val lesson: Lesson,
        val analysis: TuningAnalysis,
        val resumeSavedProgress: Boolean
    )

    private val _isConnected = mutableStateOf(false)
    private val _instrumentState = mutableStateOf(InstrumentState.DEFAULT)
    private val _configurationKnown = mutableStateOf(false)
    private val _suggestedTuning = mutableStateOf<Tuning?>(null)
    val songTuning: State<Tuning?> = _suggestedTuning
    private val _tuningCatalogError = mutableStateOf<CatalogErrorCode?>(null)
    val tuningCatalogError: State<CatalogErrorCode?> = _tuningCatalogError
    private val _pendingStart = mutableStateOf<PendingStart?>(null)
    private val lessonAttemptTracker = LessonAttemptTracker(lessonAttemptClock)
    private var loadJob: Job? = null
    private var tuningRetryJob: Job? = null
    private var sessionTransitionJob: Job? = null
    private var sessionSubscriptionsJob: Job? = null
    private var activeSongId: String? = null
    private val _activeLearningSongId = mutableStateOf<String?>(null)

    private val currentSong: Song?
        get() = (_uiState.value as? SongUiState.Ready)?.song

    private val tuningIsKnown: Boolean
        get() = _isConnected.value && _configurationKnown.value

    val tuningWarning: State<TuningAnalysis?> = derivedStateOf {
        val song = currentSong
        if (song == null || !tuningIsKnown) {
            null
        } else {
            analyzeTuningUseCase(song, _instrumentState.value, _suggestedTuning.value)
                .takeUnless { it == TuningAnalysis.Compatible }
        }
    }

    val tuningStartWarning: State<TuningAnalysis?> = derivedStateOf { _pendingStart.value?.analysis }

    val currentStepHint: State<StepTuningHint?> = derivedStateOf {
        val step = _progress.value?.takeUnless { it.isCompleted }?.currentStep
        val state = _instrumentState.value
        if (step == null || !tuningIsKnown || state.stringFor(step.pitch) != null) {
            null
        } else {
            analyzeTuningUseCase(listOf(step.pitch), state, _suggestedTuning.value)
                .takeUnless { it == TuningAnalysis.Compatible }
                ?.let { StepTuningHint(step.pitch, it) }
        }
    }

    private fun startSessionSubscriptions() {
        stopSessionSubscriptions()
        sessionSubscriptionsJob = viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            launch(start = CoroutineStart.UNDISPATCHED) {
                audioPlayer.playbackState.collect { state ->
                    _audioPlaybackState.value = state
                    val attempt = when (state) {
                        is AudioPlaybackState.Preparing,
                        is AudioPlaybackState.Playing ->
                            lessonAttemptTracker.pauseTiming()
                        AudioPlaybackState.Idle,
                        is AudioPlaybackState.Paused,
                        is AudioPlaybackState.Error ->
                            lessonAttemptTracker.resumeTiming(
                                shouldRun = _progress.value?.status == LessonStatus.IN_PROGRESS &&
                                    lastConnectionState == ConnectionState.CONNECTED
                            )
                    }
                    attempt?.let(::persistLessonAttempt)
                }
            }
            launch(start = CoroutineStart.UNDISPATCHED) {
                audioPlayer.playbackProgress.collect { progress ->
                    _audioPlaybackProgress.value = progress
                }
            }
            launch(start = CoroutineStart.UNDISPATCHED) {
                instrumentRepository.instrumentState.collect { _instrumentState.value = it }
            }
            launch(start = CoroutineStart.UNDISPATCHED) {
                instrumentRepository.configurationKnown.collect { _configurationKnown.value = it }
            }
            launch(start = CoroutineStart.UNDISPATCHED) {
                instrumentRepository.events.collect { event ->
                    when (event) {
                        is InstrumentEvent.HardwareFault -> handleHardwareFault(event)
                        is NoteEvent -> {
                            val current = _progress.value ?: return@collect
                            val update = current.onNoteEvent(event)
                            if (update.outcome == StepOutcome.IGNORED) return@collect
                            updateProgress(update.progress)
                            recordAttemptProgress(update.progress)
                            lessonController.onUpdate(update)
                        }
                        else -> Unit
                    }
                }
            }
            launch(start = CoroutineStart.UNDISPATCHED) {
                instrumentRepository.connectionState.collect { state ->
                    lastConnectionState = state
                    _isConnected.value = state == ConnectionState.CONNECTED
                    val current = _progress.value ?: return@collect
                    val newProgress = when (state) {
                        ConnectionState.CONNECTED ->
                            if (_pausedByUser.value || _lessonPauseError.value != null || connectionPausedSongId != null) current
                            else {
                                stopReferenceTrack()
                                current.resume().also { lessonController.resume(it) }
                            }
                        ConnectionState.SCANNING,
                        ConnectionState.CONNECTING,
                        ConnectionState.PAIRING,
                        ConnectionState.DISCOVERING_SERVICES,
                        ConnectionState.HANDSHAKING -> current
                        ConnectionState.BLUETOOTH_DISABLED,
                        ConnectionState.PERMISSION_REQUIRED,
                        ConnectionState.DISCONNECTING,
                        ConnectionState.DISCONNECTED,
                        is ConnectionState.ERROR -> current.pause()
                    }
                    if (newProgress != current) {
                        updateProgress(newProgress)
                        recordAttemptProgress(newProgress)
                    }
                }
            }
        }
    }

    private fun stopSessionSubscriptions() {
        sessionSubscriptionsJob?.cancel()
        sessionSubscriptionsJob = null
    }

    private fun ensureSessionSubscriptions() {
        if (sessionSubscriptionsJob?.isActive != true) startSessionSubscriptions()
    }

    private fun updateProgress(newProgress: LessonProgress?) {
        _progress.value = newProgress
        newProgress?.let(::persistProgress)
    }

    private fun handleLessonCommandFailure(failure: LessonCommandFailure) {
        logLessonCommandFailure(failure)
        val current = _progress.value
        if (!failure.blocksLesson || current?.isCompleted == true) {
            _lessonFeedbackErrors.trySend(Unit)
            return
        }
        if (current == null || lastConnectionState != ConnectionState.CONNECTED) return
        if (_lessonPauseError.value == LessonPauseError.INSTRUMENT) return

        pauseForLessonError(current, LessonPauseError.COMMAND)
    }

    private fun handleHardwareFault(event: InstrumentEvent.HardwareFault) {
        val current = _progress.value ?: return
        if (instrumentRepository.currentSession.value != event.session || current.isCompleted) return
        if (_lessonPauseError.value == LessonPauseError.INSTRUMENT) return

        pauseForLessonError(current, LessonPauseError.INSTRUMENT)
        lessonController.pause()
    }

    private fun pauseForLessonError(current: LessonProgress, error: LessonPauseError) {
        _lessonPauseError.value = error
        val paused = current.pause()
        updateProgress(paused)
        recordAttemptProgress(paused)
    }

    private fun persistProgress(progress: LessonProgress) {
        lessonWrites.enqueue(LessonWriteOperation.SAVE_PROGRESS, progress.lesson.songId) {
            saveSongProgressUseCase(progress)
        }
    }

    private fun recordAttemptProgress(progress: LessonProgress) {
        lessonAttemptTracker.update(progress)?.let(::persistLessonAttempt)
    }

    private fun startLessonAttempt(lesson: Lesson, progress: LessonProgress) {
        val difficulty = currentSong?.difficulty ?: return
        lessonAttemptTracker.abandon(_progress.value)?.let(::persistLessonAttempt)
        persistLessonAttempt(lessonAttemptTracker.start(lesson, difficulty, progress))
    }

    private fun persistLessonAttempt(attempt: LessonAttempt) {
        lessonWrites.enqueue(LessonWriteOperation.SAVE_ATTEMPT, attempt.id) {
            saveLessonAttemptUseCase(attempt)
        }
    }

    private fun deleteProgress(songId: String) {
        lessonWrites.enqueue(LessonWriteOperation.DELETE_PROGRESS, songId) {
            deleteSongProgressUseCase(songId)
        }
    }

    fun startSession(songId: String) {
        if (activeSongId == songId) {
            ensureSessionSubscriptions()
            return
        }

        if (activeSongId != null) endSession()

        activeSongId = songId
        startSessionSubscriptions()
        sessionTransitionJob?.cancel()
        sessionTransitionJob = viewModelScope.launch {
            if (activeSongId == songId) {
                loadSong(songId, forceReload = true)
            }
        }
    }

    fun endSession() {
        val hadActiveSession = activeSongId != null || sessionSubscriptionsJob?.isActive == true
        if (!hadActiveSession) return

        activeSongId = null
        sessionTransitionJob?.cancel()
        stopSessionSubscriptions()
        loadJob?.cancel()
        tuningRetryJob?.cancel()
        loadJob = null
        val current = _progress.value
        if (current != null && !current.isCompleted) {
            val pausedByConnection = isPausedByConnection.value
            connectionPausedSongId = if (pausedByConnection) current.lesson.songId else null
            _pausedByUser.value = !pausedByConnection
            val paused = current.pause()
            updateProgress(paused)
            recordAttemptProgress(paused)
            _resumableProgress.value = paused
            _showResumeChoices.value = !pausedByConnection
            _activeLearningSongId.value = paused.lesson.songId
            lessonController.pause()
        } else {
            _pausedByUser.value = false
            if (current?.isCompleted == true) {
                connectionPausedSongId = null
                _activeLearningSongId.value = null
                _resumableProgress.value = null
                _showResumeChoices.value = false
            }
        }
        _lessonIssues.value = emptyList()
        _pendingStart.value = null
        audioPlayer.release()
        _audioPlaybackState.value = AudioPlaybackState.Idle
        _audioPlaybackProgress.value = AudioPlaybackProgress.EMPTY
    }

    fun loadSong(songId: String) {
        ensureSessionSubscriptions()
        loadSong(songId, forceReload = false)
    }

    private fun loadSong(songId: String, forceReload: Boolean) {
        if (!forceReload && (uiState.value as? SongUiState.Ready)?.song?.id == songId) return

        val inMemoryProgress = _progress.value?.takeIf {
            _activeLearningSongId.value == songId && it.lesson.songId == songId
        }
        val pauseError = _lessonPauseError.value.takeIf { inMemoryProgress != null }
        loadJob?.cancel()
        tuningRetryJob?.cancel()
        _uiState.value = SongUiState.Loading
        audioPlayer.release()
        clearLessonState()
        _suggestedTuning.value = null
        _tuningCatalogError.value = null

        loadJob = viewModelScope.launch {
            try {
                val song = getSongUseCase(songId)
                if (song == null) {
                    _uiState.value = SongUiState.NotFound
                    return@launch
                }

                loadSongTuning(song)

                val savedProgress = inMemoryProgress ?: getSongProgressUseCase(songId)
                if (
                    savedProgress != null &&
                    !savedProgress.isCompleted &&
                    _activeLearningSongId.value == songId
                ) {
                    val paused = savedProgress.pause()
                    val pausedByConnection = connectionPausedSongId == songId
                    connectionPausedSongId = null
                    _resumableProgress.value = paused
                    _progress.value = paused
                    _pausedByUser.value = !pausedByConnection
                    _lessonPauseError.value = pauseError
                    _showResumeChoices.value = !pausedByConnection && pauseError == null
                    if (pausedByConnection && lastConnectionState == ConnectionState.CONNECTED) {
                        resumeAfterReconnect(paused)
                    }
                }

                _uiState.value = SongUiState.Ready(song)
            } catch (exception: CancellationException) {
                throw exception
            } catch (exception: Exception) {
                _uiState.value = SongUiState.Error(exception)
                logDataFailure("event=song_load_failed reason=${exception.safeDataReason()}")
            }
        }
    }

    fun retryTuningCatalog() {
        val song = currentSong ?: return
        if (tuningRetryJob?.isActive == true) return
        tuningRetryJob = viewModelScope.launch { loadSongTuning(song) }
    }

    private suspend fun loadSongTuning(song: Song) {
        try {
            val tuning = getSongTuningUseCase(song)
            _suggestedTuning.value = tuning
            _tuningCatalogError.value = null
        } catch (failure: CatalogLoadException) {
            _suggestedTuning.value = null
            _tuningCatalogError.value = failure.code
        }
    }

    private fun resumeAfterReconnect(progress: LessonProgress) {
        connectionPausedSongId = null
        stopReferenceTrack()
        _resumableProgress.value = null
        val resumed = progress.resume()
        updateProgress(resumed)
        lessonController.resume(resumed)
    }

    fun toggleLearningMode() {
        if (_progress.value != null) {
            stopLearning()
        } else {
            startLearning(resumeSavedProgress = false)
        }
    }

    fun resumeLearning() {
        val current = _progress.value
        if (current != null && _showResumeChoices.value) {
            _showResumeChoices.value = false
            _pausedByUser.value = false
            val resumed = current.resume()
            if (lastConnectionState == ConnectionState.CONNECTED) {
                updateProgress(resumed)
                recordAttemptProgress(resumed)
                lessonController.resume(resumed)
            } else {
                val paused = resumed.pause()
                updateProgress(paused)
                recordAttemptProgress(paused)
            }
        } else if (current == null) {
            startLearning(resumeSavedProgress = true)
        }
    }

    fun restartLearningFromBeginning() {
        if (_progress.value == null) {
            startLearning(resumeSavedProgress = false)
        } else {
            restartLearning()
        }
    }

    private fun startLearning(resumeSavedProgress: Boolean) {
        val song = currentSong ?: return
        when (val validation = prepareLessonUseCase(song)) {
            is LessonValidation.Valid -> {
                _lessonIssues.value = emptyList()
                val warning = tuningWarning.value
                if (warning != null) {
                    _pendingStart.value = PendingStart(
                        lesson = validation.lesson,
                        analysis = warning,
                        resumeSavedProgress = resumeSavedProgress
                    )
                } else {
                    beginLesson(validation.lesson, resumeSavedProgress)
                }
            }
            is LessonValidation.Invalid -> {
                _lessonIssues.value = validation.issues
                _progress.value = null
                _resumableProgress.value = null
            }
        }
    }

    private fun beginLesson(lesson: Lesson, resumeSavedProgress: Boolean) {
        val previousActiveSongId = _activeLearningSongId.value
        if (previousActiveSongId != null && previousActiveSongId != lesson.songId) {
            lessonController.end()
            _activeLearningSongId.value = null
            deleteProgress(previousActiveSongId)
        }

        stopReferenceTrack()
        val restored = _resumableProgress.value
            ?.takeIf {
                resumeSavedProgress &&
                    it.lesson.songId == lesson.songId &&
                    !it.isCompleted
            }
        _resumableProgress.value = null
        _showResumeChoices.value = false
        _pausedByUser.value = false
        _lessonPauseError.value = null
        connectionPausedSongId = null
        _activeLearningSongId.value = lesson.songId
        val progress = restored?.resume() ?: LessonProgress.start(lesson)
        val progressToRecord = if (lastConnectionState == ConnectionState.CONNECTED) {
            progress
        } else {
            progress.pause()
        }
        if (restored != null && lessonAttemptTracker.hasActiveAttemptFor(lesson.songId)) {
            recordAttemptProgress(progressToRecord)
        } else {
            startLessonAttempt(lesson, progressToRecord)
        }
        if (lastConnectionState == ConnectionState.CONNECTED) {
            updateProgress(progress)
            if (restored == null) {
                lessonController.start(progress)
            } else {
                lessonController.resume(progress)
            }
        } else {
            updateProgress(progress.pause())
        }
    }

    fun confirmStartDespiteTuning() {
        val pending = _pendingStart.value ?: return
        _pendingStart.value = null
        beginLesson(
            lesson = pending.lesson,
            resumeSavedProgress = pending.resumeSavedProgress
        )
    }

    fun cancelTuningStart() {
        _pendingStart.value = null
    }

    fun restartLearning() {
        val current = _progress.value ?: return
        beginLesson(current.lesson, resumeSavedProgress = false)
    }

    fun endLearning() {
        val current = _progress.value ?: return
        val songId = current.lesson.songId
        lessonController.end()
        _activeLearningSongId.value = null
        clearLessonState()
        deleteProgress(songId)
    }

    fun toggleLessonPause() {
        val current = _progress.value ?: return
        when (current.status) {
            LessonStatus.IN_PROGRESS -> {
                stopReferenceTrack()
                _pausedByUser.value = true
                val paused = current.pause()
                updateProgress(paused)
                recordAttemptProgress(paused)
                lessonController.pause()
            }
            LessonStatus.PAUSED -> {
                val pauseError = _lessonPauseError.value
                if (pauseError != null) {
                    if (!_isConnected.value) return
                    _lessonPauseError.value = null
                } else if (!_pausedByUser.value) {
                    return
                }
                _pausedByUser.value = false
                stopReferenceTrack()
                if (lastConnectionState == ConnectionState.CONNECTED) {
                    val resumed = current.resume()
                    updateProgress(resumed)
                    recordAttemptProgress(resumed)
                    if (pauseError == LessonPauseError.INSTRUMENT) {
                        lessonController.start(resumed)
                    } else {
                        lessonController.resume(resumed)
                    }
                }
            }
            LessonStatus.COMPLETED -> Unit
        }
    }

    private fun stopLearning() {
        val current = _progress.value
        if (current != null) {
            lessonController.end()
            _resumableProgress.value = current
                .takeUnless { it.isCompleted }
                ?.pause()
            _resumableProgress.value?.let {
                persistProgress(it)
                recordAttemptProgress(it)
            }
            _activeLearningSongId.value = null
            _showResumeChoices.value = false
        }
        clearLessonState(clearResumable = false)
    }

    private fun clearLessonState(clearResumable: Boolean = true) {
        _progress.value = null
        _pausedByUser.value = false
        _lessonPauseError.value = null
        _lessonIssues.value = emptyList()
        _pendingStart.value = null
        _showResumeChoices.value = false
        if (clearResumable) {
            _resumableProgress.value = null
        }
    }

    private fun stopReferenceTrack() {
        audioPlayer.release()
    }

    fun dismissLearningCompleteDialog() {
        stopLearning()
    }

    fun dismissLessonIssues() {
        _lessonIssues.value = emptyList()
    }

    fun togglePlayPause() {
        val song = currentSong ?: return
        val assetPath = song.midiFilePath?.takeIf { it.isNotBlank() } ?: return
        audioPlayer.toggle(song.id, assetPath) {}
    }

    fun seekTo(positionMs: Long): Boolean = audioPlayer.seekTo(positionMs)

    override fun onCleared() {
        endSession()
        sessionTransitionJob?.cancel()
        super.onCleared()
    }

    private companion object {
        const val TAG = "HarfaLesson"
    }
}
