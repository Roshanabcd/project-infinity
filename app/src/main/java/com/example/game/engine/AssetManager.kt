package com.example.game.engine

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.opengl.GLES30
import android.opengl.GLUtils
import com.example.game.settings.QualityTier
import com.example.game.world.MeshType
import com.example.game.world.TextureType
import java.util.EnumMap
import kotlin.math.abs
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Manages procedural mipmapped PBR GPU texture sets (Albedo, Tangent-Space Normal, Packed PBR
 * [R=Roughness, G=Metallic, B=AO]) and shared 3D meshes tied to the active OpenGL ES 3.0 context.
 *
 * Scales resolution genuinely with [QualityTier]:
 * - LOW:    128×128 albedo + shared lightweight flat normal/PBR maps (~1.7 MB total)
 * - MEDIUM: 256×256 albedo + 128×128 normal/PBR maps (~8.5 MB total)
 * - HIGH/ULTRA: 512×512 albedo + 256×256 normal/PBR maps (~34 MB total, well within mobile budget)
 */
class AssetManager {
    private val albedoTextures = EnumMap<TextureType, Int>(TextureType::class.java)
    private val normalTextures = EnumMap<TextureType, Int>(TextureType::class.java)
    private val pbrTextures = EnumMap<TextureType, Int>(TextureType::class.java)
    private val meshes = EnumMap<MeshType, GpuMesh>(MeshType::class.java)

    private var defaultFlatNormalTex: Int = 0
    private var defaultPbrTex: Int = 0

    var activeTextureQuality: QualityTier = QualityTier.MEDIUM
        private set

    var skyMesh: GpuMesh? = null
        private set
    var blitQuad: GpuMesh? = null
        private set
    var waterMesh: GpuMesh? = null
        private set
    var estimatedTextureBytes: Long = 0L
        private set

    fun initializeGpuAssets(textureQuality: QualityTier = QualityTier.MEDIUM) {
        release()
        meshes[MeshType.BOX] = MeshBuilder.createUnitBox()
        meshes[MeshType.CYLINDER] = MeshBuilder.createUnitCylinder(14)
        meshes[MeshType.CONE] = MeshBuilder.createUnitCone(12)
        meshes[MeshType.PLANE] = MeshBuilder.createUnitBox()
        meshes[MeshType.WEDGE_ROOF] = MeshBuilder.createWedgeRoof()
        meshes[MeshType.SPHERE_CANOPY] = MeshBuilder.createSphereCanopy(10, 6)
        skyMesh = MeshBuilder.createSkyCube()
        blitQuad = MeshBuilder.createFullscreenQuad()
        waterMesh = MeshBuilder.createWaterGrid(32)

        rebuildTextures(textureQuality)
    }

    /**
     * Rebuilds procedural PBR textures when the user changes Texture Quality in Settings,
     * preserving shared geometry VBOs with zero scene interruption.
     *
     * Phase 3.3.4-R7: Reuses pixel/luma/detail scratch buffers across all 20 textures, scales
     * each albedo bitmap at most once, and steps down gracefully if [OutOfMemoryError] occurs.
     */
    fun rebuildTextures(textureQuality: QualityTier) {
        var attemptQuality = textureQuality
        while (true) {
            try {
                rebuildTexturesInternal(attemptQuality)
                return
            } catch (_: OutOfMemoryError) {
                deleteTextureSet()
                attemptQuality = when (attemptQuality) {
                    QualityTier.ULTRA, QualityTier.HIGH -> QualityTier.MEDIUM
                    QualityTier.MEDIUM -> QualityTier.LOW
                    QualityTier.LOW -> return
                }
            }
        }
    }

