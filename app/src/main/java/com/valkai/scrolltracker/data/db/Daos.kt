package com.valkai.scrolltracker.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface ScrollEventDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: ScrollEventEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(entities: List<ScrollEventEntity>)

    @Query("SELECT * FROM scroll_events WHERE timestamp_ms >= :sinceMs ORDER BY timestamp_ms ASC")
    fun observeSince(sinceMs: Long): Flow<List<ScrollEventEntity>>

    @Query("SELECT COUNT(*) FROM scroll_events WHERE surface = :surface AND timestamp_ms >= :sinceMs")
    fun observeCountSince(surface: String, sinceMs: Long): Flow<Int>

    @Query("DELETE FROM scroll_events WHERE counting_method = :method")
    suspend fun deleteByMethod(method: String)

    @Query("DELETE FROM scroll_events")
    suspend fun deleteAll()
}

@Dao
interface FocusScheduleDao {
    @Query("SELECT * FROM focus_schedules ORDER BY created_at_ms ASC")
    fun observeAll(): Flow<List<FocusScheduleEntity>>

    @Query("SELECT * FROM focus_schedules ORDER BY created_at_ms ASC")
    suspend fun getAllOnce(): List<FocusScheduleEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: FocusScheduleEntity)

    @Query("DELETE FROM focus_schedules WHERE id = :id")
    suspend fun deleteById(id: String)
}
