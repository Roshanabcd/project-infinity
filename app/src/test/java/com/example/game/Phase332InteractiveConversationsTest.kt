package com.example.game

import com.example.game.math.Vec3
import com.example.game.npc.DialogueChoiceTone
import com.example.game.npc.DialogueEvaluationContext
import com.example.game.npc.DialogueGesture
import com.example.game.npc.DialogueGraphProvider
import com.example.game.npc.DialogueMood
import com.example.game.npc.DialogueTopicCategory
import com.example.game.npc.DialogueTurnResult
import com.example.game.npc.NpcActivityPoint
import com.example.game.npc.NpcActivityType
import com.example.game.npc.NpcAppearanceCatalog
import com.example.game.npc.NpcArchetype
import com.example.game.npc.NpcBehaviorState
import com.example.game.npc.NpcDialogueEngine
import com.example.game.npc.NpcDialogueLibrary
import com.example.game.npc.NpcDialogueOptionUi
import com.example.game.npc.NpcIdentityCatalog
import com.example.game.npc.NpcIdentityManager
import com.example.game.npc.NpcInteractionSystem
import com.example.game.npc.NpcManager
import com.example.game.npc.NpcPerceptionSnapshot
import com.example.game.npc.PedPathWaypoint
import com.example.game.player.AnimationState
import com.example.game.player.BodyPreset
import com.example.game.settings.GameSettings
import com.example.game.world.DistrictId
import com.example.game.world.SectorId
import com.example.game.world.WorldManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Phase 3.3.2 Automated Verification Suite — Interactive NPC Conversations:
 * 1. Multi-turn branching dialogue flows (opening -> intro -> occupation -> district -> multi-landmark directions -> closing)
 * 2. Personality-, occupation-, and district-dependent reactions, moods, gestures, patience wrap-up & anti-repetition
 * 3. NPC activity pause during conversation and exact state/timer/path restoration on close (+ safety/walk-away/vehicle interrupts)
 * 4. Reusable DialogueGraphProvider priority stack for future story mission dialogue injection
 * 5. Strictly offline zero-INTERNET compliance
 */
class Phase332InteractiveConversationsTest {

