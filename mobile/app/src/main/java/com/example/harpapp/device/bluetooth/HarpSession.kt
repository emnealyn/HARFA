package com.example.harpapp.device.bluetooth

import com.example.harpapp.protocol.v3.AttErrors
import com.example.harpapp.protocol.v3.DecodeResult
import com.example.harpapp.protocol.v3.HarpCodec
import com.example.harpapp.protocol.v3.HarpMessage
import com.example.harpapp.protocol.v3.HarpProtocol
import com.example.harpapp.protocol.v3.MessageType
import com.example.harpapp.protocol.v3.NotificationIssue
import com.example.harpapp.protocol.v3.StatusCode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException

internal sealed interface HarpSessionEvent {
    data class Message(val message: HarpMessage, val sequenceGap: SequenceGap? = null) : HarpSessionEvent
    data class InvalidFrame(
        val status: StatusCode,
        val messageType: MessageType? = null,
        val notificationIssue: NotificationIssue? = null
    ) : HarpSessionEvent
    data class UnsupportedVersion(val error: HarpProtocolVersionException) : HarpSessionEvent
    data object Ignored : HarpSessionEvent
}

internal data class SequenceGap(val expectedSequence: Int, val actualSequence: Int)

internal class HarpSession(private val sendFrame: suspend (Long, ByteArray) -> Unit) {
    private val lock = Any()
    private val writeMutex = Mutex()
    private var connection: Connection? = null
    private var lastGeneration = 0L

    val currentGeneration: Long?
        get() = synchronized(lock) { connection?.generation }

    fun openConnection(): Long = synchronized(lock) {
        check(connection == null) { "A new HARFA session requires a new BLE connection" }
        (++lastGeneration).also { connection = Connection(it) }
    }

    suspend fun start(generation: Long): HarpMessage.DeviceInfo = writeMutex.withLock {
        val link = synchronized(lock) {
            requireConnection(generation).also {
                check(!it.handshakeStarted) { "HELLO can only start one handshake per BLE connection" }
                it.handshakeStarted = true
            }
        }

        repeat(MAX_HELLO_RETRIES + 1) {
            write(link) {
                if (link.deviceInfo.isCompleted) null
                else HarpMessage.Hello(0, HarpProtocol.VERSION_MAJOR, HarpProtocol.VERSION_MINOR)
            }
            // This wait starts only after a successful Write Response to HELLO.
            val info = withTimeoutOrNull(DEVICE_INFO_TIMEOUT_MS) { link.deviceInfo.await() }
            if (info != null) {
                synchronized(lock) {
                    requireConnection(generation)
                    link.ready = true
                }
                return@withLock info
            }
        }
        throw HarpHandshakeTimeoutException(MAX_HELLO_RETRIES + 1)
    }

    suspend fun sendCommand(generation: Long, messageFactory: (seq: Int) -> HarpMessage) {
        writeMutex.withLock {
            val link = synchronized(lock) { requireConnection(generation) }
            write(link) {
                check(link.ready) { "HARFA session is not ready" }
                val message = messageFactory(link.nextOutgoingSequence)
                require(message !is HarpMessage.Hello) { "HELLO is reserved for the handshake" }
                link.nextOutgoingSequence = (link.nextOutgoingSequence + 1) and 0xFF
                message
            }
        }
    }

    private suspend fun write(link: Connection, messageFactory: () -> HarpMessage?) = supervisorScope {
        val pending = synchronized(lock) {
            requireConnection(link.generation)
            val message = messageFactory() ?: return@supervisorScope
            val frame = HarpCodec.encode(message)
            // For a HELLO retry, check for DEVICE_INFO and start the write while holding the same lock.
            async(start = CoroutineStart.UNDISPATCHED) { sendFrame(link.generation, frame) }
                .also { link.pendingWrite = it }
        }
        try {
            pending.await()
            synchronized(lock) {
                requireConnection(link.generation)
                link.internalError = false
            }
        } catch (exception: BleWriteResponseException) {
            synchronized(lock) {
                requireConnection(link.generation)
                throw classifyRejection(link, exception)
            }
        } catch (exception: IOException) {
            synchronized(lock) { link.closing = true }
            throw exception
        } finally {
            synchronized(lock) { link.pendingWrite = null }
        }
    }

    fun handleIncoming(generation: Long, frame: ByteArray): HarpSessionEvent = synchronized(lock) {
        val version = HarpCodec.frameVersion(frame)
        val link = connection?.takeIf { it.generation == generation }
            ?: return HarpSessionEvent.Ignored
        if (version != null && version != HarpProtocol.VERSION_MAJOR && link.protocolError?.version == null) {
            return unsupportedVersion(link, version)
        }
        if (link.protocolError != null || link.closing) return HarpSessionEvent.Ignored
        when (val result = HarpCodec.decode(frame)) {
            is DecodeResult.Failure -> HarpSessionEvent.InvalidFrame(result.error, result.messageType, result.notificationIssue)
            is DecodeResult.Success -> handleMessage(link, result.message)
        }
    }

