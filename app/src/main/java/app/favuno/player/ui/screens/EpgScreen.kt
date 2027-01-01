package app.favuno.player.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import app.favuno.player.R
import app.favuno.player.data.db.ChannelEntity
import app.favuno.player.data.db.ProgramEntity
import app.favuno.player.data.db.ReminderEntity
import app.favuno.player.ui.AppViewModel
import app.favuno.player.ui.Formats
import app.favuno.player.ui.Screen
import app.favuno.player.ui.Tab
import app.favuno.player.ui.components.ChannelLogo
import app.favuno.player.ui.components.Chip
import app.favuno.player.ui.components.ChipRow
import app.favuno.player.ui.components.Cta
import app.favuno.player.ui.components.Empty
import app.favuno.player.ui.components.Glyph
import app.favuno.player.ui.components.Heading
import app.favuno.player.ui.components.IconBtn
import app.favuno.player.ui.components.Panel
import app.favuno.player.ui.components.Secondary
import app.favuno.player.ui.components.Sub
import app.favuno.player.ui.components.TopBar
import app.favuno.player.ui.components.keepHorizontalScroll
import app.favuno.player.ui.components.tap
import app.favuno.player.ui.theme.LocalTv
import app.favuno.player.ui.theme.LocalWindow
import app.favuno.player.ui.theme.Sky
import app.favuno.player.ui.theme.Type
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.roundToInt
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class EpgState(val loaded: Boolean = false, val channels: List<ChannelEntity> = emptyList(), val lastStart: Long? = null)

@OptIn(ExperimentalCoroutinesApi::class)
class EpgViewModel(private val app: AppViewModel) : ViewModel() {
    private val db = app.container.db
    val state = app.session.gate.flatMapLatest { (id, show) ->
        if (id < 0) flowOf(EpgState()) else combine(db.channels().observe(id, show), db.user().observeMarks(id, "favorite"), db.programs().observeLastStart(id)) { all, favs, last ->
            // Sender mit Programm zuerst, darin Favoriten vor dem Rest.
            val rank = favs.withIndex().associate { it.value to it.index }
            EpgState(true, all.sortedWith(compareBy({ it.epgKey == null }, { rank[it.key] ?: Int.MAX_VALUE }, { it.position })), last)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), EpgState())

