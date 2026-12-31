package com.personal.runtracker

import android.app.Application
import android.os.SystemClock
import com.personal.runtracker.data.RunHistoryStore
import com.personal.runtracker.settings.SettingsStore
import com.personal.runtracker.tracking.RunSessionManager
import org.maplibre.android.MapLibre
import java.io.File

class RunTrackerApp : Application() {
    lateinit var historyStore: RunHistoryStore
        private set
    lateinit var settingsStore: SettingsStore
        private set
    lateinit var sessionManager: RunSessionManager
        private set

    override fun onCreate() {
        super.onCreate()
        settingsStore = SettingsStore(this)
        historyStore = RunHistoryStore(File(filesDir, "run_history.json"))
        sessionManager = RunSessionManager(
            historyStore = historyStore,
            elapsedRealtimeMs = { SystemClock.elapsedRealtime() },
            settingsProvider = { settingsStore.settings.value }
        )
        sessionManager.restoreActiveRunIfPresent()

        // MapLibre vector engine: OpenFreeMap styles require no API key.
        MapLibre.getInstance(this)
    }
}
