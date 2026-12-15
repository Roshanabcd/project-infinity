package com.example.game.gltf

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt

/**
 * Pure-Kotlin spec-compliant glTF 2.0 / GLB binary parser (Phase 2.1-R1 hardened).
 * - Validates GLB magic ("glTF"), version 2, chunk lengths, and JSON/BIN chunks.
 * - Correctly computes element byte strides for UNSIGNED_BYTE (1), UNSIGNED_SHORT (2),
 *   UNSIGNED_INT (4), and FLOAT (4) accessors including triangle indices and JOINTS_0.
 * - Performs strict post-load validation: rejects out-of-bounds triangle indices,
 *   NaN/Infinite positions/normals/UVs/weights/IBMs, out-of-range joint indices,
 *   and corrupt weights before any primitive can reach the GPU.
 * - Zero dependency on Android org.json so unit tests run deterministically on plain JVM.
 */
object GltfLoader {
    private const val GLB_MAGIC = 0x46546C67 // "glTF"
    private const val GLB_VERSION = 2
    private const val CHUNK_JSON = 0x4E4F534A // "JSON"
    private const val CHUNK_BIN = 0x004E4942  // "BIN\0"

    private const val COMP_UNSIGNED_BYTE = 5121
    private const val COMP_UNSIGNED_SHORT = 5123
    private const val COMP_UNSIGNED_INT = 5125
    private const val COMP_FLOAT = 5126

    fun loadGlb(bytes: ByteArray, sourceId: String = "unknown.glb"): GltfLoadResult {
        return try {
            if (bytes.size < 20) {
                return GltfLoadResult.Error("GLB file '$sourceId' is truncated (${bytes.size} bytes).")
            }
            val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            val magic = bb.int
            val version = bb.int
            val totalLength = bb.int

            if (magic != GLB_MAGIC) {
                return GltfLoadResult.Error("Invalid GLB magic header in '$sourceId'.")
            }
            if (version != GLB_VERSION) {
                return GltfLoadResult.Error("Unsupported glTF version $version in '$sourceId' (expected 2).")
            }
            if (totalLength > bytes.size || totalLength < 20) {
                return GltfLoadResult.Error("Corrupted GLB length $totalLength vs ${bytes.size} bytes in '$sourceId'.")
            }

            var jsonBytes: ByteArray? = null
            var binBytes: ByteArray? = null

            while (bb.position() + 8 <= totalLength) {
                val chunkLen = bb.int
                val chunkType = bb.int
                if (chunkLen < 0 || bb.position() + chunkLen > totalLength) {
                    return GltfLoadResult.Error("Corrupted GLB chunk length ($chunkLen) in '$sourceId'.")
                }
                val chunkData = ByteArray(chunkLen)
                bb.get(chunkData)
                when (chunkType) {
                    CHUNK_JSON -> if (jsonBytes == null) jsonBytes = chunkData
                    CHUNK_BIN -> if (binBytes == null) binBytes = chunkData
                }
            }

            if (jsonBytes == null) {
                return GltfLoadResult.Error("Missing JSON chunk in GLB '$sourceId'.")
            }
            val jsonText = String(jsonBytes, Charsets.UTF_8)
            parseGltfJson(jsonText, binBytes ?: ByteArray(0), sourceId)
        } catch (t: Throwable) {
            GltfLoadResult.Error("Failed to parse GLB '$sourceId': ${t.message}", t)
        }
    }

