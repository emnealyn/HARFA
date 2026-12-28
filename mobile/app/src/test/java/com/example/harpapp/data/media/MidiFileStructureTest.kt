package com.example.harpapp.data.media

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MidiFileStructureTest {
    // A container with only an end-of-track marker, without any musical events.
    private val emptyTrack = byteArrayOf(
        0x4D, 0x54, 0x68, 0x64, 0, 0, 0, 6, 0, 0, 0, 1, 0, 96,
        0x4D, 0x54, 0x72, 0x6B, 0, 0, 0, 4, 0, 0xFF.toByte(), 0x2F, 0
    )

    @Test
    fun rejectsNonMidiAndTruncatedTrack() {
        assertFalse(hasValidMidiFileStructure("invalid file".byteInputStream()))
        assertFalse(hasValidMidiFileStructure(emptyTrack.copyOf(emptyTrack.size - 1).inputStream()))
    }

    @Test
    fun acceptsBundledMidiContainers() {
        val files = File("src/main/assets/midi").listFiles { file -> file.extension.equals("mid", ignoreCase = true) }
            .orEmpty()
        assertTrue(files.isNotEmpty())
        files.forEach { file ->
            assertTrue(file.name, file.inputStream().use(::hasValidMidiFileStructure))
        }
    }
}
