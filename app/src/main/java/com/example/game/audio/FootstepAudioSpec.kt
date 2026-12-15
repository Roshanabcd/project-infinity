package com.example.game.audio

import com.example.game.math.MathUtil
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Canonical walkable surface categories matching `assets/specs/character_footstep_audio_specs.json`.
 * Shared across Android (`InfinityEngine`), Linux (Godot 4), and Windows (Godot 4).
 */
enum class FootstepSurface(
    val jsonKey: String,
    val displayName: String
) {
    ASPHALT("asphalt", "Asphalt"),
    CONCRETE("concrete", "Concrete"),
    GRASS("grass", "Grass"),
    SAND("sand", "Sand"),
    INDOOR_FLOOR("indoor_floor", "Indoor Flooring");

    companion object {
        fun fromJsonKey(key: String): FootstepSurface? = entries.firstOrNull { it.jsonKey == key }
    }
}

/**
 * Character movement gait categories controlling volume, pitch envelope, spectral brightness,
 * and minimum inter-step cadence protection.
 */
enum class MovementGait(val jsonKey: String) {
    CROUCH("crouch"),
    WALK("walk"),
    JOG("jog"),
    RUN("run"),
    SPRINT("sprint");

    companion object {
        fun fromJsonKey(key: String): MovementGait? = entries.firstOrNull { it.jsonKey == key }
    }
}

enum class FootSide {
    LEFT,
    RIGHT,
    BOTH
}

enum class CharacterAudioEventKind {
    PLAYER_FOOTSTEP,
    PLAYER_JUMP,
    PLAYER_LAND,
    NPC_FOOTSTEP
}

data class SurfaceAudioProfile(
    val surface: FootstepSurface,
    val baseGain: Float,
    val pitchScale: Float,
    val brightnessHz: Float,
    val landGainScale: Float,
    val footstepClips: List<String>,
    val landClips: List<String>
)

data class GaitAudioProfile(
    val gait: MovementGait,
    val gainScale: Float,
    val pitchMin: Float,
    val pitchMax: Float,
    val lowPassCutoffHz: Float,
    val minIntervalMs: Long
)

data class JumpLandAudioProfile(
    val jumpGain: Float = 0.56f,
    val jumpSurfaceScuffGain: Float = 0.34f,
    val jumpPitchMin: Float = 0.93f,
    val jumpPitchMax: Float = 1.07f,
    val jumpClips: List<String> = listOf(
        "audio/footsteps/jump_01.wav",
        "audio/footsteps/jump_02.wav",
        "audio/footsteps/jump_03.wav"
    ),
    val landSoftThresholdMps: Float = 2.5f,
    val landHardThresholdMps: Float = 9.5f,
    val landMinGain: Float = 0.56f,
    val landMaxGain: Float = 1.08f,
    val landSoftPitch: Float = 1.02f,
    val landHardPitch: Float = 0.88f
)

data class NpcSpatialAudioProfile(
    val refDistanceMeters: Float = 1.8f,
    val maxDistanceMeters: Float = 18.0f,
    val rolloffExponent: Float = 1.65f,
    val stereoPanStrength: Float = 0.85f,
    val distanceLowPassMinHz: Float = 950.0f,
    val distanceLowPassMaxHz: Float = 6500.0f,
    val maxSimultaneousNpcVoices: Int = 5,
    val perNpcMinIntervalSec: Float = 0.24f,
    val globalMinIntervalSec: Float = 0.045f,
    val npcWalkGainScale: Float = 0.54f,
    val npcJogGainScale: Float = 0.72f,
    val mutedInsideVehicleScale: Float = 0.28f
)

data class SpatialFootstepComputation(
    val audible: Boolean,
    val distanceMeters: Float,
    val attenuation: Float,
    val effectiveGain: Float,
    val pan: Float,
    val leftGain: Float,
    val rightGain: Float,
    val lowPassCutoffHz: Float
)

data class CharacterAudioEventRecord(
    val kind: CharacterAudioEventKind,
    val surface: FootstepSurface,
    val gait: MovementGait,
    val footSide: FootSide,
    val variantIndex: Int,
    val clipPath: String,
    val gain: Float,
    val pitch: Float,
    val lowPassHz: Float,
    val pan: Float,
    val leftGain: Float,
    val rightGain: Float,
    val distanceMeters: Float,
    val sourceEntityId: Int,
    val timestampSec: Float
)

/**
 * Engine-independent Character Footstep & Movement Audio Specification mirroring
 * `app/src/main/assets/specs/character_footstep_audio_specs.json` 1:1.
 */
object CharacterFootstepAudioSpec {
    const val SCHEMA_VERSION = 1
    const val SPEC_ID = "character_footstep_audio_v1"
    const val REVISION = "PHASE-3.3.4-R6"
    const val SPEC_ASSET_PATH = "specs/character_footstep_audio_specs.json"

