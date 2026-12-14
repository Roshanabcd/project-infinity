package com.example.game

import com.example.game.audio.AudioManager
import com.example.game.audio.SoundSynthesizer
import com.example.game.camera.CameraManager
import com.example.game.core.GameManager
import com.example.game.core.GameScreen
import com.example.game.input.InputManager
import com.example.game.math.Vec3
import com.example.game.physics.PhysicsSystem
import com.example.game.player.AnimationManager
import com.example.game.player.AnimationState
import com.example.game.player.PlayerController
import com.example.game.save.GameSaveData
import com.example.game.save.SaveLoadResult
import com.example.game.save.SaveManager
import com.example.game.settings.FrameRateLimit
import com.example.game.settings.GraphicsQuality
import com.example.game.settings.SettingsManager
import com.example.game.world.WorldManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import kotlin.math.abs

/**
 * Automated JVM tests verifying Phase 1 core game systems:
 * - World layout & boundaries (200m x 200m)
 * - Omnidirectional movement, walk/run/sprint/crouch, jumping & landing
 * - Stamina consumption & recovery
 * - Solid wall collision blocking & ground floor safety
 * - Camera orbit rotation, raycast wall occlusion avoidance, and camera reset
 * - Simultaneous input aggregation (move + look + jump at the same time)
 * - Graphics presets actual rendering budget changes
 * - Procedural audio generation & volume mixer gain propagation
 * - Offline save/load, Continue Game gating, and corrupted save recovery
 */
class Phase1EngineSystemsTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `player moves in all directions relative to camera and triggers walk and run animations`() {
        val manager = GameManager(tempFolder.newFolder("move_test"), enableAudioHardware = false)
        manager.startNewGame()
        val start = manager.playerController.position

        // Move forward (-Z when cameraYaw = 180) at walking magnitude
        manager.inputManager.setTouchMove(0f, 0.35f)
        repeat(25) { manager.stepSimulation(1f / 60f) }
        val afterWalk = manager.playerController.position
        assertTrue("Expected forward -Z displacement", afterWalk.z < start.z - 0.3f)
        assertEquals(AnimationState.WALK, manager.animationManager.currentState)

        // Move right (+X when cameraYaw = 180) at full stick magnitude -> RUN
        manager.inputManager.setTouchMove(1f, 0f)
        repeat(40) { manager.stepSimulation(1f / 60f) }
        val afterRight = manager.playerController.position
        assertTrue("Expected rightward +X displacement", afterRight.x > afterWalk.x + 1.0f)
        assertEquals(AnimationState.RUN, manager.animationManager.currentState)

