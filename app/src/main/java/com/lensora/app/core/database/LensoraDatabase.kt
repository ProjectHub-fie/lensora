package com.lensora.app.core.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        ScanSessionEntity::class,
        FindingEntity::class,
        DetectorRunEntity::class
    ],
    version = 2,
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
                ).addMigrations(MIGRATION_1_2)
                    .build()
                    .also { instance = it }
            }

        /**
         * Adds evidence-priority metadata to stored findings. ALTER TABLE keeps
         * every existing investigation record instead of wiping the database.
         */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE scan_findings ADD COLUMN priority TEXT NOT NULL DEFAULT 'UNVERIFIED'"
                )
                db.execSQL(
                    "ALTER TABLE scan_findings ADD COLUMN hardwareStatus TEXT NOT NULL DEFAULT 'AVAILABLE'"
                )
                db.execSQL(
                    "ALTER TABLE scan_findings ADD COLUMN supportsCameraFinding INTEGER NOT NULL DEFAULT 0"
                )
            }
        }
    }
}
