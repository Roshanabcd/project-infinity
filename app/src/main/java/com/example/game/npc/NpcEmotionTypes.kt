package com.example.game.npc

import com.example.game.player.AnimationState

/**
 * Phase 3.3.3 Core NPC Emotions:
 * Drives facial expressions, blinking cadence, eye contact behavior, head micro-movements,
 * posture overlays, and synchronized conversation/gameplay body gestures completely offline.
 */
enum class NpcEmotion(
    val displayLabel: String,
    val defaultHoldSec: Float,
    val decayRatePerSec: Float,
    val blinkRateMultiplier: Float
) {
    NEUTRAL(
        displayLabel = "Neutral",
        defaultHoldSec = 0f,
        decayRatePerSec = 0.45f,
        blinkRateMultiplier = 1.0f
    ),
    HAPPINESS(
        displayLabel = "Happy",
        defaultHoldSec = 5.5f,
        decayRatePerSec = 0.22f,
        blinkRateMultiplier = 0.92f
    ),
    SADNESS(
        displayLabel = "Sad",
        defaultHoldSec = 6.2f,
        decayRatePerSec = 0.18f,
        blinkRateMultiplier = 0.78f
    ),
    ANGER(
        displayLabel = "Annoyed",
        defaultHoldSec = 5.0f,
        decayRatePerSec = 0.25f,
        blinkRateMultiplier = 1.24f
    ),
    FEAR(
        displayLabel = "Fearful",
        defaultHoldSec = 4.5f,
        decayRatePerSec = 0.30f,
        blinkRateMultiplier = 1.42f
    ),
    SURPRISE(
        displayLabel = "Surprised",
        defaultHoldSec = 2.6f,
        decayRatePerSec = 0.48f,
        blinkRateMultiplier = 0.55f
    )
}

/**
 * Context-aware body gestures mapped onto validated Phase 3.1/3.2 skeletal clips
 * combined with strictly clamped procedural posture accents (zero mesh distortion).
 */
enum class NpcBodyGesture(
    val displayLabel: String,
    val defaultDurationSec: Float
) {
    NONE("Calm", 0f),
    WARM_WAVE("Warm Wave", 1.55f),
    OPEN_TALK("Expressive Talk", 2.40f),
    EMPHATIC_TALK("Firm Gesture", 2.10f),
    NOD_AGREE("Agreeing Nod", 1.60f),
    SHRUG_UNSURE("Uncertain Shrug", 1.85f),
    LOOK_CURIOUS("Curious Glance", 1.90f),
    CHECK_WATCH_IMPATIENT("Checking Watch", 2.15f),
    STEP_BACK_STARTLED("Startled Recoil", 1.15f),
    DEFENSIVE_RECOIL("Protective Flinch", 1.35f),
    RELAXED_LISTEN("Attentive Listen", 2.50f),
    FAREWELL_WAVE("Parting Wave", 1.65f),
    SLUMP_DEJECTED("Downcast Posture", 2.30f);

    /**
     * Maps this expressive gesture cleanly onto one of the 43 validated GLB clips.
     */
    fun toAnimationState(isSeated: Boolean): AnimationState {
        if (isSeated) return AnimationState.NPC_SIT_IDLE
        return when (this) {
            NONE, RELAXED_LISTEN, NOD_AGREE, SLUMP_DEJECTED -> AnimationState.NPC_STAND_RELAXED
            WARM_WAVE, FAREWELL_WAVE -> AnimationState.NPC_WAVE
            OPEN_TALK, EMPHATIC_TALK -> AnimationState.NPC_TALK
            SHRUG_UNSURE, LOOK_CURIOUS -> AnimationState.NPC_LOOK_AROUND
            CHECK_WATCH_IMPATIENT -> AnimationState.NPC_CHECK_WATCH
            STEP_BACK_STARTLED -> AnimationState.NPC_STARTLED
            DEFENSIVE_RECOIL -> AnimationState.NPC_SIDESTEP
        }
    }
}

/**
 * Gameplay & dialogue stimuli that evoke personality-dependent emotional reactions.
 */
enum class NpcEmotionalStimulus {
    ONCOMING_VEHICLE,
    VEHICLE_IMPACT,
    VEHICLE_HORN,
    PLAYER_SPRINT_CLOSE,
    PLAYER_CALM_APPROACH,
    RED_LIGHT_WAIT_LONG,
    PLEASANT_ACTIVITY,
    CONVERSATION_OPEN,
    CONVERSATION_WARM_REPLY,
    CONVERSATION_DIRECT_REPLY,
    CONVERSATION_CURIOUS_REPLY,
    CONVERSATION_BRUSQUE_FRICTION,
    CONVERSATION_IMPATIENT_WRAP,
    CONVERSATION_FAREWELL,
    THREAT_INTERRUPTED
}

