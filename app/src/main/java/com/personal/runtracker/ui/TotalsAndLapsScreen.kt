package com.personal.runtracker.ui

import android.content.ClipData
import android.content.Intent
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Delete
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.personal.runtracker.data.RunHistoryStore
import com.personal.runtracker.model.RunStatus
import com.personal.runtracker.model.RunUiState
import com.personal.runtracker.model.SavedRun
import com.personal.runtracker.tracking.GeoMath
import com.personal.runtracker.ui.theme.CoralOrange
import com.personal.runtracker.ui.theme.CrimsonRed
import com.personal.runtracker.ui.theme.DeepNavy
import com.personal.runtracker.ui.theme.ElectricBlue
import com.personal.runtracker.ui.theme.EmeraldGreen
import com.personal.runtracker.ui.theme.SlateSurface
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
    onBackToMap: () -> Unit,
    onRecordLap: () -> Unit,
    onInspectRunOnMap: (SavedRun) -> Unit,
    onDeleteRun: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val dateFmt = remember { SimpleDateFormat("MMM d, yyyy • HH:mm", Locale.getDefault()) }
    var pendingDeleteRun by remember { mutableStateOf<SavedRun?>(null) }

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
        containerColor = SlateSurface,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "Totals & Laps",
                        fontWeight = FontWeight.Bold,
                        color = DeepNavy
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBackToMap) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back to map",
                            tint = DeepNavy
                        )
                    }
                },
                actions = {
                    if (uiState.status == RunStatus.RECORDING || uiState.status == RunStatus.PAUSED) {
                        FilledTonalButton(
                            onClick = onRecordLap,
                            modifier = Modifier.padding(end = 10.dp)
                        ) {
                            Icon(Icons.Rounded.Flag, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Lap")
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.White)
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
            item {
                TotalsSummaryCard(uiState = uiState)
            }

            if (uiState.status != RunStatus.IDLE || uiState.completedLaps.isNotEmpty()) {
                item {
                    Text(
                        text = "Laps Breakdown",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = DeepNavy
                    )
                }

                item {
                    LapTableHeader()
                }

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

            item {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Saved Runs (${uiState.savedRuns.size})",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = DeepNavy
                )
            }

            if (uiState.savedRuns.isEmpty()) {
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = Color.White),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "No completed runs saved yet. Start a run on the map and tap Finish to save it here.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                }
            } else {
                items(uiState.savedRuns, key = { it.id }) { run ->
                    SavedRunCard(
                        run = run,
                        formattedDate = dateFmt.format(Date(run.startedAtMs)),
                        onInspectOnMap = { onInspectRunOnMap(run) },
                        onShareGpx = {
                            scope.launch {
                                val gpxFile = withContext(Dispatchers.IO) {
                                    RunHistoryStore.writeGpxToCache(context.cacheDir, run)
                                }
                                val uri = FileProvider.getUriForFile(
                                    context,
                                    "${context.packageName}.fileprovider",
                                    gpxFile
                                )
                                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                    type = "application/gpx+xml"
                                    putExtra(
                                        Intent.EXTRA_SUBJECT,
                                        "RunTracker GPX (${GeoMath.formatDistanceKm(run.totalDistanceMeters)} km)"
                                    )
                                    putExtra(Intent.EXTRA_STREAM, uri)
                                    clipData = ClipData.newRawUri("GPX", uri)
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                context.startActivity(Intent.createChooser(shareIntent, "Share Run GPX"))
                            }
                        },
                        onDelete = { pendingDeleteRun = run }
                    )
                }
            }
        }
    }

    pendingDeleteRun?.let { run ->
        AlertDialog(
            onDismissRequest = { pendingDeleteRun = null },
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
                    colors = ButtonDefaults.buttonColors(containerColor = CrimsonRed)
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteRun = null }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun TotalsSummaryCard(uiState: RunUiState) {
    val statusLabel = when (uiState.status) {
        RunStatus.IDLE -> "NO ACTIVE RUN"
        RunStatus.RECORDING -> "ACTIVE RUN TOTALS"
        RunStatus.PAUSED -> "PAUSED RUN TOTALS"
        RunStatus.FINISHED -> "COMPLETED RUN TOTALS"
    }
    val statusColor = when (uiState.status) {
        RunStatus.IDLE -> MaterialTheme.colorScheme.onSurfaceVariant
        RunStatus.RECORDING -> EmeraldGreen
        RunStatus.PAUSED -> Color(0xFFD97706)
        RunStatus.FINISHED -> CoralOrange
    }

    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = DeepNavy),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(statusColor.copy(alpha = 0.22f))
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            ) {
                Text(
                    text = statusLabel,
                    color = Color.White,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            Row(modifier = Modifier.fillMaxWidth()) {
                TotalMetricItem(
                    label = "Total Distance",
                    value = "${GeoMath.formatDistanceKm(uiState.totalDistanceMeters)} km",
                    modifier = Modifier.weight(1f)
                )
                TotalMetricItem(
                    label = "Total Time",
                    value = GeoMath.formatDuration(uiState.totalElapsedMs),
                    modifier = Modifier.weight(1f)
                )
            }

            Spacer(modifier = Modifier.height(14.dp))
            HorizontalDivider(color = Color.White.copy(alpha = 0.12f))
            Spacer(modifier = Modifier.height(14.dp))

            Row(modifier = Modifier.fillMaxWidth()) {
                TotalMetricItem(
                    label = "Avg Pace",
                    value = "${GeoMath.formatPace(uiState.totalAveragePaceSecondsPerKm)} /km",
                    modifier = Modifier.weight(1f)
                )
                TotalMetricItem(
                    label = "Elevation Gain",
                    value = GeoMath.formatElevationMeters(uiState.totalElevationGainMeters),
                    modifier = Modifier.weight(1f)
                )
                TotalMetricItem(
                    label = "Laps",
                    value = if (uiState.status == RunStatus.RECORDING || uiState.status == RunStatus.PAUSED) {
                        "${uiState.currentLapNumber}"
                    } else {
                        "${uiState.completedLaps.size}"
                    },
                    modifier = Modifier.weight(0.7f)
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
    Column(modifier = modifier) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = Color(0xFF94A3B8)
        )
        Spacer(modifier = Modifier.height(3.dp))
        Text(
            text = value,
            fontSize = 20.sp,
            fontWeight = FontWeight.ExtraBold,
            color = Color.White,
            style = TabularStyle
        )
    }
}

@Composable
private fun LapTableHeader() {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text("Lap", Modifier.weight(0.8f), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
        Text("Dist", Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, textAlign = TextAlign.End)
        Text("Time", Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, textAlign = TextAlign.End)
        Text("Pace", Modifier.weight(1.05f), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, textAlign = TextAlign.End)
        Text("Elev+", Modifier.weight(0.75f), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, textAlign = TextAlign.End)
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
    val bgColor = when {
        isCurrent -> ElectricBlue.copy(alpha = 0.08f)
        isFastest -> EmeraldGreen.copy(alpha = 0.11f)
        isSlowest -> CrimsonRed.copy(alpha = 0.08f)
        else -> Color.White
    }
    val deltaSec = if (paceSecondsPerKm != null && avgCompletedPaceSecondsPerKm != null) {
        (paceSecondsPerKm - avgCompletedPaceSecondsPerKm).roundToInt()
    } else {
        null
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = bgColor,
        shadowElevation = if (isCurrent) 0.dp else 1.dp,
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
                    color = DeepNavy,
                    style = TabularStyle
                )
                when {
                    isCurrent -> Text(
                        text = "LIVE",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = ElectricBlue
                    )
                    isFastest -> Text(
                        text = "FASTEST",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = EmeraldGreen
                    )
                    isSlowest -> Text(
                        text = "SLOWEST",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = CrimsonRed
                    )
                }
            }
            Text(
                text = "${GeoMath.formatDistanceKm(distanceMeters)} km",
                modifier = Modifier.weight(1f),
                textAlign = TextAlign.End,
                fontWeight = FontWeight.Medium,
                style = TabularStyle
            )
            Text(
                text = GeoMath.formatDuration(durationMs),
                modifier = Modifier.weight(1f),
                textAlign = TextAlign.End,
                fontWeight = FontWeight.Medium,
                style = TabularStyle
            )
            Column(
                modifier = Modifier.weight(1.05f),
                horizontalAlignment = Alignment.End
            ) {
                Text(
                    text = GeoMath.formatPace(paceSecondsPerKm),
                    fontWeight = FontWeight.Bold,
                    color = DeepNavy,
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
                        color = if (deltaSec < 0) EmeraldGreen else CrimsonRed,
                        style = TabularStyle
                    )
                }
            }
            Text(
                text = GeoMath.formatElevationMeters(elevationGainMeters),
                modifier = Modifier.weight(0.75f),
                textAlign = TextAlign.End,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = TabularStyle
            )
        }
    }
}

@Composable
private fun SavedRunCard(
    run: SavedRun,
    formattedDate: String,
    onInspectOnMap: () -> Unit,
    onShareGpx: () -> Unit,
    onDelete: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White),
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
                    color = DeepNavy
                )
                Text(
                    text = "${run.laps.size} lap(s)",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            Row(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Distance", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("${GeoMath.formatDistanceKm(run.totalDistanceMeters)} km", fontWeight = FontWeight.Bold, style = TabularStyle)
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text("Time", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(GeoMath.formatDuration(run.totalDurationMs), fontWeight = FontWeight.Bold, style = TabularStyle)
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text("Avg Pace", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("${GeoMath.formatPace(run.averagePaceSecondsPerKm)} /km", fontWeight = FontWeight.Bold, style = TabularStyle)
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilledTonalButton(
                    onClick = onInspectOnMap,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Rounded.Map, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Show on Map")
                }
                IconButton(onClick = onShareGpx) {
                    Icon(Icons.Rounded.Share, contentDescription = "Share GPX", tint = ElectricBlue)
                }
                IconButton(onClick = onDelete) {
                    Icon(Icons.Rounded.Delete, contentDescription = "Delete run", tint = CrimsonRed)
                }
            }
        }
    }
}
