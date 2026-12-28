package com.example.harpapp.presentation.ui.screens

import android.content.res.Configuration
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BluetoothDisabled
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.example.harpapp.R
import com.example.harpapp.domain.model.AudioPlaybackError
import com.example.harpapp.domain.model.AudioPlaybackProgress
import com.example.harpapp.domain.model.CatalogIssue
import com.example.harpapp.domain.model.CatalogErrorCode
import com.example.harpapp.domain.model.Difficulty
import com.example.harpapp.domain.model.LyricNote
import com.example.harpapp.domain.model.Song
import com.example.harpapp.domain.model.Tuning
import com.example.harpapp.domain.model.TuningAnalysis
import com.example.harpapp.presentation.ui.components.KeyInfoButton
import com.example.harpapp.presentation.ui.components.TuningCatalogErrorNotice
import com.example.harpapp.presentation.ui.components.home.getCoverResourceId
import com.example.harpapp.presentation.ui.components.song.CenteredBringIntoViewSpec
import com.example.harpapp.presentation.ui.components.song.CompletedSongDialog
import com.example.harpapp.presentation.ui.components.song.ConnectionLostDialog
import com.example.harpapp.presentation.ui.components.song.LessonConfirmDialog
import com.example.harpapp.presentation.ui.components.song.LessonConfirmation
import com.example.harpapp.presentation.ui.components.song.LessonControls
import com.example.harpapp.presentation.ui.components.song.LessonIssuesDialog
import com.example.harpapp.presentation.ui.components.song.LyricsCard
import com.example.harpapp.presentation.ui.components.song.StepTuningHintBanner
import com.example.harpapp.presentation.ui.components.song.TuningMismatchDialog
import com.example.harpapp.presentation.ui.components.song.TuningWarningBanner
import com.example.harpapp.presentation.ui.isLowWindow
import com.example.harpapp.presentation.ui.theme.HARPAppTheme
import com.example.harpapp.presentation.viewmodel.LessonPauseError
import com.example.harpapp.presentation.viewmodel.SongUiState
import com.example.harpapp.presentation.viewmodel.SongViewModel
import com.example.harpapp.presentation.viewmodel.StepTuningHint
import kotlin.math.max
import kotlin.math.roundToInt

