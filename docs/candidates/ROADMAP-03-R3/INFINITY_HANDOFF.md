# Project Infinity — Separate Candidate Handoff (`ROADMAP-03-R3`)

> **Status:** `CANDIDATE_READY` — **STOPPED FOR INDEPENDENT DOT VERIFICATION (`ROADMAP-03-R3`)**  
> **Task ID:** `ROADMAP-03-R3` (Prompt Pack Part 03 — `03-PERSISTENT-ROADMAP.md`, Separate Docs-Only Candidate Revision 3)  
> **Frozen Prior Candidate (`ROADMAP-03-R2`):** Kept **100% frozen and byte-for-byte untouched** at project root (`INFINITY_MASTER_PLAN.md` `64e1e8a0...`, `INFINITY_PROGRESS.json` `8c034ed9...`, `INFINITY_HANDOFF.md` `f2f93120...`, `docs/prompt-pack/PACK_REGISTRY.md` `68ba5ed6...`).  
> **Prior Accepted Gates:**
> - `SETUP-00`: `OWNER_ACCEPTED` (doc setup only)
> - `AUDIT-01-R2`: `DOT_PASS` (verbatim Dot report pasted) + `OWNER_ACCEPTED` (`continue`)
> - `BASELINE-02-R2`: `OWNER_ACCEPTED` (owner-relayed `"pass and continue"` in chat; verbatim Dot report text not pasted; `INFINITY_BASELINE.md` `c4fd7873...` untouched)
> **Task Type:** Separate documentation-only persistent roadmap & progress ledger candidate (zero runtime, Gradle, signing, asset, or save edits; no new APK required or bound)  
> **Build Revision on Disk:** `BUILD_REVISION = "PHASE-3.3.6"`, `versionName = "3.3.6"`, `versionCode = 26`, `applicationId = "com.aistudio.projectinfinity.vqxkrm"`, `namespace = "com.example"`  
> **VCS Status:** No `.git` directory present in container (`NO_GIT_REPO`). Immutable SHA-256 digests below establish exact candidate identity.

---

## 1. Exact Candidate Identity & SHA-256 Digests (`ROADMAP-03-R3`)

| Artifact / Scope | Exact SHA-256 | Notes |
|---|---|---|
| `docs/candidates/ROADMAP-03-R3/INFINITY_MASTER_PLAN.md` | `8c4ba3f783781f28330f13ef509ecb4e81a81114c521febebee9e52bb63ba32c` | **Separate docs-only R3 master plan (`ROADMAP-03-R3`)** |
| `docs/candidates/ROADMAP-03-R3/INFINITY_PROGRESS.json` | `178005893b20caabd93520bf50e24ef33a3cc1d87158799d4cf124ec4a56d8b4` | **Separate docs-only R3 ledger (`HIST-001`..`HIST-008` preserved verbatim)** |
| Frozen `INFINITY_MASTER_PLAN.md` (`ROADMAP-03-R2`) | `64e1e8a085b0d58d1b57036b764d2f053cb6e96462456412ed6e8cef914d836a` | **FROZEN — byte-for-byte untouched** |
| Frozen `INFINITY_PROGRESS.json` (`ROADMAP-03-R2`) | `8c034ed9e5eecf76e10f2e8dfd886d54d9c7284b4ddad86f2ed520df590dd057` | **FROZEN — byte-for-byte untouched** |
| Frozen `INFINITY_HANDOFF.md` (`ROADMAP-03-R2`) | `f2f931206044338ecd1ff8f47717e31cfb449098a5266caa6156030eaa1488c9` | **FROZEN — byte-for-byte untouched** |
| Frozen `docs/prompt-pack/PACK_REGISTRY.md` (`ROADMAP-03-R2`) | `68ba5ed6116dc2cf30d2565cab3e5266cea55747a5e55f0286396a55987ee961` | **FROZEN — byte-for-byte untouched** |
| Preserved `INFINITY_ANDROID_MASTER.md` | `87df676d687be7d1e2f05058a6e04f7c0a9be1fe563b64ecac93c2e01f7829b7` | Permanent master reference (untouched) |
| Preserved `INFINITY_BASELINE.md` (`BASELINE-02-R2`) | `c4fd78734ace8ebbb8da7dd0e320a35743e3b81bfff8c0d42c26bde42678530a` | Untouched |
| Preserved `INFINITY_FILE_INVENTORY.md` (`AUDIT-01-R2`) | `982ff4860e47300ff5c7b7ab82d4583a0e752963813350d5ce784983855a224e` | Untouched |
| Preserved `INFINITY_CAPABILITIES.md` (`AUDIT-01-R2`) | `cf1e71b18315f10416794d7857b2581dad4706ce353223aaf477cf3951c10963` | Untouched |
| Unchanged Runtime Source + Build Tree Digest (243 files, **locale-pinned `LC_ALL=C`**) | `02077358c528df3612c72e91ca32347b97d9307110f55c59d25c999edeffd1fb` | Command: `find app/src app/build.gradle.kts build.gradle.kts settings.gradle.kts gradle/libs.versions.toml -type f \| LC_ALL=C sort \| xargs sha256sum \| sha256sum` |
| Debug APK (`app-debug.apk`) | **Not required / not bound for doc-only `ROADMAP-03-R3`** | Dot's hardware observation (`DEFECT-DEV-05`) references already-installed build `3.3.6` (code `26`, `20c694ae...`); zero runtime edits were made here. |

---

## 2. Exact Changes in Separate `ROADMAP-03-R3` Candidate (Zero Runtime / Build / Asset / R2 Edits)