    const val SAMPLE_RATE_HZ = 22050
    const val BIT_DEPTH = 16
    const val SOURCE_CHANNELS = 1
    const val MIXER_OUTPUT_CHANNELS = 2
    const val MAX_SIMULTANEOUS_VOICES = 12

    const val LEFT_HEEL_STRIKE_PHASE = 0.25f
    const val RIGHT_HEEL_STRIKE_PHASE = 0.75f
    const val BIPEDAL_PITCH_BIAS_LEFT = 0.985f
    const val BIPEDAL_PITCH_BIAS_RIGHT = 1.015f
    const val RANDOM_GAIN_JITTER_FRACTION = 0.06f
    const val NO_IMMEDIATE_REPEAT_HISTORY_SIZE = 2

    val surfaces: Map<FootstepSurface, SurfaceAudioProfile> = mapOf(
        FootstepSurface.ASPHALT to SurfaceAudioProfile(
            surface = FootstepSurface.ASPHALT,
            baseGain = 0.88f,
            pitchScale = 1.00f,
            brightnessHz = 5400f,
            landGainScale = 1.00f,
            footstepClips = listOf(
                "audio/footsteps/step_asphalt_01.wav",
                "audio/footsteps/step_asphalt_02.wav",
                "audio/footsteps/step_asphalt_03.wav",
                "audio/footsteps/step_asphalt_04.wav"
            ),
            landClips = listOf(
                "audio/footsteps/land_asphalt_01.wav",
                "audio/footsteps/land_asphalt_02.wav"
            )
        ),
        FootstepSurface.CONCRETE to SurfaceAudioProfile(
            surface = FootstepSurface.CONCRETE,
            baseGain = 0.92f,
            pitchScale = 1.03f,
            brightnessHz = 6400f,
            landGainScale = 1.04f,
            footstepClips = listOf(
                "audio/footsteps/step_concrete_01.wav",
                "audio/footsteps/step_concrete_02.wav",
                "audio/footsteps/step_concrete_03.wav",
                "audio/footsteps/step_concrete_04.wav"
            ),
            landClips = listOf(
                "audio/footsteps/land_concrete_01.wav",
                "audio/footsteps/land_concrete_02.wav"
            )
        ),
        FootstepSurface.GRASS to SurfaceAudioProfile(
            surface = FootstepSurface.GRASS,
            baseGain = 0.78f,
            pitchScale = 0.97f,
            brightnessHz = 4600f,
            landGainScale = 0.88f,
            footstepClips = listOf(
                "audio/footsteps/step_grass_01.wav",
                "audio/footsteps/step_grass_02.wav",
                "audio/footsteps/step_grass_03.wav",
                "audio/footsteps/step_grass_04.wav"
            ),
            landClips = listOf(
                "audio/footsteps/land_grass_01.wav",
                "audio/footsteps/land_grass_02.wav"
            )
        ),
        FootstepSurface.SAND to SurfaceAudioProfile(
            surface = FootstepSurface.SAND,
            baseGain = 0.84f,
            pitchScale = 0.96f,
            brightnessHz = 5200f,
            landGainScale = 0.92f,
            footstepClips = listOf(
                "audio/footsteps/step_sand_01.wav",
                "audio/footsteps/step_sand_02.wav",
                "audio/footsteps/step_sand_03.wav",
                "audio/footsteps/step_sand_04.wav"
            ),
            landClips = listOf(
                "audio/footsteps/land_sand_01.wav",
                "audio/footsteps/land_sand_02.wav"
            )
        ),
        FootstepSurface.INDOOR_FLOOR to SurfaceAudioProfile(
            surface = FootstepSurface.INDOOR_FLOOR,
            baseGain = 0.94f,
            pitchScale = 1.01f,
            brightnessHz = 5800f,
            landGainScale = 1.06f,
            footstepClips = listOf(
                "audio/footsteps/step_indoor_floor_01.wav",
                "audio/footsteps/step_indoor_floor_02.wav",
                "audio/footsteps/step_indoor_floor_03.wav",
                "audio/footsteps/step_indoor_floor_04.wav"
            ),
            landClips = listOf(
                "audio/footsteps/land_indoor_floor_01.wav",
                "audio/footsteps/land_indoor_floor_02.wav"
            )
        )
    )

    val gaits: Map<MovementGait, GaitAudioProfile> = mapOf(
        MovementGait.CROUCH to GaitAudioProfile(
            gait = MovementGait.CROUCH,
            gainScale = 0.36f,
            pitchMin = 0.86f,
            pitchMax = 0.95f,
            lowPassCutoffHz = 1850f,
            minIntervalMs = 260L
        ),
        MovementGait.WALK to GaitAudioProfile(
            gait = MovementGait.WALK,
            gainScale = 0.62f,
            pitchMin = 0.93f,
            pitchMax = 1.05f,
            lowPassCutoffHz = 4200f,
            minIntervalMs = 235L
        ),
        MovementGait.JOG to GaitAudioProfile(
            gait = MovementGait.JOG,
            gainScale = 0.78f,
            pitchMin = 0.97f,
            pitchMax = 1.09f,
            lowPassCutoffHz = 5800f,
            minIntervalMs = 185L
        ),
        MovementGait.RUN to GaitAudioProfile(
            gait = MovementGait.RUN,
            gainScale = 0.90f,
            pitchMin = 1.00f,
            pitchMax = 1.12f,
            lowPassCutoffHz = 7200f,
            minIntervalMs = 150L
        ),
        MovementGait.SPRINT to GaitAudioProfile(
            gait = MovementGait.SPRINT,
            gainScale = 1.04f,
            pitchMin = 1.03f,
            pitchMax = 1.15f,
            lowPassCutoffHz = 8800f,
            minIntervalMs = 120L
        )
    )

