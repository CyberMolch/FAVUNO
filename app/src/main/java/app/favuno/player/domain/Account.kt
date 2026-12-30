package app.favuno.player.domain

/** Kontodaten des Anbieters. expiresAt in Millisekunden, null = nicht bekannt. */
data class Account(val status: String?, val expiresAt: Long?, val maxConnections: Int?, val hlsAllowed: Boolean, val tsAllowed: Boolean) {
    companion object {
        private const val MIN = 946_684_800L // 01.01.2000
        private const val MAX = 7_258_118_400L // 01.01.2200

        /** Unix-Zeit in Sekunden. Nur eindeutig in Millisekunden liegende Werte werden umgerechnet. 0, null und Unsinn ergeben null. */
        fun parseExpiry(raw: String?): Long? {
            val n = raw?.trim()?.let { it.toLongOrNull() ?: it.toDoubleOrNull()?.takeIf { d -> d.isFinite() && d == Math.floor(d) }?.toLong() } ?: return null
            return when (n) {
                in MIN..MAX -> n * 1000
                in MIN * 1000..MAX * 1000 -> n
                else -> null
            }
        }

        private val GOOD = setOf("active", "trial", "ok")
        /** Vom Anbieter gemeldeter Sperr- oder Ablaufstatus, der vor jeder Restlaufzeit Vorrang hat. */
        fun problem(status: String?): Problem? = when (val s = status?.trim()?.lowercase().orEmpty()) {
            "" -> null
            in GOOD -> null
            "expired" -> Problem.EXPIRED
            "banned", "blocked" -> Problem.BLOCKED
            "disabled", "inactive" -> Problem.DISABLED
            else -> if ("ban" in s || "block" in s) Problem.BLOCKED else Problem.OTHER
        }
    }

    enum class Problem { EXPIRED, BLOCKED, DISABLED, OTHER }
}

/** Kurzanzeige der Laufzeit. Reine Berechnung, damit sie mit feststehender Uhr pruefbar ist. */
sealed interface Validity {
    data class Days(val days: Int, val warn: Boolean) : Validity
    data object UnderOneDay : Validity
    data object Expired : Validity
    data object Unknown : Validity
    data object PlaylistOnly : Validity
    data object Demo : Validity
    data class Problem(val problem: Account.Problem) : Validity

    companion object {
        private const val DAY = 86_400_000L
        fun of(status: String?, expiresAt: Long?, now: Long): Validity {
            Account.problem(status)?.let { return if (it == Account.Problem.EXPIRED) Expired else Problem(it) }
            if (expiresAt == null) return Unknown
            val left = expiresAt - now
            return when {
                left <= 0 -> Expired
                left < DAY -> UnderOneDay
                else -> (left / DAY).toInt().let { Days(it, it <= 3) }
            }
        }
    }
}
