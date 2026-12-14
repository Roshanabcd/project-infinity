package com.example

import com.example.game.math.Vec3
import com.example.game.npc.NpcArchetype
import com.example.game.npc.NpcBehaviorState
import com.example.game.npc.NpcDialogueEngine
import com.example.game.npc.NpcEmotion
import com.example.game.npc.NpcIdentityCatalog
import com.example.game.npc.NpcIdentityProfile
import com.example.game.npc.NpcIdentityTier
import com.example.game.npc.NpcManager
import com.example.game.npc.NpcMemoryEventType
import com.example.game.npc.NpcMemoryManager
import com.example.game.npc.NpcMemoryRecord
import com.example.game.npc.NpcMemoryTopics
import com.example.game.npc.NpcPerceptionSnapshot
import com.example.game.npc.NpcPersistenceManager
import com.example.game.npc.NpcPersonalityTraits
import com.example.game.npc.NpcRelationshipMetrics
import com.example.game.npc.NpcRelationshipTier
import com.example.game.player.AnimationState
import com.example.game.player.BodyPreset
import com.example.game.settings.GameSettings
import com.example.game.world.DistrictId
import com.example.game.world.WorldManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * Phase 3.3.4 Focused JVM Verification Suite:
 * - Bounded NPC memory storage & LRU eviction (protecting all 16 persistent residents)
 * - Four-axis relationship progression (friendship, trust, respect, hostility) with personality modulation
 * - Persistent memory & relationship state across simulated game restarts + Schema v1/v2 -> v3 migration
 * - Returning NPC recognition across dialogue, emotions, ambient behavior, and apology repair
 * - Offline-only compliance (zero network permissions)
 */
class Phase334NpcMemoryAndRelationshipsTest {

    private fun testIdentity(
        id: String,
        name: String,
        important: Boolean,
        personality: NpcPersonalityTraits,
        district: DistrictId = DistrictId.SUNSET_DISTRICT
    ): NpcIdentityProfile = NpcIdentityProfile(
        identityId = id,
        tier = if (important) NpcIdentityTier.PERSISTENT_IMPORTANT else NpcIdentityTier.AMBIENT_DETERMINISTIC,
        fullName = name,
        occupation = "Local Specialist",
        backgroundSummary = "Resident of ${district.displayName}.",
        homeDistrict = district,
        archetype = NpcArchetype.CASUAL_PEDESTRIAN,
        bodyPreset = BodyPreset.FEMALE,
        personality = personality,
        generationSeed = id.hashCode()
    )

    @Test
    fun testRelationshipMetricsClampingAndTierProgression() {
        val dirty = NpcRelationshipMetrics(
            friendship = Float.NaN,
            trust = 180f,
            respect = -25f,
            hostility = Float.POSITIVE_INFINITY
        ).normalized()
        assertEquals(20f, dirty.friendship, 0.001f)
        assertEquals(100f, dirty.trust, 0.001f)
        assertEquals(0f, dirty.respect, 0.001f)
        assertEquals(0f, dirty.hostility, 0.001f)

        assertEquals(NpcRelationshipTier.STRANGER, NpcRelationshipMetrics.NEUTRAL.deriveTier(0))
        assertEquals(NpcRelationshipTier.ACQUAINTANCE, NpcRelationshipMetrics(28f, 30f, 30f, 2f).deriveTier(1))
        assertEquals(NpcRelationshipTier.FRIENDLY, NpcRelationshipMetrics(48f, 44f, 40f, 4f).deriveTier(3))
        assertEquals(NpcRelationshipTier.TRUSTED_ALLY, NpcRelationshipMetrics(72f, 68f, 60f, 0f).deriveTier(6))
        assertEquals(NpcRelationshipTier.WARY, NpcRelationshipMetrics(20f, 22f, 20f, 32f).deriveTier(2))
        assertEquals(NpcRelationshipTier.HOSTILE, NpcRelationshipMetrics(10f, 8f, 10f, 64f).deriveTier(2))
    }

