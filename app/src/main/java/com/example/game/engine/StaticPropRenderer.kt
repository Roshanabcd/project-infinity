package com.example.game.engine

import android.opengl.GLES30
import android.opengl.Matrix
import com.example.game.gltf.GltfGpuCache
import com.example.game.gltf.GpuGltfModel
import com.example.game.math.Frustum
import com.example.game.math.Vec3
import com.example.game.settings.GraphicsConfig
import com.example.game.settings.QualityTier
import com.example.game.world.EnvironmentPropAssetManager
import com.example.game.world.StaticEnvironmentPropId
import java.util.EnumMap

data class StaticPropRenderStats(
    val drawCalls: Int = 0,
    val triangles: Int = 0
)

/**
 * Lightweight OpenGL ES 3.0 renderer for bundled static 3D environment GLB models
 * (Phase 3.3.4-O1).
 *
 * Reuses the existing [GltfGpuCache], [ShaderProgram.VEHICLE_VERTEX]/[ShaderProgram.VEHICLE_FRAGMENT]
 * PBR shader, and [ShaderProgram.SHADOW_VERTEX]/[ShaderProgram.SHADOW_FRAGMENT] shadow pass so
 * zero new shaders or engine replacements are required.
 */
class StaticPropRenderer {
    private val gpuModels = EnumMap<StaticEnvironmentPropId, GpuGltfModel>(StaticEnvironmentPropId::class.java)

    // Uniform locations on the shared PBR object shader (vehicleShader)
    private var uModel = -1; private var uViewProj = -1; private var uLightSpace = -1
    private var uBaseColor = -1; private var uMetallic = -1; private var uRoughness = -1
    private var uEmissive = -1; private var uClearcoat = -1; private var uGlassMode = -1
    private var uSunDir = -1; private var uCameraPos = -1
    private var uShadowsOn = -1; private var uPcfOn = -1
    private var uFogStart = -1; private var uFogEnd = -1; private var uShadowMap = -1
    private var uBaseColorMap = -1; private var uHasBaseColorMap = -1
    private var uReflectionQuality = -1; private var uOutputLinear = -1

    // Uniform locations on shadowShader
    private var shModel = -1; private var shLightSpace = -1

    // Zero-allocation scratch matrix
    private val modelMat = FloatArray(16)

    fun bindUniforms(pbrObjectShader: ShaderProgram, shadowShader: ShaderProgram) {
        uModel = pbrObjectShader.uniform("uModel")
        uViewProj = pbrObjectShader.uniform("uViewProj")
        uLightSpace = pbrObjectShader.uniform("uLightSpaceMatrix")
        uBaseColor = pbrObjectShader.uniform("uBaseColor")
        uMetallic = pbrObjectShader.uniform("uMetallic")
        uRoughness = pbrObjectShader.uniform("uRoughness")
        uEmissive = pbrObjectShader.uniform("uEmissive")
        uClearcoat = pbrObjectShader.uniform("uClearcoat")
        uGlassMode = pbrObjectShader.uniform("uGlassMode")
        uSunDir = pbrObjectShader.uniform("uSunDir")
        uCameraPos = pbrObjectShader.uniform("uCameraPos")
        uShadowsOn = pbrObjectShader.uniform("uShadowsEnabled")
        uPcfOn = pbrObjectShader.uniform("uPcfEnabled")
        uFogStart = pbrObjectShader.uniform("uFogStart")
        uFogEnd = pbrObjectShader.uniform("uFogEnd")
        uShadowMap = pbrObjectShader.uniform("uShadowMap")
        uBaseColorMap = pbrObjectShader.uniform("uBaseColorMap")
        uHasBaseColorMap = pbrObjectShader.uniform("uHasBaseColorMap")
        uReflectionQuality = pbrObjectShader.uniform("uReflectionQuality")
        uOutputLinear = pbrObjectShader.uniform("uOutputLinear")

        shModel = shadowShader.uniform("uModel")
        shLightSpace = shadowShader.uniform("uLightSpaceMatrix")

        gpuModels.clear()
    }

