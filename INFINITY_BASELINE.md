# Project Infinity: Open World — Evidence-Backed Baseline State (`INFINITY_BASELINE.md`)

> **Task ID:** `BASELINE-02` — **Candidate Revision 2 (`BASELINE-02-R2`)** (Prompt Pack Part 02 — `02-BASELINE-STATE.md`)  
> **Task Type:** Documentation-only baseline reconciliation (zero runtime, Gradle, asset, or save modifications)  
> **Prerequisite Gate:** `AUDIT-01-R2` (`DOT_PASS` + `OWNER_ACCEPTED` via Roshan `Continue`; `INFINITY_FILE_INVENTORY.md` `982ff486...`, `INFINITY_CAPABILITIES.md` `cf1e71b1...`)  
> **Strict Honesty Policy:** Reported history is **not** independent evidence. Automated build/test outcomes below are **AI Studio-reported** (raw `app/build/` test results are excluded from clean source ZIPs and therefore not independently verified by Dot). No reported feature or repair is reclassified as physically verified without real **Realme 12X 5G** observation. No PC/server milestones are counted as Android evidence.

---

## 1. Exact Android Baseline Identity & Platform Separation

### 1.1 Android Build & Source Identity (Directly Observed on Disk)
| Field | Exact Observed Value | Source Evidence |
|---|---|---|
| **Application ID** | `com.aistudio.projectinfinity.vqxkrm` | `app/build.gradle.kts:16` |
| **Android Namespace** | `com.example` | `app/build.gradle.kts:12` |
| **Build Revision** | `PHASE-3.3.6` (`BuildConfig.BUILD_REVISION`) | `app/build.gradle.kts:21` |
| **Version Name / Code** | `3.3.6` / `versionCode = 26` | `app/build.gradle.kts:19-20` |
| **SDK / Toolchain** | `compileSdk = 36` (`minorApiLevel = 1`), `minSdk = 24`, `targetSdk = 36`, Java 11, Jetpack Compose + OpenGL ES 3.0 (`glEsVersion = 0x00030000`) | `app/build.gradle.kts:13,17-18,60-65`, `app/src/main/AndroidManifest.xml:6-8` |
| **App Manifest Permissions & Offline Design** | `android.permission.RECORD_AUDIO` only (runtime-requested inside authorized NPC voice chat); optional `android.hardware.microphone` (`required="false"`); **zero `INTERNET` permission in this app's manifest**; **zero paid/cloud APIs**. *(When speech recognition delegates to Android's default external `RecognitionService`, that separate provider's network behavior is not governed by this app's manifest and remains unverified; see Section 3.)* | `app/src/main/AndroidManifest.xml:11-25`, `NpcSpeechRecognizerBackend.kt:225-227,244` |
| **Unchanged 243-File Source/Build Digest (`LC_ALL=C`)** | `02077358c528df3612c72e91ca32347b97d9307110f55c59d25c999edeffd1fb` | `find app/src app/build.gradle.kts build.gradle.kts settings.gradle.kts gradle/libs.versions.toml -type f \| LC_ALL=C sort \| xargs sha256sum \| sha256sum` |
| **VCS Status** | No `.git` directory in container (`NO_GIT_REPO`) | Direct container check |
| **APK Status (Doc-Only `BASELINE-02-R2`)** | **No new APK built or bound for doc-only `BASELINE-02-R2`.** Pre-existing debug APK observed on disk (`app/build/outputs/apk/debug/app-debug.apk`): `21,009,273 bytes`, SHA-256 `20c694aef1589f4ed5965622db98157cde747fdd98ab9069defe3a20736203e3`. Earlier `PHASE-3.3.6` historical doc records (`PROGRESS.md:35`, `TESTING.md:47`, `PENDING_DEVICE_TESTS.md:7-8`) reference an earlier rebuild (`21,009,277 bytes`, SHA-256 `bb335de7aa4f8b6689cafbea6c1a46f154a212c0ab6957e72bbefd9e228ee595`). Neither APK is bound as a candidate artifact of `BASELINE-02-R2`. | Direct `os.path.getsize` & `hashlib.sha256` inspection |

### 1.2 Revision Reconciliation (Reported `3.3.5-B / 25` vs Actual `3.3.6 / 26`)
- **Reported Pack Baseline:** The Modular Master Prompt Pack (`docs/prompt-pack/02-BASELINE-STATE.md:3`, `README.md:13`) was authored assuming the latest Android build was reportedly **Phase `3.3.5-B`** (`versionName = "3.3.5-B"`, `versionCode = 25`).
- **Actual Disk State:** The repository on disk already contains **Phase `3.3.6`** (`versionName = "3.3.6"`, `versionCode = 26`, `BUILD_REVISION = "PHASE-3.3.6"`) implemented on top of `3.3.5-B`, including `NpcRelationshipSocialSpec.kt`, `NpcSocialBehaviorController.kt`, Schema v4 `npc_state.json`, `npc_relationship_social_specs.json`, `NPC_RELATIONSHIP_SOCIAL_SPEC.md`, and `Phase336NpcRelationshipSocialTest` (`7` test declarations; AI Studio-reported `7/7` JVM PASS).
- **Governance Decision (per Part 02):** Keep the verified newer revision **`PHASE-3.3.6` (`versionName = "3.3.6"`, `versionCode = 26`)** intact. **Do NOT downgrade** to `3.3.5-B` (`versionCode 25`) and **do NOT renumber** any existing project phases.

