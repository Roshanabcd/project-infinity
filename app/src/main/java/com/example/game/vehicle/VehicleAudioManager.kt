package com.example.game.vehicle

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import com.example.game.settings.GameSettings
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin

/**
 * Pure-Kotlin offline procedural vehicle PCM synthesizer (22,050 Hz, 16-bit mono)
 * generating distinct engine loops per vehicle class and crisp one-shot driving SFX
 * without external audio assets or network requests.
 */
object VehicleSoundSynthesizer {
    const val SAMPLE_RATE = 22050

    fun synthesizeEngineLoop(profile: VehicleSoundProfile): ShortArray {
        val durationSec = 0.60
        val count = (SAMPLE_RATE * durationSec).toInt()
        val pcm = ShortArray(count)
        // Use exact integer cycles across durationSec so loop wraps seamlessly with zero clicks!
        val baseFreq = when (profile) {
            VehicleSoundProfile.SPORTS_V8 -> 70.0
            VehicleSoundProfile.LUXURY_V6 -> 55.0
            VehicleSoundProfile.COMPACT_I4 -> 65.0
            VehicleSoundProfile.HEAVY_DIESEL -> 40.0
            VehicleSoundProfile.MOTORCYCLE_TWIN -> 90.0
            VehicleSoundProfile.BICYCLE_CHAIN -> 120.0
        }
        val twoPi = 2.0 * PI
        for (i in 0 until count) {
            val t = i.toDouble() / SAMPLE_RATE
            val sample = when (profile) {
                VehicleSoundProfile.SPORTS_V8 -> {
                    0.46 * sin(twoPi * baseFreq * t) +
                        0.28 * sin(twoPi * baseFreq * 2.0 * t) +
                        0.16 * sin(twoPi * baseFreq * 3.0 * t) +
                        0.10 * sin(twoPi * baseFreq * 4.0 * t)
                }
                VehicleSoundProfile.LUXURY_V6 -> {
                    0.52 * sin(twoPi * baseFreq * t) +
                        0.26 * sin(twoPi * baseFreq * 1.5 * t) +
                        0.14 * sin(twoPi * baseFreq * 3.0 * t)
                }
                VehicleSoundProfile.COMPACT_I4 -> {
                    0.48 * sin(twoPi * baseFreq * t) +
                        0.32 * sin(twoPi * baseFreq * 2.0 * t) +
                        0.10 * sin(twoPi * baseFreq * 4.0 * t)
                }
                VehicleSoundProfile.HEAVY_DIESEL -> {
                    val pulse = 0.55 * sin(twoPi * baseFreq * t) +
                        0.30 * sin(twoPi * baseFreq * 2.0 * t) +
                        0.15 * sin(twoPi * baseFreq * 5.0 * t)
                    pulse * (0.85 + 0.15 * sin(twoPi * 15.0 * t))
                }
                VehicleSoundProfile.MOTORCYCLE_TWIN -> {
                    0.44 * sin(twoPi * baseFreq * t) +
                        0.34 * sin(twoPi * baseFreq * 2.0 * t) +
                        0.18 * sin(twoPi * baseFreq * 3.0 * t)
                }
                VehicleSoundProfile.BICYCLE_CHAIN -> {
                    // Subtle rhythmic freehub / chain whir
                    val tick = if ((i % 490) < 35) 0.42 else 0.0
                    tick * sin(twoPi * 680.0 * t) + 0.08 * sin(twoPi * baseFreq * t)
                }
            }
            pcm[i] = (sample.coerceIn(-1.0, 1.0) * 18500.0).toInt().toShort()
        }
        return pcm
    }

