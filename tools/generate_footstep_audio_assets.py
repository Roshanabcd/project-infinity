#!/usr/bin/env python3
"""
Project Infinity: Open World — Phase 3.3.4-R6 Offline Footstep & Movement Audio Generator.

Synthesizes 100% original, CC0 / project-owned 16-bit 22,050 Hz mono PCM WAV assets using
physically-motivated two-phase (heel-strike + toe-roll/friction) acoustic modeling with
cascaded biquad modal filters, granular surface debris envelopes, and early floor reflections.
Zero external audio files or third-party proprietary samples are used; output WAVs are standard
RIFF PCM files directly reusable by Android (InfinityEngine), Linux (Godot 4), and Windows (Godot 4).
"""

import hashlib
import json
import math
import os
import random
import struct
import wave

SAMPLE_RATE = 22050
OUT_DIR = os.path.join("app", "src", "main", "assets", "audio", "footsteps")
MANIFEST_PATH = os.path.join(OUT_DIR, "manifest.json")


class Biquad:
    """Standard Audio EQ Cookbook biquad filter (LPF / HPF / BPF)."""

    def __init__(self, mode: str, freq: float, q: float, sample_rate: int = SAMPLE_RATE):
        freq = max(20.0, min(freq, sample_rate * 0.46))
        q = max(0.25, q)
        w0 = 2.0 * math.pi * freq / sample_rate
        cos_w0 = math.cos(w0)
        sin_w0 = math.sin(w0)
        alpha = sin_w0 / (2.0 * q)

        if mode == "lpf":
            b0 = (1.0 - cos_w0) * 0.5
            b1 = 1.0 - cos_w0
            b2 = (1.0 - cos_w0) * 0.5
            a0 = 1.0 + alpha
            a1 = -2.0 * cos_w0
            a2 = 1.0 - alpha
        elif mode == "hpf":
            b0 = (1.0 + cos_w0) * 0.5
            b1 = -(1.0 + cos_w0)
            b2 = (1.0 + cos_w0) * 0.5
            a0 = 1.0 + alpha
            a1 = -2.0 * cos_w0
            a2 = 1.0 - alpha
        elif mode == "bpf":
            b0 = alpha
            b1 = 0.0
            b2 = -alpha
            a0 = 1.0 + alpha
            a1 = -2.0 * cos_w0
            a2 = 1.0 - alpha
        else:
            raise ValueError(f"Unknown filter mode: {mode}")

        self.b0 = b0 / a0
        self.b1 = b1 / a0
        self.b2 = b2 / a0
        self.a1 = a1 / a0
        self.a2 = a2 / a0
        self.x1 = self.x2 = self.y1 = self.y2 = 0.0

    def process(self, x: float) -> float:
        y = (
            self.b0 * x
            + self.b1 * self.x1
            + self.b2 * self.x2
            - self.a1 * self.y1
            - self.a2 * self.y2
        )
        self.x2 = self.x1
        self.x1 = x
        self.y2 = self.y1
        self.y1 = y
        return y


def _white(rng: random.Random) -> float:
    return rng.uniform(-1.0, 1.0)


