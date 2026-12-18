# Project Infinity: Open World — Complete File Inventory (`INFINITY_FILE_INVENTORY.md`)

> **Task ID:** `AUDIT-01` (Part 01 — File and Capability Audit)  
> **Audit Date:** 2026-12-18 (UTC)  
> **Application Identity:** `applicationId = "com.aistudio.projectinfinity.vqxkrm"`, `namespace = "com.example"`  
> **Build Revision on Disk:** `BUILD_REVISION = "PHASE-3.3.6"`, `versionName = "3.3.6"`, `versionCode = 26`  
> **VCS / Dirty Workspace Status:** **No `.git` repository present in container (`NO_GIT_REPO`).** Exact dirty state vs prior commits cannot be derived from Git; integrity is tracked via deterministic file counts and SHA-256 hashes in `INFINITY_HANDOFF.md`.  
> **Runtime Code Modified in `AUDIT-01`:** **NONE** (strictly read-only audit; zero Kotlin/XML/Gradle/asset runtime files edited).  
> **Secrets Handling:** `.env` does not exist on disk; `.env.example`, `debug.keystore`, and `debug.keystore.base64` are cataloged by path/purpose only with **zero secret or credential values exposed**.

---

## 1. Exact File Count Summary (Accessible Project Tree)

| Category | Count | Location |
|---|---|---|
| Root Governance & Spec Documentation (`.md`) | 21 | `/` (plus `INFINITY_FILE_INVENTORY.md`, `INFINITY_CAPABILITIES.md`, `INFINITY_HANDOFF.md` generated in `AUDIT-01`) |
| Installed Prompt Pack Documentation (`.md`) | 9 | `docs/prompt-pack/` |
| Build, Gradle, Manifest, Signing & Platform Config | 11 | `/`, `gradle/`, `app/` |
| Main Android Kotlin Source Files (`.kt`) | 126 | `app/src/main/java/` |
| Local JVM & Robolectric Test Files (`.kt`) | 29 | `app/src/test/java/` |
| Android Instrumented Test Template (`.kt`) | 1 | `app/src/androidTest/java/` |
| Bundled Runtime Assets (GLBs, WAVs, JSON Specs) | 58 | `app/src/main/assets/` |
| Android Resources (Drawables, Fonts, Mipmaps, XML) | 24 | `app/src/main/res/` |
| Offline Asset Generation, MeshOptimizer & Validation Tools | 14 | `tools/` (excluding 1 `.pyc` cache registered in Section 8) |

---

## 2. Root Documentation, Build & Configuration Files

| Relative Path | Purpose | Module | Key Dependencies | Feature / Phase IDs | Status |
|---|---|---|---|---|---|
| `GAME.md` | Authoritative game design & architecture doc | root-docs | None | Phase 1–3.3.6 | Active canonical doc |
| `PLAN.md` | Sequential development roadmap & 11-repo addendum | root-docs | None | Phase 1–4+ | Active canonical doc |
| `PROGRESS.md` | Completed & provisional phase ledger | root-docs | None | Phase 1–3.3.6 | Active canonical doc |
| `TESTING.md` | Historical acceptance record & automated test summary | root-docs | None | Phase 1–3.3.6 | Active canonical doc |
| `PENDING_DEVICE_TESTS.md` | 125 pending Realme 12X 5G physical test checkpoints (`P23-01`–`P336-05`) | root-docs | None | Phase 2.3–3.3.6 | Active canonical doc |
| `REPOSITORY_INTEGRATION_TRACKER.md` | Master 11-repository evaluation & sequential integration tracker | root-docs | None | 11-Repo Track | Active canonical doc |
| `ASSETS.md` | Asset provenance, licensing & validation doc | root-docs | None | Phase 1–3.3.6 | Active canonical doc |
| `COLLISION_SPEC.md` | Portable player-to-vehicle OBB collision specification | root-docs | `vehicle_collision_specs.json` | Phase 3.3.4-R1 | Active portable spec |
| `MOTORCYCLE_PHYSICS_SPEC.md` | Portable motorcycle dynamics & handling specification | root-docs | `motorcycle_physics_spec.json` | Phase 3.3.4-R2 | Active portable spec |
| `VEHICLE_IMPACT_SPEC.md` | Portable vehicle-to-vehicle SAT OBB impact specification | root-docs | `vehicle_impact_specs.json` | Phase 3.3.4-R3 | Active portable spec |
| `PEDESTRIAN_COLLISION_SPEC.md` | Portable pedestrian capsule & vehicle sweep collision spec | root-docs | `pedestrian_collision_specs.json` | Phase 3.3.4-R4 | Active portable spec |
| `VEHICLE_HEALTH_RECOVERY_SPEC.md` | Portable vehicle health, ignition & recovery contract | root-docs | `vehicle_health_recovery_specs.json` | Phase 3.3.4-R5 | Active portable spec |
| `CHARACTER_FOOTSTEP_AUDIO_SPEC.md` | Portable offline footstep/movement WAV & mixer spec | root-docs | `character_footstep_audio_specs.json` | Phase 3.3.4-R6 | Active portable spec |
| `PERFORMANCE_STABILITY_SPEC.md` | Portable frame pacing, adaptive quality & crash recovery spec | root-docs | `performance_stability_specs.json` | Phase 3.3.4-R7 | Active portable spec |
| `NPC_VOICE_DIALOGUE_SPEC.md` | Portable offline NPC voice synthesis & compact HUD spec | root-docs | `npc_voice_dialogue_specs.json` | Phase 3.3.5-A | Active portable spec |
| `VEHICLE_STABILITY_SPEC.md` | Portable vehicle steering/suspension/render-pose stability spec | root-docs | `vehicle_stability_specs.json` | Phase 3.3.4-R8 | Active portable spec |
| `ENVIRONMENT_COLLISION_SPEC.md` | Portable vehicle-vs-environment OBB-vs-AABB collision spec | root-docs | `environment_collision_specs.json` | Phase 3.3.4-R9 | Active portable spec |
| `HUD_LAYOUT_SPEC.md` | Portable responsive driving HUD & GPS layout spec | root-docs | `hud_layout_specs.json` | Phase 3.3.4-R10 | Active portable spec |
| `NPC_VOICE_CONVERSATION_SPEC.md` | Portable offline microphone NPC conversation & echo guard spec | root-docs | `npc_voice_conversation_specs.json` | Phase 3.3.5-B | Active portable spec |
| `NPC_RELATIONSHIP_SOCIAL_SPEC.md` | Portable 5-axis NPC relationship & social behaviour spec | root-docs | `npc_relationship_social_specs.json` | Phase 3.3.6 | Active portable spec |
| `INFINITY_FILE_INVENTORY.md` | Part 01 tracked file & generated directory inventory (this file) | root-docs | Prompt Pack Part 01 | `AUDIT-01` | Generated in `AUDIT-01` |
| `INFINITY_CAPABILITIES.md` | Part 01 capability, entry-point, stub & evidence audit | root-docs | Prompt Pack Part 01 | `AUDIT-01` | Generated in `AUDIT-01` |
| `INFINITY_HANDOFF.md` | Candidate handoff & Dot QA prompt for current task | root-docs | Prompt Pack Part 04 | `AUDIT-01` | Generated in `AUDIT-01` |
| `docs/prompt-pack/README.md` | Modular Master Prompt Pack overview & 00–30 index | prompt-pack | None | Part 00 | Installed |
| `docs/prompt-pack/CONTROL-COMMANDS.md` | Owner governance control commands | prompt-pack | None | Part 00 | Installed |
| `docs/prompt-pack/DOT-INDEPENDENT-QA.md` | Reusable independent Dot QA protocol | prompt-pack | None | Part 00 | Installed |
| `docs/prompt-pack/00-START-HERE.md` | Part 00 master installation instructions | prompt-pack | None | Part 00 | Executed (doc setup) |
| `docs/prompt-pack/01-FILE-AND-CAPABILITY-AUDIT.md` | Part 01 file & capability audit instructions | prompt-pack | Part 00 | `AUDIT-01` | Active candidate |
| `docs/prompt-pack/02-BASELINE-STATE.md` | Part 02 baseline state reconciliation instructions | prompt-pack | Part 01 | Part 02 | Pending |
| `docs/prompt-pack/03-PERSISTENT-ROADMAP.md` | Part 03 resumable plan & ledger instructions | prompt-pack | Part 02 | Part 03 | Pending |
| `docs/prompt-pack/04-DOT-GATE-AND-RECOVERY.md` | Part 04 QA gate & recovery rules | prompt-pack | Part 03 | Part 04 | Pending |
| `docs/prompt-pack/PACK_REGISTRY.md` | Registry of installed vs missing prompt pack files | prompt-pack | Part 00 | Part 00–01 | Active registry |
| `settings.gradle.kts` | Gradle settings (`rootProject.name = "Project Infinity"`, `:app`) | build | Foojay 1.0.0 | Foundation | Active |
| `build.gradle.kts` | Root Gradle plugin declarations (AGP, Compose, KSP, Secrets, GMS) | build | `gradle/libs.versions.toml` | Foundation | Active |
| `gradle.properties` | Gradle daemon/AndroidX/Kotlin build properties | build | Gradle | Foundation | Active |
| `gradlew` | Gradle wrapper Unix launcher | build | `gradle/wrapper/*` | Foundation | Active |
| `gradle/libs.versions.toml` | Version catalog (AGP 9.1.1, Kotlin 2.4.21, Compose BOM 2024.09.00, Robolectric 4.16.1) | build | None | Foundation | Active |
| `gradle/wrapper/gradle-wrapper.jar` | Gradle wrapper runtime JAR | build | Gradle | Foundation | Active |
| `gradle/wrapper/gradle-wrapper.properties` | Pinned Gradle distribution URL | build | Gradle | Foundation | Active |
| `metadata.json` | AI Studio platform identity (`Project Infinity`, preserves server capability key) | platform | AI Studio | Foundation | Active |
| `.gitignore` | Root VCS ignore rules | config | None | Foundation | Active |
| `.env.example` | Environment variable template (no live secrets stored) | config | Secrets plugin | Foundation | Active (no `.env` on disk) |
| `debug.keystore` | Debug APK signing keystore (untouched; credentials not exposed) | signing | `app/build.gradle.kts` | Foundation | Protected — do not modify |
| `debug.keystore.base64` | Base64 backup of debug keystore (untouched; contents not exposed) | signing | Platform build | Foundation | Protected — do not modify |
| `app/build.gradle.kts` | `:app` module config (`minSdk 24`, `compileSdk/targetSdk 36`, `versionCode 26`, `versionName 3.3.6`, `PHASE-3.3.6`, signingConfigs, Compose/JUnit/Robolectric deps; Firebase/Room/Retrofit commented out) | `:app` | `libs.versions.toml` | Phase 1–3.3.6 | Active |
| `app/.gitignore` | App module ignore rules | `:app` | None | Foundation | Active |
| `app/proguard-rules.pro` | R8/ProGuard rules | `:app` | `:app` | Foundation | Active |
| `app/src/main/AndroidManifest.xml` | Manifest: GLES 3.0 required, mic optional, `RECORD_AUDIO` only (zero `INTERNET`), `TTS_SERVICE` & `RecognitionService` queries, landscape `MainActivity` | `:app` | `MainActivity` | Phase 1–3.3.6 | Active |

