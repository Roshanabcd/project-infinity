package com.example

import com.example.game.math.Vec3
import com.example.game.physics.PhysicsSystem
import com.example.game.ui.DrivingHudLayoutSpec
import com.example.game.ui.HudScreenClass
import com.example.game.vehicle.DrivingControlPreset
import com.example.game.vehicle.VehicleCameraManager
import com.example.game.vehicle.VehicleCameraMode
import com.example.game.vehicle.VehicleCategory
import com.example.game.vehicle.VehicleEngineState
import com.example.game.vehicle.VehicleInputManager
import com.example.game.vehicle.VehicleInstance
import com.example.game.world.WorldManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Phase 3.3.4-R10 Regression Suite — Driving HUD & GPS Layout Repair.
 *
 * Verifies:
 * 1. Portable cross-platform HUD specification parity (`hud_layout_specs.json`, `HUD_LAYOUT_SPEC.md`, `DrivingHudLayoutSpec`)
 * 2. Mathematical non-overlap of GPS banner, speedometer, minimap, utilities, EXIT, steering, and pedals across
 *    all Android screen sizes & aspect ratios (including Realme 12X 5G 20:9, 16:9 compact, 21:9 ultrawide, tablet, portrait)
 * 3. Full coverage across all 8 vehicle categories and all 4 driving camera modes (`CHASE_FAR`, `CHASE_CLOSE`, `COCKPIT`, `HOOD`)
 * 4. Always-visible waypoint distance on both GPS banner and minimap (road-graph route & off-road direct waypoint)
 * 5. Accidental button-press prevention (isolated EXIT, >=48dp touch targets, pedal/steer spacing) & simultaneous multi-touch input
 * 6. Build revision 24 (`PHASE-3.3.4-R10`), strictly offline manifest, 11 portable specs, and preservation of R1-R9 & 3.3.5-A
 */
class Phase334R10DrivingHudLayoutTest {

    private fun resolveRootFile(relativePath: String): File {
        val candidates = listOf(
            File(relativePath),
            File("..", relativePath),
            File("../..", relativePath)
        )
        return candidates.firstOrNull { it.exists() } ?: File(relativePath)
    }

    @Test
    fun portableHudLayoutSpecMatchesJsonAndMarkdownContract() {
        val specFile = resolveRootFile("app/src/main/assets/specs/hud_layout_specs.json")
        val mdFile = resolveRootFile("HUD_LAYOUT_SPEC.md")
        assertTrue("Missing portable hud_layout_specs.json", specFile.isFile)
        assertTrue("Missing HUD_LAYOUT_SPEC.md", mdFile.isFile)

        val jsonText = specFile.readText()
        val mdText = mdFile.readText()
        val spec = DrivingHudLayoutSpec.DEFAULT

        assertTrue(jsonText.contains("\"specId\": \"driving_hud_layout_v1\""))
        assertTrue(jsonText.contains("\"revision\": \"PHASE-3.3.4-R10\""))
        assertTrue(mdText.contains("driving_hud_layout_v1"))
        assertTrue(mdText.contains("Godot 4"))

        // Verify all 5 screen classes exist in JSON and Kotlin mirror
        for (screenClass in HudScreenClass.entries) {
            assertTrue("Missing screenClass ${screenClass.name} in JSON", jsonText.contains("\"${screenClass.name}\""))
            val prof = spec.screenProfiles[screenClass]
            assertNotNull("Missing profile for ${screenClass.name}", prof)
            assertTrue("Utility button must be >= 48dp for ${screenClass.name}", prof!!.utilityButtonSizeDp >= 48f)
            assertTrue("Exit button height must be >= 48dp for ${screenClass.name}", prof.exitHeightDp >= 48f)
            assertTrue("Horn button height must be >= 48dp for ${screenClass.name}", prof.hornHeightDp >= 48f)
            assertTrue("Drift width must be >= 48dp for ${screenClass.name}", prof.driftWidthDp >= 48f)
            assertTrue("Minimap diameter must be clearly visible (>= 70dp)", prof.minimapDiameterDp >= 70f)
        }

        // Verify all 4 camera modes exist in JSON and Kotlin mirror
        for (mode in VehicleCameraMode.entries) {
            assertTrue("Missing camera mode ${mode.name} in JSON", jsonText.contains("\"${mode.name}\""))
            assertNotNull("Missing camera adjustment for ${mode.name}", spec.cameraAdjustments[mode])
        }

        // Verify all 8 vehicle categories exist in JSON and Kotlin mirror
        assertEquals(8, VehicleCategory.entries.size)
        for (cat in VehicleCategory.entries) {
            assertTrue("Missing vehicle category ${cat.id} in JSON", jsonText.contains("\"${cat.id}\""))
            assertNotNull("Missing vehicle HUD profile for ${cat.id}", spec.vehicleProfiles[cat])
        }

        // Touch safety baseline
        assertEquals(48f, spec.touchSafety.minTouchTargetDp, 0.01f)
        assertTrue(spec.touchSafety.exitIsolatedFromPedals)
        assertTrue(spec.touchSafety.cameraLookRequireUnconsumed)
        assertTrue(spec.touchSafety.simultaneousMultiTouchSupported)
    }

