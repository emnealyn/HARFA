package com.example.harpapp.presentation.ui.components.song

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import com.example.harpapp.R

@Composable
fun CompletedSongDialog(onDismiss: () -> Unit, onViewProgress: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(text = stringResource(R.string.congratulations))
        },
        text = {
            Text(stringResource(R.string.song_complete_great_job))
        },
        confirmButton = {
            Button(
                onClick = onDismiss
            ) {
                Text(stringResource(R.string.ok))
            }
        },
        dismissButton = {
            TextButton(onClick = onViewProgress) {
                Text(stringResource(R.string.view_progress))
            }
        }
    )
}

@Preview
@Composable
fun CompletedSongDialogPreview() {
    CompletedSongDialog(onDismiss = {}, onViewProgress = {})
}