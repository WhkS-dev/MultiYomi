package multiyomi.novel.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.TravelExplore
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.Arrangement
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import coil3.compose.AsyncImage
import datanovel.Novel_plugins
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.components.TabContent
import eu.kanade.tachiyomi.ui.browse.BrowseTab
import eu.kanade.tachiyomi.util.system.LocaleHelper
import kotlinx.collections.immutable.persistentListOf
import multiyomi.novel.AvailableNovelPlugin
import multiyomi.novel.HealthStatus
import multiyomi.novel.NovelSourceHealth
import multiyomi.novel.SourceHealth
import androidx.compose.material.icons.outlined.FactCheck
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.foundation.background
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import tachiyomi.presentation.core.util.collectAsState as collectPrefAsState
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import multiyomi.ui.ExtensionLanguagesScreen
import tachiyomi.i18n.MR
import tachiyomi.i18n.aniyomi.AYMR
import tachiyomi.presentation.core.components.ListGroupHeader
import tachiyomi.presentation.core.i18n.stringResource

/** Browse → Novel sources: installed, enabled plugins in the shown languages. Tap one to browse it. */
@Composable
fun novelSourcesTab(screenModel: NovelPluginsScreenModel): TabContent {
    val navigator = LocalNavigator.currentOrThrow
    val context = LocalContext.current
    val state by screenModel.state.collectAsState()
    val health = remember { Injekt.get<NovelSourceHealth>() }
    val hidden by health.removed.collectAsState(initial = health.removedNow())
    val results by health.results.collectAsState(initial = health.current())

    return TabContent(
        titleRes = AYMR.strings.label_novel_sources,
        actions = persistentListOf(
            AppBar.Action(
                title = stringResource(MR.strings.action_global_search),
                icon = Icons.Outlined.TravelExplore,
                onClick = { navigator.push(GlobalNovelSearchScreen()) },
            ),
        ),
        content = { contentPadding, _ ->
            val groups = state.sourcesByLanguage
                .map { (lang, plugins) -> lang to plugins.filter { it.id !in hidden } }
                .filter { it.second.isNotEmpty() }
            if (groups.isEmpty()) {
                CenteredMessage(
                    contentPadding = contentPadding,
                    title = if (state.installed.isEmpty()) "No novel plugins installed" else "No plugins to show",
                    body = if (state.installed.isEmpty()) {
                        "Install plugins from the Novel extensions tab."
                    } else {
                        "Your installed plugins are disabled, hidden, or in hidden languages."
                    },
                ) {
                    Button(onClick = { BrowseTab.showNovels(extensions = true) }) { Text("Get plugins") }
                }
            } else {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = contentPadding) {
                groups.forEach { (lang, plugins) ->
                    item(key = "lang-$lang") {
                        ListGroupHeader(text = LocaleHelper.getSourceDisplayName(lang, context))
                    }
                    items(plugins, key = { "source-${it.id}" }) { plugin ->
                        PluginRow(
                            name = plugin.name,
                            subtitle = listOfNotNull(
                                plugin.site.substringAfter("://").trimEnd('/'),
                                results[plugin.id]?.takeIf { !it.status.works }?.status?.label,
                            ).joinToString(" • "),
                            iconUrl = plugin.icon_url,
                            dimmed = results[plugin.id]?.status?.works == false,
                            badge = { HealthBadge(results[plugin.id]) },
                            onClick = { navigator.push(NovelSourceScreen(plugin.id, plugin.name)) },
                        ) {}
                    }
                }
            }
            }
        },
    )
}

