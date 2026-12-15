package com.example

import com.example.game.audio.AudioManager
import com.example.game.audio.CharacterAudioEventKind
import com.example.game.audio.CharacterFootstepAudioSpec
import com.example.game.audio.FootSide
import com.example.game.audio.FootstepSurface
import com.example.game.audio.MovementGait
import com.example.game.audio.OfflineStereoAudioMixer
import com.example.game.audio.OfflineWavBank
import com.example.game.core.GameManager
import com.example.game.gltf.GltfLoadResult
import com.example.game.gltf.GltfLoader
import com.example.game.gltf.SkeletalAnimator
import com.example.game.math.Vec3
import com.example.game.npc.NpcAppearanceCatalog
import com.example.game.npc.NpcAudioManager
import com.example.game.npc.NpcInstance
import com.example.game.player.AnimationManager
import com.example.game.player.AnimationState
import com.example.game.settings.GameSettings
import com.example.game.vehicle.VehicleCategory
import com.example.game.vehicle.VehicleSoundProfile
import com.example.game.vehicle.VehicleSoundSynthesizer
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
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Phase 3.3.4-R6 Focused Regression Suite — Character Footstep & Movement Audio Repair:
 * 1. Bundled 33-clip offline WAV asset loading, PCM integrity, and per-surface acoustic diversity
 * 2. World surface classification across all 5 surfaces (Asphalt, Concrete, Grass, Sand, Indoor Flooring)
 * 3. Movement gait scaling (Crouch < Walk < Jog < Run < Sprint) in gain, pitch, and LPF brightness
 * 4. Exact skeletal animation heel-strike synchronization (0.25 Left / 0.75 Right, zero frame-0 phantom step)
 * 5. Anti-repetition variation deck and bipedal L/R pitch/gain randomization
 * 6. Realistic broadband jump takeoff and surface/impact-speed-scaled landings
 * 7. Distance-based spatial stereo NPC footsteps (attenuation, equal-power L/R pan, LPF, vehicle muffling, voice cap)
 * 8. Portable JSON/Markdown spec parity, preserved vehicle audio/bicycle bell/saves/11-repo roadmap & build revision
 */
class Phase334R6FootstepAudioRepairTest {

    private fun resolveRootFile(relativePath: String): File {
        val candidates = listOf(
            File(relativePath),
            File("..", relativePath)
        )
        return candidates.firstOrNull { it.exists() } ?: File(relativePath)
    }

    private fun diskAssetProvider(): (String) -> ByteArray? = { relPath ->
        val file = resolveRootFile("app/src/main/assets/$relPath")
        if (file.isFile) file.readBytes() else null
    }