    val jumpAndLand: JumpLandAudioProfile = JumpLandAudioProfile()
    val npcSpatial: NpcSpatialAudioProfile = NpcSpatialAudioProfile()

    fun surfaceProfile(surface: FootstepSurface): SurfaceAudioProfile =
        surfaces[surface] ?: surfaces.getValue(FootstepSurface.CONCRETE)

    fun gaitProfile(gait: MovementGait): GaitAudioProfile =
        gaits[gait] ?: gaits.getValue(MovementGait.WALK)

    fun allAssetPaths(): List<String> = buildList(33) {
        for (surf in FootstepSurface.entries) {
            val p = surfaceProfile(surf)
            addAll(p.footstepClips)
            addAll(p.landClips)
        }
        addAll(jumpAndLand.jumpClips)
    }

    /**
     * Computes deterministic equal-power stereo panning, distance attenuation, and distance air-absorption
     * low-pass cutoff for an NPC footstep at `(npcX, npcZ)` relative to listener `(listenerX, listenerZ)`.
     */
    fun computeNpcSpatialAudio(
        npcX: Float,
        npcZ: Float,
        listenerX: Float,
        listenerZ: Float,
        listenerYawDeg: Float,
        baseGain: Float,
        insideVehicle: Boolean,
        profile: NpcSpatialAudioProfile = npcSpatial
    ): SpatialFootstepComputation {
        val dx = npcX - listenerX
        val dz = npcZ - listenerZ
        val dist = sqrt(dx * dx + dz * dz)
        if (!dist.isFinite() || dist >= profile.maxDistanceMeters) {
            return SpatialFootstepComputation(
                audible = false,
                distanceMeters = dist.coerceAtLeast(0f),
                attenuation = 0f,
                effectiveGain = 0f,
                pan = 0f,
                leftGain = 0f,
                rightGain = 0f,
                lowPassCutoffHz = profile.distanceLowPassMinHz
            )
        }

        val atten = if (dist <= profile.refDistanceMeters) {
            1.0f
        } else {
            val span = (profile.maxDistanceMeters - profile.refDistanceMeters).coerceAtLeast(0.1f)
            val norm = ((dist - profile.refDistanceMeters) / span).coerceIn(0f, 1f)
            (1.0f - norm).toDouble().pow(profile.rolloffExponent.toDouble()).toFloat()
        }

        val vehicleScale = if (insideVehicle) profile.mutedInsideVehicleScale else 1.0f
        val effectiveGain = (baseGain * atten * vehicleScale).coerceIn(0f, 1.0f)

        // Listener forward is (sin(yaw), cos(yaw)); listener right is (-cos(yaw), sin(yaw))
        val camForwardX = MathUtil.sinDeg(listenerYawDeg)
        val camForwardZ = MathUtil.cosDeg(listenerYawDeg)
        val camRightX = -camForwardZ
        val camRightZ = camForwardX

        val pan = if (dist > 0.25f) {
            val invD = 1f / dist
            val rightDot = (dx * invD) * camRightX + (dz * invD) * camRightZ
            (rightDot * profile.stereoPanStrength).coerceIn(-profile.stereoPanStrength, profile.stereoPanStrength)
        } else {
            0f
        }

        // Equal-power stereo panning law: left = cos(angle), right = sin(angle) for angle in [0..PI/2]
        val angle = ((pan + 1f) * 0.25f * PI).toFloat()
        val leftGain = (cos(angle) * effectiveGain).coerceIn(0f, 1f)
        val rightGain = (sin(angle) * effectiveGain).coerceIn(0f, 1f)

        val distNorm = (dist / profile.maxDistanceMeters).coerceIn(0f, 1f)
        val lpfHz = MathUtil.lerp(profile.distanceLowPassMaxHz, profile.distanceLowPassMinHz, distNorm)
            .let { if (insideVehicle) it.coerceAtMost(1400f) else it }

        return SpatialFootstepComputation(
            audible = effectiveGain > 0.008f,
            distanceMeters = dist,
            attenuation = atten,
            effectiveGain = effectiveGain,
            pan = pan,
            leftGain = leftGain,
            rightGain = rightGain,
            lowPassCutoffHz = lpfHz
        )
    }
}
