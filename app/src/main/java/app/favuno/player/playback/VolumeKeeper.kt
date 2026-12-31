package app.favuno.player.playback

import android.media.AudioDeviceInfo
import android.media.AudioManager
import kotlin.math.roundToInt

/**
 * Lautstaerke per Wischgeste. Sie gilt nur im Vollbild: Beim Schliessen des Players oder Verlassen der App kommt die
 * urspruengliche Lautstaerke des Geraets zurueck. Android fuehrt sie je Ausgabe (Lautsprecher, Kopfhoerer) getrennt,
 * deshalb wird sie auch hier getrennt gemerkt. Ein Kopfhoerer bekommt nie den Wert des Lautsprechers.
 */
class VolumeKeeper(private val audio: AudioManager) {
    private val originals = HashMap<Set<Int>, Int>()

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

    /** Stellt den Geraetewert wieder her. Ohne vorheriges Wischen passiert nichts. */
    fun restore() {
        originals[route]?.let { if (it != current) apply(it) }
        originals.clear()
    }

    // Bei „Bitte nicht stoeren" kann Android die Aenderung ablehnen.
    private fun apply(index: Int) { runCatching { audio.setStreamVolume(AudioManager.STREAM_MUSIC, index, 0) } }

    private companion object {
        val EXTERNAL = setOf(
            AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_LINE_ANALOG, AudioDeviceInfo.TYPE_LINE_DIGITAL, AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_HDMI,
            AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_ACCESSORY, AudioDeviceInfo.TYPE_DOCK, AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_HEARING_AID, AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLE_SPEAKER,
        )
    }
}