    @Test
    fun testPersonalityDependentRelationshipProgression() {
        val warmNpc = testIdentity(
            id = "test_warm",
            name = "Maya Warm",
            important = false,
            personality = NpcPersonalityTraits(friendliness = 0.92f, confidence = 0.70f, patience = 0.88f, aggression = 0.10f)
        )
        val bluntNpc = testIdentity(
            id = "test_blunt",
            name = "Julian Blunt",
            important = false,
            personality = NpcPersonalityTraits(friendliness = 0.18f, confidence = 0.88f, patience = 0.22f, aggression = 0.84f)
        )
        val cautiousNpc = testIdentity(
            id = "test_cautious",
            name = "Nadia Cautious",
            important = false,
            personality = NpcPersonalityTraits(friendliness = 0.55f, confidence = 0.18f, patience = 0.65f, aggression = 0.15f)
        )

        val mem = NpcMemoryManager()
        val warmBase = mem.getSnapshot(warmNpc).metrics
        val bluntBase = mem.getSnapshot(bluntNpc).metrics
        val cautiousBase = mem.getSnapshot(cautiousNpc).metrics

        // Identical WARM_EXCHANGE grows friendship significantly more for warm NPC than blunt NPC
        val warmAfterChat = mem.recordInteraction(warmNpc, NpcMemoryEventType.WARM_EXCHANGE, "Sunset District").metrics
        val bluntAfterChat = mem.recordInteraction(bluntNpc, NpcMemoryEventType.WARM_EXCHANGE, "Downtown Financial").metrics
        val warmFriendGain = warmAfterChat.friendship - warmBase.friendship
        val bluntFriendGain = bluntAfterChat.friendship - bluntBase.friendship
        assertTrue(
            "Warm NPC should gain much more friendship from warm chat ($warmFriendGain vs $bluntFriendGain)",
            warmFriendGain > bluntFriendGain + 3.0f
        )

        // Identical DIRECT_EXCHANGE grows respect significantly more for blunt NPC than warm NPC
        val warmAfterDirect = mem.recordInteraction(warmNpc, NpcMemoryEventType.DIRECT_EXCHANGE, "Sunset District").metrics
        val bluntAfterDirect = mem.recordInteraction(bluntNpc, NpcMemoryEventType.DIRECT_EXCHANGE, "Downtown Financial").metrics
        val warmRespectGain = warmAfterDirect.respect - warmAfterChat.respect
        val bluntRespectGain = bluntAfterDirect.respect - bluntAfterChat.respect
        assertTrue(
            "Blunt NPC should gain more respect from direct exchange ($bluntRespectGain vs $warmRespectGain)",
            bluntRespectGain > warmRespectGain + 4.0f
        )

        // Identical VEHICLE_HORN_STARTLE spikes hostility more on blunt NPC and drops trust more on cautious NPC
        val bluntAfterHorn = mem.recordInteraction(bluntNpc, NpcMemoryEventType.VEHICLE_HORN_STARTLE, "Downtown Financial").metrics
        val warmAfterHorn = mem.recordInteraction(warmNpc, NpcMemoryEventType.VEHICLE_HORN_STARTLE, "Sunset District").metrics
        val cautiousAfterHorn = mem.recordInteraction(cautiousNpc, NpcMemoryEventType.VEHICLE_HORN_STARTLE, "Coastal Waterfront").metrics

        val bluntHostilityDelta = bluntAfterHorn.hostility - bluntAfterDirect.hostility
        val warmHostilityDelta = warmAfterHorn.hostility - warmAfterDirect.hostility
        val cautiousTrustDrop = cautiousBase.trust - cautiousAfterHorn.trust
        val bluntTrustDrop = bluntAfterDirect.trust - bluntAfterHorn.trust

        assertTrue(
            "Blunt/aggressive NPC should gain more hostility from horn ($bluntHostilityDelta vs $warmHostilityDelta)",
            bluntHostilityDelta > warmHostilityDelta + 8.0f
        )
        assertTrue(
            "Low-confidence cautious NPC should lose more trust from horn startle ($cautiousTrustDrop vs $bluntTrustDrop)",
            cautiousTrustDrop > bluntTrustDrop + 2.0f
        )

        // Apology reduces hostility more sharply for patient/warm NPC than impatient/aggressive NPC
        val warmHostilePre = mem.recordInteraction(warmNpc, NpcMemoryEventType.VEHICLE_IMPACT, "Sunset District").metrics.hostility
        val bluntHostilePre = mem.recordInteraction(bluntNpc, NpcMemoryEventType.VEHICLE_IMPACT, "Downtown Financial").metrics.hostility
        val warmHostilePost = mem.recordInteraction(warmNpc, NpcMemoryEventType.APOLOGY_ACCEPTED, "Sunset District").metrics.hostility
        val bluntHostilePost = mem.recordInteraction(bluntNpc, NpcMemoryEventType.APOLOGY_ACCEPTED, "Downtown Financial").metrics.hostility
        assertTrue(
            "Patient/warm NPC should forgive faster on apology (${warmHostilePre - warmHostilePost} vs ${bluntHostilePre - bluntHostilePost})",
            (warmHostilePre - warmHostilePost) > (bluntHostilePre - bluntHostilePost) + 6.0f
        )
    }

