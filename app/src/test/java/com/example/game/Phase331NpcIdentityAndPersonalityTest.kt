package com.example.game

import com.example.game.math.Vec3
import com.example.game.npc.NpcAppearanceCatalog
import com.example.game.npc.NpcArchetype
import com.example.game.npc.NpcBehaviorState
import com.example.game.npc.NpcIdentityCatalog
import com.example.game.npc.NpcIdentityManager
import com.example.game.npc.NpcIdentityProfile
import com.example.game.npc.NpcIdentityTier
import com.example.game.npc.NpcInteractionTone
import com.example.game.npc.NpcManager
import com.example.game.npc.NpcPerceptionSnapshot
import com.example.game.npc.NpcPersistenceManager
import com.example.game.npc.NpcPersonalityTraits
import com.example.game.npc.NpcPopulationManager
import com.example.game.npc.PedPathWaypoint
import com.example.game.player.AnimationState
import com.example.game.player.BodyPreset
import com.example.game.settings.GameSettings
import com.example.game.settings.QualityTier
import com.example.game.world.DistrictId
import com.example.game.world.WorldManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Phase 3.3.1 Automated Verification Suite — NPC Identity & Personality Foundation:
 * 1. Persistent important residents catalog: 16 unique district residents across all 8 districts
 * 2. Deterministic ambient generation & guaranteed active uniqueness across full 56-slot pool
 * 3. District-appropriate occupations, backgrounds, and memory-bounded despawn release
 * 4. Personality-driven variations in perception, speed, crosswalk patience, horn composure & reactions
 * 5. Identity-enriched interactions & personality-voiced greetings/directions
 * 6. Persistence round-trip (important + notable ambient) & legacy Schema v1 backward compatibility
 */
class Phase331NpcIdentityAndPersonalityTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `important residents catalog covers all 8 districts with unique identities, valid presets and bounded traits`() {
        val residents = NpcIdentityCatalog.importantResidents
        assertEquals("Expected 16 persistent important residents (2 per district)", 16, residents.size)

        val uniqueIds = residents.map { it.identityId }.toSet()
        val uniqueNames = residents.map { it.fullName }.toSet()
        assertEquals("All important resident IDs must be unique", residents.size, uniqueIds.size)
        assertEquals("All important resident names must be unique", residents.size, uniqueNames.size)

        val presetIds = NpcAppearanceCatalog.presets.map { it.presetId }.toSet()
        for (district in DistrictId.entries) {
            val inDistrict = NpcIdentityCatalog.importantByDistrict[district].orEmpty()
            assertEquals("District ${district.displayName} should have 2 persistent residents", 2, inDistrict.size)
        }

