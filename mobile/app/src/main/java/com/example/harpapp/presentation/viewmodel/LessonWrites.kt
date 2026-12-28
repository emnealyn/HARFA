package com.example.harpapp.presentation.viewmodel

import android.database.sqlite.SQLiteDatabaseLockedException
import android.database.sqlite.SQLiteException
import android.database.sqlite.SQLiteFullException
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

enum class LessonWriteOperation { SAVE_PROGRESS, SAVE_ATTEMPT, DELETE_PROGRESS }

data class LessonWriteNotice(
    val operation: LessonWriteOperation,
    val isCurrent: () -> Boolean,
    val retry: () -> Unit
)

internal class LessonWrites(
    private val scope: CoroutineScope,
    private val logFailure: (String) -> Unit,
    private val showFailure: (LessonWriteNotice) -> Unit
) {
    private data class Key(val id: String, val isAttempt: Boolean)
    private data class Write(val key: Key, val operation: LessonWriteOperation, val store: suspend () -> Unit)

    private val latest = mutableMapOf<Key, Write>()
    private var tail: Job? = null

    fun enqueue(operation: LessonWriteOperation, id: String, store: suspend () -> Unit) {
        schedule(Write(Key(id, operation == LessonWriteOperation.SAVE_ATTEMPT), operation, store))
    }

    private fun schedule(write: Write) {
        latest[write.key] = write
        val previous = tail
        tail = scope.launch {
            // Wait for in-flight writes before applying a newer snapshot or a deletion.
            previous?.join()
            if (latest[write.key] !== write) return@launch
            try {
                write.store()
                if (latest[write.key] === write) latest.remove(write.key)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                logFailure("event=lesson_write_failed operation=${write.operation.name.lowercase()} reason=${error.safeDataReason()}")
                if (latest[write.key] === write) {
                    showFailure(
                        LessonWriteNotice(
                            operation = write.operation,
                            isCurrent = { latest[write.key] === write },
                            retry = {
                                if (latest[write.key] === write) schedule(write.copy())
                            }
                        )
                    )
                }
            }
        }
    }
}

internal fun Exception.safeDataReason(): String = when (this) {
    is SQLiteFullException -> "storage_full"
    is SQLiteDatabaseLockedException -> "database_locked"
    is SQLiteException -> "database_error"
    is IOException -> "io_error"
    is SecurityException -> "access_denied"
    else -> "unexpected"
}
