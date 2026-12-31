package com.personal.runtracker.model

enum class RunStatus {
    IDLE,
    RECORDING,
    PAUSED,
    FINISHED
}

data class TrackPoint(
    val latitude: Double,
    val longitude: Double,
    val altitudeMeters: Double? = null,
    val timestampMs: Long,
    val accuracyMeters: Float,
    val speedMps: Float? = null,
    val lapNumber: Int = 1,
    val segmentIndex: Int = 0,
    val bearingDeg: Float? = null,
    val elapsedRealtimeNanos: Long? = null
)

data class LapRecord(
    val lapNumber: Int,
    val distanceMeters: Double,
    val durationMs: Long,
    val elevationGainMeters: Double,
    val startTimeMs: Long,
    val endTimeMs: Long
) {
    val paceSecondsPerKm: Double?
        get() {
            if (distanceMeters < 10.0 || durationMs <= 0L) return null
            return (durationMs / 1000.0) / (distanceMeters / 1000.0)
        }
}

data class SavedRun(
    val id: String,
    val startedAtMs: Long,
    val finishedAtMs: Long,
    val totalDistanceMeters: Double,
    val totalDurationMs: Long,
    val totalElevationGainMeters: Double,
    val laps: List<LapRecord>,
    val routePoints: List<TrackPoint>
) {
    val averagePaceSecondsPerKm: Double?
        get() {
            if (totalDistanceMeters < 10.0 || totalDurationMs <= 0L) return null
            return (totalDurationMs / 1000.0) / (totalDistanceMeters / 1000.0)
        }
}

data class ActiveRunSnapshot(
    val status: RunStatus,
    val runStartWallMs: Long,
    val currentLapStartWallMs: Long,
    val accumulatedTotalMs: Long,
    val accumulatedLapMs: Long,
    val currentLapNumber: Int,
    val currentSegmentIndex: Int,
    val lapDistanceMeters: Double,
    val lapElevationGainMeters: Double,
    val totalDistanceMeters: Double,
    val totalElevationGainMeters: Double,
    val startPoint: TrackPoint?,
    val routePoints: List<TrackPoint>,
    val completedLaps: List<LapRecord>
)

data class RunUiState(
    val status: RunStatus = RunStatus.IDLE,
    val currentLocation: TrackPoint? = null,
    val currentAccuracyMeters: Float? = null,
    val hasGpsLock: Boolean = false,
    val satellitesUsed: Int? = null,
    val satellitesTotal: Int? = null,
    val routePoints: List<TrackPoint> = emptyList(),
    val startPoint: TrackPoint? = null,
    val finishPoint: TrackPoint? = null,

    // Active lap metrics (reset on every Lap press)
    val currentLapNumber: Int = 1,
    val lapDistanceMeters: Double = 0.0,
    val lapElapsedMs: Long = 0L,
    val lapElevationGainMeters: Double = 0.0,
    val rollingPaceSecondsPerKm: Double? = null,

    // Cumulative totals (kept across laps and shown in Totals & Laps window)
    val totalDistanceMeters: Double = 0.0,
    val totalElapsedMs: Long = 0L,
    val totalElevationGainMeters: Double = 0.0,
    val completedLaps: List<LapRecord> = emptyList(),

    // History
    val savedRuns: List<SavedRun> = emptyList()
) {
    val currentLapAveragePaceSecondsPerKm: Double?
        get() {
            if (lapDistanceMeters < 10.0 || lapElapsedMs <= 0L) return null
            return (lapElapsedMs / 1000.0) / (lapDistanceMeters / 1000.0)
        }

    val totalAveragePaceSecondsPerKm: Double?
        get() {
            if (totalDistanceMeters < 10.0 || totalElapsedMs <= 0L) return null
            return (totalElapsedMs / 1000.0) / (totalDistanceMeters / 1000.0)
        }
}
