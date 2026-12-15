#!/usr/bin/env python3
"""
Project Infinity: Open World — Offline MeshOptimizer Vehicle Pipeline (Phase 3.3.4-O2).

Reuses the Phase 3.3.4-O1 `zeux/meshoptimizer` v1.3 (`gltfpack`, MIT License) offline
pipeline (`tools/optimize_environment_glb.py`) to optimize ONLY the sports car GLB
(`vehicle_sports_car.glb` / Veloce Apex GT) without modifying any other vehicle GLBs,
character GLBs, or the OpenGL ES 3.0 rendering engine.

Flags:
  gltfpack -noq -km -kn -ke -kv -i <unoptimized.glb> -o <optimized.glb>
    - Runs `meshopt_optimizeVertexCache` + `meshopt_optimizeVertexFetchRemap`
    - Preserves standard glTF 2.0 FLOAT attributes & UNSIGNED_SHORT indices (0 extensions)
    - Preserves all 18 named semantic slots (`extras.slotName`), 9 PBR materials, and 3 PNGs
    - Preserves local wheel pivots (`wheel_tire`, `wheel_rim`), driver door hinge space
      (`door_fl`), steering wheel pivot (`steering_wheel`), and cockpit interior alignment.
"""

import json
import os
import shutil
import subprocess
import sys

SCRIPT_DIR = os.path.dirname(os.path.abspath(__file__))
if SCRIPT_DIR not in sys.path:
    sys.path.insert(0, SCRIPT_DIR)

import optimize_environment_glb as env_opt

DEFAULT_SOURCE = os.path.join("tools", "source_models", "vehicle_sports_car_unoptimized.glb")
DEFAULT_OUTPUT = os.path.join("app", "src", "main", "assets", "models", "vehicles", "vehicle_sports_car.glb")
DEFAULT_REPORT = os.path.join("tools", "meshopt_reports", "vehicle_sports_car_report.json")

REQUIRED_SPORTS_CAR_SLOTS = [
    "body_paint",
    "glass",
    "trim_interior",
    "interior_dash",
    "interior_gauges",
    "interior_seats",
    "interior_mirror",
    "chrome_trim",
    "door_fl",
    "steering_wheel",
    "lights_head",
    "lights_brake",
    "lights_reverse",
    "lights_ind_left",
    "lights_ind_right",
    "wheel_tire",
    "wheel_rim",
    "lod1_proxy",
]


def compute_per_slot_bounds_and_fetch_locality(path):
    """
    Computes per-primitive local AABBs (to verify wheel/door/steering/cockpit alignment)
    and vertex-fetch locality metrics (first-use ascending vertex order inversions &
    mean consecutive index jump).
    """
    _, gltf, bin_data = env_opt.parse_glb(path)
    slot_bounds = {}
    slot_locality = {}
    total_inversions = 0
    total_jumps = 0
    total_steps = 0

    for mesh in gltf.get("meshes", []):
        for pi, prim in enumerate(mesh.get("primitives", [])):
            slot = prim.get("extras", {}).get("slotName", f"prim_{pi}")
            pos = env_opt.read_accessor(gltf, bin_data, prim["attributes"]["POSITION"])
            idx = env_opt.read_accessor(gltf, bin_data, prim["indices"])
            vcount = len(pos) // 3

            min_b = [float("inf")] * 3
            max_b = [float("-inf")] * 3
            for k in range(vcount):
                for axis in range(3):
                    v = pos[k * 3 + axis]
                    if v < min_b[axis]:
                        min_b[axis] = v
                    if v > max_b[axis]:
                        max_b[axis] = v
            slot_bounds[slot] = {
                "min": [round(x, 5) for x in min_b],
                "max": [round(x, 5) for x in max_b],
            }

            seen = set()
            first_use_order = []
            jumps = 0
            for k, vi in enumerate(idx):
                if vi not in seen:
                    seen.add(vi)
                    first_use_order.append(vi)
                if k > 0:
                    jumps += abs(idx[k] - idx[k - 1])
            inversions = sum(
                1 for k in range(1, len(first_use_order)) if first_use_order[k] < first_use_order[k - 1]
            )
            steps = max(1, len(idx) - 1)
            slot_locality[slot] = {
                "firstUseInversions": inversions,
                "meanIndexJump": round(jumps / float(steps), 4),
            }
            total_inversions += inversions
            total_jumps += jumps
            total_steps += len(idx) - 1

    aggregate_locality = {
        "firstUseInversions": total_inversions,
        "meanIndexJump": round(total_jumps / float(max(1, total_steps)), 4),
    }
    return slot_bounds, slot_locality, aggregate_locality


