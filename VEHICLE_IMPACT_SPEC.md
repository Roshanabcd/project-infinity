# Project Infinity — Cross-Platform Vehicle-to-Vehicle Collision & Impact Specification

**Revision:** `PHASE-3.3.4-R3`
**Spec ID:** `vehicle_to_vehicle_impact_v1` (Schema `v1`)
**Machine-Readable Source:** `app/src/main/assets/specs/vehicle_impact_specs.json`
**Companion Hull Dimensions:** `app/src/main/assets/specs/vehicle_collision_specs.json` (`COLLISION_SPEC.md`)
**Target Platforms:** Android (Kotlin / OpenGL ES 3.0), Linux (Godot 4), Windows (Godot 4)

---

## 1. Root-Cause Diagnosis (Pre-Repair Defects)

Code inspection across `VehiclePhysicsSystem.kt`, `TrafficVehicleController.kt`, and `VehicleDamageSystem.kt` identified seven defects in vehicle-to-vehicle collisions:

1. **Center-Circle Approximation Instead of Oriented Bounding Boxes:** `VehiclePhysicsSystem` previously tested `(cat.halfWidth + other.category.halfWidth) * 1.12f` around vehicle pivots. For two `LUXURY_SEDAN` hulls (`halfLength = 2.46 m`), true bumper-to-bumper separation is `4.92 m`, whereas the circle check fired at `2.15 m` — allowing **2.77 m of hood/trunk interpenetration** before contact triggered (`3.01 m` for `PICKUP_TRUCK`, `2.95 m` for `DELIVERY_VAN`), and missing front/rear quarter T-bones completely.
2. **High-Speed Tunneling:** Fixed `1..2` sub-steps per frame moved a `210 km/h` (`58.3 m/s`) Sports Car up to `1.46 m` per sub-step at `20 FPS` (`dt = 0.05 s`), allowing it to tunnel cleanly past a `0.68 m`-wide Bicycle or `0.84 m`-wide Motorcycle.
3. **Direction- and Mass-Blind Velocity Damping:** Impacts multiplied `vFwd *= dampFactor` regardless of collision angle (treating shallow sideswipes like head-on walls) and ignored mass ratios between heavy trucks/vans (`2480–2720 kg`) and light hatchbacks/two-wheelers (`92–1140 kg`).
4. **Unsynced Local Kinematics & Missing Parked Damage:** Low-speed impacts (`< 2.5 m/s`) skipped separation on the struck vehicle; struck vehicles' `forwardSpeedMps` / `lateralSpeedMps` were left stale relative to `velocity`; and struck parked vehicles received zero damage.
5. **Post-Impact Traffic Lane Pullback:** NEAR-LOD autonomous traffic ran a post-physics lane-centering `lerp` even on collision frames, pulling a collided traffic car straight back into the player's chassis.
6. **Unseparated Kinematic Traffic:** Intersection-turning and MEDIUM/FAR-LOD traffic vehicles overwrote `v.position` directly without OBB separation against player, parked, or other traffic vehicles.
7. **Direction-Unaware Vehicle Damage:** `VehicleDamageSystem.applyImpact` did not weight vehicle-to-vehicle damage by impact direction (head-on vs T-bone vs sideswipe) or opposing vehicle mass.

---

## 2. Canonical Hull & Impact Profiles (All 8 Categories)

Hull dimensions inherit 1:1 from `vehicle_collision_specs.json` (Phase 3.3.4-R1). Masses match `VehicleCategory` and `motorcycle_physics_spec.json` (Phase 3.3.4-R2).

