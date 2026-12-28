package com.example.harpapp.device.bluetooth

import android.content.Context
import com.example.harpapp.device.bluetooth.BleDiagnostics.Event
import com.example.harpapp.device.bluetooth.BleDiagnostics.Stage
import com.example.harpapp.domain.model.BatteryStatus
import com.example.harpapp.domain.model.ConnectionError
import com.example.harpapp.domain.model.ConnectionErrorCode
import com.example.harpapp.domain.model.ConnectionState
import com.example.harpapp.domain.model.ConnectionStateMachine
import com.example.harpapp.domain.model.InstrumentCapabilities
import com.example.harpapp.domain.model.InstrumentCommand
import com.example.harpapp.domain.model.InstrumentDevice
import com.example.harpapp.domain.model.InstrumentEvent
import com.example.harpapp.domain.model.InstrumentState
import com.example.harpapp.domain.model.SessionId
import com.example.harpapp.domain.model.StaleSessionException
import com.example.harpapp.domain.repository.InstrumentRepository
import com.example.harpapp.domain.model.isOperationInProgress
import com.example.harpapp.protocol.v3.HarpMessage
import com.example.harpapp.protocol.v3.HarpProtocol
import com.example.harpapp.protocol.v3.LessonPauseCode
import com.example.harpapp.protocol.v3.MessageType
import com.example.harpapp.protocol.v3.NotificationIssue
import com.example.harpapp.protocol.v3.StateRequestFlags
import com.example.harpapp.protocol.v3.StatusCode
import com.example.harpapp.protocol.v3.Capabilities
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.concurrent.atomic.AtomicReference

