package com.personal.runtracker.data

import com.personal.runtracker.model.ActiveRunSnapshot
import com.personal.runtracker.model.GoalType
import com.personal.runtracker.model.LapRecord
import com.personal.runtracker.model.RunGoal
import com.personal.runtracker.model.RunStatus
import com.personal.runtracker.model.SavedRun
import com.personal.runtracker.model.TrackPoint
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

class RunHistoryStore(private val storageFile: File) {

    private val activeSnapshotFile: File
        get() = File(storageFile.parentFile ?: File("."), "active_run.json")
    private val backupFile: File
        get() = File(storageFile.parentFile ?: File("."), "${storageFile.name}.bak")

    fun loadAll(): List<SavedRun> {
        if (!storageFile.exists()) return emptyList()
        val primary = runCatching { parseRuns(storageFile.readText()) }.getOrNull()
        if (primary != null) return primary
        // Main file is corrupt/unreadable: recover from the last known-good backup.
        return runCatching {
            if (!backupFile.exists()) emptyList()
            else parseRuns(backupFile.readText())
        }.getOrDefault(emptyList())
    }

    private fun parseRuns(raw: String): List<SavedRun> {
        if (raw.isBlank()) return emptyList()
        val array = JSONArray(raw)
        return buildList {
            for (i in 0 until array.length()) {
                // Skip an individual malformed run instead of losing the whole history.
                runCatching { add(parseRun(array.getJSONObject(i))) }
            }
        }.sortedByDescending { it.startedAtMs }
    }

    fun saveRun(run: SavedRun): List<SavedRun> {
        val updated = (listOf(run) + loadAll().filterNot { it.id == run.id })
            .sortedByDescending { it.startedAtMs }
        persist(updated)
        return updated
    }

    fun deleteRun(id: String): List<SavedRun> {
        val updated = loadAll().filterNot { it.id == id }
        persist(updated)
        return updated
    }

    fun saveActiveSnapshot(snapshot: ActiveRunSnapshot) {
        val obj = JSONObject().apply {
            put("status", snapshot.status.name)
            put("runStartWallMs", snapshot.runStartWallMs)
            put("currentLapStartWallMs", snapshot.currentLapStartWallMs)
            put("accumulatedTotalMs", snapshot.accumulatedTotalMs)
            put("accumulatedLapMs", snapshot.accumulatedLapMs)
            put("currentLapNumber", snapshot.currentLapNumber)
            put("currentSegmentIndex", snapshot.currentSegmentIndex)
            put("lapDistanceMeters", snapshot.lapDistanceMeters)
            put("lapElevationGainMeters", snapshot.lapElevationGainMeters)
            put("totalDistanceMeters", snapshot.totalDistanceMeters)
            put("totalElevationGainMeters", snapshot.totalElevationGainMeters)
            snapshot.startPoint?.let { put("startPoint", serializePoint(it)) }
            put("laps", serializeLaps(snapshot.completedLaps))
            put("routePoints", serializePoints(snapshot.routePoints))
            snapshot.goal?.let { put("goal", serializeGoal(it)) }
            put("goalReached", snapshot.goalReached)
            put("autoPaused", snapshot.autoPaused)
        }
        writeAtomic(activeSnapshotFile, obj.toString())
    }

    fun loadActiveSnapshot(): ActiveRunSnapshot? {
        val file = activeSnapshotFile
        if (!file.exists()) return null
        return runCatching {
            val raw = file.readText()
            if (raw.isBlank()) return null
            val obj = JSONObject(raw)
            val status = RunStatus.valueOf(obj.getString("status"))
            ActiveRunSnapshot(
                status = status,
                runStartWallMs = obj.getLong("runStartWallMs"),
                currentLapStartWallMs = obj.getLong("currentLapStartWallMs"),
                accumulatedTotalMs = obj.getLong("accumulatedTotalMs"),
                accumulatedLapMs = obj.getLong("accumulatedLapMs"),
                currentLapNumber = obj.optInt("currentLapNumber", 1),
                currentSegmentIndex = obj.optInt("currentSegmentIndex", 0),
                lapDistanceMeters = obj.optDouble("lapDistanceMeters", 0.0),
                lapElevationGainMeters = obj.optDouble("lapElevationGainMeters", 0.0),
                totalDistanceMeters = obj.optDouble("totalDistanceMeters", 0.0),
                totalElevationGainMeters = obj.optDouble("totalElevationGainMeters", 0.0),
                startPoint = if (obj.has("startPoint")) parsePoint(obj.getJSONObject("startPoint")) else null,
                routePoints = parsePoints(obj.optJSONArray("routePoints") ?: JSONArray()),
                completedLaps = parseLaps(obj.optJSONArray("laps") ?: JSONArray()),
                goal = obj.optJSONObject("goal")?.let { parseGoal(it) },
                goalReached = obj.optBoolean("goalReached", false),
                autoPaused = obj.optBoolean("autoPaused", false)
            )
        }.getOrNull()
    }

