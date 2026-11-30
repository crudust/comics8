package com.comics8.core.network

import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/**
 * Shared lazy base [OkHttpClient] for lightweight utility callers (update checks, server discovery,
 * update downloads, and template builders) so they reuse a single [ConnectionPool] and dispatcher
 * thread pool instead of spawning redundant idle pools.
 */
object SharedHttpClient {
    val baseClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .dns(FallbackDns)
            .connectionPool(ConnectionPool(4, 1, TimeUnit.MINUTES))
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .build()
    }

    fun newBuilder(): OkHttpClient.Builder = baseClient.newBuilder()
}
