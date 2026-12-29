package com.lensora.app.core.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        ScanSessionEntity::class,
        FindingEntity::class,
        DetectorRunEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class LensoraDatabase : RoomDatabase() {
    abstract fun scanDao(): ScanDao

    companion object {
        @Volatile
        private var instance: LensoraDatabase? = null

        fun get(context: Context): LensoraDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    LensoraDatabase::class.java,
                    "lensora.db"
                ).fallbackToDestructiveMigration().build().also { instance = it }
            }
    }
}
