package com.androidharness.app.ui.chat.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.androidharness.app.AppContainer
import com.androidharness.app.R
import com.androidharness.app.agent.ThinkingLevel
import com.androidharness.app.data.BotGroup
import com.androidharness.app.data.BotMember
import com.androidharness.app.llm.ProviderConfig
import com.androidharness.app.ui.common.CrownIcon
import com.androidharness.app.ui.common.ExpressiveSheetHeader
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/**
 * Create or edit a bot group: a leader the user talks to, plus members the
 * leader can consult with ask_bot (or the user addresses with @Name).
 * Every member may keep the chat's model or pick its own provider/model —
 * local GGUF models and online providers both work.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GroupSheet(
    container: AppContainer,
    current: BotGroup?,
    onApply: (BotGroup, createNewChat: Boolean) -> Unit,
    onRemove: () -> Unit,
    onDismiss: () -> Unit,
) {
    val providers by container.providers.providers.collectAsStateWithLifecycle(initialValue = emptyList())
    val settings by container.settings.settings.collectAsStateWithLifecycle(
        initialValue = com.androidharness.app.data.AppSettings(),
    )
    var groupName by rememberSaveable { mutableStateOf(current?.name.orEmpty()) }
    var leaderId by rememberSaveable { mutableStateOf(current?.leader()?.id.orEmpty()) }
    var members by rememberSaveable(
        stateSaver = Saver<List<BotMember>, String>(
            save = { Json.encodeToString(ListSerializer(BotMember.serializer()), it) },
            restore = { runCatching { Json.decodeFromString(ListSerializer(BotMember.serializer()), it) }.getOrDefault(emptyList()) },
        ),
    ) { mutableStateOf(current?.members ?: defaultMembers()) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }

    fun updateMember(id: String, change: (BotMember) -> BotMember) {
        members = members.map { if (it.id == id) change(it) else it }
    }

    fun save() {
        val group = BotGroup(
            id = current?.id ?: java.util.UUID.randomUUID().toString(),
            name = groupName.trim(),
            leaderId = leaderId.ifBlank { members.firstOrNull()?.id.orEmpty() },
            members = members,
            createdAt = current?.createdAt ?: System.currentTimeMillis(),
            updatedAt = System.currentTimeMillis(),
        )
        try {
            group.validated()
        } catch (e: Exception) {
            error = e.message
            return
        }
        onApply(group, current == null)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            Modifier.fillMaxWidth().navigationBarsPadding().verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp).padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ExpressiveSheetHeader(
                stringResource(R.string.group_title),
                stringResource(R.string.group_subtitle),
                stringResource(R.string.group_close),
                onDismiss,
            )
            if (settings.botGroups.isNotEmpty()) {
                Text(stringResource(R.string.group_saved), style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    settings.botGroups.forEach { saved ->
                        FilterChip(
                            selected = current?.id == saved.id || groupName == saved.name,
                            onClick = {
                                groupName = saved.name
                                members = saved.members
                                leaderId = saved.leader()?.id.orEmpty()
                            },
                            label = { Text(saved.name) },
                        )
                    }
                }
            }
            OutlinedTextField(
                value = groupName,
                onValueChange = { groupName = it.take(60) },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.group_name_label)) },
                placeholder = { Text(stringResource(R.string.group_name_placeholder)) },
                singleLine = true,
            )
            Text(
                stringResource(R.string.group_how_title),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            members.forEachIndexed { index, member ->
                val isLeader = leaderId == member.id || (leaderId.isBlank() && index == 0)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(
                            selected = isLeader,
                            onClick = { leaderId = member.id },
                        )
                        if (isLeader) {
                            CrownIcon(Modifier.size(20.dp), stringResource(R.string.group_leader))
                            Spacer(Modifier.width(6.dp))
                        }
                        Text(
                            if (isLeader) stringResource(R.string.group_leader) else stringResource(R.string.group_member_number, index + 1),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f),
                        )
                        if (members.size > 2) {
                            IconButton(onClick = {
                                members = members.filter { it.id != member.id }
                                if (leaderId == member.id) leaderId = members.firstOrNull()?.id.orEmpty()
                            }) {
                                Icon(Icons.Outlined.DeleteOutline, contentDescription = stringResource(R.string.group_remove_member))
                            }
                        }
                    }
                    OutlinedTextField(
                        value = member.name,
                        onValueChange = { v -> updateMember(member.id) { it.copy(name = v.take(30)) } },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(stringResource(R.string.group_member_name)) },
                        placeholder = { Text(stringResource(R.string.group_member_name_placeholder)) },
                        singleLine = true,
                        supportingText = { Text(stringResource(R.string.group_member_name_hint)) },
                    )
                    OutlinedTextField(
                        value = member.description,
                        onValueChange = { v -> updateMember(member.id) { it.copy(description = v.take(240)) } },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(stringResource(R.string.group_member_role)) },
                        placeholder = { Text(stringResource(R.string.group_member_role_placeholder)) },
                        singleLine = true,
                    )
                    OutlinedTextField(
                        value = member.persona,
                        onValueChange = { v -> updateMember(member.id) { it.copy(persona = v.take(2_000)) } },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(stringResource(R.string.group_member_personality)) },
                        placeholder = { Text(stringResource(R.string.group_member_personality_placeholder)) },
                        minLines = 1, maxLines = 3,
                    )
                    OutlinedTextField(
                        value = member.instructions,
                        onValueChange = { v -> updateMember(member.id) { it.copy(instructions = v.take(4_000)) } },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(stringResource(R.string.group_member_instructions)) },
                        placeholder = { Text(stringResource(R.string.group_member_instructions_placeholder)) },
                        minLines = 1, maxLines = 4,
                    )
                    MemberModelFields(member, providers) { updated -> updateMember(member.id) { updated } }
                    Text(
                        stringResource(R.string.group_member_thinking, member.thinking.label),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        ThinkingLevel.entries.forEach { level ->
                            FilterChip(
                                selected = member.thinking == level,
                                onClick = { updateMember(member.id) { it.copy(thinking = level) } },
                                label = { Text(level.label) },
                            )
                        }
                    }
                }
                if (index < members.lastIndex) HorizontalDivider()
            }
            if (members.size < BotGroup.MAX_MEMBERS) {
                OutlinedButton(
                    onClick = {
                        members = members + BotMember()
                        if (leaderId.isBlank()) leaderId = members.first().id
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Outlined.Add, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.group_add_member, BotGroup.MAX_MEMBERS))
                }
            }
            error?.let {
                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
            Button(onClick = { save() }, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Outlined.Groups, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(
                    if (current == null) stringResource(R.string.group_create_chat)
                    else stringResource(R.string.group_save_changes),
                )
            }
            if (current != null) {
                TextButton(onClick = onRemove, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.group_remove_group), color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}

private fun defaultMembers(): List<BotMember> = listOf(
    BotMember(name = "Leader", description = "Coordinates the group"),
    BotMember(name = "Helper"),
)

@Composable
private fun MemberModelFields(
    member: BotMember,
    providers: List<ProviderConfig>,
    onChange: (BotMember) -> Unit,
) {
    var expanded by rememberSaveable(member.id) { mutableStateOf(false) }
    val current = member.providerId?.let { pid -> providers.firstOrNull { it.id == pid } }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.group_member_model), style = MaterialTheme.typography.labelLarge)
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { expanded = true }) {
                Text(
                    current?.let { "${it.name} · ${member.model ?: it.model}" }
                        ?: stringResource(R.string.group_member_model_chat_default),
                )
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.group_member_model_chat_default)) },
                    onClick = {
                        expanded = false
                        onChange(member.copy(providerId = null, model = null))
                    },
                )
                providers.filter { it.enabled }.forEach { provider ->
                    DropdownMenuItem(
                        text = { Text("${provider.name} · ${provider.model}") },
                        onClick = {
                            expanded = false
                            onChange(member.copy(providerId = provider.id, model = null))
                        },
                    )
                }
            }
        }
        OutlinedTextField(
            value = member.model.orEmpty(),
            onValueChange = { v -> onChange(member.copy(model = v.ifBlank { null })) },
            modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.group_member_model_id)) },
            placeholder = { Text(current?.model ?: stringResource(R.string.group_member_model_id_placeholder)) },
            singleLine = true,
            supportingText = { Text(stringResource(R.string.group_member_model_hint)) },
        )
    }
}
