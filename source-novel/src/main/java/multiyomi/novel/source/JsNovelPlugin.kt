package multiyomi.novel.source

import com.dokar.quickjs.QuickJs
import com.dokar.quickjs.binding.asyncFunction
import com.dokar.quickjs.binding.function
import com.dokar.quickjs.evaluate
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.JsonElement
import okhttp3.OkHttpClient
import java.io.Closeable

/**
 * One loaded LNReader-format plugin, running in its own QuickJS instance.
 *
 * Calls are serialised with a mutex because a QuickJS runtime is single-threaded.
 * Close the plugin when it is no longer needed to free the native runtime.
 */
class JsNovelPlugin private constructor(
    val pluginId: String,
    val meta: NovelPluginMeta,
    private val js: QuickJs,
) : Closeable {

    private val mutex = Mutex()

    suspend fun popularNovels(
        page: Int,
        showLatestNovels: Boolean = false,
        filters: JsonElement? = null,
    ): List<NovelItem> {
        val filterArg = filters?.toString() ?: "__defaultFilters()"
        return callList(
            "__plugin.popularNovels($page, { showLatestNovels: $showLatestNovels, filters: $filterArg })",
            NovelItem.serializer(),
        )
    }

    suspend fun searchNovels(query: String, page: Int): List<NovelItem> =
        callList("__plugin.searchNovels(${query.js()}, $page)", NovelItem.serializer())

    suspend fun parseNovel(path: String): SourceNovel =
        callObject("__plugin.parseNovel(${path.js()})", SourceNovel.serializer())
            ?: throw NovelPluginException("$pluginId: parseNovel returned nothing for $path")

    suspend fun parsePage(path: String, page: String): SourcePage {
        if (!meta.supportsPages) return SourcePage()
        return callObject("__plugin.parsePage(${path.js()}, ${page.js()})", SourcePage.serializer())
            ?: SourcePage()
    }

    /** Returns the chapter body as HTML. */
    suspend fun parseChapter(path: String): String =
        callObject("__plugin.parseChapter(${path.js()})", String.serializer()).orEmpty()

    /** Absolute URL for a novel or chapter path, for WebView and sharing. */
    suspend fun resolveUrl(path: String, isNovel: Boolean): String {
        val fromPlugin = callObject(
            "(typeof __plugin.resolveUrl === 'function' ? __plugin.resolveUrl(${path.js()}, $isNovel) : null)",
            String.serializer(),
        )
        if (!fromPlugin.isNullOrBlank()) return fromPlugin
        if (path.startsWith("http://") || path.startsWith("https://")) return path
        return meta.site.trimEnd('/') + "/" + path.trimStart('/')
    }

    override fun close() {
        js.close()
    }

    private suspend fun <T> callList(
        expression: String,
        serializer: kotlinx.serialization.KSerializer<T>,
    ): List<T> = callObject(expression, ListSerializer(serializer)).orEmpty()

    private suspend fun <T> callObject(
        expression: String,
        serializer: kotlinx.serialization.KSerializer<T>,
    ): T? {
        val raw = mutex.withLock {
            try {
                js.evaluate<String>("JSON.stringify((await ($expression)) ?? null)")
            } catch (e: Throwable) {
                throw NovelPluginException("$pluginId: ${e.message ?: e::class.simpleName}", e)
            }
        }
        if (raw == "null") return null
        return NovelJson.decodeFromString(serializer, raw)
    }

    companion object {
        private const val RESOURCE_DIR = "/multiyomi/novel"

        const val DEFAULT_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"

        /**
         * Starts a QuickJS runtime, installs the host APIs and evaluates [code]
         * (the compiled CommonJS plugin file from a repository).
         */
        suspend fun load(
            pluginId: String,
            code: String,
            client: OkHttpClient,
            userAgent: () -> String = { DEFAULT_USER_AGENT },
            storage: NovelPluginStorage = InMemoryNovelPluginStorage(),
            log: (level: String, message: String) -> Unit = { _, _ -> },
            jobDispatcher: CoroutineDispatcher = Dispatchers.Default,
        ): JsNovelPlugin {
            val js = QuickJs.create(jobDispatcher)
            try {
                val http = HostFetch(client, userAgent)

                js.function("__hostLog") { args ->
                    log(args.getOrNull(0)?.toString() ?: "log", args.getOrNull(1)?.toString().orEmpty())
                    null
                }
                js.asyncFunction("__hostSleep") { args ->
                    delay((args.getOrNull(0) as? Number)?.toLong() ?: 0L)
                    null
                }
                js.asyncFunction("__hostFetch") { args ->
                    val request = NovelJson.decodeFromString(HostRequest.serializer(), args[0] as String)
                    val response = http.execute(request)
                    log(
                        "http",
                        "${request.method} ${request.url} -> ${response.status}" +
                            (if (response.url != request.url) " (now ${response.url})" else "") +
                            ", ${response.body.length} chars",
                    )
                    NovelJson.encodeToString(HostResponse.serializer(), response)
                }
                js.function("__storageGet") { args -> storage.get(pluginId, args[0] as String) }
                js.function("__storageSet") { args ->
                    storage.set(pluginId, args[0] as String, args[1] as String)
                    null
                }
                js.function("__storageDelete") { args ->
                    storage.delete(pluginId, args[0] as String)
                    null
                }
                js.function("__storageKeys") { _ ->
                    NovelJson.encodeToString(ListSerializer(String.serializer()), storage.keys(pluginId))
                }

                // Order matters: prelude (atob, TextDecoder, console) -> bundled libraries -> host APIs
                js.evaluate<Any?>(readResource("prelude.js") + "\n;undefined", filename = "prelude.js")

                val runtime = readResource("runtime.js")
                if (runtime == null) {
                    log("warn", "runtime.js is missing; plugins that use cheerio or dayjs will fail. Run `npm run build` in source-novel/js.")
                } else {
                    js.evaluate<Any?>("$runtime\n;undefined", filename = "runtime.js")
                }
                js.evaluate<Any?>(
                    readResource("bootstrap.js") + "\n;undefined",
                    filename = "bootstrap.js",
                )

                js.evaluate<Any?>(wrapPlugin(code), filename = "$pluginId.js")

                val metaJson = js.evaluate<String>(META_SCRIPT)
                val meta = NovelJson.decodeFromString(NovelPluginMeta.serializer(), metaJson)
                return JsNovelPlugin(pluginId, meta, js)
            } catch (e: Throwable) {
                js.close()
                throw if (e is NovelPluginException) e else NovelPluginException("Could not load plugin $pluginId: ${e.message}", e)
            }
        }

        private fun wrapPlugin(code: String): String = buildString {
            appendLine("(function () {")
            appendLine("var module = { exports: {} }; var exports = module.exports;")
            appendLine(code)
            appendLine(";var p = module.exports && module.exports.default ? module.exports.default : module.exports;")
            appendLine("if (!p || typeof p.popularNovels !== 'function') throw new Error('File does not export an LNReader plugin');")
            appendLine("globalThis.__plugin = p;")
            appendLine("})();")
            appendLine("globalThis.__defaultFilters = function () {")
            appendLine("  var f = __plugin.filters || {}, out = {};")
            appendLine("  for (var k in f) out[k] = { type: f[k].type, value: f[k].value };")
            appendLine("  return out;")
            appendLine("};")
            append("undefined")
        }

        private val META_SCRIPT = """
            JSON.stringify({
              id: String(__plugin.id),
              name: String(__plugin.name),
              site: String(__plugin.site || ''),
              version: String(__plugin.version || '0'),
              filters: __plugin.filters || null,
              supportsPages: typeof __plugin.parsePage === 'function',
              imageRequestInit: __plugin.imageRequestInit || null
            })
        """.trimIndent()

        private fun readResource(name: String): String? =
            JsNovelPlugin::class.java.getResourceAsStream("$RESOURCE_DIR/$name")
                ?.bufferedReader()
                ?.use { it.readText() }

        private fun String.js(): String = NovelJson.encodeToString(String.serializer(), this)
    }
}
