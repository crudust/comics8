package com.comics8.shared.db

import androidx.room.ColumnInfo
import androidx.room.ConstructedBy
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.RoomDatabaseConstructor
import androidx.room.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL
import com.comics8.core.model.EpisodeListingTotal
import com.comics8.core.source.WorkId

@Entity(
    tableName = "seen_toons",
    primaryKeys = ["sourceId", "toonId"],
    indices = [Index("toonId")],
)
data class SeenToon(
    val sourceId: String = WorkId.DEFAULT_SOURCE,
    @ColumnInfo(name = "toonId") val id: String,
    val title: String,
    val updatedAt: String?,
    val firstSeenAt: Long,
    val lastSeenAt: Long,
    val notifiedKey: String,
) {
    fun workId(): WorkId = WorkId(sourceId, id)
}

@Entity(
    tableName = "favorites",
    primaryKeys = ["sourceId", "toonId"],
    indices = [Index("savedAt"), Index("toonId")],
)
data class FavoriteToon(
    val sourceId: String = WorkId.DEFAULT_SOURCE,
    @ColumnInfo(name = "toonId") val id: String,
    val title: String,
    val thumbUrl: String,
    val href: String,
    val genre: String,
    val updatedAt: String?,
    val savedAt: Long,
) {
    fun workId(): WorkId = WorkId(sourceId, id)
}

@Dao
interface FavoriteDao {
    @Query("SELECT COUNT(*) FROM favorites")
    suspend fun count(): Int

    @Query("SELECT * FROM favorites ORDER BY COALESCE(updatedAt, '') DESC, savedAt DESC")
    suspend fun all(): List<FavoriteToon>

    @Query("SELECT * FROM favorites WHERE sourceId = :sourceId ORDER BY COALESCE(updatedAt, '') DESC, savedAt DESC")
    suspend fun bySource(sourceId: String): List<FavoriteToon>

    @Query("SELECT * FROM favorites WHERE toonId IN (:toonIds)")
    suspend fun byToonIds(toonIds: List<String>): List<FavoriteToon>

    @Query("SELECT * FROM favorites WHERE savedAt > :since ORDER BY savedAt DESC")
    suspend fun getSince(since: Long): List<FavoriteToon>

    @Query("SELECT * FROM favorites WHERE sourceId = :sourceId AND toonId = :toonId")
    suspend fun get(sourceId: String, toonId: String): FavoriteToon?

    @Query("SELECT EXISTS(SELECT 1 FROM favorites WHERE sourceId = :sourceId AND toonId = :toonId)")
    suspend fun exists(sourceId: String, toonId: String): Boolean

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: FavoriteToon)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<FavoriteToon>)

    @Query("UPDATE favorites SET updatedAt = :updatedAt WHERE sourceId = :sourceId AND toonId = :toonId")
    suspend fun updateUpdatedAt(sourceId: String, toonId: String, updatedAt: String)

    @Query("UPDATE favorites SET thumbUrl = :thumbUrl WHERE sourceId = :sourceId AND toonId = :toonId AND (thumbUrl IS NULL OR thumbUrl = '')")
    suspend fun updateThumbUrlIfBlank(sourceId: String, toonId: String, thumbUrl: String)

    @Query("DELETE FROM favorites WHERE sourceId = :sourceId AND toonId = :toonId")
    suspend fun delete(sourceId: String, toonId: String)
}

suspend fun FavoriteDao.get(workId: WorkId): FavoriteToon? = get(workId.sourceId, workId.toonId)

suspend fun FavoriteDao.exists(workId: WorkId): Boolean = exists(workId.sourceId, workId.toonId)

suspend fun FavoriteDao.updateUpdatedAt(workId: WorkId, updatedAt: String) =
    updateUpdatedAt(workId.sourceId, workId.toonId, updatedAt)

suspend fun FavoriteDao.updateThumbUrlIfBlank(workId: WorkId, thumbUrl: String) =
    updateThumbUrlIfBlank(workId.sourceId, workId.toonId, thumbUrl)

suspend fun FavoriteDao.delete(workId: WorkId) = delete(workId.sourceId, workId.toonId)

@Dao
interface SeenDao {
    @Query("SELECT COUNT(*) FROM seen_toons")
    suspend fun count(): Int

    @Query("SELECT * FROM seen_toons WHERE toonId IN (:toonIds)")
    suspend fun byToonIds(toonIds: List<String>): List<SeenToon>

    @Query("SELECT * FROM seen_toons")
    suspend fun all(): List<SeenToon>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<SeenToon>)
}

