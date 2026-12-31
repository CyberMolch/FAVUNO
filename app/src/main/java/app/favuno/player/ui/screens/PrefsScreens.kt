package app.favuno.player.ui.screens

import android.Manifest
import android.content.Intent
import android.os.Build
import android.provider.Settings as AndroidSettings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import app.favuno.player.BuildConfig
import app.favuno.player.R
import app.favuno.player.data.ImportStage
import app.favuno.player.data.db.LockEntity
import app.favuno.player.data.db.ReminderEntity
import app.favuno.player.data.db.SourceCounts
import app.favuno.player.data.db.SourceEntity
import app.favuno.player.data.db.SourceType
import app.favuno.player.data.net.ErrorKind
import app.favuno.player.data.net.Urls
import app.favuno.player.data.prefs.BufferMode
import app.favuno.player.data.prefs.LiveFormat
import app.favuno.player.data.prefs.PinResult
import app.favuno.player.data.prefs.Settings
import app.favuno.player.domain.Validity
import app.favuno.player.ui.AppViewModel
import app.favuno.player.ui.Formats
import app.favuno.player.ui.Screen
import app.favuno.player.ui.components.Avatar
import app.favuno.player.ui.components.ChoiceRow
import app.favuno.player.ui.components.Cta
import app.favuno.player.ui.components.Empty
import app.favuno.player.ui.components.Field
import app.favuno.player.ui.components.Glyph
import app.favuno.player.ui.components.Heading
import app.favuno.player.ui.components.IconBtn
import app.favuno.player.ui.components.InfoLine
import app.favuno.player.ui.components.LinkText
import app.favuno.player.ui.components.Loading
import app.favuno.player.ui.components.Mark
import app.favuno.player.ui.components.Note
import app.favuno.player.ui.components.Panel
import app.favuno.player.ui.components.Secondary
import app.favuno.player.ui.components.SquareIcon
import app.favuno.player.ui.components.Sub
import app.favuno.player.ui.components.ToggleRow
import app.favuno.player.ui.components.TopBar
import app.favuno.player.ui.components.tap
import app.favuno.player.ui.components.tile
import app.favuno.player.ui.theme.LocalTv
import app.favuno.player.ui.theme.LocalWindow
import app.favuno.player.ui.theme.Sky
import app.favuno.player.ui.theme.Type
import app.favuno.player.ui.validityOf
import app.favuno.player.work.RefreshWorker
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@OptIn(ExperimentalCoroutinesApi::class)
class PrefsViewModel(app: AppViewModel) : ViewModel() {
    private val db = app.container.db
    val counts = app.session.sourceId.flatMapLatest { db.sources().observeCounts(it ?: -1) }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), SourceCounts(0, 0, 0, 0))
    val sources = db.sources().observeAll().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val reminders = combine(app.clock, db.user().observeReminders(0)) { now, l -> l.filter { it.stop > now } }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    val lockable = app.session.sourceId.flatMapLatest { db.user().observeLockable(it ?: -1) }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
}

@Composable private fun prefs(app: AppViewModel) = viewModel { PrefsViewModel(app) }

@Composable
fun sourceTypeText(t: SourceType?) = stringResource(when (t) { SourceType.XTREAM -> R.string.xtream; SourceType.M3U_URL -> R.string.m3u_link; SourceType.M3U_FILE -> R.string.m3u_file; SourceType.DEMO -> R.string.demo_mode; null -> R.string.none })

@Composable
fun libraryText(films: Int, series: Int) = pluralStringResource(R.plurals.films, films, films) + " · " + pluralStringResource(R.plurals.series, series, series)

@Composable
fun languageText(code: String) = stringResource(when (code) { "de" -> R.string.lang_de; "en" -> R.string.lang_en; "fr" -> R.string.lang_fr; "tr" -> R.string.lang_tr; else -> R.string.lang_original })

