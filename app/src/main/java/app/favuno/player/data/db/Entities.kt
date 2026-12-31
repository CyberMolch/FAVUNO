package app.favuno.player.data.db

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

enum class SourceType { XTREAM, M3U_URL, M3U_FILE, DEMO }

/**
 * Eine Wiedergabeliste. Server, Benutzername, Passwort und Adressen liegen ausschliesslich
 * verschluesselt in [secret]. Ist [remember] aus, bleibt [secret] leer und die Zugangsdaten
 * existieren nur im Arbeitsspeicher.
 */
@Entity(tableName = "sources")
data class SourceEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val type: SourceType,
    val secret: ByteArray? = null,
    val remember: Boolean = true,
    val allowInsecure: Boolean = false,
    /** Entwurf des Assistenten, noch nicht uebernommen. */
    val draft: Boolean = false,
    val accountStatus: String? = null,
    val expiresAt: Long? = null,
    val maxConnections: Int? = null,
    val hlsAllowed: Boolean = true,
    val tsAllowed: Boolean = true,
    val lastSyncAt: Long? = null,
    val lastAccountCheckAt: Long? = null,
    val lastError: String? = null,
    val epgSyncAt: Long? = null,
    val epgError: String? = null,
    val epgChannels: Int = 0,
    /** Aktive EPG-Generation. Neue Daten werden erst nach vollstaendigem Import umgeschaltet. */
    val epgGeneration: Long = 0,
    val skippedEntries: Int = 0,
    val createdAt: Long = 0,
) {
    override fun equals(other: Any?) = other is SourceEntity && other.id == id && other.copy(secret = null).toString() == copy(secret = null).toString() &&
        (other.secret?.contentHashCode() ?: 0) == (secret?.contentHashCode() ?: 0)
    override fun hashCode() = id.hashCode()
}

