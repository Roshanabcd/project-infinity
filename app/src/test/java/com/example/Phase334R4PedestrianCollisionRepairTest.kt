package com.example

import com.example.game.input.InputSnapshot
import com.example.game.math.Vec3
import com.example.game.npc.NpcAppearanceCatalog
import com.example.game.npc.NpcBehaviorState
import com.example.game.npc.NpcEmotion
import com.example.game.npc.NpcInstance
import com.example.game.npc.NpcManager
import com.example.game.npc.NpcMemoryEventType
import com.example.game.npc.NpcPerceptionSnapshot
import com.example.game.physics.DynamicCapsuleCollider
import com.example.game.physics.OrientedBoxCollider
import com.example.game.physics.PedestrianAvoidanceVector
import com.example.game.physics.PedestrianCollisionSolver
import com.example.game.physics.PedestrianCollisionSpec
import com.example.game.physics.PedestrianImpactSeverity
import com.example.game.physics.PedestrianVehicleImpactResult
import com.example.game.physics.PhysicsSystem
import com.example.game.physics.VehicleCollisionSpecs
import com.example.game.physics.VehicleToVehicleCollisionSolver
import com.example.game.player.PlayerController
import com.example.game.settings.GameSettings
import com.example.game.traffic.TrafficManager
import com.example.game.vehicle.MotorcyclePhysicsSpec
import com.example.game.vehicle.VehicleCategory
import com.example.game.vehicle.VehicleControlCommand
import com.example.game.vehicle.VehicleInstance
import com.example.game.vehicle.VehicleManager
import com.example.game.vehicle.VehicleOccupancyState
import com.example.game.vehicle.VehiclePhysicsSystem
import com.example.game.world.DistrictId
import com.example.game.world.SpatialColliderGrid
import com.example.game.world.TerrainSystem
import com.example.game.world.WorldManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.security.MessageDigest
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Focused Phase 3.3.4-R4 regression tests verifying:
 * 1. Player-to-NPC solid collision during walking, sprinting, crouching, seated, and conversing states.
 * 2. Crowded NPC-to-NPC separation (56 dense pedestrians) via O(1) spatial hash with zero overlap & fast budget.
 * 3. Pedestrians blocked cleanly by buildings, walls, deep water, and all 8 parked vehicle OBBs (including wall-adjacent vehicles).
 * 4. Speed- and direction-dependent vehicle-to-NPC impact reactions (glancing, low, medium, high) + 210 km/h anti-tunneling.
 * 5. Grounded knockback velocity integration & smooth friction deceleration during RECOVER_IMPACT.
 * 6. Dynamic OBB/wall obstacle avoidance and smart unobstructed RECOVER_STUCK navigation recovery.
 * 7. Full mixed World + Vehicle + Traffic + NPC simulation stability & emotion/memory integration.
 * 8. Engine-independent JSON/Markdown spec 1:1 parity + Phase 3.3.4-R1/R2/R3 & MeshOptimizer preservation.
 */
class Phase334R4PedestrianCollisionRepairTest {

    private fun resolveAssetFile(relativePath: String): File = listOf(
        File("src/main/assets/$relativePath"),
        File("app/src/main/assets/$relativePath")
    ).first { it.isFile }

    private fun resolveRootFile(fileName: String): File = listOf(
        File(fileName),
        File("../$fileName")
    ).first { it.isFile }

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun spawnTestNpc(
        slot: Int,
        x: Float,
        z: Float,
        y: Float = 0f,
        yawDeg: Float = 0f
    ): NpcInstance {
        val npc = NpcInstance(slot)
        npc.activate(
            id = 5000 + slot,
            spawnSeed = 9001 + slot * 17,
            appearance = NpcAppearanceCatalog.presets[slot % NpcAppearanceCatalog.presets.size],
            spawnPos = Vec3(x, y, z),
            initialYawDeg = yawDeg,
            district = DistrictId.SUNSET_DISTRICT
        )
        return npc
    }

    private fun spawnTestVehicle(
        id: String,
        category: VehicleCategory,
        x: Float,
        z: Float,
        yawDeg: Float = 0f,
        speedMps: Float = 0f,
        y: Float = 0f
    ): VehicleInstance {
        val rad = Math.toRadians(yawDeg.toDouble())
        val vx = sin(rad).toFloat() * speedMps
        val vz = cos(rad).toFloat() * speedMps
        val v = VehicleInstance(
            id = id,
            category = category,
            spawnPosition = Vec3(x, y, z),
            spawnYawDeg = yawDeg,
            spawnDistrictName = "Sunset District"
        )
        v.velocity = Vec3(vx, 0f, vz)
        v.forwardSpeedMps = speedMps
        v.isOccupiedByPlayer = false
        return v
    }

