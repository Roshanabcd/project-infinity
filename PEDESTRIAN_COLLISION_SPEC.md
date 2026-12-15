# Project Infinity — Cross-Platform Pedestrian & NPC Collision Specification (`PHASE-3.3.4-R4`)

## 1. Purpose & Cross-Platform Reuse

This specification defines the canonical, engine-independent **NPC and pedestrian collision boundaries, character separation rules, speed/direction-based vehicle impact reactions, dynamic obstacle avoidance, and navigation recovery** for **Project Infinity: Open World**.

The machine-readable source of truth is stored in:
- `app/src/main/assets/specs/pedestrian_collision_specs.json` (`schemaVersion: 1`, `specId: "pedestrian_collision_v1"`)
- Vehicle OBB hull dimensions are referenced directly from `app/src/main/assets/specs/vehicle_collision_specs.json` (`PHASE-3.3.4-R1`).

All values use SI units (**meters**, **seconds**, **m/s**, **m/s²**, **degrees**) in a `+Y` up, `+Z` forward (yaw `0°`), `+X` left coordinate system so the **Android native OpenGL ES engine** and the **Linux / Windows Godot 4 builds** behave identically.

---

## 2. Root-Cause Diagnosis (Pre-Phase 3.3.4-R4 Defects Repaired)

Inspection of the Phase 3.3.4-R3 codebase identified five concrete NPC/pedestrian collision defects:

1. **No Hard Player-to-NPC Collision (`PhysicsSystem.kt` & `NpcController.kt`):**
   - `PhysicsSystem.moveCharacter` checked static building AABBs and Phase 3.3.4-R1 dynamic vehicle OBBs, but never checked pedestrian capsules.
   - `NpcPerceptionSystem` only applied a soft avoidance steering bias while an NPC was walking (`allowMove = true`), allowing the player to walk or sprint straight through standing, seated, conversing, or walking pedestrians.
2. **No Hard NPC-to-NPC Capsule Separation (`NpcController.kt` & `NpcManager.kt`):**
   - Crowd separation was only a soft steering vector (`* 0.65`) ignored when `allowMove = false` (crosswalk queues, waiting, reacting, conversing, or cornered crowds), causing NPCs to overlap inside each other.
3. **Vehicle-to-NPC Tunneling, Order-of-Operations Wall Clipping & Inaccurate Hulls (`NpcController.kt` & `NpcManager.kt`):**
   - Staggered LOD AI ticking (`aiTickStride` `2..6` frames for NPCs beyond `12 m`) skipped per-frame vehicle collision checks, letting fast player or autonomous traffic vehicles pass right through MID/FAR-LOD pedestrians.
   - `applyVehicleSafetyCheck` used legacy category dimensions instead of the canonical Phase 3.3.4-R1 `VehicleCollisionSpecs` OBBs (missing `centerZ` bumper offsets and vertical overpass/bridge clearance).
   - `resolveSolidBuildingSlide` ran *before* `applyVehicleSafetyCheck`, allowing vehicle push-out to shove a pedestrian straight inside an adjacent building wall without re-clamping against static solids.
   - Movement integrated in a single un-substepped step (`stepDt` up to `0.20 s`), allowing pedestrians to clip corners or narrow obstacles.
4. **Unrealistic Fixed Lateral Vehicle Impact Reactions (`NpcController.kt` & `NpcBehaviorSystem.kt`):**
   - Impact checks used scalar `abs(forwardSpeedMps)` rather than real world velocity `(vx, vz)` and always applied a fixed lateral impulse regardless of front-bumper vs. side-swipe direction.
   - During `RECOVER_IMPACT`, `stepMovement(..., allowMove = false)` immediately damped velocity *without* integrating displacement, discarding knockback motion so pedestrians froze after a teleport pop.
5. **Crude Obstacle Avoidance & Blind Stuck Recovery (`NpcController.kt` & `NpcBehaviorSystem.kt`):**
   - Parked-vehicle avoidance used an oversized circle (`max(halfW, halfL) + 1.35 m`) instead of OBB surface clearance and tangent steering.
   - `RECOVER_STUCK` blindly picked `±115°` without probing whether the escape direction was blocked by a wall or parked car.

---

## 3. Canonical Capsule Geometry & Sub-Stepping

| Parameter | Value | Purpose |
| :--- | ---: | :--- |
| `pedestrianRadiusMeters` | `0.36 m` | NPC vertical capsule radius |
| `playerRadiusMeters` | `0.38 m` | Player vertical capsule radius (matches `COLLISION_SPEC.md`) |
| `pedestrianHeightMeters` | `1.76 m` | NPC vertical capsule height |
| `playerStandHeightMeters` | `1.78 m` | Player standing capsule height |
| `playerCrouchHeightMeters` | `1.18 m` | Player crouching capsule height |
| `maxStepUpMeters` | `0.34 m` | Maximum curb/step height (never applied to vehicle hulls or walls) |
| `maxHorizontalSubStepMeters` | `0.16 m` | Maximum single horizontal displacement per sub-step (prevents corner/wall tunneling) |
| `maxSubStepsPerFrame` | `6` | Hard cap on movement sub-steps per pedestrian update |
| `solidWallPaddingMeters` | `0.006 m` | Skin clearance outside static building/wall/prop AABBs |
| `solidResolutionPasses` | `2` | Multi-pass AABB push-out for clean L-corner sliding |

