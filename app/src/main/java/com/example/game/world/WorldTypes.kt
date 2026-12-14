package com.example.game.world

import com.example.game.math.AABB
import com.example.game.math.Vec3

enum class MeshType {
    BOX,
    CYLINDER,
    CONE,
    PLANE,
    WEDGE_ROOF,
    SPHERE_CANOPY
}

enum class TextureType {
    ASPHALT,
    SIDEWALK,
    GRASS,
    BRICK_RESIDENTIAL,
    GLASS_COMMERCIAL,
    STUCCO_SHOP,
    WATER,
    WOOD_BENCH,
    BARK,
    FOLIAGE,
    PARKING_LOT,
    SOLID_WHITE,
    ROAD_MARKING,
    SAND,
    ROCK,
    DIRT_ROAD,
    METAL_INDUSTRIAL,
    CONCRETE_CIVIC,
    ROOF_TILE,
    CONTAINER
}

enum class AnimBehavior {
    STATIC,
    FOLIAGE_SWAY,
    FLAG_WAVE,
    TRAFFIC_LIGHT_NS,
    TRAFFIC_LIGHT_EW,
    FOUNTAIN_SPRAY
}

enum class DistrictId(
    val displayName: String,
    val shortName: String,
    val audioZone: AudioZone,
    val mapColorHex: Long
) {
    SUNSET_DISTRICT("Sunset District", "Sunset", AudioZone.DOWNTOWN, 0xFF3A4B6E),
    DOWNTOWN_FINANCIAL("Downtown Financial", "Downtown", AudioZone.DOWNTOWN, 0xFF2D4A78),
    RESIDENTIAL_NEIGHBORHOOD("Residential Heights", "Residential", AudioZone.RESIDENTIAL, 0xFF5A453B),
    INDUSTRIAL_DISTRICT("Harbor Industrial", "Industrial", AudioZone.INDUSTRIAL, 0xFF4B4742),
    COASTAL_WATERFRONT("Coastal Waterfront", "Waterfront", AudioZone.COASTAL, 0xFF1A6B82),
    GOVERNMENT_CIVIC("Civic Center", "Civic", AudioZone.DOWNTOWN, 0xFF3E4F6B),
    COUNTRYSIDE_HILLS("Pinecrest Hills", "Countryside", AudioZone.FOREST, 0xFF295638),
    TRANSPORTATION_HUB("Transit Hub", "Transit", AudioZone.INDUSTRIAL, 0xFF434C5E)
}

enum class AudioZone {
    DOWNTOWN,
    RESIDENTIAL,
    INDUSTRIAL,
    COASTAL,
    FOREST
}

data class DistrictBounds(
    val id: DistrictId,
    val minX: Float,
    val minZ: Float,
    val maxX: Float,
    val maxZ: Float
) {
    val centerX: Float get() = (minX + maxX) * 0.5f
    val centerZ: Float get() = (minZ + maxZ) * 0.5f
    fun contains(x: Float, z: Float): Boolean = x >= minX && x <= maxX && z >= minZ && z <= maxZ
}

enum class LandmarkType(val label: String, val accentHex: Long) {
    HOSPITAL("Hospital", 0xFFEF4444),
    POLICE("Police Station", 0xFF3B82F6),
    FIRE_STATION("Fire Station", 0xFFF97316),
    CITY_HALL("City Hall", 0xFFEAB308),
    FUEL_STATION("Fuel Station", 0xFF22C55E),
    BUS_TERMINAL("Bus Terminal", 0xFF06B6D4),
    DEALERSHIP("Dealership", 0xFFA855F7),
    BEACH("Beach", 0xFFF59E0B),
    MARINA("Marina & Pier", 0xFF0EA5E9),
    INDUSTRIAL("Industrial Yard", 0xFF94A3B8),
    PARK("Infinity Park", 0xFF10B981),
    VIEWPOINT("Scenic Overlook", 0xFF84CC16),
    MARKET("Sunset Market", 0xFFEC4899)
}

data class WorldLandmark(
    val id: String,
    val name: String,
    val type: LandmarkType,
    val district: DistrictId,
    val position: Vec3
)

data class WaterRegionMetadata(
    val id: String,
    val name: String,
    val minX: Float,
    val minZ: Float,
    val maxX: Float,
    val maxZ: Float,
    val surfaceY: Float,
    val avgDepthMeters: Float,
    val supportsFutureBoats: Boolean
)

data class Waypoint(
    val x: Float,
    val z: Float,
    val label: String = "Custom Waypoint"
)

data class WorldRenderObject(
    val id: String,
    val meshType: MeshType,
    val textureType: TextureType,
    val center: Vec3,
    val scale: Vec3,
    val rotationYDeg: Float = 0f,
    val colorR: Float = 1f,
    val colorG: Float = 1f,
    val colorB: Float = 1f,
    val uvScaleX: Float = 1f,
    val uvScaleY: Float = 1f,
    val emissive: Float = 0f,
    val shininess: Float = 16f,
    val specularStrength: Float = 0.15f,
    val castShadow: Boolean = true,
    val minLodLevel: Int = 0,
    val animBehavior: AnimBehavior = AnimBehavior.STATIC,
    val maxVisibleDist: Float = 320f
) {
    val bounds: AABB = run {
        // Conservative rotated horizontal bounding extent
        val maxH = maxOf(scale.x, scale.z) * if (rotationYDeg == 0f) 0.5f else 0.72f
        val hx = if (rotationYDeg == 0f) scale.x * 0.5f else maxH
        val hz = if (rotationYDeg == 0f) scale.z * 0.5f else maxH
        AABB(
            minX = center.x - hx,
            minY = center.y - scale.y * 0.5f,
            minZ = center.z - hz,
            maxX = center.x + hx,
            maxY = center.y + scale.y * 0.5f,
            maxZ = center.z + hz,
            tag = id
        )
    }
}

data class MinimapRect(
    val minX: Float,
    val minZ: Float,
    val maxX: Float,
    val maxZ: Float,
    val category: MinimapCategory
)

enum class MinimapCategory {
    ROAD,
    HIGHWAY,
    DIRT_ROAD,
    PARK,
    WATER,
    SAND,
    PARKING,
    BUILDING_COMMERCIAL,
    BUILDING_RESIDENTIAL,
    BUILDING_SHOP,
    BUILDING_INDUSTRIAL,
    BUILDING_CIVIC,
    BRIDGE
}

data class MinimapWorldData(
    val worldHalfExtent: Float,
    val rects: List<MinimapRect>,
    val districts: List<DistrictBounds> = emptyList(),
    val landmarks: List<WorldLandmark> = emptyList()
)