    @Test
    fun zeroOverlapAcrossAndroidScreenSizesAndAspectRatios() {
        val spec = DrivingHudLayoutSpec.DEFAULT
        val viewports = listOf(
            "Compact 16:9 Tight Safe Area" to (560f to 320f),
            "Compact 16:9 Phone" to (640f to 360f),
            "Realme 12X 5G Safe Landscape (20:9)" to (740f to 356f),
            "Standard 20:9 Landscape" to (800f to 380f),
            "Ultrawide 21:9 Phone" to (900f to 380f),
            "Foldable Unfolded" to (760f to 620f),
            "Tablet Landscape" to (1080f to 680f),
            "Portrait / Split-Screen Fallback" to (360f to 640f)
        )

        var combinationsTested = 0
        for ((label, dims) in viewports) {
            val (w, h) = dims
            for (preset in DrivingControlPreset.entries) {
                for (manual in listOf(false, true)) {
                    for (contextual in listOf(false, true)) {
                        val layout = spec.computeLayout(
                            safeWidthDp = w,
                            safeHeightDp = h,
                            category = VehicleCategory.SPORTS_CAR,
                            cameraMode = VehicleCameraMode.CHASE_FAR,
                            controlPreset = preset,
                            manualTransmission = manual,
                            hasActiveGps = true,
                            hasContextualActionPill = contextual
                        )
                        val violations = layout.validateNonOverlap()
                        assertTrue(
                            "HUD overlap on $label (${w}x${h}) preset=$preset manual=$manual ctx=$contextual: $violations",
                            violations.isEmpty()
                        )
                        val gps = layout.gpsBannerRect
                        assertNotNull("GPS banner must remain visible on $label (${w}x${h})", gps)
                        assertTrue(
                            "GPS banner must have usable width >= 150dp on $label (got ${gps!!.width})",
                            gps.width >= 150f
                        )
                        assertTrue(
                            "Speedometer must remain clearly visible (>= 150dp wide) on $label",
                            layout.speedometerRect.width >= 150f
                        )
                        assertTrue(
                            "Minimap must remain clearly visible (>= 74dp) on $label",
                            layout.minimapRect.width >= 74f && layout.minimapRect.height >= 74f
                        )
                        assertTrue(
                            "Minimap waypoint distance chip must be clearly visible on $label",
                            layout.minimapDistanceChipRect.height >= 20f
                        )
                        combinationsTested++
                    }
                }
            }
        }
        assertEquals(viewports.size * 4 * 2 * 2, combinationsTested)
    }