---

## 3. Main Android Kotlin Source Files (`app/src/main/java/`, 126 Files)

### 3.1 Entry Point, Theme, Core, Math, Camera & Input (9 Files)
| Relative Path | Purpose | Module | Key Dependencies | Feature / Phase IDs | Status |
|---|---|---|---|---|---|
| `app/src/main/java/com/example/MainActivity.kt` | `ComponentActivity`, sensor tilt listener, hardware tier detection, `RECORD_AUDIO` runtime permission launcher, Compose root `ProjectInfinityApp`, lifecycle pause/resume/trimMemory | `:app` (`com.example`) | `GameManager`, Compose UI, Android Sensor/ActivityManager | Phase 1–3.3.6 | Implemented (JVM-tested helpers; hardware pending) |
| `app/src/main/java/com/example/ui/theme/Color.kt` | Material 3 palette tokens (`ObsidianBg`, `SolarAmber`, `ElectricCyan`, etc.) | `:app` (`ui.theme`) | Compose Graphics | Phase 1–3.3.6 | Active |
| `app/src/main/java/com/example/ui/theme/Theme.kt` | `ProjectInfinityTheme` M3 dark scheme & typography binding | `:app` (`ui.theme`) | `Color.kt`, `Type.kt` | Phase 1–3.3.6 | Active |
| `app/src/main/java/com/example/ui/theme/Type.kt` | Bundled TTF font families (`space_grotesk`, `inter`, `jetbrains_mono`) | `:app` (`ui.theme`) | `res/font/*.ttf` | Phase 1–3.3.6 | Active |
| `app/src/main/java/com/example/game/core/GameManager.kt` | Central game state machine (`MAIN_MENU`, `PLAYING`, `PAUSED`, `SETTINGS`, `WORLD_MAP`, `CUSTOMIZATION`, `ABOUT`), fixed-step simulation loop, telemetry flow, save/load & lifecycle orchestration | `:app` (`game.core`) | World, Player, Vehicle, Traffic, NPC, Audio, Save, Settings, CrashDiagnostics | Phase 1–3.3.6 | Implemented (JVM-tested; hardware pending) |
| `app/src/main/java/com/example/game/core/CrashDiagnosticsManager.kt` | 100% offline local crash/fault logger (`filesDir/crash_reports/`), chained `UncaughtExceptionHandler`, crash-loop safe-mode recovery | `:app` (`game.core`) | `PerformanceStabilitySpec` | Phase 3.3.4-R7 | Implemented (JVM-tested; hardware pending) |
| `app/src/main/java/com/example/game/math/Math3D.kt` | Pure-Kotlin `Vec3`, `Mat4`, quaternion/angle & interpolation utilities | `:app` (`game.math`) | Kotlin stdlib | Phase 1–3.3.6 | Implemented & JVM-tested |
| `app/src/main/java/com/example/game/camera/CameraManager.kt` | Third-person follow camera, wall collision pullback, pitch/yaw smoothing, dynamic sprint FOV | `:app` (`game.camera`) | `Math3D`, `PhysicsSystem`, `GameSettings` | Phase 1–3.3.6 | Implemented (JVM-tested; hardware pending) |
| `app/src/main/java/com/example/game/input/InputManager.kt` | On-foot joystick, look delta, jump/sprint/crouch/interact input state | `:app` (`game.input`) | `Math3D` | Phase 1–3.3.6 | Implemented & JVM-tested |

### 3.2 Audio & Movement Sound (4 Files)
| Relative Path | Purpose | Module | Key Dependencies | Feature / Phase IDs | Status |
|---|---|---|---|---|---|
| `app/src/main/java/com/example/game/audio/FootstepAudioSpec.kt` | 1:1 Kotlin mirror of `character_footstep_audio_specs.json` (5 surfaces, gaits, NPC rolloff) | `:app` (`game.audio`) | Kotlin stdlib | Phase 3.3.4-R6 | Implemented & JVM-tested |
| `app/src/main/java/com/example/game/audio/OfflineWavBank.kt` | 16-bit PCM WAV asset loader & in-memory clip bank for 33 footstep/jump/land clips | `:app` (`game.audio`) | Android `AssetManager`, `FootstepAudioSpec` | Phase 3.3.4-R6 | Implemented & JVM-tested |
| `app/src/main/java/com/example/game/audio/OfflineStereoAudioMixer.kt` | Single pooled 12-voice stereo `AudioTrack` (`MODE_STREAM`) mixer with fractional pitch, equal-power panning, 1-pole LPF, soft limiter | `:app` (`game.audio`) | Android `AudioTrack` | Phase 3.3.4-R6, R7, 3.3.5-A | Implemented (JVM-tested; hardware audio pending) |
| `app/src/main/java/com/example/game/audio/AudioManager.kt` | Player footstep/jump/land audio playback, anti-repetition deck, bipedal pitch jitter, ambient wind/city audio | `:app` (`game.audio`) | `OfflineWavBank`, `OfflineStereoAudioMixer`, `FootstepAudioSpec` | Phase 1, 3.3.4-R6 | Implemented (JVM-tested; hardware audio pending) |

### 3.3 Rendering Engine & glTF 2.0 Pipeline (14 Files)
| Relative Path | Purpose | Module | Key Dependencies | Feature / Phase IDs | Status |
|---|---|---|---|---|---|
| `app/src/main/java/com/example/game/engine/AssetManager.kt` | Procedural mipmapped Albedo/Sobel Normal/Packed PBR texture synthesis (`128/256/512px`) with reusable scratch buffers & OOM step-down | `:app` (`game.engine`) | `GLES30`, `GameSettings` | Phase 1, 2.4, 3.3.4-R7 | Implemented (hardware GL pending) |
| `app/src/main/java/com/example/game/engine/CharacterRenderer.kt` | Skinned glTF player, pedestrian, and seated traffic driver renderer with GPU facial expressions | `:app` (`game.engine`) | `GLES30`, `GltfGpuCache`, `ShaderProgram`, `SkeletalAnimator` | Phase 2.1-R1, 2.4, 3.1, 3.2, 3.3.3 | Implemented (Phase 2.1-R1 approved; 2.4–3.3.3 hardware pending) |
| `app/src/main/java/com/example/game/engine/InfinityRenderer.kt` | Main `GLSurfaceView.Renderer`: shadow pass, world sectors, static props, characters, NPCs, vehicles, water, HDR/RGBA8 post-FX (`ACES`, Bloom, FXAA, CAS), `FramePacer` | `:app` (`game.engine`) | `GLES30`, `GameManager`, `ShaderProgram`, `LightingSystem`, `PerformanceMonitor` | Phase 1–3.3.4-R7 | Implemented (hardware GL pending for 2.3+) |
| `app/src/main/java/com/example/game/engine/LightingSystem.kt` | Linear golden-hour directional sun, texel-snapped PCF shadow frustums, streetlight & headlight pools; supplies static `GoldenHourStaticAtmosphere` implementation of `DynamicAtmosphereHook` (`LightingSystem.kt:140`) | `:app` (`game.engine`) | `Math3D`, `GameSettings`, `FutureSystemInterfaces` | Phase 1, 2.4, 3.2 | Implemented (JVM-tested; hardware pending) |
| `app/src/main/java/com/example/game/engine/MeshBuilder.kt` | Procedural 3D mesh/geometry builder for world sectors & FX billboards | `:app` (`game.engine`) | `Math3D` | Phase 1, 2.2, 2.4 | Implemented & JVM-tested |
| `app/src/main/java/com/example/game/engine/PerformanceMonitor.kt` | Zero-alloc 60-frame FPS/P95/spike/jank tracker, `FramePacer`, memory-pressure & hysteresis adaptive performance budget | `:app` (`game.engine`) | `PerformanceStabilitySpec`, `GameSettings` | Phase 1, 2.4, 3.3.4-R7 | Implemented (JVM-tested; hardware FPS pending) |
| `app/src/main/java/com/example/game/engine/PerformanceStabilitySpec.kt` | 1:1 Kotlin mirror of `performance_stability_specs.json` & hardware tier presets | `:app` (`game.engine`) | Kotlin stdlib | Phase 3.3.4-R7 | Implemented & JVM-tested |
| `app/src/main/java/com/example/game/engine/ShaderProgram.kt` | All 12 GLSL ES 3.00 shader pairs (world PBR, water, skinned PBR + facial shader, vehicle PBR, shadow, sky, post-FX, FX billboards) with `uTime` precision fix | `:app` (`game.engine`) | `GLES30` | Phase 1–3.3.3 | Implemented (JVM shader checks pass; hardware GL pending) |
| `app/src/main/java/com/example/game/engine/StaticPropRenderer.kt` | Static glTF prop renderer (mounts MeshOptimizer `env_infinity_fountain.glb`) | `:app` (`game.engine`) | `GLES30`, `GltfGpuCache`, `EnvironmentPropAssetManager` | Phase 3.3.4-O1 | Implemented (JVM-tested; hardware visual pending) |
| `app/src/main/java/com/example/game/engine/VehicleRenderer.kt` | 8-category vehicle GLB renderer using R8 smoothed render poses, clamped wheels/steering, lights & pooled FX | `:app` (`game.engine`) | `GLES30`, `GltfGpuCache`, `VehicleAssetManager`, `VehicleAnimationManager` | Phase 2.3, 2.4, 3.2, 3.3.4-R8 | Implemented (JVM-tested; hardware visual pending) |
| `app/src/main/java/com/example/game/gltf/GltfGpuCache.kt` | Shared GPU VBO/EBO/texture upload & lifecycle cache for glTF models | `:app` (`game.gltf`) | `GLES30`, `GltfModel` | Phase 2.1-R1, 2.3, 3.3.4-O1 | Implemented (JVM/GL guarded) |
| `app/src/main/java/com/example/game/gltf/GltfLoader.kt` | Pure-Kotlin binary glTF 2.0 (`.glb`) parser (meshes, skins, animations, embedded PNGs, zero extensions) | `:app` (`game.gltf`) | `GltfModel`, `Math3D` | Phase 2.1-R1–3.3.4-O2 | Implemented & JVM-tested |
| `app/src/main/java/com/example/game/gltf/GltfModel.kt` | glTF 2.0 data structures (nodes, meshes, primitives, joints, animations, materials) | `:app` (`game.gltf`) | `Math3D` | Phase 2.1-R1–3.3.4-O2 | Implemented & JVM-tested |
| `app/src/main/java/com/example/game/gltf/SkeletalAnimator.kt` | 20-bone skeletal animation sampler, blending, procedural IK/head look-at/posture overlays, heel-strike phase crossing | `:app` (`game.gltf`) | `GltfModel`, `Math3D` | Phase 2.1-R1, 2.4, 3.1, 3.3.3, 3.3.4-R6 | Implemented & JVM-tested |

