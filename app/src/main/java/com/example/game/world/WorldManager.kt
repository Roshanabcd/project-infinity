package com.example.game.world

import com.example.game.audio.FootstepSurface
import com.example.game.future.DownloadableSectorDescriptor
import com.example.game.future.WorldContentManifest
import com.example.game.future.WorldContentVersion
import com.example.game.future.WorldRegionMode
import com.example.game.math.AABB
import com.example.game.math.Vec3
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Builds and manages the Phase 2.2 600m x 600m (360,000 m^2) Offline Open World:
 * - 8 connected, visually distinct districts with preserved Sunset District core
 * - Graph-connected Road Network (2-lane, 4-lane, highway loop, ramps, roundabout, bridges, coastal & dirt roads)
 * - Continuous Terrain & Elevation system (flat urban zones, rolling Countryside hills, coastal beach & marina)
 * - 36-sector (6x6, 100m x 100m) streaming + spatial collision partitioning
 * - Unified Minimap + Interactive Full-Screen World Map data & landmarks
 */
class WorldManager {
    companion object {
        const val WORLD_HALF_EXTENT = 296f
        const val WORLD_SIZE_METERS = 600f
        const val SECTOR_COUNT = SectorId.TOTAL_SECTORS
        const val OFFLINE_REGION_ID = "infinity_offline_600m_v2"
        val DEFAULT_SPAWN_POS = Vec3(10.4f, 0.14f, 18f)
        const val DEFAULT_SPAWN_YAW = 180f // Facing North (-Z) toward Downtown & Park
    }

    val terrain: TerrainSystem = TerrainSystem(WORLD_HALF_EXTENT)
    val roadNetwork: RoadNetworkGraph = RoadNetworkGraph()

    val districts: List<DistrictBounds> = listOf(
        DistrictBounds(DistrictId.SUNSET_DISTRICT, -100f, -100f, 100f, 100f),
        DistrictBounds(DistrictId.COUNTRYSIDE_HILLS, -300f, -300f, -100f, -100f),
        DistrictBounds(DistrictId.DOWNTOWN_FINANCIAL, -100f, -300f, 100f, -100f),
        DistrictBounds(DistrictId.GOVERNMENT_CIVIC, 100f, -300f, 300f, -100f),
        DistrictBounds(DistrictId.RESIDENTIAL_NEIGHBORHOOD, -300f, -100f, -100f, 148f),
        DistrictBounds(DistrictId.TRANSPORTATION_HUB, 100f, -100f, 300f, 100f),
        DistrictBounds(DistrictId.COASTAL_WATERFRONT, -300f, 148f, 100f, 300f),
        DistrictBounds(DistrictId.INDUSTRIAL_DISTRICT, 100f, 100f, 300f, 300f)
    )

    val renderObjects: List<WorldRenderObject>
    val solidColliders: List<AABB>
    val walkableSurfaces: List<AABB>
    val walkableSurfaceMaterials: Map<String, FootstepSurface>
    val indoorFloorZones: List<AABB>
    val landmarks: List<WorldLandmark>
    val minimapData: MinimapWorldData
    val spatialGrid: SpatialColliderGrid
    val streamer: WorldStreamer

