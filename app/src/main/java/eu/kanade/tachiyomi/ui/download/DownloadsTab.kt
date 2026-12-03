package eu.kanade.tachiyomi.ui.download

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.graphics.res.animatedVectorResource
import androidx.compose.animation.graphics.res.rememberAnimatedVectorPainter
import androidx.compose.animation.graphics.vector.AnimatedImageVector
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import cafe.adriel.voyager.core.model.rememberScreenModel
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import cafe.adriel.voyager.navigator.tab.LocalTabNavigator
import cafe.adriel.voyager.navigator.tab.TabOptions
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.components.AppBarActions
import eu.kanade.presentation.components.DropdownMenu
import eu.kanade.presentation.components.NestedMenuItem
import eu.kanade.presentation.util.Tab
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.ui.download.anime.AnimeDownloadHeaderItem
import eu.kanade.tachiyomi.ui.download.anime.AnimeDownloadQueueScreenModel
import eu.kanade.tachiyomi.ui.download.anime.animeDownloadTab
import eu.kanade.tachiyomi.ui.download.manga.MangaDownloadHeaderItem
import eu.kanade.tachiyomi.ui.download.manga.MangaDownloadQueueScreenModel
import eu.kanade.tachiyomi.ui.download.manga.mangaDownloadTab
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.outlined.ClearAll
import androidx.compose.material.icons.outlined.CloseFullscreen
import androidx.compose.material.icons.outlined.OpenInFull
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Tab
import androidx.compose.material.icons.outlined.ViewAgenda
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import multiyomi.novel.NovelDownloadManager
import multiyomi.ui.EmptySection
import multiyomi.ui.NovelDownloadQueue
import tachiyomi.core.common.preference.PreferenceStore
import tachiyomi.presentation.core.util.collectAsState as collectPrefAsState
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import tachiyomi.i18n.MR
import tachiyomi.i18n.aniyomi.AYMR
import tachiyomi.presentation.core.components.Pill
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.components.material.TabText
import tachiyomi.presentation.core.i18n.stringResource

data object DownloadsTab : Tab {

    override val options: TabOptions
        @Composable
        get() {
            val isSelected = LocalTabNavigator.current.current.key == key
            val image = AnimatedImageVector.animatedVectorResource(R.drawable.anim_history_enter)
            return TabOptions(
                index = 6u,
                title = stringResource(MR.strings.label_download_queue),
                icon = rememberAnimatedVectorPainter(image, isSelected),
            )
        }

    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val scope = rememberCoroutineScope()
        val animeScreenModel = rememberScreenModel { AnimeDownloadQueueScreenModel() }
        val mangaScreenModel = rememberScreenModel { MangaDownloadQueueScreenModel() }
        val animeDownloadList by animeScreenModel.state.collectAsState()
        val mangaDownloadList by mangaScreenModel.state.collectAsState()
        val animeDownloadCount by remember {
            derivedStateOf { animeDownloadList.sumOf { it.subItems.size } }
        }
        val mangaDownloadCount by remember {
            derivedStateOf { mangaDownloadList.sumOf { it.subItems.size } }
        }
        // Multiyomi: novels, plus a choice between one split page and tabs
        val novelDownloads = remember { Injekt.get<NovelDownloadManager>() }
        val novelItems by novelDownloads.items.collectAsState()
        val novelRunning by novelDownloads.running.collectAsState()
        val animeIsRunning by animeScreenModel.isDownloaderRunning.collectAsState()
        val mangaIsRunning by mangaScreenModel.isDownloaderRunning.collectAsState()
        val layoutPref = remember { Injekt.get<PreferenceStore>().getBoolean("multiyomi_downloads_split", true) }
        val split by layoutPref.collectPrefAsState()
        val totalCount = novelItems.size + mangaDownloadCount + animeDownloadCount

        // Same order as the bottom bar: novels, manga, anime
        val state = rememberPagerState { 3 }
        val snackbarHostState = remember { SnackbarHostState() }
        val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior(rememberTopAppBarState())
        val nestedScrollConnection = remember { scrollBehavior.nestedScrollConnection }