    private fun rebuildTexturesInternal(textureQuality: QualityTier) {
        deleteTextureSet()
        activeTextureQuality = textureQuality

        val albedoSize = textureSizeForQuality(textureQuality)
        val detailSize = detailMapSizeForQuality(textureQuality)
        val buildDetailMaps = textureQuality.level >= QualityTier.MEDIUM.level && detailSize > 0

        defaultFlatNormalTex = uploadSolidTexture(128, 128, 255)
        defaultPbrTex = uploadSolidTexture(210, 12, 245) // Rough=0.82, Metal=0.05, AO=0.96

        // Reusable scratch buffers eliminate ~34 transient 256 KB allocations & GC pauses
        val detailPixelCount = if (buildDetailMaps) detailSize * detailSize else 0
        val scratchSrcPixels = if (buildDetailMaps) IntArray(detailPixelCount) else null
        val scratchLuma = if (buildDetailMaps) FloatArray(detailPixelCount) else null
        val scratchOutPixels = if (buildDetailMaps) IntArray(detailPixelCount) else null
        val reusableDetailBmp = if (buildDetailMaps) {
            Bitmap.createBitmap(detailSize, detailSize, Bitmap.Config.ARGB_8888)
        } else {
            null
        }

        var totalBytes = 64L
        try {
            TextureType.entries.forEach { type ->
                val albedoBmp = generateAlbedoBitmap(type, albedoSize)
                try {
                    albedoTextures[type] = uploadBitmapTexture(albedoBmp)
                    totalBytes += estimateMipmappedRgbaBytes(albedoSize)

                    if (buildDetailMaps && needsDetailedMaps(type) &&
                        scratchSrcPixels != null && scratchLuma != null &&
                        scratchOutPixels != null && reusableDetailBmp != null
                    ) {
                        val scaled = if (albedoBmp.width == detailSize) {
                            albedoBmp
                        } else {
                            Bitmap.createScaledBitmap(albedoBmp, detailSize, detailSize, true)
                        }
                        scaled.getPixels(scratchSrcPixels, 0, detailSize, 0, 0, detailSize, detailSize)
                        if (scaled !== albedoBmp) scaled.recycle()

                        computeLumaInto(scratchSrcPixels, scratchLuma)

                        fillNormalPixels(scratchLuma, scratchOutPixels, detailSize, normalStrengthFor(type))
                        reusableDetailBmp.setPixels(scratchOutPixels, 0, detailSize, 0, 0, detailSize, detailSize)
                        normalTextures[type] = uploadBitmapTexture(reusableDetailBmp)
                        totalBytes += estimateMipmappedRgbaBytes(detailSize)

                        fillPackedPbrPixels(type, scratchLuma, scratchOutPixels)
                        reusableDetailBmp.setPixels(scratchOutPixels, 0, detailSize, 0, 0, detailSize, detailSize)
                        pbrTextures[type] = uploadBitmapTexture(reusableDetailBmp)
                        totalBytes += estimateMipmappedRgbaBytes(detailSize)
                    } else {
                        normalTextures[type] = defaultFlatNormalTex
                        pbrTextures[type] = uploadSolidPbrForType(type)
                    }
                } finally {
                    albedoBmp.recycle()
                }
            }
        } finally {
            reusableDetailBmp?.recycle()
        }
        estimatedTextureBytes = totalBytes
    }

    fun getMesh(type: MeshType): GpuMesh = meshes[type] ?: meshes.getValue(MeshType.BOX)
    fun getTexture(type: TextureType): Int = albedoTextures[type] ?: albedoTextures.getValue(TextureType.SOLID_WHITE)
    fun getNormalTexture(type: TextureType): Int = normalTextures[type] ?: defaultFlatNormalTex
    fun getPbrTexture(type: TextureType): Int = pbrTextures[type] ?: defaultPbrTex

    fun release() {
        meshes.values.forEach { it.delete() }
        meshes.clear()
        skyMesh?.delete()
        skyMesh = null
        blitQuad?.delete()
        blitQuad = null
        waterMesh?.delete()
        waterMesh = null
        deleteTextureSet()
    }

    private fun deleteTextureSet() {
        val uniqueIds = LinkedHashSet<Int>()
        uniqueIds.addAll(albedoTextures.values)
        uniqueIds.addAll(normalTextures.values)
        uniqueIds.addAll(pbrTextures.values)
        if (defaultFlatNormalTex != 0) uniqueIds.add(defaultFlatNormalTex)
        if (defaultPbrTex != 0) uniqueIds.add(defaultPbrTex)
        uniqueIds.remove(0)
        if (uniqueIds.isNotEmpty()) {
            val ids = uniqueIds.toIntArray()
            GLES30.glDeleteTextures(ids.size, ids, 0)
        }
        albedoTextures.clear()
        normalTextures.clear()
        pbrTextures.clear()
        defaultFlatNormalTex = 0
        defaultPbrTex = 0
        estimatedTextureBytes = 0L
    }

    private fun needsDetailedMaps(type: TextureType): Boolean =
        type != TextureType.SOLID_WHITE && type != TextureType.ROAD_MARKING && type != TextureType.WATER

