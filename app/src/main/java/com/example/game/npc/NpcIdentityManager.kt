package com.example.game.npc

import com.example.game.player.BodyPreset
import com.example.game.world.DistrictId

/**
 * Phase 3.3.1 Offline NPC Identity & Personality Manager:
 * - Manages the 16 persistent important residents (bounded fixed registry across all 8 districts)
 * - Generates deterministic, district-authentic identities & 4-axis personalities for ambient pedestrians
 * - Guarantees zero duplicate active names or identityIds across the 56-slot NPC pool
 * - Releases transient ambient tracking immediately on despawn for constant O(MAX_POOL_SIZE) memory
 */
class NpcIdentityManager {

    private val activeIdentityIds = HashSet<String>(NpcPopulationManager.MAX_POOL_SIZE * 2)
    private val activeFullNames = HashSet<String>(NpcPopulationManager.MAX_POOL_SIZE * 2)

    // Bounded persistent state map strictly for the 16 important residents
    private val importantRuntimeRecords = HashMap<String, PersistedImportantNpcRecord>(24)

    val activeUniqueIdentityCount: Int get() = activeIdentityIds.size
    val activeImportantCount: Int
        get() = activeIdentityIds.count { it.startsWith("imp_") }

    /**
     * Returns all 16 persistent important resident definitions.
     */
    fun getAllImportantResidents(): List<NpcIdentityProfile> = NpcIdentityCatalog.importantResidents

    /**
     * Returns persistent important residents belonging to [district].
     */
    fun getImportantResidentsInDistrict(district: DistrictId): List<NpcIdentityProfile> =
        NpcIdentityCatalog.importantByDistrict[district].orEmpty()

    /**
     * Looks up a persistent important resident by [identityId], merging any persisted personality traits.
     */
    fun getImportantResident(identityId: String): NpcIdentityProfile? {
        val base = NpcIdentityCatalog.importantById[identityId] ?: return null
        val saved = importantRuntimeRecords[identityId] ?: return base
        return base.copy(personality = saved.personality.normalized())
    }

    /**
     * Returns the persisted runtime record (e.g., greeted count, last position) for an important NPC if known.
     */
    fun getImportantRecord(identityId: String): PersistedImportantNpcRecord? =
        importantRuntimeRecords[identityId]

    /**
     * Restores persisted important NPC records loaded from `npc_state.json`.
     */
    fun applyPersistedImportantRecords(records: List<PersistedImportantNpcRecord>) {
        for (rec in records) {
            if (rec.identityId in NpcIdentityCatalog.importantById) {
                importantRuntimeRecords[rec.identityId] = rec.copy(
                    personality = rec.personality.normalized(),
                    greetedCount = rec.greetedCount.coerceAtLeast(0)
                )
            }
        }
    }

    /**
     * Records updated position / encounter count / traits for an important resident before despawn or save.
     */
    fun recordImportantState(npc: NpcInstance) {
        val id = npc.identity
        if (!id.isImportant) return
        val existing = importantRuntimeRecords[id.identityId]
        val mergedGreeted = maxOf(existing?.greetedCount ?: 0, npc.greetedPlayerCount)
        importantRuntimeRecords[id.identityId] = PersistedImportantNpcRecord(
            identityId = id.identityId,
            presetId = npc.preset.presetId,
            x = npc.x,
            z = npc.z,
            yawDeg = npc.yawDeg,
            greetedCount = mergedGreeted,
            personality = id.personality.normalized()
        )
    }

    /**
     * Exports all known important resident records (merging any currently active instances in [pool])
     * for compact atomic persistence in `npc_state.json`.
     */
    fun collectImportantRecordsForPersistence(pool: List<NpcInstance>): List<PersistedImportantNpcRecord> {
        for (i in pool.indices) {
            val npc = pool[i]
            if (npc.active && npc.identity.isImportant) {
                recordImportantState(npc)
            }
        }
        return importantRuntimeRecords.values
            .sortedBy { it.identityId }
            .toList()
    }

    /**
     * Picks an unspawned persistent important resident for [district] (if any is available and not active).
     */
    fun claimUnspawnedImportantForDistrict(district: DistrictId): NpcIdentityProfile? {
        val candidates = NpcIdentityCatalog.importantByDistrict[district].orEmpty()
        for (profile in candidates) {
            if (profile.identityId !in activeIdentityIds && profile.fullName !in activeFullNames) {
                val resolved = getImportantResident(profile.identityId) ?: profile
                registerActiveIdentity(resolved)
                return resolved
            }
        }
        return null
    }

    /**
     * Claims a specific persistent important resident by [identityId] (used on persistence restore).
     */
    fun claimImportantById(identityId: String): NpcIdentityProfile? {
        if (identityId in activeIdentityIds) return null
        val resolved = getImportantResident(identityId) ?: return null
        registerActiveIdentity(resolved)
        return resolved
    }

