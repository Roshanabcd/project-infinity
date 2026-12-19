# Project Infinity: Open World — Resumable Master Plan (`ROADMAP-03-R3` Candidate)

> **Task ID:** `ROADMAP-03` — **Candidate Revision 3 (`ROADMAP-03-R3`)** (Prompt Pack Part 03 — `03-PERSISTENT-ROADMAP.md`)  
> **Candidate Isolation Notice:** Prepared as a **separate docs-only R3 candidate** under `docs/candidates/ROADMAP-03-R3/`. Prior candidate **`ROADMAP-03-R2`** at project root (`INFINITY_MASTER_PLAN.md` `64e1e8a0...`, `INFINITY_PROGRESS.json` `8c034ed9...`, `INFINITY_HANDOFF.md` `f2f93120...`, `docs/prompt-pack/PACK_REGISTRY.md` `68ba5ed6...`) remains **100% frozen and byte-for-byte untouched**.  
> **Task Type:** Documentation-only resumable roadmap & machine-readable progress ledger update (zero runtime, Gradle, signing, asset, or save modifications)  
> **Android Baseline on Disk:** `applicationId = "com.aistudio.projectinfinity.vqxkrm"`, `namespace = "com.example"`, `BUILD_REVISION = "PHASE-3.3.6"`, `versionName = "3.3.6"`, `versionCode = 26`  
> **Unchanged 243-File Source/Build Digest (`LC_ALL=C`):** `02077358c528df3612c72e91ca32347b97d9307110f55c59d25c999edeffd1fb`  
> **Prior Accepted Gates:** `SETUP-00` (`OWNER_ACCEPTED`), `AUDIT-01-R2` (`DOT_PASS` + `OWNER_ACCEPTED`), `BASELINE-02-R2` (`OWNER_ACCEPTED` via owner-relayed `"pass and continue"` in chat; verbatim Dot report text not pasted)  
> **Strict Honesty Policy:** Existing canonical docs (`PLAN.md`, `PROGRESS.md`, `PENDING_DEVICE_TESTS.md`, `REPOSITORY_INTEGRATION_TRACKER.md`) and frozen `ROADMAP-03-R2` files are preserved untouched and cross-referenced below. Nothing is marked complete based solely on documentation. All container test outcomes (`206/206` pure-JVM tests across 27 suites, 4 Python asset validators, `13/13` JSON specs) remain **AI Studio-reported (not independently verified by Dot)**; all `125 / 125` physical **Realme 12X 5G** checkpoints (`P23-01`–`P336-05`) remain `OWNER VERIFICATION REQUIRED`.

---

## 1. Canonical Project Documents Reused (Preserved Untouched)

Rather than duplicating or overwriting Project Infinity's existing canonical documentation or frozen `ROADMAP-03-R2`, this separate `ROADMAP-03-R3` candidate and its companion ledger (`docs/candidates/ROADMAP-03-R3/INFINITY_PROGRESS.json`) unify and point directly to every authoritative file on disk:

| Role | Canonical / Candidate Path | Preserved SHA-256 / Status |
|---|---|---|
| **Separate R3 Master Plan (`ROADMAP-03-R3`)** | `docs/candidates/ROADMAP-03-R3/INFINITY_MASTER_PLAN.md` | Separate docs-only R3 candidate (promoted to root only after Dot `PASS` + owner `Continue`) |
| **Separate R3 Progress Ledger (`ROADMAP-03-R3`)** | `docs/candidates/ROADMAP-03-R3/INFINITY_PROGRESS.json` | Separate machine-readable R3 ledger preserving `HIST-001`..`HIST-008` verbatim |
| **Separate R3 Candidate Handoff (`ROADMAP-03-R3`)** | `docs/candidates/ROADMAP-03-R3/INFINITY_HANDOFF.md` | Independent Dot QA verification handoff & digests for `ROADMAP-03-R3` |
| **Frozen R2 Master Plan (Untouched)** | `INFINITY_MASTER_PLAN.md` | `64e1e8a085b0d58d1b57036b764d2f053cb6e96462456412ed6e8cef914d836a` (FROZEN) |
| **Frozen R2 Progress Ledger (Untouched)** | `INFINITY_PROGRESS.json` | `8c034ed9e5eecf76e10f2e8dfd886d54d9c7284b4ddad86f2ed520df590dd057` (FROZEN) |
| **Frozen R2 Handoff (Untouched)** | `INFINITY_HANDOFF.md` | `f2f931206044338ecd1ff8f47717e31cfb449098a5266caa6156030eaa1488c9` (FROZEN) |
| **Frozen R2 Prompt Pack Registry (Untouched)** | `docs/prompt-pack/PACK_REGISTRY.md` | `68ba5ed6116dc2cf30d2565cab3e5266cea55747a5e55f0286396a55987ee961` (FROZEN) |
| **Permanent Android Master Reference** | `INFINITY_ANDROID_MASTER.md` | `87df676d687be7d1e2f05058a6e04f7c0a9be1fe563b64ecac93c2e01f7829b7` (untouched; outside R2) |
| **Verified File Inventory (`AUDIT-01-R2`)** | `INFINITY_FILE_INVENTORY.md` | `982ff4860e47300ff5c7b7ab82d4583a0e752963813350d5ce784983855a224e` (untouched) |
| **Verified Capability Matrix (`AUDIT-01-R2`)** | `INFINITY_CAPABILITIES.md` | `cf1e71b18315f10416794d7857b2581dad4706ce353223aaf477cf3951c10963` (untouched) |
| **Verified Baseline State (`BASELINE-02-R2`)** | `INFINITY_BASELINE.md` | `c4fd78734ace8ebbb8da7dd0e320a35743e3b81bfff8c0d42c26bde42678530a` (untouched) |
| **Original Phase Roadmap** | `PLAN.md` | Preserved untouched (`Phase 1` through `Phase 3.3.6`, locked `3.3.5-C+`, `3.4`, `4+`, 11-repo addendum) |
| **Original Progress Summary** | `PROGRESS.md` | Preserved untouched (historical phase records; never treated as independent Dot proof) |
| **Physical Hardware Checklist** | `PENDING_DEVICE_TESTS.md` | Preserved untouched (`125 / 125` Realme 12X 5G checkpoints `P23-01`–`P336-05` pending) |
| **11-Repository Integration Tracker** | `REPOSITORY_INTEGRATION_TRACKER.md` | Preserved untouched (`1/11` partial offline `MeshOptimizer`, `10/11` unintegrated) |
| **Core Design, Test & Asset Records** | `GAME.md`, `TESTING.md`, `ASSETS.md`, `app/src/main/assets/specs/*.json` (13 specs) | Preserved untouched |

