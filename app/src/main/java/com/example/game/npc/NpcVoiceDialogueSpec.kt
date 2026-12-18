package com.example.game.npc

import com.example.game.player.BodyPreset
import kotlin.math.abs

/**
 * Player-selectable NPC conversation presentation mode.
 * Both modes keep subtitles and branching options visible; [VOICE] enables offline spoken synthesis.
 */
enum class NpcConversationMode(val displayLabel: String, val spokenOutputEnabled: Boolean) {
    VOICE("Voice", true),
    TEXT("Text", false)
}

/**
 * Emotional prosody contour mirrored 1:1 with `app/src/main/assets/specs/npc_voice_dialogue_specs.json`.
 */
enum class NpcVoiceContour {
    STEADY,
    WARM_LIFT,
    SOFT_FALL,
    SHARP_EMPHATIC,
    TENSE_TREMOLO,
    RISING_BRIGHT
}

data class BodyVoiceBand(
    val bodyPreset: BodyPreset,
    val basePitch: Float,
    val pitchSpan: Float,
    val baseRate: Float,
    val formantBaseHz: Float
)

data class ArchetypeVoiceModifier(
    val archetype: NpcArchetype,
    val pitchOffset: Float,
    val rateOffset: Float,
    val warmthBias: Float,
    val timbreLabel: String
)

data class EmotionSpeechProfile(
    val emotion: NpcEmotion,
    val pitchDelta: Float,
    val rateDelta: Float,
    val volumeDelta: Float,
    val pauseScale: Float,
    val contour: NpcVoiceContour
)

data class MoodSpeechAdjustment(
    val mood: DialogueMood,
    val pitchDelta: Float,
    val rateDelta: Float,
    val volumeDelta: Float
)

data class ResidentVoicePreset(
    val identityId: String,
    val timbreTitle: String,
    val pitchOffset: Float,
    val rateOffset: Float,
    val formantShiftHz: Float
)

/**
 * Deterministic base vocal identity derived for a specific NPC from body preset,
 * occupation archetype, 4-axis personality traits, and character identity signature.
 */
data class NpcVoiceProfile(
    val identityId: String,
    val bodyPreset: BodyPreset,
    val voiceSeed: Int,
    val basePitch: Float,
    val baseSpeechRate: Float,
    val baseVolume: Float,
    val formantBaseHz: Float,
    val warmth: Float,
    val timbreLabel: String,
    val preferredVoiceSlot: Int
)

/**
 * Emotion- and mood-modulated per-turn speech synthesis parameters.
 */
data class NpcEmotionalSpeechParams(
    val voiceProfile: NpcVoiceProfile,
    val emotion: NpcEmotion,
    val emotionIntensity: Float,
    val mood: DialogueMood,
    val effectivePitch: Float,
    val effectiveSpeechRate: Float,
    val effectiveVolume: Float,
    val pauseScale: Float,
    val contour: NpcVoiceContour,
    val estimatedDurationSec: Float,
    val spokenText: String
)

/**
 * Live observable voice synthesis state synchronized with dialogue UI and facial lip-sync.
 */
data class NpcSpeechPlaybackState(
    val conversationMode: NpcConversationMode = NpcConversationMode.VOICE,
    val isSpeaking: Boolean = false,
    val isOfflineVoiceReady: Boolean = true,
    val usingFallbackSynth: Boolean = false,
    val backendLabel: String = "Offline Voice",
    val activeNpcId: Int = -1,
    val activeUtteranceId: String = "",
    val voiceTimbreLabel: String = "",
    val speechProgress: Float = 0f,
    val lipSyncAmplitude: Float = 0f,
    val lastSpokenText: String = "",
    val lastAppliedPitch: Float = 1.0f,
    val lastAppliedRate: Float = 1.0f,
    val lastEmotion: NpcEmotion = NpcEmotion.NEUTRAL,
    val spokenUtteranceCount: Int = 0
)

/**
 * Phase 3.3.5-A Portable NPC Voice & Dialogue Specification.
 *
 * Mirrored 1:1 with `app/src/main/assets/specs/npc_voice_dialogue_specs.json` and
 * `NPC_VOICE_DIALOGUE_SPEC.md` so Android, Linux, and Windows produce consistent NPC voices,
 * emotional modulation, dialogue synchronization, and HUD privacy contracts 100% offline.
 */
object NpcVoiceDialogueSpec {
    const val SCHEMA_VERSION = 1
    const val SPEC_ID = "npc_voice_dialogue_v1"
    const val REVISION = "PHASE-3.3.5-A"
    const val OFFLINE_ONLY = true
    const val PAID_APIS_REQUIRED = false