    private fun normalStrengthFor(type: TextureType): Float = when (type) {
        TextureType.ASPHALT, TextureType.PARKING_LOT -> 1.85f
        TextureType.SIDEWALK, TextureType.CONCRETE_CIVIC -> 1.55f
        TextureType.BRICK_RESIDENTIAL, TextureType.ROOF_TILE -> 2.4f
        TextureType.GLASS_COMMERCIAL -> 1.3f
        TextureType.METAL_INDUSTRIAL, TextureType.CONTAINER -> 2.3f
        TextureType.BARK, TextureType.ROCK -> 2.8f
        TextureType.GRASS, TextureType.FOLIAGE -> 1.6f
        TextureType.SAND, TextureType.DIRT_ROAD -> 1.7f
        else -> 1.4f
    }

    private fun materialDefaults(type: TextureType): Triple<Float, Float, Float> = when (type) {
        // Triple(baseRoughness, baseMetallic, baseAo)
        TextureType.ASPHALT -> Triple(0.68f, 0.04f, 0.92f)
        TextureType.PARKING_LOT -> Triple(0.74f, 0.03f, 0.90f)
        TextureType.SIDEWALK -> Triple(0.82f, 0.02f, 0.94f)
        TextureType.GRASS -> Triple(0.90f, 0.0f, 0.88f)
        TextureType.BRICK_RESIDENTIAL -> Triple(0.78f, 0.04f, 0.92f)
        TextureType.GLASS_COMMERCIAL -> Triple(0.16f, 0.22f, 0.98f)
        TextureType.STUCCO_SHOP -> Triple(0.76f, 0.04f, 0.95f)
        TextureType.WATER -> Triple(0.12f, 0.0f, 1.0f)
        TextureType.WOOD_BENCH -> Triple(0.72f, 0.0f, 0.90f)
        TextureType.BARK -> Triple(0.92f, 0.0f, 0.85f)
        TextureType.FOLIAGE -> Triple(0.84f, 0.0f, 0.86f)
        TextureType.SAND -> Triple(0.88f, 0.0f, 0.95f)
        TextureType.ROCK -> Triple(0.86f, 0.04f, 0.86f)
        TextureType.DIRT_ROAD -> Triple(0.92f, 0.0f, 0.90f)
        TextureType.METAL_INDUSTRIAL -> Triple(0.36f, 0.72f, 0.92f)
        TextureType.CONCRETE_CIVIC -> Triple(0.76f, 0.03f, 0.94f)
        TextureType.ROOF_TILE -> Triple(0.74f, 0.04f, 0.90f)
        TextureType.CONTAINER -> Triple(0.46f, 0.58f, 0.90f)
        TextureType.ROAD_MARKING -> Triple(0.64f, 0.02f, 0.98f)
        TextureType.SOLID_WHITE -> Triple(0.65f, 0.05f, 0.98f)
    }

    private fun uploadSolidPbrForType(type: TextureType): Int {
        val (r, m, ao) = materialDefaults(type)
        return uploadSolidTexture(
            (r * 255f).toInt().coerceIn(0, 255),
            (m * 255f).toInt().coerceIn(0, 255),
            (ao * 255f).toInt().coerceIn(0, 255)
        )
    }

