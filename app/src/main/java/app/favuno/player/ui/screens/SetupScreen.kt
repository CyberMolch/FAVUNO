package app.favuno.player.ui.screens

import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import app.favuno.player.R
import app.favuno.player.data.ImportStage
import app.favuno.player.data.SourceInput
import app.favuno.player.data.db.ChannelEntity
import app.favuno.player.data.db.SourceCounts
import app.favuno.player.data.db.SourceEntity
import app.favuno.player.data.db.SourceType
import app.favuno.player.data.net.ErrorKind
import app.favuno.player.data.net.SourceException
import app.favuno.player.data.net.Urls
import app.favuno.player.data.secure.SourceSecret
import app.favuno.player.ui.AppViewModel
import app.favuno.player.ui.components.Brand
import app.favuno.player.ui.components.ChannelLogo
import app.favuno.player.ui.components.Chip
import app.favuno.player.ui.components.Cta
import app.favuno.player.ui.components.Field
import app.favuno.player.ui.components.Glyph
import app.favuno.player.ui.components.Heading
import app.favuno.player.ui.components.IconBtn
import app.favuno.player.ui.components.InfoLine
import app.favuno.player.ui.components.LinkText
import app.favuno.player.ui.components.Loading
import app.favuno.player.ui.components.Mark
import app.favuno.player.ui.components.Note
import app.favuno.player.ui.components.Secondary
import app.favuno.player.ui.components.SquareIcon
import app.favuno.player.ui.components.Sub
import app.favuno.player.ui.components.Toggle
import app.favuno.player.ui.components.ToggleRow
import app.favuno.player.ui.components.initialFocus
import app.favuno.player.ui.components.tap
import app.favuno.player.ui.components.tile
import app.favuno.player.ui.safeInsets
import app.favuno.player.ui.theme.LocalWindow
import app.favuno.player.ui.theme.Sky
import app.favuno.player.ui.theme.Type
import app.favuno.player.ui.topInsets
import app.favuno.player.ui.validityOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class SetupStep { METHOD, FORM, CHECK, ERROR, RESULT, FAVORITES }

data class SetupState(
    val step: SetupStep = SetupStep.METHOD,
    val type: SourceType = SourceType.XTREAM,
    val editId: Long? = null,
    val name: String = "",
    val server: String = "",
    val user: String = "",
    val password: String = "",
    /** Beim Bearbeiten bleibt ein leeres Feld gleichbedeutend mit „unveraendert". */
    val hasStoredPassword: Boolean = false,
    val remember: Boolean = true,
    val insecure: Boolean = false,
    val url: String = "",
    val epg: String = "",
    val file: String? = null,
    val fileName: String? = null,
    val invalid: String? = null,
    val stage: ImportStage = ImportStage.CONNECT,
    val programs: Int = 0,
    val error: ErrorKind? = null,
    val source: SourceEntity? = null,
    val counts: SourceCounts? = null,
    val epgError: ErrorKind? = null,
    val epgLater: Boolean = false,
    val channels: List<ChannelEntity> = emptyList(),
    val query: String = "",
    val picked: List<String> = emptyList(),
) {
    // toString darf keine Zugangsdaten enthalten.
    override fun toString() = "SetupState($step, $type)"
    val address get() = if (type == SourceType.XTREAM) server else url
    val isHttp get() = type != SourceType.M3U_FILE && address.trim().startsWith("http://", true) || type != SourceType.XTREAM && epg.trim().startsWith("http://", true)
}

class SetupViewModel(private val app: AppViewModel, arg: String) : ViewModel() {
    private val repo = app.container.sources
    private val db = app.container.db
    val state = MutableStateFlow(SetupState())
    private var job: Job? = null
    private var draft: Long? = null

    init { reload(arg) }

    /** Befuellt das Formular beim Bearbeiten mit den gespeicherten Angaben, ohne das Passwort anzuzeigen. */
    fun reload(arg: String) {
        arg.removePrefix("edit:").toLongOrNull()?.let { id ->
            viewModelScope.launch {
                val source = db.sources().get(id) ?: return@launch
                val s = repo.secret(source)
                state.value = SetupState(
                    SetupStep.FORM, source.type, id, source.name, s?.server.orEmpty(), s?.username.orEmpty(), "", s?.password != null, source.remember, source.allowInsecure,
                    if (source.type == SourceType.M3U_URL) s?.listUrl.orEmpty() else "", s?.epgUrl.orEmpty(), if (source.type == SourceType.M3U_FILE) s?.listUrl else null, null,
                )
            }
        }
    }

