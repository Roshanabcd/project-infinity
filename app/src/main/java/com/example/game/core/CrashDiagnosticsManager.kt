package com.example.game.core

import com.example.BuildConfig
import com.example.game.engine.PerformanceStabilitySpec
import com.example.game.gltf.MiniJsonParser
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Phase 3.3.4-R7: Strictly 100% offline local crash diagnostics & graceful recovery manager.
 *
 * - Captures fatal uncaught exceptions (chained cleanly with the system default handler)
 *   and recoverable subsystem errors (OpenGL, OOM texture fallback, audio, world streaming,
 *   physics/simulation) into bounded local JSON storage (`filesDir/crash_reports/`).
 * - Tracks clean vs unclean session exits to detect repeated crash loops (`>= 2` consecutive
 *   unclean exits) so the next launch can automatically recommend/apply safe `LOW` graphics
 *   recovery WITHOUT touching or deleting any saved game files.
 * - Zero network usage / zero `INTERNET` permission and zero external serialization dependencies.
 */
data class LocalCrashReport(
    val timestampMs: Long,
    val revision: String,
    val fatal: Boolean,
    val subsystem: String,
    val threadName: String,
    val exceptionType: String,
    val message: String,
    val context: String,
    val stackTrace: String
)

data class CrashDiagnosticsSnapshot(
    val reportCount: Int = 0,
    val consecutiveUncleanExits: Int = 0,
    val safeModeRecommended: Boolean = false,
    val safeModeApplied: Boolean = false,
    val lastReportSummary: String? = null,
    val recoveryBanner: String? = null
)

