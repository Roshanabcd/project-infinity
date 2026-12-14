package com.example.game.engine

import com.example.game.future.DynamicAtmosphereHook
import com.example.game.future.WeatherCondition
import com.example.game.math.MathUtil
import com.example.game.math.Vec3
import com.example.game.vehicle.VehicleInstance
import kotlin.math.floor
import kotlin.math.round
import kotlin.math.sqrt

/**
 * Centralized Phase 2.4 Linear Lighting, Stabilized Shadow Frustum & Local Illumination Coordinator.
 *
 * Designed with clean architectural hooks for future dynamic day/night cycles and weather systems,
 * while rendering the rich golden-hour Infinity Bay atmosphere in Phase 2.4.
 */
data class LightingEnvironment(
    val sunDirection: Vec3 = Vec3(0.46f, 0.72f, 0.52f).normalized(),
    val sunColorLinear: Vec3 = Vec3(1.58f, 1.16f, 0.78f),
    val skyAmbientLinear: Vec3 = Vec3(0.24f, 0.34f, 0.58f),
    val groundBounceLinear: Vec3 = Vec3(0.14f, 0.10f, 0.08f),
    val fogColorLinear: Vec3 = Vec3(0.58f, 0.34f, 0.24f),
    val cloudTintLinear: Vec3 = Vec3(1.05f, 0.66f, 0.45f),
    val headlightPos: Vec3 = Vec3.ZERO,
    val headlightDir: Vec3 = Vec3(0f, -0.1f, 1f),
    val headlightStrength: Float = 0f,
    val streetlightPos: Vec3 = Vec3(0f, 6.2f, 0f),
    val streetlightStrength: Float = 0.28f
)

