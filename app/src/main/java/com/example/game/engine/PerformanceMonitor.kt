package com.example.game.engine

/**
 * Dynamic runtime rendering budget produced by [PerformanceMonitor] when Adaptive Performance Mode
 * is enabled. Temporarily scales rendering workload during sustained frame-time spikes and smoothly
 * recovers once performance stabilizes—NEVER overwriting the user's saved GameSettings.
 */
data class AdaptivePerformanceBudget(
    val renderScaleMultiplier: Float = 1.0f,
    val shadowDistanceMultiplier: Float = 1.0f,
    val maxVegetationLod: Int = 2,
    val lodDistanceMultiplier: Float = 1.0f,
    val sectorUploadBudget: Int = 2,
    val npcPopulationMultiplier: Float = 1.0f,
    val trafficDensityMultiplier: Float = 1.0f,
    val isThrottling: Boolean = false
) {
    val statusLabel: String
        get() = when {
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
    val adaptiveStatusLabel: String = "Off"
)

/**
 * Zero-allocation frame profiler & hysteresis-smoothed Adaptive Performance Mode controller (Phase 2.4).
 * Tracks sustained frame-time trends relative to the user's selected frame-rate target (30/45/60 FPS)
 * and dynamically trims render scale, shadow distance, vegetation density, LOD cutoffs, and sector
 * upload budgets without mutating saved user settings.
 */
class PerformanceMonitor {
    private var accumTimeSec = 0f
    private var accumFrames = 0
    private var accumCpuMs = 0f
    private var accumShadowMs = 0f
    private var accumCollisionMs = 0f

    // Adaptive hysteresis state (0 = full quality, 1..4 = progressive runtime scaling tiers)
    private var throttleLevel: Int = 0
    private var slowWindowStreak: Int = 0
    private var fastWindowStreak: Int = 0
    private var smoothedFrameMs: Float = 16.6f

    var lastSnapshot: PerformanceSnapshot = PerformanceSnapshot()
        private set

    var currentBudget: AdaptivePerformanceBudget = AdaptivePerformanceBudget()
        private set

    fun effectiveRenderScale(baseQualityScale: Float, adaptiveEnabled: Boolean): Float {
        if (!adaptiveEnabled) {
            return baseQualityScale.coerceIn(0.55f, 1.0f)
        }
        return (baseQualityScale * currentBudget.renderScaleMultiplier).coerceIn(0.55f, baseQualityScale.coerceAtMost(1.0f))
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
        textureBudgetBytes: Long = 0L
    ): PerformanceSnapshot? {
        val safeDt = dtSec.coerceIn(0.001f, 0.25f)
        accumTimeSec += safeDt
        accumFrames++
        accumCpuMs += cpuRenderMs
        accumShadowMs += shadowPassMs
        accumCollisionMs += collisionMs

        if (accumTimeSec < 0.45f) return null

        val fps = (accumFrames / accumTimeSec).toInt().coerceAtLeast(1)
        val avgFrameMs = (accumTimeSec / accumFrames) * 1000f
        val avgCpuMs = accumCpuMs / accumFrames
        val avgShadowMs = accumShadowMs / accumFrames
        val avgCollisionMs = accumCollisionMs / accumFrames

        smoothedFrameMs = smoothedFrameMs * 0.55f + avgFrameMs * 0.45f

        val targetFrameMs = (1000f / targetFps.coerceIn(30, 60))
        // Step down only if sustained frame time exceeds target by > 16% (e.g. >38.6ms at 30fps or >20ms at 60fps)
        val downThresholdMs = maxOf(targetFrameMs * 1.16f, 20.5f)
        // Recover only when comfortably below target (< 86% of target budget)
        val upThresholdMs = targetFrameMs * 0.86f

        if (adaptiveEnabled) {
            if (smoothedFrameMs > downThresholdMs) {
                slowWindowStreak++
                fastWindowStreak = 0
                if (slowWindowStreak >= 2 && throttleLevel < 4) {
                    throttleLevel++
                    slowWindowStreak = 0
                }
            } else if (smoothedFrameMs < upThresholdMs && throttleLevel > 0) {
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
            currentBudget = budgetForLevel(throttleLevel)
        } else {
            throttleLevel = 0
            slowWindowStreak = 0
            fastWindowStreak = 0
            currentBudget = AdaptivePerformanceBudget()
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
            adaptiveStatusLabel = if (adaptiveEnabled) currentBudget.statusLabel else "Off"
        )
        lastSnapshot = snap

        accumTimeSec = 0f
        accumFrames = 0
        accumCpuMs = 0f
        accumShadowMs = 0f
        accumCollisionMs = 0f
        return snap
    }

    private fun budgetForLevel(level: Int): AdaptivePerformanceBudget = when (level) {
        0 -> AdaptivePerformanceBudget(
            renderScaleMultiplier = 1.00f,
            shadowDistanceMultiplier = 1.00f,
            maxVegetationLod = 2,
            lodDistanceMultiplier = 1.00f,
            sectorUploadBudget = 2,
            npcPopulationMultiplier = 1.00f,
            trafficDensityMultiplier = 1.00f,
            isThrottling = false
        )
        1 -> AdaptivePerformanceBudget(
            renderScaleMultiplier = 0.92f,
            shadowDistanceMultiplier = 0.90f,
            maxVegetationLod = 2,
            lodDistanceMultiplier = 0.92f,
            sectorUploadBudget = 2,
            npcPopulationMultiplier = 0.90f,
            trafficDensityMultiplier = 0.90f,
            isThrottling = true
        )
        2 -> AdaptivePerformanceBudget(
            renderScaleMultiplier = 0.85f,
            shadowDistanceMultiplier = 0.80f,
            maxVegetationLod = 1,
            lodDistanceMultiplier = 0.84f,
            sectorUploadBudget = 1,
            npcPopulationMultiplier = 0.78f,
            trafficDensityMultiplier = 0.78f,
            isThrottling = true
        )
        3 -> AdaptivePerformanceBudget(
            renderScaleMultiplier = 0.78f,
            shadowDistanceMultiplier = 0.70f,
            maxVegetationLod = 1,
            lodDistanceMultiplier = 0.75f,
            sectorUploadBudget = 1,
            npcPopulationMultiplier = 0.65f,
            trafficDensityMultiplier = 0.65f,
            isThrottling = true
        )
        else -> AdaptivePerformanceBudget(
            renderScaleMultiplier = 0.72f,
            shadowDistanceMultiplier = 0.62f,
            maxVegetationLod = 0,
            lodDistanceMultiplier = 0.66f,
            sectorUploadBudget = 1,
            npcPopulationMultiplier = 0.52f,
            trafficDensityMultiplier = 0.50f,
            isThrottling = true
        )
    }

    fun reset() {
        accumTimeSec = 0f
        accumFrames = 0
        accumCpuMs = 0f
        accumShadowMs = 0f
        accumCollisionMs = 0f
        throttleLevel = 0
        slowWindowStreak = 0
        fastWindowStreak = 0
        smoothedFrameMs = 16.6f
        currentBudget = AdaptivePerformanceBudget()
    }
}
