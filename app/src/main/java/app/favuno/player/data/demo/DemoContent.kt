package app.favuno.player.data.demo

import androidx.room.withTransaction
import app.favuno.player.data.Playable
import app.favuno.player.data.db.ChannelEntity
import app.favuno.player.data.db.EpisodeEntity
import app.favuno.player.data.db.FavunoDatabase
import app.favuno.player.data.db.MarkEntity
import app.favuno.player.data.db.MediaEntity
import app.favuno.player.data.db.MediaKind
import app.favuno.player.data.db.ProgramEntity
import app.favuno.player.data.db.ProgressEntity
import java.time.Instant
import java.time.ZoneId

/**
 * Frei erfundene Beispieldaten fuer den Demomodus. Sender, Sendungen und Clips liegen vollstaendig in der App.
 * Es werden keine echten Sender nachgebildet.
 */
object DemoContent {
    private class Show(val title: String, val minutes: Int, val art: Int)
    private class Station(val key: String, val name: String, val shows: List<Show>)
    private class Title(val art: Int, val kind: MediaKind, val title: String, val category: String, val year: String, val minutes: Int?, val plot: String)

    private fun image(art: Int) = "file:///android_asset/demo/motiv_$art.webp"
    private val CLIPS = setOf(0, 1, 2, 3, 4, 5, 6, 7, 8, 12, 13, 14, 15, 16, 17)

    private val stations = listOf(
        Station("arena", "ARENA 1", listOf(Show("Fußball live", 120, 1), Show("Sport kompakt", 30, 13), Show("Boxengasse", 90, 13), Show("Sportreport", 60, 1))),
        Station("eins", "Eins", listOf(Show("Inselkrimi", 90, 2), Show("Abendnachrichten", 30, 9), Show("Blick nach Norden", 90, 9), Show("Nachtmagazin", 45, 11))),
        Station("wissen", "WISSEN", listOf(Show("Im Reich der Schneeleoparden", 45, 6), Show("Tagesrückblick", 30, 0), Show("Der Leuchtturm", 90, 9), Show("Labor der Zukunft", 45, 3))),
        Station("quiz", "Quizkanal", listOf(Show("Die letzte Frage", 60, 5), Show("Kurz notiert", 30, 10), Show("Extrarunde", 90, 16), Show("Nachtquiz", 60, 5))),
        Station("fjord", "Fjord TV", listOf(Show("Nordwärts", 88, 0), Show("Im hohen Norden", 62, 9), Show("Küstenwege", 90, 11), Show("Die Arktis", 60, 0))),
        Station("kino", "KINO 24", listOf(Show("Orbit 9", 125, 3), Show("Spätjournal", 25, 10), Show("Burnout", 112, 4), Show("Late Night", 58, 8))),
        Station("buehne", "Bühne", listOf(Show("Stimmen der Stadt", 135, 8), Show("Kurznachrichten", 15, 10), Show("Talk am Abend", 90, 16), Show("Seriennacht", 120, 7))),
        Station("markt", "Markt & Mut", listOf(Show("Die Gründerwerkstatt", 120, 16), Show("Exklusiv", 30, 5), Show("Dokumentation", 90, 12), Show("Nachrichten", 30, 10))),
        Station("kultur", "Kulturzeit", listOf(Show("Galerie", 45, 17), Show("Nachrichten", 30, 10), Show("Film am Abend", 90, 7), Show("Nachtkonzert", 60, 12))),
    )