class LightingSystem(
    private val atmosphereHook: DynamicAtmosphereHook = GoldenHourStaticAtmosphere
) {
    private val lightView = FloatArray(16)
    private val lightProj = FloatArray(16)

    var environment: LightingEnvironment = LightingEnvironment()
        private set

    /**
     * Updates dynamic local light pools (active vehicle headlights & nearest urban streetlight pool)
     * with zero per-frame heavy allocations.
     */
    fun updateDynamicLights(
        activeVehicle: VehicleInstance?,
        focusPosition: Vec3
    ): LightingEnvironment {
        val hlStrength: Float
        val hlPos: Vec3
        val hlDir: Vec3
        if (activeVehicle != null && activeVehicle.headlightsOn && !activeVehicle.category.isTwoWheeler) {
            val sinY = MathUtil.sinDeg(activeVehicle.yawDeg)
            val cosY = MathUtil.cosDeg(activeVehicle.yawDeg)
            val noseDist = activeVehicle.category.halfLength + 0.15f
            hlPos = Vec3(
                activeVehicle.position.x + sinY * noseDist,
                activeVehicle.position.y + 0.78f,
                activeVehicle.position.z + cosY * noseDist
            )
            hlDir = Vec3(sinY, -0.14f, cosY).normalized()
            hlStrength = 1.0f
        } else if (activeVehicle != null && activeVehicle.headlightsOn && activeVehicle.category.hasEngine) {
            val sinY = MathUtil.sinDeg(activeVehicle.yawDeg)
            val cosY = MathUtil.cosDeg(activeVehicle.yawDeg)
            hlPos = Vec3(
                activeVehicle.position.x + sinY * 0.95f,
                activeVehicle.position.y + 0.92f,
                activeVehicle.position.z + cosY * 0.95f
            )
            hlDir = Vec3(sinY, -0.12f, cosY).normalized()
            hlStrength = 0.85f
        } else {
            hlPos = Vec3.ZERO
            hlDir = Vec3(0f, -0.12f, 1f)
            hlStrength = 0f
        }

        // Nearest deterministic urban avenue lamp grid point (every 34m along roads)
        val lampSpacing = 34f
        val snapX = round(focusPosition.x / lampSpacing) * lampSpacing
        val snapZ = round(focusPosition.z / lampSpacing) * lampSpacing
        val lampPos = Vec3(snapX, focusPosition.y + 5.8f, snapZ)

        environment = environment.copy(
            headlightPos = hlPos,
            headlightDir = hlDir,
            headlightStrength = hlStrength,
            streetlightPos = lampPos,
            streetlightStrength = 0.24f
        )
        return environment
    }

    /**
     * Computes a texel-snapped orthographic directional shadow view-projection matrix centered on
     * [focus] so moving the player or driving fast does not cause shimmering/swimming shadow edges.
     * Pure-Kotlin column-major matrix math so it runs identically on Android GPU threads and JVM tests.
     */
    fun computeStabilizedShadowMatrix(
        focus: Vec3,
        shadowHalfExtent: Float,
        shadowMapSize: Int,
        outLightSpaceMatrix: FloatArray
    ) {
        val sun = environment.sunDirection
        val half = shadowHalfExtent.coerceIn(18f, 95f)
        val res = shadowMapSize.coerceAtLeast(256)

        val sunDist = half * 1.9f
        setLookAtColumnMajor(
            lightView,
            sun.x * sunDist, sun.y * sunDist, sun.z * sunDist,
            0f, 0f, 0f,
            0f, 1f, 0f
        )

        val lx = lightView[0] * focus.x + lightView[4] * focus.y + lightView[8] * focus.z + lightView[12]
        val ly = lightView[1] * focus.x + lightView[5] * focus.y + lightView[9] * focus.z + lightView[13]
        val lz = lightView[2] * focus.x + lightView[6] * focus.y + lightView[10] * focus.z + lightView[14]

        val worldUnitsPerTexel = (half * 2f) / res.toFloat()
        val snappedLx = floor(lx / worldUnitsPerTexel) * worldUnitsPerTexel
        val snappedLy = floor(ly / worldUnitsPerTexel) * worldUnitsPerTexel

        val left = snappedLx - half
        val right = snappedLx + half
        val bottom = snappedLy - half
        val top = snappedLy + half
        val near = (-lz - half * 2.2f).coerceAtLeast(1f)
        val far = (-lz + half * 2.4f).coerceAtLeast(near + 60f)

        setOrthoColumnMajor(lightProj, left, right, bottom, top, near, far)
        multiplyColumnMajor(outLightSpaceMatrix, lightProj, lightView)
    }

    fun currentAtmosphereHook(): DynamicAtmosphereHook = atmosphereHook

    companion object {
        val GoldenHourStaticAtmosphere = object : DynamicAtmosphereHook {
            override fun getTimeOfDayNormalized(): Float = 0.72f
            override fun getWeatherCondition(): WeatherCondition = WeatherCondition.CLEAR
            override fun getCloudCoverage(): Float = 0.34f
        }

        private fun setLookAtColumnMajor(
            m: FloatArray,
            eyeX: Float, eyeY: Float, eyeZ: Float,
            centerX: Float, centerY: Float, centerZ: Float,
            upX: Float, upY: Float, upZ: Float
        ) {
            var fx = centerX - eyeX
            var fy = centerY - eyeY
            var fz = centerZ - eyeZ
            val rlf = 1f / sqrt(fx * fx + fy * fy + fz * fz).coerceAtLeast(1e-6f)
            fx *= rlf; fy *= rlf; fz *= rlf

            var sx = fy * upZ - fz * upY
            var sy = fz * upX - fx * upZ
            var sz = fx * upY - fy * upX
            val rls = 1f / sqrt(sx * sx + sy * sy + sz * sz).coerceAtLeast(1e-6f)
            sx *= rls; sy *= rls; sz *= rls

            val ux = sy * fz - sz * fy
            val uy = sz * fx - sx * fz
            val uz = sx * fy - sy * fx

            m[0] = sx; m[4] = sy; m[8] = sz; m[12] = -(sx * eyeX + sy * eyeY + sz * eyeZ)
            m[1] = ux; m[5] = uy; m[9] = uz; m[13] = -(ux * eyeX + uy * eyeY + uz * eyeZ)
            m[2] = -fx; m[6] = -fy; m[10] = -fz; m[14] = (fx * eyeX + fy * eyeY + fz * eyeZ)
            m[3] = 0f; m[7] = 0f; m[11] = 0f; m[15] = 1f
        }

        private fun setOrthoColumnMajor(
            m: FloatArray,
            left: Float, right: Float,
            bottom: Float, top: Float,
            near: Float, far: Float
        ) {
            val rWidth = 1f / (right - left)
            val rHeight = 1f / (top - bottom)
            val rDepth = 1f / (far - near)
            m.fill(0f)
            m[0] = 2f * rWidth
            m[5] = 2f * rHeight
            m[10] = -2f * rDepth
            m[12] = -(right + left) * rWidth
            m[13] = -(top + bottom) * rHeight
            m[14] = -(far + near) * rDepth
            m[15] = 1f
        }

        private fun multiplyColumnMajor(out: FloatArray, a: FloatArray, b: FloatArray) {
            for (col in 0 until 4) {
                val c4 = col * 4
                val b0 = b[c4]
                val b1 = b[c4 + 1]
                val b2 = b[c4 + 2]
                val b3 = b[c4 + 3]
                for (row in 0 until 4) {
                    out[c4 + row] =
                        a[row] * b0 +
                        a[4 + row] * b1 +
                        a[8 + row] * b2 +
                        a[12 + row] * b3
                }
            }
        }
    }
}