    fun edit(change: (SetupState) -> SetupState) = state.update { change(it).copy(invalid = null) }

    /** Liefert false, wenn der Assistent verlassen werden soll. */
    fun back(): Boolean {
        val s = state.value
        when (s.step) {
            SetupStep.METHOD -> return false
            SetupStep.FORM -> { if (s.editId != null) return false; edit { it.copy(step = SetupStep.METHOD) } }
            SetupStep.CHECK, SetupStep.ERROR, SetupStep.RESULT -> { cancel(); edit { it.copy(step = SetupStep.FORM) } }
            SetupStep.FAVORITES -> edit { it.copy(step = SetupStep.RESULT) }
        }
        return true
    }

    /** Verwirft den Entwurf. Die bisherige Quelle ist davon nie betroffen. */
    fun cancel() { job?.cancel(); draft?.let { id -> draft = null; app.container.scope.launch { repo.discard(id) } } }
    override fun onCleared() = cancel()

    fun check() {
        val s = state.value
        val invalid = when {
            s.type == SourceType.XTREAM && Urls.parseServer(s.server) == null -> "server"
            s.type == SourceType.XTREAM && s.user.isBlank() -> "user"
            s.type == SourceType.XTREAM && s.password.isEmpty() && !s.hasStoredPassword -> "password"
            s.type == SourceType.M3U_URL && Urls.parse(s.url) == null -> "url"
            s.type == SourceType.M3U_FILE && s.file == null -> "file"
            s.type != SourceType.XTREAM && s.epg.isNotBlank() && Urls.parse(s.epg) == null -> "epg"
            s.isHttp && !s.insecure -> "insecure"
            else -> null
        }
        if (invalid != null) { state.update { it.copy(invalid = invalid) }; return }
        cancel()
        state.update { it.copy(step = SetupStep.CHECK, stage = ImportStage.CONNECT, programs = 0, error = null, epgError = null, epgLater = false) }
        job = viewModelScope.launch {
            try {
                val stored = s.editId?.let { db.sources().get(it) }?.let(repo::secret)
                val secret = when (s.type) {
                    SourceType.XTREAM -> SourceSecret(Urls.parseServer(s.server)!!.toString(), s.user.trim(), s.password.ifEmpty { stored?.password.orEmpty() }, epgUrl = stored?.epgUrl)
                    SourceType.M3U_URL -> SourceSecret(listUrl = Urls.parse(s.url)!!.toString(), epgUrl = s.epg.trim().ifEmpty { null }?.let { Urls.parse(it).toString() })
                    else -> SourceSecret(listUrl = s.file, epgUrl = s.epg.trim().ifEmpty { null }?.let { Urls.parse(it).toString() })
                }
                val id = repo.createDraft(SourceInput(s.name.trim().ifEmpty { app.container.context.getString(R.string.default_list_name) }, s.type, secret, s.type != SourceType.XTREAM || s.remember, s.insecure))
                draft = id
                repo.importContent(id) { stage -> state.update { it.copy(stage = stage) } }
                if (repo.hasEpgSource(db.sources().get(id)!!)) {
                    state.update { it.copy(stage = ImportStage.EPG) }
                    try { repo.importEpg(id) { n -> state.update { it.copy(programs = n) } } } catch (e: SourceException) { state.update { it.copy(epgError = e.kind) } }
                }
                showResult(id)
            } catch (e: CancellationException) { throw e
            } catch (e: SourceException) { state.update { it.copy(step = SetupStep.ERROR, error = e.kind) }; draft?.let { d -> draft = null; repo.discard(d) } }
        }
    }

    /** Grosse Programmfuehrer koennen nach der Einrichtung im Hintergrund weiterladen. */
    fun epgLater() {
        val id = draft ?: return
        val running = job
        job = viewModelScope.launch { running?.cancel(); running?.join(); state.update { it.copy(epgLater = true) }; showResult(id) }
    }

