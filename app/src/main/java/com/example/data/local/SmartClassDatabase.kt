package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import com.example.data.model.HolidayEntity
import com.example.data.model.PeriodEntity
import com.example.data.model.TimetableEntity

import androidx.room.migration.Migration

@Database(
    entities = [
        TimetableEntity::class,
        PeriodEntity::class,
        HolidayEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class SmartClassDatabase : RoomDatabase() {
    abstract fun timetableDao(): TimetableDao

    companion object {
        @Volatile
        private var INSTANCE: SmartClassDatabase? = null

        // Register explicit schema migrations here when incrementing version to preserve user data.
        val ALL_MIGRATIONS: Array<Migration> = emptyArray()

        fun getInstance(context: Context): SmartClassDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    SmartClassDatabase::class.java,
                    "smartclass_database.db"
                )
                    .addMigrations(*ALL_MIGRATIONS)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
