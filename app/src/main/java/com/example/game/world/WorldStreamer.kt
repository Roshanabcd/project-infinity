package com.example.game.world

import com.example.game.engine.PerformanceStabilitySpec
import com.example.game.math.AABB
import com.example.game.math.Vec3
import com.example.game.settings.GraphicsQuality
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Streaming state of a 100m x 100m world sector.
 */
enum class SectorStreamState {
    UNLOADED,
    QUEUED_CPU,
    READY_FOR_GPU,
    LOADED_GPU
}

/**
 * Sector-based World Streaming & CPU Static Mesh Batching Engine.
 *
 * Responsibilities:
 * - Partitions all 600m x 600m world objects into 36 (6x6) 100m x 100m sectors
 * - Prepares baked static VBO/EBO batches + procedural terrain heightfield patches asynchronously
 *   on a dedicated background thread (zero main-thread stalls)
 * - Enforces distance-based load, preload, and unload/eviction rings per GraphicsQuality preset
 * - Feeds safe GPU upload & eviction queues to InfinityRenderer on the GL thread
 * - Supports synchronous preparation for instant spawn sector readiness and JVM tests
 */
class WorldStreamer(
    allRenderObjects: List<WorldRenderObject>,
    private val terrain: TerrainSystem
) {
    private val sectorStaticObjects: Array<MutableList<WorldRenderObject>> =
        Array(SectorId.TOTAL_SECTORS) { mutableListOf() }
    private val sectorDynamicObjects: Array<MutableList<WorldRenderObject>> =
        Array(SectorId.TOTAL_SECTORS) { mutableListOf() }

    private val states = ConcurrentHashMap<SectorId, SectorStreamState>()
    private val readyQueue = ConcurrentLinkedQueue<WorldSectorCpuData>()
    private val evictQueue = ConcurrentLinkedQueue<SectorId>()

    private val loadedCpuCache = ConcurrentHashMap<SectorId, WorldSectorCpuData>()

    private val worker = Executors.newSingleThreadExecutor { r ->
        Thread(r, "Infinity-WorldStreamer").apply { isDaemon = true; priority = Thread.NORM_PRIORITY - 1 }
    }

    @Volatile
    var activeSectorCount: Int = 0
        private set

    @Volatile
    var pendingCpuSectorCount: Int = 0
        private set

    val cachedCpuSectorCount: Int
        get() = loadedCpuCache.size

    // Phase 3.3.4-R7: Streaming hysteresis state to avoid scanning 36 sectors & allocating every frame
    private var lastStreamX: Float = Float.NaN
    private var lastStreamZ: Float = Float.NaN
    private var lastStreamRadius: Float = -1f
    private var lastStreamSpeedHigh: Boolean = false
    private var lastActiveSectors: List<SectorId> = emptyList()
    @Volatile
    private var streamingDirty: Boolean = true
    @Volatile
    private var workerShutdown: Boolean = false

    init {
        for (sid in SectorId.ALL) {
            states[sid] = SectorStreamState.UNLOADED
        }
        for (obj in allRenderObjects) {
            val sid = SectorId.fromWorld(obj.center.x, obj.center.z)
            if (obj.animBehavior == AnimBehavior.STATIC || obj.animBehavior == AnimBehavior.FOLIAGE_SWAY) {
                sectorStaticObjects[sid.index].add(obj)
            } else {
                sectorDynamicObjects[sid.index].add(obj)
            }
        }
    }

    fun getSectorState(sectorId: SectorId): SectorStreamState =
        states[sectorId] ?: SectorStreamState.UNLOADED

    fun getObjectCountInSector(sectorId: SectorId): Int =
        sectorStaticObjects[sectorId.index].size + sectorDynamicObjects[sectorId.index].size

    @Volatile
    var lastPredictiveLeadPoint: Vec3 = Vec3.ZERO
        private set

    fun recommendedUploadBudget(speedMps: Float): Int = when {
        speedMps > 22f -> 4
        speedMps > 10f -> 3
        else -> 2
    }

    /**
     * Evaluates distance from [playerPos] (and a forward predictive lead point when driving at speed)
     * to all 36 sectors, enqueuing nearby & ahead sectors for async CPU batching and marking distant
     * sectors for GPU eviction. Preserves full backward compatibility when velocityXZ == ZERO.
     */
    fun updateStreaming(
        playerPos: Vec3,
        quality: GraphicsQuality,
        velocityXZ: Vec3 = Vec3.ZERO,
        drawDistanceOverride: Float? = null
    ): List<SectorId> {
        val activeRadius = drawDistanceOverride?.coerceIn(115f, 360f) ?: when (quality) {
            GraphicsQuality.LOW -> 150f
            GraphicsQuality.MEDIUM -> 215f
            GraphicsQuality.HIGH -> 280f
            GraphicsQuality.ULTRA -> 340f
            GraphicsQuality.CUSTOM -> 235f
        }
        val unloadRadius = activeRadius + 75f

        val speed = sqrt(velocityXZ.x * velocityXZ.x + velocityXZ.z * velocityXZ.z)
        val speedHigh = speed > 2.5f
        val hysteresis = PerformanceStabilitySpec.STREAMING_MOVEMENT_HYSTERESIS_METERS
        if (!streamingDirty &&
            !speedHigh &&
            !lastStreamSpeedHigh &&
            pendingCpuSectorCount == 0 &&
            lastStreamRadius == activeRadius &&
            !lastStreamX.isNaN()
        ) {
            val dx = playerPos.x - lastStreamX
            val dz = playerPos.z - lastStreamZ
            if (dx * dx + dz * dz < hysteresis * hysteresis) {
                var allStillValid = true
                for (i in lastActiveSectors.indices) {
                    if (states[lastActiveSectors[i]] == SectorStreamState.UNLOADED) {
                        allStillValid = false
                        break
                    }
                }
                if (allStillValid) {
                    return lastActiveSectors
                }
            }
        }

        val lookaheadMeters = (speed * 2.4f).coerceIn(0f, 130f)
        val leadX = if (speedHigh) {
            (playerPos.x + (velocityXZ.x / speed) * lookaheadMeters).coerceIn(-290f, 290f)
        } else {
            playerPos.x
        }
        val leadZ = if (speedHigh) {
            (playerPos.z + (velocityXZ.z / speed) * lookaheadMeters).coerceIn(-290f, 290f)
        } else {
            playerPos.z
        }
        if (lastPredictiveLeadPoint.x != leadX || lastPredictiveLeadPoint.z != leadZ) {
            lastPredictiveLeadPoint = Vec3(leadX, playerPos.y, leadZ)
        }
        val leadPreloadRadius = if (speed > 5.0f) (activeRadius * 0.72f) else 0f

        val activeList = ArrayList<SectorId>(18)
        var pending = 0

        for (sid in SectorId.ALL) {
            val distPlayer = sid.distanceToPointXZ(playerPos.x, playerPos.z)
            val distLead = if (leadPreloadRadius > 0f) sid.distanceToPointXZ(leadX, leadZ) else Float.MAX_VALUE
            val effectiveDist = min(distPlayer, if (distLead <= leadPreloadRadius) distLead else Float.MAX_VALUE)
            val state = states[sid] ?: SectorStreamState.UNLOADED

            if (distPlayer <= activeRadius || distLead <= leadPreloadRadius) {
                activeList.add(sid)
                if (state == SectorStreamState.UNLOADED && !workerShutdown) {
                    states[sid] = SectorStreamState.QUEUED_CPU
                    pending++
                    try {
                        worker.execute {
                            if (states[sid] == SectorStreamState.QUEUED_CPU) {
                                val built = buildSectorCpuData(sid)
                                loadedCpuCache[sid] = built
                                states[sid] = SectorStreamState.READY_FOR_GPU
                                readyQueue.offer(built)
                            }
                        }
                    } catch (_: RejectedExecutionException) {
                        states[sid] = SectorStreamState.UNLOADED
                        pending--
                    }
                } else if (state == SectorStreamState.QUEUED_CPU) {
                    pending++
                }
            } else if (distPlayer > unloadRadius && effectiveDist > unloadRadius) {
                if (state == SectorStreamState.LOADED_GPU || state == SectorStreamState.READY_FOR_GPU) {
                    states[sid] = SectorStreamState.UNLOADED
                    loadedCpuCache.remove(sid)
                    evictQueue.offer(sid)
                } else if (state == SectorStreamState.QUEUED_CPU) {
                    states[sid] = SectorStreamState.UNLOADED
                }
            }
        }

        lastStreamX = playerPos.x
        lastStreamZ = playerPos.z
        lastStreamRadius = activeRadius
        lastStreamSpeedHigh = speedHigh
        lastActiveSectors = activeList
        streamingDirty = false
        activeSectorCount = activeList.size
        pendingCpuSectorCount = pending
        return activeList
    }

    /**
     * Synchronously builds a sector's CPU batches (used for immediate spawn ring & unit tests).
     */
    fun prepareSectorSync(sectorId: SectorId): WorldSectorCpuData {
        loadedCpuCache[sectorId]?.let { return it }
        val built = buildSectorCpuData(sectorId)
        loadedCpuCache[sectorId] = built
        states[sectorId] = SectorStreamState.READY_FOR_GPU
        streamingDirty = true
        return built
    }

    /**
     * Drains up to [maxPerFrame] ready CPU sector payloads for GL upload on the render thread.
     * Zero-allocation fast path when queue is empty.
     */
    fun drainReadySectors(maxPerFrame: Int = 2): List<WorldSectorCpuData> {
        if (readyQueue.isEmpty() || maxPerFrame <= 0) return emptyList()
        val result = ArrayList<WorldSectorCpuData>(maxPerFrame)
        while (result.size < maxPerFrame) {
            val next = readyQueue.poll() ?: break
            // Verify sector wasn't evicted while sitting in queue
            if (states[next.sectorId] == SectorStreamState.READY_FOR_GPU) {
                result.add(next)
            }
        }
        return result
    }

    fun markSectorLoadedOnGpu(sectorId: SectorId, evictCpuCopy: Boolean = false) {
        if (states[sectorId] == SectorStreamState.READY_FOR_GPU || states[sectorId] == SectorStreamState.QUEUED_CPU) {
            states[sectorId] = SectorStreamState.LOADED_GPU
        }
        if (evictCpuCopy) {
            loadedCpuCache.remove(sectorId)
        }
    }

    /**
     * Phase 3.3.4-R7: Trims duplicated CPU-side vertex/index arrays for sectors already resident
     * on the GPU (or all cached sectors under aggressive/critical memory pressure).
     * If EGL context loss occurs later, [resetGpuStatesForContextLoss] rebuilds evicted sectors cleanly.
     */
    fun trimCpuCache(aggressive: Boolean = false): Int {
        var evicted = 0
        for (sid in SectorId.ALL) {
            val st = states[sid]
            if (aggressive) {
                if (loadedCpuCache.remove(sid) != null) evicted++
                if (st == SectorStreamState.READY_FOR_GPU) {
                    states[sid] = SectorStreamState.UNLOADED
                }
            } else if (st == SectorStreamState.LOADED_GPU) {
                if (loadedCpuCache.remove(sid) != null) evicted++
            }
        }
        if (aggressive) {
            readyQueue.clear()
            streamingDirty = true
        }
        return evicted
    }

    fun drainEvictions(): List<SectorId> {
        if (evictQueue.isEmpty()) return emptyList()
        val result = ArrayList<SectorId>()
        while (true) {
            val sid = evictQueue.poll() ?: break
            if (states[sid] == SectorStreamState.UNLOADED) {
                result.add(sid)
            }
        }
        return result
    }

    /**
     * Resets GPU residency flags after an EGL context loss/recreation so active sectors re-upload cleanly.
     */
    fun resetGpuStatesForContextLoss() {
        readyQueue.clear()
        evictQueue.clear()
        for (sid in SectorId.ALL) {
            if (states[sid] == SectorStreamState.LOADED_GPU) {
                val cached = loadedCpuCache[sid]
                if (cached != null) {
                    states[sid] = SectorStreamState.READY_FOR_GPU
                    readyQueue.offer(cached)
                } else {
                    states[sid] = SectorStreamState.UNLOADED
                }
            }
        }
        streamingDirty = true
    }

    fun shutdown() {
        workerShutdown = true
        worker.shutdownNow()
    }

    // =========================================================================
    // CPU STATIC BATCHING & TERRAIN HEIGHTFIELD GENERATION
    // =========================================================================

    private data class BatchKey(
        val texture: TextureType,
        val lodTier: Int,
        val isFoliage: Boolean,
        val castShadow: Boolean
    )

    private class BatchAccumulator {
        val verts = FloatArrayBuilder(4096)
        val inds = IntArrayBuilder(2048)
    }

    internal fun buildSectorCpuData(sectorId: SectorId): WorldSectorCpuData {
        val statics = sectorStaticObjects[sectorId.index]
        val dynamics = sectorDynamicObjects[sectorId.index]
        val buckets = linkedMapOf<BatchKey, BatchAccumulator>()

        fun getBucket(key: BatchKey): BatchAccumulator =
            buckets.getOrPut(key) { BatchAccumulator() }

        // 1. Generate sector terrain / master ground surface directly into sector batches!
        buildSectorTerrainSurface(sectorId, ::getBucket)

        // 2. Bake every static & foliage-sway object in this sector into world-space batched vertices
        var minY = -4f
        var maxY = 12f
        for (i in statics.indices) {
            val obj = statics[i]
            val isFoliage = obj.animBehavior == AnimBehavior.FOLIAGE_SWAY
            val lod = obj.minLodLevel.coerceIn(0, 2)
            val key = BatchKey(obj.textureType, lod, isFoliage, obj.castShadow)
            val acc = getBucket(key)
            appendObjectToBatch(obj, acc)
            minY = min(minY, obj.bounds.minY)
            maxY = max(maxY, obj.bounds.maxY)
        }

        val batches = buckets.mapNotNull { (key, acc) ->
            if (acc.inds.size == 0) null
            else CpuSectorBatch(
                textureType = key.texture,
                lodTier = key.lodTier,
                isFoliage = key.isFoliage,
                castShadow = key.castShadow,
                vertices = acc.verts.toFloatArray(),
                indices = acc.inds.toIntArray()
            )
        }

        return WorldSectorCpuData(
            sectorId = sectorId,
            staticBatches = batches,
            dynamicObjects = dynamics.toList(),
            staticObjectCount = statics.size,
            bounds = sectorId.worldBounds(minY = minY, maxY = maxY + 4f)
        )
    }

    /**
     * Generates the continuous 100m x 100m ground terrain mesh for this sector:
     * - Flat urban sectors: ultra-light 2x2 quad slab (only 8 triangles!) at Y = 0.0m
     * - Countryside hill sectors (sx <= 1 && sz <= 1): smooth 20x20 heightfield mesh with grass/dirt/rock shading
     * - Coastal beach/ocean sectors (sz >= 4 && sx <= 4): smooth 16x16 sloped golden sand & seabed mesh
     */
    private fun buildSectorTerrainSurface(
        sectorId: SectorId,
        getBucket: (BatchKey) -> BatchAccumulator
    ) {
        val isCountryside = sectorId.sx <= 1 && sectorId.sz <= 1
        val isCoastal = sectorId.sz >= 4 && sectorId.sx <= 4

        if (!isCountryside && !isCoastal) {
            // Flat urban sector: lightweight tiled base ground at Y = 0.0m
            val tex = if (sectorId.sx == 0 && sectorId.sz in 2..3) TextureType.GRASS else TextureType.ASPHALT
            val r = if (tex == TextureType.GRASS) 0.78f else 0.76f
            val g = if (tex == TextureType.GRASS) 0.84f else 0.77f
            val b = if (tex == TextureType.GRASS) 0.72f else 0.80f
            val acc = getBucket(BatchKey(tex, lodTier = 0, isFoliage = false, castShadow = false))
            appendFlatQuad(
                acc = acc,
                minX = sectorId.minX, maxX = sectorId.maxX,
                minZ = sectorId.minZ, maxZ = sectorId.maxZ,
                y = 0f,
                uvScale = 16f,
                r = r, g = g, b = b
            )
            return
        }

        val divs = if (isCountryside) 18 else 14
        val step = SectorId.SECTOR_SIZE / divs
        val baseTex = if (isCountryside) TextureType.GRASS else TextureType.SAND
        val acc = getBucket(BatchKey(baseTex, lodTier = 0, isFoliage = false, castShadow = false))

        val baseVertIndex = acc.verts.size / CpuSectorBatch.FLOATS_PER_VERTEX
        val rowLen = divs + 1
        val uvDiv = if (isCountryside) 5.5f else 6.0f

        for (iz in 0..divs) {
            val wz = sectorId.minZ + iz * step
            for (ix in 0..divs) {
                val wx = sectorId.minX + ix * step
                val wy = terrain.sampleBaseTerrainHeight(wx, wz)
                val norm = terrain.sampleNormal(wx, wz)
                val surf = terrain.sampleSurfaceType(wx, wz)

                // Rich vertex-color blending for dirt roads, rocky hilltops, wet shoreline sand, and ocean bed!
                val (cr, cg, cb) = when {
                    isCountryside && surf == TerrainSurfaceType.DIRT -> Triple(0.68f, 0.56f, 0.40f)
                    isCountryside && surf == TerrainSurfaceType.ROCK -> Triple(0.62f, 0.62f, 0.64f)
                    isCountryside -> {
                        val elevTint = (wy / 12f).coerceIn(0f, 1f)
                        Triple(0.76f + elevTint * 0.10f, 0.90f - elevTint * 0.08f, 0.70f + elevTint * 0.06f)
                    }
                    surf == TerrainSurfaceType.WATER_BED -> Triple(0.46f, 0.54f, 0.58f)
                    wy < TerrainSystem.WATER_LEVEL + 0.35f -> Triple(0.78f, 0.72f, 0.56f) // damp shoreline sand
                    wz < 152f && wx < 104f -> Triple(0.72f, 0.74f, 0.76f) // transition into urban waterfront pavement
                    else -> Triple(0.96f, 0.90f, 0.76f) // bright warm beach sand
                }

                acc.verts.addVertex(
                    wx, wy, wz,
                    norm.x, norm.y, norm.z,
                    (wx - sectorId.minX) / uvDiv, (wz - sectorId.minZ) / uvDiv,
                    cr, cg, cb,
                    0f, 0.06f
                )
            }
        }

        for (iz in 0 until divs) {
            for (ix in 0 until divs) {
                val i00 = baseVertIndex + iz * rowLen + ix
                val i10 = i00 + 1
                val i01 = i00 + rowLen
                val i11 = i01 + 1
                acc.inds.addTri(i00, i01, i10)
                acc.inds.addTri(i10, i01, i11)
            }
        }
    }

    private fun appendFlatQuad(
        acc: BatchAccumulator,
        minX: Float, maxX: Float,
        minZ: Float, maxZ: Float,
        y: Float,
        uvScale: Float,
        r: Float, g: Float, b: Float
    ) {
        val base = acc.verts.size / CpuSectorBatch.FLOATS_PER_VERTEX
        acc.verts.addVertex(minX, y, maxZ, 0f, 1f, 0f, 0f, uvScale, r, g, b, 0f, 0.08f)
        acc.verts.addVertex(maxX, y, maxZ, 0f, 1f, 0f, uvScale, uvScale, r, g, b, 0f, 0.08f)
        acc.verts.addVertex(maxX, y, minZ, 0f, 1f, 0f, uvScale, 0f, r, g, b, 0f, 0.08f)
        acc.verts.addVertex(minX, y, minZ, 0f, 1f, 0f, 0f, 0f, r, g, b, 0f, 0.08f)
        acc.inds.addTri(base, base + 1, base + 2)
        acc.inds.addTri(base, base + 2, base + 3)
    }

    private fun appendObjectToBatch(obj: WorldRenderObject, acc: BatchAccumulator) {
        val template = UnitMeshTemplates.forType(obj.meshType)
        val base = acc.verts.size / CpuSectorBatch.FLOATS_PER_VERTEX

        val sx = obj.scale.x
        val sy = obj.scale.y
        val sz = obj.scale.z
        val cx = obj.center.x
        val cy = obj.center.y
        val cz = obj.center.z

        val rad = obj.rotationYDeg * (PI / 180.0)
        val cosR = cos(rad).toFloat()
        val sinR = sin(rad).toFloat()
        val hasRot = obj.rotationYDeg != 0f

        val tVerts = template.vertices
        var i = 0
        while (i < tVerts.size) {
            val lx = tVerts[i] * sx
            val ly = tVerts[i + 1] * sy
            val lz = tVerts[i + 2] * sz

            val lnx = tVerts[i + 3]
            val lny = tVerts[i + 4]
            val lnz = tVerts[i + 5]

            val u = tVerts[i + 6] * obj.uvScaleX
            val v = tVerts[i + 7] * obj.uvScaleY

            val wx: Float
            val wz: Float
            val wnx: Float
            val wnz: Float
            if (hasRot) {
                wx = cx + lx * cosR + lz * sinR
                wz = cz - lx * sinR + lz * cosR
                wnx = lnx * cosR + lnz * sinR
                wnz = -lnx * sinR + lnz * cosR
            } else {
                wx = cx + lx
                wz = cz + lz
                wnx = lnx
                wnz = lnz
            }
            val wy = cy + ly

            // Approximate non-uniform scale normal correction for sloped roofs/spheres
            val nLen = sqrt(wnx * wnx + lny * lny + wnz * wnz).coerceAtLeast(1e-5f)
            acc.verts.addVertex(
                wx, wy, wz,
                wnx / nLen, lny / nLen, wnz / nLen,
                u, v,
                obj.colorR, obj.colorG, obj.colorB,
                obj.emissive, obj.specularStrength
            )
            i += 8
        }

        val tInds = template.indices
        for (k in tInds.indices) {
            acc.inds.add(base + tInds[k])
        }
    }
}

