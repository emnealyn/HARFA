package com.example.harpapp.protocol.v3

enum class NotificationIssue {
    STRING_ID, MIDI_RANGE, TIMESTAMP, OCTAVE_SHIFT, LEVER_POSITIONS, BASE_OCTAVE,
    BATTERY_PERCENT, BATTERY_VOLTAGE, BATTERY_FLAGS
}

internal val MIDI_NOTE_RANGE = 0..127

internal fun HarpMessage.notificationIssue(): NotificationIssue? = when (this) {
    is HarpMessage.StringEvent -> when {
        stringId !in 0 until HarpProtocol.STRING_COUNT -> NotificationIssue.STRING_ID
        midi !in MIDI_NOTE_RANGE -> NotificationIssue.MIDI_RANGE
        tMs !in 0..0xFFFF -> NotificationIssue.TIMESTAMP
        else -> null
    }
    is HarpMessage.ConfigState -> when {
        octaveShift !in -1..1 -> NotificationIssue.OCTAVE_SHIFT
        lever.size != HarpProtocol.LEVER_COUNT || lever.any { it !in -1..1 } -> NotificationIssue.LEVER_POSITIONS
        baseOctave !in 0..0xFF -> NotificationIssue.BASE_OCTAVE
        else -> null
    }
    is HarpMessage.BatteryState -> when {
        percent !in 0..100 && percent != BatteryPercent.UNKNOWN -> NotificationIssue.BATTERY_PERCENT
        millivolts !in 0..0xFFFF -> NotificationIssue.BATTERY_VOLTAGE
        flags !in 0..0xFF -> NotificationIssue.BATTERY_FLAGS
        else -> null
    }
    else -> null
}
