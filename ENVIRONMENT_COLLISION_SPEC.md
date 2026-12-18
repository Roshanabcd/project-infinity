# Project Infinity — Portable Environment Collision Specification (Phase 3.3.4-R9)

**Spec ID:** `vehicle_environment_collision_v1`  
**Schema Version:** `1`  
**Revision:** `PHASE-3.3.4-R9`  
**Canonical Data File:** `app/src/main/assets/specs/environment_collision_specs.json`  
**Android Runtime Mirror:** `app/src/main/java/com/example/game/physics/EnvironmentCollisionSpec.kt` & `VehicleEnvironmentCollisionSolver.kt`  
**Target Runtimes:** Android (`InfinityEngine`), Linux (`Godot 4`), Windows (`Godot 4`)

---

## 1. Purpose & Diagnosed Field Defect

During physical testing on **Realme 12X 5G**, the starter **Motorcycle** passed directly into the Sunset District sidewalk trash bin (`sun_prop_1_bin`), and audit of the vehicle-to-environment pipeline revealed five root causes:

1. **Missing Solid Colliders on Street Props:** Sidewalk trash bins (`*_bin`), fire hydrants (`*_hydrant`), civic flagpoles (`*_pole`), countryside trail mileposts (`*_post_*`), hospital canopy columns (`hosp_canopy_col_*`), playground slide (`pg_slide`), and the scenic overlook telescope (`overlook_scope`) had visual geometry without `solid = true` entries in `solidColliders`. Additionally, starter motorcycle `veh_sunset_spawn_moto` spawned at `(13.8, 13.5)` facing `210°`, placing its front wheel directly inside `sun_prop_1_bin` at `(13.2, 12.5)`.
2. **Legacy Dual-Sphere Approximation:** `VehiclePhysicsSystem` approximated every vehicle against static world AABBs using two spheres at `±halfLength * 0.48` with radius `0.58 m` (two-wheelers) or `halfWidth * 0.96` (four-wheelers), leaving bumper overhangs and waist gaps on long vehicles (Pickup Truck, Delivery Van, Sedan, SUV) while inflating two-wheelers laterally by `+38%` to `+70%`.
3. **High Vertical Skip Threshold (`0.38 m`):** Static AABBs with `maxY <= vehicleY + 0.38 m` were skipped, allowing vehicles to drive over low raised stone walls, planters, and curb-level obstacles.
4. **Non-Iterative Additive Push & Angle-Blind Velocity Damping:** Summing pushes across adjacent colliders caused corner overshoot/bounce; inside-AABB fallback pushed along `-forward * 0.25 m` (which can drive a reversing/sideways vehicle deeper inside); and multiplying `vFwd *= dampFactor` regardless of contact normal retained inward velocity on head-on impacts while over-damping glancing wall scrapes.
5. **Over-Permissive Support Step-Up (`0.75 m` + `0.25 m` = `1.0 m`):** Could snap vehicles vertically onto tall stairs/ledges or under-bridge ramp edges, while `0.30 m` sub-steps could tunnel thin `0.30 m` poles at high speed.

---

## 2. Engine-Independent Solver Contract

### 2.1 Anti-Tunneling Sub-Stepping
- `maxDisplacementPerSubStepMeters = 0.22` (strictly narrower than the smallest `0.28 m`–`0.30 m` solid poles and `0.46 m` trash bins).
- `steps = clamp(ceil(speedMps * frameDt / 0.22), 1, 14)`.
- Frame delta clamped to `maxFrameDtSeconds = 0.05` (20 FPS floor).

### 2.2 Exact 2D SAT OBB-vs-AABB Static Resolution
- Every vehicle uses its exact canonical yaw-oriented bounding box (`OrientedBoxCollider`) from `vehicle_collision_specs.json` across all 8 vehicle categories (`SPORTS_CAR`, `LUXURY_SEDAN`, `COMPACT_HATCHBACK`, `SUV`, `PICKUP_TRUCK`, `DELIVERY_VAN`, `MOTORCYCLE`, `BICYCLE`).
- Vertical overlap check blocks any solid collider overlapping `[vehicleY + lowObstacleBlockMinHeightMeters, vehicleY + vehicleHeight]` where `lowObstacleBlockMinHeightMeters = 0.24 m`:
  - Drivable curbs (`<= 0.22 m` urban sidewalks & boardwalks) remain smoothly climbable.
  - Raised stone planters (`0.26 m`), roundabout curbs (`0.32 m`), benches (`0.52 m`), fire hydrants (`0.84 m`), trash bins (`0.96 m`), poles, trees, fences, bridge guardrails, and buildings strictly block every vehicle.
