# Project Infinity: Open World — Sequential Development Roadmap (`PLAN.md`)

> **Governance Rule:** Each phase is tracked honestly between automated container verification and physical-device acceptance on Motorola Edge 60 Fusion. Under explicit owner authorization, Phases 2.4, 3.1, and 3.2 proceeded while prior physical-device verifications remained deferred; **Phases 3.3, 3.4, and 4+ are STRICTLY LOCKED** until Phases 2.3, 2.4, 3.1, and 3.2 are verified on physical hardware (`PENDING_DEVICE_TESTS.md`).

---

## Phase 1 — Professional Game Foundation & Playable 3D Prototype *(COMPLETED & OWNER APPROVED)*
- [x] Authoritative documentation, native OpenGL ES 3.0 engine, 200m × 200m Sunset District, prototype movement/camera/audio/save, and JVM tests.

## Phase 2.1 & Phase 2.1-R1 — Realistic 3D Characters, Skeletal Animation, Customization & Skinning Repair *(COMPLETED & OWNER APPROVED)*
- [x] Native glTF 2.0 / GLB pipeline (`GltfLoader`, `SkeletalAnimator`, `GltfGpuCache`), validated Male & Female 20-bone rigs, 17 core animations, Studio turntable preview, and Phase 2.1-R1 `UNSIGNED_SHORT`/`uvec4` GPU skinning repair verified on hardware.

## Phase 2.2 — Expanded Offline Open World, Detailed City & World Streaming Architecture *(COMPLETED & SHADER-REPAIRED BASELINE)*
- [x] Seamless 600m × 600m 8-district offline city, 13 landmarks, connected `RoadNetworkGraph`, `TerrainSystem`, 36-sector async static batching (`WorldStreamer`), World Map & Waypoints, Save v1 -> v2 migration, and GLSL `uTime` precision fix.

## Phase 2.3 — Advanced Vehicle System, Driving Physics & Transportation *(PROVISIONALLY IMPLEMENTED — OWNER PHYSICAL VERIFICATION PENDING)*
- [x] 8 sculpted 3D vehicle GLBs, 40 deterministic parked vehicles across 8 districts, 4-wheel suspension & 2-wheel lean/pedal physics, collisions/damage/recovery, 4 driving cameras, 4 steering presets, Garage customization, Dijkstra GPS routing, velocity-leading predictive streaming, pooled vehicle audio/FX, Save v3, Settings v4.
- [ ] **Owner physical-device acceptance tests (`P23-01`–`P23-10` in `PENDING_DEVICE_TESTS.md`) — PENDING.**

## Phase 2.4 — Advanced Graphics, Realistic Environments, Cinematic Rendering & Animation Enhancement *(PROVISIONALLY IMPLEMENTED — OWNER PHYSICAL VERIFICATION PENDING)*
- [x] Linear Cook-Torrance GGX PBR shaders across all 12 GLSL ES 3.00 pairs, quality-scaled procedural Albedo/Sobel Normal/Packed PBR maps (`128px`/`256px`/`512px`), texel-snapped PCF shadows, vehicle headlight pools, multi-layer coastal/marina water, scalable HDR/RGBA8 post-processing (`ACES`, Bloom, FXAA, contact AO, Motion Blur, Garage DoF, CAS), upgraded 8-district architecture & multi-species vegetation, detailed vehicle cockpit interiors, 29-clip character GLBs with genuine vehicle animations & procedural IK, Settings v5 & Adaptive Performance Mode.
- [ ] **Owner physical-device acceptance tests (`P24-01`–`P24-10` in `PENDING_DEVICE_TESTS.md`) — PENDING.**

---

## Phase 3 — Living World & Autonomous City Systems *(SUBDIVIDED FOR SEQUENTIAL QUALITY)*

To preserve every originally planned Living World capability while maintaining strict mobile frame-rate budgets and modular maintainability, Phase 3 is structured into four clear sub-phases:

### Phase 3.1 — Intelligent NPCs, Pedestrians & Living City Population *(PROVISIONALLY IMPLEMENTED — OWNER PHYSICAL VERIFICATION PENDING)*
- [x] 43-clip Male/Female Character GLBs with 14 ambient NPC clips & procedural head look-at; 8-district sidewalk/crosswalk/activity navigation graph; 10 archetypes / 28 district-authentic presets across 36 sectors; signal-synchronized crosswalks, smooth crowd/obstacle steering, player/vehicle/horn reactions, non-graphic collision recovery, contextual on-foot `Talk`/`Greet`/`Directions`; shared-model 4-tier LOD, procedural ambient audio, Settings v6, and `npc_state.json`.
- [ ] **Owner physical-device acceptance tests (`P31-01`–`P31-10` in `PENDING_DEVICE_TESTS.md`) — PENDING.**

