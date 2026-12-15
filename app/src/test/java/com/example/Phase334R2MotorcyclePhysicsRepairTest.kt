package com.example

import com.example.game.math.Vec3
import com.example.game.physics.OrientedBoxCollider
import com.example.game.physics.PhysicsSystem
import com.example.game.physics.VehicleCollisionSpecs
import com.example.game.vehicle.MotorcyclePhysicsSpec
import com.example.game.vehicle.VehicleCategory
import com.example.game.vehicle.VehicleControlCommand
import com.example.game.vehicle.VehicleDriveType
import com.example.game.vehicle.VehicleInstance
import com.example.game.vehicle.VehicleOccupancyState
import com.example.game.vehicle.VehiclePhysicsSystem
import com.example.game.vehicle.VehicleSoundProfile
import com.example.game.world.WorldManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.security.MessageDigest
import kotlin.math.abs

/**
 * Phase 3.3.4-R2 — Motorcycle Physics and Handling Repair Regression Suite.
 *
 * Verifies resolution of the Realme 12X 5G hardware defect (0 -> 47 km/h in 0.95 s, twitchy
 * high-speed steering, brick-wall braking) while validating engine-independent JSON spec parity
 * and preserving Phase 3.3.4-R1 collision repairs, MeshOptimizer assets, audio, and all other
 * vehicle categories.
 */
class Phase334R2MotorcyclePhysicsRepairTest {

    private fun createTestWorld(): WorldManager = WorldManager()

    private fun createDrivenMotorcycle(world: WorldManager, x: Float = 0f, z: Float = -180f, yawDeg: Float = 0f): VehicleInstance {
        val groundY = world.terrain.sampleGroundHeight(x, z, 0f)
        return VehicleInstance(
            id = "test_moto_r2",
            category = VehicleCategory.MOTORCYCLE,
            spawnPosition = Vec3(x, groundY, z),
            spawnYawDeg = yawDeg,
            spawnDistrictName = "Test Road"
        ).apply {
            isOccupiedByPlayer = true
            occupancyState = VehicleOccupancyState.PLAYER_CONTROLLED
            physicsActive = true
            engineRunning = true
            handbrakeActive = false
        }
    }

    private fun resolveAssetFile(relativePath: String): File {
        val candidates = listOf(
            File("src/main/assets/$relativePath"),
            File("app/src/main/assets/$relativePath")
        )
        return candidates.firstOrNull { it.isFile }
            ?: error("Could not locate asset file '$relativePath' from ${File(".").absolutePath}")
    }