### 1.3 Strict Android vs PC / Server Platform Separation
- **Android (Active Native Runtime in This Repository):** Kotlin + Jetpack Compose + native OpenGL ES 3.0 (`InfinityEngine`) APK targeting offline handheld play (primary target hardware: **Realme 12X 5G**).
- **Linux & Windows (Godot 4 Desktop — Spec-Only in This Repository):** `13` portable JSON specs under `app/src/main/assets/specs/` paired with `13` root `*_SPEC.md` documents and shared glTF 2.0 `.glb` / CC0 `.wav` assets. **Zero Godot/PC runtime code or project files** exist in this repository.
- **Server / Online / Story Mode:** Explicitly disabled in `app/src/main/java/com/example/game/ui/MainMenuScreen.kt:202-220` (`Story Mode` -> `enabled = false`, `Online Mode` -> `enabled = false`). Zero server code, zero cloud backend, zero `INTERNET` permission. No PC or server milestone is treated as Android verification.

---

## 2. Milestone Reconciliation Against Reported History

> **Legend:**
> - `REPORTED OWNER-APPROVED (PRIOR DOCS; NOT RE-OBSERVED BY DOT)` — Recorded as approved in `PROGRESS.md` / `TESTING.md`, not independently re-tested on hardware during this audit.
> - `AI STUDIO-REPORTED JVM PASS / PHYSICAL PENDING` — Implemented in source; pure-JVM unit tests and Python asset validators reported PASS in AI Studio's cloud container (raw test outputs are excluded from clean source ZIPs and therefore **not independently verified by Dot**); physical **Realme 12X 5G** checkpoints remain `OWNER VERIFICATION REQUIRED`.

