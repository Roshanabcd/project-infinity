package com.example.game.engine

import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import com.example.game.core.GameManager
import com.example.game.core.GameScreen
import com.example.game.gltf.GltfGpuCache
import com.example.game.math.AABB
import com.example.game.math.Frustum
import com.example.game.math.MathUtil
import com.example.game.math.Vec3
import com.example.game.npc.NpcAccessoryType
import com.example.game.npc.NpcLodLevel
import com.example.game.npc.TrafficSignalCycle
import com.example.game.player.BodyPreset
import com.example.game.settings.FrameRateLimit
import com.example.game.settings.GameSettings
import com.example.game.settings.GraphicsConfig
import com.example.game.settings.GraphicsQuality
import com.example.game.settings.QualityTier
import com.example.game.traffic.NpcDriverPhase
import com.example.game.traffic.TrafficLodLevel
import com.example.game.traffic.TrafficSignalColor
import com.example.game.vehicle.VehicleCameraMode
import com.example.game.vehicle.VehicleDriveType
import com.example.game.vehicle.VehicleInstance
import com.example.game.world.AnimBehavior
import com.example.game.world.MeshType
import com.example.game.world.SectorId
import com.example.game.world.TextureType
import com.example.game.world.WorldRenderObject
import com.example.game.world.WorldSectorCpuData
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

private class GpuSectorBatchEntry(
    val textureType: TextureType,
    val lodTier: Int,
    val isFoliage: Boolean,
    val castShadow: Boolean,
    val mesh: GpuBatchedMesh
)

private class GpuSector(
    val sectorId: SectorId,
    val bounds: AABB,
    val batches: List<GpuSectorBatchEntry>,
    val dynamicObjects: List<WorldRenderObject>,
    val staticObjectCount: Int,
    val estimatedGpuBytes: Long
) {
    fun delete() {
        for (b in batches) b.mesh.delete()
    }
}

/**
 * Phase 2.4 OpenGL ES 3.0 Renderer (`InfinityEngine`):
 * - Linear Cook-Torrance GGX PBR shading across world sectors, characters, vehicles & water
 * - Procedural Albedo + Tangent-Space Normal + Packed PBR (Roughness/Metallic/AO) texture sets
 *   that scale dynamically with Texture Quality (128px / 256px / 512px)
 * - Texel-snapped stabilized directional shadow mapping + dynamic headlight & urban streetlight pools
 * - Scalable offscreen HDR/RGBA8 Post-Processing pass (ACES Filmic, Bloom, FXAA, Contact AO,
 *   optional Motion Blur, subtle Garage/Menu DoF, CAS Sharpen) with zero-overhead direct/blit fallback
 * - Adaptive Performance Mode runtime budget scaling (render scale, shadow range, vegetation LOD,
 *   entity LOD cutoffs, sector upload budget) targeting 30/45/60 FPS without mutating saved settings
 * - 100% preserved Phase 2.1-R1 GPU-skinned glTF 2.0 character pipeline, Phase 2.2 36-sector streaming,
 *   and Phase 2.3 8-vehicle GLB + cockpit interior rendering pipeline
 */
