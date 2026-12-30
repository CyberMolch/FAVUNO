package app.favuno.player.ui.screens

import android.view.accessibility.AccessibilityManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.favuno.player.R
import app.favuno.player.data.Playable
import app.favuno.player.playback.PlayStatus
import app.favuno.player.playback.TrackOption
import app.favuno.player.ui.AppViewModel
import app.favuno.player.ui.Formats
import app.favuno.player.ui.components.Art
import app.favuno.player.ui.components.Glyph
import app.favuno.player.ui.components.Heading
import app.favuno.player.ui.components.IconBtn
import app.favuno.player.ui.components.LinkText
import app.favuno.player.ui.components.LiveBadge
import app.favuno.player.ui.components.Mark
import app.favuno.player.ui.components.Sub
import app.favuno.player.ui.components.TextBadge
import app.favuno.player.ui.components.TrackBar
import app.favuno.player.ui.components.tap
import app.favuno.player.ui.components.tile
import app.favuno.player.ui.theme.LocalWindow
import app.favuno.player.ui.theme.Sky
import app.favuno.player.ui.theme.Type
import app.favuno.player.ui.topInsets
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun PlayerScreen(app: AppViewModel, key: String) {
    val s by app.playback.state.collectAsStateWithLifecycle()
    val settings by app.settings.collectAsStateWithLifecycle()
    val live = viewModel { LiveViewModel(app) }
    val liveState by live.state.collectAsStateWithLifecycle()
    val now by app.clock.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val item = s.item
    var controls by rememberSaveable { mutableStateOf(true) }
    var touches by remember { mutableIntStateOf(0) }
    var tracks by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    val touchExploration = remember { (context.getSystemService(AccessibilityManager::class.java))?.isTouchExplorationEnabled == true }

    // Nach Prozessende oder Direktaufruf: anhand des Schluessels neu starten.
    LaunchedEffect(Unit) { if (app.playback.state.value.item == null) app.playKey(key) }
    LaunchedEffect(controls, touches, s.status, tracks) { if (controls && s.status == PlayStatus.PLAYING && !tracks && !touchExploration) { delay(4000); controls = false } }

    val view = LocalView.current
    DisposableEffect(s.active) { view.keepScreenOn = s.active; onDispose { view.keepScreenOn = false } }

    val channel = (item as? Playable.Live)?.channel
    val program = channel?.epgKey?.let { liveState.now[it] }
    val title = when (item) { is Playable.Live -> program?.title ?: channel!!.name; is Playable.Movie -> item.media.title; is Playable.Episode -> item.series.title; null -> "" }
    val image = when (item) { is Playable.Live -> program?.image; is Playable.Movie -> item.media.poster; is Playable.Episode -> item.episode.image ?: item.series.poster; null -> null }
    val wide = LocalWindow.current.wide
    val toggleLabel = stringResource(R.string.controls_toggle)

    Box(Modifier.fillMaxSize().then(if (wide) Modifier.background(Color.Black) else Modifier).clickable(null, null, onClickLabel = toggleLabel) { controls = !controls }.testTag("player")) {
        val stage = if (wide) Modifier.fillMaxSize() else Modifier.fillMaxWidth().align(Alignment.Center)
        Box(stage.then(if (wide) Modifier else Modifier.aspectRatio(16f / 9f))) {
            if (s.status != PlayStatus.PLAYING && s.videoHeight == 0) Art(image, Modifier.fillMaxSize(), R.drawable.ic_tv_minimal_play)
            VideoSurface(app.playback, texture = false, zoom = settings?.zoom == true, Modifier.fillMaxSize(), settings?.subtitleScale ?: 1f)
        }
        AnimatedVisibility(controls || s.status == PlayStatus.ERROR || s.status == PlayStatus.ENDED, enter = fadeIn(), exit = fadeOut()) {
            Box(Modifier.fillMaxSize().then(if (wide) Modifier.background(Brush.verticalGradient(0f to Color(0xCC030913), .4f to Color.Transparent, .55f to Color(0x08030913), 1f to Color(0xED030913))) else Modifier).windowInsetsPadding(topInsets).padding(horizontal = if (wide) 16.dp else 14.dp)) {
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
                    IconBtn(R.drawable.ic_arrow_left, R.string.back, 22.dp, onClick = app::back)
                    Heading(title, Modifier.weight(1f))
                    quality(s.videoHeight)?.let { TextBadge(it) }
                    if (s.isLive) LiveBadge(Modifier.padding(start = 6.dp))
                    if (s.audio.size > 1 || s.text.isNotEmpty()) IconBtn(R.drawable.ic_captions, R.string.audio_title) { tracks = true }
                    IconBtn(R.drawable.ic_proportions, if (settings?.zoom == true) R.string.fit_screen else R.string.fill_screen) { touches++; app.save { it.copy(zoom = !it.zoom) } }
                }
                Row(Modifier.align(Alignment.Center), Arrangement.spacedBy(if (wide) 34.dp else 20.dp), Alignment.CenterVertically) {
                    if (s.status == PlayStatus.ERROR) ErrorOverlay(app, s.error)
                    else {
                        val list = liveState.channels
                        val index = if (channel == null) -1 else list.indexOfFirst { it.key == channel.key }
                        fun zap(step: Int) { touches++; list.getOrNull((index + step).mod(list.size))?.let { app.selectChannel(it.key); app.playback.play(Playable.Live(it)) } }
                        if (channel != null && list.size > 1) IconBtn(R.drawable.ic_skip_back, R.string.previous_channel, 26.dp) { zap(-1) }
                        else if (s.canSeek) IconBtn(R.drawable.ic_rewind, R.string.rewind, 26.dp) { touches++; app.playback.seekBy(-10_000) }
                        val (icon, label) = when { s.active && s.canPause -> R.drawable.ic_pause_fill to R.string.pause; s.active -> R.drawable.ic_square_fill to R.string.stop; s.status == PlayStatus.ENDED -> R.drawable.ic_refresh_cw to R.string.play_again; else -> R.drawable.ic_play_fill to R.string.play }
                        Box(Modifier.size(62.dp).tap(CircleShape) { touches++; app.playback.toggle() }.background(Color(0x99050B14), CircleShape), Alignment.Center) { if (s.busy) CircularProgressIndicator(Modifier.size(56.dp), Color.White, 3.dp); Glyph(icon, 26.dp, Color.White, stringResource(label)) }
                        if (channel != null && list.size > 1) IconBtn(R.drawable.ic_skip_forward, R.string.next_channel, 26.dp) { zap(1) }
                        else if (s.canSeek) IconBtn(R.drawable.ic_fast_forward, R.string.forward, 26.dp) { touches++; app.playback.seekBy(30_000) }
                    }
                }
                Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(start = 14.dp, end = 14.dp, bottom = 18.dp)) {
                    if (s.retry > 0 && s.busy) Sub(stringResource(R.string.reconnecting, s.retry), color = Sky.warn)
                    val next by produceState<Playable.Episode?>(null, item) { value = (item as? Playable.Episode)?.let { app.playback.next(it) } }
                    Row(Modifier.fillMaxWidth().heightIn(min = 32.dp), verticalAlignment = Alignment.CenterVertically) {
                        val line = when (item) {
                            is Playable.Live -> channel!!.name + (program?.let { " · " + Formats.range(it.start, it.stop) } ?: "")
                            is Playable.Movie -> item.media.category
                            is Playable.Episode -> listOf(stringResource(R.string.episode_short, item.episode.season, item.episode.number), item.episode.title).filter { it.isNotEmpty() }.joinToString(" · ")
                            null -> ""
                        }
                        Text(line, Modifier.weight(1f), style = Type.bodyBold, maxLines = 1)
                        if (s.behindLive) LinkText(stringResource(R.string.to_live)) { touches++; app.playback.toLive() }
                        next?.let { n -> LinkText(stringResource(R.string.next_episode), icon = R.drawable.ic_skip_forward) { touches++; app.playback.play(n, fromStart = true) } }
                    }
                    if (s.isLive) { if (program != null) TrackBar(fraction(program, now), Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 10.dp)) } else SeekBar(app) { touches++ }
                }
            }
        }
        if (tracks) TrackSheet(s.audio, s.text, { app.playback.select(it) }) { tracks = false }
    }
}

