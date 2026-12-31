package app.favuno.player.ui.screens

import android.view.LayoutInflater
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import androidx.media3.ui.SubtitleView
import app.favuno.player.R
import app.favuno.player.data.Playable
import app.favuno.player.data.db.ChannelEntity
import app.favuno.player.data.db.ProgramEntity
import app.favuno.player.data.db.ReminderEntity
import app.favuno.player.data.prefs.PictureFormat
import app.favuno.player.playback.PlayError
import app.favuno.player.playback.PlayStatus
import app.favuno.player.playback.PlaybackController
import app.favuno.player.playback.PlayerState
import app.favuno.player.ui.AppViewModel
import app.favuno.player.ui.Formats
import app.favuno.player.ui.Screen
import app.favuno.player.ui.Tab
import app.favuno.player.ui.components.Art
import app.favuno.player.ui.components.ChannelLogo
import app.favuno.player.ui.components.Chip
import app.favuno.player.ui.components.ChipRow
import app.favuno.player.ui.components.Empty
import app.favuno.player.ui.components.Framed
import app.favuno.player.ui.components.Glyph
import app.favuno.player.ui.components.Heading
import app.favuno.player.ui.components.IconBtn
import app.favuno.player.ui.components.LiveBadge
import app.favuno.player.ui.components.Loading
import app.favuno.player.ui.components.Note
import app.favuno.player.ui.components.Secondary
import app.favuno.player.ui.components.Sub
import app.favuno.player.ui.components.TextBadge
import app.favuno.player.ui.components.TrackBar
import app.favuno.player.ui.components.initialFocus
import app.favuno.player.ui.components.tap
import app.favuno.player.ui.components.tile
import app.favuno.player.ui.theme.LocalTv
import app.favuno.player.ui.theme.LocalWindow
import app.favuno.player.ui.theme.Sky
import app.favuno.player.ui.theme.Type
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class LiveState(
    val loaded: Boolean = false,
    /** Favoriten zuerst, danach die Reihenfolge der Liste. */
    val channels: List<ChannelEntity> = emptyList(),
    val categories: List<String> = emptyList(),
    val current: ChannelEntity? = null,
    val now: Map<String, ProgramEntity> = emptyMap(),
    val day: List<ProgramEntity> = emptyList(),
)

@OptIn(ExperimentalCoroutinesApi::class)
class LiveViewModel(private val app: AppViewModel) : ViewModel() {
    private val db = app.container.db
    private val asked = HashSet<String>()

    val state: StateFlow<LiveState> = app.session.gate.flatMapLatest { (id, show) ->
        if (id < 0) return@flatMapLatest flowOf(LiveState())
        val list = combine(db.channels().observe(id, show), db.user().observeMarks(id, "favorite")) { all, favs ->
            val set = favs.toSet(); val byKey = all.associateBy { it.key }
            favs.mapNotNull { byKey[it] } + all.filter { it.key !in set }
        }
        val current = combine(list, app.channelKey) { l, key -> l.firstOrNull { it.key == key } ?: db.channels().lastWatched(id, show) ?: l.firstOrNull() }.distinctUntilChanged()
        val today = app.clock.map { Formats.dayStart(Formats.zoned(it).toLocalDate()) }.distinctUntilChanged()
        val day = combine(current, today) { c, t -> c to t }.flatMapLatest { (c, t) -> if (c?.epgKey == null) flowOf(emptyList()) else db.programs().observe(id, c.epgKey, t, t + 36 * 3_600_000L) }
        combine(list, current, nowOf(app), day) { l, c, now, d -> LiveState(true, l, l.map { it.category }.filter { it.isNotEmpty() }.distinct(), c, now, d) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), LiveState())

    /** Ohne XMLTV die Kurzvorschau des Anbieters nachladen, einmal je Sender. */
    fun ensureEpg(channel: ChannelEntity) { if (channel.streamId != null && asked.add("${channel.sourceId}/${channel.key}")) viewModelScope.launch { if (state.value.current?.key == channel.key && state.value.day.none { it.stop > app.container.now() }) app.container.sources.loadShortEpg(channel) } }

    fun toggleReminder(channel: ChannelEntity, p: ProgramEntity) = viewModelScope.launch { app.container.reminders.toggle(ReminderEntity(0, channel.sourceId, channel.key, channel.name, p.title, p.start, p.stop)) }
}

