package app.favuno.player.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

enum class BufferMode { SHORT, NORMAL, LARGE }
enum class LiveFormat { AUTO, HLS, TS }

/** Bildformat im Vollbild. [ratio]: erzwungenes Seitenverhaeltnis. FILL schneidet Raender ab, STRETCH verzerrt. */
enum class PictureFormat(val ratio: Float? = null) { ORIGINAL, WIDE(16f / 9f), CLASSIC(4f / 3f), CINEMA(21f / 9f), FILL, STRETCH }

data class Settings(
    val activeSource: Long? = null,
    val profileName: String = "",
    val softwareDecoder: Boolean = false,
    val buffer: BufferMode = BufferMode.NORMAL,
    val liveFormat: LiveFormat = LiveFormat.AUTO,
    val autoLive: Boolean = true,
    val autoNext: Boolean = true,
    val picture: PictureFormat = PictureFormat.ORIGINAL,
    val audioLanguage: String = "de",
    val subtitles: Boolean = false,
    val subtitleLanguage: String = "de",
    val subtitleScale: Float = 1f,
    val refreshHours: Int = 24,
    val refreshWifiOnly: Boolean = false,
    val parental: Boolean = false,
    val hasPin: Boolean = false,
    val reminderLeadMinutes: Int = 5,
    val swipeControls: Boolean = true,
)

sealed interface PinResult {
    data object Ok : PinResult
    data object Wrong : PinResult
    data class Locked(val seconds: Long) : PinResult
}

val Context.favunoDataStore: DataStore<Preferences> by preferencesDataStore("settings")

class SettingsStore(private val store: DataStore<Preferences>, private val now: () -> Long = System::currentTimeMillis) {
    private object K {
        val source = longPreferencesKey("source"); val profile = stringPreferencesKey("profile"); val sw = booleanPreferencesKey("software_decoder")
        val buffer = stringPreferencesKey("buffer"); val format = stringPreferencesKey("live_format"); val autoLive = booleanPreferencesKey("auto_live")
        val autoNext = booleanPreferencesKey("auto_next"); val picture = stringPreferencesKey("picture_format"); /** Bis 1.0.4 */ val zoom = booleanPreferencesKey("zoom"); val audio = stringPreferencesKey("audio_language")
        val subs = booleanPreferencesKey("subtitles"); val subLang = stringPreferencesKey("subtitle_language"); val subScale = floatPreferencesKey("subtitle_scale")
        val refresh = intPreferencesKey("refresh_hours"); val wifi = booleanPreferencesKey("refresh_wifi"); val parental = booleanPreferencesKey("parental")
        val pin = stringPreferencesKey("pin"); val pinFails = intPreferencesKey("pin_fails"); val pinUntil = longPreferencesKey("pin_until"); val lead = intPreferencesKey("reminder_lead")
        val swipe = booleanPreferencesKey("swipe_controls")
    }

    val flow: Flow<Settings> = store.data.map { p ->
        val d = Settings()
        Settings(
            p[K.source], p[K.profile] ?: d.profileName, p[K.sw] ?: d.softwareDecoder, enumOr(p[K.buffer], d.buffer), enumOr(p[K.format], d.liveFormat),
            p[K.autoLive] ?: d.autoLive, p[K.autoNext] ?: d.autoNext, enumOr(p[K.picture], if (p[K.zoom] == true) PictureFormat.FILL else d.picture), p[K.audio] ?: d.audioLanguage, p[K.subs] ?: d.subtitles,
            p[K.subLang] ?: d.subtitleLanguage, p[K.subScale] ?: d.subtitleScale, p[K.refresh] ?: d.refreshHours, p[K.wifi] ?: d.refreshWifiOnly,
            p[K.parental] ?: d.parental, p[K.pin] != null, p[K.lead] ?: d.reminderLeadMinutes, p[K.swipe] ?: d.swipeControls,
        )
    }.distinctUntilChanged()

    suspend fun current() = flow.first()

    /** Speichert alle Felder ausser PIN. */
    suspend fun update(change: (Settings) -> Settings) {
        val s = change(current())
        store.edit { p ->
            if (s.activeSource == null) p.remove(K.source) else p[K.source] = s.activeSource
            p[K.profile] = s.profileName; p[K.sw] = s.softwareDecoder; p[K.buffer] = s.buffer.name; p[K.format] = s.liveFormat.name
            p[K.autoLive] = s.autoLive; p[K.autoNext] = s.autoNext; p[K.picture] = s.picture.name; p[K.audio] = s.audioLanguage; p[K.subs] = s.subtitles
            p[K.subLang] = s.subtitleLanguage; p[K.subScale] = s.subtitleScale; p[K.refresh] = s.refreshHours; p[K.wifi] = s.refreshWifiOnly
            p[K.parental] = s.parental; p[K.lead] = s.reminderLeadMinutes; p[K.swipe] = s.swipeControls
        }
    }

    suspend fun setPin(pin: String) {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val value = Base64.getEncoder().encodeToString(salt) + ":" + Base64.getEncoder().encodeToString(hash(pin, salt))
        store.edit { it[K.pin] = value; it.remove(K.pinFails); it.remove(K.pinUntil) }
    }

    /** Nach fuenf Fehlversuchen steigt die Wartezeit, auch ueber einen Neustart hinweg. */
    suspend fun checkPin(pin: String): PinResult {
        val p = store.data.first()
        val until = p[K.pinUntil] ?: 0
        if (until > now()) return PinResult.Locked((until - now() + 999) / 1000)
        val (salt, expected) = (p[K.pin] ?: return PinResult.Ok).split(':').map { Base64.getDecoder().decode(it) }
        if (MessageDigest.isEqual(hash(pin, salt), expected)) {
            store.edit { it.remove(K.pinFails); it.remove(K.pinUntil) }
            return PinResult.Ok
        }
        val fails = (p[K.pinFails] ?: 0) + 1
        val wait = if (fails < 5) 0L else 30_000L shl minOf(fails - 5, 6)
        store.edit { it[K.pinFails] = fails; if (wait > 0) it[K.pinUntil] = now() + wait }
        return if (wait > 0) PinResult.Locked(wait / 1000) else PinResult.Wrong
    }

    private fun hash(pin: String, salt: ByteArray): ByteArray =
        SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(PBEKeySpec(pin.toCharArray(), salt, 60_000, 256)).encoded

    private inline fun <reified E : Enum<E>> enumOr(name: String?, default: E): E = enumValues<E>().firstOrNull { it.name == name } ?: default
}
