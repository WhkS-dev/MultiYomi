package multiyomi.novel.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Bookmark
import androidx.compose.material.icons.outlined.BookmarkRemove
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DoneAll
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Favorite
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.FlipToBack
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.RemoveDone
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material.icons.outlined.SwapVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AssistChip
import androidx.compose.material3.BottomAppBar
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.activity.compose.BackHandler
import cafe.adriel.voyager.core.model.rememberScreenModel
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import coil3.compose.AsyncImage
import eu.kanade.presentation.entries.manga.components.ChapterDownloadAction
import eu.kanade.presentation.entries.manga.components.MangaChapterListItem
import eu.kanade.presentation.util.Screen
import eu.kanade.tachiyomi.data.download.manga.model.MangaDownload
import eu.kanade.tachiyomi.ui.webview.WebViewScreen
import eu.kanade.tachiyomi.util.system.toast
import kotlinx.coroutines.launch
import tachiyomi.domain.library.service.LibraryPreferences
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.util.collectAsState
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import kotlin.math.roundToInt

/** Details and chapter list of one novel, opened from browse, search, library or updates. */
class NovelScreen(
    private val source: String,
    private val path: String,
    private val title: String,
    private val cover: String? = null,
) : Screen() {

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val context = LocalContext.current
        val scope = rememberCoroutineScope()
        val screenModel = rememberScreenModel { NovelScreenModel(source, path, title, cover) }
        val state by screenModel.state.collectAsState()
        val libraryPrefs = remember { Injekt.get<LibraryPreferences>() }
        // Same mapping as Aniyomi's manga screen (the preference names are swapped there too)
        val swipeStart by libraryPrefs.swipeChapterEndAction().collectAsState()
        val swipeEnd by libraryPrefs.swipeChapterStartAction().collectAsState()
        var downloadMenu by remember { mutableStateOf(false) }

        LaunchedEffect(Unit) { screenModel.messages.collect { context.toast(it) } }
        BackHandler(enabled = state.selection.isNotEmpty(), onBack = screenModel::clearSelection)

        fun openWeb(chapter: datanovel.Novel_chapters? = null) {
            scope.launch {
                runCatching { screenModel.webUrl(chapter) }
                    .onSuccess { navigator.push(WebViewScreen(url = it, initialTitle = chapter?.name ?: state.novel?.title ?: title)) }
                    .onFailure { context.toast(it.message ?: it.toString()) }
            }
        }

        fun openReader(chapterId: Long) {
            val novelId = state.novel?._id ?: return
            navigator.push(NovelReaderScreen(novelId = novelId, chapterId = chapterId))
        }

        Scaffold(
            topBar = {
                if (state.selection.isEmpty()) {
                    TopAppBar(
                        title = { Text(state.novel?.title ?: title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        navigationIcon = {
                            IconButton(onClick = navigator::pop) {
                                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
                            }
                        },
                        actions = {
                            IconButton(onClick = { downloadMenu = true }) {
                                Icon(Icons.Outlined.Download, contentDescription = "Download")
                            }
                            DropdownMenu(expanded = downloadMenu, onDismissRequest = { downloadMenu = false }) {
                                listOf("Next chapter" to 1, "Next 5 chapters" to 5, "Next 10 chapters" to 10).forEach { (label, count) ->
                                    DropdownMenuItem(
                                        text = { Text(label) },
                                        onClick = { downloadMenu = false; screenModel.downloadUnread(count) },
                                    )
                                }
                                DropdownMenuItem(
                                    text = { Text("All unread") },
                                    onClick = { downloadMenu = false; screenModel.downloadUnread(null) },
                                )
                            }
                            IconButton(onClick = screenModel::refresh, enabled = !state.refreshing) {
                                Icon(Icons.Outlined.Refresh, contentDescription = "Refresh")
                            }
                            IconButton(onClick = { openWeb() }) {
                                Icon(Icons.Outlined.Public, contentDescription = "Open in WebView")
                            }
                        },
                    )
                } else {
                    TopAppBar(
                        title = { Text("${state.selection.size}") },
                        navigationIcon = {
                            IconButton(onClick = screenModel::clearSelection) {
                                Icon(Icons.Outlined.Close, contentDescription = "Cancel")
                            }
                        },
                        actions = {
                            IconButton(onClick = screenModel::selectAll) {
                                Icon(Icons.Outlined.SelectAll, contentDescription = "Select all")
                            }
                            IconButton(onClick = screenModel::invertSelection) {
                                Icon(Icons.Outlined.FlipToBack, contentDescription = "Invert selection")
                            }
                        },
                    )
                }
            },
            bottomBar = {
                AnimatedVisibility(visible = state.selection.isNotEmpty()) {
                    SelectionBar(
                        onRead = { screenModel.setRead(state.selection, true); screenModel.clearSelection() },
                        onUnread = { screenModel.setRead(state.selection, false); screenModel.clearSelection() },
                        onBookmark = { screenModel.setBookmark(state.selection, true); screenModel.clearSelection() },
                        onRemoveBookmark = { screenModel.setBookmark(state.selection, false); screenModel.clearSelection() },
                        onDownload = { screenModel.download(state.selection); screenModel.clearSelection() },
                        onDelete = { screenModel.deleteDownloads(state.selection); screenModel.clearSelection() },
                    )
                }
            },
            floatingActionButton = {
                val next = state.continueChapter
                if (next != null && state.selection.isEmpty()) {
                    ExtendedFloatingActionButton(
                        text = { Text(if (state.hasStarted) "Continue" else "Start") },
                        icon = { Icon(Icons.Filled.PlayArrow, contentDescription = null) },
                        onClick = { openReader(next._id) },
                    )
                }
            },
        ) { contentPadding ->
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    top = contentPadding.calculateTopPadding(),
                    bottom = contentPadding.calculateBottomPadding() + 88.dp,
                ),
            ) {
                item(key = "header") {
                    NovelHeader(
                        state = state,
                        fallbackTitle = title,
                        fallbackCover = cover,
                        onToggleFavorite = screenModel::toggleFavorite,
                        onWebView = { openWeb() },
                    )
                }
                item(key = "chapters-header") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = when {
                                state.chapters.isEmpty() && state.refreshing -> state.refreshProgress ?: "Loading chapters…"
                                else -> "${state.chapters.size} chapters"
                            },
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(onClick = screenModel::toggleSort) {
                            Icon(Icons.Outlined.SwapVert, contentDescription = "Sort")
                        }
                    }
                    if (state.refreshing) LinearProgressIndicator(Modifier.fillMaxWidth())
                    if (state.error != null && state.chapters.isEmpty()) {
                        Text(
                            text = state.error!!,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(16.dp),
                        )
                    }
                }
                items(state.shownChapters, key = { it._id }) { chapter ->
                    val selected = chapter._id in state.selection
                    MangaChapterListItem(
                        title = chapter.name,
                        date = chapter.release_time,
                        readProgress = chapter.last_read_progress
                            .takeIf { !chapter.read && it > 0.0 }
                            ?.let { "Progress ${(it * 100).roundToInt()}%" },
                        scanlator = null,
                        read = chapter.read,
                        bookmark = chapter.bookmark,
                        selected = selected,
                        downloadIndicatorEnabled = state.selection.isEmpty(),
                        downloadStateProvider = { state.downloadState(chapter._id) },
                        downloadProgressProvider = { 0 },
                        chapterSwipeStartAction = swipeStart,
                        chapterSwipeEndAction = swipeEnd,
                        onLongClick = { screenModel.toggleSelection(chapter._id) },
                        onClick = {
                            if (state.selection.isNotEmpty()) screenModel.toggleSelection(chapter._id) else openReader(chapter._id)
                        },
                        onDownloadClick = { action ->
                            when (action) {
                                ChapterDownloadAction.START, ChapterDownloadAction.START_NOW -> screenModel.download(listOf(chapter._id))
                                ChapterDownloadAction.CANCEL -> screenModel.cancelDownload(listOf(chapter._id))
                                ChapterDownloadAction.DELETE -> screenModel.deleteDownloads(listOf(chapter._id))
                            }
                        },
                        onChapterSwipe = { action ->
                            when (action) {
                                LibraryPreferences.ChapterSwipeAction.ToggleRead -> screenModel.setRead(listOf(chapter._id), !chapter.read)
                                LibraryPreferences.ChapterSwipeAction.ToggleBookmark ->
                                    screenModel.setBookmark(listOf(chapter._id), !chapter.bookmark)
                                LibraryPreferences.ChapterSwipeAction.Download -> when (state.downloadState(chapter._id)) {
                                    MangaDownload.State.NOT_DOWNLOADED, MangaDownload.State.ERROR -> screenModel.download(listOf(chapter._id))
                                    MangaDownload.State.DOWNLOADED -> screenModel.deleteDownloads(listOf(chapter._id))
                                    else -> screenModel.cancelDownload(listOf(chapter._id))
                                }
                                LibraryPreferences.ChapterSwipeAction.Disabled -> Unit
                            }
                        },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NovelHeader(
    state: NovelScreenState,
    fallbackTitle: String,
    fallbackCover: String?,
    onToggleFavorite: () -> Unit,
    onWebView: () -> Unit,
) {
    val novel = state.novel
    var expanded by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.padding(16.dp)) {
        Row {
            AsyncImage(
                model = novel?.cover_url ?: fallbackCover,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                placeholder = ColorPainter(Color(0x1F888888)),
                error = ColorPainter(Color(0x1F888888)),
                modifier = Modifier
                    .width(110.dp)
                    .aspectRatio(2f / 3f)
                    .clip(MaterialTheme.shapes.small),
            )
            Spacer(Modifier.width(16.dp))
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(novel?.title ?: fallbackTitle, style = MaterialTheme.typography.titleLarge)
                novel?.author?.takeIf { it.isNotBlank() }?.let {
                    Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text(
                    text = listOfNotNull(novel?.status?.takeIf { it.isNotBlank() }, state.pluginName.takeIf { it.isNotBlank() })
                        .joinToString(" • "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val inLibrary = novel?.favorite == true
            FilledTonalButton(onClick = onToggleFavorite, enabled = novel != null) {
                Icon(if (inLibrary) Icons.Outlined.Favorite else Icons.Outlined.FavoriteBorder, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(if (inLibrary) "In library" else "Add to library")
            }
            OutlinedButton(onClick = onWebView) {
                Icon(Icons.Outlined.Public, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("WebView")
            }
        }
        novel?.description?.takeIf { it.isNotBlank() }?.let { description ->
            Text(
                text = description.trim(),
                style = MaterialTheme.typography.bodyMedium,
                maxLines = if (expanded) Int.MAX_VALUE else 4,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .padding(top = 12.dp)
                    .clickable { expanded = !expanded },
            )
        }
        val genres = novel?.genre?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()
        if (genres.isNotEmpty()) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.padding(top = 8.dp),
            ) {
                genres.forEach { AssistChip(onClick = {}, label = { Text(it) }) }
            }
        }
    }
}

@Composable
private fun SelectionBar(
    onRead: () -> Unit,
    onUnread: () -> Unit,
    onBookmark: () -> Unit,
    onRemoveBookmark: () -> Unit,
    onDownload: () -> Unit,
    onDelete: () -> Unit,
) {
    BottomAppBar {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            IconButton(onClick = onBookmark) { Icon(Icons.Outlined.Bookmark, contentDescription = "Bookmark") }
            IconButton(onClick = onRemoveBookmark) { Icon(Icons.Outlined.BookmarkRemove, contentDescription = "Remove bookmark") }
            IconButton(onClick = onRead) { Icon(Icons.Outlined.DoneAll, contentDescription = "Mark as read") }
            IconButton(onClick = onUnread) { Icon(Icons.Outlined.RemoveDone, contentDescription = "Mark as unread") }
            IconButton(onClick = onDownload) { Icon(Icons.Outlined.Download, contentDescription = "Download") }
            IconButton(onClick = onDelete) { Icon(Icons.Outlined.Delete, contentDescription = "Delete download") }
        }
    }
}