### 3.4 Future Architecture Interfaces (1 File — Locked Hooks Only)
| Relative Path | Purpose | Module | Key Dependencies | Feature / Phase IDs | Status |
|---|---|---|---|---|---|
| `app/src/main/java/com/example/game/future/FutureSystemInterfaces.kt` | 46 top-level Kotlin declarations (**35 `interface`**, **5 `data class`**, **6 `enum class`**) defining Phase 2.2–Phase 7 contracts. **5 of 35 interfaces** are implemented in `app/src/main/java/`: `NpcManager` (`NpcManager.kt:31`), `TrafficManager` (`TrafficManager.kt:37`), `NpcTrafficCrosswalkCoordinator` (`TrafficManager.kt:37`), `NpcAdvancedDialogueProvider` (`NpcDialogueEngine.kt:18`), and `DynamicAtmosphereHook` (static golden-hour default `LightingSystem.GoldenHourStaticAtmosphere` at `LightingSystem.kt:140`). The remaining **30 interfaces** have zero runtime implementations (`NpcDailyRoutineProvider` & `TrafficIncidentListener` are accepted as nullable/listener hooks only; `VehicleManager` does not implement future `VehicleManager`); 7 data/enum models are referenced in runtime code; zero fake implementations. | `:app` (`game.future`) | `Math3D` | Phase 2.2–Phase 7 (30 interfaces locked) | 46 decls (5/35 interfaces implemented, 30/35 unimplemented by design) |

### 3.5 Physics & Collision Solvers (6 Files)
| Relative Path | Purpose | Module | Key Dependencies | Feature / Phase IDs | Status |
|---|---|---|---|---|---|
| `app/src/main/java/com/example/game/physics/PhysicsSystem.kt` | On-foot character AABB + yaw-oriented vehicle OBB + pedestrian capsule collision with anti-tunneling sub-steps & camera raycast | `:app` (`game.physics`) | `Math3D`, `WorldManager`, `VehicleCollisionSpec`, `PedestrianCollisionSolver` | Phase 1, 2.2, 3.3.4-R1, R4 | Implemented (JVM-tested; hardware pending) |
| `app/src/main/java/com/example/game/physics/VehicleCollisionSpec.kt` | Canonical 8-category vehicle OBB bounds mirroring `vehicle_collision_specs.json` | `:app` (`game.physics`) | `Math3D`, `VehicleTypes` | Phase 3.3.4-R1 | Implemented & JVM-tested |
| `app/src/main/java/com/example/game/physics/VehicleToVehicleCollisionSolver.kt` | Zero-alloc 2D SAT OBB-vs-OBB vehicle collision, anti-tunneling sub-steps, inelastic restitution, Coulomb friction, directional damage | `:app` (`game.physics`) | `VehicleCollisionSpec`, `VehicleTypes` | Phase 3.3.4-R3, R8 | Implemented (JVM-tested; hardware pending) |
| `app/src/main/java/com/example/game/physics/PedestrianCollisionSolver.kt` | Zero-alloc player-NPC capsule, spatial-hash NPC-NPC, and swept vehicle-OBB-to-NPC collision & knockback solver mirroring `pedestrian_collision_specs.json` | `:app` (`game.physics`) | `VehicleCollisionSpec`, `NpcTypes`, `Math3D` | Phase 3.3.4-R4 | Implemented (JVM-tested; hardware pending) |
| `app/src/main/java/com/example/game/physics/EnvironmentCollisionSpec.kt` | 1:1 Kotlin mirror of `environment_collision_specs.json` (13 solid classes, curb/ramp limits, restitution/friction) | `:app` (`game.physics`) | Kotlin stdlib | Phase 3.3.4-R9 | Implemented & JVM-tested |
| `app/src/main/java/com/example/game/physics/VehicleEnvironmentCollisionSolver.kt` | Zero-alloc 2D SAT OBB-vs-AABB world environment collision solver, anti-tunneling sub-steps, curb/bridge ramp rules, anti-sinking | `:app` (`game.physics`) | `EnvironmentCollisionSpec`, `VehicleCollisionSpec`, `WorldTypes` | Phase 3.3.4-R9 | Implemented (JVM-tested; hardware pending) |

### 3.6 Player, Save & Settings (5 Files)
| Relative Path | Purpose | Module | Key Dependencies | Feature / Phase IDs | Status |
|---|---|---|---|---|---|
| `app/src/main/java/com/example/game/player/PlayerController.kt` | On-foot movement, sprint/stamina, crouch, jump, surface footstep triggers, seated-vehicle handoff | `:app` (`game.player`) | `PhysicsSystem`, `InputManager`, `AudioManager`, `WorldManager` | Phase 1, 2.1, 2.3, 3.3.4-R1, R4, R6 | Implemented (JVM-tested; hardware pending) |
| `app/src/main/java/com/example/game/player/AnimationManager.kt` | Player 43-clip animation state selection, transition blending, heel-strike step event dispatch | `:app` (`game.player`) | `SkeletalAnimator`, `PlayerController` | Phase 2.1-R1, 2.4, 3.3.4-R6 | Implemented & JVM-tested |
| `app/src/main/java/com/example/game/player/CharacterCustomization.kt` | Body preset, skin tone, hair, outfit & colors model + local JSON persistence (`character_customization.json`) | `:app` (`game.player`) | Kotlin stdlib | Phase 2.1-R1 | Implemented & JVM-tested (hardware approved in 2.1-R1) |
| `app/src/main/java/com/example/game/save/SaveManager.kt` | Atomic local JSON save/load (`saves/slot_0.json`, Schema v3 with v1–v2 migration & `.bak` recovery) | `:app` (`game.save`) | `VehicleSaveManager`, `Math3D` | Phase 1, 2.2, 2.3, 3.3.4-R5 | Implemented & JVM-tested |
| `app/src/main/java/com/example/game/settings/SettingsManager.kt` | Atomic local settings JSON (`settings.json`, Schema v8 with v1–v7 migration), 5 graphics presets, hardware-tier recommendation, NPC voice/traffic controls | `:app` (`game.settings`) | `PerformanceStabilitySpec`, `NpcVoiceDialogueSpec` | Phase 1–3.3.5-A | Implemented & JVM-tested |

### 3.7 World, Terrain, Streaming & Landmarks (10 Files)
| Relative Path | Purpose | Module | Key Dependencies | Feature / Phase IDs | Status |
|---|---|---|---|---|---|
| `app/src/main/java/com/example/game/world/WorldTypes.kt` | Districts (8), landmarks (13), colliders (`WorldBoxCollider`), surfaces, waypoints, sector types | `:app` (`game.world`) | `Math3D` | Phase 1, 2.2, 2.4, 3.3.4-R6, R9 | Implemented & JVM-tested |
| `app/src/main/java/com/example/game/world/TerrainSystem.kt` | Analytical 600m × 600m heightmap, slopes, bridges, coastal beach & water depth sampling | `:app` (`game.world`) | `WorldTypes`, `Math3D` | Phase 2.2, 2.3, 2.4 | Implemented & JVM-tested |
| `app/src/main/java/com/example/game/world/RoadNetwork.kt` | Connected road graph & congestion-aware Dijkstra GPS pathfinder | `:app` (`game.world`) | `WorldTypes`, `Math3D` | Phase 2.2, 2.3, 3.2 | Implemented & JVM-tested |
| `app/src/main/java/com/example/game/world/WorldBuildContext.kt` | Deterministic geometry & collider accumulator for sector generation (13 solid obstacle classes, surface zones) | `:app` (`game.world`) | `MeshBuilder`, `WorldTypes`, `TerrainSystem` | Phase 2.2, 2.4, 3.3.4-R6, R9 | Implemented & JVM-tested |
| `app/src/main/java/com/example/game/world/UrbanDistrictBuilders.kt` | Procedural architecture & street props for Sunset, Downtown, Commercial, Marina & Industrial districts | `:app` (`game.world`) | `WorldBuildContext` | Phase 2.2, 2.4, 3.3.4-R9 | Implemented & JVM-tested |
| `app/src/main/java/com/example/game/world/OuterDistrictBuilders.kt` | Procedural architecture, bridges & terrain props for Residential, Countryside Hills & Coastal Beach districts | `:app` (`game.world`) | `WorldBuildContext` | Phase 2.2, 2.4, 3.3.4-R9 | Implemented & JVM-tested |
| `app/src/main/java/com/example/game/world/WorldSector.kt` | Single 100m × 100m static batched sector container (CPU/GPU mesh lifecycle) | `:app` (`game.world`) | `WorldTypes`, `MeshBuilder` | Phase 2.2, 3.3.4-R7 | Implemented & JVM-tested |
| `app/src/main/java/com/example/game/world/WorldStreamer.kt` | 36-sector async/predictive streaming with 3.5 m movement hysteresis & low-RAM CPU cache eviction | `:app` (`game.world`) | `WorldSector`, `WorldManager`, `PerformanceStabilitySpec` | Phase 2.2, 2.3, 3.3.4-R7 | Implemented (JVM-tested; hardware streaming pending) |
| `app/src/main/java/com/example/game/world/WorldManager.kt` | Authoritative 600m × 600m city registry, spatial collider queries, footstep surface sampling, safe spawn lookup | `:app` (`game.world`) | `TerrainSystem`, `RoadNetwork`, `UrbanDistrictBuilders`, `OuterDistrictBuilders` | Phase 1–3.3.4-R9 | Implemented & JVM-tested |
| `app/src/main/java/com/example/game/world/EnvironmentPropAssetManager.kt` | Loads & caches MeshOptimizer static prop `env_infinity_fountain.glb` | `:app` (`game.world`) | `GltfLoader`, Android `AssetManager` | Phase 3.3.4-O1 | Implemented & JVM-tested |