    // HUD Privacy & Compact Message Icon Contract
    const val PROXIMITY_PROMPT_STYLE = "COMPACT_MESSAGE_ICON"
    const val MIN_TOUCH_TARGET_DP = 48
    const val ICON_BUTTON_SIZE_DP = 52
    const val SHOW_IDENTITY_IN_HUD_PROMPT = false
    const val SHOW_RELATIONSHIP_IN_HUD_PROMPT = false
    const val SHOW_IDENTITY_AND_RELATIONSHIP_IN_DIALOGUE_ONLY = true

    // Voice intelligibility clamp bounds
    const val MIN_PITCH = 0.68f
    const val MAX_PITCH = 1.48f
    const val MIN_SPEECH_RATE = 0.72f
    const val MAX_SPEECH_RATE = 1.38f
    const val MIN_VOLUME = 0.35f
    const val MAX_VOLUME = 1.00f

    // Personality modulation weights
    const val FRIENDLINESS_PITCH_WEIGHT = 0.08f
    const val CONFIDENCE_VOLUME_WEIGHT = 0.12f
    const val PATIENCE_RATE_WEIGHT = -0.16f
    const val AGGRESSION_PITCH_WEIGHT = -0.09f
    const val AGGRESSION_RATE_WEIGHT = 0.07f
    const val IDENTITY_SEED_PITCH_JITTER = 0.07f
    const val IDENTITY_SEED_RATE_JITTER = 0.05f

    // Speech synchronization constants
    const val CLOSING_SPEECH_GRACE_SEC = 0.75f
    const val MAX_CLOSING_SPEECH_HOLD_SEC = 7.50f
    const val ESTIMATED_WORDS_PER_SECOND = 2.65f
    const val MIN_UTTERANCE_DURATION_SEC = 0.85f
    const val MAX_UTTERANCE_DURATION_SEC = 14.00f
    const val LIP_SYNC_MODULATION_HZ = 11.50f

    val bodyVoiceBands: Map<BodyPreset, BodyVoiceBand> = mapOf(
        BodyPreset.MALE to BodyVoiceBand(BodyPreset.MALE, 0.88f, 0.14f, 0.98f, 128.0f),
        BodyPreset.FEMALE to BodyVoiceBand(BodyPreset.FEMALE, 1.15f, 0.16f, 1.01f, 216.0f)
    )

    val archetypeModifiers: Map<NpcArchetype, ArchetypeVoiceModifier> = mapOf(
        NpcArchetype.CASUAL_PEDESTRIAN to ArchetypeVoiceModifier(NpcArchetype.CASUAL_PEDESTRIAN, 0.00f, 0.00f, 0.04f, "Relaxed"),
        NpcArchetype.OFFICE_WORKER to ArchetypeVoiceModifier(NpcArchetype.OFFICE_WORKER, 0.02f, 0.04f, 0.00f, "Crisp"),
        NpcArchetype.BUSINESS_PROFESSIONAL to ArchetypeVoiceModifier(NpcArchetype.BUSINESS_PROFESSIONAL, -0.04f, 0.03f, -0.05f, "Poised"),
        NpcArchetype.SHOP_WORKER to ArchetypeVoiceModifier(NpcArchetype.SHOP_WORKER, 0.04f, 0.02f, 0.10f, "Warm"),
        NpcArchetype.TOURIST to ArchetypeVoiceModifier(NpcArchetype.TOURIST, 0.05f, 0.03f, 0.08f, "Bright"),
        NpcArchetype.ATHLETE to ArchetypeVoiceModifier(NpcArchetype.ATHLETE, 0.02f, 0.06f, 0.06f, "Energetic"),
        NpcArchetype.CONSTRUCTION_WORKER to ArchetypeVoiceModifier(NpcArchetype.CONSTRUCTION_WORKER, -0.06f, -0.02f, -0.02f, "Gravelly"),
        NpcArchetype.INDUSTRIAL_WORKER to ArchetypeVoiceModifier(NpcArchetype.INDUSTRIAL_WORKER, -0.07f, -0.03f, -0.06f, "Gruff"),
        NpcArchetype.SECURITY_PERSONNEL to ArchetypeVoiceModifier(NpcArchetype.SECURITY_PERSONNEL, -0.06f, -0.01f, -0.04f, "Authoritative"),
        NpcArchetype.MEDICAL_PERSONNEL to ArchetypeVoiceModifier(NpcArchetype.MEDICAL_PERSONNEL, 0.01f, -0.04f, 0.07f, "Measured")
    )

