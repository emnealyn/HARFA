package com.example.harpapp.domain.repository

import com.example.harpapp.domain.model.ConnectionState
import com.example.harpapp.domain.model.InstrumentCapabilities
import com.example.harpapp.domain.model.InstrumentCommand
import com.example.harpapp.domain.model.InstrumentDevice
import com.example.harpapp.domain.model.InstrumentEvent
import com.example.harpapp.domain.model.InstrumentState
import com.example.harpapp.domain.model.LessonInput
import com.example.harpapp.domain.model.NoteEvent
import com.example.harpapp.domain.model.SessionId
import com.example.harpapp.domain.model.BatteryStatus
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filterIsInstance

interface InstrumentRepository {
    val connectionState: Flow<ConnectionState>
    val connectedDeviceName: Flow<String?>
    val connectedDeviceId: Flow<Long?>
    val discoveredDevices: Flow<List<InstrumentDevice>>

    /** Zdarzenia stanu i błędów harfy. */
    val events: Flow<InstrumentEvent>

    /** Zagrania i awarie używane przez lekcję, w kolejności odbioru z harfy. */
    val lessonInputs: Flow<LessonInput>

    /** Zagrania strun zgłoszone przez harfę (`STRING_EVENT`, docs/domain-model.md §4). */
    val noteEvents: Flow<NoteEvent> get() = lessonInputs.filterIsInstance<NoteEvent>()

    /** Aktualne strojenie harfy (`CONFIG_STATE`). Przed pierwszą ramką: [InstrumentState.DEFAULT]. */
    val instrumentState: Flow<InstrumentState>

    val configurationKnown: Flow<Boolean>

    val capabilities: Flow<InstrumentCapabilities>

    val batteryStatus: Flow<BatteryStatus?>

    val currentSession: StateFlow<SessionId?>

    suspend fun scanForDevices()

    suspend fun connect(device: InstrumentDevice)

    suspend fun send(command: InstrumentCommand, session: SessionId)

    fun disconnect()
}