    private fun generateAlbedoBitmap(type: TextureType, size: Int): Bitmap {
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val rng = Random(type.ordinal * 9187 + 42)
        val s = size / 256f

        when (type) {
            TextureType.ASPHALT -> {
                canvas.drawColor(Color.rgb(44, 46, 52))
                // Subtle longitudinal tire wear bands
                paint.color = Color.argb(38, 30, 32, 37)
                canvas.drawRect(38f * s, 0f, 88f * s, size.toFloat(), paint)
                canvas.drawRect(168f * s, 0f, 218f * s, size.toFloat(), paint)
                // Fine mineral aggregate speckle
                for (i in 0 until (2600 * s).toInt()) {
                    val v = rng.nextInt(30, 74)
                    paint.color = Color.rgb(v, v, (v + 3).coerceAtMost(255))
                    val x = rng.nextFloat() * size
                    val y = rng.nextFloat() * size
                    canvas.drawRect(x, y, x + 2.2f * s, y + 2.2f * s, paint)
                }
                // Micro surface tar cracks for realism
                paint.color = Color.argb(110, 24, 25, 29)
                paint.strokeWidth = 1.4f * s
                for (c in 0 until 6) {
                    var cx = rng.nextFloat() * size
                    var cy = rng.nextFloat() * size
                    for (seg in 0 until 5) {
                        val nx = cx + rng.nextFloat() * 24f * s - 12f * s
                        val ny = cy + rng.nextFloat() * 28f * s
                        canvas.drawLine(cx, cy, nx, ny, paint)
                        cx = nx
                        cy = ny
                    }
                }
            }
            TextureType.PARKING_LOT -> {
                canvas.drawColor(Color.rgb(54, 57, 63))
                for (i in 0 until (2000 * s).toInt()) {
                    val v = rng.nextInt(40, 78)
                    paint.color = Color.rgb(v, v, v + 4)
                    val x = rng.nextFloat() * size
                    val y = rng.nextFloat() * size
                    canvas.drawRect(x, y, x + 2.2f * s, y + 2.2f * s, paint)
                }
                // Subtle oil stain & expansion joint
                paint.color = Color.argb(46, 26, 28, 32)
                canvas.drawCircle(128f * s, 128f * s, 26f * s, paint)
                paint.color = Color.argb(95, 34, 36, 40)
                canvas.drawRect(0f, 126f * s, size.toFloat(), 129f * s, paint)
            }
            TextureType.SIDEWALK -> {
                canvas.drawColor(Color.rgb(178, 174, 166))
                // Pavement slab tone variation
                for (gx in 0 until 4) {
                    for (gy in 0 until 4) {
                        val delta = rng.nextInt(-8, 9)
                        paint.color = Color.rgb(176 + delta, 172 + delta, 164 + delta)
                        canvas.drawRect(gx * 64f * s, gy * 64f * s, (gx + 1) * 64f * s, (gy + 1) * 64f * s, paint)
                    }
                }
                // Recessed concrete joints + curb edge highlight
                paint.color = Color.rgb(122, 118, 112)
                paint.strokeWidth = 2.6f * s
                for (g in 0..4) {
                    val pos = g * 64f * s
                    canvas.drawLine(pos, 0f, pos, size.toFloat(), paint)
                    canvas.drawLine(0f, pos, size.toFloat(), pos, paint)
                }
                for (i in 0 until (1600 * s).toInt()) {
                    val v = rng.nextInt(152, 196)
                    paint.color = Color.rgb(v, v - 2, v - 6)
                    val x = rng.nextFloat() * size
                    val y = rng.nextFloat() * size
                    canvas.drawRect(x, y, x + 2f * s, y + 2f * s, paint)
                }
            }
            TextureType.GRASS -> {
                canvas.drawColor(Color.rgb(68, 120, 60))
                for (i in 0 until (3200 * s).toInt()) {
                    val g = rng.nextInt(96, 162)
                    val r = rng.nextInt(48, 92)
                    val b = rng.nextInt(40, 74)
                    paint.color = Color.rgb(r, g, b)
                    val x = rng.nextFloat() * size
                    val y = rng.nextFloat() * size
                    canvas.drawRect(x, y, x + 2.2f * s, y + 5.2f * s, paint)
                }
                // Clover & soil micro patches
                for (i in 0 until 42) {
                    paint.color = Color.argb(42, rng.nextInt(54, 88), rng.nextInt(82, 118), rng.nextInt(38, 62))
                    canvas.drawCircle(rng.nextFloat() * size, rng.nextFloat() * size, (6f + rng.nextFloat() * 14f) * s, paint)
                }
            }
            TextureType.BRICK_RESIDENTIAL -> {
                canvas.drawColor(Color.rgb(196, 174, 156))
                // Running-bond masonry brick courses with subtle shade variation
                val rowH = 16f * s
                val brickW = 32f * s
                for (row in 0 until 16) {
                    val offset = if (row % 2 == 0) 0f else brickW * 0.5f
                    for (col in -1 until 9) {
                        val dv = rng.nextInt(-14, 14)
                        paint.color = Color.rgb((194 + dv).coerceIn(135, 226), (170 + dv).coerceIn(115, 206), (152 + dv).coerceIn(100, 190))
                        val bx = col * brickW + offset
                        val by = row * rowH
                        canvas.drawRect(bx + 1.5f * s, by + 1.5f * s, bx + brickW - 1.5f * s, by + rowH - 1.5f * s, paint)
                    }
                }
                // Recessed architectural windows with concrete sills & warm/reflected glazing
                for (row in 0 until 2) {
                    for (col in 0 until 2) {
                        val wx = (24f + col * 128f) * s
                        val wy = (22f + row * 128f) * s
                        paint.color = Color.rgb(62, 58, 56)
                        canvas.drawRect(wx - 5f * s, wy - 5f * s, wx + 79f * s, wy + 83f * s, paint)
                        val warm = (row + col) % 2 == 0
                        paint.color = if (warm) Color.rgb(244, 202, 132) else Color.rgb(74, 102, 128)
                        canvas.drawRect(wx, wy, wx + 74f * s, wy + 78f * s, paint)
                        // Interior curtain hint & glass reflection streak
                        paint.color = Color.argb(65, 255, 240, 214)
                        canvas.drawRect(wx + 4f * s, wy + 4f * s, wx + 70f * s, wy + 22f * s, paint)
                        // Window mullions & stone sill
                        paint.color = Color.rgb(54, 52, 50)
                        canvas.drawRect(wx + 35f * s, wy, wx + 39f * s, wy + 78f * s, paint)
                        canvas.drawRect(wx, wy + 38f * s, wx + 74f * s, wy + 42f * s, paint)
                        paint.color = Color.rgb(212, 206, 196)
                        canvas.drawRect(wx - 8f * s, wy + 78f * s, wx + 82f * s, wy + 87f * s, paint)
                    }
                }
            }
            TextureType.GLASS_COMMERCIAL -> {
                // Architectural curtain-wall mullions + reflective insulated glazing + warm offices
                canvas.drawColor(Color.rgb(34, 44, 56))
                for (row in 0 until 4) {
                    for (col in 0 until 4) {
                        val x = (col * 64f + 4f) * s
                        val y = (row * 64f + 4f) * s
                        val lit = rng.nextFloat() > 0.64f
                        paint.color = when {
                            lit -> Color.rgb(240, 206, 148)
                            (row + col) % 3 == 0 -> Color.rgb(88, 132, 168)
                            else -> Color.rgb(54, 90, 122)
                        }
                        canvas.drawRect(x, y, x + 56f * s, y + 52f * s, paint)
                        // Blinds/ceiling strip & sunset reflection glint
                        paint.color = Color.argb(60, 255, 224, 186)
                        canvas.drawRect(x, y, x + 56f * s, y + 14f * s, paint)
                        paint.color = Color.argb(45, 28, 38, 48)
                        canvas.drawRect(x, y + 36f * s, x + 56f * s, y + 52f * s, paint)
                    }
                    // Spandrel aluminum floor beam
                    paint.color = Color.rgb(66, 78, 92)
                    canvas.drawRect(0f, (row * 64f + 58f) * s, size.toFloat(), (row * 64f + 64f) * s, paint)
                }
            }
            TextureType.STUCCO_SHOP -> {
                canvas.drawColor(Color.rgb(226, 220, 208))
                for (i in 0 until (900 * s).toInt()) {
                    val v = rng.nextInt(212, 238)
                    paint.color = Color.rgb(v, v - 5, v - 14)
                    val x = rng.nextFloat() * size
                    val y = rng.nextFloat() * size
                    canvas.drawRect(x, y, x + 3f * s, y + 3f * s, paint)
                }
                // Upper apartment/office windows
                for (col in 0 until 2) {
                    val wx = (24f + col * 124f) * s
                    paint.color = Color.rgb(56, 60, 68)
                    canvas.drawRect(wx, 20f * s, wx + 82f * s, 88f * s, paint)
                    paint.color = Color.rgb(112, 148, 174)
                    canvas.drawRect(wx + 5f * s, 25f * s, wx + 77f * s, 83f * s, paint)
                }
                // Storefront transom + display glass + warm interior display
                paint.color = Color.rgb(42, 46, 52)
                canvas.drawRect(14f * s, 126f * s, 242f * s, 248f * s, paint)
                paint.color = Color.rgb(246, 212, 152)
                canvas.drawRect(22f * s, 134f * s, 234f * s, 240f * s, paint)
                paint.color = Color.rgb(42, 46, 52)
                canvas.drawRect(126f * s, 134f * s, 132f * s, 240f * s, paint)
                paint.color = Color.argb(68, 120, 170, 205)
                canvas.drawRect(22f * s, 134f * s, 234f * s, 166f * s, paint)
            }
            TextureType.WATER -> {
                canvas.drawColor(Color.rgb(52, 168, 204))
                paint.color = Color.rgb(122, 222, 244)
                for (i in 0 until 120) {
                    val x = rng.nextFloat() * size
                    val y = rng.nextFloat() * size
                    canvas.drawRect(x, y, x + (rng.nextFloat() * 24f + 6f) * s, y + 3f * s, paint)
                }
            }
            TextureType.WOOD_BENCH -> {
                canvas.drawColor(Color.rgb(154, 102, 62))
                for (y in 0 until size step (18 * s).toInt().coerceAtLeast(4)) {
                    paint.color = Color.rgb(112, 70, 40)
                    canvas.drawRect(0f, y.toFloat(), size.toFloat(), y + 3f * s, paint)
                    paint.color = Color.rgb(168, 116, 74)
                    canvas.drawRect(0f, y + 4f * s, size.toFloat(), y + 7f * s, paint)
                }
            }
            TextureType.BARK -> {
                canvas.drawColor(Color.rgb(98, 70, 48))
                for (i in 0 until (260 * s).toInt()) {
                    paint.color = Color.rgb(rng.nextInt(64, 122), rng.nextInt(44, 84), rng.nextInt(30, 58))
                    val x = rng.nextFloat() * size
                    canvas.drawRect(x, 0f, x + (3f + rng.nextFloat() * 4f) * s, size.toFloat(), paint)
                }
            }
            TextureType.FOLIAGE -> {
                canvas.drawColor(Color.rgb(50, 114, 52))
                for (i in 0 until (1200 * s).toInt()) {
                    paint.color = Color.rgb(rng.nextInt(32, 92), rng.nextInt(88, 172), rng.nextInt(32, 76))
                    val x = rng.nextFloat() * size
                    val y = rng.nextFloat() * size
                    canvas.drawCircle(x, y, (rng.nextFloat() * 6.5f + 2f) * s, paint)
                }
            }
            TextureType.SAND -> {
                canvas.drawColor(Color.rgb(226, 206, 164))
                for (i in 0 until (2800 * s).toInt()) {
                    val v = rng.nextInt(-18, 18)
                    paint.color = Color.rgb((224 + v).coerceIn(180, 250), (202 + v).coerceIn(160, 236), (160 + v).coerceIn(120, 205))
                    val x = rng.nextFloat() * size
                    val y = rng.nextFloat() * size
                    canvas.drawRect(x, y, x + 2.5f * s, y + 2f * s, paint)
                }
                paint.color = Color.argb(46, 184, 158, 116)
                for (y in 8 until size step (22 * s).toInt().coerceAtLeast(6)) {
                    canvas.drawRect(0f, y.toFloat(), size.toFloat(), y + 4f * s, paint)
                }
            }
            TextureType.ROCK -> {
                canvas.drawColor(Color.rgb(122, 120, 118))
                for (i in 0 until (1800 * s).toInt()) {
                    val v = rng.nextInt(78, 168)
                    paint.color = Color.rgb(v, v - 2, v - 5)
                    val x = rng.nextFloat() * size
                    val y = rng.nextFloat() * size
                    canvas.drawCircle(x, y, (rng.nextFloat() * 6f + 1.5f) * s, paint)
                }
                // Sedimentary rock strata veins
                paint.color = Color.argb(62, 74, 72, 70)
                for (y in 20 until size step (48 * s).toInt().coerceAtLeast(10)) {
                    canvas.drawRect(0f, y.toFloat(), size.toFloat(), y + 4f * s, paint)
                }
            }
            TextureType.DIRT_ROAD -> {
                canvas.drawColor(Color.rgb(152, 122, 88))
                for (i in 0 until (2400 * s).toInt()) {
                    val v = rng.nextInt(-24, 24)
                    paint.color = Color.rgb((150 + v).coerceIn(96, 192), (120 + v).coerceIn(76, 162), (86 + v).coerceIn(56, 126))
                    val x = rng.nextFloat() * size
                    val y = rng.nextFloat() * size
                    canvas.drawRect(x, y, x + 3f * s, y + 3f * s, paint)
                }
            }
            TextureType.METAL_INDUSTRIAL -> {
                canvas.drawColor(Color.rgb(148, 154, 162))
                val step = (16f * s).toInt().coerceAtLeast(4)
                for (x in 0 until size step step) {
                    paint.color = Color.rgb(116, 122, 132)
                    canvas.drawRect(x.toFloat(), 0f, x + 6f * s, size.toFloat(), paint)
                    paint.color = Color.rgb(178, 184, 192)
                    canvas.drawRect(x + 6f * s, 0f, x + 10f * s, size.toFloat(), paint)
                }
                paint.color = Color.rgb(88, 94, 102)
                canvas.drawRect(0f, 125f * s, size.toFloat(), 130f * s, paint)
            }
            TextureType.CONCRETE_CIVIC -> {
                canvas.drawColor(Color.rgb(214, 211, 204))
                paint.color = Color.rgb(178, 175, 168)
                paint.strokeWidth = 3f * s
                for (y in 0..4) canvas.drawLine(0f, y * 64f * s, size.toFloat(), y * 64f * s, paint)
                for (x in 0..2) canvas.drawLine(x * 128f * s, 0f, x * 128f * s, size.toFloat(), paint)
                // Formwork tie-holes
                paint.color = Color.rgb(146, 144, 138)
                for (y in 0 until 4) {
                    for (x in 0 until 2) {
                        canvas.drawCircle((x * 128f + 32f) * s, (y * 64f + 32f) * s, 2.5f * s, paint)
                        canvas.drawCircle((x * 128f + 96f) * s, (y * 64f + 32f) * s, 2.5f * s, paint)
                    }
                }
                for (i in 0 until (900 * s).toInt()) {
                    val v = rng.nextInt(196, 228)
                    paint.color = Color.rgb(v, v, v - 3)
                    val x = rng.nextFloat() * size
                    val y = rng.nextFloat() * size
                    canvas.drawRect(x, y, x + 2.5f * s, y + 2.5f * s, paint)
                }
            }
            TextureType.ROOF_TILE -> {
                canvas.drawColor(Color.rgb(168, 90, 66))
                val stepY = (24f * s).toInt().coerceAtLeast(6)
                for (y in 0 until size step stepY) {
                    paint.color = Color.rgb(126, 62, 44)
                    canvas.drawRect(0f, y.toFloat(), size.toFloat(), y + 5f * s, paint)
                    paint.color = Color.rgb(194, 114, 86)
                    canvas.drawRect(0f, y + 6f * s, size.toFloat(), y + 11f * s, paint)
                }
                paint.color = Color.rgb(114, 56, 40)
                val stepX = (32f * s).toInt().coerceAtLeast(8)
                for (x in 0 until size step stepX) {
                    canvas.drawRect(x.toFloat(), 0f, x + 3f * s, size.toFloat(), paint)
                }
            }
            TextureType.CONTAINER -> {
                canvas.drawColor(Color.rgb(218, 218, 220))
                val step = (16f * s).toInt().coerceAtLeast(4)
                for (x in 0 until size step step) {
                    paint.color = Color.rgb(162, 164, 170)
                    canvas.drawRect(x.toFloat(), 14f * s, x + 7f * s, size - 14f * s, paint)
                    paint.color = Color.rgb(244, 244, 248)
                    canvas.drawRect(x + 7f * s, 14f * s, x + 10f * s, size - 14f * s, paint)
                }
                paint.color = Color.rgb(138, 140, 146)
                canvas.drawRect(0f, 0f, size.toFloat(), 14f * s, paint)
                canvas.drawRect(0f, size - 14f * s, size.toFloat(), size.toFloat(), paint)
            }
            TextureType.SOLID_WHITE, TextureType.ROAD_MARKING -> {
                canvas.drawColor(Color.WHITE)
            }
        }
        return bmp
    }

