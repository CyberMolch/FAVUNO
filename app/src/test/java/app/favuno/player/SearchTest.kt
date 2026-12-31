package app.favuno.player

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.favuno.player.data.db.*
import app.favuno.player.domain.SearchTerms
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SearchTest {
    private lateinit var db: FavunoDatabase
    private var id = 0L

    @Before fun fill() = runBlocking {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), FavunoDatabase::class.java).build()
        id = db.sources().insert(SourceEntity(name = "T", type = SourceType.M3U_URL, createdAt = 1))
        val titles = listOf("Die Königin", "Über den Wolken", "Spider-Man: Test", "100% Wolf", "Was?", "Star der Nacht", "Ein Star")
        db.media().insert(titles.mapIndexed { i, t -> MediaEntity(id, "movie:$i", MediaKind.MOVIE, i, t, "Kino") } + MediaEntity(id, "series:1", MediaKind.SERIES, 9, "Star Reise", "Serien"))
    }

    @After fun close() = db.close()

    private fun find(q: String, kind: MediaKind = MediaKind.MOVIE) = runBlocking { SearchTerms(q).let { db.media().search(id, kind, it.a, it.b, it.c, it.prefix, true) }.map { it.media.title } }

    @Test fun umlauteUndGrossschreibungSpielenKeineRolle() {
        for (q in listOf("königin", "KÖNIGIN", "konigin", "Köni")) assertEquals(q, listOf("Die Königin"), find(q))
        assertEquals(listOf("Über den Wolken"), find("über")); assertEquals(listOf("Über den Wolken"), find("uber"))
    }

    @Test fun reihenfolgeUndSatzzeichenSpielenKeineRolle() {
        for (q in listOf("spider man", "man spider", "Spider-Man", "test spider man", "  spider  ")) assertEquals(q, listOf("Spider-Man: Test"), find(q))
    }

    @Test fun sonderzeichenSindKeinePlatzhalter() {
        assertEquals(listOf("100% Wolf"), find("100%")); assertEquals(listOf("Was?"), find("?")); assertTrue(find("*").isEmpty()); assertTrue(find("[").isEmpty())
        assertTrue(SearchTerms(" - ").isEmpty)
    }

    @Test fun filmeUndSerienGetrenntUndPassenderAnfangZuerst() {
        assertEquals(listOf("Star der Nacht", "Ein Star"), find("star")); assertEquals(listOf("Star Reise"), find("star", MediaKind.SERIES))
    }
}
