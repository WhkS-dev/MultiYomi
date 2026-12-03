package multiyomi.novel.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import kotlinx.serialization.Serializable
import multiyomi.novel.source.NovelJson
import tachiyomi.core.common.preference.PreferenceStore
import tachiyomi.presentation.core.util.collectAsState
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

@Serializable
enum class ReaderTheme(val label: String, val background: Long, val text: Long) {
    Light("Light", 0xFFFFFFFF, 0xFF1F1F1F),
    Paper("Paper", 0xFFF4ECD8, 0xFF3B3125),
    Green("Green", 0xFFDCEBDD, 0xFF26352A),
    Gray("Gray", 0xFF3A3A3C, 0xFFD6D6D6),
    Dark("Dark", 0xFF1C1B1F, 0xFFCFCFCF),
    Black("Black", 0xFF000000, 0xFFB8B8B8),
    Custom("Custom", 0xFFFFFFFF, 0xFF000000),
}

@Serializable
enum class ReaderFont(val label: String, val css: String) {
    Serif("Serif", "Georgia, 'Noto Serif', serif"),
    Sans("Sans", "Roboto, 'Noto Sans', sans-serif"),
    Mono("Mono", "'Roboto Mono', monospace"),
    Condensed("Condensed", "'Roboto Condensed', sans-serif-condensed, sans-serif"),
}

@Serializable
enum class ReaderAlign(val label: String, val css: String) {
    Start("Left", "left"),
    Justify("Justify", "justify"),
    Center("Center", "center"),
}

@Serializable
enum class ReaderMode(val label: String, val description: String) {
    Webnovel("Webnovel", "Each chapter ends with a stop; tap the ↓ button or pull up to open the next one"),
    Paged("Page flip", "Turn pages like a book; the last page moves to the next chapter"),
    Scroll("Scroll + buttons", "Scroll within a chapter; change chapters with the buttons"),
}

/** All reader appearance and behaviour settings, saved together as JSON. */
@Immutable
@Serializable
data class NovelReaderSettings(
    val theme: ReaderTheme = ReaderTheme.Paper,
    val customBackground: String = "#FFFFFF",
    val customText: String = "#000000",
    val font: ReaderFont = ReaderFont.Serif,
    val fontSize: Int = 18,
    val lineHeight: Float = 1.7f,
    val paragraphSpacing: Float = 0.9f,
    val margin: Int = 20,
    val align: ReaderAlign = ReaderAlign.Start,
    val mode: ReaderMode = ReaderMode.Webnovel,
    val keepScreenOn: Boolean = true,
    val volumeKeys: Boolean = false,
    val fullscreen: Boolean = true,
    val showProgress: Boolean = true,
) {
    val backgroundColor: Color
        get() = if (theme == ReaderTheme.Custom) parseColor(customBackground) ?: Color.White else Color(theme.background)

    val textColor: Color
        get() = if (theme == ReaderTheme.Custom) parseColor(customText) ?: Color.Black else Color(theme.text)

    /** Changes that need the chapter page to be rebuilt. */
    val pageKey: String
        get() = listOf(theme, customBackground, customText, font, fontSize, lineHeight, paragraphSpacing, margin, align, mode)
            .joinToString("|")

    companion object {
        fun parseColor(hex: String): Color? {
            val clean = hex.trim().removePrefix("#")
            val value = clean.toLongOrNull(16) ?: return null
            return when (clean.length) {
                6 -> Color(0xFF000000 or value)
                8 -> Color(value)
                else -> null
            }
        }
    }
}

private const val PREF_KEY = "multiyomi_reader_settings"

private fun preference() = Injekt.get<PreferenceStore>().getString(PREF_KEY, "")

fun loadReaderSettings(raw: String): NovelReaderSettings =
    raw.takeIf { it.isNotBlank() }
        ?.let { runCatching { NovelJson.decodeFromString(NovelReaderSettings.serializer(), it) }.getOrNull() }
        ?: NovelReaderSettings()

fun saveReaderSettings(settings: NovelReaderSettings) {
    preference().set(NovelJson.encodeToString(NovelReaderSettings.serializer(), settings))
}

@Composable
fun rememberReaderSettings(): NovelReaderSettings {
    val pref = remember { preference() }
    val raw by pref.collectAsState()
    return remember(raw) { loadReaderSettings(raw) }
}
