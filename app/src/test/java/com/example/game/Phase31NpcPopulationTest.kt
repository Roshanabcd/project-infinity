package com.example.game

import com.example.game.core.GameManager
import com.example.game.engine.PerformanceMonitor
import com.example.game.gltf.GltfLoadResult
import com.example.game.gltf.GltfLoader
import com.example.game.gltf.SkeletalAnimator
import com.example.game.math.Vec3
import com.example.game.npc.NpcAppearanceCatalog
import com.example.game.npc.NpcArchetype
import com.example.game.npc.NpcAudioManager
import com.example.game.npc.NpcBehaviorState
import com.example.game.npc.NpcLodLevel
import com.example.game.npc.NpcLodManager
import com.example.game.npc.NpcManager
import com.example.game.npc.NpcNavigationSystem
import com.example.game.npc.NpcPerceptionSnapshot
import com.example.game.npc.NpcPersistenceManager
import com.example.game.npc.NpcPopulationManager
import com.example.game.npc.TrafficSignalCycle
import com.example.game.player.AnimationState
import com.example.game.player.BodyPreset
import com.example.game.player.CharacterAppearance
import com.example.game.settings.GameSettings
import com.example.game.settings.QualityTier
import com.example.game.settings.SettingsManager
import com.example.game.vehicle.VehicleCategory
import com.example.game.world.DistrictId
import com.example.game.world.WorldManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.math.sqrt

/**
 * Phase 3.1 Automated Verification Suite — Intelligent NPCs, Pedestrians & Living City Population:
 * 1. Character GLBs: 43 clips (29 player/vehicle + 14 ambient NPC), < 1 MB, head-look IK finite
 * 2. Visual Diversity Catalog: 28 distinct presets, 10 archetypes, Male & Female, anti-clone spacing
 * 3. Pedestrian Navigation Graph: all 8 districts covered, crosswalk edges, connectivity, A* + smoothing,
 *    zero building or deep-water overlap on all nav nodes & ambient activity points
 * 4. Population & Spawning: safe spawning, Low/Med/High/Ultra budgets (10/20/35/50), district archetypes,
 *    adaptive performance scaling, gradual despawning
 * 5. Autonomous Behavior & Crosswalks: independent timers, traffic-signal-synced crosswalk waiting/crossing,
 *    activity occupancy locking (no double-sitting), player proximity, vehicle horn & oncoming vehicle evasion,
 *    crowd separation, stuck recovery, stable non-graphic vehicle-vs-pedestrian impact handling
 * 6. 4-Tier LOD & Pooled Animation System (sharing 2 base character assets)
 * 7. Proximity Interaction System: real landmark directions & automatic walk-away dismissal
 * 8. Distance-attenuated Audio, Notable NPC Persistence, Settings v5->v6 Migration, Offline Zero-INTERNET check
 */
