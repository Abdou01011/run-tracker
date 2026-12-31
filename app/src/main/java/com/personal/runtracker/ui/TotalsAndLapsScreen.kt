package com.personal.runtracker.ui

import android.content.ClipData
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.personal.runtracker.data.RunHistoryStore
import com.personal.runtracker.model.RunStatus
import com.personal.runtracker.model.RunUiState
import com.personal.runtracker.model.SavedRun
import com.personal.runtracker.settings.AppSettings
import com.personal.runtracker.tracking.GeoMath
import com.personal.runtracker.tracking.KmSplit
import com.personal.runtracker.tracking.RunAnalytics
import com.personal.runtracker.ui.theme.LocalWoodyEdition
import com.personal.runtracker.ui.theme.WoodyEdition
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

private val TabularStyle = TextStyle(fontFeatureSettings = "tnum")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TotalsAndLapsScreen(
    uiState: RunUiState,
    settings: AppSettings,
    onBackToMap: () -> Unit,
    onRecordLap: () -> Unit,
    onInspectRunOnMap: (SavedRun) -> Unit,
    onDeleteRun: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalWoodyEdition.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val dateFmt = remember { SimpleDateFormat("MMM d, yyyy • HH:mm", Locale.getDefault()) }
    var pendingDeleteRun by remember { mutableStateOf<SavedRun?>(null) }

    val stats = remember(uiState.savedRuns) { RunAnalytics.lifetimeStats(uiState.savedRuns) }
    val badges = remember(uiState.savedRuns) { RunAnalytics.badges(uiState.savedRuns) }

    val pacedCompletedLaps = remember(uiState.completedLaps) {
        uiState.completedLaps.filter { it.paceSecondsPerKm != null }
    }
    val fastestLapNumber = remember(pacedCompletedLaps) {
        if (pacedCompletedLaps.size >= 2) {
            pacedCompletedLaps.minByOrNull { it.paceSecondsPerKm!! }?.lapNumber
        } else {
            pacedCompletedLaps.singleOrNull()?.lapNumber
        }
    }
    val slowestLapNumber = remember(pacedCompletedLaps) {
        if (pacedCompletedLaps.size >= 2) {
            pacedCompletedLaps.maxByOrNull { it.paceSecondsPerKm!! }?.lapNumber
        } else {
            null
        }
    }
    val avgCompletedLapPace = remember(pacedCompletedLaps) {
        if (pacedCompletedLaps.isEmpty()) null
        else pacedCompletedLaps.map { it.paceSecondsPerKm!! }.average()
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = palette.bg,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "ACTIVITY",
                        fontWeight = FontWeight.Bold,
                        color = palette.accent,
                        fontFamily = FontFamily.Monospace
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBackToMap) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back to map",
                            tint = palette.text
                        )
                    }
                },
                actions = {
                    if (settings.lapsEnabled &&
                        (uiState.status == RunStatus.RECORDING || uiState.status == RunStatus.PAUSED)
                    ) {
                        FilledTonalButton(
                            onClick = onRecordLap,
                            modifier = Modifier.padding(end = 10.dp),
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = palette.accent.copy(alpha = 0.16f),
                                contentColor = palette.accent
                            )
                        ) {
                            Icon(Icons.Rounded.Flag, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Lap")
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = palette.bg)
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (uiState.status != RunStatus.IDLE || uiState.completedLaps.isNotEmpty()) {
                item { ActiveRunSummaryCard(uiState = uiState, settings = settings) }

                if (uiState.completedLaps.isNotEmpty() || uiState.status == RunStatus.RECORDING || uiState.status == RunStatus.PAUSED) {
                    item {
                        Text(
                            text = "LAPS BREAKDOWN",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = palette.muted
                        )
                    }
                    item { LapTableHeader() }
                    if (uiState.status == RunStatus.RECORDING || uiState.status == RunStatus.PAUSED) {
                        item {
                            LapRowCard(
                                lapNumber = uiState.currentLapNumber,
                                distanceMeters = uiState.lapDistanceMeters,
                                durationMs = uiState.lapElapsedMs,
                                paceSecondsPerKm = uiState.currentLapAveragePaceSecondsPerKm,
                                avgCompletedPaceSecondsPerKm = null,
                                elevationGainMeters = uiState.lapElevationGainMeters,
                                isCurrent = true,
                                isFastest = false,
                                isSlowest = false
                            )
                        }
                    }
                    items(uiState.completedLaps.reversed(), key = { it.lapNumber }) { lap ->
                        LapRowCard(
                            lapNumber = lap.lapNumber,
                            distanceMeters = lap.distanceMeters,
                            durationMs = lap.durationMs,
                            paceSecondsPerKm = lap.paceSecondsPerKm,
                            avgCompletedPaceSecondsPerKm = if (pacedCompletedLaps.size >= 2) avgCompletedLapPace else null,
                            elevationGainMeters = lap.elevationGainMeters,
                            isCurrent = false,
                            isFastest = lap.lapNumber == fastestLapNumber,
                            isSlowest = lap.lapNumber == slowestLapNumber && lap.lapNumber != fastestLapNumber
                        )
                    }
                }
            }

            // Lifetime stats + weekly chart (Strava-style training log).
            item { LifetimeStatsCard(stats = stats, palette = palette) }
            item { WeeklyChartCard(stats = stats, palette = palette) }

            item {
                Text(
                    text = "ACHIEVEMENTS",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = palette.muted
                )
            }
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    badges.forEach { badge -> BadgeCard(badge = badge) }
                }
            }

            item {
                Text(
                    text = "ACTIVITY HISTORY (${uiState.savedRuns.size})",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = palette.muted
                )
            }

            if (uiState.savedRuns.isEmpty()) {
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = palette.surface),
                        border = BorderStroke(1.dp, palette.border),
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "No completed runs saved yet. Start a run on the map and tap Finish to save it here.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = palette.muted,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                }
            } else {
                items(uiState.savedRuns, key = { it.id }) { run ->
                    SavedRunCard(
                        run = run,
                        settings = settings,
                        formattedDate = dateFmt.format(Date(run.startedAtMs)),
                        onInspectOnMap = { onInspectRunOnMap(run) },
                        onShareGpx = {
                            scope.launch {
                                val shareIntent = runCatching {
                                    val gpxFile = withContext(Dispatchers.IO) {
                                        RunHistoryStore.writeGpxToCache(context.cacheDir, run)
                                    }
                                    val uri = FileProvider.getUriForFile(
                                        context,
                                        "${context.packageName}.fileprovider",
                                        gpxFile
                                    )
                                    Intent(Intent.ACTION_SEND).apply {
                                        type = "application/gpx+xml"
                                        putExtra(
                                            Intent.EXTRA_SUBJECT,
                                            "StravaAlternative GPX (${GeoMath.formatDistanceKm(run.totalDistanceMeters)} km)"
                                        )
                                        putExtra(Intent.EXTRA_STREAM, uri)
                                        clipData = ClipData.newRawUri("GPX", uri)
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                }.getOrNull()
                                if (shareIntent == null) {
                                    Toast.makeText(
                                        context,
                                        "Couldn't export GPX file",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                } else {
                                    val launched = runCatching {
                                        context.startActivity(
                                            Intent.createChooser(shareIntent, "Share Run GPX")
                                        )
                                    }.isSuccess
                                    if (!launched) {
                                        Toast.makeText(
                                            context,
                                            "No app available to share GPX",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                }
                            }
                        },
                        onDelete = { pendingDeleteRun = run }
                    )
                }
            }

            item { Spacer(modifier = Modifier.height(12.dp)) }
        }
    }

    pendingDeleteRun?.let { run ->
        AlertDialog(
            onDismissRequest = { pendingDeleteRun = null },
            containerColor = palette.surface,
            titleContentColor = palette.text,
            textContentColor = palette.muted,
            title = { Text("Delete this run?") },
            text = {
                Text(
                    "${GeoMath.formatDistanceKm(run.totalDistanceMeters)} km • " +
                        "${GeoMath.formatDuration(run.totalDurationMs)} • " +
                        dateFmt.format(Date(run.startedAtMs)) +
                        "\n\nThis cannot be undone."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteRun(run.id)
                        pendingDeleteRun = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = palette.danger, contentColor = Color.White)
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteRun = null }) {
                    Text("Cancel", color = palette.accent)
                }
            }
        )
    }
}