---

## 2. Preserved Historical Phases, Baseline Commitments & Recorded Device Backlog Finding

1. **Revision Preservation:** Keep `PHASE-3.3.6` (`versionName = "3.3.6"`, `versionCode = 26`). Do **not** downgrade to `3.3.5-B` (`versionCode 25`) and do **not** renumber any official phase (`Phase 1`, `2.1`, `2.1-R1`, `2.2`, `2.3`, `2.4`, `3.1`, `3.2`, `3.3.1`–`3.3.4`, `3.3.4-O1/O2`, `3.3.4-R1`–`R10`, `3.3.5-A`, `3.3.5-B`, `3.3.6`, `3.3.5-C+`, `3.4`, `4+`).
2. **Strict Android vs PC / Server Separation:**
   - Android (`InfinityEngine`, OpenGL ES 3.0, offline APK) is the active runtime in this repository.
   - Linux & Windows (Godot 4 desktop) exist here **only** as `13` portable JSON specs, `13` Markdown specs, shared `.glb` models, and `33` CC0 `.wav` assets; no PC/server milestone counts as Android evidence.
   - `Story Mode` and `Online Mode` remain disabled (`MainMenuScreen.kt:202-220`) until explicitly authorized.
3. **All 5 Offline Persistence Schemas Protected:**
   - `saves/slot_0.json` (`SaveManager.kt:64-65`, Schema v3, migrates v1–v3, atomic `.tmp` + `.bak`)
   - `settings.json` (`SettingsManager.kt:415`, Schema v8, migrates v1–v7)
   - `npc_state.json` (`NpcPersistenceManager.kt:35`, Schema v4, migrates v1–v3, 16 persistent + 32 ambient LRU cap)
   - `traffic_state.json` (`TrafficPersistenceManager.kt:15`, Schema v1)
   - `character_customization.json` (`CharacterCustomization.kt:153`, Schema v1)
4. **Offline Privacy & Build Integrity:**
   - Zero `INTERNET` permission in `AndroidManifest.xml`; zero paid/cloud APIs.
   - Speech recognition is on-device when available (API 31+), otherwise offline-preferred (`EXTRA_PREFER_OFFLINE = true`) via Android's external `RecognitionService`, whose network behavior is not governed by this app's manifest and remains unverified.
   - Never alter `debug.keystore`, `debug.keystore.base64`, `signingConfigs` (`release` / `debugConfig`), or product flavors in `app/build.gradle.kts`.
5. **Historical Status Honesty (Phases 1–3.3.6):**
   - `Phase 1`, `Phase 2.1 / 2.1-R1`, `Phase 2.2 + Shader Precision`: Recorded in prior docs (`PROGRESS.md`, `PLAN.md`) as owner-approved baselines, **not re-observed by Dot**.
   - `Phase 2.3` through `Phase 3.3.6`: Implemented on disk with AI Studio-reported `206/206` pure-JVM tests across 27 suites + 4 Python asset validators + `13/13` JSON specs PASS (raw test outputs omitted from source ZIPs, not independently verified by Dot); **`125 / 125` physical Realme 12X 5G checkpoints remain `OWNER VERIFICATION REQUIRED`**.

### 2.1 Observed Physical-Device Backlog Finding (`DEFECT-DEV-05` — Recorded in `ROADMAP-03-R3`, Zero Runtime Changes)
- **Observed Build & Hardware:** Installed Android `3.3.6` (`versionCode = 26`, `BUILD_REVISION = "PHASE-3.3.6"`, base APK SHA-256 `20c694aef1589f4ed5965622db98157cde747fdd98ab9069defe3a20736203e3`) tested independently by Dot on owner's **Realme 12X 5G (`RMX3998`, Android 16)** via authorized Raspberry Pi USB ADB.
- **Recorded Bug (`DEFECT-DEV-05`):** Force-stopping Infinity while in the foreground previously caused `Medium / 45 FPS` graphics settings to reset to `Low / 30 FPS` on the next cold launch (reproduced twice by Dot).
- **Recorded Workaround:** Going to **Android Home** before closing/stopping preserved `Medium / 45 FPS` across both subsequent cold launches, and `Continue` loaded the same save cleanly.
- **Cause Status (Unproven Hypothesis):** These observations **support the suspected crash-loop safe-mode explanation** (`CrashDiagnosticsManager.kt` unclean-exit tracking + `GameManager.kt` safe-mode `settingsManager.update` overwrite) **but do not prove it**.
- **Backlog Tracking (No Runtime Fix in `ROADMAP-03-R3`):** Scheduled for root-cause confirmation and runtime repair in **`BUILD-05A`** (with physical Realme 12X 5G verification in **`BUILD-05B`** and cross-referenced in **`RESILIENCE-27A`**). Runtime code is strictly untouched in `ROADMAP-03-R3`.