| Original Phase ID | Reported History Summary *(Not Independent Evidence)* | Actual Source & Asset Modules Observed on Disk | Automated Verification *(AI Studio-Reported; Not Independently Verified by Dot)* | Physical Hardware Status (Realme 12X 5G) |
|---|---|---|---|---|
| **Phase 1** | Foundation & playable 3D prototype (~27 FPS Medium) | `MainActivity.kt`, `GameManager.kt`, `InfinityRenderer.kt`, `ShaderProgram.kt`, `CameraManager.kt`, `PlayerController.kt`, `PhysicsSystem.kt`, `SaveManager.kt`, `SettingsManager.kt` | `Phase1EngineSystemsTest` **13/13 PASS** + `ExampleUnitTest` **1/1 PASS** | `REPORTED OWNER-APPROVED (PRIOR DOCS; NOT RE-OBSERVED BY DOT)` |
| **Phase 2.1 / 2.1-R1** | 3D skeletal characters, customization & skinning repair | `GltfLoader.kt`, `GltfModel.kt`, `GltfGpuCache.kt`, `SkeletalAnimator.kt`, `CharacterRenderer.kt`, `CharacterCustomization.kt`, `CharacterCustomizationScreen.kt`, `character_male.glb`, `character_female.glb` | `Phase21CharacterAndGltfTest` **12/12 PASS** + `validate_glbs.py` **2/2 PASS** (`bindErr=0.000000m`, 43 clips) | `REPORTED OWNER-APPROVED (PRIOR DOCS; NOT RE-OBSERVED BY DOT)` |
| **Phase 2.2 + Shader Precision** | 600m×600m world, 8 districts, 36-sector streaming, GLSL `uTime` precision fix | `WorldManager.kt`, `WorldStreamer.kt`, `WorldSector.kt`, `TerrainSystem.kt`, `RoadNetwork.kt`, `UrbanDistrictBuilders.kt`, `OuterDistrictBuilders.kt`, `WorldMapScreen.kt`, `MinimapCanvas.kt` | `Phase22ExpandedWorldTest` **10/10 PASS** | `REPORTED BASELINE (PRIOR DOCS; NOT RE-OBSERVED BY DOT)` |
| **Phase 2.3** | 8 drivable vehicles, 4 cameras, 4 steering presets, Garage, Save v3 | `VehicleTypes.kt`, `VehicleManager.kt`, `VehicleController.kt`, `VehiclePhysicsSystem.kt`, `VehicleAudioManager.kt`, `VehicleCameraManager.kt`, `VehicleDamageSystem.kt`, `VehicleSaveManager.kt`, `VehicleRenderer.kt`, `DrivingHudOverlay.kt`, `SaveManager.kt` (`CURRENT_SCHEMA_VERSION = 3`), 8 vehicle GLBs | `Phase23VehicleSystemTest` **11/11 PASS** + `validate_vehicle_glbs.py` **8/8 PASS** | `AI STUDIO-REPORTED JVM PASS / PHYSICAL PENDING` (`P23-01`–`P23-10`: 10 pending) |
| **Phase 2.4** | Linear PBR, ACES tonemapping, shadows, vegetation, water, cockpits, 14 graphics controls | `LightingSystem.kt`, `ShaderProgram.kt`, `InfinityRenderer.kt`, `VehicleAnimationManager.kt`, `SettingsManager.kt`, `SettingsScreen.kt` | `Phase24GraphicsAndAnimationTest` **9/9 PASS** | `AI STUDIO-REPORTED JVM PASS / PHYSICAL PENDING` (`P24-01`–`P24-10`: 10 pending) |
| **Phase 3.1** | Intelligent NPCs, pedestrians, sidewalk nav, crosswalks, ambient activities | `NpcManager.kt`, `NpcPopulationManager.kt`, `NpcSpawnManager.kt`, `NpcNavigationSystem.kt`, `NpcBehaviorSystem.kt`, `NpcPerceptionSystem.kt`, `NpcAnimationSystem.kt`, `NpcLodManager.kt`, `NpcAudioManager.kt` | `Phase31NpcPopulationTest` **7/7 PASS** | `AI STUDIO-REPORTED JVM PASS / PHYSICAL PENDING` (`P31-01`–`P31-10`: 10 pending) |
| **Phase 3.2** | Autonomous vehicles, signals, intersections, overtaking, traffic map | `TrafficManager.kt`, `TrafficLaneManager.kt`, `TrafficSignalManager.kt`, `IntersectionManager.kt`, `TrafficDriverAI.kt`, `TrafficVehicleController.kt`, `TrafficIncidentManager.kt`, `TrafficParkingManager.kt`, `TrafficPersistenceManager.kt` | `Phase32AutonomousTrafficTest` **10/10 PASS** | `AI STUDIO-REPORTED JVM PASS / PHYSICAL PENDING` (`P32-01`–`P32-10`: 10 pending) |
| **Phase 3.3.1** | NPC identities, occupations, local residents, 4-axis personalities | `NpcIdentityTypes.kt`, `NpcIdentityCatalog.kt`, `NpcIdentityManager.kt`, `NpcPersistenceManager.kt` | `Phase331NpcIdentityAndPersonalityTest` **5/5 PASS** | `AI STUDIO-REPORTED JVM PASS / PHYSICAL PENDING` (`P331-01`–`P331-05`: 5 pending) |
| **Phase 3.3.2** | Multi-turn branching offline NPC conversations | `NpcDialogueTypes.kt`, `NpcDialogueLibrary.kt`, `NpcDialogueEngine.kt`, `NpcInteractionSystem.kt`, `NpcDialogueOverlay.kt` | `Phase332InteractiveConversationsTest` **4/4 PASS** | `AI STUDIO-REPORTED JVM PASS / PHYSICAL PENDING` (`P332-01`–`P332-05`: 5 pending) |
| **Phase 3.3.3** | NPC emotions, facial expressions, blinking, synchronized gestures | `NpcEmotionTypes.kt`, `NpcEmotionSystem.kt`, `CharacterRenderer.kt` | `Phase333NpcEmotionsAndGesturesTest` **7/7 PASS** | `AI STUDIO-REPORTED JVM PASS / PHYSICAL PENDING` (`P333-01`–`P333-05`: 5 pending) |
| **Phase 3.3.4** | NPC memory, bounded LRU, relationships, persistence | `NpcMemoryTypes.kt`, `NpcMemoryManager.kt`, `NpcPersistenceManager.kt` | `Phase334NpcMemoryAndRelationshipsTest` **8/8 PASS** | `AI STUDIO-REPORTED JVM PASS / PHYSICAL PENDING` (`P334-01`–`P334-05`: 5 pending) |
| **Phase 3.3.4-O1** | Offline MeshOptimizer static environment GLB (`env_infinity_fountain.glb`) | `tools/optimize_environment_glb.py`, `EnvironmentPropAssetManager.kt`, `StaticPropRenderer.kt`, `env_infinity_fountain.glb` | `Phase334O1MeshOptimizerTest` **6/6 PASS** + `validate_environment_glbs.py` **1/1 PASS** | `AI STUDIO-REPORTED JVM PASS / PHYSICAL PENDING` (`P334O1-01`–`P334O1-03`: 3 pending) |
| **Phase 3.3.4-O2** | Offline MeshOptimizer vehicle GLB (`vehicle_sports_car.glb`) | `tools/optimize_vehicle_glb.py`, `vehicle_sports_car.glb` | `Phase334O2VehicleMeshOptimizerTest` **6/6 PASS** + `validate_vehicle_glbs.py` **8/8 PASS** | `AI STUDIO-REPORTED JVM PASS / PHYSICAL PENDING` (`P334O2-01`–`P334O2-03`: 3 pending) |
| **Phase 3.3.4-R1** | Player-to-vehicle collision repair | `VehicleCollisionSpec.kt`, `vehicle_collision_specs.json`, `COLLISION_SPEC.md`, `PlayerController.kt` | `Phase334R1VehicleCollisionRepairTest` **6/6 PASS** | `AI STUDIO-REPORTED JVM PASS / PHYSICAL PENDING` (`P334R1-01`–`P334R1-04`: 4 pending) |
| **Phase 3.3.4-R2** | Motorcycle physics & handling repair (`0 -> 47 km/h` fix) | `MotorcyclePhysicsSpec.kt`, `motorcycle_physics_spec.json`, `MOTORCYCLE_PHYSICS_SPEC.md`, `VehiclePhysicsSystem.kt` | `Phase334R2MotorcyclePhysicsRepairTest` **8/8 PASS** | `AI STUDIO-REPORTED JVM PASS / PHYSICAL PENDING` (`P334R2-01`–`P334R2-04`: 4 pending) |
| **Phase 3.3.4-R3** | Vehicle-to-vehicle 2D SAT OBB impact repair | `VehicleToVehicleCollisionSolver.kt`, `vehicle_impact_specs.json`, `VEHICLE_IMPACT_SPEC.md` | `Phase334R3VehicleToVehicleCollisionTest` **8/8 PASS** | `AI STUDIO-REPORTED JVM PASS / PHYSICAL PENDING` (`P334R3-01`–`P334R3-04`: 4 pending) |
| **Phase 3.3.4-R4** | NPC & pedestrian collision physics repair | `PedestrianCollisionSolver.kt`, `pedestrian_collision_specs.json`, `PEDESTRIAN_COLLISION_SPEC.md` | `Phase334R4PedestrianCollisionRepairTest` **8/8 PASS** | `AI STUDIO-REPORTED JVM PASS / PHYSICAL PENDING` (`P334R4-01`–`P334R4-04`: 4 pending) |
| **Phase 3.3.4-R5** | Vehicle engine status, ignition & recovery repair | `VehicleHealthRecoverySpec.kt`, `vehicle_health_recovery_specs.json`, `VEHICLE_HEALTH_RECOVERY_SPEC.md`, `VehicleDamageSystem.kt` | `Phase334R5VehicleEngineAndRecoveryTest` **8/8 PASS** | `AI STUDIO-REPORTED JVM PASS / PHYSICAL PENDING` (`P334R5-01`–`P334R5-04`: 4 pending) |
| **Phase 3.3.4-R6** | Offline footstep & character movement WAV audio repair | `FootstepAudioSpec.kt`, `OfflineWavBank.kt`, `OfflineStereoAudioMixer.kt`, `AudioManager.kt`, 33 WAVs, `character_footstep_audio_specs.json`, `CHARACTER_FOOTSTEP_AUDIO_SPEC.md` | `Phase334R6FootstepAudioRepairTest` **8/8 PASS** + `validate_footstep_audio.py` **33/33 PASS** (`271,926 B`) | `AI STUDIO-REPORTED JVM PASS / PHYSICAL PENDING` (`P334R6-01`–`P334R6-04`: 4 pending) |
| **Phase 3.3.4-R7** | Performance, stability, frame pacing & crash recovery | `PerformanceStabilitySpec.kt`, `PerformanceMonitor.kt`, `CrashDiagnosticsManager.kt`, `performance_stability_specs.json`, `PERFORMANCE_STABILITY_SPEC.md` | `Phase334R7PerformanceAndStabilityTest` **9/9 PASS** | `AI STUDIO-REPORTED JVM PASS / PHYSICAL PENDING` (`P334R7-01`–`P334R7-05`: 5 pending) |
| **Phase 3.3.5-A** | Offline NPC voice synthesis & compact `52 dp` message HUD | `NpcVoiceDialogueSpec.kt`, `NpcVoiceManager.kt`, `npc_voice_dialogue_specs.json`, `NPC_VOICE_DIALOGUE_SPEC.md`, `HudOverlay.kt` | `Phase335ANpcVoiceConversationTest` **10/10 PASS** | `AI STUDIO-REPORTED JVM PASS / PHYSICAL PENDING` (`P335A-01`–`P335A-05`: 5 pending) |
| **Phase 3.3.4-R8** | Vehicle movement stability & render pose smoothing repair | `VehicleStabilitySpec.kt`, `vehicle_stability_specs.json`, `VEHICLE_STABILITY_SPEC.md`, `VehicleTypes.kt` | `Phase334R8VehicleStabilityRepairTest` **6/6 PASS** | `AI STUDIO-REPORTED JVM PASS / PHYSICAL PENDING` (`P334R8-01`–`P334R8-05`: 5 pending) |
| **Phase 3.3.4-R9** | Vehicle-to-environment 2D SAT OBB-vs-AABB collision repair | `EnvironmentCollisionSpec.kt`, `VehicleEnvironmentCollisionSolver.kt`, `environment_collision_specs.json`, `ENVIRONMENT_COLLISION_SPEC.md` | `Phase334R9EnvironmentCollisionRepairTest` **6/6 PASS** | `AI STUDIO-REPORTED JVM PASS / PHYSICAL PENDING` (`P334R9-01`–`P334R9-05`: 5 pending) |
| **Phase 3.3.4-R10** | Driving HUD & GPS responsive layout repair | `DrivingHudLayoutSpec.kt`, `DrivingHudOverlay.kt`, `DrivingHudControls.kt`, `hud_layout_specs.json`, `HUD_LAYOUT_SPEC.md` | `Phase334R10DrivingHudLayoutTest` **6/6 PASS** *(1 non-fatal Kotlin `!!` warning at line 257:88)* | `AI STUDIO-REPORTED JVM PASS / PHYSICAL PENDING` (`P334R10-01`–`P334R10-05`: 5 pending) |
| **Phase 3.3.5-B** | Offline microphone NPC conversations *(reportedly `3.3.5-B` / `versionCode 25`)* | `NpcVoiceConversationSpec.kt`, `NpcSpeechRecognizerBackend.kt`, `NpcVoiceConversationCoordinator.kt`, `NpcSpokenResponseInterpreter.kt`, `NpcVoiceMicControls.kt`, `npc_voice_conversation_specs.json`, `NPC_VOICE_CONVERSATION_SPEC.md` | `Phase335BMicrophoneNpcConversationTest` **7/7 PASS** | `AI STUDIO-REPORTED JVM PASS / PHYSICAL PENDING` (`P335B-01`–`P335B-05`: 5 pending) |
| **Phase 3.3.6** *(Present on disk beyond reported pack)* | Offline 5-axis NPC relationship & social behavior (`versionName 3.3.6`, `versionCode 26`) | `NpcRelationshipSocialSpec.kt`, `NpcSocialBehaviorController.kt`, `NpcMemoryTypes.kt`, `NpcMemoryManager.kt`, `NpcPersistenceManager.kt` (Schema v4), `npc_relationship_social_specs.json`, `NPC_RELATIONSHIP_SOCIAL_SPEC.md` | `Phase336NpcRelationshipSocialTest` **7/7 PASS** | `AI STUDIO-REPORTED JVM PASS / PHYSICAL PENDING` (`P336-01`–`P336-05`: 5 pending) |

