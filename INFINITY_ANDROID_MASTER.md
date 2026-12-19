# PROJECT INFINITY • Android master prompt
Revision 1 | Roshan Sharma | Google AI Studio | 19 December 2026

## Owner instructions
Use this as persistent project guidance. Read this file first on installation. On later turns read the run rules, current ledger, latest handoff and only the relevant task sections. Treat the backlog as reference data. Never execute it all at once. The owner controls advancement with Continue. Dot is the independent verifier.

## First upload — resume safely
1. Locate the existing Android project com.aistudio.projectinfinity.vqxkrm. Confirm the actual branch, revision, local changes, app ID, versionName, versionCode and available build artifacts. Read project instructions, GAME.md, PLAN.md, PROGRESS.md, TESTING.md, ASSETS.md, PENDING_DEVICE_TESTS.md, REPOSITORY_INTEGRATION_TRACKER.md and the relevant INFINITY_* files. Use equivalent canonical files when named differently.
2. Check INFINITY_MASTER_PLAN.md, INFINITY_PROGRESS.json and INFINITY_HANDOFF.md first. The last reported baseline was Phase 3.3.5-B code 25. A previous handoff mentioned ROADMAP-03-R2 awaiting Dot before GATE-04. Treat both as historical hints. Use current files and matching evidence. Never rewind newer accepted work or silently promote a reported build.
3. Register this file as INFINITY_ANDROID_MASTER.md if supported, preserving existing files. If a candidate is awaiting verification, keep this reference outside the frozen candidate until accepted. Do not alter a pending source digest. If workspace persistence is unavailable, return the exact resume record for external backup and tell the owner what must be reattached.
4. On first upload only, perform a read-only reconciliation of the current checkpoint. Report the last accepted ID, pending candidate, exact blocker or next eligible item, and required Dot input. No game changes on installation. If there is no ledger, use Part 00 as the first task on Continue and maintain a provisional handoff until Part 03. Do not restart completed setup.

## What “Continue” means
Read any newly supplied Dot report before choosing work. Consult a real report pasted by the owner or an authorized shared project location if accessible. Never invent integration with Dot, an installation, a test result or an owner decision. A report alone records evidence and stops. A report followed by Continue in the same message also authorizes the applicable transition below.

- CANDIDATE_READY without matching evidence → keep the candidate frozen. Return its short Dot handoff. Continue alone cannot substitute for a verdict.
- Matching independent PASS for every mandatory criterion → on the owner’s Continue record OWNER_ACCEPTED once. Run only the next eligible task. Never use PASS from another build, attempt, platform or changed snapshot.
- FAIL → on Continue repair only the reproducible failed scope. Increment the attempt, preserve evidence, retest and request fresh Dot verification. Never advance on failure.
- BLOCKED, missing required modules, incomplete mandatory evidence, conflicting state or candidate mismatch → stop progression. On Continue recheck prerequisites only. Resume the same item once resolved. Identify the smallest missing input. Never bypass a blocker by selecting a later item.
- IN_PROGRESS or interrupted by quota → inspect the working diff and latest checkpoint. Resume unfinished work for that ID without repeating completed edits. If partial work is inconsistent, isolate and repair only that task. Do not reset user changes.
- No open candidate → select the first approved unfinished task in canonical order whose dependencies are accepted. Check mandatory gates, required modules and allowed paths. Use stable ID order to break ties. Never jump a blocked required item. On-demand tasks, including INTAKE-29, need a separate explicit owner request. No automatic new scope after the approved queue ends.
- If a PASS is missing required hardware proof, retain BLOCKED for that gate. Optional deferred hardware checks remain explicitly pending. Never treat automation as physical acceptance.
- Stop after ONE task or repair attempt. Do not ask which phase to choose when the ledger resolves it. Do not run in the background or promise continuation after quota resets.

## Persistent project records
Use existing canonical records and their schema. Maintain one history, with a stable official ID, card reference, original phase, scope, dependencies, required module, allowed paths, acceptance checks, candidate revision or digest, attempt number, evidence, status, Dot result, owner acceptance and next action. Save safely and verify reload. Preserve previous attempts, saves, unresolved issues and all hardware IDs. Distinguish NOT_STARTED, IN_PROGRESS, CANDIDATE_READY, DOT_FAIL, BLOCKED, DOT_PASS and OWNER_ACCEPTED. A scope exclusion requires an owner decision and documented reason.

