package com.valkai.scrolltracker.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [ScrollEventEntity::class, FocusScheduleEntity::class],
    version = 1,
    exportSchema = false,
)
abstract class ScrollTrackerDatabase : RoomDatabase() {
    abstract fun scrollEventDao(): ScrollEventDao
    abstract fun focusScheduleDao(): FocusScheduleDao

    companion object {
        private const val DB_NAME = "scroll_tracker.db"

        fun create(context: Context): ScrollTrackerDatabase =
            Room.databaseBuilder(
                context.applicationContext,
                ScrollTrackerDatabase::class.java,
                DB_NAME,
            )
                .setJournalMode(JournalMode.WRITE_AHEAD_LOGGING)
                .build()
    }
}
