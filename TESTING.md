# Project Infinity: Open World — Acceptance Test Plan & Results (`TESTING.md`)

**Status Legend:**
- `PASS` — Verified successfully via automated test execution or build inspection in container.
- `FAIL` — Tested and unsuccessful.
- `BLOCKED` — Cannot be tested due to a documented container environment limitation.
- `OWNER VERIFICATION REQUIRED` — Requires physical Android phone (**Motorola Edge 60 Fusion**) testing by the Project Owner (see full checklist in `PENDING_DEVICE_TESTS.md`).

---

## Historical Acceptance Record

- **Phase 1:** **PASSED** automated tests and **APPROVED** by Project Owner on physical hardware (~27 FPS Medium).
- **Initial Phase 2.1 (`v1.0` / `versionCode 1`):** **FAILED** physical-device visual acceptance on Motorola Edge 60 Fusion.
- **Phase 2.1-R1 (`PHASE-2.1-R1`, `v2.1-R1` / `versionCode 2`):** **PASSED** automated tests + GLB validator and **APPROVED** by Project Owner on physical hardware.
- **Phase 2.2 (`PHASE-2.2`, `v2.2` / `versionCode 3`) + Shader Precision Repair:** **PASSED** 35/35 automated JVM tests including GLSL ES 3.00 uniform precision guard.
- **Phase 2.3 (`PHASE-2.3`, `v2.3` / `versionCode 4`):** **PROVISIONALLY IMPLEMENTED** — **46/46** automated JVM tests PASS + **8/8** Vehicle GLB validator PASS. Physical-device tests (`P23-01`–`P23-10`) remain **`OWNER VERIFICATION REQUIRED`**.
- **Phase 2.4 (`PHASE-2.4`, `v2.4` / `versionCode 5`):** **PROVISIONALLY IMPLEMENTED** — **55/55** automated JVM tests PASS + **2/2** Character GLB + **8/8** Vehicle GLB PASS. Physical-device tests (`P24-01`–`P24-10`) remain **`OWNER VERIFICATION REQUIRED`**.
- **Phase 3.1 (`PHASE-3.1`, `v3.1` / `versionCode 6`):** **PROVISIONALLY IMPLEMENTED** — **62/62** automated JVM tests PASS + **2/2** Character GLB + **8/8** Vehicle GLB PASS. Physical-device tests (`P31-01`–`P31-10`) remain **`OWNER VERIFICATION REQUIRED`**.
- **Phase 3.2 (`PHASE-3.2`, `v3.2` / `versionCode 7`):** **PROVISIONALLY IMPLEMENTED** — **72/72** automated JVM tests PASS + **2/2** Character GLB + **8/8** Vehicle GLB PASS. Physical-device tests (`P32-01`–`P32-10`) remain **`OWNER VERIFICATION REQUIRED`**.
- **Phase 3.3.1 (`PHASE-3.3.1`, `v3.3.1` / `versionCode 8`):** **PROVISIONALLY IMPLEMENTED** — **77/77** pure-JVM tests PASS + **2/2** Character GLB + **8/8** Vehicle GLB PASS. Physical-device tests (`P331-01`–`P331-05`) remain **`OWNER VERIFICATION REQUIRED`**.
- **Phase 3.3.2 (`PHASE-3.3.2`, `v3.3.2` / `versionCode 9`):** **PROVISIONALLY IMPLEMENTED** — **81/81** pure-JVM tests PASS + **2/2** Character GLB + **8/8** Vehicle GLB PASS. Physical-device tests (`P332-01`–`P332-05`) remain **`OWNER VERIFICATION REQUIRED`**.
- **Phase 3.3.3 (`PHASE-3.3.3`, `v3.3.3` / `versionCode 10`):** **PROVISIONALLY IMPLEMENTED** — **88/88** pure-JVM tests PASS + **2/2** Character GLB + **8/8** Vehicle GLB PASS. Physical-device tests (`P333-01`–`P333-05`) remain **`OWNER VERIFICATION REQUIRED`**.
- **Phase 3.3.4 (`PHASE-3.3.4`, `v3.3.4` / `versionCode 11`):** **PROVISIONALLY IMPLEMENTED** — **96/96** pure-JVM tests PASS + **2/2** Character GLB + **8/8** Vehicle GLB PASS. Physical-device tests (`P334-01`–`P334-05`) remain **`OWNER VERIFICATION REQUIRED`**.
- **Phase 3.3.4-O1 (`PHASE-3.3.4-O1`, `v3.3.4-O1` / `versionCode 12`):** Current build below — **102/102** pure-JVM tests PASS + **2/2** Character GLB + **8/8** Vehicle GLB + **1/1** Environment GLB PASS. Physical-device tests (`P334O1-01`–`P334O1-03`) remain **`OWNER VERIFICATION REQUIRED`**.

