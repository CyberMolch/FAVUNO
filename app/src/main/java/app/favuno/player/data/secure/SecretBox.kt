package app.favuno.player.data.secure

import android.content.Context
import com.google.crypto.tink.Aead
import com.google.crypto.tink.KeyTemplates
import com.google.crypto.tink.RegistryConfiguration
import com.google.crypto.tink.aead.AeadConfig
import com.google.crypto.tink.integration.android.AndroidKeysetManager
import org.json.JSONObject

/** Authentifizierte Verschluesselung fuer Zugangsdaten und Adressen. */
interface SecretBox {
    fun seal(plain: String, context: String): ByteArray
    /** Null, wenn der Schluessel nicht mehr vorhanden ist. Die Quelle verlangt dann eine neue Anmeldung. */
    fun open(sealed: ByteArray, context: String): String?
}

/** AES-256-GCM ueber Google Tink. Der Schluesselbund ist mit einem Schluessel aus dem Android Keystore verschluesselt. */
class KeystoreSecretBox(context: Context) : SecretBox {
    private val aead: Aead by lazy {
        AeadConfig.register()
        AndroidKeysetManager.Builder()
            .withSharedPref(context.applicationContext, "keyset", "favuno_keyset")
            .withKeyTemplate(KeyTemplates.get("AES256_GCM"))
            .withMasterKeyUri("android-keystore://favuno_master")
            .build().keysetHandle.getPrimitive(RegistryConfiguration.get(), Aead::class.java)
    }
    override fun seal(plain: String, context: String): ByteArray = aead.encrypt(plain.toByteArray(), context.toByteArray())
    override fun open(sealed: ByteArray, context: String): String? = runCatching { String(aead.decrypt(sealed, context.toByteArray())) }.getOrNull()
}

/** Zugangsdaten einer Quelle. toString gibt absichtlich keine Werte aus. */
class SourceSecret(val server: String? = null, val username: String? = null, val password: String? = null, val listUrl: String? = null, val epgUrl: String? = null) {
    fun toJson(): String = JSONObject().putOpt("s", server).putOpt("u", username).putOpt("p", password).putOpt("l", listUrl).putOpt("e", epgUrl).toString()
    fun copy(epgUrl: String?) = SourceSecret(server, username, password, listUrl, epgUrl)
    override fun toString() = "SourceSecret(***)"

    companion object {
        fun fromJson(text: String) = JSONObject(text).run {
            fun s(k: String) = if (has(k)) getString(k) else null
            SourceSecret(s("s"), s("u"), s("p"), s("l"), s("e"))
        }
    }
}
