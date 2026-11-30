package com.example.harpapp.domain.model

data class TuningInfo(
    val description: LocalizedText,
    val notes: List<String>,
    val enharmonic: String?
)

data class LocalizedText(
    val pl: String,
    val en: String
) {
    fun forLanguage(language: String): String = if (language.startsWith("pl")) pl else en
}
