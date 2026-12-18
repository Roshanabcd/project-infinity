# Project Infinity — Portable Vehicle Movement Stability Specification (`PHASE-3.3.4-R8`)

- **Spec ID:** `vehicle_stability_v1` (`schemaVersion = 1`)
- **Authoritative Data Asset:** `app/src/main/assets/specs/vehicle_stability_specs.json`
- **Android Runtime Mirror:** `app/src/main/java/com/example/game/vehicle/VehicleStabilitySpec.kt`
- **Target Platforms:** Android (`InfinityEngine` OpenGL ES 3.0), Linux (Godot 4), Windows (Godot 4)
- **Preserves:** Phase 3.3.4-R1–R7 repairs (motorcycle physics `motorcycle_physics_spec.json`, vehicle collision `vehicle_impact_specs.json`, pedestrian collisions, engine/recovery `vehicle_health_recovery_specs.json`, footsteps, performance stability) and Phase 3.3.5-A NPC voice conversations.

---

## 1. Root-Cause Diagnosis Summary (Realme 12X 5G Field Report)

Physical-device testing reported that vehicles *shake, sway, and rotate like disco dancing instead of moving naturally*. Full audit across all 8 vehicle categories (`sports_car`, `luxury_sedan`, `compact_hatchback`, `suv`, `pickup_truck`, `delivery_van`, `motorcycle`, `bicycle`) identified four interacting root causes:

1. **Inverted Autonomous Traffic Steering Sign + Lane-Rail Position Tug-of-War (`TrafficDriverAI.kt`, `TrafficVehicleController.kt`):**
   - Engine coordinate contract is `+Z` forward, `+Y` up, `+X` left, with `+steer` increasing `yawDeg` (LEFT turn) and `atan2(dx, dz)` producing a positive heading delta when the target point lies to the LEFT.
   - `TrafficDriverAI.computeSteerToPoint()` previously negated the heading delta (`-delta / 28f`), creating **positive feedback** on every NEAR-LOD autonomous vehicle: any tiny heading deviation steered the vehicle *away* from its lane while `TrafficVehicleController.stepEntity()` simultaneously lerped XZ position back onto the lane centerline (`dt * 2.2f`) without aligning yaw or velocity, and overwrote `position.y` with raw `world.getTerrainHeight()` (ignoring bridge decks and fighting suspension).
2. **LOD Switching Thrash & Unfiltered Kinematic Steering/Collision Loop (`TrafficLodManager.kt`, `TrafficVehicleController.kt`):**
   - Hard distance cutoffs (`55 m` NEAR / `115 m` MEDIUM) with zero hysteresis caused vehicles near tier boundaries to toggle between `VehiclePhysicsSystem` and `stepKinematicMotion` on consecutive frames.
   - `stepKinematicMotion` derived `steerAngleDeg` from raw `yawDelta / dt`, magnifying frame-time jitter across 30/45/60 FPS, used raw `getTerrainHeight` instead of walkable bridge support height, and snapped vehicles straight back onto lane centerlines immediately after sub-threshold collisions (creating bump -> snap -> bump oscillation).
3. **Unfiltered Chassis Pitch/Roll, Instant Suspension Snaps & Multi-Substep Collision Yaw Impulses (`VehiclePhysicsSystem.kt`, `VehicleToVehicleCollisionSolver.kt`):**
   - Instantaneous `netLongAccel` steps (throttle taps, gear shifts, zero-crossing snaps) drove `pitchDeg` directly without low-pass filtering or angular-rate capping.
   - Ground contact snapped `nextY = avgGroundY` with a tight `0.05 m` threshold, causing momentary airborne drops and wheel compression jitter over slopes/seams at varying 30/45/60 FPS sub-step counts.
   - Four-wheel `cornerRoll` scaled with unbounded `vFwd * steerRad` rather than physical centripetal acceleration (`vFwd * yawRateRad`), non-motorcycle vehicles lacked speed-dependent yaw-rate ceilings, and low-speed glancing contacts (`< 1.25 m/s`) injected spurious yaw impulses across solver iterations.
4. **Unsmoothed Render Transforms & Clamped Wheel/Steering Visuals (`VehicleRenderer.kt`, `VehicleAnimationManager.kt`):**
   - Chassis, wheels, steering wheel/handlebars, and seated drivers rendered directly from un-filtered physics state without frame-rate-independent visual smoothing or finite-value sanitization.

---

## 2. Engine-Independent Coordinate & Sign Contract

| Quantity | Convention |
|---|---|
| Forward axis | `+Z` (`fwd = (sin(yaw), 0, cos(yaw))`) |
| Up axis | `+Y` |
| Left axis | `+X` (`left = (cos(yaw), 0, -sin(yaw))`) |
| `+yawDeg` rotation | Counter-clockwise from above (turns **LEFT**) |
| `+steer` command (`-1..+1`) | Turns **LEFT** (`+steerAngleDeg`, `+yawRateDegPerSec`) |
| Target heading | `atan2(targetX - posX, targetZ - posZ)` |
| Traffic steering error sign | `+1.0` (`+deltaYaw` => `+steer`) |
| 4-wheel cornering body roll | `+1.0` (left turn leans outward right: `+X` rises, `-X` dips) |
| 2-wheel cornering lean | `-1.0` (left turn leans inward left: `+X` dips) |
| Chassis matrix order | `T(renderPos) * Ry(renderYaw) * Rx(renderPitch) * Rz(renderRoll)` |
| Wheel matrix order | `T(wx, wy, wz) * Ry(renderSteer_frontOnly) * Rx(wheelSpin)` |

