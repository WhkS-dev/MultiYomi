package multiyomi.novel.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.unit.dp
import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToList
import cafe.adriel.voyager.core.model.ScreenModel
import cafe.adriel.voyager.core.model.rememberScreenModel
import cafe.adriel.voyager.core.model.screenModelScope
import cafe.adriel.voyager.core.screen.Screen
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import datanovel.GetRecentUpdates
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.components.TabContent
import eu.kanade.presentation.util.relativeTimeSpanString
import eu.kanade.tachiyomi.ui.home.HomeScreen
import eu.kanade.tachiyomi.ui.webview.WebViewScreen
import eu.kanade.tachiyomi.util.system.toast
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import multiyomi.novel.NovelLibraryUpdater
import multiyomi.novel.NovelPluginManager
import multiyomi.novel.data.NovelDatabase
import multiyomi.ui.groupUpdatesByTitle
import multiyomi.ui.groupedUpdatesItems
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.components.FastScrollLazyColumn
import tachiyomi.presentation.core.components.material.PullRefresh
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.screens.EmptyScreen
import tachiyomi.presentation.core.screens.LoadingScreen
import tachiyomi.presentation.core.util.collectAsState as collectPreferenceAsState
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

/** Updates → Novels: one row per novel with new chapters, like the other update tabs in title mode. */
@Composable
fun Screen.novelUpdatesTab(fromMore: Boolean): TabContent {
    val navigator = LocalNavigator.currentOrThrow
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val screenModel = rememberScreenModel { NovelUpdatesScreenModel() }
    val updates by screenModel.updates.collectAsState()
    val running by NovelLibraryUpdater.running.collectAsState()
    val lastChecked by NovelLibraryUpdater.lastChecked().collectPreferenceAsState()

    val navigateUp: (() -> Unit)? = if (fromMore) {
        {
            if (navigator.lastItem == HomeScreen) {
                scope.launch { HomeScreen.openTab(HomeScreen.Tab.AnimeLib()) }
            } else {
                navigator.pop()
            }
        }
    } else {
        null
    }

    return TabContent(
        titleRes = MR.strings.label_novels,
        actions = persistentListOf(
            AppBar.Action(
                title = stringResource(MR.strings.action_update_library),
                icon = Icons.Outlined.Refresh,
                onClick = { if (!NovelLibraryUpdater.start(context)) context.toast(MR.strings.update_already_running) },
            ),
        ),
        content = { contentPadding, snackbarHostState ->
            LaunchedEffect(Unit) {
                NovelLibraryUpdater.messages.collect { snackbarHostState.showSnackbar(it) }
            }
            val list = updates
            when {
                list == null -> LoadingScreen(Modifier.padding(contentPadding))
                list.isEmpty() && !running -> EmptyScreen(
                    message = "No recent novel updates. Tap refresh to check the novels in your library.",
                    modifier = Modifier.padding(contentPadding),
                )
                else -> PullRefresh(
                    refreshing = running,
                    enabled = true,
                    onRefresh = { NovelLibraryUpdater.start(context) },
                    indicatorPadding = contentPadding,
                ) {
                    FastScrollLazyColumn(contentPadding = contentPadding) {
                        if (lastChecked > 0) {
                            item(key = "novelUpdates-lastUpdated") {
                                Box(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                                    Text(
                                        text = stringResource(
                                            MR.strings.updates_last_update_info,
                                            relativeTimeSpanString(lastChecked),
                                        ),
                                        fontStyle = FontStyle.Italic,
                                    )
                                }
                            }
                        }
                        groupedUpdatesItems(
                            keyPrefix = "novelUpdates",
                            uiModels = groupUpdatesByTitle(
                                updates = list,
                                dateFetch = { it.date_fetch },
                                entryId = { it.novelId },
                                title = { it.title },
                                cover = { it.cover_url },
                                consumed = { it.read },
                            ),
                            unit = "chapter",
                            onClick = { group ->
                                val update = list.first { it.novelId == group.entryId }
                                navigator.push(NovelScreen(source = update.source, path = update.novelPath, title = update.title, cover = update.cover_url))
                            },
                        )
                    }
                }
            }
        },
        navigateUp = navigateUp,
    )
}

private class NovelUpdatesScreenModel(
    database: NovelDatabase = Injekt.get(),
    private val manager: NovelPluginManager = Injekt.get(),
) : ScreenModel {

    /** Last three months; null until the first read. */
    val updates: StateFlow<List<GetRecentUpdates>?> = database.novel_chaptersQueries
        .getRecentUpdates(after = System.currentTimeMillis() - THREE_MONTHS)
        .asFlow()
        .mapToList(Dispatchers.IO)
        .stateIn(screenModelScope, SharingStarted.WhileSubscribed(5_000), null)

    suspend fun novelUrl(update: GetRecentUpdates): String =
        manager.get(update.source).resolveUrl(update.novelPath, isNovel = true)

    companion object {
        private const val THREE_MONTHS = 90L * 24 * 60 * 60 * 1000
    }
}
