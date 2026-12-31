package app.favuno.player.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyHorizontalGrid
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.paging.LoadState
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.cachedIn
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import app.favuno.player.R
import app.favuno.player.data.Playable
import app.favuno.player.data.db.ChannelEntity
import app.favuno.player.data.db.EpisodeEntity
import app.favuno.player.data.db.MarkEntity
import app.favuno.player.data.db.MediaEntity
import app.favuno.player.data.db.MediaKind
import app.favuno.player.data.db.MediaRow
import app.favuno.player.data.db.ProgressEntity
import app.favuno.player.data.net.ErrorKind
import app.favuno.player.data.net.SourceException
import app.favuno.player.domain.SearchTerms
import app.favuno.player.ui.AppViewModel
import app.favuno.player.ui.Formats
import app.favuno.player.ui.Screen
import app.favuno.player.ui.components.Art
import app.favuno.player.ui.components.ChannelLogo
import app.favuno.player.ui.components.Chip
import app.favuno.player.ui.components.ChipRow
import app.favuno.player.ui.components.Cta
import app.favuno.player.ui.components.Empty
import app.favuno.player.ui.components.Field
import app.favuno.player.ui.components.Framed
import app.favuno.player.ui.components.Glyph
import app.favuno.player.ui.components.Heading
import app.favuno.player.ui.components.IconBtn
import app.favuno.player.ui.components.LinkText
import app.favuno.player.ui.components.Loading
import app.favuno.player.ui.components.Note
import app.favuno.player.ui.components.Secondary
import app.favuno.player.ui.components.Sub
import app.favuno.player.ui.components.TopBar
import app.favuno.player.ui.components.TrackBar
import app.favuno.player.ui.components.initialFocus
import app.favuno.player.ui.components.keepHorizontalScroll
import app.favuno.player.ui.components.tap
import app.favuno.player.ui.components.tile
import app.favuno.player.ui.theme.LocalTv
import app.favuno.player.ui.theme.LocalWindow
import app.favuno.player.ui.theme.Sky
import app.favuno.player.ui.theme.Type
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@OptIn(ExperimentalCoroutinesApi::class)
class CatalogViewModel(app: AppViewModel, private val kind: MediaKind) : ViewModel() {
    private val db = app.container.db
    val category = MutableStateFlow<String?>(null)
    val categories = app.session.gate.flatMapLatest { (id, show) -> db.media().observeCategories(id, kind, show) }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    val items: Flow<PagingData<MediaRow>> = combine(app.session.gate, category) { g, c -> g to c }.flatMapLatest { (g, c) ->
        Pager(PagingConfig(60, enablePlaceholders = true, initialLoadSize = 120)) { db.media().paging(g.first, kind, c, g.second) }.flow
    }.cachedIn(viewModelScope)
    val resume = app.session.gate.flatMapLatest { (id, show) -> db.user().observeContinue(id, show) }.map { l -> l.firstOrNull { it.media.kind == kind } }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
}