@Composable
fun LiveScreen(app: AppViewModel, visible: Boolean) {
    val model = viewModel { LiveViewModel(app) }
    val s by model.state.collectAsStateWithLifecycle()
    val now by app.clock.collectAsStateWithLifecycle()
    val player by app.playback.state.collectAsStateWithLifecycle()
    val settings by app.settings.collectAsStateWithLifecycle()
    val mode by app.liveMode.collectAsStateWithLifecycle()
    val w = LocalWindow.current
    val channelList = rememberLazyListState()
    val dayList = rememberLazyListState()
    var category by rememberSaveable { mutableStateOf<String?>(null) }
    val current = s.current

    // Erst starten, wenn die Ansicht wirklich steht. Beim Durchwischen entsteht keine Verbindung.
    LaunchedEffect(visible, current?.sourceId, current?.key, settings?.autoLive) {
        if (!visible || current == null) return@LaunchedEffect
        val chosen = app.channelKey.value == current.key
        if (settings?.autoLive == true || chosen) app.playback.play(Playable.Live(current))
        // Der laufende Sender wurde ausgeblendet: nicht unsichtbar weiterspielen.
        else if (app.playback.state.value.item.let { it != null && it.key != current.key }) app.playback.stop()
        model.ensureEpg(current)
    }

    if (!s.loaded) { Loading(modifier = Modifier.fillMaxSize()); return }
    if (current == null) { Empty(R.drawable.ic_tv_minimal_play, stringResource(R.string.no_channels), stringResource(R.string.no_channels_text), Modifier.fillMaxSize()) { Secondary(stringResource(R.string.sources_title), R.drawable.ic_list_video) { app.go(Screen.SOURCES) }; Secondary(stringResource(R.string.hidden_title), R.drawable.ic_eye_off) { app.go(Screen.HIDDEN) } }
        LaunchedEffect(visible) { if (visible) app.playback.stop() }; return }

    val program = current.epgKey?.let { s.now[it] }
    val next = s.day.firstOrNull { it.start > now }
    val stage: @Composable (Modifier) -> Unit = { m -> Stage(app, current, program, now, player, m) }
    val side: @Composable ColumnScope.() -> Unit = {
        ModeSwitch(mode, app::setLiveMode)
        if (mode == 0) ChannelList(app, s, now, category, { category = it }, channelList, Modifier.weight(1f)) else DayList(app, model, s, now, dayList, Modifier.weight(1f))
    }
    if (w.wide) Row(Modifier.fillMaxSize().padding(start = 24.dp, end = 24.dp, top = 14.dp), Arrangement.spacedBy(18.dp)) {
        Column(Modifier.weight(520f)) { stage(Modifier.weight(1f, false).aspect()); NextRow(app, current, next) }
        Column(Modifier.weight(334f), content = side)
    } else Column(Modifier.fillMaxSize().padding(horizontal = 18.dp).padding(top = 12.dp)) {
        // Bei wenig Hoehe bleibt Platz fuer die Liste.
        stage(Modifier.fillMaxWidth().heightIn(max = w.height * .42f).aspect()); NextRow(app, current, next); side()
    }
}

/** 16:9, bei knapper Hoehe flacher statt abgeschnitten. */
private fun Modifier.aspect() = fillMaxWidth().layout { measurable, c ->
    val h = (c.maxWidth * 9 / 16).coerceAtMost(c.maxHeight)
    val p = measurable.measure(c.copy(minWidth = c.maxWidth, minHeight = h, maxHeight = h))
    layout(p.width, p.height) { p.place(0, 0) }
}