    @Test
    fun testBoundedMemoryStorageLruEvictionAndImportantProtection() {
        val mem = NpcMemoryManager()

        // Record interactions for all 16 persistent important residents
        for (imp in NpcIdentityCatalog.importantResidents) {
            mem.recordInteraction(imp, NpcMemoryEventType.SHARED_INTRODUCTION, imp.homeDistrict.displayName)
        }
        assertEquals(16, mem.importantMemoryCount)

        // Flood with 150 unique ambient pedestrians
        for (i in 0 until 150) {
            val amb = testIdentity(
                id = "amb_flood_$i",
                name = "Pedestrian $i",
                important = false,
                personality = NpcPersonalityTraits.NEUTRAL
            )
            mem.recordInteraction(amb, NpcMemoryEventType.CONVERSATION_GREETED, "Sunset District")
        }

        // Strict mobile memory bounds enforced
        assertEquals(NpcMemoryManager.MAX_AMBIENT_MEMORIES, mem.ambientMemoryCount)
        assertEquals(16, mem.importantMemoryCount)
        assertEquals(16 + NpcMemoryManager.MAX_AMBIENT_MEMORIES, mem.totalMemoryCount)

        // Oldest ambient records were evicted; most recent ambient records retained
        assertNull("Oldest ambient record should be evicted by LRU", mem.getRecord("amb_flood_0"))
        assertNotNull("Most recent ambient record must be retained", mem.getRecord("amb_flood_149"))

        // Every single persistent important resident survived the ambient flood untouched
        for (imp in NpcIdentityCatalog.importantResidents) {
            assertTrue(
                "Important resident ${imp.identityId} must never be evicted by ambient LRU",
                mem.recognizesPlayer(imp.identityId)
            )
        }

        // Per-NPC recent event ring buffer strictly capped at MAX_RECENT_EVENTS_PER_NPC (6)
        val maya = NpcIdentityCatalog.importantResidents.first()
        repeat(20) {
            mem.recordInteraction(maya, NpcMemoryEventType.WARM_EXCHANGE, "Sunset District")
        }
        val mayaRecord = mem.getRecord(maya.identityId)
        assertNotNull(mayaRecord)
        assertEquals(NpcMemoryRecord.MAX_RECENT_EVENTS, mayaRecord!!.recentEvents.size)
        assertEquals(21, mayaRecord.totalInteractions)
    }