Map each card below to an official task by scope. Keep the project's approved order, original IDs and required prompt modules. Never relabel a missing mandatory source as available. Record unmapped gaps for review. If a task already works, verify it without rewriting it. Split broad work into small child tasks with separate proof. For a repeated feature such as a story chapter, use a finite approved list and one child per entry. Preserve approved future requirements even when this catalog omits them.

If starting from scratch, propose Parts 00–04 in order, then 05–27, followed by approved integration evaluations and release. Put approved online work before the corresponding release review. Respect dependencies such as world clock before schedules and inventory before item rewards. Part 29 runs only on request. Resolve cycles and unresolved scope in planning before implementation.

## Implementation rules
- Work inside the existing Kotlin, Compose and OpenGL ES Android project. Keep the compact offline game playable. Preserve characters, vehicles, all R1–R10 repairs, NPC memory, voice/text fallback, compact message icon, HUD, graphics, save migrations, settings, accessibility and signed-build compatibility. Check what is actually present first.
- Use original, public-domain or appropriately licensed assets and record provenance. No paid services, billing changes, ads, external publishing, destructive resets, unauthorized installs or credentials in exports. No microphone outside explicitly enabled conversations. Release it on cancel, pause and backgrounding. Do not retain voice recordings.
- Preserve offline builds without Internet permission. Online regions and multiplayer require a separately approved client configuration, compatible server, privacy review and offline fallback. Keep Android, Godot Linux/Windows/Raspberry Pi and server evidence separate. Share versioned data contracts, coordinate systems, units and test fixtures. Never modify a different project from this Android task.
- For each of the eleven libraries, evaluate licensing, supported architecture, binary cost, compatibility, benefit, regression risk and rollback separately. A download is not integration. Use isolated evaluations. Add a separate approved task for adoption only when justified. Keep existing engines.
- Reproduce a defect before changing its behavior. Make the smallest coherent change. Test the normal path, interruption or invalid input, and affected regressions. Preserve user edits. For runtime changes build a fresh Android APK, verify packaged identity and record size and SHA-256. Do not change version metadata for documentation-only work. No unsupported claims about FPS, visual quality or real-device behavior.

## Independent review after each item
Freeze the candidate before handing it off. Use a commit or a sorted relative-path digest manifest with explicit exclusions for generated outputs, credentials, caches and mutable review metadata. Record immutable document hashes separately for documentation tasks. Bind hardware results to the APK hash. Do not edit the candidate while waiting. Retain backups outside chat.

Return a concise report with ID and attempt, what changed, actual tests and failures, evidence locations, build identity if applicable, pending checks and a copy-ready Dot prompt of 100–160 words. Fill all placeholders with real values before delivery. Provide a safe source export or patch and applicable artifact when possible. Never export keys, personal saves or tokens.

### Dot prompt template
Independently verify Project Infinity Android [task, attempt] against [candidate revision and digest]. Read [handoff] and check [scope and acceptance criteria]. Verify identity before testing. For documentation use disposable copies, compare changes and rerun specified simulations. For hardware use the authorized Realme 12X 5G (RMX3998) via Raspberry Pi ADB. Match the installed package, revision and APK hash. Preserve saves, ask before installing, and inspect only game data. Run [specific procedures]. Record expected and actual behavior, reproduction steps and evidence. Separate physical observations from developer claims. Mark each check PASS, FAIL, BLOCKED or NOT TESTED. Return an overall verdict bound to this candidate, with PASS only when mandatory checks pass. Do not change source or advance the project.

## Optional owner controls
- Status — show current task, proof and blocker without edits.
- Pause — checkpoint the current work and stop.
- Add feature [description] — run intake only. Preserve prior acceptance and propose a small, dependency-aware sequence.
- Continue — use the state rules above. If all approved work is accepted, return the final evidence index and stop.

## Task catalog • 105 individual cards
Each entry supplies scope and an acceptance example. Read only the relevant card per run. References are local to this guide. The canonical ledger decides eligibility.

### 00 Setup

- **00-01** — Locate the canonical Android project, read its rules and identify the plan, progress ledger, QA checklist and handoff. Record missing inputs and confirm the package com.aistudio.projectinfinity.vqxkrm. Preserve any existing setup and show the exact resume point.

### 01 Inventory

