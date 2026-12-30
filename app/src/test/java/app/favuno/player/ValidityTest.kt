package app.favuno.player

import app.favuno.player.domain.Account
import app.favuno.player.domain.Validity
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.core.app.ApplicationProvider
import android.content.Context

@RunWith(AndroidJUnit4::class)
class ValidityTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private fun text(v: Validity) = when (v) {
        is Validity.Days -> context.resources.getQuantityString(R.plurals.days_left, v.days, v.days)
        Validity.UnderOneDay -> context.getString(R.string.under_24h)
        Validity.Expired -> context.getString(R.string.expired)
        else -> context.getString(R.string.validity_unknown)
    }

    @Test fun mitgelieferteFaelle() {
        val root = JSONObject(fixture("laufzeit.json").reader().readText())
        val now = root.getLong("now_epoch_seconds") * 1000
        val cases = root.getJSONArray("cases")
        for (i in 0 until cases.length()) {
            val c = cases.getJSONObject(i)
            val raw = if (c.isNull("exp_date")) null else c.get("exp_date").toString()
            assertEquals("exp_date=$raw", c.getString("expected"), text(Validity.of("Active", Account.parseExpiry(raw), now)))
        }
    }

    @Test fun warnungUndGrenzen() {
        val day = 86_400_000L
        assertTrue((Validity.of("Active", NOW + 3 * day, NOW) as Validity.Days).warn)
        assertTrue(!(Validity.of("Active", NOW + 4 * day, NOW) as Validity.Days).warn)
        assertEquals(Validity.UnderOneDay, Validity.of(null, NOW + 1, NOW))
        assertEquals(Validity.Expired, Validity.of(null, NOW, NOW))
    }

    @Test fun anbieterstatusHatVorrang() {
        val later = NOW + 28 * 86_400_000L
        assertEquals(Validity.Problem(Account.Problem.BLOCKED), Validity.of("Banned", later, NOW))
        assertEquals(Validity.Problem(Account.Problem.DISABLED), Validity.of("Disabled", later, NOW))
        assertEquals(Validity.Expired, Validity.of("Expired", later, NOW))
        assertEquals(Validity.Unknown, Validity.of(null, null, NOW))
    }

    @Test fun werte() {
        assertEquals(1801078920000L, Account.parseExpiry(" 1801078920 "))
        assertEquals(1801078920000L, Account.parseExpiry("1801078920.0"))
        for (bad in listOf(null, "", "0", "-1", "null", "defekt", "12345", "99999999999999999", "NaN")) assertEquals(null, Account.parseExpiry(bad))
    }
}