    @Test
    fun bundledOfflineWavAssetsLoadCleanlyWithDistinctSurfaceSignatures() {
        val bank = OfflineWavBank(diskAssetProvider())
        bank.ensureLoaded()

        assertEquals("All 33 bundled offline WAV clips must load from disk", 33, bank.loadedWavCount)
        assertEquals("Zero fallback clips should be needed when assets are present", 0, bank.fallbackSynthesizedCount)
        assertTrue(bank.hasBundledWavAssets)

        val avgDurBySurface = HashMap<FootstepSurface, Float>()
        for (surface in FootstepSurface.entries) {
            val steps = bank.getFootstepClips(surface)
            val lands = bank.getLandClips(surface)
            assertEquals("Expected 4 step variations for $surface", 4, steps.size)
            assertEquals("Expected 2 land variations for $surface", 2, lands.size)

            var durSum = 0f
            for (clip in steps + lands) {
                assertTrue("Clip ${clip.path} must load from bundled WAV", clip.fromBundledWav)
                assertEquals(CharacterFootstepAudioSpec.SAMPLE_RATE_HZ, clip.sampleRate)
                assertTrue("Clip ${clip.path} must have samples", clip.samples.size > 1500)
                val peak = clip.samples.maxOf { abs(it.toInt()) }
                assertTrue("Clip ${clip.path} must be audible (peak=$peak)", peak > 5000)
                assertTrue("Clip ${clip.path} must not digitally clip (peak=$peak)", peak < 32767)
            }
            for (c in steps) durSum += c.durationSec
            avgDurBySurface[surface] = durSum / steps.size

            // Verify consecutive variations on the same surface are genuinely distinct waveforms
            val s0 = steps[0].samples
            val s1 = steps[1].samples
            val n = minOf(s0.size, s1.size)
            var dot = 0.0
            var e0 = 0.0
            var e1 = 0.0
            for (i in 0 until n) {
                val a = s0[i].toDouble()
                val b = s1[i].toDouble()
                dot += a * b
                e0 += a * a
                e1 += b * b
            }
            val corr = abs(dot / sqrt(e0 * e1).coerceAtLeast(1e-6))
            assertTrue("Variations 1 & 2 on $surface must be distinct (corr=$corr)", corr < 0.45)
        }

        assertTrue(
            "Concrete steps must decay faster than sand steps",
            avgDurBySurface.getValue(FootstepSurface.CONCRETE) < avgDurBySurface.getValue(FootstepSurface.SAND)
        )
        assertTrue(
            "Concrete steps must decay faster than grass steps",
            avgDurBySurface.getValue(FootstepSurface.CONCRETE) < avgDurBySurface.getValue(FootstepSurface.GRASS)
        )

        val jumps = bank.getJumpClips()
        assertEquals("Expected 3 realistic jump variations", 3, jumps.size)
        for (j in jumps) {
            assertTrue(j.fromBundledWav)
            var crossings = 0
            for (i in 1 until j.samples.size) {
                if ((j.samples[i - 1] >= 0 && j.samples[i] < 0) || (j.samples[i - 1] < 0 && j.samples[i] >= 0)) {
                    crossings++
                }
            }
            val zcr = crossings.toFloat() / (j.samples.size - 1)
            assertTrue("Jump clip ${j.path} must be broadband push-off, not pure sine sweep (zcr=$zcr)", zcr > 0.04f)
        }
    }

    @Test
    fun worldManagerAccuratelySamplesAllFiveFootstepSurfaces() {
        val world = WorldManager()

        // 1. ASPHALT: Sunset Avenue roadway & Sunset Market parking lot
        assertEquals(
            "Sunset Avenue road must resolve to ASPHALT",
            FootstepSurface.ASPHALT,
            world.sampleFootstepSurface(0f, 0.02f, 20f)
        )
        assertEquals(
            "Sunset Market parking lot must resolve to ASPHALT",
            FootstepSurface.ASPHALT,
            world.sampleFootstepSurface(24f, 0.16f, 24f)
        )

        // 2. CONCRETE: Default spawn sidewalk & Infinity Park central plaza
        assertEquals(
            "Default spawn sidewalk must resolve to CONCRETE",
            FootstepSurface.CONCRETE,
            world.sampleFootstepSurface(WorldManager.DEFAULT_SPAWN_POS.x, WorldManager.DEFAULT_SPAWN_POS.y, WorldManager.DEFAULT_SPAWN_POS.z)
        )
        assertEquals(
            "Infinity Park central stone plaza must resolve to CONCRETE",
            FootstepSurface.CONCRETE,
            world.sampleFootstepSurface(-40f, 0.20f, -45f)
        )

        // 3. GRASS: Infinity Park lawn & Pinecrest Hills countryside
        assertEquals(
            "Infinity Park lawn must resolve to GRASS",
            FootstepSurface.GRASS,
            world.sampleFootstepSurface(-55f, 0.17f, -25f)
        )
        val hillY = world.getTerrainHeight(-150f, -150f, 2f)
        assertEquals(
            "Pinecrest Hills terrain must resolve to GRASS",
            FootstepSurface.GRASS,
            world.sampleFootstepSurface(-150f, hillY, -150f)
        )

        // 4. SAND: Golden Sands Beach & Residential playground sand
        val beachY = world.getTerrainHeight(-20f, 172f, 0f)
        assertEquals(
            "Golden Sands Beach must resolve to SAND",
            FootstepSurface.SAND,
            world.sampleFootstepSurface(-20f, beachY, 172f)
        )
        assertEquals(
            "Residential playground sandpit must resolve to SAND",
            FootstepSurface.SAND,
            world.sampleFootstepSurface(-150f, 0.19f, 54f)
        )

        // 5. INDOOR_FLOOR: Timber boardwalk/pier, scenic overlook deck, and covered shop arcade awning
        assertEquals(
            "Coastal boardwalk timber deck must resolve to INDOOR_FLOOR",
            FootstepSurface.INDOOR_FLOOR,
            world.sampleFootstepSurface(-60f, 0.22f, 147f)
        )
        assertEquals(
            "Covered Sunset Cafe awning vestibule must resolve to INDOOR_FLOOR",
            FootstepSurface.INDOOR_FLOOR,
            world.sampleFootstepSurface(49.4f, 0.14f, 22f)
        )
    }