---

## 3. Proposed Scope & Priority Ordering (For Roshan's Review Before Feature Expansion)

> **Owner Scope Gate:** Regressions, save/build/settings integrity (including `DEFECT-DEV-05`), Phase `3.3.5-B` voice/mic validation, and the 4 field-reported Android defects (**Priority 1**) are strictly scheduled **before** any new world/gameplay expansion (**Priorities 2–3**) and **before** any additional repository integrations (**Priority 4**). No feature expansion (`Parts 11–30`) will start without Roshan's explicit approval of this scope/ordering and sequential per-micro-task Dot `PASS` + `Continue`.

| Priority Band | Pack Parts | Micro-Task IDs | Focus & Rationale | Execution Prerequisite |
|---|---|---|---|---|
| **Priority 0 — Governance & QA Gate** | Parts `00`–`04` | `SETUP-00`, `AUDIT-01`, `BASELINE-02`, `ROADMAP-03`, `GATE-04` | Audit, baseline, resumable ledger, and simulated recovery/gate test before touching runtime code | Modules `00`–`04` installed (`ROADMAP-03-R3` separate candidate active for review; **`GATE-04` strictly on HOLD**) |
| **Priority 1 — Regressions, Data Integrity & Reported Android Defects** | Parts `05`–`10` | `BUILD-05A`, `BUILD-05B`, `VOICE-06A`, `VOICE-06B`, `AUDIO-07A`, `AUDIO-07B`, `ENTRY-08A`, `ENTRY-08B`, `BIKE-09A`, `BIKE-09B`, `COLLISION-10A`, `COLLISION-10B` | Protect builds/saves/settings (including `DEFECT-DEV-05` foreground force-stop `Medium/45 -> Low/30` reset), fix Kotlin `!!` warning, validate Phase `3.3.5-B` mic/echo/fallback, and fix all 4 reported Android defects (engine audio, unintended vehicle entry, overly fast bikes, weak collisions) with physical Realme 12X 5G verification splits (`*B`) | Upload corresponding Pack modules (`05`–`10`) or owner scope confirmation + sequential Dot `PASS` + `Continue` |
| **Priority 2 — Core World, Controls, Visuals, Atmosphere, NPCs & Traffic** | Parts `11`–`19` | `PLAYER-11A`, `PLAYER-11B`, `WORLD-12A`, `RENDER-13A`, `ENV-14A`, `ENV-14B`, `NPC-15A`, `NPC-15B`, `TRAFFIC-16A`, `VEH-17A`, `INTERIOR-18A`, `MAP-19A` | Stabilize controls/streaming/rendering/map first, then unlock locked `Phase 3.3.5-C+` (cross-NPC social/rumors), `Phase 3.4` (24h time, weather, daily routines, rush-hour traffic), vehicle expansion, and interiors | Priority 1 complete + owner authorization to unlock locked phases (`3.3.5-C+`, `3.4`, `4+`) + Pack modules `11`–`19` |
| **Priority 3 — Gameplay Loops, Economy, Activities, Events, UI, Privacy, Perf & Resilience** | Parts `20`–`27` | `MISSION-20A`, `ECON-21A`, `LIFE-22A`, `EVENTS-23A`, `UI-24A`, `PRIVACY-25A`, `PERF-26A`, `RESILIENCE-27A` | Offline missions/progression, inventory/economy, side activities, reactive city services, responsive HUD/accessibility, audio & mic privacy hardening, Realme 12X 5G profiling, and save/settings/crash resilience | Priority 2 complete + owner authorization for `Phase 4+` + Pack modules `20`–`27` |
| **Priority 4 — Mandatory Sequential 11-Repository Integration Track** | Part `28` | `REPO-28-01` through `REPO-28-11` | **Strictly 1 repository per subphase** in exact `PLAN.md` / `REPOSITORY_INTEGRATION_TRACKER.md` order (`MeshOptimizer` -> `Material Maker` -> `Godot 4` -> `Jolt` -> `Recast` -> `FastNoise2` -> `Terrain3D` -> `Effekseer` -> `Ozz-Animation` -> `The-Forge` -> `UnityVoxelTools` equivalent); zero duplicate engines | Scheduled Android phases (`Priorities 1–3`) complete + Pack module `28` |
| **Priority 5 — Future Feature Intake & Release Candidate** | Parts `29`–`30` | `INTAKE-29`, `RELEASE-30` | Standing future-feature intake governance (`29-FUTURE-FEATURE-INTAKE.md`, invokable on demand after `GATE-04` via explicit success rule) and final production readiness + full physical Realme 12X 5G sign-off (`30-RELEASE-CANDIDATE.md`) | Pack modules `29`–`30` uploaded + all required prior micro-tasks `OWNER_ACCEPTED` or approved `NOT_APPLICABLE` |

---

## 4. Complete Micro-Task Breakdown (50 Atomic Tasks — Synced 1:1 with `docs/candidates/ROADMAP-03-R3/INFINITY_PROGRESS.json`)

> **Status Enum (Strict):** `NOT_STARTED` | `IN_PROGRESS` | `BLOCKED` | `CANDIDATE_READY` | `DOT_FAIL` | `DOT_PASS` | `OWNER_ACCEPTED` | `NOT_APPLICABLE`  
> Every micro-task below carries full metadata (`stable_id`, `original_phase_id`, `title`, `dependencies`, `approved_scope`, `allowed_paths`, `measurable_acceptance_tests`, `status`, `candidate_revision`, `apk_sha256`, `evidence_location`, `dot_verdict`, `owner_acceptance`, `next_eligible_id`) in `docs/candidates/ROADMAP-03-R3/INFINITY_PROGRESS.json`.

### 4.1 Priority 0 — Governance, Audit, Baseline, Roadmap & QA Gate (Parts `00`–`04`)

