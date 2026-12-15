package com.example.game.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import com.example.game.math.MathUtil
import com.example.game.settings.GameSettings
import com.example.game.world.AudioZone
import java.util.EnumMap
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

/**
 * Generates original, license-free 16-bit 22,050 Hz PCM waveforms for UI clicks,
 * district-specific procedural ambience loops, and broadband physical-model character SFX fallbacks.
 */
object SoundSynthesizer {
    const val SAMPLE_RATE = CharacterFootstepAudioSpec.SAMPLE_RATE_HZ

    fun createFootstep(heavy: Boolean): ShortArray =
        OfflineWavBank.synthesizeFallbackFootstep(
            surface = if (heavy) FootstepSurface.CONCRETE else FootstepSurface.ASPHALT,
            variant = if (heavy) 2 else 1,
            isLand = false
        )

    fun createJump(): ShortArray = OfflineWavBank.synthesizeFallbackJump(variant = 1)

    fun createLand(): ShortArray =
        OfflineWavBank.synthesizeFallbackFootstep(
            surface = FootstepSurface.CONCRETE,
            variant = 1,
            isLand = true
        )

    fun createUiClick(confirm: Boolean): ShortArray {
        val count = (SAMPLE_RATE * (if (confirm) 0.12f else 0.065f)).toInt()
        val out = ShortArray(count)
        val f1 = if (confirm) 580.0 else 440.0
        val f2 = if (confirm) 870.0 else 520.0
        for (i in 0 until count) {
            val t = i.toFloat() / SAMPLE_RATE
            val progress = i.toFloat() / count
            val freq = if (progress < 0.45f) f1 else f2
            val env = exp(-t * 32f)
            val sample = sin(2.0 * PI * freq * t).toFloat() * env * 0.35f
            out[i] = (sample.coerceIn(-1f, 1f) * 32767f).toInt().toShort()
        }
        return out
    }

    fun createUrbanAmbienceLoop(): ShortArray = createDistrictAmbienceLoop(AudioZone.DOWNTOWN)

    /**
     * Synthesizes a seamless 4-second procedural ambience loop tailored to each district's acoustic profile.
     */
    fun createDistrictAmbienceLoop(zone: AudioZone): ShortArray {
        val durationSec = 4.0f
        val count = (SAMPLE_RATE * durationSec).toInt()
        val out = ShortArray(count)
        val rng = Random(2026 + zone.ordinal * 313)
        var brown = 0f
        var pink = 0f

        for (i in 0 until count) {
            val t = i.toFloat() / SAMPLE_RATE
            val white = rng.nextFloat() * 2f - 1f
            brown = (brown * 0.985f + white * 0.015f).coerceIn(-1f, 1f)
            pink = (pink * 0.92f + white * 0.08f).coerceIn(-1f, 1f)

            val sample: Float = when (zone) {
                AudioZone.DOWNTOWN -> {
                    val swell = 0.65f + 0.35f * sin(2.0 * PI * t / durationSec).toFloat()
                    val hum = sin(2.0 * PI * 64.0 * t).toFloat() * 0.032f +
                        sin(2.0 * PI * 96.0 * t).toFloat() * 0.016f
                    brown * 0.42f * swell + hum
                }
                AudioZone.RESIDENTIAL -> {
                    val breeze = brown * (0.28f + 0.14f * sin(2.0 * PI * t / durationSec).toFloat())
                    val b1 = chirp(t, 1.10f, 2400f, 3100f)
                    val b2 = chirp(t, 1.24f, 2600f, 2200f)
                    val b3 = chirp(t, 2.85f, 2100f, 2850f)
                    breeze + (b1 + b2 + b3) * 0.12f
                }
                AudioZone.INDUSTRIAL -> {
                    val throb = 0.72f + 0.28f * sin(2.0 * PI * 1.5 * t).toFloat()
                    val mach = sin(2.0 * PI * 52.0 * t).toFloat() * 0.055f * throb +
                        sin(2.0 * PI * 104.0 * t).toFloat() * 0.024f
                    brown * 0.36f + mach
                }
                AudioZone.COASTAL -> {
                    val waveCycle = (0.5f - 0.5f * cos(2.0 * PI * t / durationSec).toFloat())
                    val surfLow = brown * (0.25f + 0.52f * waveCycle)
                    val surfFoam = pink * (0.04f + 0.18f * waveCycle * waveCycle)
                    surfLow + surfFoam
                }
                AudioZone.FOREST -> {
                    val gust = 0.55f + 0.45f * sin(2.0 * PI * t / durationSec + 0.7).toFloat()
                    val wind = brown * 0.34f * gust + pink * 0.07f * gust
                    val bird = chirp(t, 2.15f, 1950f, 2550f) * 0.10f
                    wind + bird
                }
            }
            out[i] = (sample.coerceIn(-0.65f, 0.65f) * 32767f).toInt().toShort()
        }

        // Click-free loop seam crossfade
        val fade = 440
        for (i in 0 until fade) {
            val alpha = i.toFloat() / fade
            val start = out[i].toFloat()
            val end = out[count - fade + i].toFloat()
            out[i] = (start * alpha + end * (1f - alpha)).toInt().toShort()
        }
        return out
    }