@Composable
fun PrefsScreen(app: AppViewModel) {
    val model = prefs(app)
    val s by app.settings.collectAsStateWithLifecycle()
    val source by app.session.source.collectAsStateWithLifecycle()
    val validity by app.validity.collectAsStateWithLifecycle()
    val counts by model.counts.collectAsStateWithLifecycle()
    val sources by model.sources.collectAsStateWithLifecycle()
    val reminders by model.reminders.collectAsStateWithLifecycle()
    val w = LocalWindow.current
    val set = s ?: return
    class Item(val icon: Int, val title: Int, val sub: String, val screen: Screen, val arg: String = "")
    val items = listOf(
        Item(R.drawable.ic_circle_user_round, R.string.account_title, if (source?.type == SourceType.XTREAM) stringResource(R.string.xtream_short) + " · " + validityText(validity) else sourceTypeText(source?.type), Screen.ACCOUNT),
        Item(R.drawable.ic_monitor_play, R.string.player_title, stringResource(if (set.softwareDecoder) R.string.decoder_software else R.string.automatic), Screen.PLAYER_PREFS),
        Item(R.drawable.ic_calendar_days, R.string.data_title, if (counts.withEpg > 0) pluralStringResource(R.plurals.channels_with_epg, counts.withEpg, counts.withEpg) else stringResource(R.string.no_epg_short), Screen.DATA),
        Item(R.drawable.ic_shield_check, R.string.parental_title, stringResource(if (set.parental) R.string.active else R.string.off), Screen.PARENTAL),
        Item(R.drawable.ic_list_video, R.string.sources_title, pluralStringResource(R.plurals.lists, sources.size, sources.size), Screen.SOURCES),
        Item(R.drawable.ic_volume_2, R.string.audio_title, if (set.subtitles) stringResource(R.string.subtitles_active) else languageText(set.audioLanguage), Screen.AUDIO),
        Item(R.drawable.ic_circle_question_mark, R.string.help_title, stringResource(R.string.version_short, BuildConfig.VERSION_NAME), Screen.HELP),
        Item(R.drawable.ic_bell, R.string.reminders_title, stringResource(R.string.reminders_count, reminders?.size ?: 0), Screen.REMINDERS),
        Item(R.drawable.ic_radio_tower, R.string.assistant_title, stringResource(R.string.assistant_sub), Screen.SETUP, "new"),
    )
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = w.pad).padding(bottom = 20.dp)) {
        TopBar(stringResource(R.string.nav_prefs)) { Sub(listOf(set.profileName, source?.name.orEmpty()).filter { it.isNotBlank() }.joinToString(" · "), Modifier.weight(1f, false).padding(end = 4.dp)); Avatar(set.profileName) { app.go(Screen.ACCOUNT) } }
        Column(verticalArrangement = Arrangement.spacedBy(if (w.wide) 11.dp else 10.dp)) {
            if (w.wide) items.chunked(3).forEach { row ->
                Row(Modifier.height(IntrinsicSize.Max), Arrangement.spacedBy(11.dp)) { row.forEach { i ->
                    Row(Modifier.weight(1f).fillMaxHeight().heightIn(min = 95.dp).tap { app.go(i.screen, i.arg) }.testTag("pref${i.screen}").tile().padding(horizontal = 14.dp, vertical = 10.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) { SquareIcon(i.icon); Texts(i.title, i.sub, Modifier.weight(1f)); Glyph(R.drawable.ic_chevron_right, 16.dp, Sky.secondary) }
                } }
            } else {
                items.dropLast(1).chunked(2).forEach { row ->
                    Row(Modifier.height(IntrinsicSize.Max), Arrangement.spacedBy(10.dp)) { row.forEach { i ->
                        Column(Modifier.weight(1f).fillMaxHeight().heightIn(min = 129.dp).tap { app.go(i.screen, i.arg) }.testTag("pref${i.screen}").tile().padding(13.dp), Arrangement.spacedBy(9.dp)) { Row(Modifier.fillMaxWidth()) { SquareIcon(i.icon); Box(Modifier.weight(1f)); Glyph(R.drawable.ic_chevron_right, 16.dp, Sky.secondary, modifier = Modifier.padding(top = 9.dp)) }; Texts(i.title, i.sub) }
                    } }
                }
                items.last().let { i -> Row(Modifier.fillMaxWidth().heightIn(min = 76.dp).tap { app.go(i.screen, i.arg) }.testTag("pref${i.screen}").tile().padding(13.dp), Arrangement.spacedBy(9.dp), Alignment.CenterVertically) { SquareIcon(i.icon); Texts(i.title, i.sub, Modifier.weight(1f)); Glyph(R.drawable.ic_chevron_right, 16.dp, Sky.secondary) } }
            }
        }
    }
}

@Composable
private fun Texts(title: Int, sub: String, modifier: Modifier = Modifier) = Column(modifier, Arrangement.spacedBy(4.dp)) { Text(stringResource(title), style = Type.h3, maxLines = 2, overflow = TextOverflow.Ellipsis); Sub(sub, maxLines = 2) }

