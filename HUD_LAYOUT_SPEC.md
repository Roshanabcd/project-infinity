# Project Infinity: Open World — Portable Driving HUD & GPS Layout Specification (`HUD_LAYOUT_SPEC.md`)

> **Specification ID:** `driving_hud_layout_v1` · **Schema Version:** `1` · **Revision:** `PHASE-3.3.4-R10`  
> **Canonical Machine Spec:** `app/src/main/assets/specs/hud_layout_specs.json`  
> **Android Runtime Mirror:** `app/src/main/java/com/example/game/ui/DrivingHudLayoutSpec.kt` (`DrivingHudLayoutSpec.DEFAULT`)  
> **Cross-Platform Targets:** Android (`InfinityEngine` / Jetpack Compose), Linux (Godot 4), Windows (Godot 4)

---

## 1. Purpose & Diagnosed Field Defects (Realme 12X 5G)

Physical testing on **Realme 12X 5G** (landscape `20:9` display with camera cutout and navigation insets) identified driving HUD overlap and clutter issues:

1. **Top-Row GPS Banner Collision:** Placing an unconstrained `TopCenter` GPS pill inside a `Box` alongside a fixed `238 dp` Top-Left speedometer and a `324–378 dp` Top-Right utility/minimap cluster left only `92–146 dp` of center gap, causing long turn instructions (`~320+ dp`) to directly overlap the speedometer and Top-Right driving controls (Camera, Ignition, Headlights, Hazards, Recover, Pause).
2. **Vertical Crowding & Accidental `EXIT` Presses:** The `~185 dp` tall Top-Left dashboard left minimal clearance above the Virtual Steering Wheel on `340–360 dp` tall landscape screens, while placing `EXIT` directly `10 dp` above the `GAS` pedal invited accidental vehicle exits during acceleration/braking.
3. **Missing Off-Road Waypoint Distance & Minimap Readout:** Driving HUD hid waypoint distance whenever a road-graph route was absent (e.g., off-road beach/hill waypoints), and the Minimap lacked an integrated waypoint distance readout.
4. **Camera Orbit Pad Pointer Contention:** `vehicle_camera_look_pad` previously listened with `requireUnconsumed = false` and zero touch slop, risking accidental camera drift when tapping HUD controls, and hold buttons needed explicit move-consumption + disposal cleanup guards for rock-solid simultaneous multi-touch.

---

## 2. Structural Non-Overlapping Layout Architecture

All platforms implement the exact same **5-Zone Safe-Area Layout** inside `WindowInsets.safeDrawing` (Android) or `DisplayServer.get_display_safe_area()` (Godot 4 Linux/Windows):

| Zone | Anchor / Structural Rule | Contents |
|---|---|---|
| **Top-Left (`Speedometer`)** | Left slot of Top `Row` (`160–212 dp × 98–114 dp`) | High-contrast digital `KM/H`, Gear badge (+ `P` handbrake indicator), authoritative Engine Status pill (`RUNNING`/`OFF`/`DISABLED`/`PEDAL`), compact dual RPM & Health bars, and single-line Vehicle · Surface · Camera badge. |
| **Top-Center (`GPS Banner`)** | Flexible `weight(1f)` center slot (`widthIn(max = gpsMaxWidthDp)`) on landscape; full-width Tier-2 row on narrow/portrait (`< 520 dp` or `W < H`) | Turn direction icon (or bearing arrow for off-road waypoints), single-line ellipsized turn/destination text, non-truncating high-contrast amber distance badge (`340m` / `1.2km`), plus transient status toast stacked strictly within the same bounded width. |
| **Top-Right (`Utilities + Minimap`)** | Right slot of Top `Row` | Minimal 2×2 core utility cluster (`Camera`, `Pause`, `Map`, `Controls` drawer toggle) beside circular `MinimapCanvas` (`74–116 dp`) with a dedicated **Waypoint Distance / Scale Chip** (`driving_minimap_distance_chip`) anchored directly beneath the minimap. Secondary controls (`Ignition`, `Headlights`, `Hazards`, `Recover`) open cleanly in a below-row tray on tap. |
| **Mid-Left (`Safe Exit & Contextual Actions`)** | Directly beneath Top-Left Speedometer (`>= 28–50 dp` above Bottom-Left steering; completely isolated from Bottom-Right pedals) | `EXIT` vehicle pill (visually dimmed above `18 km/h` to signal speed lock) plus 1-tap contextual pills ONLY when active: `RECOVER` (when engine disabled), `IGNITION` (when engine off), or `GARAGE` (when near a garage bay). |
| **Bottom Corners (`Touch Controls` — Android only)** | Bottom-Left Steering (`Buttons`, `Virtual Wheel`, `Analog Stick`, `Tilt`) & Bottom-Right Driving Pedals (`DRIFT`, `BRAKE/REV`, `GAS/PEDAL`, plus `HORN/BELL` & optional `G-`/`G+` offset above `DRIFT`/`BRAKE`) | Every interactive button enforces `>= 48 × 48 dp` minimum touch target, `>= 10–16 dp` pedal spacing, `>= 12–18 dp` steer button spacing, independent per-pointer tracking with full move consumption, `try/finally` + `onDispose` release safety, and `requireUnconsumed = true` + `6 dp` touch slop on the background camera look pad. |