def _apply_fade_and_normalize(samples, target_peak: float = 0.86, fade_out_ms: float = 12.0):
    n = len(samples)
    if n == 0:
        return []
    # Remove DC offset
    mean = sum(samples) / n
    samples = [s - mean for s in samples]

    # Smooth 2ms fade-in and tail fade-out to prevent clicks
    fade_in = min(int(SAMPLE_RATE * 0.002), n // 6)
    fade_out = min(int(SAMPLE_RATE * (fade_out_ms / 1000.0)), n // 3)
    for i in range(fade_in):
        samples[i] *= i / max(1, fade_in)
    for i in range(fade_out):
        idx = n - 1 - i
        samples[idx] *= i / max(1, fade_out)

    # Gentle soft saturation then exact peak scaling
    peak = max(abs(s) for s in samples)
    if peak < 1e-6:
        return [0] * n
    scale = target_peak / peak
    out = []
    for s in samples:
        v = math.tanh(s * scale * 1.08) / math.tanh(1.08) * target_peak
        out.append(max(-32760, min(32760, int(round(v * 32767.0)))))
    return out


def synthesize_asphalt_step(variant: int, is_land: bool = False):
    """Crisp rubber-sole heel impact + fine mineral aggregate micro-grit + short tarmac decay."""
    rng = random.Random(10100 + variant * 7919 + (500 if is_land else 0))
    dur = 0.215 if is_land else (0.132 + variant * 0.006)
    n = int(SAMPLE_RATE * dur)
    buf = [0.0] * n

    body_lpf = Biquad("lpf", 240.0 + variant * 18.0, 0.9)
    heel_bpf = Biquad("bpf", 760.0 + variant * 75.0, 1.35)
    grit_bpf = Biquad("bpf", 3200.0 + variant * 260.0, 1.15)
    scuff_bpf = Biquad("bpf", 1650.0 + variant * 110.0, 1.0)

    toe_delay = 0.020 if is_land else (0.024 + (variant % 3) * 0.004)
    grit_prob = 0.065 if is_land else 0.036

    for i in range(n):
        t = i / SAMPLE_RATE
        w = _white(rng)
        # Heel impact transient (broadband damped impulse, NOT a pure sine wave)
        env_heel = (1.0 - math.exp(-t * 480.0)) * math.exp(-t * (26.0 if is_land else 42.0))
        env_body = (1.0 - math.exp(-t * 320.0)) * math.exp(-t * (19.0 if is_land else 31.0))

        # Second contact (toe roll or second foot on landing)
        t2 = t - toe_delay
        env_toe = 0.0
        if t2 > 0.0:
            env_toe = (1.0 - math.exp(-t2 * 260.0)) * math.exp(-t2 * (24.0 if is_land else 36.0))

        # Sparse micro-aggregate grit impulses on tarmac surface
        grain = _white(rng) * (2.6 if rng.random() < grit_prob else 0.18)

        body = body_lpf.process(w) * (1.85 if is_land else 1.25) * env_body
        heel = heel_bpf.process(w) * (0.95 if is_land else 0.78) * env_heel
        scuff = scuff_bpf.process(w) * 0.55 * env_toe
        grit = grit_bpf.process(grain) * (0.62 if is_land else 0.48) * (env_heel * 0.6 + env_toe * 0.9)

        buf[i] = body + heel + scuff + grit

    return _apply_fade_and_normalize(buf, target_peak=0.88 if is_land else 0.80)


def synthesize_concrete_step(variant: int, is_land: bool = False):
    """Hard, crisp stone/sidewalk clack with tight resonant slap & minimal loose grit."""
    rng = random.Random(20200 + variant * 6311 + (500 if is_land else 0))
    dur = 0.195 if is_land else (0.116 + variant * 0.005)
    n = int(SAMPLE_RATE * dur)
    buf = [0.0] * n

    body_bpf = Biquad("bpf", 195.0 + variant * 22.0, 1.45)
    clack_bpf = Biquad("bpf", 1280.0 + variant * 130.0, 2.15)
    snap_hpf = Biquad("hpf", 2400.0 + variant * 180.0, 0.85)
    toe_bpf = Biquad("bpf", 980.0 + variant * 90.0, 1.8)

    toe_delay = 0.017 if is_land else (0.021 + (variant % 3) * 0.0035)

    for i in range(n):
        t = i / SAMPLE_RATE
        w = _white(rng)
        # Sharp high-stiffness stone contact
        env_clack = (1.0 - math.exp(-t * 900.0)) * math.exp(-t * (48.0 if is_land else 68.0))
        env_body = (1.0 - math.exp(-t * 520.0)) * math.exp(-t * (25.0 if is_land else 42.0))
        env_snap = math.exp(-t * (95.0 if is_land else 125.0))

        t2 = t - toe_delay
        env_toe = 0.0
        if t2 > 0.0:
            env_toe = (1.0 - math.exp(-t2 * 640.0)) * math.exp(-t2 * (34.0 if is_land else 54.0))

        body = body_bpf.process(w) * (1.75 if is_land else 1.10) * env_body
        clack = clack_bpf.process(w) * (1.25 if is_land else 1.15) * env_clack
        snap = snap_hpf.process(w) * 0.58 * env_snap
        toe = toe_bpf.process(w) * (0.95 if is_land else 0.72) * env_toe

        buf[i] = body + clack + snap + toe

    return _apply_fade_and_normalize(buf, target_peak=0.88 if is_land else 0.82)


def synthesize_grass_step(variant: int, is_land: bool = False):
    """Soft earth compression thud + lush rustling blade swish with zero harsh click."""
    rng = random.Random(30300 + variant * 5209 + (500 if is_land else 0))
    dur = 0.235 if is_land else (0.165 + variant * 0.008)
    n = int(SAMPLE_RATE * dur)
    buf = [0.0] * n

    earth_lpf = Biquad("lpf", 165.0 + variant * 12.0, 0.75)
    swish_lo = Biquad("bpf", 2100.0 + variant * 190.0, 0.9)
    swish_hi = Biquad("bpf", 4700.0 + variant * 310.0, 1.05)

    swish_peak_t = 0.032 if is_land else (0.040 + variant * 0.004)
    mod_freq = 44.0 + variant * 9.0

    for i in range(n):
        t = i / SAMPLE_RATE
        w = _white(rng)
        # Soft soil thump (gentle rise, warm low-end)
        env_earth = (1.0 - math.exp(-t * 140.0)) * math.exp(-t * (16.0 if is_land else 24.0))

        # Swelling blade rustle envelope peaking as foot bends grass blades
        dt_s = t - swish_peak_t
        env_swish = math.exp(-(dt_s * dt_s) / (0.0022 if is_land else 0.0016))
        # Natural organic rustle micro-modulation (blade clusters bending)
        rustle_mod = 0.70 + 0.30 * math.sin(2.0 * math.pi * mod_freq * t + variant * 1.3)

        earth = earth_lpf.process(w) * (2.15 if is_land else 1.45) * env_earth
        s_lo = swish_lo.process(w) * (0.90 if is_land else 0.82) * env_swish * rustle_mod
        s_hi = swish_hi.process(w) * (0.68 if is_land else 0.62) * env_swish * rustle_mod

        buf[i] = earth + s_lo + s_hi

    return _apply_fade_and_normalize(buf, target_peak=0.84 if is_land else 0.74, fade_out_ms=18.0)


def synthesize_sand_step(variant: int, is_land: bool = False):
    """Deep soft sink + two-stage dry granular sand crunch & loose grain scatter tail."""
    rng = random.Random(40400 + variant * 4817 + (500 if is_land else 0))
    dur = 0.255 if is_land else (0.192 + variant * 0.008)
    n = int(SAMPLE_RATE * dur)
    buf = [0.0] * n

    sink_lpf = Biquad("lpf", 145.0 + variant * 10.0, 0.7)
    crunch_mid = Biquad("bpf", 2650.0 + variant * 210.0, 0.95)
    crunch_hi = Biquad("bpf", 5400.0 + variant * 290.0, 1.1)

    t_sink = 0.024
    t_shift = 0.072 + variant * 0.005

    for i in range(n):
        t = i / SAMPLE_RATE
        w = _white(rng)
        # Granular sand displacement texture (dense micro-pulses)
        grain_burst = _white(rng) * (2.2 if rng.random() < 0.24 else 0.42)

        env_sink = (1.0 - math.exp(-t * 115.0)) * math.exp(-t * (14.5 if is_land else 20.0))
        env_c1 = math.exp(-((t - t_sink) ** 2) / (0.0012 if is_land else 0.00085))
        env_c2 = math.exp(-((t - t_shift) ** 2) / (0.0026 if is_land else 0.0019))
        env_scatter = (1.0 - math.exp(-t * 45.0)) * math.exp(-t * (12.0 if is_land else 15.5))

        sink = sink_lpf.process(w) * (1.85 if is_land else 1.15) * env_sink
        c_mid = crunch_mid.process(grain_burst) * (0.95 * env_c1 + 0.85 * env_c2 + 0.30 * env_scatter)
        c_hi = crunch_hi.process(grain_burst) * (0.72 * env_c1 + 0.80 * env_c2 + 0.35 * env_scatter)

        buf[i] = sink + c_mid + c_hi

    return _apply_fade_and_normalize(buf, target_peak=0.86 if is_land else 0.78, fade_out_ms=22.0)


def synthesize_indoor_floor_step(variant: int, is_land: bool = False):
    """Warm hollow wooden/tiled floorboard resonance + crisp sole tap + short room reflections."""
    rng = random.Random(50500 + variant * 3929 + (500 if is_land else 0))
    dur = 0.225 if is_land else (0.158 + variant * 0.007)
    n = int(SAMPLE_RATE * dur)
    dry = [0.0] * n

    # Hollow floorboard modal body (three coupled bandpass modes, excited by broadband impulse)
    mode1 = Biquad("bpf", 148.0 + variant * 11.0, 3.6)
    mode2 = Biquad("bpf", 265.0 + variant * 19.0, 3.2)
    mode3 = Biquad("bpf", 435.0 + variant * 28.0, 2.8)
    tap_bpf = Biquad("bpf", 1520.0 + variant * 145.0, 1.9)

    toe_delay = 0.019 if is_land else (0.025 + (variant % 3) * 0.003)

    for i in range(n):
        t = i / SAMPLE_RATE
        w = _white(rng)
        env_impact = (1.0 - math.exp(-t * 780.0)) * math.exp(-t * (38.0 if is_land else 54.0))
        env_res = (1.0 - math.exp(-t * 420.0)) * math.exp(-t * (20.0 if is_land else 28.0))

        t2 = t - toe_delay
        env_toe = 0.0
        if t2 > 0.0:
            env_toe = (1.0 - math.exp(-t2 * 580.0)) * math.exp(-t2 * (30.0 if is_land else 44.0))

        excite = w * (env_res + 0.55 * env_toe)
        m1 = mode1.process(excite) * (1.70 if is_land else 1.25)
        m2 = mode2.process(excite) * (1.05 if is_land else 0.85)
        m3 = mode3.process(excite) * 0.55
        tap = tap_bpf.process(w) * (1.05 * env_impact + 0.65 * env_toe)
        dry[i] = m1 + m2 + m3 + tap

    # Subtle short indoor early reflections (+14 ms and +29 ms, damped & low-passed)
    ref_lpf = Biquad("lpf", 2100.0, 0.75)
    d1 = int(SAMPLE_RATE * 0.014)
    d2 = int(SAMPLE_RATE * 0.029)
    buf = [0.0] * n
    for i in range(n):
        r = 0.0
        if i >= d1:
            r += dry[i - d1] * 0.24
        if i >= d2:
            r += dry[i - d2] * 0.13
        buf[i] = dry[i] + ref_lpf.process(r)

    return _apply_fade_and_normalize(buf, target_peak=0.88 if is_land else 0.80, fade_out_ms=16.0)


def synthesize_jump_takeoff(variant: int):
    """Realistic shoe push-off weight shift + quick fabric/air brush (ZERO arcade sine-sweep!)."""
    rng = random.Random(60600 + variant * 3571)
    dur = 0.148 + variant * 0.008
    n = int(SAMPLE_RATE * dur)
    buf = [0.0] * n

    push_lpf = Biquad("lpf", 210.0 + variant * 20.0, 0.8)
    cloth_bpf = Biquad("bpf", 920.0 + variant * 130.0, 0.95)
    air_bpf = Biquad("bpf", 2250.0 + variant * 190.0, 1.0)

    for i in range(n):
        t = i / SAMPLE_RATE
        w = _white(rng)
        # Brief low push-off load on the ground (0..45ms)
        env_push = (1.0 - math.exp(-t * 280.0)) * math.exp(-t * 36.0)
        # Quick upward cloth/shoe brush peaking at ~45ms
        dt_c = t - 0.044
        env_cloth = math.exp(-(dt_c * dt_c) / 0.0014)
        # Subtle air release peaking at ~62ms
        dt_a = t - 0.062
        env_air = math.exp(-(dt_a * dt_a) / 0.0019)

        buf[i] = (
            push_lpf.process(w) * 1.15 * env_push
            + cloth_bpf.process(w) * 0.85 * env_cloth
            + air_bpf.process(w) * 0.42 * env_air
        )

    return _apply_fade_and_normalize(buf, target_peak=0.76, fade_out_ms=18.0)


def write_wav(path: str, samples) -> dict:
    with wave.open(path, "wb") as wf:
        wf.setnchannels(1)
        wf.setsampwidth(2)
        wf.setframerate(SAMPLE_RATE)
        raw = struct.pack(f"<{len(samples)}h", *samples)
        wf.writeframes(raw)

    with open(path, "rb") as f:
        data = f.read()
    sha = hashlib.sha256(data).hexdigest()
    rms = math.sqrt(sum((s / 32767.0) ** 2 for s in samples) / max(1, len(samples)))
    peak = max(abs(s) for s in samples) / 32767.0
    return {
        "file": os.path.basename(path),
        "bytes": len(data),
        "samples": len(samples),
        "durationSec": round(len(samples) / SAMPLE_RATE, 4),
        "rms": round(rms, 4),
        "peak": round(peak, 4),
        "sha256": sha,
    }


def main():
    os.makedirs(OUT_DIR, exist_ok=True)
    surface_generators = {
        "asphalt": synthesize_asphalt_step,
        "concrete": synthesize_concrete_step,
        "grass": synthesize_grass_step,
        "sand": synthesize_sand_step,
        "indoor_floor": synthesize_indoor_floor_step,
    }

    entries = []
    total_bytes = 0

    for surface, fn in surface_generators.items():
        for v in range(1, 5):
            fname = f"step_{surface}_{v:02d}.wav"
            meta = write_wav(os.path.join(OUT_DIR, fname), fn(v, is_land=False))
            meta["surface"] = surface
            meta["kind"] = "footstep"
            meta["variant"] = v
            entries.append(meta)
            total_bytes += meta["bytes"]

        for v in range(1, 3):
            fname = f"land_{surface}_{v:02d}.wav"
            meta = write_wav(os.path.join(OUT_DIR, fname), fn(v, is_land=True))
            meta["surface"] = surface
            meta["kind"] = "land"
            meta["variant"] = v
            entries.append(meta)
            total_bytes += meta["bytes"]

    for v in range(1, 4):
        fname = f"jump_{v:02d}.wav"
        meta = write_wav(os.path.join(OUT_DIR, fname), synthesize_jump_takeoff(v))
        meta["surface"] = "universal"
        meta["kind"] = "jump"
        meta["variant"] = v
        entries.append(meta)
        total_bytes += meta["bytes"]

    manifest = {
        "schemaVersion": 1,
        "revision": "PHASE-3.3.4-R6",
        "license": "CC0-1.0 / Original Project Infinity Offline Synthesis",
        "sampleRateHz": SAMPLE_RATE,
        "bitDepth": 16,
        "channels": 1,
        "clipCount": len(entries),
        "totalBytes": total_bytes,
        "clips": entries,
    }
    with open(MANIFEST_PATH, "w", encoding="utf-8") as f:
        json.dump(manifest, f, indent=2)
        f.write("\n")

    print(
        f"Generated {len(entries)} original offline WAV assets in {OUT_DIR} "
        f"({total_bytes:,} bytes / {total_bytes / 1024.0:.1f} KiB)."
    )


if __name__ == "__main__":
    main()