    private fun getOrUpload(
        propId: StaticEnvironmentPropId,
        assetManager: EnvironmentPropAssetManager,
        gpuCache: GltfGpuCache
    ): GpuGltfModel? {
        gpuModels[propId]?.let { return it }
        val asset = assetManager.getOrLoad(propId) ?: return null
        val uploaded = gpuCache.getOrUpload(asset)
        gpuModels[propId] = uploaded
        return uploaded
    }

    fun renderStaticPropShadows(
        assetManager: EnvironmentPropAssetManager,
        focusPos: Vec3,
        shadowRadius: Float,
        lightSpaceMatrix: FloatArray,
        shadowShader: ShaderProgram,
        gpuCache: GltfGpuCache
    ): StaticPropRenderStats {
        val placements = assetManager.placements
        if (placements.isEmpty()) return StaticPropRenderStats()

        var draws = 0
        var tris = 0
        val maxDistSq = (shadowRadius + 8f) * (shadowRadius + 8f)

        shadowShader.use()
        GLES30.glUniformMatrix4fv(shLightSpace, 1, false, lightSpaceMatrix, 0)

        for (i in placements.indices) {
            val p = placements[i]
            if (!p.castShadow) continue
            val dx = p.position.x - focusPos.x
            val dz = p.position.z - focusPos.z
            if (dx * dx + dz * dz > maxDistSq) continue

            val model = getOrUpload(p.propId, assetManager, gpuCache) ?: continue
            composeModelMatrix(p.position, p.yawDeg, p.scale)
            GLES30.glUniformMatrix4fv(shModel, 1, false, modelMat, 0)

            val proxy = model.primitives.firstOrNull { it.slotName == "lod1_proxy" }
            if (proxy != null) {
                proxy.draw()
                draws++
                tris += proxy.indexCount / 3
            } else {
                for (prim in model.primitives) {
                    prim.draw()
                    draws++
                    tris += prim.indexCount / 3
                }
            }
        }
        return StaticPropRenderStats(draws, tris)
    }

    fun renderStaticProps(
        assetManager: EnvironmentPropAssetManager,
        camEye: Vec3,
        frustum: Frustum,
        viewProjMatrix: FloatArray,
        lightSpaceMatrix: FloatArray,
        sunDir: Vec3,
        gfx: GraphicsConfig,
        shadowsActive: Boolean,
        shadowDepthTex: Int,
        pbrObjectShader: ShaderProgram,
        gpuCache: GltfGpuCache,
        outputLinear: Boolean,
        lodDistanceMultiplier: Float
    ): StaticPropRenderStats {
        val placements = assetManager.placements
        if (placements.isEmpty()) return StaticPropRenderStats()

        val maxDrawDistSq = (gfx.drawDistance + 16f) * (gfx.drawDistance + 16f)
        val useEmbeddedTextures = gfx.textureQuality != QualityTier.LOW
        var draws = 0
        var tris = 0
        var shaderBound = false

        for (i in placements.indices) {
            val placement = placements[i]
            val dx = placement.position.x - camEye.x
            val dz = placement.position.z - camEye.z
            val distSq = dx * dx + dz * dz
            if (distSq > maxDrawDistSq) continue
            if (!frustum.intersectsAABB(placement.bounds)) continue

            val model = getOrUpload(placement.propId, assetManager, gpuCache) ?: continue

            if (!shaderBound) {
                shaderBound = true
                pbrObjectShader.use()
                GLES30.glUniformMatrix4fv(uViewProj, 1, false, viewProjMatrix, 0)
                GLES30.glUniformMatrix4fv(uLightSpace, 1, false, lightSpaceMatrix, 0)
                GLES30.glUniform3f(uSunDir, sunDir.x, sunDir.y, sunDir.z)
                GLES30.glUniform3f(uCameraPos, camEye.x, camEye.y, camEye.z)
                GLES30.glUniform1i(uShadowsOn, if (shadowsActive) 1 else 0)
                GLES30.glUniform1i(uPcfOn, if (gfx.pcfSoftShadows) 1 else 0)
                GLES30.glUniform1f(uFogStart, gfx.drawDistance * 0.45f)
                GLES30.glUniform1f(uFogEnd, gfx.drawDistance * 1.02f)
                GLES30.glUniform1i(uShadowMap, 1)
                if (uBaseColorMap >= 0) GLES30.glUniform1i(uBaseColorMap, 0)
                if (uReflectionQuality >= 0) GLES30.glUniform1i(uReflectionQuality, gfx.reflectionQuality.ordinal)
                if (uOutputLinear >= 0) GLES30.glUniform1i(uOutputLinear, if (outputLinear) 1 else 0)
                if (shadowsActive) {
                    GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
                    GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, shadowDepthTex)
                }
            }

            composeModelMatrix(placement.position, placement.yawDeg, placement.scale)
            GLES30.glUniformMatrix4fv(uModel, 1, false, modelMat, 0)

            val lod0Cutoff = placement.propId.lod0DistanceMeters * lodDistanceMultiplier.coerceIn(0.6f, 1.15f)
            val useLod1 = distSq > lod0Cutoff * lod0Cutoff

            if (useLod1) {
                val proxy = model.primitives.firstOrNull { it.slotName == "lod1_proxy" }
                if (proxy != null) {
                    applyMaterial(model, proxy.materialIndex, allowTexture = false)
                    proxy.draw()
                    draws++
                    tris += proxy.indexCount / 3
                    continue
                }
            }

            for (prim in model.primitives) {
                if (prim.slotName == "lod1_proxy") continue
                applyMaterial(model, prim.materialIndex, allowTexture = useEmbeddedTextures)
                prim.draw()
                draws++
                tris += prim.indexCount / 3
            }
        }