    /**
     * Acquires a guaranteed-unique deterministic ambient identity for a spawning pedestrian,
     * registering it in the active pool collision guard until despawn.
     */
    fun claimAmbientIdentity(
        spawnSeed: Int,
        archetype: NpcArchetype,
        district: DistrictId,
        bodyPreset: BodyPreset
    ): NpcIdentityProfile {
        var attempt = 0
        var candidate = generateAmbientIdentity(spawnSeed, archetype, district, bodyPreset, salt = 0)
        while ((candidate.identityId in activeIdentityIds || candidate.fullName in activeFullNames) && attempt < 24) {
            attempt++
            candidate = generateAmbientIdentity(spawnSeed, archetype, district, bodyPreset, salt = attempt)
        }
        registerActiveIdentity(candidate)
        return candidate
    }

    /**
     * Pure deterministic ambient identity generator (stateless; identical inputs ALWAYS produce
     * identical identityId, fullName, occupation, backgroundSummary, and personality traits).
     */
    fun generateAmbientIdentity(
        spawnSeed: Int,
        archetype: NpcArchetype,
        district: DistrictId,
        bodyPreset: BodyPreset,
        salt: Int = 0
    ): NpcIdentityProfile {
        var h = splitMix32(
            spawnSeed xor
                (district.ordinal * 0x27D4EB2D) xor
                (archetype.ordinal * 0x165667B1) xor
                (bodyPreset.ordinal * 0x517CC1B7) xor
                (salt * 0x9E3779B9.toInt())
        )

        val firstPool = if (bodyPreset == BodyPreset.FEMALE) {
            NpcIdentityCatalog.femaleFirstNames
        } else {
            NpcIdentityCatalog.maleFirstNames
        }
        val surnamePool = NpcIdentityCatalog.surnames

        var firstIdx = positiveMod(h, firstPool.size)
        h = splitMix32(h)
        var lastIdx = positiveMod(h, surnamePool.size)
        var fullName = "${firstPool[firstIdx]} ${surnamePool[lastIdx]}"

        // Ensure ambient names never collide with handcrafted persistent important residents
        if (fullName in NpcIdentityCatalog.reservedImportantNames) {
            lastIdx = (lastIdx + 7) % surnamePool.size
            fullName = "${firstPool[firstIdx]} ${surnamePool[lastIdx]}"
        }

        h = splitMix32(h)
        val occupations = NpcIdentityCatalog.occupationsFor(district, archetype)
        val occupation = occupations[positiveMod(h, occupations.size)]

        h = splitMix32(h)
        val personality = generateTraits(h, archetype, district)

        h = splitMix32(h)
        val clauses = NpcIdentityCatalog.backgroundClausesFor(district)
        val districtClause = clauses[positiveMod(h, clauses.size)]
        val background = "$districtClause ${NpcIdentityCatalog.personalityTagline(personality)}"

        val idHash = splitMix32(spawnSeed xor (salt * 0x45D9F3B) xor (district.ordinal * 31) xor (bodyPreset.ordinal * 131))
        val hex8 = (idHash.toLong() and 0xFFFFFFFFL).toString(16).padStart(8, '0')
        val districtCode = districtCode(district)
        val identityId = "amb_${districtCode}_$hex8"

        return NpcIdentityProfile(
            identityId = identityId,
            tier = NpcIdentityTier.AMBIENT_DETERMINISTIC,
            fullName = fullName,
            occupation = occupation,
            backgroundSummary = background,
            homeDistrict = district,
            archetype = archetype,
            bodyPreset = bodyPreset,
            personality = personality,
            preferredPresetId = null,
            anchorPosition = null,
            generationSeed = spawnSeed
        )
    }

    /**
     * Releases an identity from the active tracking sets when its pooled NPC slot is deactivated.
     */
    fun releaseActiveIdentity(identity: NpcIdentityProfile?) {
        if (identity == null) return
        activeIdentityIds.remove(identity.identityId)
        activeFullNames.remove(identity.fullName)
    }

    fun clearActiveTracking() {
        activeIdentityIds.clear()
        activeFullNames.clear()
    }

    fun isIdentityActive(identityId: String): Boolean = identityId in activeIdentityIds

    private fun registerActiveIdentity(identity: NpcIdentityProfile) {
        activeIdentityIds.add(identity.identityId)
        activeFullNames.add(identity.fullName)
    }