- **01-01** — Inventory tracked source, assets, documentation and build configuration. Exclude secrets, caches and outputs. Reconcile counts against a sorted file manifest and report missing or duplicate paths.

- **01-02** — Trace each claimed Android feature to code, assets and tests. Distinguish a working path from a placeholder. Sample one vehicle and one conversation from input to output and flag unsupported claims.

### 02 Baseline

- **02-01** — Record the actual Android revision, version code, APK digest if available and pending hardware tests. Separate developer reports from Dot evidence. Flag mismatches and show that historical acceptance records remain intact.

### 03 Roadmap

- **03-01** — Reconcile existing IDs, dependencies, tests and approved scope in the canonical plan and ledger. Check for cycles, missing modules, orphan IDs and duplicate tasks. Verify that a blocked prerequisite stops progression and that optional intake requires an owner request.

### 04 Verification gate

- **04-01** — Use disposable copies to simulate matching PASS, mismatched digest, FAIL, BLOCKED, missing evidence, interruption and explicit owner Continue. Show expected and actual next tasks. Confirm the live ledger does not advance during simulations. Change no gameplay files.

### 05 Build and saves

- **05-01** — Build the current Android baseline with its existing configuration. Inspect the packaged manifest, version, permissions and APK SHA-256. Compare with the handoff and explain discrepancies. Keep signing material private.

- **05-02** — Use disposable copies of old and current saves. Test migration, backup recovery and interrupted writes. Verify position, vehicle, NPC memory and settings survive. Never overwrite the owner's save.

### 06 Voice regression

- **06-01** — Verify Phase 3.3.5-B microphone permission, availability of genuinely on-device recognition and text fallback. Test denial, unsupported language and airplane mode. Confirm no network fallback or capture outside an authorized conversation.

- **06-02** — Test interruption while an NPC speaks. Confirm speech stops, the player's first word is retained, the correct branch runs once and NPC audio never selects a reply. Test cancel, Back and backgrounding for stale callbacks.

### 07 Vehicle audio

- **07-01** — Reproduce missing or weak engine audio on one affected model. Trace ignition, RPM, gain and mixer output before changing code. Check idle, acceleration, shutdown and mute. Distinguish track creation from audible playback.

- **07-02** — Check motorized vehicles individually for engine and horn playback, then check the bicycle bell separately. Verify seat changes release old loops and traffic does not drown out the player.

### 08 Vehicle interaction

- **08-01** — Reproduce walking through a parked sedan and SUV from each side. Check rotated colliders and camera occlusion. Verify a player remains on foot outside solid geometry until explicitly choosing Enter.

- **08-02** — Verify one Enter or Exit tap causes exactly one transition. Test occupied seats, adjacent doors, blocked exits and speed restrictions. Confirm the player regains movement at a safe position.

### 09 Motorcycle

- **09-01** — Measure the Strada Volt 900 from rest using separate 0.50 and 0.95 second inputs. Record condition, slope and speed. Compare against accepted R2 tuning at 30, 45 and 60 FPS before adjusting throttle.

- **09-02** — Check motorcycle steering, lean, braking, recovery and unintended reverse on a repeatable route. Verify release of input restores stable steering and does not change bicycle or car handling.

### 10 Collisions

- **10-01** — Recheck R3 and R4 with low-speed side contact, a parked vehicle and a pedestrian in an isolated test. Verify separation, bounded reactions and no repeated damage from one impact.

- **10-02** — Recheck the Sunset bin, bridge ramps and roadside recovery. Verify clean spawn clearance, grounded tires and correct sliding along walls. Test disabled ignition messaging and recovery without resetting saves.

### 11 Player controls

- **11-01** — Check multi-touch movement, jump and camera drag together. Release fingers in different orders and interrupt with Pause. Fix only reproduced stuck input and verify controls return to neutral.

- **11-02** — Check camera collision in tight alleys and near parked vehicles. Compare shoulder offsets and return to normal distance without clipping or abrupt jumps.

- **11-03** — Verify jump, crouch and landing on curb edges and slopes. Test low overhead clearance and prevent standing through geometry.

### 12 World streaming

- **12-01** — Traverse all 36 existing sectors using a reproducible route. Validate all eight districts and landmark coordinates against loaded geometry. Log gaps, duplicate objects and boundary seams.

