package com.example.game.engine

import java.util.Arrays

/**
 * Dynamic runtime rendering budget produced by [PerformanceMonitor] when Adaptive Performance Mode
 * is enabled (or under OS/heap memory pressure). Temporarily scales rendering workload during
 * sustained frame-time spikes or memory pressure and smoothly recovers once performance stabilizes —
 * NEVER overwriting the user's saved GameSettings.
 */
data class AdaptivePerformanceBudget(
    val renderScaleMultiplier: Float = 1.0f,
    val shadowDistanceMultiplier: Float = 1.0f,
    val maxVegetationLod: Int = 2,
    val lodDistanceMultiplier: Float = 1.0f,
    val sectorUploadBudget: Int = 2,
    val npcPopulationMultiplier: Float = 1.0f,
    val trafficDensityMultiplier: Float = 1.0f,
    val isThrottling: Boolean = false,
    val shadowPassStride: Int = 1,
    val postFxScale: Float = 1.0f,
    val throttleLevel: Int = 0,
    val memoryPressure: MemoryPressureLevel = MemoryPressureLevel.NORMAL
) {
    val statusLabel: String
        get() = when {
            memoryPressure == MemoryPressureLevel.CRITICAL ->
                "Mem Guard (${(renderScaleMultiplier * 100).toInt()}%)"
            !isThrottling -> "Nominal (100%)"
            renderScaleMultiplier <= 0.78f -> "Thermal Guard (${(renderScaleMultiplier * 100).toInt()}%)"
            else -> "Scaling (${(renderScaleMultiplier * 100).toInt()}%)"
        }
}

/**
 * Immutable real-time rendering & engine diagnostics snapshot shown when the
 * optional Developer Performance Diagnostics Overlay is enabled in Settings.
 */
data class PerformanceSnapshot(
    val fps: Int = 0,
    val frameTimeMs: Float = 0f,
    val cpuRenderMs: Float = 0f,
    val shadowPassMs: Float = 0f,
    val collisionMs: Float = 0f,
    val drawCalls: Int = 0,
    val triangles: Int = 0,
    val loadedSectors: Int = 0,
    val visibleSectors: Int = 0,
    val totalSectors: Int = 36,
    val activeObjects: Int = 0,
    val gpuMemoryMb: Float = 0f,
    val textureBudgetMb: Float = 0f,
    val effectiveRenderScale: Float = 1.0f,
    val adaptiveStatusLabel: String = "Off",
    // Phase 3.3.4-R7 stability & frame-pacing telemetry (backward-compatible defaults)
    val p95FrameTimeMs: Float = 0f,
    val maxFrameSpikeMs: Float = 0f,
    val jankFramePercent: Float = 0f,
    val heapUsedMb: Float = 0f,
    val heapMaxMb: Float = 0f,
    val memoryPressureLabel: String = MemoryPressureLevel.NORMAL.label,
    val shadowPassStride: Int = 1
)

/**
 * Zero-allocation frame profiler & hysteresis-smoothed Adaptive Performance Mode controller
 * (Phase 2.4, upgraded in Phase 3.3.4-R7 with P95/jank spike profiling, JVM + OS memory pressure
 * response, shadow-pass stride throttling, and FBO resize cooldown protection).
 */
class PerformanceMonitor {
    private var accumTimeSec = 0f
    private var accumFrames = 0
    private var accumCpuMs = 0f
    private var accumShadowMs = 0f
    private var accumCollisionMs = 0f
    private var accumJankFrames = 0
    private var windowMaxSpikeMs = 0f

    // Zero-allocation fixed sample buffer for P95 frame-time calculation
    private val sampleBuffer = FloatArray(PerformanceStabilitySpec.SAMPLE_WINDOW_FRAMES)
    private val sortScratch = FloatArray(PerformanceStabilitySpec.SAMPLE_WINDOW_FRAMES)
    private var sampleCount = 0

    // Adaptive hysteresis state (0 = full quality, 1..4 = progressive runtime scaling tiers)
    private var throttleLevel: Int = 0
    private var slowWindowStreak: Int = 0
    private var fastWindowStreak: Int = 0
    private var smoothedFrameMs: Float = 16.6f

