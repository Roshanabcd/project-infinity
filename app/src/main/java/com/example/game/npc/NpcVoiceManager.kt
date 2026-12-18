package com.example.game.npc

import android.content.Context
import android.media.AudioAttributes
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import com.example.game.audio.CharacterFootstepAudioSpec
import com.example.game.audio.OfflineStereoAudioMixer
import com.example.game.player.BodyPreset
import com.example.game.settings.GameSettings
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin

/**
 * Offline speech backend abstraction allowing Android offline TTS, procedural formant fallback,
 * and deterministic JVM test timing to share identical lifecycle and synchronization semantics.
 */
interface NpcSpeechBackend {
    val isReady: Boolean
    val isUsingFallbackSynth: Boolean
    val backendDisplayLabel: String

    fun speak(
        utteranceId: String,
        params: NpcEmotionalSpeechParams,
        onStart: (String) -> Unit,
        onDone: (String) -> Unit,
        onError: (String) -> Unit
    ): Boolean

    fun stop()
    fun release()
}

/**
 * Android native on-device offline [TextToSpeech] backend.
 *
 * Strictly filters voices to local offline voices (`!voice.isNetworkConnectionRequired`) so
 * spoken NPC dialogue works 100% offline with zero cloud APIs or network permissions.
 */
class AndroidOfflineTtsBackend(context: Context) : NpcSpeechBackend {
    private val released = AtomicBoolean(false)
    private val ready = AtomicBoolean(false)
    private val lock = Any()

    private var tts: TextToSpeech? = null
    private var offlineMaleVoices: List<Voice> = emptyList()
    private var offlineFemaleVoices: List<Voice> = emptyList()
    private var allOfflineVoices: List<Voice> = emptyList()

    @Volatile
    private var activeStartCallback: ((String) -> Unit)? = null
    @Volatile
    private var activeDoneCallback: ((String) -> Unit)? = null
    @Volatile
    private var activeErrorCallback: ((String) -> Unit)? = null

    override val isReady: Boolean
        get() = ready.get() && !released.get()

    override val isUsingFallbackSynth: Boolean = false

    override val backendDisplayLabel: String
        get() = if (allOfflineVoices.isNotEmpty()) {
            "Offline Device Voice (${allOfflineVoices.size})"
        } else {
            "Offline Device Voice"
        }

    init {
        runCatching {
            val appCtx = context.applicationContext
            var engineRef: TextToSpeech? = null
            engineRef = TextToSpeech(appCtx) { status ->
                if (released.get()) {
                    runCatching { engineRef?.shutdown() }
                    return@TextToSpeech
                }
                if (status == TextToSpeech.SUCCESS) {
                    synchronized(lock) {
                        val engine = engineRef ?: tts ?: return@synchronized
                        tts = engine
                        configureEngineLocked(engine)
                    }
                } else {
                    ready.set(false)
                }
            }
            synchronized(lock) {
                tts = engineRef
            }
        }.onFailure {
            ready.set(false)
        }
    }

    private fun configureEngineLocked(engine: TextToSpeech) {
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_GAME)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
        runCatching { engine.setAudioAttributes(attrs) }

