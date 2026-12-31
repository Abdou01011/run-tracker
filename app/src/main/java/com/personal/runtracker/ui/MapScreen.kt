package com.personal.runtracker.ui

import android.annotation.SuppressLint
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.drawable.Drawable
import android.view.MotionEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material.icons.outlined.WbSunny
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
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
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.personal.runtracker.model.RunStatus
import com.personal.runtracker.model.RunUiState
import com.personal.runtracker.model.SavedRun
import com.personal.runtracker.model.TrackPoint
import com.personal.runtracker.tracking.GeoMath
import com.personal.runtracker.ui.theme.AmberWarn
import com.personal.runtracker.ui.theme.CoralOrange
import com.personal.runtracker.ui.theme.CrimsonRed
import com.personal.runtracker.ui.theme.DeepNavy
import com.personal.runtracker.ui.theme.ElectricBlue
import com.personal.runtracker.ui.theme.EmeraldGreen
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polygon
import org.osmdroid.views.overlay.Polyline

@SuppressLint("ClickableViewAccessibility")
@Composable
fun MapScreen(
    uiState: RunUiState,
    inspectedRun: SavedRun?,
    isMapActive: Boolean,
    hasLocationPermission: Boolean,
    showBatteryPrompt: Boolean,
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
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val haptics = LocalHapticFeedback.current
    val view = LocalView.current

    var autoFollow by rememberSaveable { mutableStateOf(true) }
    var hasCenteredInitially by rememberSaveable { mutableStateOf(false) }
    var keepScreenOn by rememberSaveable { mutableStateOf(false) }
    var showFinishDialog by remember { mutableStateOf(false) }
    var showWeakGpsStartDialog by remember { mutableStateOf(false) }

    DisposableEffect(view, keepScreenOn) {
        view.keepScreenOn = keepScreenOn
        onDispose {
            view.keepScreenOn = false
        }
    }

    val mapView = remember {
        MapView(context).apply {
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(true)
            zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
            isTilesScaledToDpi = true
            minZoomLevel = 3.0
            maxZoomLevel = 20.0
            controller.setZoom(17.0)
            // Subtle desaturation so alternating route colors and split pins pop in daylight
            val matrix = ColorMatrix().apply { setSaturation(0.4f) }
            overlayManager.tilesOverlay.setColorFilter(ColorMatrixColorFilter(matrix))
        }
    }

    val dotIcon = remember { MapMarkerIcons.createCurrentLocationDrawable(context) }
    val chevronIcon = remember { MapMarkerIcons.createHeadingChevronDrawable(context) }
    val lapIconCache = remember { mutableMapOf<Int, Drawable>() }

    val routeOverlays = remember { mutableListOf<Polyline>() }
    val lapPinOverlays = remember { mutableListOf<Marker>() }

    val accuracyCircle = remember {
        Polygon(mapView).apply {
            fillPaint.color = android.graphics.Color.argb(38, 37, 99, 235)
            outlinePaint.color = android.graphics.Color.argb(120, 37, 99, 235)
            outlinePaint.strokeWidth = 2.5f
        }
    }

    val currentMarker = remember {
        Marker(mapView).apply {
            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
            icon = dotIcon
            infoWindow = null
        }
    }

    val startMarker = remember {
        Marker(mapView).apply {
            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
            icon = MapMarkerIcons.createEndpointPinDrawable(context, isStart = true)
            title = "Start"
        }
    }

    val finishMarker = remember {
        Marker(mapView).apply {
            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
            icon = MapMarkerIcons.createEndpointPinDrawable(context, isStart = false)
            title = "Finish"
        }
    }

    // Pause/resume MapView based on both Activity lifecycle and active tab visibility (no onDetach on tab switch)
    DisposableEffect(lifecycleOwner, mapView, isMapActive) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> if (isMapActive) mapView.onResume()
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
        mapView.setOnTouchListener { _, event ->
            if (event.actionMasked == MotionEvent.ACTION_MOVE ||
                event.actionMasked == MotionEvent.ACTION_POINTER_DOWN
            ) {
                autoFollow = false
            }
            false
        }
        onDispose {
            mapView.setOnTouchListener(null)
            mapView.onDetach()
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

    // Rebuild route segments, lap split pins, and Start/Finish pins only when geometry/status changes
    LaunchedEffect(displayedPoints, displayedStart, displayedFinish, uiState.status, inspectedRun?.id) {
        routeOverlays.forEach { mapView.overlays.remove(it) }
        routeOverlays.clear()
        lapPinOverlays.forEach { mapView.overlays.remove(it) }
        lapPinOverlays.clear()
        mapView.overlays.remove(accuracyCircle)
        mapView.overlays.remove(currentMarker)
        mapView.overlays.remove(startMarker)
        mapView.overlays.remove(finishMarker)

        // Group consecutive points by (segmentIndex, lapNumber) so Pause->Resume leaves a gap
        // and each lap alternates cleanly between Coral Orange and Electric Blue.
        data class RouteRunSegment(val lapNumber: Int, val points: MutableList<GeoPoint>)

        val segments = mutableListOf<RouteRunSegment>()
        val lapBoundaries = mutableListOf<Pair<Int, GeoPoint>>() // (completedLapNumber, boundaryGeoPoint)
        var prevKey: Pair<Int, Int>? = null
        var prevLapNumber: Int? = null
        var prevPoint: TrackPoint? = null

        for (pt in displayedPoints) {
            val geo = GeoPoint(pt.latitude, pt.longitude)
            val key = pt.segmentIndex to pt.lapNumber
            if (key != prevKey) {
                segments.add(RouteRunSegment(pt.lapNumber, mutableListOf(geo)))
                if (prevLapNumber != null && pt.lapNumber > prevLapNumber && prevPoint != null) {
                    lapBoundaries.add(prevLapNumber to GeoPoint(prevPoint.latitude, prevPoint.longitude))
                }
                prevKey = key
            } else {
                segments.last().points.add(geo)
            }
            prevLapNumber = pt.lapNumber
            prevPoint = pt
        }

        val casingPolylines = mutableListOf<Polyline>()
        val fillPolylines = mutableListOf<Polyline>()

        for (seg in segments) {
            if (seg.points.size < 2) continue
            val casing = Polyline(mapView).apply {
                outlinePaint.color = android.graphics.Color.parseColor("#0F172A")
                outlinePaint.strokeWidth = 20f
                outlinePaint.strokeCap = Paint.Cap.ROUND
                outlinePaint.strokeJoin = Paint.Join.ROUND
                setPoints(seg.points)
            }
            val fillColor = if (seg.lapNumber % 2 == 1) "#FF4D00" else "#2563EB"
            val fill = Polyline(mapView).apply {
                outlinePaint.color = android.graphics.Color.parseColor(fillColor)
                outlinePaint.strokeWidth = 12f
                outlinePaint.strokeCap = Paint.Cap.ROUND
                outlinePaint.strokeJoin = Paint.Join.ROUND
                setPoints(seg.points)
            }
            casingPolylines.add(casing)
            fillPolylines.add(fill)
        }

        routeOverlays.addAll(casingPolylines)
        routeOverlays.addAll(fillPolylines)
        mapView.overlays.addAll(casingPolylines)
        mapView.overlays.addAll(fillPolylines)

        for ((lapNum, boundaryGeo) in lapBoundaries) {
            val pin = Marker(mapView).apply {
                position = boundaryGeo
                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                icon = lapIconCache.getOrPut(lapNum) {
                    MapMarkerIcons.createLapPinDrawable(context, lapNum)
                }
                title = "End of Lap $lapNum"
            }
            lapPinOverlays.add(pin)
            mapView.overlays.add(pin)
        }

        if (inspectedRun == null) {
            uiState.currentLocation?.let {
                mapView.overlays.add(accuracyCircle)
                mapView.overlays.add(currentMarker)
            }
        }

        val isLoopOverlap = displayedStart != null && displayedFinish != null &&
            GeoMath.distanceMeters(
                displayedStart.latitude,
                displayedStart.longitude,
                displayedFinish.latitude,
                displayedFinish.longitude
            ) < 15.0

        displayedStart?.let { st ->
            startMarker.position = GeoPoint(st.latitude, st.longitude)
            if (isLoopOverlap) {
                startMarker.setAnchor(Marker.ANCHOR_RIGHT, Marker.ANCHOR_BOTTOM)
            } else {
                startMarker.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
            }
            mapView.overlays.add(startMarker)
        }

        displayedFinish?.let { fn ->
            finishMarker.position = GeoPoint(fn.latitude, fn.longitude)
            if (isLoopOverlap) {
                finishMarker.setAnchor(Marker.ANCHOR_LEFT, Marker.ANCHOR_BOTTOM)
            } else {
                finishMarker.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
            }
            mapView.overlays.add(finishMarker)
        }

        mapView.invalidate()
    }

    // Update current location dot / heading chevron and accuracy halo independently of 500ms clock ticks
    LaunchedEffect(uiState.currentLocation, uiState.currentAccuracyMeters, inspectedRun?.id) {
        val loc = uiState.currentLocation ?: return@LaunchedEffect
        if (inspectedRun != null) {
            // Saved-route preview should not be cluttered by the live location marker.
            mapView.overlays.remove(accuracyCircle)
            mapView.overlays.remove(currentMarker)
            mapView.invalidate()
            return@LaunchedEffect
        }
        val curGeo = GeoPoint(loc.latitude, loc.longitude)
        val radius = loc.accuracyMeters.coerceIn(3f, 80f).toDouble()
        accuracyCircle.points = Polygon.pointsAsCircle(curGeo, radius)

        currentMarker.position = curGeo
        val showHeading = (loc.speedMps ?: 0f) > 0.8f && loc.bearingDeg != null
        if (showHeading) {
            currentMarker.icon = chevronIcon
            currentMarker.rotation = loc.bearingDeg!!
        } else {
            currentMarker.icon = dotIcon
            currentMarker.rotation = 0f
        }

        if (!mapView.overlays.contains(accuracyCircle)) {
            mapView.overlays.add(accuracyCircle)
        }
        if (!mapView.overlays.contains(currentMarker)) {
            mapView.overlays.add(currentMarker)
        }
        mapView.invalidate()
    }

    // Fit bounds when opening a saved run for inspection
    LaunchedEffect(inspectedRun?.id) {
        if (inspectedRun != null && inspectedRun.routePoints.isNotEmpty()) {
            autoFollow = false
            val geoPoints = inspectedRun.routePoints.map { GeoPoint(it.latitude, it.longitude) }
            if (geoPoints.size == 1) {
                mapView.controller.animateTo(geoPoints.first(), 17.0, 450L)
            } else {
                val box = BoundingBox.fromGeoPoints(geoPoints)
                mapView.post {
                    runCatching { mapView.zoomToBoundingBox(box, true, 120) }
                }
            }
        }
    }

    // Keep camera centered while autoFollow is active
    LaunchedEffect(uiState.currentLocation, autoFollow, inspectedRun) {
        val loc = uiState.currentLocation ?: return@LaunchedEffect
        if (inspectedRun != null) return@LaunchedEffect
        val geo = GeoPoint(loc.latitude, loc.longitude)
        if (!hasCenteredInitially) {
            hasCenteredInitially = true
            mapView.controller.setZoom(17.5)
            mapView.controller.setCenter(geo)
        } else if (autoFollow) {
            mapView.controller.animateTo(geo)
        }
    }

    val attemptStartRun = {
        val acc = uiState.currentAccuracyMeters
        if (acc == null || acc > 12f) {
            showWeakGpsStartDialog = true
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

        // Top Bar: GPS accuracy/satellites chip + Keep-Screen-On toggle + Totals pill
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
                        color = if (keepScreenOn) AmberWarn else Color.White.copy(alpha = 0.92f),
                        shadowElevation = 4.dp
                    ) {
                        IconButton(
                            onClick = { keepScreenOn = !keepScreenOn },
                            modifier = Modifier.size(40.dp)
                        ) {
                            Icon(
                                imageVector = if (keepScreenOn) Icons.Rounded.WbSunny else Icons.Outlined.WbSunny,
                                contentDescription = if (keepScreenOn) "Allow screen sleep" else "Keep screen on",
                                tint = if (keepScreenOn) Color.White else DeepNavy,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(24.dp),
                        color = DeepNavy.copy(alpha = 0.92f),
                        shadowElevation = 6.dp,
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
                                contentDescription = "Totals and Laps",
                                tint = Color.White,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            val lapCount = uiState.completedLaps.size
                            val label = if (uiState.status == RunStatus.IDLE && lapCount == 0) {
                                "Totals"
                            } else {
                                "Totals (${GeoMath.formatDistanceKm(uiState.totalDistanceMeters)} km • $lapCount)"
                            }
                            Text(
                                text = label,
                                color = Color.White,
                                style = MaterialTheme.typography.labelLarge.merge(
                                    TextStyle(fontFeatureSettings = "tnum")
                                ),
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }

            if (showBatteryPrompt) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = DeepNavy.copy(alpha = 0.9f),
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
                            tint = AmberWarn,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Allow unrestricted battery for reliable screen-off GPS.",
                            color = Color.White,
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = onOpenBatterySettings) {
                            Text("Settings", color = AmberWarn, fontWeight = FontWeight.Bold)
                        }
                        IconButton(onClick = onDismissBatteryPrompt, modifier = Modifier.size(36.dp)) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Dismiss battery hint",
                                tint = Color.White.copy(alpha = 0.7f),
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }
        }

        // Bottom Stack: Re-center pill / My Location button + HUD card
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(14.dp),
            horizontalAlignment = Alignment.End
        ) {
            Surface(
                shape = RoundedCornerShape(28.dp),
                color = if (autoFollow) ElectricBlue else Color.White,
                shadowElevation = 6.dp,
                modifier = Modifier
                    .clip(RoundedCornerShape(28.dp))
                    .clickable {
                        autoFollow = true
                        uiState.currentLocation?.let { loc ->
                            val targetZoom = if (mapView.zoomLevelDouble < 16.5) 17.5 else mapView.zoomLevelDouble
                            mapView.controller.animateTo(
                                GeoPoint(loc.latitude, loc.longitude),
                                targetZoom,
                                450L
                            )
                        }
                    }
            ) {
                Row(
                    modifier = Modifier.padding(
                        horizontal = if (autoFollow) 14.dp else 16.dp,
                        vertical = 12.dp
                    ),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MyLocation,
                        contentDescription = "Center on my location",
                        tint = if (autoFollow) Color.White else DeepNavy,
                        modifier = Modifier.size(22.dp)
                    )
                    if (!autoFollow) {
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Re-center",
                            color = DeepNavy,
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
                    onRequestFinish = {
                        showFinishDialog = true
                    },
                    onResetRun = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        onResetRun()
                    },
                    onOpenTotalsWindow = onOpenTotalsWindow
                )
            }
        }
    }

    if (showWeakGpsStartDialog) {
        val accText = uiState.currentAccuracyMeters?.let { "±${it.toInt()} m" } ?: "no GPS fix yet"
        AlertDialog(
            onDismissRequest = { showWeakGpsStartDialog = false },
            title = { Text("GPS Signal Still Weak") },
            text = {
                Text("Current accuracy is $accText. Waiting for ±12 m or better gives more accurate distance and Start placement.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        showWeakGpsStartDialog = false
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        onStartRun()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = CoralOrange)
                ) {
                    Text("Start Anyway")
                }
            },
            dismissButton = {
                TextButton(onClick = { showWeakGpsStartDialog = false }) {
                    Text("Wait for Lock")
                }
            }
        )
    }

    if (showFinishDialog) {
        val isShortRun = uiState.totalDistanceMeters < 50.0 || uiState.totalElapsedMs < 30_000L
        AlertDialog(
            onDismissRequest = { showFinishDialog = false },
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
                    colors = ButtonDefaults.buttonColors(containerColor = EmeraldGreen)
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
                            Text("Discard", color = CrimsonRed)
                        }
                    }
                    TextButton(onClick = { showFinishDialog = false }) {
                        Text("Resume")
                    }
                }
            }
        )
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
    val satSuffix = if (satellitesUsed != null && satellitesUsed > 0) " • $satellitesUsed sats" else ""
    val (bgColor, label, icon) = when {
        !hasPermission -> Triple(CrimsonRed, "Enable GPS", Icons.Rounded.GpsNotFixed)
        accuracyMeters == null -> Triple(AmberWarn, "Searching GPS...", Icons.Rounded.GpsNotFixed)
        hasGpsLock && accuracyMeters <= 12f -> Triple(
            EmeraldGreen,
            "GPS ±${accuracyMeters.toInt()}m$satSuffix",
            Icons.Rounded.GpsFixed
        )
        accuracyMeters <= 25f -> Triple(
            AmberWarn,
            "GPS ±${accuracyMeters.toInt()}m$satSuffix",
            Icons.Rounded.GpsFixed
        )
        else -> Triple(
            CrimsonRed,
            "Weak ±${accuracyMeters.toInt()}m$satSuffix",
            Icons.Rounded.GpsNotFixed
        )
    }

    Surface(
        shape = RoundedCornerShape(24.dp),
        color = bgColor.copy(alpha = 0.94f),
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
                tint = Color.White,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = label,
                color = Color.White,
                style = MaterialTheme.typography.labelLarge.merge(
                    TextStyle(fontFeatureSettings = "tnum")
                ),
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
private fun LiveRunHudCard(
    uiState: RunUiState,
    hasLocationPermission: Boolean,
    onRequestPermission: () -> Unit,
    onStartRun: () -> Unit,
    onPauseRun: () -> Unit,
    onResumeRun: () -> Unit,
    onLap: () -> Unit,
    onRequestFinish: () -> Unit,
    onResetRun: () -> Unit,
    onOpenTotalsWindow: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = Color.White.copy(alpha = 0.97f),
        shadowElevation = 10.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val badgeText = when (uiState.status) {
                    RunStatus.IDLE -> "READY TO RUN"
                    RunStatus.RECORDING -> "LAP ${uiState.currentLapNumber} • ACTIVE"
                    RunStatus.PAUSED -> "LAP ${uiState.currentLapNumber} • PAUSED"
                    RunStatus.FINISHED -> "RUN FINISHED"
                }
                val badgeColor = when (uiState.status) {
                    RunStatus.IDLE -> ElectricBlue
                    RunStatus.RECORDING -> if (uiState.currentLapNumber % 2 == 1) CoralOrange else ElectricBlue
                    RunStatus.PAUSED -> AmberWarn
                    RunStatus.FINISHED -> DeepNavy
                }

                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(badgeColor.copy(alpha = 0.14f))
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = badgeText,
                        color = badgeColor,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold
                    )
                }

                val rollingPace = uiState.rollingPaceSecondsPerKm
                if (uiState.status == RunStatus.RECORDING && rollingPace != null) {
                    Text(
                        text = "Now ${GeoMath.formatPace(rollingPace)} /km",
                        style = MaterialTheme.typography.labelMedium.merge(
                            TextStyle(fontFeatureSettings = "tnum")
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontWeight = FontWeight.SemiBold
                    )
                } else if (uiState.status == RunStatus.FINISHED) {
                    Text(
                        text = "See Totals & Laps →",
                        style = MaterialTheme.typography.labelMedium,
                        color = CoralOrange,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.clickable(onClick = onOpenTotalsWindow)
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Primary current-lap metrics (reset on every Lap press)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                HudStatColumn(
                    label = if (uiState.status == RunStatus.FINISHED) "TOTAL TIME" else "LAP TIME",
                    value = GeoMath.formatDuration(
                        if (uiState.status == RunStatus.FINISHED) uiState.totalElapsedMs
                        else uiState.lapElapsedMs
                    ),
                    modifier = Modifier.weight(1f)
                )
                HudStatColumn(
                    label = if (uiState.status == RunStatus.FINISHED) "AVG PACE" else "LAP PACE",
                    value = GeoMath.formatPace(
                        if (uiState.status == RunStatus.FINISHED) uiState.totalAveragePaceSecondsPerKm
                        else uiState.currentLapAveragePaceSecondsPerKm
                    ),
                    unit = "/km",
                    modifier = Modifier.weight(1f)
                )
                HudStatColumn(
                    label = if (uiState.status == RunStatus.FINISHED) "TOTAL KM" else "LAP KM",
                    value = GeoMath.formatDistanceKm(
                        if (uiState.status == RunStatus.FINISHED) uiState.totalDistanceMeters
                        else uiState.lapDistanceMeters
                    ),
                    unit = "km",
                    modifier = Modifier.weight(1f)
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Sweat-proof thumb-zone action buttons (>= 56dp height)
            when {
                !hasLocationPermission -> {
                    Button(
                        onClick = onRequestPermission,
                        colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue),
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
                        colors = ButtonDefaults.buttonColors(containerColor = CoralOrange),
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
                    // Finish is intentionally hidden while actively recording (Pause-then-Finish guard)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        FilledTonalButton(
                            onClick = onLap,
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(56.dp)
                        ) {
                            Icon(Icons.Rounded.Flag, contentDescription = null, modifier = Modifier.size(20.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Lap", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                        }
                        Button(
                            onClick = onPauseRun,
                            colors = ButtonDefaults.buttonColors(containerColor = AmberWarn),
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(56.dp)
                        ) {
                            Icon(Icons.Rounded.Pause, contentDescription = null, modifier = Modifier.size(20.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Pause", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
                uiState.status == RunStatus.PAUSED -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilledTonalButton(
                            onClick = onLap,
                            contentPadding = PaddingValues(horizontal = 10.dp),
                            modifier = Modifier
                                .weight(0.9f)
                                .height(56.dp)
                        ) {
                            Icon(Icons.Rounded.Flag, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Lap", fontWeight = FontWeight.Bold)
                        }
                        Button(
                            onClick = onResumeRun,
                            colors = ButtonDefaults.buttonColors(containerColor = EmeraldGreen),
                            contentPadding = PaddingValues(horizontal = 10.dp),
                            modifier = Modifier
                                .weight(1.2f)
                                .height(56.dp)
                        ) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(20.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Resume", fontWeight = FontWeight.Bold)
                        }
                        Button(
                            onClick = onRequestFinish,
                            colors = ButtonDefaults.buttonColors(containerColor = CrimsonRed),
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
                            colors = ButtonDefaults.buttonColors(containerColor = CoralOrange),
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
private fun InspectedRunCard(
    run: SavedRun,
    onClose: () -> Unit,
    onOpenTotals: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = Color.White.copy(alpha = 0.97f),
        shadowElevation = 10.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "SAVED ROUTE PREVIEW",
                    style = MaterialTheme.typography.labelMedium,
                    color = ElectricBlue,
                    fontWeight = FontWeight.Bold
                )
                IconButton(
                    onClick = onClose,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Close preview"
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
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(end = 8.dp)
                    .height(48.dp)
            ) {
                Text("Back to Totals & History", fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun HudStatColumn(
    label: String,
    value: String,
    unit: String? = null,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontWeight = FontWeight.SemiBold
        )
        Spacer(modifier = Modifier.height(2.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                text = value,
                fontSize = 24.sp,
                fontWeight = FontWeight.ExtraBold,
                color = DeepNavy,
                style = TextStyle(fontFeatureSettings = "tnum")
            )
            if (unit != null) {
                Spacer(modifier = Modifier.width(2.dp))
                Text(
                    text = unit,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 3.dp)
                )
            }
        }
    }
}