class BluetoothInstrumentRepository internal constructor(
    context: Context,
    private val transport: InstrumentTransport = BleGattInstrumentTransport(context),
    private val scanner: BleInstrumentScanner = BleInstrumentScanner(context),
    private val diagnostics: BleDiagnostics = BleDiagnostics()
) : InstrumentRepository {

    private val appContext = context.applicationContext
    private val preferences = appContext.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val connectionLock = Any()
    private val session = HarpSession(transport::send)
    private val stateMachine = ConnectionStateMachine()
    private val activeOperation = AtomicReference<Job?>(null)
    private val eventStream = InstrumentEventStream()
    private val deviceCapabilities = MutableStateFlow<Int?>(null)
    override val capabilities: Flow<InstrumentCapabilities> =
        deviceCapabilities.map { it?.let(::instrumentCapabilitiesOf) ?: InstrumentCapabilities.NONE }
    private val _currentSession = MutableStateFlow<SessionId?>(null)
    override val currentSession: StateFlow<SessionId?> = _currentSession.asStateFlow()
    private var activeDevice: InstrumentDevice? = null
    private var connectionAttempt = 0
    private var securityRecoveryAttempted = false
    private var pairingStartedForCurrentConnection = false
    private var securityRecoveryStartedFromStoredBond = false
    private var stateRecoveryRequested = false
    private var stateRecoveryJob: Job? = null

    private val _connectionState = MutableStateFlow(stateMachine.state)
    override val connectionState: Flow<ConnectionState> = _connectionState.asStateFlow()

    private val _connectedDeviceName = MutableStateFlow(
        preferences.getString(LAST_DEVICE_NAME_KEY, null)
    )
    override val connectedDeviceName: Flow<String?> = _connectedDeviceName.asStateFlow()

    private val _connectedDeviceId = MutableStateFlow<Long?>(
        if (preferences.contains(LAST_DEVICE_ID_KEY)) {
            preferences.getLong(LAST_DEVICE_ID_KEY, 0L)
        } else {
            null
        }
    )
    override val connectedDeviceId: Flow<Long?> = _connectedDeviceId.asStateFlow()

    private val _discoveredDevices = MutableStateFlow<List<InstrumentDevice>>(emptyList())
    override val discoveredDevices: Flow<List<InstrumentDevice>> =
        _discoveredDevices.asStateFlow()

    private val _events = MutableSharedFlow<InstrumentEvent>(extraBufferCapacity = 16)
    override val events: Flow<InstrumentEvent> = _events

    override val lessonInputs = eventStream.lessonInputs
    override val instrumentState: Flow<InstrumentState> = eventStream.instrumentState
    override val configurationKnown: Flow<Boolean> = eventStream.configurationKnown

    override val batteryStatus: Flow<BatteryStatus?> = combine(
        _connectionState,
        deviceCapabilities,
        eventStream.batteryStatus
    ) { connection, capabilities, status ->
        status.takeIf {
            connection == ConnectionState.CONNECTED &&
                    capabilities != null &&
                    capabilities and Capabilities.BATTERY != 0
        }
    }

    init {
        ioScope.launch(start = CoroutineStart.UNDISPATCHED) {
            transport.events.collect { event ->
                when (event) {
                    is TransportEvent.Data -> handleFrame(event)
                    is TransportEvent.Disconnected -> handleTransportDisconnected(event)
                }
            }
        }
    }

    override suspend fun scanForDevices() {
        awaitPreviousOperation("scanning")
        runExclusive("scanning") {
            stateMachine.startScanning()
            publishState()

            try {
                _discoveredDevices.value = scanner.scan()
                transitionTo(ConnectionState.DISCONNECTED)
            } catch (exception: CancellationException) {
                transitionTo(ConnectionState.DISCONNECTED)
                throw exception
            } catch (exception: Exception) {
                fail(
                    failureState(exception, ConnectionErrorCode.SCAN_FAILED),
                    exception,
                    event = Event.SCAN_FAILED,
                    stage = Stage.SCAN
                )
                throw exception
            }
        }
    }

    override suspend fun connect(device: InstrumentDevice) {
        if (_connectionState.value == ConnectionState.CONNECTED) disconnect()

        awaitPreviousOperation("connecting", cancelScanning = true)
        runExclusive("connecting") {
            val generation = synchronized(connectionLock) {
                resetSecurityRecovery()
                connectionAttempt = 0
                openConnection(device)
            }
            connectWithRecovery(device, generation)
        }
    }

    private suspend fun connectWithRecovery(device: InstrumentDevice, initialGeneration: Long) {
        var generation = initialGeneration
        var handshakeRestarted = false
        try {
            while (true) {
                try {
                    connectAndHandshake(device, generation)
                    return
                } catch (exception: BleAttSecurityException) {
                    generation = synchronized(connectionLock) {
                        requireCurrentConnection(generation)
                        terminalSecurityFailure(exception)?.let { throw it }
                        reopenConnection(device, exception, connectionStage())
                    }
                } catch (exception: HarpWriteRejectedException) {
                    if (exception.action != WriteRejectionAction.NEW_HANDSHAKE || handshakeRestarted) throw exception
                    handshakeRestarted = true
                    generation = synchronized(connectionLock) {
                        requireCurrentConnection(generation)
                        reopenConnection(device, exception, Stage.HANDSHAKE)
                    }
                }
            }
        } catch (exception: CancellationException) {
            // A GATT closure can cancel the write while the connect coroutine is still active.
            // The Disconnected event supplies the cause for the UI in that case.
            if (!currentCoroutineContext().isActive) {
                synchronized(connectionLock) {
                    if (session.currentGeneration == generation) {
                        clearConnectionData()
                        transport.disconnect()
                        transitionTo(ConnectionState.DISCONNECTED)
                    }
                }
            }
            throw exception
        } catch (exception: Exception) {
            synchronized(connectionLock) {
                if (session.currentGeneration != generation) return@synchronized
                fail(failureState(exception), exception)
            }
        }
    }

    private fun reopenConnection(device: InstrumentDevice, cause: Throwable, stage: Stage): Long {
        diagnostics.record(Event.RETRYING, stage, failureState(cause), connectionAttempt, cause)
        clearConnectionData()
        transport.disconnect()
        transitionTo(ConnectionState.DISCONNECTED)
        return openConnection(device)
    }

    private fun openConnection(device: InstrumentDevice): Long {
        stateMachine.startConnecting()
        val generation = session.openConnection()
        pairingStartedForCurrentConnection = false
        activeDevice = device
        connectionAttempt++
        diagnostics.record(Event.CONNECTING, Stage.CONNECT, attempt = connectionAttempt)
        publishState()
        return generation
    }

    private suspend fun connectAndHandshake(device: InstrumentDevice, generation: Long) {
        transport.connect(device, generation) { stage ->
            synchronized(connectionLock) {
                if (session.currentGeneration == generation) handleTransportStage(stage)
            }
        }
        synchronized(connectionLock) {
            requireCurrentConnection(generation)
            transitionTo(ConnectionState.HANDSHAKING)
        }

        val deviceInfo = session.start(generation)
        validateDeviceInfo(deviceInfo)
        synchronized(connectionLock) {
            requireCurrentConnection(generation)
            deviceCapabilities.value = deviceInfo.caps
            val nameToSave = device.name ?: device.address
            _connectedDeviceName.value = nameToSave
            _connectedDeviceId.value = deviceInfo.deviceId
            preferences.edit()
                .putString(LAST_DEVICE_NAME_KEY, nameToSave)
                .putLong(LAST_DEVICE_ID_KEY, deviceInfo.deviceId)
                .apply()
            _currentSession.value = SessionId(generation)
            diagnostics.record(Event.CONNECTED, Stage.HANDSHAKE, attempt = connectionAttempt)
            transitionTo(ConnectionState.CONNECTED)
            requestStateRecoveryIfNeeded()
        }
    }

    override suspend fun send(command: InstrumentCommand, session: SessionId) {
        withContext(Dispatchers.IO) {
            try {
                synchronized(connectionLock) {
                    if (_currentSession.value != session) {
                        throw HarpStaleSessionException("Command prepared for finished session ${session.value}")
                    }
                    validateCommandCapability(command, checkNotNull(deviceCapabilities.value))
                }
                this@BluetoothInstrumentRepository.session.sendCommand(session.value) { sequence ->
                    command.toHarpMessage(sequence)
                }
                synchronized(connectionLock) {
                    if (_currentSession.value == session) resetSecurityRecovery()
                }
            } catch (exception: BleAttSecurityException) {
                recoverSecurityForCommand(session, exception)
                throw exception
            } catch (exception: HarpStaleSessionException) {
                throw StaleSessionException(exception.message ?: "Command from a finished session", exception)
            } catch (exception: HarpWriteRejectedException) {
                if (exception.action == WriteRejectionAction.REJECT) {
                    diagnostics.record(Event.COMMAND_REJECTED, Stage.COMMAND, cause = exception)
                } else {
                    failWriteIfCurrent(session, exception)
                }
                throw exception
            } catch (exception: SecurityException) {
                failWriteIfCurrent(session, exception)
                throw exception
            } catch (exception: IOException) {
                failWriteIfCurrent(session, exception)
                throw exception
            }
        }
    }

    private fun recoverSecurityForCommand(sessionId: SessionId, error: BleAttSecurityException) {
        synchronized(connectionLock) {
            if (session.currentGeneration != sessionId.value) return
            val terminalFailure = terminalSecurityFailure(error)
            if (terminalFailure != null) {
                fail(failureState(terminalFailure), terminalFailure, stage = Stage.COMMAND)
                return
            }
            val device = checkNotNull(activeDevice)
            val generation = reopenConnection(device, error, Stage.COMMAND)

            // The rejected command still fails. The repository owns recovery independently of its caller.
            val operation = ioScope.launch(start = CoroutineStart.LAZY) { connectWithRecovery(device, generation) }
            activeOperation.set(operation)
            operation.invokeOnCompletion { activeOperation.compareAndSet(operation, null) }
            operation.start()
        }
    }

    private fun failWriteIfCurrent(sessionId: SessionId, exception: Exception) = synchronized(connectionLock) {
        if (session.currentGeneration != sessionId.value) return@synchronized
        fail(failureState(exception), exception, stage = Stage.COMMAND)
    }

    private fun failureState(
        cause: Throwable,
        code: ConnectionErrorCode = connectionErrorCode(cause)
    ): ConnectionState = when (cause) {
        is SecurityException -> ConnectionState.PERMISSION_REQUIRED
        is BluetoothUnavailableException -> ConnectionState.BLUETOOTH_DISABLED
        else -> ConnectionState.ERROR(ConnectionError(code))
    }

    private fun connectionErrorCode(exception: Throwable): ConnectionErrorCode = linkSecurityErrorCode(exception) ?: when (exception) {
        is HarpProtocolVersionException -> ConnectionErrorCode.UNSUPPORTED_PROTOCOL_VERSION
        is BleConnectionTimeoutException, is BleWriteTimeoutException, is HarpHandshakeTimeoutException ->
            ConnectionErrorCode.TIMEOUT
        is BleServiceDiscoveryException -> ConnectionErrorCode.SERVICE_DISCOVERY_FAILED
        is HarpHandshakeException -> ConnectionErrorCode.HANDSHAKE_FAILED
        is HarpWriteRejectedException -> when (exception.action) {
            WriteRejectionAction.REJECT, WriteRejectionAction.NEW_HANDSHAKE -> ConnectionErrorCode.HANDSHAKE_FAILED
            WriteRejectionAction.DISCONNECT -> ConnectionErrorCode.CONNECTION_FAILED
        }
        is IllegalArgumentException, is IOException -> ConnectionErrorCode.CONNECTION_FAILED
        else -> ConnectionErrorCode.UNKNOWN
    }

    private fun requireCurrentConnection(generation: Long) {
        if (session.currentGeneration != generation) {
            throw CancellationException("HARFA BLE connection $generation was closed")
        }
    }

    override fun disconnect() = synchronized(connectionLock) {
        val currentState = stateMachine.state
        if (
            currentState == ConnectionState.CONNECTED ||
            (currentState.isOperationInProgress && currentState != ConnectionState.DISCONNECTING)
        ) {
            transitionTo(ConnectionState.DISCONNECTING)
        }

        activeOperation.get()?.cancel()
        clearConnectionData()
        transport.disconnect()
        transitionTo(ConnectionState.DISCONNECTED)
    }

    private suspend fun handleFrame(data: TransportEvent.Data) {
        val domainEvent = synchronized(connectionLock) {
            when (val event = session.handleIncoming(data.generation, data.bytes)) {
                is HarpSessionEvent.InvalidFrame -> {
                    diagnostics.record(
                        if (event.notificationIssue == null) Event.INVALID_FRAME else Event.INVALID_MESSAGE,
                        Stage.NOTIFICATION,
                        messageType = event.messageType,
                        protocolStatus = event.status,
                        notificationIssue = event.notificationIssue
                    )
                    null
                }
                is HarpSessionEvent.UnsupportedVersion -> {
                    fail(failureState(event.error), event.error)
                    null
                }
                HarpSessionEvent.Ignored -> null
                is HarpSessionEvent.Message -> {
                    if (event.sequenceGap != null) {
                        diagnostics.record(Event.SEQUENCE_GAP, Stage.NOTIFICATION)
                        stateRecoveryRequested = true
                        requestStateRecoveryIfNeeded()
                    }
                    when (val message = event.message) {
                        is HarpMessage.StringEvent -> {
                            if (!eventStream.acceptNote(message)) {
                                diagnostics.record(
                                    Event.INVALID_MESSAGE,
                                    Stage.NOTIFICATION,
                                    messageType = message.type
                                )
                            }
                            null
                        }
                        is HarpMessage.ConfigState, is HarpMessage.BatteryState ->
                            eventStream.accept(message).also {
                                if (it == null) {
                                    diagnostics.record(
                                        Event.INVALID_MESSAGE,
                                        Stage.NOTIFICATION,
                                        messageType = message.type,
                                        notificationIssue = NotificationIssue.BASE_OCTAVE.takeIf { message is HarpMessage.ConfigState }
                                    )
                                }
                            }
                        is HarpMessage.Error -> {
                            val status = StatusCode.fromCode(message.code)
                            diagnostics.record(
                                Event.INSTRUMENT_ERROR,
                                Stage.NOTIFICATION,
                                messageType = message.type,
                                protocolStatus = status
                            )
                            if (status == StatusCode.INTERNAL) {
                                _currentSession.value?.let {
                                    InstrumentEvent.HardwareFault(it).also(eventStream::acceptHardwareFault)
                                }
                            } else {
                                InstrumentEvent.ErrorReported(message.code, message.refSeq, message.refType)
                            }
                        }
                        else -> null
                    }
                }
            }
        }
        if (domainEvent != null) _events.emit(domainEvent)
    }

    private fun validateCommandCapability(
        command: InstrumentCommand,
        capabilities: Int
    ) {
        when (command) {
            is InstrumentCommand.RequestState -> {
                require(command.flags and StateRequestFlags.KNOWN_MASK == command.flags) {
                    "Unknown state request flags: ${command.flags}"
                }
                if (command.flags and StateRequestFlags.BATTERY != 0) {
                    require(capabilities and Capabilities.BATTERY != 0) {
                        "Instrument does not support battery state requests"
                    }
                }
            }

            is InstrumentCommand.SetLeds -> {
                require(capabilities and Capabilities.LEDS != 0) {
                    "Instrument does not support LED commands"
                }
            }

            is InstrumentCommand.StartLesson,
            is InstrumentCommand.LessonStep,
            is InstrumentCommand.LessonResult,
            is InstrumentCommand.PauseLesson,
            InstrumentCommand.EndLesson -> {
                require(capabilities and Capabilities.LESSON != 0) {
                    "Instrument does not support lesson commands"
                }
            }
        }
    }

    private fun InstrumentCommand.toHarpMessage(sequence: Int): HarpMessage {
        return when (this) {
            is InstrumentCommand.RequestState ->
                HarpMessage.StateRequest(sequence, flags)
            is InstrumentCommand.SetLeds ->
                HarpMessage.LedSet(sequence, mask, mode)
            is InstrumentCommand.StartLesson ->
                HarpMessage.LessonStart(sequence, totalSteps)
            is InstrumentCommand.LessonStep ->
                HarpMessage.LessonStep(sequence, index, mask)
            is InstrumentCommand.LessonResult ->
                HarpMessage.LessonResult(sequence, result)
            InstrumentCommand.EndLesson ->
                HarpMessage.LessonEnd(sequence)
            is InstrumentCommand.PauseLesson ->
                HarpMessage.LessonPause(
                    sequence,
                    if (paused) LessonPauseCode.PAUSE else LessonPauseCode.RESUME
                )
        }
    }

    private fun validateDeviceInfo(deviceInfo: HarpMessage.DeviceInfo) {
        if (deviceInfo.protoMajor != HarpProtocol.VERSION_MAJOR || deviceInfo.protoMinor > HarpProtocol.VERSION_MINOR) {
            throw HarpProtocolVersionException(deviceInfo.protoMajor, deviceInfo.protoMinor)
        }
        if (deviceInfo.stringCount != HarpProtocol.STRING_COUNT) {
            throw HarpHandshakeException(
                "Unsupported instrument string count: ${deviceInfo.stringCount}"
            )
        }
    }

    private fun requestStateRecoveryIfNeeded() {
        val sessionId = _currentSession.value ?: return
        if (!stateRecoveryRequested || stateRecoveryJob != null) return

        val flags = StateRequestFlags.CONFIG or
            if (checkNotNull(deviceCapabilities.value) and Capabilities.BATTERY != 0) StateRequestFlags.BATTERY else 0
        stateRecoveryJob = ioScope.launch {
            try {
                while (synchronized(connectionLock) {
                    (_currentSession.value == sessionId && stateRecoveryRequested).also {
                        if (it) stateRecoveryRequested = false
                    }
                }) {
                    send(InstrumentCommand.RequestState(flags), sessionId)
                }
            } catch (exception: CancellationException) {
                if (!currentCoroutineContext().isActive) throw exception
            } catch (exception: Exception) {
                diagnostics.record(
                    Event.STATE_REQUEST_FAILED,
                    Stage.COMMAND,
                    failure = exception.takeUnless { it is HarpWriteRejectedException }?.let(::failureState),
                    cause = exception,
                    messageType = MessageType.STATE_REQUEST
                )
            } finally {
                synchronized(connectionLock) {
                    if (_currentSession.value == sessionId) {
                        stateRecoveryJob = null
                        requestStateRecoveryIfNeeded()
                    }
                }
            }
        }
    }

    private suspend fun <T> runExclusive(
        operation: String,
        block: suspend () -> T
    ): T {
        val operationJob = requireNotNull(currentCoroutineContext()[Job]) {
            "BLE operations must run in a coroutine"
        }
        check(activeOperation.compareAndSet(null, operationJob)) {
            "Cannot start $operation while another BLE operation is active"
        }

        try {
            return block()
        } finally {
            activeOperation.compareAndSet(operationJob, null)
        }
    }

    private suspend fun awaitPreviousOperation(
        operation: String,
        cancelScanning: Boolean = false
    ) {
        val currentJob = currentCoroutineContext()[Job] ?: return
        val previousJob = activeOperation.get() ?: return
        if (previousJob === currentJob) return

        when {
            cancelScanning && stateMachine.state == ConnectionState.SCANNING -> {
                previousJob.cancel(
                    CancellationException("BLE scan cancelled before $operation")
                )
                previousJob.join()
            }

            stateMachine.state == ConnectionState.DISCONNECTED ||
                stateMachine.state is ConnectionState.ERROR -> {
                previousJob.join()
            }
        }
    }

    private fun handleTransportStage(stage: TransportConnectionStage) {
        when (stage) {
            TransportConnectionStage.CONNECTING -> Unit
            TransportConnectionStage.PAIRING -> {
                pairingStartedForCurrentConnection = true
                if (stateMachine.state == ConnectionState.CONNECTING) {
                    transitionTo(ConnectionState.PAIRING)
                }
            }
            TransportConnectionStage.DISCOVERING_SERVICES ->
                if (stateMachine.state == ConnectionState.CONNECTING || stateMachine.state == ConnectionState.PAIRING) {
                    transitionTo(ConnectionState.DISCOVERING_SERVICES)
                }

            TransportConnectionStage.READY_FOR_HANDSHAKE -> Unit
        }
    }

    private fun handleTransportDisconnected(event: TransportEvent.Disconnected) = synchronized(connectionLock) {
        if (session.currentGeneration != event.generation) return@synchronized
        val cause = event.cause
        val failure = failureState(cause)
        if (stateMachine.state == ConnectionState.CONNECTED && cause is BleGattConnectionException) {
            diagnostics.record(Event.CONNECTION_LOST, Stage.CONNECTED, failure, connectionAttempt, cause)
            clearConnectionData()
            transitionTo(ConnectionState.DISCONNECTED)
        } else {
            fail(failure, cause)
        }
    }

    private fun connectionStage(): Stage = when (stateMachine.state) {
        ConnectionState.PAIRING -> Stage.PAIRING
        ConnectionState.DISCOVERING_SERVICES -> Stage.SERVICE_DISCOVERY
        ConnectionState.HANDSHAKING -> Stage.HANDSHAKE
        ConnectionState.CONNECTED -> Stage.CONNECTED
        else -> Stage.CONNECT
    }

    private fun linkSecurityErrorCode(error: Throwable): ConnectionErrorCode? = when (error) {
        is BlePairingException -> ConnectionErrorCode.PAIRING_FAILED
        is BleBondLostException -> ConnectionErrorCode.BOND_LOST
        is BleLinkEncryptionException, is BleAttSecurityException -> ConnectionErrorCode.ENCRYPTION_FAILED
        else -> null
    }

    private fun terminalSecurityFailure(error: BleAttSecurityException): IOException? {
        if (!securityRecoveryAttempted) {
            securityRecoveryAttempted = true
            securityRecoveryStartedFromStoredBond = !pairingStartedForCurrentConnection
            return null
        }
        return if (securityRecoveryStartedFromStoredBond) {
            BleBondLostException(
                "HARFA rejected the restored secure connection; the saved Bluetooth bond is no longer valid",
                error
            )
        } else {
            error
        }
    }

    private fun resetSecurityRecovery() {
        securityRecoveryAttempted = false
        securityRecoveryStartedFromStoredBond = false
    }

    private fun clearConnectionData() {
        activeDevice = null
        stateRecoveryRequested = false
        stateRecoveryJob?.cancel()
        stateRecoveryJob = null
        session.reset()
        _currentSession.value = null
        eventStream.reset()
        deviceCapabilities.value = null
    }

    private fun fail(
        state: ConnectionState,
        cause: Throwable,
        event: Event = Event.CONNECTION_FAILED,
        stage: Stage = connectionStage()
    ) {
        val attempt = connectionAttempt.takeIf { stage != Stage.SCAN }
        diagnostics.record(event, stage, state, attempt, cause)
        clearConnectionData()
        transport.disconnect()
        transitionTo(state)
    }

    private fun transitionTo(next: ConnectionState) = synchronized(connectionLock) {
        stateMachine.transitionTo(next)
        publishState()
    }

    private fun publishState() {
        _connectionState.value = stateMachine.state
    }

    private companion object {
        const val PREFERENCES_NAME = "bluetooth_prefs"
        const val LAST_DEVICE_NAME_KEY = "last_device_name"
        const val LAST_DEVICE_ID_KEY = "last_device_id"
    }
}
