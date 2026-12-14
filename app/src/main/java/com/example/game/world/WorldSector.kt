package com.example.game.world

import com.example.game.math.AABB
import com.example.game.math.Vec3
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * Identifies one 100m x 100m sector in the 6 x 6 (36-sector) 600m x 600m world grid.
 * sx, sz in [0..5] map to X, Z in [-300f..+300f].
 */
data class SectorId(val sx: Int, val sz: Int) {
    val index: Int get() = sz * GRID_DIM + sx
    val minX: Float get() = -WORLD_HALF + sx * SECTOR_SIZE
    val maxX: Float get() = minX + SECTOR_SIZE
    val minZ: Float get() = -WORLD_HALF + sz * SECTOR_SIZE
    val maxZ: Float get() = minZ + SECTOR_SIZE
    val centerX: Float get() = minX + SECTOR_SIZE * 0.5f
    val centerZ: Float get() = minZ + SECTOR_SIZE * 0.5f
    val key: String get() = "s_${sx}_${sz}"

    fun worldBounds(minY: Float = -6f, maxY: Float = 85f): AABB =
        AABB(minX, minY, minZ, maxX, maxY, maxZ, key)

    fun distanceToPointXZ(x: Float, z: Float): Float {
        val cx = x.coerceIn(minX, maxX)
        val cz = z.coerceIn(minZ, maxZ)
        val dx = x - cx
        val dz = z - cz
        return kotlin.math.sqrt(dx * dx + dz * dz)
    }

    companion object {
        const val SECTOR_SIZE = 100f
        const val GRID_DIM = 6
        const val TOTAL_SECTORS = GRID_DIM * GRID_DIM // 36
        const val WORLD_HALF = 300f

        fun fromWorld(x: Float, z: Float): SectorId {
            val sx = floor(((x + WORLD_HALF) / SECTOR_SIZE).toDouble()).toInt().coerceIn(0, GRID_DIM - 1)
            val sz = floor(((z + WORLD_HALF) / SECTOR_SIZE).toDouble()).toInt().coerceIn(0, GRID_DIM - 1)
            return SectorId(sx, sz)
        }

        val ALL: List<SectorId> = buildList(TOTAL_SECTORS) {
            for (sz in 0 until GRID_DIM) {
                for (sx in 0 until GRID_DIM) {
                    add(SectorId(sx, sz))
                }
            }
        }
    }
}

/**
 * Baked static geometry batch inside a single sector, grouped by (TextureType, lodTier, isFoliage).
 * Interleaved vertex layout (13 floats = 52 bytes/vertex):
 *   [0..2]  position (x, y, z) in world space
 *   [3..5]  normal (nx, ny, nz) in world space
 *   [6..7]  uv (u, v) pre-scaled
 *   [8..10] vertex color tint (r, g, b)
 *   [11]    emissive factor
 *   [12]    specular strength
 */
class CpuSectorBatch(
    val textureType: TextureType,
    val lodTier: Int, // 0 = core structures/ground/roads, 1 = mid details, 2 = fine details
    val isFoliage: Boolean,
    val castShadow: Boolean,
    val vertices: FloatArray,
    val indices: IntArray
) {
    val vertexCount: Int get() = vertices.size / FLOATS_PER_VERTEX
    val triangleCount: Int get() = indices.size / 3
    val estimatedGpuBytes: Long get() = vertices.size.toLong() * 4L + indices.size.toLong() * 4L

    companion object {
        const val FLOATS_PER_VERTEX = 13
        const val STRIDE_BYTES = FLOATS_PER_VERTEX * 4
    }
}

/**
 * Complete CPU-prepared render payload for one 100m x 100m sector, ready for single-frame GPU upload.
 */
class WorldSectorCpuData(
    val sectorId: SectorId,
    val staticBatches: List<CpuSectorBatch>,
    val dynamicObjects: List<WorldRenderObject>,
    val staticObjectCount: Int,
    val bounds: AABB
) {
    val totalTriangles: Int = staticBatches.sumOf { it.triangleCount }
    val estimatedGpuBytes: Long = staticBatches.sumOf { it.estimatedGpuBytes }
}

/**
 * Spatial collision partitioning grid matching the 6 x 6 (100m x 100m) sector layout.
 * Enables fast local collision & camera raycast queries without scanning the entire 600m world.
 */