private val PLAYBACK_WAVEFORM_HEIGHTS = floatArrayOf(
    0.28f, 0.52f, 0.38f, 0.72f, 0.46f, 0.86f, 0.62f, 0.34f,
    0.58f, 0.78f, 0.42f, 0.68f, 0.32f, 0.54f, 0.9f, 0.5f,
    0.74f, 0.4f, 0.64f, 0.82f, 0.36f, 0.56f, 0.76f, 0.44f
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SongScreen(
    songId: String,
    viewModel: SongViewModel,
    modifier: Modifier = Modifier,
    onNavigateToHarp: () -> Unit,
    onNavigateToBluetooth: () -> Unit = {},
    onNavigateToGuide: () -> Unit = {},
    onNavigateToProgress: () -> Unit = {}
) {
    val uiState by viewModel.uiState
    val isPlaying by viewModel.isPlaying
    val isPreparingAudio by viewModel.isPreparingAudio
    val audioPlaybackError by viewModel.audioPlaybackError
    val audioPlaybackProgress by viewModel.audioPlaybackProgress
    val isLearningMode by viewModel.isLearningMode
    val canResumeLearning by viewModel.canResumeLearning
    val showResumeChoices by viewModel.showResumeChoices
    val currentNoteIndex by viewModel.currentNoteIndex
    val learningComplete by viewModel.learningComplete
    val lessonIssues by viewModel.lessonIssues
    val isLessonPaused by viewModel.isLessonPaused
    val canToggleLessonPause by viewModel.canToggleLessonPause
    val isPausedByConnection by viewModel.isPausedByConnection
    val lessonPauseError by viewModel.lessonPauseError
    val tuningWarning by viewModel.tuningWarning
    val tuningStartWarning by viewModel.tuningStartWarning
    val stepHint by viewModel.currentStepHint
    val songTuning by viewModel.songTuning
    val tuningCatalogError by viewModel.tuningCatalogError

    when (val state = uiState) {
        SongUiState.Loading -> SongLoadingScreen(modifier)
        SongUiState.NotFound -> SongNotFoundScreen(modifier)
        is SongUiState.Error -> SongErrorScreen(
            onRetry = { viewModel.loadSong(songId) },
            modifier = modifier
        )
        is SongUiState.Ready -> CompositionLocalProvider(
            LocalBringIntoViewSpec provides CenteredBringIntoViewSpec
        ) {
            SongContent(
                song = state.song,
                isPlaying = isPlaying,
                isPreparingAudio = isPreparingAudio,
                audioPlaybackError = audioPlaybackError,
                audioPlaybackProgress = audioPlaybackProgress,
                onPlayPauseClick = { viewModel.togglePlayPause() },
                onSeek = { positionMs -> viewModel.seekTo(positionMs) },
                isLearningMode = isLearningMode,
                onLearningModeClick = { viewModel.toggleLearningMode() },
                canResumeLearning = canResumeLearning,
                showResumeChoices = showResumeChoices,
                onResumeLearningClick = { viewModel.resumeLearning() },
                onRestartLearningClick = { viewModel.restartLearningFromBeginning() },
                currentNoteIndex = if (isLearningMode) currentNoteIndex else -1,
                learningComplete = learningComplete,
                onDismissDialog = { viewModel.dismissLearningCompleteDialog() },
                onNavigateToProgress = onNavigateToProgress,
                lessonIssues = lessonIssues,
                onDismissLessonIssues = { viewModel.dismissLessonIssues() },
                isLessonPaused = isLessonPaused,
                canToggleLessonPause = canToggleLessonPause,
                onLessonPauseClick = { viewModel.toggleLessonPause() },
                onEndLearningConfirm = { viewModel.endLearning() },
                isPausedByConnection = isPausedByConnection,
                lessonPauseError = lessonPauseError,
                songTuning = songTuning,
                tuningCatalogError = tuningCatalogError,
                onRetryTuningCatalog = viewModel::retryTuningCatalog,
                tuningWarning = tuningWarning,
                stepHint = stepHint,
                tuningStartWarning = tuningStartWarning,
                onNavigateToHarp = onNavigateToHarp,
                onNavigateToBluetooth = onNavigateToBluetooth,
                onNavigateToGuide = onNavigateToGuide,
                onStartDespiteTuning = { viewModel.confirmStartDespiteTuning() },
                onCancelTuningStart = { viewModel.cancelTuningStart() },
                onStartDialogGoToHarp = {
                    viewModel.cancelTuningStart()
                    onNavigateToHarp()
                },
                modifier = modifier
            )
        }
    }
}

@Composable
private fun LessonStatusBanner(
    isPausedByConnection: Boolean,
    lessonPauseError: LessonPauseError?,
    canRetryLesson: Boolean,
    modifier: Modifier = Modifier
) {
    val message = when {
        isPausedByConnection -> R.string.lesson_paused_no_connection
        lessonPauseError == LessonPauseError.INSTRUMENT && !canRetryLesson ->
            R.string.lesson_paused_hardware_fault_disconnected
        lessonPauseError == LessonPauseError.INSTRUMENT -> R.string.lesson_paused_hardware_fault
        lessonPauseError == LessonPauseError.COMMAND && !canRetryLesson ->
            R.string.lesson_paused_command_failed_disconnected
        lessonPauseError == LessonPauseError.COMMAND -> R.string.lesson_paused_command_failed
        else -> return
    }
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = if (isPausedByConnection) Icons.Default.BluetoothDisabled else Icons.Default.Warning,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = stringResource(message),
                style = MaterialTheme.typography.bodyMedium
            )
        }
    }
}

@Composable
private fun SongKeyText(tuning: Tuning, onLearnMore: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = stringResource(R.string.song_key, tuning.name),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        KeyInfoButton(tunings = listOf(tuning), onLearnMore = onLearnMore)
    }
}

