package com.comics8.core.network

import com.comics8.core.source.FetchSpec
import com.comics8.core.source.RequestPolicy
import com.comics8.core.source.SourceLocator
import com.comics8.core.source.SourceRegistry
import com.comics8.core.source.StubComicSource
import com.comics8.core.source.hostSuffixes
import com.google.common.truth.Truth.assertThat
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertThrows
import org.junit.Test
import kotlin.io.path.createTempDirectory

class ToonClientFetchTest {
    @Test
    fun serverProxyRequestCarriesSyncIdentity() {
        var authorization: String? = null
        val http = OkHttpClient.Builder()
            .addInterceptor { chain ->
                authorization = chain.request().header("Authorization")
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body("proxied".toResponseBody("text/plain".toMediaType()))
                    .build()
            }
            .build()
        val client = ToonClient(
            client = http,
            proxyBaseUrl = "https://example.test/proxy",
            isProxyEnabled = true,
            sources = testLocator(),
        )
        client.serverProxySyncKey = "C8-PROXY-AUTH"

        assertThat(client.fetch(PROXY_TARGET)).isEqualTo("proxied")
        assertThat(authorization).isEqualTo("Bearer C8-PROXY-AUTH")
    }

    @Test
    fun rangeOnFull200SlicesBodyAndKeepsTotal() {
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
        val client = ToonClient(http, isProxyEnabled = false, sources = testLocator())
        val result = client.fetch(
            FetchSpec(
                url = "https://example.test/gallery.nozomi",
                policy = RequestPolicy(userAgent = ToonClient.USER_AGENT),
                headers = mapOf("Range" to "bytes=0-99"),
            ),
        )
        assertThat(result.code).isEqualTo(200)
        assertThat(result.body.size).isEqualTo(100)
        assertThat(result.body.toList()).isEqualTo(body.copyOfRange(0, 100).toList())
        assertThat(result.totalLength()).isEqualTo(4096)
        assertThat(result.header("Content-Range")).isEqualTo("bytes 0-99/4096")
        assertThat(result.header("Content-Length")).isEqualTo("100")
    }

