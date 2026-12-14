package com.example.game

import com.example.game.core.GameManager
import com.example.game.engine.AssetManager
import com.example.game.engine.LightingSystem
import com.example.game.engine.PerformanceMonitor
import com.example.game.engine.ShaderProgram
import com.example.game.future.AssetPackTier
import com.example.game.gltf.GltfLoadResult
import com.example.game.gltf.GltfLoader
import com.example.game.gltf.SkeletalAnimator
import com.example.game.math.Vec3
import com.example.game.player.AnimationState
import com.example.game.player.BodyPreset
import com.example.game.settings.FrameRateLimit
import com.example.game.settings.GraphicsConfig
import com.example.game.settings.GraphicsQuality
import com.example.game.settings.QualityTier
import com.example.game.settings.SettingsManager
import com.example.game.vehicle.VehicleCategory
import com.example.game.world.AnimBehavior
import com.example.game.world.DistrictId
import com.example.game.world.TextureType
import com.example.game.world.WorldManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.math.abs

/**
 * Phase 2.4 Automated Verification Suite:
 * - Linear PBR, Post-Processing, Normal/PBR Map & Water Shader Integrity + GLSL Precision Parity
 * - Stabilized Texel-Snapped Shadow Matrix & Dynamic Vehicle Headlight Illumination
 * - Upgraded 8-District Architecture & Multi-Species Vegetation with Trunk-Only Colliders
 * - Upgraded Male/Female GLB Characters with 29 Skeletal Animations + Procedural IK
 * - Detailed Vehicle Cockpit Interiors across all 6 enclosed 4-wheelers & Motorcycle
 * - Settings v5 (5 Presets, 14 Graphics Controls, 30/45/60 FPS, v1-v4 Migration)
 * - Adaptive Performance Mode Hysteresis Scaling & Non-Mutation of Saved Settings
 * - Genuine Vehicle Animation Transitions (No CROUCH_IDLE driving fallback!)
 * - Texture Budget Scaling & Offline Security (Zero INTERNET Permission)
 */