    @Test
    fun `branching conversation flows through opening, intro, occupation, multi-landmark directions, and natural closing`() {
        val world = WorldManager()
        val npcMgr = NpcManager(world, filesDir = null, enableAudioHardware = false)
        val settings = GameSettings()

        val maya = NpcIdentityCatalog.importantById.getValue("imp_sunset_maya_solis")
        val preset = NpcAppearanceCatalog.presets.first { it.presetId == maya.preferredPresetId }
        val playerPos = Vec3(10f, 0f, 10f)
        val npcPos = Vec3(11.6f, 0f, 10f)

        val slot = npcMgr.populationManager.pool[0]
        slot.activate(7001, maya.generationSeed, preset, npcPos, 0f, DistrictId.SUNSET_DISTRICT, maya)
        npcMgr.interactionSystem.update(npcMgr.populationManager.pool, playerPos, playerInVehicle = false)

        // 1. Opening turn has selectable multi-topic responses
        val opening = npcMgr.interactWithNearbyNpc(playerPos, settings)
        assertNotNull(opening)
        assertEquals(NpcDialogueEngine.NODE_OPENING, opening!!.nodeId)
        assertEquals(DialogueMood.WELCOMING, opening.mood)
        assertFalse(opening.isClosing)
        assertTrue("Opening should offer at least 4 selectable responses", opening.options.size >= 4)
        assertTrue(opening.options.any { it.category == DialogueTopicCategory.INTRODUCTION })
        assertTrue(opening.options.any { it.category == DialogueTopicCategory.DISTRICT })
        assertTrue(opening.options.any { it.category == DialogueTopicCategory.DIRECTIONS })
        assertTrue(opening.options.any { it.category == DialogueTopicCategory.CLOSING })

        // 2. Branch into Introduction -> Occupation
        val introOpt = opening.options.first { it.category == DialogueTopicCategory.INTRODUCTION }
        val introTurn = npcMgr.selectDialogueOption(playerPos, introOpt.id, settings)!!
        assertEquals(NpcDialogueEngine.NODE_INTRODUCE, introTurn.nodeId)
        assertEquals(1, introTurn.turnIndex)
        assertEquals(introOpt.label, introTurn.lastPlayerChoiceLabel)
        assertTrue(introTurn.message.contains("roaster", ignoreCase = true) || introTurn.message.contains("Sunset"))

        val workOpt = introTurn.options.first { it.category == DialogueTopicCategory.OCCUPATION }
        val workTurn = npcMgr.selectDialogueOption(playerPos, workOpt.id, settings)!!
        assertEquals(NpcDialogueEngine.NODE_OCCUPATION, workTurn.nodeId)
        assertEquals(2, workTurn.turnIndex)
        assertNotEquals(introTurn.message, workTurn.message)

        // 3. Branch into Landmark Directions and ask about an alternate real landmark
        val dirOpt = workTurn.options.first { it.category == DialogueTopicCategory.DIRECTIONS }
        val dirTurn = npcMgr.selectDialogueOption(playerPos, dirOpt.id, settings)!!
        assertTrue(dirTurn.isDirectionsResponse)
        assertNotNull(dirTurn.referencedLandmarkName)
        assertTrue(dirTurn.message.contains("m "))
        assertTrue(world.landmarks.any { it.name == dirTurn.referencedLandmarkName })

        val altDirOpt = dirTurn.options.firstOrNull { it.id.startsWith(NpcDialogueEngine.OPTION_DIRECTIONS_ALT_PREFIX) }
        assertNotNull("Directions node should offer selectable alternate landmarks", altDirOpt)
        val altTurn = npcMgr.selectDialogueOption(playerPos, altDirOpt!!.id, settings)!!
        assertTrue(altTurn.isDirectionsResponse)
        assertNotEquals(dirTurn.referencedLandmarkName, altTurn.referencedLandmarkName)
        assertTrue(altTurn.message.contains(altTurn.referencedLandmarkName!!))

        // 4. Natural closing farewell -> Done dismisses session cleanly
        val farewellOpt = altTurn.options.first { it.category == DialogueTopicCategory.CLOSING }
        val closingTurn = npcMgr.selectDialogueOption(playerPos, farewellOpt.id, settings)!!
        assertTrue(closingTurn.isClosing)
        assertEquals(DialogueMood.FAREWELL, closingTurn.mood)
        assertEquals(1, closingTurn.options.size)
        assertTrue(closingTurn.options[0].endsConversation)

        val ended = npcMgr.selectDialogueOption(playerPos, closingTurn.options[0].id, settings)
        assertNull("Selecting End Conversation must close active dialogue", ended)
        assertNull(npcMgr.interactionSystem.activeSession)

        npcMgr.release()
        world.streamer.shutdown()
    }

