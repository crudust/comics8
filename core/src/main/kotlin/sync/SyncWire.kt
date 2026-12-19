package com.comics8.core.sync

import com.comics8.core.source.WorkId
import okhttp3.Request
import org.json.JSONObject

object SyncWire {
    fun isSyncableSource(sourceId: String): Boolean {
        return sourceId.isNotBlank() && sourceId != WorkId.LOCAL_SOURCE
    }

    fun workId(
        sourceId: String?,
        id: String?,
        toonId: String?,
        preferId: Boolean,
        allowLocal: Boolean = false,
    ): WorkId? {
        val rawSource = sourceId.orEmpty().trim()
        if (!allowLocal && rawSource == WorkId.LOCAL_SOURCE) return null
        val resolvedSource = rawSource.ifBlank { WorkId.DEFAULT_SOURCE }
        val local = if (preferId) {
            id.orEmpty().ifBlank { toonId.orEmpty() }
        } else {
            toonId.orEmpty().ifBlank { id.orEmpty() }
        }
        return WorkId.stored(resolvedSource, local)
    }

    fun workId(obj: JSONObject, preferId: Boolean): WorkId? = workId(
        sourceId = if (obj.isNull("sourceId")) null else obj.optString("sourceId"),
        id = if (obj.isNull("id")) null else obj.optString("id"),
        toonId = if (obj.isNull("toonId")) null else obj.optString("toonId"),
        preferId = preferId,
        allowLocal = false,
    )

    fun tombstoneEntityId(entityId: String): String {
        val work = WorkId.parse(entityId)
        return work.storageKey()
    }
}

fun Request.Builder.addComics8SyncHeaders(key: String): Request.Builder {
    return addHeader("Authorization", "Bearer $key")
        .addHeader("X-Sync-Key", key)
}
