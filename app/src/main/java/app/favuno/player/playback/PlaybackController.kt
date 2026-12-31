package app.favuno.player.playback

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import app.favuno.player.data.Playable
import app.favuno.player.data.SourceRepository
import app.favuno.player.data.db.ChannelHistoryEntity
import app.favuno.player.data.db.FavunoDatabase
import app.favuno.player.data.db.ProgressEntity
import app.favuno.player.data.db.SourceType
import app.favuno.player.data.net.CleartextBlockedException
import app.favuno.player.data.net.ErrorKind
import app.favuno.player.data.net.Http
import app.favuno.player.data.net.toSourceException
import app.favuno.player.data.prefs.BufferMode
import app.favuno.player.data.prefs.LiveFormat
import app.favuno.player.data.prefs.Settings
import app.favuno.player.data.prefs.SettingsStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Locale

enum class PlayStatus { IDLE, LOADING, PLAYING, PAUSED, ERROR, ENDED }
enum class PlayError { NETWORK, REFUSED, FORMAT, INSECURE, ACCESS, UNKNOWN }

data class TrackOption(val type: Int, val group: Int, val index: Int, val label: String, val selected: Boolean)

data class PlayerState(
    val item: Playable? = null,
    val status: PlayStatus = PlayStatus.IDLE,
    val error: PlayError? = null,
    val retry: Int = 0,
    val videoWidth: Int = 0,
    val videoHeight: Int = 0,
    val isLive: Boolean = false,
    /** Bei Live-Signalen nur, wenn der Stream ein suchbares Fenster anbietet. Sonst trennt „Stopp" die Verbindung. */
    val canPause: Boolean = true,
    val canSeek: Boolean = false,
    val behindLive: Boolean = false,
    val audio: List<TrackOption> = emptyList(),
    val text: List<TrackOption> = emptyList(),
) {
    val busy get() = status == PlayStatus.LOADING
    val active get() = status == PlayStatus.PLAYING || status == PlayStatus.LOADING
}

data class PlayPosition(val position: Long = 0, val duration: Long = 0, val buffered: Long = 0) {
    val fraction get() = if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
}

/**
 * Genau eine Wiedergabesitzung fuer Vorschau und Vollbild. Drehen und der Wechsel ins Vollbild tauschen nur
 * die Anzeigeflaeche, der Stream laeuft mit derselben Verbindung weiter.
 */
