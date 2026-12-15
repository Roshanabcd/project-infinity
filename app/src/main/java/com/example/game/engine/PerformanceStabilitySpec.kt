package com.example.game.engine

import com.example.game.settings.FrameRateLimit
import com.example.game.settings.GraphicsQuality
import com.example.game.settings.QualityTier
import kotlin.math.max

/**
 * Phase 3.3.4-R7: Engine-independent performance, device-tier, memory-pressure,
 * adaptive-quality, and precision frame-pacing specification.
 *
 * Mirrors `app/src/main/assets/specs/performance_stability_specs.json` 1:1 so
 * Android (`InfinityEngine`), Linux (Godot 4), and Windows (Godot 4) share
 * identical budgets and degradation rules.
 */
enum class DevicePerformanceTier(
    val id: String,
    val displayName: String,
    val maxRamMb: Long,
    val maxCpuCores: Int,
    val recommendedPreset: GraphicsQuality,
    val recommendedFpsLimit: FrameRateLimit,
    val recommendedNpcDensity: QualityTier,
    val recommendedTrafficDensity: QualityTier,
    val maxResidentCpuSectors: Int,
    val maxResidentGpuSectors: Int,
    val evictCpuCacheAfterGpuUpload: Boolean
) {
    LOW_END(
        id = "LOW_END",
        displayName = "Low-End Device",
        maxRamMb = 4096L,
        maxCpuCores = 4,
        recommendedPreset = GraphicsQuality.LOW,
        recommendedFpsLimit = FrameRateLimit.FPS_30,
        recommendedNpcDensity = QualityTier.LOW,
        recommendedTrafficDensity = QualityTier.LOW,
        maxResidentCpuSectors = 6,
        maxResidentGpuSectors = 10,
        evictCpuCacheAfterGpuUpload = true
    ),
    MID_RANGE(
        id = "MID_RANGE",
        displayName = "Mid-Range Device",
        maxRamMb = 8192L,
        maxCpuCores = 8,
        recommendedPreset = GraphicsQuality.MEDIUM,
        recommendedFpsLimit = FrameRateLimit.FPS_45,
        recommendedNpcDensity = QualityTier.MEDIUM,
        recommendedTrafficDensity = QualityTier.MEDIUM,
        maxResidentCpuSectors = 10,
        maxResidentGpuSectors = 16,
        evictCpuCacheAfterGpuUpload = true
    ),
    HIGH_END(
        id = "HIGH_END",
        displayName = "High-End / Desktop",
        maxRamMb = 16384L,
        maxCpuCores = 16,
        recommendedPreset = GraphicsQuality.HIGH,
        recommendedFpsLimit = FrameRateLimit.FPS_60,
        recommendedNpcDensity = QualityTier.HIGH,
        recommendedTrafficDensity = QualityTier.HIGH,
        maxResidentCpuSectors = 16,
        maxResidentGpuSectors = 24,
        evictCpuCacheAfterGpuUpload = false
    )
}

enum class MemoryPressureLevel(
    val label: String,
    val minThrottleLevel: Int
) {
    NORMAL("Normal", 0),
    WARNING("Elevated", 2),
    CRITICAL("Critical", 4)
}

data class DeviceHardwareProfile(
    val totalRamMb: Long,
    val cpuCores: Int,
    val isLowRamDevice: Boolean = false,
    val displayRefreshHz: Float = 60f
)

data class AdaptiveLevelSpec(
    val level: Int,
    val label: String,
    val renderScaleMultiplier: Float,
    val shadowDistanceMultiplier: Float,
    val lodBiasMeters: Float,
    val vegetationDensityMultiplier: Float,
    val postFxScale: Float,
    val shadowPassStride: Int
)

object PerformanceStabilitySpec {
    const val SCHEMA_VERSION = 1
    const val SPEC_ID = "performance_stability_v1"
    const val REVISION = "PHASE-3.3.4-R7"

    // Frame pacing constants (mirroring JSON)
    const val DT_MIN_SECONDS = 0.001f
    const val DT_MAX_SECONDS = 0.05f
    const val HYBRID_SLEEP_RESERVE_MS = 1.8
    const val JANK_SPIKE_MULTIPLIER = 1.5f
    const val SEVERE_FREEZE_THRESHOLD_MS = 100.0f
    const val SAMPLE_WINDOW_FRAMES = 60

    // Adaptive quality & memory constants (mirroring JSON)
    const val MAX_THROTTLE_LEVEL = 4
    const val STEP_UP_SLOW_FRAMES_THRESHOLD = 12
    const val STEP_DOWN_SMOOTH_FRAMES_THRESHOLD = 40
    const val FBO_RESIZE_COOLDOWN_SECONDS = 2.0f
    const val SHADOW_PASS_STRIDE_THROTTLE_LEVEL = 3

    const val WARNING_HEAP_USAGE_RATIO = 0.75f
    const val CRITICAL_HEAP_USAGE_RATIO = 0.85f
    const val STREAMING_MOVEMENT_HYSTERESIS_METERS = 3.5f
    const val ON_FOOT_VEHICLE_COLLIDER_RADIUS_METERS = 48.0f
    const val DIAGNOSTICS_REFRESH_INTERVAL_FRAMES = 10
    const val AUDIO_COLLISION_CACHED_TIERS = 3

