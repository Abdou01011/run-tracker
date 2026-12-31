package com.personal.runtracker.tracking

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GeoMathTest {

    @Test
    fun distanceMeters_identicalPoints_returnsZero() {
        assertEquals(0.0, GeoMath.distanceMeters(36.7538, 3.0588, 36.7538, 3.0588), 1e-6)
    }

    @Test
    fun distanceMeters_shortRunningSegment_isAccurate() {
        // ~111.1 meters north near Algiers latitude
        val d = GeoMath.distanceMeters(36.7538, 3.0588, 36.7548, 3.0588)
        assertTrue("Expected ~110.97m, got $d", d in 110.5..111.5)
    }

    @Test
    fun localTangentProjection_roundTrip_preservesCoordinates() {
        val originLat = 36.7538
        val originLon = 3.0588
        val targetLat = 36.7582
        val targetLon = 3.0641

        val (east, north) = GeoMath.latLonToLocalMeters(targetLat, targetLon, originLat, originLon)
        val (backLat, backLon) = GeoMath.localMetersToLatLon(east, north, originLat, originLon)

        assertEquals(targetLat, backLat, 1e-7)
        assertEquals(targetLon, backLon, 1e-7)
    }

    @Test
    fun formattingHelpers_formatExpectedStrings() {
        assertEquals("05:09", GeoMath.formatDuration(309_000L))
        assertEquals("1:02:03", GeoMath.formatDuration(3723_000L))
        assertEquals("4:30", GeoMath.formatPace(270.0))
        assertEquals("--:--", GeoMath.formatPace(null))
        assertEquals("3.45", GeoMath.formatDistanceKm(3450.0))
    }
}