> **Godot 4 (Linux/Windows) Mapping Note:** Godot uses `-Z` forward and `+X` right (`Basis` right-handed Y-up). When loading `vehicle_stability_specs.json` in Godot 4, preserve all scalar magnitudes (`maxYawRateDegPerSec`, `maxPitchRateDegPerSec`, `maxRollRateDegPerSec`, `groundFollowRatePerSec`, LOD hysteresis distances, and pure-pursuit gains) and map `steer` sign to Godot's `VehicleWheel3D.steering` (`+steering` = left turn, identical to Android `+steer`).

---

## 3. Portable Traffic Guidance & LOD Hysteresis Rules

- **Pure-Pursuit + Cross-Track Steering:**
  - Lookahead: `clamp(7.5 + 0.65 * speedMps, 7.5, 20.0)` meters.
  - Steering command combines positive heading error (`headingGain = 1.15`) and speed-softened cross-track error (`crossTrackGain = 0.42`, softening `2.8 m/s`), with deadzone `0.012` and steering rate cap `3.4 /s` (faded smoothly below `0.65 m/s` so stopped vehicles never twitch front wheels).
- **Smooth Longitudinal AI Control:** Throttle rises/falls at `5.2 /s` and brake at `6.8 /s`, eliminating pitch seesaw during car-following.
- **Collision Grace Window (`1.35 s`):** Disables lane-centerline pull and kinematic lane snapping after any vehicle-to-vehicle contact so separated vehicles never ping-pong back into overlap.
- **LOD Hysteresis Bands:**
  - `NEAR`: enter `<= 52 m`, exit `> 62 m`
  - `MEDIUM`: enter `<= 112 m`, exit `> 124 m`
  - `FAR`: enter `<= 210 m`, exit `> 225 m`
- **Bridge-Safe Elevation Sampling:** Both NEAR and MEDIUM/FAR paths sample `sampleSupportHeight(x, z, currentY)` so traffic smoothly traverses elevated bridges and hills without dropping to terrain below.

---

## 4. Per-Category Stability Parameters (All 8 Categories)

| Category | Max Yaw Rate (°/s) | Max Lat Accel (m/s²) | Yaw Damping | Max Pitch Rate (°/s) | Max Roll Rate (°/s) | Max Roll / Lean (°) | Ground Follow (/s) | Adhesion Margin (m) |
|---|---:|---:|---:|---:|---:|---:|---:|---:|
| `sports_car` | 78.0 | 10.6 | 13.5 | 42.0 | 48.0 | 12.0 (3.4° corner) | 16.0 | 0.16 |
| `luxury_sedan` | 72.0 | 9.4 | 13.0 | 36.0 | 42.0 | 12.5 (4.0° corner) | 14.5 | 0.17 |
| `compact_hatchback` | 78.0 | 9.2 | 13.2 | 38.0 | 44.0 | 13.0 (4.2° corner) | 15.0 | 0.16 |
| `suv` | 66.0 | 8.4 | 12.5 | 34.0 | 38.0 | 13.5 (4.5° corner) | 14.0 | 0.19 |
| `pickup_truck` | 64.0 | 8.0 | 12.2 | 32.0 | 36.0 | 13.5 (4.5° corner) | 13.8 | 0.20 |
| `delivery_van` | 60.0 | 7.5 | 12.0 | 30.0 | 34.0 | 13.0 (4.6° corner) | 13.5 | 0.18 |
| `motorcycle` | 88.0 | 9.2 | 10.5 | 40.0 | 115.0 | 32.0 (inward lean) | 16.5 | 0.14 |
| `bicycle` | 84.0 | 6.2 | 11.5 | 36.0 | 95.0 | 24.0 (inward lean) | 16.0 | 0.12 |

---

## 5. Frame-Rate Independence & Render Pose Smoothing (30 / 45 / 60 FPS)

- All damping filters use exact exponential decay `1 - exp(-rate * dt)` paired with hard angular-rate clamps (`maxPitchRateDegPerSec * dt`, `maxRollRateDegPerSec * dt`) and dynamic anti-tunneling sub-stepping (`maxDisplacementPerSubStepMeters = 0.30 m`).
- `VehicleInstance` maintains a sanitized, finite visual render pose (`renderPosition`, `renderYawDeg`, `renderPitchDeg`, `renderRollDeg`, `renderSteerAngleDeg`, `renderWheelCompression`) updated smoothly each frame (snapping cleanly if teleported `> 4.5 m`, e.g., on spawn/recovery/load) and shared consistently by `VehicleRenderer`, seated drivers, and cameras.
