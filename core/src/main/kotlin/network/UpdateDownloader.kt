package com.comics8.core.network

import com.comics8.core.util.AtomicFiles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Shared binary updater download helper for Android and Desktop.
 * Uses [SharedHttpClient] (with [FallbackDns] and shared connection pool), writes to a sibling
 * `.part` file, verifies `Content-Length`, atomically moves into [destination], and throttles
 * [onProgress] callbacks.
 */
object UpdateDownloader {
    private const val BUFFER_BYTES = 64 * 1024
    const val DEFAULT_PROGRESS_INTERVAL_MS = 100L

    private val defaultClient: OkHttpClient by lazy {
        SharedHttpClient.newBuilder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(120, TimeUnit.SECONDS)
            .build()
    }

    suspend fun downloadToFile(
        url: String,
        destination: File,
        userAgent: String,
        client: OkHttpClient = defaultClient,
        progressIntervalMs: Long = DEFAULT_PROGRESS_INTERVAL_MS,
        onProgress: (Float) -> Unit = {},
    ): File = withContext(Dispatchers.IO) {
        val parent = destination.parentFile ?: File(".")
        if (!parent.exists()) {
            parent.mkdirs()
        }
        val partialFile = File.createTempFile(".${destination.name}.", ".part", parent)
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", userAgent)
            .get()
            .build()

        try {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw IOException("다운로드 실패 (HTTP ${response.code})")
                }
                val body = response.body
                val totalBytes = body.contentLength()
                var downloadedBytes = 0L
                var lastReportMs = 0L

                body.byteStream().use { input ->
                    FileOutputStream(partialFile).use { output ->
                        val buffer = ByteArray(BUFFER_BYTES)
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val read = input.read(buffer)
                            if (read < 0) break
                            output.write(buffer, 0, read)
                            downloadedBytes += read
                            if (totalBytes > 0L) {
                                val now = System.currentTimeMillis()
                                if (progressIntervalMs <= 0L || now - lastReportMs >= progressIntervalMs) {
                                    lastReportMs = now
                                    onProgress((downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f))
                                }
                            }
                        }
                        output.fd.sync()
                    }
                }

                check(totalBytes < 0L || downloadedBytes == totalBytes) {
                    "다운로드 크기가 일치하지 않습니다. (예상 $totalBytes, 실제 $downloadedBytes)"
                }
            }

            AtomicFiles.moveReplacing(partialFile, destination)
            onProgress(1.0f)
            destination
        } finally {
            if (partialFile.exists()) {
                partialFile.delete()
            }
        }
    }
}
