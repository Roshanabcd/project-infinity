# Project Infinity: Open World — Portable Character Footstep & Movement Audio Specification (`CHARACTER_FOOTSTEP_AUDIO_SPEC.md`)

> **Spec ID:** `character_footstep_audio_v1` (`schemaVersion = 1`)  
> **Revision:** `PHASE-3.3.4-R6`  
> **Machine-Readable Contract:** `app/src/main/assets/specs/character_footstep_audio_specs.json`  
> **Reusable Offline WAV Pack:** `app/src/main/assets/audio/footsteps/` (`33` original 16-bit 22,050 Hz mono PCM `.wav` assets; CC0-1.0 / Original Project Infinity Offline Synthesis)  
> **Target Platforms:** Android (`InfinityEngine`), Linux (Godot 4), Windows (Godot 4)

---

## 1. Root-Cause Diagnosis (Realme 12X 5G Field Defect)

Physical testing on **Realme 12X 5G** revealed unrealistic footstep and character movement sounds. Source-code auditing identified five concrete defects:

1. **Robotic Sine-Wave Waveforms:** Legacy `SoundSynthesizer.createFootstep()` used a single `95 Hz` / `135 Hz` pure sine wave + 1-pole noise, and `createJump()` used a `180 Hz -> 420 Hz` pure sine frequency sweep ("arcade boing"). `NpcAudioManager` used one static 65 ms `135 Hz` sine clip.
2. **Quarter-Cycle Out-of-Phase Animation Sync:** All character locomotion clips (`walk_forward`, `walk_backward`, `walk_left`, `walk_right`, `jog`, `run`, `sprint`, `crouch_walk`) reach lowest pelvis height and straight-knee heel strike at normalized clip phases **`0.25` (Left Foot)** and **`0.75` (Right Foot)**. Legacy `SkeletalAnimator` fired footsteps on `((currentTime / duration) * 2).toInt()` (`0.00` and `0.50` — mid-swing!), plus emitted a spurious phantom footstep on frame 0 after every animation transition.
3. **Zero Surface Awareness:** `AudioManager.playFootstep(heavy)` accepted no surface type, and `WorldBuildContext` discarded `TextureType` when registering `walkableSurfaces`, causing asphalt, concrete, grass, beach sand, and indoor/timber flooring to sound identical.
4. **Collapsed Movement Gaits & No Impact Scaling:** Walking, jogging, and crouching collapsed into a single `heavy = false` clip, and landing ignored vertical impact speed and ground surface.
5. **Repetitive Playback, Thread Churn & Non-Spatial NPC Footsteps:** Every player/NPC footstep spawned a fresh `Thread` + `AudioTrack`, repeated identical clips with zero pitch/gain/variant randomization, and played NPC footsteps in mono with a single global 0.22 s cooldown.

---

## 2. Reusable Offline Audio Asset Pack (`audio/footsteps/`)

All 33 clips are generated deterministically offline by `tools/generate_footstep_audio_assets.py` using physically modeled two-phase (heel-strike + toe-roll/friction) biquad modal synthesis and verified by `tools/validate_footstep_audio.py`:

| Surface (`jsonKey`) | Walkable World Mapping | Footstep Clips (4 Variations) | Landing Clips (2 Variations) | Acoustic Character |
|---|---|---|---|---|
| `asphalt` (`ASPHALT`) | Roadways, parking lots, industrial yards, highway bridges | `step_asphalt_01..04.wav` | `land_asphalt_01..02.wav` | Tight rubber-sole thump + fine mineral aggregate micro-grit (~132–150 ms) |
| `concrete` (`CONCRETE`) | Sidewalks, plazas, civic steps, stone paths | `step_concrete_01..04.wav` | `land_concrete_01..02.wav` | Crisp stiff heel clack + higher stone snap, shorter decay (~116–136 ms) |
| `grass` (`GRASS`) | Infinity Park lawn, Pinecrest Hills, residential yards, gardens | `step_grass_01..04.wav` | `land_grass_01..02.wav` | Soft damped earth compression + multi-band blade rustle swish (~165–197 ms) |
| `sand` (`SAND`) | Golden Sands Beach, coastal shoreline, playground sand | `step_sand_01..04.wav` | `land_sand_01..02.wav` | Soft sink + two-stage dry granular crunch & loose grain scatter (~192–224 ms) |
| `indoor_floor` (`INDOOR_FLOOR`) | Covered lobbies/vestibules/canopies, timber porches, boardwalks, piers, overlook decks | `step_indoor_floor_01..04.wav` | `land_indoor_floor_01..02.wav` | Warm hollow multi-mode floorboard resonance + crisp sole tap + short 14/29 ms early reflections (~158–186 ms) |
| Universal Jump | All surfaces (layered with surface push-off scuff) | `jump_01..03.wav` | — | Broadband shoe push-off weight shift + quick cloth/air brush (zero tonal sweep) |

