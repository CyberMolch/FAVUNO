package app.favuno.player.ui.components

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import app.favuno.player.R
import app.favuno.player.data.db.ChannelEntity
import app.favuno.player.ui.theme.LocalFocusInfo
import app.favuno.player.ui.theme.LocalTv
import app.favuno.player.ui.theme.LocalWindow
import app.favuno.player.ui.theme.Montserrat
import app.favuno.player.ui.theme.Sky
import app.favuno.player.ui.theme.Type
import coil3.compose.AsyncImage
import kotlinx.coroutines.delay

val Radius = RoundedCornerShape(12.dp)
val HeroRadius = RoundedCornerShape(14.dp)

/**
 * Druckfeedback (150 ms) und sichtbarer Fokusrahmen. Am Fernseher ist der Rahmen kraeftiger, und nach „Zurueck"
 * liegt der Fokus wieder auf dem Element, ueber das man die Seite verlassen hat.
 */
fun Modifier.tap(shape: Shape = Radius, enabled: Boolean = true, role: Role? = Role.Button, label: String? = null, longLabel: String? = null, onLongClick: (() -> Unit)? = null, onClick: () -> Unit) = composed {
    val tv = LocalTv.current
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val focused by source.collectIsFocusedAsState()
    val info = LocalFocusInfo.current
    val scale by animateFloatAsState(if (pressed) 0.976f else if (tv && focused) 1.02f else 1f, tween(150), label = "press")
    var left by rememberSaveable { mutableStateOf(false) }
    val requester = remember { FocusRequester() }
    if (tv) {
        LaunchedEffect(Unit) { if (left) { delay(220); info.restored = runCatching { requester.requestFocus() }.isSuccess; left = false } }
        // Bleibt die Seite stehen, war es kein Seitenwechsel.
        LaunchedEffect(focused, left) { if (!focused && left) { delay(900); left = false } }
    }
    graphicsLayer { scaleX = scale; scaleY = scale }
        .then(if (focused) Modifier.border(if (tv) 3.dp else 2.dp, if (tv) Color.White else Sky.accent, shape) else Modifier)
        .then(if (tv) Modifier.focusRequester(requester) else Modifier)
        .combinedClickable(source, null, enabled, label, role, longLabel, onLongClick) { left = tv; onClick() }
}

/** Startpunkt der Fernbedienung auf einer Seite. [polite]: nur, wenn seit dem Seitenwechsel niemand den Fokus gesetzt oder bewegt hat. */
fun Modifier.initialFocus(polite: Boolean = false) = composed {
    if (!LocalTv.current) return@composed this
    val requester = remember { FocusRequester() }
    val info = LocalFocusInfo.current
    LaunchedEffect(Unit) { delay(if (polite) 350 else 150); if (!polite || info.free) runCatching { requester.requestFocus() } }
    focusRequester(requester)
}

fun Modifier.tile(active: Boolean = false, shape: Shape = Radius) =
    clip(shape).background(if (active) Sky.tileActive else Sky.tile).border(1.dp, if (active) Color(0xAE70C5FF) else Sky.edge, shape)

/** Verhindert, dass das Ende einer waagerechten Liste die Hauptansicht weiterblaettert. */
fun Modifier.keepHorizontalScroll() = nestedScroll(KeepHorizontal)

private object KeepHorizontal : NestedScrollConnection {
    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource) = Offset(available.x, 0f)
    override suspend fun onPostFling(consumed: Velocity, available: Velocity) = Velocity(available.x, 0f)
}

@Composable
fun Glyph(@DrawableRes id: Int, size: Dp = 20.dp, tint: Color = LocalContentColor.current, description: String? = null, modifier: Modifier = Modifier) =
    Icon(painterResource(id), description, modifier.size(size), tint)

@Composable
fun IconBtn(@DrawableRes id: Int, @StringRes label: Int, size: Dp = 21.dp, tint: Color = Sky.text, modifier: Modifier = Modifier, onClick: () -> Unit) =
    Box(modifier.size(48.dp).tap(CircleShape, onClick = onClick), Alignment.Center) { Glyph(id, size, tint, stringResource(label)) }

