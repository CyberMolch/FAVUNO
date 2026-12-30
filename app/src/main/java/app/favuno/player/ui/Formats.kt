package app.favuno.player.ui

import android.content.Context
import app.favuno.player.R
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Interne Zeitpunkte sind absolut, dargestellt wird in der Zeitzone des Geraets. */
object Formats {
    private val time = DateTimeFormatter.ofPattern("HH:mm", Locale.GERMANY)
    private val date = DateTimeFormatter.ofPattern("dd.MM.yyyy", Locale.GERMANY)
    private val short = DateTimeFormatter.ofPattern("EE dd.MM.", Locale.GERMANY)

    fun zoned(ms: Long, zone: ZoneId = ZoneId.systemDefault()) = Instant.ofEpochMilli(ms).atZone(zone)
    fun time(ms: Long, zone: ZoneId = ZoneId.systemDefault()): String = time.format(zoned(ms, zone))
    fun range(start: Long, stop: Long) = "${time(start)} – ${time(stop)}"
    fun date(ms: Long): String = date.format(zoned(ms))
    fun dateTime(ms: Long) = "${date(ms)}, ${time(ms)}"
    fun day(date: LocalDate): String = short.format(date)
    fun dayStart(date: LocalDate, zone: ZoneId = ZoneId.systemDefault()) = date.atStartOfDay(zone).toInstant().toEpochMilli()

    fun relativeDay(context: Context, ms: Long, now: Long): String {
        val d = zoned(ms).toLocalDate(); val today = zoned(now).toLocalDate()
        return when (d) { today -> context.getString(R.string.today); today.plusDays(1) -> context.getString(R.string.tomorrow); else -> day(d) }
    }

    fun clock(ms: Long): String {
        val s = ms.coerceAtLeast(0) / 1000
        return if (s >= 3600) "%d:%02d:%02d".format(Locale.GERMANY, s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(Locale.GERMANY, s / 60, s % 60)
    }

    fun duration(context: Context, minutes: Int): String = when {
        minutes < 60 -> context.getString(R.string.duration_minutes, minutes)
        minutes % 60 == 0 -> context.getString(R.string.duration_hours, minutes / 60)
        else -> context.getString(R.string.duration_hours_minutes, minutes / 60, minutes % 60)
    }
}
