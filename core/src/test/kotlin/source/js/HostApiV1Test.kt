package com.comics8.core.source.js

import com.comics8.core.network.ToonClient
import com.comics8.core.source.FetchSpec
import com.comics8.core.source.HttpResult
import com.comics8.core.source.RequestPolicy
import com.comics8.core.source.SourceHttp
import com.comics8.core.source.SourceLocator
import com.comics8.core.source.SourceRegistry
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONObject
import org.junit.Test
import org.mozilla.javascript.Context
import java.util.concurrent.atomic.AtomicInteger

class HostApiV1Test {
    @Test
    fun rangeGoesOnFetchSpecHeadersNotPolicyExtraHeaders() {
        val http = CapturingHttp(
            HttpResult(
                code = 200,
                headers = mapOf("Content-Length" to "4"),
                body = byteArrayOf(1, 2, 3, 4),
            ),
        )
        val json = evalJson(
            """
            (function() {
              var r = host.fetch({
                url: "https://example.test/gallery.nozomi",
                headers: { Range: "bytes=0-3" }
              });
              return { code: r.code };
            })()
            """.trimIndent(),
            http,
        )
        assertThat(json.getInt("code")).isEqualTo(200)
        assertThat(http.last!!.headers["Range"]).isEqualTo("bytes=0-3")
        assertThat(http.last!!.policy.extraHeaders.keys.none { it.equals("Range", ignoreCase = true) }).isTrue()
        assertThat(http.last!!.policy.extraHeaders["Accept-Language"]).isEqualTo("ko-KR,ko;q=0.9,en;q=0.8")
    }

