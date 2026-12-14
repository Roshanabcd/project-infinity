package com.example.game.vehicle

import com.example.game.math.MathUtil
import com.example.game.math.Vec3
import com.example.game.physics.PhysicsSystem
import kotlin.math.abs

/**
 * Dedicated multi-mode driving camera manager:
 * - 4 distinct modes: Chase Far, Chase Close, Cockpit / Rider View, Hood View
 * - Tailored framing distances and heights for 4-wheel cars/trucks AND 2-wheel motorcycles/bicycles
 * - Speed-dependent dynamic pull-back & FOV scaling (54 deg .. 64 deg)
 * - Smooth manual camera orbit with automatic behind-vehicle re-centering while driving
 * - Physics raycast wall/terrain occlusion prevention so camera never clips inside buildings
 */
class VehicleCameraManager {
    var mode: VehicleCameraMode = VehicleCameraMode.CHASE_FAR
        private set

    var yawDeg: Float = 180f
        private set
    var pitchDeg: Float = 13f
        private set
    var currentFovDeg: Float = 56f
        private set

    var eyePosition: Vec3 = Vec3(0f, 3f, 8f)
        private set
    var lookTarget: Vec3 = Vec3.ZERO
        private set

    private var orbitYawOffsetDeg: Float = 0f
    private var orbitPitchOffsetDeg: Float = 0f
    private var timeSinceManualOrbit: Float = 10f
    private var actualDistance: Float = 6.8f
    private var smoothedFocus: Vec3 = Vec3.ZERO
    private var initialized: Boolean = false

    fun snapToVehicle(vehicle: VehicleInstance, desiredMode: VehicleCameraMode = mode) {
        mode = desiredMode
        yawDeg = vehicle.yawDeg
        pitchDeg = defaultPitch(vehicle.category, mode)
        orbitYawOffsetDeg = 0f
        orbitPitchOffsetDeg = 0f
        timeSinceManualOrbit = 10f
        actualDistance = baseChaseDistance(vehicle.category, mode)
        currentFovDeg = baseFov(mode)
        smoothedFocus = vehicleFocusPoint(vehicle)
        initialized = true
        computeImmediatePose(vehicle, physics = null, dt = 1f, instant = true)
    }

    fun cycleMode(vehicle: VehicleInstance?): VehicleCameraMode {
        val values = VehicleCameraMode.entries
        mode = values[(mode.ordinal + 1) % values.size]
        orbitYawOffsetDeg = 0f
        orbitPitchOffsetDeg = 0f
        if (vehicle != null) {
            actualDistance = baseChaseDistance(vehicle.category, mode)
        }
        return mode
    }

    fun setMode(newMode: VehicleCameraMode) {
        mode = newMode
        orbitYawOffsetDeg = 0f
        orbitPitchOffsetDeg = 0f
    }

    fun update(
        vehicle: VehicleInstance,
        lookDeltaX: Float,
        lookDeltaY: Float,
        sensitivity: Float,
        invertY: Boolean,
        physics: PhysicsSystem,
        dt: Float
    ) {
        val safeDt = dt.coerceIn(0f, 0.05f)
        if (!initialized) {
            snapToVehicle(vehicle, mode)
            return
        }

        val hasLook = abs(lookDeltaX) > 0.01f || abs(lookDeltaY) > 0.01f
        if (hasLook) {
            timeSinceManualOrbit = 0f
            val yScale = 0.24f * sensitivity
            val pScale = 0.16f * sensitivity * (if (invertY) -1f else 1f)
            orbitYawOffsetDeg = MathUtil.normalizeAngleDeg(orbitYawOffsetDeg - lookDeltaX * yScale)
            orbitPitchOffsetDeg = (orbitPitchOffsetDeg + lookDeltaY * pScale).coerceIn(-12f, 32f)
        } else {
            timeSinceManualOrbit += safeDt
            // Smoothly re-center behind vehicle once driver is moving and stops panning
            val recenterRate = if (abs(vehicle.forwardSpeedMps) > 2.2f && timeSinceManualOrbit > 1.35f) 3.8f else 0.7f
            orbitYawOffsetDeg = MathUtil.damp(orbitYawOffsetDeg, 0f, recenterRate, safeDt)
            orbitPitchOffsetDeg = MathUtil.damp(orbitPitchOffsetDeg, 0f, recenterRate, safeDt)
        }

        // Dynamic FOV widens subtly at high speeds for exhilarating road-speed sensation
        val speedFrac = (vehicle.speedKmh / vehicle.category.maxSpeedKmh.coerceAtLeast(30f)).coerceIn(0f, 1f)
        val targetFov = baseFov(mode) + speedFrac * (if (mode == VehicleCameraMode.COCKPIT) 6f else 9f)
        currentFovDeg = MathUtil.damp(currentFovDeg, targetFov, 6.5f, safeDt)

        val targetFocus = vehicleFocusPoint(vehicle)
        smoothedFocus = Vec3(
            x = MathUtil.damp(smoothedFocus.x, targetFocus.x, 18f, safeDt),
            y = MathUtil.damp(smoothedFocus.y, targetFocus.y, 16f, safeDt),
            z = MathUtil.damp(smoothedFocus.z, targetFocus.z, 18f, safeDt)
        )

        computeImmediatePose(vehicle, physics, safeDt, instant = false)
    }

