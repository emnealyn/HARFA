package com.example.harpapp.presentation.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.harpapp.R
import com.example.harpapp.domain.model.CatalogErrorCode

internal fun catalogErrorMessage(code: CatalogErrorCode): Int = when (code) {
    CatalogErrorCode.MISSING_FILE -> R.string.catalog_error_missing_file
    CatalogErrorCode.READ_FAILED -> R.string.catalog_error_read_failed
    CatalogErrorCode.INVALID_FORMAT -> R.string.catalog_error_invalid_format
    CatalogErrorCode.EMPTY -> R.string.catalog_error_empty
    CatalogErrorCode.INVALID_DATA -> R.string.catalog_error_invalid_data
}

@Composable
internal fun TuningCatalogErrorNotice(code: CatalogErrorCode, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Text(stringResource(R.string.tuning_catalog_unavailable), style = MaterialTheme.typography.titleSmall)
            Text(stringResource(catalogErrorMessage(code)), style = MaterialTheme.typography.bodyMedium)
            TextButton(onClick = onRetry) { Text(stringResource(R.string.retry)) }
        }
    }
}
