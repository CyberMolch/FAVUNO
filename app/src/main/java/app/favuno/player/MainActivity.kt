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
        enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))
        if (savedInstanceState == null) handle(intent)
        setContent { FavunoRoot(model, coldStart = savedInstanceState == null) }
    }

    override fun onDestroy() { if (isFinishing) (application as FavunoApp).container.volume.onClosed(); super.onDestroy() }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); handle(intent) }

    private fun handle(intent: Intent) {
        val id = intent.getLongExtra(ReminderManager.EXTRA_ID, -1)
        if (id >= 0) { intent.removeExtra(ReminderManager.EXTRA_ID); model.openReminder(id) }
    }
}
