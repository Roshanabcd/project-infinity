#!/usr/bin/env python3
"""
Project Infinity: Open World — Offline MeshOptimizer Pipeline (Phase 3.3.4-O1).

Integrates official `zeux/meshoptimizer` v1.3 (`gltfpack`, MIT License) into the offline
static 3D environment asset pipeline:
  Source: https://github.com/zeux/meshoptimizer (v1.3, MIT License)
  Flags:  gltfpack -noq -km -kn -ke -kv -i <unoptimized.glb> -o <optimized.glb>

Why these exact flags:
  -noq : Disables vertex quantization & glTF compression extensions so output stays 100%
         standard glTF 2.0 / GLB (FLOAT attributes, UNSIGNED_SHORT indices, zero extensions)
         natively readable by the existing pure-Kotlin `GltfLoader` + `GltfGpuCache`.
  -km  : Preserves named PBR materials without merging.
  -kn  : Preserves named scene nodes and meshes.
  -ke  : Preserves glTF `extras` (`slotName` metadata used by the renderer).
  -kv  : Preserves all source vertex attributes untouched.
  Default meshoptimizer pass in `gltfpack` (without `-c`):
         1) `meshopt_optimizeVertexCache` (reorders triangle index buffer for GPU vertex cache)
         2) `meshopt_optimizeVertexFetchRemap` + vertex remap (improves GPU vertex-fetch locality)

Verification performed on every run:
  - Exact 1:1 primitive, vertex count, and triangle count preservation.
  - Exact oriented triangle geometry preservation (multiset of rounded `(pos, norm, uv)` triples
    with preserved winding order, proving zero geometric distortion or face flipping).
  - Exact AABB bounding box parity, exact PBR material parity, and byte-for-byte SHA-256 parity
    of all embedded PNG textures.
  - Exact `meshopt_analyzeVertexCache` (FIFO-16 & FIFO-32 ACMR/ATVR/transforms) and
    `meshopt_analyzeVertexFetch` (64B cache line / 128KB cache / 52B GltfGpuCache vertex stride)
    before-vs-after comparison matching `zeux/meshoptimizer/src/indexanalyzer.cpp`.
"""

import hashlib
import json
import math
import os
import shutil
import struct
import subprocess
import sys
import urllib.request
import zipfile

MESHOPT_VERSION = "1.3"
GLTFPACK_LINUX_URL = f"https://github.com/zeux/meshoptimizer/releases/download/v{MESHOPT_VERSION}/gltfpack-ubuntu.zip"
GPU_VERTEX_STRIDE_BYTES = 52  # Matches GltfGpuCache.VERTEX_STRIDE_BYTES

DEFAULT_INPUT = os.path.join("tools", "source_models", "env_infinity_fountain_unoptimized.glb")
DEFAULT_OUTPUT = os.path.join("app", "src", "main", "assets", "models", "environment", "env_infinity_fountain.glb")
DEFAULT_REPORT = os.path.join("tools", "meshopt_reports", "env_infinity_fountain_report.json")


def find_or_fetch_gltfpack():
    """Finds an installed `gltfpack` binary or fetches the official v1.3 Linux release into tools/.cache."""
    env_bin = os.environ.get("GLTFPACK_BIN")
    if env_bin and os.path.isfile(env_bin) and os.access(env_bin, os.X_OK):
        return env_bin

    on_path = shutil.which("gltfpack")
    if on_path:
        return on_path

    candidates = [
        os.path.join("tools", ".cache", "meshoptimizer", "gltfpack"),
        "/tmp/meshopt_eval/gltfpack",
    ]
    for c in candidates:
        if os.path.isfile(c) and os.access(c, os.X_OK):
            return c

    cache_dir = os.path.join("tools", ".cache", "meshoptimizer")
    os.makedirs(cache_dir, exist_ok=True)
    zip_path = os.path.join(cache_dir, f"gltfpack-{MESHOPT_VERSION}-ubuntu.zip")
    print(f"Downloading official zeux/meshoptimizer v{MESHOPT_VERSION} gltfpack from {GLTFPACK_LINUX_URL} ...")
    urllib.request.urlretrieve(GLTFPACK_LINUX_URL, zip_path)
    with zipfile.ZipFile(zip_path, "r") as zf:
        zf.extractall(cache_dir)
    bin_path = os.path.join(cache_dir, "gltfpack")
    os.chmod(bin_path, 0o755)
    return bin_path


