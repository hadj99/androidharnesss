package com.androidharness.app.tools

import com.androidharness.app.data.LearnKnowledge
import com.androidharness.app.data.LearnKnowledgeStore
import com.androidharness.app.data.LearnNote
import com.androidharness.app.data.LearnSession
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive

/**
 * Saves one studied source into the on-device learning library. Only offered
 * while a /learn session is active in this chat. Marked read-only so an
 * autonomous study run is not stopped by an approval card for every page;
 * it only ever writes the app's own learning notebook.
 */
class LearnSaveNoteTool(
    private val store: LearnKnowledgeStore,
    private val session: () -> LearnSession?,
    private val modelKey: () -> String,
) : Tool {
    override val name = "learn_save_note"
    override val description =
        "Save what you just studied into your long-term learning library on this device. Call this after EVERY source you actually read during a /learn session: " +
            "the source title and URL, a summary in your own words (under 900 characters), the key points worth remembering, and one short working example when the source has one. " +
            "These notes are injected into your context in future chats, so write them self-contained and concrete (real syntax, APIs and values, not vague advice). Saving the same source again updates its note."
    override val parametersSchema = Schema.obj(
        mapOf(
            "title" to Schema.string("Title of the page or video you studied."),
            "url" to Schema.string("The exact URL you read."),
            "summary" to Schema.string("What this source teaches, in your own words, under 900 characters."),
            "key_points" to Schema.array(Schema.string("One fact or step worth remembering."), "Up to 12 short key points."),
            "code_sample" to Schema.string("Optional: one short working code/example snippet from the source, kept brief."),
        ),
        required = listOf("title", "summary"),
    )
    override val isReadOnly = true

    override suspend fun execute(args: JsonObject, ctx: ToolContext): ToolResult {
        val active = session() ?: return ToolResult(false, "No /learn session is active in this chat, so there is nowhere to save notes. The user starts studying with /learn <topic> and the learn sheet's Start button.")
        val title = args["title"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val summary = args["summary"]?.jsonPrimitive?.contentOrNull.orEmpty()
        if (title.isBlank() && summary.isBlank()) return ToolResult(false, "Give the note at least a title or a summary of what you read.")
        val note = LearnNote(
            title = title,
            url = args["url"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            summary = summary,
            keyPoints = args["key_points"]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull } ?: emptyList(),
            codeSample = args["code_sample"]?.jsonPrimitive?.contentOrNull.orEmpty(),
        )
        val pack = store.saveNote(
            active.copy(studentKey = active.studentKey.ifBlank { modelKey() }),
            note,
        )
        return ToolResult(
            true,
            "Saved to your learning library for \"${pack.topic}\" (${pack.sources} source${if (pack.sources == 1) "" else "s"} studied so far). " +
                "These notes will be in your context when the topic comes up again. Keep studying the next source.",
        )
    }
}

/** Reads back what previous /learn sessions stored, by relevance to a query. */
class LearnSearchTool(
    private val store: LearnKnowledgeStore,
) : Tool {
    override val name = "learn_search"
    override val description =
        "Search everything you have learned in earlier /learn sessions on this device. Use it whenever the user asks about a topic you may have studied, " +
            "or before answering from memory alone: your saved notes are more reliable than your built-in knowledge, especially on a small model. " +
            "Returns the most relevant notes with their source titles and URLs to cite."
    override val parametersSchema = Schema.obj(
        mapOf("query" to Schema.string("What you want to recall, in a few distinctive words.")),
        required = listOf("query"),
    )
    override val isReadOnly = true

    override suspend fun execute(args: JsonObject, ctx: ToolContext): ToolResult {
        val query = args["query"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val packs = store.loadAll()
        if (packs.isEmpty()) {
            return ToolResult(true, "Your learning library is empty. Nothing has been studied with /learn yet — the user can start with /learn <topic>.")
        }
        val block = LearnKnowledge.searchBlock(packs, query, MAX_CHARS)
        if (block.isBlank()) {
            val topics = packs.joinToString(", ") { "\"${it.topic}\" (${it.sources} sources)" }
            return ToolResult(true, "Nothing saved matches \"$query\". Topics you have learned so far: $topics.")
        }
        return ToolResult(true, block)
    }

    companion object {
        const val MAX_CHARS = 4_000
        val NAMES = setOf("learn_search", "learn_save_note")
    }
}
