package com.androidharness.app.ui.chat.components

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Android
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.androidharness.app.R
import com.androidharness.app.core.ApkReceipt
import com.androidharness.app.tools.BuildReleaseApkTool
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * The "your app is built" card under the answer: a release APK the model
 * just produced, with its size, build time and checksum, plus Download /
 * Share. The file is shared through the app's FileProvider, the same way
 * update APKs leave the sandbox.
 */
@Composable
internal fun ApkCard(receipt: ApkReceipt, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val file = File(receipt.path)
    val exists = file.isFile
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(Icons.Outlined.Android, null, Modifier.size(24.dp))
                Text(
                    stringResource(R.string.apk_card_title),
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            Text(
                receipt.fileName,
                style = MaterialTheme.typography.bodyMedium,
                fontFamily = FontFamily.Monospace,
            )
            Text(
                stringResource(
                    R.string.apk_card_meta,
                    BuildReleaseApkTool.formatBytes(receipt.sizeBytes),
                    receipt.buildType,
                    SimpleDateFormat("d MMM yyyy, HH:mm", Locale.getDefault()).format(Date(receipt.builtAt)),
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
            )
            if (receipt.sha256.isNotBlank()) {
                Text(
                    stringResource(R.string.apk_card_sha256, receipt.sha256.take(16)),
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    enabled = exists,
                    onClick = {
                        val uri = FileProvider.getUriForFile(context, "${context.packageName}.update", file)
                        context.startActivity(Intent(Intent.ACTION_VIEW).apply {
                            setDataAndType(uri, "application/vnd.android.package-archive")
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        })
                    },
                ) {
                    Icon(Icons.Outlined.Download, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.apk_card_download))
                }
                FilledTonalButton(
                    enabled = exists,
                    onClick = {
                        val uri = FileProvider.getUriForFile(context, "${context.packageName}.update", file)
                        context.startActivity(
                            Intent.createChooser(
                                Intent(Intent.ACTION_SEND).apply {
                                    type = "application/vnd.android.package-archive"
                                    putExtra(Intent.EXTRA_STREAM, uri)
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                },
                                context.getString(R.string.apk_card_share),
                            ),
                        )
                    },
                ) {
                    Icon(Icons.Outlined.Share, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.apk_card_share))
                }
            }
            Text(
                stringResource(
                    if (exists) R.string.apk_card_note else R.string.apk_card_missing_note,
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
            )
        }
    }
}