    // Memory pressure & FBO resize anti-thrash state
    @Volatile
    private var osMemoryPressure: MemoryPressureLevel = MemoryPressureLevel.NORMAL
    private var lastAdaptiveFboResizeSec: Float = -100f
    private var elapsedMonitorSec: Float = 0f

    var lastSnapshot: PerformanceSnapshot = PerformanceSnapshot()
        private set

    var currentBudget: AdaptivePerformanceBudget = AdaptivePerformanceBudget()
        private set

    fun updateOsMemoryPressure(level: MemoryPressureLevel) {
        osMemoryPressure = level
        if (level.minThrottleLevel > throttleLevel) {
            throttleLevel = level.minThrottleLevel.coerceAtMost(PerformanceStabilitySpec.MAX_THROTTLE_LEVEL)
            currentBudget = budgetForLevel(throttleLevel, level)
        }
    }

    fun effectiveRenderScale(baseQualityScale: Float, adaptiveEnabled: Boolean): Float {
        if (!adaptiveEnabled && osMemoryPressure != MemoryPressureLevel.CRITICAL) {
            return baseQualityScale.coerceIn(0.55f, 1.0f)
        }
        return (baseQualityScale * currentBudget.renderScaleMultiplier).coerceIn(
            0.55f,
            baseQualityScale.coerceAtMost(1.0f)
        )
    }

    /**
     * Prevents GPU FBO resize thrashing during oscillating adaptive scale changes by enforcing
     * [PerformanceStabilitySpec.FBO_RESIZE_COOLDOWN_SECONDS] between adaptive reallocations.
     * Explicit user setting changes or surface resizes pass [forceUserChange] = true.
     */
    fun canResizeFbo(forceUserChange: Boolean): Boolean {
        if (forceUserChange) {
            lastAdaptiveFboResizeSec = elapsedMonitorSec
            return true
        }
        val elapsed = elapsedMonitorSec - lastAdaptiveFboResizeSec
        if (elapsed >= PerformanceStabilitySpec.FBO_RESIZE_COOLDOWN_SECONDS) {
            lastAdaptiveFboResizeSec = elapsedMonitorSec
            return true
        }
        return false
    }

