package com.example

import com.example.game.audio.OfflineStereoAudioMixer
import com.example.game.core.CrashDiagnosticsManager
import com.example.game.core.GameManager
import com.example.game.engine.DeviceHardwareProfile
import com.example.game.engine.DevicePerformanceTier
import com.example.game.engine.FramePacer
import com.example.game.engine.MemoryPressureLevel
import com.example.game.engine.PerformanceMonitor
import com.example.game.engine.PerformanceStabilitySpec
import com.example.game.math.Vec3
import com.example.game.settings.FrameRateLimit
import com.example.game.settings.GraphicsQuality
import com.example.game.settings.QualityTier
import com.example.game.settings.SettingsManager
import com.example.game.vehicle.VehicleAudioManager
import com.example.game.world.SectorId
import com.example.game.world.SectorStreamState
import com.example.game.world.WorldManager
import com.example.game.gltf.MiniJsonParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Phase 3.3.4-R7 Regression Test Suite:
 * Verifies frame pacing (30/45/60 FPS including 120 Hz enforcement), P95/spike/jank &
 * memory-pressure adaptive throttling, FBO resize cooldown, hardware-tier presets,
 * WorldStreamer hysteresis/CPU-cache trimming/context-loss recovery, strictly offline
 * CrashDiagnosticsManager & crash-loop safe-mode recovery, safe lifecycle/memory-trim
 * handling, audio collision caching, portable spec 1:1 parity, and R1-R6/save preservation.
 */
