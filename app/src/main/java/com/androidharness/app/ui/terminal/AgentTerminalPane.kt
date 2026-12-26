package com.androidharness.app.ui.terminal

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.androidharness.app.R
import com.androidharness.app.data.AgentTerminalEntry
import com.androidharness.app.data.AgentTerminalLog
import com.androidharness.app.ui.theme.HarnessMono
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * The agent's own shell activity (the `shell` / `shell_background` tools),
 * mirrored live by [AgentTerminalLog]. This is separate from the user's own
 * terminal session: it shows what the AI ran — command, output, exit code —
 * in whichever chat, newest at the bottom.
 */
@Composable
fun AgentTerminalPane(sessionId: String?, modifier: Modifier = Modifier) {
    val all by AgentTerminalLog.entries.collectAsStateWithLifecycle()
    var showAll by remember(sessionId) { mutableStateOf(sessionId == null) }
    val entries = if (showAll || sessionId == null) all
        else all.filter { it.sessionId == null || it.sessionId == sessionId }
    val listState = rememberLazyListState()
    LaunchedEffect(entries.size) {
        if (entries.isNotEmpty()) listState.scrollToItem(entries.size - 1)
    }
    Column(modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                stringResource(R.string.terminal_agent_activity),
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f),
            )
            if (sessionId != null) {
                FilterChip(
                    selected = !showAll,
                    onClick = { showAll = false },
                    label = { Text(stringResource(R.string.ui_this_chat)) },
                )
                Spacer(Modifier.width(6.dp))
                FilterChip(
                    selected = showAll,
                    onClick = { showAll = true },
                    label = { Text(stringResource(R.string.ui_all_chats)) },
                )
            }
        }
        if (entries.isEmpty()) {
            Text(
                stringResource(R.string.terminal_agent_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 14.dp),
            )
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 12.dp),
            ) {
                items(entries, key = { it.id }) { entry ->
                    AgentTerminalEntryRow(entry)
                }
            }
        }
    }
}

@Composable
private fun AgentTerminalEntryRow(entry: AgentTerminalEntry) {
    val scheme = MaterialTheme.colorScheme
    var expanded by remember(entry.id) { mutableStateOf(false) }
    val timeFormat = remember { SimpleDateFormat("HH:mm:ss", Locale.US) }
    val outputLines = entry.output.count { it == '\n' } + 1
    val chipText = when {
        entry.running -> stringResource(R.string.ui_in_progress)
        entry.blocked -> stringResource(R.string.terminal_agent_blocked)
        entry.background -> stringResource(R.string.terminal_agent_background)
        entry.exitCode != null -> stringResource(R.string.terminal_agent_exit, entry.exitCode)
        else -> ""
    }
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = scheme.surfaceContainerLow,
        border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.6f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(10.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                Text(
                    "$ ${entry.command}",
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = HarnessMono,
                    modifier = Modifier.weight(1f),
                )
                if (chipText.isNotEmpty()) {
                    Spacer(Modifier.width(6.dp))
                    Text(
                        chipText,
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = HarnessMono,
                        color = when {
                            entry.blocked -> scheme.error
                            entry.running -> scheme.primary
                            entry.exitCode != null && entry.exitCode != 0 -> scheme.error
                            else -> scheme.onSurfaceVariant
                        },
                    )
                }
            }
            Text(
                listOfNotNull(
                    entry.cwd,
                    timeFormat.format(Date(entry.startedAt)),
                    entry.finishedAt?.let { formatRunDuration(it - entry.startedAt) },
                ).joinToString(" · "),
                style = MaterialTheme.typography.labelSmall,
                fontFamily = HarnessMono,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (entry.output.isNotBlank()) {
                Text(
                    entry.output,
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = HarnessMono,
                    maxLines = if (expanded) Int.MAX_VALUE else 8,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .padding(top = 6.dp)
                        .then(if (outputLines > 8) Modifier.clickable { expanded = !expanded } else Modifier),
                )
            }
        }
    }
}

private fun formatRunDuration(ms: Long): String = when {
    ms < 1000 -> "${ms}ms"
    ms < 60_000 -> String.format(Locale.US, "%.1fs", ms / 1000.0)
    else -> String.format(Locale.US, "%dm %02ds", ms / 60_000, ms / 1000 % 60)
}
