package com.example.game.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import com.example.game.settings.GameSettings
import com.example.game.world.AudioZone
import java.util.EnumMap
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

/**
 * Generates original, license-free 16-bit 22050 Hz PCM waveforms for Phase 1 & Phase 2.2 audio:
 * - Footstep taps (soft walk & firm sprint variants)
 * - Jump lift whoosh & Landing thud
 * - Crisp UI menu click / confirm chimes
 * - District-specific procedural ambience loops:
 *   1. DOWNTOWN: subtle city hum & urban canyon breeze
 *   2. RESIDENTIAL: quiet suburban breeze + soft intermittent birdsong chirps
 *   3. INDUSTRIAL: distant low machinery pulse & dockyard air
 *   4. COASTAL: rhythmic ocean wave surf swell & shoreline foam hiss
 *   5. FOREST: soft countryside pine wind & gentle nature chirps
 *   6. PARK FOUNTAIN: soft shimmering water cascade layer
 */
object SoundSynthesizer {
    const val SAMPLE_RATE = 22050

    fun createFootstep(heavy: Boolean): ShortArray {
        val durationSec = if (heavy) 0.11f else 0.085f
        val count = (SAMPLE_RATE * durationSec).toInt()
        val out = ShortArray(count)
        val rng = Random(if (heavy) 911 else 404)
        var lp = 0f
        for (i in 0 until count) {
            val t = i.toFloat() / SAMPLE_RATE
            val env = exp(-t * (if (heavy) 34f else 44f))
            val thumpFreq = if (heavy) 95f else 135f
            val thump = sin(2.0 * PI * thumpFreq * t).toFloat() * 0.55f
            val noise = (rng.nextFloat() * 2f - 1f)
            lp = lp * 0.72f + noise * 0.28f
            val sample = (thump + lp * 0.65f) * env * (if (heavy) 0.68f else 0.45f)
            out[i] = (sample.coerceIn(-1f, 1f) * 32767f).toInt().toShort()
        }
        return out
    }

    fun createJump(): ShortArray {
        val count = (SAMPLE_RATE * 0.16f).toInt()
        val out = ShortArray(count)
        var phase = 0.0
        for (i in 0 until count) {
            val t = i.toFloat() / SAMPLE_RATE
            val progress = i.toFloat() / count
            val freq = 180.0 + progress * 240.0
            phase += 2.0 * PI * freq / SAMPLE_RATE
            val env = sin(progress * PI).toFloat() * exp(-t * 5f)
            val sample = sin(phase).toFloat() * env * 0.42f
            out[i] = (sample.coerceIn(-1f, 1f) * 32767f).toInt().toShort()
        }
        return out
    }

