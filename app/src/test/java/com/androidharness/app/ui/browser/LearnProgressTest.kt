package com.androidharness.app.ui.browser

import com.androidharness.app.core.ChatMessage
import com.androidharness.app.core.Role
import com.androidharness.app.data.LearnNote
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LearnProgressTest {
    private fun assistant(text: String, createdAt: Long = 0) =
        ChatMessage(role = Role.ASSISTANT, text = text, createdAt = createdAt)

    @Test fun mentionedUrlsKeepsPlanOrderAndDedupes() {
        val messages = listOf(
            assistant("Plan: https://a.example/one, then https://b.example/two. Again https://a.example/one done."),
            ChatMessage(role = Role.USER, text = "see https://not-counted.example/x"),
            assistant("More: https://c.example/three"),
        )
        assertEquals(
            listOf("https://a.example/one", "https://b.example/two", "https://c.example/three"),
            LearnProgress.mentionedUrls(messages, sinceMillis = 0),
        )
    }

    @Test fun mentionedUrlsSkipsTurnsBeforeTheSession() {
        val messages = listOf(
            assistant("old https://old.example/x", createdAt = 1_000),
            assistant("new https://new.example/y", createdAt = 5_000),
            assistant("in flight https://fly.example/z"),
        )
        assertEquals(
            listOf("https://new.example/y", "https://fly.example/z"),
            LearnProgress.mentionedUrls(messages, sinceMillis = 4_000),
        )
    }

    @Test fun sourcesMergePlannedVisitedAndSaved() {
        val sources = LearnProgress.sources(
            notes = listOf(
                LearnNote(title = "Rusttuinen", url = "https://b.example/two"),
                LearnNote(title = "", url = "https://d.example/four"),
            ),
            mentioned = listOf("https://a.example/one", "https://b.example/two"),
            visited = listOf("https://b.example/two", "https://c.example/three"),
        )
        assertEquals(
            listOf("https://a.example/one", "https://b.example/two", "https://c.example/three", "https://d.example/four"),
            sources.map { it.url },
        )
        val byUrl = sources.associateBy { it.url }
        assertTrue(!byUrl.getValue("https://a.example/one").visited)
        assertTrue(byUrl.getValue("https://b.example/two").saved)
        assertEquals("Rusttuinen", byUrl.getValue("https://b.example/two").title)
        assertTrue(byUrl.getValue("https://c.example/three").visited)
        assertTrue(!byUrl.getValue("https://c.example/three").saved)
        assertTrue(byUrl.getValue("https://d.example/four").saved)
    }

    @Test fun etaUsesObservedPace() {
        // 60s elapsed, 2 of 5 saved -> 30s each -> 90s left.
        assertEquals(90_000L, LearnProgress.etaMillis(60_000, saved = 2, target = 5))
        assertNull(LearnProgress.etaMillis(60_000, saved = 1, target = 5))
        assertNull(LearnProgress.etaMillis(60_000, saved = 5, target = 5))
        assertNull(LearnProgress.etaMillis(60_000, saved = 0, target = 0))
    }

    @Test fun formatDuration() {
        assertEquals("45s", LearnProgress.formatDuration(45_000))
        assertEquals("3m 20s", LearnProgress.formatDuration(200_000))
        assertEquals("0s", LearnProgress.formatDuration(0))
    }
}
