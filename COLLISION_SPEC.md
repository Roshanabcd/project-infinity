# Project Infinity: Open World — Cross-Platform Player-to-Vehicle Collision Specification

**Spec ID:** `player_vehicle_collision_v1`  
**Introduced:** `PHASE-3.3.4-R1`  
**Canonical Data File:** `app/src/main/assets/specs/vehicle_collision_specs.json`  
**Applies To:**
- **Android (Native Kotlin / OpenGL ES 3.0):** `PhysicsSystem`, `VehicleCollisionSpecs`, `PlayerController`, `VehicleController`, `GameManager`
- **Linux Desktop (Godot 4.x):** `CharacterBody3D` player + `VehicleBody3D` / `StaticBody3D` vehicle `CollisionShape3D` (`BoxShape3D`)
- **Windows Desktop (Godot 4.x):** Identical Godot 4.x scene/resource mapping as Linux

---

## 1. Shared Coordinate Frame & Units

- **Units:** 1 unit = 1 meter (`m`).
- **Up Axis:** `+Y` (`minY = 0.0` rests at tire-ground contact).
- **Vehicle Local Axes (Android & Shared GLB Origin):**
  - Local `+Z` = Vehicle front (bumper forward).
  - Local `+X` = Driver/left side.
  - Yaw `0°` points along world `+Z`:
    - `forwardXZ = (sin(yaw), cos(yaw))`
    - `leftXZ    = (cos(yaw), -sin(yaw))`
- **Godot 4.x Mapping (Linux & Windows):**
  - Godot nodes natively treat `-Z` as forward. When importing the shared GLBs (`models/vehicles/vehicle_*.glb`) into Godot:
    - If the GLB root is kept unrotated (mesh faces `+Z`), create a `BoxShape3D` with:
      - `size = Vector3(2.0 * halfWidth, height, 2.0 * halfLength)`
      - `position = Vector3(0.0, minY + height * 0.5, centerZ)`
    - If the imported mesh is rotated `180°` around `Y` so the vehicle faces Godot `-Z`, negate `centerZ`:
      - `position = Vector3(0.0, minY + height * 0.5, -centerZ)`

---

## 2. Canonical Vehicle Collision Dimensions (All 8 Models)

All dimensions are measured directly against the actual 3D GLB chassis, wheel, and front/rear bumper vertex bounds so that neither bumpers nor wheel arches can be penetrated, while thin side-mirror stalks do not create invisible force-fields beside doors.

| Vehicle ID | GLB Asset | Half-Width (`X`) | Half-Length (`Z`) | Height (`Y`) | Center `Z` Offset | Godot `BoxShape3D.size` (`m`) | Exit Side (`m`) | Exit End (`m`) |
| --- | --- | ---: | ---: | ---: | ---: | --- | ---: | ---: |
| `sports_car` | `vehicle_sports_car.glb` | 0.99 | 2.31 | 1.26 | +0.023 | `(1.98, 1.26, 4.62)` | 1.83 | 3.25 |
| `luxury_sedan` | `vehicle_luxury_sedan.glb` | 0.97 | 2.46 | 1.46 | +0.032 | `(1.94, 1.46, 4.92)` | 1.81 | 3.40 |
| `compact_hatchback` | `vehicle_compact_hatchback.glb` | 0.89 | 1.95 | 1.48 | +0.023 | `(1.78, 1.48, 3.90)` | 1.73 | 2.90 |
| `suv` | `vehicle_suv.glb` | 1.04 | 2.43 | 1.91 | +0.022 | `(2.08, 1.91, 4.86)` | 1.88 | 3.38 |
| `pickup_truck` | `vehicle_pickup_truck.glb` | 1.06 | 2.67 | 1.88 | +0.022 | `(2.12, 1.88, 5.34)` | 1.90 | 3.62 |
| `delivery_van` | `vehicle_delivery_van.glb` | 1.04 | 2.64 | 2.26 | -0.028 | `(2.08, 2.26, 5.28)` | 1.88 | 3.60 |
| `motorcycle` | `vehicle_motorcycle.glb` | 0.42 | 1.08 | 1.20 | 0.000 | `(0.84, 1.20, 2.16)` | 1.27 | 2.13 |
| `bicycle` | `vehicle_bicycle.glb` | 0.34 | 0.94 | 1.06 | 0.000 | `(0.68, 1.06, 1.88)` | 1.19 | 1.98 |

