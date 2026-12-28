package com.example.harpapp.data.catalog

import com.example.harpapp.domain.model.CatalogErrorCode
import com.example.harpapp.domain.model.CatalogKind
import com.example.harpapp.domain.model.CatalogLoadException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException
import java.io.InputStream

class SongCatalogParserTest {

    private fun parse(json: String) = SongCatalogParser.parse(json)

    @Test
    fun `rozroznia zly JSON pusty katalog i niepoprawne dane utworu`() {
        val cases = listOf(
            "[{" to CatalogErrorCode.INVALID_FORMAT,
            "[{id: 'a'}]" to CatalogErrorCode.INVALID_FORMAT,
            "[]" to CatalogErrorCode.EMPTY,
            "{}" to CatalogErrorCode.INVALID_DATA,
            """[{"id":42,"title":"A","lyricsWithNotes":[]}]""" to CatalogErrorCode.INVALID_DATA,
            """[{"id":"a","title":"A","difficulty":"EXPERT","lyricsWithNotes":[]}]""" to CatalogErrorCode.INVALID_DATA
        )
        for ((json, reason) in cases) {
            assertEquals(reason, assertThrows(CatalogLoadException::class.java) { parse(json) }.code)
        }
    }

    @Test
    fun `powtorzone id wskazuje wadliwy wpis`() {
        val song = """{"id":"a","title":"A","lyricsWithNotes":[]}"""

        val failure = assertThrows(CatalogLoadException::class.java) { parse("[$song,$song]") }

        assertEquals(CatalogErrorCode.INVALID_DATA, failure.code)
        assertEquals(1, failure.entryIndex)
    }

    @Test
    fun `metadane o zlym typie wskazuja wadliwy wpis`() {
        val metadata = mapOf(
            "artist" to "true",
            "duration" to "42",
            "midiFilePath" to "{}",
            "coverImage" to "[]",
            "tuningId" to "7"
        )
        val firstSong = """{"id":"a","title":"A","lyricsWithNotes":[]}"""

        for ((key, value) in metadata) {
            val json = """[$firstSong,{"id":"b","title":"B","lyricsWithNotes":[],"$key":$value}]"""
            val failure = assertThrows(CatalogLoadException::class.java) { parse(json) }

            assertEquals(key, CatalogErrorCode.INVALID_DATA, failure.code)
            assertEquals(key, 1, failure.entryIndex)
        }
    }

    @Test
    fun `opcjonalne metadane moga miec wartosc null`() {
        val song = parse(
            """[{"id":"a","title":"A","artist":null,"duration":null,"midiFilePath":null,
                "coverImage":null,"tuningId":null,"lyricsWithNotes":[]}]"""
        ).single()

        assertEquals("", song.artist)
        assertEquals("", song.duration)
        assertNull(song.midiFilePath)
        assertNull(song.coverImage)
        assertNull(song.tuningId)
    }

    @Test
    fun `blad strumienia jest bledem odczytu a nie bledem formatu`() {
        val failure = assertThrows(CatalogLoadException::class.java) {
            readCatalogAsset(CatalogKind.SONGS) {
                object : InputStream() {
                    override fun read(): Int = throw IOException("Read interrupted")
                }
            }
        }

        assertEquals(CatalogErrorCode.READ_FAILED, failure.code)
    }

    @Test
    fun `parser zachowuje tuningId utworu`() {
        val songs = parse(
            """[{"id":"a","title":"A","tuningId":"e-minor","lyricsWithNotes":[{"syllable":"la","note":"E4"}]}]"""
        )

        assertEquals("e-minor", songs.single().tuningId)
    }

    @Test
    fun `brak lub pusty tuningId daje null`() {
        val songs = parse(
            """[
              {"id":"a","title":"A","lyricsWithNotes":[]},
              {"id":"b","title":"B","tuningId":"  ","lyricsWithNotes":[]}
            ]"""
        )

        assertNull(songs[0].tuningId)
        assertNull(songs[1].tuningId)
    }

    /** Regresja: merge HARFA-20 gubil tuningId, przez co ekran harfy nie pokazywal flag ani oktawy. */
    @Test
    fun `kazdy utwor z bundlowanego katalogu ma tuningId`() {
        val songs = parse(File("src/main/assets/songs.json").readText())

        assertTrue(songs.isNotEmpty())
        songs.forEach { song ->
            assertTrue("${song.id} nie ma tuningId", !song.tuningId.isNullOrBlank())
        }
    }
}
