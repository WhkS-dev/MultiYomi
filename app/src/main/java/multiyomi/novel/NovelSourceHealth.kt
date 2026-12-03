package multiyomi.novel

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import multiyomi.novel.source.JsNovelPlugin
import multiyomi.novel.source.NovelJson
import org.jsoup.Jsoup
import kotlin.random.Random
import tachiyomi.core.common.preference.PreferenceStore

@Serializable
enum class HealthStatus(val label: String, val works: Boolean) {
    Working("Working", true),
    Partial("Partly working", false),
    NeedsWebView("Needs WebView", false),
    NoResults("No results", false),
    Broken("Broken", false),
}

@Serializable
data class SourceHealth(
    val status: HealthStatus,
    val message: String,
    val checkedAt: Long,
    /** Failed checks in a row (strikes). */
    val failStreak: Int = 0,
    /** Set when three strikes took the source out of the lists for a while. */
    val removedUntil: Long? = null,
)

data class HealthCheckProgress(val done: Int, val total: Int, val current: String)

/**
 * Checks whether novel plugins work inside the app (browse, open a novel, read a chapter)
 * or only through WebView, and keeps the list of sources the user hid.
 */
class NovelSourceHealth(
    preferences: PreferenceStore,
    private val manager: NovelPluginManager,
) {
    private val resultsPref = preferences.getString("multiyomi_novel_source_health", "")
    val hiddenPref = preferences.getStringSet("multiyomi_hidden_novel_sources", emptySet())

    /** Three failed checks in a row remove a source for a random 7–28 days. */
    val strikesPref = preferences.getBoolean("multiyomi_novel_source_strikes", true)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _progress = MutableStateFlow<HealthCheckProgress?>(null)
    val progress: StateFlow<HealthCheckProgress?> = _progress.asStateFlow()

    /** Results of the last "Check all", for the summary dialog. */
    private val _lastRun = MutableStateFlow<Map<String, SourceHealth>?>(null)
    val lastRun: StateFlow<Map<String, SourceHealth>?> = _lastRun.asStateFlow()

    private val _testing = MutableStateFlow<Set<String>>(emptySet())
    val testing: StateFlow<Set<String>> = _testing.asStateFlow()

    /** One line per finished single test or check, for a snackbar. */
    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    val results: Flow<Map<String, SourceHealth>> = resultsPref.changes().map(::decode)

    fun current(): Map<String, SourceHealth> = decode(resultsPref.get())

    /** Hidden by the user, or sitting out a three-strike removal. */
    val removed: Flow<Set<String>> = combine(hiddenPref.changes(), results) { hidden, results ->
        hidden + activeRemovals(results)
    }

    fun removedNow(): Set<String> = hiddenPref.get() + activeRemovals(current())

    private fun activeRemovals(results: Map<String, SourceHealth>): Set<String> {
        val now = System.currentTimeMillis()
        return results.filterValues { (it.removedUntil ?: 0) > now }.keys
    }

    /** Ends a three-strike removal early. */
    fun restore(id: String) {
        val all = current()
        val entry = all[id] ?: return
        resultsPref.set(encode(all + (id to entry.copy(removedUntil = null, failStreak = 0))))
    }

    fun setHidden(id: String, hidden: Boolean) {
        val now = hiddenPref.get()
        hiddenPref.set(if (hidden) now + id else now - id)
    }

    fun dismissSummary() { _lastRun.value = null }

    /** Checks installed plugins one after another in the background. */
    fun checkAll(ids: List<Pair<String, String>>) {
        if (_progress.value != null || ids.isEmpty()) return
        scope.launch {
            val collected = mutableMapOf<String, SourceHealth>()
            try {
                ids.forEachIndexed { index, (id, name) ->
                    _progress.value = HealthCheckProgress(index, ids.size, name)
                    collected[id] = record(id, checkInstalled(id))
                }
            } finally {
                _progress.value = null
                _lastRun.value = collected
            }
        }
    }

    fun checkOne(id: String) {
        if (id in _testing.value) return
        scope.launch {
            _testing.value += id
            try {
                announce(id, record(id, checkInstalled(id)))
            } finally {
                _testing.value -= id
            }
        }
    }

    /** Tries a plugin from a repository before installing it. */
    fun testAvailable(plugin: AvailableNovelPlugin) {
        val id = plugin.info.id
        if (id in _testing.value) return
        scope.launch {
            _testing.value += id
            try {
                val result = try {
                    manager.loadForTest(plugin).use { runChecks(it) }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    failure(e, "Loading the plugin")
                }
                announce(id, record(id, result), plugin.info.name)
            } finally {
                _testing.value -= id
            }
        }
    }

    fun hideNotWorking(results: Map<String, SourceHealth>) {
        hiddenPref.set(hiddenPref.get() + results.filterValues { !it.status.works }.keys)
    }

    private suspend fun checkInstalled(id: String): SourceHealth = try {
        runChecks(manager.get(id))
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        failure(e, "Loading the plugin")
    }

    private suspend fun runChecks(plugin: JsNovelPlugin): SourceHealth {
        val listed = step("Browsing") { plugin.popularNovels(1) }.getOrElse { return it.asHealth() }
            .ifEmpty { step("Searching") { plugin.searchNovels("the", 1) }.getOrElse { return it.asHealth() } }
        if (listed.isEmpty()) return health(HealthStatus.NoResults, "Browse and search both returned nothing")

        val novel = step("Opening a novel") { plugin.parseNovel(listed.first().path) }
            .getOrElse { return it.asHealth(partial = true) }
        var chapters = novel.chapters
        if (chapters.isEmpty() && (novel.totalPages ?: 0) > 0) {
            chapters = step("Loading chapters") { plugin.parsePage(novel.path, "1").chapters }
                .getOrElse { return it.asHealth(partial = true) }
        }
        if (chapters.isEmpty()) return health(HealthStatus.Partial, "Lists novels, but they have no chapters")

        val html = step("Reading a chapter") { plugin.parseChapter(chapters.first().path) }
            .getOrElse { return it.asHealth(partial = true) }
        if (CONTENT_CHALLENGE.containsMatchIn(html.take(4000))) return health(HealthStatus.NeedsWebView, "Chapters come back as a Cloudflare or captcha page")
        val words = Jsoup.parse(html).text().length
        if (words < 200) return health(HealthStatus.Partial, "Chapter text is empty or very short")
        return health(HealthStatus.Working, "Browsing, novel pages and chapter text all work")
    }

    private class StepFailure(val step: String, val error: Throwable)

    private fun StepFailure.asHealth(partial: Boolean = false): SourceHealth {
        val base = failure(error, step)
        return if (partial && base.status == HealthStatus.Broken) base.copy(status = HealthStatus.Partial) else base
    }

    private suspend fun <T> step(name: String, block: suspend () -> T): Result<T, StepFailure> = try {
        Result.Ok(withTimeout(STEP_TIMEOUT_MS) { block() })
    } catch (e: TimeoutCancellationException) {
        Result.Err(StepFailure(name, IllegalStateException("timed out")))
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.Err(StepFailure(name, e))
    }

    private sealed interface Result<out T, out E> {
        data class Ok<T>(val value: T) : Result<T, Nothing>
        data class Err<E>(val error: E) : Result<Nothing, E>
    }

    private inline fun <T, E> Result<T, E>.getOrElse(onError: (E) -> T): T = when (this) {
        is Result.Ok -> value
        is Result.Err -> onError(error)
    }

    private fun failure(e: Throwable, step: String): SourceHealth {
        val message = (e.message ?: e::class.simpleName ?: "error").take(160)
        val status = if (looksLikeChallenge(message)) HealthStatus.NeedsWebView else HealthStatus.Broken
        return health(status, "$step failed: $message")
    }

    private fun health(status: HealthStatus, message: String) =
        SourceHealth(status = status, message = message, checkedAt = System.currentTimeMillis())

    private fun record(id: String, result: SourceHealth): SourceHealth {
        val all = current()
        val previous = all[id]
        val now = System.currentTimeMillis()
        val stillRemoved = previous?.removedUntil?.takeIf { it > now }
        // A removal that has run out starts the count again.
        val before = if (previous?.removedUntil != null && stillRemoved == null) 0 else previous?.failStreak ?: 0
        val streak = if (result.status.works) 0 else before + 1
        val saved = when {
            result.status.works -> result.copy(failStreak = 0, removedUntil = null)
            streak >= STRIKES && strikesPref.get() -> {
                val days = Random.nextInt(MIN_REMOVAL_DAYS, MAX_REMOVAL_DAYS + 1)
                result.copy(failStreak = 0, removedUntil = now + days * DAY_MS)
            }
            else -> result.copy(failStreak = streak, removedUntil = stillRemoved)
        }
        resultsPref.set(encode(all + (id to saved)))
        return saved
    }

    private fun announce(id: String, result: SourceHealth, name: String? = null) {
        val label = name ?: manager.installedName(id) ?: id
        val detail = when {
            result.status.works -> "passed ✓"
            result.removedUntil != null && result.failStreak == 0 ->
                "failed (strike 3 of 3), removed for ${daysLeft(result.removedUntil)} days: ${result.message}"
            else -> "failed (strike ${result.failStreak} of $STRIKES): ${result.message}"
        }
        _messages.tryEmit("$label $detail")
    }

    private fun decode(raw: String): Map<String, SourceHealth> =
        raw.takeIf { it.isNotBlank() }
            ?.let { runCatching { NovelJson.decodeFromString(serializer, it) }.getOrNull() }
            .orEmpty()

    private fun encode(map: Map<String, SourceHealth>) = NovelJson.encodeToString(serializer, map)

    companion object {
        const val STEP_TIMEOUT_MS = 30_000L
        const val STRIKES = 3
        const val MIN_REMOVAL_DAYS = 7
        const val MAX_REMOVAL_DAYS = 28
        const val DAY_MS = 24L * 60 * 60 * 1000

        fun daysLeft(until: Long): Long =
            ((until - System.currentTimeMillis()) / DAY_MS).coerceAtLeast(0) + 1
        val serializer = MapSerializer(String.serializer(), SourceHealth.serializer())
        val CHALLENGE = Regex(
            "cloudflare|captcha|cf-chl|challenge|just a moment|attention required|ddos-guard|webview|\\b403\\b|\\b503\\b",
            RegexOption.IGNORE_CASE,
        )

        /** Stricter: chapter text may legitimately contain words like "challenge". */
        val CONTENT_CHALLENGE = Regex(
            "cf-chl|challenge-platform|cf_chl_opt|<title>\\s*just a moment|attention required! \\| cloudflare|ddos-guard|g-recaptcha|h-captcha",
            RegexOption.IGNORE_CASE,
        )

        fun looksLikeChallenge(text: String): Boolean = CHALLENGE.containsMatchIn(text.take(4000))
    }
}
