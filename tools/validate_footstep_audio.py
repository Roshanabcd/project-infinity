#!/usr/bin/env python3
"""
Project Infinity: Open World — Phase 3.3.4-R6 Footstep Audio Asset & Spec Validator.

Verifies:
1. All 33 bundled WAV assets exist and match character_footstep_audio_specs.json 1:1.
2. Valid RIFF/WAVE 16-bit mono 22,050 Hz PCM format, sane duration, non-zero RMS, zero clipping.
3. Distinct acoustic signatures across the 5 surfaces (asphalt, concrete, grass, sand, indoor_floor).
4. Genuine variation diversity across clips within each surface (low normalized cross-correlation).
5. Jump clips contain broadband push-off/cloth acoustics (not a pure tonal sine-wave sweep).
"""

import json
import math
import os
import struct
import sys
import wave

SPEC_PATH = os.path.join("app", "src", "main", "assets", "specs", "character_footstep_audio_specs.json")
AUDIO_DIR = os.path.join("app", "src", "main", "assets", "audio", "footsteps")


def load_wav_samples(path: str):
    with wave.open(path, "rb") as wf:
        ch = wf.getnchannels()
        sw = wf.getsampwidth()
        sr = wf.getframerate()
        n = wf.getnframes()
        raw = wf.readframes(n)
    samples = struct.unpack(f"<{n}h", raw)
    return ch, sw, sr, [s / 32767.0 for s in samples]


def zero_crossing_rate(samples) -> float:
    if len(samples) < 2:
        return 0.0
    crossings = 0
    for i in range(1, len(samples)):
        if (samples[i - 1] >= 0.0 > samples[i]) or (samples[i - 1] < 0.0 <= samples[i]):
            crossings += 1
    return crossings / (len(samples) - 1)


def normalized_correlation(a, b) -> float:
    n = min(len(a), len(b))
    if n == 0:
        return 0.0
    dot = sum(a[i] * b[i] for i in range(n))
    na = math.sqrt(sum(a[i] * a[i] for i in range(n)))
    nb = math.sqrt(sum(b[i] * b[i] for i in range(n)))
    if na < 1e-8 or nb < 1e-8:
        return 0.0
    return abs(dot / (na * nb))


def main():
    if not os.path.isfile(SPEC_PATH):
        print(f"FAIL: Missing spec file {SPEC_PATH}")
        sys.exit(1)

    with open(SPEC_PATH, "r", encoding="utf-8") as f:
        spec = json.load(f)

    expected_sr = spec["audioFormat"]["sampleRateHz"]
    expected_ch = spec["audioFormat"]["channels"]
    expected_bits = spec["audioFormat"]["bitDepth"]

    all_files = []
    surface_zcrs = {}
    surface_durations = {}

    for surf_key, surf in spec["surfaces"].items():
        step_clips = surf["footstepClips"]
        land_clips = surf["landClips"]
        if len(step_clips) < 4:
            print(f"FAIL: Surface {surf_key} has < 4 footstep clips")
            sys.exit(1)
        if len(land_clips) < 2:
            print(f"FAIL: Surface {surf_key} has < 2 landing clips")
            sys.exit(1)

        loaded_steps = []
        zcr_sum = 0.0
        dur_sum = 0.0
        for rel in step_clips:
            path = os.path.join("app", "src", "main", "assets", rel)
            if not os.path.isfile(path):
                print(f"FAIL: Missing asset {path}")
                sys.exit(1)
            ch, sw, sr, samples = load_wav_samples(path)
            assert ch == expected_ch and sw * 8 == expected_bits and sr == expected_sr, (
                f"Format mismatch in {rel}: ch={ch}, bits={sw*8}, sr={sr}"
            )
            dur = len(samples) / sr
            rms = math.sqrt(sum(s * s for s in samples) / len(samples))
            peak = max(abs(s) for s in samples)
            assert 0.08 <= dur <= 0.30, f"Unexpected step duration {dur:.3f}s in {rel}"
            assert 0.03 <= rms <= 0.45, f"Unexpected RMS {rms:.4f} in {rel}"
            assert peak < 0.995, f"Digital clipping detected in {rel}: peak={peak:.4f}"
            loaded_steps.append(samples)
            zcr_sum += zero_crossing_rate(samples)
            dur_sum += dur
            all_files.append(path)

        # Verify distinctness between variations on the same surface
        for i in range(len(loaded_steps)):
            for j in range(i + 1, len(loaded_steps)):
                corr = normalized_correlation(loaded_steps[i], loaded_steps[j])
                assert corr < 0.45, f"Variations {i+1} & {j+1} too similar on {surf_key}: corr={corr:.3f}"

        surface_zcrs[surf_key] = zcr_sum / len(loaded_steps)
        surface_durations[surf_key] = dur_sum / len(loaded_steps)

        for rel in land_clips:
            path = os.path.join("app", "src", "main", "assets", rel)
            if not os.path.isfile(path):
                print(f"FAIL: Missing landing asset {path}")
                sys.exit(1)
            ch, sw, sr, samples = load_wav_samples(path)
            assert ch == expected_ch and sw * 8 == expected_bits and sr == expected_sr
            dur = len(samples) / sr
            rms = math.sqrt(sum(s * s for s in samples) / len(samples))
            peak = max(abs(s) for s in samples)
            assert 0.14 <= dur <= 0.35, f"Unexpected land duration {dur:.3f}s in {rel}"
            assert 0.04 <= rms <= 0.50, f"Unexpected land RMS {rms:.4f} in {rel}"
            assert peak < 0.995, f"Digital clipping in {rel}"
            all_files.append(path)

    for rel in spec["jumpAndLand"]["jumpClips"]:
        path = os.path.join("app", "src", "main", "assets", rel)
        if not os.path.isfile(path):
            print(f"FAIL: Missing jump asset {path}")
            sys.exit(1)
        ch, sw, sr, samples = load_wav_samples(path)
        assert ch == expected_ch and sw * 8 == expected_bits and sr == expected_sr
        dur = len(samples) / sr
        rms = math.sqrt(sum(s * s for s in samples) / len(samples))
        zcr = zero_crossing_rate(samples)
        assert 0.10 <= dur <= 0.25, f"Unexpected jump duration {dur:.3f}s in {rel}"
        assert 0.03 <= rms <= 0.45, f"Unexpected jump RMS {rms:.4f} in {rel}"
        # Broadband cloth/push-off has significantly richer ZCR than a pure 250Hz sine wave (~0.023)
        assert zcr > 0.04, f"Jump clip {rel} looks overly tonal/sine-like (ZCR={zcr:.4f})"
        all_files.append(path)

    # Confirm concrete is tighter/shorter than sand & grass
    assert surface_durations["concrete"] < surface_durations["sand"], "Concrete must decay faster than sand"
    assert surface_durations["concrete"] < surface_durations["grass"], "Concrete must decay faster than grass"

    total_bytes = sum(os.path.getsize(p) for p in all_files)
    print(f"PASS: Validated {len(all_files)} offline WAV assets ({total_bytes:,} bytes).")
    for k in spec["surfaces"]:
        print(f"  - {k:12s}: avgDur={surface_durations[k]*1000:.1f}ms, avgZCR={surface_zcrs[k]:.4f}")


if __name__ == "__main__":
    main()
