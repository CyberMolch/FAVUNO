package app.favuno.player.ui

import android.animation.ValueAnimator
import android.app.Activity
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.favuno.player.R
import app.favuno.player.ui.components.Empty
import app.favuno.player.ui.components.Glyph
import app.favuno.player.ui.components.Secondary
import app.favuno.player.ui.components.TopBar
import app.favuno.player.ui.screens.AccountScreen
import app.favuno.player.ui.screens.AudioScreen
import app.favuno.player.ui.screens.CatalogScreen
import app.favuno.player.ui.screens.DataScreen
import app.favuno.player.ui.screens.DetailScreen
import app.favuno.player.ui.screens.EpgScreen
import app.favuno.player.ui.screens.EventScreen
import app.favuno.player.ui.screens.HelpScreen
import app.favuno.player.ui.screens.HiddenScreen
import app.favuno.player.ui.screens.HomeScreen
import app.favuno.player.ui.screens.LicensesScreen
import app.favuno.player.ui.screens.LiveScreen
import app.favuno.player.ui.screens.ParentalScreen
import app.favuno.player.ui.screens.PinDialog
import app.favuno.player.ui.screens.PlayerPrefsScreen
import app.favuno.player.ui.screens.PlayerScreen
import app.favuno.player.ui.screens.PrefsScreen
import app.favuno.player.ui.screens.RemindersScreen
import app.favuno.player.ui.screens.SearchScreen
import app.favuno.player.ui.screens.SetupScreen
import app.favuno.player.ui.screens.SourcesScreen
import app.favuno.player.ui.screens.WatchlistScreen
import app.favuno.player.ui.theme.FavunoTheme
import app.favuno.player.ui.theme.FocusInfo
import app.favuno.player.ui.theme.LocalFocusInfo
import app.favuno.player.ui.theme.LocalTv
import app.favuno.player.ui.theme.LocalWindow
import app.favuno.player.ui.theme.Sky
import app.favuno.player.ui.theme.TvInsets
import app.favuno.player.ui.theme.Type
import app.favuno.player.ui.theme.glow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map

val topInsets @Composable get() = if (LocalTv.current) TvInsets else WindowInsets.systemBars.union(WindowInsets.displayCutout)
val safeInsets @Composable get() = if (LocalTv.current) TvInsets.union(WindowInsets.ime) else WindowInsets.safeDrawing

