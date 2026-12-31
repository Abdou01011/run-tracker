package com.personal.runtracker.data

import com.personal.runtracker.model.SavedRun
import com.personal.runtracker.model.TrackPoint
import org.junit.Assert.assertEquals
import org.junit.Test

class RunHistoryStoreGpxTest {

    @Test
    fun toGpx_splitsTrksegOnSegmentIndexChange() {
        val run = SavedRun(
            id = "test-1",
            startedAtMs = 1_700_000_000_000L,
            finishedAtMs = 1_700_000_060_000L,
            totalDistanceMeters = 200.0,
            totalDurationMs = 60_000L,
            totalElevationGainMeters = 5.0,
            laps = emptyList(),
            routePoints = listOf(
                TrackPoint(36.7500, 3.0500, 10.0, 1_700_000_001_000L, 4f, segmentIndex = 0),
                TrackPoint(36.7501, 3.0500, 11.0, 1_700_000_002_000L, 4f, segmentIndex = 0),
                TrackPoint(36.7510, 3.0510, 12.0, 1_700_000_030_000L, 4f, segmentIndex = 1)
            )
        )

        val gpx = RunHistoryStore.toGpx(run)
        val openTags = "<trkseg>".toRegex().findAll(gpx).count()
        val closeTags = "</trkseg>".toRegex().findAll(gpx).count()
        assertEquals(2, openTags)
        assertEquals(2, closeTags)
    }
}
