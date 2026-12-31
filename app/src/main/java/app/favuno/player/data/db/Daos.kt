package app.favuno.player.data.db

import androidx.paging.PagingSource
import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

data class SourceCounts(val live: Int, val movies: Int, val series: Int, val withEpg: Int)
data class CategoryRow(val name: String, val count: Int)
data class LockableCategory(val name: String, val count: Int, val locked: Boolean, val adult: Boolean)
data class MediaRow(@Embedded val media: MediaEntity, val positionMs: Long?, val durationMs: Long?)

/** Eintrag fuer „Weiterschauen": Film oder zuletzt gesehene Episode einer Serie. */
data class ContinueRow(
    @Embedded val media: MediaEntity,
    val itemKey: String,
    val positionMs: Long,
    val durationMs: Long,
    val completed: Boolean,
    val season: Int?,
    val number: Int?,
)

private const val CHANNEL_ALLOWED =
    "(:showLocked OR (c.adult = 0 AND NOT EXISTS (SELECT 1 FROM locks l WHERE l.sourceId = c.sourceId AND l.category = c.category)))"
private const val MEDIA_ALLOWED =
    "(:showLocked OR (m.adult = 0 AND NOT EXISTS (SELECT 1 FROM locks l WHERE l.sourceId = m.sourceId AND l.category = m.category)))"

/** Erlaubt laut Jugendschutz und nicht vom Nutzer ausgeblendet. */
private const val CHANNEL_VISIBLE = "$CHANNEL_ALLOWED AND NOT EXISTS (SELECT 1 FROM marks x WHERE x.sourceId = c.sourceId AND x.kind = 'hidden' AND x.`key` = c.`key`) " +
    "AND NOT EXISTS (SELECT 1 FROM marks y WHERE y.sourceId = c.sourceId AND y.kind = 'hidden_category' AND y.`key` = 'LIVE|' || c.category)"
private const val MEDIA_VISIBLE = "$MEDIA_ALLOWED AND NOT EXISTS (SELECT 1 FROM marks y WHERE y.sourceId = m.sourceId AND y.kind = 'hidden_category' AND y.`key` = m.kind || '|' || m.category)"

@Dao
interface SourceDao {
    @Query("SELECT * FROM sources WHERE draft = 0 ORDER BY createdAt, id") fun observeAll(): Flow<List<SourceEntity>>
    @Query("SELECT * FROM sources WHERE id = :id") fun observe(id: Long): Flow<SourceEntity?>
    @Query("SELECT * FROM sources WHERE id = :id") suspend fun get(id: Long): SourceEntity?
    @Query("SELECT * FROM sources WHERE draft = 0 ORDER BY createdAt, id") suspend fun all(): List<SourceEntity>
    @Query("SELECT * FROM sources WHERE type = 'DEMO' LIMIT 1") suspend fun demo(): SourceEntity?
    @Insert suspend fun insert(source: SourceEntity): Long
    @Update suspend fun update(source: SourceEntity)
    @Query("DELETE FROM sources WHERE id = :id") suspend fun delete(id: Long)
    @Query("DELETE FROM sources WHERE draft = 1") suspend fun deleteDrafts()
    @Query(
        """SELECT (SELECT COUNT(*) FROM channels WHERE sourceId = :id) AS live,
        (SELECT COUNT(*) FROM media WHERE sourceId = :id AND kind = 'MOVIE') AS movies,
        (SELECT COUNT(*) FROM media WHERE sourceId = :id AND kind = 'SERIES') AS series,
        (SELECT COUNT(*) FROM channels c WHERE c.sourceId = :id AND c.epgKey IS NOT NULL AND EXISTS
            (SELECT 1 FROM programs p WHERE p.sourceId = c.sourceId AND p.epgKey = c.epgKey)) AS withEpg""",
    )
    fun observeCounts(id: Long): Flow<SourceCounts>
}

