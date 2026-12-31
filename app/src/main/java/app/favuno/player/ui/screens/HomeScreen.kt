package app.favuno.player.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import app.favuno.player.R
import app.favuno.player.data.db.ChannelEntity
import app.favuno.player.data.db.ContinueRow
import app.favuno.player.data.db.MediaKind
import app.favuno.player.data.db.ProgramEntity
import app.favuno.player.domain.Account
import app.favuno.player.domain.Validity
import app.favuno.player.ui.AppViewModel
import app.favuno.player.ui.Formats
import app.favuno.player.ui.Screen
import app.favuno.player.ui.Tab
import app.favuno.player.ui.components.Art
import app.favuno.player.ui.components.Avatar
import app.favuno.player.ui.components.Brand
import app.favuno.player.ui.components.ChannelLogo
import app.favuno.player.ui.components.Empty
import app.favuno.player.ui.components.Fill
import app.favuno.player.ui.components.Framed
import app.favuno.player.ui.components.Glyph
import app.favuno.player.ui.components.Heading
import app.favuno.player.ui.components.HeroRadius
import app.favuno.player.ui.components.IconBtn
import app.favuno.player.ui.components.LiveBadge
import app.favuno.player.ui.components.Shade
import app.favuno.player.ui.components.Sub
import app.favuno.player.ui.components.TrackBar
import app.favuno.player.ui.components.initialFocus
import app.favuno.player.ui.components.tap
import app.favuno.player.ui.components.tile
import app.favuno.player.ui.theme.LocalWindow
import app.favuno.player.ui.theme.Sky
import app.favuno.player.ui.theme.Type
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

data class HomeState(
    val loaded: Boolean = false,
    val channels: List<ChannelEntity> = emptyList(),
    val hasFavorites: Boolean = false,
    val hero: ChannelEntity? = null,
    val now: Map<String, ProgramEntity> = emptyMap(),
    val continueWatching: List<ContinueRow> = emptyList(),
    val film: String? = null,
    val series: String? = null,
)

/** Kanaele samt laufender Sendung, gemeinsam fuer Startseite, Live-TV und Senderliste. */
@OptIn(ExperimentalCoroutinesApi::class)
fun nowOf(app: AppViewModel) = combine(app.session.sourceId, app.clock) { id, t -> id to t }.flatMapLatest { (id, t) ->
    if (id == null) flowOf(emptyMap()) else app.container.db.programs().observeNow(id, t).map { l -> l.associateBy { it.epgKey } }
}

@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModel(app: AppViewModel) : ViewModel() {
    private val db = app.container.db
    val state: StateFlow<HomeState> = app.session.gate.flatMapLatest { (id, show) ->
        if (id < 0) return@flatMapLatest flowOf(HomeState())
        val channels = combine(db.channels().observe(id, show), db.user().observeMarks(id, "favorite"), app.channelKey) { all, favs, selected ->
            val byKey = all.associateBy { it.key }
            val mine = favs.mapNotNull { byKey[it] }
            val hero = selected?.let { byKey[it] } ?: db.channels().lastWatched(id, show) ?: mine.firstOrNull() ?: all.firstOrNull()
            HomeState(true, mine.ifEmpty { all.take(8) }, mine.isNotEmpty(), hero)
        }
        val covers = combine(db.media().observeCover(id, MediaKind.MOVIE, show), db.media().observeCover(id, MediaKind.SERIES, show)) { a, b -> a?.poster to b?.poster }
        combine(channels, nowOf(app), db.user().observeContinue(id, show), covers) { s, now, cont, c -> s.copy(now = now, continueWatching = cont, film = c.first, series = c.second) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), HomeState())
}

@Composable
fun validityText(v: Validity): String = when (v) {
    is Validity.Days -> androidx.compose.ui.res.pluralStringResource(R.plurals.days_left, v.days, v.days)
    Validity.UnderOneDay -> stringResource(R.string.under_24h)
    Validity.Expired -> stringResource(R.string.expired)
    Validity.Unknown -> stringResource(R.string.validity_unknown)
    Validity.PlaylistOnly -> stringResource(R.string.m3u)
    Validity.Demo -> stringResource(R.string.demo)
    is Validity.Problem -> stringResource(when (v.problem) { Account.Problem.BLOCKED -> R.string.status_blocked; Account.Problem.DISABLED -> R.string.status_disabled; Account.Problem.EXPIRED -> R.string.expired; Account.Problem.OTHER -> R.string.status_other })
}

fun validityColor(v: Validity) = when (v) {
    is Validity.Days -> if (v.warn) Sky.warn else Color(0xFFA7DBFF)
    Validity.UnderOneDay -> Sky.warn
    Validity.Expired, is Validity.Problem -> Color(0xFFFF9BA1)
    else -> Color(0xFFA7DBFF)
}

