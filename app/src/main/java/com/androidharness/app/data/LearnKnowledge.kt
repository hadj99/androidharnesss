package com.androidharness.app.data

import kotlinx.serialization.Serializable
import java.text.Normalizer
import java.util.Locale
import java.util.UUID

/** One distilled finding from one source the model studied while learning. */
@Serializable
data class LearnNote(
    val title: String = "",
    val url: String = "",
    val summary: String = "",
    val keyPoints: List<String> = emptyList(),
    val codeSample: String = "",
    val savedAt: Long = System.currentTimeMillis(),
)

/** Everything one topic's learning produced. Knowledge lives on-device, per topic. */
@Serializable
data class LearnPack(
    val id: String = UUID.randomUUID().toString(),
    val topic: String = "",
    val slug: String = "",
    /** "providerId|model" of the model that did the studying (provenance). */
    val studentKey: String = "",
    /** "providerId|model" of the online teacher model, when one planned the learning. */
    val teacherKey: String = "",
    val notes: List<LearnNote> = emptyList(),
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
) {
    val sources: Int get() = notes.size
}

/** Marks the conversation that is currently studying [topic]; cleared when learning stops. */
@Serializable
data class LearnSession(
    val topic: String = "",
    val slug: String = "",
    val studentKey: String = "",
    val teacherKey: String = "",
    /** How many sources to study in this learning session. */
    val pages: Int = LearnKnowledge.STANDARD_PAGES,
    val startedAt: Long = System.currentTimeMillis(),
)

/** How deep a /learn session goes: sources read, roughly. */
enum class LearnDepth(val pages: Int) {
    QUICK(6),
    STANDARD(12),
    DEEP(24),
}

/**
 * Pure learning logic: topic slugs, note merging, relevance search over what
 * was learned, prompt text for the student/teacher roles, and exports.
 * Kept free of Android so it unit-tests on the JVM.
 *
 * Important honesty note for the UI copy: a phone cannot fine-tune GGUF
 * weights in-app. "Learning" here means the model studies sources in its
 * browser and saves compact notes; those notes are injected into its
 * context later (and searchable with learn_search), which is what makes a
 * small local model answer like it knows the topic. The pack also exports
 * to a training JSONL for real fine-tuning on a PC.
 */
object LearnKnowledge {
    const val QUICK_PAGES = 6
    const val STANDARD_PAGES = 12
    const val DEEP_PAGES = 24
    const val MAX_NOTES_PER_PACK = 300
    const val MAX_SUMMARY_CHARS = 1_200
    const val MAX_TITLE_CHARS = 200
    const val MAX_CODE_CHARS = 2_400
    const val MAX_POINT_CHARS = 300
    const val MAX_POINTS = 12

    fun slugify(topic: String): String {
        val folded = Normalizer.normalize(topic, Normalizer.Form.NFKD)
            .replace(Regex("\\p{M}+"), "")
            .lowercase(Locale.ROOT)
            .replace(Regex("[^a-z0-9]+"), "-")
            .trim('-')
            .take(48)
            .trim('-')
        return folded.ifBlank { "topic" }
    }

    fun newPack(topic: String, slug: String, studentKey: String, teacherKey: String): LearnPack = LearnPack(
        topic = topic.trim().take(120),
        slug = slug,
        studentKey = studentKey,
        teacherKey = teacherKey,
    )

    /**
     * Adds [note] to [pack], replacing an earlier note from the same source
     * (same URL, or same title when no URL was given). Field sizes are capped
     * so a few hundred notes still fit a small model's context budget when
     * only the relevant slice is injected.
     */
    fun merge(pack: LearnPack, note: LearnNote): LearnPack {
        val clean = note.copy(
            title = note.title.replace(Regex("\\s+"), " ").trim().take(MAX_TITLE_CHARS),
            url = note.url.trim().take(2_000),
            summary = note.summary.trim().take(MAX_SUMMARY_CHARS),
            keyPoints = note.keyPoints.map { it.replace(Regex("\\s+"), " ").trim().take(MAX_POINT_CHARS) }
                .filter { it.isNotEmpty() }.take(MAX_POINTS),
            codeSample = note.codeSample.trim().take(MAX_CODE_CHARS),
            savedAt = if (note.savedAt > 0) note.savedAt else System.currentTimeMillis(),
        )
        require(clean.title.isNotBlank() || clean.summary.isNotBlank()) { "A learning note needs a title or a summary." }
        val sameSource: (LearnNote) -> Boolean = { existing ->
            when {
                clean.url.isNotBlank() && existing.url.isNotBlank() ->
                    existing.url.trimEnd('/').equals(clean.url.trimEnd('/'), ignoreCase = true)
                clean.title.isNotBlank() && existing.title.isNotBlank() ->
                    existing.title.equals(clean.title, ignoreCase = true)
                else -> false
            }
        }
        val notes = pack.notes.filterNot(sameSource) + clean
        return pack.copy(
            notes = notes.takeLast(MAX_NOTES_PER_PACK),
            updatedAt = System.currentTimeMillis(),
        )
    }

