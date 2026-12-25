package com.androidharness.app.tools

import com.androidharness.app.data.BotMember
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

/**
 * The group leader's way to consult a member bot: the member answers with
 * its own model and its own tools (web search, page reading, memory) in a
 * private run, and only its answer comes back. Members never run during a
 * direct @mention turn (the leader prompt and this tool are both withheld
 * then), so bots cannot consult each other in circles.
 */
class AskBotTool(
    private val members: List<BotMember>,
    private val ask: suspend (BotMember, String) -> String,
) : Tool {
    override val name = "ask_bot"
    override val description =
        "Ask one bot in this group chat a question and get its answer back. Use it whenever another member's knowledge, opinion or check would help. " +
            "Give the member name exactly as listed and one clear, self-contained question (include any context the member needs, since it only sees this question). " +
            "The member answers with its own model and tools. You may call ask_bot for several members in one turn to hear them in parallel. " +
            "Members available: ${members.joinToString(", ") { it.name }}."
    override val parametersSchema = Schema.obj(
        mapOf(
            "member" to Schema.string("The bot's name, exactly as listed (e.g. ${members.firstOrNull()?.name ?: "name"})."),
            "question" to Schema.string("One clear question for that bot, with all the context it needs."),
        ),
        required = listOf("member", "question"),
    )
    override val isReadOnly = true

    override suspend fun execute(args: JsonObject, ctx: ToolContext): ToolResult {
        val wanted = args["member"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        val question = args["question"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        if (question.isBlank()) return ToolResult(false, "ask_bot needs a question for the member.")
        val member = members.firstOrNull { it.name.equals(wanted, ignoreCase = true) }
            ?: members.firstOrNull { it.name.substringBefore(' ').equals(wanted, ignoreCase = true) }
            ?: return ToolResult(false, "No group member named \"$wanted\". Members: ${members.joinToString(", ") { it.name }}.")
        return try {
            val answer = ask(member, question)
            ToolResult(true, "Answer from ${member.name}:\n$answer")
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            ToolResult(false, "${member.name} could not answer: ${e.message ?: "unknown error"}")
        }
    }
}
