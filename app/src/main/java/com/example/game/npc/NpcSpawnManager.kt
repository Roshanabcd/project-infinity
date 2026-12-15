package com.example.game.npc

import com.example.game.math.Vec3
import com.example.game.physics.OrientedBoxCollider
import com.example.game.physics.PedestrianCollisionSpec
import com.example.game.physics.VehicleCollisionSpecs
import com.example.game.player.CharacterAppearance
import com.example.game.vehicle.VehicleInstance
import com.example.game.world.DistrictId
import com.example.game.world.WorldManager

/**
 * Phase 3.1 Safe Pedestrian Spawn & Validation Engine:
 * - Validates spawn points against buildings, deep water, vehicles, existing NPCs, and unsafe mid-road spots
 * - Prefers camera-offscreen spawns so pedestrians never visibly pop in front of the player
 * - Uses district-specific archetype weighting across all 8 districts
 */
class NpcSpawnManager(
    private val world: WorldManager,
    private val navSystem: NpcNavigationSystem,
    private val scheduleManager: NpcScheduleManager,
    private val lodManager: NpcLodManager,
    private val identityManager: NpcIdentityManager = NpcIdentityManager()
) {
    private var nextNpcId: Int = 1001
    private var spawnSeedCounter: Int = 31337
    private val spawnObbScratch = OrientedBoxCollider()

    /**
     * Attempts to spawn one validated pedestrian into [slot] around [playerPos].
     * When [requireOffscreen] is true (steady-state play), prefers points behind/beside the camera
     * or beyond 42m in front. When false (initial world load), populates nearby sidewalks cleanly.
     */
    fun trySpawnIntoSlot(
        slot: NpcInstance,
        activePool: List<NpcInstance>,
        playerPos: Vec3,
        cameraPos: Vec3,
        cameraYawDeg: Float,
        vehicles: List<VehicleInstance>,
        playerAppearance: CharacterAppearance?,
        requireOffscreen: Boolean,
        minDistFromPlayer: Float = 16f,
        maxDistFromPlayer: Float = 110f,
        forcedDistrict: DistrictId? = null
    ): Boolean {
        val candidates = if (forcedDistrict != null) {
            navSystem.getNodesInDistrict(forcedDistrict)
        } else {
            navSystem.nodes
        }
        if (candidates.isEmpty()) return false

        val minSq = minDistFromPlayer * minDistFromPlayer
        val maxSq = maxDistFromPlayer * maxDistFromPlayer
        val maxAttempts = 28

        for (attempt in 0 until maxAttempts) {
            spawnSeedCounter = (spawnSeedCounter * 1664525 + 1013904223)
            val idx = ((spawnSeedCounter ushr 8) and 0x7FFFFFFF) % candidates.size
            val node = candidates[idx]

            val dx = node.position.x - playerPos.x
            val dz = node.position.z - playerPos.z
            val distSq = dx * dx + dz * dz
            if (forcedDistrict == null && (distSq < minSq || distSq > maxSq)) continue

            // Never spawn inside deep water or middle of road surface
            if (world.terrain.isDeepWaterBlocked(node.position.x, node.position.z, node.position.y)) continue
            if (node.kind != PedNodeKind.BRIDGE_WALKWAY &&
                world.roadNetwork.isPointOnRoad(node.position.x, node.position.z, -0.35f)
            ) continue

            // Offscreen frustum preference during active gameplay
            if (requireOffscreen && !lodManager.isOutsideImmediateFrontView(
                    node.position.x, node.position.z, cameraPos, cameraYawDeg, minVisibleFrontDist = 42f
                )
            ) {
                continue
            }

            // Building collider check
            if (!navSystem.isCircleClearOfBuildings(node.position.x, node.position.z, node.position.y, 0.55f)) {
                continue
            }

            // Vehicle clearance check
            if (!isClearOfVehicles(node.position.x, node.position.z, vehicles)) continue

            // Existing NPC clearance check (prevent overlapping spawns)
            if (!isClearOfNpcs(node.position.x, node.position.z, activePool)) continue

            // Select district-appropriate identity (prioritize unspawned persistent local resident first)
            val district = node.district
            val roll = ((spawnSeedCounter ushr 12) and 0xFFFF) / 65536f
            val importantCandidate = identityManager.claimUnspawnedImportantForDistrict(district)
            val preset: NpcAppearancePreset
            val identity: NpcIdentityProfile
            val persistedGreeted: Int

            if (importantCandidate != null) {
                identity = importantCandidate
                preset = NpcAppearanceCatalog.presets.firstOrNull { it.presetId == importantCandidate.preferredPresetId }
                    ?: NpcAppearanceCatalog.pickPreset(importantCandidate.archetype, importantCandidate.generationSeed, playerAppearance)
                persistedGreeted = identityManager.getImportantRecord(importantCandidate.identityId)?.greetedCount ?: 0
            } else {
                val archetype = scheduleManager.pickArchetypeForDistrict(district, roll)
                preset = NpcAppearanceCatalog.pickPreset(archetype, spawnSeedCounter, playerAppearance)
                identity = identityManager.claimAmbientIdentity(
                    spawnSeed = spawnSeedCounter,
                    archetype = archetype,
                    district = district,
                    bodyPreset = preset.bodyPreset
                )
                persistedGreeted = 0
            }

            // Face along a connected sidewalk edge if available
            val edges = navSystem.getEdgesFrom(node.id)
            val initialYaw = if (edges.isNotEmpty()) {
                val targetNode = navSystem.nodes[edges[0].toNodeId]
                NpcNavigationSystem.yawTowardsDeg(node.position.x, node.position.z, targetNode.position.x, targetNode.position.z)
            } else {
                (roll * 360f)
            }

            val id = nextNpcId++
            slot.activate(
                id = id,
                spawnSeed = if (identity.isImportant) identity.generationSeed else spawnSeedCounter,
                appearance = preset,
                spawnPos = node.position,
                initialYawDeg = initialYaw,
                district = district,
                identityProfile = identity
            )
            slot.greetedPlayerCount = persistedGreeted
            return true
        }
        return false
    }

    /**
     * Restores a specific persisted notable ambient NPC safely at its last valid district/position,
     * regenerating its exact deterministic identity from its saved seed & district.
     */
    fun restorePersistedNpc(
        slot: NpcInstance,
        record: PersistedNpcSeed,
        activePool: List<NpcInstance>,
        vehicles: List<VehicleInstance>
    ): Boolean {
        val safePos = navSystem.validatePedestrianPoint(record.x, record.z, allowElevated = false)
            ?: navSystem.findNearestNode(record.x, record.z)?.position
            ?: return false
        if (!isClearOfVehicles(safePos.x, safePos.z, vehicles)) return false
        if (!isClearOfNpcs(safePos.x, safePos.z, activePool)) return false

        val preset = NpcAppearanceCatalog.presets.firstOrNull { it.presetId == record.presetId }
            ?: NpcAppearanceCatalog.presets[0]
        val district = record.homeDistrictName?.let { name ->
            DistrictId.entries.firstOrNull { it.name == name }
        } ?: world.getPrimaryDistrictAt(safePos.x, safePos.z)

        val identity = if (record.identityId != null && record.identityId.startsWith("imp_")) {
            identityManager.claimImportantById(record.identityId)
                ?: identityManager.claimAmbientIdentity(record.seed, preset.archetype, district, preset.bodyPreset)
        } else {
            identityManager.claimAmbientIdentity(record.seed, preset.archetype, district, preset.bodyPreset)
        }

        slot.activate(
            id = nextNpcId++,
            spawnSeed = record.seed,
            appearance = preset,
            spawnPos = safePos,
            initialYawDeg = record.yawDeg,
            district = district,
            identityProfile = identity
        )
        slot.greetedPlayerCount = record.greetedCount
        return true
    }

    /**
     * Restores a persisted important resident cleanly near its last known valid position (or home anchor).
     */
    fun restoreImportantNpc(
        slot: NpcInstance,
        record: PersistedImportantNpcRecord,
        activePool: List<NpcInstance>,
        vehicles: List<VehicleInstance>,
        playerPos: Vec3,
        maxDistFromPlayer: Float = 125f
    ): Boolean {
        val dx = record.x - playerPos.x
        val dz = record.z - playerPos.z
        if (dx * dx + dz * dz > maxDistFromPlayer * maxDistFromPlayer) return false

        val identity = identityManager.claimImportantById(record.identityId) ?: return false
        val safePos = navSystem.validatePedestrianPoint(record.x, record.z, allowElevated = false)
            ?: identity.anchorPosition?.let { navSystem.findNearestNode(it.x, it.z)?.position }
            ?: navSystem.findNearestNode(record.x, record.z)?.position
        if (safePos == null || !isClearOfVehicles(safePos.x, safePos.z, vehicles) || !isClearOfNpcs(safePos.x, safePos.z, activePool)) {
            identityManager.releaseActiveIdentity(identity)
            return false
        }

        val preset = NpcAppearanceCatalog.presets.firstOrNull { it.presetId == record.presetId }
            ?: NpcAppearanceCatalog.presets.firstOrNull { it.presetId == identity.preferredPresetId }
            ?: NpcAppearanceCatalog.presets[0]

        slot.activate(
            id = nextNpcId++,
            spawnSeed = identity.generationSeed,
            appearance = preset,
            spawnPos = safePos,
            initialYawDeg = record.yawDeg,
            district = identity.homeDistrict,
            identityProfile = identity
        )
        slot.greetedPlayerCount = record.greetedCount
        return true
    }

    private fun isClearOfVehicles(x: Float, z: Float, vehicles: List<VehicleInstance>): Boolean {
        val margin = PedestrianCollisionSpec.DEFAULT.pedestrianRadiusMeters +
            PedestrianCollisionSpec.DEFAULT.safeSpawnVehicleMarginMeters
        for (i in vehicles.indices) {
            val v = vehicles[i]
            val profile = VehicleCollisionSpecs.forCategory(v.category)
            val broadR = profile.halfLength + profile.halfWidth + margin + 0.35f
            val dx = x - v.position.x
            val dz = z - v.position.z
            if (dx * dx + dz * dz > broadR * broadR) continue
            VehicleCollisionSpecs.buildCollider(v, spawnObbScratch)
            if (spawnObbScratch.intersectsCircleXZ(x, z, margin)) return false
        }
        return true
    }

    private fun isClearOfNpcs(x: Float, z: Float, pool: List<NpcInstance>): Boolean {
        val minDist = PedestrianCollisionSpec.DEFAULT.safeSpawnNpcMinDistMeters
        val minDistSq = minDist * minDist
        for (i in pool.indices) {
            val other = pool[i]
            if (!other.active) continue
            val dx = x - other.x
            val dz = z - other.z
            if (dx * dx + dz * dz < minDistSq) return false
        }
        return true
    }
}
