package com.example.game.vehicle

import com.example.game.math.MathUtil
import com.example.game.math.Vec3
import com.example.game.settings.GraphicsQuality
import kotlin.math.abs

enum class VehicleParticleType {
    EXHAUST,
    DIRT_DUST,
    TIRE_SKID_SMOKE,
    ENGINE_DAMAGE_SMOKE
}

/**
 * Pooled, zero-allocation vehicle FX particle for lightweight mobile OpenGL billboard rendering.
 */
class VehicleParticle {
    var active: Boolean = false
    var type: VehicleParticleType = VehicleParticleType.EXHAUST
    var x: Float = 0f
    var y: Float = 0f
    var z: Float = 0f
    var vx: Float = 0f
    var vy: Float = 0f
    var vz: Float = 0f
    var age: Float = 0f
    var maxAge: Float = 1f
    var size: Float = 0.35f
    var r: Float = 0.7f
    var g: Float = 0.7f
    var b: Float = 0.7f
    var alpha: Float = 0.5f
}

/**
 * Computed world-space seated/mounted driver pose so Male and Female characters sit visibly
 * inside vehicles or lean naturally on motorcycles and bicycles.
 */
data class SeatedDriverTransform(
    val position: Vec3,
    val yawDeg: Float,
    val pitchDeg: Float,
    val rollDeg: Float,
    val hideForCockpit: Boolean
)

/**
 * Coordinates vehicle procedural part animation (door swing, steering wheel/handlebar rotation,
 * bicycle crank pedaling, turn-signal blinking), seated driver alignment, and a fixed-size
 * zero-allocation vehicle particle FX pool (exhaust, dust, tire smoke, damage smoke).
 */
class VehicleAnimationManager {
    companion object {
        const val MAX_PARTICLES = 48
    }

    val particles: Array<VehicleParticle> = Array(MAX_PARTICLES) { VehicleParticle() }
    private var nextCursor = 0
    private var fxAccumulator = 0f
    private var indicatorTimer = 0f

    val indicatorBlinkOn: Boolean
        get() = ((indicatorTimer * 2.2f).toInt() % 2) == 0