- **12-02** — Test rapid sector crossings and reverse direction on the highway. Keep ground and collision data available until replacement sectors are ready. Verify unloaded resources return to a stable budget.

### 13 Rendering

- **13-01** — Validate shader links and precision on supported OpenGL ES contexts. Test water, skinning and shadows with a fallback path. Separate static checks from actual GPU results.

- **13-02** — Compare one street across graphics presets. Isolate one material or LOD defect, preserve texture licenses and verify geometry, normals and transitions at fixed camera positions.

- **13-03** — Check all vehicle body transforms during straight travel and cornering. Log steering sign, yaw and LOD transitions for any shaking. Preserve R8 physics and check for visual oscillation independently.

### 14 Environment

- **14-01** — Implement or verify an offline world clock. Test pause, save, midnight rollover and reload with deterministic time. Expose stable time events for NPC schedules.

- **14-02** — Connect the clock to daylight, streetlights and vehicle lights. Compare dawn, noon and dusk at one location. Avoid abrupt illumination changes and preserve low presets.

- **14-03** — Add one approved weather transition using a deterministic seed. Verify visible rain, return to clear weather, preserved visibility and no effects indoors.

- **14-04** — Connect district ambient audio to time and weather. Cross one boundary repeatedly and verify smooth fades, no duplicate loops and working mute.

### 15 NPC life

- **15-01** — Phase 3.3.5-C. Synchronize one speaking NPC’s mouth to actual offline speech timing. Use available timing data or a clearly documented approximation. Verify silence, interruption, fallback speech and instant reset when dialogue ends.

- **15-02** — Phase 3.3.5-C. Blend speech animation with blinking, gaze and existing emotions. Check both character rigs during a smile, interruption and seated dialogue. Verify facial motion returns to idle without distortion.

- **15-03** — Phase 3.3.6. Let one NPC respond to location, time and a recent witnessed event. Test two contexts with the same question. Keep answers grounded in known game state and preserve text fallback.

- **15-04** — Verify returning residents remember greetings, incidents and apologies after restart. Check bounded ambient memory and prevent identity leakage between pooled NPC slots.

- **15-05** — Add one NPC group with witnessed-event sharing. Verify delivery once, expiry and no knowledge in disconnected groups. Preserve individual personality and privacy of unrelated events.

- **15-06** — Implement district reputation from approved witnessed events. Test duplicate suppression, bounded values, local effects and save restoration.

- **15-07** — Phase 3.4. Give one persistent resident a home, work and leisure schedule. Test arrival, conversation interruption, missed appointments and reload without duplicate actors.

- **15-08** — Extend a validated schedule to one district. Verify destination capacity, bench reservations, commute continuity and fallback for unreachable destinations before wider rollout.

### 16 Traffic

- **16-01** — Verify lane following, signals and crosswalk coordination at a controlled intersection. Test opposing directions, blocked exits and a crossing pedestrian. Record stalled queues and recover without teleporting cars.

- **16-02** — Verify overtaking and highway merges with adjacent occupied lanes. Check indicators, clearance and smooth return to lane at several frame rates.

- **16-03** — Connect one commute to a parking reservation and driver exit. Verify one driver, one vehicle and one released parking space across sector changes.

- **16-04** — Add time-based traffic density in one district. Compare peak and quiet periods using the same seed. Keep nearby cars visible and respect the mobile performance budget.

- **16-05** — Prototype one approved bus route with named stops and boarding. Verify stop order, safe disembarkation and route continuity when sectors unload.

### 17 Vehicles

- **17-01** — Review all eight vehicle types against existing specifications. Select one failing handling case, capture before and after measurements and leave unrelated models unchanged.

- **17-02** — Verify Garage customization, repair and restore for one car. Test cancel, apply, reload and insufficient funds when economy is enabled.

- **17-03** — Add one approved boat with buoyancy, steering and safe dock entry. Verify shoreline limits, exit safety and persistence. Keep aircraft out of this task.

- **17-04** — Add one approved aircraft with takeoff, flight and landing controls. Verify safe spawn, camera behavior and terrain streaming at altitude. Preserve existing ground controls.

### 18 Interiors

- **18-01** — Implement one accessible shop entrance. When a vehicle is nearby, route one interaction to the focused door. Verify one transition per tap and correct exterior return.

- **18-02** — Implement one usable indoor shop counter with clear focus, cancel and return to walking. Verify wall collisions and the camera in tight spaces.

