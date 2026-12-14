package com.example.game.engine

import android.opengl.GLES30
import android.opengl.Matrix
import com.example.game.gltf.GpuGltfModel
import com.example.game.gltf.SkeletalAnimator
import com.example.game.math.Vec3
import com.example.game.npc.NpcAccessoryType
import com.example.game.npc.NpcAppearancePreset
import com.example.game.npc.NpcInstance
import com.example.game.npc.NpcLodLevel
import com.example.game.player.CharacterAppearance
import com.example.game.player.CharacterLoadout
import com.example.game.player.HumanoidPose
import com.example.game.settings.GraphicsConfig
import com.example.game.settings.GraphicsQuality
import com.example.game.settings.QualityTier
import com.example.game.world.MeshType
import com.example.game.world.TextureType

/**
 * Developer diagnostic rendering stages for systematic glTF/skinning verification:
 * - SKINNED_LIT: Production GPU-skinned PBR character (default)
 * - STATIC_LIT: Stage A static unskinned mesh verification (uSkinningMode = 1)
 * - BIND_POSE_LIT: Stage B bind-pose verification (identity skin matrices)
 * - UNLIT_TEXTURED: Pure albedo/UV/face-mask diagnostic verification
 */
enum class CharacterRenderMode {
    SKINNED_LIT,
    STATIC_LIT,
    BIND_POSE_LIT,
    UNLIT_TEXTURED
}

/**
 * Character rendering LOD architecture (Phase 2.4):
 * Controls active player shader fidelity and prepares LOD tiers for future Phase 2.5 NPCs.
 */
enum class CharacterLodTier {
    LOD0_HIGH,
    LOD1_MEDIUM,
    LOD2_LOW
}

class SkinnedPbrUniforms(shader: ShaderProgram) {
    val uModel = shader.uniform("uModel")
    val uViewProj = shader.uniform("uViewProj")
    val uLightSpaceMatrix = shader.uniform("uLightSpaceMatrix")
    val uBoneMatrices = shader.uniform("uBoneMatrices[0]")
    val uSkinningMode = shader.uniform("uSkinningMode")
    val uBaseColorMap = shader.uniform("uBaseColorMap")
    val uNormalMap = shader.uniform("uNormalMap")
    val uShadowMap = shader.uniform("uShadowMap")
    val uHasBaseColorMap = shader.uniform("uHasBaseColorMap")
    val uHasNormalMap = shader.uniform("uHasNormalMap")
    val uUseSkinMask = shader.uniform("uUseSkinMask")
    val uUnlitDiagnostic = shader.uniform("uUnlitDiagnostic")
    val uStudioMode = shader.uniform("uStudioMode")
    val uNormalScale = shader.uniform("uNormalScale")
    val uCustomTint = shader.uniform("uCustomTint")
    val uMetallic = shader.uniform("uMetallic")
    val uRoughness = shader.uniform("uRoughness")
    val uSunDir = shader.uniform("uSunDir")
    val uCameraPos = shader.uniform("uCameraPos")
    val uShadowsEnabled = shader.uniform("uShadowsEnabled")
    val uPcfEnabled = shader.uniform("uPcfEnabled")
    val uEnhancedSpecular = shader.uniform("uEnhancedSpecular")
    val uFogStart = shader.uniform("uFogStart")
    val uFogEnd = shader.uniform("uFogEnd")
    val uOutputLinear = shader.uniform("uOutputLinear")
    val uFaceExprEnabled = shader.uniform("uFaceExprEnabled")
    val uFaceExpr = shader.uniform("uFaceExpr")
    val uFaceExpr2 = shader.uniform("uFaceExpr2")
}

class SkinnedShadowUniforms(shader: ShaderProgram) {
    val uModel = shader.uniform("uModel")
    val uLightSpaceMatrix = shader.uniform("uLightSpaceMatrix")
    val uBoneMatrices = shader.uniform("uBoneMatrices[0]")
    val uSkinningMode = shader.uniform("uSkinningMode")
}

/**
 * Renders the GPU-skinned glTF 2.0 3D humanoid character with live material-based
 * customization (skin tones, 3 sculpted 3D hairstyles, hair/shirt/trouser/shoe colors,
 * and outfit PBR metallic/roughness properties) plus real-time shadow casting & receiving.
 */
class CharacterRenderer {
    private val modelMatrix = FloatArray(16)
    private val fallbackPelvis = FloatArray(16)
    private val fallbackDraw = FloatArray(16)
    private val jointLocalScratch = FloatArray(3)
    private val accMatrix = FloatArray(16)

    var renderMode: CharacterRenderMode = CharacterRenderMode.SKINNED_LIT

