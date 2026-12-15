# Project Infinity — Cross-Platform Performance & Stability Specification (Phase 3.3.4-R7)

**Spec ID:** `performance_stability_v1`  
**Revision:** `PHASE-3.3.4-R7`  
**Machine-Readable Source of Truth:** `app/src/main/assets/specs/performance_stability_specs.json`  
**Target Engines:** Android (`InfinityEngine` / GLES 3.0), Linux (Godot 4), Windows (Godot 4)  
**Network Policy:** Strictly **100% Offline** (zero telemetry upload, zero `INTERNET` permission).

---

## 1. Root-Cause Audit Summary (Android `InfinityEngine` Pre-R7)

Physical testing on **Realme 12X 5G** (MediaTek Dimensity 6100+, Mali-G57 MC2, 120 Hz LCD, 6–8 GB RAM) reported unexpected game closures, FPS fluctuations, freezing, and performance bottlenecks. Static and runtime architecture inspection identified the following root causes:

1. **120 Hz Uncapped Thermal Runaway & Coarse Sleep Jitter (`InfinityRenderer.kt`):**
   - `FrameRateLimit.FPS_60` previously used `targetFrameMs = 0L`, leaving `GLSurfaceView` completely uncapped on 90 Hz / 120 Hz panels. On Realme 12X 5G's 120 Hz display, the GPU attempted 120 FPS until OS thermal throttling abruptly dropped clocks, causing wild FPS swings and thermal stalls.
   - `FPS_30` / `FPS_45` relied on coarse millisecond `Thread.sleep`, which overshoots by 1–4 ms on Android and introduces uneven frame pacing.
2. **Missing OS Memory Pressure & Lifecycle Recovery (`MainActivity.kt`, `WorldStreamer.kt`, `GameViewport.kt`):**
   - `MainActivity` did not handle `ComponentCallbacks2.onTrimMemory` or `onLowMemory`, allowing `WorldStreamer.loadedCpuCache` (duplicate JVM copies of GPU-uploaded sector arrays) and unused resources to stay resident until Android's Low Memory Killer (LMK) terminated the process ("unexpected closure").
   - `AndroidManifest.xml` lacked `smallestScreenSize|uiMode|density` in `android:configChanges`, allowing system UI/theme/fold transitions to tear down and recreate the entire 3D engine.
   - `MainActivity` lacked `gameManager` initialization guards across lifecycle/key callbacks and had zero local crash handler or recovery banner.
3. **GLThread Freezes & Per-Frame Heap Allocation Churn (`AssetManager.kt`, `InfinityRenderer.kt`, `WorldStreamer.kt`, `MainActivity.kt`, `GameManager.kt`, `TrafficManager.kt`, `NpcManager.kt`):**
   - `AssetManager.rebuildTextures` scaled each procedural `albedoBmp` twice and allocated fresh 256 KB pixel/luma arrays per texture (34+ transient allocations + 54 Bitmaps in one GL frame) with no `OutOfMemoryError` step-down guard.
   - `InfinityRenderer.onDrawFrame` allocated new `ArrayList`s (`combinedRenderVehicles`, `shadowVehicles`), water `AABB`s, and camera `Triple`s every frame, and ticked all 4 traffic driver animators even when 0 traffic drivers were visible.
   - `WorldStreamer.updateStreaming` scanned all 36 sectors and allocated lists on every single frame, and `drainReadySectors`/`drainEvictions` allocated empty `ArrayList`s every frame.
   - `MainActivity.ProjectInfinityApp` called `gameManager.vehicleMapPositions()` (allocating a 40-element list) on every 50 ms HUD recomposition (20x/sec).
   - `GameManager.stepSimulation` rebuilt all ~60 vehicle OBB colliders twice per on-foot frame without distance culling.
   - `VehicleAudioManager` synthesized fresh `ShortArray(5292)` collision clips per impact; `OfflineStereoAudioMixer` kept its `AudioTrack` in `PLAYSTATE_PLAYING` while paused.
4. **Preset Misalignment & FBO Resize Thrash (`SettingsManager.kt`, `PerformanceMonitor.kt`):**
   - `withGraphicsPreset(LOW/MEDIUM/HIGH/ULTRA)` did not align `npcPopulationDensity` or `trafficDensity`, leaving low-end presets running medium/high simulation populations.
   - `PerformanceMonitor` lacked P95/spike/jank tracking, JVM heap pressure awareness, and FBO resize cooldown hysteresis (`ensureSceneFbo` could reallocate FBOs immediately during oscillating frames).

---

## 2. Portable Device Tiers & Graphics Presets

| Tier | Hardware Envelope | Default Preset | Default FPS Cap | Render Scale | Draw Distance | Shadow Map | Texture Px | NPC / Traffic |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| `LOW_END` | <= 4 GB RAM or <= 4 CPU cores | `LOW` | 30 FPS | 68% | 140 m | 256 px | 128 px | LOW / LOW |
| `MID_RANGE` | <= 8 GB RAM and <= 8 CPU cores (e.g. Realme 12X 5G) | `MEDIUM` | 45 FPS | 84% | 185 m | 512 px | 256 px | MEDIUM / MEDIUM |
| `HIGH_END` | > 8 GB RAM or desktop GPU | `HIGH` | 60 FPS | 96% | 235 m | 1024 px | 512 px | HIGH / HIGH |

`ULTRA` remains selectable manually for flagship Android devices and Linux/Windows desktop GPUs (`100%` render scale, `290 m` draw distance, `2048 px` shadows, `ULTRA` NPC/traffic). Selecting any preset updates the cohesive graphics, NPC, and traffic baselines while preserving manual overrides in `Settings`. Existing user `settings.json` files are **never** overwritten on startup; device tier detection applies only on fresh first launch or explicit user click ("Auto-Detect Recommended").

