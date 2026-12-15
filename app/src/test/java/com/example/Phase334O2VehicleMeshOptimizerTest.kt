package com.example

import com.example.game.core.GameManager
import com.example.game.core.GameScreen
import com.example.game.gltf.GltfAsset
import com.example.game.gltf.GltfLoadResult
import com.example.game.gltf.GltfLoader
import com.example.game.gltf.GltfPrimitiveData
import com.example.game.math.Vec3
import com.example.game.vehicle.VehicleAssetManager
import com.example.game.vehicle.VehicleCategory
import com.example.game.vehicle.VehicleControlCommand
import com.example.game.vehicle.VehiclePaintColor
import com.example.game.vehicle.VehicleWheelFinish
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
 * Focused Phase 3.3.4-O2 Vehicle Mesh Optimization Regression Suite:
 * - Verifies optimized `vehicle_sports_car.glb` loads cleanly via existing `VehicleAssetManager` / `GltfLoader` with zero extensions
 * - Verifies 100% geometry, oriented triangle winding, materials, PNG textures, and per-slot AABB alignment
 *   (wheel rotation pivots, door_fl hinge space, steering_wheel pivot, cockpit interior slots)
 * - Independently verifies FIFO-16/FIFO-32 vertex-cache gains (aggregate + 4x-wheel rendered LOD0 car)
 *   and sequential vertex-fetch locality (0 first-use inversions)
 * - Verifies sports car physics, collision bounds, door animation, wheel rotation, steering wheel rotation, and customization
 * - Verifies all other 7 vehicle GLBs, both skeletal character GLBs, and static environment GLB are untouched
 * - Verifies 100% offline manifest compliance and optimization report SHA-256 parity
 */
