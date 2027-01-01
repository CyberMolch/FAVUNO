package app.favuno.player.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import app.favuno.player.R
import app.favuno.player.data.db.ChannelEntity
import app.favuno.player.data.db.MediaKind
import app.favuno.player.data.db.ProgramEntity
import app.favuno.player.domain.Account
import app.favuno.player.domain.Validity
import app.favuno.player.ui.AppViewModel
import app.favuno.player.ui.Screen
import app.favuno.player.ui.Tab
import app.favuno.player.ui.components.Art
import app.favuno.player.ui.components.Avatar
import app.favuno.player.ui.components.Brand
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
import app.favuno.player.ui.theme.LocalWindow
import app.favuno.player.ui.theme.Sky
import app.favuno.player.ui.theme.Type
import coil3.compose.AsyncImage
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
    val hero: ChannelEntity? = null,
    val now: Map<String, ProgramEntity> = emptyMap(),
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
            HomeState(true, hero)
        }
        val covers = combine(db.media().observeCover(id, MediaKind.MOVIE, show), db.media().observeCover(id, MediaKind.SERIES, show)) { a, b -> a?.poster to b?.poster }
        combine(channels, nowOf(app), covers) { s, now, c -> s.copy(now = now, film = c.first, series = c.second) }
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
        val film: @Composable (Modifier) -> Unit = { m -> SmallCard(R.string.nav_films, R.drawable.ic_clapperboard, m, { Art(s.film, Modifier.fillMaxSize(), R.drawable.ic_clapperboard) }) { app.openTab(Tab.FILMS) } }
        val series: @Composable (Modifier) -> Unit = { m -> SmallCard(R.string.nav_series, R.drawable.ic_gallery_vertical_end, m, { Art(s.series, Modifier.fillMaxSize(), R.drawable.ic_gallery_vertical_end) }) { app.openTab(Tab.SERIES) } }
        if (w.wide) {
            val h = (w.height * .62f).coerceIn(190.dp, 520.dp)
            Row(Modifier.fillMaxWidth().height(h), Arrangement.spacedBy(12.dp)) { hero(Modifier.weight(440f)); film(Modifier.weight(200f)); series(Modifier.weight(200f)) }
        } else {
            val k = (w.width / 412.dp).coerceIn(.85f, 1.7f)
            hero(Modifier.fillMaxWidth().height(250.dp * k))
            Row(Modifier.padding(top = 12.dp).fillMaxWidth().height(250.dp * k), Arrangement.spacedBy(12.dp)) { film(Modifier.weight(1f)); series(Modifier.weight(1f)) }
        }
    }
}

@Composable
private fun LiveCard(app: AppViewModel, s: HomeState, now: Long, modifier: Modifier) {
    val channel = s.hero
    val program = channel?.epgKey?.let { s.now[it] }
    Framed(modifier.initialFocus(polite = true).tap(HeroRadius) { app.openLiveList() }.testTag("homeLive"), HeroRadius) {
        // Platzhalter, solange die Sendung kein eigenes Bild mitbringt oder es nicht laedt.
        Image(painterResource(R.drawable.live_platzhalter), null, Modifier.fillMaxSize(), BiasAlignment(0f, -.6f), ContentScale.Crop)
        program?.image?.let { AsyncImage(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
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
