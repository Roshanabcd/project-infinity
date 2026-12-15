package com.example.game.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.tanh

/**
 * Efficient, zero-thread-per-footstep offline Stereo PCM Audio Mixer (`22,050 Hz`, 16-bit Stereo):
 * - Eliminates Android AudioTrack creation/destruction overhead and jitter during rapid sprinting/crowds
 * - Supports 12 simultaneous pooled voices with linear-interpolated fractional pitch shifting,
 *   independent equal-power Left/Right stereo spatialization, and per-voice 1-pole low-pass filtering
 * - Uses soft saturation limiting so layered footsteps, landings, and nearby NPCs never digitally clip
 * - Runs completely thread-free in headless JVM unit tests (`enableHardwarePlayback = false`)
 */
class OfflineStereoAudioMixer(
    private val sampleRate: Int = CharacterFootstepAudioSpec.SAMPLE_RATE_HZ,
    private val maxVoices: Int = CharacterFootstepAudioSpec.MAX_SIMULTANEOUS_VOICES,
    private val enableHardwarePlayback: Boolean = true
) {
    private class MixerVoice {
        @Volatile var active: Boolean = false
        var samples: ShortArray = EMPTY_PCM
        var position: Float = 0f
        var pitchRate: Float = 1f
        var leftGain: Float = 0f
        var rightGain: Float = 0f
        var lpfAlpha: Float = 1f
        var lpfState: Float = 0f
        var isNpcVoice: Boolean = false
        var priority: Float = 0f
    }

    private val voices = Array(maxVoices) { MixerVoice() }
    private val lock = Any()
    private val running = AtomicBoolean(false)
    private val paused = AtomicBoolean(false)
    private val released = AtomicBoolean(false)

    private var mixerThread: Thread? = null

    @Volatile
    var totalSubmittedVoices: Int = 0
        private set

    fun activeVoiceCount(): Int = synchronized(lock) {
        var count = 0
        for (i in voices.indices) {
            if (voices[i].active) count++
        }
        count
    }

    fun activeNpcVoiceCount(): Int = synchronized(lock) {
        var count = 0
        for (i in voices.indices) {
            if (voices[i].active && voices[i].isNpcVoice) count++
        }
        count
    }

    /**
     * Submits a mono 16-bit PCM clip into the pooled stereo mixer with fractional pitch,
     * equal-power L/R stereo gains, and per-voice low-pass filtering.
     */
    fun playVoice(
        samples: ShortArray,
        leftGain: Float,
        rightGain: Float,
        pitchRate: Float = 1.0f,
        lowPassCutoffHz: Float = 8800f,
        isNpcVoice: Boolean = false,
        maxNpcVoices: Int = CharacterFootstepAudioSpec.npcSpatial.maxSimultaneousNpcVoices
    ): Boolean {
        if (released.get() || paused.get() || samples.isEmpty()) return false
        val maxGain = maxOf(leftGain, rightGain)
        if (maxGain <= 0.005f) return false

        val clampedPitch = pitchRate.coerceIn(0.65f, 1.55f)
        val lpfAlpha = computeLpfAlpha(lowPassCutoffHz, sampleRate)

        val accepted = synchronized(lock) {
            if (isNpcVoice) {
                var npcActive = 0
                var quietestNpcIdx = -1
                var quietestNpcPriority = Float.MAX_VALUE
                for (i in voices.indices) {
                    val v = voices[i]
                    if (v.active && v.isNpcVoice) {
                        npcActive++
                        if (v.priority < quietestNpcPriority) {
                            quietestNpcPriority = v.priority
                            quietestNpcIdx = i
                        }
                    }
                }
                if (npcActive >= maxNpcVoices) {
                    if (quietestNpcIdx >= 0 && maxGain > quietestNpcPriority * 1.15f) {
                        assignVoice(voices[quietestNpcIdx], samples, leftGain, rightGain, clampedPitch, lpfAlpha, true, maxGain)
                        totalSubmittedVoices++
                        return@synchronized true
                    }
                    return@synchronized false
                }
            }

            // Pick first idle voice, or steal the quietest / oldest active voice if full
            var targetIdx = -1
            var lowestPriority = Float.MAX_VALUE
            var stealIdx = 0
            for (i in voices.indices) {
                val v = voices[i]
                if (!v.active) {
                    targetIdx = i
                    break
                }
                val p = v.priority * (1f - (v.position / v.samples.size.coerceAtLeast(1)).coerceIn(0f, 1f))
                if (p < lowestPriority) {
                    lowestPriority = p
                    stealIdx = i
                }
            }
            val slot = if (targetIdx >= 0) targetIdx else stealIdx
            assignVoice(voices[slot], samples, leftGain, rightGain, clampedPitch, lpfAlpha, isNpcVoice, maxGain)
            totalSubmittedVoices++
            true
        }

        if (accepted && enableHardwarePlayback) {
            ensureMixerThreadStarted()
        }
        return accepted
    }

    private fun assignVoice(
        v: MixerVoice,
        samples: ShortArray,
        leftGain: Float,
        rightGain: Float,
        pitchRate: Float,
        lpfAlpha: Float,
        isNpcVoice: Boolean,
        priority: Float
    ) {
        v.samples = samples
        v.position = 0f
        v.pitchRate = pitchRate
        v.leftGain = leftGain.coerceIn(0f, 1.25f)
        v.rightGain = rightGain.coerceIn(0f, 1.25f)
        v.lpfAlpha = lpfAlpha
        v.lpfState = 0f
        v.isNpcVoice = isNpcVoice
        v.priority = priority
        v.active = true
    }

    /**
     * Mixes [frameCount] stereo frames (`frameCount * 2` interleaved L/R 16-bit samples) into [outInterleaved].
     * Exposed internally so JVM regression tests can verify real-time stereo panning, pitch, and LPF output.
     */
    fun mixStereoBlock(outInterleaved: ShortArray, frameCount: Int): Boolean {
        val frames = frameCount.coerceAtMost(outInterleaved.size / 2)
        if (frames <= 0) return false
        var anyActive = false

        synchronized(lock) {
            for (f in 0 until frames) {
                var sumL = 0f
                var sumR = 0f
                for (i in voices.indices) {
                    val v = voices[i]
                    if (!v.active) continue
                    val src = v.samples
                    val idx0 = v.position.toInt()
                    if (idx0 >= src.size) {
                        v.active = false
                        continue
                    }
                    anyActive = true
                    val frac = v.position - idx0
                    val s0 = src[idx0].toFloat() * INV_SHORT_MAX
                    val s1 = if (idx0 + 1 < src.size) src[idx0 + 1].toFloat() * INV_SHORT_MAX else 0f
                    val interp = s0 + (s1 - s0) * frac

                    // Per-voice 1-pole low-pass filter (softens crouch steps & distant air-absorbed NPCs)
                    val filtered = v.lpfState + v.lpfAlpha * (interp - v.lpfState)
                    v.lpfState = filtered

                    sumL += filtered * v.leftGain
                    sumR += filtered * v.rightGain

                    v.position += v.pitchRate
                    if (v.position >= src.size) {
                        v.active = false
                    }
                }

                // Soft tanh output limiter avoids digital harsh clipping when multiple voices overlap
                val limL = if (sumL > 0.85f || sumL < -0.85f) tanh(sumL.toDouble()).toFloat() else sumL
                val limR = if (sumR > 0.85f || sumR < -0.85f) tanh(sumR.toDouble()).toFloat() else sumR
                outInterleaved[f * 2] = (limL.coerceIn(-0.99f, 0.99f) * 32767f).toInt().toShort()
                outInterleaved[f * 2 + 1] = (limR.coerceIn(-0.99f, 0.99f) * 32767f).toInt().toShort()
            }
        }
        return anyActive
    }

    private fun ensureMixerThreadStarted() {
        if (!enableHardwarePlayback || released.get() || running.get()) return
        synchronized(lock) {
            if (running.get() || released.get()) return
            running.set(true)
            val thread = Thread({ runMixerLoop() }, "InfinityFootstepMixer").apply {
                isDaemon = true
                priority = Thread.NORM_PRIORITY + 1
            }
            mixerThread = thread
            thread.start()
        }
    }

    private fun runMixerLoop() {
        var track: AudioTrack? = null
        try {
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            val fmt = AudioFormat.Builder()
                .setSampleRate(sampleRate)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                .build()
            val minBytes = AudioTrack.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_OUT_STEREO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(FRAMES_PER_BLOCK * 4 * 2)

            track = AudioTrack.Builder()
                .setAudioAttributes(attrs)
                .setAudioFormat(fmt)
                .setBufferSizeInBytes(minBytes)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
            track.play()

            val block = ShortArray(FRAMES_PER_BLOCK * 2)
            var idleBlocks = 0
            var trackPaused = false

            while (running.get() && !released.get()) {
                if (paused.get()) {
                    if (!trackPaused) {
                        runCatching {
                            track.pause()
                            track.flush()
                        }
                        trackPaused = true
                    }
                    try {
                        Thread.sleep(35L)
                    } catch (_: InterruptedException) {
                        break
                    }
                    continue
                }
                if (trackPaused) {
                    runCatching { track.play() }
                    trackPaused = false
                    idleBlocks = 0
                }
                val hadSound = mixStereoBlock(block, FRAMES_PER_BLOCK)
                if (hadSound) {
                    idleBlocks = 0
                    track.write(block, 0, block.size)
                } else {
                    if (idleBlocks < 8) {
                        // Write a brief silence tail to flush hardware buffers cleanly without pops
                        track.write(block, 0, block.size)
                        idleBlocks++
                    } else {
                        try {
                            Thread.sleep(16L)
                        } catch (_: InterruptedException) {
                            break
                        }
                    }
                }
            }
        } catch (_: Throwable) {
            // Safe degradation on headless or restricted audio environments
        } finally {
            runCatching {
                track?.pause()
                track?.flush()
                track?.stop()
                track?.release()
            }
            running.set(false)
        }
    }

    fun onPause() {
        paused.set(true)
        clearAllVoices()
    }

    fun onResume() {
        if (!released.get()) {
            paused.set(false)
        }
    }

    fun clearAllVoices() {
        synchronized(lock) {
            for (i in voices.indices) {
                voices[i].active = false
            }
        }
    }

    fun release() {
        released.set(true)
        paused.set(true)
        running.set(false)
        clearAllVoices()
        mixerThread?.interrupt()
        mixerThread = null
    }

    companion object {
        private const val FRAMES_PER_BLOCK = 512
        private const val INV_SHORT_MAX = 1f / 32767f
        private val EMPTY_PCM = ShortArray(0)

        fun computeLpfAlpha(cutoffHz: Float, sampleRate: Int): Float {
            if (cutoffHz >= sampleRate * 0.42f) return 1.0f
            val fc = cutoffHz.coerceIn(120f, sampleRate * 0.42f)
            return (1.0 - exp(-2.0 * PI * fc / sampleRate)).toFloat().coerceIn(0.05f, 1.0f)
        }
    }
}