/** Unterseite mit Zurueck-Pfeil und zentrierter Karte. */
@Composable
fun PanelPage(app: AppViewModel, title: String = "", content: @Composable ColumnScope.() -> Unit) {
    val w = LocalWindow.current
    Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = w.pad).padding(bottom = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        TopBar(title, app::back)
        Panel(Modifier.padding(top = if (w.wide || title.isNotEmpty()) 12.dp else 60.dp), content)
    }
}

@Composable
fun Confirm(title: String, text: String, action: String, onDismiss: () -> Unit, onConfirm: () -> Unit) = AlertDialog(
    onDismiss, { TextButton(onConfirm) { Text(action, color = Sky.accent, style = Type.bodyBold) } }, dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel), color = Sky.secondary, style = Type.body) } },
    title = { Text(title, style = Type.h2) }, text = { Text(text, color = Color(0xFFBBC8D8)) }, containerColor = Sky.surface,
)

@Composable
private fun InputDialog(title: String, label: String, initial: String, onDismiss: () -> Unit, validate: (String) -> Boolean = { true }, onSave: (String) -> Unit) {
    var value by rememberSaveable { mutableStateOf(initial) }
    AlertDialog(
        onDismiss, { TextButton({ onSave(value.trim()) }, enabled = validate(value.trim())) { Text(stringResource(R.string.save_action), style = Type.bodyBold) } }, dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel), color = Sky.secondary, style = Type.body) } },
        title = { Text(title, style = Type.h2) }, text = { Field(label, R.drawable.ic_pencil, value, { value = it }) }, containerColor = Sky.surface,
    )
}

// ---- Konto und Listen ----

@Composable
fun errorMessage(e: ErrorKind) = stringResource(when (e) {
    ErrorKind.INVALID_URL -> R.string.err_url; ErrorKind.OFFLINE -> R.string.err_offline; ErrorKind.DNS -> R.string.err_dns; ErrorKind.TIMEOUT -> R.string.err_timeout; ErrorKind.CONNECT -> R.string.err_connect; ErrorKind.TLS -> R.string.err_tls
    ErrorKind.INSECURE -> R.string.err_insecure; ErrorKind.CREDENTIALS -> R.string.err_credentials; ErrorKind.EXPIRED -> R.string.err_expired; ErrorKind.BLOCKED -> R.string.err_blocked; ErrorKind.HTTP -> R.string.err_http; ErrorKind.EMPTY -> R.string.err_empty
    ErrorKind.BAD_FILE -> R.string.err_file; ErrorKind.FILE_ACCESS -> R.string.err_file_access; ErrorKind.STREAM_NOT_LIST -> R.string.err_stream; ErrorKind.BAD_RESPONSE -> R.string.err_response; ErrorKind.TOO_LARGE -> R.string.err_large
    ErrorKind.SECRET_MISSING -> R.string.err_secret; ErrorKind.UNKNOWN -> R.string.err_unknown
})

@Composable
private fun stageText(s: ImportStage) = stringResource(when (s) { ImportStage.CONNECT -> R.string.stage_connect; ImportStage.CHANNELS -> R.string.stage_channels; ImportStage.VIDEOS -> R.string.stage_videos; ImportStage.EPG -> R.string.stage_epg; ImportStage.DONE -> R.string.stage_done })

@Composable
private fun RefreshStatus(app: AppViewModel, source: SourceEntity) {
    val r by app.refresh.collectAsStateWithLifecycle()
    if (r.sourceId != source.id) return
    val stage = r.stage; val error = r.error
    if (stage != null) Loading(stageText(stage)) else if (error != null) Note(errorMessage(error), icon = R.drawable.ic_triangle_alert, tint = Sky.warn)
}