---

## 3. Direct Source Inspection of Phase 3.3.5-B Microphone Conversation System

Inspected directly in `AndroidManifest.xml`, `MainActivity.kt`, `NpcVoiceConversationSpec.kt`, `NpcSpeechRecognizerBackend.kt`, `NpcVoiceConversationCoordinator.kt`, `NpcSpokenResponseInterpreter.kt`, `NpcVoiceManager.kt`, and `NpcVoiceMicControls.kt`:

| Requirement | Actual Code Implementation Observed | Code-Level Caveats / Physical Verification Gaps |
|---|---|---|
| **On-device / offline-preferred speech** | `AndroidOfflineSpeechRecognizerBackend` (`NpcSpeechRecognizerBackend.kt:220-232, 241-259, 270-286`) uses **on-device speech recognition when available** on API 31+ (`SpeechRecognizer.isOnDeviceRecognitionAvailable` / `createOnDeviceSpeechRecognizer`, `ON_DEVICE_API31`), **otherwise delegates to Android's default `RecognitionService`** (`SpeechRecognizer.createSpeechRecognizer`, `PREFER_OFFLINE_SERVICE`) with `RecognizerIntent.EXTRA_PREFER_OFFLINE = true` (`line 244`), `Locale.US`, partial results, and 5-best hypotheses (`lines 241-259`). This app's manifest declares **zero `INTERNET` permission** (`AndroidManifest.xml:15-16`). Network/server/language errors (`ERROR_NETWORK`, `ERROR_SERVER`, `ERROR_LANGUAGE_UNAVAILABLE`, etc.) dynamically flip `runtimeOfflineUnavailable = true` (`lines 151-155, 288-300`). | When delegating to Android's default external `RecognitionService` (`NpcSpeechRecognizerBackend.kt:225-227, 244`), `EXTRA_PREFER_OFFLINE` is only a preference that the external service provider can ignore. **This app's manifest cannot establish or control what that separate service provider does over the network, so the provider's network behavior remains unverified** (no audio upload was observed or tested). Real **Realme 12X 5G** on-device speech pack availability and accuracy also remain **UNVERIFIED** (`P335B-01`, `P335B-02`). |
| **Mic authorization** | `AUTO_ACTIVATE_MIC_ON_CONVERSATION_OPEN = false`, `REQUIRE_EXPLICIT_AUTHORIZATION_PER_CONVERSATION = true` (`NpcVoiceConversationSpec.kt:92-93`). Enforces 7 gates (`lines 95-103`) continuously in `NpcVoiceConversationCoordinator.step` (`lines 401-543`). Runtime `RECORD_AUDIO` is requested only via `ActivityResultContracts.RequestPermission()` (`MainActivity.kt:422-426, 512-517`) when the player taps the in-dialogue Mic button and permission is absent. `revokeAuthorizationAndStop()` (`lines 375-395`) immediately cancels & destroys `SpeechRecognizer` on close, TEXT switch, vehicle entry, pause, walk-away, or release. | OS green microphone privacy indicator shutdown timing on Realme 12X 5G remains **UNVERIFIED** (`P335B-05`). |
| **Barge-in & NPC self-trigger echo suppression** | Three-layer guard implemented: **(1)** Hard half-duplex mutex — `onNpcSpeechStarting()` (`NpcVoiceConversationCoordinator.kt:157-173`) cancels mic before TTS plays and `step()` (`lines 440-459`) forces mic off while `isNpcSpeaking`; **(2)** Acoustic echo-tail guard — `0.38 s` post-natural speech (`NpcVoiceConversationSpec.kt:107`), `0.22 s` post-barge-in after `onInterruptNpcSpeech?.invoke()` (`Coordinator.kt:247-277`, `Spec.kt:108`); **(3)** Self-echo transcript filter — `NpcSpokenResponseInterpreter.isSelfEchoOfNpcLine` (`lines 83-90, 261-273`) rejects transcripts >= 3 words with >= `72%` overlap or substring match against `session.message`. | Actual physical speaker-to-mic acoustic bleed and `0.22 s` / `0.38 s` guard adequacy at high speaker volume on Realme 12X 5G remain **UNVERIFIED** (`P335B-03`). |
| **Cancellation** | Explicit UI Cancel button (`cancelListening`, `Coordinator.kt:351-368`), spoken cancel commands (`"cancel"`, `"stop listening"`, `"never mind"`, `"forget it"`, `"hold on"`, `"wait a second"`, `Spec.kt:135-143`, `Interpreter.kt:95-102`), and `8.50 s` `MAX_LISTEN_WINDOW_SEC` timeout (`Coordinator.kt:520-522`) immediately destroy the recognizer. | Live Android `RecognitionListener` callback race behavior under rapid tap/cancel cycles on physical hardware remains **UNVERIFIED** (`P335B-03`). |
| **Text fallback** | Permission denial, missing offline recognizer, hardware disabled, or recognizer error transitions cleanly to `NpcConversationTurnState.TEXT_FALLBACK` (`Coordinator.kt:127-135, 193-232, 300-318, 734-778`), surfaces `npc_dialogue_fallback_text_button` (`NpcVoiceMicControls.kt:95-120`) for one-tap switch to `TEXT` mode, and keeps all touch branching reply buttons active without dead-end controls. | Real denied-permission and Airplane-Mode fallback UX on Realme 12X 5G remain **UNVERIFIED** (`P335B-04`). |

