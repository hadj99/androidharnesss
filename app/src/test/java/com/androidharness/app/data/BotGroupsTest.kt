package com.androidharness.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class BotGroupsTest {
    private val ada = BotMember(name = "Ada Lovelace", description = "Engineer")
    private val grace = BotMember(name = "Grace", description = "Debugger")
    private val group = BotGroup(name = "Team", leaderId = ada.id, members = listOf(ada, grace))

    @Test fun `leader falls back to the first member`() {
        assertEquals(ada, group.leader())
        assertEquals(grace, BotGroup(name = "X", leaderId = "missing", members = listOf(grace, ada)).leader())
    }

    @Test fun `validation needs two bots, unique names and a real leader`() {
        group.validated()
        expectInvalid(BotGroup(name = "Solo", leaderId = ada.id, members = listOf(ada)))
        expectInvalid(group.copy(members = listOf(ada, ada.copy())))
        expectInvalid(group.copy(leaderId = "nobody"))
        expectInvalid(group.copy(name = ""))
        expectInvalid(group.copy(members = listOf(ada, grace.copy(name = "@Grace"))))
    }

    private fun expectInvalid(candidate: BotGroup) {
        try {
            candidate.validated()
            fail("Expected validation to reject ${candidate.name}")
        } catch (expected: IllegalArgumentException) {
            // rejected as required
        }
    }

    @Test fun `mentionsAll matches a leading at-all`() {
        assertTrue(BotGroups.mentionsAll("@all please check"))
        assertTrue(BotGroups.mentionsAll("  @ALL check this"))
        assertTrue(!BotGroups.mentionsAll("hello @all"))
    }

    @Test fun `mentionTarget resolves full names first, then a unique first word`() {
        val full = BotGroups.mentionTarget("@Ada Lovelace ship it", group)
        assertEquals(ada, full?.first)
        assertEquals("ship it", full?.second)

        val firstWord = BotGroups.mentionTarget("@Grace debug this", group)
        assertEquals(grace, firstWord?.first)
        assertEquals("debug this", firstWord?.second)

        // Case-insensitive, and the mention word is stripped from the rest.
        val lower = BotGroups.mentionTarget("@grace hi", group)
        assertEquals(grace, lower?.first)
        assertEquals("hi", lower?.second)
    }

    @Test fun `mentionTarget is null for the leader and for unknown bots`() {
        assertNull(BotGroups.mentionTarget("plain message for the leader", group))
        assertNull(BotGroups.mentionTarget("@Nobody hello", group))
        assertNull(BotGroups.mentionTarget("@ grace", group))
    }

    @Test fun `mentionTarget refuses an ambiguous first word`() {
        val samA = BotMember(name = "Sam Blue")
        val samB = BotMember(name = "Sam Green")
        val ambiguous = BotGroup(name = "Sams", leaderId = samA.id, members = listOf(samA, samB))
        assertNull(BotGroups.mentionTarget("@Sam hello", ambiguous))
        assertEquals(samB, BotGroups.mentionTarget("@Sam Green hello", ambiguous)?.first)
    }

    @Test fun `group list round-trips through JSON`() {
        val saved = listOf(group)
        assertEquals(saved, BotGroup.decodeList(BotGroup.encodeList(saved)))
        assertEquals(emptyList<BotGroup>(), BotGroup.decodeList("not json"))
        assertEquals(emptyList<BotGroup>(), BotGroup.decodeList(null))
    }

    @Test fun `member profile carries its own model only when complete`() {
        val local = grace.copy(providerId = "local-x", model = "qwen.gguf")
        assertEquals("local-x|qwen.gguf", local.modelKey())
        assertEquals("local-x", local.copy(model = null).modelKey())
        assertNull(grace.modelKey())
        assertEquals("local-x|qwen.gguf", local.toProfile().model?.let { "${it.providerId}|${it.model}" })
        assertNull(grace.toProfile().model)
    }

    @Test fun `leader and member prompts name the bots and the handoff`() {
        val leader = BotGroups.leaderPrompt(group)
        assertTrue(leader.contains("Ada Lovelace"))
        assertTrue(leader.contains("Grace"))
        assertTrue(leader.contains("ask_bot"))
        val member = BotGroups.memberPrompt(group, grace)
        assertTrue(member.contains("Grace"))
        val task = BotGroups.memberTask(group, grace, "Why is the build red?")
        assertTrue(task.contains("Why is the build red?"))
        assertTrue(task.contains("Ada Lovelace"))
    }
}