    @Test
    fun rangeOnFull200SlicesBodyAndKeepsTotalLength() {
        val body = ByteArray(4096) { index -> (index % 256).toByte() }
        val http = OkHttpClient.Builder()
            .addInterceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .header("Content-Length", body.size.toString())
                    .body(body.toResponseBody("application/octet-stream".toMediaType()))
                    .build()
            }
            .build()
        val client = ToonClient(http, isProxyEnabled = false, sources = SourceLocator { SourceRegistry() })
        val json = evalJson(
            """
            (function() {
              var r = host.fetch({
                url: "https://example.test/gallery.nozomi",
                headers: { Range: "bytes=0-99" }
              });
              var indexRes = host.fetchInt32Index("https://example.test/gallery.nozomi", 1, 25);
              return {
                code: r.code,
                total: r.totalLength(),
                contentRange: r.header("Content-Range"),
                contentLength: r.header("Content-Length"),
                firstId: indexRes.ids[0],
                idCount: indexRes.ids.length,
                lastPage: indexRes.lastPage
              };
            })()
            """.trimIndent(),
            client,
        )
        assertThat(json.getInt("code")).isEqualTo(200)
        assertThat(json.getLong("total")).isEqualTo(4096)
        assertThat(json.getString("contentRange")).isEqualTo("bytes 0-99/4096")
        assertThat(json.getString("contentLength")).isEqualTo("100")
        assertThat(json.getLong("firstId")).isEqualTo(0x00010203L)
        assertThat(json.getInt("idCount")).isEqualTo(25)
        assertThat(json.getInt("lastPage")).isEqualTo(41) // 4096 / 4 = 1024 IDs, 1024 / 25 = 41 pages
    }

    @Test
    fun totalLengthPrefersContentRange() {
        val http = CapturingHttp(
            HttpResult(
                code = 206,
                headers = mapOf(
                    "Content-Range" to "bytes 0-99/4096",
                    "Content-Length" to "100",
                ),
                body = ByteArray(100) { it.toByte() },
            ),
        )
        val json = evalJson(
            """
            (function() {
              var r = host.fetch({ url: "https://example.test/n.nozomi" });
              return { total: r.totalLength(), header: r.header("content-range") };
            })()
            """.trimIndent(),
            http,
        )
        assertThat(json.getLong("total")).isEqualTo(4096)
        assertThat(json.getString("header")).isEqualTo("bytes 0-99/4096")
    }

    @Test
    fun fetchAllUsesConcurrencySix() {
        val inFlight = AtomicInteger(0)
        val maxInFlight = AtomicInteger(0)
        val http = object : SourceHttp {
            override fun fetch(spec: FetchSpec): HttpResult {
                val n = inFlight.incrementAndGet()
                maxInFlight.updateAndGet { current -> maxOf(current, n) }
                try {
                    Thread.sleep(40)
                } finally {
                    inFlight.decrementAndGet()
                }
                return HttpResult(200, emptyMap(), spec.url.toByteArray())
            }

            override fun fetchText(spec: FetchSpec): String = fetch(spec).body.toString(Charsets.UTF_8)

            override fun isAccessible(url: String, policy: RequestPolicy): Boolean = true
        }
        val json = evalJson(
            """
            (function() {
              var specs = [];
              for (var i = 0; i < 7; i++) specs.push({ url: "https://example.test/" + i });
              var results = host.fetchAll(specs);
              return { count: results.length, first: host.utf8(results[0].body) };
            })()
            """.trimIndent(),
            http,
        )
        assertThat(json.getInt("count")).isEqualTo(7)
        assertThat(json.getString("first")).isEqualTo("https://example.test/0")
        assertThat(maxInFlight.get()).isEqualTo(6)
    }

    @Test
    fun evalSiteJsGalleryInfoAndGg() {
        val gallery = """
            var galleryinfo = {
              id: 1001,
              title: "Single Artist Gallery",
              artists: [{ artist: "Demo Artist" }]
            };
        """.trimIndent()
        val ggJs = """
            var gg = {
              b: "1690000000/",
              m: function(x) { return 1; },
              s: function(h) { return "3243"; }
            };
        """.trimIndent()
        val engine = JsEngine()
        val handle = engine.load(JsTestResources.read("js/hello.js"), "hello.js")
        val galleryJson = evalJsonOn(
            engine,
            handle,
            """
            (function() {
              var info = host.evalSiteJs("galleryinfo", ${jsString(gallery)});
              return { id: String(info.id), title: info.title, artist: info.artists[0].artist };
            })()
            """.trimIndent(),
        )
        assertThat(galleryJson.getString("id")).isEqualTo("1001")
        assertThat(galleryJson.getString("title")).isEqualTo("Single Artist Gallery")
        assertThat(galleryJson.getString("artist")).isEqualTo("Demo Artist")

        val hash = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcabc"
        val ggJson = evalJsonOn(
            engine,
            handle,
            """
            (function() {
              var gg = host.evalSiteJs("gg", ${jsString(ggJs)});
              return { b: gg.b, m: gg.m(0xCAB), s: gg.s("$hash") };
            })()
            """.trimIndent(),
        )
        assertThat(ggJson.getString("b")).isEqualTo("1690000000/")
        assertThat(ggJson.getInt("m")).isEqualTo(1)
        assertThat(ggJson.getString("s")).isEqualTo("3243")
    }

    @Test
    fun evalSiteJsStrictGgAndGalleryInfo() {
        val strictGg = """
            'use strict';
            gg = {
              m: function(g) { return g === 10 ? 1 : 0; },
              b: '9999/',
              s: function(h) { return '123'; }
            };
        """.trimIndent()
        val strictGallery = """
            'use strict';
            galleryinfo = {
              id: 9999,
              title: 'Strict Mode Gallery',
              artists: [{ artist: 'Strict Artist' }]
            };
        """.trimIndent()
        val engine = JsEngine()
        val handle = engine.load(JsTestResources.read("js/hello.js"), "hello.js")
        val ggJson = evalJsonOn(
            engine,
            handle,
            """
            (function() {
              var gg = host.evalSiteJs("gg", ${jsString(strictGg)});
              return { b: gg.b, m: gg.m(10), s: gg.s("abc") };
            })()
            """.trimIndent(),
        )
        assertThat(ggJson.getString("b")).isEqualTo("9999/")
        assertThat(ggJson.getInt("m")).isEqualTo(1)
        assertThat(ggJson.getString("s")).isEqualTo("123")

        val galleryJson = evalJsonOn(
            engine,
            handle,
            """
            (function() {
              var info = host.evalSiteJs("galleryinfo", ${jsString(strictGallery)});
              return { id: String(info.id), title: info.title, artist: info.artists[0].artist };
            })()
            """.trimIndent(),
        )
        assertThat(galleryJson.getString("id")).isEqualTo("9999")
        assertThat(galleryJson.getString("title")).isEqualTo("Strict Mode Gallery")
        assertThat(galleryJson.getString("artist")).isEqualTo("Strict Artist")
    }

    @Test
    fun fetchAllDoesNotDeadlockWhenJsSourceIsRegistered(): Unit = runBlocking {
        val script = """
            var source = {
              id: "reentrant",
              displayName: "Reentrant",
              apiLevel: 1,
              origin: "https://reentrant.test",
              catalogs: [{ id: "LATEST", label: "Latest", paginated: true }],
              ownsHost: function(host) { return host === "cdn.other.test"; },
              useProxy: function(url) { return url.indexOf("cdn.other.test") >= 0; },
              loadListing: function() {
                var results = host.fetchAll([
                  { url: "https://cdn.other.test/a" },
                  { url: "https://cdn.other.test/b" }
                ]);
                return {
                  items: results.map(function(r, idx) {
                    return { id: String(idx + 1), title: String(r.code), href: "/t/" + (idx + 1) };
                  }),
                  currentPage: 1,
                  lastPage: 1
                };
              },
              loadEpisodes: function() { return { items: [], currentPage: 1, lastPage: 1 }; },
              resolveImages: function() { return []; }
            };
        """.trimIndent()
        val source = JsComicSource.fromScript(script, "reentrant.js", JsEngine(callTimeoutMs = 3_000))
        val registry = SourceRegistry(listOf(source))
        val http = OkHttpClient.Builder()
            .addInterceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body("ok".toByteArray().toResponseBody("text/plain".toMediaType()))
                    .build()
            }
            .build()
        val client = ToonClient(
            client = http,
            proxyBaseUrl = "https://proxy.test/proxy",
            isProxyEnabled = true,
            sources = SourceLocator { registry },
        )
        val page = source.loadListing("LATEST", 1, client)
        assertThat(page.items.map { it.title }).containsExactly("200", "200")
    }

    @Test
    fun evalSiteJsScopeHidesHostAndJava() {
        val engine = JsEngine()
        val handle = engine.load(JsTestResources.read("js/hello.js"), "hello.js")
        val json = evalJsonOn(
            engine,
            handle,
            """
            (function() {
              var hostType = host.evalSiteJs("gg", "var gg = { b: typeof host, m: function(){return 0}, s: function(){return ''} }").b;
              var javaType = host.evalSiteJs("gg", "var gg = { b: typeof java + ',' + typeof Packages, m: function(){return 0}, s: function(){return ''} }").b;
              return { hostType: hostType, javaType: javaType };
            })()
            """.trimIndent(),
        )
        assertThat(json.getString("hostType")).isEqualTo("undefined")
        assertThat(json.getString("javaType")).isEqualTo("undefined,undefined")
        val error = runCatching {
            engine.eval(
                handle,
                """host.evalSiteJs("gg", "java.lang.Runtime.getRuntime(); var gg = { b: 'x', m: function(){return 0}, s: function(){return ''} }");""",
            )
        }.exceptionOrNull()
        assertThat(error).isNotNull()
    }

    @Test
    fun evalSiteJsRejectsUnknownKind() {
        val engine = JsEngine()
        val handle = engine.load(JsTestResources.read("js/hello.js"), "hello.js")
        val error = runCatching {
            engine.eval(handle, """host.evalSiteJs("other", "var x = 1");""")
        }.exceptionOrNull()
        assertThat(error).isNotNull()
        assertThat(error!!.message).contains("galleryinfo or gg")
    }

    @Test
    fun testConvenienceHelpers() {
        val engine = JsEngine()
        val handle = engine.load(JsTestResources.read("js/hello.js"), "hello.js")

        // 1. host.absUrl
        val abs1 = engine.eval(handle, """host.absUrl("/view/123", "https://example.com")""")
        assertThat(abs1).isEqualTo("https://example.com/view/123")
        val abs2 = engine.eval(handle, """host.absUrl("//cdn.example.com/img.jpg")""")
        assertThat(abs2).isEqualTo("https://cdn.example.com/img.jpg")

        // 2. host.digits
        val dig = engine.eval(handle, """host.digits("제 123 화 (완결)")""")
        assertThat(dig).isEqualTo("123")

        // 3. host.match
        val mat = engine.eval(handle, """host.match("wr_id=5678&page=2", "wr_id=(\\d+)")""")
        assertThat(mat).isEqualTo("5678")

        // 4. host.parsePageInfo
        val html = """
            <div class="pg_wrap">
                <strong class="pg_current">3</strong>
                <a href="?page=1" class="pg_page">1</a>
                <a href="?page=2" class="pg_page">2</a>
                <a href="?page=3" class="pg_page">3</a>
                <a href="?page=15" class="pg_end">끝</a>
            </div>
        """.trimIndent()
        val jsonPage = evalJsonOn(
            engine,
            handle,
            """
            (function() {
                var doc = host.parseHtml(${jsString(html)});
                return host.parsePageInfo(doc);
            })()
            """.trimIndent(),
        )
        assertThat(jsonPage.getInt("currentPage")).isEqualTo(3)
        assertThat(jsonPage.getInt("lastPage")).isEqualTo(15)

        // 5. host.extractImages from script variable
        val htmlWithScript = """
            <html>
                <script>
                    var img_list = [
                        "https://example.com/data/001.webp",
                        "https://example.com/data/002.webp",
                        "https://example.com/data/logo.png"
                    ];
                </script>
            </html>
        """.trimIndent()
        val jsonImgs = evalJsonOn(
            engine,
            handle,
            """
            (function() {
                return { images: host.extractImages(${jsString(htmlWithScript)}) };
            })()
            """.trimIndent(),
        )
        val arr = jsonImgs.getJSONArray("images")
        val imgList = (0 until arr.length()).map { arr.getString(it) }
        assertThat(imgList).containsExactly(
            "https://example.com/data/001.webp",
            "https://example.com/data/002.webp",
        )

        // 5-1. host.extractImages from script variable with dynamic endpoints (.php, unescaped slashes)
        val htmlWithDynamicScript = """
            <html>
                <script>
                    var img_list = [
                        "//www.pl3040.com/kr//01/11447/118280/page1.php",
                        "https:\/\/cdn.example.com\/v2\/image?id=123",
                        "//www.pl3040.com/data/captcha.png"
                    ];
                </script>
            </html>
        """.trimIndent()
        val jsonDynamicImgs = evalJsonOn(
            engine,
            handle,
            """
            (function() {
                return { images: host.extractImages(${jsString(htmlWithDynamicScript)}) };
            })()
            """.trimIndent(),
        )
        val arrDynamic = jsonDynamicImgs.getJSONArray("images")
        val dynamicImgList = (0 until arrDynamic.length()).map { arrDynamic.getString(it) }
        assertThat(dynamicImgList).containsExactly(
            "https://www.pl3040.com/kr//01/11447/118280/page1.php",
            "https://cdn.example.com/v2/image?id=123",
        )

        // 5-2. host.extractImages preserves duplicate entries from JS array to maintain original site order
        val htmlWithDuplicateScript = """
            <html>
                <script>
                    var img_list = [
                        "https://example.com/data/004.webp",
                        "https://example.com/data/001.webp",
                        "https://example.com/data/002.webp",
                        "https://example.com/data/003.webp",
                        "https://example.com/data/004.webp",
                        "https://example.com/data/005.webp"
                    ];
                </script>
            </html>
        """.trimIndent()
        val jsonDuplicateImgs = evalJsonOn(
            engine,
            handle,
            """
            (function() {
                return { images: host.extractImages(${jsString(htmlWithDuplicateScript)}) };
            })()
            """.trimIndent(),
        )
        val arrDuplicate = jsonDuplicateImgs.getJSONArray("images")
        val duplicateImgList = (0 until arrDuplicate.length()).map { arrDuplicate.getString(it) }
        assertThat(duplicateImgList).containsExactly(
            "https://example.com/data/004.webp",
            "https://example.com/data/001.webp",
            "https://example.com/data/002.webp",
            "https://example.com/data/003.webp",
            "https://example.com/data/004.webp",
            "https://example.com/data/005.webp",
        )

        // 6. selectFirst, textOf, attrOf
        val htmlDoc = """
            <div class="item" data-id="999" style="background: url('/thumb.jpg')">
                <span class="title">만화 제목</span>
            </div>
        """.trimIndent()
        val jsonDoc = evalJsonOn(
            engine,
            handle,
            """
            (function() {
                var doc = host.parseHtml(${jsString(htmlDoc)}, "https://example.com");
                var el = doc.selectFirst(".item");
                return {
                    id: el.attr("data-id"),
                    title: el.textOf(".title"),
                    bg: el.bgUrl()
                };
            })()
            """.trimIndent(),
        )
        assertThat(jsonDoc.getString("id")).isEqualTo("999")
        assertThat(jsonDoc.getString("title")).isEqualTo("만화 제목")
        assertThat(jsonDoc.getString("bg")).isEqualTo("/thumb.jpg")

        // 7. host.fetchJson
        val mockHttp = object : SourceHttp {
            override fun fetch(spec: FetchSpec): HttpResult =
                HttpResult(200, emptyMap(), """{"status":"ok","count":42}""".toByteArray())
            override fun fetchText(spec: FetchSpec): String = """{"status":"ok","count":42}"""
            override fun isAccessible(url: String, policy: RequestPolicy): Boolean = true
        }
        val jsonFetch = evalJsonOn(
            engine,
            handle,
            """
            (function() {
                return host.fetchJson({ url: "https://example.com/api" });
            })()
            """.trimIndent(),
            mockHttp,
        )
        assertThat(jsonFetch.getString("status")).isEqualTo("ok")
        assertThat(jsonFetch.getInt("count")).isEqualTo(42)
    }

    @Test
    fun unescapeDecodesHtmlEntities() {
        val result = evalJson(
            """
            (function() {
              return {
                decoded: host.unescape("Hello &amp; World &#039;test&#039; &quot;quote&quot; &#8217;apostrophe&#8217;")
              };
            })()
            """.trimIndent(),
            CapturingHttp(HttpResult(200, emptyMap(), ByteArray(0))),
        )
        assertThat(result.getString("decoded")).isEqualTo("Hello & World 'test' \"quote\" ’apostrophe’")
    }

    @Test
    fun imgUrlAndImgUrlOfResolveLazyAndBackgroundImages() {
        val html = """
            <html>
            <body>
              <div class="card">
                <img src="/thumb-low.jpg" data-src="/thumb-hi.jpg" />
              </div>
              <div class="bg-card" style="background-image: url('/covers/main.webp')">
              </div>
            </body>
            </html>
        """.trimIndent()
        val result = evalJson(
            """
            (function() {
              var doc = host.parseHtml(${JSONObject.quote(html)}, "https://example.com");
              return {
                imgFromDoc: doc.imgUrlOf(".card img", "https://example.com"),
                imgFromCard: doc.selectFirst(".card").imgUrl("https://example.com"),
                bgFromDoc: doc.imgUrlOf(".bg-card", "https://example.com"),
                bgFromEl: doc.selectFirst(".bg-card").imgUrl("https://example.com")
              };
            })()
            """.trimIndent(),
            CapturingHttp(HttpResult(200, emptyMap(), ByteArray(0))),
        )
        assertThat(result.getString("imgFromDoc")).isEqualTo("https://example.com/thumb-hi.jpg")
        assertThat(result.getString("imgFromCard")).isEqualTo("https://example.com/thumb-hi.jpg")
        assertThat(result.getString("bgFromDoc")).isEqualTo("https://example.com/covers/main.webp")
        assertThat(result.getString("bgFromEl")).isEqualTo("https://example.com/covers/main.webp")
    }

    @Test
    fun ownsHostAutomaticallyIncludesSubdomainsAndOrigin() {
        val script = """
            var source = {
              id: "testsub",
              displayName: "Test Subdomain",
              origin: "https://example.com",
              loadListing: function() { return { items: [] }; },
              loadEpisodes: function() { return { items: [] }; },
              resolveImages: function() { return []; }
            };
        """.trimIndent()
        val source = JsComicSource.fromScript(script)
        assertThat(source.ownsHost("example.com")).isTrue()
        assertThat(source.ownsHost("www.example.com")).isTrue()
        assertThat(source.ownsHost("cdn.example.com")).isTrue()
        assertThat(source.ownsHost("images.sub.example.com")).isTrue()
        assertThat(source.ownsHost("notexample.com")).isFalse()
        assertThat(source.ownsHost("google.com")).isFalse()
    }

    @Test
    fun slugStripsBothLeadingAndTrailingUnderscores() {
        val engine = JsEngine()
        val handle = engine.load(JsTestResources.read("js/hello.js"), "hello.js")
        assertThat(engine.eval(handle, """host.slug("__Foo   Bar__")""")).isEqualTo("foo_bar")
        assertThat(engine.eval(handle, """host.slug("___artist_name___")""")).isEqualTo("artist_name")
        assertThat(engine.eval(handle, """host.slug("  Hello World  ")""")).isEqualTo("hello_world")
    }

    @Test
    fun fetchAllCapsExcessiveJsConcurrency() {
        val inFlight = AtomicInteger(0)
        val maxInFlight = AtomicInteger(0)
        val http = object : SourceHttp {
            override fun fetch(spec: FetchSpec): HttpResult {
                val n = inFlight.incrementAndGet()
                maxInFlight.updateAndGet { current -> maxOf(current, n) }
                try {
                    Thread.sleep(25)
                } finally {
                    inFlight.decrementAndGet()
                }
                return HttpResult(200, emptyMap(), spec.url.toByteArray())
            }

            override fun fetchText(spec: FetchSpec): String = fetch(spec).body.toString(Charsets.UTF_8)
            override fun isAccessible(url: String, policy: RequestPolicy): Boolean = true
        }
        val json = evalJson(
            """
            (function() {
              var specs = [];
              for (var i = 0; i < 20; i++) specs.push({ url: "https://example.test/" + i });
              var results = host.fetchAll(specs, 999);
              return { count: results.length };
            })()
            """.trimIndent(),
            http,
        )
        assertThat(json.getInt("count")).isEqualTo(20)
        assertThat(maxInFlight.get()).isAtMost(HostApiV1Impl.MAX_FETCH_CONCURRENCY)
    }

    private fun evalJson(expression: String, http: SourceHttp): JSONObject {
        val engine = JsEngine()
        val handle = engine.load(JsTestResources.read("js/hello.js"), "hello.js")
        return evalJsonOn(engine, handle, expression, http)
    }

    private fun evalJsonOn(
        engine: JsEngine,
        handle: JsSourceHandle,
        expression: String,
        http: SourceHttp? = null,
    ): JSONObject {
        val raw = engine.eval(handle, "JSON.stringify($expression)", http)
        return JSONObject(Context.toString(raw))
    }

    private fun jsString(value: String): String = JSONObject.quote(value)
}

private class CapturingHttp(private val result: HttpResult) : SourceHttp {
    var last: FetchSpec? = null

    override fun fetch(spec: FetchSpec): HttpResult {
        last = spec
        return result
    }

    override fun fetchText(spec: FetchSpec): String {
        last = spec
        if (result.code !in 200..299) error("HTTP ${result.code}")
        return result.body.toString(Charsets.UTF_8)
    }

    override fun isAccessible(url: String, policy: RequestPolicy): Boolean = true
}