@Entity(
    tableName = "reader_settings",
    primaryKeys = ["sourceId", "toonId"],
    indices = [Index("updatedAt"), Index("toonId")],
)
data class ReaderSetting(
    val sourceId: String = WorkId.DEFAULT_SOURCE,
    val toonId: String,
    val viewMode: String,
    val readDirection: String,
    val splitMode: String = "FIT",
    val updatedAt: Long,
) {
    fun workId(): WorkId = WorkId(sourceId, toonId)
}

@Dao
interface ReaderSettingDao {
    @Query("SELECT COUNT(*) FROM reader_settings")
    suspend fun count(): Int

    @Query("SELECT * FROM reader_settings WHERE sourceId = :sourceId AND toonId = :toonId")
    suspend fun getSetting(sourceId: String, toonId: String): ReaderSetting?

    @Query("SELECT * FROM reader_settings WHERE toonId IN (:toonIds)")
    suspend fun byToonIds(toonIds: List<String>): List<ReaderSetting>

    @Query("SELECT * FROM reader_settings")
    suspend fun all(): List<ReaderSetting>

    @Query("SELECT * FROM reader_settings WHERE updatedAt > :since")
    suspend fun getSince(since: Long): List<ReaderSetting>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveSetting(setting: ReaderSetting)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveAll(settings: List<ReaderSetting>)
}

suspend fun ReaderSettingDao.getSetting(workId: WorkId): ReaderSetting? =
    getSetting(workId.sourceId, workId.toonId)

@Entity(
    tableName = "read_episodes",
    primaryKeys = ["sourceId", "toonId", "wrId"],
    indices = [Index("toonId"), Index("readAt")],
)
data class ReadEpisode(
    val sourceId: String = WorkId.DEFAULT_SOURCE,
    val toonId: String,
    val wrId: String,
    val readAt: Long,
    val lastPage: Int = 0,
) {
    fun workId(): WorkId = WorkId(sourceId, toonId)
}

@Dao
interface ReadEpisodeDao {
    @Query("SELECT COUNT(*) FROM read_episodes")
    suspend fun count(): Int

    @Query("SELECT * FROM read_episodes WHERE sourceId = :sourceId AND toonId = :toonId")
    suspend fun getReadEpisodes(sourceId: String, toonId: String): List<ReadEpisode>

    @Query("SELECT * FROM read_episodes WHERE toonId IN (:toonIds)")
    suspend fun byToonIds(toonIds: List<String>): List<ReadEpisode>

    @Query("SELECT * FROM read_episodes WHERE sourceId = :sourceId AND toonId = :toonId AND wrId = :wrId")
    suspend fun getReadEpisode(sourceId: String, toonId: String, wrId: String): ReadEpisode?

    @Query("SELECT * FROM read_episodes")
    suspend fun all(): List<ReadEpisode>

    @Query("SELECT * FROM read_episodes WHERE readAt > :since")
    suspend fun getSince(since: Long): List<ReadEpisode>

    @Query("SELECT COUNT(*) FROM read_episodes WHERE sourceId = :sourceId AND toonId = :toonId")
    suspend fun countByToon(sourceId: String, toonId: String): Int

    @Query(
        """
        SELECT sourceId AS sourceId, toonId AS toonId, COUNT(*) AS readCount
        FROM read_episodes
        WHERE toonId IN (:toonIds)
        GROUP BY sourceId, toonId
        """,
    )
    suspend fun countsByToonIds(toonIds: List<String>): List<WorkReadCount>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun markRead(item: ReadEpisode)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun markReadAll(items: List<ReadEpisode>)

    @Query("UPDATE read_episodes SET lastPage = :page, readAt = :readAt WHERE sourceId = :sourceId AND toonId = :toonId AND wrId = :wrId")
    suspend fun updateLastPage(
        sourceId: String,
        toonId: String,
        wrId: String,
        page: Int,
        readAt: Long,
    )

    @Query("DELETE FROM read_episodes WHERE sourceId = :sourceId AND toonId = :toonId")
    suspend fun deleteByToonId(sourceId: String, toonId: String)
}

data class WorkReadCount(
    val sourceId: String,
    val toonId: String,
    val readCount: Int,
) {
    fun storageKey(): String = WorkId(sourceId, toonId).storageKey()
}

suspend fun ReadEpisodeDao.getReadEpisodes(workId: WorkId): List<ReadEpisode> =
    getReadEpisodes(workId.sourceId, workId.toonId)

suspend fun ReadEpisodeDao.countByToon(workId: WorkId): Int =
    countByToon(workId.sourceId, workId.toonId)

