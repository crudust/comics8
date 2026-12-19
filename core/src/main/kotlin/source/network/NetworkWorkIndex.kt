package com.comics8.core.source.network

import com.comics8.core.source.FileRevision
import com.comics8.core.util.AtomicFiles
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** 루트 한 단계 아래 항목이 어떤 종류의 작품인지. [SKIP]은 만화가 아닌 항목이다. */
enum class NetworkWorkKind(val prefix: String) {
    SERIES("series"),
    DIR("dir"),
    ZIP("zip"),
    SKIP(""),
}

/** 네트워크 저장소의 회차 하나. ZIP 회차면 [zip]이 true다. */
data class NetworkEpisode(
    val path: String,
    val title: String,
    val zip: Boolean,
    val revision: FileRevision,
)

/**
 * 그리드 한 칸을 그리는 데 필요한 최소 정보.
 *
 * [episode]는 썸네일을 만들 첫 회차이며, [revision]은 정렬이 아니라 썸네일 캐시 키(ZIP 세션 힌트 +
 * 썸네일 무효화)로만 쓰인다. 작품 수정일처럼 순서로 보이는 값은 캐시에 저장하지 않는다.
 */
data class NetworkWorkShape(
    val kind: NetworkWorkKind,
    val episode: NetworkEpisode? = null,
)

/**
 * 폴더별 수정일([folderRevision])과 함께 캐시된 작품 분류 항목.
 */
data class CachedNetworkWorkEntry(
    val folderRevision: FileRevision,
    val shape: NetworkWorkShape,
)

/**
 * 폴더별 `(path, folderRevision)`에 묶인 네트워크 작품 분류 캐시.
 *
 * 루트 목록에서 폴더 하나만 추가/변경되어도 나머지 변경되지 않은 폴더의 분류와 첫 회차 정보는
 * 그대로 재사용한다. [maxAgeMs]는 수정일이 변하지 않는 서버 구현에 대한 안전망이다.
 */
class NetworkWorkIndex(
    private val file: File,
    private val maxAgeMs: Long = DEFAULT_MAX_AGE_MS,
) {
    @Synchronized
    fun loadEntries(): Map<String, CachedNetworkWorkEntry> {
        if (!file.isFile || file.length() <= 0L || file.length() > MAX_SIZE_BYTES) return emptyMap()
        return runCatching {
            val json = JSONObject(file.readText(Charsets.UTF_8))
            if (json.optInt("version") != VERSION) return emptyMap()
            if (System.currentTimeMillis() - json.optLong("savedAt") > maxAgeMs) return emptyMap()
            val entries = json.getJSONArray("works")
            buildMap {
                for (i in 0 until entries.length()) {
                    val entry = entries.getJSONObject(i)
                    val revObj = entry.optJSONObject("folderRevision") ?: continue
                    put(
                        entry.getString("path"),
                        CachedNetworkWorkEntry(
                            folderRevision = FileRevision.fromJson(revObj),
                            shape = NetworkWorkShape(
                                kind = NetworkWorkKind.valueOf(entry.getString("kind")),
                                episode = entry.optJSONObject("episode")?.toEpisode(),
                            ),
                        ),
                    )
                }
            }
        }.getOrDefault(emptyMap())
    }

    @Synchronized
    fun saveEntries(entriesByPath: Map<String, CachedNetworkWorkEntry>) {
        val entries = JSONArray()
        entriesByPath.forEach { (path, cached) ->
            entries.put(
                JSONObject()
                    .put("path", path)
                    .put("folderRevision", cached.folderRevision.toJson())
                    .put("kind", cached.shape.kind.name)
                    .put("episode", cached.shape.episode?.toJson()),
            )
        }
        val json = JSONObject()
            .put("version", VERSION)
            .put("savedAt", System.currentTimeMillis())
            .put("works", entries)
        val encoded = json.toString()
        if (encoded.toByteArray(Charsets.UTF_8).size > MAX_SIZE_BYTES) {
            clear()
            return
        }
        AtomicFiles.writeAtomic(file, encoded, Charsets.UTF_8)
    }

    @Synchronized
    fun clear() {
        file.delete()
    }

    companion object {
        const val DEFAULT_MAX_AGE_MS: Long = 24L * 60L * 60L * 1000L
        private const val VERSION = 2
        private const val MAX_SIZE_BYTES = 4L * 1024L * 1024L
    }
}

private fun NetworkEpisode.toJson(): JSONObject = JSONObject()
    .put("path", path)
    .put("title", title)
    .put("zip", zip)
    .put("revision", revision.toJson())

private fun JSONObject.toEpisode(): NetworkEpisode = NetworkEpisode(
    path = getString("path"),
    title = getString("title"),
    zip = getBoolean("zip"),
    revision = FileRevision.fromJson(getJSONObject("revision")),
)