/** Browse → Novel extensions: updates, installed plugins and plugins available from the repositories. */
@Composable
fun novelExtensionsTab(screenModel: NovelPluginsScreenModel): TabContent {
    val navigator = LocalNavigator.currentOrThrow
    val state by screenModel.state.collectAsState()
    val health = remember { Injekt.get<NovelSourceHealth>() }

    return TabContent(
        titleRes = AYMR.strings.label_novel_extensions,
        badgeNumber = state.updates.size.takeIf { it > 0 },
        searchEnabled = true,
        searchQuery = state.searchQuery,
        onChangeSearchQuery = screenModel::search,
        actions = persistentListOf(
            AppBar.Action(
                title = "Check installed sources",
                icon = Icons.Outlined.FactCheck,
                onClick = {
                    health.checkAll(state.installed.filter { it.enabled }.map { it.id to it.name })
                },
            ),
            AppBar.Action(
                title = "Refresh",
                icon = Icons.Outlined.Refresh,
                onClick = screenModel::refresh,
            ),
            AppBar.OverflowAction(
                title = stringResource(MR.strings.action_filter),
                onClick = { navigator.push(ExtensionLanguagesScreen()) },
            ),
            AppBar.OverflowAction(
                title = stringResource(MR.strings.label_extension_repos),
                onClick = { navigator.push(NovelReposScreen()) },
            ),
        ),
        content = { contentPadding, snackbarHostState ->
            LaunchedEffect(screenModel) {
                screenModel.events.collect { snackbarHostState.showSnackbar(it) }
            }
            LaunchedEffect(health) {
                health.messages.collect { snackbarHostState.showSnackbar(it) }
            }
            HealthSummaryDialog(health = health, names = state.installed.associate { it.id to it.name })
            NovelExtensionsContent(
                state = state,
                contentPadding = contentPadding,
                onAddLnReaderRepo = screenModel::addLnReaderRepo,
                onOpenRepos = { navigator.push(NovelReposScreen()) },
                onOpenPlugin = { navigator.push(NovelSourceScreen(it.id, it.name)) },
                onInstall = screenModel::install,
                onUpdateAll = screenModel::updateAll,
                onUninstall = screenModel::uninstall,
                onSetEnabled = screenModel::setEnabled,
            )
        },
    )
}

@Composable
private fun NovelExtensionsContent(
    state: NovelPluginsState,
    contentPadding: PaddingValues,
    onAddLnReaderRepo: () -> Unit,
    onOpenRepos: () -> Unit,
    onOpenPlugin: (Novel_plugins) -> Unit,
    onInstall: (AvailableNovelPlugin) -> Unit,
    onUpdateAll: () -> Unit,
    onUninstall: (Novel_plugins) -> Unit,
    onSetEnabled: (Novel_plugins, Boolean) -> Unit,
) {
    val context = LocalContext.current
    if (state.repoCount == 0 && state.installed.isEmpty()) {
        CenteredMessage(
            contentPadding = contentPadding,
            title = "No novel repositories yet",
            body = "Novels come from LNReader plugins. Add a repository to see the plugins it offers.",
        ) {
            Button(onClick = onAddLnReaderRepo) { Text("Add LNReader repository") }
            OutlinedButton(onClick = onOpenRepos, modifier = Modifier.padding(top = 8.dp)) {
                Text("Add another repository")
            }
        }
        return
    }

    val availableById = state.available.associateBy { it.info.id }
    val installed = state.installedMatching
    val available = state.availableByLanguage

    val health = remember { Injekt.get<NovelSourceHealth>() }
    val checkProgress by health.progress.collectAsState()
    Column(Modifier.fillMaxSize()) {
        if (state.isRefreshing) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        checkProgress?.let { progress ->
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                Text(
                    "Checking ${progress.current} (${progress.done + 1} of ${progress.total})…",
                    style = MaterialTheme.typography.bodySmall,
                )
                LinearProgressIndicator(
                    progress = { progress.done / progress.total.toFloat() },
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                )
            }
        }
        LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = contentPadding) {
            if (state.failedRepos.isNotEmpty()) {
                item(key = "failed") {
                    Text(
                        text = state.failedRepos.entries.joinToString("\n") { (url, reason) ->
                            "Couldn't read $url: $reason"
                        },
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
            }

            if (installed.isNotEmpty()) {
                item(key = "installed-header") {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        ListGroupHeader(
                            text = stringResource(MR.strings.ext_installed),
                            modifier = Modifier.weight(1f),
                        )
                        if (state.updates.size > 1) {
                            TextButton(onClick = onUpdateAll, modifier = Modifier.padding(end = 8.dp)) {
                                Text(stringResource(MR.strings.ext_update_all))
                            }
                        }
                    }
                }
                items(installed, key = { "installed-${it.id}" }) { plugin ->
                    val update = availableById[plugin.id]?.takeIf { it.hasUpdate }
                    InstalledPluginItem(
                        plugin = plugin,
                        update = update,
                        isBusy = plugin.id in state.busy,
                        onClick = { onOpenPlugin(plugin) },
                        onUpdate = { update?.let(onInstall) },
                        onUninstall = { onUninstall(plugin) },
                        onSetEnabled = { onSetEnabled(plugin, it) },
                    )
                }
            }

            available.forEach { (lang, plugins) ->
                item(key = "available-lang-$lang") {
                    ListGroupHeader(text = LocaleHelper.getSourceDisplayName(lang, context))
                }
                items(plugins, key = { "available-${it.info.id}" }) { plugin ->
                    AvailablePluginItem(
                        plugin = plugin,
                        isBusy = plugin.info.id in state.busy,
                        onInstall = { onInstall(plugin) },
                    )
                }
            }

            if (available.isEmpty() && !state.isRefreshing && state.repoCount != null) {
                item(key = "available-empty") {
                    Text(
                        text = if (state.searchQuery.isNullOrBlank()) {
                            "Nothing else to install in the shown languages"
                        } else {
                            "No plugin matches"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier
                            .padding(16.dp)
                            .alpha(0.7f),
                    )
                }
            }
        }
    }
}