/**
 * Pure Kotlin unit primitive mesh templates (pos3, norm3, uv2 = 8 floats/vert)
 * shared by CPU sector batching (no GL context needed — runs on background threads & JVM tests).
 */
private data class UnitMeshTemplate(val vertices: FloatArray, val indices: IntArray)

private object UnitMeshTemplates {
    private val box = buildUnitBox()
    private val cylinder = buildUnitCylinder(10)
    private val cone = buildUnitCone(10)
    private val plane = buildUnitPlane()
    private val wedgeRoof = buildUnitWedgeRoof()
    private val sphereCanopy = buildUnitSphereCanopy(8, 5)

    fun forType(type: MeshType): UnitMeshTemplate = when (type) {
        MeshType.BOX -> box
        MeshType.CYLINDER -> cylinder
        MeshType.CONE -> cone
        MeshType.PLANE -> plane
        MeshType.WEDGE_ROOF -> wedgeRoof
        MeshType.SPHERE_CANOPY -> sphereCanopy
    }

    private fun buildUnitBox(): UnitMeshTemplate {
        val h = 0.5f
        val v = floatArrayOf(
            // Front (+Z)
            -h, -h,  h,  0f, 0f, 1f,  0f, 1f,
             h, -h,  h,  0f, 0f, 1f,  1f, 1f,
             h,  h,  h,  0f, 0f, 1f,  1f, 0f,
            -h,  h,  h,  0f, 0f, 1f,  0f, 0f,
            // Back (-Z)
             h, -h, -h,  0f, 0f, -1f, 0f, 1f,
            -h, -h, -h,  0f, 0f, -1f, 1f, 1f,
            -h,  h, -h,  0f, 0f, -1f, 1f, 0f,
             h,  h, -h,  0f, 0f, -1f, 0f, 0f,
            // Left (-X)
            -h, -h, -h, -1f, 0f, 0f,  0f, 1f,
            -h, -h,  h, -1f, 0f, 0f,  1f, 1f,
            -h,  h,  h, -1f, 0f, 0f,  1f, 0f,
            -h,  h, -h, -1f, 0f, 0f,  0f, 0f,
            // Right (+X)
             h, -h,  h,  1f, 0f, 0f,  0f, 1f,
             h, -h, -h,  1f, 0f, 0f,  1f, 1f,
             h,  h, -h,  1f, 0f, 0f,  1f, 0f,
             h,  h,  h,  1f, 0f, 0f,  0f, 0f,
            // Top (+Y)
            -h,  h,  h,  0f, 1f, 0f,  0f, 1f,
             h,  h,  h,  0f, 1f, 0f,  1f, 1f,
             h,  h, -h,  0f, 1f, 0f,  1f, 0f,
            -h,  h, -h,  0f, 1f, 0f,  0f, 0f,
            // Bottom (-Y)
            -h, -h, -h,  0f, -1f, 0f, 0f, 1f,
             h, -h, -h,  0f, -1f, 0f, 1f, 1f,
             h, -h,  h,  0f, -1f, 0f, 1f, 0f,
            -h, -h,  h,  0f, -1f, 0f, 0f, 0f
        )
        val idx = IntArray(36)
        for (f in 0 until 6) {
            val vb = f * 4
            val ib = f * 6
            idx[ib] = vb; idx[ib + 1] = vb + 1; idx[ib + 2] = vb + 2
            idx[ib + 3] = vb; idx[ib + 4] = vb + 2; idx[ib + 5] = vb + 3
        }
        return UnitMeshTemplate(v, idx)
    }