class InfinityRenderer(
    private val gameManager: GameManager
) : GLSurfaceView.Renderer {

    private val assets = AssetManager()
    private val gltfGpuCache = GltfGpuCache()
    private val characterRenderer = CharacterRenderer()
    private val vehicleRenderer = VehicleRenderer()
    private val staticPropRenderer = StaticPropRenderer()
    private val lightingSystem = LightingSystem()
    private val frustum = Frustum()
    private val performanceMonitor = PerformanceMonitor()
    private val framePacer = FramePacer()

    // Active GPU-resident streamed sectors (created/deleted strictly on the GL thread)
    private val gpuSectors = HashMap<SectorId, GpuSector>(20)
    private val visibleSectorsScratch = ArrayList<GpuSector>(16)
    private val combinedRenderVehiclesScratch = ArrayList<VehicleInstance>(80)
    private val shadowVehiclesScratch = ArrayList<VehicleInstance>(64)
    private val trimEvictIdsScratch = ArrayList<SectorId>(16)
    private var cachedWaterBounds: Array<AABB>? = null
    private val glDrawNone = intArrayOf(GLES30.GL_NONE)
    private var totalSectorGpuBytes: Long = 0L
    private var renderFrameCounter: Long = 0L
    private var lastShadowFocusX: Float = Float.NaN
    private var lastShadowFocusZ: Float = Float.NaN
    private var lastBaseUserScale: Float = -1f
    private var lastWantHdr: Boolean = false
    @Volatile private var glResourcesReady: Boolean = false
    @Volatile private var runtimeDisablePostFx: Boolean = false

    private lateinit var worldShader: ShaderProgram
    private lateinit var batchedWorldShader: ShaderProgram
    private lateinit var shadowShader: ShaderProgram
    private lateinit var batchedShadowShader: ShaderProgram
    private lateinit var skinnedShader: ShaderProgram
    private lateinit var skinnedShadowShader: ShaderProgram
    private lateinit var vehicleShader: ShaderProgram
    private lateinit var particleShader: ShaderProgram
    private lateinit var waterShader: ShaderProgram
    private lateinit var skyShader: ShaderProgram
    private lateinit var blitShader: ShaderProgram
    private lateinit var postProcessShader: ShaderProgram

    // Cached uniform locations for standard world shader (Studio turntable & dynamic animated props)
    private var wModel = -1; private var wViewProj = -1; private var wLightSpace = -1
    private var wUvScale = -1; private var wColorTint = -1; private var wSunDir = -1
    private var wCameraPos = -1; private var wEmissive = -1; private var wShininess = -1
    private var wSpecular = -1; private var wShadowsOn = -1; private var wPcfOn = -1
    private var wEnhSpec = -1; private var wNormalOn = -1; private var wReflQuality = -1
    private var wOutputLinear = -1; private var wFogStart = -1; private var wFogEnd = -1
    private var wDiffuseMap = -1; private var wShadowMap = -1
    private var wNormalMap = -1; private var wPbrMap = -1
    private var wHeadlightPos = -1; private var wHeadlightDir = -1; private var wHeadlightStrength = -1

    // Cached uniform locations for Batched Static Sector shader
    private var bwViewProj = -1; private var bwLightSpace = -1; private var bwTime = -1
    private var bwFoliageSway = -1; private var bwSunDir = -1; private var bwCameraPos = -1
    private var bwShadowsOn = -1; private var bwPcfOn = -1; private var bwEnhSpec = -1
    private var bwNormalOn = -1; private var bwReflQuality = -1; private var bwOutputLinear = -1
    private var bwFogStart = -1; private var bwFogEnd = -1
    private var bwDiffuseMap = -1; private var bwShadowMap = -1
    private var bwNormalMap = -1; private var bwPbrMap = -1
    private var bwHeadlightPos = -1; private var bwHeadlightDir = -1; private var bwHeadlightStrength = -1
    private var bwStreetlightPos = -1; private var bwStreetlightStrength = -1

    // Cached uniform locations for Batched Shadow, Water, Sky, Blit & Post-Process shaders
    private var bshLightSpace = -1
    private var waterModel = -1; private var waterViewProj = -1; private var waterTime = -1
    private var waterSunDir = -1; private var waterCamPos = -1; private var waterFogStart = -1
    private var waterFogEnd = -1; private var waterQualityLoc = -1; private var waterOutputLinearLoc = -1

    private var skyViewProjLoc = -1; private var skySunDirLoc = -1
    private var skyStudioBgLoc = -1; private var skyTimeLoc = -1; private var skyOutputLinearLoc = -1
    private var blitTexLoc = -1

    private var ppSceneTex = -1; private var ppTexelSize = -1
    private var ppFxaa = -1; private var ppBloom = -1; private var ppAo = -1
    private var ppMotionBlurAmt = -1; private var ppMotionBlurDir = -1
    private var ppDofStrength = -1; private var ppSharpenAmt = -1

    private lateinit var skinnedUniforms: SkinnedPbrUniforms
    private lateinit var skinnedShadowUniforms: SkinnedShadowUniforms

    private var screenWidth = 1280
    private var screenHeight = 720

    private var sceneFbo = 0
    private var sceneColorTex = 0
    private var sceneDepthRbo = 0
    private var currentFboW = 0
    private var currentFboH = 0
    private var sceneFboHdr = false

    private var shadowFbo = 0
    private var shadowDepthTex = 0
    private var currentShadowSize = 0

    // Reusable matrices (zero per-frame heap allocations)
    private val viewMatrix = FloatArray(16)
    private val projMatrix = FloatArray(16)
    private val viewProjMatrix = FloatArray(16)
    private val viewNoTranslate = FloatArray(16)
    private val skyViewProj = FloatArray(16)
    private val lightViewMatrix = FloatArray(16)
    private val lightProjMatrix = FloatArray(16)
    private val lightSpaceMatrix = FloatArray(16)
    private val studioPedestalMatrix = FloatArray(16)
    private val studioRingMatrix = FloatArray(16)
    private val dynamicModelMatrix = FloatArray(16)
    private val waterModelMatrix = FloatArray(16)

    private val studioKeyDir = Vec3(0.42f, 0.62f, 0.66f).normalized()

    private var lastFrameNanos = System.nanoTime()
    private var elapsedTimeSec = 0f
    private var prevCamForwardX = 0f
    private var prevCamForwardZ = 1f

    @Volatile var lastFrameCpuMs: Float = 0f
        private set
    @Volatile var lastDrawCallCount: Int = 0
        private set
    private var frameTriangles: Int = 0
    private var frameShadowMs: Float = 0f

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glEnable(GLES30.GL_CULL_FACE)
        GLES30.glCullFace(GLES30.GL_BACK)
        GLES30.glClearColor(0.08f, 0.10f, 0.16f, 1f)

        worldShader = ShaderProgram(ShaderProgram.WORLD_VERTEX, ShaderProgram.WORLD_FRAGMENT)
        batchedWorldShader = ShaderProgram(ShaderProgram.BATCHED_WORLD_VERTEX, ShaderProgram.BATCHED_WORLD_FRAGMENT)
        shadowShader = ShaderProgram(ShaderProgram.SHADOW_VERTEX, ShaderProgram.SHADOW_FRAGMENT)
        batchedShadowShader = ShaderProgram(ShaderProgram.BATCHED_SHADOW_VERTEX, ShaderProgram.SHADOW_FRAGMENT)
        skinnedShader = ShaderProgram(ShaderProgram.SKINNED_VERTEX, ShaderProgram.SKINNED_PBR_FRAGMENT)
        skinnedShadowShader = ShaderProgram(ShaderProgram.SKINNED_SHADOW_VERTEX, ShaderProgram.SHADOW_FRAGMENT)
        vehicleShader = ShaderProgram(ShaderProgram.VEHICLE_VERTEX, ShaderProgram.VEHICLE_FRAGMENT)
        particleShader = ShaderProgram(ShaderProgram.PARTICLE_VERTEX, ShaderProgram.PARTICLE_FRAGMENT)
        waterShader = ShaderProgram(ShaderProgram.WATER_VERTEX, ShaderProgram.WATER_FRAGMENT)
        skyShader = ShaderProgram(ShaderProgram.SKY_VERTEX, ShaderProgram.SKY_FRAGMENT)
        blitShader = ShaderProgram(ShaderProgram.BLIT_VERTEX, ShaderProgram.BLIT_FRAGMENT)
        postProcessShader = ShaderProgram(ShaderProgram.POST_PROCESS_VERTEX, ShaderProgram.POST_PROCESS_FRAGMENT)

        wModel = worldShader.uniform("uModel")
        wViewProj = worldShader.uniform("uViewProj")
        wLightSpace = worldShader.uniform("uLightSpaceMatrix")
        wUvScale = worldShader.uniform("uUvScale")
        wColorTint = worldShader.uniform("uColorTint")
        wSunDir = worldShader.uniform("uSunDir")
        wCameraPos = worldShader.uniform("uCameraPos")
        wEmissive = worldShader.uniform("uEmissive")
        wShininess = worldShader.uniform("uShininess")
        wSpecular = worldShader.uniform("uSpecularStrength")
        wShadowsOn = worldShader.uniform("uShadowsEnabled")
        wPcfOn = worldShader.uniform("uPcfEnabled")
        wEnhSpec = worldShader.uniform("uEnhancedSpecular")
        wNormalOn = worldShader.uniform("uNormalMapEnabled")
        wReflQuality = worldShader.uniform("uReflectionQuality")
        wOutputLinear = worldShader.uniform("uOutputLinear")
        wFogStart = worldShader.uniform("uFogStart")
        wFogEnd = worldShader.uniform("uFogEnd")
        wDiffuseMap = worldShader.uniform("uDiffuseMap")
        wShadowMap = worldShader.uniform("uShadowMap")
        wNormalMap = worldShader.uniform("uNormalMap")
        wPbrMap = worldShader.uniform("uPbrMap")
        wHeadlightPos = worldShader.uniform("uHeadlightPos")
        wHeadlightDir = worldShader.uniform("uHeadlightDir")
        wHeadlightStrength = worldShader.uniform("uHeadlightStrength")

        bwViewProj = batchedWorldShader.uniform("uViewProj")
        bwLightSpace = batchedWorldShader.uniform("uLightSpaceMatrix")
        bwTime = batchedWorldShader.uniform("uTime")
        bwFoliageSway = batchedWorldShader.uniform("uFoliageSway")
        bwSunDir = batchedWorldShader.uniform("uSunDir")
        bwCameraPos = batchedWorldShader.uniform("uCameraPos")
        bwShadowsOn = batchedWorldShader.uniform("uShadowsEnabled")
        bwPcfOn = batchedWorldShader.uniform("uPcfEnabled")
        bwEnhSpec = batchedWorldShader.uniform("uEnhancedSpecular")
        bwNormalOn = batchedWorldShader.uniform("uNormalMapEnabled")
        bwReflQuality = batchedWorldShader.uniform("uReflectionQuality")
        bwOutputLinear = batchedWorldShader.uniform("uOutputLinear")
        bwFogStart = batchedWorldShader.uniform("uFogStart")
        bwFogEnd = batchedWorldShader.uniform("uFogEnd")
        bwDiffuseMap = batchedWorldShader.uniform("uDiffuseMap")
        bwShadowMap = batchedWorldShader.uniform("uShadowMap")
        bwNormalMap = batchedWorldShader.uniform("uNormalMap")
        bwPbrMap = batchedWorldShader.uniform("uPbrMap")
        bwHeadlightPos = batchedWorldShader.uniform("uHeadlightPos")
        bwHeadlightDir = batchedWorldShader.uniform("uHeadlightDir")
        bwHeadlightStrength = batchedWorldShader.uniform("uHeadlightStrength")
        bwStreetlightPos = batchedWorldShader.uniform("uStreetlightPos")
        bwStreetlightStrength = batchedWorldShader.uniform("uStreetlightStrength")

        bshLightSpace = batchedShadowShader.uniform("uLightSpaceMatrix")

        waterModel = waterShader.uniform("uModel")
        waterViewProj = waterShader.uniform("uViewProj")
        waterTime = waterShader.uniform("uTime")
        waterSunDir = waterShader.uniform("uSunDir")
        waterCamPos = waterShader.uniform("uCameraPos")
        waterFogStart = waterShader.uniform("uFogStart")
        waterFogEnd = waterShader.uniform("uFogEnd")
        waterQualityLoc = waterShader.uniform("uWaterQuality")
        waterOutputLinearLoc = waterShader.uniform("uOutputLinear")

        skyViewProjLoc = skyShader.uniform("uViewProjNoTranslate")
        skySunDirLoc = skyShader.uniform("uSunDir")
        skyStudioBgLoc = skyShader.uniform("uStudioBg")
        skyTimeLoc = skyShader.uniform("uTime")
        skyOutputLinearLoc = skyShader.uniform("uOutputLinear")
        blitTexLoc = blitShader.uniform("uSceneTexture")

        ppSceneTex = postProcessShader.uniform("uSceneTexture")
        ppTexelSize = postProcessShader.uniform("uTexelSize")
        ppFxaa = postProcessShader.uniform("uFxaaEnabled")
        ppBloom = postProcessShader.uniform("uBloomEnabled")
        ppAo = postProcessShader.uniform("uAoEnabled")
        ppMotionBlurAmt = postProcessShader.uniform("uMotionBlurAmount")
        ppMotionBlurDir = postProcessShader.uniform("uMotionBlurDir")
        ppDofStrength = postProcessShader.uniform("uDofStrength")
        ppSharpenAmt = postProcessShader.uniform("uSharpenAmount")

        skinnedUniforms = SkinnedPbrUniforms(skinnedShader)
        skinnedShadowUniforms = SkinnedShadowUniforms(skinnedShadowShader)
        vehicleRenderer.bindUniforms(vehicleShader, shadowShader, particleShader)
        staticPropRenderer.bindUniforms(vehicleShader, shadowShader)

        Matrix.setIdentityM(studioPedestalMatrix, 0)
        Matrix.translateM(studioPedestalMatrix, 0, 0f, -0.045f, 0f)
        Matrix.scaleM(studioPedestalMatrix, 0, 1.55f, 0.09f, 1.55f)

        Matrix.setIdentityM(studioRingMatrix, 0)
        Matrix.translateM(studioRingMatrix, 0, 0f, -0.055f, 0f)
        Matrix.scaleM(studioRingMatrix, 0, 1.72f, 0.04f, 1.72f)

        val initialGfx = gameManager.settingsManager.current.effectiveGraphics
        try {
            assets.initializeGpuAssets(initialGfx.textureQuality)
            gltfGpuCache.releaseAll()
            gpuSectors.clear()
            totalSectorGpuBytes = 0L
            cachedWaterBounds = null
            runtimeDisablePostFx = false
            lastShadowFocusX = Float.NaN
            lastShadowFocusZ = Float.NaN
            gameManager.worldManager.streamer.resetGpuStatesForContextLoss()
            performanceMonitor.reset()
            framePacer.reset()
            lastFrameNanos = System.nanoTime()
            glResourcesReady = true
        } catch (t: Throwable) {
            glResourcesReady = false
            gameManager.recordRecoverableSubsystemFault("RENDERER_INIT", t, "Failed to initialize GL surface resources")
        }
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        if (!glResourcesReady) return
        try {
            screenWidth = max(1, width)
            screenHeight = max(1, height)
            val settings = gameManager.settingsManager.current
            val gfx = settings.effectiveGraphics
            val effScale = performanceMonitor.effectiveRenderScale(
                gfx.renderResolutionScale,
                settings.adaptivePerformanceMode
            )
            ensureSceneFbo(effScale, wantHdr = wantsPostFx(gfx, false), forceResize = true)
            ensureShadowFbo(gfx.shadowMapSize)
        } catch (t: Throwable) {
            runtimeDisablePostFx = true
            gameManager.recordRecoverableSubsystemFault("RENDERER_RESIZE", t, "Recovered GL surface resize fault")
        }
    }

    override fun onDrawFrame(gl: GL10?) {
        if (!glResourcesReady) return
        val frameStartNanos = System.nanoTime()
        val dt = ((frameStartNanos - lastFrameNanos) / 1_000_000_000f).coerceIn(
            PerformanceStabilitySpec.DT_MIN_SECONDS,
            PerformanceStabilitySpec.DT_MAX_SECONDS
        )
        lastFrameNanos = frameStartNanos
        elapsedTimeSec += dt
        renderFrameCounter++

        val settings = gameManager.settingsManager.current
        try {
            val gfx = settings.effectiveGraphics
            val screen = gameManager.uiState.value.screen
            val isCustomizePreview = (screen == GameScreen.CUSTOMIZE)
            val isVehicleCustomize = (screen == GameScreen.VEHICLE_CUSTOMIZE)

            // Respond safely to Android onTrimMemory / onLowMemory signals on the GL thread
            val trimSignal = gameManager.consumePendingGpuMemoryTrim()
            if (trimSignal > 0) {
                handleGpuMemoryTrim(trimSignal)
            }
            performanceMonitor.updateOsMemoryPressure(gameManager.memoryPressureLevel)

            // Dynamically rebuild procedural PBR texture resolution when Texture Quality changes in Settings
            if (gfx.textureQuality != assets.activeTextureQuality) {
                assets.rebuildTextures(gfx.textureQuality)
            }

            if (isCustomizePreview) {
                gameManager.stepCustomizationPreview(dt)
            } else {
                try {
                    gameManager.stepSimulation(dt)
                } catch (simErr: Throwable) {
                    gameManager.recordRecoverableSubsystemFault("SIMULATION", simErr, "Recovered simulation step fault")
                }
            }

            val quality = settings.graphicsQuality
            val budget = if (settings.adaptivePerformanceMode || gameManager.memoryPressureLevel == MemoryPressureLevel.CRITICAL) {
                performanceMonitor.currentBudget
            } else {
                AdaptivePerformanceBudget()
            }
            gameManager.reportAdaptiveNpcMultiplier(budget.npcPopulationMultiplier)
            gameManager.reportAdaptiveTrafficMultiplier(budget.trafficDensityMultiplier)
            val effScale = performanceMonitor.effectiveRenderScale(gfx.renderResolutionScale, settings.adaptivePerformanceMode)
            val wantHdr = wantsPostFx(gfx, isVehicleCustomize)
            val userChangedFboConfig = (lastBaseUserScale != gfx.renderResolutionScale || lastWantHdr != wantHdr)
            lastBaseUserScale = gfx.renderResolutionScale
            lastWantHdr = wantHdr
            ensureSceneFbo(effScale, wantHdr = wantHdr, forceResize = userChangedFboConfig)
            ensureShadowFbo(gfx.shadowMapSize)

            val appearance = gameManager.activeRenderAppearance()
            val maleGpuModel = gameManager.getOrLoadCharacterAsset(BodyPreset.MALE)?.let { gltfGpuCache.getOrUpload(it) }
            val femaleGpuModel = gameManager.getOrLoadCharacterAsset(BodyPreset.FEMALE)?.let { gltfGpuCache.getOrUpload(it) }
            val gpuCharModel = if (appearance.bodyPreset == BodyPreset.MALE) maleGpuModel else femaleGpuModel
            val animator = gameManager.animationManager.skeletalAnimator

            lastDrawCallCount = 0
            frameTriangles = 0
            frameShadowMs = 0f

            if (isCustomizePreview) {
                renderCustomizationPreviewScene(gpuCharModel, animator, appearance, quality, gfx)
            } else {
                val activeVeh = gameManager.vehicleManager.activeVehicle()
                val streamPos = activeVeh?.position ?: gameManager.playerController.position
                val streamVel = activeVeh?.velocity ?: gameManager.playerController.horizontalVelocity
                syncStreamedSectors(streamPos, streamVel, quality, gfx, budget)
                renderWorldGameplayScene(
                    gpuCharModel = gpuCharModel,
                    maleGpuModel = maleGpuModel,
                    femaleGpuModel = femaleGpuModel,
                    animator = animator,
                    appearance = appearance,
                    settings = settings,
                    quality = quality,
                    gfx = gfx,
                    budget = budget,
                    effectiveRenderScale = effScale,
                    dtSec = dt,
                    isVehicleCustomizeMode = isVehicleCustomize
                )
            }

            lastFrameCpuMs = (System.nanoTime() - frameStartNanos) / 1_000_000f

            var activeObjs = gameManager.vehicleManager.vehicles.size +
                gameManager.trafficManager.activeTrafficVehicles.size +
                gameManager.npcManager.populationManager.activeCount
            for (i in visibleSectorsScratch.indices) {
                val sec = visibleSectorsScratch[i]
                activeObjs += sec.staticObjectCount + sec.dynamicObjects.size
            }
            val snap = performanceMonitor.recordFrame(
                dtSec = dt,
                cpuRenderMs = lastFrameCpuMs,
                shadowPassMs = frameShadowMs,
                collisionMs = gameManager.physicsSystem.lastCollisionTimeMs,
                drawCalls = lastDrawCallCount,
                triangles = frameTriangles,
                loadedSectors = gpuSectors.size,
                visibleSectors = visibleSectorsScratch.size,
                totalSectors = SectorId.TOTAL_SECTORS,
                activeObjects = activeObjs,
                gpuMemoryBytes = assets.estimatedTextureBytes + totalSectorGpuBytes,
                baseQualityScale = gfx.renderResolutionScale,
                adaptiveEnabled = settings.adaptivePerformanceMode,
                targetFps = settings.frameRateLimit.fps,
                textureBudgetBytes = assets.estimatedTextureBytes
            )
            if (snap != null) {
                gameManager.reportPerformance(snap)
            }
        } catch (oom: OutOfMemoryError) {
            runtimeDisablePostFx = true
            handleGpuMemoryTrim(trimLevel = 2)
            gameManager.recordRecoverableSubsystemFault("RENDERER_OOM", oom, "Recovered from GL frame OOM by trimming caches")
        } catch (t: Throwable) {
            runtimeDisablePostFx = true
            gameManager.recordRecoverableSubsystemFault("RENDERER_FRAME", t, "Recovered GL frame draw fault")
        }

        // Precision hybrid 30/45/60 FPS pacing (prevents 120 Hz thermal runaway & coarse Thread.sleep judder)
        framePacer.paceFrame(frameStartNanos, settings.frameRateLimit)
    }

    private fun handleGpuMemoryTrim(trimLevel: Int) {
        val activeVeh = gameManager.vehicleManager.activeVehicle()
        val focus = activeVeh?.position ?: gameManager.playerController.position
        val currentSid = SectorId.fromWorld(focus.x, focus.z)
        trimEvictIdsScratch.clear()
        for ((sid, _) in gpuSectors) {
            if (sid == currentSid) continue
            if (trimLevel >= 2 || sid.distanceToPointXZ(focus.x, focus.z) > 160f) {
                trimEvictIdsScratch.add(sid)
            }
        }
        for (i in trimEvictIdsScratch.indices) {
            val removed = gpuSectors.remove(trimEvictIdsScratch[i])
            if (removed != null) {
                totalSectorGpuBytes = (totalSectorGpuBytes - removed.estimatedGpuBytes).coerceAtLeast(0L)
                removed.delete()
            }
        }
        if (trimEvictIdsScratch.isNotEmpty()) {
            gameManager.worldManager.streamer.resetGpuStatesForContextLoss()
        }
        if (trimLevel >= 2) {
            deleteSceneFbo()
        }
    }

    private fun wantsPostFx(gfx: GraphicsConfig, isVehicleCustomizeMode: Boolean): Boolean {
        if (runtimeDisablePostFx) return false
        return gfx.antiAliasingFxaa ||
            gfx.bloomEnabled ||
            gfx.motionBlurEnabled ||
            gfx.ambientOcclusionEnabled ||
            isVehicleCustomizeMode
    }

    /**
     * Synchronizes the 36-sector streaming state on the GL thread with speed- & direction-aware
     * predictive preloading, honoring custom draw distance and Adaptive Performance upload budgets.
     */
    private fun syncStreamedSectors(
        focusPos: Vec3,
        velocityXZ: Vec3,
        quality: GraphicsQuality,
        gfx: GraphicsConfig,
        budget: AdaptivePerformanceBudget
    ) {
        val streamer = gameManager.worldManager.streamer
        val effectiveDraw = (gfx.drawDistance * budget.lodDistanceMultiplier).coerceIn(115f, 340f)
        streamer.updateStreaming(focusPos, quality, velocityXZ, drawDistanceOverride = effectiveDraw + 35f)

        val evictCpuAfterUpload = gameManager.devicePerformanceTier.evictCpuCacheAfterGpuUpload ||
            gameManager.memoryPressureLevel != MemoryPressureLevel.NORMAL

        val currentSid = SectorId.fromWorld(focusPos.x, focusPos.z)
        if (!gpuSectors.containsKey(currentSid)) {
            val cpu = streamer.prepareSectorSync(currentSid)
            uploadCpuSectorToGpu(cpu)
            streamer.markSectorLoadedOnGpu(currentSid, evictCpuCopy = evictCpuAfterUpload)
        }

        val speedMps = velocityXZ.lengthXZ()
        val uploadLimit = minOf(
            streamer.recommendedUploadBudget(speedMps),
            maxOf(1, budget.sectorUploadBudget + if (speedMps > 18f) 1 else 0)
        )
        val ready = streamer.drainReadySectors(maxPerFrame = uploadLimit)
        for (i in ready.indices) {
            val cpu = ready[i]
            if (!gpuSectors.containsKey(cpu.sectorId)) {
                uploadCpuSectorToGpu(cpu)
            }
            streamer.markSectorLoadedOnGpu(cpu.sectorId, evictCpuCopy = evictCpuAfterUpload)
        }

        val evictions = streamer.drainEvictions()
        for (i in evictions.indices) {
            val removed = gpuSectors.remove(evictions[i])
            if (removed != null) {
                totalSectorGpuBytes = (totalSectorGpuBytes - removed.estimatedGpuBytes).coerceAtLeast(0L)
                removed.delete()
            }
        }
    }

    private fun uploadCpuSectorToGpu(cpu: WorldSectorCpuData) {
        val gpuBatches = ArrayList<GpuSectorBatchEntry>(cpu.staticBatches.size)
        var bytes = 0L
        for (b in cpu.staticBatches) {
            val mesh = MeshBuilder.uploadBatchedSectorMesh(b)
            bytes += mesh.estimatedGpuBytes
            gpuBatches.add(
                GpuSectorBatchEntry(
                    textureType = b.textureType,
                    lodTier = b.lodTier,
                    isFoliage = b.isFoliage,
                    castShadow = b.castShadow,
                    mesh = mesh
                )
            )
        }
        val gpuSec = GpuSector(
            sectorId = cpu.sectorId,
            bounds = cpu.bounds,
            batches = gpuBatches,
            dynamicObjects = cpu.dynamicObjects,
            staticObjectCount = cpu.staticObjectCount,
            estimatedGpuBytes = bytes
        )
        gpuSectors[cpu.sectorId] = gpuSec
        totalSectorGpuBytes += bytes
    }

    // =========================================================================
    // CHARACTER CUSTOMIZATION STUDIO (Preserved & PBR-Enhanced)
    // =========================================================================

    private fun renderCustomizationPreviewScene(
        gpuCharModel: com.example.game.gltf.GpuGltfModel?,
        animator: com.example.game.gltf.SkeletalAnimator?,
        appearance: com.example.game.player.CharacterAppearance,
        quality: GraphicsQuality,
        gfx: GraphicsConfig
    ) {
        val charPos = Vec3(0f, 0f, 0f)
        val charYaw = gameManager.previewYawDeg
        val zoom = gameManager.previewZoom

        val camDist = MathUtil.lerp(3.15f, 1.25f, zoom)
        val camHeight = MathUtil.lerp(1.06f, 1.56f, zoom)
        val targetY = MathUtil.lerp(0.92f, 1.52f, zoom)
        val rightBias = MathUtil.lerp(0.56f, 0.24f, zoom)
        val camEye = Vec3(rightBias, camHeight, camDist)
        val camTarget = Vec3(rightBias, targetY, 0f)

        val shadowsActive = gfx.shadowMapSize > 0 && shadowFbo != 0
        if (shadowsActive && gpuCharModel != null && animator != null) {
            val lightPos = charPos + studioKeyDir * 10f
            Matrix.setLookAtM(lightViewMatrix, 0, lightPos.x, lightPos.y, lightPos.z, 0f, 0.85f, 0f, 0f, 1f, 0f)
            Matrix.orthoM(lightProjMatrix, 0, -1.8f, 1.8f, -1.8f, 1.8f, 2f, 22f)
            Matrix.multiplyMM(lightSpaceMatrix, 0, lightProjMatrix, 0, lightViewMatrix, 0)

            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, shadowFbo)
            GLES30.glViewport(0, 0, currentShadowSize, currentShadowSize)
            GLES30.glClear(GLES30.GL_DEPTH_BUFFER_BIT)
            GLES30.glCullFace(GLES30.GL_FRONT)
            characterRenderer.drawSkinnedShadow(
                gpuCharModel, animator, appearance, charPos, charYaw,
                lightSpaceMatrix, skinnedShadowShader, skinnedShadowUniforms
            )
            GLES30.glCullFace(GLES30.GL_BACK)
        } else {
            Matrix.setIdentityM(lightSpaceMatrix, 0)
        }

        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        GLES30.glViewport(0, 0, screenWidth, screenHeight)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)

        val aspect = screenWidth.toFloat() / max(1, screenHeight).toFloat()
        Matrix.perspectiveM(projMatrix, 0, 40f, aspect, 0.15f, 40f)
        Matrix.setLookAtM(viewMatrix, 0, camEye.x, camEye.y, camEye.z, camTarget.x, camTarget.y, camTarget.z, 0f, 1f, 0f)
        Matrix.multiplyMM(viewProjMatrix, 0, projMatrix, 0, viewMatrix, 0)

        renderStudioTurntable(camEye, gfx, shadowsActive)

        if (gpuCharModel != null && animator != null) {
            characterRenderer.drawSkinnedCharacter(
                gpuModel = gpuCharModel,
                animator = animator,
                appearance = appearance,
                position = charPos,
                yawDeg = charYaw,
                viewProjMatrix = viewProjMatrix,
                lightSpaceMatrix = lightSpaceMatrix,
                sunDir = studioKeyDir,
                camEye = camEye,
                quality = quality,
                shadowsActive = shadowsActive,
                shadowDepthTex = shadowDepthTex,
                shader = skinnedShader,
                u = skinnedUniforms,
                studioMode = true,
                graphicsConfig = gfx,
                outputLinear = false,
                lodTier = CharacterLodTier.LOD0_HIGH
            )
            lastDrawCallCount += 6
        }

        renderSkyDome(studioKeyDir, studioBg = true, outputLinear = false)
    }

    private fun renderStudioTurntable(camEye: Vec3, gfx: GraphicsConfig, shadowsActive: Boolean) {
        worldShader.use()
        GLES30.glUniformMatrix4fv(wViewProj, 1, false, viewProjMatrix, 0)
        GLES30.glUniformMatrix4fv(wLightSpace, 1, false, lightSpaceMatrix, 0)
        GLES30.glUniform3f(wSunDir, studioKeyDir.x, studioKeyDir.y, studioKeyDir.z)
        GLES30.glUniform3f(wCameraPos, camEye.x, camEye.y, camEye.z)
        GLES30.glUniform1i(wShadowsOn, if (shadowsActive) 1 else 0)
        GLES30.glUniform1i(wPcfOn, if (gfx.pcfSoftShadows) 1 else 0)
        GLES30.glUniform1i(wEnhSpec, 1)
        GLES30.glUniform1i(wNormalOn, 0)
        GLES30.glUniform1i(wReflQuality, gfx.reflectionQuality.level)
        GLES30.glUniform1i(wOutputLinear, 0)
        GLES30.glUniform1f(wFogStart, 80f)
        GLES30.glUniform1f(wFogEnd, 140f)
        GLES30.glUniform1i(wDiffuseMap, 0)
        GLES30.glUniform1i(wShadowMap, 1)
        GLES30.glUniform1i(wNormalMap, 2)
        GLES30.glUniform1i(wPbrMap, 3)
        GLES30.glUniform3f(wHeadlightPos, 0f, 0f, 0f)
        GLES30.glUniform3f(wHeadlightDir, 0f, -1f, 0f)
        GLES30.glUniform1f(wHeadlightStrength, 0f)

        if (shadowsActive) {
            GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, shadowDepthTex)
        }
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, assets.getTexture(TextureType.SOLID_WHITE))
        GLES30.glActiveTexture(GLES30.GL_TEXTURE2)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, assets.getNormalTexture(TextureType.SOLID_WHITE))
        GLES30.glActiveTexture(GLES30.GL_TEXTURE3)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, assets.getPbrTexture(TextureType.SOLID_WHITE))

        val cyl = assets.getMesh(MeshType.CYLINDER)
        cyl.bind()

        GLES30.glUniformMatrix4fv(wModel, 1, false, studioPedestalMatrix, 0)
        GLES30.glUniform2f(wUvScale, 1f, 1f)
        GLES30.glUniform3f(wColorTint, 0.24f, 0.28f, 0.36f)
        GLES30.glUniform1f(wEmissive, 0.0f)
        GLES30.glUniform1f(wShininess, 42f)
        GLES30.glUniform1f(wSpecular, 0.28f)
        cyl.drawBound()

        GLES30.glUniformMatrix4fv(wModel, 1, false, studioRingMatrix, 0)
        GLES30.glUniform3f(wColorTint, 0.20f, 0.62f, 0.80f)
        GLES30.glUniform1f(wEmissive, 0.32f)
        GLES30.glUniform1f(wShininess, 64f)
        GLES30.glUniform1f(wSpecular, 0.45f)
        cyl.drawBound()

        GpuMesh.unbind()
        lastDrawCallCount += 2
    }

    // =========================================================================
    // PHASE 2.4 OPEN-WORLD PBR + POST-PROCESS RENDERING PIPELINE
    // =========================================================================

    private fun renderWorldGameplayScene(
        gpuCharModel: com.example.game.gltf.GpuGltfModel?,
        maleGpuModel: com.example.game.gltf.GpuGltfModel?,
        femaleGpuModel: com.example.game.gltf.GpuGltfModel?,
        animator: com.example.game.gltf.SkeletalAnimator?,
        appearance: com.example.game.player.CharacterAppearance,
        settings: GameSettings,
        quality: GraphicsQuality,
        gfx: GraphicsConfig,
        budget: AdaptivePerformanceBudget,
        effectiveRenderScale: Float,
        dtSec: Float = 0.016f,
        isVehicleCustomizeMode: Boolean = false
    ) {
        val vm = gameManager.vehicleManager
        val activeVeh = vm.activeVehicle()
        val inVehicle = vm.isInVehicle() && activeVeh != null

        val customVeh = if (isVehicleCustomizeMode) vm.customizationTarget.value ?: activeVeh else null

        val camEye: Vec3
        val camTarget: Vec3
        val fovDeg: Float
        if (customVeh != null) {
            val orbitRad = Math.toRadians((elapsedTimeSec * 16f + customVeh.yawDeg + 35f).toDouble())
            val dist = if (customVeh.category.isTwoWheeler) 3.4f else 5.8f
            camEye = Vec3(
                customVeh.position.x + sin(orbitRad).toFloat() * dist,
                customVeh.position.y + if (customVeh.category.isTwoWheeler) 1.45f else 1.85f,
                customVeh.position.z + cos(orbitRad).toFloat() * dist
            )
            camTarget = Vec3(customVeh.position.x, customVeh.position.y + 0.85f, customVeh.position.z)
            fovDeg = 48f
        } else if (inVehicle) {
            camEye = vm.cameraManager.eyePosition
            camTarget = vm.cameraManager.lookTarget
            fovDeg = vm.cameraManager.currentFovDeg
        } else {
            camEye = gameManager.cameraManager.eyePosition
            camTarget = gameManager.cameraManager.lookTarget
            fovDeg = 54f
        }

        val seatedTransform = if (inVehicle && activeVeh != null) {
            vm.animationManager.computeSeatedDriverTransform(activeVeh, vm.cameraManager.mode)
        } else null
        val renderCharPos = seatedTransform?.position ?: gameManager.playerController.position
        val renderCharYaw = seatedTransform?.yawDeg ?: gameManager.playerController.yawDeg
        val drawCharacter = seatedTransform == null || !seatedTransform.hideForCockpit
        val shadowFocus = activeVeh?.position ?: gameManager.playerController.position

        // Update centralized linear lighting & local dynamic illumination (headlights + urban streetlight pool)
        val lightEnv = lightingSystem.updateDynamicLights(activeVeh, shadowFocus)
        val activeSunDir = lightEnv.sunDirection

        val shadowsActive = gfx.shadowMapSize > 0 && shadowFbo != 0
        if (shadowsActive) {
            val shadowStride = budget.shadowPassStride.coerceAtLeast(1)
            val focusMovedFar = lastShadowFocusX.isNaN() ||
                abs(shadowFocus.x - lastShadowFocusX) > 1.5f ||
                abs(shadowFocus.z - lastShadowFocusZ) > 1.5f
            val shouldRebuildShadows = shadowStride <= 1 || focusMovedFar || (renderFrameCounter % shadowStride.toLong() == 0L)
            if (shouldRebuildShadows) {
                val shStart = System.nanoTime()
                renderBatchedShadowPass(
                    focusPos = shadowFocus,
                    charPos = renderCharPos,
                    charYaw = renderCharYaw,
                    drawCharShadow = drawCharacter,
                    gpuCharModel = gpuCharModel,
                    maleGpuModel = maleGpuModel,
                    femaleGpuModel = femaleGpuModel,
                    animator = animator,
                    appearance = appearance,
                    settings = settings,
                    gfx = gfx,
                    budget = budget
                )
                frameShadowMs = (System.nanoTime() - shStart) / 1_000_000f
                lastShadowFocusX = shadowFocus.x
                lastShadowFocusZ = shadowFocus.z
            }
        } else {
            Matrix.setIdentityM(lightSpaceMatrix, 0)
        }

        val postFxRequested = wantsPostFx(gfx, isVehicleCustomizeMode)
        val useOffscreen = sceneFbo != 0 && (postFxRequested || effectiveRenderScale < 0.99f)
        val usePostProcess = useOffscreen && postFxRequested
        val outputLinear = usePostProcess
        val renderW = if (useOffscreen) currentFboW else screenWidth
        val renderH = if (useOffscreen) currentFboH else screenHeight

        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, if (useOffscreen) sceneFbo else 0)
        GLES30.glViewport(0, 0, renderW, renderH)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)

        val drawDist = (gfx.drawDistance * budget.lodDistanceMultiplier).coerceIn(105f, 320f)
        val aspect = renderW.toFloat() / max(1, renderH).toFloat()
        Matrix.perspectiveM(projMatrix, 0, fovDeg, aspect, 0.18f, drawDist + 28f)
        Matrix.setLookAtM(
            viewMatrix, 0,
            camEye.x, camEye.y, camEye.z,
            camTarget.x, camTarget.y, camTarget.z,
            0f, 1f, 0f
        )
        Matrix.multiplyMM(viewProjMatrix, 0, projMatrix, 0, viewMatrix, 0)
        frustum.extractFromVP(viewProjMatrix)

        // 1. Collect frustum-culled GPU sectors within active draw distance
        visibleSectorsScratch.clear()
        for (sec in gpuSectors.values) {
            if (sec.sectorId.distanceToPointXZ(camEye.x, camEye.z) > drawDist + 22f) continue
            if (!frustum.intersectsAABB(sec.bounds)) continue
            visibleSectorsScratch.add(sec)
        }

        // 2. Render batched static world sectors + terrain heightfield patches with PBR + normal maps
        renderBatchedWorldSectors(camEye, gfx, budget, drawDist, shadowsActive, lightEnv, outputLinear)

        // 3. Render animated ambient props (cycling traffic lights, fountain spray, waving flags)
        renderDynamicAmbientProps(camEye, gfx, drawDist, lightEnv, outputLinear)

        // 3.5 Render Phase 3.3.4-O1 MeshOptimizer-optimized static 3D environment GLB props
        val staticPropStats = staticPropRenderer.renderStaticProps(
            assetManager = gameManager.environmentPropAssetManager,
            camEye = camEye,
            frustum = frustum,
            viewProjMatrix = viewProjMatrix,
            lightSpaceMatrix = lightSpaceMatrix,
            sunDir = activeSunDir,
            gfx = gfx,
            shadowsActive = shadowsActive,
            shadowDepthTex = shadowDepthTex,
            pbrObjectShader = vehicleShader,
            gpuCache = gltfGpuCache,
            outputLinear = outputLinear,
            lodDistanceMultiplier = budget.lodDistanceMultiplier
        )
        lastDrawCallCount += staticPropStats.drawCalls
        frameTriangles += staticPropStats.triangles

        // 4. Render 3D Vehicles (parked/player fleet + Phase 3.2 autonomous traffic sharing cached GLBs)
        combinedRenderVehiclesScratch.clear()
        combinedRenderVehiclesScratch.addAll(vm.vehicles)
        if (!isVehicleCustomizeMode) {
            combinedRenderVehiclesScratch.addAll(gameManager.trafficManager.activeTrafficVehicles)
        }
        val vehStats = vehicleRenderer.renderVehicles(
            vehicles = combinedRenderVehiclesScratch,
            camEye = camEye,
            frustum = frustum,
            viewProjMatrix = viewProjMatrix,
            lightSpaceMatrix = lightSpaceMatrix,
            sunDir = activeSunDir,
            quality = quality,
            shadowsActive = shadowsActive,
            shadowDepthTex = shadowDepthTex,
            indicatorBlinkOn = vm.animationManager.indicatorBlinkOn,
            vehicleShader = vehicleShader,
            assetManager = vm.assetManager,
            gpuCache = gltfGpuCache,
            animManager = vm.animationManager,
            graphicsConfig = gfx,
            outputLinear = outputLinear,
            cameraMode = if (inVehicle) vm.cameraManager.mode else VehicleCameraMode.CHASE_FAR,
            lodDistanceMultiplier = budget.lodDistanceMultiplier
        )
        lastDrawCallCount += vehStats.drawCalls
        frameTriangles += vehStats.triangles

        // 5. Render GPU-skinned PBR character (with genuine vehicle animations + procedural IK)
        if (drawCharacter) {
            val charLod = when (gfx.characterDetail) {
                QualityTier.LOW -> CharacterLodTier.LOD2_LOW
                QualityTier.MEDIUM -> CharacterLodTier.LOD1_MEDIUM
                QualityTier.HIGH, QualityTier.ULTRA -> CharacterLodTier.LOD0_HIGH
            }
            if (gpuCharModel != null && animator != null) {
                characterRenderer.drawSkinnedCharacter(
                    gpuModel = gpuCharModel,
                    animator = animator,
                    appearance = appearance,
                    position = renderCharPos,
                    yawDeg = renderCharYaw,
                    viewProjMatrix = viewProjMatrix,
                    lightSpaceMatrix = lightSpaceMatrix,
                    sunDir = activeSunDir,
                    camEye = camEye,
                    quality = quality,
                    shadowsActive = shadowsActive,
                    shadowDepthTex = shadowDepthTex,
                    shader = skinnedShader,
                    u = skinnedUniforms,
                    studioMode = false,
                    graphicsConfig = gfx,
                    outputLinear = outputLinear,
                    lodTier = charLod
                )
                lastDrawCallCount += 6
                frameTriangles += 3604
            } else {
                worldShader.use()
                characterRenderer.drawDiagnosticFallbackBlockCharacter(
                    position = renderCharPos,
                    yawDeg = renderCharYaw,
                    pose = gameManager.animationManager.currentPose,
                    loadout = gameManager.playerController.loadout,
                    assets = assets,
                    shader = worldShader,
                    uModel = wModel,
                    uColorTint = wColorTint,
                    uUvScale = wUvScale,
                    uEmissive = wEmissive
                )
                lastDrawCallCount++
            }
        }

        // 5.5 Render Phase 3.1 Living City Pedestrians + Phase 3.2 Visible Traffic Drivers
        if (!isVehicleCustomizeMode) {
            renderLivingCityNpcs(
                maleGpuModel = maleGpuModel,
                femaleGpuModel = femaleGpuModel,
                camEye = camEye,
                drawDist = drawDist,
                quality = quality,
                gfx = gfx,
                shadowsActive = shadowsActive,
                lightEnv = lightEnv,
                outputLinear = outputLinear
            )
            renderTrafficVehicleDrivers(
                maleGpuModel = maleGpuModel,
                femaleGpuModel = femaleGpuModel,
                camEye = camEye,
                gfx = gfx,
                shadowsActive = shadowsActive,
                lightEnv = lightEnv,
                outputLinear = outputLinear,
                dtSec = dtSec
            )
        }

        // 6. Render upgraded Coastal Ocean & Marina Water with multi-layer ripples & Fresnel reflections
        renderAnimatedWaterRegions(camEye, gfx, drawDist, activeSunDir, outputLinear)

        // 7. Render lightweight pooled vehicle FX particles (exhaust, dust, tire smoke, damage smoke)
        val fxStats = vehicleRenderer.renderVehicleParticles(
            animManager = vm.animationManager,
            viewMatrix = viewMatrix,
            viewProjMatrix = viewProjMatrix,
            particleShader = particleShader
        )
        lastDrawCallCount += fxStats.drawCalls
        frameTriangles += fxStats.triangles

        // 8. Render Golden-Hour Sunset Sky Dome with drifting sunlit clouds
        renderSkyDome(activeSunDir, studioBg = false, outputLinear = outputLinear)

        // 9. Resolve offscreen FBO to screen (either full scalable Post-Process pass or raw fast blit)
        if (useOffscreen) {
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
            GLES30.glViewport(0, 0, screenWidth, screenHeight)
            GLES30.glDisable(GLES30.GL_DEPTH_TEST)

            if (usePostProcess) {
                val fwdX = camTarget.x - camEye.x
                val fwdZ = camTarget.z - camEye.z
                val fwdLen = max(0.001f, kotlin.math.sqrt(fwdX * fwdX + fwdZ * fwdZ))
                val nfx = fwdX / fwdLen
                val nfz = fwdZ / fwdLen
                val turnCross = (prevCamForwardX * nfz - prevCamForwardZ * nfx)
                prevCamForwardX = nfx
                prevCamForwardZ = nfz

                val vehSpeedRatio = if (inVehicle && activeVeh != null) {
                    (activeVeh.speedKmh / 145f).coerceIn(0f, 1f)
                } else 0f
                val mbAmount = if (gfx.motionBlurEnabled && !isVehicleCustomizeMode) {
                    (abs(turnCross) * 0.032f + vehSpeedRatio * 0.007f).coerceIn(0f, 0.016f)
                } else 0f
                val mbDirX = if (abs(turnCross) > 0.004f) (if (turnCross > 0f) 1f else -1f) else 0.7f
                val mbDirY = if (abs(turnCross) > 0.004f) 0.1f else -0.5f

                postProcessShader.use()
                GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, sceneColorTex)
                GLES30.glUniform1i(ppSceneTex, 0)
                GLES30.glUniform2f(ppTexelSize, 1f / max(1, renderW).toFloat(), 1f / max(1, renderH).toFloat())
                GLES30.glUniform1i(ppFxaa, if (gfx.antiAliasingFxaa) 1 else 0)
                GLES30.glUniform1i(ppBloom, if (gfx.bloomEnabled) 1 else 0)
                GLES30.glUniform1i(ppAo, if (gfx.ambientOcclusionEnabled) 1 else 0)
                GLES30.glUniform1f(ppMotionBlurAmt, mbAmount)
                GLES30.glUniform2f(ppMotionBlurDir, mbDirX, mbDirY)
                GLES30.glUniform1f(ppDofStrength, if (isVehicleCustomizeMode) 0.52f else 0.0f)
                GLES30.glUniform1f(ppSharpenAmt, if (effectiveRenderScale < 0.96f) 0.34f else 0.16f)
            } else {
                blitShader.use()
                GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, sceneColorTex)
                GLES30.glUniform1i(blitTexLoc, 0)
            }

            assets.blitQuad?.draw()
            GLES30.glEnable(GLES30.GL_DEPTH_TEST)
            lastDrawCallCount++
            frameTriangles += 2
        }
    }

    private fun renderBatchedShadowPass(
        focusPos: Vec3,
        charPos: Vec3,
        charYaw: Float,
        drawCharShadow: Boolean,
        gpuCharModel: com.example.game.gltf.GpuGltfModel?,
        maleGpuModel: com.example.game.gltf.GpuGltfModel?,
        femaleGpuModel: com.example.game.gltf.GpuGltfModel?,
        animator: com.example.game.gltf.SkeletalAnimator?,
        appearance: com.example.game.player.CharacterAppearance,
        settings: GameSettings,
        gfx: GraphicsConfig,
        budget: AdaptivePerformanceBudget
    ) {
        val baseRadius = when (gfx.shadowQuality) {
            QualityTier.LOW -> 24f
            QualityTier.MEDIUM -> 32f
            QualityTier.HIGH -> 48f
            QualityTier.ULTRA -> 62f
        }
        val shadowRadius = (baseRadius * budget.shadowDistanceMultiplier).coerceIn(22f, 66f)
        lightingSystem.computeStabilizedShadowMatrix(
            focus = focusPos,
            shadowHalfExtent = shadowRadius,
            shadowMapSize = currentShadowSize,
            outLightSpaceMatrix = lightSpaceMatrix
        )

        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, shadowFbo)
        GLES30.glViewport(0, 0, currentShadowSize, currentShadowSize)
        GLES30.glClear(GLES30.GL_DEPTH_BUFFER_BIT)
        GLES30.glCullFace(GLES30.GL_FRONT)

        batchedShadowShader.use()
        GLES30.glUniformMatrix4fv(bshLightSpace, 1, false, lightSpaceMatrix, 0)

        val maxShadowLod = when (gfx.shadowQuality) {
            QualityTier.LOW, QualityTier.MEDIUM -> 0
            QualityTier.HIGH, QualityTier.ULTRA -> minOf(gfx.vegetationDensity.level, 1)
        }
        val maxShadowSectorDist = shadowRadius + 24f
        for (sec in gpuSectors.values) {
            if (sec.sectorId.distanceToPointXZ(focusPos.x, focusPos.z) > maxShadowSectorDist) continue
            for (i in sec.batches.indices) {
                val b = sec.batches[i]
                if (!b.castShadow || b.lodTier > maxShadowLod) continue
                b.mesh.draw()
                lastDrawCallCount++
                frameTriangles += b.mesh.triangleCount
            }
        }
        GLES30.glBindVertexArray(0)

        val vm = gameManager.vehicleManager
        shadowVehiclesScratch.clear()
        shadowVehiclesScratch.addAll(vm.vehicles)
        val trafficPool = gameManager.trafficManager.activeEntities
        for (i in trafficPool.indices) {
            val te = trafficPool[i]
            if (te.active && te.lodLevel.castsShadow) {
                shadowVehiclesScratch.add(te.vehicle)
            }
        }
        val vehShadowStats = vehicleRenderer.renderVehicleShadows(
            vehicles = shadowVehiclesScratch,
            focusPos = focusPos,
            shadowRadius = shadowRadius,
            lightSpaceMatrix = lightSpaceMatrix,
            shadowShader = shadowShader,
            assetManager = vm.assetManager,
            gpuCache = gltfGpuCache
        )
        lastDrawCallCount += vehShadowStats.drawCalls
        frameTriangles += vehShadowStats.triangles

        val staticPropShadowStats = staticPropRenderer.renderStaticPropShadows(
            assetManager = gameManager.environmentPropAssetManager,
            focusPos = focusPos,
            shadowRadius = shadowRadius,
            lightSpaceMatrix = lightSpaceMatrix,
            shadowShader = shadowShader,
            gpuCache = gltfGpuCache
        )
        lastDrawCallCount += staticPropShadowStats.drawCalls
        frameTriangles += staticPropShadowStats.triangles

        if (drawCharShadow && gpuCharModel != null && animator != null) {
            characterRenderer.drawSkinnedShadow(
                gpuModel = gpuCharModel,
                animator = animator,
                appearance = appearance,
                position = charPos,
                yawDeg = charYaw,
                lightSpaceMatrix = lightSpaceMatrix,
                shader = skinnedShadowShader,
                u = skinnedShadowUniforms
            )
            lastDrawCallCount += 6
        }

        // Phase 3.1 NEAR_HIGH pedestrian shadow casters (capped by npcShadowQuality)
        val maxNpcShadows = when (settings.npcShadowQuality) {
            QualityTier.LOW -> 0
            QualityTier.MEDIUM -> 6
            QualityTier.HIGH -> 10
            QualityTier.ULTRA -> 14
        }
        if (maxNpcShadows > 0) {
            val npcPool = gameManager.npcManager.populationManager.pool
            val animSys = gameManager.npcManager.animationSystem
            val maxDistSq = shadowRadius * shadowRadius
            var shadowCount = 0
            for (i in npcPool.indices) {
                if (shadowCount >= maxNpcShadows) break
                val npc = npcPool[i]
                if (!npc.active || !npc.isInCameraFrustum || npc.lodLevel != NpcLodLevel.NEAR_HIGH) continue
                val dx = npc.x - focusPos.x
                val dz = npc.z - focusPos.z
                if (dx * dx + dz * dz > maxDistSq) continue
                val npcModel = if (npc.preset.bodyPreset == BodyPreset.MALE) maleGpuModel else femaleGpuModel
                val npcAnim = animSys.getAnimatorFor(npc)
                if (npcModel != null && npcAnim != null) {
                    val draws = characterRenderer.drawNpcShadow(
                        gpuModel = npcModel,
                        animator = npcAnim,
                        npc = npc,
                        lightSpaceMatrix = lightSpaceMatrix,
                        shader = skinnedShadowShader,
                        u = skinnedShadowUniforms
                    )
                    lastDrawCallCount += draws
                    shadowCount++
                }
            }
        }

        GLES30.glCullFace(GLES30.GL_BACK)
    }

    private fun renderLivingCityNpcs(
        maleGpuModel: com.example.game.gltf.GpuGltfModel?,
        femaleGpuModel: com.example.game.gltf.GpuGltfModel?,
        camEye: Vec3,
        drawDist: Float,
        quality: GraphicsQuality,
        gfx: GraphicsConfig,
        shadowsActive: Boolean,
        lightEnv: LightingEnvironment,
        outputLinear: Boolean
    ) {
        val npcMgr = gameManager.npcManager
        val pool = npcMgr.populationManager.pool
        val animSys = npcMgr.animationSystem
        val startNs = System.nanoTime()

        var anyWorldPrimitives = false

        // Pass 1: GPU-skinned NEAR_HIGH and MID_MEDIUM pedestrians reusing the 2 shared GLB meshes
        for (i in pool.indices) {
            val npc = pool[i]
            if (!npc.active || !npc.isInCameraFrustum) continue
            if (npc.lodLevel == NpcLodLevel.INACTIVE_OFFSCREEN) continue
            if (npc.lodLevel == NpcLodLevel.FAR_LOW) {
                anyWorldPrimitives = true
                continue
            }

            val npcModel = if (npc.preset.bodyPreset == BodyPreset.MALE) maleGpuModel else femaleGpuModel
            val npcAnim = animSys.getAnimatorFor(npc)
            if (npcModel != null && npcAnim != null) {
                val draws = characterRenderer.drawNpcSkinned(
                    gpuModel = npcModel,
                    animator = npcAnim,
                    npc = npc,
                    viewProjMatrix = viewProjMatrix,
                    lightSpaceMatrix = lightSpaceMatrix,
                    sunDir = lightEnv.sunDirection,
                    camEye = camEye,
                    quality = quality,
                    shadowsActive = shadowsActive,
                    shadowDepthTex = shadowDepthTex,
                    shader = skinnedShader,
                    u = skinnedUniforms,
                    graphicsConfig = gfx,
                    outputLinear = outputLinear
                )
                lastDrawCallCount += draws
                frameTriangles += 3604
                if (npc.lodLevel == NpcLodLevel.NEAR_HIGH && npc.preset.accessory != NpcAccessoryType.NONE) {
                    anyWorldPrimitives = true
                }
            } else {
                anyWorldPrimitives = true
            }
        }

        // Pass 2: Lightweight shared-mesh NEAR accessories and FAR_LOW LOD proxies in a single shader bind
        if (anyWorldPrimitives) {
            worldShader.use()
            GLES30.glUniformMatrix4fv(wViewProj, 1, false, viewProjMatrix, 0)
            GLES30.glUniformMatrix4fv(wLightSpace, 1, false, lightSpaceMatrix, 0)
            GLES30.glUniform3f(wSunDir, lightEnv.sunDirection.x, lightEnv.sunDirection.y, lightEnv.sunDirection.z)
            GLES30.glUniform3f(wCameraPos, camEye.x, camEye.y, camEye.z)
            GLES30.glUniform1i(wShadowsOn, 0)
            GLES30.glUniform1i(wPcfOn, 0)
            GLES30.glUniform1i(wEnhSpec, if (gfx.enhancedSpecular) 1 else 0)
            GLES30.glUniform1i(wNormalOn, 0)
            GLES30.glUniform1i(wReflQuality, gfx.reflectionQuality.level)
            GLES30.glUniform1i(wOutputLinear, if (outputLinear) 1 else 0)
            GLES30.glUniform1f(wFogStart, drawDist * 0.44f)
            GLES30.glUniform1f(wFogEnd, drawDist * 1.04f)
            GLES30.glUniform1i(wDiffuseMap, 0)
            GLES30.glUniform1i(wShadowMap, 1)
            GLES30.glUniform1i(wNormalMap, 2)
            GLES30.glUniform1i(wPbrMap, 3)
            GLES30.glUniform3f(wHeadlightPos, lightEnv.headlightPos.x, lightEnv.headlightPos.y, lightEnv.headlightPos.z)
            GLES30.glUniform3f(wHeadlightDir, lightEnv.headlightDir.x, lightEnv.headlightDir.y, lightEnv.headlightDir.z)
            GLES30.glUniform1f(wHeadlightStrength, lightEnv.headlightStrength)
            GLES30.glUniform2f(wUvScale, 1f, 1f)
            GLES30.glUniform1f(wEmissive, 0f)
            GLES30.glUniform1f(wShininess, 24f)
            GLES30.glUniform1f(wSpecular, 0.14f)
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, assets.getTexture(TextureType.SOLID_WHITE))
            GLES30.glActiveTexture(GLES30.GL_TEXTURE2)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, assets.getNormalTexture(TextureType.SOLID_WHITE))
            GLES30.glActiveTexture(GLES30.GL_TEXTURE3)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, assets.getPbrTexture(TextureType.SOLID_WHITE))

            for (i in pool.indices) {
                val npc = pool[i]
                if (!npc.active || !npc.isInCameraFrustum || npc.lodLevel == NpcLodLevel.INACTIVE_OFFSCREEN) continue
                val npcModel = if (npc.preset.bodyPreset == BodyPreset.MALE) maleGpuModel else femaleGpuModel
                val npcAnim = animSys.getAnimatorFor(npc)
                if (npc.lodLevel == NpcLodLevel.FAR_LOW || npcModel == null || npcAnim == null) {
                    val draws = characterRenderer.drawNpcFarProxy(
                        npc = npc,
                        assets = assets,
                        uModel = wModel,
                        uColorTint = wColorTint
                    )
                    lastDrawCallCount += draws
                    frameTriangles += 48
                } else if (npc.lodLevel == NpcLodLevel.NEAR_HIGH && npc.preset.accessory != NpcAccessoryType.NONE) {
                    val draws = characterRenderer.drawNpcAccessory(
                        npc = npc,
                        animator = npcAnim,
                        assets = assets,
                        uModel = wModel,
                        uColorTint = wColorTint
                    )
                    lastDrawCallCount += draws
                    frameTriangles += 16 * draws
                }
            }
        }

        val renderMs = (System.nanoTime() - startNs) / 1_000_000f
        npcMgr.recordRenderDurationMs(renderMs)
    }

    // Shared lightweight skeletal pose animators for visible autonomous traffic drivers (zero per-car allocations)
    private var maleCarDriverAnim: com.example.game.gltf.SkeletalAnimator? = null
    private var femaleCarDriverAnim: com.example.game.gltf.SkeletalAnimator? = null
    private var maleMotoDriverAnim: com.example.game.gltf.SkeletalAnimator? = null
    private var femaleMotoDriverAnim: com.example.game.gltf.SkeletalAnimator? = null
    private var maleBikeDriverAnim: com.example.game.gltf.SkeletalAnimator? = null
    private var femaleBikeDriverAnim: com.example.game.gltf.SkeletalAnimator? = null
    private var maleWalkDriverAnim: com.example.game.gltf.SkeletalAnimator? = null
    private var femaleWalkDriverAnim: com.example.game.gltf.SkeletalAnimator? = null

    private fun ensureTrafficDriverAnimators() {
        val maleAsset = gameManager.getOrLoadCharacterAsset(BodyPreset.MALE)
        val femaleAsset = gameManager.getOrLoadCharacterAsset(BodyPreset.FEMALE)
        if (maleAsset != null && maleCarDriverAnim == null) {
            maleCarDriverAnim = com.example.game.gltf.SkeletalAnimator(maleAsset).also {
                it.playClip("vehicle_drive_idle", 0.01f, loop = true)
                it.update(0.016f, groundAligned = false)
            }
            maleMotoDriverAnim = com.example.game.gltf.SkeletalAnimator(maleAsset).also {
                it.playClip("moto_ride", 0.01f, loop = true)
                it.update(0.016f, groundAligned = false)
            }
            maleBikeDriverAnim = com.example.game.gltf.SkeletalAnimator(maleAsset).also {
                it.playClip("bike_pedal", 0.01f, loop = true)
                it.update(0.016f, groundAligned = false)
            }
            maleWalkDriverAnim = com.example.game.gltf.SkeletalAnimator(maleAsset).also {
                it.playClip("walk", 0.01f, loop = true)
                it.update(0.016f, groundAligned = true)
            }
        }
        if (femaleAsset != null && femaleCarDriverAnim == null) {
            femaleCarDriverAnim = com.example.game.gltf.SkeletalAnimator(femaleAsset).also {
                it.playClip("vehicle_drive_idle", 0.01f, loop = true)
                it.update(0.016f, groundAligned = false)
            }
            femaleMotoDriverAnim = com.example.game.gltf.SkeletalAnimator(femaleAsset).also {
                it.playClip("moto_ride", 0.01f, loop = true)
                it.update(0.016f, groundAligned = false)
            }
            femaleBikeDriverAnim = com.example.game.gltf.SkeletalAnimator(femaleAsset).also {
                it.playClip("bike_pedal", 0.01f, loop = true)
                it.update(0.016f, groundAligned = false)
            }
            femaleWalkDriverAnim = com.example.game.gltf.SkeletalAnimator(femaleAsset).also {
                it.playClip("walk", 0.01f, loop = true)
                it.update(0.016f, groundAligned = true)
            }
        }
    }

    private fun renderTrafficVehicleDrivers(
        maleGpuModel: com.example.game.gltf.GpuGltfModel?,
        femaleGpuModel: com.example.game.gltf.GpuGltfModel?,
        camEye: Vec3,
        gfx: GraphicsConfig,
        shadowsActive: Boolean,
        lightEnv: LightingEnvironment,
        outputLinear: Boolean,
        dtSec: Float
    ) {
        val pool = gameManager.trafficManager.activeEntities
        var needMaleBike = false
        var needFemaleBike = false
        var needMaleWalk = false
        var needFemaleWalk = false
        var anyVisibleDriver = false

        for (i in pool.indices) {
            val te = pool[i]
            if (!te.active || !te.visibleInFrustum || !te.lodLevel.renderSeatedDriver ||
                te.driverPhase == NpcDriverPhase.NONE || te.vehicle.isOccupiedByPlayer
            ) continue
            val preset = te.driverPreset ?: continue
            anyVisibleDriver = true
            val isMale = preset.bodyPreset == BodyPreset.MALE
            val walkingOutside = te.driverPhase == NpcDriverPhase.WALKING_AWAY ||
                te.driverPhase == NpcDriverPhase.WALKING_TO_VEHICLE ||
                te.driverPhase == NpcDriverPhase.OPENING_DOOR
            if (walkingOutside) {
                if (isMale) needMaleWalk = true else needFemaleWalk = true
            } else if (te.vehicle.category.driveType == VehicleDriveType.BICYCLE) {
                if (isMale) needMaleBike = true else needFemaleBike = true
            }
        }
        if (!anyVisibleDriver) return

        ensureTrafficDriverAnimators()
        // Advance only the shared animators actually needed this frame using real dt
        if (needMaleBike) maleBikeDriverAnim?.update(dtSec, groundAligned = false)
        if (needFemaleBike) femaleBikeDriverAnim?.update(dtSec, groundAligned = false)
        if (needMaleWalk) maleWalkDriverAnim?.update(dtSec, groundAligned = true)
        if (needFemaleWalk) femaleWalkDriverAnim?.update(dtSec, groundAligned = true)

        var renderedDrivers = 0
        val maxDrivers = when (gfx.characterDetail) {
            QualityTier.LOW -> 4
            QualityTier.MEDIUM -> 8
            QualityTier.HIGH -> 12
            QualityTier.ULTRA -> 16
        }

        for (i in pool.indices) {
            if (renderedDrivers >= maxDrivers) break
            val te = pool[i]
            if (!te.active || !te.visibleInFrustum) continue
            if (!te.lodLevel.renderSeatedDriver) continue
            if (te.driverPhase == NpcDriverPhase.NONE) continue
            if (te.vehicle.isOccupiedByPlayer) continue
            val preset = te.driverPreset ?: continue

            val isMale = preset.bodyPreset == BodyPreset.MALE
            val gpuModel = if (isMale) maleGpuModel else femaleGpuModel
            if (gpuModel == null) continue

            val walkingOutside = te.driverPhase == NpcDriverPhase.WALKING_AWAY ||
                te.driverPhase == NpcDriverPhase.WALKING_TO_VEHICLE ||
                te.driverPhase == NpcDriverPhase.OPENING_DOOR
            val anim = when {
                walkingOutside -> if (isMale) maleWalkDriverAnim else femaleWalkDriverAnim
                te.vehicle.category.driveType == VehicleDriveType.MOTORCYCLE ->
                    if (isMale) maleMotoDriverAnim else femaleMotoDriverAnim
                te.vehicle.category.driveType == VehicleDriveType.BICYCLE ->
                    if (isMale) maleBikeDriverAnim else femaleBikeDriverAnim
                else -> if (isMale) maleCarDriverAnim else femaleCarDriverAnim
            } ?: continue

            // Place seated driver cleanly at seat anchor (offset down slightly so hips sit on seat cushion)
            val drawPos = if (walkingOutside) {
                te.driverWorldPos
            } else {
                val seatYOffset = when (te.vehicle.category.driveType) {
                    VehicleDriveType.BICYCLE -> -0.78f
                    VehicleDriveType.MOTORCYCLE -> -0.74f
                    VehicleDriveType.FOUR_WHEEL -> -0.56f
                }
                Vec3(te.driverWorldPos.x, te.driverWorldPos.y + seatYOffset, te.driverWorldPos.z)
            }

            val draws = characterRenderer.drawTrafficDriverSkinned(
                gpuModel = gpuModel,
                animator = anim,
                preset = preset,
                worldPos = drawPos,
                yawDeg = te.driverYawDeg,
                isNear = te.lodLevel == TrafficLodLevel.NEAR,
                viewProjMatrix = viewProjMatrix,
                lightSpaceMatrix = lightSpaceMatrix,
                sunDir = lightEnv.sunDirection,
                camEye = camEye,
                shadowsActive = shadowsActive,
                shadowDepthTex = shadowDepthTex,
                shader = skinnedShader,
                u = skinnedUniforms,
                graphicsConfig = gfx,
                outputLinear = outputLinear
            )
            lastDrawCallCount += draws
            frameTriangles += 3604
            renderedDrivers++
        }
    }

    private fun renderBatchedWorldSectors(
        camEye: Vec3,
        gfx: GraphicsConfig,
        budget: AdaptivePerformanceBudget,
        drawDist: Float,
        shadowsActive: Boolean,
        lightEnv: LightingEnvironment,
        outputLinear: Boolean
    ) {
        batchedWorldShader.use()
        GLES30.glUniformMatrix4fv(bwViewProj, 1, false, viewProjMatrix, 0)
        GLES30.glUniformMatrix4fv(bwLightSpace, 1, false, lightSpaceMatrix, 0)
        GLES30.glUniform1f(bwTime, elapsedTimeSec)
        GLES30.glUniform3f(bwSunDir, lightEnv.sunDirection.x, lightEnv.sunDirection.y, lightEnv.sunDirection.z)
        GLES30.glUniform3f(bwCameraPos, camEye.x, camEye.y, camEye.z)
        GLES30.glUniform1i(bwShadowsOn, if (shadowsActive) 1 else 0)
        GLES30.glUniform1i(bwPcfOn, if (gfx.pcfSoftShadows) 1 else 0)
        GLES30.glUniform1i(bwEnhSpec, if (gfx.enhancedSpecular) 1 else 0)
        GLES30.glUniform1i(bwNormalOn, if (gfx.normalMapsEnabled) 1 else 0)
        GLES30.glUniform1i(bwReflQuality, gfx.reflectionQuality.level)
        GLES30.glUniform1i(bwOutputLinear, if (outputLinear) 1 else 0)
        GLES30.glUniform1f(bwFogStart, drawDist * 0.44f)
        GLES30.glUniform1f(bwFogEnd, drawDist * 1.04f)
        GLES30.glUniform1i(bwDiffuseMap, 0)
        GLES30.glUniform1i(bwShadowMap, 1)
        GLES30.glUniform1i(bwNormalMap, 2)
        GLES30.glUniform1i(bwPbrMap, 3)
        GLES30.glUniform3f(bwHeadlightPos, lightEnv.headlightPos.x, lightEnv.headlightPos.y, lightEnv.headlightPos.z)
        GLES30.glUniform3f(bwHeadlightDir, lightEnv.headlightDir.x, lightEnv.headlightDir.y, lightEnv.headlightDir.z)
        GLES30.glUniform1f(bwHeadlightStrength, lightEnv.headlightStrength)
        GLES30.glUniform3f(bwStreetlightPos, lightEnv.streetlightPos.x, lightEnv.streetlightPos.y, lightEnv.streetlightPos.z)
        GLES30.glUniform1f(bwStreetlightStrength, lightEnv.streetlightStrength)

        if (shadowsActive) {
            GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, shadowDepthTex)
        }

        val maxVegLod = minOf(
            when (gfx.vegetationDensity) {
                QualityTier.LOW -> 0
                QualityTier.MEDIUM -> 1
                QualityTier.HIGH, QualityTier.ULTRA -> 2
            },
            budget.maxVegetationLod
        )
        val archMaxLod = when (gfx.textureQuality) {
            QualityTier.LOW -> 1
            QualityTier.MEDIUM, QualityTier.HIGH, QualityTier.ULTRA -> 2
        }

        var boundTexType: TextureType? = null
        var lastFoliageSway = -1f

        for (s in visibleSectorsScratch.indices) {
            val sec = visibleSectorsScratch[s]
            val secDist = sec.sectorId.distanceToPointXZ(camEye.x, camEye.z)
            val farCullLod = if (secDist > 115f * budget.lodDistanceMultiplier) 1 else 2

            for (i in sec.batches.indices) {
                val b = sec.batches[i]
                val allowedLod = if (b.isFoliage) minOf(maxVegLod, farCullLod) else minOf(archMaxLod, farCullLod)
                if (b.lodTier > allowedLod) continue

                if (b.textureType != boundTexType) {
                    GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
                    GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, assets.getTexture(b.textureType))
                    GLES30.glActiveTexture(GLES30.GL_TEXTURE2)
                    GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, assets.getNormalTexture(b.textureType))
                    GLES30.glActiveTexture(GLES30.GL_TEXTURE3)
                    GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, assets.getPbrTexture(b.textureType))
                    boundTexType = b.textureType
                }

                val sway = if (b.isFoliage && secDist < 140f) 0.10f else 0.0f
                if (sway != lastFoliageSway) {
                    GLES30.glUniform1f(bwFoliageSway, sway)
                    lastFoliageSway = sway
                }

                b.mesh.draw()
                lastDrawCallCount++
                frameTriangles += b.mesh.triangleCount
            }
        }
        GLES30.glBindVertexArray(0)
    }

    /**
     * Renders lightweight animated ambient elements (cycling intersection traffic signals,
     * gently rippling fountain spray column, fluttering civic & marina flags).
     */
    private fun renderDynamicAmbientProps(
        camEye: Vec3,
        gfx: GraphicsConfig,
        drawDist: Float,
        lightEnv: LightingEnvironment,
        outputLinear: Boolean
    ) {
        var anyDynamic = false
        for (s in visibleSectorsScratch.indices) {
            if (visibleSectorsScratch[s].dynamicObjects.isNotEmpty()) {
                anyDynamic = true
                break
            }
        }
        if (!anyDynamic) return

        worldShader.use()
        GLES30.glUniformMatrix4fv(wViewProj, 1, false, viewProjMatrix, 0)
        GLES30.glUniformMatrix4fv(wLightSpace, 1, false, lightSpaceMatrix, 0)
        GLES30.glUniform3f(wSunDir, lightEnv.sunDirection.x, lightEnv.sunDirection.y, lightEnv.sunDirection.z)
        GLES30.glUniform3f(wCameraPos, camEye.x, camEye.y, camEye.z)
        GLES30.glUniform1i(wShadowsOn, 0)
        GLES30.glUniform1i(wPcfOn, 0)
        GLES30.glUniform1i(wEnhSpec, if (gfx.enhancedSpecular) 1 else 0)
        GLES30.glUniform1i(wNormalOn, 0)
        GLES30.glUniform1i(wReflQuality, gfx.reflectionQuality.level)
        GLES30.glUniform1i(wOutputLinear, if (outputLinear) 1 else 0)
        GLES30.glUniform1f(wFogStart, drawDist * 0.44f)
        GLES30.glUniform1f(wFogEnd, drawDist * 1.04f)
        GLES30.glUniform1i(wDiffuseMap, 0)
        GLES30.glUniform1i(wShadowMap, 1)
        GLES30.glUniform1i(wNormalMap, 2)
        GLES30.glUniform1i(wPbrMap, 3)
        GLES30.glUniform3f(wHeadlightPos, lightEnv.headlightPos.x, lightEnv.headlightPos.y, lightEnv.headlightPos.z)
        GLES30.glUniform3f(wHeadlightDir, lightEnv.headlightDir.x, lightEnv.headlightDir.y, lightEnv.headlightDir.z)
        GLES30.glUniform1f(wHeadlightStrength, lightEnv.headlightStrength)

        var boundTexType: TextureType? = null
        var boundMeshType: MeshType? = null
        var activeMesh: GpuMesh? = null
        val maxPropLod = maxOf(1, gfx.vegetationDensity.level)

        for (s in visibleSectorsScratch.indices) {
            val dynamics = visibleSectorsScratch[s].dynamicObjects
            for (i in dynamics.indices) {
                val obj = dynamics[i]
                if (obj.minLodLevel > maxPropLod) continue
                val dx = obj.center.x - camEye.x
                val dz = obj.center.z - camEye.z
                if (dx * dx + dz * dz > obj.maxVisibleDist * obj.maxVisibleDist) continue
                if (!frustum.intersectsAABB(obj.bounds)) continue

                var r = obj.colorR
                var g = obj.colorG
                var b = obj.colorB
                var emissive = obj.emissive
                var offsetY = 0f
                var scaleYMul = 1f
                var yawDeg = obj.rotationYDeg

                when (obj.animBehavior) {
                    AnimBehavior.TRAFFIC_LIGHT_NS -> {
                        emissive = 1.15f
                        when (gameManager.trafficManager.signalManager.getSignalColorForWorldLight(obj.center.x, obj.center.z, axisNS = true)) {
                            TrafficSignalColor.GREEN -> { r = 0.16f; g = 0.95f; b = 0.34f }
                            TrafficSignalColor.YELLOW -> { r = 0.98f; g = 0.78f; b = 0.14f }
                            TrafficSignalColor.RED -> { r = 0.96f; g = 0.18f; b = 0.16f }
                        }
                    }
                    AnimBehavior.TRAFFIC_LIGHT_EW -> {
                        emissive = 1.15f
                        when (gameManager.trafficManager.signalManager.getSignalColorForWorldLight(obj.center.x, obj.center.z, axisNS = false)) {
                            TrafficSignalColor.GREEN -> { r = 0.16f; g = 0.95f; b = 0.34f }
                            TrafficSignalColor.YELLOW -> { r = 0.98f; g = 0.78f; b = 0.14f }
                            TrafficSignalColor.RED -> { r = 0.96f; g = 0.18f; b = 0.16f }
                        }
                    }
                    AnimBehavior.FOUNTAIN_SPRAY -> {
                        val pulse = sin(elapsedTimeSec * 4.2f) * 0.14f
                        scaleYMul = 1.0f + pulse
                        offsetY = pulse * 0.45f
                        emissive = 0.38f + 0.12f * sin(elapsedTimeSec * 6.5f)
                    }
                    AnimBehavior.FLAG_WAVE -> {
                        yawDeg = obj.rotationYDeg + sin(elapsedTimeSec * 2.8f + obj.center.x * 0.2f) * 14f
                    }
                    else -> {}
                }

                if (obj.textureType != boundTexType) {
                    GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
                    GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, assets.getTexture(obj.textureType))
                    GLES30.glActiveTexture(GLES30.GL_TEXTURE2)
                    GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, assets.getNormalTexture(obj.textureType))
                    GLES30.glActiveTexture(GLES30.GL_TEXTURE3)
                    GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, assets.getPbrTexture(obj.textureType))
                    boundTexType = obj.textureType
                }
                if (obj.meshType != boundMeshType) {
                    boundMeshType = obj.meshType
                    activeMesh = assets.getMesh(obj.meshType)
                    activeMesh.bind()
                }

                composeDynamicModelMatrix(
                    obj.center.x, obj.center.y + offsetY, obj.center.z,
                    obj.scale.x, obj.scale.y * scaleYMul, obj.scale.z,
                    yawDeg, dynamicModelMatrix
                )
                GLES30.glUniformMatrix4fv(wModel, 1, false, dynamicModelMatrix, 0)
                GLES30.glUniform2f(wUvScale, obj.uvScaleX, obj.uvScaleY)
                GLES30.glUniform3f(wColorTint, r, g, b)
                GLES30.glUniform1f(wEmissive, emissive)
                GLES30.glUniform1f(wShininess, obj.shininess)
                GLES30.glUniform1f(wSpecular, obj.specularStrength)
                activeMesh?.drawBound()
                lastDrawCallCount++
                frameTriangles += activeMesh?.triangleCount ?: 0
            }
        }
        if (boundMeshType != null) GpuMesh.unbind()
    }

    /**
     * Renders the Coastal Ocean Bay & Marina Basin using our upgraded multi-layer water shader.
     */
    private fun renderAnimatedWaterRegions(
        camEye: Vec3,
        gfx: GraphicsConfig,
        drawDist: Float,
        activeSunDir: Vec3,
        outputLinear: Boolean
    ) {
        val waterMesh = assets.waterMesh ?: return
        val regions = gameManager.worldManager.terrain.waterRegions
        if (regions.isEmpty()) return

        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        GLES30.glDisable(GLES30.GL_CULL_FACE)

        waterShader.use()
        GLES30.glUniformMatrix4fv(waterViewProj, 1, false, viewProjMatrix, 0)
        GLES30.glUniform1f(waterTime, elapsedTimeSec)
        GLES30.glUniform3f(waterSunDir, activeSunDir.x, activeSunDir.y, activeSunDir.z)
        GLES30.glUniform3f(waterCamPos, camEye.x, camEye.y, camEye.z)
        GLES30.glUniform1i(waterQualityLoc, gfx.waterQuality.level)
        GLES30.glUniform1i(waterOutputLinearLoc, if (outputLinear) 1 else 0)
        GLES30.glUniform1f(waterFogStart, drawDist * 0.44f)
        GLES30.glUniform1f(waterFogEnd, drawDist * 1.04f)

        val waterBounds = cachedWaterBounds ?: Array(regions.size) { idx ->
            val reg = regions[idx]
            AABB(reg.minX, reg.surfaceY - 0.5f, reg.minZ, reg.maxX, reg.surfaceY + 0.5f, reg.maxZ, reg.id)
        }.also { cachedWaterBounds = it }

        waterMesh.bind()
        for (i in regions.indices) {
            val reg = regions[i]
            if (!frustum.intersectsAABB(waterBounds[i])) continue

            val cx = (reg.minX + reg.maxX) * 0.5f
            val cz = (reg.minZ + reg.maxZ) * 0.5f
            val sx = reg.maxX - reg.minX
            val sz = reg.maxZ - reg.minZ
            Matrix.setIdentityM(waterModelMatrix, 0)
            Matrix.translateM(waterModelMatrix, 0, cx, reg.surfaceY, cz)
            Matrix.scaleM(waterModelMatrix, 0, sx, 1f, sz)

            GLES30.glUniformMatrix4fv(waterModel, 1, false, waterModelMatrix, 0)
            waterMesh.drawBound()
            lastDrawCallCount++
            frameTriangles += waterMesh.triangleCount
        }
        GpuMesh.unbind()
        GLES30.glEnable(GLES30.GL_CULL_FACE)
        GLES30.glDisable(GLES30.GL_BLEND)
    }

    private fun renderSkyDome(activeSunDir: Vec3, studioBg: Boolean, outputLinear: Boolean) {
        GLES30.glDepthFunc(GLES30.GL_LEQUAL)
        GLES30.glDisable(GLES30.GL_CULL_FACE)
        skyShader.use()
        System.arraycopy(viewMatrix, 0, viewNoTranslate, 0, 16)
        viewNoTranslate[12] = 0f; viewNoTranslate[13] = 0f; viewNoTranslate[14] = 0f
        Matrix.multiplyMM(skyViewProj, 0, projMatrix, 0, viewNoTranslate, 0)
        GLES30.glUniformMatrix4fv(skyViewProjLoc, 1, false, skyViewProj, 0)
        GLES30.glUniform3f(skySunDirLoc, activeSunDir.x, activeSunDir.y, activeSunDir.z)
        GLES30.glUniform1i(skyStudioBgLoc, if (studioBg) 1 else 0)
        GLES30.glUniform1i(skyOutputLinearLoc, if (outputLinear) 1 else 0)
        GLES30.glUniform1f(skyTimeLoc, elapsedTimeSec)
        assets.skyMesh?.draw()
        GLES30.glEnable(GLES30.GL_CULL_FACE)
        GLES30.glDepthFunc(GLES30.GL_LESS)
        lastDrawCallCount++
        frameTriangles += 12
    }

    fun releaseGpuResources() {
        glResourcesReady = false
        gpuSectors.values.forEach { it.delete() }
        gpuSectors.clear()
        totalSectorGpuBytes = 0L
        vehicleRenderer.release()
        gltfGpuCache.releaseAll()
        assets.release()
        deleteSceneFbo()
        deleteShadowFbo()
        if (::worldShader.isInitialized) worldShader.delete()
        if (::batchedWorldShader.isInitialized) batchedWorldShader.delete()
        if (::shadowShader.isInitialized) shadowShader.delete()
        if (::batchedShadowShader.isInitialized) batchedShadowShader.delete()
        if (::skinnedShader.isInitialized) skinnedShader.delete()
        if (::skinnedShadowShader.isInitialized) skinnedShadowShader.delete()
        if (::vehicleShader.isInitialized) vehicleShader.delete()
        if (::particleShader.isInitialized) particleShader.delete()
        if (::waterShader.isInitialized) waterShader.delete()
        if (::skyShader.isInitialized) skyShader.delete()
        if (::blitShader.isInitialized) blitShader.delete()
        if (::postProcessShader.isInitialized) postProcessShader.delete()
    }

    /**
     * Creates or resizes the offscreen scene FBO. When [wantHdr] is true, attempts RGBA16F
     * for true HDR bloom headroom and falls back cleanly to guaranteed ES 3.0 core RGBA8.
     * Phase 3.3.4-R7: Enforces FBO resize cooldown for adaptive changes to prevent GPU FBO thrash.
     */
    private fun ensureSceneFbo(renderScale: Float, wantHdr: Boolean, forceResize: Boolean = false) {
        val targetW = (screenWidth * renderScale).toInt().coerceAtLeast(320)
        val targetH = (screenHeight * renderScale).toInt().coerceAtLeast(180)
        if (sceneFbo != 0 && targetW == currentFboW && targetH == currentFboH && sceneFboHdr == wantHdr) return
        if (sceneFbo != 0 && !performanceMonitor.canResizeFbo(forceUserChange = forceResize)) return

        deleteSceneFbo()

        if (wantHdr && tryCreateSceneFbo(targetW, targetH, GLES30.GL_RGBA16F, GLES30.GL_HALF_FLOAT)) {
            sceneFboHdr = true
            return
        }
        if (tryCreateSceneFbo(targetW, targetH, GLES30.GL_RGBA8, GLES30.GL_UNSIGNED_BYTE)) {
            sceneFboHdr = false
        }
    }

    private fun tryCreateSceneFbo(targetW: Int, targetH: Int, internalFormat: Int, pixelType: Int): Boolean {
        val fbo = IntArray(1); val tex = IntArray(1); val rbo = IntArray(1)
        GLES30.glGenFramebuffers(1, fbo, 0)
        GLES30.glGenTextures(1, tex, 0)
        GLES30.glGenRenderbuffers(1, rbo, 0)

        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tex[0])
        GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, internalFormat, targetW, targetH, 0, GLES30.GL_RGBA, pixelType, null)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)

        GLES30.glBindRenderbuffer(GLES30.GL_RENDERBUFFER, rbo[0])
        GLES30.glRenderbufferStorage(GLES30.GL_RENDERBUFFER, GLES30.GL_DEPTH_COMPONENT24, targetW, targetH)

        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fbo[0])
        GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, tex[0], 0)
        GLES30.glFramebufferRenderbuffer(GLES30.GL_FRAMEBUFFER, GLES30.GL_DEPTH_ATTACHMENT, GLES30.GL_RENDERBUFFER, rbo[0])

        val complete = GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER) == GLES30.GL_FRAMEBUFFER_COMPLETE
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        if (complete) {
            sceneFbo = fbo[0]; sceneColorTex = tex[0]; sceneDepthRbo = rbo[0]
            currentFboW = targetW; currentFboH = targetH
            return true
        }
        GLES30.glDeleteFramebuffers(1, fbo, 0)
        GLES30.glDeleteTextures(1, tex, 0)
        GLES30.glDeleteRenderbuffers(1, rbo, 0)
        return false
    }

    private fun ensureShadowFbo(size: Int) {
        if (size <= 0) {
            if (shadowFbo != 0) deleteShadowFbo()
            return
        }
        if (shadowFbo != 0 && currentShadowSize == size) return
        deleteShadowFbo()

        val fbo = IntArray(1); val tex = IntArray(1)
        GLES30.glGenFramebuffers(1, fbo, 0)
        GLES30.glGenTextures(1, tex, 0)

        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tex[0])
        GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_DEPTH_COMPONENT24, size, size, 0, GLES30.GL_DEPTH_COMPONENT, GLES30.GL_UNSIGNED_INT, null)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_NEAREST)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_NEAREST)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)

        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fbo[0])
        GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_DEPTH_ATTACHMENT, GLES30.GL_TEXTURE_2D, tex[0], 0)
        GLES30.glDrawBuffers(1, glDrawNone, 0)
        GLES30.glReadBuffer(GLES30.GL_NONE)

        if (GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER) == GLES30.GL_FRAMEBUFFER_COMPLETE) {
            shadowFbo = fbo[0]; shadowDepthTex = tex[0]; currentShadowSize = size
        } else {
            GLES30.glDeleteFramebuffers(1, fbo, 0)
            GLES30.glDeleteTextures(1, tex, 0)
        }
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
    }

    private fun deleteSceneFbo() {
        if (sceneFbo != 0) GLES30.glDeleteFramebuffers(1, intArrayOf(sceneFbo), 0)
        if (sceneColorTex != 0) GLES30.glDeleteTextures(1, intArrayOf(sceneColorTex), 0)
        if (sceneDepthRbo != 0) GLES30.glDeleteRenderbuffers(1, intArrayOf(sceneDepthRbo), 0)
        sceneFbo = 0; sceneColorTex = 0; sceneDepthRbo = 0; currentFboW = 0; currentFboH = 0; sceneFboHdr = false
    }

    private fun deleteShadowFbo() {
        if (shadowFbo != 0) GLES30.glDeleteFramebuffers(1, intArrayOf(shadowFbo), 0)
        if (shadowDepthTex != 0) GLES30.glDeleteTextures(1, intArrayOf(shadowDepthTex), 0)
        shadowFbo = 0; shadowDepthTex = 0; currentShadowSize = 0
    }

    companion object {
        private fun composeDynamicModelMatrix(
            cx: Float, cy: Float, cz: Float,
            sx: Float, sy: Float, sz: Float,
            rotYDeg: Float,
            out: FloatArray
        ) {
            val rad = Math.toRadians(rotYDeg.toDouble())
            val c = cos(rad).toFloat()
            val s = sin(rad).toFloat()
            out[0] = c * sx; out[1] = 0f; out[2] = -s * sx; out[3] = 0f
            out[4] = 0f;     out[5] = sy; out[6] = 0f;      out[7] = 0f
            out[8] = s * sz; out[9] = 0f; out[10] = c * sz; out[11] = 0f
            out[12] = cx;    out[13] = cy; out[14] = cz;    out[15] = 1f
        }
    }
}
