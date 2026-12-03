package multiyomi.novel.ui

import androidx.compose.runtime.Immutable
import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToList
import app.cash.sqldelight.coroutines.mapToOneOrNull
import cafe.adriel.voyager.core.model.StateScreenModel
import cafe.adriel.voyager.core.model.screenModelScope
import datanovel.Novel_chapters
import datanovel.Novels
import eu.kanade.tachiyomi.data.download.manga.model.MangaDownload
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import multiyomi.novel.NovelChapterSync
import multiyomi.novel.NovelDownloadManager
import multiyomi.novel.NovelPluginManager
import multiyomi.novel.data.NovelDatabase
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

@Immutable
data class NovelScreenState(
    val novel: Novels? = null,
    val chapters: List<Novel_chapters> = emptyList(),
    val downloaded: Set<Long> = emptySet(),
    val queue: Map<Long, MangaDownload.State> = emptyMap(),
    val selection: Set<Long> = emptySet(),
    val pluginName: String = "",
    val refreshing: Boolean = false,
    val refreshProgress: String? = null,
    val error: String? = null,
) {
    /** Bit 0 of chapter_flags: newest chapters first. */
    val descending: Boolean get() = (novel?.chapter_flags ?: 0L) and 1L == 1L

    val shownChapters: List<Novel_chapters>
        get() = if (descending) chapters.asReversed() else chapters

    fun downloadState(id: Long): MangaDownload.State =
        queue[id] ?: if (id in downloaded) MangaDownload.State.DOWNLOADED else MangaDownload.State.NOT_DOWNLOADED

    /** First unread chapter in reading order, or the first chapter. */
    val continueChapter: Novel_chapters?
        get() = chapters.firstOrNull { !it.read } ?: chapters.firstOrNull()

    val hasStarted: Boolean get() = chapters.any { it.read || it.last_read_progress > 0.0 }
}

class NovelScreenModel(
    private val source: String,
    private val path: String,
    private val initialTitle: String,
    private val initialCover: String?,
    private val database: NovelDatabase = Injekt.get(),
    private val manager: NovelPluginManager = Injekt.get(),
    private val sync: NovelChapterSync = Injekt.get(),
    private val downloads: NovelDownloadManager = Injekt.get(),
) : StateScreenModel<NovelScreenState>(NovelScreenState()) {

    private val novels get() = database.novelsQueries
    private val chaptersQ get() = database.novel_chaptersQueries

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    private var novelId: Long? = null

    init {
        screenModelScope.launch {
            val id = withContext(Dispatchers.IO) {
                novels.insert(source = source, path = path, title = initialTitle, coverUrl = initialCover)
                novels.getBySourceAndPath(source, path).executeAsOne()._id
            }
            novelId = id
            val name = withContext(Dispatchers.IO) {
                database.novel_pluginsQueries.getPlugin(source).executeAsOneOrNull()?.name ?: source
            }
            mutableState.update { it.copy(pluginName = name) }

            launch {
                combine(
                    novels.getById(id).asFlow().mapToOneOrNull(Dispatchers.IO).filterNotNull(),
                    chaptersQ.getByNovelId(id).asFlow().mapToList(Dispatchers.IO),
                    downloads.downloadedChapters(id),
                    downloads.queue,
                ) { novel, chapters, downloaded, queue ->
                    val ids = chapters.mapTo(HashSet()) { it._id }
                    mutableState.update {
                        it.copy(
                            novel = novel,
                            chapters = chapters,
                            downloaded = downloaded,
                            queue = queue.filterKeys { key -> key in ids },
                            selection = it.selection.filterTo(HashSet()) { sel -> sel in ids },
                        )
                    }
                }.collect {}
            }

            val novel = novels.getById(id).asFlow().mapToOneOrNull(Dispatchers.IO).filterNotNull().first()
            if (!novel.initialized) refresh()
        }
    }

    fun refresh() {
        val id = novelId ?: return
        if (state.value.refreshing) return
        screenModelScope.launch {
            mutableState.update { it.copy(refreshing = true, error = null) }
            try {
                val novel = withContext(Dispatchers.IO) { novels.getById(id).executeAsOne() }
                sync.sync(novel, allPages = true) { loaded, total ->
                    mutableState.update { it.copy(refreshProgress = "Loading chapter pages $loaded/$total") }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val message = e.message ?: e.toString()
                mutableState.update { it.copy(error = message) }
                _messages.tryEmit(message)
            } finally {
                mutableState.update { it.copy(refreshing = false, refreshProgress = null) }
            }
        }
    }

    fun toggleFavorite() {
        val novel = state.value.novel ?: return
        screenModelScope.launch(Dispatchers.IO) {
            val add = !novel.favorite
            novels.setFavorite(favorite = add, dateAdded = if (add) System.currentTimeMillis() else novel.date_added, id = novel._id)
            if (add) database.novel_categoriesQueries.addNovel(novelId = novel._id, categoryId = 0)
        }
    }

    fun toggleSort() {
        val novel = state.value.novel ?: return
        screenModelScope.launch(Dispatchers.IO) {
            novels.setChapterFlags(flags = novel.chapter_flags xor 1L, id = novel._id)
        }
    }

    suspend fun webUrl(chapter: Novel_chapters? = null): String =
        manager.get(source).resolveUrl(chapter?.path ?: path, isNovel = chapter == null)

    // ---- chapter actions ----

    fun setRead(ids: Collection<Long>, read: Boolean) = io {
        chaptersQ.setRead(read = read, ids = ids)
        if (!read) ids.forEach { chaptersQ.setProgressOnly(progress = 0.0, id = it) }
    }

    fun setBookmark(ids: Collection<Long>, bookmark: Boolean) = io {
        chaptersQ.setBookmark(bookmark = bookmark, ids = ids)
    }

    fun download(ids: Collection<Long>) {
        val id = novelId ?: return
        val title = state.value.novel?.title ?: initialTitle
        val byId = state.value.chapters.associateBy { it._id }
        downloads.enqueue(
            novelId = id,
            novelTitle = title,
            source = source,
            chapters = ids.mapNotNull { byId[it]?.let { c -> multiyomi.novel.NovelDownloadRequest(c._id, c.path, c.name) } },
        )
    }

    fun downloadUnread(limit: Int?) {
        val unread = state.value.chapters.filter { !it.read && it._id !in state.value.downloaded }
        download((if (limit != null) unread.take(limit) else unread).map { it._id })
    }

    fun cancelDownload(ids: Collection<Long>) = downloads.cancel(ids)

    fun deleteDownloads(ids: Collection<Long>) {
        val id = novelId ?: return
        downloads.delete(id, ids)
    }

    // ---- selection ----

    fun toggleSelection(id: Long) = mutableState.update {
        it.copy(selection = if (id in it.selection) it.selection - id else it.selection + id)
    }

    fun selectAll() = mutableState.update { it.copy(selection = it.chapters.mapTo(HashSet()) { c -> c._id }) }

    fun invertSelection() = mutableState.update {
        it.copy(selection = it.chapters.mapNotNullTo(HashSet()) { c -> c._id.takeIf { id -> id !in it.selection } })
    }

    fun clearSelection() = mutableState.update { it.copy(selection = emptySet()) }

    private fun io(block: () -> Unit) {
        screenModelScope.launch(Dispatchers.IO) { block() }
    }
}
