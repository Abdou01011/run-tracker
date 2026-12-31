package com.personal.runtracker.tracking

import com.personal.runtracker.data.RunHistoryStore
import com.personal.runtracker.model.ActiveRunSnapshot
import com.personal.runtracker.model.LapRecord
import com.personal.runtracker.model.RunStatus
import com.personal.runtracker.model.RunUiState
import com.personal.runtracker.model.SavedRun
import com.personal.runtracker.model.TrackPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID
import kotlin.math.round

/**
 * Thread-safe run session state machine shared by the foreground GPS service and Compose UI.
 */
class RunSessionManager(
    private val historyStore: RunHistoryStore? = null,
    private val nowMs: () -> Long = { System.currentTimeMillis() },
    private val elapsedRealtimeMs: () -> Long = { System.nanoTime() / 1_000_000L }
) {
    private val lock = Any()
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val ioMutex = Mutex()
    private val trackFilter = GpsTrackFilter()
    private val rollingWindow = ArrayDeque<Pair<TrackPoint, Double>>() // (point, cumulativeDistMeters)

    private var runStartWallMs: Long = 0L
    private var currentLapStartWallMs: Long = 0L
    private var activeSegmentStartRealtimeMs: Long = 0L
    private var currentSegmentIndex: Int = 0
    private var lastSnapshotSaveRealtimeMs: Long = 0L

    private var accumulatedTotalBeforeActiveMs: Long = 0L
    private var accumulatedLapBeforeActiveMs: Long = 0L

    private val _uiState = MutableStateFlow(RunUiState())
    val uiState: StateFlow<RunUiState> = _uiState.asStateFlow()

    init {
        if (historyStore != null) {
            ioScope.launch {
                val runs = ioMutex.withLock { historyStore.loadAll() }
                synchronized(lock) {
                    _uiState.value = _uiState.value.copy(savedRuns = runs)
                }
            }
        }
    }

    fun restoreActiveRunIfPresent() {
        val store = historyStore ?: return
        ioScope.launch {
            val snapshot = ioMutex.withLock { store.loadActiveSnapshot() } ?: return@launch
            synchronized(lock) {
                if (_uiState.value.status != RunStatus.IDLE) return@synchronized
                if (snapshot.status != RunStatus.RECORDING && snapshot.status != RunStatus.PAUSED) {
                    return@synchronized
                }
                trackFilter.reset()
                rollingWindow.clear()
                runStartWallMs = snapshot.runStartWallMs
                currentLapStartWallMs = snapshot.currentLapStartWallMs
                accumulatedTotalBeforeActiveMs = snapshot.accumulatedTotalMs
                accumulatedLapBeforeActiveMs = snapshot.accumulatedLapMs
                currentSegmentIndex = snapshot.currentSegmentIndex
                activeSegmentStartRealtimeMs = elapsedRealtimeMs()

                // Always restore as PAUSED so dead-process downtime isn't counted as running.
                _uiState.value = _uiState.value.copy(
                    status = RunStatus.PAUSED,
                    routePoints = snapshot.routePoints,
                    startPoint = snapshot.startPoint,
                    finishPoint = null,
                    currentLapNumber = snapshot.currentLapNumber,
                    lapDistanceMeters = snapshot.lapDistanceMeters,
                    lapElapsedMs = snapshot.accumulatedLapMs,
                    lapElevationGainMeters = snapshot.lapElevationGainMeters,
                    rollingPaceSecondsPerKm = null,
                    totalDistanceMeters = snapshot.totalDistanceMeters,
                    totalElapsedMs = snapshot.accumulatedTotalMs,
                    totalElevationGainMeters = snapshot.totalElevationGainMeters,
                    completedLaps = snapshot.completedLaps
                )
            }
        }
    }

    fun loadHistory() {
        val store = historyStore ?: return
        ioScope.launch {
            val runs = ioMutex.withLock { store.loadAll() }
            synchronized(lock) {
                _uiState.value = _uiState.value.copy(savedRuns = runs)
            }
        }
    }

    fun deleteSavedRun(id: String) {
        val store = historyStore ?: return
        synchronized(lock) {
            _uiState.value = _uiState.value.copy(
                savedRuns = _uiState.value.savedRuns.filterNot { it.id == id }
            )
        }
        ioScope.launch {
            val updated = ioMutex.withLock { store.deleteRun(id) }
            synchronized(lock) {
                _uiState.value = _uiState.value.copy(savedRuns = updated)
            }
        }
    }

    fun startRun() {
        val snapshot: ActiveRunSnapshot
        synchronized(lock) {
            val nowWall = nowMs()
            val nowMono = elapsedRealtimeMs()
            trackFilter.reset()
            rollingWindow.clear()

            runStartWallMs = nowWall
            currentLapStartWallMs = nowWall
            activeSegmentStartRealtimeMs = nowMono
            currentSegmentIndex = 0
            lastSnapshotSaveRealtimeMs = nowMono
            accumulatedTotalBeforeActiveMs = 0L
            accumulatedLapBeforeActiveMs = 0L

            val currentLoc = _uiState.value.currentLocation
            val canSeedStart = currentLoc != null && currentLoc.accuracyMeters <= 25f
            val seededPoint = if (canSeedStart) {
                currentLoc!!.copy(lapNumber = 1, segmentIndex = 0)
            } else {
                null
            }
            val initialRoute = if (seededPoint != null) {
                // Keep the GNSS fix's own timestamps so the next fix is never rejected as stale.
                trackFilter.process(seededPoint)
                rollingWindow.addLast(seededPoint to 0.0)
                listOf(seededPoint)
            } else {
                emptyList()
            }

            _uiState.value = _uiState.value.copy(
                status = RunStatus.RECORDING,
                routePoints = initialRoute,
                startPoint = seededPoint,
                finishPoint = null,
                currentLapNumber = 1,
                lapDistanceMeters = 0.0,
                lapElapsedMs = 0L,
                lapElevationGainMeters = 0.0,
                rollingPaceSecondsPerKm = null,
                totalDistanceMeters = 0.0,
                totalElapsedMs = 0L,
                totalElevationGainMeters = 0.0,
                completedLaps = emptyList()
            )
            snapshot = buildSnapshotLocked(_uiState.value, 0L, 0L)
        }
        persistActiveSnapshot(snapshot)
    }

    fun pauseRun() {
        val snapshot: ActiveRunSnapshot
        synchronized(lock) {
            val state = _uiState.value
            if (state.status != RunStatus.RECORDING) return
            val nowMono = elapsedRealtimeMs()
            val delta = (nowMono - activeSegmentStartRealtimeMs).coerceAtLeast(0L)
            accumulatedTotalBeforeActiveMs += delta
            accumulatedLapBeforeActiveMs += delta
            lastSnapshotSaveRealtimeMs = nowMono

            val updated = state.copy(
                status = RunStatus.PAUSED,
                totalElapsedMs = accumulatedTotalBeforeActiveMs,
                lapElapsedMs = accumulatedLapBeforeActiveMs,
                rollingPaceSecondsPerKm = null
            )
            _uiState.value = updated
            snapshot = buildSnapshotLocked(
                updated,
                accumulatedTotalBeforeActiveMs,
                accumulatedLapBeforeActiveMs
            )
        }
        persistActiveSnapshot(snapshot)
    }

    fun resumeRun() {
        val snapshot: ActiveRunSnapshot
        synchronized(lock) {
            val state = _uiState.value
            if (state.status != RunStatus.PAUSED) return
            val nowMono = elapsedRealtimeMs()
            trackFilter.onResume()
            rollingWindow.clear()
            currentSegmentIndex += 1
            activeSegmentStartRealtimeMs = nowMono
            lastSnapshotSaveRealtimeMs = nowMono

            val updated = state.copy(status = RunStatus.RECORDING)
            _uiState.value = updated
            snapshot = buildSnapshotLocked(
                updated,
                accumulatedTotalBeforeActiveMs,
                accumulatedLapBeforeActiveMs
            )
        }
        persistActiveSnapshot(snapshot)
    }

    /**
     * Completes the current lap, saves it to [RunUiState.completedLaps], and resets the
     * current lap time, pace, and distance to zero while preserving cumulative totals.
     */
    fun recordLap() {
        val snapshot: ActiveRunSnapshot
        synchronized(lock) {
            val state = _uiState.value
            if (state.status != RunStatus.RECORDING && state.status != RunStatus.PAUSED) return

            val nowWall = nowMs()
            val nowMono = elapsedRealtimeMs()
            val activeDelta = if (state.status == RunStatus.RECORDING) {
                (nowMono - activeSegmentStartRealtimeMs).coerceAtLeast(0L)
            } else {
                0L
            }

            val finalTotalMs = accumulatedTotalBeforeActiveMs + activeDelta
            val finalLapMs = accumulatedLapBeforeActiveMs + activeDelta

            val completed = LapRecord(
                lapNumber = state.currentLapNumber,
                distanceMeters = state.lapDistanceMeters,
                durationMs = finalLapMs,
                elevationGainMeters = state.lapElevationGainMeters,
                startTimeMs = currentLapStartWallMs,
                endTimeMs = nowWall
            )

            accumulatedTotalBeforeActiveMs = finalTotalMs
            accumulatedLapBeforeActiveMs = 0L
            activeSegmentStartRealtimeMs = nowMono
            currentLapStartWallMs = nowWall
            lastSnapshotSaveRealtimeMs = nowMono
            rollingWindow.clear()

            val updated = state.copy(
                completedLaps = state.completedLaps + completed,
                currentLapNumber = state.currentLapNumber + 1,
                lapDistanceMeters = 0.0,
                lapElapsedMs = 0L,
                lapElevationGainMeters = 0.0,
                rollingPaceSecondsPerKm = null,
                totalElapsedMs = finalTotalMs
            )
            _uiState.value = updated
            snapshot = buildSnapshotLocked(updated, finalTotalMs, 0L)
        }
        persistActiveSnapshot(snapshot)
    }

    fun stopRun() {
        val runToPersist: SavedRun?
        synchronized(lock) {
            val state = _uiState.value
            if (state.status != RunStatus.RECORDING && state.status != RunStatus.PAUSED) return

            val nowWall = nowMs()
            val nowMono = elapsedRealtimeMs()
            val activeDelta = if (state.status == RunStatus.RECORDING) {
                (nowMono - activeSegmentStartRealtimeMs).coerceAtLeast(0L)
            } else {
                0L
            }

            val finalTotalMs = accumulatedTotalBeforeActiveMs + activeDelta
            val finalLapMs = accumulatedLapBeforeActiveMs + activeDelta

            val finalLaps = if (finalLapMs > 0L || state.lapDistanceMeters > 0.0 || state.completedLaps.isEmpty()) {
                state.completedLaps + LapRecord(
                    lapNumber = state.currentLapNumber,
                    distanceMeters = state.lapDistanceMeters,
                    durationMs = finalLapMs,
                    elevationGainMeters = state.lapElevationGainMeters,
                    startTimeMs = currentLapStartWallMs,
                    endTimeMs = nowWall
                )
            } else {
                state.completedLaps
            }

            val finish = state.routePoints.lastOrNull() ?: state.currentLocation ?: state.startPoint
            val shouldSave = state.routePoints.isNotEmpty() || finalTotalMs >= 1000L
            val savedRun = if (shouldSave) {
                SavedRun(
                    id = UUID.randomUUID().toString(),
                    startedAtMs = runStartWallMs,
                    finishedAtMs = nowWall,
                    totalDistanceMeters = state.totalDistanceMeters,
                    totalDurationMs = finalTotalMs,
                    totalElevationGainMeters = state.totalElevationGainMeters,
                    laps = finalLaps,
                    routePoints = state.routePoints
                )
            } else {
                null
            }

            val updatedHistory = if (savedRun != null) {
                listOf(savedRun) + state.savedRuns
            } else {
                state.savedRuns
            }

            _uiState.value = state.copy(
                status = RunStatus.FINISHED,
                finishPoint = finish,
                totalElapsedMs = finalTotalMs,
                lapElapsedMs = finalLapMs,
                completedLaps = finalLaps,
                rollingPaceSecondsPerKm = null,
                savedRuns = updatedHistory
            )
            runToPersist = savedRun
        }

        val store = historyStore ?: return
        ioScope.launch {
            ioMutex.withLock {
                store.clearActiveSnapshot()
                if (runToPersist != null) {
                    val saved = store.saveRun(runToPersist)
                    synchronized(lock) {
                        _uiState.value = _uiState.value.copy(savedRuns = saved)
                    }
                }
            }
        }
    }

    fun resetToIdle() {
        synchronized(lock) {
            trackFilter.reset()
            rollingWindow.clear()
            accumulatedTotalBeforeActiveMs = 0L
            accumulatedLapBeforeActiveMs = 0L
            currentSegmentIndex = 0
            lastSnapshotSaveRealtimeMs = 0L
            val cur = _uiState.value
            _uiState.value = cur.copy(
                status = RunStatus.IDLE,
                routePoints = emptyList(),
                startPoint = null,
                finishPoint = null,
                currentLapNumber = 1,
                lapDistanceMeters = 0.0,
                lapElapsedMs = 0L,
                lapElevationGainMeters = 0.0,
                rollingPaceSecondsPerKm = null,
                totalDistanceMeters = 0.0,
                totalElapsedMs = 0L,
                totalElevationGainMeters = 0.0,
                completedLaps = emptyList()
            )
        }
        val store = historyStore ?: return
        ioScope.launch {
            ioMutex.withLock { store.clearActiveSnapshot() }
        }
    }

    fun onGnssStatusUpdate(usedInFix: Int, total: Int) {
        synchronized(lock) {
            val cur = _uiState.value
            if (cur.satellitesUsed == usedInFix && cur.satellitesTotal == total) return
            _uiState.value = cur.copy(
                satellitesUsed = usedInFix,
                satellitesTotal = total
            )
        }
    }

    fun onGpsProviderDisabled() {
        synchronized(lock) {
            val cur = _uiState.value
            _uiState.value = cur.copy(
                hasGpsLock = false,
                currentAccuracyMeters = null,
                satellitesUsed = null,
                satellitesTotal = null
            )
        }
    }

    fun tickElapsedClock() {
        var periodicSnapshot: ActiveRunSnapshot? = null
        synchronized(lock) {
            val state = _uiState.value
            if (state.status != RunStatus.RECORDING) return
            val nowMono = elapsedRealtimeMs()
            val delta = (nowMono - activeSegmentStartRealtimeMs).coerceAtLeast(0L)
            val totalMs = accumulatedTotalBeforeActiveMs + delta
            val lapMs = accumulatedLapBeforeActiveMs + delta
            val updated = state.copy(
                totalElapsedMs = totalMs,
                lapElapsedMs = lapMs
            )
            _uiState.value = updated

            if (historyStore != null && nowMono - lastSnapshotSaveRealtimeMs >= 10_000L) {
                lastSnapshotSaveRealtimeMs = nowMono
                periodicSnapshot = buildSnapshotLocked(updated, totalMs, lapMs)
            }
        }
        if (periodicSnapshot != null) {
            persistActiveSnapshot(periodicSnapshot!!)
        }
    }

    /**
     * Updates the current GPS position for map preview (even when IDLE/PAUSED), and if RECORDING,
     * runs the Kalman/outlier filter to update the route polyline, distance, elevation, and pace.
     */
    fun onLocationUpdate(point: TrackPoint, isHighAccuracyGps: Boolean = true) {
        synchronized(lock) {
            val state = _uiState.value
            val updatedStateBase = if (isHighAccuracyGps || !state.hasGpsLock) {
                state.copy(
                    currentLocation = point,
                    currentAccuracyMeters = point.accuracyMeters,
                    hasGpsLock = isHighAccuracyGps && point.accuracyMeters <= 25f
                )
            } else {
                state
            }

            if (state.status != RunStatus.RECORDING || !isHighAccuracyGps) {
                _uiState.value = updatedStateBase
                return
            }

            val taggedRaw = point.copy(
                lapNumber = state.currentLapNumber,
                segmentIndex = currentSegmentIndex
            )
            val filtered = trackFilter.process(taggedRaw)
            if (!filtered.accepted || filtered.filteredPoint == null) {
                _uiState.value = updatedStateBase
                return
            }

            val acceptedPt = filtered.filteredPoint.copy(
                lapNumber = state.currentLapNumber,
                segmentIndex = currentSegmentIndex
            )
            val newStart = updatedStateBase.startPoint ?: acceptedPt
            val newRoute = updatedStateBase.routePoints + acceptedPt
            val segDist = filtered.segmentDistanceMeters
            val elevDelta = filtered.elevationGainDeltaMeters

            val newTotalDist = updatedStateBase.totalDistanceMeters + segDist
            val newLapDist = updatedStateBase.lapDistanceMeters + segDist

            rollingWindow.addLast(acceptedPt to newTotalDist)
            while (rollingWindow.size > 2) {
                val oldest = rollingWindow.first()
                val ageMs = pointSpanMs(oldest.first, acceptedPt)
                val spanMeters = newTotalDist - oldest.second
                if (ageMs > 12_000L && spanMeters > 35.0) {
                    rollingWindow.removeFirst()
                } else {
                    break
                }
            }

            val rollingPace = computeBlendedRollingPace(acceptedPt)
            val nowMono = elapsedRealtimeMs()
            val activeDelta = (nowMono - activeSegmentStartRealtimeMs).coerceAtLeast(0L)

            _uiState.value = updatedStateBase.copy(
                currentLocation = acceptedPt,
                routePoints = newRoute,
                startPoint = newStart,
                lapDistanceMeters = newLapDist,
                lapElevationGainMeters = updatedStateBase.lapElevationGainMeters + elevDelta,
                totalDistanceMeters = newTotalDist,
                totalElevationGainMeters = updatedStateBase.totalElevationGainMeters + elevDelta,
                rollingPaceSecondsPerKm = rollingPace,
                totalElapsedMs = accumulatedTotalBeforeActiveMs + activeDelta,
                lapElapsedMs = accumulatedLapBeforeActiveMs + activeDelta
            )
        }
    }

    private fun computeBlendedRollingPace(latestPoint: TrackPoint): Double? {
        val rawSecPerKm = if (rollingWindow.size >= 2) {
            val oldest = rollingWindow.first()
            val newest = rollingWindow.last()
            val distMeters = newest.second - oldest.second
            val timeMs = pointSpanMs(oldest.first, newest.first)
            if (timeMs >= 10_000L && distMeters >= 15.0) {
                (timeMs / 1000.0) / (distMeters / 1000.0)
            } else {
                null
            }
        } else {
            null
        }

        val effective = rawSecPerKm ?: run {
            val speed = latestPoint.speedMps
            if (speed != null && speed > 0.8f) {
                (1000.0 / speed).coerceAtMost(1800.0)
            } else {
                null
            }
        }

        return effective?.let { sec ->
            round(sec / 5.0) * 5.0
        }
    }

    private fun pointSpanMs(older: TrackPoint, newer: TrackPoint): Long {
        val oMono = older.elapsedRealtimeNanos?.takeIf { it > 0L }
        val nMono = newer.elapsedRealtimeNanos?.takeIf { it > 0L }
        return if (oMono != null && nMono != null && nMono >= oMono) {
            (nMono - oMono) / 1_000_000L
        } else {
            (newer.timestampMs - older.timestampMs).coerceAtLeast(0L)
        }
    }

    private fun buildSnapshotLocked(
        state: RunUiState,
        accumulatedTotalMs: Long,
        accumulatedLapMs: Long
    ): ActiveRunSnapshot = ActiveRunSnapshot(
        status = state.status,
        runStartWallMs = runStartWallMs,
        currentLapStartWallMs = currentLapStartWallMs,
        accumulatedTotalMs = accumulatedTotalMs,
        accumulatedLapMs = accumulatedLapMs,
        currentLapNumber = state.currentLapNumber,
        currentSegmentIndex = currentSegmentIndex,
        lapDistanceMeters = state.lapDistanceMeters,
        lapElevationGainMeters = state.lapElevationGainMeters,
        totalDistanceMeters = state.totalDistanceMeters,
        totalElevationGainMeters = state.totalElevationGainMeters,
        startPoint = state.startPoint,
        routePoints = state.routePoints,
        completedLaps = state.completedLaps
    )

    private fun persistActiveSnapshot(snapshot: ActiveRunSnapshot) {
        val store = historyStore ?: return
        ioScope.launch {
            ioMutex.withLock { store.saveActiveSnapshot(snapshot) }
        }
    }
}