        val langStatus = runCatching {
            val us = engine.setLanguage(Locale.US)
            if (us == TextToSpeech.LANG_MISSING_DATA || us == TextToSpeech.LANG_NOT_SUPPORTED) {
                engine.setLanguage(Locale.ENGLISH)
            } else {
                us
            }
        }.getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED)

        if (langStatus == TextToSpeech.LANG_MISSING_DATA || langStatus == TextToSpeech.LANG_NOT_SUPPORTED) {
            ready.set(false)
            return
        }

        // Collect strictly offline local English voices (zero network dependency)
        val voices = runCatching { engine.voices }.getOrNull().orEmpty()
            .filter { v ->
                !v.isNetworkConnectionRequired &&
                    v.locale != null &&
                    v.locale.language.equals("en", ignoreCase = true)
            }
            .sortedBy { it.name }

        allOfflineVoices = voices
        val males = ArrayList<Voice>()
        val females = ArrayList<Voice>()
        for (v in voices) {
            val lower = v.name.lowercase(Locale.ROOT)
            val isFemale = lower.contains("female") || lower.contains("-f-") || lower.endsWith("-f") ||
                lower.contains("_f_") || lower.contains("sfg") || lower.contains("tpf") ||
                lower.contains("iob") || lower.contains("sfb") || lower.contains("woman")
            val isMale = lower.contains("male") && !isFemale || lower.contains("-m-") || lower.endsWith("-m") ||
                lower.contains("_m_") || lower.contains("iom") || lower.contains("tpd") ||
                lower.contains("iol") || lower.contains("man")
            if (isFemale) {
                females.add(v)
            } else if (isMale) {
                males.add(v)
            }
        }
        offlineMaleVoices = males
        offlineFemaleVoices = females

        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {
                if (utteranceId != null) {
                    activeStartCallback?.invoke(utteranceId)
                }
            }

            override fun onDone(utteranceId: String?) {
                if (utteranceId != null) {
                    activeDoneCallback?.invoke(utteranceId)
                }
            }

            @Deprecated("Deprecated in Android API")
            override fun onError(utteranceId: String?) {
                if (utteranceId != null) {
                    activeErrorCallback?.invoke(utteranceId)
                }
            }

            override fun onError(utteranceId: String?, errorCode: Int) {
                if (utteranceId != null) {
                    activeErrorCallback?.invoke(utteranceId)
                }
            }
        })

        ready.set(true)
    }

    override fun speak(
        utteranceId: String,
        params: NpcEmotionalSpeechParams,
        onStart: (String) -> Unit,
        onDone: (String) -> Unit,
        onError: (String) -> Unit
    ): Boolean {
        if (!isReady || params.spokenText.isBlank()) return false
        return synchronized(lock) {
            val engine = tts ?: return@synchronized false
            activeStartCallback = onStart
            activeDoneCallback = onDone
            activeErrorCallback = onError

            // Select an offline local voice matching the NPC's body preset & deterministic identity slot
            val selectedVoice = selectOfflineVoiceLocked(params.voiceProfile)
            if (selectedVoice != null) {
                runCatching { engine.voice = selectedVoice }
            }

            // Apply personality + emotion modulated pitch and speech rate
            runCatching {
                engine.setPitch(params.effectivePitch.coerceIn(NpcVoiceDialogueSpec.MIN_PITCH, NpcVoiceDialogueSpec.MAX_PITCH))
                engine.setSpeechRate(params.effectiveSpeechRate.coerceIn(NpcVoiceDialogueSpec.MIN_SPEECH_RATE, NpcVoiceDialogueSpec.MAX_SPEECH_RATE))
            }

            val bundle = Bundle().apply {
                putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, params.effectiveVolume.coerceIn(0f, 1f))
            }

            val result = runCatching {
                engine.speak(params.spokenText, TextToSpeech.QUEUE_FLUSH, bundle, utteranceId)
            }.getOrDefault(TextToSpeech.ERROR)

            result == TextToSpeech.SUCCESS
        }
    }

    private fun selectOfflineVoiceLocked(profile: NpcVoiceProfile): Voice? {
        val preferredPool = when (profile.bodyPreset) {
            BodyPreset.MALE -> if (offlineMaleVoices.isNotEmpty()) offlineMaleVoices else allOfflineVoices
            BodyPreset.FEMALE -> if (offlineFemaleVoices.isNotEmpty()) offlineFemaleVoices else allOfflineVoices
        }
        if (preferredPool.isEmpty()) return null
        val index = abs(profile.voiceSeed) % preferredPool.size
        return preferredPool[index]
    }

    override fun stop() {
        synchronized(lock) {
            runCatching { tts?.stop() }
        }
    }

    override fun release() {
        if (!released.compareAndSet(false, true)) return
        ready.set(false)
        activeStartCallback = null
        activeDoneCallback = null
        activeErrorCallback = null
        synchronized(lock) {
            runCatching {
                tts?.stop()
                tts?.shutdown()
            }
            tts = null
        }
    }
}

