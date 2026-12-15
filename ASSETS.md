# Project Infinity: Open World — Asset & Dependency Registry (`ASSETS.md`)

All assets across Phase 1, Phase 2.1-R1, Phase 2.2, Phase 2.3, Phase 2.4, Phase 3.1, and Phase 3.2 are **100% original, locally generated/bundled, or open-source licensed**. No copyrighted third-party game assets, logos, vehicles, maps, music, or proprietary files are included.

---

## 1. Visual & UI Assets

| Asset | Path / Location | Origin | License / Ownership |
|---|---|---|---|
| App Launcher Icon Foreground | `app/src/main/res/drawable/img_launcher_fg_1797127654421.jpg` & `ic_launcher_foreground.xml` | Original generated emblem for Project Infinity | Project Owner / Original |
| Main Menu Hero Backdrop | `app/src/main/res/drawable/img_menu_backdrop_1797127670486.jpg` | Original generated coastal metropolis twilight artwork | Project Owner / Original |
| Space Grotesk / Inter / JetBrains Mono Fonts | `app/src/main/res/font/*.ttf` | Google Fonts (bundled locally via `font-util`) | SIL Open Font License 1.1 (OFL) |
| Material Symbols / Icons | `androidx.compose.material:material-icons-*` | AndroidX / Google Material Design | Apache License 2.0 |

---

## 2. Validated Bundled glTF 2.0 / GLB 3D Character Assets (Shared by Player, All 28 NPC Presets & Seated Autonomous Traffic Drivers)

All 28 living-city pedestrian presets and seated autonomous traffic drivers reuse the two validated GPU character models below via per-NPC shader palette/height/build uniforms (`CharacterRenderer.drawNpcSkinned`, `drawTrafficDriverSkinned`, `drawNpcAccessory`, `drawNpcFarProxy`), introducing **zero duplicate character mesh assets**.

| Asset | Path | Specs & Validation Metrics | Origin & Reproducible Pipeline | License / Ownership |
|---|---|---|---|---|
| **Male 3D Character (`character_male.glb`)** | `app/src/main/assets/models/character_male.glb` | **`536,232 bytes`** (`523.7 KB`) · 2,015 vertices · 3,604 triangles · 20 humanoid joints · **43 embedded glTF animation clips** (17 core + 12 vehicle + 14 ambient NPC clips) · 8 named primitives · 6 embedded RGBA PNGs · `bindErr=0.000000m` · `maxAnimEdge=0.236m` | `tools/generate_character_glbs.py` + `tools/validate_glbs.py` | **Project Owner / 100% Original** |
| **Female 3D Character (`character_female.glb`)** | `app/src/main/assets/models/character_female.glb` | **`535,444 bytes`** (`522.9 KB`) · 2,015 vertices · 3,604 triangles · 20 humanoid joints · **43 embedded glTF animation clips** (17 core + 12 vehicle + 14 ambient NPC clips) · 8 named primitives · 6 embedded RGBA PNGs · `bindErr=0.000000m` · `maxAnimEdge=0.223m` | `tools/generate_character_glbs.py` + `tools/validate_glbs.py` | **Project Owner / 100% Original** |

---

## 3. Validated Bundled glTF 2.0 / GLB 3D Vehicle Assets (Shared by Player Fleet & Autonomous Traffic)

All 8 original fictional-brand vehicles are shared via `VehicleRenderer` GPU caches between the 40 parked/player-drivable world vehicles and the pooled autonomous traffic fleet—introducing **zero duplicate vehicle mesh assets**. Each model includes articulated body paint, trim, glass, driver door, steering wheel/handlebars, rotating wheels/tires/rims, headlights/brake/reverse/turn lamps, bicycle pedals, LOD1 proxies, plus detailed cockpit interior slots (`tools/generate_vehicle_glbs.py`, verified **8/8 PASS** by `tools/validate_vehicle_glbs.py`):

