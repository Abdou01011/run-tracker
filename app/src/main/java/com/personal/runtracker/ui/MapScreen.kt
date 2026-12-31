package com.personal.runtracker.ui

import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Assessment
import androidx.compose.material.icons.rounded.BatteryAlert
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.GpsFixed
import androidx.compose.material.icons.rounded.GpsNotFixed
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material.icons.outlined.WbSunny
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.personal.runtracker.model.GoalType
import com.personal.runtracker.model.RunStatus
import com.personal.runtracker.model.RunUiState
import com.personal.runtracker.model.SavedRun
import com.personal.runtracker.model.TrackPoint
import com.personal.runtracker.settings.AppSettings
import com.personal.runtracker.tracking.GeoMath
import com.personal.runtracker.tracking.RunAnalytics
import com.personal.runtracker.ui.theme.LocalWoodyEdition
import com.personal.runtracker.ui.theme.WoodyEdition
import kotlinx.coroutines.delay
import org.maplibre.android.annotations.Annotation
import org.maplibre.android.annotations.Icon
import org.maplibre.android.annotations.IconFactory
import org.maplibre.android.annotations.MarkerOptions
import org.maplibre.android.annotations.PolygonOptions
import org.maplibre.android.annotations.PolylineOptions
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MapScreen(
    uiState: RunUiState,
    inspectedRun: SavedRun?,
    isMapActive: Boolean,
    hasLocationPermission: Boolean,
    showBatteryPrompt: Boolean,
    settings: AppSettings,
    onOpenBatterySettings: () -> Unit,
    onDismissBatteryPrompt: () -> Unit,
    onRequestPermission: () -> Unit,
    onStartRun: () -> Unit,
    onPauseRun: () -> Unit,
    onResumeRun: () -> Unit,
    onLap: () -> Unit,
    onStopRun: () -> Unit,
    onResetRun: () -> Unit,
    onClearInspectedRun: () -> Unit,
    onOpenTotalsWindow: () -> Unit,
    onOpenSettings: () -> Unit,
    onUpdateSettings: (AppSettings) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val haptics = LocalHapticFeedback.current
    val view = LocalView.current
    val palette = LocalWoodyEdition.current

    var autoFollow by rememberSaveable { mutableStateOf(true) }
    var hasCenteredInitially by rememberSaveable { mutableStateOf(false) }
    var showFinishDialog by remember { mutableStateOf(false) }
    var showWeakGpsStartDialog by remember { mutableStateOf(false) }
    var showOptionsSheet by remember { mutableStateOf(false) }
    var countdown by remember { mutableStateOf<Int?>(null) }

    DisposableEffect(view, settings.keepScreenOn) {
        view.keepScreenOn = settings.keepScreenOn
        onDispose { view.keepScreenOn = false }
    }

    // Pre-start 3-2-1-GO countdown (Nike Run Club style).
    LaunchedEffect(countdown) {
        val value = countdown ?: return@LaunchedEffect
        if (value > 0) {
            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            delay(800L)
            countdown = value - 1
        } else {
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            delay(400L)
            countdown = null
            onStartRun()
        }
    }

    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var styleReady by remember { mutableStateOf(0) }
    val mapView = remember {
        MapView(context).apply {
            onCreate(null)
            onStart()
        }
    }

    val accentInt = palette.accent.toArgb()
    val accent2Int = palette.accent2.toArgb()
    val mintInt = palette.mint.toArgb()
    val dangerInt = palette.danger.toArgb()
    val bgInt = palette.bg.toArgb()

    val iconFactory = remember { IconFactory.getInstance(context) }
    fun drawableToIcon(drawable: Drawable): Icon =
        iconFactory.fromBitmap((drawable as BitmapDrawable).bitmap)

    val dotIcon = remember(accentInt) {
        drawableToIcon(MapMarkerIcons.createCurrentLocationDrawable(context, accentInt))
    }
    val chevronIcons = remember(accentInt) { mutableMapOf<Int, Icon>() }
    val startIcon = remember(mintInt) {
        drawableToIcon(MapMarkerIcons.createEndpointPinDrawable(context, true, mintInt, dangerInt))
    }
    val finishIcon = remember(dangerInt) {
        drawableToIcon(MapMarkerIcons.createEndpointPinDrawable(context, false, mintInt, dangerInt))
    }
    val lapIconCache = remember(accentInt, accent2Int) { mutableMapOf<Int, Icon>() }
    val liveAnnotations = remember { mutableListOf<Annotation>() }
    val routeAnnotations = remember { mutableListOf<Annotation>() }

    // Lifecycle bridging for MapLibre MapView.
    DisposableEffect(lifecycleOwner, mapView, isMapActive) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> if (isMapActive) mapView.onResume() else mapView.onPause()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        if (isMapActive) mapView.onResume() else mapView.onPause()
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    DisposableEffect(mapView) {
        onDispose {
            mapView.onPause()
            mapView.onStop()
            mapView.onDestroy()
        }
    }

    // Map ready + style (OpenFreeMap vector tiles: full-colour buildings, parks, water, labels).
    LaunchedEffect(Unit) {
        mapView.getMapAsync { mlMap ->
            map = mlMap
            mlMap.uiSettings.apply {
                setCompassEnabled(true)
                setCompassFadeFacingNorth(true)
                setAttributionEnabled(true)
                setLogoEnabled(false)
                setAttributionMargins(12, 12, 12, 12)
            }
            mlMap.setMinZoomPreference(3.0)
            mlMap.setMaxZoomPreference(20.0)
            mlMap.addOnCameraMoveStartedListener { reason ->
                if (reason == MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE) {
                    autoFollow = false
                }
            }
        }
    }

    LaunchedEffect(map, settings.mapStyle.url) {
        val m = map ?: return@LaunchedEffect
        m.setStyle(Style.Builder().fromUri(settings.mapStyle.url)) {
            styleReady += 1
        }
    }

    val displayedPoints: List<TrackPoint> = inspectedRun?.routePoints ?: uiState.routePoints
    val displayedStart: TrackPoint? = if (inspectedRun != null) {
        inspectedRun.routePoints.firstOrNull()
    } else {
        uiState.startPoint
    }
    val displayedFinish: TrackPoint? = when {
        inspectedRun != null -> inspectedRun.routePoints.lastOrNull()
        uiState.status == RunStatus.RECORDING -> null
        else -> uiState.finishPoint
    }

    // Route polylines, lap split pins and start/finish markers.
    LaunchedEffect(
        displayedPoints, displayedStart, displayedFinish, uiState.status,
        inspectedRun?.id, map, settings.mapStyle.url, styleReady, accentInt, accent2Int
    ) {
        val m = map ?: return@LaunchedEffect
        if (styleReady == 0) return@LaunchedEffect
        m.removeAnnotations(routeAnnotations)
        routeAnnotations.clear()

        data class RouteRunSegment(val lapNumber: Int, val points: MutableList<LatLng>)
        val segments = mutableListOf<RouteRunSegment>()
        val lapBoundaries = mutableListOf<Pair<Int, LatLng>>()
        var prevKey: Pair<Int, Int>? = null
        var prevLapNumber: Int? = null
        var prevPoint: TrackPoint? = null

        for (pt in displayedPoints) {
            val geo = LatLng(pt.latitude, pt.longitude)
            val key = pt.segmentIndex to pt.lapNumber
            if (key != prevKey) {
                segments.add(RouteRunSegment(pt.lapNumber, mutableListOf(geo)))
                if (prevLapNumber != null && pt.lapNumber > prevLapNumber && prevPoint != null) {
                    lapBoundaries.add(prevLapNumber to LatLng(prevPoint.latitude, prevPoint.longitude))
                }
                prevKey = key
            } else {
                segments.last().points.add(geo)
            }
            prevLapNumber = pt.lapNumber
            prevPoint = pt
        }

        for (seg in segments) {
            if (seg.points.size < 2) continue
            val casing = m.addPolyline(
                PolylineOptions()
                    .addAll(seg.points)
                    .color(bgInt)
                    .width(10f)
                    .alpha(0.9f)
            )
            val fillColor = if (seg.lapNumber % 2 == 1) accentInt else accent2Int
            val fill = m.addPolyline(
                PolylineOptions()
                    .addAll(seg.points)
                    .color(fillColor)
                    .width(6f)
            )
            routeAnnotations.add(casing)
            routeAnnotations.add(fill)
        }

        for ((lapNum, geo) in lapBoundaries) {
            val icon = lapIconCache.getOrPut(lapNum) {
                drawableToIcon(
                    MapMarkerIcons.createLapPinDrawable(
                        context, lapNum,
                        primaryColor = accent2Int,
                        secondaryColor = accentInt
                    )
                )
            }
            val marker = m.addMarker(
                MarkerOptions()
                    .position(geo)
                    .icon(icon)
                    .title("End of Lap $lapNum")
            )
            routeAnnotations.add(marker)
        }

        val isLoopOverlap = displayedStart != null && displayedFinish != null &&
            GeoMath.distanceMeters(
                displayedStart.latitude,
                displayedStart.longitude,
                displayedFinish.latitude,
                displayedFinish.longitude
            ) < 15.0

        displayedStart?.let { st ->
            val marker = m.addMarker(
                MarkerOptions()
                    .position(LatLng(st.latitude, st.longitude))
                    .icon(startIcon)
                    .title("Start")
            )
            routeAnnotations.add(marker)
        }
        displayedFinish?.let { fn ->
            val marker = m.addMarker(
                MarkerOptions()
                    .position(LatLng(fn.latitude, fn.longitude))
                    .icon(finishIcon)
                    .title("Finish")
            )
            routeAnnotations.add(marker)
        }
        @Suppress("UNUSED_VARIABLE")
        val unusedLoopHint = isLoopOverlap
    }

    // Live location dot + accuracy halo.
    LaunchedEffect(
        uiState.currentLocation, uiState.currentAccuracyMeters, inspectedRun?.id,
        map, settings.mapStyle.url, styleReady, accentInt
    ) {
        val m = map ?: return@LaunchedEffect
        if (styleReady == 0) return@LaunchedEffect
        m.removeAnnotations(liveAnnotations)
        liveAnnotations.clear()
        if (inspectedRun != null) return@LaunchedEffect
        val loc = uiState.currentLocation ?: return@LaunchedEffect

        val radius = loc.accuracyMeters.coerceIn(3f, 80f).toDouble()
        val circle = circlePoints(loc.latitude, loc.longitude, radius)
        val halo = m.addPolygon(
            PolygonOptions()
                .addAll(circle)
                .fillColor(withAlpha(accentInt, 0.16f))
                .strokeColor(withAlpha(accentInt, 0.45f))
        )
        liveAnnotations.add(halo)

        val showHeading = (loc.speedMps ?: 0f) > 0.8f && loc.bearingDeg != null
        val icon = if (showHeading) {
            val bucket = (((loc.bearingDeg!! + 360f) % 360f) / 15f).toInt() * 15
            chevronIcons.getOrPut(bucket) {
                drawableToIcon(
                    MapMarkerIcons.createHeadingChevronDrawable(
                        context, accentInt, rotationDeg = bucket.toFloat()
                    )
                )
            }
        } else {
            dotIcon
        }
        val marker = m.addMarker(
            MarkerOptions()
                .position(LatLng(loc.latitude, loc.longitude))
                .icon(icon)
        )
        liveAnnotations.add(marker)
    }

    // Fit bounds when opening a saved run for inspection.
    LaunchedEffect(inspectedRun?.id, map) {
        val m = map ?: return@LaunchedEffect
        if (inspectedRun != null && inspectedRun.routePoints.isNotEmpty()) {
            autoFollow = false
            val points = inspectedRun.routePoints.map { LatLng(it.latitude, it.longitude) }
            if (points.size == 1) {
                m.animateCamera(CameraUpdateFactory.newLatLngZoom(points.first(), 17.0), 450)
            } else {
                val bounds = LatLngBounds.Builder().apply { points.forEach { include(it) } }.build()
                runCatching {
                    m.animateCamera(CameraUpdateFactory.newLatLngBounds(bounds, 120), 450)
                }
            }
        }
    }

    // Camera follow / initial centering.
    LaunchedEffect(uiState.currentLocation, autoFollow, inspectedRun, map) {
        val m = map ?: return@LaunchedEffect
        val loc = uiState.currentLocation ?: return@LaunchedEffect
        if (inspectedRun != null) return@LaunchedEffect
        val geo = LatLng(loc.latitude, loc.longitude)
        if (!hasCenteredInitially) {
            hasCenteredInitially = true
            m.moveCamera(CameraUpdateFactory.newLatLngZoom(geo, 17.5))
        } else if (autoFollow) {
            m.animateCamera(CameraUpdateFactory.newLatLngZoom(geo, m.cameraPosition.zoom.coerceAtLeast(16.5)), 500)
        }
    }

    val attemptStartRun = {
        val acc = uiState.currentAccuracyMeters
        if (acc == null || acc > 12f) {
            showWeakGpsStartDialog = true
        } else if (settings.countdownEnabled) {
            countdown = 3
        } else {
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            onStartRun()
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        AndroidView(
            factory = { mapView },
            update = {},
            modifier = Modifier.fillMaxSize()
        )

        // Top bar: GPS chip, goal banner, keep-screen toggle and Totals pill.
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                GpsAccuracyChip(
                    accuracyMeters = uiState.currentAccuracyMeters,
                    satellitesUsed = uiState.satellitesUsed,
                    hasGpsLock = uiState.hasGpsLock,
                    hasPermission = hasLocationPermission,
                    onRequestPermission = onRequestPermission
                )

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Surface(
                        shape = CircleShape,
                        color = if (settings.keepScreenOn) palette.warning else palette.surface.copy(alpha = 0.88f),
                        border = BorderStroke(1.dp, palette.accent.copy(alpha = 0.25f)),
                        shadowElevation = 6.dp
                    ) {
                        IconButton(
                            onClick = {
                                onUpdateSettings(settings.copy(keepScreenOn = !settings.keepScreenOn))
                            },
                            modifier = Modifier.size(40.dp)
                        ) {
                            Icon(
                                imageVector = if (settings.keepScreenOn) Icons.Rounded.WbSunny else Icons.Outlined.WbSunny,
                                contentDescription = if (settings.keepScreenOn) "Allow screen sleep" else "Keep screen on",
                                tint = if (settings.keepScreenOn) palette.onAccent else palette.accent,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(24.dp),
                        color = palette.surface.copy(alpha = 0.9f),
                        border = BorderStroke(1.dp, palette.accent.copy(alpha = 0.3f)),
                        shadowElevation = 8.dp,
                        modifier = Modifier
                            .clip(RoundedCornerShape(24.dp))
                            .clickable(onClick = onOpenTotalsWindow)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Assessment,
                                contentDescription = "Activity and history",
                                tint = palette.accent,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            val label = if (uiState.status == RunStatus.IDLE && uiState.savedRuns.isEmpty()) {
                                "ACTIVITY"
                            } else {
                                "ACTIVITY • ${uiState.savedRuns.size}"
                            }
                            Text(
                                text = label,
                                color = palette.text,
                                style = MaterialTheme.typography.labelLarge.merge(TabularStyle),
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }

            if (uiState.goalReached && (uiState.status == RunStatus.RECORDING || uiState.status == RunStatus.PAUSED)) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = palette.mint.copy(alpha = 0.16f),
                    border = BorderStroke(1.dp, palette.mint.copy(alpha = 0.55f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "★ GOAL REACHED — ${uiState.goal?.label() ?: ""}",
                        color = palette.mint,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                    )
                }
            }

            if (showBatteryPrompt) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = palette.surface.copy(alpha = 0.92f),
                    border = BorderStroke(1.dp, palette.warning.copy(alpha = 0.35f)),
                    shadowElevation = 4.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.BatteryAlert,
                            contentDescription = null,
                            tint = palette.warning,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Allow unrestricted battery for reliable screen-off GPS.",
                            color = palette.text,
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = onOpenBatterySettings) {
                            Text("Settings", color = palette.accent, fontWeight = FontWeight.Bold)
                        }
                        IconButton(onClick = onDismissBatteryPrompt, modifier = Modifier.size(36.dp)) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Dismiss battery hint",
                                tint = palette.muted,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }
        }

        // Bottom stack: re-center pill + glass HUD card.
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(14.dp),
            horizontalAlignment = Alignment.End
        ) {
            Surface(
                shape = RoundedCornerShape(28.dp),
                color = if (autoFollow) palette.accent else palette.surface.copy(alpha = 0.92f),
                border = BorderStroke(1.dp, palette.accent.copy(alpha = 0.4f)),
                shadowElevation = 8.dp,
                modifier = Modifier
                    .clip(RoundedCornerShape(28.dp))
                    .clickable {
                        autoFollow = true
                        uiState.currentLocation?.let { loc ->
                            val targetZoom = if ((map?.cameraPosition?.zoom ?: 16.0) < 16.5) 17.5
                            else (map?.cameraPosition?.zoom ?: 17.5)
                            map?.animateCamera(
                                CameraUpdateFactory.newLatLngZoom(LatLng(loc.latitude, loc.longitude), targetZoom),
                                450
                            )
                        }
                    }
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = if (autoFollow) 14.dp else 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MyLocation,
                        contentDescription = "Center on my location",
                        tint = if (autoFollow) palette.onAccent else palette.accent,
                        modifier = Modifier.size(22.dp)
                    )
                    if (!autoFollow) {
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Re-center",
                            color = palette.text,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            if (inspectedRun != null) {
                InspectedRunCard(
                    run = inspectedRun,
                    onClose = onClearInspectedRun,
                    onOpenTotals = onOpenTotalsWindow
                )
            } else {
                LiveRunHudCard(
                    uiState = uiState,
                    settings = settings,
                    hasLocationPermission = hasLocationPermission,
                    onRequestPermission = onRequestPermission,
                    onStartRun = attemptStartRun,
                    onPauseRun = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        onPauseRun()
                    },
                    onResumeRun = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        onResumeRun()
                    },
                    onLap = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        onLap()
                    },
                    onRequestFinish = { showFinishDialog = true },
                    onResetRun = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        onResetRun()
                    },
                    onOpenOptions = { showOptionsSheet = true },
                    onUpdateSettings = onUpdateSettings
                )
            }
        }

        // Countdown overlay.
        countdown?.let { value ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(palette.bg.copy(alpha = 0.72f)),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = "GET READY",
                        color = palette.accent,
                        style = MaterialTheme.typography.titleMedium,
                        letterSpacing = 4.sp
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = if (value == 0) "GO" else value.toString(),
                        color = if (value == 0) palette.mint else palette.accent,
                        fontSize = 128.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.ExtraBold
                    )
                }
            }
        }
    }

    if (showWeakGpsStartDialog) {
        val accText = uiState.currentAccuracyMeters?.let { "±${it.toInt()} m" } ?: "no GPS fix yet"
        AlertDialog(
            onDismissRequest = { showWeakGpsStartDialog = false },
            containerColor = palette.surface,
            titleContentColor = palette.text,
            textContentColor = palette.muted,
            title = { Text("GPS Signal Still Weak") },
            text = {
                Text("Current accuracy is $accText. Waiting for ±12 m or better gives more accurate distance and Start placement.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        showWeakGpsStartDialog = false
                        if (settings.countdownEnabled) {
                            countdown = 3
                        } else {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            onStartRun()
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = palette.accent,
                        contentColor = palette.onAccent
                    )
                ) {
                    Text("Start Anyway")
                }
            },
            dismissButton = {
                TextButton(onClick = { showWeakGpsStartDialog = false }) {
                    Text("Wait for Lock", color = palette.accent)
                }
            }
        )
    }

    if (showFinishDialog) {
        val isShortRun = uiState.totalDistanceMeters < 50.0 || uiState.totalElapsedMs < 30_000L
        AlertDialog(
            onDismissRequest = { showFinishDialog = false },
            containerColor = palette.surface,
            titleContentColor = palette.text,
            textContentColor = palette.muted,
            title = { Text("Finish Run?") },
            text = {
                Text(
                    "Total: ${GeoMath.formatDistanceKm(uiState.totalDistanceMeters)} km • " +
                        "${GeoMath.formatDuration(uiState.totalElapsedMs)} • " +
                        "${uiState.currentLapNumber} lap(s)."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showFinishDialog = false
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        onStopRun()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = palette.mint,
                        contentColor = palette.onAccent
                    )
                ) {
                    Text("Finish & Save")
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (isShortRun) {
                        TextButton(
                            onClick = {
                                showFinishDialog = false
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                onResetRun()
                            }
                        ) {
                            Text("Discard", color = palette.danger)
                        }
                    }
                    TextButton(onClick = { showFinishDialog = false }) {
                        Text("Resume", color = palette.accent)
                    }
                }
            }
        )
    }

    if (showOptionsSheet) {
        RunOptionsSheet(
            settings = settings,
            onUpdateSettings = onUpdateSettings,
            onOpenSettings = {
                showOptionsSheet = false
                onOpenSettings()
            },
            onDismiss = { showOptionsSheet = false }
        )
    }
}

