package app.favuno.player

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.favuno.player.data.db.FavunoDatabase
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import app.favuno.player.data.prefs.PictureFormat
import app.favuno.player.data.prefs.PinResult
import app.favuno.player.data.prefs.SettingsStore
import app.favuno.player.data.prefs.BufferMode
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class SettingsAndMigrationTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    /**
     * Legt fuer jedes je ausgelieferte Schema (app/schemas) eine Datenbank samt Nutzerdaten an und oeffnet sie mit der
     * aktuellen Version. Fehlt nach einer Schemaaenderung die Migration, schlaegt dieser Test fehl.
     */
    @Test fun jedesSchemaLaesstSichOhneDatenverlustOeffnen() = runBlocking {
        val dir = File("schemas/app.favuno.player.data.db.FavunoDatabase")
        val files = dir.listFiles { f -> f.extension == "json" }.orEmpty()
        assertTrue("Schemas fehlen in ${dir.absolutePath}", files.isNotEmpty())
        assertTrue(File(dir, "${FavunoDatabase.VERSION}.json").exists())
        for (file in files) {
            val schema = JSONObject(file.readText()).getJSONObject("database")
            val name = "migration-${file.nameWithoutExtension}.db"
            context.deleteDatabase(name)
            val path = context.getDatabasePath(name).also { it.parentFile!!.mkdirs() }
            SQLiteDatabase.openOrCreateDatabase(path, null).use { raw ->
                val entities = schema.getJSONArray("entities")
                for (i in 0 until entities.length()) {
                    val e = entities.getJSONObject(i); val table = e.getString("tableName")
                    raw.execSQL(e.getString("createSql").replace("\${TABLE_NAME}", table))
                    e.optJSONArray("indices")?.let { ix -> for (k in 0 until ix.length()) raw.execSQL(ix.getJSONObject(k).getString("createSql").replace("\${TABLE_NAME}", table)) }
                }
                val setup = schema.getJSONArray("setupQueries"); for (i in 0 until setup.length()) raw.execSQL(setup.getString(i))
                raw.version = schema.getInt("version")
                raw.execSQL("INSERT INTO sources(id,name,type,remember,allowInsecure,draft,hlsAllowed,tsAllowed,epgChannels,epgGeneration,skippedEntries,createdAt) VALUES(7,'Zuhause','M3U_URL',1,0,0,1,1,0,0,0,1)")
                raw.execSQL("INSERT INTO marks(sourceId,kind,`key`,addedAt) VALUES(7,'favorite','live:a',1)")
                raw.execSQL("INSERT INTO progress(sourceId,`key`,parentKey,positionMs,durationMs,completed,updatedAt) VALUES(7,'movie:a','movie:a',42000,90000,0,1)")
                raw.execSQL("INSERT INTO reminders(id,sourceId,channelKey,channelName,title,start,stop) VALUES(3,7,'live:a','A','Titel',10,20)")
            }
            val db = FavunoDatabase.open(context, name)
            assertEquals("Zuhause", db.sources().all().single().name)
            assertEquals(listOf("live:a"), db.user().observeMarks(7, "favorite").first())
            assertEquals(42000L, db.user().progress(7, "movie:a")!!.positionMs)
            assertEquals("Titel", db.user().reminder(3)!!.title)
            db.close()
        }
    }

    @Test fun fuellendesBildAusAlterVersionBleibt() = runBlocking {
        val file = File.createTempFile("alt", ".preferences_pb").also { it.delete() }
        val raw = PreferenceDataStoreFactory.create { file }
        val store = SettingsStore(raw) { NOW }
        assertEquals(PictureFormat.ORIGINAL, store.current().picture)
        raw.edit { it[booleanPreferencesKey("zoom")] = true }; assertEquals(PictureFormat.FILL, store.current().picture)
        store.update { it.copy(picture = PictureFormat.ORIGINAL) }; assertEquals(PictureFormat.ORIGINAL, store.current().picture)
    }

    @Test fun einstellungenUndPin() = runBlocking {
        var now = NOW
        val file = File.createTempFile("set", ".preferences_pb").also { it.delete() }
        val store = SettingsStore(PreferenceDataStoreFactory.create { file }) { now }
        store.update { it.copy(activeSource = 5, buffer = BufferMode.LARGE, profileName = "Sven") }
        assertEquals(5L, store.current().activeSource); assertEquals(BufferMode.LARGE, store.current().buffer)
        store.setPin("1234")
        assertTrue(store.current().hasPin)
        assertTrue("PIN darf nicht im Klartext liegen", "1234" !in file.readText(Charsets.ISO_8859_1))
        repeat(4) { assertEquals(PinResult.Wrong, store.checkPin("0000")) }
        assertEquals(PinResult.Locked(30), store.checkPin("0000"))
        assertEquals("Auch die richtige PIN wartet", PinResult.Locked(30), store.checkPin("1234"))
        now += 30_001
        assertEquals(PinResult.Ok, store.checkPin("1234"))
    }
}
