package app.favuno.player.data

import android.content.ContentResolver
import android.content.Intent
import android.net.Uri
import androidx.core.net.toUri
import androidx.room.withTransaction
import app.favuno.player.data.db.ChannelEntity
import app.favuno.player.data.db.EpisodeEntity
import app.favuno.player.data.db.FavunoDatabase
import app.favuno.player.data.db.MarkEntity
import app.favuno.player.data.db.MediaEntity
import app.favuno.player.data.db.MediaKind
import app.favuno.player.data.db.ProgramEntity
import app.favuno.player.data.db.SourceEntity
import app.favuno.player.data.db.SourceType
import app.favuno.player.data.demo.DemoContent
import app.favuno.player.data.net.ErrorKind
import app.favuno.player.data.net.Http
import app.favuno.player.data.net.LimitedInputStream
import app.favuno.player.data.net.SourceException
import app.favuno.player.data.net.Urls
import app.favuno.player.data.net.maybeGunzip
import app.favuno.player.data.net.toSourceException
import app.favuno.player.data.parser.EpgMatcher
import app.favuno.player.data.parser.M3uEntry
import app.favuno.player.data.parser.M3uParser
import app.favuno.player.data.parser.M3uResult
import app.favuno.player.data.parser.XmltvParser
import app.favuno.player.data.secure.SecretBox
import app.favuno.player.data.secure.SourceSecret
import app.favuno.player.data.xtream.Json
import app.favuno.player.data.xtream.XtreamClient
import app.favuno.player.data.xtream.int
import app.favuno.player.data.xtream.long
import app.favuno.player.data.xtream.obj
import app.favuno.player.data.xtream.text
import app.favuno.player.domain.Account
import app.favuno.player.domain.Validity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import java.io.InputStream
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.coroutineContext

/** Eingabe aus dem Assistenten. */
class SourceInput(val name: String, val type: SourceType, val secret: SourceSecret, val remember: Boolean = true, val allowInsecure: Boolean = false)

enum class ImportStage { CONNECT, CHANNELS, VIDEOS, EPG, DONE }

/** Abspielbarer Eintrag mit stabilem Schluessel. */
sealed interface Playable {
    val sourceId: Long
    val key: String
    data class Live(val channel: ChannelEntity) : Playable { override val sourceId get() = channel.sourceId; override val key get() = channel.key }
    data class Movie(val media: MediaEntity) : Playable { override val sourceId get() = media.sourceId; override val key get() = media.key }
    data class Episode(val series: MediaEntity, val episode: EpisodeEntity) : Playable { override val sourceId get() = episode.sourceId; override val key get() = episode.key }
}