    fun synthesizeStartup(profile: VehicleSoundProfile): ShortArray {
        val count = (SAMPLE_RATE * 0.42).toInt()
        val pcm = ShortArray(count)
        val twoPi = 2.0 * PI
        for (i in 0 until count) {
            val t = i.toDouble() / SAMPLE_RATE
            val env = (1.0 - exp(-t * 28.0)) * exp(-t * 3.4)
            val crankFreq = if (profile == VehicleSoundProfile.HEAVY_DIESEL) 48.0 else 72.0
            val revSweep = crankFreq + t * 145.0
            val s = env * (0.55 * sin(twoPi * revSweep * t) + 0.35 * sin(twoPi * revSweep * 2.0 * t))
            pcm[i] = (s.coerceIn(-1.0, 1.0) * 22000.0).toInt().toShort()
        }
        return pcm
    }

    fun synthesizeShutdown(): ShortArray {
        val count = (SAMPLE_RATE * 0.28).toInt()
        val pcm = ShortArray(count)
        val twoPi = 2.0 * PI
        for (i in 0 until count) {
            val t = i.toDouble() / SAMPLE_RATE
            val env = exp(-t * 9.5)
            val freq = (95.0 - t * 220.0).coerceAtLeast(25.0)
            val s = env * (0.65 * sin(twoPi * freq * t) + 0.25 * sin(twoPi * freq * 2.0 * t))
            pcm[i] = (s.coerceIn(-1.0, 1.0) * 20000.0).toInt().toShort()
        }
        return pcm
    }

    fun synthesizeHorn(category: VehicleCategory): ShortArray {
        val isBike = category.driveType == VehicleDriveType.BICYCLE
        val duration = if (isBike) 0.28 else 0.34
        val count = (SAMPLE_RATE * duration).toInt()
        val pcm = ShortArray(count)
        val twoPi = 2.0 * PI
        for (i in 0 until count) {
            val t = i.toDouble() / SAMPLE_RATE
            val s = when (category.driveType) {
                VehicleDriveType.BICYCLE -> {
                    // Bright dual-tone metallic bicycle bell
                    val env = exp(-t * 8.5)
                    env * (0.6 * sin(twoPi * 1560.0 * t) + 0.4 * sin(twoPi * 2340.0 * t))
                }
                VehicleDriveType.MOTORCYCLE -> {
                    val env = (1.0 - exp(-t * 60.0)) * (1.0 - (t / duration).coerceIn(0.0, 1.0) * 0.15)
                    env * (0.55 * sin(twoPi * 520.0 * t) + 0.35 * sin(twoPi * 660.0 * t))
                }
                VehicleDriveType.FOUR_WHEEL -> {
                    val base = if (category == VehicleCategory.DELIVERY_VAN || category == VehicleCategory.PICKUP_TRUCK) 310.0 else 415.0
                    val env = (1.0 - exp(-t * 50.0)) * (if (t > duration - 0.04) (duration - t) / 0.04 else 1.0)
                    env * (0.50 * sin(twoPi * base * t) + 0.42 * sin(twoPi * base * 1.25 * t) + 0.12 * sin(twoPi * base * 2.0 * t))
                }
            }
            pcm[i] = (s.coerceIn(-1.0, 1.0) * 21000.0).toInt().toShort()
        }
        return pcm
    }

    fun synthesizeDoor(opening: Boolean): ShortArray {
        val count = (SAMPLE_RATE * 0.16).toInt()
        val pcm = ShortArray(count)
        val twoPi = 2.0 * PI
        for (i in 0 until count) {
            val t = i.toDouble() / SAMPLE_RATE
            val env = exp(-t * (if (opening) 24.0 else 32.0))
            val freq = if (opening) 240.0 + t * 180.0 else 145.0 - t * 240.0
            val s = env * (0.72 * sin(twoPi * freq.coerceAtLeast(50.0) * t) + 0.22 * sin(twoPi * 420.0 * t))
            pcm[i] = (s.coerceIn(-1.0, 1.0) * 19500.0).toInt().toShort()
        }
        return pcm
    }