    fun programs(channel: ChannelEntity, from: Long, to: Long): Flow<List<ProgramEntity>> = if (channel.epgKey == null) flowOf(emptyList()) else db.programs().observe(channel.sourceId, channel.epgKey, from, to)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun EpgScreen(app: AppViewModel) {
    val model = viewModel { EpgViewModel(app) }
    val s by model.state.collectAsStateWithLifecycle()
    val now by app.clock.collectAsStateWithLifecycle()
    val reminders by app.reminderKeys.collectAsStateWithLifecycle()
    val selected by app.channelKey.collectAsStateWithLifecycle()
    val w = LocalWindow.current
    val today = Formats.zoned(now).toLocalDate()
    var day by rememberSaveable { mutableIntStateOf(0) }
    val date = today.plusDays(day.toLong())
    val start = Formats.dayStart(date); val end = Formats.dayStart(date.plusDays(1))
    // Zeitposition in Minuten statt Pixeln, damit sie das Drehen uebersteht.
    var minute by rememberSaveable { mutableIntStateOf(-1) }
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var jump by remember { mutableIntStateOf(0) }
    var hide by remember { mutableStateOf<ChannelEntity?>(null) }
    hide?.let { c -> HideDialog(app, c) { hide = null } }

    Column(Modifier.fillMaxSize().padding(horizontal = w.pad)) {
        val days = remember(today, s.lastStart) { val last = s.lastStart?.let { Formats.zoned(it).toLocalDate() } ?: today; (0..ChronoUnit.DAYS.between(today, last).toInt().coerceIn(0, 7)).toList() }
        val chips: @Composable () -> Unit = {
            days.forEach { d -> Chip(if (d == 0) stringResource(R.string.today) else Formats.day(today.plusDays(d.toLong())), d == day) { day = d } }
        }
        val nowChip: @Composable () -> Unit = { Chip(stringResource(R.string.now), icon = R.drawable.ic_clock_3) { day = 0; minute = -1; jump++ } }
        if (w.wide) TopBar(stringResource(R.string.nav_epg)) { ChipRow(Modifier.weight(3f, false)) { chips() }; Box(Modifier.width(7.dp)); nowChip(); IconBtn(R.drawable.ic_bell, R.string.reminders_title) { app.go(Screen.REMINDERS) } }
        else { TopBar(stringResource(R.string.nav_epg)) { nowChip(); IconBtn(R.drawable.ic_bell, R.string.reminders_title) { app.go(Screen.REMINDERS) } }; ChipRow(Modifier.padding(bottom = 8.dp)) { chips() } }

        if (!s.loaded) return@Column
        if (s.lastStart == null) {
            Empty(R.drawable.ic_calendar_days, stringResource(R.string.no_epg_title), stringResource(R.string.no_epg_text), Modifier.weight(1f)) { Secondary(stringResource(R.string.data_title), R.drawable.ic_settings) { app.go(Screen.DATA) } }
            return@Column
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val logo = 85.dp; val gap = 5.dp
            val viewport = maxWidth - logo - gap
            val perMinute: Dp = if (w.wide) viewport / 150 else 5.2.dp
            val density = LocalDensity.current
            val px = with(density) { perMinute.toPx() }
            val total = ((end - start) / 60_000).toInt()
            val visible = viewport / perMinute
            val default = if (day == 0) (((now - start) / 60_000).toInt() - 27).let { it - it.mod(30) } else 18 * 60
            val target = (if (minute < 0) default else minute).coerceIn(0, (total - visible.toInt()).coerceAtLeast(0))
            val scroll = rememberSaveable(day, perMinute, jump, saver = ScrollState.Saver) { ScrollState((target * px).roundToInt()) }
            LaunchedEffect(scroll) { snapshotFlow { scroll.value }.collect { if (scroll.isScrollInProgress) minute = (it / px).roundToInt() } }
            // Nur Sendungen im sichtbaren Zeitfenster (plus Rand) werden aufgebaut.
            val window by remember(scroll, px) { derivedStateOf { val m = (scroll.value / px / 60).toInt() * 60; (m - 60)..(m + visible.toInt() + 120) } }
            val rowHeight = if (w.wide) 48.dp else 66.dp

            CompositionLocalProvider(LocalBringIntoViewSpec provides if (LocalTv.current) KeepTime else LocalBringIntoViewSpec.current) { Column(Modifier.fillMaxSize()) {
                Row(Modifier.fillMaxWidth().height(26.dp), Arrangement.spacedBy(gap), Alignment.CenterVertically) {
                    Sub(stringResource(R.string.channel), Modifier.width(logo), align = TextAlign.Center)
                    Box(Modifier.weight(1f).clipToBounds().keepHorizontalScroll().horizontalScroll(scroll)) {
                        Box(Modifier.width(perMinute * total).fillMaxHeight()) {
                            for (m in window.first.coerceAtLeast(0) / 30 * 30..window.last.coerceAtMost(total - 1) step 30) Text(Formats.time(start + m * 60_000L), Modifier.offset(perMinute * m).padding(start = 9.dp, top = 5.dp), style = Type.small.copy(fontWeight = Type.bodyBold.fontWeight))
                        }
                    }
                }
                LazyColumn(
                    Modifier.weight(1f).fillMaxWidth().testTag("epgRows").drawWithContent {
                        drawContent()
                        if (now in start until end) {
                            val x = (logo + gap).toPx() + (now - start) / 60_000f * px - scroll.value
                            if (x >= (logo + gap).toPx() && x <= size.width) { drawLine(Color(0xA1FF6876), Offset(x, 0f), Offset(x, size.height), 1.5.dp.toPx()); drawCircle(Color(0xFFFF6876), 3.5.dp.toPx(), Offset(x, 3.dp.toPx())) }
                        }
                    },
                    list, contentPadding = PaddingValues(bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(if (w.wide) 3.dp else 5.dp),
                ) {
                    items(s.channels, key = { it.key }) { c ->
                        val programs by remember(c.key, c.epgKey, start) { model.programs(c, start, end) }.collectAsStateWithLifecycle(emptyList())
                        Row(Modifier.fillMaxWidth().height(rowHeight), Arrangement.spacedBy(gap)) {
                            Box(Modifier.width(logo).fillMaxHeight().tap(RoundedCornerShape(9.dp), longLabel = stringResource(R.string.hide_action), onLongClick = { hide = c }) { app.openChannel(c.key) }.then(if (w.wide) Modifier else Modifier.background(Color(0xFF101B2C), RoundedCornerShape(9.dp))).semantics { contentDescription = c.name }, Alignment.Center) { ChannelLogo(c, width = 68.dp) }
                            Box(Modifier.weight(1f).fillMaxHeight().clipToBounds().keepHorizontalScroll().horizontalScroll(scroll)) {
                                Box(Modifier.width(perMinute * total).fillMaxHeight()) {
                                    if (c.epgKey == null || programs.isEmpty()) Box(Modifier.offset { IntOffset(scroll.value, 0) }.width(viewport).fillMaxHeight().background(Color(0x66182334), RoundedCornerShape(8.dp)).padding(horizontal = 12.dp), Alignment.CenterStart) { Sub(stringResource(R.string.no_program)) }
                                    programs.forEach { p ->
                                        val from = ((maxOf(p.start, start) - start) / 60_000f); val to = ((minOf(p.stop, end) - start) / 60_000f)
                                        if (to < window.first || from > window.last) return@forEach
                                        val running = now in p.start until p.stop
                                        // Feste Zuordnung, sonst springt der Fokus beim Scrollen auf eine andere Sendung.
                                        key(p.id) { ProgramCell(p, scroll, (from * px).roundToInt(), (perMinute * (to - from) - gap).coerceAtLeast(3.dp), running && c.key == selected, Triple(c.sourceId, c.key, p.start) in reminders, Modifier.offset(perMinute * from)) {
                                            if (running) app.openChannel(c.key) else app.go(Screen.EVENT, "${c.key}|${p.start}")
                                        } }
                                    }
                                }
                            }
                        }
                    }
                }
            } }
        }
    }
}

@Composable
private fun ProgramCell(p: ProgramEntity, scroll: ScrollState, startPx: Int, width: Dp, chosen: Boolean, reminder: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(8.dp)
    val times = Formats.range(p.start, p.stop)
    Column(
        modifier.width(width).fillMaxHeight().tap(shape, onClick = onClick).clip(shape).background(if (chosen) Sky.accent else Color(0xFF182334)).semantics(mergeDescendants = true) { contentDescription = "${p.title}, $times" }.stickToStart(scroll, startPx).padding(horizontal = if (width > 40.dp) 9.dp else 2.dp),
        Arrangement.spacedBy(if (LocalWindow.current.wide) 1.dp else 5.dp, Alignment.CenterVertically),
    ) {
        if (width > 24.dp) {
            Text(p.title, color = if (chosen) Sky.onAccent else Sky.text, style = Type.labelBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Sub(if (width < 95.dp) Formats.time(p.start) else times, color = if (chosen) Color(0xFF163952) else Sky.secondary)
                if (reminder) Glyph(R.drawable.ic_bell_fill, 11.dp)
            }
        }
    }
}

/** Beim Wechsel der Zeile bleibt die Uhrzeit stehen, wenn die Sendung schon gut sichtbar ist. */
@OptIn(ExperimentalFoundationApi::class)
private object KeepTime : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        val visible = minOf(offset + size, containerSize) - maxOf(offset, 0f)
        return if (visible >= containerSize * .25f) 0f else super.calculateScrollDistance(offset, size, containerSize)
    }
}

