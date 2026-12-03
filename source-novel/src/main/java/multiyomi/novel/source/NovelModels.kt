package multiyomi.novel.source

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement

/** Lenient JSON used for everything that crosses the JavaScript boundary. */
val NovelJson = Json {
    ignoreUnknownKeys = true
    isLenient = true
    coerceInputValues = true
    explicitNulls = false
}

/** A novel as it appears in browse or search results. */
@Serializable
data class NovelItem(
    val name: String,
    val path: String,
    val cover: String? = null,
)

@Serializable
data class ChapterItem(
    val name: String,
    val path: String,
    val releaseTime: String? = null,
    val chapterNumber: Double? = null,
    /** Set by plugins that split their chapter list into pages. */
    val page: String? = null,
)

/** Full novel details, as returned by a plugin's parseNovel(). */
@Serializable
data class SourceNovel(
    val name: String,
    val path: String,
    val cover: String? = null,
    val genres: String? = null,
    val summary: String? = null,
    val author: String? = null,
    val artist: String? = null,
    val status: String? = null,
    val rating: Double? = null,
    val chapters: List<ChapterItem> = emptyList(),
    /** Only set by paged plugins; load the rest with [JsNovelPlugin.parsePage]. */
    val totalPages: Int? = null,
)

@Serializable
data class SourcePage(
    val chapters: List<ChapterItem> = emptyList(),
)

/** One entry of a plugin repository index (plugins.min.json). */
@Serializable
data class NovelPluginInfo(
    val id: String,
    val name: String,
    val site: String,
    val lang: String,
    val version: String,
    val url: String,
    val iconUrl: String? = null,
    val customJS: String? = null,
    val customCSS: String? = null,
)

/** Static information read from a loaded plugin. */
@Serializable
data class NovelPluginMeta(
    val id: String,
    val name: String,
    val site: String,
    val version: String,
    val filters: JsonElement? = null,
    val supportsPages: Boolean = false,
    val imageRequestInit: JsonElement? = null,
)

class NovelPluginException(message: String, cause: Throwable? = null) : Exception(message, cause)