    private fun resolveRootFile(fileName: String): File {
        val candidates = listOf(File(fileName), File("../$fileName"))
        return candidates.firstOrNull { it.isFile }
            ?: error("Could not locate project root file '$fileName' from ${File(".").absolutePath}")
    }

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    @Test
    fun motorcycleFixes0To47KmhLaunchAndProgressiveAcceleration() {
        val world = createTestWorld()
        val physics = VehiclePhysicsSystem(world.terrain, world.spatialGrid)
        // Straight unobstructed central boulevard heading +Z
        val moto = createDrivenMotorcycle(world, x = 0f, z = -220f, yawDeg = 0f)
        val dt = VehiclePhysicsSystem.FIXED_DT

        var speedAt025sKmh = 0f
        var speedAt050sKmh = 0f
        var speedAt095sKmh = 0f
        var speedAt100sKmh = 0f
        var timeTo47KmhSec = -1f
        var timeTo100KmhSec = -1f
        var maxObservedSpeedKmh = 0f
        var maxSingleStepAccelMps2 = 0f

        val flatAsphaltY = world.terrain.sampleGroundHeight(0f, -150f, 0f)
        moto.position = Vec3(0f, flatAsphaltY, -150f)

        // 15 seconds of unobstructed flat-asphalt straight full-throttle testing
        for (step in 1..900) {
            val prevV = moto.forwardSpeedMps
            moto.position = Vec3(0f, flatAsphaltY, -150f)
            physics.stepVehicle(
                vehicle = moto,
                cmd = VehicleControlCommand(throttle = 1f),
                allVehicles = listOf(moto),
                manualTransmission = false,
                dt = dt
            )
            val t = step * dt
            val speedKmh = moto.speedKmh
            val stepAccel = (moto.forwardSpeedMps - prevV) / dt
            if (stepAccel > maxSingleStepAccelMps2) maxSingleStepAccelMps2 = stepAccel
            if (speedKmh > maxObservedSpeedKmh) maxObservedSpeedKmh = speedKmh

            if (step == 15) speedAt025sKmh = speedKmh          // 0.25 s
            if (step == 30) speedAt050sKmh = speedKmh          // 0.50 s
            if (step == 57) speedAt095sKmh = speedKmh          // 0.95 s (Realme 12X 5G benchmark)
            if (step == 60) speedAt100sKmh = speedKmh          // 1.00 s
            if (timeTo47KmhSec < 0f && speedKmh >= 47f) timeTo47KmhSec = t
            if (timeTo100KmhSec < 0f && speedKmh >= 100f) timeTo100KmhSec = t
        }
        println(
            "PHASE-3.3.4-R2 MOTO TELEMETRY: v(0.25s)=%.2f km/h, v(0.95s)=%.2f km/h, t(0-47)=%.2f s, t(0-100)=%.2f s, top=%.2f km/h, peakAccel=%.2f m/s^2"
                .format(speedAt025sKmh, speedAt095sKmh, timeTo47KmhSec, timeTo100KmhSec, maxObservedSpeedKmh, maxSingleStepAccelMps2)
        )

        // 1. Realme 12X 5G defect strictly fixed: must NOT hit 47 km/h in 0.95 s
        assertTrue(
            "At 0.95 s speed must be smooth & controllable (< 26 km/h), got $speedAt095sKmh km/h",
            speedAt095sKmh in 10f..26f
        )

        // 2. Progressive throttle ramp: initial 0..0.25 s average accel is gentler than 0.50..1.00 s pull
        val initialAvgAccel = (speedAt025sKmh / 3.6f) / 0.25f
        val midPullAvgAccel = ((speedAt100sKmh - speedAt050sKmh) / 3.6f) / 0.50f
        assertTrue(
            "Throttle launch must ramp progressively (0..0.25s avg=${initialAvgAccel} m/s^2 < 0.5..1.0s avg=${midPullAvgAccel} m/s^2)",
            initialAvgAccel < midPullAvgAccel
        )
        assertTrue(
            "Peak acceleration must remain realistic (< 8.5 m/s^2, not prior 20.9 m/s^2), got $maxSingleStepAccelMps2 m/s^2",
            maxSingleStepAccelMps2 < 8.5f
        )

        // 3. Realistic 0-47 km/h, 0-100 km/h, and top-speed envelope
        assertTrue(
            "0 -> 47 km/h should take 1.8..3.0 s (was 0.95 s), got $timeTo47KmhSec s",
            timeTo47KmhSec in 1.8f..3.0f
        )
        assertTrue(
            "0 -> 100 km/h should take 4.8..7.2 s, got $timeTo100KmhSec s",
            timeTo100KmhSec in 4.8f..7.2f
        )
        assertTrue(
            "Top speed should settle realistically near 162 km/h (150..166 km/h), got $maxObservedSpeedKmh km/h",
            maxObservedSpeedKmh in 150f..166f
        )
    }