    @Test
    fun `personality, occupation, and district drive distinct reactions, patience wrap-up, and anti-repetition`() {
        val world = WorldManager()
        val engine = NpcDialogueEngine()
        val idMgr = NpcIdentityManager()

        // 1. All 16 persistent important residents have bespoke authored dialogue profiles
        for (resident in NpcIdentityCatalog.importantResidents) {
            assertNotNull(
                "Missing bespoke dialogue profile for important resident ${resident.fullName}",
                NpcDialogueLibrary.importantResidentProfiles[resident.identityId]
            )
        }

        // 2. Compare Warm vs Blunt vs Cautious openings and moods
        val maya = NpcIdentityCatalog.importantById.getValue("imp_sunset_maya_solis")
        val sergei = NpcIdentityCatalog.importantById.getValue("imp_industrial_sergei_volkov")
        val freya = NpcIdentityCatalog.importantById.getValue("imp_countryside_freya_lindqvist")

        fun ctxFor(
            id: com.example.game.npc.NpcIdentityProfile,
            district: DistrictId,
            turn: Int = 0,
            greeted: Int = 1,
            visited: Set<String> = emptySet()
        ) = DialogueEvaluationContext(
            npcId = 100,
            seed = id.generationSeed,
            identity = id,
            currentDistrict = district,
            playerPosition = Vec3(0f, 0f, 0f),
            npcPosition = Vec3(1.5f, 0f, 0f),
            landmarks = world.landmarks,
            greetedCount = greeted,
            pausedState = NpcBehaviorState.STAND,
            pausedActivityType = null,
            turnIndex = turn,
            rapportDelta = 0,
            visitedNodeIds = visited
        )

        val warmOpen = engine.startConversation(ctxFor(maya, DistrictId.SUNSET_DISTRICT))
        val bluntOpen = engine.startConversation(ctxFor(sergei, DistrictId.INDUSTRIAL_DISTRICT))
        val cautiousOpen = engine.startConversation(ctxFor(freya, DistrictId.COUNTRYSIDE_HILLS))

        assertEquals(DialogueMood.WELCOMING, warmOpen.mood)
        assertEquals(DialogueMood.BRUSQUE, bluntOpen.mood)
        assertEquals(DialogueMood.GUARDED, cautiousOpen.mood)
        assertEquals(DialogueGesture.WAVE, warmOpen.gesture)
        assertEquals(DialogueGesture.LOOK_AROUND, cautiousOpen.gesture)
        assertNotEquals(warmOpen.speakerLine, bluntOpen.speakerLine)

        // 3. Personality-dependent reaction to Direct vs Warm follow-up choice
        val directOpt = NpcDialogueOptionUi(
            id = NpcDialogueEngine.OPTION_FOLLOWUP_DIRECT,
            label = "Got it — won't keep you.",
            category = DialogueTopicCategory.FOLLOW_UP,
            tone = DialogueChoiceTone.DIRECT,
            nextNodeId = NpcDialogueEngine.NODE_FOLLOW_UP
        )
        val warmOpt = NpcDialogueOptionUi(
            id = NpcDialogueEngine.OPTION_FOLLOWUP_WARM,
            label = "Love chatting here!",
            category = DialogueTopicCategory.FOLLOW_UP,
            tone = DialogueChoiceTone.FRIENDLY,
            nextNodeId = NpcDialogueEngine.NODE_FOLLOW_UP
        )
        val sergeiDirect = engine.advanceConversation(ctxFor(sergei, DistrictId.INDUSTRIAL_DISTRICT, turn = 1), directOpt)
        val sergeiWarm = engine.advanceConversation(ctxFor(sergei, DistrictId.INDUSTRIAL_DISTRICT, turn = 1), warmOpt)
        assertEquals("Blunt NPC respects direct player response", DialogueMood.THOUGHTFUL, sergeiDirect.mood)
        assertTrue(sergeiDirect.rapportDeltaChange > sergeiWarm.rapportDeltaChange)
        assertNotEquals(sergeiDirect.speakerLine, sergeiWarm.speakerLine)

        // 4. Impatient/blunt NPC wraps up naturally at turn 3 while warm/patient NPC continues chatting
        val districtOpt = NpcDialogueOptionUi(
            id = NpcDialogueEngine.OPTION_DISTRICT,
            label = "Tell me about the neighborhood.",
            category = DialogueTopicCategory.DISTRICT,
            tone = DialogueChoiceTone.CURIOUS,
            nextNodeId = NpcDialogueEngine.NODE_CASUAL_DISTRICT
        )
        val sergeiWrap = engine.advanceConversation(ctxFor(sergei, DistrictId.INDUSTRIAL_DISTRICT, turn = 3), districtOpt)
        val mayaContinue = engine.advanceConversation(ctxFor(maya, DistrictId.SUNSET_DISTRICT, turn = 3), districtOpt)
        assertTrue("Impatient blunt NPC should wrap up naturally by turn 3", sergeiWrap.isClosing)
        assertEquals(DialogueMood.IMPATIENT, sergeiWrap.mood)
        assertEquals(DialogueGesture.CHECK_WATCH, sergeiWrap.gesture)
        assertFalse("Warm patient NPC should keep conversing at turn 3", mayaContinue.isClosing)

        // 5. Occupation & District variations for ambient pedestrians + anti-repetition rotation
        val indWorker = idMgr.generateAmbientIdentity(81234, NpcArchetype.INDUSTRIAL_WORKER, DistrictId.INDUSTRIAL_DISTRICT, BodyPreset.MALE)
        val cstAthlete = idMgr.generateAmbientIdentity(81234, NpcArchetype.ATHLETE, DistrictId.COASTAL_WATERFRONT, BodyPreset.FEMALE)

        val indWorkTurn = engine.advanceConversation(
            ctxFor(indWorker, DistrictId.INDUSTRIAL_DISTRICT, turn = 1),
            NpcDialogueOptionUi("w1", "Work?", DialogueTopicCategory.OCCUPATION, DialogueChoiceTone.CURIOUS, NpcDialogueEngine.NODE_OCCUPATION)
        )
        val cstWorkTurn = engine.advanceConversation(
            ctxFor(cstAthlete, DistrictId.COASTAL_WATERFRONT, turn = 1),
            NpcDialogueOptionUi("w2", "Work?", DialogueTopicCategory.OCCUPATION, DialogueChoiceTone.CURIOUS, NpcDialogueEngine.NODE_OCCUPATION)
        )
        assertTrue(indWorkTurn.speakerLine.contains(indWorker.occupation))
        assertTrue(cstWorkTurn.speakerLine.contains(cstAthlete.occupation))
        assertNotEquals(indWorkTurn.speakerLine, cstWorkTurn.speakerLine)

        val indDistTurn = engine.advanceConversation(ctxFor(indWorker, DistrictId.INDUSTRIAL_DISTRICT, turn = 1), districtOpt)
        val cstDistTurn = engine.advanceConversation(ctxFor(cstAthlete, DistrictId.COASTAL_WATERFRONT, turn = 1), districtOpt)
        assertNotEquals(indDistTurn.speakerLine, cstDistTurn.speakerLine)

        // Anti-repetition: sequential openings for the same ambient identity rotate phrasing
        val openA = engine.startConversation(ctxFor(cstAthlete, DistrictId.COASTAL_WATERFRONT, greeted = 1))
        val openB = engine.startConversation(ctxFor(cstAthlete, DistrictId.COASTAL_WATERFRONT, greeted = 1))
        assertNotEquals("Anti-repetition cursor should rotate ambient openings", openA.speakerLine, openB.speakerLine)

        world.streamer.shutdown()
    }