    val emotionProfiles: Map<NpcEmotion, EmotionSpeechProfile> = mapOf(
        NpcEmotion.NEUTRAL to EmotionSpeechProfile(NpcEmotion.NEUTRAL, 0.00f, 0.00f, 0.00f, 1.00f, NpcVoiceContour.STEADY),
        NpcEmotion.HAPPINESS to EmotionSpeechProfile(NpcEmotion.HAPPINESS, 0.10f, 0.07f, 0.06f, 0.90f, NpcVoiceContour.WARM_LIFT),
        NpcEmotion.SADNESS to EmotionSpeechProfile(NpcEmotion.SADNESS, -0.11f, -0.14f, -0.14f, 1.28f, NpcVoiceContour.SOFT_FALL),
        NpcEmotion.ANGER to EmotionSpeechProfile(NpcEmotion.ANGER, -0.08f, 0.12f, 0.12f, 0.80f, NpcVoiceContour.SHARP_EMPHATIC),
        NpcEmotion.FEAR to EmotionSpeechProfile(NpcEmotion.FEAR, 0.15f, 0.15f, -0.04f, 0.84f, NpcVoiceContour.TENSE_TREMOLO),
        NpcEmotion.SURPRISE to EmotionSpeechProfile(NpcEmotion.SURPRISE, 0.17f, 0.09f, 0.08f, 0.88f, NpcVoiceContour.RISING_BRIGHT)
    )

    val moodAdjustments: Map<DialogueMood, MoodSpeechAdjustment> = mapOf(
        DialogueMood.WELCOMING to MoodSpeechAdjustment(DialogueMood.WELCOMING, 0.04f, 0.02f, 0.04f),
        DialogueMood.ENGAGED to MoodSpeechAdjustment(DialogueMood.ENGAGED, 0.01f, 0.01f, 0.02f),
        DialogueMood.THOUGHTFUL to MoodSpeechAdjustment(DialogueMood.THOUGHTFUL, -0.03f, -0.07f, -0.05f),
        DialogueMood.IMPATIENT to MoodSpeechAdjustment(DialogueMood.IMPATIENT, -0.02f, 0.10f, 0.05f),
        DialogueMood.GUARDED to MoodSpeechAdjustment(DialogueMood.GUARDED, -0.04f, -0.04f, -0.07f),
        DialogueMood.BRUSQUE to MoodSpeechAdjustment(DialogueMood.BRUSQUE, -0.06f, 0.08f, 0.06f),
        DialogueMood.FAREWELL to MoodSpeechAdjustment(DialogueMood.FAREWELL, 0.02f, -0.03f, -0.02f)
    )

    val importantResidentPresets: Map<String, ResidentVoicePreset> = listOf(
        ResidentVoicePreset("imp_sunset_maya_solis", "Warm Espresso Alto", 0.03f, 0.02f, 6.0f),
        ResidentVoicePreset("imp_sunset_devon_mercer", "Brisk Garage Baritone", -0.02f, 0.07f, -6.0f),
        ResidentVoicePreset("imp_downtown_julian_vance", "Crisp Executive Bass-Baritone", -0.06f, 0.05f, -12.0f),
        ResidentVoicePreset("imp_downtown_priya_subramanian", "Articulate Mezzo", 0.02f, 0.01f, 4.0f),
        ResidentVoicePreset("imp_residential_clara_lindholm", "Gentle Archivist Soft-Alto", -0.03f, -0.07f, -8.0f),
        ResidentVoicePreset("imp_residential_hector_alvarez", "Steady Watchman Baritone", -0.05f, -0.03f, -10.0f),
        ResidentVoicePreset("imp_industrial_sergei_volkov", "Deep Dockyard Bass", -0.10f, -0.05f, -18.0f),
        ResidentVoicePreset("imp_industrial_keiko_tanaka", "Clear Technical Mezzo", 0.04f, 0.03f, 8.0f),
        ResidentVoicePreset("imp_coastal_mateo_delgado", "Sunny Surf Tenor", 0.06f, 0.04f, 12.0f),
        ResidentVoicePreset("imp_coastal_nadia_osei", "Bright Coastal Soprano-Mezzo", 0.07f, 0.02f, 14.0f),
        ResidentVoicePreset("imp_civic_simone_adeyemi", "Calm Clinical Alto", -0.01f, -0.05f, -4.0f),
        ResidentVoicePreset("imp_civic_marcus_thorne", "Commanding Civic Baritone", -0.08f, -0.01f, -14.0f),
        ResidentVoicePreset("imp_transit_tessa_callahan", "Snappy Dispatch Mezzo", 0.05f, 0.09f, 10.0f),
        ResidentVoicePreset("imp_transit_omar_haddad", "Friendly Inspector Tenor-Baritone", 0.01f, -0.02f, 2.0f),
        ResidentVoicePreset("imp_countryside_rowan_gallagher", "Open Trail Baritone", -0.01f, -0.04f, -2.0f),
        ResidentVoicePreset("imp_countryside_freya_lindqvist", "Airy Ridge Soprano", 0.09f, -0.06f, 18.0f)
    ).associateBy { it.identityId }