@Composable
fun ValidityPill(app: AppViewModel) {
    val v by app.validity.collectAsStateWithLifecycle()
    val color = validityColor(v)
    val description = stringResource(R.string.validity_description, validityText(v))
    Box(Modifier.heightIn(min = 48.dp).tap(CircleShape) { app.go(Screen.ACCOUNT) }.semantics(mergeDescendants = true) { contentDescription = description }, Alignment.Center) {
        Row(Modifier.clip(CircleShape).background(color.copy(alpha = .07f)).then(Modifier).padding(horizontal = if (LocalWindow.current.wide) 11.dp else 8.dp, vertical = 7.dp), Arrangement.spacedBy(5.dp), Alignment.CenterVertically) {
            Glyph(if (v == Validity.PlaylistOnly || v == Validity.Demo) R.drawable.ic_list_video else R.drawable.ic_calendar_clock, 15.dp, color)
            Text(validityText(v), color = color, style = Type.small.copy(fontSize = 11.sp, fontWeight = Type.bodyBold.fontWeight), maxLines = 1)
        }
    }
}

@Composable
fun HomeScreen(app: AppViewModel) {
    val model = viewModel { HomeViewModel(app) }
    val s by model.state.collectAsStateWithLifecycle()
    val now by app.clock.collectAsStateWithLifecycle()
    val settings by app.settings.collectAsStateWithLifecycle()
    val w = LocalWindow.current
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = w.pad).padding(bottom = 16.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min = if (w.wide) 60.dp else 68.dp), verticalAlignment = Alignment.CenterVertically) {
            // Bei wenig Breite oder grosser Schrift reicht das Symbol, damit alle Schaltflaechen Platz haben.
            if (w.width / LocalDensity.current.fontScale < 340.dp) Image(painterResource(R.drawable.favuno_symbol), stringResource(R.string.favuno_app_name), Modifier.size(24.dp, 32.dp)) else Brand(if (w.wide) 143.dp else 116.dp)
            Fill()
            ValidityPill(app)
            IconBtn(R.drawable.ic_bookmark, R.string.watchlist, 20.dp) { app.go(Screen.LIST) }
            IconBtn(R.drawable.ic_search, R.string.search) { app.go(Screen.SEARCH) }
            Avatar(settings?.profileName.orEmpty()) { app.go(Screen.ACCOUNT) }
        }
        if (!s.loaded) return@Column
        val hero: @Composable (Modifier) -> Unit = { m -> LiveCard(app, s, now, m) }
        val epg: @Composable (Modifier) -> Unit = { m -> SmallCard(R.string.nav_epg, R.drawable.ic_calendar_days, m, { ClockArt() }) { app.openTab(Tab.EPG) } }
        val film: @Composable (Modifier) -> Unit = { m -> SmallCard(R.string.nav_films, R.drawable.ic_clapperboard, m, { Art(s.film, Modifier.fillMaxSize(), R.drawable.ic_clapperboard) }) { app.openTab(Tab.FILMS) } }
        val series: @Composable (Modifier) -> Unit = { m -> SmallCard(R.string.nav_series, R.drawable.ic_gallery_vertical_end, m, { Art(s.series, Modifier.fillMaxSize(), R.drawable.ic_gallery_vertical_end) }) { app.openTab(Tab.SERIES) } }
        if (w.wide) {
            // Auf Tablets waechst die Bildflaeche mit der Hoehe.
            val h = (w.height * .434f).coerceIn(170.dp, 340.dp)
            Row(Modifier.fillMaxWidth().height(h), Arrangement.spacedBy(12.dp)) { hero(Modifier.weight(354f)); epg(Modifier.weight(160f)); film(Modifier.weight(160f)); series(Modifier.weight(160f)) }
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(20.dp)) { Column(Modifier.weight(354f)) { MyChannels(app, s) }; Column(Modifier.weight(498f)) { Continue(app, s, now) } }
        } else {
            val k = (w.width / 412.dp).coerceIn(.85f, 1.7f)
            hero(Modifier.fillMaxWidth().height(218.dp * k))
            Row(Modifier.padding(top = 12.dp).fillMaxWidth().height(155.dp * k), Arrangement.spacedBy(10.dp)) { epg(Modifier.weight(1f)); film(Modifier.weight(1f)); series(Modifier.weight(1f)) }
            MyChannels(app, s)
            Continue(app, s, now)
        }
    }
}