suspend fun ReadEpisodeDao.getReadEpisode(workId: WorkId, wrId: String): ReadEpisode? =
    getReadEpisode(workId.sourceId, workId.toonId, wrId)

suspend fun ReadEpisodeDao.updateLastPage(workId: WorkId, wrId: String, page: Int, readAt: Long) =
    updateLastPage(workId.sourceId, workId.toonId, wrId, page, readAt)

suspend fun ReadEpisodeDao.deleteByToonId(workId: WorkId) =
    deleteByToonId(workId.sourceId, workId.toonId)

@Entity(
    tableName = "read_history",
    primaryKeys = ["sourceId", "toonId"],
    indices = [
        Index("lastReadAt"),
        Index("toonId"),
        Index(value = ["sourceId", "lastReadAt"], name = "index_read_history_sourceId_lastReadAt"),
    ],
)
data class ReadHistory(
    val sourceId: String = WorkId.DEFAULT_SOURCE,
    val toonId: String,
    val toonTitle: String,
    val toonThumbUrl: String,
    val toonHref: String,
    val lastWrId: String,
    val lastEpisodeTitle: String,
    val lastEpisodeHref: String,
    val lastReadOrder: Int,
    val totalEpisodes: Int,
    val lastReadAt: Long,
    val nextWrId: String? = null,
    val nextEpisodeTitle: String? = null,
    val nextEpisodeHref: String? = null,
    val hasNew: Boolean = false,
) {
    fun workId(): WorkId = WorkId(sourceId, toonId)
}

@Dao
interface ReadHistoryDao {
    @Query("SELECT COUNT(*) FROM read_history")
    suspend fun count(): Int

    @Query("SELECT * FROM read_history ORDER BY lastReadAt DESC")
    suspend fun all(): List<ReadHistory>

    @Query("SELECT * FROM read_history WHERE toonId IN (:toonIds)")
    suspend fun byToonIds(toonIds: List<String>): List<ReadHistory>

    @Query("SELECT * FROM read_history WHERE sourceId = :sourceId ORDER BY lastReadAt DESC")
    suspend fun bySource(sourceId: String): List<ReadHistory>

    @Query("SELECT * FROM read_history WHERE lastReadAt > :since ORDER BY lastReadAt DESC")
    suspend fun getSince(since: Long): List<ReadHistory>

    @Query("SELECT * FROM read_history WHERE sourceId = :sourceId AND toonId = :toonId")
    suspend fun get(sourceId: String, toonId: String): ReadHistory?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: ReadHistory)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<ReadHistory>)

    @Query("DELETE FROM read_history WHERE sourceId = :sourceId AND toonId = :toonId")
    suspend fun delete(sourceId: String, toonId: String)

    @Query("DELETE FROM read_history WHERE sourceId = :sourceId")
    suspend fun clearBySource(sourceId: String)
}

suspend fun ReadHistoryDao.get(workId: WorkId): ReadHistory? = get(workId.sourceId, workId.toonId)

suspend fun ReadHistoryDao.delete(workId: WorkId) = delete(workId.sourceId, workId.toonId)

@Entity(
    tableName = "tombstones",
    primaryKeys = ["entityType", "entityId"],
    indices = [Index("deletedAt")],
)
data class Tombstone(
    val entityType: String,
    val entityId: String,
    val deletedAt: Long,
)

@Dao
interface TombstoneDao {
    @Query("SELECT * FROM tombstones WHERE deletedAt > :since")
    suspend fun getSince(since: Long): List<Tombstone>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(item: Tombstone)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(items: List<Tombstone>)

    @Query("DELETE FROM tombstones WHERE entityType = :type AND entityId = :id")
    suspend fun delete(type: String, id: String)

    @Query("DELETE FROM tombstones WHERE entityType = :type AND entityId IN (:ids)")
    suspend fun deleteByIds(type: String, ids: List<String>)

    @Query("DELETE FROM tombstones WHERE deletedAt < :cutoff")
    suspend fun deleteOlderThan(cutoff: Long)
}

@Entity(
    tableName = "downloaded_episodes",
    primaryKeys = ["sourceId", "toonId", "wrId"],
    indices = [
        Index("toonId"),
        Index("downloadedAt"),
        Index(value = ["sourceId", "downloadedAt"], name = "index_downloaded_episodes_sourceId_downloadedAt"),
    ],
)
data class DownloadedEpisode(
    val sourceId: String = WorkId.DEFAULT_SOURCE,
    val toonId: String,
    val wrId: String,
    val toonTitle: String,
    val toonThumbUrl: String,
    val toonHref: String,
    val episodeTitle: String,
    val episodeHref: String,
    val imageCount: Int,
    val totalBytes: Long,
    val downloadedAt: Long,
    val localDirPath: String,
) {
    fun workId(): WorkId = WorkId(sourceId, toonId)
}

