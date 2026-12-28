package com.example.harpapp.device

import com.example.harpapp.domain.model.InstrumentEvent.HardwareFault
import com.example.harpapp.domain.model.LessonInput
import com.example.harpapp.domain.model.NoteEvent
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.flow

internal class LessonInputStream(
    extraBufferCapacity: Int,
    onBufferOverflow: BufferOverflow = BufferOverflow.SUSPEND
) {
    private data class Received(val input: LessonInput, val lastFault: HardwareFault?)

    private val lastFault = AtomicReference<HardwareFault?>()
    private val incoming = MutableSharedFlow<Received>(
        extraBufferCapacity = extraBufferCapacity,
        onBufferOverflow = onBufferOverflow
    )
    val subscriptionCount = incoming.subscriptionCount

    val inputs: Flow<LessonInput> = flow {
        var deliveredFault = lastFault.get()
        incoming.collect { (input, fault) ->
            // A buffered note carries its preceding fault in case DROP_OLDEST removed the fault itself.
            if (input is NoteEvent && fault != null && fault !== deliveredFault) emit(fault)
            deliveredFault = fault
            emit(input)
        }
    }

    fun tryEmit(input: LessonInput): Boolean = incoming.tryEmit(received(input))

    suspend fun emit(input: LessonInput) = incoming.emit(received(input))

    private fun received(input: LessonInput): Received {
        val fault = when (input) {
            is HardwareFault -> input.also(lastFault::set)
            is NoteEvent -> lastFault.get()
        }
        return Received(input, fault)
    }
}