    private fun buildUnitCylinder(segments: Int): UnitMeshTemplate {
        val verts = ArrayList<Float>()
        val inds = ArrayList<Int>()
        val r = 0.5f; val h = 0.5f
        for (i in 0..segments) {
            val a = (2.0 * PI * i / segments).toFloat()
            val cx = cos(a); val cz = sin(a); val u = i.toFloat() / segments
            verts.addAll(listOf(cx * r, -h, cz * r, cx, 0f, cz, u, 1f))
            verts.addAll(listOf(cx * r,  h, cz * r, cx, 0f, cz, u, 0f))
        }
        for (i in 0 until segments) {
            val b = i * 2
            inds.addAll(listOf(b, b + 2, b + 3, b, b + 3, b + 1))
        }
        val topCenter = verts.size / 8
        verts.addAll(listOf(0f, h, 0f, 0f, 1f, 0f, 0.5f, 0.5f))
        for (i in 0..segments) {
            val a = (2.0 * PI * i / segments).toFloat()
            val cx = cos(a); val cz = sin(a)
            verts.addAll(listOf(cx * r, h, cz * r, 0f, 1f, 0f, 0.5f + cx * 0.5f, 0.5f + cz * 0.5f))
        }
        for (i in 0 until segments) {
            inds.addAll(listOf(topCenter, topCenter + 1 + i + 1, topCenter + 1 + i))
        }
        return UnitMeshTemplate(verts.toFloatArray(), inds.toIntArray())
    }