@Composable
fun FavunoRoot(app: AppViewModel, coldStart: Boolean) = FavunoTheme {
    val phase by app.phase.collectAsStateWithLifecycle()
    // Bei Reduzierung der Animationen entfaellt die Ueberleitung.
    var intro by rememberSaveable { mutableStateOf(coldStart && ValueAnimator.areAnimatorsEnabled()) }
    // Solange das Startlogo steht, loest OK nichts auf der noch verdeckten Seite aus.
    Box(Modifier.fillMaxSize().onPreviewKeyEvent { intro && (it.key == Key.DirectionCenter || it.key == Key.Enter) }) {
        when (phase) {
            Phase.LOADING -> Unit
            Phase.SETUP -> SetupScreen(app, "")
            Phase.MAIN -> Main(app)
        }
    }
    val pin by app.pinRequest.collectAsStateWithLifecycle()
    pin?.let { then -> PinDialog(app, onDismiss = { app.pinRequest.value = null }) { app.pinRequest.value = null; then() } }
    Message(app)
    if (intro) Intro(ready = phase != Phase.LOADING) { intro = false }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Main(app: AppViewModel) {
    val stack by app.stack.collectAsStateWithLifecycle()
    val tab by app.tab.collectAsStateWithLifecycle()
    val route = stack.lastOrNull()
    BackHandler(stack.isNotEmpty()) { app.back() }
    BackHandler(stack.isEmpty() && tab != 0) { app.openTab(Tab.HOME) }

    // Verbindungen enden, sobald weder Live-TV noch der Player sichtbar ist.
    val playing = route?.screen == Screen.PLAYER || (route == null && tab == Tab.LIVE.ordinal)
    LaunchedEffect(playing) { if (!playing) { delay(300); app.playback.stop() } }

    // Systemleisten folgen der Seite, nicht der Lebensdauer des Players. So stimmen sie auch nach dem Drehen.
    val view = LocalView.current
    val fullscreen = route?.screen == Screen.PLAYER
    // Aeltere Android-Versionen verwerfen das Ausblenden waehrend der Drehung, deshalb wird es danach wiederholt.
    val windowFocused = LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(fullscreen, windowFocused) {
        val bars = (view.context as? Activity)?.let { WindowCompat.getInsetsController(it.window, view) } ?: return@LaunchedEffect
        bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (!fullscreen) {
            bars.show(WindowInsetsCompat.Type.systemBars())
            // Zur Sicherheit unabhaengig vom Player: ausserhalb des Vollbilds gelten immer die Werte des Geraets.
            app.container.volume.restore()
            (view.context as? Activity)?.window?.let { w -> w.attributes = w.attributes.apply { screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE } }
        }
        else for (wait in longArrayOf(0, 500, 1500, 3000)) { delay(wait); bars.hide(WindowInsetsCompat.Type.systemBars()) }
    }

    val watching by remember { app.playback.state.map { it.active }.distinctUntilChanged() }.collectAsStateWithLifecycle(false)
    DisposableEffect(watching) { view.keepScreenOn = watching; onDispose { view.keepScreenOn = false } }

    // Am Fernseher darf der Fokus nie verschwinden, sonst reagiert die Fernbedienung scheinbar nicht.
    val tv = LocalTv.current
    val content = remember { FocusRequester() }
    var hasFocus by remember { mutableStateOf(false) }
    var barFocus by remember { mutableStateOf(false) }
    val info = remember { FocusInfo() }
    if (tv) LaunchedEffect(tab, route) { info.keyPressed = false; info.restored = false; delay(600)
        // Verschwindet das fokussierte Element, weicht Android von selbst auf die Leiste aus. Dann zurueck in den Inhalt,
        // notfalls mehrmals, bis dort etwas geladen ist.
        repeat(10) {
            if (fullscreen || info.byBar || info.keyPressed || (hasFocus && !barFocus)) return@LaunchedEffect
            if (runCatching { content.requestFocus(FocusDirection.Enter) }.getOrDefault(false)) return@LaunchedEffect
            delay(300)
        }
    }

    val holder = rememberSaveableStateHolder()
    CompositionLocalProvider(LocalFocusInfo provides info) { Column(Modifier.fillMaxSize().onPreviewKeyEvent { if (it.type == KeyEventType.KeyDown) { info.keyPressed = true; info.byBar = false }; false }) {
        AnimatedContent(stack.size to route, Modifier.weight(1f).fillMaxWidth().then(if (tv) Modifier.onFocusChanged { hasFocus = it.hasFocus }.focusRequester(content).focusGroup() else Modifier), transitionSpec = { (fadeIn(tween(240), .52f) + slideInVertically(tween(240)) { 12 }) togetherWith fadeOut(tween(90)) }, label = "route", contentKey = { it.first to it.second?.encode() }) { (depth, target) ->
            holder.SaveableStateProvider("$depth:${target?.encode()}") {
                val insets = if (target?.screen?.full == true) Modifier else Modifier.windowInsetsPadding(topInsets.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                Box(Modifier.fillMaxSize().then(insets)) { if (target == null) Tabs(app, tab) else Sub(app, target) }
            }
        }
        // Bei offener Handytastatur gehoert der Platz dem Inhalt.
        if (route?.screen?.full != true && (tv || !WindowInsets.isImeVisible)) Box(Modifier.onFocusChanged { barFocus = it.hasFocus }) { NavBar(if (route == null) tab else -1) { info.byBar = true; app.openTab(Tab.entries[it]) } }
    } }
}

@Composable
private fun Tabs(app: AppViewModel, tab: Int) {
    if (LocalTv.current) {
        // Mit der Fernbedienung gibt es nichts zu wischen. Nur die aktive Ansicht besteht, damit der Fokus nicht auf einer
        // unsichtbaren Seite haengen bleibt.
        val holder = rememberSaveableStateHolder()
        holder.SaveableStateProvider(tab) { Page(app, Tab.entries[tab], visible = true) }
        return
    }
    val pager = rememberPagerState(tab) { Tab.entries.size }
    LaunchedEffect(tab) { if (pager.targetPage != tab) { if (kotlin.math.abs(pager.currentPage - tab) > 1) pager.scrollToPage(tab) else pager.animateScrollToPage(tab, animationSpec = tween(240)) } }
    LaunchedEffect(pager) { snapshotFlow { pager.settledPage }.distinctUntilChanged().drop(1).collect { if (it != app.tab.value) app.setTab(it) } }
    HorizontalPager(pager, Modifier.fillMaxSize(), key = { it }) { page -> Page(app, Tab.entries[page], visible = pager.settledPage == page) }
}

@Composable
private fun Page(app: AppViewModel, tab: Tab, visible: Boolean) = when (tab) {
    Tab.HOME -> HomeScreen(app)
    Tab.LIVE -> LiveScreen(app, visible)
    Tab.EPG -> EpgScreen(app)
    Tab.FILMS -> CatalogScreen(app, series = false)
    Tab.SERIES -> CatalogScreen(app, series = true)
    Tab.PREFS -> PrefsScreen(app)
}

@Composable
private fun Sub(app: AppViewModel, route: Route) {
    val settings by app.settings.collectAsStateWithLifecycle()
    val unlocked by app.session.unlocked.collectAsStateWithLifecycle()
    if (route.screen.locked && settings?.parental == true && !unlocked) {
        LaunchedEffect(Unit) { app.withPin { } }
        Column(Modifier.fillMaxSize().then(if (route.screen.full) Modifier.windowInsetsPadding(topInsets) else Modifier).padding(horizontal = LocalWindow.current.pad)) {
            TopBar(stringResource(R.string.parental_title), app::back)
            Empty(R.drawable.ic_lock_keyhole, stringResource(R.string.parental_locked_title), stringResource(R.string.parental_locked_text), Modifier.weight(1f)) { Secondary(stringResource(R.string.pin_enter), R.drawable.ic_lock_open) { app.withPin { } } }
        }
        return
    }
    when (route.screen) {
        Screen.SETUP -> SetupScreen(app, route.arg)
        Screen.PLAYER -> PlayerScreen(app, route.arg)
        Screen.DETAIL -> DetailScreen(app, route.arg)
        Screen.ACCOUNT -> AccountScreen(app)
        Screen.SOURCES -> SourcesScreen(app)
        Screen.LIST -> WatchlistScreen(app)
        Screen.EVENT -> EventScreen(app, route.arg)
        Screen.REMINDERS -> RemindersScreen(app)
        Screen.HELP -> HelpScreen(app)
        Screen.LICENSES -> LicensesScreen(app)
        Screen.PARENTAL -> ParentalScreen(app)
        Screen.PLAYER_PREFS -> PlayerPrefsScreen(app)
        Screen.HIDDEN -> HiddenScreen(app)
        Screen.AUDIO -> AudioScreen(app)
        Screen.DATA -> DataScreen(app)
        Screen.SEARCH -> SearchScreen(app, route.arg)
    }
}

private val menu = listOf(
    R.drawable.ic_house to R.string.nav_home, R.drawable.ic_tv_minimal_play to R.string.nav_live, R.drawable.ic_calendar_days to R.string.nav_epg,
    R.drawable.ic_clapperboard to R.string.nav_films, R.drawable.ic_gallery_vertical_end to R.string.nav_series, R.drawable.ic_settings to R.string.nav_prefs,
)

@Composable
private fun NavBar(selected: Int, onSelect: (Int) -> Unit) {
    val window = LocalWindow.current
    Column(Modifier.fillMaxWidth().background(Sky.navigation)) {
        Box(Modifier.fillMaxWidth().heightIn(max = 1.dp).background(Sky.edge))
        Row(Modifier.fillMaxWidth().windowInsetsPadding((if (LocalTv.current) TvInsets else WindowInsets.navigationBars.union(WindowInsets.displayCutout)).only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)).padding(horizontal = if (window.wide) 18.dp else 4.dp).selectableGroup()) {
            menu.forEachIndexed { i, (icon, label) ->
                val on = i == selected
                val color = if (on) Sky.accent else androidx.compose.ui.graphics.Color(0xFFA6B3C4)
                val source = remember { MutableInteractionSource() }
                val focused by source.collectIsFocusedAsState()
                Box(Modifier.weight(if (!window.wide && i == 5) 1.26f else 1f).heightIn(min = if (window.wide) 52.dp else 68.dp).then(if (focused) Modifier.border(3.dp, androidx.compose.ui.graphics.Color.White, RoundedCornerShape(12.dp)) else Modifier).selectable(on, source, LocalIndication.current, role = Role.Tab) { onSelect(i) }.testTag("nav$i"), Alignment.Center) {
                    if (on) Box(Modifier.align(Alignment.TopCenter).size(42.dp, 3.dp).background(Sky.accent, RoundedCornerShape(bottomStart = 5.dp, bottomEnd = 5.dp)))
                    if (window.wide) Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) { Glyph(icon, 19.dp, color); Text(stringResource(label), color = color, style = if (on) Type.labelBold else Type.label, maxLines = 1) }
                    else Column(Modifier.padding(vertical = 8.dp), Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally) { Glyph(icon, 22.dp, color); BasicText(stringResource(label), Modifier.padding(horizontal = 2.dp), (if (on) Type.labelBold else Type.label).copy(color = color, letterSpacing = (-.3).sp, lineHeight = 13.sp), maxLines = 1, softWrap = false, autoSize = TextAutoSize.StepBased(6.sp, 10.4.sp, .2.sp)) }
                }
            }
        }
    }
}