    @Test
    fun motorcycleSpeedDependentSteeringSensitivityAndTurnStability() {
        val spec = MotorcyclePhysicsSpec.DEFAULT
        val steerAt15 = spec.maxSteerDegAtSpeed(15f / 3.6f)
        val steerAt55 = spec.maxSteerDegAtSpeed(55f / 3.6f)
        val steerAt130 = spec.maxSteerDegAtSpeed(130f / 3.6f)

        assertTrue(
            "Max steer angle must strictly decrease with speed: 15km/h=$steerAt15 > 55km/h=$steerAt55 > 130km/h=$steerAt130",
            steerAt15 > steerAt55 && steerAt55 > steerAt130 && steerAt15 >= 20f && steerAt130 <= 3.0f
        )

        val world = createTestWorld()
        val physics = VehiclePhysicsSystem(world.terrain, world.spatialGrid)
        val dt = VehiclePhysicsSystem.FIXED_DT

        fun measurePeakYawRateAtSpeed(speedKmh: Float): Float {
            val bike = createDrivenMotorcycle(world, x = 0f, z = 0f, yawDeg = 0f)
            val speedMps = speedKmh / 3.6f
            bike.forwardSpeedMps = speedMps
            bike.velocity = Vec3(0f, 0f, speedMps)
            var peakYaw = 0f
            for (i in 0 until 45) {
                // Hold target cruising speed on open flat center plaza while steering left
                val sinY = com.example.game.math.MathUtil.sinDeg(bike.yawDeg)
                val cosY = com.example.game.math.MathUtil.cosDeg(bike.yawDeg)
                bike.velocity = Vec3(sinY * speedMps, 0f, cosY * speedMps)
                bike.forwardSpeedMps = speedMps
                bike.position = Vec3(0f, world.terrain.sampleGroundHeight(0f, 0f, 0f), 0f)
                physics.stepVehicle(
                    vehicle = bike,
                    cmd = VehicleControlCommand(throttle = 0.4f, steer = 1f),
                    allVehicles = listOf(bike),
                    manualTransmission = false,
                    dt = dt
                )
                peakYaw = maxOf(peakYaw, abs(bike.yawRateDegPerSec))
            }
            return peakYaw
        }

        val yawAt15 = measurePeakYawRateAtSpeed(15f)
        val yawAt55 = measurePeakYawRateAtSpeed(55f)
        val yawAt130 = measurePeakYawRateAtSpeed(130f)

        assertTrue(
            "Yaw rate must decrease smoothly as speed climbs: 15km/h=$yawAt15 > 55km/h=$yawAt55 > 130km/h=$yawAt130",
            yawAt15 > yawAt55 && yawAt55 > yawAt130
        )
        assertTrue(
            "City cornering at 55 km/h must stay stable (<= 45 deg/s, was ~370 deg/s), got $yawAt55 deg/s",
            yawAt55 in 18f..45f
        )
        assertTrue(
            "Highway steering at 130 km/h must remain calm (<= 22 deg/s), got $yawAt130 deg/s",
            yawAt130 in 6f..22f
        )

        // Verify self-centering after releasing steer input
        val bike = createDrivenMotorcycle(world, x = 0f, z = 0f, yawDeg = 0f)
        bike.forwardSpeedMps = 12f
        bike.velocity = Vec3(0f, 0f, 12f)
        repeat(30) {
            bike.position = Vec3(0f, world.terrain.sampleGroundHeight(0f, 0f, 0f), 0f)
            physics.stepVehicle(bike, VehicleControlCommand(throttle = 0.5f, steer = 1f), listOf(bike), false, dt)
        }
        assertTrue("Steer angle should deflect during turn", abs(bike.steerAngleDeg) > 1.5f)
        repeat(45) {
            bike.position = Vec3(0f, world.terrain.sampleGroundHeight(0f, 0f, 0f), 0f)
            physics.stepVehicle(bike, VehicleControlCommand(throttle = 0.3f, steer = 0f), listOf(bike), false, dt)
        }
        assertTrue(
            "Steer angle must self-center cleanly after release (< 0.5 deg), got ${bike.steerAngleDeg}",
            abs(bike.steerAngleDeg) < 0.5f
        )
    }

