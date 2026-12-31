package com.personal.runtracker.tracking

import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

object GeoMath {
    private const val WGS84_A = 6378137.0
    private const val WGS84_B = 6356752.314245
    private const val WGS84_F = 1.0 / 298.257223563
    private const val EARTH_MEAN_RADIUS = 6371008.8

    /**
     * Computes accurate geodesic distance in meters on the WGS-84 ellipsoid using Vincenty's
     * inverse formula, falling back to spherical Haversine if convergence fails.
     */
    fun distanceMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        if (lat1 == lat2 && lon1 == lon2) return 0.0

        val phi1 = Math.toRadians(lat1)
        val phi2 = Math.toRadians(lat2)
        val l = Math.toRadians(lon2 - lon1)

        val u1 = atan2((1.0 - WGS84_F) * tan(phi1), 1.0)
        val u2 = atan2((1.0 - WGS84_F) * tan(phi2), 1.0)
        val sinU1 = sin(u1)
        val cosU1 = cos(u1)
        val sinU2 = sin(u2)
        val cosU2 = cos(u2)

        var lambda = l
        var iterLimit = 100
        var sinSigma: Double
        var cosSigma: Double
        var sigma: Double
        var cosSqAlpha: Double
        var cos2SigmaM: Double

        do {
            val sinLambda = sin(lambda)
            val cosLambda = cos(lambda)
            val t1 = cosU2 * sinLambda
            val t2 = cosU1 * sinU2 - sinU1 * cosU2 * cosLambda
            sinSigma = sqrt(t1 * t1 + t2 * t2)
            if (sinSigma == 0.0) return 0.0
            cosSigma = sinU1 * sinU2 + cosU1 * cosU2 * cosLambda
            sigma = atan2(sinSigma, cosSigma)
            val sinAlpha = cosU1 * cosU2 * sinLambda / sinSigma
            cosSqAlpha = 1.0 - sinAlpha * sinAlpha
            cos2SigmaM = if (cosSqAlpha != 0.0) cosSigma - 2.0 * sinU1 * sinU2 / cosSqAlpha else 0.0
            val c = WGS84_F / 16.0 * cosSqAlpha * (4.0 + WGS84_F * (4.0 - 3.0 * cosSqAlpha))
            val lambdaPrev = lambda
            lambda = l + (1.0 - c) * WGS84_F * sinAlpha *
                (sigma + c * sinSigma * (cos2SigmaM + c * cosSigma * (-1.0 + 2.0 * cos2SigmaM * cos2SigmaM)))
            if (abs(lambda - lambdaPrev) <= 1e-12) break
        } while (--iterLimit > 0)

        if (iterLimit == 0) {
            return haversineMeters(lat1, lon1, lat2, lon2)
        }

        val uSq = cosSqAlpha * (WGS84_A * WGS84_A - WGS84_B * WGS84_B) / (WGS84_B * WGS84_B)
        val bigA = 1.0 + uSq / 16384.0 * (4096.0 + uSq * (-768.0 + uSq * (320.0 - 175.0 * uSq)))
        val bigB = uSq / 1024.0 * (256.0 + uSq * (-128.0 + uSq * (74.0 - 47.0 * uSq)))
        val deltaSigma = bigB * sinSigma * (cos2SigmaM + bigB / 4.0 *
            (cosSigma * (-1.0 + 2.0 * cos2SigmaM * cos2SigmaM) -
                bigB / 6.0 * cos2SigmaM * (-3.0 + 4.0 * sinSigma * sinSigma) *
                (-3.0 + 4.0 * cos2SigmaM * cos2SigmaM)))

        return WGS84_B * bigA * (sigma - deltaSigma)
    }

    fun haversineMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
            sin(dLon / 2) * sin(dLon / 2)
        val c = 2 * atan2(sqrt(a), sqrt(1 - a))
        return EARTH_MEAN_RADIUS * c
    }

    /** Projects (lat, lon) to local tangent plane meters (east, north) relative to origin. */
    fun latLonToLocalMeters(
        lat: Double,
        lon: Double,
        originLat: Double,
        originLon: Double
    ): Pair<Double, Double> {
        val metersPerDegLat = 111132.954 - 559.822 * cos(2 * Math.toRadians(originLat)) +
            1.175 * cos(4 * Math.toRadians(originLat))
        val metersPerDegLon = (PI / 180.0) * WGS84_A * cos(Math.toRadians(originLat))
        val east = (lon - originLon) * metersPerDegLon
        val north = (lat - originLat) * metersPerDegLat
        return east to north
    }

    /** Inverse projection from local tangent plane meters (east, north) back to (lat, lon). */
    fun localMetersToLatLon(
        east: Double,
        north: Double,
        originLat: Double,
        originLon: Double
    ): Pair<Double, Double> {
        val metersPerDegLat = 111132.954 - 559.822 * cos(2 * Math.toRadians(originLat)) +
            1.175 * cos(4 * Math.toRadians(originLat))
        val metersPerDegLon = (PI / 180.0) * WGS84_A * cos(Math.toRadians(originLat))
        val lat = originLat + north / metersPerDegLat
        val lon = originLon + east / metersPerDegLon
        return lat to lon
    }

    fun formatDuration(durationMs: Long): String {
        val totalSeconds = (durationMs / 1000L).coerceAtLeast(0L)
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return if (hours > 0) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%02d:%02d", minutes, seconds)
        }
    }

    fun formatPace(secondsPerKm: Double?): String {
        if (secondsPerKm == null || !secondsPerKm.isFinite() || secondsPerKm <= 0.0 || secondsPerKm > 3599.0) {
            return "--:--"
        }
        val rounded = kotlin.math.round(secondsPerKm).toInt()
        val mins = rounded / 60
        val secs = rounded % 60
        return String.format(Locale.US, "%d:%02d", mins, secs)
    }

    fun formatDistanceKm(distanceMeters: Double): String {
        val km = (distanceMeters / 1000.0).coerceAtLeast(0.0)
        return String.format(Locale.US, "%.2f", km)
    }

    fun formatElevationMeters(elevationMeters: Double): String {
        return String.format(Locale.US, "%.0f m", elevationMeters.coerceAtLeast(0.0))
    }
}