@Composable
fun AccountScreen(app: AppViewModel) {
    val source by app.session.source.collectAsStateWithLifecycle()
    val v by app.validity.collectAsStateWithLifecycle()
    val s by app.settings.collectAsStateWithLifecycle()
    val now by app.clock.collectAsStateWithLifecycle()
    var profile by rememberSaveable { mutableStateOf(false) }
    val src = source ?: return
    PanelPage(app, stringResource(R.string.account_title)) {
        Column {
            Box(Modifier.tap { profile = true }) { InfoLine(R.drawable.ic_user_round, stringResource(R.string.profile), s?.profileName?.ifBlank { null } ?: stringResource(R.string.profile_add)) }
            InfoLine(R.drawable.ic_list_video, stringResource(R.string.active_list), src.name)
            InfoLine(R.drawable.ic_radio_tower, stringResource(R.string.source), sourceTypeText(src.type))
            if (src.type == SourceType.XTREAM) {
                InfoLine(R.drawable.ic_shield_check, stringResource(R.string.status), src.accountStatus ?: stringResource(R.string.unknown))
                InfoLine(R.drawable.ic_calendar_clock, stringResource(R.string.valid_until), src.expiresAt?.let { Formats.dateTime(it) + " · " + validityText(v) } ?: validityText(v), valueColor = if (v is Validity.Unknown) Sky.secondary else if (validityColor(v) == Color(0xFFA7DBFF)) Sky.text else validityColor(v))
            } else InfoLine(R.drawable.ic_calendar_clock, stringResource(R.string.valid_until), stringResource(R.string.no_expiry))
            val last = if (src.type == SourceType.XTREAM) src.lastAccountCheckAt else src.lastSyncAt
            val stale = src.type != SourceType.DEMO && last != null && now - last > 24 * 3_600_000L
            InfoLine(R.drawable.ic_refresh_cw, stringResource(R.string.last_update), last?.let { Formats.dateTime(it) + if (stale) " · " + stringResource(R.string.stale) else "" } ?: stringResource(R.string.never), false, if (stale) Sky.warn else Sky.text)
        }
        RefreshStatus(app, src)
        if (src.type == SourceType.DEMO) Note(stringResource(R.string.demo_note))
        val problem = v is Validity.Expired || v is Validity.Problem || app.refresh.collectAsStateWithLifecycle().value.let { it.sourceId == src.id && it.error in setOf(ErrorKind.CREDENTIALS, ErrorKind.SECRET_MISSING) }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (src.type == SourceType.DEMO) Cta(stringResource(R.string.setup_source), R.drawable.ic_arrow_right) { app.go(Screen.SETUP, "new") }
            else if (problem) { Cta(stringResource(R.string.fix_credentials), R.drawable.ic_arrow_right) { app.go(Screen.SETUP, "edit:${src.id}") }; Secondary(stringResource(R.string.refresh), R.drawable.ic_refresh_cw) { app.refresh(src.id) } }
            else { Cta(stringResource(R.string.refresh), R.drawable.ic_refresh_cw) { app.refresh(src.id) }; Secondary(stringResource(R.string.setup_source), R.drawable.ic_settings) { app.go(Screen.SETUP, "edit:${src.id}") } }
        }
    }
    if (profile) InputDialog(stringResource(R.string.profile), stringResource(R.string.profile_name), s?.profileName.orEmpty(), { profile = false }) { n -> app.save { it.copy(profileName = n.take(40)) }; profile = false }
}

@Composable
fun SourcesScreen(app: AppViewModel) {
    val model = prefs(app)
    val sources by model.sources.collectAsStateWithLifecycle()
    val active by app.session.source.collectAsStateWithLifecycle()
    val now by app.clock.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var delete by remember { mutableStateOf<SourceEntity?>(null) }
    var rename by remember { mutableStateOf<SourceEntity?>(null) }
    val w = LocalWindow.current
    Column(Modifier.fillMaxSize().padding(horizontal = w.pad)) {
        TopBar(stringResource(R.string.sources_title), app::back) { IconBtn(R.drawable.ic_plus, R.string.source_add) { app.go(Screen.SETUP, "new") } }
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(top = 4.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(sources, key = { it.id }) { src ->
                val on = src.id == active?.id
                Column(Modifier.fillMaxWidth().tile(on).padding(14.dp), Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).tap { if (!on) scope.launch { app.activate(src.id) } }, Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                        Mark(on)
                        Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) {
                            Text(src.name, style = Type.h3, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Sub(listOfNotNull(sourceTypeText(src.type), if (src.type == SourceType.XTREAM) validityText(validityOf(src, now)) else null, src.lastSyncAt?.let { stringResource(R.string.as_of, Formats.dateTime(it)) }).joinToString(" · "), maxLines = 2)
                        }
                        if (src.allowInsecure) Glyph(R.drawable.ic_lock_open, 17.dp, Sky.warn, stringResource(R.string.insecure_badge))
                    }
                    RefreshStatus(app, src)
                    if (src.skippedEntries > 0) Sub(pluralStringResource(R.plurals.skipped, src.skippedEntries, src.skippedEntries), maxLines = 2)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (src.type != SourceType.DEMO) { IconBtn(R.drawable.ic_refresh_cw, R.string.refresh, 19.dp) { app.refresh(src.id) }; IconBtn(R.drawable.ic_settings, R.string.source_edit, 19.dp) { app.go(Screen.SETUP, "edit:${src.id}") } }
                        IconBtn(R.drawable.ic_pencil, R.string.source_rename, 19.dp) { rename = src }
                        IconBtn(R.drawable.ic_trash_2, R.string.delete, 19.dp) { delete = src }
                    }
                }
            }
            item { Cta(stringResource(R.string.source_add), R.drawable.ic_plus, Modifier.fillMaxWidth()) { app.go(Screen.SETUP, "new") } }
        }
    }
    delete?.let { d -> Confirm(stringResource(R.string.delete_title, d.name), stringResource(R.string.delete_text), stringResource(R.string.delete), { delete = null }) { delete = null; app.deleteSource(d.id) } }
    rename?.let { r -> InputDialog(stringResource(R.string.source_rename), stringResource(R.string.list_name), r.name, { rename = null }, { it.isNotBlank() }) { n -> scope.launch { app.container.sources.rename(r.id, n) }; rename = null } }
}

