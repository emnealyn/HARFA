package com.example.harpapp.data.catalog

import com.example.harpapp.domain.model.CatalogErrorCode
import com.example.harpapp.domain.model.CatalogKind
import com.example.harpapp.domain.model.CatalogLoadException
import com.google.gson.GsonBuilder
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonParseException
import com.google.gson.Strictness
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream

private val catalogGson = GsonBuilder().setStrictness(Strictness.STRICT).create()

internal fun readCatalogAsset(catalog: CatalogKind, open: () -> InputStream): String {
    val stream = try {
        open()
    } catch (_: FileNotFoundException) {
        throw CatalogLoadException(catalog, CatalogErrorCode.MISSING_FILE)
    } catch (_: IOException) {
        throw CatalogLoadException(catalog, CatalogErrorCode.READ_FAILED)
    } catch (_: SecurityException) {
        throw CatalogLoadException(catalog, CatalogErrorCode.READ_FAILED)
    }
    return try {
        stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
    } catch (_: IOException) {
        throw CatalogLoadException(catalog, CatalogErrorCode.READ_FAILED)
    }
}

internal fun readCatalogEntries(text: String, catalog: CatalogKind): JsonArray {
    if (text.isBlank()) throw CatalogLoadException(catalog, CatalogErrorCode.EMPTY)

    val root = try {
        catalogGson.fromJson(text, JsonElement::class.java)
    } catch (_: JsonParseException) {
        throw CatalogLoadException(catalog, CatalogErrorCode.INVALID_FORMAT)
    }
    if (root?.isJsonArray != true) throw CatalogLoadException(catalog, CatalogErrorCode.INVALID_DATA)
    val entries = root.asJsonArray
    if (entries.isEmpty) throw CatalogLoadException(catalog, CatalogErrorCode.EMPTY)
    return entries
}

internal fun JsonElement?.catalogString(): String? =
    this?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString

internal fun CatalogLoadException.diagnostic(event: String = "catalog_load_failed"): String = buildString {
    append("event=$event catalog=${catalog.name.lowercase()} reason=${code.name.lowercase()}")
    entryIndex?.let { append(" entry_index=$it") }
}

internal const val CATALOG_LOG_TAG = "HarfaCatalog"