class Phase334O2VehicleMeshOptimizerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val expectedSportsCarSlots = listOf(
        "body_paint",
        "glass",
        "trim_interior",
        "interior_dash",
        "interior_gauges",
        "interior_seats",
        "interior_mirror",
        "chrome_trim",
        "door_fl",
        "steering_wheel",
        "lights_head",
        "lights_brake",
        "lights_reverse",
        "lights_ind_left",
        "lights_ind_right",
        "wheel_tire",
        "wheel_rim",
        "lod1_proxy"
    )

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
        assertEquals(0x46546C67, bb.int)
        bb.int // version
        bb.int // total length
        val jsonLen = bb.int
        assertEquals(0x4E4F534A, bb.int)
        return String(bytes, 20, jsonLen, Charsets.UTF_8)
    }

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private data class VertexCacheStats(
        val verticesTransformed: Int,
        val uniqueVertices: Int,
        val acmr: Double,
        val atvr: Double
    )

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

    private fun countFirstUseInversions(indices: ShortArray, vertexCount: Int): Int {
        val seen = BooleanArray(vertexCount)
        var prev = -1
        var inversions = 0
        for (raw in indices) {
            val idx = raw.toInt() and 0xFFFF
            if (!seen[idx]) {
                seen[idx] = true
                if (prev >= 0 && idx < prev) inversions++
                prev = idx
            }
        }
        return inversions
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
            val r0 = "$k0;$k1;$k2"
            val r1 = "$k1;$k2;$k0"
            val r2 = "$k2;$k0;$k1"
            out.add(minOf(r0, r1, r2))
            i += 3
        }
        out.sort()
        return out
    }

    private fun primitiveBounds(prim: GltfPrimitiveData): Pair<FloatArray, FloatArray> {
        val minB = floatArrayOf(Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY)
        val maxB = floatArrayOf(Float.NEGATIVE_INFINITY, Float.NEGATIVE_INFINITY, Float.NEGATIVE_INFINITY)
        for (v in 0 until prim.vertexCount) {
            for (a in 0 until 3) {
                val c = prim.positions[v * 3 + a]
                if (c < minB[a]) minB[a] = c
                if (c > maxB[a]) maxB[a] = c
            }
        }
        return minB to maxB
    }

    @Test
    fun optimizedSportsCarGlbLoadsThroughVehicleAssetManagerWithoutExtensions() {
        val assetMgr = VehicleAssetManager(::assetLoader)
        val asset = assetMgr.getOrLoad(VehicleCategory.SPORTS_CAR)
        assertNotNull("Optimized sports car GLB must load through existing VehicleAssetManager", asset)
        assertNull("Load error must be null", assetMgr.getLoadError(VehicleCategory.SPORTS_CAR))
        requireNotNull(asset)

        assertTrue("Generator must identify gltfpack (actual='${asset.generator}')", asset.generator.contains("gltfpack"))
        assertNull("Sports car model must remain non-skinned", asset.skin)
        assertTrue("Sports car model must remain free of glTF animation clips", asset.animations.isEmpty())
        assertEquals(9, asset.materials.size)
        assertEquals(3, asset.images.size)
        assertEquals(expectedSportsCarSlots, asset.primitives.map { it.slotName })

        val optBytes = resolveProjectFile("app/src/main/assets/models/vehicles/vehicle_sports_car.glb").readBytes()
        val jsonChunk = extractGlbJsonChunk(optBytes)
        assertFalse("Optimized sports car GLB must not declare extensionsUsed", jsonChunk.contains("extensionsUsed"))
        assertFalse("Optimized sports car GLB must not declare extensionsRequired", jsonChunk.contains("extensionsRequired"))
    }

    @Test
    fun sportsCarGeometryWindingMaterialsTexturesAndPartAlignmentsPreserved() {
        val origAsset = loadGlbStrict(resolveProjectFile("tools/source_models/vehicle_sports_car_unoptimized.glb"))
        val optAsset = loadGlbStrict(resolveProjectFile("app/src/main/assets/models/vehicles/vehicle_sports_car.glb"))

        assertEquals(origAsset.totalTriangleCount, optAsset.totalTriangleCount)
        assertTrue(
            "Optimized vertex count (${optAsset.totalVertexCount}) must not exceed original (${origAsset.totalVertexCount})",
            optAsset.totalVertexCount <= origAsset.totalVertexCount
        )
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

        // Exact byte-for-byte embedded PNG preservation
        for (i in origAsset.images.indices) {
            assertEquals(origAsset.images[i].mimeType, optAsset.images[i].mimeType)
            assertTrue(
                "Embedded PNG texture #$i bytes must be identical",
                origAsset.images[i].encodedBytes.contentEquals(optAsset.images[i].encodedBytes)
            )
        }

        // Exact per-slot oriented triangle geometry, material binding, and local AABB parity
        val origBySlot = origAsset.primitives.associateBy { it.slotName }
        val optBySlot = optAsset.primitives.associateBy { it.slotName }
        assertEquals(origBySlot.keys, optBySlot.keys)

        for (slot in expectedSportsCarSlots) {
            val p0 = origBySlot.getValue(slot)
            val p1 = optBySlot.getValue(slot)
            assertEquals("Index count mismatch for '$slot'", p0.indices.size, p1.indices.size)
            assertEquals("Material index mismatch for '$slot'", p0.materialIndex, p1.materialIndex)

            val (min0, max0) = primitiveBounds(p0)
            val (min1, max1) = primitiveBounds(p1)
            for (axis in 0 until 3) {
                assertTrue("Min bound drift in '$slot' axis $axis", abs(min0[axis] - min1[axis]) < 1e-4f)
                assertTrue("Max bound drift in '$slot' axis $axis", abs(max0[axis] - max1[axis]) < 1e-4f)
            }
            assertEquals(
                "Oriented triangle geometry changed for '$slot'",
                canonicalTriangleSignatures(p0),
                canonicalTriangleSignatures(p1)
            )
        }

        // Explicit wheel rotation pivot symmetry around local origin (0,0,0) matching wheelRadius = 0.34m
        val tireBounds = primitiveBounds(optBySlot.getValue("wheel_tire"))
        assertEquals(0f, (tireBounds.first[1] + tireBounds.second[1]) * 0.5f, 1e-3f)
        assertEquals(0f, (tireBounds.first[2] + tireBounds.second[2]) * 0.5f, 1e-3f)
        assertEquals(VehicleCategory.SPORTS_CAR.wheelRadius, tireBounds.second[1], 0.02f)

        val rimBounds = primitiveBounds(optBySlot.getValue("wheel_rim"))
        assertEquals(0f, (rimBounds.first[1] + rimBounds.second[1]) * 0.5f, 1e-3f)
        assertEquals(0f, (rimBounds.first[2] + rimBounds.second[2]) * 0.5f, 1e-3f)

        // Explicit steering wheel pivot centering around (0,0,0)
        val steerBounds = primitiveBounds(optBySlot.getValue("steering_wheel"))
        assertEquals(0f, (steerBounds.first[0] + steerBounds.second[0]) * 0.5f, 1e-3f)
        assertEquals(0f, (steerBounds.first[1] + steerBounds.second[1]) * 0.5f, 1e-3f)

        // Explicit cockpit interior alignment stays behind steering pivot & inside cabin height
        val dashBounds = primitiveBounds(optBySlot.getValue("interior_dash"))
        val seatsBounds = primitiveBounds(optBySlot.getValue("interior_seats"))
        assertTrue("Dashboard must remain forward of seats in cockpit", dashBounds.second[2] > seatsBounds.second[2])
        assertTrue(
            "Cockpit camera height (${VehicleCategory.SPORTS_CAR.cockpitCamOffset.y}m) must sit above seat base",
            VehicleCategory.SPORTS_CAR.cockpitCamOffset.y > seatsBounds.first[1]
        )
    }

    @Test
    fun sportsCarVertexCacheAndVertexFetchLocalityMeasurablyImprove() {
        val origAsset = loadGlbStrict(resolveProjectFile("tools/source_models/vehicle_sports_car_unoptimized.glb"))
        val optAsset = loadGlbStrict(resolveProjectFile("app/src/main/assets/models/vehicles/vehicle_sports_car.glb"))

        val origBySlot = origAsset.primitives.associateBy { it.slotName }
        val optBySlot = optAsset.primitives.associateBy { it.slotName }

        var origXf16 = 0
        var optXf16 = 0
        var origXf32 = 0
        var optXf32 = 0
        var origLod0Xf16 = 0
        var optLod0Xf16 = 0
        var origInversions = 0
        var optInversions = 0

        val curvedSlotsExpectedToImprove = setOf(
            "body_paint",
            "interior_dash",
            "chrome_trim",
            "steering_wheel",
            "wheel_tire",
            "wheel_rim",
            "lod1_proxy"
        )

        for (slot in expectedSportsCarSlots) {
            val p0 = origBySlot.getValue(slot)
            val p1 = optBySlot.getValue(slot)
            val s0_16 = analyzeVertexCache(p0.indices, p0.vertexCount, cacheSize = 16)
            val s1_16 = analyzeVertexCache(p1.indices, p1.vertexCount, cacheSize = 16)
            val s0_32 = analyzeVertexCache(p0.indices, p0.vertexCount, cacheSize = 32)
            val s1_32 = analyzeVertexCache(p1.indices, p1.vertexCount, cacheSize = 32)

            assertTrue(
                "FIFO-16 transforms must never regress for '$slot' (${s0_16.verticesTransformed} -> ${s1_16.verticesTransformed})",
                s1_16.verticesTransformed <= s0_16.verticesTransformed
            )
            if (slot in curvedSlotsExpectedToImprove) {
                assertTrue(
                    "Curved slot '$slot' must strictly reduce FIFO-16 transforms (${s0_16.verticesTransformed} -> ${s1_16.verticesTransformed})",
                    s1_16.verticesTransformed < s0_16.verticesTransformed
                )
                assertTrue(
                    "Curved slot '$slot' must strictly improve FIFO-16 ACMR (${s0_16.acmr} -> ${s1_16.acmr})",
                    s1_16.acmr < s0_16.acmr
                )
            }

            val inv0 = countFirstUseInversions(p0.indices, p0.vertexCount)
            val inv1 = countFirstUseInversions(p1.indices, p1.vertexCount)
            assertEquals("Optimized slot '$slot' must have 0 first-use vertex-fetch inversions", 0, inv1)

            origXf16 += s0_16.verticesTransformed
            optXf16 += s1_16.verticesTransformed
            origXf32 += s0_32.verticesTransformed
            optXf32 += s1_32.verticesTransformed
            origInversions += inv0
            optInversions += inv1

            if (slot != "lod1_proxy") {
                val drawMult = if (slot == "wheel_tire" || slot == "wheel_rim") 4 else 1
                origLod0Xf16 += s0_16.verticesTransformed * drawMult
                optLod0Xf16 += s1_16.verticesTransformed * drawMult
            }
        }

        val aggReduction16Pct = (1.0 - optXf16.toDouble() / origXf16.toDouble()) * 100.0
        val lod0Reduction16Pct = (1.0 - optLod0Xf16.toDouble() / origLod0Xf16.toDouble()) * 100.0

        assertTrue("Expected >= 14% aggregate FIFO-16 transform reduction (actual=${"%.2f".format(aggReduction16Pct)}%)", aggReduction16Pct >= 14.0)
        assertTrue("Expected >= 17% rendered LOD0 car FIFO-16 transform reduction (actual=${"%.2f".format(lod0Reduction16Pct)}%)", lod0Reduction16Pct >= 17.0)
        assertTrue("Expected FIFO-32 transforms to decrease ($origXf32 -> $optXf32)", optXf32 < origXf32)
        assertTrue("Original model had non-sequential vertex fetches (actual=$origInversions)", origInversions > 300)
        assertEquals("Optimized model must have zero first-use vertex-fetch inversions", 0, optInversions)
    }

    @Test
    fun sportsCarPhysicsCollisionsAnimationsAndCustomizationRemainIntact() {
        val dir = tempFolder.newFolder("o2_sports_car_sim")
        val gm = GameManager(
            storageDir = dir,
            assetBytesProvider = ::assetLoader,
            enableAudioHardware = false
        )
        gm.startNewGame()

        val cat = VehicleCategory.SPORTS_CAR
        assertEquals(0.98f, cat.halfWidth, 1e-4f)
        assertEquals(2.20f, cat.halfLength, 1e-4f)
        assertEquals(1.26f, cat.heightMeters, 1e-4f)
        assertEquals(0.34f, cat.wheelRadius, 1e-4f)

        val sportsCar = gm.vehicleManager.vehicles.first { it.category == VehicleCategory.SPORTS_CAR }
        gm.playerController.placeOnVehicleExit(Vec3(sportsCar.position.x + 1.5f, sportsCar.position.y, sportsCar.position.z), 0f)
        assertTrue("Player must be able to enter optimized sports car", gm.tryEnterNearestVehicle())

        // Verify door animation opens during entry sequence and player settles into cockpit
        var maxDoorOpen = 0f
        repeat(60) {
            gm.stepSimulation(1f / 60f)
            if (sportsCar.doorOpenAmount > maxDoorOpen) maxDoorOpen = sportsCar.doorOpenAmount
        }
        assertTrue("Driver door animation must open during entry (maxDoorOpen=$maxDoorOpen)", maxDoorOpen > 0.2f)
        assertTrue("Player must settle into seated driving state", gm.vehicleManager.isSeatedDriving())

        // Verify Garage customization applies cleanly to sports car paint, rims, and headlights
        gm.openVehicleCustomization()
        assertEquals(GameScreen.VEHICLE_CUSTOMIZE, gm.uiState.value.screen)
        gm.updateVehiclePaint(VehiclePaintColor.SOLAR_YELLOW)
        gm.updateVehicleWheelFinish(VehicleWheelFinish.BRONZE_GOLD)
        gm.toggleVehicleHeadlights(true)
        gm.closeVehicleCustomization()
        assertEquals(VehiclePaintColor.SOLAR_YELLOW, sportsCar.appearance.paintColor)
        assertEquals(VehicleWheelFinish.BRONZE_GOLD, sportsCar.appearance.wheelFinish)
        assertTrue(sportsCar.headlightsOn)

        // Verify driving physics, wheel spin rotation, and steering wheel rotation remain intact
        sportsCar.position = Vec3(0f, 0f, 35f)
        sportsCar.yawDeg = 180f
        sportsCar.handbrakeActive = false
        sportsCar.engineRunning = true
        repeat(90) {
            gm.vehicleManager.physicsSystem.stepVehicle(
                sportsCar,
                VehicleControlCommand(throttle = 1f, steer = 0.6f),
                gm.vehicleManager.vehicles,
                manualTransmission = false,
                dt = 1f / 60f
            )
        }
        assertTrue("Sports car must accelerate smoothly", sportsCar.speedKmh > 40f)
        assertTrue("Sports car wheels must rotate while driving", abs(sportsCar.wheelSpinDeg) > 40f)
        assertTrue("Sports car front wheels must steer", abs(sportsCar.steerAngleDeg) > 5f)
        val steerWheelAngle = gm.vehicleManager.animationManager.steeringWheelAngleDeg(sportsCar)
        assertTrue("Cockpit steering wheel must rotate with steer angle", abs(steerWheelAngle) > 20f)

        gm.release()
    }

    @Test
    fun otherSevenVehiclesCharactersAndEnvironmentGlbsRemainUntouched() {
        val untouchedVehicles = mapOf(
            "vehicle_luxury_sedan.glb" to (110_184L to "ea860ea5bb9d8cfcd8a5c3b8a7199b97a0eee178bbd01d35992492025e17c869"),
            "vehicle_compact_hatchback.glb" to (105_952L to "ee16c17d2ee7762613288cf0b4ba48483dcb87634e5f982d1876bf0ad937c609"),
            "vehicle_suv.glb" to (112_028L to "cc8d16f9cdcf3467bf153aff0129523501eaf9f373defd3958360cea0c3c6636"),
            "vehicle_pickup_truck.glb" to (109_704L to "8e901490f2084ace330c5f8bbacffca0c9c4df79278902a96126b22dbeff3509"),
            "vehicle_delivery_van.glb" to (103_464L to "b2ac73ec782cb7648465c6037b7bb493094c5d2c4a3370bed3887a9f8a86d793"),
            "vehicle_motorcycle.glb" to (62_028L to "458ea42db9fcc91c73a3c562dabb4e00d2a7a1294709b0528defaab30403ea1c"),
            "vehicle_bicycle.glb" to (52_900L to "d47c3892def2d0e8c3e202b099dcaa7ced3b9fb68859a8cb70e7b2e8ce8f3f26")
        )

        for ((fileName, expected) in untouchedVehicles) {
            val file = resolveProjectFile("app/src/main/assets/models/vehicles/$fileName")
            val bytes = file.readBytes()
            assertEquals("$fileName byte size must remain untouched", expected.first, bytes.size.toLong())
            assertEquals("$fileName SHA-256 must remain untouched", expected.second, sha256Hex(bytes))
            val asset = loadGlbStrict(file)
            assertFalse("$fileName must not be modified by gltfpack", asset.generator.contains("gltfpack"))
        }

        // Skeletal characters and Phase 3.3.4-O1 static environment model must remain untouched
        assertEquals(536_232L, resolveProjectFile("app/src/main/assets/models/character_male.glb").length())
        assertEquals(535_444L, resolveProjectFile("app/src/main/assets/models/character_female.glb").length())
        assertEquals(210_332L, resolveProjectFile("app/src/main/assets/models/environment/env_infinity_fountain.glb").length())
    }

    @Test
    fun offlineManifestAndSportsCarOptimizationReportIntegrity() {
        val manifest = resolveProjectFile("app/src/main/AndroidManifest.xml").readText()
        assertFalse("App must remain 100% offline with zero INTERNET permission", manifest.contains("android.permission.INTERNET"))

        val reportFile = resolveProjectFile("tools/meshopt_reports/vehicle_sports_car_report.json")
        val reportText = reportFile.readText()
        assertTrue(reportText.contains("\"phase\": \"PHASE-3.3.4-O2\""))
        assertTrue(reportText.contains("\"license\": \"MIT\""))
        assertTrue(reportText.contains("\"geometryPreservedExact\": true"))
        assertTrue(reportText.contains("\"perSlotBoundsPreservedExact\": true"))
        assertTrue(reportText.contains("\"materialsPreservedExact\": true"))
        assertTrue(reportText.contains("\"texturesPreservedSha256Exact\": true"))

        val optBytes = resolveProjectFile("app/src/main/assets/models/vehicles/vehicle_sports_car.glb").readBytes()
        assertTrue(
            "Optimization report SHA-256 must match bundled vehicle_sports_car.glb",
            reportText.contains(sha256Hex(optBytes))
        )
    }
}
