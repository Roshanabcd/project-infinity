# Project Infinity: Open World — Audited Capability Matrix (`INFINITY_CAPABILITIES.md`)

> **Task ID:** `AUDIT-01` (Part 01 — File and Capability Audit)  
> **Audit Date:** 2026-12-18 (UTC)  
> **Observed Build Revision:** `BUILD_REVISION = "PHASE-3.3.6"`, `versionName = "3.3.6"`, `versionCode = 26`, `applicationId = "com.aistudio.projectinfinity.vqxkrm"`  
> **Status Taxonomy:**
> - `verified` — Verified end-to-end on real target runtime/hardware or pure deterministic build artifact (explicitly noting whether hardware-approved or JVM/asset-only).
> - `implemented-unverified` — Implemented in source code and passing container pure-JVM/asset checks, **NOT yet independently verified on physical Realme 12X 5G hardware or by Dot**.
> - `partial` — Only a subset of the planned scope is implemented.
> - `missing` — Not implemented (locked future phase or unstarted integration).
> - `broken` — Known failing behavior reproduced in current code.
> - `blocked` — Cannot be executed/verified in this container due to an external environment blocker.
> - `unknown` — Evidence insufficient to classify without hardware observation.

---

## 1. Observable Player Actions & Gameplay Subsystems

