package app.favuno.player.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration

@Database(
    entities = [
        SourceEntity::class, ChannelEntity::class, MediaEntity::class, EpisodeEntity::class, ProgramEntity::class, MarkEntity::class,
        ProgressEntity::class, ChannelHistoryEntity::class, ReminderEntity::class, LockEntity::class,
    ],
    version = FavunoDatabase.VERSION,
    exportSchema = true,
)
abstract class FavunoDatabase : RoomDatabase() {
    abstract fun sources(): SourceDao
    abstract fun channels(): ChannelDao
    abstract fun media(): MediaDao
    abstract fun programs(): ProgramDao
    abstract fun user(): UserDao

    companion object {
        const val VERSION = 1
        const val NAME = "favuno.db"

        /**
         * Bei jeder Schemaaenderung VERSION erhoehen und hier eine Migration ergaenzen.
         * Es gibt absichtlich keine destruktive Migration: Eine fehlende Migration faellt im
         * Test `MigrationTest` auf, der jedes Schema aus app/schemas auf den aktuellen Stand hebt.
         */
        val MIGRATIONS: Array<Migration> = emptyArray()

        fun open(context: Context, name: String = NAME): FavunoDatabase =
            Room.databaseBuilder(context, FavunoDatabase::class.java, name).addMigrations(*MIGRATIONS).build()
    }
}