    /**
     * Records a completed frame. Returns a fresh [PerformanceSnapshot] every ~0.45s, or null between intervals.
     */
    fun recordFrame(
        dtSec: Float,
        cpuRenderMs: Float,
        shadowPassMs: Float,
        collisionMs: Float,
        drawCalls: Int,
        triangles: Int,
        loadedSectors: Int,
        visibleSectors: Int,
        totalSectors: Int,
        activeObjects: Int,
        gpuMemoryBytes: Long,
        baseQualityScale: Float,
        adaptiveEnabled: Boolean,
        targetFps: Int = 60,
        textureBudgetBytes: Long = 0L,
        heapUsedBytesOverride: Long = -1L,
        heapMaxBytesOverride: Long = -1L
    ): PerformanceSnapshot? {
        val safeDt = dtSec.coerceIn(0.001f, 0.25f)
        val frameMs = safeDt * 1000f
        elapsedMonitorSec += safeDt
        accumTimeSec += safeDt
        accumFrames++
        accumCpuMs += cpuRenderMs
        accumShadowMs += shadowPassMs
        accumCollisionMs += collisionMs

        val targetFrameMs = 1000f / targetFps.coerceIn(30, 60)
        if (frameMs > targetFrameMs * PerformanceStabilitySpec.JANK_SPIKE_MULTIPLIER) {
            accumJankFrames++
        }
        if (frameMs > windowMaxSpikeMs) {
            windowMaxSpikeMs = frameMs
        }
        if (sampleCount < sampleBuffer.size) {
            sampleBuffer[sampleCount++] = frameMs
        } else {
            // Keep rolling last N frames cleanly without heap allocation
            sampleBuffer[accumFrames % sampleBuffer.size] = frameMs
        }

        if (accumTimeSec < 0.45f) return null

        val fps = (accumFrames / accumTimeSec).toInt().coerceAtLeast(1)
        val avgFrameMs = (accumTimeSec / accumFrames) * 1000f
        val avgCpuMs = accumCpuMs / accumFrames
        val avgShadowMs = accumShadowMs / accumFrames
        val avgCollisionMs = accumCollisionMs / accumFrames
        val p95Ms = computeP95Ms()
        val jankPct = if (accumFrames > 0) (accumJankFrames * 100f) / accumFrames else 0f

        val runtime = Runtime.getRuntime()
        val heapMaxBytes = if (heapMaxBytesOverride > 0L) heapMaxBytesOverride else runtime.maxMemory().coerceAtLeast(1L)
        val heapUsedBytes = if (heapUsedBytesOverride >= 0L) {
            heapUsedBytesOverride
        } else {
            (runtime.totalMemory() - runtime.freeMemory()).coerceAtLeast(0L)
        }
        val heapRatio = (heapUsedBytes.toFloat() / heapMaxBytes.toFloat()).coerceIn(0f, 1f)
        val memoryPressure = PerformanceStabilitySpec.evaluateMemoryPressure(heapRatio, osMemoryPressure)

        smoothedFrameMs = smoothedFrameMs * 0.55f + avgFrameMs * 0.45f

        // Step down only if sustained frame time exceeds target by > 16% (or severe P95 jank)
        val downThresholdMs = maxOf(targetFrameMs * 1.16f, 20.5f)
        val upThresholdMs = targetFrameMs * 0.86f

        if (adaptiveEnabled) {
            if (smoothedFrameMs > downThresholdMs) {
                slowWindowStreak++
                fastWindowStreak = 0
                if (slowWindowStreak >= 2 && throttleLevel < PerformanceStabilitySpec.MAX_THROTTLE_LEVEL) {
                    throttleLevel++
                    slowWindowStreak = 0
                }
            } else if (smoothedFrameMs < upThresholdMs && throttleLevel > memoryPressure.minThrottleLevel) {
                fastWindowStreak++
                slowWindowStreak = 0
                if (fastWindowStreak >= 4) {
                    throttleLevel--
                    fastWindowStreak = 0
                }
            } else {
                slowWindowStreak = 0
                fastWindowStreak = 0
            }
            if (throttleLevel < memoryPressure.minThrottleLevel) {
                throttleLevel = memoryPressure.minThrottleLevel.coerceAtMost(PerformanceStabilitySpec.MAX_THROTTLE_LEVEL)
            }
            currentBudget = budgetForLevel(throttleLevel, memoryPressure)
        } else if (memoryPressure == MemoryPressureLevel.CRITICAL) {
            // Even when adaptive resolution is off, protect against imminent OOM kill
            throttleLevel = memoryPressure.minThrottleLevel
            currentBudget = budgetForLevel(throttleLevel, memoryPressure)
        } else {
            throttleLevel = 0
            slowWindowStreak = 0
            fastWindowStreak = 0
            currentBudget = AdaptivePerformanceBudget(memoryPressure = memoryPressure)
        }

        val snap = PerformanceSnapshot(
            fps = fps,
            frameTimeMs = avgFrameMs,
            cpuRenderMs = avgCpuMs,
            shadowPassMs = avgShadowMs,
            collisionMs = avgCollisionMs,
            drawCalls = drawCalls,
            triangles = triangles,
            loadedSectors = loadedSectors,
            visibleSectors = visibleSectors,
            totalSectors = totalSectors,
            activeObjects = activeObjects,
            gpuMemoryMb = gpuMemoryBytes / (1024f * 1024f),
            textureBudgetMb = textureBudgetBytes / (1024f * 1024f),
            effectiveRenderScale = effectiveRenderScale(baseQualityScale, adaptiveEnabled),
            adaptiveStatusLabel = if (adaptiveEnabled || memoryPressure == MemoryPressureLevel.CRITICAL) {
                currentBudget.statusLabel
            } else {
                "Off"
            },
            p95FrameTimeMs = p95Ms,
            maxFrameSpikeMs = windowMaxSpikeMs,
            jankFramePercent = jankPct,
            heapUsedMb = heapUsedBytes / (1024f * 1024f),
            heapMaxMb = heapMaxBytes / (1024f * 1024f),
            memoryPressureLabel = memoryPressure.label,
            shadowPassStride = currentBudget.shadowPassStride
        )
        lastSnapshot = snap

        accumTimeSec = 0f
        accumFrames = 0
        accumCpuMs = 0f
        accumShadowMs = 0f
        accumCollisionMs = 0f
        accumJankFrames = 0
        windowMaxSpikeMs = 0f
        sampleCount = 0
        return snap
    }

