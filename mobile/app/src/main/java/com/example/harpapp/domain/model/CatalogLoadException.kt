package com.example.harpapp.domain.model

enum class CatalogKind { SONGS, TUNINGS }

enum class CatalogErrorCode { MISSING_FILE, READ_FAILED, INVALID_FORMAT, EMPTY, INVALID_DATA }

class CatalogLoadException(
    val catalog: CatalogKind,
    val code: CatalogErrorCode,
    val entryIndex: Int? = null
) : IllegalStateException("${catalog.name.lowercase()}: ${code.name.lowercase()}")
