package multiyomi.novel

import datanovel.Novels
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import multiyomi.novel.data.NovelDatabase
import multiyomi.novel.source.ChapterItem

/**
 * Fetches a novel's details and chapter list from its plugin and saves them.
 * Shared by the details screen and the library updater.
 */
class NovelChapterSync(
    private val database: NovelDatabase,
    private val manager: NovelPluginManager,
) {
    /**
     * @param allPages for plugins that split chapter lists into pages: load every page
     *   (details screen) instead of just the first and last (library updates).
     * @param onPage called with (loaded, total) while pages load.
     * @return how many chapters were new. A novel's first sync never counts as new.
     */
    suspend fun sync(
        novel: Novels,
        allPages: Boolean,
        onPage: (Int, Int) -> Unit = { _, _ -> },
    ): Int {
        val plugin = manager.get(novel.source)
        val details = plugin.parseNovel(novel.path)
        val totalPages = details.totalPages ?: 0

        val chapters = buildList<ChapterItem> {
            addAll(details.chapters)
            if (plugin.meta.supportsPages && totalPages > 0) {
                val pages = if (allPages) (1..totalPages).toList() else listOf(1, totalPages).distinct()
                pages.forEachIndexed { index, page ->
                    onPage(index + 1, pages.size)
                    addAll(plugin.parsePage(novel.path, page.toString()).chapters.map { it.copy(page = it.page ?: page.toString()) })
                }
            }
        }.distinctBy { it.path }

        return withContext(Dispatchers.IO) {
            val queries = database.novel_chaptersQueries
            val now = System.currentTimeMillis()
            var added = 0
            database.transaction {
                val before = queries.countByNovelId(novel._id).executeAsOne()
                // First sync: existing chapters aren't "new", so date them at the library add.
                val dateFetch = if (before == 0L) novel.date_added else now
                database.novelsQueries.updateDetails(
                    title = details.name.ifBlank { novel.title },
                    author = details.author,
                    artist = details.artist,
                    description = details.summary,
                    genre = details.genres,
                    status = details.status,
                    coverUrl = details.cover,
                    totalPages = totalPages.toLong(),
                    lastUpdate = now,
                    id = novel._id,
                )
                val partial = plugin.meta.supportsPages && !allPages && before > 0L
                if (partial) {
                    var next = queries.maxSourceOrder(novel._id).executeAsOne() + 1
                    chapters.forEach { chapter ->
                        if (queries.insertIfMissingCount(novel._id, chapter, next, dateFetch)) next++
                    }
                } else {
                    chapters.forEachIndexed { index, chapter ->
                        queries.upsert(
                            novelId = novel._id,
                            path = chapter.path,
                            name = chapter.name,
                            chapterNumber = chapter.chapterNumber ?: -1.0,
                            sourceOrder = index.toLong(),
                            page = chapter.page,
                            releaseTime = chapter.releaseTime,
                            dateFetch = dateFetch,
                        )
                    }
                }
                val after = queries.countByNovelId(novel._id).executeAsOne()
                added = if (before == 0L) 0 else (after - before).toInt()
            }
            added
        }
    }
}

/** Inserts [chapter] if it's new; returns true when a row was added. */
private fun datanovel.Novel_chaptersQueries.insertIfMissingCount(
    novelId: Long,
    chapter: ChapterItem,
    sourceOrder: Long,
    dateFetch: Long,
): Boolean {
    val before = countByNovelId(novelId).executeAsOne()
    insertIfMissing(
        novelId = novelId,
        path = chapter.path,
        name = chapter.name,
        chapterNumber = chapter.chapterNumber ?: -1.0,
        sourceOrder = sourceOrder,
        page = chapter.page,
        releaseTime = chapter.releaseTime,
        dateFetch = dateFetch,
    )
    return countByNovelId(novelId).executeAsOne() > before
}
