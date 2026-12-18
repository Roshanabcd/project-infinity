package com.example.game.npc

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.core.content.ContextCompat
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Classified offline speech recognition error categories for deterministic fallback handling.
 */
enum class SpeechRecognitionErrorKind {
    OFFLINE_UNAVAILABLE,
    PERMISSION_DENIED,
    NO_MATCH_OR_TIMEOUT,
    TRANSIENT_ERROR
}

/**
 * Listener callbacks delivered by any [NpcSpeechRecognitionBackend] (Android on-device or JVM mock).
 */
interface NpcSpeechRecognitionListener {
    fun onReadyForSpeech()
    fun onRmsChanged(normalizedLevel: Float)
    fun onPartialTranscript(partial: String)
    fun onFinalTranscripts(candidates: List<String>)
    fun onError(kind: SpeechRecognitionErrorKind, detailMessage: String)
}

/**
 * Offline speech recognition abstraction allowing Android's on-device [SpeechRecognizer]
 * and deterministic pure-JVM tests to share identical lifecycle, authorization, and fallback semantics.
 */
interface NpcSpeechRecognitionBackend {
    val capability: OfflineSpeechCapability
    val isOfflineAvailable: Boolean
    val backendDisplayLabel: String

    fun hasMicrophonePermission(): Boolean

    fun startListening(listener: NpcSpeechRecognitionListener): Boolean

    fun stopListening()

    fun cancelListening()

    fun release()
}

/**
 * Android native on-device / offline-preferred [SpeechRecognizer] backend.
 *
 * Key guarantees:
 * - Zero cloud/paid APIs and zero INTERNET permission.
 * - Uses Android 12+ (API 31+) `SpeechRecognizer.createOnDeviceSpeechRecognizer` when available,
 *   falling back to `SpeechRecognizer.createSpeechRecognizer` with `EXTRA_PREFER_OFFLINE = true`.
 * - Dispatches every Android `SpeechRecognizer` call strictly on `Looper.getMainLooper()`.
 * - Immediately cancels and destroys the active recognizer instance on stop/cancel/release so the
 *   hardware microphone indicator shuts off cleanly with zero background retention.
 */
