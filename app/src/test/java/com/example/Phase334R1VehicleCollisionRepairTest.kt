package com.example

import com.example.game.core.GameManager
import com.example.game.gltf.GltfLoadResult
import com.example.game.gltf.GltfLoader
import com.example.game.input.InputSnapshot
import com.example.game.math.MathUtil
import com.example.game.math.Vec3
import com.example.game.physics.OrientedBoxCollider
import com.example.game.physics.PhysicsSystem
import com.example.game.physics.VehicleCollisionSpecs
import com.example.game.player.PlayerController
import com.example.game.settings.CameraShoulderOffset
import com.example.game.vehicle.VehicleCategory
import com.example.game.vehicle.VehicleEnterExitPhase
import com.example.game.vehicle.VehicleInstance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Focused Phase 3.3.4-R1 pure-JVM regression suite validating player-to-vehicle collision repair:
 * 1. All 8 vehicle models (including parked sedans & SUVs) block walking, sprinting (anti-tunneling),
 *    crouching, and jumping across cardinal & rotated yaw orientations with zero interior penetration.
 * 2. Tall vehicles (SUV, Pickup, Delivery Van) block across the entire jump arc, while lower vehicles
 *    (Sports Car, Luxury Sedan, Hatchback, Motorcycle, Bicycle) block horizontally below roofline and
 *    support clean roof standing when jumped onto.
 * 3. Live parked world fleet & autonomous traffic vehicles block on-foot movement inside GameManager.
 * 4. Intentional vehicle entry & safe exit placement are preserved across all 8 vehicle types,
 *    including tight multi-vehicle parking scenarios and on-foot save restoration.
 * 5. Portable cross-platform collision specification (`vehicle_collision_specs.json`) matches runtime
 *    specs 1:1 and encloses actual 3D GLB chassis/wheel/bumper geometry for all 8 vehicle models.
 * 6. Preserves Phase 3.3.4-O1/O2 MeshOptimizer GLBs, offline zero-INTERNET guarantee, and BuildConfig revision.
 */
class Phase334R1VehicleCollisionRepairTest {

    private fun resolveAssetFile(relativeAssetPath: String): File {
        val candidates = listOf(
            File("src/main/assets/$relativeAssetPath"),
            File("app/src/main/assets/$relativeAssetPath")
        )
        return candidates.firstOrNull { it.isFile }
            ?: error("Asset file not found: $relativeAssetPath (cwd=${File(".").absolutePath})")
    }

    private fun assetProvider(): (String) -> ByteArray? = { path ->
        val candidates = listOf(
            File("src/main/assets/$path"),
            File("app/src/main/assets/$path")
        )
        candidates.firstOrNull { it.isFile }?.readBytes()
    }

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun moveInput(
        moveX: Float = 0f,
        moveY: Float = 0f,
        sprintHeld: Boolean = false,
        jumpPressed: Boolean = false,
        crouchToggled: Boolean = false
    ): InputSnapshot = InputSnapshot(
        moveX = moveX,
        moveY = moveY,
        lookDeltaX = 0f,
        lookDeltaY = 0f,
        zoomDelta = 0f,
        sprintHeld = sprintHeld,
        jumpPressed = jumpPressed,
        crouchToggled = crouchToggled,
        cameraResetRequested = false
    )

    private fun createFlatPhysics(): PhysicsSystem = PhysicsSystem(
        worldHalfExtent = 200f,
        solidColliders = emptyList(),
        walkableSurfaces = emptyList(),
        terrain = null,
        spatialGrid = null
    )

    private fun makeVehicle(category: VehicleCategory, x: Float, z: Float, yawDeg: Float): VehicleInstance =
        VehicleInstance(
            id = "test_${category.id}_${yawDeg.toInt()}",
            category = category,
            spawnPosition = Vec3(x, 0f, z),
            spawnYawDeg = yawDeg,
            spawnDistrictName = "Test District"
        )