@Dao
interface ChannelDao {
    @Query("SELECT c.* FROM channels c WHERE c.sourceId = :sourceId AND $CHANNEL_VISIBLE ORDER BY c.position")
    fun observe(sourceId: Long, showLocked: Boolean): Flow<List<ChannelEntity>>
    @Query("SELECT * FROM channels WHERE sourceId = :sourceId ORDER BY position") suspend fun all(sourceId: Long): List<ChannelEntity>
    @Query("SELECT c.* FROM channels c WHERE c.sourceId = :sourceId AND c.`key` = :key AND $CHANNEL_ALLOWED")
    suspend fun find(sourceId: Long, key: String, showLocked: Boolean): ChannelEntity?
    /** Fuer die Verwaltung: auch Ausgeblendetes, aber nichts Gesperrtes. */
    @Query("SELECT c.* FROM channels c WHERE c.sourceId = :sourceId AND $CHANNEL_ALLOWED ORDER BY c.position") fun observeAllowed(sourceId: Long, showLocked: Boolean): Flow<List<ChannelEntity>>
    @Query("SELECT c.category AS name, COUNT(*) AS count FROM channels c WHERE c.sourceId = :sourceId AND c.category != '' AND $CHANNEL_ALLOWED GROUP BY c.category ORDER BY MIN(c.position)")
    fun observeAllCategories(sourceId: Long, showLocked: Boolean): Flow<List<CategoryRow>>
    /** Alle Muster aus [SearchTerms] muessen passen, unbenutzte sind „*". */
    @Query(
        """SELECT c.* FROM channels c WHERE c.sourceId = :sourceId AND $CHANNEL_VISIBLE
        AND c.name GLOB :a AND c.name GLOB :b AND c.name GLOB :c ORDER BY c.position LIMIT 60""",
    )
    suspend fun search(sourceId: Long, a: String, b: String, c: String, showLocked: Boolean): List<ChannelEntity>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insert(items: List<ChannelEntity>)
    @Query("DELETE FROM channels WHERE sourceId = :sourceId") suspend fun clear(sourceId: Long)
    @Query("UPDATE channels SET epgKey = :epgKey WHERE sourceId = :sourceId AND `key` = :key") suspend fun setEpgKey(sourceId: Long, key: String, epgKey: String?)
    @Query("UPDATE channels SET sourceId = :to WHERE sourceId = :from") suspend fun move(from: Long, to: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun addHistory(item: ChannelHistoryEntity)
    @Query(
        """SELECT c.* FROM channels c JOIN channel_history h ON h.sourceId = c.sourceId AND h.`key` = c.`key`
        WHERE c.sourceId = :sourceId AND $CHANNEL_VISIBLE ORDER BY h.watchedAt DESC LIMIT 1""",
    )
    suspend fun lastWatched(sourceId: Long, showLocked: Boolean): ChannelEntity?
}

@Dao
interface MediaDao {
    @Query(
        """SELECT m.*, p.positionMs, p.durationMs FROM media m
        LEFT JOIN progress p ON p.sourceId = m.sourceId AND p.`key` = m.`key` AND p.completed = 0
        WHERE m.sourceId = :sourceId AND m.kind = :kind AND (:category IS NULL OR m.category = :category) AND $MEDIA_VISIBLE ORDER BY m.position""",
    )
    fun paging(sourceId: Long, kind: MediaKind, category: String?, showLocked: Boolean): PagingSource<Int, MediaRow>
    @Query(
        """SELECT m.category AS name, COUNT(*) AS count FROM media m WHERE m.sourceId = :sourceId AND m.kind = :kind AND $MEDIA_VISIBLE
        GROUP BY m.category ORDER BY MIN(m.position)""",
    )
    fun observeCategories(sourceId: Long, kind: MediaKind, showLocked: Boolean): Flow<List<CategoryRow>>
    @Query("SELECT m.category AS name, COUNT(*) AS count FROM media m WHERE m.sourceId = :sourceId AND m.kind = :kind AND m.category != '' AND $MEDIA_ALLOWED GROUP BY m.category ORDER BY MIN(m.position)")
    fun observeAllCategories(sourceId: Long, kind: MediaKind, showLocked: Boolean): Flow<List<CategoryRow>>
    @Query("SELECT m.* FROM media m WHERE m.sourceId = :sourceId AND m.`key` = :key AND $MEDIA_ALLOWED")
    fun observe(sourceId: Long, key: String, showLocked: Boolean): Flow<MediaEntity?>
    @Query("SELECT * FROM media WHERE sourceId = :sourceId AND `key` = :key") suspend fun get(sourceId: Long, key: String): MediaEntity?
    @Query("SELECT m.* FROM media m WHERE m.sourceId = :sourceId AND m.kind = :kind AND m.poster IS NOT NULL AND $MEDIA_VISIBLE ORDER BY m.position LIMIT 1")
    fun observeCover(sourceId: Long, kind: MediaKind, showLocked: Boolean): Flow<MediaEntity?>
    @Query(
        """SELECT m.*, p.positionMs, p.durationMs FROM media m LEFT JOIN progress p ON p.sourceId = m.sourceId AND p.`key` = m.`key` AND p.completed = 0
        WHERE m.sourceId = :sourceId AND m.kind = :kind AND $MEDIA_VISIBLE
        AND m.title GLOB :a AND m.title GLOB :b AND m.title GLOB :c
        ORDER BY m.title GLOB :prefix DESC, m.title LIMIT 150""",
    )
    suspend fun search(sourceId: Long, kind: MediaKind, a: String, b: String, c: String, prefix: String, showLocked: Boolean): List<MediaRow>
    @Query(
        """SELECT m.*, p.positionMs, p.durationMs FROM media m JOIN marks k ON k.sourceId = m.sourceId AND k.`key` = m.`key` AND k.kind = 'watchlist'
        LEFT JOIN progress p ON p.sourceId = m.sourceId AND p.`key` = m.`key` AND p.completed = 0
        WHERE m.sourceId = :sourceId AND $MEDIA_ALLOWED ORDER BY k.addedAt DESC""",
    )
    fun observeWatchlist(sourceId: Long, showLocked: Boolean): Flow<List<MediaRow>>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insert(items: List<MediaEntity>)
    @Update suspend fun update(item: MediaEntity)
    @Query("DELETE FROM media WHERE sourceId = :sourceId") suspend fun clear(sourceId: Long)
    @Query("UPDATE media SET sourceId = :to WHERE sourceId = :from") suspend fun move(from: Long, to: Long)

