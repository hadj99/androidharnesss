package com.androidharness.app.assistant

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.androidharness.app.AppContainer
import com.androidharness.app.R
import kotlin.math.roundToInt

/**
 * The assistant as a small bubble floating over the app. Drag it anywhere;
 * tap it and the assistant panel opens — ask in words and it acts: switching
 * options, building releases, and (only when the user allows it) driving the
 * in-app browser. MainActivity only mounts it once onboarding is done and
 * while the app is unlocked, so it never floats over setup or the lock screen.
 */
@Composable
internal fun AssistantBubble(container: AppContainer) {
    val context = LocalContext.current
    val controller = remember { AssistantController(context.applicationContext, container) }
    var open by remember { mutableStateOf(false) }
    var showKey by remember { mutableIntStateOf(0) }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val maxXPx = with(density) { (maxWidth - 56.dp - 16.dp).toPx() }.coerceAtLeast(0f)
        val maxYPx = with(density) { (maxHeight - 56.dp - 24.dp).toPx() }.coerceAtLeast(0f)
        var x by remember { mutableFloatStateOf(-1f) }
        var y by remember { mutableFloatStateOf(-1f) }
        if (x < 0f) x = maxXPx
        if (y < 0f) y = (maxYPx - with(density) { 72.dp.toPx() }).coerceAtLeast(0f)
        // Keep the bubble reachable across resizes and rotations.
        x = x.coerceIn(0f, maxXPx)
        y = y.coerceIn(0f, maxYPx)

        if (open) {
            AssistantPanelRoot(
                container = container,
                controller = controller,
                showKey = showKey,
                visible = true,
                onDismiss = { open = false },
                onContinue = { open = false },
                onOpenUrl = { url ->
                    runCatching {
                        context.startActivity(
                            Intent(Intent.ACTION_VIEW, Uri.parse(url))
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                        )
                    }
                },
            )
        } else {
            var dragged by remember { mutableStateOf(false) }
            androidx.compose.foundation.layout.Box(
                Modifier
                    .offset { IntOffset(x.roundToInt(), y.roundToInt()) }
                    .pointerInput(maxXPx, maxYPx) {
                        detectDragGestures(
                            onDragStart = { dragged = false },
                            onDrag = { change, amount ->
                                dragged = true
                                x = (x + amount.x).coerceIn(0f, maxXPx)
                                y = (y + amount.y).coerceIn(0f, maxYPx)
                                change.consume()
                            },
                        )
                    }
                    .clickable {
                        if (!dragged) {
                            showKey++
                            controller.begin(wantsText = false, wantsShot = false)
                            open = true
                        }
                    }
                    .size(bubblePx.let { with(density) { it.toDp() } })
                    .shadow(6.dp, CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Outlined.AutoAwesome,
                    contentDescription = stringResource(R.string.assistant_bubble_desc),
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(26.dp),
                )
            }
        }
    }
}