### 3.8 Vehicle System (15 Files)
| Relative Path | Purpose | Module | Key Dependencies | Feature / Phase IDs | Status |
|---|---|---|---|---|---|
| `app/src/main/java/com/example/game/vehicle/VehicleTypes.kt` | 8 vehicle categories, `VehicleEngineState`, `VehicleOccupancyState`, `VehicleInstance` (including R8 render poses), telemetry & garage types | `:app` (`game.vehicle`) | `Math3D` | Phase 2.3, 3.2, 3.3.4-R2, R5, R8 | Implemented & JVM-tested |
| `app/src/main/java/com/example/game/vehicle/MotorcyclePhysicsSpec.kt` | 1:1 Kotlin mirror of `motorcycle_physics_spec.json` (`285 kg` rider-inclusive, progressive throttle/braking/lean) | `:app` (`game.vehicle`) | Kotlin stdlib | Phase 3.3.4-R2 | Implemented & JVM-tested |
| `app/src/main/java/com/example/game/vehicle/VehicleHealthRecoverySpec.kt` | 1:1 Kotlin mirror of `vehicle_health_recovery_specs.json` (per-category failure thresholds, recovery health) | `:app` (`game.vehicle`) | `VehicleTypes` | Phase 3.3.4-R5 | Implemented & JVM-tested |
| `app/src/main/java/com/example/game/vehicle/VehicleStabilitySpec.kt` | 1:1 Kotlin mirror of `vehicle_stability_specs.json` (damping, steering, suspension, render pose smoothing) | `:app` (`game.vehicle`) | `VehicleTypes` | Phase 3.3.4-R8 | Implemented & JVM-tested |
| `app/src/main/java/com/example/game/vehicle/VehicleAssetManager.kt` | Loads all 8 sculpted vehicle GLBs & validates slot/wheel/door/cockpit metadata | `:app` (`game.vehicle`) | `GltfLoader`, `VehicleTypes` | Phase 2.3, 2.4, 3.3.4-O2 | Implemented & JVM-tested |
| `app/src/main/java/com/example/game/vehicle/VehicleSpawnManager.kt` | 40 deterministic parked vehicles across 8 districts with R9 OBB-vs-AABB clearance (starter moto cleared from trash bin) | `:app` (`game.vehicle`) | `WorldManager`, `VehicleEnvironmentCollisionSolver` | Phase 2.3, 3.3.4-R9 | Implemented & JVM-tested |
| `app/src/main/java/com/example/game/vehicle/VehiclePhysicsSystem.kt` | 4-wheel suspension, 2-wheel lean/pedal, R2 motorcycle curve, R3 V2V & R9 environment collision integration, R8 stability damping | `:app` (`game.vehicle`) | `MotorcyclePhysicsSpec`, `VehicleStabilitySpec`, `VehicleToVehicleCollisionSolver`, `VehicleEnvironmentCollisionSolver`, `VehicleDamageSystem` | Phase 2.3, 3.3.4-R2, R3, R5, R8, R9 | Implemented (JVM-tested; hardware feel pending) |
| `app/src/main/java/com/example/game/vehicle/VehicleDamageSystem.kt` | Directional/mass-weighted impact damage, authoritative `VehicleEngineState` sync, disabled-engine lockout & hazard trigger | `:app` (`game.vehicle`) | `VehicleHealthRecoverySpec`, `VehicleTypes` | Phase 2.3, 3.3.4-R3, R5, R9 | Implemented & JVM-tested |
| `app/src/main/java/com/example/game/vehicle/VehicleController.kt` | Vehicle proximity (`4.6 m`), entry/exit state machine, speed guard (`< 18 km/h`), multi-vehicle OBB-safe exit | `:app` (`game.vehicle`) | `VehicleAudioManager`, `VehicleDamageSystem`, `VehicleCollisionSpec`, `WorldManager` | Phase 2.3, 3.3.4-R1, R5 | Implemented (JVM-tested; hardware entry ergonomics pending) |
| `app/src/main/java/com/example/game/vehicle/VehicleInputManager.kt` | Touch buttons, virtual steering wheel, analog stick, tilt steering, auto/manual gearbox, ignition/lights/horn input | `:app` (`game.vehicle`) | `VehicleTypes` | Phase 2.3, 3.3.4-R5 | Implemented & JVM-tested |
| `app/src/main/java/com/example/game/vehicle/VehicleCameraManager.kt` | 4 driving cameras (`Chase`, `Close Chase`, `Cockpit`, `Hood`) + Garage orbit camera & wall clearance | `:app` (`game.vehicle`) | `Math3D`, `PhysicsSystem` | Phase 2.3, 2.4 | Implemented (JVM-tested; hardware pending) |
| `app/src/main/java/com/example/game/vehicle/VehicleAnimationManager.kt` | Wheel spin/steer clamping, handlebar/steering-wheel rotation, R8 smoothed render poses, door animation, pooled exhaust/skid/smoke FX | `:app` (`game.vehicle`) | `VehicleStabilitySpec`, `VehicleTypes` | Phase 2.3, 3.3.4-R8 | Implemented & JVM-tested |
| `app/src/main/java/com/example/game/vehicle/VehicleAudioManager.kt` | Procedural PCM engine loop (`MODE_STATIC` `AudioTrack`, `40–90 Hz` fundamentals, `0.20..0.46` gain scale), startup/shutdown/fail/horn/skid/collision SFX | `:app` (`game.vehicle`) | Android `AudioTrack`, `VehicleHealthRecoverySpec`, `GameSettings` | Phase 2.3, 3.3.4-R5, R7 | Implemented (JVM-tested; **hardware audibility reported weak — pending Part 07**) |
| `app/src/main/java/com/example/game/vehicle/VehicleSaveManager.kt` | Serialization/deserialization of parked/player vehicle state, paint/rims, health, and `VehicleEngineState` into `V3|` saves | `:app` (`game.vehicle`) | `VehicleTypes`, `VehicleDamageSystem` | Phase 2.3, 3.3.4-R5 | Implemented & JVM-tested |
| `app/src/main/java/com/example/game/vehicle/VehicleManager.kt` | Top-level vehicle coordinator: parked fleet, player driving, garage customization/repair, roadside recovery, Dijkstra GPS updates | `:app` (`game.vehicle`) | All `vehicle.*` & `physics.*` modules | Phase 2.3–3.3.4-R10 | Implemented (JVM-tested; hardware pending) |