@Composable
private fun ActiveRunSummaryCard(uiState: RunUiState, settings: AppSettings) {
    val palette = LocalWoodyEdition.current
    val statusLabel = when {
        uiState.status == RunStatus.IDLE -> "NO ACTIVE RUN"
        uiState.status == RunStatus.RECORDING -> "ACTIVE RUN"
        uiState.status == RunStatus.PAUSED && uiState.autoPaused -> "AUTO-PAUSED"
        uiState.status == RunStatus.PAUSED -> "PAUSED RUN"
        else -> "COMPLETED RUN"
    }
    val statusColor = when (uiState.status) {
        RunStatus.IDLE -> palette.muted
        RunStatus.RECORDING -> palette.mint
        RunStatus.PAUSED -> palette.warning
        RunStatus.FINISHED -> palette.accent2
    }
    val goal = uiState.goal
    val goalProgress = goal?.progress(uiState.totalDistanceMeters, uiState.totalElapsedMs)

    Card(
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = palette.surface),
        border = BorderStroke(1.dp, palette.accent.copy(alpha = 0.25f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(statusColor.copy(alpha = 0.15f))
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = statusLabel,
                        color = statusColor,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold
                    )
                }
                if (goal != null) {
                    Text(
                        text = if (uiState.goalReached) "★ ${goal.label()}" else goal.label(),
                        color = if (uiState.goalReached) palette.mint else palette.accent,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            if (goal != null && goalProgress != null) {
                Spacer(modifier = Modifier.height(10.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(palette.surfaceAlt)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(goalProgress)
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(if (uiState.goalReached) palette.mint else palette.accent)
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            Row(modifier = Modifier.fillMaxWidth()) {
                TotalMetricItem(
                    label = "DISTANCE",
                    value = "${GeoMath.formatDistanceKm(uiState.totalDistanceMeters)} km",
                    modifier = Modifier.weight(1f)
                )
                TotalMetricItem(
                    label = "TIME",
                    value = GeoMath.formatDuration(uiState.totalElapsedMs),
                    modifier = Modifier.weight(1f)
                )
            }

            Spacer(modifier = Modifier.height(14.dp))
            HorizontalDivider(color = palette.border.copy(alpha = 0.6f))
            Spacer(modifier = Modifier.height(14.dp))

            Row(modifier = Modifier.fillMaxWidth()) {
                TotalMetricItem(
                    label = "AVG PACE",
                    value = "${GeoMath.formatPace(uiState.totalAveragePaceSecondsPerKm)} /km",
                    modifier = Modifier.weight(1.1f)
                )
                TotalMetricItem(
                    label = "ELEV GAIN",
                    value = GeoMath.formatElevationMeters(uiState.totalElevationGainMeters),
                    modifier = Modifier.weight(1f)
                )
                TotalMetricItem(
                    label = "KCAL",
                    value = RunAnalytics.estimateCalories(uiState.totalDistanceMeters, settings.weightKg).toInt().toString(),
                    modifier = Modifier.weight(0.8f)
                )
            }
        }
    }
}

@Composable
private fun TotalMetricItem(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    val palette = LocalWoodyEdition.current
    Column(modifier = modifier) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = palette.muted
        )
        Spacer(modifier = Modifier.height(3.dp))
        Text(
            text = value,
            fontSize = 19.sp,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.ExtraBold,
            color = palette.text,
            style = TabularStyle
        )
    }
}

@Composable
private fun LifetimeStatsCard(
    stats: com.personal.runtracker.tracking.LifetimeStats,
    palette: WoodyEdition
) {
    Card(
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = palette.surface),
        border = BorderStroke(1.dp, palette.border),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Text(
                text = "LIFETIME STATS",
                style = MaterialTheme.typography.labelLarge,
                color = palette.accent,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(12.dp))
            Row(modifier = Modifier.fillMaxWidth()) {
                TotalMetricItem("RUNS", stats.totalRuns.toString(), Modifier.weight(1f))
                TotalMetricItem("TOTAL KM", GeoMath.formatDistanceKm(stats.totalDistanceMeters), Modifier.weight(1f))
                TotalMetricItem("TOTAL TIME", GeoMath.formatDuration(stats.totalDurationMs), Modifier.weight(1.2f))
            }
            Spacer(modifier = Modifier.height(12.dp))
            Row(modifier = Modifier.fillMaxWidth()) {
                TotalMetricItem("LONGEST", "${GeoMath.formatDistanceKm(stats.longestRunMeters)} km", Modifier.weight(1.1f))
                TotalMetricItem(
                    "BEST PACE",
                    if (stats.fastestAvgPaceSecondsPerKm != null) "${GeoMath.formatPace(stats.fastestAvgPaceSecondsPerKm)} /km" else "--:--",
                    Modifier.weight(1.1f)
                )
                TotalMetricItem("CLIMB", GeoMath.formatElevationMeters(stats.totalElevationMeters), Modifier.weight(0.9f))
            }
        }
    }
}

