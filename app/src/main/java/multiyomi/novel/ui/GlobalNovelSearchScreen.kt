package multiyomi.novel.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cafe.adriel.voyager.core.model.StateScreenModel
import cafe.adriel.voyager.core.model.rememberScreenModel
import cafe.adriel.voyager.core.model.screenModelScope
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import datanovel.Novel_plugins
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.presentation.components.SearchToolbar
import eu.kanade.presentation.util.Screen
import eu.kanade.tachiyomi.ui.webview.WebViewScreen
import eu.kanade.tachiyomi.util.system.LocaleHelper
import eu.kanade.tachiyomi.util.system.toast
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import multiyomi.novel.NovelLanguages
import multiyomi.novel.NovelPluginManager
import multiyomi.novel.source.NovelItem
import tachiyomi.core.common.util.lang.launchIO
import tachiyomi.presentation.core.components.material.Scaffold
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

/** Searches every enabled novel plugin (in the shown languages) at once. */
class GlobalNovelSearchScreen(
    private val initialQuery: String = "",
) : Screen() {

    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val context = LocalContext.current
        val scope = rememberCoroutineScope()
        val screenModel = rememberScreenModel { GlobalNovelSearchScreenModel(initialQuery) }
        val state by screenModel.state.collectAsState()

        Scaffold(
            topBar = { scrollBehavior ->
                SearchToolbar(
                    searchQuery = state.query,
                    onChangeSearchQuery = { screenModel.setQuery(it.orEmpty()) },
                    onSearch = screenModel::search,
                    onClickCloseSearch = navigator::pop,
                    placeholderText = "Search all novel plugins",
                    scrollBehavior = scrollBehavior,
                )
            },
        ) { contentPadding ->
            Column(Modifier.padding(contentPadding)) {
                if (state.results.isNotEmpty()) {
                    Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                        FilterChip(
                            selected = state.onlyWithResults,
                            onClick = screenModel::toggleOnlyWithResults,
                            label = { Text("Has results") },
                        )
                    }
                }
                when {
                    state.searchedQuery == null -> Hint("Type a title and press search.")
                    state.results.isEmpty() -> Hint("No enabled novel plugins in the shown languages.")
                    else -> LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(bottom = 16.dp),
                    ) {
                        val shown = state.results.entries.filter { (_, result) ->
                            !state.onlyWithResults || (result is NovelSearchResult.Success && result.items.isNotEmpty())
                        }
                        items(shown, key = { it.key.id }) { (plugin, result) ->
                            PluginResults(
                                plugin = plugin,
                                result = result,
                                onClickHeader = {
                                    navigator.push(
                                        NovelSourceScreen(plugin.id, plugin.name, initialQuery = state.searchedQuery),
                                    )
                                },
                                onClickNovel = { novel ->
                                    navigator.push(NovelScreen(source = plugin.id, path = novel.path, title = novel.name, cover = novel.cover))
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Hint(text: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.alpha(0.7f))
    }
}

@Composable
private fun PluginResults(
    plugin: Novel_plugins,
    result: NovelSearchResult,
    onClickHeader: () -> Unit,
    onClickNovel: (NovelItem) -> Unit,
) {
    val context = LocalContext.current
    Column {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onClickHeader)
                .padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 4.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text(plugin.name, style = MaterialTheme.typography.titleSmall)
                Text(
                    text = LocaleHelper.getSourceDisplayName(NovelLanguages.code(plugin.lang), context),
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.alpha(0.7f),
                )
            }
            Icon(Icons.AutoMirrored.Outlined.ArrowForward, contentDescription = null)
        }
        when (result) {
            NovelSearchResult.Loading -> Box(
                Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                contentAlignment = Alignment.Center,
            ) { CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp) }

            is NovelSearchResult.Error -> Text(
                text = result.message,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )

            is NovelSearchResult.Success -> if (result.items.isEmpty()) {
                Text(
                    text = "No results",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                        .alpha(0.7f),
                )
            } else {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(result.items, key = { it.path }) { novel ->
                        Box(Modifier.width(108.dp)) {
                            NovelCard(novel = novel, onClick = { onClickNovel(novel) })
                        }
                    }
                }
            }
        }
    }
}

sealed interface NovelSearchResult {
    data object Loading : NovelSearchResult
    data class Success(val items: List<NovelItem>) : NovelSearchResult
    data class Error(val message: String) : NovelSearchResult
}

@Immutable
data class GlobalNovelSearchState(
    val query: String = "",
    /** The query whose results are shown; null before the first search. */
    val searchedQuery: String? = null,
    /** In display order: language (English, Multi, others), then name. */
    val results: Map<Novel_plugins, NovelSearchResult> = emptyMap(),
    val onlyWithResults: Boolean = false,
)

class GlobalNovelSearchScreenModel(
    initialQuery: String,
    private val manager: NovelPluginManager = Injekt.get(),
    private val sourcePreferences: SourcePreferences = Injekt.get(),
) : StateScreenModel<GlobalNovelSearchState>(GlobalNovelSearchState(query = initialQuery)) {

    private var searchJob: Job? = null

    init {
        if (initialQuery.isNotBlank()) search(initialQuery)
    }

    fun setQuery(query: String) = mutableState.update { it.copy(query = query) }

    fun toggleOnlyWithResults() = mutableState.update { it.copy(onlyWithResults = !it.onlyWithResults) }

    fun search(query: String) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return
        searchJob?.cancel()
        searchJob = screenModelScope.launchIO {
            val languages = sourcePreferences.enabledLanguages().get()
            val plugins = manager.installed.first()
                .filter { it.enabled && NovelLanguages.code(it.lang) in languages }
                // Skip sources the user hid or that are sitting out three strikes.
                .filter { it.id !in uy.kohesive.injekt.Injekt.get<multiyomi.novel.NovelSourceHealth>().removedNow() }
                .sortedWith(
                    compareBy<Novel_plugins, String>(LocaleHelper.comparator) { NovelLanguages.code(it.lang) }
                        .thenBy(String.CASE_INSENSITIVE_ORDER) { it.name },
                )
            mutableState.update { state ->
                state.copy(
                    searchedQuery = trimmed,
                    results = plugins.associateWith { NovelSearchResult.Loading },
                )
            }
            // Each plugin has its own JS runtime; limit how many start at once.
            val permits = Semaphore(4)
            coroutineScope {
                plugins.forEach { plugin ->
                    launch {
                        val result = permits.withPermit {
                            try {
                                NovelSearchResult.Success(manager.get(plugin.id).searchNovels(trimmed, 1))
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                NovelSearchResult.Error(e.message ?: e.toString())
                            }
                        }
                        mutableState.update { state ->
                            if (state.searchedQuery != trimmed) state
                            else state.copy(results = state.results.toMutableMap().apply { put(plugin, result) })
                        }
                    }
                }
            }
        }
    }

    suspend fun novelUrl(pluginId: String, novel: NovelItem): String =
        manager.get(pluginId).resolveUrl(novel.path, isNovel = true)
}