    @Test
    fun allEightVehicleCategoriesAndFourCameraModesVerified() {
        val spec = DrivingHudLayoutSpec.DEFAULT
        val world = WorldManager()
        val physics = PhysicsSystem(
            solidColliders = world.solidColliders,
            walkableSurfaces = world.walkableSurfaces,
            terrain = world.terrain,
            spatialGrid = world.spatialGrid
        )
        val camMgr = VehicleCameraManager()
        val testViewports = listOf(740f to 356f, 600f to 336f, 1040f to 640f)

        assertEquals(8, VehicleCategory.entries.size)
        assertEquals(4, VehicleCameraMode.entries.size)

        for (cat in VehicleCategory.entries) {
            val vp = spec.vehicleProfileFor(cat)
            if (cat == VehicleCategory.BICYCLE) {
                assertFalse("Bicycle must not report engine", vp.hasEngine)
                assertFalse("Bicycle must not show manual shift buttons", vp.supportsManualTransmission)
                assertEquals("PEDAL", spec.accelLabelFor(cat, VehicleEngineState.HUMAN_POWERED))
                assertEquals("BELL", vp.hornLabel)
                assertTrue(vp.usesCadenceBar)
            } else {
                assertTrue("${cat.id} must report engine", vp.hasEngine)
                assertTrue("${cat.id} must support manual shifts", vp.supportsManualTransmission)
                assertEquals("GAS", spec.accelLabelFor(cat, VehicleEngineState.RUNNING))
                assertEquals("OFF", spec.accelLabelFor(cat, VehicleEngineState.OFF))
                assertEquals("DEAD", spec.accelLabelFor(cat, VehicleEngineState.DISABLED))
                assertEquals("HORN", vp.hornLabel)
            }

            val spawnPos = Vec3(0f, world.terrain.sampleBaseTerrainHeight(0f, 0f), 0f)
            val vehicle = VehicleInstance(
                id = "test_hud_${cat.id}",
                category = cat,
                spawnPosition = spawnPos,
                spawnYawDeg = 0f,
                spawnDistrictName = "Sunset District"
            )

            for (camMode in VehicleCameraMode.entries) {
                camMgr.snapToVehicle(vehicle, camMode)
                camMgr.update(vehicle, 0f, 0f, 1.0f, false, physics, 1f / 60f)
                assertFalse("Camera position NaN for ${cat.id} / $camMode", camMgr.eyePosition.x.isNaN() || camMgr.eyePosition.y.isNaN())
                assertTrue("Camera FOV must be valid for ${cat.id} / $camMode", camMgr.currentFovDeg in 45f..85f)

                val camAdj = spec.cameraAdjustmentFor(camMode)
                val expectCompactGps = camMode == VehicleCameraMode.COCKPIT || camMode == VehicleCameraMode.HOOD
                assertEquals(expectCompactGps, camAdj.compactGpsBanner)

                for ((w, h) in testViewports) {
                    val layout = spec.computeLayout(
                        safeWidthDp = w,
                        safeHeightDp = h,
                        category = cat,
                        cameraMode = camMode,
                        controlPreset = DrivingControlPreset.BUTTONS,
                        manualTransmission = true,
                        hasActiveGps = true,
                        hasContextualActionPill = true
                    )
                    val violations = layout.validateNonOverlap()
                    assertTrue(
                        "Layout violation for ${cat.id} in $camMode at ${w}x${h}: $violations",
                        violations.isEmpty()
                    )
                    if (expectCompactGps) {
                        assertTrue(
                            "Cockpit/Hood GPS height must stay sleek (<= 40dp), got ${layout.gpsBannerRect?.height}",
                            (layout.gpsBannerRect?.height ?: 0f) <= 40f
                        )
                    }
                    assertTrue(
                        "Central viewport clearance must remain open for ${cat.id}/$camMode (ratio=${layout.centerClearHeightRatio})",
                        layout.centerClearHeightRatio >= camAdj.centerClearanceRatioMin
                    )
                }
            }
        }
    }