@Composable
private fun LiveCard(app: AppViewModel, s: HomeState, now: Long, modifier: Modifier) {
    val channel = s.hero
    val program = channel?.epgKey?.let { s.now[it] }
    Framed(modifier.initialFocus(polite = true).tap(HeroRadius) { app.openTab(Tab.LIVE) }, HeroRadius) {
        Art(program?.image, Modifier.fillMaxSize(), R.drawable.ic_tv_minimal_play)
        Box(Modifier.fillMaxSize().background(Shade))
        LiveBadge(Modifier.padding(15.dp))
        Column(Modifier.align(Alignment.BottomStart).padding(16.dp), Arrangement.spacedBy(7.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) {
                    Heading(stringResource(R.string.nav_live), style = Type.hero)
                    Sub(if (channel == null) stringResource(R.string.no_channels) else listOfNotNull(channel.name, program?.title).joinToString(" · "), color = Color(0xFFDEEBF7))
                }
                Box(Modifier.size(40.dp).background(Sky.accent, CircleShape), Alignment.Center) { Glyph(R.drawable.ic_play_fill, 17.dp, Sky.onAccent) }
            }
            if (program != null) TrackBar(fraction(program, now), Modifier.fillMaxWidth())
        }
    }
}

fun fraction(p: ProgramEntity, now: Long) = ((now - p.start).toFloat() / (p.stop - p.start)).coerceIn(0f, 1f)

@Composable
private fun SmallCard(title: Int, icon: Int, modifier: Modifier, art: @Composable () -> Unit, onClick: () -> Unit) = Framed(modifier.tap(HeroRadius, onClick = onClick), HeroRadius) {
    val wide = LocalWindow.current.wide
    art()
    Box(Modifier.fillMaxSize().background(Shade))
    Column(Modifier.align(Alignment.BottomStart).padding(if (wide) 16.dp else 12.dp), Arrangement.spacedBy(7.dp)) {
        Glyph(icon, 21.dp)
        Row(verticalAlignment = Alignment.CenterVertically) { Heading(stringResource(title), Modifier.weight(1f), if (wide) Type.h2.copy(fontSize = 19.sp) else Type.h2.copy(fontSize = 15.5.sp)); if (wide) Glyph(R.drawable.ic_chevron_right, 15.dp) }
    }
}

/** Gezeichnetes Motiv fuer den Programmfuehrer: Zeitplan mit Uhr. */
@Composable
private fun ClockArt() = Box(Modifier.fillMaxSize().background(Brush.radialGradient(0f to Color(0xFF5DA3D7), .38f to Color(0xFF1D5996), .78f to Color(0xFF142B59), center = Offset(260f, 0f), radius = 620f))) {
    Canvas(Modifier.fillMaxSize()) {
        val u = density
        rotate(-15f, Offset(60 * u, 80 * u)) {
            drawRoundRect(Color(0x8A123578), Offset(-60 * u, 14 * u), Size(270 * u, 112 * u), CornerRadius(12 * u))
            listOf(listOf(41, 30, 65, 57), listOf(35, 80, 54, 30), listOf(47, 50, 82, 17), listOf(30, 95, 67), listOf(50, 68, 31, 56)).forEachIndexed { row, widths ->
                var x = -48f
                widths.forEachIndexed { k, n ->
                    val color = if ((k == 1 && row == 1) || (row == 3 && k == 2)) Color(0xFF79EDFF) else if (k == 2 && row == 2) Color(0xFF9CAAFF) else Color(0x4AB4D7FF)
                    drawRoundRect(color, Offset(x * u, (24 + row * 19) * u), Size(n * 1.15f * u, 15 * u), CornerRadius(3 * u))
                    x += n * 1.15f + 4
                }
            }
        }
        val r = (size.minDimension * .23f).coerceIn(24 * u, 44 * u)
        val c = Offset(size.width - r - 14 * u, r + 17 * u)
        drawCircle(Color(0x66071940), r * 1.05f, c + Offset(0f, 6 * u))
        drawCircle(Brush.linearGradient(listOf(Color(0xFFC1ECFF), Color(0xFF4576FC)), c - Offset(r, r), c + Offset(r, r)), r, c)
        drawCircle(Brush.linearGradient(listOf(Color(0xFF21457D), Color(0xFF112C56)), c - Offset(r, r), c + Offset(r, r)), r * .86f, c)
        repeat(12) { i -> rotate(i * 30f, c) { drawLine(Color(0xFFBCE6FF), c - Offset(0f, r * .72f), c - Offset(0f, r * if (i % 3 == 0) .6f else .66f), 1.6f * u, StrokeCap.Round) } }
        drawLine(Color.White, c, c + Offset(-r * .31f, -r * .22f), 3.4f * u, StrokeCap.Round)
        drawLine(Color.White, c, c + Offset(r * .39f, -r * .36f), 3.4f * u, StrokeCap.Round)
        drawCircle(Color.White, 2.6f * u, c)
    }
}