@Dao
interface DownloadedEpisodeDao {
    @Query("SELECT * FROM downloaded_episodes ORDER BY downloadedAt DESC")
    suspend fun all(): List<DownloadedEpisode>

    @Query("SELECT * FROM downloaded_episodes WHERE sourceId = :sourceId ORDER BY downloadedAt DESC")
    suspend fun bySource(sourceId: String): List<DownloadedEpisode>

    @Query("SELECT * FROM downloaded_episodes WHERE sourceId = :sourceId AND toonId = :toonId ORDER BY downloadedAt DESC")
    suspend fun byToon(sourceId: String, toonId: String): List<DownloadedEpisode>

    @Query("SELECT * FROM downloaded_episodes WHERE sourceId = :sourceId AND toonId = :toonId AND wrId = :wrId")
    suspend fun get(sourceId: String, toonId: String, wrId: String): DownloadedEpisode?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: DownloadedEpisode)

    @Query("DELETE FROM downloaded_episodes WHERE sourceId = :sourceId AND toonId = :toonId AND wrId = :wrId")
    suspend fun delete(sourceId: String, toonId: String, wrId: String)

    @Query("DELETE FROM downloaded_episodes WHERE sourceId = :sourceId AND toonId = :toonId")
    suspend fun deleteByToon(sourceId: String, toonId: String)
}

suspend fun DownloadedEpisodeDao.byToon(workId: WorkId): List<DownloadedEpisode> =
    byToon(workId.sourceId, workId.toonId)

suspend fun DownloadedEpisodeDao.get(workId: WorkId, wrId: String): DownloadedEpisode? =
    get(workId.sourceId, workId.toonId, wrId)

suspend fun DownloadedEpisodeDao.delete(workId: WorkId, wrId: String) =
    delete(workId.sourceId, workId.toonId, wrId)

suspend fun DownloadedEpisodeDao.deleteByToon(workId: WorkId) =
    deleteByToon(workId.sourceId, workId.toonId)

@Entity(
    tableName = "download_queue",
    primaryKeys = ["sourceId", "toonId", "wrId"],
    indices = [
        Index("sortOrder"),
        Index("status"),
    ],
)
data class DownloadQueueItem(
    val sourceId: String = WorkId.DEFAULT_SOURCE,
    val toonId: String,
    val wrId: String,
    val toonTitle: String,
    val toonThumbUrl: String,
    val toonHref: String,
    val episodeTitle: String,
    val episodeHref: String,
    val status: String,
    val errorMessage: String? = null,
    val sortOrder: Long,
    val createdAt: Long,
) {
    fun workId(): WorkId = WorkId(sourceId, toonId)
}

@Dao
interface DownloadQueueDao {
    @Query("SELECT * FROM download_queue ORDER BY sortOrder ASC, createdAt ASC")
    suspend fun all(): List<DownloadQueueItem>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<DownloadQueueItem>)

    @Query("UPDATE download_queue SET status = :status, errorMessage = :errorMessage WHERE sourceId = :sourceId AND toonId = :toonId AND wrId = :wrId")
    suspend fun updateStatus(sourceId: String, toonId: String, wrId: String, status: String, errorMessage: String?)

    @Query("DELETE FROM download_queue WHERE sourceId = :sourceId AND toonId = :toonId AND wrId = :wrId")
    suspend fun delete(sourceId: String, toonId: String, wrId: String)

    @Query("DELETE FROM download_queue WHERE sourceId = :sourceId AND toonId = :toonId")
    suspend fun deleteByToon(sourceId: String, toonId: String)

    @Query("DELETE FROM download_queue WHERE status = :status")
    suspend fun deleteByStatus(status: String)

    @Query("DELETE FROM download_queue")
    suspend fun clearAll()
}