    @Query("SELECT * FROM episodes WHERE sourceId = :sourceId AND seriesKey = :seriesKey ORDER BY season, number") fun observeEpisodes(sourceId: Long, seriesKey: String): Flow<List<EpisodeEntity>>
    @Query("SELECT * FROM episodes WHERE sourceId = :sourceId AND seriesKey = :seriesKey ORDER BY season, number") suspend fun episodes(sourceId: Long, seriesKey: String): List<EpisodeEntity>
    @Query("SELECT * FROM episodes WHERE sourceId = :sourceId AND `key` = :key") suspend fun episode(sourceId: Long, key: String): EpisodeEntity?
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insertEpisodes(items: List<EpisodeEntity>)
    @Query("DELETE FROM episodes WHERE sourceId = :sourceId") suspend fun clearEpisodes(sourceId: Long)
    @Query("DELETE FROM episodes WHERE sourceId = :sourceId AND seriesKey = :seriesKey") suspend fun clearEpisodes(sourceId: Long, seriesKey: String)
    @Query("UPDATE episodes SET sourceId = :to WHERE sourceId = :from") suspend fun moveEpisodes(from: Long, to: Long)
}

@Dao
interface ProgramDao {
    @Query(
        """SELECT p.* FROM programs p JOIN sources s ON s.id = p.sourceId AND p.generation = s.epgGeneration
        WHERE p.sourceId = :sourceId AND p.epgKey = :epgKey AND p.stop > :from AND p.start < :to ORDER BY p.start""",
    )
    fun observe(sourceId: Long, epgKey: String, from: Long, to: Long): Flow<List<ProgramEntity>>
    @Query(
        """SELECT p.* FROM programs p JOIN sources s ON s.id = p.sourceId AND p.generation = s.epgGeneration
        WHERE p.sourceId = :sourceId AND p.start <= :now AND p.stop > :now""",
    )
    fun observeNow(sourceId: Long, now: Long): Flow<List<ProgramEntity>>
    @Query(
        """SELECT MAX(p.start) FROM programs p JOIN sources s ON s.id = p.sourceId AND p.generation = s.epgGeneration WHERE p.sourceId = :sourceId""",
    )
    fun observeLastStart(sourceId: Long): Flow<Long?>
    @Insert suspend fun insert(items: List<ProgramEntity>)
    @Query("DELETE FROM programs WHERE sourceId = :sourceId AND generation != :keep") suspend fun deleteOther(sourceId: Long, keep: Long)
    @Query("DELETE FROM programs WHERE sourceId = :sourceId AND generation = :generation") suspend fun deleteGeneration(sourceId: Long, generation: Long)
    @Query("DELETE FROM programs WHERE sourceId = :sourceId AND generation = :generation AND epgKey = :epgKey AND stop > :from") suspend fun deleteFor(sourceId: Long, generation: Long, epgKey: String, from: Long)
    @Query("UPDATE programs SET sourceId = :to WHERE sourceId = :from") suspend fun move(from: Long, to: Long)
}

@Dao
interface UserDao {
    @Query("SELECT `key` FROM marks WHERE sourceId = :sourceId AND kind = :kind ORDER BY addedAt") fun observeMarks(sourceId: Long, kind: String): Flow<List<String>>
    @Query("SELECT EXISTS(SELECT 1 FROM marks WHERE sourceId = :sourceId AND kind = :kind AND `key` = :key)") suspend fun isMarked(sourceId: Long, kind: String, key: String): Boolean
    @Upsert suspend fun mark(mark: MarkEntity)
    @Upsert suspend fun markAll(marks: List<MarkEntity>)
    @Query("DELETE FROM marks WHERE sourceId = :sourceId AND kind = :kind AND `key` = :key") suspend fun unmark(sourceId: Long, kind: String, key: String)
    @Query("DELETE FROM marks WHERE sourceId = :sourceId AND kind = :kind") suspend fun clearMarks(sourceId: Long, kind: String)

