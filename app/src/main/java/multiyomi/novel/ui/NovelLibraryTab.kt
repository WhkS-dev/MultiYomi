package multiyomi.novel.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.Box
import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToList
import cafe.adriel.voyager.core.model.ScreenModel
import cafe.adriel.voyager.core.model.rememberScreenModel
import cafe.adriel.voyager.core.model.screenModelScope
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import cafe.adriel.voyager.navigator.tab.TabOptions
import datanovel.GetLibrary
import eu.kanade.presentation.library.components.DownloadsBadge
import eu.kanade.presentation.library.components.TotalBadge
import tachiyomi.domain.library.service.LibraryPreferences
import tachiyomi.presentation.core.util.collectAsState as collectPreferenceAsState
import eu.kanade.presentation.library.components.UnviewedBadge
import kotlinx.coroutines.flow.Flow
import multiyomi.novel.NovelDownloadManager
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.util.Tab
import eu.kanade.tachiyomi.ui.home.HomeScreen
import eu.kanade.tachiyomi.ui.webview.WebViewScreen
import eu.kanade.tachiyomi.util.system.toast
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import multiyomi.novel.NovelPluginManager
import multiyomi.novel.data.NovelDatabase
import multiyomi.novel.source.NovelItem
import multiyomi.ui.LibrarySearchBar
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.screens.EmptyScreen
import tachiyomi.presentation.core.screens.EmptyScreenAction
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

/** Bottom-bar tab with the novels the user added to their library. */
data object NovelLibraryTab : Tab {

    override val options: TabOptions
        @Composable
        get() = TabOptions(
            index = 6u,
            title = stringResource(MR.strings.label_novels),
            icon = rememberVectorPainter(Icons.Outlined.AutoStories),
        )

    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val context = LocalContext.current
        val scope = rememberCoroutineScope()
        val screenModel = rememberScreenModel { NovelLibraryScreenModel() }
        val novels by screenModel.novels.collectAsState()
        // Same cover-badge switches as the manga and anime libraries.
        val libraryPreferences = remember { Injekt.get<LibraryPreferences>() }
        val showDownloaded by libraryPreferences.downloadBadge().collectPreferenceAsState()
        val showUnread by libraryPreferences.unreadBadge().collectPreferenceAsState()
        var searchQuery by rememberSaveable { mutableStateOf<String?>(null) }

        Scaffold(
            topBar = { scrollBehavior ->
                Column {
                    AppBar(
                        title = stringResource(MR.strings.label_novels),
                        subtitle = novels?.size?.takeIf { it > 0 }?.toString(),
                        scrollBehavior = scrollBehavior,
                    )
                    LibrarySearchBar(
                        query = searchQuery,
                        onQueryChange = { searchQuery = it },
                        libraryHint = "Search your novels",
                        globalHint = "Search all novel plugins",
                        onGlobalSearch = { navigator.push(GlobalNovelSearchScreen(it)) },
                    )
                }
            },
        ) { contentPadding ->
            val query = searchQuery?.trim().orEmpty()
            val list = novels?.let { all ->
                if (query.isEmpty()) all else all.filter { it.title.contains(query, ignoreCase = true) }
            }
            when {
                list == null -> Box(
                    Modifier
                        .fillMaxSize()
                        .padding(contentPadding),
                    contentAlignment = Alignment.Center,
                ) { CircularProgressIndicator() }

                list.isEmpty() && query.isNotEmpty() -> EmptyScreen(
                    message = "No novel in your library matches \"$query\". Switch the search to Global to look in your plugins.",
                    modifier = Modifier.padding(contentPadding),
                )

                list.isEmpty() -> EmptyScreen(
                    message = "Your novel library is empty. Find novels in Browse → Novels.",
                    modifier = Modifier.padding(contentPadding),
                    actions = persistentListOf(
                        EmptyScreenAction(
                            stringRes = MR.strings.browse,
                            icon = Icons.Outlined.Explore,
                            onClick = { scope.launch { HomeScreen.openTab(HomeScreen.Tab.Browse(toNovels = true)) } },
                        ),
                    ),
                )

                else -> LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 112.dp),
                    contentPadding = PaddingValues(8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(contentPadding),
                ) {
                    items(list, key = { it._id }) { novel ->
                        val downloaded by remember(novel._id) { screenModel.downloadedChapters(novel._id) }
                            .collectAsState(initial = emptySet())
                        NovelCard(
                            novel = NovelItem(name = novel.title, path = novel.path, cover = novel.cover_url),
                            // Same badges as the manga/anime grids: total, downloaded, unread.
                            badges = {
                                TotalBadge(count = novel.totalCount)
                                if (showDownloaded) DownloadsBadge(count = downloaded.size.toLong())
                                if (showUnread) UnviewedBadge(count = novel.unreadCount)
                            },
                            onClick = {
                                navigator.push(NovelScreen(source = novel.source, path = novel.path, title = novel.title, cover = novel.cover_url))
                            },
                        )
                    }
                }
            }
        }
    }
}

private class NovelLibraryScreenModel(
    database: NovelDatabase = Injekt.get(),
    private val manager: NovelPluginManager = Injekt.get(),
    private val downloads: NovelDownloadManager = Injekt.get(),
) : ScreenModel {

    /** Null until the first read from the database. */
    val novels: StateFlow<List<GetLibrary>?> = database.novelsQueries.getLibrary()
        .asFlow()
        .mapToList(Dispatchers.IO)
        .stateIn(screenModelScope, SharingStarted.WhileSubscribed(5_000), null)

    suspend fun novelUrl(novel: GetLibrary): String = manager.get(novel.source).resolveUrl(novel.path, isNovel = true)

    fun downloadedChapters(novelId: Long): Flow<Set<Long>> = downloads.downloadedChapters(novelId)
}
