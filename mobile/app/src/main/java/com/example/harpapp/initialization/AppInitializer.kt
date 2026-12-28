package com.example.harpapp.initialization

import android.util.Log
import com.example.harpapp.data.catalog.CATALOG_LOG_TAG
import com.example.harpapp.data.catalog.SongCatalogDataSource
import com.example.harpapp.data.catalog.diagnostic
import com.example.harpapp.domain.model.CatalogErrorCode
import com.example.harpapp.domain.model.CatalogKind
import com.example.harpapp.domain.model.CatalogLoadException

class AppInitializer(
    private val catalogDataSource: SongCatalogDataSource,
    private val logFailure: (String) -> Unit = { Log.e(CATALOG_LOG_TAG, it) }
) {
    fun initialize(): AppInitializationState {
        return try {
            if (catalogDataSource.getSongs().isEmpty()) {
                throw CatalogLoadException(CatalogKind.SONGS, CatalogErrorCode.EMPTY)
            }
            AppInitializationState.Ready
        } catch (failure: CatalogLoadException) {
            logFailure(failure.diagnostic())
            AppInitializationState.Error.Catalog(failure.code)
        }
    }
}