private val TabularStyle = TextStyle(fontFeatureSettings = "tnum")

private fun withAlpha(colorInt: Int, alpha: Float): Int {
    val a = (alpha.coerceIn(0f, 1f) * 255).toInt()
    return (a shl 24) or (colorInt and 0x00FFFFFF)
}

private fun circlePoints(lat: Double, lon: Double, radiusMeters: Double, segments: Int = 48): List<LatLng> {
    return (0..segments).map { i ->
        val angle = 2.0 * PI * i / segments
        val (la, lo) = GeoMath.localMetersToLatLon(
            cos(angle) * radiusMeters,
            sin(angle) * radiusMeters,
            lat,
            lon
        )
        LatLng(la, lo)
    }
}

@Composable
private fun GpsAccuracyChip(
    accuracyMeters: Float?,
    satellitesUsed: Int?,
    hasGpsLock: Boolean,
    hasPermission: Boolean,
    onRequestPermission: () -> Unit
) {
    val palette = LocalWoodyEdition.current
    val satSuffix = if (satellitesUsed != null && satellitesUsed > 0) " • $satellitesUsed sats" else ""
    val (accentColor, label, icon) = when {
        !hasPermission -> Triple(palette.danger, "Enable GPS", Icons.Rounded.GpsNotFixed)
        accuracyMeters == null -> Triple(palette.warning, "Searching GPS...", Icons.Rounded.GpsNotFixed)
        hasGpsLock && accuracyMeters <= 12f -> Triple(
            palette.mint,
            "GPS ±${accuracyMeters.toInt()}m$satSuffix",
            Icons.Rounded.GpsFixed
        )
        accuracyMeters <= 25f -> Triple(
            palette.warning,
            "GPS ±${accuracyMeters.toInt()}m$satSuffix",
            Icons.Rounded.GpsFixed
        )
        else -> Triple(
            palette.danger,
            "Weak ±${accuracyMeters.toInt()}m$satSuffix",
            Icons.Rounded.GpsNotFixed
        )
    }

    Surface(
        shape = RoundedCornerShape(24.dp),
        color = palette.surface.copy(alpha = 0.9f),
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.6f)),
        shadowElevation = 6.dp,
        modifier = Modifier
            .clip(RoundedCornerShape(24.dp))
            .clickable(enabled = !hasPermission, onClick = onRequestPermission)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = accentColor,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = label,
                color = palette.text,
                style = MaterialTheme.typography.labelLarge.merge(TabularStyle),
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
private fun LiveRunHudCard(
    uiState: RunUiState,
    settings: AppSettings,
    hasLocationPermission: Boolean,
    onRequestPermission: () -> Unit,
    onStartRun: () -> Unit,
    onPauseRun: () -> Unit,
    onResumeRun: () -> Unit,
    onLap: () -> Unit,
    onRequestFinish: () -> Unit,
    onResetRun: () -> Unit,
    onOpenOptions: () -> Unit,
    onUpdateSettings: (AppSettings) -> Unit
) {
    val palette = LocalWoodyEdition.current
    val isRunning = uiState.status == RunStatus.RECORDING || uiState.status == RunStatus.PAUSED
    val activePace = when (uiState.status) {
        RunStatus.FINISHED -> uiState.totalAveragePaceSecondsPerKm
        RunStatus.RECORDING -> uiState.rollingPaceSecondsPerKm ?: uiState.totalAveragePaceSecondsPerKm
        else -> uiState.totalAveragePaceSecondsPerKm
    }
    val speedKmh = uiState.rollingSpeedMps?.let { it * 3.6f }
    val calories = RunAnalytics.estimateCalories(uiState.totalDistanceMeters, settings.weightKg)
    val goal = uiState.goal
    val goalProgress = goal?.progress(uiState.totalDistanceMeters, uiState.totalElapsedMs)

    Surface(
        shape = RoundedCornerShape(28.dp),
        color = palette.surface.copy(alpha = 0.88f),
        border = BorderStroke(1.dp, palette.accent.copy(alpha = 0.28f)),
        shadowElevation = 14.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val badgeText = when {
                    uiState.status == RunStatus.IDLE -> "READY TO RUN"
                    uiState.status == RunStatus.RECORDING && settings.lapsEnabled ->
                        "REC • LAP ${uiState.currentLapNumber}"
                    uiState.status == RunStatus.RECORDING -> "RECORDING"
                    uiState.status == RunStatus.PAUSED && uiState.autoPaused -> "AUTO-PAUSED"
                    uiState.status == RunStatus.PAUSED -> "PAUSED"
                    else -> "RUN FINISHED"
                }
                val badgeColor = when {
                    uiState.status == RunStatus.IDLE -> palette.accent
                    uiState.status == RunStatus.RECORDING -> palette.mint
                    uiState.status == RunStatus.PAUSED -> palette.warning
                    else -> palette.accent2
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(badgeColor.copy(alpha = 0.14f))
                            .border(1.dp, badgeColor.copy(alpha = 0.4f), RoundedCornerShape(8.dp))
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = badgeText,
                            color = badgeColor,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    if (uiState.status == RunStatus.RECORDING && uiState.rollingPaceSecondsPerKm != null) {
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "NOW ${GeoMath.formatPace(uiState.rollingPaceSecondsPerKm)}",
                            style = MaterialTheme.typography.labelMedium.merge(TabularStyle),
                            color = palette.accent,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
                IconButton(onClick = onOpenOptions, modifier = Modifier.size(40.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.Tune,
                        contentDescription = "Run options",
                        tint = palette.accent
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Primary metrics (total run values — no lap button here anymore).
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                HudStatColumn(
                    label = "TIME",
                    value = GeoMath.formatDuration(uiState.totalElapsedMs),
                    accent = palette.text,
                    modifier = Modifier.weight(1f)
                )
                HudStatColumn(
                    label = if (uiState.status == RunStatus.RECORDING) "PACE" else "AVG PACE",
                    value = GeoMath.formatPace(activePace),
                    unit = "/km",
                    accent = palette.accent,
                    modifier = Modifier.weight(1f)
                )
                HudStatColumn(
                    label = "DISTANCE",
                    value = GeoMath.formatDistanceKm(uiState.totalDistanceMeters),
                    unit = "km",
                    accent = palette.text,
                    modifier = Modifier.weight(1f)
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Scrollable metrics + in-panel options strip.
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                MetricTile(
                    label = "SPEED",
                    value = speedKmh?.let { String.format(Locale.US, "%.1f", it) } ?: "--",
                    unit = "km/h"
                )
                MetricTile(
                    label = "ELEV",
                    value = GeoMath.formatElevationMeters(uiState.totalElevationGainMeters)
                )
                MetricTile(
                    label = "KCAL",
                    value = calories.toInt().toString(),
                    unit = "kcal"
                )
                if (goal != null) {
                    MetricTile(
                        label = goal.label().uppercase(Locale.US),
                        value = "${((goalProgress ?: 0f) * 100).toInt()}%",
                        highlight = uiState.goalReached
                    )
                }
                if (settings.lapsEnabled && isRunning) {
                    MetricTile(
                        label = "LAP ${uiState.currentLapNumber}",
                        value = GeoMath.formatDistanceKm(uiState.lapDistanceMeters),
                        unit = "km • TAP",
                        onClick = onLap
                    )
                }
                OptionPill(
                    text = if (settings.lapsEnabled) "LAPS ON" else "LAPS OFF",
                    selected = settings.lapsEnabled,
                    onClick = { onUpdateSettings(settings.copy(lapsEnabled = !settings.lapsEnabled)) }
                )
                OptionPill(
                    text = "MORE OPTIONS",
                    selected = false,
                    onClick = onOpenOptions
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Primary action buttons (Start / Pause / Resume / Finish).
            when {
                !hasLocationPermission -> {
                    Button(
                        onClick = onRequestPermission,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = palette.accent,
                            contentColor = palette.onAccent
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(56.dp)
                    ) {
                        Text("Grant GPS Location Permission", fontWeight = FontWeight.Bold)
                    }
                }
                uiState.status == RunStatus.IDLE -> {
                    Button(
                        onClick = onStartRun,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = palette.accent,
                            contentColor = palette.onAccent
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(56.dp)
                    ) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Start Run", fontSize = 17.sp, fontWeight = FontWeight.Bold)
                    }
                }
                uiState.status == RunStatus.RECORDING -> {
                    Button(
                        onClick = onPauseRun,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = palette.warning,
                            contentColor = palette.onAccent
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(56.dp)
                    ) {
                        Icon(Icons.Rounded.Pause, contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Pause", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    }
                }
                uiState.status == RunStatus.PAUSED -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = onResumeRun,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = palette.mint,
                                contentColor = palette.onAccent
                            ),
                            contentPadding = PaddingValues(horizontal = 10.dp),
                            modifier = Modifier
                                .weight(1.3f)
                                .height(56.dp)
                        ) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(20.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Resume", fontWeight = FontWeight.Bold)
                        }
                        Button(
                            onClick = onRequestFinish,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = palette.danger,
                                contentColor = Color.White
                            ),
                            contentPadding = PaddingValues(horizontal = 10.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(56.dp)
                        ) {
                            Icon(Icons.Rounded.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Finish", fontWeight = FontWeight.Bold)
                        }
                    }
                }
                uiState.status == RunStatus.FINISHED -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = onResetRun,
                            border = BorderStroke(1.dp, palette.border),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = palette.text),
                            modifier = Modifier
                                .weight(1f)
                                .height(56.dp)
                        ) {
                            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Clear", fontWeight = FontWeight.Bold)
                        }
                        Button(
                            onClick = onStartRun,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = palette.accent,
                                contentColor = palette.onAccent
                            ),
                            modifier = Modifier
                                .weight(1.4f)
                                .height(56.dp)
                        ) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(20.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("New Run", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MetricTile(
    label: String,
    value: String,
    unit: String? = null,
    highlight: Boolean = false,
    onClick: (() -> Unit)? = null
) {
    val palette = LocalWoodyEdition.current
    val borderColor = if (highlight) palette.mint else palette.border
    val valueColor = if (highlight) palette.mint else palette.accent
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = palette.bg.copy(alpha = 0.55f),
        border = BorderStroke(1.dp, borderColor.copy(alpha = 0.7f)),
        modifier = Modifier
            .widthIn(min = 92.dp)
            .clip(RoundedCornerShape(14.dp))
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Text(
                text = label,
                color = palette.muted,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1
            )
            Spacer(modifier = Modifier.height(2.dp))
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    text = value,
                    color = valueColor,
                    fontSize = 17.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    style = TabularStyle
                )
                if (unit != null) {
                    Spacer(modifier = Modifier.width(3.dp))
                    Text(
                        text = unit,
                        color = palette.muted,
                        fontSize = 9.sp,
                        modifier = Modifier.padding(bottom = 2.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun OptionPill(
    text: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val palette = LocalWoodyEdition.current
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (selected) palette.accent.copy(alpha = 0.16f) else palette.bg.copy(alpha = 0.55f),
        border = BorderStroke(1.dp, if (selected) palette.accent else palette.border),
        modifier = Modifier
            .heightIn(min = 52.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = text,
                color = if (selected) palette.accent else palette.text,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun InspectedRunCard(
    run: SavedRun,
    onClose: () -> Unit,
    onOpenTotals: () -> Unit
) {
    val palette = LocalWoodyEdition.current
    Surface(
        shape = RoundedCornerShape(28.dp),
        color = palette.surface.copy(alpha = 0.9f),
        border = BorderStroke(1.dp, palette.accent.copy(alpha = 0.28f)),
        shadowElevation = 14.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "SAVED ROUTE",
                        style = MaterialTheme.typography.labelMedium,
                        color = palette.accent,
                        fontWeight = FontWeight.Bold
                    )
                    if (run.goalReached) {
                        Text(
                            text = "★ ${run.goal?.label() ?: "Goal"} completed",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.mint
                        )
                    }
                }
                IconButton(onClick = onClose, modifier = Modifier.size(48.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Close preview",
                        tint = palette.text
                    )
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(end = 8.dp)
            ) {
                HudStatColumn(
                    label = "TOTAL TIME",
                    value = GeoMath.formatDuration(run.totalDurationMs),
                    modifier = Modifier.weight(1f)
                )
                HudStatColumn(
                    label = "AVG PACE",
                    value = GeoMath.formatPace(run.averagePaceSecondsPerKm),
                    unit = "/km",
                    accent = palette.accent,
                    modifier = Modifier.weight(1f)
                )
                HudStatColumn(
                    label = "DISTANCE",
                    value = GeoMath.formatDistanceKm(run.totalDistanceMeters),
                    unit = "km",
                    modifier = Modifier.weight(1f)
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
            OutlinedButton(
                onClick = onOpenTotals,
                border = BorderStroke(1.dp, palette.accent.copy(alpha = 0.5f)),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = palette.accent),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(end = 8.dp)
                    .height(48.dp)
            ) {
                Text("View splits & activity", fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun HudStatColumn(
    label: String,
    value: String,
    unit: String? = null,
    accent: Color? = null,
    modifier: Modifier = Modifier
) {
    val palette = LocalWoodyEdition.current
    val valueColor = accent ?: palette.text
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = palette.muted,
            fontWeight = FontWeight.SemiBold
        )
        Spacer(modifier = Modifier.height(2.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                text = value,
                fontSize = 25.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.ExtraBold,
                color = valueColor,
                style = TabularStyle
            )
            if (unit != null) {
                Spacer(modifier = Modifier.width(2.dp))
                Text(
                    text = unit,
                    fontSize = 11.sp,
                    color = palette.muted,
                    modifier = Modifier.padding(bottom = 3.dp)
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RunOptionsSheet(
    settings: AppSettings,
    onUpdateSettings: (AppSettings) -> Unit,
    onOpenSettings: () -> Unit,
    onDismiss: () -> Unit
) {
    val palette = LocalWoodyEdition.current
    val sheetSwitchColors = SwitchDefaults.colors(
        checkedThumbColor = palette.onAccent,
        checkedTrackColor = palette.accent,
        uncheckedThumbColor = palette.muted,
        uncheckedTrackColor = palette.surfaceAlt,
        uncheckedBorderColor = palette.border
    )
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = palette.surface,
        contentColor = palette.text,
        dragHandle = { BottomSheetDefaults.DragHandle(color = palette.muted) }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = "RUN OPTIONS",
                style = MaterialTheme.typography.titleLarge,
                color = palette.accent,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "Quick controls for the current session. Changes apply immediately.",
                style = MaterialTheme.typography.bodySmall,
                color = palette.muted
            )
            Spacer(modifier = Modifier.height(6.dp))

            SettingsToggleRow("Laps enabled", "Manual lap button and lap splits", settings.lapsEnabled, sheetSwitchColors) {
                onUpdateSettings(settings.copy(lapsEnabled = it))
            }
            SettingsToggleRow("Auto-pause", "Pause automatically when stationary for 8 s", settings.autoPauseEnabled, sheetSwitchColors) {
                onUpdateSettings(settings.copy(autoPauseEnabled = it))
            }
            SettingsToggleRow("Audio cues", "Spoken lap splits, goal and finish", settings.audioCuesEnabled, sheetSwitchColors) {
                onUpdateSettings(settings.copy(audioCuesEnabled = it))
            }
            SettingsToggleRow("Start countdown", "3-2-1-GO before every run", settings.countdownEnabled, sheetSwitchColors) {
                onUpdateSettings(settings.copy(countdownEnabled = it))
            }
            SettingsToggleRow("Keep screen on", "Prevent display sleep while the app is open", settings.keepScreenOn, sheetSwitchColors) {
                onUpdateSettings(settings.copy(keepScreenOn = it))
            }

            Spacer(modifier = Modifier.height(8.dp))
            Text("AUTO-LAP", style = MaterialTheme.typography.labelMedium, color = palette.muted)
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val options = listOf<Pair<String, Double?>>(
                    "OFF" to null, "1 KM" to 1000.0, "2 KM" to 2000.0, "5 KM" to 5000.0
                )
                options.forEach { (label, meters) ->
                    OptionPill(
                        text = label,
                        selected = settings.autoLapMeters == meters,
                        onClick = { onUpdateSettings(settings.copy(autoLapMeters = meters)) }
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
            Text("GOAL FOR NEXT RUN", style = MaterialTheme.typography.labelMedium, color = palette.muted)
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OptionPill(
                    text = "NONE",
                    selected = settings.goalType == GoalType.NONE,
                    onClick = { onUpdateSettings(settings.copy(goalType = GoalType.NONE)) }
                )
                OptionPill(
                    text = "5 KM",
                    selected = settings.goalType == GoalType.DISTANCE && settings.goalDistanceKm == 5.0,
                    onClick = { onUpdateSettings(settings.copy(goalType = GoalType.DISTANCE, goalDistanceKm = 5.0)) }
                )
                OptionPill(
                    text = "10 KM",
                    selected = settings.goalType == GoalType.DISTANCE && settings.goalDistanceKm == 10.0,
                    onClick = { onUpdateSettings(settings.copy(goalType = GoalType.DISTANCE, goalDistanceKm = 10.0)) }
                )
                OptionPill(
                    text = "30 MIN",
                    selected = settings.goalType == GoalType.DURATION && settings.goalDurationMinutes == 30,
                    onClick = { onUpdateSettings(settings.copy(goalType = GoalType.DURATION, goalDurationMinutes = 30)) }
                )
                OptionPill(
                    text = "60 MIN",
                    selected = settings.goalType == GoalType.DURATION && settings.goalDurationMinutes == 60,
                    onClick = { onUpdateSettings(settings.copy(goalType = GoalType.DURATION, goalDurationMinutes = 60)) }
                )
            }

            Spacer(modifier = Modifier.height(10.dp))
            OutlinedButton(
                onClick = onOpenSettings,
                border = BorderStroke(1.dp, palette.accent.copy(alpha = 0.5f)),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = palette.accent),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
            ) {
                Text("Theme, map style & full settings →", fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
fun SettingsToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    colors: androidx.compose.material3.SwitchColors,
    onCheckedChange: (Boolean) -> Unit
) {
    val palette = LocalWoodyEdition.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 4.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, color = palette.text, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
            Text(text = subtitle, color = palette.muted, style = MaterialTheme.typography.bodySmall)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange, colors = colors)
    }
}