    private suspend fun showResult(id: Long) {
        val picked = state.value.editId?.let { db.user().observeMarks(it, "favorite").first() }.orEmpty()
        val channels = db.channels().observe(id, app.session.showLocked.first()).first()
        state.update { it.copy(step = SetupStep.RESULT, source = db.sources().get(id), counts = db.sources().observeCounts(id).first(), channels = channels, picked = picked, query = "") }
    }

    fun toggle(key: String) = state.update { it.copy(picked = if (key in it.picked) it.picked - key else it.picked + key) }

    fun finish() {
        val id = draft ?: return
        val s = state.value
        draft = null
        app.container.scope.launch {
            val target = repo.commit(id, s.editId)
            repo.setFavorites(target, s.picked)
            app.finishSetup(target, s.epgLater)
        }
    }
}

@Composable
fun SetupScreen(app: AppViewModel, arg: String) {
    val model = viewModel(key = "setup:$arg") { SetupViewModel(app, arg) }
    val s by model.state.collectAsStateWithLifecycle()
    val leave = arg.isNotEmpty()
    val back = { if (!model.back() && leave) { model.cancel(); model.state.value = SetupState(); app.back() } }
    BackHandler(leave || s.step != SetupStep.METHOD) { back() }
    LaunchedEffect(arg) { if (arg.startsWith("edit:") && s.step == SetupStep.METHOD) model.reload(arg) }
    when (s.step) {
        SetupStep.METHOD -> Methods(app, s, model, leave, back)
        SetupStep.FORM -> Form(s, model, back)
        SetupStep.CHECK -> Wizard(3, stringResource(R.string.checking), stringResource(R.string.checking_text), back, footer = {
            if (s.stage == ImportStage.EPG) Secondary(stringResource(R.string.epg_later), R.drawable.ic_calendar_days, Modifier.fillMaxWidth(), onClick = model::epgLater)
            Secondary(stringResource(R.string.cancel), R.drawable.ic_x, Modifier.fillMaxWidth().initialFocus()) { model.back() }
        }) {
            val steps = listOf(ImportStage.CONNECT to R.string.stage_connect, ImportStage.CHANNELS to R.string.stage_channels, ImportStage.VIDEOS to R.string.stage_videos, ImportStage.EPG to R.string.stage_epg)
            Column(Modifier.padding(top = 8.dp).fillMaxWidth().tile()) { steps.forEach { (stage, text) -> CheckLine(stringResource(text), if (stage == ImportStage.EPG && s.programs > 0) pluralStringResource(R.plurals.programs, s.programs, s.programs) else null, stage < s.stage, stage == s.stage) } }
        }
        SetupStep.ERROR -> Wizard(2, stringResource(when (s.error) { ErrorKind.CREDENTIALS -> R.string.login_failed; ErrorKind.OFFLINE, ErrorKind.DNS, ErrorKind.TIMEOUT, ErrorKind.CONNECT, ErrorKind.TLS, ErrorKind.INSECURE, null -> R.string.no_connection; else -> R.string.not_connected }), stringResource(R.string.error_caption), back, footer = {
            Cta(stringResource(R.string.retry), R.drawable.ic_refresh_cw, Modifier.fillMaxWidth().initialFocus(), onClick = model::check)
        }) {
            val e = s.error ?: ErrorKind.UNKNOWN
            Column(Modifier.padding(vertical = 16.dp).fillMaxWidth().tile()) {
                InfoLine(R.drawable.ic_server, stringResource(if (s.type == SourceType.M3U_FILE) R.string.file else R.string.server), if (s.type == SourceType.M3U_FILE) s.fileName ?: stringResource(R.string.m3u_file) else Urls.parse(s.address)?.host.orEmpty())
                InfoLine(R.drawable.ic_clock_3, stringResource(R.string.status), errorTitle(e), false)
            }
            Note(errorMessage(e))
            if (e == ErrorKind.INSECURE) ToggleRow(stringResource(R.string.insecure_allow), s.insecure, Modifier.padding(top = 10.dp)) { v -> model.edit { it.copy(insecure = v) } }
        }
        SetupStep.RESULT -> Wizard(3, stringResource(R.string.connected), stringResource(R.string.connected_caption), back, footer = {
            Cta(stringResource(R.string.pick_favorites), R.drawable.ic_arrow_right, Modifier.fillMaxWidth().initialFocus()) { model.edit { it.copy(step = SetupStep.FAVORITES) } }
        }) { Result(s) }
        SetupStep.FAVORITES -> FavoritePicker(s, model, back)
    }
}

