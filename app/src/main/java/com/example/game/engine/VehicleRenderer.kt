package com.example.game.engine

import android.opengl.GLES30
import android.opengl.Matrix
import com.example.game.gltf.GltfGpuCache
import com.example.game.gltf.GpuGltfModel
import com.example.game.math.AABB
import com.example.game.math.Frustum
import com.example.game.math.Vec3
import com.example.game.settings.GraphicsConfig
import com.example.game.settings.GraphicsQuality
import com.example.game.settings.QualityTier
import com.example.game.vehicle.VehicleAnimationManager
import com.example.game.vehicle.VehicleAssetManager
import com.example.game.vehicle.VehicleCameraMode
import com.example.game.vehicle.VehicleCategory
import com.example.game.vehicle.VehicleDamageTier
import com.example.game.vehicle.VehicleDriveType
import com.example.game.vehicle.VehicleInstance
import com.example.game.vehicle.VehicleStabilitySpec
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.EnumMap

data class VehicleRenderStats(
    val drawCalls: Int = 0,
    val triangles: Int = 0
)

/**
 * High-performance OpenGL ES 3.0 Vehicle Renderer (Phase 2.3):
 * - Shares exactly 8 cached GPU vehicle GLB models across all 40 world vehicles via GltfGpuCache
 * - Renders LOD0 (<95m) with full animated suspension, spinning/steering wheels, swinging doors,
 *   rotating steering wheel/handlebars, spinning bicycle cranks, and glowing dynamic lights
 * - Renders LOD1 (95m..drawDistance) using single-draw lightweight proxy meshes (~140 tris)
 * - Casts vehicle shadow proxies into the shared shadow map
 * - Renders lightweight pooled particle billboards (exhaust, dust, tire smoke, damage smoke)
 */
class VehicleRenderer {
    companion object {
        const val LOD0_DISTANCE_METERS = 95f
    }

    private val gpuModels = EnumMap<VehicleCategory, GpuGltfModel>(VehicleCategory::class.java)

    // Uniform locations for VEHICLE shader
    private var uModel = -1; private var uViewProj = -1; private var uLightSpace = -1
    private var uBaseColor = -1; private var uMetallic = -1; private var uRoughness = -1
    private var uEmissive = -1; private var uClearcoat = -1; private var uGlassMode = -1
    private var uSunDir = -1; private var uCameraPos = -1
    private var uShadowsOn = -1; private var uPcfOn = -1
    private var uFogStart = -1; private var uFogEnd = -1; private var uShadowMap = -1
    private var uBaseColorMap = -1; private var uHasBaseColorMap = -1
    private var uReflectionQuality = -1; private var uOutputLinear = -1

    // Uniform locations for SHADOW shader
    private var shModel = -1; private var shLightSpace = -1

    // Uniform locations & tiny shared quad VAO for PARTICLE shader
    private var pViewProj = -1; private var pWorldPos = -1
    private var pCamRight = -1; private var pCamUp = -1
    private var pSize = -1; private var pColor = -1
    private var particleVao = 0; private var particleVbo = 0

    // Zero-allocation scratch matrices
    private val chassisMat = FloatArray(16)
    private val partMat = FloatArray(16)
    private val localMat = FloatArray(16)