    @Test
    fun gaitAcousticScalingDifferentiatesCrouchWalkJogRunAndSprint() {
        val audio = AudioManager(enableHardwarePlayback = false, assetBytesProvider = diskAssetProvider(), randomSeed = 101L)
        audio.applySettings(GameSettings(masterVolume = 1.0f, sfxVolume = 1.0f))

        fun avgMetricsFor(gait: MovementGait): Triple<Float, Float, Float> {
            var gainSum = 0f
            var pitchSum = 0f
            var lpfSum = 0f
            val n = 10
            var t = 1f
            for (i in 0 until n) {
                t += 0.5f
                val rec = audio.playCharacterFootstep(
                    surface = FootstepSurface.CONCRETE,
                    gait = gait,
                    footSide = if (i % 2 == 0) FootSide.LEFT else FootSide.RIGHT,
                    speedRatio = 1.0f,
                    simTimeSec = t
                )
                assertNotNull("Expected footstep event for $gait", rec)
                gainSum += rec!!.gain
                pitchSum += rec.pitch
                lpfSum += rec.lowPassHz
            }
            audio.clearEventHistory()
            return Triple(gainSum / n, pitchSum / n, lpfSum / n)
        }

        val (crouchGain, crouchPitch, crouchLpf) = avgMetricsFor(MovementGait.CROUCH)
        val (walkGain, walkPitch, walkLpf) = avgMetricsFor(MovementGait.WALK)
        val (jogGain, jogPitch, jogLpf) = avgMetricsFor(MovementGait.JOG)
        val (runGain, runPitch, runLpf) = avgMetricsFor(MovementGait.RUN)
        val (sprintGain, sprintPitch, sprintLpf) = avgMetricsFor(MovementGait.SPRINT)

        assertTrue("Crouch must be much quieter than walk ($crouchGain vs $walkGain)", crouchGain < walkGain * 0.72f)
        assertTrue("Walk must be quieter than jog ($walkGain vs $jogGain)", walkGain < jogGain)
        assertTrue("Jog must be quieter than run ($jogGain vs $runGain)", jogGain < runGain)
        assertTrue("Run must be quieter than sprint ($runGain vs $sprintGain)", runGain < sprintGain)

        assertTrue("Crouch must have lower pitch than walk ($crouchPitch vs $walkPitch)", crouchPitch < walkPitch)
        assertTrue("Sprint must have higher pitch than walk ($sprintPitch vs $walkPitch)", sprintPitch > walkPitch)

        assertTrue("Crouch must be warmer/lower LPF than walk ($crouchLpf vs $walkLpf)", crouchLpf < walkLpf)
        assertTrue("Sprint must be brighter/higher LPF than walk ($sprintLpf vs $walkLpf)", sprintLpf >= walkLpf)

        audio.release()
    }

