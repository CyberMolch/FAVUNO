package app.favuno.player.domain

import java.text.Normalizer
import java.util.Locale

/**
 * Zerlegt eine Eingabe in bis zu drei Suchmuster fuer SQLite GLOB. Die Reihenfolge der Woerter ist egal.
 * SQLites LIKE kennt Gross- und Kleinschreibung nur bei ASCII. Deshalb steht hier fuer jeden Buchstaben eine
 * Zeichenklasse mit allen Schreibweisen: „konigin" und „KÖNIGIN" finden beide „Königin".
 */
class SearchTerms(input: String) {
    private val words = Normalizer.normalize(input, Normalizer.Form.NFC).trim().take(80).split(Regex("[\\s\\-:.,]+")).filter { it.isNotEmpty() }
        .let { w -> if (w.size <= 3) w else w.take(2) + w.drop(2).maxBy { it.length } }.map(::glob)
    val isEmpty get() = words.isEmpty()
    val a get() = pattern(0)
    val b get() = pattern(1)
    val c get() = pattern(2)
    /** Titel, die mit der Eingabe beginnen, stehen oben. */
    val prefix get() = words.firstOrNull()?.let { "$it*" } ?: "*"

    private fun pattern(i: Int) = words.getOrNull(i)?.let { "*$it*" } ?: "*"

    private fun glob(word: String) = buildString {
        word.forEach { c ->
            val variants = FAMILY[c.lowercaseChar()] ?: c.lowercase(Locale.ROOT)
            val all = (variants + variants.uppercase(Locale.ROOT)).toSet()
            if (all.size == 1 && c !in "*?[") append(c) else append('[').append(all.joinToString("")).append(']')
        }
    }

    private companion object {
        val FAMILY = listOf("aàáâãäåāăą", "cçćč", "dďđ", "eèéêëēęě", "gğ", "iìíîïīı", "lł", "nñńň", "oòóôõöøōő", "rř", "sśşšș", "tťţț", "uùúûüūůű", "yýÿ", "zźżž")
            .flatMap { f -> f.map { it to f } }.toMap()
    }
}