@Composable
fun CatalogScreen(app: AppViewModel, series: Boolean) {
    val kind = if (series) MediaKind.SERIES else MediaKind.MOVIE
    val model = viewModel(key = kind.name) { CatalogViewModel(app, kind) }
    val categories by model.categories.collectAsStateWithLifecycle()
    val category by model.category.collectAsStateWithLifecycle()
    val resume by model.resume.collectAsStateWithLifecycle()
    val items = model.items.collectAsLazyPagingItems()
    val grid = rememberLazyGridState()
    val w = LocalWindow.current
    Column(Modifier.fillMaxSize()) {
        val resumeText = resume?.let { r -> stringResource(R.string.continue_with, r.media.title + if (r.season != null) " · " + stringResource(R.string.episode_short, r.season!!, r.number!!) else "") }
        TopBar(stringResource(if (series) R.string.nav_series else R.string.nav_films), modifier = Modifier.padding(horizontal = w.pad)) {
            if (w.wide && resumeText != null) LinkText(resumeText, Modifier.weight(1.6f, false), R.drawable.ic_play_fill) { app.openKey(resume!!.itemKey) }
            IconBtn(R.drawable.ic_bookmark, R.string.watchlist, 20.dp) { app.go(Screen.LIST) }
            IconBtn(R.drawable.ic_search, if (series) R.string.search_series else R.string.search_films) { app.go(Screen.SEARCH, (if (series) SearchScope.SERIES else SearchScope.FILMS).name) }
        }
        val list = categories ?: return@Column
        if (list.isEmpty()) { Empty(if (series) R.drawable.ic_gallery_vertical_end else R.drawable.ic_clapperboard, stringResource(if (series) R.string.no_series_title else R.string.no_films_title), stringResource(R.string.no_library_text), Modifier.weight(1f)); return@Column }
        if (!w.wide && resumeText != null) Row(Modifier.padding(horizontal = w.pad).fillMaxWidth().heightIn(min = 48.dp).tap { app.openKey(resume!!.itemKey) }.background(Color(0xFF182637), androidx.compose.foundation.shape.RoundedCornerShape(10.dp)).padding(horizontal = 14.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) { Glyph(R.drawable.ic_play_fill, 14.dp, Sky.accent); Text(resumeText, color = Sky.accent, style = Type.labelBold, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        val named = list.filter { it.name.isNotEmpty() }
        if (named.isNotEmpty()) ChipRow(Modifier.padding(horizontal = w.pad)) { Chip(stringResource(R.string.all), category == null) { model.category.value = null }; named.forEach { c -> Chip(c.name, c.name == category) { model.category.value = c.name } } }
        LaunchedEffect(list) { if (category != null && list.none { it.name == category }) model.category.value = null }
        PosterGrid(grid, Modifier.weight(1f).padding(top = 6.dp)) {
            items(items.itemCount, key = items.itemKey { it.media.key }) { i -> Poster(items[i]) { app.go(Screen.DETAIL, it) } }
        }
    }
}

/** Quer eine waagerechte Reihe mit fuenf sichtbaren Postern, hoch und auf Tablets ein Raster. */
@Composable
private fun PosterGrid(state: LazyGridState, modifier: Modifier, content: androidx.compose.foundation.lazy.grid.LazyGridScope.() -> Unit) {
    val w = LocalWindow.current
    if (w.wide && !w.tall) LazyHorizontalGrid(GridCells.Fixed(1), modifier.fillMaxWidth().keepHorizontalScroll(), state, PaddingValues(horizontal = w.pad), horizontalArrangement = Arrangement.spacedBy(12.dp), content = content)
    else LazyVerticalGrid(GridCells.Fixed(if (w.wide) 5 else (w.width / 150.dp).toInt().coerceIn(3, 6)), modifier.fillMaxWidth(), state, PaddingValues(start = w.pad, end = w.pad, bottom = 24.dp), horizontalArrangement = Arrangement.spacedBy(if (w.wide) 12.dp else 10.dp), verticalArrangement = Arrangement.spacedBy(18.dp), content = content)
}

@Composable
private fun Poster(row: MediaRow?, strip: Boolean = LocalWindow.current.run { wide && !tall }, onClick: (String) -> Unit) {
    val w = LocalWindow.current
    Column(Modifier.then(if (strip) Modifier.width((w.width - 96.dp) / 5).fillMaxHeight() else Modifier.fillMaxWidth()).tap { row?.let { onClick(it.media.key) } }.semantics(mergeDescendants = true) { }) {
        Framed((if (strip) Modifier.weight(1f).heightIn(max = 240.dp) else Modifier.aspectRatio(.68f)).fillMaxWidth()) {
            Art(row?.media?.poster, Modifier.fillMaxSize(), if (row?.media?.kind == MediaKind.SERIES) R.drawable.ic_gallery_vertical_end else R.drawable.ic_clapperboard)
            if (row?.positionMs != null && (row.durationMs ?: 0) > 0) TrackBar(row.positionMs.toFloat() / row.durationMs!!, Modifier.align(Alignment.BottomStart).fillMaxWidth())
        }
        Text(row?.media?.title.orEmpty(), Modifier.padding(top = 8.dp), style = if (w.wide) Type.h3 else Type.labelBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Sub(listOfNotNull(row?.media?.category?.ifEmpty { null }, row?.media?.year).joinToString(" · "), Modifier.padding(top = 2.dp, bottom = 6.dp))
    }
}

// ---- Merkliste und Suche ----

@OptIn(ExperimentalCoroutinesApi::class)
class WatchlistViewModel(app: AppViewModel) : ViewModel() {
    val items = app.session.gate.flatMapLatest { (id, show) -> app.container.db.media().observeWatchlist(id, show) }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
}

@Composable
fun WatchlistScreen(app: AppViewModel) {
    val model = viewModel { WatchlistViewModel(app) }
    val items by model.items.collectAsStateWithLifecycle()
    val grid = rememberLazyGridState()
    Column(Modifier.fillMaxSize()) {
        TopBar(stringResource(R.string.watchlist), app::back, Modifier.padding(horizontal = LocalWindow.current.pad)) { IconBtn(R.drawable.ic_search, R.string.search) { app.go(Screen.SEARCH) } }
        val list = items ?: return@Column
        if (list.isEmpty()) Empty(R.drawable.ic_bookmark, stringResource(R.string.watchlist_empty_title), stringResource(R.string.watchlist_empty_text), Modifier.weight(1f))
        else PosterGrid(grid, Modifier.weight(1f)) { items(list, key = { it.media.key }) { Poster(it) { key -> app.go(Screen.DETAIL, key) } } }
    }
}

enum class SearchScope(val label: Int) { ALL(R.string.all), LIVE(R.string.nav_live), FILMS(R.string.nav_films), SERIES(R.string.nav_series) }

@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
class SearchViewModel(app: AppViewModel, start: SearchScope, private val saved: androidx.lifecycle.SavedStateHandle) : ViewModel() {
    data class Result(val query: String = "", val channels: List<ChannelEntity> = emptyList(), val films: List<MediaRow> = emptyList(), val series: List<MediaRow> = emptyList())
    val query = saved.getStateFlow("query", "")
    val scope = saved.getStateFlow("scope", start)
    fun setQuery(q: String) { saved["query"] = q }
    fun setScope(s: SearchScope) { saved["scope"] = s }
    fun reset(start: SearchScope) { setQuery(""); setScope(start) }
    private val db = app.container.db
    val result = combine(app.session.gate, query.debounce { if (it.isBlank()) 0L else 180L }) { g, q -> g to q.trim() }.mapLatest { (g, q) ->
        val t = SearchTerms(q)
        if (t.isEmpty) return@mapLatest Result()
        Result(
            q, db.channels().search(g.first, t.a, t.b, t.c, g.second),
            db.media().search(g.first, MediaKind.MOVIE, t.a, t.b, t.c, t.prefix, g.second), db.media().search(g.first, MediaKind.SERIES, t.a, t.b, t.c, t.prefix, g.second),
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), Result())
}

/** [arg]: Bereich, aus dem die Suche geoeffnet wurde. */
@Composable
fun SearchScreen(app: AppViewModel, arg: String) {
    val start = SearchScope.entries.firstOrNull { it.name == arg } ?: SearchScope.ALL
    val model = viewModel(key = "search:$arg") { SearchViewModel(app, start, createSavedStateHandle()) }
    val query by model.query.collectAsStateWithLifecycle()
    val scope by model.scope.collectAsStateWithLifecycle()
    val r by model.result.collectAsStateWithLifecycle()
    val w = LocalWindow.current
    val tv = LocalTv.current
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    LaunchedEffect(Unit) { if (query.isEmpty()) runCatching { focus.requestFocus() } }
    val grid = rememberLazyGridState()
    LaunchedEffect(r.query, scope) { grid.scrollToItem(0) }
    // Wer durch die Treffer blaettert, braucht die Tastatur nicht mehr.
    LaunchedEffect(grid) { snapshotFlow { grid.isScrollInProgress }.collect { if (it && !tv) keyboard?.hide() } }
    val hint = stringResource(when (scope) { SearchScope.ALL -> R.string.search_hint; SearchScope.LIVE -> R.string.channel_search; SearchScope.FILMS -> R.string.search_films; SearchScope.SERIES -> R.string.search_series })
    val field: @Composable (Modifier) -> Unit = { m ->
        Field(
            stringResource(R.string.search), R.drawable.ic_search, query, model::setQuery, m.focusRequester(focus), hint, KeyboardOptions(imeAction = ImeAction.Search),
            KeyboardActions(onSearch = { keyboard?.hide(); if (tv) focusManager.moveFocus(FocusDirection.Down) }), showLabel = false,
            trailing = if (query.isEmpty()) null else { { IconBtn(R.drawable.ic_x, R.string.clear, 16.dp) { model.setQuery("") } } },
        )
    }
    val leave = { model.reset(start); app.back() }
    BackHandler { leave() }
    Column(Modifier.fillMaxSize().imePadding()) {
        TopBar(stringResource(R.string.search), leave, Modifier.padding(horizontal = w.pad)) { if (w.wide) field(Modifier.width((w.width * .51f).coerceAtMost(560.dp))); IconBtn(R.drawable.ic_bookmark, R.string.watchlist, 20.dp) { app.go(Screen.LIST) } }
        if (!w.wide) field(Modifier.padding(horizontal = w.pad))
        ChipRow(Modifier.padding(horizontal = w.pad)) {
            SearchScope.entries.forEach { o ->
                val count = when (o) { SearchScope.ALL -> 0; SearchScope.LIVE -> r.channels.size; SearchScope.FILMS -> r.films.size; SearchScope.SERIES -> r.series.size }
                Chip(stringResource(o.label) + if (r.query.isNotEmpty() && o != SearchScope.ALL) " · $count" else "", o == scope) { model.setScope(o) }
            }
        }
        val channels = if (scope == SearchScope.ALL || scope == SearchScope.LIVE) r.channels else emptyList()
        val films = if (scope == SearchScope.ALL || scope == SearchScope.FILMS) r.films else emptyList()
        val series = if (scope == SearchScope.ALL || scope == SearchScope.SERIES) r.series else emptyList()
        when {
            query.isBlank() -> Empty(R.drawable.ic_search, stringResource(R.string.search_start_title), stringResource(R.string.search_start_text), Modifier.weight(1f).verticalScroll(rememberScrollState()))
            r.query.isEmpty() -> Loading(modifier = Modifier.weight(1f))
            channels.isEmpty() && films.isEmpty() && series.isEmpty() -> Empty(R.drawable.ic_search, stringResource(R.string.search_none_title), stringResource(R.string.search_none_text, r.query), Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                if (scope != SearchScope.ALL && r.channels.size + r.films.size + r.series.size > 0) Secondary(stringResource(R.string.search_everywhere), R.drawable.ic_search) { model.setScope(SearchScope.ALL) }
            }
            // Eine gemeinsame, senkrecht scrollende Liste: So bleiben Filme und Serien auch bei offener Tastatur erreichbar.
            else -> LazyVerticalGrid(
                GridCells.Fixed(if (w.wide) 5 else (w.width / 150.dp).toInt().coerceIn(3, 6)), Modifier.weight(1f).fillMaxWidth().testTag("searchResults"), grid, PaddingValues(start = w.pad, end = w.pad, bottom = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(if (w.wide) 12.dp else 10.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                fun head(title: Int) = item(key = "head$title", span = { GridItemSpan(maxLineSpan) }) { Heading(stringResource(title), Modifier.padding(top = 8.dp), Type.h2) }
                if (channels.isNotEmpty()) {
                    head(R.string.nav_live)
                    if (scope == SearchScope.LIVE) items(channels, key = { it.key }, span = { GridItemSpan(maxLineSpan) }) { c -> ChannelHit(c, Modifier.fillMaxWidth()) { model.reset(start); app.openChannel(c.key) } }
                    else item(key = "channels", span = { GridItemSpan(maxLineSpan) }) { ChipRow { channels.forEach { c -> ChannelHit(c) { model.reset(start); app.openChannel(c.key) } } } }
                }
                if (films.isNotEmpty()) { head(R.string.nav_films); items(films, key = { it.media.key }) { Poster(it, strip = false) { key -> app.go(Screen.DETAIL, key) } } }
                if (series.isNotEmpty()) { head(R.string.nav_series); items(series, key = { it.media.key }) { Poster(it, strip = false) { key -> app.go(Screen.DETAIL, key) } } }
            }
        }
    }
}

@Composable
private fun ChannelHit(c: ChannelEntity, modifier: Modifier = Modifier, onClick: () -> Unit) =
    Row(modifier.heightIn(min = 52.dp).tap(onClick = onClick).tile().padding(horizontal = 12.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { if (c.logo != null) ChannelLogo(c, width = 40.dp); Text(c.name, style = Type.labelBold, maxLines = 1, overflow = TextOverflow.Ellipsis) }

// ---- Details ----

data class DetailState(val media: MediaEntity? = null, val episodes: List<EpisodeEntity> = emptyList(), val progress: Map<String, ProgressEntity> = emptyMap(), val saved: Boolean = false, val missing: Boolean = false) {
    /** Zuletzt begonnene Folge, sonst die Folge nach der zuletzt beendeten, sonst die erste. */
    val nextEpisode: EpisodeEntity? get() {
        val last = progress.values.maxByOrNull { it.updatedAt } ?: return episodes.firstOrNull()
        val i = episodes.indexOfFirst { it.key == last.key }
        return if (i < 0) episodes.firstOrNull() else if (!last.completed) episodes[i] else episodes.getOrNull(i + 1) ?: episodes[i]
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class DetailViewModel(private val app: AppViewModel, private val key: String) : ViewModel() {
    private val db = app.container.db
    val state = app.session.gate.flatMapLatest { (id, show) ->
        combine(db.media().observe(id, key, show), db.media().observeEpisodes(id, key), db.user().observeProgress(id, key), db.user().observeMarks(id, MarkEntity.WATCHLIST)) { m, e, p, marks -> DetailState(m, e, p.associateBy { it.key }, key in marks, m == null) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), DetailState())
    val error = MutableStateFlow<ErrorKind?>(null)

    init { load() }
    fun load() = viewModelScope.launch {
        error.value = null
        val item = state.map { it.media }.filterNotNull().first()
        try { app.container.sources.loadDetails(item) } catch (e: SourceException) { error.value = e.kind }
    }
    fun toggleSaved() = viewModelScope.launch {
        val m = state.value.media ?: return@launch
        if (state.value.saved) db.user().unmark(m.sourceId, MarkEntity.WATCHLIST, m.key) else db.user().mark(MarkEntity(m.sourceId, MarkEntity.WATCHLIST, m.key, app.container.now()))
    }
}

@Composable
fun DetailScreen(app: AppViewModel, key: String) {
    val model = viewModel(key = "detail:$key") { DetailViewModel(app, key) }
    val s by model.state.collectAsStateWithLifecycle()
    val error by model.error.collectAsStateWithLifecycle()
    val w = LocalWindow.current
    val context = LocalContext.current
    val list = rememberLazyListState()
    var season by rememberSaveable { mutableIntStateOf(-1) }
    Column(Modifier.fillMaxSize().padding(horizontal = w.pad)) {
        TopBar(stringResource(R.string.details), app::back)
        val m = s.media
        if (m == null) { if (s.missing) Empty(R.drawable.ic_info, stringResource(R.string.not_available), stringResource(R.string.not_available_text), Modifier.weight(1f)); return@Column }
        val isSeries = m.kind == MediaKind.SERIES
        val seasons = remember(s.episodes) { s.episodes.map { it.season }.distinct() }
        val next = s.nextEpisode
        val shownSeason = if (season in seasons) season else next?.season ?: seasons.firstOrNull() ?: 1
        val image: @Composable (Modifier) -> Unit = { mod -> Framed(mod) { Art(m.poster, Modifier.fillMaxSize(), if (isSeries) R.drawable.ic_gallery_vertical_end else R.drawable.ic_clapperboard) } }
        val info: @Composable (Modifier) -> Unit = { mod ->
            Column(mod, Arrangement.spacedBy(14.dp)) {
                Heading(m.title, style = Type.h1.copy(fontSize = if (w.wide) 29.sp else 30.sp, lineHeight = 36.sp, letterSpacing = (-1.2).sp), maxLines = 3)
                Sub(listOfNotNull(m.category.ifEmpty { null }, if (isSeries && seasons.isNotEmpty()) pluralStringResource(R.plurals.seasons, seasons.size, seasons.size) else m.durationMin?.let { Formats.duration(context, it) }, m.year, m.rating?.let { stringResource(R.string.rating, it) }).joinToString(" · "), maxLines = 2)
                if (!m.plot.isNullOrBlank()) Text(m.plot, color = Color(0xFFBBC8D8))
                val progress = if (isSeries) next?.let { s.progress[it.key] } else s.progress[m.key]
                val started = progress != null && !progress.completed && progress.positionMs > 0
                androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!isSeries || next != null) Cta(stringResource(if (started) R.string.continue_watching else R.string.play), R.drawable.ic_play, Modifier.initialFocus()) { app.openPlayer(if (isSeries) Playable.Episode(m, next!!) else Playable.Movie(m)) }
                    Secondary(stringResource(if (s.saved) R.string.saved else R.string.save), if (s.saved) R.drawable.ic_bookmark_fill else R.drawable.ic_bookmark, onClick = model::toggleSaved)
                    if (started && !isSeries) Secondary(stringResource(R.string.from_start), R.drawable.ic_skip_back) { app.openPlayer(Playable.Movie(m), fromStart = true) }
                }
                if (isSeries && next != null) Sub(stringResource(R.string.next_episode_line, next.season, next.number, next.title), maxLines = 2)
                error?.let { Note(errorMessage(it), icon = R.drawable.ic_triangle_alert, tint = Sky.warn); Secondary(stringResource(R.string.retry), R.drawable.ic_refresh_cw, onClick = model::load) }
            }
        }
        LazyColumn(Modifier.weight(1f), list, contentPadding = PaddingValues(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item(key = "head") {
                if (w.wide) Row(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 12.dp), Arrangement.spacedBy(30.dp), Alignment.CenterVertically) { image(Modifier.weight(440f).aspectRatio(440f / 280f)); info(Modifier.weight(402f)) }
                else Column(Modifier.padding(top = 12.dp, bottom = 12.dp), Arrangement.spacedBy(24.dp)) { image(Modifier.fillMaxWidth().aspectRatio(376f / 310f)); info(Modifier.fillMaxWidth()) }
            }
            if (isSeries) {
                if (seasons.size > 1) item(key = "seasons") { ChipRow { seasons.forEach { n -> Chip(stringResource(R.string.season, n), n == shownSeason) { season = n } } } }
                if (s.episodes.isEmpty() && !m.detailsLoaded && error == null) item(key = "loading") { Loading(stringResource(R.string.loading_episodes)) }
                if (s.episodes.isEmpty() && m.detailsLoaded) item(key = "none") { Note(stringResource(R.string.no_episodes)) }
                items(s.episodes.filter { it.season == shownSeason }, key = { it.key }) { e -> EpisodeRow(e, m, s.progress[e.key], e.key == next?.key) { app.openPlayer(Playable.Episode(m, e)) } }
            }
        }
    }
}

@Composable
private fun EpisodeRow(e: EpisodeEntity, series: MediaEntity, p: ProgressEntity?, active: Boolean, onClick: () -> Unit) {
    val context = LocalContext.current
    Row(Modifier.fillMaxWidth().tap(onClick = onClick).tile(active).padding(8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Framed(Modifier.size(104.dp, 60.dp)) {
            Art(e.image ?: series.poster, Modifier.fillMaxSize())
            if (p != null) TrackBar(if (p.completed) 1f else if (p.durationMs > 0) p.positionMs.toFloat() / p.durationMs else 0f, Modifier.align(Alignment.BottomStart).fillMaxWidth())
        }
        Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) {
            Text(stringResource(R.string.episode_title, e.number, e.title.ifEmpty { stringResource(R.string.episode_n, e.number) }), style = Type.bodyBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Sub(listOfNotNull(e.durationMin?.let { Formats.duration(context, it) }, if (p?.completed == true) stringResource(R.string.watched) else null, e.plot).joinToString(" · "), maxLines = 2)
        }
        Glyph(R.drawable.ic_play, 18.dp, Sky.accent)
    }
}
