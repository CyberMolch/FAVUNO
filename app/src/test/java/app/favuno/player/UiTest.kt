package app.favuno.player

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.geometry.Offset
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.favuno.player.data.prefs.PinResult
import app.favuno.player.ui.Phase
import app.favuno.player.ui.Route
import app.favuno.player.ui.Screen
import app.favuno.player.ui.Tab
import app.favuno.player.ui.AppViewModel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.Duration

/** Oberflaechentests mit der echten Activity, ohne Netzwerk. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w412dp-h892dp-notlong-port-xhdpi")
class UiTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val container get() = (rule.activity.application as FavunoApp).container
    private val model get() = androidx.lifecycle.ViewModelProvider(rule.activity)[AppViewModel::class.java]

    /** Robolectric haelt die Uhr an. Verzoegerungen wie das Entprellen der Suche brauchen Vorlauf. */
    private fun tick() = rule.runOnUiThread { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(60)) }
    private fun await(text: String) = rule.waitUntil(15_000) { tick(); rule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
    private fun awaitTag(tag: String) = rule.waitUntil(15_000) { tick(); rule.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty() }
    private fun openDemo() {
        runBlocking { container.settings.update { it.copy(autoLive = false) } }
        await("Demo ansehen"); rule.onNodeWithText("Demo ansehen").performScrollTo().performClick(); awaitTag("homeLive")
    }
    private fun rotate(landscape: Boolean) { RuntimeEnvironment.setQualifiers(if (landscape) "w920dp-h440dp-notlong-land-xhdpi" else "w412dp-h892dp-notlong-port-xhdpi"); rule.activityRule.scenario.recreate(); rule.waitForIdle() }

    @Test fun erststartZeigtAssistentMitDreiWegen() {
        await("Willkommen bei FAVUNO")
        for (t in listOf("Xtream Codes", "M3U-Link", "Lokale M3U-Datei", "Einrichtung starten")) rule.onNodeWithText(t).assertExists()
        rule.onNodeWithText("Einrichtung starten").performScrollTo().performClick()
        await("Server-URL")
        rule.onNodeWithTag("submit").performClick()
        await("Diese Adresse ist nicht gültig. Beispiel: https://tv.example.org:443")
        rule.onNode(hasSetTextAction() and hasContentDescription("Server-URL")).performScrollTo().performTextInput("http://tv.example.org")
        rule.onNode(hasSetTextAction() and hasContentDescription("Benutzername")).performScrollTo().performTextInput("nutzer")
        rule.onNode(hasSetTextAction() and hasContentDescription("Passwort")).performScrollTo().performTextInput("geheim")
        rule.onNodeWithTag("submit").performClick()
        // http ohne ausdrueckliche Erlaubnis verbindet nicht
        await("Die Adresse beginnt mit http://. Nutze https:// oder erlaube die unverschlüsselte Verbindung ausdrücklich.")
        // Eingaben ueberstehen das Drehen
        rotate(true)
        rule.onNode(hasSetTextAction() and hasContentDescription("Server-URL")).assertTextContains("http://tv.example.org")
        assertEquals(Phase.SETUP, model.phase.value)
    }

    @Test fun navigationUndZurueck() {
        openDemo()
        listOf("Live-TV" to "Senderliste", "Multi-EPG" to "Jetzt", "Filme" to "Weiter mit Orbit 9", "Serien" to "Weiter mit Kaltwasser · S1 F2", "Einstellungen" to "Startassistent").forEachIndexed { i, (_, expect) -> rule.onNodeWithTag("nav${i + 1}").performClick(); await(expect) }
        rule.onNodeWithTag("prefHELP").performScrollTo().performClick(); await("Lizenzen")
        rule.onNodeWithText("Lizenzen").performScrollTo().performClick(); await("Lucide (ISC)")
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }; await("Datenschutz")
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }; await("Startassistent")
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }; awaitTag("homeLive")
        assertEquals(0, model.tab.value)
    }

    @Test fun drehenErhaeltSeiteSucheUndSender() {
        openDemo()
        rule.runOnUiThread { model.go(Screen.SEARCH) }; await("Wonach suchst du?")
        rule.onNode(hasSetTextAction()).performTextInput("orbit"); await("Orbit 9")
        rotate(true); await("Orbit 9")
        rule.onNode(hasSetTextAction()).assertTextContains("orbit")
        assertEquals(Screen.SEARCH, model.stack.value.last().screen)
        rule.runOnUiThread { model.openChannel("live:fjord") }; await("Tages-EPG")
        rotate(false); await("Tages-EPG")
        assertEquals("live:fjord", model.channelKey.value); assertEquals(Tab.LIVE.ordinal, model.tab.value)
    }

    @Test fun sucheAusFilmenUndSerien() {
        openDemo()
        rule.runOnUiThread { model.openTab(Tab.FILMS) }; await("Weiter mit Orbit 9")
        rule.onAllNodes(hasContentDescription("Filme durchsuchen")).onFirst().performClick(); await("Wonach suchst du?")
        rule.onNode(hasSetTextAction()).performTextInput("ORBIT"); await("Filme · 1")
        rule.onNode(hasTestTag("searchResults")).assertIsDisplayed(); rule.onNodeWithText("Orbit 9").assertIsDisplayed()
        // Im falschen Bereich fuehrt ein Knopf zu allen Treffern
        rule.onNodeWithText("Serien · 0").performScrollTo().performClick(); await("Überall suchen")
        rule.onNodeWithText("Überall suchen").performClick(); await("Orbit 9")
        rule.onNodeWithText("Orbit 9").performClick(); await("Details")
        assertEquals("movie:", model.stack.value.last().arg.take(6))
        // Zurueck bleibt die Suche erhalten, beim Verlassen wird sie geleert
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }; await("Orbit 9")
    }

    @Test fun wischenRegeltHelligkeitUndLautstaerke() {
        openDemo()
        val audio = rule.activity.getSystemService(android.media.AudioManager::class.java)
        val stream = android.media.AudioManager.STREAM_MUSIC
        audio.setStreamVolume(stream, 3, 0)
        fun light() = rule.activity.window.attributes.screenBrightness
        rule.runOnUiThread { model.go(Screen.PLAYER, "live:fjord") }; awaitTag("player")
        fun swipe(x: Float, from: Float, to: Float) { rule.onNodeWithTag("player").performTouchInput { swipe(Offset(width * x, height * from), Offset(width * x, height * to), 400) }; rule.waitForIdle() }
        swipe(.85f, .8f, .65f); val louder = audio.getStreamVolume(stream); assertTrue("$louder", louder > 3); assertEquals(-1f, light())
        swipe(.85f, .2f, .75f); assertEquals(0, audio.getStreamVolume(stream))
        swipe(.15f, .8f, .2f); assertEquals(1f, light()); assertEquals(0, audio.getStreamVolume(stream))
        swipe(.15f, .2f, .8f); assertEquals(.02f, light())
        rotate(true); awaitTag("player"); assertEquals(.02f, light()); rotate(false); awaitTag("player"); assertEquals(.02f, light())
        // Am Rand gehoert das Wischen dem System
        swipe(.15f, .995f, .5f); assertEquals(.02f, light())
        // In der Senderliste mit Livebild bleibt beides
        val quiet = audio.getStreamVolume(stream); assertTrue(quiet != 3)
        rule.runOnUiThread { model.back(); model.openTab(Tab.LIVE) }; await("Senderliste"); assertEquals(.02f, light()); assertEquals(quiet, audio.getStreamVolume(stream))
        // App nur verlassen: draussen gelten die Werte des Geraets, bei der Rueckkehr wieder die eigenen
        val scenario = rule.activityRule.scenario
        scenario.moveToState(androidx.lifecycle.Lifecycle.State.STARTED); assertEquals(3, audio.getStreamVolume(stream)); assertTrue("${light()}", light() != .02f)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1)); assertEquals(-1f, light())
        scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED); assertEquals(quiet, audio.getStreamVolume(stream)); assertEquals(.02f, light())
        // Helligkeit am Handy selbst verstellt: Die gilt
        val resolver = rule.activity.contentResolver
        android.provider.Settings.System.putInt(resolver, android.provider.Settings.System.SCREEN_BRIGHTNESS_MODE, 0); android.provider.Settings.System.putInt(resolver, android.provider.Settings.System.SCREEN_BRIGHTNESS, 77)
        rule.runOnUiThread { container.brightness.followDevice() }; assertEquals(-1f, light())
        // Abgeschaltet passiert nichts
        runBlocking { container.settings.update { it.copy(swipeControls = false) } }; rule.waitUntil(5_000) { tick(); model.settings.value?.swipeControls == false }
        rule.runOnUiThread { model.go(Screen.PLAYER, "live:fjord") }; awaitTag("player")
        swipe(.15f, .8f, .2f); assertEquals(-1f, light())
    }

    @Test fun bildformatWaehlen() {
        openDemo()
        rotate(true); rule.runOnUiThread { model.go(Screen.PLAYER, "live:fjord") }; awaitTag("player")
        fun ratio() = rule.onNodeWithTag("video", useUnmergedTree = true).fetchSemanticsNode().size.let { it.width.toFloat() / it.height }
        fun pick(name: String) {
            rule.waitUntil(8_000) { tick(); if (rule.onAllNodes(hasContentDescription("Bildformat")).fetchSemanticsNodes().isEmpty()) rule.onNodeWithTag("player").performClick(); rule.onAllNodes(hasContentDescription("Bildformat")).fetchSemanticsNodes().isNotEmpty() }
            rule.onNode(hasContentDescription("Bildformat")).performClick(); await(name); rule.onNodeWithText(name).performScrollTo().performClick(); rule.waitForIdle()
        }
        val full = ratio()
        for ((name, value) in listOf("4:3" to 4f / 3, "16:9" to 16f / 9, "21:9" to 21f / 9, "Strecken, Bild verzerren" to full, "Original" to full)) {
            pick(name); rule.waitUntil(5_000) { tick(); kotlin.math.abs(ratio() - value) < .02f }
        }
        pick("4:3"); rule.waitUntil(5_000) { tick(); model.settings.value?.picture == app.favuno.player.data.prefs.PictureFormat.CLASSIC }
        rotate(false); awaitTag("player"); assertEquals(4f / 3, ratio(), .02f)
    }

    @Test fun beendenSetztHelligkeitUndLautstaerkeZurueck() {
        openDemo()
        val levels = container
        val audio = rule.activity.getSystemService(android.media.AudioManager::class.java)
        val stream = android.media.AudioManager.STREAM_MUSIC
        audio.setStreamVolume(stream, 3, 0)
        rule.runOnUiThread { levels.volume.set(1f); levels.brightness.set(1f) }; assertTrue(audio.getStreamVolume(stream) > 3)
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed(); assertTrue(rule.activity.isFinishing) }
        rule.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.DESTROYED)
        assertEquals(3, audio.getStreamVolume(stream)); assertEquals(-1f, levels.brightness.chosen)
        levels.volume.resume(); assertEquals(3, audio.getStreamVolume(stream))
    }

    @Test fun liveTvOeffnetImmerDieSenderliste() {
        openDemo()
        for (gone in listOf("Meine Sender", "Sender entdecken", "Jetzt im TV", "Weiterschauen")) assertTrue(gone, rule.onAllNodesWithText(gone).fetchSemanticsNodes().isEmpty())
        rule.runOnUiThread { model.setLiveMode(1) }; rule.onNodeWithTag("homeLive").performClick(); await("Senderliste"); assertEquals(0, model.liveMode.value)
        rule.runOnUiThread { model.setLiveMode(1); model.openTab(Tab.FILMS) }; await("Weiter mit Orbit 9")
        rule.onNodeWithTag("nav1").performClick(); await("Senderliste"); assertEquals(0, model.liveMode.value)
    }

    @Test fun multiEpgZeigtNichtsAusgeblendetes() {
        openDemo()
        val all = runBlocking { container.db.channels().all(container.settings.current().activeSource!!) }
        val first = all.first { it.key == "live:fjord" }
        rule.runOnUiThread { model.openTab(Tab.EPG) }; awaitTag("epgRows")
        fun shown(name: String) = rule.onAllNodes(hasContentDescription(name)).fetchSemanticsNodes().isNotEmpty()
        rule.waitUntil(8_000) { tick(); shown(first.name) }
        // Bei offenem Multi-EPG ausgeblendet: verschwindet sofort
        rule.runOnUiThread { model.setHidden(app.favuno.player.data.db.MarkEntity.HIDDEN, listOf(first.key), true) }; rule.waitUntil(8_000) { tick(); !shown(first.name) }
        rule.runOnUiThread { model.openTab(Tab.HOME) }; awaitTag("homeLive"); rule.runOnUiThread { model.openTab(Tab.EPG) }; awaitTag("epgRows"); assertTrue(!shown(first.name))
        rule.runOnUiThread { model.setHidden(app.favuno.player.data.db.MarkEntity.HIDDEN, listOf(first.key), false) }; rule.waitUntil(8_000) { tick(); shown(first.name) }
        // Ganze Kategorie
        rule.runOnUiThread { model.setHidden(app.favuno.player.data.db.MarkEntity.HIDDEN_CATEGORY, listOf("LIVE|${first.category}"), true) }; rule.waitUntil(8_000) { tick(); !shown(first.name) }
    }

    @Test fun senderAusblendenUndWiederEinblenden() {
        openDemo()
        val all = runBlocking { container.db.channels().all(container.settings.current().activeSource!!) }
        val name = all.first { it.key == "live:fjord" }.name
        rule.runOnUiThread { model.go(Screen.HIDDEN) }; await("Live-Kategorien")
        rule.onNode(hasSetTextAction()).performTextInput(name); await("Treffer ausblenden (1)")
        rule.onNodeWithText("Treffer ausblenden (1)").performClick(); await("Alle einblenden (1)")
        rule.runOnUiThread { model.openTab(Tab.LIVE); model.setLiveMode(0) }; await("Senderliste")
        runBlocking { assertEquals(all.size - 1, container.db.channels().observe(all[0].sourceId, true).first().size) }
        // Aus der Liste heraus fehlt er auch in der Suche, einblenden bringt ihn zurueck
        rule.runOnUiThread { model.go(Screen.HIDDEN) }; await("Alle einblenden (1)")
        rule.onNodeWithText("Alle einblenden (1)").performClick(); rule.waitUntil(5_000) { tick(); runBlocking { container.db.channels().observe(all[0].sourceId, true).first().size } == all.size }
    }

    @Test fun favoritUndMerkliste() {
        openDemo()
        rule.runOnUiThread { model.setLiveMode(0); model.openTab(Tab.LIVE) }; await("Blick nach Norden")
        rule.onNodeWithContentDescription("ARENA 1 als Favorit").performClick()
        rule.waitUntil(10_000) { "live:arena" !in model.favorites.value }
        rule.runOnUiThread { model.go(Screen.DETAIL, "movie:4") }; await("Burnout")
        rule.onNodeWithText("Merken").performScrollTo().performClick(); await("Gemerkt")
        assertTrue(runBlocking { container.db.user().isMarked(container.session.source.value!!.id, "watchlist", "movie:4") })
    }

    @Test fun jugendschutzSperrtBereiche() {
        openDemo()
        runBlocking { container.settings.setPin("2580"); container.settings.update { it.copy(parental = true) }; container.db.user().lock(app.favuno.player.data.db.LockEntity(container.session.source.value!!.id, "Krimi")) }
        rule.waitUntil(10_000) { container.session.settings.value?.parental == true }
        assertNull(runBlocking { model.resolve("episode:2:1:2") })
        // Der PIN-Dialog selbst wird im Emulator geprueft: Material-Dialoge kommen unter Robolectric nicht zur Ruhe.
        rule.runOnUiThread { assertNull(model.pinRequest.value); model.withPin { }; assertNotEquals(null, model.pinRequest.value); model.pinRequest.value = null }
        assertEquals(PinResult.Wrong, runBlocking { container.settings.checkPin("0000") }); assertEquals(PinResult.Ok, runBlocking { container.settings.checkPin("2580") })
        rule.runOnUiThread { container.session.unlocked.value = true; model.go(Screen.SOURCES) }
        await("Liste hinzufügen")
        assertNotEquals(null, runBlocking { model.resolve("episode:2:1:2") })
    }

    @Test fun wechselAbbrechenBehaeltQuelle() {
        openDemo()
        val id = container.session.source.value!!.id
        rule.runOnUiThread { model.go(Screen.SETUP, "new") }; await("Willkommen bei FAVUNO")
        rule.onNodeWithText("Einrichtung starten").performScrollTo().performClick(); await("Server-URL")
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }; await("Willkommen bei FAVUNO")
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }; awaitTag("homeLive")
        assertEquals(id, container.session.source.value!!.id)
    }

    @Test fun kleinesDisplayMitGrosserSchrift() {
        openDemo()
        RuntimeEnvironment.setFontScale(1.6f); RuntimeEnvironment.setQualifiers("w320dp-h568dp-notlong-port-xhdpi"); rule.activityRule.scenario.recreate()
        for (t in Tab.entries) { rule.runOnUiThread { model.openTab(t) }; rule.waitForIdle(); shot("klein_${t.name.lowercase()}") }
        RuntimeEnvironment.setFontScale(1f)
    }

    // ---- Bildschirmfotos fuer den Vergleich mit den Referenzen: ./gradlew testDebugUnitTest -PfavunoScreenshots=<Ordner> ----

    private fun shot(name: String) {
        val dir = System.getProperty("favuno.screenshots").orEmpty().ifEmpty { return }
        rule.waitForIdle(); repeat(6) { Thread.sleep(60); rule.waitForIdle() }
        val view = rule.activity.window.decorView
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        rule.runOnUiThread { view.draw(Canvas(bitmap)) }
        File(dir).mkdirs(); File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun ansichtenHochUndQuer() {
        await("Willkommen bei FAVUNO"); shot("h_setup"); rotate(true); shot("q_setup"); rotate(false)
        rule.onNodeWithText("Einrichtung starten").performScrollTo().performClick(); await("Server-URL"); shot("h_credentials"); rotate(true); shot("q_credentials"); rotate(false)
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }; await("Demo ansehen")
        openDemo()
        runBlocking { container.settings.update { it.copy(profileName = "Sven") } }
        val pages: List<Pair<String, () -> Unit>> = listOf(
            "home" to { model.openTab(Tab.HOME) }, "live" to { model.setLiveMode(1); model.openTab(Tab.LIVE) }, "channels" to { model.setLiveMode(0) }, "epg" to { model.openTab(Tab.EPG) }, "films" to { model.openTab(Tab.FILMS) },
            "series" to { model.openTab(Tab.SERIES) }, "prefs" to { model.openTab(Tab.PREFS) }, "detail" to { model.go(Screen.DETAIL, "series:2") }, "account" to { model.back(); model.go(Screen.ACCOUNT) }, "sources" to { model.back(); model.go(Screen.SOURCES) },
            "list" to { model.back(); model.go(Screen.LIST) }, "rem" to { model.back(); model.go(Screen.REMINDERS) }, "help" to { model.back(); model.go(Screen.HELP) }, "kids" to { model.back(); model.go(Screen.PARENTAL) },
            "player" to { model.back(); model.go(Screen.PLAYER_PREFS) }, "audio" to { model.back(); model.go(Screen.AUDIO) }, "data" to { model.back(); model.go(Screen.DATA) }, "find" to { model.back(); model.go(Screen.SEARCH) },
        )
        for (landscape in listOf(false, true)) {
            rotate(landscape)
            for ((name, open) in pages) { rule.runOnUiThread(open); rule.waitForIdle(); Thread.sleep(150); shot((if (landscape) "q_" else "h_") + name) }
        }
    }
}