@Composable
fun DataScreen(app: AppViewModel) {
    val model = prefs(app)
    val source by app.session.source.collectAsStateWithLifecycle()
    val counts by model.counts.collectAsStateWithLifecycle()
    val s by app.settings.collectAsStateWithLifecycle()
    val r by app.refresh.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var edit by rememberSaveable { mutableStateOf(false) }
    var clear by rememberSaveable { mutableStateOf(false) }
    val src = source ?: return
    val hasEpg by produceState(true, src) { value = app.container.sources.hasEpgSource(src) }
    PanelPage(app, stringResource(R.string.data_title)) {
        Column {
            InfoLine(R.drawable.ic_tv_minimal_play, stringResource(R.string.nav_live), pluralStringResource(R.plurals.channels, counts.live, counts.live))
            InfoLine(R.drawable.ic_calendar_days, stringResource(R.string.guide), if (counts.withEpg > 0) stringResource(R.string.epg_of, counts.withEpg, counts.live) else stringResource(R.string.no_data))
            InfoLine(R.drawable.ic_clapperboard, stringResource(R.string.library), libraryText(counts.movies, counts.series))
            InfoLine(R.drawable.ic_clock_3, stringResource(R.string.epg_updated), src.epgSyncAt?.let(Formats::dateTime) ?: stringResource(R.string.never), false)
        }
        if (r.sourceId == src.id && r.stage != null) RefreshStatus(app, src)
        else src.epgError?.let { e -> runCatching { ErrorKind.valueOf(e) }.getOrNull() }?.let { Note(stringResource(R.string.epg_failed, if (it == ErrorKind.EMPTY) stringResource(R.string.epg_no_match) else errorMessage(it)), icon = R.drawable.ic_triangle_alert, tint = Sky.warn) }
        if (src.type != SourceType.DEMO) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (hasEpg) Cta(stringResource(R.string.epg_refresh), R.drawable.ic_refresh_cw) { app.refresh(src.id, epgOnly = true) }
                Secondary(stringResource(R.string.epg_link), R.drawable.ic_link) { edit = true }
            }
            val hours = s?.refreshHours ?: 24
            ChoiceRow(stringResource(R.string.auto_refresh), listOf(0 to stringResource(R.string.off), 12 to stringResource(R.string.every_hours, 12), 24 to stringResource(R.string.daily)), hours) { h -> scope.launch { app.save { it.copy(refreshHours = h) }.join(); RefreshWorker.schedule(app.container.context, app.container.settings.current()) } }
            if (hours > 0) ToggleRow(stringResource(R.string.wifi_only), s?.refreshWifiOnly == true) { on -> scope.launch { app.save { it.copy(refreshWifiOnly = on) }.join(); RefreshWorker.schedule(app.container.context, app.container.settings.current()) } }
        }
        LinkText(stringResource(R.string.history_clear), icon = R.drawable.ic_trash_2) { clear = true }
    }
    // Die gespeicherte Adresse kann Zugangsdaten enthalten und wird deshalb nicht angezeigt.
    if (edit) InputDialog(stringResource(R.string.epg_link), stringResource(R.string.xmltv_label), "", { edit = false }, { it.isEmpty() || Urls.parse(it) != null }) { url -> edit = false; scope.launch { app.container.sources.setEpgUrl(src.id, url.ifEmpty { null }); if (url.isNotEmpty()) app.refresh(src.id, epgOnly = true) } }
    if (clear) Confirm(stringResource(R.string.history_clear), stringResource(R.string.history_text), stringResource(R.string.delete), { clear = false }) { clear = false; scope.launch { app.container.db.user().clearProgress(src.id); app.container.db.user().clearHistory(src.id) } }
}