    private fun computeImmediatePose(
        vehicle: VehicleInstance,
        physics: PhysicsSystem?,
        dt: Float,
        instant: Boolean
    ) {
        val cat = vehicle.category
        val sinV = MathUtil.sinDeg(vehicle.yawDeg)
        val cosV = MathUtil.cosDeg(vehicle.yawDeg)
        val leftX = cosV
        val leftZ = -sinV

        when (mode) {
            VehicleCameraMode.COCKPIT, VehicleCameraMode.HOOD -> {
                val local = if (mode == VehicleCameraMode.COCKPIT) cat.cockpitCamOffset else cat.hoodCamOffset
                val eyeX = vehicle.position.x + sinV * local.z + leftX * local.x
                val eyeY = vehicle.position.y + local.y
                val eyeZ = vehicle.position.z + cosV * local.z + leftZ * local.x
                eyePosition = Vec3(eyeX, eyeY, eyeZ)

                val lookYaw = MathUtil.normalizeAngleDeg(vehicle.yawDeg + orbitYawOffsetDeg.coerceIn(-75f, 75f))
                val lookPitch = (orbitPitchOffsetDeg * 0.6f + vehicle.pitchDeg * 0.45f).coerceIn(-18f, 22f)
                yawDeg = lookYaw
                pitchDeg = lookPitch

                val lsY = MathUtil.sinDeg(lookYaw)
                val lcY = MathUtil.cosDeg(lookYaw)
                val lpSin = MathUtil.sinDeg(-lookPitch)
                val lpCos = MathUtil.cosDeg(-lookPitch)
                lookTarget = Vec3(
                    eyeX + lsY * lpCos * 18f,
                    eyeY + lpSin * 18f,
                    eyeZ + lcY * lpCos * 18f
                )
            }
            VehicleCameraMode.CHASE_FAR, VehicleCameraMode.CHASE_CLOSE -> {
                // Reverse looks gently from front-quarter or stays behind depending on orbit
                val reverseBias = if (vehicle.forwardSpeedMps < -2.8f && timeSinceManualOrbit > 1.2f) 180f else 0f
                val targetYaw = MathUtil.normalizeAngleDeg(vehicle.yawDeg + reverseBias + orbitYawOffsetDeg)
                yawDeg = if (instant) targetYaw else MathUtil.dampAngleDeg(yawDeg, targetYaw, 8.5f, dt)

                val targetPitch = (defaultPitch(cat, mode) + orbitPitchOffsetDeg).coerceIn(3f, 44f)
                pitchDeg = if (instant) targetPitch else MathUtil.damp(pitchDeg, targetPitch, 9f, dt)

                val speedFrac = (vehicle.speedKmh / cat.maxSpeedKmh.coerceAtLeast(30f)).coerceIn(0f, 1f)
                val desiredDist = baseChaseDistance(cat, mode) + speedFrac * (if (cat.isTwoWheeler) 0.9f else 1.55f)

                val cosP = MathUtil.cosDeg(pitchDeg)
                val sinP = MathUtil.sinDeg(pitchDeg)
                val sinY = MathUtil.sinDeg(yawDeg)
                val cosY = MathUtil.cosDeg(yawDeg)

                val offsetDir = Vec3(-sinY * cosP, sinP, -cosY * cosP).normalized()
                val safeDist = physics?.raycastCameraDistance(smoothedFocus, offsetDir, desiredDist, wallMargin = 0.55f)
                    ?: desiredDist
                actualDistance = if (instant) {
                    safeDist
                } else {
                    val sharpness = if (safeDist < actualDistance) 26f else 6.5f
                    MathUtil.damp(actualDistance, safeDist, sharpness, dt)
                }

                val rawEye = smoothedFocus + offsetDir * actualDistance
                eyePosition = Vec3(rawEye.x, rawEye.y.coerceAtLeast(vehicle.position.y + 0.65f), rawEye.z)
                lookTarget = Vec3(
                    smoothedFocus.x + sinY * 3.8f,
                    smoothedFocus.y + 0.18f,
                    smoothedFocus.z + cosY * 3.8f
                )
            }
        }
    }

    private fun vehicleFocusPoint(v: VehicleInstance): Vec3 {
        val h = if (v.category.isTwoWheeler) 1.15f else (v.category.heightMeters * 0.78f).coerceIn(1.1f, 1.9f)
        return Vec3(v.position.x, v.position.y + h, v.position.z)
    }

    private fun baseChaseDistance(cat: VehicleCategory, m: VehicleCameraMode): Float = when {
        cat.isTwoWheeler && m == VehicleCameraMode.CHASE_CLOSE -> 3.6f
        cat.isTwoWheeler -> 4.8f
        cat == VehicleCategory.DELIVERY_VAN || cat == VehicleCategory.PICKUP_TRUCK ->
            if (m == VehicleCameraMode.CHASE_CLOSE) 6.0f else 7.8f
        m == VehicleCameraMode.CHASE_CLOSE -> 5.1f
        else -> 6.8f
    }

    private fun defaultPitch(cat: VehicleCategory, m: VehicleCameraMode): Float = when (m) {
        VehicleCameraMode.CHASE_FAR -> if (cat.isTwoWheeler) 13f else 14f
        VehicleCameraMode.CHASE_CLOSE -> 10.5f
        VehicleCameraMode.COCKPIT, VehicleCameraMode.HOOD -> 0f
    }

    private fun baseFov(m: VehicleCameraMode): Float = when (m) {
        VehicleCameraMode.CHASE_FAR -> 56f
        VehicleCameraMode.CHASE_CLOSE -> 58f
        VehicleCameraMode.COCKPIT -> 62f
        VehicleCameraMode.HOOD -> 60f
    }
}