    private fun distXZ(ax: Float, az: Float, bx: Float, bz: Float): Float {
        val dx = ax - bx
        val dz = az - bz
        return sqrt(dx * dx + dz * dz)
    }

    @Test
    fun playerToNpcCollisionBlocksWalkSprintCrouchAndProtectsSeatedConversingNpcs() {
        val world = WorldManager()
        val physics = PhysicsSystem(
            worldHalfExtent = WorldManager.WORLD_HALF_EXTENT,
            solidColliders = emptyList(),
            walkableSurfaces = emptyList()
        )
        val solver = PedestrianCollisionSolver(world)
        val spec = solver.spec
        val minSep = PlayerController.RADIUS + spec.pedestrianRadiusMeters // 0.38 + 0.36 = 0.74m

        // 1. Sprinting straight into a standing NPC at low FPS (dt = 0.05s) must never pass through
        val standingNpc = spawnTestNpc(0, x = 0f, z = 2.0f)
        val player = PlayerController()
        player.restoreState(Vec3(0f, 0f, 0f), yaw = 0f, 100f, 100f, false, 0f, 0f)
        val capScratch = ArrayList<DynamicCapsuleCollider>()
        val activeCaps = ArrayList<DynamicCapsuleCollider>()

        repeat(40) {
            val caps = solver.populatePlayerNearbyNpcColliders(player.position, listOf(standingNpc), activeCaps, capScratch)
            player.update(
                input = InputSnapshot(
                    moveX = 0f,
                    moveY = 1f,
                    lookDeltaX = 0f,
                    lookDeltaY = 0f,
                    zoomDelta = 0f,
                    sprintHeld = true,
                    jumpPressed = false,
                    crouchToggled = false,
                    cameraResetRequested = false
                ),
                cameraYawDeg = 0f,
                controlSensitivity = 1f,
                physics = physics,
                dt = 0.05f,
                npcColliders = caps
            )
            val resolved = solver.resolvePlayerVsNpcs(
                playerPos = player.position,
                playerVel = player.horizontalVelocity,
                playerRadius = PlayerController.RADIUS,
                playerHeight = player.currentHeight,
                pool = listOf(standingNpc),
                vehicles = emptyList(),
                physics = physics
            )
            player.applyExternalPositionCorrection(resolved)
            val d = distXZ(player.position.x, player.position.z, standingNpc.x, standingNpc.z)
            assertTrue(
                "Sprinting player must never overlap standing NPC (dist=$d, min=$minSep)",
                d >= minSep - 0.015f
            )
        }
        assertTrue(
            "Player must stay on approach side of standing NPC without tunneling through (pz=${player.position.z}, npcZ=${standingNpc.z})",
            player.position.z < standingNpc.z
        )

        // 2. Seated NPC on a bench acts as solid anchor (0.0m displacement) while player slides around
        val seatedNpc = spawnTestNpc(1, x = 10f, z = 12f)
        seatedNpc.transitionState(NpcBehaviorState.SIT, 15f)
        player.restoreState(Vec3(10f, 0f, 10f), yaw = 0f, 100f, 100f, false, 0f, 0f)
        repeat(35) {
            val caps = solver.populatePlayerNearbyNpcColliders(player.position, listOf(seatedNpc), activeCaps, capScratch)
            player.update(
                input = InputSnapshot(
                    moveX = 0.15f,
                    moveY = 1f,
                    lookDeltaX = 0f,
                    lookDeltaY = 0f,
                    zoomDelta = 0f,
                    sprintHeld = false,
                    jumpPressed = false,
                    crouchToggled = false,
                    cameraResetRequested = false
                ),
                cameraYawDeg = 0f,
                controlSensitivity = 1f,
                physics = physics,
                dt = 1f / 60f,
                npcColliders = caps
            )
            val resolved = solver.resolvePlayerVsNpcs(
                playerPos = player.position,
                playerVel = player.horizontalVelocity,
                playerRadius = PlayerController.RADIUS,
                playerHeight = player.currentHeight,
                pool = listOf(seatedNpc),
                vehicles = emptyList(),
                physics = physics
            )
            player.applyExternalPositionCorrection(resolved)
            val d = distXZ(player.position.x, player.position.z, seatedNpc.x, seatedNpc.z)
            assertTrue("Player must never overlap seated NPC (dist=$d)", d >= minSep - 0.015f)
        }
        assertEquals("Seated NPC must stay anchored at bench X", 10f, seatedNpc.x, 0.001f)
        assertEquals("Seated NPC must stay anchored at bench Z", 12f, seatedNpc.z, 0.001f)

        // 3. Conversing NPC also remains anchored & never overlaps crouching player
        val talkingNpc = spawnTestNpc(2, x = -10f, z = -8f)
        talkingNpc.pauseActivityForConversation()
        player.restoreState(Vec3(-10f, 0f, -10f), yaw = 0f, 100f, 100f, savedCrouch = true, 0f, 0f)
        repeat(30) {
            val caps = solver.populatePlayerNearbyNpcColliders(player.position, listOf(talkingNpc), activeCaps, capScratch)
            player.update(
                input = InputSnapshot(
                    moveX = 0f,
                    moveY = 1f,
                    lookDeltaX = 0f,
                    lookDeltaY = 0f,
                    zoomDelta = 0f,
                    sprintHeld = false,
                    jumpPressed = false,
                    crouchToggled = false,
                    cameraResetRequested = false
                ),
                cameraYawDeg = 0f,
                controlSensitivity = 1f,
                physics = physics,
                dt = 1f / 60f,
                npcColliders = caps
            )
            val d = distXZ(player.position.x, player.position.z, talkingNpc.x, talkingNpc.z)
            assertTrue("Crouching player must never overlap conversing NPC (dist=$d)", d >= minSep - 0.015f)
        }
        assertEquals("Conversing NPC must stay anchored X", -10f, talkingNpc.x, 0.001f)
        assertEquals("Conversing NPC must stay anchored Z", -8f, talkingNpc.z, 0.001f)
    }

