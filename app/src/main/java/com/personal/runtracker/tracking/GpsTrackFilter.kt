package com.personal.runtracker.tracking

import com.personal.runtracker.model.TrackPoint
import kotlin.math.abs
import kotlin.math.hypot

data class FilteredFixResult(
    val accepted: Boolean,
    val filteredPoint: TrackPoint? = null,
    val segmentDistanceMeters: Double = 0.0,
    val elevationGainDeltaMeters: Double = 0.0,
    val rejectionReason: String? = null
)

/**
 * Filters raw GNSS fixes using:
 * 1. Accuracy & monotonic timestamp gate (prefers elapsedRealtimeNanos when available).
 * 2. Physical running speed outlier rejection (rejects teleport spikes > 12.5 m/s).
 * 3. 2D constant-velocity Kalman filter in local ENU tangent-plane meters.
 * 4. Stationary jitter deadband (advances filter timestamp so dtSec never inflates).
 * 5. Exponentially smoothed altitude with hysteresis for elevation gain.
 */
class GpsTrackFilter(
    private val maxAccuracyMeters: Float = 25f,
    private val maxSpeedMps: Double = 12.5,
    private val accelNoiseStdDevMps2: Double = 2.4,
    private val minStepDistanceMeters: Double = 1.2,
    private val elevationHysteresisMeters: Double = 3.0,
    private val innovationGateSigmas: Double = 4.5,
    private val minInnovationGateMeters: Double = 12.0
) {
    private class AxisKalman {
        var pos: Double = 0.0
        var vel: Double = 0.0
        var p00: Double = 25.0
        var p01: Double = 0.0
        var p10: Double = 0.0
        var p11: Double = 4.0

        fun init(initialPos: Double, sigmaM: Double) {
            pos = initialPos
            vel = 0.0
            p00 = sigmaM * sigmaM
            p01 = 0.0
            p10 = 0.0
            p11 = 4.0
        }

        fun update(measurement: Double, dtSec: Double, sigmaM: Double, accelVariance: Double): Double {
            if (dtSec > 0.0) {
                val dt2 = dtSec * dtSec
                val dt3 = dt2 * dtSec
                val dt4 = dt2 * dt2

                val predPos = pos + vel * dtSec
                val predVel = vel

                val q00 = 0.25 * dt4 * accelVariance
                val q01 = 0.5 * dt3 * accelVariance
                val q11 = dt2 * accelVariance

                val pp00 = p00 + dtSec * (p10 + p01) + dt2 * p11 + q00
                val pp01 = p01 + dtSec * p11 + q01
                val pp10 = p10 + dtSec * p11 + q01
                val pp11 = p11 + q11

                val r = sigmaM * sigmaM
                val s = pp00 + r
                val k0 = pp00 / s
                val k1 = pp10 / s
                val innovation = measurement - predPos

                pos = predPos + k0 * innovation
                vel = predVel + k1 * innovation

                p00 = (1.0 - k0) * pp00
                p01 = (1.0 - k0) * pp01
                p10 = pp10 - k1 * pp00
                p11 = pp11 - k1 * pp01
            }
            return pos
        }
    }

    private var initialized = false
    private var originLat = 0.0
    private var originLon = 0.0
    private var lastRawTimestampMs = 0L
    private var lastRawElapsedNanos: Long? = null
    private var lastFilterUpdateTimestampMs = 0L
    private var lastFilterUpdateElapsedNanos: Long? = null
    private var lastAcceptedRawPoint: TrackPoint? = null
    private var lastEmittedPoint: TrackPoint? = null

    private val eastFilter = AxisKalman()
    private val northFilter = AxisKalman()

    private var smoothedAltitude: Double? = null
    private var elevationValley: Double? = null

    /** Validate latitude and longitude ranges */
    private fun isValidCoordinate(lat: Double, lon: Double): Boolean {
        return lat in -90.0..90.0 && lon in -180.0..180.0
    }

    fun reset() {
        initialized = false
        originLat = 0.0
        originLon = 0.0
        lastRawTimestampMs = 0L
        lastRawElapsedNanos = null
        lastFilterUpdateTimestampMs = 0L
        lastFilterUpdateElapsedNanos = null
        lastAcceptedRawPoint = null
        lastEmittedPoint = null
        smoothedAltitude = null
        elevationValley = null
    }

    /**
     * Call on resume from pause so elapsed time gap does not bridge distance or skew velocity.
     */
    fun onResume() {
        lastAcceptedRawPoint = null
        lastEmittedPoint = null
        lastFilterUpdateTimestampMs = 0L
        lastFilterUpdateElapsedNanos = null
        initialized = false
    }

    fun process(raw: TrackPoint): FilteredFixResult {
        if (!raw.latitude.isFinite() || !raw.longitude.isFinite()) {
            return FilteredFixResult(accepted = false, rejectionReason = "non_finite_coords")
        }
        // Validate coordinate bounds to reject out-of-range fixes (CWE-20)
        if (!isValidCoordinate(raw.latitude, raw.longitude)) {
            return FilteredFixResult(accepted = false, rejectionReason = "coordinate_out_of_range")
        }
        if (raw.accuracyMeters <= 0f || raw.accuracyMeters > maxAccuracyMeters) {
            return FilteredFixResult(accepted = false, rejectionReason = "low_accuracy")
        }
        if (isStaleFix(raw)) {
            return FilteredFixResult(accepted = false, rejectionReason = "stale_timestamp")
        }

        val prevRaw = lastAcceptedRawPoint
        if (prevRaw != null) {
            val dtSec = deltaSeconds(
                prevWallMs = prevRaw.timestampMs,
                prevMonoNanos = prevRaw.elapsedRealtimeNanos,
                curWallMs = raw.timestampMs,
                curMonoNanos = raw.elapsedRealtimeNanos
            )
            if (dtSec > 0.0) {
                val rawDist = GeoMath.distanceMeters(
                    prevRaw.latitude,
                    prevRaw.longitude,
                    raw.latitude,
                    raw.longitude
                )
                val impliedSpeed = rawDist / dtSec
                if (impliedSpeed > maxSpeedMps && rawDist > raw.accuracyMeters * 2.0) {
                    return FilteredFixResult(accepted = false, rejectionReason = "speed_spike")
                }
            }
        }

        val sigmaM = raw.accuracyMeters.coerceAtLeast(3f).toDouble()
        if (!initialized) {
            initialized = true
            originLat = raw.latitude
            originLon = raw.longitude
            eastFilter.init(0.0, sigmaM)
            northFilter.init(0.0, sigmaM)
            val initialFiltered = raw.copy()
            lastEmittedPoint = initialFiltered
            lastFilterUpdateTimestampMs = raw.timestampMs
            lastFilterUpdateElapsedNanos = raw.elapsedRealtimeNanos?.takeIf { it > 0L }
            lastRawTimestampMs = raw.timestampMs
            if (raw.elapsedRealtimeNanos != null && raw.elapsedRealtimeNanos > 0L) {
                lastRawElapsedNanos = raw.elapsedRealtimeNanos
            }
            lastAcceptedRawPoint = raw
            updateElevation(raw.altitudeMeters)
            return FilteredFixResult(
                accepted = true,
                filteredPoint = initialFiltered,
                segmentDistanceMeters = 0.0,
                elevationGainDeltaMeters = 0.0
            )
        }

        val prevEmitted = lastEmittedPoint!!
        val dtSec = deltaSeconds(
            prevWallMs = lastFilterUpdateTimestampMs,
            prevMonoNanos = lastFilterUpdateElapsedNanos,
            curWallMs = raw.timestampMs,
            curMonoNanos = raw.elapsedRealtimeNanos
        ).coerceIn(0.1, 15.0)

        val (measEast, measNorth) = GeoMath.latLonToLocalMeters(
            raw.latitude,
            raw.longitude,
            originLat,
            originLon
        )

        // Innovation gate: reject multipath jumps that are far from the Kalman prediction.
        // Only applied to short gaps so a long GPS outage does not wrongly discard a good fix.
        if (dtSec <= 5.0) {
            val predEast = eastFilter.pos + eastFilter.vel * dtSec
            val predNorth = northFilter.pos + northFilter.vel * dtSec
            val innovation = hypot(measEast - predEast, measNorth - predNorth)
            val gate = maxOf(minInnovationGateMeters, innovationGateSigmas * sigmaM)
            if (innovation > gate) {
                return FilteredFixResult(accepted = false, rejectionReason = "filter_outlier")
            }
        }

        lastRawTimestampMs = raw.timestampMs
        if (raw.elapsedRealtimeNanos != null && raw.elapsedRealtimeNanos > 0L) {
            lastRawElapsedNanos = raw.elapsedRealtimeNanos
        }
        lastAcceptedRawPoint = raw
        lastFilterUpdateTimestampMs = raw.timestampMs
        if (raw.elapsedRealtimeNanos != null && raw.elapsedRealtimeNanos > 0L) {
            lastFilterUpdateElapsedNanos = raw.elapsedRealtimeNanos
        }

        // Adaptive process noise: smoother when slow/stationary, more responsive at speed.
        val estimatedSpeed = (raw.speedMps?.toDouble() ?: hypot(eastFilter.vel, northFilter.vel))
            .coerceAtLeast(0.0)
        val accelStdDev = (0.5 + 0.2 * estimatedSpeed).coerceIn(0.5, accelNoiseStdDevMps2)
        val accelVariance = accelStdDev * accelStdDev
        val filtEast = eastFilter.update(measEast, dtSec, sigmaM, accelVariance)
        val filtNorth = northFilter.update(measNorth, dtSec, sigmaM, accelVariance)

        val (filtLat, filtLon) = GeoMath.localMetersToLatLon(filtEast, filtNorth, originLat, originLon)
        val filteredSpeed = hypot(eastFilter.vel, northFilter.vel).toFloat()
        val candidatePoint = raw.copy(
            latitude = filtLat,
            longitude = filtLon,
            speedMps = raw.speedMps ?: filteredSpeed
        )

        val stepDist = GeoMath.distanceMeters(
            prevEmitted.latitude,
            prevEmitted.longitude,
            candidatePoint.latitude,
            candidatePoint.longitude
        )

        val reportedSpeed = raw.speedMps
        val isLikelyStationary = stepDist < minStepDistanceMeters ||
            (reportedSpeed != null && reportedSpeed < 0.45f && stepDist < (sigmaM * 0.4).coerceAtLeast(2.0))

        if (isLikelyStationary) {
            return FilteredFixResult(
                accepted = true,
                filteredPoint = null,
                segmentDistanceMeters = 0.0,
                elevationGainDeltaMeters = 0.0,
                rejectionReason = "stationary_deadband"
            )
        }

        val elevDelta = updateElevation(raw.altitudeMeters)
        lastEmittedPoint = candidatePoint
        return FilteredFixResult(
            accepted = true,
            filteredPoint = candidatePoint,
            segmentDistanceMeters = stepDist,
            elevationGainDeltaMeters = elevDelta
        )
    }

    private fun isStaleFix(raw: TrackPoint): Boolean {
        val rawMono = raw.elapsedRealtimeNanos?.takeIf { it > 0L }
        val prevMono = lastRawElapsedNanos
        return if (rawMono != null && prevMono != null) {
            rawMono <= prevMono
        } else {
            raw.timestampMs <= lastRawTimestampMs
        }
    }

    private fun deltaSeconds(
        prevWallMs: Long,
        prevMonoNanos: Long?,
        curWallMs: Long,
        curMonoNanos: Long?
    ): Double {
        val pMono = prevMonoNanos?.takeIf { it > 0L }
        val cMono = curMonoNanos?.takeIf { it > 0L }
        return if (pMono != null && cMono != null && cMono > pMono) {
            (cMono - pMono) / 1_000_000_000.0
        } else {
            (curWallMs - prevWallMs) / 1000.0
        }
    }

    private fun updateElevation(altitudeMeters: Double?): Double {
        if (altitudeMeters == null || !altitudeMeters.isFinite()) return 0.0
        val currentSmoothed = smoothedAltitude
        val nextSmoothed = if (currentSmoothed == null) {
            altitudeMeters
        } else {
            currentSmoothed * 0.75 + altitudeMeters * 0.25
        }
        smoothedAltitude = nextSmoothed

        val valley = elevationValley
        if (valley == null) {
            elevationValley = nextSmoothed
            return 0.0
        }

        if (nextSmoothed < valley) {
            elevationValley = nextSmoothed
            return 0.0
        }

        val gain = nextSmoothed - valley
        return if (gain >= elevationHysteresisMeters) {
            elevationValley = nextSmoothed
            gain
        } else {
            0.0
        }
    }

    fun currentEstimatedSpeedMps(): Double =
        if (initialized) abs(hypot(eastFilter.vel, northFilter.vel)) else 0.0
}