    fun update(
        activeVehicle: VehicleInstance?,
        allVehicles: List<VehicleInstance>,
        quality: GraphicsQuality,
        dt: Float
    ) {
        val clampedDt = dt.coerceIn(0f, 0.05f)
        indicatorTimer = (indicatorTimer + clampedDt) % 1000f

        // Smoothly close doors on non-occupied vehicles
        for (i in allVehicles.indices) {
            val v = allVehicles[i]
            if (!v.isOccupiedByPlayer && v.doorOpenAmount > 0.001f) {
                v.doorOpenAmount = MathUtil.damp(v.doorOpenAmount, 0f, 6.5f, clampedDt)
                if (v.doorOpenAmount < 0.004f) v.doorOpenAmount = 0f
            }
        }

        // Advance active FX particles
        for (i in 0 until MAX_PARTICLES) {
            val p = particles[i]
            if (!p.active) continue
            p.age += clampedDt
            if (p.age >= p.maxAge) {
                p.active = false
                continue
            }
            p.x += p.vx * clampedDt
            p.y += p.vy * clampedDt
            p.z += p.vz * clampedDt
            p.size += clampedDt * when (p.type) {
                VehicleParticleType.TIRE_SKID_SMOKE -> 0.85f
                VehicleParticleType.ENGINE_DAMAGE_SMOKE -> 0.72f
                VehicleParticleType.DIRT_DUST -> 0.90f
                VehicleParticleType.EXHAUST -> 0.32f
            }
        }

        if (activeVehicle == null) return

        // Emit FX based on GraphicsQuality budget
        val emitInterval = when (quality) {
            GraphicsQuality.LOW -> 0.14f
            GraphicsQuality.MEDIUM -> 0.075f
            GraphicsQuality.HIGH -> 0.045f
            GraphicsQuality.ULTRA -> 0.032f
            GraphicsQuality.CUSTOM -> 0.060f
        }
        fxAccumulator += clampedDt
        if (fxAccumulator < emitInterval) return
        fxAccumulator = 0f

        val cat = activeVehicle.category
        val renderPos = if (activeVehicle.renderPoseInitialized) activeVehicle.renderPosition else activeVehicle.position
        val renderYaw = if (activeVehicle.renderPoseInitialized) activeVehicle.renderYawDeg else activeVehicle.yawDeg
        val sinY = MathUtil.sinDeg(renderYaw)
        val cosY = MathUtil.cosDeg(renderYaw)
        val leftX = cosY
        val leftZ = -sinY

        // 1. Exhaust puff (engine vehicles only)
        if (cat.hasEngine && activeVehicle.engineRunning && quality != GraphicsQuality.LOW) {
            val exLocalZ = -cat.halfLength - 0.08f
            val exLocalX = if (cat.isTwoWheeler) -0.18f else -cat.halfWidth * 0.45f
            spawnParticle(
                type = VehicleParticleType.EXHAUST,
                x = renderPos.x + sinY * exLocalZ + leftX * exLocalX,
                y = renderPos.y + 0.30f,
                z = renderPos.z + cosY * exLocalZ + leftZ * exLocalX,
                vx = -sinY * (1.2f + activeVehicle.throttleInput * 2.2f),
                vy = 0.45f,
                vz = -cosY * (1.2f + activeVehicle.throttleInput * 2.2f),
                maxAge = 0.55f,
                size = 0.18f + activeVehicle.throttleInput * 0.10f,
                r = 0.72f, g = 0.74f, b = 0.78f, alpha = 0.28f
            )
        }

        // 2. Tire skid smoke (drifting or hard braking)
        if (activeVehicle.isSkidding && activeVehicle.groundedWheels > 0) {
            val rearZ = cat.wheelRearZ
            val sideOffset = if (cat.isTwoWheeler) 0f else cat.wheelTrackHalf
            spawnParticle(
                type = VehicleParticleType.TIRE_SKID_SMOKE,
                x = renderPos.x + sinY * rearZ + leftX * sideOffset,
                y = renderPos.y + 0.14f,
                z = renderPos.z + cosY * rearZ + leftZ * sideOffset,
                vx = -sinY * 0.5f,
                vy = 0.65f,
                vz = -cosY * 0.5f,
                maxAge = 0.85f,
                size = 0.34f,
                r = 0.82f, g = 0.82f, b = 0.84f, alpha = 0.46f
            )
            if (!cat.isTwoWheeler) {
                spawnParticle(
                    type = VehicleParticleType.TIRE_SKID_SMOKE,
                    x = renderPos.x + sinY * rearZ - leftX * sideOffset,
                    y = renderPos.y + 0.14f,
                    z = renderPos.z + cosY * rearZ - leftZ * sideOffset,
                    vx = -sinY * 0.5f,
                    vy = 0.65f,
                    vz = -cosY * 0.5f,
                    maxAge = 0.85f,
                    size = 0.34f,
                    r = 0.82f, g = 0.82f, b = 0.84f, alpha = 0.46f
                )
            }
        }

        // 3. Off-road dirt/sand/grass dust wake
        val offroadSurface = activeVehicle.surfaceTypeName == "DIRT" ||
            activeVehicle.surfaceTypeName == "SAND" ||
            activeVehicle.surfaceTypeName == "GRASS"
        if (offroadSurface && abs(activeVehicle.forwardSpeedMps) > 4.0f && activeVehicle.groundedWheels > 0) {
            val rearZ = cat.wheelRearZ - 0.25f
            val isSand = activeVehicle.surfaceTypeName == "SAND"
            spawnParticle(
                type = VehicleParticleType.DIRT_DUST,
                x = renderPos.x + sinY * rearZ,
                y = renderPos.y + 0.20f,
                z = renderPos.z + cosY * rearZ,
                vx = -sinY * 1.0f,
                vy = 0.70f,
                vz = -cosY * 1.0f,
                maxAge = 0.78f,
                size = 0.40f,
                r = if (isSand) 0.84f else 0.62f,
                g = if (isSand) 0.75f else 0.52f,
                b = if (isSand) 0.56f else 0.38f,
                alpha = 0.42f
            )
        }

        // 4. Engine damage smoke (Moderate, Severe, Disabled)
        val smokeLevel = activeVehicle.damageTier.smokeIntensity
        if (cat.hasEngine && smokeLevel > 0.05f) {
            val hoodZ = cat.wheelFrontZ * 0.88f
            val dark = (1f - smokeLevel * 0.65f).coerceIn(0.18f, 0.58f)
            spawnParticle(
                type = VehicleParticleType.ENGINE_DAMAGE_SMOKE,
                x = renderPos.x + sinY * hoodZ,
                y = renderPos.y + cat.heightMeters * 0.68f,
                z = renderPos.z + cosY * hoodZ,
                vx = -sinY * 0.4f,
                vy = 1.15f + smokeLevel * 0.55f,
                vz = -cosY * 0.4f,
                maxAge = 1.15f,
                size = 0.32f + smokeLevel * 0.22f,
                r = dark, g = dark, b = dark, alpha = 0.52f * smokeLevel
            )
        }
    }