    private fun buildUnitCone(segments: Int): UnitMeshTemplate {
        val verts = ArrayList<Float>()
        val inds = ArrayList<Int>()
        val r = 0.5f; val h = 0.5f
        for (i in 0..segments) {
            val a = (2.0 * PI * i / segments).toFloat()
            val cx = cos(a); val cz = sin(a); val u = i.toFloat() / segments
            val nx = cx * 0.85f; val ny = 0.52f; val nz = cz * 0.85f
            verts.addAll(listOf(cx * r, -h, cz * r, nx, ny, nz, u, 1f))
            verts.addAll(listOf(0f, h, 0f, nx, ny, nz, u, 0f))
        }
        for (i in 0 until segments) {
            val b = i * 2
            inds.addAll(listOf(b, b + 2, b + 1))
        }
        return UnitMeshTemplate(verts.toFloatArray(), inds.toIntArray())
    }

    private fun buildUnitPlane(): UnitMeshTemplate {
        val h = 0.5f
        val v = floatArrayOf(
            -h, 0f,  h, 0f, 1f, 0f, 0f, 1f,
             h, 0f,  h, 0f, 1f, 0f, 1f, 1f,
             h, 0f, -h, 0f, 1f, 0f, 1f, 0f,
            -h, 0f, -h, 0f, 1f, 0f, 0f, 0f
        )
        return UnitMeshTemplate(v, intArrayOf(0, 1, 2, 0, 2, 3))
    }

