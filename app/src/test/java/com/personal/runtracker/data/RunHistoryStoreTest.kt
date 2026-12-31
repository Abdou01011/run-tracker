package com.personal.runtracker.data

import com.personal.runtracker.model.SavedRun
import com.personal.runtracker.model.TrackPoint
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class RunHistoryStoreTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun sampleRun(id: String = "run-1") = SavedRun(
        id = id,
        startedAtMs = 1_700_000_000_000L,
        finishedAtMs = 1_700_000_060_000L,
        totalDistanceMeters = 1234.5,
        totalDurationMs = 60_000L,
        totalElevationGainMeters = 12.0,
        laps = emptyList(),
        routePoints = listOf(
            TrackPoint(36.7500, 3.0500, 10.0, 1_700_000_001_000L, 4f, segmentIndex = 0)
        )
    )

    @Test
    fun saveAndLoad_roundTripsRun() {
        val file = File(tempFolder.root, "run_history.json")
        val store = RunHistoryStore(file)

        store.saveRun(sampleRun())

        val loaded = store.loadAll()
        assertEquals(1, loaded.size)
        assertEquals("run-1", loaded.first().id)
        assertEquals(1234.5, loaded.first().totalDistanceMeters, 1e-6)
        assertEquals(1, loaded.first().routePoints.size)
        assertTrue("Backup file should be created", File(tempFolder.root, "run_history.json.bak").exists())
    }

    @Test
    fun corruptMainFile_fallsBackToBackup() {
        val file = File(tempFolder.root, "run_history.json")
        val store = RunHistoryStore(file)
        store.saveRun(sampleRun())

        file.writeText("{ this is not valid json")

        val loaded = store.loadAll()
        assertEquals(1, loaded.size)
        assertEquals("run-1", loaded.first().id)
    }

    @Test
    fun malformedRunEntry_isSkippedWithoutLosingValidRuns() {
        val file = File(tempFolder.root, "run_history.json")
        val store = RunHistoryStore(file)
        store.saveRun(sampleRun("valid-1"))

        val raw = JSONArray(file.readText())
        raw.put(JSONObject().put("unexpected", true))
        file.writeText(raw.toString())

        val loaded = store.loadAll()
        assertEquals(1, loaded.size)
        assertEquals("valid-1", loaded.first().id)
    }
}
