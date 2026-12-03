package multiyomi.novel.ui

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.KeyEvent
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsIgnoringVisibility
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.NavigateBefore
import androidx.compose.material.icons.automirrored.outlined.NavigateNext
import androidx.compose.material.icons.outlined.FormatSize
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import cafe.adriel.voyager.core.model.StateScreenModel
import cafe.adriel.voyager.core.model.rememberScreenModel
import cafe.adriel.voyager.core.model.screenModelScope
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import datanovel.Novel_chapters
import datanovel.Novels
import eu.kanade.presentation.util.Screen
import eu.kanade.tachiyomi.ui.webview.WebViewScreen
import eu.kanade.tachiyomi.util.system.toast
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import multiyomi.novel.NovelDownloadManager
import multiyomi.novel.NovelPluginManager
import multiyomi.novel.data.NovelDatabase
import org.jsoup.Jsoup
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import kotlin.math.roundToInt

/** Reads one chapter at a time. Tap the middle of the page to show or hide the controls. */
class NovelReaderScreen(
    private val novelId: Long,
    private val chapterId: Long,
) : Screen() {

    @OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val context = LocalContext.current
        val scope = rememberCoroutineScope()
        val screenModel = rememberScreenModel { NovelReaderScreenModel(novelId, chapterId) }
        val state by screenModel.state.collectAsState()
        val settings = rememberReaderSettings()
        var barsVisible by remember { mutableStateOf(true) }
        var showSettings by remember { mutableStateOf(false) }
        val controller = remember { ReaderController() }

        DisposableEffect(Unit) { onDispose { screenModel.onLeave() } }
        ImmersiveMode(enabled = settings.fullscreen && !barsVisible)
        // Hide the controls once a chapter opens, like most readers.
        LaunchedEffect((state as? ReaderState.Ready)?.chapter?._id) {
            if (state is ReaderState.Ready) barsVisible = false
        }

        val ready = state as? ReaderState.Ready
        Box(
            Modifier
                .fillMaxSize()
                .background(settings.backgroundColor),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.systemBarsIgnoringVisibility),
                contentAlignment = Alignment.Center,
            ) {
                when (val s = state) {
                    ReaderState.Loading -> CircularProgressIndicator()
                    is ReaderState.Error -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            s.message,
                            color = settings.textColor,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(24.dp),
                        )
                        TextButton(onClick = screenModel::retry) { Text("Retry") }
                    }
                    is ReaderState.Ready -> ChapterWebView(
                        state = s,
                        settings = settings,
                        accent = MaterialTheme.colorScheme.primary,
                        controller = controller,
                        onProgress = screenModel::onProgress,
                        onTapCenter = { barsVisible = !barsVisible },
                        onNextChapter = screenModel::next,
                        onPreviousChapter = screenModel::previous,
                    )
                }
                if (ready != null && settings.showProgress && !barsVisible) {
                    Text(
                        text = "${(ready.progress * 100).roundToInt()}%",
                        style = MaterialTheme.typography.labelSmall,
                        color = settings.textColor.copy(alpha = 0.6f),
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(end = 12.dp, bottom = 4.dp),
                    )
                }
            }

            AnimatedVisibility(
                visible = barsVisible,
                enter = slideInVertically { -it } + fadeIn(),
                exit = slideOutVertically { -it } + fadeOut(),
                modifier = Modifier.align(Alignment.TopCenter),
            ) {
                TopAppBar(
                    title = {
                        Column {
                            Text(ready?.chapter?.name ?: "", maxLines = 1, overflow = TextOverflow.Ellipsis)
                            ready?.novel?.title?.let {
                                Text(
                                    it,
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    },
                    navigationIcon = {
                        IconButton(onClick = navigator::pop) {
                            Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
                        }
                    },
                    actions = {
                        IconButton(
                            onClick = {
                                scope.launch {
                                    runCatching { screenModel.webUrl() }
                                        .onSuccess { navigator.push(WebViewScreen(url = it, initialTitle = ready?.chapter?.name ?: "")) }
                                        .onFailure { context.toast(it.message ?: it.toString()) }
                                }
                            },
                        ) {
                            Icon(Icons.Outlined.Public, contentDescription = "Open in WebView")
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.97f),
                    ),
                )
            }

            AnimatedVisibility(
                visible = barsVisible,
                enter = slideInVertically { it } + fadeIn(),
                exit = slideOutVertically { it } + fadeOut(),
                modifier = Modifier.align(Alignment.BottomCenter),
            ) {
                ReaderBottomBar(
                    ready = ready,
                    onSeek = controller::seek,
                    onPrevious = screenModel::previous,
                    onNext = screenModel::next,
                    onSettings = { showSettings = true },
                )
            }
        }

        if (showSettings) {
            ModalBottomSheet(onDismissRequest = { showSettings = false }) {
                ReaderSettingsPanel(settings = settings, onChange = ::saveReaderSettings)
            }
        }
    }
}

