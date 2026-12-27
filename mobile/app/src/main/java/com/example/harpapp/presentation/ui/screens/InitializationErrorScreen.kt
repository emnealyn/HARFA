package com.example.harpapp.presentation.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.harpapp.R
import com.example.harpapp.initialization.AppInitializationState
import com.example.harpapp.presentation.ui.components.catalogErrorMessage

@Composable
fun InitializationErrorScreen(
    error: AppInitializationState.Error,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            text = stringResource(R.string.initialization_error_title),
            style = MaterialTheme.typography.headlineSmall,
            textAlign = TextAlign.Center
        )
        Text(
            text = stringResource(
                if (error is AppInitializationState.Error.Catalog) R.string.song_catalog_unavailable
                else R.string.initialization_error_message
            ),
            modifier = Modifier.padding(top = 12.dp),
            textAlign = TextAlign.Center
        )
        if (error is AppInitializationState.Error.Catalog) {
            Text(
                text = stringResource(catalogErrorMessage(error.code)),
                modifier = Modifier.padding(top = 8.dp),
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center
            )
        }
        Button(
            onClick = onRetry,
            modifier = Modifier.padding(top = 24.dp)
        ) {
            Text(text = stringResource(R.string.retry_initialization))
        }
    }
}
