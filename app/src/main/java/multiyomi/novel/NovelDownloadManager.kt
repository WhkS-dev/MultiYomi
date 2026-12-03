package multiyomi.novel

import android.app.Application
import eu.kanade.tachiyomi.data.download.manga.model.MangaDownload
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import java.io.File

/**
 * Saves novel chapters (the plugin's chapter HTML) to app storage for offline reading.
 * Downloads run one at a time while the app is open.
 */
class NovelDownloadManager(
    context: Application,
    private val manager: NovelPluginManager,
) {
    private data class Task(
        val novelId: Long,
        val source: String,
        val chapterId: Long,
        val path: String,
        val novelTitle: String,
        val chapterName: String,
    )

    private val root = File(context.filesDir, "novel_downloads")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val tasks = Channel<Task>(Channel.UNLIMITED)

    /** Chapters waiting, downloading or failed, by chapter id. */
    private val _queue = MutableStateFlow<Map<Long, MangaDownload.State>>(emptyMap())
    val queue: StateFlow<Map<Long, MangaDownload.State>> = _queue.asStateFlow()

    /** Everything waiting, downloading or failed, in queue order, for the Downloads page. */
    private val _items = MutableStateFlow<List<NovelQueueItem>>(emptyList())
    val items: StateFlow<List<NovelQueueItem>> = _items.asStateFlow()

    private val _running = MutableStateFlow(true)
    val running: StateFlow<Boolean> = _running.asStateFlow()

    fun pause() { _running.value = false }
    fun resume() { _running.value = true }

    /** Downloaded chapter ids, by novel id (filled in on first use per novel). */
    private val downloaded = MutableStateFlow<Map<Long, Set<Long>>>(emptyMap())

    init {
        scope.launch {
            for (task in tasks) {
                running.first { it } // wait while paused
                if (_queue.value[task.chapterId] != MangaDownload.State.QUEUE) continue // cancelled
                setState(task.chapterId, MangaDownload.State.DOWNLOADING)
                try {
                    val html = manager.get(task.source).parseChapter(task.path)
                    if (html.isBlank()) error("The source returned an empty chapter")
                    val file = chapterFile(task.novelId, task.chapterId)
                    file.parentFile?.mkdirs()
                    val temp = File(file.parentFile, "${file.name}.tmp")
                    temp.writeText(html)
                    temp.renameTo(file)
                    downloaded.update { it + (task.novelId to (idsFor(task.novelId) + task.chapterId)) }
                    clearState(task.chapterId)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    logcat(LogPriority.WARN, e) { "Novel chapter download failed: ${task.path}" }
                    setState(task.chapterId, MangaDownload.State.ERROR)
                }
                delay(DELAY_BETWEEN_MS) // be gentle with the site
            }
        }
    }

    fun downloadedChapters(novelId: Long): Flow<Set<Long>> =
        downloaded.onStart { ensureLoaded(novelId) }.map { it[novelId].orEmpty() }

    fun isDownloaded(novelId: Long, chapterId: Long): Boolean = chapterFile(novelId, chapterId).exists()

    /** Saved chapter HTML, or null if it isn't downloaded. */
    fun read(novelId: Long, chapterId: Long): String? =
        chapterFile(novelId, chapterId).takeIf { it.exists() }?.readText()

    fun enqueue(novelId: Long, novelTitle: String, source: String, chapters: List<NovelDownloadRequest>) {
        ensureLoaded(novelId)
        val have = idsFor(novelId)
        chapters
            .filter { it.chapterId !in have && _queue.value[it.chapterId].let { s -> s == null || s == MangaDownload.State.ERROR } }
            .forEach { chapter ->
                val task = Task(novelId, source, chapter.chapterId, chapter.path, novelTitle, chapter.name)
                taskInfo[chapter.chapterId] = task
                setState(chapter.chapterId, MangaDownload.State.QUEUE)
                tasks.trySend(task)
            }
    }

    /** Queues failed chapters again. */
    fun retryFailed() {
        val failed = _queue.value.filterValues { it == MangaDownload.State.ERROR }.keys
        failed.mapNotNull { taskInfo[it] }.forEach { task ->
            setState(task.chapterId, MangaDownload.State.QUEUE)
            tasks.trySend(task)
        }
    }

    fun cancelAll() = cancel(_queue.value.keys.toList())

    /** Stops queued chapters; one already downloading finishes. */
    fun cancel(chapterIds: Collection<Long>) {
        _queue.update { queue -> queue.filterKeys { it !in chapterIds || queue[it] == MangaDownload.State.DOWNLOADING } }
        chapterIds.forEach { if (_queue.value[it] == null) taskInfo.remove(it) }
        publishItems()
    }

    fun delete(novelId: Long, chapterIds: Collection<Long>) {
        cancel(chapterIds)
        chapterIds.forEach { chapterFile(novelId, it).delete() }
        downloaded.update { it + (novelId to (idsFor(novelId) - chapterIds.toSet())) }
    }

    fun deleteNovel(novelId: Long) {
        File(root, novelId.toString()).deleteRecursively()
        downloaded.update { it - novelId }
    }

    private fun ensureLoaded(novelId: Long) {
        if (downloaded.value.containsKey(novelId)) return
        val ids = File(root, novelId.toString())
            .listFiles { file -> file.name.endsWith(".html") }
            ?.mapNotNull { it.name.removeSuffix(".html").toLongOrNull() }
            ?.toSet()
            .orEmpty()
        downloaded.update { if (it.containsKey(novelId)) it else it + (novelId to ids) }
    }

    private fun idsFor(novelId: Long) = downloaded.value[novelId].orEmpty()

    private fun chapterFile(novelId: Long, chapterId: Long) = File(File(root, novelId.toString()), "$chapterId.html")

    private val taskInfo = java.util.concurrent.ConcurrentHashMap<Long, Task>()

    private fun setState(chapterId: Long, state: MangaDownload.State) {
        _queue.update { it + (chapterId to state) }
        publishItems()
    }

    private fun clearState(chapterId: Long) {
        _queue.update { it - chapterId }
        taskInfo.remove(chapterId)
        publishItems()
    }

    private fun publishItems() {
        val queue = _queue.value
        _items.value = queue.mapNotNull { (id, state) ->
            taskInfo[id]?.let { NovelQueueItem(it.novelId, it.novelTitle, id, it.chapterName, state) }
        }
    }

    private companion object {
        const val DELAY_BETWEEN_MS = 400L
    }
}

data class NovelDownloadRequest(val chapterId: Long, val path: String, val name: String)

data class NovelQueueItem(
    val novelId: Long,
    val novelTitle: String,
    val chapterId: Long,
    val chapterName: String,
    val state: MangaDownload.State,
)