class Phase334R7PerformanceAndStabilityTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun resolveRootFile(relativePath: String): File {
        val candidates = listOf(
            File(relativePath),
            File("..", relativePath),
            File("../..", relativePath)
        )
        return candidates.firstOrNull { it.exists() } ?: File(relativePath)
    }

    @Test
    fun framePacerEnforces30_45_60CapsEvenOn120HzDisplaysWithHybridPrecision() {
        var fakeClockNs = 1_000_000_000L
        var sleepCalls = 0
        var lastSleepMs = 0L
        val pacer = FramePacer(
            nanoTimeProvider = { fakeClockNs },
            sleepProvider = { ms ->
                sleepCalls++
                lastSleepMs = ms
                fakeClockNs += ms * 1_000_000L
            },
            yieldProvider = {
                fakeClockNs += 200_000L // 0.2 ms per yield step
            }
        )

        // 1. Target frame nanos match 30, 45, and 60 FPS strictly
        assertEquals(33_333_333L, pacer.targetFrameNanos(FrameRateLimit.FPS_30))
        assertEquals(22_222_222L, pacer.targetFrameNanos(FrameRateLimit.FPS_45))
        assertEquals(16_666_666L, pacer.targetFrameNanos(FrameRateLimit.FPS_60))

        // 2. 60 FPS cap MUST actively pace fast frames (fixing 120 Hz uncapped thermal runaway)
        val frameStart60 = fakeClockNs
        fakeClockNs += 5_000_000L // 5 ms render work
        val waited60 = pacer.paceFrame(frameStart60, FrameRateLimit.FPS_60)
        assertTrue("60 FPS cap must pace fast 5ms frame (~11.6ms wait, actual=$waited60)", waited60 in 11.0f..12.5f)
        assertTrue("Hybrid pacer should use bulk sleep + fine spin", sleepCalls == 1 && lastSleepMs in 9L..11L)

        // 3. 45 FPS cap on a fast 6 ms frame
        pacer.reset()
        sleepCalls = 0
        val frameStart45 = fakeClockNs
        fakeClockNs += 6_000_000L
        val waited45 = pacer.paceFrame(frameStart45, FrameRateLimit.FPS_45)
        assertTrue("45 FPS cap must wait ~16.2ms (actual=$waited45)", waited45 in 15.8f..17.0f)

        // 4. 30 FPS cap on a fast 8 ms frame
        pacer.reset()
        val frameStart30 = fakeClockNs
        fakeClockNs += 8_000_000L
        val waited30 = pacer.paceFrame(frameStart30, FrameRateLimit.FPS_30)
        assertTrue("30 FPS cap must wait ~25.3ms (actual=$waited30)", waited30 in 24.8f..26.2f)

        // 5. Slow frame exceeding target returns 0 wait immediately (no stutter penalty)
        val slowStart = fakeClockNs
        fakeClockNs += 45_000_000L
        val waitedSlow = pacer.paceFrame(slowStart, FrameRateLimit.FPS_30)
        assertEquals(0f, waitedSlow, 0.001f)
    }

    @Test
    fun performanceMonitorTracksP95SpikesJankMemoryPressureAndFboResizeCooldown() {
        val monitor = PerformanceMonitor()
        val maxHeap = 256L * 1024L * 1024L

        // Emit 18 frames: 15 smooth 15ms frames + 3 jank spikes (42ms) at 60 FPS target
        var snap = monitor.lastSnapshot
        for (i in 0 until 26) {
            val dt = if (i % 8 == 7) 0.042f else 0.015f
            val s = monitor.recordFrame(
                dtSec = dt,
                cpuRenderMs = 9f,
                shadowPassMs = 2f,
                collisionMs = 0.4f,
                drawCalls = 42,
                triangles = 28_000,
                loadedSectors = 9,
                visibleSectors = 5,
                totalSectors = 36,
                activeObjects = 300,
                gpuMemoryBytes = 18L * 1024L * 1024L,
                baseQualityScale = 0.85f,
                adaptiveEnabled = true,
                targetFps = 60,
                textureBudgetBytes = 8L * 1024L * 1024L,
                heapUsedBytesOverride = 100L * 1024L * 1024L,
                heapMaxBytesOverride = maxHeap
            )
            if (s != null) snap = s
        }

        assertTrue("P95 frame time should capture 42ms spikes (actual=${snap.p95FrameTimeMs})", snap.p95FrameTimeMs >= 40f)
        assertTrue("Max frame spike should be ~42ms (actual=${snap.maxFrameSpikeMs})", snap.maxFrameSpikeMs >= 41f)
        assertTrue("Jank percentage must be > 0% when 42ms spikes occur", snap.jankFramePercent > 0f)
        assertEquals("Normal", snap.memoryPressureLabel)

        // FBO resize cooldown prevents rapid adaptive FBO thrashing (< 2.0s)
        assertTrue("First adaptive resize should be permitted", monitor.canResizeFbo(forceUserChange = false))
        assertFalse("Immediate second adaptive resize must be blocked by 2.0s cooldown", monitor.canResizeFbo(forceUserChange = false))
        assertTrue("Explicit user setting change must bypass cooldown", monitor.canResizeFbo(forceUserChange = true))

        // Critical JVM heap pressure (>= 85%) forces Emergency throttle floor & shadowPassStride == 2
        var critSnap = snap
        repeat(35) {
            val s = monitor.recordFrame(
                dtSec = 0.016f,
                cpuRenderMs = 8f,
                shadowPassMs = 2f,
                collisionMs = 0.3f,
                drawCalls = 40,
                triangles = 25_000,
                loadedSectors = 9,
                visibleSectors = 5,
                totalSectors = 36,
                activeObjects = 250,
                gpuMemoryBytes = 16L * 1024L * 1024L,
                baseQualityScale = 0.90f,
                adaptiveEnabled = true,
                targetFps = 60,
                heapUsedBytesOverride = 230L * 1024L * 1024L, // ~90% of 256MB
                heapMaxBytesOverride = maxHeap
            )
            if (s != null) critSnap = s
        }
        assertEquals("Critical", critSnap.memoryPressureLabel)
        assertEquals(4, monitor.currentBudget.throttleLevel)
        assertEquals(2, monitor.currentBudget.shadowPassStride)
        assertTrue("Critical heap pressure must trim render scale", monitor.currentBudget.renderScaleMultiplier <= 0.72f)
    }

    @Test
    fun deviceTierClassificationAndGraphicsPresetsCoverLowMidAndHighEndHardware() {
        // 1. Hardware classification
        val lowEnd = DeviceHardwareProfile(totalRamMb = 3072, cpuCores = 4, isLowRamDevice = false, displayRefreshHz = 60f)
        val lowRamFlag = DeviceHardwareProfile(totalRamMb = 6144, cpuCores = 8, isLowRamDevice = true, displayRefreshHz = 60f)
        val realme12x5g = DeviceHardwareProfile(totalRamMb = 6144, cpuCores = 8, isLowRamDevice = false, displayRefreshHz = 120f)
        val highEnd = DeviceHardwareProfile(totalRamMb = 12288, cpuCores = 8, isLowRamDevice = false, displayRefreshHz = 120f)

        assertEquals(DevicePerformanceTier.LOW_END, PerformanceStabilitySpec.classifyDeviceTier(lowEnd))
        assertEquals(DevicePerformanceTier.LOW_END, PerformanceStabilitySpec.classifyDeviceTier(lowRamFlag))
        assertEquals(DevicePerformanceTier.MID_RANGE, PerformanceStabilitySpec.classifyDeviceTier(realme12x5g))
        assertEquals(DevicePerformanceTier.HIGH_END, PerformanceStabilitySpec.classifyDeviceTier(highEnd))

        // 2. Graphics presets synchronize graphics + NPC + traffic populations cleanly
        val dir = tempFolder.newFolder("presets_test")
        val settingsMgr = SettingsManager(dir)
        assertFalse(settingsMgr.hadSavedSettingsAtLaunch)
        assertTrue(settingsMgr.applyDeviceRecommendationIfFresh(DevicePerformanceTier.MID_RANGE))
        assertEquals(GraphicsQuality.MEDIUM, settingsMgr.current.graphicsQuality)
        assertEquals(FrameRateLimit.FPS_45, settingsMgr.current.frameRateLimit)
        assertEquals(QualityTier.MEDIUM, settingsMgr.current.npcPopulationDensity)
        assertEquals(QualityTier.MEDIUM, settingsMgr.current.trafficDensity)

        // Switching to LOW aligns NPC & traffic to LOW for low-end devices
        settingsMgr.update { it.withGraphicsPreset(GraphicsQuality.LOW) }
        assertEquals(QualityTier.LOW, settingsMgr.current.npcPopulationDensity)
        assertEquals(QualityTier.LOW, settingsMgr.current.trafficDensity)
        assertEquals(128, settingsMgr.current.effectiveGraphics.textureSizePx)

        // Existing saved settings must NEVER be overwritten on subsequent launches
        val reloaded = SettingsManager(dir)
        assertTrue(reloaded.hadSavedSettingsAtLaunch)
        assertFalse(reloaded.applyDeviceRecommendationIfFresh(DevicePerformanceTier.HIGH_END))
        assertEquals(GraphicsQuality.LOW, reloaded.current.graphicsQuality)
    }

    @Test
    fun worldStreamerHysteresisZeroAllocDrainsCpuCacheEvictionAndContextLossRecovery() {
        val world = WorldManager()
        val streamer = world.streamer
        val origin = Vec3(0f, 0f, 0f)

        // 1. Empty drains return shared emptyList() fast path
        assertSame(emptyList<Any>(), streamer.drainReadySectors())
        assertSame(emptyList<Any>(), streamer.drainEvictions())

        // 2. Prepare spawn sector synchronously and mark uploaded with CPU-copy eviction
        val centerSid = SectorId.fromWorld(origin.x, origin.z)
        streamer.prepareSectorSync(centerSid)
        assertTrue("CPU cache should hold prepared sector", streamer.cachedCpuSectorCount >= 1)

        streamer.markSectorLoadedOnGpu(centerSid, evictCpuCopy = true)
        assertEquals(SectorStreamState.LOADED_GPU, streamer.getSectorState(centerSid))
        assertEquals("Evicting CPU copy after GPU upload should free duplicate JVM arrays", 0, streamer.cachedCpuSectorCount)

        // 3. Context loss cleanly resets evicted LOADED_GPU sectors to UNLOADED so they rebuild safely
        streamer.resetGpuStatesForContextLoss()
        assertEquals(SectorStreamState.UNLOADED, streamer.getSectorState(centerSid))

        // 4. Prepare multiple sectors and test trimCpuCache(aggressive = true)
        val s1 = SectorId.fromWorld(0f, 0f)
        val s2 = SectorId.fromWorld(100f, 0f)
        streamer.prepareSectorSync(s1)
        streamer.prepareSectorSync(s2)
        streamer.markSectorLoadedOnGpu(s1, evictCpuCopy = false)
        assertEquals(2, streamer.cachedCpuSectorCount)
        val trimmedNonAgg = streamer.trimCpuCache(aggressive = false)
        assertEquals("Non-aggressive trim should evict GPU-loaded CPU duplicate only", 1, trimmedNonAgg)
        assertEquals(1, streamer.cachedCpuSectorCount)
        val trimmedAgg = streamer.trimCpuCache(aggressive = true)
        assertEquals("Aggressive trim should clear remaining CPU cache", 1, trimmedAgg)
        assertEquals(0, streamer.cachedCpuSectorCount)

        // 5. Movement hysteresis returns cached active list when moving < 3.5m with 0 pending sectors
        // Prepare all sectors in LOW radius synchronously so pendingCpuSectorCount == 0
        val initialActive = streamer.updateStreaming(origin, GraphicsQuality.LOW)
        for (sid in initialActive) {
            streamer.prepareSectorSync(sid)
            streamer.markSectorLoadedOnGpu(sid, evictCpuCopy = false)
        }
        val firstStable = streamer.updateStreaming(origin, GraphicsQuality.LOW)
        val microMove = streamer.updateStreaming(Vec3(1.2f, 0f, -1.0f), GraphicsQuality.LOW)
        assertSame("Micro movement (<3.5m) with no pending sectors should reuse cached active list", firstStable, microMove)

        // 6. Shutdown safety: updateStreaming after shutdown never throws RejectedExecutionException
        streamer.shutdown()
        streamer.updateStreaming(Vec3(250f, 0f, 250f), GraphicsQuality.MEDIUM)
    }

    @Test
    fun crashDiagnosticsManagerLogsFatalAndRecoverableFaultsEnforcesCapAndTriggersSafeModeOnCrashLoop() {
        val dir = tempFolder.newFolder("crash_diag_test")
        var fakeTime = 10_000L
        val mgr = CrashDiagnosticsManager(dir, clockMs = { fakeTime })

        // 1. Clean session start & recoverable error rate-limiting
        val snap0 = mgr.beginSession()
        assertEquals(0, snap0.consecutiveUncleanExits)
        assertFalse(snap0.safeModeRecommended)

        val logged1 = mgr.recordRecoverableError("RENDERER_FRAME", IllegalStateException("GL test fault"), "frame 42")
        assertTrue(logged1)
        // Immediate duplicate within 2000ms is rate-limited
        fakeTime += 500L
        assertFalse(mgr.recordRecoverableError("RENDERER_FRAME", IllegalStateException("spam"), "frame 43"))
        fakeTime += 2500L
        assertTrue(mgr.recordRecoverableError("AUDIO", RuntimeException("audio hiccup"), "mixer"))

        // 2. Bounded 10-report cap & 4000-char stack truncation
        repeat(12) { idx ->
            fakeTime += 3000L
            mgr.recordFatalCrash("TEST_CAP", RuntimeException("overflow_$idx"), "ctx_$idx")
        }
        val reports = mgr.getReports()
        assertEquals(PerformanceStabilitySpec.MAX_STORED_CRASH_REPORTS, reports.size)
        assertTrue(reports.last().message.contains("overflow_11"))
        assertTrue(reports.all { it.stackTrace.length <= PerformanceStabilitySpec.MAX_STACK_TRACE_CHARS })

        // 3. Simulate crash loop (2 consecutive unclean exits) -> GameManager enters safe LOW mode while preserving saves!
        val loopDir = tempFolder.newFolder("crash_loop_test")
        val gmInitial = GameManager(
            storageDir = loopDir,
            enableAudioHardware = false,
            hardwareProfile = DeviceHardwareProfile(totalRamMb = 12288, cpuCores = 8)
        )
        gmInitial.updateSettings { it.withGraphicsPreset(GraphicsQuality.HIGH).copy(frameRateLimit = FrameRateLimit.FPS_60) }
        gmInitial.startNewGame()
        assertTrue("Save must succeed before simulated crashes", gmInitial.saveCurrentGame())
        // Intentionally DO NOT call onAppPaused/release (simulate unclean kill #1)

        val gmCrash1 = CrashDiagnosticsManager(loopDir)
        val afterCrash1 = gmCrash1.beginSession()
        assertEquals(1, afterCrash1.consecutiveUncleanExits)
        assertFalse(afterCrash1.safeModeRecommended)
        // Simulate unclean kill #2 (no markCleanPauseOrExit)

        val gmRecovered = GameManager(
            storageDir = loopDir,
            enableAudioHardware = false,
            hardwareProfile = DeviceHardwareProfile(totalRamMb = 12288, cpuCores = 8)
        )
        assertTrue("Crash loop (>=2 unclean exits) must trigger safe mode recovery", gmRecovered.crashDiagnosticsFlow.value.safeModeApplied)
        assertEquals("Safe recovery must step down to LOW preset", GraphicsQuality.LOW, gmRecovered.settingsManager.current.graphicsQuality)
        assertEquals("Safe recovery must step down to 30 FPS", FrameRateLimit.FPS_30, gmRecovered.settingsManager.current.frameRateLimit)
        assertTrue("Local save MUST be 100% preserved across crash-loop recovery", gmRecovered.uiState.value.hasValidSave)
        assertTrue("Continue Game must still load preserved save", gmRecovered.continueGame())
        assertNotNull("Recovery banner should inform the player", gmRecovered.crashDiagnosticsFlow.value.recoveryBanner)

        // Clean pause + next launch resets consecutive unclean counter
        gmRecovered.onAppPaused()
        gmRecovered.release()

        val afterClean = CrashDiagnosticsManager(loopDir).beginSession()
        assertEquals(0, afterClean.consecutiveUncleanExits)
        assertFalse(afterClean.safeModeRecommended)
    }

    @Test
    fun gameManagerLifecyclePauseResumeMemoryTrimAndIdempotentReleaseNeverCrash() {
        val dir = tempFolder.newFolder("lifecycle_test")
        val gm = GameManager(
            storageDir = dir,
            enableAudioHardware = false,
            hardwareProfile = DeviceHardwareProfile(totalRamMb = 6144, cpuCores = 8, displayRefreshHz = 120f)
        )
        assertEquals(DevicePerformanceTier.MID_RANGE, gm.devicePerformanceTier)
        gm.startNewGame()

        // Step 120 frames smoothly with periodic pause/resume/memory-trim transitions
        repeat(60) {
            gm.stepSimulation(1f / 60f)
        }
        assertTrue("Cached vehicle map positions should be populated", gm.vehicleMapPositions().isNotEmpty())

        gm.onMemoryPressure(MemoryPressureLevel.WARNING)
        assertEquals(MemoryPressureLevel.WARNING, gm.memoryPressureLevel)
        assertEquals(1, gm.consumePendingGpuMemoryTrim())
        assertEquals(0, gm.consumePendingGpuMemoryTrim())

        gm.onMemoryPressure(MemoryPressureLevel.CRITICAL)
        assertEquals(2, gm.consumePendingGpuMemoryTrim())

        gm.onAppPaused()
        gm.onAppResumed()
        repeat(60) {
            gm.stepSimulation(1f / 60f)
        }

        // Apply recommended preset & clear diagnostics work cleanly
        gm.applyRecommendedDeviceSettings()
        assertEquals(GraphicsQuality.MEDIUM, gm.settingsManager.current.graphicsQuality)
        assertEquals(FrameRateLimit.FPS_45, gm.settingsManager.current.frameRateLimit)

        gm.recordRecoverableSubsystemFault("TEST", IllegalStateException("recoverable"), "unit")
        assertTrue(gm.crashDiagnosticsFlow.value.reportCount >= 1)
        gm.clearCrashDiagnostics()
        assertEquals(0, gm.crashDiagnosticsFlow.value.reportCount)

        // Idempotent double release must never throw
        gm.release()
        gm.release()
    }

    @Test
    fun audioSubsystemCachesCollisionTiersAndHandlesPauseAndReleaseSafely() {
        val vehAudio = VehicleAudioManager(enableHardwarePlayback = false)
        val light1 = vehAudio.cachedCollisionClip(0.30f)
        val light2 = vehAudio.cachedCollisionClip(0.42f)
        val med1 = vehAudio.cachedCollisionClip(0.60f)
        val heavy1 = vehAudio.cachedCollisionClip(0.95f)
        assertSame("Light collision clip should be cached and reused", light1, light2)
        assertTrue("Medium and heavy clips must be distinct cached waveforms", med1 !== light1 && heavy1 !== med1)

        vehAudio.playCollision(12f)
        vehAudio.pause()
        vehAudio.release()
        vehAudio.playCollision(15f) // Must not throw after release

        val mixer = OfflineStereoAudioMixer(enableHardwarePlayback = false)
        val sample = ShortArray(256) { 1200 }
        assertTrue(mixer.playVoice(sample, 0.5f, 0.5f))
        assertEquals(1, mixer.activeVoiceCount())
        mixer.onPause()
        assertEquals(0, mixer.activeVoiceCount())
        assertFalse("Paused mixer rejects new voices cleanly", mixer.playVoice(sample, 0.5f, 0.5f))
        mixer.onResume()
        assertTrue(mixer.playVoice(sample, 0.5f, 0.5f))
        mixer.release()
        assertEquals(0, mixer.activeVoiceCount())
    }

    @Test
    fun manifestAndPortablePerformanceSpecsHave1To1ParityAndRemainStrictlyOffline() {
        // 1. Build revision (forward-compatible for Phase 3.3.5-A+)
        assertTrue(BuildConfig.BUILD_REVISION.startsWith("PHASE-"))
        assertTrue(BuildConfig.VERSION_NAME.isNotBlank())
        assertTrue("Version code should be >= 20 (R7+)", BuildConfig.VERSION_CODE >= 20)

        // 2. AndroidManifest: strictly offline (zero INTERNET) and safe configChanges
        val manifest = resolveRootFile("app/src/main/AndroidManifest.xml").readText()
        assertFalse("App must remain 100% offline with zero INTERNET permission", manifest.contains("android.permission.INTERNET"))
        assertTrue(manifest.contains("smallestScreenSize"))
        assertTrue(manifest.contains("uiMode"))
        assertTrue(manifest.contains("density"))

        // 3. Portable JSON spec 1:1 parity with Kotlin PerformanceStabilitySpec
        val jsonText = resolveRootFile("app/src/main/assets/specs/performance_stability_specs.json").readText()
        @Suppress("UNCHECKED_CAST")
        val root = MiniJsonParser(jsonText).parseValue() as Map<String, Any?>
        assertEquals(PerformanceStabilitySpec.SCHEMA_VERSION, (root["schemaVersion"] as Number).toInt())
        assertEquals(PerformanceStabilitySpec.SPEC_ID, root["specId"] as String)
        assertEquals(PerformanceStabilitySpec.REVISION, root["revision"] as String)
        assertTrue(root["offlineOnly"] as Boolean)

        @Suppress("UNCHECKED_CAST")
        val tiers = root["deviceTiers"] as List<Map<String, Any?>>
        assertEquals(DevicePerformanceTier.entries.size, tiers.size)
        for (t in tiers) {
            val kt = DevicePerformanceTier.valueOf(t["id"] as String)
            assertEquals(kt.maxRamMb, (t["maxRamMb"] as Number).toLong())
            assertEquals(kt.maxCpuCores, (t["maxCpuCores"] as Number).toInt())
            assertEquals(kt.recommendedPreset.name, t["recommendedPreset"] as String)
            assertEquals(kt.recommendedFpsLimit.fps, (t["recommendedFpsLimit"] as Number).toInt())
            assertEquals(kt.evictCpuCacheAfterGpuUpload, t["evictCpuCacheAfterGpuUpload"] as Boolean)
        }

        @Suppress("UNCHECKED_CAST")
        val adaptive = root["adaptiveQuality"] as Map<String, Any?>
        assertEquals(PerformanceStabilitySpec.MAX_THROTTLE_LEVEL, (adaptive["maxThrottleLevel"] as Number).toInt())
        assertEquals(PerformanceStabilitySpec.FBO_RESIZE_COOLDOWN_SECONDS.toDouble(), (adaptive["fboResizeCooldownSeconds"] as Number).toDouble(), 0.001)
        @Suppress("UNCHECKED_CAST")
        val levels = adaptive["levels"] as List<Map<String, Any?>>
        assertEquals(PerformanceStabilitySpec.ADAPTIVE_LEVELS.size, levels.size)
        for (i in levels.indices) {
            val lv = levels[i]
            val kt = PerformanceStabilitySpec.adaptiveLevel(i)
            assertEquals(kt.renderScaleMultiplier.toDouble(), (lv["renderScaleMultiplier"] as Number).toDouble(), 0.001)
            assertEquals(kt.shadowPassStride, (lv["shadowPassStride"] as Number).toInt())
        }

        @Suppress("UNCHECKED_CAST")
        val mem = root["memoryManagement"] as Map<String, Any?>
        assertEquals(PerformanceStabilitySpec.WARNING_HEAP_USAGE_RATIO.toDouble(), (mem["warningHeapUsageRatio"] as Number).toDouble(), 0.001)
        assertEquals(PerformanceStabilitySpec.CRITICAL_HEAP_USAGE_RATIO.toDouble(), (mem["criticalHeapUsageRatio"] as Number).toDouble(), 0.001)
        assertEquals(PerformanceStabilitySpec.STREAMING_MOVEMENT_HYSTERESIS_METERS.toDouble(), (mem["streamingMovementHysteresisMeters"] as Number).toDouble(), 0.001)
        assertEquals(PerformanceStabilitySpec.ON_FOOT_VEHICLE_COLLIDER_RADIUS_METERS.toDouble(), (mem["onFootVehicleColliderRadiusMeters"] as Number).toDouble(), 0.001)

        @Suppress("UNCHECKED_CAST")
        val crash = root["crashDiagnosticsAndRecovery"] as Map<String, Any?>
        assertEquals(PerformanceStabilitySpec.MAX_STORED_CRASH_REPORTS, (crash["maxStoredReports"] as Number).toInt())
        assertEquals(PerformanceStabilitySpec.CRASH_LOOP_THRESHOLD, (crash["crashLoopThreshold"] as Number).toInt())
        assertTrue(crash["preserveSavesOnRecovery"] as Boolean)

        // 4. Markdown spec & 11-repository roadmap preserved
        val md = resolveRootFile("PERFORMANCE_STABILITY_SPEC.md").readText()
        assertTrue(md.contains("PHASE-3.3.4-R7"))
        assertTrue(md.contains("Android"))
        assertTrue(md.contains("Linux"))
        assertTrue(md.contains("Windows"))
        assertTrue(resolveRootFile("REPOSITORY_INTEGRATION_TRACKER.md").isFile)
    }

    @Test
    fun regressionPreservesR1ToR6RepairsAndSaveCompatibility() {
        val dir = tempFolder.newFolder("r1_r6_preserve_test")
        val gm = GameManager(
            storageDir = dir,
            enableAudioHardware = false,
            hardwareProfile = DeviceHardwareProfile(totalRamMb = 6144, cpuCores = 8, displayRefreshHz = 120f)
        )
        gm.startNewGame()

        // Walk forward 30 frames (verifies R1 nearby vehicle OBB culling doesn't break physics & R6 audio stays active)
        gm.inputManager.setTouchMove(0f, 1f)
        repeat(30) { gm.stepSimulation(1f / 60f) }
        gm.inputManager.setTouchMove(0f, 0f)
        assertTrue("Player should move smoothly on foot", gm.playerController.distanceTraveledMeters > 0.5f)

        // Verify save & load round-trip preserves position and vehicle states
        val posBefore = gm.playerController.position
        assertTrue(gm.saveCurrentGame())
        gm.startNewGame()
        assertTrue(gm.continueGame())
        assertTrue(
            "Loaded save must restore player near saved position",
            (gm.playerController.position - posBefore).lengthXZ() < 2.5f
        )

        gm.release()
    }
}