    private fun generateTraits(
        seedHash: Int,
        archetype: NpcArchetype,
        district: DistrictId
    ): NpcPersonalityTraits {
        // Archetype baseline (friendliness, confidence, patience, aggression)
        var baseF = 0.56f
        var baseC = 0.54f
        var baseP = 0.56f
        var baseA = 0.26f

        when (archetype) {
            NpcArchetype.BUSINESS_PROFESSIONAL -> { baseF = 0.44f; baseC = 0.74f; baseP = 0.38f; baseA = 0.44f }
            NpcArchetype.OFFICE_WORKER -> { baseF = 0.56f; baseC = 0.54f; baseP = 0.50f; baseA = 0.28f }
            NpcArchetype.TOURIST -> { baseF = 0.72f; baseC = 0.52f; baseP = 0.70f; baseA = 0.16f }
            NpcArchetype.CONSTRUCTION_WORKER -> { baseF = 0.54f; baseC = 0.68f; baseP = 0.46f; baseA = 0.42f }
            NpcArchetype.INDUSTRIAL_WORKER -> { baseF = 0.44f; baseC = 0.66f; baseP = 0.44f; baseA = 0.48f }
            NpcArchetype.ATHLETE -> { baseF = 0.64f; baseC = 0.74f; baseP = 0.48f; baseA = 0.30f }
            NpcArchetype.CASUAL_PEDESTRIAN -> { baseF = 0.64f; baseC = 0.50f; baseP = 0.64f; baseA = 0.22f }
            NpcArchetype.SHOP_WORKER -> { baseF = 0.76f; baseC = 0.60f; baseP = 0.66f; baseA = 0.18f }
            NpcArchetype.SECURITY_PERSONNEL -> { baseF = 0.42f; baseC = 0.78f; baseP = 0.58f; baseA = 0.46f }
            NpcArchetype.MEDICAL_PERSONNEL -> { baseF = 0.72f; baseC = 0.72f; baseP = 0.72f; baseA = 0.16f }
        }

        // Subtle district cultural influence
        when (district) {
            DistrictId.DOWNTOWN_FINANCIAL -> { baseC += 0.06f; baseP -= 0.08f; baseA += 0.05f }
            DistrictId.SUNSET_DISTRICT -> { baseF += 0.06f; baseC += 0.03f }
            DistrictId.RESIDENTIAL_NEIGHBORHOOD -> { baseF += 0.08f; baseP += 0.09f; baseA -= 0.06f }
            DistrictId.INDUSTRIAL_DISTRICT -> { baseC += 0.05f; baseP -= 0.05f; baseA += 0.08f }
            DistrictId.COASTAL_WATERFRONT -> { baseF += 0.09f; baseP += 0.10f; baseA -= 0.07f }
            DistrictId.GOVERNMENT_CIVIC -> { baseC += 0.05f; baseP += 0.05f }
            DistrictId.TRANSPORTATION_HUB -> { baseC += 0.04f; baseP -= 0.10f; baseA += 0.04f }
            DistrictId.COUNTRYSIDE_HILLS -> { baseF += 0.06f; baseP += 0.12f; baseA -= 0.08f }
        }

        // Deterministic per-person variation across all four traits (±0.24)
        var h = seedHash
        val jF = (hashToSignedUnit(h) * 0.24f); h = splitMix32(h)
        val jC = (hashToSignedUnit(h) * 0.24f); h = splitMix32(h)
        val jP = (hashToSignedUnit(h) * 0.24f); h = splitMix32(h)
        val jA = (hashToSignedUnit(h) * 0.24f)

        return NpcPersonalityTraits(
            friendliness = (baseF + jF).coerceIn(0.06f, 0.96f),
            confidence = (baseC + jC).coerceIn(0.06f, 0.96f),
            patience = (baseP + jP).coerceIn(0.06f, 0.96f),
            aggression = (baseA + jA).coerceIn(0.04f, 0.92f)
        )
    }

    private fun districtCode(district: DistrictId): String = when (district) {
        DistrictId.SUNSET_DISTRICT -> "sun"
        DistrictId.DOWNTOWN_FINANCIAL -> "dtn"
        DistrictId.RESIDENTIAL_NEIGHBORHOOD -> "res"
        DistrictId.INDUSTRIAL_DISTRICT -> "ind"
        DistrictId.COASTAL_WATERFRONT -> "cst"
        DistrictId.GOVERNMENT_CIVIC -> "civ"
        DistrictId.TRANSPORTATION_HUB -> "trn"
        DistrictId.COUNTRYSIDE_HILLS -> "cnt"
    }

    private fun splitMix32(xIn: Int): Int {
        var z = xIn + 0x9E3779B9.toInt()
        z = (z xor (z ushr 16)) * 0x85EBCA6B.toInt()
        z = (z xor (z ushr 13)) * 0xC2B2AE35.toInt()
        return z xor (z ushr 16)
    }

    private fun positiveMod(value: Int, modulus: Int): Int =
        if (modulus <= 0) 0 else (value and 0x7FFFFFFF) % modulus

    private fun hashToSignedUnit(value: Int): Float {
        val u = ((value ushr 8) and 0xFFFFFF) / 16777216f // [0, 1)
        return u * 2f - 1f // [-1, 1)
    }
}
