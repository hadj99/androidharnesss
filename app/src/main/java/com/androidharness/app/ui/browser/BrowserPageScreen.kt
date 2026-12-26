package com.androidharness.app.ui.browser

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.view.View
import android.view.ViewGroup
import android.webkit.ConsoleMessage
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.School
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.androidharness.app.AppContainer
import com.androidharness.app.R
import com.androidharness.app.browser.AgentWebChromeClient
import com.androidharness.app.browser.BrowserController
import com.androidharness.app.browser.BrowserToolActivity
import com.androidharness.app.core.ChatMessage
import com.androidharness.app.core.LocalPortProbe
import com.androidharness.app.core.Role
import com.androidharness.app.data.LearnNote
import com.androidharness.app.data.LearnSession
import com.androidharness.app.ui.chat.ChatViewModel
import com.androidharness.app.ui.common.AppHeader
import com.androidharness.app.ui.theme.HarnessMono
import kotlinx.coroutines.delay
import java.net.URI

/**
 * The full-screen browser page: the live page (the same WebView the agent
 * drives), the URL bar, and — while a study session runs — what it is
 * learning: the sources it will use, how many are saved, elapsed time and
 * the estimated time left. Below the page, every browser step the agent has
 * taken in this chat, newest at the bottom.
 *
 * The page's WebView binds as the controller's active view while open; on
 * close it is adopted as the background browser view, so the agent keeps
 * using the page the user was watching.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun BrowserPageScreen(
    container: AppContainer,
    viewModel: ChatViewModel,
    onBack: () -> Unit,
) {
    val uiContext = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val controller = container.browser
    val state by viewModel.state.collectAsStateWithLifecycle()
    val messages = state.messages
    val learn = state.conversation.learn
    val workspace by remember(state.sessionId) { container.workspace.forTools(state.sessionId, null) }
        .collectAsStateWithLifecycle(initialValue = null)

    fun usable(url: String?): String? =
        url?.takeUnless { it.isBlank() || it == "about:blank" }

    val targets = remember(messages) { BrowserToolActivity.targets(messages) }
    var currentUrl by remember {
        mutableStateOf(
            usable(controller.getActiveUrl()) ?: usable(targets.values.lastOrNull())
                ?: "https://www.google.com",
        )
    }
    var loadTarget by remember { mutableStateOf(currentUrl) }
    var urlField by remember { mutableStateOf(currentUrl) }
    var urlFocused by remember { mutableStateOf(false) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var isLoading by remember { mutableStateOf(false) }
    var loadTick by remember { mutableIntStateOf(0) }
    var pageTitle by remember { mutableStateOf("") }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var canGoBack by remember { mutableStateOf(false) }
    var canGoForward by remember { mutableStateOf(false) }

    fun loadInto(view: WebView, target: String) {
        errorMessage = null
        isLoading = true
        val rel = BrowserToolActivity.workspacePath(target, workspace?.shellRoot?.absolutePath)
        if (rel != null) {
            val ws = workspace
            if (ws == null) {
                // Workspace still resolving; the effect below retries on arrival.
                isLoading = false
                return
            }
            val node = runCatching { ws.resolve(rel) }.getOrNull()
            if (node != null && node.exists && node.isFile) {
                controller.prepareWorkspacePreview(rel, ws)
                val url = BrowserController.localFileUrl(rel) + BrowserController.splitLocalTarget(target).second
                currentUrl = url
                loadTarget = url
                if (!urlFocused) urlField = url
                view.post { view.loadUrl(url) }
                return
            }
            isLoading = false
            errorMessage = uiContext.getString(R.string.ui_cannot_load_page)
            return
        }
        val norm = LocalPortProbe.normalizeLocalUrl(target)
        currentUrl = norm
        loadTarget = norm
        if (!urlFocused) urlField = norm
        view.post { view.loadUrl(norm) }
    }

    fun submitUrl() {
        val target = urlField.trim()
        if (target.isBlank()) return
        loadTarget = target
        loadTick++
    }

    LaunchedEffect(webViewRef, loadTick, workspace) {
        val view = webViewRef ?: return@LaunchedEffect
        loadInto(view, loadTarget)
    }

    // Bind as the agent's live view while open; adopt on close so the agent
    // keeps driving this page in the background (blank views are refused).
    DisposableEffect(webViewRef, controller) {
        val bound = webViewRef
        bound?.let { controller.bindActiveWebView(it) }
        onDispose {
            bound?.let {
                controller.unbindActiveWebView(it)
                controller.adoptWebView(it)
            }
        }
    }

    val resultsByCall = remember(messages) {
        messages.filter { it.role == Role.TOOL }
            .mapNotNull { m -> m.toolCallId?.let { it to m } }
            .toMap()
    }
    val activities = remember(messages, resultsByCall, targets, state.busy) {
        messages.flatMap { message ->
            if (message.role != Role.ASSISTANT) emptyList()
            else message.toolCalls
                .filter { BrowserToolActivity.isBrowserTool(it.name) }
                .map { call ->
                    BrowserToolActivity.from(
                        call,
                        resultsByCall[call.id],
                        running = state.busy && resultsByCall[call.id] == null,
                        target = targets[call.id],
                    )
                }
        }.takeLast(40)
    }
    val visitedUrls = remember(targets) { targets.values.toList() }

    Scaffold(
        containerColor = scheme.surface,
        topBar = {
            AppHeader(
                title = stringResource(R.string.ui_browser),
                subtitle = pageTitle.ifBlank { hostLabel(currentUrl) },
                onBack = onBack,
                actions = {
                    IconButton(onClick = {
                        runCatching {
                            if (BrowserToolActivity.workspacePath(currentUrl, workspace?.shellRoot?.absolutePath) == null) {
                                uiContext.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(currentUrl)))
                            }
                        }
                    }) {
                        Icon(
                            Icons.AutoMirrored.Outlined.OpenInNew,
                            contentDescription = stringResource(R.string.ui_open_in_external_browser),
                        )
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            Surface(color = scheme.surfaceContainerLow, modifier = Modifier.fillMaxWidth()) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(
                        onClick = { webViewRef?.let { if (it.canGoBack()) it.goBack() } },
                        enabled = canGoBack,
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.ui_history_back))
                    }
                    IconButton(
                        onClick = { webViewRef?.let { if (it.canGoForward()) it.goForward() } },
                        enabled = canGoForward,
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = stringResource(R.string.ui_history_forward))
                    }
                    IconButton(onClick = { loadTick++ }) {
                        Icon(Icons.Filled.Refresh, contentDescription = stringResource(R.string.ui_reload))
                    }
                    OutlinedTextField(
                        value = urlField,
                        onValueChange = { urlField = it },
                        modifier = Modifier.weight(1f).onFocusChanged { urlFocused = it.isFocused },
                        singleLine = true,
                        placeholder = { Text(stringResource(R.string.browser_page_hint)) },
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                        keyboardActions = KeyboardActions(onGo = { submitUrl() }),
                    )
                }
            }

            if (isLoading) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }

            errorMessage?.let { error ->
                Surface(color = scheme.errorContainer, modifier = Modifier.fillMaxWidth()) {
                    Text(
                        error,
                        style = MaterialTheme.typography.labelMedium,
                        color = scheme.onErrorContainer,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    )
                }
            }

            learn?.let { session ->
                LearnPanel(
                    container = container,
                    session = session,
                    messages = messages,
                    visitedUrls = visitedUrls,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                )
            }

            Box(Modifier.weight(1f).fillMaxWidth()) {
                AndroidView(
                    factory = { ctx ->
                        WebView(ctx).apply {
                            layoutParams = ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT,
                            )
                            setLayerType(View.LAYER_TYPE_HARDWARE, null)
                            isVerticalScrollBarEnabled = true
                            isHorizontalScrollBarEnabled = false
                            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
                            settings.apply {
                                javaScriptEnabled = true
                                setSupportMultipleWindows(true)
                                javaScriptCanOpenWindowsAutomatically = true
                                domStorageEnabled = true
                                cacheMode = WebSettings.LOAD_DEFAULT
                                loadWithOverviewMode = true
                                useWideViewPort = true
                                builtInZoomControls = true
                                displayZoomControls = false
                                mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                                allowFileAccess = false
                                allowContentAccess = false
                            }
                            webViewClient = object : WebViewClient() {
                                override fun onRenderProcessGone(
                                    view: WebView?,
                                    detail: android.webkit.RenderProcessGoneDetail?,
                                ): Boolean {
                                    controller.unbindActiveWebView(view ?: return true)
                                    isLoading = false
                                    errorMessage = uiContext.getString(R.string.ui_browser_render_process_terminated_infinite_loop_or)
                                    return true
                                }

                                override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                                    isLoading = true
                                    controller.notePageStarted()
                                    url?.let { started ->
                                        if (!started.startsWith("data:") && !started.startsWith("https://localhost/")) {
                                            currentUrl = started
                                            if (!urlFocused) urlField = started
                                        }
                                    }
                                    canGoBack = canGoBack()
                                    canGoForward = canGoForward()
                                }

                                override fun onPageFinished(view: WebView?, url: String?) {
                                    isLoading = false
                                    controller.notePageFinished(url)
                                    canGoBack = canGoBack()
                                    canGoForward = canGoForward()
                                    pageTitle = view?.title ?: pageTitle
                                }

                                override fun onReceivedError(
                                    view: WebView?,
                                    request: WebResourceRequest?,
                                    error: WebResourceError?,
                                ) {
                                    if (request?.isForMainFrame == true) {
                                        isLoading = false
                                        errorMessage = error?.description?.toString()
                                            ?: uiContext.getString(R.string.ui_cannot_load_page)
                                        controller.notePageError(errorMessage)
                                    }
                                }

                                override fun shouldInterceptRequest(
                                    view: WebView?,
                                    request: WebResourceRequest?,
                                ): WebResourceResponse? =
                                    controller.interceptWorkspaceRequest(request?.url)
                                        ?: super.shouldInterceptRequest(view, request)
                            }
                            webChromeClient = object : AgentWebChromeClient(controller) {
                                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                    if (newProgress == 100) isLoading = false
                                }

                                override fun onReceivedTitle(view: WebView?, title: String?) {
                                    if (!title.isNullOrBlank()) pageTitle = title
                                }

                                override fun onConsoleMessage(consoleMessage: ConsoleMessage?): Boolean {
                                    controller.recordConsoleMessage(consoleMessage, currentUrl)
                                    return true
                                }
                            }
                            webViewRef = this
                            controller.bindActiveWebView(this)
                            // Created during the page's first composition, a WebView
                            // can miss its first draw and stay blank white.
                            post { requestLayout(); invalidate() }
                        }
                    },
                    modifier = Modifier.fillMaxSize(),
                )
            }

            BrowserActivityFeed(
                activities = activities,
                modifier = Modifier.fillMaxWidth().heightIn(min = 110.dp, max = 190.dp),
            )
        }
    }
}

@Composable
private fun LearnPanel(
    container: AppContainer,
    session: LearnSession,
    messages: List<ChatMessage>,
    visitedUrls: List<String>,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    var notes by remember(session.slug) { mutableStateOf<List<LearnNote>>(emptyList()) }
    LaunchedEffect(session.slug) {
        while (true) {
            notes = runCatching { container.learnStore.loadAll() }
                .getOrDefault(emptyList())
                .firstOrNull { it.slug == session.slug }
                ?.notes
                .orEmpty()
            delay(3_000)
        }
    }
    var now by remember(session.slug) { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(session.slug) {
        while (true) {
            now = System.currentTimeMillis()
            delay(1_000)
        }
    }
    val mentioned = remember(messages, session.startedAt) {
        LearnProgress.mentionedUrls(messages, session.startedAt - 120_000)
    }
    val sources = remember(notes, mentioned, visitedUrls) {
        LearnProgress.sources(notes, mentioned, visitedUrls)
    }
    val saved = notes.size
    val target = session.pages
    val elapsed = (now - session.startedAt).coerceAtLeast(0)
    val eta = LearnProgress.etaMillis(elapsed, saved, target)
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = scheme.surfaceContainerLow,
        border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.6f)),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.School, contentDescription = null, tint = scheme.primary, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        stringResource(R.string.learn_panel_title, session.topic),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        when {
                            target > 0 && saved >= target ->
                                stringResource(R.string.learn_panel_all_saved, target)
                            eta != null -> stringResource(
                                R.string.learn_panel_elapsed_eta,
                                LearnProgress.formatDuration(elapsed),
                                LearnProgress.formatDuration(eta),
                            )
                            else -> stringResource(
                                R.string.learn_panel_eta_estimating,
                                LearnProgress.formatDuration(elapsed),
                            )
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.size(8.dp))
            LinearProgressIndicator(
                progress = { if (target > 0) (saved.toFloat() / target).coerceIn(0f, 1f) else 0f },
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                stringResource(R.string.learn_panel_saved, saved, target),
                style = MaterialTheme.typography.labelSmall,
                color = scheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
            Spacer(Modifier.size(8.dp))
            Text(
                stringResource(R.string.learn_panel_sources),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
            )
            if (sources.isEmpty()) {
                Text(
                    stringResource(R.string.learn_panel_no_sources),
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
            } else {
                LazyColumn(Modifier.heightIn(max = 170.dp).padding(top = 4.dp)) {
                    items(sources, key = { it.url }) { source ->
                        Row(
                            Modifier.padding(vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            val (icon, tint) = when {
                                source.saved -> Icons.Outlined.CheckCircle to scheme.primary
                                source.visited -> Icons.Outlined.Language to scheme.primary
                                else -> Icons.Outlined.Schedule to scheme.onSurfaceVariant
                            }
                            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(8.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    source.title ?: hostLabel(source.url),
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    source.url,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = HarnessMono,
                                    color = scheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (source.saved) {
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    stringResource(R.string.learn_panel_saved_badge),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = scheme.primary,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BrowserActivityFeed(
    activities: List<BrowserToolActivity>,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val listState = rememberLazyListState()
    LaunchedEffect(activities.size) {
        if (activities.isNotEmpty()) listState.scrollToItem(activities.size - 1)
    }
    Column(modifier) {
        Text(
            stringResource(R.string.browser_page_agent_activity),
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.padding(start = 14.dp, top = 10.dp, bottom = 4.dp),
        )
        if (activities.isEmpty()) {
            Text(
                stringResource(R.string.browser_page_no_activity),
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 14.dp, end = 14.dp, bottom = 10.dp),
            )
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                contentPadding = PaddingValues(bottom = 10.dp),
            ) {
                itemsIndexed(activities, key = { index, activity -> "$index:${activity.target}:${activity.action}" }) { _, activity ->
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = scheme.surfaceContainerLow,
                        border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.6f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Outlined.Language, contentDescription = null, tint = scheme.primary, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(8.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    activity.action,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    activity.site,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = scheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Spacer(Modifier.width(6.dp))
                            Text(
                                activity.status,
                                style = MaterialTheme.typography.labelSmall,
                                color = when (activity.status) {
                                    "Failed" -> scheme.error
                                    "In progress", "Waiting" -> scheme.primary
                                    else -> scheme.onSurfaceVariant
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun hostLabel(url: String): String =
    runCatching { URI(url).host }.getOrNull()?.takeIf { it.isNotBlank() } ?: url