/** Haelt Titel und Zeit laenger laufender Sendungen am linken Rand sichtbar. */
private fun Modifier.stickToStart(scroll: ScrollState, startPx: Int) = layout { measurable, c ->
    val shift = (scroll.value - startPx).coerceIn(0, (c.maxWidth - 60.dp.roundToPx()).coerceAtLeast(0))
    val p = measurable.measure(c.copy(minWidth = 0, maxWidth = c.maxWidth - shift))
    layout(c.maxWidth, p.height) { p.place(shift, 0) }
}

/** arg = Senderschluessel|Beginn */
@OptIn(ExperimentalCoroutinesApi::class)
class EventViewModel(private val app: AppViewModel, arg: String) : ViewModel() {
    class State(val channel: ChannelEntity, val program: ProgramEntity)
    private val key = arg.substringBeforeLast('|'); private val start = arg.substringAfterLast('|').toLongOrNull() ?: 0
    private val db = app.container.db
    val state = app.session.gate.flatMapLatest { (id, show) ->
        val channel = db.channels().find(id, key, show)
        if (channel?.epgKey == null) flowOf(null) else combine(flowOf(channel), db.programs().observe(id, channel.epgKey, start, start + 1)) { c, l -> l.firstOrNull { it.start == start }?.let { State(c, it) } }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    fun toggle(s: State) = viewModelScope.launch { app.container.reminders.toggle(ReminderEntity(0, s.channel.sourceId, s.channel.key, s.channel.name, s.program.title, s.program.start, s.program.stop)) }
}

@Composable
fun EventScreen(app: AppViewModel, arg: String) {
    val model = viewModel(key = "event:$arg") { EventViewModel(app, arg) }
    val s by model.state.collectAsStateWithLifecycle()
    val now by app.clock.collectAsStateWithLifecycle()
    val reminders by app.reminderKeys.collectAsStateWithLifecycle()
    val askNotify = rememberNotificationRequest(app)
    PanelPage(app) {
        val e = s
        if (e == null) { Sub(stringResource(R.string.not_available), maxLines = 3); return@PanelPage }
        val p = e.program
        Heading(p.title, style = Type.h1.copy(fontSize = Type.hero.fontSize, lineHeight = Type.hero.lineHeight), maxLines = 4)
        if (p.subtitle != null) Text(p.subtitle, style = Type.bodyBold)
        Text(stringResource(R.string.event_line, e.channel.name, Formats.relativeDay(app.container.context, p.start, now), Formats.range(p.start, p.stop)), color = Color(0xFFBBC8D8))
        if (p.description != null) Text(p.description, color = Color(0xFFBBC8D8))
        when {
            p.start > now -> {
                val set = Triple(e.channel.sourceId, e.channel.key, p.start) in reminders
                Cta(stringResource(if (set) R.string.reminder_remove else R.string.reminder_set), if (set) R.drawable.ic_bell_fill else R.drawable.ic_bell) { if (!set) askNotify(); model.toggle(e) }
            }
            p.stop > now -> Cta(stringResource(R.string.watch_now), R.drawable.ic_play_fill) { app.openChannel(e.channel.key) }
            else -> Sub(stringResource(R.string.event_past), maxLines = 2)
        }
    }
}
