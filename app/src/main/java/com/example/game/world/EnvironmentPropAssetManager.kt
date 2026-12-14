package com.example.game.world

import com.example.game.gltf.GltfAsset
import com.example.game.gltf.GltfLoadResult
import com.example.game.gltf.GltfLoader
import com.example.game.math.AABB
import com.example.game.math.Vec3
import java.util.EnumMap

/**
 * Bundled static 3D environment glTF 2.0 / GLB props loaded via the existing [GltfLoader]
 * and [com.example.game.gltf.GltfGpuCache].
 *
 * Phase 3.3.4-O1 initially optimizes and mounts one static 3D environment landmark model
 * (`env_infinity_fountain.glb`) processed offline through MeshOptimizer (`gltfpack 1.3 -noq`).
 */
enum class StaticEnvironmentPropId(
    val assetPath: String,
    val displayName: String,
    val lod0DistanceMeters: Float
) {
    INFINITY_PARK_FOUNTAIN(
        assetPath = "models/environment/env_infinity_fountain.glb",
        displayName = "Infinity Park Monumental Fountain",
        lod0DistanceMeters = 85f
    )
}

data class StaticEnvironmentPropPlacement(
    val id: String,
    val propId: StaticEnvironmentPropId,
    val position: Vec3,
    val yawDeg: Float = 0f,
    val scale: Float = 1f,
    val boundingRadius: Float,
    val heightMeters: Float,
    val castShadow: Boolean = true
) {
    val bounds: AABB = AABB(
        minX = position.x - boundingRadius * scale,
        minY = position.y - 0.1f,
        minZ = position.z - boundingRadius * scale,
        maxX = position.x + boundingRadius * scale,
        maxY = position.y + heightMeters * scale + 0.25f,
        maxZ = position.z + boundingRadius * scale,
        tag = id
    )
}

/**
 * Loads, validates, and caches bundled static 3D environment GLB assets through [GltfLoader]
 * without modifying skeletal characters or replacing the existing rendering engine.
 */
class EnvironmentPropAssetManager(
    private val assetBytesProvider: ((String) -> ByteArray?)? = null
) {
    private val cache = EnumMap<StaticEnvironmentPropId, GltfAsset>(StaticEnvironmentPropId::class.java)
    private val loadErrors = EnumMap<StaticEnvironmentPropId, String>(StaticEnvironmentPropId::class.java)

    val placements: List<StaticEnvironmentPropPlacement> = listOf(
        StaticEnvironmentPropPlacement(
            id = "env_infinity_park_fountain",
            propId = StaticEnvironmentPropId.INFINITY_PARK_FOUNTAIN,
            position = Vec3(-40f, 0.20f, -40f),
            yawDeg = 0f,
            scale = 1f,
            boundingRadius = 4.25f,
            heightMeters = 3.35f,
            castShadow = true
        )
    )

    fun getOrLoad(propId: StaticEnvironmentPropId): GltfAsset? {
        cache[propId]?.let { return it }
        if (loadErrors.containsKey(propId)) return null

        val bytes = assetBytesProvider?.invoke(propId.assetPath)
        if (bytes == null || bytes.isEmpty()) {
            loadErrors[propId] = "Asset bytes unavailable for ${propId.assetPath}"
            return null
        }

        return when (val result = GltfLoader.loadGlb(bytes, propId.assetPath)) {
            is GltfLoadResult.Success -> {
                cache[propId] = result.asset
                result.asset
            }
            is GltfLoadResult.Error -> {
                loadErrors[propId] = result.reason
                null
            }
        }
    }

    fun getLoadError(propId: StaticEnvironmentPropId): String? = loadErrors[propId]

    val loadedCount: Int get() = cache.size
}
