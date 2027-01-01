package com.personal.runtracker.tracking

import com.personal.runtracker.data.RunHistoryStore
import com.personal.runtracker.model.GoalType
import com.personal.runtracker.model.RunEvent
import com.personal.runtracker.model.RunStatus
import com.personal.runtracker.model.TrackPoint
import com.personal.runtracker.settings.AppSettings
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class RunSessionFeaturesTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private class FakeClock {
        var wallMs = 1_000_000L
        var monoMs = 10_000L
        fun advance(ms: Long) {
            wallMs += ms
            monoMs += ms
        }
    }

    private fun manager(clock: FakeClock, settings: AppSettings): RunSessionManager =
        RunSessionManager(
            historyStore = null,
            nowMs = { clock.wallMs },
            elapsedRealtimeMs = { clock.monoMs },
            settingsProvider = { settings }
        )

    private fun fix(
        clock: FakeClock,
        lat: Double,
        speed: Float? = 3.3f,
        accuracy: Float = 4f
    ) = TrackPoint(
        latitude = lat,
        longitude = 3.05,
        altitudeMeters = 10.0,
        timestampMs = clock.wallMs,
        accuracyMeters = accuracy,
        speedMps = speed
    )

    @Test
    fun distanceGoal_marksReachedAndEmitsEvent() = runBlocking {
        val clock = FakeClock()
        val settings = AppSettings(
            goalType = GoalType.DISTANCE,
            goalDistanceKm = 0.04, // 40m goal
            countdownEnabled = false
        )
        val m = manager(clock, settings)
        val events = mutableListOf<RunEvent>()
        val job = launch(Dispatchers.Unconfined, start = CoroutineStart.UNDISPATCHED) {
            m.events.collect { events.add(it) }
        }

        m.startRun()
        assertEquals(40.0, m.uiState.value.goal!!.targetMeters, 1e-6)
        assertFalse(m.uiState.value.goalReached)

        var lat = 36.75
        for (i in 1..25) {
            clock.advance(1000L)
            // ~4m/sec of northward travel
            lat += 0.000036
            m.onLocationUpdate(fix(clock, lat))
        }

        assertTrue(m.uiState.value.goalReached)
        assertTrue(m.uiState.value.totalDistanceMeters > 40.0)
        assertTrue("Expected GoalReached event, got $events", events.any { it == RunEvent.GoalReached })
        job.cancel()
    }

    @Test
    fun durationGoal_reachedOnClockTick() = runBlocking {
        val clock = FakeClock()
        val settings = AppSettings(
            goalType = GoalType.DURATION,
            goalDurationMinutes = 1,
            countdownEnabled = false
        )
        val m = manager(clock, settings)
        val events = mutableListOf<RunEvent>()
        val job = launch(Dispatchers.Unconfined, start = CoroutineStart.UNDISPATCHED) {
            m.events.collect { events.add(it) }
        }

        m.startRun()
        clock.advance(59_000L)
        m.tickElapsedClock()
        assertFalse(m.uiState.value.goalReached)

        clock.advance(2_000L)
        m.tickElapsedClock()
        assertTrue(m.uiState.value.goalReached)
        assertTrue(events.any { it == RunEvent.GoalReached })
        job.cancel()
    }

    @Test
    fun autoPause_thenAutoResume_afterSustainedStillnessAndMotion() = runBlocking {
        val clock = FakeClock()
        val settings = AppSettings(autoPauseEnabled = true, countdownEnabled = false)
        val m = manager(clock, settings)

        m.startRun()
        var lat = 36.75
        for (i in 1..5) {
            clock.advance(1000L)
            lat += 0.000030
            m.onLocationUpdate(fix(clock, lat))
        }
        assertEquals(RunStatus.RECORDING, m.uiState.value.status)
        assertTrue(m.uiState.value.totalDistanceMeters > 5.0)

        // Stand still at the same position with zero reported speed. The filter drops these as
        // stationary deadband, but auto-pause must still arm and fire after 8 seconds.
        for (i in 1..10) {
            clock.advance(1000L)
            m.onLocationUpdate(fix(clock, lat, speed = 0f))
        }
        val paused = m.uiState.value
        assertEquals(RunStatus.PAUSED, paused.status)
        assertTrue(paused.autoPaused)

        // Resume motion: needs >= 0.9 m/s sustained for 3s.
        for (i in 1..4) {
            clock.advance(1000L)
            lat += 0.000030
            m.onLocationUpdate(fix(clock, lat, speed = 3.3f))
        }
        val resumed = m.uiState.value
        assertEquals(RunStatus.RECORDING, resumed.status)
        assertFalse(resumed.autoPaused)
        assertTrue(resumed.routePoints.last().segmentIndex >= 1)
    }

    @Test
    fun autoPauseAndResume_workWhenFixesHaveNoReportedSpeed() = runBlocking {
        val clock = FakeClock()
        val settings = AppSettings(autoPauseEnabled = true, countdownEnabled = false)
        val m = manager(clock, settings)

        m.startRun()
        var lat = 36.75
        for (i in 1..5) {
            clock.advance(1000L)
            lat += 0.000030
            m.onLocationUpdate(fix(clock, lat, speed = null))
        }
        assertTrue(m.uiState.value.totalDistanceMeters > 5.0)
        assertEquals(RunStatus.RECORDING, m.uiState.value.status)

        // Standing still with no speed field: displacement fallback yields 0 m/s.
        for (i in 1..10) {
            clock.advance(1000L)
            m.onLocationUpdate(fix(clock, lat, speed = null))
        }
        assertEquals(RunStatus.PAUSED, m.uiState.value.status)
        assertTrue(m.uiState.value.autoPaused)

        // Moving again without speed field: displacement fallback drives auto-resume.
        for (i in 1..4) {
            clock.advance(1000L)
            lat += 0.000030
            m.onLocationUpdate(fix(clock, lat, speed = null))
        }
        assertEquals(RunStatus.RECORDING, m.uiState.value.status)
        assertFalse(m.uiState.value.autoPaused)
    }

    @Test
    fun restoreActiveRunIfPresent_restoresSynchronouslyAsPaused() = runBlocking {
        val clock = FakeClock()
        val store = RunHistoryStore(File(tempFolder.root, "run_history.json"))
        val settings = AppSettings(autoPauseEnabled = false, countdownEnabled = false)
        val m = RunSessionManager(
            historyStore = store,
            nowMs = { clock.wallMs },
            elapsedRealtimeMs = { clock.monoMs },
            settingsProvider = { settings }
        )

        m.startRun()
        var lat = 36.75
        for (i in 1..6) {
            clock.advance(1000L)
            lat += 0.000030
            m.onLocationUpdate(fix(clock, lat))
        }
        m.pauseRun()
        val expectedDistance = m.uiState.value.totalDistanceMeters
        assertTrue(expectedDistance > 5.0)

        val deadline = System.currentTimeMillis() + 5_000L
        var persistedDistance = 0.0
        while (System.currentTimeMillis() < deadline) {
            persistedDistance = store.loadActiveSnapshot()?.totalDistanceMeters ?: 0.0
            if (kotlin.math.abs(persistedDistance - expectedDistance) < 1e-6) break
            Thread.sleep(10L)
        }
        assertEquals("Active snapshot was not written", expectedDistance, persistedDistance, 1e-6)

        val restored = RunSessionManager(
            historyStore = store,
            nowMs = { clock.wallMs },
            elapsedRealtimeMs = { clock.monoMs },
            settingsProvider = { settings }
        )
        restored.restoreActiveRunIfPresent()
        // No awaiting/polling: restore must be complete when the call returns.
        assertEquals(RunStatus.PAUSED, restored.uiState.value.status)
        assertEquals(expectedDistance, restored.uiState.value.totalDistanceMeters, 1e-6)
        assertEquals(m.uiState.value.routePoints.size, restored.uiState.value.routePoints.size)
    }

    @Test
    fun autoLap_completesLapAtConfiguredDistance() = runBlocking {
        val clock = FakeClock()
        val settings = AppSettings(lapsEnabled = true, autoLapMeters = 20.0)
        val m = manager(clock, settings)

        m.startRun()
        var lat = 36.75
        for (i in 1..8) {
            clock.advance(1000L)
            lat += 0.000036 // ~4m per fix => ~28m total
            m.onLocationUpdate(fix(clock, lat))
        }

        val state = m.uiState.value
        assertEquals("total=${state.totalDistanceMeters} laps=${state.completedLaps}", 2, state.currentLapNumber)
        assertEquals(1, state.completedLaps.size)
        val lap = state.completedLaps.first()
        assertTrue("Expected auto-lap >= 20m, got ${lap.distanceMeters}", lap.distanceMeters >= 20.0)
        assertEquals(1, lap.lapNumber)
        assertTrue("Auto-lap must reset current lap distance", state.lapDistanceMeters < 20.0)
        assertTrue(state.totalDistanceMeters > lap.distanceMeters)
    }

    @Test
    fun stopRun_persistsGoalAndReachedFlagIntoUiState() = runBlocking {
        val clock = FakeClock()
        val settings = AppSettings(
            goalType = GoalType.DISTANCE,
            goalDistanceKm = 0.01,
            countdownEnabled = false
        )
        val m = manager(clock, settings)
        m.startRun()
        var lat = 36.7500
        for (i in 1..6) {
            clock.advance(1000L)
            lat += 0.000030 // ~3.3m/s
            m.onLocationUpdate(fix(clock, lat))
        }
        assertTrue("dist=${m.uiState.value.totalDistanceMeters}", m.uiState.value.goalReached)

        m.stopRun()
        val state = m.uiState.value
        assertEquals(RunStatus.FINISHED, state.status)
        assertEquals(1, state.savedRuns.size)
        val saved = state.savedRuns.first()
        assertEquals(GoalType.DISTANCE, saved.goal?.type)
        assertTrue(saved.goalReached)
    }
}
