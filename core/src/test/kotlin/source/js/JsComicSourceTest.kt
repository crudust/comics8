package com.comics8.core.source.js

import com.comics8.core.model.EpisodeItem
import com.comics8.core.model.ToonItem
import com.comics8.core.source.FetchSpec
import com.comics8.core.source.HostApi
import com.comics8.core.source.HttpResult
import com.comics8.core.source.RequestPolicy
import com.comics8.core.source.SearchQuery
import com.comics8.core.source.SourceConfig
import com.comics8.core.source.SourceHttp
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class JsComicSourceTest {
    @Test
    fun helloFixtureImplementsComicSourceAndStampsSourceId() {
        runBlocking {
            val source = loadHello()
            assertThat(source.id).isEqualTo("hello")
            assertThat(source.displayName).isEqualTo("Hello")
            assertThat(source.origin).isEqualTo("https://hello.test")
            assertThat(source.hostApiLevel).isEqualTo(HostApi.LEVEL)
            assertThat(source.catalogs.map { it.id }).containsExactly("LATEST")
            assertThat(source.ownsHost("hello.test")).isTrue()
            assertThat(source.ownsHost("other.test")).isFalse()
            assertThat(source.useProxy("https://hello.test/x")).isTrue()

            val html = """
                <html><body>
                <a class="item" href="/series/1" data-id="1" data-thumb="/thumbs/1.jpg">Hello One</a>
                <a class="item" href="/series/2" data-id="2" data-thumb="/thumbs/2.jpg">Hello Two</a>
                </body></html>
            """.trimIndent()
            val http = MapHttp(
                mapOf("https://hello.test/list?page=1" to html.toByteArray()),
            )
            val page = source.loadListing("LATEST", 1, http)
            assertThat(page.items).hasSize(2)
            assertThat(page.items[0].id).isEqualTo("1")
            assertThat(page.items[0].title).isEqualTo("Hello One")
            assertThat(page.items[0].sourceId).isEqualTo("hello")
            assertThat(page.items[0].href).isEqualTo("https://hello.test/series/1")
            assertThat(page.items[0].thumbUrl).isEqualTo("https://hello.test/thumbs/1.jpg")
            assertThat(page.items[1].sourceId).isEqualTo("hello")

            val episodes = source.loadEpisodes(page.items[0], 1, http)
            assertThat(episodes.items).hasSize(1)
            assertThat(episodes.items[0].wrId).isEqualTo("1")
            val images = source.resolveImages(episodes.items[0], page.items[0], http)
            assertThat(images).containsExactly("https://hello.test/img/1.jpg")
        }
    }

    @Test
    fun helloSearchUsesHostJson() {
        runBlocking {
            val source = loadHello()
            val json = """[{"id":"9","title":"Found","thumbUrl":"https://hello.test/t.jpg","href":"https://hello.test/9"}]"""
            val http = MapHttp(mapOf("https://hello.test/search?q=foo%20bar" to json.toByteArray()))
            val items = source.search(SearchQuery("foo bar"), http)
            assertThat(items).hasSize(1)
            assertThat(items[0].id).isEqualTo("9")
            assertThat(items[0].title).isEqualTo("Found")
            assertThat(items[0].sourceId).isEqualTo("hello")
        }
    }

    @Test
    fun backgroundEpisodesLaneDoesNotBlockForegroundResolveImagesOrHooks() = runBlocking {
        val script = """
            var source = {
              id: "lane-test",
              displayName: "LaneTest",
              apiLevel: 1,
              origin: "https://lane.test",
              loadListing: function () { return { items: [], pageInfo: { currentPage: 1, lastPage: 1 } }; },
              loadEpisodes: function () {
                var data = host.json(host.fetchText({ url: "https://lane.test/episodes" }));
                return { items: data.episodes, pageInfo: { currentPage: 1, lastPage: 1 } };
              },
              resolveImages: function () {
                return host.json(host.fetchText({ url: "https://lane.test/images" }));
              },
              imageReferer: function () { return "https://lane.test/"; },
              imageFallbacks: function (url) { return [url + "?fb=1"]; }
            };
        """.trimIndent()
        val source = JsComicSource.fromScript(script, "lane.js")
        val bgEntered = CountDownLatch(1)
        val releaseBg = CountDownLatch(1)
        val blockingHttp = object : SourceHttp {
            override fun fetch(spec: FetchSpec): HttpResult {
                if (spec.url.contains("/episodes")) {
                    bgEntered.countDown()
                    releaseBg.await(5, TimeUnit.SECONDS)
                    return HttpResult(200, emptyMap(), """{"episodes":[{"wrId":"ep1","title":"Ep1","href":"/ep/1"}]}""".toByteArray())
                }
                if (spec.url.contains("/images")) {
                    return HttpResult(200, emptyMap(), """["https://lane.test/img/99.jpg"]""".toByteArray())
                }
                error("unexpected url ${spec.url}")
            }

            override fun fetchText(spec: FetchSpec): String = fetch(spec).body.toString(Charsets.UTF_8)
            override fun isAccessible(url: String, policy: RequestPolicy): Boolean = true
        }
        val item = ToonItem(id = "1", title = "One", thumbUrl = "", href = "https://lane.test/series/1", sourceId = "lane-test")
        val ep = EpisodeItem(wrId = "1", title = "Ep1", date = null, thumbUrl = null, href = "https://lane.test/ep/1")

        val bgJob = async(Dispatchers.IO) {
            source.loadEpisodesBackground(item, 1, blockingHttp)
        }
        assertThat(bgEntered.await(3, TimeUnit.SECONDS)).isTrue()

        // While background lane is blocked on HTTP, foreground resolveImages and sync hooks complete immediately.
        val images = source.resolveImages(ep, item, blockingHttp)
        assertThat(images).containsExactly("https://lane.test/img/99.jpg")
        assertThat(source.imageReferer("https://lane.test/img/99.jpg")).isEqualTo("https://lane.test/")
        assertThat(source.imageFallbacks("https://lane.test/img/99.jpg")).containsExactly("https://lane.test/img/99.jpg?fb=1")

        releaseBg.countDown()
        assertThat(bgJob.await().items).hasSize(1)
    }

    @Test
    fun applyConfigPropagatesToLazyBackgroundAndHookLanes() = runBlocking {
        val script = """
            var activeLang = "default";
            var source = {
              id: "cfg-test",
              displayName: "CfgTest",
              apiLevel: 1,
              origin: "https://cfg.test",
              loadListing: function () { return { items: [], pageInfo: { currentPage: 1, lastPage: 1 } }; },
              loadEpisodes: function () { return { items: [{ wrId: activeLang, title: activeLang, href: "/ep" }], pageInfo: { currentPage: 1, lastPage: 1 } }; },
              resolveImages: function () { return ["https://cfg.test/" + activeLang + ".jpg"]; },
              imageReferer: function () { return "https://cfg.test/" + activeLang; },
              applyConfig: function (cfg) { activeLang = cfg.language || "default"; }
            };
        """.trimIndent()
        val source = JsComicSource.fromScript(script, "cfg.js")
        val dummyHttp = MapHttp(emptyMap())
        val item = ToonItem(id = "1", title = "One", thumbUrl = "", href = "https://cfg.test/1", sourceId = "cfg-test")

        source.applyConfig(SourceConfig(language = "korean"))
        val bgPage = source.loadEpisodesBackground(item, 1, dummyHttp)
        assertThat(bgPage.items.first().wrId).isEqualTo("korean")
        assertThat(source.imageReferer("https://cfg.test/a.jpg")).isEqualTo("https://cfg.test/korean")

        // Subsequent applyConfig updates already-initialized lanes and invalidates URL caches.
        source.applyConfig(SourceConfig(language = "english"))
        val bgPage2 = source.loadEpisodesBackground(item, 1, dummyHttp)
        assertThat(bgPage2.items.first().wrId).isEqualTo("english")
        assertThat(source.imageReferer("https://cfg.test/a.jpg")).isEqualTo("https://cfg.test/english")
    }

    @Test
    fun missingHooksDoNotInitializeSecondHookLane() {
        val script = """
            var source = {
              id: "minimal",
              displayName: "Minimal",
              apiLevel: 1,
              origin: "https://minimal.test",
              loadListing: function () { return { items: [], pageInfo: { currentPage: 1, lastPage: 1 } }; },
              loadEpisodes: function () { return { items: [], pageInfo: { currentPage: 1, lastPage: 1 } }; },
              resolveImages: function () { return ["https://minimal.test/1.jpg"]; }
            };
        """.trimIndent()
        val source = JsComicSource.fromScript(script, "minimal.js")
        val item = ToonItem(id = "1", title = "One", thumbUrl = "", href = "https://minimal.test/1", sourceId = "minimal")

        assertThat(source.ownsHost("other.example")).isFalse()
        assertThat(source.imageReferer("https://other.example/1.jpg")).isEqualTo("https://minimal.test")
        assertThat(source.imageFallbacks("https://other.example/1.jpg")).isEmpty()
        assertThat(source.useProxy("https://other.example/1.jpg")).isTrue()
        assertThat(source.coverUrl("1")).isNull()
        assertThat(source.supportsChapterNotifications(item)).isFalse()
        assertThat(source.notificationCandidates(listOf(item))).containsExactly(item)
        assertThat(source.isHookLaneInitialized).isFalse()
    }

    private fun loadHello(): JsComicSource =
        JsComicSource.fromScript(JsTestResources.read("js/hello.js"), "hello.js")
}

internal class MapHttp(
    private val bodies: Map<String, ByteArray>,
    private val headersFor: (String) -> Map<String, String> = { emptyMap() },
    private val codeFor: (String) -> Int = { 200 },
) : SourceHttp {
    val specs = mutableListOf<FetchSpec>()

    override fun fetch(spec: FetchSpec): HttpResult {
        specs += spec
        val body = bodies[spec.url] ?: error("unexpected url ${spec.url}")
        return HttpResult(codeFor(spec.url), headersFor(spec.url), body)
    }

    override fun fetchText(spec: FetchSpec): String {
        val result = fetch(spec)
        if (result.code !in 200..299) error("HTTP ${result.code}")
        return result.body.toString(Charsets.UTF_8)
    }

    override fun isAccessible(url: String, policy: RequestPolicy): Boolean = url in bodies
}

internal object JsTestResources {
    fun read(name: String): String =
        checkNotNull(javaClass.classLoader?.getResourceAsStream(name)).bufferedReader().readText()
}