/**
 * 100% offline formant-syllable PCM synthesizer fallback routed through [OfflineStereoAudioMixer].
 *
 * Guarantees responsive, personality-pitched, emotionally contoured vocal cadence even on devices
 * without an installed Android TTS voice pack or during headless JVM tests.
 */
class OfflineFormantVoiceFallbackBackend(
    private val stereoMixer: OfflineStereoAudioMixer
) : NpcSpeechBackend {
    override val isReady: Boolean = true
    override val isUsingFallbackSynth: Boolean = true
    override val backendDisplayLabel: String = "Offline Formant Voice"

    override fun speak(
        utteranceId: String,
        params: NpcEmotionalSpeechParams,
        onStart: (String) -> Unit,
        onDone: (String) -> Unit,
        onError: (String) -> Unit
    ): Boolean {
        if (params.spokenText.isBlank()) return false
        val pcm = synthesizeFormantUtterancePcm(params)
        if (pcm.isEmpty()) return false
        val gain = (params.effectiveVolume * 0.72f).coerceIn(0.08f, 0.85f)
        val ok = stereoMixer.playVoice(
            samples = pcm,
            leftGain = gain,
            rightGain = gain,
            pitchRate = 1.0f,
            lowPassCutoffHz = 4200f,
            isNpcVoice = false
        )
        if (ok) {
            onStart(utteranceId)
        }
        return ok
    }

    override fun stop() {
        stereoMixer.clearAllVoices()
    }

    override fun release() {
        stereoMixer.release()
    }

    companion object {
        private const val SAMPLE_RATE = CharacterFootstepAudioSpec.SAMPLE_RATE_HZ
        private const val MAX_FALLBACK_SYNTH_SEC = 4.2f

        /**
         * Pure-Kotlin deterministic syllable-formant PCM generator driven directly by
         * [NpcEmotionalSpeechParams]. Produces warm, non-clipping 16-bit mono PCM.
         */
        fun synthesizeFormantUtterancePcm(params: NpcEmotionalSpeechParams): ShortArray {
            val text = params.spokenText.trim()
            if (text.isEmpty()) return ShortArray(0)

            val words = text.split(Regex("\\s+")).filter { it.isNotEmpty() }
            if (words.isEmpty()) return ShortArray(0)

            val targetSec = params.estimatedDurationSec.coerceIn(0.55f, MAX_FALLBACK_SYNTH_SEC)
            val totalSamples = (targetSec * SAMPLE_RATE).toInt().coerceIn(2048, (MAX_FALLBACK_SYNTH_SEC * SAMPLE_RATE).toInt())
            val out = ShortArray(totalSamples)

            val baseF0 = (params.voiceProfile.formantBaseHz * (0.72f + params.effectivePitch * 0.28f))
                .coerceIn(85f, 320f)
            val syllableCount = words.sumOf { w -> (w.length / 3).coerceIn(1, 3) }.coerceIn(2, 22)
            val samplesPerSyllable = (totalSamples / syllableCount).coerceAtLeast(600)

            var phase1 = 0.0
            var phase2 = 0.0
            var phase3 = 0.0
            var seed = params.voiceProfile.voiceSeed xor text.hashCode()

            for (i in 0 until totalSamples) {
                val uGlobal = i.toFloat() / totalSamples.toFloat()
                val sylIndex = (i / samplesPerSyllable).coerceAtMost(syllableCount - 1)
                val sylPos = (i - sylIndex * samplesPerSyllable).toFloat() / samplesPerSyllable.toFloat()

                // Short natural pause at the tail of each syllable
                val env = if (sylPos > 0.80f) {
                    0f
                } else {
                    val activeU = sylPos / 0.80f
                    val attack = (activeU / 0.14f).coerceIn(0f, 1f)
                    val release = ((1f - activeU) / 0.22f).coerceIn(0f, 1f)
                    attack * release
                }

                // Emotional prosody contour
                val contourMul = when (params.contour) {
                    NpcVoiceContour.WARM_LIFT -> 1.0f + 0.10f * sin(uGlobal * PI.toFloat()) + 0.04f * uGlobal
                    NpcVoiceContour.SOFT_FALL -> 1.04f - 0.14f * uGlobal
                    NpcVoiceContour.SHARP_EMPHATIC -> 1.0f + 0.12f * sin(sylPos * PI.toFloat()) - 0.04f * uGlobal
                    NpcVoiceContour.TENSE_TREMOLO -> 1.03f + 0.06f * sin(uGlobal * 42f)
                    NpcVoiceContour.RISING_BRIGHT -> 0.96f + 0.18f * uGlobal
                    NpcVoiceContour.STEADY -> 1.0f + 0.03f * sin(uGlobal * 2f * PI.toFloat())
                }

                // Per-syllable formant vowel color derived deterministically from character text
                val charCode = text[(sylIndex * 5) % text.length].code
                val f0 = baseF0 * contourMul * (0.94f + ((charCode % 7) * 0.018f))
                val formant1 = (420f + (charCode % 5) * 95f) * (if (params.voiceProfile.bodyPreset == BodyPreset.FEMALE) 1.15f else 0.96f)
                val formant2 = (1180f + (charCode % 4) * 210f) * (0.90f + params.voiceProfile.warmth * 0.18f)

                phase1 += 2.0 * PI * f0 / SAMPLE_RATE
                phase2 += 2.0 * PI * formant1 / SAMPLE_RATE
                phase3 += 2.0 * PI * formant2 / SAMPLE_RATE

                // Gentle vocal breathiness + harmonic formant blend
                seed = seed * 1664525 + 1013904223
                val noise = ((seed ushr 16) and 0x7FFF) / 32767.5f - 0.5f
                val glottal = 0.52f * sin(phase1).toFloat() + 0.26f * sin(phase1 * 2.0).toFloat()
                val formants = 0.28f * sin(phase2).toFloat() + 0.14f * sin(phase3).toFloat()
                val sample = (glottal * 0.65f + formants * 0.55f + noise * 0.05f) * env * 0.62f

                // Smooth global fade-in/out to prevent clicks
                val edgeFade = (i / 180f).coerceIn(0f, 1f) * ((totalSamples - 1 - i) / 240f).coerceIn(0f, 1f)
                val finalVal = (sample * edgeFade).coerceIn(-0.92f, 0.92f)
                out[i] = (finalVal * 32767f).toInt().toShort()
            }
            return out
        }
    }
}