@Composable
private fun SectionHead(title: Int, onClick: () -> Unit) = Row(Modifier.fillMaxWidth().heightIn(min = 50.dp).tap(onClick = onClick), verticalAlignment = Alignment.CenterVertically) {
    Heading(stringResource(title), Modifier.weight(1f), Type.h2); Glyph(R.drawable.ic_chevron_right, 17.dp, Sky.accent)
}

@Composable
private fun ColumnScope.MyChannels(app: AppViewModel, s: HomeState) {
    if (s.channels.isEmpty()) return
    SectionHead(if (s.hasFavorites) R.string.my_channels else R.string.discover_channels) { app.setLiveMode(0); app.openTab(Tab.LIVE) }
    val tablet = LocalWindow.current.run { minOf(width, height) >= 600.dp }
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
        val count = if (tablet) 7 else 5
        s.channels.take(count).forEach { c ->
            Box(Modifier.weight(1f).height(if (LocalWindow.current.wide) 70.dp else 62.dp).tap { app.openChannel(c.key) }.semantics { contentDescription = c.name }.tile(), Alignment.Center) { ChannelLogo(c, Modifier.padding(horizontal = 4.dp)) }
        }
        repeat(count - s.channels.size.coerceAtMost(count)) { Box(Modifier.weight(1f)) }
    }
}

private class Tile(val title: String, val sub: String, val image: String?, val fraction: Float?, val onClick: () -> Unit)

@Composable
private fun ColumnScope.Continue(app: AppViewModel, s: HomeState, now: Long) {
    val resources = LocalResources.current
    val live = s.channels.mapNotNull { c -> c.epgKey?.let { s.now[it] }?.let { c to it } }
    val (title, tiles, more) = when {
        s.continueWatching.isNotEmpty() -> Triple(
            R.string.continue_watching,
            s.continueWatching.take(2).map { r ->
                val left = ((r.durationMs - r.positionMs) / 60_000).toInt().coerceAtLeast(1)
                val sub = if (r.season != null) resources.getString(R.string.episode_left, r.season, r.number, left) else resources.getString(R.string.minutes_left, left)
                Tile(r.media.title, sub, r.media.poster, if (r.durationMs > 0) r.positionMs.toFloat() / r.durationMs else 0f) { app.openKey(r.itemKey) }
            },
            { app.openTab(if (s.continueWatching.first().season != null) Tab.SERIES else Tab.FILMS) },
        )
        live.isNotEmpty() -> Triple(R.string.now_on_tv, live.take(2).map { (c, p) -> Tile(p.title, "${c.name} · ${Formats.range(p.start, p.stop)}", p.image, fraction(p, now)) { app.openChannel(c.key) } }, { app.openTab(Tab.LIVE) })
        s.channels.isNotEmpty() && s.hasFavorites -> Triple(R.string.discover_channels, s.channels.take(2).map { c -> Tile(c.name, c.category.ifEmpty { resources.getString(R.string.nav_live) }, null, null) { app.openChannel(c.key) } }, { app.setLiveMode(0); app.openTab(Tab.LIVE) })
        else -> return
    }
    SectionHead(title, more)
    val wide = LocalWindow.current.wide
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
        tiles.forEach { t ->
            if (wide) Row(Modifier.weight(1f).heightIn(min = 70.dp).tap(onClick = t.onClick).tile().padding(7.dp), Arrangement.spacedBy(11.dp), Alignment.CenterVertically) {
                Thumb(t, Modifier.size(97.dp, 56.dp))
                Column(Modifier.weight(1f), Arrangement.spacedBy(4.dp)) { Text(t.title, style = Type.bodyBold, maxLines = 1, overflow = TextOverflow.Ellipsis); Sub(t.sub) }
                Glyph(R.drawable.ic_chevron_right, 16.dp, Sky.accent)
            } else Column(Modifier.weight(1f).tap(onClick = t.onClick)) {
                Thumb(t, Modifier.fillMaxWidth().height(102.dp * (LocalWindow.current.width / 412.dp).coerceIn(.85f, 1.8f)))
                Text(t.title, Modifier.padding(top = 10.dp), style = Type.bodyBold, maxLines = 1, overflow = TextOverflow.Ellipsis); Sub(t.sub, Modifier.padding(top = 3.dp))
            }
        }
        if (tiles.size == 1) Box(Modifier.weight(1f))
    }
}

@Composable
private fun Thumb(t: Tile, modifier: Modifier) = Framed(modifier, RoundedCornerShape(if (LocalWindow.current.wide) 8.dp else 12.dp)) {
    Art(t.image, Modifier.fillMaxSize(), R.drawable.ic_tv_minimal_play)
    if (t.fraction != null) TrackBar(t.fraction, Modifier.align(Alignment.BottomStart).fillMaxWidth())
}
