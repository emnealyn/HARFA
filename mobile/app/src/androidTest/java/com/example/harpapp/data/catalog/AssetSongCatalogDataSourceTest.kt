package com.example.harpapp.data.catalog

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.harpapp.data.repository.TuningRepositoryImpl
import com.example.harpapp.domain.model.CatalogErrorCode
import com.example.harpapp.domain.model.CatalogKind
import com.example.harpapp.domain.model.CatalogLoadException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AssetSongCatalogDataSourceTest {

    private val context =
        InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun loadsBundledCatalog() {
        val songs = AssetSongCatalogDataSource(context).getSongs()

        assertTrue(songs.isNotEmpty())
        assertTrue(songs.all { it.id.isNotBlank() && it.title.isNotBlank() })
    }

    @Test
    fun reportsMissingCatalogFile() {
        val failure = assertThrows(CatalogLoadException::class.java) {
            AssetSongCatalogDataSource(context, "missing-songs.json").getSongs()
        }
        assertEquals(CatalogKind.SONGS, failure.catalog)
        assertEquals(CatalogErrorCode.MISSING_FILE, failure.code)
    }

    @Test
    fun bundledSongReferencesPointToValidTunings() = runBlocking {
        val tunings = TuningRepositoryImpl(AssetTuningCatalogDataSource(context)).getTunings()
        val tuningIds = tunings.map { it.id }.toSet()
        val songs = AssetSongCatalogDataSource(context).getSongs()

        assertTrue(tunings.isNotEmpty())
        assertTrue(songs.mapNotNull { it.tuningId }.all { it in tuningIds })
    }

    @Test
    fun reportsMissingTuningCatalogFile() {
        val failure = assertThrows(CatalogLoadException::class.java) {
            AssetTuningCatalogDataSource(context, "missing-tunings.json").getTunings()
        }
        assertEquals(CatalogKind.TUNINGS, failure.catalog)
        assertEquals(CatalogErrorCode.MISSING_FILE, failure.code)
    }
}
