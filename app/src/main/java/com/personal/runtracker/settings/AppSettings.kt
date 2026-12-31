package com.personal.runtracker.settings

import android.content.Context
import android.content.SharedPreferences
import com.personal.runtracker.model.GoalType
import com.personal.runtracker.model.RunGoal
import com.personal.runtracker.ui.theme.WoodyEdition
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class MapStyleOption(val key: String, val label: String, val url: String) {
    LIBERTY("liberty", "Liberty (vivid)", "https://tiles.openfreemap.org/styles/liberty"),
    BRIGHT("bright", "Bright (light)", "https://tiles.openfreemap.org/styles/bright"),
    POSITRON("positron", "Positron (minimal)", "https://tiles.openfreemap.org/styles/positron");

    companion object {
        fun fromKey(key: String?): MapStyleOption =
            entries.firstOrNull { it.key.equals(key, ignoreCase = true) } ?: LIBERTY
    }
}

data class AppSettings(
    val themeEdition: WoodyEdition = WoodyEdition.CYAN,
    val mapStyle: MapStyleOption = MapStyleOption.LIBERTY,
    val lapsEnabled: Boolean = true,
    val autoLapMeters: Double? = null,
    val autoPauseEnabled: Boolean = false,
    val audioCuesEnabled: Boolean = true,
    val countdownEnabled: Boolean = true,
    val keepScreenOn: Boolean = false,
    val goalType: GoalType = GoalType.NONE,
    val goalDistanceKm: Double = 5.0,
    val goalDurationMinutes: Int = 30,
    val weightKg: Int = 70
) {
    val goal: RunGoal?
        get() = when (goalType) {
            GoalType.NONE -> null
            GoalType.DISTANCE -> RunGoal(GoalType.DISTANCE, targetMeters = goalDistanceKm * 1000.0)
            GoalType.DURATION -> RunGoal(GoalType.DURATION, targetDurationMs = goalDurationMinutes * 60_000L)
        }
}

/** Persistent user settings backed by SharedPreferences and exposed as a StateFlow. */
class SettingsStore(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences("strava_alt_settings", Context.MODE_PRIVATE)

    private val _settings = MutableStateFlow(read())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    fun update(transform: (AppSettings) -> AppSettings) {
        val next = transform(_settings.value)
        _settings.value = next
        write(next)
    }

    private fun read(): AppSettings = AppSettings(
        themeEdition = WoodyEdition.fromKey(prefs.getString(KEY_THEME, null)),
        mapStyle = MapStyleOption.fromKey(prefs.getString(KEY_MAP_STYLE, null)),
        lapsEnabled = prefs.getBoolean(KEY_LAPS_ENABLED, true),
        autoLapMeters = prefs.getFloat(KEY_AUTO_LAP_M, -1f).let { if (it <= 0f) null else it.toDouble() },
        autoPauseEnabled = prefs.getBoolean(KEY_AUTO_PAUSE, false),
        audioCuesEnabled = prefs.getBoolean(KEY_AUDIO_CUES, true),
        countdownEnabled = prefs.getBoolean(KEY_COUNTDOWN, true),
        keepScreenOn = prefs.getBoolean(KEY_KEEP_SCREEN_ON, false),
        goalType = runCatching {
            GoalType.valueOf(prefs.getString(KEY_GOAL_TYPE, GoalType.NONE.name) ?: GoalType.NONE.name)
        }.getOrDefault(GoalType.NONE),
        goalDistanceKm = prefs.getFloat(KEY_GOAL_DISTANCE_KM, 5.0f).toDouble(),
        goalDurationMinutes = prefs.getInt(KEY_GOAL_DURATION_MIN, 30),
        weightKg = prefs.getInt(KEY_WEIGHT_KG, 70)
    )

    private fun write(s: AppSettings) {
        prefs.edit()
            .putString(KEY_THEME, s.themeEdition.key)
            .putString(KEY_MAP_STYLE, s.mapStyle.key)
            .putBoolean(KEY_LAPS_ENABLED, s.lapsEnabled)
            .putFloat(KEY_AUTO_LAP_M, s.autoLapMeters?.toFloat() ?: -1f)
            .putBoolean(KEY_AUTO_PAUSE, s.autoPauseEnabled)
            .putBoolean(KEY_AUDIO_CUES, s.audioCuesEnabled)
            .putBoolean(KEY_COUNTDOWN, s.countdownEnabled)
            .putBoolean(KEY_KEEP_SCREEN_ON, s.keepScreenOn)
            .putString(KEY_GOAL_TYPE, s.goalType.name)
            .putFloat(KEY_GOAL_DISTANCE_KM, s.goalDistanceKm.toFloat())
            .putInt(KEY_GOAL_DURATION_MIN, s.goalDurationMinutes)
            .putInt(KEY_WEIGHT_KG, s.weightKg)
            .apply()
    }

    private companion object {
        const val KEY_THEME = "theme"
        const val KEY_MAP_STYLE = "map_style"
        const val KEY_LAPS_ENABLED = "laps_enabled"
        const val KEY_AUTO_LAP_M = "auto_lap_m"
        const val KEY_AUTO_PAUSE = "auto_pause"
        const val KEY_AUDIO_CUES = "audio_cues"
        const val KEY_COUNTDOWN = "countdown"
        const val KEY_KEEP_SCREEN_ON = "keep_screen_on"
        const val KEY_GOAL_TYPE = "goal_type"
        const val KEY_GOAL_DISTANCE_KM = "goal_distance_km"
        const val KEY_GOAL_DURATION_MIN = "goal_duration_min"
        const val KEY_WEIGHT_KG = "weight_kg"
    }
}