@Composable
fun Brand(width: Dp, modifier: Modifier = Modifier) =
    Image(painterResource(R.drawable.favuno_wordmark), stringResource(R.string.favuno_app_name), modifier.size(width, width * 80 / 360))

@Composable
fun Heading(text: String, modifier: Modifier = Modifier, style: TextStyle = Type.h1, maxLines: Int = 1) =
    Text(text, modifier.semantics { heading() }, style = style, maxLines = maxLines, overflow = TextOverflow.Ellipsis)

@Composable
fun Sub(text: String, modifier: Modifier = Modifier, color: Color = Sky.secondary, maxLines: Int = 1, style: TextStyle = Type.small, align: TextAlign? = null) =
    Text(text, modifier, color, style = style, maxLines = maxLines, overflow = TextOverflow.Ellipsis, textAlign = align)

@Composable
fun TopBar(title: String, onBack: (() -> Unit)? = null, modifier: Modifier = Modifier, actions: @Composable RowScope.() -> Unit = {}) =
    Row(modifier.fillMaxWidth().heightIn(min = if (LocalWindow.current.wide) 60.dp else 68.dp), verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) IconBtn(R.drawable.ic_arrow_left, R.string.back, 22.dp, onClick = onBack)
        Heading(title, Modifier.weight(1f).padding(start = if (onBack != null) 4.dp else 0.dp, end = 8.dp))
        Row(Modifier.widthIn(max = LocalWindow.current.width * .74f), verticalAlignment = Alignment.CenterVertically, content = actions)
    }

@Composable
fun Cta(text: String, @DrawableRes icon: Int?, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    val shape = RoundedCornerShape(11.dp)
    Row(
        modifier.heightIn(min = if (LocalWindow.current.wide) 48.dp else 52.dp).tap(shape, enabled, onClick = onClick).clip(shape).background(if (enabled) Sky.accent else Color(0xFF3A5268)).padding(horizontal = 20.dp, vertical = 8.dp),
        Arrangement.spacedBy(9.dp, Alignment.CenterHorizontally), Alignment.CenterVertically,
    ) {
        Text(text, color = Sky.onAccent, style = Type.bodyBold, textAlign = TextAlign.Center)
        if (icon != null) Glyph(icon, 18.dp, Sky.onAccent)
    }
}

@Composable
fun Secondary(text: String, @DrawableRes icon: Int?, modifier: Modifier = Modifier, tint: Color = Sky.text, onClick: () -> Unit) {
    val shape = RoundedCornerShape(11.dp)
    Row(
        modifier.heightIn(min = 48.dp).tap(shape, onClick = onClick).tile(shape = shape).padding(horizontal = 16.dp, vertical = 8.dp),
        Arrangement.spacedBy(9.dp, Alignment.CenterHorizontally), Alignment.CenterVertically,
    ) { if (icon != null) Glyph(icon, 17.dp, tint); Text(text, color = tint, style = Type.bodyBold, textAlign = TextAlign.Center) }
}