    private fun computeLumaInto(srcPixels: IntArray, lumaOut: FloatArray) {
        for (i in srcPixels.indices) {
            val c = srcPixels[i]
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val b = c and 0xFF
            lumaOut[i] = (0.299f * r + 0.587f * g + 0.114f * b) / 255f
        }
    }

    /**
     * Derives a seamless tileable tangent-space normal map via Sobel height gradient
     * directly into a reusable [outPixels] scratch array (zero per-texture allocation).
     */
    private fun fillNormalPixels(
        luma: FloatArray,
        outPixels: IntArray,
        outSize: Int,
        strength: Float
    ) {
        val mask = outSize - 1
        for (y in 0 until outSize) {
            val ym = (y - 1) and mask
            val yp = (y + 1) and mask
            val row = y * outSize
            val rowM = ym * outSize
            val rowP = yp * outSize
            for (x in 0 until outSize) {
                val xm = (x - 1) and mask
                val xp = (x + 1) and mask
                val tl = luma[rowM + xm]; val t = luma[rowM + x]; val tr = luma[rowM + xp]
                val l = luma[row + xm]; val r = luma[row + xp]
                val bl = luma[rowP + xm]; val b = luma[rowP + x]; val br = luma[rowP + xp]

                val dx = (tr + 2f * r + br - (tl + 2f * l + bl)) * strength
                val dy = (bl + 2f * b + br - (tl + 2f * t + tr)) * strength
                val nx = -dx
                val ny = -dy
                val nz = 1f
                val invLen = 1f / sqrt(nx * nx + ny * ny + nz * nz)

                val cr = ((nx * invLen * 0.5f + 0.5f) * 255f).toInt().coerceIn(0, 255)
                val cg = ((ny * invLen * 0.5f + 0.5f) * 255f).toInt().coerceIn(0, 255)
                val cb = ((nz * invLen * 0.5f + 0.5f) * 255f).toInt().coerceIn(128, 255)
                outPixels[row + x] = (0xFF shl 24) or (cr shl 16) or (cg shl 8) or cb
            }
        }
    }