---

## 4. Known Reported Android Issues to Reproduce & Code-Level Diagnostics

> **Rule:** None of the four reported Android defects below may be treated as resolved until reproduced and verified on physical **Realme 12X 5G** hardware.

| # | Reported Android Defect | Current Status | Code-Level Diagnostic Observed Directly in Source | Planned Track (Pending Part 03 Approval) |
|---|---|---|---|---|
| **1** | **Weak / missing engine audio** | `REPORTED DEFECT — UNVERIFIED ON PHYSICAL HARDWARE` | `VehicleSoundSynthesizer.synthesizeEngineLoop` (`VehicleAudioManager.kt:23-76`) synthesizes 22,050 Hz mono sine harmonics at very low fundamentals (`HEAVY_DIESEL 40 Hz`, `LUXURY_V6 55 Hz`, `COMPACT_I4 65 Hz`, `SPORTS_V8 70 Hz`, `MOTORCYCLE_TWIN 90 Hz`) that phone micro-speakers heavily attenuate; `AudioTrack.MODE_STATIC` loop volume is further scaled down to `lastVolume * 0.24f` (`line 351`) and `lastVolume * (0.20f + throttleInput * 0.26f)` (`line 403`, max `0.46 * effectiveSfxGain`); `playOneShot` (`line 564`) enforces a single `sfxBusy` gate that drops overlapping one-shots. | Part 07 (`07-VEHICLE-ENGINE-AUDIO.md`) + `P23-10` |
| **2** | **Unintended vehicle entry** | `REPORTED DEFECT — UNVERIFIED ON PHYSICAL HARDWARE` | `VehicleController.findNearestEnterableVehicle` (`VehicleController.kt:32, 49-66`) triggers within a wide `INTERACT_RANGE_METERS = 4.6f` (`dy <= 2.2f`) using pure radial XZ distance with **no facing/look-direction check**. `HudOverlay.kt:480-543` renders a single-tap `50 dp` `enter_vehicle_button` directly beside the `52 dp` `npc_interact_button` (`10 dp` gap) at `BottomCenter`, and `GameManager.tryEnterNearestVehicle` (`GameManager.kt:625-640`) enters immediately on single tap without hold/dwell or intent gating. Additionally `camera_look_pad` (`HudOverlay.kt:158`) uses `awaitFirstDown(requireUnconsumed = false)`. | Part 08 (`08-VEHICLE-ENTRY-EXIT.md`) + `P23-02`, `P334R1-03` |
| **3** | **Overly fast bikes** | `MITIGATED IN CODE (PHASE-3.3.4-R2) — PHYSICAL FIX UNVERIFIED` | Field testing previously reported `0 -> 47 km/h` in `0.95 s` (`TESTING.md:27`). Phase `3.3.4-R2` introduced `MotorcyclePhysicsProfile` (`MotorcyclePhysicsSpec.kt:16-188`: `totalMassKg = 285f`, `peakDriveForceN = 1980f`, `maxSpeedKmh = 162f`, `throttleCurveExponent = 1.35f`, `launchTractionMinFactor = 0.65f`, tapered 6-gear torque multipliers `1.05..0.54`) with AI Studio-reported `Phase334R2MotorcyclePhysicsRepairTest` (`8/8` JVM PASS). `BICYCLE` (`VehicleTypes.kt:296-329`) remains `massKg = 92f`, `engineForceN = 410f`, `maxSpeedKmh = 36f`. Physical feel & timing on Realme 12X 5G remain **unverified** (`P334R2-01`–`P334R2-04`, `P23-04`). | Part 09 (`09-MOTORBIKE-HANDLING.md`) + `P334R2-01`–`P334R2-04` |
| **4** | **Weak collisions** | `PARTIALLY ADDRESSED IN CODE (R1/R3/R4/R8/R9) — PHYSICAL FEEL & FIX UNVERIFIED` | Exact 2D SAT OBB-vs-OBB (`VehicleToVehicleCollisionSolver.kt:232-620`, restitution `0.04`/`0.14`/`0.18`, `minDamageClosingSpeedMps = 3.0f`, `maxSingleImpactDamage = 42f`, `maxPairwiseSolverIterations = 3`), 2D SAT OBB-vs-AABB (`VehicleEnvironmentCollisionSolver.kt:56-382`), and pedestrian solvers (`PedestrianCollisionSolver.kt`) have AI Studio-reported JVM suite passes (`R1`, `R3`, `R4`, `R8`, `R9`). However, there is no collision camera shake/haptic impulse, collision audio shares the single `sfxBusy` one-shot gate (`VehicleAudioManager.kt:564`), and real physical impact response remains **unverified** (`P23-06`, `P334R1`, `P334R3`, `P334R4`, `P334R8`, `P334R9`). | Part 10 (`10-COLLISIONS-AND-RECOVERY.md`) + `P23-06`, `P334R1/R3/R4/R8/R9` |