@Entity(
    tableName = "toon_catalog",
    primaryKeys = ["sourceId", "toonId"],
    indices = [Index("toonId")],
)
data class ToonCatalogEntry(
    val sourceId: String = WorkId.DEFAULT_SOURCE,
    @ColumnInfo(name = "toonId") val id: String,
    /** Counted episode total; 0 means the listing has never been counted. */
    val totalEpisodes: Int = 0,
    val updatedAt: Long = 0L,
    /** Page count of the listing when it was counted (0 = never counted). */
    val lastPage: Int = 0,
    /** Page size in effect when it was counted (0 = never counted). */
    val pageSize: Int = 0,
    /** Correction learned by the counting sweep (see [EpisodeListingTotal.delta]). */
    val delta: Int = 0,
) {
    fun workId(): WorkId = WorkId(sourceId, id)

    fun total(): EpisodeListingTotal? =
        EpisodeListingTotal.fromStored(totalEpisodes, lastPage, pageSize, delta)

    companion object {
        fun of(workId: WorkId, total: EpisodeListingTotal?, updatedAt: Long): ToonCatalogEntry =
            ToonCatalogEntry(
                sourceId = workId.sourceId,
                id = workId.toonId,
                totalEpisodes = total?.count ?: 0,
                updatedAt = updatedAt,
                lastPage = total?.lastPage ?: 0,
                pageSize = total?.pageSize ?: 0,
                delta = total?.delta ?: 0,
            )
    }
}

@Dao
interface ToonCatalogDao {
    @Query("SELECT * FROM toon_catalog WHERE sourceId = :sourceId AND toonId = :toonId")
    suspend fun get(sourceId: String, toonId: String): ToonCatalogEntry?

    @Query("SELECT * FROM toon_catalog WHERE toonId IN (:toonIds)")
    suspend fun byToonIds(toonIds: List<String>): List<ToonCatalogEntry>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entry: ToonCatalogEntry)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(entries: List<ToonCatalogEntry>)
}

suspend fun ToonCatalogDao.get(workId: WorkId): ToonCatalogEntry? = get(workId.sourceId, workId.toonId)

/**
 * Persists a counted listing total.
 *
 * The only accepted writes are counts produced by a full sweep (or re-derived from a count whose
 * shape still matches), so [total] is never a guess. A row is left untouched when the incoming count
 * is null: an uncounted observation must not erase a count that was actually verified.
 */
suspend fun ToonCatalogDao.recordTotal(
    workId: WorkId,
    total: EpisodeListingTotal?,
    updatedAt: Long,
): Boolean {
    if (total == null || !total.isValid) return false
    val existing = get(workId)?.total()
    if (existing != null && existing == total) return false
    upsert(ToonCatalogEntry.of(workId, total, updatedAt))
    return true
}

/**
 * Batch form of [recordTotal]: every row is validated as a counted total, none is a guess.
 *
 * Existing rows are read once rather than per entry, and unchanged rows are skipped, so a sync batch
 * costs one read plus only the writes that actually move a total.
 */
suspend fun ToonCatalogDao.upsertAllCounted(entries: List<ToonCatalogEntry>) {
    val accepted = entries.mapNotNull { entry ->
        entry.total()?.let { entry.workId().storageKey() to entry }
    }
    if (accepted.isEmpty()) return
    val existing = accepted.map { it.second.id }.distinct()
        .chunked(SQLITE_IN_CHUNK_SIZE)
        .flatMap { chunk -> byToonIds(chunk) }
        .associate { it.workId().storageKey() to it.total() }
    val changed = accepted
        .filter { (key, entry) -> existing[key] != entry.total() }
        .map { it.second }
    if (changed.isNotEmpty()) upsertAll(changed)
}

internal const val SQLITE_IN_CHUNK_SIZE = 500

@Suppress("NO_ACTUAL_FOR_EXPECT", "KotlinNoActualForExpect")
expect object AppDatabaseConstructor : RoomDatabaseConstructor<AppDatabase> {
    override fun initialize(): AppDatabase
}

