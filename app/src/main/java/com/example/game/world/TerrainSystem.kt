package com.example.game.world

import com.example.game.math.Vec3
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

enum class TerrainSurfaceType {
    ASPHALT,
    SIDEWALK,
    GRASS,
    SAND,
    DIRT,
    ROCK,
    WATER_BED,
    BRIDGE
}

/**
 * Walkable sloped ramp or elevated road bridge deck integrated cleanly with TerrainSystem & PhysicsSystem.
 */
data class ElevatedDeckSurface(
    val id: String,
    val minX: Float,
    val maxX: Float,
    val minZ: Float,
    val maxZ: Float,
    val deckHeight: Float,
    val rampAxisX: Boolean, // true = ramps along X, false = ramps along Z
    val rampLength: Float   // smooth linear ramp length at both ends of the deck
) {
    fun sampleDeckHeight(x: Float, z: Float): Float? {
        if (x < minX || x > maxX || z < minZ || z > maxZ) return null
        val t = if (rampAxisX) {
            val dStart = x - minX
            val dEnd = maxX - x
            min(dStart, dEnd) / rampLength.coerceAtLeast(1f)
        } else {
            val dStart = z - minZ
            val dEnd = maxZ - z
            min(dStart, dEnd) / rampLength.coerceAtLeast(1f)
        }
        val smooth = smoothstep(t.coerceIn(0f, 1f))
        return deckHeight * smooth
    }

    private fun smoothstep(v: Float): Float = v * v * (3f - 2f * v)
}

/**
 * Deterministic 600m x 600m Terrain & Elevation System:
 * - Flat urban elevation (Y = 0.0m) across Sunset, Downtown, Residential, Industrial, Civic & Transit districts
 * - Natural rolling walkable hills (0m..11.5m, slopes <= 24 deg) & scenic overlook plateau in Pinecrest Hills (NW)
 * - Gentle golden sand beach sloping smoothly into the coastal ocean seabed along Waterfront (South)
 * - Raised walkable bridges and highway overpass ramps with smooth deck height sampling
 * - Zero heap allocations in hot-path height sampling
 */