    @Test
    fun motorcycleLeaningAndBalanceAreStableAndCentripetal() {
        val world = createTestWorld()
        val physics = VehiclePhysicsSystem(world.terrain, world.spatialGrid)
        val dt = VehiclePhysicsSystem.FIXED_DT
        val moto = createDrivenMotorcycle(world, x = 0f, z = 0f, yawDeg = 0f)

        // 1. Upright at standstill even if player taps steer
        repeat(30) {
            physics.stepVehicle(moto, VehicleControlCommand(steer = 1f), listOf(moto), false, dt)
        }
        assertTrue("Motorcycle must stay upright at rest, got lean=${moto.leanDeg}", abs(moto.leanDeg) < 0.2f)

        // 2. Smooth left lean when cornering at ~45 km/h (12.5 m/s)
        moto.forwardSpeedMps = 12.5f
        moto.velocity = Vec3(0f, 0f, 12.5f)
        var maxAbsLean = 0f
        repeat(60) {
            moto.position = Vec3(0f, world.terrain.sampleGroundHeight(0f, 0f, 0f), 0f)
            val sinY = com.example.game.math.MathUtil.sinDeg(moto.yawDeg)
            val cosY = com.example.game.math.MathUtil.cosDeg(moto.yawDeg)
            moto.velocity = Vec3(sinY * 12.5f, 0f, cosY * 12.5f)
            moto.forwardSpeedMps = 12.5f
            physics.stepVehicle(moto, VehicleControlCommand(throttle = 0.5f, steer = 1f), listOf(moto), false, dt)
            assertFalse("Lean angle must never be NaN", moto.leanDeg.isNaN())
            assertFalse("Lean rate must never be NaN", moto.leanRateDegPerSec.isNaN())
            maxAbsLean = maxOf(maxAbsLean, abs(moto.leanDeg))
        }
        val leftTurnLean = moto.leanDeg
        assertTrue("Left turn (+steer) should produce negative inward lean (-12..-32 deg), got $leftTurnLean", leftTurnLean in -32.1f..-12f)
        assertTrue("Lean must never exceed spec cap 32 deg, peak=$maxAbsLean", maxAbsLean <= 32.05f)
        assertEquals("Roll must track motorcycle lean", moto.leanDeg, moto.rollDeg, 0.001f)

        // 3. Straighten out -> smooth critically-damped return to upright without sign-flip overshoot
        var crossedPositiveOvershoot = 0f
        repeat(75) {
            moto.position = Vec3(0f, world.terrain.sampleGroundHeight(0f, 0f, 0f), 0f)
            val sinY = com.example.game.math.MathUtil.sinDeg(moto.yawDeg)
            val cosY = com.example.game.math.MathUtil.cosDeg(moto.yawDeg)
            moto.velocity = Vec3(sinY * 12.5f, 0f, cosY * 12.5f)
            moto.forwardSpeedMps = 12.5f
            physics.stepVehicle(moto, VehicleControlCommand(throttle = 0.3f, steer = 0f), listOf(moto), false, dt)
            if (moto.leanDeg > crossedPositiveOvershoot) crossedPositiveOvershoot = moto.leanDeg
        }
        assertTrue("Motorcycle must return upright after straightening (< 1.5 deg), got ${moto.leanDeg}", abs(moto.leanDeg) < 1.5f)
        assertTrue("Self-righting should not visibly overshoot/wobble (< 2.5 deg), overshoot=$crossedPositiveOvershoot", crossedPositiveOvershoot < 2.5f)

        // 4. Symmetric right lean
        repeat(60) {
            moto.position = Vec3(0f, world.terrain.sampleGroundHeight(0f, 0f, 0f), 0f)
            val sinY = com.example.game.math.MathUtil.sinDeg(moto.yawDeg)
            val cosY = com.example.game.math.MathUtil.cosDeg(moto.yawDeg)
            moto.velocity = Vec3(sinY * 12.5f, 0f, cosY * 12.5f)
            moto.forwardSpeedMps = 12.5f
            physics.stepVehicle(moto, VehicleControlCommand(throttle = 0.5f, steer = -1f), listOf(moto), false, dt)
        }
        assertTrue("Right turn (-steer) should produce positive inward lean (+12..+32 deg), got ${moto.leanDeg}", moto.leanDeg in 12f..32.1f)
    }

