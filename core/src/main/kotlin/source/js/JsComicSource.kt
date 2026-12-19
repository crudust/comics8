package com.comics8.core.source.js

import com.comics8.core.model.ArtistRef
import com.comics8.core.model.EpisodeItem
import com.comics8.core.model.EpisodePage
import com.comics8.core.model.ListingPage
import com.comics8.core.model.ToonItem
import com.comics8.core.source.ComicSource
import com.comics8.core.source.NotificationMode
import com.comics8.core.source.ProgressDisplay
import com.comics8.core.source.RequestPolicy
import com.comics8.core.source.SearchQuery
import com.comics8.core.source.SearchSuggestion
import com.comics8.core.source.SourceCatalog
import com.comics8.core.source.SourceConfig
import com.comics8.core.source.SourceHttp
import com.comics8.core.source.SourceKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible

class JsComicSource private constructor(
    private val engine: JsEngine,
    private val handle: JsSourceHandle,
    private val script: String,
    private val fileName: String,
) : ComicSource {
    override val id: String = handle.id
    override val displayName: String = handle.displayName
    override val origin: String = handle.origin
    override val catalogs: List<SourceCatalog> = handle.catalogs
    override val defaultPolicy: RequestPolicy = handle.defaultPolicy
    override val searchPlaceholder: String = handle.searchPlaceholder
    override val kind: SourceKind = SourceKind.REMOTE
    override val hostApiLevel: Int = handle.apiLevel
    override val notificationMode: NotificationMode = handle.notificationMode
    override val episodePageSize: Int = handle.episodePageSize
    override val emptyListingOk: Boolean = handle.emptyListingOk
    override val emptyEpisodesOk: Boolean = handle.emptyEpisodesOk
    override val defaultLanguage: String? = handle.defaultLanguage
    override val progressDisplay: ProgressDisplay = handle.progressDisplay

    private val laneLock = Any()
    @Volatile private var hookHandleCache: JsSourceHandle? = null
    @Volatile private var backgroundHandleCache: JsSourceHandle? = null
    @Volatile private var lastConfig: SourceConfig? = null

    internal val isHookLaneInitialized: Boolean
        get() = hookHandleCache != null

    private fun createLaneHandle(): JsSourceHandle =
        engine.load(script, fileName).also { created ->
            lastConfig?.let { engine.applyConfig(created, it) }
        }

    private fun hookHandle(): JsSourceHandle {
        hookHandleCache?.let { return it }
        return synchronized(laneLock) {
            hookHandleCache ?: createLaneHandle().also { hookHandleCache = it }
        }
    }

    private fun backgroundHandle(): JsSourceHandle {
        backgroundHandleCache?.let { return it }
        return synchronized(laneLock) {
            backgroundHandleCache ?: createLaneHandle().also { backgroundHandleCache = it }
        }
    }

    override suspend fun loadListing(catalogId: String, page: Int, http: SourceHttp): ListingPage =
        runInterruptible(Dispatchers.IO) {
            engine.callListing(handle, http, catalogId, page)
        }

    override suspend fun search(query: SearchQuery, http: SourceHttp): List<ToonItem> =
        runInterruptible(Dispatchers.IO) {
            engine.callSearch(handle, http, query)
        }

    override suspend fun suggest(query: SearchQuery, http: SourceHttp): List<SearchSuggestion> =
        runInterruptible(Dispatchers.IO) {
            engine.callSuggest(handle, http, query)
        }

    override suspend fun loadEpisodes(item: ToonItem, page: Int, http: SourceHttp): EpisodePage =
        runInterruptible(Dispatchers.IO) {
            engine.callEpisodes(handle, http, item, page)
        }

    override suspend fun loadEpisodesBackground(item: ToonItem, page: Int, http: SourceHttp): EpisodePage =
        runInterruptible(Dispatchers.IO) {
            engine.callEpisodes(backgroundHandle(), http, item, page)
        }

    override suspend fun resolveImages(episode: EpisodeItem, item: ToonItem, http: SourceHttp): List<String> =
        runInterruptible(Dispatchers.IO) {
            engine.callImages(handle, http, episode, item)
        }

    private val ownsHostCache = BoundedLruCache<String, Boolean>(OWNS_HOST_CACHE_MAX)
    private val imageRefererCache = BoundedLruCache<String, String>(URL_CACHE_MAX)
    private val imageFallbacksCache = BoundedLruCache<String, List<String>>(URL_CACHE_MAX)
    private val useProxyCache = BoundedLruCache<String, Boolean>(URL_CACHE_MAX)

    override fun imageFallbacks(url: String): List<String> {
        if (url.isBlank() || !handle.hasFunction("imageFallbacks")) return emptyList()
        return imageFallbacksCache.getOrPut(url) {
            engine.callStringList(hookHandle(), "imageFallbacks", it)
        }
    }

    override fun imageReferer(url: String): String {
        val fallback = defaultPolicy.referer ?: origin
        if (url.isBlank() || !handle.hasFunction("imageReferer")) return fallback
        return imageRefererCache.getOrPut(url) {
            engine.callString(hookHandle(), "imageReferer", it) ?: fallback
        }
    }

    override fun coverUrl(toonId: String): String? {
        if (!handle.hasFunction("coverUrl")) return null
        return engine.callString(hookHandle(), "coverUrl", toonId)
    }

    override fun ownsHost(host: String): Boolean {
        val key = host.lowercase().trim().trim('.')
        if (key.isEmpty()) return false
        val originHost = handle.originHost
        if (originHost != null) {
            val normalizedOrigin = originHost.removePrefix("www.")
            val normalizedKey = key.removePrefix("www.")
            if (normalizedKey == normalizedOrigin || normalizedKey.endsWith(".$normalizedOrigin")) {
                return true
            }
        }
        if (!handle.hasFunction("ownsHost")) return false
        return ownsHostCache.getOrPut(key) {
            engine.callBoolean(hookHandle(), "ownsHost", it, default = false)
        }
    }

    override fun useProxy(url: String): Boolean {
        if (url.isBlank() || !handle.hasFunction("useProxy")) return true
        return useProxyCache.getOrPut(url) {
            engine.callBoolean(hookHandle(), "useProxy", it, default = true)
        }
    }

    override fun resolveParent(
        item: ToonItem,
        choice: ArtistRef,
        entryEpisodeId: String?,
    ): ToonItem? {
        val target = if (handle.hasFunction("resolveParent")) hookHandle() else handle
        return engine.callResolveParent(target, item, choice, entryEpisodeId)
    }

    override fun supportsChapterNotifications(item: ToonItem): Boolean {
        val target = if (handle.hasFunction("supportsChapterNotifications")) hookHandle() else handle
        return engine.callSupportsChapterNotifications(
            target,
            item,
            default = notificationMode != NotificationMode.NONE,
        )
    }

    override fun notificationCandidates(favorites: List<ToonItem>): List<ToonItem> {
        val target = if (handle.hasFunction("notificationCandidates")) hookHandle() else handle
        return engine.callNotificationCandidates(target, favorites)
    }

    override fun applyConfig(config: SourceConfig) {
        synchronized(laneLock) {
            lastConfig = config
            engine.applyConfig(handle, config)
            hookHandleCache?.let { engine.applyConfig(it, config) }
            backgroundHandleCache?.let { engine.applyConfig(it, config) }
        }
        imageRefererCache.clear()
        imageFallbacksCache.clear()
        useProxyCache.clear()
    }

    private class BoundedLruCache<K : Any, V : Any>(
        private val maxEntries: Int,
    ) {
        private val lock = Any()
        private val map = object : LinkedHashMap<K, V>(16, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<K, V>?): Boolean =
                size > maxEntries
        }

        fun get(key: K): V? = synchronized(lock) { map[key] }

        fun put(key: K, value: V): V = synchronized(lock) {
            map.putIfAbsent(key, value) ?: value
        }

        inline fun getOrPut(key: K, compute: (K) -> V): V {
            get(key)?.let { return it }
            val computed = compute(key)
            return put(key, computed)
        }

        fun clear() = synchronized(lock) { map.clear() }
    }

    companion object {
        private const val OWNS_HOST_CACHE_MAX = 256
        private const val URL_CACHE_MAX = 512

        fun fromScript(
            script: String,
            fileName: String = "<source.js>",
            engine: JsEngine = JsEngine(),
        ): JsComicSource = JsComicSource(
            engine = engine,
            handle = engine.load(script, fileName),
            script = script,
            fileName = fileName,
        )
    }
}