@Composable
private fun CenteredMessage(
    contentPadding: PaddingValues,
    title: String,
    body: String,
    actions: @Composable () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(contentPadding)
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = Icons.Outlined.Extension,
            contentDescription = null,
            modifier = Modifier
                .size(48.dp)
                .alpha(0.5f),
        )
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(top = 12.dp),
        )
        Text(
            text = body,
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .padding(top = 8.dp, bottom = 16.dp)
                .alpha(0.7f),
        )
        actions()
    }
}

@Composable
private fun InstalledPluginItem(
    plugin: Novel_plugins,
    update: AvailableNovelPlugin?,
    isBusy: Boolean,
    onClick: () -> Unit,
    onUpdate: () -> Unit,
    onUninstall: () -> Unit,
    onSetEnabled: (Boolean) -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }
    val health = remember { Injekt.get<NovelSourceHealth>() }
    val results by health.results.collectAsState(initial = health.current())
    val hidden by health.hiddenPref.collectPrefAsState()
    val testing by health.testing.collectAsState()
    val result = results[plugin.id]
    val isHidden = plugin.id in hidden
    val subtitle = buildString {
        append(plugin.lang)
        append(" • v")
        append(plugin.version)
        if (update != null) append(" → v${update.info.version}")
        if (!plugin.enabled) append(" • disabled")
        if (isHidden) append(" • hidden")
        result?.let { append(" • ${it.describe()}") }
    }
    PluginRow(
        name = plugin.name,
        subtitle = subtitle,
        iconUrl = plugin.icon_url,
        dimmed = !plugin.enabled,
        badge = { HealthBadge(result, testing = plugin.id in testing) },
        onClick = if (plugin.enabled) onClick else null,
    ) {
        when {
            isBusy || plugin.id in testing -> CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
            update != null -> TextButton(onClick = onUpdate) { Text(stringResource(MR.strings.ext_update)) }
        }
        Box {
            IconButton(onClick = { menuOpen = true }, enabled = !isBusy) {
                Icon(Icons.Outlined.MoreVert, contentDescription = "More")
            }
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                DropdownMenuItem(
                    text = { Text("Check now") },
                    enabled = plugin.enabled,
                    onClick = {
                        menuOpen = false
                        health.checkOne(plugin.id)
                    },
                )
                DropdownMenuItem(
                    text = { Text(if (isHidden) "Show in sources" else "Hide from sources") },
                    onClick = {
                        menuOpen = false
                        health.setHidden(plugin.id, !isHidden)
                    },
                )
                if (result?.removedUntil != null && result.removedUntil > System.currentTimeMillis()) {
                    DropdownMenuItem(
                        text = { Text("Bring back now") },
                        onClick = {
                            menuOpen = false
                            health.restore(plugin.id)
                        },
                    )
                }
                result?.let {
                    DropdownMenuItem(text = { Text(it.message, style = MaterialTheme.typography.bodySmall) }, enabled = false, onClick = {})
                }
                DropdownMenuItem(
                    text = { Text(if (plugin.enabled) "Disable" else "Enable") },
                    onClick = {
                        menuOpen = false
                        onSetEnabled(!plugin.enabled)
                    },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(MR.strings.ext_uninstall)) },
                    onClick = {
                        menuOpen = false
                        onUninstall()
                    },
                )
            }
        }
    }
}

