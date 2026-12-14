package com.example.game

import com.example.game.camera.CameraManager
import com.example.game.core.GameManager
import com.example.game.core.GameScreen
import com.example.game.gltf.GltfLoadResult
import com.example.game.gltf.GltfLoader
import com.example.game.gltf.SkeletalAnimator
import com.example.game.input.InputManager
import com.example.game.math.Vec3
import com.example.game.physics.PhysicsSystem
import com.example.game.player.AnimationState
import com.example.game.player.BodyPreset
import com.example.game.player.CharacterAppearance
import com.example.game.player.CustomizationManager
import com.example.game.player.HairstylePreset
import com.example.game.player.OutfitPreset
import com.example.game.save.SaveLoadResult
import com.example.game.settings.CameraShoulderOffset
import com.example.game.engine.CharacterRenderMode
import com.example.game.settings.GameSettings
import com.example.game.world.WorldManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Automated Phase 2.1 JVM verification suite covering:
 * - glTF 2.0 / GLB parsing & validation for both bundled Male & Female character models
 * - Corrupt/truncated GLB error handling without crashing
 * - 20-joint skeleton, inverseBindMatrices, normalized skin weights, embedded PNG textures, PBR materials
 * - 17 skeletal animation clips, quaternion SLERP crossfade blending, finite skin matrices & foot alignment
 * - Upgraded over-the-shoulder camera (Left/Center/Right), auto-centering, and two-stage raycast collision
 * - Character Customization studio workflow (body swap, outfits, skin tone, hairstyles, colors, Reset/Cancel/Apply)
 * - Offline persistence of character customization + 100% Phase 1 schema v1 save & settings backward compatibility
 */
