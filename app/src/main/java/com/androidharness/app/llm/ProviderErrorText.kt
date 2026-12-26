package com.androidharness.app.llm

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * Turns a provider's "not found" or "gone" reply into something a person can
 * act on. NVIDIA, for one, answers a model it does not serve with a bare
 * "404 page not found" and a retired one with a 410 whose reason sits in
 * `detail`, so the raw text never says the model is the problem.
 *
 * Gateways add another layer: OpenRouter wraps an upstream failure as a
 * generic "Provider returned error" and buries the provider's own reply
 * (status, title, detail, provider_name) in `error.metadata.raw`. Unwrap
 * that before deciding the model is fine.
 */
object ProviderErrorText {
    private val json = Json { ignoreUnknownKeys = true }
    private val bareNotFound = Regex("""(?:404\s*)?(?:page\s+)?not\s+found\.?""", RegexOption.IGNORE_CASE)

    /** Wrapper texts that say nothing on their own; the real reason is nested. */
    private val genericWrappers = setOf(
        "provider returned error", "provider returned an error", "provider error", "upstream error",
    )

    private fun parse(body: String): JsonObject? =
        runCatching { json.parseToJsonElement(body) as? JsonObject }.getOrNull()

    private fun text(key: String, from: JsonObject?) =
        (from?.get(key) as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }

    /** `error.metadata` when present, or a top-level `metadata` object. */
    private fun metadata(root: JsonObject?): JsonObject? {
        val error = root?.get("error") as? JsonObject
        return (error?.get("metadata") as? JsonObject) ?: (root?.get("metadata") as? JsonObject)
    }

    /** Upstream provider named by a gateway wrapper, e.g. OpenRouter's "Nvidia". */
    fun providerName(body: String): String? {
        val meta = metadata(parse(body))
        return text("provider_name", meta) ?: text("providerName", meta)
    }

    /** The provider's own reason from the usual error shapes, including RFC 7807 `detail`. */
    fun reason(body: String): String? = reason(body, depth = 0)

    private fun reason(body: String, depth: Int): String? {
        val root = parse(body)
        val error = root?.get("error")
        val own = when {
            error is JsonObject -> text("message", error)
            error is JsonPrimitive -> error.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
            root != null -> text("message", root) ?: text("detail", root) ?: text("title", root)
            else -> body.trim().takeIf { it.isNotEmpty() && !it.startsWith("<") }
        }
        // A gateway wrapper ("Provider returned error") hides the upstream
        // reply in metadata.raw, itself usually a JSON error document.
        val raw = if (depth < 2) text("raw", metadata(root)) else null
        val nested = raw?.takeIf { it != body }?.let { reason(it, depth + 1) }
        val generic = own != null && own.trim().trimEnd('.').lowercase() in genericWrappers
        return if (nested != null && (own == null || generic)) nested else own
    }

    /**
     * Replacement text for a 404 or 410 that does not explain itself, or null
     * when the provider's own reason already does (or the code is another one).
     */
    fun missingModel(code: Int, body: String, model: String? = null,
        /** False only for a model listing; chat and key checks always name a model, even when it is unknown here. */
        namesModel: Boolean = !model.isNullOrBlank()): String? {
        if (code != 404 && code != 410) return null
        val reason = reason(body)
        val named = model?.takeIf { it.isNotBlank() }?.let { "\"$it\"" } ?: "this model"
        val provider = providerName(body)?.let { " ($it)" } ?: ""
        return when {
            code == 410 -> (reason ?: "The provider has retired $named.") +
                " Refresh the model list and choose another model."
            reason == null || bareNotFound.matches(reason) ->
                if (!namesModel) "The provider has nothing at this address. Check the base URL."
                else "The provider does not serve $named here. It may have been retired or the ID may be " +
                    "mistyped. Refresh the model list and choose another model, or check the base URL."
            // A nested upstream 404 (e.g. a gateway reporting the provider has
            // no such function/deployment) means this model route is dead,
            // even though the wrapper text itself never says so.
            reason?.contains("not found", ignoreCase = true) == true ->
                "The provider$provider returned 404 for this model route: $reason. " +
                    "Refresh the model list and choose another model, or check the base URL and provider routing."
            else -> null
        }
    }
}
