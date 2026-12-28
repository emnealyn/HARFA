package com.example.harpapp.device.bluetooth

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import com.example.harpapp.device.bluetooth.BleDiagnostics.Event
import com.example.harpapp.device.bluetooth.BleDiagnostics.Stage
import com.example.harpapp.domain.model.ConnectionState
import com.example.harpapp.domain.model.InstrumentDevice
import com.example.harpapp.protocol.v3.HarpProtocol
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import kotlin.coroutines.resumeWithException

internal class BleGattInstrumentTransport(
    context: Context
) : InstrumentTransport {

    private val appContext = context.applicationContext
    private val bluetoothManager = appContext.getSystemService(BluetoothManager::class.java)
    private val diagnostics = BleDiagnostics()

    private val _events = MutableSharedFlow<TransportEvent>(
        extraBufferCapacity = 16,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    override val events: Flow<TransportEvent> = _events

    private val connectionLock = Any()
    private var bluetoothGatt: BluetoothGatt? = null
    private var connectionGeneration: Long? = null
    private var connectContinuation: CancellableContinuation<Unit>? = null
    private var linkSecurity: GattLinkSecurity? = null
    private var securityReceiver: BroadcastReceiver? = null
    private var subscription: TxSubscription? = null
    private var readyRx: ReadyRx? = null
    private var connectionStageCallback: ((TransportConnectionStage) -> Unit)? = null

    @SuppressLint("MissingPermission") // Checked by BluetoothPermissions before accessing Bluetooth.
    override suspend fun connect(
        device: InstrumentDevice,
        generation: Long,
        onStage: (TransportConnectionStage) -> Unit
    ) {
        BluetoothPermissions.requireConnectPermission(appContext)
        onStage(TransportConnectionStage.CONNECTING)
        val adapter = bluetoothManager?.adapter
        if (adapter == null || !adapter.isEnabled) {
            throw BluetoothUnavailableException("Bluetooth adapter is unavailable or disabled")
        }
        val bluetoothDevice = adapter.getRemoteDevice(device.address)
        val previouslyBonded = bluetoothDevice.bondState == BluetoothDevice.BOND_BONDED
        val observeEncryption = Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA
        val security = GattLinkSecurity(previouslyBonded, observeEncryption)
        val timeout = if (previouslyBonded) CONNECTION_TIMEOUT_MS else CONNECTION_WITH_PAIRING_TIMEOUT_MS

        val ready = withTimeoutOrNull(timeout) {
            suspendCancellableCoroutine<Unit> { continuation ->
                disconnectGatt(notify = false)
                continuation.invokeOnCancellation {
                    disconnectGatt(notify = true, expectedConnect = continuation)
                }
                try {
                    synchronized(connectionLock) {
                        if (!continuation.isActive) return@suspendCancellableCoroutine
                        connectionGeneration = generation
                        connectionStageCallback = onStage
                        connectContinuation = continuation
                        linkSecurity = security
                        securityReceiver = registerSecurityReceiver(bluetoothDevice, security)
                        bluetoothGatt = bluetoothDevice.connectGatt(
                            appContext,
                            false,
                            gattCallback,
                            BluetoothDevice.TRANSPORT_LE
                        ) ?: throw IOException("Could not create Bluetooth GATT connection")
                    }
                } catch (exception: Exception) {
                    disconnectGatt(notify = true, expectedConnect = continuation, error = exception)
                }
            }
        }
        if (ready == null) throw synchronized(connectionLock) { security.onTimeout() }
    }

    private fun registerSecurityReceiver(
        device: BluetoothDevice,
        security: GattLinkSecurity
    ): BroadcastReceiver {
        val filter = IntentFilter(BluetoothDevice.ACTION_BOND_STATE_CHANGED)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
            filter.addAction(BluetoothDevice.ACTION_ENCRYPTION_CHANGE)
            filter.addAction(BluetoothDevice.ACTION_KEY_MISSING)
        }
        val receiver = object : BroadcastReceiver() {
            @SuppressLint("MissingPermission") // Checked before handling each matching event.
            override fun onReceive(context: Context, intent: Intent) {
                val source = IntentCompat.getParcelableExtra(intent, BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
                if (source != device) return
                val gatt = synchronized(connectionLock) {
                    bluetoothGatt.takeIf { linkSecurity === security }
                } ?: return

                applySecurityEvent(gatt) {
                    BluetoothPermissions.requireConnectPermission(appContext)
                    when (intent.action) {
                        BluetoothDevice.ACTION_BOND_STATE_CHANGED -> {
                            val reported = intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, BluetoothDevice.ERROR)
                            if (device.bondState == reported) it.onBondChanged(reported) else GattLinkSecurity.Action.NONE
                        }
                        else -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
                            handleEncryptionEvent(intent, it)
                        } else GattLinkSecurity.Action.NONE
                    }
                }
            }
        }
        // Bluetooth broadcasts are protected and may come from the Bluetooth stack's own UID.
        ContextCompat.registerReceiver(appContext, receiver, filter, ContextCompat.RECEIVER_EXPORTED)
        return receiver
    }

    @RequiresApi(Build.VERSION_CODES.BAKLAVA)
    private fun handleEncryptionEvent(intent: Intent, security: GattLinkSecurity): GattLinkSecurity.Action =
        when (intent.action) {
            BluetoothDevice.ACTION_KEY_MISSING -> security.onKeyMissing()
            BluetoothDevice.ACTION_ENCRYPTION_CHANGE -> {
                if (intent.getIntExtra(BluetoothDevice.EXTRA_TRANSPORT, BluetoothDevice.ERROR) == BluetoothDevice.TRANSPORT_LE &&
                    intent.hasExtra(BluetoothDevice.EXTRA_ENCRYPTION_STATUS) &&
                    intent.hasExtra(BluetoothDevice.EXTRA_ENCRYPTION_ENABLED)
                ) {
                    security.onEncryptionChanged(
                        intent.getIntExtra(BluetoothDevice.EXTRA_ENCRYPTION_STATUS, BluetoothDevice.ERROR),
                        intent.getBooleanExtra(BluetoothDevice.EXTRA_ENCRYPTION_ENABLED, false),
                        intent.getIntExtra(BluetoothDevice.EXTRA_KEY_SIZE, 0)
                    )
                } else GattLinkSecurity.Action.NONE
            }
            else -> GattLinkSecurity.Action.NONE
        }

    override suspend fun send(generation: Long, bytes: ByteArray) {
        require(bytes.isNotEmpty()) { "Cannot send an empty BLE frame" }
        require(bytes.size <= HarpProtocol.MAX_FRAME_SIZE) {
            "BLE frame cannot exceed ${HarpProtocol.MAX_FRAME_SIZE} bytes"
        }

        val writer = synchronized(connectionLock) {
            readyRx?.writer.takeIf { connectionGeneration == generation }
        } ?: throw CancellationException("BLE GATT RX is unavailable for connection $generation")
        writer.write(bytes)
    }

    override fun disconnect() {
        disconnectGatt(notify = true)
    }

    private fun disconnectGatt(
        notify: Boolean,
        expectedGatt: BluetoothGatt? = null,
        expectedConnect: CancellableContinuation<Unit>? = null,
        error: Throwable = CancellationException("BLE GATT connection was cancelled")
    ) {
        val (gatt, generation, continuation, rx, receiver) = synchronized(connectionLock) {
            if (expectedGatt != null && bluetoothGatt !== expectedGatt) return
            if (expectedConnect != null && connectContinuation !== expectedConnect) return
            val detached = DetachedConnection(bluetoothGatt, connectionGeneration, connectContinuation, readyRx, securityReceiver)
            bluetoothGatt = null
            connectionGeneration = null
            connectContinuation = null
            connectionStageCallback = null
            linkSecurity = null
            securityReceiver = null
            subscription = null
            readyRx = null
            detached
        }
        rx?.writer?.close()
        receiver?.let(appContext::unregisterReceiver)

        try {
            if (
                Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
                ContextCompat.checkSelfPermission(
                    appContext,
                    Manifest.permission.BLUETOOTH_CONNECT
                ) == PackageManager.PERMISSION_GRANTED
            ) {
                gatt?.disconnect()
            }
        } catch (_: SecurityException) {
            diagnostics.record(Event.GATT_DISCONNECT_FAILED, Stage.DISCONNECT, ConnectionState.PERMISSION_REQUIRED)
        }
        closeGattHandle(gatt)

        if (continuation?.isActive == true) {
            continuation.resumeWithException(error)
        }
        if (notify && generation != null && gatt != null && continuation == null) {
            _events.tryEmit(TransportEvent.Disconnected(generation, error))
        }
    }

    private val gattCallback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(
            gatt: BluetoothGatt,
            status: Int,
            newState: Int
        ) {
            if (!isCurrentGatt(gatt)) {
                closeGattHandle(gatt)
                return
            }

            if (
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                ContextCompat.checkSelfPermission(
                    appContext,
                    Manifest.permission.BLUETOOTH_CONNECT
                ) != PackageManager.PERMISSION_GRANTED
            ) {
                failConnection(
                    BluetoothPermissionRequiredException(
                        listOf(Manifest.permission.BLUETOOTH_CONNECT)
                    ),
                    gatt
                )
                return
            }

            if (status != BluetoothGatt.GATT_SUCCESS || newState == BluetoothProfile.STATE_DISCONNECTED) {
                val error = synchronized(connectionLock) {
                    if (gatt !== bluetoothGatt) return
                    checkNotNull(linkSecurity).onDisconnected(status, newState)
                }
                failConnection(error, gatt)
                return
            }

            if (newState == BluetoothProfile.STATE_CONNECTED) {
                applySecurityEvent(gatt) { it.onConnected(gatt.device.bondState) }
            }
        }

        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
            if (!isCurrentGatt(gatt)) return

            if (
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                ContextCompat.checkSelfPermission(
                    appContext,
                    Manifest.permission.BLUETOOTH_CONNECT
                ) != PackageManager.PERMISSION_GRANTED
            ) {
                failConnection(
                    BluetoothPermissionRequiredException(
                        listOf(Manifest.permission.BLUETOOTH_CONNECT)
                    ),
                    gatt
                )
                return
            }

            if (status != BluetoothGatt.GATT_SUCCESS) {
                failConnection(
                    BleServiceDiscoveryException(
                        "GATT service discovery failed: status=$status",
                        status
                    ),
                    gatt
                )
                return
            }

            val service = gatt.getService(HarpProtocol.SERVICE_UUID)
            val rx = service?.getCharacteristic(HarpProtocol.RX_CHARACTERISTIC_UUID)
            val tx = service?.getCharacteristic(HarpProtocol.TX_CHARACTERISTIC_UUID)

            if (service == null || rx == null || tx == null) {
                failConnection(
                    BleServiceDiscoveryException(
                        "HARFA GATT service or characteristics are missing"
                    ),
                    gatt
                )
                return
            }

            val canWrite = rx.properties and BluetoothGattCharacteristic.PROPERTY_WRITE != 0
            val canNotify = tx.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY != 0
            val cccd = tx.getDescriptor(CCCD_UUID)

            if (!canWrite || !canNotify || cccd == null) {
                failConnection(
                    BleServiceDiscoveryException(
                        "HARFA GATT characteristics have invalid properties"
                    ),
                    gatt
                )
                return
            }

            applySecurityEvent(gatt) {
                subscription = TxSubscription(rx, cccd)
                it.onServicesDiscovered()
            }
        }

        override fun onDescriptorWrite(
            gatt: BluetoothGatt,
            descriptor: BluetoothGattDescriptor,
            status: Int
        ) {
            try {
                BluetoothPermissions.requireConnectPermission(appContext)
                val continuation = synchronized(connectionLock) {
                    if (gatt !== bluetoothGatt) return
                    val pending = subscription?.takeIf { descriptor === it.cccd } ?: return
                    if (linkSecurity?.onCccdResponse(status) != true) return
                    val connecting = connectContinuation ?: return
                    readyRx = ReadyRx(
                        pending.rx,
                        GattRxWriter(
                            startWrite = { bytes, writeType -> writeRx(gatt, pending.rx, bytes, writeType) },
                            disconnect = { cause -> disconnectGatt(notify = true, expectedGatt = gatt, error = cause) }
                        )
                    )
                    subscription = null
                    connectContinuation = null
                    connecting
                }
                emitStage(gatt, TransportConnectionStage.READY_FOR_HANDSHAKE)
                continuation.resume(Unit) { _, _, _ -> disconnectGatt(notify = true, expectedGatt = gatt) }
            } catch (exception: IOException) {
                failConnection(exception, gatt)
            } catch (exception: SecurityException) {
                failConnection(exception, gatt)
            }
        }

        @Suppress("DEPRECATION")
        @Deprecated("Use the overload that provides the notification value")
        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic
        ) {
            publishNotification(gatt, characteristic, characteristic.value)
        }

        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray
        ) {
            publishNotification(gatt, characteristic, value)
        }

        override fun onCharacteristicWrite(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            status: Int
        ) {
            val writer = synchronized(connectionLock) {
                val rx = readyRx ?: return
                if (gatt !== bluetoothGatt || characteristic !== rx.characteristic) return
                rx.writer
            }
            writer.onWriteResponse(status)
        }
    }

    @Suppress("DEPRECATION")
    private fun writeRx(
        gatt: BluetoothGatt,
        rx: BluetoothGattCharacteristic,
        bytes: ByteArray,
        writeType: Int
    ): Int = synchronized(connectionLock) {
        if (gatt !== bluetoothGatt || linkSecurity?.canUseRx != true) {
            throw CancellationException("The secure HARFA GATT link is no longer available")
        }
        if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.BLUETOOTH_CONNECT
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            throw BluetoothPermissionRequiredException(listOf(Manifest.permission.BLUETOOTH_CONNECT))
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            gatt.writeCharacteristic(rx, bytes, writeType)
        } else {
            rx.writeType = writeType
            rx.value = bytes
            if (gatt.writeCharacteristic(rx)) BluetoothGatt.GATT_SUCCESS else BluetoothGatt.GATT_FAILURE
        }
    }

    private fun applySecurityEvent(gatt: BluetoothGatt, event: (GattLinkSecurity) -> GattLinkSecurity.Action) {
        try {
            val action = synchronized(connectionLock) {
                if (gatt !== bluetoothGatt) return
                event(checkNotNull(linkSecurity))
            }
            when (action) {
                GattLinkSecurity.Action.NONE -> Unit
                GattLinkSecurity.Action.START_BOND -> startBond(gatt)
                GattLinkSecurity.Action.WAIT_FOR_BOND -> emitStage(gatt, TransportConnectionStage.PAIRING)
                GattLinkSecurity.Action.DISCOVER_SERVICES -> discoverServices(gatt)
                GattLinkSecurity.Action.WRITE_CCCD -> writeNotificationDescriptor(gatt)
            }
        } catch (exception: IOException) {
            failConnection(exception, gatt)
        } catch (exception: SecurityException) {
            failConnection(exception, gatt)
        }
    }

    @SuppressLint("MissingPermission") // Checked before calling createBond.
    private fun startBond(gatt: BluetoothGatt) {
        emitStage(gatt, TransportConnectionStage.PAIRING)
        val currentState = synchronized(connectionLock) {
            if (gatt !== bluetoothGatt) return
            BluetoothPermissions.requireConnectPermission(appContext)
            if (gatt.device.bondState == BluetoothDevice.BOND_NONE && gatt.device.createBond()) return
            gatt.device.bondState
        }
        // Pairing may have started or finished in Android while this request was being dispatched.
        applySecurityEvent(gatt) { it.onBondChanged(currentState) }
    }

    @SuppressLint("MissingPermission") // Checked before using the GATT connection.
    private fun discoverServices(gatt: BluetoothGatt) {
        emitStage(gatt, TransportConnectionStage.DISCOVERING_SERVICES)
        synchronized(connectionLock) {
            if (gatt !== bluetoothGatt) return
            BluetoothPermissions.requireConnectPermission(appContext)
            if (!gatt.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH)) {
                diagnostics.record(Event.CONNECTION_PRIORITY_REJECTED, Stage.SERVICE_DISCOVERY)
            }
            if (!gatt.discoverServices()) {
                throw BleServiceDiscoveryException("Could not start GATT service discovery")
            }
        }
    }

    @SuppressLint("MissingPermission") // Checked immediately before enabling notifications.
    @Suppress("DEPRECATION")
    private fun writeNotificationDescriptor(gatt: BluetoothGatt) {
        synchronized(connectionLock) {
            if (gatt !== bluetoothGatt || linkSecurity?.canWriteCccd != true) return
            val descriptor = subscription?.cccd ?: return
            BluetoothPermissions.requireConnectPermission(appContext)
            if (!gatt.setCharacteristicNotification(descriptor.characteristic, true)) {
                throw BleServiceDiscoveryException("Could not enable TX notifications")
            }
            val result = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                gatt.writeDescriptor(descriptor, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
            } else {
                descriptor.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                if (gatt.writeDescriptor(descriptor)) BluetoothGatt.GATT_SUCCESS else BluetoothGatt.GATT_FAILURE
            }
            if (result != BluetoothGatt.GATT_SUCCESS) {
                throw BleServiceDiscoveryException("Could not start TX CCCD write: status=$result", result)
            }
        }
    }

    private fun emitStage(gatt: BluetoothGatt, stage: TransportConnectionStage) {
        val callback = synchronized(connectionLock) {
            connectionStageCallback.takeIf { gatt === bluetoothGatt }
        }
        callback?.invoke(stage)
    }

    private fun publishNotification(
        gatt: BluetoothGatt,
        characteristic: BluetoothGattCharacteristic,
        value: ByteArray?
    ) {
        if (characteristic.uuid != HarpProtocol.TX_CHARACTERISTIC_UUID) return
        val bytes = value ?: return
        synchronized(connectionLock) {
            if (gatt !== bluetoothGatt || linkSecurity?.canUseRx != true) return
            val generation = connectionGeneration ?: return
            _events.tryEmit(TransportEvent.Data(generation, bytes.copyOf()))
        }
    }

    private fun failConnection(error: Throwable, gatt: BluetoothGatt) {
        disconnectGatt(notify = true, expectedGatt = gatt, error = error)
    }

    private fun isCurrentGatt(gatt: BluetoothGatt): Boolean =
        synchronized(connectionLock) { gatt === bluetoothGatt }

    private fun closeGattHandle(gatt: BluetoothGatt?) {
        try {
            gatt?.close()
        } catch (_: SecurityException) {
            diagnostics.record(Event.GATT_CLOSE_FAILED, Stage.DISCONNECT, ConnectionState.PERMISSION_REQUIRED)
        }
    }

    private data class ReadyRx(
        val characteristic: BluetoothGattCharacteristic,
        val writer: GattRxWriter
    )

    private data class TxSubscription(
        val rx: BluetoothGattCharacteristic,
        val cccd: BluetoothGattDescriptor
    )

    private data class DetachedConnection(
        val gatt: BluetoothGatt?,
        val generation: Long?,
        val continuation: CancellableContinuation<Unit>?,
        val rx: ReadyRx?,
        val securityReceiver: BroadcastReceiver?
    )

    private companion object {
        const val CONNECTION_TIMEOUT_MS = 15_000L
        const val CONNECTION_WITH_PAIRING_TIMEOUT_MS = 45_000L
        val CCCD_UUID = java.util.UUID.fromString(
            "00002902-0000-1000-8000-00805F9B34FB"
        )
    }
}
