package multiyomi.novel

import android.app.Application
import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToList
import eu.kanade.tachiyomi.network.NetworkHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import logcat.LogPriority
import logcat.logcat
import multiyomi.novel.data.NovelDatabase
import datanovel.Novel_plugins
import datanovel.Novel_repos
import multiyomi.novel.source.JsNovelPlugin
import multiyomi.novel.source.NovelPluginException
import multiyomi.novel.source.NovelPluginInfo
import multiyomi.novel.source.NovelPluginRepository
import java.io.File

/** A plugin offered by one of the user's repositories. */
data class AvailableNovelPlugin(
    val info: NovelPluginInfo,
    val repoUrl: String,
    val installedVersion: String?,
) {
    val isInstalled: Boolean get() = installedVersion != null
    val hasUpdate: Boolean
        get() = installedVersion != null && compareVersions(info.version, installedVersion) > 0
}

data class AvailableNovelPlugins(
    val plugins: List<AvailableNovelPlugin>,
    /** Repositories that could not be read, with the reason. */
    val failedRepos: Map<String, String>,
)

/**
 * Manages LNReader-format novel plugins: repositories, install/update/uninstall,
 * and loading installed plugins into QuickJS on demand.
 */
class NovelPluginManager(
    private val context: Application,
    private val database: NovelDatabase,
    private val network: NetworkHelper,
) {
    private val queries get() = database.novel_pluginsQueries
    private val repository = NovelPluginRepository(network.client)
    private val storage = PrefsNovelPluginStorage(context)
    private val pluginDir = File(context.filesDir, "novel_plugins")

    private val loaded = mutableMapOf<String, JsNovelPlugin>()
    private val loadLock = Mutex()

    private val _lastAvailable = MutableStateFlow<AvailableNovelPlugins?>(null)

    /** Result of the latest [fetchAvailable], for screens that only need a recent list (e.g. languages). */
    val lastAvailable: StateFlow<AvailableNovelPlugins?> = _lastAvailable.asStateFlow()

    val repos: Flow<List<Novel_repos>> = queries.getRepos().asFlow().mapToList(Dispatchers.IO)
    val installed: Flow<List<Novel_plugins>> = queries.getPlugins().asFlow().mapToList(Dispatchers.IO)

    // ---- repositories ----

    /** Checks that [url] is a readable plugin index, then saves it. Returns its plugin count. */
    suspend fun addRepo(url: String): Int {
        val clean = url.trim()
        require(clean.startsWith("https://") || clean.startsWith("http://")) { "Repository URL must start with https://" }
        val index = repository.fetchIndex(clean)
        withContext(Dispatchers.IO) {
            queries.addRepo(url = clean, name = repoName(clean), dateAdded = System.currentTimeMillis())
        }
        return index.size
    }

    suspend fun removeRepo(url: String) = withContext(Dispatchers.IO) {
        queries.removeRepo(url)
    }

    // ---- available plugins ----

    suspend fun fetchAvailable(): AvailableNovelPlugins = coroutineScope {
        val repoUrls = withContext(Dispatchers.IO) { queries.getRepos().executeAsList().map { it.url } }
        val installedVersions = withContext(Dispatchers.IO) {
            queries.getPlugins().executeAsList().associate { it.id to it.version }
        }
        val results = repoUrls.map { url ->
            async { url to runCatching { repository.fetchIndex(url) } }
        }.awaitAll()

        val failed = results
            .filter { it.second.isFailure }
            .associate { (url, result) -> url to (result.exceptionOrNull()?.message ?: "Unknown error") }

        // If two repos offer the same plugin id, keep the newest version.
        val plugins = results
            .flatMap { (url, result) -> result.getOrDefault(emptyList()).map { it to url } }
            .groupBy { it.first.id }
            .map { (_, offers) ->
                offers.reduce { best, next -> if (compareVersions(next.first.version, best.first.version) > 0) next else best }
            }
            .map { (info, url) -> AvailableNovelPlugin(info, url, installedVersions[info.id]) }
            .sortedWith(compareBy({ it.info.lang }, { it.info.name.lowercase() }))

        AvailableNovelPlugins(plugins, failed).also { _lastAvailable.value = it }
    }

    // ---- install / update / uninstall ----

    /** Downloads, test-loads and saves a plugin. Also used for updates. */
    suspend fun install(plugin: AvailableNovelPlugin) {
        val info = plugin.info
        val code = repository.downloadCode(info)

        // Refuse code that doesn't load, so a broken update can't replace a working plugin.
        val instance = createInstance(info.id, code)

        withContext(Dispatchers.IO) {
            pluginDir.mkdirs()
            val target = codeFile(info.id)
            val temp = File(pluginDir, "${info.id}.js.tmp")
            temp.writeText(code)
            if (!temp.renameTo(target)) {
                target.delete()
                temp.renameTo(target)
            }
            queries.upsertPlugin(
                id = info.id,
                name = info.name,
                site = info.site,
                lang = info.lang,
                version = info.version,
                repoUrl = plugin.repoUrl,
                codeUrl = info.url,
                iconUrl = info.iconUrl,
                customJsUrl = info.customJS,
                customCssUrl = info.customCSS,
                enabled = true,
                dateInstalled = System.currentTimeMillis(),
            )
        }

        loadLock.withLock {
            loaded.remove(info.id)?.close()
            loaded[info.id] = instance
        }
    }

    suspend fun uninstall(id: String) {
        loadLock.withLock { loaded.remove(id)?.close() }
        withContext(Dispatchers.IO) {
            queries.removePlugin(id)
            codeFile(id).delete()
            storage.clear(id)
        }
    }

    suspend fun setEnabled(id: String, enabled: Boolean) {
        withContext(Dispatchers.IO) { queries.setPluginEnabled(enabled = enabled, id = id) }
        if (!enabled) loadLock.withLock { loaded.remove(id)?.close() }
    }

    // ---- using plugins ----

    /** Returns the loaded plugin, starting its QuickJS runtime on first use. */
    suspend fun get(id: String): JsNovelPlugin = loadLock.withLock {
        loaded[id]?.let { return@withLock it }
        val row = withContext(Dispatchers.IO) { queries.getPlugin(id).executeAsOneOrNull() }
            ?: throw NovelPluginException("Plugin $id is not installed")
        if (!row.enabled) throw NovelPluginException("Plugin ${row.name} is disabled")
        val code = withContext(Dispatchers.IO) { codeFile(id).takeIf { it.exists() }?.readText() }
            ?: throw NovelPluginException("Plugin ${row.name} is missing its code, reinstall it")
        createInstance(id, code).also { loaded[id] = it }
    }

    /**
     * Downloads and loads a plugin without installing it, for testing it first.
     * The caller must close the returned plugin.
     */
    suspend fun loadForTest(plugin: AvailableNovelPlugin): JsNovelPlugin =
        createInstance(plugin.info.id, repository.downloadCode(plugin.info))

    private suspend fun createInstance(id: String, code: String): JsNovelPlugin =
        JsNovelPlugin.load(
            pluginId = id,
            code = code,
            client = network.client,
            userAgent = { network.defaultUserAgentProvider() },
            storage = storage,
            log = { level, message ->
                val priority = when (level) {
                    "error" -> LogPriority.ERROR
                    "warn" -> LogPriority.WARN
                    "http", "debug" -> LogPriority.DEBUG
                    else -> LogPriority.INFO
                }
                logcat(priority, tag = "NovelPlugin:$id") { message }
            },
        )

    fun installedName(id: String): String? = queries.getPlugin(id).executeAsOneOrNull()?.name

    private fun codeFile(id: String) = File(pluginDir, "$id.js")

    companion object {
        /** Official LNReader repository, offered as a one-tap option in the UI. */
        const val LNREADER_REPO = NovelPluginRepository.LNREADER_REPO

        /** "owner/repo" for GitHub raw URLs, otherwise the host name. */
        internal fun repoName(url: String): String {
            val path = url.substringAfter("://").split('/')
            return if (path.firstOrNull() == "raw.githubusercontent.com" && path.size >= 3) {
                "${path[1]}/${path[2]}"
            } else {
                path.firstOrNull().orEmpty()
            }
        }
    }
}

/** Compares dotted version strings numerically ("1.10.0" > "1.9.2"). */
internal fun compareVersions(a: String, b: String): Int {
    val left = a.split('.', '-').map { it.toIntOrNull() ?: 0 }
    val right = b.split('.', '-').map { it.toIntOrNull() ?: 0 }
    for (i in 0 until maxOf(left.size, right.size)) {
        val diff = left.getOrElse(i) { 0 }.compareTo(right.getOrElse(i) { 0 })
        if (diff != 0) return diff
    }
    return 0
}