        for (r in residents) {
            assertEquals(NpcIdentityTier.PERSISTENT_IMPORTANT, r.tier)
            assertTrue("Missing occupation for ${r.fullName}", r.occupation.isNotBlank())
            assertTrue("Missing background for ${r.fullName}", r.backgroundSummary.length >= 20)
            assertTrue("Invalid presetId ${r.preferredPresetId}", r.preferredPresetId in presetIds)
            assertNotNull("Important resident ${r.fullName} must have a home anchor", r.anchorPosition)
            assertTrue(r.personality.friendliness in 0f..1f)
            assertTrue(r.personality.confidence in 0f..1f)
            assertTrue(r.personality.patience in 0f..1f)
            assertTrue(r.personality.aggression in 0f..1f)
        }
    }

    @Test
    fun `ambient identity generation is deterministic, district-appropriate and collision-free across full pool`() {
        val mgr = NpcIdentityManager()

        // 1. Determinism check: identical inputs produce bit-identical identity & personality
        val a1 = mgr.generateAmbientIdentity(424242, NpcArchetype.OFFICE_WORKER, DistrictId.DOWNTOWN_FINANCIAL, BodyPreset.FEMALE)
        val a2 = mgr.generateAmbientIdentity(424242, NpcArchetype.OFFICE_WORKER, DistrictId.DOWNTOWN_FINANCIAL, BodyPreset.FEMALE)
        assertEquals(a1, a2)
        assertEquals(NpcIdentityTier.AMBIENT_DETERMINISTIC, a1.tier)
        assertTrue(a1.identityId.startsWith("amb_dtn_"))
        assertTrue(
            "Downtown office worker occupation must come from Downtown Financial pool",
            a1.occupation in NpcIdentityCatalog.occupationsFor(DistrictId.DOWNTOWN_FINANCIAL, NpcArchetype.OFFICE_WORKER)
        )

        // 2. District differentiation check
        val ind = mgr.generateAmbientIdentity(424242, NpcArchetype.INDUSTRIAL_WORKER, DistrictId.INDUSTRIAL_DISTRICT, BodyPreset.MALE)
        val cst = mgr.generateAmbientIdentity(424242, NpcArchetype.TOURIST, DistrictId.COASTAL_WATERFRONT, BodyPreset.FEMALE)
        assertNotEquals(ind.occupation, cst.occupation)
        assertNotEquals(ind.backgroundSummary, cst.backgroundSummary)
        assertTrue(ind.identityId.startsWith("amb_ind_"))
        assertTrue(cst.identityId.startsWith("amb_cst_"))

        // 3. Active uniqueness across full 56-slot pool even when seeds intentionally collide
        val claimed = ArrayList<NpcIdentityProfile>(NpcPopulationManager.MAX_POOL_SIZE)
        for (i in 0 until NpcPopulationManager.MAX_POOL_SIZE) {
            val district = DistrictId.entries[i % DistrictId.entries.size]
            val arch = NpcArchetype.entries[i % NpcArchetype.entries.size]
            val body = if (i % 2 == 0) BodyPreset.MALE else BodyPreset.FEMALE
            // Intentionally repeat same seed every 4 slots to verify collision guard
            val id = mgr.claimAmbientIdentity(spawnSeed = 9999 + (i / 4), arch, district, body)
            assertFalse("Ambient pedestrian must never duplicate an important resident name", id.fullName in NpcIdentityCatalog.reservedImportantNames)
            claimed.add(id)
        }
        assertEquals(NpcPopulationManager.MAX_POOL_SIZE, claimed.map { it.identityId }.toSet().size)
        assertEquals(NpcPopulationManager.MAX_POOL_SIZE, claimed.map { it.fullName }.toSet().size)
        assertEquals(NpcPopulationManager.MAX_POOL_SIZE, mgr.activeUniqueIdentityCount)

        // 4. Bounded memory release on despawn
        for (id in claimed) {
            mgr.releaseActiveIdentity(id)
        }
        assertEquals("All released ambient identities must clear cleanly from tracking sets", 0, mgr.activeUniqueIdentityCount)
    }

    @Test
    fun `personality traits drive measurable behavioral differences in speed, crosswalk patience, horn composure and player reactions`() {
        val world = WorldManager()
        val npcMgr = NpcManager(world, filesDir = null, enableAudioHardware = false)
        val preset = NpcAppearanceCatalog.presets.first { it.archetype == NpcArchetype.OFFICE_WORKER }

        val calmPatientTraits = NpcPersonalityTraits(friendliness = 0.92f, confidence = 0.86f, patience = 0.94f, aggression = 0.08f)
        val timidImpatientTraits = NpcPersonalityTraits(friendliness = 0.25f, confidence = 0.18f, patience = 0.16f, aggression = 0.78f)

        // Direct trait-driven behavioral curve checks
        assertTrue(
            "Confident/impatient/assertive speed multiplier should differ from calm/patient",
            NpcPersonalityTraits(0.4f, 0.92f, 0.12f, 0.5f).walkSpeedMultiplier() >
                NpcPersonalityTraits(0.8f, 0.25f, 0.92f, 0.1f).walkSpeedMultiplier()
        )
        assertTrue(
            "Patient NPC must linger longer at ambient activities",
            calmPatientTraits.activityDurationMultiplier() > timidImpatientTraits.activityDurationMultiplier()
        )
        assertTrue(
            "Patient NPC must wait longer at crosswalks before rerouting",
            calmPatientTraits.crosswalkMaxWaitSec() > timidImpatientTraits.crosswalkMaxWaitSec() + 5f
        )
        assertTrue(
            "Low-confidence NPC must startle from horns at a greater distance than confident NPC",
            timidImpatientTraits.hornStartleDistanceMeters() > calmPatientTraits.hornStartleDistanceMeters() + 3f
        )
        assertTrue(
            "Friendly patient NPC must have higher player greeting chance and yield chance",
            calmPatientTraits.playerGreetingChance() > timidImpatientTraits.playerGreetingChance() + 0.4f &&
                calmPatientTraits.yieldToPlayerChance() > timidImpatientTraits.yieldToPlayerChance() + 0.4f
        )
        assertTrue(
            "Blunt/assertive NPC keeps wider crowd personal space than warm/confident NPC",
            timidImpatientTraits.crowdPersonalSpaceMeters() > calmPatientTraits.crowdPersonalSpaceMeters() + 0.3f
        )

        // Live NpcBehaviorSystem verification: horn composure vs panic flee
        val calmNpc = npcMgr.populationManager.pool[0]
        val timidNpc = npcMgr.populationManager.pool[1]
        val safeNode = npcMgr.navigationSystem.nodes.first()

        calmNpc.activate(
            id = 5001,
            spawnSeed = 111,
            appearance = preset,
            spawnPos = safeNode.position,
            initialYawDeg = 0f,
            district = safeNode.district,
            identityProfile = NpcIdentityProfile(
                "test_calm", NpcIdentityTier.AMBIENT_DETERMINISTIC, "Calm Citizen",
                "Planner", "Calm citizen background.", safeNode.district,
                preset.archetype, preset.bodyPreset, calmPatientTraits
            )
        )
        timidNpc.activate(
            id = 5002,
            spawnSeed = 222,
            appearance = preset,
            spawnPos = safeNode.position,
            initialYawDeg = 0f,
            district = safeNode.district,
            identityProfile = NpcIdentityProfile(
                "test_timid", NpcIdentityTier.AMBIENT_DETERMINISTIC, "Timid Citizen",
                "Clerk", "Timid citizen background.", safeNode.district,
                preset.archetype, preset.bodyPreset, timidImpatientTraits
            )
        )

        val hornSnap = NpcPerceptionSnapshot().apply {
            hornHeardRecently = true
            hornOriginX = safeNode.position.x + 11.0f // Inside timid startle range (~13.3m), outside calm (~8.5m)
            hornOriginZ = safeNode.position.z
            playerDist = 25f
        }
        npcMgr.behaviorSystem.tickAi(calmNpc, 0.05f, 1.0f, Vec3(100f, 0f, 100f), hornSnap, emptyList())
        npcMgr.behaviorSystem.tickAi(timidNpc, 0.05f, 1.0f, Vec3(100f, 0f, 100f), hornSnap, emptyList())

        assertEquals("Confident NPC should stay composed and look at moderate-range horn", NpcBehaviorState.REACT_VEHICLE, calmNpc.state)
        assertEquals("Low-confidence NPC should flee moderate-range horn", NpcBehaviorState.FLEE_DANGER, timidNpc.state)

        // Live crosswalk waiting animation: impatient checks watch, patient waits calmly
        calmNpc.transitionState(NpcBehaviorState.WAIT, 15f)
        calmNpc.waitingCrosswalkLight = true
        calmNpc.waitingCrosswalkAxisNS = true
        calmNpc.crossingLookTimerSec = 2.0f
        timidNpc.transitionState(NpcBehaviorState.WAIT, 15f)
        timidNpc.waitingCrosswalkLight = true
        timidNpc.waitingCrosswalkAxisNS = true
        timidNpc.crossingLookTimerSec = 2.0f
        // Force red light via signalWalkQuery
        npcMgr.behaviorSystem.signalWalkQuery = { _, _, _ -> false }
        val quietSnap = NpcPerceptionSnapshot().apply { playerDist = 30f }
        npcMgr.behaviorSystem.tickAi(calmNpc, 0.05f, 9.0f, Vec3(100f, 0f, 100f), quietSnap, emptyList())
        npcMgr.behaviorSystem.tickAi(timidNpc, 0.05f, 9.0f, Vec3(100f, 0f, 100f), quietSnap, emptyList())
        assertEquals("Patient NPC waits calmly at red crosswalk", AnimationState.NPC_WAIT, calmNpc.animState)
        assertEquals("Impatient NPC checks watch at red crosswalk", AnimationState.NPC_CHECK_WATCH, timidNpc.animState)

        // Live walking speed comparison along identical straight waypoint
        val targetWp = PedPathWaypoint(
            position = Vec3(safeNode.position.x + 25f, safeNode.position.y, safeNode.position.z),
            nodeId = safeNode.id
        )
        val briskNpc = npcMgr.populationManager.pool[2]
        val relaxedNpc = npcMgr.populationManager.pool[3]
        briskNpc.activate(
            id = 5003, spawnSeed = 333, appearance = preset, spawnPos = safeNode.position,
            initialYawDeg = 90f, district = safeNode.district,
            identityProfile = NpcIdentityProfile(
                "test_brisk", NpcIdentityTier.AMBIENT_DETERMINISTIC, "Brisk Walker",
                "Director", "Brisk background.", safeNode.district, preset.archetype, preset.bodyPreset,
                NpcPersonalityTraits(0.45f, 0.95f, 0.10f, 0.40f)
            )
        )
        relaxedNpc.activate(
            id = 5004, spawnSeed = 444, appearance = preset, spawnPos = safeNode.position,
            initialYawDeg = 90f, district = safeNode.district,
            identityProfile = NpcIdentityProfile(
                "test_relaxed", NpcIdentityTier.AMBIENT_DETERMINISTIC, "Relaxed Walker",
                "Artist", "Relaxed background.", safeNode.district, preset.archetype, preset.bodyPreset,
                NpcPersonalityTraits(0.80f, 0.20f, 0.95f, 0.10f)
            )
        )
        briskNpc.setPath(listOf(targetWp))
        briskNpc.transitionState(NpcBehaviorState.WALK, 20f)
        relaxedNpc.setPath(listOf(targetWp))
        relaxedNpc.transitionState(NpcBehaviorState.WALK, 20f)
        repeat(8) {
            npcMgr.behaviorSystem.tickAi(briskNpc, 0.05f, 2.0f, Vec3(100f, 0f, 100f), quietSnap, emptyList())
            npcMgr.behaviorSystem.tickAi(relaxedNpc, 0.05f, 2.0f, Vec3(100f, 0f, 100f), quietSnap, emptyList())
        }
        assertTrue(
            "Brisk confident/impatient NPC (${briskNpc.desiredSpeed}) must walk faster than relaxed patient NPC (${relaxedNpc.desiredSpeed})",
            briskNpc.desiredSpeed > relaxedNpc.desiredSpeed + 0.25f
        )

        npcMgr.release()
        world.streamer.shutdown()
    }

    @Test
    fun `interaction system surfaces unique identity metadata and adapts tone to personality`() {
        val world = WorldManager()
        val npcMgr = NpcManager(world, filesDir = null, enableAudioHardware = false)
        val settings = GameSettings()

        val maya = NpcIdentityCatalog.importantById.getValue("imp_sunset_maya_solis")
        val sergei = NpcIdentityCatalog.importantById.getValue("imp_industrial_sergei_volkov")
        assertEquals(NpcInteractionTone.WARM, maya.personality.interactionTone())
        assertEquals(NpcInteractionTone.BLUNT, sergei.personality.interactionTone())

        val slot = npcMgr.populationManager.pool[0]
        val playerPos = Vec3(10f, 0f, 10f)
        val npcPos = Vec3(11.8f, 0f, 10f)

        // 1. Warm important resident interaction
        val mayaPreset = NpcAppearanceCatalog.presets.first { it.presetId == maya.preferredPresetId }
        slot.activate(6001, maya.generationSeed, mayaPreset, npcPos, 0f, maya.homeDistrict, maya)
        npcMgr.interactionSystem.update(npcMgr.populationManager.pool, playerPos, playerInVehicle = false)
        val prompt1 = npcMgr.interactionSystem.currentPrompt
        assertNotNull(prompt1)
        assertEquals("Maya Solis", prompt1!!.npcName)
        assertEquals("Sunset Avenue Roaster", prompt1.occupation)
        assertTrue(prompt1.isImportantNpc)

        val warmSession = npcMgr.interactWithNearbyNpc(playerPos, settings)
        assertNotNull(warmSession)
        assertEquals("imp_sunset_maya_solis", warmSession!!.identityId)
        assertEquals("Warm & Patient", warmSession.temperamentLabel)
        assertTrue(warmSession.backgroundSummary.contains("Sunset Boulevard"))
        val warmDirs = npcMgr.askDirections(playerPos)!!
        assertTrue("Warm directions should sound welcoming: ${warmDirs.message}", warmDirs.message.startsWith("Happy to help"))
        npcMgr.endInteraction()

        // 2. Blunt important resident interaction
        val sergeiPreset = NpcAppearanceCatalog.presets.first { it.presetId == sergei.preferredPresetId }
        slot.activate(6002, sergei.generationSeed, sergeiPreset, npcPos, 0f, sergei.homeDistrict, sergei)
        npcMgr.interactionSystem.update(npcMgr.populationManager.pool, playerPos, playerInVehicle = false)
        val bluntSession = npcMgr.interactWithNearbyNpc(playerPos, settings)!!
        assertEquals("Sergei Volkov", bluntSession.npcName)
        assertEquals("Blunt & Impatient", bluntSession.temperamentLabel)
        assertNotEquals(warmSession.message, bluntSession.message)
        val bluntDirs = npcMgr.askDirections(playerPos)!!
        assertTrue("Blunt directions should sound curt: ${bluntDirs.message}", bluntDirs.message.startsWith("Quick answer"))

        npcMgr.release()
        world.streamer.shutdown()
    }

    @Test
    fun `persistence preserves important NPC identities and traits across reload and migrates legacy v1 npc_state`() {
        val dir = tempFolder.newFolder("npc_identity_persist")
        val world = WorldManager()
        val settings = GameSettings(npcPopulationDensity = QualityTier.MEDIUM)

        // 1. Verify legacy Schema v1 file loads cleanly without crashing
        val legacyV1 = """
            {
              "schemaVersion": 1,
              "savedAtEpochMs": 1700000000000,
              "notableNpcs": [
                {"presetId":"office_f_sky","seed":77711,"x":12.5,"z":16.5,"yawDeg":45.0,"greetedCount":2}
              ]
            }
        """.trimIndent()
        File(dir, "npc_state.json").writeText(legacyV1, Charsets.UTF_8)

        val loader = NpcPersistenceManager(dir)
        val migratedBundle = loader.loadStateBundle()
        assertEquals(1, migratedBundle.schemaVersion)
        assertTrue(migratedBundle.importantNpcs.isEmpty())
        assertEquals(1, migratedBundle.notableNpcs.size)
        assertEquals(77711, migratedBundle.notableNpcs[0].seed)
        assertEquals(2, migratedBundle.notableNpcs[0].greetedCount)

        // 2. Full session round-trip for an important resident + a greeted ambient pedestrian
        val mgr1 = NpcManager(world, filesDir = dir, enableAudioHardware = false)
        val startPos = Vec3(0f, 0f, 12f)
        mgr1.initializeWorldPopulation(
            playerPos = startPos,
            cameraPos = startPos,
            cameraYawDeg = 0f,
            settings = settings,
            vehicles = emptyList(),
            playerAppearance = null,
            restorePersisted = false
        )

        // Verify active population contains unique identities and Sunset important residents
        val activeNpcs = mgr1.populationManager.pool.filter { it.active }
        assertTrue("Population should spawn NPCs", activeNpcs.size >= 10)
        assertEquals(
            "Every active pedestrian must have a unique identityId",
            activeNpcs.size,
            activeNpcs.map { it.identity.identityId }.toSet().size
        )
        assertEquals(
            "Every active pedestrian must have a unique fullName",
            activeNpcs.size,
            activeNpcs.map { it.identity.fullName }.toSet().size
        )

        val importantNpc = activeNpcs.firstOrNull { it.identity.isImportant }
        assertNotNull("Initial Sunset spawn should include at least one persistent Sunset local resident", importantNpc)
        val importantId = importantNpc!!.identity.identityId
        val importantName = importantNpc.identity.fullName
        val importantTraits = importantNpc.identity.personality
        importantNpc.greetedPlayerCount = 4
        mgr1.identityManager.recordImportantState(importantNpc)

        val ambientNpc = activeNpcs.first { !it.identity.isImportant }
        val ambientIdentityId = ambientNpc.identity.identityId
        val ambientFullName = ambientNpc.identity.fullName
        ambientNpc.greetedPlayerCount = 3

        assertTrue("Saving Phase 3.3.1 NPC state must succeed", mgr1.saveNotableState())
        mgr1.release()

        // 3. Reload into a fresh NpcManager and confirm persistent important & ambient identities survive intact
        val bundleV2 = NpcPersistenceManager(dir).loadStateBundle()
        assertEquals(NpcPersistenceManager.SCHEMA_VERSION, bundleV2.schemaVersion)
        val savedImp = bundleV2.importantNpcs.firstOrNull { it.identityId == importantId }
        assertNotNull("Important resident $importantId must be saved in v2 npc_state.json", savedImp)
        assertEquals(4, savedImp!!.greetedCount)
        assertEquals(importantTraits.friendliness, savedImp.personality.friendliness, 0.001f)
        assertEquals(importantTraits.aggression, savedImp.personality.aggression, 0.001f)

        val mgr2 = NpcManager(world, filesDir = dir, enableAudioHardware = false)
        mgr2.initializeWorldPopulation(
            playerPos = startPos,
            cameraPos = startPos,
            cameraYawDeg = 0f,
            settings = settings,
            vehicles = emptyList(),
            playerAppearance = null,
            restorePersisted = true
        )

        val restoredImp = mgr2.populationManager.pool.firstOrNull { it.active && it.identity.identityId == importantId }
        assertNotNull("Important resident must restore in new session", restoredImp)
        assertEquals(importantName, restoredImp!!.identity.fullName)
        assertEquals(4, restoredImp.greetedPlayerCount)

        val restoredAmb = mgr2.populationManager.pool.firstOrNull { it.active && it.identity.identityId == ambientIdentityId }
        assertNotNull("Notable greeted ambient NPC must restore with identical deterministic identityId", restoredAmb)
        assertEquals(ambientFullName, restoredAmb!!.identity.fullName)
        assertEquals(3, restoredAmb.greetedPlayerCount)

        // Confirm offline-only manifest remains strictly untouched
        val manifest = listOf(File("src/main/AndroidManifest.xml"), File("app/src/main/AndroidManifest.xml")).first { it.exists() }.readText()
        assertFalse("App must stay 100% offline with zero INTERNET permission", manifest.contains("android.permission.INTERNET"))

        mgr2.release()
        world.streamer.shutdown()
    }
}