    @Test
    fun crowded56NpcSpatialHashSeparationPreventsOverlapAndRunsEfficiently() {
        val world = WorldManager()
        val solver = PedestrianCollisionSolver(world)
        val minSep = solver.spec.minNpcNpcSeparationMeters // 0.72m

        // Pack 56 active pedestrians densely in a 5m x 5m plaza cluster on clear open ground
        val base = world.findNearestSafePosition(Vec3(0f, 0f, 0f))
        val pool = List(56) { i ->
            val col = i % 8
            val row = i / 8
            // Deliberately spawn overlapping (0.35m apart < 0.72m!)
            spawnTestNpc(
                slot = i,
                x = base.x + (col - 3.5f) * 0.35f,
                z = base.z + (row - 3.5f) * 0.35f,
                y = base.y
            )
        }

        // Resolve crowd across 25 frames and verify convergence & mobile performance
        var totalSolveMs = 0f
        repeat(25) {
            solver.resolveCrowdedNpcCollisions(pool, emptyList(), 1f / 60f)
            totalSolveMs += solver.lastSolveTimeMs
        }
        val avgSolveMs = totalSolveMs / 25f

        var overlappingPairs = 0
        var minObservedDist = Float.MAX_VALUE
        for (i in pool.indices) {
            val a = pool[i]
            assertTrue("NPC $i position must stay finite", a.x.isFinite() && a.y.isFinite() && a.z.isFinite())
            for (j in i + 1 until pool.size) {
                val b = pool[j]
                val d = distXZ(a.x, a.z, b.x, b.z)
                if (d < minObservedDist) minObservedDist = d
                if (d < minSep - 0.025f) overlappingPairs++
            }
        }

        assertEquals(
            "Crowded 56-NPC plaza must converge with zero overlapping pairs (minObserved=$minObservedDist)",
            0,
            overlappingPairs
        )
        assertTrue(
            "Spatial hash crowded solve must stay well under mobile frame budget (avg=${avgSolveMs}ms)",
            avgSolveMs < 6.0f
        )
    }