    fun loadGltf(jsonText: String, externalBin: ByteArray = ByteArray(0), sourceId: String = "unknown.gltf"): GltfLoadResult {
        return try {
            parseGltfJson(jsonText, externalBin, sourceId)
        } catch (t: Throwable) {
            GltfLoadResult.Error("Failed to parse glTF '$sourceId': ${t.message}", t)
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun parseGltfJson(jsonText: String, binBytes: ByteArray, sourceId: String): GltfLoadResult {
        val root = MiniJsonParser(jsonText).parseValue() as? Map<String, Any?>
            ?: return GltfLoadResult.Error("Root glTF JSON is not an object in '$sourceId'.")

        val assetObj = root["asset"] as? Map<String, Any?>
            ?: return GltfLoadResult.Error("Missing required 'asset' block in '$sourceId'.")
        val versionStr = assetObj["version"] as? String ?: ""
        if (!versionStr.startsWith("2.")) {
            return GltfLoadResult.Error("Unsupported glTF JSON asset version '$versionStr'.")
        }
        val generator = assetObj["generator"] as? String ?: "Unknown"

        val bufferViews = (root["bufferViews"] as? List<Map<String, Any?>>).orEmpty()
        val accessors = (root["accessors"] as? List<Map<String, Any?>>).orEmpty()
        val rawImages = (root["images"] as? List<Map<String, Any?>>).orEmpty()
        val rawTextures = (root["textures"] as? List<Map<String, Any?>>).orEmpty()
        val rawMaterials = (root["materials"] as? List<Map<String, Any?>>).orEmpty()
        val rawMeshes = (root["meshes"] as? List<Map<String, Any?>>).orEmpty()
        val rawNodes = (root["nodes"] as? List<Map<String, Any?>>).orEmpty()
        val rawSkins = (root["skins"] as? List<Map<String, Any?>>).orEmpty()
        val rawAnimations = (root["animations"] as? List<Map<String, Any?>>).orEmpty()
        val rawScenes = (root["scenes"] as? List<Map<String, Any?>>).orEmpty()

        val bb = ByteBuffer.wrap(binBytes).order(ByteOrder.LITTLE_ENDIAN)

        fun readBufferView(bvIndex: Int): ByteArray {
            val bv = bufferViews.getOrNull(bvIndex)
                ?: throw IllegalArgumentException("Invalid bufferView index $bvIndex")
            val offset = bv.intVal("byteOffset", 0)
            val length = bv.intVal("byteLength", 0)
            if (offset < 0 || length < 0 || offset + length > binBytes.size) {
                throw IllegalArgumentException("bufferView $bvIndex out of bounds ($offset+$length > ${binBytes.size})")
            }
            return binBytes.copyOfRange(offset, offset + length)
        }

        fun accessorComponentSize(compType: Int): Int = when (compType) {
            COMP_UNSIGNED_BYTE -> 1
            COMP_UNSIGNED_SHORT -> 2
            COMP_UNSIGNED_INT, COMP_FLOAT -> 4
            else -> throw IllegalArgumentException("Unsupported componentType $compType")
        }

        fun accessorNumComponents(type: String?): Int = when (type) {
            "SCALAR" -> 1
            "VEC2" -> 2
            "VEC3" -> 3
            "VEC4" -> 4
            "MAT4" -> 16
            else -> throw IllegalArgumentException("Unsupported accessor type $type")
        }

        fun readAccessorAsFloats(accIndex: Int): FloatArray {
            val acc = accessors.getOrNull(accIndex)
                ?: throw IllegalArgumentException("Invalid accessor index $accIndex")
            val bvIdx = acc.intVal("bufferView", -1)
            val bv = bufferViews.getOrNull(bvIdx)
                ?: throw IllegalArgumentException("Accessor $accIndex missing bufferView $bvIdx")
            val compType = acc.intVal("componentType", COMP_FLOAT)
            val count = acc.intVal("count", 0)
            val numComp = accessorNumComponents(acc["type"] as? String)
            val normalized = acc["normalized"] as? Boolean ?: false
            val baseOffset = bv.intVal("byteOffset", 0) + acc.intVal("byteOffset", 0)
            val compSize = accessorComponentSize(compType)
            val stride = bv.intVal("byteStride", numComp * compSize)
            val requiredEnd = if (count == 0) baseOffset else baseOffset + (count - 1) * stride + numComp * compSize
            if (baseOffset < 0 || count < 0 || requiredEnd > binBytes.size) {
                throw IllegalArgumentException("Float accessor $accIndex exceeds binary buffer ($requiredEnd > ${binBytes.size})")
            }

            val out = FloatArray(count * numComp)
            for (i in 0 until count) {
                val elemStart = baseOffset + i * stride
                for (c in 0 until numComp) {
                    val pos = elemStart + c * compSize
                    val v = when (compType) {
                        COMP_FLOAT -> bb.getFloat(pos)
                        COMP_UNSIGNED_BYTE -> {
                            val raw = bb.get(pos).toInt() and 0xFF
                            if (normalized) raw / 255f else raw.toFloat()
                        }
                        COMP_UNSIGNED_SHORT -> {
                            val raw = bb.getShort(pos).toInt() and 0xFFFF
                            if (normalized) raw / 65535f else raw.toFloat()
                        }
                        COMP_UNSIGNED_INT -> (bb.getInt(pos).toLong() and 0xFFFFFFFFL).toFloat()
                        else -> 0f
                    }
                    out[i * numComp + c] = v
                }
            }
            return out
        }

        fun readJointIndicesAsInts(accIndex: Int): IntArray {
            val acc = accessors.getOrNull(accIndex)
                ?: throw IllegalArgumentException("Invalid JOINTS_0 accessor $accIndex")
            val bvIdx = acc.intVal("bufferView", -1)
            val bv = bufferViews.getOrNull(bvIdx)
                ?: throw IllegalArgumentException("JOINTS_0 accessor $accIndex missing bufferView $bvIdx")
            val compType = acc.intVal("componentType", COMP_UNSIGNED_BYTE)
            val count = acc.intVal("count", 0)
            val numComp = accessorNumComponents(acc["type"] as? String)
            if (numComp != 4) {
                throw IllegalArgumentException("JOINTS_0 accessor $accIndex must be VEC4, got $numComp components")
            }
            val compSize = accessorComponentSize(compType)
            val baseOffset = bv.intVal("byteOffset", 0) + acc.intVal("byteOffset", 0)
            val stride = bv.intVal("byteStride", numComp * compSize)
            val requiredEnd = if (count == 0) baseOffset else baseOffset + (count - 1) * stride + numComp * compSize
            if (baseOffset < 0 || count < 0 || requiredEnd > binBytes.size) {
                throw IllegalArgumentException("JOINTS_0 accessor $accIndex exceeds binary buffer ($requiredEnd > ${binBytes.size})")
            }

            val out = IntArray(count * 4)
            for (i in 0 until count) {
                val elemStart = baseOffset + i * stride
                for (c in 0 until 4) {
                    val pos = elemStart + c * compSize
                    out[i * 4 + c] = when (compType) {
                        COMP_UNSIGNED_BYTE -> bb.get(pos).toInt() and 0xFF
                        COMP_UNSIGNED_SHORT -> bb.getShort(pos).toInt() and 0xFFFF
                        COMP_UNSIGNED_INT -> bb.getInt(pos)
                        else -> throw IllegalArgumentException("Unsupported JOINTS_0 componentType $compType")
                    }
                }
            }
            return out
        }

        fun readIndicesAsShorts(accIndex: Int): ShortArray {
            val acc = accessors.getOrNull(accIndex)
                ?: throw IllegalArgumentException("Invalid indices accessor $accIndex")
            val bvIdx = acc.intVal("bufferView", -1)
            val bv = bufferViews.getOrNull(bvIdx)
                ?: throw IllegalArgumentException("Indices accessor $accIndex missing bufferView")
            val compType = acc.intVal("componentType", COMP_UNSIGNED_SHORT)
            val count = acc.intVal("count", 0)
            val elemSize = accessorComponentSize(compType)
            val baseOffset = bv.intVal("byteOffset", 0) + acc.intVal("byteOffset", 0)
            val requiredEnd = baseOffset + count * elemSize
            if (baseOffset < 0 || count < 0 || requiredEnd > binBytes.size) {
                throw IllegalArgumentException("Indices accessor $accIndex exceeds binary buffer ($requiredEnd > ${binBytes.size})")
            }

            val out = ShortArray(count)
            for (i in 0 until count) {
                // CRITICAL Phase 2.1-R1 fix: multiply index by element byte size (2 for UNSIGNED_SHORT, 4 for UNSIGNED_INT)
                val v = when (compType) {
                    COMP_UNSIGNED_BYTE -> bb.get(baseOffset + i).toInt() and 0xFF
                    COMP_UNSIGNED_SHORT -> bb.getShort(baseOffset + i * 2).toInt() and 0xFFFF
                    COMP_UNSIGNED_INT -> bb.getInt(baseOffset + i * 4)
                    else -> throw IllegalArgumentException("Unsupported index componentType $compType")
                }
                if (v < 0 || v > 65535) {
                    throw IllegalArgumentException("Triangle index $v exceeds uint16 GPU limit")
                }
                out[i] = v.toShort()
            }
            return out
        }

        // 1. Embedded Images
        val images = rawImages.mapIndexed { idx, img ->
            val bvIdx = img.intVal("bufferView", -1)
            val data = if (bvIdx >= 0) readBufferView(bvIdx) else ByteArray(0)
            GltfImageData(
                name = img["name"] as? String ?: "image_$idx",
                mimeType = img["mimeType"] as? String ?: "image/png",
                encodedBytes = data
            )
        }

        fun textureToImageIndex(texRef: Map<String, Any?>?): Int? {
            if (texRef == null) return null
            val texIdx = texRef.intVal("index", -1)
            val tex = rawTextures.getOrNull(texIdx) ?: return null
            val srcIdx = tex.intVal("source", -1)
            return if (srcIdx in images.indices) srcIdx else null
        }

        // 2. Materials (PBR Metallic-Roughness + Normal Map)
        val materials = rawMaterials.mapIndexed { idx, mat ->
            val pbr = mat["pbrMetallicRoughness"] as? Map<String, Any?>
            val bcf = (pbr?.get("baseColorFactor") as? List<Number>)?.map { it.toFloat() }?.toFloatArray()
                ?: floatArrayOf(1f, 1f, 1f, 1f)
            val emf = (mat["emissiveFactor"] as? List<Number>)?.map { it.toFloat() }?.toFloatArray()
                ?: floatArrayOf(0f, 0f, 0f)
            val normTex = mat["normalTexture"] as? Map<String, Any?>

            GltfMaterialData(
                name = mat["name"] as? String ?: "material_$idx",
                baseColorFactor = if (bcf.size >= 4) bcf else floatArrayOf(1f, 1f, 1f, 1f),
                baseColorTextureIndex = textureToImageIndex(pbr?.get("baseColorTexture") as? Map<String, Any?>),
                metallicFactor = pbr?.floatVal("metallicFactor", 0f) ?: 0f,
                roughnessFactor = pbr?.floatVal("roughnessFactor", 0.7f) ?: 0.7f,
                metallicRoughnessTextureIndex = textureToImageIndex(pbr?.get("metallicRoughnessTexture") as? Map<String, Any?>),
                normalTextureIndex = textureToImageIndex(normTex),
                normalScale = normTex?.floatVal("scale", 1f) ?: 1f,
                emissiveFactor = if (emf.size >= 3) emf else floatArrayOf(0f, 0f, 0f)
            )
        }

        // 3. Mesh Primitives
        val primitives = mutableListOf<GltfPrimitiveData>()
        rawMeshes.forEachIndexed { meshIdx, mesh ->
            val rawPrims = (mesh["primitives"] as? List<Map<String, Any?>>).orEmpty()
            rawPrims.forEachIndexed { primIdx, prim ->
                val attrs = prim["attributes"] as? Map<String, Any?> ?: return@forEachIndexed
                val posAcc = attrs.intVal("POSITION", -1)
                if (posAcc < 0) return@forEachIndexed

                val positions = readAccessorAsFloats(posAcc)
                val vCount = positions.size / 3
                val normals = attrs.intVal("NORMAL", -1).let {
                    if (it >= 0) readAccessorAsFloats(it) else FloatArray(vCount * 3) { i -> if (i % 3 == 1) 1f else 0f }
                }
                val uvs = attrs.intVal("TEXCOORD_0", -1).let {
                    if (it >= 0) readAccessorAsFloats(it) else FloatArray(vCount * 2)
                }
                val joints = attrs.intVal("JOINTS_0", -1).let {
                    if (it >= 0) readJointIndicesAsInts(it) else IntArray(vCount * 4)
                }
                val weights = attrs.intVal("WEIGHTS_0", -1).let {
                    if (it >= 0) readAccessorAsFloats(it) else FloatArray(vCount * 4) { i -> if (i % 4 == 0) 1f else 0f }
                }
                val indices = prim.intVal("indices", -1).let {
                    if (it >= 0) readIndicesAsShorts(it) else ShortArray(vCount) { i -> i.toShort() }
                }
                val extras = prim["extras"] as? Map<String, Any?>
                val slotName = extras?.get("slotName") as? String ?: "mesh_${meshIdx}_prim_$primIdx"

                primitives.add(
                    GltfPrimitiveData(
                        slotName = slotName,
                        materialIndex = prim.intVal("material", 0).coerceIn(0, (materials.size - 1).coerceAtLeast(0)),
                        vertexCount = vCount,
                        positions = positions,
                        normals = normals,
                        texCoords = uvs,
                        jointIndices = joints,
                        jointWeights = weights,
                        indices = indices
                    )
                )
            }
        }
        if (primitives.isEmpty()) {
            return GltfLoadResult.Error("No renderable mesh primitives found in '$sourceId'.")
        }

        // 4. Scene Graph Nodes
        val nodes = rawNodes.mapIndexed { idx, node ->
            val children = (node["children"] as? List<Number>)?.map { it.toInt() }?.toIntArray() ?: IntArray(0)
            val t = (node["translation"] as? List<Number>)?.map { it.toFloat() }?.toFloatArray() ?: floatArrayOf(0f, 0f, 0f)
            val r = (node["rotation"] as? List<Number>)?.map { it.toFloat() }?.toFloatArray() ?: floatArrayOf(0f, 0f, 0f, 1f)
            val s = (node["scale"] as? List<Number>)?.map { it.toFloat() }?.toFloatArray() ?: floatArrayOf(1f, 1f, 1f)
            val qLen = sqrt(r[0] * r[0] + r[1] * r[1] + r[2] * r[2] + r[3] * r[3]).coerceAtLeast(1e-6f)
            GltfNodeData(
                index = idx,
                name = node["name"] as? String ?: "node_$idx",
                children = children,
                translation = t,
                rotation = floatArrayOf(r[0] / qLen, r[1] / qLen, r[2] / qLen, r[3] / qLen),
                scale = s
            )
        }

        val defaultSceneIdx = root.intVal("scene", 0)
        val rootNodeIndices = (rawScenes.getOrNull(defaultSceneIdx)?.get("nodes") as? List<Number>)
            ?.map { it.toInt() }
            ?: if (nodes.isNotEmpty()) listOf(0) else emptyList()

        // 5. Skeletal Skin & Inverse Bind Matrices
        val skin = rawSkins.firstOrNull()?.let { sObj ->
            val jointNodes = (sObj["joints"] as? List<Number>)?.map { it.toInt() }?.toIntArray() ?: IntArray(0)
            val ibmAcc = sObj.intVal("inverseBindMatrices", -1)
            val ibms = if (ibmAcc >= 0) {
                readAccessorAsFloats(ibmAcc)
            } else {
                FloatArray(jointNodes.size * 16).also { arr ->
                    for (j in jointNodes.indices) {
                        arr[j * 16 + 0] = 1f; arr[j * 16 + 5] = 1f; arr[j * 16 + 10] = 1f; arr[j * 16 + 15] = 1f
                    }
                }
            }
            GltfSkinData(
                name = sObj["name"] as? String ?: "Skin",
                jointNodeIndices = jointNodes,
                inverseBindMatrices = ibms
            )
        }

        // 6. Skeletal Animations
        val animations = linkedMapOf<String, GltfAnimationClip>()
        rawAnimations.forEachIndexed { idx, animObj ->
            val name = animObj["name"] as? String ?: "anim_$idx"
            val rawSamplers = (animObj["samplers"] as? List<Map<String, Any?>>).orEmpty()
            val rawChannels = (animObj["channels"] as? List<Map<String, Any?>>).orEmpty()
            val channels = mutableListOf<GltfAnimationChannel>()
            var maxDuration = 0f

            for (ch in rawChannels) {
                val target = ch["target"] as? Map<String, Any?> ?: continue
                val targetNode = target.intVal("node", -1)
                if (targetNode !in nodes.indices) continue
                val path = when (target["path"] as? String) {
                    "translation" -> GltfAnimationPath.TRANSLATION
                    "rotation" -> GltfAnimationPath.ROTATION
                    "scale" -> GltfAnimationPath.SCALE
                    else -> continue
                }
                val sampler = rawSamplers.getOrNull(ch.intVal("sampler", -1)) ?: continue
                val times = readAccessorAsFloats(sampler.intVal("input", -1))
                val values = readAccessorAsFloats(sampler.intVal("output", -1))
                if (times.isEmpty()) continue
                val interp = if ((sampler["interpolation"] as? String) == "STEP") {
                    GltfInterpolation.STEP
                } else {
                    GltfInterpolation.LINEAR
                }
                val endT = times.last()
                if (endT > maxDuration) maxDuration = endT
                channels.add(GltfAnimationChannel(targetNode, path, interp, times, values))
            }

            if (channels.isNotEmpty()) {
                animations[name] = GltfAnimationClip(name, maxDuration.coerceAtLeast(0.05f), channels)
            }
        }

        val asset = GltfAsset(
            sourceId = sourceId,
            generator = generator,
            primitives = primitives,
            materials = materials,
            images = images,
            nodes = nodes,
            rootNodeIndices = rootNodeIndices,
            skin = skin,
            animations = animations
        )

        val validationError = validateAsset(asset)
        if (validationError != null) {
            return GltfLoadResult.Error("Validation failed for '$sourceId': $validationError")
        }

        return GltfLoadResult.Success(asset)
    }

    /**
     * Strict runtime safety validation ensuring corrupt geometry, out-of-bounds indices,
     * NaN vertices, or invalid skin weights can never reach OpenGL ES buffers.
     */
    private fun validateAsset(asset: GltfAsset): String? {
        val skin = asset.skin
        if (skin != null) {
            if (skin.jointCount == 0 || skin.jointCount > SkeletalAnimator.MAX_JOINTS) {
                return "Unsupported joint count ${skin.jointCount} (allowed 1..${SkeletalAnimator.MAX_JOINTS})."
            }
            if (skin.inverseBindMatrices.size != skin.jointCount * 16) {
                return "Inverse bind matrices size mismatch (${skin.inverseBindMatrices.size} vs ${skin.jointCount * 16})."
            }
            for (v in skin.inverseBindMatrices) {
                if (!v.isFinite()) return "Non-finite value in inverseBindMatrices."
            }
            for (jNode in skin.jointNodeIndices) {
                if (jNode !in asset.nodes.indices) return "Skin joint references invalid node $jNode."
            }
        }

        for (prim in asset.primitives) {
            val vCount = prim.vertexCount
            if (vCount <= 0) return "Primitive '${prim.slotName}' has zero vertices."
            if (prim.positions.size != vCount * 3 || prim.normals.size != vCount * 3 || prim.texCoords.size != vCount * 2) {
                return "Primitive '${prim.slotName}' attribute array size mismatch."
            }
            if (prim.jointIndices.size != vCount * 4 || prim.jointWeights.size != vCount * 4) {
                return "Primitive '${prim.slotName}' skinning attribute size mismatch."
            }
            if (prim.indices.isEmpty() || prim.indices.size % 3 != 0) {
                return "Primitive '${prim.slotName}' has invalid triangle index count ${prim.indices.size}."
            }
            for (i in prim.indices.indices) {
                val idx = prim.indices[i].toInt() and 0xFFFF
                if (idx !in 0 until vCount) {
                    return "Primitive '${prim.slotName}' has out-of-bounds index $idx (vertexCount=$vCount)."
                }
            }
            for (f in prim.positions) if (!f.isFinite()) return "Non-finite POSITION in '${prim.slotName}'."
            for (f in prim.normals) if (!f.isFinite()) return "Non-finite NORMAL in '${prim.slotName}'."
            for (f in prim.texCoords) if (!f.isFinite()) return "Non-finite TEXCOORD_0 in '${prim.slotName}'."

            val maxJoint = skin?.jointCount ?: 1
            for (v in 0 until vCount) {
                val base = v * 4
                var wSum = 0f
                for (k in 0 until 4) {
                    val w = prim.jointWeights[base + k]
                    if (!w.isFinite() || w < -1e-4f) {
                        return "Invalid negative/non-finite weight $w in '${prim.slotName}' vertex $v."
                    }
                    val clampedW = if (w < 0f) 0f else w
                    prim.jointWeights[base + k] = clampedW
                    wSum += clampedW
                    if (clampedW > 0f && skin != null) {
                        val jIdx = prim.jointIndices[base + k]
                        if (jIdx !in 0 until maxJoint) {
                            return "Out-of-range joint index $jIdx (joints=$maxJoint) in '${prim.slotName}' vertex $v."
                        }
                    }
                }
                if (wSum <= 1e-5f) {
                    return "Zero-sum skinning weights in '${prim.slotName}' vertex $v."
                }
                val invSum = 1f / wSum
                for (k in 0 until 4) {
                    prim.jointWeights[base + k] *= invSum
                }
            }
        }
        return null
    }

    private fun Map<String, Any?>.intVal(key: String, default: Int): Int =
        (this[key] as? Number)?.toInt() ?: default

    private fun Map<String, Any?>.floatVal(key: String, default: Float): Float =
        (this[key] as? Number)?.toFloat() ?: default
}

/**
 * Lightweight, zero-dependency JSON parser for glTF 2.0 JSON chunks.
 */
internal class MiniJsonParser(private val text: String) {
    private var pos = 0

    fun parseValue(): Any? {
        skipWs()
        if (pos >= text.length) throw IllegalArgumentException("Unexpected EOF in JSON")
        return when (text[pos]) {
            '{' -> parseObject()
            '[' -> parseArray()
            '"' -> parseString()
            't' -> { expect("true"); true }
            'f' -> { expect("false"); false }
            'n' -> { expect("null"); null }
            else -> parseNumber()
        }
    }

    private fun parseObject(): Map<String, Any?> {
        pos++ // '{'
        val map = linkedMapOf<String, Any?>()
        skipWs()
        if (pos < text.length && text[pos] == '}') {
            pos++
            return map
        }
        while (pos < text.length) {
            skipWs()
            val key = parseString()
            skipWs()
            if (pos >= text.length || text[pos] != ':') throw IllegalArgumentException("Expected ':' at $pos")
            pos++
            map[key] = parseValue()
            skipWs()
            if (pos < text.length && text[pos] == ',') {
                pos++
            } else if (pos < text.length && text[pos] == '}') {
                pos++
                return map
            } else {
                throw IllegalArgumentException("Expected ',' or '}' at $pos")
            }
        }
        throw IllegalArgumentException("Unterminated JSON object")
    }

    private fun parseArray(): List<Any?> {
        pos++ // '['
        val list = mutableListOf<Any?>()
        skipWs()
        if (pos < text.length && text[pos] == ']') {
            pos++
            return list
        }
        while (pos < text.length) {
            list.add(parseValue())
            skipWs()
            if (pos < text.length && text[pos] == ',') {
                pos++
            } else if (pos < text.length && text[pos] == ']') {
                pos++
                return list
            } else {
                throw IllegalArgumentException("Expected ',' or ']' at $pos")
            }
        }
        throw IllegalArgumentException("Unterminated JSON array")
    }

    private fun parseString(): String {
        if (text[pos] != '"') throw IllegalArgumentException("Expected '\"' at $pos")
        pos++
        val sb = StringBuilder()
        while (pos < text.length) {
            val ch = text[pos++]
            when (ch) {
                '"' -> return sb.toString()
                '\\' -> {
                    if (pos >= text.length) throw IllegalArgumentException("Unterminated escape")
                    when (val esc = text[pos++]) {
                        '"', '\\', '/' -> sb.append(esc)
                        'b' -> sb.append('\b')
                        'f' -> sb.append('\u000C')
                        'n' -> sb.append('\n')
                        'r' -> sb.append('\r')
                        't' -> sb.append('\t')
                        'u' -> {
                            val hex = text.substring(pos, pos + 4)
                            sb.append(hex.toInt(16).toChar())
                            pos += 4
                        }
                        else -> sb.append(esc)
                    }
                }
                else -> sb.append(ch)
            }
        }
        throw IllegalArgumentException("Unterminated string")
    }

    private fun parseNumber(): Number {
        val start = pos
        if (pos < text.length && text[pos] == '-') pos++
        while (pos < text.length && text[pos].isDigit()) pos++
        var isFloat = false
        if (pos < text.length && text[pos] == '.') {
            isFloat = true
            pos++
            while (pos < text.length && text[pos].isDigit()) pos++
        }
        if (pos < text.length && (text[pos] == 'e' || text[pos] == 'E')) {
            isFloat = true
            pos++
            if (pos < text.length && (text[pos] == '+' || text[pos] == '-')) pos++
            while (pos < text.length && text[pos].isDigit()) pos++
        }
        val slice = text.substring(start, pos)
        return if (isFloat) slice.toDouble() else slice.toLong()
    }

    private fun expect(token: String) {
        if (!text.startsWith(token, pos)) throw IllegalArgumentException("Expected '$token' at $pos")
        pos += token.length
    }

    private fun skipWs() {
        while (pos < text.length && text[pos].isWhitespace()) pos++
    }
}