    private fun chirp(t: Float, startSec: Float, fStart: Float, fEnd: Float): Float {
        val dt = t - startSec
        if (dt < 0f || dt > 0.11f) return 0f
        val p = dt / 0.11f
        val env = sin(p * PI).toFloat()
        val freq = fStart + (fEnd - fStart) * p
        return sin(2.0 * PI * freq * dt).toFloat() * env
    }
}

/**
 * Native offline AudioManager (Phase 3.3.4-R6 Upgraded):
 * - Loads 33 original offline WAV assets under `assets/audio/footsteps/` via [OfflineWavBank]
 * - Mixes surface-dependent footsteps (asphalt, concrete, grass, sand, indoor flooring),
 *   gait-scaled movement (crouch, walk, jog, run, sprint), realistic jumps/landings,
 *   randomized anti-repetition pitch/gain/variant selection, and spatial stereo NPC footsteps
 *   through a single pooled [OfflineStereoAudioMixer] (eliminating thread-per-step overhead)
 * - Preserves Master/Music/SFX buses, UI clicks, and seamless district ambience transitions
 */
class AudioManager(
    private val enableHardwarePlayback: Boolean = true,
    assetBytesProvider: ((String) -> ByteArray?)? = null,
    randomSeed: Long = 33406L
) {
    val wavBank = OfflineWavBank(assetBytesProvider)
    val stereoMixer = OfflineStereoAudioMixer(
        sampleRate = CharacterFootstepAudioSpec.SAMPLE_RATE_HZ,
        maxVoices = CharacterFootstepAudioSpec.MAX_SIMULTANEOUS_VOICES,
        enableHardwarePlayback = enableHardwarePlayback
    )

    private val uiClickClip: ShortArray by lazy { SoundSynthesizer.createUiClick(confirm = false) }
    private val uiConfirmClip: ShortArray by lazy { SoundSynthesizer.createUiClick(confirm = true) }
    private val zoneLoops = EnumMap<AudioZone, ShortArray>(AudioZone::class.java)

    // Anti-repetition variation history (tracks last 2 indices per surface for footsteps, last 1 for land/jump)
    private val recentStepVariant1 = IntArray(FootstepSurface.entries.size) { -1 }
    private val recentStepVariant2 = IntArray(FootstepSurface.entries.size) { -1 }
    private val recentLandVariant = IntArray(FootstepSurface.entries.size) { -1 }
    private var recentJumpVariant = -1
    private val rng = Random(randomSeed)

    // Bounded history ring buffer for deterministic verification in unit tests
    private val eventHistory = ArrayDeque<CharacterAudioEventRecord>(64)

    @Volatile
    var sfxGain: Float = 0.76f
        private set

    @Volatile
    var ambienceGain: Float = 0.55f
        private set

    @Volatile
    var activeAudioZone: AudioZone = AudioZone.DOWNTOWN
        private set

    @Volatile
    var lastEvent: CharacterAudioEventRecord? = null
        private set

    @Volatile
    var totalFootstepsPlayed: Int = 0
        private set

    @Volatile
    var totalJumpsPlayed: Int = 0
        private set

    @Volatile
    var totalLandsPlayed: Int = 0
        private set

    private var ambienceTrack: AudioTrack? = null
    private var ambienceRunning = false
    private var lastFootstepSimTimeMs = -10_000L
    private var lastFootstepWallMs = 0L
    private var lastUiTimeMs = 0L
    private var fadeLevel: Float = 1.0f
    private var pendingZone: AudioZone? = null

    val loadedWavCount: Int
        get() {
            wavBank.ensureLoaded()
            return wavBank.loadedWavCount
        }

    val usingBundledWavAssets: Boolean
        get() = wavBank.hasBundledWavAssets

    fun recentEvents(): List<CharacterAudioEventRecord> = synchronized(eventHistory) {
        eventHistory.toList()
    }

    fun clearEventHistory() {
        synchronized(eventHistory) {
            eventHistory.clear()
        }
        lastEvent = null
        totalFootstepsPlayed = 0
        totalJumpsPlayed = 0
        totalLandsPlayed = 0
        lastFootstepSimTimeMs = -10_000L
        lastFootstepWallMs = 0L
    }

    private fun recordEvent(record: CharacterAudioEventRecord) {
        lastEvent = record
        synchronized(eventHistory) {
            if (eventHistory.size >= 64) {
                eventHistory.removeFirst()
            }
            eventHistory.addLast(record)
        }
    }

    private fun getLoopForZone(zone: AudioZone): ShortArray {
        return synchronized(zoneLoops) {
            zoneLoops.getOrPut(zone) { SoundSynthesizer.createDistrictAmbienceLoop(zone) }
        }
    }

    fun applySettings(settings: GameSettings) {
        sfxGain = settings.effectiveSfxGain
        ambienceGain = settings.effectiveMusicGain
        runCatching {
            ambienceTrack?.setVolume((ambienceGain * 0.45f * fadeLevel).coerceIn(0f, 1f))
        }
    }

    /**
     * Smoothly transitions ambient audio loop when the player crosses between districts
     * (Downtown -> Residential -> Coastal -> Industrial -> Forest).
     */
    fun updateDistrictAmbience(targetZone: AudioZone, dt: Float) {
        if (targetZone != activeAudioZone && pendingZone == null) {
            pendingZone = targetZone
        }
        val next = pendingZone
        if (next != null) {
            if (!enableHardwarePlayback) {
                activeAudioZone = next
                pendingZone = null
                fadeLevel = 1.0f
                return
            }
            fadeLevel = (fadeLevel - dt * 1.4f).coerceAtLeast(0f)
            runCatching { ambienceTrack?.setVolume((ambienceGain * 0.45f * fadeLevel).coerceIn(0f, 1f)) }
            if (fadeLevel <= 0.02f) {
                activeAudioZone = next
                pendingZone = null
                if (ambienceRunning) {
                    restartAmbienceTrackForZone(activeAudioZone, initialVolume = 0.02f)
                }
            }
        } else if (fadeLevel < 1.0f) {
            fadeLevel = (fadeLevel + dt * 1.2f).coerceAtMost(1.0f)
            runCatching { ambienceTrack?.setVolume((ambienceGain * 0.45f * fadeLevel).coerceIn(0f, 1f)) }
        }
    }

    fun startAmbience() {
        if (!enableHardwarePlayback || ambienceRunning) return
        restartAmbienceTrackForZone(activeAudioZone, initialVolume = ambienceGain * 0.45f * fadeLevel)
    }

    private fun restartAmbienceTrackForZone(zone: AudioZone, initialVolume: Float) {
        runCatching {
            ambienceTrack?.stop()
            ambienceTrack?.release()
            ambienceTrack = null

            val clip = getLoopForZone(zone)
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build()
            val format = AudioFormat.Builder()
                .setSampleRate(SoundSynthesizer.SAMPLE_RATE)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                .build()
            val track = AudioTrack.Builder()
                .setAudioAttributes(attrs)
                .setAudioFormat(format)
                .setBufferSizeInBytes(clip.size * 2)
                .setTransferMode(AudioTrack.MODE_STATIC)
                .build()
            track.write(clip, 0, clip.size)
            track.setLoopPoints(0, clip.size, -1)
            track.setVolume(initialVolume.coerceIn(0f, 1f))
            track.play()
            ambienceTrack = track
            ambienceRunning = true
        }
    }

    fun pauseAmbience() {
        stereoMixer.onPause()
        runCatching {
            if (ambienceRunning) {
                ambienceTrack?.pause()
                ambienceRunning = false
            }
        }
    }

    fun resumeAmbience() {
        stereoMixer.onResume()
        if (!enableHardwarePlayback) return
        if (ambienceTrack == null) {
            startAmbience()
        } else if (!ambienceRunning) {
            runCatching {
                ambienceTrack?.setVolume((ambienceGain * 0.45f * fadeLevel).coerceIn(0f, 1f))
                ambienceTrack?.play()
                ambienceRunning = true
            }
        }
    }

    /**
     * Plays a realistic, surface-dependent, gait-scaled, anti-repetition player footstep
     * synchronized to the active left/right skeletal heel-strike phase.
     */
    fun playCharacterFootstep(
        surface: FootstepSurface,
        gait: MovementGait,
        footSide: FootSide = FootSide.LEFT,
        speedRatio: Float = 1.0f,
        simTimeSec: Float = -1f
    ): CharacterAudioEventRecord? {
        if (sfxGain <= 0.005f) return null

        val gaitProfile = CharacterFootstepAudioSpec.gaitProfile(gait)
        if (simTimeSec >= 0f) {
            val nowSimMs = (simTimeSec * 1000f).toLong()
            if (nowSimMs - lastFootstepSimTimeMs < gaitProfile.minIntervalMs) return null
            lastFootstepSimTimeMs = nowSimMs
        } else {
            val now = System.currentTimeMillis()
            if (now - lastFootstepWallMs < gaitProfile.minIntervalMs) return null
            lastFootstepWallMs = now
        }

        val surfProfile = CharacterFootstepAudioSpec.surfaceProfile(surface)
        val clips = wavBank.getFootstepClips(surface)
        if (clips.isEmpty()) return null

        val variantIdx = pickStepVariantIndex(surface, clips.size)
        val clip = clips[variantIdx]

        // Bipedal micro-pitch bias + randomized pitch/gain variation prevents robotic repetition
        val footBias = when (footSide) {
            FootSide.LEFT -> CharacterFootstepAudioSpec.BIPEDAL_PITCH_BIAS_LEFT
            FootSide.RIGHT -> CharacterFootstepAudioSpec.BIPEDAL_PITCH_BIAS_RIGHT
            FootSide.BOTH -> 1.0f
        }
        val pitchBase = MathUtil.lerp(gaitProfile.pitchMin, gaitProfile.pitchMax, rng.nextFloat())
        val speedPitchNudge = ((speedRatio.coerceIn(0.6f, 1.4f) - 1f) * 0.06f)
        val finalPitch = (pitchBase * surfProfile.pitchScale * footBias + speedPitchNudge).coerceIn(0.75f, 1.32f)

        val jitter = 1f + (rng.nextFloat() * 2f - 1f) * CharacterFootstepAudioSpec.RANDOM_GAIN_JITTER_FRACTION
        val speedGainScale = MathUtil.lerp(0.84f, 1.08f, ((speedRatio - 0.55f) / 0.85f).coerceIn(0f, 1f))
        val gain = (sfxGain * surfProfile.baseGain * gaitProfile.gainScale * speedGainScale * jitter).coerceIn(0f, 1.0f)

        // Subtle left/right stereo presence (±6%) for organic bipedal grounding
        val pan = when (footSide) {
            FootSide.LEFT -> -0.06f
            FootSide.RIGHT -> 0.06f
            FootSide.BOTH -> 0f
        }
        val angle = ((pan + 1f) * 0.25f * PI).toFloat()
        val leftGain = (cos(angle) * gain).coerceIn(0f, 1f)
        val rightGain = (sin(angle) * gain).coerceIn(0f, 1f)
        val cutoffHz = minOf(gaitProfile.lowPassCutoffHz, surfProfile.brightnessHz)

        stereoMixer.playVoice(
            samples = clip.samples,
            leftGain = leftGain,
            rightGain = rightGain,
            pitchRate = finalPitch,
            lowPassCutoffHz = cutoffHz,
            isNpcVoice = false
        )

        val record = CharacterAudioEventRecord(
            kind = CharacterAudioEventKind.PLAYER_FOOTSTEP,
            surface = surface,
            gait = gait,
            footSide = footSide,
            variantIndex = variantIdx,
            clipPath = clip.path,
            gain = gain,
            pitch = finalPitch,
            lowPassHz = cutoffHz,
            pan = pan,
            leftGain = leftGain,
            rightGain = rightGain,
            distanceMeters = 0f,
            sourceEntityId = 0,
            timestampSec = if (simTimeSec >= 0f) simTimeSec else (System.currentTimeMillis() / 1000f)
        )
        totalFootstepsPlayed++
        recordEvent(record)
        return record
    }

    /**
     * Plays a realistic jump push-off (broadband cloth/push-off clip layered with a subtle
     * surface push-off scuff matching the ground the player launched from).
     */
    fun playCharacterJump(
        surface: FootstepSurface = FootstepSurface.CONCRETE,
        simTimeSec: Float = -1f
    ): CharacterAudioEventRecord? {
        if (sfxGain <= 0.005f) return null
        val jl = CharacterFootstepAudioSpec.jumpAndLand
        val jumpClips = wavBank.getJumpClips()
        if (jumpClips.isEmpty()) return null

        val jumpIdx = pickJumpVariantIndex(jumpClips.size)
        val clip = jumpClips[jumpIdx]
        val pitch = MathUtil.lerp(jl.jumpPitchMin, jl.jumpPitchMax, rng.nextFloat())
        val gain = (sfxGain * jl.jumpGain).coerceIn(0f, 1.0f)
        val centerScale = 0.7071f

        stereoMixer.playVoice(
            samples = clip.samples,
            leftGain = gain * centerScale,
            rightGain = gain * centerScale,
            pitchRate = pitch,
            lowPassCutoffHz = 7400f,
            isNpcVoice = false
        )

        // Subtle surface push-off scuff so jumping off sand/grass/concrete feels physically grounded
        val surfClips = wavBank.getFootstepClips(surface)
        if (surfClips.isNotEmpty()) {
            val scuffIdx = pickStepVariantIndex(surface, surfClips.size)
            val scuffGain = (sfxGain * jl.jumpSurfaceScuffGain * CharacterFootstepAudioSpec.surfaceProfile(surface).baseGain)
                .coerceIn(0f, 0.65f)
            stereoMixer.playVoice(
                samples = surfClips[scuffIdx].samples,
                leftGain = scuffGain * centerScale,
                rightGain = scuffGain * centerScale,
                pitchRate = (pitch * 1.08f).coerceIn(0.85f, 1.32f),
                lowPassCutoffHz = CharacterFootstepAudioSpec.surfaceProfile(surface).brightnessHz,
                isNpcVoice = false
            )
        }

        val record = CharacterAudioEventRecord(
            kind = CharacterAudioEventKind.PLAYER_JUMP,
            surface = surface,
            gait = MovementGait.RUN,
            footSide = FootSide.BOTH,
            variantIndex = jumpIdx,
            clipPath = clip.path,
            gain = gain,
            pitch = pitch,
            lowPassHz = 7400f,
            pan = 0f,
            leftGain = gain * centerScale,
            rightGain = gain * centerScale,
            distanceMeters = 0f,
            sourceEntityId = 0,
            timestampSec = if (simTimeSec >= 0f) simTimeSec else (System.currentTimeMillis() / 1000f)
        )
        totalJumpsPlayed++
        recordEvent(record)
        return record
    }

    /**
     * Plays a realistic surface-dependent, impact-speed-scaled landing sound (heavier & deeper on tall drops).
     */
    fun playCharacterLand(
        surface: FootstepSurface = FootstepSurface.CONCRETE,
        impactSpeedMps: Float = 6.5f,
        simTimeSec: Float = -1f
    ): CharacterAudioEventRecord? {
        if (sfxGain <= 0.005f) return null
        val jl = CharacterFootstepAudioSpec.jumpAndLand
        val surfProfile = CharacterFootstepAudioSpec.surfaceProfile(surface)
        val landClips = wavBank.getLandClips(surface)
        if (landClips.isEmpty()) return null

        val landIdx = pickLandVariantIndex(surface, landClips.size)
        val clip = landClips[landIdx]

        val severity = ((impactSpeedMps - jl.landSoftThresholdMps) /
            (jl.landHardThresholdMps - jl.landSoftThresholdMps).coerceAtLeast(0.5f)).coerceIn(0f, 1f)
        val pitchBase = MathUtil.lerp(jl.landSoftPitch, jl.landHardPitch, severity)
        val pitchJitter = 1f + (rng.nextFloat() * 2f - 1f) * 0.04f
        val finalPitch = (pitchBase * surfProfile.pitchScale * pitchJitter).coerceIn(0.75f, 1.18f)

        val gainScale = MathUtil.lerp(jl.landMinGain, jl.landMaxGain, severity)
        val gain = (sfxGain * gainScale * surfProfile.landGainScale).coerceIn(0f, 1.0f)
        val centerScale = 0.7071f
        val cutoffHz = MathUtil.lerp(surfProfile.brightnessHz * 0.85f, surfProfile.brightnessHz * 1.15f, severity)
            .coerceIn(2200f, 9200f)

        stereoMixer.playVoice(
            samples = clip.samples,
            leftGain = gain * centerScale,
            rightGain = gain * centerScale,
            pitchRate = finalPitch,
            lowPassCutoffHz = cutoffHz,
            isNpcVoice = false
        )

        val record = CharacterAudioEventRecord(
            kind = CharacterAudioEventKind.PLAYER_LAND,
            surface = surface,
            gait = if (severity > 0.6f) MovementGait.SPRINT else MovementGait.WALK,
            footSide = FootSide.BOTH,
            variantIndex = landIdx,
            clipPath = clip.path,
            gain = gain,
            pitch = finalPitch,
            lowPassHz = cutoffHz,
            pan = 0f,
            leftGain = gain * centerScale,
            rightGain = gain * centerScale,
            distanceMeters = 0f,
            sourceEntityId = 0,
            timestampSec = if (simTimeSec >= 0f) simTimeSec else (System.currentTimeMillis() / 1000f)
        )
        totalLandsPlayed++
        recordEvent(record)
        return record
    }

    /**
     * Plays a distance-attenuated, stereo-panned, air-absorbed NPC footstep through the shared stereo mixer.
     */
    fun playSpatialNpcFootstep(
        npcId: Int,
        surface: FootstepSurface,
        isJogging: Boolean,
        footSide: FootSide,
        npcX: Float,
        npcZ: Float,
        listenerX: Float,
        listenerZ: Float,
        listenerYawDeg: Float,
        insideVehicle: Boolean,
        effectiveSfxGain: Float = sfxGain,
        simTimeSec: Float = -1f
    ): CharacterAudioEventRecord? {
        if (effectiveSfxGain <= 0.005f) return null
        val npcSpec = CharacterFootstepAudioSpec.npcSpatial
        val surfProfile = CharacterFootstepAudioSpec.surfaceProfile(surface)
        val gaitScale = if (isJogging) npcSpec.npcJogGainScale else npcSpec.npcWalkGainScale
        val baseGain = (effectiveSfxGain * surfProfile.baseGain * gaitScale).coerceIn(0f, 0.95f)

        val spatial = CharacterFootstepAudioSpec.computeNpcSpatialAudio(
            npcX = npcX,
            npcZ = npcZ,
            listenerX = listenerX,
            listenerZ = listenerZ,
            listenerYawDeg = listenerYawDeg,
            baseGain = baseGain,
            insideVehicle = insideVehicle,
            profile = npcSpec
        )
        if (!spatial.audible) return null

        val clips = wavBank.getFootstepClips(surface)
        if (clips.isEmpty()) return null
        val variantIdx = pickStepVariantIndex(surface, clips.size)
        val clip = clips[variantIdx]

        val gait = if (isJogging) MovementGait.JOG else MovementGait.WALK
        val gp = CharacterFootstepAudioSpec.gaitProfile(gait)
        val footBias = if (footSide == FootSide.RIGHT) {
            CharacterFootstepAudioSpec.BIPEDAL_PITCH_BIAS_RIGHT
        } else {
            CharacterFootstepAudioSpec.BIPEDAL_PITCH_BIAS_LEFT
        }
        val pitch = (MathUtil.lerp(gp.pitchMin, gp.pitchMax, rng.nextFloat()) * surfProfile.pitchScale * footBias)
            .coerceIn(0.78f, 1.25f)
        val cutoffHz = minOf(spatial.lowPassCutoffHz, surfProfile.brightnessHz)

        val accepted = stereoMixer.playVoice(
            samples = clip.samples,
            leftGain = spatial.leftGain,
            rightGain = spatial.rightGain,
            pitchRate = pitch,
            lowPassCutoffHz = cutoffHz,
            isNpcVoice = true,
            maxNpcVoices = npcSpec.maxSimultaneousNpcVoices
        )
        if (!accepted) return null

        val record = CharacterAudioEventRecord(
            kind = CharacterAudioEventKind.NPC_FOOTSTEP,
            surface = surface,
            gait = gait,
            footSide = footSide,
            variantIndex = variantIdx,
            clipPath = clip.path,
            gain = spatial.effectiveGain,
            pitch = pitch,
            lowPassHz = cutoffHz,
            pan = spatial.pan,
            leftGain = spatial.leftGain,
            rightGain = spatial.rightGain,
            distanceMeters = spatial.distanceMeters,
            sourceEntityId = npcId,
            timestampSec = if (simTimeSec >= 0f) simTimeSec else (System.currentTimeMillis() / 1000f)
        )
        recordEvent(record)
        return record
    }

    // Legacy backward-compatible helpers preserved for older callers & tests
    fun playFootstep(heavy: Boolean) {
        playCharacterFootstep(
            surface = FootstepSurface.CONCRETE,
            gait = if (heavy) MovementGait.SPRINT else MovementGait.WALK
        )
    }

    fun playJump() {
        playCharacterJump(surface = FootstepSurface.CONCRETE)
    }

    fun playLand() {
        playCharacterLand(surface = FootstepSurface.CONCRETE, impactSpeedMps = 6.5f)
    }

    fun playUiClick(confirm: Boolean = false) {
        val now = System.currentTimeMillis()
        if (now - lastUiTimeMs < 60L) return
        lastUiTimeMs = now
        val gain = (sfxGain * 0.65f * 0.7071f).coerceIn(0f, 1f)
        if (gain <= 0.01f) return
        stereoMixer.playVoice(
            samples = if (confirm) uiConfirmClip else uiClickClip,
            leftGain = gain,
            rightGain = gain,
            pitchRate = 1.0f,
            lowPassCutoffHz = 9200f,
            isNpcVoice = false
        )
    }

    private fun pickStepVariantIndex(surface: FootstepSurface, count: Int): Int {
        if (count <= 1) return 0
        val s = surface.ordinal
        val last1 = recentStepVariant1[s]
        val last2 = recentStepVariant2[s]
        val avoidTwo = count >= 3
        var picked = rng.nextInt(count)
        for (attempt in 0 until 8) {
            val candidate = (picked + attempt) % count
            if (candidate != last1 && (!avoidTwo || candidate != last2)) {
                picked = candidate
                break
            }
        }
        if (picked == last1) {
            picked = (last1 + 1) % count
        }
        recentStepVariant2[s] = last1
        recentStepVariant1[s] = picked
        return picked
    }

    private fun pickLandVariantIndex(surface: FootstepSurface, count: Int): Int {
        if (count <= 1) return 0
        val s = surface.ordinal
        val last = recentLandVariant[s]
        var picked = rng.nextInt(count)
        if (picked == last) picked = (last + 1) % count
        recentLandVariant[s] = picked
        return picked
    }

    private fun pickJumpVariantIndex(count: Int): Int {
        if (count <= 1) return 0
        var picked = rng.nextInt(count)
        if (picked == recentJumpVariant) picked = (recentJumpVariant + 1) % count
        recentJumpVariant = picked
        return picked
    }

    fun release() {
        stereoMixer.release()
        runCatching {
            ambienceTrack?.stop()
            ambienceTrack?.release()
        }
        ambienceTrack = null
        ambienceRunning = false
    }
}
