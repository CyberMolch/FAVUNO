package app.favuno.player

import android.os.Looper
import android.view.KeyEvent
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.ViewModelProvider
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.favuno.player.ui.AppViewModel
import app.favuno.player.ui.Screen
import app.favuno.player.ui.Tab
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Duration

/** Bedienung mit der Fernbedienung (Fire TV, Android TV). */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w960dp-h540dp-notlong-land-television-xhdpi")
class TvTest {
    /** Fernseher kennen keinen Touch-Modus. Muss vor dem Start der Activity gelten. */
    @get:Rule(order = 0) val keys = object : ExternalResource() { override fun before() = InstrumentationRegistry.getInstrumentation().setInTouchMode(false) }
    @get:Rule(order = 1) val rule = createAndroidComposeRule<MainActivity>()
    private val container get() = (rule.activity.application as FavunoApp).container
    private val model get() = ViewModelProvider(rule.activity)[AppViewModel::class.java]

    private fun tick(ms: Long = 60) { rule.runOnUiThread { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms)) }; rule.mainClock.advanceTimeBy(ms); rule.waitForIdle() }
    private fun await(text: String) = rule.waitUntil(15_000) { tick(); rule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
    private fun awaitTag(tag: String) = rule.waitUntil(15_000) { tick(); rule.onAllNodes(androidx.compose.ui.test.hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty() }
    private fun press(vararg codes: Int) = codes.forEach { code ->
        if (code == KeyEvent.KEYCODE_BACK) rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        else rule.runOnUiThread { rule.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code)); rule.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code)) }
        repeat(6) { tick(100) }
    }
    private fun focused(): String = rule.onAllNodes(isFocused()).fetchSemanticsNodes().lastOrNull()?.config?.let { c ->
        (c.getOrNull(SemanticsProperties.ContentDescription).orEmpty() + c.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }).joinToString("|")
    } ?: "nichts"
    private fun openDemo() {
        runBlocking { container.settings.update { it.copy(autoLive = false) } }
        await("Demo ansehen"); rule.onNodeWithText("Demo ansehen").performClick(); awaitTag("homeLive")
        repeat(12) { tick(100) }
    }

    @Test fun startUndRueckkehrBehaltenDenFokus() {
        await("Demo ansehen"); repeat(4) { tick(100) }
        assertTrue(focused(), "Einrichtung starten" in focused())
        press(KeyEvent.KEYCODE_DPAD_LEFT); assertTrue(focused(), "Demo ansehen" in focused())
        openDemo()
        assertTrue(focused(), "Live-TV" in focused())
        // Film oeffnen und zurueck: Fokus liegt wieder auf demselben Poster
        rule.runOnUiThread { model.openTab(Tab.FILMS) }; await("Burnout"); repeat(12) { tick(100) }
        var steps = 0
        while ("Burnout" !in focused() && steps++ < 6) press(KeyEvent.KEYCODE_DPAD_DOWN)
        press(KeyEvent.KEYCODE_DPAD_RIGHT); val poster = focused(); assertTrue(poster, "Ciao Bella" in poster)
        press(KeyEvent.KEYCODE_DPAD_CENTER); await("Details"); repeat(8) { tick(100) }
        assertTrue(focused(), "Abspielen" in focused())
        press(KeyEvent.KEYCODE_BACK); await("Filme"); repeat(8) { tick(100) }
        assertEquals(poster, focused()); assertEquals(Tab.FILMS.ordinal, model.tab.value)
    }

    @Test fun formularLaesstSichOhneTouchAusfuellen() {
        await("Demo ansehen"); repeat(4) { tick(100) }
        press(KeyEvent.KEYCODE_DPAD_CENTER); await("Server-URL"); repeat(8) { tick(100) }
        val seen = ArrayList<String>()
        repeat(7) { press(KeyEvent.KEYCODE_DPAD_DOWN); seen += focused() }
        for (name in listOf("Name der Liste", "Server-URL", "Anmelden & synchronisieren")) assertTrue("$name fehlt in $seen", seen.any { name in it })
        press(KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_UP); assertTrue(focused(), "Benutzername" in focused() || "Passwort" in focused())
    }

    @Test fun programmfuehrerFolgtDemFokus() {
        openDemo()
        rule.runOnUiThread { model.openTab(Tab.EPG) }; await("Jetzt"); repeat(12) { tick(100) }
        var steps = 0
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        while (" – " !in focused() && steps++ < 6) press(KeyEvent.KEYCODE_DPAD_RIGHT)
        fun start() = Regex("(\\d\\d):(\\d\\d) –").find(focused())!!.let { it.groupValues[1].toInt() * 60 + it.groupValues[2].toInt() }
        var last = start()
        // Erst zurueck, dann vor: So bleibt der Test unabhaengig davon, wie nah das Tagesende ist.
        repeat(2) { press(KeyEvent.KEYCODE_DPAD_LEFT); assertTrue("$last -> ${focused()}", start() < last); last = start() }
        repeat(2) { press(KeyEvent.KEYCODE_DPAD_RIGHT); assertTrue("$last -> ${focused()}", start() > last); last = start() }
        val before = focused(); press(KeyEvent.KEYCODE_DPAD_DOWN); assertNotEquals(before, focused()); assertTrue(focused(), " – " in focused())
        assertEquals(Tab.EPG.ordinal, model.tab.value)
    }

    @Test fun sendertastenImVollbild() {
        openDemo()
        // Der Ladekreis des Players laeuft endlos, deshalb die Zeit hier von Hand weiterstellen.
        rule.mainClock.autoAdvance = false
        rule.runOnUiThread { model.openChannel("live:eins") }; repeat(8) { tick(100) }
        runBlocking { model.resolve("live:eins") }!!.let { rule.runOnUiThread { model.openPlayer(it) } }; repeat(8) { tick(100) }
        press(KeyEvent.KEYCODE_CHANNEL_UP); assertEquals("live:wissen", model.channelKey.value)
        press(KeyEvent.KEYCODE_CHANNEL_DOWN, KeyEvent.KEYCODE_CHANNEL_DOWN); assertEquals("live:arena", model.channelKey.value)
        assertEquals(Screen.PLAYER, model.stack.value.last().screen)
        repeat(2) { if (model.stack.value.isNotEmpty()) press(KeyEvent.KEYCODE_BACK) }
        assertTrue(model.stack.value.isEmpty()); assertEquals(Tab.LIVE.ordinal, model.tab.value)
    }

    @Test fun leisteWechseltAnsichtUndBehaeltFokus() {
        openDemo()
        repeat(4) { press(KeyEvent.KEYCODE_DPAD_DOWN) }
        repeat(6) { press(KeyEvent.KEYCODE_DPAD_RIGHT) }
        assertTrue(focused(), "Einstellungen" in focused())
        press(KeyEvent.KEYCODE_DPAD_CENTER); await("Startassistent"); repeat(10) { tick(100) }
        assertTrue(focused(), "Einstellungen" in focused()); assertEquals(Tab.PREFS.ordinal, model.tab.value)
    }
}