@Composable
private fun Stage(app: AppViewModel, channel: ChannelEntity, program: ProgramEntity?, now: Long, player: PlayerState, modifier: Modifier) = Framed(modifier.background(Color(0xFF060C16), RoundedCornerShape(12.dp))) {
    val mine = player.item?.key == channel.key
    if (!mine || player.status != PlayStatus.PLAYING) Art(program?.image, Modifier.fillMaxSize(), R.drawable.ic_tv_minimal_play)
    if (mine) VideoSurface(app.playback, texture = !LocalTv.current, PictureFormat.ORIGINAL, Modifier.fillMaxSize())
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color(0x77000000), .33f to Color.Transparent, .45f to Color.Transparent, 1f to Color(0xED020611))))
    Row(Modifier.fillMaxWidth().padding(start = 17.dp, end = 6.dp, top = 4.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        LiveBadge(); if (mine) quality(player.videoWidth, player.videoHeight)?.let { TextBadge(it) }
        Box(Modifier.weight(1f)); IconBtn(R.drawable.ic_maximize, R.string.fullscreen, modifier = Modifier.initialFocus(polite = true)) { app.openPlayer(Playable.Live(channel)) }
    }
    if (mine && player.status == PlayStatus.ERROR) ErrorOverlay(app, player.error, Modifier.align(Alignment.Center))
    else if (mine && player.busy) Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) { CircularProgressIndicator(Modifier.size(34.dp), Color.White, 3.dp); if (player.retry > 0) Sub(stringResource(R.string.reconnecting, player.retry), color = Color.White) }
    Row(Modifier.align(Alignment.BottomStart).padding(start = 12.dp, end = 18.dp, bottom = 11.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        val active = mine && player.active
        val (icon, label) = when { active && player.canPause -> R.drawable.ic_pause_fill to R.string.pause; active -> R.drawable.ic_square_fill to R.string.stop; else -> R.drawable.ic_play_fill to R.string.play }
        Box(Modifier.size(48.dp).tap(CircleShape) { if (mine) app.playback.toggle() else app.playback.play(Playable.Live(channel)) }, Alignment.Center) { Box(Modifier.size(40.dp).background(Color(0xA807101A), CircleShape), Alignment.Center) { Glyph(icon, 18.dp, Color.White, stringResource(label)) } }
        Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) {
            Heading(program?.title ?: channel.name, style = Type.h2.copy(fontSize = 19.sp))
            Sub(if (program != null) "${channel.name} · ${Formats.range(program.start, program.stop)}" else stringResource(R.string.no_program), color = Color(0xFFE2E8EC))
            if (program != null) TrackBar(fraction(program, now), Modifier.fillMaxWidth().padding(top = 3.dp))
        }
    }
}

/** Die Breite zaehlt mit, denn Kinofilme ohne schwarze Balken haben weniger Zeilen. */
fun resolutionName(width: Int, height: Int) = when { width >= 3200 || height >= 1800 -> "4K"; width >= 1800 || height >= 1000 -> "Full HD"; width >= 1200 || height >= 700 -> "HD"; else -> "SD" }
fun quality(width: Int, height: Int) = when (resolutionName(width, height)) { "4K" -> "4K"; "SD" -> null; else -> "HD" }

@Composable
fun errorText(e: PlayError?) = stringResource(when (e) { PlayError.NETWORK -> R.string.play_error_network; PlayError.REFUSED -> R.string.play_error_refused; PlayError.FORMAT -> R.string.play_error_format; PlayError.INSECURE -> R.string.play_error_insecure; PlayError.ACCESS -> R.string.play_error_access; else -> R.string.play_error_unknown })

