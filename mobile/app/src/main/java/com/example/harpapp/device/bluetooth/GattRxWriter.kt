package com.example.harpapp.device.bluetooth

import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCharacteristic
import com.example.harpapp.protocol.v3.HarpProtocol
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeoutOrNull

/** Owns the outstanding RX write for one GATT connection. */
internal class GattRxWriter(
    private val startWrite: (ByteArray, Int) -> Int,
    private val disconnect: (Throwable) -> Unit
) {
    private val lock = Any()
    private var closed = false
    private var pending: CompletableDeferred<Int>? = null

    suspend fun write(bytes: ByteArray) {
        currentCoroutineContext().ensureActive()
        val response = CompletableDeferred<Int>()
        synchronized(lock) {
            if (closed) throw CancellationException("BLE GATT connection is closed")
            check(pending == null) { "Another BLE write is already pending" }
            pending = response
            try {
                val status = startWrite(bytes, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT)
                if (status != BluetoothGatt.GATT_SUCCESS) throw BleWriteStartException(status)
            } catch (exception: Exception) {
                pending = null
                throw exception
            }
        }

        try {
            val status = withTimeoutOrNull(HarpProtocol.WRITE_RESPONSE_TIMEOUT_MS) { response.await() }
            if (status == null) {
                val timeout = BleWriteTimeoutException()
                abandonWrite(response, timeout)
                throw timeout
            }
            if (status != BluetoothGatt.GATT_SUCCESS) throw BleWriteResponseException(status)
        } catch (exception: CancellationException) {
            // A cancelled caller may leave an ATT request on the link with a callback still due.
            abandonWrite(response, exception)
            throw exception
        } finally {
            synchronized(lock) {
                if (pending === response) pending = null
            }
        }
    }

    fun onWriteResponse(status: Int) {
        val response = synchronized(lock) { pending }
        response?.complete(status)
    }

    fun close() {
        val response = synchronized(lock) {
            closed = true
            pending.also { pending = null }
        }
        response?.cancel(CancellationException("BLE GATT connection was closed during RX write"))
    }

    private fun abandonWrite(response: CompletableDeferred<Int>, cause: Throwable) {
        synchronized(lock) {
            if (pending !== response) return
            pending = null
            closed = true
        }
        disconnect(cause)
    }
}