    @Test
    fun gpsBannerAndMinimapWaypointDistanceVisibilityAcrossRoadAndOffRoadRoutes() {
        val spec = DrivingHudLayoutSpec.DEFAULT
        val world = WorldManager()

        // 1. Live road-graph GPS route (Sunset -> Downtown)
        val route = world.roadNetwork.computeRoute(Vec3(0f, 0f, 0f), Vec3(140f, 0f, -150f))
        assertNotNull("Expected valid road route between Sunset and Downtown", route)
        val roadDisplay = spec.resolveGpsDisplay(
            navTurnInstruction = route!!.formatInstruction(),
            navRemainingRoadMeters = route.totalDistanceMeters.toInt(),
            waypointLabel = "Downtown Tower",
            waypointDistanceMeters = 205f,
            waypointRelativeBearingDeg = 38f
        )
        assertNotNull(roadDisplay)
        assertFalse(roadDisplay!!.isDirectWaypoint)
        assertTrue(roadDisplay.primaryText.isNotBlank())
        assertNotNull("Road GPS must display clear distance", roadDisplay.distanceText)
        assertTrue(roadDisplay.distanceText!!.endsWith("m") || roadDisplay.distanceText!!.endsWith("km"))

        // 2. Long distance formatting (>= 1000m -> km)
        assertEquals("340m", spec.formatDistanceMeters(340))
        assertEquals("1.2km", spec.formatDistanceMeters(1200))

        // 3. Off-road direct waypoint fallback (when road route is null)
        val offRoadDisplay = spec.resolveGpsDisplay(
            navTurnInstruction = null,
            navRemainingRoadMeters = null,
            waypointLabel = "Golden Sands Beach",
            waypointDistanceMeters = 186.4f,
            waypointRelativeBearingDeg = -42f
        )
        assertNotNull("Off-road waypoint must still surface distance in Driving HUD", offRoadDisplay)
        assertTrue(offRoadDisplay!!.isDirectWaypoint)
        assertEquals("GOLDEN SANDS BEACH", offRoadDisplay.primaryText)
        assertEquals("186m", offRoadDisplay.distanceText)
        assertEquals(-42f, offRoadDisplay.relativeBearingDeg)

        // 4. No active GPS/waypoint -> cleanly hidden
        val none = spec.resolveGpsDisplay(null, null, null, null, null)
        assertNull(none)
    }

    @Test
    fun touchSafetyAccidentalPressPreventionAndSimultaneousMultiTouch() {
        val spec = DrivingHudLayoutSpec.DEFAULT

        // 1. Accidental EXIT press prevention & vertical dead-zone on Realme 12X 5G + Compact screens
        for ((w, h) in listOf(740f to 356f, 600f to 336f, 900f to 380f)) {
            for (preset in DrivingControlPreset.entries) {
                val layout = spec.computeLayout(
                    safeWidthDp = w,
                    safeHeightDp = h,
                    category = VehicleCategory.MOTORCYCLE,
                    cameraMode = VehicleCameraMode.CHASE_FAR,
                    controlPreset = preset,
                    manualTransmission = true,
                    hasActiveGps = true,
                    hasContextualActionPill = true
                )
                assertTrue(
                    "EXIT must be isolated horizontally from Bottom-Right pedals (${layout.exitClusterRect} vs ${layout.pedalClusterRect})",
                    layout.exitClusterRect.right < layout.pedalClusterRect.left - 40f
                )
                val exitSteerVerticalGap = layout.steeringRect.top - layout.exitClusterRect.bottom
                assertTrue(
                    "EXIT must stay >= 28dp above Bottom-Left steering on ${w}x${h} preset=$preset (got $exitSteerVerticalGap dp)",
                    exitSteerVerticalGap >= spec.touchSafety.exitMinVerticalClearanceFromSteeringDp - 0.1f
                )
                assertTrue(
                    "Horn/Manual shift row must stay offset away from right edge of GAS pedal",
                    layout.hornShiftRect.bottom <= layout.pedalClusterRect.top - 8f
                )
            }
        }

        // 2. Simultaneous multi-touch input verification via VehicleInputManager
        val input = VehicleInputManager()
        input.setSteerLeftHeld(true)
        input.setThrottle(1.0f)
        input.setHornHeld(true)
        input.addCameraLookDelta(18.5f, -6.0f)

        val frame1 = input.consumeFrameInput()
        assertEquals(1.0f, frame1.command.steer, 0.001f)
        assertEquals(1.0f, frame1.command.throttle, 0.001f)
        assertTrue(frame1.hornHeld)
        assertTrue(frame1.hornJustPressed)
        assertEquals(18.5f, frame1.cameraLookYawDelta, 0.001f)
        assertEquals(-6.0f, frame1.cameraLookPitchDelta, 0.001f)

        // Transition simultaneously to Right Steer + Brake + Handbrake + Camera Switch
        input.setSteerLeftHeld(false)
        input.setSteerRightHeld(true)
        input.setThrottle(0f)
        input.setBrakeReverse(1.0f)
        input.setHandbrake(true)
        input.setHornHeld(false)
        input.triggerCameraSwitch()

        val frame2 = input.consumeFrameInput()
        assertEquals(-1.0f, frame2.command.steer, 0.001f)
        assertEquals(0f, frame2.command.throttle, 0.001f)
        assertEquals(1.0f, frame2.command.brakeReverse, 0.001f)
        assertTrue(frame2.command.handbrake)
        assertFalse(frame2.hornHeld)
        assertTrue(frame2.switchCameraPressed)

        // Reset clears all held/latched states safely
        input.resetAll()
        val frame3 = input.consumeFrameInput()
        assertEquals(0f, frame3.command.steer, 0.001f)
        assertEquals(0f, frame3.command.throttle, 0.001f)
        assertEquals(0f, frame3.command.brakeReverse, 0.001f)
        assertFalse(frame3.command.handbrake)
        assertFalse(frame3.switchCameraPressed)
    }