// ---- Player, Audio ----

@Composable
fun PlayerPrefsScreen(app: AppViewModel) {
    val s = app.settings.collectAsStateWithLifecycle().value ?: return
    PanelPage(app, stringResource(R.string.player_title)) {
        ToggleRow(stringResource(R.string.pref_software), s.softwareDecoder, sub = stringResource(R.string.pref_software_sub)) { v -> app.save { it.copy(softwareDecoder = v) } }
        ChoiceRow(stringResource(R.string.pref_buffer), listOf(BufferMode.SHORT to stringResource(R.string.buffer_short), BufferMode.NORMAL to stringResource(R.string.buffer_normal), BufferMode.LARGE to stringResource(R.string.buffer_large)), s.buffer, sub = stringResource(R.string.pref_buffer_sub)) { v -> app.save { it.copy(buffer = v) } }
        ChoiceRow(stringResource(R.string.pref_format), listOf(LiveFormat.AUTO to stringResource(R.string.automatic), LiveFormat.HLS to "HLS", LiveFormat.TS to "MPEG-TS"), s.liveFormat, sub = stringResource(R.string.pref_format_sub)) { v -> app.save { it.copy(liveFormat = v) } }
        ToggleRow(stringResource(R.string.pref_auto_live), s.autoLive, sub = stringResource(R.string.pref_auto_live_sub)) { v -> app.save { it.copy(autoLive = v) } }
        ToggleRow(stringResource(R.string.pref_auto_next), s.autoNext) { v -> app.save { it.copy(autoNext = v) } }
        ToggleRow(stringResource(R.string.pref_zoom), s.zoom, sub = stringResource(R.string.pref_zoom_sub)) { v -> app.save { it.copy(zoom = v) } }
        if (!LocalTv.current) ToggleRow(stringResource(R.string.pref_swipe), s.swipeControls, sub = stringResource(R.string.pref_swipe_sub)) { v -> app.save { it.copy(swipeControls = v) } }
        Sub(stringResource(R.string.pref_restart_note), maxLines = 3)
    }
}

@Composable
fun AudioScreen(app: AppViewModel) {
    val s = app.settings.collectAsStateWithLifecycle().value ?: return
    val languages = listOf("de", "en", "fr", "tr")
    PanelPage(app, stringResource(R.string.audio_title)) {
        ChoiceRow(stringResource(R.string.pref_audio_language), (languages + "").map { it to languageText(it) }, s.audioLanguage, sub = stringResource(R.string.pref_audio_sub)) { v -> app.save { it.copy(audioLanguage = v) } }
        ToggleRow(stringResource(R.string.pref_subtitles), s.subtitles, sub = stringResource(R.string.pref_subtitles_sub)) { v -> app.save { it.copy(subtitles = v) } }
        if (s.subtitles) ChoiceRow(stringResource(R.string.pref_subtitle_language), languages.map { it to languageText(it) }, s.subtitleLanguage) { v -> app.save { it.copy(subtitleLanguage = v) } }
        ChoiceRow(stringResource(R.string.pref_subtitle_size), listOf(.8f to stringResource(R.string.size_small), 1f to stringResource(R.string.size_normal), 1.4f to stringResource(R.string.size_large)), s.subtitleScale) { v -> app.save { it.copy(subtitleScale = v) } }
    }
}

// ---- Jugendschutz ----

