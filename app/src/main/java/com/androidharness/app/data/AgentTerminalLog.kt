package com.androidharness.app.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.atomic.AtomicLong

/** One agent shell execution (the `shell` / `shell_background` tools). */
data class AgentTerminalEntry(
    val id: Long,
    val command: String,
    val cwd: String? = null,
    val sessionId: String? = null,
    val startedAt: Long = System.currentTimeMillis(),
    val finishedAt: Long? = null,
    val exitCode: Int? = null,
    val output: String = "",
    /** Refused by shell policy before it ran. */
    val blocked: Boolean = false,
    /** Started in the background and returned immediately. */
    val background: Boolean = false,
) {
    val running: Boolean get() = finishedAt == null
}

/**
 * Live mirror of what the AI runs in the terminal, shown by the Terminal
 * page's Agent activity view. The shell tools record here as they run; the
 * user's own terminal session is separate (TerminalManager).
 */
object AgentTerminalLog {
    private const val MAX_ENTRIES = 200
    private const val MAX_OUTPUT_CHARS = 4000

    private val sequence = AtomicLong(0)
    private val _entries = MutableStateFlow<List<AgentTerminalEntry>>(emptyList())
    val entries: StateFlow<List<AgentTerminalEntry>> = _entries.asStateFlow()

    /** Records a command starting; returns its id for [finish]. */
    fun begin(command: String, cwd: String?, sessionId: String?): Long {
        val id = sequence.incrementAndGet()
        _entries.update { (it + AgentTerminalEntry(id, command, cwd, sessionId)).takeLast(MAX_ENTRIES) }
        return id
    }

    fun finish(id: Long, exitCode: Int?, output: String, blocked: Boolean = false) {
        _entries.update { list ->
            list.map { entry ->
                if (entry.id == id) entry.copy(
                    finishedAt = System.currentTimeMillis(),
                    exitCode = exitCode,
                    output = output.takeLast(MAX_OUTPUT_CHARS),
                    blocked = blocked,
                ) else entry
            }
        }
    }

    /** One-shot entry for tools that return as soon as the command starts. */
    fun record(command: String, cwd: String?, sessionId: String?, output: String, background: Boolean = false) {
        val id = sequence.incrementAndGet()
        val now = System.currentTimeMillis()
        _entries.update {
            (it + AgentTerminalEntry(
                id, command, cwd, sessionId,
                startedAt = now, finishedAt = now,
                output = output.takeLast(MAX_OUTPUT_CHARS),
                background = background,
            )).takeLast(MAX_ENTRIES)
        }
    }

    fun clear() {
        _entries.value = emptyList()
    }
}
