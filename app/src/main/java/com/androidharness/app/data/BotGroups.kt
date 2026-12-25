package com.androidharness.app.data

import com.androidharness.app.agent.ThinkingLevel
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID

/**
 * One bot inside a group chat. A member can start from a saved Chat agent
 * ([fromAgentId]) or be defined inline; either way it carries its own model
 * choice, so a group can mix small local models with online ones.
 */
@Serializable
data class BotMember(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "",
    val description: String = "",
    val instructions: String = "",
    val persona: String = "",
    /** Null means "use this chat's selected model" for direct turns. */
    val providerId: String? = null,
    val model: String? = null,
    val thinking: ThinkingLevel = ThinkingLevel.OFF,
    val avatar: String = "spark",
    val capabilities: Set<AgentCapability> = setOf(AgentCapability.WEB, AgentCapability.IMAGES, AgentCapability.GITHUB),
    val fromAgentId: String? = null,
) {
    fun validated() {
        require(id.isNotBlank() && id.length <= 100) { "Invalid bot ID." }
        require(name.isNotBlank() && name.length <= 30) { "Use a bot name of 1–30 characters." }
        require(!name.startsWith("@")) { "A bot name cannot start with @." }
        require(description.length <= 240 && persona.length <= 2_000 && instructions.length <= 4_000) {
            "Bot text is too long."
        }
        require(model == null || model.length in 1..500) { "Choose a valid model." }
        if (providerId != null) require(providerId.length in 1..500) { "Choose a valid provider." }
    }

    /** The Chat-agent snapshot a private member run uses for its tool set and prompt. */
    fun toProfile(): ChatAgentProfile = ChatAgentProfile(
        id = fromAgentId ?: id,
        name = name,
        avatar = avatar.takeIf { it in ChatAgentProfile.AVATARS } ?: "spark",
        description = description,
        instructions = instructions,
        persona = persona,
        model = if (providerId != null && !model.isNullOrBlank()) ChatModelChoice(providerId, model) else null,
        thinking = thinking,
        capabilities = capabilities,
        memory = AgentMemory.PRIVATE,
    )

    fun modelKey(): String? = providerId?.let { pid -> model?.takeIf { it.isNotBlank() }?.let { "$pid|$it" } ?: pid }
}

/**
 * A group conversation: one leader the user talks to, plus the members the
 * leader can consult. Stored as a snapshot inside the conversation (like a
 * Chat agent profile) so editing the library template later cannot rewrite
 * an existing group chat.
 */
@Serializable
data class BotGroup(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "",
    val leaderId: String = "",
    val members: List<BotMember> = emptyList(),
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
) {
    fun leader(): BotMember? = members.firstOrNull { it.id == leaderId } ?: members.firstOrNull()
    fun member(id: String): BotMember? = members.firstOrNull { it.id == id }

    fun validated() {
        require(id.isNotBlank() && id.length <= 100) { "Invalid group ID." }
        require(name.isNotBlank() && name.length <= 60) { "Use a group name of 1–60 characters." }
        require(members.size in 2..MAX_MEMBERS) { "A group needs a leader and at least one more bot (2–$MAX_MEMBERS bots)." }
        members.forEach { it.validated() }
        require(members.map { it.name.lowercase() }.distinct().size == members.size) { "Bot names must be unique in a group." }
        require(member(leaderId) != null) { "Choose which bot leads this group." }
    }

    companion object {
        const val MAX_MEMBERS = 8
        const val MAX_GROUPS = 24
        private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        fun decodeList(raw: String?): List<BotGroup> =
            raw?.let { runCatching { json.decodeFromString<List<BotGroup>>(it) }.getOrDefault(emptyList()) }.orEmpty()
        fun encodeList(groups: List<BotGroup>): String {
            require(groups.size <= MAX_GROUPS && groups.map { it.id }.distinct().size == groups.size) { "Group library is full." }
            groups.forEach { it.validated() }
            return json.encodeToString(groups)
        }
        fun fromAgent(agent: ChatAgentProfile): BotMember = BotMember(
            name = agent.name,
            description = agent.description,
            instructions = agent.instructions,
            persona = agent.persona,
            providerId = agent.model?.providerId,
            model = agent.model?.model,
            thinking = agent.thinking,
            avatar = agent.avatar,
            capabilities = agent.capabilities,
            fromAgentId = agent.id,
        )
    }
}

