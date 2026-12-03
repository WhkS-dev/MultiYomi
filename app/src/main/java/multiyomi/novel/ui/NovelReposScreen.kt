package multiyomi.novel.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import cafe.adriel.voyager.core.model.StateScreenModel
import cafe.adriel.voyager.core.model.rememberScreenModel
import cafe.adriel.voyager.core.model.screenModelScope
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import datanovel.Novel_repos
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.util.Screen
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import multiyomi.novel.NovelPluginManager
import tachiyomi.core.common.util.lang.launchIO
import tachiyomi.core.common.util.lang.withUIContext
import tachiyomi.presentation.core.components.material.Scaffold
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

/** Lists the user's novel plugin repositories and lets them add or remove one. */
class NovelReposScreen : Screen() {

    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val screenModel = rememberScreenModel { NovelReposScreenModel() }
        val state by screenModel.state.collectAsState()
        val snackbarHostState = remember { SnackbarHostState() }
        var showAddDialog by remember { mutableStateOf(false) }

        LaunchedEffect(screenModel) {
            screenModel.events.collect { snackbarHostState.showSnackbar(it) }
        }

        Scaffold(
            topBar = { scrollBehavior ->
                AppBar(
                    title = "Novel repositories",
                    navigateUp = navigator::pop,
                    scrollBehavior = scrollBehavior,
                )
            },
            snackbarHost = { SnackbarHost(snackbarHostState) },
            floatingActionButton = {
                ExtendedFloatingActionButton(
                    text = { Text("Add") },
                    icon = { Icon(Icons.Outlined.Add, contentDescription = null) },
                    onClick = { showAddDialog = true },
                )
            },
        ) { contentPadding ->
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = contentPadding,
            ) {
                if (state.repos.none { it.url == NovelPluginManager.LNREADER_REPO }) {
                    item(key = "official") {
                        ListItem(
                            headlineContent = { Text("LNReader official repository") },
                            supportingContent = { Text("Not added yet") },
                            trailingContent = {
                                TextButton(
                                    onClick = { screenModel.add(NovelPluginManager.LNREADER_REPO) },
                                    enabled = !state.isAdding,
                                ) { Text("Add") }
                            },
                        )
                    }
                }
                items(state.repos, key = { it.url }) { repo ->
                    ListItem(
                        headlineContent = { Text(repo.name) },
                        supportingContent = { Text(repo.url, style = MaterialTheme.typography.bodySmall) },
                        trailingContent = {
                            IconButton(onClick = { screenModel.remove(repo.url) }) {
                                Icon(Icons.Outlined.Delete, contentDescription = "Remove")
                            }
                        },
                    )
                }
                if (state.repos.isEmpty()) {
                    item(key = "hint") {
                        Text(
                            text = "A repository is the URL of a plugins.min.json file in LNReader format.",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(16.dp),
                        )
                    }
                }
            }
        }

        if (showAddDialog) {
            AddRepoDialog(
                isAdding = state.isAdding,
                onDismiss = { showAddDialog = false },
                onAdd = { url ->
                    screenModel.add(url) { showAddDialog = false }
                },
            )
        }
    }
}

@Composable
private fun AddRepoDialog(
    isAdding: Boolean,
    onDismiss: () -> Unit,
    onAdd: (String) -> Unit,
) {
    var url by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add repository") },
        text = {
            Column {
                Text(
                    text = "URL of an LNReader plugins.min.json file",
                    style = MaterialTheme.typography.bodySmall,
                )
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    singleLine = true,
                    placeholder = { Text("https://…/plugins.min.json") },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onAdd(url) }, enabled = url.isNotBlank() && !isAdding) {
                Text(if (isAdding) "Checking…" else "Add")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

@Immutable
data class NovelReposState(
    val repos: List<Novel_repos> = emptyList(),
    val isAdding: Boolean = false,
)

class NovelReposScreenModel(
    private val manager: NovelPluginManager = Injekt.get(),
) : StateScreenModel<NovelReposState>(NovelReposState()) {

    private val messages = Channel<String>(Channel.UNLIMITED)
    val events = messages.receiveAsFlow()

    init {
        screenModelScope.launch {
            manager.repos.collectLatest { repos -> mutableState.update { it.copy(repos = repos) } }
        }
    }

    fun add(url: String, onAdded: () -> Unit = {}) {
        if (state.value.isAdding) return
        mutableState.update { it.copy(isAdding = true) }
        screenModelScope.launchIO {
            runCatching { manager.addRepo(url) }
                .onSuccess { count ->
                    messages.send("Repository added ($count plugins)")
                    withUIContext { onAdded() }
                }
                .onFailure { e -> messages.send("Couldn't add repository: ${e.message}") }
            mutableState.update { it.copy(isAdding = false) }
        }
    }

    fun remove(url: String) {
        screenModelScope.launchIO { manager.removeRepo(url) }
    }
}