**Additional Non-Blocking Code Defect Observed Live:**
- `app/src/test/java/com/example/Phase334R10DrivingHudLayoutTest.kt:257:88`: Kotlin compiler warning `Unnecessary non-null assertion (!!) on a non-null receiver of type 'String'`.

---

## 5. Capabilities, Persistence Schemas & Regression Obligations

Full system capability matrix is maintained in the verified `INFINITY_CAPABILITIES.md` (`cf1e71b1...`). Every future task MUST preserve:

1. **All 5 Offline Persistence Schemas & Backward Compatibility (Observed Directly in Source):**
   - `saves/slot_0.json` (`SaveManager.kt:64-65`): `CURRENT_SCHEMA_VERSION = 3` (`MIN_SUPPORTED_SCHEMA_VERSION = 1`), atomic `.tmp` write + `.bak` recovery.
   - `settings.json` (`SettingsManager.kt:415`): `CURRENT_SCHEMA_VERSION = 8` (migrates v1–v7).
   - `npc_state.json` (`NpcPersistenceManager.kt:35`): `SCHEMA_VERSION = 4` (migrates v1–v3; strict 16 persistent + 32 ambient LRU cap).
   - `traffic_state.json` (`TrafficPersistenceManager.kt:15`): `SCHEMA_VERSION = 1`.
   - `character_customization.json` (`CharacterCustomization.kt:153`): `schemaVersion = 1`.