- **18-03** — Extend the approved interior pattern to one additional location per candidate. Verify stable IDs, exits and reload from inside. Record remaining locations separately.

### 19 Navigation

- **19-01** — Verify waypoint placement by tapping known landmarks at three zoom levels. Check pan, distance, heading and removal against actual world coordinates.

- **19-02** — Test GPS rerouting after a missed turn and an unreachable destination. Use actual road connectivity and display a clear fallback without inventing roads.

- **19-03** — Add discovery state for one district. Confirm a landmark unlocks once on arrival, survives reload and matches the minimap.

### 20 Missions

- **20-01** — Add an original opening story mission using an existing resident and landmark. Define start, objective, completion and cancellation. Verify free roam remains accessible and choices change the next dialogue.

- **20-02** — Add one checkpoint and retry path to the approved mission. Verify restart and app relaunch preserve progress and cannot duplicate the reward.

- **20-03** — Add one original in-engine conversation scene. Test skip, replay, subtitles and restoration of camera and controls. Preserve the mission state when interrupted.

- **20-04** — Extend the story by one approved episode per candidate. Verify branching consequences, prerequisites and completion. Keep a chapter ledger and list unresolved branches.

### 21 Economy

- **21-01** — Implement an offline item inventory with stable IDs, stack limits and capacity. Check full inventory, removal, invalid quantities and backward-compatible saves.

- **21-02** — Add one fictional-currency shop transaction. Make debit and item delivery atomic. Test double taps, insufficient balance and interruption with no duplicated purchases.

- **21-03** — Add one property purchase using earned game currency. Test ownership, access, reload and rejection of repeat payment.

- **21-04** — Add one approved business with an expense and income cycle. Test time advancement and reload so one cycle can settle only once.

### 22 Activities

- **22-01** — Add one delivery job with a pickup, destination and completion reward. Verify cancellation, late arrival and exactly one payout.

- **22-02** — Add one optional checkpoint race on approved roads. Verify ordered checkpoints, restart, finish time and return to free roam.

- **22-03** — Implement swimming in one approved safe water zone. Verify shoreline transitions, breath recovery and a safe return to land. Preserve vehicle water limits.

- **22-04** — Add one approved climbing interaction. Check reachable ledges, blocked landing, cancel and stable recovery to foot controls.

### 23 Reactive world

- **23-01** — Verify health changes and non-graphic recovery. Check one impact, invulnerability cooldown, depleted health and safe respawn without inventory loss.

- **23-02** — Build one original non-graphic combat encounter using game-only controls. Test targeting, cooldowns, disengagement and return to free roam without harming bystanders.

- **23-03** — Implement a fictional wanted-state meter for witnessed game events. Verify escalation once per event, decay and clearing without duplicate penalties.

- **23-04** — Connect one police patrol to an active game alert. Verify pursuit, loss of contact and stand-down without persistent blocked roads.

- **23-05** — Dispatch one ambulance to a simulated incident. Verify safe arrival, assistance and cleanup. Prevent duplicate dispatch after reload.

- **23-06** — Add one fire-service response to a scripted environmental event. Verify arrival, hazard removal and safe cleanup without duplicate units.

### 24 HUD

- **24-01** — Retest the City Hall GPS banner at 2400 by 1080 on Realme 12X 5G. Check distance, speedometer, minimap and controls across all driving cameras. Verify simultaneous steering and throttle.

- **24-02** — Verify only the compact message icon appears near an eligible NPC. Show identity inside dialogue. Check touch targets, close, walk away and competing vehicle prompts.

- **24-03** — Add readable subtitle sizing and contrast controls. Check large text, narrow screens, safe insets and persistent settings.

### 25 Audio privacy

- **25-01** — Verify microphone release on cancel, pause, background, lock and permission withdrawal. Confirm no raw audio retention or network fallback and no stale recognition results.

- **25-02** — Test audio focus loss and restoration during NPC speech and driving. Verify one active mixer, no duplicate sounds and working mute after resume.

- **25-03** — Compare asphalt, grass and sand footsteps at walking and sprint speeds. Confirm foot-contact timing and variation by listening on the Realme. Record subjective results separately.

### 26 Performance

- **26-01** — Measure a repeatable ten-minute Medium route with traffic and NPCs. Record frame-time P95, spikes, PSS, thermal status and crashes on Realme 12X 5G. Identify one bottleneck without guessing.