    init {
        val ctx = WorldBuildContext(terrain, roadNetwork)

        // Build unified connected road network geometry & bridges first
        ctx.buildRoadNetworkGeometry()

        // Build all 8 distinct districts
        UrbanDistrictBuilders.buildSunsetDistrict(ctx)
        UrbanDistrictBuilders.buildDowntownFinancial(ctx)
        UrbanDistrictBuilders.buildResidentialNeighborhood(ctx)
        UrbanDistrictBuilders.buildGovernmentDistrict(ctx)

        OuterDistrictBuilders.buildIndustrialDistrict(ctx)
        OuterDistrictBuilders.buildCoastalWaterfront(ctx)
        OuterDistrictBuilders.buildCountryside(ctx)
        OuterDistrictBuilders.buildTransportationDistrict(ctx)
        OuterDistrictBuilders.buildWorldPerimeterBoundaries(ctx, WORLD_HALF_EXTENT)

        renderObjects = ctx.renderObjects.toList()
        solidColliders = ctx.solidColliders.toList()
        walkableSurfaces = ctx.walkableSurfaces.toList()
        walkableSurfaceMaterials = HashMap(ctx.walkableSurfaceMaterials)
        indoorFloorZones = ctx.indoorFloorZones.toList()
        landmarks = ctx.landmarks.toList()
        minimapData = MinimapWorldData(
            worldHalfExtent = WORLD_HALF_EXTENT,
            rects = ctx.minimapRects.toList(),
            districts = districts,
            landmarks = landmarks
        )
        spatialGrid = SpatialColliderGrid(solidColliders, walkableSurfaces)
        streamer = WorldStreamer(renderObjects, terrain)
    }

    /**
     * Returns the canonical DistrictId covering world position (x, z).
     */
    fun getPrimaryDistrictAt(x: Float, z: Float): DistrictId {
        if (x in -100f..100f && z in -100f..100f) return DistrictId.SUNSET_DISTRICT
        if (z > 148f && x <= 100f) return DistrictId.COASTAL_WATERFRONT
        if (x < -100f && z < -100f) return DistrictId.COUNTRYSIDE_HILLS
        if (x in -100f..100f && z < -100f) return DistrictId.DOWNTOWN_FINANCIAL
        if (x > 100f && z < -100f) return DistrictId.GOVERNMENT_CIVIC
        if (x < -100f && z in -100f..148f) return DistrictId.RESIDENTIAL_NEIGHBORHOOD
        if (x > 100f && z in -100f..100f) return DistrictId.TRANSPORTATION_HUB
        if (x > 100f && z > 100f) return DistrictId.INDUSTRIAL_DISTRICT
        // Marina transition band Z in [100..148], X in [-100..100]
        return DistrictId.COASTAL_WATERFRONT
    }

    fun getTerrainHeight(x: Float, z: Float, refY: Float = 0f): Float =
        terrain.sampleGroundHeight(x, z, refY)

    /**
     * Resolves the canonical [FootstepSurface] directly beneath a character at `(x, y, z)`
     * with zero heap allocations:
     * 1. Covered architectural awnings/canopies/vestibules -> [FootstepSurface.INDOOR_FLOOR]
     * 2. Highest walkable surface box matching PhysicsSystem ground contact (timber decks -> INDOOR_FLOOR,
     *    lawns -> GRASS, playground sand -> SAND, parking lots -> ASPHALT, sidewalks/plazas -> CONCRETE)
     * 3. Underlying [TerrainSystem.sampleSurfaceType] fallback (beaches -> SAND, hills -> GRASS, roads -> ASPHALT)
     */
    fun sampleFootstepSurface(x: Float, y: Float, z: Float): FootstepSurface {
        // 1. Check sheltered entrance vestibules, shop arcades, and bus shelters
        for (i in indoorFloorZones.indices) {
            val zBox = indoorFloorZones[i]
            if (x >= zBox.minX && x <= zBox.maxX &&
                z >= zBox.minZ && z <= zBox.maxZ &&
                y >= zBox.minY - 0.1f && y <= zBox.maxY
            ) {
                return FootstepSurface.INDOOR_FLOOR
            }
        }

        // 2. Check highest walkable geometry surface supporting the character's feet
        val walkables = spatialGrid.queryWalkableAt(x, z)
        var bestY = terrain.sampleGroundHeight(x, z, y) - 0.02f
        var bestSurface: FootstepSurface? = null
        val maxReachY = y + 0.45f
        for (i in walkables.indices) {
            val w = walkables[i]
            if (x >= w.minX && x <= w.maxX && z >= w.minZ && z <= w.maxZ &&
                w.maxY <= maxReachY && w.maxY >= bestY
            ) {
                bestY = w.maxY
                bestSurface = walkableSurfaceMaterials[w.tag]
            }
        }
        if (bestSurface != null) return bestSurface

        // 3. Fallback to underlying terrain surface
        return when (terrain.sampleSurfaceType(x, z)) {
            TerrainSurfaceType.SAND, TerrainSurfaceType.WATER_BED -> FootstepSurface.SAND
            TerrainSurfaceType.GRASS, TerrainSurfaceType.DIRT -> FootstepSurface.GRASS
            TerrainSurfaceType.SIDEWALK, TerrainSurfaceType.ROCK -> FootstepSurface.CONCRETE
            TerrainSurfaceType.ASPHALT, TerrainSurfaceType.BRIDGE -> FootstepSurface.ASPHALT
        }
    }