    /**
     * Pitched gable roof prism (ridge along X axis, sloping toward -Z and +Z).
     */
    private fun buildUnitWedgeRoof(): UnitMeshTemplate {
        val h = 0.5f
        val sn = 0.7071f
        val v = floatArrayOf(
            // South slope (+Z)
            -h, -h,  h,  0f, sn, sn,  0f, 1f,
             h, -h,  h,  0f, sn, sn,  1f, 1f,
             h,  h, 0f,  0f, sn, sn,  1f, 0f,
            -h,  h, 0f,  0f, sn, sn,  0f, 0f,
            // North slope (-Z)
             h, -h, -h,  0f, sn, -sn, 0f, 1f,
            -h, -h, -h,  0f, sn, -sn, 1f, 1f,
            -h,  h, 0f,  0f, sn, -sn, 1f, 0f,
             h,  h, 0f,  0f, sn, -sn, 0f, 0f,
            // West gable triangle (-X)
            -h, -h, -h, -1f, 0f, 0f,  0f, 1f,
            -h, -h,  h, -1f, 0f, 0f,  1f, 1f,
            -h,  h, 0f, -1f, 0f, 0f,  0.5f, 0f,
            // East gable triangle (+X)
             h, -h,  h,  1f, 0f, 0f,  0f, 1f,
             h, -h, -h,  1f, 0f, 0f,  1f, 1f,
             h,  h, 0f,  1f, 0f, 0f,  0.5f, 0f
        )
        val idx = intArrayOf(
            0, 1, 2, 0, 2, 3,
            4, 5, 6, 4, 6, 7,
            8, 9, 10,
            11, 12, 13
        )
        return UnitMeshTemplate(v, idx)
    }