### 3.9 Autonomous Traffic Simulation (14 Files)
| Relative Path | Purpose | Module | Key Dependencies | Feature / Phase IDs | Status |
|---|---|---|---|---|---|
| `app/src/main/java/com/example/game/traffic/TrafficTypes.kt` | Traffic vehicle slots, 21 AI states, lane descriptors, LOD tiers, congestion telemetry | `:app` (`game.traffic`) | `VehicleTypes`, `Math3D` | Phase 3.2, 3.3.4-R8 | Implemented & JVM-tested |
| `app/src/main/java/com/example/game/traffic/TrafficLaneManager.kt` | Directional multi-lane road geometry, Bezier turn arcs & roundabout paths | `:app` (`game.traffic`) | `RoadNetwork`, `TrafficTypes` | Phase 3.2 | Implemented & JVM-tested |
| `app/src/main/java/com/example/game/traffic/TrafficSignalManager.kt` | Authoritative mutually-exclusive Green/Yellow/All-Red intersection signals & crosswalk phase timing | `:app` (`game.traffic`) | `TrafficTypes` | Phase 3.2 | Implemented & JVM-tested |
| `app/src/main/java/com/example/game/traffic/IntersectionManager.kt` | Right-of-way, stop-line gating & roundabout priority rules | `:app` (`game.traffic`) | `TrafficSignalManager`, `TrafficLaneManager` | Phase 3.2 | Implemented & JVM-tested |
| `app/src/main/java/com/example/game/traffic/TrafficNavigationSystem.kt` | Autonomous lane-to-lane route selection & lane-change target planning | `:app` (`game.traffic`) | `TrafficLaneManager`, `IntersectionManager` | Phase 3.2 | Implemented & JVM-tested |
| `app/src/main/java/com/example/game/traffic/TrafficPerceptionSystem.kt` | Spatial-hash O(1) lead vehicle, crosswalk pedestrian & player obstacle perception | `:app` (`game.traffic`) | `TrafficTypes`, `NpcTypes` | Phase 3.2 | Implemented & JVM-tested |
| `app/src/main/java/com/example/game/traffic/TrafficDriverAI.kt` | IDM car-following, overtaking, positive-sign (`+1.0`) Stanley + pure-pursuit rate-limited steering (R8 repair) | `:app` (`game.traffic`) | `VehicleStabilitySpec`, `TrafficPerceptionSystem`, `IntersectionManager` | Phase 3.2, 3.3.4-R8 | Implemented (JVM-tested; hardware stability pending) |
| `app/src/main/java/com/example/game/traffic/TrafficVehicleController.kt` | Bridges AI commands to `VehiclePhysicsSystem`, bridge-aware elevation, post-collision grace, disabled-engine lockout | `:app` (`game.traffic`) | `VehiclePhysicsSystem`, `VehicleDamageSystem`, `VehicleStabilitySpec` | Phase 3.2, 3.3.4-R3, R5, R8 | Implemented (JVM-tested; hardware pending) |
| `app/src/main/java/com/example/game/traffic/TrafficIncidentManager.kt` | Collision hazard pause, lane-pullback suppression & stuck-vehicle recovery | `:app` (`game.traffic`) | `TrafficTypes`, `VehicleToVehicleCollisionSolver` | Phase 3.2, 3.3.4-R3 | Implemented & JVM-tested |
| `app/src/main/java/com/example/game/traffic/TrafficParkingManager.kt` | Roadside parking zone occupancy & anti-hijack ownership coordination | `:app` (`game.traffic`) | `TrafficTypes`, `VehicleTypes` | Phase 3.2 | Implemented & JVM-tested |
| `app/src/main/java/com/example/game/traffic/TrafficLodManager.kt` | 4-tier traffic LOD (`NEAR`/`MID`/`FAR`/`CULLED`) with R8 enter/exit distance hysteresis (`52/62`, `112/124`, `210/225 m`) | `:app` (`game.traffic`) | `VehicleStabilitySpec`, `TrafficTypes` | Phase 3.2, 3.3.4-R8 | Implemented & JVM-tested |
| `app/src/main/java/com/example/game/traffic/TrafficSpawnManager.kt` | Pooled traffic vehicle + seated NPC driver spawning scaled by density & adaptive budget | `:app` (`game.traffic`) | `TrafficLaneManager`, `VehicleTypes` | Phase 3.2, 3.3.4-R7, R8 | Implemented & JVM-tested |
| `app/src/main/java/com/example/game/traffic/TrafficPersistenceManager.kt` | Atomic local `traffic_state.json` (Schema v1) persistence | `:app` (`game.traffic`) | `TrafficTypes` | Phase 3.2 | Implemented & JVM-tested |
| `app/src/main/java/com/example/game/traffic/TrafficManager.kt` | Top-level autonomous traffic orchestrator & live GPS congestion feed; implements `com.example.game.future.TrafficManager` & `NpcTrafficCrosswalkCoordinator` (`TrafficManager.kt:37`) | `:app` (`game.traffic`) | All `traffic.*` modules, `FutureSystemInterfaces` | Phase 3.2–3.3.4-R8 | Implemented (JVM-tested; hardware pending) |

### 3.10 NPC Intelligence, Dialogue, Voice, Microphone & Social Relationships (33 Files)
| Relative Path | Purpose | Module | Key Dependencies | Feature / Phase IDs | Status |
|---|---|---|---|---|---|
| `app/src/main/java/com/example/game/npc/NpcTypes.kt` | Core NPC enums, visual presets (28), dialogue session state, voice/mic UI state & telemetry | `:app` (`game.npc`) | `Math3D`, `CharacterCustomization` | Phase 3.1–3.3.6 | Implemented & JVM-tested |
| `app/src/main/java/com/example/game/npc/NpcEntity.kt` | Zero-alloc pooled `NpcInstance` with navigation, paused activity snapshot, emotion, lip-sync & Phase 3.3.6 cached social primitives | `:app` (`game.npc`) | `NpcTypes`, `NpcEmotionTypes`, `NpcMemoryTypes`, `NpcRelationshipSocialSpec` | Phase 3.1–3.3.6 | Implemented & JVM-tested |
| `app/src/main/java/com/example/game/npc/NpcIdentityTypes.kt` | Persistent resident vs ambient identity & 4-axis personality traits (`friendliness`, `confidence`, `patience`, `aggression`) | `:app` (`game.npc`) | `NpcTypes` | Phase 3.3.1 | Implemented & JVM-tested |
| `app/src/main/java/com/example/game/npc/NpcIdentityCatalog.kt` | 16 handcrafted persistent district residents (2 per district) & >6,000 combinatorial ambient identity pools | `:app` (`game.npc`) | `NpcIdentityTypes`, `WorldTypes` | Phase 3.3.1 | Implemented & JVM-tested |
| `app/src/main/java/com/example/game/npc/NpcIdentityManager.kt` | Active 56-slot identity uniqueness guard, deterministic seeding & O(pool) despawn release | `:app` (`game.npc`) | `NpcIdentityCatalog` | Phase 3.3.1 | Implemented & JVM-tested |
| `app/src/main/java/com/example/game/npc/NpcMemoryTypes.kt` | 5-axis relationship scores (`friendship`, `trust`, `respect`, `fear`, `hostility`), 6 tiers, social events, repeat-streak tracking | `:app` (`game.npc`) | `NpcRelationshipSocialSpec` | Phase 3.3.4, 3.3.6 | Implemented & JVM-tested |
| `app/src/main/java/com/example/game/npc/NpcMemoryManager.kt` | Bounded memory store (16 persistent + 32 ambient LRU = 48 max, 6 events/NPC), diminishing returns, gradual recovery, O(1) `mutationVersion` cache sync | `:app` (`game.npc`) | `NpcMemoryTypes`, `NpcIdentityTypes`, `NpcRelationshipSocialSpec` | Phase 3.3.4, 3.3.6 | Implemented & JVM-tested |
| `app/src/main/java/com/example/game/npc/NpcRelationshipSocialSpec.kt` | 1:1 Kotlin mirror of `npc_relationship_social_specs.json` (6 stances, diminishing curve, recovery rates, avoidance/assistance rules) | `:app` (`game.npc`) | Kotlin stdlib | Phase 3.3.6 | Implemented & JVM-tested |
| `app/src/main/java/com/example/game/npc/NpcSocialBehaviorController.kt` | Zero-alloc ambient social decision controller (warm greetings, assistance readiness, calm fearful `YIELD`/`FLEE_DANGER`, hostile distancing) | `:app` (`game.npc`) | `NpcEntity`, `NpcRelationshipSocialSpec` | Phase 3.3.6 | Implemented & JVM-tested |
| `app/src/main/java/com/example/game/npc/NpcEmotionTypes.kt` | 6 emotions (`Happiness`, `Sadness`, `Anger`, `Fear`, `Surprise`, `Neutral`), facial expression uniform channels & 13 gestures | `:app` (`game.npc`) | `NpcTypes` | Phase 3.3.3 | Implemented & JVM-tested |
| `app/src/main/java/com/example/game/npc/NpcEmotionSystem.kt` | Exponential emotion blending/decay, social-directive & dialogue-turn emotion hooks, natural blinking & eye gaze | `:app` (`game.npc`) | `NpcEmotionTypes`, `NpcEntity`, `NpcRelationshipSocialSpec` | Phase 3.3.3–3.3.6 | Implemented & JVM-tested |
| `app/src/main/java/com/example/game/npc/NpcDialogueTypes.kt` | Branching dialogue nodes, selectable choices, `DialogueGraphProvider` stack interface & mood enums | `:app` (`game.npc`) | `NpcTypes`, `NpcEmotionTypes` | Phase 3.3.2–3.3.6 | Implemented & JVM-tested |
| `app/src/main/java/com/example/game/npc/NpcDialogueLibrary.kt` | Bespoke 16-resident profiles, district banter, multi-landmark directions, non-repeating returning variants, district assistance tips & reassurance replies | `:app` (`game.npc`) | `NpcDialogueTypes`, `NpcIdentityCatalog`, `NpcRelationshipSocialSpec` | Phase 3.3.2–3.3.6 | Implemented & JVM-tested |
| `app/src/main/java/com/example/game/npc/NpcDialogueEngine.kt` | Offline branching conversation engine realizing `NpcAdvancedDialogueProvider`, patience limits, anti-repetition rotation, `NODE_ASSISTANCE`/`NODE_REASSURE` | `:app` (`game.npc`) | `NpcDialogueLibrary`, `NpcMemoryManager`, `FutureSystemInterfaces` | Phase 3.3.2–3.3.6 | Implemented & JVM-tested |
| `app/src/main/java/com/example/game/npc/NpcVoiceDialogueSpec.kt` | 1:1 Kotlin mirror of `npc_voice_dialogue_specs.json` (16 resident voice presets, emotion/mood prosody) | `:app` (`game.npc`) | Kotlin stdlib | Phase 3.3.5-A | Implemented & JVM-tested |
| `app/src/main/java/com/example/game/npc/NpcVoiceManager.kt` | Offline `AndroidOfflineTtsBackend` (`!isNetworkConnectionRequired`) + deterministic `OfflineFormantVoiceFallbackBackend` via `OfflineStereoAudioMixer`, lip-sync envelope | `:app` (`game.npc`) | Android `TextToSpeech`, `OfflineStereoAudioMixer`, `NpcVoiceDialogueSpec` | Phase 3.3.5-A | Implemented (JVM-tested; hardware TTS pending) |
| `app/src/main/java/com/example/game/npc/NpcVoiceConversationSpec.kt` | 1:1 Kotlin mirror of `npc_voice_conversation_specs.json` (7 mic gates, 3-layer echo prevention, 8 topic intent rules) | `:app` (`game.npc`) | Kotlin stdlib | Phase 3.3.5-B | Implemented & JVM-tested |
| `app/src/main/java/com/example/game/npc/NpcSpeechRecognizerBackend.kt` | `NpcSpeechRecognitionBackend` interface + `AndroidOfflineSpeechRecognizerBackend` (`createOnDeviceSpeechRecognizer` API 31+ / `EXTRA_PREFER_OFFLINE` API 24–30) | `:app` (`game.npc`) | Android `SpeechRecognizer`, `Looper` | Phase 3.3.5-B | Implemented (JVM fake-tested; **hardware offline STT pack pending**) |
| `app/src/main/java/com/example/game/npc/NpcSpokenResponseInterpreter.kt` | Offline n-best spoken transcript matcher for branching topics, occupations, districts, landmarks, ordinals, voice commands, self-echo rejection (`>= 0.72`) | `:app` (`game.npc`) | `NpcVoiceConversationSpec`, `NpcDialogueTypes` | Phase 3.3.5-B | Implemented & JVM-tested |
| `app/src/main/java/com/example/game/npc/NpcVoiceConversationCoordinator.kt` | Enforces 7-gate mic authorization, hard half-duplex mutex, `0.38 s`/`0.22 s` acoustic echo guards, barge-in, cancellation, session `Auto-Turn` & graceful Text fallback | `:app` (`game.npc`) | `NpcSpeechRecognizerBackend`, `NpcSpokenResponseInterpreter`, `NpcVoiceManager` | Phase 3.3.5-B | Implemented (JVM-tested; hardware mic pending) |
| `app/src/main/java/com/example/game/npc/NpcInteractionSystem.kt` | Proximity prompt, dialogue session lifecycle, pause/resume NPC activity, voice/mic & 5-axis memory integration | `:app` (`game.npc`) | `NpcDialogueEngine`, `NpcMemoryManager`, `NpcVoiceManager`, `NpcVoiceConversationCoordinator`, `NpcEmotionSystem` | Phase 3.1–3.3.6 | Implemented & JVM-tested |
| `app/src/main/java/com/example/game/npc/NpcNavigationSystem.kt` | Sidewalk/crosswalk/activity graph & A* pathfinding across 8 districts | `:app` (`game.npc`) | `WorldManager`, `NpcTypes` | Phase 3.1 | Implemented & JVM-tested |
| `app/src/main/java/com/example/game/npc/NpcPerceptionSystem.kt` | Player proximity/sprint/horn/near-miss detection & vehicle danger awareness (ignores autonomous AI horns) | `:app` (`game.npc`) | `NpcEntity`, `VehicleTypes`, `TrafficTypes` | Phase 3.1, 3.3.4 | Implemented & JVM-tested |
| `app/src/main/java/com/example/game/npc/NpcBehaviorSystem.kt` | Hybrid pedestrian AI, crosswalk signal compliance, social avoidance/greeting integration, R4 obstacle avoidance & stuck recovery | `:app` (`game.npc`) | `NpcSocialBehaviorController`, `NpcMemoryManager`, `NpcEmotionSystem`, `PedestrianCollisionSolver` | Phase 3.1–3.3.6 | Implemented & JVM-tested |
| `app/src/main/java/com/example/game/npc/NpcController.kt` | Pedestrian locomotion integration, grounded knockback deceleration & safe wall/vehicle resolution order | `:app` (`game.npc`) | `PedestrianCollisionSolver`, `WorldManager`, `NpcEntity` | Phase 3.1, 3.3.4-R4 | Implemented & JVM-tested |
| `app/src/main/java/com/example/game/npc/NpcAnimationSystem.kt` | 43-clip NPC animation selection, head look-at, clamped posture overlays, spatial footstep heel-strike triggers | `:app` (`game.npc`) | `SkeletalAnimator`, `NpcEmotionSystem`, `NpcAudioManager` | Phase 3.1, 3.3.3, 3.3.4-R6 | Implemented & JVM-tested |
| `app/src/main/java/com/example/game/npc/NpcAudioManager.kt` | Spatial stereo NPC footsteps (`1.8..18.0 m`, LPF, inside-vehicle muffling, max 5 voices) & ambient chatter | `:app` (`game.npc`) | `OfflineStereoAudioMixer`, `OfflineWavBank`, `FootstepAudioSpec` | Phase 3.1, 3.3.4-R6 | Implemented (JVM-tested; hardware audio pending) |
| `app/src/main/java/com/example/game/npc/NpcScheduleManager.kt` | Single-occupancy activity point allocation (benches, kiosks, overlooks, beach spots) with personality dwell | `:app` (`game.npc`) | `WorldManager`, `NpcIdentityTypes` | Phase 3.1, 3.3.1 | Implemented & JVM-tested |
| `app/src/main/java/com/example/game/npc/NpcLodManager.kt` | 4-tier NPC LOD (`NEAR_HIGH`, `MID`, `FAR`, `CULLED`) gating facial shaders & posture detail | `:app` (`game.npc`) | `NpcEntity`, `PerformanceMonitor` | Phase 3.1, 3.3.3, 3.3.4-R7 | Implemented & JVM-tested |
| `app/src/main/java/com/example/game/npc/NpcSpawnManager.kt` | District-authentic spawning of 16 persistent residents & ambient pedestrians with safe collision clearance | `:app` (`game.npc`) | `NpcIdentityManager`, `WorldManager`, `PedestrianCollisionSolver` | Phase 3.1, 3.3.1, 3.3.4-R4 | Implemented & JVM-tested |
| `app/src/main/java/com/example/game/npc/NpcPopulationManager.kt` | Active 56-slot NPC pool lifecycle & density scaling | `:app` (`game.npc`) | `NpcSpawnManager`, `NpcLodManager` | Phase 3.1, 3.3.4-R7 | Implemented & JVM-tested |
| `app/src/main/java/com/example/game/npc/NpcPersistenceManager.kt` | Atomic local `npc_state.json` (Schema v4 with backward-compatible v1/v2/v3 parsing) | `:app` (`game.npc`) | `NpcMemoryManager`, `NpcIdentityManager`, `NpcRelationshipSocialSpec` | Phase 3.1, 3.3.1, 3.3.4, 3.3.6 | Implemented & JVM-tested |
| `app/src/main/java/com/example/game/npc/NpcManager.kt` | Top-level NPC simulation orchestrator tying population, perception, behavior, social recovery, voice/mic & persistence; implements `com.example.game.future.NpcManager` (`NpcManager.kt:31`) | `:app` (`game.npc`) | All `npc.*` modules, `FutureSystemInterfaces` | Phase 3.1–3.3.6 | Implemented (JVM-tested; hardware pending) |