2. **All Prior Repairs & Features:** Phases `1`, `2.1-R1`, `2.2`, `2.3`, `2.4`, `3.1`, `3.2`, `3.3.1`–`3.3.4`, `3.3.4-O1/O2`, `3.3.4-R1`–`R10`, `3.3.5-A`, `3.3.5-B`, and `3.3.6`; all 8 vehicle categories, 4 driving cameras, 4 steering presets, compact `52 dp` `npc_interact_button` HUD, and zero `INTERNET` / zero paid APIs.
3. **Immutable Asset & Spec Parity:** `33/33` offline footstep WAVs, `2/2` skeletal character GLBs, `8/8` vehicle GLBs, `1/1` environment GLB, and `13/13` portable JSON/Markdown specs.
4. **Build & Signing Integrity:** Never alter `debug.keystore`, `debug.keystore.base64`, `signingConfigs` (`release` / `debugConfig`), or product flavors in `app/build.gradle.kts`.

---

## 6. Repository Integrations Reality (`REPOSITORY_INTEGRATION_TRACKER.md`)

- **Partially Integrated (Offline Asset Pipeline Only): `1 / 11`**
  - `MeshOptimizer` (`zeux/meshoptimizer` v1.3, MIT) via offline `gltfpack` in `tools/optimize_environment_glb.py` and `tools/optimize_vehicle_glb.py`, applied to `2 / 11` GLBs (`env_infinity_fountain.glb` and `vehicle_sports_car.glb`). Zero runtime native libraries or Gradle dependencies added.