@Composable
fun PinDialog(app: AppViewModel, onDismiss: () -> Unit, onOk: () -> Unit) {
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<PinResult?>(null) }
    val scope = rememberCoroutineScope()
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    fun check(value: String) = scope.launch { when (val r = app.container.settings.checkPin(value)) { PinResult.Ok -> { app.session.unlocked.value = true; onOk() }; else -> { error = r; pin = "" } } }
    AlertDialog(
        onDismiss, {}, dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel), color = Sky.secondary, style = Type.body) } }, title = { Text(stringResource(R.string.pin_enter), style = Type.h2) }, containerColor = Sky.surface,
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PinField(stringResource(R.string.pin), pin, Modifier.focusRequester(focus)) { pin = it; if (it.length == 4) check(it) }
                when (val e = error) { is PinResult.Locked -> Sub(pluralStringResource(R.plurals.pin_wait, e.seconds.toInt(), e.seconds.toInt()), color = Sky.warn, maxLines = 3); PinResult.Wrong -> Sub(stringResource(R.string.pin_wrong), color = Sky.warn); else -> Unit }
            }
        },
    )
}

@Composable
private fun PinField(label: String, value: String, modifier: Modifier = Modifier, onChange: (String) -> Unit) =
    Field(label, R.drawable.ic_lock_keyhole, value, { t -> onChange(t.filter(Char::isDigit).take(4)) }, modifier, keyboard = KeyboardOptions(keyboardType = KeyboardType.NumberPassword), transform = PasswordVisualTransformation())

@Composable
fun ParentalScreen(app: AppViewModel) {
    val model = prefs(app)
    val s = app.settings.collectAsStateWithLifecycle().value ?: return
    val lockable by model.lockable.collectAsStateWithLifecycle()
    val source by app.session.source.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var newPin by rememberSaveable { mutableStateOf(false) }
    PanelPage(app, stringResource(R.string.parental_title)) {
        Text(stringResource(R.string.parental_text), color = Color(0xFFBBC8D8))
        ToggleRow(stringResource(R.string.parental_enable), s.parental) { on -> if (on) newPin = true else app.save { it.copy(parental = false) } }
        if (newPin) {
            var first by remember { mutableStateOf("") }; var second by remember { mutableStateOf("") }
            PinField(stringResource(R.string.pin_new), first) { first = it }
            PinField(stringResource(R.string.pin_repeat), second) { second = it }
            if (second.length == 4 && first != second) Sub(stringResource(R.string.pin_mismatch), color = Sky.warn)
            Sub(stringResource(R.string.pin_hint), maxLines = 3)
            Cta(stringResource(R.string.save_action), R.drawable.ic_check, enabled = first.length == 4 && first == second) { scope.launch { app.container.settings.setPin(first); app.session.unlocked.value = true; app.save { it.copy(parental = true) }; newPin = false } }
        }
        if (s.parental && !newPin) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { Secondary(stringResource(R.string.parental_lock_now), R.drawable.ic_lock_keyhole) { app.back(); app.session.unlocked.value = false }; Secondary(stringResource(R.string.pin_change), R.drawable.ic_pencil) { newPin = true } }
            Heading(stringResource(R.string.parental_categories), style = Type.h3)
            val shown = lockable.filter { it.name.isNotEmpty() }
            if (shown.isEmpty()) Sub(stringResource(R.string.parental_no_categories), maxLines = 3)
            shown.forEach { c -> ToggleRow(c.name, c.locked || c.adult, sub = if (c.adult) stringResource(R.string.parental_adult) else pluralStringResource(R.plurals.entries, c.count, c.count)) { on -> if (!c.adult) scope.launch { val id = source?.id ?: return@launch; if (on) app.container.db.user().lock(LockEntity(id, c.name)) else app.container.db.user().unlock(id, c.name) } } }
        }
    }
}

// ---- Erinnerungen, Hilfe ----

/** Fragt die Benachrichtigungsberechtigung erst, wenn jemand wirklich eine Erinnerung setzt. */
@Composable
fun rememberNotificationRequest(app: AppViewModel): () -> Unit {
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted -> if (!granted) app.message.value = R.string.reminder_no_permission }
    return { if (!app.container.reminders.canNotify()) { if (Build.VERSION.SDK_INT >= 33) launcher.launch(Manifest.permission.POST_NOTIFICATIONS) else app.message.value = R.string.reminder_no_permission } }
}