### 3.11 Jetpack Compose UI Layer (15 Files)
| Relative Path | Purpose | Module | Key Dependencies | Feature / Phase IDs | Status |
|---|---|---|---|---|---|
| `app/src/main/java/com/example/game/ui/GameViewport.kt` | `AndroidView` hosting `GLSurfaceView` + `InfinityRenderer` with R7 dispose safety | `:app` (`game.ui`) | `InfinityRenderer`, `GameManager` | Phase 1, 3.3.4-R7 | Implemented (hardware GL pending) |
| `app/src/main/java/com/example/game/ui/MainMenuScreen.kt` | Main Menu (`Continue`, `New Game`, `Customize`, `Settings`, `About`, `Exit`; honestly disabled `Story Mode` [Planned] & `Online Mode` [Unavailable]) | `:app` (`game.ui`) | Compose M3, `res/drawable/img_menu_backdrop_*` | Phase 1–3.3.6 | Implemented (Compose Robolectric blocked; JVM/build verified) |
| `app/src/main/java/com/example/game/ui/HudOverlay.kt` | On-foot HUD: vitals, minimap, joystick, jump/sprint/crouch, camera look pad, compact `52 dp` `npc_interact_button`, `enter_vehicle_button`, garage trigger, dialogue overlay host | `:app` (`game.ui`) | `MinimapCanvas`, `NpcDialogueOverlay`, `InputManager` | Phase 1–3.3.6 | Implemented (JVM/build verified; hardware touch pending) |
| `app/src/main/java/com/example/game/ui/DrivingHudLayoutSpec.kt` | 1:1 Kotlin mirror of `hud_layout_specs.json` (5 screen classes, non-overlap guarantees) | `:app` (`game.ui`) | Kotlin stdlib | Phase 3.3.4-R10 | Implemented & JVM-tested |
| `app/src/main/java/com/example/game/ui/DrivingHudOverlay.kt` | Responsive `BoxWithConstraints` driving HUD inside `safeDrawing` (3-slot flex top row, non-overlapping GPS, minimap distance chip, isolated `EXIT`, 1-tap controls drawer) | `:app` (`game.ui`) | `DrivingHudLayoutSpec`, `DrivingHudControls`, `MinimapCanvas` | Phase 2.3, 3.3.4-R5, R10 | Implemented (JVM-tested; hardware layout pending) |
| `app/src/main/java/com/example/game/ui/DrivingHudControls.kt` | Modular multi-touch steering presets (`Buttons`, `Virtual Wheel`, `Analog Stick`, `Tilt`), pedals, gear shift, camera orbit pad (`requireUnconsumed = true` + `6 dp` slop) | `:app` (`game.ui`) | `VehicleInputManager`, `DrivingHudLayoutSpec` | Phase 3.3.4-R10 | Implemented (JVM-tested; hardware multi-touch pending) |
| `app/src/main/java/com/example/game/ui/MinimapCanvas.kt` | Canvas minimap rendering roads, player/vehicle heading, NPC/traffic markers & Dijkstra GPS polyline | `:app` (`game.ui`) | `WorldManager`, `RoadNetwork` | Phase 1, 2.2, 2.3, 3.2 | Implemented (hardware pending) |
| `app/src/main/java/com/example/game/ui/WorldMapScreen.kt` | Fullscreen interactive 600m × 600m World Map with district filters, landmark pins, live traffic congestion & waypoint placement | `:app` (`game.ui`) | `WorldManager`, `TrafficManager` | Phase 2.2, 2.3, 3.2 | Implemented (hardware pending) |
| `app/src/main/java/com/example/game/ui/NpcDialogueOverlay.kt` | Branching NPC conversation card (identity, mood, Phase 3.3.6 compact 5-axis relationship strip, Voice/Text switcher, Replay/Stop, mic controls, `1`–`4` shortcuts) | `:app` (`game.ui`) | `NpcVoiceMicControls`, `NpcTypes` | Phase 3.3.2–3.3.6 | Implemented (JVM-tested; hardware UI pending) |
| `app/src/main/java/com/example/game/ui/NpcVoiceMicControls.kt` | `>= 48 dp` Speak/Interrupt/Cancel mic control bar, live RMS bars, partial transcript, session `Auto-Turn`, graceful Text fallback banner | `:app` (`game.ui`) | `NpcTypes`, `NpcVoiceConversationSpec` | Phase 3.3.5-B | Implemented (JVM-tested; hardware mic pending) |
| `app/src/main/java/com/example/game/ui/CharacterCustomizationScreen.kt` | 3D turntable character customization studio (body, skin, hair, outfit, colors) | `:app` (`game.ui`) | `CharacterCustomization`, `GameViewport` | Phase 2.1-R1 | Implemented (hardware approved in 2.1-R1) |
| `app/src/main/java/com/example/game/ui/VehicleCustomizationOverlay.kt` | 3D Garage customization & full repair (`100%` preserving paint/rims) overlay | `:app` (`game.ui`) | `VehicleTypes`, `VehicleManager` | Phase 2.3, 3.3.4-R5 | Implemented (hardware pending) |
| `app/src/main/java/com/example/game/ui/SettingsScreen.kt` | Settings v8 UI (presets, hardware tier recommend, 30/45/60 FPS cap, graphics, audio, driving, NPC voice/population, traffic, offline crash diagnostics) | `:app` (`game.ui`) | `SettingsManager`, `CrashDiagnosticsManager` | Phase 1–3.3.5-A | Implemented (hardware pending) |
| `app/src/main/java/com/example/game/ui/PauseOverlay.kt` | In-game Pause menu (`Resume`, `Save Game`, `World Map`, `Settings`, `Main Menu`) | `:app` (`game.ui`) | `GameManager` | Phase 1–3.3.6 | Implemented (hardware pending) |
| `app/src/main/java/com/example/game/ui/AboutScreen.kt` | Project Infinity build revision, credits & offline architecture info | `:app` (`game.ui`) | `BuildConfig` | Phase 1–3.3.6 | Implemented |