    @Test
    fun proxyHttpErrorFallsBackToDirect() {
        val http = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val url = chain.request().url.toString()
                val (code, text) = if (url.contains("/proxy?url=")) {
                    502 to "bad gateway"
                } else {
                    200 to "direct-ok"
                }
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(code)
                    .message("x")
                    .body(text.toByteArray().toResponseBody("text/plain".toMediaType()))
                    .build()
            })
            .build()
        val client = ToonClient(
            client = http,
            proxyBaseUrl = "https://example.test/proxy",
            isProxyEnabled = true,
            sources = testLocator(),
        )
        val text = client.fetch("https://11toon.com/bbs/board.php")
        assertThat(text).isEqualTo("direct-ok")
    }

    @Test
    fun afterThreeProxyFailuresSkipsProxy() {
        val urls = mutableListOf<String>()
        val client = failingProxyClient(urls)
        repeat(3) { client.fetch(PROXY_TARGET) }
        assertThat(urls.count { it.contains("/proxy") }).isEqualTo(3)
        urls.clear()
        client.fetch(PROXY_TARGET)
        assertThat(urls.none { it.contains("/proxy") }).isTrue()
        assertThat(urls).isNotEmpty()
    }

    @Test
    fun proxyTriedAgainAfterCooldown() {
        val urls = mutableListOf<String>()
        var now = 1_000_000L
        val client = failingProxyClient(urls)
        client.clock = { now }
        repeat(3) { client.fetch(PROXY_TARGET) }
        now += ToonClient.PROXY_COOLDOWN_MS
        urls.clear()
        client.fetch(PROXY_TARGET)
        assertThat(urls.any { it.contains("/proxy") }).isTrue()
    }

    @Test
    fun proxySuccessResetsFailureCount() {
        val urls = mutableListOf<String>()
        var proxyCode = 502
        val http = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val url = chain.request().url.toString()
                urls += url
                val (code, text) = if (url.contains("/proxy?url=")) {
                    proxyCode to if (proxyCode in 200..299) "proxy-ok" else "bad gateway"
                } else {
                    200 to "direct-ok"
                }
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(code)
                    .message("x")
                    .body(text.toByteArray().toResponseBody("text/plain".toMediaType()))
                    .build()
            }
            .build()
        val client = ToonClient(
            client = http,
            proxyBaseUrl = "https://example.test/proxy",
            isProxyEnabled = true,
            sources = testLocator(),
        )
        repeat(2) { client.fetch(PROXY_TARGET) }
        proxyCode = 200
        client.fetch(PROXY_TARGET)
        proxyCode = 502
        client.fetch(PROXY_TARGET)
        urls.clear()
        client.fetch(PROXY_TARGET)
        assertThat(urls.count { it.contains("/proxy") }).isEqualTo(1)
    }

    @Test
    fun upstream403And404DoNotTripProxyCircuitBreaker() {
        val urls = mutableListOf<String>()
        var proxyCode = 403
        val http = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val url = chain.request().url.toString()
                urls += url
                val code = if (url.contains("/proxy?url=")) proxyCode else 200
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(code)
                    .message("x")
                    .body("ok".toByteArray().toResponseBody("text/plain".toMediaType()))
                    .build()
            }
            .build()
        val client = ToonClient(
            client = http,
            proxyBaseUrl = "https://example.test/proxy",
            isProxyEnabled = true,
            sources = testLocator(),
        )
        // 4 upstream 403s must not disable the server proxy circuit breaker.
        repeat(4) { client.fetch(PROXY_TARGET) }
        assertThat(urls.count { it.contains("/proxy") }).isEqualTo(4)

        // Upstream 404 returns 404 directly from proxy without falling back to direct or tripping breaker.
        urls.clear()
        proxyCode = 404
        val notFound = client.fetch(
            FetchSpec(PROXY_TARGET, RequestPolicy(userAgent = ToonClient.USER_AGENT)),
        )
        assertThat(notFound.code).isEqualTo(404)
        assertThat(urls).hasSize(1)
        assertThat(urls.single()).contains("/proxy?url=")
    }

    @Test
    fun fetchBytesUsesComicImageInterceptorAndSkipsHttpCache() {
        val cacheDir = createTempDirectory("toon-img-cache").toFile()
        try {
            val requested = mutableListOf<String>()
            val primary = "https://pl3040.com/page1.jpg"
            val fallback = "https://pl4050.com/page1.jpg"
            val registry = SourceRegistry(
                listOf(
                    StubComicSource(
                        id = "eleven",
                        ownedHost = hostSuffixes("pl3040.com", "pl4050.com"),
                        fallbacks = { url -> if (url == primary) listOf(fallback) else emptyList() },
                    ),
                ),
            )
            val baseClient = ToonClient.defaultClient(cacheDirectory = cacheDir)
                .newBuilder()
                .addInterceptor { chain ->
                    val url = chain.request().url.toString()
                    requested += url
                    if (url == primary) {
                        Response.Builder()
                            .request(chain.request())
                            .protocol(Protocol.HTTP_1_1)
                            .code(200)
                            .message("OK")
                            .header("Content-Type", "text/html; charset=utf-8")
                            .body("<html>error</html>".toResponseBody("text/html".toMediaType()))
                            .build()
                    } else {
                        Response.Builder()
                            .request(chain.request())
                            .protocol(Protocol.HTTP_1_1)
                            .code(200)
                            .message("OK")
                            .header("Content-Type", "image/jpeg")
                            .header("Cache-Control", "public, max-age=3600")
                            .body("jpeg-bytes".toResponseBody("image/jpeg".toMediaType()))
                            .build()
                    }
                }
                .build()
            val client = ToonClient(baseClient, isProxyEnabled = false, sources = SourceLocator { registry })
            val bytes = client.fetchBytes(primary)
            assertThat(bytes.decodeToString()).isEqualTo("jpeg-bytes")
            assertThat(requested).containsExactly(primary, fallback).inOrder()
            assertThat(baseClient.cache!!.writeSuccessCount()).isEqualTo(0)
        } finally {
            cacheDir.deleteRecursively()
        }
    }

    @Test
    fun fetchBytesRejectsHtmlErrorWhenNoFallbackRecovers() {
        val url = "https://pl3040.com/bad.jpg"
        val http = OkHttpClient.Builder()
            .addInterceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .header("Content-Type", "text/html")
                    .body("<html>blocked</html>".toResponseBody("text/html".toMediaType()))
                    .build()
            }
            .build()
        val client = ToonClient(http, isProxyEnabled = false, sources = testLocator())
        assertThrows(IllegalStateException::class.java) {
            client.fetchBytes(url)
        }
    }

    private fun failingProxyClient(urls: MutableList<String>): ToonClient {
        val http = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val url = chain.request().url.toString()
                urls += url
                val (code, text) = if (url.contains("/proxy?url=")) {
                    502 to "bad gateway"
                } else {
                    200 to "direct-ok"
                }
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(code)
                    .message("x")
                    .body(text.toByteArray().toResponseBody("text/plain".toMediaType()))
                    .build()
            }
            .build()
        return ToonClient(
            client = http,
            proxyBaseUrl = "https://example.test/proxy",
            isProxyEnabled = true,
            sources = testLocator(),
        )
    }

    companion object {
        private const val PROXY_TARGET = "https://11toon.com/bbs/board.php"

        private fun testLocator(): SourceLocator = SourceLocator {
            SourceRegistry(
                listOf(
                    StubComicSource(
                        id = "proxied",
                        ownedHost = hostSuffixes("11toon.com"),
                        proxy = true,
                    ),
                ),
            )
        }
    }
}