@Composable
private fun WeeklyChartCard(
    stats: com.personal.runtracker.tracking.LifetimeStats,
    palette: WoodyEdition
) {
    val weekly = stats.weekly
    val maxMeters = weekly.maxOfOrNull { it.meters } ?: 0.0
    Card(
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = palette.surface),
        border = BorderStroke(1.dp, palette.border),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "LAST 8 WEEKS",
                    style = MaterialTheme.typography.labelLarge,
                    color = palette.accent,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "${GeoMath.formatDistanceKm(stats.last7Days.sumOf { it.meters })} km this week",
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.muted
                )
            }
            Spacer(modifier = Modifier.height(14.dp))
            if (maxMeters <= 0.0) {
                Text(
                    text = "Complete runs to build your weekly distance chart.",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.muted,
                    modifier = Modifier.padding(vertical = 24.dp)
                )
            } else {
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(120.dp)
                ) {
                    val count = weekly.size.coerceAtLeast(1)
                    val slot = size.width / count
                    val barWidth = slot * 0.52f
                    weekly.forEachIndexed { index, week ->
                        val fraction = (week.meters / maxMeters).toFloat().coerceIn(0f, 1f)
                        val barHeight = (size.height * 0.86f * fraction).coerceAtLeast(if (week.meters > 0) 4f else 0f)
                        val x = index * slot + (slot - barWidth) / 2f
                        val color = if (index == weekly.lastIndex) palette.accent else palette.accent.copy(alpha = 0.45f)
                        if (barHeight > 0f) {
                            drawRoundRect(
                                color = color,
                                topLeft = Offset(x, size.height - barHeight),
                                size = Size(barWidth, barHeight),
                                cornerRadius = CornerRadius(8f, 8f)
                            )
                        } else {
                            drawRoundRect(
                                color = palette.border.copy(alpha = 0.5f),
                                topLeft = Offset(x, size.height - 3f),
                                size = Size(barWidth, 3f),
                                cornerRadius = CornerRadius(2f, 2f)
                            )
                        }
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("8 WEEKS AGO", style = MaterialTheme.typography.labelSmall, color = palette.muted)
                    Text("THIS WEEK", style = MaterialTheme.typography.labelSmall, color = palette.accent)
                }
            }
        }
    }
}

