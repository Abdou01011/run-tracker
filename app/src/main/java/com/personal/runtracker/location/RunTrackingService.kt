package com.personal.runtracker.location

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.GnssStatus
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest as FusedLocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.personal.runtracker.MainActivity
import com.personal.runtracker.R
import com.personal.runtracker.RunTrackerApp
import com.personal.runtracker.model.RunEvent
import com.personal.runtracker.model.RunStatus
import com.personal.runtracker.model.RunUiState
import com.personal.runtracker.model.TrackPoint
import com.personal.runtracker.settings.SettingsStore
import com.personal.runtracker.tracking.GeoMath
import com.personal.runtracker.tracking.RunSessionManager
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.round

class RunTrackingService : LifecycleService() {

    private lateinit var locationManager: LocationManager
    private lateinit var notificationManager: NotificationManager
    private lateinit var sessionManager: RunSessionManager
    private lateinit var settingsStore: SettingsStore
    private lateinit var announcer: RunAnnouncer
    private var wakeLock: PowerManager.WakeLock? = null

    private var fusedClient: FusedLocationProviderClient? = null
    private var usingFused = false
    private var isListeningFused = false
    private var isListeningNetwork = false
    private var isListeningGps = false
    private var isListeningGnss = false
    private var isInForeground = false
    private var actionGeneration = 0
    private var tickerJob: Job? = null