    /**
     * Low-poly organic sphere canopy for broadleaf trees & foliage clusters (fast on mobile GPUs).
     */
    private fun buildUnitSphereCanopy(lonSegs: Int, latSegs: Int): UnitMeshTemplate {
        val verts = ArrayList<Float>()
        val inds = ArrayList<Int>()
        val r = 0.5f
        for (lat in 0..latSegs) {
            val theta = (PI * lat / latSegs).toFloat()
            val sinT = sin(theta)
            val cosT = cos(theta)
            for (lon in 0..lonSegs) {
                val phi = (2.0 * PI * lon / lonSegs).toFloat()
                val sinP = sin(phi)
                val cosP = cos(phi)
                val nx = sinT * cosP
                val ny = cosT
                val nz = sinT * sinP
                // Subtle organic crown perturbation so trees don't look like sterile geometric balls
                val puff = 1f + 0.08f * sin(phi * 3f + theta * 2f)
                verts.addAll(
                    listOf(
                        nx * r * puff, ny * r * puff, nz * r * puff,
                        nx, ny, nz,
                        lon.toFloat() / lonSegs, lat.toFloat() / latSegs
                    )
                )
            }
        }
        val ring = lonSegs + 1
        for (lat in 0 until latSegs) {
            for (lon in 0 until lonSegs) {
                val a = lat * ring + lon
                val b = a + ring
                inds.addAll(listOf(a, b, a + 1, a + 1, b, b + 1))
            }
        }
        return UnitMeshTemplate(verts.toFloatArray(), inds.toIntArray())
    }
}