class Phase21CharacterAndGltfTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun resolveAssetFile(relativeAssetPath: String): File {
        val candidates = listOf(
            File("src/main/assets/$relativeAssetPath"),
            File("app/src/main/assets/$relativeAssetPath")
        )
        return candidates.firstOrNull { it.exists() }
            ?: error("Asset file not found: $relativeAssetPath (checked ${candidates.map { it.absolutePath }})")
    }

    private fun diskAssetProvider(): (String) -> ByteArray? = { path ->
        val file = resolveAssetFile(path)
        if (file.exists()) file.readBytes() else null
    }

    @Test
    fun `bundled male and female GLB characters parse cleanly with valid skeleton, textures, and proportions`() {
        for (preset in BodyPreset.entries) {
            val file = resolveAssetFile(preset.assetPath)
            assertTrue("GLB should exist and be compact (< 1MB): ${file.length()}", file.length() in 100_000L..1_000_000L)

            val result = GltfLoader.loadGlb(file.readBytes(), preset.assetPath)
            assertTrue("Expected GltfLoadResult.Success for ${preset.assetPath}, got $result", result is GltfLoadResult.Success)
            val asset = (result as GltfLoadResult.Success).asset

            // Verify geometry scale, human proportions, and feet grounded near Y = 0
            assertTrue("Character must have rich mesh geometry (>= 2000 tris), got ${asset.totalTriangleCount}", asset.totalTriangleCount >= 2000)
            var minY = Float.POSITIVE_INFINITY
            var maxY = Float.NEGATIVE_INFINITY
            for (prim in asset.primitives) {
                var i = 1
                while (i < prim.positions.size) {
                    val y = prim.positions[i]
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                    i += 3
                }
            }
            assertTrue("Character feet must rest near Y=0 (minY=$minY)", abs(minY) < 0.03f)
            assertTrue("Character height must be realistic human scale 1.65..1.85m (maxY=$maxY)", maxY in 1.65f..1.85f)

            // Verify all expected named primitives exist including all 3 sculpted 3D hairstyles
            val primitiveNames = asset.primitives.map { it.slotName }.toSet()
            assertTrue("Missing skin_head_neck in $primitiveNames", "skin_head_neck" in primitiveNames)
            assertTrue("Missing skin_hands in $primitiveNames", "skin_hands" in primitiveNames)
            assertTrue("Missing clothing_top in $primitiveNames", "clothing_top" in primitiveNames)
            assertTrue("Missing clothing_bottom in $primitiveNames", "clothing_bottom" in primitiveNames)
            assertTrue("Missing shoes in $primitiveNames", "shoes" in primitiveNames)
            for (hair in HairstylePreset.entries) {
                assertTrue("Missing hairstyle mesh ${hair.primitiveSlotName}", hair.primitiveSlotName in primitiveNames)
            }

            // Verify 20-joint skeleton & inverseBindMatrices
            val skin = asset.skin
            assertNotNull("Character GLB must contain skeletal skin", skin)
            assertEquals("Expected 20 humanoid joints", 20, skin!!.jointCount)
            assertEquals(20 * 16, skin.inverseBindMatrices.size)
            assertTrue("All inverseBindMatrices entries must be finite", skin.inverseBindMatrices.all { it.isFinite() })

            // Verify skin weights are normalized across vertices
            val firstPrim = asset.primitives.first()
            assertEquals(firstPrim.vertexCount * 4, firstPrim.jointIndices.size)
            assertEquals(firstPrim.vertexCount * 4, firstPrim.jointWeights.size)
            val weights = firstPrim.jointWeights
            for (v in 0 until minOf(firstPrim.vertexCount, 200)) {
                val sum = weights[v * 4] + weights[v * 4 + 1] + weights[v * 4 + 2] + weights[v * 4 + 3]
                assertEquals("Skin weights must sum to 1.0 at vertex $v", 1.0f, sum, 0.02f)
            }

            // Verify 6 embedded PNG textures (valid PNG magic header)
            assertEquals("Expected 6 embedded PNG textures", 6, asset.images.size)
            for (img in asset.images) {
                assertTrue(
                    "Image ${img.name} must have valid PNG magic signature",
                    img.encodedBytes.size > 24 &&
                        img.encodedBytes[0] == 0x89.toByte() &&
                        img.encodedBytes[1] == 0x50.toByte() &&
                        img.encodedBytes[2] == 0x4E.toByte() &&
                        img.encodedBytes[3] == 0x47.toByte()
                )
            }

            // Verify all AnimationState clips (17 Phase 2.1 core + 12 Phase 2.4 vehicle clips) are embedded in the GLB
            val clipNames = asset.animations.keys
            assertTrue("Expected at least 17 animation clips (actual=${asset.animations.size})", asset.animations.size >= 17)
            assertEquals("Expected every AnimationState clip to be embedded", AnimationState.entries.size, asset.animations.size)
            for (state in AnimationState.entries) {
                assertTrue("Missing clip '${state.clipName}' for state $state", state.clipName in clipNames)
            }
        }
    }

    @Test
    fun `gltf loader safely rejects corrupted, truncated, or invalid binary payloads`() {
        val empty = GltfLoader.loadGlb(ByteArray(0), "empty.glb")
        assertTrue(empty is GltfLoadResult.Error)

        val wrongMagic = GltfLoader.loadGlb("NOT_A_GLB_FILE_HEADER_1234567890".toByteArray(), "bad_magic.glb")
        assertTrue(wrongMagic is GltfLoadResult.Error)

        val realBytes = resolveAssetFile(BodyPreset.MALE.assetPath).readBytes()
        val truncated = GltfLoader.loadGlb(realBytes.copyOf(128), "truncated.glb")
        assertTrue(truncated is GltfLoadResult.Error)
    }

    @Test
    fun `skeletal animator evaluates all 17 clips with SLERP crossfading and finite GPU skin matrices`() {
        val asset = (GltfLoader.loadGlb(resolveAssetFile(BodyPreset.MALE.assetPath).readBytes()) as GltfLoadResult.Success).asset
        val animator = SkeletalAnimator(asset)

        for (state in AnimationState.entries) {
            animator.playClip(state.clipName, blendTimeSec = 0.16f, loop = state.loop)
            val grounded = state !in setOf(AnimationState.JUMP_START, AnimationState.MIDAIR, AnimationState.FALLING)
            // Step through crossfade window and steady playback
            repeat(15) {
                animator.update(
                    dt = 1f / 60f,
                    playbackSpeed = 1.0f,
                    isLocomotionStride = state.nominalSpeed > 0f,
                    groundAligned = grounded
                )
            }
            assertTrue("Skin matrices must be finite for $state", animator.skinMatrices.all { it.isFinite() })
            val nonZero = animator.skinMatrices.count { abs(it) > 1e-4f }
            assertTrue("Expected active non-zero skin matrix entries for $state", nonZero > 20)
            assertEquals(state.clipName, animator.currentClipName)
        }
    }

    @Test
    fun `player controller and animation manager cover full locomotion range including walk, jog, run, sprint, strafe, crouch, jump, and fall`() {
        val manager = GameManager(
            storageDir = tempFolder.newFolder("locomotion_full"),
            assetBytesProvider = diskAssetProvider(),
            enableAudioHardware = false
        )
        assertTrue("GameManager should load glTF character on startup", manager.uiState.value.gltfLoaded)
        manager.startNewGame()

        // 1. Idle
        repeat(10) { manager.stepSimulation(1f / 60f) }
        assertEquals(AnimationState.IDLE, manager.animationManager.currentState)

        // 2. Slow Walk
        manager.inputManager.setTouchMove(0f, 0.30f)
        repeat(20) { manager.stepSimulation(1f / 60f) }
        assertEquals(AnimationState.WALK, manager.animationManager.currentState)

        // 3. Jog
        manager.inputManager.setTouchMove(0f, 0.65f)
        repeat(25) { manager.stepSimulation(1f / 60f) }
        assertEquals(AnimationState.JOG, manager.animationManager.currentState)

        // 4. Full Run
        manager.inputManager.setTouchMove(0f, 1.0f)
        repeat(30) { manager.stepSimulation(1f / 60f) }
        assertEquals(AnimationState.RUN, manager.animationManager.currentState)

        // 5. Sprint
        manager.inputManager.setTouchSprintHeld(true)
        repeat(25) { manager.stepSimulation(1f / 60f) }
        assertEquals(AnimationState.SPRINT, manager.animationManager.currentState)
        manager.inputManager.setTouchSprintHeld(false)

        // 6. Stationary Jump -> Midair -> Falling -> Landing
        manager.inputManager.setTouchMove(0f, 0f)
        repeat(25) { manager.stepSimulation(1f / 60f) }
        manager.inputManager.triggerJump()
        manager.stepSimulation(1f / 60f)
        assertEquals(AnimationState.JUMP_START, manager.animationManager.currentState)

        var sawFalling = false
        var sawLanding = false
        repeat(90) {
            manager.stepSimulation(1f / 60f)
            if (manager.animationManager.currentState == AnimationState.FALLING) sawFalling = true
            if (manager.animationManager.currentState == AnimationState.LANDING) sawLanding = true
        }
        assertTrue("Should pass through FALLING state before touching ground", sawFalling)
        assertTrue("Should trigger LANDING clip on touchdown", sawLanding)

        // 7. Crouch Idle & Crouch Walk
        repeat(25) { manager.stepSimulation(1f / 60f) }
        manager.inputManager.toggleCrouch()
        repeat(10) { manager.stepSimulation(1f / 60f) }
        assertEquals(AnimationState.CROUCH_IDLE, manager.animationManager.currentState)

        manager.inputManager.setTouchMove(0f, 0.8f)
        repeat(20) { manager.stepSimulation(1f / 60f) }
        assertEquals(AnimationState.CROUCH_WALK, manager.animationManager.currentState)
    }

    @Test
    fun `camera shoulder offset shifts framing laterally and auto-centering realigns behind moving player`() {
        val world = WorldManager()
        val physics = PhysicsSystem(WorldManager.WORLD_HALF_EXTENT, world.solidColliders, world.walkableSurfaces)
        val camLeft = CameraManager()
        val camRight = CameraManager()
        val pos = Vec3(0f, 0.14f, 0f)

        camLeft.snapBehind(pos, playerYawDeg = 180f, distance = 4.6f, shoulderOffset = CameraShoulderOffset.LEFT)
        camRight.snapBehind(pos, playerYawDeg = 180f, distance = 4.6f, shoulderOffset = CameraShoulderOffset.RIGHT)

        assertTrue(
            "Left and Right shoulder camera positions must differ laterally (leftX=${camLeft.eyePosition.x}, rightX=${camRight.eyePosition.x})",
            abs(camLeft.eyePosition.x - camRight.eyePosition.x) > 0.7f
        )

        // Verify auto-centering gradually pulls camera yaw toward player heading while moving with no look drag
        val camAuto = CameraManager()
        val input = InputManager()
        camAuto.restore(yaw = 90f, pitch = 14f, playerPos = pos, distance = 4.6f, shoulderOffset = CameraShoulderOffset.RIGHT)
        // Simulate 3.0 seconds of moving at 4.5 m/s while player faces 180°
        repeat(180) {
            camAuto.update(
                input = input.consumeFrameInput(),
                playerPos = pos,
                playerYawDeg = 180f,
                isCrouching = false,
                isSprinting = false,
                playerSpeed = 4.5f,
                sensitivity = 1f,
                settingsDistance = 4.6f,
                shoulderOffset = CameraShoulderOffset.RIGHT,
                autoCenterEnabled = true,
                invertY = false,
                physics = physics,
                dt = 1f / 60f
            )
        }
        assertTrue("Auto-centering should rotate camera yaw closer to 180° (was 90°, now ${camAuto.yawDeg})", camAuto.yawDeg > 130f)
    }

    @Test
    fun `character customization preview, reset, cancel, apply, and offline persistence work cleanly`() {
        val dir = tempFolder.newFolder("custom_persist")
        val manager = GameManager(dir, assetBytesProvider = diskAssetProvider(), enableAudioHardware = false)

        // Open customization from Main Menu
        manager.openCustomization(GameScreen.MAIN_MENU)
        assertEquals(GameScreen.CUSTOMIZE, manager.uiState.value.screen)

        // Rotate and zoom live 3D preview
        val yaw0 = manager.previewYawDeg
        manager.rotatePreview(45f)
        assertNotEquals(yaw0, manager.previewYawDeg, 1f)
        manager.setPreviewZoom(0.8f)
        assertEquals(0.8f, manager.previewZoom, 0.01f)
        manager.stepCustomizationPreview(1f / 60f)

        // Edit draft -> Cancel must discard unsaved changes
        manager.updateDraftAppearance {
            it.copy(
                bodyPreset = BodyPreset.FEMALE,
                hairstyle = HairstylePreset.PONYTAIL,
                skinToneId = "brown"
            ).withOutfitPreset(OutfitPreset.COASTAL_RUNNER)
        }
        assertEquals(BodyPreset.FEMALE, manager.draftAppearance.value.bodyPreset)
        manager.cancelCustomization()
        assertEquals(GameScreen.MAIN_MENU, manager.uiState.value.screen)
        assertEquals(BodyPreset.MALE, manager.customizationManager.current.bodyPreset)

        // Re-open, customize, Apply & Save
        manager.openCustomization(GameScreen.MAIN_MENU)
        manager.updateDraftAppearance {
            it.copy(
                bodyPreset = BodyPreset.FEMALE,
                hairstyle = HairstylePreset.SWEPT_WAVE,
                skinToneId = "golden",
                hairColorId = "auburn"
            ).withOutfitPreset(OutfitPreset.DOWNTOWN_EXECUTIVE)
                .copy(shoeColorId = "crimson")
        }
        manager.applyCustomization()
        assertEquals(GameScreen.MAIN_MENU, manager.uiState.value.screen)
        assertEquals(BodyPreset.FEMALE, manager.customizationManager.current.bodyPreset)

        // Verify cold restart loads exact saved appearance offline
        val restarted = GameManager(dir, assetBytesProvider = diskAssetProvider(), enableAudioHardware = false)
        val loaded = restarted.customizationManager.current
        assertEquals(BodyPreset.FEMALE, loaded.bodyPreset)
        assertEquals(OutfitPreset.DOWNTOWN_EXECUTIVE, loaded.outfitPreset)
        assertEquals(HairstylePreset.SWEPT_WAVE, loaded.hairstyle)
        assertEquals("golden", loaded.skinToneId)
        assertEquals("auburn", loaded.hairColorId)
        assertEquals("crimson", loaded.shoeColorId)

        // Reset restores defaults
        restarted.openCustomization(GameScreen.MAIN_MENU)
        restarted.resetDraftAppearance()
        restarted.applyCustomization()
        assertEquals(CharacterAppearance(), CustomizationManager(dir).current)
    }

    @Test
    fun `phase 1 schema v1 saves and settings remain 100 percent backward compatible`() {
        val dir = tempFolder.newFolder("phase1_compat")
        val savesDir = File(dir, "saves").apply { mkdirs() }

        // Exact Phase 1 slot_0.json payload (no customization fields)
        File(savesDir, "slot_0.json").writeText(
            """
            {
              "schemaVersion": 1,
              "savedAtEpochMs": 1700000000000,
              "posX": -34.5,
              "posY": 0.16,
              "posZ": -41.2,
              "playerYawDeg": 135.0,
              "cameraYawDeg": 135.0,
              "cameraPitchDeg": 16.0,
              "health": 92.0,
              "stamina": 77.5,
              "isCrouching": false,
              "playtimeSeconds": 240.0,
              "distanceTraveledMeters": 512.0,
              "districtName": "Infinity Park"
            }
            """.trimIndent()
        )

        // Exact Phase 1 settings.json payload (no shoulderOffset or autoCenter fields)
        File(dir, "settings.json").writeText(
            """
            {
              "schemaVersion": 1,
              "graphicsQuality": "HIGH",
              "frameRateLimit": "FPS_60",
              "cameraSensitivity": 1.25,
              "controlSensitivity": 1.1,
              "cameraDistance": 5.4,
              "masterVolume": 0.8,
              "musicVolume": 0.5,
              "sfxVolume": 0.9,
              "invertCameraY": true
            }
            """.trimIndent()
        )

        val manager = GameManager(dir, assetBytesProvider = diskAssetProvider(), enableAudioHardware = false)
        assertTrue("Phase 1 save must be recognized as valid", manager.uiState.value.hasValidSave)
        assertTrue("Continue Game must load Phase 1 save cleanly", manager.continueGame())
        assertEquals(-34.5f, manager.playerController.position.x, 0.01f)
        assertEquals(-41.2f, manager.playerController.position.z, 0.01f)
        assertEquals(92.0f, manager.playerController.health, 0.01f)

        val settings = manager.settingsManager.current
        assertEquals(5.4f, settings.cameraDistance, 0.01f)
        assertTrue(settings.invertCameraY)
        assertEquals(CameraShoulderOffset.RIGHT, settings.cameraShoulderOffset)
        assertTrue(settings.cameraAutoCenter)
        assertTrue(manager.saveManager.loadSave() is SaveLoadResult.Success)
        assertEquals(GameSettings().cameraAutoCenter, settings.cameraAutoCenter)
    }

    // =========================================================================
    // Phase 2.1-R1 Regression Suite — Geometry, Index Bounds, Stage B/C Skinning
    // =========================================================================

    @Test
    fun `stage A static mesh validation catches out-of-bounds indices, invalid normals, bad weights, and stretched triangles`() {
        for (preset in BodyPreset.entries) {
            val bytes = resolveAssetFile(preset.assetPath).readBytes()
            val asset = (GltfLoader.loadGlb(bytes, preset.assetPath) as GltfLoadResult.Success).asset
            val jointCount = asset.skin!!.jointCount

            var minX = Float.POSITIVE_INFINITY
            var maxX = Float.NEGATIVE_INFINITY
            var minY = Float.POSITIVE_INFINITY
            var maxY = Float.NEGATIVE_INFINITY
            var minZ = Float.POSITIVE_INFINITY
            var maxZ = Float.NEGATIVE_INFINITY
            var maxEdge = 0f

            for (prim in asset.primitives) {
                assertTrue("${prim.slotName} must have non-empty triangle indices", prim.indices.isNotEmpty())
                assertEquals("${prim.slotName} index count must be divisible by 3", 0, prim.indices.size % 3)

                // Verify EVERY vertex attribute, normal unit length, joint index, and weight sum
                for (v in 0 until prim.vertexCount) {
                    val p = v * 3
                    val px = prim.positions[p]
                    val py = prim.positions[p + 1]
                    val pz = prim.positions[p + 2]
                    assertTrue("Non-finite position in ${prim.slotName}@$v", px.isFinite() && py.isFinite() && pz.isFinite())
                    if (px < minX) minX = px; if (px > maxX) maxX = px
                    if (py < minY) minY = py; if (py > maxY) maxY = py
                    if (pz < minZ) minZ = pz; if (pz > maxZ) maxZ = pz

                    val nx = prim.normals[p]
                    val ny = prim.normals[p + 1]
                    val nz = prim.normals[p + 2]
                    val nLen = sqrt(nx * nx + ny * ny + nz * nz)
                    assertTrue("Normal must be unit length in ${prim.slotName}@$v (len=$nLen)", nLen in 0.90f..1.10f)

                    val uv = v * 2
                    assertTrue("Non-finite UV in ${prim.slotName}@$v", prim.texCoords[uv].isFinite() && prim.texCoords[uv + 1].isFinite())

                    val j4 = v * 4
                    var wSum = 0f
                    for (k in 0 until 4) {
                        val w = prim.jointWeights[j4 + k]
                        val j = prim.jointIndices[j4 + k]
                        assertTrue("Weight must be finite and >= 0 in ${prim.slotName}@$v", w.isFinite() && w >= 0f)
                        if (w > 1e-6f) {
                            assertTrue(
                                "Joint index $j out of range 0 until $jointCount in ${prim.slotName}@$v",
                                j in 0 until jointCount
                            )
                        }
                        wSum += w
                    }
                    assertEquals("Weights must sum to 1.0 in ${prim.slotName}@$v", 1.0f, wSum, 0.01f)
                }

                // Verify EVERY triangle index is strictly in bounds and EVERY triangle edge is compact
                var t = 0
                while (t < prim.indices.size) {
                    val i0 = prim.indices[t].toInt() and 0xFFFF
                    val i1 = prim.indices[t + 1].toInt() and 0xFFFF
                    val i2 = prim.indices[t + 2].toInt() and 0xFFFF
                    assertTrue("Index i0=$i0 out of range 0..${prim.vertexCount - 1} in ${prim.slotName}", i0 in 0 until prim.vertexCount)
                    assertTrue("Index i1=$i1 out of range 0..${prim.vertexCount - 1} in ${prim.slotName}", i1 in 0 until prim.vertexCount)
                    assertTrue("Index i2=$i2 out of range 0..${prim.vertexCount - 1} in ${prim.slotName}", i2 in 0 until prim.vertexCount)

                    val e01 = edgeLength(prim.positions, i0, i1)
                    val e12 = edgeLength(prim.positions, i1, i2)
                    val e20 = edgeLength(prim.positions, i2, i0)
                    val triMax = maxOf(e01, maxOf(e12, e20))
                    if (triMax > maxEdge) maxEdge = triMax
                    assertTrue(
                        "Stretched/corrupt static triangle edge ($triMax m) in ${preset.name}/${prim.slotName} tri=${t / 3}",
                        triMax < 0.35f
                    )
                    t += 3
                }
            }

            val width = maxX - minX
            val height = maxY - minY
            val depth = maxZ - minZ
            assertTrue("${preset.name} feet must be flush at Y=0 (minY=$minY)", minY in -0.01f..0.01f)
            assertTrue("${preset.name} height must be human scale 1.65..1.85m (height=$height)", height in 1.65f..1.85f)
            assertTrue("${preset.name} width must be human proportions 0.45..0.68m (width=$width)", width in 0.45f..0.68f)
            assertTrue("${preset.name} depth must be human proportions 0.25..0.48m (depth=$depth)", depth in 0.25f..0.48f)
            assertTrue("${preset.name} max static edge should be compact (< 0.30m, got $maxEdge)", maxEdge < 0.30f)
        }
    }

    @Test
    fun `stage B bind pose skinning reconstructs every vertex accurately for male and female`() {
        for (preset in BodyPreset.entries) {
            val asset = (GltfLoader.loadGlb(resolveAssetFile(preset.assetPath).readBytes(), preset.assetPath) as GltfLoadResult.Success).asset
            val animator = SkeletalAnimator(asset)
            assertEquals("Active joint count must match 20-joint humanoid rig", 20, animator.activeJointCount)

            animator.evaluateBindPose()

            // Every active joint's bind-pose skin matrix (global * inverseBind) must equal Identity
            for (j in 0 until animator.activeJointCount) {
                val off = j * 16
                for (r in 0 until 4) {
                    for (c in 0 until 4) {
                        val expected = if (r == c) 1f else 0f
                        val actual = animator.skinMatrices[off + c * 4 + r]
                        assertEquals(
                            "${preset.name} joint $j bind matrix ($r,$c) must be Identity",
                            expected,
                            actual,
                            1e-4f
                        )
                    }
                }
            }

            // CPU skinning every vertex in bind pose must reconstruct static geometry to < 1e-4m
            val skinned = FloatArray(3)
            for (prim in asset.primitives) {
                for (v in 0 until prim.vertexCount) {
                    animator.skinVertexCpu(prim, v, skinned)
                    val p = v * 3
                    val dx = skinned[0] - prim.positions[p]
                    val dy = skinned[1] - prim.positions[p + 1]
                    val dz = skinned[2] - prim.positions[p + 2]
                    val err = sqrt(dx * dx + dy * dy + dz * dz)
                    assertTrue(
                        "${preset.name}/${prim.slotName}@$v bind-pose error $err exceeds 1e-4m",
                        err < 1e-4f
                    )
                }
            }
        }
    }

    @Test
    fun `stage C cpu reference skinning across all 17 clips produces realistic human bounds and zero stretched triangles`() {
        val sampleFractions = floatArrayOf(0.0f, 0.25f, 0.5f, 0.75f)
        val skinned = FloatArray(3)

        for (preset in BodyPreset.entries) {
            val asset = (GltfLoader.loadGlb(resolveAssetFile(preset.assetPath).readBytes(), preset.assetPath) as GltfLoadResult.Success).asset
            val animator = SkeletalAnimator(asset)

            for (state in AnimationState.entries) {
                val grounded = state !in setOf(AnimationState.JUMP_START, AnimationState.MIDAIR, AnimationState.FALLING)
                for (frac in sampleFractions) {
                    animator.evaluateClipAtFraction(state.clipName, frac, groundAligned = grounded)
                    assertTrue(
                        "${preset.name}/${state.clipName}@$frac produced non-finite skin matrices",
                        animator.skinMatrices.all { it.isFinite() }
                    )

                    var minX = Float.POSITIVE_INFINITY
                    var maxX = Float.NEGATIVE_INFINITY
                    var minY = Float.POSITIVE_INFINITY
                    var maxY = Float.NEGATIVE_INFINITY
                    var minZ = Float.POSITIVE_INFINITY
                    var maxZ = Float.NEGATIVE_INFINITY

                    for (prim in asset.primitives) {
                        val skinnedPos = FloatArray(prim.vertexCount * 3)
                        for (v in 0 until prim.vertexCount) {
                            animator.skinVertexCpu(prim, v, skinned)
                            val sx = skinned[0]; val sy = skinned[1]; val sz = skinned[2]
                            assertTrue(
                                "Non-finite skinned vertex in ${preset.name}/${state.clipName}@$frac",
                                sx.isFinite() && sy.isFinite() && sz.isFinite()
                            )
                            val p = v * 3
                            skinnedPos[p] = sx; skinnedPos[p + 1] = sy; skinnedPos[p + 2] = sz
                            if (sx < minX) minX = sx; if (sx > maxX) maxX = sx
                            if (sy < minY) minY = sy; if (sy > maxY) maxY = sy
                            if (sz < minZ) minZ = sz; if (sz > maxZ) maxZ = sz
                        }

                        var t = 0
                        while (t < prim.indices.size) {
                            val i0 = prim.indices[t].toInt() and 0xFFFF
                            val i1 = prim.indices[t + 1].toInt() and 0xFFFF
                            val i2 = prim.indices[t + 2].toInt() and 0xFFFF
                            val triMax = maxOf(
                                edgeLength(skinnedPos, i0, i1),
                                maxOf(edgeLength(skinnedPos, i1, i2), edgeLength(skinnedPos, i2, i0))
                            )
                            assertTrue(
                                "Exploded skinned triangle ($triMax m) in ${preset.name}/${state.clipName}@$frac ${prim.slotName}",
                                triMax < 0.40f
                            )
                            t += 3
                        }
                    }

                    val width = maxX - minX
                    val height = maxY - minY
                    val depth = maxZ - minZ
                    assertTrue(
                        "${preset.name}/${state.clipName}@$frac animated height collapsed/exploded ($height m)",
                        height in 0.90f..2.10f
                    )
                    assertTrue(
                        "${preset.name}/${state.clipName}@$frac animated width out of range ($width m)",
                        width in 0.30f..1.40f
                    )
                    assertTrue(
                        "${preset.name}/${state.clipName}@$frac animated depth out of range ($depth m)",
                        depth in 0.20f..1.85f
                    )
                }
            }
        }
    }

    @Test
    fun `gltf loader rejects mutated GLB containing an out-of-bounds triangle index`() {
        val original = resolveAssetFile(BodyPreset.MALE.assetPath).readBytes()
        val mutated = original.copyOf()

        // Parse GLB header (12 bytes) -> JSON chunk -> BIN chunk start offset
        val bb = ByteBuffer.wrap(mutated).order(ByteOrder.LITTLE_ENDIAN)
        val jsonChunkLen = bb.getInt(12)
        val jsonStr = String(mutated, 20, jsonChunkLen, Charsets.UTF_8)
        val binChunkDataStart = 20 + jsonChunkLen + 8

        // Locate the first primitive's indices accessor -> bufferView -> byteOffset
        val idxAccMatch = Regex("\"indices\"\\s*:\\s*(\\d+)").find(jsonStr)
            ?: error("Could not locate indices accessor in GLB JSON")
        val idxAccIndex = idxAccMatch.groupValues[1].toInt()

        val accSectionStart = jsonStr.indexOf("\"accessors\"")
        val bvSectionStart = jsonStr.indexOf("\"bufferViews\"")
        val accMatches = Regex("\"bufferView\"\\s*:\\s*(\\d+)").findAll(jsonStr.substring(accSectionStart, bvSectionStart)).toList()
        val bvIndex = accMatches[idxAccIndex].groupValues[1].toInt()

        val bvMatches = Regex("\"byteOffset\"\\s*:\\s*(\\d+)").findAll(jsonStr.substring(bvSectionStart)).toList()
        val byteOffset = bvMatches[bvIndex].groupValues[1].toInt()

        // Overwrite first uint16 index with 0xFFFF (65535 >> vertexCount)
        mutated[binChunkDataStart + byteOffset] = 0xFF.toByte()
        mutated[binChunkDataStart + byteOffset + 1] = 0xFF.toByte()

        val result = GltfLoader.loadGlb(mutated, "corrupt_index.glb")
        assertTrue(
            "GltfLoader must reject GLB with out-of-bounds triangle index, got $result",
            result is GltfLoadResult.Error
        )
    }

    @Test
    fun `diagnostic character render modes expose all required verification stages`() {
        val modes = CharacterRenderMode.entries.toSet()
        assertTrue(CharacterRenderMode.SKINNED_LIT in modes)
        assertTrue(CharacterRenderMode.STATIC_LIT in modes)
        assertTrue(CharacterRenderMode.BIND_POSE_LIT in modes)
        assertTrue(CharacterRenderMode.UNLIT_TEXTURED in modes)
        assertEquals(4, modes.size)
    }

    private fun edgeLength(positions: FloatArray, a: Int, b: Int): Float {
        val ax = positions[a * 3]
        val ay = positions[a * 3 + 1]
        val az = positions[a * 3 + 2]
        val bx = positions[b * 3]
        val by = positions[b * 3 + 1]
        val bz = positions[b * 3 + 2]
        val dx = ax - bx
        val dy = ay - by
        val dz = az - bz
        return sqrt(dx * dx + dy * dy + dz * dz)
    }
}
