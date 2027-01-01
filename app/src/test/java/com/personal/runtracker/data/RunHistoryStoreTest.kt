package com.personal.runtracker.data

import com.personal.runtracker.model.ActiveRunSnapshot
import com.personal.runtracker.model.GoalType
import com.personal.runtracker.model.RunGoal
import com.personal.runtracker.model.RunStatus
import com.personal.runtracker.model.SavedRun
import com.personal.runtracker.model.TrackPoint
import com.squareup.moshi.JsonAdapter
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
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

        // Use Moshi to create invalid JSON that the new parser will handle gracefully
        val moshi = Moshi.Builder().add(KotlinJsonAdapterFactory()).build()
        val adapter: JsonAdapter<List<SavedRun>> = moshi.adapter(
            Types.newParameterizedType(List::class.java, SavedRun::class.java)
        )
        val validRuns = listOf(sampleRun("valid-1"))
        val validJson = adapter.toJson(validRuns)
        // Append invalid JSON object to create malformed array
        file.writeText(validJson.substring(0, validJson.length - 1) + ",{\"unexpected\":true}]")

        val loaded = store.loadAll()
        assertEquals(1, loaded.size)
        assertEquals("valid-1", loaded.first().id)
    }

    @Test
    fun goalFields_roundTripThroughSaveAndLoad() {
        val file = File(tempFolder.root, "run_history.json")
        val store = RunHistoryStore(file)
        val goal = RunGoal(GoalType.DISTANCE, targetMeters = 10_000.0)
        store.saveRun(sampleRun("goal-run").copy(goal = goal, goalReached = true))

        val loaded = store.loadAll().first()
        assertEquals(GoalType.DISTANCE, loaded.goal?.type)
        assertEquals(10_000.0, loaded.goal!!.targetMeters, 1e-6)
        assertEquals(true, loaded.goalReached)
    }

    @Test
    fun activeSnapshot_roundTripsGoalAndAutoPause() {
        val file = File(tempFolder.root, "run_history.json")
        val store = RunHistoryStore(file)
        val snapshot = ActiveRunSnapshot(
            status = RunStatus.PAUSED,
            runStartWallMs = 1_700_000_000_000L,
            currentLapStartWallMs = 1_700_000_010_000L,
            accumulatedTotalMs = 120_000L,
            accumulatedLapMs = 30_000L,
            currentLapNumber = 2,
            currentSegmentIndex = 1,
            lapDistanceMeters = 500.0,
            lapElevationGainMeters = 4.0,
            totalDistanceMeters = 1500.0,
            totalElevationGainMeters = 12.0,
            startPoint = TrackPoint(36.75, 3.05, 10.0, 1_700_000_001_000L, 4f),
            routePoints = emptyList(),
            completedLaps = emptyList(),
            goal = RunGoal(GoalType.DURATION, targetDurationMs = 30 * 60_000L),
            goalReached = true,
            autoPaused = true
        )
        store.saveActiveSnapshot(snapshot)

        val loaded = store.loadActiveSnapshot()!!
        assertEquals(RunStatus.PAUSED, loaded.status)
        assertEquals(2, loaded.currentLapNumber)
        assertEquals(1, loaded.currentSegmentIndex)
        assertEquals(1500.0, loaded.totalDistanceMeters, 1e-6)
        assertEquals(GoalType.DURATION, loaded.goal?.type)
        assertEquals(30 * 60_000L, loaded.goal!!.targetDurationMs)
        assertEquals(true, loaded.goalReached)
        assertEquals(true, loaded.autoPaused)
        assertEquals(120_000L, loaded.accumulatedTotalMs)

        store.clearActiveSnapshot()
        assertEquals(null, store.loadActiveSnapshot())
    }
}