    @Test
    fun skeletalAnimationFootstepsSynchronizeExactlyToLeftAndRightHeelStrikes() {
        val maleBytes = resolveRootFile("app/src/main/assets/models/character_male.glb").readBytes()
        val parsed = GltfLoader.loadGlb(maleBytes, "models/character_male.glb")
        assertTrue("Male GLB must parse cleanly", parsed is GltfLoadResult.Success)
        val asset = (parsed as GltfLoadResult.Success).asset

        val animManager = AnimationManager()
        animManager.bindGltfAsset(asset)
        val animator = animManager.skeletalAnimator!!

        // Switching from IDLE to WALK must NOT emit a phantom frame-0 step
        val firstFrame = animManager.update(AnimationState.WALK, horizontalSpeed = 2.2f, grounded = true, dt = 1f / 60f)
        assertFalse("Clip transition frame 0 must not trigger a phantom mid-swing footstep", firstFrame.footstepTriggered)

        // Step across 2.0 full walk cycles (duration 1.0s each at nominal speed -> exactly 4 heel strikes: L, R, L, R)
        val strikePhases = mutableListOf<Pair<FootSide, Float>>()
        for (f in 0 until 120) {
            val res = animManager.update(AnimationState.WALK, horizontalSpeed = 2.2f, grounded = true, dt = 1f / 60f)
            if (res.footstepTriggered) {
                assertEquals(MovementGait.WALK, res.movementGait)
                strikePhases.add(res.footSide to animator.currentNormalizedPhase)
            }
        }

        assertEquals("2 full walk cycles should emit exactly 4 heel-strike footsteps", 4, strikePhases.size)
        assertEquals(FootSide.LEFT, strikePhases[0].first)
        assertEquals(FootSide.RIGHT, strikePhases[1].first)
        assertEquals(FootSide.LEFT, strikePhases[2].first)
        assertEquals(FootSide.RIGHT, strikePhases[3].first)

        // Every LEFT strike occurs right after 0.25, every RIGHT strike right after 0.75
        for ((side, phase) in strikePhases) {
            val expected = if (side == FootSide.LEFT) 0.25f else 0.75f
            assertTrue("Foot $side fired at phase=$phase instead of ~$expected", abs(phase - expected) < 0.04f)
        }

        // Verify airborne movement emits ZERO footsteps
        var airborneSteps = 0
        for (f in 0 until 60) {
            val res = animManager.update(AnimationState.SPRINT, horizontalSpeed = 8.2f, grounded = false, dt = 1f / 60f)
            if (res.footstepTriggered) airborneSteps++
        }
        assertEquals("Airborne character must never emit footstep triggers", 0, airborneSteps)

        // Verify crouch_walk maps to MovementGait.CROUCH and triggers synchronized footsteps
        var crouchSteps = 0
        for (f in 0 until 120) {
            val res = animManager.update(AnimationState.CROUCH_WALK, horizontalSpeed = 2.0f, grounded = true, dt = 1f / 60f)
            if (res.footstepTriggered) {
                assertEquals(MovementGait.CROUCH, res.movementGait)
                crouchSteps++
            }
        }
        assertTrue("Crouch walking 2s should emit 3..5 synchronized steps (got $crouchSteps)", crouchSteps in 3..5)

        // Direct phase-wrap helper check
        assertTrue(SkeletalAnimator.crossedPhaseMarker(0.24f, 0.26f, 0.25f))
        assertFalse(SkeletalAnimator.crossedPhaseMarker(0.96f, 0.04f, 0.25f))
        assertTrue(SkeletalAnimator.crossedPhaseMarker(0.73f, 0.77f, 0.75f))
    }