| Vehicle ID | Display Name | Mass (kg) | Half-Width (m) | Half-Length (m) | Height (m) | Center Z (m) | Structural Toughness | Max Speed (km/h) |
|---|---|---:|---:|---:|---:|---:|---:|---:|
| `sports_car` | Veloce Apex GT | 1380 | 0.99 | 2.31 | 1.26 | +0.023 | 0.94 | 210 |
| `luxury_sedan` | Aurelia Sovereign | 1760 | 0.97 | 2.46 | 1.46 | +0.032 | 1.02 | 178 |
| `compact_hatchback` | Kova Pulse | 1140 | 0.89 | 1.95 | 1.48 | +0.023 | 0.92 | 142 |
| `suv` | Titan Ridge X | 2180 | 1.04 | 2.43 | 1.91 | +0.022 | 1.14 | 156 |
| `pickup_truck` | Bramwell Hauler | 2480 | 1.06 | 2.67 | 1.88 | +0.022 | 1.20 | 145 |
| `delivery_van` | Metro Cargo V8 | 2720 | 1.04 | 2.64 | 2.26 | -0.028 | 1.22 | 124 |
| `motorcycle` | Strada Volt 900 | 285 | 0.42 | 1.08 | 1.20 | 0.000 | 0.78 | 162 |
| `bicycle` | Veloce Trail 21 | 92 | 0.34 | 0.94 | 1.06 | 0.000 | 0.72 | 36 |

---

## 3. Collision Detection & Anti-Tunneling Rules

### 3.1 Dynamic Travel-Distance Sub-Stepping
Before integrating a vehicle over frame delta `dt` (clamped `<= 0.05 s`):
```text
travelMeters = max(|forwardSpeedMps|, |velocityXZ|) * dt
distSubSteps = ceil(travelMeters / 0.30)
timeSubSteps = (dt > 0.022) ? 2 : 1
subSteps     = clamp(max(timeSubSteps, distSubSteps), 1, 10)
```
At `210 km/h` (`58.33 m/s`) and worst-case `20 FPS` (`dt = 0.05 s`), `travelMeters = 2.92 m` -> `10` sub-steps (`0.29 m` per sub-step), strictly smaller than the narrowest vehicle (`bicycle` width `0.68 m`, `motorcycle` width `0.84 m`), eliminating high-speed tunneling.

### 3.2 2D Separating Axis Theorem (SAT) OBB-vs-OBB
1. **Broadphase:** Reject immediately if `distSq > (rA + rB + 0.05)^2`, where `r = sqrt(halfWidth^2 + halfLength^2)`.
2. **Vertical Clearance:** Reject if `a.maxY + 0.15 < b.minY` or `b.maxY + 0.15 < a.minY` (supports highway overpasses/bridges).
3. **4 Separating Axes:** Test `a.localX`, `a.localZ`, `b.localX`, `b.localZ`.
4. **Minimum Translation Vector (MTV):** Select minimum positive overlap `penetration` and orient normal `n` from `B -> A`.
5. **Contact Point Estimation:** Intersect both OBBs' tangent intervals along `t = (-nz, nx)` and take the overlap midpoint along `t` and face midpoint along `n`. This yields **zero spurious yaw torque** on dead-center head-on/rear-end hits while producing authentic corner/T-bone deflection on offset strikes.
6. **Multi-Vehicle Pile-Up Iterations:** Run up to `3` pairwise separation/impulse passes per sub-step so chain collisions (e.g., player hits parked car A into parked car B) resolve cleanly without residual overlap.

---

## 4. Momentum Transfer, Restitution, Friction & Yaw Deflection

### 4.1 Effective Mass & Positional Separation
- Stationary, unoccupied parked vehicles with handbrake engaged use `effectiveMass = massKg * 1.35` so light taps feel planted while real impacts still move them proportionally.
- Positional separation splits `correction = penetration + 0.012 m` (when `penetration > 0.005 m`) by inverse mass ratio `wA = invMassA / (invMassA + invMassB)`, `wB = invMassB / (invMassA + invMassB)`. If one vehicle is clamped by a world boundary, the remaining separation transfers to the other vehicle.

### 4.2 Speed-Adaptive Inelastic Impulse (Anti-Bounce)
Only applied when approaching (`vRelN = (vA - vB) · n < 0`, `closingSpeed = -vRelN`):
- **Restitution `e`:**
  - `closingSpeed <= 3.0 m/s`: `e = 0.04` (low-speed bumps settle without bouncing)
  - `3.0..12.0 m/s`: linear blend `0.04 -> 0.14`
  - `12.0..24.0 m/s`: linear blend `0.14 -> 0.18`
  - `>= 24.0 m/s`: capped at `0.18` (strictly inelastic chassis deformation; never rubbery bouncing)