        // Move backward (+Z) and left (-X)
        manager.inputManager.setTouchMove(-0.8f, -0.8f)
        repeat(35) { manager.stepSimulation(1f / 60f) }
        val afterBackLeft = manager.playerController.position
        assertTrue("Expected backward +Z displacement", afterBackLeft.z > afterRight.z + 0.5f)
        assertTrue("Expected leftward -X displacement", afterBackLeft.x < afterRight.x - 0.5f)
    }

    @Test
    fun `sprinting consumes stamina and stamina recovers after resting`() {
        val manager = GameManager(tempFolder.newFolder("stamina_test"), enableAudioHardware = false)
        manager.startNewGame()
        assertEquals(100f, manager.playerController.stamina, 0.01f)

        // Hold forward + sprint for 1.5 seconds
        manager.inputManager.setTouchMove(0f, 1f)
        manager.inputManager.setTouchSprintHeld(true)
        repeat(90) { manager.stepSimulation(1f / 60f) }

        val afterSprintStamina = manager.playerController.stamina
        assertTrue("Stamina should drop during sprint, was $afterSprintStamina", afterSprintStamina < 75f)
        assertEquals(AnimationState.SPRINT, manager.animationManager.currentState)

        // Release sprint and stop moving for 2.0 seconds -> stamina recovers
        manager.inputManager.setTouchSprintHeld(false)
        manager.inputManager.setTouchMove(0f, 0f)
        repeat(120) { manager.stepSimulation(1f / 60f) }

        assertTrue(
            "Stamina should recover after resting (was $afterSprintStamina, now ${manager.playerController.stamina})",
            manager.playerController.stamina > afterSprintStamina + 15f
        )
    }

    @Test
    fun `jumping launches character upward and gravity lands safely on ground without falling through`() {
        val manager = GameManager(tempFolder.newFolder("jump_test"), enableAudioHardware = false)
        manager.startNewGame()
        val groundY = manager.playerController.position.y

        manager.inputManager.triggerJump()
        manager.stepSimulation(1f / 60f)
        assertFalse("Player should be airborne right after jump", manager.playerController.grounded)
        assertEquals(AnimationState.JUMP_START, manager.animationManager.currentState)

        var maxY = groundY
        repeat(90) {
            manager.stepSimulation(1f / 60f)
            if (manager.playerController.position.y > maxY) {
                maxY = manager.playerController.position.y
            }
        }

        assertTrue("Jump apex should rise above ground ($maxY > ${groundY + 1.0f})", maxY > groundY + 1.0f)
        assertTrue("Player should land back on ground", manager.playerController.grounded)
        assertTrue("Player must never fall below ground (y=${manager.playerController.position.y})", manager.playerController.position.y >= 0f)
    }

    @Test
    fun `crouching lowers character height and switches animation state`() {
        val manager = GameManager(tempFolder.newFolder("crouch_test"), enableAudioHardware = false)
        manager.startNewGame()
        assertEquals(PlayerController.STAND_HEIGHT, manager.playerController.currentHeight, 0.001f)

        manager.inputManager.toggleCrouch()
        repeat(10) { manager.stepSimulation(1f / 60f) }
        assertTrue(manager.playerController.isCrouching)
        assertEquals(PlayerController.CROUCH_HEIGHT, manager.playerController.currentHeight, 0.001f)
        assertEquals(AnimationState.CROUCH_IDLE, manager.animationManager.currentState)

        // Move while crouching -> CROUCH_WALK
        manager.inputManager.setTouchMove(0f, 1f)
        repeat(20) { manager.stepSimulation(1f / 60f) }
        assertEquals(AnimationState.CROUCH_WALK, manager.animationManager.currentState)
    }

    @Test
    fun `character cannot walk through solid building walls or exit world boundaries`() {
        val world = WorldManager()
        val physics = PhysicsSystem(WorldManager.WORLD_HALF_EXTENT, world.solidColliders, world.walkableSurfaces)

        // Attempt to walk straight into Commercial Tower Meridian (x in [14,36], z in [-34,-14])
        var pos = Vec3(12.5f, 0.14f, -24f)
        var vy = 0f
        repeat(120) {
            val res = physics.moveCharacter(pos, Vec3(6f, 0f, 0f), vy, PlayerController.RADIUS, PlayerController.STAND_HEIGHT, 1f / 60f)
            pos = res.position
            vy = res.velocityY
        }
        assertTrue("Character must be blocked before building wall x=14 (actual x=${pos.x})", pos.x <= 14f - PlayerController.RADIUS + 0.02f)

        // Attempt to walk past East perimeter boundary (296m in Phase 2.2 600m world)
        var edgePos = Vec3(293f, 0.14f, 0f)
        repeat(120) {
            val res = physics.moveCharacter(edgePos, Vec3(8f, 0f, 0f), 0f, PlayerController.RADIUS, PlayerController.STAND_HEIGHT, 1f / 60f)
            edgePos = res.position
        }
        assertTrue("Character must stay inside perimeter boundary (x=${edgePos.x})", edgePos.x <= WorldManager.WORLD_HALF_EXTENT)
    }

    @Test
    fun `camera rotates smoothly, avoids wall clipping via raycast, and resets behind player`() {
        val world = WorldManager()
        val physics = PhysicsSystem(WorldManager.WORLD_HALF_EXTENT, world.solidColliders, world.walkableSurfaces)
        val camera = CameraManager()
        val input = InputManager()

        // Place player directly south of Meridian tower wall (z = -14) facing South (0 deg),
        // so camera eye sits to the North (-Z) inside the building unless raycast pulls it in.
        val nearWallPos = Vec3(24f, 0.14f, -12.6f)
        camera.snapBehind(nearWallPos, playerYawDeg = 0f, distance = 6.5f)
        repeat(20) {
            camera.update(
                input = input.consumeFrameInput(),
                playerPos = nearWallPos,
                playerYawDeg = 0f,
                isCrouching = false,
                sensitivity = 1f,
                settingsDistance = 6.5f,
                invertY = false,
                physics = physics,
                dt = 1f / 60f
            )
        }
        assertTrue(
            "Camera should pull inward to avoid clipping into building wall (actualDistance=${camera.actualDistance})",
            camera.actualDistance < 4.0f
        )

        // Rotate camera horizontally and vertically via touch delta
        val yawBefore = camera.yawDeg
        val pitchBefore = camera.pitchDeg
        input.addCameraLookDelta(120f, 45f)
        camera.update(
            input = input.consumeFrameInput(),
            playerPos = nearWallPos,
            playerYawDeg = 0f,
            isCrouching = false,
            sensitivity = 1f,
            settingsDistance = 6.2f,
            invertY = false,
            physics = physics,
            dt = 1f / 60f
        )
        assertNotEquals(yawBefore, camera.yawDeg, 0.5f)
        assertNotEquals(pitchBefore, camera.pitchDeg, 0.5f)

        // Reset camera back behind player heading
        input.requestCameraReset()
        repeat(60) {
            camera.update(
                input = input.consumeFrameInput(),
                playerPos = nearWallPos,
                playerYawDeg = 90f,
                isCrouching = false,
                sensitivity = 1f,
                settingsDistance = 6.2f,
                invertY = false,
                physics = physics,
                dt = 1f / 60f
            )
        }
        assertTrue("Camera yaw should converge near player yaw 90 deg (actual=${camera.yawDeg})", abs(camera.yawDeg - 90f) < 5f)
    }

    @Test
    fun `simultaneous inputs allow moving, rotating camera, and jumping on the same frame`() {
        val input = InputManager()
        input.setTouchMove(0.6f, 0.8f)
        input.addCameraLookDelta(35f, -12f)
        input.setTouchSprintHeld(true)
        input.triggerJump()

        val snap = input.consumeFrameInput()
        assertEquals(0.6f, snap.moveX, 0.001f)
        assertEquals(0.8f, snap.moveY, 0.001f)
        assertEquals(35f, snap.lookDeltaX, 0.001f)
        assertEquals(-12f, snap.lookDeltaY, 0.001f)
        assertTrue(snap.sprintHeld)
        assertTrue(snap.jumpPressed)
    }

    @Test
    fun `graphics presets and audio settings produce real measurable configuration changes and persist`() {
        val dir = tempFolder.newFolder("settings_test")
        val settingsMgr = SettingsManager(dir)
        val audioMgr = AudioManager(enableHardwarePlayback = false)

        // Verify distinct real rendering parameters across presets
        assertTrue(GraphicsQuality.LOW.renderScale < GraphicsQuality.MEDIUM.renderScale)
        assertTrue(GraphicsQuality.MEDIUM.renderScale < GraphicsQuality.HIGH.renderScale)
        assertTrue(GraphicsQuality.HIGH.renderScale < GraphicsQuality.ULTRA.renderScale)
        assertEquals(0, GraphicsQuality.LOW.shadowMapSize)
        assertEquals(512, GraphicsQuality.MEDIUM.shadowMapSize)
        assertEquals(1024, GraphicsQuality.HIGH.shadowMapSize)
        assertEquals(2048, GraphicsQuality.ULTRA.shadowMapSize)
        assertTrue(GraphicsQuality.LOW.drawDistance < GraphicsQuality.ULTRA.drawDistance)

        val updated = settingsMgr.update {
            it.copy(
                graphicsQuality = GraphicsQuality.HIGH,
                frameRateLimit = FrameRateLimit.FPS_30,
                masterVolume = 0.5f,
                sfxVolume = 0.8f,
                musicVolume = 0.4f,
                cameraSensitivity = 1.6f
            )
        }
        audioMgr.applySettings(updated)
        assertEquals(0.4f, audioMgr.sfxGain, 0.001f)
        assertEquals(0.2f, audioMgr.ambienceGain, 0.001f)

        // Reload from disk to verify persistence
        val reloaded = SettingsManager(dir).current
        assertEquals(GraphicsQuality.HIGH, reloaded.graphicsQuality)
        assertEquals(FrameRateLimit.FPS_30, reloaded.frameRateLimit)
        assertEquals(1.6f, reloaded.cameraSensitivity, 0.001f)

        // Verify synthesized audio buffers are non-empty valid PCM
        assertTrue(SoundSynthesizer.createFootstep(false).isNotEmpty())
        assertTrue(SoundSynthesizer.createJump().isNotEmpty())
        assertTrue(SoundSynthesizer.createLand().isNotEmpty())
        assertTrue(SoundSynthesizer.createUrbanAmbienceLoop().isNotEmpty())
    }

    @Test
    fun `offline save system persists progress, enables Continue Game, and recovers from corruption`() {
        val dir = tempFolder.newFolder("save_test")
        val saveMgr = SaveManager(dir)
        assertFalse("Fresh install should have no valid save", saveMgr.hasValidSave())

        val save1 = GameSaveData(
            playerPosition = Vec3(-35f, 0.17f, -42f),
            playerYawDeg = 45f,
            health = 88f,
            stamina = 64f,
            playtimeSeconds = 125f,
            distanceTraveledMeters = 312f,
            districtName = "Infinity Park"
        )
        assertTrue(saveMgr.saveGame(save1))
        assertTrue(saveMgr.hasValidSave())

        // Write a second save so backup rotation exists, then corrupt primary file
        val save2 = save1.copy(playerPosition = Vec3(22f, 0.14f, 30f), districtName = "Market & Parking")
        assertTrue(saveMgr.saveGame(save2))

        val loadedPrimary = saveMgr.loadSave() as SaveLoadResult.Success
        assertEquals(22f, loadedPrimary.data.playerPosition.x, 0.01f)
        assertEquals("Market & Parking", loadedPrimary.data.districtName)

        // Corrupt primary save file manually -> should safely recover from .bak!
        val primaryFile = dir.resolve("saves/slot_0.json")
        primaryFile.writeText("{ broken json !!!")
        val recovered = saveMgr.loadSave() as SaveLoadResult.Success
        assertTrue("Should report recovery from backup", recovered.recoveredFromBackup)
        assertEquals("Infinity Park", recovered.data.districtName)

        // Corrupt BOTH primary and backup -> returns Corrupted cleanly without crashing
        primaryFile.writeText("not-json")
        dir.resolve("saves/slot_0.json.bak").writeText("also-broken")
        assertTrue(saveMgr.loadSave() is SaveLoadResult.Corrupted)
    }

    @Test
    fun `pause and resume freeze and restore simulation cleanly`() {
        val manager = GameManager(tempFolder.newFolder("pause_test"), enableAudioHardware = false)
        manager.startNewGame()
        manager.pauseGame()
        assertEquals(GameScreen.PAUSED, manager.uiState.value.screen)

        val posPaused = manager.playerController.position
        manager.inputManager.setTouchMove(0f, 1f)
        repeat(20) { manager.stepSimulation(1f / 60f) }
        assertEquals("Player must not move while paused", posPaused, manager.playerController.position)

        manager.resumeGame()
        assertEquals(GameScreen.PLAYING, manager.uiState.value.screen)
    }

    @Test
    fun `end to end game manager flow tracks live minimap telemetry, saves, and restores via Continue Game`() {
        val dir = tempFolder.newFolder("e2e_flow")
        val manager = GameManager(dir, enableAudioHardware = false)
        assertFalse("Continue must be disabled before first save", manager.uiState.value.hasValidSave)

        manager.startNewGame()
        assertEquals(GameScreen.PLAYING, manager.uiState.value.screen)

        // Move character toward Infinity Park / North and publish telemetry
        manager.inputManager.setTouchMove(-0.4f, 1.0f)
        repeat(90) { manager.stepSimulation(1f / 60f) }
        manager.publishHudTelemetry()

        val telemetryBeforeSave = manager.hudTelemetry.value
        assertTrue("Minimap telemetry must follow player position", telemetryBeforeSave.playerPos.z < WorldManager.DEFAULT_SPAWN_POS.z - 3f)
        assertTrue("Distance traveled should accumulate", telemetryBeforeSave.distanceTraveledMeters > 3f)

        // Pause -> Save -> Return to Main Menu -> Continue Game enabled
        manager.pauseGame()
        assertTrue(manager.saveCurrentGame())
        manager.returnToMainMenu()
        assertEquals(GameScreen.MAIN_MENU, manager.uiState.value.screen)
        assertTrue("Continue Game must be enabled after valid save", manager.uiState.value.hasValidSave)

        // Cold restart GameManager pointing at same offline storage dir -> Continue Game restores exact location
        val restarted = GameManager(dir, enableAudioHardware = false)
        assertTrue(restarted.uiState.value.hasValidSave)
        assertTrue(restarted.continueGame())
        assertEquals(GameScreen.PLAYING, restarted.uiState.value.screen)
        assertEquals(telemetryBeforeSave.playerPos.x, restarted.playerController.position.x, 0.05f)
        assertEquals(telemetryBeforeSave.playerPos.z, restarted.playerController.position.z, 0.05f)
    }

    @Test
    fun `urban world contains all required 600m x 600m features and colliders`() {
        val world = WorldManager()
        assertEquals(296f, WorldManager.WORLD_HALF_EXTENT, 0.01f)
        assertTrue("World must have solid building/prop colliders", world.solidColliders.size >= 40)
        assertTrue("World must have walkable sidewalks/lawns", world.walkableSurfaces.size >= 10)
        assertTrue("World must have rich 3D render objects", world.renderObjects.size >= 140)
        assertTrue("Minimap must contain live city footprints", world.minimapData.rects.size >= 20)

        assertEquals("Infinity Park", world.getDistrictAt(-40f, -40f))
        assertEquals("Downtown Plaza", world.getDistrictAt(40f, -40f))
        assertEquals("Sunset Residences", world.getDistrictAt(-40f, 40f))
        assertEquals("Market & Parking", world.getDistrictAt(40f, 40f))
        assertEquals("Central Intersection", world.getDistrictAt(0f, 0f))
    }

    @Test
    fun `manifest enforces landscape orientation, OpenGL ES 3_0, and zero network permissions`() {
        val manifestFile = java.io.File("src/main/AndroidManifest.xml").let {
            if (it.exists()) it else java.io.File("app/src/main/AndroidManifest.xml")
        }
        assertTrue("AndroidManifest.xml should exist at ${manifestFile.absolutePath}", manifestFile.exists())
        val xml = manifestFile.readText(Charsets.UTF_8)
        assertTrue("Manifest must declare sensorLandscape orientation", xml.contains("sensorLandscape"))
        assertTrue("Manifest must declare OpenGL ES 3.0 feature", xml.contains("0x00030000"))
        assertFalse("Phase 1 offline build must not request INTERNET permission", xml.contains("android.permission.INTERNET"))
    }
}