    /**
     * Returns a descriptive district/neighborhood label for HUD & Save display.
     * Preserves all exact Phase 1 sub-district names inside Sunset District.
     */
    fun getDistrictAt(x: Float, z: Float): String {
        // Sunset District (Phase 1 exact names preserved)
        if (x in -96f..96f && z in -96f..96f) {
            if (x in -10f..10f && z in -10f..10f) return "Central Intersection"
            if (x in -8.5f..8.5f && z in -72f..72f) return "Sunset Avenue"
            if (z in -8.5f..8.5f && x in -72f..72f) return "Grand Boulevard"
            if (x < -71f || x > 71f || z < -71f || z > 71f) return "Sunset Ring Road"
            return when {
                x < 0f && z < 0f -> "Infinity Park"
                x >= 0f && z < 0f -> "Downtown Plaza"
                x < 0f && z >= 0f -> "Sunset Residences"
                else -> "Market & Parking"
            }
        }
        return when (getPrimaryDistrictAt(x, z)) {
            DistrictId.DOWNTOWN_FINANCIAL -> if (z < -200f) "Downtown Financial Core" else "Downtown Galleria"
            DistrictId.RESIDENTIAL_NEIGHBORHOOD -> if (z > 20f) "Oakwood Village" else "Residential Heights"
            DistrictId.INDUSTRIAL_DISTRICT -> if (z > 225f) "Container Terminal" else "Harbor Industrial"
            DistrictId.COASTAL_WATERFRONT -> when {
                x in -22f..58f && z in 115f..145f -> "Marina Bridge"
                z > 196f -> "Sunset Pier & Marina"
                z > 164f -> "Golden Sands Beach"
                else -> "Coastal Boardwalk"
            }
            DistrictId.GOVERNMENT_CIVIC -> when {
                x > 200f && z > -185f -> "Infinity General Hospital"
                x < 185f && z < -195f -> "Civic Center & City Hall"
                else -> "Public Services Quarter"
            }
            DistrictId.COUNTRYSIDE_HILLS -> if (x < -210f && z < -210f) "Pinecrest Overlook" else "Pinecrest Hills"
            DistrictId.TRANSPORTATION_HUB -> if (abs(x - 190f) < 14f) "Transit Overpass" else "East Transit Hub"
            DistrictId.SUNSET_DISTRICT -> "Sunset District"
        }
    }