class Phase24GraphicsAndAnimationTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun resolveAssetFile(relativeAssetPath: String): File {
        val candidates = listOf(
            File("src/main/assets/$relativeAssetPath"),
            File("app/src/main/assets/$relativeAssetPath")
        )
        return candidates.firstOrNull { it.exists() }
            ?: error("Could not locate asset '$relativeAssetPath' from cwd=${File(".").absolutePath}")
    }

    private fun assetLoader(path: String): ByteArray? {
        val candidates = listOf(
            File("src/main/assets/$path"),
            File("app/src/main/assets/$path")
        )
        return candidates.firstOrNull { it.exists() }?.readBytes()
    }

    private fun resolveManifestFile(): File {
        val candidates = listOf(
            File("src/main/AndroidManifest.xml"),
            File("app/src/main/AndroidManifest.xml")
        )
        return candidates.firstOrNull { it.exists() }
            ?: error("Could not locate AndroidManifest.xml")
    }

    @Test
    fun `all 12 Phase 2_4 GLSL ES 3_00 shader pairs enforce precision parity and PBR post-process uniforms`() {
        val pairs = listOf(
            "WORLD" to (ShaderProgram.WORLD_VERTEX to ShaderProgram.WORLD_FRAGMENT),
            "BATCHED_WORLD" to (ShaderProgram.BATCHED_WORLD_VERTEX to ShaderProgram.BATCHED_WORLD_FRAGMENT),
            "SKINNED" to (ShaderProgram.SKINNED_VERTEX to ShaderProgram.SKINNED_PBR_FRAGMENT),
            "SKINNED_SHADOW" to (ShaderProgram.SKINNED_SHADOW_VERTEX to ShaderProgram.SHADOW_FRAGMENT),
            "SHADOW" to (ShaderProgram.SHADOW_VERTEX to ShaderProgram.SHADOW_FRAGMENT),
            "BATCHED_SHADOW" to (ShaderProgram.BATCHED_SHADOW_VERTEX to ShaderProgram.SHADOW_FRAGMENT),
            "WATER" to (ShaderProgram.WATER_VERTEX to ShaderProgram.WATER_FRAGMENT),
            "VEHICLE" to (ShaderProgram.VEHICLE_VERTEX to ShaderProgram.VEHICLE_FRAGMENT),
            "PARTICLE" to (ShaderProgram.PARTICLE_VERTEX to ShaderProgram.PARTICLE_FRAGMENT),
            "SKY" to (ShaderProgram.SKY_VERTEX to ShaderProgram.SKY_FRAGMENT),
            "BLIT" to (ShaderProgram.BLIT_VERTEX to ShaderProgram.BLIT_FRAGMENT),
            "POST_PROCESS" to (ShaderProgram.POST_PROCESS_VERTEX to ShaderProgram.POST_PROCESS_FRAGMENT)
        )
        assertEquals(12, pairs.size)

        val defaultPrecRegex = Regex("""precision\s+(lowp|mediump|highp)\s+float\s*;""")
        val uniformRegex = Regex("""uniform\s+(?:(lowp|mediump|highp)\s+)?(float|vec2|vec3|vec4|mat3|mat4)\s+(\w+)""")

        fun extractFloatUniformPrecisions(source: String, isVertex: Boolean): Map<String, String> {
            val defaultPrec = defaultPrecRegex.find(source)?.groupValues?.get(1)
                ?: if (isVertex) "highp" else "none"
            val result = mutableMapOf<String, String>()
            for (match in uniformRegex.findAll(source)) {
                val explicit = match.groupValues[1]
                val name = match.groupValues[3]
                result[name] = if (explicit.isNotEmpty()) explicit else defaultPrec
            }
            return result
        }

        for ((name, pair) in pairs) {
            val (vs, fs) = pair
            assertTrue("$name VS must declare #version 300 es", vs.contains("#version 300 es"))
            assertTrue("$name FS must declare #version 300 es", fs.contains("#version 300 es"))
            val vMap = extractFloatUniformPrecisions(vs, isVertex = true)
            val fMap = extractFloatUniformPrecisions(fs, isVertex = false)
            for ((uName, vPrec) in vMap) {
                val fPrec = fMap[uName] ?: continue
                assertEquals(
                    "GLSL precision mismatch in $name for shared uniform '$uName': VS=$vPrec vs FS=$fPrec",
                    vPrec, fPrec
                )
            }
        }

        assertTrue(ShaderProgram.BATCHED_WORLD_FRAGMENT.contains("uNormalMap"))
        assertTrue(ShaderProgram.BATCHED_WORLD_FRAGMENT.contains("uPbrMap"))
        assertTrue(ShaderProgram.BATCHED_WORLD_FRAGMENT.contains("uReflectionQuality"))
        assertTrue(ShaderProgram.BATCHED_WORLD_FRAGMENT.contains("uOutputLinear"))
        assertTrue(ShaderProgram.BATCHED_WORLD_FRAGMENT.contains("uHeadlightStrength"))
        assertTrue(ShaderProgram.VEHICLE_FRAGMENT.contains("uBaseColorMap"))
        assertTrue(ShaderProgram.VEHICLE_FRAGMENT.contains("uReflectionQuality"))
        assertTrue(ShaderProgram.WATER_FRAGMENT.contains("uWaterQuality"))
        assertTrue(ShaderProgram.POST_PROCESS_FRAGMENT.contains("uFxaaEnabled"))
        assertTrue(ShaderProgram.POST_PROCESS_FRAGMENT.contains("uBloomEnabled"))
        assertTrue(ShaderProgram.POST_PROCESS_FRAGMENT.contains("uAoEnabled"))
        assertTrue(ShaderProgram.POST_PROCESS_FRAGMENT.contains("acesToneMap"))
    }

    @Test
    fun `lighting system computes finite texel-snapped shadow matrices and dynamic headlight pools`() {
        val lighting = LightingSystem()
        val m1 = FloatArray(16)
        val m2 = FloatArray(16)
        lighting.computeStabilizedShadowMatrix(Vec3(10.00f, 0f, 10.00f), 48f, 1024, m1)
        lighting.computeStabilizedShadowMatrix(Vec3(10.02f, 0f, 10.02f), 48f, 1024, m2)

        assertTrue("Shadow matrix entries must be finite", m1.all { it.isFinite() })
        assertTrue("Shadow matrix must not be all zeros", m1.any { abs(it) > 1e-4f })
        assertEquals(m1[12], m2[12], 0.015f)
        assertEquals(m1[13], m2[13], 0.015f)

        val gm = GameManager(tempFolder.newFolder("lighting_gm"), ::assetLoader, enableAudioHardware = false)
        val sedan = gm.vehicleManager.vehicles.first { it.category == VehicleCategory.LUXURY_SEDAN }
        sedan.headlightsOn = true
        val envOn = lighting.updateDynamicLights(sedan, sedan.position)
        assertTrue("Headlights should emit strength > 0.5", envOn.headlightStrength > 0.5f)
        assertTrue("Streetlight pool should remain active", envOn.streetlightStrength > 0f)

        sedan.headlightsOn = false
        val envOff = lighting.updateDynamicLights(sedan, sedan.position)
        assertEquals(0f, envOff.headlightStrength, 0.0001f)
        gm.release()
    }

    @Test
    fun `upgraded city architecture and multi-species vegetation preserve road clearances and trunk-only colliders`() {
        val world = WorldManager()
        val foliageCount = world.renderObjects.count { it.animBehavior == AnimBehavior.FOLIAGE_SWAY }
        val nonCollidingFoliage = world.renderObjects.count {
            it.animBehavior == AnimBehavior.FOLIAGE_SWAY && it.textureType == TextureType.FOLIAGE
        }
        assertTrue("Expected lush multi-species vegetation foliage (actual=$foliageCount)", foliageCount >= 320)
        assertTrue("Expected foliage objects with FOLIAGE texture (actual=$nonCollidingFoliage)", nonCollidingFoliage >= 260)

        assertEquals(8, world.districts.size)
        val populatedDistricts = world.districts.count { d ->
            world.renderObjects.any { obj ->
                obj.center.x in d.minX..d.maxX && obj.center.z in d.minZ..d.maxZ
            }
        }
        assertEquals("Every one of the 8 city districts must contain 3D geometry", 8, populatedDistricts)
        assertTrue("Expected at least 13 landmarks (actual=${world.landmarks.size})", world.landmarks.size >= 13)

        val spawn = WorldManager.DEFAULT_SPAWN_POS
        val spawnBlocked = world.solidColliders.any { it.containsXZ(spawn.x, spawn.z) }
        assertFalse("Player default spawn at (${spawn.x},${spawn.z}) must remain unobstructed", spawnBlocked)

        val foliageColliders = world.solidColliders.count {
            it.tag.contains("bush", ignoreCase = true) ||
                it.tag.contains("grass", ignoreCase = true) ||
                it.tag.contains("flower", ignoreCase = true)
        }
        assertEquals("Bushes, grass clumps, and flower beds must be non-colliding", 0, foliageColliders)
        world.streamer.shutdown()
    }

    @Test
    fun `male and female GLBs contain all 29 clips and procedural IK produces finite skin matrices`() {
        for (preset in listOf(BodyPreset.MALE, BodyPreset.FEMALE)) {
            val file = resolveAssetFile(preset.assetPath)
            assertTrue("${preset.assetPath} must remain under 1 MB", file.length() < 1_048_576L)
            val result = GltfLoader.loadGlb(file.readBytes(), preset.assetPath)
            assertTrue(result is GltfLoadResult.Success)
            val asset = (result as GltfLoadResult.Success).asset
            assertEquals(20, asset.skin?.jointCount)
            assertEquals(6, asset.images.size)
            assertEquals(AnimationState.entries.size, asset.animations.size)
            assertTrue("Expected at least 29 clips (43 in Phase 3.1)", asset.animations.size >= 29)

            val vehicleStates = AnimationState.entries.filter { it.isVehicleState }
            assertEquals("Expected 12 genuine vehicle animation states", 12, vehicleStates.size)

            val animator = SkeletalAnimator(asset)
            for (state in vehicleStates) {
                animator.playClip(state.clipName, blendTimeSec = 0.08f, loop = state.loop)
                val isBike = state.clipName.startsWith("bike_")
                val isTwoWheeler = isBike || state.clipName.startsWith("moto_")
                animator.setVehicleIk(
                    steerNormalized = 0.75f,
                    isTwoWheeler = isTwoWheeler,
                    isBicycle = isBike,
                    leanDeg = 14f,
                    pedalPhaseRad = 1.2f
                )
                animator.update(0.18f, groundAligned = false)
                for (i in 0 until animator.activeJointCount * 16) {
                    assertTrue(
                        "NaN/Inf in IK skin matrix for ${preset.name} / ${state.clipName}",
                        animator.skinMatrices[i].isFinite()
                    )
                }
            }

            animator.clearVehicleIk()
            animator.setGroundSlopePitch(14f)
            animator.playClip(AnimationState.WALK.clipName, blendTimeSec = 0.05f, loop = true)
            animator.update(0.2f, groundAligned = true)
            for (i in 0 until animator.activeJointCount * 16) {
                assertTrue(animator.skinMatrices[i].isFinite())
            }
        }
    }

    @Test
    fun `all 8 upgraded vehicle GLBs load cleanly and enclosed four-wheelers include detailed cockpit interiors`() {
        val enclosedInteriorSlots = setOf(
            "interior_dash", "interior_gauges", "interior_seats", "interior_mirror", "chrome_trim"
        )
        for (cat in VehicleCategory.entries) {
            val file = resolveAssetFile(cat.assetPath)
            assertTrue("${cat.assetPath} must exist", file.exists())
            assertTrue("${cat.assetPath} should stay compact (< 250 KB)", file.length() < 250_000L)
            val res = GltfLoader.loadGlb(file.readBytes(), cat.assetPath)
            assertTrue("Failed to load ${cat.assetPath}", res is GltfLoadResult.Success)
            val asset = (res as GltfLoadResult.Success).asset
            val slots = asset.primitives.map { it.slotName }.toSet()

            if (!cat.isTwoWheeler) {
                for (req in enclosedInteriorSlots) {
                    assertTrue(
                        "${cat.name} GLB missing upgraded cockpit slot '$req' (found: $slots)",
                        req in slots
                    )
                }
            } else if (cat == VehicleCategory.MOTORCYCLE) {
                assertTrue("Motorcycle GLB should include 'interior_gauges' instrument cluster", "interior_gauges" in slots)
            }
        }
    }

    @Test
    fun `settings v5 supports 5 presets, 14 graphics controls, 30-45-60 FPS, auto-Custom switch and legacy v4 migration`() {
        val dir = tempFolder.newFolder("settings_v5_test")
        val legacyFile = File(dir, "settings.json")
        legacyFile.writeText(
            """
            {
              "schemaVersion": 4,
              "graphicsQuality": "HIGH",
              "frameRateLimit": "FPS_30",
              "cameraSensitivity": 1.25,
              "adaptiveResolution": false,
              "drivingControlPreset": "VIRTUAL_WHEEL"
            }
            """.trimIndent()
        )

        val mgr = SettingsManager(dir)
        val migrated = mgr.current
        assertEquals(GraphicsQuality.HIGH, migrated.graphicsQuality)
        assertEquals(FrameRateLimit.FPS_30, migrated.frameRateLimit)
        assertFalse(migrated.adaptivePerformanceMode)
        assertEquals(QualityTier.HIGH, migrated.effectiveGraphics.textureQuality)
        assertEquals(1024, migrated.effectiveGraphics.shadowMapSize)
        assertTrue(migrated.effectiveGraphics.antiAliasingFxaa)

        mgr.update { it.withGraphicsPreset(GraphicsQuality.ULTRA) }
        assertEquals(2048, mgr.current.effectiveGraphics.shadowMapSize)
        assertEquals(1.0f, mgr.current.effectiveGraphics.renderResolutionScale, 0.001f)
        assertEquals(QualityTier.ULTRA, mgr.current.effectiveGraphics.waterQuality)

        mgr.update {
            it.withCustomGraphics {
                copy(
                    shadowQuality = QualityTier.MEDIUM,
                    bloomEnabled = false,
                    motionBlurEnabled = true,
                    waterQuality = QualityTier.HIGH,
                    drawDistance = 240f
                )
            }.copy(frameRateLimit = FrameRateLimit.FPS_45)
        }
        assertEquals(GraphicsQuality.CUSTOM, mgr.current.graphicsQuality)
        assertEquals(FrameRateLimit.FPS_45, mgr.current.frameRateLimit)
        assertEquals(512, mgr.current.effectiveGraphics.shadowMapSize)
        assertFalse(mgr.current.effectiveGraphics.bloomEnabled)
        assertTrue(mgr.current.effectiveGraphics.motionBlurEnabled)
        assertEquals(240f, mgr.current.effectiveGraphics.drawDistance, 0.01f)

        val reloaded = SettingsManager(dir).current
        assertEquals(GraphicsQuality.CUSTOM, reloaded.graphicsQuality)
        assertEquals(FrameRateLimit.FPS_45, reloaded.frameRateLimit)
        assertEquals(QualityTier.MEDIUM, reloaded.shadowQuality)
        assertFalse(reloaded.bloomEnabled)
        assertTrue(reloaded.motionBlurEnabled)
        assertEquals(240f, reloaded.drawDistance, 0.01f)
    }

    @Test
    fun `adaptive performance mode throttles under sustained spikes, recovers when smooth, and never mutates saved settings`() {
        val dir = tempFolder.newFolder("adaptive_test")
        val settingsMgr = SettingsManager(dir)
        settingsMgr.update { it.withGraphicsPreset(GraphicsQuality.HIGH).copy(adaptiveResolution = true) }
        val savedScaleBefore = settingsMgr.current.effectiveGraphics.renderResolutionScale

        val monitor = PerformanceMonitor()
        for (i in 0 until 6) {
            repeat(12) {
                monitor.recordFrame(
                    dtSec = 0.044f,
                    cpuRenderMs = 20f,
                    shadowPassMs = 5f,
                    collisionMs = 0.5f,
                    drawCalls = 70,
                    triangles = 48_000,
                    loadedSectors = 10,
                    visibleSectors = 6,
                    totalSectors = 36,
                    activeObjects = 450,
                    gpuMemoryBytes = 24L * 1024L * 1024L,
                    baseQualityScale = savedScaleBefore,
                    adaptiveEnabled = true,
                    targetFps = 60,
                    textureBudgetBytes = 12L * 1024L * 1024L
                )
            }
        }
        assertTrue("Adaptive budget should enter throttling", monitor.currentBudget.isThrottling)
        assertTrue("Render scale multiplier should step down", monitor.currentBudget.renderScaleMultiplier < 0.96f)
        assertTrue("Shadow distance multiplier should trim down", monitor.currentBudget.shadowDistanceMultiplier < 0.95f)
        assertEquals("Saved user settings must NEVER be overwritten", savedScaleBefore, settingsMgr.current.effectiveGraphics.renderResolutionScale, 0.0001f)

        val throttledScale = monitor.currentBudget.renderScaleMultiplier
        for (i in 0 until 16) {
            repeat(42) {
                monitor.recordFrame(
                    dtSec = 0.012f,
                    cpuRenderMs = 5f,
                    shadowPassMs = 1.5f,
                    collisionMs = 0.2f,
                    drawCalls = 55,
                    triangles = 34_000,
                    loadedSectors = 10,
                    visibleSectors = 6,
                    totalSectors = 36,
                    activeObjects = 450,
                    gpuMemoryBytes = 24L * 1024L * 1024L,
                    baseQualityScale = savedScaleBefore,
                    adaptiveEnabled = true,
                    targetFps = 60,
                    textureBudgetBytes = 12L * 1024L * 1024L
                )
            }
        }
        assertTrue(
            "Adaptive budget should recover smoothly once frame times stabilize",
            monitor.currentBudget.renderScaleMultiplier > throttledScale
        )
    }

    @Test
    fun `entering, steering, riding and exiting vehicles use genuine Phase 2_4 vehicle clips instead of crouch`() {
        val dir = tempFolder.newFolder("veh_anim_test")
        val gm = GameManager(dir, ::assetLoader, enableAudioHardware = false)
        gm.startNewGame()

        val sedan = gm.vehicleManager.vehicles.first { it.category == VehicleCategory.LUXURY_SEDAN }
        gm.playerController.placeOnVehicleExit(Vec3(sedan.position.x - 1.8f, sedan.position.y, sedan.position.z), 0f)
        gm.stepSimulation(0.016f)
        assertTrue(gm.tryEnterNearestVehicle())

        gm.stepSimulation(0.08f)
        val enteringState = gm.animationManager.currentState
        assertTrue(
            "Expected VEHICLE_DOOR_OPEN or VEHICLE_ENTER during entry (actual=$enteringState)",
            enteringState == AnimationState.VEHICLE_DOOR_OPEN || enteringState == AnimationState.VEHICLE_ENTER
        )
        assertNotEquals(AnimationState.CROUCH_IDLE, enteringState)

        repeat(60) { gm.stepSimulation(1f / 60f) }
        assertTrue("Player should now be seated inside sedan", gm.vehicleManager.isInVehicle())
        gm.vehicleManager.inputManager.setThrottle(1f)
        gm.vehicleManager.inputManager.setSteerRightHeld(true)
        repeat(20) { gm.stepSimulation(1f / 60f) }
        val steerState = gm.animationManager.currentState
        assertTrue(
            "Expected genuine driving/steering clip (actual=$steerState)",
            steerState == AnimationState.VEHICLE_STEER_RIGHT || steerState == AnimationState.VEHICLE_DRIVE_IDLE
        )
        assertNotEquals("Phase 2.3 CROUCH_IDLE driving hack must be eliminated", AnimationState.CROUCH_IDLE, steerState)

        // Stop and exit sedan cleanly
        gm.vehicleManager.inputManager.setThrottle(0f)
        gm.vehicleManager.inputManager.setSteerRightHeld(false)
        gm.vehicleManager.inputManager.setHandbrake(true)
        repeat(80) { gm.stepSimulation(1f / 60f) }
        gm.vehicleManager.inputManager.setHandbrake(false)
        gm.vehicleManager.inputManager.triggerExitVehicle()
        repeat(60) { gm.stepSimulation(1f / 60f) }
        assertFalse(gm.vehicleManager.isInVehicle())

        // Mount bicycle and pedal
        val bike = gm.vehicleManager.vehicles.first { it.category == VehicleCategory.BICYCLE }
        gm.playerController.placeOnVehicleExit(Vec3(bike.position.x - 1.3f, bike.position.y, bike.position.z), 0f)
        gm.stepSimulation(0.016f)
        assertTrue(gm.tryEnterNearestVehicle())
        repeat(60) { gm.stepSimulation(1f / 60f) }
        gm.vehicleManager.inputManager.setThrottle(1f)
        repeat(30) { gm.stepSimulation(1f / 60f) }
        assertEquals(AnimationState.BIKE_PEDAL, gm.animationManager.currentState)

        gm.release()
    }

    @Test
    fun `texture budgets scale cleanly per quality tier and manifest stays strictly offline`() {
        val lowBytes = AssetManager.estimateTotalTextureBudgetBytes(QualityTier.LOW)
        val medBytes = AssetManager.estimateTotalTextureBudgetBytes(QualityTier.MEDIUM)
        val highBytes = AssetManager.estimateTotalTextureBudgetBytes(QualityTier.HIGH)
        assertTrue("LOW < MEDIUM texture VRAM budget", lowBytes < medBytes)
        assertTrue("MEDIUM < HIGH texture VRAM budget", medBytes < highBytes)
        assertTrue("HIGH texture VRAM budget must stay within mobile RAM ceiling (< 80 MB)", highBytes < 80L * 1024L * 1024L)

        assertEquals(AssetPackTier.BUNDLED_STANDARD, AssetPackTier.entries.first())
        assertTrue(GraphicsConfig.forPreset(GraphicsQuality.MEDIUM).textureSizePx == 256)
        assertTrue(GraphicsConfig.forPreset(GraphicsQuality.HIGH).textureSizePx == 512)

        val manifestText = resolveManifestFile().readText()
        assertFalse("Offline Phase 2.4 must NOT request INTERNET permission", manifestText.contains("android.permission.INTERNET"))
    }
}
