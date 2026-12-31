package com.personal.runtracker

import android.app.Application
import android.os.SystemClock
import com.personal.runtracker.data.RunHistoryStore
import com.personal.runtracker.tracking.RunSessionManager
import org.osmdroid.config.Configuration
import java.io.File

class RunTrackerApp : Application() {
    lateinit var historyStore: RunHistoryStore
        private set
    lateinit var sessionManager: RunSessionManager
        private set

    override fun onCreate() {
        super.onCreate()
        historyStore = RunHistoryStore(File(filesDir, "run_history.json"))
        sessionManager = RunSessionManager(
            historyStore = historyStore,
            elapsedRealtimeMs = { SystemClock.elapsedRealtime() }
        )
        sessionManager.restoreActiveRunIfPresent()

        val basePath = File(filesDir, "osmdroid")
        val tileCache = File(cacheDir, "osmdroid/tiles")
        basePath.mkdirs()
        tileCache.mkdirs()

        Configuration.getInstance().apply {
            userAgentValue = "${BuildConfig.APPLICATION_ID}/${BuildConfig.VERSION_NAME}"
            osmdroidBasePath = basePath
            osmdroidTileCache = tileCache
        }
    }
}
