# Project Infinity: Open World — Vehicle Health, Engine Status & Recovery Specification (`VEHICLE_HEALTH_RECOVERY_SPEC.md`)

> **Revision:** `PHASE-3.3.4-R5`  
> **Canonical Data File:** `app/src/main/assets/specs/vehicle_health_recovery_specs.json` (`schemaVersion = 1`, `specId = "vehicle_health_recovery_v1"`)  
> **Applies To:** Native Android (`InfinityEngine`, OpenGL ES 3.0), Linux Desktop (Godot 4 target), and Windows Desktop (Godot 4 target)  
> **Related Portable Specs:** `specs/vehicle_collision_specs.json` (R1), `specs/motorcycle_physics_spec.json` (R2), `specs/vehicle_impact_specs.json` (R3)

---

## 1. Root-Cause Diagnosis (Pre-Repair Defects)

Codebase audit of the Phase 2.3–3.3.4-R4 vehicle stack confirmed six concrete engine/recovery defects across all 8 vehicle categories:

1. **Contradictory `"Engine On"` vs `"Engine Disabled"` Messaging:** On entering any disabled motorized vehicle, `VehicleController.updateTransition()` kept `engineRunning = false` yet unconditionally returned `"<Vehicle> · Engine On"` while the driving HUD simultaneously displayed `"ENGINE DISABLED"`.
2. **Missing Authoritative Engine State Machine:** `VehicleInstance` relied on an unguarded `engineRunning` boolean decoupled from `health` and `damageTier`, allowing traffic choreography (`TrafficVehicleController`), save restoration, or direct mutations to set `engineRunning = true` on disabled vehicles or play shutdown SFX when exiting an already-disabled vehicle.
3. **Flat Engine Failure Threshold & Missing Ignition Synchronization:** All motorized classes shared one flat `10%` cutoff regardless of powertrain durability, and players had no synchronized ignition state (`OFF` / `RUNNING` / `DISABLED` / `HUMAN_POWERED`) or failed-crank feedback when pressing gas on a dead engine.
4. **Incomplete Recovery & Garage Repair Synchronization:** Roadside recovery (`recoverVehicle`) only patched health to `35%` (barely above `SEVERE`), did not check overlap against other parked/traffic vehicle OBBs, did not restart engine startup audio or clear hazard lights, and did not mark vehicles modified for persistence. Garage repair on unoccupied disabled vehicles left `occupancyState == DISABLED_DAMAGED`.
5. **Engine Audio Desynchronization:** `VehicleAudioManager.startEngineLoop()` marked `isEngineLoopPlaying = true` even when muted, lacked distinct engine-failure sputter and failed-crank starter audio cues, and needed strict gating against `VehicleEngineState.RUNNING`.
6. **Incomplete Save/Load Condition Restoration:** `VehicleSaveManager` restored `health` and `damageTier`, but did not restore `engineState`, `occupancyState` (`DISABLED_DAMAGED`), or `hazardsOn`, and `continueGame()` reported `"Resumed driving..."` even for disabled vehicles.

---

## 2. Canonical Engine State Machine & Strict Invariants

Every platform (Android, Linux Godot 4, Windows Godot 4) MUST enforce one authoritative `VehicleEngineState`:

| State | Display Label | Applies To | Can Accelerate | Engine Audio Loop |
|---|---|---|---|---|
| `OFF` | `Engine Off` | Motorized vehicles (`hasEngine == true`) with `health > engineFailureHealth` | **NO** (brake only) | **STOPPED** |
| `RUNNING` | `Engine On` | Motorized vehicles (`hasEngine == true`) with `health > engineFailureHealth` | **YES** (scaled by `damageTier`) | **ACTIVE** (RPM-modulated) |
| `DISABLED` | `Engine Disabled` | Motorized vehicles (`hasEngine == true`) with `health <= engineFailureHealth` | **NO** (brake only) | **STOPPED** (failed-crank SFX on start/gas) |
| `HUMAN_POWERED` | `Pedal Drive` | Non-motorized `bicycle` (`hasEngine == false`) | **YES** (scaled by structural `damageTier`) | **CHAIN WHIR ONLY WHEN MOVING** |

### Non-Negotiable State Invariants
1. **Mutual Exclusion:** It is structurally impossible for a vehicle to have `engineState == RUNNING` (or `engineRunning == true`) while `damageTier == ENGINE_DISABLED` or `health <= profile.engineFailureHealth`.
2. **No Contradictory Banners or HUD Readouts:** Entry, ignition toggle, resume-from-save, and HUD status readouts read strictly from the synchronized `VehicleEngineState` — `"Engine On"` can ONLY appear when `engineState == RUNNING`, and `"Engine Disabled"` ONLY when `engineState == DISABLED`.
3. **Zero Acceleration When Disabled or Off:** Both forward throttle and reverse gear engagement are blocked when `!canDrive`. Service brakes and handbrake remain functional so rolling disabled vehicles can still come to a controlled stop.
4. **Bicycle Structural Honesty:** `bicycle` (`hasEngine == false`) NEVER enters `ENGINE_DISABLED`, NEVER sets `occupancyState = DISABLED_DAMAGED`, and NEVER displays `"Engine On"` or `"Engine Disabled"`. Severe frame damage (`health < 35%`) degrades max pedal speed/acceleration (`0.58x` / `0.52x`) and can be repaired via Recover or Garage.