    @Test
    fun pedestriansNeverPassThroughBuildingsAll8VehicleCategoriesOrWallAdjacentVehicles() {
        val world = WorldManager()
        val npcManager = NpcManager(world, filesDir = null, enableAudioHardware = false)
        val controller = npcManager.controller
        val solver = npcManager.collisionSolver
        val spec = solver.spec
        val perception = NpcPerceptionSnapshot()

        // 1. Test against a real solid building collider from WorldManager
        val building = world.solidColliders.first {
            (it.maxX - it.minX) >= 4f && (it.maxZ - it.minZ) >= 4f && it.maxY >= 3f && it.minY <= 0.2f
        }
        val wallNpc = spawnTestNpc(0, x = building.minX - 1.6f, z = (building.minZ + building.maxZ) * 0.5f, yawDeg = 90f)
        repeat(60) {
            controller.stepMovement(
                npc = wallNpc,
                dt = 0.05f,
                desiredMoveX = 1f,
                desiredMoveZ = 0f,
                targetSpeed = 3.2f,
                perception = perception,
                vehicles = emptyList(),
                allowMove = true
            )
            assertTrue(
                "Pedestrian must never penetrate building minX=${building.minX} (npcX=${wallNpc.x})",
                wallNpc.x <= building.minX - spec.pedestrianRadiusMeters + 0.015f
            )
        }

        // 2. Test against all 8 parked vehicle categories (including rotated 45 degrees!)
        val obb = OrientedBoxCollider()
        for (cat in VehicleCategory.entries) {
            val vehicle = spawnTestVehicle("parked_${cat.id}", cat, x = 0f, z = 0f, yawDeg = 45f, speedMps = 0f)
            VehicleCollisionSpecs.buildCollider(vehicle, obb)
            val profile = VehicleCollisionSpecs.forCategory(cat)
            val startDist = profile.halfLength + 1.8f
            val npc = spawnTestNpc(cat.ordinal + 1, x = -startDist, z = 0f, yawDeg = 90f)

            repeat(50) {
                controller.stepMovement(
                    npc = npc,
                    dt = 0.05f,
                    desiredMoveX = 1f,
                    desiredMoveZ = 0f,
                    targetSpeed = 2.8f,
                    perception = perception,
                    vehicles = listOf(vehicle),
                    allowMove = true
                )
                val clearance = obb.signedClearanceXZ(npc.x, npc.z, spec.pedestrianRadiusMeters)
                assertTrue(
                    "Pedestrian must never penetrate parked ${cat.id} OBB (clearance=$clearance)",
                    clearance >= -0.015f
                )
            }
        }

        // 3. Wall-adjacent vehicle push-out MUST NEVER shove a pedestrian inside the building wall!
        val squeezeCar = spawnTestVehicle(
            id = "squeeze_sedan",
            category = VehicleCategory.LUXURY_SEDAN,
            x = building.minX - 1.25f,
            z = (building.minZ + building.maxZ) * 0.5f,
            yawDeg = 0f,
            speedMps = 0f
        )
        val squeezedNpc = spawnTestNpc(20, x = building.minX - 0.5f, z = (building.minZ + building.maxZ) * 0.5f)
        solver.resolveNpcVsVehicles(squeezedNpc, listOf(squeezeCar), 1f / 60f)
        val cx = squeezedNpc.x.coerceIn(building.minX, building.maxX)
        val cz = squeezedNpc.z.coerceIn(building.minZ, building.maxZ)
        val wallDist = distXZ(squeezedNpc.x, squeezedNpc.z, cx, cz)
        assertTrue(
            "Vehicle push-out next to building must never leave pedestrian inside building (wallDist=$wallDist)",
            wallDist >= spec.pedestrianRadiusMeters - 0.02f
        )
    }