@Composable
private fun BadgeCard(badge: com.personal.runtracker.tracking.Badge) {
    val palette = LocalWoodyEdition.current
    val activeColor = if (badge.unlocked) palette.mint else palette.muted
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = palette.surface,
        border = BorderStroke(1.dp, if (badge.unlocked) palette.mint.copy(alpha = 0.55f) else palette.border),
        modifier = Modifier.width(150.dp)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(
                text = if (badge.unlocked) "★" else "☆",
                fontSize = 20.sp,
                color = activeColor
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = badge.title,
                style = MaterialTheme.typography.labelLarge,
                color = if (badge.unlocked) palette.text else palette.muted,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
            Text(
                text = badge.description,
                style = MaterialTheme.typography.bodySmall,
                color = palette.muted,
                maxLines = 2,
                modifier = Modifier.height(36.dp)
            )
            Spacer(modifier = Modifier.height(6.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(palette.surfaceAlt)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(badge.progress.coerceIn(0f, 1f))
                        .height(4.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(if (badge.unlocked) palette.mint else palette.accent)
                )
            }
        }
    }
}

@Composable
private fun LapTableHeader() {
    val palette = LocalWoodyEdition.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text("Lap", Modifier.weight(0.8f), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = palette.muted)
        Text("Dist", Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, textAlign = TextAlign.End, color = palette.muted)
        Text("Time", Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, textAlign = TextAlign.End, color = palette.muted)
        Text("Pace", Modifier.weight(1.05f), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, textAlign = TextAlign.End, color = palette.muted)
        Text("Elev+", Modifier.weight(0.75f), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, textAlign = TextAlign.End, color = palette.muted)
    }
}