---

## 3. Responsive Screen Classes & Camera Modes

| Screen Class | Safe Width (`dp`) | Speedometer | GPS Max Width (Height / Cockpit) | Minimap | Pedals (`D / B / G`, Gap) |
|---|---|---|---|---|---|
| `PORTRAIT_FALLBACK` | `< 520` or `W < H` | `156 × 96` | `320` (`40 / 36`) *(Tier-2)* | `74` | `48 / 54 / 60`, `8 dp` |
| `COMPACT_PHONE` | `520 .. 679.9` | `160 × 98` | `240` (`40 / 36`) | `82` | `52 / 60 / 66`, `10 dp` |
| `STANDARD_PHONE` *(Realme 12X 5G)* | `680 .. 859.9` | `184 × 106` | `300` (`44 / 38`) | `94` | `56 / 66 / 72`, `12 dp` |
| `WIDE_PHONE` | `860 .. 1019.9` | `196 × 110` | `340` (`44 / 38`) | `102` | `58 / 68 / 76`, `14 dp` |
| `TABLET_DESKTOP` | `>= 1020` | `212 × 114` | `400` (`46 / 40`) | `116` | `62 / 72 / 80`, `16 dp` |

- **Camera Modes (`CHASE_FAR`, `CHASE_CLOSE`, `COCKPIT`, `HOOD`):** `COCKPIT` and `HOOD` automatically activate sleek low-profile GPS banner height (`36–40 dp`) to preserve at least `50%` unobstructed central windshield/horizon area.
- **All 8 Vehicle Categories:** Motorized vehicles (`sports_car`, `luxury_sedan`, `compact_hatchback`, `suv`, `pickup_truck`, `delivery_van`, `motorcycle`) expose `GAS`, `HORN`, RPM bar, optional manual shifts, and motorized drawer toggles (`Ignition`, `Headlights`, `Hazards`, `Recover`). `bicycle` adapts cleanly to `PEDAL`, `BELL`, `PEDAL DRIVE` badge, cadence bar, and hides motorized toggles & manual shift buttons.

---

## 4. Linux & Windows Desktop Mapping (Godot 4)

Desktop Godot 4 builds consume `app/src/main/assets/specs/hud_layout_specs.json` directly:
- Root `CanvasLayer` -> `MarginContainer` bound to `outerHorizontalPadDp` / `outerVerticalPadDp` (scaled by UI scale factor).
- Top band implemented as an `HBoxContainer` with `SpeedometerPanel` (fixed width from `TABLET_DESKTOP`), `CenterContainer` (`size_flags_horizontal = Control.SIZE_EXPAND_FILL`) hosting `GpsBanner` (`custom_minimum_size` clamped by `gpsMaxWidthDp`), and `RightCluster` (`MinimapPanel` + `WaypointDistanceChip`).
- Touch steering and pedal zones are hidden when `desktopMapping.touchControlsVisible == false`, replaced by a minimal bottom-right keyboard/gamepad key-hint strip (`W/S/A/D`, `Space`, `E`, `V`, `M`).