---

## 4. Test Files (`app/src/test/` [29 Files] & `app/src/androidTest/` [1 File])

| Relative Path | Purpose | Suite Type | Last Verified Result | Feature / Phase IDs |
|---|---|---|---|---|
| `app/src/test/java/com/example/ExampleUnitTest.kt` | Baseline sanity unit test (1 test) | Pure JVM | PASS (1/1) | Baseline |
| `app/src/test/java/com/example/game/Phase1EngineSystemsTest.kt` | Core engine, math, camera, save, settings tests (13 tests) | Pure JVM | PASS (13/13) | Phase 1 |
| `app/src/test/java/com/example/game/Phase21CharacterAndGltfTest.kt` | glTF loader, 20-bone skinning, customization tests (12 tests) | Pure JVM | PASS (12/12) | Phase 2.1-R1 |
| `app/src/test/java/com/example/game/Phase22ExpandedWorldTest.kt` | 600m world, 8 districts, streaming, shader `uTime` guard (10 tests) | Pure JVM | PASS (10/10) | Phase 2.2 |
| `app/src/test/java/com/example/game/Phase23VehicleSystemTest.kt` | 8 vehicles, physics, GPS, Garage, Save v3 tests (11 tests) | Pure JVM | PASS (11/11) | Phase 2.3 |
| `app/src/test/java/com/example/game/Phase24GraphicsAndAnimationTest.kt` | PBR shaders, lighting, 29+ anims, Settings v5 tests (9 tests) | Pure JVM | PASS (9/9) | Phase 2.4 |
| `app/src/test/java/com/example/game/Phase31NpcPopulationTest.kt` | 43-clip NPCs, sidewalk/crosswalk nav, LOD, persistence (7 tests) | Pure JVM | PASS (7/7) | Phase 3.1 |
| `app/src/test/java/com/example/game/Phase32AutonomousTrafficTest.kt` | Signals, IDM traffic, overtaking, occupancy, congestion (10 tests) | Pure JVM | PASS (10/10) | Phase 3.2 |
| `app/src/test/java/com/example/game/Phase331NpcIdentityAndPersonalityTest.kt` | 16 residents, >6k ambient names, 4-axis traits, Schema v2 (5 tests) | Pure JVM | PASS (5/5) | Phase 3.3.1 |
| `app/src/test/java/com/example/game/Phase332InteractiveConversationsTest.kt` | Branching dialogue, activity pause/resume, anti-repetition (4 tests) | Pure JVM | PASS (4/4) | Phase 3.3.2 |
| `app/src/test/java/com/example/game/Phase333NpcEmotionsAndGesturesTest.kt` | 6 emotions, facial uniforms, clamped posture, gestures (7 tests) | Pure JVM | PASS (7/7) | Phase 3.3.3 |
| `app/src/test/java/com/example/Phase334NpcMemoryAndRelationshipsTest.kt` | Bounded memory, returning recognition, apology repair, Schema v3 (8 tests) | Pure JVM | PASS (8/8) | Phase 3.3.4 |
| `app/src/test/java/com/example/Phase334O1MeshOptimizerTest.kt` | `env_infinity_fountain.glb` MeshOptimizer parity & perf metrics (6 tests) | Pure JVM | PASS (6/6) | Phase 3.3.4-O1 |
| `app/src/test/java/com/example/Phase334O2VehicleMeshOptimizerTest.kt` | `vehicle_sports_car.glb` MeshOptimizer parity & untouched peers (6 tests) | Pure JVM | PASS (6/6) | Phase 3.3.4-O2 |
| `app/src/test/java/com/example/Phase334R1VehicleCollisionRepairTest.kt` | On-foot player-to-vehicle OBB collision & safe exit (6 tests) | Pure JVM | PASS (6/6) | Phase 3.3.4-R1 |
| `app/src/test/java/com/example/Phase334R2MotorcyclePhysicsRepairTest.kt` | Motorcycle 285 kg progressive launch/steering/lean/braking (8 tests) | Pure JVM | PASS (8/8) | Phase 3.3.4-R2 |
| `app/src/test/java/com/example/Phase334R3VehicleToVehicleCollisionTest.kt` | 2D SAT V2V OBB collision, anti-tunneling, directional damage (8 tests) | Pure JVM | PASS (8/8) | Phase 3.3.4-R3 |
| `app/src/test/java/com/example/Phase334R4PedestrianCollisionRepairTest.kt` | Player-NPC, crowd hash, swept vehicle-NPC & wall-safe push (8 tests) | Pure JVM | PASS (8/8) | Phase 3.3.4-R4 |
| `app/src/test/java/com/example/Phase334R5VehicleEngineAndRecoveryTest.kt` | Authoritative `VehicleEngineState`, lockout, audio, recovery (8 tests) | Pure JVM | PASS (8/8) | Phase 3.3.4-R5 |
| `app/src/test/java/com/example/Phase334R6FootstepAudioRepairTest.kt` | 33 WAVs, 5-surface sampling, heel-strike phase, spatial NPC steps (8 tests) | Pure JVM | PASS (8/8) | Phase 3.3.4-R6 |
| `app/src/test/java/com/example/Phase334R7PerformanceAndStabilityTest.kt` | FramePacer, memory-pressure floor, crash diagnostics & safe-mode (9 tests) | Pure JVM | PASS (9/9) | Phase 3.3.4-R7 |
| `app/src/test/java/com/example/Phase335ANpcVoiceConversationTest.kt` | Offline TTS/formant voices, prosody, compact HUD, Settings v8 (10 tests) | Pure JVM | PASS (10/10) | Phase 3.3.5-A |
| `app/src/test/java/com/example/Phase334R8VehicleStabilityRepairTest.kt` | Positive traffic steer, LOD hysteresis, 30/45/60 FPS stability (6 tests) | Pure JVM | PASS (6/6) | Phase 3.3.4-R8 |
| `app/src/test/java/com/example/Phase334R9EnvironmentCollisionRepairTest.kt` | Trash bin/solid props, OBB-vs-AABB, bridges/curbs @ 30/45/60 FPS (6 tests) | Pure JVM | PASS (6/6) | Phase 3.3.4-R9 |
| `app/src/test/java/com/example/Phase334R10DrivingHudLayoutTest.kt` | Responsive non-overlap HUD math, all 8 vehicles & 4 cameras (6 tests) | Pure JVM | PASS (6/6) | Phase 3.3.4-R10 |
| `app/src/test/java/com/example/Phase335BMicrophoneNpcConversationTest.kt` | 7-gate mic auth, 3-layer echo guard, offline intent, Text fallback (7 tests) | Pure JVM | PASS (7/7) | Phase 3.3.5-B |
| `app/src/test/java/com/example/Phase336NpcRelationshipSocialTest.kt` | 5-axis dynamics, diminishing returns, avoidance/tips, Schema v4 (7 tests) | Pure JVM | PASS (7/7) | Phase 3.3.6 |
| `app/src/test/java/com/example/ExampleRobolectricTest.kt` | Baseline Robolectric test | Robolectric | **BLOCKED** (Maven Central HTTP 429) | Baseline |
| `app/src/test/java/com/example/game/GameUiRobolectricTest.kt` | Compose UI Robolectric verification suite | Robolectric | **BLOCKED** (Maven Central HTTP 429) | Phase 1–3.3.x |
| `app/src/androidTest/java/com/example/ExampleInstrumentedTest.kt` | Default AndroidX instrumented package check (`BuildConfig.APPLICATION_ID`) | Instrumented | **NOT RUN** (no emulator/ADB in container) | Baseline |

---

## 5. Bundled Runtime Assets (`app/src/main/assets/`, 58 Files)