@Composable
fun RemindersScreen(app: AppViewModel) {
    val model = prefs(app)
    val reminders by model.reminders.collectAsStateWithLifecycle()
    val s by app.settings.collectAsStateWithLifecycle()
    val now by app.clock.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var resumed by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) { resumed++; onPauseOrDispose { } }
    val canNotify = remember(resumed) { app.container.reminders.canNotify() }
    val exact = remember(resumed) { app.container.reminders.canBeExact() }
    val w = LocalWindow.current
    Column(Modifier.fillMaxSize().padding(horizontal = w.pad)) {
        TopBar(stringResource(R.string.reminders_title), app::back)
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(top = 12.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            val list = reminders ?: return@LazyColumn
            if (list.isEmpty()) item { Empty(R.drawable.ic_bell, stringResource(R.string.reminders_empty_title), stringResource(R.string.reminders_empty_text)) }
            items(list, key = { it.id }) { r: ReminderEntity ->
                Row(Modifier.fillMaxWidth().tile(), verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.weight(1f).heightIn(min = 52.dp).tap { app.go(Screen.EVENT, "${r.channelKey}|${r.start}") }.padding(start = 16.dp, top = 8.dp, bottom = 8.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                        Glyph(R.drawable.ic_bell, 18.dp)
                        Text(r.title, Modifier.weight(1f), style = Type.bodyBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Sub("${r.channelName} · ${Formats.relativeDay(context, r.start, now)} · ${Formats.time(r.start)}", maxLines = 2)
                    }
                    IconBtn(R.drawable.ic_trash_2, R.string.reminder_remove, 17.dp, Sky.secondary) { scope.launch { app.container.reminders.remove(r.id) } }
                }
            }
            if (!canNotify) item { Note(stringResource(R.string.notify_blocked), icon = R.drawable.ic_triangle_alert, tint = Sky.warn); LinkText(stringResource(R.string.open_settings)) { runCatching { context.startActivity(Intent(AndroidSettings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(AndroidSettings.EXTRA_APP_PACKAGE, context.packageName)) } } }
            if (!exact && list.isNotEmpty() && Build.VERSION.SDK_INT >= 31) item { Note(stringResource(R.string.exact_missing)); LinkText(stringResource(R.string.exact_allow)) { runCatching { context.startActivity(Intent(AndroidSettings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, android.net.Uri.fromParts("package", context.packageName, null))) } } }
            item { ChoiceRow(stringResource(R.string.reminder_lead), listOf(0, 5, 10, 15).map { it to if (it == 0) stringResource(R.string.at_start) else stringResource(R.string.duration_minutes, it) }, s?.reminderLeadMinutes ?: 5) { m -> scope.launch { app.save { it.copy(reminderLeadMinutes = m) }.join(); app.container.reminders.rescheduleAll() } } }
        }
    }
}

@Composable
fun HelpScreen(app: AppViewModel) = PanelPage(app) {
    Heading(stringResource(R.string.favuno_app_name), style = Type.hero)
    Sub(stringResource(R.string.version_long, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE))
    Text(stringResource(R.string.help_text), color = Color(0xFFBBC8D8))
    Heading(stringResource(R.string.help_problem_title), style = Type.h3)
    Text(stringResource(R.string.help_problem_text), color = Color(0xFFBBC8D8))
    Heading(stringResource(R.string.help_privacy_title), style = Type.h3)
    Text(stringResource(R.string.help_privacy_text), color = Color(0xFFBBC8D8))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { Cta(stringResource(R.string.setup_start), R.drawable.ic_arrow_right) { app.go(Screen.SETUP, "new") }; Secondary(stringResource(R.string.licenses), R.drawable.ic_info) { app.go(Screen.LICENSES) } }
}

@Composable
fun LicensesScreen(app: AppViewModel) {
    val context = LocalContext.current
    val files = remember { context.assets.list("licenses").orEmpty().sorted() }
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    val w = LocalWindow.current
    Column(Modifier.fillMaxSize().padding(horizontal = w.pad)) {
        TopBar(stringResource(R.string.licenses), app::back)
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item { Text(stringResource(R.string.licenses_text), color = Color(0xFFBBC8D8)) }
            items(files) { f ->
                Column(Modifier.fillMaxWidth().tap { open = if (open == f) null else f }.tile().padding(14.dp), Arrangement.spacedBy(8.dp)) {
                    Text(f.removeSuffix(".txt"), Modifier.heightIn(min = 24.dp), style = Type.bodyBold)
                    if (open == f) Text(remember(f) { context.assets.open("licenses/$f").bufferedReader().readText() }, color = Sky.secondary, style = Type.small)
                }
            }
        }
    }
}
