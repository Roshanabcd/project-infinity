package com.example.game.npc

import com.example.game.audio.AudioManager
import com.example.game.audio.CharacterAudioEventRecord
import com.example.game.audio.CharacterFootstepAudioSpec
import com.example.game.audio.FootSide
import com.example.game.audio.FootstepSurface
import com.example.game.settings.GameSettings
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin

/**
 * Phase 3.1 + Phase 3.3.4-R6 Offline Spatial Pedestrian Audio Manager:
 * - Routes realistic surface-dependent, stereo-panned, distance-attenuated, air-absorbed NPC footsteps
 *   through the shared [AudioManager] pooled [com.example.game.audio.OfflineStereoAudioMixer] (zero
 *   thread-per-step overhead, max 5 simultaneous NPC voices, per-NPC + global stagger cooldowns)
 * - Preserves friendly greeting acknowledgment and startled reaction cues
 * - Tracks gentle ambient crowd murmur intensity scaled by nearby visible pedestrian density
 * - Supports `enableAudioHardware = false` for deterministic JVM unit tests
 */
class NpcAudioManager(
    private val enableAudioHardware: Boolean = true,
    sharedAudioManager: AudioManager? = null
) {
    companion object {
        private const val SAMPLE_RATE = CharacterFootstepAudioSpec.SAMPLE_RATE_HZ
        private const val MAX_FOOTSTEP_RANGE = 18.0f
        private const val MAX_REACTION_RANGE = 22.0f
    }

    private val ownAudioManager: AudioManager? = if (sharedAudioManager == null) {
        AudioManager(enableHardwarePlayback = enableAudioHardware)
    } else {
        null
    }
    private val audioEngine: AudioManager = sharedAudioManager ?: ownAudioManager!!

    @Volatile
    private var paused: Boolean = false
    @Volatile
    private var released: Boolean = false

    private var footstepGlobalCooldownSec: Float = 0f
    private var reactionCooldownSec: Float = 0f
    private var greetingCooldownSec: Float = 0f

    var currentCrowdAmbienceGain: Float = 0f
        private set
    var lastPlayedCueGain: Float = 0f
        private set
    var lastPlayedFootstepPan: Float = 0f
        private set
    var lastPlayedFootstepSurface: FootstepSurface? = null
        private set
    var lastFootstepRecord: CharacterAudioEventRecord? = null
        private set
    var totalCuesTriggered: Int = 0
        private set
    var totalSpatialFootstepsTriggered: Int = 0
        private set

    private val greetingPcm: ShortArray by lazy { synthesizeGreetingAck() }
    private val startledPcm: ShortArray by lazy { synthesizeStartledCue() }

    fun update(
        dt: Float,
        nearbyVisibleNpcs: Int,
        settings: GameSettings
    ) {
        val safeDt = dt.coerceIn(0f, 0.05f)
        if (footstepGlobalCooldownSec > 0f) {
            footstepGlobalCooldownSec = (footstepGlobalCooldownSec - safeDt).coerceAtLeast(0f)
        }
        if (reactionCooldownSec > 0f) {
            reactionCooldownSec = (reactionCooldownSec - safeDt).coerceAtLeast(0f)
        }
        if (greetingCooldownSec > 0f) {
            greetingCooldownSec = (greetingCooldownSec - safeDt).coerceAtLeast(0f)
        }

        val effectiveMaster = effectiveVolume(settings)
        val densityNorm = (nearbyVisibleNpcs / 14f).coerceIn(0f, 1f)
        currentCrowdAmbienceGain = if (paused || released || !settings.ambientPedestrianAudio) {
            0f
        } else {
            densityNorm * 0.24f * effectiveMaster
        }
    }

    /**
     * Phase 3.3.4-R6 distance-based spatial stereo NPC footstep using actual ground surface,
     * listener camera orientation, per-NPC cooldown, global stagger, and vehicle cabin muffling.
     */
    fun playSpatialNpcFootstep(
        npc: NpcInstance,
        surface: FootstepSurface,
        listenerX: Float,
        listenerZ: Float,
        listenerYawDeg: Float,
        playerInVehicle: Boolean,
        elapsedWorldSec: Float,
        settings: GameSettings
    ): CharacterAudioEventRecord? {
        if (paused || released || !settings.ambientPedestrianAudio) return null
        val npcSpec = CharacterFootstepAudioSpec.npcSpatial
        if (footstepGlobalCooldownSec > 0f) return null
        if (elapsedWorldSec - npc.lastFootstepAudioTimeSec < npcSpec.perNpcMinIntervalSec) return null
        if (npc.distanceToPlayer >= npcSpec.maxDistanceMeters) return null

        val effVol = effectiveVolume(settings)
        if (effVol <= 0.005f) return null

        val isJogging = npc.animState == com.example.game.player.AnimationState.JOG || npc.horizontalSpeed > 2.3f
        val record = audioEngine.playSpatialNpcFootstep(
            npcId = npc.npcId,
            surface = surface,
            isJogging = isJogging,
            footSide = npc.footstepSide,
            npcX = npc.x,
            npcZ = npc.z,
            listenerX = listenerX,
            listenerZ = listenerZ,
            listenerYawDeg = listenerYawDeg,
            insideVehicle = playerInVehicle,
            effectiveSfxGain = effVol,
            simTimeSec = elapsedWorldSec
        ) ?: return null

        npc.lastFootstepAudioTimeSec = elapsedWorldSec
        footstepGlobalCooldownSec = npcSpec.globalMinIntervalSec
        lastPlayedCueGain = record.gain
        lastPlayedFootstepPan = record.pan
        lastPlayedFootstepSurface = record.surface
        lastFootstepRecord = record
        totalCuesTriggered++
        totalSpatialFootstepsTriggered++
        return record
    }

    /**
     * Backward-compatible distance-only NPC footstep helper (delegates cleanly to the spatial WAV engine).
     */
    fun playNpcFootstep(
        distanceMeters: Float,
        settings: GameSettings,
        surface: FootstepSurface = FootstepSurface.CONCRETE
    ) {
        if (paused || released || !settings.ambientPedestrianAudio) return
        if (footstepGlobalCooldownSec > 0f || distanceMeters >= MAX_FOOTSTEP_RANGE) return
        val effVol = effectiveVolume(settings)
        if (effVol <= 0.005f) return

        val record = audioEngine.playSpatialNpcFootstep(
            npcId = -1,
            surface = surface,
            isJogging = false,
            footSide = FootSide.LEFT,
            npcX = 0f,
            npcZ = distanceMeters.coerceAtLeast(0f),
            listenerX = 0f,
            listenerZ = 0f,
            listenerYawDeg = 0f,
            insideVehicle = false,
            effectiveSfxGain = effVol
        ) ?: return

        footstepGlobalCooldownSec = CharacterFootstepAudioSpec.npcSpatial.globalMinIntervalSec
        lastPlayedCueGain = record.gain
        lastPlayedFootstepPan = record.pan
        lastPlayedFootstepSurface = record.surface
        lastFootstepRecord = record
        totalCuesTriggered++
        totalSpatialFootstepsTriggered++
    }

    fun playNpcGreeting(distanceMeters: Float, settings: GameSettings) {
        if (paused || released || !settings.ambientPedestrianAudio) return
        if (greetingCooldownSec > 0f || distanceMeters > MAX_REACTION_RANGE) return
        val gain = computeAttenuatedGain(distanceMeters, MAX_REACTION_RANGE, 0.42f, settings)
        if (gain <= 0.01f) return
        greetingCooldownSec = 0.45f
        triggerVoiceCue(greetingPcm, gain)
    }

    fun playNpcStartled(distanceMeters: Float, settings: GameSettings) {
        if (paused || released || !settings.ambientPedestrianAudio) return
        if (reactionCooldownSec > 0f || distanceMeters > MAX_REACTION_RANGE) return
        val gain = computeAttenuatedGain(distanceMeters, MAX_REACTION_RANGE, 0.48f, settings)
        if (gain <= 0.01f) return
        reactionCooldownSec = 0.70f
        triggerVoiceCue(startledPcm, gain)
    }

    fun computeAttenuatedGain(
        distanceMeters: Float,
        maxRangeMeters: Float,
        baseGain: Float,
        settings: GameSettings
    ): Float {
        if (!settings.ambientPedestrianAudio) return 0f
        val vol = effectiveVolume(settings)
        if (vol <= 0.001f) return 0f
        val d = distanceMeters.coerceAtLeast(0f)
        if (d >= maxRangeMeters) return 0f
        val refDist = CharacterFootstepAudioSpec.npcSpatial.refDistanceMeters.coerceAtMost(maxRangeMeters * 0.4f)
        val falloff = if (d <= refDist) {
            1f
        } else {
            val norm = ((d - refDist) / (maxRangeMeters - refDist).coerceAtLeast(0.1f)).coerceIn(0f, 1f)
            (1f - norm).toDouble().pow(CharacterFootstepAudioSpec.npcSpatial.rolloffExponent.toDouble()).toFloat()
        }
        return (falloff * baseGain * vol).coerceIn(0f, 0.85f)
    }

    private fun effectiveVolume(settings: GameSettings): Float = settings.effectiveSfxGain

    private fun triggerVoiceCue(pcm: ShortArray, gain: Float) {
        lastPlayedCueGain = gain
        totalCuesTriggered++
        val stereo = gain * 0.7071f
        audioEngine.stereoMixer.playVoice(
            samples = pcm,
            leftGain = stereo,
            rightGain = stereo,
            pitchRate = 1.0f,
            lowPassCutoffHz = 7800f,
            isNpcVoice = true
        )
    }

    private fun synthesizeGreetingAck(): ShortArray {
        val len = (SAMPLE_RATE * 0.16).toInt()
        val out = ShortArray(len)
        for (i in 0 until len) {
            val t = i.toFloat() / SAMPLE_RATE
            val freq = if (t < 0.07f) 340.0 else 430.0
            val env = sin(PI * (i.toDouble() / len)).toFloat() * exp(-t * 9f)
            val s = (sin(2.0 * PI * freq * t) * 0.7 + sin(2.0 * PI * freq * 2.0 * t) * 0.25).toFloat()
            out[i] = (s * env * 15000f).toInt().coerceIn(-32767, 32767).toShort()
        }
        return out
    }

    private fun synthesizeStartledCue(): ShortArray {
        val len = (SAMPLE_RATE * 0.14).toInt()
        val out = ShortArray(len)
        for (i in 0 until len) {
            val t = i.toFloat() / SAMPLE_RATE
            val freq = 280.0 + t * 950.0
            val env = exp(-t * 16f)
            val s = sin(2.0 * PI * freq * t).toFloat()
            out[i] = (s * env * 16000f).toInt().coerceIn(-32767, 32767).toShort()
        }
        return out
    }

    fun onPause() {
        paused = true
        ownAudioManager?.pauseAmbience()
    }

    fun onResume() {
        paused = false
        ownAudioManager?.resumeAmbience()
    }

    fun release() {
        released = true
        paused = true
        ownAudioManager?.release()
    }
}
