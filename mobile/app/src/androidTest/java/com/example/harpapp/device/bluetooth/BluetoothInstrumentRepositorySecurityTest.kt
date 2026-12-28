package com.example.harpapp.device.bluetooth

import android.content.ContextWrapper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.harpapp.domain.model.ConnectionErrorCode
import com.example.harpapp.domain.model.ConnectionState
import com.example.harpapp.domain.model.InstrumentCommand
import com.example.harpapp.domain.model.InstrumentDevice
import com.example.harpapp.domain.model.SessionId
import com.example.harpapp.domain.model.StaleSessionException
import com.example.harpapp.protocol.v3.AttErrors
import com.example.harpapp.protocol.v3.Capabilities
import com.example.harpapp.protocol.v3.DecodeResult
import com.example.harpapp.protocol.v3.HarpCodec
import com.example.harpapp.protocol.v3.HarpMessage
import com.example.harpapp.protocol.v3.StateRequestFlags
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CopyOnWriteArrayList

@RunWith(AndroidJUnit4::class)
class BluetoothInstrumentRepositorySecurityTest {
    private val transport = TestTransport()
    private val device = InstrumentDevice("HARFA test", "00:11:22:33:44:55")
    private val context = object : ContextWrapper(InstrumentationRegistry.getInstrumentation().targetContext) {
        override fun getApplicationContext() = this
        override fun getSharedPreferences(name: String, mode: Int) =
            super.getSharedPreferences("ble_security_test_$name", mode)
    }
    private val repository = BluetoothInstrumentRepository(context, transport)

    @After
    fun disconnect() = repository.disconnect()

    @Test
    fun cccdSecurityErrorReopensGattBeforeSendingHello() = runBlocking {
        transport.onConnect = { attempt ->
            if (attempt == 1) throw BleAttSecurityException(AttErrors.INSUFFICIENT_ENCRYPTION, "CCCD")
        }

        repository.connect(device)

        assertEquals(listOf(1L, 2L), transport.opened.toList())
        assertEquals(listOf(1L), transport.closed.toList())
        assertEquals(listOf(2L to HarpMessage.Hello(0, 3, 0)), transport.writes.toList())
        assertEquals(SessionId(2), repository.currentSession.value)
    }

    @Test
    fun securityErrorOnHelloStartsAHandshakeOnANewConnection() = runBlocking {
        transport.onWrite = { generation, _ ->
            if (generation == 1L) throw BleWriteResponseException(AttErrors.INSUFFICIENT_AUTHENTICATION)
        }

        repository.connect(device)

        assertEquals(listOf(1L, 2L), transport.opened.toList())
        assertEquals(listOf(1L), transport.closed.toList())
        assertEquals(listOf(1L to HarpMessage.Hello(0, 3, 0), 2L to HarpMessage.Hello(0, 3, 0)), transport.writes.toList())
        assertEquals(SessionId(2), repository.currentSession.value)
    }

    @Test
    fun securityErrorDuringCommandRecoversWithoutReplayingIt() = runBlocking {
        for (att in listOf(AttErrors.INSUFFICIENT_AUTHENTICATION, AttErrors.INSUFFICIENT_ENCRYPTION)) {
            repository.connect(device)
            val original = checkNotNull(repository.currentSession.value)
            transport.onWrite = { _, message ->
                if (message is HarpMessage.LessonStep) throw BleWriteResponseException(att)
            }
            val start = transport.writes.size

            val error = rejectLessonStep(original)
            val recovered = awaitNewSession(original)
            assertEquals(att, error.status)
            assertEquals(original.value, transport.closed.last())
            assertNotEquals(original, recovered)
            assertEquals(
                listOf(original.value to HarpMessage.LessonStep(1, 0, 1), recovered.value to HarpMessage.Hello(0, 3, 0)),
                transport.writes.drop(start)
            )
            assertTrue(runCatching { repository.send(InstrumentCommand.EndLesson, original) }.exceptionOrNull() is StaleSessionException)
            repository.disconnect()
        }
    }

    @Test
    fun repeatedSecurityErrorAfterStoredBondBeforeAConfirmedCommandReportsBondLost() = runBlocking {
        repository.connect(device)
        val original = checkNotNull(repository.currentSession.value)
        transport.onWrite = { _, message ->
            if (message is HarpMessage.LessonStep) throw BleWriteResponseException(AttErrors.INSUFFICIENT_ENCRYPTION)
        }
        rejectLessonStep(original)
        val recovered = awaitNewSession(original)

        rejectLessonStep(recovered)

        assertEquals(ConnectionErrorCode.BOND_LOST, awaitConnectionError())
        assertEquals(listOf(1L, 2L), transport.opened.toList())
        assertEquals(listOf(1L, 2L), transport.closed.toList())
        assertNull(repository.currentSession.value)
    }

