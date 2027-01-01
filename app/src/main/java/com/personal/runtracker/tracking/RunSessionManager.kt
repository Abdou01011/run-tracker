package com.personal.runtracker.tracking

import com.personal.runtracker.data.RunHistoryStore
import com.personal.runtracker.model.ActiveRunSnapshot
import com.personal.runtracker.model.LapRecord
import com.personal.runtracker.model.RunEvent
import com.personal.runtracker.model.RunStatus
import com.personal.runtracker.model.RunUiState
import com.personal.runtracker.model.SavedRun
import com.personal.runtracker.model.TrackPoint
import com.personal.runtracker.settings.AppSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID
import kotlin.math.round

/**
 * Thread-safe run session state machine shared by the foreground GPS service and Compose UI.
 *
 * Beyond recording distance/laps it also handles goal tracking, auto-lap, auto-pause and
 * emits one-shot [RunEvent]s for audio cues.
 */
class RunSessionManager(
    private val historyStore: RunHistoryStore? = null,
    private val nowMs: () -> Long = { System.currentTimeMillis() },
    private val elapsedRealtimeMs: () -> Long = { System.nanoTime() / 1_000_000L },
    private val settingsProvider: () -> AppSettings = { AppSettings() }
) {
    private val lock = Any()
    // Single-lane IO so snapshot writes, history saves and clears are applied in launch order.
    @OptIn(ExperimentalCoroutinesApi::class)
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
    private val ioMutex = Mutex()
    // Mutex guarding the activeRun state machine against concurrent transitions
    // (start/pause/resume/stop) racing across service and UI threads (CWE-362 fix).
    private val activeRunMutex = Mutex()
    private val trackFilter = GpsTrackFilter()
    private val rollingWindow = ArrayDeque<Pair<TrackPoint, Double>>() // (point, cumulativeDistMeters)

    private var runStartWallMs: Long = 0L
    private var currentLapStartWallMs: Long = 0L
    private var activeSegmentStartRealtimeMs: Long = 0L
    private var currentSegmentIndex: Int = 0
    private var lastSnapshotSaveRealtimeMs: Long = 0L

    private var accumulatedTotalBeforeActiveMs: Long = 0L
    private var accumulatedLapBeforeActiveMs: Long = 0L

    private var stationarySinceMonoMs: Long? = null
    private var movingSinceMonoMs: Long? = null
    private var lastRawFix: TrackPoint? = null

    private val _uiState = MutableStateFlow(RunUiState())
    val uiState: StateFlow<RunUiState> = _uiState.asStateFlow()

    private val _events = MutableSharedFlow<RunEvent>(extraBufferCapacity = 16)
    val events: SharedFlow<RunEvent> = _events.asSharedFlow()

    init {
        if (historyStore != null) {
            ioScope.launch {
                val runs = runCatching {
                    ioMutex.withLock { historyStore.loadAll() }
                }.getOrNull() ?: return@launch
                synchronized(lock) {
                    _uiState.value = _uiState.value.copy(savedRuns = runs)
                }
            }
        }
    }

    private fun emitEvent(event: RunEvent) {
        _events.tryEmit(event)
    }

    /**
     * Loads the persisted active run synchronously. Application.onCreate calls this before any
     * Activity or Service starts, so a sticky service restart always sees the restored status.
     */
    fun restoreActiveRunIfPresent() {
        val store = historyStore ?: return
        val snapshot = runCatching { store.loadActiveSnapshot() }.getOrNull() ?: return
        synchronized(lock) {
            if (_uiState.value.status != RunStatus.IDLE) return
            if (snapshot.status != RunStatus.RECORDING && snapshot.status != RunStatus.PAUSED) {
                return
            }
            trackFilter.reset()
            rollingWindow.clear()
            runStartWallMs = snapshot.runStartWallMs
            currentLapStartWallMs = snapshot.currentLapStartWallMs
            accumulatedTotalBeforeActiveMs = snapshot.accumulatedTotalMs
            accumulatedLapBeforeActiveMs = snapshot.accumulatedLapMs
            currentSegmentIndex = snapshot.currentSegmentIndex
            activeSegmentStartRealtimeMs = elapsedRealtimeMs()
            stationarySinceMonoMs = null
            movingSinceMonoMs = null
            lastRawFix = null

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
                rollingSpeedMps = null,
                totalDistanceMeters = snapshot.totalDistanceMeters,
                totalElapsedMs = snapshot.accumulatedTotalMs,
                totalElevationGainMeters = snapshot.totalElevationGainMeters,
                completedLaps = snapshot.completedLaps,
                goal = snapshot.goal,
                goalReached = snapshot.goalReached,
                autoPaused = false
            )
        }
    }

    fun loadHistory() {
        val store = historyStore ?: return
        ioScope.launch {
            val runs = runCatching {
                ioMutex.withLock { store.loadAll() }
            }.getOrNull() ?: return@launch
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
            val deleted = runCatching {
                ioMutex.withLock { store.deleteRun(id) }
            }
            if (deleted.isSuccess) {
                synchronized(lock) {
                    _uiState.value = _uiState.value.copy(savedRuns = deleted.getOrDefault(emptyList()))
                }
            } else {
                // Restore the UI list from disk so a failed delete does not look successful.
                val runs = runCatching {
                    ioMutex.withLock { store.loadAll() }
                }.getOrNull() ?: return@launch
                synchronized(lock) {
                    _uiState.value = _uiState.value.copy(savedRuns = runs)
                }
            }
        }
    }

    suspend fun startRun(): ActiveRunSnapshot? {
        return activeRunMutex.withLock {
            val currentStatus = _uiState.value.status
            if (currentStatus == RunStatus.RECORDING || currentStatus == RunStatus.PAUSED) {
                return@withLock null
            }
            val settings = settingsProvider()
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
            stationarySinceMonoMs = null
            movingSinceMonoMs = null
            lastRawFix = null

            val currentLoc = _uiState.value.currentLocation
            val canSeedStart = currentLoc != null &&
                currentLoc.accuracyMeters <= 25f &&
                locationAgeMs(currentLoc, nowWall, nowMono) <= START_SEED_MAX_AGE_MS
            val seededPoint = if (canSeedStart) {
                currentLoc!!.copy(lapNumber = 1, segmentIndex = 0)
            } else {
                null
            }
            lastRawFix = seededPoint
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
                rollingSpeedMps = null,
                totalDistanceMeters = 0.0,
                totalElapsedMs = 0L,
                totalElevationGainMeters = 0.0,
                completedLaps = emptyList(),
                goal = settings.goal,
                goalReached = false,
                autoPaused = false
            )
            buildSnapshotLocked(_uiState.value, 0L, 0L)
        }.also { snapshot ->
            if (snapshot != null) persistActiveSnapshot(snapshot)
        }
    }

    suspend fun pauseRun(): ActiveRunSnapshot? {
        val snapshot = activeRunMutex.withLock {
            pauseLocked(elapsedRealtimeMs(), auto = false)
        }
        if (snapshot != null) persistActiveSnapshot(snapshot)
        return snapshot
    }

    suspend fun resumeRun(): ActiveRunSnapshot? {
        val snapshot = activeRunMutex.withLock {
            resumeLocked(elapsedRealtimeMs())
        }
        if (snapshot != null) persistActiveSnapshot(snapshot)
        return snapshot
    }

    private fun pauseLocked(nowMono: Long, auto: Boolean): ActiveRunSnapshot? {
        val state = _uiState.value
        if (state.status != RunStatus.RECORDING) return null
        val delta = (nowMono - activeSegmentStartRealtimeMs).coerceAtLeast(0L)
        accumulatedTotalBeforeActiveMs += delta
        accumulatedLapBeforeActiveMs += delta
        lastSnapshotSaveRealtimeMs = nowMono
        stationarySinceMonoMs = null
        movingSinceMonoMs = null

        val updated = state.copy(
            status = RunStatus.PAUSED,
            totalElapsedMs = accumulatedTotalBeforeActiveMs,
            lapElapsedMs = accumulatedLapBeforeActiveMs,
            rollingPaceSecondsPerKm = null,
            rollingSpeedMps = null,
            autoPaused = auto
        )
        _uiState.value = updated
        return buildSnapshotLocked(updated, accumulatedTotalBeforeActiveMs, accumulatedLapBeforeActiveMs)
    }

    private fun resumeLocked(nowMono: Long): ActiveRunSnapshot? {
        val state = _uiState.value
        if (state.status != RunStatus.PAUSED) return null
        trackFilter.onResume()
        rollingWindow.clear()
        currentSegmentIndex += 1
        activeSegmentStartRealtimeMs = nowMono
        lastSnapshotSaveRealtimeMs = nowMono
        stationarySinceMonoMs = null
        movingSinceMonoMs = null

        val updated = state.copy(status = RunStatus.RECORDING, autoPaused = false)
        _uiState.value = updated
        return buildSnapshotLocked(updated, accumulatedTotalBeforeActiveMs, accumulatedLapBeforeActiveMs)
    }

    /**
     * Completes the current lap, saves it to [RunUiState.completedLaps], and resets the
     * current lap time, pace, and distance to zero while preserving cumulative totals.
     */
    suspend fun recordLap(): ActiveRunSnapshot? {
        val snapshot = activeRunMutex.withLock {
            recordLapLocked(nowMs(), elapsedRealtimeMs())
        }
        if (snapshot != null) persistActiveSnapshot(snapshot)
        return snapshot
    }

    private fun recordLapLocked(nowWall: Long, nowMono: Long): ActiveRunSnapshot? {
        val state = _uiState.value
        if (state.status != RunStatus.RECORDING && state.status != RunStatus.PAUSED) return null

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
        stationarySinceMonoMs = null
        movingSinceMonoMs = null

        val updated = state.copy(
            completedLaps = state.completedLaps + completed,
            currentLapNumber = state.currentLapNumber + 1,
            lapDistanceMeters = 0.0,
            lapElapsedMs = 0L,
            lapElevationGainMeters = 0.0,
            rollingPaceSecondsPerKm = null,
            rollingSpeedMps = null,
            totalElapsedMs = finalTotalMs
        )
        _uiState.value = updated
        emitEvent(RunEvent.LapCompleted(completed))
        return buildSnapshotLocked(updated, finalTotalMs, 0L)
    }

    suspend fun stopRun() {
        var runToPersist: SavedRun? = null
        activeRunMutex.withLock {
            val state = _uiState.value
            if (state.status != RunStatus.RECORDING && state.status != RunStatus.PAUSED) return@withLock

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
                    routePoints = state.routePoints,
                    goal = state.goal,
                    goalReached = state.goalReached
                )
            } else {
                null
            }

            val updatedHistory = if (savedRun != null) {
                listOf(savedRun) + state.savedRuns
            } else {
                state.savedRuns
            }

            stationarySinceMonoMs = null
            movingSinceMonoMs = null
            _uiState.value = state.copy(
                status = RunStatus.FINISHED,
                finishPoint = finish,
                totalElapsedMs = finalTotalMs,
                lapElapsedMs = finalLapMs,
                completedLaps = finalLaps,
                rollingPaceSecondsPerKm = null,
                rollingSpeedMps = null,
                autoPaused = false,
                savedRuns = updatedHistory
            )
            runToPersist = savedRun
            emitEvent(RunEvent.RunFinished(savedRun))
        }

        val store = historyStore ?: return
        val toPersist = runToPersist
        ioScope.launch {
            runCatching {
                ioMutex.withLock {
                    // Persist first: if saving fails, keep the active snapshot so the run can
                    // still be recovered instead of being silently lost.
                    if (toPersist != null) {
                        val saved = store.saveRun(toPersist)
                        synchronized(lock) {
                            _uiState.value = _uiState.value.copy(savedRuns = saved)
                        }
                    }
                    store.clearActiveSnapshot()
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
            stationarySinceMonoMs = null
            movingSinceMonoMs = null
            lastRawFix = null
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
                rollingSpeedMps = null,
                totalDistanceMeters = 0.0,
                totalElapsedMs = 0L,
                totalElevationGainMeters = 0.0,
                completedLaps = emptyList(),
                goal = null,
                goalReached = false,
                autoPaused = false
            )
        }
        val store = historyStore ?: return
        ioScope.launch {
            runCatching {
                ioMutex.withLock { store.clearActiveSnapshot() }
            }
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
            var updated = state.copy(
                totalElapsedMs = totalMs,
                lapElapsedMs = lapMs
            )
            val goal = updated.goal
            if (goal != null && !updated.goalReached && goal.isReached(updated.totalDistanceMeters, totalMs)) {
                updated = updated.copy(goalReached = true)
                emitEvent(RunEvent.GoalReached)
            }
            _uiState.value = updated

            if (historyStore != null && nowMono - lastSnapshotSaveRealtimeMs >= 10_000L) {
                lastSnapshotSaveRealtimeMs = nowMono
                periodicSnapshot = buildSnapshotLocked(updated, totalMs, lapMs)
            }
        }
        periodicSnapshot?.let { persistActiveSnapshot(it) }
    }

    /**
     * Updates the current GPS position for map preview (even when IDLE/PAUSED), and if RECORDING,
     * runs the Kalman/outlier filter to update the route polyline, distance, elevation, and pace.
     */
    fun onLocationUpdate(point: TrackPoint, isHighAccuracyGps: Boolean = true) {
        var snapshotToPersist: ActiveRunSnapshot? = null
        synchronized(lock) {
            val settings = settingsProvider()
            // Raw-to-raw displacement baseline. Kept separate from currentLocation because the
            // map marker switches between filtered and raw points, which would fabricate motion.
            val previousRawFix = lastRawFix
            if (isHighAccuracyGps) {
                lastRawFix = point
            }
            var state = _uiState.value
            if (isHighAccuracyGps || !state.hasGpsLock) {
                state = state.copy(
                    currentLocation = point,
                    currentAccuracyMeters = point.accuracyMeters,
                    hasGpsLock = isHighAccuracyGps && point.accuracyMeters <= 25f
                )
                _uiState.value = state
            }

            // Auto-resume when moving again after an auto-pause.
            if (state.status == RunStatus.PAUSED && state.autoPaused &&
                settings.autoPauseEnabled && isHighAccuracyGps
            ) {
                val nowMono = elapsedRealtimeMs()
                val speed = point.speedMps
                    ?: fallbackSpeedMps(previousRawFix, point)
                    ?: 0f
                if (speed >= AUTO_RESUME_SPEED_MPS) {
                    val since = movingSinceMonoMs ?: nowMono.also { movingSinceMonoMs = it }
                    if (nowMono - since >= AUTO_RESUME_CONFIRM_MS) {
                        val snap = resumeLocked(nowMono)
                        if (snap != null) {
                            snapshotToPersist = snap
                            emitEvent(RunEvent.AutoResumed)
                        }
                        state = _uiState.value
                    } else {
                        return@synchronized
                    }
                } else {
                    movingSinceMonoMs = null
                    return@synchronized
                }
            }

            if (state.status != RunStatus.RECORDING || !isHighAccuracyGps) return@synchronized

            val nowMono = elapsedRealtimeMs()
            val taggedRaw = point.copy(
                lapNumber = state.currentLapNumber,
                segmentIndex = currentSegmentIndex
            )
            val filtered = trackFilter.process(taggedRaw)
            val unusableFix = !filtered.accepted && (
                filtered.rejectionReason == "stale_timestamp" ||
                    filtered.rejectionReason == "non_finite_coords"
            )
            if (unusableFix) return@synchronized

            // A rejected outlier must not contribute distance, but auto-pause still needs to
            // observe the raw fix, otherwise standing still can prevent the pause from arming.
            val acceptedPt = filtered.filteredPoint?.copy(
                lapNumber = state.currentLapNumber,
                segmentIndex = currentSegmentIndex
            )
            if (acceptedPt != null) {
                val base = _uiState.value
                val newStart = base.startPoint ?: acceptedPt
                val newRoute = base.routePoints + acceptedPt
                val segDist = filtered.segmentDistanceMeters
                val elevDelta = filtered.elevationGainDeltaMeters

                val newTotalDist = base.totalDistanceMeters + segDist
                val newLapDist = base.lapDistanceMeters + segDist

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
                val activeDelta = (nowMono - activeSegmentStartRealtimeMs).coerceAtLeast(0L)
                var updated = base.copy(
                    currentLocation = acceptedPt,
                    routePoints = newRoute,
                    startPoint = newStart,
                    lapDistanceMeters = newLapDist,
                    lapElevationGainMeters = base.lapElevationGainMeters + elevDelta,
                    totalDistanceMeters = newTotalDist,
                    totalElevationGainMeters = base.totalElevationGainMeters + elevDelta,
                    rollingPaceSecondsPerKm = rollingPace,
                    rollingSpeedMps = rollingPace?.let { (1000.0 / it).toFloat() } ?: acceptedPt.speedMps,
                    totalElapsedMs = accumulatedTotalBeforeActiveMs + activeDelta,
                    lapElapsedMs = accumulatedLapBeforeActiveMs + activeDelta
                )

                // Goal check (distance goals complete on a fix; duration goals complete on clock ticks).
                val goal = updated.goal
                if (goal != null && !updated.goalReached &&
                    goal.isReached(updated.totalDistanceMeters, updated.totalElapsedMs)
                ) {
                    updated = updated.copy(goalReached = true)
                    emitEvent(RunEvent.GoalReached)
                }

                _uiState.value = updated
            }

            // Auto-pause when stationary for a sustained period. Runs even when the filter drops
            // the fix as stationary deadband (filteredPoint == null), otherwise a standing runner
            // would never arm the pause timer.
            if (settings.autoPauseEnabled) {
                // Prefer the GNSS speed, then raw-fix displacement (so a stopped runner is
                // detected even when the Kalman velocity estimate is still decaying or the fix
                // was rejected as an outlier), then the filtered point's speed as a last resort.
                val speed = point.speedMps
                    ?: fallbackSpeedMps(previousRawFix, point)
                    ?: acceptedPt?.speedMps
                    ?: 0f
                if (speed < AUTO_PAUSE_SPEED_MPS) {
                    val since = stationarySinceMonoMs ?: nowMono.also { stationarySinceMonoMs = it }
                    if (nowMono - since >= AUTO_PAUSE_STATIONARY_MS) {
                        val snap = pauseLocked(nowMono, auto = true)
                        if (snap != null) {
                            snapshotToPersist = snap
                            emitEvent(RunEvent.AutoPaused)
                        }
                        return@synchronized
                    }
                } else if (speed > AUTO_RESUME_SPEED_MPS) {
                    stationarySinceMonoMs = null
                }
            }

            // Auto-lap every configured distance while recording.
            val autoLapMeters = settings.autoLapMeters
            if (settings.lapsEnabled && autoLapMeters != null &&
                _uiState.value.lapDistanceMeters >= autoLapMeters
            ) {
                val snap = recordLapLocked(nowMs(), nowMono)
                if (snap != null) snapshotToPersist = snap
            }
        }
        snapshotToPersist?.let { persistActiveSnapshot(it) }
    }

    /** Fallback when a GNSS fix carries no speed: derive it from the previous fix. */
    private fun fallbackSpeedMps(previous: TrackPoint?, current: TrackPoint): Float? {
        if (previous == null) return null
        val dtMs = pointSpanMs(previous, current)
        if (dtMs <= 0L || dtMs > 5_000L) return null
        val distance = GeoMath.distanceMeters(
            previous.latitude,
            previous.longitude,
            current.latitude,
            current.longitude
        )
        return (distance / (dtMs / 1000.0)).toFloat()
    }

    /** Age of a fix, preferring the monotonic clock and falling back to wall time. */
    private fun locationAgeMs(loc: TrackPoint, nowWallMs: Long, nowMonoMs: Long): Long {
        val locMonoMs = loc.elapsedRealtimeNanos?.takeIf { it > 0L }?.div(1_000_000L)
        val monoAge = locMonoMs?.let { nowMonoMs - it }
        val age = if (monoAge != null && monoAge >= 0L) monoAge else nowWallMs - loc.timestampMs
        return age.coerceAtLeast(0L)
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
        completedLaps = state.completedLaps,
        goal = state.goal,
        goalReached = state.goalReached,
        autoPaused = state.autoPaused
    )

    private fun persistActiveSnapshot(snapshot: ActiveRunSnapshot) {
        val store = historyStore ?: return
        ioScope.launch {
            runCatching {
                ioMutex.withLock { store.saveActiveSnapshot(snapshot) }
            }
        }
    }

    companion object {
        const val AUTO_PAUSE_SPEED_MPS = 0.5f
        const val AUTO_RESUME_SPEED_MPS = 0.9f
        const val AUTO_PAUSE_STATIONARY_MS = 8_000L
        const val AUTO_RESUME_CONFIRM_MS = 3_000L
        private const val START_SEED_MAX_AGE_MS = 10_000L
    }
}