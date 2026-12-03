package multiyomi.novel

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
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
import tachiyomi.core.common.util.system.logcat
import multiyomi.novel.data.NovelDatabase
import tachiyomi.core.common.preference.PreferenceStore
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.util.concurrent.atomic.AtomicInteger

/**
 * Checks every novel in the library for new chapters. A simple in-app version for now:
 * it runs while the app is open (no background job or notification yet).
 */
object NovelLibraryUpdater {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val database: NovelDatabase by lazy { Injekt.get() }
    private val sync: NovelChapterSync by lazy { Injekt.get() }
    private val preferences: PreferenceStore by lazy { Injekt.get() }

    private val _running = MutableStateFlow(false)
    val running: StateFlow<Boolean> = _running.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    fun lastChecked() = preferences.getLong("multiyomi_novel_library_last_update", 0L)

    /** Returns false if a check is already running. */
    fun start(): Boolean {
        if (!_running.compareAndSet(expect = false, update = true)) return false
        scope.launch {
            try {
                val (novels, newChapters, failed) = updateAll()
                lastChecked().set(System.currentTimeMillis())
                _messages.tryEmit(
                    buildString {
                        append(
                            when {
                                novels == 0 -> "No novels in your library to check"
                                newChapters == 0 -> "No new chapters"
                                else -> "$newChapters new chapter${if (newChapters == 1) "" else "s"}"
                            },
                        )
                        if (failed > 0) append(" ($failed novel${if (failed == 1) "" else "s"} failed)")
                    },
                )
            } finally {
                _running.value = false
            }
        }
        return true
    }

    /** @return novels checked, new chapters found, novels that failed. */
    private suspend fun updateAll(): Triple<Int, Int, Int> {
        val novels = database.novelsQueries.getFavorites().executeAsList()
        // Updated from several coroutines at once.
        val newChapters = AtomicInteger(0)
        val failed = AtomicInteger(0)
        val permits = Semaphore(3)
        coroutineScope {
            novels.map { novel ->
                launch {
                    permits.withPermit {
                        try {
                            newChapters.addAndGet(updateNovel(novel))
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            failed.incrementAndGet()
                            logcat(LogPriority.WARN, e) { "Novel update failed: ${novel.title}" }
                        }
                    }
                }
            }
        }
        return Triple(novels.size, newChapters.get(), failed.get())
    }

    /** @return how many chapters were new. */
    private suspend fun updateNovel(novel: datanovel.Novels): Int = sync.sync(novel, allPages = false)
}