object BotGroups {
    /** "@all" asks the leader to consult everybody before answering. */
    fun mentionsAll(text: String): Boolean = text.trimStart().lowercase().startsWith("@all")

    /**
     * The member a message is addressed to, when it starts with @Name (full
     * name, or a unique first word). Returns the member and the message with
     * the mention removed, or null when the leader should take it.
     */
    fun mentionTarget(text: String, group: BotGroup): Pair<BotMember, String>? {
        val trimmed = text.trimStart()
        if (!trimmed.startsWith("@")) return null
        val body = trimmed.drop(1)
        val byFullName = group.members.sortedByDescending { it.name.length }
            .firstOrNull { member -> body.length >= member.name.length && body.substring(0, member.name.length).equals(member.name, ignoreCase = true) }
        if (byFullName != null) {
            val rest = body.substring(byFullName.name.length).trim()
            return byFullName to rest
        }
        val token = body.takeWhile { !it.isWhitespace() }
        if (token.isEmpty()) return null
        val byFirstWord = group.members.filter { it.name.substringBefore(' ').equals(token, ignoreCase = true) }
        val member = byFirstWord.singleOrNull() ?: return null
        return member to body.substring(token.length).trim()
    }

    fun leaderPrompt(group: BotGroup): String {
        val leader = group.leader()
        return buildString {
            append("\n\n# Group chat: ").append(group.name).append('\n')
            if (leader != null) append("You are ").append(leader.name)
            append(", the leader of this group chat. The user talks to you. Other bots are in the group:\n")
            group.members.filter { it.id != leader?.id }.forEach { member ->
                append("- ").append(member.name)
                if (member.description.isNotBlank()) append(": ").append(member.description)
                val model = member.modelKey()
                if (model != null) append(" (model: ").append(model.substringAfter('|', model)).append(')')
                append('\n')
            }
            append("Use the ask_bot tool whenever another bot's knowledge, opinion or check would help: give the member name exactly as written and one clear question, including any context it needs. ")
            append("You may consult several members for one request. Do not invent what a member would say — call ask_bot or answer as yourself. ")
            append("When you consulted someone, say briefly who helped. Synthesize the final answer yourself and address the user directly; do not paste raw tool output. ")
            append("The user can also address a member directly by starting a message with @Name.")
        }
    }

    fun memberPrompt(group: BotGroup, member: BotMember): String = buildString {
        append("\n\n# Group chat: ").append(group.name).append('\n')
        append("You are ").append(member.name).append(", one of the bots in this group chat.")
        if (member.description.isNotBlank()) append(' ').append(member.description)
        if (member.instructions.isNotBlank()) append("\nYour instructions:\n").append(member.instructions)
        if (member.persona.isNotBlank()) append("\nVoice and personality:\n").append(member.persona)
        append("\nThe user is talking to you directly now. Answer them yourself, in your own voice. You have your own tools (web search, page reading, memory); use them when they help, and say plainly when you do not know something instead of guessing what another bot would say.")
    }

    /** The private brief a leader sends a member through ask_bot. */
    fun memberTask(group: BotGroup, member: BotMember, question: String): String = buildString {
        append("Group chat “").append(group.name).append("”. ")
        append(group.leader()?.let { "The leader, ${it.name}, asks you: " } ?: "The leader asks you: ")
        append(question)
        append("\n\nAnswer the leader's question directly and concisely, as ").append(member.name)
        append(". Use your tools if you need facts. Do not address the end user; the leader will synthesize your answer.")
    }
}