    @Test
    fun `NPC pauses walking and seated bench activities during conversation and resumes cleanly afterward`() {
        val world = WorldManager()
        val npcMgr = NpcManager(world, filesDir = null, enableAudioHardware = false)
        val settings = GameSettings()
        val preset = NpcAppearanceCatalog.presets.first { it.archetype == NpcArchetype.OFFICE_WORKER }
        val quietSnap = NpcPerceptionSnapshot().apply { playerDist = 2.0f }

        // 1. Walking NPC pauses route & timer during conversation, then resumes exact route afterward
        val walkNpc = npcMgr.populationManager.pool[0]
        val startNode = npcMgr.navigationSystem.nodes.first()
        val playerPos = Vec3(startNode.position.x + 1.8f, startNode.position.y, startNode.position.z)
        walkNpc.activate(8001, 4441, preset, startNode.position, 45f, startNode.district)
        val wp1 = PedPathWaypoint(Vec3(startNode.position.x + 15f, startNode.position.y, startNode.position.z), startNode.id)
        val wp2 = PedPathWaypoint(Vec3(startNode.position.x + 30f, startNode.position.y, startNode.position.z), startNode.id)
        walkNpc.setPath(listOf(wp1, wp2))
        walkNpc.transitionState(NpcBehaviorState.WALK, 22f)
        walkNpc.stateTimerSec = 4.25f
        walkNpc.targetYawDeg = 90f

        npcMgr.interactionSystem.update(npcMgr.populationManager.pool, playerPos, playerInVehicle = false)
        val walkSession = npcMgr.interactWithNearbyNpc(playerPos, settings)
        assertNotNull(walkSession)
        assertTrue(walkNpc.isInteractingWithPlayer)
        assertNotNull(walkNpc.pausedActivitySnapshot)

        // Tick AI during conversation: paused stateTimerSec stays frozen while interactionTimerSec advances & NPC stays stationary
        val posBeforeX = walkNpc.x
        val posBeforeZ = walkNpc.z
        repeat(12) {
            npcMgr.behaviorSystem.tickAi(walkNpc, 0.05f, 1.0f, playerPos, quietSnap, emptyList())
        }
        assertEquals("Paused activity timer must remain frozen while conversing", 4.25f, walkNpc.stateTimerSec, 0.001f)
        assertTrue("Interaction timer must advance while conversing", walkNpc.interactionTimerSec >= 0.55f)
        assertEquals(posBeforeX, walkNpc.x, 0.001f)
        assertEquals(posBeforeZ, walkNpc.z, 0.001f)
        assertTrue("Walking NPC path must remain intact during pause", walkNpc.hasActivePath())

        // Close conversation -> exact WALK state, timer, yaw, and path resume
        npcMgr.endInteraction()
        assertFalse(walkNpc.isInteractingWithPlayer)
        assertNull(walkNpc.pausedActivitySnapshot)
        assertEquals(NpcBehaviorState.WALK, walkNpc.state)
        assertEquals(4.25f, walkNpc.stateTimerSec, 0.001f)
        assertEquals(90f, walkNpc.targetYawDeg, 0.001f)
        assertEquals(2, walkNpc.path.size)

        // 2. Seated bench NPC keeps seated posture & bench yaw during conversation and resumes SIT timer cleanly
        val benchNpc = npcMgr.populationManager.pool[1]
        val benchPoint = NpcActivityPoint(
            id = "test_bench_01",
            position = Vec3(startNode.position.x, startNode.position.y, startNode.position.z + 2.0f),
            facingYawDeg = 180f,
            district = startNode.district,
            sectorId = SectorId.fromWorld(startNode.position.x, startNode.position.z + 2.0f),
            activityType = NpcActivityType.BENCH_SIT,
            capacity = 1
        )
        benchNpc.activate(8002, 4442, preset, benchPoint.position, 180f, startNode.district)
        benchPoint.reserve(benchNpc.npcId)
        benchNpc.reservedActivity = benchPoint
        benchNpc.transitionState(NpcBehaviorState.SIT, 16f)
        benchNpc.stateTimerSec = 6.5f
        benchNpc.targetYawDeg = 180f

        val benchPlayerPos = Vec3(benchPoint.position.x + 1.5f, benchPoint.position.y, benchPoint.position.z)
        walkNpc.deactivate()
        npcMgr.interactionSystem.update(npcMgr.populationManager.pool, benchPlayerPos, playerInVehicle = false)
        val benchSession = npcMgr.interactWithNearbyNpc(benchPlayerPos, settings)!!
        assertEquals(NpcActivityType.BENCH_SIT.label, benchSession.pausedActivityLabel)
        assertTrue("Opening line should acknowledge paused bench break: ${benchSession.message}", benchSession.message.contains("bench", ignoreCase = true))

        npcMgr.behaviorSystem.tickAi(benchNpc, 0.05f, 2.0f, benchPlayerPos, quietSnap, emptyList())
        assertEquals("Seated NPC should stay seated without clipping through bench", AnimationState.NPC_SIT_IDLE, benchNpc.animState)
        assertEquals(180f, benchNpc.targetYawDeg, 0.01f)

        // Test closing auto-dismiss after farewell timer elapses
        val farewellOpt = benchSession.options.first { it.category == DialogueTopicCategory.CLOSING }
        val closing = npcMgr.selectDialogueOption(benchPlayerPos, farewellOpt.id, settings)!!
        assertTrue(closing.isClosing)
        repeat(60) {
            npcMgr.interactionSystem.update(npcMgr.populationManager.pool, benchPlayerPos, playerInVehicle = false, dt = 0.05f)
        }
        assertNull("Closing remark should auto-dismiss cleanly after timeout", npcMgr.interactionSystem.activeSession)
        assertFalse(benchNpc.isInteractingWithPlayer)
        assertEquals(NpcBehaviorState.SIT, benchNpc.state)
        assertEquals(6.5f, benchNpc.stateTimerSec, 0.001f)
        assertTrue("Bench occupancy must remain preserved for resumed sitting", benchPoint.isOccupiedBy(benchNpc.npcId))

        // 3. Entering a vehicle or oncoming vehicle threat safely interrupts conversation
        npcMgr.interactionSystem.update(npcMgr.populationManager.pool, benchPlayerPos, playerInVehicle = false)
        assertNotNull(npcMgr.interactWithNearbyNpc(benchPlayerPos, settings))
        npcMgr.interactionSystem.update(npcMgr.populationManager.pool, benchPlayerPos, playerInVehicle = true)
        assertNull("Entering a vehicle must immediately close active dialogue", npcMgr.interactionSystem.activeSession)
        assertFalse(benchNpc.isInteractingWithPlayer)

        npcMgr.interactionSystem.update(npcMgr.populationManager.pool, benchPlayerPos, playerInVehicle = false)
        assertNotNull(npcMgr.interactWithNearbyNpc(benchPlayerPos, settings))
        val dangerSnap = NpcPerceptionSnapshot().apply {
            oncomingVehicleThreat = true
            nearestVehicleX = benchNpc.x + 2f
            nearestVehicleZ = benchNpc.z
            playerDist = 2f
        }
        npcMgr.behaviorSystem.tickAi(benchNpc, 0.05f, 3.0f, benchPlayerPos, dangerSnap, emptyList())
        npcMgr.interactionSystem.update(npcMgr.populationManager.pool, benchPlayerPos, playerInVehicle = false, dt = 0.05f)
        assertEquals("Oncoming vehicle must interrupt conversation into FLEE_DANGER", NpcBehaviorState.FLEE_DANGER, benchNpc.state)
        assertNull("Danger interrupt must dismiss active dialogue card", npcMgr.interactionSystem.activeSession)

        npcMgr.release()
        world.streamer.shutdown()
    }

