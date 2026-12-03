package multiyomi.novel

import android.content.Context
import multiyomi.novel.source.NovelPluginStorage

/** Persists each plugin's `@libs/storage` in its own SharedPreferences file. */
class PrefsNovelPluginStorage(private val context: Context) : NovelPluginStorage {

    private fun prefs(pluginId: String) =
        context.getSharedPreferences("novel_plugin_$pluginId", Context.MODE_PRIVATE)

    override fun get(pluginId: String, key: String): String? = prefs(pluginId).getString(key, null)

    override fun set(pluginId: String, key: String, value: String) {
        prefs(pluginId).edit().putString(key, value).apply()
    }

    override fun delete(pluginId: String, key: String) {
        prefs(pluginId).edit().remove(key).apply()
    }

    override fun keys(pluginId: String): List<String> = prefs(pluginId).all.keys.toList()

    fun clear(pluginId: String) {
        prefs(pluginId).edit().clear().apply()
    }
}