    /**
     * Generates a packed PBR surface texture: R = Roughness, G = Metallic, B = Ambient Occlusion
     * directly into a reusable [outPixels] scratch array using precomputed [luma].
     */
    private fun fillPackedPbrPixels(
        type: TextureType,
        luma: FloatArray,
        outPixels: IntArray
    ) {
        val (baseRough, baseMetal, baseAo) = materialDefaults(type)
        val isGlass = type == TextureType.GLASS_COMMERCIAL
        for (i in luma.indices) {
            val lum = luma[i]
            val rough: Float
            val metal: Float
            val ao: Float
            if (isGlass) {
                val isFrame = lum < 0.24f
                rough = if (isFrame) 0.42f else 0.14f
                metal = if (isFrame) 0.65f else 0.18f
                ao = if (isFrame) 0.82f else 1.0f
            } else {
                val microDelta = (0.5f - lum) * 0.22f
                rough = (baseRough + microDelta).coerceIn(0.10f, 0.96f)
                metal = baseMetal
                ao = (baseAo - abs(0.5f - lum) * 0.18f + (lum - 0.5f) * 0.12f).coerceIn(0.55f, 1.0f)
            }

            val cr = (rough * 255f).toInt().coerceIn(0, 255)
            val cg = (metal * 255f).toInt().coerceIn(0, 255)
            val cb = (ao * 255f).toInt().coerceIn(0, 255)
            outPixels[i] = (0xFF shl 24) or (cr shl 16) or (cg shl 8) or cb
        }
    }