@Composable
private fun ReaderBottomBar(
    ready: ReaderState.Ready?,
    onSeek: (Float) -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onSettings: () -> Unit,
) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.97f)) {
        Column(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 8.dp, vertical = 4.dp),
        ) {
            // Dragging moves a local value; the page only jumps when the finger lifts.
            var dragging by remember { mutableStateOf(false) }
            var dragValue by remember { mutableFloatStateOf(0f) }
            val progress = ready?.progress?.toFloat() ?: 0f
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onPrevious, enabled = ready?.previousId != null) {
                    Icon(Icons.AutoMirrored.Outlined.NavigateBefore, contentDescription = "Previous chapter")
                }
                Slider(
                    value = if (dragging) dragValue else progress,
                    onValueChange = { dragging = true; dragValue = it },
                    onValueChangeFinished = { dragging = false; onSeek(dragValue) },
                    enabled = ready != null,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onNext, enabled = ready?.nextId != null) {
                    Icon(Icons.AutoMirrored.Outlined.NavigateNext, contentDescription = "Next chapter")
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = ready?.let { "Chapter ${it.index + 1} of ${it.total} • ${((if (dragging) dragValue else progress) * 100).roundToInt()}%" } ?: "",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 12.dp),
                )
                TextButton(onClick = onSettings) {
                    Icon(Icons.Outlined.FormatSize, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Aa")
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ReaderSettingsPanel(settings: NovelReaderSettings, onChange: (NovelReaderSettings) -> Unit) {
    Column(
        Modifier
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        SectionLabel("Theme")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            ReaderTheme.entries.forEach { theme ->
                val bg = if (theme == ReaderTheme.Custom) settings.copy(theme = theme).backgroundColor else Color(theme.background)
                val fg = if (theme == ReaderTheme.Custom) settings.copy(theme = theme).textColor else Color(theme.text)
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(bg)
                            .border(
                                width = if (settings.theme == theme) 3.dp else 1.dp,
                                color = if (settings.theme == theme) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                                shape = CircleShape,
                            )
                            .clickable { onChange(settings.copy(theme = theme)) },
                    ) { Text("A", color = fg) }
                    Text(theme.label, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
        if (settings.theme == ReaderTheme.Custom) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ColorField("Background", settings.customBackground, Modifier.weight(1f)) {
                    onChange(settings.copy(customBackground = it))
                }
                ColorField("Text", settings.customText, Modifier.weight(1f)) {
                    onChange(settings.copy(customText = it))
                }
            }
        }

        SectionLabel("Font")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ReaderFont.entries.forEach { font ->
                FilterChip(selected = settings.font == font, onClick = { onChange(settings.copy(font = font)) }, label = { Text(font.label) })
            }
        }

        SliderSetting("Text size", "${settings.fontSize}", settings.fontSize.toFloat(), 12f..34f, steps = 21) {
            onChange(settings.copy(fontSize = it.roundToInt()))
        }
        SliderSetting("Line spacing", "%.1f".format(settings.lineHeight), settings.lineHeight, 1.1f..2.6f, steps = 14) {
            onChange(settings.copy(lineHeight = (it * 10).roundToInt() / 10f))
        }
        SliderSetting("Paragraph spacing", "%.1f".format(settings.paragraphSpacing), settings.paragraphSpacing, 0f..2.5f, steps = 24) {
            onChange(settings.copy(paragraphSpacing = (it * 10).roundToInt() / 10f))
        }
        SliderSetting("Side margins", "${settings.margin}", settings.margin.toFloat(), 0f..56f, steps = 13) {
            onChange(settings.copy(margin = it.roundToInt()))
        }

        SectionLabel("Alignment")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ReaderAlign.entries.forEach { align ->
                FilterChip(selected = settings.align == align, onClick = { onChange(settings.copy(align = align)) }, label = { Text(align.label) })
            }
        }

        SectionLabel("Changing chapters")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ReaderMode.entries.forEach { mode ->
                FilterChip(selected = settings.mode == mode, onClick = { onChange(settings.copy(mode = mode)) }, label = { Text(mode.label) })
            }
        }
        Text(settings.mode.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

        SwitchSetting("Full screen while reading", settings.fullscreen) { onChange(settings.copy(fullscreen = it)) }
        SwitchSetting("Keep screen on", settings.keepScreenOn) { onChange(settings.copy(keepScreenOn = it)) }
        SwitchSetting("Volume keys turn pages", settings.volumeKeys) { onChange(settings.copy(volumeKeys = it)) }
        SwitchSetting("Show progress in corner", settings.showProgress) { onChange(settings.copy(showProgress = it)) }

        TextButton(onClick = { onChange(NovelReaderSettings()) }) { Text("Reset to defaults") }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
}