    fun drawSkinnedCharacter(
        gpuModel: GpuGltfModel,
        animator: SkeletalAnimator,
        appearance: CharacterAppearance,
        position: Vec3,
        yawDeg: Float,
        viewProjMatrix: FloatArray,
        lightSpaceMatrix: FloatArray,
        sunDir: Vec3,
        camEye: Vec3,
        quality: GraphicsQuality,
        shadowsActive: Boolean,
        shadowDepthTex: Int,
        shader: ShaderProgram,
        u: SkinnedPbrUniforms,
        studioMode: Boolean = false,
        graphicsConfig: GraphicsConfig? = null,
        outputLinear: Boolean = false,
        lodTier: CharacterLodTier = CharacterLodTier.LOD0_HIGH
    ) {
        shader.use()

        if (renderMode == CharacterRenderMode.BIND_POSE_LIT) {
            animator.evaluateBindPose()
        }

        Matrix.setIdentityM(modelMatrix, 0)
        Matrix.translateM(modelMatrix, 0, position.x, position.y, position.z)
        Matrix.rotateM(modelMatrix, 0, yawDeg, 0f, 1f, 0f)

        val jointCount = animator.activeJointCount.coerceIn(1, SkeletalAnimator.MAX_JOINTS)
        GLES30.glUniformMatrix4fv(u.uModel, 1, false, modelMatrix, 0)
        GLES30.glUniformMatrix4fv(u.uViewProj, 1, false, viewProjMatrix, 0)
        GLES30.glUniformMatrix4fv(u.uLightSpaceMatrix, 1, false, lightSpaceMatrix, 0)
        GLES30.glUniformMatrix4fv(u.uBoneMatrices, jointCount, false, animator.skinMatrices, 0)
        GLES30.glUniform1i(u.uSkinningMode, if (renderMode == CharacterRenderMode.STATIC_LIT) 1 else 0)
        GLES30.glUniform1i(u.uUnlitDiagnostic, if (renderMode == CharacterRenderMode.UNLIT_TEXTURED) 1 else 0)
        GLES30.glUniform1i(u.uStudioMode, if (studioMode) 1 else 0)

        val charDetail = graphicsConfig?.characterDetail ?: quality.defaultConfig().characterDetail
        val pcfOn = graphicsConfig?.pcfSoftShadows ?: quality.pcfSoftShadows
        val drawDist = graphicsConfig?.drawDistance ?: quality.drawDistance
        val enhancedSpec = studioMode || (charDetail != QualityTier.LOW && lodTier != CharacterLodTier.LOD2_LOW)

        GLES30.glUniform3f(u.uSunDir, sunDir.x, sunDir.y, sunDir.z)
        GLES30.glUniform3f(u.uCameraPos, camEye.x, camEye.y, camEye.z)
        GLES30.glUniform1i(u.uShadowsEnabled, if (shadowsActive && !studioMode) 1 else 0)
        GLES30.glUniform1i(u.uPcfEnabled, if (pcfOn) 1 else 0)
        GLES30.glUniform1i(u.uEnhancedSpecular, if (enhancedSpec) 1 else 0)
        GLES30.glUniform1f(u.uFogStart, drawDist * 0.48f)
        GLES30.glUniform1f(u.uFogEnd, drawDist * 0.98f)
        if (u.uOutputLinear >= 0) {
            GLES30.glUniform1i(u.uOutputLinear, if (outputLinear) 1 else 0)
        }
        if (u.uFaceExprEnabled >= 0) {
            GLES30.glUniform1i(u.uFaceExprEnabled, 0)
        }
        GLES30.glUniform1i(u.uBaseColorMap, 0)
        GLES30.glUniform1i(u.uNormalMap, 1)
        GLES30.glUniform1i(u.uShadowMap, 2)

        if (shadowsActive && shadowDepthTex != 0) {
            GLES30.glActiveTexture(GLES30.GL_TEXTURE2)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, shadowDepthTex)
        }

        val activeHairSlot = appearance.hairstyle.primitiveSlotName
        val skin = appearance.skinSwatch
        val hair = appearance.hairSwatch
        val shirt = appearance.shirtSwatch
        val trouser = appearance.trouserSwatch
        val shoe = appearance.shoeSwatch
        val outfit = appearance.outfitPreset

        for (prim in gpuModel.primitives) {
            if (prim.slotName.startsWith("hair_") && prim.slotName != activeHairSlot) continue

            val mat = gpuModel.asset.materials.getOrNull(prim.materialIndex)
            val baseTexId = mat?.baseColorTextureIndex?.let { gpuModel.textureIds.getOrNull(it) } ?: 0
            val normTexId = mat?.normalTextureIndex?.let { gpuModel.textureIds.getOrNull(it) } ?: 0

            if (baseTexId != 0) {
                GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, baseTexId)
                GLES30.glUniform1i(u.uHasBaseColorMap, 1)
            } else {
                GLES30.glUniform1i(u.uHasBaseColorMap, 0)
            }

