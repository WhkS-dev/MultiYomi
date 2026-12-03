package multiyomi.novel

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import logcat.LogPriority
import multiyomi.novel.data.NovelDatabase
import tachiyomi.core.common.preference.PreferenceStore
import tachiyomi.core.common.util.system.logcat
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicInteger

/** One library novel that got new chapters in a check. */
data class NovelUpdateResult(val novelId: Long, val title: String, val newChapters: Int)

data class NovelLibraryUpdateSummary(
    val checked: Int,
    val failed: Int,
    val updated: List<NovelUpdateResult>,
) {
    val newChapters: Int get() = updated.sumOf { it.newChapters }

    /** Short text for the snackbar in Updates → Novels. */
    fun message(): String = buildString {
        append(
            when {
                checked == 0 -> "No novels in your library to check"
                newChapters == 0 -> "No new chapters"
                else -> "$newChapters new chapter${if (newChapters == 1) "" else "s"}"
            },
        )
        if (failed > 0) append(" ($failed novel${if (failed == 1) "" else "s"} failed)")
    }
}

/**
 * Checks every novel in the library for new chapters. The work itself runs in
 * [NovelLibraryUpdateJob] (WorkManager), both on Aniyomi's library update schedule and when the
 * user taps refresh; this object holds the shared logic and the state the Updates tab shows.
 */
object NovelLibraryUpdater {

    private val database: NovelDatabase by lazy { Injekt.get() }
    private val sync: NovelChapterSync by lazy { Injekt.get() }
    private val preferences: PreferenceStore by lazy { Injekt.get() }

    private val _running = MutableStateFlow(false)
    val running: StateFlow<Boolean> = _running.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    fun lastChecked() = preferences.getLong("multiyomi_novel_library_last_update", 0L)

    /** Starts a check now in the background. Returns false if one is already running. */
    fun start(context: Context): Boolean {
        if (_running.value) return false
        return NovelLibraryUpdateJob.startNow(context)
    }

    /**
     * Checks all library novels, 3 at a time.
     * @param onProgress called with (done, total, title of the novel just checked).
     */
    suspend fun run(onProgress: (Int, Int, String) -> Unit = { _, _, _ -> }): NovelLibraryUpdateSummary {
        _running.value = true
        try {
            val novels = database.novelsQueries.getFavorites().executeAsList()
            val done = AtomicInteger(0)
            val failed = AtomicInteger(0)
            val updated = ConcurrentLinkedQueue<NovelUpdateResult>()
            val permits = Semaphore(3)
            coroutineScope {
                novels.forEach { novel ->
                    launch {
                        permits.withPermit {
                            try {
                                val added = sync.sync(novel, allPages = false)
                                if (added > 0) updated += NovelUpdateResult(novel._id, novel.title, added)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                failed.incrementAndGet()
                                logcat(LogPriority.WARN, e) { "Novel update failed: ${novel.title}" }
                            }
                            onProgress(done.incrementAndGet(), novels.size, novel.title)
                        }
                    }
                }
            }
            lastChecked().set(System.currentTimeMillis())
            val summary = NovelLibraryUpdateSummary(
                checked = novels.size,
                failed = failed.get(),
                updated = updated.sortedByDescending { it.newChapters },
            )
            _messages.tryEmit(summary.message())
            return summary
        } finally {
            _running.value = false
        }
    }
}
