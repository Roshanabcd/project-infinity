package com.example.game.physics

import com.example.game.vehicle.VehicleCategory
import com.example.game.vehicle.VehicleInstance
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Yaw-oriented bounding box collider (OBB) in world space (+Y up, local +Z forward, local +X left).
 *
 * Used for dynamic solid entities such as parked and autonomous traffic vehicles so on-foot
 * characters collide accurately with rotated vehicle hulls without axis-aligned inflation.
 * Mutable fields allow zero-allocation reuse in per-frame physics scratch pools.
 */
class OrientedBoxCollider(
    var id: String = "",
    var centerX: Float = 0f,
    var minY: Float = 0f,
    var centerZ: Float = 0f,
    var maxY: Float = 1f,
    var halfWidth: Float = 1f,
    var halfLength: Float = 2f,
    var sinYaw: Float = 0f,
    var cosYaw: Float = 1f,
    var allowRoofStand: Boolean = true
) {
    /**
     * Configures this OBB from a world-space vehicle pivot (x, y, z, yawDeg) and its
     * canonical [VehicleCollisionProfile].
     */
    fun setFromVehicle(
        vehicleId: String,
        x: Float,
        y: Float,
        z: Float,
        yawDeg: Float,
        profile: VehicleCollisionProfile
    ) {
        val rad = Math.toRadians(yawDeg.toDouble())
        val s = sin(rad).toFloat()
        val c = cos(rad).toFloat()
        // Shift OBB center along vehicle local +Z forward vector by profile.centerZ
        id = vehicleId
        centerX = x + s * profile.centerZ
        minY = y + profile.minY
        centerZ = z + c * profile.centerZ
        maxY = minY + profile.height
        halfWidth = profile.halfWidth
        halfLength = profile.halfLength
        sinYaw = s
        cosYaw = c
        allowRoofStand = profile.roofWalkable
    }

    /** Projects world point (px, pz) into this OBB's local X axis (left/driver side). */
    fun worldToLocalX(px: Float, pz: Float): Float {
        val dx = px - centerX
        val dz = pz - centerZ
        return dx * cosYaw - dz * sinYaw
    }

    /** Projects world point (px, pz) into this OBB's local Z axis (forward/nose). */
    fun worldToLocalZ(px: Float, pz: Float): Float {
        val dx = px - centerX
        val dz = pz - centerZ
        return dx * sinYaw + dz * cosYaw
    }

    /**
     * Returns true if a horizontal circle at (px, pz) with [radius] overlaps this OBB's XZ footprint.
     */
    fun intersectsCircleXZ(px: Float, pz: Float, radius: Float): Boolean {
        val lx = worldToLocalX(px, pz)
        val lz = worldToLocalZ(px, pz)
        val clampedX = lx.coerceIn(-halfWidth, halfWidth)
        val clampedZ = lz.coerceIn(-halfLength, halfLength)
        val rx = lx - clampedX
        val rz = lz - clampedZ
        return rx * rx + rz * rz < radius * radius
    }

    /**
     * Signed clearance from the circle boundary to this OBB's XZ surface:
     * negative = penetrating; 0 = touching; positive = clear separation in meters.
     */
    fun signedClearanceXZ(px: Float, pz: Float, radius: Float): Float {
        val lx = worldToLocalX(px, pz)
        val lz = worldToLocalZ(px, pz)
        val ax = abs(lx) - halfWidth
        val az = abs(lz) - halfLength
        val outsideDist = if (ax > 0f || az > 0f) {
            val ox = maxOf(ax, 0f)
            val oz = maxOf(az, 0f)
            sqrt(ox * ox + oz * oz)
        } else {
            maxOf(ax, az) // negative when center is strictly inside the box
        }
        return outsideDist - radius
    }
}

/**
 * Engine-agnostic vehicle collision dimensions matching
 * `assets/specs/vehicle_collision_specs.json` and `COLLISION_SPEC.md`.
 */
data class VehicleCollisionProfile(
    val id: String,
    val halfWidth: Float,
    val halfLength: Float,
    val height: Float,
    val centerZ: Float,
    val minY: Float = 0f,
    val roofWalkable: Boolean = true,
    val exitSideClearance: Float,
    val exitEndClearance: Float
)

