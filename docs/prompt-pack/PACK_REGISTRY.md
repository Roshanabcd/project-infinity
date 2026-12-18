# Project Infinity — Prompt Pack Registry (`docs/prompt-pack/PACK_REGISTRY.md`)

> **Registered On:** 2026-12-18 (Part 00 documentation setup only — zero runtime code edited)  
> **Project Baseline Observed on Disk:** `BUILD_REVISION = "PHASE-3.3.6"`, `versionName = "3.3.6"`, `versionCode = 26`, `applicationId = "com.aistudio.projectinfinity.vqxkrm"`  
> **Debug APK Observed on Disk:** `app/build/outputs/apk/debug/app-debug.apk` (`21,009,277 bytes`, SHA-256 `bb335de7aa4f8b6689cafbea6c1a46f154a212c0ab6957e72bbefd9e228ee595`)  
> **Existing Canonical Project Docs Preserved:** `GAME.md`, `PLAN.md`, `PROGRESS.md`, `TESTING.md`, `PENDING_DEVICE_TESTS.md`, `REPOSITORY_INTEGRATION_TRACKER.md`, `ASSETS.md`, plus 13 portable specs under `app/src/main/assets/specs/`.

## Installed Pack Files (8)
| File | Status | Notes |
|---|---|---|
| `docs/prompt-pack/README.md` | `INSTALLED` | Pack overview & module index (00–30) |
| `docs/prompt-pack/CONTROL-COMMANDS.md` | `INSTALLED` | Copy/paste governance commands |
| `docs/prompt-pack/DOT-INDEPENDENT-QA.md` | `INSTALLED` | Reusable independent Dot QA protocol |
| `docs/prompt-pack/00-START-HERE.md` | `INSTALLED (EXECUTED — DOC SETUP ONLY)` | Master installation instructions |
| `docs/prompt-pack/01-FILE-AND-CAPABILITY-AUDIT.md` | `OWNER_ACCEPTED (AUDIT-01-R2)` | Independent Dot verdict **`PASS — AUDIT-01-R2`** (doc-only) + explicit owner `Continue` recorded. Verified artifacts preserved untouched: `INFINITY_FILE_INVENTORY.md` (`982ff486...`), `INFINITY_CAPABILITIES.md` (`cf1e71b1...`), 243-file `LC_ALL=C` digest (`02077358...`). |
| `docs/prompt-pack/02-BASELINE-STATE.md` | `CANDIDATE_READY (BASELINE-02-R2 — AWAITING DOT RE-VERIFICATION)` | Prior Rev 1 (`8e400ced...`) received `DOT_FAIL` (2 doc-only fixes requested). Repaired `INFINITY_BASELINE.md` (`c4fd7873...`) for `BASELINE-02-R2`: (1) corrected speech fallback wording (on-device when available, otherwise offline-preferred with external `RecognitionService` network behavior unverified and not governed by app manifest); (2) labeled all automated container outcomes (`206/206` JVM tests across 27 suites, 4 Python asset validators, `13/13` JSON specs) as AI Studio-reported (not independently verified by Dot). Zero runtime/build/asset changes (`LC_ALL=C` digest `02077358...`); `PHASE-3.3.6` (`versionCode 26`), 5 persistence schemas, 4 reported defects, and `125/125` pending Realme checkpoints preserved. |
| `docs/prompt-pack/03-PERSISTENT-ROADMAP.md` | `INSTALLED (ON HOLD — BLOCKED ON BASELINE-02-R2 DOT PASS + CONTINUE)` | Strictly on hold until `BASELINE-02-R2` receives independent Dot `PASS` and explicit owner `Continue`. |
| `docs/prompt-pack/04-DOT-GATE-AND-RECOVERY.md` | `INSTALLED (PENDING EXECUTION)` | QA gate & recovery rules after Part 03 |

## Missing Pack Files Not Yet Uploaded (26)
- `05-BUILD-AND-SAVE-BASELINE.md` through `28-REPOSITORY-INTEGRATIONS-AND-PORTABILITY.md`
- `29-FUTURE-FEATURE-INTAKE.md` *(Required before executing a Part 29 feature-intake proposal)*
- `30-RELEASE-CANDIDATE.md`

## Next Required Action
1. **Export the refreshed `BASELINE-02-R2` ZIP snapshot to Dot** (without signing keys/credentials/build caches) and send the re-verification prompt in `INFINITY_HANDOFF.md`.
2. **Paste Dot's independent report here** and send `Continue` once Dot returns `PASS` on `BASELINE-02-R2` to record owner acceptance and unlock **Part 03 (`03-PERSISTENT-ROADMAP.md`) only**.
3. **To add a new feature via Part 29 later:** Upload `29-FUTURE-FEATURE-INTAKE.md` (and any remaining modules if desired) with a concrete feature description.