def compute_rendered_lod0_transforms(stats, cache_key):
    """
    Computes effective vertex shader transforms per rendered LOD0 sports car:
    VehicleRenderer skips `lod1_proxy` at LOD0 and draws `wheel_tire` and `wheel_rim`
    4 times (FL, FR, RL, RR) while drawing all other 15 slots once.
    """
    total = 0
    for prim in stats["primitives"]:
        slot = prim["slotName"]
        if slot == "lod1_proxy":
            continue
        mult = 4 if slot in ("wheel_tire", "wheel_rim") else 1
        total += prim[cache_key]["vertices_transformed"] * mult
    return total


def main():
    input_path = sys.argv[1] if len(sys.argv) > 1 else DEFAULT_SOURCE
    output_path = sys.argv[2] if len(sys.argv) > 2 else DEFAULT_OUTPUT
    report_path = sys.argv[3] if len(sys.argv) > 3 else DEFAULT_REPORT

    # Archive the original bundled sports car once if source snapshot does not yet exist
    if not os.path.isfile(input_path):
        if os.path.isfile(output_path):
            os.makedirs(os.path.dirname(input_path), exist_ok=True)
            shutil.copy2(output_path, input_path)
            print(f"Archived unoptimized sports car reference -> {input_path}")
        else:
            print(f"ERROR: Source sports car GLB not found: {input_path}", file=sys.stderr)
            sys.exit(1)

    gltfpack_bin = env_opt.find_or_fetch_gltfpack()
    ver_out = subprocess.check_output([gltfpack_bin, "-v"], text=True).strip()
    print(f"Reusing MeshOptimizer tool: {ver_out} ({gltfpack_bin})")

    os.makedirs(os.path.dirname(output_path), exist_ok=True)
    cmd = [
        gltfpack_bin,
        "-noq",  # Standard glTF 2.0 float attributes, zero extensions
        "-km",   # Keep named PBR materials
        "-kn",   # Keep named nodes & meshes
        "-ke",   # Keep extras (`slotName` used by VehicleRenderer)
        "-kv",   # Keep source vertex attributes
        "-i", input_path,
        "-o", output_path,
    ]
    subprocess.check_call(cmd)

    orig_stats, orig_sigs = env_opt.extract_model_stats(input_path)
    opt_stats, opt_sigs = env_opt.extract_model_stats(output_path)
    orig_bounds, orig_loc_slots, orig_loc = compute_per_slot_bounds_and_fetch_locality(input_path)
    opt_bounds, opt_loc_slots, opt_loc = compute_per_slot_bounds_and_fetch_locality(output_path)

    # 1. Zero glTF extensions & exact slot order/presence
    assert opt_stats["extensionsUsed"] == [], f"Unexpected glTF extensions: {opt_stats['extensionsUsed']}"
    assert opt_stats["extensionsRequired"] == [], f"Unexpected required extensions: {opt_stats['extensionsRequired']}"
    orig_slots = [p["slotName"] for p in orig_stats["primitives"]]
    opt_slots = [p["slotName"] for p in opt_stats["primitives"]]
    assert orig_slots == REQUIRED_SPORTS_CAR_SLOTS, f"Unexpected source slot list: {orig_slots}"
    assert opt_slots == REQUIRED_SPORTS_CAR_SLOTS, f"Optimized slot list changed: {opt_slots}"

    # 2. Exact triangle count & vertex deduplication sanity (opt vertices <= orig vertices)
    assert orig_stats["totalTriangles"] == opt_stats["totalTriangles"], (
        f"Triangle count mismatch: {orig_stats['totalTriangles']} vs {opt_stats['totalTriangles']}"
    )
    assert opt_stats["totalVertices"] <= orig_stats["totalVertices"], (
        f"Unexpected vertex inflation: {orig_stats['totalVertices']} -> {opt_stats['totalVertices']}"
    )

    # 3. Exact PBR materials, per-primitive material indices, and PNG texture bytes
    assert orig_stats["materials"] == opt_stats["materials"], "PBR materials changed during optimization!"
    assert [p["materialIndex"] for p in orig_stats["primitives"]] == [
        p["materialIndex"] for p in opt_stats["primitives"]
    ], "Per-primitive material indices changed during optimization!"
    assert [img["sha256"] for img in orig_stats["images"]] == [
        img["sha256"] for img in opt_stats["images"]
    ], "Embedded PNG texture bytes changed during optimization!"

    # 4. Exact model AABB and per-slot AABB parity (proves wheel pivot, door hinge,
    #    steering wheel pivot, and cockpit interior alignment are 100% preserved)
    for axis in range(3):
        assert abs(orig_stats["boundsMin"][axis] - opt_stats["boundsMin"][axis]) < 1e-4
        assert abs(orig_stats["boundsMax"][axis] - opt_stats["boundsMax"][axis]) < 1e-4
    for slot in REQUIRED_SPORTS_CAR_SLOTS:
        for axis in range(3):
            assert abs(orig_bounds[slot]["min"][axis] - opt_bounds[slot]["min"][axis]) < 1e-4, (
                f"Min bound drift on slot '{slot}' axis {axis}"
            )
            assert abs(orig_bounds[slot]["max"][axis] - opt_bounds[slot]["max"][axis]) < 1e-4, (
                f"Max bound drift on slot '{slot}' axis {axis}"
            )
        assert orig_sigs[slot] == opt_sigs[slot], f"Oriented triangle geometry mismatch in slot '{slot}'!"

    # Enrich per-primitive stats with local bounds & vertex-fetch locality
    for p_orig, p_opt in zip(orig_stats["primitives"], opt_stats["primitives"]):
        slot = p_opt["slotName"]
        p_orig["bounds"] = orig_bounds[slot]
        p_opt["bounds"] = opt_bounds[slot]
        p_orig["vertexFetchLocality"] = orig_loc_slots[slot]
        p_opt["vertexFetchLocality"] = opt_loc_slots[slot]

    orig_stats["aggregateVertexFetchLocality"] = orig_loc
    opt_stats["aggregateVertexFetchLocality"] = opt_loc

    # Aggregate & rendered LOD0 comparisons
    xf16_before = orig_stats["aggregateFifo16"]["vertices_transformed"]
    xf16_after = opt_stats["aggregateFifo16"]["vertices_transformed"]
    xf32_before = orig_stats["aggregateFifo32"]["vertices_transformed"]
    xf32_after = opt_stats["aggregateFifo32"]["vertices_transformed"]
    vf_before = orig_stats["aggregateVertexFetch"]["bytes_fetched"]
    vf_after = opt_stats["aggregateVertexFetch"]["bytes_fetched"]

    lod0_xf16_before = compute_rendered_lod0_transforms(orig_stats, "fifo16")
    lod0_xf16_after = compute_rendered_lod0_transforms(opt_stats, "fifo16")
    lod0_xf32_before = compute_rendered_lod0_transforms(orig_stats, "fifo32")
    lod0_xf32_after = compute_rendered_lod0_transforms(opt_stats, "fifo32")

    assert xf16_after < xf16_before, "Expected FIFO-16 vertex transforms to decrease!"
    assert opt_loc["firstUseInversions"] == 0, "Expected zero first-use vertex-fetch inversions after optimization!"

    delta = {
        "vertices_deduplicated": orig_stats["totalVertices"] - opt_stats["totalVertices"],
        "fifo16_transforms_saved": xf16_before - xf16_after,
        "fifo16_transforms_reduction_pct": round((1.0 - xf16_after / float(xf16_before)) * 100.0, 2),
        "fifo16_acmr_before": orig_stats["aggregateFifo16"]["acmr"],
        "fifo16_acmr_after": opt_stats["aggregateFifo16"]["acmr"],
        "fifo16_atvr_before": orig_stats["aggregateFifo16"]["atvr"],
        "fifo16_atvr_after": opt_stats["aggregateFifo16"]["atvr"],
        "fifo32_transforms_saved": xf32_before - xf32_after,
        "fifo32_transforms_reduction_pct": round((1.0 - xf32_after / float(xf32_before)) * 100.0, 2),
        "fifo32_acmr_before": orig_stats["aggregateFifo32"]["acmr"],
        "fifo32_acmr_after": opt_stats["aggregateFifo32"]["acmr"],
        "fifo32_atvr_before": orig_stats["aggregateFifo32"]["atvr"],
        "fifo32_atvr_after": opt_stats["aggregateFifo32"]["atvr"],
        "rendered_lod0_car_fifo16_before": lod0_xf16_before,
        "rendered_lod0_car_fifo16_after": lod0_xf16_after,
        "rendered_lod0_car_fifo16_saved": lod0_xf16_before - lod0_xf16_after,
        "rendered_lod0_car_fifo16_reduction_pct": round((1.0 - lod0_xf16_after / float(lod0_xf16_before)) * 100.0, 2),
        "rendered_lod0_car_fifo32_before": lod0_xf32_before,
        "rendered_lod0_car_fifo32_after": lod0_xf32_after,
        "rendered_lod0_car_fifo32_saved": lod0_xf32_before - lod0_xf32_after,
        "rendered_lod0_car_fifo32_reduction_pct": round((1.0 - lod0_xf32_after / float(lod0_xf32_before)) * 100.0, 2),
        "vertex_fetch_bytes_saved_128kb_cache": vf_before - vf_after,
        "vertex_fetch_overfetch_before": orig_stats["aggregateVertexFetch"]["overfetch"],
        "vertex_fetch_overfetch_after": opt_stats["aggregateVertexFetch"]["overfetch"],
        "vertex_fetch_first_use_inversions_before": orig_loc["firstUseInversions"],
        "vertex_fetch_first_use_inversions_after": opt_loc["firstUseInversions"],
        "vertex_fetch_mean_index_jump_before": orig_loc["meanIndexJump"],
        "vertex_fetch_mean_index_jump_after": opt_loc["meanIndexJump"],
        "file_bytes_delta": opt_stats["fileBytes"] - orig_stats["fileBytes"],
    }

    report = {
        "phase": "PHASE-3.3.4-O2",
        "targetAsset": "models/vehicles/vehicle_sports_car.glb",
        "vehicleCategory": "SPORTS_CAR",
        "displayName": "Veloce Apex GT",
        "tool": ver_out,
        "repository": "https://github.com/zeux/meshoptimizer",
        "license": "MIT",
        "flags": ["-noq", "-km", "-kn", "-ke", "-kv"],
        "geometryPreservedExact": True,
        "perSlotBoundsPreservedExact": True,
        "materialsPreservedExact": True,
        "texturesPreservedSha256Exact": True,
        "original": orig_stats,
        "optimized": opt_stats,
        "comparison": delta,
    }

    os.makedirs(os.path.dirname(report_path), exist_ok=True)
    with open(report_path, "w", encoding="utf-8") as f:
        json.dump(report, f, indent=2)

    print("\n=== MESHOPTIMIZER COMPARISON (vehicle_sports_car.glb — Veloce Apex GT) ===")
    print(
        f"Geometry / Materials / PNGs: 100% EXACT PRESERVATION "
        f"({orig_stats['totalVertices']}->{opt_stats['totalVertices']} verts, "
        f"{opt_stats['totalTriangles']} tris, 18 slots, 9 materials, 3 PNGs, 0 extensions)"
    )
    print(f"GLB Size             : {orig_stats['fileBytes']:,} B -> {opt_stats['fileBytes']:,} B ({delta['file_bytes_delta']:+,} B)")
    print(f"FIFO-16 ACMR         : {delta['fifo16_acmr_before']:.4f} -> {delta['fifo16_acmr_after']:.4f}")
    print(f"FIFO-16 ATVR         : {delta['fifo16_atvr_before']:.4f} -> {delta['fifo16_atvr_after']:.4f}")
    print(f"FIFO-16 VTX Xform    : {xf16_before:,} -> {xf16_after:,} (-{delta['fifo16_transforms_saved']:,}, -{delta['fifo16_transforms_reduction_pct']:.2f}%)")
    print(f"FIFO-32 ACMR         : {delta['fifo32_acmr_before']:.4f} -> {delta['fifo32_acmr_after']:.4f}")
    print(f"FIFO-32 ATVR         : {delta['fifo32_atvr_before']:.4f} -> {delta['fifo32_atvr_after']:.4f}")
    print(f"FIFO-32 VTX Xform    : {xf32_before:,} -> {xf32_after:,} (-{delta['fifo32_transforms_saved']:,}, -{delta['fifo32_transforms_reduction_pct']:.2f}%)")
    print(
        f"LOD0 Car (4x Wheels) : FIFO-16 {lod0_xf16_before:,} -> {lod0_xf16_after:,} "
        f"(-{delta['rendered_lod0_car_fifo16_saved']:,}, -{delta['rendered_lod0_car_fifo16_reduction_pct']:.2f}%) | "
        f"FIFO-32 {lod0_xf32_before:,} -> {lod0_xf32_after:,} "
        f"(-{delta['rendered_lod0_car_fifo32_saved']:,}, -{delta['rendered_lod0_car_fifo32_reduction_pct']:.2f}%)"
    )
    print(
        f"Vertex Fetch (128KB) : Overfetch {delta['vertex_fetch_overfetch_before']:.4f} -> {delta['vertex_fetch_overfetch_after']:.4f} "
        f"({vf_before:,} B -> {vf_after:,} B)"
    )
    print(
        f"Vertex Fetch Locality: First-use inversions {orig_loc['firstUseInversions']} -> {opt_loc['firstUseInversions']} | "
        f"Mean index jump {orig_loc['meanIndexJump']:.2f} -> {opt_loc['meanIndexJump']:.2f}"
    )
    print("\nPer-Primitive FIFO-16 Breakdown:")
    for p_orig, p_opt in zip(orig_stats["primitives"], opt_stats["primitives"]):
        print(
            f"  {p_opt['slotName']:18s} | {p_orig['vertexCount']:3d}->{p_opt['vertexCount']:3d}v {p_opt['triangleCount']:3d}t | "
            f"ACMR {p_orig['fifo16']['acmr']:.3f}->{p_opt['fifo16']['acmr']:.3f} | "
            f"ATVR {p_orig['fifo16']['atvr']:.3f}->{p_opt['fifo16']['atvr']:.3f} | "
            f"Xform {p_orig['fifo16']['vertices_transformed']:3d}->{p_opt['fifo16']['vertices_transformed']:3d} | "
            f"Inv {p_orig['vertexFetchLocality']['firstUseInversions']:3d}->{p_opt['vertexFetchLocality']['firstUseInversions']:3d}"
        )
    print(f"\nSaved full JSON report -> {report_path}")


if __name__ == "__main__":
    main()