    @Test
    fun randomizedVariationsPreventRepetitivePlaybackAcrossAllSurfaces() {
        val audio = AudioManager(enableHardwarePlayback = false, assetBytesProvider = diskAssetProvider(), randomSeed = 777L)
        audio.applySettings(GameSettings(masterVolume = 1.0f, sfxVolume = 1.0f))

        for (surface in FootstepSurface.entries) {
            var t = 0.5f
            var prevVariant = -1
            val seenVariants = HashSet<Int>()
            val pitches = ArrayList<Float>(24)
            for (i in 0 until 24) {
                t += 0.45f
                val rec = audio.playCharacterFootstep(
                    surface = surface,
                    gait = MovementGait.WALK,
                    footSide = if (i % 2 == 0) FootSide.LEFT else FootSide.RIGHT,
                    speedRatio = 1.0f,
                    simTimeSec = t
                )
                assertNotNull(rec)
                assertNotEquals("No immediate repeat allowed on $surface (step $i)", prevVariant, rec!!.variantIndex)
                prevVariant = rec.variantIndex
                seenVariants.add(rec.variantIndex)
                pitches.add(rec.pitch)
            }
            assertEquals("All 4 variations should be exercised over 24 steps on $surface", 4, seenVariants.size)
            val pitchSpan = (pitches.maxOrNull() ?: 0f) - (pitches.minOrNull() ?: 0f)
            assertTrue("Steps on $surface must have organic pitch spread (span=$pitchSpan)", pitchSpan > 0.04f)
            audio.clearEventHistory()
        }

        audio.release()
    }

    @Test
    fun jumpAndLandingAudioRespondToSurfaceAndImpactSpeed() {
        val audio = AudioManager(enableHardwarePlayback = false, assetBytesProvider = diskAssetProvider(), randomSeed = 42L)
        audio.applySettings(GameSettings(masterVolume = 1.0f, sfxVolume = 1.0f))

        // Jump records realistic broadband jump clip + mixes layered surface push-off scuff (2 voices)
        val beforeVoices = audio.stereoMixer.totalSubmittedVoices
        val jumpRec = audio.playCharacterJump(FootstepSurface.SAND, simTimeSec = 1.0f)
        assertNotNull(jumpRec)
        assertEquals(CharacterAudioEventKind.PLAYER_JUMP, jumpRec!!.kind)
        assertEquals(FootstepSurface.SAND, jumpRec.surface)
        assertTrue(jumpRec.clipPath.startsWith("audio/footsteps/jump_"))
        assertEquals(
            "Jump must layer universal push-off clip plus surface push-off scuff",
            beforeVoices + 2,
            audio.stereoMixer.totalSubmittedVoices
        )

        // Soft hop vs hard drop landing scaling
        val softLand = audio.playCharacterLand(FootstepSurface.CONCRETE, impactSpeedMps = 3.0f, simTimeSec = 2.0f)
        val hardLand = audio.playCharacterLand(FootstepSurface.CONCRETE, impactSpeedMps = 11.5f, simTimeSec = 3.0f)
        assertNotNull(softLand)
        assertNotNull(hardLand)
        assertTrue(
            "Hard landing must be louder than soft hop (${hardLand!!.gain} vs ${softLand!!.gain})",
            hardLand.gain > softLand.gain * 1.35f
        )
        assertTrue(
            "Hard landing must have deeper pitch than soft hop (${hardLand.pitch} vs ${softLand.pitch})",
            hardLand.pitch < softLand.pitch
        )

        // All 5 surfaces emit distinct surface-matched landing clips
        for (surface in FootstepSurface.entries) {
            val rec = audio.playCharacterLand(surface, impactSpeedMps = 7.0f, simTimeSec = 4.0f + surface.ordinal)
            assertNotNull(rec)
            assertEquals(surface, rec!!.surface)
            assertTrue(
                "Landing clip ${rec.clipPath} must match surface ${surface.jsonKey}",
                rec.clipPath.contains("land_${surface.jsonKey}_")
            )
        }

        audio.release()
    }

