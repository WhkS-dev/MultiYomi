package multiyomi.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import cafe.adriel.voyager.core.model.StateScreenModel
import cafe.adriel.voyager.core.model.rememberScreenModel
import cafe.adriel.voyager.core.model.screenModelScope
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.domain.extension.anime.interactor.GetAnimeExtensionLanguages
import eu.kanade.domain.extension.manga.interactor.GetMangaExtensionLanguages
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.more.settings.widget.SwitchPreferenceWidget
import eu.kanade.presentation.util.Screen
import eu.kanade.tachiyomi.util.system.LocaleHelper
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import multiyomi.novel.NovelLanguages
import multiyomi.novel.NovelPluginManager
import tachiyomi.core.common.preference.getAndSet
import tachiyomi.core.common.util.lang.launchIO
import tachiyomi.presentation.core.components.ListGroupHeader
import tachiyomi.presentation.core.components.material.Scaffold
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

/**
 * Chooses which languages of extensions and sources are shown, for anime, manga and novels at once
 * (they share Aniyomi's "source_languages" preference). Opened from Settings → Browse and from the
 * extensions tabs' filter menu.
 */
class ExtensionLanguagesScreen : Screen() {

    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val context = LocalContext.current
        val screenModel = rememberScreenModel { ExtensionLanguagesScreenModel() }
        val state by screenModel.state.collectAsState()

        Scaffold(
            topBar = { scrollBehavior ->
                AppBar(
                    title = "Extension languages",
                    navigateUp = navigator::pop,
                    scrollBehavior = scrollBehavior,
                )
            },
        ) { contentPadding ->
            LazyColumn(contentPadding = contentPadding) {
                item(key = "info") {
                    Text(
                        text = "Only extensions and sources in the languages switched on here are shown in Browse. " +
                            "Installed extensions always stay in their list.",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier
                            .padding(horizontal = 16.dp, vertical = 8.dp)
                            .alpha(0.7f),
                    )
                }
                item(key = "quick") {
                    Row(Modifier.padding(horizontal = 8.dp)) {
                        TextButton(onClick = screenModel::enableAll) { Text("Show all") }
                        TextButton(onClick = screenModel::englishOnly) { Text("English only") }
                    }
                }
                item(key = "header") { ListGroupHeader(text = "Languages") }
                items(state.languages, key = { it.code }) { language ->
                    SwitchPreferenceWidget(
                        title = LocaleHelper.getSourceDisplayName(language.code, context),
                        subtitle = language.types.joinToString(" · "),
                        checked = language.code in state.enabled,
                        onCheckedChanged = { screenModel.toggle(language.code) },
                    )
                }
            }
        }
    }
}

@Immutable
data class ExtensionLanguage(
    val code: String,
    /** Which kinds of extension offer this language: "Novels", "Manga", "Anime". */
    val types: List<String>,
)

@Immutable
data class ExtensionLanguagesState(
    val languages: List<ExtensionLanguage> = emptyList(),
    val enabled: Set<String> = emptySet(),
)

class ExtensionLanguagesScreenModel(
    getMangaLanguages: GetMangaExtensionLanguages = Injekt.get(),
    getAnimeLanguages: GetAnimeExtensionLanguages = Injekt.get(),
    private val novelManager: NovelPluginManager = Injekt.get(),
    private val preferences: SourcePreferences = Injekt.get(),
) : StateScreenModel<ExtensionLanguagesState>(ExtensionLanguagesState()) {

    init {
        // Make sure novel languages are known even if Browse hasn't loaded the repositories yet.
        if (novelManager.lastAvailable.value == null) {
            screenModelScope.launchIO { runCatching { novelManager.fetchAvailable() } }
        }
        screenModelScope.launch {
            val novelLanguages = combine(novelManager.lastAvailable, novelManager.installed) { available, installed ->
                (available?.plugins.orEmpty().map { it.info.lang } + installed.map { it.lang })
                    .map(NovelLanguages::code)
                    .toSet()
            }
            combine(
                novelLanguages,
                getMangaLanguages.subscribe().map { it.toSet() }.catch { emit(emptySet()) },
                getAnimeLanguages.subscribe().map { it.toSet() }.catch { emit(emptySet()) },
                preferences.enabledLanguages().changes(),
            ) { novel, manga, anime, enabled ->
                // Languages switched on with no extension right now stay listed so they can be switched off.
                val all = (novel + manga + anime + enabled).sortedWith(LocaleHelper.comparator)
                ExtensionLanguagesState(
                    languages = all.map { code ->
                        ExtensionLanguage(
                            code = code,
                            types = buildList {
                                if (code in novel) add("Novels")
                                if (code in manga) add("Manga")
                                if (code in anime) add("Anime")
                            },
                        )
                    },
                    enabled = enabled,
                )
            }.collect { mutableState.value = it }
        }
    }

    fun toggle(code: String) {
        preferences.enabledLanguages().getAndSet { enabled -> if (code in enabled) enabled - code else enabled + code }
    }

    fun enableAll() {
        preferences.enabledLanguages().set(state.value.languages.map { it.code }.toSet())
    }

    fun englishOnly() {
        preferences.enabledLanguages().set(setOf("en"))
    }
}