    private fun handleMessage(link: Connection, message: HarpMessage): HarpSessionEvent {
        if (message is HarpMessage.Error && message.code == StatusCode.UNSUPPORTED_VERSION.code) {
            return unsupportedVersion(link, HarpProtocol.VERSION_MAJOR)
        }
        if (!link.deviceInfo.isCompleted) {
            if (!link.handshakeStarted || message !is HarpMessage.DeviceInfo) return HarpSessionEvent.Ignored
            link.lastIncomingSequence = message.seq
            link.deviceInfo.complete(message)
            return HarpSessionEvent.Message(message)
        }
        val expected = (requireNotNull(link.lastIncomingSequence) + 1) and 0xFF
        link.lastIncomingSequence = message.seq
        val gap = if (message.seq != expected) SequenceGap(expected, message.seq) else null
        return HarpSessionEvent.Message(message, gap)
    }

    private fun unsupportedVersion(link: Connection, version: Int): HarpSessionEvent.UnsupportedVersion {
        val error = HarpProtocolVersionException(version)
        link.protocolError = error
        link.deviceInfo.completeExceptionally(error)
        return HarpSessionEvent.UnsupportedVersion(error)
    }

    private fun classifyRejection(link: Connection, error: BleWriteResponseException): IOException {
        val attCode = error.status
        if (AttErrors.isSecurityError(attCode)) {
            link.closing = true
            return BleAttSecurityException(attCode, "RX", cause = error)
        }
        val statusCode = when (attCode) {
            AttErrors.INVALID_ATTRIBUTE_VALUE_LENGTH -> StatusCode.MALFORMED.code
            else -> AttErrors.toStatusCode(attCode)
        }
        val previousInternalError = link.internalError
        link.internalError = statusCode == StatusCode.INTERNAL.code
        val action = when {
            statusCode == StatusCode.UNSUPPORTED_VERSION.code -> {
                return HarpProtocolVersionException(cause = error).also { link.protocolError = it }
            }
            statusCode == StatusCode.NOT_READY.code && !link.deviceInfo.isCompleted -> WriteRejectionAction.NEW_HANDSHAKE
            link.internalError && previousInternalError -> WriteRejectionAction.DISCONNECT
            statusCode == null && attCode != AttErrors.WRITE_NOT_PERMITTED -> WriteRejectionAction.DISCONNECT
            else -> WriteRejectionAction.REJECT
        }
        return HarpWriteRejectedException(error, statusCode, action).also {
            if (action == WriteRejectionAction.DISCONNECT) {
                link.closing = true
            }
        }
    }

    fun reset() {
        val (link, pending) = synchronized(lock) {
            val link = connection ?: return
            connection = null
            link to link.pendingWrite
        }
        val error = CancellationException("HARFA BLE connection was closed")
        link.deviceInfo.cancel(error)
        pending?.cancel(error)
    }

    private fun requireConnection(generation: Long): Connection {
        val link = connection
        if (link?.generation != generation) {
            throw HarpStaleSessionException("Command for BLE connection $generation, current is ${link?.generation}")
        }
        link.protocolError?.let { throw it }
        if (link.closing) throw CancellationException("HARFA BLE connection is closing")
        return link
    }

    private class Connection(val generation: Long) {
        val deviceInfo = CompletableDeferred<HarpMessage.DeviceInfo>()
        var pendingWrite: Deferred<Unit>? = null
        var handshakeStarted = false
        var ready = false
        var closing = false
        var protocolError: HarpProtocolVersionException? = null
        var lastIncomingSequence: Int? = null
        var nextOutgoingSequence = 1
        var internalError = false
    }

    private companion object {
        const val MAX_HELLO_RETRIES = 3
        const val DEVICE_INFO_TIMEOUT_MS = 1_000L
    }
}

internal open class HarpHandshakeException(message: String) : IOException(message)

internal class HarpHandshakeTimeoutException(attempts: Int) :
    HarpHandshakeException("No DEVICE_INFO after $attempts HELLO writes")

internal class HarpProtocolVersionException(
    val version: Int? = null,
    minor: Int? = null,
    cause: Throwable? = null
) : IOException(
    "Incompatible HARFA protocol version: " + when {
        version == null -> "unknown"
        minor == null -> version.toString()
        else -> "$version.$minor"
    },
    cause
)

internal enum class WriteRejectionAction { REJECT, NEW_HANDSHAKE, DISCONNECT }

internal class HarpWriteRejectedException(
    cause: BleWriteResponseException,
    val protocolStatus: Int?,
    val action: WriteRejectionAction
) : IOException(
    "RX write rejected: ATT 0x${cause.status.toString(16)}, HARFA status=$protocolStatus",
    cause
) {
    val attStatus: Int = cause.status
}

internal class HarpStaleSessionException(message: String) : IOException(message)