    private val fusedCallback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            val location = result.locations.lastOrNull() ?: return
            val point = location.toTrackPoint()
            sessionManager.onLocationUpdate(
                point = point,
                isHighAccuracyGps = point.accuracyMeters <= MAX_TRACK_ACCURACY_METERS
            )
        }
    }

    private val gpsListener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            if (usingFused) return
            val point = location.toTrackPoint()
            sessionManager.onLocationUpdate(
                point = point,
                isHighAccuracyGps = point.accuracyMeters <= MAX_TRACK_ACCURACY_METERS
            )
        }

        override fun onProviderEnabled(provider: String) {
            if (provider == LocationManager.GPS_PROVIDER) {
                startLocationUpdates()
            }
        }

        @Deprecated("Deprecated in Android API 29")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
    }

    private val networkListener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            sessionManager.onLocationUpdate(
                point = location.toTrackPoint(),
                isHighAccuracyGps = false
            )
        }

        @Deprecated("Deprecated in Android API 29")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
    }

    private val gnssStatusCallback = object : GnssStatus.Callback() {
        override fun onSatelliteStatusChanged(status: GnssStatus) {
            var used = 0
            val total = status.satelliteCount
            for (i in 0 until total) {
                if (status.usedInFix(i)) used++
            }
            sessionManager.onGnssStatusUpdate(usedInFix = used, total = total)
        }
    }

    override fun onCreate() {
        super.onCreate()
        locationManager = getSystemService(Context.LOCATION_SERVICE) as LocationManager
        notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val app = application as RunTrackerApp
        sessionManager = app.sessionManager
        settingsStore = app.settingsStore
        announcer = RunAnnouncer(this)
        val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = powerManager.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "StravaAlternative:TrackingWakeLock"
        ).apply {
            setReferenceCounted(false)
        }
        createNotificationChannel()
        setupFusedLocation()

        lifecycleScope.launch {
            sessionManager.uiState.collectLatest { state ->
                if (isInForeground) {
                    notificationManager.notify(NOTIFICATION_ID, buildNotification(state))
                }
            }
        }
        lifecycleScope.launch {
            sessionManager.events.collect { event -> handleRunEvent(event) }
        }
    }

    private fun setupFusedLocation() {
        runCatching {
            val availability = GoogleApiAvailability.getInstance()
                .isGooglePlayServicesAvailable(this)
            if (availability == ConnectionResult.SUCCESS) {
                fusedClient = LocationServices.getFusedLocationProviderClient(this)
                usingFused = true
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        actionGeneration += 1
        val generation = actionGeneration
        val action = intent?.action
        if (action == null) {
            // Sticky restart after process death: resume only if an active run was restored.
            val state = sessionManager.uiState.value
            if (!isRunActive(state.status)) {
                shutdownService()
                return START_NOT_STICKY
            }
            if (!ensureForeground()) {
                shutdownService()
                return START_NOT_STICKY
            }
            startLocationUpdates()
            if (state.status == RunStatus.RECORDING) {
                lifecycleScope.launch {
                    withWakeLock {
                        startTicker()
                    }
                }
            }
            return START_STICKY
        }

        when (action) {
            ACTION_START_PREVIEW -> {
                if (isRunActive(sessionManager.uiState.value.status)) {
                    // An active run must keep foreground priority while previewing.
                    if (!ensureForeground()) {
                        shutdownService()
                        return START_NOT_STICKY
                    }
                }
                startLocationUpdates()
            }
            ACTION_START_RUN -> {
                if (!ensureForeground()) {
                    shutdownService()
                    return START_NOT_STICKY
                }
                lifecycleScope.launch {
                    withWakeLock {
                        startLocationUpdates()
                        sessionManager.startRun()
                    }
                }
            }
            ACTION_PAUSE_RUN -> {
                if (!isRunActive(sessionManager.uiState.value.status)) {
                    shutdownService()
                    return START_NOT_STICKY
                }
                if (!isInForeground && !ensureForeground()) {
                    shutdownService()
                    return START_NOT_STICKY
                }
                lifecycleScope.launch {
                    withWakeLock {
                        sessionManager.pauseRun()
                    }
                }
            }
            ACTION_RESUME_RUN -> {
                if (sessionManager.uiState.value.status != RunStatus.PAUSED) {
                    val status = sessionManager.uiState.value.status
                    if (!isRunActive(status)) {
                        shutdownService()
                        return START_NOT_STICKY
                    }
                    // Started via startForegroundService(): always satisfy the foreground
                    // contract even if the run was already recording (e.g. duplicate tap).
                    if (!ensureForeground()) {
                        shutdownService()
                        return START_NOT_STICKY
                    }
                    return START_STICKY
                }
                if (!ensureForeground()) {
                    shutdownService()
                    return START_NOT_STICKY
                }
                lifecycleScope.launch {
                    withWakeLock {
                        startLocationUpdates()
                        sessionManager.resumeRun()
                    }
                }
            }
            ACTION_RECORD_LAP -> {
                if (!isRunActive(sessionManager.uiState.value.status)) {
                    shutdownService()
                    return START_NOT_STICKY
                }
                if (!isInForeground && !ensureForeground()) {
                    shutdownService()
                    return START_NOT_STICKY
                }
                lifecycleScope.launch {
                    sessionManager.recordLap()
                }
            }
            ACTION_STOP_RUN -> {
                lifecycleScope.launch {
                    withWakeLock {
                        sessionManager.stopRun()
                    }
                }
                // Keep the service alive briefly so the spoken "run finished" cue is not cut off
                // by onDestroy. Any newer action bumps the generation and cancels this stop.
                lifecycleScope.launch {
                    delay(FINISH_CUE_GRACE_MS)
                    if (generation == actionGeneration) {
                        shutdownService()
                    }
                }
                return START_NOT_STICKY
            }
            ACTION_DISCARD_RUN -> {
                sessionManager.resetToIdle()
                lifecycleScope.launch {
                    withWakeLock {
                        releaseWakeLock()
                    }
                }
                stopTicker()
                demoteFromForeground()
                // Keep live location preview running while the Activity is visible.
                startLocationUpdates()
            }
            ACTION_STOP_PREVIEW -> {
                if (!isRunActive(sessionManager.uiState.value.status)) {
                    shutdownService()
                    return START_NOT_STICKY
                }
            }
            else -> {
                if (!isRunActive(sessionManager.uiState.value.status)) {
                    shutdownService()
                    return START_NOT_STICKY
                }
            }
        }
        return if (isRunActive(sessionManager.uiState.value.status)) START_STICKY else START_NOT_STICKY
    }

    private fun isRunActive(status: RunStatus): Boolean =
        status == RunStatus.RECORDING || status == RunStatus.PAUSED

    private fun shutdownService() {
        lifecycleScope.launch {
            withWakeLock {
                releaseWakeLock()
            }
        }
        stopTicker()
        stopLocationUpdates()
        demoteFromForeground()
        stopSelf()
    }

    override fun onDestroy() {
        lifecycleScope.launch {
            withWakeLock {
                releaseWakeLock()
            }
        }
        stopTicker()
        stopLocationUpdates()
        announcer.shutdown()
        super.onDestroy()
    }

    private fun handleRunEvent(event: RunEvent) {
        if (!settingsStore.settings.value.audioCuesEnabled) return
        when (event) {
            is RunEvent.LapCompleted -> {
                val lap = event.lap
                announcer.announce(
                    "Lap ${lap.lapNumber}. " +
                        "${spokenDistance(lap.distanceMeters)}. " +
                        "Time ${spokenDuration(lap.durationMs)}. " +
                        "Average pace ${spokenPace(lap.paceSecondsPerKm)} per kilometer."
                )
            }
            RunEvent.GoalReached -> announcer.announce("Goal reached. Great work.")
            RunEvent.AutoPaused -> announcer.announce("Auto paused.")
            RunEvent.AutoResumed -> announcer.announce("Resumed.")
            is RunEvent.RunFinished -> event.run?.let { run ->
                announcer.announce(
                    "Run finished. ${spokenDistance(run.totalDistanceMeters)} " +
                        "in ${spokenDuration(run.totalDurationMs)}."
                )
            }
        }
    }

    private fun spokenDistance(meters: Double): String =
        "${GeoMath.formatDistanceKm(meters)} kilometers"

    private fun spokenDuration(ms: Long): String {
        val totalSec = (ms / 1000L).coerceAtLeast(0L)
        val hours = totalSec / 3600L
        val minutes = (totalSec % 3600L) / 60L
        val seconds = totalSec % 60L
        val parts = buildList {
            if (hours > 0) add("$hours hour${if (hours == 1L) "" else "s"}")
            if (minutes > 0) add("$minutes minute${if (minutes == 1L) "" else "s"}")
            if (seconds > 0 || isEmpty()) add("$seconds second${if (seconds == 1L) "" else "s"}")
        }
        return parts.joinToString(" ")
    }

    private fun spokenPace(secPerKm: Double?): String {
        if (secPerKm == null || !secPerKm.isFinite() || secPerKm <= 0.0) return "unknown"
        val total = round(secPerKm).toInt()
        val min = total / 60
        val sec = total % 60
        return "$min minute${if (min == 1) "" else "s"} ${sec} second${if (sec == 1) "" else "s"}"
    }

    @SuppressLint("WakelockTimeout")
    private fun acquireWakeLock() {
        runCatching {
            val wl = wakeLock ?: return
            if (!wl.isHeld) {
                // Held only while a run is recording; released on pause, finish, discard and destroy.
                wl.acquire()
            }
        }
    }

    private fun releaseWakeLock() {
        runCatching {
            val wl = wakeLock ?: return
            if (wl.isHeld) {
                wl.release()
            }
        }
    }

    /** Guaranteed-release WakeLock scope: acquires, runs [block], and always releases in [finally] even if the block throws (CWE-764 fix). */
    suspend fun <T> withWakeLock(block: suspend () -> T): T? {
        acquireWakeLock()
        try {
            return block()
        } finally {
            releaseWakeLock()
        }
    }

    private fun startTicker() {
        if (tickerJob?.isActive == true) return
        tickerJob = lifecycleScope.launch {
            while (isActive) {
                sessionManager.tickElapsedClock()
                delay(500L)
            }
        }
    }

    private fun stopTicker() {
        tickerJob?.cancel()
        tickerJob = null
    }

    private fun hasLocationPermission(): Boolean {
        val fine = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        return fine || coarse
    }

    private fun hasFineLocationPermission(): Boolean =
        ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

    private fun startLocationUpdates() {
        if (!hasLocationPermission()) return

        // Seed immediate map center from last known fix while GPS acquires satellites
        if (sessionManager.uiState.value.currentLocation == null) {
            runCatching {
                val lastGps = locationManager.getLastKnownLocation(LocationManager.GPS_PROVIDER)
                val lastNet = locationManager.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
                val bestLast = when {
                    lastGps != null && lastNet != null ->
                        if (lastGps.time >= lastNet.time) lastGps else lastNet
                    lastGps != null -> lastGps
                    else -> lastNet
                }
                if (bestLast != null) {
                    sessionManager.onLocationUpdate(
                        point = bestLast.toTrackPoint(),
                        isHighAccuracyGps = false
                    )
                }
            }
        }

        if (usingFused) {
            if (!isListeningFused) {
                runCatching {
                    val request = FusedLocationRequest.Builder(
                        Priority.PRIORITY_HIGH_ACCURACY,
                        FUSED_INTERVAL_MS
                    )
                        .setMinUpdateIntervalMillis(FUSED_MIN_INTERVAL_MS)
                        .setMinUpdateDistanceMeters(0f)
                        .setMaxUpdateDelayMillis(0L)
                        .setWaitForAccurateLocation(false)
                        .build()
                    fusedClient?.requestLocationUpdates(request, fusedCallback, Looper.getMainLooper())
                    isListeningFused = true
                }
            }
        } else {
            // Fallback: raw GPS + network providers when Play Services is unavailable.
            if (!isListeningGps) {
                runCatching {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        val request = android.location.LocationRequest.Builder(GPS_INTERVAL_MS)
                            .setQuality(android.location.LocationRequest.QUALITY_HIGH_ACCURACY)
                            .setMinUpdateIntervalMillis(GPS_MIN_INTERVAL_MS)
                            .setMinUpdateDistanceMeters(0f)
                            .setMaxUpdateDelayMillis(0L)
                            .build()
                        locationManager.requestLocationUpdates(
                            LocationManager.GPS_PROVIDER,
                            request,
                            ContextCompat.getMainExecutor(this),
                            gpsListener
                        )
                    } else {
                        @Suppress("DEPRECATION")
                        locationManager.requestLocationUpdates(
                            LocationManager.GPS_PROVIDER,
                            GPS_INTERVAL_MS,
                            0f,
                            gpsListener,
                            Looper.getMainLooper()
                        )
                    }
                    isListeningGps = true
                }
            }

            if (!isListeningNetwork && locationManager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                runCatching {
                    @Suppress("DEPRECATION")
                    locationManager.requestLocationUpdates(
                        LocationManager.NETWORK_PROVIDER,
                        5000L,
                        10f,
                        networkListener,
                        Looper.getMainLooper()
                    )
                    isListeningNetwork = true
                }
            }
        }

        if (!isListeningGnss && hasFineLocationPermission()) {
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    locationManager.registerGnssStatusCallback(ContextCompat.getMainExecutor(this), gnssStatusCallback)
                } else {
                    @Suppress("DEPRECATION")
                    locationManager.registerGnssStatusCallback(
                        gnssStatusCallback,
                        Handler(Looper.getMainLooper())
                    )
                }
                isListeningGnss = true
            }
        }
    }

    private fun stopLocationUpdates() {
        if (isListeningFused) {
            runCatching { fusedClient?.removeLocationUpdates(fusedCallback) }
            isListeningFused = false
        }
        if (isListeningGps) {
            runCatching { locationManager.removeUpdates(gpsListener) }
            isListeningGps = false
        }
        if (isListeningNetwork) {
            runCatching { locationManager.removeUpdates(networkListener) }
            isListeningNetwork = false
        }
        if (isListeningGnss) {
            runCatching { locationManager.unregisterGnssStatusCallback(gnssStatusCallback) }
            isListeningGnss = false
        }
    }

    private fun ensureForeground(): Boolean {
        if (isInForeground) return true
        if (!hasLocationPermission()) return false
        val notification = buildNotification(sessionManager.uiState.value)
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            isInForeground = true
            true
        }.getOrDefault(false)
    }

    private fun demoteFromForeground() {
        if (!isInForeground) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
        isInForeground = false
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.notification_channel_description)
                setShowBadge(false)
            }
            notificationManager.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(state: RunUiState): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val lapIntent = PendingIntent.getForegroundService(
            this,
            1,
            Intent(this, RunTrackingService::class.java).setAction(ACTION_RECORD_LAP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val toggleAction = if (state.status == RunStatus.PAUSED) ACTION_RESUME_RUN else ACTION_PAUSE_RUN
        val toggleLabel = if (state.status == RunStatus.PAUSED) "Resume" else "Pause"
        val toggleIntent = PendingIntent.getForegroundService(
            this,
            2,
            Intent(this, RunTrackingService::class.java).setAction(toggleAction),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val totalDist = GeoMath.formatDistanceKm(state.totalDistanceMeters)
        val totalTime = GeoMath.formatDuration(state.totalElapsedMs)
        val lapPace = GeoMath.formatPace(
            state.rollingPaceSecondsPerKm ?: state.currentLapAveragePaceSecondsPerKm
        )

        val statusPrefix = when {
            state.status == RunStatus.PAUSED && state.autoPaused -> "Auto-paused"
            state.status == RunStatus.PAUSED -> "Paused"
            else -> "Lap ${state.currentLapNumber}"
        }
        val contentText = "$totalDist km • $totalTime • Pace $lapPace /km"

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setContentTitle("StravaAlternative — $statusPrefix")
            .setContentText(contentText)
            .setContentIntent(openAppIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(0, "Lap", lapIntent)
            .addAction(0, toggleLabel, toggleIntent)
            .build()
    }

    private fun Location.toTrackPoint(): TrackPoint = TrackPoint(
        latitude = latitude,
        longitude = longitude,
        altitudeMeters = if (hasAltitude()) altitude else null,
        timestampMs = if (time > 0L) time else System.currentTimeMillis(),
        accuracyMeters = if (hasAccuracy()) accuracy else 50f,
        speedMps = if (hasSpeed()) speed else null,
        bearingDeg = if (hasBearing()) bearing else null,
        elapsedRealtimeNanos = elapsedRealtimeNanos.takeIf { it > 0L }
    )

    companion object {
        private const val CHANNEL_ID = "run_tracking_channel"
        private const val NOTIFICATION_ID = 1001
        private const val MAX_TRACK_ACCURACY_METERS = 25f
        private const val FINISH_CUE_GRACE_MS = 5_000L
        private const val FUSED_INTERVAL_MS = 1000L
        private const val FUSED_MIN_INTERVAL_MS = 500L
        private const val GPS_INTERVAL_MS = 1000L
        private const val GPS_MIN_INTERVAL_MS = 500L

        const val ACTION_START_PREVIEW = "com.personal.runtracker.action.START_PREVIEW"
        const val ACTION_STOP_PREVIEW = "com.personal.runtracker.action.STOP_PREVIEW"
        const val ACTION_START_RUN = "com.personal.runtracker.action.START_RUN"
        const val ACTION_PAUSE_RUN = "com.personal.runtracker.action.PAUSE_RUN"
        const val ACTION_RESUME_RUN = "com.personal.runtracker.action.RESUME_RUN"
        const val ACTION_RECORD_LAP = "com.personal.runtracker.action.RECORD_LAP"
        const val ACTION_STOP_RUN = "com.personal.runtracker.action.STOP_RUN"
        const val ACTION_DISCARD_RUN = "com.personal.runtracker.action.DISCARD_RUN"

        fun sendAction(context: Context, action: String) {
            val intent = Intent(context, RunTrackingService::class.java).setAction(action)
            runCatching {
                if (action == ACTION_START_RUN || action == ACTION_RESUME_RUN) {
                    ContextCompat.startForegroundService(context, intent)
                } else {
                    context.startService(intent)
                }
            }
        }
    }
}