/**
 * Canonical Phase 3.3.4-R1 collision profiles for all 8 vehicle categories.
 *
 * Dimensions are verified directly against each 3D GLB's chassis, wheel, and front/rear bumper
 * bounds and synchronized 1:1 with `assets/specs/vehicle_collision_specs.json` for Linux and
 * Windows Godot cross-platform parity.
 */
object VehicleCollisionSpecs {
    const val SPEC_VERSION = 1
    const val PLAYER_RADIUS = 0.38f
    const val MAX_HORIZONTAL_SUBSTEP = 0.17f
    const val ROOF_LANDING_TOLERANCE = 0.18f

    private val profiles: Map<VehicleCategory, VehicleCollisionProfile> = mapOf(
        VehicleCategory.SPORTS_CAR to VehicleCollisionProfile(
            id = "sports_car",
            halfWidth = 0.99f,
            halfLength = 2.31f,
            height = 1.26f,
            centerZ = 0.023f,
            minY = 0f,
            roofWalkable = true,
            exitSideClearance = 1.83f,
            exitEndClearance = 3.25f
        ),
        VehicleCategory.LUXURY_SEDAN to VehicleCollisionProfile(
            id = "luxury_sedan",
            halfWidth = 0.97f,
            halfLength = 2.46f,
            height = 1.46f,
            centerZ = 0.032f,
            minY = 0f,
            roofWalkable = true,
            exitSideClearance = 1.81f,
            exitEndClearance = 3.40f
        ),
        VehicleCategory.COMPACT_HATCHBACK to VehicleCollisionProfile(
            id = "compact_hatchback",
            halfWidth = 0.89f,
            halfLength = 1.95f,
            height = 1.48f,
            centerZ = 0.023f,
            minY = 0f,
            roofWalkable = true,
            exitSideClearance = 1.73f,
            exitEndClearance = 2.90f
        ),
        VehicleCategory.SUV to VehicleCollisionProfile(
            id = "suv",
            halfWidth = 1.04f,
            halfLength = 2.43f,
            height = 1.91f,
            centerZ = 0.022f,
            minY = 0f,
            roofWalkable = true,
            exitSideClearance = 1.88f,
            exitEndClearance = 3.38f
        ),
        VehicleCategory.PICKUP_TRUCK to VehicleCollisionProfile(
            id = "pickup_truck",
            halfWidth = 1.06f,
            halfLength = 2.67f,
            height = 1.88f,
            centerZ = 0.022f,
            minY = 0f,
            roofWalkable = true,
            exitSideClearance = 1.90f,
            exitEndClearance = 3.62f
        ),
        VehicleCategory.DELIVERY_VAN to VehicleCollisionProfile(
            id = "delivery_van",
            halfWidth = 1.04f,
            halfLength = 2.64f,
            height = 2.26f,
            centerZ = -0.028f,
            minY = 0f,
            roofWalkable = true,
            exitSideClearance = 1.88f,
            exitEndClearance = 3.60f
        ),
        VehicleCategory.MOTORCYCLE to VehicleCollisionProfile(
            id = "motorcycle",
            halfWidth = 0.42f,
            halfLength = 1.08f,
            height = 1.20f,
            centerZ = 0f,
            minY = 0f,
            roofWalkable = true,
            exitSideClearance = 1.27f,
            exitEndClearance = 2.13f
        ),
        VehicleCategory.BICYCLE to VehicleCollisionProfile(
            id = "bicycle",
            halfWidth = 0.34f,
            halfLength = 0.94f,
            height = 1.06f,
            centerZ = 0f,
            minY = 0f,
            roofWalkable = true,
            exitSideClearance = 1.19f,
            exitEndClearance = 1.98f
        )
    )

    fun forCategory(category: VehicleCategory): VehicleCollisionProfile =
        profiles.getValue(category)

    fun allProfiles(): Collection<VehicleCollisionProfile> = profiles.values

    fun buildCollider(vehicle: VehicleInstance, out: OrientedBoxCollider = OrientedBoxCollider()): OrientedBoxCollider {
        out.setFromVehicle(
            vehicleId = vehicle.id,
            x = vehicle.position.x,
            y = vehicle.position.y,
            z = vehicle.position.z,
            yawDeg = vehicle.yawDeg,
            profile = forCategory(vehicle.category)
        )
        return out
    }
}
