package com.example.harpapp.device.bluetooth

import android.Manifest
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.harpapp.domain.model.InstrumentDevice
import com.example.harpapp.protocol.v3.HarpProtocol
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeout
import java.io.IOException
import kotlin.coroutines.resumeWithException

internal class BleGattInstrumentTransport(
    context: Context
) : InstrumentTransport {

    private val appContext = context.applicationContext
    private val bluetoothManager = appContext.getSystemService(BluetoothManager::class.java)

    private val _events = MutableSharedFlow<TransportEvent>(
        extraBufferCapacity = 16,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    override val events: Flow<TransportEvent> = _events

    private val connectionLock = Any()
    private var bluetoothGatt: BluetoothGatt? = null
    private var connectionGeneration: Long? = null
    private var connectContinuation: CancellableContinuation<Unit>? = null
    private var discoveredRx: BluetoothGattCharacteristic? = null
    private var readyRx: ReadyRx? = null
    @Volatile
    private var connectionStageCallback: ((TransportConnectionStage) -> Unit)? = null

    override suspend fun connect(
        device: InstrumentDevice,
        generation: Long,
        onStage: (TransportConnectionStage) -> Unit
    ) {
        BluetoothPermissions.requireConnectPermission(appContext)
        onStage(TransportConnectionStage.CONNECTING)
        try {
            withTimeout(CONNECTION_TIMEOUT_MS) {
                suspendCancellableCoroutine<Unit> { continuation ->
                    disconnectGatt(notify = false)
                    synchronized(connectionLock) {
                        connectionGeneration = generation
                        connectionStageCallback = onStage
                        connectContinuation = continuation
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
                            )
                        )
                        return@suspendCancellableCoroutine
                    }

                    val bluetoothAdapter = bluetoothManager?.adapter
                    if (bluetoothAdapter == null || !bluetoothAdapter.isEnabled) {
                        failConnection(
                            BluetoothUnavailableException(
                                "Bluetooth adapter is unavailable or disabled"
                            )
                        )
                        return@suspendCancellableCoroutine
                    }

                    val bluetoothDevice = try {
                        bluetoothAdapter.getRemoteDevice(device.address)
                    } catch (exception: IllegalArgumentException) {
                        failConnection(exception)
                        return@suspendCancellableCoroutine
                    } catch (exception: SecurityException) {
                        failConnection(exception)
                        return@suspendCancellableCoroutine
                    }

                    continuation.invokeOnCancellation {
                        disconnectGatt(notify = true, expectedConnect = continuation)
                    }

                    try {
                        val gatt = synchronized(connectionLock) {
                            if (!continuation.isActive) return@suspendCancellableCoroutine
                            bluetoothDevice.connectGatt(
                                appContext,
                                false,
                                gattCallback,
                                BluetoothDevice.TRANSPORT_LE
                            ).also { bluetoothGatt = it }
                        }
                        if (gatt == null) {
                            failConnection(IOException("Could not create Bluetooth GATT connection"))
                        }
                    } catch (exception: SecurityException) {
                        failConnection(exception)
                    }
                }
            }
        } catch (exception: TimeoutCancellationException) {
            throw BleConnectionTimeoutException("BLE GATT connection timed out")
        }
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
        val (gatt, generation, continuation, rx) = synchronized(connectionLock) {
            if (expectedGatt != null && bluetoothGatt !== expectedGatt) return
            if (expectedConnect != null && connectContinuation !== expectedConnect) return
            val detached = DetachedConnection(bluetoothGatt, connectionGeneration, connectContinuation, readyRx)
            bluetoothGatt = null
            connectionGeneration = null
            connectContinuation = null
            connectionStageCallback = null
            discoveredRx = null
            readyRx = null
            detached
        }
        rx?.writer?.close()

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
        } catch (exception: SecurityException) {
            Log.w(TAG, "Could not disconnect BLE GATT after permission loss", exception)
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
                val error = IOException(
                    "BLE GATT connection failed: status=$status, state=$newState"
                )
                failConnection(error, gatt)
                return
            }

            if (newState == BluetoothProfile.STATE_CONNECTED) {
                if (!gatt.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH)) {
                    Log.w(TAG, "Could not request high BLE connection priority")
                }
                connectionStageCallback?.invoke(TransportConnectionStage.DISCOVERING_SERVICES)
                if (!gatt.discoverServices()) {
                    failConnection(
                        BleServiceDiscoveryException("Could not start GATT service discovery"),
                        gatt
                    )
                }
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
                        "GATT service discovery failed: status=$status"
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

            synchronized(connectionLock) {
                if (gatt !== bluetoothGatt) return
                discoveredRx = rx
            }

            if (!gatt.setCharacteristicNotification(tx, true)) {
                failConnection(BleServiceDiscoveryException("Could not enable TX notifications"), gatt)
                return
            }

            writeNotificationDescriptor(gatt, cccd)
        }

        override fun onDescriptorWrite(
            gatt: BluetoothGatt,
            descriptor: BluetoothGattDescriptor,
            status: Int
        ) {
            if (descriptor.uuid != CCCD_UUID || !isCurrentGatt(gatt)) return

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
                        "Could not write TX CCCD: status=$status"
                    ),
                    gatt
                )
                return
            }

            val continuation = synchronized(connectionLock) {
                if (gatt !== bluetoothGatt) return
                val rx = discoveredRx ?: return
                val connecting = connectContinuation ?: return
                readyRx = ReadyRx(
                    rx,
                    GattRxWriter(
                        startWrite = { bytes, writeType -> writeRx(gatt, rx, bytes, writeType) },
                        disconnect = { cause -> disconnectGatt(notify = true, expectedGatt = gatt, error = cause) }
                    )
                )
                connectionStageCallback?.invoke(TransportConnectionStage.READY_FOR_HANDSHAKE)
                connectContinuation = null
                connecting
            }
            continuation.resume(Unit) { _, _, _ -> disconnectGatt(notify = true, expectedGatt = gatt) }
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
    ): Int {
        if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.BLUETOOTH_CONNECT
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            throw BluetoothPermissionRequiredException(listOf(Manifest.permission.BLUETOOTH_CONNECT))
        }
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            gatt.writeCharacteristic(rx, bytes, writeType)
        } else {
            rx.writeType = writeType
            rx.value = bytes
            if (gatt.writeCharacteristic(rx)) BluetoothGatt.GATT_SUCCESS else BluetoothGatt.GATT_FAILURE
        }
    }

    private fun writeNotificationDescriptor(
        gatt: BluetoothGatt,
        descriptor: BluetoothGattDescriptor
    ) {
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

        val result = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            gatt.writeDescriptor(descriptor, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
        } else {
            @Suppress("DEPRECATION")
            descriptor.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
            @Suppress("DEPRECATION")
            if (gatt.writeDescriptor(descriptor)) {
                BluetoothGatt.GATT_SUCCESS
            } else {
                BluetoothGatt.GATT_FAILURE
            }
        }

        if (result != BluetoothGatt.GATT_SUCCESS) {
            failConnection(
                BleServiceDiscoveryException("Could not start TX CCCD write: status=$result"),
                gatt
            )
        }
    }

    private fun publishNotification(
        gatt: BluetoothGatt,
        characteristic: BluetoothGattCharacteristic,
        value: ByteArray?
    ) {
        if (characteristic.uuid != HarpProtocol.TX_CHARACTERISTIC_UUID) return
        val bytes = value ?: return
        synchronized(connectionLock) {
            if (gatt !== bluetoothGatt) return
            val generation = connectionGeneration ?: return
            _events.tryEmit(TransportEvent.Data(generation, bytes.copyOf()))
        }
    }

    private fun failConnection(error: Throwable, gatt: BluetoothGatt? = null) {
        disconnectGatt(notify = true, expectedGatt = gatt, error = error)
    }

    private fun isCurrentGatt(gatt: BluetoothGatt): Boolean =
        synchronized(connectionLock) { gatt === bluetoothGatt }

    private fun closeGattHandle(gatt: BluetoothGatt?) {
        try {
            gatt?.close()
        } catch (exception: SecurityException) {
            Log.w(TAG, "Could not close BLE GATT after permission loss", exception)
        }
    }

    private data class ReadyRx(
        val characteristic: BluetoothGattCharacteristic,
        val writer: GattRxWriter
    )

    private data class DetachedConnection(
        val gatt: BluetoothGatt?,
        val generation: Long?,
        val continuation: CancellableContinuation<Unit>?,
        val rx: ReadyRx?
    )

    private companion object {
        const val TAG = "BleGattInstrumentTransport"
        const val CONNECTION_TIMEOUT_MS = 15_000L
        val CCCD_UUID = java.util.UUID.fromString(
            "00002902-0000-1000-8000-00805F9B34FB"
        )
    }
}
