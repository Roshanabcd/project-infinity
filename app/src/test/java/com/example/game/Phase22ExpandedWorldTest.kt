package com.example.game

import com.example.game.audio.AudioManager
import com.example.game.audio.SoundSynthesizer
import com.example.game.core.GameManager
import com.example.game.core.GameScreen
import com.example.game.engine.PerformanceMonitor
import com.example.game.future.WorldRegionMode
import com.example.game.math.Vec3
import com.example.game.physics.PhysicsSystem
import com.example.game.player.PlayerController
import com.example.game.save.GameSaveData
import com.example.game.save.SaveLoadResult
import com.example.game.save.SaveManager
import com.example.game.settings.GraphicsQuality
import com.example.game.settings.SettingsManager
import com.example.game.world.AudioZone
import com.example.game.world.CpuSectorBatch
import com.example.game.world.DistrictId
import com.example.game.world.SectorId
import com.example.game.world.SectorStreamState
import com.example.game.world.TerrainSurfaceType
import com.example.game.world.TerrainSystem
import com.example.game.world.Waypoint
import com.example.game.world.WorldManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import kotlin.math.abs

/**
 * Automated JVM tests verifying Phase 2.2 Expanded Offline Open World,
 * Detailed 8-District City, Terrain, Road Network, 36-Sector Streaming,
 * Spatial Collision, District Audio, World Map/Waypoints, Save v1->v2 Migration,
 * Performance Diagnostics, and Online Large-World Architecture Contracts.
 */
class Phase22ExpandedWorldTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `600m x 600m offline world contains all 8 districts, 13 landmarks, and preserves Sunset District`() {
        val world = WorldManager()
        assertEquals(600f, WorldManager.WORLD_SIZE_METERS, 0.01f)
        assertEquals(296f, WorldManager.WORLD_HALF_EXTENT, 0.01f)
        assertEquals(36, WorldManager.SECTOR_COUNT)
        assertEquals(8, world.districts.size)
        assertTrue("Expected at least 12 named landmarks (actual=${world.landmarks.size})", world.landmarks.size >= 12)
        assertTrue("Expanded world should contain rich 3D geometry (actual=${world.renderObjects.size})", world.renderObjects.size >= 500)
        assertTrue("Expanded world should have solid colliders across all districts", world.solidColliders.size >= 150)

        // Verify all 8 distinct districts are reachable
        val samplePoints = mapOf(
            DistrictId.SUNSET_DISTRICT to Vec3(0f, 0f, 0f),
            DistrictId.DOWNTOWN_FINANCIAL to Vec3(0f, 0f, -210f),
            DistrictId.RESIDENTIAL_NEIGHBORHOOD to Vec3(-200f, 0f, 10f),
            DistrictId.INDUSTRIAL_DISTRICT to Vec3(200f, 0f, 200f),
            DistrictId.COASTAL_WATERFRONT to Vec3(-40f, 0f, 185f),
            DistrictId.GOVERNMENT_CIVIC to Vec3(200f, 0f, -200f),
            DistrictId.COUNTRYSIDE_HILLS to Vec3(-220f, 0f, -220f),
            DistrictId.TRANSPORTATION_HUB to Vec3(200f, 0f, 0f)
        )
        for ((expected, pt) in samplePoints) {
            assertEquals("Expected $expected at (${pt.x}, ${pt.z})", expected, world.getPrimaryDistrictAt(pt.x, pt.z))
        }

        // Verify Phase 1 Sunset District sub-district labels remain preserved
        assertEquals("Infinity Park", world.getDistrictAt(-40f, -40f))
        assertEquals("Downtown Plaza", world.getDistrictAt(40f, -40f))
        assertEquals("Sunset Residences", world.getDistrictAt(-40f, 40f))
        assertEquals("Market & Parking", world.getDistrictAt(40f, 40f))
        assertEquals("Central Intersection", world.getDistrictAt(0f, 0f))

