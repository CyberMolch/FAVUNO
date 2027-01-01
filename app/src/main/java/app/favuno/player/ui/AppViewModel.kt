package app.favuno.player.ui

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.room.withTransaction
import app.favuno.player.AppContainer
import app.favuno.player.data.ImportStage
import app.favuno.player.data.Playable
import app.favuno.player.data.db.MarkEntity
import app.favuno.player.data.db.SourceType
import app.favuno.player.data.net.ErrorKind
import app.favuno.player.data.net.SourceException
import app.favuno.player.domain.Validity
import app.favuno.player.work.RefreshWorker
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Unteransichten. [full]: ohne Navigationsleiste. [locked]: verlangt bei aktivem Jugendschutz die PIN. */
enum class Screen(val full: Boolean = false, val locked: Boolean = false) {
    SETUP(full = true, locked = true), PLAYER(full = true), DETAIL, ACCOUNT, SOURCES(locked = true), LIST, EVENT, REMINDERS, HELP, LICENSES, PARENTAL(locked = true),
    PLAYER_PREFS, HIDDEN, AUDIO, DATA(locked = true), SEARCH,
}

data class Route(val screen: Screen, val arg: String = "") {
    fun encode() = "${screen.name}|$arg"
    companion object { fun decode(s: String) = Screen.entries.firstOrNull { it.name == s.substringBefore('|') }?.let { Route(it, s.substringAfter('|')) } }
}

enum class Tab { HOME, LIVE, EPG, FILMS, SERIES, PREFS }
enum class Phase { LOADING, SETUP, MAIN }

fun validityOf(source: app.favuno.player.data.db.SourceEntity?, now: Long): Validity = when (source?.type) {
    SourceType.XTREAM -> Validity.of(source.accountStatus, source.expiresAt, now)
    SourceType.DEMO -> Validity.Demo
    else -> Validity.PlaylistOnly
}

@OptIn(ExperimentalCoroutinesApi::class)
class AppViewModel(val container: AppContainer, private val saved: SavedStateHandle) : ViewModel() {
    val session = container.session
    val playback = container.playback

    val phase = MutableStateFlow(Phase.LOADING)
    val tab: StateFlow<Int> = saved.getStateFlow("tab", 0)
    val stack: StateFlow<List<Route>> = saved.getStateFlow("stack", arrayListOf<String>()).map { l -> l.mapNotNull(Route::decode) }.stateIn(viewModelScope, SharingStarted.Eagerly, saved.get<ArrayList<String>>("stack")?.mapNotNull(Route::decode).orEmpty())
    val channelKey: StateFlow<String?> = saved.getStateFlow("channel", null)
    /** 0 = Senderliste, 1 = Tages-EPG */
    val liveMode: StateFlow<Int> = saved.getStateFlow("mode", 1)

