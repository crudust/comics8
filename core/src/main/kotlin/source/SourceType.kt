package com.comics8.core.source

import com.comics8.core.source.network.NetworkLibrarySource
import com.comics8.core.source.network.NetworkProtocol

enum class SourceType(
    val isStorage: Boolean,
) {
    LOCAL(isStorage = true),
    SMB(isStorage = true),
    WEBDAV(isStorage = true),
    JS(isStorage = false),
}

fun ComicSource.resolveSourceType(): SourceType {
    if (this.id == WorkId.LOCAL_SOURCE) return SourceType.LOCAL
    if (this is NetworkLibrarySource) {
        return when (this.config.protocol) {
            NetworkProtocol.SMB -> SourceType.SMB
            NetworkProtocol.WEBDAV -> SourceType.WEBDAV
        }
    }
    if (this.id.startsWith("network-")) return SourceType.SMB
    return SourceType.JS
}