/**
 * Coordinates offline NPC voice synthesis, distinct personality/identity voice profiling,
 * emotional speech modulation, Voice/Text mode switching, dialogue turn synchronization,
 * and facial lip-sync envelope generation.
 */
class NpcVoiceManager(
    appContext: Context? = null,
    private val enableAudioHardware: Boolean = true,
    customBackend: NpcSpeechBackend? = null
) {
    private data class ActiveTurnContext(
        val npcId: Int,
        val identity: NpcIdentityProfile,
        val text: String,
        val emotion: NpcEmotion,
        val emotionIntensity: Float,
        val mood: DialogueMood
    )

    private val utteranceCounter = AtomicInteger(0)
    private val lock = Any()
    private val released = AtomicBoolean(false)

    private val primaryBackend: NpcSpeechBackend? = when {
        customBackend != null -> customBackend
        appContext != null && enableAudioHardware -> AndroidOfflineTtsBackend(appContext)
        else -> null
    }

    private val ownedFallbackMixer: OfflineStereoAudioMixer? =
        if (customBackend == null && enableAudioHardware) {
            OfflineStereoAudioMixer(
                sampleRate = CharacterFootstepAudioSpec.SAMPLE_RATE_HZ,
                maxVoices = 4,
                enableHardwarePlayback = true
            )
        } else {
            null
        }

    private val fallbackBackend: OfflineFormantVoiceFallbackBackend? =
        ownedFallbackMixer?.let { OfflineFormantVoiceFallbackBackend(it) }

    private var activeTurnContext: ActiveTurnContext? = null
    private var activeUtteranceId: String = ""
    private var activeEstimatedDurationSec: Float = 0f
    private var activeElapsedSec: Float = 0f
    private var activeBackendUsesHardwareCallbacks: Boolean = false
    private var paused: Boolean = false

    @Volatile
    var playbackState: NpcSpeechPlaybackState = NpcSpeechPlaybackState()
        private set

    fun deriveProfile(identity: NpcIdentityProfile): NpcVoiceProfile =
        NpcVoiceDialogueSpec.deriveVoiceProfile(identity)

    fun setConversationMode(
        mode: NpcConversationMode,
        settings: GameSettings? = null,
        replayCurrentTurnIfVoice: Boolean = true
    ): NpcSpeechPlaybackState {
        val currentTurn: ActiveTurnContext?
        synchronized(lock) {
            if (playbackState.conversationMode == mode) {
                return playbackState
            }
            playbackState = playbackState.copy(conversationMode = mode)
            currentTurn = activeTurnContext
        }
        if (mode == NpcConversationMode.TEXT) {
            stopSpeaking(clearActiveTurn = false)
        } else if (replayCurrentTurnIfVoice && currentTurn != null && settings != null) {
            speakDialogueTurn(
                npcId = currentTurn.npcId,
                identity = currentTurn.identity,
                text = currentTurn.text,
                emotion = currentTurn.emotion,
                emotionIntensity = currentTurn.emotionIntensity,
                mood = currentTurn.mood,
                settings = settings,
                forceSpeak = true
            )
        }
        return playbackState
    }

    /**
     * Synchronizes spoken offline speech with a dialogue turn.
     * In [NpcConversationMode.TEXT] mode, stops any previous speech and stays silent unless [forceSpeak] is true.
     */
    fun speakDialogueTurn(
        npcId: Int,
        identity: NpcIdentityProfile,
        text: String,
        emotion: NpcEmotion,
        emotionIntensity: Float,
        mood: DialogueMood,
        settings: GameSettings,
        forceSpeak: Boolean = false
    ): Boolean {
        if (released.get()) return false
        val profile = NpcVoiceDialogueSpec.deriveVoiceProfile(identity)
        val params = NpcVoiceDialogueSpec.resolveEmotionalSpeech(
            profile = profile,
            text = text,
            emotion = emotion,
            emotionIntensity = emotionIntensity,
            mood = mood,
            masterVolume = settings.masterVolume,
            npcVoiceVolume = settings.npcVoiceVolume
        )

        synchronized(lock) {
            activeTurnContext = ActiveTurnContext(
                npcId = npcId,
                identity = identity,
                text = text,
                emotion = emotion,
                emotionIntensity = emotionIntensity,
                mood = mood
            )
        }

        val mode = playbackState.conversationMode
        if (!forceSpeak && !mode.spokenOutputEnabled) {
            stopSpeaking(clearActiveTurn = false)
            synchronized(lock) {
                playbackState = playbackState.copy(
                    activeNpcId = npcId,
                    voiceTimbreLabel = profile.timbreLabel,
                    lastEmotion = emotion
                )
            }
            return false
        }

        if (paused || params.spokenText.isBlank()) {
            stopSpeaking(clearActiveTurn = false)
            return false
        }

        // Cancel any previously playing utterance cleanly before starting the new turn
        stopBackendsOnly()

        val uttId = "npc_${npcId}_utt_${utteranceCounter.incrementAndGet()}"
        val chosenBackend = selectActiveBackend()
        var usesHardwareCallbacks = false
        var usingFallback = false
        var backendLabel = "Offline Voice"

        if (chosenBackend != null) {
            val started = chosenBackend.speak(
                utteranceId = uttId,
                params = params,
                onStart = { id -> onBackendUtteranceStart(id) },
                onDone = { id -> onBackendUtteranceDone(id) },
                onError = { id -> onBackendUtteranceError(id, params) }
            )
            if (started) {
                usesHardwareCallbacks = !chosenBackend.isUsingFallbackSynth
                usingFallback = chosenBackend.isUsingFallbackSynth
                backendLabel = chosenBackend.backendDisplayLabel
            } else if (chosenBackend !== fallbackBackend && fallbackBackend != null) {
                // Seamless offline fallback if device TTS returns error at speak time
                fallbackBackend.speak(
                    utteranceId = uttId,
                    params = params,
                    onStart = { id -> onBackendUtteranceStart(id) },
                    onDone = { id -> onBackendUtteranceDone(id) },
                    onError = { }
                )
                usesHardwareCallbacks = false
                usingFallback = true
                backendLabel = fallbackBackend.backendDisplayLabel
            }
        } else {
            // Headless JVM test mode: deterministic offline synthesis envelope & progression timing
            usesHardwareCallbacks = false
            usingFallback = false
            backendLabel = "Offline Voice (Simulated)"
        }

        synchronized(lock) {
            activeUtteranceId = uttId
            activeEstimatedDurationSec = params.estimatedDurationSec
            activeElapsedSec = 0f
            activeBackendUsesHardwareCallbacks = usesHardwareCallbacks
            playbackState = playbackState.copy(
                isSpeaking = true,
                isOfflineVoiceReady = true,
                usingFallbackSynth = usingFallback,
                backendLabel = backendLabel,
                activeNpcId = npcId,
                activeUtteranceId = uttId,
                voiceTimbreLabel = profile.timbreLabel,
                speechProgress = 0.02f,
                lipSyncAmplitude = 0.28f,
                lastSpokenText = params.spokenText,
                lastAppliedPitch = params.effectivePitch,
                lastAppliedRate = params.effectiveSpeechRate,
                lastEmotion = emotion,
                spokenUtteranceCount = playbackState.spokenUtteranceCount + 1
            )
        }
        return true
    }

    fun replayActiveLine(settings: GameSettings): Boolean {
        val turn = synchronized(lock) { activeTurnContext } ?: return false
        return speakDialogueTurn(
            npcId = turn.npcId,
            identity = turn.identity,
            text = turn.text,
            emotion = turn.emotion,
            emotionIntensity = turn.emotionIntensity,
            mood = turn.mood,
            settings = settings,
            forceSpeak = true
        )
    }

    fun stopSpeaking(clearActiveTurn: Boolean = true) {
        stopBackendsOnly()
        synchronized(lock) {
            if (clearActiveTurn) {
                activeTurnContext = null
            }
            activeUtteranceId = ""
            activeEstimatedDurationSec = 0f
            activeElapsedSec = 0f
            activeBackendUsesHardwareCallbacks = false
            playbackState = playbackState.copy(
                isSpeaking = false,
                activeUtteranceId = "",
                speechProgress = 0f,
                lipSyncAmplitude = 0f,
                activeNpcId = if (clearActiveTurn) -1 else playbackState.activeNpcId
            )
        }
    }

    /**
     * Advances speech progress, natural lip-sync amplitude envelope, and completion safety timeouts.
     */
    fun step(dt: Float) {
        val safeDt = dt.coerceIn(0f, 0.1f)
        if (safeDt <= 0f) return
        synchronized(lock) {
            val state = playbackState
            if (!state.isSpeaking) {
                if (state.lipSyncAmplitude > 0.001f) {
                    val decayed = state.lipSyncAmplitude * exp(-safeDt * 14f)
                    playbackState = state.copy(lipSyncAmplitude = if (decayed < 0.01f) 0f else decayed)
                }
                return
            }

            activeElapsedSec += safeDt
            val estDur = activeEstimatedDurationSec.coerceAtLeast(NpcVoiceDialogueSpec.MIN_UTTERANCE_DURATION_SEC)
            val progress = (activeElapsedSec / estDur).coerceIn(0f, 1f)

            // Hardware TTS finishes on real `onDone` callback, with a safety cap in case OEM TTS drops a callback;
            // Fallback & headless JVM modes finish deterministically at `estDur`.
            val maxAllowedSec = if (activeBackendUsesHardwareCallbacks) estDur + 3.0f else estDur
            if (activeElapsedSec >= maxAllowedSec) {
                activeUtteranceId = ""
                activeElapsedSec = 0f
                playbackState = state.copy(
                    isSpeaking = false,
                    activeUtteranceId = "",
                    speechProgress = 1f,
                    lipSyncAmplitude = 0f
                )
                return
            }

            // Natural syllabic lip-sync envelope synced to speech cadence and voice rate
            val rateScale = state.lastAppliedRate.coerceIn(0.72f, 1.38f)
            val hz = NpcVoiceDialogueSpec.LIP_SYNC_MODULATION_HZ * rateScale
            val wave = 0.5f + 0.5f * sin(activeElapsedSec * hz) *
                (0.65f + 0.35f * sin(activeElapsedSec * (hz * 0.41f)))
            val amp = (0.14f + wave * 0.36f).coerceIn(0f, 0.52f)

            playbackState = state.copy(
                speechProgress = if (activeBackendUsesHardwareCallbacks) progress.coerceAtMost(0.96f) else progress,
                lipSyncAmplitude = amp
            )
        }
    }

    fun onPause() {
        paused = true
        stopSpeaking(clearActiveTurn = false)
        ownedFallbackMixer?.onPause()
    }

    fun onResume() {
        if (!released.get()) {
            paused = false
            ownedFallbackMixer?.onResume()
        }
    }

    fun release() {
        if (!released.compareAndSet(false, true)) return
        stopSpeaking(clearActiveTurn = true)
        runCatching { primaryBackend?.release() }
        runCatching { fallbackBackend?.release() }
    }

    private fun selectActiveBackend(): NpcSpeechBackend? {
        val primary = primaryBackend
        if (primary != null && primary.isReady) return primary
        return fallbackBackend
    }

    private fun stopBackendsOnly() {
        runCatching { primaryBackend?.stop() }
        runCatching { fallbackBackend?.stop() }
    }

    private fun onBackendUtteranceStart(utteranceId: String) {
        synchronized(lock) {
            if (utteranceId == activeUtteranceId) {
                playbackState = playbackState.copy(isSpeaking = true)
            }
        }
    }

    private fun onBackendUtteranceDone(utteranceId: String) {
        synchronized(lock) {
            if (utteranceId == activeUtteranceId) {
                activeUtteranceId = ""
                activeElapsedSec = 0f
                playbackState = playbackState.copy(
                    isSpeaking = false,
                    activeUtteranceId = "",
                    speechProgress = 1f,
                    lipSyncAmplitude = 0f
                )
            }
        }
    }

    private fun onBackendUtteranceError(utteranceId: String, params: NpcEmotionalSpeechParams) {
        val shouldFallback = synchronized(lock) {
            utteranceId == activeUtteranceId && fallbackBackend != null && !playbackState.usingFallbackSynth
        }
        if (shouldFallback && fallbackBackend != null) {
            fallbackBackend.speak(
                utteranceId = utteranceId,
                params = params,
                onStart = { },
                onDone = { },
                onError = { }
            )
            synchronized(lock) {
                if (utteranceId == activeUtteranceId) {
                    activeBackendUsesHardwareCallbacks = false
                    playbackState = playbackState.copy(
                        usingFallbackSynth = true,
                        backendLabel = fallbackBackend.backendDisplayLabel
                    )
                }
            }
        } else {
            onBackendUtteranceDone(utteranceId)
        }
    }
}
