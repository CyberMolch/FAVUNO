package app.favuno.player.playback

import android.content.Context
import android.content.res.Resources
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Window
import android.view.WindowManager

/**
 * Helligkeit per Wischgeste. Sie gilt in der ganzen App und betrifft nur deren Fenster, die Einstellung des Handys wird
 * nie veraendert. Beim Verlassen der App gilt wieder der Geraetewert, beim Beenden wird der eigene Wert vergessen.
 */
class BrightnessKeeper(private val context: Context) {
    private var window: Window? = null
    private val handler = Handler(Looper.getMainLooper())
    private var deviceAtStart = -1

    /** Vom Nutzer gewaehlt, -1 = Vorgabe des Geraets. */
    var chosen = -1f
        private set
    val level get() = if (chosen >= 0) chosen else deviceLevel()

    fun set(value: Float) {
        if (chosen < 0) deviceAtStart = deviceValue()
        chosen = value
        window?.let { write(it, value) }
    }

    /** App sichtbar. */
    fun resume(w: Window) {
        handler.removeCallbacksAndMessages(null)
        window = w
        followDevice()
        write(w, chosen)
    }

    /** App verlassen. Manche Geraete behalten den letzten Fensterwert, deshalb erst der Geraetewert und dann die Freigabe. */
    fun pause() {
        val w = window ?: return
        window = null
        if (chosen < 0) return
        write(w, deviceLevel())
        handler.postDelayed({ write(w, NONE) }, 400)
    }

    /** Wer die Helligkeit inzwischen selbst am Handy verstellt hat, bekommt diese. */
    fun followDevice() {
        val manual = runCatching { Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE) == Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL }.getOrDefault(false)
        if (chosen >= 0 && manual && deviceValue() != deviceAtStart) forget()
    }

    fun forget() { chosen = NONE; window?.let { write(it, NONE) } }

    private fun write(w: Window, value: Float) { if (w.attributes.screenBrightness != value) w.attributes = w.attributes.apply { screenBrightness = value } }

    private fun deviceValue() = runCatching { Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS) }.getOrDefault(-1)

    /** Ueblich sind 0 bis 255, einzelne Hersteller nutzen feinere Skalen. */
    private fun deviceLevel(): Float {
        val value = deviceValue()
        if (value < 0) return .5f
        val max = runCatching { Resources.getSystem().run { getInteger(getIdentifier("config_screenBrightnessSettingMaximum", "integer", "android")) } }.getOrDefault(255).coerceAtLeast(255)
        return (value.toFloat() / generateSequence(max) { it * 2 + 1 }.first { it >= value }).coerceIn(.02f, 1f)
    }

    private companion object { const val NONE = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE }
}
