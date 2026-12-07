package com.example.harpapp.protocol.v3

import java.util.UUID

object HarpProtocol {
    const val VERSION_MAJOR = 3
    const val VERSION_MINOR = 0

    const val HEADER_SIZE = 5
    const val MAX_PAYLOAD_SIZE = 15
    const val MAX_FRAME_SIZE = HEADER_SIZE + MAX_PAYLOAD_SIZE

    const val STRING_COUNT = 15
    const val LEVER_COUNT = 7

    const val WRITE_RESPONSE_TIMEOUT_MS = 1_000L

    val SERVICE_UUID: UUID = UUID.fromString("3CFB0001-6F66-44DE-A34A-0BCE651D326C")
    val RX_CHARACTERISTIC_UUID: UUID = UUID.fromString("3CFB0002-6F66-44DE-A34A-0BCE651D326C")
    val TX_CHARACTERISTIC_UUID: UUID = UUID.fromString("3CFB0003-6F66-44DE-A34A-0BCE651D326C")
}

enum class MessageType(val code: Int, val minPayloadSize: Int) {
    HELLO(0x01, 2),
    DEVICE_INFO(0x02, 13),
    STATE_REQUEST(0x03, 1),
    ERROR(0x11, 3),
    BATTERY_STATE(0x12, 4),
    STRING_EVENT(0x20, 4),
    CONFIG_STATE(0x21, 9),
    LED_SET(0x30, 3),
    LESSON_START(0x31, 2),
    LESSON_STEP(0x32, 4),
    LESSON_RESULT(0x33, 1),
    LESSON_END(0x34, 0),
    LESSON_PAUSE(0x35, 1);

    companion object {
        val WITHDRAWN_CODES: Set<Int> = setOf(0x10)

        fun fromCode(code: Int): MessageType? = entries.firstOrNull { it.code == code }
    }
}

enum class StatusCode(val code: Int) {
    OK(0x00),
    UNSUPPORTED_VERSION(0x01),
    UNKNOWN_TYPE(0x02),
    MALFORMED(0x03),
    INVALID_ARGUMENT(0x04),
    NOT_READY(0x05),
    BUSY(0x06),
    INTERNAL(0x07),
    STALE_SESSION(0x08);

    companion object {
        const val MAX_CODE = AttErrors.APPLICATION_ERROR_MAX - AttErrors.APPLICATION_ERROR_BASE

        fun fromCode(code: Int): StatusCode? = entries.firstOrNull { it.code == code }
    }
}

object AttErrors {
    const val SUCCESS = 0x00
    const val APPLICATION_ERROR_BASE = 0x80
    const val APPLICATION_ERROR_MAX = 0x9F

    const val WRITE_NOT_PERMITTED = 0x03
    const val INSUFFICIENT_AUTHENTICATION = 0x05
    const val INVALID_ATTRIBUTE_VALUE_LENGTH = 0x0D
    const val INSUFFICIENT_ENCRYPTION = 0x0F

    fun fromStatus(statusCode: Int): Int {
        require(statusCode in StatusCode.OK.code..StatusCode.MAX_CODE) {
            "Status $statusCode does not fit in an ATT application error"
        }
        return if (statusCode == StatusCode.OK.code) SUCCESS else APPLICATION_ERROR_BASE + statusCode
    }

    fun fromStatus(status: StatusCode): Int = fromStatus(status.code)

    fun toStatusCode(attError: Int): Int? = when (attError) {
        SUCCESS -> StatusCode.OK.code
        in APPLICATION_ERROR_BASE + 1..APPLICATION_ERROR_MAX -> attError - APPLICATION_ERROR_BASE
        else -> null
    }

    fun isSecurityError(attError: Int): Boolean =
        attError == INSUFFICIENT_AUTHENTICATION || attError == INSUFFICIENT_ENCRYPTION
}

object Capabilities {
    const val LEDS = 1 shl 0
    const val BATTERY = 1 shl 1
    const val LESSON = 1 shl 2
    const val DISPLAY = 1 shl 3
    const val KNOWN_MASK = LEDS or BATTERY or LESSON or DISPLAY
}

object StateRequestFlags {
    const val CONFIG = 1 shl 0
    const val BATTERY = 1 shl 1
    const val KNOWN_MASK = CONFIG or BATTERY
}

object BatteryFlags {
    const val CHARGING = 1 shl 0
    const val EXTERNAL_POWER = 1 shl 1
    const val LOW = 1 shl 2
    const val KNOWN_MASK = CHARGING or EXTERNAL_POWER or LOW
}

object LedMode {
    const val STEADY = 0x00
    const val BLINK = 0x01
}

object LessonResultCode {
    const val MISS = 0x00
    const val HIT = 0x01
    const val COMPLETE = 0x02
}

object LessonPauseCode {
    const val RESUME = 0x00
    const val PAUSE = 0x01
}

object SessionIds {
    const val NONE = 0x00
    const val MIN = 0x01
    const val MAX = 0xFF
}

object BatteryPercent {
    const val UNKNOWN = 0xFF
}
