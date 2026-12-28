package com.example.harpapp.data.catalog

import com.example.harpapp.data.catalog.dto.TuningCatalogDto
import com.example.harpapp.data.catalog.dto.TuningInfoDto
import com.example.harpapp.domain.model.Accidental
import com.example.harpapp.domain.model.LocalizedText
import com.example.harpapp.domain.model.NoteName
import com.example.harpapp.domain.model.Tuning
import com.example.harpapp.domain.model.TuningInfo
import com.example.harpapp.domain.model.TuningType

fun TuningCatalogDto.toDomain(): Tuning? {
    if (id.isBlank() || name.isBlank()) return null
    val tuningType = enumOrNull<TuningType>(type) ?: return null
    val parsedLevers = levers.entries.associate { (note, position) ->
        (enumOrNull<NoteName>(note) ?: return null) to (enumOrNull<Accidental>(position) ?: return null)
    }
    if (parsedLevers.keys != NoteName.entries.toSet()) return null
    return Tuning(id, name, tuningType, parsedLevers, info?.toDomain())
}

fun TuningInfoDto.toDomain(): TuningInfo? {
    val texts = description ?: return null
    val pl = texts["pl"]?.takeIf { it.isNotBlank() } ?: return null
    val en = texts["en"]?.takeIf { it.isNotBlank() } ?: return null
    val parsedNotes = notes?.takeIf { it.size == NoteName.entries.size } ?: return null
    return TuningInfo(LocalizedText(pl, en), parsedNotes, enharmonic?.takeIf { it.isNotBlank() })
}

private inline fun <reified T : Enum<T>> enumOrNull(value: String): T? =
    enumValues<T>().firstOrNull { it.name == value }