- Up to `maxSolverIterations = 4` sequential deepest-penetration MTV projections per sub-step (separating along the minimum-overlap SAT axis among the 2 world axes `X/Z` and the 2 vehicle local axes `left/forward`).
- After vehicle-to-vehicle pairwise separation, run up to `postVehicleCollisionReclampIterations = 2` positional-only static re-clamp iterations so another vehicle can never push a vehicle into a building, wall, or prop.

### 2.3 Physically Coherent Impact Response & Damage
- Decompose world XZ velocity into contact normal (`vn = vx * nx + vz * nz`) and wall tangent (`vt = -vx * nz + vz * nx`).
- When approaching (`vn < 0`):
  - **Inelastic anti-bounce normal rebound:** `restitution` smoothly interpolates `0.04` (`<= 5 m/s`) -> `0.08` (`5..15 m/s`) -> `0.12` (`>= 15 m/s`), scaled by per-category `staticRestitutionScale`.
  - **Coulomb wall-sliding friction:** Tangent speed is damped by `min(wallSlideFriction * (1 + e) * |vn|, |vt|)`, allowing smooth sliding along walls and bridge guardrails without sticking or pinballing.
  - **Bounded off-center yaw deflection:** Cross-product lever arm from vehicle center to contact point injects a bounded yaw-rate impulse capped at `maxStaticYawImpulseDegPerSec = 48 deg/s * staticYawDeflectionScale`, suppressed below `minYawDeflectionSpeedMps = 1.6 m/s`, and arms `postStaticCollisionStabilizeSec = 0.65 s` of R8 yaw stabilization.
  - **Direction-weighted static damage speed:** `effectiveDamageSpeed = |vn| * lerp(glancingDamageMinWeight, 1.0, |vn| / max(speed, 1e-4))` fed into `VehicleDamageSystem.applyImpact()` (threshold `4.2 m/s`, `0.25 s` damage cooldown), ensuring gentle scrapes cause zero damage while genuine crashes apply realistic speed/mass-scaled damage and engine failure.

### 2.4 Terrain, Slopes, Bridges & Curbs
- **Walkable curbs:** `curbMaxStepUpMeters = 0.24` (urban `0.14 m` sidewalks and `0.22 m` boardwalks climb smoothly without snapping onto `0.65 m` steps or `1.05 m` loading docks).
- **Elevated bridges:** `bridgeRampMaxStepUpMeters = 0.42` with `bridgeDeckFollowMarginMeters = 0.35`, preventing under-bridge deck snaps while keeping ramp transitions seamless.
- **Anti-sinking:** Chassis support Y is strictly clamped `>= avgGroundY` (`maxWheelGroundPenetrationMeters = 0.0`).
- **Curb spike clamping:** Per-wheel height delta for pitch/roll calculation clamped to `±0.32 m`.

---

## 3. Solid World Prop Classification (13 Classes)

All 13 solid prop classes in `environment_collision_specs.json` MUST register accurate `AABB` (Android) / `StaticBody3D + CollisionShape3D` (Godot 4) bounds:
1. `building_structure`
2. `perimeter_wall_fence`
3. `tree_trunk` (trunk only; canopies non-solid)
4. `streetlight_pole` (pole only; lamp arm non-solid)
5. `traffic_light_post` (post only; overhead signal head non-solid)
6. `flagpole` (pole only; waving flag non-solid)
7. `trail_milepost`
8. `street_bench`
9. `trash_bin`
10. `fire_hydrant`
11. `bus_stop_shelter` (glass back wall + bench; overhead roof non-solid)
12. `bridge_guardrail_pier` (continuous side guardrails + under-deck piers)
13. `rock_container_prop` (boulders, containers, silos, crane legs, fuel pumps, canopy columns, playground tower/slide, fountain rim/spire, overlook telescope)

---

## 4. Godot 4 Mapping (Linux & Windows)

- Load `environment_collision_specs.json` once at startup in a shared `EnvironmentCollisionSpec` autoload.
- Assign all 13 solid prop classes to Physics Layer `1` (`WorldStatic`) with `StaticBody3D` + `BoxShape3D` / `CylinderShape3D` matching the exact ground footprint and height.
- Assign all 8 `VehicleBody3D` hulls the exact `halfWidth × height × halfLength` `BoxShape3D` from `categories` with `continuous_cd = true`, `physics_ticks_per_second = 60`, `bounce = 0.04..0.12`, and `friction = 0.24` on the `PhysicsMaterial`.
- Keep all `nonSolidVisualExclusions` (`foliage_canopy`, `bush_cluster`, `grass_clump`, `flower_bed_ornamental`, `flower_foliage`, `road_marking`, `overhead_canopy_awning`, `overhead_sign_banner`, `sidewalk_walkable_curb`) out of Physics Layer `1`.