- **Normal Impulse:**
  `j = clamp(-(1 + e) * vRelN / (invMassA + invMassB), 0, maxImpulseDeltaV / max(invMassA, invMassB))`
  where `maxImpulseDeltaV = 28.0 m/s`.
- **Tangential Scraping Friction (`mu = 0.28`):**
  `jT = clamp(-vRelT / (invMassA + invMassB), -mu * j, mu * j)`
- **Velocity Sync:** Apply `ΔvA = +(j*n + jT*t) * invMassA` and `ΔvB = -(j*n + jT*t) * invMassB`, clamp post-impact speeds safely (`<= max(category.maxSpeedMps * 1.08, 45.0)`), and re-project BOTH vehicles' `forwardSpeedMps` and `lateralSpeedMps` onto their respective headings.
- **Off-Center Yaw Deflection:**
  Planar box inertia `I = (1/3) * mass * (halfWidth^2 + halfLength^2)`.
  `ΔyawRateDeg = deg((rZ * Jx - rX * Jz) / I) * 0.55`, clamped to `±85 deg/s`.

---

## 5. Direction- & Mass-Weighted Damage Model

| Direction | Geometric Condition | Damage Multiplier |
|---|---|---:|
| `HEAD_ON` | `|fwdA·n| >= 0.65`, `|fwdB·n| >= 0.65`, `fwdA·fwdB < -0.35` | `1.25x` |
| `T_BONE` | One hull axial (`>= 0.65`), other hull broadside (`< 0.45`) | `1.15x` |
| `REAR_END` | `|fwdA·n| >= 0.65`, `|fwdB·n| >= 0.65`, `fwdA·fwdB >= -0.35` | `1.00x` |
| `OBLIQUE` | Angled corner contact | `0.90x` |
| `SIDESWIPE` | Both hulls broadside (`|fwdA·n| < 0.45`, `|fwdB·n| < 0.45`) | `0.55x` |

For `closingSpeed >= 3.0 m/s`:
```text
massRatioFactor = clamp(((2 * otherMassKg) / (selfMassKg + otherMassKg)) ^ 0.65, 0.40, 1.85)
damage = clamp((closingSpeed - 3.0) * 2.35 * directionMultiplier * massRatioFactor / structuralToughness, 1.2, 42.0)
```
Contacts below `3.0 m/s` (`~10.8 km/h`) deal **zero damage** while still separating cleanly.

---

## 6. Cross-Platform Reuse Guide (Android, Linux Godot, Windows Godot)

1. **Android (`InfinityEngine`):** Implemented in `com.example.game.physics.VehicleToVehicleCollisionSolver`, integrated into `VehiclePhysicsSystem`, `VehicleDamageSystem`, `VehicleManager`, and `TrafficVehicleController`.
2. **Linux & Windows (Godot 4):**
   - Load `vehicle_impact_specs.json` at startup via `FileAccess.open` + `JSON.parse_string`.
   - Assign each `VehicleBody3D` / `RigidBody3D` a `BoxShape3D` with `size = Vector3(halfWidth * 2, height, halfLength * 2)`, offset `position = Vector3(0, height * 0.5, -centerZ)` (negating `centerZ` for Godot's `-Z` forward axis), and `mass = massKg`.
   - Enable `continuous_cd = true` (CCD) or run `physics/common/physics_ticks_per_second = 60` with `maxDisplacementPerSubStepMeters = 0.30` swept-cast guards for high-speed vehicles.
   - Attach a `PhysicsMaterial` with `bounce = 0.12` (or compute speed-adaptive restitution `0.04..0.18` inside `_integrate_forces`) and `friction = 0.28`.
   - Clamp angular velocity Y to `deg_to_rad(85.0)` inside `_integrate_forces` and compute damage using the exact Section 5 formula from contact normal, relative velocity, and both bodies' masses so Android, Linux, and Windows deliver identical crash survivability and feel.