    private fun uploadSolidTexture(r: Int, g: Int, b: Int): Int {
        val bmp = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(Color.rgb(r, g, b))
        val id = uploadBitmapTexture(bmp)
        bmp.recycle()
        return id
    }

    private fun uploadBitmapTexture(bmp: Bitmap): Int {
        val texId = IntArray(1)
        GLES30.glGenTextures(1, texId, 0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texId[0])
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_REPEAT)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_REPEAT)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR_MIPMAP_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, bmp, 0)
        GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
        return texId[0]
    }

    companion object {
        fun textureSizeForQuality(quality: QualityTier): Int = when (quality) {
            QualityTier.LOW -> 128
            QualityTier.MEDIUM -> 256
            QualityTier.HIGH, QualityTier.ULTRA -> 512
        }

        fun detailMapSizeForQuality(quality: QualityTier): Int = when (quality) {
            QualityTier.LOW -> 0
            QualityTier.MEDIUM -> 128
            QualityTier.HIGH, QualityTier.ULTRA -> 256
        }

        fun estimateMipmappedRgbaBytes(sizePx: Int): Long =
            if (sizePx <= 0) 0L else (sizePx.toLong() * sizePx.toLong() * 4L * 4L) / 3L

        fun estimateTotalTextureBudgetBytes(quality: QualityTier): Long {
            val albedoSize = textureSizeForQuality(quality)
            val detailSize = detailMapSizeForQuality(quality)
            val count = TextureType.entries.size
            val detailCount = if (quality.level >= QualityTier.MEDIUM.level) count - 3 else 0
            return count * estimateMipmappedRgbaBytes(albedoSize) +
                detailCount * 2L * estimateMipmappedRgbaBytes(detailSize)
        }
    }
}
