package com.valkai.scrolltracker.data.repository

import com.valkai.scrolltracker.data.db.FocusScheduleDao
import com.valkai.scrolltracker.data.db.FocusScheduleEntity
import com.valkai.scrolltracker.data.db.ScrollEventDao
import com.valkai.scrolltracker.data.db.ScrollEventEntity
import com.valkai.scrolltracker.domain.model.CountingMethod
import com.valkai.scrolltracker.domain.model.FocusSchedule
import com.valkai.scrolltracker.domain.model.ScrollEventRecord
import com.valkai.scrolltracker.domain.model.SyncStatus
import com.valkai.scrolltracker.domain.model.TrackedAppProfile
import com.valkai.scrolltracker.domain.model.TrackedSurface
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.UUID
import kotlin.random.Random

/**
 * Sync-ready repository facade isolating UI and AccessibilityService from Room.
 * Future cloud sync can read/update rows using syncStatus == LOCAL_ONLY without UI changes.
 */
class ScrollRepository(
    private val eventDao: ScrollEventDao,
    private val scheduleDao: FocusScheduleDao,
) {
    fun observeEventsSince(sinceMs: Long): Flow<List<ScrollEventRecord>> =
        eventDao.observeSince(sinceMs).map { rows -> rows.map { it.toDomain() } }

    fun observeCountSince(surface: TrackedSurface, sinceMs: Long): Flow<Int> =
        eventDao.observeCountSince(surface.name, sinceMs)

    fun observeSchedules(): Flow<List<FocusSchedule>> =
        scheduleDao.observeAll().map { rows -> rows.map { it.toDomain() } }

    suspend fun recordScroll(
        appPackage: String,
        surface: TrackedSurface,
        countingMethod: CountingMethod,
        sessionId: String,
        timestampMs: Long = System.currentTimeMillis(),
        durationMs: Long = 0L,
    ) {
        val now = System.currentTimeMillis()
        eventDao.insert(
            ScrollEventEntity(
                id = UUID.randomUUID().toString(),
                appPackage = appPackage,
                surface = surface.name,
                timestampMs = timestampMs,
                durationMs = durationMs,
                sessionId = sessionId,
                countingMethod = countingMethod.name,
                createdAtMs = now,
                updatedAtMs = now,
                syncStatus = SyncStatus.LOCAL_ONLY.name,
            ),
        )
    }

    suspend fun recordSimulatedScrolls(
        surface: TrackedSurface,
        count: Int,
    ) {
        val now = System.currentTimeMillis()
        val sessionId = "sim-${UUID.randomUUID()}"
        val entities = (0 until count).map { idx ->
            ScrollEventEntity(
                id = UUID.randomUUID().toString(),
                appPackage = TrackedAppProfile.INSTAGRAM_PACKAGE,
                surface = surface.name,
                timestampMs = now - idx * 1_000L,
                durationMs = if (surface == TrackedSurface.REELS) 12_000L else 0L,
                sessionId = sessionId,
                countingMethod = CountingMethod.SIMULATED.name,
                createdAtMs = now,
                updatedAtMs = now,
                syncStatus = SyncStatus.LOCAL_ONLY.name,
            )
        }
        eventDao.insertAll(entities)
    }

    suspend fun seedSimulatedHistory(days: Int = 14) {
        val now = System.currentTimeMillis()
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val rng = Random(now)
        val entities = mutableListOf<ScrollEventEntity>()

        for (daysAgo in 1..days) {
            val date = today.minusDays(daysAgo.toLong())
            val feedCount = rng.nextInt(8, 36)
            val reelsCount = rng.nextInt(3, 20)
            val sessionId = "sim-day-$daysAgo"
            repeat(feedCount) {
                val hour = pickRealisticHour(rng)
                val ts = date.atTime(LocalTime.of(hour, rng.nextInt(0, 60)))
                    .atZone(zone)
                    .toInstant()
                    .toEpochMilli()
                entities += ScrollEventEntity(
                    id = UUID.randomUUID().toString(),
                    appPackage = TrackedAppProfile.INSTAGRAM_PACKAGE,
                    surface = TrackedSurface.MAIN_FEED.name,
                    timestampMs = ts,
                    durationMs = 0L,
                    sessionId = sessionId,
                    countingMethod = CountingMethod.SIMULATED.name,
                    createdAtMs = now,
                    updatedAtMs = now,
                    syncStatus = SyncStatus.LOCAL_ONLY.name,
                )
            }
            repeat(reelsCount) {
                val hour = pickRealisticHour(rng)
                val ts = date.atTime(LocalTime.of(hour, rng.nextInt(0, 60)))
                    .atZone(zone)
                    .toInstant()
                    .toEpochMilli()
                entities += ScrollEventEntity(
                    id = UUID.randomUUID().toString(),
                    appPackage = TrackedAppProfile.INSTAGRAM_PACKAGE,
                    surface = TrackedSurface.REELS.name,
                    timestampMs = ts,
                    durationMs = rng.nextLong(6_000L, 45_000L),
                    sessionId = sessionId,
                    countingMethod = CountingMethod.SIMULATED.name,
                    createdAtMs = now,
                    updatedAtMs = now,
                    syncStatus = SyncStatus.LOCAL_ONLY.name,
                )
            }
        }

        eventDao.insertAll(entities)
    }

    private fun pickRealisticHour(rng: Random): Int = when (rng.nextInt(10)) {
        0 -> rng.nextInt(7, 10)
        1, 2 -> rng.nextInt(12, 14)
        3, 4, 5 -> rng.nextInt(17, 21)
        6, 7, 8 -> rng.nextInt(21, 24)
        else -> rng.nextInt(0, 2)
    }

    suspend fun clearSimulatedData() {
        eventDao.deleteByMethod(CountingMethod.SIMULATED.name)
    }

    suspend fun clearAllEvents() {
        eventDao.deleteAll()
    }

    suspend fun upsertSchedule(schedule: FocusSchedule) {
        val now = System.currentTimeMillis()
        scheduleDao.upsert(FocusScheduleEntity.fromDomain(schedule, nowMs = now))
    }

    suspend fun deleteSchedule(id: String) {
        scheduleDao.deleteById(id)
    }
}