@Composable
private fun LapRowCard(
    lapNumber: Int,
    distanceMeters: Double,
    durationMs: Long,
    paceSecondsPerKm: Double?,
    avgCompletedPaceSecondsPerKm: Double?,
    elevationGainMeters: Double,
    isCurrent: Boolean,
    isFastest: Boolean,
    isSlowest: Boolean
) {
    val palette = LocalWoodyEdition.current
    val bgColor = when {
        isCurrent -> palette.accent.copy(alpha = 0.10f)
        isFastest -> palette.mint.copy(alpha = 0.12f)
        isSlowest -> palette.danger.copy(alpha = 0.10f)
        else -> palette.surface
    }
    val deltaSec = if (paceSecondsPerKm != null && avgCompletedPaceSecondsPerKm != null) {
        (paceSecondsPerKm - avgCompletedPaceSecondsPerKm).roundToInt()
    } else {
        null
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = bgColor,
        border = BorderStroke(1.dp, if (isCurrent) palette.accent.copy(alpha = 0.4f) else palette.border.copy(alpha = 0.5f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(0.8f)) {
                Text(
                    text = "#$lapNumber",
                    fontWeight = FontWeight.Bold,
                    color = palette.text,
                    style = TabularStyle
                )
                when {
                    isCurrent -> Text(text = "LIVE", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = palette.accent)
                    isFastest -> Text(text = "FASTEST", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = palette.mint)
                    isSlowest -> Text(text = "SLOWEST", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = palette.danger)
                }
            }
            Text(
                text = "${GeoMath.formatDistanceKm(distanceMeters)} km",
                modifier = Modifier.weight(1f),
                textAlign = TextAlign.End,
                fontWeight = FontWeight.Medium,
                color = palette.text,
                style = TabularStyle
            )
            Text(
                text = GeoMath.formatDuration(durationMs),
                modifier = Modifier.weight(1f),
                textAlign = TextAlign.End,
                fontWeight = FontWeight.Medium,
                color = palette.text,
                style = TabularStyle
            )
            Column(
                modifier = Modifier.weight(1.05f),
                horizontalAlignment = Alignment.End
            ) {
                Text(
                    text = GeoMath.formatPace(paceSecondsPerKm),
                    fontWeight = FontWeight.Bold,
                    color = palette.accent,
                    style = TabularStyle
                )
                if (deltaSec != null && deltaSec != 0) {
                    val sign = if (deltaSec < 0) "-" else "+"
                    val absSec = abs(deltaSec)
                    val deltaText = String.format(Locale.US, "%s%d:%02d", sign, absSec / 60, absSec % 60)
                    Text(
                        text = deltaText,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (deltaSec < 0) palette.mint else palette.danger,
                        style = TabularStyle
                    )
                }
            }
            Text(
                text = GeoMath.formatElevationMeters(elevationGainMeters),
                modifier = Modifier.weight(0.75f),
                textAlign = TextAlign.End,
                color = palette.muted,
                style = TabularStyle
            )
        }
    }
}