    fun createLand(): ShortArray {
        val count = (SAMPLE_RATE * 0.18f).toInt()
        val out = ShortArray(count)
        val rng = Random(777)
        var lp = 0f
        for (i in 0 until count) {
            val t = i.toFloat() / SAMPLE_RATE
            val env = exp(-t * 22f)
            val bass = sin(2.0 * PI * 72.0 * t).toFloat() * 0.78f
            lp = lp * 0.80f + (rng.nextFloat() * 2f - 1f) * 0.20f
            val sample = (bass + lp * 0.50f) * env * 0.72f
            out[i] = (sample.coerceIn(-1f, 1f) * 32767f).toInt().toShort()
        }
        return out
    }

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
                    // Two gentle melodic bird chirps around t=1.1s and t=2.8s
                    val b1 = chirp(t, 1.10f, 2400f, 3100f)
                    val b2 = chirp(t, 1.24f, 2600f, 2200f)
                    val b3 = chirp(t, 2.85f, 2100f, 2850f)
                    breeze + (b1 + b2 + b3) * 0.12f
                }
                AudioZone.INDUSTRIAL -> {
                    // Distant low mechanical hum + rhythmic soft dockyard throb
                    val throb = 0.72f + 0.28f * sin(2.0 * PI * 1.5 * t).toFloat()
                    val mach = sin(2.0 * PI * 52.0 * t).toFloat() * 0.055f * throb +
                        sin(2.0 * PI * 104.0 * t).toFloat() * 0.024f
                    brown * 0.36f + mach
                }
                AudioZone.COASTAL -> {
                    // Rhythmic rolling ocean surf + frothy shoreline wash
                    val waveCycle = (0.5f - 0.5f * cos(2.0 * PI * t / durationSec).toFloat())
                    val surfLow = brown * (0.25f + 0.52f * waveCycle)
                    val surfFoam = pink * (0.04f + 0.18f * waveCycle * waveCycle)
                    surfLow + surfFoam
                }
                AudioZone.FOREST -> {
                    // Soft swaying pine wind through hillside trees + quiet nature chirp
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
 * Native offline AudioManager with Master, Music/Ambience, and SFX volume buses
 * plus smooth district-specific ambient audio zone transitions.
 */
class AudioManager(private val enableHardwarePlayback: Boolean = true) {
    private val footstepSoft: ShortArray by lazy { SoundSynthesizer.createFootstep(heavy = false) }
    private val footstepHeavy: ShortArray by lazy { SoundSynthesizer.createFootstep(heavy = true) }
    private val jumpClip: ShortArray by lazy { SoundSynthesizer.createJump() }
    private val landClip: ShortArray by lazy { SoundSynthesizer.createLand() }
    private val uiClickClip: ShortArray by lazy { SoundSynthesizer.createUiClick(confirm = false) }
    private val uiConfirmClip: ShortArray by lazy { SoundSynthesizer.createUiClick(confirm = true) }
    private val zoneLoops = EnumMap<AudioZone, ShortArray>(AudioZone::class.java)

    @Volatile
    var sfxGain: Float = 0.76f
        private set

    @Volatile
    var ambienceGain: Float = 0.55f
        private set

    @Volatile
    var activeAudioZone: AudioZone = AudioZone.DOWNTOWN
        private set

    private var ambienceTrack: AudioTrack? = null
    private var ambienceRunning = false
    private var lastFootstepTimeMs = 0L
    private var lastUiTimeMs = 0L
    private var fadeLevel: Float = 1.0f
    private var pendingZone: AudioZone? = null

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
        runCatching {
            if (ambienceRunning) {
                ambienceTrack?.pause()
                ambienceRunning = false
            }
        }
    }

    fun resumeAmbience() {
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

    fun playFootstep(heavy: Boolean) {
        val now = System.currentTimeMillis()
        if (now - lastFootstepTimeMs < 150L) return
        lastFootstepTimeMs = now
        playOneShot(if (heavy) footstepHeavy else footstepSoft, sfxGain * 0.72f)
    }

    fun playJump() = playOneShot(jumpClip, sfxGain * 0.80f)
    fun playLand() = playOneShot(landClip, sfxGain * 0.85f)

    fun playUiClick(confirm: Boolean = false) {
        val now = System.currentTimeMillis()
        if (now - lastUiTimeMs < 60L) return
        lastUiTimeMs = now
        playOneShot(if (confirm) uiConfirmClip else uiClickClip, sfxGain * 0.65f)
    }

    private fun playOneShot(samples: ShortArray, volume: Float) {
        if (!enableHardwarePlayback || volume <= 0.01f) return
        Thread {
            runCatching {
                val attrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_GAME)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                val format = AudioFormat.Builder()
                    .setSampleRate(SoundSynthesizer.SAMPLE_RATE)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
                val minBuf = AudioTrack.getMinBufferSize(
                    SoundSynthesizer.SAMPLE_RATE,
                    AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                ).coerceAtLeast(samples.size * 2)
                val track = AudioTrack.Builder()
                    .setAudioAttributes(attrs)
                    .setAudioFormat(format)
                    .setBufferSizeInBytes(minBuf)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()
                track.write(samples, 0, samples.size)
                track.setVolume(volume.coerceIn(0f, 1f))
                track.play()
                val waitMs = ((samples.size.toFloat() / SoundSynthesizer.SAMPLE_RATE) * 1000f).toLong() + 40L
                Thread.sleep(waitMs)
                track.stop()
                track.release()
            }
        }.apply {
            isDaemon = true
            start()
        }
    }

    fun release() {
        runCatching {
            ambienceTrack?.stop()
            ambienceTrack?.release()
        }
        ambienceTrack = null
        ambienceRunning = false
    }
}