@Composable
private fun errorTitle(e: ErrorKind) = stringResource(when (e) {
    ErrorKind.TIMEOUT -> R.string.et_timeout; ErrorKind.DNS -> R.string.et_dns; ErrorKind.TLS -> R.string.et_tls; ErrorKind.CREDENTIALS -> R.string.et_credentials; ErrorKind.EXPIRED -> R.string.expired; ErrorKind.BLOCKED -> R.string.status_blocked
    ErrorKind.EMPTY -> R.string.et_empty; ErrorKind.BAD_FILE, ErrorKind.STREAM_NOT_LIST -> R.string.et_file; ErrorKind.FILE_ACCESS -> R.string.et_access; ErrorKind.INVALID_URL -> R.string.et_url; ErrorKind.INSECURE -> R.string.et_insecure; ErrorKind.TOO_LARGE -> R.string.et_large
    ErrorKind.HTTP, ErrorKind.BAD_RESPONSE -> R.string.et_response; else -> R.string.et_connect
})

@Composable
private fun CheckLine(label: String, detail: String?, done: Boolean, active: Boolean) = Row(Modifier.fillMaxWidth().heightIn(min = 50.dp).padding(horizontal = 14.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
    if (active) androidx.compose.material3.CircularProgressIndicator(Modifier.size(18.dp), Sky.accent, 2.dp) else Mark(done)
    Text(label, Modifier.weight(1f), if (done || active) Sky.text else Sky.secondary, style = Type.label); if (detail != null) Sub(detail)
}

// ---- Schritt 1 ----

@Composable
private fun Methods(app: AppViewModel, s: SetupState, model: SetupViewModel, leave: Boolean, back: () -> Unit) {
    val w = LocalWindow.current
    val demoName = stringResource(R.string.demo_mode)
    val methods = listOf(Triple(SourceType.XTREAM, R.drawable.ic_radio_tower, R.string.xtream to R.string.xtream_sub), Triple(SourceType.M3U_URL, R.drawable.ic_link, R.string.m3u_link to R.string.m3u_link_sub), Triple(SourceType.M3U_FILE, R.drawable.ic_folder_open, R.string.m3u_file to R.string.m3u_file_sub))
    val next = { model.edit { it.copy(step = SetupStep.FORM) } }
    Box(Modifier.fillMaxSize().windowInsetsPadding(topInsets)) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = if (w.wide) 52.dp else 22.dp).widthIn(max = 1100.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Brand(if (w.wide) 181.dp else 207.dp, Modifier.padding(top = if (w.wide) 16.dp else 50.dp))
            Heading(stringResource(R.string.welcome), Modifier.padding(top = if (w.wide) 14.dp else 32.dp), Type.hero, maxLines = 2)
            Text(stringResource(R.string.welcome_text), Modifier.padding(top = 6.dp).widthIn(max = 420.dp), Color(0xFFBBC8D8), textAlign = TextAlign.Center)
            val cards: @Composable (Modifier) -> Unit = { m -> methods.forEach { (type, icon, texts) -> MethodCard(icon, texts.first, texts.second, s.type == type, m) { model.edit { it.copy(type = type) } } } }
            if (w.wide) Row(Modifier.fillMaxWidth().padding(vertical = 20.dp), Arrangement.spacedBy(14.dp)) { cards(Modifier.weight(1f)) } else Column(Modifier.fillMaxWidth().padding(top = 28.dp, bottom = 22.dp), Arrangement.spacedBy(13.dp)) { cards(Modifier.fillMaxWidth()) }
            if (w.wide) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { LinkText(stringResource(R.string.demo_watch), icon = R.drawable.ic_circle_play) { app.openDemo(demoName) }; Box(Modifier.weight(1f)); Cta(stringResource(R.string.setup_start), R.drawable.ic_arrow_right, Modifier.initialFocus(), onClick = next) }
            else { Cta(stringResource(R.string.setup_start), R.drawable.ic_arrow_right, Modifier.fillMaxWidth(), onClick = next); LinkText(stringResource(R.string.demo_watch), Modifier.fillMaxWidth().padding(top = 12.dp), R.drawable.ic_circle_play) { app.openDemo(demoName) } }
            Row(Modifier.padding(vertical = 14.dp), Arrangement.spacedBy(9.dp), Alignment.CenterVertically) { Glyph(R.drawable.ic_info, 15.dp, Sky.secondary); Sub(stringResource(R.string.own_access), maxLines = 2) }
        }
        if (leave) IconBtn(R.drawable.ic_arrow_left, R.string.back, 22.dp, modifier = Modifier.padding(8.dp), onClick = back)
    }
}