@Composable
fun ErrorOverlay(app: AppViewModel, error: PlayError?, modifier: Modifier = Modifier) = Column(modifier.padding(horizontal = 24.dp).semantics { liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally) {
    Text(errorText(error), Modifier.background(Color(0xCC060C18), RoundedCornerShape(10.dp)).padding(horizontal = 12.dp, vertical = 8.dp), style = Type.label, textAlign = TextAlign.Center, maxLines = 4, overflow = TextOverflow.Ellipsis)
    when (error) {
        PlayError.INSECURE -> InsecureButton(app)
        PlayError.ACCESS -> Secondary(stringResource(R.string.fix_credentials), R.drawable.ic_lock_keyhole) { app.go(Screen.ACCOUNT) }
        else -> Secondary(stringResource(R.string.retry), R.drawable.ic_refresh_cw) { app.playback.retry() }
    }
}

@Composable
private fun InsecureButton(app: AppViewModel) {
    var ask by remember { mutableStateOf(false) }
    val source by app.session.source.collectAsStateWithLifecycle()
    Secondary(stringResource(R.string.insecure_allow), R.drawable.ic_triangle_alert) { ask = true }
    if (ask) Confirm(stringResource(R.string.insecure_title), stringResource(R.string.insecure_text), stringResource(R.string.insecure_allow), { ask = false }) {
        ask = false
        source?.let { app.container.scope.launch { app.container.sources.allowInsecure(it.id); app.playback.retry() } }
    }
}

@OptIn(UnstableApi::class)
@Composable
fun VideoSurface(playback: PlaybackController, texture: Boolean, picture: PictureFormat, modifier: Modifier = Modifier, subtitleScale: Float = 1f) {
    val player by playback.player.collectAsStateWithLifecycle()
    AndroidView(
        factory = { c -> LayoutInflater.from(c).inflate(if (texture) R.layout.player_texture else R.layout.player_surface, null) as PlayerView },
        modifier = modifier, onRelease = { it.player = null },
        update = {
            it.player = player
            it.resizeMode = when (picture) { PictureFormat.ORIGINAL -> AspectRatioFrameLayout.RESIZE_MODE_FIT; PictureFormat.FILL -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM; else -> AspectRatioFrameLayout.RESIZE_MODE_FILL }
            it.subtitleView?.setFractionalTextSize(SubtitleView.DEFAULT_TEXT_SIZE_FRACTION * subtitleScale)
        },
    )
}

@Composable
private fun NextRow(app: AppViewModel, channel: ChannelEntity, next: ProgramEntity?) = Row(Modifier.fillMaxWidth().heightIn(min = 66.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
    ChannelLogo(channel)
    Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) {
        Heading(if (next != null) stringResource(R.string.up_next) else channel.name, style = Type.h3)
        Sub(if (next != null) "${Formats.time(next.start)} · ${next.title}" else channel.category.ifEmpty { stringResource(R.string.no_program) })
    }
    Chip(stringResource(R.string.nav_epg), icon = R.drawable.ic_calendar_days) { app.openTab(Tab.EPG) }
}

@Composable
private fun ModeSwitch(mode: Int, onChange: (Int) -> Unit, roomy: Boolean = LocalWindow.current.width / LocalDensity.current.fontScale > 300.dp) = Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color(0xFF0B141F)).border(1.dp, Sky.edge, RoundedCornerShape(12.dp)).padding(2.dp)) {
    listOf(R.drawable.ic_list to R.string.channel_list, R.drawable.ic_calendar_days to R.string.day_epg).forEachIndexed { i, (icon, label) ->
        val on = i == mode; val shape = RoundedCornerShape(9.dp)
        Row(
            Modifier.weight(1f).heightIn(min = 48.dp).tap(shape, role = Role.Tab) { onChange(i) }.semantics { selected = on }.padding(2.dp).then(if (on) Modifier.background(Color(0xFF1D354C), shape).border(1.dp, Color(0x4470C5FF), shape) else Modifier).heightIn(min = 42.dp),
            Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), Alignment.CenterVertically,
        ) { val color = if (on) Sky.accent else Color(0xFFACB9CA); if (roomy) Glyph(icon, 17.dp, color); Text(stringResource(label), color = color, style = Type.labelBold, maxLines = 1, overflow = TextOverflow.Ellipsis) }
    }
}