| # | Capability / Player Action | Key Files & Entry Points | Automated Tests & Evidence | Audited Status | Observed Defects / Notes |
|---|---|---|---|---|---|
| 1 | **App Launch, Main Menu, Pause, About & Offline Packaging** | `MainActivity.kt`, `MainMenuScreen.kt`, `PauseOverlay.kt`, `AboutScreen.kt`, `AndroidManifest.xml` | Build PASS (`app-debug.apk` `21,009,277 B`); `AndroidManifest.xml` has zero `INTERNET` permission; `GameUiRobolectricTest` **BLOCKED** (HTTP 429) | `implemented-unverified` (Phase 1 baseline approved on hardware; v3.3.6 UI unverified on hardware) | `Story Mode` (`menu_story_mode_button`) and `Online Mode` (`menu_online_mode_button`) are honestly disabled (`enabled = false`, `onClick = {}`) with `PLANNED`/`UNAVAILABLE` badges — zero fake success behavior. |
| 2 | **3D OpenGL ES 3.0 Engine, PBR Shaders, Lighting & Post-FX** | `InfinityRenderer.kt`, `ShaderProgram.kt`, `LightingSystem.kt`, `AssetManager.kt`, `GameViewport.kt` | `Phase1EngineSystemsTest` (13/13), `Phase22ExpandedWorldTest` (`uTime` guard), `Phase24GraphicsAndAnimationTest` (9/9) | `implemented-unverified` (Phase 1 approved; Phase 2.4 PBR/post-FX pending `P24-01`–`P24-10`) | GLES 3.0 hardware rendering on Realme 12X 5G cannot be executed inside headless container. |
| 3 | **Character 3D Rigging, 43 Animations & Customization Studio** | `CharacterCustomizationScreen.kt`, `CharacterCustomization.kt`, `GltfLoader.kt`, `SkeletalAnimator.kt`, `CharacterRenderer.kt`, `character_{male,female}.glb` | `Phase21CharacterAndGltfTest` (12/12), `validate_glbs.py` (2/2 PASS, `bindErr=0.000000m`, 43 clips) | `verified` (Phase 2.1-R1 hardware-approved) / `implemented-unverified` (Phase 2.4/3.1 vehicle & NPC clips) | 20-bone GPU skinning repair approved on hardware; newer vehicle/NPC animation clips await hardware check. |
| 4 | **On-Foot Movement, Stamina, Camera & Footstep Audio** | `PlayerController.kt`, `AnimationManager.kt`, `CameraManager.kt`, `InputManager.kt`, `PhysicsSystem.kt`, `AudioManager.kt`, `OfflineWavBank.kt`, `OfflineStereoAudioMixer.kt`, `HudOverlay.kt` | `Phase1EngineSystemsTest`, `Phase334R1*`, `Phase334R4*`, `Phase334R6FootstepAudioRepairTest` (8/8), `validate_footstep_audio.py` (33/33 WAVs PASS) | `implemented-unverified` (R1/R4/R6 pending `P334R1/R4/R6`) | **Audit observation:** `HudOverlay.kt:158` on-foot `camera_look_pad` still uses `awaitFirstDown(requireUnconsumed = false)` (unlike `DrivingHudControls` R10 `requireUnconsumed = true` + `6 dp` slop). Worth evaluating during Part 11/24. |
| 5 | **600m × 600m 8-District World, Terrain, 36-Sector Streaming & World Map** | `WorldManager.kt`, `WorldStreamer.kt`, `TerrainSystem.kt`, `RoadNetwork.kt`, `UrbanDistrictBuilders.kt`, `OuterDistrictBuilders.kt`, `WorldMapScreen.kt`, `MinimapCanvas.kt` | `Phase22ExpandedWorldTest` (10/10), `Phase334R7*` (3.5 m hysteresis & CPU cache trim) | `implemented-unverified` (Phase 2.2 baseline; R7 streaming & high-speed driving streaming pending `P23-09`, `P334R7`) | Predictive velocity-leading streaming & low-RAM eviction implemented; hardware memory/stutter check pending. |
| 6 | **Vehicle Spawning, Entry/Exit & 8 Vehicle Categories** | `VehicleManager.kt`, `VehicleSpawnManager.kt`, `VehicleController.kt`, `VehicleAssetManager.kt`, `HudOverlay.kt`, `vehicle_*.glb` | `Phase23VehicleSystemTest` (11/11), `Phase334R1*`, `Phase334R5*`, `Phase334R9*`, `validate_vehicle_glbs.py` (8/8 PASS) | `implemented-unverified` (`P23-01`–`P23-02`, `P334R1` pending) | **Audit observation (relevant to reported unintended entry):** `VehicleController.kt:32` uses `INTERACT_RANGE_METERS = 4.6f` radius without facing/line-of-sight check, and `HudOverlay.kt:515-524` places single-tap `enter_vehicle_button` at `BottomCenter` immediately beside `npc_interact_button` above `camera_look_pad`. Needs real hardware check in Part 08. |
| 7 | **Driving Physics, Motorcycle Handling & R8 Stability** | `VehiclePhysicsSystem.kt`, `MotorcyclePhysicsSpec.kt`, `VehicleStabilitySpec.kt`, `VehicleAnimationManager.kt`, `VehicleRenderer.kt`, `VehicleCameraManager.kt` | `Phase334R2MotorcyclePhysicsRepairTest` (8/8), `Phase334R8VehicleStabilityRepairTest` (6/6) | `implemented-unverified` (`P23-03`–`P23-07`, `P334R2`, `P334R8` pending) | Code implements `285 kg` progressive launch (`15.66 km/h @ 0.95 s`, `47 km/h @ 2.25 s`) and smoothed render poses, but physical Realme 12X 5G driving feel is **unverified**. |
| 8 | **Vehicle Engine Audio & Driving SFX** | `VehicleAudioManager.kt` (`VehicleSoundSynthesizer`, `AudioTrack.MODE_STATIC`), `VehicleHealthRecoverySpec.kt` | `Phase23VehicleSystemTest`, `Phase334R5VehicleEngineAndRecoveryTest` (8/8) | `implemented-unverified` (**hardware risk flagged**) | **Audit observation (explains reported weak/missing engine audio):** `VehicleAudioManager.kt:28-35, 351, 402-403` synthesizes low-frequency sine fundamentals (`40–90 Hz`) scaled by `lastVolume * (0.20f + throttle * 0.26f)` on a single mono `MODE_STATIC` `AudioTrack` (`setVolume` `~0.14–0.32`). Phone micro-speakers heavily attenuate `< 150 Hz` tones. Requires physical verification & likely repair in Part 07. |
| 9 | **Vehicle Collisions (Player-OBB, V2V SAT, Environment SAT) & Damage/Recovery** | `PhysicsSystem.kt`, `VehicleToVehicleCollisionSolver.kt`, `VehicleEnvironmentCollisionSolver.kt`, `VehicleDamageSystem.kt`, `VehicleCustomizationOverlay.kt` | `Phase334R1*` (6/6), `Phase334R3*` (8/8), `Phase334R5*` (8/8), `Phase334R9*` (6/6) | `implemented-unverified` (`P334R1`, `R3`, `R5`, `R9` pending) | All 13 solid obstacle classes marked `solid = true` and starter motorcycle relocated from `sun_prop_1_bin`; physical impact feel & collision response remain unverified on Realme 12X 5G. |
| 10 | **Responsive Driving HUD, GPS Routing & Multi-Touch Controls** | `DrivingHudOverlay.kt`, `DrivingHudControls.kt`, `DrivingHudLayoutSpec.kt`, `RoadNetwork.kt` | `Phase334R10DrivingHudLayoutTest` (6/6) | `implemented-unverified` (`P334R10-01`–`P334R10-05` pending) | 3-slot top flex `Row`, minimap distance chip, isolated `EXIT`, controls drawer & `requireUnconsumed = true` camera pad implemented; physical touch & cutout check pending. |
| 11 | **Living City Pedestrians, Identities, Personalities & Emotions** | `NpcManager.kt`, `NpcPopulationManager.kt`, `NpcNavigationSystem.kt`, `NpcIdentityCatalog.kt`, `NpcIdentityManager.kt`, `NpcEmotionSystem.kt`, `PedestrianCollisionSolver.kt` | `Phase31*` (7/7), `Phase331*` (5/5), `Phase333*` (7/7), `Phase334R4*` (8/8) | `implemented-unverified` (`P31`, `P331`, `P333`, `P334R4` pending) | 16 persistent residents + >6k ambient identities, 6 emotions, GPU facial shader & R4 collision solver pass JVM tests; hardware verification pending. |
| 12 | **Branching Conversations, Offline Voices & Compact Message HUD** | `NpcDialogueEngine.kt`, `NpcDialogueLibrary.kt`, `NpcVoiceManager.kt`, `NpcDialogueOverlay.kt`, `HudOverlay.kt` (`npc_interact_button`) | `Phase332*` (4/4), `Phase335ANpcVoiceConversationTest` (10/10) | `implemented-unverified` (`P332`, `P335A` pending) | Offline `TextToSpeech` filtering (`!isNetworkConnectionRequired`) + formant fallback implemented; real device TTS voice quality & Airplane Mode playback pending. |
| 13 | **Offline Microphone NPC Conversations & 3-Layer Echo Guard** | `NpcSpeechRecognizerBackend.kt`, `NpcSpokenResponseInterpreter.kt`, `NpcVoiceConversationCoordinator.kt`, `NpcVoiceMicControls.kt`, `MainActivity.kt` | `Phase335BMicrophoneNpcConversationTest` (7/7 via fake recognizer harness) | `implemented-unverified` (`P335B-01`–`P335B-05` pending) | 7 mic gates, half-duplex mutex, `0.38 s`/`0.22 s` echo guards, self-echo rejection (`>= 0.72`) & Text fallback verified in JVM; actual Realme 12X 5G mic capture, offline English speech pack & speaker-to-mic isolation **unverified**. |
| 14 | **5-Axis NPC Relationships, Memory & Social Behaviour** | `NpcMemoryManager.kt`, `NpcMemoryTypes.kt`, `NpcSocialBehaviorController.kt`, `NpcRelationshipSocialSpec.kt`, `NpcPersistenceManager.kt` | `Phase334*` (8/8), `Phase336NpcRelationshipSocialTest` (7/7) | `implemented-unverified` (`P334`, `P336` pending) | 5 axes (`friendship`, `trust`, `respect`, `fear`, `hostility`), diminishing returns, gradual recovery, assistance tips, calm avoidance, 48-record cap & Schema v4 persistence verified in JVM; hardware pending. |
| 15 | **Autonomous Traffic Simulation & Authoritative Signals** | `TrafficManager.kt`, `TrafficDriverAI.kt`, `TrafficSignalManager.kt`, `TrafficVehicleController.kt`, `TrafficLodManager.kt`, `TrafficPersistenceManager.kt` | `Phase32AutonomousTrafficTest` (10/10), `Phase334R8*` (6/6) | `implemented-unverified` (`P32`, `P334R8` pending) | Inverted steering sign repaired (`+1.0`) and LOD hysteresis added; live visual stability on Realme 12X 5G pending. |
| 16 | **Performance Pacing, Adaptive Quality & Offline Crash Recovery** | `PerformanceMonitor.kt`, `PerformanceStabilitySpec.kt`, `CrashDiagnosticsManager.kt`, `SettingsManager.kt`, `SettingsScreen.kt` | `Phase334R7PerformanceAndStabilityTest` (9/9) | `implemented-unverified` (`P334R7-01`–`P334R7-05` pending) | Hybrid `FramePacer`, crash-loop safe mode & tier presets JVM-verified; real FPS/thermal/RAM benchmarks on Realme 12X 5G are **not measured**. |
| 17 | **Local Offline Persistence & Backward Compatibility** | `SaveManager.kt` (`slot_0.json` v3), `SettingsManager.kt` (`settings.json` v8), `CharacterCustomization.kt`, `NpcPersistenceManager.kt` (`npc_state.json` v4), `TrafficPersistenceManager.kt` (`traffic_state.json` v1) | Tested across `Phase1`, `2.2`, `2.3`, `3.1`, `3.2`, `3.3.1`, `3.3.4`, `3.3.4-R5`, `3.3.5-A`, `3.3.6` JVM tests | `implemented-unverified` (JVM round-trip verified; device upgrade/restart testing pending) | Atomic temp+`.bak` write pattern used; zero network storage. |
| 18 | **Dynamic Day/Night, Weather & Daily NPC Routines (Phase 3.4)** | `FutureSystemInterfaces.kt` (`WeatherManager`, `DynamicAtmosphereHook`, `NpcDailyRoutineProvider`) | None | `missing` (Strictly locked) | Interface hooks only; fixed golden-hour lighting currently active. |
| 19 | **Missions, Story, Economy, Inventory, Interiors, Police, Combat & Multiplayer (Phase 4+)** | `FutureSystemInterfaces.kt` (remaining 24 interfaces), disabled `MainMenuScreen.kt` rows | None | `missing` (Strictly locked) | No fake implementations or hidden stubs; UI buttons explicitly disabled. |
| 20 | **Compose UI Robolectric & Android Instrumented Tests** | `GameUiRobolectricTest.kt`, `ExampleRobolectricTest.kt`, `ExampleInstrumentedTest.kt` | Robolectric fails on Maven Central `HTTP 429`; instrumented tests cannot run without ADB/emulator | `blocked` | Container environment limitation; pure-JVM suites (27 suites / 206 tests) run normally. |