- **26-02** — Address only the measured bottleneck. Repeat the same route, cap and settings. Record before and after results and visual tradeoffs. Revert a regression.

- **26-03** — Exercise background and resume cycles on an isolated profile. Verify audio, input and GPU resource restoration. Inspect app-only crash logs and document unresolved failures.

### 27 Resilience

- **27-01** — Test recovery using disposable malformed saves and interrupted writes. Preserve valid backups, show a useful error and verify original files remain recoverable.

- **27-02** — Reconcile pending hardware IDs against actual procedures and exact build evidence. Distinguish partial checks, blocked UI suites and owner-only listening checks. Report missing procedures without inventing results.

- **27-03** — Rehearse rollback on isolated data. Confirm version compatibility, saved progress and a clean return to the accepted candidate. Never downgrade the owner's phone.

### 28 Integrations

- **28-01** — Evaluate MeshOptimizer on one additional static asset. Compare cache simulation, geometry and visual parity. Keep original assets and distinguish simulated savings from device FPS.

- **28-02** — Evaluate Material Maker as an offline asset tool on one road material. Check export rights, maps, Android memory cost and desktop import.

- **28-03** — Compare one shared Godot desktop specification with the Android implementation. Verify units and coordinates using a common fixture. Keep engine projects separate.

- **28-04** — Evaluate Jolt Physics in an isolated vehicle test. Compare stability, ARM64 support, package cost and rollback against the existing solver.

- **28-05** — Evaluate Recast Navigation on one district. Compare path success, memory and rebuild cost against current navigation.

- **28-06** — Evaluate FastNoise2 on one terrain sample. Check deterministic borders and cross-platform numeric tolerances.

- **28-07** — Evaluate Terrain3D for Godot terrain exchange. Test a small heightmap interchange fixture and document Android limitations.

- **28-08** — Evaluate Effekseer on one original dust effect. Check license, rendering cost and a low-end fallback.

- **28-09** — Evaluate Ozz-Animation on one original locomotion clip. Compare bone transforms, memory and playback with the current animation runtime.

- **28-10** — Evaluate The-Forge against current rendering needs. Document backend compatibility and measured benefits if available. Preserve working engines.

- **28-11** — Identify the exact UnityVoxelTools upstream before evaluation. If ambiguous, document the missing source. Compare one portable terrain alternative without importing a second engine.

### 29 Future intake

- **29-01** — On explicit owner request only, record one new feature with platform, dependencies, risks, acceptance test and estimate. Preserve the current queue and acceptance history. Propose placement without starting implementation.

### 30 Release

- **30-01** — Reconcile all required items, evidence, deferred scope and owner approvals. Check asset licenses, privacy declarations and signing readiness without exposing keys. Produce a release blocker list.

- **30-02** — Build an approved release candidate locally. Record version, digest, packaged permissions and size. Verify clean install and upgrade on authorized isolated devices. Keep signing credentials private.

- **30-03** — Repeat critical offline, save, driving, NPC and stability checks on the exact candidate. Record every open issue. Recommend HOLD or READY with evidence. Do not publish or charge anything.

### Online Optional

- **Online-01** — Define a versioned manifest for larger online regions, hashes and offline fallback. Test invalid versions and missing content while preserving the compact offline city.

- **Online-02** — Validate one optional region from local fixtures. Test corrupted chunks, interrupted transfers, resume and storage limits. Keep the last valid cache intact.

- **Online-03** — After explicit network approval, download one region from the authorized test service. Verify TLS, integrity, cancellation and offline relaunch. Leave other traffic disabled.

- **Online-04** — Compare the existing Android and server protocol versions with shared message fixtures. Reject unsupported versions and preserve offline startup. Use no real credentials.

- **Online-05** — Connect one Android test client to an approved private room. Verify invitation rejection, successful join and clean leave. Use disposable accounts and a local test server.

- **Online-06** — Verify Android and a compatible Godot test client share movement in one room. Test reconnection, stale updates and isolation from a second room. Report client and server versions separately.

- **Online-07** — Add one cooperative mission objective. Test simultaneous completion, disconnect and reconnect with exactly one reward per eligible player. Keep solo progress independent.

## End of master prompt
On upload, run only the first-upload reconciliation. On Continue, follow the current state and execute at most one eligible task. End every candidate with its independent Dot handoff.

