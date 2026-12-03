package multiyomi.novel

/**
 * LNReader repositories name languages in their own script ("Français", "日本語", "Multi").
 * Anime and manga extensions use codes ("fr", "ja", "all"), and so does the shared language
 * filter, so novel languages are mapped to the same codes.
 */
object NovelLanguages {

    private val codes = mapOf(
        "english" to "en",
        "multi" to "all",
        "arabic" to "ar", "العربية" to "ar",
        "bangla" to "bn", "bengali" to "bn", "বাংলা" to "bn",
        "chinese" to "zh", "中文, 汉语, 漢語" to "zh", "中文" to "zh",
        "french" to "fr", "français" to "fr",
        "indonesian" to "id", "bahasa indonesia" to "id",
        "japanese" to "ja", "日本語" to "ja",
        "korean" to "ko", "조선말, 한국어" to "ko", "한국어" to "ko",
        "polish" to "pl", "polski" to "pl",
        "portuguese" to "pt", "português" to "pt",
        "russian" to "ru", "русский" to "ru",
        "spanish" to "es", "español" to "es",
        "thai" to "th", "ไทย" to "th",
        "turkish" to "tr", "türkçe" to "tr",
        "ukrainian" to "uk", "українська" to "uk",
        "vietnamese" to "vi", "tiếng việt" to "vi",
    )

    /** Language code for a plugin's `lang` value; unknown names become "other". */
    fun code(lang: String): String {
        val key = lang.filterNot { it == '‎' || it == '‏' }.trim().lowercase()
        codes[key]?.let { return it }
        // Some third-party repositories already use codes.
        val looksLikeCode = key.length in 2..3 && key.all { it in 'a'..'z' }
        return if (looksLikeCode) key else "other"
    }
}
