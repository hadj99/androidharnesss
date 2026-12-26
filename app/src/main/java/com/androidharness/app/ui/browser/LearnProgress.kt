package com.androidharness.app.ui.browser

import com.androidharness.app.core.ChatMessage
import com.androidharness.app.core.Role
import com.androidharness.app.data.LearnNote
import java.net.URI

/** One source in the learning panel: where it is in the study pipeline. */
data class LearnSourceUi(
    val url: String,
    val title: String? = null,
    /** A note from this source is saved in the pack. */
    val saved: Boolean = false,
    /** The agent actually opened it in the browser. */
    val visited: Boolean = false,
)

/**
 * Pure derivations behind the Browser page's learning panel: the teacher's
 * planned sources, what the agent has opened, what it has saved, and a
 * pace-based estimate of the time left.
 */
object LearnProgress {
    private val urlRegex = Regex("""https?://[^\s"'\)\]\}<>]+""")
    private const val MAX_SOURCES = 40

    /**
     * URLs mentioned by assistant turns at/after [sinceMillis] (the teacher's
     * plan lives in an assistant turn; in-flight turns have createdAt 0 and
     * always count). First-seen order, de-duplicated.
     */
    fun mentionedUrls(messages: List<ChatMessage>, sinceMillis: Long): List<String> {
        val out = LinkedHashSet<String>()
        for (message in messages) {
            if (message.role != Role.ASSISTANT) continue
            if (message.createdAt != 0L && message.createdAt < sinceMillis) continue
            urlRegex.findAll(message.text).forEach { match ->
                clean(match.value)?.let(out::add)
            }
            if (out.size >= MAX_SOURCES) break
        }
        return out.take(MAX_SOURCES)
    }

    /**
     * Merges planned, visited and saved sources into one list, in the order
     * they were first seen. Saved sources carry their note title.
     */
    fun sources(notes: List<LearnNote>, mentioned: List<String>, visited: List<String>): List<LearnSourceUi> {
        val byUrl = LinkedHashMap<String, LearnSourceUi>()
        mentioned.forEach { url ->
            clean(url)?.let { byUrl[it] = LearnSourceUi(it, visited = it in visited) }
        }
        visited.forEach { url ->
            clean(url)?.let { byUrl[it] = (byUrl[it] ?: LearnSourceUi(it)).copy(visited = true) }
        }
        notes.forEach { note ->
            val url = clean(note.url) ?: return@forEach
            val existing = byUrl[url] ?: LearnSourceUi(url)
            byUrl[url] = existing.copy(
                title = note.title.takeIf { it.isNotBlank() } ?: existing.title,
                saved = true,
                visited = true,
            )
        }
        return byUrl.values.take(MAX_SOURCES).toList()
    }

    /**
     * Estimated remaining millis from the observed pace (elapsed per saved
     * source × sources left). Null until at least 2 sources are saved, when
     * a pace means anything, or once everything is saved.
     */
    fun etaMillis(elapsedMs: Long, saved: Int, target: Int): Long? {
        if (target <= 0 || saved < 2 || saved >= target) return null
        val perSource = elapsedMs.toDouble() / saved
        return (perSource * (target - saved)).toLong()
    }

    /** "3m 20s" / "45s" — for elapsed and remaining estimates. */
    fun formatDuration(ms: Long): String {
        val totalSeconds = (ms.coerceAtLeast(0) + 500) / 1000
        val minutes = totalSeconds / 60
        val seconds = totalSeconds % 60
        return if (minutes > 0) "${minutes}m ${seconds}s" else "${seconds}s"
    }

    private fun clean(raw: String): String? {
        val url = raw.trim().trimEnd('.', ',', ';', ':')
        if (url.isBlank()) return null
        val host = runCatching { URI(url).host }.getOrNull()
        return if (host.isNullOrBlank()) null else url
    }
}
