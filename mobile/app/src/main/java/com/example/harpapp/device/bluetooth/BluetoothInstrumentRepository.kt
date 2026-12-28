package com.example.harpapp.device.bluetooth

import android.content.Context
import android.util.Log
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
import com.example.harpapp.domain.model.NoteEvent
import com.example.harpapp.domain.model.SessionId
import com.example.harpapp.domain.model.StaleSessionException
import com.example.harpapp.domain.repository.InstrumentRepository
import com.example.harpapp.domain.model.isOperationInProgress
import com.example.harpapp.protocol.v3.HarpMessage
import com.example.harpapp.protocol.v3.HarpProtocol
import com.example.harpapp.protocol.v3.LessonPauseCode
import com.example.harpapp.protocol.v3.StateRequestFlags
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
    private val scanner: BleInstrumentScanner = BleInstrumentScanner(context)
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

    override val noteEvents: Flow<NoteEvent> = eventStream.noteEvents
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
            } catch (exception: SecurityException) {
                transitionTo(ConnectionState.PERMISSION_REQUIRED)
                throw exception
            } catch (exception: BluetoothUnavailableException) {
                transitionTo(ConnectionState.BLUETOOTH_DISABLED)
                throw exception
            } catch (exception: Exception) {
                Log.e(TAG, "BLE instrument scan failed", exception)
                fail(
                    ConnectionError(
                        code = ConnectionErrorCode.SCAN_FAILED,
                        detail = exception.message
                    ),
                    exception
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
                        Log.w(TAG, "Reopening HARFA BLE connection to restore security", exception)
                        reopenConnection(device)
                    }
                } catch (exception: HarpWriteRejectedException) {
                    if (exception.action != WriteRejectionAction.NEW_HANDSHAKE || handshakeRestarted) throw exception
                    handshakeRestarted = true
                    Log.w(TAG, "HELLO rejected before DEVICE_INFO, opening a new BLE connection", exception)
                    generation = synchronized(connectionLock) {
                        requireCurrentConnection(generation)
                        reopenConnection(device)
                    }
                }
            }
        } catch (exception: CancellationException) {
            // A GATT closure can cancel the write while the connect coroutine is still active.
            // Its Disconnected event carries the security error to show to the user.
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
                when (exception) {
                    is SecurityException -> fail(ConnectionState.PERMISSION_REQUIRED, exception)
                    is BluetoothUnavailableException -> fail(ConnectionState.BLUETOOTH_DISABLED, exception)
                    else -> fail(connectionErrorCode(exception), exception)
                }
            }
        }
    }

    private fun reopenConnection(device: InstrumentDevice): Long {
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
                Log.w(TAG, "HARFA command was not executed: $command", exception)
                if (exception.action != WriteRejectionAction.REJECT) {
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
                fail(connectionErrorCode(terminalFailure), terminalFailure)
                return
            }
            val device = checkNotNull(activeDevice)
            Log.w(TAG, "HARFA command was rejected. Restoring security in a new BLE session", error)
            val generation = reopenConnection(device)

            // The rejected command still fails. The repository owns recovery independently of its caller.
            val operation = ioScope.launch(start = CoroutineStart.LAZY) { connectWithRecovery(device, generation) }
            activeOperation.set(operation)
            operation.invokeOnCompletion { activeOperation.compareAndSet(operation, null) }
            operation.start()
        }
    }

    private fun failWriteIfCurrent(sessionId: SessionId, exception: Exception) = synchronized(connectionLock) {
        if (session.currentGeneration != sessionId.value) return@synchronized
        if (exception is SecurityException) fail(ConnectionState.PERMISSION_REQUIRED, exception)
        else fail(connectionErrorCode(exception), exception)
    }

    private fun connectionErrorCode(exception: Exception): ConnectionErrorCode = linkSecurityErrorCode(exception) ?: when (exception) {
        is HarpProtocolVersionException -> ConnectionErrorCode.UNSUPPORTED_PROTOCOL_VERSION
        is BleConnectionTimeoutException, is BleWriteTimeoutException -> ConnectionErrorCode.TIMEOUT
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
                    Log.w(TAG, "Ignoring invalid HARFA frame: ${event.status}")
                    null
                }
                is HarpSessionEvent.UnsupportedVersion -> {
                    fail(ConnectionErrorCode.UNSUPPORTED_PROTOCOL_VERSION, event.error)
                    null
                }
                HarpSessionEvent.Ignored -> null
                is HarpSessionEvent.Message -> {
                    event.sequenceGap?.let { gap ->
                        Log.w(TAG, "HARFA sequence gap: expected=${gap.expectedSequence}, actual=${gap.actualSequence}")
                        stateRecoveryRequested = true
                        requestStateRecoveryIfNeeded()
                    }
                    when (val message = event.message) {
                        is HarpMessage.StringEvent, is HarpMessage.ConfigState, is HarpMessage.BatteryState ->
                            eventStream.accept(message).also {
                                if (it == null) Log.w(TAG, "Ignoring HARFA message with invalid values: $message")
                            }
                        is HarpMessage.Error -> InstrumentEvent.ErrorReported(message.code, message.refSeq, message.refType)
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
                Log.w(TAG, "Could not request state after a sequence gap", exception)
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
        val errorCode = when (event.cause) {
            is BleWriteTimeoutException -> ConnectionErrorCode.TIMEOUT
            else -> linkSecurityErrorCode(event.cause)
        }
        if (errorCode != null) {
            fail(errorCode, event.cause)
        } else {
            clearConnectionData()
            transitionTo(ConnectionState.DISCONNECTED)
        }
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
        error: ConnectionError,
        exception: Throwable
    ) {
        Log.e(TAG, error.detail ?: "BLE operation failed", exception)
        clearConnectionData()
        transport.disconnect()
        stateMachine.fail(error)
        publishState()
    }

    private fun fail(code: ConnectionErrorCode, exception: Throwable) {
        fail(ConnectionError(code, exception.message), exception)
    }

    private fun fail(state: ConnectionState, exception: Throwable) {
        Log.e(TAG, "BLE operation failed", exception)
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
        const val TAG = "BluetoothInstrumentRepository"
        const val PREFERENCES_NAME = "bluetooth_prefs"
        const val LAST_DEVICE_NAME_KEY = "last_device_name"
        const val LAST_DEVICE_ID_KEY = "last_device_id"
    }
}