            if (normTexId != 0) {
                GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, normTexId)
                GLES30.glUniform1i(u.uHasNormalMap, 1)
                GLES30.glUniform1f(u.uNormalScale, mat?.normalScale ?: 0.55f)
            } else {
                GLES30.glUniform1i(u.uHasNormalMap, 0)
            }

            when (prim.slotName) {
                "skin_head_neck" -> {
                    GLES30.glUniform1i(u.uUseSkinMask, 1)
                    GLES30.glUniform3f(u.uCustomTint, skin.r, skin.g, skin.b)
                    GLES30.glUniform1f(u.uMetallic, 0.0f)
                    GLES30.glUniform1f(u.uRoughness, 0.58f)
                }
                "skin_hands" -> {
                    GLES30.glUniform1i(u.uUseSkinMask, 0)
                    GLES30.glUniform3f(u.uCustomTint, skin.r, skin.g, skin.b)
                    GLES30.glUniform1f(u.uMetallic, 0.0f)
                    GLES30.glUniform1f(u.uRoughness, 0.62f)
                }
                "clothing_top" -> {
                    GLES30.glUniform1i(u.uUseSkinMask, 0)
                    GLES30.glUniform3f(u.uCustomTint, shirt.r, shirt.g, shirt.b)
                    GLES30.glUniform1f(u.uMetallic, outfit.topMetallic)
                    GLES30.glUniform1f(u.uRoughness, outfit.topRoughness)
                }
                "clothing_bottom" -> {
                    GLES30.glUniform1i(u.uUseSkinMask, 0)
                    GLES30.glUniform3f(u.uCustomTint, trouser.r, trouser.g, trouser.b)
                    GLES30.glUniform1f(u.uMetallic, 0.02f)
                    GLES30.glUniform1f(u.uRoughness, outfit.bottomRoughness)
                }
                "shoes" -> {
                    GLES30.glUniform1i(u.uUseSkinMask, 0)
                    GLES30.glUniform3f(u.uCustomTint, shoe.r, shoe.g, shoe.b)
                    GLES30.glUniform1f(u.uMetallic, 0.05f)
                    GLES30.glUniform1f(u.uRoughness, 0.48f)
                }
                else -> {
                    GLES30.glUniform1i(u.uUseSkinMask, 0)
                    GLES30.glUniform3f(u.uCustomTint, hair.r, hair.g, hair.b)
                    GLES30.glUniform1f(u.uMetallic, 0.04f)
                    GLES30.glUniform1f(u.uRoughness, 0.46f)
                }
            }

            prim.draw()
        }
    }

    fun drawSkinnedShadow(
        gpuModel: GpuGltfModel,
        animator: SkeletalAnimator,
        appearance: CharacterAppearance,
        position: Vec3,
        yawDeg: Float,
        lightSpaceMatrix: FloatArray,
        shader: ShaderProgram,
        u: SkinnedShadowUniforms
    ) {
        shader.use()
        if (renderMode == CharacterRenderMode.BIND_POSE_LIT) {
            animator.evaluateBindPose()
        }

        Matrix.setIdentityM(modelMatrix, 0)
        Matrix.translateM(modelMatrix, 0, position.x, position.y, position.z)
        Matrix.rotateM(modelMatrix, 0, yawDeg, 0f, 1f, 0f)

        val jointCount = animator.activeJointCount.coerceIn(1, SkeletalAnimator.MAX_JOINTS)
        GLES30.glUniformMatrix4fv(u.uModel, 1, false, modelMatrix, 0)
        GLES30.glUniformMatrix4fv(u.uLightSpaceMatrix, 1, false, lightSpaceMatrix, 0)
        GLES30.glUniformMatrix4fv(u.uBoneMatrices, jointCount, false, animator.skinMatrices, 0)
        GLES30.glUniform1i(u.uSkinningMode, if (renderMode == CharacterRenderMode.STATIC_LIT) 1 else 0)

        val activeHairSlot = appearance.hairstyle.primitiveSlotName
        for (prim in gpuModel.primitives) {
            if (prim.slotName.startsWith("hair_") && prim.slotName != activeHairSlot) continue
            prim.draw()
        }
    }

    /**
     * Phase 3.1 GPU-Skinned Pedestrian Renderer:
     * Reuses the EXACT shared GPU Male/Female GLB meshes & embedded textures with per-NPC
     * height/build scaling, hairstyle selection, and PBR outfit/skin/hair material tinting.
     */
    fun drawNpcSkinned(
        gpuModel: GpuGltfModel,
        animator: SkeletalAnimator,
        npc: NpcInstance,
        viewProjMatrix: FloatArray,
        lightSpaceMatrix: FloatArray,
        sunDir: Vec3,
        camEye: Vec3,
        quality: GraphicsQuality,
        shadowsActive: Boolean,
        shadowDepthTex: Int,
        shader: ShaderProgram,
        u: SkinnedPbrUniforms,
        graphicsConfig: GraphicsConfig,
        outputLinear: Boolean
    ): Int {
        val preset = npc.preset
        shader.use()

        Matrix.setIdentityM(modelMatrix, 0)
        Matrix.translateM(modelMatrix, 0, npc.x, npc.y, npc.z)
        Matrix.rotateM(modelMatrix, 0, npc.yawDeg, 0f, 1f, 0f)
        Matrix.scaleM(modelMatrix, 0, preset.buildScaleXZ, preset.heightScale, preset.buildScaleXZ)

        val jointCount = animator.activeJointCount.coerceIn(1, SkeletalAnimator.MAX_JOINTS)
        GLES30.glUniformMatrix4fv(u.uModel, 1, false, modelMatrix, 0)
        GLES30.glUniformMatrix4fv(u.uViewProj, 1, false, viewProjMatrix, 0)
        GLES30.glUniformMatrix4fv(u.uLightSpaceMatrix, 1, false, lightSpaceMatrix, 0)
        GLES30.glUniformMatrix4fv(u.uBoneMatrices, jointCount, false, animator.skinMatrices, 0)
        GLES30.glUniform1i(u.uSkinningMode, 0)
        GLES30.glUniform1i(u.uUnlitDiagnostic, 0)
        GLES30.glUniform1i(u.uStudioMode, 0)

        val isNear = npc.lodLevel == NpcLodLevel.NEAR_HIGH
        val enhancedSpec = isNear && graphicsConfig.characterDetail != QualityTier.LOW
        GLES30.glUniform3f(u.uSunDir, sunDir.x, sunDir.y, sunDir.z)
        GLES30.glUniform3f(u.uCameraPos, camEye.x, camEye.y, camEye.z)
        GLES30.glUniform1i(u.uShadowsEnabled, if (shadowsActive && isNear) 1 else 0)
        GLES30.glUniform1i(u.uPcfEnabled, if (graphicsConfig.pcfSoftShadows && isNear) 1 else 0)
        GLES30.glUniform1i(u.uEnhancedSpecular, if (enhancedSpec) 1 else 0)
        GLES30.glUniform1f(u.uFogStart, graphicsConfig.drawDistance * 0.48f)
        GLES30.glUniform1f(u.uFogEnd, graphicsConfig.drawDistance * 0.98f)
        if (u.uOutputLinear >= 0) {
            GLES30.glUniform1i(u.uOutputLinear, if (outputLinear) 1 else 0)
        }
        GLES30.glUniform1i(u.uBaseColorMap, 0)
        GLES30.glUniform1i(u.uNormalMap, 1)
        GLES30.glUniform1i(u.uShadowMap, 2)

        if (shadowsActive && isNear && shadowDepthTex != 0) {
            GLES30.glActiveTexture(GLES30.GL_TEXTURE2)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, shadowDepthTex)
        }

        val activeHairSlot = preset.hairstyle.primitiveSlotName
        var draws = 0
        for (prim in gpuModel.primitives) {
            if (prim.slotName.startsWith("hair_") && prim.slotName != activeHairSlot) continue

            val mat = gpuModel.asset.materials.getOrNull(prim.materialIndex)
            val baseTexId = mat?.baseColorTextureIndex?.let { gpuModel.textureIds.getOrNull(it) } ?: 0
            val normTexId = if (isNear) mat?.normalTextureIndex?.let { gpuModel.textureIds.getOrNull(it) } ?: 0 else 0

            if (baseTexId != 0) {
                GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, baseTexId)
                GLES30.glUniform1i(u.uHasBaseColorMap, 1)
            } else {
                GLES30.glUniform1i(u.uHasBaseColorMap, 0)
            }

            if (normTexId != 0) {
                GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, normTexId)
                GLES30.glUniform1i(u.uHasNormalMap, 1)
                GLES30.glUniform1f(u.uNormalScale, mat?.normalScale ?: 0.55f)
            } else {
                GLES30.glUniform1i(u.uHasNormalMap, 0)
            }

            when (prim.slotName) {
                "skin_head_neck" -> {
                    GLES30.glUniform1i(u.uUseSkinMask, 1)
                    if (u.uFaceExprEnabled >= 0) {
                        val faceActive = isNear || npc.isInteractingWithPlayer
                        GLES30.glUniform1i(u.uFaceExprEnabled, if (faceActive) 1 else 0)
                        if (faceActive) {
                            val es = npc.emotionState
                            if (u.uFaceExpr >= 0) {
                                GLES30.glUniform4f(
                                    u.uFaceExpr,
                                    es.blinkAmount,
                                    es.smileCurve,
                                    es.browHeight,
                                    es.browFurrow
                                )
                            }
                            if (u.uFaceExpr2 >= 0) {
                                GLES30.glUniform4f(
                                    u.uFaceExpr2,
                                    es.eyeWiden,
                                    es.mouthOpen,
                                    es.eyeGazeU,
                                    es.eyeGazeV
                                )
                            }
                        }
                    }
                    GLES30.glUniform3f(u.uCustomTint, preset.skinRgb[0], preset.skinRgb[1], preset.skinRgb[2])
                    GLES30.glUniform1f(u.uMetallic, 0.0f)
                    GLES30.glUniform1f(u.uRoughness, 0.58f)
                }
                "skin_hands" -> {
                    GLES30.glUniform1i(u.uUseSkinMask, 0)
                    if (u.uFaceExprEnabled >= 0) GLES30.glUniform1i(u.uFaceExprEnabled, 0)
                    GLES30.glUniform3f(u.uCustomTint, preset.skinRgb[0], preset.skinRgb[1], preset.skinRgb[2])
                    GLES30.glUniform1f(u.uMetallic, 0.0f)
                    GLES30.glUniform1f(u.uRoughness, 0.62f)
                }
                "clothing_top" -> {
                    GLES30.glUniform1i(u.uUseSkinMask, 0)
                    if (u.uFaceExprEnabled >= 0) GLES30.glUniform1i(u.uFaceExprEnabled, 0)
                    GLES30.glUniform3f(u.uCustomTint, preset.shirtRgb[0], preset.shirtRgb[1], preset.shirtRgb[2])
                    GLES30.glUniform1f(u.uMetallic, 0.05f)
                    GLES30.glUniform1f(u.uRoughness, 0.66f)
                }
                "clothing_bottom" -> {
                    GLES30.glUniform1i(u.uUseSkinMask, 0)
                    if (u.uFaceExprEnabled >= 0) GLES30.glUniform1i(u.uFaceExprEnabled, 0)
                    GLES30.glUniform3f(u.uCustomTint, preset.trouserRgb[0], preset.trouserRgb[1], preset.trouserRgb[2])
                    GLES30.glUniform1f(u.uMetallic, 0.02f)
                    GLES30.glUniform1f(u.uRoughness, 0.78f)
                }
                "shoes" -> {
                    GLES30.glUniform1i(u.uUseSkinMask, 0)
                    if (u.uFaceExprEnabled >= 0) GLES30.glUniform1i(u.uFaceExprEnabled, 0)
                    GLES30.glUniform3f(u.uCustomTint, preset.shoeRgb[0], preset.shoeRgb[1], preset.shoeRgb[2])
                    GLES30.glUniform1f(u.uMetallic, 0.06f)
                    GLES30.glUniform1f(u.uRoughness, 0.50f)
                }
                else -> {
                    GLES30.glUniform1i(u.uUseSkinMask, 0)
                    if (u.uFaceExprEnabled >= 0) GLES30.glUniform1i(u.uFaceExprEnabled, 0)
                    GLES30.glUniform3f(u.uCustomTint, preset.hairRgb[0], preset.hairRgb[1], preset.hairRgb[2])
                    GLES30.glUniform1f(u.uMetallic, 0.04f)
                    GLES30.glUniform1f(u.uRoughness, 0.46f)
                }
            }

            prim.draw()
            draws++
        }
        return draws
    }

    /**
     * Phase 3.2 GPU-Skinned Autonomous Traffic Driver Renderer:
     * Draws visible seated/entering/exiting NPC drivers inside NEAR/MEDIUM autonomous vehicles
     * reusing the exact shared Male/Female GPU GLB meshes with zero extra mesh allocations.
     */
    fun drawTrafficDriverSkinned(
        gpuModel: GpuGltfModel,
        animator: SkeletalAnimator,
        preset: com.example.game.npc.NpcAppearancePreset,
        worldPos: Vec3,
        yawDeg: Float,
        isNear: Boolean,
        viewProjMatrix: FloatArray,
        lightSpaceMatrix: FloatArray,
        sunDir: Vec3,
        camEye: Vec3,
        shadowsActive: Boolean,
        shadowDepthTex: Int,
        shader: ShaderProgram,
        u: SkinnedPbrUniforms,
        graphicsConfig: GraphicsConfig,
        outputLinear: Boolean
    ): Int {
        shader.use()

        Matrix.setIdentityM(modelMatrix, 0)
        Matrix.translateM(modelMatrix, 0, worldPos.x, worldPos.y, worldPos.z)
        Matrix.rotateM(modelMatrix, 0, yawDeg, 0f, 1f, 0f)
        Matrix.scaleM(modelMatrix, 0, preset.buildScaleXZ * 0.96f, preset.heightScale * 0.96f, preset.buildScaleXZ * 0.96f)

        val jointCount = animator.activeJointCount.coerceIn(1, SkeletalAnimator.MAX_JOINTS)
        GLES30.glUniformMatrix4fv(u.uModel, 1, false, modelMatrix, 0)
        GLES30.glUniformMatrix4fv(u.uViewProj, 1, false, viewProjMatrix, 0)
        GLES30.glUniformMatrix4fv(u.uLightSpaceMatrix, 1, false, lightSpaceMatrix, 0)
        GLES30.glUniformMatrix4fv(u.uBoneMatrices, jointCount, false, animator.skinMatrices, 0)
        GLES30.glUniform1i(u.uSkinningMode, 0)
        GLES30.glUniform1i(u.uUnlitDiagnostic, 0)
        GLES30.glUniform1i(u.uStudioMode, 0)

        GLES30.glUniform3f(u.uSunDir, sunDir.x, sunDir.y, sunDir.z)
        GLES30.glUniform3f(u.uCameraPos, camEye.x, camEye.y, camEye.z)
        GLES30.glUniform1i(u.uShadowsEnabled, if (shadowsActive && isNear) 1 else 0)
        GLES30.glUniform1i(u.uPcfEnabled, 0)
        GLES30.glUniform1i(u.uEnhancedSpecular, 0)
        GLES30.glUniform1f(u.uFogStart, graphicsConfig.drawDistance * 0.48f)
        GLES30.glUniform1f(u.uFogEnd, graphicsConfig.drawDistance * 0.98f)
        if (u.uOutputLinear >= 0) {
            GLES30.glUniform1i(u.uOutputLinear, if (outputLinear) 1 else 0)
        }
        if (u.uFaceExprEnabled >= 0) {
            GLES30.glUniform1i(u.uFaceExprEnabled, 0)
        }
        GLES30.glUniform1i(u.uBaseColorMap, 0)
        GLES30.glUniform1i(u.uNormalMap, 1)
        GLES30.glUniform1i(u.uShadowMap, 2)
        if (shadowsActive && isNear && shadowDepthTex != 0) {
            GLES30.glActiveTexture(GLES30.GL_TEXTURE2)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, shadowDepthTex)
        }

        val activeHairSlot = preset.hairstyle.primitiveSlotName
        var draws = 0
        for (prim in gpuModel.primitives) {
            if (prim.slotName.startsWith("hair_") && prim.slotName != activeHairSlot) continue
            val mat = gpuModel.asset.materials.getOrNull(prim.materialIndex)
            val baseTexId = mat?.baseColorTextureIndex?.let { gpuModel.textureIds.getOrNull(it) } ?: 0
            if (baseTexId != 0) {
                GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, baseTexId)
                GLES30.glUniform1i(u.uHasBaseColorMap, 1)
            } else {
                GLES30.glUniform1i(u.uHasBaseColorMap, 0)
            }
            GLES30.glUniform1i(u.uHasNormalMap, 0)

            when (prim.slotName) {
                "skin_head_neck" -> {
                    GLES30.glUniform1i(u.uUseSkinMask, 1)
                    GLES30.glUniform3f(u.uCustomTint, preset.skinRgb[0], preset.skinRgb[1], preset.skinRgb[2])
                    GLES30.glUniform1f(u.uMetallic, 0.0f)
                    GLES30.glUniform1f(u.uRoughness, 0.60f)
                }
                "skin_hands" -> {
                    GLES30.glUniform1i(u.uUseSkinMask, 0)
                    GLES30.glUniform3f(u.uCustomTint, preset.skinRgb[0], preset.skinRgb[1], preset.skinRgb[2])
                    GLES30.glUniform1f(u.uMetallic, 0.0f)
                    GLES30.glUniform1f(u.uRoughness, 0.62f)
                }
                "clothing_top" -> {
                    GLES30.glUniform1i(u.uUseSkinMask, 0)
                    GLES30.glUniform3f(u.uCustomTint, preset.shirtRgb[0], preset.shirtRgb[1], preset.shirtRgb[2])
                    GLES30.glUniform1f(u.uMetallic, 0.04f)
                    GLES30.glUniform1f(u.uRoughness, 0.68f)
                }
                "clothing_bottom" -> {
                    GLES30.glUniform1i(u.uUseSkinMask, 0)
                    GLES30.glUniform3f(u.uCustomTint, preset.trouserRgb[0], preset.trouserRgb[1], preset.trouserRgb[2])
                    GLES30.glUniform1f(u.uMetallic, 0.02f)
                    GLES30.glUniform1f(u.uRoughness, 0.78f)
                }
                "shoes" -> {
                    GLES30.glUniform1i(u.uUseSkinMask, 0)
                    GLES30.glUniform3f(u.uCustomTint, preset.shoeRgb[0], preset.shoeRgb[1], preset.shoeRgb[2])
                    GLES30.glUniform1f(u.uMetallic, 0.05f)
                    GLES30.glUniform1f(u.uRoughness, 0.52f)
                }
                else -> {
                    GLES30.glUniform1i(u.uUseSkinMask, 0)
                    GLES30.glUniform3f(u.uCustomTint, preset.hairRgb[0], preset.hairRgb[1], preset.hairRgb[2])
                    GLES30.glUniform1f(u.uMetallic, 0.04f)
                    GLES30.glUniform1f(u.uRoughness, 0.46f)
                }
            }
            prim.draw()
            draws++
        }
        return draws
    }

    fun drawNpcShadow(
        gpuModel: GpuGltfModel,
        animator: SkeletalAnimator,
        npc: NpcInstance,
        lightSpaceMatrix: FloatArray,
        shader: ShaderProgram,
        u: SkinnedShadowUniforms
    ): Int {
        val preset = npc.preset
        shader.use()

        Matrix.setIdentityM(modelMatrix, 0)
        Matrix.translateM(modelMatrix, 0, npc.x, npc.y, npc.z)
        Matrix.rotateM(modelMatrix, 0, npc.yawDeg, 0f, 1f, 0f)
        Matrix.scaleM(modelMatrix, 0, preset.buildScaleXZ, preset.heightScale, preset.buildScaleXZ)

        val jointCount = animator.activeJointCount.coerceIn(1, SkeletalAnimator.MAX_JOINTS)
        GLES30.glUniformMatrix4fv(u.uModel, 1, false, modelMatrix, 0)
        GLES30.glUniformMatrix4fv(u.uLightSpaceMatrix, 1, false, lightSpaceMatrix, 0)
        GLES30.glUniformMatrix4fv(u.uBoneMatrices, jointCount, false, animator.skinMatrices, 0)
        GLES30.glUniform1i(u.uSkinningMode, 0)

        val activeHairSlot = preset.hairstyle.primitiveSlotName
        var draws = 0
        for (prim in gpuModel.primitives) {
            if (prim.slotName.startsWith("hair_") && prim.slotName != activeHairSlot) continue
            prim.draw()
            draws++
        }
        return draws
    }

    /**
     * Renders lightweight shared-mesh visual accessories (hardhat, cap, backpack, briefcase, phone,
     * sunglasses) for NEAR_HIGH pedestrians using the active worldShader to maximize archetype diversity.
     */
    fun drawNpcAccessory(
        npc: NpcInstance,
        animator: SkeletalAnimator?,
        assets: AssetManager,
        uModel: Int,
        uColorTint: Int
    ): Int {
        val acc = npc.preset.accessory
        if (acc == NpcAccessoryType.NONE) return 0

        val boxMesh = assets.getMesh(MeshType.BOX)
        val cylMesh = assets.getMesh(MeshType.CYLINDER)
        val preset = npc.preset

        Matrix.setIdentityM(modelMatrix, 0)
        Matrix.translateM(modelMatrix, 0, npc.x, npc.y, npc.z)
        Matrix.rotateM(modelMatrix, 0, npc.yawDeg, 0f, 1f, 0f)
        Matrix.scaleM(modelMatrix, 0, preset.buildScaleXZ, preset.heightScale, preset.buildScaleXZ)

        var draws = 0
        when (acc) {
            NpcAccessoryType.HARDHAT, NpcAccessoryType.CAP -> {
                val hasHead = animator?.getHeadLocalPosition(jointLocalScratch) == true
                val hx = if (hasHead) jointLocalScratch[0] else 0f
                val hy = if (hasHead) jointLocalScratch[1] + 0.14f else 1.68f
                val hz = if (hasHead) jointLocalScratch[2] else 0f
                System.arraycopy(modelMatrix, 0, accMatrix, 0, 16)
                Matrix.translateM(accMatrix, 0, hx, hy, hz)
                Matrix.scaleM(accMatrix, 0, 0.23f, 0.11f, 0.25f)
                GLES30.glUniformMatrix4fv(uModel, 1, false, accMatrix, 0)
                if (acc == NpcAccessoryType.HARDHAT) {
                    GLES30.glUniform3f(uColorTint, 0.96f, 0.76f, 0.10f)
                } else {
                    GLES30.glUniform3f(uColorTint, 0.18f, 0.24f, 0.36f)
                }
                cylMesh.draw()
                draws++
            }
            NpcAccessoryType.BACKPACK -> {
                val hasChest = animator?.getChestLocalPosition(jointLocalScratch) == true
                val cx = if (hasChest) jointLocalScratch[0] else 0f
                val cy = if (hasChest) jointLocalScratch[1] - 0.04f else 1.22f
                val cz = if (hasChest) jointLocalScratch[2] - 0.17f else -0.17f
                System.arraycopy(modelMatrix, 0, accMatrix, 0, 16)
                Matrix.translateM(accMatrix, 0, cx, cy, cz)
                Matrix.scaleM(accMatrix, 0, 0.28f, 0.36f, 0.14f)
                GLES30.glUniformMatrix4fv(uModel, 1, false, accMatrix, 0)
                GLES30.glUniform3f(uColorTint, 0.22f, 0.26f, 0.31f)
                boxMesh.draw()
                draws++
            }
            NpcAccessoryType.BRIEFCASE -> {
                val hasHand = animator?.getRightHandLocalPosition(jointLocalScratch) == true
                val rx = if (hasHand) jointLocalScratch[0] - 0.04f else -0.27f
                val ry = if (hasHand) jointLocalScratch[1] - 0.16f else 0.68f
                val rz = if (hasHand) jointLocalScratch[2] else 0.02f
                System.arraycopy(modelMatrix, 0, accMatrix, 0, 16)
                Matrix.translateM(accMatrix, 0, rx, ry, rz)
                Matrix.scaleM(accMatrix, 0, 0.09f, 0.28f, 0.38f)
                GLES30.glUniformMatrix4fv(uModel, 1, false, accMatrix, 0)
                GLES30.glUniform3f(uColorTint, 0.17f, 0.13f, 0.11f)
                boxMesh.draw()
                draws++
            }
            NpcAccessoryType.PHONE -> {
                val hasHand = animator?.getRightHandLocalPosition(jointLocalScratch) == true
                val rx = if (hasHand) jointLocalScratch[0] else -0.22f
                val ry = if (hasHand) jointLocalScratch[1] else 0.92f
                val rz = if (hasHand) jointLocalScratch[2] + 0.04f else 0.08f
                System.arraycopy(modelMatrix, 0, accMatrix, 0, 16)
                Matrix.translateM(accMatrix, 0, rx, ry, rz)
                Matrix.scaleM(accMatrix, 0, 0.07f, 0.13f, 0.02f)
                GLES30.glUniformMatrix4fv(uModel, 1, false, accMatrix, 0)
                GLES30.glUniform3f(uColorTint, 0.12f, 0.16f, 0.24f)
                boxMesh.draw()
                draws++
            }
            NpcAccessoryType.SUNGLASSES -> {
                val hasHead = animator?.getHeadLocalPosition(jointLocalScratch) == true
                val hx = if (hasHead) jointLocalScratch[0] else 0f
                val hy = if (hasHead) jointLocalScratch[1] + 0.03f else 1.58f
                val hz = if (hasHead) jointLocalScratch[2] + 0.10f else 0.10f
                System.arraycopy(modelMatrix, 0, accMatrix, 0, 16)
                Matrix.translateM(accMatrix, 0, hx, hy, hz)
                Matrix.scaleM(accMatrix, 0, 0.16f, 0.045f, 0.035f)
                GLES30.glUniformMatrix4fv(uModel, 1, false, accMatrix, 0)
                GLES30.glUniform3f(uColorTint, 0.07f, 0.08f, 0.10f)
                boxMesh.draw()
                draws++
            }
            NpcAccessoryType.SAFETY_VEST, NpcAccessoryType.MEDICAL_BADGE -> {
                val hasChest = animator?.getChestLocalPosition(jointLocalScratch) == true
                val cx = if (hasChest) jointLocalScratch[0] else 0f
                val cy = if (hasChest) jointLocalScratch[1] else 1.24f
                val cz = if (hasChest) jointLocalScratch[2] + 0.11f else 0.11f
                System.arraycopy(modelMatrix, 0, accMatrix, 0, 16)
                Matrix.translateM(accMatrix, 0, cx, cy, cz)
                if (acc == NpcAccessoryType.SAFETY_VEST) {
                    Matrix.scaleM(accMatrix, 0, 0.34f, 0.07f, 0.24f)
                    GLES30.glUniformMatrix4fv(uModel, 1, false, accMatrix, 0)
                    GLES30.glUniform3f(uColorTint, 0.92f, 0.96f, 0.32f)
                } else {
                    Matrix.scaleM(accMatrix, 0, 0.07f, 0.09f, 0.02f)
                    GLES30.glUniformMatrix4fv(uModel, 1, false, accMatrix, 0)
                    GLES30.glUniform3f(uColorTint, 0.20f, 0.72f, 0.92f)
                }
                boxMesh.draw()
                draws++
            }
            NpcAccessoryType.NONE -> {}
        }
        return draws
    }

    /**
     * Ultra-lightweight FAR_LOW LOD pedestrian silhouette (3 cheap primitives) rendered beyond ~60m
     * with zero bone palette uploads, keeping distant city streets visibly alive at negligible GPU cost.
     */
    fun drawNpcFarProxy(
        npc: NpcInstance,
        assets: AssetManager,
        uModel: Int,
        uColorTint: Int
    ): Int {
        val preset = npc.preset
        val boxMesh = assets.getMesh(MeshType.BOX)
        val cylMesh = assets.getMesh(MeshType.CYLINDER)

        Matrix.setIdentityM(modelMatrix, 0)
        Matrix.translateM(modelMatrix, 0, npc.x, npc.y, npc.z)
        Matrix.rotateM(modelMatrix, 0, npc.yawDeg, 0f, 1f, 0f)
        Matrix.scaleM(modelMatrix, 0, preset.buildScaleXZ, preset.heightScale, preset.buildScaleXZ)

        // Lower body (trousers)
        System.arraycopy(modelMatrix, 0, accMatrix, 0, 16)
        Matrix.translateM(accMatrix, 0, 0f, 0.45f, 0f)
        Matrix.scaleM(accMatrix, 0, 0.28f, 0.90f, 0.20f)
        GLES30.glUniformMatrix4fv(uModel, 1, false, accMatrix, 0)
        GLES30.glUniform3f(uColorTint, preset.trouserRgb[0], preset.trouserRgb[1], preset.trouserRgb[2])
        boxMesh.draw()

        // Upper body (shirt/jacket)
        System.arraycopy(modelMatrix, 0, accMatrix, 0, 16)
        Matrix.translateM(accMatrix, 0, 0f, 1.18f, 0f)
        Matrix.scaleM(accMatrix, 0, 0.36f, 0.56f, 0.22f)
        GLES30.glUniformMatrix4fv(uModel, 1, false, accMatrix, 0)
        GLES30.glUniform3f(uColorTint, preset.shirtRgb[0], preset.shirtRgb[1], preset.shirtRgb[2])
        boxMesh.draw()

        // Head
        System.arraycopy(modelMatrix, 0, accMatrix, 0, 16)
        Matrix.translateM(accMatrix, 0, 0f, 1.60f, 0f)
        Matrix.scaleM(accMatrix, 0, 0.19f, 0.22f, 0.20f)
        GLES30.glUniformMatrix4fv(uModel, 1, false, accMatrix, 0)
        GLES30.glUniform3f(uColorTint, preset.skinRgb[0], preset.skinRgb[1], preset.skinRgb[2])
        cylMesh.draw()

        return 3
    }

    /**
     * Explicit Diagnostic Fallback ONLY: used only if bundled glTF .glb asset is missing or corrupted.
     */
    fun drawDiagnosticFallbackBlockCharacter(
        position: Vec3,
        yawDeg: Float,
        pose: HumanoidPose,
        loadout: CharacterLoadout,
        assets: AssetManager,
        shader: ShaderProgram,
        uModel: Int,
        uColorTint: Int,
        uUvScale: Int,
        uEmissive: Int
    ) {
        val boxMesh = assets.getMesh(MeshType.BOX)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, assets.getTexture(TextureType.SOLID_WHITE))
        GLES30.glUniform2f(uUvScale, 1f, 1f)
        GLES30.glUniform1f(uEmissive, 0f)

        Matrix.setIdentityM(fallbackPelvis, 0)
        Matrix.translateM(fallbackPelvis, 0, position.x, position.y + pose.pelvisHeight, position.z)
        Matrix.rotateM(fallbackPelvis, 0, yawDeg, 0f, 1f, 0f)

        System.arraycopy(fallbackPelvis, 0, fallbackDraw, 0, 16)
        Matrix.translateM(fallbackDraw, 0, 0f, 0.25f, 0f)
        Matrix.scaleM(fallbackDraw, 0, 0.36f, 0.85f, 0.22f)
        GLES30.glUniformMatrix4fv(uModel, 1, false, fallbackDraw, 0)
        GLES30.glUniform3f(uColorTint, loadout.jacketColor.first, loadout.jacketColor.second, loadout.jacketColor.third)
        boxMesh.draw()
    }
}