---

## Phase 3.3.4-O1 Build & Automated Test Execution Summary

| Suite / Artifact | Result | Exact Measured Evidence |
|---|---|---|
| Native Android Build (`compile_applet` & `./gradlew :app:assembleDebug`) | **PASS** | `app/build/outputs/apk/debug/app-debug.apk` · `versionCode = 12` · `versionName = "3.3.4-O1"` · `BUILD_REVISION = "PHASE-3.3.4-O1"` · `applicationId = "com.aistudio.projectinfinity.vqxkrm"` · Size: **`20,284,912 bytes`** (`19.35 MiB`) · SHA-256: **`de03d3e3224d1f2211935e92aec78183debedcb4ffdfe6cd5848d2c260a6c3fc`** |
| Independent 3D Character GLB Validator (`python3 tools/validate_glbs.py`) | **PASS (2/2)** | `character_male.glb` (`536,232 B`, 3,604 tris, 43 clips, `bindErr=0.000000m`) & `character_female.glb` (`535,444 B`, 3,604 tris, 43 clips, `bindErr=0.000000m`) — completely untouched & verified. |
| Independent 3D Vehicle GLB Validator (`python3 tools/validate_vehicle_glbs.py`) | **PASS (8/8)** | All 8 vehicle GLBs validated — unchanged & verified. |
| Independent Static Environment GLB Validator (`python3 tools/validate_environment_glbs.py`) | **PASS (1/1)** | `env_infinity_fountain.glb` (`210,332 B`, 3,518 verts, 5,900 tris, 4 slots, 3 materials, 3 PNGs, 0 extensions, `R=4.15m Y=[0.00, 3.33]m`, FIFO-16 `ACMR=0.6749`, `ATVR=1.1319`). |
| MeshOptimizer Offline Comparison (`python3 tools/optimize_environment_glb.py`) | **PASS** | `gltfpack 1.3 -noq -km -kn -ke -kv` on `env_infinity_fountain.glb`: FIFO-16 ACMR `1.0549 -> 0.6749`, ATVR `1.7692 -> 1.1319`, vertex transforms `6,224 -> 3,982` (`-36.02%`); FIFO-32 ACMR `0.9337 -> 0.6634`, ATVR `1.5659 -> 1.1126`, vertex transforms `5,509 -> 3,914` (`-28.95%`); vertex fetch overfetch `1.0009 -> 1.0009` (`183,104 B`, 52B stride); GLB bytes `210,660 -> 210,332` (`-328 B`); exact geometry/winding/material/PNG SHA-256 parity. |
| Phase 1–3.3.4 Regression JVM Suites (`Phase1`–`Phase334`) | **PASS (96/96)** | Phase 1 (13/13), Phase 2.1-R1 (12/12), Phase 2.2 (10/10), Phase 2.3 (11/11), Phase 2.4 (9/9), Phase 3.1 (7/7), Phase 3.2 (10/10), Phase 3.3.1 (5/5), Phase 3.3.2 (4/4), Phase 3.3.3 (7/7), Phase 3.3.4 (8/8) — zero regressions. |
| Phase 3.3.4-O1 MeshOptimizer Regression Suite (`Phase334O1MeshOptimizerTest`) | **PASS (6/6)** | Verifies: (1) bundled `env_infinity_fountain.glb` loads via existing `GltfLoader` with zero glTF extensions, (2) exact 1:1 vertex/triangle counts, oriented triangle geometry, AABB bounds, PBR materials & byte-for-byte PNG parity vs unoptimized source, (3) independent Kotlin `meshopt_analyzeVertexCache` verification of FIFO-16 (`>=30%` transform reduction) & FIFO-32 (`>=25%` reduction) gains across every primitive, (4) skeletal character GLBs (`character_male.glb`, `character_female.glb`) 100% untouched, (5) Infinity Park `fountain_rim` / `fountain_spire` solid colliders & `GameManager.environmentPropAssetManager` wiring intact, (6) zero-`INTERNET` offline compliance & report SHA-256 parity. |
| Robolectric Compose UI Suites (`GameUiRobolectricTest`, `ExampleRobolectricTest`) | **BLOCKED** | Compile cleanly, but container execution fails when Robolectric attempts to download `android-all-instrumented` jars from Maven Central (`HTTP 429` / network blocked). |
| Physical Android Device Runtime (**Motorola Edge 60 Fusion**) | **OWNER VERIFICATION REQUIRED** | Phases 2.3, 2.4, 3.1, 3.2, 3.3.1, 3.3.2, 3.3.3, 3.3.4, and 3.3.4-O1 have not been tested on physical Android hardware yet. See `PENDING_DEVICE_TESTS.md` (`P23-01`–`P334O1-03`). |