/**
 * Strictly bounded GPU facial expression parameter snapshot for `SKINNED_PBR_FRAGMENT`.
 * All ranges are normalized so shader UV modulation never smears or clips facial features.
 */
data class NpcFacialExpressionParams(
    val blinkAmount: Float = 0f,   // 0 = open, 1 = closed
    val smileCurve: Float = 0f,    // -1 = downturned frown, +1 = warm smile
    val browHeight: Float = 0f,    // -1 = lowered, +1 = raised high
    val browFurrow: Float = 0f,    // -1 = inner-up sad/worried tilt, +1 = inward angry furrow
    val eyeWiden: Float = 0f,      // -0.4 = squinted smile/glare, +1 = wide surprised/fearful eyes
    val mouthOpen: Float = 0f,     // 0 = closed, 1 = open gasp / talking peak
    val eyeGazeU: Float = 0f,      // -0.011..+0.011 horizontal UV gaze shift
    val eyeGazeV: Float = 0f       // -0.006..+0.006 vertical UV gaze shift
) {
    fun clampSafe(): NpcFacialExpressionParams = NpcFacialExpressionParams(
        blinkAmount = if (blinkAmount.isFinite()) blinkAmount.coerceIn(0f, 1f) else 0f,
        smileCurve = if (smileCurve.isFinite()) smileCurve.coerceIn(-1f, 1f) else 0f,
        browHeight = if (browHeight.isFinite()) browHeight.coerceIn(-1f, 1f) else 0f,
        browFurrow = if (browFurrow.isFinite()) browFurrow.coerceIn(-1f, 1f) else 0f,
        eyeWiden = if (eyeWiden.isFinite()) eyeWiden.coerceIn(-0.45f, 1f) else 0f,
        mouthOpen = if (mouthOpen.isFinite()) mouthOpen.coerceIn(0f, 1f) else 0f,
        eyeGazeU = if (eyeGazeU.isFinite()) eyeGazeU.coerceIn(-0.011f, 0.011f) else 0f,
        eyeGazeV = if (eyeGazeV.isFinite()) eyeGazeV.coerceIn(-0.006f, 0.006f) else 0f
    )
}

/**
 * Strictly clamped upper-body & head micro-motion posture overlay applied in [SkeletalAnimator].
 * Small anatomical bounds prevent any stretching, twisting, or joint collapse.
 */
data class NpcPostureOverlay(
    val headRollDeg: Float = 0f,       // [-12, +12] curious/warm/sad head tilt
    val headNodOffsetDeg: Float = 0f,  // [-10, +10] listening nod / downcast tilt
    val spinePitchDeg: Float = 0f,     // [-8, +8] slight proud upright or downcast slump
    val chestPitchDeg: Float = 0f,     // [-9, +9] expressive chest lean/recoil
    val chestYawDeg: Float = 0f,       // [-10, +10] conversational turn accent
    val armAccentDeg: Float = 0f       // [-14, +14] subtle shoulder/upper-arm gesture emphasis
) {
    fun clampSafe(): NpcPostureOverlay = NpcPostureOverlay(
        headRollDeg = if (headRollDeg.isFinite()) headRollDeg.coerceIn(-12f, 12f) else 0f,
        headNodOffsetDeg = if (headNodOffsetDeg.isFinite()) headNodOffsetDeg.coerceIn(-10f, 10f) else 0f,
        spinePitchDeg = if (spinePitchDeg.isFinite()) spinePitchDeg.coerceIn(-8f, 8f) else 0f,
        chestPitchDeg = if (chestPitchDeg.isFinite()) chestPitchDeg.coerceIn(-9f, 9f) else 0f,
        chestYawDeg = if (chestYawDeg.isFinite()) chestYawDeg.coerceIn(-10f, 10f) else 0f,
        armAccentDeg = if (armAccentDeg.isFinite()) armAccentDeg.coerceIn(-14f, 14f) else 0f
    )
}

/**
 * Zero-allocation mutable emotional, facial, blinking, eye-contact, and posture state
 * carried directly on each pooled [NpcInstance].
 */
class NpcEmotionState {
    var emotion: NpcEmotion = NpcEmotion.NEUTRAL
    var targetEmotion: NpcEmotion = NpcEmotion.NEUTRAL
    var intensity: Float = 0f
    var targetIntensity: Float = 0f
    var holdTimerSec: Float = 0f
    var emotionTransitionAlpha: Float = 1f

    // Synchronized body gesture state
    var activeGesture: NpcBodyGesture = NpcBodyGesture.NONE
    var gestureTimerSec: Float = 0f
    var gestureDurationSec: Float = 0f
    var gesturePhaseSec: Float = 0f

