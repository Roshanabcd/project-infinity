package com.example.game.vehicle

import com.example.game.gltf.GltfAsset
import com.example.game.gltf.GltfLoadResult
import com.example.game.gltf.GltfLoader
import java.util.EnumMap

/**
 * Loads, validates, and caches all 8 Phase 2.3 vehicle GLB 2.0 assets through the repaired
 * Phase 2.1-R1 `GltfLoader` pipeline (reusing strict UNSIGNED_SHORT index bounds & vertex validation).
 * Shared across all 30–50 parked & drivable instances for minimal memory footprint.
 */
class VehicleAssetManager(
    private val assetBytesProvider: ((String) -> ByteArray?)?
) {
    private val loadedAssets = EnumMap<VehicleCategory, GltfAsset>(VehicleCategory::class.java)
    private val loadErrors = EnumMap<VehicleCategory, String>(VehicleCategory::class.java)

    val loadedCount: Int
        get() = synchronized(loadedAssets) { loadedAssets.size }

    fun getOrLoad(category: VehicleCategory): GltfAsset? {
        synchronized(loadedAssets) {
            loadedAssets[category]?.let { return it }
            if (loadErrors.containsKey(category)) return null
            val bytes = assetBytesProvider?.invoke(category.assetPath) ?: return null
            return when (val result = GltfLoader.loadGlb(bytes, category.assetPath)) {
                is GltfLoadResult.Success -> {
                    val asset = result.asset
                    if (validateVehicleSlots(asset)) {
                        loadedAssets[category] = asset
                        asset
                    } else {
                        loadErrors[category] = "Vehicle GLB '${category.assetPath}' missing required slots."
                        null
                    }
                }
                is GltfLoadResult.Error -> {
                    loadErrors[category] = result.reason
                    null
                }
            }
        }
    }

    fun preloadAll(): Int {
        var count = 0
        for (cat in VehicleCategory.entries) {
            if (getOrLoad(cat) != null) count++
        }
        return count
    }

    fun getLoadError(category: VehicleCategory): String? = synchronized(loadedAssets) { loadErrors[category] }

    fun release() {
        synchronized(loadedAssets) {
            loadedAssets.clear()
            loadErrors.clear()
        }
    }

    private fun validateVehicleSlots(asset: GltfAsset): Boolean {
        val slots = asset.primitives.map { it.slotName }.toSet()
        return "body_paint" in slots &&
            "wheel_tire" in slots &&
            "wheel_rim" in slots &&
            "lights_head" in slots &&
            "lights_brake" in slots &&
            "lod1_proxy" in slots
    }
}
