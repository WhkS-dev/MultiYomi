package multiyomi.novel.backup

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import multiyomi.novel.NovelPluginManager
import multiyomi.novel.data.NovelDatabase
import multiyomi.novel.source.NovelJson
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/** Multiyomi's own novel backup (gzipped JSON, .mynovel). Manga and anime use Aniyomi's backup. */
@Serializable
data class NovelBackupFile(
    val version: Int = 1,
    val createdAt: Long = 0,
    val repos: List<String> = emptyList(),
    val plugins: List<BackupPlugin> = emptyList(),
    val categories: List<BackupCategory> = emptyList(),
    val novels: List<BackupNovel> = emptyList(),
)

@Serializable
data class BackupPlugin(val id: String, val repoUrl: String)

@Serializable
data class BackupCategory(val name: String, val sort: Long)

@Serializable
data class BackupNovel(
    val source: String,
    val path: String,
    val title: String,
    val author: String? = null,
    val artist: String? = null,
    val description: String? = null,
    val genre: String? = null,
    val status: String? = null,
    val cover: String? = null,
    val favorite: Boolean = true,
    val dateAdded: Long = 0,
    val chapterFlags: Long = 0,
    val categories: List<String> = emptyList(),
    val chapters: List<BackupChapter> = emptyList(),
)

@Serializable
data class BackupChapter(
    val path: String,
    val name: String,
    val number: Double = -1.0,
    val order: Long = 0,
    val page: String? = null,
    val releaseTime: String? = null,
    val read: Boolean = false,
    val bookmark: Boolean = false,
    val progress: Double = 0.0,
    val dateFetch: Long = 0,
    val lastRead: Long? = null,
    val timeRead: Long = 0,
)

data class RestoreResult(
    val novels: Int,
    val chapters: Int,
    /** Plugins the novels need that aren't installed (could not be reinstalled). */
    val missingPlugins: Set<String>,
)

