package com.example.harpapp.device.bluetooth

import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCharacteristic
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class GattRxWriterTest {
    private val frame = byteArrayOf(3, 1, 0, 2, 3, 0)
    private val writes = mutableListOf<Pair<ByteArray, Int>>()
    private var startStatus = BluetoothGatt.GATT_SUCCESS
    private val disconnectCauses = mutableListOf<Throwable>()
    private val writer = GattRxWriter(
        startWrite = { bytes, writeType ->
            writes += bytes to writeType
            startStatus
        },
        disconnect = { disconnectCauses += it }
    )

    @Test
    fun usesWriteRequestAndCompletesOnlyAfterSuccessfulCallback() = runTest {
        val result = async { writer.write(frame) }
        runCurrent()

        val (bytes, writeType) = writes.single()
        assertArrayEquals(frame, bytes)
        assertEquals(BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT, writeType)
        assertFalse(result.isCompleted)

        writer.onWriteResponse(BluetoothGatt.GATT_SUCCESS)
        result.await()
        assertTrue(disconnectCauses.isEmpty())
    }

    @Test
    fun preservesApplicationAndStackErrorCodesFromCallback() = runTest {
        val rejectedStatuses = (0x81..0x9F).toList() + listOf(0x03, 0x05, 0x0D, 0x0F, 0x80, 0xA0, 0x101)
        for (status in rejectedStatuses) {
            val result = async { runCatching { writer.write(frame) } }
            runCurrent()
            assertFalse(result.isCompleted)

            writer.onWriteResponse(status)
            val failure = result.await().exceptionOrNull() as BleWriteResponseException
            assertEquals(status, failure.status)
        }
        assertEquals(rejectedStatuses.size, writes.size)
        assertTrue(disconnectCauses.isEmpty())
    }

    @Test
    fun failedStartIsDistinctFromCallbackStatusAndReleasesWriteSlot() = runTest {
        startStatus = 0x85
        val failure = runCatching { writer.write(frame) }.exceptionOrNull() as BleWriteStartException
        assertEquals(0x85, failure.status)

        startStatus = BluetoothGatt.GATT_SUCCESS
        val next = async { writer.write(frame) }
        runCurrent()
        assertFalse(next.isCompleted)
        writer.onWriteResponse(BluetoothGatt.GATT_SUCCESS)
        next.await()
        assertEquals(2, writes.size)
        assertTrue(disconnectCauses.isEmpty())
    }

    @Test
    fun rejectsAnotherWriteWhileWaitingForCallback() = runTest {
        val first = async { writer.write(frame) }
        runCurrent()

        val failure = runCatching { writer.write(frame) }.exceptionOrNull()
        assertTrue(failure is IllegalStateException)
        assertEquals(1, writes.size)

        writer.onWriteResponse(BluetoothGatt.GATT_SUCCESS)
        first.await()
    }

    @Test
    fun disconnectsAfterOneSecondAndDiscardsLateCallback() = runTest {
        val result = async { runCatching { writer.write(frame) } }
        runCurrent()
        advanceTimeBy(999)
        runCurrent()
        assertFalse(result.isCompleted)
        assertTrue(disconnectCauses.isEmpty())

        advanceTimeBy(1)
        runCurrent()
        val failure = result.await().exceptionOrNull()
        assertTrue(failure is BleWriteTimeoutException)
        assertEquals(failure, disconnectCauses.single())

        writer.onWriteResponse(BluetoothGatt.GATT_SUCCESS)
        assertTrue(runCatching { writer.write(frame) }.exceptionOrNull() is CancellationException)
        assertEquals(1, writes.size)
    }

    @Test
    fun connectionLossCancelsPendingWriteWithoutWaitingForTimeout() = runTest {
        val result = async { runCatching { writer.write(frame) } }
        runCurrent()

        writer.close()
        writer.onWriteResponse(BluetoothGatt.GATT_SUCCESS)
        runCurrent()
        assertTrue(result.isCompleted)
        assertTrue(result.await().exceptionOrNull() is CancellationException)
        assertEquals(0L, testScheduler.currentTime)
        assertTrue(disconnectCauses.isEmpty())
    }

    @Test
    fun cancellingCallerClosesLinkBeforeAnyFurtherWrite() = runTest {
        val pending = launch { writer.write(frame) }
        runCurrent()

        pending.cancelAndJoin()
        assertTrue(disconnectCauses.single() is CancellationException)
        assertTrue(runCatching { writer.write(frame) }.exceptionOrNull() is CancellationException)
        assertEquals(1, writes.size)
    }
}