---

## 3. Shared Player Collision & Anti-Tunneling Requirements

1. **Player Footprint:**
   - Horizontal collision radius: `0.38 m`.
   - Standing height: `1.78 m`; crouching height: `1.18 m`.
   - In Godot: `CapsuleShape3D(radius = 0.38, height = 1.78)` (or `1.18` when crouching).
2. **All On-Foot Movement States Blocked:**
   - **Walking**, **sprinting**, **crouching**, and **jumping** MUST collide against every active parked and traffic vehicle OBB.
   - Horizontal movement MUST sub-step whenever single-frame horizontal displacement exceeds `0.17 m` (`<= 0.45 * playerRadius`) — or use continuous sweep (`move_and_slide` / safe margin in Godot) — so sprinting (`8.4 m/s`) at `20–30 FPS` (`dt <= 0.05 s`, displacement `0.42 m`) cannot tunnel across narrow two-wheelers (`bicycle` width `0.68 m`, `motorcycle` width `0.84 m`).
3. **Jump & Roof Behavior (No Cabin Penetration):**
   - **Tall vehicles** (`suv` `1.91 m`, `pickup_truck` `1.88 m`, `delivery_van` `2.26 m`) exceed the player's standing jump apex (`~1.49 m`) and MUST block horizontally throughout the entire jump arc.
   - **Lower vehicles** (`sports_car`, `luxury_sedan`, `compact_hatchback`, `motorcycle`, `bicycle`) MUST block horizontally whenever `playerFootY < vehicleTopY - 0.18 m`, and support the player cleanly **on top of the roof** (`floorY = max(floorY, vehicleTopY)`) only when the player clears the top surface (`prevFootY >= vehicleTopY - 0.18 m`).
   - Vehicle bodies MUST NEVER trigger pedestrian stair step-up (`MAX_STEP_UP = 0.34 m`).
4. **Intentional Vehicle Entry & Exit Preservation:**
   - **Interact Range:** `4.60 m` from vehicle center (exceeds largest bumper + player radius `2.67 + 0.38 = 3.05 m`), so standing right against any vehicle's collision boundary always activates the Enter prompt.
   - **Transition Exclusion:** During `OPENING_DOOR`, `ENTERING`, `SEATED`, and `EXITING` states, player-vs-vehicle collision MUST be suspended for the occupied vehicle (in Godot: disable the player's collision mask bit for the `Vehicles` physics layer while seated/transitioning, then re-enable immediately after safe exit placement).
   - **Safe Exit Placement:** Exit candidate points MUST use at least `exitSideClearance` (driver/passenger doors) or `exitEndClearance` (front/rear fallback) and MUST verify zero overlap against static world geometry, the exited vehicle OBB, AND all other nearby parked/traffic vehicle OBBs.
5. **Save/Spawn Recovery:**
   - On loading an on-foot save, if the saved coordinates overlap a parked vehicle OBB, resolve the player cleanly outside the nearest OBB face before starting simulation so legacy saves never trap the player inside a vehicle.

---

## 4. Verification Invariants (Cross-Platform Test Checklist)

Any engine implementing this spec (Android, Linux Godot, Windows Godot) must pass these automated checks:
1. All 8 vehicle specs exist in `vehicle_collision_specs.json` and match runtime collider bounds (`tolerance < 1e-4 m`).
2. Each vehicle's runtime OBB fully encloses its GLB body, wheels, and bumpers.
3. Walking, sprinting (`dt = 0.05 s`), crouching, and jumping from `+X/-X/+Z/-Z` and diagonal yaw angles (`0°`, `45°`, `90°`, `135°`, `225°`) never allow the player's horizontal cylinder center to enter the inflated OBB (`abs(localX) < halfWidth + radius` AND `abs(localZ - centerZ) < halfLength + radius` while `footY < topY - 0.18 m`).
4. Entry succeeds from the collision boundary of every vehicle class; exit places the player outside every nearby vehicle OBB.