    fun bindUniforms(vehicleShader: ShaderProgram, shadowShader: ShaderProgram, particleShader: ShaderProgram) {
        uModel = vehicleShader.uniform("uModel")
        uViewProj = vehicleShader.uniform("uViewProj")
        uLightSpace = vehicleShader.uniform("uLightSpaceMatrix")
        uBaseColor = vehicleShader.uniform("uBaseColor")
        uMetallic = vehicleShader.uniform("uMetallic")
        uRoughness = vehicleShader.uniform("uRoughness")
        uEmissive = vehicleShader.uniform("uEmissive")
        uClearcoat = vehicleShader.uniform("uClearcoat")
        uGlassMode = vehicleShader.uniform("uGlassMode")
        uSunDir = vehicleShader.uniform("uSunDir")
        uCameraPos = vehicleShader.uniform("uCameraPos")
        uShadowsOn = vehicleShader.uniform("uShadowsEnabled")
        uPcfOn = vehicleShader.uniform("uPcfEnabled")
        uFogStart = vehicleShader.uniform("uFogStart")
        uFogEnd = vehicleShader.uniform("uFogEnd")
        uShadowMap = vehicleShader.uniform("uShadowMap")
        uBaseColorMap = vehicleShader.uniform("uBaseColorMap")
        uHasBaseColorMap = vehicleShader.uniform("uHasBaseColorMap")
        uReflectionQuality = vehicleShader.uniform("uReflectionQuality")
        uOutputLinear = vehicleShader.uniform("uOutputLinear")

        shModel = shadowShader.uniform("uModel")
        shLightSpace = shadowShader.uniform("uLightSpaceMatrix")

        pViewProj = particleShader.uniform("uViewProj")
        pWorldPos = particleShader.uniform("uWorldPos")
        pCamRight = particleShader.uniform("uCamRight")
        pCamUp = particleShader.uniform("uCamUp")
        pSize = particleShader.uniform("uSize")
        pColor = particleShader.uniform("uColor")

        initParticleQuad()
        gpuModels.clear()
    }

