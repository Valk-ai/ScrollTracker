package com.valkai.scrolltracker.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.valkai.scrolltracker.domain.model.CountingMethod
import com.valkai.scrolltracker.domain.model.FocusSchedule
import com.valkai.scrolltracker.domain.model.ScrollEventRecord
import com.valkai.scrolltracker.domain.model.SyncStatus
import com.valkai.scrolltracker.domain.model.TrackedSurface

@Entity(
    tableName = "scroll_events",
    indices = [
        Index(value = ["timestamp_ms"]),
        Index(value = ["surface", "timestamp_ms"]),
    ],
)
data class ScrollEventEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String,
    @ColumnInfo(name = "app_package")
    val appPackage: String,
    @ColumnInfo(name = "surface")
    val surface: String,
    @ColumnInfo(name = "timestamp_ms")
    val timestampMs: Long,
    @ColumnInfo(name = "duration_ms")
    val durationMs: Long,
    @ColumnInfo(name = "session_id")
    val sessionId: String,
    @ColumnInfo(name = "counting_method")
    val countingMethod: String,
    @ColumnInfo(name = "created_at_ms")
    val createdAtMs: Long,
    @ColumnInfo(name = "updated_at_ms")
    val updatedAtMs: Long,
    @ColumnInfo(name = "sync_status")
    val syncStatus: String = SyncStatus.LOCAL_ONLY.name,
) {
    fun toDomain(): ScrollEventRecord = ScrollEventRecord(
        id = id,
        appPackage = appPackage,
        surface = runCatching { TrackedSurface.valueOf(surface) }.getOrDefault(TrackedSurface.MAIN_FEED),
        timestampMs = timestampMs,
        durationMs = durationMs,
        sessionId = sessionId,
        countingMethod = runCatching { CountingMethod.valueOf(countingMethod) }.getOrDefault(CountingMethod.SCROLL_DISTANCE),
    )
}

@Entity(tableName = "focus_schedules")
data class FocusScheduleEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String,
    @ColumnInfo(name = "name")
    val name: String,
    @ColumnInfo(name = "enabled")
    val enabled: Boolean,
    @ColumnInfo(name = "start_minutes_of_day")
    val startMinutesOfDay: Int,
    @ColumnInfo(name = "end_minutes_of_day")
    val endMinutesOfDay: Int,
    @ColumnInfo(name = "days_of_week_mask")
    val daysOfWeekMask: Int,
    @ColumnInfo(name = "block_main_feed")
    val blockMainFeed: Boolean,
    @ColumnInfo(name = "block_reels")
    val blockReels: Boolean,
    @ColumnInfo(name = "created_at_ms")
    val createdAtMs: Long,
    @ColumnInfo(name = "updated_at_ms")
    val updatedAtMs: Long,
    @ColumnInfo(name = "sync_status")
    val syncStatus: String = SyncStatus.LOCAL_ONLY.name,
) {
    fun toDomain(): FocusSchedule = FocusSchedule(
        id = id,
        name = name,
        enabled = enabled,
        startMinutesOfDay = startMinutesOfDay,
        endMinutesOfDay = endMinutesOfDay,
        daysOfWeekMask = daysOfWeekMask,
        blockMainFeed = blockMainFeed,
        blockReels = blockReels,
    )

    companion object {
        fun fromDomain(schedule: FocusSchedule, nowMs: Long, createdAtMs: Long = nowMs): FocusScheduleEntity =
            FocusScheduleEntity(
                id = schedule.id,
                name = schedule.name,
                enabled = schedule.enabled,
                startMinutesOfDay = schedule.startMinutesOfDay,
                endMinutesOfDay = schedule.endMinutesOfDay,
                daysOfWeekMask = schedule.daysOfWeekMask,
                blockMainFeed = schedule.blockMainFeed,
                blockReels = schedule.blockReels,
                createdAtMs = createdAtMs,
                updatedAtMs = nowMs,
                syncStatus = SyncStatus.LOCAL_ONLY.name,
            )
    }
}