@Composable
private fun SliderSetting(
    label: String,
    value: String,
    current: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int,
    onChange: (Float) -> Unit,
) {
    Column {
        Row {
            Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            Text(value, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Slider(value = current.coerceIn(range), onValueChange = onChange, valueRange = range, steps = steps)
    }
}

@Composable
private fun SwitchSetting(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onChange(!checked) },
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun ColorField(label: String, value: String, modifier: Modifier, onChange: (String) -> Unit) {
    var text by remember(value) { mutableStateOf(value) }
    OutlinedTextField(
        value = text,
        onValueChange = {
            text = it
            if (NovelReaderSettings.parseColor(it) != null) onChange(it)
        },
        label = { Text(label) },
        isError = NovelReaderSettings.parseColor(text) == null,
        singleLine = true,
        modifier = modifier,
    )
}

/** Hides the status and navigation bars while [enabled], restoring them when the reader closes. */
@Composable
private fun ImmersiveMode(enabled: Boolean) {
    val activity = LocalContext.current.findActivity() ?: return
    DisposableEffect(enabled) {
        val controller = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (enabled) controller.hide(WindowInsetsCompat.Type.systemBars()) else controller.show(WindowInsetsCompat.Type.systemBars())
        onDispose { controller.show(WindowInsetsCompat.Type.systemBars()) }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/** Lets Compose controls (the progress slider) drive the page. */
private class ReaderController {
    var webView: WebView? = null

    fun seek(progress: Float) {
        webView?.evaluateJavascript("seek(${progress.coerceIn(0f, 1f)})", null)
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun ChapterWebView(
    state: ReaderState.Ready,
    settings: NovelReaderSettings,
    accent: Color,
    controller: ReaderController,
    onProgress: (Double) -> Unit,
    onTapCenter: () -> Unit,
    onNextChapter: () -> Unit,
    onPreviousChapter: () -> Unit,
) {
    val bridge = remember { ReaderBridge() }
    bridge.onProgress = onProgress
    bridge.onTapCenter = onTapCenter
    bridge.onNextChapter = onNextChapter
    bridge.onPreviousChapter = onPreviousChapter
    val volumeKeys = settings.volumeKeys
    val onAccent = MaterialTheme.colorScheme.onPrimary
    val html = remember(state.chapter._id, settings.pageKey) {
        buildPage(state, settings, accent, onAccent)
    }
    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { context ->
            object : WebView(context) {
                override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                    val page = tag as PageState
                    if (page.volumeKeys && (event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN || event.keyCode == KeyEvent.KEYCODE_VOLUME_UP)) {
                        if (event.action == KeyEvent.ACTION_DOWN) {
                            evaluateJavascript(if (event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) "turn(1)" else "turn(-1)", null)
                        }
                        return true
                    }
                    return super.dispatchKeyEvent(event)
                }
            }.apply {
                this.settings.javaScriptEnabled = true // only our reader script; chapter scripts are removed
                this.settings.domStorageEnabled = false
                isFocusable = true
                isFocusableInTouchMode = true
                tag = PageState()
                addJavascriptInterface(bridge, "MultiyomiReader")
                webViewClient = object : WebViewClient() {
                    override fun onPageFinished(view: WebView, url: String?) {
                        val start = (view.tag as PageState).restoreTo
                        view.evaluateJavascript("restore($start)", null)
                        view.requestFocus()
                    }
                }
                controller.webView = this
            }
        },
        update = { view ->
            val page = view.tag as PageState
            page.volumeKeys = volumeKeys
            view.keepScreenOn = settings.keepScreenOn
            val key = "${state.chapter._id}|${settings.pageKey}"
            if (page.key != key) {
                // Keep the reading position when only the look changed.
                page.restoreTo = if (page.chapterId == state.chapter._id) state.progress else state.startProgress
                page.key = key
                page.chapterId = state.chapter._id
                view.setBackgroundColor(settings.backgroundColor.toArgb())
                view.loadDataWithBaseURL(state.baseUrl, html, "text/html", "utf-8", null)
            }
        },
    )
}

/** What the WebView is showing, kept on the view itself. */
private class PageState(
    var key: String? = null,
    var chapterId: Long? = null,
    var restoreTo: Double = 0.0,
    var volumeKeys: Boolean = false,
)

private class ReaderBridge {
    var onProgress: (Double) -> Unit = {}
    var onTapCenter: () -> Unit = {}
    var onNextChapter: () -> Unit = {}
    var onPreviousChapter: () -> Unit = {}
    private val main = android.os.Handler(android.os.Looper.getMainLooper())

    @JavascriptInterface
    fun progress(value: Double) = onProgress(value.coerceIn(0.0, 1.0))

    @JavascriptInterface
    fun tapCenter() { main.post { onTapCenter() } }

    @JavascriptInterface
    fun nextChapter() { main.post { onNextChapter() } }

    @JavascriptInterface
    fun previousChapter() { main.post { onPreviousChapter() } }
}

private fun Color.css(): String = String.format("#%06X", toArgb() and 0xFFFFFF)

private fun jsString(text: String): String =
    multiyomi.novel.source.NovelJson.encodeToString(kotlinx.serialization.serializer<String>(), text)

private fun escapeHtml(text: String): String =
    Jsoup.parse(text).text().replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

private fun buildPage(state: ReaderState.Ready, s: NovelReaderSettings, accent: Color, onAccent: Color): String {
    val safeTitle = escapeHtml(state.chapter.name)
    val paged = s.mode == ReaderMode.Paged
    val webnovel = s.mode == ReaderMode.Webnovel
    val hasNext = state.nextId != null
    val hasPrevious = state.previousId != null
    val layout = if (paged) {
        """
        html, body { height: 100%; overflow: hidden; }
        #mx { height: 100vh; box-sizing: border-box; padding: 20px 0 28px ${s.margin}px;
              column-width: calc(100vw - ${2 * s.margin}px); column-gap: ${2 * s.margin}px; column-fill: auto;
              overflow: hidden; }
        """
    } else {
        "#mx { padding: 20px ${s.margin}px ${if (webnovel) 8 else 56}px; }"
    }
    // Webnovel mode: a hard stop at the end of the chapter with a button down to the next one.
    val endBlock = when {
        !webnovel -> ""
        hasNext -> """
            <div id="mx-end">
              <div class="mx-end-label">End of chapter</div>
              <button id="mx-next" type="button" aria-label="Next chapter">
                <svg viewBox="0 0 24 24" width="30" height="30" aria-hidden="true">
                  <path fill="currentColor" d="M11 4h2v12.2l5.6-5.6L20 12l-8 8-8-8 1.4-1.4 5.6 5.6z"/>
                </svg>
              </button>
              <div class="mx-next-name">${escapeHtml(state.nextName.orEmpty())}</div>
              <div class="mx-hint">Tap, or pull up to continue</div>
            </div>
        """
        else -> """
            <div id="mx-end">
              <div class="mx-end-label">End of chapter</div>
              <div class="mx-next-name">You're all caught up</div>
              <div class="mx-hint">New chapters will show up in Updates</div>
            </div>
        """
    }
    return """
        <!DOCTYPE html><html><head>
        <meta name="viewport" content="width=device-width, initial-scale=1, maximum-scale=1">
        <style>
          html, body { background: ${s.backgroundColor.css()}; color: ${s.textColor.css()}; margin: 0; padding: 0; }
          body { font-family: ${s.font.css}; font-size: ${s.fontSize}px; line-height: ${s.lineHeight};
                 text-align: ${s.align.css}; overflow-wrap: break-word; -webkit-tap-highlight-color: transparent;
                 overscroll-behavior-y: none; }
          $layout
          h1.mx-title { font-size: 1.35em; line-height: 1.3; margin: 0 0 1em; text-align: left; }
          p, div { margin-top: 0; }
          p { margin-bottom: ${s.paragraphSpacing}em; }
          img { max-width: 100%; height: auto; }
          a { color: ${accent.css()}; }
          #mx-end { text-align: center; margin-top: 2.5em; padding: 0 0 2.5em; }
          #mx-end::before { content: ''; display: block; height: 1px; background: currentColor; opacity: 0.2; margin-bottom: 2em; }
          .mx-end-label { font-size: 0.75em; letter-spacing: 0.12em; text-transform: uppercase; opacity: 0.55; }
          #mx-next { display: flex; align-items: center; justify-content: center; width: 60px; height: 60px;
                     margin: 1.1em auto 0.9em; border: none; border-radius: 50%; padding: 0;
                     background: ${accent.css()}; color: ${onAccent.css()}; box-shadow: 0 2px 8px rgba(0,0,0,0.25); }
          #mx-next:active { transform: scale(0.94); }
          .mx-next-name { font-size: 0.9em; line-height: 1.4; opacity: 0.85; max-width: 85%; margin: 0.6em auto 0; }
          .mx-hint { font-size: 0.75em; opacity: 0.45; margin-top: 0.7em; }
        </style></head><body>
        <div id="mx"><h1 class="mx-title">$safeTitle</h1>
        ${state.html}
        $endBlock
        </div>
        <script>
          var paged = $paged, webnovel = $webnovel, hasNext = $hasNext, hasPrev = $hasPrevious;
          var box = document.getElementById('mx');
          var last = -1;
          function pageWidth() { return window.innerWidth; }
          function maxScroll() {
            return paged ? Math.max(0, box.scrollWidth - pageWidth())
                         : Math.max(0, document.documentElement.scrollHeight - window.innerHeight);
          }
          function pos() { return paged ? box.scrollLeft : window.scrollY; }
          function report() {
            var m = maxScroll();
            var p = m <= 0 ? 1 : Math.min(1, pos() / m);
            if (Math.abs(p - last) >= 0.005 || p >= 0.98) { last = p; MultiyomiReader.progress(p); }
          }
          function goTo(x) {
            if (paged) {
              var w = pageWidth();
              box.scrollLeft = Math.round(x / w) * w;
            } else {
              window.scrollTo(0, x);
            }
            report();
          }
          function seek(p) { goTo(maxScroll() * p); }
          function restore(p) { seek(p); }
          function turn(dir) {
            var m = maxScroll();
            if (dir > 0 && pos() >= m - 2) { MultiyomiReader.nextChapter(); return; }
            if (dir < 0 && pos() <= 2) { MultiyomiReader.previousChapter(); return; }
            var step = paged ? pageWidth() : window.innerHeight * 0.9;
            goTo(Math.min(m, Math.max(0, pos() + dir * step)));
          }
          window.addEventListener('scroll', report, { passive: true });
          box.addEventListener('scroll', report, { passive: true });
          // Tap the middle for the bars; in page flip, tap or swipe the sides to turn pages.
          document.addEventListener('click', function (e) {
            if (e.target.closest && e.target.closest('a, button')) return;
            var x = e.clientX / window.innerWidth;
            if (paged && x < 0.3) turn(-1);
            else if (paged && x > 0.7) turn(1);
            else MultiyomiReader.tapCenter();
          });
          if (paged) {
            var startX = null;
            document.addEventListener('touchstart', function (e) { startX = e.touches[0].clientX; }, { passive: true });
            document.addEventListener('touchend', function (e) {
              if (startX === null) return;
              var dx = e.changedTouches[0].clientX - startX;
              startX = null;
              if (Math.abs(dx) > 60) { e.preventDefault(); turn(dx < 0 ? 1 : -1); }
            });
          }
          if (webnovel) {
            var nextButton = document.getElementById('mx-next');
            if (nextButton) nextButton.addEventListener('click', function (e) {
              e.stopPropagation();
              MultiyomiReader.nextChapter();
            });
            // Pull past the stop: up at the end for the next chapter, down at the top for the previous one.
            var PULL = 110;
            var startY = null, canNext = false, canPrev = false, armed = 0;
            function atBottom() { return window.scrollY + window.innerHeight >= document.documentElement.scrollHeight - 2; }
            function atTop() { return window.scrollY <= 0; }
            document.addEventListener('touchstart', function (e) {
              if (e.touches.length !== 1) { startY = null; return; }
              startY = e.touches[0].clientY;
              canNext = hasNext && atBottom();
              canPrev = hasPrev && atTop();
              armed = 0;
            }, { passive: true });
            document.addEventListener('touchmove', function (e) {
              if (startY === null || (!canNext && !canPrev)) return;
              var dy = e.touches[0].clientY - startY;
              armed = 0;
              if (canNext && dy < 0 && atBottom() && -dy >= PULL) armed = 1;
              else if (canPrev && dy > 0 && atTop() && dy >= PULL) armed = -1;
            }, { passive: true });
            function endPull() {
              var go = armed;
              startY = null; armed = 0; canNext = false; canPrev = false;
              if (go === 1) MultiyomiReader.nextChapter();
              else if (go === -1) MultiyomiReader.previousChapter();
            }
            document.addEventListener('touchend', endPull, { passive: true });
            document.addEventListener('touchcancel', function () { armed = 0; endPull(); }, { passive: true });
          }
          window.addEventListener('resize', function () { seek(last < 0 ? 0 : last); });
        </script>
        </body></html>
    """.trimIndent()
}

/** Removes scripts and embeds from plugin HTML before showing it. */
private fun cleanChapterHtml(html: String): String =
    Jsoup.parseBodyFragment(html).apply {
        select("script, iframe, object, embed, noscript").remove()
    }.body().html()

sealed interface ReaderState {
    data object Loading : ReaderState
    data class Error(val message: String) : ReaderState

    @Immutable
    data class Ready(
        val novel: Novels,
        val chapter: Novel_chapters,
        val html: String,
        val baseUrl: String,
        val startProgress: Double,
        val progress: Double,
        val previousId: Long?,
        val nextId: Long?,
        val index: Int,
        val total: Int,
        val previousName: String?,
        val nextName: String?,
    ) : ReaderState
}

@OptIn(FlowPreview::class)
class NovelReaderScreenModel(
    private val novelId: Long,
    initialChapterId: Long,
    private val database: NovelDatabase = Injekt.get(),
    private val manager: NovelPluginManager = Injekt.get(),
    private val downloads: NovelDownloadManager = Injekt.get(),
) : StateScreenModel<ReaderState>(ReaderState.Loading) {

    private var chapterId = initialChapterId
    private var openedAt = System.currentTimeMillis()
    private val progressUpdates = MutableStateFlow<Pair<Long, Double>?>(null)

    init {
        load(initialChapterId)
        screenModelScope.launch(Dispatchers.IO) {
            progressUpdates.debounce(800).collect { update ->
                update?.let { (id, progress) -> database.novel_chaptersQueries.setProgress(progress = progress, id = id) }
            }
        }
    }

    fun retry() = load(chapterId)

    private suspend fun fetch(novel: Novels, chapter: Novel_chapters): String {
        val raw = withContext(Dispatchers.IO) { downloads.read(novelId, chapter._id) }
            ?: manager.get(novel.source).parseChapter(chapter.path)
        if (raw.isBlank()) error("This chapter is empty. The source may need WebView (globe icon).")
        return withContext(Dispatchers.Default) { cleanChapterHtml(raw) }
    }
    fun previous() = (state.value as? ReaderState.Ready)?.previousId?.let { switchTo(it) }
    fun next() = (state.value as? ReaderState.Ready)?.nextId?.let { switchTo(it) }

    fun onProgress(progress: Double) {
        val ready = state.value as? ReaderState.Ready ?: return
        mutableState.value = ready.copy(progress = progress)
        progressUpdates.value = ready.chapter._id to progress
    }

    /** Saves time spent and the last position when the screen closes. */
    fun onLeave() {
        val ready = state.value as? ReaderState.Ready ?: return
        val spent = System.currentTimeMillis() - openedAt
        val progress = ready.progress
        // Runs after the screen model scope may be cancelled, so it is fire-and-forget on IO.
        Thread {
            database.novel_chaptersQueries.setProgress(progress = progress, id = ready.chapter._id)
            database.novel_historyQueries.upsert(chapterId = ready.chapter._id, readAt = System.currentTimeMillis(), timeRead = spent)
        }.start()
    }

    suspend fun webUrl(): String {
        val ready = state.value as? ReaderState.Ready ?: error("Chapter not loaded")
        return manager.get(ready.novel.source).resolveUrl(ready.chapter.path, isNovel = false)
    }

    private fun switchTo(id: Long) {
        onLeave()
        load(id)
    }

    private fun load(id: Long, startAt: Double? = null) {
        chapterId = id
        mutableState.value = ReaderState.Loading
        screenModelScope.launch {
            try {
                val (novel, chapters) = withContext(Dispatchers.IO) {
                    database.novelsQueries.getById(novelId).executeAsOne() to
                        database.novel_chaptersQueries.getByNovelId(novelId).executeAsList()
                }
                val index = chapters.indexOfFirst { it._id == id }
                if (index < 0) error("Chapter not found")
                val chapter = chapters[index]
                val plugin = manager.get(novel.source)
                val html = fetch(novel, chapter)
                val baseUrl = runCatching { plugin.resolveUrl(chapter.path, isNovel = false) }.getOrDefault(plugin.meta.site)
                withContext(Dispatchers.IO) {
                    database.novel_historyQueries.upsert(chapterId = id, readAt = System.currentTimeMillis(), timeRead = 0)
                }
                openedAt = System.currentTimeMillis()
                val start = startAt ?: chapter.last_read_progress.takeIf { !chapter.read && it < 0.98 } ?: 0.0
                mutableState.value = ReaderState.Ready(
                    novel = novel,
                    chapter = chapter,
                    html = html,
                    baseUrl = baseUrl,
                    startProgress = start,
                    progress = start,
                    previousId = chapters.getOrNull(index - 1)?._id,
                    nextId = chapters.getOrNull(index + 1)?._id,
                    index = index,
                    total = chapters.size,
                    previousName = chapters.getOrNull(index - 1)?.name,
                    nextName = chapters.getOrNull(index + 1)?.name,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                mutableState.update { ReaderState.Error(e.message ?: e.toString()) }
            }
        }
    }
}