### 5.1 3D glTF 2.0 Models (11 Files)
- `app/src/main/assets/models/character_male.glb` — 20-bone skinned male rig (3,604 tris, 43 clips, 6 PNGs) · Phase 2.1-R1 / 2.4 / 3.1 · Validated (`validate_glbs.py` PASS)
- `app/src/main/assets/models/character_female.glb` — 20-bone skinned female rig (3,604 tris, 43 clips, 6 PNGs) · Phase 2.1-R1 / 2.4 / 3.1 · Validated (`validate_glbs.py` PASS)
- `app/src/main/assets/models/environment/env_infinity_fountain.glb` — MeshOptimizer v1.3 static Infinity Park fountain (`210,332 B`, 5,900 tris) · Phase 3.3.4-O1 · Validated (`validate_environment_glbs.py` PASS)
- `app/src/main/assets/models/vehicles/vehicle_sports_car.glb` — MeshOptimizer v1.3 *Veloce Apex GT* (`107,984 B`) · Phase 2.3 / 2.4 / 3.3.4-O2 · Validated (`validate_vehicle_glbs.py` PASS)
- `app/src/main/assets/models/vehicles/vehicle_luxury_sedan.glb` — *Aurelia Sovereign* (`110,184 B`) · Phase 2.3 / 2.4 · Validated PASS
- `app/src/main/assets/models/vehicles/vehicle_compact_hatchback.glb` — *Kova Pulse* (`105,952 B`) · Phase 2.3 / 2.4 · Validated PASS
- `app/src/main/assets/models/vehicles/vehicle_suv.glb` — *Titan Horizon* (`112,028 B`) · Phase 2.3 / 2.4 · Validated PASS
- `app/src/main/assets/models/vehicles/vehicle_pickup_truck.glb` — *Bramwell Ridge* (`109,704 B`) · Phase 2.3 / 2.4 · Validated PASS
- `app/src/main/assets/models/vehicles/vehicle_delivery_van.glb` — *Metro Cargo* (`103,464 B`) · Phase 2.3 / 2.4 · Validated PASS
- `app/src/main/assets/models/vehicles/vehicle_motorcycle.glb` — *Strada Volt 900* (`62,028 B`) · Phase 2.3 / 2.4 · Validated PASS
- `app/src/main/assets/models/vehicles/vehicle_bicycle.glb` — *Veloce Trail 21* (`52,900 B`) · Phase 2.3 / 2.4 · Validated PASS

### 5.2 Offline Footstep & Movement Audio Pack (34 Files)
- `app/src/main/assets/audio/footsteps/manifest.json` — WAV clip manifest (CC0-1.0, 22,050 Hz 16-bit mono PCM) · Phase 3.3.4-R6
- `app/src/main/assets/audio/footsteps/jump_01.wav` .. `jump_03.wav` (3 jump push-off WAVs) · Validated PASS
- `app/src/main/assets/audio/footsteps/land_{asphalt,concrete,grass,indoor_floor,sand}_{01,02}.wav` (10 landing WAVs) · Validated PASS
- `app/src/main/assets/audio/footsteps/step_{asphalt,concrete,grass,indoor_floor,sand}_{01..04}.wav` (20 footstep WAVs) · Validated PASS (`33/33`, `271,926 bytes` raw)

### 5.3 Portable Cross-Platform JSON Specifications (13 Files)
- `app/src/main/assets/specs/vehicle_collision_specs.json` (Phase 3.3.4-R1)
- `app/src/main/assets/specs/motorcycle_physics_spec.json` (Phase 3.3.4-R2)
- `app/src/main/assets/specs/vehicle_impact_specs.json` (Phase 3.3.4-R3)
- `app/src/main/assets/specs/pedestrian_collision_specs.json` (Phase 3.3.4-R4)
- `app/src/main/assets/specs/vehicle_health_recovery_specs.json` (Phase 3.3.4-R5)
- `app/src/main/assets/specs/character_footstep_audio_specs.json` (Phase 3.3.4-R6)
- `app/src/main/assets/specs/performance_stability_specs.json` (Phase 3.3.4-R7)
- `app/src/main/assets/specs/npc_voice_dialogue_specs.json` (Phase 3.3.5-A)
- `app/src/main/assets/specs/vehicle_stability_specs.json` (Phase 3.3.4-R8)
- `app/src/main/assets/specs/environment_collision_specs.json` (Phase 3.3.4-R9)
- `app/src/main/assets/specs/hud_layout_specs.json` (Phase 3.3.4-R10)
- `app/src/main/assets/specs/npc_voice_conversation_specs.json` (Phase 3.3.5-B)
- `app/src/main/assets/specs/npc_relationship_social_specs.json` (Phase 3.3.6)

---

## 6. Android Resources (`app/src/main/res/`, 24 Files)

- **Drawables (4):** `ic_launcher_background.xml`, `ic_launcher_foreground.xml`, `img_launcher_fg_1797127654421.jpg`, `img_menu_backdrop_1797127670486.jpg`
- **Bundled Fonts (3):** `font/inter.ttf`, `font/jetbrains_mono.ttf`, `font/space_grotesk.ttf`
- **Adaptive & Density Mipmaps (12):** `mipmap-anydpi-v26/{ic_launcher,ic_launcher_round}.xml`, `mipmap-{mdpi,hdpi,xhdpi,xxhdpi,xxxhdpi}/{ic_launcher,ic_launcher_round}.png`
- **Values & XML Rules (5):** `values/colors.xml`, `values/strings.xml`, `values/themes.xml`, `xml/backup_rules.xml`, `xml/data_extraction_rules.xml`

---

## 7. Offline Asset Generation, Optimization & Validation Tools (`tools/`, 14 Tracked Files)

| Relative Path | Purpose | Dependencies | Feature / Phase IDs | Status |
|---|---|---|---|---|
| `tools/generate_character_glbs.py` | Procedural 43-clip Male/Female GLB generator | Python 3 | Phase 2.1-R1, 2.4, 3.1 | Active tool |
| `tools/generate_vehicle_glbs.py` | Procedural 8-category sculpted vehicle GLB generator | Python 3 | Phase 2.3, 2.4 | Active tool |
| `tools/generate_environment_glbs.py` | Procedural Infinity Park fountain GLB generator | Python 3 | Phase 3.3.4-O1 | Active tool |
| `tools/generate_footstep_audio_assets.py` | Procedural 33-clip CC0-1.0 movement WAV synthesizer | Python 3 | Phase 3.3.4-R6 | Active tool |
| `tools/optimize_environment_glb.py` | MeshOptimizer (`gltfpack -noq`) static prop optimizer & verifier | Python 3, `gltfpack` v1.3 | Phase 3.3.4-O1 | Active tool |
| `tools/optimize_vehicle_glb.py` | MeshOptimizer (`gltfpack -noq`) sports car optimizer & verifier | Python 3, `gltfpack` v1.3 | Phase 3.3.4-O2 | Active tool |
| `tools/validate_glbs.py` | Character GLB skinning/bounds/clip validator | Python 3 | Phase 2.1-R1–3.1 | Verified PASS (2/2) |
| `tools/validate_vehicle_glbs.py` | Vehicle GLB geometry/slot/size validator | Python 3 | Phase 2.3–3.3.4-O2 | Verified PASS (8/8) |
| `tools/validate_environment_glbs.py` | Static environment GLB & ACMR/ATVR validator | Python 3 | Phase 3.3.4-O1 | Verified PASS (1/1) |
| `tools/validate_footstep_audio.py` | 33-clip WAV PCM format/duration/ZCR validator | Python 3 | Phase 3.3.4-R6 | Verified PASS (33/33) |
| `tools/source_models/env_infinity_fountain_unoptimized.glb` | Pre-MeshOptimizer reference fountain GLB | None | Phase 3.3.4-O1 | Reference archive |
| `tools/source_models/vehicle_sports_car_unoptimized.glb` | Pre-MeshOptimizer reference sports car GLB | None | Phase 3.3.4-O2 | Reference archive |
| `tools/meshopt_reports/env_infinity_fountain_report.json` | Recorded MeshOptimizer FIFO-16/32 metrics report | None | Phase 3.3.4-O1 | Evidence artifact |
| `tools/meshopt_reports/vehicle_sports_car_report.json` | Recorded MeshOptimizer FIFO-16/32 & fetch metrics report | None | Phase 3.3.4-O2 | Evidence artifact |

---

## 8. Generated, Cache & Platform Directories (Registered Separately)

| Directory / File | Classification | Observed Size | Notes |
|---|---|---|---|
| `.gradle/` | Gradle build/config cache | `~1.6 MB` | Generated by Gradle 9.3.1 |
| `.kotlin/` | Kotlin daemon session cache | `< 1 MB` | Generated by Kotlin compiler |
| `build/` | Root Gradle reports (`configuration-cache`, `problems`) | `< 1 MB` | Generated during Gradle runs |
| `app/build/` | Compiled classes, intermediate APKs, test reports, `outputs/apk/debug/app-debug.apk` (`21,009,277 B`) | `~108 MB` | Generated build outputs |
| `.build-outputs/` | AI Studio platform build output mirror | `~21 MB` | Platform-managed |
| `.aistudio/` | AI Studio session/artifact metadata | `~294 KB` | Platform-managed |
| `tools/__pycache__/optimize_environment_glb.cpython-311.pyc` | Python bytecode cache | `29,043 B` | Generated when running Python validators |

---

## 9. Inaccessible Paths, Environment Limits & Coverage Gaps

1. **No `.git` History in Container:** Workspace contains no `.git` directory; commit hashes and git-diff dirty tracking are unavailable inside this container (deterministic file listing + SHA-256 manifest provided instead).
2. **No Physical Android Device / ADB / Emulator Access:** Cloud build container has no ADB or Realme 12X 5G hardware; instrumented tests (`app/src/androidTest/`) and all 125 physical hardware checks (`PENDING_DEVICE_TESTS.md`) cannot run here.
3. **Maven Central Rate-Limit (`HTTP 429`) on Robolectric SDK Jars:** `ExampleRobolectricTest` and `GameUiRobolectricTest` compile but cannot execute in this container because Robolectric's runtime download of `android-all-instrumented` jars is blocked by Maven Central `HTTP 429`.
4. **Missing Prompt Pack Modules (`05`–`30`):** Only `README.md`, `CONTROL-COMMANDS.md`, `DOT-INDEPENDENT-QA.md`, and Parts `00`–`04` are uploaded in `docs/prompt-pack/`; Parts `05`–`30` are not yet present in the workspace.
5. **External Desktop Projects (`Linux` / `Windows` Godot 4):** Not present in this Android workspace (Android repo stores 13 shared JSON specs + 33 WAVs + 11 GLBs only; desktop repos are out of container scope).