    /**
     * Deterministically derives a distinct vocal profile for any persistent or procedural NPC.
     */
    fun deriveVoiceProfile(identity: NpcIdentityProfile): NpcVoiceProfile {
        val band = bodyVoiceBands[identity.bodyPreset] ?: bodyVoiceBands.getValue(BodyPreset.MALE)
        val arch = archetypeModifiers[identity.archetype]
            ?: archetypeModifiers.getValue(NpcArchetype.CASUAL_PEDESTRIAN)
        val preset = importantResidentPresets[identity.identityId]
        val p = identity.personality

        val seed = stableHash(identity.identityId, identity.generationSeed)
        // Deterministic signed unit values in [-1, 1]
        val uPitch = ((seed and 0xFFFF) / 32767.5f) - 1.0f
        val uRate = (((seed ushr 16) and 0xFFFF) / 32767.5f) - 1.0f

        val personalityPitch = (p.clampedFriendliness - 0.5f) * FRIENDLINESS_PITCH_WEIGHT +
            (p.clampedAggression - 0.5f) * AGGRESSION_PITCH_WEIGHT
        val personalityRate = (p.clampedPatience - 0.5f) * PATIENCE_RATE_WEIGHT +
            (p.clampedAggression - 0.5f) * AGGRESSION_RATE_WEIGHT
        val personalityVol = (p.clampedConfidence - 0.5f) * CONFIDENCE_VOLUME_WEIGHT

        val pitchJitter = if (preset != null) preset.pitchOffset else uPitch * IDENTITY_SEED_PITCH_JITTER
        val rateJitter = if (preset != null) preset.rateOffset else uRate * IDENTITY_SEED_RATE_JITTER

        val basePitch = (band.basePitch + arch.pitchOffset + personalityPitch + pitchJitter)
            .coerceIn(MIN_PITCH + 0.04f, MAX_PITCH - 0.04f)
        val baseRate = (band.baseRate + arch.rateOffset + personalityRate + rateJitter)
            .coerceIn(MIN_SPEECH_RATE + 0.04f, MAX_SPEECH_RATE - 0.04f)
        val baseVol = (0.82f + personalityVol).coerceIn(0.62f, 0.98f)
        val formantShift = preset?.formantShiftHz ?: (uPitch * 14.0f + arch.pitchOffset * 90f)
        val formantBaseHz = (band.formantBaseHz + formantShift).coerceIn(92f, 275f)
        val warmth = (0.5f + arch.warmthBias + (p.clampedFriendliness - 0.5f) * 0.35f - (p.clampedAggression - 0.5f) * 0.25f)
            .coerceIn(0.05f, 0.98f)

        val timbreLabel = preset?.timbreTitle ?: buildProceduralTimbreLabel(
            bodyPreset = identity.bodyPreset,
            arch = arch,
            pitch = basePitch,
            band = band,
            tone = p.interactionTone()
        )

        return NpcVoiceProfile(
            identityId = identity.identityId,
            bodyPreset = identity.bodyPreset,
            voiceSeed = seed,
            basePitch = basePitch,
            baseSpeechRate = baseRate,
            baseVolume = baseVol,
            formantBaseHz = formantBaseHz,
            warmth = warmth,
            timbreLabel = timbreLabel,
            preferredVoiceSlot = abs(seed) % 8
        )
    }