### Phase 3.2 — Autonomous Vehicles, Intelligent Traffic & Realistic Road Simulation *(PROVISIONALLY IMPLEMENTED — OWNER PHYSICAL VERIFICATION PENDING)*
- [x] Directional multi-lane road graph, authoritative mutually-exclusive signals synced with 3D bulbs & crosswalks, roundabout priority, 21-state IDM autonomous driving AI, spatial perception, multi-lane overtaking, seated NPC drivers, parking zones & anti-hijack occupancy, collision/hazard/stuck recovery, 4-tier traffic LOD, Settings v7, live congestion map & GPS rerouting, and `traffic_state.json`.
- [ ] **Owner physical-device acceptance tests (`P32-01`–`P32-10` in `PENDING_DEVICE_TESTS.md`) — PENDING.**

### Phase 3.3.1 — NPC Identity & Personality Foundation *(PROVISIONALLY IMPLEMENTED — OWNER PHYSICAL VERIFICATION PENDING)*
- [x] **Reusable Identity & 4-Axis Personality Models (`NpcIdentityTypes`, `NpcIdentityCatalog`, `NpcIdentityManager`):** 16 persistent handcrafted district residents (2 per district across all 8 districts), >6,000 deterministic ambient name combinations, district × archetype occupations & contextual backgrounds, 4 normalized personality traits (`friendliness`, `confidence`, `patience`, `aggression`), active 56-slot uniqueness guard, and O(pool) despawn release.
- [x] **Personality-Driven Behavior & Persistence Schema v2:** Trait-modulated walk cadence, activity dwell, crosswalk patience, crowd personal space, horn composure, player greeting/yield reactions, and backward-compatible v1 -> v2 `npc_state.json`.
- [ ] **Owner physical-device acceptance tests (`P331-01`–`P331-05` in `PENDING_DEVICE_TESTS.md`) — PENDING.**

### Phase 3.3.2 — Interactive NPC Conversations *(PROVISIONALLY IMPLEMENTED — OWNER PHYSICAL VERIFICATION PENDING)*
- [x] **Reusable Offline Branching Dialogue Engine (`NpcDialogueTypes`, `NpcDialogueLibrary`, `NpcDialogueEngine`):** Realizes `NpcAdvancedDialogueProvider` and exposes a priority-ordered `DialogueGraphProvider` stack for future story missions; authored bespoke multi-turn dialogue for all 16 persistent residents plus district-, occupation-, and personality-tailored greetings, introductions, casual banter, multi-landmark directions, natural closings, impatient wrap-up limits, and bounded anti-repetition rotation.
- [x] **Activity Pause/Resume & Responsive Mobile Dialogue UI (`NpcEntity`, `NpcBehaviorSystem`, `NpcInteractionSystem`, `NpcDialogueOverlay`, `HudOverlay`):** Captures and freezes each NPC's walking route, bench sitting posture/yaw, or ambient activity timer during conversation and restores it cleanly afterward (with walk-away, vehicle-entry, closing-timeout, and oncoming-vehicle safety interrupts); compact landscape bottom-center mobile UI with >=48dp touch targets, mood/temperament chips, turn animations, and `1`–`4` keyboard testing shortcuts.
- [ ] **Owner physical-device acceptance tests (`P332-01`–`P332-05` in `PENDING_DEVICE_TESTS.md`) — PENDING.**

### Phase 3.3.3 — NPC Emotions, Expressions & Gestures *(PROVISIONALLY IMPLEMENTED — OWNER PHYSICAL VERIFICATION PENDING)*
- [x] **Core Offline Emotion & Gesture Controller (`NpcEmotionTypes`, `NpcEmotionSystem`):** Full 6-emotion state machine (`Happiness`, `Sadness`, `Anger`, `Fear`, `Surprise`, `Neutral`) with smooth exponential blending/decay, personality-modulated reactivity to player behavior & traffic events, and synchronized dialogue turn emotions + 13 context-aware body gestures.
- [x] **GPU Facial Expressions, Natural Blinking, Eye Contact & Distortion-Free Posture (`ShaderProgram`, `CharacterRenderer`, `SkeletalAnimator`, `NpcAnimationSystem`, `NpcDialogueOverlay`):** Fragment-only `SKINNED_PBR_FRAGMENT` facial expression shader on `skin_head_neck` + strictly clamped head roll/nod & upper-body posture overlays (`±8°–14°`) with LOD gating for `NEAR_HIGH` / conversing NPCs.
- [ ] **Owner physical-device acceptance tests (`P333-01`–`P333-05` in `PENDING_DEVICE_TESTS.md`) — PENDING.**