        Scaffold(
            topBar = {
                AppBar(
                    titleContent = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = stringResource(MR.strings.label_download_queue),
                                maxLines = 1,
                                modifier = Modifier.weight(1f, false),
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (totalCount > 0) {
                                val pillAlpha = if (isSystemInDarkTheme()) 0.12f else 0.08f
                                Pill(
                                    text = "$totalCount",
                                    modifier = Modifier.padding(start = 4.dp),
                                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = pillAlpha),
                                    fontSize = 14.sp,
                                )
                            }
                        }
                    },
                    navigateUp = navigator::pop,
                    actions = {
                        if (!split) {
                            when (state.currentPage) {
                                1 -> MangaActions(mangaScreenModel, mangaDownloadList)
                                2 -> AnimeActions(animeScreenModel, animeDownloadList)
                            }
                        }
                        IconButton(onClick = { layoutPref.set(!split) }) {
                            Icon(
                                imageVector = if (split) Icons.Outlined.Tab else Icons.Outlined.ViewAgenda,
                                contentDescription = if (split) "Show as tabs" else "Show as one page",
                            )
                        }
                    },
                    scrollBehavior = scrollBehavior,
                )
            },
            floatingActionButton = {
                if (!split) {
                    val page = state.currentPage
                    val visible = when (page) {
                        0 -> novelItems.isNotEmpty()
                        1 -> mangaDownloadList.isNotEmpty()
                        else -> animeDownloadList.isNotEmpty()
                    }
                    val running = when (page) {
                        0 -> novelRunning
                        1 -> mangaIsRunning
                        else -> animeIsRunning
                    }
                    AnimatedVisibility(visible = visible, enter = fadeIn(), exit = fadeOut()) {
                        ExtendedFloatingActionButton(
                            text = { Text(if (running) "Pause" else "Resume") },
                            icon = { Icon(if (running) Icons.Outlined.Pause else Icons.Filled.PlayArrow, contentDescription = null) },
                            onClick = {
                                when (page) {
                                    0 -> if (running) novelDownloads.pause() else novelDownloads.resume()
                                    1 -> if (running) mangaScreenModel.pauseDownloads() else mangaScreenModel.startDownloads()
                                    else -> if (running) animeScreenModel.pauseDownloads() else animeScreenModel.startDownloads()
                                }
                            },
                        )
                    }
                }
            },
        ) { contentPadding ->
            Column(
                modifier = Modifier.padding(
                    top = contentPadding.calculateTopPadding(),
                    start = contentPadding.calculateStartPadding(LocalLayoutDirection.current),
                    end = contentPadding.calculateEndPadding(LocalLayoutDirection.current),
                ),
            ) {
                val bottom = PaddingValues(bottom = contentPadding.calculateBottomPadding())
                if (split) {
                    // Three equal sections that stay put however long each queue gets.
                    // The expand button on a header gives that section the whole page.
                    var expanded by rememberSaveable { mutableStateOf<String?>(null) }
                    fun sectionModifier(title: String) =
                        if (expanded == null || expanded == title) Modifier.weight(1f) else Modifier
                    fun toggle(title: String) { expanded = if (expanded == title) null else title }
                    DownloadSection(
                        title = "Novels",
                        expanded = expanded == "Novels",
                        collapsed = expanded != null && expanded != "Novels",
                        onToggleExpand = { toggle("Novels") },
                        count = novelItems.size,
                        running = novelRunning,
                        onPauseResume = { if (novelRunning) novelDownloads.pause() else novelDownloads.resume() },
                        onCancelAll = novelDownloads::cancelAll,
                        onRetry = novelDownloads::retryFailed,
                        modifier = sectionModifier("Novels"),
                    ) {
                        NovelDownloadQueue(novelItems, novelDownloads)
                    }
                    HorizontalDivider()
                    DownloadSection(
                        title = "Manga",
                        expanded = expanded == "Manga",
                        collapsed = expanded != null && expanded != "Manga",
                        onToggleExpand = { toggle("Manga") },
                        count = mangaDownloadCount,
                        running = mangaIsRunning,
                        onPauseResume = { if (mangaIsRunning) mangaScreenModel.pauseDownloads() else mangaScreenModel.startDownloads() },
                        onCancelAll = mangaScreenModel::clearQueue,
                        modifier = sectionModifier("Manga"),
                    ) {
                        if (mangaDownloadList.isEmpty()) {
                            EmptySection("No manga downloads")
                        } else {
                            mangaDownloadTab(nestedScrollConnection).content(PaddingValues(), snackbarHostState)
                        }
                    }
                    HorizontalDivider()
                    DownloadSection(
                        title = "Anime",
                        expanded = expanded == "Anime",
                        collapsed = expanded != null && expanded != "Anime",
                        onToggleExpand = { toggle("Anime") },
                        count = animeDownloadCount,
                        running = animeIsRunning,
                        onPauseResume = { if (animeIsRunning) animeScreenModel.pauseDownloads() else animeScreenModel.startDownloads() },
                        onCancelAll = animeScreenModel::clearQueue,
                        modifier = sectionModifier("Anime").padding(bottom),
                    ) {
                        if (animeDownloadList.isEmpty()) {
                            EmptySection("No anime downloads")
                        } else {
                            animeDownloadTab(nestedScrollConnection).content(PaddingValues(), snackbarHostState)
                        }
                    }
                } else {
                    PrimaryTabRow(
                        selectedTabIndex = state.currentPage,
                        modifier = Modifier.zIndex(1f),
                    ) {
                        listOf("Novels" to novelItems.size, "Manga" to mangaDownloadCount, "Anime" to animeDownloadCount)
                            .forEachIndexed { index, (label, count) ->
                                Tab(
                                    selected = state.currentPage == index,
                                    onClick = { scope.launch { state.animateScrollToPage(index) } },
                                    text = { TabText(text = label, badgeCount = count) },
                                    unselectedContentColor = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                    }
                    HorizontalPager(
                        modifier = Modifier.fillMaxSize(),
                        state = state,
                        verticalAlignment = Alignment.Top,
                        pageNestedScrollConnection = nestedScrollConnection,
                    ) { page ->
                        when (page) {
                            0 -> NovelDownloadQueue(novelItems, novelDownloads, bottom)
                            1 -> mangaDownloadTab(nestedScrollConnection).content(bottom, snackbarHostState)
                            else -> animeDownloadTab(nestedScrollConnection).content(bottom, snackbarHostState)
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun DownloadSection(
        title: String,
        expanded: Boolean,
        collapsed: Boolean,
        onToggleExpand: () -> Unit,
        count: Int,
        running: Boolean,
        onPauseResume: () -> Unit,
        onCancelAll: () -> Unit,
        modifier: Modifier = Modifier,
        onRetry: (() -> Unit)? = null,
        content: @Composable () -> Unit,
    ) {
        Column(modifier.fillMaxWidth()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(start = 16.dp, end = 4.dp),
            ) {
                Text(
                    text = if (count > 0) "$title ($count)" else title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f),
                )
                if (count > 0) {
                    onRetry?.let {
                        IconButton(onClick = it) { Icon(Icons.Outlined.Refresh, contentDescription = "Retry failed") }
                    }
                    IconButton(onClick = onPauseResume) {
                        Icon(
                            if (running) Icons.Outlined.Pause else Icons.Filled.PlayArrow,
                            contentDescription = if (running) "Pause" else "Resume",
                        )
                    }
                    IconButton(onClick = onCancelAll) { Icon(Icons.Outlined.ClearAll, contentDescription = "Cancel all") }
                }
                IconButton(onClick = onToggleExpand) {
                    Icon(
                        imageVector = if (expanded) Icons.Outlined.CloseFullscreen else Icons.Outlined.OpenInFull,
                        contentDescription = if (expanded) "Show all sections" else "Expand $title",
                    )
                }
            }
            // A collapsed section keeps just its header, so its count stays visible.
            if (!collapsed) Box(Modifier.weight(1f).fillMaxWidth()) { content() }
        }
    }

    @Composable
    private fun AnimeActions(
        animeScreenModel: AnimeDownloadQueueScreenModel,
        animeDownloadList: List<AnimeDownloadHeaderItem>,
    ) {
        if (animeDownloadList.isNotEmpty()) {
            var sortExpanded by remember { mutableStateOf(false) }
            val onDismissRequest = { sortExpanded = false }
            DropdownMenu(
                expanded = sortExpanded,
                onDismissRequest = onDismissRequest,
            ) {
                NestedMenuItem(
                    text = { Text(text = stringResource(MR.strings.action_order_by_upload_date)) },
                    children = { closeMenu ->
                        DropdownMenuItem(
                            text = { Text(text = stringResource(MR.strings.action_newest)) },
                            onClick = {
                                animeScreenModel.reorderQueue(
                                    { it.download.episode.dateUpload },
                                    true,
                                )
                                closeMenu()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(text = stringResource(MR.strings.action_oldest)) },
                            onClick = {
                                animeScreenModel.reorderQueue(
                                    { it.download.episode.dateUpload },
                                    false,
                                )
                                closeMenu()
                            },
                        )
                    },
                )
                NestedMenuItem(
                    text = {
                        Text(
                            text = stringResource(AYMR.strings.action_order_by_episode_number),
                        )
                    },
                    children = { closeMenu ->
                        DropdownMenuItem(
                            text = { Text(text = stringResource(MR.strings.action_asc)) },
                            onClick = {
                                animeScreenModel.reorderQueue(
                                    { it.download.episode.episodeNumber },
                                    false,
                                )
                                closeMenu()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(text = stringResource(MR.strings.action_desc)) },
                            onClick = {
                                animeScreenModel.reorderQueue(
                                    { it.download.episode.episodeNumber },
                                    true,
                                )
                                closeMenu()
                            },
                        )
                    },
                )
            }

            AppBarActions(
                persistentListOf(
                    AppBar.Action(
                        title = stringResource(MR.strings.action_sort),
                        icon = Icons.AutoMirrored.Outlined.Sort,
                        onClick = { sortExpanded = true },
                    ),
                    AppBar.OverflowAction(
                        title = stringResource(MR.strings.action_cancel_all),
                        onClick = { animeScreenModel.clearQueue() },
                    ),
                ),
            )
        }
    }

    @Composable
    private fun MangaActions(
        mangaScreenModel: MangaDownloadQueueScreenModel,
        mangaDownloadList: List<MangaDownloadHeaderItem>,
    ) {
        if (mangaDownloadList.isNotEmpty()) {
            var sortExpanded by remember { mutableStateOf(false) }
            val onDismissRequest = { sortExpanded = false }
            DropdownMenu(
                expanded = sortExpanded,
                onDismissRequest = onDismissRequest,
            ) {
                NestedMenuItem(
                    text = { Text(text = stringResource(MR.strings.action_order_by_upload_date)) },
                    children = { closeMenu ->
                        DropdownMenuItem(
                            text = { Text(text = stringResource(MR.strings.action_newest)) },
                            onClick = {
                                mangaScreenModel.reorderQueue(
                                    { it.download.chapter.dateUpload },
                                    true,
                                )
                                closeMenu()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(text = stringResource(MR.strings.action_oldest)) },
                            onClick = {
                                mangaScreenModel.reorderQueue(
                                    { it.download.chapter.dateUpload },
                                    false,
                                )
                                closeMenu()
                            },
                        )
                    },
                )
                NestedMenuItem(
                    text = {
                        Text(
                            text = stringResource(MR.strings.action_order_by_chapter_number),
                        )
                    },
                    children = { closeMenu ->
                        DropdownMenuItem(
                            text = { Text(text = stringResource(MR.strings.action_asc)) },
                            onClick = {
                                mangaScreenModel.reorderQueue(
                                    { it.download.chapter.chapterNumber },
                                    false,
                                )
                                closeMenu()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(text = stringResource(MR.strings.action_desc)) },
                            onClick = {
                                mangaScreenModel.reorderQueue(
                                    { it.download.chapter.chapterNumber },
                                    true,
                                )
                                closeMenu()
                            },
                        )
                    },
                )
            }

            AppBarActions(
                persistentListOf(
                    AppBar.Action(
                        title = stringResource(MR.strings.action_sort),
                        icon = Icons.AutoMirrored.Outlined.Sort,
                        onClick = { sortExpanded = true },
                    ),
                    AppBar.OverflowAction(
                        title = stringResource(MR.strings.action_cancel_all),
                        onClick = { mangaScreenModel.clearQueue() },
                    ),
                ),
            )
        }
    }
}