    @Test
    fun repeatedSecurityErrorAfterFreshPairingKeepsEncryptionError() = runBlocking {
        transport.pairOnFirstConnect = true
        repository.connect(device)
        val original = checkNotNull(repository.currentSession.value)
        transport.onWrite = { _, message ->
            if (message is HarpMessage.LessonStep) throw BleWriteResponseException(AttErrors.INSUFFICIENT_ENCRYPTION)
        }
        rejectLessonStep(original)
        val recovered = awaitNewSession(original)

        rejectLessonStep(recovered)

        assertEquals(ConnectionErrorCode.ENCRYPTION_FAILED, awaitConnectionError())
        assertEquals(listOf(1L, 2L), transport.opened.toList())
        assertEquals(listOf(1L, 2L), transport.closed.toList())
        assertNull(repository.currentSession.value)
    }

    @Test
    fun aConfirmedCommandAllowsRecoveryFromALaterIndependentSecurityFailure() = runBlocking {
        repository.connect(device)
        var generation = checkNotNull(repository.currentSession.value)
        transport.onWrite = { _, message ->
            if (message is HarpMessage.LessonStep) throw BleWriteResponseException(AttErrors.INSUFFICIENT_ENCRYPTION)
        }
        repeat(2) {
            rejectLessonStep(generation)
            generation = awaitNewSession(generation)
            repository.send(InstrumentCommand.RequestState(StateRequestFlags.CONFIG), generation)
        }
        assertEquals(listOf(1L, 2L, 3L), transport.opened.toList())
        assertEquals(SessionId(3), repository.currentSession.value)
    }

    @Test
    fun repeatedCccdSecurityErrorAfterStoredBondReportsBondLost() = runBlocking {
        transport.onConnect = { throw BleAttSecurityException(AttErrors.INSUFFICIENT_AUTHENTICATION, "CCCD") }
        repository.connect(device)

        assertEquals(ConnectionErrorCode.BOND_LOST, awaitConnectionError())
        assertEquals(listOf(1L, 2L), transport.opened.toList())
        assertTrue(transport.writes.isEmpty())
    }

    @Test
    fun repeatedCccdSecurityErrorAfterFreshPairingKeepsEncryptionError() = runBlocking {
        transport.pairOnFirstConnect = true
        transport.onConnect = { throw BleAttSecurityException(AttErrors.INSUFFICIENT_AUTHENTICATION, "CCCD") }
        repository.connect(device)

        assertEquals(ConnectionErrorCode.ENCRYPTION_FAILED, awaitConnectionError())
        assertEquals(listOf(1L, 2L), transport.opened.toList())
        assertTrue(transport.writes.isEmpty())
    }

    @Test
    fun explicitKeyLossDuringRecoveryKeepsTheBondLostError() = runBlocking {
        transport.onConnect = { attempt ->
            if (attempt == 1) throw BleAttSecurityException(AttErrors.INSUFFICIENT_ENCRYPTION, "CCCD")
            throw BleBondLostException("Android reported missing keys")
        }
        repository.connect(device)

        assertEquals(ConnectionErrorCode.BOND_LOST, awaitConnectionError())
        assertEquals(listOf(1L, 2L), transport.opened.toList())
        assertTrue(transport.writes.isEmpty())
    }

    @Test
    fun userCanCancelAnAutomaticReconnect() = runBlocking {
        val restoring = CompletableDeferred<Unit>()
        val cancelled = CompletableDeferred<Unit>()
        repository.connect(device)
        val original = checkNotNull(repository.currentSession.value)
        transport.onWrite = { _, message ->
            if (message is HarpMessage.LessonStep) throw BleWriteResponseException(AttErrors.INSUFFICIENT_AUTHENTICATION)
        }
        transport.onConnect = {
            restoring.complete(Unit)
            try {
                awaitCancellation()
            } finally {
                cancelled.complete(Unit)
            }
        }
        rejectLessonStep(original)
        withTimeout(5_000) { restoring.await() }
        repository.disconnect()
        withTimeout(5_000) { cancelled.await() }

        assertEquals(ConnectionState.DISCONNECTED, repository.connectionState.first())
        assertNull(repository.currentSession.value)
        assertFalse(transport.writes.any { it.first == 2L })
    }