@Composable
private fun Message(app: AppViewModel) {
    val message by app.message.collectAsStateWithLifecycle()
    LaunchedEffect(message) { if (message != null) { delay(3500); app.message.value = null } }
    Box(Modifier.fillMaxSize().padding(bottom = 84.dp), Alignment.BottomCenter) {
        AnimatedVisibility(message != null, enter = fadeIn(), exit = fadeOut()) {
            var last by remember { mutableStateOf(0) }
            message?.let { last = it }
            if (last != 0) Text(stringResource(last), Modifier.padding(24.dp).background(androidx.compose.ui.graphics.Color(0xFF25384D), RoundedCornerShape(12.dp)).padding(horizontal = 19.dp, vertical = 11.dp), style = Type.label)
        }
    }
}

/**
 * Ueberleitung vom Android-Startsymbol zum Schriftzug. Die App laedt darunter bereits, ein Tippen ueberspringt.
 */
@Composable
private fun Intro(ready: Boolean, onDone: () -> Unit) {
    val time = remember { Animatable(0f) }
    val out = remember { Animatable(1f) }
    LaunchedEffect(Unit) { time.animateTo(660f, tween(660, easing = LinearEasing)) }
    LaunchedEffect(ready, time.value >= 660f) { if (ready && time.value >= 660f) { out.animateTo(0f, tween(240, easing = FastOutSlowInEasing)); onDone() } }
    fun part(from: Int, length: Int) = ((time.value - from) / length).coerceIn(0f, 1f)
    val width = if (LocalWindow.current.wide) 306.dp else 262.dp
    Column(
        Modifier.fillMaxSize().graphicsLayer { alpha = out.value }.background(Sky.background).glow(.5f, .4f, .6f).clickable(null, null) { onDone() }.testTag("intro").clearAndSetSemantics { },
        Arrangement.spacedBy(18.dp, Alignment.CenterVertically), Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(width, width * 80 / 360)) {
            Image(painterResource(R.drawable.intro_emblem), null, Modifier.fillMaxSize().graphicsLayer { alpha = .08f + .92f * part(0, 280) })
            Image(painterResource(R.drawable.intro_play), null, Modifier.fillMaxSize().graphicsLayer { alpha = part(100, 280) })
            Image(painterResource(R.drawable.intro_letters), null, Modifier.fillMaxSize().graphicsLayer { alpha = part(170, 350) })
        }
        Text(stringResource(R.string.favuno_claim), Modifier.graphicsLayer { alpha = part(220, 400); translationY = (1 - part(220, 400)) * 7.dp.toPx() }, androidx.compose.ui.graphics.Color(0xFFC5DEF3), style = Type.body.copy(fontSize = 15.sp, letterSpacing = .1.sp), textAlign = TextAlign.Center)
    }
}