    @Upsert suspend fun saveProgress(progress: ProgressEntity)
    @Query("SELECT * FROM progress WHERE sourceId = :sourceId AND `key` = :key") suspend fun progress(sourceId: Long, key: String): ProgressEntity?
    @Query("SELECT * FROM progress WHERE sourceId = :sourceId AND parentKey = :parentKey ORDER BY updatedAt DESC") fun observeProgress(sourceId: Long, parentKey: String): Flow<List<ProgressEntity>>
    @Query("DELETE FROM progress WHERE sourceId = :sourceId") suspend fun clearProgress(sourceId: Long)
    @Query("DELETE FROM channel_history WHERE sourceId = :sourceId") suspend fun clearHistory(sourceId: Long)
    @Query(
        """SELECT m.*, p.`key` AS itemKey, p.positionMs, p.durationMs, p.completed, e.season, e.number FROM progress p
        JOIN media m ON m.sourceId = p.sourceId AND m.`key` = p.parentKey
        LEFT JOIN episodes e ON e.sourceId = p.sourceId AND e.`key` = p.`key`
        WHERE p.sourceId = :sourceId AND p.completed = 0 AND p.positionMs > 0 AND $MEDIA_ALLOWED
        AND p.updatedAt = (SELECT MAX(q.updatedAt) FROM progress q WHERE q.sourceId = p.sourceId AND q.parentKey = p.parentKey AND q.completed = 0)
        ORDER BY p.updatedAt DESC LIMIT 20""",
    )
    fun observeContinue(sourceId: Long, showLocked: Boolean): Flow<List<ContinueRow>>

    @Query("SELECT * FROM reminders WHERE stop > :now ORDER BY start") fun observeReminders(now: Long): Flow<List<ReminderEntity>>
    @Query("SELECT * FROM reminders WHERE start > :now ORDER BY start") suspend fun pendingReminders(now: Long): List<ReminderEntity>
    @Query("SELECT * FROM reminders WHERE id = :id") suspend fun reminder(id: Long): ReminderEntity?
    @Query("SELECT * FROM reminders WHERE sourceId = :sourceId AND channelKey = :channelKey AND start = :start") suspend fun reminder(sourceId: Long, channelKey: String, start: Long): ReminderEntity?
    @Query("SELECT * FROM reminders WHERE sourceId = :sourceId") suspend fun remindersOf(sourceId: Long): List<ReminderEntity>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun addReminder(item: ReminderEntity): Long
    @Query("DELETE FROM reminders WHERE id = :id") suspend fun deleteReminder(id: Long)
    @Query("DELETE FROM reminders WHERE stop < :now") suspend fun deletePastReminders(now: Long)

    @Query(
        """SELECT x.name, SUM(x.n) AS count, EXISTS(SELECT 1 FROM locks l WHERE l.sourceId = :sourceId AND l.category = x.name) AS locked, MAX(x.adult) AS adult FROM (
        SELECT category AS name, COUNT(*) AS n, MIN(adult) AS adult FROM channels WHERE sourceId = :sourceId GROUP BY category
        UNION ALL SELECT category AS name, COUNT(*) AS n, MIN(adult) AS adult FROM media WHERE sourceId = :sourceId GROUP BY category) x
        GROUP BY x.name ORDER BY x.name COLLATE NOCASE""",
    )
    fun observeLockable(sourceId: Long): Flow<List<LockableCategory>>
    @Upsert suspend fun lock(lock: LockEntity)
    @Query("DELETE FROM locks WHERE sourceId = :sourceId AND category = :category") suspend fun unlock(sourceId: Long, category: String)
}