    @Test
    fun vehicleToNpcImpactScalesBySpeedAndDirectionAndPrevents210KmhTunneling() {
        val world = WorldManager()
        val npcManager = NpcManager(world, filesDir = null, enableAudioHardware = false)
        val solver = npcManager.collisionSolver
        val controller = npcManager.controller
        val perception = NpcPerceptionSnapshot()
        val impactOut = PedestrianVehicleImpactResult()

        // A. Glancing slow brush (1.2 m/s) -> REACT_VEHICLE without knockback stumble
        val slowCar = spawnTestVehicle("slow_sedan", VehicleCategory.LUXURY_SEDAN, x = 0f, z = 0f, yawDeg = 0f, speedMps = 1.2f)
        val glancingNpc = spawnTestNpc(0, x = 0.85f, z = 2.4f)
        assertTrue(solver.resolveNpcVsVehicles(glancingNpc, listOf(slowCar), 1f / 60f, impactOut))
        assertEquals(PedestrianImpactSeverity.GLANCING_BRUSH, impactOut.severity)
        assertEquals(NpcBehaviorState.REACT_VEHICLE, glancingNpc.state)
        assertEquals(0f, glancingNpc.knockbackVx, 0.001f)

        // B. Low-speed bump (4.5 m/s) -> LOW_SPEED_BUMP with modest knockback & short recovery
        val bumpCar = spawnTestVehicle("bump_suv", VehicleCategory.SUV, x = 0f, z = 0f, yawDeg = 0f, speedMps = 4.5f)
        val bumpNpc = spawnTestNpc(1, x = 0.25f, z = 2.4f)
        assertTrue(solver.resolveNpcVsVehicles(bumpNpc, listOf(bumpCar), 1f / 60f, impactOut))
        assertEquals(PedestrianImpactSeverity.LOW_SPEED_BUMP, impactOut.severity)
        assertEquals(NpcBehaviorState.RECOVER_IMPACT, bumpNpc.state)
        val lowKbSpeed = sqrt(bumpNpc.knockbackVx * bumpNpc.knockbackVx + bumpNpc.knockbackVz * bumpNpc.knockbackVz)
        val lowRecSec = bumpNpc.impactRecoveryTimerSec

        // C. High-speed direct strike (18 m/s) -> HIGH_IMPACT with stronger directional knockback & longer recovery
        val fastCar = spawnTestVehicle("fast_sports", VehicleCategory.SPORTS_CAR, x = 0f, z = 0f, yawDeg = 0f, speedMps = 18.0f)
        val fastNpc = spawnTestNpc(2, x = 0.20f, z = 2.25f)
        assertTrue(solver.resolveNpcVsVehicles(fastNpc, listOf(fastCar), 1f / 60f, impactOut))
        assertEquals(PedestrianImpactSeverity.HIGH_IMPACT, impactOut.severity)
        assertEquals(NpcBehaviorState.RECOVER_IMPACT, fastNpc.state)
        val highKbSpeed = sqrt(fastNpc.knockbackVx * fastNpc.knockbackVx + fastNpc.knockbackVz * fastNpc.knockbackVz)
        val highRecSec = fastNpc.impactRecoveryTimerSec

        assertTrue("High-speed knockback ($highKbSpeed) must exceed low-speed bump ($lowKbSpeed)", highKbSpeed > lowKbSpeed + 1.5f)
        assertTrue("High-speed knockback must stay bounded <= maxKnockbackSpeedMps (${solver.spec.maxKnockbackSpeedMps})", highKbSpeed <= solver.spec.maxKnockbackSpeedMps + 0.01f)
        assertTrue("High-speed impact recovery ($highRecSec) must exceed low-speed ($lowRecSec)", highRecSec > lowRecSec + 0.4f)
        assertTrue("Front-bumper strike going +Z must impart positive forward (+Z) momentum (kz=${fastNpc.knockbackVz})", fastNpc.knockbackVz > 0.5f)
        assertTrue("Offset front strike on +X side must also deflect laterally +X clear of hood (kx=${fastNpc.knockbackVx})", fastNpc.knockbackVx > 0.5f)

        // Verify knockback velocity actually integrates displacement & smoothly decelerates to zero during RECOVER_IMPACT
        val startX = fastNpc.x
        val startZ = fastNpc.z
        repeat(45) {
            controller.stepMovement(fastNpc, 1f / 60f, 0f, 0f, 0f, perception, emptyList(), allowMove = false)
        }
        val slideDist = distXZ(fastNpc.x, fastNpc.z, startX, startZ)
        val endKbSpeed = sqrt(fastNpc.knockbackVx * fastNpc.knockbackVx + fastNpc.knockbackVz * fastNpc.knockbackVz)
        assertTrue("RECOVER_IMPACT must visibly slide pedestrian in knockback direction (slideDist=$slideDist)", slideDist in 0.8f..5.0f)
        assertTrue("Knockback friction must decelerate pedestrian cleanly to rest (endSpeed=$endKbSpeed)", endKbSpeed < 0.1f)

        // D. 210 km/h (58.33 m/s) Sports Car anti-tunneling check at 20 FPS (dt = 0.05s -> 2.92m/frame jump!)
        // Place vehicle AFTER having jumped past pedestrian at z = 0.0 in a single 0.05s frame
        val hyperCar = spawnTestVehicle("hyper_sports", VehicleCategory.SPORTS_CAR, x = 0f, z = 4.6f, yawDeg = 0f, speedMps = 58.33f)
        val sweptNpc = spawnTestNpc(3, x = 0.10f, z = 0.0f)
        // Current OBB at z=4.6 spans [2.29..6.91], NOT overlapping z=0.0, so ONLY swept anti-tunneling catches this!
        val caught = solver.resolveNpcVsVehicles(sweptNpc, listOf(hyperCar), dt = 0.05f, impactOut)
        assertTrue("210 km/h Sports Car at 20 FPS must NOT tunnel past pedestrian", caught)
        assertEquals(PedestrianImpactSeverity.HIGH_IMPACT, impactOut.severity)
        assertEquals(NpcBehaviorState.RECOVER_IMPACT, sweptNpc.state)
        assertTrue("Swept pedestrian must be pushed laterally clear of vehicle corridor (x=${sweptNpc.x})", abs(sweptNpc.x) > 1.2f)
        assertTrue("Swept impact kinematics must remain finite & bounded", sweptNpc.x.isFinite() && sweptNpc.z.isFinite() && sweptNpc.knockbackVx.isFinite())
    }