class AndroidOfflineSpeechRecognizerBackend(
    context: Context
) : NpcSpeechRecognitionBackend {

    private val appContext: Context = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val released = AtomicBoolean(false)
    private val active = AtomicBoolean(false)

    private var recognizer: SpeechRecognizer? = null
    private var activeListener: NpcSpeechRecognitionListener? = null

    @Volatile
    private var runtimeOfflineUnavailable: Boolean = false

    private val detectedCapability: OfflineSpeechCapability = probeCapability(appContext)

    override val capability: OfflineSpeechCapability
        get() = if (runtimeOfflineUnavailable) OfflineSpeechCapability.UNAVAILABLE else detectedCapability

    override val isOfflineAvailable: Boolean
        get() = !released.get() && !runtimeOfflineUnavailable && detectedCapability != OfflineSpeechCapability.UNAVAILABLE

    override val backendDisplayLabel: String
        get() = when (capability) {
            OfflineSpeechCapability.ON_DEVICE_API31 -> "On-Device Speech"
            OfflineSpeechCapability.PREFER_OFFLINE_SERVICE -> "Offline Speech"
            OfflineSpeechCapability.UNAVAILABLE -> "Text Fallback"
        }

    override fun hasMicrophonePermission(): Boolean {
        return runCatching {
            ContextCompat.checkSelfPermission(appContext, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
    }

    override fun startListening(listener: NpcSpeechRecognitionListener): Boolean {
        if (released.get() || !isOfflineAvailable || !hasMicrophonePermission()) {
            return false
        }
        active.set(true)
        activeListener = listener
        runOnMain {
            if (released.get() || !active.get()) return@runOnMain
            destroyRecognizerLocked()
            val sr = createRecognizerLocked()
            if (sr == null) {
                runtimeOfflineUnavailable = true
                active.set(false)
                listener.onError(
                    SpeechRecognitionErrorKind.OFFLINE_UNAVAILABLE,
                    "Offline speech recognition service unavailable"
                )
                return@runOnMain
            }
            recognizer = sr
            sr.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    if (active.get()) activeListener?.onReadyForSpeech()
                }

                override fun onBeginningOfSpeech() = Unit

                override fun onRmsChanged(rmsdB: Float) {
                    if (active.get()) {
                        // Typical Android speech RMS spans roughly -2 dB .. +10 dB
                        val norm = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
                        activeListener?.onRmsChanged(norm)
                    }
                }

                override fun onBufferReceived(buffer: ByteArray?) = Unit

                override fun onEndOfSpeech() = Unit

                override fun onError(error: Int) {
                    val wasActive = active.getAndSet(false)
                    val cb = activeListener
                    destroyRecognizerLocked()
                    if (!wasActive || cb == null) return
                    val (kind, detail) = classifyAndroidError(error)
                    if (kind == SpeechRecognitionErrorKind.OFFLINE_UNAVAILABLE) {
                        runtimeOfflineUnavailable = true
                    }
                    cb.onError(kind, detail)
                }

                override fun onResults(results: Bundle?) {
                    val wasActive = active.getAndSet(false)
                    val cb = activeListener
                    destroyRecognizerLocked()
                    if (!wasActive || cb == null) return
                    val list = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
                    if (list.isEmpty()) {
                        cb.onError(SpeechRecognitionErrorKind.NO_MATCH_OR_TIMEOUT, "No speech recognized")
                    } else {
                        cb.onFinalTranscripts(list)
                    }
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    if (!active.get()) return
                    val partial = partialResults
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                        .orEmpty()
                    if (partial.isNotBlank()) {
                        activeListener?.onPartialTranscript(partial)
                    }
                }

                override fun onEvent(eventType: Int, params: Bundle?) = Unit
            })

            val intent = buildOfflineRecognitionIntent()
            runCatching {
                sr.startListening(intent)
            }.onFailure { err ->
                active.set(false)
                destroyRecognizerLocked()
                listener.onError(
                    SpeechRecognitionErrorKind.OFFLINE_UNAVAILABLE,
                    err.message ?: "Failed to start offline speech recognizer"
                )
            }
        }
        return true
    }

    override fun stopListening() {
        if (!active.get()) return
        runOnMain {
            runCatching { recognizer?.stopListening() }
        }
    }

    override fun cancelListening() {
        active.set(false)
        activeListener = null
        runOnMain {
            destroyRecognizerLocked()
        }
    }

    override fun release() {
        if (!released.compareAndSet(false, true)) return
        cancelListening()
    }

    private fun createRecognizerLocked(): SpeechRecognizer? {
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                SpeechRecognizer.isOnDeviceRecognitionAvailable(appContext)
            ) {
                SpeechRecognizer.createOnDeviceSpeechRecognizer(appContext)
            } else if (SpeechRecognizer.isRecognitionAvailable(appContext)) {
                SpeechRecognizer.createSpeechRecognizer(appContext)
            } else {
                null
            }
        }.getOrNull()
    }

    private fun destroyRecognizerLocked() {
        val sr = recognizer ?: return
        recognizer = null
        runCatching { sr.cancel() }
        runCatching { sr.destroy() }
    }

    private fun buildOfflineRecognitionIntent(): Intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.US.toLanguageTag())
        putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
        putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
        putExtra(
            RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS,
            NpcVoiceConversationSpec.COMPLETE_SILENCE_LENGTH_MS
        )
        putExtra(
            RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS,
            NpcVoiceConversationSpec.POSSIBLY_COMPLETE_SILENCE_LENGTH_MS
        )
        putExtra(
            RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS,
            NpcVoiceConversationSpec.MIN_SPEECH_LENGTH_MS
        )
    }

    private fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post(block)
        }
    }

    companion object {
        fun probeCapability(context: Context): OfflineSpeechCapability {
            val appCtx = context.applicationContext
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val onDevice = runCatching {
                    SpeechRecognizer.isOnDeviceRecognitionAvailable(appCtx)
                }.getOrDefault(false)
                if (onDevice) return OfflineSpeechCapability.ON_DEVICE_API31
            }
            val serviceAvailable = runCatching {
                SpeechRecognizer.isRecognitionAvailable(appCtx)
            }.getOrDefault(false)
            return if (serviceAvailable) {
                OfflineSpeechCapability.PREFER_OFFLINE_SERVICE
            } else {
                OfflineSpeechCapability.UNAVAILABLE
            }
        }

        fun classifyAndroidError(errorCode: Int): Pair<SpeechRecognitionErrorKind, String> = when (errorCode) {
            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS ->
                SpeechRecognitionErrorKind.PERMISSION_DENIED to "Microphone permission required"
            SpeechRecognizer.ERROR_NO_MATCH,
            SpeechRecognizer.ERROR_SPEECH_TIMEOUT ->
                SpeechRecognitionErrorKind.NO_MATCH_OR_TIMEOUT to "Didn't catch any speech"
            SpeechRecognizer.ERROR_NETWORK,
            SpeechRecognizer.ERROR_NETWORK_TIMEOUT,
            SpeechRecognizer.ERROR_SERVER,
            SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED,
            SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE,
            SpeechRecognizer.ERROR_CANNOT_CHECK_SUPPORT ->
                SpeechRecognitionErrorKind.OFFLINE_UNAVAILABLE to "Offline speech pack unavailable on device"
            else ->
                SpeechRecognitionErrorKind.TRANSIENT_ERROR to "Speech recognizer paused (code $errorCode)"
        }
    }
}