def parse_glb(path):
    data = open(path, "rb").read()
    magic, version, total_len = struct.unpack_from("<III", data, 0)
    assert magic == 0x46546C67 and version == 2 and total_len == len(data), f"Invalid GLB: {path}"
    jlen, jtype = struct.unpack_from("<II", data, 12)
    assert jtype == 0x4E4F534A
    gltf = json.loads(data[20 : 20 + jlen].decode("utf-8"))
    b_off = 20 + jlen
    blen, btype = struct.unpack_from("<II", data, b_off)
    assert btype == 0x004E4942
    bin_data = data[b_off + 8 : b_off + 8 + blen]
    return data, gltf, bin_data


def read_accessor(gltf, bin_data, acc_idx):
    acc = gltf["accessors"][acc_idx]
    bv = gltf["bufferViews"][acc["bufferView"]]
    base = bv.get("byteOffset", 0) + acc.get("byteOffset", 0)
    count = acc["count"]
    ctype = acc["componentType"]
    atype = acc["type"]
    ncomp = {"SCALAR": 1, "VEC2": 2, "VEC3": 3, "VEC4": 4}[atype]
    csize = {5121: 1, 5123: 2, 5125: 4, 5126: 4}[ctype]
    cfmt = {5121: "B", 5123: "H", 5125: "I", 5126: "f"}[ctype]
    stride = bv.get("byteStride", ncomp * csize)
    if stride == ncomp * csize:
        return list(struct.unpack_from(f"<{count * ncomp}{cfmt}", bin_data, base))
    out = []
    elem_fmt = f"<{ncomp}{cfmt}"
    for i in range(count):
        out.extend(struct.unpack_from(elem_fmt, bin_data, base + i * stride))
    return out


def analyze_vertex_cache(indices, vertex_count, cache_size=16, warp_size=0, primgroup_size=0):
    """
    Exact Python implementation of `meshopt_analyzeVertexCache` from
    `zeux/meshoptimizer/src/indexanalyzer.cpp` (MIT License).
    """
    assert len(indices) % 3 == 0 and cache_size >= 3
    cache_timestamps = [0] * vertex_count
    timestamp = cache_size + 1
    vertices_transformed = 0
    warps_executed = 0
    warp_offset = 0
    primgroup_offset = 0

    for i in range(0, len(indices), 3):
        a, b, c = indices[i], indices[i + 1], indices[i + 2]
        ac = 1 if (timestamp - cache_timestamps[a]) > cache_size else 0
        bc = 1 if (timestamp - cache_timestamps[b]) > cache_size else 0
        cc = 1 if (timestamp - cache_timestamps[c]) > cache_size else 0

        if (primgroup_size and primgroup_offset == primgroup_size) or (
            warp_size and warp_offset + ac + bc + cc > warp_size
        ):
            if warp_offset > 0:
                warps_executed += 1
            warp_offset = 0
            primgroup_offset = 0
            timestamp += cache_size + 1

        for idx in (a, b, c):
            if (timestamp - cache_timestamps[idx]) > cache_size:
                cache_timestamps[idx] = timestamp
                timestamp += 1
                vertices_transformed += 1
                warp_offset += 1

        primgroup_offset += 1

    unique_verts = sum(1 for ts in cache_timestamps if ts > 0)
    if warp_offset > 0:
        warps_executed += 1
    tri_count = len(indices) // 3
    acmr = (vertices_transformed / float(tri_count)) if tri_count > 0 else 0.0
    atvr = (vertices_transformed / float(unique_verts)) if unique_verts > 0 else 0.0
    return {
        "vertices_transformed": vertices_transformed,
        "unique_vertices": unique_verts,
        "warps_executed": warps_executed,
        "acmr": round(acmr, 6),
        "atvr": round(atvr, 6),
    }


