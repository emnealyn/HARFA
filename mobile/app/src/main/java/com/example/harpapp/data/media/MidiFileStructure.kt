package com.example.harpapp.data.media

import java.io.DataInputStream
import java.io.EOFException
import java.io.InputStream

private const val HEADER_CHUNK = 0x4D546864 // MThd
private const val TRACK_CHUNK = 0x4D54726B // MTrk
private const val HEADER_FIELDS_SIZE = 6L

// Validate the Standard MIDI File container. MediaPlayer validates and decodes the track events.
internal fun hasValidMidiFileStructure(input: InputStream): Boolean {
    val midi = DataInputStream(input.buffered())
    val buffer = ByteArray(8_192)

    return try {
        if (midi.readInt() != HEADER_CHUNK) return false
        val headerSize = midi.readChunkSize()
        if (headerSize < HEADER_FIELDS_SIZE) return false

        val format = midi.readUnsignedShort()
        var tracksRemaining = midi.readUnsignedShort()
        val division = midi.readUnsignedShort()
        if (format !in 0..2 || tracksRemaining == 0 || (format == 0 && tracksRemaining != 1) || division == 0) {
            return false
        }
        midi.discardBytes(headerSize - HEADER_FIELDS_SIZE, buffer)

        while (tracksRemaining > 0) {
            val chunkType = midi.readInt()
            val chunkSize = midi.readChunkSize()
            if (chunkType == TRACK_CHUNK) {
                if (chunkSize == 0L) return false
                tracksRemaining--
            }
            midi.discardBytes(chunkSize, buffer)
        }
        true
    } catch (_: EOFException) {
        false
    }
}

private fun DataInputStream.readChunkSize(): Long = readInt().toLong() and 0xFFFF_FFFFL

private fun DataInputStream.discardBytes(size: Long, buffer: ByteArray) {
    var remaining = size
    while (remaining > 0) {
        val sizeToRead = minOf(remaining, buffer.size.toLong()).toInt()
        readFully(buffer, 0, sizeToRead)
        remaining -= sizeToRead
    }
}
