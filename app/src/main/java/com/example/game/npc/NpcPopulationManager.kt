package com.example.game.npc

import com.example.game.math.Vec3
import com.example.game.player.CharacterAppearance
import com.example.game.settings.QualityTier
import com.example.game.vehicle.VehicleInstance
import com.example.game.world.DistrictId
import kotlin.math.roundToInt

/**
 * Phase 3.1 Sector-Aware Object-Pooled Population Manager:
 * - Pre-allocates a fixed pool of MAX_POOL_SIZE = 56 NpcInstance slots (zero spawn/despawn GC churn)
 * - Maps Low / Medium / High / Ultra population presets to 10 / 20 / 35 / 50 active pedestrian budgets
 * - Modulates budget dynamically with Adaptive Performance scaling & current district density weight
 * - Gradually spawns & despawns NPCs as the player crosses the 36 world sectors
 */
class NpcPopulationManager(
    private val spawnManager: NpcSpawnManager,
    private val behaviorSystem: NpcBehaviorSystem,
    private val navSystem: NpcNavigationSystem,
    private val identityManager: NpcIdentityManager = NpcIdentityManager()
) {
    companion object {
        const val MAX_POOL_SIZE = 56
        const val DESPAWN_RADIUS_METERS = 138f
        const val MAX_SPAWNS_PER_STEP = 2
        const val MAX_DESPAWNS_PER_STEP = 2
    }

    val pool: List<NpcInstance> = List(MAX_POOL_SIZE) { NpcInstance(it) }

    var activeCount: Int = 0
        private set
    var currentTargetBudget: Int = 20
        private set

    private var spawnAccumulatorSec: Float = 0f

    fun computeTargetBudget(
        densityTier: QualityTier,
        currentDistrict: DistrictId,
        adaptiveMultiplier: Float,
        adaptiveEnabled: Boolean
    ): Int {
        val baseBudget = when (densityTier) {
            QualityTier.LOW -> 10
            QualityTier.MEDIUM -> 20
            QualityTier.HIGH -> 35
            QualityTier.ULTRA -> 50
        }
        // Countryside is naturally sparser than Sunset / Downtown while still alive
        val districtFactor = when (currentDistrict) {
            DistrictId.COUNTRYSIDE_HILLS -> 0.58f
            DistrictId.INDUSTRIAL_DISTRICT -> 0.78f
            DistrictId.RESIDENTIAL_NEIGHBORHOOD -> 0.85f
            DistrictId.COASTAL_WATERFRONT -> 0.95f
            DistrictId.DOWNTOWN_FINANCIAL, DistrictId.SUNSET_DISTRICT -> 1.0f
            DistrictId.GOVERNMENT_CIVIC, DistrictId.TRANSPORTATION_HUB -> 0.92f
        }
        val perfScale = if (adaptiveEnabled) adaptiveMultiplier.coerceIn(0.45f, 1.0f) else 1.0f
        return (baseBudget * districtFactor * perfScale).roundToInt().coerceIn(6, MAX_POOL_SIZE)
    }

    /**
     * Initial world population pass on session start/reset (populates surrounding sidewalks immediately).
     */
    fun populateInitial(
        playerPos: Vec3,
        cameraPos: Vec3,
        cameraYawDeg: Float,
        currentDistrict: DistrictId,
        densityTier: QualityTier,
        vehicles: List<VehicleInstance>,
        playerAppearance: CharacterAppearance?,
        persistedSeeds: List<PersistedNpcSeed> = emptyList(),
        persistedImportant: List<PersistedImportantNpcRecord> = emptyList()
    ) {
        clearAll()
        val target = computeTargetBudget(densityTier, currentDistrict, 1.0f, adaptiveEnabled = false)
        currentTargetBudget = target

        // First restore any persisted important local residents nearby
        for (imp in persistedImportant) {
            if (activeCount >= target) break
            val slot = findInactiveSlot() ?: break
            if (spawnManager.restoreImportantNpc(slot, imp, pool, vehicles, playerPos)) {
                slot.fadeAlpha = 1f
                behaviorSystem.requestNewDestination(slot)
                activeCount++
            }
        }

        // Next restore any notable greeted ambient NPCs nearby (skip any important NPC already restored above)
        for (seed in persistedSeeds) {
            if (activeCount >= target) break
            if (seed.identityId != null && identityManager.isIdentityActive(seed.identityId)) continue
            val slot = findInactiveSlot() ?: break
            if (spawnManager.restorePersistedNpc(slot, seed, pool, vehicles)) {
                slot.fadeAlpha = 1f
                behaviorSystem.requestNewDestination(slot)
                activeCount++
            }
        }

        // Fill remaining initial population across nearby walkable sidewalks & parks
        var guard = 0
        while (activeCount < target && guard < target * 3) {
            guard++
            val slot = findInactiveSlot() ?: break
            val minD = if (activeCount < 6) 11f else 18f
            if (spawnManager.trySpawnIntoSlot(
                    slot = slot,
                    activePool = pool,
                    playerPos = playerPos,
                    cameraPos = cameraPos,
                    cameraYawDeg = cameraYawDeg,
                    vehicles = vehicles,
                    playerAppearance = playerAppearance,
                    requireOffscreen = false,
                    minDistFromPlayer = minD,
                    maxDistFromPlayer = 112f
                )
            ) {
                slot.fadeAlpha = 1f
                behaviorSystem.requestNewDestination(slot)
                activeCount++
            }
        }
    }

    /**
     * Steady-state gradual population management executed smoothly every frame.
     */
    fun updatePopulation(
        dt: Float,
        playerPos: Vec3,
        cameraPos: Vec3,
        cameraYawDeg: Float,
        currentDistrict: DistrictId,
        densityTier: QualityTier,
        adaptiveMultiplier: Float,
        adaptiveEnabled: Boolean,
        vehicles: List<VehicleInstance>,
        playerAppearance: CharacterAppearance?
    ) {
        currentTargetBudget = computeTargetBudget(densityTier, currentDistrict, adaptiveMultiplier, adaptiveEnabled)
        spawnAccumulatorSec += dt
        if (spawnAccumulatorSec < 0.22f) return
        spawnAccumulatorSec = 0f

        // 1. Gradual despawn of far-away or over-budget offscreen NPCs
        var despawned = 0
        for (i in pool.indices) {
            if (despawned >= MAX_DESPAWNS_PER_STEP) break
            val npc = pool[i]
            if (!npc.active || npc.isInteractingWithPlayer) continue
            val farBeyond = npc.distanceToPlayer > DESPAWN_RADIUS_METERS
            val trimOverBudget = activeCount > currentTargetBudget &&
                (!npc.isInCameraFrustum || npc.distanceToPlayer > 78f)
            if (farBeyond || trimOverBudget) {
                if (npc.identity.isImportant) {
                    identityManager.recordImportantState(npc)
                }
                identityManager.releaseActiveIdentity(npc.identity)
                navSystem.clearQueuedRequest(npc.npcId)
                npc.deactivate()
                activeCount = (activeCount - 1).coerceAtLeast(0)
                despawned++
            }
        }

        // 2. Gradual offscreen spawning to replenish population around new player sectors
        var spawned = 0
        while (activeCount < currentTargetBudget && spawned < MAX_SPAWNS_PER_STEP) {
            val slot = findInactiveSlot() ?: break
            val ok = spawnManager.trySpawnIntoSlot(
                slot = slot,
                activePool = pool,
                playerPos = playerPos,
                cameraPos = cameraPos,
                cameraYawDeg = cameraYawDeg,
                vehicles = vehicles,
                playerAppearance = playerAppearance,
                requireOffscreen = true,
                minDistFromPlayer = 24f,
                maxDistFromPlayer = 118f
            )
            if (!ok) break
            behaviorSystem.requestNewDestination(slot)
            activeCount++
            spawned++
        }
    }

    fun clearAll() {
        for (i in pool.indices) {
            if (pool[i].active) {
                if (pool[i].identity.isImportant) {
                    identityManager.recordImportantState(pool[i])
                }
                navSystem.clearQueuedRequest(pool[i].npcId)
                pool[i].deactivate()
            }
        }
        identityManager.clearActiveTracking()
        for (act in navSystem.activityPoints) {
            act.clearOccupants()
        }
        activeCount = 0
    }

    fun findById(npcId: Int): NpcInstance? {
        for (i in pool.indices) {
            val n = pool[i]
            if (n.active && n.npcId == npcId) return n
        }
        return null
    }

    private fun findInactiveSlot(): NpcInstance? {
        for (i in pool.indices) {
            if (!pool[i].active) return pool[i]
        }
        return null
    }
}
