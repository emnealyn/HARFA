package com.example.harpapp.presentation.ui.components.song

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.harpapp.domain.model.LyricNote
import com.example.harpapp.domain.model.NoteState

private const val NOTES_PER_ROW = 5

@Composable
fun LyricsDisplay(
    lyrics: List<LyricNote>,
    modifier: Modifier = Modifier,
    currentNoteIndex: Int = -1,
    learningComplete: Boolean = false,
    isPaused: Boolean = false,
    scrollTrigger: Any? = null
) {
    val isLearning = currentNoteIndex >= 0
    val activeRow = if (isLearning && !learningComplete) currentNoteIndex / NOTES_PER_ROW else -1
    val bringIntoViewRequester = remember { BringIntoViewRequester() }

    LaunchedEffect(activeRow, isPaused, scrollTrigger) {
        if (activeRow < 0 || isPaused) return@LaunchedEffect
        withFrameNanos { }
        bringIntoViewRequester.bringIntoView()
    }

    Column(modifier = modifier) {
        lyrics.chunked(NOTES_PER_ROW).forEachIndexed { chunkIndex, chunk ->
            Row(
                modifier = if (chunkIndex == activeRow) {
                    Modifier.bringIntoViewRequester(bringIntoViewRequester)
                } else {
                    Modifier
                }
            ) {
                chunk.forEachIndexed { indexInChunk, _ ->
                    val globalIndex = chunkIndex * NOTES_PER_ROW + indexInChunk
                    val state = when {
                        !isLearning -> NoteState.UPCOMING
                        learningComplete || globalIndex < currentNoteIndex -> NoteState.DONE
                        globalIndex == currentNoteIndex -> NoteState.ACTIVE
                        else -> NoteState.UPCOMING
                    }
                    NoteItem(
                        item = lyrics[globalIndex],
                        state = state
                    )
                }
            }
            Spacer(modifier = Modifier.height(4.dp))
        }
    }
}