    @Test
    fun spatialNpcFootstepsAttenuatePanFilterAndRespectVoiceCapInStereoMixer() {
        val sharedAudio = AudioManager(enableHardwarePlayback = false, assetBytesProvider = diskAssetProvider(), randomSeed = 99L)
        val settings = GameSettings(masterVolume = 1.0f, sfxVolume = 1.0f, ambientPedestrianAudio = true)
        sharedAudio.applySettings(settings)
        val npcAudio = NpcAudioManager(enableAudioHardware = false, sharedAudioManager = sharedAudio)

        // Listener at (0, 0) facing North (-Z -> yaw = 180 deg).
        // With yaw = 180: forward = (0, -1), right = (-cos(180), sin(180)) = (+1, 0) = +X!
        val listenerX = 0f
        val listenerZ = 0f
        val listenerYaw = 180f

        fun makeNpc(id: Int, x: Float, z: Float, dist: Float): NpcInstance = NpcInstance(id).apply {
            activate(
                id = id,
                spawnSeed = 100 + id,
                appearance = NpcAppearanceCatalog.presets[0],
                spawnPos = Vec3(x, 0.14f, z),
                initialYawDeg = 0f,
                district = DistrictId.SUNSET_DISTRICT
            )
            distanceToPlayer = dist
            horizontalSpeed = 1.4f
            animState = AnimationState.WALK
            footstepSide = FootSide.LEFT
        }

        // 1. Right-side near NPC (x = +3m) -> positive pan, rightGain > leftGain, actual stereo PCM R > L
        val npcRight = makeNpc(1, x = 3.0f, z = 0f, dist = 3.0f)
        val recRight = npcAudio.playSpatialNpcFootstep(
            npc = npcRight,
            surface = FootstepSurface.CONCRETE,
            listenerX = listenerX,
            listenerZ = listenerZ,
            listenerYawDeg = listenerYaw,
            playerInVehicle = false,
            elapsedWorldSec = 1.0f,
            settings = settings
        )
        assertNotNull(recRight)
        assertTrue("NPC to listener's right must pan positive (pan=${recRight!!.pan})", recRight.pan > 0.5f)
        assertTrue("Right gain must exceed left gain", recRight.rightGain > recRight.leftGain * 2.0f)

        // Render stereo PCM block directly from mixer and verify real audio signal energy is stronger on Right channel!
        val pcmBlock = ShortArray(1024 * 2)
        assertTrue(sharedAudio.stereoMixer.mixStereoBlock(pcmBlock, 1024))
        var energyL = 0.0
        var energyR = 0.0
        for (f in 0 until 1024) {
            val l = pcmBlock[f * 2].toDouble()
            val r = pcmBlock[f * 2 + 1].toDouble()
            energyL += l * l
            energyR += r * r
        }
        assertTrue("Stereo mixer must output louder Right channel for right-side NPC (L=$energyL, R=$energyR)", energyR > energyL * 3.0)
        sharedAudio.stereoMixer.clearAllVoices()

        // 2. Left-side mid-distance NPC (x = -10m) -> negative pan, quieter & lower LPF than 3m NPC
        npcAudio.update(dt = 0.05f, nearbyVisibleNpcs = 4, settings = settings)
        val npcLeftFar = makeNpc(2, x = -10.0f, z = 0f, dist = 10.0f)
        val recLeft = npcAudio.playSpatialNpcFootstep(
            npc = npcLeftFar,
            surface = FootstepSurface.GRASS,
            listenerX = listenerX,
            listenerZ = listenerZ,
            listenerYawDeg = listenerYaw,
            playerInVehicle = false,
            elapsedWorldSec = 2.0f,
            settings = settings
        )
        assertNotNull(recLeft)
        assertTrue("NPC to listener's left must pan negative (pan=${recLeft!!.pan})", recLeft.pan < -0.5f)
        assertTrue("Left gain must exceed right gain", recLeft.leftGain > recLeft.rightGain * 2.0f)
        assertTrue("10m NPC must be quieter than 3m NPC (${recLeft.gain} vs ${recRight.gain})", recLeft.gain < recRight.gain * 0.55f)
        assertTrue("10m NPC must have lower air-absorption LPF than 3m NPC", recLeft.lowPassHz < recRight.lowPassHz)
        assertEquals(FootstepSurface.GRASS, recLeft.surface)

        // 3. Out-of-range NPC (22m > 18m max range) -> silently culled
        npcAudio.update(dt = 0.05f, nearbyVisibleNpcs = 4, settings = settings)
        val npcTooFar = makeNpc(3, x = 22.0f, z = 0f, dist = 22.0f)
        assertNull(
            "NPC beyond 18m max distance must be culled",
            npcAudio.playSpatialNpcFootstep(npcTooFar, FootstepSurface.ASPHALT, listenerX, listenerZ, listenerYaw, false, 3.0f, settings)
        )

        // 4. Inside-vehicle cabin muffling significantly reduces NPC footstep gain
        npcAudio.update(dt = 0.05f, nearbyVisibleNpcs = 4, settings = settings)
        val npcNearCar = makeNpc(4, x = 3.0f, z = 0f, dist = 3.0f)
        val recInCar = npcAudio.playSpatialNpcFootstep(
            npc = npcNearCar,
            surface = FootstepSurface.CONCRETE,
            listenerX = listenerX,
            listenerZ = listenerZ,
            listenerYawDeg = listenerYaw,
            playerInVehicle = true,
            elapsedWorldSec = 4.0f,
            settings = settings
        )
        assertNotNull(recInCar)
        assertTrue(
            "Enclosed vehicle cabin must muffle outside pedestrian footsteps (${recInCar!!.gain} vs ${recRight.gain})",
            recInCar.gain < recRight.gain * 0.40f
        )

        // 5. Simultaneous NPC voice cap (<= 5) enforced cleanly under crowded bursts
        sharedAudio.stereoMixer.clearAllVoices()
        for (i in 10 until 20) {
            sharedAudio.playSpatialNpcFootstep(
                npcId = i,
                surface = FootstepSurface.ASPHALT,
                isJogging = false,
                footSide = FootSide.LEFT,
                npcX = 2.0f + (i - 10) * 0.5f,
                npcZ = 0f,
                listenerX = 0f,
                listenerZ = 0f,
                listenerYawDeg = 180f,
                insideVehicle = false,
                effectiveSfxGain = 1.0f,
                simTimeSec = 5.0f
            )
        }
        assertTrue(
            "Active NPC voices must never exceed maxSimultaneousNpcVoices (5)",
            sharedAudio.stereoMixer.activeNpcVoiceCount() <= CharacterFootstepAudioSpec.npcSpatial.maxSimultaneousNpcVoices
        )

        // 6. Setting ambientPedestrianAudio = false silences NPC footsteps completely
        npcAudio.update(dt = 0.05f, nearbyVisibleNpcs = 4, settings = settings)
        val mutedSettings = settings.copy(ambientPedestrianAudio = false)
        assertNull(
            npcAudio.playSpatialNpcFootstep(makeNpc(25, 2f, 0f, 2f), FootstepSurface.CONCRETE, 0f, 0f, 180f, false, 6.0f, mutedSettings)
        )

        npcAudio.release()
        sharedAudio.release()
    }

