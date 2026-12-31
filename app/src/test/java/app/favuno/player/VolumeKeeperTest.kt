package app.favuno.player

import android.content.Context
import android.media.AudioManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.favuno.player.playback.VolumeKeeper
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class VolumeKeeperTest {
    private val audio = ApplicationProvider.getApplicationContext<Context>().getSystemService(AudioManager::class.java)
    private val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
    private var volume get() = audio.getStreamVolume(AudioManager.STREAM_MUSIC); set(v) = audio.setStreamVolume(AudioManager.STREAM_MUSIC, v, 0)
    private val keeper = VolumeKeeper(audio)

    @Test fun schliessenStelltDieUrspruenglicheLautstaerkeHer() {
        volume = 4
        keeper.set(.8f); keeper.set(1f); assertEquals(max, volume)
        keeper.onBackground(); assertEquals(4, volume)
        // Zurueck in der offenen App gilt der eigene Wert wieder, nach dem Schliessen nicht mehr
        keeper.onForeground(); assertEquals(max, volume)
        keeper.onBackground(); keeper.onClosed(); assertEquals(4, volume)
        keeper.onForeground(); assertEquals(4, volume)
    }

    @Test fun schliessenOhneHintergrundUndZweiterStart() {
        volume = 4; keeper.set(1f); keeper.onClosed(); assertEquals(4, volume)
        volume = 6; keeper.set(0f); keeper.onBackground(); assertEquals(6, volume)
    }

    @Test fun ohneWischenBleibtAllesUnberuehrt() { volume = 5; keeper.onBackground(); assertEquals(5, volume); keeper.onForeground(); assertEquals(5, volume) }

    @Test fun aenderungAusserhalbGehtVor() {
        volume = 4; keeper.set(1f); keeper.onBackground()
        volume = 2; keeper.onForeground(); assertEquals(2, volume)
        keeper.onBackground(); assertEquals(2, volume)
        // Erst weggelegt, aussen geaendert, dann geschlossen
        keeper.onForeground(); keeper.set(1f); keeper.onBackground(); assertEquals(2, volume); volume = 7; keeper.onClosed(); assertEquals(7, volume)
    }
}
