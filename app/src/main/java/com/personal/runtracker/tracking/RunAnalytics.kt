package com.personal.runtracker.tracking

import com.personal.runtracker.model.LapRecord
import com.personal.runtracker.model.SavedRun
import com.personal.runtracker.model.TrackPoint
import java.util.Calendar
import java.util.TimeZone
import kotlin.math.max

data class KmSplit(
    val index: Int,
    val distanceMeters: Double,
    val durationMs: Long,
    val elevationGainMeters: Double,
    val partial: Boolean = false
) {
    val paceSecondsPerKm: Double?
        get() {
            if (distanceMeters < 10.0 || durationMs <= 0L) return null
            return (durationMs / 1000.0) / (distanceMeters / 1000.0)
        }
}

data class DayDistance(val dayStartMs: Long, val meters: Double)
data class WeekDistance(val weeksAgo: Int, val meters: Double)

data class LifetimeStats(
    val totalRuns: Int,
    val totalDistanceMeters: Double,
    val totalDurationMs: Long,
    val totalElevationMeters: Double,
    val longestRunMeters: Double,
    val fastestAvgPaceSecondsPerKm: Double?,
    val fastestPaceRunId: String?,
    val last7Days: List<DayDistance>,
    val weekly: List<WeekDistance>
)

data class Badge(
    val id: String,
    val title: String,
    val description: String,
    val unlocked: Boolean,
    val progress: Float
)

object RunAnalytics {

    private const val CALORIES_PER_KG_PER_KM = 1.036

    /** MET-style running estimate: roughly 1.036 kcal per kg per km. */
    fun estimateCalories(distanceMeters: Double, weightKg: Int): Double =
        (distanceMeters.coerceAtLeast(0.0) / 1000.0) * weightKg.coerceAtLeast(1) * CALORIES_PER_KG_PER_KM

    /**
     * Derives 1 km splits from route geometry. Pause gaps (segment change or > 15 s between
     * fixes) are excluded from active time so splits reflect moving pace.
     */
    fun splits(run: SavedRun): List<KmSplit> {
        val points = run.routePoints
        if (points.size < 2) return emptyList()
        val result = mutableListOf<KmSplit>()
        var splitIndex = 1
        var splitDist = 0.0
        var splitTimeMs = 0L
        var splitElevGain = 0.0
        var prev = points.first()
        var prevAlt = prev.altitudeMeters

        fun flush(partial: Boolean) {
            if (splitDist >= 20.0 || !partial) {
                result.add(
                    KmSplit(
                        index = splitIndex,
                        distanceMeters = splitDist,
                        durationMs = splitTimeMs,
                        elevationGainMeters = splitElevGain,
                        partial = partial
                    )
                )
            }
            splitIndex += 1
            splitDist = 0.0
            splitTimeMs = 0L
            splitElevGain = 0.0
        }

        for (i in 1 until points.size) {
            val cur = points[i]
            val segDist = GeoMath.distanceMeters(prev.latitude, prev.longitude, cur.latitude, cur.longitude)
            val dtMs = cur.timestampMs - prev.timestampMs
            val activeDt = if (cur.segmentIndex == prev.segmentIndex && dtMs in 0..15_000L) dtMs else 0L
            val altGain = if (prevAlt != null && cur.altitudeMeters != null) {
                max(0.0, cur.altitudeMeters - prevAlt)
            } else 0.0

            var remainingDist = segDist
            var remainingTime = activeDt.toDouble()
            var remainingAlt = altGain
            while (remainingDist > 0.0) {
                val needed = 1000.0 - splitDist
                if (remainingDist >= needed) {
                    val fraction = needed / remainingDist
                    splitDist = 1000.0
                    splitTimeMs += (remainingTime * fraction).toLong()
                    splitElevGain += remainingAlt * fraction
                    flush(partial = false)
                    remainingDist -= needed
                    remainingTime *= (1.0 - fraction)
                    remainingAlt *= (1.0 - fraction)
                } else {
                    splitDist += remainingDist
                    splitTimeMs += remainingTime.toLong()
                    splitElevGain += remainingAlt
                    remainingDist = 0.0
                }
            }
            prev = cur
            prevAlt = cur.altitudeMeters
        }
        if (splitDist >= 20.0) flush(partial = true)
        return result
    }