class SourceRepository(
    private val db: FavunoDatabase,
    private val http: Http,
    private val box: SecretBox,
    private val resolver: ContentResolver,
    private val now: () -> Long = System::currentTimeMillis,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    /** Zugangsdaten von Quellen ohne „Anmeldung merken". Leben nur so lange wie der Prozess. */
    private val volatileSecrets = ConcurrentHashMap<Long, SourceSecret>()
    private val importLock = Mutex()

    // ---- Quellen verwalten ----

    suspend fun createDraft(input: SourceInput): Long = withContext(io) {
        val id = db.sources().insert(
            SourceEntity(
                name = input.name, type = input.type, draft = true, remember = input.remember, allowInsecure = input.allowInsecure, createdAt = now(),
                secret = if (input.remember) box.seal(input.secret.toJson(), SECRET) else null,
            ),
        )
        if (!input.remember) volatileSecrets[id] = input.secret
        id
    }

    suspend fun discard(id: Long) = withContext(io) { volatileSecrets.remove(id); db.sources().delete(id) }
    suspend fun discardDrafts() = withContext(io) { db.sources().deleteDrafts() }

    /** Uebernimmt einen geprueften Entwurf. Mit [replace] wird eine bestehende Liste ersetzt, Favoriten und Verlauf bleiben. */
    suspend fun commit(draftId: Long, replace: Long? = null): Long = withContext(io) {
        val draft = db.sources().get(draftId) ?: throw SourceException(ErrorKind.UNKNOWN)
        val old = replace?.let { db.sources().get(it) }
        if (old == null) { db.sources().update(draft.copy(draft = false)); return@withContext draftId }
        db.withTransaction {
            db.channels().clear(old.id); db.media().clear(old.id); db.media().clearEpisodes(old.id); db.programs().deleteOther(old.id, -1)
            db.channels().move(draftId, old.id); db.media().move(draftId, old.id); db.media().moveEpisodes(draftId, old.id); db.programs().move(draftId, old.id)
            db.sources().update(draft.copy(id = old.id, draft = false, createdAt = old.createdAt))
            db.sources().delete(draftId)
        }
        volatileSecrets.remove(old.id)
        volatileSecrets.remove(draftId)?.let { volatileSecrets[old.id] = it }
        old.id
    }

    suspend fun delete(id: Long) = withContext(io) {
        val source = db.sources().get(id) ?: return@withContext
        if (source.type == SourceType.M3U_FILE) secret(source)?.listUrl?.let { runCatching { resolver.releasePersistableUriPermission(it.toUri(), Intent.FLAG_GRANT_READ_URI_PERMISSION) } }
        volatileSecrets.remove(id)
        db.sources().delete(id)
    }

    suspend fun rename(id: Long, name: String) = withContext(io) { db.sources().get(id)?.let { db.sources().update(it.copy(name = name)) } }
    suspend fun allowInsecure(id: Long) = withContext(io) { db.sources().get(id)?.let { db.sources().update(it.copy(allowInsecure = true)) } }

    suspend fun setEpgUrl(id: Long, url: String?) = withContext(io) {
        val source = db.sources().get(id) ?: return@withContext
        val secret = (secret(source) ?: SourceSecret()).copy(epgUrl = url)
        if (source.remember) db.sources().update(source.copy(secret = box.seal(secret.toJson(), SECRET))) else volatileSecrets[id] = secret
    }

    fun secret(source: SourceEntity): SourceSecret? = volatileSecrets[source.id] ?: source.secret?.let { box.open(it, SECRET) }?.let(SourceSecret::fromJson)
    private fun requireSecret(source: SourceEntity) = secret(source) ?: throw SourceException(ErrorKind.SECRET_MISSING)

    private fun client(source: SourceEntity): XtreamClient {
        val s = requireSecret(source)
        return XtreamClient(http, s.server ?: throw SourceException(ErrorKind.SECRET_MISSING), s.username.orEmpty(), s.password.orEmpty(), source.allowInsecure)
    }

    // ---- Inhalte einlesen ----

    /** Liest Konto, Sender und Videothek. Der letzte gueltige Stand bleibt bis zum vollstaendigen Erfolg bestehen. */
    suspend fun importContent(id: Long, onStage: (ImportStage) -> Unit = {}) = withContext(io) {
        importLock.withLock {
            val source = db.sources().get(id) ?: throw SourceException(ErrorKind.UNKNOWN)
            try {
                when (source.type) {
                    SourceType.XTREAM -> importXtream(source, onStage)
                    SourceType.M3U_URL, SourceType.M3U_FILE -> importM3u(source, onStage)
                    SourceType.DEMO -> DemoContent.install(db, source.id, now())
                }
            } catch (e: CancellationException) { throw e
            } catch (e: Throwable) {
                coroutineContext.ensureActive()
                val error = e.toSourceException()
                db.sources().get(id)?.let { db.sources().update(it.copy(lastError = error.kind.name)) }
                throw error
            }
        }
    }

    private suspend fun importXtream(source: SourceEntity, onStage: (ImportStage) -> Unit) {
        onStage(ImportStage.CONNECT)
        val api = client(source)
        val account = refreshAccount(source, api)
        when (Validity.of(account.status, account.expiresAt, now())) {
            is Validity.Expired -> throw SourceException(ErrorKind.EXPIRED)
            is Validity.Problem -> if (Account.problem(account.status) != Account.Problem.OTHER) throw SourceException(ErrorKind.BLOCKED, account.status)
            else -> Unit
        }
        val password = requireSecret(source).password.orEmpty()
        fun image(url: String?) = url?.takeIf { it.startsWith("http") && (password.length < 4 || password !in it) }

        onStage(ImportStage.CHANNELS)
        val liveCategories = api.optional { categories("get_live_categories") }.orEmpty()
        var skipped = 0
        val channels = LinkedHashMap<String, ChannelEntity>()
        api.streams("get_live_streams") { it }.forEach { o ->
            val streamId = o.text("stream_id"); val name = o.text("name")
            if (streamId == null || name == null) { skipped++; return@forEach }
            val category = liveCategories[o.text("category_id")].orEmpty()
            val key = "live:$streamId"
            channels.putIfAbsent(key, ChannelEntity(source.id, key, channels.size, name, category, image(o.text("stream_icon")), o.text("epg_channel_id"), null, null, o.text("is_adult") == "1" || isAdult(category), streamId, null))
        }
        coroutineContext.ensureActive()

        onStage(ImportStage.VIDEOS)
        val media = LinkedHashMap<String, MediaEntity>()
        val vodCategories = api.optional { categories("get_vod_categories") }.orEmpty()
        api.optional { streams("get_vod_streams") { it } }.orEmpty().forEach { o ->
            val streamId = o.text("stream_id"); val name = o.text("name")
            if (streamId == null || name == null) { skipped++; return@forEach }
            val category = vodCategories[o.text("category_id")].orEmpty()
            val (title, year) = splitYear(name)
            media.putIfAbsent("movie:$streamId", MediaEntity(source.id, "movie:$streamId", MediaKind.MOVIE, media.size, title, category, image(o.text("stream_icon", "cover")), o.text("year") ?: year, o.text("plot"), rating(o), adult = o.text("is_adult") == "1" || isAdult(category), remoteId = streamId, extension = o.text("container_extension")))
        }
        val seriesCategories = api.optional { categories("get_series_categories") }.orEmpty()
        api.optional { streams("get_series") { it } }.orEmpty().forEach { o ->
            val seriesId = o.text("series_id"); val name = o.text("name")
            if (seriesId == null || name == null) { skipped++; return@forEach }
            val category = seriesCategories[o.text("category_id")].orEmpty()
            val (title, year) = splitYear(name)
            media.putIfAbsent("series:$seriesId", MediaEntity(source.id, "series:$seriesId", MediaKind.SERIES, media.size, title, category, image(o.text("cover")), o.text("releaseDate", "release_date", "year")?.take(4) ?: year, o.text("plot"), rating(o), adult = isAdult(category), remoteId = seriesId))
        }
        if (channels.isEmpty() && media.isEmpty()) throw SourceException(ErrorKind.EMPTY)
        store(source.id, channels.values.toList(), media.values.toList(), null, skipped)
    }

    /** Videothek ist optional: Fehler einzelner Bereiche verhindern Live-TV nicht. */
    private suspend fun <T> XtreamClient.optional(block: suspend XtreamClient.() -> T): T? = try { block() } catch (e: SourceException) {
        if (e.kind == ErrorKind.HTTP || e.kind == ErrorKind.BAD_RESPONSE) null else throw e
    }

    private suspend fun refreshAccount(source: SourceEntity, api: XtreamClient): Account {
        val account = api.account()
        db.sources().get(source.id)?.let {
            db.sources().update(it.copy(accountStatus = account.status, expiresAt = account.expiresAt, maxConnections = account.maxConnections, hlsAllowed = account.hlsAllowed, tsAllowed = account.tsAllowed, lastAccountCheckAt = now()))
        }
        return account
    }

    /** Nur Kontostatus, z. B. beim Zurueckkehren in die App. */
    suspend fun refreshAccount(id: Long) = withContext(io) {
        val source = db.sources().get(id)?.takeIf { it.type == SourceType.XTREAM } ?: return@withContext
        try { refreshAccount(source, client(source)) } catch (e: CancellationException) { throw e } catch (e: Exception) { throw e.toSourceException() }
    }

    private suspend fun importM3u(source: SourceEntity, onStage: (ImportStage) -> Unit) {
        onStage(ImportStage.CONNECT)
        val secret = requireSecret(source)
        val address = secret.listUrl ?: throw SourceException(ErrorKind.SECRET_MISSING)
        val base: HttpUrl?
        val result = if (source.type == SourceType.M3U_FILE) {
            base = null
            openFile(address).use { onStage(ImportStage.CHANNELS); M3uParser.parse(LimitedInputStream(it.maybeGunzip(), MAX_LIST), null) }
        } else {
            base = Urls.parse(address) ?: throw SourceException(ErrorKind.INVALID_URL)
            http.get(base, source.allowInsecure) { onStage(ImportStage.CHANNELS); M3uParser.parse(LimitedInputStream(it.maybeGunzip(), MAX_LIST), base) }
        }
        coroutineContext.ensureActive()
        val playlist = when (result) {
            is M3uResult.Playlist -> result
            // Ein einzelnes HLS-Manifest ist genau ein Sender, sofern eine Adresse zum Abspielen existiert.
            M3uResult.HlsManifest -> if (base == null) throw SourceException(ErrorKind.STREAM_NOT_LIST) else M3uResult.Playlist(listOf(M3uEntry(source.name, base.toString(), null, null, null, null)), null, 0)
        }
        onStage(ImportStage.VIDEOS)
        val built = M3uLibrary.build(source.id, playlist.entries) { box.seal(it, LOCATOR) }
        store(source.id, built.channels, built.media, built.episodes, playlist.skipped)
        if (secret.epgUrl == null && playlist.epgUrl != null) setEpgUrl(source.id, playlist.epgUrl)
    }

    private fun openFile(uri: String): InputStream = try { resolver.openInputStream(uri.toUri()) } catch (e: Exception) { throw SourceException(ErrorKind.FILE_ACCESS, cause = e) } ?: throw SourceException(ErrorKind.FILE_ACCESS)

    private suspend fun store(id: Long, channels: List<ChannelEntity>, media: List<MediaEntity>, episodes: List<EpisodeEntity>?, skipped: Int) = db.withTransaction {
        val epg = db.channels().all(id).associate { it.key to it.epgKey }
        db.channels().clear(id); db.media().clear(id)
        channels.chunked(500).forEach { part -> db.channels().insert(part.map { it.copy(epgKey = epg[it.key]) }) }
        media.chunked(500).forEach { db.media().insert(it) }
        if (episodes != null) { db.media().clearEpisodes(id); episodes.chunked(500).forEach { db.media().insertEpisodes(it) } }
        db.sources().get(id)?.let { db.sources().update(it.copy(lastSyncAt = now(), lastError = null, skippedEntries = skipped)) }
    }

    // ---- Programmfuehrer ----

    /** Schreibt in eine neue Generation und schaltet erst nach Erfolg um. Liefert die Zahl der Sender mit Programm. */
    suspend fun importEpg(id: Long, onProgress: (Int) -> Unit = {}): Int = withContext(io) {
        importLock.withLock {
            val source = db.sources().get(id) ?: throw SourceException(ErrorKind.UNKNOWN)
            if (source.type == SourceType.DEMO) return@withLock source.epgChannels
            val generation = maxOf(now(), source.epgGeneration + 1)
            try {
                val count = readEpg(source, generation, onProgress)
                count
            } catch (e: Throwable) {
                withContext(kotlinx.coroutines.NonCancellable) { db.programs().deleteGeneration(id, generation) }
                if (e is CancellationException) throw e
                coroutineContext.ensureActive()
                val error = e.toSourceException()
                db.sources().get(id)?.let { db.sources().update(it.copy(epgError = error.kind.name)) }
                throw error
            }
        }
    }

    private suspend fun readEpg(source: SourceEntity, generation: Long, onProgress: (Int) -> Unit): Int {
        val custom = requireSecret(source).epgUrl
        val url = if (custom != null) Urls.parse(custom) ?: throw SourceException(ErrorKind.INVALID_URL)
        else if (source.type == SourceType.XTREAM) client(source).xmltvUrl else throw SourceException(ErrorKind.EMPTY)
        val channels = db.channels().all(source.id)
        val matcher = EpgMatcher(channels.map { EpgMatcher.Candidate(it.key, it.tvgId, listOfNotNull(it.tvgName, it.name)) })
        val wantedIds = channels.mapNotNullTo(HashSet()) { it.tvgId?.lowercase() }
        var byName: Set<String>? = null
        val from = now() - 12 * HOUR; val to = now() + 8 * 24 * HOUR
        val batch = ArrayList<ProgramEntity>(1000)
        val seen = HashSet<String>()
        var total = 0
        val job = coroutineContext
        fun flush() { job.ensureActive(); if (batch.isNotEmpty()) { val copy = batch.toList(); batch.clear(); runBlocking { db.programs().insert(copy) }; onProgress(total) } }
        http.get(url, source.allowInsecure) { raw ->
            XmltvParser.parse(LimitedInputStream(raw.maybeGunzip(), MAX_EPG), onChannel = { cid, names -> matcher.channel(cid, names); byName = null }) { p ->
                if (p.stop <= from || p.start >= to) return@parse
                val names = byName ?: matcher.resolve(emptySet()).values.toSet().also { byName = it }
                if (p.channel.lowercase() !in wantedIds && p.channel !in names) return@parse
                seen += p.channel
                batch += ProgramEntity(0, source.id, generation, p.channel, p.start, p.stop, p.title, p.subtitle, p.description, p.image)
                total++
                if (batch.size >= 1000) flush()
            }
            flush()
        }
        val mapping = matcher.resolve(seen).filterValues { it in seen }
        db.withTransaction {
            channels.forEach { c -> if (c.epgKey != mapping[c.key]) db.channels().setEpgKey(source.id, c.key, mapping[c.key]) }
            db.programs().deleteOther(source.id, generation)
            db.sources().get(source.id)?.let { db.sources().update(it.copy(epgGeneration = generation, epgSyncAt = now(), epgError = if (mapping.isEmpty()) ErrorKind.EMPTY.name else null, epgChannels = mapping.size)) }
        }
        return mapping.size
    }

    /** Ergaenzt fuer einen einzelnen Xtream-Sender die Kurzvorschau, wenn kein XMLTV vorliegt. */
    suspend fun loadShortEpg(channel: ChannelEntity) = withContext(io) {
        val source = db.sources().get(channel.sourceId)?.takeIf { it.type == SourceType.XTREAM } ?: return@withContext
        if (channel.streamId == null) return@withContext
        val list = try { client(source).shortEpg(channel.streamId) } catch (e: CancellationException) { throw e } catch (_: Exception) { return@withContext }
        if (list.isEmpty()) return@withContext
        val epgKey = channel.epgKey ?: "short:${channel.streamId}"
        db.withTransaction {
            val generation = db.sources().get(source.id)?.epgGeneration ?: return@withTransaction
            db.programs().deleteFor(source.id, generation, epgKey, list.first().start)
            db.programs().insert(list.map { ProgramEntity(0, source.id, generation, epgKey, it.start, it.stop, it.title, null, it.description, null) })
            db.channels().setEpgKey(source.id, channel.key, epgKey)
        }
    }

    /** Vollstaendige Aktualisierung fuer Einstellungen und Hintergrunddienst. */
    suspend fun refresh(id: Long, onStage: (ImportStage) -> Unit = {}) {
        importContent(id, onStage)
        onStage(ImportStage.EPG)
        val source = db.sources().get(id) ?: return
        if (hasEpgSource(source)) try { importEpg(id) } catch (_: SourceException) { /* steht in epgError, Wiedergabe bleibt moeglich */ }
        onStage(ImportStage.DONE)
    }

    fun hasEpgSource(source: SourceEntity) = source.type == SourceType.XTREAM || source.type == SourceType.DEMO || secret(source)?.epgUrl != null

    // ---- Details und Wiedergabe ----

    suspend fun loadDetails(item: MediaEntity) = withContext(io) {
        if (item.detailsLoaded || item.remoteId == null) return@withContext
        val source = db.sources().get(item.sourceId)?.takeIf { it.type == SourceType.XTREAM } ?: return@withContext
        try {
            if (item.kind == MediaKind.MOVIE) {
                val root = client(source).vodInfo(item.remoteId)
                val info = root.obj("info") ?: emptyMap()
                val data = root.obj("movie_data") ?: emptyMap()
                db.media().update(
                    item.copy(
                        plot = info.text("plot", "description") ?: item.plot, year = item.year ?: info.text("releasedate", "release_date")?.take(4),
                        durationMin = info.long("duration_secs")?.takeIf { it > 0 }?.let { (it / 60).toInt() } ?: item.durationMin,
                        extension = data.text("container_extension") ?: item.extension, rating = item.rating ?: rating(info), detailsLoaded = true,
                    ),
                )
            } else {
                val root = client(source).seriesInfo(item.remoteId)
                val episodes = parseEpisodes(item, root)
                val info = root.obj("info") ?: emptyMap()
                db.withTransaction {
                    db.media().clearEpisodes(item.sourceId, item.key)
                    db.media().insertEpisodes(episodes)
                    db.media().update(item.copy(plot = info.text("plot") ?: item.plot, year = item.year ?: info.text("releaseDate", "release_date")?.take(4), detailsLoaded = true))
                }
            }
        } catch (e: CancellationException) { throw e } catch (e: Exception) { throw e.toSourceException() }
    }

    private fun parseEpisodes(series: MediaEntity, root: Json): List<EpisodeEntity> {
        // Uebliche Formen: {"1":[…]} oder [[…],[…]]
        val groups: List<Pair<Int?, Any?>> = when (val e = root["episodes"]) {
            is Map<*, *> -> e.entries.map { (it.key as? String)?.toIntOrNull() to it.value }
            is List<*> -> e.map { null to it }
            else -> emptyList()
        }
        return groups.flatMap { (season, value) ->
            val list = when (value) { is List<*> -> value; is Map<*, *> -> if (value["id"] != null) listOf(value) else value.values.toList(); else -> emptyList() }
            list.filterIsInstance<Map<*, *>>().mapIndexedNotNull { index, raw ->
                @Suppress("UNCHECKED_CAST") val o = raw as Json
                val id = o.text("id") ?: return@mapIndexedNotNull null
                val info = o.obj("info") ?: emptyMap()
                val number = o.int("episode_num") ?: (index + 1)
                EpisodeEntity(series.sourceId, "episode:$id", series.key, o.int("season") ?: season ?: 1, number, o.text("title")?.removePrefix(series.title)?.trim(' ', '-', '·') .orEmpty(), info.text("plot"), info.text("movie_image")?.takeIf { it.startsWith("http") }, info.long("duration_secs")?.takeIf { it > 0 }?.let { (it / 60).toInt() }, id, o.text("container_extension"))
            }
        }.sortedWith(compareBy({ it.season }, { it.number }))
    }

    /** Adressen in der Reihenfolge, in der sie versucht werden. Entstehen erst zur Wiedergabe. */
    suspend fun urls(item: Playable, preferTs: Boolean?): List<String> = withContext(io) {
        val source = db.sources().get(item.sourceId) ?: throw SourceException(ErrorKind.UNKNOWN)
        if (source.type == SourceType.DEMO) return@withContext listOf(DemoContent.clip(item))
        fun local(locator: ByteArray?) = listOf(locator?.let { box.open(it, LOCATOR) } ?: throw SourceException(ErrorKind.SECRET_MISSING))
        when (item) {
            is Playable.Live -> if (item.channel.streamId == null) local(item.channel.locator) else {
                val api = client(source)
                val order = when (preferTs) { true -> listOf(false, true); false -> listOf(true, false); null -> listOf(true, false).filter { if (it) source.hlsAllowed else source.tsAllowed } }
                order.ifEmpty { listOf(true, false) }.map { api.liveUrl(item.channel.streamId, it) }
            }
            is Playable.Movie -> if (item.media.remoteId == null) local(item.media.locator) else listOf(client(source).movieUrl(item.media.remoteId, item.media.extension ?: "mp4"))
            is Playable.Episode -> if (item.episode.remoteId == null) local(item.episode.locator) else listOf(client(source).episodeUrl(item.episode.remoteId, item.episode.extension ?: "mp4"))
        }
    }

    // ---- Demo ----

    /** Eigene, klar gekennzeichnete Quelle. Wird nur auf ausdruecklichen Wunsch angelegt. */
    suspend fun openDemo(name: String): Long = withContext(io) {
        val existing = db.sources().demo()
        val id = existing?.id ?: db.sources().insert(SourceEntity(name = name, type = SourceType.DEMO, createdAt = now()))
        DemoContent.install(db, id, now(), seedUserData = existing == null)
        id
    }

    suspend fun setFavorites(id: Long, keys: List<String>) = withContext(io) {
        db.withTransaction {
            db.user().clearMarks(id, MarkEntity.FAVORITE)
            keys.forEachIndexed { i, k -> db.user().mark(MarkEntity(id, MarkEntity.FAVORITE, k, now() + i)) }
        }
    }

    private companion object {
        const val SECRET = "source"
        const val LOCATOR = "locator"
        const val HOUR = 3_600_000L
        const val MAX_LIST = 200L * 1024 * 1024
        const val MAX_EPG = 1024L * 1024 * 1024

        fun rating(o: Json): String? = o.text("rating")?.toDoubleOrNull()?.takeIf { it in 0.1..10.0 }?.let { String.format(java.util.Locale.GERMANY, "%.1f", it) }
        val YEAR = Regex("^(.*\\S)\\s*[(\\[]((?:19|20)\\d{2})[)\\]]\\s*$")
        fun splitYear(name: String): Pair<String, String?> = YEAR.find(name)?.let { it.groupValues[1] to it.groupValues[2] } ?: (name to null)
    }
}