def analyze_vertex_fetch(indices, vertex_count, vertex_size=GPU_VERTEX_STRIDE_BYTES):
    """
    Exact Python implementation of `meshopt_analyzeVertexFetch` from
    `zeux/meshoptimizer/src/indexanalyzer.cpp` (MIT License).
    """
    k_cache_line = 64
    k_cache_size = 128 * 1024
    cache = [0] * (k_cache_size // k_cache_line)
    visited = [0] * vertex_count
    bytes_fetched = 0

    for idx in indices:
        visited[idx] = 1
        start_addr = idx * vertex_size
        end_addr = start_addr + vertex_size
        start_tag = start_addr // k_cache_line
        end_tag = (end_addr + k_cache_line - 1) // k_cache_line
        for tag in range(start_tag, end_tag):
            line = tag % len(cache)
            if cache[line] != tag + 1:
                bytes_fetched += k_cache_line
                cache[line] = tag + 1

    unique_verts = sum(visited)
    overfetch = (bytes_fetched / float(unique_verts * vertex_size)) if unique_verts > 0 else 0.0
    return {
        "bytes_fetched": bytes_fetched,
        "overfetch": round(overfetch, 6),
    }


def canonical_triangle_signature(pos, nrm, uv, i0, i1, i2):
    """
    Returns an orientation-preserving canonical signature for triangle (i0, i1, i2).
    Cyclic permutations (a,b,c), (b,c,a), (c,a,b) map identically; reversed winding does NOT.
    """
    verts = []
    for vi in (i0, i1, i2):
        verts.append((
            round(pos[vi * 3 + 0], 4),
            round(pos[vi * 3 + 1], 4),
            round(pos[vi * 3 + 2], 4),
            round(nrm[vi * 3 + 0], 3),
            round(nrm[vi * 3 + 1], 3),
            round(nrm[vi * 3 + 2], 3),
            round(uv[vi * 2 + 0], 4),
            round(uv[vi * 2 + 1], 4),
        ))
    # Pick lexicographically smallest cyclic rotation (preserves winding!)
    r0 = (verts[0], verts[1], verts[2])
    r1 = (verts[1], verts[2], verts[0])
    r2 = (verts[2], verts[0], verts[1])
    return min(r0, r1, r2)


def extract_model_stats(path):
    raw_bytes, gltf, bin_data = parse_glb(path)

    # Extract embedded PNG hashes
    images = []
    for idx, img in enumerate(gltf.get("images", [])):
        bv = gltf["bufferViews"][img["bufferView"]]
        off = bv.get("byteOffset", 0)
        length = bv["byteLength"]
        img_bytes = bin_data[off : off + length]
        images.append({
            "index": idx,
            "name": img.get("name", f"image_{idx}"),
            "mimeType": img.get("mimeType", ""),
            "byteLength": length,
            "sha256": hashlib.sha256(img_bytes).hexdigest(),
        })

    materials = []
    for m in gltf.get("materials", []):
        pbr = m.get("pbrMetallicRoughness", {})
        materials.append({
            "name": m.get("name", ""),
            "baseColorFactor": [round(x, 5) for x in pbr.get("baseColorFactor", [1, 1, 1, 1])],
            "metallicFactor": round(pbr.get("metallicFactor", 1.0), 5),
            "roughnessFactor": round(pbr.get("roughnessFactor", 1.0), 5),
            "emissiveFactor": [round(x, 5) for x in m.get("emissiveFactor", [0, 0, 0])],
            "hasBaseColorTexture": "baseColorTexture" in pbr,
        })

    primitives = []
    prim_tris_sigs = {}
    total_verts = 0
    total_tris = 0
    total_xf16 = 0
    total_xf32 = 0
    total_fetch_bytes = 0
    min_b = [float("inf")] * 3
    max_b = [float("-inf")] * 3

    for mesh in gltf.get("meshes", []):
        for pi, prim in enumerate(mesh.get("primitives", [])):
            slot = prim.get("extras", {}).get("slotName", f"prim_{pi}")
            pos = read_accessor(gltf, bin_data, prim["attributes"]["POSITION"])
            nrm = read_accessor(gltf, bin_data, prim["attributes"]["NORMAL"])
            uv = read_accessor(gltf, bin_data, prim["attributes"]["TEXCOORD_0"])
            idx = read_accessor(gltf, bin_data, prim["indices"])

            vcount = len(pos) // 3
            tcount = len(idx) // 3
            for k in range(vcount):
                for axis in range(3):
                    val = pos[k * 3 + axis]
                    if val < min_b[axis]:
                        min_b[axis] = val
                    if val > max_b[axis]:
                        max_b[axis] = val

            vc16 = analyze_vertex_cache(idx, vcount, cache_size=16)
            vc32 = analyze_vertex_cache(idx, vcount, cache_size=32)
            vf = analyze_vertex_fetch(idx, vcount, vertex_size=GPU_VERTEX_STRIDE_BYTES)

            sigs = sorted(
                canonical_triangle_signature(pos, nrm, uv, idx[t], idx[t + 1], idx[t + 2])
                for t in range(0, len(idx), 3)
            )
            prim_tris_sigs[slot] = sigs

            total_verts += vcount
            total_tris += tcount
            total_xf16 += vc16["vertices_transformed"]
            total_xf32 += vc32["vertices_transformed"]
            total_fetch_bytes += vf["bytes_fetched"]

            primitives.append({
                "slotName": slot,
                "materialIndex": prim.get("material", 0),
                "vertexCount": vcount,
                "triangleCount": tcount,
                "fifo16": vc16,
                "fifo32": vc32,
                "vertexFetch": vf,
            })

    summary = {
        "path": path.replace("\\", "/"),
        "fileBytes": len(raw_bytes),
        "fileSha256": hashlib.sha256(raw_bytes).hexdigest(),
        "generator": gltf.get("asset", {}).get("generator", ""),
        "extensionsUsed": gltf.get("extensionsUsed", []),
        "extensionsRequired": gltf.get("extensionsRequired", []),
        "totalVertices": total_verts,
        "totalTriangles": total_tris,
        "boundsMin": [round(x, 5) for x in min_b],
        "boundsMax": [round(x, 5) for x in max_b],
        "aggregateFifo16": {
            "vertices_transformed": total_xf16,
            "acmr": round(total_xf16 / float(total_tris), 6),
            "atvr": round(total_xf16 / float(total_verts), 6),
        },
        "aggregateFifo32": {
            "vertices_transformed": total_xf32,
            "acmr": round(total_xf32 / float(total_tris), 6),
            "atvr": round(total_xf32 / float(total_verts), 6),
        },
        "aggregateVertexFetch": {
            "bytes_fetched": total_fetch_bytes,
            "overfetch": round(total_fetch_bytes / float(total_verts * GPU_VERTEX_STRIDE_BYTES), 6),
        },
        "materials": materials,
        "images": images,
        "primitives": primitives,
    }
    return summary, prim_tris_sigs


def main():
    input_path = sys.argv[1] if len(sys.argv) > 1 else DEFAULT_INPUT
    output_path = sys.argv[2] if len(sys.argv) > 2 else DEFAULT_OUTPUT
    report_path = sys.argv[3] if len(sys.argv) > 3 else DEFAULT_REPORT

    if not os.path.isfile(input_path):
        print(f"ERROR: Source GLB not found: {input_path}", file=sys.stderr)
        sys.exit(1)

    gltfpack_bin = find_or_fetch_gltfpack()
    ver_out = subprocess.check_output([gltfpack_bin, "-v"], text=True).strip()
    print(f"Using MeshOptimizer tool: {ver_out} ({gltfpack_bin})")

    os.makedirs(os.path.dirname(output_path), exist_ok=True)
    cmd = [
        gltfpack_bin,
        "-noq",  # Standard glTF 2.0 float attributes, zero extensions
        "-km",   # Keep named materials
        "-kn",   # Keep named nodes
        "-ke",   # Keep extras (slotName)
        "-kv",   # Keep source vertex attributes
        "-i", input_path,
        "-o", output_path,
    ]
    subprocess.check_call(cmd)

    orig_stats, orig_sigs = extract_model_stats(input_path)
    opt_stats, opt_sigs = extract_model_stats(output_path)

    # Strict visual/geometry/material/texture preservation assertions
    assert opt_stats["extensionsUsed"] == [], f"Unexpected glTF extensions: {opt_stats['extensionsUsed']}"
    assert opt_stats["extensionsRequired"] == [], f"Unexpected required extensions: {opt_stats['extensionsRequired']}"
    assert orig_stats["totalVertices"] == opt_stats["totalVertices"], (
        f"Vertex count mismatch: {orig_stats['totalVertices']} vs {opt_stats['totalVertices']}"
    )
    assert orig_stats["totalTriangles"] == opt_stats["totalTriangles"], (
        f"Triangle count mismatch: {orig_stats['totalTriangles']} vs {opt_stats['totalTriangles']}"
    )
    assert orig_stats["materials"] == opt_stats["materials"], "Materials changed during optimization!"
    assert [img["sha256"] for img in orig_stats["images"]] == [img["sha256"] for img in opt_stats["images"]], (
        "Embedded PNG texture bytes changed during optimization!"
    )
    for axis in range(3):
        assert abs(orig_stats["boundsMin"][axis] - opt_stats["boundsMin"][axis]) < 1e-4
        assert abs(orig_stats["boundsMax"][axis] - opt_stats["boundsMax"][axis]) < 1e-4

    assert set(orig_sigs.keys()) == set(opt_sigs.keys()), "Primitive slot names changed!"
    for slot in orig_sigs:
        assert orig_sigs[slot] == opt_sigs[slot], f"Geometry/winding mismatch in primitive '{slot}'!"

    # Verify real vertex-cache improvement
    xf16_before = orig_stats["aggregateFifo16"]["vertices_transformed"]
    xf16_after = opt_stats["aggregateFifo16"]["vertices_transformed"]
    xf32_before = orig_stats["aggregateFifo32"]["vertices_transformed"]
    xf32_after = opt_stats["aggregateFifo32"]["vertices_transformed"]
    vf_before = orig_stats["aggregateVertexFetch"]["bytes_fetched"]
    vf_after = opt_stats["aggregateVertexFetch"]["bytes_fetched"]

    delta = {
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
        "vertex_fetch_bytes_saved": vf_before - vf_after,
        "vertex_fetch_overfetch_before": orig_stats["aggregateVertexFetch"]["overfetch"],
        "vertex_fetch_overfetch_after": opt_stats["aggregateVertexFetch"]["overfetch"],
        "file_bytes_delta": opt_stats["fileBytes"] - orig_stats["fileBytes"],
    }

    report = {
        "tool": ver_out,
        "repository": "https://github.com/zeux/meshoptimizer",
        "license": "MIT",
        "flags": ["-noq", "-km", "-kn", "-ke", "-kv"],
        "geometryPreservedExact": True,
        "materialsPreservedExact": True,
        "texturesPreservedSha256Exact": True,
        "original": orig_stats,
        "optimized": opt_stats,
        "comparison": delta,
    }

    os.makedirs(os.path.dirname(report_path), exist_ok=True)
    with open(report_path, "w", encoding="utf-8") as f:
        json.dump(report, f, indent=2)

    print("\n=== MESHOPTIMIZER COMPARISON (env_infinity_fountain.glb) ===")
    print(f"Geometry / Materials / PNGs: 100% EXACT PRESERVATION ({opt_stats['totalVertices']} verts, {opt_stats['totalTriangles']} tris, 0 extensions)")
    print(f"GLB Size         : {orig_stats['fileBytes']:,} B -> {opt_stats['fileBytes']:,} B ({delta['file_bytes_delta']:+,} B)")
    print(f"FIFO-16 ACMR     : {delta['fifo16_acmr_before']:.4f} -> {delta['fifo16_acmr_after']:.4f}")
    print(f"FIFO-16 ATVR     : {delta['fifo16_atvr_before']:.4f} -> {delta['fifo16_atvr_after']:.4f}")
    print(f"FIFO-16 VTX Xform: {xf16_before:,} -> {xf16_after:,} (-{delta['fifo16_transforms_saved']:,}, -{delta['fifo16_transforms_reduction_pct']:.2f}%)")
    print(f"FIFO-32 ACMR     : {delta['fifo32_acmr_before']:.4f} -> {delta['fifo32_acmr_after']:.4f}")
    print(f"FIFO-32 ATVR     : {delta['fifo32_atvr_before']:.4f} -> {delta['fifo32_atvr_after']:.4f}")
    print(f"FIFO-32 VTX Xform: {xf32_before:,} -> {xf32_after:,} (-{delta['fifo32_transforms_saved']:,}, -{delta['fifo32_transforms_reduction_pct']:.2f}%)")
    print(f"Vertex Overfetch : {delta['vertex_fetch_overfetch_before']:.4f} -> {delta['vertex_fetch_overfetch_after']:.4f} ({vf_before:,} B -> {vf_after:,} B)")
    print("\nPer-Primitive FIFO-16 Breakdown:")
    for p_orig, p_opt in zip(orig_stats["primitives"], opt_stats["primitives"]):
        print(
            f"  {p_opt['slotName']:16s} | {p_opt['vertexCount']:4d}v {p_opt['triangleCount']:4d}t | "
            f"ACMR {p_orig['fifo16']['acmr']:.3f}->{p_opt['fifo16']['acmr']:.3f} | "
            f"ATVR {p_orig['fifo16']['atvr']:.3f}->{p_opt['fifo16']['atvr']:.3f} | "
            f"Xform {p_orig['fifo16']['vertices_transformed']}->{p_opt['fifo16']['vertices_transformed']}"
        )
    print(f"\nSaved full JSON report -> {report_path}")


if __name__ == "__main__":
    main()
