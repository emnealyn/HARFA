package com.example.harpapp.device.bluetooth

import com.example.harpapp.protocol.v3.AttErrors
import com.example.harpapp.protocol.v3.DecodeResult
import com.example.harpapp.protocol.v3.HarpCodec
import com.example.harpapp.protocol.v3.HarpMessage
import com.example.harpapp.protocol.v3.HarpProtocol
import com.example.harpapp.protocol.v3.StateRequestFlags
import com.example.harpapp.protocol.v3.StatusCode
import com.example.harpapp.protocol.v3.TestVectors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class HarpSessionTest {
    private val frames = mutableListOf<Pair<Long, ByteArray>>()
    private var onWrite: suspend (Long, HarpMessage) -> Unit = { _, _ -> }
    private val session = HarpSession { generation, frame ->
        frames += generation to frame
        onWrite(generation, decode(frame))
    }

    @Test
    fun handshakeWritesHelloV3AndWaitsForDeviceInfo() = runTest {
        val generation = session.openConnection()
        val handshake = async { session.start(generation) }
        runCurrent()
        assertArrayEquals(vector("hello_v3_0"), frames.single().second)
        assertFalse(handshake.isCompleted)

        val info = decode(vector("device_info_all_caps")) as HarpMessage.DeviceInfo
        receive(generation, info)
        assertEquals(info, handshake.await())
    }

    @Test
    fun earlyDeviceInfoAndFollowingNotificationAreAcceptedWhileHelloAwaitsCallback() = runTest {
        val confirmed = CompletableDeferred<Unit>()
        val generation = session.openConnection()
        onWrite = { _, _ -> confirmed.await() }
        val handshake = async { session.start(generation) }
        runCurrent()

        receive(generation, info())
        val config = decode(vector("config_state_natural"))
        assertEquals(HarpSessionEvent.Message(config), receive(generation, config))
        assertFalse(handshake.isCompleted)
        confirmed.complete(Unit)
        handshake.await()
        assertEquals(1, frames.size)
    }

    @Test
    fun successfulHelloCanBeRepeatedOnlyWhileWaitingForDeviceInfo() = runTest {
        val generation = session.openConnection()
        onWrite = { _, _ -> if (frames.size == 2) receive(generation, info()) }
        val handshake = async { session.start(generation) }
        runCurrent()
        advanceTimeBy(999)
        assertEquals(1, frames.size)
        advanceTimeBy(1)
        handshake.await()
        assertEquals(2, frames.size)
        assertTrue(frames.all { decode(it.second) is HarpMessage.Hello })
        assertTrue(runCatching { session.start(generation) }.exceptionOrNull() is IllegalStateException)
        assertTrue(runCatching { session.sendCommand(generation) { HarpMessage.Hello(it, 3, 0) } }.isFailure)
        assertEquals(2, frames.size)
        assertTrue(runCatching { session.openConnection() }.isFailure)
    }

    @Test
    fun missingDeviceInfoAllowsThreeFurtherHelloWritesThenFails() = runTest {
        val generation = session.openConnection()
        val failure = runCatching { session.start(generation) }.exceptionOrNull()
        assertTrue(failure is HarpHandshakeTimeoutException)
        assertEquals(4, frames.size)
        assertEquals(4000L, testScheduler.currentTime)
    }

    @Test
    fun writeTimeoutDuringHandshakeDoesNotRetryHello() = runTest {
        val generation = session.openConnection()
        onWrite = { _, _ ->
            delay(HarpProtocol.WRITE_RESPONSE_TIMEOUT_MS)
            throw BleWriteTimeoutException()
        }
        val failure = runCatching { session.start(generation) }.exceptionOrNull()
        assertTrue(failure is BleWriteTimeoutException)
        assertEquals(1, frames.size)
    }

    @Test
    fun commandWriteTimeoutStopsFurtherCommandsOnThatConnection() = runTest {
        val generation = connect()
        onWrite = { _, _ ->
            delay(HarpProtocol.WRITE_RESPONSE_TIMEOUT_MS)
            throw BleWriteTimeoutException()
        }
        val first = async { runCatching { session.sendCommand(generation, ::step) } }
        runCurrent()
        val queued = async { runCatching { session.sendCommand(generation, ::step) } }

        assertTrue(first.await().exceptionOrNull() is BleWriteTimeoutException)
        assertTrue(queued.await().exceptionOrNull() is CancellationException)
        assertEquals(listOf(0, 1), sequences())
    }

    @Test
    fun notReadyBeforeDeviceInfoRequestsNewHandshakeWithoutRetryingTheWrite() = runTest {
        val generation = session.openConnection()
        onWrite = { _, _ -> throw BleWriteResponseException(0x85) }
        val failure = runCatching { session.start(generation) }.exceptionOrNull() as HarpWriteRejectedException
        assertEquals(StatusCode.NOT_READY.code, failure.protocolStatus)
        assertEquals(WriteRejectionAction.NEW_HANDSHAKE, failure.action)
        assertEquals(1, frames.size)
        assertTrue(runCatching { session.start(generation) }.isFailure)

        session.reset()
        val newGeneration = connect()
        assertTrue(newGeneration > generation)
        assertEquals(listOf(generation, newGeneration), frames.map { it.first })
    }

    @Test
    fun commandCompletesOnlyWithWriteResultAndOneCommandIsInFlight() = runTest {
        val generation = connect()
        val confirmed = CompletableDeferred<Unit>()
        onWrite = { _, _ -> confirmed.await() }
        val first = async { session.sendCommand(generation, ::step) }
        val second = async { session.sendCommand(generation) { HarpMessage.LessonEnd(it) } }
        runCurrent()

        val reported = HarpMessage.Error(1, StatusCode.INTERNAL.code, 0xFF, 0xFF)
        assertEquals(HarpSessionEvent.Message(reported), receive(generation, reported))
        assertFalse(first.isCompleted)
        assertEquals(listOf(0, 1), sequences())

        confirmed.complete(Unit)
        first.await()
        second.await()
        assertEquals(listOf(0, 1, 2), sequences())
    }

    @Test
    fun applicationErrorsRejectTheCommandWithTheirMappedStatus() = runTest {
        val generation = connect()
        val nonFatal = listOf(
            StatusCode.UNKNOWN_TYPE, StatusCode.MALFORMED, StatusCode.INVALID_ARGUMENT,
            StatusCode.NOT_READY, StatusCode.BUSY, StatusCode.INTERNAL
        )
        for (status in nonFatal) {
            assertRejected(generation, AttErrors.fromStatus(status), status.code, WriteRejectionAction.REJECT)
        }
        assertRejected(generation, 0x88, 8, WriteRejectionAction.REJECT)
        assertRejected(generation, 0x9F, 31, WriteRejectionAction.REJECT)

        onWrite = { _, _ -> throw BleWriteResponseException(0x81) }
        val error = runCatching { session.sendCommand(generation, ::step) }.exceptionOrNull()
        assertTrue(error is HarpProtocolVersionException)
        assertEquals((0..9).toList(), sequences())
    }

    @Test
    fun stackErrorsUseTheirOwnRulesWithoutReportingSuccess() = runTest {
        val generation = connect()
        assertRejected(generation, 0x03, null, WriteRejectionAction.REJECT)
        assertRejected(generation, 0x0D, StatusCode.MALFORMED.code, WriteRejectionAction.REJECT)
        for (att in listOf(0x80, 0xA0)) {
            session.reset()
            val newGeneration = connect()
            assertRejected(newGeneration, att, null, WriteRejectionAction.DISCONNECT)
            val writesBefore = frames.size
            assertTrue(runCatching { session.sendCommand(newGeneration, ::step) }.exceptionOrNull() is CancellationException)
            assertEquals(writesBefore, frames.size)
        }
    }

    @Test
    fun attSecurityErrorsPreserveTheCodeAndStopWritesOnTheOldConnection() = runTest {
        for (att in listOf(0x05, 0x0F)) {
            val generation = connect()
            onWrite = { _, _ -> throw BleWriteResponseException(att) }
            val before = frames.size

            val failure = runCatching { session.sendCommand(generation, ::step) }.exceptionOrNull() as BleAttSecurityException
            assertEquals(att, failure.status)
            assertTrue(runCatching { session.sendCommand(generation, ::step) }.exceptionOrNull() is CancellationException)
            assertEquals(before + 1, frames.size)
            session.reset()
        }
    }

    @Test
    fun onlyARepeatedInternalErrorCallsForDisconnect() = runTest {
        val generation = connect()
        assertRejected(generation, 0x87, StatusCode.INTERNAL.code, WriteRejectionAction.REJECT)
        onWrite = { _, _ -> }
        session.sendCommand(generation, ::step)
        assertRejected(generation, 0x87, StatusCode.INTERNAL.code, WriteRejectionAction.REJECT)
        assertRejected(generation, 0x87, StatusCode.INTERNAL.code, WriteRejectionAction.DISCONNECT)
    }

    @Test
    fun commandSubmittedLaterAfterBusyGetsNewSequence() = runTest {
        val generation = connect()
        assertRejected(generation, 0x86, StatusCode.BUSY.code, WriteRejectionAction.REJECT)
        assertEquals(listOf(0, 1), sequences())
        onWrite = { _, _ -> }
        session.sendCommand(generation, ::step)
        assertEquals(listOf(0, 1, 2), sequences())
    }

    @Test
    fun disconnectCancelsInFlightCommandAndDropsTheQueuedCommandFromTheOldGeneration() = runTest {
        val oldGeneration = connect()
        onWrite = { _, _ -> awaitCancellation() }
        val pending = async { runCatching { session.sendCommand(oldGeneration, ::step) } }
        runCurrent()
        val queued = async { runCatching { session.sendCommand(oldGeneration) { HarpMessage.LessonEnd(it) } } }
        runCurrent()
        session.reset()

        val newGeneration = connect()
        assertTrue(newGeneration > oldGeneration)
        assertTrue(pending.await().exceptionOrNull() is CancellationException)
        assertTrue(queued.await().exceptionOrNull() is HarpStaleSessionException)
        assertEquals(HarpSessionEvent.Ignored, receive(oldGeneration, info()))
        session.sendCommand(newGeneration) { HarpMessage.LessonStart(it, 3) }
        session.sendCommand(newGeneration) { HarpMessage.LessonStep(it, index = 1, mask = 1 shl 4) }
        assertEquals(listOf(0, 1, 0, 1, 2), sequences())
        assertEquals(
            listOf(HarpMessage.LessonStart(1, 3), HarpMessage.LessonStep(2, 1, 1 shl 4)),
            frames.takeLast(2).map { decode(it.second) }
        )
    }

    @Test
    fun checksVersionOfEveryNotificationBeforeDecodingIncludingShortFrames() = runTest {
        val generation = connect()
        assertEquals(HarpSessionEvent.InvalidFrame(StatusCode.MALFORMED), session.handleIncoming(generation, byteArrayOf()))
        val wrongVersion = session.handleIncoming(generation, byteArrayOf(2)) as HarpSessionEvent.UnsupportedVersion
        assertEquals(2, wrongVersion.error.version)
        assertTrue(runCatching { session.sendCommand(generation, ::step) }.exceptionOrNull() is HarpProtocolVersionException)
        assertEquals(1, frames.size)
    }

    @Test
    fun v2ErrorFrameEndsHandshakeWithVersionDetails() = runTest {
        val generation = session.openConnection()
        val handshake = async { runCatching { session.start(generation) } }
        runCurrent()
        val event = session.handleIncoming(generation, vector("invalid_unsupported_version_2_error_frame"))
        val error = (event as HarpSessionEvent.UnsupportedVersion).error
        assertEquals(2, error.version)
        assertEquals(error, handshake.await().exceptionOrNull())
        assertEquals(1, frames.size)
    }

    @Test
    fun sequenceGapReportsTheMissingRangeAndNormalWrapDoesNotReportAGap() = runTest {
        val generation = connect()
        val tooLate = HarpMessage.StringEvent(254, 5, 58, 1250)
        assertEquals(HarpSessionEvent.Message(tooLate, SequenceGap(1, 254)), receive(generation, tooLate))
        for (seq in listOf(255, 0, 1)) {
            val next = tooLate.copy(seq = seq)
            assertNull((receive(generation, next) as HarpSessionEvent.Message).sequenceGap)
        }
        session.sendCommand(generation) { HarpMessage.StateRequest(it, StateRequestFlags.CONFIG) }
        assertEquals(HarpMessage.StateRequest(1, StateRequestFlags.CONFIG), decode(frames.last().second))
    }

    private suspend fun connect(): Long {
        val generation = session.openConnection()
        onWrite = { _, _ -> receive(generation, info()) }
        session.start(generation)
        onWrite = { _, _ -> }
        return generation
    }

    private suspend fun assertRejected(generation: Long, att: Int, status: Int?, action: WriteRejectionAction) {
        onWrite = { _, _ -> throw BleWriteResponseException(att) }
        val writesBefore = frames.size
        val failure = runCatching { session.sendCommand(generation, ::step) }.exceptionOrNull() as HarpWriteRejectedException
        assertEquals(att, (failure.cause as BleWriteResponseException).status)
        assertEquals(status, failure.protocolStatus)
        assertEquals(action, failure.action)
        assertEquals(writesBefore + 1, frames.size)
    }

    private fun receive(generation: Long, message: HarpMessage): HarpSessionEvent =
        session.handleIncoming(generation, HarpCodec.encode(message))

    private fun sequences() = frames.map { decode(it.second).seq }

    private fun step(seq: Int) = HarpMessage.LessonStep(seq, 1, 1)

    private fun info() = decode(vector("device_info_all_caps")) as HarpMessage.DeviceInfo

    private fun decode(frame: ByteArray) = (HarpCodec.decode(frame) as DecodeResult.Success).message

    private fun vector(name: String) = TestVectors.bytes(TestVectors.all.single { it.get("name").asString == name })
}