    @Test
    fun repositoryWritesStateRequestAfterNotificationSequenceGap() = runBlocking {
        repository.connect(device)
        val generation = checkNotNull(repository.currentSession.value).value
        transport.notify(generation, HarpMessage.StringEvent(2, 0, 48, 10))

        val request = withTimeout(5_000) { transport.writeEvents.first { it.second is HarpMessage.StateRequest } }
        assertEquals(generation to HarpMessage.StateRequest(1, StateRequestFlags.CONFIG or StateRequestFlags.BATTERY), request)
    }

    @Test
    fun securityRecoveryOutlivesTheCancelledStateRequestJob() = runBlocking {
        repository.connect(device)
        val original = checkNotNull(repository.currentSession.value)
        transport.onWrite = { _, message ->
            if (message is HarpMessage.StateRequest) throw BleWriteResponseException(AttErrors.INSUFFICIENT_ENCRYPTION)
        }
        transport.notify(original.value, HarpMessage.StringEvent(2, 0, 48, 10))

        val recovered = awaitNewSession(original)
        assertEquals(recovered.value to HarpMessage.Hello(0, 3, 0), transport.writes.last())
        assertEquals(listOf(original.value), transport.writes.filter { it.second is HarpMessage.StateRequest }.map { it.first })
    }

    @Test
    fun v2ErrorNotificationPublishesVersionErrorAndDisconnects() = runBlocking {
        repository.connect(device)
        val generation = checkNotNull(repository.currentSession.value).value
        transport.events.emit(TransportEvent.Data(generation, byteArrayOf(0x02, 0x11, 0, 0, 3, 1, 0, 1)))

        assertEquals(ConnectionErrorCode.UNSUPPORTED_PROTOCOL_VERSION, awaitConnectionError())
        assertEquals(listOf(generation), transport.closed.toList())
        assertNull(repository.currentSession.value)
    }

    private suspend fun rejectLessonStep(session: SessionId): BleAttSecurityException =
        runCatching { repository.send(InstrumentCommand.LessonStep(0, 1), session) }
            .exceptionOrNull() as BleAttSecurityException

    private suspend fun awaitNewSession(old: SessionId): SessionId = withTimeout(5_000) {
        repository.currentSession.first { it != null && it != old }!!
    }

    private suspend fun awaitConnectionError(): ConnectionErrorCode = withTimeout(5_000) {
        (repository.connectionState.first { it is ConnectionState.ERROR } as ConnectionState.ERROR).error.code
    }

    private class TestTransport : InstrumentTransport {
        override val events = MutableSharedFlow<TransportEvent>(extraBufferCapacity = 8)
        val writeEvents = MutableSharedFlow<Pair<Long, HarpMessage>>(replay = 4)
        val opened = CopyOnWriteArrayList<Long>()
        val closed = CopyOnWriteArrayList<Long>()
        val writes = CopyOnWriteArrayList<Pair<Long, HarpMessage>>()
        @Volatile var pairOnFirstConnect = false
        @Volatile var onConnect: suspend (Int) -> Unit = {}
        @Volatile var onWrite: (Long, HarpMessage) -> Unit = { _, _ -> }
        @Volatile private var generation: Long? = null

        override suspend fun connect(device: InstrumentDevice, generation: Long, onStage: (TransportConnectionStage) -> Unit) {
            this.generation = generation
            opened += generation
            if (pairOnFirstConnect && opened.size == 1) {
                onStage(TransportConnectionStage.PAIRING)
            }
            onStage(TransportConnectionStage.DISCOVERING_SERVICES)
            onConnect(opened.size)
            onStage(TransportConnectionStage.READY_FOR_HANDSHAKE)
        }

        override suspend fun send(generation: Long, bytes: ByteArray) {
            check(generation == this.generation)
            val message = (HarpCodec.decode(bytes) as DecodeResult.Success).message
            val write = generation to message
            writes += write
            writeEvents.emit(write)
            onWrite(generation, message)
            if (message is HarpMessage.Hello) {
                notify(generation, HarpMessage.DeviceInfo(0, 3, 0, 1, 0, 0, 1, 15, Capabilities.LEDS or Capabilities.LESSON or Capabilities.BATTERY, 42))
            }
        }

        suspend fun notify(generation: Long, message: HarpMessage) {
            events.emit(TransportEvent.Data(generation, HarpCodec.encode(message)))
        }

        override fun disconnect() {
            generation?.let { closed += it }
            generation = null
        }
    }
}