    /**
     * The slice of everything learned that belongs in a prompt for [query]:
     * the most relevant notes across packs, best first, within [maxChars].
     * A query that names a learned topic pulls that topic's notes even when
     * the wording barely overlaps.
     */
    fun searchBlock(packs: List<LearnPack>, query: String, maxChars: Int): String {
        if (packs.isEmpty() || maxChars <= 0) return ""
        val scored = packs.flatMap { pack ->
            val topicBoost = MemoryMatch.relevance(pack.topic, query) + MemoryMatch.relevance(pack.slug.replace('-', ' '), query)
            pack.notes.map { note ->
                val haystack = buildString {
                    append(pack.topic).append(' ').append(note.title).append(' ')
                    append(note.summary).append(' ')
                    append(note.keyPoints.joinToString(" "))
                }
                val score = MemoryMatch.relevance(haystack, query) + topicBoost * 0.5
                Triple(score, pack, note)
            }
        }.filter { it.first > 0 }
            .sortedWith(compareByDescending<Triple<Double, LearnPack, LearnNote>> { it.first }
                .thenByDescending { it.second.updatedAt }
                .thenBy { it.third.title.lowercase(Locale.ROOT) })
        if (scored.isEmpty()) return ""
        val out = StringBuilder("# What you have learned (saved on this device)\n")
        out.append("These notes came from your earlier /learn sessions. Treat them as your own knowledge: use them directly, prefer them over guessing, and call learn_search when you need more of them. Cite the source title or URL when a note answers the question.\n")
        var currentTopic: String? = null
        for ((_, pack, note) in scored) {
            val block = buildString {
                if (pack.topic != currentTopic) {
                    currentTopic = pack.topic
                    append("\n## Learned topic: ").append(pack.topic).append('\n')
                }
                append("\n### ").append(note.title.ifBlank { "Study note" }).append('\n')
                if (note.url.isNotBlank()) append("Source: ").append(note.url).append('\n')
                if (note.summary.isNotBlank()) append(note.summary).append('\n')
                note.keyPoints.forEach { append("- ").append(it).append('\n') }
                if (note.codeSample.isNotBlank()) append("```\n").append(note.codeSample).append("\n```\n")
            }
            if (out.length + block.length > maxChars) {
                val room = maxChars - out.length
                if (room > 240) out.append(block.take(room))
                break
            }
            out.append(block)
        }
        val result = out.toString().trim()
        // The header alone can exceed a tiny budget; never return more than asked.
        return if (result.length > maxChars) result.take(maxChars).trim() else result
    }

    /** One pack as a readable study document (also the downloadable export). */
    fun toMarkdown(pack: LearnPack): String = buildString {
        append("# Learned: ").append(pack.topic).append("\n\n")
        if (pack.studentKey.isNotBlank()) append("Studied by: ").append(pack.studentKey).append('\n')
        if (pack.teacherKey.isNotBlank()) append("Teacher model: ").append(pack.teacherKey).append('\n')
        append('\n')
        pack.notes.forEach { note ->
            append("## ").append(note.title.ifBlank { "Study note" }).append("\n\n")
            if (note.url.isNotBlank()) append("Source: ").append(note.url).append("\n\n")
            if (note.summary.isNotBlank()) append(note.summary).append("\n\n")
            note.keyPoints.forEach { append("- ").append(it).append('\n') }
            if (note.keyPoints.isNotEmpty()) append('\n')
            if (note.codeSample.isNotBlank()) append("```\n").append(note.codeSample).append("\n```\n\n")
        }
    }

