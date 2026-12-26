package com.androidharness.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class AgentTerminalLogTest {
    @Before fun reset() {
        AgentTerminalLog.clear()
    }

    @Test fun beginFinishLifecycle() {
        val id = AgentTerminalLog.begin("ls -la", "/ws", "s1")
        var entry = AgentTerminalLog.entries.value.single()
        assertTrue(entry.running)
        assertEquals("ls -la", entry.command)
        assertEquals("/ws", entry.cwd)
        assertEquals("s1", entry.sessionId)

        AgentTerminalLog.finish(id, 0, "ok")
        entry = AgentTerminalLog.entries.value.single()
        assertFalse(entry.running)
        assertEquals(0, entry.exitCode)
        assertEquals("ok", entry.output)
        assertTrue(entry.finishedAt!! >= entry.startedAt)
    }

    @Test fun recordAppendsFinishedEntriesAndCapsHistory() {
        repeat(250) { AgentTerminalLog.record("c$it", null, null, "o") }
        val entries = AgentTerminalLog.entries.value
        assertEquals(200, entries.size)
        assertEquals("c50", entries.first().command)
        assertEquals("c249", entries.last().command)
        assertFalse(entries.last().running)
    }

    @Test fun outputIsCapped() {
        val id = AgentTerminalLog.begin("big", null, null)
        AgentTerminalLog.finish(id, 1, "x".repeat(5000))
        assertEquals(4000, AgentTerminalLog.entries.value.single().output.length)
    }
}
