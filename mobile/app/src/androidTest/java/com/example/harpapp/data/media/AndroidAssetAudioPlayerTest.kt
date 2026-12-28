package com.example.harpapp.data.media

import android.content.ContextWrapper
import android.content.Intent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.harpapp.MainActivity
import com.example.harpapp.R
import com.example.harpapp.domain.model.AudioPlaybackError
import com.example.harpapp.domain.model.AudioPlaybackProgress
import com.example.harpapp.domain.model.AudioPlaybackState
import com.example.harpapp.domain.model.Difficulty
import com.example.harpapp.domain.model.Song
import com.example.harpapp.presentation.ui.screens.SongContent
import com.example.harpapp.presentation.ui.theme.HARPAppTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AndroidAssetAudioPlayerTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    private fun testAssetsContext() = object : ContextWrapper(instrumentation.targetContext) {
        override fun getApplicationContext() = this
        override fun getAssets() = instrumentation.context.assets
    }

    @Test
    fun reportsCorruptAndMissingFilesWithoutPlaybackProgress() = runBlocking {
        val player = AndroidAssetAudioPlayer(testAssetsContext())
        try {
            for ((file, reason) in listOf(
                "midi/corrupt.mid" to AudioPlaybackError.INVALID_MIDI,
                "midi/missing.mid" to AudioPlaybackError.MISSING_FILE
            )) {
                withContext(Dispatchers.Main) { player.toggle("test-song", file) {} }
                val error = withTimeout(5_000) { player.playbackState.first { it is AudioPlaybackState.Error } }
                assertEquals(AudioPlaybackState.Error(reason), error)
                assertEquals(AudioPlaybackProgress.EMPTY, player.playbackProgress.value)
                assertFalse(withContext(Dispatchers.Main) { player.seekTo(500L) })
            }
        } finally {
            withContext(Dispatchers.Main) { player.release() }
        }
    }

    @Test
    fun validBundledTrackCanPlayPauseAndSeek() = runBlocking {
        val activity = startSongHost()
        val player = AndroidAssetAudioPlayer(activity)
        val path = "midi/TESTSONG.MID"
        try {
            withContext(Dispatchers.Main) { player.toggle("test-song", path) {} }
            val ready = withTimeout(10_000) {
                player.playbackState.first { it is AudioPlaybackState.Playing || it is AudioPlaybackState.Error }
            }
            assertEquals(AudioPlaybackState.Playing(path), ready)
            withContext(Dispatchers.Main) {
                player.toggle("test-song", path) {}
                assertEquals(AudioPlaybackState.Paused(path), player.playbackState.value)
                val duration = player.playbackProgress.value.durationMs
                assertTrue(duration > 0L)
                assertTrue(player.seekTo(duration / 2))
                assertEquals(duration / 2, player.playbackProgress.value.positionMs)
            }
        } finally {
            withContext(Dispatchers.Main) {
                player.release()
                activity.finish()
            }
        }
    }

    @Test
    fun corruptFileShowsMessageInsteadOfPlaybackTimes() = runBlocking {
        val automation = instrumentation.uiAutomation
        val activity = startSongHost()
        val player = AndroidAssetAudioPlayer(testAssetsContext())
        val song = Song(
            id = "test-song", title = "Track error test", artist = "", difficulty = Difficulty.EASY,
            duration = "2:49", lyricsWithNotes = emptyList(), midiFilePath = "midi/corrupt.mid"
        )
        try {
            withContext(Dispatchers.Main) {
                activity.setContent {
                    val state by player.playbackState.collectAsState()
                    val progress by player.playbackProgress.collectAsState()
                    HARPAppTheme {
                        SongContent(
                            song = song,
                            isPlaying = state is AudioPlaybackState.Playing,
                            onPlayPauseClick = { player.toggle(song.id, "midi/corrupt.mid") {} },
                            isLearningMode = false,
                            onLearningModeClick = {},
                            isPreparingAudio = state is AudioPlaybackState.Preparing,
                            audioPlaybackError = (state as? AudioPlaybackState.Error)?.reason,
                            audioPlaybackProgress = progress
                        )
                    }
                }
                player.toggle(song.id, "midi/corrupt.mid") {}
            }

            val message = activity.getString(R.string.reference_track_invalid)
            var visibleText = emptyList<String>()
            val messageShown = withTimeoutOrNull(10_000) {
                do {
                    visibleText = automation.rootInActiveWindow?.visibleText().orEmpty()
                    if (visibleText.any { message in it }) return@withTimeoutOrNull true
                    delay(100)
                } while (true)
            }
            assertEquals("Visible text: $visibleText", true, messageShown)
            assertFalse(visibleText.any { "0:00" in it })
            assertFalse(visibleText.any { song.duration in it })
        } finally {
            withContext(Dispatchers.Main) {
                player.release()
                activity.finish()
            }
        }
    }

    private fun startSongHost(): MainActivity = instrumentation.startActivitySync(
        Intent(instrumentation.targetContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    ) as MainActivity

    private fun AccessibilityNodeInfo.visibleText(): List<String> =
        listOfNotNull(text?.toString(), contentDescription?.toString()) +
            (0 until childCount).flatMap { getChild(it)?.visibleText().orEmpty() }
}