    // Natural eyelid blink cycle
    var blinkTimerSec: Float = 0f
    var nextBlinkIntervalSec: Float = 3.6f
    var blinkPhaseSec: Float = -1f
    var blinkAmount: Float = 0f
    var completedBlinkCount: Int = 0

    // Natural eye contact & micro-movement timers
    var microMotionClockSec: Float = 0f
    var microGazeTimerSec: Float = 0f
    var nextGazeShiftSec: Float = 2.4f
    var microGazeYawOffsetDeg: Float = 0f
    var microGazePitchOffsetDeg: Float = 0f
    var eyeContactStrength: Float = 0f
    var speechEnvelope: Float = 0f

    // Smoothed head look angles (fed into SkeletalAnimator without snapping)
    var smoothedHeadYawDeg: Float = 0f
    var smoothedHeadPitchDeg: Float = 0f
    var smoothedHeadRollDeg: Float = 0f

    // Smoothed facial shader parameters (zero allocation per frame)
    var smileCurve: Float = 0f
    var browHeight: Float = 0f
    var browFurrow: Float = 0f
    var eyeWiden: Float = 0f
    var mouthOpen: Float = 0f
    var eyeGazeU: Float = 0f
    var eyeGazeV: Float = 0f

    // Smoothed anatomical posture overlay angles (fed into SkeletalAnimator)
    var spinePitchDeg: Float = 0f
    var chestPitchDeg: Float = 0f
    var chestYawDeg: Float = 0f
    var armAccentDeg: Float = 0f

    // Deterministic per-NPC jitter state for natural blink & glance cadence
    private var localRng: Int = 0x1A2B3C4D

    fun nextUnitRand(): Float {
        var x = localRng
        x = x xor (x shl 13)
        x = x xor (x ushr 17)
        x = x xor (x shl 5)
        localRng = x
        return ((x ushr 8) and 0xFFFFFF) / 16777216f
    }

    fun reset(seed: Int, personality: NpcPersonalityTraits) {
        localRng = (seed * 1664525 + 1013904223) or 1
        val warmBaseline = personality.clampedFriendliness >= 0.78f && personality.clampedAggression < 0.35f
        emotion = if (warmBaseline) NpcEmotion.HAPPINESS else NpcEmotion.NEUTRAL
        targetEmotion = emotion
        intensity = if (warmBaseline) 0.22f else 0f
        targetIntensity = intensity
        holdTimerSec = 0f
        emotionTransitionAlpha = 1f

        activeGesture = NpcBodyGesture.NONE
        gestureTimerSec = 0f
        gestureDurationSec = 0f
        gesturePhaseSec = 0f

        blinkTimerSec = nextUnitRand() * 2.4f
        nextBlinkIntervalSec = 2.6f + nextUnitRand() * 3.0f
        blinkPhaseSec = -1f
        blinkAmount = 0f
        completedBlinkCount = 0

        microMotionClockSec = nextUnitRand() * 6.283f
        microGazeTimerSec = 0f
        nextGazeShiftSec = 1.8f + nextUnitRand() * 2.2f
        microGazeYawOffsetDeg = 0f
        microGazePitchOffsetDeg = 0f
        eyeContactStrength = 0f
        speechEnvelope = 0f

        smoothedHeadYawDeg = 0f
        smoothedHeadPitchDeg = 0f
        smoothedHeadRollDeg = 0f

        smileCurve = if (warmBaseline) 0.16f else 0f
        browHeight = 0f
        browFurrow = 0f
        eyeWiden = 0f
        mouthOpen = 0f
        eyeGazeU = 0f
        eyeGazeV = 0f

        spinePitchDeg = 0f
        chestPitchDeg = 0f
        chestYawDeg = 0f
        armAccentDeg = 0f
    }

    fun snapshotFacialParams(): NpcFacialExpressionParams = NpcFacialExpressionParams(
        blinkAmount = blinkAmount,
        smileCurve = smileCurve,
        browHeight = browHeight,
        browFurrow = browFurrow,
        eyeWiden = eyeWiden,
        mouthOpen = mouthOpen,
        eyeGazeU = eyeGazeU,
        eyeGazeV = eyeGazeV
    ).clampSafe()

    fun snapshotPostureOverlay(): NpcPostureOverlay = NpcPostureOverlay(
        headRollDeg = smoothedHeadRollDeg,
        headNodOffsetDeg = (smoothedHeadPitchDeg).coerceIn(-10f, 10f),
        spinePitchDeg = spinePitchDeg,
        chestPitchDeg = chestPitchDeg,
        chestYawDeg = chestYawDeg,
        armAccentDeg = armAccentDeg
    ).clampSafe()
}
