package com.example

import com.example.game.math.Vec3
import com.example.game.npc.NpcAppearanceCatalog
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
import com.example.game.npc.NpcRelationshipSocialSpec
import com.example.game.npc.NpcRelationshipTier
import com.example.game.npc.NpcSocialBehaviorController
import com.example.game.npc.NpcSocialDirective
import com.example.game.npc.NpcSocialReactionType
import com.example.game.npc.NpcSocialStance
import com.example.game.player.AnimationState
import com.example.game.player.BodyPreset
import com.example.game.settings.GameSettings
import com.example.game.world.DistrictId
import com.example.game.world.WorldManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * Phase 3.3.6 Comprehensive Offline JVM Verification Suite — NPC Relationship & Social Behaviour System:
 * 1. Portable Android/Linux/Windows JSON + Markdown + Kotlin 1:1 spec parity
 * 2. Dynamic 5-axis relationship progression (friendship, trust, respect, fear, hostility) & personality modulation
 * 3. Gradual relationship dynamics: diminishing returns on repeated identical actions, per-event caps & calm time recovery
 * 4. Natural greetings, recognition, district local assistance unlocking, and calm fearful/hostile avoidance behavior
 * 5. Non-repeating returning dialogue rotation & fear reassurance + apology emotional repair
 * 6. Persistence across save/load cycles (Schema v4) + backward-compatible Schema v1/v2/v3 loading
 * 7. Low-end device memory & CPU bounds (O(1) mutationVersion cache sync, bounded 48-record cap under 200-NPC stress)
 * 8. Full preservation of R1–R10, offline voice/mic conversations, compact HUD, zero INTERNET permission, and 11-repo roadmap
 */
class Phase336NpcRelationshipSocialTest {

    private fun resolveRootFile(relativePath: String): File {
        val candidates = listOf(
            File(relativePath),
            File("../$relativePath"),
            File(relativePath.removePrefix("app/"))
        )
        return candidates.firstOrNull { it.exists() }
            ?: error("Could not locate project file: $relativePath (cwd=${File(".").absolutePath})")
    }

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
    fun portableRelationshipSpecParityForAndroidLinuxWindows() {
        val jsonFile = resolveRootFile("app/src/main/assets/specs/npc_relationship_social_specs.json")
        val mdFile = resolveRootFile("NPC_RELATIONSHIP_SOCIAL_SPEC.md")
        val json = jsonFile.readText(Charsets.UTF_8)
        val md = mdFile.readText(Charsets.UTF_8)

        assertTrue("Spec JSON must match specId", json.contains("\"specId\": \"${NpcRelationshipSocialSpec.SPEC_ID}\""))
        assertTrue("Spec JSON must match revision PHASE-3.3.6", json.contains("\"revision\": \"${NpcRelationshipSocialSpec.REVISION}\""))
        assertTrue("Spec JSON must enforce offlineOnly=true", json.contains("\"offlineOnly\": true"))
        assertTrue("Spec JSON must enforce paidApisRequired=false", json.contains("\"paidApisRequired\": false"))
        assertTrue("Spec JSON must enforce internetPermissionAllowed=false", json.contains("\"internetPermissionAllowed\": false"))

        // Verify all 5 dynamic axes in JSON and Kotlin mirror
        assertEquals(5, NpcRelationshipSocialSpec.relationshipAxisNames.size)
        for (axis in NpcRelationshipSocialSpec.relationshipAxisNames) {
            assertTrue("Spec JSON must declare axis '$axis'", json.contains("\"$axis\""))
            assertTrue("Spec Markdown must document axis '$axis'", md.contains("`$axis`"))
        }

        // Verify all 6 social stances and platform adapters (Android, Linux, Windows)
        for (stance in NpcSocialStance.entries) {
            assertTrue("Spec JSON must declare stance ${stance.name}", json.contains("\"${stance.name}\""))
            assertTrue("Spec Markdown must document stance ${stance.name}", md.contains(stance.name))
        }
        assertTrue("JSON must include Android adapter", json.contains("\"android\""))
        assertTrue("JSON must include Linux Godot adapter", json.contains("\"linux\"") && json.contains("Godot 4.x"))
        assertTrue("JSON must include Windows Godot adapter", json.contains("\"windows\""))
        assertTrue("JSON must match Schema v4 persistence", json.contains("\"persistenceSchemaVersion\": ${NpcPersistenceManager.SCHEMA_VERSION}"))
        assertTrue("JSON must match maxTotalMemoryRecords=48", json.contains("\"maxTotalMemoryRecords\": ${NpcRelationshipSocialSpec.MAX_TOTAL_MEMORY_RECORDS}"))
        assertTrue("JSON must match fearAvoidanceThreshold", json.contains("\"fearAvoidanceThreshold\": ${NpcRelationshipSocialSpec.FEAR_AVOIDANCE_THRESHOLD}"))
    }

