package multiyomi.novel

import datanovel.Novel_chapters
import datanovel.Novels
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import multiyomi.novel.data.NovelDatabase
import multiyomi.novel.source.NovelItem

data class NovelMigrationOptions(
    val copyProgress: Boolean = true,
    val copyCategories: Boolean = true,
    val removeOld: Boolean = true,
)

/** Moves library novels from one plugin to another, keeping reading state. */
class NovelMigrator(
    private val database: NovelDatabase,
    private val manager: NovelPluginManager,
    private val sync: NovelChapterSync,
) {
    suspend fun search(targetPlugin: String, query: String): List<NovelItem> =
        manager.get(targetPlugin).searchNovels(query, 1)

    /** The search result whose title best matches [title], or null if nothing is close. */
    fun bestMatch(title: String, results: List<NovelItem>): NovelItem? {
        val wanted = normalize(title)
        results.firstOrNull { normalize(it.name) == wanted }?.let { return it }
        return results
            .map { it to similarity(wanted, normalize(it.name)) }
            .filter { it.second >= 0.6 }
            .maxByOrNull { it.second }
            ?.first
    }

    /** @return the id of the novel in the target plugin. */
    suspend fun migrate(
        from: Novels,
        targetPlugin: String,
        target: NovelItem,
        options: NovelMigrationOptions,
    ): Long {
        val novels = database.novelsQueries

        val newNovel = withContext(Dispatchers.IO) {
            novels.insert(source = targetPlugin, path = target.path, title = target.name, coverUrl = target.cover)
            novels.getBySourceAndPath(targetPlugin, target.path).executeAsOne()
        }
        // Mark as in library before syncing so its chapters are dated like a normal add.
        withContext(Dispatchers.IO) {
            novels.setFavorite(favorite = true, dateAdded = from.date_added.takeIf { it > 0 } ?: System.currentTimeMillis(), id = newNovel._id)
            novels.setChapterFlags(flags = from.chapter_flags, id = newNovel._id)
        }
        val fresh = withContext(Dispatchers.IO) { novels.getById(newNovel._id).executeAsOne() }
        sync.sync(fresh, allPages = true)

        withContext(Dispatchers.IO) {
            database.transaction {
                if (options.copyProgress) copyProgress(from._id, newNovel._id)
                if (options.copyCategories) {
                    val categories = database.novel_categoriesQueries.getCategoryIdsForNovel(from._id).executeAsList()
                    categories.ifEmpty { listOf(0L) }.forEach {
                        database.novel_categoriesQueries.addNovel(novelId = newNovel._id, categoryId = it)
                    }
                } else {
                    database.novel_categoriesQueries.addNovel(novelId = newNovel._id, categoryId = 0)
                }
                if (options.removeOld && from._id != newNovel._id) {
                    novels.setFavorite(favorite = false, dateAdded = from.date_added, id = from._id)
                    database.novel_categoriesQueries.removeNovel(from._id)
                }
            }
        }
        return newNovel._id
    }

    private fun copyProgress(fromId: Long, toId: Long) {
        val chaptersQ = database.novel_chaptersQueries
        val old = chaptersQ.getByNovelId(fromId).executeAsList()
        val new = chaptersQ.getByNovelId(toId).executeAsList()
        if (old.isEmpty() || new.isEmpty()) return

        val oldNumbers = old.associateWith { numberOf(it) }
        val newNumbers = new.associateWith { numberOf(it) }
        val numbered = oldNumbers.values.count { it != null } >= old.size / 2 &&
            newNumbers.values.count { it != null } >= new.size / 2

        // Read: everything up to the furthest chapter read in the old source.
        val readIds = if (numbered) {
            val maxRead = old.filter { it.read }.mapNotNull { oldNumbers[it] }.maxOrNull()
            if (maxRead == null) emptyList() else new.filter { (newNumbers[it] ?: Double.MAX_VALUE) <= maxRead }.map { it._id }
        } else {
            val lastReadIndex = old.indexOfLast { it.read }
            new.take(lastReadIndex + 1).map { it._id }
        }
        if (readIds.isNotEmpty()) chaptersQ.setRead(read = true, ids = readIds)

        // Bookmarks, partial progress and history: matched chapter by chapter.
        val history = database.novel_historyQueries.getForNovel(fromId).executeAsList().associateBy { it.chapter_id }
        old.forEachIndexed { index, chapter ->
            val match = matchChapter(chapter, index, oldNumbers[chapter], new, newNumbers, numbered) ?: return@forEachIndexed
            if (chapter.bookmark) chaptersQ.setBookmark(bookmark = true, ids = listOf(match._id))
            if (!chapter.read && chapter.last_read_progress > 0.0) {
                chaptersQ.setProgressOnly(progress = chapter.last_read_progress, id = match._id)
            }
            history[chapter._id]?.let {
                database.novel_historyQueries.setExact(chapterId = match._id, lastRead = it.last_read, timeRead = it.time_read)
            }
        }
    }

    private fun matchChapter(
        chapter: Novel_chapters,
        index: Int,
        number: Double?,
        new: List<Novel_chapters>,
        newNumbers: Map<Novel_chapters, Double?>,
        numbered: Boolean,
    ): Novel_chapters? {
        if (numbered && number != null) return new.firstOrNull { newNumbers[it] == number }
        val name = normalize(chapter.name)
        return new.firstOrNull { normalize(it.name) == name } ?: new.getOrNull(index)
    }

    companion object {
        private val NUMBER = Regex("""(?i)(?:chapter|ch\.?|episode|ep\.?|第)\s*(\d+(?:\.\d+)?)""")
        private val ANY_NUMBER = Regex("""(\d+(?:\.\d+)?)""")

        fun numberOf(chapter: Novel_chapters): Double? {
            if (chapter.chapter_number >= 0) return chapter.chapter_number
            return (NUMBER.find(chapter.name) ?: ANY_NUMBER.find(chapter.name))?.groupValues?.get(1)?.toDoubleOrNull()
        }

        fun normalize(text: String): String =
            text.lowercase().replace(Regex("""[^\p{L}\p{N}]+"""), " ").trim()

        /** Word overlap between two normalised titles, 0.0 to 1.0. */
        fun similarity(a: String, b: String): Double {
            if (a.isEmpty() || b.isEmpty()) return 0.0
            if (a.contains(b) || b.contains(a)) return 0.9
            val wa = a.split(' ').toSet()
            val wb = b.split(' ').toSet()
            return wa.intersect(wb).size.toDouble() / wa.union(wb).size
        }
    }
}
