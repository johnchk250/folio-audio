package com.example.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import java.io.File

@Database(
    entities = [
        BookEntity::class,
        TrackEntity::class,
        BookmarkEntity::class,
        CharacterEntity::class,
        EventHistoryEntity::class,
        ListeningStatEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class FolioDatabase : RoomDatabase() {
    abstract fun bookDao(): BookDao
    abstract fun trackDao(): TrackDao
    abstract fun bookmarkDao(): BookmarkDao
    abstract fun characterDao(): CharacterDao
    abstract fun eventHistoryDao(): EventHistoryDao
    abstract fun listeningStatDao(): ListeningStatDao

    companion object {
        @Volatile
        private var INSTANCE: FolioDatabase? = null

        fun getDecoupledDbFolder(context: Context): File {
            val baseDir = context.getExternalFilesDir(null) ?: context.filesDir
            return File(baseDir, "FolioAudioState").apply { mkdirs() }
        }

        fun getDatabase(context: Context): FolioDatabase {
            return INSTANCE ?: synchronized(this) {
                val stateFolder = getDecoupledDbFolder(context)
                val dbFile = File(stateFolder, "folio_decoupled_state.db")
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    FolioDatabase::class.java,
                    dbFile.absolutePath
                )
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                INSTANCE = instance
                instance
            }
        }
    }
}