@Composable
private fun MethodCard(icon: Int, title: Int, sub: Int, on: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val wide = LocalWindow.current.wide
    Box(modifier.heightIn(min = if (wide) 150.dp else 122.dp).tap(role = Role.RadioButton, onClick = onClick).semantics { selected = on }.tile(on).padding(horizontal = 18.dp, vertical = 14.dp)) {
        Column(Modifier.align(Alignment.CenterStart), Arrangement.spacedBy(4.dp)) { SquareIcon(icon, if (wide) 38.dp else 32.dp); Text(stringResource(title), Modifier.padding(top = 4.dp), style = Type.h2); Sub(stringResource(sub), style = Type.label, maxLines = 3) }
        Mark(on, Modifier.align(Alignment.TopEnd))
    }
}

// ---- Gemeinsames Geruest der Schritte 2 bis 4 ----

@Composable
private fun Coast(caption: String, modifier: Modifier) = Box(modifier.clipToBounds().clearAndSetSemantics { }) {
    val wide = LocalWindow.current.wide
    Image(painterResource(R.drawable.leuchtturm), null, Modifier.fillMaxSize(), alignment = androidx.compose.ui.BiasAlignment(0f, if (wide) -.08f else -.2f), contentScale = ContentScale.Crop)
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color(0x8A071524), .39f to Color.Transparent, .55f to Color(0x240B101B), .97f to Color(0xF50B101B))))
    Column(Modifier.fillMaxSize().windowInsetsPadding(if (wide) topInsets.only(WindowInsetsSides.Vertical + WindowInsetsSides.Start) else WindowInsets.statusBars).padding(horizontal = if (wide) 28.dp else 22.dp, vertical = if (wide) 26.dp else 18.dp)) {
        Brand(if (wide) 154.dp else 134.dp); Box(Modifier.weight(1f))
        Text(stringResource(R.string.claim_1), style = Type.hero.copy(fontSize = if (wide) 28.sp else 26.sp, lineHeight = 31.sp)); Text(stringResource(R.string.claim_2), color = Sky.accent, style = Type.hero.copy(fontSize = if (wide) 28.sp else 26.sp, lineHeight = 31.sp))
        Text(caption, Modifier.padding(top = 7.dp), Color(0xFFD9E8F4), style = Type.label.copy(lineHeight = 20.sp), maxLines = 3, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun WizardHead(step: Int, title: String, back: () -> Unit, start: Boolean = false) = Row(Modifier.fillMaxWidth().heightIn(min = if (LocalWindow.current.wide) 55.dp else 68.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
    IconBtn(R.drawable.ic_arrow_left, R.string.back, 20.dp, modifier = Modifier.offset(x = (-14).dp).then(if (start) Modifier.initialFocus() else Modifier), onClick = back)
    Heading(title, Modifier.weight(1f).offset(x = (-20).dp), Type.h1.copy(fontSize = 20.5.sp), maxLines = 2)
    val description = stringResource(R.string.step_of, step)
    Row(Modifier.clearAndSetSemantics { contentDescription = description }, Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Sub("$step / 4"); Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) { repeat(4) { i -> Box(Modifier.size(if (LocalWindow.current.wide) 18.dp else 11.dp, 3.dp).background(if (i < step) Sky.accent else Color(0xFF31425A), CircleShape)) } }
    }
}

/** Quer steht das Bild links, hoch ueber dem Inhalt. Die Schaltflaechen bleiben unten sichtbar. */
@Composable
private fun WizardFrame(caption: String, footer: @Composable ColumnScope.() -> Unit, body: @Composable (Modifier, PaddingValues, @Composable () -> Unit) -> Unit) {
    val w = LocalWindow.current
    if (w.wide) Row(Modifier.fillMaxSize()) {
        Coast(caption, Modifier.width(w.width * .378f).fillMaxHeight())
        Column(Modifier.weight(1f).fillMaxHeight().windowInsetsPadding(safeInsets.only(WindowInsetsSides.Vertical + WindowInsetsSides.End)).padding(top = 10.dp, bottom = 14.dp)) {
            body(Modifier.weight(1f), PaddingValues(horizontal = 34.dp)) { }
            Column(Modifier.padding(horizontal = 34.dp).padding(top = 8.dp), Arrangement.spacedBy(8.dp), content = footer)
        }
    } else Column(Modifier.fillMaxSize().imePadding()) {
        body(Modifier.weight(1f), PaddingValues(horizontal = 20.dp)) { Coast(caption, Modifier.fillMaxWidth().height((w.height * .327f).coerceIn(190.dp, 380.dp))) }
        Column(Modifier.windowInsetsPadding(safeInsets.only(WindowInsetsSides.Bottom)).padding(horizontal = 20.dp).padding(top = 8.dp, bottom = 20.dp), Arrangement.spacedBy(8.dp), content = footer)
    }
}

@Composable
private fun Wizard(step: Int, title: String, caption: String, back: () -> Unit, start: Boolean = false, footer: @Composable ColumnScope.() -> Unit, content: @Composable ColumnScope.() -> Unit) = WizardFrame(caption, footer) { modifier, padding, header ->
    Column(modifier.verticalScroll(rememberScrollState())) { header(); Column(Modifier.padding(padding).padding(top = if (LocalWindow.current.wide) 0.dp else 10.dp, bottom = 8.dp)) { WizardHead(step, title, back, start); content() } }
}

// ---- Schritt 2 ----

@Composable
private fun Form(s: SetupState, model: SetupViewModel, back: () -> Unit) {
    val context = LocalContext.current
    var help by rememberSaveable { mutableStateOf(false) }
    var show by rememberSaveable { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            // Nicht jeder Anbieter erlaubt dauerhaften Zugriff. Die eingelesenen Daten bleiben trotzdem gespeichert.
            runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            val name = runCatching { context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null } }.getOrNull()
            model.edit { it.copy(file = uri.toString(), fileName = name ?: uri.lastPathSegment) }
        }
    }
    // Fernsehgeraete bringen oft keine Dateiauswahl mit.
    val pick = { runCatching { picker.launch(arrayOf("*/*")) }.onFailure { model.state.update { it.copy(invalid = "picker") } }; Unit }
    val xtream = s.type == SourceType.XTREAM; val local = s.type == SourceType.M3U_FILE
    Wizard(
        2, stringResource(if (xtream) R.string.xtream else R.string.m3u_playlist), stringResource(if (xtream) R.string.xtream_caption else R.string.m3u_caption), back, start = true,
        footer = {
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(9.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) { Glyph(R.drawable.ic_lock_keyhole, 14.dp, Sky.secondary); Sub(stringResource(if (xtream && !s.remember) R.string.not_stored_note else R.string.stored_note), maxLines = 2) }
            if (local && s.file == null) Cta(stringResource(R.string.file_pick), R.drawable.ic_folder_open, Modifier.fillMaxWidth(), onClick = pick)
            else Cta(stringResource(if (xtream) R.string.login_sync else R.string.import_list), R.drawable.ic_arrow_right, Modifier.fillMaxWidth().testTag("submit"), onClick = model::check)
        },
    ) {
        val wide = LocalWindow.current.wide
        val nameField: @Composable () -> Unit = { Field(stringResource(R.string.list_name), R.drawable.ic_list_video, s.name, { v -> model.edit { it.copy(name = v.take(60)) } }, placeholder = stringResource(R.string.default_list_name), keyboard = KeyboardOptions(KeyboardCapitalization.Sentences, imeAction = ImeAction.Next)) }
        @Composable fun problem(key: String, text: Int) { if (s.invalid == key) Sub(stringResource(text), Modifier.padding(top = 5.dp), Sky.warn, 3) }
        val uri = KeyboardOptions(KeyboardCapitalization.None, false, KeyboardType.Uri, ImeAction.Next)
        if (xtream) {
            nameField()
            Field(stringResource(R.string.server_url), R.drawable.ic_server, s.server, { v -> model.edit { it.copy(server = v) } }, placeholder = stringResource(R.string.server_hint), keyboard = uri)
            problem("server", R.string.err_url)
            val userField: @Composable (Modifier) -> Unit = { m -> Field(stringResource(R.string.username), R.drawable.ic_user_round, s.user, { v -> model.edit { it.copy(user = v) } }, m, keyboard = KeyboardOptions(KeyboardCapitalization.None, false, KeyboardType.Text, ImeAction.Next)) }
            val passField: @Composable (Modifier) -> Unit = { m -> Field(stringResource(R.string.password), R.drawable.ic_lock_keyhole, s.password, { v -> model.edit { it.copy(password = v) } }, m, if (s.hasStoredPassword) stringResource(R.string.unchanged) else "", KeyboardOptions(KeyboardCapitalization.None, false, KeyboardType.Password, ImeAction.Done), transform = if (show) VisualTransformation.None else PasswordVisualTransformation()) { IconBtn(if (show) R.drawable.ic_eye_off else R.drawable.ic_eye, if (show) R.string.password_hide else R.string.password_show, 16.dp) { show = !show } } }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { userField(Modifier.weight(1f)); passField(Modifier.weight(1f)) }
            problem("user", R.string.missing_user); problem("password", R.string.missing_password)
            InsecureChoice(s, model)
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                val state = stringResource(if (s.remember) R.string.on else R.string.off)
                Row(Modifier.heightIn(min = 48.dp).tap(role = Role.Switch) { model.edit { it.copy(remember = !it.remember) } }.semantics(mergeDescendants = true) { stateDescription = state }, Arrangement.spacedBy(10.dp), Alignment.CenterVertically) { Toggle(s.remember); Text(stringResource(R.string.remember_login), style = Type.label) }
                Box(Modifier.weight(1f)); LinkText(stringResource(R.string.connection_help)) { help = !help }
            }
            if (help) Note(stringResource(R.string.connection_help_text))
        } else {
            if (s.editId == null) Row(Modifier.padding(vertical = 4.dp), Arrangement.spacedBy(7.dp)) { Chip(stringResource(R.string.m3u_link), !local) { model.edit { it.copy(type = SourceType.M3U_URL) } }; Chip(stringResource(R.string.local_file), local) { model.edit { it.copy(type = SourceType.M3U_FILE) } } }
            if (local) {
                Column(Modifier.fillMaxWidth().heightIn(min = 104.dp).tap(onClick = pick).tile().drawWithContent { drawContent(); drawRoundRect(Color(0x7770C5FF), cornerRadius = CornerRadius(12.dp.toPx()), style = Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 7f)))) }.padding(16.dp), Arrangement.spacedBy(5.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
                    Glyph(if (s.file != null) R.drawable.ic_circle_check else R.drawable.ic_folder_open, 24.dp, Sky.accent)
                    Text(if (s.file != null) s.fileName ?: stringResource(R.string.file_current) else stringResource(R.string.file_choose), color = Sky.accent, style = Type.bodyBold, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                    Sub(stringResource(if (s.file != null) R.string.file_other else R.string.file_types))
                }
                problem("file", R.string.file_choose); problem("picker", R.string.file_no_picker)
            } else { Field(stringResource(R.string.m3u_url), R.drawable.ic_link, s.url, { v -> model.edit { it.copy(url = v) } }, placeholder = stringResource(R.string.m3u_hint), keyboard = uri); problem("url", R.string.err_url) }
            Field(stringResource(R.string.xmltv_optional), R.drawable.ic_calendar_days, s.epg, { v -> model.edit { it.copy(epg = v) } }, placeholder = stringResource(R.string.xmltv_hint), keyboard = uri); problem("epg", R.string.err_url)
            nameField()
            InsecureChoice(s, model)
        }
        if (wide) Box(Modifier.height(4.dp))
    }
}