| Vehicle Model (Fictional Brand) | Path | Size | Geometry / Slots | License / Ownership |
|---|---|---|---|---|
| **Veloce Apex GT** (Sports Car — **MeshOptimizer Phase 3.3.4-O2**) | `app/src/main/assets/models/vehicles/vehicle_sports_car.glb` | **`107,984 bytes`** (`105.5 KB`, unoptimized source `111,052 B`) | 2,439 verts · 2,524 tris · 18 slots · 0 extensions · FIFO-16 `ACMR 1.2139 -> 1.0361`, `ATVR 1.2557 -> 1.0722`, transforms `3,064 -> 2,615` (`-14.65%`; LOD0 4× wheels `-17.99%`) · first-use inversions `328 -> 0` | **Project Owner / 100% Original** (processed offline via MIT-licensed `zeux/meshoptimizer` v1.3) |
| **Titan Ridge X** (SUV) | `app/src/main/assets/models/vehicles/vehicle_suv.glb` | `112,028 bytes` (`109.4 KB`) | 2,470 verts · 2,568 tris · 18 slots | **Project Owner / 100% Original** |
| **Aurelia Sovereign** (Luxury Sedan) | `app/src/main/assets/models/vehicles/vehicle_luxury_sedan.glb` | `110,184 bytes` (`107.6 KB`) | 2,424 verts · 2,492 tris · 18 slots | **Project Owner / 100% Original** |
| **Bramwell Hauler** (Pickup Truck) | `app/src/main/assets/models/vehicles/vehicle_pickup_truck.glb` | `109,704 bytes` (`107.1 KB`) | 2,422 verts · 2,428 tris · 18 slots | **Project Owner / 100% Original** |
| **Kova Pulse** (Compact Hatchback) | `app/src/main/assets/models/vehicles/vehicle_compact_hatchback.glb` | `105,952 bytes` (`103.5 KB`) | 2,328 verts · 2,320 tris · 18 slots | **Project Owner / 100% Original** |
| **Metro Cargo V8** (Delivery Van) | `app/src/main/assets/models/vehicles/vehicle_delivery_van.glb` | `103,464 bytes` (`101.0 KB`) | 2,256 verts · 2,284 tris · 18 slots | **Project Owner / 100% Original** |
| **Strada Volt 900** (Motorcycle) | `app/src/main/assets/models/vehicles/vehicle_motorcycle.glb` | `62,028 bytes` (`60.6 KB`) | 1,214 verts · 1,668 tris · 12 slots | **Project Owner / 100% Original** |
| **Veloce Trail 21** (Bicycle) | `app/src/main/assets/models/vehicles/vehicle_bicycle.glb` | `52,900 bytes` (`51.7 KB`) | 1,006 verts · 1,600 tris · 9 slots | **Project Owner / 100% Original** |
| **Portable Vehicle Collision Spec (`vehicle_collision_specs.json`)** | `app/src/main/assets/specs/vehicle_collision_specs.json` + `COLLISION_SPEC.md` | Canonical schema v1 (`PHASE-3.3.4-R1`) | Bumper/wheel-verified OBB specs, player capsule rules & exit clearances for all 8 vehicles (shared Android / Linux Godot / Windows Godot contract) | **Project Owner / 100% Original** |
| **Portable Motorcycle Physics Spec (`motorcycle_physics_spec.json`)** | `app/src/main/assets/specs/motorcycle_physics_spec.json` + `MOTORCYCLE_PHYSICS_SPEC.md` | Canonical schema v1 (`PHASE-3.3.4-R2`) | Engine-independent SI-unit mass, progressive throttle, speed-dependent steering, centripetal lean/balance, braking & traction specs reusable across Android, Linux & Windows | **Project Owner / 100% Original** |
| **Portable Vehicle-to-Vehicle Impact Spec (`vehicle_impact_specs.json`)** | `app/src/main/assets/specs/vehicle_impact_specs.json` + `VEHICLE_IMPACT_SPEC.md` | Canonical schema v1 (`PHASE-3.3.4-R3`) | Engine-independent SI-unit 2D SAT OBB solver, anti-tunneling sub-step budget, speed-adaptive inelastic restitution, friction, yaw cap, and directional/mass-weighted damage contract across all 8 vehicles reusable across Android, Linux & Windows | **Project Owner / 100% Original** |
| **Portable Pedestrian Collision Spec (`pedestrian_collision_specs.json`)** | `app/src/main/assets/specs/pedestrian_collision_specs.json` + `PEDESTRIAN_COLLISION_SPEC.md` | Canonical schema v1 (`PHASE-3.3.4-R4`) | Engine-independent SI-unit pedestrian/player capsules, O(1) spatial-hash crowd separation, swept vehicle-to-pedestrian impact knockback & grounded deceleration, and obstacle avoidance/recovery contract reusable across Android, Linux & Windows | **Project Owner / 100% Original** |

---

## 3.5 Validated Bundled Static 3D Environment GLB Assets (Phase 3.3.4-O1 — MeshOptimizer Offline Pipeline)

