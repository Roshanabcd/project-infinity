package com.example.game.math

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

data class Vec3(
    val x: Float = 0f,
    val y: Float = 0f,
    val z: Float = 0f
) {
    operator fun plus(other: Vec3) = Vec3(x + other.x, y + other.y, z + other.z)
    operator fun minus(other: Vec3) = Vec3(x - other.x, y - other.y, z - other.z)
    operator fun times(scalar: Float) = Vec3(x * scalar, y * scalar, z * scalar)

    fun length(): Float = sqrt(x * x + y * y + z * z)
    fun lengthXZ(): Float = sqrt(x * x + z * z)
    fun distanceTo(other: Vec3): Float = (this - other).length()

    fun normalized(): Vec3 {
        val len = length()
        return if (len > 1e-6f) Vec3(x / len, y / len, z / len) else ZERO
    }

    fun dot(other: Vec3): Float = x * other.x + y * other.y + z * other.z

    fun cross(other: Vec3): Vec3 = Vec3(
        y * other.z - z * other.y,
        z * other.x - x * other.z,
        x * other.y - y * other.x
    )

    companion object {
        val ZERO = Vec3(0f, 0f, 0f)
        val UP = Vec3(0f, 1f, 0f)
    }
}

data class AABB(
    val minX: Float,
    val minY: Float,
    val minZ: Float,
    val maxX: Float,
    val maxY: Float,
    val maxZ: Float,
    val tag: String = ""
) {
    val centerX: Float get() = (minX + maxX) * 0.5f
    val centerY: Float get() = (minY + maxY) * 0.5f
    val centerZ: Float get() = (minZ + maxZ) * 0.5f
    val halfSizeX: Float get() = (maxX - minX) * 0.5f
    val halfSizeY: Float get() = (maxY - minY) * 0.5f
    val halfSizeZ: Float get() = (maxZ - minZ) * 0.5f

    fun containsXZ(x: Float, z: Float): Boolean =
        x in minX..maxX && z in minZ..maxZ

    /**
     * Slab method ray-AABB intersection for camera collision avoidance.
     * Returns distance t in [0, maxDist] or null if no hit.
     */
    fun rayIntersect(origin: Vec3, dir: Vec3, maxDist: Float): Float? {
        var tMin = 0f
        var tMax = maxDist

        // X slab
        if (abs(dir.x) < 1e-6f) {
            if (origin.x < minX || origin.x > maxX) return null
        } else {
            val invD = 1f / dir.x
            var t1 = (minX - origin.x) * invD
            var t2 = (maxX - origin.x) * invD
            if (t1 > t2) { val tmp = t1; t1 = t2; t2 = tmp }
            tMin = max(tMin, t1)
            tMax = min(tMax, t2)
            if (tMin > tMax) return null
        }

        // Y slab
        if (abs(dir.y) < 1e-6f) {
            if (origin.y < minY || origin.y > maxY) return null
        } else {
            val invD = 1f / dir.y
            var t1 = (minY - origin.y) * invD
            var t2 = (maxY - origin.y) * invD
            if (t1 > t2) { val tmp = t1; t1 = t2; t2 = tmp }
            tMin = max(tMin, t1)
            tMax = min(tMax, t2)
            if (tMin > tMax) return null
        }

        // Z slab
        if (abs(dir.z) < 1e-6f) {
            if (origin.z < minZ || origin.z > maxZ) return null
        } else {
            val invD = 1f / dir.z
            var t1 = (minZ - origin.z) * invD
            var t2 = (maxZ - origin.z) * invD
            if (t1 > t2) { val tmp = t1; t1 = t2; t2 = tmp }
            tMin = max(tMin, t1)
            tMax = min(tMax, t2)
            if (tMin > tMax) return null
        }

        return if (tMin >= 0f && tMin <= maxDist) tMin else null
    }
}

/**
 * Six-plane view frustum extracted from a column-major 4x4 View-Projection matrix.
 * Used for real-time frustum culling in InfinityRenderer.
 */
class Frustum {
    private val planes = Array(6) { FloatArray(4) }

    fun extractFromVP(m: FloatArray) {
        // Left: row3 + row0
        setPlane(0, m[3] + m[0], m[7] + m[4], m[11] + m[8], m[15] + m[12])
        // Right: row3 - row0
        setPlane(1, m[3] - m[0], m[7] - m[4], m[11] - m[8], m[15] - m[12])
        // Bottom: row3 + row1
        setPlane(2, m[3] + m[1], m[7] + m[5], m[11] + m[9], m[15] + m[13])
        // Top: row3 - row1
        setPlane(3, m[3] - m[1], m[7] - m[5], m[11] - m[9], m[15] - m[13])
        // Near: row3 + row2
        setPlane(4, m[3] + m[2], m[7] + m[6], m[11] + m[10], m[15] + m[14])
        // Far: row3 - row2
        setPlane(5, m[3] - m[2], m[7] - m[6], m[11] - m[10], m[15] - m[14])
    }

    private fun setPlane(i: Int, a: Float, b: Float, c: Float, d: Float) {
        val len = sqrt(a * a + b * b + c * c).coerceAtLeast(1e-6f)
        planes[i][0] = a / len
        planes[i][1] = b / len
        planes[i][2] = c / len
        planes[i][3] = d / len
    }

    fun intersectsAABB(box: AABB): Boolean {
        for (i in 0 until 6) {
            val p = planes[i]
            val px = if (p[0] >= 0f) box.maxX else box.minX
            val py = if (p[1] >= 0f) box.maxY else box.minY
            val pz = if (p[2] >= 0f) box.maxZ else box.minZ
            if (p[0] * px + p[1] * py + p[2] * pz + p[3] < 0f) {
                return false
            }
        }
        return true
    }
}

object MathUtil {
    const val DEG_TO_RAD = (PI / 180.0).toFloat()
    const val RAD_TO_DEG = (180.0 / PI).toFloat()

    fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t.coerceIn(0f, 1f)

    fun damp(current: Float, target: Float, sharpness: Float, dt: Float): Float {
        val factor = 1f - kotlin.math.exp((-sharpness * dt).toDouble()).toFloat()
        return lerp(current, target, factor)
    }

    fun normalizeAngleDeg(angle: Float): Float {
        var a = angle % 360f
        if (a > 180f) a -= 360f
        if (a < -180f) a += 360f
        return a
    }

    fun lerpAngleDeg(current: Float, target: Float, t: Float): Float {
        val diff = normalizeAngleDeg(target - current)
        return normalizeAngleDeg(current + diff * t.coerceIn(0f, 1f))
    }

    fun dampAngleDeg(current: Float, target: Float, sharpness: Float, dt: Float): Float {
        val factor = 1f - kotlin.math.exp((-sharpness * dt).toDouble()).toFloat()
        return lerpAngleDeg(current, target, factor)
    }

    fun atan2Deg(x: Float, z: Float): Float = atan2(x, z) * RAD_TO_DEG

    fun sinDeg(deg: Float): Float = sin(deg * DEG_TO_RAD)
    fun cosDeg(deg: Float): Float = cos(deg * DEG_TO_RAD)
}
