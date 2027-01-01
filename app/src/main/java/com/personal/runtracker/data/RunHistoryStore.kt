package com.personal.runtracker.data

import com.personal.runtracker.model.ActiveRunSnapshot
import com.personal.runtracker.model.GoalType
import com.personal.runtracker.model.LapRecord
import com.personal.runtracker.model.RunGoal
import com.personal.runtracker.model.RunStatus
import com.personal.runtracker.model.SavedRun
import com.personal.runtracker.model.TrackPoint
import com.squareup.moshi.Json
import com.squareup.moshi.JsonAdapter
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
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

    // JSON size limit to prevent DoS via large numeric literals (CVE-2026-59171 mitigation)
    private val MAX_JSON_SIZE_BYTES = 256 * 1024 // 256 KB

    private val moshi: Moshi = Moshi.Builder()
        .add(KotlinJsonAdapterFactory())
        .build()

    private val runListAdapter: JsonAdapter<List<SavedRun>> = moshi.adapter(
        Types.newParameterizedType(List::class.java, SavedRun::class.java)
    )
    private val snapshotAdapter: JsonAdapter<ActiveRunSnapshot> = moshi.adapter(ActiveRunSnapshot::class.java)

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
        // Validate JSON size before parsing to prevent DoS (CVE-2026-59171 mitigation)
        if (raw.toByteArray(Charsets.UTF_8).size > MAX_JSON_SIZE_BYTES) {
            throw SecurityException("JSON payload exceeds maximum allowed size of $MAX_JSON_SIZE_BYTES bytes")
        }
        return runListAdapter.fromJson(raw) ?: emptyList()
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
        val content = snapshotAdapter.toJson(snapshot)
        writeAtomic(activeSnapshotFile, content)
    }

    fun loadActiveSnapshot(): ActiveRunSnapshot? {
        val file = activeSnapshotFile
        if (!file.exists()) return null
        return runCatching {
            val raw = file.readText()
            if (raw.isBlank()) return null
            // Validate JSON size before parsing (CVE-2026-59171 mitigation)
            if (raw.toByteArray(Charsets.UTF_8).size > MAX_JSON_SIZE_BYTES) {
                throw SecurityException("JSON payload exceeds maximum allowed size of $MAX_JSON_SIZE_BYTES bytes")
            }
            snapshotAdapter.fromJson(raw)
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
        // Validate size before serialization to prevent DoS
        // Cap at 1000 runs to prevent unbounded file growth
        val limitedRuns = runs.take(1000)
        val content = runListAdapter.toJson(limitedRuns)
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