    /**
     * Checks if [pos] overlaps a solid collider or sits in deep water, and if so searches
     * concentric rings outward to relocate the character onto the nearest safe walkable ground.
     * Used when migrating Phase 1 / Phase 2.1 saves into the expanded Phase 2.2 world.
     */
    fun findNearestSafePosition(pos: Vec3, radius: Float = 0.44f): Vec3 {
        val clampedX = pos.x.coerceIn(-WORLD_HALF_EXTENT + 2f, WORLD_HALF_EXTENT - 2f)
        val clampedZ = pos.z.coerceIn(-WORLD_HALF_EXTENT + 2f, WORLD_HALF_EXTENT - 2f)

        val scratch = ArrayList<AABB>(32)
        if (isPositionSafe(clampedX, clampedZ, radius, scratch)) {
            val y = sampleSafeGroundY(clampedX, clampedZ)
            return Vec3(clampedX, y, clampedZ)
        }

        // Spiral search outward in 2m increments up to 48m
        for (ring in 1..24) {
            val r = ring * 2.0f
            val samples = 12
            for (s in 0 until samples) {
                val angle = (2.0 * Math.PI * s / samples).toFloat()
                val tx = (clampedX + cos(angle) * r).coerceIn(-WORLD_HALF_EXTENT + 2f, WORLD_HALF_EXTENT - 2f)
                val tz = (clampedZ + sin(angle) * r).coerceIn(-WORLD_HALF_EXTENT + 2f, WORLD_HALF_EXTENT - 2f)
                if (isPositionSafe(tx, tz, radius, scratch)) {
                    return Vec3(tx, sampleSafeGroundY(tx, tz), tz)
                }
            }
        }
        return DEFAULT_SPAWN_POS
    }

    private fun isPositionSafe(x: Float, z: Float, radius: Float, scratch: MutableList<AABB>): Boolean {
        val groundY = sampleSafeGroundY(x, z)
        if (terrain.isDeepWaterBlocked(x, z, groundY)) return false
        spatialGrid.querySolidNearby(x, z, radius + 1.5f, scratch)
        for (i in scratch.indices) {
            val box = scratch[i]
            if (box.maxY <= groundY + 0.30f || box.minY >= groundY + 1.85f) continue
            val cx = x.coerceIn(box.minX, box.maxX)
            val cz = z.coerceIn(box.minZ, box.maxZ)
            val dx = x - cx
            val dz = z - cz
            if (dx * dx + dz * dz < (radius + 0.15f) * (radius + 0.15f)) {
                return false
            }
        }
        return true
    }

    private fun sampleSafeGroundY(x: Float, z: Float): Float {
        var y = terrain.sampleGroundHeight(x, z, 2f)
        val walkables = spatialGrid.queryWalkableAt(x, z)
        for (i in walkables.indices) {
            val w = walkables[i]
            if (x in w.minX..w.maxX && z in w.minZ..w.maxZ && w.maxY > y && w.maxY < 6f) {
                y = w.maxY
            }
        }
        return y
    }

    /**
     * Produces a future-compatible local manifest describing all 36 sectors of this offline region.
     * No network calls are performed; this prepares clean contracts for future downloadable map packs.
     */
    fun buildOfflineContentManifest(): WorldContentManifest {
        val descriptors = SectorId.ALL.map { sid ->
            DownloadableSectorDescriptor(
                sectorId = sid.key,
                regionId = OFFLINE_REGION_ID,
                version = 220,
                compressedSizeBytes = 0L,
                uncompressedSizeBytes = 0L,
                sha256Checksum = "procedural-offline-v2.2",
                boundsMinX = sid.minX,
                boundsMinZ = sid.minZ,
                boundsMaxX = sid.maxX,
                boundsMaxZ = sid.maxZ,
                requiredForOfflineBase = true
            )
        }
        return WorldContentManifest(
            regionId = OFFLINE_REGION_ID,
            displayName = "Infinity Bay Metro (Offline 600m)",
            mode = WorldRegionMode.OFFLINE_BUNDLED,
            contentVersion = WorldContentVersion(major = 2, minor = 2, patch = 0, buildTag = "PHASE-2.2"),
            totalWorldMetersX = WORLD_SIZE_METERS,
            totalWorldMetersZ = WORLD_SIZE_METERS,
            sectorSizeMeters = SectorId.SECTOR_SIZE,
            sectors = descriptors
        )
    }

    fun isNearFountain(x: Float, z: Float): Boolean {
        val dx = x - (-40f)
        val dz = z - (-40f)
        return sqrt(dx * dx + dz * dz) < 28f
    }
}