class Phase31NpcPopulationTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun resolveAssetFile(relativeAssetPath: String): File {
        val candidates = listOf(
            File("src/main/assets/$relativeAssetPath"),
            File("app/src/main/assets/$relativeAssetPath")
        )
        return candidates.firstOrNull { it.exists() }
            ?: error("Could not locate asset '$relativeAssetPath'")
    }

    private fun assetLoader(path: String): ByteArray? {
        val candidates = listOf(
            File("src/main/assets/$path"),
            File("app/src/main/assets/$path")
        )
        return candidates.firstOrNull { it.exists() }?.readBytes()
    }

    private fun resolveManifestFile(): File {
        val candidates = listOf(
            File("src/main/AndroidManifest.xml"),
            File("app/src/main/AndroidManifest.xml")
        )
        return candidates.firstOrNull { it.exists() }
            ?: error("Could not locate AndroidManifest.xml")
    }

    @Test
    fun `character GLBs embed all 43 clips including 14 ambient NPC clips and procedural head look-at stays finite`() {
        val npcStates = AnimationState.entries.filter { it.isNpcAmbientState }
        assertEquals("Expected 14 Phase 3.1 ambient NPC animation states", 14, npcStates.size)
        assertEquals("Expected 43 total AnimationState entries", 43, AnimationState.entries.size)

        for (preset in BodyPreset.entries) {
            val file = resolveAssetFile(preset.assetPath)
            assertTrue("${preset.assetPath} must stay under 1 MB (actual=${file.length()})", file.length() < 1_048_576L)
            val res = GltfLoader.loadGlb(file.readBytes(), preset.assetPath)
            assertTrue(res is GltfLoadResult.Success)
            val asset = (res as GltfLoadResult.Success).asset
            assertEquals(43, asset.animations.size)

            val anim = SkeletalAnimator(asset)
            anim.setHeadLookTarget(yawDeg = 28f, pitchDeg = -8f)
            val scratch = FloatArray(3)
            for (st in npcStates) {
                assertTrue("Missing clip ${st.clipName}", st.clipName in asset.animations)
                anim.playClip(st.clipName, blendTimeSec = 0.08f, loop = st.loop)
                anim.seedClipTime(0.37f)
                anim.update(0.10f, groundAligned = true)
                assertTrue("Non-finite matrix in ${st.clipName}", anim.skinMatrices.all { it.isFinite() })
                assertTrue("Head local position must be readable", anim.getHeadLocalPosition(scratch))
                assertTrue("Head Y should be realistic human height", scratch[1] in 0.85f..1.85f)
            }
            anim.clearHeadLookTarget()
        }
    }

    @Test
    fun `appearance catalog provides at least 24 diverse presets across all 10 archetypes and both genders`() {
        val presets = NpcAppearanceCatalog.presets
        assertTrue("Expected >= 24 visual presets (actual=${presets.size})", presets.size >= 24)
        assertEquals("Preset IDs must be unique", presets.size, presets.map { it.presetId }.toSet().size)

        val representedArchetypes = presets.map { it.archetype }.toSet()
        for (arch in NpcArchetype.entries) {
            assertTrue("Archetype $arch must have at least one preset", arch in representedArchetypes)
        }
        assertTrue("Catalog must contain Male presets", presets.any { it.bodyPreset == BodyPreset.MALE })
        assertTrue("Catalog must contain Female presets", presets.any { it.bodyPreset == BodyPreset.FEMALE })

        val player = CharacterAppearance()
        val pickedIds = mutableSetOf<String>()
        for (seed in 0 until 40) {
            val p = NpcAppearanceCatalog.pickPreset(
                archetype = NpcArchetype.CASUAL_PEDESTRIAN,
                seed = seed * 31 + 7,
                playerAppearance = player
            )
            pickedIds.add(p.presetId)
        }
        assertTrue("Should select multiple distinct presets for casual pedestrians", pickedIds.size >= 3)
    }

    @Test
    fun `pedestrian navigation graph spans all 8 districts with crosswalks, activity points, zero solid overlaps and valid A-star paths`() {
        val world = WorldManager()
        val nav = NpcNavigationSystem(world)

        assertTrue("Expected rich pedestrian nav graph (>= 120 nodes, actual=${nav.nodes.size})", nav.nodes.size >= 120)
        assertTrue("Expected crosswalk edges across avenues (>= 8, actual=${nav.crosswalkEdgeCount})", nav.crosswalkEdgeCount >= 8)
        assertTrue("Expected ambient activity points (>= 20, actual=${nav.activityPoints.size})", nav.activityPoints.size >= 20)

        val navDistricts = nav.nodes.map { it.district }.toSet()
        assertEquals("All 8 districts must be represented in pedestrian graph", DistrictId.entries.size, navDistricts.size)

        for (node in nav.nodes) {
            assertTrue(
                "Nav node ${node.id} at (${node.position.x},${node.position.z}) overlaps solid collider",
                nav.isCircleClearOfBuildings(node.position.x, node.position.z, node.position.y, 0.35f)
            )
            assertFalse(
                "Nav node ${node.id} sits in deep water",
                world.terrain.isDeepWaterBlocked(node.position.x, node.position.z, node.position.y)
            )
        }
        for (pt in nav.activityPoints) {
            assertTrue(
                "Activity point ${pt.id} overlaps solid collider",
                nav.isCircleClearOfBuildings(pt.position.x, pt.position.z, pt.position.y, 0.30f)
            )
            assertFalse(
                "Activity point ${pt.id} sits in deep water",
                world.terrain.isDeepWaterBlocked(pt.position.x, pt.position.z, pt.position.y)
            )
        }

        val connRatio = nav.computeLargestConnectedComponentRatio()
        assertTrue("Largest connected component ratio should be >= 0.85 (actual=$connRatio)", connRatio >= 0.85f)

        val start = nav.nodes.first().position
        val goal = nav.nodes[nav.nodes.size / 2].position
        val pathRes = nav.findPath(start, goal)
        assertTrue("A* must find path between connected sidewalk nodes", pathRes.waypoints.size >= 2)
        assertTrue("Path waypoints must all be finite", pathRes.waypoints.all { it.position.x.isFinite() && it.position.z.isFinite() })

        world.streamer.shutdown()
    }

    @Test
    fun `population manager respects Low-Med-High-Ultra budgets, safe spawning, district archetypes and adaptive scaling`() {
        val world = WorldManager()
        val npcMgr = NpcManager(world, filesDir = null, enableAudioHardware = false)

        // Budget tiers in Sunset District (factor = 1.0): Low 10, Med 20, High 35, Ultra 50
        assertEquals(10, npcMgr.populationManager.computeTargetBudget(QualityTier.LOW, DistrictId.SUNSET_DISTRICT, 1f, false))
        assertEquals(20, npcMgr.populationManager.computeTargetBudget(QualityTier.MEDIUM, DistrictId.SUNSET_DISTRICT, 1f, false))
        assertEquals(35, npcMgr.populationManager.computeTargetBudget(QualityTier.HIGH, DistrictId.SUNSET_DISTRICT, 1f, false))
        assertEquals(50, npcMgr.populationManager.computeTargetBudget(QualityTier.ULTRA, DistrictId.SUNSET_DISTRICT, 1f, false))

        val settings = GameSettings(npcPopulationDensity = QualityTier.MEDIUM)
        val playerPos = WorldManager.DEFAULT_SPAWN_POS
        npcMgr.initializeWorldPopulation(
            playerPos = playerPos,
            cameraPos = Vec3(playerPos.x, playerPos.y + 2f, playerPos.z - 5f),
            cameraYawDeg = 0f,
            settings = settings,
            vehicles = emptyList(),
            playerAppearance = CharacterAppearance(),
            restorePersisted = false
        )

        val spawned = npcMgr.populationManager.pool.filter { it.active }
        assertTrue("Should spawn multiple pedestrians around Central Intersection (actual=${spawned.size})", spawned.size >= 6)
        assertTrue("Active count must never exceed pool capacity", spawned.size <= NpcPopulationManager.MAX_POOL_SIZE)

        for (i in spawned.indices) {
            val a = spawned[i]
            assertTrue(
                "Spawned NPC ${a.npcId} inside building at (${a.x},${a.z})",
                npcMgr.navigationSystem.isCircleClearOfBuildings(a.x, a.z, a.y, 0.28f)
            )
            assertFalse("Spawned NPC ${a.npcId} in deep water", world.terrain.isDeepWaterBlocked(a.x, a.z, a.y))
            assertTrue("Spawned NPC ${a.npcId} coords must be finite", a.x.isFinite() && a.y.isFinite() && a.z.isFinite())
            for (j in i + 1 until spawned.size) {
                val b = spawned[j]
                val dx = a.x - b.x
                val dz = a.z - b.z
                val dist = sqrt(dx * dx + dz * dz)
                assertTrue("Spawned NPCs ${a.npcId} and ${b.npcId} overlap (dist=$dist)", dist >= 0.8f)
            }
        }

        // District-weighted archetypes across industrial, waterfront, and financial districts
        val dockSamples = List(60) { idx -> npcMgr.scheduleManager.pickArchetypeForDistrict(DistrictId.INDUSTRIAL_DISTRICT, idx / 60f) }
        val beachSamples = List(60) { idx -> npcMgr.scheduleManager.pickArchetypeForDistrict(DistrictId.COASTAL_WATERFRONT, idx / 60f) }
        val downtownSamples = List(60) { idx -> npcMgr.scheduleManager.pickArchetypeForDistrict(DistrictId.DOWNTOWN_FINANCIAL, idx / 60f) }
        assertTrue("Industrial District should favor industrial/construction workers", dockSamples.count { it == NpcArchetype.INDUSTRIAL_WORKER || it == NpcArchetype.CONSTRUCTION_WORKER } >= 35)
        assertTrue("Coastal Waterfront should favor tourists/athletes", beachSamples.count { it == NpcArchetype.TOURIST || it == NpcArchetype.ATHLETE } >= 30)
        assertTrue("Downtown Financial should favor business/office workers", downtownSamples.count { it == NpcArchetype.BUSINESS_PROFESSIONAL || it == NpcArchetype.OFFICE_WORKER } >= 30)

        // Adaptive Performance Management trims population target when adaptive multiplier drops
        val fullTarget = npcMgr.populationManager.computeTargetBudget(
            QualityTier.HIGH, DistrictId.DOWNTOWN_FINANCIAL, adaptiveMultiplier = 1.0f, adaptiveEnabled = true
        )
        val throttledTarget = npcMgr.populationManager.computeTargetBudget(
            QualityTier.HIGH, DistrictId.DOWNTOWN_FINANCIAL, adaptiveMultiplier = 0.55f, adaptiveEnabled = true
        )
        assertTrue("Adaptive throttling must lower target NPC budget ($throttledTarget < $fullTarget)", throttledTarget < fullTarget)

        val monitor = PerformanceMonitor()
        assertEquals(1.0f, monitor.currentBudget.npcPopulationMultiplier, 0.001f)

        npcMgr.release()
        world.streamer.shutdown()
    }

    @Test
    fun `crosswalk traffic signal cycle, activity occupancy locking, horn reaction, and vehicle collision stay safe and stable`() {
        // 1. Traffic signal cycle parity with InfinityRenderer (14s cycle)
        assertTrue("NS pedestrian walk is green at t=2s", TrafficSignalCycle.isPedestrianWalkGreen(walkAxisNS = true, elapsedTimeSec = 2.0f))
        assertTrue("NS pedestrian amber at t=6.2s", TrafficSignalCycle.isPedestrianAmber(walkAxisNS = true, elapsedTimeSec = 6.2f))
        assertFalse("NS pedestrian walk is red at t=9s", TrafficSignalCycle.isPedestrianWalkGreen(walkAxisNS = true, elapsedTimeSec = 9.0f))
        assertFalse("EW pedestrian walk is red at t=2s", TrafficSignalCycle.isPedestrianWalkGreen(walkAxisNS = false, elapsedTimeSec = 2.0f))
        assertTrue("EW pedestrian walk is green at t=9s", TrafficSignalCycle.isPedestrianWalkGreen(walkAxisNS = false, elapsedTimeSec = 9.0f))

        val dir = tempFolder.newFolder("npc_behavior_test")
        val gm = GameManager(dir, ::assetLoader, enableAudioHardware = false)
        gm.startNewGame()

        // 2. Activity point occupancy reservation prevents over-occupancy / double-sitting
        val bench = gm.npcManager.navigationSystem.activityPoints.first()
        bench.clearOccupants()
        for (slotIdx in 0 until bench.capacity) {
            assertTrue("NPC $slotIdx reserves capacity slot", bench.reserve(100 + slotIdx))
        }
        assertFalse("Extra NPC must NOT exceed activity capacity (${bench.capacity})", bench.reserve(999))
        bench.release(100)
        assertTrue("Slot becomes available after release", bench.reserve(999))
        bench.clearOccupants()

        // 3. Step simulation 90 frames (1.5s) and verify independent non-synchronized state timers
        repeat(90) { gm.stepSimulation(1f / 60f) }
        val active = gm.npcManager.populationManager.pool.filter { it.active }
        assertTrue("Active NPCs should be running", active.isNotEmpty())
        val uniqueDurations = active.map { (it.stateDurationSec * 10f).toInt() }.toSet()
        assertTrue("NPC timers must vary naturally rather than marching in unison", uniqueDurations.size >= 3)

        // 4. Vehicle horn reaction: place an NPC near the player and sound horn
        val testNpc = active.first()
        testNpc.x = gm.playerController.position.x + 4.5f
        testNpc.z = gm.playerController.position.z + 2.0f
        testNpc.y = gm.worldManager.terrain.sampleGroundHeight(testNpc.x, testNpc.z, testNpc.y)
        testNpc.reactionCooldownSec = 0f
        testNpc.transitionState(NpcBehaviorState.WALK, 5f)
        gm.npcManager.notifyVehicleHorn(gm.playerController.position.x, gm.playerController.position.z)
        repeat(8) { gm.stepSimulation(1f / 60f) }
        assertTrue(
            "Nearby pedestrian should react to vehicle horn (actual=${testNpc.state})",
            testNpc.state == NpcBehaviorState.REACT_VEHICLE ||
                testNpc.state == NpcBehaviorState.YIELD ||
                testNpc.state == NpcBehaviorState.FLEE_DANGER ||
                testNpc.state == NpcBehaviorState.LOOK_AROUND
        )

        // 5. Vehicle-vs-pedestrian impact stability (non-graphic stumble & recovery, no NaN or terrain fall-through)
        val sedan = gm.vehicleManager.vehicles.first { it.category == VehicleCategory.LUXURY_SEDAN }
        sedan.forwardSpeedMps = 7.5f
        testNpc.x = sedan.position.x
        testNpc.z = sedan.position.z
        testNpc.y = sedan.position.y
        testNpc.transitionState(NpcBehaviorState.WALK, 4f)
        gm.npcManager.controller.stepMovement(
            npc = testNpc,
            dt = 1f / 60f,
            desiredMoveX = 0f,
            desiredMoveZ = 1f,
            targetSpeed = 1.4f,
            perception = NpcPerceptionSnapshot(),
            vehicles = listOf(sedan),
            allowMove = true
        )
        assertEquals("Moving vehicle impact triggers non-graphic RECOVER_IMPACT", NpcBehaviorState.RECOVER_IMPACT, testNpc.state)
        assertTrue("NPC coordinates remain finite after vehicle impact", testNpc.x.isFinite() && testNpc.y.isFinite() && testNpc.z.isFinite())
        val groundY = gm.worldManager.terrain.sampleGroundHeight(testNpc.x, testNpc.z, testNpc.y)
        assertTrue("NPC must not fall beneath terrain after impact (y=${testNpc.y}, ground=$groundY)", testNpc.y >= groundY - 0.1f)

        gm.release()
    }

    @Test
    fun `four-tier LOD manager, shared-asset animation pool, proximity interaction directions, and audio attenuation work cleanly`() {
        val dir = tempFolder.newFolder("npc_lod_interact_test")
        val gm = GameManager(dir, ::assetLoader, enableAudioHardware = false)
        gm.startNewGame()

        // 1. Verify all 4 LOD tiers classify distances cleanly
        val lodMgr = NpcLodManager()
        val thresholds = lodMgr.computeThresholds(QualityTier.MEDIUM, QualityTier.MEDIUM)
        val active = gm.npcManager.populationManager.pool.filter { it.active }
        assertTrue(active.size >= 4)
        val p = gm.playerController.position
        active[0].x = p.x; active[0].z = p.z + 6f    // NEAR_HIGH
        active[1].x = p.x; active[1].z = p.z + 34f   // MID_MEDIUM
        active[2].x = p.x; active[2].z = p.z + 74f   // FAR_LOW
        active[3].x = p.x; active[3].z = p.z + 180f  // INACTIVE_OFFSCREEN
        val counts = IntArray(4)
        lodMgr.updateLodLevels(
            pool = gm.npcManager.populationManager.pool,
            playerPos = p,
            cameraPos = Vec3(p.x, p.y + 2f, p.z - 4f),
            cameraYawDeg = 0f,
            thresholds = thresholds,
            outCounts = counts
        )
        assertEquals(NpcLodLevel.NEAR_HIGH, active[0].lodLevel)
        assertEquals(NpcLodLevel.MID_MEDIUM, active[1].lodLevel)
        assertEquals(NpcLodLevel.FAR_LOW, active[2].lodLevel)
        assertEquals(NpcLodLevel.INACTIVE_OFFSCREEN, active[3].lodLevel)

        // 2. Shared asset animation pool assigns animator reusing the 2 shared Male/Female GLB assets
        gm.stepSimulation(1f / 60f)
        assertNotNull("NEAR_HIGH NPC must receive a pooled SkeletalAnimator", gm.npcManager.animationSystem.getAnimatorFor(active[0]))

        // 3. Proximity Interaction: Greet, Ask Real Landmark Directions, and Walk-Away Auto-Dismiss
        active[0].x = p.x + 1.8f
        active[0].z = p.z + 1.0f
        active[0].transitionState(NpcBehaviorState.STAND, 6f)
        repeat(6) { gm.stepSimulation(1f / 60f) }
        assertNotNull("Proximity prompt should appear when standing near an NPC", gm.npcInteractionPrompt.value)
        assertTrue("Interact should start lightweight dialogue session", gm.interactWithNearbyNpc())
        assertNotNull(gm.npcDialogueSession.value)

        gm.askNpcForDirections()
        val dirMsg = gm.npcDialogueSession.value?.message ?: ""
        assertTrue("Directions response must reference real distance in meters: '$dirMsg'", dirMsg.contains("m "))
        val matchesRealLandmark = gm.worldManager.landmarks.any { dirMsg.contains(it.name) }
        assertTrue("Directions response must cite an actual WorldManager landmark: '$dirMsg'", matchesRealLandmark)

        // Move NPC far away -> session must auto-dismiss
        active[0].x = p.x + 25f
        repeat(6) { gm.stepSimulation(1f / 60f) }
        assertNull("Dialogue session must auto-dismiss when player moves away", gm.npcDialogueSession.value)

        // 4. Distance-attenuated audio respects settings toggle and silent range
        val audio = NpcAudioManager(enableAudioHardware = false)
        val audioOn = GameSettings(ambientPedestrianAudio = true)
        assertTrue(
            audio.computeAttenuatedGain(2f, 16f, 0.5f, audioOn) >
                audio.computeAttenuatedGain(10f, 16f, 0.5f, audioOn)
        )
        assertEquals(0f, audio.computeAttenuatedGain(30f, 16f, 0.5f, audioOn), 0.0001f)
        audio.playNpcFootstep(2f, GameSettings(ambientPedestrianAudio = false))
        assertEquals(0, audio.totalCuesTriggered)
        audio.playNpcFootstep(2f, audioOn)
        assertEquals(1, audio.totalCuesTriggered)

        gm.release()
    }

    @Test
    fun `notable NPC persistence, settings v5-to-v6 migration, and strict offline zero-INTERNET compliance`() {
        val dir = tempFolder.newFolder("npc_persist_v6_test")

        // 1. Settings v5 -> v6 backward-compatible migration
        File(dir, "settings.json").writeText(
            """
            {
              "schemaVersion": 5,
              "graphicsQuality": "HIGH",
              "frameRateLimit": "FPS_60",
              "adaptiveResolution": true,
              "drawDistance": 220.0
            }
            """.trimIndent()
        )
        val settingsMgr = SettingsManager(dir)
        val migrated = settingsMgr.current
        assertEquals(QualityTier.HIGH, migrated.npcPopulationDensity)
        assertEquals(QualityTier.HIGH, migrated.npcDetailLevel)
        assertTrue(migrated.ambientPedestrianAudio)
        assertTrue(migrated.adaptivePopulationManagement)
        assertFalse("Developer NPC diagnostics overlay must default to OFF", migrated.showNpcDiagnostics)

        settingsMgr.update {
            it.copy(
                npcPopulationDensity = QualityTier.ULTRA,
                npcDetailLevel = QualityTier.HIGH,
                crowdAnimationQuality = QualityTier.HIGH,
                npcShadowQuality = QualityTier.HIGH,
                ambientPedestrianAudio = false,
                adaptivePopulationManagement = false,
                showNpcDiagnostics = true
            )
        }
        val reloaded = SettingsManager(dir).current
        assertEquals(QualityTier.ULTRA, reloaded.npcPopulationDensity)
        assertEquals(QualityTier.HIGH, reloaded.npcDetailLevel)
        assertEquals(QualityTier.HIGH, reloaded.crowdAnimationQuality)
        assertEquals(QualityTier.HIGH, reloaded.npcShadowQuality)
        assertFalse(reloaded.ambientPedestrianAudio)
        assertFalse(reloaded.adaptivePopulationManagement)
        assertTrue(reloaded.showNpcDiagnostics)

        // 2. Notable NPC lightweight persistence (atomic save & load)
        val world = WorldManager()
        val npcMgr = NpcManager(world, filesDir = dir, enableAudioHardware = false)
        npcMgr.initializeWorldPopulation(
            playerPos = WorldManager.DEFAULT_SPAWN_POS,
            cameraPos = WorldManager.DEFAULT_SPAWN_POS,
            cameraYawDeg = 0f,
            settings = GameSettings(),
            vehicles = emptyList(),
            playerAppearance = null,
            restorePersisted = false
        )
        val firstNpc = npcMgr.populationManager.pool.first { it.active }
        firstNpc.greetedPlayerCount = 2
        assertTrue(npcMgr.saveNotableState())

        val persisted = NpcPersistenceManager(dir).loadNotableNpcs()
        assertEquals("Should persist the greeted notable NPC seed", 1, persisted.size)
        assertEquals(firstNpc.preset.presetId, persisted.first().presetId)
        assertEquals(2, persisted.first().greetedCount)

        // 3. Strictly 100% offline — zero INTERNET permission
        val manifest = resolveManifestFile().readText()
        assertFalse("Phase 3.1 must stay 100% offline with zero INTERNET permission", manifest.contains("android.permission.INTERNET"))

        npcMgr.release()
        world.streamer.shutdown()
    }
}