    // Crash diagnostics constants (mirroring JSON)
    const val CRASH_LOG_RELATIVE_PATH = "crash_reports/crash_log.json"
    const val SESSION_STATE_RELATIVE_PATH = "crash_reports/session_state.json"
    const val MAX_STORED_CRASH_REPORTS = 10
    const val MAX_STACK_TRACE_CHARS = 4000
    const val RECOVERABLE_ERROR_MIN_INTERVAL_MS = 2000L
    const val CRASH_LOOP_THRESHOLD = 2

    val ADAPTIVE_LEVELS: List<AdaptiveLevelSpec> = listOf(
        AdaptiveLevelSpec(0, "Optimal", 1.00f, 1.00f, 0f, 1.00f, 1.00f, 1),
        AdaptiveLevelSpec(1, "Balanced", 0.92f, 0.88f, 14f, 0.88f, 0.90f, 1),
        AdaptiveLevelSpec(2, "Saver", 0.84f, 0.74f, 28f, 0.72f, 0.75f, 1),
        AdaptiveLevelSpec(3, "Thermal Guard", 0.76f, 0.62f, 42f, 0.56f, 0.55f, 2),
        AdaptiveLevelSpec(4, "Emergency", 0.68f, 0.50f, 58f, 0.42f, 0.35f, 2)
    )

    fun adaptiveLevel(level: Int): AdaptiveLevelSpec {
        return ADAPTIVE_LEVELS[level.coerceIn(0, MAX_THROTTLE_LEVEL)]
    }

    /**
     * Classifies a device into LOW_END, MID_RANGE, or HIGH_END using engine-independent
     * RAM and CPU core thresholds (matching `performance_stability_specs.json`).
     */
    fun classifyDeviceTier(profile: DeviceHardwareProfile): DevicePerformanceTier {
        if (profile.isLowRamDevice) return DevicePerformanceTier.LOW_END
        if (profile.totalRamMb in 1L..DevicePerformanceTier.LOW_END.maxRamMb ||
            profile.cpuCores in 1..DevicePerformanceTier.LOW_END.maxCpuCores
        ) {
            return DevicePerformanceTier.LOW_END
        }
        if (profile.totalRamMb <= DevicePerformanceTier.MID_RANGE.maxRamMb &&
            profile.cpuCores <= DevicePerformanceTier.MID_RANGE.maxCpuCores
        ) {
            return DevicePerformanceTier.MID_RANGE
        }
        return DevicePerformanceTier.HIGH_END
    }

    /**
     * Computes memory pressure level from JVM heap usage ratio and optional OS trim signal.
     */
    fun evaluateMemoryPressure(
        heapUsageRatio: Float,
        osTrimLevel: MemoryPressureLevel = MemoryPressureLevel.NORMAL
    ): MemoryPressureLevel {
        val heapPressure = when {
            heapUsageRatio >= CRITICAL_HEAP_USAGE_RATIO -> MemoryPressureLevel.CRITICAL
            heapUsageRatio >= WARNING_HEAP_USAGE_RATIO -> MemoryPressureLevel.WARNING
            else -> MemoryPressureLevel.NORMAL
        }
        return if (osTrimLevel.ordinal > heapPressure.ordinal) osTrimLevel else heapPressure
    }
}

/**
 * Precision hybrid frame pacer for 30 / 45 / 60 FPS caps, preventing uncapped
 * 90/120 Hz thermal runaway and coarse `Thread.sleep` overshoot jitter.
 */
class FramePacer(
    private val nanoTimeProvider: () -> Long = { System.nanoTime() },
    private val sleepProvider: (Long) -> Unit = { ms ->
        try {
            Thread.sleep(ms)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }
    },
    private val yieldProvider: () -> Unit = { Thread.yield() }
) {
    private var nextDeadlineNs: Long = 0L

    fun targetFrameNanos(fpsLimit: FrameRateLimit): Long {
        val fps = max(1, fpsLimit.fps)
        return 1_000_000_000L / fps.toLong()
    }

    fun reset() {
        nextDeadlineNs = 0L
    }

    /**
     * Computes the sleep duration (ms) and spin duration (ns) for the current frame
     * and executes hybrid pacing to hit the requested [fpsLimit] smoothly without drift.
     * Returns total paced wait time in milliseconds.
     */
    fun paceFrame(frameStartNs: Long, fpsLimit: FrameRateLimit): Float {
        val targetNs = targetFrameNanos(fpsLimit)
        val nowNs = nanoTimeProvider()

        if (nextDeadlineNs == 0L || nowNs - nextDeadlineNs > targetNs * 2L) {
            nextDeadlineNs = frameStartNs + targetNs
        } else {
            nextDeadlineNs += targetNs
            if (nextDeadlineNs < frameStartNs) {
                nextDeadlineNs = frameStartNs + targetNs
            }
        }

        val remainingNs = nextDeadlineNs - nowNs
        if (remainingNs <= 0L) {
            return 0f
        }

        val waitStartNs = nowNs
        val reserveNs = (PerformanceStabilitySpec.HYBRID_SLEEP_RESERVE_MS * 1_000_000.0).toLong()
        val sleepNs = remainingNs - reserveNs
        if (sleepNs >= 1_000_000L) {
            sleepProvider(sleepNs / 1_000_000L)
        }

        // Sub-millisecond precision finish with bounded spins so we never hang
        var spinGuard = 0
        while (nanoTimeProvider() < nextDeadlineNs && spinGuard < 4000) {
            yieldProvider()
            spinGuard++
        }

        val waitedNs = (nanoTimeProvider() - waitStartNs).coerceAtLeast(0L)
        return waitedNs / 1_000_000f
    }
}
