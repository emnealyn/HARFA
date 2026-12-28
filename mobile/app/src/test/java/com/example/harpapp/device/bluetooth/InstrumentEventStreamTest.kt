package com.example.harpapp.device.bluetooth

import com.example.harpapp.domain.model.Accidental
import com.example.harpapp.domain.model.BatteryPowerState
import com.example.harpapp.domain.model.BatteryStatus
import com.example.harpapp.domain.model.InstrumentEvent
import com.example.harpapp.domain.model.InstrumentState
import com.example.harpapp.domain.model.LessonInput
import com.example.harpapp.domain.model.NoteEvent
import com.example.harpapp.domain.model.NoteName
import com.example.harpapp.domain.model.SessionId
import com.example.harpapp.domain.model.StringId
import com.example.harpapp.protocol.v3.DecodeResult
import com.example.harpapp.protocol.v3.HarpCodec
import com.example.harpapp.protocol.v3.HarpMessage
import com.example.harpapp.protocol.v3.TestVectors
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InstrumentEventStreamTest {

    private val stream = InstrumentEventStream()

    private fun message(vectorName: String): HarpMessage {
        val frame = TestVectors.bytes(TestVectors.all.single { it.get("name").asString == vectorName })
        return (HarpCodec.decode(frame) as DecodeResult.Success).message
    }

    private fun collectNoteEvents(block: () -> Unit): List<NoteEvent> = runBlocking {
        val events = mutableListOf<NoteEvent>()
        val job = launch(start = CoroutineStart.UNDISPATCHED) {
            stream.lessonInputs.filterIsInstance<NoteEvent>().collect { events += it }
        }
        block()
        yield() // pozwala kolektorowi odebrać zdarzenia z bufora przed anulowaniem
        job.cancel()
        events
    }

    @Test
    fun stringEventEmitujeDoOsobnegoStrumieniaNut() {
        val expected = NoteEvent(StringId.of(11)!!, midi = 67, timestampMs = 5000)

        val events = collectNoteEvents {
            assertTrue(stream.acceptNote(message("string_event_g4") as HarpMessage.StringEvent))
        }

        assertEquals(listOf(expected), events)
    }

    @Test
    fun awariaPoprzedzaNutyNawetPoWypelnieniuBufora() = runBlocking {
        val received = mutableListOf<LessonInput>()
        val collector = launch(start = CoroutineStart.UNDISPATCHED) {
            stream.lessonInputs.collect { received += it }
        }
        val fault = InstrumentEvent.HardwareFault(SessionId(1))

        stream.acceptHardwareFault(fault)
        repeat(65) { index ->
            stream.acceptNote(HarpMessage.StringEvent(seq = index, stringId = 0, midi = 48, tMs = index))
        }
        yield()
        collector.cancel()

        assertEquals(fault, received.first())
        assertEquals(1, received.count { it is InstrumentEvent.HardwareFault })
        assertEquals((1..64).toList(), received.filterIsInstance<NoteEvent>().map { it.timestampMs })
    }

    @Test
    fun configStateZmieniaStrojenieIZwracaConfigurationUpdated() {
        val event = stream.accept(message("config_state_a_sharp"))

        assertTrue(event is InstrumentEvent.ConfigurationUpdated)
        assertEquals(Accidental.SHARP, stream.instrumentState.value.lever(NoteName.A))
        assertEquals(stream.instrumentState.value, (event as InstrumentEvent.ConfigurationUpdated).state)
    }

    @Test
    fun resetPrzywracaStrojenieDomyslne() {
        stream.accept(message("config_state_a_sharp"))
        stream.reset()

        assertEquals(InstrumentState.DEFAULT, stream.instrumentState.value)
    }

    @Test
    fun configStateUstawiaKonfiguracjeJakoZnana() {
        assertFalse(stream.configurationKnown.value)

        stream.accept(message("config_state_a_sharp"))

        assertTrue(stream.configurationKnown.value)
    }

    @Test
    fun configStatePozaZakresemMidiZachowujeStanIAkceptujeKolejnaPoprawnaKonfiguracje() {
        val valid = message("config_state_a_sharp") as HarpMessage.ConfigState
        assertNull(stream.accept(valid.copy(baseOctave = 255)))
        assertFalse(stream.configurationKnown.value)

        stream.accept(valid)
        val before = stream.instrumentState.value
        assertNull(stream.accept(valid.copy(baseOctave = 255)))
        assertEquals(before, stream.instrumentState.value)

        stream.accept(valid.copy(baseOctave = 2))
        assertEquals(2, stream.instrumentState.value.baseOctave)
        assertEquals(Accidental.SHARP, stream.instrumentState.value.lever(NoteName.A))
    }

    @Test
    fun resetUstawiaKonfiguracjeJakoNieznana() {
        stream.accept(message("config_state_a_sharp"))
        stream.reset()

        assertFalse(stream.configurationKnown.value)
    }

    @Test
    fun batteryStateZapisujeStanIZwracaBatteryUpdated() {
        val event = stream.accept(message("battery_state_low"))

        val expected = BatteryStatus(15, 3450, BatteryPowerState.DISCHARGING, isLow = true)
        assertEquals(InstrumentEvent.BatteryUpdated(expected), event)
        assertEquals(expected, stream.batteryStatus.value)
    }

    @Test
    fun resetCzysciStanBaterii() {
        stream.accept(message("battery_state_normal"))
        stream.reset()

        assertNull(stream.batteryStatus.value)
    }

    @Test
    fun niepoprawnyBatteryStateNieNadpisujeStanu() {
        stream.accept(message("battery_state_normal"))
        val before = stream.batteryStatus.value

        assertNull(stream.accept(HarpMessage.BatteryState(seq = 0, percent = 101, millivolts = 0, flags = 0)))
        assertEquals(before, stream.batteryStatus.value)
    }

    @Test
    fun inneINiepoprawneWiadomosciSaPomijane() {
        val events = collectNoteEvents {
            assertNull(stream.accept(HarpMessage.LessonEnd(seq = 0)))
            assertFalse(stream.acceptNote(HarpMessage.StringEvent(seq = 0, stringId = 15, midi = 60, tMs = 0)))
            assertNull(
                stream.accept(HarpMessage.ConfigState(seq = 0, octaveShift = 5, lever = List(7) { 0 }, baseOctave = 2))
            )
        }

        assertTrue(events.isEmpty())
        assertEquals(InstrumentState.DEFAULT, stream.instrumentState.value)
    }
}
