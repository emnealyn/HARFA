package com.example.harpapp.data.repository

import com.example.harpapp.data.catalog.TuningCatalogDataSource
import com.example.harpapp.data.catalog.dto.TuningCatalogDto
import com.example.harpapp.data.catalog.dto.TuningInfoDto
import com.example.harpapp.domain.model.Accidental
import com.example.harpapp.domain.model.CatalogErrorCode
import com.example.harpapp.domain.model.CatalogLoadException
import com.example.harpapp.domain.model.NoteName
import com.example.harpapp.domain.model.TuningType
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TuningRepositoryImplTest {

    private class FakeTuningCatalogDataSource(
        private val tunings: List<TuningCatalogDto>
    ) : TuningCatalogDataSource {
        override fun getTunings(): List<TuningCatalogDto> = tunings
    }

    private val warnings = mutableListOf<String>()
    private val failures = mutableListOf<String>()

    private fun levers(vararg changed: Pair<String, String>): Map<String, String> =
        NoteName.entries.associate { it.name to "NATURAL" } + changed

    private fun repository(vararg tunings: TuningCatalogDto) =
        TuningRepositoryImpl(FakeTuningCatalogDataSource(tunings.toList()), { failures += it }, { warnings += it })

    @Test
    fun `poprawny wpis katalogu mapuje sie na strojenie domenowe`() = runTest {
        val repo = repository(TuningCatalogDto("g-major", "G-dur", "MAJOR", levers("F" to "SHARP")))

        val tuning = repo.getTuning("g-major")!!

        assertEquals("G-dur", tuning.name)
        assertEquals(TuningType.MAJOR, tuning.type)
        assertEquals(Accidental.SHARP, tuning.levers[NoteName.F])
        assertEquals(NoteName.entries.toSet(), tuning.levers.keys)
        assertEquals(Accidental.SHARP, tuning.toInstrumentState().lever(NoteName.F))
    }

    @Test
    fun `informacje o strojeniu mapuja sie na model domenowy`() = runTest {
        val info = TuningInfoDto(
            description = mapOf("pl" to "Opis", "en" to "Description"),
            notes = listOf("G", "A", "B", "C", "D", "E", "F#"),
            enharmonic = null
        )
        val repo = repository(TuningCatalogDto("g-major", "G-dur", "MAJOR", levers("F" to "SHARP"), info))

        val tuningInfo = repo.getTuning("g-major")!!.info!!

        assertEquals("Opis", tuningInfo.description.forLanguage("pl"))
        assertEquals("Description", tuningInfo.description.forLanguage("en"))
        assertEquals("F#", tuningInfo.notes.last())
        assertNull(tuningInfo.enharmonic)
    }

    @Test
    fun `niepelne informacje nie odrzucaja strojenia`() = runTest {
        val info = TuningInfoDto(description = mapOf("pl" to "Opis"), notes = listOf("C"))
        val repo = repository(TuningCatalogDto("c-major", "C-dur", "MAJOR", levers(), info))

        val tuning = repo.getTuning("c-major")!!

        assertNull(tuning.info)
    }

    @Test
    fun `nieznane id zwraca null bez ostrzezenia`() = runTest {
        assertNull(repository(TuningCatalogDto("c-major", "C-dur", "MAJOR", levers())).getTuning("missing"))
        assertTrue(warnings.isEmpty())
    }

    @Test
    fun `katalog z samymi blednymi wpisami zwraca jawny blad`() = runTest {
        val repo = repository(TuningCatalogDto("x", "X", "LYDIAN", levers()))

        val failure = runCatching { repo.getTunings() }.exceptionOrNull() as CatalogLoadException

        assertEquals(CatalogErrorCode.INVALID_DATA, failure.code)
        assertEquals(listOf("event=catalog_entry_ignored catalog=tunings reason=invalid_data entry_index=0"), warnings)
        assertEquals(listOf("event=catalog_load_failed catalog=tunings reason=invalid_data"), failures)
    }

    @Test
    fun `bledna pozycja dzwigni zwraca null`() = runTest {
        val repo = repository(
            TuningCatalogDto("x", "X", "MAJOR", levers("F" to "DOUBLE_SHARP")),
            TuningCatalogDto("c-major", "C-dur", "MAJOR", levers())
        )

        assertNull(repo.getTuning("x"))
    }

    @Test
    fun `lista strojen pomija bledne wpisy i loguje ostrzezenie`() = runTest {
        val repo = repository(
            TuningCatalogDto("c-major", "C-dur", "MAJOR", levers()),
            TuningCatalogDto("x", "X", "LYDIAN", levers()),
            TuningCatalogDto("a-minor", "A-moll", "MINOR", levers())
        )

        assertEquals(listOf("c-major", "a-minor"), repo.getTunings().map { it.id })
        assertEquals(1, warnings.size)
    }

    @Test
    fun `niepelna mapa dzwigni zwraca null`() = runTest {
        val repo = repository(
            TuningCatalogDto("x", "X", "MAJOR", levers() - "B"),
            TuningCatalogDto("c-major", "C-dur", "MAJOR", levers())
        )

        assertNull(repo.getTuning("x"))
    }

    @Test
    fun `nieudane wczytanie mozna ponowic a poprawny katalog jest zapamietywany`() = runTest {
        var loads = 0
        val source = TuningCatalogDataSource {
            if (++loads == 1) emptyList() else listOf(TuningCatalogDto("c-major", "C-dur", "MAJOR", levers()))
        }
        val repo = TuningRepositoryImpl(source, logFailure = { failures += it })

        val failure = runCatching { repo.getTunings() }.exceptionOrNull() as CatalogLoadException
        assertEquals(CatalogErrorCode.EMPTY, failure.code)
        assertEquals("c-major", repo.getTuning("c-major")?.id)
        assertEquals(1, repo.getTunings().size)
        assertEquals(2, loads)
    }
}
