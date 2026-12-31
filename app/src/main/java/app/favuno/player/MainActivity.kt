package app.favuno.player

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.favuno.player.reminders.ReminderManager
import app.favuno.player.ui.AppViewModel
import app.favuno.player.ui.FavunoRoot

class MainActivity : ComponentActivity() {
    private val model: AppViewModel by viewModels {
        viewModelFactory { initializer { AppViewModel((application as FavunoApp).container, createSavedStateHandle()) } }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        // Neuer Start: nichts aus einer frueheren Sitzung uebernehmen.
        if (savedInstanceState == null) forgetLevels()
        enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))
        if (savedInstanceState == null) handle(intent)
        setContent { FavunoRoot(model, coldStart = savedInstanceState == null) }
    }

    override fun onResume() { super.onResume(); container.brightness.resume(window); container.volume.resume() }

    /**
     * Schon hier und nicht erst in onStop: Wer die App aus der Uebersicht wischt, beendet sie womoeglich vorher.
     * Beim Drehen bleibt alles, wie es ist.
     */
    override fun onPause() {
        if (!isChangingConfigurations) { container.brightness.pause(); container.volume.pause(); if (isFinishing) forgetLevels() }
        super.onPause()
    }

    override fun onDestroy() { if (isFinishing) forgetLevels(); super.onDestroy() }

    override fun onWindowFocusChanged(hasFocus: Boolean) { super.onWindowFocusChanged(hasFocus); if (hasFocus) container.brightness.followDevice() }

    private val container get() = (application as FavunoApp).container
    private fun forgetLevels() { container.brightness.forget(); container.volume.forget() }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); handle(intent) }

    private fun handle(intent: Intent) {
        val id = intent.getLongExtra(ReminderManager.EXTRA_ID, -1)
        if (id >= 0) { intent.removeExtra(ReminderManager.EXTRA_ID); model.openReminder(id) }
    }
}