class NovelBackupManager(
    private val context: Context,
    private val database: NovelDatabase,
    private val manager: NovelPluginManager,
) {
    suspend fun export(uri: Uri): Int = withContext(Dispatchers.IO) {
        val novelsQ = database.novelsQueries
        val categoriesQ = database.novel_categoriesQueries
        val categories = categoriesQ.getAll().executeAsList().filter { it._id != 0L }
        val categoryNames = categories.associate { it._id to it.name }
        val history = database.novel_historyQueries
        val novels = novelsQ.getFavorites().executeAsList().map { novel ->
            val lastRead = history.getForNovel(novel._id).executeAsList().associateBy { it.chapter_id }
            BackupNovel(
                source = novel.source,
                path = novel.path,
                title = novel.title,
                author = novel.author,
                artist = novel.artist,
                description = novel.description,
                genre = novel.genre,
                status = novel.status,
                cover = novel.cover_url,
                favorite = novel.favorite,
                dateAdded = novel.date_added,
                chapterFlags = novel.chapter_flags,
                categories = categoriesQ.getCategoryIdsForNovel(novel._id).executeAsList().mapNotNull { categoryNames[it] },
                chapters = database.novel_chaptersQueries.getByNovelId(novel._id).executeAsList().map { c ->
                    BackupChapter(
                        path = c.path,
                        name = c.name,
                        number = c.chapter_number,
                        order = c.source_order,
                        page = c.page,
                        releaseTime = c.release_time,
                        read = c.read,
                        bookmark = c.bookmark,
                        progress = c.last_read_progress,
                        dateFetch = c.date_fetch,
                        lastRead = lastRead[c._id]?.last_read,
                        timeRead = lastRead[c._id]?.time_read ?: 0,
                    )
                },
            )
        }
        val pluginsQ = database.novel_pluginsQueries
        val backup = NovelBackupFile(
            createdAt = System.currentTimeMillis(),
            repos = pluginsQ.getRepos().executeAsList().map { it.url },
            plugins = pluginsQ.getPlugins().executeAsList().map { BackupPlugin(it.id, it.repo_url) },
            categories = categories.map { BackupCategory(it.name, it.sort) },
            novels = novels,
        )
        val stream = context.contentResolver.openOutputStream(uri, "wt") ?: error("Could not write the backup file")
        GZIPOutputStream(stream).bufferedWriter().use { it.write(NovelJson.encodeToString(NovelBackupFile.serializer(), backup)) }
        novels.size
    }

    suspend fun restore(uri: Uri): RestoreResult {
        val text = withContext(Dispatchers.IO) {
            val input = context.contentResolver.openInputStream(uri) ?: error("Could not open the backup file")
            input.buffered().use { buffered ->
                buffered.mark(2)
                val gzip = buffered.read() == 0x1f && buffered.read() == 0x8b
                buffered.reset()
                (if (gzip) GZIPInputStream(buffered) else buffered).bufferedReader().readText()
            }
        }
        val backup = NovelJson.decodeFromString(NovelBackupFile.serializer(), text)
        backup.repos.forEach { runCatching { manager.addRepo(it) } }
        return writeNovels(backup.categories, backup.novels, reinstall = backup.plugins.map { it.id }.toSet())
    }

    /** Shared by Multiyomi and LNReader restores. Existing novels are merged, not duplicated. */
    internal suspend fun writeNovels(
        categories: List<BackupCategory>,
        novels: List<BackupNovel>,
        reinstall: Set<String>,
    ): RestoreResult {
        val wanted = reinstall + novels.map { it.source }
        val missing = reinstallPlugins(wanted)

        var chapterCount = 0
        withContext(Dispatchers.IO) {
            val novelsQ = database.novelsQueries
            val chaptersQ = database.novel_chaptersQueries
            val categoriesQ = database.novel_categoriesQueries
            database.transaction {
                val existing = categoriesQ.getAll().executeAsList().associate { it.name to it._id }.toMutableMap()
                categories.forEach { category ->
                    if (category.name.isNotBlank() && category.name !in existing) {
                        categoriesQ.insert(name = category.name, sort = category.sort, flags = 0)
                        existing[category.name] = categoriesQ.getAll().executeAsList().last { it.name == category.name }._id
                    }
                }
                novels.forEach { novel ->
                    novelsQ.insert(source = novel.source, path = novel.path, title = novel.title, coverUrl = novel.cover)
                    val row = novelsQ.getBySourceAndPath(novel.source, novel.path).executeAsOne()
                    novelsQ.updateDetails(
                        title = novel.title,
                        author = novel.author ?: row.author,
                        artist = novel.artist ?: row.artist,
                        description = novel.description ?: row.description,
                        genre = novel.genre ?: row.genre,
                        status = novel.status ?: row.status,
                        coverUrl = novel.cover,
                        totalPages = row.total_pages,
                        lastUpdate = row.last_update,
                        id = row._id,
                    )
                    if (novel.favorite) {
                        novelsQ.setFavorite(favorite = true, dateAdded = novel.dateAdded.takeIf { it > 0 } ?: System.currentTimeMillis(), id = row._id)
                        categoriesQ.addNovel(novelId = row._id, categoryId = 0)
                    }
                    if (novel.chapterFlags != 0L) novelsQ.setChapterFlags(flags = novel.chapterFlags, id = row._id)
                    novel.categories.mapNotNull { existing[it] }.forEach { categoriesQ.addNovel(novelId = row._id, categoryId = it) }

                    novel.chapters.forEach { c ->
                        chaptersQ.upsert(
                            novelId = row._id,
                            path = c.path,
                            name = c.name,
                            chapterNumber = c.number,
                            sourceOrder = c.order,
                            page = c.page,
                            releaseTime = c.releaseTime,
                            dateFetch = c.dateFetch,
                        )
                        val chapter = chaptersQ.getByNovelId(row._id).executeAsList().first { it.path == c.path }
                        // Keep whichever side has read further.
                        if (c.read && !chapter.read) chaptersQ.setRead(read = true, ids = listOf(chapter._id))
                        if (c.bookmark && !chapter.bookmark) chaptersQ.setBookmark(bookmark = true, ids = listOf(chapter._id))
                        if (!c.read && c.progress > chapter.last_read_progress) {
                            chaptersQ.setProgressOnly(progress = c.progress, id = chapter._id)
                        }
                        c.lastRead?.let { database.novel_historyQueries.setExact(chapterId = chapter._id, lastRead = it, timeRead = c.timeRead) }
                        chapterCount++
                    }
                }
            }
        }
        return RestoreResult(novels = novels.size, chapters = chapterCount, missingPlugins = missing)
    }

    /** Installs the plugins a backup needs from the user's repos. @return those still missing. */
    private suspend fun reinstallPlugins(ids: Set<String>): Set<String> {
        val installed = withContext(Dispatchers.IO) {
            database.novel_pluginsQueries.getPlugins().executeAsList().map { it.id }.toSet()
        }
        val needed = ids - installed
        if (needed.isEmpty()) return emptySet()
        val available = runCatching { manager.fetchAvailable().plugins }.getOrDefault(emptyList())
        val stillMissing = needed.toMutableSet()
        available.filter { it.info.id in needed }.forEach { plugin ->
            if (runCatching { manager.install(plugin) }.isSuccess) stillMissing -= plugin.info.id
        }
        return stillMissing
    }
}