    val clock: StateFlow<Long> = session.clock.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), container.now())
    val validity: StateFlow<Validity> = combine(session.source, clock) { s, t -> validityOf(s, t) }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), Validity.Unknown)
    val settings = session.settings
    val reminderKeys = container.db.user().observeReminders(0).map { l -> l.mapTo(HashSet()) { Triple(it.sourceId, it.channelKey, it.start) } as Set<Triple<Long, String, Long>> }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet())
    val favorites: StateFlow<List<String>> = session.sourceId.flatMapLatest { if (it == null) flowOf(emptyList()) else container.db.user().observeMarks(it, "favorite") }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val pinRequest = MutableStateFlow<(() -> Unit)?>(null)
    val message = MutableStateFlow<Int?>(null)

    /** Laufende Aktualisierung und ihr Ergebnis, gemeinsam fuer Konto, Listen und EPG & Daten. */
    data class RefreshState(val sourceId: Long? = null, val stage: ImportStage? = null, val error: ErrorKind? = null)
    val refresh = MutableStateFlow(RefreshState())

    init {
        viewModelScope.launch {
            container.sources.discardDrafts()
            val settings = container.settings.current()
            val sources = container.db.sources().all()
            val active = sources.firstOrNull { it.id == settings.activeSource } ?: sources.firstOrNull()
            if (active == null) { phase.value = Phase.SETUP; return@launch }
            if (active.id != settings.activeSource) container.settings.update { it.copy(activeSource = active.id) }
            session.source.first { it?.id == active.id }
            phase.value = Phase.MAIN
            // Abgelaufene oder ungueltige Zugaenge fuehren gezielt zum Konto.
            if (active.type == SourceType.XTREAM && stack.value.isEmpty()) {
                val error = if (container.sources.secret(active) == null) ErrorKind.SECRET_MISSING else runCatching { container.sources.refreshAccount(active.id) }.exceptionOrNull().let { (it as? SourceException)?.kind }
                val state = validityOf(container.db.sources().get(active.id), container.now())
                if (error == ErrorKind.SECRET_MISSING || error == ErrorKind.CREDENTIALS || state is Validity.Expired || state is Validity.Problem) {
                    refresh.value = RefreshState(active.id, null, error)
                    if (stack.value.isEmpty()) go(Route(Screen.ACCOUNT))
                }
            }
        }
    }

    private fun setStack(routes: List<Route>) { saved["stack"] = ArrayList(routes.map { it.encode() }) }
    fun go(route: Route) { if (current().lastOrNull() != route) setStack(current() + route) }
    fun go(screen: Screen, arg: String = "") = go(Route(screen, arg))
    private fun current() = saved.get<ArrayList<String>>("stack").orEmpty().mapNotNull(Route::decode)
    fun back() { setStack(current().dropLast(1)) }
    fun openTab(t: Tab) { setStack(emptyList()); saved["tab"] = t.ordinal }
    fun setTab(index: Int) { saved["tab"] = index }
    /** Live-TV ueber Startseite oder Menue: immer mit der Senderliste. */
    fun openLiveList() { setLiveMode(0); openTab(Tab.LIVE) }
    fun setLiveMode(mode: Int) { saved["mode"] = mode }

    fun selectChannel(key: String) { saved["channel"] = key }
    fun openChannel(key: String) { selectChannel(key); saved["mode"] = 1; openTab(Tab.LIVE) }

    fun openPlayer(item: Playable, fromStart: Boolean = false) { playback.play(item, fromStart); go(Screen.PLAYER, item.key) }

    /** Startet anhand des gespeicherten Schluessels, etwa nach Prozessende oder aus „Weiterschauen". Der Jugendschutz gilt auch hier. */
    fun playKey(key: String) = viewModelScope.launch {
        val item = resolve(key)
        if (item == null) { if (current().lastOrNull()?.screen == Screen.PLAYER) back(); message.value = app.favuno.player.R.string.not_available } else playback.play(item)
    }
    fun openKey(key: String) = viewModelScope.launch { resolve(key)?.let { openPlayer(it) } ?: run { message.value = app.favuno.player.R.string.not_available } }

    suspend fun resolve(key: String): Playable? {
        val (id, show) = session.gate.first()
        val db = container.db
        return when {
            key.startsWith("live:") -> db.channels().find(id, key, show)?.let { Playable.Live(it) }
            key.startsWith("movie:") -> db.media().observe(id, key, show).first()?.let { Playable.Movie(it) }
            else -> db.media().episode(id, key)?.let { e -> db.media().observe(id, e.seriesKey, show).first()?.let { Playable.Episode(it, e) } }
        }
    }

    fun withPin(then: () -> Unit) { if (settings.value?.parental == true && !session.unlocked.value) pinRequest.value = then else then() }

    fun toggleFavorite(key: String) = viewModelScope.launch {
        val id = session.source.value?.id ?: return@launch
        val dao = container.db.user()
        if (dao.isMarked(id, "favorite", key)) dao.unmark(id, "favorite", key) else dao.mark(MarkEntity(id, "favorite", key, container.now()))
    }

    /** Blendet Sender oder Kategorien ([kind] aus [MarkEntity]) der aktiven Liste aus oder wieder ein. */
    fun setHidden(kind: String, keys: List<String>, hidden: Boolean, notify: Boolean = false) = viewModelScope.launch {
        val id = session.source.value?.id ?: return@launch
        val dao = container.db.user()
        if (hidden) dao.markAll(keys.map { MarkEntity(id, kind, it, container.now()) }) else container.db.withTransaction { keys.forEach { dao.unmark(id, kind, it) } }
        if (notify) message.value = app.favuno.player.R.string.hidden_done
    }

    suspend fun activate(id: Long) {
        if (container.settings.current().activeSource != id) { playback.stop(); saved["channel"] = null; container.settings.update { it.copy(activeSource = id) } }
        session.source.first { it?.id == id }
        phase.value = Phase.MAIN
    }

    fun openDemo(name: String) = viewModelScope.launch {
        activate(container.sources.openDemo(name))
        openTab(Tab.HOME)
    }

    fun openReminder(reminderId: Long) = viewModelScope.launch {
        phase.first { it != Phase.LOADING }
        val item = container.db.user().reminder(reminderId) ?: return@launch
        activate(item.sourceId)
        // Ausgeblendete Sender fehlen in der Live-Ansicht. Wer eine Erinnerung antippt, will sie trotzdem sehen.
        val open = suspend { if (container.db.channels().observe(item.sourceId, true).first().any { it.key == item.channelKey }) openChannel(item.channelKey) else openKey(item.channelKey) }
        if (container.db.channels().find(item.sourceId, item.channelKey, session.showLocked.first()) != null) open()
        else if (container.db.channels().find(item.sourceId, item.channelKey, true) != null) withPin { viewModelScope.launch { open() } }
        else message.value = app.favuno.player.R.string.not_available
    }

    fun refresh(id: Long, epgOnly: Boolean = false) {
        if (refresh.value.stage != null) return
        refresh.value = RefreshState(id, if (epgOnly) ImportStage.EPG else ImportStage.CONNECT)
        container.scope.launch {
            refresh.value = try {
                if (epgOnly) container.sources.importEpg(id) else container.sources.refresh(id) { s -> refresh.value = RefreshState(id, s) }
                RefreshState(id)
            } catch (e: SourceException) { RefreshState(id, null, e.kind) }
        }
    }

    fun deleteSource(id: Long) = viewModelScope.launch {
        container.reminders.cancelFor(id)
        val wasActive = container.settings.current().activeSource == id
        if (wasActive) playback.stop()
        val next = container.db.sources().all().firstOrNull { it.id != id }
        if (wasActive && next != null) activate(next.id)
        if (next == null) { container.settings.update { it.copy(activeSource = null) }; openTab(Tab.HOME); phase.value = Phase.SETUP }
        container.sources.delete(id)
    }

    fun finishSetup(id: Long, loadEpgLater: Boolean) = viewModelScope.launch {
        activate(id)
        if (loadEpgLater) RefreshWorker.epgNow(container.context, id)
        openTab(Tab.HOME)
    }

    fun save(change: (app.favuno.player.data.prefs.Settings) -> app.favuno.player.data.prefs.Settings) = viewModelScope.launch { container.settings.update(change); playback.applySettings() }
}
