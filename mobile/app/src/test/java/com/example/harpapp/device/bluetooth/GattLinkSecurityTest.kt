package com.example.harpapp.device.bluetooth

import android.bluetooth.BluetoothDevice.BOND_BONDED
import android.bluetooth.BluetoothDevice.BOND_BONDING
import android.bluetooth.BluetoothDevice.BOND_NONE
import android.bluetooth.BluetoothGatt
import com.example.harpapp.device.bluetooth.GattLinkSecurity.Action
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class GattLinkSecurityTest {
    @Test
    fun newDeviceStartsBondingBeforeServiceDiscoveryAndWaitsForEncryption() {
        val security = GattLinkSecurity(previouslyBonded = false, observeEncryption = true)
        assertEquals(Action.START_BOND, security.onConnected(BOND_NONE))
        assertEquals(Action.NONE, security.onServicesDiscovered())
        assertEquals(Action.NONE, security.onBondChanged(BOND_BONDING))
        assertFalse(security.canWriteCccd)

        assertEquals(Action.DISCOVER_SERVICES, security.onBondChanged(BOND_BONDED))
        assertEquals(Action.NONE, security.onServicesDiscovered())
        assertFalse(security.canWriteCccd)
        assertFalse(security.onCccdResponse(BluetoothGatt.GATT_SUCCESS))

        assertEquals(Action.WRITE_CCCD, security.onEncryptionChanged(status = 0, enabled = true, keySize = 16))
        assertTrue(security.canWriteCccd)
        assertFalse(security.canUseRx)
        assertTrue(security.onCccdResponse(BluetoothGatt.GATT_SUCCESS))
        assertTrue(security.canUseRx)
        assertFalse(security.canWriteCccd)
    }

    @Test
    fun encryptionBeforeTheBondBroadcastDoesNotSkipBondingOrDiscovery() {
        val security = GattLinkSecurity(previouslyBonded = false, observeEncryption = true)
        assertEquals(Action.WAIT_FOR_BOND, security.onConnected(BOND_BONDING))
        assertEquals(Action.NONE, security.onEncryptionChanged(status = 0, enabled = true, keySize = 16))
        assertFalse(security.canWriteCccd)
        assertEquals(Action.DISCOVER_SERVICES, security.onBondChanged(BOND_BONDED))
        assertEquals(Action.WRITE_CCCD, security.onServicesDiscovered())
        assertEquals(Action.NONE, security.onBondChanged(BOND_BONDED))
        assertEquals(Action.NONE, security.onServicesDiscovered())
    }

    @Test
    fun storedBondSkipsPairingAndWaitsForEncryptionOfThisConnection() {
        val security = GattLinkSecurity(previouslyBonded = true, observeEncryption = true)
        assertEquals(Action.DISCOVER_SERVICES, security.onConnected(BOND_BONDED))
        assertEquals(Action.NONE, security.onServicesDiscovered())
        assertEquals(Action.NONE, security.onEncryptionChanged(status = 0, enabled = false, keySize = 0))
        assertFalse(security.canWriteCccd)
        assertEquals(Action.WRITE_CCCD, security.onEncryptionChanged(status = 0, enabled = true, keySize = 16))
    }

    @Test
    fun encryptionEventBeforeGattConnectedStillRequiresBondAndDiscovery() {
        val security = GattLinkSecurity(previouslyBonded = true, observeEncryption = true)
        assertEquals(Action.NONE, security.onEncryptionChanged(status = 0, enabled = true, keySize = 16))
        assertFalse(security.canWriteCccd)
        assertEquals(Action.DISCOVER_SERVICES, security.onConnected(BOND_BONDED))
        assertEquals(Action.WRITE_CCCD, security.onServicesDiscovered())
    }

    @Test
    fun legacyAndroidUsesProtectedCccdAfterBondingAndWaitsForTheWriteResponse() {
        val security = GattLinkSecurity(previouslyBonded = false, observeEncryption = false)
        assertEquals(Action.START_BOND, security.onConnected(BOND_NONE))
        assertFalse(security.onCccdResponse(BluetoothGatt.GATT_SUCCESS))
        assertEquals(Action.DISCOVER_SERVICES, security.onBondChanged(BOND_BONDED))
        assertEquals(Action.WRITE_CCCD, security.onServicesDiscovered())
        assertTrue(security.onCccdResponse(BluetoothGatt.GATT_SUCCESS))
    }

    @Test
    fun pairingRefusalAndDisconnectBeforeBondingArePairingFailures() {
        val refused = GattLinkSecurity(previouslyBonded = false, observeEncryption = false)
        refused.onConnected(BOND_NONE)
        assertThrows(BlePairingException::class.java) { refused.onBondChanged(BOND_NONE) }
        assertEquals(Action.NONE, refused.onBondChanged(BOND_BONDED))
        assertFalse(refused.canWriteCccd)

        val disconnected = GattLinkSecurity(previouslyBonded = false, observeEncryption = true)
        disconnected.onConnected(BOND_BONDING)
        assertTrue(disconnected.onDisconnected(status = 0, newState = 0) is BlePairingException)
        assertTrue(disconnected.onTimeout() is BlePairingException)
    }

    @Test
    fun securityErrorsFromTheCccdRequireSecureLinkRecoveryWithEitherBond() {
        for (status in listOf(0x05, 0x0F)) {
            val newlyPaired = GattLinkSecurity(previouslyBonded = false, observeEncryption = false)
            newlyPaired.onConnected(BOND_NONE)
            newlyPaired.onBondChanged(BOND_BONDED)
            newlyPaired.onServicesDiscovered()
            val newBondError = assertThrows(BleAttSecurityException::class.java) { newlyPaired.onCccdResponse(status) }
            assertEquals(status, newBondError.status)
            assertFalse(newlyPaired.onCccdResponse(BluetoothGatt.GATT_SUCCESS))

            val savedBond = GattLinkSecurity(previouslyBonded = true, observeEncryption = false)
            savedBond.onConnected(BOND_BONDED)
            savedBond.onServicesDiscovered()
            val savedBondError = assertThrows(BleAttSecurityException::class.java) { savedBond.onCccdResponse(status) }
            assertEquals(status, savedBondError.status)
            assertFalse(savedBond.onCccdResponse(BluetoothGatt.GATT_SUCCESS))
        }
    }

    @Test
    fun authenticationFailureAloneDoesNotProveTheBondWasLost() {
        val security = GattLinkSecurity(previouslyBonded = true, observeEncryption = true)
        security.onConnected(BOND_BONDED)
        assertTrue(security.onDisconnected(status = 0x05, newState = 0) is BleLinkEncryptionException)
        assertThrows(BleLinkEncryptionException::class.java) {
            security.onEncryptionChanged(status = 0x05, enabled = false, keySize = 0)
        }
    }

    @Test
    fun bondLostBeforeConnectionNeverStartsANewPairing() {
        val security = GattLinkSecurity(previouslyBonded = true, observeEncryption = true)
        assertThrows(BleBondLostException::class.java) { security.onConnected(BOND_NONE) }
        assertEquals(Action.NONE, security.onConnected(BOND_NONE))
    }

    @Test
    fun keyLossAfterSubscriptionIsReportedAsLostBond() {
        val security = GattLinkSecurity(previouslyBonded = true, observeEncryption = false)
        security.onConnected(BOND_BONDED)
        security.onServicesDiscovered()
        assertTrue(security.onCccdResponse(BluetoothGatt.GATT_SUCCESS))
        val error = assertThrows(BleBondLostException::class.java) { security.onKeyMissing() }
        assertEquals(error, security.onDisconnected(status = 0, newState = 0))
        assertFalse(security.canUseRx)
    }

    @Test
    fun droppedBondAndAuthenticationFailureAreReportedAsLostBond() {
        val security = GattLinkSecurity(previouslyBonded = true, observeEncryption = true)
        security.onConnected(BOND_BONDED)
        assertTrue(security.onDisconnected(status = 0x06, newState = 0) is BleBondLostException)
        assertThrows(BleBondLostException::class.java) { security.onBondChanged(BOND_NONE) }
    }

    @Test
    fun missingEncryptionConfirmationOrLossOfEncryptionBlocksCccd() {
        val security = GattLinkSecurity(previouslyBonded = true, observeEncryption = true)
        security.onConnected(BOND_BONDED)
        security.onServicesDiscovered()
        assertTrue(security.onTimeout() is BleLinkEncryptionException)
        assertEquals(Action.WRITE_CCCD, security.onEncryptionChanged(status = 0, enabled = true, keySize = 16))
        assertThrows(BleLinkEncryptionException::class.java) {
            security.onEncryptionChanged(status = 0, enabled = false, keySize = 0)
        }
        assertFalse(security.canWriteCccd)
    }
}
