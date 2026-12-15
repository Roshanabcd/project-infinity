package com.example.game.audio

import java.util.EnumMap
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.tanh
import kotlin.random.Random

/**
 * Decoded 16-bit mono PCM audio clip loaded from standard offline RIFF/WAV assets.
 */
class OfflineAudioClip(
    val path: String,
    val sampleRate: Int,
    val samples: ShortArray,
    val fromBundledWav: Boolean
) {
    val durationSec: Float get() = if (sampleRate > 0) samples.size.toFloat() / sampleRate else 0f
}

/**
 * Lightweight, zero-dependency 16-bit PCM RIFF/WAV decoder & clip bank for offline character movement audio.
 * Loads all 33 bundled `.wav` assets from `assets/audio/footsteps/` when [assetBytesProvider] is provided,
 * and falls back cleanly to matched broadband physical synthesis ONLY in headless unit tests without assets.
 */
class OfflineWavBank(
    private val assetBytesProvider: ((String) -> ByteArray?)? = null
) {
    private val stepClips = EnumMap<FootstepSurface, List<OfflineAudioClip>>(FootstepSurface::class.java)
    private val landClips = EnumMap<FootstepSurface, List<OfflineAudioClip>>(FootstepSurface::class.java)
    private var jumpClips: List<OfflineAudioClip>? = null

    @Volatile
    var loadedWavCount: Int = 0
        private set

    @Volatile
    var fallbackSynthesizedCount: Int = 0
        private set

    val hasBundledWavAssets: Boolean
        get() {
            ensureLoaded()
            return loadedWavCount > 0
        }

    @Volatile
    private var loaded: Boolean = false

    fun ensureLoaded() {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            var wavHits = 0
            var fallbacks = 0

            for (surface in FootstepSurface.entries) {
                val profile = CharacterFootstepAudioSpec.surfaceProfile(surface)
                val steps = profile.footstepClips.mapIndexed { idx, path ->
                    loadOrFallback(path) {
                        synthesizeFallbackFootstep(surface, idx + 1, isLand = false)
                    }.also { if (it.fromBundledWav) wavHits++ else fallbacks++ }
                }
                val lands = profile.landClips.mapIndexed { idx, path ->
                    loadOrFallback(path) {
                        synthesizeFallbackFootstep(surface, idx + 1, isLand = true)
                    }.also { if (it.fromBundledWav) wavHits++ else fallbacks++ }
                }
                stepClips[surface] = steps
                landClips[surface] = lands
            }

            jumpClips = CharacterFootstepAudioSpec.jumpAndLand.jumpClips.mapIndexed { idx, path ->
                loadOrFallback(path) {
                    synthesizeFallbackJump(idx + 1)
                }.also { if (it.fromBundledWav) wavHits++ else fallbacks++ }
            }

            loadedWavCount = wavHits
            fallbackSynthesizedCount = fallbacks
            loaded = true
        }
    }

    fun getFootstepClips(surface: FootstepSurface): List<OfflineAudioClip> {
        ensureLoaded()
        return stepClips[surface] ?: stepClips.getValue(FootstepSurface.CONCRETE)
    }

    fun getLandClips(surface: FootstepSurface): List<OfflineAudioClip> {
        ensureLoaded()
        return landClips[surface] ?: landClips.getValue(FootstepSurface.CONCRETE)
    }

    fun getJumpClips(): List<OfflineAudioClip> {
        ensureLoaded()
        return jumpClips ?: emptyList()
    }

    private fun loadOrFallback(path: String, fallbackSynth: () -> ShortArray): OfflineAudioClip {
        val raw = assetBytesProvider?.invoke(path)
        if (raw != null) {
            val decoded = decodeWavPcm16(raw, path)
            if (decoded != null && decoded.samples.isNotEmpty()) {
                return decoded
            }
        }
        return OfflineAudioClip(
            path = path,
            sampleRate = CharacterFootstepAudioSpec.SAMPLE_RATE_HZ,
            samples = fallbackSynth(),
            fromBundledWav = false
        )
    }

    companion object {
        /**
         * Decodes standard little-endian uncompressed PCM (format tag 1) 16-bit mono/stereo RIFF/WAV bytes.
         * Downmixes stereo cleanly to mono if encountered so spatialization stays consistent.
         */
        fun decodeWavPcm16(bytes: ByteArray, path: String = ""): OfflineAudioClip? {
            if (bytes.size < 44) return null
            if (bytes[0] != 'R'.code.toByte() || bytes[1] != 'I'.code.toByte() ||
                bytes[2] != 'F'.code.toByte() || bytes[3] != 'F'.code.toByte()
            ) return null
            if (bytes[8] != 'W'.code.toByte() || bytes[9] != 'A'.code.toByte() ||
                bytes[10] != 'V'.code.toByte() || bytes[11] != 'E'.code.toByte()
            ) return null

            var offset = 12
            var audioFormat = 0
            var numChannels = 0
            var sampleRate = 0
            var bitsPerSample = 0
            var dataOffset = -1
            var dataSize = 0

            while (offset + 8 <= bytes.size) {
                val id0 = bytes[offset].toInt().toChar()
                val id1 = bytes[offset + 1].toInt().toChar()
                val id2 = bytes[offset + 2].toInt().toChar()
                val id3 = bytes[offset + 3].toInt().toChar()
                val chunkSize = readIntLE(bytes, offset + 4)
                val bodyStart = offset + 8
                if (chunkSize < 0 || bodyStart + chunkSize > bytes.size) break

                if (id0 == 'f' && id1 == 'm' && id2 == 't' && id3 == ' ' && chunkSize >= 16) {
                    audioFormat = readShortLE(bytes, bodyStart)
                    numChannels = readShortLE(bytes, bodyStart + 2)
                    sampleRate = readIntLE(bytes, bodyStart + 4)
                    bitsPerSample = readShortLE(bytes, bodyStart + 14)
                } else if (id0 == 'd' && id1 == 'a' && id2 == 't' && id3 == 'a') {
                    dataOffset = bodyStart
                    dataSize = chunkSize
                    break
                }
                // RIFF chunks are word-aligned (padded to even byte boundary)
                offset = bodyStart + chunkSize + (chunkSize and 1)
            }

            if (audioFormat != 1 || bitsPerSample != 16 || sampleRate <= 0 ||
                (numChannels != 1 && numChannels != 2) || dataOffset < 0 || dataSize < 2
            ) {
                return null
            }

            val bytesPerFrame = numChannels * 2
            val frameCount = dataSize / bytesPerFrame
            if (frameCount <= 0) return null

            val samples = ShortArray(frameCount)
            var p = dataOffset
            if (numChannels == 1) {
                for (i in 0 until frameCount) {
                    samples[i] = readSignedShortLE(bytes, p)
                    p += 2
                }
            } else {
                for (i in 0 until frameCount) {
                    val l = readSignedShortLE(bytes, p).toInt()
                    val r = readSignedShortLE(bytes, p + 2).toInt()
                    samples[i] = ((l + r) / 2).toShort()
                    p += 4
                }
            }
            return OfflineAudioClip(path = path, sampleRate = sampleRate, samples = samples, fromBundledWav = true)
        }

        private fun readShortLE(b: ByteArray, off: Int): Int =
            (b[off].toInt() and 0xFF) or ((b[off + 1].toInt() and 0xFF) shl 8)

        private fun readSignedShortLE(b: ByteArray, off: Int): Short =
            readShortLE(b, off).toShort()

        private fun readIntLE(b: ByteArray, off: Int): Int =
            (b[off].toInt() and 0xFF) or
                ((b[off + 1].toInt() and 0xFF) shl 8) or
                ((b[off + 2].toInt() and 0xFF) shl 16) or
                ((b[off + 3].toInt() and 0xFF) shl 24)

        /**
         * Broadband biquad physical-model fallback synthesizer (zero pure sine beeps) matching
         * `tools/generate_footstep_audio_assets.py` for headless tests run without Android AssetManager.
         */
        fun synthesizeFallbackFootstep(
            surface: FootstepSurface,
            variant: Int,
            isLand: Boolean
        ): ShortArray {
            val sr = CharacterFootstepAudioSpec.SAMPLE_RATE_HZ
            val rng = Random(surface.ordinal * 10100 + variant * 7919 + if (isLand) 500 else 0)
            val dur = when (surface) {
                FootstepSurface.ASPHALT -> if (isLand) 0.215f else 0.132f + variant * 0.006f
                FootstepSurface.CONCRETE -> if (isLand) 0.195f else 0.116f + variant * 0.005f
                FootstepSurface.GRASS -> if (isLand) 0.235f else 0.165f + variant * 0.008f
                FootstepSurface.SAND -> if (isLand) 0.255f else 0.192f + variant * 0.008f
                FootstepSurface.INDOOR_FLOOR -> if (isLand) 0.225f else 0.158f + variant * 0.007f
            }
            val n = (sr * dur).toInt().coerceAtLeast(256)
            val raw = FloatArray(n)
            val lpf = SimpleBiquad("lpf", when (surface) {
                FootstepSurface.ASPHALT -> 240f + variant * 18f
                FootstepSurface.CONCRETE -> 210f + variant * 20f
                FootstepSurface.GRASS -> 165f + variant * 12f
                FootstepSurface.SAND -> 145f + variant * 10f
                FootstepSurface.INDOOR_FLOOR -> 165f + variant * 14f
            }, 1.2f, sr)
            val bpf = SimpleBiquad("bpf", when (surface) {
                FootstepSurface.ASPHALT -> 1650f + variant * 120f
                FootstepSurface.CONCRETE -> 1350f + variant * 140f
                FootstepSurface.GRASS -> 2600f + variant * 220f
                FootstepSurface.SAND -> 3400f + variant * 260f
                FootstepSurface.INDOOR_FLOOR -> 1480f + variant * 130f
            }, if (surface == FootstepSurface.CONCRETE || surface == FootstepSurface.INDOOR_FLOOR) 2.1f else 1.1f, sr)

            val toeDelay = if (isLand) 0.019f else 0.024f + (variant % 3) * 0.003f
            for (i in 0 until n) {
                val t = i.toFloat() / sr
                val w = rng.nextFloat() * 2f - 1f
                val envBody = (1f - exp(-t * 320f)) * exp(-t * (if (isLand) 18f else 28f))
                val t2 = t - toeDelay
                val envToe = if (t2 > 0f) (1f - exp(-t2 * 260f)) * exp(-t2 * (if (isLand) 24f else 36f)) else 0f
                val grain = if (surface == FootstepSurface.SAND && rng.nextFloat() < 0.24f) w * 2.1f else w
                raw[i] = lpf.process(w) * (if (isLand) 1.8f else 1.2f) * envBody +
                    bpf.process(grain) * (0.95f * envBody + 0.85f * envToe)
            }
            return normalizePcm(raw, targetPeak = if (isLand) 0.86f else 0.78f, sr = sr)
        }

        fun synthesizeFallbackJump(variant: Int): ShortArray {
            val sr = CharacterFootstepAudioSpec.SAMPLE_RATE_HZ
            val rng = Random(60600 + variant * 3571)
            val dur = 0.148f + variant * 0.008f
            val n = (sr * dur).toInt()
            val raw = FloatArray(n)
            val pushLpf = SimpleBiquad("lpf", 210f + variant * 20f, 0.85f, sr)
            val clothBpf = SimpleBiquad("bpf", 980f + variant * 125f, 1.0f, sr)
            val airBpf = SimpleBiquad("bpf", 2250f + variant * 180f, 1.0f, sr)
            for (i in 0 until n) {
                val t = i.toFloat() / sr
                val w = rng.nextFloat() * 2f - 1f
                val envPush = (1f - exp(-t * 280f)) * exp(-t * 36f)
                val dtC = t - 0.044f
                val envCloth = exp(-(dtC * dtC) / 0.0014f)
                val dtA = t - 0.062f
                val envAir = exp(-(dtA * dtA) / 0.0019f)
                raw[i] = pushLpf.process(w) * 1.15f * envPush +
                    clothBpf.process(w) * 0.85f * envCloth +
                    airBpf.process(w) * 0.42f * envAir
            }
            return normalizePcm(raw, targetPeak = 0.76f, sr = sr)
        }

        private fun normalizePcm(raw: FloatArray, targetPeak: Float, sr: Int): ShortArray {
            val n = raw.size
            val out = ShortArray(n)
            var peak = 0f
            val fadeOut = (sr * 0.015f).toInt().coerceAtMost(n / 3)
            for (i in 0 until fadeOut) {
                val idx = n - 1 - i
                raw[idx] *= i.toFloat() / fadeOut.coerceAtLeast(1)
            }
            for (i in 0 until n) {
                val a = kotlin.math.abs(raw[i])
                if (a > peak) peak = a
            }
            if (peak < 1e-6f) return out
            val scale = targetPeak / peak
            for (i in 0 until n) {
                val v = tanh((raw[i] * scale * 1.08f).toDouble()).toFloat() / tanh(1.08).toFloat() * targetPeak
                out[i] = (v.coerceIn(-0.98f, 0.98f) * 32767f).toInt().toShort()
            }
            return out
        }
    }

    private class SimpleBiquad(mode: String, freq: Float, q: Float, sr: Int) {
        private val b0: Float
        private val b1: Float
        private val b2: Float
        private val a1: Float
        private val a2: Float
        private var x1 = 0f
        private var x2 = 0f
        private var y1 = 0f
        private var y2 = 0f

        init {
            val f = freq.coerceIn(20f, sr * 0.46f)
            val w0 = (2.0 * PI * f / sr)
            val cosW = cos(w0)
            val sinW = sin(w0)
            val alpha = sinW / (2.0 * q.coerceAtLeast(0.25f))
            val nb0: Double
            val nb1: Double
            val nb2: Double
            if (mode == "lpf") {
                nb0 = (1.0 - cosW) * 0.5
                nb1 = 1.0 - cosW
                nb2 = (1.0 - cosW) * 0.5
            } else {
                nb0 = alpha
                nb1 = 0.0
                nb2 = -alpha
            }
            val a0 = 1.0 + alpha
            b0 = (nb0 / a0).toFloat()
            b1 = (nb1 / a0).toFloat()
            b2 = (nb2 / a0).toFloat()
            a1 = ((-2.0 * cosW) / a0).toFloat()
            a2 = ((1.0 - alpha) / a0).toFloat()
        }

        fun process(x: Float): Float {
            val y = b0 * x + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2
            x2 = x1
            x1 = x
            y2 = y1
            y1 = y
            return y
        }
    }
}
