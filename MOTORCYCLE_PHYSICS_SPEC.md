# Project Infinity: Open World — Shared Motorcycle Physics Specification

**Spec ID:** `motorcycle_physics_v1`  
**Revision:** `PHASE-3.3.4-R2`  
**Canonical Data File:** `app/src/main/assets/specs/motorcycle_physics_spec.json`  
**Target Platforms:** Android (Native OpenGL ES 3.0 / Kotlin), Linux (Godot 4), Windows (Godot 4)

---

## 1. Purpose & Confirmed Hardware Defect

Real-device testing on **Realme 12X 5G** (Phase 3.3.4-R1 baseline) confirmed severe motorcycle uncontrollability:

| Defect | Prior Baseline (`PHASE-3.3.4-R1`) | Repaired Specification (`PHASE-3.3.4-R2`) |
|---|---|---|
| Instant launch acceleration | `0 -> 47 km/h` in **0.95 s** (`20.86 m/s²` / `2.13 G` on frame 1; `mass = 215 kg` excluded rider, `engineForce = 3250 N`, Gear 1 `1.38x`, zero throttle ramp) | Progressive throttle (`3.0/s` ramp, `1.35` exponent) + launch traction ramp + `285 kg` rider-included mass (`1980 N` peak drive) -> **`~16–20 km/h` at `0.95 s`**, **`0 -> 47 km/h` in `~2.1–2.4 s`**, **`0 -> 100 km/h` in `~5.4–6.2 s`** |
| High-speed steering over-rotation | `31.9°` steer allowed at `60 km/h` -> **`403°/s`** yaw rate (`90°` spin in `0.22 s`) | Physical lateral-acceleration steering envelope (`maxCorneringLatAccel = 9.2 m/s²`, `28°` low-speed lock -> `~3.5°` at `55 km/h` -> `~0.6°` at `130 km/h`) + `88°/s` low-speed yaw cap |
| Unstable leaning / balance | Linear `steer / maxSteer * 28°` ignoring centripetal physics & roll momentum | Centripetal equilibrium `atan(v * yawRate / 9.81)` with critically-damped 2nd-order roll spring-damper (`stiffness = 46`, `zeta = 0.92`, capped at `±32°`, upright below `0.6 m/s`) |
| Brick-wall braking & floaty coast | `4400 N / 215 kg = 20.47 m/s²` (`2.09 G`) instant stop; zero engine braking | Progressive brake ramp (`5.5/s`, `2565 N / 285 kg = 9.0 m/s²` max, cornering-lean friction-circle reduction) + natural off-throttle engine braking (`1.75 m/s²`) |
| Excessive city top speed | `195 km/h` (`54.2 m/s`) on a `600 × 600 m` map | `162 km/h` (`45.0 m/s`) smooth urban sport-naked cap; `6.5 km/h` foot-walk reverse |

---

## 2. Canonical Physical Parameters (SI Units)

All three platforms (Android, Linux Godot, Windows Godot) MUST load or mirror `motorcycle_physics_spec.json` verbatim:

### Mass & Geometry
- `bikeMassKg = 210.0 kg`, `riderMassKg = 75.0 kg`, `totalMassKg = 285.0 kg`
- `wheelbaseMeters = 1.48 m`, `wheelRadiusMeters = 0.33 m`, `centerOfGravityHeightMeters = 0.62 m`
- `gravityMps2 = 9.81 m/s²`

### Powertrain & Progressive Throttle
- `peakDriveForceN = 1980.0 N` (`6.95 m/s²` base drive acceleration)
- `maxSpeedKmh = 162.0 km/h` (`45.0 m/s`), `maxReverseKmh = 6.5 km/h` (`1.81 m/s`)
- Asymmetric throttle smoothing:
  - Rise rate `3.0 / s` (`0 -> 1` in `0.333 s`), fall rate `6.5 / s`
  - Progressive response curve: `effectiveThrottle = smoothedThrottle^1.35`