@OptIn(UnstableApi::class)
class PlaybackController(
    private val context: Context,
    private val scope: CoroutineScope,
    private val repository: SourceRepository,
    private val db: FavunoDatabase,
    private val http: Http,
    private val settings: SettingsStore,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private class Candidate(val url: String, val mime: String?)

    private val _state = MutableStateFlow(PlayerState())
    val state: StateFlow<PlayerState> = _state.asStateFlow()
    private val _position = MutableStateFlow(PlayPosition())
    val position: StateFlow<PlayPosition> = _position.asStateFlow()
    private val _player = MutableStateFlow<ExoPlayer?>(null)
    val player: StateFlow<ExoPlayer?> = _player.asStateFlow()

    private var session: MediaSession? = null
    private var playerConfig: Pair<Boolean, BufferMode>? = null
    private var candidates: List<Candidate> = emptyList()
    private var candidate = 0
    private var allowInsecure = false
    private var loadJob: Job? = null
    private var retryJob: Job? = null
    private var tickJob: Job? = null
    private var suspended = false
    private var lastSaved = 0L
    private var playingSince = 0L

    // ---- Steuerung ----

    /** Startet [item]. Laeuft es bereits, bleibt die Verbindung bestehen. */
    fun play(item: Playable, fromStart: Boolean = false) {
        val s = _state.value
        if (!fromStart && s.item?.key == item.key && s.item.sourceId == item.sourceId && s.active) return
        saveProgress()
        retryJob?.cancel(); loadJob?.cancel()
        _player.value?.stop()
        suspended = false
        _state.value = PlayerState(item, PlayStatus.LOADING, isLive = item is Playable.Live)
        _position.value = PlayPosition()
        loadJob = scope.launch {
            try {
                val prefs = settings.current()
                val source = db.sources().get(item.sourceId)
                allowInsecure = source?.allowInsecure == true
                val urls = repository.urls(item, when (prefs.liveFormat) { LiveFormat.AUTO -> null; LiveFormat.HLS -> false; LiveFormat.TS -> true })
                candidates = urls.flatMap { url ->
                    val name = url.substringBefore('?').substringAfterLast('/')
                    // Adressen ohne Endung koennen MPEG-TS oder HLS sein. Erst erkennen lassen, dann HLS versuchen.
                    if (item is Playable.Live && '.' !in name) listOf(Candidate(url, null), Candidate(url, MimeTypes.APPLICATION_M3U8)) else listOf(Candidate(url, null))
                }
                candidate = 0
                val start = if (item is Playable.Live || fromStart) 0 else db.user().progress(item.sourceId, item.key)?.takeIf { !it.completed }?.positionMs ?: 0
                if (item is Playable.Live) db.channels().addHistory(ChannelHistoryEntity(item.sourceId, item.key, now()))
                val player = ensurePlayer(prefs)
                player.repeatMode = if (item is Playable.Live && source?.type == SourceType.DEMO) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
                applyTrackSettings(player, prefs, reset = true)
                open(player, start)
            } catch (e: CancellationException) { throw e
            } catch (e: Exception) { fail(if (e.toSourceException().kind == ErrorKind.SECRET_MISSING) PlayError.ACCESS else PlayError.UNKNOWN) }
        }
    }

    private fun open(player: ExoPlayer, start: Long) {
        val c = candidates[candidate]
        val item = MediaItem.Builder().setUri(c.url).setMimeType(c.mime).setMediaMetadata(MediaMetadata.Builder().setTitle(title()).build()).build()
        val data = DefaultDataSource.Factory(context, OkHttpDataSource.Factory(http.client(allowInsecure)).setUserAgent(Http.USER_AGENT))
        player.setMediaSource(DefaultMediaSourceFactory(data).createMediaSource(item), if (start > 0) start else C.TIME_UNSET)
        player.prepare()
        player.playWhenReady = true
        startTicker()
    }

    private fun title() = when (val i = _state.value.item) {
        is Playable.Live -> i.channel.name
        is Playable.Movie -> i.media.title
        is Playable.Episode -> i.series.title
        null -> null
    }

    fun toggle() {
        val s = _state.value; val p = _player.value
        when {
            s.item == null -> Unit
            p == null || s.status == PlayStatus.ERROR || s.status == PlayStatus.IDLE -> retry()
            s.status == PlayStatus.ENDED -> { p.seekTo(0); p.play() }
            p.playWhenReady && !s.canPause -> { p.stop(); _state.update { it.copy(status = PlayStatus.PAUSED) } }
            p.playWhenReady && p.playbackState != Player.STATE_IDLE -> { p.pause(); saveProgress() }
            p.playbackState == Player.STATE_IDLE -> retry()
            else -> p.play()
        }
    }

    fun pause() { val p = _player.value ?: return; if (_state.value.canPause) p.pause() else p.stop(); saveProgress() }
    fun seekTo(ms: Long) { _player.value?.let { if (_state.value.canSeek) { it.seekTo(ms.coerceIn(0, maxOf(0, it.duration.takeIf { d -> d > 0 } ?: Long.MAX_VALUE))); tick() } } }
    fun seekBy(ms: Long) = seekTo((_player.value?.currentPosition ?: 0) + ms)
    fun toLive() { _player.value?.let { it.seekToDefaultPosition(); it.play() } }
    fun retry() { _state.value.item?.let { _state.update { s -> s.copy(status = PlayStatus.IDLE, retry = 0) }; play(it) } }

    /** Beendet die Verbindung und gibt Decoder und Netzwerk frei. */
    fun stop() {
        saveProgress()
        loadJob?.cancel(); retryJob?.cancel(); tickJob?.cancel()
        session?.release(); session = null
        _player.value?.release(); _player.value = null
        playerConfig = null; suspended = false
        _state.value = PlayerState(); _position.value = PlayPosition()
    }

    /** App im Hintergrund: Live-Verbindung trennen, Filme anhalten. */
    fun onBackground() {
        val p = _player.value ?: return
        saveProgress()
        retryJob?.cancel()
        if (_state.value.isLive) { suspended = _state.value.active; p.stop() } else p.pause()
    }

    fun onForeground() {
        if (!suspended) return
        suspended = false
        _player.value?.let { it.seekToDefaultPosition(); it.prepare(); it.play() }
    }

    fun select(option: TrackOption?) {
        val p = _player.value ?: return
        val b = p.trackSelectionParameters.buildUpon()
        if (option == null) b.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
        else {
            val group = p.currentTracks.groups.getOrNull(option.group) ?: return
            b.setTrackTypeDisabled(option.type, false).setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, option.index))
        }
        p.trackSelectionParameters = b.build()
    }

    /** Uebernimmt geaenderte Sprach- und Untertitelvorgaben sofort in die laufende Wiedergabe. */
    suspend fun applySettings() { _player.value?.let { applyTrackSettings(it, settings.current(), reset = false) } }

    private fun applyTrackSettings(p: ExoPlayer, s: Settings, reset: Boolean) {
        val b = p.trackSelectionParameters.buildUpon()
        if (reset) b.clearOverrides()
        p.trackSelectionParameters = b.setPreferredAudioLanguage(s.audioLanguage.ifEmpty { null }).setPreferredTextLanguage(s.subtitleLanguage)
            .setSelectUndeterminedTextLanguage(s.subtitles).setTrackTypeDisabled(C.TRACK_TYPE_TEXT, !s.subtitles).build()
    }

    // ---- Player ----

    private fun ensurePlayer(s: Settings): ExoPlayer {
        val config = s.softwareDecoder to s.buffer
        _player.value?.let { if (playerConfig == config) return it }
        session?.release(); _player.value?.release()
        val selector = MediaCodecSelector { mime, secure, tunneling ->
            MediaCodecSelector.DEFAULT.getDecoderInfos(mime, secure, tunneling).let { list -> if (s.softwareDecoder) list.sortedByDescending { it.softwareOnly } else list }
        }
        val (min, max, play) = when (s.buffer) { BufferMode.SHORT -> Triple(8_000, 15_000, 1_000); BufferMode.NORMAL -> Triple(25_000, 50_000, 1_500); BufferMode.LARGE -> Triple(50_000, 120_000, 4_000) }
        val player = ExoPlayer.Builder(context, DefaultRenderersFactory(context).setMediaCodecSelector(selector).setEnableDecoderFallback(true))
            .setLoadControl(DefaultLoadControl.Builder().setBufferDurationsMs(min, max, play, play * 2).build())
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
            .setHandleAudioBecomingNoisy(true).build()
        player.addListener(listener)
        session = MediaSession.Builder(context, player).setId("favuno").build()
        playerConfig = config
        _player.value = player
        return player
    }

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) = publish(player)
        override fun onPlayerError(error: PlaybackException) = handle(error)
        override fun onPlaybackStateChanged(state: Int) { if (state == Player.STATE_ENDED) ended() }
        override fun onIsPlayingChanged(isPlaying: Boolean) { if (isPlaying) playingSince = now() }
    }

    private fun publish(p: Player) {
        val old = _state.value
        if (old.item == null || old.status == PlayStatus.ERROR && p.playerError != null) return
        val live = old.item is Playable.Live
        val seekable = p.isCurrentMediaItemSeekable
        val status = when {
            retryJob?.isActive == true -> PlayStatus.LOADING
            p.playbackState == Player.STATE_BUFFERING -> if (p.playWhenReady) PlayStatus.LOADING else PlayStatus.PAUSED
            p.playbackState == Player.STATE_READY -> if (p.playWhenReady && p.playbackSuppressionReason == Player.PLAYBACK_SUPPRESSION_REASON_NONE) PlayStatus.PLAYING else PlayStatus.PAUSED
            p.playbackState == Player.STATE_ENDED -> PlayStatus.ENDED
            else -> old.status
        }
        _state.value = old.copy(
            status = status, error = null, videoWidth = p.videoSize.width, videoHeight = p.videoSize.height, isLive = live,
            canPause = !live || seekable, canSeek = seekable && (!live || p.duration > 60_000),
            behindLive = live && p.isCurrentMediaItemLive && p.currentLiveOffset > 45_000,
            audio = tracks(p, C.TRACK_TYPE_AUDIO), text = tracks(p, C.TRACK_TYPE_TEXT),
        )
        tick()
    }

    private fun tracks(p: Player, type: Int): List<TrackOption> = p.currentTracks.groups.flatMapIndexed { g, group ->
        if (group.type != type) emptyList() else (0 until group.length).filter { group.isTrackSupported(it) }.map { i ->
            val f = group.getTrackFormat(i)
            val language = f.language?.takeIf { it != C.LANGUAGE_UNDETERMINED }?.let { Locale.forLanguageTag(it).getDisplayLanguage(Locale.GERMAN).replaceFirstChar(Char::uppercase) }
            val channels = when (f.channelCount) { 1 -> "Mono"; 2 -> "Stereo"; 6 -> "5.1"; 8 -> "7.1"; else -> null }.takeIf { type == C.TRACK_TYPE_AUDIO }
            TrackOption(type, g, i, listOfNotNull(language ?: f.label, f.label.takeIf { language != null && it != language }, channels).joinToString(" · "), group.isTrackSelected(i))
        }
    }

    private fun handle(error: PlaybackException) {
        val p = _player.value ?: return
        val causes = generateSequence<Throwable>(error) { it.cause }.take(8).toList()
        val status = causes.filterIsInstance<HttpDataSource.InvalidResponseCodeException>().firstOrNull()?.responseCode
        val live = _state.value.isLive
        when {
            error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW -> { p.seekToDefaultPosition(); p.prepare(); return }
            causes.any { it is CleartextBlockedException } -> return fail(PlayError.INSECURE)
            candidate < candidates.lastIndex && (status != null || error.errorCode in 3000..3999) -> {
                candidate++
                scope.launch { open(p, 0) }
                return
            }
            error.errorCode in 3000..3999 || error.errorCode in 4000..4999 -> return fail(PlayError.FORMAT)
        }
        if (now() - playingSince > 15_000 && playingSince > 0 && _state.value.retry > 0) _state.update { it.copy(retry = 0) }
        val attempt = _state.value.retry + 1
        val limit = if (status != null && status in 400..499) 0 else MAX_RETRIES
        if (error.errorCode !in 2000..2999 || attempt > limit) return fail(if (status != null) PlayError.REFUSED else if (error.errorCode in 2000..2999) PlayError.NETWORK else PlayError.UNKNOWN)
        val position = if (live) 0 else p.currentPosition
        playingSince = 0
        retryJob = scope.launch {
            delay(1_000L * attempt * attempt)
            candidate = 0
            open(p, position)
        }
        _state.update { it.copy(status = PlayStatus.LOADING, retry = attempt) }
    }

    private fun fail(kind: PlayError) {
        retryJob?.cancel(); tickJob?.cancel()
        _state.update { it.copy(status = PlayStatus.ERROR, error = kind) }
    }

    private fun ended() {
        val item = _state.value.item ?: return
        if (item is Playable.Live) { retryJob = scope.launch { delay(1500); _player.value?.let { open(it, 0) } }; return }
        saveProgress(completed = true)
        if (item is Playable.Episode) scope.launch { if (settings.current().autoNext) next(item)?.let { play(it, fromStart = true) } }
    }

    suspend fun next(item: Playable.Episode): Playable.Episode? {
        val list = db.media().episodes(item.sourceId, item.series.key)
        return list.getOrNull(list.indexOfFirst { it.key == item.key } + 1)?.takeIf { it.key != item.key }?.let { Playable.Episode(item.series, it) }
    }

    // ---- Fortschritt ----

    private fun startTicker() {
        tickJob?.cancel()
        tickJob = scope.launch { while (isActive) { tick(); if (now() - lastSaved > 10_000 && _state.value.status == PlayStatus.PLAYING) saveProgress(); delay(500) } }
    }

    private fun tick() { _player.value?.let { p -> _position.value = PlayPosition(p.currentPosition.coerceAtLeast(0), p.duration.takeIf { it != C.TIME_UNSET } ?: 0, p.bufferedPosition.coerceAtLeast(0)) } }

    private fun saveProgress(completed: Boolean = false) {
        val item = _state.value.item ?: return
        val p = _player.value ?: return
        if (item is Playable.Live) return
        val duration = p.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: return
        val position = p.currentPosition
        if (!completed && position < 1_000) return
        lastSaved = now()
        val parent = if (item is Playable.Episode) item.series.key else item.key
        val done = completed || position >= duration * 95 / 100
        val entry = ProgressEntity(item.sourceId, item.key, parent, if (done) 0 else position, duration, done, now())
        // Quelle kann inzwischen geloescht sein.
        scope.launch { runCatching { db.user().saveProgress(entry) } }
    }

    private companion object { const val MAX_RETRIES = 3 }
}