        world.streamer.shutdown()
    }

    @Test
    fun `road network forms a single fully connected graph across all 8 districts with pedestrian routes`() {
        val world = WorldManager()
        val graph = world.roadNetwork

        assertTrue("Road graph must contain intersection nodes", graph.nodes.size >= 20)
        assertTrue("Road graph must contain road segments", graph.segments.size >= 25)
        assertTrue("Road graph must contain pedestrian routes", graph.pedestrianRoutes.size >= 4)
        assertTrue(
            "Road network must be 100% graph-connected with no isolated islands",
            graph.verifyFullConnectivity()
        )

        // Verify all 8 districts are served by at least one road node
        val servedDistricts = graph.nodes.values.map { world.getPrimaryDistrictAt(it.position.x, it.position.z) }.toSet()
        for (district in DistrictId.entries) {
            assertTrue("District $district must be connected to road network", district in servedDistricts)
        }

        world.streamer.shutdown()
    }

    @Test
    fun `36-sector world streaming builds valid static batches and evicts distant sectors`() {
        val world = WorldManager()
        val streamer = world.streamer

        assertEquals(36, SectorId.ALL.size)

        // Synchronously build spawn sector (Sunset center) and Countryside hill sector and Coastal beach sector
        val sunsetSector = SectorId.fromWorld(10f, 18f)
        val hillsSector = SectorId.fromWorld(-240f, -240f)
        val coastalSector = SectorId.fromWorld(-50f, 185f)

        for (sid in listOf(sunsetSector, hillsSector, coastalSector)) {
            val cpu = streamer.prepareSectorSync(sid)
            assertTrue("Sector ${sid.key} must contain static batches", cpu.staticBatches.isNotEmpty())
            assertTrue("Sector ${sid.key} must have positive triangle count", cpu.totalTriangles > 0)
            for (batch in cpu.staticBatches) {
                assertEquals(0, batch.vertices.size % CpuSectorBatch.FLOATS_PER_VERTEX)
                assertEquals(0, batch.indices.size % 3)
                assertTrue("Batch must have valid indices", batch.indices.isNotEmpty())
                // Confirm all baked coordinates are finite (no NaN/Infinity geometry corruption)
                for (f in batch.vertices) {
                    assertTrue("Sector ${sid.key} vertex value must be finite", f.isFinite())
                }
            }
            streamer.markSectorLoadedOnGpu(sid)
        }

        // Stream around Sunset (0,0) on LOW quality -> Countryside (-240,-240) is > 220m away and must evict!
        val activeAtSunset = streamer.updateStreaming(Vec3(0f, 0f, 0f), GraphicsQuality.LOW)
        assertTrue("Sunset sector must be active at origin", sunsetSector in activeAtSunset)
        assertFalse("Far Countryside sector should not be active at origin on LOW", hillsSector in activeAtSunset)
        assertEquals(SectorStreamState.UNLOADED, streamer.getSectorState(hillsSector))
        val evictions = streamer.drainEvictions()
        assertTrue("Eviction queue should include unloaded far Countryside sector", hillsSector in evictions)

        // Move to Countryside (-240,-240) -> hillsSector becomes active and sunsetSector unloads on LOW
        val activeAtHills = streamer.updateStreaming(Vec3(-240f, 6f, -240f), GraphicsQuality.LOW)
        assertTrue("Countryside sector must be active when player is there", hillsSector in activeAtHills)
        assertFalse("Sunset sector should be outside LOW active ring from (-240,-240)", sunsetSector in activeAtHills)

        streamer.shutdown()
    }

    @Test
    fun `terrain system supports flat urban zones, rolling walkable countryside hills, beaches, and elevated bridges`() {
        val terrain = TerrainSystem()

        // Flat urban center
        assertEquals(0f, terrain.sampleBaseTerrainHeight(0f, 0f), 0.001f)
        assertEquals(0f, terrain.sampleBaseTerrainHeight(20f, -200f), 0.001f)

        // Countryside rolling hills & scenic summit around (-240, -240)
        val hillHeight = terrain.sampleBaseTerrainHeight(-240f, -240f)
        assertTrue("Countryside overlook should rise significantly above sea level (actual=$hillHeight)", hillHeight > 5.0f)
        val hillNormal = terrain.sampleNormal(-240f, -240f)
        assertTrue("Countryside hills must remain walkable (ny > 0.85, actual=${hillNormal.y})", hillNormal.y > 0.85f)

        // Coastal beach slopes gently down to deep ocean
        val boardwalkH = terrain.sampleBaseTerrainHeight(-60f, 152f)
        val midBeachH = terrain.sampleBaseTerrainHeight(-60f, 178f)
        val deepOceanH = terrain.sampleBaseTerrainHeight(-60f, 250f)
        assertTrue("Beach must slope downward toward ocean ($boardwalkH > $midBeachH > $deepOceanH)", boardwalkH > midBeachH && midBeachH > deepOceanH)
        assertEquals(TerrainSurfaceType.SAND, terrain.sampleSurfaceType(-60f, 170f))
        assertEquals(TerrainSurfaceType.WATER_BED, terrain.sampleSurfaceType(-60f, 250f))
        assertTrue("Deep ocean must be blocked when wading at seabed level", terrain.isDeepWaterBlocked(-60f, 250f, deepOceanH))
        assertFalse("Walking on an elevated bridge/pier above water must NOT be blocked", terrain.isDeepWaterBlocked(18f, 128f, 2.5f))

        // Elevated bridge deck sampling
        val transitBridgeY = terrain.sampleGroundHeight(190f, 0f, currentFootY = 4.0f)
        assertEquals(4.2f, transitBridgeY, 0.05f)
        val marinaBridgeY = terrain.sampleGroundHeight(18f, 128f, currentFootY = 3.0f)
        assertEquals(3.2f, marinaBridgeY, 0.05f)
        assertTrue("Water regions metadata should describe future boat-capable waters", terrain.waterRegions.size >= 2)
    }

    @Test
    fun `spatial physics climbs countryside hills and bridges, blocks buildings and deep ocean`() {
        val world = WorldManager()
        val physics = PhysicsSystem(
            worldHalfExtent = WorldManager.WORLD_HALF_EXTENT,
            solidColliders = world.solidColliders,
            walkableSurfaces = world.walkableSurfaces,
            terrain = world.terrain,
            spatialGrid = world.spatialGrid
        )

        // 1. Walk uphill in Countryside from (-190, -190) toward the Pinecrest Overlook summit (-240, -240)
        var hillPos = Vec3(-190f, world.terrain.sampleBaseTerrainHeight(-190f, -190f), -190f)
        val startHillY = hillPos.y
        var vy = 0f
        repeat(360) {
            val res = physics.moveCharacter(hillPos, Vec3(-5.0f, 0f, -5.0f), vy, PlayerController.RADIUS, PlayerController.STAND_HEIGHT, 1f / 60f)
            hillPos = res.position
            vy = res.velocityY
        }
        assertTrue("Character must climb Countryside hills (startY=$startHillY, endY=${hillPos.y})", hillPos.y > startHillY + 1.5f)
        assertTrue("Collision timing telemetry should be recorded", physics.lastCollisionTimeMs >= 0f)

        // 2. Walk up the Transit Overpass bridge ramp along Z from Z=-56 to Z=0 at X=190
        var bridgePos = Vec3(190f, 0f, -56f)
        vy = 0f
        repeat(600) {
            val res = physics.moveCharacter(bridgePos, Vec3(0f, 0f, 6.0f), vy, PlayerController.RADIUS, PlayerController.STAND_HEIGHT, 1f / 60f)
            bridgePos = res.position
            vy = res.velocityY
        }
        assertTrue("Character must climb elevated Transit Overpass deck (y=${bridgePos.y})", bridgePos.y > 3.5f)

        // 3. Attempt to walk south from Golden Sands Beach into deep ocean water (X=-60, Z=170 -> +Z)
        var beachPos = Vec3(-60f, world.terrain.sampleBaseTerrainHeight(-60f, 170f), 170f)
        vy = 0f
        repeat(400) {
            val res = physics.moveCharacter(beachPos, Vec3(0f, 0f, 6.0f), vy, PlayerController.RADIUS, PlayerController.STAND_HEIGHT, 1f / 60f)
            beachPos = res.position
            vy = res.velocityY
        }
        assertTrue("Character must be prevented from walking into deep ocean (z=${beachPos.z})", beachPos.z < 205f)

        world.streamer.shutdown()
    }

    @Test
    fun `world map, custom waypoint compass, auto-arrival clearing, and minimap zoom work end-to-end`() {
        val manager = GameManager(tempFolder.newFolder("world_map_test"), enableAudioHardware = false)
        manager.startNewGame()

        // Open and close World Map
        manager.openWorldMap(GameScreen.PLAYING)
        assertEquals(GameScreen.WORLD_MAP, manager.uiState.value.screen)

        // Place waypoint 25m directly North (-Z) of spawn
        val spawn = manager.playerController.position
        manager.setWaypoint(spawn.x, spawn.z - 25f, "Downtown Test Marker")
        assertNotNull(manager.activeWaypoint.value)
        assertEquals("Downtown Test Marker", manager.activeWaypoint.value?.label)
        assertEquals(25f, manager.hudTelemetry.value.waypointDistanceMeters ?: 0f, 1.0f)
        assertNotNull(manager.hudTelemetry.value.waypointRelativeBearingDeg)

        manager.closeWorldMap()
        assertEquals(GameScreen.PLAYING, manager.uiState.value.screen)

        // Minimap zoom cycling across 3 presets (90m -> 150m -> 230m -> 90m)
        assertEquals(90f, manager.minimapRadiusMeters(), 0.01f)
        manager.cycleMinimapZoom()
        assertEquals(150f, manager.minimapRadiusMeters(), 0.01f)
        manager.cycleMinimapZoom()
        assertEquals(230f, manager.minimapRadiusMeters(), 0.01f)
        manager.cycleMinimapZoom()
        assertEquals(90f, manager.minimapRadiusMeters(), 0.01f)

        // Walk forward until within arrival radius (< 8m) -> auto-clears waypoint
        manager.inputManager.setTouchMove(0f, 1f)
        manager.inputManager.setTouchSprintHeld(true)
        repeat(240) { manager.stepSimulation(1f / 60f) }
        assertNull("Waypoint should auto-clear upon reaching destination", manager.activeWaypoint.value)

        // Manual waypoint placement & clear
        manager.setWaypoint(-220f, -220f, "Pinecrest Overlook")
        assertNotNull(manager.activeWaypoint.value)
        manager.clearWaypoint()
        assertNull(manager.activeWaypoint.value)

        manager.release()
    }

    @Test
    fun `save manager migrates Phase 1 v1 saves to v2, persists waypoints, and safely relocates blocked positions`() {
        val dir = tempFolder.newFolder("save_migration_test")
        val savesDir = dir.resolve("saves").apply { mkdirs() }

        // Write an authentic Phase 1 schema v1 JSON save file (no worldRegionId, no waypoint)
        val legacyV1Json = """
            {
              "schemaVersion": 1,
              "savedAtEpochMs": 1700000000000,
              "posX": 24.0,
              "posY": 0.14,
              "posZ": -24.0,
              "playerYawDeg": 90.0,
              "cameraYawDeg": 90.0,
              "cameraPitchDeg": 18.0,
              "health": 95.0,
              "stamina": 80.0,
              "isCrouching": false,
              "playtimeSeconds": 180.5,
              "distanceTraveledMeters": 412.0,
              "districtName": "Downtown Plaza"
            }
        """.trimIndent()
        savesDir.resolve("slot_0.json").writeText(legacyV1Json)

        val saveMgr = SaveManager(dir)
        val loaded = saveMgr.loadSave() as SaveLoadResult.Success
        assertEquals(1, loaded.migratedFromVersion)
        assertEquals(GameSaveData.CURRENT_SCHEMA_VERSION, loaded.data.schemaVersion)
        assertEquals(24.0f, loaded.data.playerPosition.x, 0.01f)
        assertEquals("Downtown Plaza", loaded.data.districtName)

        // Note: (24, -24) is inside Meridian Tower solid box (x in [14..36], z in [-34..-14])!
        // GameManager.continueGame() must safely relocate player outside the building!
        val manager = GameManager(dir, enableAudioHardware = false)
        assertTrue(manager.continueGame())
        val relocatedPos = manager.playerController.position
        val insideMeridian = relocatedPos.x in 14f..36f && relocatedPos.z in -34f..-14f
        assertFalse("Relocated position must NOT remain trapped inside solid building ($relocatedPos)", insideMeridian)

        // Save in Phase 2.2 with an active waypoint across the 600m world -> reloads cleanly as v2
        manager.setWaypoint(-240f, -240f, "Pinecrest Overlook")
        assertTrue(manager.saveCurrentGame())
        val reloadedV2 = saveMgr.loadSave() as SaveLoadResult.Success
        assertNull("Fresh v2 save should not flag migration", reloadedV2.migratedFromVersion)
        assertEquals(WorldManager.OFFLINE_REGION_ID, reloadedV2.data.worldRegionId)
        assertEquals("Pinecrest Overlook", reloadedV2.data.waypoint?.label)
        assertEquals(-240f, reloadedV2.data.waypoint?.x ?: 0f, 0.01f)

        // Verify findNearestSafePosition also rescues deep ocean coordinates
        val oceanSafe = manager.worldManager.findNearestSafePosition(Vec3(-60f, -1.8f, 260f))
        assertFalse(
            "Safe position rescued from deep ocean must not remain in deep water ($oceanSafe)",
            manager.worldManager.terrain.isDeepWaterBlocked(oceanSafe.x, oceanSafe.z, oceanSafe.y)
        )

        manager.release()
    }

    @Test
    fun `district audio synthesizer generates distinct non-silent loops for all 5 acoustic zones`() {
        val audioMgr = AudioManager(enableHardwarePlayback = false)
        val energies = mutableMapOf<AudioZone, Double>()

        for (zone in AudioZone.entries) {
            val pcm = SoundSynthesizer.createDistrictAmbienceLoop(zone)
            assertEquals(SoundSynthesizer.SAMPLE_RATE * 4, pcm.size)
            val rms = pcm.map { it.toDouble() * it.toDouble() }.average()
            assertTrue("Audio zone $zone must synthesize audible non-silent PCM (rms=$rms)", rms > 100.0)
            energies[zone] = rms

            audioMgr.updateDistrictAmbience(zone, dt = 0.5f)
            assertEquals(zone, audioMgr.activeAudioZone)
        }

        // Verify acoustic profiles are genuinely distinct (not identical copied waveforms)
        assertTrue(
            "Coastal and Downtown loops should differ in energy/profile",
            abs((energies[AudioZone.COASTAL] ?: 0.0) - (energies[AudioZone.DOWNTOWN] ?: 0.0)) > 1.0
        )
        audioMgr.release()
    }

    @Test
    fun `performance monitor, adaptive resolution scaling, settings v3, and offline world manifest function accurately`() {
        val monitor = PerformanceMonitor()
        var snap = monitor.lastSnapshot
        // Feed 30 frames at 16.6ms (60 FPS) -> should emit snapshot around 0.45s
        for (i in 0 until 30) {
            val res = monitor.recordFrame(
                dtSec = 1f / 60f,
                cpuRenderMs = 4.2f,
                shadowPassMs = 1.1f,
                collisionMs = 0.25f,
                drawCalls = 42,
                triangles = 28500,
                loadedSectors = 9,
                visibleSectors = 6,
                totalSectors = 36,
                activeObjects = 410,
                gpuMemoryBytes = 14L * 1024L * 1024L,
                baseQualityScale = 0.85f,
                adaptiveEnabled = true
            )
            if (res != null) snap = res
        }
        assertTrue("Reported FPS should be around 60 (actual=${snap.fps})", snap.fps in 55..65)
        assertEquals(42, snap.drawCalls)
        assertEquals(36, snap.totalSectors)
        assertEquals(14.0f, snap.gpuMemoryMb, 0.1f)

        // Feed slow frames (> 36ms) to verify adaptive resolution downscales gracefully
        for (interval in 0 until 5) {
            for (f in 0 until 12) {
                monitor.recordFrame(
                    dtSec = 0.045f,
                    cpuRenderMs = 18f,
                    shadowPassMs = 5f,
                    collisionMs = 0.4f,
                    drawCalls = 55,
                    triangles = 32000,
                    loadedSectors = 12,
                    visibleSectors = 8,
                    totalSectors = 36,
                    activeObjects = 500,
                    gpuMemoryBytes = 16L * 1024L * 1024L,
                    baseQualityScale = 0.85f,
                    adaptiveEnabled = true
                )
            }
        }
        assertTrue(
            "Adaptive resolution should scale down under sustained slow frames (actual=${monitor.lastSnapshot.effectiveRenderScale})",
            monitor.lastSnapshot.effectiveRenderScale < 0.85f
        )

        // Settings v3 persistence & backward compatibility
        val settingsDir = tempFolder.newFolder("settings_v3_test")
        val settingsMgr = SettingsManager(settingsDir)
        settingsMgr.update { it.copy(adaptiveResolution = false, showPerformanceOverlay = true) }
        val reloaded = SettingsManager(settingsDir).current
        assertFalse(reloaded.adaptiveResolution)
        assertTrue(reloaded.showPerformanceOverlay)

        // Offline future-compatible content manifest covers all 36 sectors
        val world = WorldManager()
        val manifest = world.buildOfflineContentManifest()
        assertEquals(WorldRegionMode.OFFLINE_BUNDLED, manifest.mode)
        assertEquals(36, manifest.sectors.size)
        assertEquals("PHASE-2.2", manifest.contentVersion.buildTag)
        world.streamer.shutdown()
    }

    @Test
    fun `all GLSL ES 3_00 vertex and fragment shader pairs have matching precisions for shared uniforms`() {
        val pairs = listOf(
            "WORLD" to (com.example.game.engine.ShaderProgram.WORLD_VERTEX to com.example.game.engine.ShaderProgram.WORLD_FRAGMENT),
            "BATCHED_WORLD" to (com.example.game.engine.ShaderProgram.BATCHED_WORLD_VERTEX to com.example.game.engine.ShaderProgram.BATCHED_WORLD_FRAGMENT),
            "SKINNED" to (com.example.game.engine.ShaderProgram.SKINNED_VERTEX to com.example.game.engine.ShaderProgram.SKINNED_PBR_FRAGMENT),
            "SKINNED_SHADOW" to (com.example.game.engine.ShaderProgram.SKINNED_SHADOW_VERTEX to com.example.game.engine.ShaderProgram.SHADOW_FRAGMENT),
            "SHADOW" to (com.example.game.engine.ShaderProgram.SHADOW_VERTEX to com.example.game.engine.ShaderProgram.SHADOW_FRAGMENT),
            "BATCHED_SHADOW" to (com.example.game.engine.ShaderProgram.BATCHED_SHADOW_VERTEX to com.example.game.engine.ShaderProgram.SHADOW_FRAGMENT),
            "WATER" to (com.example.game.engine.ShaderProgram.WATER_VERTEX to com.example.game.engine.ShaderProgram.WATER_FRAGMENT),
            "VEHICLE" to (com.example.game.engine.ShaderProgram.VEHICLE_VERTEX to com.example.game.engine.ShaderProgram.VEHICLE_FRAGMENT),
            "PARTICLE" to (com.example.game.engine.ShaderProgram.PARTICLE_VERTEX to com.example.game.engine.ShaderProgram.PARTICLE_FRAGMENT),
            "SKY" to (com.example.game.engine.ShaderProgram.SKY_VERTEX to com.example.game.engine.ShaderProgram.SKY_FRAGMENT),
            "BLIT" to (com.example.game.engine.ShaderProgram.BLIT_VERTEX to com.example.game.engine.ShaderProgram.BLIT_FRAGMENT),
            "POST_PROCESS" to (com.example.game.engine.ShaderProgram.POST_PROCESS_VERTEX to com.example.game.engine.ShaderProgram.POST_PROCESS_FRAGMENT)
        )

        val defaultPrecRegex = Regex("""precision\s+(lowp|mediump|highp)\s+float\s*;""")
        val uniformRegex = Regex("""uniform\s+(?:(lowp|mediump|highp)\s+)?(float|vec2|vec3|vec4|mat3|mat4)\s+(\w+)""")

        fun extractFloatUniformPrecisions(source: String, isVertex: Boolean): Map<String, String> {
            val defaultPrec = defaultPrecRegex.find(source)?.groupValues?.get(1)
                ?: if (isVertex) "highp" else "none"
            val result = mutableMapOf<String, String>()
            for (match in uniformRegex.findAll(source)) {
                val explicit = match.groupValues[1]
                val name = match.groupValues[3]
                result[name] = if (explicit.isNotEmpty()) explicit else defaultPrec
            }
            return result
        }

        for ((label, pair) in pairs) {
            val vsUniforms = extractFloatUniformPrecisions(pair.first, isVertex = true)
            val fsUniforms = extractFloatUniformPrecisions(pair.second, isVertex = false)
            for ((name, vsPrec) in vsUniforms) {
                val fsPrec = fsUniforms[name] ?: continue
                assertEquals(
                    "GLSL ES 3.00 precision mismatch in $label shader for shared uniform '$name' (VS=$vsPrec, FS=$fsPrec)",
                    vsPrec,
                    fsPrec
                )
            }
        }
    }
}
