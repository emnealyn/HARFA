package com.example.harpapp.presentation.viewmodel

import com.example.harpapp.device.simulator.FakeInstrumentRepository
import com.example.harpapp.domain.model.Accidental
import com.example.harpapp.domain.model.AudioPlaybackError
import com.example.harpapp.domain.model.AudioPlaybackProgress
import com.example.harpapp.domain.model.AudioPlaybackState
import com.example.harpapp.domain.model.CatalogErrorCode
import com.example.harpapp.domain.model.CatalogKind
import com.example.harpapp.domain.model.CatalogLoadException
import com.example.harpapp.domain.model.ConnectionState
import com.example.harpapp.domain.model.Difficulty
import com.example.harpapp.domain.model.HarpLayout
import com.example.harpapp.domain.model.InstrumentCommand
import com.example.harpapp.domain.model.InstrumentCommand.LessonResult
import com.example.harpapp.domain.model.InstrumentEvent
import com.example.harpapp.domain.model.InstrumentState
import com.example.harpapp.domain.model.LessonAttempt
import com.example.harpapp.domain.model.LessonAttemptStatus
import com.example.harpapp.domain.model.LessonStatus
import com.example.harpapp.domain.model.LyricNote
import com.example.harpapp.domain.model.NoteName
import com.example.harpapp.domain.model.Song
import com.example.harpapp.domain.model.StringId
import com.example.harpapp.domain.model.Tuning
import com.example.harpapp.domain.model.TuningAnalysis
import com.example.harpapp.domain.model.TuningType
import com.example.harpapp.domain.repository.AudioPlayer
import com.example.harpapp.domain.repository.LearningStatisticsRepository
import com.example.harpapp.domain.repository.SongRepository
import com.example.harpapp.domain.repository.TuningRepository
import com.example.harpapp.domain.usecase.AnalyzeTuningUseCase
import com.example.harpapp.domain.usecase.DeleteSongProgressUseCase
import com.example.harpapp.domain.usecase.GetSongProgressUseCase
import com.example.harpapp.domain.usecase.GetSongTuningUseCase
import com.example.harpapp.domain.usecase.GetSongUseCase
import com.example.harpapp.domain.usecase.LessonAttemptClock
import com.example.harpapp.domain.usecase.LessonCommandFailure
import com.example.harpapp.domain.usecase.SaveLessonAttemptUseCase
import com.example.harpapp.domain.usecase.PrepareLessonUseCase
import com.example.harpapp.domain.usecase.SaveSongProgressUseCase
import com.example.harpapp.protocol.v3.StatusCode
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SongViewModelTest {

    private val dispatcher = UnconfinedTestDispatcher()
    private val harp = FakeInstrumentRepository()
    private val tuningRepository = InMemoryTuningRepository()
    private lateinit var songs: Map<String, Song>
    private lateinit var songRepository: InMemorySongRepository
    private lateinit var attemptRepository: InMemoryLearningStatisticsRepository
    private lateinit var attemptClock: FakeLessonAttemptClock
    private lateinit var viewModel: SongViewModel
    private val dataLogs = mutableListOf<String>()
    private val lessonFailures = mutableListOf<LessonCommandFailure>()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        songs = listOf(
            song(LESSON_SONG_ID, noteOn(2), noteOn(4)),
            song(INVALID_SONG_ID, "G4", "H4"),
            song(TUNING_SONG_ID, "F#3", "G3").copy(tuningId = G_MAJOR.id)
        ).associateBy { it.id }
        songRepository = InMemorySongRepository(songs)
        attemptRepository = InMemoryLearningStatisticsRepository()
        attemptClock = FakeLessonAttemptClock()
        SilentAudioPlayer.releaseCalls = 0
        SilentAudioPlayer.toggleCalls = 0
        SilentAudioPlayer.lastSeekPositionMs = null
        SilentAudioPlayer.playbackStateMutable.value = AudioPlaybackState.Idle
        SilentAudioPlayer.playbackProgressMutable.value = AudioPlaybackProgress.EMPTY
        viewModel = SongViewModel(
            getSongUseCase = GetSongUseCase(songRepository),
            prepareLessonUseCase = PrepareLessonUseCase(),
            getSongProgressUseCase = GetSongProgressUseCase(songRepository),
            deleteSongProgressUseCase = DeleteSongProgressUseCase(songRepository),
            saveSongProgressUseCase = SaveSongProgressUseCase(songRepository),
            audioPlayer = SilentAudioPlayer,
            instrumentRepository = harp,
            getSongTuningUseCase = GetSongTuningUseCase(tuningRepository),
            analyzeTuningUseCase = AnalyzeTuningUseCase(),
            saveLessonAttemptUseCase = SaveLessonAttemptUseCase(attemptRepository),
            lessonAttemptClock = attemptClock,
            logDataFailure = { dataLogs += it },
            logLessonCommandFailure = { lessonFailures += it }
        )
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun initialStateIsLoading() {
        assertEquals(SongUiState.Loading, viewModel.uiState.value)
    }

    @Test
    fun loadingExistingSongProducesReadyState() = runTest(dispatcher) {
        viewModel.loadSong(LESSON_SONG_ID)

        val state = viewModel.uiState.value
        assertTrue(state is SongUiState.Ready)
        assertEquals(LESSON_SONG_ID, (state as SongUiState.Ready).song.id)
    }

    @Test
    fun loadingMissingSongProducesNotFoundState() = runTest(dispatcher) {
        viewModel.loadSong("missing-song")

        assertEquals(SongUiState.NotFound, viewModel.uiState.value)
        assertNull(viewModel.song.value)
    }

    @Test
    fun loadingSongWithRepositoryErrorProducesErrorState() = runTest(dispatcher) {
        val failure = IllegalStateException("catalog unavailable")
        songRepository.getSongFailure = failure

        viewModel.loadSong(LESSON_SONG_ID)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertTrue("Unexpected state: $state", state is SongUiState.Error)
        assertEquals(failure, (state as SongUiState.Error).cause)
        assertEquals(listOf("event=song_load_failed reason=unexpected"), dataLogs)
    }

    @Test
    fun audioPlaybackStateIsExposedByViewModel() = runTest(dispatcher) {
        viewModel.loadSong(LESSON_SONG_ID)
        SilentAudioPlayer.playbackStateMutable.value =
            AudioPlaybackState.Playing("midi/test.mid")

        assertTrue(viewModel.isPlaying.value)
        assertFalse(viewModel.isPreparingAudio.value)
        assertNull(viewModel.audioPlaybackError.value)

        val failure = AudioPlaybackError.INVALID_MIDI
        SilentAudioPlayer.playbackStateMutable.value =
            AudioPlaybackState.Error(failure)

        assertFalse(viewModel.isPlaying.value)
        assertFalse(viewModel.isPreparingAudio.value)
        assertEquals(failure, viewModel.audioPlaybackError.value)
    }

    @Test
    fun audioPlaybackProgressIsExposedByViewModel() = runTest(dispatcher) {
        viewModel.loadSong(LESSON_SONG_ID)
        val progress = AudioPlaybackProgress(positionMs = 1_250L, durationMs = 10_000L)

        SilentAudioPlayer.playbackProgressMutable.value = progress

        assertEquals(progress, viewModel.audioPlaybackProgress.value)
    }

    @Test
    fun seekToDelegatesToAudioPlayer() = runTest(dispatcher) {
        viewModel.loadSong(LESSON_SONG_ID)
        val progress = AudioPlaybackProgress(positionMs = 1_250L, durationMs = 10_000L)
        SilentAudioPlayer.playbackProgressMutable.value = progress

        assertTrue(viewModel.seekTo(4_000L))

        assertEquals(4_000L, SilentAudioPlayer.lastSeekPositionMs)
        assertEquals(4_000L, viewModel.audioPlaybackProgress.value.positionMs)
    }

    @Test
    fun endingSongSessionStopsAudioCollectionAndResetsPlaybackState() = runTest(dispatcher) {
        viewModel.loadSong(LESSON_SONG_ID)
        SilentAudioPlayer.playbackStateMutable.value =
            AudioPlaybackState.Playing("midi/test.mid")
        SilentAudioPlayer.playbackProgressMutable.value =
            AudioPlaybackProgress(positionMs = 1_250L, durationMs = 10_000L)

        viewModel.endSession()

        assertEquals(AudioPlaybackState.Idle, viewModel.audioPlaybackState.value)
        assertEquals(AudioPlaybackProgress.EMPTY, viewModel.audioPlaybackProgress.value)

        SilentAudioPlayer.playbackStateMutable.value =
            AudioPlaybackState.Playing("midi/test.mid")
        SilentAudioPlayer.playbackProgressMutable.value =
            AudioPlaybackProgress(positionMs = 4_000L, durationMs = 10_000L)

        assertFalse(viewModel.isPlaying.value)
        assertEquals(AudioPlaybackProgress.EMPTY, viewModel.audioPlaybackProgress.value)
    }

    @Test
    fun startingLessonStopsReferenceTrack() = runTest(dispatcher) {
        harp.reconnect()
        viewModel.loadSong(LESSON_SONG_ID)
        SilentAudioPlayer.playbackStateMutable.value =
            AudioPlaybackState.Playing("midi/test.mid")
        val releaseCallsBeforeStart = SilentAudioPlayer.releaseCalls

        viewModel.toggleLearningMode()

        assertEquals(releaseCallsBeforeStart + 1, SilentAudioPlayer.releaseCalls)
        assertEquals(AudioPlaybackState.Idle, SilentAudioPlayer.playbackStateMutable.value)
    }

    @Test
    fun referenceTrackCanPlayAndSeekDuringLessonWithoutChangingCounters() = runTest(dispatcher) {
        startLessonOnConnectedHarp()

        viewModel.togglePlayPause()
        assertEquals(1, SilentAudioPlayer.toggleCalls)
        assertTrue(viewModel.seekTo(1_000L))

        val progress = viewModel.progress.value
        assertEquals(0, progress?.hits)
        assertEquals(0, progress?.misses)
    }

    @Test
    fun referenceTrackTimeIsExcludedFromActiveDuration() = runTest(dispatcher) {
        startLessonOnConnectedHarp()
        attemptClock.advance(1_000)

        SilentAudioPlayer.playbackStateMutable.value =
            AudioPlaybackState.Playing("midi/test.mid")
        attemptClock.advance(5_000)
        SilentAudioPlayer.playbackStateMutable.value =
            AudioPlaybackState.Paused("midi/test.mid")
        attemptClock.advance(2_000)

        viewModel.endSession()
        advanceUntilIdle()

        assertEquals(3_000L, attemptRepository.attempts.values.single().activeDurationMs)
    }

    @Test
    fun endingSongSessionPausesLessonAndReleasesPlayer() = runTest(dispatcher) {
        harp.reconnect()
        viewModel.startSession(LESSON_SONG_ID)
        advanceUntilIdle()
        viewModel.toggleLearningMode()
        harp.clearRecordedCommands()
        val releaseCallsBeforeEnd = SilentAudioPlayer.releaseCalls

        viewModel.endSession()
        viewModel.endSession()

        assertEquals(releaseCallsBeforeEnd + 1, SilentAudioPlayer.releaseCalls)
        assertTrue(viewModel.isLearningMode.value)
        assertEquals(LessonStatus.PAUSED, status)
        assertEquals(listOf(InstrumentCommand.PauseLesson(paused = true)), harp.sentCommands)
    }

    @Test
    fun lessonInputsAreSubscribedOnlyDuringSongSession() = runTest(dispatcher) {
        assertEquals(0, harp.lessonInputSubscriptionCount.value)

        harp.reconnect()
        viewModel.startSession(LESSON_SONG_ID)
        advanceUntilIdle()

        assertEquals(1, harp.lessonInputSubscriptionCount.value)
        viewModel.toggleLearningMode()
        harp.pluck(2)
        assertEquals(1, viewModel.currentNoteIndex.value)

        viewModel.endSession()
        advanceUntilIdle()

        assertEquals(0, harp.lessonInputSubscriptionCount.value)
        harp.pluck(4)
        assertEquals(1, viewModel.currentNoteIndex.value)

        viewModel.startSession(LESSON_SONG_ID)
        advanceUntilIdle()

        assertEquals(1, harp.lessonInputSubscriptionCount.value)
        viewModel.endSession()
    }

    private fun noteOn(string: Int): String {
        val pitch = HarpLayout.basePitch(StringId.of(string)!!)
        return "${pitch.name}${pitch.accidental.symbol}${pitch.octave}"
    }

    private fun song(id: String, vararg notes: String) = Song(
        id = id,
        title = "Test $id",
        artist = "Test",
        difficulty = Difficulty.EASY,
        duration = "0:10",
        lyricsWithNotes = notes.map { LyricNote("la", it) },
        midiFilePath = "midi/test.mid"
    )

    private suspend fun startLessonOnConnectedHarp() {
        harp.reconnect()
        viewModel.loadSong(LESSON_SONG_ID)
        viewModel.toggleLearningMode()
    }

    private val status get() = viewModel.progress.value?.status

    @Test
    fun fullLessonSendsProtocolSequenceAndDismissEndsLesson() = runTest(dispatcher) {
        startLessonOnConnectedHarp()

        harp.pluck(9)
        harp.pluck(2)
        harp.pluck(4)

        assertTrue(viewModel.learningComplete.value)
        assertEquals(1, viewModel.progress.value?.misses)
        assertEquals(2, viewModel.progress.value?.hits)

        viewModel.dismissLearningCompleteDialog()

        assertNull(viewModel.progress.value)
        assertFalse(viewModel.isLearningMode.value)
        assertEquals(
            listOf(
                InstrumentCommand.StartLesson(totalSteps = 2),
                InstrumentCommand.LessonStep(index = 0, mask = 1 shl 2),
                LessonResult(LessonResult.MISS),
                LessonResult(LessonResult.HIT),
                InstrumentCommand.LessonStep(index = 1, mask = 1 shl 4),
                LessonResult(LessonResult.COMPLETE),
                InstrumentCommand.EndLesson
            ),
            harp.sentCommands
        )
    }

    @Test
    fun completedLessonIsSavedAsAttempt() = runTest(dispatcher) {
        startLessonOnConnectedHarp()

        attemptClock.advance(1_000)
        harp.pluck(9)
        attemptClock.advance(500)
        harp.pluck(2)
        attemptClock.advance(250)
        harp.pluck(4)
        advanceUntilIdle()

        val attempt = attemptRepository.attempts.values.single()
        assertEquals(LessonAttemptStatus.COMPLETED, attempt.status)
        assertEquals(2, attempt.hits)
        assertEquals(1, attempt.misses)
        assertEquals(1_750L, attempt.activeDurationMs)
        assertNotNull(attempt.completedAt)
    }

    @Test
    fun pausedTimeIsExcludedFromSavedAttemptDuration() = runTest(dispatcher) {
        startLessonOnConnectedHarp()

        attemptClock.advance(1_000)
        viewModel.toggleLessonPause()
        attemptClock.advance(5_000)
        viewModel.toggleLessonPause()
        attemptClock.advance(2_000)
        viewModel.endSession()
        advanceUntilIdle()

        val attempt = attemptRepository.attempts.values.single()
        assertEquals(LessonAttemptStatus.PAUSED, attempt.status)
        assertEquals(3_000L, attempt.activeDurationMs)
    }

    @Test
    fun connectionLossPausesAttemptAndReconnectResumesActiveDuration() = runTest(dispatcher) {
        startLessonOnConnectedHarp()

        attemptClock.advance(1_000)
        harp.simulateConnectionLoss()
        attemptClock.advance(5_000)
        harp.reconnect()
        attemptClock.advance(2_000)
        viewModel.endSession()
        advanceUntilIdle()

        val attempt = attemptRepository.attempts.values.single()
        assertEquals(LessonAttemptStatus.PAUSED, attempt.status)
        assertEquals(3_000L, attempt.activeDurationMs)
    }

    @Test
    fun restartingLessonAbandonsPreviousAttempt() = runTest(dispatcher) {
        startLessonOnConnectedHarp()

        attemptClock.advance(500)
        viewModel.restartLearning()
        advanceUntilIdle()

        val attempts = attemptRepository.attempts.values.toList()
        assertEquals(2, attempts.size)
        assertEquals(
            LessonAttemptStatus.ABANDONED,
            attempts.first { it.status == LessonAttemptStatus.ABANDONED }.status
        )
        assertEquals(
            LessonAttemptStatus.IN_PROGRESS,
            attempts.first { it.status == LessonAttemptStatus.IN_PROGRESS }.status
        )
    }

    @Test
    fun stopLearningSendsEndLessonAndLeavesLearningMode() = runTest(dispatcher) {
        startLessonOnConnectedHarp()
        harp.clearRecordedCommands()

        viewModel.toggleLearningMode()

        assertFalse(viewModel.isLearningMode.value)
        assertEquals(listOf(InstrumentCommand.EndLesson), harp.sentCommands)
        assertEquals(0, harp.litStrings.value)
    }

    @Test
    fun restartAfterCompleteStartsFromFirstStep() = runTest(dispatcher) {
        startLessonOnConnectedHarp()
        harp.pluck(2)
        harp.pluck(4)
        harp.clearRecordedCommands()

        viewModel.restartLearning()

        assertEquals(0, viewModel.currentNoteIndex.value)
        assertEquals(LessonStatus.IN_PROGRESS, status)
        assertFalse(viewModel.learningComplete.value)
        assertEquals(
            listOf(
                InstrumentCommand.StartLesson(totalSteps = 2),
                InstrumentCommand.LessonStep(index = 0, mask = 1 shl 2)
            ),
            harp.sentCommands
        )
    }

    @Test
    fun returningToActiveSongRestoresPausedLessonWithResumeChoices() = runTest(dispatcher) {
        harp.reconnect()
        viewModel.startSession(LESSON_SONG_ID)
        advanceUntilIdle()
        viewModel.toggleLearningMode()
        harp.pluck(2)
        advanceUntilIdle()

        viewModel.endSession()
        advanceUntilIdle()
        harp.clearRecordedCommands()

        viewModel.startSession(LESSON_SONG_ID)
        advanceUntilIdle()

        assertEquals(LessonStatus.PAUSED, status)
        assertTrue(viewModel.canResumeLearning.value)
        assertTrue(viewModel.showResumeChoices.value)
        assertTrue(viewModel.isLearningMode.value)
        assertTrue(harp.sentCommands.isEmpty())

        viewModel.resumeLearning()

        assertEquals(LessonStatus.IN_PROGRESS, status)
        assertEquals(1, viewModel.currentNoteIndex.value)
        assertEquals(
            listOf(
                InstrumentCommand.PauseLesson(paused = false)
            ),
            harp.sentCommands
        )
    }

    @Test
    fun restartingFromBeginningIgnoresSavedProgress() = runTest(dispatcher) {
        harp.reconnect()
        viewModel.startSession(LESSON_SONG_ID)
        advanceUntilIdle()
        viewModel.toggleLearningMode()
        harp.pluck(2)
        advanceUntilIdle()

        viewModel.endSession()
        advanceUntilIdle()
        harp.clearRecordedCommands()

        viewModel.startSession(LESSON_SONG_ID)
        advanceUntilIdle()

        assertTrue(viewModel.canResumeLearning.value)
        viewModel.restartLearningFromBeginning()

        assertEquals(LessonStatus.IN_PROGRESS, status)
        assertEquals(0, viewModel.currentNoteIndex.value)
        assertFalse(viewModel.canResumeLearning.value)
        assertEquals(
            listOf(
                InstrumentCommand.StartLesson(totalSteps = 2),
                InstrumentCommand.LessonStep(index = 0, mask = 1 shl 2)
            ),
            harp.sentCommands
        )
    }

    @Test
    fun stoppingLessonKeepsLastProgressAvailableForResume() = runTest(dispatcher) {
        startLessonOnConnectedHarp()
        harp.pluck(2)
        advanceUntilIdle()
        harp.clearRecordedCommands()

        viewModel.toggleLearningMode()
        advanceUntilIdle()

        assertFalse(viewModel.isLearningMode.value)
        assertTrue(viewModel.canResumeLearning.value)
        assertNull(viewModel.progress.value)

        viewModel.resumeLearning()

        assertEquals(LessonStatus.IN_PROGRESS, status)
        assertEquals(1, viewModel.currentNoteIndex.value)
        assertFalse(viewModel.canResumeLearning.value)
    }

    @Test
    fun endingLessonSendsEndLessonAndDiscardsProgress() = runTest(dispatcher) {
        startLessonOnConnectedHarp()
        harp.pluck(2)
        advanceUntilIdle()
        harp.clearRecordedCommands()

        viewModel.endLearning()
        advanceUntilIdle()

        assertFalse(viewModel.isLearningMode.value)
        assertNull(viewModel.progress.value)
        assertFalse(viewModel.canResumeLearning.value)
        assertFalse(viewModel.showResumeChoices.value)
        assertNull(songRepository.getProgress(LESSON_SONG_ID))
        assertEquals(listOf(InstrumentCommand.EndLesson), harp.sentCommands)
    }

    @Test
    fun endingPausedLessonAfterReturningToSongDiscardsProgress() = runTest(dispatcher) {
        harp.reconnect()
        viewModel.startSession(LESSON_SONG_ID)
        advanceUntilIdle()
        viewModel.toggleLearningMode()
        harp.pluck(2)
        advanceUntilIdle()
        viewModel.endSession()
        advanceUntilIdle()
        viewModel.startSession(LESSON_SONG_ID)
        advanceUntilIdle()

        viewModel.endLearning()
        advanceUntilIdle()
        viewModel.endSession()
        advanceUntilIdle()
        viewModel.startSession(LESSON_SONG_ID)
        advanceUntilIdle()

        assertFalse(viewModel.isLearningMode.value)
        assertFalse(viewModel.canResumeLearning.value)
        assertNull(songRepository.getProgress(LESSON_SONG_ID))
    }

    @Test
    fun lessonPausedByConnectionResumesAfterReconnectingAwayFromSong() = runTest(dispatcher) {
        harp.reconnect()
        viewModel.startSession(LESSON_SONG_ID)
        advanceUntilIdle()
        viewModel.toggleLearningMode()
        harp.pluck(2)
        advanceUntilIdle()
        harp.simulateConnectionLoss()
        advanceUntilIdle()
        assertTrue(viewModel.isPausedByConnection.value)

        viewModel.endSession()
        advanceUntilIdle()
        harp.reconnect()
        advanceUntilIdle()
        harp.clearRecordedCommands()

        viewModel.startSession(LESSON_SONG_ID)
        advanceUntilIdle()

        assertEquals(LessonStatus.IN_PROGRESS, status)
        assertEquals(1, viewModel.currentNoteIndex.value)
        assertFalse(viewModel.showResumeChoices.value)
        assertEquals(
            listOf(
                InstrumentCommand.StartLesson(totalSteps = 2),
                InstrumentCommand.LessonStep(index = 1, mask = 1 shl 4)
            ),
            harp.sentCommands
        )
    }

    @Test
    fun lessonPausedByConnectionStaysPausedWhenReturningStillDisconnected() = runTest(dispatcher) {
        harp.reconnect()
        viewModel.startSession(LESSON_SONG_ID)
        advanceUntilIdle()
        viewModel.toggleLearningMode()
        harp.pluck(2)
        advanceUntilIdle()
        harp.simulateConnectionLoss()
        advanceUntilIdle()

        viewModel.endSession()
        advanceUntilIdle()
        viewModel.startSession(LESSON_SONG_ID)
        advanceUntilIdle()

        assertEquals(LessonStatus.PAUSED, status)
        assertTrue(viewModel.isPausedByConnection.value)
        assertFalse(viewModel.showResumeChoices.value)

        harp.reconnect()
        advanceUntilIdle()

        assertEquals(LessonStatus.IN_PROGRESS, status)
        assertEquals(1, viewModel.currentNoteIndex.value)
    }

    @Test
    fun lessonPausedByUserStaysPausedAfterReturningConnected() = runTest(dispatcher) {
        harp.reconnect()
        viewModel.startSession(LESSON_SONG_ID)
        advanceUntilIdle()
        viewModel.toggleLearningMode()
        harp.pluck(2)
        advanceUntilIdle()
        viewModel.toggleLessonPause()

        viewModel.endSession()
        advanceUntilIdle()
        viewModel.startSession(LESSON_SONG_ID)
        advanceUntilIdle()

        assertEquals(LessonStatus.PAUSED, status)
        assertFalse(viewModel.isPausedByConnection.value)
        assertTrue(viewModel.showResumeChoices.value)
    }

    @Test
    fun switchingSongsWithoutStartingKeepsActiveLesson() = runTest(dispatcher) {
        harp.reconnect()
        viewModel.startSession(LESSON_SONG_ID)
        advanceUntilIdle()
        viewModel.toggleLearningMode()
        harp.pluck(2)
        advanceUntilIdle()

        viewModel.endSession()
        advanceUntilIdle()
        viewModel.startSession(TUNING_SONG_ID)
        advanceUntilIdle()
        viewModel.endSession()
        advanceUntilIdle()

        viewModel.startSession(LESSON_SONG_ID)
        advanceUntilIdle()

        assertEquals(LessonStatus.PAUSED, status)
        assertTrue(viewModel.isLearningMode.value)
        assertTrue(viewModel.showResumeChoices.value)
    }

    @Test
    fun startingAnotherSongClearsPreviousActiveLesson() = runTest(dispatcher) {
        harp.reconnect()
        viewModel.startSession(LESSON_SONG_ID)
        advanceUntilIdle()
        viewModel.toggleLearningMode()
        harp.pluck(2)
        advanceUntilIdle()

        viewModel.endSession()
        advanceUntilIdle()
        harp.clearRecordedCommands()

        viewModel.startSession(TUNING_SONG_ID)
        advanceUntilIdle()
        viewModel.toggleLearningMode()
        viewModel.confirmStartDespiteTuning()
        advanceUntilIdle()

        viewModel.endSession()
        advanceUntilIdle()
        viewModel.startSession(LESSON_SONG_ID)
        advanceUntilIdle()

        assertNull(viewModel.progress.value)
        assertFalse(viewModel.isLearningMode.value)
        assertFalse(viewModel.canResumeLearning.value)
        viewModel.toggleLearningMode()

        assertEquals(0, viewModel.currentNoteIndex.value)
    }

    @Test
    fun userPausePausesLessonOnHarpIgnoresNotesAndResumeContinuesIt() = runTest(dispatcher) {
        startLessonOnConnectedHarp()
        harp.pluck(2)
        harp.clearRecordedCommands()

        viewModel.toggleLessonPause()

        assertEquals(LessonStatus.PAUSED, status)
        assertTrue(viewModel.isLessonPaused.value)
        assertFalse(viewModel.isPausedByConnection.value)
        assertTrue(viewModel.canToggleLessonPause.value)
        assertEquals(listOf(InstrumentCommand.PauseLesson(paused = true)), harp.sentCommands)
        assertEquals(0, harp.litStrings.value)

        harp.pluck(4)
        assertEquals(1, viewModel.currentNoteIndex.value)

        viewModel.toggleLessonPause()

        assertEquals(LessonStatus.IN_PROGRESS, status)
        // Ta sama sesja: harfa pamięta krok, wystarczy LESSON_PAUSE(0)
        assertEquals(
            listOf(
                InstrumentCommand.PauseLesson(paused = true),
                InstrumentCommand.PauseLesson(paused = false)
            ),
            harp.sentCommands
        )
        assertEquals(1 shl 4, harp.litStrings.value)
    }

    @Test
    fun pausingAndResumingLessonStopsReferenceTrack() = runTest(dispatcher) {
        startLessonOnConnectedHarp()

        SilentAudioPlayer.playbackStateMutable.value =
            AudioPlaybackState.Playing("midi/test.mid")
        val releaseCallsBeforePause = SilentAudioPlayer.releaseCalls
        viewModel.toggleLessonPause()

        assertEquals(releaseCallsBeforePause + 1, SilentAudioPlayer.releaseCalls)
        assertEquals(AudioPlaybackState.Idle, SilentAudioPlayer.playbackStateMutable.value)

        SilentAudioPlayer.playbackStateMutable.value =
            AudioPlaybackState.Playing("midi/test.mid")
        val releaseCallsBeforeResume = SilentAudioPlayer.releaseCalls
        viewModel.toggleLessonPause()

        assertEquals(releaseCallsBeforeResume + 1, SilentAudioPlayer.releaseCalls)
        assertEquals(AudioPlaybackState.Idle, SilentAudioPlayer.playbackStateMutable.value)
    }

    @Test
    fun userResumeAfterReconnectStartsLessonInNewSession() = runTest(dispatcher) {
        startLessonOnConnectedHarp()
        harp.pluck(2)
        viewModel.toggleLessonPause()

        harp.simulateConnectionLoss()
        harp.reconnect()
        harp.clearRecordedCommands()
        viewModel.toggleLessonPause()

        assertEquals(LessonStatus.IN_PROGRESS, status)
        assertEquals(
            listOf(
                InstrumentCommand.StartLesson(totalSteps = 2),
                InstrumentCommand.LessonStep(index = 1, mask = 1 shl 4)
            ),
            harp.sentCommands
        )
    }

    @Test
    fun reconnectDoesNotResumeLessonPausedByUser() = runTest(dispatcher) {
        startLessonOnConnectedHarp()
        viewModel.toggleLessonPause()

        harp.simulateConnectionLoss()
        harp.reconnect()
        harp.clearRecordedCommands()

        assertEquals(LessonStatus.PAUSED, status)
        assertFalse(viewModel.isPausedByConnection.value)
        assertTrue(harp.sentCommands.isEmpty())
    }

    @Test
    fun connectionLossPausesLessonAndReconnectResumesFromLastStep() = runTest(dispatcher) {
        startLessonOnConnectedHarp()
        harp.pluck(2)

        harp.simulateConnectionLoss()

        assertEquals(LessonStatus.PAUSED, status)
        assertTrue(viewModel.isPausedByConnection.value)
        assertFalse(viewModel.canToggleLessonPause.value)

        SilentAudioPlayer.playbackStateMutable.value =
            AudioPlaybackState.Playing("midi/test.mid")
        val releaseCallsBeforeReconnect = SilentAudioPlayer.releaseCalls
        viewModel.toggleLessonPause()
        assertEquals(LessonStatus.PAUSED, status)

        harp.clearRecordedCommands()
        harp.reconnect()

        assertEquals(LessonStatus.IN_PROGRESS, status)
        assertEquals(releaseCallsBeforeReconnect + 1, SilentAudioPlayer.releaseCalls)
        assertEquals(AudioPlaybackState.Idle, SilentAudioPlayer.playbackStateMutable.value)
        assertEquals(1, viewModel.currentNoteIndex.value)
        assertFalse(viewModel.isPausedByConnection.value)
        assertEquals(
            listOf(
                InstrumentCommand.StartLesson(totalSteps = 2),
                InstrumentCommand.LessonStep(index = 1, mask = 1 shl 4)
            ),
            harp.sentCommands
        )
    }

    @Test
    fun queuedNoteAfterHardwareFaultDoesNotAdvanceTheLesson() = runTest(dispatcher) {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        harp.reconnect()
        viewModel.loadSong(LESSON_SONG_ID)
        runCurrent()
        viewModel.toggleLearningMode()
        runCurrent()

        harp.pluck(2)
        harp.emitError(StatusCode.INTERNAL.code, 255, 255)
        harp.pluck(4)
        runCurrent()

        assertEquals(LessonStatus.PAUSED, status)
        assertEquals(1, viewModel.currentNoteIndex.value)
        assertEquals(LessonPauseError.INSTRUMENT, viewModel.lessonPauseError.value)

        viewModel.toggleLessonPause()
        harp.pluck(4)
        runCurrent()
        assertEquals(LessonStatus.COMPLETED, status)
    }

    @Test
    fun hardwareFaultKeepsTheStepPausedUntilManualResume() = runTest(dispatcher) {
        startLessonOnConnectedHarp()
        harp.pluck(2)
        val oldSession = requireNotNull(harp.currentSession.value)

        harp.emitError(StatusCode.INTERNAL.code, 255, 255)
        harp.pluck(4)
        assertEquals(1, viewModel.currentNoteIndex.value)
        assertEquals(LessonStatus.PAUSED, status)
        assertEquals(LessonPauseError.INSTRUMENT, viewModel.lessonPauseError.value)

        viewModel.endSession()
        harp.simulateConnectionLoss()
        viewModel.startSession(LESSON_SONG_ID)
        advanceUntilIdle()
        assertFalse(viewModel.showResumeChoices.value)
        assertFalse(viewModel.canToggleLessonPause.value)
        harp.clearRecordedCommands()
        harp.reconnect()
        assertEquals(LessonStatus.PAUSED, status)
        assertTrue(harp.sentCommands.isEmpty())

        viewModel.toggleLessonPause()
        assertEquals(
            listOf(InstrumentCommand.StartLesson(2), InstrumentCommand.LessonStep(1, 1 shl 4)),
            harp.sentCommands
        )
        harp.emitEvent(InstrumentEvent.HardwareFault(oldSession))
        assertEquals(LessonStatus.IN_PROGRESS, status)
        assertNull(viewModel.lessonPauseError.value)
    }

    @Test
    fun failedProgressSaveCanBeRetriedWithoutLoggingPrivateData() = runTest(dispatcher) {
        startLessonOnConnectedHarp()
        songRepository.saveFailure = IOException("private storage path")
        harp.pluck(2)

        val notice = viewModel.lessonWriteErrors.first()
        assertEquals(LessonWriteOperation.SAVE_PROGRESS, notice.operation)
        assertEquals(listOf("event=lesson_write_failed operation=save_progress reason=io_error"), dataLogs)
        assertEquals(1, viewModel.currentNoteIndex.value)
        assertEquals(0, songRepository.getProgress(LESSON_SONG_ID)?.currentIndex)

        songRepository.saveFailure = null
        notice.retry()
        assertEquals(1, songRepository.getProgress(LESSON_SONG_ID)?.currentIndex)
    }

    @Test
    fun retryingAnOlderProgressSaveCannotOverwriteTheCompletedLesson() = runTest(dispatcher) {
        startLessonOnConnectedHarp()
        songRepository.saveFailure = IOException()
        harp.pluck(2)
        val notice = viewModel.lessonWriteErrors.first()

        songRepository.saveFailure = null
        harp.pluck(4)
        assertFalse(notice.isCurrent())
        notice.retry()

        assertEquals(LessonStatus.COMPLETED, songRepository.getProgress(LESSON_SONG_ID)?.status)
    }

    @Test
    fun failedAttemptSaveCanBeRetriedAfterCompletion() = runTest(dispatcher) {
        startLessonOnConnectedHarp()
        harp.pluck(2)
        attemptRepository.saveFailure = IllegalStateException("private attempt details")
        harp.pluck(4)

        val notice = viewModel.lessonWriteErrors.first()
        assertEquals(LessonWriteOperation.SAVE_ATTEMPT, notice.operation)
        assertEquals(listOf("event=lesson_write_failed operation=save_attempt reason=unexpected"), dataLogs)
        assertEquals(LessonStatus.COMPLETED, status)

        attemptRepository.saveFailure = null
        notice.retry()
        assertEquals(LessonAttemptStatus.COMPLETED, attemptRepository.attempts.values.single().status)
    }

    @Test
    fun failedProgressDeletionCanBeRetriedAfterTheLessonEnds() = runTest(dispatcher) {
        startLessonOnConnectedHarp()
        songRepository.deleteFailure = IOException("private storage path")
        viewModel.endLearning()

        val notice = viewModel.lessonWriteErrors.first()
        assertEquals(LessonWriteOperation.DELETE_PROGRESS, notice.operation)
        assertEquals(listOf("event=lesson_write_failed operation=delete_progress reason=io_error"), dataLogs)
        assertNull(viewModel.progress.value)
        assertNotNull(songRepository.getProgress(LESSON_SONG_ID))

        songRepository.deleteFailure = null
        notice.retry()
        assertNull(songRepository.getProgress(LESSON_SONG_ID))
    }

    @Test
    fun failedLessonStartPausesAndResumeStartsFromTheSameStep() = runTest(dispatcher) {
        harp.failNextCommand(IllegalStateException("Rejected start"))
        startLessonOnConnectedHarp()

        assertEquals(LessonStatus.PAUSED, status)
        assertEquals(LessonPauseError.COMMAND, viewModel.lessonPauseError.value)
        assertFalse(viewModel.isPausedByConnection.value)
        assertEquals(InstrumentCommand.StartLesson(2), lessonFailures.single().command)
        harp.pluck(2)
        assertEquals(0, viewModel.currentNoteIndex.value)

        viewModel.toggleLessonPause()

        assertNull(viewModel.lessonPauseError.value)
        assertEquals(LessonStatus.IN_PROGRESS, status)
        assertEquals(
            listOf(InstrumentCommand.StartLesson(2), InstrumentCommand.LessonStep(0, 1 shl 2)),
            harp.sentCommands
        )
    }

    @Test
    fun failedLessonFeedbackPreservesLastStepAndWaitsForManualResumeAfterReconnect() = runTest(dispatcher) {
        startLessonOnConnectedHarp()
        harp.failNextCommand(IllegalStateException("Rejected result"))
        harp.pluck(2)

        assertEquals(1, viewModel.currentNoteIndex.value)
        assertEquals(LessonStatus.PAUSED, status)
        assertEquals(LessonPauseError.COMMAND, viewModel.lessonPauseError.value)

        harp.simulateConnectionLoss()
        viewModel.toggleLessonPause()
        assertFalse(viewModel.canToggleLessonPause.value)
        harp.clearRecordedCommands()
        harp.reconnect()
        assertTrue(harp.sentCommands.isEmpty())
        assertEquals(LessonStatus.PAUSED, status)

        viewModel.toggleLessonPause()
        assertEquals(
            listOf(InstrumentCommand.StartLesson(2), InstrumentCommand.LessonStep(1, 1 shl 4)),
            harp.sentCommands
        )
    }

    @Test
    fun failedCompletionFeedbackShowsMessageAndKeepsLessonCompleted() = runTest(dispatcher) {
        startLessonOnConnectedHarp()
        harp.pluck(2)
        harp.failNextCommand(IllegalStateException("Rejected completion"))
        harp.pluck(4)

        assertEquals(Unit, viewModel.lessonFeedbackErrors.first())
        assertEquals(LessonStatus.COMPLETED, status)
        assertNull(viewModel.lessonPauseError.value)
    }

    @Test
    fun connectionTransitionAwayFromConnectedPausesActiveLesson() = runTest(dispatcher) {
        startLessonOnConnectedHarp()
        attemptClock.advance(1_000)

        harp.simulateConnectionState(ConnectionState.DISCONNECTING)
        attemptClock.advance(5_000)
        viewModel.endSession()
        advanceUntilIdle()

        assertEquals(LessonStatus.PAUSED, status)
        assertEquals(1_000L, attemptRepository.attempts.values.single().activeDurationMs)
    }

    @Test
    fun lessonStartedWithoutConnectionWaitsForHarp() = runTest(dispatcher) {
        viewModel.loadSong(LESSON_SONG_ID)

        viewModel.toggleLearningMode()

        assertEquals(LessonStatus.PAUSED, status)
        assertTrue(viewModel.isPausedByConnection.value)
        assertTrue(harp.sentCommands.isEmpty())

        harp.reconnect()

        assertEquals(LessonStatus.IN_PROGRESS, status)
        assertEquals(
            listOf(
                InstrumentCommand.StartLesson(totalSteps = 2),
                InstrumentCommand.LessonStep(index = 0, mask = 1 shl 2)
            ),
            harp.sentCommands
        )
    }

    @Test
    fun invalidSongShowsIssuesAndDoesNotStartLesson() = runTest(dispatcher) {
        harp.reconnect()
        viewModel.loadSong(INVALID_SONG_ID)

        viewModel.toggleLearningMode()

        assertFalse(viewModel.isLearningMode.value)
        assertEquals(1, viewModel.lessonIssues.value.size)
        assertTrue(harp.sentCommands.isEmpty())

        viewModel.dismissLessonIssues()
        assertTrue(viewModel.lessonIssues.value.isEmpty())
    }

    @Test
    fun tuningWarningIsHiddenWithoutConnection() = runTest(dispatcher) {
        viewModel.loadSong(TUNING_SONG_ID)

        assertNull(viewModel.tuningWarning.value)
    }

    @Test
    fun songTuningIsExposedForKeyLabel() = runTest(dispatcher) {
        viewModel.loadSong(TUNING_SONG_ID)
        assertEquals(G_MAJOR, viewModel.songTuning.value)

        viewModel.loadSong(LESSON_SONG_ID)
        assertNull(viewModel.songTuning.value)
    }

    @Test
    fun tuningWarningIsHiddenBeforeFirstConfigState() = runTest(dispatcher) {
        harp.simulateConnectionState(ConnectionState.CONNECTING)
        harp.simulateConnectionState(ConnectionState.DISCOVERING_SERVICES)
        harp.simulateConnectionState(ConnectionState.HANDSHAKING)
        harp.simulateConnectionState(ConnectionState.CONNECTED)
        viewModel.loadSong(TUNING_SONG_ID)

        assertNull(viewModel.tuningWarning.value)
    }

    @Test
    fun tuningWarningListsChangesAndClearsAfterRetuning() = runTest(dispatcher) {
        harp.reconnect()
        viewModel.loadSong(TUNING_SONG_ID)

        val warning = viewModel.tuningWarning.value as TuningAnalysis.NeedsChanges
        assertEquals(listOf(NoteName.F), warning.levers.map { it.name })
        assertNull(warning.octave)

        harp.emitConfiguration(F_SHARP)

        assertNull(viewModel.tuningWarning.value)
    }

    @Test
    fun manualStartWithWrongTuningAsksBeforeStarting() = runTest(dispatcher) {
        harp.reconnect()
        viewModel.loadSong(TUNING_SONG_ID)
        viewModel.toggleLearningMode()

        assertNotNull(viewModel.tuningStartWarning.value)
        assertNull(viewModel.progress.value)
        assertTrue(harp.sentCommands.none { it is InstrumentCommand.StartLesson })

        viewModel.confirmStartDespiteTuning()

        assertNull(viewModel.tuningStartWarning.value)
        assertEquals(LessonStatus.IN_PROGRESS, status)
        assertEquals(
            listOf(
                InstrumentCommand.StartLesson(totalSteps = 2),
                InstrumentCommand.LessonStep(index = 0, mask = 0)
            ),
            harp.sentCommands
        )
    }

    @Test
    fun cancellingTuningDialogDoesNotStartLesson() = runTest(dispatcher) {
        harp.reconnect()
        viewModel.loadSong(TUNING_SONG_ID)
        viewModel.toggleLearningMode()

        viewModel.cancelTuningStart()

        assertNull(viewModel.tuningStartWarning.value)
        assertNull(viewModel.progress.value)
        assertTrue(harp.sentCommands.isEmpty())
    }

    @Test
    fun stepWithoutStringShowsHintAndRetuningResendsStep() = runTest(dispatcher) {
        harp.reconnect()
        viewModel.loadSong(TUNING_SONG_ID)
        viewModel.toggleLearningMode()
        viewModel.confirmStartDespiteTuning()

        val hint = viewModel.currentStepHint.value
        assertNotNull(hint)
        assertEquals("F#3", hint!!.pitch.toString())
        assertEquals(
            listOf(NoteName.F),
            (hint.analysis as TuningAnalysis.NeedsChanges).levers.map { it.name }
        )

        harp.clearRecordedCommands()
        harp.emitConfiguration(F_SHARP)

        assertNull(viewModel.currentStepHint.value)
        assertEquals(listOf(InstrumentCommand.LessonStep(index = 0, mask = 1 shl 3)), harp.sentCommands)
    }

    @Test
    fun activeLessonIsRestoredAfterReturningFromAnotherSong() = runTest(dispatcher) {
        harp.reconnect()
        viewModel.loadSong(TUNING_SONG_ID)
        viewModel.toggleLearningMode()
        viewModel.confirmStartDespiteTuning()

        viewModel.loadSong(INVALID_SONG_ID)
        viewModel.loadSong(TUNING_SONG_ID)

        assertEquals(LessonStatus.PAUSED, status)
        assertTrue(viewModel.isLearningMode.value)
        assertTrue(viewModel.showResumeChoices.value)
        assertNull(viewModel.tuningStartWarning.value)
        assertNotNull(viewModel.tuningWarning.value)
    }

    @Test
    fun unavailableTuningCatalogKeepsSongReadyAndAllowsRetry() = runTest(dispatcher) {
        tuningRepository.failure = CatalogLoadException(CatalogKind.TUNINGS, CatalogErrorCode.INVALID_FORMAT)
        viewModel.loadSong(TUNING_SONG_ID)

        assertTrue(viewModel.uiState.value is SongUiState.Ready)
        assertEquals(CatalogErrorCode.INVALID_FORMAT, viewModel.tuningCatalogError.value)
        assertNull(viewModel.songTuning.value)

        tuningRepository.failure = null
        viewModel.retryTuningCatalog()

        assertEquals(G_MAJOR, viewModel.songTuning.value)
        assertNull(viewModel.tuningCatalogError.value)
    }

    private class InMemoryTuningRepository : TuningRepository {
        var failure: CatalogLoadException? = null
        override suspend fun getTuning(tuningId: String): Tuning? = failure?.let { throw it }
            ?: G_MAJOR.takeIf { it.id == tuningId }
        override suspend fun getTunings(): List<Tuning> = listOf(G_MAJOR)
    }

    private class InMemorySongRepository(private val songs: Map<String, Song>) : SongRepository {
        private val progressMap = mutableMapOf<String, com.example.harpapp.domain.model.LessonProgress>()
        var getSongFailure: Throwable? = null
        var saveFailure: Exception? = null
        var deleteFailure: Exception? = null

        override fun observeSongs(): Flow<List<Song>> = flowOf(songs.values.toList())
        override suspend fun getSong(songId: String): Song? {
            getSongFailure?.let { throw it }
            return songs[songId]
        }
        override suspend fun setFavorite(songId: String, isFavorite: Boolean) = Unit
        override fun observeProgress(songId: String): Flow<com.example.harpapp.domain.model.LessonProgress?> = flowOf(progressMap[songId])
        override suspend fun getProgress(songId: String): com.example.harpapp.domain.model.LessonProgress? = progressMap[songId]
        override suspend fun saveProgress(progress: com.example.harpapp.domain.model.LessonProgress) {
            saveFailure?.let { throw it }
            progressMap[progress.lesson.songId] = progress
        }
        override suspend fun deleteProgress(songId: String) {
            deleteFailure?.let { throw it }
            progressMap.remove(songId)
        }
    }

    private class InMemoryLearningStatisticsRepository : LearningStatisticsRepository {
        val attempts = mutableMapOf<String, LessonAttempt>()
        var saveFailure: Exception? = null

        override suspend fun getAttempt(attemptId: String): LessonAttempt? = attempts[attemptId]

        override fun observeAttempts(): Flow<List<LessonAttempt>> = flowOf(attempts.values.toList())

        override fun observeAttemptsForSong(songId: String): Flow<List<LessonAttempt>> =
            flowOf(attempts.values.filter { it.songId == songId })

        override suspend fun saveAttempt(attempt: LessonAttempt) {
            saveFailure?.let { throw it }
            attempts[attempt.id] = attempt
        }
    }

    private object SilentAudioPlayer : AudioPlayer {
        var releaseCalls = 0
        var toggleCalls = 0
        var lastSeekPositionMs: Long? = null
        val playbackStateMutable = MutableStateFlow<AudioPlaybackState>(
            AudioPlaybackState.Idle
        )
        val playbackProgressMutable = MutableStateFlow(AudioPlaybackProgress.EMPTY)
        override val playbackState: StateFlow<AudioPlaybackState> = playbackStateMutable
        override val playbackProgress: StateFlow<AudioPlaybackProgress> = playbackProgressMutable

        override fun toggle(songId: String, assetPath: String, onCompleted: () -> Unit): Boolean {
            toggleCalls++
            return false
        }
        override fun seekTo(positionMs: Long): Boolean {
            lastSeekPositionMs = positionMs
            val current = playbackProgressMutable.value
            val target = if (current.durationMs > 0L) {
                positionMs.coerceIn(0L, current.durationMs)
            } else {
                positionMs.coerceAtLeast(0L)
            }
            playbackProgressMutable.value = current.copy(positionMs = target)
            return true
        }

        override fun release() {
            releaseCalls++
            playbackStateMutable.value = AudioPlaybackState.Idle
            playbackProgressMutable.value = AudioPlaybackProgress.EMPTY
        }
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

    private companion object {
        const val LESSON_SONG_ID = "1"
        const val INVALID_SONG_ID = "2"
        const val TUNING_SONG_ID = "3"
        val G_MAJOR = Tuning(
            id = "g-major",
            name = "G-dur",
            type = TuningType.MAJOR,
            levers = NoteName.entries.associateWith { Accidental.NATURAL } + (NoteName.F to Accidental.SHARP)
        )
        val F_SHARP: InstrumentState = InstrumentState.DEFAULT.withLever(NoteName.F, Accidental.SHARP)
    }
}
