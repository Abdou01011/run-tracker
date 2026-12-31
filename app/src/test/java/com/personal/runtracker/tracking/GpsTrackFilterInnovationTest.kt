package com.personal.runtracker.tracking

import com.personal.runtracker.model.TrackPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GpsTrackFilterInnovationTest {

    private fun pt(lat: Double, ts: Long, acc: Float = 4f, speed: Float = 3.3f) =
        TrackPoint(lat, 3.05, 10.0, ts, acc, speed)

    @Test
    fun rejectsOutlierFixFarFromKalmanPrediction() {
        val filter = GpsTrackFilter()
        assertTrue(filter.process(pt(36.75000, 1000L)).accepted)
        assertTrue(filter.process(pt(36.75003, 2000L)).accepted)

        // 5s after last fix: ~40m north is only 8 m/s implied speed (passes speed spike gate)
        // but is far from the filter's prediction (innovation > 4.5 sigma).
        val outlier = filter.process(pt(36.75039, 7000L))
        assertFalse(outlier.accepted)
        assertEquals("filter_outlier", outlier.rejectionReason)
    }

    @Test
    fun allowsJumpAfterLongGpsGap() {
        val filter = GpsTrackFilter()
        assertTrue(filter.process(pt(36.75000, 1000L)).accepted)

        // 7s outage (dt > 5s): innovation gate is skipped so a legitimate reacquisition is kept.
        val afterGap = filter.process(pt(36.75036, 8000L))
        assertTrue("Expected fix after GPS gap to be accepted", afterGap.accepted)
        assertNotNull(afterGap.filteredPoint)
    }

    @Test
    fun rejectsNonFiniteAndLowAccuracyCoordinates() {
        val filter = GpsTrackFilter()
        val nan = filter.process(TrackPoint(Double.NaN, 3.05, 10.0, 1000L, 4f))
        assertFalse(nan.accepted)
        assertEquals("non_finite_coords", nan.rejectionReason)

        val poor = filter.process(TrackPoint(36.75, 3.05, 10.0, 1000L, 30f))
        assertFalse(poor.accepted)
        assertEquals("low_accuracy", poor.rejectionReason)
    }

    @Test
    fun resetAndOnResume_allowFreshInitialization() {
        val filter = GpsTrackFilter()
        assertTrue(filter.process(pt(36.75000, 1000L)).accepted)

        filter.onResume()
        val resumed = filter.process(pt(37.00000, 2000L))
        assertTrue(resumed.accepted)
        assertEquals(0.0, resumed.segmentDistanceMeters, 1e-6)
    }
}
