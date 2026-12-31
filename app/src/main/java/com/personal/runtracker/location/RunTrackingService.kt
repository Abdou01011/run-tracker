package com.personal.runtracker.location

import android.Manifest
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
import android.location.LocationRequest
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import com.personal.runtracker.MainActivity
import com.personal.runtracker.R
import com.personal.runtracker.RunTrackerApp
import com.personal.runtracker.model.RunStatus
import com.personal.runtracker.model.RunUiState
import com.personal.runtracker.model.TrackPoint
import com.personal.runtracker.tracking.GeoMath
import com.personal.runtracker.tracking.RunSessionManager
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class RunTrackingService : LifecycleService() {

    private lateinit var locationManager: LocationManager
    private lateinit var notificationManager: NotificationManager
    private lateinit var sessionManager: RunSessionManager
    private var wakeLock: PowerManager.WakeLock? = null

    private var tickerJob: Job? = null
    private var isListeningGps = false
    private var isListeningNetwork = false
    private var isListeningGnss = false
    private var isInForeground = false

    private val gpsListener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            sessionManager.onLocationUpdate(
                point = location.toTrackPoint(),
                isHighAccuracyGps = true
            )
        }

        override fun onProviderEnabled(provider: String) {
            if (provider == LocationManager.GPS_PROVIDER) {
                startLocationUpdates()
            }
        }

        override fun onProviderDisabled(provider: String) {
            if (provider == LocationManager.GPS_PROVIDER) {
                sessionManager.onGpsProviderDisabled()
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
        sessionManager = (application as RunTrackerApp).sessionManager
        val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = powerManager.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "RunTracker:TrackingWakeLock"
        ).apply {
            setReferenceCounted(false)
        }
        createNotificationChannel()

        lifecycleScope.launch {
            sessionManager.uiState.collectLatest { state ->
                if (isInForeground) {
                    notificationManager.notify(NOTIFICATION_ID, buildNotification(state))
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        if (intent?.action == null) {
            // Sticky restart after process death: restore listening/foreground state.
            startLocationUpdates()
            val state = sessionManager.uiState.value
            if (state.status == RunStatus.RECORDING || state.status == RunStatus.PAUSED) {
                if (ensureForeground()) {
                    if (state.status == RunStatus.RECORDING) {
                        acquireWakeLock()
                        startTicker()
                    }
                }
            }
            return START_STICKY
        }
        when (intent.action) {
            ACTION_START_PREVIEW -> {
                startLocationUpdates()
            }
            ACTION_START_RUN -> {
                if (!ensureForeground()) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                acquireWakeLock()
                startLocationUpdates()
                sessionManager.startRun()
                startTicker()
            }
            ACTION_PAUSE_RUN -> {
                if (!isInForeground && !ensureForeground()) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                sessionManager.pauseRun()
                releaseWakeLock()
                stopTicker()
            }
            ACTION_RESUME_RUN -> {
                if (!ensureForeground()) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                acquireWakeLock()
                startLocationUpdates()
                sessionManager.resumeRun()
                startTicker()
            }
            ACTION_RECORD_LAP -> {
                if (!isInForeground && !ensureForeground()) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                sessionManager.recordLap()
            }
            ACTION_STOP_RUN -> {
                sessionManager.stopRun()
                releaseWakeLock()
                stopTicker()
                demoteFromForeground()
            }
            ACTION_STOP_PREVIEW -> {
                val status = sessionManager.uiState.value.status
                if (status != RunStatus.RECORDING && status != RunStatus.PAUSED) {
                    releaseWakeLock()
                    stopLocationUpdates()
                    stopSelf()
                }
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        releaseWakeLock()
        stopTicker()
        stopLocationUpdates()
        super.onDestroy()
    }

    private fun acquireWakeLock() {
        runCatching {
            val wl = wakeLock ?: return
            if (!wl.isHeld) {
                wl.acquire(WAKELOCK_MAX_DURATION_MS)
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

        // Register GPS listener even if provider is currently off so onProviderEnabled fires later.
        if (!isListeningGps) {
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    val request = LocationRequest.Builder(1000L)
                        .setQuality(LocationRequest.QUALITY_HIGH_ACCURACY)
                        .setMinUpdateIntervalMillis(500L)
                        .setMinUpdateDistanceMeters(0f)
                        .build()
                    locationManager.requestLocationUpdates(
                        LocationManager.GPS_PROVIDER,
                        request,
                        mainExecutor,
                        gpsListener
                    )
                } else {
                    @Suppress("DEPRECATION")
                    locationManager.requestLocationUpdates(
                        LocationManager.GPS_PROVIDER,
                        1000L,
                        0f,
                        gpsListener,
                        Looper.getMainLooper()
                    )
                }
                isListeningGps = true
            }
        }

        if (!isListeningGnss && hasFineLocationPermission()) {
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    locationManager.registerGnssStatusCallback(mainExecutor, gnssStatusCallback)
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

    private fun stopLocationUpdates() {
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

        val statusPrefix = if (state.status == RunStatus.PAUSED) "Paused" else "Lap ${state.currentLapNumber}"
        val contentText = "$totalDist km • $totalTime • Pace $lapPace /km"

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setContentTitle("RunTracker — $statusPrefix")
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
        private const val WAKELOCK_MAX_DURATION_MS = 6L * 60L * 60L * 1000L

        const val ACTION_START_PREVIEW = "com.personal.runtracker.action.START_PREVIEW"
        const val ACTION_STOP_PREVIEW = "com.personal.runtracker.action.STOP_PREVIEW"
        const val ACTION_START_RUN = "com.personal.runtracker.action.START_RUN"
        const val ACTION_PAUSE_RUN = "com.personal.runtracker.action.PAUSE_RUN"
        const val ACTION_RESUME_RUN = "com.personal.runtracker.action.RESUME_RUN"
        const val ACTION_RECORD_LAP = "com.personal.runtracker.action.RECORD_LAP"
        const val ACTION_STOP_RUN = "com.personal.runtracker.action.STOP_RUN"

        fun sendAction(context: Context, action: String) {
            val intent = Intent(context, RunTrackingService::class.java).setAction(action)
            if (action == ACTION_START_RUN || action == ACTION_RESUME_RUN) {
                ContextCompat.startForegroundService(context, intent)
            } else {
                context.startService(intent)
            }
        }
    }
}