    @Test
    fun portableSpecParityVehicleAudioPreservationEndToEndWalkJumpLandAndBuildRevision() {
        // 1. Build revision (forward-compatible across Phase 3.3.4-R6+)
        assertTrue(BuildConfig.BUILD_REVISION.startsWith("PHASE-3.3.4-R"))
        assertTrue(BuildConfig.VERSION_NAME.startsWith("3.3.4-R"))
        assertTrue(BuildConfig.VERSION_CODE >= 19)

        // 2. Portable JSON & Markdown spec 1:1 parity
        val jsonText = resolveRootFile("app/src/main/assets/specs/character_footstep_audio_specs.json").readText()
        assertTrue(jsonText.contains("\"specId\": \"${CharacterFootstepAudioSpec.SPEC_ID}\""))
        assertTrue(jsonText.contains("\"revision\": \"PHASE-3.3.4-R6\""))
        assertTrue(jsonText.contains("\"leftHeelStrikePhase\": ${CharacterFootstepAudioSpec.LEFT_HEEL_STRIKE_PHASE}"))
        assertTrue(jsonText.contains("\"rightHeelStrikePhase\": ${CharacterFootstepAudioSpec.RIGHT_HEEL_STRIKE_PHASE}"))
        assertTrue(jsonText.contains("\"maxDistanceMeters\": ${CharacterFootstepAudioSpec.npcSpatial.maxDistanceMeters}"))
        for (surface in FootstepSurface.entries) {
            assertTrue("JSON spec missing surface ${surface.jsonKey}", jsonText.contains("\"${surface.jsonKey}\""))
        }
        for (gait in MovementGait.entries) {
            assertTrue("JSON spec missing gait ${gait.jsonKey}", jsonText.contains("\"${gait.jsonKey}\""))
        }
        for (assetPath in CharacterFootstepAudioSpec.allAssetPaths()) {
            assertTrue("JSON spec missing clip $assetPath", jsonText.contains("\"$assetPath\""))
            assertTrue("Bundled WAV file missing on disk: $assetPath", resolveRootFile("app/src/main/assets/$assetPath").isFile)
        }

        val mdText = resolveRootFile("CHARACTER_FOOTSTEP_AUDIO_SPEC.md").readText()
        assertTrue(mdText.contains("PHASE-3.3.4-R6"))
        assertTrue(mdText.contains("Android"))
        assertTrue(mdText.contains("Linux"))
        assertTrue(mdText.contains("Windows"))
        assertTrue(mdText.contains("AudioStreamPlayer3D"))

        // 3. Vehicle audio & bicycle bell preserved untouched
        for (profile in VehicleSoundProfile.entries) {
            assertTrue("Vehicle engine loop missing for $profile", VehicleSoundSynthesizer.synthesizeEngineLoop(profile).isNotEmpty())
        }
        assertTrue("Bicycle bell cue must remain intact", VehicleSoundSynthesizer.synthesizeHorn(VehicleCategory.BICYCLE).isNotEmpty())
        assertTrue("Car horn cue must remain intact", VehicleSoundSynthesizer.synthesizeHorn(VehicleCategory.SPORTS_CAR).isNotEmpty())

        // 4. End-to-end GameManager simulation: bundled WAVs load, walking + jumping + landing trigger real surface events, saves work
        val tempDir = File(System.getProperty("java.io.tmpdir"), "pi_r6_e2e_${System.nanoTime()}").apply { mkdirs() }
        try {
            val gm = GameManager(
                storageDir = tempDir,
                assetBytesProvider = diskAssetProvider(),
                enableAudioHardware = false
            )
            gm.startNewGame()
            assertEquals("GameManager AudioManager must load all 33 bundled WAV assets", 33, gm.audioManager.loadedWavCount)

            // Walk forward on spawn concrete sidewalk for 1.5 seconds
            for (f in 0 until 90) {
                gm.inputManager.setTouchMove(0f, 0.42f)
                gm.stepSimulation(1f / 60f)
            }
            assertTrue("Walking on spawn sidewalk must trigger footsteps", gm.audioManager.totalFootstepsPlayed >= 2)
            assertTrue(
                "Footsteps on spawn sidewalk must resolve to CONCRETE",
                gm.audioManager.recentEvents().any {
                    it.kind == CharacterAudioEventKind.PLAYER_FOOTSTEP && it.surface == FootstepSurface.CONCRETE
                }
            )

            // Jump & land cleanly
            gm.inputManager.setTouchMove(0f, 0f)
            gm.inputManager.triggerJump()
            for (f in 0 until 75) {
                gm.stepSimulation(1f / 60f)
            }
            assertTrue("Jump must trigger realistic jump event", gm.audioManager.totalJumpsPlayed >= 1)
            assertTrue("Landing must trigger surface landing event", gm.audioManager.totalLandsPlayed >= 1)

            // Save & reload compatibility preserved
            assertTrue("Saving game must continue working cleanly", gm.saveCurrentGame())
            gm.returnToMainMenu()
            assertTrue("Continuing saved game must continue working cleanly", gm.continueGame())
            gm.release()
        } finally {
            tempDir.deleteRecursively()
        }

        // 5. 11-repository integration roadmap preserved untouched (no unrelated repos integrated)
        val trackerText = resolveRootFile("REPOSITORY_INTEGRATION_TRACKER.md").readText()
        assertTrue(trackerText.contains("Godot Engine"))
        assertTrue(trackerText.contains("Jolt Physics"))
        assertTrue(trackerText.contains("MeshOptimizer"))
    }
}
