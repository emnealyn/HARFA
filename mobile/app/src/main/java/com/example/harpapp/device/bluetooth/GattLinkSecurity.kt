package com.example.harpapp.device.bluetooth

import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import com.example.harpapp.protocol.v3.AttErrors
import java.io.IOException

/** Pairing and subscription state for one GATT connection, serialized by the transport. */
internal class GattLinkSecurity(
    previouslyBonded: Boolean,
    private val observeEncryption: Boolean
) {
    enum class Action { NONE, START_BOND, WAIT_FOR_BOND, DISCOVER_SERVICES, WRITE_CCCD }

    private var phase = Phase.CONNECTING
    private var bonded = previouslyBonded
    private var encrypted = false
    private var failure: IOException? = null

    val canWriteCccd: Boolean
        get() = phase == Phase.WRITING_CCCD && bonded && (!observeEncryption || encrypted)

    val canUseRx: Boolean
        get() = phase == Phase.READY

    fun onConnected(bondState: Int): Action {
        if (phase != Phase.CONNECTING) return Action.NONE
        if (bondState == BluetoothDevice.BOND_BONDED) return beginDiscovery()
        if (bonded && bondState == BluetoothDevice.BOND_NONE) onKeyMissing()
        if (bonded) fail(BleLinkEncryptionException("Android is pairing again instead of using the saved HARFA bond"))

        phase = Phase.PAIRING
        return if (bondState == BluetoothDevice.BOND_BONDING) Action.WAIT_FOR_BOND else Action.START_BOND
    }

    fun onBondChanged(bondState: Int): Action {
        if (phase == Phase.FAILED) return Action.NONE
        return when (bondState) {
            BluetoothDevice.BOND_BONDED -> if (phase == Phase.PAIRING) beginDiscovery() else Action.NONE
            BluetoothDevice.BOND_NONE -> when {
                bonded -> onKeyMissing()
                phase == Phase.PAIRING -> fail(BlePairingException("Android reported that HARFA pairing failed"))
                else -> Action.NONE
            }
            BluetoothDevice.BOND_BONDING -> if (bonded) {
                fail(BleLinkEncryptionException("Android is pairing again instead of using the saved HARFA bond"))
            } else Action.NONE
            else -> Action.NONE
        }
    }

    fun onKeyMissing(): Nothing = fail(BleBondLostException("The stored HARFA keys could not be used"))

    fun onEncryptionChanged(status: Int, enabled: Boolean, keySize: Int): Action {
        if (phase == Phase.FAILED) return Action.NONE
        if (status != BluetoothGatt.GATT_SUCCESS || (!enabled && encrypted)) {
            if (bonded && status == HCI_PIN_OR_KEY_MISSING) onKeyMissing()
            fail(securityFailure("HARFA LE encryption failed: status=$status, enabled=$enabled"))
        }
        if (!enabled) return Action.NONE
        if (keySize > 0 && keySize != ENCRYPTION_KEY_SIZE) {
            fail(securityFailure("HARFA LE encryption key size is $keySize"))
        }
        encrypted = true
        return if (phase == Phase.WAITING_FOR_ENCRYPTION) beginCccdWrite() else Action.NONE
    }

    fun onServicesDiscovered(): Action {
        if (phase != Phase.DISCOVERING) return Action.NONE
        if (observeEncryption && !encrypted) {
            phase = Phase.WAITING_FOR_ENCRYPTION
            return Action.NONE
        }
        // Older Android releases do not expose link encryption to apps. The instrument's
        // encrypted-write permission on the CCCD is enforced before its value can change.
        return beginCccdWrite()
    }

    fun onCccdResponse(status: Int): Boolean {
        if (!canWriteCccd) return false
        if (AttErrors.isSecurityError(status)) {
            fail(BleAttSecurityException(status, "CCCD"))
        }
        if (status != BluetoothGatt.GATT_SUCCESS) {
            fail(BleServiceDiscoveryException("Could not write TX CCCD: status=$status"))
        }
        phase = Phase.READY
        return true
    }

    fun onDisconnected(status: Int, newState: Int): IOException = failure ?: when {
        phase == Phase.PAIRING -> BlePairingException("GATT disconnected before HARFA pairing completed: status=$status")
        bonded && status == HCI_PIN_OR_KEY_MISSING -> BleBondLostException("GATT link key is missing")
        bonded && status == HCI_AUTHENTICATION_FAILURE -> BleLinkEncryptionException("GATT authentication failed: status=$status")
        else -> IOException("BLE GATT connection failed: status=$status, state=$newState")
    }

    fun onTimeout(): IOException = failure ?: when (phase) {
        Phase.PAIRING -> BlePairingException("Timed out waiting for HARFA pairing")
        Phase.WAITING_FOR_ENCRYPTION -> BleLinkEncryptionException("Android did not confirm HARFA LE encryption")
        else -> BleConnectionTimeoutException("BLE GATT connection timed out")
    }

    private fun beginDiscovery(): Action {
        bonded = true
        phase = Phase.DISCOVERING
        return Action.DISCOVER_SERVICES
    }

    private fun beginCccdWrite(): Action {
        phase = Phase.WRITING_CCCD
        return Action.WRITE_CCCD
    }

    private fun securityFailure(message: String): IOException =
        if (phase == Phase.PAIRING) BlePairingException(message) else BleLinkEncryptionException(message)

    private fun fail(error: IOException): Nothing {
        failure = error
        phase = Phase.FAILED
        throw error
    }

    private enum class Phase {
        CONNECTING, PAIRING, DISCOVERING, WAITING_FOR_ENCRYPTION, WRITING_CCCD, READY, FAILED
    }

    private companion object {
        const val ENCRYPTION_KEY_SIZE = 16
        // Connection state and encryption broadcasts report HCI status.
        const val HCI_AUTHENTICATION_FAILURE = 0x05
        const val HCI_PIN_OR_KEY_MISSING = 0x06
    }
}
