package com.androidharness.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LearnKnowledgeTest {
    private fun pack(vararg notes: LearnNote) = LearnPack(
        topic = "Rust programming",
        slug = "rust-programming",
        studentKey = "local|qwen",
        teacherKey = "openai|gpt",
        notes = notes.toList(),
    )

    private fun note(
        title: String,
        summary: String = "Useful summary.",
        url: String = "https://example.com/$title",
        points: List<String> = listOf("Own the value to move it"),
        code: String = "let x = 1;",
    ) = LearnNote(title = title, url = url, summary = summary, keyPoints = points, codeSample = code)

    @Test fun `slugify keeps words and drops punctuation`() {
        assertEquals("rust-programming", LearnKnowledge.slugify("Rust programming"))
        assertEquals("learn-c-the-hard-way", LearnKnowledge.slugify("  Learn C++ (the Hard Way!)  "))
        assertEquals("topic", LearnKnowledge.slugify("!!!"))
        assertEquals(60, LearnKnowledge.slugify("word ".repeat(30)).length.let { slug ->
            // capped so filenames stay sane
            assertTrue(slug <= 61)
            slug
        })
    }

    @Test fun `merge adds, replaces by url, and caps note sizes`() {
        val first = LearnKnowledge.merge(pack(), note("Ownership"))
        assertEquals(1, first.sources)
        val again = LearnKnowledge.merge(first, note("Ownership", summary = "Updated summary."))
        assertEquals(1, again.sources)
        assertEquals("Updated summary.", again.notes.single().summary)

        val bloated = LearnKnowledge.merge(
            pack(),
            note(
                title = "x".repeat(500),
                summary = "y".repeat(5_000),
                points = (1..30).map { "point-$it-" + "z".repeat(500) },
                code = "c".repeat(9_000),
            ),
        )
        val merged = bloated.notes.single()
        assertTrue(merged.title.length <= LearnKnowledge.MAX_TITLE_CHARS)
        assertTrue(merged.summary.length <= LearnKnowledge.MAX_SUMMARY_CHARS)
        assertTrue(merged.codeSample.length <= LearnKnowledge.MAX_CODE_CHARS)
        assertEquals(LearnKnowledge.MAX_POINTS, merged.keyPoints.size)
        assertTrue(merged.keyPoints.all { it.length <= LearnKnowledge.MAX_POINT_CHARS })
    }

    @Test fun `search finds relevant notes and stays inside the budget`() {
        val packs = listOf(
            pack(
                note("Ownership basics", summary = "Rust ownership moves values and prevents double free."),
                note("Borrow checker", summary = "Borrowing lets many readers or one writer, never both."),
            ),
            LearnPack(
                topic = "Spanish verbs",
                slug = "spanish-verbs",
                notes = listOf(
                    note(
                        "Ser vs estar",
                        summary = "Ser trata de la identidad; estar trata del estado.",
                        url = "https://example.com/ser",
                        points = listOf("Ser: identidad permanente"),
                    ),
                ),
            ),
        )
        val block = LearnKnowledge.searchBlock(packs, "who owns a value in Rust", 4_000)
        assertTrue(block.contains("Ownership basics"))
        assertTrue(!block.contains("Ser vs estar"))

        val tiny = LearnKnowledge.searchBlock(packs, "Rust ownership", 120)
        assertTrue(tiny.length <= 120)
    }

    @Test fun `exports carry the notes, source urls and training rows`() {
        val rust = pack(note("Ownership basics", summary = "Values move."), note("Enums", summary = "Enums model variants."))
        val markdown = LearnKnowledge.toMarkdown(rust)
        assertTrue(markdown.contains("Rust programming"))
        assertTrue(markdown.contains("Ownership basics"))
        assertTrue(markdown.contains("https://example.com/Ownership basics"))

        val jsonl = LearnKnowledge.toTrainingJsonl(rust)
        val rows = jsonl.trim().lines()
        assertEquals(2, rows.size)
        assertTrue(rows.all { it.contains("\"messages\"") || it.contains("\"instruction\"") })
        assertTrue(jsonl.contains("Ownership basics"))
    }

    @Test fun `prompts name the topic, the plan and the saving step`() {
        val plan = LearnKnowledge.teacherPlanPrompt("Rust", LearnDepth.QUICK.pages)
        assertTrue(plan.contains("Rust"))
        val kickoff = LearnKnowledge.kickoff("Rust", LearnDepth.STANDARD.pages, teacherPlan = "Study ownership first.")
        assertTrue(kickoff.contains("Study ownership first."))
        assertTrue(kickoff.contains("learn_save_note"))
        assertTrue(kickoff.contains("browser"))
    }
}
