package com.example.harpapp.data.catalog

import android.content.Context
import com.example.harpapp.data.catalog.dto.LyricNoteDto
import com.example.harpapp.data.catalog.dto.SongCatalogDto
import com.example.harpapp.domain.model.CatalogErrorCode
import com.example.harpapp.domain.model.CatalogKind
import com.example.harpapp.domain.model.CatalogLoadException
import com.example.harpapp.domain.model.Difficulty
import com.google.gson.JsonObject

interface SongCatalogDataSource {
    fun getSongs(): List<SongCatalogDto>
    fun getSong(songId: String): SongCatalogDto?
}

class AssetSongCatalogDataSource(
    private val context: Context,
    private val fileName: String = "songs.json"
) : SongCatalogDataSource {

    private val loadedSongs: List<SongCatalogDto> by lazy {
        SongCatalogParser.parse(readCatalogAsset(CatalogKind.SONGS) { context.assets.open(fileName) })
    }

    override fun getSongs(): List<SongCatalogDto> = loadedSongs

    override fun getSong(songId: String): SongCatalogDto? = loadedSongs.firstOrNull { it.id == songId }
}

internal object SongCatalogParser {
    fun parse(text: String): List<SongCatalogDto> {
        val ids = mutableSetOf<String>()
        return readCatalogEntries(text, CatalogKind.SONGS).mapIndexed { index, entry ->
            val song = entry.takeIf { it.isJsonObject }?.asJsonObject ?: invalidEntry(index)
            val id = song.text("id")?.takeIf { it.isNotBlank() } ?: invalidEntry(index)
            val title = song.text("title")?.takeIf { it.isNotBlank() } ?: invalidEntry(index)
            if (!ids.add(id)) invalidEntry(index)

            val difficulty = song.get("difficulty")?.takeUnless { it.isJsonNull }?.let { value ->
                Difficulty.entries.firstOrNull { it.name.equals(value.catalogString(), ignoreCase = true) }
                    ?: invalidEntry(index)
            } ?: Difficulty.EASY
            val lyrics = song.get("lyricsWithNotes")?.takeIf { it.isJsonArray }?.asJsonArray
                ?: invalidEntry(index)

            SongCatalogDto(
                id = id,
                title = title,
                artist = song.text("artist").orEmpty(),
                difficulty = difficulty.name,
                duration = song.text("duration").orEmpty(),
                midiFilePath = song.text("midiFilePath"),
                coverImage = song.text("coverImage"),
                lyricsWithNotes = lyrics.map { rawNote ->
                    val note = rawNote.takeIf { it.isJsonObject }?.asJsonObject ?: invalidEntry(index)
                    LyricNoteDto(note.text("syllable").orEmpty(), note.text("note").orEmpty())
                },
                tuningId = song.text("tuningId")?.takeIf { it.isNotBlank() }
            )
        }
    }

    private fun invalidEntry(index: Int): Nothing =
        throw CatalogLoadException(CatalogKind.SONGS, CatalogErrorCode.INVALID_DATA, index)

    private fun JsonObject.text(name: String): String? = get(name).catalogString()
}
