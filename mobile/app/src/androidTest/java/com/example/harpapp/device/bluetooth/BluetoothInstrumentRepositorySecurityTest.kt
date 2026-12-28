package com.example.harpapp.device.bluetooth

import android.content.ContextWrapper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.harpapp.domain.model.ConnectionErrorCode
import com.example.harpapp.domain.model.ConnectionState
import com.example.harpapp.domain.model.InstrumentCommand
import com.example.harpapp.domain.model.InstrumentDevice
import com.example.harpapp.domain.model.InstrumentEvent
import com.example.harpapp.domain.model.NoteEvent
import com.example.harpapp.domain.model.SessionId
import com.example.harpapp.domain.model.StaleSessionException
import com.example.harpapp.domain.model.StringId
import com.example.harpapp.protocol.v3.AttErrors
import com.example.harpapp.protocol.v3.Capabilities
import com.example.harpapp.protocol.v3.DecodeResult
import com.example.harpapp.protocol.v3.HarpCodec
import com.example.harpapp.protocol.v3.HarpMessage
import com.example.harpapp.protocol.v3.StateRequestFlags
import com.example.harpapp.protocol.v3.StatusCode
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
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
    private val logs = CopyOnWriteArrayList<String>()
    private val context = object : ContextWrapper(InstrumentationRegistry.getInstrumentation().targetContext) {
        override fun getApplicationContext() = this
        override fun getSharedPreferences(name: String, mode: Int) =
            super.getSharedPreferences("ble_security_test_$name", mode)
    }
    private val repository = BluetoothInstrumentRepository(
        context,
        transport,
        diagnostics = BleDiagnostics { _, message -> logs += message }
    )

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
        assertTrue("event=ble_retrying stage=service_discovery reason=encryption_failed attempt=1 status=15" in logs)
        assertTrue("event=ble_connected stage=handshake attempt=2" in logs)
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
        assertFalse(logs.any { it.startsWith("event=ble_connection_lost") || it.startsWith("event=ble_connection_failed") })
    }

    @Test
    fun missingDeviceInfoPublishesTimeoutDuringHandshake() = runBlocking {
        transport.respondsToHello = false

        withTimeout(10_000) { repository.connect(device) }

        assertEquals(ConnectionErrorCode.TIMEOUT, awaitConnectionError())
        assertNull(repository.currentSession.value)
        assertTrue("event=ble_connection_failed stage=handshake reason=timeout attempt=1" in logs)
    }

    @Test
    fun connectionFailureOmitsDeviceDetailsFromUiStateAndLogs() = runBlocking {
        transport.onConnect = { throw IllegalArgumentException("Could not connect to $device") }

        repository.connect(device)

        val error = (repository.connectionState.first() as ConnectionState.ERROR).error
        assertEquals(ConnectionErrorCode.CONNECTION_FAILED, error.code)
        assertNull(error.detail)
        assertEquals(
            "event=ble_connection_failed stage=service_discovery reason=connection_failed attempt=1",
            logs.last()
        )
    }

    @Test
    fun unexpectedGattDisconnectEndsSessionAndLogsStatus() = runBlocking {
        repository.connect(device)
        val generation = checkNotNull(repository.currentSession.value).value

        transport.events.emit(TransportEvent.Disconnected(generation, BleGattConnectionException(8, 0)))
        withTimeout(5_000) { repository.connectionState.first { it == ConnectionState.DISCONNECTED } }

        assertNull(repository.currentSession.value)
        assertTrue("event=ble_connection_lost stage=connected reason=connection_failed attempt=1 status=8" in logs)
    }

    @Test
    fun gattDisconnectDuringHandshakePublishesConnectionError() = runBlocking {
        transport.respondsToHello = false
        val connecting = launch { repository.connect(device) }
        val (generation, _) = withTimeout(5_000) { transport.writeEvents.first() }

        transport.events.emit(TransportEvent.Disconnected(generation, BleGattConnectionException(8, 0)))

        assertEquals(ConnectionErrorCode.CONNECTION_FAILED, awaitConnectionError())
        withTimeout(5_000) { connecting.join() }
        assertNull(repository.currentSession.value)
        assertTrue("event=ble_connection_failed stage=handshake reason=connection_failed attempt=1 status=8" in logs)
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
    fun rejectedStateRequestLogsItsProtocolStatusInsteadOfAHandshakeFailure() = runBlocking {
        repository.connect(device)
        val generation = checkNotNull(repository.currentSession.value).value
        transport.onWrite = { _, message ->
            if (message is HarpMessage.StateRequest) {
                throw BleWriteResponseException(AttErrors.fromStatus(StatusCode.INVALID_ARGUMENT))
            }
        }
        transport.notify(generation, HarpMessage.StringEvent(2, 0, 48, 10))

        withTimeout(5_000) {
            while (logs.none { it.startsWith("event=ble_state_request_failed ") }) yield()
        }

        assertEquals(
            "event=ble_state_request_failed stage=command status=132 message_type=state_request protocol_status=invalid_argument",
            logs.single { it.startsWith("event=ble_state_request_failed ") }
        )
    }

    @Test
    fun invalidNotificationsKeepLastStateAndLogTheirReason() = runBlocking {
        repository.connect(device)
        val generation = checkNotNull(repository.currentSession.value).value
        val config = HarpMessage.ConfigState(1, 0, List(7) { 0 }, 2)
        val battery = HarpMessage.BatteryState(2, 80, 3900, 0)
        transport.notify(generation, config)
        transport.notify(generation, battery)
        withTimeout(5_000) { repository.batteryStatus.first { it?.percent == 80 } }

        val nextNote = async(start = CoroutineStart.UNDISPATCHED) {
            withTimeout(5_000) { repository.noteEvents.first() }
        }
        transport.notify(generation, config.copy(seq = 3, baseOctave = 255))
        val invalidBattery = HarpCodec.encode(battery.copy(seq = 4)).apply { this[4] = 101 }
        val note = HarpMessage.StringEvent(5, 0, 23, 54321)
        val invalidNote = HarpCodec.encode(note).apply { this[5] = 0xFF.toByte() }
        transport.events.emit(TransportEvent.Data(generation, invalidBattery))
        transport.events.emit(TransportEvent.Data(generation, invalidNote))
        transport.notify(generation, note.copy(seq = 6))

        assertEquals(23, nextNote.await().midi)
        assertEquals(2, repository.instrumentState.first().baseOctave)
        assertEquals(80, repository.batteryStatus.first()?.percent)
        assertTrue("event=ble_invalid_message stage=notification reason=base_octave message_type=config_state" in logs)
        assertTrue("event=ble_invalid_message stage=notification reason=battery_percent message_type=battery_state protocol_status=invalid_argument" in logs)
        assertTrue("event=ble_invalid_message stage=notification reason=midi_range message_type=string_event protocol_status=invalid_argument" in logs)
        assertFalse(logs.any { "54321" in it })
    }

    @Test
    fun blockedFailureCollectorDoesNotBlockStringEvents() = runBlocking {
        repository.connect(device)
        val generation = checkNotNull(repository.currentSession.value).value
        val releaseFailureCollector = CompletableDeferred<Unit>()
        val failureCollector = launch(start = CoroutineStart.UNDISPATCHED) {
            repository.events.collect { releaseFailureCollector.await() }
        }

        try {
            val notes = async(start = CoroutineStart.UNDISPATCHED) {
                withTimeout(5_000) { repository.noteEvents.take(20).toList() }
            }
            repeat(20) { index ->
                transport.notify(generation, HarpMessage.StringEvent(index + 1, 0, 48, index))
            }

            assertEquals((0 until 20).toList(), notes.await().map { it.timestampMs })
        } finally {
            releaseFailureCollector.complete(Unit)
            failureCollector.cancel()
        }
    }

    @Test
    fun internalErrorPublishesSessionFaultAndLogsOnlyProtocolStatus() = runBlocking {
        repository.connect(device)
        val session = checkNotNull(repository.currentSession.value)
        val fault = async(start = CoroutineStart.UNDISPATCHED) {
            withTimeout(5_000) { repository.events.first { it is InstrumentEvent.HardwareFault } }
        }
        val lessonInputs = async(start = CoroutineStart.UNDISPATCHED) {
            withTimeout(5_000) { repository.lessonInputs.take(3).toList() }
        }
        transport.notify(session.value, HarpMessage.StringEvent(1, 0, 48, 10))
        transport.notify(session.value, HarpMessage.Error(2, StatusCode.INTERNAL.code, 255, 255))
        transport.notify(session.value, HarpMessage.StringEvent(3, 0, 48, 20))

        assertEquals(InstrumentEvent.HardwareFault(session), fault.await())
        val string = checkNotNull(StringId.of(0))
        assertEquals(
            listOf(NoteEvent(string, 48, 10), InstrumentEvent.HardwareFault(session), NoteEvent(string, 48, 20)),
            lessonInputs.await()
        )
        assertEquals(session, repository.currentSession.value)
        assertEquals(
            "event=ble_instrument_error stage=notification message_type=error protocol_status=internal",
            logs.single { it.startsWith("event=ble_instrument_error ") }
        )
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
        @Volatile var respondsToHello = true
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
            if (message is HarpMessage.Hello && respondsToHello) {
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