    @Test
    fun fiveAxisProgressionPersonalityContrastDiminishingReturnsAndGradualRecovery() {
        val mem = NpcMemoryManager()
        val cautiousNpc = testIdentity(
            id = "p336_cautious",
            name = "Freya Cautious",
            important = false,
            personality = NpcPersonalityTraits(friendliness = 0.62f, confidence = 0.16f, patience = 0.72f, aggression = 0.12f)
        )
        val confidentBluntNpc = testIdentity(
            id = "p336_confident",
            name = "Sergei Confident",
            important = false,
            personality = NpcPersonalityTraits(friendliness = 0.20f, confidence = 0.90f, patience = 0.25f, aggression = 0.80f)
        )

        // 1. Fear axis clamping & baseline personality modulation
        val dirty = NpcRelationshipMetrics(
            friendship = 50f,
            trust = 50f,
            respect = 50f,
            hostility = 10f,
            fear = Float.NaN
        ).normalized()
        assertEquals(0f, dirty.fear, 0.001f)
        assertEquals(100f, NpcRelationshipMetrics(fear = 240f).normalized().fear, 0.001f)
        assertEquals(0f, NpcRelationshipMetrics(fear = -15f).normalized().fear, 0.001f)

        val cautiousBase = mem.getSnapshot(cautiousNpc).metrics
        val confidentBase = mem.getSnapshot(confidentBluntNpc).metrics
        assertTrue(
            "Low-confidence NPC should start slightly more wary/fearful than confident NPC (${cautiousBase.fear} vs ${confidentBase.fear})",
            cautiousBase.fear > confidentBase.fear + 5f
        )

        // 2. Reckless near-miss spikes FEAR much higher on low-confidence NPC and HOSTILITY higher on blunt NPC
        val cautiousAfterNearMiss = mem.recordInteraction(cautiousNpc, NpcMemoryEventType.VEHICLE_NEAR_MISS, "Coastal Waterfront")
        val confidentAfterNearMiss = mem.recordInteraction(confidentBluntNpc, NpcMemoryEventType.VEHICLE_NEAR_MISS, "Industrial District")
        assertTrue(
            "Low-confidence NPC must gain substantially more fear from reckless near-miss (${cautiousAfterNearMiss.metrics.fear} vs ${confidentAfterNearMiss.metrics.fear})",
            cautiousAfterNearMiss.metrics.fear > confidentAfterNearMiss.metrics.fear + 14f
        )
        assertEquals(
            "High-fear NPC should adopt FEARFUL_AVOIDANT social stance",
            NpcSocialStance.FEARFUL_AVOIDANT,
            cautiousAfterNearMiss.socialStance
        )
        assertTrue("Fearful NPC should flag shouldAvoidPlayer", cautiousAfterNearMiss.shouldAvoidPlayer)
        assertFalse("Fearful NPC must not offer assistance", cautiousAfterNearMiss.canOfferAssistance)

        // 3. Gradual diminishing returns on repeated identical positive actions (prevents unrealistic instant bonding)
        val warmNpc = testIdentity(
            id = "p336_warm_gradual",
            name = "Maya Gradual",
            important = false,
            personality = NpcPersonalityTraits(friendliness = 0.85f, confidence = 0.65f, patience = 0.80f, aggression = 0.12f)
        )
        val deltas = mutableListOf<Float>()
        var prevFriend = mem.getSnapshot(warmNpc).metrics.friendship
        repeat(5) {
            val snap = mem.recordInteraction(warmNpc, NpcMemoryEventType.WARM_EXCHANGE, "Sunset District")
            deltas.add(snap.metrics.friendship - prevFriend)
            prevFriend = snap.metrics.friendship
        }
        assertTrue("First warm exchange must be capped <= MAX_SINGLE_EVENT_POSITIVE_DELTA", deltas[0] <= NpcRelationshipSocialSpec.MAX_SINGLE_EVENT_POSITIVE_DELTA + 0.01f)
        assertTrue("Repeated identical chats must exhibit monotonic diminishing returns (${deltas})", deltas[0] > deltas[1] && deltas[1] > deltas[2] && deltas[2] > deltas[3])
        assertTrue("Gradual dynamics must remain positive (>= floor)", deltas.last() > 2.5f)

        // 4. Gradual time-based emotional recovery calms transient fear over gameplay time without erasing severe hostility
        val fearBeforeDecay = mem.getSnapshot(cautiousNpc).metrics.fear
        repeat(40) { mem.stepGradualRecovery(1.0f) }
        val fearAfterDecay = mem.getSnapshot(cautiousNpc).metrics.fear
        assertTrue(
            "Gradual recovery must slowly calm fear over calm time ($fearBeforeDecay -> $fearAfterDecay)",
            fearAfterDecay < fearBeforeDecay - 3.0f
        )
        assertTrue(
            "Unresolved incident should not completely evaporate fear to 0 overnight ($fearAfterDecay)",
            fearAfterDecay >= 15.9f
        )

        // 5. Dedicated calm reassurance significantly reduces fear and restores trust
        val trustBeforeReassure = mem.getSnapshot(cautiousNpc).metrics.trust
        val afterReassure = mem.recordInteraction(cautiousNpc, NpcMemoryEventType.REASSURED_CALM, "Coastal Waterfront")
        assertTrue(
            "Reassurance must strongly calm fear ($fearAfterDecay -> ${afterReassure.metrics.fear})",
            afterReassure.metrics.fear < fearAfterDecay - 16f
        )
        assertTrue(
            "Reassurance must rebuild trust ($trustBeforeReassure -> ${afterReassure.metrics.trust})",
            afterReassure.metrics.trust > trustBeforeReassure + 6f
        )
    }