### Phase 3.3.4 — NPC Memory & Relationships *(PROVISIONALLY IMPLEMENTED — OWNER PHYSICAL VERIFICATION PENDING)*
- [x] **Bounded Offline Memory & 4-Axis Relationship Engine (`NpcMemoryTypes`, `NpcMemoryManager`):** Tracks clamped per-NPC `friendship`, `trust`, `respect`, and `hostility` (`0..100`), derives 6 social tiers (`Hostile`, `Wary`, `Stranger`, `Acquaintance`, `Friendly`, `Trusted Ally`), records conversation choices and player-attributable gameplay behavior (calm greetings, sprinting, player horns, near-misses, impacts — ignoring autonomous AI traffic horns), applies personality-dependent progression across all 4 traits, and enforces strict mobile storage caps (all 16 persistent residents protected + LRU cap of 32 ambient identities + max 6 recent events per NPC).
- [x] **Returning Recognition & Apology Integration (`NpcDialogueEngine`, `NpcDialogueLibrary`, `NpcInteractionSystem`, `NpcBehaviorSystem`, `NpcEmotionSystem`, `NpcDialogueOverlay`, `HudOverlay`):** Returning NPCs recognize the player in proximity prompts, opening dialogue, remembered topics, emotional baselines, and ambient greetings (`TRUSTED_ALLY` smiles & waves warmly; `WARY`/`HOSTILE` recalls past incidents, skips friendly waves, expresses `ANGER`/`FEAR`, and surfaces an `Apologize` branch to repair hostility and rebuild trust).
- [x] **Schema v3 Persistence & Automated Verification (`NpcPersistenceManager`, `Phase334NpcMemoryAndRelationshipsTest`):** Atomic offline `npc_state.json` Schema v3 with 100% backward-compatible v1 & v2 migration; 96/96 pure-JVM tests verified.
- [ ] **Owner physical-device acceptance tests (`P334-01`–`P334-05` in `PENDING_DEVICE_TESTS.md`) — PENDING.**

### Phase 3.3.4-O1 — MeshOptimizer Offline Asset Integration *(CURRENT — AUTOMATED VERIFICATION PASS; OWNER PHYSICAL VERIFICATION PENDING)*
- [x] **MeshOptimizer Evaluation & Licensing Verification (`zeux/meshoptimizer` v1.3, MIT License):** Verified permissive MIT license, zero runtime Android NDK/JNI/Gradle dependency requirements when run offline via `gltfpack 1.3 -noq -km -kn -ke -kv`, and 100% standard glTF 2.0 / GLB compatibility (zero extensions) with existing `GltfLoader` + `GltfGpuCache`.
- [x] **Offline Static 3D Environment Pipeline (`tools/generate_environment_glbs.py`, `tools/optimize_environment_glb.py`, `tools/validate_environment_glbs.py`):** Generated and vertex-cache-optimized one static 3D environment model (`env_infinity_fountain.glb`, 3,518 verts / 5,900 tris / 4 slots / 3 PBR materials / 3 embedded PNG textures), reducing FIFO-16 vertex transforms by `-36.02%` (`6,224 -> 3,982`, ACMR `1.0549 -> 0.6749`, ATVR `1.7692 -> 1.1319`) and FIFO-32 transforms by `-28.95%` (`5,509 -> 3,914`) with exact 1:1 geometry, winding, material, and PNG SHA-256 preservation.
- [x] **Existing-Engine Runtime Mounting & Regression Verification (`EnvironmentPropAssetManager`, `StaticPropRenderer`, `Phase334O1MeshOptimizerTest`):** Mounted `env_infinity_fountain.glb` at Infinity Park `(-40, 0.20, -40)` reusing `GltfLoader`, `GltfGpuCache`, `vehicleShader`, and `shadowShader` with exact solid colliders preserved and skeletal character GLBs untouched; **102/102** pure-JVM tests PASS across 12 suites, `versionCode = 12` / `versionName = "3.3.4-O1"` / `BUILD_REVISION = "PHASE-3.3.4-O1"`, fresh debug APK built & SHA-256 verified.
- [ ] **Owner physical-device acceptance tests (`P334O1-01`–`P334O1-03` in `PENDING_DEVICE_TESTS.md`) — PENDING.**

### Phase 3.3.5+ — Cross-NPC Social Reactivity & City Rumors *(STRICTLY LOCKED)*
- Build atop Phase 3.3.1–3.3.4: shared social groups, cross-NPC rumor propagation, and district-level reputation.
- **Will NOT begin until explicitly authorized by the Project Owner.**

### Phase 3.4 — Living City Simulation & Daily Routines *(STRICTLY LOCKED)*
- Implement `NpcDailyRoutineProvider` and `TrafficWeatherHook` alongside dynamic 24-hour day/night lighting and `WeatherManager` via `DynamicAtmosphereHook`: commute schedules, weather reactions, dynamic rush-hour traffic shifts, and full city cadence.

---

## Phase 4+ — Core Gameplay Loops, Economy, Story Mode & Hybrid Online *(STRICTLY LOCKED)*
- Combat, health, emergency vehicles & police wanted systems (`CombatManager`, `PoliceManager`, `NpcEmergencyReactionHook`, `TrafficEmergencyHook`, `TrafficPoliceHook`), interactive interiors & economy (`EconomyManager`, `InventoryManager`), cinematic story & cooperative missions (`StoryManager`, `MissionManager`, `NpcMissionHook`, `TrafficMissionHook`), and optional downloadable HD asset packs (`HighResAssetPackManager`) / multiplayer (`NetworkManager`, `NpcNetworkSyncHook`, `TrafficNetworkSyncHook`).
