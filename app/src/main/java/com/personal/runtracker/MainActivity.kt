package com.personal.runtracker

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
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
import androidx.compose.material.icons.automirrored.rounded.DirectionsRun
import androidx.compose.material.icons.rounded.Assessment
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.personal.runtracker.location.RunTrackingService
import com.personal.runtracker.model.RunStatus
import com.personal.runtracker.model.SavedRun
import com.personal.runtracker.ui.MapScreen
import com.personal.runtracker.ui.SettingsScreen
import com.personal.runtracker.ui.TotalsAndLapsScreen
import com.personal.runtracker.ui.theme.LocalWoodyEdition
import com.personal.runtracker.ui.theme.RunTrackerTheme

private enum class AppWindow {
    RUN,
    ACTIVITY,
    SETTINGS
}

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )

        val app = application as RunTrackerApp
        val sessionManager = app.sessionManager
        val settingsStore = app.settingsStore

        setContent {
            val settings by settingsStore.settings.collectAsStateWithLifecycle()
            RunTrackerTheme(edition = settings.themeEdition) {
                val palette = LocalWoodyEdition.current
                val lifecycleOwner = LocalLifecycleOwner.current
                val uiState by sessionManager.uiState.collectAsStateWithLifecycle()
                var currentWindow by rememberSaveable { mutableStateOf(AppWindow.RUN) }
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

                // Refresh permission/battery state and manage the preview location service
                // around the visible lifecycle. Active runs keep the foreground service alive.
                DisposableEffect(lifecycleOwner) {
                    val observer = LifecycleEventObserver { _, event ->
                        when (event) {
                            Lifecycle.Event.ON_RESUME -> {
                                val granted = checkLocationPermission()
                                hasLocationPermission = granted
                                isIgnoringBatteryOptimizations = checkIgnoringBatteryOptimizations()
                                if (granted) {
                                    RunTrackingService.sendAction(
                                        this@MainActivity,
                                        RunTrackingService.ACTION_START_PREVIEW
                                    )
                                }
                            }
                            Lifecycle.Event.ON_STOP -> {
                                val status = sessionManager.uiState.value.status
                                if (status != RunStatus.RECORDING && status != RunStatus.PAUSED) {
                                    RunTrackingService.sendAction(
                                        this@MainActivity,
                                        RunTrackingService.ACTION_STOP_PREVIEW
                                    )
                                }
                            }
                            else -> Unit
                        }
                    }
                    lifecycleOwner.lifecycle.addObserver(observer)
                    onDispose {
                        lifecycleOwner.lifecycle.removeObserver(observer)
                    }
                }

                LaunchedEffect(Unit) {
                    if (!hasLocationPermission) {
                        requestNeededPermissions()
                    }
                }

                BackHandler(enabled = currentWindow != AppWindow.RUN) {
                    currentWindow = AppWindow.RUN
                }

                val updateSettings: (com.personal.runtracker.settings.AppSettings) -> Unit = { updated ->
                    settingsStore.update { updated }
                }

                Scaffold(
                    containerColor = palette.bg,
                    bottomBar = {
                        NavigationBar(
                            containerColor = palette.surface,
                            contentColor = palette.text,
                            tonalElevation = 0.dp
                        ) {
                            NavigationBarItem(
                                selected = currentWindow == AppWindow.RUN,
                                onClick = { currentWindow = AppWindow.RUN },
                                icon = { Icon(Icons.AutoMirrored.Rounded.DirectionsRun, contentDescription = null) },
                                label = { Text("RUN") },
                                colors = navItemColors(palette)
                            )
                            NavigationBarItem(
                                selected = currentWindow == AppWindow.ACTIVITY,
                                onClick = { currentWindow = AppWindow.ACTIVITY },
                                icon = { Icon(Icons.Rounded.Assessment, contentDescription = null) },
                                label = { Text("ACTIVITY") },
                                colors = navItemColors(palette)
                            )
                            NavigationBarItem(
                                selected = currentWindow == AppWindow.SETTINGS,
                                onClick = { currentWindow = AppWindow.SETTINGS },
                                icon = { Icon(Icons.Rounded.Tune, contentDescription = null) },
                                label = { Text("SETTINGS") },
                                colors = navItemColors(palette)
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
                            isMapActive = currentWindow == AppWindow.RUN,
                            hasLocationPermission = hasLocationPermission,
                            showBatteryPrompt = !isIgnoringBatteryOptimizations && !batteryPromptDismissed,
                            settings = settings,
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
                                val status = sessionManager.uiState.value.status
                                if (status == RunStatus.RECORDING || status == RunStatus.PAUSED) {
                                    // Discard the active run and release GPS/wake-lock state.
                                    RunTrackingService.sendAction(
                                        this@MainActivity,
                                        RunTrackingService.ACTION_DISCARD_RUN
                                    )
                                } else {
                                    sessionManager.resetToIdle()
                                    if (checkLocationPermission()) {
                                        RunTrackingService.sendAction(
                                            this@MainActivity,
                                            RunTrackingService.ACTION_START_PREVIEW
                                        )
                                    }
                                }
                            },
                            onClearInspectedRun = {
                                inspectedRun = null
                            },
                            onOpenTotalsWindow = {
                                currentWindow = AppWindow.ACTIVITY
                            },
                            onOpenSettings = {
                                currentWindow = AppWindow.SETTINGS
                            },
                            onUpdateSettings = updateSettings
                        )

                        if (currentWindow == AppWindow.ACTIVITY) {
                            TotalsAndLapsScreen(
                                uiState = uiState,
                                settings = settings,
                                onBackToMap = { currentWindow = AppWindow.RUN },
                                onRecordLap = {
                                    RunTrackingService.sendAction(
                                        this@MainActivity,
                                        RunTrackingService.ACTION_RECORD_LAP
                                    )
                                },
                                onInspectRunOnMap = { run ->
                                    inspectedRun = run
                                    currentWindow = AppWindow.RUN
                                },
                                onDeleteRun = { id ->
                                    sessionManager.deleteSavedRun(id)
                                    if (inspectedRun?.id == id) {
                                        inspectedRun = null
                                    }
                                },
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(palette.bg)
                            )
                        }

                        if (currentWindow == AppWindow.SETTINGS) {
                            SettingsScreen(
                                settings = settings,
                                onUpdateSettings = updateSettings,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun navItemColors(palette: com.personal.runtracker.ui.theme.WoodyEdition) =
        NavigationBarItemDefaults.colors(
            selectedIconColor = palette.accent,
            selectedTextColor = palette.accent,
            indicatorColor = palette.accent.copy(alpha = 0.14f),
            unselectedIconColor = palette.muted,
            unselectedTextColor = palette.muted
        )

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
