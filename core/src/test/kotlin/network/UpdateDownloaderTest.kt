package com.comics8.core.network

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.File
import java.io.IOException
import kotlin.io.path.createTempDirectory

class UpdateDownloaderTest {
    @Test
    fun downloadsAtomicallyVerifiesLengthAndReportsProgress() = runBlocking {
        val payload = ByteArray(200_000) { (it % 251).toByte() }
        val server = MockWebServer()
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Length", payload.size.toString())
                .setBody(okio.Buffer().write(payload)),
        )
        server.start()
        val dir = createTempDirectory("update-dl").toFile()
        try {
            val dest = File(dir, "Comics8-update.apk")
            val progress = mutableListOf<Float>()
            val result = UpdateDownloader.downloadToFile(
                url = server.url("/Comics8.apk").toString(),
                destination = dest,
                userAgent = "Comics8-Test/Updater",
                client = OkHttpClient(),
                progressIntervalMs = 0L,
                onProgress = { progress += it },
            )
            assertThat(result).isEqualTo(dest)
            assertThat(dest.readBytes()).isEqualTo(payload)
            assertThat(progress).isNotEmpty()
            assertThat(progress.last()).isEqualTo(1.0f)
            assertThat(dir.listFiles().orEmpty().filter { it.name.endsWith(".part") }).isEmpty()
            assertThat(server.takeRequest().getHeader("User-Agent")).isEqualTo("Comics8-Test/Updater")
        } finally {
            server.shutdown()
            dir.deleteRecursively()
        }
    }

    @Test
    fun failsOnHttpErrorAndLeavesNoDestinationOrPartFile() {
        val server = MockWebServer()
        server.enqueue(MockResponse().setResponseCode(503).setBody("unavailable"))
        server.start()
        val dir = createTempDirectory("update-dl-err").toFile()
        try {
            val dest = File(dir, "Comics8-update.apk")
            assertThrows(IOException::class.java) {
                runBlocking {
                    UpdateDownloader.downloadToFile(
                        url = server.url("/Comics8.apk").toString(),
                        destination = dest,
                        userAgent = "Comics8-Test/Updater",
                        client = OkHttpClient(),
                    )
                }
            }
            assertThat(dest.exists()).isFalse()
            assertThat(dir.listFiles().orEmpty()).isEmpty()
        } finally {
            server.shutdown()
            dir.deleteRecursively()
        }
    }

    @Test
    fun rejectsTruncatedPayloadMatchingContentLengthMismatch() {
        val server = MockWebServer()
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("short")
                .setHeader("Content-Length", "1000"),
        )
        server.start()
        val dir = createTempDirectory("update-dl-trunc").toFile()
        try {
            val dest = File(dir, "Comics8-update.apk")
            val err = assertThrows(Exception::class.java) {
                runBlocking {
                    UpdateDownloader.downloadToFile(
                        url = server.url("/Comics8.apk").toString(),
                        destination = dest,
                        userAgent = "Comics8-Test/Updater",
                        client = OkHttpClient(),
                    )
                }
            }
            assertThat(err).isNotNull()
            assertThat(dest.exists()).isFalse()
            assertThat(dir.listFiles().orEmpty().filter { it.name.endsWith(".part") }).isEmpty()
        } finally {
            server.shutdown()
            dir.deleteRecursively()
        }
    }
}
