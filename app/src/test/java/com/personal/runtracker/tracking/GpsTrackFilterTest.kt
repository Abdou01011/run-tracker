package com.personal.runtracker.tracking

import com.personal.runtracker.model.TrackPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GpsTrackFilterTest {

    @Test
    fun rejectsLowAccuracyFixes() {
        val filter = GpsTrackFilter(maxAccuracyMeters = 25f)
        val badFix = TrackPoint(36.75, 3.05, 10.0, 1000L, accuracyMeters = 45f)
        val res = filter.process(badFix)
        assertFalse(res.accepted)
        assertEquals("low_accuracy", res.rejectionReason)
    }

    @Test
    fun rejectsSpeedSpikeTeleport() {
        val filter = GpsTrackFilter()
        assertTrue(filter.process(TrackPoint(36.7500, 3.0500, 10.0, 1000L, 5f, 3.0f)).accepted)

        // Jump ~1.1 km in 1 second -> impossible running speed
        val spike = filter.process(TrackPoint(36.7600, 3.0500, 10.0, 2000L, 5f, 3.0f))
        assertFalse(spike.accepted)
        assertEquals("speed_spike", spike.rejectionReason)
    }

    @Test
    fun suppressesStationaryJitter() {
        val filter = GpsTrackFilter()
        assertTrue(filter.process(TrackPoint(36.750000, 3.050000, 10.0, 1000L, 8f, 0.1f)).accepted)

        // 0.3 meter wobble while speed is near zero
        val wobble = filter.process(TrackPoint(36.750003, 3.050000, 10.0, 2000L, 8f, 0.1f))
        assertTrue(wobble.accepted)
        assertNull(wobble.filteredPoint)
        assertEquals(0.0, wobble.segmentDistanceMeters, 1e-6)
    }

    @Test
    fun stationaryDeadband_doesNotInflateNextDtSec() {
        val filter = GpsTrackFilter()
        assertTrue(filter.process(TrackPoint(36.750000, 3.050000, 10.0, 1000L, 5f, 0.0f)).accepted)

        // Stand still for 30 seconds with tiny jitter so stationary_deadband triggers every second
        for (sec in 2..31) {
            val res = filter.process(
                TrackPoint(
                    latitude = 36.750000,
                    longitude = 3.050000,
                    altitudeMeters = 10.0,
                    timestampMs = sec * 1000L,
                    accuracyMeters = 5f,
                    speedMps = 0.0f
                )
            )
            assertTrue(res.accepted)
            assertNull(res.filteredPoint)
        }

        // First real running step (~3.3m north in 1s) should yield realistic ~2-4m, not a 15s inflated leap
        val firstMove = filter.process(
            TrackPoint(
                latitude = 36.750030,
                longitude = 3.050000,
                altitudeMeters = 10.0,
                timestampMs = 32_000L,
                accuracyMeters = 5f,
                speedMps = 3.3f
            )
        )
        assertTrue(firstMove.accepted)
        assertNotNull(firstMove.filteredPoint)
        assertTrue(
            "Expected realistic step distance <= 6m, got ${firstMove.segmentDistanceMeters}",
            firstMove.segmentDistanceMeters in 1.2..6.0
        )
    }

    @Test
    fun usesElapsedRealtimeNanosWhenPresent_ignoresWallClockJump() {
        val filter = GpsTrackFilter()
        val p1 = TrackPoint(
            latitude = 36.750000,
            longitude = 3.050000,
            altitudeMeters = 10.0,
            timestampMs = 10_000L,
            accuracyMeters = 4f,
            speedMps = 3.0f,
            elapsedRealtimeNanos = 100_000_000_000L
        )
        assertTrue(filter.process(p1).accepted)

        // Wall clock jumped backwards by 5s due to NTP sync, but monotonic clock advanced +1s
        val p2 = TrackPoint(
            latitude = 36.750030,
            longitude = 3.050000,
            altitudeMeters = 10.0,
            timestampMs = 5_000L,
            accuracyMeters = 4f,
            speedMps = 3.3f,
            elapsedRealtimeNanos = 101_000_000_000L
        )
        val res = filter.process(p2)
        assertTrue("Expected monotonic fix to be accepted, got ${res.rejectionReason}", res.accepted)
        assertNotNull(res.filteredPoint)
    }

    @Test
    fun accumulatesDistanceAndElevationGainForSteadyRun() {
        val filter = GpsTrackFilter()
        var lat = 36.750000
        var totalDist = 0.0
        var totalElev = 0.0

        // 20 seconds running north at ~3.3 m/s (0.00003 deg lat/sec) climbing 0.4m/sec
        for (sec in 0..20) {
            val pt = TrackPoint(
                latitude = lat,
                longitude = 3.050000,
                altitudeMeters = 20.0 + sec * 0.4,
                timestampMs = (sec + 1) * 1000L,
                accuracyMeters = 5f,
                speedMps = 3.3f
            )
            val res = filter.process(pt)
            assertTrue(res.accepted)
            totalDist += res.segmentDistanceMeters
            totalElev += res.elevationGainDeltaMeters
            lat += 0.00003
        }

        // Expect ~66m distance (allowing Kalman warm-up smoothing) and positive elevation gain
        assertTrue("Expected distance ~50-75m, got $totalDist", totalDist in 50.0..75.0)
        assertTrue("Expected positive elevation gain, got $totalElev", totalElev >= 3.0)
    }
}