@Entity(
    tableName = "channels", primaryKeys = ["sourceId", "key"],
    foreignKeys = [ForeignKey(SourceEntity::class, ["id"], ["sourceId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("sourceId", "position"), Index("sourceId", "epgKey")],
)
data class ChannelEntity(
    val sourceId: Long,
    val key: String,
    val position: Int,
    val name: String,
    val category: String,
    val logo: String?,
    /** Kennung aus der Liste (tvg-id bzw. epg_channel_id). */
    val tvgId: String?,
    val tvgName: String?,
    /** Aufgeloeste XMLTV-Kanalkennung oder null. */
    val epgKey: String?,
    val adult: Boolean,
    /** Xtream-Stream-Nummer oder null. */
    val streamId: String?,
    /** Verschluesselte Adresse bei M3U-Quellen. */
    val locator: ByteArray?,
) {
    override fun equals(other: Any?) = other is ChannelEntity && other.sourceId == sourceId && other.key == key &&
        other.position == position && other.name == name && other.category == category && other.logo == logo && other.epgKey == epgKey && other.adult == adult
    override fun hashCode() = key.hashCode()
}

enum class MediaKind { MOVIE, SERIES }

@Entity(
    tableName = "media", primaryKeys = ["sourceId", "key"],
    foreignKeys = [ForeignKey(SourceEntity::class, ["id"], ["sourceId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("sourceId", "kind", "position"), Index("sourceId", "kind", "category")],
)
data class MediaEntity(
    val sourceId: Long,
    val key: String,
    val kind: MediaKind,
    val position: Int,
    val title: String,
    val category: String,
    val poster: String? = null,
    val year: String? = null,
    val plot: String? = null,
    val rating: String? = null,
    val durationMin: Int? = null,
    val adult: Boolean = false,
    val remoteId: String? = null,
    val extension: String? = null,
    val locator: ByteArray? = null,
    val detailsLoaded: Boolean = false,
) {
    override fun equals(other: Any?) = other is MediaEntity && other.sourceId == sourceId && other.key == key && other.title == title &&
        other.poster == poster && other.plot == plot && other.year == year && other.durationMin == durationMin && other.detailsLoaded == detailsLoaded && other.category == category
    override fun hashCode() = key.hashCode()
}

@Entity(
    tableName = "episodes", primaryKeys = ["sourceId", "key"],
    foreignKeys = [ForeignKey(SourceEntity::class, ["id"], ["sourceId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("sourceId", "seriesKey", "season", "number")],
)
data class EpisodeEntity(
    val sourceId: Long,
    val key: String,
    val seriesKey: String,
    val season: Int,
    val number: Int,
    val title: String,
    val plot: String? = null,
    val image: String? = null,
    val durationMin: Int? = null,
    val remoteId: String? = null,
    val extension: String? = null,
    val locator: ByteArray? = null,
) {
    override fun equals(other: Any?) = other is EpisodeEntity && other.sourceId == sourceId && other.key == key && other.title == title && other.season == season && other.number == number
    override fun hashCode() = key.hashCode()
}

@Entity(
    tableName = "programs",
    foreignKeys = [ForeignKey(SourceEntity::class, ["id"], ["sourceId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("sourceId", "generation", "epgKey", "start")],
)
data class ProgramEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sourceId: Long,
    val generation: Long,
    val epgKey: String,
    val start: Long,
    val stop: Long,
    val title: String,
    val subtitle: String? = null,
    val description: String? = null,
    val image: String? = null,
)

/** Favoriten, Merkliste und Ausgeblendetes. Bleiben beim Aktualisieren einer Liste erhalten. */
@Entity(
    tableName = "marks", primaryKeys = ["sourceId", "kind", "key"],
    foreignKeys = [ForeignKey(SourceEntity::class, ["id"], ["sourceId"], onDelete = ForeignKey.CASCADE)],
)
data class MarkEntity(val sourceId: Long, val kind: String, val key: String, val addedAt: Long) {
    companion object {
        const val FAVORITE = "favorite"
        const val WATCHLIST = "watchlist"
        /** Einzelner Sender. */
        const val HIDDEN = "hidden"
        /** Kategorie, Schluessel „LIVE|Name", „MOVIE|Name" oder „SERIES|Name". */
        const val HIDDEN_CATEGORY = "hidden_category"
    }
}

/** Abspielstand von Filmen und Episoden sowie zuletzt gesehene Sender (duration = 0). */
@Entity(
    tableName = "progress", primaryKeys = ["sourceId", "key"],
    foreignKeys = [ForeignKey(SourceEntity::class, ["id"], ["sourceId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("sourceId", "updatedAt")],
)
data class ProgressEntity(
    val sourceId: Long,
    val key: String,
    /** Film- oder Serienschluessel, zu dem dieser Eintrag gehoert. */
    val parentKey: String,
    val positionMs: Long,
    val durationMs: Long,
    val completed: Boolean,
    val updatedAt: Long,
)

@Entity(
    tableName = "channel_history", primaryKeys = ["sourceId", "key"],
    foreignKeys = [ForeignKey(SourceEntity::class, ["id"], ["sourceId"], onDelete = ForeignKey.CASCADE)],
)
data class ChannelHistoryEntity(val sourceId: Long, val key: String, val watchedAt: Long)

@Entity(
    tableName = "reminders",
    foreignKeys = [ForeignKey(SourceEntity::class, ["id"], ["sourceId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("sourceId", "channelKey", "start", unique = true)],
)
data class ReminderEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sourceId: Long,
    val channelKey: String,
    val channelName: String,
    val title: String,
    val start: Long,
    val stop: Long,
)

/** Vom Nutzer gesperrte Kategorien (Jugendschutz). */
@Entity(
    tableName = "locks", primaryKeys = ["sourceId", "category"],
    foreignKeys = [ForeignKey(SourceEntity::class, ["id"], ["sourceId"], onDelete = ForeignKey.CASCADE)],
)
data class LockEntity(val sourceId: Long, val category: String)