@Composable
private fun InsecureChoice(s: SetupState, model: SetupViewModel) {
    if (s.isHttp) ToggleRow(stringResource(R.string.insecure_allow), s.insecure, Modifier.padding(top = 10.dp), stringResource(R.string.insecure_text)) { v -> model.edit { it.copy(insecure = v) } }
    if (s.invalid == "insecure") Sub(stringResource(R.string.insecure_needed), Modifier.padding(top = 5.dp), Sky.warn, 3)
}

// ---- Schritt 3 ----

@Composable
private fun Result(s: SetupState) {
    val c = s.counts ?: return
    Column(Modifier.padding(top = 8.dp, bottom = 13.dp).fillMaxWidth().tile()) {
        InfoLine(R.drawable.ic_list_video, stringResource(R.string.playlist), s.source?.name.orEmpty())
        InfoLine(R.drawable.ic_tv_minimal_play, stringResource(R.string.nav_live), pluralStringResource(R.plurals.channels, c.live, c.live))
        InfoLine(R.drawable.ic_calendar_days, stringResource(R.string.guide), when { s.epgLater -> stringResource(R.string.epg_pending); c.withEpg > 0 -> stringResource(R.string.epg_of, c.withEpg, c.live); else -> stringResource(R.string.no_data) })
        InfoLine(R.drawable.ic_clapperboard, stringResource(R.string.library), if (c.movies + c.series > 0) libraryText(c.movies, c.series) else stringResource(R.string.no_data), s.type == SourceType.XTREAM)
        if (s.type == SourceType.XTREAM) InfoLine(R.drawable.ic_calendar_clock, stringResource(R.string.remaining), validityText(validityOf(s.source, System.currentTimeMillis())), false)
    }
    val missing = c.live - c.withEpg
    Note(when {
        s.epgLater -> stringResource(R.string.epg_pending_note)
        s.epgError != null -> stringResource(R.string.epg_failed, errorMessage(s.epgError))
        c.withEpg == 0 -> stringResource(R.string.epg_add_later)
        missing > 0 -> pluralStringResource(R.plurals.channels_without_epg, missing, missing)
        else -> stringResource(R.string.epg_complete)
    })
    val skipped = s.source?.skippedEntries ?: 0
    if (skipped > 0) Note(pluralStringResource(R.plurals.skipped, skipped, skipped), Modifier.padding(top = 8.dp), R.drawable.ic_triangle_alert, Sky.warn)
}

