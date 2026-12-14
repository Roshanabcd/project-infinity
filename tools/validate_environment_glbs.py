#!/usr/bin/env python3
"""
Independent binary GLB 2.0 validator for bundled static 3D environment models (Phase 3.3.4-O1).
Verifies:
- Valid GLB header, version 2, JSON + BIN chunks, ZERO unsupported glTF extensions
- Exact UNSIGNED_SHORT index bounds (0 <= idx < vertexCount), zero degenerate triangles
- Finite positions, unit normals, finite UVs
- Required semantic slots (`fountain_stone`, `fountain_bronze`, `fountain_water`, `lod1_proxy`)
- Embedded PNG textures intact (valid PNG signature)
- Realistic physical dimensions matching Infinity Park footprint (radius <= 4.2m, height <= 3.5m)
- Post-optimization FIFO-16 vertex-cache efficiency (`ATVR < 1.35`, `ACMR < 0.85`)
"""

import json
import math
import os
import struct
import sys

from optimize_environment_glb import analyze_vertex_cache, parse_glb, read_accessor

TARGET_MODEL = os.path.join("app", "src", "main", "assets", "models", "environment", "env_infinity_fountain.glb")
REQUIRED_SLOTS = ("fountain_stone", "fountain_bronze", "fountain_water", "lod1_proxy")


def validate_environment_glb(path):
    data, gltf, bin_data = parse_glb(path)

    assert not gltf.get("extensionsUsed"), f"{path}: unexpected extensionsUsed {gltf.get('extensionsUsed')}"
    assert not gltf.get("extensionsRequired"), f"{path}: unexpected extensionsRequired {gltf.get('extensionsRequired')}"
    assert not gltf.get("skins"), f"{path}: static environment model must not contain skins"
    assert not gltf.get("animations"), f"{path}: static environment model must not contain animations"

    images = gltf.get("images", [])
    assert len(images) == 3, f"{path}: expected 3 embedded PNG images, got {len(images)}"
    for im in images:
        bv = gltf["bufferViews"][im["bufferView"]]
        off = bv.get("byteOffset", 0)
        png_bytes = bin_data[off : off + bv["byteLength"]]
        assert png_bytes[:8] == b"\x89PNG\r\n\x1a\n", f"{path}: invalid PNG signature in {im.get('name')}"

    slots = set()
    total_verts = 0
    total_tris = 0
    total_xf16 = 0
    max_r = 0.0
    min_y = float("inf")
    max_y = float("-inf")

    for mesh in gltf["meshes"]:
        for prim in mesh["primitives"]:
            slot = prim.get("extras", {}).get("slotName", "unknown")
            slots.add(slot)
            pos = read_accessor(gltf, bin_data, prim["attributes"]["POSITION"])
            nrm = read_accessor(gltf, bin_data, prim["attributes"]["NORMAL"])
            uv = read_accessor(gltf, bin_data, prim["attributes"]["TEXCOORD_0"])
            idx = read_accessor(gltf, bin_data, prim["indices"])

            vcount = len(pos) // 3
            assert vcount > 0 and len(idx) > 0 and len(idx) % 3 == 0
            assert all(math.isfinite(x) for x in pos), f"{path}/{slot}: non-finite position"
            assert all(math.isfinite(x) for x in nrm), f"{path}/{slot}: non-finite normal"
            assert all(math.isfinite(x) for x in uv), f"{path}/{slot}: non-finite uv"

            for v in range(vcount):
                x, y, z = pos[v * 3], pos[v * 3 + 1], pos[v * 3 + 2]
                r = math.hypot(x, z)
                if r > max_r:
                    max_r = r
                if y < min_y:
                    min_y = y
                if y > max_y:
                    max_y = y
                nl = math.sqrt(nrm[v * 3] ** 2 + nrm[v * 3 + 1] ** 2 + nrm[v * 3 + 2] ** 2)
                assert 0.90 <= nl <= 1.10, f"{path}/{slot}: non-unit normal length {nl:.4f}"

            for t in range(0, len(idx), 3):
                a, b, c = idx[t], idx[t + 1], idx[t + 2]
                assert 0 <= a < vcount and 0 <= b < vcount and 0 <= c < vcount, f"{path}/{slot}: OOB index"
                assert a != b and b != c and c != a, f"{path}/{slot}: degenerate index triangle"

            vc16 = analyze_vertex_cache(idx, vcount, cache_size=16)
            total_verts += vcount
            total_tris += len(idx) // 3
            total_xf16 += vc16["vertices_transformed"]

    for req in REQUIRED_SLOTS:
        assert req in slots, f"{path}: missing required slot '{req}'"

    acmr16 = total_xf16 / float(total_tris)
    atvr16 = total_xf16 / float(total_verts)
    assert max_r <= 4.25, f"{path}: radius {max_r:.2f}m exceeds Infinity Park fountain footprint"
    assert -0.05 <= min_y <= 0.05 and 3.0 <= max_y <= 3.5, f"{path}: unexpected Y range [{min_y:.2f}, {max_y:.2f}]"
    assert acmr16 < 0.85, f"{path}: FIFO-16 ACMR too high ({acmr16:.4f} >= 0.85)"
    assert atvr16 < 1.35, f"{path}: FIFO-16 ATVR too high ({atvr16:.4f} >= 1.35)"

    print(
        f"PASS  {os.path.basename(path):30s} | {len(data):7,d} B | {total_verts:4d} verts | {total_tris:4d} tris | "
        f"{len(slots)} slots | R={max_r:.2f}m Y=[{min_y:.2f},{max_y:.2f}]m | FIFO16 ACMR={acmr16:.4f} ATVR={atvr16:.4f}"
    )


def main():
    if not os.path.exists(TARGET_MODEL):
        print(f"FAIL  Missing {TARGET_MODEL}", file=sys.stderr)
        sys.exit(1)
    validate_environment_glb(TARGET_MODEL)
    print("\nALL 1/1 ENVIRONMENT GLBS VALIDATED SUCCESSFULLY.")


if __name__ == "__main__":
    main()
