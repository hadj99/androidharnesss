package com.androidharness.app.ui.chat.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.androidharness.app.R
import com.androidharness.app.data.LearnDepth
import com.androidharness.app.data.LearnSession
import com.androidharness.app.ui.chat.LearnPackUi
import com.androidharness.app.ui.common.ExpressiveSheetHeader
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** The active-learning pill shown above the composer while a /learn session runs. */
@Composable
fun LearnProgressPill(
    session: LearnSession,
    onStop: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
    ) {
        Icon(Icons.Outlined.School, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(
                stringResource(R.string.learn_pill_studying, session.topic),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                stringResource(R.string.learn_pill_hint, session.pages),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        TextButton(onClick = onStop) {
            Icon(Icons.Outlined.Stop, contentDescription = null)
            Spacer(Modifier.width(4.dp))
            Text(stringResource(R.string.learn_stop))
        }
    }
}

/**
 * The /learn sheet: name a topic (the model then studies it in its own
 * browser and saves notes), pick how deep, and browse/export/delete what
 * was already learned on this device.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LearnSheet(
    draft: String,
    active: LearnSession?,
    packs: List<LearnPackUi>,
    onStart: (topic: String, depth: LearnDepth) -> Unit,
    onStop: () -> Unit,
    onExport: (slug: String, training: Boolean) -> Unit,
    onDelete: (slug: String) -> Unit,
    // Exports run through this so the sheet shares the exact fresh file.
    onSharePack: (slug: String, training: Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    var topic by rememberSaveable { mutableStateOf(draft) }
    var depth by rememberSaveable { mutableStateOf(LearnDepth.STANDARD) }
    var confirmDelete by rememberSaveable { mutableStateOf<String?>(null) }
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
                stringResource(R.string.learn_title),
                stringResource(R.string.learn_subtitle),
                stringResource(R.string.learn_close),
                onDismiss,
            )
            if (active != null) {
                Text(
                    stringResource(R.string.learn_now_studying, active.topic, active.pages),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold,
                )
                OutlinedButton(onClick = onStop, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Outlined.Stop, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.learn_stop_session))
                }
                HorizontalDivider()
            }
            OutlinedTextField(
                value = topic,
                onValueChange = { topic = it.take(160) },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.learn_topic_label)) },
                placeholder = { Text(stringResource(R.string.learn_topic_placeholder)) },
                minLines = 1, maxLines = 3,
                supportingText = { Text(stringResource(R.string.learn_topic_hint)) },
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                LearnDepth.entries.forEach { d ->
                    FilterChip(
                        selected = depth == d,
                        onClick = { depth = d },
                        label = {
                            Text(
                                stringResource(
                                    when (d) {
                                        LearnDepth.QUICK -> R.string.learn_depth_quick
                                        LearnDepth.STANDARD -> R.string.learn_depth_standard
                                        LearnDepth.DEEP -> R.string.learn_depth_deep
                                    },
                                    d.pages,
                                )
                            )
                        },
                    )
                }
            }
            Button(
                onClick = { onStart(topic, depth) },
                enabled = topic.isNotBlank(),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(Icons.Outlined.School, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.learn_start))
            }
            Text(
                stringResource(R.string.learn_how_it_works),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            HorizontalDivider()
            Text(stringResource(R.string.learn_library_title), style = MaterialTheme.typography.titleSmall)
            if (packs.isEmpty()) {
                Text(
                    stringResource(R.string.learn_library_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                packs.forEach { pack ->
                    Column(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(pack.topic, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                                Text(
                                    stringResource(
                                        R.string.learn_pack_meta,
                                        pack.sources,
                                        learnDate(pack.updatedAt),
                                    ),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            IconButton(onClick = { onSharePack(pack.slug, false) }) {
                                Icon(Icons.Outlined.Download, contentDescription = stringResource(R.string.learn_export))
                            }
                            IconButton(onClick = { confirmDelete = pack.slug }) {
                                Icon(Icons.Outlined.DeleteOutline, contentDescription = stringResource(R.string.learn_delete))
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(onClick = { onSharePack(pack.slug, false) }) {
                                Text(stringResource(R.string.learn_export))
                            }
                            TextButton(onClick = { onSharePack(pack.slug, true) }) {
                                Text(stringResource(R.string.learn_export_training))
                            }
                        }
                        if (confirmDelete == pack.slug) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                TextButton(onClick = {
                                    onDelete(pack.slug)
                                    confirmDelete = null
                                }) { Text(stringResource(R.string.learn_delete_confirm)) }
                                TextButton(onClick = { confirmDelete = null }) {
                                    Text(stringResource(R.string.learn_keep))
                                }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.heightIn(min = 4.dp))
        }
    }
}

private fun learnDate(millis: Long): String =
    SimpleDateFormat("d MMM yyyy", Locale.getDefault()).format(Date(millis))

/** The group pill above the composer: who the group is, and that @Name talks to a bot. */
@Composable
fun GroupChatPill(
    group: com.androidharness.app.data.BotGroup,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
    ) {
        Icon(Icons.Outlined.Groups, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(8.dp))
        Text(
            stringResource(
                R.string.group_pill_hint,
                group.name,
                group.leader()?.name.orEmpty(),
            ),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f).clickable(onClick = onClick),
        )
    }
}

/** The unrestricted pill above the composer while the mode is on; tapping asks to turn it off. */
@Composable
fun UnrestrictedPill(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
    ) {
        Icon(Icons.Outlined.LockOpen, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(8.dp))
        Text(
            stringResource(R.string.unrestricted_pill),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.weight(1f).clickable(onClick = onClick),
        )
    }
}