- Launch traction engagement: `launchFactor = lerp(0.65, 1.00, clamp(|vFwd| / 4.5, 0, 1))`
- 6-speed gear bands (`km/h`): `[0, 36, 68, 98, 124, 145, 162]`
- Tapered gear torque multipliers: `[1.05, 0.92, 0.78, 0.66, 0.58, 0.54]`
- Top-end torque taper above `85%` of max speed down to `0.28` approaching `maxSpeedKmh` (and `0.0` at/above `maxSpeedKmh`)

### Braking, Traction & Deceleration
- `maxBrakeForceN = 2565.0 N` (`9.0 m/s²` dry-asphalt limit), progressive rise `5.5 / s`, release `10.0 / s`
- Cornering brake stability: `brakeScale = 1.0 - 0.18 * (|leanDeg| / 32.0)`
- Rear handbrake: `1710.0 N` (`6.0 m/s²`), reduces lateral grip to `58%` for mild controlled rear slide
- Engine braking (when `throttle < 0.03` and `vFwd > 1.2 m/s`): `1.75 * (0.45 + 0.55 * speedRatio) m/s²`
- Aerodynamic drag: `a_aero = -(0.5 * 1.225 * 0.42 * v * |v|) / 285.0`
- Rolling resistance: `a_roll = -sign(v) * 0.017 * 9.81 * surfaceRollingMult`

### Speed-Dependent Steering & Yaw Stability
- Nonlinear input curve: `shapedSteer = sign(raw) * |raw|^1.35`
- Physical speed-dependent steering envelope:
  ```text
  latLimitDeg = deg(atan((wheelbase * maxCorneringLatAccel * surfaceGrip) / max(v^2, 0.25)))
  maxSteerDeg(v) = clamp(min(28.0, latLimitDeg), 0.45, 28.0)
  ```
- Asymmetric steer response: turn-in rate interpolates from `6.4 / s` (low speed) to `4.2 / s` (high speed); self-centering rate is `9.2 / s` when input is released.
- Ackermann yaw rate `(vFwd / wheelbase) * tan(steerRad)` is bounded to `±min(88.0 deg/s, deg(maxCorneringLatAccel * surfaceGrip / max(|vFwd|, 1.0)))` and damped at `9.5 / s`.

### Leaning & Motorcycle Balance
- Physical centripetal lean target:
  ```text
  speedBlend = clamp((|vFwd| - 0.6) / 3.0, 0, 1)
  maxLean    = 32.0 * (0.72 + 0.28 * surfaceGrip)
  targetLean = clamp(-deg(atan((vFwd * yawRateRad) / 9.81)) * speedBlend, -maxLean, +maxLean)
  ```
- Critically-damped 2nd-order roll balance integration:
  ```text
  omegaN    = sqrt(46.0)
  leanAccel = 46.0 * (targetLean - leanDeg) - (2 * 0.92 * omegaN) * leanRateDegPerSec
  leanRate  = clamp(leanRate + leanAccel * dt, -140.0, 140.0)
  leanDeg   = clamp(leanDeg + leanRate * dt, -maxLean, +maxLean)
  ```
- Upright at standstill (`|vFwd| < 0.6 m/s`), zero overshoot or wobble during corner transitions, and smooth pitch transfer clamped to `[-3.4°, +4.6°]`.

---

## 3. Cross-Platform Reuse Notes (Godot 4 — Linux & Windows)

1. Load `motorcycle_physics_spec.json` via `FileAccess.open()` + `JSON.parse_string()` in the shared Godot motorcycle controller (`CharacterBody3D` or custom `RigidBody3D` bike script).
2. Run physics inside `_physics_process(delta)` at a fixed `60 Hz` tick (`physics/common/physics_ticks_per_second = 60`), matching Android `VehiclePhysicsSystem.FIXED_DT = 1/60`.
3. Map Android `+Z` forward to Godot `-Z` (`-global_transform.basis.z`), keep yaw counter-clockwise around `+Y`, and apply `leanDeg` to the visual bike chassis & rider pivot around the forward axis so left turns lean left.
4. Reuse the exact `targetBenchmarks` block in Godot automated scene tests to guarantee identical handling feel across Android, Linux, and Windows builds.