    fun lifetimeStats(
        runs: List<SavedRun>,
        nowMs: Long = System.currentTimeMillis(),
        zone: TimeZone = TimeZone.getDefault()
    ): LifetimeStats {
        val totalDist = runs.sumOf { it.totalDistanceMeters }
        val totalDur = runs.sumOf { it.totalDurationMs }
        val totalElev = runs.sumOf { it.totalElevationGainMeters }
        val longest = runs.maxOfOrNull { it.totalDistanceMeters } ?: 0.0
        val paced = runs.filter { it.totalDistanceMeters >= 1000.0 && it.averagePaceSecondsPerKm != null }
        val fastestRun = paced.minByOrNull { it.averagePaceSecondsPerKm!! }

        val cal = Calendar.getInstance(zone)
        cal.timeInMillis = nowMs
        cal.set(Calendar.HOUR_OF_DAY, 0)
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        val todayStart = cal.timeInMillis
        val dayMs = 24L * 60L * 60L * 1000L

        val last7 = (6 downTo 0).map { daysAgo ->
            val start = todayStart - daysAgo * dayMs
            val end = start + dayMs
            val meters = runs.filter { it.startedAtMs in start until end }.sumOf { it.totalDistanceMeters }
            DayDistance(start, meters)
        }

        val weekMs = 7L * dayMs
        val weekly = (7 downTo 0).map { weeksAgo ->
            val end = nowMs - weeksAgo * weekMs
            val start = end - weekMs
            val meters = runs.filter { it.startedAtMs in start until end }.sumOf { it.totalDistanceMeters }
            WeekDistance(weeksAgo, meters)
        }

        return LifetimeStats(
            totalRuns = runs.size,
            totalDistanceMeters = totalDist,
            totalDurationMs = totalDur,
            totalElevationMeters = totalElev,
            longestRunMeters = longest,
            fastestAvgPaceSecondsPerKm = fastestRun?.averagePaceSecondsPerKm,
            fastestPaceRunId = fastestRun?.id,
            last7Days = last7,
            weekly = weekly
        )
    }

    fun badges(runs: List<SavedRun>): List<Badge> {
        val totalDist = runs.sumOf { it.totalDistanceMeters }
        val totalElev = runs.sumOf { it.totalElevationGainMeters }
        val maxRun = runs.maxOfOrNull { it.totalDistanceMeters } ?: 0.0
        val bestPace = runs
            .filter { it.totalDistanceMeters >= 1000.0 && it.averagePaceSecondsPerKm != null }
            .minOfOrNull { it.averagePaceSecondsPerKm!! }
        return listOf(
            Badge("first_run", "First Steps", "Complete your first run", runs.isNotEmpty(), if (runs.isNotEmpty()) 1f else 0f),
            Badge("first_5k", "5K Club", "Finish a run of 5 km", maxRun >= 5000.0, (maxRun / 5000.0).toFloat().coerceIn(0f, 1f)),
            Badge("first_10k", "10K Strong", "Finish a run of 10 km", maxRun >= 10_000.0, (maxRun / 10_000.0).toFloat().coerceIn(0f, 1f)),
            Badge("half", "Half Marathon", "Finish a run of 21.1 km", maxRun >= 21_097.5, (maxRun / 21_097.5).toFloat().coerceIn(0f, 1f)),
            Badge("speedster", "Speedster", "Average under 5:00 /km over 1 km+", bestPace != null && bestPace <= 300.0, if (bestPace == null) 0f else (300.0 / bestPace).toFloat().coerceIn(0f, 1f)),
            Badge("climber", "Climber", "Climb 500 m in total", totalElev >= 500.0, (totalElev / 500.0).toFloat().coerceIn(0f, 1f)),
            Badge("consistent", "Consistent", "Log 5 runs", runs.size >= 5, (runs.size / 5f).coerceIn(0f, 1f)),
            Badge("century", "Century", "Run 100 km in total", totalDist >= 100_000.0, (totalDist / 100_000.0).toFloat().coerceIn(0f, 1f))
        )
    }

    /** Down-sampled elevation profile for sparkline charts. */
    fun elevationProfile(run: SavedRun, maxPoints: Int = 80): List<Float> {
        val altitudes = run.routePoints.mapNotNull { it.altitudeMeters }.takeIf { it.size >= 2 } ?: return emptyList()
        if (altitudes.size <= maxPoints) return altitudes.map { it.toFloat() }
        val step = altitudes.size.toDouble() / maxPoints
        return (0 until maxPoints).map { i ->
            altitudes[(i * step).toInt().coerceIn(0, altitudes.lastIndex)].toFloat()
        }
    }

    /** Fastest/slowest split helpers for summary chips. */
    fun fastestSplit(splits: List<KmSplit>): KmSplit? =
        splits.filter { it.paceSecondsPerKm != null }.minByOrNull { it.paceSecondsPerKm!! }

    fun slowestSplit(splits: List<KmSplit>): KmSplit? =
        splits.filter { it.paceSecondsPerKm != null }.maxByOrNull { it.paceSecondsPerKm!! }

    @Suppress("unused")
    private fun lapSplits(laps: List<LapRecord>): List<KmSplit> = laps.map { lap ->
        KmSplit(
            index = lap.lapNumber,
            distanceMeters = lap.distanceMeters,
            durationMs = lap.durationMs,
            elevationGainMeters = lap.elevationGainMeters
        )
    }

    @Suppress("unused")
    private fun pointDistance(a: TrackPoint, b: TrackPoint): Double =
        GeoMath.distanceMeters(a.latitude, a.longitude, b.latitude, b.longitude)
}