---

## 3. Per-Category Engine & Condition Profiles (All 8 Categories)

| Category ID | Has Engine | Engine Failure Health (%) | Idle RPM | Redline RPM | Static Impact Mass Factor |
|---|---:|---:|---:|---:|---:|
| `sports_car` | Yes | `12.0` | `920` | `7600` | `1.04` |
| `luxury_sedan` | Yes | `10.0` | `780` | `6800` | `0.91` |
| `compact_hatchback` | Yes | `10.0` | `850` | `6600` | `1.12` |
| `suv` | Yes | `9.0` | `760` | `6200` | `0.78` |
| `pickup_truck` | Yes | `8.0` | `700` | `5400` | `0.72` |
| `delivery_van` | Yes | `8.0` | `680` | `5000` | `0.68` |
| `motorcycle` | Yes | `14.0` | `1100` | `7400` | `0.85` |
| `bicycle` | No | `0.0` | `0` | `120` | `0.55` |

### Damage Tier Resolution (`health` clamped to `[0, 100]`)
- `hasEngine && health <= engineFailureHealth` -> `ENGINE_DISABLED` (`speedMult = 0.18`, `accelMult = 0.00`, `smoke = 1.00`)
- `health < 35.0` -> `SEVERE` (`speedMult = 0.58`, `accelMult = 0.52`, `smoke = 0.75`)
- `health < 65.0` -> `MODERATE` (`speedMult = 0.82`, `accelMult = 0.78`, `smoke = 0.35`)
- `health < 88.0` -> `LIGHT` (`speedMult = 0.95`, `accelMult = 0.93`, `smoke = 0.00`)
- `health >= 88.0` -> `PRISTINE` (`speedMult = 1.00`, `accelMult = 1.00`, `smoke = 0.00`)

---

## 4. Roadside Recovery & Garage Repair Contract

1. **Roadside Recovery (`recoverVehicle`):**
   - Searches concentric safe candidates (`[0.0, 2.8, 5.2, 8.0, 11.5] m`) around the vehicle and selects the nearest flat terrain/road spot clear of static world colliders, deep water, and every nearby vehicle OBB (`recoveryVehicleClearanceMeters = 0.85 m`).
   - Uprights chassis (`pitch = roll = lean = 0`, zeroes linear & angular velocity, clears throttle/brake smoothing, resets gear to `1`, clears `hazardsOn`).
   - Restores health up to at least `roadsideRecoveryTargetHealth = 55.0%` (`MODERATE`, cleanly operational and above `SEVERE`), clearing `DISABLED_DAMAGED`.
   - If the player is seated in a motorized vehicle, immediately restarts the engine (`RUNNING`, `engineRpm = idleRpm`), plays startup SFX, and starts the engine loop.
2. **Full Mechanical Repair (`repairVehicle` / Garage):**
   - Restores `health = 100.0%` (`PRISTINE`), clears `hazardsOn` and `DISABLED_DAMAGED`, preserves custom paint/rims on `"Repair Vehicle"`, or restores factory appearance on `"Repair & Reset Stock"`.
   - Seated motorized vehicle transitions cleanly to `RUNNING`; unoccupied motorized vehicle transitions cleanly to `OFF` + `PARKED`.

---

## 5. Cross-Platform Implementation Mapping

- **Android (`InfinityEngine` Kotlin):**
  - `com.example.game.vehicle.VehicleHealthRecoverySpec` loads/mirrors `vehicle_health_recovery_specs.json` 1:1.
  - `VehicleDamageSystem` owns tier resolution, `synchronizeVehicleState`, static/vehicle impact damage, `recoverVehicle`, and `repairVehicle`.
  - `VehicleController`, `VehiclePhysicsSystem`, `VehicleAudioManager`, `VehicleManager`, `VehicleSaveManager`, `DrivingHudOverlay`, `HudOverlay`, and `VehicleCustomizationOverlay` consume `VehicleEngineState` directly.
- **Linux & Windows (Godot 4 Target):**
  - Parse `specs/vehicle_health_recovery_specs.json` in a shared `VehicleHealthController` Node attached to each `VehicleBody3D` / motorcycle / bicycle scene.
  - Bind `VehicleEngineState` directly to `VehicleBody3D.engine_force` (`0.0` unless `RUNNING` or `HUMAN_POWERED`), `AudioStreamPlayer3D` playback/pitch, HUD signals, and JSON save serialization.
