package multiyomi.novel.source

import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.ints.shouldBeGreaterThan
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.jupiter.api.Tag
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import java.util.concurrent.TimeUnit

/**
 * Live end-to-end check against real sites: downloads a plugin from the official
 * LNReader repository and runs browse -> search -> details -> chapter.
 *
 * Needs internet. Run from Android Studio (green arrow) or:
 *   gradlew :source-novel:testDebugUnitTest --tests "*NovelPluginSmokeTest*"
 */
@Tag("network")
class NovelPluginSmokeTest {

    private val client = OkHttpClient.Builder()
        .callTimeout(60, TimeUnit.SECONDS)
        .build()

    @ParameterizedTest
    // Add plugin ids here to check them. Dropped: novelhall (site now redirects
    // to www. and the plugin's search/novel pages land on the homepage).
    @ValueSource(strings = ["novelbin"])
    fun `plugin works end to end`(pluginId: String) = runBlocking<Unit> {
        val repo = NovelPluginRepository(client)
        val info = repo.fetchIndex(NovelPluginRepository.LNREADER_REPO).first { it.id == pluginId }
        println("== ${info.name} ${info.version} (${info.site})")

        val plugin = JsNovelPlugin.load(
            pluginId = info.id,
            code = repo.downloadCode(info),
            client = client,
            log = { level, message -> println("[js:$level] $message") },
        )
        plugin.use {
            val popular = it.popularNovels(page = 1)
            println("popular: ${popular.size} -> ${popular.take(3).map(NovelItem::name)}")
            popular.shouldNotBeEmpty()

            val query = popular.first().name.split(" ").first { word -> word.length > 3 }
            val results = it.searchNovels(query, page = 1)
            println("search '$query': ${results.size} -> ${results.take(3).map(NovelItem::name)}")

            println("first novel path: '${popular.first().path}'")
            val novel = it.parseNovel(popular.first().path)
            var chapters = novel.chapters
            if (chapters.isEmpty() && (novel.totalPages ?: 0) > 0) {
                chapters = it.parsePage(novel.path, "1").chapters
            }
            println("novel: ${novel.name} by ${novel.author} [${novel.status}], ${chapters.size} chapters")
            chapters.shouldNotBeEmpty()

            val text = it.parseChapter(chapters.first().path)
            println("chapter '${chapters.first().name}': ${text.length} chars of HTML")
            text.length shouldBeGreaterThan 200
        }
    }
}
