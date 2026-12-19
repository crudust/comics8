package com.comics8.core.source

import org.json.JSONObject

/** Metadata that identifies one observable version of a file. */
data class FileRevision(
    val sizeBytes: Long,
    val modifiedAtEpochMs: Long,
    val entityTag: String? = null,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("sizeBytes", sizeBytes)
        .put("modifiedAtEpochMs", modifiedAtEpochMs)
        .put("entityTag", entityTag)

    companion object {
        val UNKNOWN = FileRevision(-1L, 0L, null)

        fun fromJson(json: JSONObject): FileRevision = FileRevision(
            sizeBytes = json.getLong("sizeBytes"),
            modifiedAtEpochMs = json.getLong("modifiedAtEpochMs"),
            entityTag = json.optString("entityTag").ifBlank { null },
        )
    }
}