class CrashDiagnosticsManager(
    private val storageDir: File?,
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) {
    private val lock = Any()
    private val handlerInstalled = AtomicBoolean(false)
    private val lastRecoverableLogMs = AtomicLong(0L)
    private var previousDefaultHandler: Thread.UncaughtExceptionHandler? = null

    private val reports = ArrayList<LocalCrashReport>(PerformanceStabilitySpec.MAX_STORED_CRASH_REPORTS)
    private var consecutiveUncleanExits: Int = 0
    private var safeModeApplied: Boolean = false
    private var recoveryBanner: String? = null
    private var sessionActive: Boolean = false

    private val reportFile: File?
        get() = storageDir?.let { File(it, PerformanceStabilitySpec.CRASH_LOG_RELATIVE_PATH) }

    private val sessionFile: File?
        get() = storageDir?.let { File(it, PerformanceStabilitySpec.SESSION_STATE_RELATIVE_PATH) }

    init {
        loadPersistedState()
    }

    /**
     * Marks the start of a new app session. If the previous session did not record
     * a clean shutdown, increments [consecutiveUncleanExits] and prepares a recovery banner.
     */
    fun beginSession(): CrashDiagnosticsSnapshot {
        synchronized(lock) {
            val prevWasUnclean = readPreviousUncleanFlagLocked()
            if (prevWasUnclean) {
                consecutiveUncleanExits = (consecutiveUncleanExits + 1).coerceAtMost(99)
                recoveryBanner = if (consecutiveUncleanExits >= PerformanceStabilitySpec.CRASH_LOOP_THRESHOLD) {
                    "Recovered from repeated unexpected closures · Safe Low graphics mode enabled (saves preserved)"
                } else {
                    "Recovered from previous unexpected closure · Diagnostics saved locally"
                }
            } else {
                consecutiveUncleanExits = 0
                recoveryBanner = null
            }
            sessionActive = true
            persistSessionStateLocked(uncleanFlag = true)
            return snapshotLocked()
        }
    }

    /**
     * Marks a clean lifecycle pause/exit so normal process kills after backgrounding
     * are NOT misclassified as crash loops.
     */
    fun markCleanPauseOrExit() {
        synchronized(lock) {
            sessionActive = false
            persistSessionStateLocked(uncleanFlag = false)
        }
    }

    /**
     * Resumes active session tracking when returning to the foreground.
     */
    fun markSessionResumed() {
        synchronized(lock) {
            sessionActive = true
            persistSessionStateLocked(uncleanFlag = true)
        }
    }

    fun markSafeModeApplied() {
        synchronized(lock) {
            safeModeApplied = true
        }
    }

    fun dismissRecoveryBanner() {
        synchronized(lock) {
            recoveryBanner = null
        }
    }

    /**
     * Installs a chained [Thread.UncaughtExceptionHandler] once per manager instance.
     * Records the fatal crash locally before delegating to the prior default handler.
     */
    fun installUncaughtExceptionHandler() {
        if (!handlerInstalled.compareAndSet(false, true)) return
        previousDefaultHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                recordCrashInternal(
                    fatal = true,
                    subsystem = "UNCAUGHT",
                    threadName = thread.name,
                    throwable = throwable,
                    context = "Unhandled exception on thread ${thread.name}"
                )
            } catch (_: Throwable) {
                // Never throw from crash logger
            } finally {
                previousDefaultHandler?.uncaughtException(thread, throwable)
            }
        }
    }

    /**
     * Restores the original uncaught exception handler (useful for tests & clean teardown).
     */
    fun uninstallUncaughtExceptionHandler() {
        if (!handlerInstalled.compareAndSet(true, false)) return
        Thread.setDefaultUncaughtExceptionHandler(previousDefaultHandler)
        previousDefaultHandler = null
    }

    /**
     * Records a non-fatal recoverable subsystem fault (e.g., GL error, texture OOM fallback,
     * audio track failure, or simulation guard) with rate-limiting to avoid disk spam.
     * Returns true if the report was recorded (false if throttled).
     */
    fun recordRecoverableError(
        subsystem: String,
        throwable: Throwable,
        context: String = "",
        bypassRateLimit: Boolean = false
    ): Boolean {
        val now = clockMs()
        if (!bypassRateLimit) {
            val prev = lastRecoverableLogMs.get()
            if (now - prev < PerformanceStabilitySpec.RECOVERABLE_ERROR_MIN_INTERVAL_MS) {
                return false
            }
            lastRecoverableLogMs.set(now)
        }
        recordCrashInternal(
            fatal = false,
            subsystem = subsystem,
            threadName = Thread.currentThread().name,
            throwable = throwable,
            context = context
        )
        return true
    }

    /**
     * Explicitly records a fatal crash (also testable directly in pure-JVM tests).
     */
    fun recordFatalCrash(
        subsystem: String,
        throwable: Throwable,
        context: String = "",
        threadName: String = Thread.currentThread().name
    ) {
        recordCrashInternal(
            fatal = true,
            subsystem = subsystem,
            threadName = threadName,
            throwable = throwable,
            context = context
        )
    }

    fun getReports(): List<LocalCrashReport> = synchronized(lock) { reports.toList() }

    fun snapshot(): CrashDiagnosticsSnapshot = synchronized(lock) { snapshotLocked() }

    fun clearReports() {
        synchronized(lock) {
            reports.clear()
            consecutiveUncleanExits = 0
            safeModeApplied = false
            recoveryBanner = null
            persistReportsLocked()
            persistSessionStateLocked(uncleanFlag = sessionActive)
        }
    }

    private fun recordCrashInternal(
        fatal: Boolean,
        subsystem: String,
        threadName: String,
        throwable: Throwable,
        context: String
    ) {
        val sw = StringWriter()
        throwable.printStackTrace(PrintWriter(sw))
        val rawTrace = sw.toString()
        val boundedTrace = if (rawTrace.length > PerformanceStabilitySpec.MAX_STACK_TRACE_CHARS) {
            rawTrace.substring(0, PerformanceStabilitySpec.MAX_STACK_TRACE_CHARS)
        } else {
            rawTrace
        }
        val entry = LocalCrashReport(
            timestampMs = clockMs(),
            revision = BuildConfig.BUILD_REVISION,
            fatal = fatal,
            subsystem = subsystem,
            threadName = threadName,
            exceptionType = throwable::class.java.simpleName.ifEmpty { "Throwable" },
            message = throwable.message?.take(240) ?: "",
            context = context.take(240),
            stackTrace = boundedTrace
        )

        synchronized(lock) {
            reports.add(entry)
            while (reports.size > PerformanceStabilitySpec.MAX_STORED_CRASH_REPORTS) {
                reports.removeAt(0)
            }
            if (fatal) {
                persistSessionStateLocked(uncleanFlag = true)
            }
            persistReportsLocked()
        }
    }

    private fun snapshotLocked(): CrashDiagnosticsSnapshot {
        val latest = reports.lastOrNull()
        val summary = latest?.let { r ->
            val kind = if (r.fatal) "FATAL" else "RECOVERED"
            "[$kind · ${r.subsystem}] ${r.exceptionType}: ${r.message.ifBlank { r.context }}"
        }
        return CrashDiagnosticsSnapshot(
            reportCount = reports.size,
            consecutiveUncleanExits = consecutiveUncleanExits,
            safeModeRecommended = consecutiveUncleanExits >= PerformanceStabilitySpec.CRASH_LOOP_THRESHOLD,
            safeModeApplied = safeModeApplied,
            lastReportSummary = summary,
            recoveryBanner = recoveryBanner
        )
    }

    @Suppress("UNCHECKED_CAST")
    private fun loadPersistedState() {
        val file = reportFile ?: return
        if (!file.exists()) return
        try {
            val root = MiniJsonParser(file.readText(Charsets.UTF_8)).parseValue() as? Map<String, Any?> ?: return
            val arr = root["reports"] as? List<Any?> ?: return
            synchronized(lock) {
                reports.clear()
                for (item in arr) {
                    val o = item as? Map<String, Any?> ?: continue
                    reports.add(
                        LocalCrashReport(
                            timestampMs = (o["timestampMs"] as? Number)?.toLong() ?: 0L,
                            revision = (o["revision"] as? String) ?: "",
                            fatal = (o["fatal"] as? Boolean) ?: false,
                            subsystem = (o["subsystem"] as? String) ?: "UNKNOWN",
                            threadName = (o["threadName"] as? String) ?: "",
                            exceptionType = (o["exceptionType"] as? String) ?: "Throwable",
                            message = (o["message"] as? String) ?: "",
                            context = (o["context"] as? String) ?: "",
                            stackTrace = (o["stackTrace"] as? String) ?: ""
                        )
                    )
                }
                while (reports.size > PerformanceStabilitySpec.MAX_STORED_CRASH_REPORTS) {
                    reports.removeAt(0)
                }
            }
        } catch (_: Throwable) {
            // Corrupt crash log must never prevent app startup
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun readPreviousUncleanFlagLocked(): Boolean {
        val file = sessionFile ?: return false
        if (!file.exists()) return false
        return try {
            val o = MiniJsonParser(file.readText(Charsets.UTF_8)).parseValue() as? Map<String, Any?> ?: return false
            consecutiveUncleanExits = ((o["consecutiveUncleanExits"] as? Number)?.toInt() ?: 0).coerceAtLeast(0)
            (o["uncleanExit"] as? Boolean) ?: false
        } catch (_: Throwable) {
            false
        }
    }

    private fun persistReportsLocked() {
        val file = reportFile ?: return
        try {
            file.parentFile?.mkdirs()
            val serialized = buildString {
                appendLine("{")
                appendLine("  \"schemaVersion\": ${PerformanceStabilitySpec.SCHEMA_VERSION},")
                appendLine("  \"specId\": \"${escapeJson(PerformanceStabilitySpec.SPEC_ID)}\",")
                appendLine("  \"reports\": [")
                for (i in reports.indices) {
                    val r = reports[i]
                    val comma = if (i < reports.lastIndex) "," else ""
                    appendLine("    {")
                    appendLine("      \"timestampMs\": ${r.timestampMs},")
                    appendLine("      \"revision\": \"${escapeJson(r.revision)}\",")
                    appendLine("      \"fatal\": ${r.fatal},")
                    appendLine("      \"subsystem\": \"${escapeJson(r.subsystem)}\",")
                    appendLine("      \"threadName\": \"${escapeJson(r.threadName)}\",")
                    appendLine("      \"exceptionType\": \"${escapeJson(r.exceptionType)}\",")
                    appendLine("      \"message\": \"${escapeJson(r.message)}\",")
                    appendLine("      \"context\": \"${escapeJson(r.context)}\",")
                    appendLine("      \"stackTrace\": \"${escapeJson(r.stackTrace)}\"")
                    appendLine("    }$comma")
                }
                appendLine("  ]")
                append("}")
            }
            atomicWriteText(file, serialized)
        } catch (_: Throwable) {
            // Never crash while writing diagnostics
        }
    }

    private fun persistSessionStateLocked(uncleanFlag: Boolean) {
        val file = sessionFile ?: return
        try {
            file.parentFile?.mkdirs()
            val serialized = buildString {
                appendLine("{")
                appendLine("  \"uncleanExit\": $uncleanFlag,")
                appendLine("  \"consecutiveUncleanExits\": $consecutiveUncleanExits,")
                appendLine("  \"updatedAtMs\": ${clockMs()},")
                appendLine("  \"revision\": \"${escapeJson(BuildConfig.BUILD_REVISION)}\"")
                append("}")
            }
            atomicWriteText(file, serialized)
        } catch (_: Throwable) {
            // Best-effort offline session state
        }
    }

    private fun escapeJson(s: String): String = buildString(s.length + 16) {
        for (ch in s) {
            when (ch) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                '\b' -> append("\\b")
                '\u000C' -> append("\\f")
                else -> if (ch.code < 0x20) {
                    append("\\u%04x".format(ch.code))
                } else {
                    append(ch)
                }
            }
        }
    }

    private fun atomicWriteText(target: File, content: String) {
        val tmp = File(target.parentFile, "${target.name}.tmp")
        tmp.writeText(content, Charsets.UTF_8)
        if (!tmp.renameTo(target)) {
            target.writeText(content, Charsets.UTF_8)
            tmp.delete()
        }
    }
}