    fun synthesizeGearShift(): ShortArray {
        val count = (SAMPLE_RATE * 0.09).toInt()
        val pcm = ShortArray(count)
        val twoPi = 2.0 * PI
        for (i in 0 until count) {
            val t = i.toDouble() / SAMPLE_RATE
            val env = exp(-t * 42.0)
            val s = env * (0.6 * sin(twoPi * 310.0 * t) + 0.35 * sin(twoPi * 620.0 * t))
            pcm[i] = (s.coerceIn(-1.0, 1.0) * 14000.0).toInt().toShort()
        }
        return pcm
    }

    fun synthesizeCollision(intensity: Float): ShortArray {
        val count = (SAMPLE_RATE * 0.24).toInt()
        val pcm = ShortArray(count)
        val twoPi = 2.0 * PI
        var seed = 1337
        val gain = intensity.coerceIn(0.25f, 1.0f)
        for (i in 0 until count) {
            val t = i.toDouble() / SAMPLE_RATE
            seed = seed * 1103515245 + 12345
            val noise = (((seed ushr 16) and 0x7FFF) / 16384.0) - 1.0
            val env = exp(-t * 16.0)
            val thud = sin(twoPi * (78.0 - t * 120.0).coerceAtLeast(30.0) * t)
            val s = env * (0.62 * thud + 0.38 * noise) * gain
            pcm[i] = (s.coerceIn(-1.0, 1.0) * 24500.0).toInt().toShort()
        }
        return pcm
    }

    fun synthesizeTireSkid(): ShortArray {
        val count = (SAMPLE_RATE * 0.20).toInt()
        val pcm = ShortArray(count)
        val twoPi = 2.0 * PI
        var seed = 9187
        for (i in 0 until count) {
            val t = i.toDouble() / SAMPLE_RATE
            seed = seed * 1103515245 + 12345
            val noise = (((seed ushr 16) and 0x7FFF) / 16384.0) - 1.0
            val env = sin(PI * (t / 0.20))
            val screech = 0.55 * sin(twoPi * 1180.0 * t) + 0.30 * sin(twoPi * 1540.0 * t) + 0.22 * noise
            pcm[i] = ((env * screech).coerceIn(-1.0, 1.0) * 12500.0).toInt().toShort()
        }
        return pcm
    }

    fun synthesizeTrafficPassby(heavy: Boolean): ShortArray {
        val count = (SAMPLE_RATE * 0.28).toInt()
        val pcm = ShortArray(count)
        val twoPi = 2.0 * PI
        var seed = if (heavy) 5153 else 7723
        val baseFreq = if (heavy) 58.0 else 96.0
        for (i in 0 until count) {
            val t = i.toDouble() / SAMPLE_RATE
            val u = t / 0.28
            // Smooth Doppler-like swell & pitch dip
            val env = sin(PI * u)
            val freq = baseFreq * (1.18 - 0.34 * u)
            seed = seed * 1103515245 + 12345
            val roadNoise = ((((seed ushr 16) and 0x7FFF) / 16384.0) - 1.0) * 0.28
            val hum = 0.55 * sin(twoPi * freq * t) + 0.24 * sin(twoPi * freq * 2.0 * t)
            pcm[i] = ((env * (hum + roadNoise)).coerceIn(-1.0, 1.0) * 11500.0).toInt().toShort()
        }
        return pcm
    }

    /**
     * Sputtering mechanical stall & steam-hiss cue played when a motorized engine fails from damage.
     */
    fun synthesizeEngineFail(): ShortArray {
        val count = (SAMPLE_RATE * 0.45).toInt()
        val pcm = ShortArray(count)
        val twoPi = 2.0 * PI
        var seed = 4241
        for (i in 0 until count) {
            val t = i.toDouble() / SAMPLE_RATE
            val stutter = 0.5 + 0.5 * sin(twoPi * 11.5 * t)
            val env = exp(-t * 4.8) * (0.35 + 0.65 * stutter)
            val freq = (88.0 - t * 140.0).coerceAtLeast(24.0)
            seed = seed * 1103515245 + 12345
            val hiss = ((((seed ushr 16) and 0x7FFF) / 16384.0) - 1.0) * 0.28 * exp(-t * 2.6)
            val cough = 0.60 * sin(twoPi * freq * t) + 0.24 * sin(twoPi * freq * 2.0 * t)
            pcm[i] = ((env * cough + hiss).coerceIn(-1.0, 1.0) * 22000.0).toInt().toShort()
        }
        return pcm
    }