---

## 2. Stub, Disconnected UI & Fake-Success Audit

Direct grep & source inspection across all 126 Kotlin files under `app/src/main/java/`:
1. **Zero Fake-Success / Mock Runtime Logic:** No hardcoded mock AI replies, fake multiplayer connections, fake downloads, or dummy "Success" buttons exist anywhere in `app/src/main/java/`.
2. **Honest Disabled UI Controls (2 found in `MainMenuScreen.kt:203-226`):**
   - `menu_story_mode_button` (`enabled = false`, badge `"PLANNED"`, `onClick = {}`)
   - `menu_online_mode_button` (`enabled = false`, badge `"UNAVAILABLE"`, `onClick = {}`)
   - Both are visibly disabled and accurately reflect locked future phases.
3. **Pure Architectural Interface Hooks (`FutureSystemInterfaces.kt`):**
   - 29 declarations; **2 realized** (`NpcAdvancedDialogueProvider` -> `NpcDialogueEngine`, `NpcTrafficCrosswalkCoordinator` -> `TrafficSignalManager`), **27 unimplemented interfaces/models** reserved for locked Phase 3.4 / Phase 4+ features.
4. **Commented-Out Unused Dependencies (`app/build.gradle.kts:88-144`):**
   - Firebase, Room, Retrofit, OkHttp, Coil, CameraX, DataStore, Navigation Compose, and Play Services Location are intentionally commented out to keep APK size compact and 100% offline.

