package app.favuno.player.playback

import android.media.AudioManager
import kotlin.math.roundToInt

/**
 * Lautstaerke per Wischgeste. Sie gilt nur, solange die App offen ist: Beim Verlassen kommt die urspruengliche
 * Lautstaerke des Geraets zurueck. Android fuehrt sie je Ausgabe (Lautsprecher, Kopfhoerer) getrennt, deshalb
 * wird sie auch hier getrennt gemerkt. Ein Kopfhoerer bekommt nie den Wert des Lautsprechers.
 */
class VolumeKeeper(private val audio: AudioManager) {
    private val originals = HashMap<Set<Int>, Int>()
    private var paused: Pair<Set<Int>, Int>? = null
    private var away = false

    val adjustable get() = !audio.isVolumeFixed
    val level get() = current.toFloat() / max
    private val max get() = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
    private val current get() = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
    private val route get() = audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).mapTo(HashSet()) { it.type }

    fun set(level: Float) {
        val index = (level * max).roundToInt()
        if (index == current) return
        originals.putIfAbsent(route, current)
        apply(index)
    }

    /** App verlassen: Geraetewert wiederherstellen, eigenen Wert fuer die Rueckkehr merken. */
    fun onBackground() {
        if (away) return
        away = true
        val r = route; val original = originals[r] ?: return
        if (current != original) { paused = r to current; apply(original) }
    }

    /** Zurueck in der noch offenen App. Hat der Nutzer die Lautstaerke inzwischen geaendert, bleibt es dabei. */
    fun onForeground() {
        away = false
        val (r, index) = paused ?: return
        paused = null
        if (route == r && current == originals[r]) apply(index) else originals.remove(r)
    }

    /** App geschlossen: beim naechsten Start gilt wieder der Geraetewert. */
    fun onClosed() { onBackground(); away = false; paused = null; originals.clear() }

    // Bei „Bitte nicht stoeren" kann Android die Aenderung ablehnen.
    private fun apply(index: Int) { runCatching { audio.setStreamVolume(AudioManager.STREAM_MUSIC, index, 0) } }
}