    @Test
    fun motorcycleBrakingEngineBrakingAndSurfaceTractionAreRealistic() {
        val world = createTestWorld()
        val physics = VehiclePhysicsSystem(world.terrain, world.spatialGrid)
        val dt = VehiclePhysicsSystem.FIXED_DT

        // 1. 60 -> 0 km/h braking test on dry asphalt
        val bike = createDrivenMotorcycle(world, x = 0f, z = -150f, yawDeg = 0f)
        val initialMps = 60f / 3.6f // 16.67 m/s
        bike.forwardSpeedMps = initialMps
        bike.velocity = Vec3(0f, 0f, initialMps)

        var stopSteps = 0
        for (step in 1..300) {
            physics.stepVehicle(bike, VehicleControlCommand(brakeReverse = 1f), listOf(bike), false, dt)
            stopSteps = step
            if (bike.forwardSpeedMps <= 0.05f) break
        }
        val stopTimeSec = stopSteps * dt
        val avgDecelMps2 = initialMps / stopTimeSec
        assertTrue(
            "60 -> 0 km/h braking avg decel must be realistic (6.5..9.8 m/s^2, not prior 20.5 m/s^2), got $avgDecelMps2 m/s^2 in $stopTimeSec s",
            avgDecelMps2 in 6.5f..9.8f
        )
        assertTrue("Bike should stop cleanly without snapping backward into fast reverse, v=${bike.forwardSpeedMps}", bike.forwardSpeedMps >= -0.2f)

        // 2. Off-throttle engine braking deceleration from 60 km/h
        val coastBike = createDrivenMotorcycle(world, x = 0f, z = -150f, yawDeg = 0f)
        coastBike.forwardSpeedMps = initialMps
        coastBike.velocity = Vec3(0f, 0f, initialMps)
        repeat(120) { // 2.0 s off-throttle coast
            physics.stepVehicle(coastBike, VehicleControlCommand(), listOf(coastBike), false, dt)
        }
        val speedDropKmh = 60f - coastBike.speedKmh
        assertTrue(
            "Off-throttle engine braking over 2 s from 60 km/h should meaningfully slow bike (8..22 km/h drop), dropped $speedDropKmh km/h",
            speedDropKmh in 8f..22f
        )

        // 3. Surface traction comparison: asphalt vs coastal beach sand
        val asphaltBike = createDrivenMotorcycle(world, x = 0f, z = -150f, yawDeg = 0f)
        // Coastal beach sand in Southern Coast / West Beach (sample to confirm SAND or lower-grip offroad)
        var sandX = -210f
        var sandZ = 180f
        outer@ for (gx in -240..240 step 20) {
            for (gz in -240..240 step 20) {
                if (world.terrain.sampleSurfaceType(gx.toFloat(), gz.toFloat()).name == "SAND") {
                    sandX = gx.toFloat()
                    sandZ = gz.toFloat()
                    break@outer
                }
            }
        }
        val sandBike = createDrivenMotorcycle(world, x = sandX, z = sandZ, yawDeg = 0f)
        repeat(90) { // 1.5 s full throttle
            asphaltBike.position = Vec3(0f, world.terrain.sampleGroundHeight(0f, -150f, 0f), -150f)
            sandBike.position = Vec3(sandX, world.terrain.sampleGroundHeight(sandX, sandZ, 0f), sandZ)
            physics.stepVehicle(asphaltBike, VehicleControlCommand(throttle = 1f), listOf(asphaltBike), false, dt)
            physics.stepVehicle(sandBike, VehicleControlCommand(throttle = 1f), listOf(sandBike), false, dt)
        }
        assertTrue(
            "Asphalt acceleration (${asphaltBike.speedKmh} km/h) must exceed off-road/sand (${sandBike.speedKmh} km/h)",
            asphaltBike.speedKmh > sandBike.speedKmh + 2.5f
        )
    }

    @Test
    fun motorcycleGearboxRpmAndAudioProfilePreserved() {
        assertEquals(VehicleSoundProfile.MOTORCYCLE_TWIN, VehicleCategory.MOTORCYCLE.soundProfile)
        assertEquals(VehicleDriveType.MOTORCYCLE, VehicleCategory.MOTORCYCLE.driveType)

        val world = createTestWorld()
        val physics = VehiclePhysicsSystem(world.terrain, world.spatialGrid)
        val dt = VehiclePhysicsSystem.FIXED_DT
        val moto = createDrivenMotorcycle(world, x = 0f, z = -220f, yawDeg = 0f)

        val seenGears = mutableSetOf<Int>()
        var minRpm = Float.MAX_VALUE
        var maxRpm = 0f
        repeat(600) { // 10 seconds
            if (moto.position.z > 140f) {
                moto.position = Vec3(0f, world.terrain.sampleGroundHeight(0f, -220f, 0f), -220f)
            }
            physics.stepVehicle(moto, VehicleControlCommand(throttle = 1f), listOf(moto), false, dt)
            seenGears += moto.currentGear
            minRpm = minOf(minRpm, moto.engineRpm)
            maxRpm = maxOf(maxRpm, moto.engineRpm)
        }

        assertTrue("Motorcycle should shift through multiple gears (1..5+), saw $seenGears", seenGears.size >= 5)
        assertTrue("RPM must remain within twin-engine operating band (850..7400), min=$minRpm max=$maxRpm", minRpm >= 850f && maxRpm <= 7405f)
        assertTrue("RPM should climb strongly during acceleration, peak=$maxRpm", maxRpm >= 5200f)
    }