    /**
     * Dry mechanical starter-crank click/cough played when trying to start or rev a disabled engine.
     */
    fun synthesizeStarterFail(): ShortArray {
        val count = (SAMPLE_RATE * 0.32).toInt()
        val pcm = ShortArray(count)
        val twoPi = 2.0 * PI
        var seed = 8803
        for (i in 0 until count) {
            val t = i.toDouble() / SAMPLE_RATE
            val crankPulse = if (((t * 9.5).toInt() % 2) == 0) 1.0 else 0.18
            val env = exp(-t * 6.5) * crankPulse
            seed = seed * 1103515245 + 12345
            val clack = ((((seed ushr 16) and 0x7FFF) / 16384.0) - 1.0) * 0.30
            val crank = 0.52 * sin(twoPi * 115.0 * t) + 0.28 * sin(twoPi * 260.0 * t) + clack
            pcm[i] = ((env * crank).coerceIn(-1.0, 1.0) * 19500.0).toInt().toShort()
        }
        return pcm
    }
}

/**
 * Pooled offline Android vehicle audio controller.
 * - Uses ONE looping STATIC AudioTrack for active engine/bicycle loop with live RPM pitch scaling
 * - Uses ONE single-threaded SFX executor with pre-synthesized PCM caches (zero unbounded threads!)
 * - Supports `enableHardwarePlayback = false` for deterministic headless JVM testing.
 */