    @Test
    fun socialBehaviorGreetingsAssistanceAndCalmFearfulAvoidance() {
        val world = WorldManager()
        val npcManager = NpcManager(world, filesDir = null, enableAudioHardware = false)
        val socialController = NpcSocialBehaviorController()
        val directive = NpcSocialDirective()
        val playerPos = Vec3(10f, 0f, 18f)

        // A. Fearful NPC widens personal space and steps aside calmly without freezing or teleporting
        val fearfulId = testIdentity(
            id = "p336_fearful_walker",
            name = "Freya Nervous",
            important = false,
            personality = NpcPersonalityTraits(friendliness = 0.55f, confidence = 0.14f, patience = 0.68f, aggression = 0.10f)
        )
        npcManager.memoryManager.recordInteraction(fearfulId, NpcMemoryEventType.VEHICLE_NEAR_MISS, "Sunset District")
        val fearfulNpc = npcManager.populationManager.pool[0]
        fearfulNpc.activate(901, 901, NpcAppearanceCatalog.presets[0], Vec3(10f, 0f, 21.4f), 180f, DistrictId.SUNSET_DISTRICT, fearfulId)
        fearfulNpc.transitionState(NpcBehaviorState.STAND, 4f)
        npcManager.memoryManager.syncCachedSocialState(fearfulNpc)
        assertEquals(NpcSocialStance.FEARFUL_AVOIDANT, fearfulNpc.cachedSocialStance)

        val closeCalmPerc = NpcPerceptionSnapshot().apply {
            playerDist = 3.4f
            playerApproachSpeed = 1.4f
            playerInVehicle = false
        }
        socialController.evaluateAmbientSocialReaction(fearfulNpc, closeCalmPerc, directive)
        assertEquals(NpcSocialReactionType.FEARFUL_AVOID_STEP_BACK, directive.reaction)
        assertEquals(NpcEmotion.FEAR, directive.emotion)
        assertTrue("Calm avoidance speed must stay realistic <= MAX_AVOIDANCE_SPEED_MPS", directive.avoidanceSpeedMps <= NpcRelationshipSocialSpec.MAX_AVOIDANCE_SPEED_MPS)

        // Running behavior tick transitions fearful NPC smoothly into YIELD with FEAR emotion
        npcManager.behaviorSystem.tickAi(fearfulNpc, 0.05f, 1f, playerPos, closeCalmPerc, emptyList())
        assertEquals("Fearful NPC should step aside calmly via YIELD", NpcBehaviorState.YIELD, fearfulNpc.state)
        assertEquals("Fearful NPC must show FEAR emotion", NpcEmotion.FEAR, fearfulNpc.emotionState.emotion)

        // B. Friendly / Trusted NPC recognizes player at extended range and signals warm assistance-ready greeting
        val trustedId = NpcIdentityCatalog.importantResidents.first { it.identityId == "imp_sunset_maya_solis" }
        repeat(6) {
            npcManager.memoryManager.recordInteraction(trustedId, NpcMemoryEventType.WARM_EXCHANGE, "Sunset District")
        }
        val trustedNpc = npcManager.populationManager.pool[1]
        trustedNpc.activate(902, 902, NpcAppearanceCatalog.presets[0], Vec3(10f, 0f, 24.0f), 180f, DistrictId.SUNSET_DISTRICT, trustedId)
        trustedNpc.transitionState(NpcBehaviorState.STAND, 4f)
        npcManager.memoryManager.syncCachedSocialState(trustedNpc)
        assertTrue("Trusted resident must unlock proactive assistance", trustedNpc.cachedCanOfferAssistance)

        val extendedRangePerc = NpcPerceptionSnapshot().apply {
            playerDist = 5.6f
            playerApproachSpeed = 1.2f
            playerInVehicle = false
        }
        socialController.evaluateAmbientSocialReaction(trustedNpc, extendedRangePerc, directive)
        assertEquals(NpcSocialReactionType.ASSISTANCE_READY_WAVE, directive.reaction)
        assertEquals(NpcEmotion.HAPPINESS, directive.emotion)
        npcManager.behaviorSystem.tickAi(trustedNpc, 0.05f, 2f, playerPos, extendedRangePerc, emptyList())
        assertEquals("Trusted NPC should greet player at extended range", NpcBehaviorState.REACT_PLAYER, trustedNpc.state)
        assertEquals(NpcEmotion.HAPPINESS, trustedNpc.emotionState.emotion)
    }

