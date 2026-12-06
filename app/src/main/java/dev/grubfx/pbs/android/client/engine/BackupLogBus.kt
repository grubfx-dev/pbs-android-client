package dev.grubfx.pbs.android.client.engine

import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * In-memory log bus for streaming backup CLI lines from [BackupForegroundWorker] to the UI.
 *
 * WorkManager's `setProgress` persists only the latest value in SQLite, which drops intermediate
 * lines whenever the native client emits output faster than the observer collects. This bus
 * keeps a bounded ring buffer for late subscribers (e.g. after Activity recreation) and emits
 * every line to active collectors without loss.
 */
object BackupLogBus {

    private const val MAX_LINES = 1000

    private val lock = Any()
    private val buffer = ArrayDeque<String>(MAX_LINES)

    private val _events = MutableSharedFlow<String>(
        replay = 0,
        extraBufferCapacity = 256,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    val events: SharedFlow<String> = _events.asSharedFlow()

    fun clear() {
        synchronized(lock) {
            buffer.clear()
        }
    }

    fun emit(line: String) {
        synchronized(lock) {
            if (buffer.size >= MAX_LINES) {
                buffer.removeFirst()
            }
            buffer.addLast(line)
        }
        _events.tryEmit(line)
    }

    fun snapshot(): List<String> = synchronized(lock) { buffer.toList() }
}
