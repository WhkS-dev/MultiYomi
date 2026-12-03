package multiyomi.novel.ui

import androidx.compose.runtime.Immutable
import cafe.adriel.voyager.core.model.StateScreenModel
import cafe.adriel.voyager.core.model.screenModelScope
import datanovel.Novel_plugins
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.util.system.LocaleHelper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import multiyomi.novel.AvailableNovelPlugin
import multiyomi.novel.NovelLanguages
import multiyomi.novel.NovelPluginManager
import tachiyomi.core.common.util.lang.launchIO
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

@Immutable
data class NovelPluginsState(
    val installed: List<Novel_plugins> = emptyList(),
    val available: List<AvailableNovelPlugin> = emptyList(),
    val repoCount: Int? = null,
    val failedRepos: Map<String, String> = emptyMap(),
    val isRefreshing: Boolean = false,
    /** Plugin ids with an install, update or uninstall in progress. */
    val busy: Set<String> = emptySet(),
    /** Toolbar search on the extensions tab; null when closed. */
    val searchQuery: String? = null,
    /** Language codes the user wants to see (shared with anime and manga extensions). */
    val enabledLanguages: Set<String> = emptySet(),
) {
    val updates: List<AvailableNovelPlugin> get() = available.filter { it.hasUpdate }

    /** Sources tab: enabled plugins in shown languages, grouped by language code (English, Multi, others). */
    val sourcesByLanguage: Map<String, List<Novel_plugins>>
        get() = installed
            .filter { it.enabled && NovelLanguages.code(it.lang) in enabledLanguages }
            .groupBy { NovelLanguages.code(it.lang) }
            .toSortedMap(LocaleHelper.comparator)

    /** Extensions tab: everything installed (any language), matching the search. */
    val installedMatching: List<Novel_plugins>
        get() = installed.filter { matches(it.name, it.lang) }

    /** Extensions tab: installable plugins in shown languages, grouped by language code. */
    val availableByLanguage: Map<String, List<AvailableNovelPlugin>>
        get() = available
            .filter { !it.isInstalled && NovelLanguages.code(it.info.lang) in enabledLanguages }
            .filter { matches(it.info.name, it.info.lang) }
            .groupBy { NovelLanguages.code(it.info.lang) }
            .toSortedMap(LocaleHelper.comparator)

    private fun matches(name: String, lang: String): Boolean {
        val query = searchQuery?.trim().orEmpty()
        return query.isEmpty() || name.contains(query, ignoreCase = true) || lang.contains(query, ignoreCase = true)
    }
}

/** Shared by Browse → Novels (sources) and Browse → Novel extensions. */
class NovelPluginsScreenModel(
    private val manager: NovelPluginManager = Injekt.get(),
    sourcePreferences: SourcePreferences = Injekt.get(),
) : StateScreenModel<NovelPluginsState>(NovelPluginsState()) {

    private val messages = Channel<String>(Channel.UNLIMITED)
    val events: Flow<String> = messages.receiveAsFlow()

    private var refreshJob: Job? = null

    init {
        screenModelScope.launch {
            manager.installed.collectLatest { rows ->
                val versions = rows.associate { it.id to it.version }
                mutableState.update { state ->
                    state.copy(
                        installed = rows,
                        available = state.available.map { it.copy(installedVersion = versions[it.info.id]) },
                    )
                }
            }
        }
        screenModelScope.launch {
            sourcePreferences.enabledLanguages().changes().collectLatest { langs ->
                mutableState.update { it.copy(enabledLanguages = langs) }
            }
        }
        screenModelScope.launch {
            manager.repos.map { repos -> repos.map { it.url } }
                .distinctUntilChanged()
                .collectLatest { urls ->
                    mutableState.update { it.copy(repoCount = urls.size) }
                    refresh()
                }
        }
    }

    /** Re-reads every repository index. A newer call replaces one still running. */
    fun refresh() {
        refreshJob?.cancel()
        mutableState.update { it.copy(isRefreshing = true) }
        refreshJob = screenModelScope.launchIO {
            runCatching { manager.fetchAvailable() }
                .onSuccess { result ->
                    mutableState.update {
                        it.copy(available = result.plugins, failedRepos = result.failedRepos, isRefreshing = false)
                    }
                }
                .onFailure { e ->
                    if (e is CancellationException) throw e
                    mutableState.update { it.copy(isRefreshing = false) }
                    messages.send("Couldn't load plugins: ${e.message}")
                }
        }
    }

    fun search(query: String?) = mutableState.update { it.copy(searchQuery = query) }

    fun addLnReaderRepo() {
        screenModelScope.launchIO {
            runCatching { manager.addRepo(NovelPluginManager.LNREADER_REPO) }
                .onSuccess { count -> messages.send("Added LNReader repository ($count plugins)") }
                .onFailure { e -> messages.send("Couldn't add repository: ${e.message}") }
        }
    }

    fun install(plugin: AvailableNovelPlugin) = runBusy(plugin.info.id) {
        val verb = if (plugin.isInstalled) "Updated" else "Installed"
        manager.install(plugin)
        "$verb ${plugin.info.name}"
    }

    fun updateAll() {
        state.value.updates.forEach { install(it) }
    }

    fun uninstall(plugin: Novel_plugins) = runBusy(plugin.id) {
        manager.uninstall(plugin.id)
        "Uninstalled ${plugin.name}"
    }

    fun setEnabled(plugin: Novel_plugins, enabled: Boolean) = runBusy(plugin.id) {
        manager.setEnabled(plugin.id, enabled)
        null
    }

    private fun runBusy(id: String, block: suspend () -> String?) {
        if (id in state.value.busy) return
        mutableState.update { it.copy(busy = it.busy + id) }
        screenModelScope.launchIO {
            try {
                block()?.let { messages.send(it) }
            } catch (e: Exception) {
                messages.send(e.message ?: e.toString())
            } finally {
                mutableState.update { it.copy(busy = it.busy - id) }
            }
        }
    }
}