    private fun computeP95Ms(): Float {
        if (sampleCount <= 0) return 0f
        System.arraycopy(sampleBuffer, 0, sortScratch, 0, sampleCount)
        Arrays.sort(sortScratch, 0, sampleCount)
        val idx = ((sampleCount - 1) * 0.95f).toInt().coerceIn(0, sampleCount - 1)
        return sortScratch[idx]
    }

    private fun budgetForLevel(
        level: Int,
        memoryPressure: MemoryPressureLevel
    ): AdaptivePerformanceBudget {
        val spec = PerformanceStabilitySpec.adaptiveLevel(level)
        return when (level.coerceIn(0, 4)) {
            0 -> AdaptivePerformanceBudget(
                renderScaleMultiplier = spec.renderScaleMultiplier,
                shadowDistanceMultiplier = spec.shadowDistanceMultiplier,
                maxVegetationLod = 2,
                lodDistanceMultiplier = 1.00f,
                sectorUploadBudget = 2,
                npcPopulationMultiplier = 1.00f,
                trafficDensityMultiplier = 1.00f,
                isThrottling = false,
                shadowPassStride = spec.shadowPassStride,
                postFxScale = spec.postFxScale,
                throttleLevel = 0,
                memoryPressure = memoryPressure
            )
            1 -> AdaptivePerformanceBudget(
                renderScaleMultiplier = spec.renderScaleMultiplier,
                shadowDistanceMultiplier = spec.shadowDistanceMultiplier,
                maxVegetationLod = 2,
                lodDistanceMultiplier = 0.92f,
                sectorUploadBudget = 2,
                npcPopulationMultiplier = 0.90f,
                trafficDensityMultiplier = 0.90f,
                isThrottling = true,
                shadowPassStride = spec.shadowPassStride,
                postFxScale = spec.postFxScale,
                throttleLevel = 1,
                memoryPressure = memoryPressure
            )
            2 -> AdaptivePerformanceBudget(
                renderScaleMultiplier = spec.renderScaleMultiplier,
                shadowDistanceMultiplier = spec.shadowDistanceMultiplier,
                maxVegetationLod = 1,
                lodDistanceMultiplier = 0.84f,
                sectorUploadBudget = 1,
                npcPopulationMultiplier = 0.78f,
                trafficDensityMultiplier = 0.78f,
                isThrottling = true,
                shadowPassStride = spec.shadowPassStride,
                postFxScale = spec.postFxScale,
                throttleLevel = 2,
                memoryPressure = memoryPressure
            )
            3 -> AdaptivePerformanceBudget(
                renderScaleMultiplier = spec.renderScaleMultiplier,
                shadowDistanceMultiplier = spec.shadowDistanceMultiplier,
                maxVegetationLod = 1,
                lodDistanceMultiplier = 0.75f,
                sectorUploadBudget = 1,
                npcPopulationMultiplier = 0.65f,
                trafficDensityMultiplier = 0.65f,
                isThrottling = true,
                shadowPassStride = spec.shadowPassStride,
                postFxScale = spec.postFxScale,
                throttleLevel = 3,
                memoryPressure = memoryPressure
            )
            else -> AdaptivePerformanceBudget(
                renderScaleMultiplier = spec.renderScaleMultiplier,
                shadowDistanceMultiplier = spec.shadowDistanceMultiplier,
                maxVegetationLod = 0,
                lodDistanceMultiplier = 0.66f,
                sectorUploadBudget = 1,
                npcPopulationMultiplier = 0.52f,
                trafficDensityMultiplier = 0.50f,
                isThrottling = true,
                shadowPassStride = spec.shadowPassStride,
                postFxScale = spec.postFxScale,
                throttleLevel = 4,
                memoryPressure = memoryPressure
            )
        }
    }

    fun reset() {
        accumTimeSec = 0f
        accumFrames = 0
        accumCpuMs = 0f
        accumShadowMs = 0f
        accumCollisionMs = 0f
        accumJankFrames = 0
        windowMaxSpikeMs = 0f
        sampleCount = 0
        throttleLevel = 0
        slowWindowStreak = 0
        fastWindowStreak = 0
        smoothedFrameMs = 16.6f
        osMemoryPressure = MemoryPressureLevel.NORMAL
        lastAdaptiveFboResizeSec = -100f
        elapsedMonitorSec = 0f
        currentBudget = AdaptivePerformanceBudget()
    }
}
