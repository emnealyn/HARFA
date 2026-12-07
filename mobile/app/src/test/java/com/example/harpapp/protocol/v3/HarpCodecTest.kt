package com.example.harpapp.protocol.v3

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HarpCodecTest {

    @Test
    fun everyMessageTypeHasValidVector() {
        val coveredTypes = TestVectors.all
            .filter { it.get("valid").asBoolean }
            .map { it.getAsJsonObject("decoded").get("type").asString }
            .toSet()

        assertEquals(MessageType.entries.map { it.name }.toSet(), coveredTypes)
    }

    @Test
    fun everyValidVectorFitsInDefaultMtu() {
        TestVectors.all
            .filter { it.get("valid").asBoolean && it.get("roundtrip").asBoolean }
            .forEach { assertTrue(it.get("name").asString, TestVectors.bytes(it).size <= HarpProtocol.MAX_FRAME_SIZE) }
    }

    @Test
    fun everyStatusCodeHasAttMapping() {
        val mappedStatuses = TestVectors.attMapping
            .mapNotNull { it.get("status").takeUnless { status -> status.isJsonNull }?.asString }
            .toSet()

        assertEquals(StatusCode.entries.map { it.name }.toSet(), mappedStatuses)
    }

    @Test
    fun everyStatusCodeFitsInAttApplicationRange() {
        StatusCode.entries.forEach { assertTrue(it.name, it.code <= StatusCode.MAX_CODE) }
    }

    @Test
    fun withdrawnAckCodeIsNotReused() {
        MessageType.WITHDRAWN_CODES.forEach { assertNull(MessageType.fromCode(it)) }
    }

    @Test
    fun frameVersionReadsFirstByteOfForeignFrame() {
        val v2Error = byteArrayOf(0x02, 0x11, 0x00, 0x00, 0x03, 0x01, 0x00, 0x01)

        assertEquals(2, HarpCodec.frameVersion(v2Error))
        assertEquals(DecodeResult.Failure(StatusCode.UNSUPPORTED_VERSION), HarpCodec.decode(v2Error))
    }

    @Test
    fun frameVersionOfEmptyFrameIsNull() {
        assertNull(HarpCodec.frameVersion(ByteArray(0)))
    }

    @Test
    fun securityErrorsAreRecognised() {
        assertTrue(AttErrors.isSecurityError(AttErrors.INSUFFICIENT_AUTHENTICATION))
        assertTrue(AttErrors.isSecurityError(AttErrors.INSUFFICIENT_ENCRYPTION))
        assertEquals(false, AttErrors.isSecurityError(AttErrors.fromStatus(StatusCode.NOT_READY)))
    }

    @Test(expected = IllegalArgumentException::class)
    fun attErrorRejectsStatusOutsideApplicationRange() {
        AttErrors.fromStatus(StatusCode.MAX_CODE + 1)
    }

    @Test(expected = IllegalArgumentException::class)
    fun encodeRejectsStringOutOfRange() {
        HarpCodec.encode(HarpMessage.StringEvent(seq = 0, sid = 1, stringId = 15, midi = 62, tMs = 0))
    }

    @Test(expected = IllegalArgumentException::class)
    fun encodeRejectsLedMaskOutsideStrings() {
        HarpCodec.encode(HarpMessage.LedSet(seq = 0, sid = 1, mask = 0x8000, mode = LedMode.STEADY))
    }

    @Test(expected = IllegalArgumentException::class)
    fun encodeRejectsSeqOutsideU8() {
        HarpCodec.encode(HarpMessage.LessonEnd(seq = 256, sid = 1))
    }

    @Test(expected = IllegalArgumentException::class)
    fun encodeRejectsSidOutsideU8() {
        HarpCodec.encode(HarpMessage.LessonEnd(seq = 0, sid = 256))
    }

    @Test(expected = IllegalArgumentException::class)
    fun encodeRejectsHelloWithoutSession() {
        HarpCodec.encode(
            HarpMessage.Hello(
                seq = 0,
                sid = SessionIds.NONE,
                protoMajor = HarpProtocol.VERSION_MAJOR,
                protoMinor = HarpProtocol.VERSION_MINOR
            )
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun encodeRejectsUnknownPauseValue() {
        HarpCodec.encode(HarpMessage.LessonPause(seq = 0, sid = 1, paused = 2))
    }
}