    @Test
    fun dynamicObstacleAvoidanceAndSmartStuckNavigationRecoveryWorkCleanly() {
        val world = WorldManager()
        val npcManager = NpcManager(world, filesDir = null, enableAudioHardware = false)
        val solver = npcManager.collisionSolver
        val controller = npcManager.controller
        val avoidance = PedestrianAvoidanceVector()

        // 1. Dynamic OBB obstacle avoidance steers laterally around a parked Delivery Van ahead
        val van = spawnTestVehicle("parked_van", VehicleCategory.DELIVERY_VAN, x = 0f, z = 3.2f, yawDeg = 0f, speedMps = 0f)
        val walkingNpc = spawnTestNpc(0, x = 0.35f, z = 0f, yawDeg = 0f)
        solver.computeDynamicObstacleAvoidance(walkingNpc, desiredX = 0f, desiredZ = 1f, vehicles = listOf(van), out = avoidance)
        assertTrue(
            "Avoidance must generate lateral tangent steering around parked van (steerX=${avoidance.steerX}, steerZ=${avoidance.steerZ})",
            abs(avoidance.steerX) > 0.4f
        )

        // 2. Smart RECOVER_STUCK escape heading avoids a solid building wall directly in front & to the right
        val building = world.solidColliders.first {
            (it.maxX - it.minX) >= 6f && (it.maxZ - it.minZ) >= 6f && it.maxY >= 3f && it.minY <= 0.2f
        }
        val cornerNpc = spawnTestNpc(
            1,
            x = building.minX - 0.55f,
            z = (building.minZ + building.maxZ) * 0.5f,
            yawDeg = 90f // facing +X directly into building wall
        )
        val escapeYaw = controller.chooseUnobstructedEscapeYawDeg(cornerNpc, emptyList())
        val escRad = Math.toRadians(escapeYaw.toDouble())
        val escTx = cornerNpc.x + sin(escRad).toFloat() * 1.2f
        val escTz = cornerNpc.z + cos(escRad).toFloat() * 1.2f
        assertTrue(
            "Smart escape heading ($escapeYaw deg) must point into unobstructed space away from building wall",
            solver.isPointClearOfObstacles(escTx, escTz, cornerNpc.y, emptyList())
        )

        // 3. Relocate stuck NPC safely after exceeding maxStuckRecoveryAttemptsBeforeRelocate
        cornerNpc.stuckRecoveryAttempts = solver.spec.maxStuckRecoveryAttemptsBeforeRelocate
        assertTrue(controller.relocateStuckNpcSafely(cornerNpc, listOf(van)))
        assertEquals(0, cornerNpc.stuckRecoveryAttempts)
        assertTrue("Relocated NPC must be at finite clear world coordinates", cornerNpc.x.isFinite() && cornerNpc.z.isFinite())
    }

    @Test
    fun mixedWorldVehicleTrafficAndNpcSimulationMaintainsCollisionInvariantsAndNpcMemory() {
        val world = WorldManager()
        val vehicleManager = VehicleManager(worldManager = world, assetBytesProvider = null, enableAudioHardware = false)
        val npcManager = NpcManager(world, filesDir = null, enableAudioHardware = false)
        val trafficManager = TrafficManager(world = world, physicsSystem = vehicleManager.physicsSystem, filesDir = null)
        val settings = GameSettings()

        val spawnPos = WorldManager.DEFAULT_SPAWN_POS
        npcManager.initializeWorldPopulation(
            playerPos = spawnPos,
            cameraPos = spawnPos,
            cameraYawDeg = 0f,
            settings = settings,
            vehicles = vehicleManager.vehicles,
            playerAppearance = null,
            restorePersisted = false
        )
        trafficManager.initializeWorldTraffic(
            playerPos = spawnPos,
            cameraPos = spawnPos,
            cameraYawDeg = 0f,
            worldVehicles = vehicleManager.vehicles,
            pedestrians = npcManager.populationManager.pool,
            settings = settings,
            playerAppearance = null,
            restorePersisted = false
        )

        val combinedVehicles = ArrayList<VehicleInstance>(64)
        var elapsed = 0f
        repeat(60) {
            elapsed += 1f / 60f
            trafficManager.stepSimulation(
                dt = 1f / 60f,
                elapsedWorldSec = elapsed,
                playerPos = spawnPos,
                playerInVehicle = false,
                playerVehicle = null,
                cameraPos = spawnPos,
                cameraYawDeg = 0f,
                worldVehicles = vehicleManager.vehicles,
                pedestrians = npcManager.populationManager.pool,
                settings = settings,
                adaptiveTrafficMultiplier = 1f,
                playerAppearance = null,
                audioManager = vehicleManager.audioManager
            )
            combinedVehicles.clear()
            combinedVehicles.addAll(vehicleManager.vehicles)
            combinedVehicles.addAll(trafficManager.activeTrafficVehicles)
            npcManager.stepSimulation(
                dt = 1f / 60f,
                elapsedWorldSec = elapsed,
                playerPos = spawnPos,
                playerVel = Vec3.ZERO,
                playerInVehicle = false,
                cameraPos = spawnPos,
                cameraYawDeg = 0f,
                vehicles = combinedVehicles,
                settings = settings,
                adaptivePopulationMultiplier = 1f,
                playerAppearance = null
            )
        }

        // Verify ZERO overlapping active NPC pairs and ZERO NaN across the live world
        val activeNpcs = npcManager.populationManager.pool.filter { it.active }
        assertTrue("Live world must have active NPCs spawned", activeNpcs.size >= 15)
        for (i in activeNpcs.indices) {
            val a = activeNpcs[i]
            assertTrue("NPC ${a.npcId} coords must remain finite", a.x.isFinite() && a.y.isFinite() && a.z.isFinite())
            for (j in i + 1 until activeNpcs.size) {
                val b = activeNpcs[j]
                if (abs(a.y - b.y) < 1.5f) {
                    val d = distXZ(a.x, a.z, b.x, b.z)
                    assertTrue(
                        "Live world NPCs ${a.npcId} and ${b.npcId} must never overlap (dist=$d)",
                        d >= npcManager.collisionSolver.spec.minNpcNpcSeparationMeters - 0.03f
                    )
                }
            }
        }

        // Verify player-vehicle impact still triggers Phase 3.3.3 FEAR emotion & Phase 3.3.4 VEHICLE_IMPACT memory
        val targetNpc = activeNpcs.first()
        val playerCar = spawnTestVehicle(
            id = "player_impact_car",
            category = VehicleCategory.LUXURY_SEDAN,
            x = targetNpc.x,
            z = targetNpc.z - 2.3f,
            yawDeg = 0f,
            speedMps = 9.0f,
            y = targetNpc.y
        )
        playerCar.isOccupiedByPlayer = true
        npcManager.stepSimulation(
            dt = 1f / 60f,
            elapsedWorldSec = elapsed + 0.02f,
            playerPos = playerCar.position,
            playerVel = playerCar.velocity,
            playerInVehicle = true,
            cameraPos = playerCar.position,
            cameraYawDeg = 0f,
            vehicles = listOf(playerCar),
            settings = settings,
            adaptivePopulationMultiplier = 1f,
            playerAppearance = null
        )
        // Step one more frame so behaviorSystem ticks RECOVER_IMPACT memory & emotion hooks
        npcManager.stepSimulation(
            dt = 1f / 60f,
            elapsedWorldSec = elapsed + 0.04f,
            playerPos = playerCar.position,
            playerVel = playerCar.velocity,
            playerInVehicle = true,
            cameraPos = playerCar.position,
            cameraYawDeg = 0f,
            vehicles = listOf(playerCar),
            settings = settings,
            adaptivePopulationMultiplier = 1f,
            playerAppearance = null
        )
        assertEquals(NpcBehaviorState.RECOVER_IMPACT, targetNpc.state)
        assertEquals(NpcEmotion.FEAR, targetNpc.emotionState.emotion)
        val mem = npcManager.memoryManager.getRecord(targetNpc.identity.identityId)
        assertNotNull("Player vehicle impact must record persistent NPC memory", mem)
        assertTrue(
            "Recorded memory must contain VEHICLE_IMPACT event",
            mem!!.recentEvents.any { it.type == NpcMemoryEventType.VEHICLE_IMPACT }
        )
    }

