package com.singlab.ktv.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        SongLibrary::class,
        SongEntity::class,
        LyricEntity::class,
        ScoreEntity::class,
        RecordingEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun songLibraryDao(): SongLibraryDao
    abstract fun songDao(): SongDao
    abstract fun lyricDao(): LyricDao
    abstract fun scoreDao(): ScoreDao
    abstract fun recordingDao(): RecordingDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        fun get(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "ktv-studio.db"
                ).build().also { INSTANCE = it }
            }
        }
    }
}
