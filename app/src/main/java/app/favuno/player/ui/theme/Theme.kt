package app.favuno.player.ui.theme

import android.app.UiModeManager
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.favuno.player.R

object Sky {
    val background = Color(0xFF0B101B)
    val surface = Color(0xFF18212E)
    val navigation = Color(0xFF111B29)
    val accent = Color(0xFF70C5FF)
    val text = Color(0xFFF5F7FA)
    val secondary = Color(0xFF9CAABC)
    val onAccent = Color(0xFF071725)
    val live = Color(0xFFEC5059)
    val edge = Color(0x16B8D7FF)
    val warn = Color(0xFFFFC46B)
    val tile = Brush.linearGradient(listOf(Color(0xFF1B2737), surface))
    val tileActive = Brush.linearGradient(listOf(Color(0xFF183653), Color(0xFF142B41)))
}

val Inter = FontFamily(Font(R.font.inter_regular), Font(R.font.inter_bold, FontWeight.Bold))
val Montserrat = FontFamily(Font(R.font.montserrat_bold, FontWeight.Bold))

object Type {
    private fun style(size: Double, bold: Boolean = false, spacing: Double = -0.24, line: Double = size * 1.28) =
        TextStyle(fontFamily = Inter, fontSize = size.sp, fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal, letterSpacing = spacing.sp, lineHeight = line.sp)
    val hero = style(26.0, true, -1.0)
    val h1 = style(23.0, true, -0.85)
    val h2 = style(17.0, true, -0.5)
    val h3 = style(15.0, true, -0.4)
    val body = style(14.0, line = 21.5)
    val bodyBold = style(14.0, true)
    val label = style(13.0)
    val labelBold = style(13.0, true)
    val small = style(12.0)
    val tiny = style(10.5, true, 0.1)
}

/** Verfuegbare Flaeche. [wide] entspricht dem Querformat-Layout, auch im geteilten Fenster. */
@Immutable
data class Window(val width: Dp, val height: Dp) {
    val wide get() = width > height
    val tall get() = height >= 600.dp
    val pad get() = if (wide) 24.dp else 18.dp
}

val LocalWindow = staticCompositionLocalOf { Window(412.dp, 892.dp) }

/** Fernseher mit Fernbedienung statt Touch (Fire TV, Android TV). */
val LocalTv = staticCompositionLocalOf { false }

/** Was seit dem letzten Seitenwechsel mit dem Fokus passiert ist. Entscheidet, ob eine Seite ihren Startpunkt setzen darf. */
class FocusInfo {
    /** Seitenwechsel ueber die Leiste: Fokus bleibt auf der Leiste. */
    var byBar = false
    var keyPressed = false
    var restored = false
    val free get() = !byBar && !keyPressed && !restored
}
val LocalFocusInfo = staticCompositionLocalOf { FocusInfo() }
/** Rand, den manche Fernseher abschneiden. */
val TvInsets = WindowInsets(20.dp, 12.dp, 20.dp, 10.dp)

fun isTv(context: Context) = context.getSystemService(UiModeManager::class.java)?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION ||
    context.resources.configuration.uiMode and Configuration.UI_MODE_TYPE_MASK == Configuration.UI_MODE_TYPE_TELEVISION ||
    context.packageManager.hasSystemFeature("amazon.hardware.fire_tv") || context.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)

@Composable
fun FavunoTheme(content: @Composable BoxScope.() -> Unit) {
    val colors = darkColorScheme(
        primary = Sky.accent, onPrimary = Sky.onAccent, secondary = Sky.accent, onSecondary = Sky.onAccent, background = Sky.background, onBackground = Sky.text,
        surface = Sky.surface, onSurface = Sky.text, surfaceVariant = Sky.surface, onSurfaceVariant = Sky.secondary, surfaceContainer = Sky.surface,
        surfaceContainerHigh = Sky.surface, surfaceContainerHighest = Color(0xFF223044), error = Sky.live, outline = Color(0xFF57677B),
    )
    MaterialTheme(colorScheme = colors, typography = Typography(bodyLarge = Type.body, bodyMedium = Type.body, titleLarge = Type.h1, titleMedium = Type.h2, labelLarge = Type.bodyBold, headlineSmall = Type.h1)) {
        val context = LocalContext.current
        val tv = remember { isTv(context) }
        // Auf Sofaabstand alles etwas groesser. 960 dp Fernsehbreite entsprechen damit fast dem Querformat-Entwurf.
        val density = LocalDensity.current.let { if (tv) Density(it.density * 1.12f, it.fontScale) else it }
        CompositionLocalProvider(LocalContentColor provides Sky.text, LocalTextStyle provides Type.body, LocalTv provides tv, LocalDensity provides density) {
            BoxWithConstraints(Modifier.fillMaxSize().background(Sky.background).glow(), content = {
                CompositionLocalProvider(LocalWindow provides if (tv) Window(maxWidth - 40.dp, maxHeight - 22.dp) else Window(maxWidth, maxHeight)) { Box(Modifier.fillMaxSize(), content = content) }
            })
        }
    }
}

/** Dezenter blauer Schein von oben rechts. */
fun Modifier.glow(centerX: Float = 0.68f, centerY: Float = -0.32f, reach: Float = 1.15f) = drawWithCache {
    val center = Offset(size.width * centerX, size.height * centerY)
    val radius = size.height * reach
    val brush = Brush.radialGradient(0f to Color(0xFF1D334E), 1f to Color.Transparent, center = center, radius = radius)
    val stretch = maxOf(1f, size.width / size.height)
    onDrawBehind { scale(stretch, 1f, center) { drawCircle(brush, radius, center) } }
}
