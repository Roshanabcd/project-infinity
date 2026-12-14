package com.example.game.npc

import com.example.game.future.NpcDailyRoutineProvider
import com.example.game.math.Vec3
import com.example.game.world.DistrictId
import kotlin.math.sqrt

/**
 * Phase 3.1 Ambient Activity & Destination Selector (with clean Phase 3.4 NpcDailyRoutineProvider hook).
 * Picks believable district-appropriate destinations and ambient activity points while enforcing
 * occupancy capacity so multiple NPCs never stack onto the same bench seat or shop window spot.
 */
class NpcScheduleManager(
    private val navSystem: NpcNavigationSystem,
    var dailyRoutineProvider: NpcDailyRoutineProvider? = null
) {

    /**
     * Selects either an available local ambient activity point or a nearby walkable sidewalk/park/trail node.
     * Reserves the activity point immediately when chosen.
     */
    fun chooseNextGoal(npc: NpcInstance): Vec3? {
        // Release any previous reservation cleanly
        npc.reservedActivity?.release(npc.npcId)
        npc.reservedActivity = null

        // Activity probability modulated by archetype & personality (patient/friendly citizens stop more often)
        val personality = npc.identity.personality
        val baseActivityChance = when (npc.preset.archetype) {
            NpcArchetype.ATHLETE -> 0.25f
            NpcArchetype.TOURIST, NpcArchetype.SHOP_WORKER -> 0.58f
            NpcArchetype.CONSTRUCTION_WORKER, NpcArchetype.INDUSTRIAL_WORKER -> 0.55f
            else -> 0.44f
        }
        val activityChance = (baseActivityChance +
            (personality.clampedPatience - 0.5f) * 0.20f +
            (personality.clampedFriendliness - 0.5f) * 0.10f).coerceIn(0.15f, 0.78f)

        if (npc.nextRand01() < activityChance) {
            val pickedActivity = pickActivityPointFor(npc)
            if (pickedActivity != null && pickedActivity.reserve(npc.npcId)) {
                npc.reservedActivity = pickedActivity
                return pickedActivity.approachPosition
            }
        }

        return pickWalkableNodeDestination(npc)
    }

    private fun pickActivityPointFor(npc: NpcInstance): NpcActivityPoint? {
        val local = navSystem.getActivitiesInDistrict(npc.homeDistrict)
        val candidates = if (local.isNotEmpty()) local else navSystem.activityPoints
        if (candidates.isEmpty()) return null

        val personality = npc.identity.personality
        var best: NpcActivityPoint? = null
        var bestScore = Float.NEGATIVE_INFINITY

        for (i in candidates.indices) {
            val pt = candidates[i]
            if (!pt.hasCapacity()) continue
            if (pt.id == npc.lastActivityId) continue
            val dx = pt.position.x - npc.x
            val dz = pt.position.z - npc.z
            val dist = sqrt(dx * dx + dz * dz)
            if (dist < 6f || dist > 115f) continue

            val affinity = activityAffinityScore(npc.preset.archetype, pt.activityType) +
                personalityActivityBias(personality, pt.activityType)
            val distScore = 1f - (dist / 120f).coerceIn(0f, 1f)
            val jitter = npc.nextRand01() * 0.65f
            val score = affinity + distScore * 0.5f + jitter
            if (score > bestScore) {
                bestScore = score
                best = pt
            }
        }
        return best
    }

    private fun personalityActivityBias(p: NpcPersonalityTraits, type: NpcActivityType): Float = when (type) {
        NpcActivityType.SOCIAL_CHAT -> (p.clampedFriendliness - 0.5f) * 0.85f - p.clampedAggression * 0.30f
        NpcActivityType.BENCH_SIT, NpcActivityType.WATERFRONT_GAZE -> (p.clampedPatience - 0.5f) * 0.70f
        NpcActivityType.PARK_JOG -> (p.clampedConfidence - 0.5f) * 0.45f
        NpcActivityType.PLAZA_STAND, NpcActivityType.SHOP_WINDOW -> (p.clampedFriendliness - 0.5f) * 0.35f
        else -> 0f
    }

    private fun pickWalkableNodeDestination(npc: NpcInstance): Vec3? {
        val districtNodes = navSystem.getNodesInDistrict(npc.homeDistrict)
        val pool = if (districtNodes.size >= 4) districtNodes else navSystem.nodes
        if (pool.isEmpty()) return null

        var bestNode: PedNavNode? = null
        val tries = 10
        for (t in 0 until tries) {
            val idx = (npc.nextRand01() * pool.size).toInt().coerceIn(0, pool.lastIndex)
            val cand = pool[idx]
            val dx = cand.position.x - npc.x
            val dz = cand.position.z - npc.z
            val dist = sqrt(dx * dx + dz * dz)
            if (dist in 16f..110f) {
                bestNode = cand
                break
            }
            if (bestNode == null && dist > 8f) {
                bestNode = cand
            }
        }
        return bestNode?.position
    }

    private fun activityAffinityScore(archetype: NpcArchetype, type: NpcActivityType): Float {
        return when (archetype) {
            NpcArchetype.BUSINESS_PROFESSIONAL, NpcArchetype.OFFICE_WORKER -> when (type) {
                NpcActivityType.PLAZA_STAND, NpcActivityType.BUS_STOP_WAIT, NpcActivityType.SOCIAL_CHAT -> 1.2f
                NpcActivityType.SHOP_WINDOW, NpcActivityType.BENCH_SIT -> 0.8f
                else -> 0.3f
            }
            NpcArchetype.TOURIST -> when (type) {
                NpcActivityType.WATERFRONT_GAZE, NpcActivityType.SHOP_WINDOW, NpcActivityType.PARK_STROLL -> 1.35f
                NpcActivityType.PLAZA_STAND, NpcActivityType.BENCH_SIT -> 0.9f
                else -> 0.25f
            }
            NpcArchetype.CONSTRUCTION_WORKER, NpcArchetype.INDUSTRIAL_WORKER -> when (type) {
                NpcActivityType.WAREHOUSE_WORK, NpcActivityType.FUEL_STATION_WAIT -> 1.4f
                NpcActivityType.BUS_STOP_WAIT, NpcActivityType.BENCH_SIT -> 0.7f
                else -> 0.2f
            }
            NpcArchetype.ATHLETE -> when (type) {
                NpcActivityType.PARK_JOG, NpcActivityType.PARK_STROLL, NpcActivityType.WATERFRONT_GAZE -> 1.45f
                NpcActivityType.BENCH_SIT -> 0.6f
                else -> 0.15f
            }
            NpcArchetype.SHOP_WORKER -> when (type) {
                NpcActivityType.SHOP_WINDOW, NpcActivityType.SOCIAL_CHAT, NpcActivityType.PLAZA_STAND -> 1.3f
                else -> 0.4f
            }
            NpcArchetype.SECURITY_PERSONNEL -> when (type) {
                NpcActivityType.PLAZA_STAND, NpcActivityType.BUS_STOP_WAIT, NpcActivityType.FUEL_STATION_WAIT -> 1.25f
                else -> 0.4f
            }
            NpcArchetype.MEDICAL_PERSONNEL -> when (type) {
                NpcActivityType.BUS_STOP_WAIT, NpcActivityType.BENCH_SIT, NpcActivityType.PLAZA_STAND -> 1.2f
                else -> 0.4f
            }
            NpcArchetype.CASUAL_PEDESTRIAN -> when (type) {
                NpcActivityType.BENCH_SIT, NpcActivityType.PARK_STROLL, NpcActivityType.SHOP_WINDOW, NpcActivityType.SOCIAL_CHAT -> 1.1f
                else -> 0.65f
            }
        }
    }

    /**
     * District-weighted archetype selection table covering all 8 districts of the 600m city.
     */
    fun pickArchetypeForDistrict(district: DistrictId, roll01: Float): NpcArchetype {
        val r = roll01.coerceIn(0f, 0.9999f)
        return when (district) {
            DistrictId.DOWNTOWN_FINANCIAL -> when {
                r < 0.34f -> NpcArchetype.BUSINESS_PROFESSIONAL
                r < 0.64f -> NpcArchetype.OFFICE_WORKER
                r < 0.78f -> NpcArchetype.SHOP_WORKER
                r < 0.90f -> NpcArchetype.CASUAL_PEDESTRIAN
                else -> NpcArchetype.SECURITY_PERSONNEL
            }
            DistrictId.SUNSET_DISTRICT -> when {
                r < 0.22f -> NpcArchetype.CASUAL_PEDESTRIAN
                r < 0.38f -> NpcArchetype.ATHLETE
                r < 0.54f -> NpcArchetype.SHOP_WORKER
                r < 0.70f -> NpcArchetype.OFFICE_WORKER
                r < 0.85f -> NpcArchetype.TOURIST
                else -> NpcArchetype.BUSINESS_PROFESSIONAL
            }
            DistrictId.RESIDENTIAL_NEIGHBORHOOD -> when {
                r < 0.45f -> NpcArchetype.CASUAL_PEDESTRIAN
                r < 0.68f -> NpcArchetype.ATHLETE
                r < 0.84f -> NpcArchetype.OFFICE_WORKER
                else -> NpcArchetype.SHOP_WORKER
            }
            DistrictId.INDUSTRIAL_DISTRICT -> when {
                r < 0.48f -> NpcArchetype.INDUSTRIAL_WORKER
                r < 0.82f -> NpcArchetype.CONSTRUCTION_WORKER
                r < 0.92f -> NpcArchetype.SECURITY_PERSONNEL
                else -> NpcArchetype.CASUAL_PEDESTRIAN
            }
            DistrictId.COASTAL_WATERFRONT -> when {
                r < 0.44f -> NpcArchetype.TOURIST
                r < 0.70f -> NpcArchetype.ATHLETE
                r < 0.88f -> NpcArchetype.CASUAL_PEDESTRIAN
                else -> NpcArchetype.SHOP_WORKER
            }
            DistrictId.GOVERNMENT_CIVIC -> when {
                r < 0.30f -> NpcArchetype.MEDICAL_PERSONNEL
                r < 0.56f -> NpcArchetype.SECURITY_PERSONNEL
                r < 0.78f -> NpcArchetype.BUSINESS_PROFESSIONAL
                else -> NpcArchetype.OFFICE_WORKER
            }
            DistrictId.TRANSPORTATION_HUB -> when {
                r < 0.32f -> NpcArchetype.OFFICE_WORKER
                r < 0.56f -> NpcArchetype.TOURIST
                r < 0.74f -> NpcArchetype.CONSTRUCTION_WORKER
                r < 0.88f -> NpcArchetype.SECURITY_PERSONNEL
                else -> NpcArchetype.CASUAL_PEDESTRIAN
            }
            DistrictId.COUNTRYSIDE_HILLS -> when {
                r < 0.42f -> NpcArchetype.TOURIST
                r < 0.74f -> NpcArchetype.ATHLETE
                else -> NpcArchetype.CASUAL_PEDESTRIAN
            }
        }
    }
}