    /**
     * Resolves emotion- and mood-modulated speech parameters for a single dialogue turn.
     */
    fun resolveEmotionalSpeech(
        profile: NpcVoiceProfile,
        text: String,
        emotion: NpcEmotion,
        emotionIntensity: Float,
        mood: DialogueMood,
        masterVolume: Float = 0.85f,
        npcVoiceVolume: Float = 0.90f
    ): NpcEmotionalSpeechParams {
        val emo = emotionProfiles[emotion] ?: emotionProfiles.getValue(NpcEmotion.NEUTRAL)
        val moodAdj = moodAdjustments[mood] ?: moodAdjustments.getValue(DialogueMood.ENGAGED)
        val intensity = if (emotion == NpcEmotion.NEUTRAL) {
            0.25f
        } else {
            emotionIntensity.coerceIn(0.25f, 1.0f)
        }

        val effectivePitch = (profile.basePitch + emo.pitchDelta * intensity + moodAdj.pitchDelta)
            .coerceIn(MIN_PITCH, MAX_PITCH)
        val effectiveRate = (profile.baseSpeechRate + emo.rateDelta * intensity + moodAdj.rateDelta)
            .coerceIn(MIN_SPEECH_RATE, MAX_SPEECH_RATE)
        val rawGain = (profile.baseVolume + emo.volumeDelta * intensity + moodAdj.volumeDelta)
            .coerceIn(MIN_VOLUME, MAX_VOLUME)
        val effectiveVolume = (rawGain * masterVolume.coerceIn(0f, 1f) * npcVoiceVolume.coerceIn(0f, 1f))
            .coerceIn(0f, 1f)
        val pauseScale = (1f + (emo.pauseScale - 1f) * intensity).coerceIn(0.75f, 1.38f)

        val spokenText = normalizeTextForSpeech(text)
        val durationSec = estimateDurationSec(spokenText, effectiveRate, pauseScale)

        return NpcEmotionalSpeechParams(
            voiceProfile = profile,
            emotion = emotion,
            emotionIntensity = intensity,
            mood = mood,
            effectivePitch = effectivePitch,
            effectiveSpeechRate = effectiveRate,
            effectiveVolume = effectiveVolume,
            pauseScale = pauseScale,
            contour = emo.contour,
            estimatedDurationSec = durationSec,
            spokenText = spokenText
        )
    }

    /**
     * Estimates spoken duration in seconds for cross-platform synchronization and farewell hold timing.
     */
    fun estimateDurationSec(text: String, speechRate: Float, pauseScale: Float = 1.0f): Float {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return 0f
        val words = trimmed.split(Regex("\\s+")).count { it.isNotEmpty() }.coerceAtLeast(1)
        val punctuationPauses = trimmed.count { it == '.' || it == '!' || it == '?' } * 0.24f +
            trimmed.count { it == ',' || it == ';' || it == ':' } * 0.12f
        val safeRate = speechRate.coerceIn(MIN_SPEECH_RATE, MAX_SPEECH_RATE)
        val rawSec = ((words / ESTIMATED_WORDS_PER_SECOND) + punctuationPauses * pauseScale) / safeRate
        return rawSec.coerceIn(MIN_UTTERANCE_DURATION_SEC, MAX_UTTERANCE_DURATION_SEC)
    }

    /**
     * Cleans UI formatting tokens (such as middle dots or excess whitespace) so offline TTS reads naturally.
     */
    fun normalizeTextForSpeech(raw: String): String {
        return raw
            .replace("·", ", ")
            .replace("—", ", ")
            .replace("...", ". ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private fun buildProceduralTimbreLabel(
        bodyPreset: BodyPreset,
        arch: ArchetypeVoiceModifier,
        pitch: Float,
        band: BodyVoiceBand,
        tone: NpcInteractionTone
    ): String {
        val register = when (bodyPreset) {
            BodyPreset.MALE -> when {
                pitch < band.basePitch - 0.04f -> "Baritone"
                pitch > band.basePitch + 0.04f -> "Tenor"
                else -> "Mid-Baritone"
            }
            BodyPreset.FEMALE -> when {
                pitch < band.basePitch - 0.04f -> "Alto"
                pitch > band.basePitch + 0.04f -> "Soprano"
                else -> "Mezzo"
            }
        }
        val color = when (tone) {
            NpcInteractionTone.WARM -> "Warm"
            NpcInteractionTone.BLUNT -> "Direct"
            NpcInteractionTone.CAUTIOUS -> "Soft"
            NpcInteractionTone.HURRIED -> "Brisk"
            NpcInteractionTone.COMPOSED -> arch.timbreLabel
        }
        return "$color $register"
    }

    private fun stableHash(identityId: String, generationSeed: Int): Int {
        var h = generationSeed * 0x45d9f3b xor 0x27d4eb2d
        for (i in identityId.indices) {
            h = (h * 31) xor identityId[i].code
            h = h xor (h ushr 13)
        }
        return h
    }
}