    private fun initParticleQuad() {
        deleteParticleQuad()
        val corners = floatArrayOf(
            -0.5f, -0.5f,
             0.5f, -0.5f,
             0.5f,  0.5f,
            -0.5f, -0.5f,
             0.5f,  0.5f,
            -0.5f,  0.5f
        )
        val buf = ByteBuffer.allocateDirect(corners.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        buf.put(corners).position(0)
        val vao = IntArray(1); val vbo = IntArray(1)
        GLES30.glGenVertexArrays(1, vao, 0)
        GLES30.glGenBuffers(1, vbo, 0)
        GLES30.glBindVertexArray(vao[0])
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo[0])
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, corners.size * 4, buf, GLES30.GL_STATIC_DRAW)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 8, 0)
        GLES30.glBindVertexArray(0)
        particleVao = vao[0]
        particleVbo = vbo[0]
    }

    private fun getOrUploadModel(
        category: VehicleCategory,
        assetManager: VehicleAssetManager,
        gpuCache: GltfGpuCache
    ): GpuGltfModel? {
        gpuModels[category]?.let { return it }
        val asset = assetManager.getOrLoad(category) ?: return null
        val uploaded = gpuCache.getOrUpload(asset)
        gpuModels[category] = uploaded
        return uploaded
    }

    fun renderVehicleShadows(
        vehicles: List<VehicleInstance>,
        focusPos: Vec3,
        shadowRadius: Float,
        lightSpaceMatrix: FloatArray,
        shadowShader: ShaderProgram,
        assetManager: VehicleAssetManager,
        gpuCache: GltfGpuCache
    ): VehicleRenderStats {
        val maxDistSq = (shadowRadius + 6f) * (shadowRadius + 6f)
        var draws = 0
        var tris = 0

        shadowShader.use()
        GLES30.glUniformMatrix4fv(shLightSpace, 1, false, lightSpaceMatrix, 0)

        for (i in vehicles.indices) {
            val v = vehicles[i]
            val rPos = resolvedRenderPosition(v)
            val dx = rPos.x - focusPos.x
            val dz = rPos.z - focusPos.z
            if (!v.isOccupiedByPlayer && dx * dx + dz * dz > maxDistSq) continue

            val model = getOrUploadModel(v.category, assetManager, gpuCache) ?: continue
            composeChassisMatrix(v, chassisMat)
            GLES30.glUniformMatrix4fv(shModel, 1, false, chassisMat, 0)

            // Draw lightweight lod1_proxy into shadow map (1 fast draw call per vehicle!)
            val proxy = model.primitives.firstOrNull { it.slotName == "lod1_proxy" }
            if (proxy != null) {
                proxy.draw()
                draws++
                tris += proxy.indexCount / 3
            }
        }
        return VehicleRenderStats(draws, tris)
    }

    fun renderVehicles(
        vehicles: List<VehicleInstance>,
        camEye: Vec3,
        frustum: Frustum,
        viewProjMatrix: FloatArray,
        lightSpaceMatrix: FloatArray,
        sunDir: Vec3,
        quality: GraphicsQuality,
        shadowsActive: Boolean,
        shadowDepthTex: Int,
        indicatorBlinkOn: Boolean,
        vehicleShader: ShaderProgram,
        assetManager: VehicleAssetManager,
        gpuCache: GltfGpuCache,
        animManager: VehicleAnimationManager,
        graphicsConfig: GraphicsConfig? = null,
        outputLinear: Boolean = false,
        cameraMode: VehicleCameraMode = VehicleCameraMode.CHASE_FAR,
        lodDistanceMultiplier: Float = 1.0f
    ): VehicleRenderStats {
        val cfg = graphicsConfig ?: quality.defaultConfig()
        val maxDrawDist = cfg.drawDistance + 12f
        val maxDrawDistSq = maxDrawDist * maxDrawDist
        val baseLod0 = when (cfg.vehicleDetail) {
            QualityTier.LOW -> 58f
            QualityTier.MEDIUM -> 88f
            QualityTier.HIGH -> 115f
            QualityTier.ULTRA -> 140f
        } * lodDistanceMultiplier.coerceIn(0.6f, 1.15f)
        val lod0DistSq = baseLod0 * baseLod0
        val interiorCutoffSq = when (cfg.vehicleDetail) {
            QualityTier.LOW -> 0f // Only render interior when player is inside/cockpit
            QualityTier.MEDIUM -> 18f * 18f
            QualityTier.HIGH -> 30f * 30f
            QualityTier.ULTRA -> 44f * 44f
        }

        var draws = 0
        var tris = 0

        vehicleShader.use()
        GLES30.glUniformMatrix4fv(uViewProj, 1, false, viewProjMatrix, 0)
        GLES30.glUniformMatrix4fv(uLightSpace, 1, false, lightSpaceMatrix, 0)
        GLES30.glUniform3f(uSunDir, sunDir.x, sunDir.y, sunDir.z)
        GLES30.glUniform3f(uCameraPos, camEye.x, camEye.y, camEye.z)
        GLES30.glUniform1i(uShadowsOn, if (shadowsActive) 1 else 0)
        GLES30.glUniform1i(uPcfOn, if (cfg.pcfSoftShadows) 1 else 0)
        GLES30.glUniform1f(uFogStart, cfg.drawDistance * 0.45f)
        GLES30.glUniform1f(uFogEnd, cfg.drawDistance * 1.02f)
        GLES30.glUniform1i(uShadowMap, 1)
        if (uBaseColorMap >= 0) GLES30.glUniform1i(uBaseColorMap, 0)
        if (uReflectionQuality >= 0) GLES30.glUniform1i(uReflectionQuality, cfg.reflectionQuality.ordinal)
        if (uOutputLinear >= 0) GLES30.glUniform1i(uOutputLinear, if (outputLinear) 1 else 0)

        if (shadowsActive) {
            GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, shadowDepthTex)
        }

        val renderCfg = VehicleStabilitySpec.DEFAULT.render

        for (i in vehicles.indices) {
            val v = vehicles[i]
            val rPos = resolvedRenderPosition(v)
            val dx = rPos.x - camEye.x
            val dz = rPos.z - camEye.z
            val distSq = dx * dx + dz * dz
            if (!v.isOccupiedByPlayer && distSq > maxDrawDistSq) continue

            val cat = v.category
            val stability = VehicleStabilitySpec.profileFor(cat)
            val r = maxOf(cat.halfWidth, cat.halfLength) + 0.6f
            val bounds = AABB(
                rPos.x - r, rPos.y - 0.2f, rPos.z - r,
                rPos.x + r, rPos.y + cat.heightMeters + 0.5f, rPos.z + r,
                v.id
            )
            if (!frustum.intersectsAABB(bounds)) continue

            val model = getOrUploadModel(cat, assetManager, gpuCache) ?: continue
            composeChassisMatrix(v, chassisMat)
            val smoothedSteerDeg = finiteOrZero(if (v.renderPoseInitialized) v.renderSteerAngleDeg else v.steerAngleDeg)

            val useLod1 = !v.isOccupiedByPlayer && distSq > lod0DistSq
            val paint = v.appearance.paintColor
            val dmgDarken = when (v.damageTier) {
                VehicleDamageTier.PRISTINE -> 1.0f
                VehicleDamageTier.LIGHT -> 0.96f
                VehicleDamageTier.MODERATE -> 0.88f
                VehicleDamageTier.SEVERE -> 0.76f
                VehicleDamageTier.ENGINE_DISABLED -> 0.64f
            }

            if (useLod1) {
                val proxy = model.primitives.firstOrNull { it.slotName == "lod1_proxy" } ?: continue
                GLES30.glUniformMatrix4fv(uModel, 1, false, chassisMat, 0)
                bindSlotTexture(model, proxy.materialIndex, allowTexture = false)
                setMaterial(paint.r * dmgDarken, paint.g * dmgDarken, paint.b * dmgDarken, 0.35f, 0.30f, 0f, 0.65f, 0f)
                proxy.draw()
                draws++
                tris += proxy.indexCount / 3
                continue
            }

            // === LOD0 FULL ANIMATED VEHICLE RENDER ===
            val showDetailedInterior = v.isOccupiedByPlayer || (distSq <= interiorCutoffSq)
            val useEmbeddedTextures = cfg.textureQuality != QualityTier.LOW || v.isOccupiedByPlayer
            var tirePrim: com.example.game.gltf.GpuGltfPrimitive? = null
            var rimPrim: com.example.game.gltf.GpuGltfPrimitive? = null

            for (p in model.primitives) {
                when (p.slotName) {
                    "lod1_proxy" -> continue
                    "wheel_tire" -> { tirePrim = p; continue }
                    "wheel_rim" -> { rimPrim = p; continue }
                    "body_paint" -> {
                        GLES30.glUniformMatrix4fv(uModel, 1, false, chassisMat, 0)
                        bindSlotTexture(model, p.materialIndex, useEmbeddedTextures)
                        setMaterial(paint.r * dmgDarken, paint.g * dmgDarken, paint.b * dmgDarken, 0.36f, 0.20f, 0f, 0.92f, 0f)
                        p.draw(); draws++; tris += p.indexCount / 3
                    }
                    "glass" -> {
                        // In Cockpit view on the active vehicle, keep glass subtly readable without obstructing view
                        if (v.isOccupiedByPlayer && cameraMode == VehicleCameraMode.COCKPIT) continue
                        GLES30.glUniformMatrix4fv(uModel, 1, false, chassisMat, 0)
                        bindSlotTexture(model, p.materialIndex, allowTexture = false)
                        setMaterial(0.08f, 0.13f, 0.19f, 0.12f, 0.06f, 0f, 0.98f, 1.0f)
                        p.draw(); draws++; tris += p.indexCount / 3
                    }
                    "trim_interior" -> {
                        GLES30.glUniformMatrix4fv(uModel, 1, false, chassisMat, 0)
                        bindSlotTexture(model, p.materialIndex, useEmbeddedTextures)
                        setMaterial(0.18f, 0.19f, 0.22f, 0.16f, 0.62f, 0f, 0.10f, 0f)
                        p.draw(); draws++; tris += p.indexCount / 3
                    }
                    "interior_dash" -> {
                        if (!showDetailedInterior) continue
                        GLES30.glUniformMatrix4fv(uModel, 1, false, chassisMat, 0)
                        bindSlotTexture(model, p.materialIndex, useEmbeddedTextures)
                        setMaterial(0.14f, 0.15f, 0.18f, 0.10f, 0.56f, 0f, 0.14f, 0f)
                        p.draw(); draws++; tris += p.indexCount / 3
                    }
                    "interior_seats" -> {
                        if (!showDetailedInterior) continue
                        GLES30.glUniformMatrix4fv(uModel, 1, false, chassisMat, 0)
                        bindSlotTexture(model, p.materialIndex, allowTexture = false)
                        // Rich stitched charcoal/saddle leather sheen
                        setMaterial(0.22f, 0.18f, 0.16f, 0.04f, 0.48f, 0f, 0.18f, 0f)
                        p.draw(); draws++; tris += p.indexCount / 3
                    }
                    "interior_gauges" -> {
                        if (!showDetailedInterior) continue
                        GLES30.glUniformMatrix4fv(uModel, 1, false, chassisMat, 0)
                        bindSlotTexture(model, p.materialIndex, allowTexture = false)
                        val rpmNorm = ((v.engineRpm - 800f) / 6600f).coerceIn(0f, 1f)
                        val rpmGlow = if (v.engineRunning || v.headlightsOn) {
                            (0.45f + rpmNorm * 0.52f).coerceIn(0.42f, 0.98f)
                        } else {
                            0.08f
                        }
                        val redShift = (rpmNorm - 0.72f).coerceIn(0f, 0.28f) * 2.4f
                        setMaterial(
                            (0.26f + redShift * 0.72f).coerceAtMost(1.0f),
                            (0.84f - redShift * 0.45f).coerceAtLeast(0.25f),
                            (0.96f - redShift * 0.65f).coerceAtLeast(0.20f),
                            0.05f, 0.18f, rpmGlow, 0.35f, 0f
                        )
                        p.draw(); draws++; tris += p.indexCount / 3
                    }
                    "interior_mirror" -> {
                        if (!showDetailedInterior) continue
                        GLES30.glUniformMatrix4fv(uModel, 1, false, chassisMat, 0)
                        bindSlotTexture(model, p.materialIndex, allowTexture = false)
                        setMaterial(0.76f, 0.80f, 0.85f, 0.94f, 0.08f, 0f, 0.85f, 0f)
                        p.draw(); draws++; tris += p.indexCount / 3
                    }
                    "chrome_trim" -> {
                        GLES30.glUniformMatrix4fv(uModel, 1, false, chassisMat, 0)
                        bindSlotTexture(model, p.materialIndex, allowTexture = false)
                        setMaterial(0.84f, 0.86f, 0.90f, 0.90f, 0.16f, 0f, 0.75f, 0f)
                        p.draw(); draws++; tris += p.indexCount / 3
                    }
                    "door_fl" -> {
                        Matrix.setIdentityM(localMat, 0)
                        Matrix.translateM(localMat, 0, cat.doorHingeOffset.x, cat.doorHingeOffset.y, cat.doorHingeOffset.z)
                        // Swing driver door cleanly outward toward +X (left side)
                        if (v.doorOpenAmount > 0.002f) {
                            Matrix.rotateM(localMat, 0, -v.doorOpenAmount * 62f, 0f, 1f, 0f)
                        }
                        Matrix.multiplyMM(partMat, 0, chassisMat, 0, localMat, 0)
                        GLES30.glUniformMatrix4fv(uModel, 1, false, partMat, 0)
                        bindSlotTexture(model, p.materialIndex, useEmbeddedTextures)
                        setMaterial(paint.r * dmgDarken, paint.g * dmgDarken, paint.b * dmgDarken, 0.36f, 0.20f, 0f, 0.92f, 0f)
                        p.draw(); draws++; tris += p.indexCount / 3
                    }
                    "steering_wheel" -> {
                        if (!showDetailedInterior) continue
                        val swDeg = finiteOrZero(animManager.steeringWheelAngleDeg(v))
                            .coerceIn(-renderCfg.maxSteeringWheelVisualDeg, renderCfg.maxSteeringWheelVisualDeg)
                        Matrix.setIdentityM(localMat, 0)
                        Matrix.translateM(localMat, 0, cat.steeringPivotOffset.x, cat.steeringPivotOffset.y, cat.steeringPivotOffset.z)
                        Matrix.rotateM(localMat, 0, 22f, 1f, 0f, 0f)
                        Matrix.rotateM(localMat, 0, -swDeg, 0f, 0f, 1f)
                        Matrix.multiplyMM(partMat, 0, chassisMat, 0, localMat, 0)
                        GLES30.glUniformMatrix4fv(uModel, 1, false, partMat, 0)
                        bindSlotTexture(model, p.materialIndex, allowTexture = false)
                        setMaterial(0.14f, 0.15f, 0.17f, 0.20f, 0.48f, 0f, 0.18f, 0f)
                        p.draw(); draws++; tris += p.indexCount / 3
                    }
                    "handlebars" -> {
                        val barDeg = (smoothedSteerDeg * 0.9f)
                            .coerceIn(-renderCfg.maxHandlebarVisualDeg, renderCfg.maxHandlebarVisualDeg)
                        Matrix.setIdentityM(localMat, 0)
                        Matrix.translateM(localMat, 0, cat.steeringPivotOffset.x, cat.steeringPivotOffset.y, cat.steeringPivotOffset.z)
                        Matrix.rotateM(localMat, 0, barDeg, 0f, 1f, 0f)
                        Matrix.multiplyMM(partMat, 0, chassisMat, 0, localMat, 0)
                        GLES30.glUniformMatrix4fv(uModel, 1, false, partMat, 0)
                        bindSlotTexture(model, p.materialIndex, allowTexture = false)
                        setMaterial(0.24f, 0.26f, 0.30f, 0.65f, 0.32f, 0f, 0.25f, 0f)
                        p.draw(); draws++; tris += p.indexCount / 3
                    }
                    "crank_pedals" -> {
                        Matrix.setIdentityM(localMat, 0)
                        Matrix.translateM(localMat, 0, 0f, 0.32f, -0.06f)
                        Matrix.rotateM(localMat, 0, finiteOrZero(v.pedalSpinDeg), 1f, 0f, 0f)
                        Matrix.multiplyMM(partMat, 0, chassisMat, 0, localMat, 0)
                        GLES30.glUniformMatrix4fv(uModel, 1, false, partMat, 0)
                        bindSlotTexture(model, p.materialIndex, allowTexture = false)
                        setMaterial(0.28f, 0.30f, 0.34f, 0.72f, 0.30f, 0f, 0.20f, 0f)
                        p.draw(); draws++; tris += p.indexCount / 3
                    }
                    "lights_head" -> {
                        GLES30.glUniformMatrix4fv(uModel, 1, false, chassisMat, 0)
                        bindSlotTexture(model, p.materialIndex, allowTexture = false)
                        val on = v.headlightsOn
                        setMaterial(1.0f, 0.96f, 0.84f, 0.05f, 0.15f, if (on) 0.98f else 0.12f, 0.4f, 0f)
                        p.draw(); draws++; tris += p.indexCount / 3
                    }
                    "lights_brake" -> {
                        GLES30.glUniformMatrix4fv(uModel, 1, false, chassisMat, 0)
                        bindSlotTexture(model, p.materialIndex, allowTexture = false)
                        val on = v.brakeLightsOn
                        setMaterial(if (on) 1.0f else 0.48f, 0.08f, 0.06f, 0.05f, 0.20f, if (on) 0.95f else 0.06f, 0.35f, 0f)
                        p.draw(); draws++; tris += p.indexCount / 3
                    }
                    "lights_reverse" -> {
                        GLES30.glUniformMatrix4fv(uModel, 1, false, chassisMat, 0)
                        bindSlotTexture(model, p.materialIndex, allowTexture = false)
                        val on = v.reverseLightsOn
                        setMaterial(0.95f, 0.96f, 0.98f, 0.05f, 0.20f, if (on) 0.92f else 0.04f, 0.30f, 0f)
                        p.draw(); draws++; tris += p.indexCount / 3
                    }
                    "lights_ind_left" -> {
                        GLES30.glUniformMatrix4fv(uModel, 1, false, chassisMat, 0)
                        bindSlotTexture(model, p.materialIndex, allowTexture = false)
                        val on = v.leftIndicatorOn && indicatorBlinkOn
                        setMaterial(1.0f, 0.66f, 0.08f, 0.05f, 0.25f, if (on) 0.95f else 0.05f, 0.25f, 0f)
                        p.draw(); draws++; tris += p.indexCount / 3
                    }
                    "lights_ind_right" -> {
                        GLES30.glUniformMatrix4fv(uModel, 1, false, chassisMat, 0)
                        bindSlotTexture(model, p.materialIndex, allowTexture = false)
                        val on = v.rightIndicatorOn && indicatorBlinkOn
                        setMaterial(1.0f, 0.66f, 0.08f, 0.05f, 0.25f, if (on) 0.95f else 0.05f, 0.25f, 0f)
                        p.draw(); draws++; tris += p.indexCount / 3
                    }
                }
            }

            // Draw synchronized rotating, steering & suspension-traveling wheels
            if (tirePrim != null || rimPrim != null) {
                val wheelCount = if (cat.isTwoWheeler) 2 else 4
                val rim = v.appearance.wheelFinish
                for (w in 0 until wheelCount) {
                    val isFront = if (cat.isTwoWheeler) (w == 0) else (w < 2)
                    val wx = when {
                        cat.isTwoWheeler -> 0f
                        w == 0 || w == 2 -> cat.wheelTrackHalf
                        else -> -cat.wheelTrackHalf
                    }
                    val wz = if (isFront) cat.wheelFrontZ else cat.wheelRearZ
                    val compIdx = if (cat.isTwoWheeler) (if (w == 0) 0 else 2) else w
                    val rawComp = finiteOrZero(
                        if (v.renderPoseInitialized) v.renderWheelCompression[compIdx] else v.wheelCompression[compIdx]
                    )
                    val clampedComp = rawComp.coerceIn(
                        -cat.suspensionRest * 0.35f,
                        cat.suspensionRest * stability.maxWheelCompressionVisualRatio
                    )
                    val wy = (cat.wheelRadius + clampedComp * renderCfg.wheelCompressionVisualScale)
                        .coerceAtLeast(cat.wheelRadius * 0.72f)
                    val wheelSteerDeg = smoothedSteerDeg.coerceIn(-cat.maxSteerDeg, cat.maxSteerDeg)
                    val wheelSpinDeg = finiteOrZero(v.wheelSpinDeg)

                    Matrix.setIdentityM(localMat, 0)
                    Matrix.translateM(localMat, 0, wx, wy, wz)
                    if (isFront) {
                        Matrix.rotateM(localMat, 0, wheelSteerDeg, 0f, 1f, 0f)
                    }
                    Matrix.rotateM(localMat, 0, wheelSpinDeg, 1f, 0f, 0f)
                    Matrix.multiplyMM(partMat, 0, chassisMat, 0, localMat, 0)
                    GLES30.glUniformMatrix4fv(uModel, 1, false, partMat, 0)

                    if (tirePrim != null) {
                        bindSlotTexture(model, tirePrim.materialIndex, useEmbeddedTextures)
                        setMaterial(0.14f, 0.14f, 0.15f, 0.02f, 0.86f, 0f, 0.02f, 0f)
                        tirePrim.draw(); draws++; tris += tirePrim.indexCount / 3
                    }
                    if (rimPrim != null) {
                        bindSlotTexture(model, rimPrim.materialIndex, allowTexture = false)
                        setMaterial(rim.r, rim.g, rim.b, 0.88f, 0.18f, 0f, 0.55f, 0f)
                        rimPrim.draw(); draws++; tris += rimPrim.indexCount / 3
                    }
                }
            }
        }

        return VehicleRenderStats(draws, tris)
    }

    fun renderVehicleParticles(
        animManager: VehicleAnimationManager,
        viewMatrix: FloatArray,
        viewProjMatrix: FloatArray,
        particleShader: ShaderProgram
    ): VehicleRenderStats {
        if (particleVao == 0) return VehicleRenderStats()
        var activeAny = false
        val list = animManager.particles
        for (i in list.indices) {
            if (list[i].active) { activeAny = true; break }
        }
        if (!activeAny) return VehicleRenderStats()

        // Extract camera right & up vectors from column-major OpenGL viewMatrix
        val rightX = viewMatrix[0]; val rightY = viewMatrix[4]; val rightZ = viewMatrix[8]
        val upX = viewMatrix[1]; val upY = viewMatrix[5]; val upZ = viewMatrix[9]

        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        GLES30.glDepthMask(false)
        GLES30.glDisable(GLES30.GL_CULL_FACE)

        particleShader.use()
        GLES30.glUniformMatrix4fv(pViewProj, 1, false, viewProjMatrix, 0)
        GLES30.glUniform3f(pCamRight, rightX, rightY, rightZ)
        GLES30.glUniform3f(pCamUp, upX, upY, upZ)
        GLES30.glBindVertexArray(particleVao)

        var draws = 0
        for (i in list.indices) {
            val p = list[i]
            if (!p.active) continue
            val lifeFrac = (p.age / p.maxAge.coerceAtLeast(0.05f)).coerceIn(0f, 1f)
            val fadeAlpha = p.alpha * (1f - lifeFrac)
            if (fadeAlpha <= 0.01f) continue
            GLES30.glUniform3f(pWorldPos, p.x, p.y, p.z)
            GLES30.glUniform1f(pSize, p.size)
            GLES30.glUniform4f(pColor, p.r, p.g, p.b, fadeAlpha)
            GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 6)
            draws++
        }

        GLES30.glBindVertexArray(0)
        GLES30.glEnable(GLES30.GL_CULL_FACE)
        GLES30.glDepthMask(true)
        GLES30.glDisable(GLES30.GL_BLEND)
        return VehicleRenderStats(draws, draws * 2)
    }

    fun release() {
        gpuModels.clear()
        deleteParticleQuad()
    }

    private fun deleteParticleQuad() {
        if (particleVao != 0) GLES30.glDeleteVertexArrays(1, intArrayOf(particleVao), 0)
        if (particleVbo != 0) GLES30.glDeleteBuffers(1, intArrayOf(particleVbo), 0)
        particleVao = 0
        particleVbo = 0
    }

    private fun finiteOrZero(value: Float): Float = if (value.isFinite()) value else 0f

    private fun resolvedRenderPosition(v: VehicleInstance): Vec3 {
        val p = if (v.renderPoseInitialized) v.renderPosition else v.position
        return if (p.x.isFinite() && p.y.isFinite() && p.z.isFinite()) p else v.spawnPosition
    }

    private fun composeChassisMatrix(v: VehicleInstance, out: FloatArray) {
        val stability = VehicleStabilitySpec.profileFor(v.category)
        val pos = resolvedRenderPosition(v)
        val yawDeg = finiteOrZero(if (v.renderPoseInitialized) v.renderYawDeg else v.yawDeg)
        val pitchDeg = finiteOrZero(if (v.renderPoseInitialized) v.renderPitchDeg else v.pitchDeg)
            .coerceIn(-stability.maxPitchAngleDeg, stability.maxPitchAngleDeg)
        val rollDeg = finiteOrZero(if (v.renderPoseInitialized) v.renderRollDeg else v.rollDeg)
            .coerceIn(-stability.maxRollAngleDeg, stability.maxRollAngleDeg)

        Matrix.setIdentityM(out, 0)
        Matrix.translateM(out, 0, pos.x, pos.y, pos.z)
        Matrix.rotateM(out, 0, yawDeg, 0f, 1f, 0f)
        if (pitchDeg != 0f) Matrix.rotateM(out, 0, pitchDeg, 1f, 0f, 0f)
        if (rollDeg != 0f) Matrix.rotateM(out, 0, rollDeg, 0f, 0f, 1f)
    }

    private fun bindSlotTexture(model: GpuGltfModel, materialIndex: Int, allowTexture: Boolean) {
        if (uHasBaseColorMap < 0) return
        if (!allowTexture) {
            GLES30.glUniform1i(uHasBaseColorMap, 0)
            return
        }
        val mat = model.asset.materials.getOrNull(materialIndex)
        val texId = mat?.baseColorTextureIndex?.let { model.textureIds.getOrNull(it) } ?: 0
        if (texId != 0) {
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texId)
            GLES30.glUniform1i(uHasBaseColorMap, 1)
        } else {
            GLES30.glUniform1i(uHasBaseColorMap, 0)
        }
    }

    private fun setMaterial(
        r: Float, g: Float, b: Float,
        metallic: Float, roughness: Float,
        emissive: Float, clearcoat: Float, glassMode: Float
    ) {
        GLES30.glUniform3f(uBaseColor, r, g, b)
        GLES30.glUniform1f(uMetallic, metallic)
        GLES30.glUniform1f(uRoughness, roughness)
        GLES30.glUniform1f(uEmissive, emissive)
        GLES30.glUniform1f(uClearcoat, clearcoat)
        GLES30.glUniform1f(uGlassMode, glassMode)
    }
}