    fun clearActiveSnapshot() {
        runCatching {
            if (activeSnapshotFile.exists()) {
                activeSnapshotFile.delete()
            }
        }
    }

    private fun persist(runs: List<SavedRun>) {
        val array = JSONArray()
        runs.forEach { array.put(serializeRun(it)) }
        val content = array.toString()
        writeAtomic(storageFile, content)
        // Keep a last-known-good copy for corruption recovery; failure here is non-fatal.
        runCatching { writeAtomic(backupFile, content) }
    }

    private fun writeAtomic(target: File, content: String) {
        val parent = target.parentFile
        parent?.mkdirs()
        val tmp = File(parent, "${target.name}.tmp")
        try {
            FileOutputStream(tmp).use { fos ->
                fos.write(content.toByteArray(Charsets.UTF_8))
                fos.flush()
                fos.fd.sync()
            }
            if (!tmp.renameTo(target)) {
                if (target.exists()) target.delete()
                if (!tmp.renameTo(target)) {
                    target.writeText(content, Charsets.UTF_8)
                    tmp.delete()
                }
            }
        } catch (t: Throwable) {
            tmp.delete()
            throw t
        }
    }

    private fun serializeRun(run: SavedRun): JSONObject = JSONObject().apply {
        put("id", run.id)
        put("startedAtMs", run.startedAtMs)
        put("finishedAtMs", run.finishedAtMs)
        put("totalDistanceMeters", run.totalDistanceMeters)
        put("totalDurationMs", run.totalDurationMs)
        put("totalElevationGainMeters", run.totalElevationGainMeters)
        put("laps", serializeLaps(run.laps))
        put("routePoints", serializePoints(run.routePoints))
        run.goal?.let { put("goal", serializeGoal(it)) }
        put("goalReached", run.goalReached)
    }

    private fun serializeGoal(goal: RunGoal): JSONObject = JSONObject().apply {
        put("type", goal.type.name)
        put("targetMeters", goal.targetMeters)
        put("targetDurationMs", goal.targetDurationMs)
    }

    private fun parseGoal(obj: JSONObject): RunGoal = RunGoal(
        type = RunStatusSafe.goalType(obj.optString("type", GoalType.NONE.name)),
        targetMeters = obj.optDouble("targetMeters", 5000.0),
        targetDurationMs = obj.optLong("targetDurationMs", 30 * 60 * 1000L)
    )

    private fun serializeLaps(laps: List<LapRecord>): JSONArray = JSONArray().apply {
        laps.forEach { lap ->
            put(JSONObject().apply {
                put("lapNumber", lap.lapNumber)
                put("distanceMeters", lap.distanceMeters)
                put("durationMs", lap.durationMs)
                put("elevationGainMeters", lap.elevationGainMeters)
                put("startTimeMs", lap.startTimeMs)
                put("endTimeMs", lap.endTimeMs)
            })
        }
    }

    private fun serializePoints(points: List<TrackPoint>): JSONArray = JSONArray().apply {
        points.forEach { put(serializePoint(it)) }
    }

    private fun serializePoint(pt: TrackPoint): JSONObject = JSONObject().apply {
        put("lat", pt.latitude)
        put("lon", pt.longitude)
        pt.altitudeMeters?.let { put("alt", it) }
        put("ts", pt.timestampMs)
        put("acc", pt.accuracyMeters.toDouble())
        pt.speedMps?.let { put("spd", it.toDouble()) }
        put("lap", pt.lapNumber)
        put("seg", pt.segmentIndex)
        pt.bearingDeg?.let { put("brg", it.toDouble()) }
        pt.elapsedRealtimeNanos?.let { put("erns", it) }
    }

