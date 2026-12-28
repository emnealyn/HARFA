package com.example.harpapp.device.bluetooth

import com.example.harpapp.domain.model.InstrumentDevice
import kotlinx.coroutines.flow.Flow
import java.io.IOException

internal sealed interface TransportEvent {
    val generation: Long

    data class Data(override val generation: Long, val bytes: ByteArray) : TransportEvent

    data class Disconnected(override val generation: Long, val cause: Throwable) : TransportEvent
}

internal enum class TransportConnectionStage {
    CONNECTING,
    PAIRING,
    DISCOVERING_SERVICES,
    READY_FOR_HANDSHAKE
}

internal class BluetoothUnavailableException(
    message: String
) : IOException(message)

internal class BleConnectionTimeoutException(
    message: String
) : IOException(message)

internal class BleServiceDiscoveryException(
    message: String,
    val status: Int? = null
) : IOException(message)

internal class BleGattConnectionException(val status: Int, newState: Int) :
    IOException("BLE GATT connection failed: status=$status, state=$newState")

internal class BlePairingException(message: String) : IOException(message)

internal class BleBondLostException(message: String, cause: Throwable? = null) : IOException(message, cause)

internal class BleLinkEncryptionException(message: String) : IOException(message)

internal class BleAttSecurityException(val status: Int, attribute: String, cause: Throwable? = null) :
    IOException("HARFA $attribute requires a secure link: ATT 0x${status.toString(16)}", cause)

internal class BleWriteStartException(val status: Int) :
    IOException("Could not start RX write: status=$status")

internal class BleWriteResponseException(val status: Int) :
    IOException("RX write failed: status=$status")

internal class BleWriteTimeoutException : IOException("No ATT write response received within 1 s")

internal interface InstrumentTransport {
    val events: Flow<TransportEvent>

    suspend fun connect(
        device: InstrumentDevice,
        generation: Long,
        onStage: (TransportConnectionStage) -> Unit
    )

    /** Waits for the write response. Rejected writes throw [BleWriteResponseException]. */
    suspend fun send(generation: Long, bytes: ByteArray)

    fun disconnect()
}
