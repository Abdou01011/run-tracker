package com.personal.runtracker

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Assessment
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.personal.runtracker.location.RunTrackingService
import com.personal.runtracker.model.SavedRun
import com.personal.runtracker.ui.MapScreen
import com.personal.runtracker.ui.TotalsAndLapsScreen
import com.personal.runtracker.ui.theme.RunTrackerTheme
import com.personal.runtracker.ui.theme.SlateSurface

private enum class AppWindow {
    MAP,
    TOTALS
}

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val app = application as RunTrackerApp
        val sessionManager = app.sessionManager

        setContent {
            RunTrackerTheme {
                val lifecycleOwner = LocalLifecycleOwner.current
                val uiState by sessionManager.uiState.collectAsStateWithLifecycle()
                var currentWindow by rememberSaveable { mutableStateOf(AppWindow.MAP) }
                var inspectedRun by remember { mutableStateOf<SavedRun?>(null) }

                var hasLocationPermission by remember {
                    mutableStateOf(checkLocationPermission())
                }
                var isIgnoringBatteryOptimizations by remember {
                    mutableStateOf(checkIgnoringBatteryOptimizations())
                }
                var batteryPromptDismissed by rememberSaveable { mutableStateOf(false) }

                val permissionLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestMultiplePermissions()
                ) { results ->
                    val granted = (results[Manifest.permission.ACCESS_FINE_LOCATION] == true) ||
                        (results[Manifest.permission.ACCESS_COARSE_LOCATION] == true)
                    hasLocationPermission = granted
                    if (granted) {
                        RunTrackingService.sendAction(
                            this@MainActivity,
                            RunTrackingService.ACTION_START_PREVIEW
                        )
                    }
                }

                val requestNeededPermissions = {
                    val perms = buildList {
                        add(Manifest.permission.ACCESS_FINE_LOCATION)
                        add(Manifest.permission.ACCESS_COARSE_LOCATION)
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            add(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    }.toTypedArray()
                    permissionLauncher.launch(perms)
                }

                // Refresh permission & battery-optimization state when returning from Settings
                DisposableEffect(lifecycleOwner) {
                    val observer = LifecycleEventObserver { _, event ->
                        if (event == Lifecycle.Event.ON_RESUME) {
                            val granted = checkLocationPermission()
                            if (granted && !hasLocationPermission) {
                                RunTrackingService.sendAction(
                                    this@MainActivity,
                                    RunTrackingService.ACTION_START_PREVIEW
                                )
                            }
                            hasLocationPermission = granted
                            isIgnoringBatteryOptimizations = checkIgnoringBatteryOptimizations()
                        }
                    }
                    lifecycleOwner.lifecycle.addObserver(observer)
                    onDispose {
                        lifecycleOwner.lifecycle.removeObserver(observer)
                    }
                }

                LaunchedEffect(Unit) {
                    if (hasLocationPermission) {
                        RunTrackingService.sendAction(
                            this@MainActivity,
                            RunTrackingService.ACTION_START_PREVIEW
                        )
                    } else {
                        requestNeededPermissions()
                    }
                }

                DisposableEffect(Unit) {
                    onDispose {
                        if (isFinishing) {
                            RunTrackingService.sendAction(
                                this@MainActivity,
                                RunTrackingService.ACTION_STOP_PREVIEW
                            )
                        }
                    }
                }

                BackHandler(enabled = currentWindow == AppWindow.TOTALS) {
                    currentWindow = AppWindow.MAP
                }

                Scaffold(
                    bottomBar = {
                        NavigationBar {
                            NavigationBarItem(
                                selected = currentWindow == AppWindow.MAP,
                                onClick = { currentWindow = AppWindow.MAP },
                                icon = { Icon(Icons.Rounded.Map, contentDescription = null) },
                                label = { Text("Map & Lap") }
                            )
                            NavigationBarItem(
                                selected = currentWindow == AppWindow.TOTALS,
                                onClick = { currentWindow = AppWindow.TOTALS },
                                icon = { Icon(Icons.Rounded.Assessment, contentDescription = null) },
                                label = { Text("Totals & Laps") }
                            )
                        }
                    }
                ) { innerPadding ->
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(bottom = innerPadding.calculateBottomPadding())
                    ) {
                        // Keep MapScreen mounted so MapView never detaches or loses pan/zoom/autoFollow
                        MapScreen(
                            uiState = uiState,
                            inspectedRun = inspectedRun,
                            isMapActive = currentWindow == AppWindow.MAP,
                            hasLocationPermission = hasLocationPermission,
                            showBatteryPrompt = !isIgnoringBatteryOptimizations && !batteryPromptDismissed,
                            onOpenBatterySettings = {
                                runCatching {
                                    startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                                }
                            },
                            onDismissBatteryPrompt = {
                                batteryPromptDismissed = true
                            },
                            onRequestPermission = requestNeededPermissions,
                            onStartRun = {
                                inspectedRun = null
                                RunTrackingService.sendAction(
                                    this@MainActivity,
                                    RunTrackingService.ACTION_START_RUN
                                )
                            },
                            onPauseRun = {
                                RunTrackingService.sendAction(
                                    this@MainActivity,
                                    RunTrackingService.ACTION_PAUSE_RUN
                                )
                            },
                            onResumeRun = {
                                RunTrackingService.sendAction(
                                    this@MainActivity,
                                    RunTrackingService.ACTION_RESUME_RUN
                                )
                            },
                            onLap = {
                                RunTrackingService.sendAction(
                                    this@MainActivity,
                                    RunTrackingService.ACTION_RECORD_LAP
                                )
                            },
                            onStopRun = {
                                RunTrackingService.sendAction(
                                    this@MainActivity,
                                    RunTrackingService.ACTION_STOP_RUN
                                )
                            },
                            onResetRun = {
                                sessionManager.resetToIdle()
                            },
                            onClearInspectedRun = {
                                inspectedRun = null
                            },
                            onOpenTotalsWindow = {
                                currentWindow = AppWindow.TOTALS
                            }
                        )

                        if (currentWindow == AppWindow.TOTALS) {
                            TotalsAndLapsScreen(
                                uiState = uiState,
                                onBackToMap = { currentWindow = AppWindow.MAP },
                                onRecordLap = {
                                    RunTrackingService.sendAction(
                                        this@MainActivity,
                                        RunTrackingService.ACTION_RECORD_LAP
                                    )
                                },
                                onInspectRunOnMap = { run ->
                                    inspectedRun = run
                                    currentWindow = AppWindow.MAP
                                },
                                onDeleteRun = { id ->
                                    sessionManager.deleteSavedRun(id)
                                    if (inspectedRun?.id == id) {
                                        inspectedRun = null
                                    }
                                },
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(SlateSurface)
                            )
                        }
                    }
                }
            }
        }
    }

    private fun checkLocationPermission(): Boolean {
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

    private fun checkIgnoringBatteryOptimizations(): Boolean {
        val pm = getSystemService(POWER_SERVICE) as PowerManager
        return pm.isIgnoringBatteryOptimizations(packageName)
    }
}