### Static Solid Resolution Order (Invariant)
Every pedestrian horizontal sub-step and every vehicle or crowd separation push **MUST** finish with a static solid AABB + world perimeter + deep-water clamp pass so neither vehicles nor neighboring characters can ever push a pedestrian through a wall, building, or into deep water.

---

## 4. Hard Character Separation & O(1) Spatial Hash Grid

| Parameter | Value | Purpose |
| :--- | ---: | :--- |
| `crowdSpatialCellSizeMeters` | `4.0 m` | Uniform XZ grid cell size for O(1) crowded-environment neighbor lookup |
| `minNpcNpcSeparationMeters` | `0.72 m` | `2 × 0.36 m` minimum center-to-center XZ distance between two NPCs |
| `minPlayerNpcSeparationMeters` | `0.74 m` | `0.38 + 0.36 m` minimum center-to-center XZ distance between player and NPC |
| `separationPaddingMeters` | `0.01 m` | Anti-jitter skin margin applied during overlap push-out |
| `maxSeparationIterations` | `3` | Multi-pass Gauss-Seidel separation passes per frame for dense crowds |
| `playerVsNpcPushRatioPlayer` | `0.45` | Share of overlap resolved by moving the player against a free-standing/walking NPC |
| `playerVsNpcPushRatioNpc` | `0.55` | Share of overlap resolved by gently shifting the free-standing/walking NPC |
| `playerVsAnchoredNpcPushRatioPlayer` | `1.00` | Seated, conversing, or wall-pinned NPCs act as solid anchors; player slides around cleanly |
| `verticalOverlapToleranceMeters` | `0.10 m` | Capsules whose Y spans do not overlap (e.g., overpass vs. road below) do not collide |

### Scalability Guarantee for Crowded Environments
- All active NPCs (`<= 56` pooled slots on mobile, extensible to `200+` on desktop) are inserted into a zero-allocation `4.0 m` XZ spatial hash grid once per frame.
- Each NPC checks only its `3×3` neighboring cells (`<= 12 m × 12 m`), avoiding `O(N²)` scans and keeping crowded plaza collision resolution linear `O(N)`.

---

## 5. Vehicle-to-Pedestrian Collision, Anti-Tunneling & Impact Physics

### 5.1 Accurate OBB Hull & Continuous Sweep Anti-Tunneling
- Every active vehicle (player-controlled, parked, and autonomous traffic) uses its canonical Phase 3.3.4-R1 `OrientedBoxCollider` (`halfWidth`, `halfLength`, `height`, `centerZ`, `yawDeg`) expanded horizontally by `pedestrianRadiusMeters + vehicleClearancePaddingMeters` (`0.36 + 0.06 = 0.42 m`).
- Vertical overlap is checked with `verticalClearanceMarginMeters = 0.15 m` so vehicles on bridges/overpasses never collide with pedestrians below (and vice versa).
- **Per-Frame Execution (LOD-Independent):** Vehicle-to-NPC collision runs **every frame** for all active NPCs within broadphase reach of any vehicle, regardless of `aiTickStride`.
- **Swept Anti-Tunneling:** When a vehicle's XZ speed `>= 5.0 m/s`, the solver sweeps the vehicle OBB backward along its frame displacement `(-vx * dt, -vz * dt)` in sub-steps of at most `0.45 m` (up to `8` sub-steps) so a `210 km/h` (`58.3 m/s`) sports car at `20 FPS` (`dt = 0.05 s`) cannot skip over a `0.72 m`-diameter pedestrian.

### 5.2 Speed- & Direction-Dependent Non-Graphic Impact Tiers

Let `v_rel = v_vehicle_xz - v_npc_xz` and let `n` be the unit horizontal contact normal pointing from the vehicle surface toward the pedestrian. Let `impactSpeed = max(dot(v_rel, n), |v_vehicle_xz| * 0.65)`.

| Tier | Trigger Speed (`impactSpeed`) | Behavior State | Knockback Speed (`m/s`) | Recovery Duration |
| :--- | :--- | :--- | :--- | :--- |
| `NONE` | `< 0.6 m/s` (`< 2.2 km/h`, parked/stopped) | Solid slide only (no reaction) | `0.0 m/s` | `0.0 s` |
| `GLANCING_BRUSH` | `0.6 .. < 2.2 m/s` (`2.2 – 7.9 km/h`) | `REACT_VEHICLE` (step back & look) | `0.0 m/s` (position push-out only) | `1.15 s` |
| `LOW_SPEED_BUMP` | `2.2 .. < 6.5 m/s` (`7.9 – 23.4 km/h`) | `RECOVER_IMPACT` (brief controlled stumble) | `2.0 – 3.6 m/s` | `0.85 – 1.15 s` |
| `MEDIUM_IMPACT` | `6.5 .. < 12.0 m/s` (`23.4 – 43.2 km/h`) | `RECOVER_IMPACT` (directional slide & recover) | `3.6 – 5.8 m/s` | `1.20 – 1.55 s` |
| `HIGH_IMPACT` | `>= 12.0 m/s` (`>= 43.2 km/h`) | `RECOVER_IMPACT` (capped non-graphic knockback) | `5.8 – 7.6 m/s` (hard cap `7.6 m/s`) | `1.60 – 2.05 s` |