@Composable
fun LinkText(text: String, modifier: Modifier = Modifier, @DrawableRes icon: Int? = null, onClick: () -> Unit) =
    Row(modifier.heightIn(min = 48.dp).tap(onClick = onClick).padding(horizontal = 4.dp), Arrangement.spacedBy(9.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
        if (icon != null) Glyph(icon, 18.dp, Sky.accent); Text(text, color = Sky.accent, style = if (icon != null) Type.bodyBold else Type.label)
    }

@Composable
fun Chip(text: String, on: Boolean = false, @DrawableRes icon: Int? = null, modifier: Modifier = Modifier, accent: Boolean = false, onClick: () -> Unit) {
    val shape = RoundedCornerShape(9.dp)
    Box(modifier.heightIn(min = 48.dp).tap(shape, onClick = onClick).semantics { selected = on }, Alignment.Center) {
        Row(Modifier.heightIn(min = 34.dp).clip(shape).background(if (on) Sky.accent else Color(0xFF1A2535)).padding(horizontal = 14.dp, vertical = 6.dp), Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
            val color = if (on) Sky.onAccent else if (accent) Sky.accent else Color(0xFFD2DBE5)
            if (icon != null) Glyph(icon, 16.dp, color)
            Text(text, color = color, style = if (on) Type.labelBold else Type.label, maxLines = 1)
        }
    }
}

@Composable
fun ChipRow(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) =
    Row(modifier.keepHorizontalScroll().horizontalScroll(rememberScrollState()), Arrangement.spacedBy(7.dp), content = content)

@Composable
fun TrackBar(fraction: Float, modifier: Modifier = Modifier, height: Dp = 3.dp) = Box(modifier.height(height).clip(CircleShape).background(Color(0x37D1E8FF))) {
    Box(Modifier.fillMaxHeight().fillMaxWidth(fraction.coerceIn(0f, 1f)).background(Sky.accent, CircleShape))
}

@Composable
fun LiveBadge(modifier: Modifier = Modifier) = Row(modifier.clip(RoundedCornerShape(6.dp)).background(Sky.live).padding(horizontal = 7.dp, vertical = 3.dp), Arrangement.spacedBy(5.dp), Alignment.CenterVertically) {
    Box(Modifier.size(6.dp).background(Color.White, CircleShape)); Text(stringResource(R.string.live), color = Color.White, style = Type.tiny)
}

@Composable
fun TextBadge(text: String, modifier: Modifier = Modifier) = Text(text, modifier.clip(RoundedCornerShape(6.dp)).background(Color(0xB3060C18)).padding(horizontal = 7.dp, vertical = 3.dp), style = Type.tiny)

@Composable
fun Avatar(name: String, onClick: () -> Unit) {
    val label = stringResource(R.string.account_title)
    Box(Modifier.size(48.dp).tap(CircleShape, onClick = onClick).semantics { contentDescription = label }, Alignment.Center) {
        Box(Modifier.size(32.dp).background(Brush.linearGradient(listOf(Color(0xFF8AD5FF), Color(0xFF509DDD))), CircleShape).clearAndSetSemantics { }, Alignment.Center) {
            if (name.isBlank()) Glyph(R.drawable.ic_user_round, 18.dp, Color(0xFF082339)) else Text(name.trim().first().uppercase(), color = Color(0xFF082339), style = Type.h3)
        }
    }
}

@Composable
fun Toggle(on: Boolean) {
    val x by animateFloatAsState(if (on) 15f else 0f, tween(200), label = "toggle")
    Box(Modifier.size(33.dp, 18.dp).background(if (on) Color(0xFF5CAEE9) else Color(0xFF526078), CircleShape).padding(3.dp)) {
        Box(Modifier.graphicsLayer { translationX = x * density }.size(12.dp).background(Color.White, CircleShape))
    }
}

@Composable
fun ToggleRow(text: String, on: Boolean, modifier: Modifier = Modifier, sub: String? = null, onChange: (Boolean) -> Unit) {
    val state = stringResource(if (on) R.string.on else R.string.off)
    Row(modifier.fillMaxWidth().heightIn(min = 52.dp).tap(role = Role.Switch) { onChange(!on) }.semantics(mergeDescendants = true) { stateDescription = state }.tile().padding(horizontal = 16.dp, vertical = 10.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { Text(text, style = Type.body); if (sub != null) Sub(sub, maxLines = 4) }
        Toggle(on)
    }
}

@Composable
fun <T> ChoiceRow(title: String, options: List<Pair<T, String>>, value: T, modifier: Modifier = Modifier, sub: String? = null, onChange: (T) -> Unit) =
    Column(modifier.fillMaxWidth().tile().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp)) {
        Text(title, style = Type.body); if (sub != null) Sub(sub, maxLines = 4)
        ChipRow { options.forEach { (v, l) -> Chip(l, v == value) { onChange(v) } } }
    }

@Composable
fun Mark(on: Boolean, modifier: Modifier = Modifier) = Box(modifier.size(18.dp).then(if (on) Modifier.background(Sky.accent, CircleShape) else Modifier.border(1.5.dp, Color(0xFF57677B), CircleShape)), Alignment.Center) {
    if (on) Glyph(R.drawable.ic_check, 13.dp, Color(0xFF061827))
}

@Composable
fun SquareIcon(@DrawableRes id: Int, size: Dp = 41.dp, icon: Dp = 23.dp) = Box(Modifier.size(size).background(Color(0x1070C5FF), Radius), Alignment.Center) { Glyph(id, icon, Sky.accent) }

@Composable
fun Note(text: String, modifier: Modifier = Modifier, @DrawableRes icon: Int = R.drawable.ic_info, tint: Color = Sky.accent) =
    Row(modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(tint.copy(alpha = .04f)).border(1.dp, tint.copy(alpha = .14f), RoundedCornerShape(10.dp)).padding(12.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Glyph(icon, 18.dp, tint); Text(text, color = Color(0xFFADBED0), style = Type.label.copy(lineHeight = 19.5.sp))
    }

@Composable
fun InfoLine(@DrawableRes icon: Int, label: String, value: String, divider: Boolean = true, valueColor: Color = Sky.text) = Column {
    Row(Modifier.fillMaxWidth().heightIn(min = if (LocalWindow.current.wide) 45.dp else 54.dp).padding(horizontal = 12.dp, vertical = 8.dp).semantics(mergeDescendants = true) { }, Arrangement.spacedBy(11.dp), Alignment.CenterVertically) {
        Glyph(icon, 17.dp, Sky.accent); Text(label, style = Type.label); Text(value, Modifier.weight(1f), valueColor, style = Type.labelBold, textAlign = TextAlign.End)
    }
    if (divider) Box(Modifier.fillMaxWidth().height(1.dp).background(Sky.edge))
}

@Composable
fun Panel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) =
    Column(modifier.widthIn(max = 560.dp).fillMaxWidth().tile().padding(horizontal = if (LocalWindow.current.wide) 24.dp else 20.dp, vertical = 22.dp), Arrangement.spacedBy(14.dp), content = content)

@Composable
fun Field(
    label: String, @DrawableRes icon: Int, value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier, placeholder: String = "", keyboard: KeyboardOptions = KeyboardOptions.Default,
    actions: KeyboardActions = KeyboardActions.Default, transform: VisualTransformation = VisualTransformation.None, enabled: Boolean = true, showLabel: Boolean = true, trailing: @Composable (() -> Unit)? = null,
) = Column(modifier) {
    val wide = LocalWindow.current.wide
    if (showLabel) Text(label, Modifier.padding(top = if (wide) 10.dp else 15.dp, bottom = if (wide) 5.dp else 8.dp), Color(0xFFC2D0DF), style = Type.small.copy(fontWeight = Type.bodyBold.fontWeight))
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(9.dp)
    val tv = LocalTv.current
    val focus = LocalFocusManager.current
    val keyboardControl = LocalSoftwareKeyboardController.current
    /** Fernbedienung: Hoch und Runter verlassen das Feld, OK oeffnet die Tastatur. */
    fun key(e: KeyEvent): Boolean {
        val direction = when (e.key) { Key.DirectionUp -> FocusDirection.Up; Key.DirectionDown -> FocusDirection.Down; Key.DirectionLeft -> FocusDirection.Left.takeIf { value.isEmpty() }; Key.DirectionRight -> FocusDirection.Right.takeIf { value.isEmpty() }; else -> null }
        if (direction == null && e.key != Key.DirectionCenter) return false
        if (e.type == KeyEventType.KeyDown) { if (direction != null) focus.moveFocus(direction) else keyboardControl?.show() }
        return true
    }
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(shape).background(Color(0xFF172230)).border(1.dp, if (focused) Sky.accent else Sky.edge, shape).padding(start = 12.dp, end = if (trailing == null) 12.dp else 0.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        Glyph(icon, 16.dp, Color(0xFFA6BAD1))
        BasicTextField(
            value, onChange, Modifier.weight(1f).then(if (tv) Modifier.onPreviewKeyEvent(::key) else Modifier).heightIn(min = 48.dp).onFocusChanged { focused = it.isFocused }.semantics { contentDescription = label }, enabled, textStyle = Type.label.copy(color = Sky.text), singleLine = true,
            keyboardOptions = keyboard, keyboardActions = actions, visualTransformation = transform, cursorBrush = SolidColor(Sky.accent),
            decorationBox = { inner -> Box(Modifier.heightIn(min = 48.dp), Alignment.CenterStart) { if (value.isEmpty()) Sub(placeholder, style = Type.label, color = Color(0xFF6F7F93)); inner() } },
        )
        trailing?.invoke()
    }
}

/** Bild der Quelle. Ohne Bild oder bei Ladefehler erscheint ein ruhiger Verlauf mit Symbol. */
@Composable
fun Art(url: String?, modifier: Modifier = Modifier, @DrawableRes fallback: Int = R.drawable.ic_clapperboard, label: String? = null) = Box(modifier.background(Brush.linearGradient(listOf(Color(0xFF223B57), Color(0xFF131E2D)))), Alignment.Center) {
    var loaded by remember(url) { mutableStateOf(false) }
    if (!loaded) Column(Modifier.padding(8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
        Glyph(fallback, 26.dp, Color(0x669CC9EE)); if (label != null) Sub(label, maxLines = 3, align = TextAlign.Center, color = Color(0xFFB9CDE0))
    }
    if (url != null) AsyncImage(url, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, onSuccess = { loaded = true })
}

val Shade = Brush.verticalGradient(0f to Color(0x10071525), .28f to Color(0x10050E19), .59f to Color(0x77050B15), 1f to Color(0xF7060D18))

@Composable
fun Framed(modifier: Modifier, shape: Shape = Radius, content: @Composable BoxScope.() -> Unit) = Box(modifier.clip(shape).border(1.dp, Color(0x14FFFFFF), shape), content = content)

private val LogoColors = listOf(0xFFF5F7FA, 0xFFFFB937, 0xFF7CC8FF, 0xFFFF8A5C, 0xFF9BE28A, 0xFFE59BFF, 0xFFFF7D8B)

/** Senderlogo der Quelle oder ein aus dem Namen gesetztes Kennzeichen. */
@Composable
fun ChannelLogo(channel: ChannelEntity, modifier: Modifier = Modifier, width: Dp = 54.dp) = Box(modifier.width(width).heightIn(max = 40.dp), Alignment.Center) {
    var loaded by remember(channel.logo) { mutableStateOf(false) }
    if (!loaded) {
        val two = channel.name.length > 9 && ' ' in channel.name.trim()
        BasicText(
            channel.name, Modifier.fillMaxWidth().clearAndSetSemantics { }, TextStyle(fontFamily = Montserrat, letterSpacing = (-.03).em, lineHeight = 1.1.em, textAlign = TextAlign.Center, color = Color(LogoColors[(channel.name.hashCode() and 0x7fffffff) % LogoColors.size])),
            maxLines = if (two) 2 else 1, softWrap = two, overflow = TextOverflow.Ellipsis, autoSize = TextAutoSize.StepBased(7.sp, if (channel.name.length <= 5) 17.sp else 13.5.sp, .5.sp),
        )
    }
    if (channel.logo != null) AsyncImage(channel.logo, null, Modifier.fillMaxWidth().heightIn(max = 36.dp), contentScale = ContentScale.Fit, onSuccess = { loaded = true })
}

@Composable
fun Loading(text: String? = null, modifier: Modifier = Modifier) = Column(modifier.fillMaxWidth().padding(24.dp), Arrangement.spacedBy(12.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
    CircularProgressIndicator(Modifier.size(30.dp), Sky.accent, 3.dp); if (text != null) Sub(text, maxLines = 3, align = TextAlign.Center)
}

@Composable
fun Empty(@DrawableRes icon: Int, title: String, text: String, modifier: Modifier = Modifier, action: @Composable (() -> Unit)? = null) =
    Column(modifier.fillMaxWidth().padding(24.dp), Arrangement.spacedBy(10.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
        SquareIcon(icon, 52.dp, 26.dp); Heading(title, style = Type.h2, maxLines = 3); Sub(text, Modifier.widthIn(max = 420.dp), maxLines = 8, align = TextAlign.Center, style = Type.label); action?.invoke()
    }

@Composable
fun Tinted(color: Color, content: @Composable () -> Unit) = CompositionLocalProvider(LocalContentColor provides color, content = content)

@Composable
fun RowScope.Fill() = Spacer(Modifier.weight(1f))
