package com.personal.runtracker.tracking

import com.personal.runtracker.model.LapRecord
import com.personal.runtracker.model.SavedRun
import com.personal.runtracker.model.TrackPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class RunAnalyticsTest {

    private val degPerTenMetersLat = 0.00009

    private fun point(
        index: Int,
        timestampMs: Long,
        altitude: Double? = 10.0,
        segmentIndex: Int = 0,
        lapNumber: Int = 1
    ) = TrackPoint(
        latitude = 36.7500 + index * degPerTenMetersLat,
        longitude = 3.0500,
        altitudeMeters = altitude,
        timestampMs = timestampMs,
        accuracyMeters = 4f,
        speedMps = 3.3f,
        lapNumber = lapNumber,
        segmentIndex = segmentIndex
    )

    private fun run(
        id: String = "run",
        startedAtMs: Long = 1_700_000_000_000L,
        distanceMeters: Double = 5000.0,
        durationMs: Long = 1_500_000L,
        elevationMeters: Double = 20.0,
        points: List<TrackPoint> = emptyList()
    ) = SavedRun(
        id = id,
        startedAtMs = startedAtMs,
        finishedAtMs = startedAtMs + durationMs,
        totalDistanceMeters = distanceMeters,
        totalDurationMs = durationMs,
        totalElevationGainMeters = elevationMeters,
        laps = emptyList(),
        routePoints = points
    )

    @Test
    fun splits_fullAndPartialKm_fromGeometry() {
        // 151 fixes ~10m apart, 1s cadence => ~1500m of route.
        val pts = (0..150).map { point(it, 1_000_000L + it * 1000L) }
        val splits = RunAnalytics.splits(run(points = pts))

        assertEquals(2, splits.size)
        assertFalse(splits[0].partial)
        assertEquals(1000.0, splits[0].distanceMeters, 0.5)
        assertTrue("Expected ~100s split, got ${splits[0].durationMs}", kotlin.math.abs(splits[0].durationMs - 100_000L) <= 2_000L)
        assertTrue(splits[1].partial)
        assertEquals(500.0, splits[1].distanceMeters, 5.0)
        assertNotNull(splits[0].paceSecondsPerKm)
        assertEquals(100.0, splits[0].paceSecondsPerKm!!, 2.0)
    }

    @Test
    fun splits_excludePauseGapFromActiveTime() {
        // Insert a 10-minute pause gap (no segment index change, just a >15s timestamp jump).
        // 101 segments (~10m each) = ~1.01 km, leaving <20m remainder so only one split is emitted.
        val pts = (0..101).map { i ->
            val base = 1_000_000L + i * 1000L
            point(i, if (i >= 50) base + 600_000L else base)
        }
        val splits = RunAnalytics.splits(run(points = pts))

        assertEquals("splits=$splits", 1, splits.size)
        assertFalse("split0=$splits[0]", splits[0].partial)
        // Wall span is ~700s, but the 10-minute pause must be excluded => ~100s moving time.
        assertTrue("Expected ~100s active split, got ${splits[0].durationMs}", kotlin.math.abs(splits[0].durationMs - 100_000L) <= 2_000L)
    }

    @Test
    fun splits_emptyForSinglePoint() {
        assertTrue(RunAnalytics.splits(run(points = listOf(point(0, 1000L)))).isEmpty())
        assertTrue(RunAnalytics.splits(run(points = emptyList())).isEmpty())
    }

    @Test
    fun estimateCalories_usesWeightAndDistance() {
        assertEquals(362.6, RunAnalytics.estimateCalories(5000.0, 70), 1e-6)
        assertEquals(0.0, RunAnalytics.estimateCalories(-100.0, 70), 1e-6)
    }

    @Test
    fun lifetimeStats_totalsAndRollingWindows() {
        val zone = TimeZone.getTimeZone("UTC")
        val cal = Calendar.getInstance(zone).apply {
            set(2024, Calendar.MARCH, 15, 12, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val now = cal.timeInMillis
        val dayMs = 24L * 60L * 60L * 1000L
        val runs = listOf(
            run("today", startedAtMs = now - 2 * 3600_000L, distanceMeters = 5000.0, durationMs = 1_500_000L),
            run("two-days", startedAtMs = now - 2 * dayMs, distanceMeters = 3000.0, durationMs = 1_000_000L),
            run("old", startedAtMs = now - 20 * dayMs, distanceMeters = 8000.0, durationMs = 3_200_000L)
        )

        val stats = RunAnalytics.lifetimeStats(runs, nowMs = now, zone = zone)
        assertEquals(3, stats.totalRuns)
        assertEquals(16_000.0, stats.totalDistanceMeters, 1e-6)
        assertEquals(5_700_000L, stats.totalDurationMs)
        assertEquals(8000.0, stats.longestRunMeters, 1e-6)
        assertEquals("today", stats.fastestPaceRunId)
        assertEquals(300.0, stats.fastestAvgPaceSecondsPerKm!!, 1e-6)

        assertEquals(7, stats.last7Days.size)
        assertEquals(5000.0, stats.last7Days.last().meters, 1e-6)
        // List is ordered oldest -> newest (6 days ago .. today).
        assertEquals(3000.0, stats.last7Days[4].meters, 1e-6)
        assertEquals(0.0, stats.last7Days[5].meters, 1e-6)
        assertEquals(8, stats.weekly.size)
        assertEquals(0.0, stats.weekly.first().meters, 1e-6)
        // Current 7-day window (weeksAgo = 0) includes today and two-days-ago runs.
        assertEquals(8000.0, stats.weekly.last().meters, 1e-6)
    }

    @Test
    fun badges_unlockBasedOnHistory() {
        assertTrue(RunAnalytics.badges(emptyList()).none { it.unlocked })

        val runs = listOf(
            run(
                distanceMeters = 5200.0,
                durationMs = 1_400_000L, // 269.2 s/km
                elevationMeters = 600.0
            )
        )
        val badges = RunAnalytics.badges(runs).associateBy { it.id }
        assertTrue(badges.getValue("first_run").unlocked)
        assertTrue(badges.getValue("first_5k").unlocked)
        assertFalse(badges.getValue("first_10k").unlocked)
        assertTrue(badges.getValue("speedster").unlocked)
        assertTrue(badges.getValue("climber").unlocked)
        assertFalse(badges.getValue("consistent").unlocked)
        assertFalse(badges.getValue("century").unlocked)
        assertTrue(badges.getValue("first_10k").progress in 0.5f..0.6f)
    }

    @Test
    fun elevationProfile_downsamplesAndReturnsEmptyWithoutAltitude() {
        val pts = (0..159).map { point(it, 1_000_000L + it * 1000L, altitude = it.toDouble()) }
        val profile = RunAnalytics.elevationProfile(run(points = pts), maxPoints = 20)
        assertEquals(20, profile.size)
        assertEquals(0.0, profile.first().toDouble(), 1e-6)

        val flat = (0..10).map { TrackPoint(36.75 + it * 1e-5, 3.05, null, 1000L + it * 1000L, 4f) }
        assertTrue(RunAnalytics.elevationProfile(run(points = flat)).isEmpty())
    }

    @Test
    fun fastestAndSlowestSplit() {
        val splits = listOf(
            KmSplit(1, 1000.0, 400_000L, 5.0),
            KmSplit(2, 1000.0, 350_000L, 2.0),
            KmSplit(3, 1000.0, 420_000L, 8.0)
        )
        assertEquals(2, RunAnalytics.fastestSplit(splits)?.index)
        assertEquals(3, RunAnalytics.slowestSplit(splits)?.index)
        assertNull(RunAnalytics.fastestSplit(emptyList()))
    }

    @Test
    fun lapPaceComputed() {
        val lap = LapRecord(1, 1000.0, 300_000L, 0.0, 0L, 300_000L)
        assertEquals(300.0, lap.paceSecondsPerKm!!, 1e-6)
        assertNull(LapRecord(1, 5.0, 300_000L, 0.0, 0L, 300_000L).paceSecondsPerKm)
    }
}