| Stable ID | Pack Part | Original Phase ID | Title | Dependencies | Status | Next Eligible ID |
|---|---|---|---|---|---|---|
| `SETUP-00` | `00` | `GOVERNANCE-00` | Install Modular Master Prompt Pack (`00`–`04` + guides) & register baseline without runtime edits | `[]` | `OWNER_ACCEPTED` | `AUDIT-01` |
| `AUDIT-01` | `01` | `AUDIT-PHASE-3.3.6` | Exhaustive read-only file inventory & capability audit (`AUDIT-01-R2`) | `["SETUP-00"]` | `OWNER_ACCEPTED` | `BASELINE-02` |
| `BASELINE-02` | `02` | `BASELINE-PHASE-3.3.6` | Reconcile reported history vs actual disk state, defects, mic & saves (`BASELINE-02-R2`) | `["AUDIT-01"]` | `OWNER_ACCEPTED` | `ROADMAP-03` |
| `ROADMAP-03` | `03` | `ROADMAP-PHASE-3.3.6` | Create resumable `INFINITY_MASTER_PLAN.md` & `INFINITY_PROGRESS.json` ledger (`ROADMAP-03-R3`) | `["BASELINE-02"]` | **`CANDIDATE_READY`** | **`GATE-04`** |
| `GATE-04` | `04` | `GATE-PROTOCOL-04` | Verify Dot QA gate, candidate binding & context-loss recovery with labeled simulated fixtures | `["ROADMAP-03"]` | `NOT_STARTED` | `BUILD-05A` |

### 4.2 Priority 1 — Build/Save/Settings Protection, Voice Regression & 4 Reported Android Defects (Parts `05`–`10`)

| Stable ID | Pack Part | Original Phase ID | Title | Dependencies | Status | Next Eligible ID |
|---|---|---|---|---|---|---|
| `BUILD-05A` | `05` | `Phase 3.3.6` | Fix `Phase334R10DrivingHudLayoutTest.kt:257` warning, protect all 5 save/settings schemas (incl. `DEFECT-DEV-05` foreground force-stop `Medium/45 -> Low/30` reset investigation/fix) & establish baseline candidate APK | `["GATE-04"]` | `NOT_STARTED` | `BUILD-05B` |
| `BUILD-05B` | `05` | `Phase 3.3.6` | Physical Realme 12X 5G baseline install, launch, save preservation & `DEFECT-DEV-05` foreground force-stop vs Home-first settings persistence verification | `["BUILD-05A"]` | `NOT_STARTED` | `VOICE-06A` |
| `VOICE-06A` | `06` | `Phase 3.3.5-A / 3.3.5-B / 3.3.6` | Automated regression audit of 7-gate mic auth, 3-layer echo guard, cancel races & fallback UX | `["BUILD-05B"]` | `NOT_STARTED` | `VOICE-06B` |
| `VOICE-06B` | `06` | `Phase 3.3.5-A / 3.3.5-B / 3.3.6` | Physical Realme 12X 5G mic, echo bleed, Airplane-Mode fallback & green mic indicator check (`P335A/B`, `P336`) | `["VOICE-06A"]` | `NOT_STARTED` | `AUDIO-07A` |
| `AUDIO-07A` | `07` | `Phase 2.3 / 3.3.4-R5` | Repair weak/missing vehicle engine audio synthesis harmonics, mix ceiling & pooled SFX channel (`VehicleAudioManager.kt`) | `["VOICE-06B"]` | `NOT_STARTED` | `AUDIO-07B` |
| `AUDIO-07B` | `07` | `Phase 2.3 / 3.3.4-R5` | Physical Realme 12X 5G speaker engine-audio, ignition & SFX overlap check (`P23-10`, `P334R5-02`) | `["AUDIO-07A"]` | `NOT_STARTED` | `ENTRY-08A` |
| `ENTRY-08A` | `08` | `Phase 2.3 / 3.3.4-R1` | Prevent unintended vehicle entry via facing/intent gating, HUD spacing & `camera_look_pad` gesture hardening | `["AUDIO-07B"]` | `NOT_STARTED` | `ENTRY-08B` |
| `ENTRY-08B` | `08` | `Phase 2.3 / 3.3.4-R1` | Physical Realme 12X 5G walk-past, NPC-near-vehicle & intentional enter/exit check (`P23-02`, `P334R1-03`) | `["ENTRY-08A"]` | `NOT_STARTED` | `BIKE-09A` |
| `BIKE-09A` | `09` | `Phase 2.3 / 3.3.4-R2 / 3.3.4-R8` | Calibrate motorbike/bicycle launch ramp, throttle feel, lean & JSON spec parity (`motorcycle_physics_spec.json`) | `["ENTRY-08B"]` | `NOT_STARTED` | `BIKE-09B` |
| `BIKE-09B` | `09` | `Phase 2.3 / 3.3.4-R2 / 3.3.4-R8` | Physical Realme 12X 5G timed motorbike acceleration, lean & stability check (`P23-04`, `P334R2`, `P334R8`) | `["BIKE-09A"]` | `NOT_STARTED` | `COLLISION-10A` |
| `COLLISION-10A` | `10` | `Phase 2.3 / 3.3.4-R1,R3,R4,R5,R9` | Improve perceived vehicle collision impulse, camera/audio feedback & recovery while preserving SAT OBB specs | `["BIKE-09B"]` | `NOT_STARTED` | `COLLISION-10B` |
| `COLLISION-10B` | `10` | `Phase 2.3 / 3.3.4-R1,R3,R4,R5,R9` | Physical Realme 12X 5G vehicle/prop/pedestrian collision & recovery verification (`P23-06`, `P334R1/R3/R4/R5/R9`) | `["COLLISION-10A"]` | `NOT_STARTED` | `PLAYER-11A` |