    @Test
    fun `reusable DialogueGraphProvider priority stack supports future story mission injection with ambient fallback`() {
        val world = WorldManager()
        val npcMgr = NpcManager(world, filesDir = null, enableAudioHardware = false)
        val settings = GameSettings()

        val targetResident = NpcIdentityCatalog.importantById.getValue("imp_sunset_devon_mercer")
        val otherResident = NpcIdentityCatalog.importantById.getValue("imp_sunset_maya_solis")
        val devonPreset = NpcAppearanceCatalog.presets.first { it.presetId == targetResident.preferredPresetId }
        val mayaPreset = NpcAppearanceCatalog.presets.first { it.presetId == otherResident.preferredPresetId }

        val missionProvider = object : DialogueGraphProvider {
            override val providerId: String = "future_story_mission_probe"
            override val priority: Int = 100

            override fun canHandle(context: DialogueEvaluationContext): Boolean =
                context.identity.identityId == targetResident.identityId

            override fun evaluateOpening(context: DialogueEvaluationContext): DialogueTurnResult =
                DialogueTurnResult(
                    nodeId = "mission_01_intro",
                    speakerLine = "Glad you made it — the Apex suspension prototype is ready for a road test.",
                    mood = DialogueMood.ENGAGED,
                    gesture = DialogueGesture.TALK,
                    options = listOf(
                        NpcDialogueOptionUi(
                            id = "mission_accept",
                            label = "Let's test the prototype.",
                            category = DialogueTopicCategory.MISSION_HOOK,
                            tone = DialogueChoiceTone.DIRECT,
                            nextNodeId = "mission_01_accepted"
                        ),
                        NpcDialogueOptionUi(
                            id = "mission_later",
                            label = "Maybe later.",
                            category = DialogueTopicCategory.CLOSING,
                            tone = DialogueChoiceTone.POLITE_EXIT,
                            endsConversation = true
                        )
                    )
                )

            override fun evaluateSelection(
                context: DialogueEvaluationContext,
                option: NpcDialogueOptionUi
            ): DialogueTurnResult = DialogueTurnResult(
                nodeId = "mission_01_accepted",
                speakerLine = "Great — head over to the garage bay when you're ready.",
                mood = DialogueMood.WELCOMING,
                gesture = DialogueGesture.FAREWELL_WAVE,
                options = listOf(
                    NpcDialogueOptionUi("done", "On it.", DialogueTopicCategory.CLOSING, endsConversation = true)
                ),
                isClosing = true,
                missionHookEventId = "story_apex_prototype_started"
            )
        }

        npcMgr.registerDialogueProvider(missionProvider)

        val playerPos = Vec3(0f, 0f, 0f)
        val npcPos = Vec3(1.5f, 0f, 0f)
        val slot = npcMgr.populationManager.pool[0]

        // 1. Registered target NPC uses mission provider
        slot.activate(9001, targetResident.generationSeed, devonPreset, npcPos, 0f, DistrictId.SUNSET_DISTRICT, targetResident)
        npcMgr.interactionSystem.update(npcMgr.populationManager.pool, playerPos, playerInVehicle = false)
        val missionOpen = npcMgr.interactWithNearbyNpc(playerPos, settings)!!
        assertEquals("mission_01_intro", missionOpen.nodeId)
        assertTrue(missionOpen.options.any { it.category == DialogueTopicCategory.MISSION_HOOK })

        val accepted = npcMgr.selectDialogueOption(playerPos, "mission_accept", settings)!!
        assertEquals("mission_01_accepted", accepted.nodeId)
        assertTrue(accepted.isClosing)
        npcMgr.endInteraction()

        // 2. Non-mission NPC seamlessly falls back to default offline living-city dialogue engine
        slot.activate(9002, otherResident.generationSeed, mayaPreset, npcPos, 0f, DistrictId.SUNSET_DISTRICT, otherResident)
        npcMgr.interactionSystem.update(npcMgr.populationManager.pool, playerPos, playerInVehicle = false)
        val ambientOpen = npcMgr.interactWithNearbyNpc(playerPos, settings)!!
        assertEquals(NpcDialogueEngine.NODE_OPENING, ambientOpen.nodeId)
        npcMgr.endInteraction()

        // 3. Unregistering mission provider restores default living-city dialogue for Devon
        npcMgr.unregisterDialogueProvider(missionProvider.providerId)
        slot.activate(9003, targetResident.generationSeed, devonPreset, npcPos, 0f, DistrictId.SUNSET_DISTRICT, targetResident)
        npcMgr.interactionSystem.update(npcMgr.populationManager.pool, playerPos, playerInVehicle = false)
        val restoredOpen = npcMgr.interactWithNearbyNpc(playerPos, settings)!!
        assertEquals(NpcDialogueEngine.NODE_OPENING, restoredOpen.nodeId)

        // 4. Confirm strictly offline zero-INTERNET manifest
        val manifest = listOf(File("src/main/AndroidManifest.xml"), File("app/src/main/AndroidManifest.xml")).first { it.exists() }.readText()
        assertFalse("Phase 3.3.2 must stay 100% offline with zero INTERNET permission", manifest.contains("android.permission.INTERNET"))

        npcMgr.release()
        world.streamer.shutdown()
    }
}
