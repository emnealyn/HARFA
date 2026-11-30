package com.example.harpapp.data.catalog.dto

data class TuningCatalogDto(
    val id: String = "",
    val name: String = "",
    val type: String = "",
    val levers: Map<String, String> = emptyMap(),
    val info: TuningInfoDto? = null
)

data class TuningInfoDto(
    val description: Map<String, String>? = null,
    val notes: List<String>? = null,
    val enharmonic: String? = null
)