    private fun assertOutsideVehicleInterior(
        context: String,
        pos: Vec3,
        box: OrientedBoxCollider,
        radius: Float = PlayerController.RADIUS
    ) {
        val belowRoof = pos.y < box.maxY - VehicleCollisionSpecs.ROOF_LANDING_TOLERANCE - 0.01f
        if (belowRoof) {
            val clearance = box.signedClearanceXZ(pos.x, pos.z, radius)
            assertTrue(
                "$context: player penetrated vehicle '${box.id}' interior! pos=$pos clearance=$clearance (y=${pos.y}, boxMaxY=${box.maxY})",
                clearance >= -0.015f
            )
        }
    }

    @Test
    fun allEightVehicleModelsBlockWalkingSprintingAndCrouchingFromAllDirectionsAndYaws() {
        val physics = createFlatPhysics()
        val testYaws = listOf(0f, 45f, 90f, 135f, 225f)

        for (category in VehicleCategory.entries) {
            val profile = VehicleCollisionSpecs.forCategory(category)
            for (yaw in testYaws) {
                val veh = makeVehicle(category, x = 0f, z = 0f, yawDeg = yaw)
                val box = VehicleCollisionSpecs.buildCollider(veh)
                val boxes = listOf(box)

                // Approach from 4 vehicle-relative sides: +X (driver), -X (passenger), +Z (front), -Z (rear)
                val approaches = listOf(
                    Triple("driver_side", profile.halfWidth + 2.2f, 0f),
                    Triple("passenger_side", -(profile.halfWidth + 2.2f), 0f),
                    Triple("front_bumper", 0f, profile.halfLength + 2.2f),
                    Triple("rear_bumper", 0f, -(profile.halfLength + 2.2f))
                )

                for ((sideName, localStartX, localStartZ) in approaches) {
                    val startWorldX = box.centerX + localStartX * box.cosYaw + localStartZ * box.sinYaw
                    val startWorldZ = box.centerZ - localStartX * box.sinYaw + localStartZ * box.cosYaw
                    val dirToCenterX = box.centerX - startWorldX
                    val dirToCenterZ = box.centerZ - startWorldZ
                    val camYawTowardCar = MathUtil.atan2Deg(dirToCenterX, dirToCenterZ)

                    // Test 3 movement modes: Walk, Sprint (at worst-case dt=0.05s anti-tunneling!), Crouch
                    val modes = listOf(
                        Triple("walk", moveInput(moveY = 0.42f), 1f / 60f),
                        Triple("sprint_low_fps", moveInput(moveY = 1.0f, sprintHeld = true), 0.05f),
                        Triple("crouch", moveInput(moveY = 0.9f), 1f / 30f)
                    )

                    for ((modeName, inputSnap, dt) in modes) {
                        val player = PlayerController()
                        player.restoreState(
                            pos = Vec3(startWorldX, 0f, startWorldZ),
                            yaw = camYawTowardCar,
                            savedHealth = 100f,
                            savedStamina = 100f,
                            savedCrouch = (modeName == "crouch"),
                            savedPlaytime = 0f,
                            savedDistance = 0f
                        )

                        val steps = if (dt >= 0.045f) 40 else 90
                        var touchedBoundary = false
                        repeat(steps) {
                            player.update(
                                input = inputSnap,
                                cameraYawDeg = camYawTowardCar,
                                controlSensitivity = 1f,
                                physics = physics,
                                dt = dt,
                                vehicleColliders = boxes
                            )
                            assertOutsideVehicleInterior(
                                context = "${category.id} yaw=$yaw $sideName $modeName",
                                pos = player.position,
                                box = box
                            )
                            if (box.signedClearanceXZ(player.position.x, player.position.z, PlayerController.RADIUS) < 0.08f) {
                                touchedBoundary = true
                            }
                        }
                        assertTrue(
                            "${category.id} yaw=$yaw $sideName $modeName should reach and stop cleanly at outer boundary",
                            touchedBoundary
                        )
                        // Ensure player never tunneled out the far side of the vehicle
                        val finalLocalX = box.worldToLocalX(player.position.x, player.position.z)
                        val finalLocalZ = box.worldToLocalZ(player.position.x, player.position.z)
                        if (abs(localStartX) > 0.1f) {
                            assertTrue(
                                "${category.id} yaw=$yaw $sideName $modeName tunneled across X! start=$localStartX final=$finalLocalX",
                                finalLocalX * localStartX > 0f
                            )
                        } else {
                            assertTrue(
                                "${category.id} yaw=$yaw $sideName $modeName tunneled across Z! start=$localStartZ final=$finalLocalZ",
                                finalLocalZ * localStartZ > 0f
                            )
                        }
                    }
                }
            }
        }
    }

