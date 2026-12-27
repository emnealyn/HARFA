package com.example.harpapp.device.bluetooth

import android.util.Log
import com.example.harpapp.domain.model.ConnectionState
import com.example.harpapp.domain.model.InstrumentCommand
import com.example.harpapp.domain.usecase.LessonCommandFailure
import com.example.harpapp.protocol.v3.MessageType
import com.example.harpapp.protocol.v3.NotificationIssue
import com.example.harpapp.protocol.v3.StatusCode

internal class BleDiagnostics(
    private val write: (Int, String) -> Unit = { priority, message ->
        Log.println(priority, "HarfaBLE", message)
    }
) {
    enum class Event(val priority: Int) {
        SCAN_FAILED(Log.WARN),
        CONNECTING(Log.INFO),
        CONNECTED(Log.INFO),
        RETRYING(Log.WARN),
        CONNECTION_FAILED(Log.ERROR),
        CONNECTION_LOST(Log.WARN),
        GATT_DISCONNECT_FAILED(Log.WARN),
        GATT_CLOSE_FAILED(Log.WARN),
        CONNECTION_PRIORITY_REJECTED(Log.WARN),
        COMMAND_REJECTED(Log.WARN),
        LESSON_COMMAND_FAILED(Log.WARN),
        INVALID_FRAME(Log.WARN),
        INVALID_MESSAGE(Log.WARN),
        INSTRUMENT_ERROR(Log.WARN),
        SEQUENCE_GAP(Log.WARN),
        STATE_REQUEST_FAILED(Log.WARN)
    }

    enum class Stage { SCAN, CONNECT, PAIRING, SERVICE_DISCOVERY, HANDSHAKE, CONNECTED, DISCONNECT, COMMAND, NOTIFICATION }

    // Keep exception messages, device identifiers, and payloads out of this formatter.
    fun record(
        event: Event,
        stage: Stage,
        failure: ConnectionState? = null,
        attempt: Int? = null,
        cause: Throwable? = null,
        messageType: MessageType? = null,
        protocolStatus: StatusCode? = null,
        notificationIssue: NotificationIssue? = null
    ) {
        val reason = notificationIssue?.name?.lowercase() ?: when (failure) {
            is ConnectionState.ERROR -> failure.error.code.name.lowercase()
            ConnectionState.PERMISSION_REQUIRED -> "permission_required"
            ConnectionState.BLUETOOTH_DISABLED -> "bluetooth_disabled"
            else -> null
        }
        val status = when (cause) {
            is BleScanException -> cause.status
            is BleGattConnectionException -> cause.status
            is BleServiceDiscoveryException -> cause.status
            is BleAttSecurityException -> cause.status
            is BleWriteStartException -> cause.status
            is BleWriteResponseException -> cause.status
            is HarpWriteRejectedException -> cause.attStatus
            else -> null
        }
        val harpStatus = protocolStatus ?: (cause as? HarpWriteRejectedException)
            ?.protocolStatus?.let { StatusCode.fromCode(it) }

        write(event.priority, buildString {
            append("event=ble_${event.name.lowercase()} stage=${stage.name.lowercase()}")
            reason?.let { append(" reason=$it") }
            attempt?.let { append(" attempt=$it") }
            status?.let { append(" status=$it") }
            messageType?.let { append(" message_type=${it.name.lowercase()}") }
            harpStatus?.let { append(" protocol_status=${it.name.lowercase()}") }
        })
    }

    fun recordLessonCommandFailure(failure: LessonCommandFailure) {
        val type = when (failure.command) {
            is InstrumentCommand.StartLesson -> MessageType.LESSON_START
            is InstrumentCommand.LessonStep -> MessageType.LESSON_STEP
            is InstrumentCommand.LessonResult -> MessageType.LESSON_RESULT
            is InstrumentCommand.PauseLesson -> MessageType.LESSON_PAUSE
            InstrumentCommand.EndLesson -> MessageType.LESSON_END
            is InstrumentCommand.SetLeds -> MessageType.LED_SET
            is InstrumentCommand.RequestState -> MessageType.STATE_REQUEST
        }
        record(Event.LESSON_COMMAND_FAILED, Stage.COMMAND, cause = failure.cause, messageType = type)
    }
}