class SpatialColliderGrid(
    solidColliders: List<AABB>,
    walkableSurfaces: List<AABB>
) {
    private val solidBuckets: Array<MutableList<AABB>> = Array(SectorId.TOTAL_SECTORS) { mutableListOf() }
    private val walkableBuckets: Array<MutableList<AABB>> = Array(SectorId.TOTAL_SECTORS) { mutableListOf() }

    init {
        for (box in solidColliders) {
            insertIntoBuckets(box, solidBuckets)
        }
        for (box in walkableSurfaces) {
            insertIntoBuckets(box, walkableBuckets)
        }
    }

    private fun insertIntoBuckets(box: AABB, buckets: Array<MutableList<AABB>>) {
        val minSx = floor(((box.minX + SectorId.WORLD_HALF) / SectorId.SECTOR_SIZE).toDouble()).toInt().coerceIn(0, SectorId.GRID_DIM - 1)
        val maxSx = floor(((box.maxX + SectorId.WORLD_HALF) / SectorId.SECTOR_SIZE).toDouble()).toInt().coerceIn(0, SectorId.GRID_DIM - 1)
        val minSz = floor(((box.minZ + SectorId.WORLD_HALF) / SectorId.SECTOR_SIZE).toDouble()).toInt().coerceIn(0, SectorId.GRID_DIM - 1)
        val maxSz = floor(((box.maxZ + SectorId.WORLD_HALF) / SectorId.SECTOR_SIZE).toDouble()).toInt().coerceIn(0, SectorId.GRID_DIM - 1)
        for (sz in minSz..maxSz) {
            for (sx in minSx..maxSx) {
                buckets[sz * SectorId.GRID_DIM + sx].add(box)
            }
        }
    }

    /**
     * Collects solid colliders near (x, z) within margin into [out] without allocating lists on every call.
     */
    fun querySolidNearby(x: Float, z: Float, margin: Float, out: MutableList<AABB>) {
        out.clear()
        val minSx = floor(((x - margin + SectorId.WORLD_HALF) / SectorId.SECTOR_SIZE).toDouble()).toInt().coerceIn(0, SectorId.GRID_DIM - 1)
        val maxSx = floor(((x + margin + SectorId.WORLD_HALF) / SectorId.SECTOR_SIZE).toDouble()).toInt().coerceIn(0, SectorId.GRID_DIM - 1)
        val minSz = floor(((z - margin + SectorId.WORLD_HALF) / SectorId.SECTOR_SIZE).toDouble()).toInt().coerceIn(0, SectorId.GRID_DIM - 1)
        val maxSz = floor(((z + margin + SectorId.WORLD_HALF) / SectorId.SECTOR_SIZE).toDouble()).toInt().coerceIn(0, SectorId.GRID_DIM - 1)
        if (minSx == maxSx && minSz == maxSz) {
            out.addAll(solidBuckets[minSz * SectorId.GRID_DIM + minSx])
            return
        }
        for (sz in minSz..maxSz) {
            for (sx in minSx..maxSx) {
                val bucket = solidBuckets[sz * SectorId.GRID_DIM + sx]
                for (i in bucket.indices) {
                    val b = bucket[i]
                    if (b.maxX >= x - margin && b.minX <= x + margin && b.maxZ >= z - margin && b.minZ <= z + margin) {
                        out.add(b)
                    }
                }
            }
        }
    }

    fun queryWalkableAt(x: Float, z: Float): List<AABB> {
        val sid = SectorId.fromWorld(x, z)
        return walkableBuckets[sid.index]
    }

    /**
     * Collects candidate solid colliders along a ray segment [origin .. origin + dir*maxDist].
     */
    fun queryRayCandidates(origin: Vec3, dir: Vec3, maxDist: Float, out: MutableList<AABB>) {
        out.clear()
        val endX = origin.x + dir.x * maxDist
        val endZ = origin.z + dir.z * maxDist
        val minX = min(origin.x, endX) - 1f
        val maxX = max(origin.x, endX) + 1f
        val minZ = min(origin.z, endZ) - 1f
        val maxZ = max(origin.z, endZ) + 1f
        val minSx = floor(((minX + SectorId.WORLD_HALF) / SectorId.SECTOR_SIZE).toDouble()).toInt().coerceIn(0, SectorId.GRID_DIM - 1)
        val maxSx = floor(((maxX + SectorId.WORLD_HALF) / SectorId.SECTOR_SIZE).toDouble()).toInt().coerceIn(0, SectorId.GRID_DIM - 1)
        val minSz = floor(((minZ + SectorId.WORLD_HALF) / SectorId.SECTOR_SIZE).toDouble()).toInt().coerceIn(0, SectorId.GRID_DIM - 1)
        val maxSz = floor(((maxZ + SectorId.WORLD_HALF) / SectorId.SECTOR_SIZE).toDouble()).toInt().coerceIn(0, SectorId.GRID_DIM - 1)
        for (sz in minSz..maxSz) {
            for (sx in minSx..maxSx) {
                out.addAll(solidBuckets[sz * SectorId.GRID_DIM + sx])
            }
        }
    }

    fun colliderCountInSector(sectorId: SectorId): Int = solidBuckets[sectorId.index].size
}