    @Test
    fun jumpingAgainstAllEightVehiclesNeverPenetratesCabinAndSupportsRoofStanding() {
        val physics = createFlatPhysics()

        for (category in VehicleCategory.entries) {
            val profile = VehicleCollisionSpecs.forCategory(category)
            val veh = makeVehicle(category, x = 0f, z = 0f, yawDeg = 0f)
            val box = VehicleCollisionSpecs.buildCollider(veh)
            val boxes = listOf(box)

            // Start 1.1m from driver side and sprint-jump straight toward vehicle center
            val startX = profile.halfWidth + PlayerController.RADIUS + 1.1f
            val player = PlayerController()
            player.restoreState(
                pos = Vec3(startX, 0f, 0f),
                yaw = -90f,
                savedHealth = 100f,
                savedStamina = 100f,
                savedCrouch = false,
                savedPlaytime = 0f,
                savedDistance = 0f
            )

            var stoodOnRoof = false
            for (frame in 0 until 120) {
                val jumpNow = (frame == 8 || frame == 55)
                player.update(
                    input = moveInput(moveY = 1.0f, sprintHeld = true, jumpPressed = jumpNow),
                    cameraYawDeg = -90f,
                    controlSensitivity = 1f,
                    physics = physics,
                    dt = 1f / 60f,
                    vehicleColliders = boxes
                )
                assertOutsideVehicleInterior(
                    context = "jump_${category.id}_frame_$frame",
                    pos = player.position,
                    box = box
                )
                if (player.grounded && player.position.y >= box.maxY - 0.05f &&
                    box.intersectsCircleXZ(player.position.x, player.position.z, PlayerController.RADIUS)
                ) {
                    stoodOnRoof = true
                }
            }

            // Tall vehicles (SUV 1.91m, Pickup 1.88m, Delivery Van 2.26m) exceed jump apex (~1.49m):
            // player must remain blocked horizontally outside the vehicle and never enter the cabin!
            if (profile.height > 1.75f) {
                assertFalse(
                    "Tall vehicle ${category.id} (${profile.height}m) should not be jumped onto from flat ground",
                    stoodOnRoof
                )
                assertTrue(
                    "Player must remain outside tall ${category.id} side after jump attempts",
                    player.position.x >= profile.halfWidth + PlayerController.RADIUS - 0.02f
                )
            }
        }

        // Explicitly verify jumping onto a lower sports car roof lands cleanly ON TOP (y == 1.26m) without sinking inside
        val sportsCar = makeVehicle(VehicleCategory.SPORTS_CAR, x = 0f, z = 0f, yawDeg = 0f)
        val sportsBox = VehicleCollisionSpecs.buildCollider(sportsCar)
        val roofJumper = PlayerController()
        roofJumper.restoreState(
            pos = Vec3(sportsBox.halfWidth + PlayerController.RADIUS + 0.15f, 0f, 0f),
            yaw = -90f,
            savedHealth = 100f,
            savedStamina = 100f,
            savedCrouch = false,
            savedPlaytime = 0f,
            savedDistance = 0f
        )
        var landedOnSportsRoof = false
        for (frame in 0 until 90) {
            roofJumper.update(
                input = moveInput(moveY = 1.0f, jumpPressed = (frame == 1)),
                cameraYawDeg = -90f,
                controlSensitivity = 1f,
                physics = physics,
                dt = 1f / 60f,
                vehicleColliders = listOf(sportsBox)
            )
            assertOutsideVehicleInterior("sports_roof_jump_f$frame", roofJumper.position, sportsBox)
            if (roofJumper.grounded && abs(roofJumper.position.y - sportsBox.maxY) < 0.05f) {
                landedOnSportsRoof = true
            }
        }
        assertTrue("Jumping onto low sports car should cleanly support player on roof", landedOnSportsRoof)
    }