    @Test
    fun portableMotorcyclePhysicsSpecJsonMatchesRuntime1To1() {
        val specFile = resolveAssetFile(MotorcyclePhysicsSpec.SPEC_ASSET_PATH)
        val json = specFile.readText()
        val spec = MotorcyclePhysicsSpec.DEFAULT
        val cat = VehicleCategory.MOTORCYCLE

        fun jsonFloat(key: String): Float {
            val regex = Regex("\"$key\"\\s*:\\s*(-?\\d+(?:\\.\\d+)?)")
            val m = regex.find(json) ?: error("Missing numeric key '$key' in ${specFile.path}")
            return m.groupValues[1].toFloat()
        }

        assertTrue("JSON spec must declare motorcycle_physics_v1", json.contains("\"specId\": \"motorcycle_physics_v1\""))
        assertTrue("JSON spec must declare PHASE-3.3.4-R2", json.contains("\"revision\": \"PHASE-3.3.4-R2\""))

        // Verify 1:1 parity between portable JSON spec, MotorcyclePhysicsSpec.DEFAULT, and VehicleCategory.MOTORCYCLE
        assertEquals(spec.bikeMassKg, jsonFloat("bikeMassKg"), 0.001f)
        assertEquals(spec.riderMassKg, jsonFloat("riderMassKg"), 0.001f)
        assertEquals(spec.totalMassKg, jsonFloat("totalMassKg"), 0.001f)
        assertEquals(spec.totalMassKg, cat.massKg, 0.001f)
        assertEquals(spec.wheelbaseMeters, jsonFloat("wheelbaseMeters"), 0.001f)
        assertEquals(spec.wheelbaseMeters, cat.wheelFrontZ - cat.wheelRearZ, 0.001f)
        assertEquals(spec.peakDriveForceN, jsonFloat("peakDriveForceN"), 0.001f)
        assertEquals(spec.peakDriveForceN, cat.engineForceN, 0.001f)
        assertEquals(spec.maxBrakeForceN, jsonFloat("maxBrakeForceN"), 0.001f)
        assertEquals(spec.maxBrakeForceN, cat.brakeForceN, 0.001f)
        assertEquals(spec.maxSpeedKmh, jsonFloat("maxSpeedKmh"), 0.001f)
        assertEquals(spec.maxSpeedKmh, cat.maxSpeedKmh, 0.001f)
        assertEquals(spec.maxReverseKmh, jsonFloat("maxReverseKmh"), 0.001f)
        assertEquals(spec.maxReverseKmh, cat.maxReverseKmh, 0.001f)
        assertEquals(spec.lowSpeedMaxSteerDeg, jsonFloat("lowSpeedMaxSteerDeg"), 0.001f)
        assertEquals(spec.lowSpeedMaxSteerDeg, cat.maxSteerDeg, 0.001f)
        assertEquals(spec.lateralGripAsphalt, jsonFloat("lateralGripAsphalt"), 0.001f)
        assertEquals(spec.lateralGripAsphalt, cat.lateralGrip, 0.001f)
        assertEquals(spec.offroadGripFactor, jsonFloat("offroadGripFactor"), 0.001f)
        assertEquals(spec.offroadGripFactor, cat.offroadGripFactor, 0.001f)
        assertEquals(spec.aeroDragAreaCdA, jsonFloat("aeroDragAreaCdA"), 0.001f)
        assertEquals(spec.aeroDragAreaCdA, cat.dragCoeff, 0.001f)
        assertEquals(spec.rollingResistanceCoeff, jsonFloat("rollingResistanceCoeff"), 0.0001f)
        assertEquals(spec.rollingResistanceCoeff, cat.rollingResistance, 0.0001f)
        assertEquals(spec.maxLeanAngleDeg, jsonFloat("maxLeanAngleDeg"), 0.001f)
        assertEquals(spec.maxCorneringLatAccelMps2, jsonFloat("maxCorneringLatAccelMps2"), 0.001f)
        assertEquals(spec.engineBrakingDecelMps2, jsonFloat("engineBrakingDecelMps2"), 0.001f)

        // Cross-platform markdown engineering doc must also exist
        val mdSpec = resolveRootFile("MOTORCYCLE_PHYSICS_SPEC.md").readText()
        assertTrue("MOTORCYCLE_PHYSICS_SPEC.md must document Linux & Windows Godot reuse", mdSpec.contains("Godot") && mdSpec.contains("Linux") && mdSpec.contains("Windows"))
    }

