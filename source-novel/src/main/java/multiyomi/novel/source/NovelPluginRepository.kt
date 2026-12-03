package multiyomi.novel.source

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import okhttp3.OkHttpClient
import okhttp3.Request

/** Reads LNReader plugin repositories and downloads plugin code. */
class NovelPluginRepository(private val client: OkHttpClient) {

    suspend fun fetchIndex(indexUrl: String): List<NovelPluginInfo> =
        NovelJson.decodeFromString(ListSerializer(NovelPluginInfo.serializer()), get(indexUrl))

    suspend fun downloadCode(plugin: NovelPluginInfo): String = get(plugin.url)

    private suspend fun get(url: String): String = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", JsNovelPlugin.DEFAULT_USER_AGENT)
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw NovelPluginException("HTTP ${response.code} while fetching $url")
            }
            response.body.string()
        }
    }

    companion object {
        /** The official LNReader plugin repository (plugin API v3). */
        const val LNREADER_REPO =
            "https://raw.githubusercontent.com/LNReader/lnreader-plugins/plugins/v3.0.0/.dist/plugins.min.json"
    }
}
