package com.example.game.npc

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import com.example.game.settings.GameSettings
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Phase 3.1 Lightweight Offline Procedural Pedestrian Audio Manager:
 * - Generates compact 22.05 kHz mono PCM cues offline (soft footsteps, friendly greeting chime, startled cue)
 * - Enforces strict distance attenuation & simultaneous voice cap (<= 3 voices, cooldown gated)
 * - Tracks gentle ambient crowd murmur intensity scaled by nearby visible pedestrian density
 * - Supports enableAudioHardware = false for deterministic JVM unit tests
 */
class NpcAudioManager(
    private val enableAudioHardware: Boolean = true
) {
    companion object {
        private const val SAMPLE_RATE = 22050
        private const val MAX_FOOTSTEP_RANGE = 16.0f
        private const val MAX_REACTION_RANGE = 22.0f
    }

    @Volatile
    private var paused: Boolean = false
    @Volatile
    private var released: Boolean = false

    private var footstepCooldownSec: Float = 0f
    private var reactionCooldownSec: Float = 0f
    private var greetingCooldownSec: Float = 0f

    var currentCrowdAmbienceGain: Float = 0f
        private set
    var lastPlayedCueGain: Float = 0f
        private set
    var totalCuesTriggered: Int = 0
        private set

    private val softStepPcm: ShortArray by lazy { synthesizeSoftFootstep() }
    private val greetingPcm: ShortArray by lazy { synthesizeGreetingAck() }
    private val startledPcm: ShortArray by lazy { synthesizeStartledCue() }

    private var activeVoiceCount: Int = 0

    fun update(
        dt: Float,
        nearbyVisibleNpcs: Int,
        settings: GameSettings
    ) {
        val safeDt = dt.coerceIn(0f, 0.05f)
        if (footstepCooldownSec > 0f) footstepCooldownSec = (footstepCooldownSec - safeDt).coerceAtLeast(0f)
        if (reactionCooldownSec > 0f) reactionCooldownSec = (reactionCooldownSec - safeDt).coerceAtLeast(0f)
        if (greetingCooldownSec > 0f) greetingCooldownSec = (greetingCooldownSec - safeDt).coerceAtLeast(0f)

        val effectiveMaster = effectiveVolume(settings)
        val densityNorm = (nearbyVisibleNpcs / 14f).coerceIn(0f, 1f)
        currentCrowdAmbienceGain = if (paused || released || !settings.ambientPedestrianAudio) {
            0f
        } else {
            densityNorm * 0.24f * effectiveMaster
        }
    }

    fun playNpcFootstep(distanceMeters: Float, settings: GameSettings) {
        if (paused || released || !settings.ambientPedestrianAudio) return
        if (footstepCooldownSec > 0f || distanceMeters > MAX_FOOTSTEP_RANGE) return
        val gain = computeAttenuatedGain(distanceMeters, MAX_FOOTSTEP_RANGE, 0.28f, settings)
        if (gain <= 0.01f) return
        footstepCooldownSec = 0.22f
        triggerPcm(softStepPcm, gain)
    }

    fun playNpcGreeting(distanceMeters: Float, settings: GameSettings) {
        if (paused || released || !settings.ambientPedestrianAudio) return
        if (greetingCooldownSec > 0f || distanceMeters > MAX_REACTION_RANGE) return
        val gain = computeAttenuatedGain(distanceMeters, MAX_REACTION_RANGE, 0.42f, settings)
        if (gain <= 0.01f) return
        greetingCooldownSec = 0.45f
        triggerPcm(greetingPcm, gain)
    }

    fun playNpcStartled(distanceMeters: Float, settings: GameSettings) {
        if (paused || released || !settings.ambientPedestrianAudio) return
        if (reactionCooldownSec > 0f || distanceMeters > MAX_REACTION_RANGE) return
        val gain = computeAttenuatedGain(distanceMeters, MAX_REACTION_RANGE, 0.48f, settings)
        if (gain <= 0.01f) return
        reactionCooldownSec = 0.70f
        triggerPcm(startledPcm, gain)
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
        val falloff = 1f - (d / maxRangeMeters)
        return (falloff * falloff * baseGain * vol).coerceIn(0f, 0.85f)
    }

    private fun effectiveVolume(settings: GameSettings): Float = settings.effectiveSfxGain

    private fun triggerPcm(pcm: ShortArray, gain: Float) {
        lastPlayedCueGain = gain
        totalCuesTriggered++
        if (!enableAudioHardware || activeVoiceCount >= 3) return
        activeVoiceCount++
        val scaled = ShortArray(pcm.size) { i ->
            (pcm[i] * gain).toInt().coerceIn(-32767, 32767).toShort()
        }
        Thread {
            var track: AudioTrack? = null
            try {
                val attrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_GAME)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                val fmt = AudioFormat.Builder()
                    .setSampleRate(SAMPLE_RATE)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
                track = AudioTrack.Builder()
                    .setAudioAttributes(attrs)
                    .setAudioFormat(fmt)
                    .setBufferSizeInBytes(scaled.size * 2)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()
                track.write(scaled, 0, scaled.size)
                track.play()
                val durationMs = (scaled.size * 1000L) / SAMPLE_RATE + 25L
                Thread.sleep(durationMs)
            } catch (_: Throwable) {
            } finally {
                try {
                    track?.stop()
                    track?.release()
                } catch (_: Throwable) {
                }
                activeVoiceCount = (activeVoiceCount - 1).coerceAtLeast(0)
            }
        }.start()
    }

    private fun synthesizeSoftFootstep(): ShortArray {
        val len = (SAMPLE_RATE * 0.065).toInt()
        val out = ShortArray(len)
        var seed = 48271
        for (i in 0 until len) {
            val t = i.toFloat() / SAMPLE_RATE
            val env = exp(-t * 48f)
            seed = (seed * 1664525 + 1013904223)
            val noise = ((seed ushr 16) and 0xFFFF) / 32768f - 1f
            val thump = sin(2.0 * PI * 135.0 * t).toFloat()
            val sample = (thump * 0.55f + noise * 0.35f) * env * 14000f
            out[i] = sample.toInt().coerceIn(-32767, 32767).toShort()
        }
        return out
    }

    private fun synthesizeGreetingAck(): ShortArray {
        // Warm two-note human-friendly acknowledgment chime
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
        // Short upward startled vocal-like inflection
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
    }

    fun onResume() {
        paused = false
    }

    fun release() {
        released = true
        paused = true
    }
}