    private val titles = listOf(
        Title(4, MediaKind.MOVIE, "Burnout", "Action", "2025", 112, "Ein ehemaliger Fluchtfahrer kehrt für einen letzten Auftrag nach Marseille zurück. Doch der Mann auf dem Rücksitz kennt sein Geheimnis."),
        Title(5, MediaKind.MOVIE, "Ciao Bella", "Komödie", "2025", 102, "Ein geplatzter Urlaub, ein geliehener Roller und ein Zufall führen Anna und Luca quer durch die kleinen Orte der Amalfiküste."),
        Title(14, MediaKind.MOVIE, "Fips", "Familie", "2024", 84, "Fips hat Angst vor der Dunkelheit. Als die Sonne verschwindet, macht er sich mit seinen Freunden auf die Suche nach ihr."),
        Title(13, MediaKind.MOVIE, "Pole Position", "Sport", "2026", 99, "Eine Saison zwischen Boxengasse und Ziellinie. Ein junges Rennteam kämpft um seinen ersten Platz auf dem Podium."),
        Title(15, MediaKind.MOVIE, "Tiefsee", "Thriller", "2025", 108, "Auf dem offenen Meer hört eine Schwimmerin einen Hilferuf unter der Wasseroberfläche. Ihr Begleitboot ist verschwunden."),
        Title(17, MediaKind.MOVIE, "Rotlicht", "Thriller", "2026", 114, "Eine Architektin erkennt auf den Bildern einer Überwachungskamera einen Raum, den es in ihren Bauplänen nie gegeben hat."),
        Title(3, MediaKind.MOVIE, "Orbit 9", "Science-Fiction", "2026", 117, "Eine Astronautin empfängt am Rand des Sonnensystems einen Funkspruch. Die Stimme gehört zu einer Crew, die seit Jahren verschollen ist."),
        Title(12, MediaKind.SERIES, "Amani", "Fantasy", "2025", null, "Als der Fluss versiegt, muss Königin Amani ihr Reich verlassen und einen alten Pakt mit den Völkern der Wüste erneuern."),
        Title(7, MediaKind.SERIES, "Black River", "Drama", "2024", null, "Nach dem Tod seines Bruders kehrt Jack an die Werft zurück. Ein Brief stellt die Geschichte seiner Familie auf den Kopf."),
        Title(2, MediaKind.SERIES, "Kaltwasser", "Krimi", "2026", null, "Nach einer stürmischen Nacht fehlt vom Leuchtturmwärter jede Spur. Kommissarin Liv kehrt auf die Insel ihrer Kindheit zurück."),
        Title(8, MediaKind.SERIES, "Neon City", "Thriller", "2026", null, "Eine Kurierin in Tokio soll ein Paket an sich selbst zustellen. Bis zum Sonnenaufgang muss sie herausfinden, wer es abgeschickt hat."),
        Title(6, MediaKind.SERIES, "Schneeleoparden", "Natur", "2025", null, "Hoch im Himalaya folgt ein Kamerateam einer Schneeleopardin, die ihre Jungen durch den ersten Winter bringt."),
        Title(16, MediaKind.SERIES, "Sommerkinder", "Komödie", "2025", null, "Drei Freunde treffen sich jeden Sommer im selben Küstenort. Dieses Jahr soll dort ihr kleines Strandcafé eröffnen."),
    )
    private val episodeNames = listOf("Der Fund", "Die Zeugin", "Überfahrt")

    suspend fun install(db: FavunoDatabase, id: Long, now: Long, seedUserData: Boolean = false) = db.withTransaction {
        val generation = now
        db.channels().clear(id); db.media().clear(id); db.media().clearEpisodes(id)
        db.channels().insert(stations.mapIndexed { i, s -> ChannelEntity(id, "live:${s.key}", i, s.name, "Demo", null, s.key, null, s.key, false, null, null) })
        db.media().insert(titles.mapIndexed { i, t -> MediaEntity(id, key(t), t.kind, i, t.title, t.category, image(t.art), t.year, t.plot, null, t.minutes, detailsLoaded = true, remoteId = null, extension = "${t.art}") })
        db.media().insertEpisodes(
            titles.filter { it.kind == MediaKind.SERIES }.flatMap { t ->
                (1..2).flatMap { season -> episodeNames.mapIndexed { i, n -> EpisodeEntity(id, "episode:${t.art}:$season:${i + 1}", key(t), season, i + 1, n, image = image(if (t.art == 2) 9 + i else t.art), durationMin = 45, extension = "${t.art}") } }
            },
        )
        val zone = ZoneId.systemDefault()
        val midnight = Instant.ofEpochMilli(now).atZone(zone).toLocalDate().atStartOfDay(zone).toInstant().toEpochMilli()
        val programs = stations.flatMapIndexed { index, s ->
            buildList {
                var start = midnight - 3 * 3_600_000L + (index % 4) * 15 * 60_000L
                var n = 0
                while (start < midnight + 3 * 86_400_000L) {
                    val show = s.shows[n++ % s.shows.size]
                    val stop = start + show.minutes * 60_000L
                    add(ProgramEntity(0, id, generation, s.key, start, stop, show.title, null, null, image(show.art)))
                    start = stop
                }
            }
        }
        db.programs().insert(programs)
        db.programs().deleteOther(id, generation)
        db.sources().get(id)?.let { db.sources().update(it.copy(epgGeneration = generation, epgSyncAt = now, lastSyncAt = now, epgChannels = stations.size, lastError = null, epgError = null)) }
        if (seedUserData) {
            listOf("arena", "eins", "wissen", "quiz", "fjord").forEachIndexed { i, k -> db.user().mark(MarkEntity(id, MarkEntity.FAVORITE, "live:$k", now + i)) }
            listOf(12, 7, 6, 3, 2).forEachIndexed { i, art -> db.user().mark(MarkEntity(id, MarkEntity.WATCHLIST, key(titles.first { it.art == art }), now + i)) }
            db.user().saveProgress(ProgressEntity(id, "movie:3", "movie:3", 16_800, 60_000, false, now - 2000))
            db.user().saveProgress(ProgressEntity(id, "episode:2:1:2", "series:2", 13_400, 24_000, false, now - 1000))
        }
    }

    private fun key(t: Title) = (if (t.kind == MediaKind.MOVIE) "movie:" else "series:") + t.art

    fun clip(item: Playable): String {
        val art = when (item) {
            is Playable.Live -> stations.firstOrNull { "live:${it.key}" == item.key }?.shows?.first()?.art
            is Playable.Movie -> item.media.extension?.toIntOrNull()
            is Playable.Episode -> item.episode.extension?.toIntOrNull()
        } ?: 1
        return "asset:///demo/clip_${art.takeIf { it in CLIPS } ?: 1}.mp4"
    }
}