    @Test
    fun engineIndependentPedestrianCollisionJsonAndMarkdownSpecsMatchCode1To1() {
        val jsonText = resolveAssetFile("specs/pedestrian_collision_specs.json").readText()
        val spec = PedestrianCollisionSpec.DEFAULT

        assertTrue(jsonText.contains("\"schemaVersion\": ${PedestrianCollisionSpec.SPEC_SCHEMA_VERSION}"))
        assertTrue(jsonText.contains("\"specId\": \"${PedestrianCollisionSpec.SPEC_ID}\""))
        assertTrue(jsonText.contains("\"revision\": \"PHASE-3.3.4-R4\""))
        assertTrue(jsonText.contains("\"pedestrianRadiusMeters\": ${spec.pedestrianRadiusMeters}"))
        assertTrue(jsonText.contains("\"playerRadiusMeters\": ${spec.playerRadiusMeters}"))
        assertTrue(jsonText.contains("\"pedestrianHeightMeters\": ${spec.pedestrianHeightMeters}"))
        assertTrue(jsonText.contains("\"maxHorizontalSubStepMeters\": ${spec.maxHorizontalSubStepMeters}"))
        assertTrue(jsonText.contains("\"crowdSpatialCellSizeMeters\": ${spec.crowdSpatialCellSizeMeters}"))
        assertTrue(jsonText.contains("\"minNpcNpcSeparationMeters\": ${spec.minNpcNpcSeparationMeters}"))
        assertTrue(jsonText.contains("\"minPlayerNpcSeparationMeters\": ${spec.minPlayerNpcSeparationMeters}"))
        assertTrue(jsonText.contains("\"vehicleSweepThresholdSpeedMps\": ${spec.vehicleSweepThresholdSpeedMps}"))
        assertTrue(jsonText.contains("\"maxKnockbackSpeedMps\": ${spec.maxKnockbackSpeedMps}"))
        assertTrue(jsonText.contains("\"knockbackFrictionDecelMps2\": ${spec.knockbackFrictionDecelMps2}"))
        assertTrue(jsonText.contains("\"vehicleAvoidanceMarginMeters\": ${spec.vehicleAvoidanceMarginMeters}"))
        assertTrue(jsonText.contains("\"stuckTimeoutSec\": ${spec.stuckTimeoutSec}"))
        assertTrue(jsonText.contains("\"vehicleCollisionSpecRef\": \"specs/vehicle_collision_specs.json\""))

        val mdText = resolveRootFile("PEDESTRIAN_COLLISION_SPEC.md").readText()
        assertTrue(mdText.contains("PHASE-3.3.4-R4"))
        assertTrue(mdText.contains("Android"))
        assertTrue(mdText.contains("Linux"))
        assertTrue(mdText.contains("Windows"))
        assertTrue(mdText.contains("Godot"))
    }