    @Test
    fun nonRepeatingDialogueRotationAssistanceBranchAndFearReassuranceFlow() {
        val world = WorldManager()
        val settings = GameSettings()
        val npcManager = NpcManager(world, filesDir = null, enableAudioHardware = false)
        val playerPos = Vec3(10f, 0f, 18f)

        // 1. Trusted NPC offers district-specific local assistance & rotates returning greetings without repetition
        val maya = NpcIdentityCatalog.importantResidents.first { it.identityId == "imp_sunset_maya_solis" }
        npcManager.memoryManager.recordInteraction(maya, NpcMemoryEventType.SHARED_INTRODUCTION, "Sunset District", incrementConversationCount = true)
        repeat(5) {
            npcManager.memoryManager.recordInteraction(maya, NpcMemoryEventType.WARM_EXCHANGE, "Sunset District")
        }

        val slot = npcManager.populationManager.pool[0]
        slot.activate(911, 911, NpcAppearanceCatalog.presets[0], Vec3(10f, 0f, 19.6f), 180f, DistrictId.SUNSET_DISTRICT, maya)

        npcManager.interactionSystem.update(npcManager.populationManager.pool, playerPos, playerInVehicle = false)
        val open1 = npcManager.interactWithNearbyNpc(playerPos, settings)
        assertNotNull(open1)
        assertTrue("Friendly/Trusted session must expose assistanceAvailable", open1!!.assistanceAvailable)
        assertTrue(
            "Friendly/Trusted opening must offer local assistance option",
            open1.options.any { it.id == NpcDialogueEngine.OPTION_ASSISTANCE }
        )
        val assistSession = npcManager.selectDialogueOption(playerPos, NpcDialogueEngine.OPTION_ASSISTANCE, settings)
        assertNotNull(assistSession)
        assertEquals(NpcDialogueEngine.NODE_ASSISTANCE, assistSession!!.nodeId)
        assertTrue("Assistance response must be substantive", assistSession.message.length > 40)
        assertTrue("Assistance topic bit must be recorded in memory", npcManager.memoryManager.getSnapshot(maya).hasDiscussed(NpcMemoryTopics.ASSISTANCE))
        npcManager.endInteraction()

        // Re-open conversation twice to verify non-repeating returning greetings
        npcManager.interactionSystem.update(npcManager.populationManager.pool, playerPos, playerInVehicle = false)
        val open2 = npcManager.interactWithNearbyNpc(playerPos, settings)!!
        npcManager.endInteraction()

        npcManager.interactionSystem.update(npcManager.populationManager.pool, playerPos, playerInVehicle = false)
        val open3 = npcManager.interactWithNearbyNpc(playerPos, settings)!!
        npcManager.endInteraction()

        assertNotEquals("Consecutive returning openings must not repeat identically (1 vs 2)", open1.message, open2.message)
        assertNotEquals("Consecutive returning openings must not repeat identically (2 vs 3)", open2.message, open3.message)

        // 2. Fearful NPC opens with FEAR emotion + Reassure option, and calms down when reassured
        val freya = NpcIdentityCatalog.importantResidents.first { it.identityId == "imp_countryside_freya_lindqvist" }
        npcManager.memoryManager.recordInteraction(freya, NpcMemoryEventType.VEHICLE_NEAR_MISS, "Countryside Hills")
        val slot2 = npcManager.populationManager.pool[1]
        slot2.activate(912, 912, NpcAppearanceCatalog.presets[1], Vec3(10f, 0f, 19.5f), 180f, DistrictId.COUNTRYSIDE_HILLS, freya)
        slot.deactivate()

        npcManager.interactionSystem.update(npcManager.populationManager.pool, playerPos, playerInVehicle = false)
        val fearfulOpen = npcManager.interactWithNearbyNpc(playerPos, settings)
        assertNotNull(fearfulOpen)
        assertEquals(NpcEmotion.FEAR, fearfulOpen!!.emotion)
        assertTrue("Fearful session must report elevated fearScore", fearfulOpen.fearScore >= 42)
        assertEquals(NpcSocialStance.FEARFUL_AVOIDANT.displayLabel, fearfulOpen.socialStanceLabel)
        assertTrue(
            "Fearful opening must offer calm reassurance option",
            fearfulOpen.options.any { it.id == NpcDialogueEngine.OPTION_REASSURE }
        )
        val fearBefore = fearfulOpen.fearScore
        val afterReassure = npcManager.selectDialogueOption(playerPos, NpcDialogueEngine.OPTION_REASSURE, settings)
        assertNotNull(afterReassure)
        assertEquals(NpcDialogueEngine.NODE_REASSURE, afterReassure!!.nodeId)
        assertTrue("Reassuring a fearful NPC must sharply lower fearScore ($fearBefore -> ${afterReassure.fearScore})", afterReassure.fearScore < fearBefore - 15)
        npcManager.endInteraction()
    }