    fun steeringWheelAngleDeg(vehicle: VehicleInstance): Float {
        val renderCfg = VehicleStabilitySpec.DEFAULT.render
        val rawSteer = if (vehicle.renderPoseInitialized) vehicle.renderSteerAngleDeg else vehicle.steerAngleDeg
        val safeSteer = if (rawSteer.isFinite()) rawSteer else 0f
        return if (vehicle.category.isTwoWheeler) {
            (safeSteer * 0.95f).coerceIn(-renderCfg.maxHandlebarVisualDeg, renderCfg.maxHandlebarVisualDeg)
        } else {
            (safeSteer * 5.2f).coerceIn(-renderCfg.maxSteeringWheelVisualDeg, renderCfg.maxSteeringWheelVisualDeg)
        }
    }

    fun computeSeatedDriverTransform(
        vehicle: VehicleInstance,
        cameraMode: VehicleCameraMode
    ): SeatedDriverTransform {
        val cat = vehicle.category
        val pos = if (vehicle.renderPoseInitialized) vehicle.renderPosition else vehicle.position
        val yawDeg = if (vehicle.renderPoseInitialized) vehicle.renderYawDeg else vehicle.yawDeg
        val pitchDeg = if (vehicle.renderPoseInitialized) vehicle.renderPitchDeg else vehicle.pitchDeg
        val rollDeg = if (vehicle.renderPoseInitialized) vehicle.renderRollDeg else vehicle.rollDeg
        val leanDeg = if (vehicle.renderPoseInitialized) vehicle.renderLeanDeg else vehicle.leanDeg

        val sinY = MathUtil.sinDeg(yawDeg)
        val cosY = MathUtil.cosDeg(yawDeg)
        val leftX = cosY
        val leftZ = -sinY

        val sx = cat.seatOffset.x
        val sy = cat.seatOffset.y
        val sz = cat.seatOffset.z

        // Exact Phase 2.4 seat-to-pelvis alignment so drivers sit flush on seats with zero roof clipping
        val seatedLocalY = when (cat.driveType) {
            VehicleDriveType.MOTORCYCLE -> sy - 0.68f
            VehicleDriveType.BICYCLE -> sy - 0.72f
            VehicleDriveType.FOUR_WHEEL -> minOf(sy - 0.50f, cat.heightMeters - 1.56f)
        }

        // Slight inward shift for 2-wheel lean so rider stays centered over saddle
        val leanShift = if (cat.isTwoWheeler) MathUtil.sinDeg(leanDeg) * 0.35f else 0f
        val worldX = pos.x + sinY * sz + leftX * (sx - leanShift)
        val worldY = pos.y + seatedLocalY
        val worldZ = pos.z + cosY * sz + leftZ * (sx - leanShift)

        val hideCockpit = cameraMode == VehicleCameraMode.COCKPIT || cameraMode == VehicleCameraMode.HOOD
        return SeatedDriverTransform(
            position = Vec3(worldX, worldY, worldZ),
            yawDeg = yawDeg,
            pitchDeg = pitchDeg,
            rollDeg = if (cat.isTwoWheeler) leanDeg else rollDeg * 0.5f,
            hideForCockpit = hideCockpit
        )
    }

    fun activeParticleCount(): Int {
        var count = 0
        for (i in 0 until MAX_PARTICLES) {
            if (particles[i].active) count++
        }
        return count
    }

    fun clearParticles() {
        for (i in 0 until MAX_PARTICLES) {
            particles[i].active = false
        }
    }

    private fun spawnParticle(
        type: VehicleParticleType,
        x: Float,
        y: Float,
        z: Float,
        vx: Float,
        vy: Float,
        vz: Float,
        maxAge: Float,
        size: Float,
        r: Float,
        g: Float,
        b: Float,
        alpha: Float
    ) {
        val p = particles[nextCursor]
        nextCursor = (nextCursor + 1) % MAX_PARTICLES
        p.active = true
        p.type = type
        p.x = x
        p.y = y
        p.z = z
        p.vx = vx
        p.vy = vy
        p.vz = vz
        p.age = 0f
        p.maxAge = maxAge
        p.size = size
        p.r = r
        p.g = g
        p.b = b
        p.alpha = alpha
    }
}