- **Not Integrated in Source Code (`0` source/NDK/dependency files): `10 / 11`**
  - `Godot Engine` (MIT), `The-Forge` (Apache-2.0), `Jolt Physics` (MIT), `Recast Navigation` (Zlib), `FastNoise2` (MIT), `Ozz-Animation` (MIT), `Material Maker` (MIT), `UnityVoxelTools` (MIT/Unity-coupled — do not import Unity C#), `Effekseer` (MIT), `Terrain3D` (MIT).
- **Governance Rule:** Integrate at most one repository per authorized future subphase after scheduled core Android phases; never embed a second 3D engine inside Android's `InfinityEngine`.

---

## 7. Pending Physical-Device Tests (`PENDING_DEVICE_TESTS.md`)

Direct regex verification of `PENDING_DEVICE_TESTS.md` confirms **125 / 125** Realme 12X 5G hardware checkpoints are `OWNER VERIFICATION REQUIRED` (`0` signed off on physical hardware):

| Phase Group | Checkpoint Range | Count | Status |
|---|---|---:|---|
| Phase 2.3 (Vehicles & Save v3) | `P23-01`..`P23-10` | 10 | `OWNER VERIFICATION REQUIRED` |
| Phase 2.4 (PBR, Shadows, Cockpits, Graphics) | `P24-01`..`P24-10` | 10 | `OWNER VERIFICATION REQUIRED` |
| Phase 3.1 (NPCs & Pedestrians) | `P31-01`..`P31-10` | 10 | `OWNER VERIFICATION REQUIRED` |
| Phase 3.2 (Autonomous Traffic) | `P32-01`..`P32-10` | 10 | `OWNER VERIFICATION REQUIRED` |
| Phase 3.3.1 (NPC Identity & Personality) | `P331-01`..`P331-05` | 5 | `OWNER VERIFICATION REQUIRED` |
| Phase 3.3.2 (Branching Conversations) | `P332-01`..`P332-05` | 5 | `OWNER VERIFICATION REQUIRED` |
| Phase 3.3.3 (Emotions & Gestures) | `P333-01`..`P333-05` | 5 | `OWNER VERIFICATION REQUIRED` |
| Phase 3.3.4 (Memory & Relationships) | `P334-01`..`P334-05` | 5 | `OWNER VERIFICATION REQUIRED` |
| Phase 3.3.4-O1 (MeshOptimizer Fountain) | `P334O1-01`..`P334O1-03` | 3 | `OWNER VERIFICATION REQUIRED` |
| Phase 3.3.4-O2 (MeshOptimizer Sports Car) | `P334O2-01`..`P334O2-03` | 3 | `OWNER VERIFICATION REQUIRED` |
| Phase 3.3.4-R1 (Player-Vehicle Collision) | `P334R1-01`..`P334R1-04` | 4 | `OWNER VERIFICATION REQUIRED` |
| Phase 3.3.4-R2 (Motorcycle Physics) | `P334R2-01`..`P334R2-04` | 4 | `OWNER VERIFICATION REQUIRED` |
| Phase 3.3.4-R3 (Vehicle-Vehicle Collision) | `P334R3-01`..`P334R3-04` | 4 | `OWNER VERIFICATION REQUIRED` |
| Phase 3.3.4-R4 (Pedestrian Collision) | `P334R4-01`..`P334R4-04` | 4 | `OWNER VERIFICATION REQUIRED` |
| Phase 3.3.4-R5 (Engine Status & Recovery) | `P334R5-01`..`P334R5-04` | 4 | `OWNER VERIFICATION REQUIRED` |
| Phase 3.3.4-R6 (Footstep WAV Audio) | `P334R6-01`..`P334R6-04` | 4 | `OWNER VERIFICATION REQUIRED` |
| Phase 3.3.4-R7 (Performance & Stability) | `P334R7-01`..`P334R7-05` | 5 | `OWNER VERIFICATION REQUIRED` |
| Phase 3.3.5-A (Offline NPC Voices & HUD) | `P335A-01`..`P335A-05` | 5 | `OWNER VERIFICATION REQUIRED` |
| Phase 3.3.4-R8 (Vehicle Movement Stability) | `P334R8-01`..`P334R8-05` | 5 | `OWNER VERIFICATION REQUIRED` |
| Phase 3.3.4-R9 (Environment Collision) | `P334R9-01`..`P334R9-05` | 5 | `OWNER VERIFICATION REQUIRED` |
| Phase 3.3.4-R10 (Driving HUD & GPS Layout) | `P334R10-01`..`P334R10-05` | 5 | `OWNER VERIFICATION REQUIRED` |
| Phase 3.3.5-B (Offline Mic Conversations) | `P335B-01`..`P335B-05` | 5 | `OWNER VERIFICATION REQUIRED` |
| Phase 3.3.6 (Relationships & Social AI) | `P336-01`..`P336-05` | 5 | `OWNER VERIFICATION REQUIRED` |
| **Total Pending Physical Checkpoints** | **`P23-01`..`P336-05`** | **125** | **`OWNER VERIFICATION REQUIRED`** |

---

## 8. AI Studio-Reported Build/Test Outcomes, Test Environment & Limitations

### 8.1 Test Environment Observed in AI Studio Container
- **Host Container:** `Linux localhost 4.19.0-gvisor #1 SMP x86_64 GNU/Linux`
- **JDK:** `OpenJDK 21.0.13.1 (Temurin-21.0.13.1+2-LTS)`
- **Emulator / ADB / Physical Phone:** **Not available** in cloud build container.

### 8.2 Automated Verification Outcomes *(AI Studio-Reported; Not Independently Verified by Dot)*
> **Attribution Note:** Clean source ZIP exports exclude generated `app/build/` caches and raw JUnit XML test outputs. All automated PASS counts below are **AI Studio-reported** from container runs and **not independently verified by Dot**.

| Check | Command / Scope | Outcome | Reported Evidence |
|---|---|---|---|
| **Pure-JVM Unit Tests (27 Suites)** | `./gradlew :app:testDebugUnitTest --tests "com.example.ExampleUnitTest" --tests "com.example.Phase*" --tests "com.example.game.Phase*"` | **PASS (AI Studio-reported)** | **`206 / 206` tests PASS** across **27 suites** (`0` failures, `0` errors, `0` skipped; `11s`). 1 non-fatal Kotlin compiler warning at `Phase334R10DrivingHudLayoutTest.kt:257:88`. |
| **Footstep WAV Validator** | `python3 tools/validate_footstep_audio.py` | **PASS (AI Studio-reported)** | `33 / 33` offline WAVs validated (`271,926 bytes` raw). |
| **Character GLB Validator** | `python3 tools/validate_glbs.py` | **PASS (AI Studio-reported)** | `2 / 2` skeletal GLBs (`3,604` tris each, `43` clips, `bindErr=0.000000m`). |
| **Vehicle GLB Validator** | `python3 tools/validate_vehicle_glbs.py` | **PASS (AI Studio-reported)** | `8 / 8` vehicle GLBs validated (`vehicle_sports_car.glb` `107,984 B`, `vehicle_motorcycle.glb` `62,028 B`, etc.). |
| **Environment GLB Validator** | `python3 tools/validate_environment_glbs.py` | **PASS (AI Studio-reported)** | `1 / 1` GLB (`env_infinity_fountain.glb`, `210,332 B`, `FIFO16 ACMR=0.6749`, `ATVR=1.1319`). |
| **Portable JSON Specs Validation** | `json.load` across `app/src/main/assets/specs/*.json` | **PASS (AI Studio-reported)** | `13 / 13` valid JSON specification files. |
| **Robolectric UI Suites (2 Suites)** | `ExampleRobolectricTest`, `GameUiRobolectricTest` | **`BLOCKED`** | Container cannot download `android-all-instrumented` jars from Maven Central (`HTTP 429`). |
| **Android Instrumented Tests (1 Suite)** | `ExampleInstrumentedTest` | **`BLOCKED`** | No Android Emulator or ADB available in container. |
| **Physical Hardware (Realme 12X 5G)** | `PENDING_DEVICE_TESTS.md` (`P23-01`–`P336-05`) | **`OWNER VERIFICATION REQUIRED`** | `125 / 125` physical checkpoints pending. |
| **Prompt Pack Coverage Limitation** | `docs/prompt-pack/` | **`PARTIAL`** | Modules `00`–`04` + supporting docs (`8` files) installed; modules `05`–`30` (`26` files) not yet uploaded. |