    @Test
    fun liveGameManagerParkedSedanSuvAndTrafficVehiclesBlockOnFootPlayer() {
        val tmpDir = Files.createTempDirectory("pi_p334r1_gm_").toFile()
        try {
            val gm = GameManager(
                storageDir = tmpDir,
                assetBytesProvider = assetProvider(),
                enableAudioHardware = false
            )
            gm.startNewGame()

            // Verify default new-game spawn does not overlap any parked vehicle
            for (v in gm.vehicleManager.vehicles) {
                val box = VehicleCollisionSpecs.buildCollider(v)
                assertTrue(
                    "Default spawn overlaps parked vehicle ${v.id}",
                    box.signedClearanceXZ(gm.playerController.position.x, gm.playerController.position.z, PlayerController.RADIUS) > 0.05f
                )
            }

            // Directly reproduce the Realme 12X 5G field report: walk & sprint into a parked Luxury Sedan and parked SUV
            val parkedSedan = gm.vehicleManager.vehicles.first { it.category == VehicleCategory.LUXURY_SEDAN }
            val parkedSuv = gm.vehicleManager.vehicles.first { it.category == VehicleCategory.SUV }

            for (targetVehicle in listOf(parkedSedan, parkedSuv)) {
                val box = VehicleCollisionSpecs.buildCollider(targetVehicle)
                val startX = box.centerX + (box.halfWidth + 2.0f) * box.cosYaw
                val startZ = box.centerZ - (box.halfWidth + 2.0f) * box.sinYaw
                val startY = gm.worldManager.terrain.sampleGroundHeight(startX, startZ, targetVehicle.position.y)
                val towardYaw = MathUtil.atan2Deg(box.centerX - startX, box.centerZ - startZ)

                gm.playerController.restoreState(
                    pos = Vec3(startX, startY, startZ),
                    yaw = towardYaw,
                    savedHealth = 100f,
                    savedStamina = 100f,
                    savedCrouch = false,
                    savedPlaytime = 0f,
                    savedDistance = 0f
                )
                gm.cameraManager.restore(
                    yaw = towardYaw,
                    pitch = 12f,
                    playerPos = gm.playerController.position,
                    distance = 4.5f,
                    shoulderOffset = CameraShoulderOffset.CENTER
                )

                repeat(75) {
                    gm.inputManager.setTouchMove(0f, 1f)
                    gm.inputManager.setTouchSprintHeld(true)
                    gm.stepSimulation(1f / 30f)
                    assertOutsideVehicleInterior(
                        context = "live_parked_${targetVehicle.id}",
                        pos = gm.playerController.position,
                        box = box
                    )
                }
                gm.inputManager.resetAll()
            }

            // Also verify autonomous traffic vehicles block on-foot player inside GameManager
            val trafficVeh = gm.trafficManager.activeTrafficVehicles.firstOrNull()
            assertNotNull("Expected active autonomous traffic vehicle for collision verification", trafficVeh)
            val tv = trafficVeh!!
            val tBox = VehicleCollisionSpecs.buildCollider(tv)
            // Place player directly at the traffic vehicle's current center and step once -> must immediately push out!
            gm.playerController.restoreState(
                pos = Vec3(tBox.centerX, tv.position.y, tBox.centerZ),
                yaw = 0f,
                savedHealth = 100f,
                savedStamina = 100f,
                savedCrouch = false,
                savedPlaytime = 0f,
                savedDistance = 0f
            )
            gm.stepSimulation(1f / 60f)
            val updatedBox = VehicleCollisionSpecs.buildCollider(tv)
            assertOutsideVehicleInterior("live_traffic_${tv.id}", gm.playerController.position, updatedBox)
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    @Test
    fun intentionalVehicleEntryAndSafeExitPreservedAcrossAllEightCategoriesIncludingTightParking() {
        val tmpDir = Files.createTempDirectory("pi_p334r1_enter_exit_").toFile()
        try {
            val gm = GameManager(
                storageDir = tmpDir,
                assetBytesProvider = assetProvider(),
                enableAudioHardware = false
            )
            gm.startNewGame()

            // Test entering from right against the collision boundary and safely exiting for ALL 8 categories
            for (category in VehicleCategory.entries) {
                val target = gm.vehicleManager.vehicles.first { it.category == category }
                val box = VehicleCollisionSpecs.buildCollider(target)
                val touchDist = box.halfWidth + PlayerController.RADIUS + 0.04f
                val approachX = box.centerX + touchDist * box.cosYaw
                val approachZ = box.centerZ - touchDist * box.sinYaw
                val approachY = gm.worldManager.terrain.sampleGroundHeight(approachX, approachZ, target.position.y)

                gm.playerController.restoreState(
                    pos = Vec3(approachX, approachY, approachZ),
                    yaw = target.yawDeg,
                    savedHealth = 100f,
                    savedStamina = 100f,
                    savedCrouch = false,
                    savedPlaytime = 0f,
                    savedDistance = 0f
                )

                // Standing flush against the collision boundary MUST still allow intentional entry
                val entered = gm.vehicleManager.tryEnterNearestVehicle(gm.playerController.position)
                assertNotNull("Expected entry from collision boundary of ${category.id}", entered)
                assertEquals(target.id, entered!!.id)

                // Advance through OPENING_DOOR -> ENTERING -> SEATED
                repeat(45) { gm.stepSimulation(1f / 60f) }
                assertTrue("Player must reach SEATED in ${category.id}", gm.vehicleManager.isSeatedDriving())
                assertEquals(VehicleEnterExitPhase.SEATED, gm.vehicleManager.controller.phase)

                // Exit vehicle cleanly
                gm.vehicleManager.requestExitActiveVehicle()
                repeat(45) { gm.stepSimulation(1f / 60f) }
                assertFalse("Player must exit ${category.id}", gm.vehicleManager.isInVehicle())
                assertEquals(VehicleEnterExitPhase.NONE, gm.vehicleManager.controller.phase)

                // Exit position MUST be strictly clear of the exited vehicle's OBB
                val exitedBox = VehicleCollisionSpecs.buildCollider(target)
                val exitClearance = exitedBox.signedClearanceXZ(
                    gm.playerController.position.x,
                    gm.playerController.position.z,
                    PlayerController.RADIUS
                )
                assertTrue(
                    "Exit position for ${category.id} overlapped its own OBB! clearance=$exitClearance",
                    exitClearance >= 0.0f
                )
            }

            // Tight parking test: block driver side (+X) with another SUV and verify exit picks passenger side/end clear of BOTH!
            val primarySedan = makeVehicle(VehicleCategory.LUXURY_SEDAN, x = 0f, z = 0f, yawDeg = 0f)
            val blockerSuv = makeVehicle(VehicleCategory.SUV, x = 2.15f, z = 0f, yawDeg = 0f)
            val safeExit = gm.vehicleManager.controller.findSafeExitPosition(
                vehicle = primarySedan,
                world = gm.worldManager,
                nearbyVehicles = listOf(primarySedan, blockerSuv)
            )
            val primaryBox = VehicleCollisionSpecs.buildCollider(primarySedan)
            val blockerBox = VehicleCollisionSpecs.buildCollider(blockerSuv)
            assertFalse(
                "Safe exit must not overlap exited sedan",
                primaryBox.intersectsCircleXZ(safeExit.x, safeExit.z, PlayerController.RADIUS)
            )
            assertFalse(
                "Safe exit must avoid adjacent parked SUV blocking driver door",
                blockerBox.intersectsCircleXZ(safeExit.x, safeExit.z, PlayerController.RADIUS)
            )

            // Save restoration recovery test: saving an on-foot position overlapping a parked sedan pushes player safely outside on Continue!
            val sedan = gm.vehicleManager.vehicles.first { it.category == VehicleCategory.LUXURY_SEDAN }
            val sedanBox = VehicleCollisionSpecs.buildCollider(sedan)
            gm.playerController.restoreState(
                pos = Vec3(sedanBox.centerX, sedan.position.y, sedanBox.centerZ),
                yaw = 0f,
                savedHealth = 95f,
                savedStamina = 80f,
                savedCrouch = false,
                savedPlaytime = 12f,
                savedDistance = 50f
            )
            assertTrue(gm.saveCurrentGame())
            assertTrue(gm.continueGame())
            assertOutsideVehicleInterior("restored_save_outside_sedan", gm.playerController.position, sedanBox)
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    @Test
    fun portableCollisionJsonMatchesRuntimeSpecsAndEnclosesAllEightVehicleGlbs() {
        val specFile = resolveAssetFile("specs/vehicle_collision_specs.json")
        val jsonText = specFile.readText()
        assertTrue("Expected schemaVersion 1 in portable collision JSON", jsonText.contains("\"schemaVersion\": 1"))
        assertTrue("Expected Godot coordinate convention note in JSON", jsonText.contains("Godot"))

        val vehicleBlockRegex = Regex(
            """\{\s*"id":\s*"([^"]+)"[\s\S]*?"halfWidth":\s*([0-9.\-]+)[\s\S]*?"halfLength":\s*([0-9.\-]+)[\s\S]*?"height":\s*([0-9.\-]+)[\s\S]*?"centerZ":\s*([0-9.\-]+)[\s\S]*?"minY":\s*([0-9.\-]+)[\s\S]*?"roofWalkable":\s*(true|false)[\s\S]*?"exitSideClearance":\s*([0-9.\-]+)[\s\S]*?"exitEndClearance":\s*([0-9.\-]+)\s*\}"""
        )
        val parsedIds = mutableSetOf<String>()
        for (match in vehicleBlockRegex.findAll(jsonText)) {
            val id = match.groupValues[1]
            parsedIds.add(id)
            val category = VehicleCategory.fromId(id)
            assertNotNull("Unknown category id in portable JSON: $id", category)
            val profile = VehicleCollisionSpecs.forCategory(category!!)
            assertEquals("halfWidth parity for $id", profile.halfWidth, match.groupValues[2].toFloat(), 1e-4f)
            assertEquals("halfLength parity for $id", profile.halfLength, match.groupValues[3].toFloat(), 1e-4f)
            assertEquals("height parity for $id", profile.height, match.groupValues[4].toFloat(), 1e-4f)
            assertEquals("centerZ parity for $id", profile.centerZ, match.groupValues[5].toFloat(), 1e-4f)
            assertEquals("minY parity for $id", profile.minY, match.groupValues[6].toFloat(), 1e-4f)
            assertEquals("roofWalkable parity for $id", profile.roofWalkable, match.groupValues[7].toBoolean())
            assertEquals("exitSideClearance parity for $id", profile.exitSideClearance, match.groupValues[8].toFloat(), 1e-4f)
            assertEquals("exitEndClearance parity for $id", profile.exitEndClearance, match.groupValues[9].toFloat(), 1e-4f)
        }
        assertEquals("Portable JSON must cover all 8 vehicle categories", 8, parsedIds.size)

        // Verify every GLB's actual main chassis, bumpers, and wheel meshes fit inside its portable OBB spec
        for (category in VehicleCategory.entries) {
            val profile = VehicleCollisionSpecs.forCategory(category)
            val bytes = resolveAssetFile(category.assetPath).readBytes()
            val loadRes = GltfLoader.loadGlb(bytes, category.assetPath)
            assertTrue("Failed to load ${category.assetPath}", loadRes is GltfLoadResult.Success)
            val asset = (loadRes as GltfLoadResult.Success).asset
            val nodeByName = asset.nodes.associateBy { it.name }

            var minZ = Float.POSITIVE_INFINITY
            var maxZ = Float.NEGATIVE_INFINITY
            var maxY = Float.NEGATIVE_INFINITY
            var chassisWheelMaxAbsX = 0f
            var totalMaxAbsX = 0f

            for (prim in asset.primitives) {
                val nodeTrans = nodeByName[prim.slotName]?.translation ?: floatArrayOf(0f, 0f, 0f)
                val pos = prim.positions
                var i = 0
                while (i + 2 < pos.size) {
                    val vx = pos[i] + nodeTrans[0]
                    val vy = pos[i + 1] + nodeTrans[1]
                    val vz = pos[i + 2] + nodeTrans[2]
                    minZ = min(minZ, vz)
                    maxZ = max(maxZ, vz)
                    maxY = max(maxY, vy)
                    totalMaxAbsX = max(totalMaxAbsX, abs(vx))
                    // Lower chassis, fenders & tires (below side-mirror stalk level) must sit inside halfWidth
                    if (vy <= 0.72f) {
                        chassisWheelMaxAbsX = max(chassisWheelMaxAbsX, abs(vx))
                    }
                    i += 3
                }
            }

            assertTrue(
                "${category.id} chassis+wheel maxAbsX=$chassisWheelMaxAbsX exceeds spec halfWidth=${profile.halfWidth}",
                chassisWheelMaxAbsX <= profile.halfWidth + 0.01f
            )
            assertTrue(
                "${category.id} mirror-inclusive maxAbsX=$totalMaxAbsX exceeds halfWidth + 0.16m (${profile.halfWidth + 0.16f})",
                totalMaxAbsX <= profile.halfWidth + 0.16f
            )
            assertTrue(
                "${category.id} rear bumper minZ=$minZ exceeds spec [${profile.centerZ - profile.halfLength}]",
                minZ >= profile.centerZ - profile.halfLength - 0.01f
            )
            assertTrue(
                "${category.id} front bumper maxZ=$maxZ exceeds spec [${profile.centerZ + profile.halfLength}]",
                maxZ <= profile.centerZ + profile.halfLength + 0.01f
            )
            assertTrue(
                "${category.id} roof maxY=$maxY exceeds spec height=${profile.height}",
                maxY <= profile.minY + profile.height + 0.01f
            )
        }
    }

    @Test
    fun meshOptimizerAssetsOfflineIntegrityAndBuildRevisionPreserved() {
        assertTrue("Build revision must remain in PHASE-3.3.4 line", BuildConfig.BUILD_REVISION.startsWith("PHASE-3.3.4"))
        assertTrue("Version code must be >= 14", BuildConfig.VERSION_CODE >= 14)

        // Verify Phase 3.3.4-O1 fountain and Phase 3.3.4-O2 optimized sports car GLBs remain untouched
        val fountainBytes = resolveAssetFile("models/environment/env_infinity_fountain.glb").readBytes()
        val sportsBytes = resolveAssetFile("models/vehicles/vehicle_sports_car.glb").readBytes()
        assertEquals(
            "env_infinity_fountain.glb must remain untouched from Phase 3.3.4-O1",
            "4429f0b57ac2919fce83a3a54e3b136f7bd5a0e02283999e3025383bd09e69fe",
            sha256Hex(fountainBytes)
        )
        assertEquals(
            "vehicle_sports_car.glb must remain untouched from Phase 3.3.4-O2",
            "6acf0f163409d9ebf2cace9b205083f6c332636b0a836135207f51f8da04bc29",
            sha256Hex(sportsBytes)
        )

        // Verify AndroidManifest still has zero INTERNET permission
        val manifestFile = listOf(File("src/main/AndroidManifest.xml"), File("app/src/main/AndroidManifest.xml"))
            .first { it.isFile }
        val manifest = manifestFile.readText()
        assertFalse("Offline app must not declare INTERNET permission", manifest.contains("android.permission.INTERNET"))
    }
}