---

## 3. Frame Pacing & Adaptive Quality Ladder

### 3.1 Precision Hybrid Frame Pacing
- Supported caps: **30 FPS (`33.333 ms`)**, **45 FPS (`22.222 ms`)**, **60 FPS (`16.667 ms`)**.
- `enforceCapOnHighRefreshDisplays = true`: 60 FPS is actively paced on 90 Hz / 120 Hz / 144 Hz panels rather than left uncapped.
- Hybrid wait: sleep bulk remaining time minus `1.8 ms` reserve (`Thread.sleep`), then short `Thread.yield()` / nano spin for the final sub-millisecond window.
- Simulation delta clamp: `[0.001 s, 0.050 s]` so transient OS pauses cannot cause physics tunneling or vehicle launch explosions.
- Frame jank classification: frame duration `> 1.5x` target frame budget; severe freeze `>= 100 ms`.

### 3.2 5-Level Adaptive Performance Ladder

| Level | Label | Render Scale Mult | Shadow Dist Mult | LOD Bias | Vegetation Mult | PostFX Scale | Shadow Stride |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| 0 | Optimal | 1.00 | 1.00 | 0 m | 1.00 | 1.00 | 1 (every frame) |
| 1 | Balanced | 0.92 | 0.88 | +14 m | 0.88 | 0.90 | 1 |
| 2 | Saver | 0.84 | 0.74 | +28 m | 0.72 | 0.75 | 1 |
| 3 | Thermal Guard | 0.76 | 0.62 | +42 m | 0.56 | 0.55 | 2 (alternate frames) |
| 4 | Emergency | 0.68 | 0.50 | +58 m | 0.42 | 0.35 | 2 |

- **FBO Resize Cooldown:** `>= 2.0 s` minimum interval between adaptive render-scale FBO reallocations (unless user explicitly changes settings) to eliminate FBO thrashing.
- **Memory-Pressure Floor:** JVM heap `>= 75%` (`WARNING`) enforces throttle floor `>= 2`; heap `>= 85%` (`CRITICAL`) enforces throttle floor `>= 4` and triggers sector CPU-cache eviction.

---

## 4. World Streaming, Pooling, Collision & Audio Budgets

- **World Streaming Hysteresis:** Skip full 36-sector priority rescan when focus moved `< 3.5 m` and no sectors are pending/dirty.
- **CPU Cache Eviction After GPU Upload:** Once sector VBO/IBO upload succeeds on `LOW_END` / `MID_RANGE` or under memory trim, release duplicated JVM `FloatArray`/`IntArray` sector caches; on EGL context loss, `WorldStreamer` deterministically rebuilds them asynchronously on its worker thread.
- **Zero-Allocation Hot Paths:** Reuse pre-allocated scratch buffers for render vehicle lists, shadow caster lists, water AABBs, traffic congestion maps, and empty streaming drains.
- **Collision Broad-Phase Culling:** Reuse per-frame vehicle OBB collider scratch list and cull on-foot vehicle OBB rebuilds beyond `48 m`.
- **Offline Audio Optimization:** Pre-cache 3 collision waveform tiers (`LIGHT`, `MEDIUM`, `HEAVY`), guard audio executors against post-shutdown `RejectedExecutionException`, and properly `pause()`/`play()` `AudioTrack` during app backgrounding.

---

## 5. Local Crash Diagnostics & Graceful Recovery (100% Offline)

- Persisted locally in `filesDir/crash_reports/crash_log.json` and `filesDir/crash_reports/session_state.json`.
- **Bounded Storage:** Maximum `10` most recent reports, stack traces truncated at `4000` chars.
- **Chained Uncaught Exception Handler:** Writes atomic local crash report before delegating cleanly to the system default handler.
- **Subsystem Fault Isolation:** `GLThread` (`onSurfaceCreated`, `onSurfaceChanged`, `onDrawFrame`), texture generation (`OutOfMemoryError`), audio, and simulation faults are caught, logged with `2000 ms` rate limiting, and recovered gracefully (stepping down post-FX/texture quality instead of terminating).
- **Crash-Loop Safe Mode:** If `consecutiveCrashes >= 2` (two consecutive unclean exits), the next launch automatically applies safe `LOW` graphics fallback in runtime/settings and displays a clear recovery notice while **preserving all local save files (`save_slot_*.json`, NPC/traffic state)**.

---

## 6. Cross-Platform Godot 4 (Linux & Windows) Mapping

| Spec Field | Android (`InfinityEngine`) | Linux / Windows (Godot 4) |
| :--- | :--- | :--- |
| `deviceTiers` | `ActivityManager.MemoryInfo` + `availableProcessors()` | `OS.get_memory_info()` + `OS.get_processor_count()` + `RenderingServer.get_video_adapter_name()` |
| `framePacing.supportedCapsFps` | `FramePacer` hybrid sleep/spin in `InfinityRenderer` | `Engine.max_fps` + `DisplayServer.window_set_vsync_mode()` |
| `adaptiveQuality.levels[*].renderScaleMultiplier` | Offscreen GLES 3.0 scene FBO scaling | `Viewport.scaling_3d_scale` (FSR 1.0 / Bilinear) |
| `adaptiveQuality.levels[*].shadowPassStride` | Shadow pass cadence in `InfinityRenderer` | `DirectionalLight3D.directional_shadow_mode` / shadow update cadence |
| `memoryManagement.streamingMovementHysteresisMeters` | `WorldStreamer.updateStreaming` | `WorldStreamer` chunk manager hysteresis |
| `crashDiagnosticsAndRecovery` | `CrashDiagnosticsManager` -> `filesDir/crash_reports/` | Local `user://crash_reports/` logger + safe-mode boot flag |
