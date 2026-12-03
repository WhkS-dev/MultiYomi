package multiyomi.novel.source

import java.util.concurrent.ConcurrentHashMap

/**
 * Backing store for a plugin's `@libs/storage`. Values are opaque JSON strings
 * written by the JavaScript side. The app will provide a persistent version.
 */
interface NovelPluginStorage {
    fun get(pluginId: String, key: String): String?
    fun set(pluginId: String, key: String, value: String)
    fun delete(pluginId: String, key: String)
    fun keys(pluginId: String): List<String>
}

class InMemoryNovelPluginStorage : NovelPluginStorage {
    private val data = ConcurrentHashMap<String, ConcurrentHashMap<String, String>>()

    private fun bucket(pluginId: String) = data.getOrPut(pluginId) { ConcurrentHashMap() }

    override fun get(pluginId: String, key: String): String? = bucket(pluginId)[key]
    override fun set(pluginId: String, key: String, value: String) { bucket(pluginId)[key] = value }
    override fun delete(pluginId: String, key: String) { bucket(pluginId).remove(key) }
    override fun keys(pluginId: String): List<String> = bucket(pluginId).keys.toList()
}