private val ADULT = Regex("(^|[^a-z0-9])(xxx|adults?|porn\\w*|erotik|erotic|18\\+|\\+18|ab 18|for adults)([^a-z0-9]|$)", RegexOption.IGNORE_CASE)
fun isAdult(category: String) = ADULT.containsMatchIn(category)

/** Verteilt M3U-Eintraege auf Sender, Filme und Serien. */
object M3uLibrary {
    class Result(val channels: List<ChannelEntity>, val media: List<MediaEntity>, val episodes: List<EpisodeEntity>)

    private val VIDEO = setOf("mp4", "mkv", "avi", "mov", "m4v", "webm", "wmv", "flv")
    private val EPISODE = Regex("^(.*?)[\\s._-]*S(\\d{1,2})[\\s._-]*E(\\d{1,4})[\\s._:-]*(.*)$", RegexOption.IGNORE_CASE)

    fun build(sourceId: Long, entries: List<M3uEntry>, seal: (String) -> ByteArray): Result {
        val channels = ArrayList<ChannelEntity>(); val media = LinkedHashMap<String, MediaEntity>(); val episodes = ArrayList<EpisodeEntity>()
        val used = HashMap<String, Int>()
        /** Gleiche Kennung und gleicher Name bleiben ueber Aktualisierungen stabil, Doppelte erhalten eine laufende Nummer. */
        fun key(prefix: String, vararg parts: String?): String {
            val hash = MessageDigest.getInstance("SHA-256").digest(parts.joinToString("\u0000").toByteArray()).take(10).joinToString("") { "%02x".format(it) }
            val n = used.merge("$prefix:$hash", 1, Int::plus)!!
            return if (n == 1) "$prefix:$hash" else "$prefix:$hash:$n"
        }
        entries.forEach { e ->
            val path = e.url.substringBefore('?').substringBefore('#')
            val extension = path.substringAfterLast('/').substringAfterLast('.', "").lowercase()
            val category = e.group.orEmpty()
            val adult = isAdult(category)
            val video = extension in VIDEO
            val match = if (video) EPISODE.find(e.name) else null
            when {
                match != null && match.groupValues[1].isNotBlank() -> {
                    val title = match.groupValues[1].trim()
                    val seriesKey = "series:" + MessageDigest.getInstance("SHA-256").digest("$category\u0000${title.lowercase()}".toByteArray()).take(10).joinToString("") { "%02x".format(it) }
                    media.getOrPut(seriesKey) { MediaEntity(sourceId, seriesKey, MediaKind.SERIES, media.size, title, category, e.logo, adult = adult, detailsLoaded = true) }
                    val season = match.groupValues[2].toInt(); val number = match.groupValues[3].toInt()
                    episodes += EpisodeEntity(sourceId, key("episode", seriesKey, "$season", "$number"), seriesKey, season, number, match.groupValues[4].trim(), image = e.logo, extension = extension, locator = seal(e.url))
                }
                video -> key("movie", e.tvgId, e.name).let { media[it] = MediaEntity(sourceId, it, MediaKind.MOVIE, media.size, e.name, category, e.logo, adult = adult, extension = extension, locator = seal(e.url), detailsLoaded = true) }
                else -> channels += ChannelEntity(sourceId, key("live", e.tvgId, e.name), channels.size, e.name, category, e.logo, e.tvgId, e.tvgName, null, adult, null, seal(e.url))
            }
        }
        return Result(channels, media.values.toList(), episodes)
    }
}
