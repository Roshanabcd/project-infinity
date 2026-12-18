package com.example.game.world

import com.example.game.audio.FootstepSurface
import com.example.game.math.AABB
import com.example.game.math.Vec3
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Shared architectural & environmental builder utilities used by all 8 district builders
 * to produce varied, grounded, collider-aligned 3D geometry and unified minimap footprints.
 */
class WorldBuildContext(
    val terrain: TerrainSystem,
    val roadNetwork: RoadNetworkGraph
) {
    val renderObjects = mutableListOf<WorldRenderObject>()
    val solidColliders = mutableListOf<AABB>()
    val walkableSurfaces = mutableListOf<AABB>()
    val walkableSurfaceMaterials = HashMap<String, FootstepSurface>()
    val indoorFloorZones = mutableListOf<AABB>()
    val minimapRects = mutableListOf<MinimapRect>()
    val landmarks = mutableListOf<WorldLandmark>()

    fun addBox(
        id: String,
        texture: TextureType,
        minX: Float, minY: Float, minZ: Float,
        maxX: Float, maxY: Float, maxZ: Float,
        r: Float = 1f, g: Float = 1f, b: Float = 1f,
        uvScaleX: Float = 1f, uvScaleY: Float = 1f,
        emissive: Float = 0f,
        shininess: Float = 16f,
        specular: Float = 0.15f,
        solid: Boolean = false,
        walkable: Boolean = false,
        castShadow: Boolean = true,
        minLodLevel: Int = 0,
        rotationYDeg: Float = 0f,
        animBehavior: AnimBehavior = AnimBehavior.STATIC,
        maxVisibleDist: Float = 320f
    ) {
        val sx = (maxX - minX).coerceAtLeast(0.01f)
        val sy = (maxY - minY).coerceAtLeast(0.01f)
        val sz = (maxZ - minZ).coerceAtLeast(0.01f)
        val cx = (minX + maxX) * 0.5f
        val cy = (minY + maxY) * 0.5f
        val cz = (minZ + maxZ) * 0.5f
        renderObjects.add(
            WorldRenderObject(
                id = id,
                meshType = MeshType.BOX,
                textureType = texture,
                center = Vec3(cx, cy, cz),
                scale = Vec3(sx, sy, sz),
                rotationYDeg = rotationYDeg,
                colorR = r, colorG = g, colorB = b,
                uvScaleX = uvScaleX, uvScaleY = uvScaleY,
                emissive = emissive,
                shininess = shininess,
                specularStrength = specular,
                castShadow = castShadow,
                minLodLevel = minLodLevel,
                animBehavior = animBehavior,
                maxVisibleDist = maxVisibleDist
            )
        )
        if (solid) solidColliders.add(AABB(minX, minY, minZ, maxX, maxY, maxZ, id))
        if (walkable) {
            walkableSurfaces.add(AABB(minX, minY, minZ, maxX, maxY, maxZ, id))
            walkableSurfaceMaterials[id] = mapTextureToFootstepSurface(texture)
        }
        // Covered architectural awnings, entrance canopies, and shelter roofs define sheltered indoor/vestibule floor acoustics
        if (!solid && minY in 2.1f..4.8f && (
                id.endsWith("_awning") || id.endsWith("_canopy") || id.endsWith("_roof")
            )
        ) {
            indoorFloorZones.add(AABB(minX, 0f, minZ, maxX, minY, maxZ, "${id}_floor"))
        }
    }

    private fun mapTextureToFootstepSurface(texture: TextureType): FootstepSurface = when (texture) {
        TextureType.WOOD_BENCH -> FootstepSurface.INDOOR_FLOOR
        TextureType.GRASS -> FootstepSurface.GRASS
        TextureType.SAND -> FootstepSurface.SAND
        TextureType.PARKING_LOT, TextureType.ASPHALT, TextureType.ROAD_MARKING -> FootstepSurface.ASPHALT
        TextureType.SIDEWALK, TextureType.CONCRETE_CIVIC, TextureType.ROCK -> FootstepSurface.CONCRETE
        else -> FootstepSurface.CONCRETE
    }

    fun addMesh(
        id: String,
        meshType: MeshType,
        texture: TextureType,
        center: Vec3,
        scale: Vec3,
        rotationYDeg: Float = 0f,
        r: Float = 1f, g: Float = 1f, b: Float = 1f,
        uvScaleX: Float = 1f, uvScaleY: Float = 1f,
        emissive: Float = 0f,
        shininess: Float = 16f,
        specular: Float = 0.15f,
        solid: Boolean = false,
        castShadow: Boolean = true,
        minLodLevel: Int = 0,
        animBehavior: AnimBehavior = AnimBehavior.STATIC,
        maxVisibleDist: Float = 300f
    ) {
        val obj = WorldRenderObject(
            id = id,
            meshType = meshType,
            textureType = texture,
            center = center,
            scale = scale,
            rotationYDeg = rotationYDeg,
            colorR = r, colorG = g, colorB = b,
            uvScaleX = uvScaleX, uvScaleY = uvScaleY,
            emissive = emissive,
            shininess = shininess,
            specularStrength = specular,
            castShadow = castShadow,
            minLodLevel = minLodLevel,
            animBehavior = animBehavior,
            maxVisibleDist = maxVisibleDist
        )
        renderObjects.add(obj)
        if (solid) {
            solidColliders.add(obj.bounds)
        }
    }

    fun addLandmark(id: String, name: String, type: LandmarkType, district: DistrictId, x: Float, z: Float) {
        val y = terrain.sampleBaseTerrainHeight(x, z)
        landmarks.add(WorldLandmark(id, name, type, district, Vec3(x, y, z)))
    }

    /**
     * Multi-part Broadleaf Tree (tapered trunk + angled limbs + 3 layered organic SPHERE_CANOPY clusters).
     * Solid collision strictly on trunk only so players and vehicles never snag on overhead foliage.
     */
    fun addBroadleafTree(id: String, x: Float, groundY: Float, z: Float, scale: Float = 1.0f, minLod: Int = 0) {
        val trunkH = 2.9f * scale
        val trunkR = 0.28f * scale
        addMesh(
            id = "${id}_trunk",
            meshType = MeshType.CYLINDER,
            texture = TextureType.BARK,
            center = Vec3(x, groundY + trunkH * 0.5f, z),
            scale = Vec3(trunkR * 2f, trunkH, trunkR * 2f),
            r = 0.56f, g = 0.40f, b = 0.28f,
            castShadow = true,
            minLodLevel = minLod,
            maxVisibleDist = 240f
        )
        solidColliders.add(
            AABB(x - trunkR, groundY, z - trunkR, x + trunkR, groundY + trunkH, z + trunkR, "${id}_trunk")
        )
        // Secondary upper wood limbs (LOD 1+)
        addBox(
            id = "${id}_limb_a",
            texture = TextureType.BARK,
            minX = x - 0.12f * scale, minY = groundY + trunkH * 0.72f, minZ = z - 0.12f * scale,
            maxX = x + 0.85f * scale, maxY = groundY + trunkH * 0.96f, maxZ = z + 0.35f * scale,
            r = 0.52f, g = 0.36f, b = 0.24f,
            rotationYDeg = 28f, castShadow = false, minLodLevel = max(minLod, 1), maxVisibleDist = 150f
        )
        // Main rounded crown
        val crownR = 3.2f * scale
        addMesh(
            id = "${id}_crown_main",
            meshType = MeshType.SPHERE_CANOPY,
            texture = TextureType.FOLIAGE,
            center = Vec3(x, groundY + trunkH + crownR * 0.36f, z),
            scale = Vec3(crownR, crownR * 0.84f, crownR),
            r = 0.28f, g = 0.60f, b = 0.28f,
            minLodLevel = minLod,
            animBehavior = AnimBehavior.FOLIAGE_SWAY,
            maxVisibleDist = 250f
        )
        // Secondary sunlit upper cluster
        addMesh(
            id = "${id}_crown_sub",
            meshType = MeshType.SPHERE_CANOPY,
            texture = TextureType.FOLIAGE,
            center = Vec3(x + 0.78f * scale, groundY + trunkH + crownR * 0.58f, z - 0.52f * scale),
            scale = Vec3(crownR * 0.74f, crownR * 0.66f, crownR * 0.74f),
            r = 0.38f, g = 0.72f, b = 0.33f,
            castShadow = false,
            minLodLevel = max(minLod, 1),
            animBehavior = AnimBehavior.FOLIAGE_SWAY,
            maxVisibleDist = 195f
        )
        // Third asymmetric side lobe for lush organic silhouette on High/Ultra
        addMesh(
            id = "${id}_crown_lobe",
            meshType = MeshType.SPHERE_CANOPY,
            texture = TextureType.FOLIAGE,
            center = Vec3(x - 0.82f * scale, groundY + trunkH + crownR * 0.22f, z + 0.62f * scale),
            scale = Vec3(crownR * 0.64f, crownR * 0.58f, crownR * 0.64f),
            r = 0.24f, g = 0.54f, b = 0.26f,
            castShadow = false,
            minLodLevel = max(minLod, 2),
            animBehavior = AnimBehavior.FOLIAGE_SWAY,
            maxVisibleDist = 155f
        )
    }

    /**
     * Multi-tier Evergreen Pine Tree (trunk + 3 overlapping bough tiers, trunk-only solid collider).
     */
    fun addPineTree(id: String, x: Float, groundY: Float, z: Float, scale: Float = 1.0f, minLod: Int = 0) {
        val trunkH = 2.4f * scale
        val trunkR = 0.27f * scale
        addMesh(
            id = "${id}_trunk",
            meshType = MeshType.CYLINDER,
            texture = TextureType.BARK,
            center = Vec3(x, groundY + trunkH * 0.5f, z),
            scale = Vec3(trunkR * 2f, trunkH, trunkR * 2f),
            r = 0.46f, g = 0.32f, b = 0.22f,
            minLodLevel = minLod,
            maxVisibleDist = 260f
        )
        solidColliders.add(
            AABB(x - trunkR, groundY, z - trunkR, x + trunkR, groundY + trunkH, z + trunkR, "${id}_trunk")
        )
        val c1W = 3.3f * scale
        val c1H = 2.8f * scale
        addMesh(
            id = "${id}_tier1",
            meshType = MeshType.CONE,
            texture = TextureType.FOLIAGE,
            center = Vec3(x, groundY + trunkH + c1H * 0.28f, z),
            scale = Vec3(c1W, c1H, c1W),
            r = 0.18f, g = 0.45f, b = 0.24f,
            minLodLevel = minLod,
            animBehavior = AnimBehavior.FOLIAGE_SWAY,
            maxVisibleDist = 260f
        )
        addMesh(
            id = "${id}_tier2",
            meshType = MeshType.CONE,
            texture = TextureType.FOLIAGE,
            center = Vec3(x, groundY + trunkH + c1H * 0.78f, z),
            scale = Vec3(c1W * 0.74f, c1H * 0.84f, c1W * 0.74f),
            r = 0.23f, g = 0.54f, b = 0.29f,
            castShadow = false,
            minLodLevel = max(minLod, 1),
            animBehavior = AnimBehavior.FOLIAGE_SWAY,
            maxVisibleDist = 210f
        )
        addMesh(
            id = "${id}_tier3",
            meshType = MeshType.CONE,
            texture = TextureType.FOLIAGE,
            center = Vec3(x, groundY + trunkH + c1H * 1.24f, z),
            scale = Vec3(c1W * 0.48f, c1H * 0.68f, c1W * 0.48f),
            r = 0.29f, g = 0.62f, b = 0.34f,
            castShadow = false,
            minLodLevel = max(minLod, 2),
            animBehavior = AnimBehavior.FOLIAGE_SWAY,
            maxVisibleDist = 175f
        )
    }

    /**
     * Tropical Coastal Palm Tree with curved multi-segment trunk, coconut crown & 6 radiating fronds.
     */
    fun addPalmTree(id: String, x: Float, groundY: Float, z: Float, scale: Float = 1.0f, minLod: Int = 0) {
        val trunkH = 5.6f * scale
        val trunkR = 0.22f * scale
        // Lower & slightly leaned upper trunk segments
        addMesh(
            id = "${id}_trunk_low",
            meshType = MeshType.CYLINDER,
            texture = TextureType.BARK,
            center = Vec3(x, groundY + trunkH * 0.28f, z),
            scale = Vec3(trunkR * 2.1f, trunkH * 0.56f, trunkR * 2.1f),
            r = 0.66f, g = 0.54f, b = 0.40f,
            minLodLevel = minLod,
            maxVisibleDist = 260f
        )
        addMesh(
            id = "${id}_trunk_hi",
            meshType = MeshType.CYLINDER,
            texture = TextureType.BARK,
            center = Vec3(x + 0.16f * scale, groundY + trunkH * 0.76f, z + 0.10f * scale),
            scale = Vec3(trunkR * 1.65f, trunkH * 0.52f, trunkR * 1.65f),
            r = 0.70f, g = 0.58f, b = 0.44f,
            minLodLevel = minLod,
            maxVisibleDist = 260f
        )
        solidColliders.add(
            AABB(x - trunkR, groundY, z - trunkR, x + trunkR, groundY + trunkH, z + trunkR, "${id}_trunk")
        )
        val topX = x + 0.22f * scale
        val topY = groundY + trunkH
        val topZ = z + 0.14f * scale
        // Crown heart & 6 radiating arched palm fronds
        addMesh(
            id = "${id}_crown_hub",
            meshType = MeshType.SPHERE_CANOPY,
            texture = TextureType.BARK,
            center = Vec3(topX, topY - 0.15f, topZ),
            scale = Vec3(0.68f * scale, 0.54f * scale, 0.68f * scale),
            r = 0.48f, g = 0.36f, b = 0.24f,
            castShadow = false, minLodLevel = max(minLod, 1), maxVisibleDist = 180f
        )
        for (f in 0 until 6) {
            val angle = f * 60f + 15f
            val lift = if (f % 2 == 0) 0.18f else -0.10f
            addBox(
                id = "${id}_frond_$f",
                texture = TextureType.FOLIAGE,
                minX = topX - 2.55f * scale, minY = topY + lift - 0.10f, minZ = topZ - 0.36f * scale,
                maxX = topX + 2.55f * scale, maxY = topY + lift + 0.14f, maxZ = topZ + 0.36f * scale,
                r = 0.30f + (f % 2) * 0.08f, g = 0.72f + (f % 2) * 0.06f, b = 0.28f,
                rotationYDeg = angle,
                castShadow = (f < 2),
                minLodLevel = when {
                    f < 2 -> minLod
                    f < 4 -> max(minLod, 1)
                    else -> max(minLod, 2)
                },
                animBehavior = AnimBehavior.FOLIAGE_SWAY,
                maxVisibleDist = 240f
            )
        }
    }

    /**
     * Ornamental bush / park hedge cluster (non-colliding, sways subtly in breeze, scaled by Vegetation Density).
     */
    fun addBush(id: String, x: Float, groundY: Float, z: Float, scale: Float = 1.0f, minLod: Int = 1) {
        val r = 1.05f * scale
        addMesh(
            id = "${id}_a",
            meshType = MeshType.SPHERE_CANOPY,
            texture = TextureType.FOLIAGE,
            center = Vec3(x, groundY + r * 0.42f, z),
            scale = Vec3(r * 1.45f, r * 0.92f, r * 1.35f),
            r = 0.26f, g = 0.58f, b = 0.28f,
            castShadow = false,
            minLodLevel = minLod,
            animBehavior = AnimBehavior.FOLIAGE_SWAY,
            maxVisibleDist = 145f
        )
        addMesh(
            id = "${id}_b",
            meshType = MeshType.SPHERE_CANOPY,
            texture = TextureType.FOLIAGE,
            center = Vec3(x + 0.55f * scale, groundY + r * 0.34f, z + 0.32f * scale),
            scale = Vec3(r * 0.95f, r * 0.75f, r * 0.95f),
            r = 0.34f, g = 0.68f, b = 0.32f,
            castShadow = false,
            minLodLevel = max(minLod, 2),
            animBehavior = AnimBehavior.FOLIAGE_SWAY,
            maxVisibleDist = 120f
        )
    }

    /**
     * Low-profile grass tuft / wildflower clump for parks, coastal dunes & countryside meadows.
     */
    fun addGrassClump(id: String, x: Float, groundY: Float, z: Float, scale: Float = 1.0f, minLod: Int = 2) {
        addBox(
            id = "${id}_1",
            texture = TextureType.FOLIAGE,
            minX = x - 0.55f * scale, minY = groundY, minZ = z - 0.14f * scale,
            maxX = x + 0.55f * scale, maxY = groundY + 0.52f * scale, maxZ = z + 0.14f * scale,
            r = 0.38f, g = 0.68f, b = 0.28f,
            rotationYDeg = 25f, castShadow = false,
            minLodLevel = minLod, animBehavior = AnimBehavior.FOLIAGE_SWAY, maxVisibleDist = 110f
        )
        addBox(
            id = "${id}_2",
            texture = TextureType.FOLIAGE,
            minX = x - 0.50f * scale, minY = groundY, minZ = z - 0.14f * scale,
            maxX = x + 0.50f * scale, maxY = groundY + 0.46f * scale, maxZ = z + 0.14f * scale,
            r = 0.44f, g = 0.74f, b = 0.30f,
            rotationYDeg = 105f, castShadow = false,
            minLodLevel = minLod, animBehavior = AnimBehavior.FOLIAGE_SWAY, maxVisibleDist = 110f
        )
    }

    /**
     * Stone-bordered urban flower bed with blooming foliage accent.
     */
    fun addFlowerBed(
        id: String,
        cx: Float,
        groundY: Float,
        cz: Float,
        halfW: Float = 2.4f,
        halfD: Float = 1.2f,
        bloomR: Float = 0.90f,
        bloomG: Float = 0.42f,
        bloomB: Float = 0.56f,
        minLod: Int = 1
    ) {
        addBox(
            id = "${id}_curb",
            texture = TextureType.CONCRETE_CIVIC,
            minX = cx - halfW - 0.18f, minY = groundY, minZ = cz - halfD - 0.18f,
            maxX = cx + halfW + 0.18f, maxY = groundY + 0.26f, maxZ = cz + halfD + 0.18f,
            r = 0.84f, g = 0.82f, b = 0.78f,
            castShadow = false, minLodLevel = minLod, maxVisibleDist = 135f
        )
        addBox(
            id = "${id}_foliage",
            texture = TextureType.FOLIAGE,
            minX = cx - halfW, minY = groundY + 0.16f, minZ = cz - halfD,
            maxX = cx + halfW, maxY = groundY + 0.48f, maxZ = cz + halfD,
            r = bloomR, g = bloomG, b = bloomB,
            castShadow = false, minLodLevel = minLod, animBehavior = AnimBehavior.FOLIAGE_SWAY, maxVisibleDist = 130f
        )
    }

    fun addStreetlight(id: String, lx: Float, groundY: Float, lz: Float, armDirX: Float, armDirZ: Float, minLod: Int = 0) {
        val poleH = 6.2f
        addMesh(
            id = "${id}_pole",
            meshType = MeshType.CYLINDER,
            texture = TextureType.SOLID_WHITE,
            center = Vec3(lx, groundY + poleH * 0.5f, lz),
            scale = Vec3(0.20f, poleH, 0.20f),
            r = 0.24f, g = 0.27f, b = 0.32f,
            shininess = 32f, specular = 0.4f,
            minLodLevel = minLod,
            maxVisibleDist = 175f
        )
        solidColliders.add(AABB(lx - 0.15f, groundY, lz - 0.15f, lx + 0.15f, groundY + poleH, lz + 0.15f, "${id}_pole"))
        val ax = armDirX * 0.9f
        val az = armDirZ * 0.9f
        addBox(
            id = "${id}_arm",
            texture = TextureType.SOLID_WHITE,
            minX = min(lx, lx + ax) - 0.08f, minY = groundY + 5.95f, minZ = min(lz, lz + az) - 0.08f,
            maxX = max(lx, lx + ax) + 0.08f, maxY = groundY + 6.12f, maxZ = max(lz, lz + az) + 0.08f,
            r = 0.26f, g = 0.29f, b = 0.34f,
            castShadow = false, minLodLevel = minLod, maxVisibleDist = 160f
        )
        addBox(
            id = "${id}_glow",
            texture = TextureType.SOLID_WHITE,
            minX = lx + ax - 0.26f, minY = groundY + 5.80f, minZ = lz + az - 0.26f,
            maxX = lx + ax + 0.26f, maxY = groundY + 5.98f, maxZ = lz + az + 0.26f,
            r = 1.0f, g = 0.86f, b = 0.52f,
            emissive = 0.95f, castShadow = false, minLodLevel = minLod, maxVisibleDist = 185f
        )
    }

    fun addTrafficLight(id: String, x: Float, groundY: Float, z: Float, nsPhase: Boolean) {
        addMesh(
            id = "${id}_post",
            meshType = MeshType.CYLINDER,
            texture = TextureType.METAL_INDUSTRIAL,
            center = Vec3(x, groundY + 2.6f, z),
            scale = Vec3(0.20f, 5.2f, 0.20f),
            r = 0.22f, g = 0.24f, b = 0.28f,
            minLodLevel = 1, maxVisibleDist = 160f
        )
        solidColliders.add(AABB(x - 0.15f, groundY, z - 0.15f, x + 0.15f, groundY + 5.2f, z + 0.15f, "${id}_post"))
        addBox(
            id = "${id}_head",
            texture = TextureType.SOLID_WHITE,
            minX = x - 0.24f, minY = groundY + 4.35f, minZ = z - 0.24f,
            maxX = x + 0.24f, maxY = groundY + 5.35f, maxZ = z + 0.24f,
            r = 0.15f, g = 0.16f, b = 0.18f,
            castShadow = false, minLodLevel = 1, maxVisibleDist = 150f
        )
        addBox(
            id = "${id}_signal",
            texture = TextureType.SOLID_WHITE,
            minX = x - 0.28f, minY = groundY + 4.55f, minZ = z - 0.28f,
            maxX = x + 0.28f, maxY = groundY + 5.15f, maxZ = z + 0.28f,
            r = 0.2f, g = 0.95f, b = 0.35f,
            emissive = 0.95f,
            castShadow = false,
            minLodLevel = 0,
            animBehavior = if (nsPhase) AnimBehavior.TRAFFIC_LIGHT_NS else AnimBehavior.TRAFFIC_LIGHT_EW,
            maxVisibleDist = 160f
        )
    }

    fun addBusStop(id: String, x: Float, groundY: Float, z: Float, rotate90: Boolean = false) {
        val sx = if (rotate90) 1.8f else 4.2f
        val sz = if (rotate90) 4.2f else 1.8f
        addBox(
            id = "${id}_roof",
            texture = TextureType.METAL_INDUSTRIAL,
            minX = x - sx * 0.5f, minY = groundY + 2.55f, minZ = z - sz * 0.5f,
            maxX = x + sx * 0.5f, maxY = groundY + 2.75f, maxZ = z + sz * 0.5f,
            r = 0.22f, g = 0.55f, b = 0.78f,
            castShadow = true, minLodLevel = 1, maxVisibleDist = 150f
        )
        addBox(
            id = "${id}_back",
            texture = TextureType.GLASS_COMMERCIAL,
            minX = x - sx * 0.45f, minY = groundY, minZ = z - sz * 0.45f,
            maxX = x + sx * 0.45f, maxY = groundY + 2.55f, maxZ = z - sz * 0.30f,
            r = 0.72f, g = 0.86f, b = 0.94f,
            solid = true, castShadow = false, minLodLevel = 1, maxVisibleDist = 140f
        )
        addBox(
            id = "${id}_bench",
            texture = TextureType.WOOD_BENCH,
            minX = x - sx * 0.32f, minY = groundY, minZ = z - 0.22f,
            maxX = x + sx * 0.32f, maxY = groundY + 0.52f, maxZ = z + 0.22f,
            r = 0.76f, g = 0.52f, b = 0.32f,
            solid = true, castShadow = false, minLodLevel = 1, maxVisibleDist = 120f
        )
    }

    fun addStreetFurnitureCluster(prefix: String, x: Float, groundY: Float, z: Float) {
        // Fire hydrant (solid cylinder footprint so vehicles & pedestrians cannot pass through)
        addMesh(
            id = "${prefix}_hydrant",
            meshType = MeshType.CYLINDER,
            texture = TextureType.SOLID_WHITE,
            center = Vec3(x, groundY + 0.42f, z),
            scale = Vec3(0.32f, 0.84f, 0.32f),
            r = 0.88f, g = 0.20f, b = 0.18f,
            solid = true, castShadow = false, minLodLevel = 2, maxVisibleDist = 95f
        )
        // Trash bin nearby (solid metal cylinder footprint; fixes Realme 12X 5G motorcycle-into-bin defect)
        addMesh(
            id = "${prefix}_bin",
            meshType = MeshType.CYLINDER,
            texture = TextureType.METAL_INDUSTRIAL,
            center = Vec3(x + 2.2f, groundY + 0.48f, z),
            scale = Vec3(0.46f, 0.96f, 0.46f),
            r = 0.26f, g = 0.42f, b = 0.34f,
            solid = true, castShadow = false, minLodLevel = 2, maxVisibleDist = 95f
        )
    }

    fun addFlagPole(id: String, x: Float, groundY: Float, z: Float, flagR: Float, flagG: Float, flagB: Float) {
        addMesh(
            id = "${id}_pole",
            meshType = MeshType.CYLINDER,
            texture = TextureType.METAL_INDUSTRIAL,
            center = Vec3(x, groundY + 4.5f, z),
            scale = Vec3(0.14f, 9.0f, 0.14f),
            r = 0.82f, g = 0.84f, b = 0.88f,
            minLodLevel = 1, maxVisibleDist = 200f
        )
        solidColliders.add(AABB(x - 0.15f, groundY, z - 0.15f, x + 0.15f, groundY + 9.0f, z + 0.15f, "${id}_pole"))
        addBox(
            id = "${id}_flag",
            texture = TextureType.SOLID_WHITE,
            minX = x + 0.08f, minY = groundY + 7.4f, minZ = z - 0.04f,
            maxX = x + 2.4f, maxY = groundY + 8.7f, maxZ = z + 0.04f,
            r = flagR, g = flagG, b = flagB,
            castShadow = false,
            minLodLevel = 0,
            animBehavior = AnimBehavior.FLAG_WAVE,
            maxVisibleDist = 200f
        )
    }

    /**
     * Generates road surfaces, markings, crosswalks, bridges, guardrails, and minimap road rectangles
     * directly from the canonical RoadNetworkGraph so roads connect seamlessly with zero gaps.
     */
    fun buildRoadNetworkGeometry() {
        for (seg in roadNetwork.segments) {
            val dx = seg.end.x - seg.start.x
            val dz = seg.end.z - seg.start.z
            val len = sqrt(dx * dx + dz * dz).coerceAtLeast(0.5f)
            val w = seg.type.widthMeters
            val cx = (seg.start.x + seg.end.x) * 0.5f
            val cz = (seg.start.z + seg.end.z) * 0.5f

            val isAxisX = abs(dx) >= abs(dz) && abs(dz) < 1f
            val isAxisZ = abs(dz) > abs(dx) && abs(dx) < 1f

            // Minimap category
            val mmCat = when (seg.type) {
                RoadType.HIGHWAY, RoadType.HIGHWAY_RAMP -> MinimapCategory.HIGHWAY
                RoadType.BRIDGE -> MinimapCategory.BRIDGE
                RoadType.DIRT_ROAD -> MinimapCategory.DIRT_ROAD
                else -> MinimapCategory.ROAD
            }
            if (isAxisX || isAxisZ) {
                val minX = min(seg.start.x, seg.end.x) - if (isAxisZ) w * 0.5f else 0f
                val maxX = max(seg.start.x, seg.end.x) + if (isAxisZ) w * 0.5f else 0f
                val minZ = min(seg.start.z, seg.end.z) - if (isAxisX) w * 0.5f else 0f
                val maxZ = max(seg.start.z, seg.end.z) + if (isAxisX) w * 0.5f else 0f
                minimapRects.add(MinimapRect(minX, minZ, maxX, maxZ, mmCat))
            } else {
                // Sample curved/diagonal road into clean minimap blocks
                val steps = max(4, (len / 14f).toInt())
                for (s in 0 until steps) {
                    val t = (s + 0.5f) / steps
                    val px = seg.start.x + dx * t
                    val pz = seg.start.z + dz * t
                    val r = w * 0.55f
                    minimapRects.add(MinimapRect(px - r, pz - r, px + r, pz + r, mmCat))
                }
            }

            // Skip dirt roads in flat urban slab (countryside terrain renders dirt directly via terrain texture + markers)
            if (seg.type == RoadType.DIRT_ROAD) {
                // Wooden trail milepost signs along dirt trail
                val steps = max(2, (len / 28f).toInt())
                for (s in 1 until steps) {
                    val t = s.toFloat() / steps
                    val px = seg.start.x + dx * t + 4.8f
                    val pz = seg.start.z + dz * t
                    val gy = terrain.sampleBaseTerrainHeight(px, pz)
                    addBox(
                        id = "${seg.id}_post_$s",
                        texture = TextureType.WOOD_BENCH,
                        minX = px - 0.14f, minY = gy, minZ = pz - 0.14f,
                        maxX = px + 0.14f, maxY = gy + 1.35f, maxZ = pz + 0.14f,
                        r = 0.65f, g = 0.48f, b = 0.30f,
                        solid = true, castShadow = false, minLodLevel = 1, maxVisibleDist = 140f
                    )
                }
                continue
            }

            // Elevated Bridge decks are rendered as segmented sloped deck spans matching TerrainSystem!
            if (seg.type == RoadType.BRIDGE) {
                buildElevatedBridgeVisuals(seg)
                continue
            }

            // Standard paved asphalt strip (slightly raised y = 0.01m above master ground to prevent Z-fighting)
            val roadColor = if (seg.type == RoadType.HIGHWAY || seg.type == RoadType.HIGHWAY_RAMP) 0.80f else 0.90f
            val yTop = if (seg.type == RoadType.HIGHWAY_RAMP) 0.03f else 0.015f
            if (isAxisX || isAxisZ) {
                val minX = min(seg.start.x, seg.end.x) - if (isAxisZ) w * 0.5f else 0f
                val maxX = max(seg.start.x, seg.end.x) + if (isAxisZ) w * 0.5f else 0f
                val minZ = min(seg.start.z, seg.end.z) - if (isAxisX) w * 0.5f else 0f
                val maxZ = max(seg.start.z, seg.end.z) + if (isAxisX) w * 0.5f else 0f
                addBox(
                    id = "road_${seg.id}",
                    texture = TextureType.ASPHALT,
                    minX = minX, minY = -0.08f, minZ = minZ,
                    maxX = maxX, maxY = yTop, maxZ = maxZ,
                    r = roadColor, g = roadColor, b = roadColor + 0.04f,
                    uvScaleX = (maxX - minX) / 6f, uvScaleY = (maxZ - minZ) / 6f,
                    castShadow = false, maxVisibleDist = 340f
                )
                // Center yellow divider line (outside Sunset core where detailed double yellow is already placed)
                if (abs(cx) > 76f || abs(cz) > 76f) {
                    val mMinX = if (isAxisZ) cx - 0.14f else minX + 10f
                    val mMaxX = if (isAxisZ) cx + 0.14f else maxX - 10f
                    val mMinZ = if (isAxisX) cz - 0.14f else minZ + 10f
                    val mMaxZ = if (isAxisX) cz + 0.14f else maxZ - 10f
                    if (mMaxX > mMinX + 1f && mMaxZ > mMinZ + 1f) {
                        addBox(
                            id = "mark_${seg.id}",
                            texture = TextureType.ROAD_MARKING,
                            minX = mMinX, minY = yTop, minZ = mMinZ,
                            maxX = mMaxX, maxY = yTop + 0.018f, maxZ = mMaxZ,
                            r = 0.96f, g = 0.78f, b = 0.18f,
                            castShadow = false, minLodLevel = 1, maxVisibleDist = 200f
                        )
                    }
                }
            } else {
                // Angled / curved ramp deck
                addMesh(
                    id = "road_${seg.id}",
                    meshType = MeshType.BOX,
                    texture = TextureType.ASPHALT,
                    center = Vec3(cx, yTop - 0.04f, cz),
                    scale = Vec3(w, 0.08f, len + 4f),
                    rotationYDeg = seg.yawDeg,
                    r = roadColor, g = roadColor, b = roadColor + 0.04f,
                    uvScaleX = 2f, uvScaleY = len / 6f,
                    castShadow = false, maxVisibleDist = 280f
                )
            }
        }

        // Intersection asphalt junction pads + Traffic lights on signalized intersections
        for (node in roadNetwork.nodes.values) {
            if (node.district == DistrictId.COUNTRYSIDE_HILLS) continue
            val padHalf = if (node.type == IntersectionType.ROUNDABOUT) 18f else 9.5f
            if (node.type == IntersectionType.ROUNDABOUT) {
                // Roundabout asphalt ring + landscaped central traffic island with monument
                addMesh(
                    id = "roundabout_ring_${node.id}",
                    meshType = MeshType.CYLINDER,
                    texture = TextureType.ASPHALT,
                    center = Vec3(node.position.x, -0.02f, node.position.z),
                    scale = Vec3(38f, 0.08f, 38f),
                    r = 0.84f, g = 0.84f, b = 0.88f,
                    castShadow = false, maxVisibleDist = 300f
                )
                addMesh(
                    id = "roundabout_island_${node.id}",
                    meshType = MeshType.CYLINDER,
                    texture = TextureType.GRASS,
                    center = Vec3(node.position.x, 0.16f, node.position.z),
                    scale = Vec3(14f, 0.32f, 14f),
                    r = 0.88f, g = 0.94f, b = 0.86f,
                    solid = true, castShadow = false, maxVisibleDist = 260f
                )
                // Sculptural Infinity Arch monument at roundabout center
                addBox(
                    id = "roundabout_pillar_l",
                    texture = TextureType.CONCRETE_CIVIC,
                    minX = node.position.x - 2.6f, minY = 0.32f, minZ = node.position.z - 0.6f,
                    maxX = node.position.x - 1.6f, maxY = 7.4f, maxZ = node.position.z + 0.6f,
                    r = 0.92f, g = 0.92f, b = 0.96f, solid = true
                )
                addBox(
                    id = "roundabout_pillar_r",
                    texture = TextureType.CONCRETE_CIVIC,
                    minX = node.position.x + 1.6f, minY = 0.32f, minZ = node.position.z - 0.6f,
                    maxX = node.position.x + 2.6f, maxY = 7.4f, maxZ = node.position.z + 0.6f,
                    r = 0.92f, g = 0.92f, b = 0.96f, solid = true
                )
                addBox(
                    id = "roundabout_crown",
                    texture = TextureType.SOLID_WHITE,
                    minX = node.position.x - 3.2f, minY = 7.4f, minZ = node.position.z - 0.8f,
                    maxX = node.position.x + 3.2f, maxY = 8.4f, maxZ = node.position.z + 0.8f,
                    r = 0.95f, g = 0.68f, b = 0.22f, emissive = 0.35f
                )
            } else {
                addBox(
                    id = "junc_${node.id}",
                    texture = TextureType.ASPHALT,
                    minX = node.position.x - padHalf, minY = -0.07f, minZ = node.position.z - padHalf,
                    maxX = node.position.x + padHalf, maxY = 0.02f, maxZ = node.position.z + padHalf,
                    r = 0.88f, g = 0.88f, b = 0.92f,
                    uvScaleX = 3f, uvScaleY = 3f,
                    castShadow = false, maxVisibleDist = 280f
                )
            }
            if (node.hasTrafficLights) {
                addTrafficLight("tl_${node.id}_nw", node.position.x - 9.2f, 0.14f, node.position.z - 9.2f, nsPhase = true)
                addTrafficLight("tl_${node.id}_se", node.position.x + 9.2f, 0.14f, node.position.z + 9.2f, nsPhase = false)
            }
        }
    }

    private fun buildElevatedBridgeVisuals(seg: RoadSegment) {
        val deck = terrain.elevatedDecks.firstOrNull { d ->
            val midX = (seg.start.x + seg.end.x) * 0.5f
            val midZ = (seg.start.z + seg.end.z) * 0.5f
            midX in (d.minX - 20f)..(d.maxX + 20f) && midZ in (d.minZ - 20f)..(d.maxZ + 20f)
        } ?: return

        val slices = 14
        val spanX = deck.maxX - deck.minX
        val spanZ = deck.maxZ - deck.minZ
        for (i in 0 until slices) {
            val t0 = i.toFloat() / slices
            val t1 = (i + 1).toFloat() / slices
            val tm = (t0 + t1) * 0.5f
            val sMinX = if (deck.rampAxisX) deck.minX + spanX * t0 else deck.minX
            val sMaxX = if (deck.rampAxisX) deck.minX + spanX * t1 else deck.maxX
            val sMinZ = if (deck.rampAxisX) deck.minZ else deck.minZ + spanZ * t0
            val sMaxZ = if (deck.rampAxisX) deck.maxZ else deck.minZ + spanZ * t1
            val h = deck.sampleDeckHeight((sMinX + sMaxX) * 0.5f, (sMinZ + sMaxZ) * 0.5f) ?: 0f

            // Bridge deck slab
            addBox(
                id = "${deck.id}_slab_$i",
                texture = TextureType.ASPHALT,
                minX = sMinX, minY = h - 0.55f, minZ = sMinZ,
                maxX = sMaxX, maxY = h, maxZ = sMaxZ,
                r = 0.84f, g = 0.85f, b = 0.88f,
                uvScaleX = 2f, uvScaleY = 2f,
                castShadow = true, maxVisibleDist = 320f
            )
            // Concrete safety guardrails on both sides (solid so player cannot walk off the bridge!)
            if (deck.rampAxisX) {
                addBox("${deck.id}_rail_n_$i", TextureType.CONCRETE_CIVIC, sMinX, h, sMinZ, sMaxX, h + 1.05f, sMinZ + 0.55f, 0.82f, 0.82f, 0.84f, solid = true, castShadow = false)
                addBox("${deck.id}_rail_s_$i", TextureType.CONCRETE_CIVIC, sMinX, h, sMaxZ - 0.55f, sMaxX, h + 1.05f, sMaxZ, 0.82f, 0.82f, 0.84f, solid = true, castShadow = false)
            } else {
                addBox("${deck.id}_rail_w_$i", TextureType.CONCRETE_CIVIC, sMinX, h, sMinZ, sMinX + 0.55f, h + 1.05f, sMaxZ, 0.82f, 0.82f, 0.84f, solid = true, castShadow = false)
                addBox("${deck.id}_rail_e_$i", TextureType.CONCRETE_CIVIC, sMaxX - 0.55f, h, sMinZ, sMaxX, h + 1.05f, sMaxZ, 0.82f, 0.82f, 0.84f, solid = true, castShadow = false)
            }
            // Support piers underneath full-height elevated span (never mid-ramp where low clearance blocks climbing vehicles)
            if (h >= deck.deckHeight * 0.88f && i % 3 == 1) {
                val px = (sMinX + sMaxX) * 0.5f
                val pz = (sMinZ + sMaxZ) * 0.5f
                addBox(
                    id = "${deck.id}_pier_$i",
                    texture = TextureType.CONCRETE_CIVIC,
                    minX = px - 1.1f, minY = -2.2f, minZ = pz - 1.1f,
                    maxX = px + 1.1f, maxY = h - 0.55f, maxZ = pz + 1.1f,
                    r = 0.70f, g = 0.72f, b = 0.75f,
                    solid = true, maxVisibleDist = 280f
                )
            }
        }
    }
}
