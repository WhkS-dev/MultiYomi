package multiyomi.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material3.Badge
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToList
import cafe.adriel.voyager.core.model.rememberScreenModel
import cafe.adriel.voyager.core.screen.Screen
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.components.TabContent
import eu.kanade.tachiyomi.ui.browse.anime.migration.anime.MigrateAnimeScreen
import eu.kanade.tachiyomi.ui.browse.anime.migration.sources.MigrateAnimeSourceScreenModel
import eu.kanade.tachiyomi.ui.browse.manga.migration.manga.MigrateMangaScreen
import eu.kanade.tachiyomi.ui.browse.manga.migration.sources.MigrateMangaSourceScreenModel
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import multiyomi.novel.data.NovelDatabase
import multiyomi.novel.ui.NovelMigrateScreen
import tachiyomi.core.common.preference.PreferenceStore
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.util.collectAsState as collectPrefAsState
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

private enum class MediaType(val label: String) { Novel("Novels"), Manga("Manga"), Anime("Anime") }

private data class MigrateRow(val key: String, val name: String, val lang: String, val count: Long, val open: () -> cafe.adriel.voyager.core.screen.Screen)

/** One Migrate tab for novels, manga and anime; the chips pick which types are listed. */
@Composable
fun Screen.migrateTab(): TabContent {
    val uriHandler = LocalUriHandler.current
    val navigator = LocalNavigator.currentOrThrow
    val mangaModel = rememberScreenModel { MigrateMangaSourceScreenModel() }
    val animeModel = rememberScreenModel { MigrateAnimeSourceScreenModel() }
    val mangaState by mangaModel.state.collectAsState()
    val animeState by animeModel.state.collectAsState()

    val database = remember { Injekt.get<NovelDatabase>() }
    val novelRows by remember {
        combine(
            database.novelsQueries.getFavoriteSourceCounts().asFlow().mapToList(Dispatchers.IO),
            database.novel_pluginsQueries.getPlugins().asFlow().mapToList(Dispatchers.IO),
        ) { counts, plugins ->
            val byId = plugins.associateBy { it.id }
            counts.map { row ->
                val plugin = byId[row.source]
                MigrateRow(
                    key = "novel:${row.source}",
                    name = plugin?.name ?: "${row.source} (not installed)",
                    lang = plugin?.lang.orEmpty(),
                    count = row.count,
                    open = { NovelMigrateScreen(row.source, plugin?.name ?: row.source) },
                )
            }.sortedBy { it.name.lowercase() }
        }
    }.collectAsState(initial = emptyList())

    val typesPref = remember {
        Injekt.get<PreferenceStore>().getStringSet("multiyomi_migrate_types", MediaType.entries.map { it.name }.toSet())
    }
    val types by typesPref.collectPrefAsState()

    return TabContent(
        titleRes = MR.strings.label_migration,
        actions = persistentListOf(
            AppBar.Action(
                title = stringResource(MR.strings.migration_help_guide),
                icon = Icons.AutoMirrored.Outlined.HelpOutline,
                onClick = { uriHandler.openUri("https://aniyomi.org/help/guides/source-migration/") },
            ),
        ),
        content = { contentPadding, _ ->
            val sections = buildList {
                if (MediaType.Novel.name in types) add(MediaType.Novel to novelRows)
                if (MediaType.Manga.name in types) {
                    add(
                        MediaType.Manga to mangaState.items.map { (source, count) ->
                            MigrateRow("manga:${source.id}", source.name, source.lang, count) { MigrateMangaScreen(source.id) }
                        },
                    )
                }
                if (MediaType.Anime.name in types) {
                    add(
                        MediaType.Anime to animeState.items.map { (source, count) ->
                            MigrateRow("anime:${source.id}", source.name, source.lang, count) { MigrateAnimeScreen(source.id) }
                        },
                    )
                }
            }
            LazyColumn(contentPadding = contentPadding) {
                item(key = "chips") {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    ) {
                        MediaType.entries.forEach { type ->
                            FilterChip(
                                selected = type.name in types,
                                onClick = {
                                    val next = if (type.name in types) types - type.name else types + type.name
                                    // Keep at least one type selected.
                                    if (next.isNotEmpty()) typesPref.set(next)
                                },
                                label = { Text(type.label) },
                            )
                        }
                    }
                }
                sections.forEach { (type, rows) ->
                    item(key = "header:${type.name}") {
                        Text(
                            text = type.label,
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 4.dp),
                        )
                    }
                    if (rows.isEmpty()) {
                        item(key = "empty:${type.name}") {
                            Text(
                                text = "Nothing in your ${type.label.lowercase()} library to migrate",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                            )
                        }
                    }
                    items(rows, key = { it.key }) { row ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { navigator.push(row.open()) }
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(row.name, style = MaterialTheme.typography.bodyMedium)
                                if (row.lang.isNotBlank()) {
                                    Text(row.lang, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            Badge { Text("${row.count}") }
                        }
                    }
                }
            }
        },
    )
}