    @Test
    fun buildRevisionAndAllPriorRepairsAndMeshOptimizerAssetsPreserved() {
        assertTrue(BuildConfig.BUILD_REVISION.startsWith("PHASE-3.3.4-R"))
        assertTrue(BuildConfig.VERSION_NAME.startsWith("3.3.4-R"))
        assertTrue(BuildConfig.VERSION_CODE >= 17)

        // Preserve Phase 3.3.4-R1 player-to-vehicle OBB blocking
        val sedanObb = OrientedBoxCollider().apply {
            setFromVehicle("sedan", 0f, 0f, 0f, 0f, VehicleCollisionSpecs.forCategory(VehicleCategory.LUXURY_SEDAN))
        }
        val charPhysics = PhysicsSystem(solidColliders = emptyList(), walkableSurfaces = emptyList())
        val pushed = charPhysics.resolveDynamicBoxOverlapXZ(Vec3(0.4f, 0f, 0f), 0.38f, listOf(sedanObb), 1.78f)
        assertTrue("Phase 3.3.4-R1 player-to-vehicle collision preserved", abs(pushed.x) >= 0.97f + 0.38f - 0.01f)

        // Preserve Phase 3.3.4-R2 motorcycle acceleration tuning (v(0.95s) << 47 km/h)
        val vehPhysics = VehiclePhysicsSystem(
            terrain = TerrainSystem(),
            spatialGrid = SpatialColliderGrid(emptyList(), emptyList()),
            worldHalfExtent = WorldManager.WORLD_HALF_EXTENT
        )
        val moto = spawnTestVehicle("moto_r2", VehicleCategory.MOTORCYCLE, 0f, 0f, yawDeg = 0f, speedMps = 0f)
        moto.isOccupiedByPlayer = true
        moto.occupancyState = VehicleOccupancyState.PLAYER_CONTROLLED
        moto.engineRunning = true
        moto.handbrakeActive = false
        moto.physicsActive = true
        repeat(57) {
            vehPhysics.stepVehicle(moto, VehicleControlCommand(throttle = 1f), listOf(moto), false, 1f / 60f)
        }
        assertTrue("Phase 3.3.4-R2 motorcycle 0.95s speed preserved (actual=${moto.speedKmh})", moto.speedKmh in 10f..26f)
        assertEquals(285f, MotorcyclePhysicsSpec.DEFAULT.totalMassKg, 0.01f)

        // Preserve Phase 3.3.4-R3 vehicle-to-vehicle collision solver
        val v2v = VehicleToVehicleCollisionSolver()
        val a = spawnTestVehicle("a", VehicleCategory.SUV, 0f, 0f, yawDeg = 0f, speedMps = 12f)
        val b = spawnTestVehicle("b", VehicleCategory.LUXURY_SEDAN, 0f, 3.0f, yawDeg = 0f, speedMps = 0f)
        val collided = v2v.resolvePair(a, b, 1f / 60f, WorldManager.WORLD_HALF_EXTENT)
        assertTrue("Phase 3.3.4-R3 vehicle-to-vehicle solver preserved", collided)
        assertTrue("Phase 3.3.4-R3 post-collision separation preserved", v2v.measurePenetration(a, b) <= 0.02f)

        // Preserve Phase 3.3.4-O1 & O2 MeshOptimizer GLBs untouched
        assertEquals(
            "4429f0b57ac2919fce83a3a54e3b136f7bd5a0e02283999e3025383bd09e69fe",
            sha256Hex(resolveAssetFile("models/environment/env_infinity_fountain.glb").readBytes())
        )
        assertEquals(
            "6acf0f163409d9ebf2cace9b205083f6c332636b0a836135207f51f8da04bc29",
            sha256Hex(resolveAssetFile("models/vehicles/vehicle_sports_car.glb").readBytes())
        )

        // Preserve offline-only manifest (zero INTERNET permission)
        val manifest = listOf(File("src/main/AndroidManifest.xml"), File("app/src/main/AndroidManifest.xml"))
            .first { it.isFile }
            .readText()
        assertFalse("Offline app must never declare INTERNET permission", manifest.contains("android.permission.INTERNET"))
    }
}
