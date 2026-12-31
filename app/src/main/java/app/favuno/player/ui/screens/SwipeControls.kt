package app.favuno.player.ui.screens

import android.provider.Settings
import android.view.Window
import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import app.favuno.player.R
import app.favuno.player.playback.VolumeKeeper
import app.favuno.player.ui.AppViewModel
import app.favuno.player.ui.components.Glyph
import app.favuno.player.ui.theme.Sky
import app.favuno.player.ui.theme.Type
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

enum class SwipeKind { BRIGHTNESS, VOLUME }

/** Wischen im Vollbild: links Helligkeit, rechts Lautstaerke. */
@Stable
class SwipeControls(private val window: Window?, private val volume: VolumeKeeper, private val systemBrightness: () -> Float) {
    var kind by mutableStateOf<SwipeKind?>(null)
        private set
    var level by mutableFloatStateOf(0f)
        private set
    var visible by mutableStateOf(false)
        internal set
    var dragging by mutableStateOf(false)
        private set
    /** Vom Nutzer gewaehlte Helligkeit, -1 = Vorgabe des Geraets. */
    var brightness by mutableFloatStateOf(-1f)
        private set

    fun start(target: SwipeKind) {
        if (target == SwipeKind.VOLUME && !volume.adjustable) { kind = null; return }
        kind = target; dragging = true; visible = true
        level = if (target == SwipeKind.VOLUME) volume.level else if (brightness >= 0) brightness else systemBrightness()
    }

    fun ignore() { kind = null }

    fun move(delta: Float) {
        val k = kind ?: return
        level = (level + delta).coerceIn(if (k == SwipeKind.BRIGHTNESS) 0.02f else 0f, 1f)
        if (k == SwipeKind.BRIGHTNESS) applyBrightness(level) else volume.set(level)
    }

    fun end() { dragging = false }

    /** Gilt nur fuer das Fenster der App und braucht deshalb keine Berechtigung. */
    fun applyBrightness(value: Float) {
        brightness = value
        window?.let { w -> w.attributes = w.attributes.apply { screenBrightness = if (value >= 0) value else WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE } }
    }

    /** Zurueck zu den Werten des Geraets. */
    fun reset() { kind = null; dragging = false; visible = false; applyBrightness(-1f); volume.restore() }

    fun release() { window?.let { w -> w.attributes = w.attributes.apply { screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE } } }
}

@Composable
fun rememberSwipeControls(app: AppViewModel): SwipeControls {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val window = activity?.window
    val state = remember(window) {
        SwipeControls(window, app.container.volume) { runCatching { Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS) / 255f }.getOrDefault(.5f).coerceIn(.02f, 1f) }
    }
    // Schon beim Pausieren: Wer die App aus der Uebersicht wischt, beendet sie womoeglich, bevor ein spaeterer Schritt laeuft.
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { if (activity?.isChangingConfigurations != true) state.reset() }
    // Die Werte ueberstehen das Drehen und enden mit dem Vollbild.
    DisposableEffect(state) {
        if (app.playerBrightness >= 0) state.applyBrightness(app.playerBrightness)
        onDispose { if (activity?.isChangingConfigurations == true) { app.playerBrightness = state.brightness; state.release() } else { app.playerBrightness = -1f; state.reset() } }
    }
    LaunchedEffect(state.dragging, state.visible) { if (!state.dragging && state.visible) { delay(700); state.visible = false } }
    return state
}

fun Modifier.swipeControls(state: SwipeControls, enabled: Boolean) = if (!enabled) this else pointerInput(state) {
    // Raender bleiben den Systemgesten vorbehalten (Benachrichtigungen, Startbildschirm).
    val edge = 40.dp.toPx()
    detectVerticalDragGestures(
        onDragStart = { o -> if (o.y < edge || o.y > size.height - edge) state.ignore() else state.start(if (o.x < size.width / 2f) SwipeKind.BRIGHTNESS else SwipeKind.VOLUME) },
        onDragEnd = state::end, onDragCancel = state::end,
    ) { change, dy -> change.consume(); state.move(-dy / (minOf(size.height, size.width) * .75f)) }
}

@Composable
fun BoxScope.SwipeIndicator(state: SwipeControls) = AnimatedVisibility(state.visible && state.kind != null, Modifier.align(if (state.kind == SwipeKind.VOLUME) Alignment.CenterEnd else Alignment.CenterStart), fadeIn(), fadeOut()) {
    val volume = state.kind == SwipeKind.VOLUME
    Column(Modifier.padding(horizontal = 28.dp).clip(RoundedCornerShape(16.dp)).background(Color(0xCC060C18)).padding(horizontal = 14.dp, vertical = 16.dp).testTag("swipe").clearAndSetSemantics { }, Arrangement.spacedBy(10.dp), Alignment.CenterHorizontally) {
        Glyph(if (!volume) R.drawable.ic_sun else if (state.level < .01f) R.drawable.ic_volume_x else R.drawable.ic_volume_2, 22.dp, Color.White)
        Box(Modifier.width(6.dp).height(120.dp).clip(CircleShape).background(Color(0x40D1E8FF)), Alignment.BottomCenter) { Box(Modifier.fillMaxWidth().fillMaxHeight(state.level).background(Sky.accent, CircleShape)) }
        Text(stringResource(R.string.percent, (state.level * 100).roundToInt()), color = Color.White, style = Type.labelBold)
    }
}