@Database(
    entities = [
        SeenToon::class,
        FavoriteToon::class,
        ReaderSetting::class,
        ReadEpisode::class,
        ReadHistory::class,
        Tombstone::class,
        DownloadedEpisode::class,
        DownloadQueueItem::class,
        ToonCatalogEntry::class,
    ],
    version = 17,
    exportSchema = false,
)
@ConstructedBy(AppDatabaseConstructor::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun seenDao(): SeenDao
    abstract fun favoriteDao(): FavoriteDao
    abstract fun readerSettingDao(): ReaderSettingDao
    abstract fun readEpisodeDao(): ReadEpisodeDao
    abstract fun readHistoryDao(): ReadHistoryDao
    abstract fun tombstoneDao(): TombstoneDao
    abstract fun downloadedEpisodeDao(): DownloadedEpisodeDao
    abstract fun downloadQueueDao(): DownloadQueueDao
    abstract fun toonCatalogDao(): ToonCatalogDao

    companion object {
        val MIGRATION_9_10: Migration = object : Migration(9, 10) {
            override fun migrate(connection: SQLiteConnection) {
                SchemaV10.statements().forEach { connection.execSQL(it) }
            }
        }
        val MIGRATION_10_11: Migration = object : Migration(10, 11) {
            override fun migrate(connection: SQLiteConnection) {
                connection.execSQL("ALTER TABLE reader_settings ADD COLUMN splitMode TEXT NOT NULL DEFAULT 'FIT'")
            }
        }
        val MIGRATION_11_12: Migration = object : Migration(11, 12) {
            override fun migrate(connection: SQLiteConnection) {
                connection.execSQL("CREATE INDEX IF NOT EXISTS index_seen_toons_toonId ON seen_toons(toonId)")
                connection.execSQL("CREATE INDEX IF NOT EXISTS index_favorites_toonId ON favorites(toonId)")
                connection.execSQL("CREATE INDEX IF NOT EXISTS index_reader_settings_updatedAt ON reader_settings(updatedAt)")
                connection.execSQL("CREATE INDEX IF NOT EXISTS index_read_episodes_toonId ON read_episodes(toonId)")
                connection.execSQL("CREATE INDEX IF NOT EXISTS index_read_episodes_readAt ON read_episodes(readAt)")
                connection.execSQL("CREATE INDEX IF NOT EXISTS index_read_history_toonId ON read_history(toonId)")
                connection.execSQL("CREATE INDEX IF NOT EXISTS index_tombstones_deletedAt ON tombstones(deletedAt)")
            }
        }
        val MIGRATION_12_13: Migration = object : Migration(12, 13) {
            override fun migrate(connection: SQLiteConnection) {
                // Ships without the shape columns: 13->14 and 14->15 add them. Changing a released
                // migration in place would duplicate columns.
                connection.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS toon_catalog (
                        sourceId TEXT NOT NULL,
                        toonId TEXT NOT NULL,
                        totalEpisodes INTEGER NOT NULL DEFAULT 0,
                        updatedAt INTEGER NOT NULL DEFAULT 0,
                        PRIMARY KEY (sourceId, toonId)
                    )
                    """.trimIndent(),
                )
                connection.execSQL("CREATE INDEX IF NOT EXISTS index_toon_catalog_toonId ON toon_catalog(toonId)")
                connection.execSQL(
                    """
                    INSERT OR IGNORE INTO toon_catalog (sourceId, toonId, totalEpisodes, updatedAt)
                    SELECT sourceId, toonId, totalEpisodes, lastReadAt FROM read_history WHERE totalEpisodes > 0
                    """.trimIndent(),
                )
            }
        }
        // Released in 0.2.45 and therefore frozen: it introduced the shape columns whose values the
        // next migration deliberately discards.
        val MIGRATION_13_14: Migration = object : Migration(13, 14) {
            override fun migrate(connection: SQLiteConnection) {
                connection.execSQL("ALTER TABLE toon_catalog ADD COLUMN exact INTEGER NOT NULL DEFAULT 0")
                connection.execSQL("ALTER TABLE toon_catalog ADD COLUMN lastPage INTEGER NOT NULL DEFAULT 0")
                connection.execSQL("ALTER TABLE toon_catalog ADD COLUMN lastPageItemCount INTEGER NOT NULL DEFAULT -1")
            }
        }
        val MIGRATION_14_15: Migration = object : Migration(14, 15) {
            override fun migrate(connection: SQLiteConnection) {
                // The counting contract replaced exact/last_page_item_count with page_size/delta, so
                // the table is rebuilt rather than patched: the old columns have to disappear, and
                // their counts were page-arithmetic guesses that are now re-counted from scratch.
                connection.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS toon_catalog_new (
                        sourceId TEXT NOT NULL,
                        toonId TEXT NOT NULL,
                        totalEpisodes INTEGER NOT NULL DEFAULT 0,
                        updatedAt INTEGER NOT NULL DEFAULT 0,
                        lastPage INTEGER NOT NULL DEFAULT 0,
                        pageSize INTEGER NOT NULL DEFAULT 0,
                        delta INTEGER NOT NULL DEFAULT 0,
                        PRIMARY KEY (sourceId, toonId)
                    )
                    """.trimIndent(),
                )
                connection.execSQL("DROP TABLE IF EXISTS toon_catalog")
                connection.execSQL("ALTER TABLE toon_catalog_new RENAME TO toon_catalog")
                connection.execSQL("CREATE INDEX IF NOT EXISTS index_toon_catalog_toonId ON toon_catalog(toonId)")
            }
        }

        val MIGRATION_15_16: Migration = object : Migration(15, 16) {
            override fun migrate(connection: SQLiteConnection) {
                connection.execSQL("CREATE INDEX IF NOT EXISTS index_reader_settings_toonId ON reader_settings(toonId)")
                connection.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_read_history_sourceId_lastReadAt ON read_history(sourceId, lastReadAt)",
                )
                connection.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_downloaded_episodes_sourceId_downloadedAt ON downloaded_episodes(sourceId, downloadedAt)",
                )
            }
        }

        val MIGRATION_16_17: Migration = object : Migration(16, 17) {
            override fun migrate(connection: SQLiteConnection) {
                connection.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS download_queue (
                        sourceId TEXT NOT NULL,
                        toonId TEXT NOT NULL,
                        wrId TEXT NOT NULL,
                        toonTitle TEXT NOT NULL,
                        toonThumbUrl TEXT NOT NULL,
                        toonHref TEXT NOT NULL,
                        episodeTitle TEXT NOT NULL,
                        episodeHref TEXT NOT NULL,
                        status TEXT NOT NULL,
                        errorMessage TEXT,
                        sortOrder INTEGER NOT NULL,
                        createdAt INTEGER NOT NULL,
                        PRIMARY KEY (sourceId, toonId, wrId)
                    )
                    """.trimIndent(),
                )
                connection.execSQL("CREATE INDEX IF NOT EXISTS index_download_queue_sortOrder ON download_queue(sortOrder)")
                connection.execSQL("CREATE INDEX IF NOT EXISTS index_download_queue_status ON download_queue(status)")
            }
        }

        val ALL_MIGRATIONS: Array<Migration> = arrayOf(
            MIGRATION_9_10,
            MIGRATION_10_11,
            MIGRATION_11_12,
            MIGRATION_12_13,
            MIGRATION_13_14,
            MIGRATION_14_15,
            MIGRATION_15_16,
            MIGRATION_16_17,
        )
    }
}

object SchemaV10 {
    const val DEFAULT_SOURCE = WorkId.DEFAULT_SOURCE

    fun statements(): List<String> = listOf(
        """
        CREATE TABLE IF NOT EXISTS favorites_new (
            sourceId TEXT NOT NULL,
            toonId TEXT NOT NULL,
            title TEXT NOT NULL,
            thumbUrl TEXT NOT NULL,
            href TEXT NOT NULL,
            genre TEXT NOT NULL,
            updatedAt TEXT,
            savedAt INTEGER NOT NULL,
            PRIMARY KEY (sourceId, toonId)
        )
        """.trimIndent(),
        """
        INSERT INTO favorites_new (sourceId, toonId, title, thumbUrl, href, genre, updatedAt, savedAt)
        SELECT '$DEFAULT_SOURCE', id, title, thumbUrl, href, genre, updatedAt, savedAt FROM favorites
        """.trimIndent(),
        "DROP TABLE favorites",
        "ALTER TABLE favorites_new RENAME TO favorites",
        "CREATE INDEX IF NOT EXISTS index_favorites_savedAt ON favorites(savedAt)",

        """
        CREATE TABLE IF NOT EXISTS seen_toons_new (
            sourceId TEXT NOT NULL,
            toonId TEXT NOT NULL,
            title TEXT NOT NULL,
            updatedAt TEXT,
            firstSeenAt INTEGER NOT NULL,
            lastSeenAt INTEGER NOT NULL,
            notifiedKey TEXT NOT NULL,
            PRIMARY KEY (sourceId, toonId)
        )
        """.trimIndent(),
        """
        INSERT INTO seen_toons_new (sourceId, toonId, title, updatedAt, firstSeenAt, lastSeenAt, notifiedKey)
        SELECT '$DEFAULT_SOURCE', id, title, updatedAt, firstSeenAt, lastSeenAt, notifiedKey FROM seen_toons
        """.trimIndent(),
        "DROP TABLE seen_toons",
        "ALTER TABLE seen_toons_new RENAME TO seen_toons",
        "UPDATE seen_toons SET notifiedKey = '$DEFAULT_SOURCE:' || notifiedKey WHERE notifiedKey NOT LIKE '%:%'",

        """
        CREATE TABLE IF NOT EXISTS reader_settings_new (
            sourceId TEXT NOT NULL,
            toonId TEXT NOT NULL,
            viewMode TEXT NOT NULL,
            readDirection TEXT NOT NULL,
            updatedAt INTEGER NOT NULL,
            PRIMARY KEY (sourceId, toonId)
        )
        """.trimIndent(),
        """
        INSERT INTO reader_settings_new (sourceId, toonId, viewMode, readDirection, updatedAt)
        SELECT '$DEFAULT_SOURCE', toonId, viewMode, readDirection, updatedAt FROM reader_settings
        """.trimIndent(),
        "DROP TABLE reader_settings",
        "ALTER TABLE reader_settings_new RENAME TO reader_settings",

        """
        CREATE TABLE IF NOT EXISTS read_history_new (
            sourceId TEXT NOT NULL,
            toonId TEXT NOT NULL,
            toonTitle TEXT NOT NULL,
            toonThumbUrl TEXT NOT NULL,
            toonHref TEXT NOT NULL,
            lastWrId TEXT NOT NULL,
            lastEpisodeTitle TEXT NOT NULL,
            lastEpisodeHref TEXT NOT NULL,
            lastReadOrder INTEGER NOT NULL,
            totalEpisodes INTEGER NOT NULL,
            lastReadAt INTEGER NOT NULL,
            nextWrId TEXT,
            nextEpisodeTitle TEXT,
            nextEpisodeHref TEXT,
            hasNew INTEGER NOT NULL,
            PRIMARY KEY (sourceId, toonId)
        )
        """.trimIndent(),
        """
        INSERT INTO read_history_new (
            sourceId, toonId, toonTitle, toonThumbUrl, toonHref, lastWrId, lastEpisodeTitle,
            lastEpisodeHref, lastReadOrder, totalEpisodes, lastReadAt, nextWrId, nextEpisodeTitle,
            nextEpisodeHref, hasNew
        )
        SELECT '$DEFAULT_SOURCE', toonId, toonTitle, toonThumbUrl, toonHref, lastWrId, lastEpisodeTitle,
            lastEpisodeHref, lastReadOrder, totalEpisodes, lastReadAt, nextWrId, nextEpisodeTitle,
            nextEpisodeHref, hasNew FROM read_history
        """.trimIndent(),
        "DROP TABLE read_history",
        "ALTER TABLE read_history_new RENAME TO read_history",
        "CREATE INDEX IF NOT EXISTS index_read_history_lastReadAt ON read_history(lastReadAt)",

        """
        CREATE TABLE IF NOT EXISTS read_episodes_new (
            sourceId TEXT NOT NULL,
            toonId TEXT NOT NULL,
            wrId TEXT NOT NULL,
            readAt INTEGER NOT NULL,
            lastPage INTEGER NOT NULL,
            PRIMARY KEY (sourceId, toonId, wrId)
        )
        """.trimIndent(),
        """
        INSERT INTO read_episodes_new (sourceId, toonId, wrId, readAt, lastPage)
        SELECT '$DEFAULT_SOURCE', toonId, wrId, readAt, lastPage FROM read_episodes
        """.trimIndent(),
        "DROP TABLE read_episodes",
        "ALTER TABLE read_episodes_new RENAME TO read_episodes",

        """
        CREATE TABLE IF NOT EXISTS downloaded_episodes_new (
            sourceId TEXT NOT NULL,
            toonId TEXT NOT NULL,
            wrId TEXT NOT NULL,
            toonTitle TEXT NOT NULL,
            toonThumbUrl TEXT NOT NULL,
            toonHref TEXT NOT NULL,
            episodeTitle TEXT NOT NULL,
            episodeHref TEXT NOT NULL,
            imageCount INTEGER NOT NULL,
            totalBytes INTEGER NOT NULL,
            downloadedAt INTEGER NOT NULL,
            localDirPath TEXT NOT NULL,
            PRIMARY KEY (sourceId, toonId, wrId)
        )
        """.trimIndent(),
        """
        INSERT INTO downloaded_episodes_new (
            sourceId, toonId, wrId, toonTitle, toonThumbUrl, toonHref, episodeTitle, episodeHref,
            imageCount, totalBytes, downloadedAt, localDirPath
        )
        SELECT '$DEFAULT_SOURCE', toonId, wrId, toonTitle, toonThumbUrl, toonHref, episodeTitle, episodeHref,
            imageCount, totalBytes, downloadedAt, localDirPath FROM downloaded_episodes
        """.trimIndent(),
        "DROP TABLE downloaded_episodes",
        "ALTER TABLE downloaded_episodes_new RENAME TO downloaded_episodes",
        "CREATE INDEX IF NOT EXISTS index_downloaded_episodes_toonId ON downloaded_episodes(toonId)",
        "CREATE INDEX IF NOT EXISTS index_downloaded_episodes_downloadedAt ON downloaded_episodes(downloadedAt)",

        "UPDATE tombstones SET entityId = '$DEFAULT_SOURCE:' || entityId WHERE entityId NOT LIKE '%:%'",
    )
}