        return StaticPropRenderStats(draws, tris)
    }

    private fun composeModelMatrix(pos: Vec3, yawDeg: Float, scale: Float) {
        Matrix.setIdentityM(modelMat, 0)
        Matrix.translateM(modelMat, 0, pos.x, pos.y, pos.z)
        if (yawDeg != 0f) {
            Matrix.rotateM(modelMat, 0, yawDeg, 0f, 1f, 0f)
        }
        if (scale != 1f) {
            Matrix.scaleM(modelMat, 0, scale, scale, scale)
        }
    }

    private fun applyMaterial(model: GpuGltfModel, materialIndex: Int, allowTexture: Boolean) {
        val mat = model.asset.materials.getOrNull(materialIndex)
        val texIdx = if (allowTexture) mat?.baseColorTextureIndex else null
        val glTex = if (texIdx != null && texIdx in model.textureIds.indices) model.textureIds[texIdx] else 0

        if (uHasBaseColorMap >= 0) {
            if (glTex != 0) {
                GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, glTex)
                GLES30.glUniform1i(uHasBaseColorMap, 1)
            } else {
                GLES30.glUniform1i(uHasBaseColorMap, 0)
            }
        }

        val bcf = mat?.baseColorFactor ?: DEFAULT_BASE_COLOR
        val emf = mat?.emissiveFactor ?: DEFAULT_EMISSIVE
        val emissiveStrength = maxOf(emf[0], emf[1], emf[2]).coerceIn(0f, 1f)
        val roughness = (mat?.roughnessFactor ?: 0.72f).coerceIn(0.05f, 0.98f)
        val metallic = (mat?.metallicFactor ?: 0.04f).coerceIn(0f, 1f)
        val clearcoat = if (roughness < 0.25f) 0.55f else 0.08f

        GLES30.glUniform3f(uBaseColor, bcf[0], bcf[1], bcf[2])
        GLES30.glUniform1f(uMetallic, metallic)
        GLES30.glUniform1f(uRoughness, roughness)
        GLES30.glUniform1f(uEmissive, emissiveStrength)
        GLES30.glUniform1f(uClearcoat, clearcoat)
        GLES30.glUniform1f(uGlassMode, 0f)
    }

    companion object {
        private val DEFAULT_BASE_COLOR = floatArrayOf(0.86f, 0.84f, 0.80f, 1f)
        private val DEFAULT_EMISSIVE = floatArrayOf(0f, 0f, 0f)
    }
}
