package app.favuno.player

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.favuno.player.playback.VolumeKeeper
import app.favuno.player.ui.screens.resolutionName
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.AudioDeviceInfoBuilder

@RunWith(AndroidJUnit4::class)
class VolumeKeeperTest {
    private val audio = ApplicationProvider.getApplicationContext<Context>().getSystemService(AudioManager::class.java)
    private val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
    private var volume get() = audio.getStreamVolume(AudioManager.STREAM_MUSIC); set(v) = audio.setStreamVolume(AudioManager.STREAM_MUSIC, v, 0)
    private val keeper = VolumeKeeper(audio)

    @Test fun schliessenStelltDieUrspruenglicheLautstaerkeHer() {
        volume = 4
        keeper.set(.8f); keeper.set(1f); assertEquals(max, volume)
        keeper.pause(); assertEquals(4, volume)
        // Zurueck in der offenen App gilt der eigene Wert wieder, nach dem Beenden nicht mehr
        keeper.resume(); assertEquals(max, volume)
        keeper.pause(); keeper.forget(); keeper.resume(); assertEquals(4, volume)
        // Danach ausserhalb geaendert: Der neue Wert ist der Ausgangspunkt
        volume = 6; keeper.pause(); assertEquals(6, volume)
        keeper.set(0f); keeper.pause(); assertEquals(6, volume)
        // Unterwegs geaendert: Das geht vor
        volume = 2; keeper.resume(); assertEquals(2, volume); keeper.pause(); assertEquals(2, volume)
    }

    @Test fun ohneWischenBleibtAllesUnberuehrt() { volume = 5; keeper.pause(); assertEquals(5, volume) }

    @Test fun wechselndeInterneAusgabenStoerenNicht() {
        val devices = shadowOf(audio)
        fun device(type: Int) = AudioDeviceInfoBuilder.newBuilder().setType(type).build()
        devices.setOutputDevices(listOf(device(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER))); volume = 4; keeper.set(1f)
        devices.setOutputDevices(listOf(device(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER), device(AudioDeviceInfo.TYPE_TELEPHONY))); keeper.pause(); assertEquals(4, volume)
        // Kopfhoerer angeschlossen: Wert des Lautsprechers nicht uebertragen
        keeper.set(1f); devices.setOutputDevices(listOf(device(AudioDeviceInfo.TYPE_WIRED_HEADPHONES))); volume = 2; keeper.pause(); assertEquals(2, volume)
    }

    @Test fun aufloesungNamen() {
        assertEquals(listOf("4K", "4K", "Full HD", "Full HD", "HD", "SD"), listOf(3840 to 2160, 3840 to 1600, 1920 to 1080, 1920 to 800, 1280 to 720, 720 to 576).map { (w, h) -> resolutionName(w, h) })
    }
}
