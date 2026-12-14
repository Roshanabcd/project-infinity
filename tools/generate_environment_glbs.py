#!/usr/bin/env python3
"""
Project Infinity: Open World — Original Static 3D Environment GLB Generator (Phase 3.3.4-O1).

Generates the unoptimized reference static 3D environment model:
  - tools/source_models/env_infinity_fountain_unoptimized.glb
    (Infinity Park Monumental Stone Fountain, placed at (-40.0, 0.20, -40.0) in Sunset District)

Design:
- 100% original procedural architectural geometry matching the exact Infinity Park fountain
  footprint (radius <= 4.15m, height 3.30m directly beneath the animated `fountain_jet` spray).
- Welded multi-ring lathe surfaces (stepped stone plinth, molded circular basin, fluted central
  column, lower & upper scalloped stone bowls, curved bronze spout arches, lotus finial spire,
  subdivided concentric basin water surfaces, and lightweight `lod1_proxy`).
- 3 embedded procedural RGBA8 PNG textures (carved travertine stone, patinated bronze, sunlit
  turquoise water caustics) and 3 PBR materials.
- Strictly standard glTF 2.0 / GLB with 32-bit FLOAT attributes and UNSIGNED_SHORT indices
  (zero extensions) so both unoptimized and MeshOptimizer-optimized variants load identically
  through the existing pure-Kotlin `GltfLoader` + `GltfGpuCache`.
"""

import json
import math
import os
import struct
import zlib


def encode_png_rgba(width, height, rgba_bytes):
    def chunk(tag, data):
        crc = zlib.crc32(tag + data) & 0xFFFFFFFF
        return struct.pack(">I", len(data)) + tag + data + struct.pack(">I", crc)

    raw = bytearray()
    row_stride = width * 4
    for y in range(height):
        raw.append(0)
        start = y * row_stride
        raw.extend(rgba_bytes[start : start + row_stride])

    ihdr = struct.pack(">IIBBBBB", width, height, 8, 6, 0, 0, 0)
    idat = zlib.compress(bytes(raw), level=6)
    return b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", ihdr) + chunk(b"IDAT", idat) + chunk(b"IEND", b"")


def clamp255(v):
    iv = int(round(v))
    return 0 if iv < 0 else (255 if iv > 255 else iv)


