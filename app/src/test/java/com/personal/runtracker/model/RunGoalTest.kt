package com.personal.runtracker.model

import com.personal.runtracker.settings.AppSettings
import com.personal.runtracker.settings.MapStyleOption
import com.personal.runtracker.ui.theme.WoodyEdition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RunGoalTest {

    @Test
    fun distanceGoal_progressReachedAndLabel() {
        val goal = RunGoal(GoalType.DISTANCE, targetMeters = 5000.0)
        assertEquals(0.5f, goal.progress(2500.0, 0L), 1e-6f)
        assertEquals(1f, goal.progress(6000.0, 0L), 1e-6f)
        assertFalse(goal.isReached(4999.0, 0L))
        assertTrue(goal.isReached(5000.0, 0L))
        assertEquals("Goal 5 km", goal.label())
        assertEquals("Goal 800 m", RunGoal(GoalType.DISTANCE, targetMeters = 800.0).label())
    }

    @Test
    fun durationGoal_progressReachedAndLabel() {
        val goal = RunGoal(GoalType.DURATION, targetDurationMs = 30 * 60_000L)
        assertEquals(0.5f, goal.progress(0.0, 15 * 60_000L), 1e-6f)
        assertFalse(goal.isReached(0.0, 29 * 60_000L))
        assertTrue(goal.isReached(0.0, 30 * 60_000L))
        assertEquals("Goal 30 min", goal.label())
    }

    @Test
    fun noneGoal_neverReached() {
        val goal = RunGoal(GoalType.NONE)
        assertEquals(0f, goal.progress(10_000.0, 10_000_000L), 1e-6f)
        assertFalse(goal.isReached(10_000.0, 10_000_000L))
        assertEquals("No goal", goal.label())
    }

    @Test
    fun appSettings_mapsGoalTypeToRunGoal() {
        assertNull(AppSettings(goalType = GoalType.NONE).goal)

        val dist = AppSettings(goalType = GoalType.DISTANCE, goalDistanceKm = 10.0).goal!!
        assertEquals(GoalType.DISTANCE, dist.type)
        assertEquals(10_000.0, dist.targetMeters, 1e-6)

        val dur = AppSettings(goalType = GoalType.DURATION, goalDurationMinutes = 45).goal!!
        assertEquals(GoalType.DURATION, dur.type)
        assertEquals(45 * 60_000L, dur.targetDurationMs)
    }

    @Test
    fun mapStyleOption_fallsBackToLiberty() {
        assertEquals(MapStyleOption.BRIGHT, MapStyleOption.fromKey("bright"))
        assertEquals(MapStyleOption.POSITRON, MapStyleOption.fromKey("POSITRON"))
        assertEquals(MapStyleOption.LIBERTY, MapStyleOption.fromKey("unknown"))
        assertEquals(MapStyleOption.LIBERTY, MapStyleOption.fromKey(null))
        assertTrue(MapStyleOption.LIBERTY.url.startsWith("https://"))
    }

    @Test
    fun woodyEditions_haveDistinctKeysAndLabels() {
        assertEquals(WoodyEdition.entries.size, WoodyEdition.entries.map { it.key }.toSet().size)
        assertTrue(WoodyEdition.entries.all { it.label.isNotBlank() })
        assertEquals(WoodyEdition.CYAN, WoodyEdition.fromKey(null))
    }
}