    @Test
    fun otherSevenVehicleCategoriesAndCollisionRepairsPreserved() {
        // Confirm untouched baseline physics on the other 7 vehicle categories
        assertEquals(1380f, VehicleCategory.SPORTS_CAR.massKg, 0.01f)
        assertEquals(210f, VehicleCategory.SPORTS_CAR.maxSpeedKmh, 0.01f)
        assertEquals(1760f, VehicleCategory.LUXURY_SEDAN.massKg, 0.01f)
        assertEquals(1140f, VehicleCategory.COMPACT_HATCHBACK.massKg, 0.01f)
        assertEquals(2180f, VehicleCategory.SUV.massKg, 0.01f)
        assertEquals(2480f, VehicleCategory.PICKUP_TRUCK.massKg, 0.01f)
        assertEquals(2720f, VehicleCategory.DELIVERY_VAN.massKg, 0.01f)
        assertEquals(92f, VehicleCategory.BICYCLE.massKg, 0.01f)
        assertEquals(36f, VehicleCategory.BICYCLE.maxSpeedKmh, 0.01f)

        // Confirm Phase 3.3.4-R1 vehicle collision profile and player blocking remain intact for motorcycle
        val motoProfile = VehicleCollisionSpecs.forCategory(VehicleCategory.MOTORCYCLE)
        assertEquals(0.42f, motoProfile.halfWidth, 0.001f)
        assertEquals(1.08f, motoProfile.halfLength, 0.001f)
        assertEquals(1.20f, motoProfile.height, 0.001f)

        val parkedMoto = VehicleInstance(
            id = "parked_moto_col",
            category = VehicleCategory.MOTORCYCLE,
            spawnPosition = Vec3(0f, 0f, 0f),
            spawnYawDeg = 0f,
            spawnDistrictName = "Sunset"
        )
        val obb = OrientedBoxCollider().apply {
            setFromVehicle(parkedMoto.id, 0f, 0f, 0f, 0f, motoProfile)
        }
        assertTrue("Motorcycle OBB must detect player penetration at side", obb.intersectsCircleXZ(0.25f, 0.1f, 0.38f))
        val charPhysics = PhysicsSystem(
            solidColliders = emptyList(),
            walkableSurfaces = emptyList()
        )
        val pushed = charPhysics.resolveDynamicBoxOverlapXZ(
            pos = Vec3(0.25f, 0f, 0.1f),
            radius = 0.38f,
            dynamicBoxes = listOf(obb),
            characterHeight = 1.78f
        )
        assertTrue(
            "Player must still be blocked from walking through a parked motorcycle (x=${pushed.x})",
            abs(pushed.x) >= 0.42f + 0.38f - 0.01f
        )
    }

    @Test
    fun buildRevisionMeshOptimizerAssetsAndOfflineIntegrityPreserved() {
        assertTrue(
            "Build revision should remain on Phase 3.3.4+ repair lineage (actual=${BuildConfig.BUILD_REVISION})",
            BuildConfig.BUILD_REVISION.startsWith("PHASE-3.3.4")
        )
        assertTrue("Version code must be >= 15 (actual=${BuildConfig.VERSION_CODE})", BuildConfig.VERSION_CODE >= 15)

        // MeshOptimizer GLBs & motorcycle GLB untouched
        assertEquals(
            "env_infinity_fountain.glb must remain untouched from Phase 3.3.4-O1",
            "4429f0b57ac2919fce83a3a54e3b136f7bd5a0e02283999e3025383bd09e69fe",
            sha256Hex(resolveAssetFile("models/environment/env_infinity_fountain.glb").readBytes())
        )
        assertEquals(
            "vehicle_sports_car.glb must remain untouched from Phase 3.3.4-O2",
            "6acf0f163409d9ebf2cace9b205083f6c332636b0a836135207f51f8da04bc29",
            sha256Hex(resolveAssetFile("models/vehicles/vehicle_sports_car.glb").readBytes())
        )
        val motoGlbBytes = resolveAssetFile("models/vehicles/vehicle_motorcycle.glb").readBytes()
        assertTrue("vehicle_motorcycle.glb must remain present and non-empty", motoGlbBytes.size > 10_000)
        assertEquals(
            "vehicle_motorcycle.glb must have valid glTF binary header",
            "glTF",
            String(motoGlbBytes, 0, 4, Charsets.US_ASCII)
        )

        // Zero INTERNET permission preserved
        val manifest = listOf(File("src/main/AndroidManifest.xml"), File("app/src/main/AndroidManifest.xml"))
            .first { it.isFile }
            .readText()
        assertFalse("Offline app must never declare INTERNET permission", manifest.contains("android.permission.INTERNET"))
    }
}