@Composable
private fun SeekBar(app: AppViewModel, onTouch: () -> Unit) {
    val p by app.playback.position.collectAsStateWithLifecycle()
    val s by app.playback.state.collectAsStateWithLifecycle()
    var drag by remember { mutableFloatStateOf(-1f) }
    val label = stringResource(R.string.position)
    val time = "${Formats.clock(if (drag >= 0) (drag * p.duration).toLong() else p.position)} / ${Formats.clock(p.duration)}"
    val slider = remember { SliderState(p.fraction) }
    LaunchedEffect(p.fraction) { if (drag < 0) slider.value = p.fraction }
    Slider(
        slider, { drag = it; slider.value = it; onTouch() }, Modifier.fillMaxWidth().heightIn(min = 48.dp).semantics { contentDescription = label; stateDescription = time }, enabled = s.canSeek,
        onValueChangeFinished = { if (drag >= 0) app.playback.seekTo((drag * p.duration).toLong()); drag = -1f },
        thumb = { Box(Modifier.size(14.dp).background(Sky.accent, CircleShape)) },
        track = { TrackBar(it.value, Modifier.fillMaxWidth(), 4.dp) },
    )
    Sub(time)
}

@Composable
private fun TrackSheet(audio: List<TrackOption>, text: List<TrackOption>, onSelect: (TrackOption?) -> Unit, onClose: () -> Unit) =
    Box(Modifier.fillMaxSize().background(Color(0x99030913)).clickable(null, null, onClick = onClose), Alignment.Center) {
        Column(Modifier.padding(20.dp).widthIn(max = 460.dp).fillMaxWidth().clickable(null, null) { }.tile().verticalScroll(rememberScrollState()).padding(18.dp), Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) { Heading(stringResource(R.string.audio_title), Modifier.weight(1f), Type.h2); IconBtn(R.drawable.ic_x, R.string.close, onClick = onClose) }
            if (audio.isNotEmpty()) { Sub(stringResource(R.string.audio_track)); audio.forEach { o -> Option(o.label.ifEmpty { stringResource(R.string.track_n, o.group + 1) }, o.selected) { onSelect(o) } } }
            if (text.isNotEmpty()) { Sub(stringResource(R.string.subtitles), Modifier.padding(top = 8.dp)); Option(stringResource(R.string.off), text.none { it.selected }) { onSelect(null) }; text.forEach { o -> Option(o.label.ifEmpty { stringResource(R.string.track_n, o.group + 1) }, o.selected) { onSelect(o) } } }
        }
    }

@Composable
private fun Option(label: String, on: Boolean, onClick: () -> Unit) = Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).tap(role = Role.RadioButton, onClick = onClick).padding(horizontal = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { Mark(on); Text(label, style = if (on) Type.bodyBold else Type.body) }