    @Test
    fun testMemoryPersistenceAcrossSimulatedRestartsAndSchemaV1V2Migration() {
        val tmpDir = Files.createTempDirectory("infinity_p334_persist").toFile()
        try {
            val world = WorldManager()
            val settings = GameSettings()
            val startPos = Vec3(10f, 0f, 18f)

            val npcManagerA = NpcManager(world, filesDir = tmpDir, enableAudioHardware = false)
            npcManagerA.initializeWorldPopulation(
                playerPos = startPos,
                cameraPos = startPos,
                cameraYawDeg = 0f,
                settings = settings,
                vehicles = emptyList(),
                playerAppearance = null,
                restorePersisted = false
            )

            val maya = NpcIdentityCatalog.importantResidents.first { it.identityId == "imp_sunset_maya_solis" }
            val julian = NpcIdentityCatalog.importantResidents.first { it.identityId == "imp_downtown_julian_vance" }
            val ambient = testIdentity("amb_sunset_persist_42", "Alex Morales", false, NpcPersonalityTraits.NEUTRAL)

            // Build distinct persistent histories before simulated restart
            npcManagerA.memoryManager.recordInteraction(maya, NpcMemoryEventType.CONVERSATION_GREETED, "Sunset District", incrementConversationCount = true)
            npcManagerA.memoryManager.recordInteraction(maya, NpcMemoryEventType.SHARED_INTRODUCTION, "Sunset District")
            npcManagerA.memoryManager.recordInteraction(maya, NpcMemoryEventType.DISCUSSED_WORK, "Sunset District")
            npcManagerA.memoryManager.recordInteraction(maya, NpcMemoryEventType.WARM_EXCHANGE, "Sunset District")
            npcManagerA.memoryManager.recordInteraction(maya, NpcMemoryEventType.WARM_EXCHANGE, "Sunset District")

            npcManagerA.memoryManager.recordInteraction(julian, NpcMemoryEventType.VEHICLE_IMPACT, "Downtown Financial")
            npcManagerA.memoryManager.recordInteraction(ambient, NpcMemoryEventType.GAVE_DIRECTIONS, "Sunset District", incrementConversationCount = true)

            val mayaBefore = npcManagerA.memoryManager.getSnapshot(maya)
            val julianBefore = npcManagerA.memoryManager.getSnapshot(julian)
            assertTrue(npcManagerA.saveNotableState())

            // Simulate full app restart with fresh NpcManager reading from same filesDir
            val npcManagerB = NpcManager(world, filesDir = tmpDir, enableAudioHardware = false)
            npcManagerB.initializeWorldPopulation(
                playerPos = startPos,
                cameraPos = startPos,
                cameraYawDeg = 0f,
                settings = settings,
                vehicles = emptyList(),
                playerAppearance = null,
                restorePersisted = true
            )

            val mayaAfter = npcManagerB.memoryManager.getSnapshot(maya)
            val julianAfter = npcManagerB.memoryManager.getSnapshot(julian)
            val ambientAfter = npcManagerB.memoryManager.getSnapshot(ambient)

            assertTrue("Maya must recognize player after restart", mayaAfter.recognizedPlayer)
            assertEquals(mayaBefore.tier, mayaAfter.tier)
            assertEquals(mayaBefore.metrics.friendship, mayaAfter.metrics.friendship, 0.01f)
            assertEquals(mayaBefore.metrics.trust, mayaAfter.metrics.trust, 0.01f)
            assertEquals(mayaBefore.conversationCount, mayaAfter.conversationCount)
            assertTrue(mayaAfter.hasDiscussed(NpcMemoryTopics.INTRO))
            assertTrue(mayaAfter.hasDiscussed(NpcMemoryTopics.WORK))

            assertTrue("Julian must remember negative incident after restart", julianAfter.recognizedPlayer)
            assertTrue(julianAfter.hasUnresolvedIncident)
            assertEquals(NpcRelationshipTier.HOSTILE, julianAfter.tier)
            assertEquals(julianBefore.metrics.hostility, julianAfter.metrics.hostility, 0.01f)

            assertTrue("Ambient NPC memory must persist across restarts", ambientAfter.recognizedPlayer)
            assertTrue(ambientAfter.hasDiscussed(NpcMemoryTopics.DIRECTIONS))

            // Verify legacy Schema v1 file migrates cleanly without errors
            val legacyV1 = """
                {
                  "schemaVersion": 1,
                  "savedAtEpochMs": 1700000000000,
                  "notableNpcs": [
                    {"presetId":"shop_f_apron","seed":777,"x":12.0,"z":20.0,"yawDeg":45.0,"greetedCount":2}
                  ]
                }
            """.trimIndent()
            File(tmpDir, "npc_state.json").writeText(legacyV1, Charsets.UTF_8)
            val persistence = NpcPersistenceManager(tmpDir)
            val v1Bundle = persistence.loadStateBundle()
            assertEquals(1, v1Bundle.schemaVersion)
            assertEquals(1, v1Bundle.notableNpcs.size)
            assertTrue(v1Bundle.memories.isEmpty())

            // Verify legacy Schema v2 file migrates cleanly without errors
            val legacyV2 = """
                {
                  "schemaVersion": 2,
                  "savedAtEpochMs": 1700000000000,
                  "importantNpcs": [
                    {"identityId":"imp_sunset_maya_solis","presetId":"shop_f_apron","x":11.0,"z":19.0,"yawDeg":10.0,"greetedCount":3,"friendliness":0.9,"confidence":0.7,"patience":0.85,"aggression":0.1}
                  ],
                  "notableNpcs": []
                }
            """.trimIndent()
            File(tmpDir, "npc_state.json").writeText(legacyV2, Charsets.UTF_8)
            val v2Bundle = persistence.loadStateBundle()
            assertEquals(2, v2Bundle.schemaVersion)
            assertEquals(1, v2Bundle.importantNpcs.size)
            assertTrue(v2Bundle.memories.isEmpty())
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    @Test
    fun testReturningNpcRecognitionAcrossDialogueAndTopics() {
        val world = WorldManager()
        val settings = GameSettings()
        val npcManager = NpcManager(world, filesDir = null, enableAudioHardware = false)
        val maya = NpcIdentityCatalog.importantResidents.first { it.identityId == "imp_sunset_maya_solis" }

        val slot = npcManager.populationManager.pool[0]
        val playerPos = Vec3(10f, 0f, 18f)
        slot.activate(
            id = 501,
            spawnSeed = 999,
            appearance = com.example.game.npc.NpcAppearanceCatalog.presets[0],
            spawnPos = Vec3(10f, 0f, 19.6f),
            initialYawDeg = 180f,
            district = DistrictId.SUNSET_DISTRICT,
            identityProfile = maya
        )

        // First meeting: stranger
        npcManager.interactionSystem.update(npcManager.populationManager.pool, playerPos, playerInVehicle = false)
        val firstPrompt = npcManager.interactionSystem.currentPrompt
        assertNotNull(firstPrompt)
        assertFalse("First encounter prompt must not claim recognition yet", firstPrompt!!.recognizedPlayer)
        assertEquals(NpcRelationshipTier.STRANGER, firstPrompt.relationshipTier)

        val firstSession = npcManager.interactWithNearbyNpc(playerPos, settings)
        assertNotNull(firstSession)
        assertFalse(firstSession!!.recognizedPlayer)
        val firstGreetingLine = firstSession.message

        // Converse through Intro -> Occupation -> Warm follow-up -> Farewell
        val introSess = npcManager.selectDialogueOption(playerPos, NpcDialogueEngine.OPTION_INTRODUCE, settings)
        assertNotNull(introSess)
        val occSess = npcManager.selectDialogueOption(playerPos, NpcDialogueEngine.OPTION_OCCUPATION, settings)
        assertNotNull(occSess)
        val warmSess = npcManager.selectDialogueOption(playerPos, NpcDialogueEngine.OPTION_FOLLOWUP_WARM, settings)
        assertNotNull(warmSess)
        assertTrue(
            "Positive dialogue should grow Maya's friendship & tier",
            warmSess!!.relationshipTier.isPositive()
        )
        npcManager.endInteraction()

        // Second meeting: returning NPC recognizes player, recalls discussed topics & offers catching-up option
        npcManager.interactionSystem.update(npcManager.populationManager.pool, playerPos, playerInVehicle = false)
        val returnPrompt = npcManager.interactionSystem.currentPrompt
        assertNotNull(returnPrompt)
        assertTrue("Returning prompt should recognize player", returnPrompt!!.recognizedPlayer)
        assertTrue("Returning prompt tier should reflect friendship", returnPrompt.relationshipTier.isPositive())

        val returnSession = npcManager.interactWithNearbyNpc(playerPos, settings)
        assertNotNull(returnSession)
        assertTrue("Returning dialogue session must flag recognizedPlayer", returnSession!!.recognizedPlayer)
        assertTrue("Returning dialogue must surface memory cue", returnSession.memoryCue.isNotEmpty())
        assertNotEquals(
            "Returning NPC opening must differ from first-time stranger opening",
            firstGreetingLine,
            returnSession.message
        )
        assertTrue(
            "Returning NPC who already shared intro should advance opening option to occupation/catch-up",
            returnSession.options.any { it.id == NpcDialogueEngine.OPTION_OCCUPATION }
        )
    }

    @Test
    fun testNegativeGameplayBehaviorRecognitionAndApologyRepair() {
        val world = WorldManager()
        val settings = GameSettings()
        val npcManager = NpcManager(world, filesDir = null, enableAudioHardware = false)
        val resident = NpcIdentityCatalog.importantResidents.first { it.identityId == "imp_downtown_julian_vance" }

        val npc = npcManager.populationManager.pool[0]
        val playerPos = Vec3(10f, 0f, 18f)
        npc.activate(
            id = 601,
            spawnSeed = 601,
            appearance = com.example.game.npc.NpcAppearanceCatalog.presets[0],
            spawnPos = Vec3(10f, 0f, 19.6f),
            initialYawDeg = 180f,
            district = DistrictId.DOWNTOWN_FINANCIAL,
            identityProfile = resident
        )

        // Autonomous traffic horn (fromPlayer = false) must NOT penalize player's relationship
        val aiHornPerc = NpcPerceptionSnapshot().apply {
            playerDist = 12f
            hornHeardRecently = true
            hornFromPlayer = false
            hornOriginX = 14f
            hornOriginZ = 20f
        }
        npcManager.behaviorSystem.tickAi(npc, 0.05f, 1f, playerPos, aiHornPerc, emptyList())
        assertFalse(
            "Autonomous traffic horn must not create player memory incident",
            npcManager.memoryManager.recognizesPlayer(resident.identityId)
        )

        // Player-caused vehicle impact triggers immediate negative memory & HOSTILE tier
        npc.reactionCooldownSec = 0f
        npc.memoryEventCooldownSec = 0f
        npc.transitionState(NpcBehaviorState.RECOVER_IMPACT, 1.2f)
        npc.impactRecoveryTimerSec = 1.2f
        val impactPerc = NpcPerceptionSnapshot().apply {
            playerDist = 2.5f
            playerInVehicle = true
        }
        npcManager.behaviorSystem.tickAi(npc, 0.05f, 2f, playerPos, impactPerc, emptyList())

        val afterImpact = npcManager.memoryManager.getSnapshot(resident)
        assertTrue("NPC must remember player impact", afterImpact.recognizedPlayer)
        assertTrue("Impact must create unresolved negative incident", afterImpact.hasUnresolvedIncident)
        assertEquals(NpcRelationshipTier.HOSTILE, afterImpact.tier)
        val hostilityBeforeApology = afterImpact.metrics.hostility

        // Return on foot after recovery and talk -> hostile recognition + ANGER + Apologize option
        npc.transitionState(NpcBehaviorState.STAND, 4f)
        npcManager.interactionSystem.update(npcManager.populationManager.pool, playerPos, playerInVehicle = false)
        val hostileSession = npcManager.interactWithNearbyNpc(playerPos, settings)
        assertNotNull(hostileSession)
        assertTrue(hostileSession!!.recognizedPlayer)
        assertEquals(NpcRelationshipTier.HOSTILE, hostileSession.relationshipTier)
        assertEquals(NpcEmotion.ANGER, hostileSession.emotion)
        assertTrue(
            "Hostile/wary opening must offer player an apology option",
            hostileSession.options.any { it.id == NpcDialogueEngine.OPTION_APOLOGIZE }
        )

        // Select apologize -> hostility drops, trust rises
        val trustBeforeApology = afterImpact.metrics.trust
        val afterApologySession = npcManager.selectDialogueOption(playerPos, NpcDialogueEngine.OPTION_APOLOGIZE, settings)
        assertNotNull(afterApologySession)
        val afterApologySnap = npcManager.memoryManager.getSnapshot(resident)
        assertTrue(
            "Apology must noticeably reduce hostility ($hostilityBeforeApology -> ${afterApologySnap.metrics.hostility})",
            afterApologySnap.metrics.hostility < hostilityBeforeApology - 8f
        )
        assertTrue(
            "Apology must begin restoring trust ($trustBeforeApology -> ${afterApologySnap.metrics.trust})",
            afterApologySnap.metrics.trust > trustBeforeApology + 4f
        )
    }

    @Test
    fun testAmbientBehaviorReactsToRelationshipTier() {
        val world = WorldManager()
        val npcManager = NpcManager(world, filesDir = null, enableAudioHardware = false)

        val neutralTraits = NpcPersonalityTraits(friendliness = 0.50f, confidence = 0.50f, patience = 0.50f, aggression = 0.30f)
        val allyId = testIdentity("amb_ally_test", "Sam Ally", false, neutralTraits)
        val hostileId = testIdentity("amb_hostile_test", "Sam Hostile", false, neutralTraits)

        // Elevate ally to TRUSTED_ALLY and push hostile to HOSTILE
        repeat(8) {
            npcManager.memoryManager.recordInteraction(allyId, NpcMemoryEventType.WARM_EXCHANGE, "Sunset District")
        }
        repeat(2) {
            npcManager.memoryManager.recordInteraction(hostileId, NpcMemoryEventType.VEHICLE_IMPACT, "Sunset District")
        }
        assertEquals(NpcRelationshipTier.TRUSTED_ALLY, npcManager.memoryManager.getSnapshot(allyId).tier)
        assertEquals(NpcRelationshipTier.HOSTILE, npcManager.memoryManager.getSnapshot(hostileId).tier)

        val playerPos = Vec3(0f, 0f, 0f)
        val calmPerc = NpcPerceptionSnapshot().apply {
            playerDist = 2.6f
            playerInVehicle = false
        }

        val allyNpc = npcManager.populationManager.pool[0]
        allyNpc.activate(701, 701, com.example.game.npc.NpcAppearanceCatalog.presets[0], Vec3(0f, 0f, 2.6f), 180f, DistrictId.SUNSET_DISTRICT, allyId)
        allyNpc.transitionState(NpcBehaviorState.STAND, 4f)
        npcManager.behaviorSystem.tickAi(allyNpc, 0.05f, 1f, playerPos, calmPerc, emptyList())
        assertEquals("Trusted ally should greet player with HAPPINESS", NpcEmotion.HAPPINESS, allyNpc.emotionState.emotion)

        val hostileNpc = npcManager.populationManager.pool[1]
        hostileNpc.activate(702, 702, com.example.game.npc.NpcAppearanceCatalog.presets[0], Vec3(0f, 0f, 2.6f), 180f, DistrictId.SUNSET_DISTRICT, hostileId)
        hostileNpc.transitionState(NpcBehaviorState.STAND, 4f)
        npcManager.behaviorSystem.tickAi(hostileNpc, 0.05f, 1f, playerPos, calmPerc, emptyList())
        assertEquals("Hostile NPC should react to player approach with ANGER", NpcEmotion.ANGER, hostileNpc.emotionState.emotion)
        assertNotEquals("Hostile NPC must never wave warmly at player", AnimationState.NPC_WAVE, hostileNpc.animState)
    }

    @Test
    fun testOfflineOnlyComplianceZeroNetworkPermission() {
        val manifestCandidates = listOf(
            File("src/main/AndroidManifest.xml"),
            File("app/src/main/AndroidManifest.xml")
        )
        val manifest = manifestCandidates.firstOrNull { it.exists() }
        assertNotNull("AndroidManifest.xml must exist", manifest)
        val raw = manifest!!.readText(Charsets.UTF_8)
        assertFalse(
            "Phase 3.3.4 must remain 100% offline with zero INTERNET permission",
            raw.contains("android.permission.INTERNET")
        )
    }
}
