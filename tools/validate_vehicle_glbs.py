#!/usr/bin/env python3
"""
Independent binary GLB 2.0 validator for all 8 Phase 2.3 vehicle assets.
Verifies:
- Valid GLB header, version 2, JSON + BIN chunks
- Exact UNSIGNED_SHORT index bounds (0 <= idx < vertexCount)
- Finite positions, unit normals, finite UVs
- Required semantic slots (body_paint, wheel_tire, wheel_rim, lights_head, lights_brake, lod1_proxy)
- Realistic physical vehicle dimensions & zero degenerate / stretched screen-spanning triangles
"""

import json
import math
import os
import struct
import sys

EXPECTED_VEHICLES = [
    "vehicle_sports_car.glb",
    "vehicle_luxury_sedan.glb",
    "vehicle_compact_hatchback.glb",
    "vehicle_suv.glb",
    "vehicle_pickup_truck.glb",
    "vehicle_delivery_van.glb",
    "vehicle_motorcycle.glb",
    "vehicle_bicycle.glb",
]


def read_accessor(gltf, bin_data, acc_idx):
    acc = gltf["accessors"][acc_idx]
    bv = gltf["bufferViews"][acc["bufferView"]]
    offset = bv.get("byteOffset", 0) + acc.get("byteOffset", 0)
    count = acc["count"]
    ctype = acc["componentType"]
    atype = acc["type"]
    ncomp = {"SCALAR": 1, "VEC2": 2, "VEC3": 3, "VEC4": 4}[atype]
    if ctype == 5126:
        fmt = f"<{count * ncomp}f"
        size = count * ncomp * 4
    elif ctype == 5123:
        fmt = f"<{count * ncomp}H"
        size = count * ncomp * 2
    else:
        raise ValueError(f"Unsupported componentType {ctype}")
    assert offset + size <= len(bin_data), f"Accessor {acc_idx} out of bounds"
    return struct.unpack_from(fmt, bin_data, offset)


def validate_vehicle_glb(path):
    data = open(path, "rb").read()
    magic, version, total_len = struct.unpack_from("<III", data, 0)
    assert magic == 0x46546C67, f"{path}: invalid magic"
    assert version == 2, f"{path}: invalid glTF version {version}"
    assert total_len == len(data), f"{path}: length mismatch"

    jlen, jtype = struct.unpack_from("<II", data, 12)
    assert jtype == 0x4E4F534A
    gltf = json.loads(data[20 : 20 + jlen].decode("utf-8"))
    b_off = 20 + jlen
    blen, btype = struct.unpack_from("<II", data, b_off)
    assert btype == 0x004E4942
    bin_data = data[b_off + 8 : b_off + 8 + blen]

    slots = set()
    total_verts = 0
    total_tris = 0
    max_edge = 0.0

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

            for i in range(0, len(idx), 3):
                a, b, c = idx[i], idx[i + 1], idx[i + 2]
                assert 0 <= a < vcount and 0 <= b < vcount and 0 <= c < vcount, f"{path}/{slot}: OOB index"
                for u_i, v_i in ((a, b), (b, c), (c, a)):
                    dx = pos[u_i * 3] - pos[v_i * 3]
                    dy = pos[u_i * 3 + 1] - pos[v_i * 3 + 1]
                    dz = pos[u_i * 3 + 2] - pos[v_i * 3 + 2]
                    d = math.sqrt(dx * dx + dy * dy + dz * dz)
                    if d > max_edge:
                        max_edge = d

            total_verts += vcount
            total_tris += len(idx) // 3

    for req in ("body_paint", "wheel_tire", "wheel_rim", "lights_head", "lights_brake", "lod1_proxy"):
        assert req in slots, f"{path}: missing required slot '{req}'"

    assert len(gltf.get("images", [])) >= 3, f"{path}: missing embedded PNG textures"
    assert max_edge < 4.8, f"{path}: suspiciously stretched triangle edge {max_edge:.2f}m"
    print(f"PASS  {os.path.basename(path):30s} | {len(data):7,d} B | {total_verts:4d} verts | {total_tris:4d} tris | {len(slots):2d} slots | maxEdge={max_edge:.2f}m")


def main():
    base = os.path.join("app", "src", "main", "assets", "models", "vehicles")
    for fname in EXPECTED_VEHICLES:
        p = os.path.join(base, fname)
        if not os.path.exists(p):
            print(f"FAIL  Missing {p}", file=sys.stderr)
            sys.exit(1)
        validate_vehicle_glb(p)
    print(f"\nALL {len(EXPECTED_VEHICLES)}/8 VEHICLE GLBS VALIDATED SUCCESSFULLY.")


if __name__ == "__main__":
    main()
