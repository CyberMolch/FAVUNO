package app.favuno.player.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import app.favuno.player.R
import app.favuno.player.data.db.CategoryRow
import app.favuno.player.data.db.ChannelEntity
import app.favuno.player.data.db.MarkEntity
import app.favuno.player.data.db.MediaKind
import app.favuno.player.ui.AppViewModel
import app.favuno.player.ui.components.Chip
import app.favuno.player.ui.components.ChipRow
import app.favuno.player.ui.components.Field
import app.favuno.player.ui.components.IconBtn
import app.favuno.player.ui.components.Loading
import app.favuno.player.ui.components.Secondary
import app.favuno.player.ui.components.Sub
import app.favuno.player.ui.components.ToggleRow
import app.favuno.player.ui.components.TopBar
import app.favuno.player.ui.theme.LocalTv
import app.favuno.player.ui.theme.LocalWindow
import app.favuno.player.ui.theme.Sky
import app.favuno.player.ui.theme.Type
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn

/** Bereiche der Verwaltung. [prefix]: Anfang des Schluessels einer ausgeblendeten Kategorie. */
enum class HideArea(val label: Int, val prefix: String) { CHANNELS(R.string.hide_channels, ""), LIVE(R.string.hide_live, "LIVE|"), FILMS(R.string.hide_films, "MOVIE|"), SERIES(R.string.hide_series, "SERIES|") }

@OptIn(ExperimentalCoroutinesApi::class)
class HiddenViewModel(app: AppViewModel) : ViewModel() {
    data class State(
        val channels: List<ChannelEntity> = emptyList(), val live: List<CategoryRow> = emptyList(), val films: List<CategoryRow> = emptyList(), val series: List<CategoryRow> = emptyList(),
        val hidden: Set<String> = emptySet(), val hiddenCategories: Set<String> = emptySet(),
    )
    private val db = app.container.db
    val state = app.session.gate.flatMapLatest { (id, show) ->
        val categories: Flow<Triple<List<CategoryRow>, List<CategoryRow>, List<CategoryRow>>> =
            combine(db.channels().observeAllCategories(id, show), db.media().observeAllCategories(id, MediaKind.MOVIE, show), db.media().observeAllCategories(id, MediaKind.SERIES, show), ::Triple)
        combine(db.channels().observeAllowed(id, show), categories, db.user().observeMarks(id, MarkEntity.HIDDEN), db.user().observeMarks(id, MarkEntity.HIDDEN_CATEGORY)) { c, k, h, hc -> State(c, k.first, k.second, k.third, h.toSet(), hc.toSet()) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
}

@Composable
fun HiddenScreen(app: AppViewModel) {
    val model = viewModel { HiddenViewModel(app) }
    val state by model.state.collectAsStateWithLifecycle()
    var area by rememberSaveable { mutableStateOf(HideArea.CHANNELS) }
    var query by rememberSaveable { mutableStateOf("") }
    val w = LocalWindow.current
    val tv = LocalTv.current
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    Column(Modifier.fillMaxSize().imePadding().padding(horizontal = w.pad)) {
        TopBar(stringResource(R.string.hidden_title), app::back)
        ChipRow { HideArea.entries.forEach { a -> Chip(stringResource(a.label), a == area) { area = a; query = "" } } }
        Field(
            stringResource(R.string.search), R.drawable.ic_search, query, { query = it }, Modifier.padding(top = 4.dp), placeholder = stringResource(if (area == HideArea.CHANNELS) R.string.channel_search else R.string.category_search),
            keyboard = KeyboardOptions(imeAction = ImeAction.Search), actions = KeyboardActions(onSearch = { keyboard?.hide(); if (tv) focusManager.moveFocus(FocusDirection.Down) }), showLabel = false,
            trailing = if (query.isEmpty()) null else { { IconBtn(R.drawable.ic_x, R.string.clear, 16.dp) { query = "" } } },
        )
        val s = state
        if (s == null) { Loading(modifier = Modifier.weight(1f)); return@Column }
        val words = remember(query) { query.trim().split(' ').filter { it.isNotEmpty() } }
        fun hit(name: String) = words.all { name.contains(it, ignoreCase = true) }
        val byChannel = area == HideArea.CHANNELS
        val kind = if (byChannel) MarkEntity.HIDDEN else MarkEntity.HIDDEN_CATEGORY
        val channels = remember(s.channels, words, byChannel) { if (byChannel) s.channels.filter { hit(it.name) || hit(it.category) } else emptyList() }
        val categories = when (area) { HideArea.CHANNELS -> emptyList(); HideArea.LIVE -> s.live; HideArea.FILMS -> s.films; HideArea.SERIES -> s.series }.filter { hit(it.name) }
        val keys = if (byChannel) channels.map { it.key } else categories.map { area.prefix + it.name }
        val marked = if (byChannel) s.hidden else s.hiddenCategories
        val off = keys.count { it in marked }
        LazyColumn(Modifier.weight(1f).testTag("hidden"), contentPadding = PaddingValues(top = 10.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item(key = "head") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Sub(stringResource(R.string.hidden_hint), maxLines = 4)
                    if (keys.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        // Mehrere auf einmal: nach „Sport" oder einem Laenderkuerzel suchen und alle Treffer umschalten.
                        if (words.isNotEmpty() && off < keys.size) Secondary(stringResource(R.string.hide_hits, keys.size), R.drawable.ic_eye_off) { app.setHidden(kind, keys, true) }
                        if (off > 0) Secondary(stringResource(R.string.show_hits, off), R.drawable.ic_eye) { app.setHidden(kind, keys, false) }
                    }
                    if (keys.isEmpty()) Sub(stringResource(if (words.isEmpty()) R.string.hidden_empty else R.string.hidden_no_hit), maxLines = 3)
                }
            }
            items(channels, key = { it.key }) { c ->
                val byCategory = "LIVE|${c.category}" in s.hiddenCategories
                ToggleRow(c.name, c.key !in s.hidden, sub = if (byCategory) stringResource(R.string.hidden_by_category, c.category) else c.category.ifEmpty { null }) { on -> app.setHidden(kind, listOf(c.key), !on) }
            }
            items(categories, key = { area.prefix + it.name }) { c -> ToggleRow(c.name, area.prefix + c.name !in s.hiddenCategories, sub = pluralStringResource(R.plurals.entries, c.count, c.count)) { on -> app.setHidden(kind, listOf(area.prefix + c.name), !on) } }
        }
    }
}

/** Auswahl nach langem Druecken auf einen Sender. */
@Composable
fun HideDialog(app: AppViewModel, channel: ChannelEntity, onDismiss: () -> Unit) = AlertDialog(
    onDismiss, {}, dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel), color = Sky.secondary, style = Type.body) } }, title = { Text(channel.name, style = Type.h2) }, containerColor = Sky.surface,
    text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Secondary(stringResource(R.string.hide_channel), R.drawable.ic_eye_off) { app.setHidden(MarkEntity.HIDDEN, listOf(channel.key), true, notify = true); onDismiss() }
            if (channel.category.isNotEmpty()) Secondary(stringResource(R.string.hide_category, channel.category), R.drawable.ic_eye_off) { app.setHidden(MarkEntity.HIDDEN_CATEGORY, listOf("LIVE|${channel.category}"), true, notify = true); onDismiss() }
        }
    },
)