private class FloatArrayBuilder(initialCapacity: Int) {
    private var buf = FloatArray(initialCapacity)
    var size: Int = 0
        private set

    fun addVertex(
        x: Float, y: Float, z: Float,
        nx: Float, ny: Float, nz: Float,
        u: Float, v: Float,
        r: Float, g: Float, b: Float,
        emissive: Float, spec: Float
    ) {
        ensureCapacity(size + 13)
        buf[size++] = x; buf[size++] = y; buf[size++] = z
        buf[size++] = nx; buf[size++] = ny; buf[size++] = nz
        buf[size++] = u; buf[size++] = v
        buf[size++] = r; buf[size++] = g; buf[size++] = b
        buf[size++] = emissive; buf[size++] = spec
    }

    private fun ensureCapacity(needed: Int) {
        if (needed <= buf.size) return
        buf = buf.copyOf(max(buf.size * 2, needed))
    }

    fun toFloatArray(): FloatArray = buf.copyOf(size)
}

private class IntArrayBuilder(initialCapacity: Int) {
    private var buf = IntArray(initialCapacity)
    var size: Int = 0
        private set

    fun add(v: Int) {
        ensureCapacity(size + 1)
        buf[size++] = v
    }

    fun addTri(a: Int, b: Int, c: Int) {
        ensureCapacity(size + 3)
        buf[size++] = a; buf[size++] = b; buf[size++] = c
    }

    private fun ensureCapacity(needed: Int) {
        if (needed <= buf.size) return
        buf = buf.copyOf(max(buf.size * 2, needed))
    }

    fun toIntArray(): IntArray = buf.copyOf(size)
}