class VehicleAudioManager(
    private val enableHardwarePlayback: Boolean = true
) {
    private val engineLoops = HashMap<VehicleSoundProfile, ShortArray>()
    private val startupClips = HashMap<VehicleSoundProfile, ShortArray>()
    private val hornClips = HashMap<VehicleCategory, ShortArray>()
    private var shutdownClip: ShortArray? = null
    private var engineFailClip: ShortArray? = null
    private var starterFailClip: ShortArray? = null
    private var doorOpenClip: ShortArray? = null
    private var doorCloseClip: ShortArray? = null
    private var gearShiftClip: ShortArray? = null
    private var skidClip: ShortArray? = null
    private var trafficPassbyLightClip: ShortArray? = null
    private var trafficPassbyHeavyClip: ShortArray? = null
    // Phase 3.3.4-R7: 3-tier cached collision waveforms (light/medium/heavy) to avoid per-impact synthesis
    private val collisionClips: Array<ShortArray?> = arrayOfNulls(3)

    private var engineTrack: AudioTrack? = null
    private var activeProfile: VehicleSoundProfile? = null
    private var sfxExecutor: ExecutorService? = null
    private val sfxBusy = AtomicBoolean(false)

    private var lastSkidTimeMs = 0L
    private var lastCollisionTimeMs = 0L
    private var lastHornTimeMs = 0L
    private var lastStarterFailTimeMs = 0L
    private var lastTrafficAudioTimeMs = 0L
    private var lastVolume = 0.7f
    private var muted = false

    @Volatile var lastTriggeredEvent: String = ""
        private set
    @Volatile var isEngineLoopPlaying: Boolean = false
        private set

    init {
        if (enableHardwarePlayback) {
            sfxExecutor = Executors.newSingleThreadExecutor { r ->
                Thread(r, "InfinityVehicleSfx").apply { isDaemon = true }
            }
        }
    }

    fun applySettings(settings: GameSettings) {
        lastVolume = settings.effectiveSfxGain
        muted = lastVolume <= 0.01f
        if (muted) {
            stopEngineLoop()
        }
    }

    fun startEngineLoop(profile: VehicleSoundProfile) {
        if (muted || lastVolume <= 0.01f) {
            stopEngineLoop()
            return
        }
        lastTriggeredEvent = "engine_start_${profile.name}"
        if (!enableHardwarePlayback) {
            activeProfile = profile
            isEngineLoopPlaying = true
            return
        }
        if (activeProfile == profile && engineTrack != null && isEngineLoopPlaying) return
        stopEngineLoop()
        val pcm = engineLoops.getOrPut(profile) { VehicleSoundSynthesizer.synthesizeEngineLoop(profile) }
        try {
            val track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_GAME)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(VehicleSoundSynthesizer.SAMPLE_RATE)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setTransferMode(AudioTrack.MODE_STATIC)
                .setBufferSizeInBytes(pcm.size * 2)
                .build()
            track.write(pcm, 0, pcm.size)
            track.setLoopPoints(0, pcm.size, -1)
            track.setVolume((lastVolume * 0.24f).coerceIn(0f, 1f))
            track.play()
            engineTrack = track
            activeProfile = profile
            isEngineLoopPlaying = true
        } catch (_: Throwable) {
            isEngineLoopPlaying = false
        }
    }

    fun updateEngineLoop(vehicle: VehicleInstance?) {
        if (vehicle == null) {
            if (isEngineLoopPlaying) stopEngineLoop()
            return
        }
        if (vehicle.category.hasEngine) {
            val shouldPlay = vehicle.engineState == VehicleEngineState.RUNNING &&
                vehicle.engineRunning &&
                !vehicle.isEngineDisabled
            if (!shouldPlay) {
                if (isEngineLoopPlaying) stopEngineLoop()
                return
            }
        }
        if (muted || lastVolume <= 0.01f) {
            if (isEngineLoopPlaying) stopEngineLoop()
            return
        }
        if (activeProfile != vehicle.category.soundProfile || !isEngineLoopPlaying) {
            startEngineLoop(vehicle.category.soundProfile)
        }
        val track = engineTrack ?: return
        try {
            val baseRate = VehicleSoundSynthesizer.SAMPLE_RATE
            val pitchFactor = if (vehicle.category.hasEngine) {
                val profile = VehicleHealthRecoverySpec.profileFor(vehicle.category)
                val rpmRange = (profile.redlineRpm - profile.idleRpm).coerceAtLeast(1500f)
                val basePitch = 0.76f + ((vehicle.engineRpm - profile.idleRpm) / rpmRange).coerceIn(0f, 1.25f) * 1.15f
                if (vehicle.damageTier == VehicleDamageTier.SEVERE) {
                    val sputter = (sin(System.currentTimeMillis() * 0.025).toFloat() * 0.045f)
                    basePitch * (0.94f + sputter)
                } else {
                    basePitch
                }
            } else {
                // Bicycle chain speed modulation
                (0.70f + (abs(vehicle.forwardSpeedMps) / 10f).coerceIn(0f, 1.2f))
            }
            val targetRate = (baseRate * pitchFactor).toInt().coerceIn(baseRate / 2, baseRate * 2)
            track.playbackRate = targetRate

            val gain = if (vehicle.category.hasEngine) {
                lastVolume * (0.20f + vehicle.throttleInput * 0.26f)
            } else {
                lastVolume * (if (abs(vehicle.forwardSpeedMps) > 0.4f) 0.18f else 0.0f)
            }
            track.setVolume(gain.coerceIn(0f, 1f))
        } catch (_: Throwable) {
            // Keep audio non-fatal on all devices
        }
    }

    fun stopEngineLoop() {
        isEngineLoopPlaying = false
        activeProfile = null
        val track = engineTrack
        engineTrack = null
        if (track != null) {
            try {
                track.pause()
                track.flush()
                track.stop()
                track.release()
            } catch (_: Throwable) {
            }
        }
    }

    fun playStartup(profile: VehicleSoundProfile) {
        lastTriggeredEvent = "startup_${profile.name}"
        val pcm = startupClips.getOrPut(profile) { VehicleSoundSynthesizer.synthesizeStartup(profile) }
        playOneShot(pcm, 0.58f)
    }

    fun playShutdown() {
        lastTriggeredEvent = "shutdown"
        val pcm = shutdownClip ?: VehicleSoundSynthesizer.synthesizeShutdown().also { shutdownClip = it }
        playOneShot(pcm, 0.46f)
    }

    fun playEngineFail() {
        stopEngineLoop()
        lastTriggeredEvent = "engine_fail"
        val pcm = engineFailClip ?: VehicleSoundSynthesizer.synthesizeEngineFail().also { engineFailClip = it }
        playOneShot(pcm, 0.62f)
    }

    fun playStarterFail() {
        val now = System.currentTimeMillis()
        if (enableHardwarePlayback && now - lastStarterFailTimeMs < 600L) return
        lastStarterFailTimeMs = now
        lastTriggeredEvent = "starter_fail"
        val pcm = starterFailClip ?: VehicleSoundSynthesizer.synthesizeStarterFail().also { starterFailClip = it }
        playOneShot(pcm, 0.52f)
    }

    fun playHorn(category: VehicleCategory) {
        val now = System.currentTimeMillis()
        if (now - lastHornTimeMs < 320L) return
        lastHornTimeMs = now
        lastTriggeredEvent = "horn_${category.id}"
        val pcm = hornClips.getOrPut(category) { VehicleSoundSynthesizer.synthesizeHorn(category) }
        playOneShot(pcm, 0.65f)
    }

    fun playDoor(opening: Boolean) {
        lastTriggeredEvent = if (opening) "door_open" else "door_close"
        val pcm = if (opening) {
            doorOpenClip ?: VehicleSoundSynthesizer.synthesizeDoor(true).also { doorOpenClip = it }
        } else {
            doorCloseClip ?: VehicleSoundSynthesizer.synthesizeDoor(false).also { doorCloseClip = it }
        }
        playOneShot(pcm, 0.52f)
    }

    fun playGearShift() {
        lastTriggeredEvent = "gear_shift"
        val pcm = gearShiftClip ?: VehicleSoundSynthesizer.synthesizeGearShift().also { gearShiftClip = it }
        playOneShot(pcm, 0.28f)
    }

    fun playCollision(impactSpeedMps: Float) {
        val now = System.currentTimeMillis()
        if (now - lastCollisionTimeMs < 180L) return
        lastCollisionTimeMs = now
        lastTriggeredEvent = "collision"
        val intensity = (impactSpeedMps / 16f).coerceIn(0.25f, 1.0f)
        playOneShot(cachedCollisionClip(intensity), 0.72f * intensity)
    }

    internal fun cachedCollisionClip(intensity: Float): ShortArray {
        val tier = when {
            intensity < 0.48f -> 0
            intensity < 0.78f -> 1
            else -> 2
        }
        val tierIntensity = when (tier) {
            0 -> 0.35f
            1 -> 0.65f
            else -> 0.95f
        }
        return collisionClips[tier] ?: VehicleSoundSynthesizer.synthesizeCollision(tierIntensity).also {
            collisionClips[tier] = it
        }
    }

    fun playTireSkidIfDue() {
        val now = System.currentTimeMillis()
        if (now - lastSkidTimeMs < 240L) return
        lastSkidTimeMs = now
        lastTriggeredEvent = "tire_skid"
        val pcm = skidClip ?: VehicleSoundSynthesizer.synthesizeTireSkid().also { skidClip = it }
        playOneShot(pcm, 0.34f)
    }

    /**
     * Distance-attenuated autonomous traffic horn (capped cooldown to prevent overlapping noise spam).
     */
    fun playTrafficHorn(category: VehicleCategory, distanceMeters: Float, enabled: Boolean) {
        if (!enabled || distanceMeters > 45f) return
        val now = System.currentTimeMillis()
        if (now - lastTrafficAudioTimeMs < 650L) return
        lastTrafficAudioTimeMs = now
        lastTriggeredEvent = "traffic_horn_${category.id}"
        val atten = (1f - (distanceMeters / 45f)).coerceIn(0.08f, 1f)
        val pcm = hornClips.getOrPut(category) { VehicleSoundSynthesizer.synthesizeHorn(category) }
        playOneShot(pcm, 0.38f * atten * atten)
    }

    /**
     * Soft distance-attenuated passing autonomous vehicle whoosh/engine hum (prioritizes closest moving cars).
     */
    fun playTrafficPassby(category: VehicleCategory, distanceMeters: Float, speedKmh: Float, enabled: Boolean) {
        if (!enabled || distanceMeters > 34f || speedKmh < 18f) return
        val now = System.currentTimeMillis()
        if (now - lastTrafficAudioTimeMs < 1350L) return
        lastTrafficAudioTimeMs = now
        lastTriggeredEvent = "traffic_passby_${category.id}"
        val heavy = category == VehicleCategory.DELIVERY_VAN || category == VehicleCategory.PICKUP_TRUCK || category == VehicleCategory.SUV
        val atten = (1f - (distanceMeters / 34f)).coerceIn(0.08f, 1f) * (speedKmh / 65f).coerceIn(0.35f, 1.0f)
        val pcm = if (heavy) {
            trafficPassbyHeavyClip ?: VehicleSoundSynthesizer.synthesizeTrafficPassby(true).also { trafficPassbyHeavyClip = it }
        } else {
            trafficPassbyLightClip ?: VehicleSoundSynthesizer.synthesizeTrafficPassby(false).also { trafficPassbyLightClip = it }
        }
        playOneShot(pcm, 0.24f * atten)
    }

    fun playTrafficCollision(impactSpeedMps: Float, distanceMeters: Float, enabled: Boolean) {
        if (!enabled || distanceMeters > 50f) return
        val now = System.currentTimeMillis()
        if (now - lastCollisionTimeMs < 260L) return
        lastCollisionTimeMs = now
        lastTriggeredEvent = "traffic_collision"
        val atten = (1f - (distanceMeters / 50f)).coerceIn(0.1f, 1f)
        val intensity = (impactSpeedMps / 16f).coerceIn(0.25f, 1.0f)
        playOneShot(cachedCollisionClip(intensity), 0.50f * intensity * atten)
    }

    private fun playOneShot(pcm: ShortArray, gainScale: Float) {
        if (!enableHardwarePlayback || muted || lastVolume <= 0.01f) return
        val exec = sfxExecutor ?: return
        if (exec.isShutdown) return
        if (!sfxBusy.compareAndSet(false, true)) return
        val gain = (lastVolume * gainScale).coerceIn(0f, 1f)
        try {
            exec.execute {
                var track: AudioTrack? = null
                try {
                    track = AudioTrack.Builder()
                        .setAudioAttributes(
                            AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_GAME)
                                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                                .build()
                        )
                        .setAudioFormat(
                            AudioFormat.Builder()
                                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                                .setSampleRate(VehicleSoundSynthesizer.SAMPLE_RATE)
                                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                                .build()
                        )
                        .setTransferMode(AudioTrack.MODE_STATIC)
                        .setBufferSizeInBytes(pcm.size * 2)
                        .build()
                    track.write(pcm, 0, pcm.size)
                    track.setVolume(gain)
                    track.play()
                    val ms = ((pcm.size.toLong() * 1000L) / VehicleSoundSynthesizer.SAMPLE_RATE).coerceAtLeast(40L)
                    Thread.sleep(ms + 15L)
                } catch (_: Throwable) {
                } finally {
                    try {
                        track?.stop()
                        track?.release()
                    } catch (_: Throwable) {
                    }
                    sfxBusy.set(false)
                }
            }
        } catch (_: Throwable) {
            sfxBusy.set(false)
        }
    }

    fun pause() {
        stopEngineLoop()
    }

    fun release() {
        stopEngineLoop()
        sfxExecutor?.shutdownNow()
        sfxExecutor = null
        sfxBusy.set(false)
    }
}