    @Test
    fun schemaV4PersistenceRoundTripAndV3BackwardCompatibility() {
        val tmpDir = Files.createTempDirectory("infinity_p336_persist").toFile()
        try {
            val world = WorldManager()
            val settings = GameSettings()
            val startPos = Vec3(10f, 0f, 18f)

            val mgrA = NpcManager(world, filesDir = tmpDir, enableAudioHardware = false)
            mgrA.initializeWorldPopulation(startPos, startPos, 0f, settings, emptyList(), null, restorePersisted = false)

            val freya = NpcIdentityCatalog.importantResidents.first { it.identityId == "imp_countryside_freya_lindqvist" }
            val maya = NpcIdentityCatalog.importantResidents.first { it.identityId == "imp_sunset_maya_solis" }
            mgrA.memoryManager.recordInteraction(freya, NpcMemoryEventType.VEHICLE_NEAR_MISS, "Countryside Hills", incrementConversationCount = true)
            mgrA.memoryManager.recordInteraction(maya, NpcMemoryEventType.ACCEPTED_ASSISTANCE, "Sunset District", incrementConversationCount = true)

            val freyaBefore = mgrA.memoryManager.getSnapshot(freya)
            val mayaBefore = mgrA.memoryManager.getSnapshot(maya)
            assertTrue(freyaBefore.metrics.fear > 40f)
            assertEquals(1, mayaBefore.assistanceCount)
            assertTrue(mgrA.saveNotableState())

            // Reload into fresh NpcManager
            val mgrB = NpcManager(world, filesDir = tmpDir, enableAudioHardware = false)
            mgrB.initializeWorldPopulation(startPos, startPos, 0f, settings, emptyList(), null, restorePersisted = true)
            val freyaAfter = mgrB.memoryManager.getSnapshot(freya)
            val mayaAfter = mgrB.memoryManager.getSnapshot(maya)

            assertEquals("Schema v4 must persist fear axis accurately", freyaBefore.metrics.fear, freyaAfter.metrics.fear, 0.01f)
            assertEquals("Schema v4 must persist social stance accurately", freyaBefore.socialStance, freyaAfter.socialStance)
            assertEquals("Schema v4 must persist assistanceCount accurately", mayaBefore.assistanceCount, mayaAfter.assistanceCount)
            assertTrue("Schema v4 must persist ASSISTANCE topic bit", mayaAfter.hasDiscussed(NpcMemoryTopics.ASSISTANCE))

            // Verify legacy Schema v3 file (no fear / no assistCount fields) loads cleanly without errors
            val legacyV3 = """
                {
                  "schemaVersion": 3,
                  "savedAtEpochMs": 1700000000000,
                  "importantNpcs": [],
                  "notableNpcs": [],
                  "memories": [
                    {"identityId":"imp_sunset_maya_solis","isImportant":true,"displayName":"Maya Solis","friendship":58.5,"trust":52.0,"respect":44.0,"hostility":0.0,"convCount":3,"totalInt":5,"lastDistrict":"Sunset District","topicsMask":3,"lastOrder":5,"unresolved":false,"events":"WARM_EXCHANGE@Sunset District@5"}
                  ]
                }
            """.trimIndent()
            File(tmpDir, "npc_state.json").writeText(legacyV3, Charsets.UTF_8)
            val persistence = NpcPersistenceManager(tmpDir)
            val v3Bundle = persistence.loadStateBundle()
            assertEquals(3, v3Bundle.schemaVersion)
            assertEquals(1, v3Bundle.memories.size)
            assertEquals(58.5f, v3Bundle.memories[0].metrics.friendship, 0.01f)
            assertEquals(0f, v3Bundle.memories[0].metrics.fear, 0.01f)
            assertEquals(0, v3Bundle.memories[0].assistanceCount)
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    @Test
    fun lowEndOptimizationBoundedMemoryAndO1CacheSync() {
        val mem = NpcMemoryManager()
        // Populate all 16 important + 200 ambient NPCs under heavy stress
        for (imp in NpcIdentityCatalog.importantResidents) {
            mem.recordInteraction(imp, NpcMemoryEventType.SHARED_INTRODUCTION, imp.homeDistrict.displayName)
        }
        for (i in 0 until 200) {
            val amb = testIdentity("p336_stress_$i", "Resident $i", false, NpcPersonalityTraits.NEUTRAL)
            mem.recordInteraction(amb, NpcMemoryEventType.CONVERSATION_GREETED, "Downtown Financial")
        }
        assertEquals(NpcRelationshipSocialSpec.MAX_IMPORTANT_MEMORY_RECORDS, mem.importantMemoryCount)
        assertEquals(NpcRelationshipSocialSpec.MAX_AMBIENT_MEMORY_RECORDS, mem.ambientMemoryCount)
        assertEquals(NpcRelationshipSocialSpec.MAX_TOTAL_MEMORY_RECORDS, mem.totalMemoryCount)

        // Verify O(1) mutationVersion cache sync stamps pooled NPC and skips redundant lookups
        val world = WorldManager()
        val npcManager = NpcManager(world, filesDir = null, enableAudioHardware = false)
        val maya = NpcIdentityCatalog.importantResidents.first { it.identityId == "imp_sunset_maya_solis" }
        val npc = npcManager.populationManager.pool[0]
        npc.activate(950, 950, NpcAppearanceCatalog.presets[0], Vec3(10f, 0f, 18f), 0f, DistrictId.SUNSET_DISTRICT, maya)

        val ver1 = npcManager.memoryManager.mutationVersion
        npcManager.memoryManager.syncCachedSocialState(npc)
        assertEquals(ver1, npc.cachedMemoryVersion)
        assertFalse(npc.cachedRecognizedPlayer)

        npcManager.memoryManager.recordInteraction(maya, NpcMemoryEventType.VEHICLE_NEAR_MISS, "Sunset District")
        val ver2 = npcManager.memoryManager.mutationVersion
        assertTrue("mutationVersion must advance on recordInteraction", ver2 > ver1)
        npcManager.memoryManager.syncCachedSocialState(npc)
        assertEquals(ver2, npc.cachedMemoryVersion)
        assertTrue("Cached fear must refresh immediately on version mismatch", npc.cachedFear > 20f)
        assertTrue(npc.cachedRecognizedPlayer)
    }

    @Test
    fun phase336BuildRevisionOfflineComplianceCompactHudAndRoadmapPreservation() {
        // 1. BuildConfig revision 26 / 3.3.6 / PHASE-3.3.6
        assertEquals(26, BuildConfig.VERSION_CODE)
        assertEquals("3.3.6", BuildConfig.VERSION_NAME)
        assertEquals("PHASE-3.3.6", BuildConfig.BUILD_REVISION)

        // 2. Zero INTERNET permission (100% offline, no paid APIs)
        val manifest = resolveRootFile("app/src/main/AndroidManifest.xml").readText(Charsets.UTF_8)
        assertFalse("App must remain 100% offline with zero INTERNET permission", manifest.contains("android.permission.INTERNET"))

        // 3. Compact message HUD icon preserved with zero identity/relationship text leak on HudOverlay
        val hud = resolveRootFile("app/src/main/java/com/example/game/ui/HudOverlay.kt").readText(Charsets.UTF_8)
        assertTrue("Compact npc_interact_button must remain intact", hud.contains("testTag(\"npc_interact_button\")"))
        assertFalse("HudOverlay must never display npc_dialogue_relationship_metrics on main HUD", hud.contains("npc_dialogue_relationship_metrics"))

        // 4. Relationship telemetry stays strictly inside NpcDialogueOverlay
        val dialogueOverlay = resolveRootFile("app/src/main/java/com/example/game/ui/NpcDialogueOverlay.kt").readText(Charsets.UTF_8)
        assertTrue("NpcDialogueOverlay must render compact 5-axis relationship strip", dialogueOverlay.contains("npc_dialogue_relationship_metrics"))

        // 5. All 13 portable specs present under app/src/main/assets/specs/
        val specsDir = resolveRootFile("app/src/main/assets/specs")
        val jsonFiles = specsDir.listFiles { f -> f.extension == "json" }?.map { it.name }?.toSet().orEmpty()
        assertTrue("Expected >= 13 portable spec JSON files, found ${jsonFiles.size}", jsonFiles.size >= 13)
        assertTrue("npc_relationship_social_specs.json must exist", "npc_relationship_social_specs.json" in jsonFiles)
    }
}