    @Test
    fun buildRevision24OfflineComplianceAndPreservationOfR1ToR9And335A() {
        assertTrue("versionCode must be >= 24", BuildConfig.VERSION_CODE >= 24)
        assertTrue("versionName must stay in 3.3.x lineage", BuildConfig.VERSION_NAME.startsWith("3.3."))
        assertTrue("BUILD_REVISION must stay in PHASE-3.3.x lineage", BuildConfig.BUILD_REVISION.startsWith("PHASE-3.3."))

        val manifest = resolveRootFile("app/src/main/AndroidManifest.xml").readText()
        assertFalse("App must remain strictly offline (no INTERNET permission)", manifest.contains("android.permission.INTERNET"))

        // All 11 portable cross-platform specs & 11-repo roadmap preserved
        val requiredSpecs = listOf(
            "app/src/main/assets/specs/vehicle_collision_specs.json",
            "app/src/main/assets/specs/motorcycle_physics_spec.json",
            "app/src/main/assets/specs/vehicle_impact_specs.json",
            "app/src/main/assets/specs/pedestrian_collision_specs.json",
            "app/src/main/assets/specs/vehicle_health_recovery_specs.json",
            "app/src/main/assets/specs/character_footstep_audio_specs.json",
            "app/src/main/assets/specs/performance_stability_specs.json",
            "app/src/main/assets/specs/npc_voice_dialogue_specs.json",
            "app/src/main/assets/specs/vehicle_stability_specs.json",
            "app/src/main/assets/specs/environment_collision_specs.json",
            "app/src/main/assets/specs/hud_layout_specs.json"
        )
        for (path in requiredSpecs) {
            assertTrue("Missing portable spec: $path", resolveRootFile(path).isFile)
        }
        assertTrue(resolveRootFile("REPOSITORY_INTEGRATION_TRACKER.md").isFile)

        // Verify DrivingHudOverlay uses safe camera-pad requireUnconsumed = true and preserves Phase 3.3.5-A compact HUD
        val drivingHudSrc = resolveRootFile("app/src/main/java/com/example/game/ui/DrivingHudOverlay.kt").readText()
        assertTrue("Camera orbit pad must require unconsumed down events", drivingHudSrc.contains("awaitFirstDown(requireUnconsumed = true)"))
        assertTrue("Driving HUD must use BoxWithConstraints responsive layout", drivingHudSrc.contains("BoxWithConstraints"))
        assertTrue("Driving HUD must render minimap distance chip", drivingHudSrc.contains("driving_minimap_distance_chip"))

        val onFootHudSrc = resolveRootFile("app/src/main/java/com/example/game/ui/HudOverlay.kt").readText()
        assertTrue("Phase 3.3.5-A compact 52dp NPC message button must be preserved", onFootHudSrc.contains("npc_interact_button"))
    }
}