class TerrainSystem(
    val worldHalfExtent: Float = 296f
) {
    companion object {
        const val WATER_LEVEL = -0.55f
        const val SHORELINE_SAFE_MAX_Z = 216f // Safe wading shoreline limit before deep coastal ocean
    }

    val elevatedDecks: List<ElevatedDeckSurface> = listOf(
        // Highway overpass bridge across Transit District E-W artery (X in [181..199], Z in [-54..+54])
        ElevatedDeckSurface(
            id = "bridge_transit_overpass",
            minX = 181f, maxX = 199f,
            minZ = -56f, maxZ = 56f,
            deckHeight = 4.2f,
            rampAxisX = false,
            rampLength = 24f
        ),
        // Coastal Waterfront Marina Bridge spanning the marina canal (X in [-22..+58], Z in [120..136])
        ElevatedDeckSurface(
            id = "bridge_coastal_marina",
            minX = -26f, maxX = 62f,
            minZ = 120f, maxZ = 136f,
            deckHeight = 3.2f,
            rampAxisX = true,
            rampLength = 22f
        ),
        // Scenic Overlook wooden deck ramp in Countryside
        ElevatedDeckSurface(
            id = "deck_scenic_overlook",
            minX = -254f, maxX = -226f,
            minZ = -254f, maxZ = -226f,
            deckHeight = 0.25f,
            rampAxisX = true,
            rampLength = 4f
        )
    )

    val waterRegions: List<WaterRegionMetadata> = listOf(
        WaterRegionMetadata(
            id = "ocean_infinity_bay",
            name = "Infinity Bay Ocean",
            minX = -300f, minZ = 198f,
            maxX = 110f, maxZ = 300f,
            surfaceY = WATER_LEVEL,
            avgDepthMeters = 4.2f,
            supportsFutureBoats = true
        ),
        WaterRegionMetadata(
            id = "canal_marina_basin",
            name = "Sunset Marina Basin",
            minX = -6f, minZ = 114f,
            maxX = 42f, maxZ = 205f,
            surfaceY = WATER_LEVEL,
            avgDepthMeters = 2.8f,
            supportsFutureBoats = true
        )
    )

    /**
     * Pure terrain base elevation (excluding elevated bridge decks, which depend on currentFootY).
     */
    fun sampleBaseTerrainHeight(x: Float, z: Float): Float {
        var h = 0f

        // 1. Countryside & Natural Environment (NW: x < -104, z < -104) -> smooth walkable rolling hills
        if (x < -102f && z < -102f) {
            val bx = smoothstep((-102f - x) / 36f)
            val bz = smoothstep((-102f - z) / 36f)
            val blend = bx * bz

            // Gentle layered hills + scenic summit plateau around (-240, -240)
            val wave1 = (sin(x * 0.022f + 0.4f) * cos(z * 0.020f - 0.3f) * 0.5f + 0.5f) * 4.8f
            val wave2 = (sin((x + z) * 0.015f) * 0.5f + 0.5f) * 2.2f
            val dxPeak = x - (-240f)
            val dzPeak = z - (-240f)
            val peakDistSq = dxPeak * dxPeak + dzPeak * dzPeak
            val scenicHill = 6.2f * exp(-peakDistSq / (52f * 52f))

            // Flatten dirt road corridors gently so village & viewpoint paths stay easy to walk
            val distRoad = absDistToCountrysideRoad(x, z)
            val roadSmooth = smoothstep((distRoad - 5f) / 14f)
            val rawHills = (wave1 * 0.55f + wave2 * 0.45f) * (0.55f + 0.45f * roadSmooth) + scenicHill
            h += rawHills * blend
        }

        // 2. Coastal Waterfront Beach & Marina Basin (South: z > 152, x < 104)
        if (z > 148f && x < 110f) {
            val eastFade = smoothstep((110f - x) / 24f)
            val beachT = smoothstep((z - 152f) / 68f) // slopes from 0.0m at boardwalk to -2.2m offshore
            h -= 2.2f * beachT * eastFade
        }

        // Marina Basin Channel (x in [-4..40], z in [116..204])
        if (x in -10f..46f && z in 112f..208f) {
            val cx = 1f - smoothstep((kotlin.math.abs(x - 18f) - 16f) / 8f)
            val cz = smoothstep((z - 112f) / 14f)
            val basin = cx * cz
            if (basin > 0.01f) {
                h = min(h, -1.85f * basin)
            }
        }

        return h
    }

    /**
     * Full ground height sample considering both base terrain and elevated bridges/ramps reachable from currentFootY.
     */
    fun sampleGroundHeight(x: Float, z: Float, currentFootY: Float, maxStepUp: Float = 0.35f): Float {
        var bestY = sampleBaseTerrainHeight(x, z)
        for (i in elevatedDecks.indices) {
            val deck = elevatedDecks[i]
            val dh = deck.sampleDeckHeight(x, z) ?: continue
            // Stand on bridge deck if currently near/above it OR walking up its ramp
            val absDeckY = if (deck.id == "deck_scenic_overlook") sampleBaseTerrainHeight(x, z) + dh else dh
            if (absDeckY <= currentFootY + maxStepUp + 0.25f && absDeckY > bestY) {
                bestY = absDeckY
            }
        }
        return bestY
    }

    fun sampleNormal(x: Float, z: Float): Vec3 {
        val eps = 1.0f
        val hL = sampleBaseTerrainHeight(x - eps, z)
        val hR = sampleBaseTerrainHeight(x + eps, z)
        val hD = sampleBaseTerrainHeight(x, z - eps)
        val hU = sampleBaseTerrainHeight(x, z + eps)
        val nx = hL - hR
        val ny = 2f * eps
        val nz = hD - hU
        val len = sqrt(nx * nx + ny * ny + nz * nz).coerceAtLeast(1e-5f)
        return Vec3(nx / len, ny / len, nz / len)
    }

    fun sampleSurfaceType(x: Float, z: Float): TerrainSurfaceType {
        // Check bridges first
        for (i in elevatedDecks.indices) {
            if (elevatedDecks[i].sampleDeckHeight(x, z) != null && elevatedDecks[i].id.startsWith("bridge_")) {
                return TerrainSurfaceType.BRIDGE
            }
        }
        val h = sampleBaseTerrainHeight(x, z)
        if (h < WATER_LEVEL - 0.05f) return TerrainSurfaceType.WATER_BED
        if (z > 150f && x < 102f) return TerrainSurfaceType.SAND
        if (x < -100f && z < -100f) {
            if (absDistToCountrysideRoad(x, z) < 4.5f) return TerrainSurfaceType.DIRT
            if (h > 8.2f) return TerrainSurfaceType.ROCK
            return TerrainSurfaceType.GRASS
        }
        return TerrainSurfaceType.ASPHALT
    }

    /**
     * Returns true if (x, z) is in deep unwalkable ocean/canal water (excluding bridge decks overhead).
     */
    fun isDeepWaterBlocked(x: Float, z: Float, footY: Float): Boolean {
        // If walking on a bridge or pier above water, allow!
        if (footY > 0.15f) return false
        val h = sampleBaseTerrainHeight(x, z)
        return h < WATER_LEVEL - 0.12f
    }

    private fun absDistToCountrysideRoad(x: Float, z: Float): Float {
        // Winding dirt road from (-104, -190) -> (-180, -175) -> (-235, -235) and south branch to (-190, -104)
        val d1 = kotlin.math.abs(z - (-185f + 16f * sin((x + 110f) * 0.025f)))
        val d2 = kotlin.math.abs(x - (-190f + 12f * sin((z + 110f) * 0.025f)))
        return min(d1, d2)
    }

    private fun smoothstep(v: Float): Float {
        val c = v.coerceIn(0f, 1f)
        return c * c * (3f - 2f * c)
    }
}
