package com.example.harpapp.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class InstrumentStateTest {

    private fun string(index: Int): StringId = StringId.of(index)!!

    private fun pitch(raw: String): Pitch = (Pitch.parse(raw) as PitchParseResult.Valid).pitch

    @Test
    fun `stringsOf zwraca wszystkie struny danej nuty`() {
        assertEquals(listOf(0, 7, 14), HarpLayout.stringsOf(NoteName.C).map { it.index })
        assertEquals(listOf(1, 8), HarpLayout.stringsOf(NoteName.D).map { it.index })
        assertEquals(listOf(6, 13), HarpLayout.stringsOf(NoteName.B).map { it.index })
    }

    @Test
    fun `StringId istnieje tylko dla 0 do 14`() {
        assertNull(StringId.of(-1))
        assertNull(StringId.of(15))
        assertEquals(0, StringId.of(0)!!.index)
        assertEquals(14, StringId.of(14)!!.index)
        assertEquals(15, StringId.ALL.size)
    }

    @Test
    fun `strojenie bazowe zgodne z tabela note-mapping 2`() {
        val expectedMidi = listOf(48, 50, 52, 53, 55, 57, 59, 60, 62, 64, 65, 67, 69, 71, 72)
        StringId.ALL.forEach { id ->
            assertEquals("struna ${id.index}", expectedMidi[id.index], InstrumentState.DEFAULT.effectiveMidi(id))
        }
    }

    @Test
    fun `przelacznik A w gore podnosi strune 5 do A#3 (protokol 9_3)`() {
        val state = InstrumentState.DEFAULT.withLever(NoteName.A, Accidental.SHARP)

        assertEquals(58, state.effectiveMidi(string(5)))
        assertEquals(70, state.effectiveMidi(string(12)))
        assertEquals(55, state.effectiveMidi(string(4)))
    }

    @Test
    fun `transpozycja w gore daje G5 na strunie 11`() {
        val state = InstrumentState(octaveShift = OctaveShift.UP)

        assertEquals(79, state.effectiveMidi(string(11)))
    }

    @Test
    fun `stringFor zalezy od strojenia`() {
        assertNull(InstrumentState.DEFAULT.stringFor(pitch("G5")))
        assertEquals(string(11), InstrumentState(octaveShift = OctaveShift.UP).stringFor(pitch("G5")))
        assertEquals(string(4), InstrumentState.DEFAULT.stringFor(pitch("G3")))
        assertNull(InstrumentState.DEFAULT.stringFor(pitch("G#3")))
        assertEquals(
            string(4),
            InstrumentState.DEFAULT.withLever(NoteName.G, Accidental.SHARP).stringFor(pitch("Ab3"))
        )
    }

    @Test
    fun `zakres harfy wynika ze skrajnych ustawien`() {
        val lowest = InstrumentState(
            levers = NoteName.entries.associateWith { Accidental.FLAT },
            octaveShift = OctaveShift.DOWN
        )
        val highest = InstrumentState(
            levers = NoteName.entries.associateWith { Accidental.SHARP },
            octaveShift = OctaveShift.UP
        )

        assertEquals(HarpLayout.MIN_MIDI, StringId.ALL.minOf { lowest.effectiveMidi(it) })
        assertEquals(HarpLayout.MAX_MIDI, StringId.ALL.maxOf { highest.effectiveMidi(it) })
    }
}