### 4.3 Priority 2 — Core World, Controls, Visuals, Atmosphere, NPCs & Traffic (Parts `11`–`19`)

| Stable ID | Pack Part | Original Phase ID | Title | Dependencies | Status | Next Eligible ID |
|---|---|---|---|---|---|---|
| `PLAYER-11A` | `11` | `Phase 1 / 2.1 / 3.3.4-R6` | Polish on-foot movement, jump/crouch/sprint feel, camera collision & touch ergonomics | `["COLLISION-10B"]` | `NOT_STARTED` | `PLAYER-11B` |
| `PLAYER-11B` | `11` | `Phase 1 / 2.1 / 3.3.4-R6` | Physical Realme 12X 5G controls, camera & 5-surface footstep audio check (`P334R6-01`–`P334R6-04`) | `["PLAYER-11A"]` | `NOT_STARTED` | `WORLD-12A` |
| `WORLD-12A` | `12` | `Phase 2.2 / 3.3.4-R7` | Stabilize 36-sector open-world streaming, district seams, bridges & terrain elevation continuity | `["PLAYER-11B"]` | `NOT_STARTED` | `RENDER-13A` |
| `RENDER-13A` | `13` | `Phase 2.4 / 3.3.4-O1,O2` | Polish mobile GLES 3.0 PBR lighting, shadows, cockpits & original assets (`P24`, `P334O1`, `P334O2`) | `["WORLD-12A"]` | `NOT_STARTED` | `ENV-14A` |
| `ENV-14A` | `14` | `Phase 3.4` *(Locked)* | Implement dynamic 24-hour day/night lighting via `DynamicAtmosphereHook` + portable spec | `["RENDER-13A"]` | `NOT_STARTED` | `ENV-14B` |
| `ENV-14B` | `14` | `Phase 3.4` *(Locked)* | Implement offline `WeatherManager`, ambient soundscape & `TrafficWeatherHook` reactions | `["ENV-14A"]` | `NOT_STARTED` | `NPC-15A` |
| `NPC-15A` | `15` | `Phase 3.3.5-C+` *(Locked)* | Implement cross-NPC social reactivity, shared groups & offline district rumors atop Phase 3.3.6 | `["ENV-14B"]` | `NOT_STARTED` | `NPC-15B` |
| `NPC-15B` | `15` | `Phase 3.4` *(Locked)* | Implement `NpcDailyRoutineProvider` commute schedules, shift occupancy & weather routines | `["NPC-15A"]` | `NOT_STARTED` | `TRAFFIC-16A` |
| `TRAFFIC-16A` | `16` | `Phase 3.2 / 3.4` | Polish autonomous traffic AI, signals, overtaking, rush-hour cadence & `P32-01`–`P32-10` verification | `["NPC-15B"]` | `NOT_STARTED` | `VEH-17A` |
| `VEH-17A` | `17` | `Phase 2.3 / 4+` *(Locked)* | Complete approved vehicle system features & garage upgrades preserving 8 categories & Save v3+ | `["TRAFFIC-16A"]` | `NOT_STARTED` | `INTERIOR-18A` |
| `INTERIOR-18A` | `18` | `Phase 4+` *(Locked)* | Build usable world interiors & interactable locations with streaming/collision/save safety | `["VEH-17A"]` | `NOT_STARTED` | `MAP-19A` |
| `MAP-19A` | `19` | `Phase 2.2 / 3.2 / 3.3.4-R10` | Finish GPS, minimap discovery markers, live congestion rerouting & `P334R10-01`–`P334R10-05` verification | `["INTERIOR-18A"]` | `NOT_STARTED` | `MISSION-20A` |

### 4.4 Priority 3 — Gameplay Loops, Economy, Activities, Events, UI, Privacy, Perf & Resilience (Parts `20`–`27`)

| Stable ID | Pack Part | Original Phase ID | Title | Dependencies | Status | Next Eligible ID |
|---|---|---|---|---|---|---|
| `MISSION-20A` | `20` | `Phase 4+` *(Locked)* | Implement approved offline gameplay loop (`MissionManager` / `DialogueGraphProvider` integration) | `["MAP-19A"]` | `NOT_STARTED` | `ECON-21A` |
| `ECON-21A` | `21` | `Phase 4+` *(Locked)* | Implement persistent offline inventory & currency (`InventoryManager` / `EconomyManager`) with save migration | `["MISSION-20A"]` | `NOT_STARTED` | `LIFE-22A` |
| `LIFE-22A` | `22` | `Phase 4+` *(Locked)* | Extend optional original open-world player activities integrated with districts, NPCs & vehicles | `["ECON-21A"]` | `NOT_STARTED` | `EVENTS-23A` |
| `EVENTS-23A` | `23` | `Phase 4+` *(Locked)* | Add approved offline reactive world events & city emergency/service systems | `["LIFE-22A"]` | `NOT_STARTED` | `UI-24A` |
| `UI-24A` | `24` | `Phase 2.4 / 3.3.4-R10 / 3.3.5-A` | Finish responsive HUD, Settings accessibility, 48 dp touch targets & adaptive multi-window layouts | `["EVENTS-23A"]` | `NOT_STARTED` | `PRIVACY-25A` |
| `PRIVACY-25A` | `25` | `Phase 3.3.4-R6 / 3.3.5-A / 3.3.5-B` | Harden offline audio mix & microphone/speech-provider privacy (strict on-device toggle & manifest verification) | `["UI-24A"]` | `NOT_STARTED` | `PERF-26A` |
| `PERF-26A` | `26` | `Phase 3.3.4-R7` | Optimize & profile on physical Realme 12X 5G (30/45/60 FPS pacing, memory, thermal soak; `P334R7`) | `["PRIVACY-25A"]` | `NOT_STARTED` | `RESILIENCE-27A` |
| `RESILIENCE-27A` | `27` | `Phase 1–3.3.6` | Harden all 5 persistence schemas against corruption/migration faults & verify crash-loop recovery without overwriting saved user graphics settings (`DEFECT-DEV-05` regression guard) | `["PERF-26A"]` | `NOT_STARTED` | `REPO-28-01` |

