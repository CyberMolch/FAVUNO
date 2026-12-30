package app.favuno.player

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import app.favuno.player.data.db.FavunoDatabase
import app.favuno.player.data.prefs.SettingsStore
import app.favuno.player.data.secure.SecretBox
import java.io.File
import java.util.Base64
import java.util.TimeZone

/** Nur fuer Tests: Robolectric hat keinen Android Keystore. Der Kontext wird wie bei AES-GCM mitgeprueft. */
class FakeSecretBox : SecretBox {
    override fun seal(plain: String, context: String): ByteArray = Base64.getEncoder().encode("$context\u0000$plain".toByteArray().map { (it.toInt() xor 0x5a).toByte() }.toByteArray())
    override fun open(sealed: ByteArray, context: String): String? =
        String(Base64.getDecoder().decode(sealed).map { (it.toInt() xor 0x5a).toByte() }.toByteArray()).takeIf { it.startsWith("$context\u0000") }?.substringAfter('\u0000')
}

/** 30.12.2026, 20:42 Uhr in Berlin, wie in den Referenzbildern. */
const val NOW = 1_798_659_720_000L

class TestApp : FavunoApp() {
    override fun createContainer(): AppContainer {
        TimeZone.setDefault(TimeZone.getTimeZone("Europe/Berlin"))
        val db = Room.inMemoryDatabaseBuilder(this, FavunoDatabase::class.java).allowMainThreadQueries().build()
        val store = PreferenceDataStoreFactory.create { File.createTempFile("settings", ".preferences_pb").also { it.delete() } }
        return AppContainer(this, FakeSecretBox(), db, SettingsStore(store) { NOW }, { NOW })
    }
    override val crossfade = false
    override fun startBackgroundWork() = Unit
}

fun fixture(name: String) = TestApp::class.java.classLoader!!.getResourceAsStream(name)!!
