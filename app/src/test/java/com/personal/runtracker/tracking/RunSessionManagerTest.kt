package com.personal.runtracker.tracking

import kotlinx.coroutines.runBlocking

import com.personal.runtracker.model.RunStatus
import com.personal.runtracker.model.TrackPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RunSessionManagerTest {

    @Test
    fun startRun_usesSeedFixTimestamps_doesNotRejectNextFixAsStale() = runBlocking {
        // Wall clock is ahead of GNSS fix timestamp by 500ms
        var fakeWallMs = 2_000_500L
        var fakeMonoMs = 10_000L
        val manager = RunSessionManager(
            historyStore = null,
            nowMs = { fakeWallMs },
            elapsedRealtimeMs = { fakeMonoMs }
        )

        // Initial preview fix with GNSS timestamp 2_000_000L
        manager.onLocationUpdate(
            TrackPoint(
                latitude = 36.750000,
                longitude = 3.050000,
                altitudeMeters = 10.0,
                timestampMs = 2_000_000L,
                accuracyMeters = 4f,
                speedMps = 3.0f,
                elapsedRealtimeNanos = 100_000_000_000L
            )
        )

        manager.startRun()
        assertNotNull(manager.uiState.value.startPoint)

        // Next GNSS fix arrives with timestamp 2_000_400L (still < wall clock 2_000_500L!)
        fakeMonoMs += 1000L
        manager.onLocationUpdate(
            TrackPoint(
                latitude = 36.750030,
                longitude = 3.050000,
                altitudeMeters = 10.0,
                timestampMs = 2_000_400L,
                accuracyMeters = 4f,
                speedMps = 3.3f,
                elapsedRealtimeNanos = 101_000_000_000L
            )
        )

        assertTrue(
            "Next valid fix should have been accepted, route size=${manager.uiState.value.routePoints.size}",
            manager.uiState.value.routePoints.size == 2
        )
    }

    @Test
    fun recordLap_resetsLapMetricsWhileKeepingTotals_andTagsLapNumber() = runBlocking {
        var fakeWallMs = 1_000_000L
        var fakeMonoMs = 10_000L
        val manager = RunSessionManager(
            historyStore = null,
            nowMs = { fakeWallMs },
            elapsedRealtimeMs = { fakeMonoMs }
        )

        manager.startRun()
        assertEquals(RunStatus.RECORDING, manager.uiState.value.status)

        // Move ~33 meters over 10 seconds in Lap 1
        var lat = 36.750000
        for (i in 0..10) {
            fakeWallMs += 1000L
            fakeMonoMs += 1000L
            manager.onLocationUpdate(
                TrackPoint(
                    latitude = lat,
                    longitude = 3.050000,
                    altitudeMeters = 10.0,
                    timestampMs = fakeWallMs,
                    accuracyMeters = 4f,
                    speedMps = 3.3f
                )
            )
            lat += 0.00003
        }

        val beforeLap = manager.uiState.value
        assertTrue(beforeLap.totalDistanceMeters > 20.0)
        assertEquals(beforeLap.totalDistanceMeters, beforeLap.lapDistanceMeters, 1e-6)
        assertEquals(11_000L, beforeLap.lapElapsedMs)
        assertEquals(11_000L, beforeLap.totalElapsedMs)
        assertTrue(beforeLap.routePoints.all { it.lapNumber == 1 })

        // Record Lap 1 -> resets Lap time, pace, and distance; preserves totals
        manager.recordLap()

        val afterLap = manager.uiState.value
        assertEquals(2, afterLap.currentLapNumber)
        assertEquals(1, afterLap.completedLaps.size)
        assertEquals(0.0, afterLap.lapDistanceMeters, 1e-6)
        assertEquals(0L, afterLap.lapElapsedMs)
        assertNull(afterLap.currentLapAveragePaceSecondsPerKm)
        assertEquals(beforeLap.totalDistanceMeters, afterLap.totalDistanceMeters, 1e-6)
        assertEquals(11_000L, afterLap.totalElapsedMs)

        // Next point in Lap 2 should carry lapNumber = 2
        fakeWallMs += 1000L
        fakeMonoMs += 1000L
        manager.onLocationUpdate(
            TrackPoint(lat, 3.050000, 10.0, fakeWallMs, 4f, 3.3f)
        )
        assertEquals(2, manager.uiState.value.routePoints.last().lapNumber)
    }

    @Test
    fun pauseAndResume_excludesPausedTime_andIncrementsSegmentIndex() = runBlocking {
        var fakeWallMs = 1_000_000L
        var fakeMonoMs = 10_000L
        val manager = RunSessionManager(
            historyStore = null,
            nowMs = { fakeWallMs },
            elapsedRealtimeMs = { fakeMonoMs }
        )

        manager.startRun()
        fakeWallMs += 1000L
        fakeMonoMs += 1000L
        manager.onLocationUpdate(TrackPoint(36.750000, 3.050000, 10.0, fakeWallMs, 4f, 3.0f))
        assertEquals(0, manager.uiState.value.routePoints.last().segmentIndex)

        fakeWallMs += 4_000L
        fakeMonoMs += 4_000L
        manager.pauseRun()
        assertEquals(5_000L, manager.uiState.value.totalElapsedMs)

        // 30 seconds pass while paused
        fakeWallMs += 30_000L
        fakeMonoMs += 30_000L
        manager.tickElapsedClock()
        assertEquals(5_000L, manager.uiState.value.totalElapsedMs)

        manager.resumeRun()
        fakeWallMs += 4_000L
        fakeMonoMs += 4_000L
        manager.onLocationUpdate(TrackPoint(36.750500, 3.050000, 10.0, fakeWallMs, 4f, 3.0f))
        assertEquals(9_000L, manager.uiState.value.totalElapsedMs)
        assertEquals(1, manager.uiState.value.routePoints.last().segmentIndex)
    }

    @Test
    fun rollingPace_usesSpeedMpsEarly_thenRollingWindowRoundedTo5s() = runBlocking {
        var fakeWallMs = 1_000_000L
        var fakeMonoMs = 10_000L
        val manager = RunSessionManager(
            historyStore = null,
            nowMs = { fakeWallMs },
            elapsedRealtimeMs = { fakeMonoMs }
        )

        manager.startRun()
        // Speed 3.33 m/s -> 300.3 s/km -> rounded to nearest 5s = 300.0 s/km (5:00/km)
        fakeWallMs += 1000L
        fakeMonoMs += 1000L
        manager.onLocationUpdate(TrackPoint(36.750000, 3.050000, 10.0, fakeWallMs, 4f, 3.33f))
        assertEquals(300.0, manager.uiState.value.rollingPaceSecondsPerKm!!, 1e-6)

        // Continue >10s moving north so rolling window takes over
        var lat = 36.750030
        for (i in 1..12) {
            fakeWallMs += 1000L
            fakeMonoMs += 1000L
            manager.onLocationUpdate(TrackPoint(lat, 3.050000, 10.0, fakeWallMs, 4f, 3.33f))
            lat += 0.000030
        }
        val pace = manager.uiState.value.rollingPaceSecondsPerKm
        assertNotNull(pace)
        assertEquals("Pace should be rounded to nearest 5s: $pace", 0.0, pace!! % 5.0, 1e-6)
    }

    @Test
    fun stopRun_setsFinishPointAndSavesRun() = runBlocking {
        var fakeWallMs = 1_000_000L
        var fakeMonoMs = 10_000L
        val manager = RunSessionManager(
            historyStore = null,
            nowMs = { fakeWallMs },
            elapsedRealtimeMs = { fakeMonoMs }
        )

        manager.startRun()
        fakeWallMs += 2_000L
        fakeMonoMs += 2_000L
        manager.onLocationUpdate(TrackPoint(36.7500, 3.0500, 10.0, fakeWallMs, 4f, 3.0f))
        fakeWallMs += 2_000L
        fakeMonoMs += 2_000L
        manager.onLocationUpdate(TrackPoint(36.7501, 3.0500, 10.0, fakeWallMs, 4f, 3.0f))

        manager.stopRun()

        val finished = manager.uiState.value
        assertEquals(RunStatus.FINISHED, finished.status)
        assertNotNull(finished.startPoint)
        assertNotNull(finished.finishPoint)
        assertEquals(1, finished.completedLaps.size)
        assertEquals(1, finished.savedRuns.size)
    }
}