// ---- Schritt 4 ----

@Composable
private fun FavoritePicker(s: SetupState, model: SetupViewModel, back: () -> Unit) = WizardFrame(stringResource(R.string.favorites_caption), footer = {
    Cta(stringResource(if (s.picked.isEmpty()) R.string.finish_without else R.string.finish), R.drawable.ic_check, Modifier.fillMaxWidth(), onClick = model::finish)
}) { modifier, padding, header ->
    val shown = androidx.compose.runtime.remember(s.channels, s.query) { if (s.query.isBlank()) s.channels else s.channels.filter { it.name.contains(s.query.trim(), true) } }
    val w = LocalWindow.current
    val side = if (w.wide) 34.dp else 20.dp
    Column(modifier) {
        header()
        Column(Modifier.padding(padding)) {
            WizardHead(4, stringResource(R.string.your_favorites), back, start = true)
            Field(stringResource(R.string.channel_search), R.drawable.ic_search, s.query, { v -> model.edit { it.copy(query = v) } }, placeholder = stringResource(R.string.channel_search), showLabel = false)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { Sub(pluralStringResource(R.plurals.selected, s.picked.size, s.picked.size), Modifier.weight(1f)); if (s.picked.isNotEmpty()) LinkText(stringResource(R.string.clear_selection)) { model.edit { it.copy(picked = emptyList()) } } else Box(Modifier.height(48.dp)) }
        }
        LazyVerticalGrid(GridCells.Adaptive(105.dp), Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(start = side, end = side, bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (shown.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) { Sub(stringResource(if (s.channels.isEmpty()) R.string.no_channels else R.string.search_none_title), Modifier.padding(12.dp), maxLines = 3) }
            items(shown, key = { it.key }) { c ->
                val on = c.key in s.picked
                Box(Modifier.heightIn(min = if (w.wide) 73.dp else 90.dp).tap(role = Role.Checkbox) { model.toggle(c.key) }.semantics(mergeDescendants = true) { selected = on }.tile(on).padding(7.dp), Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) { ChannelLogo(c); Sub(c.name, align = TextAlign.Center) }
                    Mark(on, Modifier.align(Alignment.TopEnd))
                }
            }
        }
    }
}