@Composable
private fun ChannelList(app: AppViewModel, s: LiveState, now: Long, category: String?, onCategory: (String?) -> Unit, list: LazyListState, modifier: Modifier) {
    val favorites by app.favorites.collectAsStateWithLifecycle()
    val active = category?.takeIf { it in s.categories }
    // Fernbedienung: OK waehlt den Sender, ein zweites OK oeffnet das Vollbild.
    val tv = LocalTv.current
    val shown = remember(s.channels, active) { if (active == null) s.channels else s.channels.filter { it.category == active } }
    ChipRow(Modifier.padding(top = 4.dp)) { if (s.categories.size > 1) { Chip(stringResource(R.string.all), active == null) { onCategory(null) }; s.categories.forEach { c -> Chip(c, c == active) { onCategory(c) } } }; Chip(stringResource(R.string.hide_action), icon = R.drawable.ic_eye_off, accent = true) { app.go(Screen.HIDDEN) } }
    var hide by remember { mutableStateOf<ChannelEntity?>(null) }
    hide?.let { c -> HideDialog(app, c) { hide = null } }
    LazyColumn(modifier.fillMaxWidth().padding(top = 8.dp), list, contentPadding = PaddingValues(bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(if (LocalWindow.current.wide) 6.dp else 8.dp)) {
        items(shown, key = { it.key }) { c -> ChannelRow(c, c.epgKey?.let { s.now[it] }, now, c.key == s.current?.key, c.key in favorites, { app.toggleFavorite(c.key) }, { hide = c }) { if (tv && c.key == s.current?.key) app.openPlayer(Playable.Live(c)) else app.selectChannel(c.key) } }
    }
}

@Composable
private fun ChannelRow(c: ChannelEntity, p: ProgramEntity?, now: Long, active: Boolean, favorite: Boolean, onFavorite: () -> Unit, onHide: () -> Unit, onClick: () -> Unit) =
    Row(Modifier.fillMaxWidth().tile(active), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).heightIn(min = if (LocalWindow.current.wide) 55.dp else 66.dp).tap(longLabel = stringResource(R.string.hide_action), onLongClick = onHide, onClick = onClick).semantics { selected = active }.padding(start = 6.dp, top = 6.dp, bottom = 6.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            ChannelLogo(c, width = 56.dp)
            Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) { Text(p?.title ?: c.name, style = Type.bodyBold, maxLines = 1, overflow = TextOverflow.Ellipsis); Sub(if (p != null) "${c.name} · ${Formats.range(p.start, p.stop)}" else c.category.ifEmpty { stringResource(R.string.no_program) }) }
            if (p != null) TrackBar(fraction(p, now), Modifier.width(44.dp))
        }
        val state = stringResource(if (favorite) R.string.on else R.string.off); val label = stringResource(R.string.favorite_of, c.name)
        Box(Modifier.size(48.dp).tap(CircleShape, role = Role.Switch, onClick = onFavorite).semantics { contentDescription = label; stateDescription = state }, Alignment.Center) { Glyph(if (favorite) R.drawable.ic_heart_fill else R.drawable.ic_heart, 17.dp, if (favorite) Sky.accent else Sky.secondary) }
    }

@Composable
private fun DayList(app: AppViewModel, model: LiveViewModel, s: LiveState, now: Long, list: LazyListState, modifier: Modifier) {
    val channel = s.current ?: return
    val reminders by app.reminderKeys.collectAsStateWithLifecycle()
    val upcoming = remember(s.day, now) { s.day.filter { it.stop > now } }
    val wide = LocalWindow.current.wide
    val askNotify = rememberNotificationRequest(app)
    Row(Modifier.fillMaxWidth().heightIn(min = 46.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { ChannelLogo(channel); Sub(stringResource(R.string.program), Modifier.weight(1f)); Sub(stringResource(R.string.today)) }
    if (upcoming.isEmpty()) { Note(stringResource(R.string.no_epg_channel)); Box(modifier); return }
    LazyColumn(modifier.fillMaxWidth(), list, contentPadding = PaddingValues(top = 5.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
        items(upcoming, key = { it.id }) { p ->
            val running = p.start <= now
            Row(Modifier.fillMaxWidth().tile(running), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f).heightIn(min = if (wide) 50.dp else 68.dp).tap { app.go(Screen.EVENT, "${channel.key}|${p.start}") }.padding(start = 13.dp, top = 6.dp, bottom = 6.dp, end = 13.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(Formats.time(p.start), Modifier.width(58.dp), if (running) Color(0xFFA5DBFF) else Sky.secondary, style = Type.label)
                    Column(Modifier.weight(1f), Arrangement.spacedBy(5.dp)) { Text(p.title, color = if (running) Color(0xFFA5DBFF) else Color(0xFFDBE5EF), style = Type.bodyBold, maxLines = 1, overflow = TextOverflow.Ellipsis); if (running) TrackBar(fraction(p, now), Modifier.fillMaxWidth()) }
                    if (running) Text(stringResource(R.string.now_label), Modifier.padding(start = 10.dp), Sky.accent, style = Type.tiny)
                }
                if (!running) {
                    val set = Triple(channel.sourceId, channel.key, p.start) in reminders
                    IconBtn(if (set) R.drawable.ic_bell_fill else R.drawable.ic_bell, if (set) R.string.reminder_remove else R.string.reminder_set, 16.dp, if (set) Sky.accent else Color(0xFFDBE5EF)) { if (!set) askNotify(); model.toggleReminder(channel, p) }
                }
            }
        }
    }
}