@Composable
private fun TuningBanners(
    tuningWarning: TuningAnalysis?,
    stepHint: StepTuningHint?,
    keyName: String?,
    onNavigateToHarp: () -> Unit,
    modifier: Modifier = Modifier
) {
    when {
        stepHint != null -> StepTuningHintBanner(
            pitch = stepHint.pitch,
            keyName = keyName,
            analysis = stepHint.analysis,
            onNavigateToHarp = onNavigateToHarp,
            modifier = modifier
        )
        tuningWarning != null -> TuningWarningBanner(
            analysis = tuningWarning,
            keyName = keyName,
            onNavigateToHarp = onNavigateToHarp,
            modifier = modifier
        )
    }
}

@Composable
private fun SongWarnings(
    isPausedByConnection: Boolean,
    lessonPauseError: LessonPauseError?,
    canRetryLesson: Boolean,
    tuningCatalogError: CatalogErrorCode?,
    onRetryTuningCatalog: () -> Unit,
    tuningWarning: TuningAnalysis?,
    stepHint: StepTuningHint?,
    keyName: String?,
    onNavigateToHarp: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        LessonStatusBanner(isPausedByConnection, lessonPauseError, canRetryLesson)
        tuningCatalogError?.let { TuningCatalogErrorNotice(it, onRetryTuningCatalog) }
        TuningBanners(
            tuningWarning = tuningWarning,
            stepHint = stepHint,
            keyName = keyName,
            onNavigateToHarp = onNavigateToHarp
        )
    }
}

