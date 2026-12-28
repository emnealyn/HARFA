package com.example.harpapp.data.repository

import android.util.Log
import com.example.harpapp.data.catalog.CATALOG_LOG_TAG
import com.example.harpapp.data.catalog.TuningCatalogDataSource
import com.example.harpapp.data.catalog.diagnostic
import com.example.harpapp.data.catalog.toDomain
import com.example.harpapp.domain.model.CatalogErrorCode
import com.example.harpapp.domain.model.CatalogKind
import com.example.harpapp.domain.model.CatalogLoadException
import com.example.harpapp.domain.model.Tuning
import com.example.harpapp.domain.repository.TuningRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class TuningRepositoryImpl(
    private val catalogDataSource: TuningCatalogDataSource,
    private val logFailure: (String) -> Unit = { Log.e(CATALOG_LOG_TAG, it) },
    private val logWarning: (String) -> Unit = { Log.w(CATALOG_LOG_TAG, it) }
) : TuningRepository {

    private val tunings by lazy {
        try {
            loadTunings()
        } catch (failure: CatalogLoadException) {
            logFailure(failure.diagnostic())
            throw failure
        }
    }

    override suspend fun getTuning(tuningId: String): Tuning? =
        getTunings().firstOrNull { it.id == tuningId }

    override suspend fun getTunings(): List<Tuning> = withContext(Dispatchers.IO) { tunings }

    private fun loadTunings(): List<Tuning> {
        val entries = catalogDataSource.getTunings()
        if (entries.isEmpty()) throw CatalogLoadException(CatalogKind.TUNINGS, CatalogErrorCode.EMPTY)

        val duplicates = entries.mapNotNull { it?.id }.groupingBy { it }.eachCount().filterValues { it > 1 }
        val valid = entries.mapIndexedNotNull { index, entry ->
            val tuning = entry?.toDomain()?.takeUnless { it.id in duplicates }
            if (tuning == null) {
                val failure = CatalogLoadException(CatalogKind.TUNINGS, CatalogErrorCode.INVALID_DATA, index)
                logWarning(failure.diagnostic(event = "catalog_entry_ignored"))
            }
            tuning
        }
        if (valid.isEmpty()) throw CatalogLoadException(CatalogKind.TUNINGS, CatalogErrorCode.INVALID_DATA)
        return valid
    }
}
