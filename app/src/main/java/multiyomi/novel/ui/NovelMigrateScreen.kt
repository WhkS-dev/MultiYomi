package multiyomi.novel.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cafe.adriel.voyager.core.model.StateScreenModel
import cafe.adriel.voyager.core.model.rememberScreenModel
import cafe.adriel.voyager.core.model.screenModelScope
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import datanovel.Novel_plugins
import datanovel.Novels
import eu.kanade.presentation.util.Screen
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import multiyomi.novel.NovelMigrationOptions
import multiyomi.novel.NovelMigrator
import multiyomi.novel.data.NovelDatabase
import multiyomi.novel.source.NovelItem
import tachiyomi.presentation.core.components.material.Scaffold
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

/** Migrate one or many library novels from [sourceId] to another plugin. */
class NovelMigrateScreen(private val sourceId: String, private val sourceName: String) : Screen() {

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val screenModel = rememberScreenModel { NovelMigrateScreenModel(sourceId) }
        val state by screenModel.state.collectAsState()
        var changing by remember { mutableStateOf<MigrationItem?>(null) }

        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text(if (state.step == MigrateStep.Select) "Migrate from $sourceName" else "Review matches") },
                    navigationIcon = {
                        IconButton(onClick = { if (state.step == MigrateStep.Review) screenModel.backToSelect() else navigator.pop() }) {
                            Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
                        }
                    },
                    actions = {
                        if (state.step == MigrateStep.Select) {
                            IconButton(onClick = screenModel::toggleAll) {
                                Icon(Icons.Outlined.SelectAll, contentDescription = "Select all")
                            }
                        }
                    },
                )
            },
            bottomBar = {
                Column(Modifier.padding(16.dp)) {
                    when (state.step) {
                        MigrateStep.Select -> Button(
                            onClick = screenModel::findMatches,
                            enabled = state.selected.isNotEmpty() && state.target != null,
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text("Find matches for ${state.selected.size}") }
                        MigrateStep.Review -> Button(
                            onClick = screenModel::migrate,
                            enabled = state.items.any { it.include && it.chosen != null } && !state.searching,
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text("Migrate ${state.items.count { it.include && it.chosen != null }}") }
                        MigrateStep.Running, MigrateStep.Done -> Unit
                    }
                }
            },
        ) { contentPadding ->
            when (state.step) {
                MigrateStep.Select -> SelectStep(state, contentPadding, screenModel)
                MigrateStep.Review -> ReviewStep(state, contentPadding, screenModel, onChange = { changing = it })
                MigrateStep.Running, MigrateStep.Done -> RunningStep(state, contentPadding, onClose = navigator::pop)
            }
        }

        changing?.let { item ->
            ChangeMatchDialog(
                item = item,
                onSearch = { screenModel.searchAgain(item.novel._id, it) },
                onPick = { screenModel.choose(item.novel._id, it); changing = null },
                onDismiss = { changing = null },
                current = state.items.firstOrNull { it.novel._id == item.novel._id } ?: item,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SelectStep(state: NovelMigrateState, contentPadding: PaddingValues, model: NovelMigrateScreenModel) {
    LazyColumn(contentPadding = contentPadding) {
        item {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Migrate to", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                if (state.targets.isEmpty()) {
                    Text("Install another novel plugin first.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    state.targets.forEach { plugin ->
                        FilterChip(
                            selected = state.target?.id == plugin.id,
                            onClick = { model.setTarget(plugin) },
                            label = { Text("${plugin.name} (${plugin.lang})") },
                        )
                    }
                }
                OptionSwitch("Copy read progress, bookmarks and history", state.options.copyProgress) {
                    model.setOptions(state.options.copy(copyProgress = it))
                }
                OptionSwitch("Copy categories", state.options.copyCategories) {
                    model.setOptions(state.options.copy(copyCategories = it))
                }
                OptionSwitch("Remove the old entry from the library", state.options.removeOld) {
                    model.setOptions(state.options.copy(removeOld = it))
                }
            }
            HorizontalDivider()
        }
        items(state.novels, key = { it._id }) { novel ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { model.toggle(novel._id) }
                    .padding(horizontal = 8.dp),
            ) {
                Checkbox(checked = novel._id in state.selected, onCheckedChange = { model.toggle(novel._id) })
                Text(novel.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun ReviewStep(
    state: NovelMigrateState,
    contentPadding: PaddingValues,
    model: NovelMigrateScreenModel,
    onChange: (MigrationItem) -> Unit,
) {
    LazyColumn(contentPadding = contentPadding) {
        if (state.searching) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
        items(state.items, key = { it.novel._id }) { item ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 4.dp),
            ) {
                Checkbox(checked = item.include, onCheckedChange = { model.setInclude(item.novel._id, it) })
                Column(Modifier.weight(1f)) {
                    Text(item.novel.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowForward, contentDescription = null, modifier = Modifier.padding(end = 4.dp))
                        Text(
                            text = when {
                                item.searching -> "Searching…"
                                item.error != null -> item.error
                                item.chosen != null -> item.chosen.name
                                else -> "No match found"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (item.chosen == null && !item.searching) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                TextButton(onClick = { onChange(item) }, enabled = !item.searching) { Text("Change") }
            }
        }
    }
}

@Composable
private fun RunningStep(state: NovelMigrateState, contentPadding: PaddingValues, onClose: () -> Unit) {
    Box(
        Modifier
            .fillMaxSize()
            .padding(contentPadding)
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (state.step == MigrateStep.Running) {
                CircularProgressIndicator()
                Text("Migrating ${state.done} of ${state.total}…")
            } else {
                Text("Migrated ${state.total - state.failures.size} of ${state.total}", style = MaterialTheme.typography.titleMedium)
                state.failures.forEach { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                Button(onClick = onClose) { Text("Done") }
            }
        }
    }
}

@Composable
private fun ChangeMatchDialog(
    item: MigrationItem,
    current: MigrationItem,
    onSearch: (String) -> Unit,
    onPick: (NovelItem?) -> Unit,
    onDismiss: () -> Unit,
) {
    var query by remember { mutableStateOf(item.novel.title) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Pick a match") },
        text = {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(value = query, onValueChange = { query = it }, singleLine = true, modifier = Modifier.weight(1f))
                    TextButton(onClick = { onSearch(query) }) { Text("Search") }
                }
                if (current.searching) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp))
                LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    items(current.candidates, key = { it.path }) { candidate ->
                        Text(
                            text = candidate.name,
                            fontWeight = if (candidate.path == current.chosen?.path) androidx.compose.ui.text.font.FontWeight.Bold else null,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onPick(candidate) }
                                .padding(vertical = 10.dp),
                        )
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onPick(null) }) { Text("Skip this one") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun OptionSwitch(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { onChange(!checked) }) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(8.dp))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

enum class MigrateStep { Select, Review, Running, Done }

@Immutable
data class MigrationItem(
    val novel: Novels,
    val candidates: List<NovelItem> = emptyList(),
    val chosen: NovelItem? = null,
    val include: Boolean = true,
    val searching: Boolean = true,
    val error: String? = null,
)

@Immutable
data class NovelMigrateState(
    val novels: List<Novels> = emptyList(),
    val selected: Set<Long> = emptySet(),
    val targets: List<Novel_plugins> = emptyList(),
    val target: Novel_plugins? = null,
    val options: NovelMigrationOptions = NovelMigrationOptions(),
    val step: MigrateStep = MigrateStep.Select,
    val items: List<MigrationItem> = emptyList(),
    val done: Int = 0,
    val total: Int = 0,
    val failures: List<String> = emptyList(),
) {
    val searching: Boolean get() = items.any { it.searching }
}

class NovelMigrateScreenModel(
    private val sourceId: String,
    private val database: NovelDatabase = Injekt.get(),
    private val migrator: NovelMigrator = Injekt.get(),
) : StateScreenModel<NovelMigrateState>(NovelMigrateState()) {

    init {
        screenModelScope.launch(Dispatchers.IO) {
            val novels = database.novelsQueries.getFavoritesBySource(sourceId).executeAsList().sortedBy { it.title.lowercase() }
            val targets = database.novel_pluginsQueries.getPlugins().executeAsList().filter { it.enabled && it.id != sourceId }
            mutableState.update {
                it.copy(novels = novels, selected = novels.mapTo(HashSet()) { n -> n._id }, targets = targets, target = targets.singleOrNull())
            }
        }
    }

    fun toggle(id: Long) = mutableState.update { it.copy(selected = if (id in it.selected) it.selected - id else it.selected + id) }
    fun toggleAll() = mutableState.update {
        it.copy(selected = if (it.selected.size == it.novels.size) emptySet() else it.novels.mapTo(HashSet()) { n -> n._id })
    }
    fun setTarget(plugin: Novel_plugins) = mutableState.update { it.copy(target = plugin) }
    fun setOptions(options: NovelMigrationOptions) = mutableState.update { it.copy(options = options) }
    fun setInclude(id: Long, include: Boolean) = updateItem(id) { it.copy(include = include) }
    fun backToSelect() = mutableState.update { it.copy(step = MigrateStep.Select, items = emptyList()) }

    fun choose(id: Long, item: NovelItem?) = updateItem(id) { it.copy(chosen = item, include = item != null) }

    fun findMatches() {
        val target = state.value.target ?: return
        val novels = state.value.novels.filter { it._id in state.value.selected }
        mutableState.update { it.copy(step = MigrateStep.Review, items = novels.map { n -> MigrationItem(n) }) }
        val permits = Semaphore(3)
        screenModelScope.launch {
            novels.map { novel ->
                async { permits.withPermit { runSearch(novel._id, target.id, novel.title, autoPick = true) } }
            }.awaitAll()
        }
    }

    fun searchAgain(id: Long, query: String) {
        val target = state.value.target ?: return
        screenModelScope.launch { runSearch(id, target.id, query, autoPick = false) }
    }

    private suspend fun runSearch(id: Long, target: String, query: String, autoPick: Boolean) {
        updateItem(id) { it.copy(searching = true, error = null) }
        try {
            val results = migrator.search(target, query)
            updateItem(id) { item ->
                item.copy(
                    candidates = results,
                    chosen = if (autoPick) migrator.bestMatch(item.novel.title, results) else item.chosen,
                    searching = false,
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            updateItem(id) { it.copy(searching = false, error = e.message ?: e.toString()) }
        }
    }

    fun migrate() {
        val target = state.value.target ?: return
        val todo = state.value.items.filter { it.include && it.chosen != null }
        mutableState.update { it.copy(step = MigrateStep.Running, done = 0, total = todo.size, failures = emptyList()) }
        screenModelScope.launch {
            todo.forEach { item ->
                try {
                    migrator.migrate(item.novel, target.id, item.chosen!!, state.value.options)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    mutableState.update { it.copy(failures = it.failures + "${item.novel.title}: ${e.message ?: e}") }
                }
                mutableState.update { it.copy(done = it.done + 1) }
            }
            mutableState.update { it.copy(step = MigrateStep.Done) }
        }
    }

    private fun updateItem(id: Long, block: (MigrationItem) -> MigrationItem) = mutableState.update { state ->
        state.copy(items = state.items.map { if (it.novel._id == id) block(it) else it })
    }
}