@Composable
private fun AvailablePluginItem(
    plugin: AvailableNovelPlugin,
    isBusy: Boolean,
    onInstall: () -> Unit,
) {
    val health = remember { Injekt.get<NovelSourceHealth>() }
    val results by health.results.collectAsState(initial = health.current())
    val testing by health.testing.collectAsState()
    val result = results[plugin.info.id]
    PluginRow(
        name = plugin.info.name,
        subtitle = "${plugin.info.lang} • v${plugin.info.version}" + when {
            plugin.info.id in testing -> " • testing…"
            result != null -> " • ${result.describe()}"
            else -> ""
        },
        iconUrl = plugin.info.iconUrl,
        dimmed = result?.status?.works == false,
        badge = { HealthBadge(result, testing = plugin.info.id in testing) },
        onClick = null,
    ) {
        if (plugin.info.id in testing) {
            CircularProgressIndicator(
                modifier = Modifier
                    .padding(horizontal = 16.dp)
                    .size(24.dp),
                strokeWidth = 2.dp,
            )
        } else if (!isBusy) {
            TextButton(onClick = { health.testAvailable(plugin) }) { Text("Test") }
        }
        if (isBusy) {
            CircularProgressIndicator(
                modifier = Modifier
                    .padding(horizontal = 16.dp)
                    .size(24.dp),
                strokeWidth = 2.dp,
            )
        } else {
            TextButton(onClick = onInstall) { Text(stringResource(MR.strings.ext_install)) }
        }
    }
}

@Composable
private fun PluginRow(
    name: String,
    subtitle: String,
    iconUrl: String?,
    dimmed: Boolean,
    onClick: (() -> Unit)?,
    badge: @Composable () -> Unit = {},
    trailing: @Composable () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
    ) {
        AsyncImage(
            model = iconUrl,
            contentDescription = null,
            placeholder = ColorPainter(Color(0x1F888888)),
            error = ColorPainter(Color(0x1F888888)),
            modifier = Modifier
                .size(40.dp)
                .clip(MaterialTheme.shapes.extraSmall)
                .alpha(if (dimmed) 0.4f else 1f),
        )
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 16.dp)
                .alpha(if (dimmed) 0.6f else 1f),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = name,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                badge()
            }
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.alpha(0.7f),
            )
        }
        trailing()
    }
}


/** Summary after "Check installed sources", with a one-tap way to hide what doesn't work. */
@Composable
private fun HealthSummaryDialog(health: NovelSourceHealth, names: Map<String, String>) {
    val lastRun by health.lastRun.collectAsState()
    val strikes by health.strikesPref.collectPrefAsState()
    val results = lastRun ?: return
    val bad = results.filterValues { !it.status.works }
    AlertDialog(
        onDismissRequest = health::dismissSummary,
        title = { Text("Source check") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                HealthStatus.entries.forEach { status ->
                    val count = results.values.count { it.status == status }
                    if (count > 0) Text("${status.label}: $count")
                }
                bad.forEach { (id, result) ->
                    Text(
                        "${names[id] ?: id}: ${result.message}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = strikes, onCheckedChange = { health.strikesPref.set(it) })
                    Text(
                        "Three strikes: remove a source for 7–28 days after 3 failed checks in a row",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        },
        confirmButton = {
            if (bad.isNotEmpty()) {
                TextButton(onClick = { health.hideNotWorking(results); health.dismissSummary() }) {
                    Text("Hide ${bad.size} not working")
                }
            }
        },
        dismissButton = { TextButton(onClick = health::dismissSummary) { Text("Close") } },
    )
}


/** Green tick for a passed check, red cross for a failed one, nothing if never checked. */
@Composable
private fun HealthBadge(result: SourceHealth?, testing: Boolean = false) {
    if (testing || result == null) return
    val passed = result.status.works
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .padding(start = 6.dp)
            .size(16.dp)
            .clip(androidx.compose.foundation.shape.CircleShape)
            .background(if (passed) Color(0xFF2E7D32) else Color(0xFFC62828)),
    ) {
        Icon(
            imageVector = if (passed) Icons.Outlined.Check else Icons.Outlined.Close,
            contentDescription = if (passed) "Check passed" else "Check failed",
            tint = Color.White,
            modifier = Modifier.size(11.dp),
        )
    }
}

private fun SourceHealth.describe(): String {
    val now = System.currentTimeMillis()
    return when {
        status.works -> status.label
        removedUntil != null && removedUntil > now ->
            "removed for ${NovelSourceHealth.daysLeft(removedUntil)} more days"
        failStreak > 0 -> "${status.label}, strike $failStreak of 3"
        else -> status.label
    }
}
