package multiyomi.novel.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cafe.adriel.voyager.core.model.StateScreenModel
import cafe.adriel.voyager.core.model.rememberScreenModel
import cafe.adriel.voyager.core.model.screenModelScope
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import coil3.compose.AsyncImage
import eu.kanade.presentation.components.AppBarTitle
import eu.kanade.presentation.components.SearchToolbar
import eu.kanade.presentation.util.Screen
import eu.kanade.tachiyomi.ui.webview.WebViewScreen
import eu.kanade.tachiyomi.util.system.toast
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import multiyomi.novel.NovelPluginManager
import multiyomi.novel.source.NovelItem
import tachiyomi.core.common.util.lang.launchIO
import tachiyomi.presentation.core.components.BadgeGroup
import tachiyomi.presentation.core.components.material.Scaffold
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

/** Popular / latest / search results of one installed novel plugin. */
class NovelSourceScreen(
    private val pluginId: String,
    private val pluginName: String,
    /** Opens straight on search results for this text, e.g. from global search. */
    private val initialQuery: String? = null,
) : Screen() {

    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val context = LocalContext.current
        val scope = rememberCoroutineScope()
        val screenModel = rememberScreenModel { NovelSourceScreenModel(pluginId, initialQuery) }
        val state by screenModel.state.collectAsState()

        fun openInWebView(title: String, url: suspend () -> String) {
            scope.launch {
                runCatching { url() }
                    .onSuccess { navigator.push(WebViewScreen(url = it, initialTitle = title)) }
                    .onFailure { context.toast(it.message ?: it.toString()) }
            }
        }

        Scaffold(
            topBar = { scrollBehavior ->
                SearchToolbar(
                    searchQuery = state.toolbarQuery,
                    onChangeSearchQuery = screenModel::setToolbarQuery,
                    titleContent = { AppBarTitle(pluginName) },
                    navigateUp = navigator::pop,
                    placeholderText = "Search $pluginName",
                    onSearch = screenModel::search,
                    actions = {
                        IconButton(onClick = { openInWebView(pluginName, screenModel::siteUrl) }) {
                            Icon(Icons.Outlined.Public, contentDescription = "Open website")
                        }
                    },
                    scrollBehavior = scrollBehavior,
                )
            },
        ) { contentPadding ->
            Column(Modifier.padding(contentPadding)) {
                ListingChips(
                    state = state,
                    onSelect = screenModel::setListing,
                )
                NovelGrid(
                    state = state,
                    onLoadMore = screenModel::loadNextPage,
                    onRetry = screenModel::retry,
                    onClickNovel = { novel ->
                        navigator.push(NovelScreen(source = pluginId, path = novel.path, title = novel.name, cover = novel.cover))
                    },
                )
            }
        }
    }
}

@Composable
private fun ListingChips(
    state: NovelSourceState,
    onSelect: (NovelListing) -> Unit,
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
    ) {
        FilterChip(
            selected = state.listing == NovelListing.Popular,
            onClick = { onSelect(NovelListing.Popular) },
            label = { Text("Popular") },
        )
        FilterChip(
            selected = state.listing == NovelListing.Latest,
            onClick = { onSelect(NovelListing.Latest) },
            label = { Text("Latest") },
        )
        if (state.listing == NovelListing.Search) {
            FilterChip(
                selected = true,
                onClick = {},
                label = {
                    Text(
                        text = "“${state.activeSearch}”",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
            )
        }
    }
}

@Composable
private fun NovelGrid(
    state: NovelSourceState,
    onLoadMore: () -> Unit,
    onRetry: () -> Unit,
    onClickNovel: (NovelItem) -> Unit,
) {
    if (state.items.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            when {
                state.error != null -> ErrorMessage(state.error, onRetry)
                state.endReached -> Text("No novels found")
                else -> CircularProgressIndicator()
            }
        }
        return
    }

    val gridState = rememberLazyGridState()
    val nearEnd by remember {
        derivedStateOf {
            val info = gridState.layoutInfo
            val last = info.visibleItemsInfo.lastOrNull()?.index ?: 0
            last >= info.totalItemsCount - 6
        }
    }
    LaunchedEffect(nearEnd, state.items.size, state.isLoading) {
        if (nearEnd && !state.isLoading && !state.endReached && state.error == null) onLoadMore()
    }

    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 112.dp),
        state = gridState,
        contentPadding = PaddingValues(8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        items(state.items, key = { it.path }) { novel ->
            NovelCard(novel = novel, onClick = { onClickNovel(novel) })
        }
        item(span = { GridItemSpan(maxLineSpan) }, key = "footer") {
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                contentAlignment = Alignment.Center,
            ) {
                when {
                    state.error != null -> ErrorMessage(state.error, onRetry)
                    state.isLoading -> CircularProgressIndicator(Modifier.size(32.dp))
                    state.endReached -> Text(
                        text = "End of list",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.alpha(0.6f),
                    )
                }
            }
        }
    }
}

