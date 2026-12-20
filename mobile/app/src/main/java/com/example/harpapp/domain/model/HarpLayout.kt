package com.example.harpapp.domain.model

/** Stałe układu strun harfy (docs/note-mapping.md §2 i §5). */
object HarpLayout {
    /** Oktawa najniższej struny w obecnej konstrukcji (C3). */
    const val BASE_OCTAVE = 3

    /** Najniższy osiągalny dźwięk: B1 (C3, przełącznik −1, transpozycja −1). */
    const val MIN_MIDI = 35

    /** Najwyższy osiągalny dźwięk: C#6 (C5, przełącznik +1, transpozycja +1). */
    const val MAX_MIDI = 85

    /** Stopień gamy struny: 0 → C, 1 → D, …, 6 → B, 7 → C, … */
    fun noteNameOf(id: StringId): NoteName = NoteName.entries[id.index % NoteName.entries.size]

    fun stringsOf(name: NoteName): List<StringId> = StringId.ALL.filter { noteNameOf(it) == name }

    /** Dźwięk struny przy przełącznikach naturalnych i bez transpozycji. */
    fun basePitch(id: StringId, baseOctave: Int = BASE_OCTAVE): Pitch =
        Pitch(noteNameOf(id), Accidental.NATURAL, baseOctave + id.index / NoteName.entries.size)

    /** Czy dźwięk da się zagrać przy jakimkolwiek ustawieniu instrumentu. */
    fun isPlayable(pitch: Pitch): Boolean = pitch.midi in MIN_MIDI..MAX_MIDI
}