### 4.5 Priority 4 — Mandatory Sequential 11-Repository Integration Track (Part `28` — Exact Preserved Order, ONE Repo Per Subphase)

> **Rule (`PLAN.md` & `REPOSITORY_INTEGRATION_TRACKER.md`):** Begins **only** after scheduled Android phases complete (`RESILIENCE-27A` accepted). Never integrate two repositories simultaneously; never embed a second 3D engine inside Android's `InfinityEngine`.

| Order | Stable ID | Original Phase ID | Repository & License | Current Audited Status | Dependencies | Status | Next Eligible ID |
|---:|---|---|---|---|---|---|---|
| 1 | `REPO-28-01` | `Phase 4-TECH-O3` | `MeshOptimizer` (`zeux/meshoptimizer` v1.3, MIT) — remaining 7 vehicle GLBs & static props | Partial (`1/11`, offline `gltfpack` on 2/11 GLBs) | `["RESILIENCE-27A"]` | `NOT_STARTED` | `REPO-28-02` |
| 2 | `REPO-28-02` | `Phase 4-TECH-M1` | `Material Maker` (`RodZill4/material-maker`, MIT) — offline `.ptex` PBR texture pipeline | Not integrated (`0` files) | `["REPO-28-01"]` | `NOT_STARTED` | `REPO-28-03` |
| 3 | `REPO-28-03` | `Phase 4-CP1` | `Godot Engine 4` (`godotengine/godot`, MIT) — Linux/Windows desktop parity track (never embedded in Android) | Not integrated (`0` project files; 13 specs + 33 WAVs ready) | `["REPO-28-02"]` | `NOT_STARTED` | `REPO-28-04` |
| 4 | `REPO-28-04` | `Phase 4-TECH-P1` | `Jolt Physics` (`jrouwe/JoltPhysics`, MIT) — desktop Godot Jolt parity first -> optional profile-gated Android NDK eval | Not integrated (`0` files) | `["REPO-28-03"]` | `NOT_STARTED` | `REPO-28-05` |
| 5 | `REPO-28-05` | `Phase 4-TECH-N1` | `Recast Navigation` (`recastnavigation/recastnavigation`, Zlib) — offline navmesh baker & shared loader | Not integrated (`0` files) | `["REPO-28-04"]` | `NOT_STARTED` | `REPO-28-06` |
| 6 | `REPO-28-06` | `Phase 4-TECH-T1` | `FastNoise2` (`Auburn/FastNoise2`, MIT) — offline deterministic terrain/biome heightmap export | Not integrated (`0` files) | `["REPO-28-05"]` | `NOT_STARTED` | `REPO-28-07` |
| 7 | `REPO-28-07` | `Phase 4-TECH-T2` | `Terrain3D` (`TokisanGames/Terrain3D`, MIT) — desktop Godot 4 GDExtension paired with shared heightmap contract | Not integrated (`0` files; desktop-only) | `["REPO-28-06"]` | `NOT_STARTED` | `REPO-28-08` |
| 8 | `REPO-28-08` | `Phase 4-TECH-FX1` | `Effekseer` (`effekseer/Effekseer`, MIT) — offline flipbook/particle specs + desktop GDExtension / optional Android JNI | Not integrated (`0` files) | `["REPO-28-07"]` | `NOT_STARTED` | `REPO-28-09` |
| 9 | `REPO-28-09` | `Phase 4-TECH-A1` | `Ozz-Animation` (`guillaumeblanc/ozz-animation`, MIT) — profile-gated Android CPU skinning evaluation only | Not integrated (`0` files) | `["REPO-28-08"]` | `NOT_STARTED` | `REPO-28-10` |
| 10 | `REPO-28-10` | `Phase 4-TECH-R1` | `The-Forge` (`ConfettiFX/The-Forge`, Apache-2.0) — non-conflicting shader/PBR architectural reference audit only | Not integrated (`0` files; never duplicate renderer) | `["REPO-28-09"]` | `NOT_STARTED` | `REPO-28-11` |
| 11 | `REPO-28-11` | `Phase 4-TECH-V1` | `UnityVoxelTools` (MIT / Unity C#-coupled) — incompatible direct import; scope eval for clean voxel equivalent if needed | Not integrated (`0` files; incompatible C#) | `["REPO-28-10"]` | `NOT_STARTED` | `RELEASE-30` |

### 4.6 Priority 5 — Future Feature Intake (On-Demand) & Release Candidate (Parts `29`–`30`)

| Stable ID | Pack Part | Original Phase ID | Title | Dependencies | Status | Next Eligible ID |
|---|---|---|---|---|---|---|
| `INTAKE-29` | `29` | `GOVERNANCE-29` | Future feature intake workflow (`ON_DEMAND_REQUIRES_OWNER_REQUEST`; requires `29-FUTURE-FEATURE-INTAKE.md` + explicit owner request + accepted dependencies; never auto-selected) | `["GATE-04"]` | `NOT_STARTED` | `null` |
| `RELEASE-30` | `30` | `RELEASE-CANDIDATE` | Final production readiness, full 125+ physical Realme 12X 5G checkpoint sign-off & APK/AAB verification | `["RESILIENCE-27A", "REPO-28-11"]` | `NOT_STARTED` | `null` |

---

## 5. Deterministic Next-Task Selection, Atomic Checkpointing & Fresh-Session Resume Protocol

### 5.1 Deterministic Next-Task Rule (Explicit On-Demand Success Rule Added in `ROADMAP-03-R3`)
Every task in `INFINITY_PROGRESS.json` declares `required_pack_module`, `selection_mode` (`"STANDARD"` or `"ON_DEMAND_REQUIRES_OWNER_REQUEST"`), and `explicit_owner_request_present` (`true`/`false`). A cold-start selector MUST evaluate these gates in strict order:

1. **Blocking-Status Hard Stop (Includes `BLOCKED`):** If **any** task in `INFINITY_PROGRESS.json` has `status` in `["IN_PROGRESS", "CANDIDATE_READY", "DOT_FAIL", "DOT_PASS", "BLOCKED"]`, **STOP progression immediately** (`outcome = "HALT_BLOCKING_STATUS"`, `selected_next = null`, `blocking_tasks = [...]`). Report the exact blocking task(s) to Roshan. **Never** skip past a `BLOCKED` or unresolved active task to select any later or on-demand task.
2. **Explicit On-Demand Eligibility & Success Rule:** Iterate `INFINITY_PROGRESS.json.tasks` in array order for tasks with `selection_mode == "ON_DEMAND_REQUIRES_OWNER_REQUEST"` and `status == "NOT_STARTED"`:
   - If `explicit_owner_request_present != true`, **exclude** the task from automatic selection (continue checking remaining tasks / proceed to Step 3).
   - If `explicit_owner_request_present == true`:
     - Verify all `dependencies` are in `["OWNER_ACCEPTED", "NOT_APPLICABLE"]`. If any dependency is unmet, **STOP progression immediately** (`outcome = "HALT_UNMET_DEPENDENCIES"`, `selected_next = null`, `pending_task_id = task.stable_id`, `unmet_dependencies = [...]`). Never bypass prerequisites.
     - Verify `required_pack_module` exists on disk under `docs/prompt-pack/`. If absent, **STOP progression immediately** (`outcome = "HALT_MISSING_MODULE"`, `selected_next = null`, `pending_task_id = task.stable_id`, `missing_module = task.required_pack_module`).
     - **Explicit Success Rule:** When Step 1 passed (zero blocking tasks), `explicit_owner_request_present == true`, all `dependencies` are in `["OWNER_ACCEPTED", "NOT_APPLICABLE"]`, **and** `required_pack_module` exists on disk, **immediately return `outcome = "SELECT_NEXT"` and `selected_next = task.stable_id`** (without falling through to Step 3).
3. **Earliest Dependency-Ready Standard Task & Required Module Availability Gate:** If no explicitly requested on-demand task matched in Step 2, iterate `INFINITY_PROGRESS.json.tasks` in exact topological array order and locate the **first** task with `selection_mode == "STANDARD"`, `status == "NOT_STARTED"`, and all `dependencies` in `["OWNER_ACCEPTED", "NOT_APPLICABLE"]`:
   - Check that `required_pack_module` exists on disk under `docs/prompt-pack/`.
   - If `required_pack_module` is **missing**, **STOP progression immediately** (`outcome = "HALT_MISSING_MODULE"`, `selected_next = null`, reporting `pending_task_id` and `missing_module`) and ask Roshan to upload the module (or explicitly approve scope). **Never** skip past a missing-module task.
   - If `required_pack_module` **exists**, return `outcome = "SELECT_NEXT"`, `selected_next = task.stable_id`.
4. **Current Candidate State (`ROADMAP-03-R3`, Separate Candidate; `ROADMAP-03-R2` Frozen at Root):**
   - Active blocking task: **`ROADMAP-03`** (`CANDIDATE_READY`, awaiting independent Dot verification of `ROADMAP-03-R3` -> `HALT_BLOCKING_STATUS`, **`GATE-04` strictly on HOLD**).
   - Deterministic next eligible task upon independent Dot `PASS` for `ROADMAP-03-R3` + explicit owner `Continue`: **`GATE-04`** (`selection_mode = "STANDARD"`, `docs/prompt-pack/04-DOT-GATE-AND-RECOVERY.md` present on disk).

### 5.2 Atomic Ledger Checkpointing & Reload Verification
Whenever `INFINITY_PROGRESS.json` is updated:
1. Write updated JSON to a temporary file (`*.tmp`), never mutating prior `history[]` entries in place (append new transitions to `history[]`).
2. Validate JSON syntax, unique `stable_id`s, zero orphan `dependencies` or `next_eligible_id` references, strict acyclicity (DAG), exact 8-value status enum, blocking-status stop invariant, required module / on-demand eligibility & success rule fields, and simulated selector regressions.
3. Atomically rename `.tmp` -> target ledger file and immediately reload + re-run the validator to prove consistency on disk.
4. Refresh the candidate handoff with the exact final SHA-256 hashes of every candidate artifact and the unchanged/updated 243-file `LC_ALL=C` source/build digest.

### 5.3 Fresh-Session Resume Protocol (Zero Reliance on Chat History)
A brand-new AI Studio session resumes cleanly by executing these exact steps without relying on chat memory:
1. Read `INFINITY_PROGRESS.json` (or active separate candidate ledger), `INFINITY_MASTER_PLAN.md`, `INFINITY_HANDOFF.md`, `docs/prompt-pack/PACK_REGISTRY.md`, `INFINITY_ANDROID_MASTER.md`, `INFINITY_BASELINE.md`, `INFINITY_FILE_INVENTORY.md`, and `INFINITY_CAPABILITIES.md`.
2. Recompute the `LC_ALL=C` 243-file source/build digest and document SHA-256 hashes, comparing them against the candidate handoff and ledger.
3. Run the deterministic next-task selector (Section 5.1) against the real disk state of `docs/prompt-pack/` and verify zero orphan dependencies / duplicate IDs.
4. Report the exact active/blocking task, candidate revision/hashes, missing modules (if any), and next eligible task to Roshan — **never** restarting accepted tasks, **never** skipping `BLOCKED` work, **never** offering unrequested/unuploaded on-demand work, **never** skipping Dot QA, and **never** treating a resume check as owner acceptance.

### 5.4 Simulated Selector Regression Suite (`SIMULATED_REGRESSION_FIXTURE_NOT_REAL_EVIDENCE`)
> **Fixture Label:** All scenarios below are **disposable in-memory simulated regressions** (`SIMULATED_REGRESSION_FIXTURE_NOT_REAL_EVIDENCE`) mirrored in `docs/candidates/ROADMAP-03-R3/INFINITY_PROGRESS.json` under `governance.simulated_selector_regressions`. They never modify real disk state or accepted history.

| Fixture ID | Simulated In-Memory Ledger & Disk State | Required Deterministic Selector Outcome |
|---|---|---|
| `REG-SIM-01` *(Dot `ROADMAP-03` Repro)* | `ROADMAP-03 = OWNER_ACCEPTED`, `GATE-04 = OWNER_ACCEPTED`, `BUILD-05A = BLOCKED`, `docs/prompt-pack/29-FUTURE-FEATURE-INTAKE.md` absent, `INTAKE-29.explicit_owner_request_present = false` | **`HALT_BLOCKING_STATUS`** (`blocking_tasks = ["BUILD-05A"]`, `selected_next = null`). Must **NOT** skip `BUILD-05A` and must **NOT** return `INTAKE-29`. |
| `REG-SIM-02` *(Missing Module Guard)* | `ROADMAP-03 = OWNER_ACCEPTED`, `GATE-04 = OWNER_ACCEPTED`, `BUILD-05A = NOT_STARTED`, `docs/prompt-pack/05-BUILD-AND-SAVE-BASELINE.md` absent, `29-FUTURE-FEATURE-INTAKE.md` absent, `INTAKE-29.explicit_owner_request_present = false` | **`HALT_MISSING_MODULE`** (`pending_task_id = "BUILD-05A"`, `missing_module = "docs/prompt-pack/05-BUILD-AND-SAVE-BASELINE.md"`, `selected_next = null`). Must **NOT** fall through to `INTAKE-29`. |
| `REG-SIM-03` *(Unrequested On-Demand Guard)* | All scheduled tasks through `REPO-28-11` = `OWNER_ACCEPTED`, `INTAKE-29 = NOT_STARTED` (`explicit_owner_request_present = false`, `29-FUTURE-FEATURE-INTAKE.md` absent), `30-RELEASE-CANDIDATE.md` present | Must **NOT** auto-select `INTAKE-29`; evaluates `RELEASE-30` (`SELECT_NEXT = "RELEASE-30"` when module present, or `HALT_MISSING_MODULE` for `30-RELEASE-CANDIDATE.md` when absent). |
| `REG-SIM-04` *(Requested On-Demand Missing Module Guard)* | `ROADMAP-03 = OWNER_ACCEPTED`, `GATE-04 = OWNER_ACCEPTED`, `BUILD-05A = NOT_STARTED`, `INTAKE-29.explicit_owner_request_present = true`, `29-FUTURE-FEATURE-INTAKE.md` absent | **`HALT_MISSING_MODULE`** (`pending_task_id = "INTAKE-29"`, `missing_module = "docs/prompt-pack/29-FUTURE-FEATURE-INTAKE.md"`, `selected_next = null`). |
| `REG-SIM-05` *(Blocked Precedence Over On-Demand)* | `ROADMAP-03 = OWNER_ACCEPTED`, `GATE-04 = OWNER_ACCEPTED`, `BUILD-05A = BLOCKED`, `INTAKE-29.explicit_owner_request_present = true`, `29-FUTURE-FEATURE-INTAKE.md` simulated present | **`HALT_BLOCKING_STATUS`** (`blocking_tasks = ["BUILD-05A"]`, `selected_next = null`). Active `BLOCKED` task halts progression even before on-demand work. |
| `REG-SIM-06` *(Happy Path After `ROADMAP-03` Acceptance)* | `ROADMAP-03 = OWNER_ACCEPTED`, real disk `docs/prompt-pack/04-DOT-GATE-AND-RECOVERY.md` present | **`SELECT_NEXT`** (`selected_next = "GATE-04"`). |
| `REG-SIM-07` *(Explicit On-Demand Success Path — New in R3)* | `ROADMAP-03 = OWNER_ACCEPTED`, `GATE-04 = OWNER_ACCEPTED`, `BUILD-05A = NOT_STARTED`, `INTAKE-29.explicit_owner_request_present = true`, `docs/prompt-pack/29-FUTURE-FEATURE-INTAKE.md` simulated present | **`SELECT_NEXT`** (`selected_next = "INTAKE-29"`). Explicitly requested on-demand task with accepted dependencies, zero blocking tasks, and present module is deterministically selected without falling through to `BUILD-05A`. |
| `REG-SIM-08` *(Requested On-Demand Unmet Dependency Guard — New in R3)* | `ROADMAP-03 = OWNER_ACCEPTED`, `GATE-04 = NOT_STARTED`, `INTAKE-29.explicit_owner_request_present = true`, `docs/prompt-pack/29-FUTURE-FEATURE-INTAKE.md` simulated present | **`HALT_UNMET_DEPENDENCIES`** (`pending_task_id = "INTAKE-29"`, `unmet_dependencies = ["GATE-04"]`, `selected_next = null`). Explicitly requested on-demand task must **NOT** bypass its unaccepted dependency `GATE-04`. |