@Composable
internal fun NovelCard(
    novel: NovelItem,
    onClick: () -> Unit,
    /** Library only: count badges in the top-left corner of the cover, like Aniyomi's grids. */
    badges: (@Composable RowScope.() -> Unit)? = null,
) {
    Column(
        modifier = Modifier
            .clip(MaterialTheme.shapes.small)
            .clickable(onClick = onClick)
            .padding(2.dp),
    ) {
        Box {
            AsyncImage(
                model = novel.cover,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                placeholder = ColorPainter(Color(0x1F888888)),
                error = ColorPainter(Color(0x1F888888)),
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(2f / 3f)
                    .clip(MaterialTheme.shapes.small),
            )
            if (badges != null) {
                BadgeGroup(
                    modifier = Modifier
                        .padding(4.dp)
                        .align(Alignment.TopStart),
                    content = badges,
                )
            }
        }
        Text(
            text = novel.name,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 2.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun ErrorMessage(message: String, onRetry: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = message,
            color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 24.dp),
        )
        TextButton(onClick = onRetry) { Text("Retry") }
    }
}

enum class NovelListing { Popular, Latest, Search }

@Immutable
data class NovelSourceState(
    val listing: NovelListing = NovelListing.Popular,
    /** Text in the toolbar search field; null when the field is closed. */
    val toolbarQuery: String? = null,
    /** The query whose results are shown when [listing] is Search. */
    val activeSearch: String = "",
    val items: List<NovelItem> = emptyList(),
    val page: Int = 0,
    val isLoading: Boolean = false,
    val endReached: Boolean = false,
    val error: String? = null,
    /** Bumped on every restart so a late result from an older listing is dropped. */
    val generation: Int = 0,
)

class NovelSourceScreenModel(
    private val pluginId: String,
    initialQuery: String? = null,
    private val manager: NovelPluginManager = Injekt.get(),
) : StateScreenModel<NovelSourceState>(
    if (initialQuery.isNullOrBlank()) {
        NovelSourceState()
    } else {
        NovelSourceState(
            listing = NovelListing.Search,
            toolbarQuery = initialQuery,
            activeSearch = initialQuery.trim(),
        )
    },
) {

    private var loadJob: Job? = null

    init {
        loadNextPage()
    }

    fun setListing(listing: NovelListing) {
        if (listing == NovelListing.Search || listing == state.value.listing) return
        restart { it.copy(listing = listing, toolbarQuery = null) }
    }

    fun setToolbarQuery(query: String?) {
        mutableState.update { it.copy(toolbarQuery = query) }
        if (query == null && state.value.listing == NovelListing.Search) {
            restart { it.copy(listing = NovelListing.Popular) }
        }
    }

    fun search(query: String) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return
        restart { it.copy(listing = NovelListing.Search, activeSearch = trimmed) }
    }

    fun retry() {
        mutableState.update { it.copy(error = null) }
        loadNextPage()
    }

    fun loadNextPage() {
        val current = state.value
        if (current.isLoading || current.endReached || current.error != null) return
        mutableState.update { it.copy(isLoading = true) }
        loadJob = screenModelScope.launchIO {
            val page = current.page + 1
            try {
                val plugin = manager.get(pluginId)
                val results = when (current.listing) {
                    NovelListing.Popular -> plugin.popularNovels(page, showLatestNovels = false)
                    NovelListing.Latest -> plugin.popularNovels(page, showLatestNovels = true)
                    NovelListing.Search -> plugin.searchNovels(current.activeSearch, page)
                }
                mutableState.update { state ->
                    if (state.generation != current.generation) return@update state
                    val known = state.items.mapTo(HashSet()) { it.path }
                    // Some plugins return the same page again instead of an empty one at the end.
                    val fresh = results.filter { it.path.isNotBlank() && known.add(it.path) }
                    state.copy(
                        items = state.items + fresh,
                        page = page,
                        isLoading = false,
                        endReached = fresh.isEmpty(),
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                mutableState.update {
                    if (it.generation != current.generation) it
                    else it.copy(isLoading = false, error = e.message ?: e.toString())
                }
            }
        }
    }

    suspend fun novelUrl(novel: NovelItem): String = manager.get(pluginId).resolveUrl(novel.path, isNovel = true)

    suspend fun siteUrl(): String = manager.get(pluginId).meta.site

    private fun restart(change: (NovelSourceState) -> NovelSourceState) {
        loadJob?.cancel()
        mutableState.update {
            change(it).copy(
                items = emptyList(),
                page = 0,
                isLoading = false,
                endReached = false,
                error = null,
                generation = it.generation + 1,
            )
        }
        loadNextPage()
    }
}