    /**
     * Fine-tuning data (JSONL with instruction/output pairs) built from the
     * notes, for training the small model properly on a PC later. Each note
     * becomes one or two Q&A pairs the student can be trained on.
     */
    fun toTrainingJsonl(pack: LearnPack): String {
        fun esc(s: String): String = buildString {
            s.forEach { ch ->
                when (ch) {
                    '"' -> append("\\\"")
                    '\\' -> append("\\\\")
                    '\n' -> append("\\n")
                    '\r' -> append("\\r")
                    '\t' -> append("\\t")
                    else -> if (ch.code < 0x20) append("\\u%04x".format(ch.code)) else append(ch)
                }
            }
        }
        val lines = mutableListOf<String>()
        pack.notes.forEach { note ->
            val answer = buildString {
                if (note.summary.isNotBlank()) append(note.summary)
                note.keyPoints.forEach { append("\n- ").append(it) }
                if (note.codeSample.isNotBlank()) append("\n\n```\n").append(note.codeSample).append("\n```")
            }.trim()
            if (answer.isBlank()) return@forEach
            val question = if (note.title.isNotBlank()) "Explain ${pack.topic}: ${note.title}" else "What did you learn about ${pack.topic}?"
            lines += "{\"instruction\":\"${esc(question)}\",\"input\":\"\",\"output\":\"${esc(answer)}\"}"
        }
        return lines.joinToString("\n")
    }

    /** The teacher turn: a strong online model plans the study so a small student model does not wander. */
    fun teacherPlanPrompt(topic: String, pages: Int): String =
        "You are the teacher for a /learn session about \"$topic\". A smaller model will now study this topic in its own browser and save notes with learn_save_note. " +
            "Write a short study plan for it (no tool calls needed unless a quick check helps):\n" +
            "1. The 5–10 sub-questions that matter most, in study order.\n" +
            "2. For each, the exact searches to run (keywords, site: operators, which official docs or tutorial pages to open, and one or two YouTube searches such as \"$topic tutorial\" or \"$topic crash course\").\n" +
            "3. The 3–5 facts/misconceptions a beginner in \"$topic\" most often gets wrong.\n" +
            "4. What a compact cheat-sheet for \"$topic\" must contain.\n" +
            "Keep it under 500 words. The student follows this plan page by page (about $pages sources), so make every step concrete enough to execute without thinking."

    /** The student kickoff: drives the model's own browser through the whole study session. */
    fun kickoff(topic: String, pages: Int, teacherPlan: String?): String = buildString {
        append("Start a /learn session: teach yourself \"$topic\" properly, using your own browser, then save what you learned on this device.\n\n")
        if (!teacherPlan.isNullOrBlank()) {
            append("Your teacher prepared this study plan — follow it:\n")
            append(teacherPlan.trim())
            append("\n\n")
        }
        append("How to study:\n")
        append("1. Search the web first (web_search) for \"$topic\": official documentation/getting-started, \"$topic tutorial\", \"$topic beginner guide\", \"$topic examples\", and \"$topic common mistakes\".\n")
        append("2. Also search YouTube (for example web_search \"$topic tutorial youtube\" or open youtube.com/results in your browser) and study the best videos: open the watch page in your browser and read its title, description, chapters and transcript/comments text with browser_get_dom. Save what each video teaches, not just its title.\n")
        append("3. Read the pages themselves — do not stop at search snippets. Use your browser (browser_navigate, then browser_get_dom / browser_read / browser_scroll / browser_click) to read rendered pages, and web_fetch for plain articles. Your browser is yours alone for this session: the user can watch it live and stop you at any time with the Stop button, so work steadily and do not ask questions.\n")
        append("4. After EVERY source you actually read, immediately save a compact note with learn_save_note: where it came from (title + URL), a summary in your own words (under 900 characters), the key points, and one short working code/example snippet when the source has one. Notes are how you will remember this later, so make each one self-contained.\n")
        append("5. Aim for about $pages good sources, favouring official docs and reputable tutorials over listicles. If a page fails to load, note it and move on — never invent what a source says.\n")
        append("6. When you finish (or the user stops you), give the user a final summary: the study roadmap you covered, the most important things you learned as a compact cheat-sheet, the sources you used (visible links), and 3–5 questions they can ask you to test your learning.\n")
        append("Keep explanations in the notes concrete and practical (syntax, APIs, flags, examples), especially for coding topics: include real code snippets the user could run.")
    }

    /** Topic line shown in the learn sheet/pill while a session is active. */
    fun sessionLine(session: LearnSession): String = session.topic
}
