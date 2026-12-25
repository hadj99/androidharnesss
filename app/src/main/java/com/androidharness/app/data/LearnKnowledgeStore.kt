package com.androidharness.app.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

/**
 * On-device library of everything models have learned with /learn: one JSON
 * file per topic under filesDir/learn. It is a notebook every model can read
 * back (injected into prompts and via learn_search), not weight training —
 * see [LearnKnowledge]. Exports double as fine-tuning data for a PC.
 */
class LearnKnowledgeStore(context: Context) {
    private val appContext = context.applicationContext
    private val dir: File = File(appContext.filesDir, "learn")
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private fun fileFor(slug: String): File = File(dir, "$slug.json")

    suspend fun loadAll(): List<LearnPack> = withContext(Dispatchers.IO) {
        if (!dir.isDirectory) return@withContext emptyList()
        dir.listFiles { f -> f.isFile && f.name.endsWith(".json") }
            ?.mapNotNull { file ->
                runCatching { json.decodeFromString<LearnPack>(file.readText()) }.getOrNull()
                    ?.takeIf { it.slug.isNotBlank() && it.notes.isNotEmpty() }
            }
            ?.sortedByDescending { it.updatedAt }
            .orEmpty()
    }

    /** Saves one note under the session's topic, creating the pack on first use. */
    suspend fun saveNote(session: LearnSession, note: LearnNote): LearnPack = withContext(Dispatchers.IO) {
        dir.mkdirs()
        val slug = session.slug.ifBlank { LearnKnowledge.slugify(session.topic) }
        val existing = runCatching {
            fileFor(slug).takeIf { it.isFile }?.let { json.decodeFromString<LearnPack>(it.readText()) }
        }.getOrNull() ?: LearnKnowledge.newPack(session.topic, slug, session.studentKey, session.teacherKey)
        val pack = LearnKnowledge.merge(
            existing.copy(
                studentKey = session.studentKey.ifBlank { existing.studentKey },
                teacherKey = session.teacherKey.ifBlank { existing.teacherKey },
            ),
            note,
        )
        writePack(pack)
        pack
    }

    suspend fun delete(slug: String) = withContext(Dispatchers.IO) {
        runCatching { fileFor(slug).delete() }
    }

    /** The prompt-ready slice of [packs] for [query]; see [LearnKnowledge.searchBlock]. */
    fun promptBlock(packs: List<LearnPack>, query: String, maxChars: Int): String =
        LearnKnowledge.searchBlock(packs, query, maxChars)

    /** Relevance block straight from disk, for callers that do not hold the packs. */
    suspend fun promptBlock(query: String, maxChars: Int): String =
        LearnKnowledge.searchBlock(loadAll(), query, maxChars)

    suspend fun exportFile(slug: String, trainingData: Boolean): File? = withContext(Dispatchers.IO) {
        val pack = loadAll().firstOrNull { it.slug == slug } ?: return@withContext null
        val exportDir = File(appContext.cacheDir, "learn-export").apply { mkdirs() }
        val file = File(exportDir, if (trainingData) "$slug.train.jsonl" else "$slug.md")
        file.writeText(if (trainingData) LearnKnowledge.toTrainingJsonl(pack) else LearnKnowledge.toMarkdown(pack))
        file
    }

    private fun writePack(pack: LearnPack) {
        dir.mkdirs()
        val target = fileFor(pack.slug)
        val tmp = File(dir, "${pack.slug}.json.tmp")
        tmp.writeText(json.encodeToString(pack))
        check(tmp.renameTo(target) || run {
            target.delete()
            tmp.renameTo(target)
        }) { "Could not save learned knowledge for ${pack.topic}." }
    }
}
