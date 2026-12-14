package com.example.game.gltf

/**
 * Reusable glTF 2.0 / GLB scene, mesh, material, skin, and animation data model.
 * Designed for Phase 2.1-R1 characters and future vehicles, NPCs, buildings, and props.
 */
data class GltfAsset(
    val sourceId: String,
    val generator: String,
    val primitives: List<GltfPrimitiveData>,
    val materials: List<GltfMaterialData>,
    val images: List<GltfImageData>,
    val nodes: List<GltfNodeData>,
    val rootNodeIndices: List<Int>,
    val skin: GltfSkinData?,
    val animations: Map<String, GltfAnimationClip>
) {
    val totalVertexCount: Int get() = primitives.sumOf { it.vertexCount }
    val totalTriangleCount: Int get() = primitives.sumOf { it.indices.size / 3 }
    val activeJointCount: Int get() = skin?.jointCount ?: 0
}

data class GltfPrimitiveData(
    val slotName: String,
    val materialIndex: Int,
    val vertexCount: Int,
    val positions: FloatArray,      // 3 floats per vertex
    val normals: FloatArray,        // 3 floats per vertex
    val texCoords: FloatArray,      // 2 floats per vertex
    val jointIndices: IntArray,     // 4 exact non-negative bone indices per vertex (uploaded via glVertexAttribIPointer)
    val jointWeights: FloatArray,   // 4 strictly normalized floats per vertex (sum == 1.0)
    val indices: ShortArray         // unsigned 16-bit triangle indices (validated in 0 until vertexCount)
)

data class GltfMaterialData(
    val name: String,
    val baseColorFactor: FloatArray,        // RGBA 4 floats
    val baseColorTextureIndex: Int?,        // index into GltfAsset.images
    val metallicFactor: Float,
    val roughnessFactor: Float,
    val metallicRoughnessTextureIndex: Int?,
    val normalTextureIndex: Int?,
    val normalScale: Float,
    val emissiveFactor: FloatArray          // RGB 3 floats
)

data class GltfImageData(
    val name: String,
    val mimeType: String,
    val encodedBytes: ByteArray
)

data class GltfNodeData(
    val index: Int,
    val name: String,
    val children: IntArray,
    val translation: FloatArray, // 3 floats
    val rotation: FloatArray,    // quaternion (x, y, z, w)
    val scale: FloatArray        // 3 floats
)

data class GltfSkinData(
    val name: String,
    val jointNodeIndices: IntArray,
    val inverseBindMatrices: FloatArray // jointCount * 16 column-major floats
) {
    val jointCount: Int get() = jointNodeIndices.size
}

enum class GltfAnimationPath { TRANSLATION, ROTATION, SCALE }
enum class GltfInterpolation { LINEAR, STEP }

data class GltfAnimationChannel(
    val targetNode: Int,
    val path: GltfAnimationPath,
    val interpolation: GltfInterpolation,
    val times: FloatArray,
    val values: FloatArray // 3 floats per keyframe (T/S) or 4 floats per keyframe (R)
)

data class GltfAnimationClip(
    val name: String,
    val duration: Float,
    val channels: List<GltfAnimationChannel>
)

sealed interface GltfLoadResult {
    data class Success(val asset: GltfAsset) : GltfLoadResult
    data class Error(val reason: String, val cause: Throwable? = null) : GltfLoadResult
}