---

## 3. Movement Gaits, Animation Sync & Anti-Repetition Contract

| Gait (`jsonKey`) | Gain Scale | Pitch Range | Low-Pass Cutoff | Min Interval | Animation Clips |
|---|---:|---:|---:|---:|---|
| `crouch` | `0.36` | `0.86 – 0.95` | `1850 Hz` | `260 ms` | `crouch_walk` |
| `walk` | `0.62` | `0.93 – 1.05` | `4200 Hz` | `235 ms` | `walk_forward`, `walk_backward`, `walk_left`, `walk_right` |
| `jog` | `0.78` | `0.97 – 1.09` | `5800 Hz` | `185 ms` | `jog` |
| `run` | `0.90` | `1.00 – 1.12` | `7200 Hz` | `150 ms` | `run` |
| `sprint` | `1.04` | `1.03 – 1.15` | `8800 Hz` | `120 ms` | `sprint` |

- **Heel-Strike Phase Locking:** Emit `FootSide.LEFT` on upward phase crossing of **`0.25`** and `FootSide.RIGHT` on upward phase crossing of **`0.75`** (handling loop wrap `prev > curr` cleanly and suppressing frame-0 triggers on clip switch).
- **Anti-Repetition & Bipedal Feel:** Per-surface variation history blocks immediate repeats (and avoids repeating the last 2 clips when 4 variations exist). Left/Right micro-pitch bias (`0.985` / `1.015`) + `±6%` gain jitter eliminate mechanical cadence.
- **Jumping & Landing:** Jump plays `jump_01..03.wav` (`gain = 0.56`) layered with a subtle surface push-off scuff (`gain = 0.34`). Landing scales smoothly from `landMinGain = 0.56` (`2.5 m/s`, pitch `1.02`) to `landMaxGain = 1.08` (`>= 9.5 m/s`, pitch `0.88`) using the exact surface's `land_<surface>_01..02.wav`.

---

## 4. Distance-Based Spatial NPC Audio Equations

For each active walking/jogging pedestrian at `(npcX, npcZ)` relative to listener `(listenerX, listenerZ)` with camera forward `(sin(yaw), cos(yaw))` and camera right `(-cos(yaw), sin(yaw))`:

- **Distance Attenuation (`d` in meters):**
  - If `d >= 18.0 m` -> `attenuation = 0.0` (culled).
  - If `d <= 1.8 m` -> `attenuation = 1.0`.
  - Otherwise `t = (d - 1.8) / (18.0 - 1.8)`, `attenuation = (1 - t)^1.65`.
- **Equal-Power Stereo Panning:**
  - `pan = clamp(dot(dirToNpc, camRight) * 0.85, -0.85, +0.85)`
  - `angle = (pan + 1) * pi / 4` -> `leftGain = cos(angle) * gain`, `rightGain = sin(angle) * gain`.
- **Distance Air-Absorption Low-Pass:**
  - `cutoffHz = lerp(6500 Hz, 950 Hz, clamp(d / 18.0, 0, 1))`
- **Concurrency & Inside-Vehicle Muffling:**
  - Max `5` simultaneous NPC footstep voices, `0.24 s` per-NPC cooldown, `0.045 s` global stagger cooldown, and `0.28×` attenuation when the player is seated inside an enclosed vehicle.

---

## 5. Cross-Platform Engine Mapping (Android / Linux / Windows)

| Concept | Android (`InfinityEngine`) | Linux & Windows (Godot 4 Target) |
|---|---|---|
| **Audio Assets** | `OfflineWavBank` decodes `assets/audio/footsteps/*.wav` via `AssetManager` | Import identical `audio/footsteps/*.wav` as `AudioStreamWAV` resources |
| **Randomization** | `AudioManager` no-repeat deck + fractional pitch resampler | `AudioStreamRandomizer` (`random_pitch = 1.06`, `random_volume_offset_db = 0.6`, `playback_mode = RANDOM_NO_REPEATS`) |
| **Player Mixing** | `OfflineStereoAudioMixer` (12-voice persistent stereo `AudioTrack`, 22.05 kHz, per-voice LPF) | `AudioStreamPlayer` routed to `PlayerFootsteps` bus with `AudioEffectLowPassFilter` driven by gait |
| **NPC Spatialization** | Equal-power stereo panning + `(1 - t)^1.65` attenuation + distance LPF | `AudioStreamPlayer3D` (`unit_size = 1.8`, `max_distance = 18.0`, `attenuation_filter_cutoff_hz = 950`) |
| **Animation Sync** | `SkeletalAnimator` crossings at `0.25` (L) / `0.75` (R) | Godot `AnimationPlayer` call-method tracks at `0.25 * length` (L) and `0.75 * length` (R) |
| **Surface Query** | `WorldManager.sampleFootstepSurface(x, y, z)` | `RayCast3D` collider metadata / terrain splatmap mapped to the same 5 surface keys |
