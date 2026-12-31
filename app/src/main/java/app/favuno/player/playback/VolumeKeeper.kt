package app.favuno.player.playback

import android.media.AudioDeviceInfo
import android.media.AudioManager
import kotlin.math.roundToInt

/**
 * Lautstaerke per Wischgeste. Sie gilt in der ganzen App: Beim Verlassen kommt die urspruengliche Lautstaerke des
 * Geraets zurueck, beim Beenden wird der eigene Wert vergessen. Android fuehrt sie je Ausgabe (Lautsprecher, Kopfhoerer) getrennt,
 * deshalb wird sie auch hier getrennt gemerkt. Ein Kopfhoerer bekommt nie den Wert des Lautsprechers.
 */
class VolumeKeeper(private val audio: AudioManager) {
    private val originals = HashMap<Set<Int>, Int>()
    private var paused: Pair<Set<Int>, Int>? = null

    val adjustable get() = !audio.isVolumeFixed
    val level get() = current.toFloat() / max
    private val max get() = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
    private val current get() = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
    /** Nur angeschlossene Geraete. Interne Ausgaben melden manche Hersteller mal mit und mal ohne laufenden Ton. */
    private val route get() = audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).map { it.type }.filterTo(HashSet()) { it in EXTERNAL }

    fun set(level: Float) {
        val index = (level * max).roundToInt()
        if (index == current) return
        originals.putIfAbsent(route, current)
        apply(index)
    }

    /** App verlassen: Geraetewert wiederherstellen, eigenen Wert fuer die Rueckkehr merken. Ohne Wischen passiert nichts. */
    fun pause() {
        val r = route; val original = originals[r] ?: return
        if (current != original) { paused = r to current; apply(original) }
    }

    /** Zurueck in der noch offenen App. Hat der Nutzer die Lautstaerke inzwischen geaendert, bleibt es dabei. */
    fun resume() {
        val (r, index) = paused ?: return
        paused = null
        if (route == r && current == originals[r]) apply(index) else originals.remove(r)
    }

    /** App beendet: beim naechsten Start gilt der Geraetewert. */
    fun forget() { paused = null; originals.clear() }

    // Bei „Bitte nicht stoeren" kann Android die Aenderung ablehnen.
    private fun apply(index: Int) { runCatching { audio.setStreamVolume(AudioManager.STREAM_MUSIC, index, 0) } }

    private companion object {
        val EXTERNAL = setOf(
            AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_LINE_ANALOG, AudioDeviceInfo.TYPE_LINE_DIGITAL, AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_HDMI,
            AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_ACCESSORY, AudioDeviceInfo.TYPE_DOCK, AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_HEARING_AID, AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLE_SPEAKER,
        )
    }
}