    private fun parseRun(obj: JSONObject): SavedRun = SavedRun(
        id = obj.getString("id"),
        startedAtMs = obj.getLong("startedAtMs"),
        finishedAtMs = obj.getLong("finishedAtMs"),
        totalDistanceMeters = obj.getDouble("totalDistanceMeters"),
        totalDurationMs = obj.getLong("totalDurationMs"),
        totalElevationGainMeters = obj.optDouble("totalElevationGainMeters", 0.0),
        laps = parseLaps(obj.optJSONArray("laps") ?: JSONArray()),
        routePoints = parsePoints(obj.optJSONArray("routePoints") ?: JSONArray()),
        goal = obj.optJSONObject("goal")?.let { parseGoal(it) },
        goalReached = obj.optBoolean("goalReached", false)
    )

    private fun parseLaps(lapsArray: JSONArray): List<LapRecord> = buildList {
        for (i in 0 until lapsArray.length()) {
            val l = lapsArray.getJSONObject(i)
            add(
                LapRecord(
                    lapNumber = l.getInt("lapNumber"),
                    distanceMeters = l.getDouble("distanceMeters"),
                    durationMs = l.getLong("durationMs"),
                    elevationGainMeters = l.optDouble("elevationGainMeters", 0.0),
                    startTimeMs = l.getLong("startTimeMs"),
                    endTimeMs = l.getLong("endTimeMs")
                )
            )
        }
    }

    private fun parsePoints(ptsArray: JSONArray): List<TrackPoint> = buildList {
        for (i in 0 until ptsArray.length()) {
            add(parsePoint(ptsArray.getJSONObject(i)))
        }
    }

    private fun parsePoint(p: JSONObject): TrackPoint = TrackPoint(
        latitude = p.getDouble("lat"),
        longitude = p.getDouble("lon"),
        altitudeMeters = if (p.has("alt")) p.getDouble("alt") else null,
        timestampMs = p.getLong("ts"),
        accuracyMeters = p.optDouble("acc", 10.0).toFloat(),
        speedMps = if (p.has("spd")) p.getDouble("spd").toFloat() else null,
        lapNumber = p.optInt("lap", 1),
        segmentIndex = p.optInt("seg", 0),
        bearingDeg = if (p.has("brg")) p.getDouble("brg").toFloat() else null,
        elapsedRealtimeNanos = if (p.has("erns")) p.getLong("erns") else null
    )

    private object RunStatusSafe {
        fun goalType(raw: String): GoalType = runCatching { GoalType.valueOf(raw) }.getOrDefault(GoalType.NONE)
    }

    companion object {
        fun writeGpxToCache(cacheDir: File, run: SavedRun): File {
            val dir = File(cacheDir, "gpx")
            dir.mkdirs()
            val safeId = run.id.replace(Regex("[^A-Za-z0-9_-]"), "_")
            val target = File(dir, "run_$safeId.gpx")
            val content = toGpx(run)
            val tmp = File(dir, "${target.name}.tmp")
            try {
                FileOutputStream(tmp).use { fos ->
                    fos.write(content.toByteArray(Charsets.UTF_8))
                    fos.flush()
                    fos.fd.sync()
                }
                if (!tmp.renameTo(target)) {
                    if (target.exists()) target.delete()
                    if (!tmp.renameTo(target)) {
                        target.writeText(content, Charsets.UTF_8)
                        tmp.delete()
                    }
                }
            } catch (t: Throwable) {
                tmp.delete()
                throw t
            }
            return target
        }

        fun toGpx(run: SavedRun): String {
            val iso = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("UTC")
            }
            return buildString {
                appendLine("""<?xml version="1.0" encoding="UTF-8"?>""")
                appendLine("""<gpx version="1.1" creator="StravaAlternative">""")
                appendLine("  <trk>")
                appendLine("    <name>Run ${iso.format(Date(run.startedAtMs))}</name>")
                var currentSegment: Int? = null
                run.routePoints.forEach { pt ->
                    if (currentSegment != pt.segmentIndex) {
                        if (currentSegment != null) {
                            appendLine("    </trkseg>")
                        }
                        appendLine("    <trkseg>")
                        currentSegment = pt.segmentIndex
                    }
                    append("""      <trkpt lat="${pt.latitude}" lon="${pt.longitude}">""")
                    if (pt.altitudeMeters != null) {
                        append("<ele>${pt.altitudeMeters}</ele>")
                    }
                    append("<time>${iso.format(Date(pt.timestampMs))}</time>")
                    appendLine("</trkpt>")
                }
                if (currentSegment != null) {
                    appendLine("    </trkseg>")
                }
                appendLine("  </trk>")
                appendLine("</gpx>")
            }
        }
    }
}
