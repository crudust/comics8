package com.comics8.core.network

import com.comics8.core.source.SourceRegistry

object ImageFallbacks {
    fun forUrl(url: String, registry: SourceRegistry): List<String> =
        registry.sourceForUrl(url)?.imageFallbacks(url).orEmpty()
}