| Environment Model | Path | Specs & MeshOptimizer Metrics | Origin & Reproducible Pipeline | License / Ownership |
|---|---|---|---|---|
| **Infinity Park Monumental Stone Fountain (`env_infinity_fountain.glb`)** | `app/src/main/assets/models/environment/env_infinity_fountain.glb` | **`210,332 bytes`** (`205.4 KB`, unoptimized source `210,660 B`) · 3,518 vertices · 5,900 triangles · 4 named slots (`fountain_stone`, `fountain_bronze`, `fountain_water`, `lod1_proxy`) · 3 PBR materials · 3 embedded RGBA8 PNGs · 0 glTF extensions · FIFO-16 `ACMR 1.0549 -> 0.6749`, `ATVR 1.7692 -> 1.1319`, transforms `6,224 -> 3,982` (`-36.02%`) · FIFO-32 `ACMR 0.9337 -> 0.6634`, transforms `5,509 -> 3,914` (`-28.95%`) | `tools/generate_environment_glbs.py` -> `tools/optimize_environment_glb.py` (`zeux/meshoptimizer` v1.3 `gltfpack -noq -km -kn -ke -kv`) -> `tools/validate_environment_glbs.py` (**1/1 PASS**) | **Project Owner / 100% Original** (processed offline via MIT-licensed `zeux/meshoptimizer` v1.3) |

---

## 4. World Geometry, PBR Shaders & Quality-Scaled GPU Textures (Phase 1–3.3.4-R4)

| Asset | Generator Class | Origin | License / Ownership |
|---|---|---|---|
| Upgraded 8-District 600m × 600m Architecture, Connected Multi-Lane Road Network, Elevated Bridges, Landmarks, Authoritative Signal-Synced Intersections & Multi-Species Vegetation | `com.example.game.world.*`, `com.example.game.traffic.*`, `MeshBuilder` | Procedural runtime static-batched VBO/EBO geometry + per-sector terrain heightfield meshes | Project Owner / Original |
| Lightweight Procedural NPC Accessories & Far LOD Proxies | `CharacterRenderer` (`drawNpcAccessory`, `drawNpcFarProxy`) | Procedural unit-primitive OpenGL ES 3.0 geometry attached to animated character joints | Project Owner / Original |
| 12 Linear PBR, Shadow, Water, Vehicle, Particle, Sky & Scalable Post-Processing Shaders | `ShaderProgram` (`WORLD`, `BATCHED_WORLD`, `SKINNED`, `VEHICLE`, `WATER`, `POST_PROCESS`, etc.) | Custom GLSL ES 3.00 shaders with verified cross-stage precision parity | Project Owner / Original |
| Quality-Scaled Procedural PBR Texture Sets (Albedo + Sobel Tangent-Space Normal + Packed Roughness/Metallic/AO Maps) | `com.example.game.engine.AssetManager` | Runtime procedural Android `Bitmap` -> mipmapped OpenGL ES 3.0 textures (`128px` Low / `256px` Medium / `512px` High & Ultra) | Project Owner / Original |

---

## 5. Audio Assets, Offline Build Tools & Software Dependencies (Phase 3.3.4-R4)

- **Audio:** 100% procedural 16-bit 22.05 kHz PCM synthesis (`SoundSynthesizer`, `VehicleSoundSynthesizer`, `AudioManager`, `VehicleAudioManager`, and `NpcAudioManager`), including `MOTORCYCLE_TWIN` twin-cylinder audio, vehicle collision impacts, distance-attenuated Doppler-like autonomous traffic pass-by cues, and polite traffic horns.
- **Offline Build-Time Tooling (`zeux/meshoptimizer` v1.3 — Only 1/11 Tracked Repositories Currently Integrated):** Official `gltfpack` v1.3 (`https://github.com/zeux/meshoptimizer`, **MIT License**, Copyright 2016–2026 Arseny Kapoulkine) integrated strictly in the **offline asset pipeline** (`tools/optimize_environment_glb.py` and `tools/optimize_vehicle_glb.py`, binary cached outside APK under gitignored `tools/.cache/meshoptimizer/`). See `REPOSITORY_INTEGRATION_TRACKER.md` for full license/compatibility audit of all 11 planned open-source technologies.
- **Android Runtime Dependencies:** Zero new Gradle/NDK/JNI runtime dependencies, zero cloud services, and zero `INTERNET` permission; all 8 vehicle GLBs, both skeletal character GLBs, and the static fountain GLB remain completely verified, preserving a strictly offline `19.41 MiB` (`20,354,684 bytes`) debug APK.