### 5.3 Directional Deflection & Grounded Deceleration
- **Direction Vector:** Blends the vehicle's outward contact normal (`n`) with the vehicle's actual velocity direction (`v_hat`) and lateral clearance bias (`lateralDeflectionBias = 0.68`, `forwardMomentumTransferRatio = 0.42`):
  - **Front/Rear Bumper Hit:** Deflects diagonally forward-and-sideways so the pedestrian clears the hood/bumper naturally instead of staying trapped in front of the vehicle.
  - **Side Swipe:** Deflects predominantly sideways along the lateral normal with a slight forward graze.
- **Grounded Knockback Integration:** During `RECOVER_IMPACT`, `knockbackVx/Vz` is actively integrated via sub-stepped movement with static-wall, vehicle-OBB, and deep-water clamping, decelerating smoothly at `knockbackFrictionDecelMps2 = 10.5 m/s²` to zero before transitioning to `FLEE_DANGER`.
- **Two-Wheeler Feedback:** Bicycles and motorcycles apply gentle speed retention (`0.88`) upon a `LOW_SPEED_BUMP+` pedestrian contact (no physics explosion).

---

## 6. Dynamic Obstacle Avoidance & Navigation Recovery

| Parameter | Value | Purpose |
| :--- | ---: | :--- |
| `vehicleAvoidanceMarginMeters` | `0.95 m` | Distance outside vehicle OBB surface where tangent steering begins |
| `vehicleAvoidanceStrength` | `2.15` | Smooth lateral tangent deflection weight around parked/slow vehicles |
| `movingVehicleLookaheadSec` | `1.45 s` | Predictive lead along moving vehicle velocity vector |
| `wallAvoidanceProbeMeters` | `0.85 m` | Short forward/diagonal feeler distance to steer cleanly around building corners |
| `wallAvoidanceStrength` | `1.45` | Steering bias away from looming wall corners |
| `stuckProgressThresholdMeters` | `0.55 m` | Minimum displacement required to reset stuck timer |
| `stuckTimeoutSec` | `2.20 s` | Elapsed blocked time before entering `RECOVER_STUCK` |
| `maxStuckRecoveryAttemptsBeforeRelocate` | `3` | Relocate to nearest safe unobstructed sidewalk node if still trapped after 3 attempts |

### Smart `RECOVER_STUCK` Escape
Instead of blindly turning `±115°`, the controller probes 6 candidate escape headings (`+60°, -60°, +110°, -110°, +155°, -155°` relative to current yaw) against nearby building AABBs, vehicle OBBs, and deep water, selecting the first unobstructed heading. After 3 failed recovery attempts (e.g., boxed in by multiple parked cars and a wall), the NPC cleanly relocates to the nearest unobstructed sidewalk waypoint and requests a fresh A* path.

---

## 7. Implementation Guide for Linux & Windows (Godot 4)

To maintain exact behavioral parity in desktop Godot 4 builds:

1. **Load JSON Spec at Startup:** Parse `specs/pedestrian_collision_specs.json` (and `specs/vehicle_collision_specs.json`) into a shared `PedestrianCollisionConfig` resource.
2. **Pedestrian Collider Node:** Use `CharacterBody3D` with a `CapsuleShape3D` (`radius = 0.36`, `height = 1.76`, center `y = 0.88`) on **Collision Layer 4** (`bit 8`, pedestrians), colliding with **Mask = `1 | 2 | 4 | 8`** (world static + vehicles + player + pedestrians).
3. **Player Collider Node:** `CharacterBody3D` with `CapsuleShape3D` (`radius = 0.38`, `height = 1.78` standing / `1.18` crouching) on **Layer 3** (`bit 4`). When colliding with a pedestrian on Layer 4, apply the `0.45 / 0.55` push ratio (or `1.0 / 0.0` if pedestrian `is_anchored` is true).
4. **Crowd Avoidance:** Attach `NavigationAgent3D` with `avoidance_enabled = true`, `radius = 0.36`, `neighbor_distance = 4.0`, `max_neighbors = 10`, `time_horizon_agents = 1.2`, `time_horizon_obstacles = 1.45`.
5. **Vehicle Impact Area/Sweep:** On every `_physics_process(delta)`, query swept `PhysicsShapeQueryParameters3D` (or `VehicleBody3D` contact callbacks) using the vehicle's `vehicle_collision_specs.json` box extents and apply the exact Section 5.2 speed tier table and Section 5.3 knockback deceleration (`10.5 m/s²`), clamping via `move_and_slide()` so pedestrians never clip buildings or fall under terrain.