1. **Frozen `ROADMAP-03-R2` Preserved Untouched & Verbatim History Kept:**
   - All four frozen `ROADMAP-03-R2` files at root remain byte-for-byte unchanged.
   - `docs/candidates/ROADMAP-03-R3/INFINITY_PROGRESS.json` preserves `HIST-001` through `HIST-008` **100% verbatim** and appends `HIST-009` (Dot's Realme 12X 5G hardware observation & retest) and `HIST-010` (`ROADMAP-03-R3` `CANDIDATE_READY`).
2. **Recorded Observed Realme 12X 5G Bug & Workaround in Backlog (`DEFECT-DEV-05` — No Runtime Fix):**
   - Recorded under `INFINITY_MASTER_PLAN.md` §2.1, `INFINITY_PROGRESS.json` `governance.honesty_disclosures.observed_device_backlog_findings`, and mapped into `BUILD-05A`, `BUILD-05B`, and `RESILIENCE-27A`.
   - **Bug:** Foreground force-stop of installed build `3.3.6` (code `26`, APK SHA-256 `20c694aef1589f4ed5965622db98157cde747fdd98ab9069defe3a20736203e3`) on Realme 12X 5G (`RMX3998`) previously reset `Medium / 45 FPS` graphics settings to `Low / 30 FPS` on cold launch.
   - **Workaround:** Going to Android Home first preserved `Medium / 45 FPS` on both subsequent cold launches, and `Continue` loaded the same save.
   - **Cause Honesty:** Explicitly documented as **supporting the suspected crash-loop safe-mode explanation (`CrashDiagnosticsManager.kt` / `GameManager.kt`) without proving it**.
3. **Explicit Success Rule Added for the On-Demand Selector (`INFINITY_MASTER_PLAN.md` §5.1, `INFINITY_PROGRESS.json` `governance.deterministic_next_task_rule`):**
   - When Step 1 passes (zero blocking tasks), an on-demand task (`selection_mode == "ON_DEMAND_REQUIRES_OWNER_REQUEST"`, `status == "NOT_STARTED"`) with `explicit_owner_request_present == true` checks: (a) all `dependencies` in `["OWNER_ACCEPTED", "NOT_APPLICABLE"]` (else `HALT_UNMET_DEPENDENCIES`), (b) `required_pack_module` exists on disk under `docs/prompt-pack/` (else `HALT_MISSING_MODULE`), and **(c) Explicit Success Rule: when all checks pass, immediately returns `outcome = "SELECT_NEXT"` and `selected_next = task.stable_id` without falling through to Step 3**.
4. **Expanded Roadmap Simulations (`REG-SIM-01`..`REG-SIM-08` — AI Studio-Reported `8/8` PASS, Not Independently Verified by Dot):**
   - Preserved `REG-SIM-01`..`REG-SIM-06` and added **`REG-SIM-07`** (explicit on-demand success -> `SELECT_NEXT`, `selected_next = "INTAKE-29"`) and **`REG-SIM-08`** (requested on-demand unmet dependency `GATE-04` -> `HALT_UNMET_DEPENDENCIES`, `selected_next = null`).
   - Verified JSON reload parity, `HIST-001`..`HIST-008` verbatim match against frozen R2, `50/50` unique task IDs in exact 1:1 plan/ledger order, 0 orphans, acyclic DAG, live state `HALT_BLOCKING_STATUS (["ROADMAP-03"])`, **`GATE-04` strictly on HOLD (`NOT_STARTED`)**, and `8/8` simulated selector regressions PASS.

---

## 3. Copy-Ready Independent Dot QA Verification Prompt (`ROADMAP-03-R3`)

> Independently verify Project Infinity Android ROADMAP-03, attempt R3 (separate docs-only candidate under `docs/candidates/ROADMAP-03-R3/`) against `PHASE-3.3.6` (`versionCode 26`, `com.aistudio.projectinfinity.vqxkrm`) and unchanged 243-file `LC_ALL=C` source digest `02077358c528df3612c72e91ca32347b97d9307110f55c59d25c999edeffd1fb`. Read `docs/candidates/ROADMAP-03-R3/INFINITY_HANDOFF.md` and verify exact hashes for `docs/candidates/ROADMAP-03-R3/INFINITY_MASTER_PLAN.md` (`8c4ba3f783781f28330f13ef509ecb4e81a81114c521febebee9e52bb63ba32c`) and `docs/candidates/ROADMAP-03-R3/INFINITY_PROGRESS.json` (`178005893b20caabd93520bf50e24ef33a3cc1d87158799d4cf124ec4a56d8b4`). Confirm frozen `ROADMAP-03-R2` root files (`64e1e8a0...`, `8c034ed9...`, `f2f93120...`, `68ba5ed6...`), prior accepted docs, and all source/build/asset files remain byte-for-byte untouched. Using disposable copies, verify `HIST-001`..`HIST-008` match R2 verbatim, backlog finding `DEFECT-DEV-05` records the foreground force-stop bug, Android Home-first workaround, and unproven safe-mode hypothesis accurately, `GATE-04` stays on HOLD, and rerun in-memory simulations `REG-SIM-01`..`REG-SIM-08` (including `REG-SIM-07` on-demand success selecting `INTAKE-29` and `REG-SIM-08` unmet-dependency halt). No APK or Realme 12X 5G (RMX3998) hardware test applies. Separate observations from developer claims, mark each check `PASS`, `FAIL`, `BLOCKED`, or `NOT TESTED`, return an overall verdict bound to `ROADMAP-03-R3`, and do not edit files.