@Composable
private fun ReferenceTrackButton(
    isPlaying: Boolean,
    isPreparingAudio: Boolean,
    isRetry: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val buttonContentDescription = when {
        isRetry -> stringResource(R.string.retry)
        isPreparingAudio -> stringResource(R.string.reference_track_preparing)
        isPlaying -> stringResource(R.string.reference_track_pause)
        else -> stringResource(R.string.reference_track_play)
    }

    OutlinedIconButton(
        onClick = onClick,
        enabled = !isPreparingAudio,
        modifier = modifier.semantics {
            contentDescription = buttonContentDescription
        },
        shape = CircleShape,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary),
        colors = IconButtonDefaults.outlinedIconButtonColors(
            contentColor = MaterialTheme.colorScheme.primary
        )
    ) {
        if (isPreparingAudio) {
            CircularProgressIndicator(
                modifier = Modifier.size(20.dp),
                color = MaterialTheme.colorScheme.primary,
                strokeWidth = 2.dp
            )
        } else {
            Icon(
                imageVector = when {
                    isRetry -> Icons.Default.Refresh
                    isPlaying -> Icons.Default.Pause
                    else -> Icons.Default.PlayArrow
                },
                contentDescription = null,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
private fun ReferenceTrackControls(
    progress: AudioPlaybackProgress,
    isPlaying: Boolean,
    isPreparingAudio: Boolean,
    audioPlaybackError: AudioPlaybackError?,
    onPlayPauseClick: () -> Unit,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            if (audioPlaybackError != null) {
                Text(
                    text = stringResource(referenceTrackErrorMessage(audioPlaybackError)),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                )
            } else {
                val durationKnown = !isPreparingAudio && progress.durationMs > 0L
                PlaybackWaveform(
                    progress = progress,
                    enabled = durationKnown,
                    onSeek = { fraction ->
                        val positionMs =
                            (progress.durationMs.toDouble() * fraction).toLong()
                        onSeek(positionMs)
                    }
                )
                if (durationKnown) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = formatPlaybackTime(progress.positionMs),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = formatPlaybackTime(progress.durationMs),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else if (isPreparingAudio) {
                    Text(
                        text = stringResource(R.string.reference_track_preparing),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.width(12.dp))
        ReferenceTrackButton(
            isPlaying = isPlaying,
            isPreparingAudio = isPreparingAudio,
            isRetry = audioPlaybackError != null,
            onClick = onPlayPauseClick,
            modifier = Modifier.size(48.dp)
        )
    }
}

private fun referenceTrackErrorMessage(error: AudioPlaybackError): Int = when (error) {
    AudioPlaybackError.MISSING_FILE -> R.string.reference_track_missing
    AudioPlaybackError.INVALID_MIDI, AudioPlaybackError.INVALID_DURATION -> R.string.reference_track_invalid
    AudioPlaybackError.AUDIO_FOCUS_DENIED -> R.string.reference_track_audio_unavailable
    AudioPlaybackError.SEEK_FAILED -> R.string.reference_track_seek_failed
    AudioPlaybackError.READ_FAILED, AudioPlaybackError.PREPARE_FAILED, AudioPlaybackError.PLAYBACK_FAILED ->
        R.string.reference_track_error
}

@Composable
private fun PlaybackWaveform(
    progress: AudioPlaybackProgress,
    enabled: Boolean,
    onSeek: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    val playedFraction = if (progress.durationMs > 0L) progress.fraction else 0f

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(48.dp)
    ) {
        Canvas(
            modifier = Modifier.matchParentSize()
        ) {
            val gap = 3.dp.toPx()
            val sliderThumbHalfWidth = 2.dp.toPx()
            val trackStart = sliderThumbHalfWidth
            val trackWidth = (size.width - sliderThumbHalfWidth * 2f).coerceAtLeast(0f)
            val originalBarCount = PLAYBACK_WAVEFORM_HEIGHTS.size
            val originalBarWidth = max(
                1.dp.toPx(),
                (trackWidth - gap * (originalBarCount - 1)) / originalBarCount
            )
            val targetBarWidth = max(1.dp.toPx(), originalBarWidth / 2f)
            val barCount = max(
                1,
                ((trackWidth + gap) / (targetBarWidth + gap)).toInt()
            )
            val barWidth = max(
                1.dp.toPx(),
                (trackWidth - gap * (barCount - 1)) / barCount
            )
            val centerY = size.height / 2f
            val maxHeight = size.height * 0.78f

            fun drawBars(color: Color) {
                repeat(barCount) { index ->
                    val shapeIndex = if (barCount == 1) {
                        0
                    } else {
                        (
                            index.toFloat() / (barCount - 1) *
                                (PLAYBACK_WAVEFORM_HEIGHTS.lastIndex)
                            ).roundToInt()
                    }
                    val x = trackStart + barWidth / 2f + index * (barWidth + gap)
                    val height = max(
                        4.dp.toPx(),
                        maxHeight * PLAYBACK_WAVEFORM_HEIGHTS[shapeIndex]
                    )
                    drawLine(
                        color = color,
                        start = Offset(x, centerY - height / 2f),
                        end = Offset(x, centerY + height / 2f),
                        strokeWidth = barWidth,
                        cap = StrokeCap.Round
                    )
                }
            }

            drawBars(colors.onSurfaceVariant.copy(alpha = 0.32f))
            clipRect(
                right = trackStart + trackWidth * playedFraction
            ) {
                drawBars(colors.primary)
            }
        }

        Slider(
            value = progress.fraction,
            onValueChange = onSeek,
            enabled = enabled,
            modifier = Modifier.fillMaxSize(),
            colors = SliderDefaults.colors(
                thumbColor = colors.primary,
                activeTrackColor = Color.Transparent,
                inactiveTrackColor = Color.Transparent,
                disabledThumbColor = if (progress.durationMs > 0L) {
                    colors.primary.copy(alpha = 0.5f)
                } else {
                    Color.Transparent
                },
                disabledActiveTrackColor = Color.Transparent,
                disabledInactiveTrackColor = Color.Transparent
            )
        )
    }
}

private fun formatPlaybackTime(timeMs: Long): String {
    val totalSeconds = timeMs.coerceAtLeast(0L) / 1_000L
    val minutes = totalSeconds / 60L
    val seconds = totalSeconds % 60L
    return "$minutes:${seconds.toString().padStart(2, '0')}"
}

@Composable
fun SongContent(
    song: Song,
    isPlaying: Boolean,
    onPlayPauseClick: () -> Unit,
    isLearningMode: Boolean,
    onLearningModeClick: () -> Unit,
    modifier: Modifier = Modifier,
    canResumeLearning: Boolean = false,
    showResumeChoices: Boolean = false,
    onResumeLearningClick: () -> Unit = {},
    onRestartLearningClick: () -> Unit = {},
    isPreparingAudio: Boolean = false,
    audioPlaybackError: AudioPlaybackError? = null,
    audioPlaybackProgress: AudioPlaybackProgress = AudioPlaybackProgress.EMPTY,
    onSeek: (Long) -> Unit = {},
    currentNoteIndex: Int = -1,
    learningComplete: Boolean = false,
    onDismissDialog: () -> Unit = {},
    lessonIssues: List<CatalogIssue> = emptyList(),
    onDismissLessonIssues: () -> Unit = {},
    isLessonPaused: Boolean = false,
    canToggleLessonPause: Boolean = false,
    onLessonPauseClick: () -> Unit = {},
    onNavigateToProgress: () -> Unit = {},
    onEndLearningConfirm: () -> Unit = {},
    isPausedByConnection: Boolean = false,
    lessonPauseError: LessonPauseError? = null,
    songTuning: Tuning? = null,
    tuningCatalogError: CatalogErrorCode? = null,
    onRetryTuningCatalog: () -> Unit = {},
    tuningWarning: TuningAnalysis? = null,
    stepHint: StepTuningHint? = null,
    tuningStartWarning: TuningAnalysis? = null,
    onNavigateToHarp: () -> Unit = {},
    onStartDespiteTuning: () -> Unit = {},
    onCancelTuningStart: () -> Unit = {},
    onStartDialogGoToHarp: () -> Unit = {},
    onNavigateToBluetooth: () -> Unit = {},
    onNavigateToGuide: () -> Unit = {},
) {
    val configuration = LocalConfiguration.current
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    val lowWindow = isLowWindow()
    val showPauseOverlay = isLearningMode && !learningComplete && isLessonPaused
    val waitingForConnectionToRetry = lessonPauseError != null && !canToggleLessonPause
    var showConnectionLostDialog by rememberSaveable { mutableStateOf(false) }
    val onPauseOverlayClick: () -> Unit = when {
        isPausedByConnection -> {
            { showConnectionLostDialog = true }
        }
        waitingForConnectionToRetry -> onNavigateToBluetooth
        showResumeChoices -> onResumeLearningClick
        else -> onLessonPauseClick
    }
    var pendingConfirmation by rememberSaveable { mutableStateOf<LessonConfirmation?>(null) }
    val lessonControls: @Composable () -> Unit = {
        LessonControls(
            isLearningMode = isLearningMode,
            learningComplete = learningComplete,
            canResumeLearning = canResumeLearning,
            showResumeChoices = showResumeChoices,
            isLessonPaused = isLessonPaused,
            canToggleLessonPause = canToggleLessonPause,
            onStartClick = onLearningModeClick,
            onStopClick = {
                if (learningComplete) onDismissDialog()
                else pendingConfirmation = LessonConfirmation.END
            },
            onResumeClick = onResumeLearningClick,
            onRestartClick = { pendingConfirmation = LessonConfirmation.RESTART },
            onPauseToggleClick = onLessonPauseClick
        )
    }

    val imageResId = song.getCoverResourceId()

    if (isLandscape) {
        val infoScrollState = rememberScrollState()
        val hasWarnings = isPausedByConnection || lessonPauseError != null || tuningCatalogError != null ||
            tuningWarning != null || stepHint != null
        val warnings: @Composable (Modifier) -> Unit = { warningsModifier ->
            SongWarnings(
                isPausedByConnection = isPausedByConnection,
                lessonPauseError = lessonPauseError,
                canRetryLesson = canToggleLessonPause,
                tuningCatalogError = tuningCatalogError,
                onRetryTuningCatalog = onRetryTuningCatalog,
                tuningWarning = tuningWarning,
                stepHint = stepHint,
                keyName = songTuning?.name,
                onNavigateToHarp = onNavigateToHarp,
                modifier = warningsModifier
            )
        }

        LaunchedEffect(lowWindow, isPausedByConnection, lessonPauseError, tuningCatalogError, tuningWarning, stepHint) {
            if (lowWindow && hasWarnings) infoScrollState.animateScrollTo(0)
        }

        Row(
            modifier = modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = if (lowWindow) 8.dp else 16.dp),
            horizontalArrangement = Arrangement.spacedBy(if (lowWindow) 16.dp else 24.dp)
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(infoScrollState),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                if (lowWindow && hasWarnings) {
                    warnings(Modifier.padding(bottom = 12.dp))
                }

                Surface(
                    modifier = Modifier
                        .size(if (lowWindow) 96.dp else 140.dp)
                        .aspectRatio(1f),
                    shape = RoundedCornerShape(12.dp),
                    shadowElevation = 4.dp
                ) {
                    Image(
                        painter = painterResource(id = imageResId),
                        contentDescription = "Album Cover",
                        contentScale = ContentScale.Crop
                    )
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    Text(
                        text = song.title,
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground,
                        textAlign = TextAlign.Center
                    )

                    Text(
                        text = song.artist,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )

                    if (lowWindow) {
                        songTuning?.let { SongKeyText(it, onNavigateToGuide) }
                    } else {
                        Spacer(modifier = Modifier.height(16.dp))
                    }

                    if (!song.midiFilePath.isNullOrBlank()) {
                        ReferenceTrackControls(
                            progress = audioPlaybackProgress,
                            isPlaying = isPlaying,
                            isPreparingAudio = isPreparingAudio,
                            audioPlaybackError = audioPlaybackError,
                            onPlayPauseClick = onPlayPauseClick,
                            onSeek = onSeek
                        )
                    }

                    if (!lowWindow && hasWarnings) {
                        warnings(Modifier.padding(top = 8.dp))
                    }
                }

                Column(
                    modifier = Modifier.weight(1.2f)
                ) {
                    if (!lowWindow) {
                        Text(
                            text = stringResource(R.string.lyrics_notes),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onBackground
                        )

                        songTuning?.let { SongKeyText(it, onNavigateToGuide) }

                        Spacer(modifier = Modifier.height(8.dp))
                    }

                    LyricsCard(
                        lyrics = song.lyricsWithNotes,
                        currentNoteIndex = currentNoteIndex,
                        learningComplete = learningComplete,
                        isPaused = showPauseOverlay,
                        onPausedClick = onPauseOverlayClick,
                        pausedByConnection = isPausedByConnection || waitingForConnectionToRetry,
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        fillHeight = true,
                        containerAlpha = 0.2f,
                        contentPadding = if (lowWindow) 8.dp else 12.dp,
                        header = lessonControls
                    )
                }
            }
        } else {
            Column(
                modifier = modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Spacer(modifier = Modifier.height(8.dp))

                Surface(
                    modifier = Modifier
                        .size(220.dp)
                        .aspectRatio(1f),
                    shape = RoundedCornerShape(16.dp),
                    shadowElevation = 8.dp
                ) {
                    Image(
                        painter = painterResource(id = imageResId),
                        contentDescription = "Album Cover",
                        contentScale = ContentScale.Crop
                    )
                }

                Spacer(modifier = Modifier.height(20.dp))

                Text(
                    text = song.title,
                    style = MaterialTheme.typography.headlineLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(4.dp))

                Text(
                    text = song.artist,
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onBackground,
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(16.dp))

                if (!song.midiFilePath.isNullOrBlank()) {
                    ReferenceTrackControls(
                        progress = audioPlaybackProgress,
                        isPlaying = isPlaying,
                        isPreparingAudio = isPreparingAudio,
                        audioPlaybackError = audioPlaybackError,
                        onPlayPauseClick = onPlayPauseClick,
                        onSeek = onSeek
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))

                LessonStatusBanner(
                    isPausedByConnection,
                    lessonPauseError,
                    canToggleLessonPause,
                    Modifier.padding(bottom = 16.dp)
                )

                tuningCatalogError?.let {
                    TuningCatalogErrorNotice(it, onRetryTuningCatalog, Modifier.padding(bottom = 16.dp))
                }

                TuningBanners(
                    tuningWarning = tuningWarning,
                    stepHint = stepHint,
                    keyName = songTuning?.name,
                    onNavigateToHarp = onNavigateToHarp,
                    modifier = Modifier.padding(bottom = 16.dp)
                )

                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.Start
                ) {
                    Text(
                        text = stringResource(R.string.lyrics_notes),
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onBackground
                    )

                    songTuning?.let { SongKeyText(it, onNavigateToGuide) }

                    Spacer(modifier = Modifier.height(8.dp))

                    LyricsCard(
                        lyrics = song.lyricsWithNotes,
                        currentNoteIndex = currentNoteIndex,
                        learningComplete = learningComplete,
                        isPaused = showPauseOverlay,
                        onPausedClick = onPauseOverlayClick,
                        pausedByConnection = isPausedByConnection || waitingForConnectionToRetry,
                        modifier = Modifier.fillMaxWidth(),
                        scrollTrigger = stepHint ?: tuningWarning,
                        header = lessonControls
                    )
                }
            }
        }

    if (learningComplete) {
        CompletedSongDialog(
            onDismiss = onDismissDialog,
            onViewProgress = onNavigateToProgress
        )
    }

    if (showConnectionLostDialog && isPausedByConnection) {
        ConnectionLostDialog(
            onGoToBluetooth = {
                showConnectionLostDialog = false
                onNavigateToBluetooth()
            },
            onDismiss = { showConnectionLostDialog = false }
        )
    }

    val confirmation = pendingConfirmation
    val confirmationApplies = when (confirmation) {
        LessonConfirmation.END -> isLearningMode && !learningComplete
        LessonConfirmation.RESTART -> isLearningMode || canResumeLearning
        null -> false
    }
    if (confirmation != null && confirmationApplies) {
        LessonConfirmDialog(
            confirmation = confirmation,
            onConfirm = {
                pendingConfirmation = null
                when (confirmation) {
                    LessonConfirmation.END -> onEndLearningConfirm()
                    LessonConfirmation.RESTART -> onRestartLearningClick()
                }
            },
            onDismiss = { pendingConfirmation = null }
        )
    }

    if (lessonIssues.isNotEmpty()) {
        LessonIssuesDialog(issues = lessonIssues, onDismiss = onDismissLessonIssues)
    }

    tuningStartWarning?.let { analysis ->
        TuningMismatchDialog(
            analysis = analysis,
            keyName = songTuning?.name,
            onGoToHarp = onStartDialogGoToHarp,
            onStartAnyway = onStartDespiteTuning,
            onDismiss = onCancelTuningStart
        )
    }
}

@Preview(showBackground = true, showSystemUi = true)
@Composable
fun SongScreenPreview() {
    HARPAppTheme {
        val mockSong = Song(
            id = "1",
            title = "Wildest Dreams",
            artist = "Taylor Swift",
            difficulty = Difficulty.MEDIUM,
            duration = "2:55",
            coverImage = "cover_placeholder",
            lyricsWithNotes = listOf(
                LyricNote("He", "D4"),
                LyricNote("said", "D4"),
                LyricNote("Let's", "A4"),
                LyricNote("get", "C4"),
                LyricNote("out", "D4")
            )
        )
        Surface(color = MaterialTheme.colorScheme.background) {
            SongContent(
                song = mockSong,
                isPlaying = false,
                onPlayPauseClick = {},
                isLearningMode = true,
                onLearningModeClick = {},
                currentNoteIndex = 2,
                learningComplete = false
            )
        }
    }
}

@Preview(showBackground = true, showSystemUi = true, device = "spec:width=1280dp,height=800dp,orientation=landscape")
@Composable
fun SongScreenLandscapePreview() {
    HARPAppTheme {
        val mockSong = Song(
            id = "1",
            title = "Wildest Dreams",
            artist = "Taylor Swift",
            difficulty = Difficulty.MEDIUM,
            duration = "2:55",
            coverImage = "cover_placeholder",
            lyricsWithNotes = listOf(
                LyricNote("He", "D4"),
                LyricNote("said", "D4"),
                LyricNote("Let's", "A4"),
                LyricNote("get", "C4"),
                LyricNote("out", "D4")
            )
        )
        Surface(color = MaterialTheme.colorScheme.background) {
            SongContent(
                song = mockSong,
                isPlaying = false,
                onPlayPauseClick = {},
                isLearningMode = true,
                onLearningModeClick = {},
                currentNoteIndex = 2,
                learningComplete = false
            )
        }
    }
}
