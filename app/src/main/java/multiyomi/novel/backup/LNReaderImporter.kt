package multiyomi.novel.backup

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import multiyomi.novel.NovelPluginManager
import multiyomi.novel.source.NovelJson
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.zip.ZipInputStream

/*
 * Reads LNReader backups (a zip with Version.json, Category.json, Setting.json and one
 * NovelAndChapters/<id>.json per novel). LNReader plugin ids are the same as ours, so
 * imported novels work with the same plugins once installed.
 */

@Serializable
private data class LnNovel(
    val id: Int = 0,
    val path: String,
    val pluginId: String,
    val name: String,
    val cover: String? = null,
    val summary: String? = null,
    val author: String? = null,
    val artist: String? = null,
    val status: String? = null,
    val genres: String? = null,
    @SerialName("inLibrary") val inLibrary: Int = 0,
    @SerialName("isLocal") val isLocal: Int = 0,
    val chapters: List<LnChapter> = emptyList(),
)

@Serializable
private data class LnChapter(
    val id: Int = 0,
    val path: String,
    val name: String,
    val releaseTime: String? = null,
    val readTime: String? = null,
    val bookmark: Int = 0,
    val unread: Int = 1,
    val progress: Double? = null,
    val chapterNumber: Double? = null,
    val page: String? = null,
    val position: Int? = null,
)

@Serializable
private data class LnCategory(
    val id: Int = 0,
    val name: String,
    val sort: Int = 0,
    val novelIds: List<Int> = emptyList(),
)

class LNReaderImporter(
    private val context: Context,
    private val backups: NovelBackupManager,
    private val manager: NovelPluginManager,
) {
    suspend fun import(uri: Uri): RestoreResult {
        val (categories, novels) = withContext(Dispatchers.IO) { read(uri) }
        // Make sure the LNReader repo is there so missing plugins can be installed.
        runCatching { manager.addRepo(NovelPluginManager.LNREADER_REPO) }

        val namesByNovel = categories
            .flatMap { category -> category.novelIds.map { it to category.name } }
            .groupBy({ it.first }, { it.second })

        val converted = novels
            .filter { it.inLibrary != 0 && it.isLocal == 0 }
            .map { novel ->
                BackupNovel(
                    source = novel.pluginId,
                    path = novel.path,
                    title = novel.name,
                    author = novel.author,
                    artist = novel.artist,
                    description = novel.summary,
                    genre = novel.genres,
                    status = novel.status,
                    cover = novel.cover,
                    favorite = true,
                    dateAdded = System.currentTimeMillis(),
                    categories = namesByNovel[novel.id].orEmpty().filterNot { it == "Default" },
                    chapters = novel.chapters
                        .sortedWith(compareBy({ it.position ?: Int.MAX_VALUE }, { it.id }))
                        .mapIndexed { index, c ->
                            BackupChapter(
                                path = c.path,
                                name = c.name,
                                number = c.chapterNumber ?: -1.0,
                                order = index.toLong(),
                                page = c.page,
                                releaseTime = c.releaseTime,
                                read = c.unread == 0,
                                bookmark = c.bookmark != 0,
                                // LNReader stores progress as a percentage
                                progress = ((c.progress ?: 0.0) / 100.0).coerceIn(0.0, 1.0),
                                lastRead = c.readTime?.let(::parseTime),
                            )
                        },
                )
            }
        val categoryList = categories
            .filterNot { it.name == "Default" }
            .map { BackupCategory(it.name, it.sort.toLong()) }
        return backups.writeNovels(categoryList, converted, reinstall = emptySet())
    }

    private fun read(uri: Uri): Pair<List<LnCategory>, List<LnNovel>> {
        val categories = mutableListOf<LnCategory>()
        val novels = mutableListOf<LnNovel>()
        val input = context.contentResolver.openInputStream(uri) ?: error("Could not open the backup file")
        ZipInputStream(input.buffered()).use { zip ->
            generateSequence { zip.nextEntry }.forEach { entry ->
                val name = entry.name.substringAfterLast("/").let { if (entry.name.contains("NovelAndChapters/")) "novel" else it }
                when {
                    entry.isDirectory -> Unit
                    name == "Category.json" -> runCatching {
                        categories += NovelJson.decodeFromString(ListSerializer(LnCategory.serializer()), zip.readBytes().decodeToString())
                    }
                    name == "novel" && entry.name.endsWith(".json") -> runCatching {
                        novels += NovelJson.decodeFromString(LnNovel.serializer(), zip.readBytes().decodeToString())
                    }
                }
            }
        }
        if (novels.isEmpty()) error("No novels found. Is this an LNReader backup (.zip)?")
        return categories to novels
    }

    private fun parseTime(text: String): Long? {
        listOf("yyyy-MM-dd HH:mm:ss", "yyyy-MM-dd'T'HH:mm:ss", "yyyy-MM-dd").forEach { pattern ->
            runCatching { SimpleDateFormat(pattern, Locale.US).parse(text)?.time }.getOrNull()?.let { return it }
        }
        return text.toLongOrNull()
    }
}