def make_travertine_texture(size=128):
    """Warm carved travertine limestone texture with subtle ashlar joints and mineral veining."""
    buf = bytearray(size * size * 4)
    for y in range(size):
        fy = y / float(size)
        for x in range(size):
            fx = x / float(size)
            vein = math.sin(fx * math.pi * 6.0 + math.sin(fy * math.pi * 4.0) * 1.4) * 7.0
            grain = (((x * 374761393) ^ (y * 668265263)) & 0xFF) / 255.0 * 10.0 - 5.0
            mortar = -18.0 if (y % 32 == 0 or ((x + (y // 32) * 16) % 32 == 0)) else 0.0
            r = clamp255(222 + vein + grain + mortar)
            g = clamp255(214 + vein * 0.9 + grain + mortar)
            b = clamp255(198 + vein * 0.7 + grain + mortar)
            i = (y * size + x) * 4
            buf[i] = r
            buf[i + 1] = g
            buf[i + 2] = b
            buf[i + 3] = 255
    return encode_png_rgba(size, size, buf)


def make_bronze_texture(size=128):
    """Patinated architectural bronze with subtle warm metallic sheen and verdigris micro-speckle."""
    buf = bytearray(size * size * 4)
    for y in range(size):
        for x in range(size):
            h = ((x * 73856093) ^ (y * 19349663)) & 0xFF
            brush = math.sin((y / float(size)) * math.pi * 24.0) * 6.0
            patina = 1.0 if (h > 224) else 0.0
            r = clamp255(132 + brush - patina * 34 + (h % 9))
            g = clamp255(108 + brush + patina * 22 + (h % 7))
            b = clamp255(74 + brush + patina * 28 + (h % 5))
            i = (y * size + x) * 4
            buf[i] = r
            buf[i + 1] = g
            buf[i + 2] = b
            buf[i + 3] = 255
    return encode_png_rgba(size, size, buf)


def make_water_caustic_texture(size=128):
    """Sunlit turquoise fountain basin water with soft caustic ripple rings."""
    buf = bytearray(size * size * 4)
    for y in range(size):
        fy = y / float(size)
        for x in range(size):
            fx = x / float(size)
            c1 = math.sin((fx * 4.0 + fy * 3.0) * math.pi * 2.0)
            c2 = math.cos((fx * 3.0 - fy * 5.0) * math.pi * 2.0)
            caustic = max(0.0, (c1 * c2)) ** 2 * 48.0
            r = clamp255(68 + caustic * 0.85)
            g = clamp255(184 + caustic * 0.90)
            b = clamp255(214 + caustic * 0.70)
            i = (y * size + x) * 4
            buf[i] = r
            buf[i + 1] = g
            buf[i + 2] = b
            buf[i + 3] = 255
    return encode_png_rgba(size, size, buf)


class MeshBuf:
    """Indexed static triangle mesh accumulator (POSITION, NORMAL, TEXCOORD_0)."""

    def __init__(self):
        self.pos = []
        self.norm = []
        self.uv = []
        self.idx = []

    def vertex_count(self):
        return len(self.pos) // 3

    def add_vert(self, x, y, z, nx, ny, nz, u, v):
        length = math.sqrt(nx * nx + ny * ny + nz * nz)
        if length > 1e-6:
            nx, ny, nz = nx / length, ny / length, nz / length
        else:
            nx, ny, nz = 0.0, 1.0, 0.0
        idx = self.vertex_count()
        self.pos.extend((float(x), float(y), float(z)))
        self.norm.extend((float(nx), float(ny), float(nz)))
        self.uv.extend((float(u), float(v)))
        return idx

    def add_tri(self, a, b, c):
        if a != b and b != c and c != a:
            self.idx.extend((a, b, c))

    def add_quad(self, a, b, c, d):
        self.add_tri(a, b, c)
        self.add_tri(a, c, d)

    def add_lathe(self, profile, segments=32, v_tile=1.0, u_tile=2.0, flute_amp=0.0, flute_freq=16, flip=False):
        """
        Revolves a 2D (radius, y) profile around the +Y axis into a welded indexed grid.
        `profile` is ordered from bottom to top or outer to inner; outward normals are
        computed smoothly from the profile tangent.
        """
        n_rings = len(profile)
        assert n_rings >= 2 and segments >= 6

        # Compute cumulative arc length for clean V texture coordinates
        arc = [0.0]
        for r_i in range(1, n_rings):
            dr = profile[r_i][0] - profile[r_i - 1][0]
            dy = profile[r_i][1] - profile[r_i - 1][1]
            arc.append(arc[-1] + math.sqrt(dr * dr + dy * dy))
        total_arc = max(arc[-1], 1e-5)

        # Compute smooth 2D outward normals along the profile (nr, ny)
        prof_normals = []
        for r_i in range(n_rings):
            i0 = max(0, r_i - 1)
            i1 = min(n_rings - 1, r_i + 1)
            dr = profile[i1][0] - profile[i0][0]
            dy = profile[i1][1] - profile[i0][1]
            # Outward normal for bottom-to-top CCW profile: (+dy, -dr)
            nr, ny = dy, -dr
            if flip:
                nr, ny = -nr, -ny
            ln = math.sqrt(nr * nr + ny * ny)
            if ln > 1e-6:
                nr, ny = nr / ln, ny / ln
            else:
                nr, ny = 1.0, 0.0
            prof_normals.append((nr, ny))

        ring_stride = segments + 1
        base = self.vertex_count()

        for r_i, (rad, y) in enumerate(profile):
            nr, ny = prof_normals[r_i]
            v_coord = (arc[r_i] / total_arc) * v_tile
            for s in range(ring_stride):
                t = s / float(segments)
                ang = t * math.pi * 2.0
                ca = math.cos(ang)
                sa = math.sin(ang)
                eff_r = rad
                if flute_amp != 0.0 and rad > 0.15:
                    eff_r = rad + flute_amp * math.cos(ang * flute_freq)
                x = eff_r * ca
                z = eff_r * sa
                nx = nr * ca
                nz = nr * sa
                self.add_vert(x, y, z, nx, ny, nz, t * u_tile, v_coord)

        for r_i in range(n_rings - 1):
            row0 = base + r_i * ring_stride
            row1 = row0 + ring_stride
            for s in range(segments):
                a = row0 + s
                b = row0 + s + 1
                c = row1 + s + 1
                d = row1 + s
                if flip:
                    self.add_quad(a, d, c, b)
                else:
                    self.add_quad(a, b, c, d)

    def add_radial_disc(self, radius, y, segments=32, rings=6, uv_scale=2.0):
        """Welded concentric circular water/cap disc facing +Y with a single center apex (zero degenerate tris)."""
        center_idx = self.add_vert(0.0, y, 0.0, 0.0, 1.0, 0.0, 0.5 * uv_scale, 0.5 * uv_scale)
        base = self.vertex_count()
        stride = segments + 1
        for r_i in range(1, rings + 1):
            frac = r_i / float(rings)
            rad = frac * radius
            for s in range(stride):
                ang = (s / float(segments)) * math.pi * 2.0
                ca = math.cos(ang)
                sa = math.sin(ang)
                x = rad * ca
                z = rad * sa
                u = (0.5 + 0.5 * (x / max(radius, 1e-4))) * uv_scale
                v = (0.5 + 0.5 * (z / max(radius, 1e-4))) * uv_scale
                self.add_vert(x, y, z, 0.0, 1.0, 0.0, u, v)

        # Inner fan connecting single center apex to first ring (CCW viewed from +Y)
        for s in range(segments):
            self.add_tri(center_idx, base + s + 1, base + s)

        # Concentric quad rings from ring 1..rings
        for r_i in range(rings - 1):
            row0 = base + r_i * stride
            row1 = row0 + stride
            for s in range(segments):
                a = row0 + s
                b = row0 + s + 1
                c = row1 + s + 1
                d = row1 + s
                self.add_quad(a, d, c, b)

    def add_curved_tube(self, centerline_pts, radii, radial_segs=14):
        """Sweeps a smooth welded tubular arch/spout along a 3D centerline."""
        n_pts = len(centerline_pts)
        assert n_pts >= 2 and len(radii) == n_pts
        stride = radial_segs + 1
        base = self.vertex_count()

        for i in range(n_pts):
            p = centerline_pts[i]
            p_prev = centerline_pts[max(0, i - 1)]
            p_next = centerline_pts[min(n_pts - 1, i + 1)]
            tx = p_next[0] - p_prev[0]
            ty = p_next[1] - p_prev[1]
            tz = p_next[2] - p_prev[2]
            tl = max(math.sqrt(tx * tx + ty * ty + tz * tz), 1e-6)
            tx, ty, tz = tx / tl, ty / tl, tz / tl

            # Construct stable orthonormal frame (N, B) perpendicular to tangent T
            up = (0.0, 1.0, 0.0) if abs(ty) < 0.92 else (1.0, 0.0, 0.0)
            bx = ty * up[2] - tz * up[1]
            by = tz * up[0] - tx * up[2]
            bz = tx * up[1] - ty * up[0]
            bl = max(math.sqrt(bx * bx + by * by + bz * bz), 1e-6)
            bx, by, bz = bx / bl, by / bl, bz / bl

            nx_f = by * tz - bz * ty
            ny_f = bz * tx - bx * tz
            nz_f = bx * ty - by * tx

            r = radii[i]
            v_coord = i / float(n_pts - 1)
            for s in range(stride):
                ang = (s / float(radial_segs)) * math.pi * 2.0
                ca = math.cos(ang)
                sa = math.sin(ang)
                dx = nx_f * ca + bx * sa
                dy = ny_f * ca + by * sa
                dz = nz_f * ca + bz * sa
                self.add_vert(
                    p[0] + dx * r, p[1] + dy * r, p[2] + dz * r,
                    dx, dy, dz,
                    s / float(radial_segs), v_coord,
                )

        for i in range(n_pts - 1):
            row0 = base + i * stride
            row1 = row0 + stride
            for s in range(radial_segs):
                a = row0 + s
                b = row0 + s + 1
                c = row1 + s + 1
                d = row1 + s
                self.add_quad(a, b, c, d)

    def add_box(self, cx, cy, cz, sx, sy, sz, rot_y=0.0):
        """Adds an oriented chamfered architectural block."""
        hx, hy, hz = sx * 0.5, sy * 0.5, sz * 0.5
        ca, sa = math.cos(rot_y), math.sin(rot_y)
        faces = [
            ((0, 0, 1), [(-hx, -hy, hz), (hx, -hy, hz), (hx, hy, hz), (-hx, hy, hz)]),
            ((0, 0, -1), [(hx, -hy, -hz), (-hx, -hy, -hz), (-hx, hy, -hz), (hx, hy, -hz)]),
            ((1, 0, 0), [(hx, -hy, hz), (hx, -hy, -hz), (hx, hy, -hz), (hx, hy, hz)]),
            ((-1, 0, 0), [(-hx, -hy, -hz), (-hx, -hy, hz), (-hx, hy, hz), (-hx, hy, -hz)]),
            ((0, 1, 0), [(-hx, hy, hz), (hx, hy, hz), (hx, hy, -hz), (-hx, hy, -hz)]),
            ((0, -1, 0), [(-hx, -hy, -hz), (hx, -hy, -hz), (hx, -hy, hz), (-hx, -hy, hz)]),
        ]
        uvs = [(0.0, 1.0), (1.0, 1.0), (1.0, 0.0), (0.0, 0.0)]
        for (nx, ny, nz), corners in faces:
            rnx = nx * ca + nz * sa
            rnz = -nx * sa + nz * ca
            base = self.vertex_count()
            for (lx, ly, lz), (u, v) in zip(corners, uvs):
                wx = cx + lx * ca + lz * sa
                wy = cy + ly
                wz = cz - lx * sa + lz * ca
                self.add_vert(wx, wy, wz, rnx, ny, rnz, u, v)
            self.add_quad(base, base + 1, base + 2, base + 3)


def build_infinity_park_fountain():
    """
    Constructs the Infinity Park Monumental Stone Fountain (local Y=0 on plaza deck 0.20m).
    Dimensions strictly match the existing Infinity Park solid collider (radius <= 4.15m,
    height 3.32m beneath the animated fountain_jet at Y=3.35m).
    """
    stone = MeshBuf()
    bronze = MeshBuf()
    water = MeshBuf()
    lod1 = MeshBuf()

    # 1. Main Stepped Plinth & Molded Outer Stone Basin (40 circumferential segments -> real cache reuse!)
    outer_basin_profile = [
        (4.15, 0.00),
        (4.15, 0.14),
        (3.96, 0.18),
        (3.96, 0.30),
        (3.84, 0.34),
        (3.82, 0.62),
        (3.94, 0.72),
        (3.96, 0.80),
        (3.86, 0.86),
        (3.64, 0.86),
        (3.56, 0.80),
        (3.54, 0.42),
        (3.40, 0.34),
        (0.95, 0.34),
    ]
    stone.add_lathe(outer_basin_profile, segments=40, v_tile=2.0, u_tile=6.0)

    # 2. Central Fluted Stone Pedestal + Lower & Upper Sculpted Water Bowls (36 segments)
    pedestal_and_bowls_profile = [
        (1.02, 0.34),
        (1.06, 0.50),
        (0.92, 0.64),
        (0.84, 0.82),
        (0.76, 1.05),
        (0.72, 1.32),
        (0.80, 1.50),
        (1.18, 1.62),
        (1.62, 1.78),
        (1.86, 1.94),
        (1.92, 2.04),
        (1.82, 2.10),
        (1.68, 2.08),
        (1.56, 1.92),
        (1.12, 1.82),
        (0.68, 1.80),
        (0.56, 1.96),
        (0.52, 2.18),
        (0.58, 2.34),
        (0.86, 2.46),
        (1.10, 2.60),
        (1.14, 2.69),
        (1.04, 2.74),
        (0.94, 2.71),
        (0.82, 2.58),
        (0.46, 2.52),
        (0.36, 2.68),
        (0.32, 2.82),
    ]
    stone.add_lathe(pedestal_and_bowls_profile, segments=36, v_tile=3.0, u_tile=4.0, flute_amp=0.025, flute_freq=18)

    # 3. 8 Carved Stone Coping Piers around the outer rim
    for i in range(8):
        ang = (i / 8.0) * math.pi * 2.0
        px = math.cos(ang) * 3.76
        pz = math.sin(ang) * 3.76
        stone.add_box(px, 0.90, pz, 0.44, 0.16, 0.44, rot_y=-ang)

    # 4. Sculpted Patinated Bronze Spire & Lotus Finial (28 segments)
    bronze_finial_profile = [
        (0.34, 2.80),
        (0.38, 2.86),
        (0.28, 2.94),
        (0.22, 3.04),
        (0.26, 3.12),
        (0.18, 3.20),
        (0.10, 3.28),
        (0.03, 3.33),
    ]
    bronze.add_lathe(bronze_finial_profile, segments=28, v_tile=1.5, u_tile=2.0)

    # Decorative bronze rim accent bands on pedestal & upper bowl
    bronze.add_lathe([(0.82, 0.78), (0.86, 0.82), (0.86, 0.88), (0.80, 0.91)], segments=32, v_tile=0.5, u_tile=4.0)
    bronze.add_lathe([(1.88, 1.98), (1.94, 2.02), (1.94, 2.07), (1.86, 2.10)], segments=36, v_tile=0.5, u_tile=6.0)

    # 4 Curved Bronze Spout Arches radiating from the central pedestal
    for k in range(4):
        ang = (k / 4.0) * math.pi * 2.0 + math.pi * 0.25
        ca, sa = math.cos(ang), math.sin(ang)
        pts = []
        rads = []
        steps = 10
        for s in range(steps):
            t = s / float(steps - 1)
            dist = 0.72 + t * 0.76
            y = 1.44 + math.sin(t * math.pi) * 0.26 - t * 0.28
            pts.append((ca * dist, y, sa * dist))
            rads.append(0.068 * (1.0 - 0.35 * t))
        bronze.add_curved_tube(pts, rads, radial_segs=14)

    # 5. Three Concentric Subdivided Basin Water Surfaces
    water.add_radial_disc(radius=3.54, y=0.72, segments=36, rings=7, uv_scale=3.0)
    water.add_radial_disc(radius=1.62, y=2.01, segments=28, rings=4, uv_scale=2.0)
    water.add_radial_disc(radius=0.92, y=2.66, segments=24, rings=3, uv_scale=1.5)

    # 6. Lightweight Distant LOD1 Proxy Silhouette (~160 tris)
    lod1.add_lathe([(4.05, 0.0), (4.00, 0.84), (3.55, 0.84), (0.90, 0.72)], segments=14, v_tile=1.0, u_tile=2.0)
    lod1.add_lathe([(0.92, 0.34), (0.76, 1.55), (1.88, 2.04), (0.58, 2.00), (1.10, 2.68), (0.30, 2.82), (0.04, 3.32)], segments=12, v_tile=2.0, u_tile=2.0)

    return [
        ("fountain_stone", stone, 0),
        ("fountain_bronze", bronze, 1),
        ("fountain_water", water, 2),
        ("lod1_proxy", lod1, 0),
    ]


def export_environment_glb(output_path, prim_entries):
    stone_png = make_travertine_texture()
    bronze_png = make_bronze_texture()
    water_png = make_water_caustic_texture()

    bin_buf = bytearray()
    buffer_views = []
    accessors = []

    def append_bytes(data, target=None):
        while len(bin_buf) % 4 != 0:
            bin_buf.append(0)
        offset = len(bin_buf)
        bin_buf.extend(data)
        bv = {"buffer": 0, "byteOffset": offset, "byteLength": len(data)}
        if target is not None:
            bv["target"] = target
        bv_idx = len(buffer_views)
        buffer_views.append(bv)
        return bv_idx

    img_bvs = [
        append_bytes(stone_png),
        append_bytes(bronze_png),
        append_bytes(water_png),
    ]
    images = [
        {"name": "fountain_travertine", "mimeType": "image/png", "bufferView": img_bvs[0]},
        {"name": "fountain_bronze", "mimeType": "image/png", "bufferView": img_bvs[1]},
        {"name": "fountain_water", "mimeType": "image/png", "bufferView": img_bvs[2]},
    ]
    textures = [
        {"source": 0},
        {"source": 1},
        {"source": 2},
    ]

    materials = [
        {
            "name": "carved_travertine_stone",
            "pbrMetallicRoughness": {
                "baseColorFactor": [0.92, 0.90, 0.86, 1.0],
                "baseColorTexture": {"index": 0},
                "metallicFactor": 0.02,
                "roughnessFactor": 0.72,
            },
        },
        {
            "name": "weathered_bronze",
            "pbrMetallicRoughness": {
                "baseColorFactor": [0.78, 0.68, 0.52, 1.0],
                "baseColorTexture": {"index": 1},
                "metallicFactor": 0.78,
                "roughnessFactor": 0.34,
            },
        },
        {
            "name": "fountain_basin_water",
            "pbrMetallicRoughness": {
                "baseColorFactor": [0.42, 0.88, 0.96, 1.0],
                "baseColorTexture": {"index": 2},
                "metallicFactor": 0.08,
                "roughnessFactor": 0.12,
            },
            "emissiveFactor": [0.06, 0.18, 0.22],
        },
    ]

    gltf_prims = []
    for slot_name, mesh_buf, mat_idx in prim_entries:
        vcount = mesh_buf.vertex_count()
        assert vcount > 0 and len(mesh_buf.idx) > 0 and len(mesh_buf.idx) % 3 == 0
        assert vcount < 65535, f"Slot {slot_name} exceeds uint16 vertex limit ({vcount})"

        xs = mesh_buf.pos[0::3]
        ys = mesh_buf.pos[1::3]
        zs = mesh_buf.pos[2::3]
        p_min = [min(xs), min(ys), min(zs)]
        p_max = [max(xs), max(ys), max(zs)]

        pos_bv = append_bytes(struct.pack(f"<{len(mesh_buf.pos)}f", *mesh_buf.pos), target=34962)
        pos_acc = len(accessors)
        accessors.append({
            "bufferView": pos_bv, "componentType": 5126, "count": vcount,
            "type": "VEC3", "min": p_min, "max": p_max,
        })

        nrm_bv = append_bytes(struct.pack(f"<{len(mesh_buf.norm)}f", *mesh_buf.norm), target=34962)
        nrm_acc = len(accessors)
        accessors.append({
            "bufferView": nrm_bv, "componentType": 5126, "count": vcount, "type": "VEC3",
        })

        uv_bv = append_bytes(struct.pack(f"<{len(mesh_buf.uv)}f", *mesh_buf.uv), target=34962)
        uv_acc = len(accessors)
        accessors.append({
            "bufferView": uv_bv, "componentType": 5126, "count": vcount, "type": "VEC2",
        })

        idx_bv = append_bytes(struct.pack(f"<{len(mesh_buf.idx)}H", *mesh_buf.idx), target=34963)
        idx_acc = len(accessors)
        accessors.append({
            "bufferView": idx_bv, "componentType": 5123, "count": len(mesh_buf.idx), "type": "SCALAR",
        })

        gltf_prims.append({
            "attributes": {
                "POSITION": pos_acc,
                "NORMAL": nrm_acc,
                "TEXCOORD_0": uv_acc,
            },
            "indices": idx_acc,
            "material": mat_idx,
            "extras": {"slotName": slot_name},
        })

    while len(bin_buf) % 4 != 0:
        bin_buf.append(0)

    gltf_json = {
        "asset": {
            "version": "2.0",
            "generator": "Project Infinity Environment GLB Generator (Phase 3.3.4-O1)",
        },
        "scene": 0,
        "scenes": [{"nodes": [0]}],
        "nodes": [{"name": "env_infinity_fountain", "mesh": 0}],
        "meshes": [{"name": "env_infinity_fountain_mesh", "primitives": gltf_prims}],
        "materials": materials,
        "textures": textures,
        "images": images,
        "accessors": accessors,
        "bufferViews": buffer_views,
        "buffers": [{"byteLength": len(bin_buf)}],
    }

    json_bytes = json.dumps(gltf_json, separators=(",", ":")).encode("utf-8")
    while len(json_bytes) % 4 != 0:
        json_bytes += b" "

    total_len = 12 + 8 + len(json_bytes) + 8 + len(bin_buf)
    header = struct.pack("<III", 0x46546C67, 2, total_len)
    chunk_json = struct.pack("<II", len(json_bytes), 0x4E4F534A) + json_bytes
    chunk_bin = struct.pack("<II", len(bin_buf), 0x004E4942) + bytes(bin_buf)

    os.makedirs(os.path.dirname(output_path), exist_ok=True)
    with open(output_path, "wb") as f:
        f.write(header)
        f.write(chunk_json)
        f.write(chunk_bin)


def main():
    out_path = os.path.join("tools", "source_models", "env_infinity_fountain_unoptimized.glb")
    prims = build_infinity_park_fountain()
    export_environment_glb(out_path, prims)
    total_v = sum(m.vertex_count() for _, m, _ in prims)
    total_t = sum(len(m.idx) // 3 for _, m, _ in prims)
    print(f"Generated unoptimized source GLB: {out_path} ({os.path.getsize(out_path):,} bytes, {total_v} verts, {total_t} tris)")


if __name__ == "__main__":
    main()
