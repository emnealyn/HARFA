package com.example.harpapp.data.catalog

import android.content.Context
import com.example.harpapp.data.catalog.dto.TuningCatalogDto
import com.example.harpapp.data.catalog.dto.TuningInfoDto
import com.example.harpapp.domain.model.CatalogKind
import com.google.gson.JsonObject

fun interface TuningCatalogDataSource {
    fun getTunings(): List<TuningCatalogDto?>
}

class AssetTuningCatalogDataSource(
    private val context: Context,
    private val fileName: String = "tunings.json"
) : TuningCatalogDataSource {
    override fun getTunings(): List<TuningCatalogDto?> =
        TuningCatalogParser.parse(readCatalogAsset(CatalogKind.TUNINGS) { context.assets.open(fileName) })
}

internal object TuningCatalogParser {
    fun parse(text: String): List<TuningCatalogDto?> = readCatalogEntries(text, CatalogKind.TUNINGS).map { entry ->
        val tuning = entry.takeIf { it.isJsonObject }?.asJsonObject ?: return@map null
        val id = tuning.get("id").catalogString() ?: return@map null
        val name = tuning.get("name").catalogString() ?: return@map null
        val type = tuning.get("type").catalogString() ?: return@map null
        val levers = tuning.get("levers")?.takeIf { it.isJsonObject }?.asJsonObject ?: return@map null
        val positions = levers.entrySet().associate { (key, value) ->
            key to (value.catalogString() ?: return@map null)
        }
        val info = tuning.get("info")?.takeIf { it.isJsonObject }?.asJsonObject?.toInfo()
        TuningCatalogDto(id, name, type, positions, info)
    }

    private fun JsonObject.toInfo(): TuningInfoDto? {
        val description = get("description")?.takeIf { it.isJsonObject }?.asJsonObject ?: return null
        val pl = description.get("pl").catalogString() ?: return null
        val en = description.get("en").catalogString() ?: return null
        val notes = get("notes")?.takeIf { it.isJsonArray }?.asJsonArray?.map {
            it.catalogString() ?: return null
        } ?: return null
        return TuningInfoDto(mapOf("pl" to pl, "en" to en), notes, get("enharmonic").catalogString())
    }
}