@Composable
private fun SavedRunCard(
    run: SavedRun,
    settings: AppSettings,
    formattedDate: String,
    onInspectOnMap: () -> Unit,
    onShareGpx: () -> Unit,
    onDelete: () -> Unit
) {
    val palette = LocalWoodyEdition.current
    var expanded by remember { mutableStateOf(false) }
    val splits = remember(run.id) { RunAnalytics.splits(run) }
    val elevation = remember(run.id) { RunAnalytics.elevationProfile(run) }
    val calories = RunAnalytics.estimateCalories(run.totalDistanceMeters, settings.weightKg).toInt()

    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = palette.surface),
        border = BorderStroke(1.dp, palette.border),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = formattedDate,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = palette.text
                )
                if (run.goalReached) {
                    Text(
                        text = "★ GOAL",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.mint,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            Row(modifier = Modifier.fillMaxWidth()) {
                RunMetric("Distance", "${GeoMath.formatDistanceKm(run.totalDistanceMeters)} km", Modifier.weight(1f))
                RunMetric("Time", GeoMath.formatDuration(run.totalDurationMs), Modifier.weight(1f))
                RunMetric("Avg Pace", "${GeoMath.formatPace(run.averagePaceSecondsPerKm)} /km", Modifier.weight(1.15f))
                RunMetric("Kcal", calories.toString(), Modifier.weight(0.75f))
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilledTonalButton(
                    onClick = onInspectOnMap,
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = palette.accent.copy(alpha = 0.14f),
                        contentColor = palette.accent
                    )
                ) {
                    Icon(Icons.Rounded.Map, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Map")
                }
                TextButton(onClick = { expanded = !expanded }) {
                    Text(
                        text = if (expanded) "Hide splits" else "Splits (${splits.size})",
                        color = palette.accent,
                        fontWeight = FontWeight.SemiBold
                    )
                    Icon(
                        imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = null,
                        tint = palette.accent,
                        modifier = Modifier.size(18.dp)
                    )
                }
                IconButton(onClick = onShareGpx) {
                    Icon(Icons.Rounded.Share, contentDescription = "Share GPX", tint = palette.accent)
                }
                IconButton(onClick = onDelete) {
                    Icon(Icons.Rounded.Delete, contentDescription = "Delete run", tint = palette.danger)
                }
            }

            if (expanded) {
                Spacer(modifier = Modifier.height(10.dp))
                HorizontalDivider(color = palette.border.copy(alpha = 0.6f))
                Spacer(modifier = Modifier.height(10.dp))
                if (splits.isEmpty()) {
                    Text(
                        text = "Not enough route points to compute splits.",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.muted
                    )
                } else {
                    val fastest = RunAnalytics.fastestSplit(splits)
                    val slowestPace = splits.mapNotNull { it.paceSecondsPerKm }.maxOrNull() ?: 1.0
                    splits.forEach { split ->
                        SplitRow(
                            split = split,
                            maxPace = slowestPace,
                            isFastest = split.index == fastest?.index,
                            palette = palette
                        )
                    }
                }
                if (elevation.size >= 2) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = "ELEVATION PROFILE",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.muted,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    ElevationSparkline(values = elevation, palette = palette)
                }
            }
        }
    }
}

@Composable
private fun RunMetric(label: String, value: String, modifier: Modifier = Modifier) {
    val palette = LocalWoodyEdition.current
    Column(modifier = modifier) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = palette.muted)
        Text(
            text = value,
            fontWeight = FontWeight.Bold,
            color = palette.text,
            style = TabularStyle,
            fontSize = 13.sp,
            maxLines = 1
        )
    }
}

@Composable
private fun SplitRow(
    split: KmSplit,
    maxPace: Double,
    isFastest: Boolean,
    palette: WoodyEdition
) {
    val pace = split.paceSecondsPerKm
    val fraction = if (pace != null && maxPace > 0.0) (pace / maxPace).toFloat().coerceIn(0.05f, 1f) else 0f
    Column(modifier = Modifier.padding(vertical = 5.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "KM ${split.index}${if (split.partial) " (partial)" else ""}",
                style = MaterialTheme.typography.labelMedium,
                color = if (isFastest) palette.mint else palette.text,
                fontWeight = FontWeight.Bold
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (isFastest) {
                    Text(
                        text = "FASTEST  ",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.mint
                    )
                }
                Text(
                    text = "${GeoMath.formatPace(pace)} /km",
                    style = MaterialTheme.typography.labelMedium,
                    color = palette.accent,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = GeoMath.formatDuration(split.durationMs),
                    style = MaterialTheme.typography.labelMedium,
                    color = palette.muted
                )
            }
        }
        Spacer(modifier = Modifier.height(4.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(5.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(palette.surfaceAlt)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(fraction)
                    .height(5.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(if (isFastest) palette.mint else palette.accent.copy(alpha = 0.75f))
            )
        }
    }
}

@Composable
private fun ElevationSparkline(values: List<Float>, palette: WoodyEdition) {
    val minV = values.minOrNull() ?: 0f
    val maxV = values.maxOrNull() ?: 1f
    val range = (maxV - minV).coerceAtLeast(1f)
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(70.dp)
    ) {
        val path = Path()
        values.forEachIndexed { index, v ->
            val x = size.width * index / (values.size - 1).coerceAtLeast(1)
            val y = size.height - ((v - minV) / range) * size.height * 0.85f - size.height * 0.075f
            if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(
            path = path,
            color = palette.accent,
            style = Stroke(width = 3f, cap = StrokeCap.Round)
        )
    }
}
