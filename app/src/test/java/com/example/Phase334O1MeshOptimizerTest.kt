package com.example

import com.example.game.core.GameManager
import com.example.game.gltf.GltfAsset
import com.example.game.gltf.GltfLoadResult
import com.example.game.gltf.GltfLoader
import com.example.game.gltf.GltfPrimitiveData
import com.example.game.world.EnvironmentPropAssetManager
import com.example.game.world.StaticEnvironmentPropId
import com.example.game.world.WorldManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Focused Phase 3.3.4-O1 MeshOptimizer Integration Regression Suite:
 * - Verifies bundled `env_infinity_fountain.glb` loads cleanly through existing `GltfLoader` with zero extensions
 * - Verifies exact geometry, winding, AABB bounds, PBR materials, and byte-for-byte PNG texture preservation
 * - Independently measures FIFO-16 & FIFO-32 ACMR/ATVR/vertex transforms confirming real vertex-cache gains
 * - Verifies skeletal character models (`character_male.glb`, `character_female.glb`) are completely untouched
 * - Verifies Infinity Park solid colliders, animated fountain spray alignment, and GameManager wiring
 * - Verifies 100% offline manifest compliance and optimization report integrity
 */
class Phase334O1MeshOptimizerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun resolveProjectFile(relativePath: String): File {
        val candidates = listOf(
            File(relativePath),
            File("..", relativePath)
        )
        return candidates.firstOrNull { it.exists() }
            ?: error("Could not locate project file '$relativePath' from working dir '${File(".").absolutePath}'")
    }

    private fun assetLoader(assetPath: String): ByteArray? {
        val f = listOf(
            File("app/src/main/assets/$assetPath"),
            File("src/main/assets/$assetPath")
        ).firstOrNull { it.exists() }
        return f?.readBytes()
    }

    private fun loadGlbStrict(file: File): GltfAsset {
        val res = GltfLoader.loadGlb(file.readBytes(), file.name)
        assertTrue("Expected GLB '${file.name}' to load cleanly: $res", res is GltfLoadResult.Success)
        return (res as GltfLoadResult.Success).asset
    }

    private fun extractGlbJsonChunk(bytes: ByteArray): String {
        val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val magic = bb.int
        assertEquals(0x46546C67, magic)
        bb.int // version
        bb.int // total length
        val jsonLen = bb.int
        val jsonType = bb.int
        assertEquals(0x4E4F534A, jsonType)
        return String(bytes, 20, jsonLen, Charsets.UTF_8)
    }

    private data class VertexCacheStats(
        val verticesTransformed: Int,
        val uniqueVertices: Int,
        val acmr: Double,
        val atvr: Double
    )

    /**
     * Exact Kotlin port of `meshopt_analyzeVertexCache` (FIFO cache simulation from
     * `zeux/meshoptimizer/src/indexanalyzer.cpp`, MIT License).
     */
    private fun analyzeVertexCache(indices: ShortArray, vertexCount: Int, cacheSize: Int): VertexCacheStats {
        val cacheTimestamps = IntArray(vertexCount)
        var timestamp = cacheSize + 1
        var transformed = 0

        var i = 0
        while (i < indices.size) {
            for (j in 0 until 3) {
                val idx = indices[i + j].toInt() and 0xFFFF
                if (timestamp - cacheTimestamps[idx] > cacheSize) {
                    cacheTimestamps[idx] = timestamp++
                    transformed++
                }
            }
            i += 3
        }
        val unique = cacheTimestamps.count { it > 0 }
        val tris = indices.size / 3
        return VertexCacheStats(
            verticesTransformed = transformed,
            uniqueVertices = unique,
            acmr = if (tris > 0) transformed.toDouble() / tris.toDouble() else 0.0,
            atvr = if (unique > 0) transformed.toDouble() / unique.toDouble() else 0.0
        )
    }

    private fun canonicalTriangleSignatures(prim: GltfPrimitiveData): List<String> {
        fun vertKey(v: Int): String {
            val px = (prim.positions[v * 3] * 10000f).roundToInt()
            val py = (prim.positions[v * 3 + 1] * 10000f).roundToInt()
            val pz = (prim.positions[v * 3 + 2] * 10000f).roundToInt()
            val nx = (prim.normals[v * 3] * 1000f).roundToInt()
            val ny = (prim.normals[v * 3 + 1] * 1000f).roundToInt()
            val nz = (prim.normals[v * 3 + 2] * 1000f).roundToInt()
            val u = (prim.texCoords[v * 2] * 10000f).roundToInt()
            val tv = (prim.texCoords[v * 2 + 1] * 10000f).roundToInt()
            return "$px,$py,$pz|$nx,$ny,$nz|$u,$tv"
        }

        val out = ArrayList<String>(prim.indices.size / 3)
        var i = 0
        while (i < prim.indices.size) {
            val k0 = vertKey(prim.indices[i].toInt() and 0xFFFF)
            val k1 = vertKey(prim.indices[i + 1].toInt() and 0xFFFF)
            val k2 = vertKey(prim.indices[i + 2].toInt() and 0xFFFF)
            // Cyclic rotations preserve triangle winding; reversed winding produces a different key.
            val r0 = "$k0;$k1;$k2"
            val r1 = "$k1;$k2;$k0"
            val r2 = "$k2;$k0;$k1"
            out.add(minOf(r0, r1, r2))
            i += 3
        }
        out.sort()
        return out
    }

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    @Test
    fun optimizedEnvironmentGlbLoadsThroughExistingGltfLoaderWithoutExtensions() {
        val mgr = EnvironmentPropAssetManager(::assetLoader)
        val asset = mgr.getOrLoad(StaticEnvironmentPropId.INFINITY_PARK_FOUNTAIN)
        assertNotNull("Optimized environment GLB must load through existing GltfLoader", asset)
        assertNull("Load error must be null", mgr.getLoadError(StaticEnvironmentPropId.INFINITY_PARK_FOUNTAIN))
        requireNotNull(asset)

        assertTrue("Generator should identify gltfpack (actual='${asset.generator}')", asset.generator.contains("gltfpack"))
        assertNull("Static environment model must not carry a skin", asset.skin)
        assertTrue("Static environment model must not carry animations", asset.animations.isEmpty())
        assertEquals(3, asset.materials.size)
        assertEquals(3, asset.images.size)
        assertEquals(4, asset.primitives.size)

        val slots = asset.primitives.map { it.slotName }.toSet()
        assertEquals(setOf("fountain_stone", "fountain_bronze", "fountain_water", "lod1_proxy"), slots)

        val optBytes = resolveProjectFile("app/src/main/assets/models/environment/env_infinity_fountain.glb").readBytes()
        val jsonChunk = extractGlbJsonChunk(optBytes)
        assertFalse("Optimized GLB must not require or use quantization/meshopt extensions", jsonChunk.contains("extensionsUsed"))
        assertFalse("Optimized GLB must not declare extensionsRequired", jsonChunk.contains("extensionsRequired"))
    }

    @Test
    fun geometryWindingBoundsMaterialsAndTexturesMatchUnoptimizedReference() {
        val origAsset = loadGlbStrict(resolveProjectFile("tools/source_models/env_infinity_fountain_unoptimized.glb"))
        val optAsset = loadGlbStrict(resolveProjectFile("app/src/main/assets/models/environment/env_infinity_fountain.glb"))

        assertEquals(origAsset.totalVertexCount, optAsset.totalVertexCount)
        assertEquals(origAsset.totalTriangleCount, optAsset.totalTriangleCount)
        assertEquals(origAsset.primitives.size, optAsset.primitives.size)
        assertEquals(origAsset.materials.size, optAsset.materials.size)
        assertEquals(origAsset.images.size, optAsset.images.size)

        // Exact PBR materials preservation
        for (i in origAsset.materials.indices) {
            val m0 = origAsset.materials[i]
            val m1 = optAsset.materials[i]
            assertEquals(m0.name, m1.name)
            assertEquals(m0.baseColorTextureIndex, m1.baseColorTextureIndex)
            assertEquals(m0.metallicFactor, m1.metallicFactor, 1e-4f)
            assertEquals(m0.roughnessFactor, m1.roughnessFactor, 1e-4f)
            for (c in 0 until 4) assertEquals(m0.baseColorFactor[c], m1.baseColorFactor[c], 1e-4f)
            for (c in 0 until 3) assertEquals(m0.emissiveFactor[c], m1.emissiveFactor[c], 1e-4f)
        }

        // Exact byte-for-byte PNG texture preservation
        for (i in origAsset.images.indices) {
            assertEquals(origAsset.images[i].mimeType, optAsset.images[i].mimeType)
            assertTrue(
                "Embedded PNG texture #$i bytes must be identical",
                origAsset.images[i].encodedBytes.contentEquals(optAsset.images[i].encodedBytes)
            )
        }

        // Exact per-primitive oriented triangle & bounding-box preservation
        val origBySlot = origAsset.primitives.associateBy { it.slotName }
        val optBySlot = optAsset.primitives.associateBy { it.slotName }
        assertEquals(origBySlot.keys, optBySlot.keys)

        for (slot in origBySlot.keys) {
            val p0 = origBySlot.getValue(slot)
            val p1 = optBySlot.getValue(slot)
            assertEquals("Vertex count mismatch for '$slot'", p0.vertexCount, p1.vertexCount)
            assertEquals("Index count mismatch for '$slot'", p0.indices.size, p1.indices.size)
            assertEquals("Material index mismatch for '$slot'", p0.materialIndex, p1.materialIndex)

            for (axis in 0 until 3) {
                val min0 = (0 until p0.vertexCount).minOf { p0.positions[it * 3 + axis] }
                val max0 = (0 until p0.vertexCount).maxOf { p0.positions[it * 3 + axis] }
                val min1 = (0 until p1.vertexCount).minOf { p1.positions[it * 3 + axis] }
                val max1 = (0 until p1.vertexCount).maxOf { p1.positions[it * 3 + axis] }
                assertTrue(abs(min0 - min1) < 1e-4f)
                assertTrue(abs(max0 - max1) < 1e-4f)
            }

            assertEquals(
                "Oriented triangle geometry changed for '$slot'",
                canonicalTriangleSignatures(p0),
                canonicalTriangleSignatures(p1)
            )
        }
    }

    @Test
    fun vertexCacheOptimizationMeasurablyImprovesAcmrAtvrAndTransforms() {
        val origAsset = loadGlbStrict(resolveProjectFile("tools/source_models/env_infinity_fountain_unoptimized.glb"))
        val optAsset = loadGlbStrict(resolveProjectFile("app/src/main/assets/models/environment/env_infinity_fountain.glb"))

        val origBySlot = origAsset.primitives.associateBy { it.slotName }
        val optBySlot = optAsset.primitives.associateBy { it.slotName }

        var origXf16 = 0
        var optXf16 = 0
        var origXf32 = 0
        var optXf32 = 0
        var totalVerts = 0
        var totalTris = 0

        for (slot in origBySlot.keys) {
            val p0 = origBySlot.getValue(slot)
            val p1 = optBySlot.getValue(slot)
            val s0_16 = analyzeVertexCache(p0.indices, p0.vertexCount, cacheSize = 16)
            val s1_16 = analyzeVertexCache(p1.indices, p1.vertexCount, cacheSize = 16)
            val s0_32 = analyzeVertexCache(p0.indices, p0.vertexCount, cacheSize = 32)
            val s1_32 = analyzeVertexCache(p1.indices, p1.vertexCount, cacheSize = 32)

            assertTrue("FIFO-16 ACMR must improve for '$slot' (${s0_16.acmr} -> ${s1_16.acmr})", s1_16.acmr < s0_16.acmr)
            assertTrue("FIFO-16 ATVR must improve for '$slot' (${s0_16.atvr} -> ${s1_16.atvr})", s1_16.atvr < s0_16.atvr)
            assertTrue("FIFO-16 transforms must drop for '$slot'", s1_16.verticesTransformed < s0_16.verticesTransformed)

            origXf16 += s0_16.verticesTransformed
            optXf16 += s1_16.verticesTransformed
            origXf32 += s0_32.verticesTransformed
            optXf32 += s1_32.verticesTransformed
            totalVerts += p1.vertexCount
            totalTris += p1.indices.size / 3
        }

        val reduction16Pct = (1.0 - optXf16.toDouble() / origXf16.toDouble()) * 100.0
        val reduction32Pct = (1.0 - optXf32.toDouble() / origXf32.toDouble()) * 100.0
        val optAtvr16 = optXf16.toDouble() / totalVerts.toDouble()
        val optAcmr16 = optXf16.toDouble() / totalTris.toDouble()

        assertTrue("Expected >= 30% FIFO-16 transform reduction (actual=${"%.2f".format(reduction16Pct)}%)", reduction16Pct >= 30.0)
        assertTrue("Expected >= 25% FIFO-32 transform reduction (actual=${"%.2f".format(reduction32Pct)}%)", reduction32Pct >= 25.0)
        assertTrue("Expected optimized FIFO-16 ATVR < 1.20 (actual=$optAtvr16)", optAtvr16 < 1.20)
        assertTrue("Expected optimized FIFO-16 ACMR < 0.72 (actual=$optAcmr16)", optAcmr16 < 0.72)
    }

    @Test
    fun skeletalCharacterModelsRemainCompletelyUntouched() {
        val maleFile = resolveProjectFile("app/src/main/assets/models/character_male.glb")
        val femaleFile = resolveProjectFile("app/src/main/assets/models/character_female.glb")

        assertEquals("character_male.glb byte size must remain unchanged", 536_232L, maleFile.length())
        assertEquals("character_female.glb byte size must remain unchanged", 535_444L, femaleFile.length())

        val male = loadGlbStrict(maleFile)
        val female = loadGlbStrict(femaleFile)

        for ((name, asset) in listOf("male" to male, "female" to female)) {
            assertFalse("Skeletal $name character must not be modified by gltfpack", asset.generator.contains("gltfpack"))
            assertEquals(2015, asset.totalVertexCount)
            assertEquals(3604, asset.totalTriangleCount)
            assertEquals(20, asset.activeJointCount)
            assertEquals(43, asset.animations.size)
            assertEquals(6, asset.images.size)
        }
    }

    @Test
    fun worldFountainPlacementPreservesSolidCollidersAndSafeGameplay() {
        val world = WorldManager()
        val rimCollider = world.solidColliders.firstOrNull { it.tag == "fountain_rim" }
        val spireCollider = world.solidColliders.firstOrNull { it.tag == "fountain_spire" }
        assertNotNull("Infinity Park fountain_rim solid collider must be preserved", rimCollider)
        assertNotNull("Infinity Park fountain_spire solid collider must be preserved", spireCollider)
        assertTrue("Animated fountain_jet spray must remain present", world.renderObjects.any { it.id == "fountain_jet" })

        val gm = GameManager(
            storageDir = tempFolder.newFolder("meshopt_gm"),
            assetBytesProvider = ::assetLoader,
            enableAudioHardware = false
        )
        assertEquals(1, gm.environmentPropAssetManager.placements.size)
        val placement = gm.environmentPropAssetManager.placements.first()
        assertEquals(StaticEnvironmentPropId.INFINITY_PARK_FOUNTAIN, placement.propId)
        assertEquals(-40f, placement.position.x, 1e-4f)
        assertEquals(0.20f, placement.position.y, 1e-4f)
        assertEquals(-40f, placement.position.z, 1e-4f)
        assertNotNull(gm.environmentPropAssetManager.getOrLoad(placement.propId))
    }

    @Test
    fun offlineBuildAndOptimizationReportIntegrity() {
        val manifest = resolveProjectFile("app/src/main/AndroidManifest.xml").readText()
        assertFalse("App must remain 100% offline with zero INTERNET permission", manifest.contains("android.permission.INTERNET"))

        val reportFile = resolveProjectFile("tools/meshopt_reports/env_infinity_fountain_report.json")
        val reportText = reportFile.readText()
        assertTrue(reportText.contains("\"license\": \"MIT\""))
        assertTrue(reportText.contains("https://github.com/zeux/meshoptimizer"))
        assertTrue(reportText.contains("\"geometryPreservedExact\": true"))
        assertTrue(reportText.contains("\"materialsPreservedExact\": true"))
        assertTrue(reportText.contains("\"texturesPreservedSha256Exact\": true"))

        val optBytes = resolveProjectFile("app/src/main/assets/models/environment/env_infinity_fountain.glb").readBytes()
        assertTrue(
            "Optimization report SHA-256 must match bundled env_infinity_fountain.glb",
            reportText.contains(sha256Hex(optBytes))
        )
    }
}