---

## 3. 11-Repository Integration Roadmap Inventory (Audited Against Actual Disk State)

| # | Technology / Repository | License | Audited Status on Disk | Actual Evidence |
|---|---|---|---|---|
| 1 | **MeshOptimizer** (`zeux/meshoptimizer` v1.3) | MIT | `partial` (`implemented-unverified` on hardware) | Offline `gltfpack -noq` scripts (`tools/optimize_environment_glb.py`, `tools/optimize_vehicle_glb.py`) applied to **2/11 GLBs** (`env_infinity_fountain.glb`, `vehicle_sports_car.glb`); `Phase334O1*` & `O2*` PASS; hardware check pending (`P334O1/O2`). |
| 2 | **Godot Engine** (`godotengine/godot`) | MIT | `missing` (desktop parity specs prepared) | 0 Godot files in Android repo; 13 portable JSON specs + 33 WAVs + 11 GLBs ready for Linux/Windows Godot 4 track (`Phase 4-CP1`). |
| 3 | **The-Forge** (`ConfettiFX/The-Forge`) | Apache-2.0 | `missing` (reference audit only) | 0 files; prohibited as duplicate renderer (`Phase 4-TECH-R1`). |
| 4 | **Jolt Physics** (`jrouwe/JoltPhysics`) | MIT | `missing` | 0 C++/JNI files; zero-alloc Kotlin solvers active (`Phase 4-TECH-P1`). |
| 5 | **Recast Navigation** (`recastnavigation/recastnavigation`) | Zlib | `missing` | 0 C++/JNI files; Kotlin sidewalk A* & road Dijkstra active (`Phase 4-TECH-N1`). |
| 6 | **FastNoise2** (`Auburn/FastNoise2`) | MIT | `missing` | 0 C++/JNI files; analytical Kotlin `TerrainSystem` active (`Phase 4-TECH-T1`). |
| 7 | **Ozz-Animation** (`guillaumeblanc/ozz-animation`) | MIT | `missing` | 0 C++/JNI files; Kotlin `SkeletalAnimator` active (`Phase 4-TECH-A1`, profile-gated). |
| 8 | **Material Maker** (`RodZill4/material-maker`) | MIT | `missing` | 0 `.ptex` sources or exported packs (`Phase 4-TECH-M1`). |
| 9 | **UnityVoxelTools** | MIT / Unity-coupled | `missing` (incompatible directly) | 0 files; C# Unity dependency incompatible (`Phase 4-TECH-V1` equivalent only if scheduled). |
| 10 | **Effekseer** (`effekseer/Effekseer`) | MIT | `missing` | 0 `.efkefc`/JNI files; Kotlin billboard FX active (`Phase 4-TECH-FX1`). |
| 11 | **Terrain3D** (`TokisanGames/Terrain3D`) | MIT | `missing` (desktop-only GDExtension) | 0 files; incompatible directly in native Kotlin GLES (`Phase 4-TECH-T2`). |

---

## 4. Reproducible Dot Verification Commands

Dot can independently re-run this inventory and sample mappings using:
1. File counts: `find app/src/main/java -name '*.kt' | wc -l` (`126`), `find app/src/test -name '*.kt' | wc -l` (`29`), `find app/src/main/assets -type f | wc -l` (`58`), `find app/src/main/res -type f | wc -l` (`24`).
2. Stub/no-op UI scan: `grep -rnE 'onClick\s*=\s*\{\s*\}|NotImplemented|TODO|FIXME' app/src/main/java/` (matches only disabled `MainMenuScreen.kt:212,225`).
3. Offline permission check: inspect `app/src/main/AndroidManifest.xml` (only `RECORD_AUDIO`; zero `INTERNET`).
4. Asset validators: `python3 tools/validate_footstep_audio.py && python3 tools/validate_glbs.py && python3 tools/validate_vehicle_glbs.py && python3 tools/validate_environment_glbs.py`.
5. Current APK identity: `sha256sum app/build/outputs/apk/debug/app-debug.apk` (`bb335de7aa4f8b6689cafbea6c1a46f154a212c0ab6957e72bbefd9e228ee595`, `21,009,277 bytes`).
