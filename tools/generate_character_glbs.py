#!/usr/bin/env python3
"""
Project Infinity: Open World — Original glTF 2.0 (.glb) Sculpted Humanoid Asset Generator (Phase 2.1-R1).

Generates 100% original, legally owned, spec-compliant binary glTF 2.0 (.glb) humanoid
character models (`character_male.glb` and `character_female.glb`) containing:
- Anatomically contoured, smooth-shaded organic meshes:
  * Sculpted head, brow ridge, eye sockets, nose bridge/tip, cheekbones, jawline, lips, ears & neck
  * Tailored anatomical jacket/torso with V-taper (male) / waist-hip contour (female), chest/back
    sculpting, collar & layered cuffs
  * Contoured arms (deltoids, biceps, elbows, forearms) & realistic hands (wrist, palm, curled fingers, thumb)
  * Contoured pelvis & trousers (quads, knees, calves, cuffs)
  * Sculpted athletic sneakers (flat sole flush at Y = 0.000m, midsole, toe box, tongue, heel counter)
  * 3 sculpted 3D hairstyles (Textured Short Fade, Layered Swept Wave, High Ponytail with hairband)
- 20-bone humanoid skeletal hierarchy with exact inverse bind matrices and normalized multi-bone skin weights.
- Embedded RGBA PNG diffuse/face (512x512), fabric/denim/sneaker/hair (256x256) textures and normal maps.
- 17 embedded glTF 2.0 skeletal animation clips (translation + quaternion rotation keyframes).
"""

import json
import math
import os
import struct
import zlib

# ==============================================================================
# Minimal Pure-Python PNG Encoder (RGBA8, zero external dependencies)
# ==============================================================================

def encode_png_rgba(width, height, rgba_bytes):
    def chunk(tag, data):
        crc = zlib.crc32(tag + data) & 0xFFFFFFFF
        return struct.pack(">I", len(data)) + tag + data + struct.pack(">I", crc)

    raw = bytearray()
    row_stride = width * 4
    for y in range(height):
        raw.append(0)  # filter type 0 (None)
        start = y * row_stride
        raw.extend(rgba_bytes[start : start + row_stride])

    ihdr = struct.pack(">IIBBBBB", width, height, 8, 6, 0, 0, 0)
    idat = zlib.compress(bytes(raw), level=6)
    return b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", ihdr) + chunk(b"IDAT", idat) + chunk(b"IEND", b"")


def clamp01(v):
    return 0.0 if v < 0.0 else (1.0 if v > 1.0 else v)


def clamp255(v):
    iv = int(round(v))
    return 0 if iv < 0 else (255 if iv > 255 else iv)


def smoothstep(edge0, edge1, x):
    t = clamp01((x - edge0) / max(1e-6, edge1 - edge0))
    return t * t * (3.0 - 2.0 * t)


# ==============================================================================
# Procedural Embedded PBR Texture Generators (Face/Skin 512, Cloth/Shoe 256, Normal 128)
# ==============================================================================

def make_face_skin_texture(is_female=False, size=512):
    """
    UV layout for sculpted head+neck:
      u in [0, 1] wraps horizontally around head; u = 0.50 is exact front center (+Z).
      v in [0, 1] runs from top of head (v=0) to base of neck (v=1).
    Alpha channel encodes skin-tint mask (loaded with inPremultiplied=false on Android!):
      alpha = 255 -> pure skin (multiplied by user's selected skin tone in shader)
      alpha = 0   -> un-tinted facial features (white sclera, colored iris, dark pupil, eyebrows, lashes)
      alpha = 145..185 -> partially skin-blended features (natural lips)
    """
    buf = bytearray(size * size * 4)
    inv_sz = 1.0 / float(size - 1)

    for y in range(size):
        v = y * inv_sz
        neck_shade = smoothstep(0.75, 0.94, v) * 26.0
        chin_under = math.exp(-((v - 0.76) / 0.045) ** 2) * 18.0
        forehead_hl = math.exp(-((v - 0.32) / 0.07) ** 2) * 8.0

        for x in range(size):
            u = x * inv_sz
            du = u - 0.50
            abs_du = abs(du)

            # Base neutral light skin canvas (shader multiplies by chosen skin tone)
            r, g, b, a = 249.0, 244.0, 239.0, 255.0

            # Subtle organic ambient occlusion around neck, under chin & temples
            front_w = math.exp(-(abs_du / 0.24) ** 2)
            r += forehead_hl * front_w - neck_shade - chin_under * front_w
            g += forehead_hl * 0.95 * front_w - neck_shade * 1.05 - chin_under * 1.08 * front_w
            b += forehead_hl * 0.90 * front_w - neck_shade * 1.08 - chin_under * 1.12 * front_w

            # Subtle male light jawline/beard shadow
            if not is_female and 0.59 < v < 0.75 and abs_du < 0.13:
                jaw_m = smoothstep(0.59, 0.64, v) * (1.0 - smoothstep(0.70, 0.75, v)) * (1.0 - smoothstep(0.08, 0.13, abs_du))
                r -= jaw_m * 11.0
                g -= jaw_m * 12.0
                b -= jaw_m * 11.0

            # Eyes (centered at du = +-0.064, v = 0.460 — right at vertical center of head)
            for eye_sign in (-1.0, 1.0):
                ecx = eye_sign * 0.064
                ex = (du - ecx) / 0.032
                ey = (v - 0.460) / (0.0195 if is_female else 0.0175)
                ey_almond = ey - eye_sign * ex * 0.11
                ed = math.sqrt(ex * ex + ey_almond * ey_almond)

                if ed < 2.0:
                    sock = (1.0 - smoothstep(0.85, 2.0, ed)) * 18.0
                    r -= sock
                    g -= sock * 1.10
                    b -= sock * 1.15

                # Upper eyelid crease
                cx_lid = (du - ecx) / 0.037
                cy_lid = (v - (0.433 + 0.004 * cx_lid * cx_lid)) / 0.0042
                if cx_lid * cx_lid + cy_lid * cy_lid < 1.0:
                    w = (1.0 - (cx_lid * cx_lid + cy_lid * cy_lid)) * 32.0
                    r -= w
                    g -= w * 1.1
                    b -= w * 1.15

                if ed < 1.0:
                    sclera_ao = smoothstep(0.55, 1.0, ed) * 28.0 + smoothstep(-0.2, -1.0, ey_almond) * 34.0
                    r = 245.0 - sclera_ao
                    g = 245.0 - sclera_ao * 1.04
                    b = 248.0 - sclera_ao * 0.96
                    a = 0.0

                    # Iris
                    ix = (du - (ecx - eye_sign * 0.001)) / 0.0145
                    iy = (v - 0.461) / 0.0155
                    idist = math.sqrt(ix * ix + iy * iy)
                    if idist < 1.0:
                        angle_ir = math.atan2(iy, ix)
                        fibers = 0.5 + 0.5 * math.sin(angle_ir * 18.0)
                        limbal = smoothstep(0.75, 1.0, idist)
                        if is_female:
                            ir_r = 76.0 + fibers * 22.0 - limbal * 48.0
                            ir_g = 114.0 + fibers * 24.0 - limbal * 64.0
                            ir_b = 88.0 + fibers * 16.0 - limbal * 50.0
                        else:
                            ir_r = 108.0 + fibers * 26.0 - limbal * 62.0
                            ir_g = 76.0 + fibers * 20.0 - limbal * 46.0
                            ir_b = 50.0 + fibers * 12.0 - limbal * 32.0
                        r, g, b, a = ir_r, ir_g, ir_b, 0.0

                        if idist < 0.43:
                            r, g, b, a = 14.0, 14.0, 18.0, 0.0

                        hx1 = (du - (ecx - 0.0045)) / 0.0040
                        hy1 = (v - 0.454) / 0.0040
                        hx2 = (du - (ecx + 0.005)) / 0.0020
                        hy2 = (v - 0.467) / 0.0020
                        if hx1 * hx1 + hy1 * hy1 < 1.0 or hx2 * hx2 + hy2 * hy2 < 1.0:
                            r, g, b, a = 254.0, 254.0, 255.0, 0.0

                # Upper lash line
                lx = (du - ecx) / 0.035
                ly = (v - (0.443 + 0.0065 * lx * lx)) / (0.0066 if is_female else 0.0050)
                ld = lx * lx + ly * ly
                if ld < 1.0:
                    w = 1.0 - smoothstep(0.40, 1.0, ld)
                    r = r * (1.0 - w) + 22.0 * w
                    g = g * (1.0 - w) + 18.0 * w
                    b = b * (1.0 - w) + 18.0 * w
                    a = a * (1.0 - w) + 0.0 * w

                # Sculpted arched eyebrows
                bx = (du - eye_sign * 0.066) / 0.041
                arch = -0.008 * math.cos(clamp01(abs(bx)) * math.pi * 0.55)
                by = (v - (0.409 + arch)) / (0.0062 if is_female else 0.0092)
                bdist = bx * bx + by * by
                if bdist < 1.0:
                    w = 1.0 - smoothstep(0.45, 1.0, bdist)
                    r = r * (1.0 - w) + 40.0 * w
                    g = g * (1.0 - w) + 30.0 * w
                    b = b * (1.0 - w) + 24.0 * w
                    a = a * (1.0 - w) + 0.0 * w

            # Nose bridge highlight & subtle side shadows
            nx = abs_du / 0.015
            ny = (v - 0.525) / 0.052
            if nx < 1.4 and abs(ny) < 1.2:
                ridge = (1.0 - smoothstep(0.0, 1.0, nx)) * (1.0 - smoothstep(0.0, 1.0, abs(ny)))
                r = min(255.0, r + ridge * 15.0)
                g = min(255.0, g + ridge * 13.0)
                b = min(255.0, b + ridge * 11.0)
            if 0.012 < abs_du < 0.032 and abs(ny) < 1.1:
                side_n = (1.0 - abs(abs_du - 0.022) / 0.010) * (1.0 - smoothstep(0.0, 1.0, abs(ny)))
                if side_n > 0.0:
                    r -= side_n * 15.0
                    g -= side_n * 16.0
                    b -= side_n * 17.0

            # Nostrils & subtle under-nose shadow
            un_x = abs_du / 0.024
            un_y = (v - 0.578) / 0.010
            if un_x * un_x + un_y * un_y < 1.0:
                un_w = (1.0 - (un_x * un_x + un_y * un_y)) * 22.0
                r -= un_w; g -= un_w * 1.1; b -= un_w * 1.15
            for ns in (-1.0, 1.0):
                nstx = (du - ns * 0.013) / 0.0075
                nsty = (v - 0.573) / 0.0052
                nd = nstx * nstx + nsty * nsty
                if nd < 1.0:
                    w = (1.0 - nd) * 58.0
                    r -= w
                    g -= w * 1.15
                    b -= w * 1.20

            # Sculpted natural lips with cupid's bow (wider, well-proportioned mouth)
            mx = abs_du / (0.044 if is_female else 0.048)
            my = (v - 0.638) / (0.0175 if is_female else 0.0145)
            cupid = 0.24 * math.cos(min(1.0, mx) * math.pi)
            md = mx * mx + (my + cupid * 0.14) ** 2
            if md < 1.0:
                w = 1.0 - smoothstep(0.45, 1.0, md)
                lip_r = 212.0 if is_female else 192.0
                lip_g = 112.0 if is_female else 126.0
                lip_b = 118.0 if is_female else 122.0
                if my > 0.15 and mx < 0.65:
                    hl = (1.0 - mx / 0.65) * 20.0
                    lip_r = min(255.0, lip_r + hl)
                    lip_g = min(255.0, lip_g + hl * 0.85)
                    lip_b = min(255.0, lip_b + hl * 0.85)
                r = r * (1.0 - w) + lip_r * w
                g = g * (1.0 - w) + lip_g * w
                b = b * (1.0 - w) + lip_b * w
                a = a * (1.0 - w) + (130.0 if is_female else 155.0) * w
                if abs(v - 0.637) < 0.0028 and mx < 0.90:
                    r *= 0.58
                    g *= 0.54
                    b *= 0.54

            # Soft cheekbone warmth
            for cs in (-1.0, 1.0):
                cx = (du - cs * 0.088) / 0.050
                cy = (v - 0.552) / 0.042
                cd = cx * cx + cy * cy
                if cd < 1.0:
                    blush = (1.0 - cd) * (16.0 if is_female else 7.0)
                    r = min(255.0, r + blush * 0.45)
                    g -= blush * 0.55
                    b -= blush * 0.60

            idx = (y * size + x) * 4
            buf[idx] = clamp255(r)
            buf[idx + 1] = clamp255(g)
            buf[idx + 2] = clamp255(b)
            buf[idx + 3] = clamp255(a)
    return encode_png_rgba(size, size, buf)


def make_fabric_texture(pattern="jacket", size=256):
    """Generates crisp woven cloth/denim/sneaker/hair diffuse (neutral light value so outfit tinting is rich)."""
    buf = bytearray(size * size * 4)
    inv_sz = 1.0 / float(size - 1)
    for y in range(size):
        v = y * inv_sz
        for x in range(size):
            u = x * inv_sz
            r = g = b = 234.0
            if pattern == "jacket":
                # Tailored twill fabric weave
                weave = math.sin((x + y) * 0.75) * 5.0 + math.sin((x - y) * 1.15) * 3.0
                base = 232.0 + weave
                # Torso front zipper/placket lives strictly at u in [0.46..0.54] (sleeves map u in [0.0..0.32]!)
                du = abs(u - 0.50)
                if du < 0.006:
                    base = 148.0  # subtle metallic center zipper
                elif du < 0.018:
                    base = 244.0  # stitched lapel edge
                elif du < 0.024:
                    base -= 14.0
                # Inner tee collar V-opening at top center (v < 0.22)
                if v < 0.22 and du < (0.22 - v) * 0.44:
                    base = 248.0
                # Subtle chest yoke seam & waist ribbed hem
                if abs(v - 0.34) < 0.007 and du < 0.26:
                    base -= 16.0
                if v > 0.91:
                    rib = math.sin(u * 180.0) * 8.0
                    base = 210.0 + rib
                # Subtle front side pockets (torso front only)
                if 0.65 < v < 0.81 and (abs(u - 0.38) < 0.006 or abs(u - 0.62) < 0.006):
                    base -= 22.0
                r = g = b = base
            elif pattern == "denim":
                # Diagonal denim twill + waistband/belt + outer seam + subtle knee wear
                weave = math.sin(x * 1.1 + y * 0.6) * 7.0 + math.cos(y * 1.7) * 3.5
                base = 228.0 + weave
                # Top waistband & subtle dark belt line
                if v < 0.08:
                    base = 170.0 + math.sin(u * 90.0) * 6.0
                elif v < 0.10:
                    base = 148.0
                # Outer leg seams
                if abs(u - 0.25) < 0.009 or abs(u - 0.75) < 0.009:
                    base -= 26.0
                # Natural thigh & knee highlight fade
                thigh_hl = math.exp(-((v - 0.35) / 0.16) ** 2) * 14.0
                knee_hl = math.exp(-((v - 0.54) / 0.11) ** 2) * 12.0
                base += thigh_hl + knee_hl
                # Crisp trouser hem cuff
                if v > 0.94:
                    base -= 18.0
                r = g = b = base
            elif pattern == "hair":
                # Layered vertical flowing hair strands with crown sheen
                strand = math.sin(u * 190.0) * 16.0 + math.sin(u * 85.0 + v * 7.0) * 10.0 + math.sin(u * 340.0) * 6.0
                crown_sheen = math.exp(-((v - 0.28) / 0.14) ** 2) * 22.0
                root_ao = smoothstep(0.70, 1.0, v) * 20.0
                base = 216.0 + strand + crown_sheen - root_ao
                r = g = b = base
            elif pattern == "shoe":
                # Crisp athletic sneaker: breathable mesh upper, lace vamp, contrast midsole & rubber sole
                mesh = math.sin(x * 1.6) * 4.0 + math.cos(y * 1.6) * 3.0
                base = 232.0 + mesh
                # Lace stripes on upper front (u near 0.50, v in [0.16..0.52])
                if abs(u - 0.50) < 0.08 and 0.16 < v < 0.54:
                    if int(v * 38.0) % 2 == 0:
                        base = 250.0
                    else:
                        base = 185.0
                # Midsole trim & crisp white rubber outsole at bottom
                if v > 0.76:
                    base = 250.0  # white rubber outsole
                elif v > 0.71:
                    base = 160.0  # dark midsole trim stripe
                r = g = b = base

            idx = (y * size + x) * 4
            buf[idx] = clamp255(r)
            buf[idx + 1] = clamp255(g)
            buf[idx + 2] = clamp255(b)
            buf[idx + 3] = 255
    return encode_png_rgba(size, size, buf)


def make_fabric_normal_map(strength=0.95, size=128):
    """Generates tangent-space normal map encoding cloth weave & micro-folds."""
    heights = [[0.0] * size for _ in range(size)]
    for y in range(size):
        for x in range(size):
            h = (
                math.sin((x + y) * 0.85) * 0.45
                + math.cos((x - y) * 1.25) * 0.25
                + math.sin(y * 0.22) * 0.30
            )
            heights[y][x] = h

    buf = bytearray(size * size * 4)
    for y in range(size):
        ym = (y - 1) % size
        yp = (y + 1) % size
        for x in range(size):
            xm = (x - 1) % size
            xp = (x + 1) % size
            dx = (heights[y][xp] - heights[y][xm]) * strength
            dy = (heights[yp][x] - heights[ym][x]) * strength
            nx, ny, nz = -dx, -dy, 1.0
            inv = 1.0 / math.sqrt(nx * nx + ny * ny + nz * nz)
            nx *= inv
            ny *= inv
            nz *= inv
            idx = (y * size + x) * 4
            buf[idx] = clamp255((nx * 0.5 + 0.5) * 255.0)
            buf[idx + 1] = clamp255((ny * 0.5 + 0.5) * 255.0)
            buf[idx + 2] = clamp255((nz * 0.5 + 0.5) * 255.0)
            buf[idx + 3] = 255
    return encode_png_rgba(size, size, buf)


# ==============================================================================
# Smooth Organic Mesh Builder Helpers (Lofted Anatomical Tubes + Skin Weights)
# ==============================================================================

class PrimitiveBuilder:
    def __init__(self, name, material_idx):
        self.name = name
        self.material_idx = material_idx
        self.positions = []   # list of (x, y, z)
        self.normals = []     # list of (nx, ny, nz)
        self.uvs = []         # list of (u, v)
        self.joints = []      # list of (j0, j1, j2, j3) uint8
        self.weights = []     # list of (w0, w1, w2, w3) float
        self.indices = []     # list of uint16

    def add_vertex(self, pos, norm, uv, joints, weights):
        idx = len(self.positions)
        self.positions.append(pos)
        self.normals.append(norm)
        self.uvs.append(uv)
        # Normalize skin weights strictly to sum = 1.0
        s = sum(weights)
        if s <= 1e-6:
            nw = (1.0, 0.0, 0.0, 0.0)
        else:
            nw = tuple(w / s for w in weights)
        self.joints.append(joints)
        self.weights.append(nw)
        return idx

    def add_loft(self, rings, radial_segments=16, cap_bottom=True, cap_top=True, u_offset=0.0, u_scale=1.0):
        """
        rings: ordered strictly BOTTOM -> TOP (+Y) so CCW outward winding is guaranteed!
          'center': (cx, cy, cz)
          'rx': x-radius, 'rz': z-radius
          'v': uv v-coord
          'joints': (j0, j1, j2, j3)
          'weights': (w0, w1, w2, w3)
          optional 'shape_fn': callable(angle, rx, rz) -> (x_off, y_off, z_off)
        angle = 0 at -Z (back), pi at +Z (front) so u=0.5 aligns cleanly with front (+Z).
        """
        ring_starts = []
        n_rings = len(rings)
        ring_pts = []

        for r in rings:
            cx, cy, cz = r["center"]
            rx, rz = r["rx"], r["rz"]
            shape_fn = r.get("shape_fn")
            pts = []
            for s in range(radial_segments + 1):
                frac = s / float(radial_segments)
                ang = frac * 2.0 * math.pi
                if shape_fn is not None:
                    ox, oy, oz = shape_fn(ang, rx, rz)
                else:
                    ox = -math.sin(ang) * rx
                    oy = 0.0
                    oz = -math.cos(ang) * rz
                pts.append((cx + ox, cy + oy, cz + oz))
            ring_pts.append(pts)

        # Compute smooth organic vertex normals from adjacent ring & radial tangents
        for ri, r in enumerate(rings):
            start_idx = len(self.positions)
            ring_starts.append(start_idx)
            pts = ring_pts[ri]
            v_coord = r["v"]
            jts = r["joints"]
            wts = r["weights"]

            for s in range(radial_segments + 1):
                p = pts[s]
                s_prev = (s - 1) if s > 0 else (radial_segments - 1)
                s_next = (s + 1) if s < radial_segments else 1
                p_prev = pts[s_prev]
                p_next = pts[s_next]
                tu = (p_next[0] - p_prev[0], p_next[1] - p_prev[1], p_next[2] - p_prev[2])

                r_prev = max(0, ri - 1)
                r_next = min(n_rings - 1, ri + 1)
                q_prev = ring_pts[r_prev][s]
                q_next = ring_pts[r_next][s]
                tv = (q_next[0] - q_prev[0], q_next[1] - q_prev[1], q_next[2] - q_prev[2])

                # Outward normal = tu x tv
                nx = tu[1] * tv[2] - tu[2] * tv[1]
                ny = tu[2] * tv[0] - tu[0] * tv[2]
                nz = tu[0] * tv[1] - tu[1] * tv[0]
                nlen = math.sqrt(nx * nx + ny * ny + nz * nz)
                if nlen < 1e-6:
                    cx, cy, cz = r["center"]
                    nx, ny, nz = p[0] - cx, p[1] - cy, p[2] - cz
                    nlen = math.sqrt(nx * nx + ny * ny + nz * nz)
                    if nlen < 1e-6:
                        nx, ny, nz, nlen = 0.0, 1.0, 0.0, 1.0
                norm = (nx / nlen, ny / nlen, nz / nlen)
                u_coord = (s / float(radial_segments)) * u_scale + u_offset
                self.add_vertex(p, norm, (u_coord, v_coord), jts, wts)

        # Stitch triangles with strictly CCW outward winding
        for ri in range(n_rings - 1):
            r0 = ring_starts[ri]
            r1 = ring_starts[ri + 1]
            for s in range(radial_segments):
                a = r0 + s
                b = r0 + s + 1
                c = r1 + s + 1
                d = r1 + s
                self.indices.extend([a, b, c, a, c, d])

        cap_u = u_offset + 0.5 * u_scale
        if cap_bottom and n_rings > 0:
            r = rings[0]
            cx, cy, cz = r["center"]
            c_idx = self.add_vertex((cx, cy, cz), (0.0, -1.0, 0.0), (cap_u, r["v"]), r["joints"], r["weights"])
            r0 = ring_starts[0]
            for s in range(radial_segments):
                self.indices.extend([c_idx, r0 + s + 1, r0 + s])

        if cap_top and n_rings > 0:
            r = rings[-1]
            cx, cy, cz = r["center"]
            c_idx = self.add_vertex((cx, cy, cz), (0.0, 1.0, 0.0), (cap_u, r["v"]), r["joints"], r["weights"])
            rt = ring_starts[-1]
            for s in range(radial_segments):
                self.indices.extend([c_idx, rt + s, rt + s + 1])

    def add_ellipsoid(self, center, rx, ry, rz, joints, weights, segs=12, rings=8, u_offset=0.0, u_scale=1.0):
        cx, cy, cz = center
        loft_rings = []
        for i in range(rings + 1):
            t = i / float(rings)
            phi = -math.pi * 0.5 + t * math.pi
            y = cy + math.sin(phi) * ry
            rad = max(0.002, math.cos(phi))
            loft_rings.append({
                "center": (cx, y, cz),
                "rx": rx * rad,
                "rz": rz * rad,
                "v": 1.0 - t,
                "joints": joints,
                "weights": weights,
            })
        self.add_loft(loft_rings, radial_segments=segs, cap_bottom=False, cap_top=False, u_offset=u_offset, u_scale=u_scale)


# ==============================================================================
# Quaternion & Keyframe Animation Builder (17 Locomotion & Action Clips)
# ==============================================================================

def euler_deg_to_quat(rx_deg, ry_deg, rz_deg):
    """XYZ Euler angles in degrees -> normalized glTF quaternion (x, y, z, w)."""
    rx = math.radians(rx_deg) * 0.5
    ry = math.radians(ry_deg) * 0.5
    rz = math.radians(rz_deg) * 0.5
    cx, sx = math.cos(rx), math.sin(rx)
    cy, sy = math.cos(ry), math.sin(ry)
    cz, sz = math.cos(rz), math.sin(rz)
    qw = cy * cx * cz + sy * sx * sz
    qx = cy * sx * cz + sy * cx * sz
    qy = sy * cx * cz - cy * sx * sz
    qz = cy * cx * sz - sy * sx * cz
    n = math.sqrt(qx * qx + qy * qy + qz * qz + qw * qw)
    return (qx / n, qy / n, qz / n, qw / n)


def build_animation_clips(hip_y):
    """
    Generates 17 natural human skeletal animation clips targeting the 20-bone rig:
      0:Root, 1:Hips, 2:Spine, 3:Chest, 4:Neck, 5:Head,
      6:LShoulder, 7:LUpperArm, 8:LForearm, 9:LHand,
      10:RShoulder, 11:RUpperArm, 12:RForearm, 13:RHand,
      14:LThigh, 15:LShin, 16:LFoot,
      17:RThigh, 18:RShin, 19:RFoot
    """
    clips = {}

    def make_loop(name, duration, samples, eval_fn):
        times = [duration * i / float(samples) for i in range(samples + 1)]
        tracks = {}
        for ti, t in enumerate(times):
            phase = (ti / float(samples)) * 2.0 * math.pi
            frame = eval_fn(phase, t / max(1e-5, duration))
            for key, val in frame.items():
                tracks.setdefault(key, []).append(val)
        clips[name] = (times, tracks)

    # 1. Relaxed Idle (subtle breathing, weight shift, natural relaxed arm poise)
    def eval_idle(ph, _u):
        br = math.sin(ph)
        sw = math.sin(ph * 0.5)
        return {
            (1, "translation"): (sw * 0.010, hip_y + br * 0.007, 0.0),
            (1, "rotation"): euler_deg_to_quat(0.0, sw * 2.0, sw * 1.0),
            (2, "rotation"): euler_deg_to_quat(1.2 + br * 1.1, -sw * 1.4, 0.0),
            (3, "rotation"): euler_deg_to_quat(0.8 + br * 1.4, 0.0, 0.0),
            (5, "rotation"): euler_deg_to_quat(-1.2 - br * 0.8, math.sin(ph) * 4.0, 0.0),
            (7, "rotation"): euler_deg_to_quat(3.0 + br * 1.2, 0.0, -3.5),
            (8, "rotation"): euler_deg_to_quat(-12.0 - br * 1.8, 0.0, 0.0),
            (11, "rotation"): euler_deg_to_quat(3.0 - br * 1.2, 0.0, 3.5),
            (12, "rotation"): euler_deg_to_quat(-12.0 - br * 1.8, 0.0, 0.0),
            (14, "rotation"): euler_deg_to_quat(-1.8, 1.8, 1.0),
            (15, "rotation"): euler_deg_to_quat(3.5, 0.0, 0.0),
            (17, "rotation"): euler_deg_to_quat(1.8, -1.8, -1.0),
            (18, "rotation"): euler_deg_to_quat(3.5, 0.0, 0.0),
        }
    make_loop("idle", 2.6, 16, eval_idle)

    def make_stride_clip(name, duration, thigh_amp, knee_lift, knee_base, arm_amp, elbow_base,
                         lean_deg, hip_drop, hip_bob, hip_sway, twist_deg, direction=1.0):
        def ev(ph, _u):
            p = ph * direction
            s = math.sin(p)
            c = math.cos(p)
            bob = abs(math.cos(p)) * hip_bob - hip_drop
            l_thigh = -s * thigh_amp - lean_deg * 0.15
            r_thigh = s * thigh_amp - lean_deg * 0.15
            l_knee = max(0.0, c) * knee_lift + knee_base
            r_knee = max(0.0, -c) * knee_lift + knee_base
            l_foot = -l_thigh * 0.25 - l_knee * 0.35 + (s * 9.0)
            r_foot = -r_thigh * 0.25 - r_knee * 0.35 - (s * 9.0)
            l_arm = s * arm_amp
            r_arm = -s * arm_amp
            l_elb = -elbow_base - max(0.0, -s) * (elbow_base * 0.35)
            r_elb = -elbow_base - max(0.0, s) * (elbow_base * 0.35)
            return {
                (1, "translation"): (s * hip_sway, hip_y + bob, 0.0),
                (1, "rotation"): euler_deg_to_quat(lean_deg * 0.25, s * twist_deg * 0.6, s * 2.5),
                (2, "rotation"): euler_deg_to_quat(lean_deg * 0.45, -s * twist_deg * 0.5, -s * 1.4),
                (3, "rotation"): euler_deg_to_quat(lean_deg * 0.35, -s * twist_deg * 0.6, 0.0),
                (4, "rotation"): euler_deg_to_quat(-lean_deg * 0.35, 0.0, 0.0),
                (5, "rotation"): euler_deg_to_quat(-lean_deg * 0.45, s * twist_deg * 0.35, 0.0),
                (7, "rotation"): euler_deg_to_quat(l_arm, 0.0, -4.5),
                (8, "rotation"): euler_deg_to_quat(l_elb, 0.0, 0.0),
                (11, "rotation"): euler_deg_to_quat(r_arm, 0.0, 4.5),
                (12, "rotation"): euler_deg_to_quat(r_elb, 0.0, 0.0),
                (14, "rotation"): euler_deg_to_quat(l_thigh, 0.0, 0.0),
                (15, "rotation"): euler_deg_to_quat(l_knee, 0.0, 0.0),
                (16, "rotation"): euler_deg_to_quat(l_foot, 0.0, 0.0),
                (17, "rotation"): euler_deg_to_quat(r_thigh, 0.0, 0.0),
                (18, "rotation"): euler_deg_to_quat(r_knee, 0.0, 0.0),
                (19, "rotation"): euler_deg_to_quat(r_foot, 0.0, 0.0),
            }
        make_loop(name, duration, 16, ev)

    make_stride_clip("walk_forward", 1.00, thigh_amp=26.0, knee_lift=32.0, knee_base=5.0,
                     arm_amp=22.0, elbow_base=16.0, lean_deg=4.5, hip_drop=0.018, hip_bob=0.030,
                     hip_sway=0.020, twist_deg=7.5, direction=1.0)
    make_stride_clip("walk_backward", 1.05, thigh_amp=21.0, knee_lift=26.0, knee_base=6.0,
                     arm_amp=16.0, elbow_base=14.0, lean_deg=-3.0, hip_drop=0.020, hip_bob=0.022,
                     hip_sway=0.016, twist_deg=5.5, direction=-1.0)
    make_stride_clip("jog", 0.72, thigh_amp=38.0, knee_lift=48.0, knee_base=10.0,
                     arm_amp=38.0, elbow_base=48.0, lean_deg=9.5, hip_drop=0.040, hip_bob=0.050,
                     hip_sway=0.016, twist_deg=10.5, direction=1.0)
    make_stride_clip("run", 0.58, thigh_amp=48.0, knee_lift=64.0, knee_base=12.0,
                     arm_amp=50.0, elbow_base=68.0, lean_deg=14.5, hip_drop=0.056, hip_bob=0.066,
                     hip_sway=0.014, twist_deg=13.0, direction=1.0)
    make_stride_clip("sprint", 0.46, thigh_amp=58.0, knee_lift=78.0, knee_base=14.0,
                     arm_amp=62.0, elbow_base=82.0, lean_deg=20.0, hip_drop=0.078, hip_bob=0.080,
                     hip_sway=0.012, twist_deg=15.5, direction=1.0)

    for side_name, sgn in (("walk_left", 1.0), ("walk_right", -1.0)):
        def make_strafe(sign):
            def ev(ph, _u):
                s = math.sin(ph)
                c = math.cos(ph)
                return {
                    (1, "translation"): (0.0, hip_y - 0.02 + abs(c) * 0.024, 0.0),
                    (1, "rotation"): euler_deg_to_quat(4.0, sign * 12.0, -sign * 4.0),
                    (3, "rotation"): euler_deg_to_quat(4.0, -sign * 8.0, 0.0),
                    (7, "rotation"): euler_deg_to_quat(s * 14.0, 0.0, -8.0),
                    (8, "rotation"): euler_deg_to_quat(-20.0, 0.0, 0.0),
                    (11, "rotation"): euler_deg_to_quat(-s * 14.0, 0.0, 8.0),
                    (12, "rotation"): euler_deg_to_quat(-20.0, 0.0, 0.0),
                    (14, "rotation"): euler_deg_to_quat(-6.0 + s * 10.0, 0.0, max(0.0, s * sign) * 16.0 + 3.0),
                    (15, "rotation"): euler_deg_to_quat(12.0 + max(0.0, c) * 24.0, 0.0, 0.0),
                    (17, "rotation"): euler_deg_to_quat(-6.0 - s * 10.0, 0.0, -max(0.0, -s * sign) * 16.0 - 3.0),
                    (18, "rotation"): euler_deg_to_quat(12.0 + max(0.0, -c) * 24.0, 0.0, 0.0),
                }
            return ev
        make_loop(side_name, 0.90, 12, make_strafe(sgn))

    for turn_name, sgn in (("turn_left", 1.0), ("turn_right", -1.0)):
        def make_turn(sign):
            def ev(ph, _u):
                s = math.sin(ph)
                return {
                    (1, "translation"): (0.0, hip_y - 0.015 + abs(s) * 0.014, 0.0),
                    (2, "rotation"): euler_deg_to_quat(2.0, sign * 10.0, 0.0),
                    (3, "rotation"): euler_deg_to_quat(2.0, sign * 12.0, 0.0),
                    (5, "rotation"): euler_deg_to_quat(0.0, sign * 15.0, 0.0),
                    (7, "rotation"): euler_deg_to_quat(8.0, 0.0, -6.0),
                    (8, "rotation"): euler_deg_to_quat(-18.0, 0.0, 0.0),
                    (11, "rotation"): euler_deg_to_quat(-8.0, 0.0, 6.0),
                    (12, "rotation"): euler_deg_to_quat(-18.0, 0.0, 0.0),
                    (14, "rotation"): euler_deg_to_quat(-s * 12.0, sign * 8.0, 0.0),
                    (15, "rotation"): euler_deg_to_quat(10.0 + max(0.0, s) * 18.0, 0.0, 0.0),
                    (17, "rotation"): euler_deg_to_quat(s * 12.0, sign * 8.0, 0.0),
                    (18, "rotation"): euler_deg_to_quat(10.0 + max(0.0, -s) * 18.0, 0.0, 0.0),
                }
            return ev
        make_loop(turn_name, 0.55, 10, make_turn(sgn))

    def eval_jump_prep(_ph, u):
        d = math.sin(u * math.pi)
        return {
            (1, "translation"): (0.0, hip_y - 0.16 * d, 0.0),
            (2, "rotation"): euler_deg_to_quat(12.0 * d, 0.0, 0.0),
            (3, "rotation"): euler_deg_to_quat(10.0 * d, 0.0, 0.0),
            (7, "rotation"): euler_deg_to_quat(32.0 * d, 0.0, -8.0),
            (8, "rotation"): euler_deg_to_quat(-28.0 * d, 0.0, 0.0),
            (11, "rotation"): euler_deg_to_quat(32.0 * d, 0.0, 8.0),
            (12, "rotation"): euler_deg_to_quat(-28.0 * d, 0.0, 0.0),
            (14, "rotation"): euler_deg_to_quat(-38.0 * d, 0.0, 0.0),
            (15, "rotation"): euler_deg_to_quat(68.0 * d, 0.0, 0.0),
            (17, "rotation"): euler_deg_to_quat(-38.0 * d, 0.0, 0.0),
            (18, "rotation"): euler_deg_to_quat(68.0 * d, 0.0, 0.0),
        }
    make_loop("jump_prep", 0.18, 6, eval_jump_prep)

    def eval_jump_takeoff(_ph, u):
        k = smoothstep(0.0, 1.0, u)
        return {
            (1, "translation"): (0.0, hip_y + 0.03 * k, 0.0),
            (2, "rotation"): euler_deg_to_quat(6.0, 0.0, 0.0),
            (3, "rotation"): euler_deg_to_quat(4.0, 0.0, 0.0),
            (5, "rotation"): euler_deg_to_quat(-8.0, 0.0, 0.0),
            (7, "rotation"): euler_deg_to_quat(-50.0 * k - 10.0, 0.0, -16.0),
            (8, "rotation"): euler_deg_to_quat(-40.0, 0.0, 0.0),
            (11, "rotation"): euler_deg_to_quat(-44.0 * k - 8.0, 0.0, 16.0),
            (12, "rotation"): euler_deg_to_quat(-40.0, 0.0, 0.0),
            (14, "rotation"): euler_deg_to_quat(-34.0 * k, 0.0, 0.0),
            (15, "rotation"): euler_deg_to_quat(56.0 * k, 0.0, 0.0),
            (16, "rotation"): euler_deg_to_quat(22.0 * k, 0.0, 0.0),
            (17, "rotation"): euler_deg_to_quat(12.0 * k, 0.0, 0.0),
            (18, "rotation"): euler_deg_to_quat(18.0 * k, 0.0, 0.0),
            (19, "rotation"): euler_deg_to_quat(25.0 * k, 0.0, 0.0),
        }
    make_loop("jump_takeoff", 0.28, 8, eval_jump_takeoff)

    def eval_midair(ph, _u):
        s = math.sin(ph)
        return {
            (1, "translation"): (0.0, hip_y, 0.0),
            (2, "rotation"): euler_deg_to_quat(8.0, 0.0, 0.0),
            (3, "rotation"): euler_deg_to_quat(4.0, 0.0, 0.0),
            (7, "rotation"): euler_deg_to_quat(-44.0 + s * 6.0, 0.0, -22.0),
            (8, "rotation"): euler_deg_to_quat(-34.0, 0.0, 0.0),
            (11, "rotation"): euler_deg_to_quat(-40.0 - s * 6.0, 0.0, 22.0),
            (12, "rotation"): euler_deg_to_quat(-34.0, 0.0, 0.0),
            (14, "rotation"): euler_deg_to_quat(-28.0 + s * 4.0, 0.0, 0.0),
            (15, "rotation"): euler_deg_to_quat(48.0, 0.0, 0.0),
            (17, "rotation"): euler_deg_to_quat(-12.0 - s * 4.0, 0.0, 0.0),
            (18, "rotation"): euler_deg_to_quat(32.0, 0.0, 0.0),
        }
    make_loop("midair", 0.65, 8, eval_midair)

    def eval_falling(ph, _u):
        s = math.sin(ph)
        return {
            (1, "translation"): (0.0, hip_y - 0.02, 0.0),
            (2, "rotation"): euler_deg_to_quat(10.0, 0.0, 0.0),
            (5, "rotation"): euler_deg_to_quat(10.0, 0.0, 0.0),
            (7, "rotation"): euler_deg_to_quat(-56.0 + s * 8.0, 0.0, -30.0),
            (8, "rotation"): euler_deg_to_quat(-26.0, 0.0, 0.0),
            (11, "rotation"): euler_deg_to_quat(-52.0 - s * 8.0, 0.0, 30.0),
            (12, "rotation"): euler_deg_to_quat(-26.0, 0.0, 0.0),
            (14, "rotation"): euler_deg_to_quat(-22.0, 0.0, 0.0),
            (15, "rotation"): euler_deg_to_quat(40.0, 0.0, 0.0),
            (16, "rotation"): euler_deg_to_quat(-10.0, 0.0, 0.0),
            (17, "rotation"): euler_deg_to_quat(-14.0, 0.0, 0.0),
            (18, "rotation"): euler_deg_to_quat(28.0, 0.0, 0.0),
            (19, "rotation"): euler_deg_to_quat(-10.0, 0.0, 0.0),
        }
    make_loop("falling", 0.60, 8, eval_falling)

    def eval_landing(_ph, u):
        comp = math.sin(u * math.pi)
        return {
            (1, "translation"): (0.0, hip_y - 0.21 * comp, 0.0),
            (2, "rotation"): euler_deg_to_quat(14.0 * comp, 0.0, 0.0),
            (3, "rotation"): euler_deg_to_quat(10.0 * comp, 0.0, 0.0),
            (5, "rotation"): euler_deg_to_quat(-12.0 * comp, 0.0, 0.0),
            (7, "rotation"): euler_deg_to_quat(16.0 * comp, 0.0, -14.0 * comp - 4.0),
            (8, "rotation"): euler_deg_to_quat(-34.0 * comp - 10.0, 0.0, 0.0),
            (11, "rotation"): euler_deg_to_quat(16.0 * comp, 0.0, 14.0 * comp + 4.0),
            (12, "rotation"): euler_deg_to_quat(-34.0 * comp - 10.0, 0.0, 0.0),
            (14, "rotation"): euler_deg_to_quat(-44.0 * comp, 0.0, 0.0),
            (15, "rotation"): euler_deg_to_quat(80.0 * comp, 0.0, 0.0),
            (16, "rotation"): euler_deg_to_quat(-34.0 * comp, 0.0, 0.0),
            (17, "rotation"): euler_deg_to_quat(-44.0 * comp, 0.0, 0.0),
            (18, "rotation"): euler_deg_to_quat(80.0 * comp, 0.0, 0.0),
            (19, "rotation"): euler_deg_to_quat(-34.0 * comp, 0.0, 0.0),
        }
    make_loop("landing", 0.28, 8, eval_landing)

    def eval_crouch_idle(ph, _u):
        br = math.sin(ph)
        return {
            (1, "translation"): (0.0, hip_y - 0.27 + br * 0.008, 0.0),
            (2, "rotation"): euler_deg_to_quat(15.0 + br * 1.2, 0.0, 0.0),
            (3, "rotation"): euler_deg_to_quat(11.0 + br * 1.0, 0.0, 0.0),
            (5, "rotation"): euler_deg_to_quat(-18.0, 0.0, 0.0),
            (7, "rotation"): euler_deg_to_quat(14.0, 0.0, -8.0),
            (8, "rotation"): euler_deg_to_quat(-44.0, 0.0, 0.0),
            (11, "rotation"): euler_deg_to_quat(14.0, 0.0, 8.0),
            (12, "rotation"): euler_deg_to_quat(-44.0, 0.0, 0.0),
            (14, "rotation"): euler_deg_to_quat(-52.0, 4.0, 0.0),
            (15, "rotation"): euler_deg_to_quat(92.0, 0.0, 0.0),
            (16, "rotation"): euler_deg_to_quat(-38.0, 0.0, 0.0),
            (17, "rotation"): euler_deg_to_quat(-44.0, -4.0, 0.0),
            (18, "rotation"): euler_deg_to_quat(84.0, 0.0, 0.0),
            (19, "rotation"): euler_deg_to_quat(-38.0, 0.0, 0.0),
        }
    make_loop("crouch_idle", 2.2, 12, eval_crouch_idle)

    def eval_crouch_walk(ph, _u):
        s = math.sin(ph)
        c = math.cos(ph)
        return {
            (1, "translation"): (s * 0.024, hip_y - 0.28 + abs(c) * 0.024, 0.0),
            (1, "rotation"): euler_deg_to_quat(4.0, s * 6.0, s * 3.0),
            (2, "rotation"): euler_deg_to_quat(15.0, -s * 4.0, 0.0),
            (3, "rotation"): euler_deg_to_quat(12.0, -s * 5.0, 0.0),
            (5, "rotation"): euler_deg_to_quat(-20.0, 0.0, 0.0),
            (7, "rotation"): euler_deg_to_quat(12.0 + s * 18.0, 0.0, -10.0),
            (8, "rotation"): euler_deg_to_quat(-52.0, 0.0, 0.0),
            (11, "rotation"): euler_deg_to_quat(12.0 - s * 18.0, 0.0, 10.0),
            (12, "rotation"): euler_deg_to_quat(-52.0, 0.0, 0.0),
            (14, "rotation"): euler_deg_to_quat(-48.0 - s * 22.0, 0.0, 0.0),
            (15, "rotation"): euler_deg_to_quat(86.0 + max(0.0, c) * 20.0, 0.0, 0.0),
            (16, "rotation"): euler_deg_to_quat(-36.0, 0.0, 0.0),
            (17, "rotation"): euler_deg_to_quat(-48.0 + s * 22.0, 0.0, 0.0),
            (18, "rotation"): euler_deg_to_quat(86.0 + max(0.0, -c) * 20.0, 0.0, 0.0),
            (19, "rotation"): euler_deg_to_quat(-36.0, 0.0, 0.0),
        }
    make_loop("crouch_walk", 0.95, 14, eval_crouch_walk)

    # =========================================================================
    # Phase 2.4 Dedicated Vehicle Skeletal Animation Clips (12 clips)
    # =========================================================================

    def eval_veh_door_open(_ph, u):
        reach = math.sin(u * math.pi)
        pull = smoothstep(0.35, 1.0, u)
        return {
            (1, "translation"): (0.0, hip_y - 0.02 * reach, 0.0),
            (1, "rotation"): euler_deg_to_quat(0.0, -14.0 * pull, 0.0),
            (2, "rotation"): euler_deg_to_quat(5.0 * reach, -10.0 * reach, 0.0),
            (3, "rotation"): euler_deg_to_quat(4.0 * reach, -12.0 * pull, 0.0),
            (5, "rotation"): euler_deg_to_quat(2.0 * reach, 10.0 * reach, 0.0),
            # Left arm reaches outward/forward to grasp car handle and pull door open
            (7, "rotation"): euler_deg_to_quat(-48.0 * reach, -16.0 * pull, -14.0 - 10.0 * reach),
            (8, "rotation"): euler_deg_to_quat(-28.0 * reach - 22.0 * pull, 0.0, 0.0),
            (11, "rotation"): euler_deg_to_quat(8.0 * reach, 0.0, 6.0),
            (12, "rotation"): euler_deg_to_quat(-16.0, 0.0, 0.0),
            (14, "rotation"): euler_deg_to_quat(-8.0 * reach, 0.0, 0.0),
            (15, "rotation"): euler_deg_to_quat(14.0 * reach, 0.0, 0.0),
            (17, "rotation"): euler_deg_to_quat(6.0 * reach, 0.0, 0.0),
            (18, "rotation"): euler_deg_to_quat(8.0 * reach, 0.0, 0.0),
        }
    make_loop("veh_door_open", 0.36, 8, eval_veh_door_open)

    def eval_veh_enter(_ph, u):
        k = smoothstep(0.0, 1.0, u)
        duck = math.sin(u * math.pi)
        return {
            (1, "translation"): (0.0, hip_y - 0.28 * k, 0.02 * k),
            (1, "rotation"): euler_deg_to_quat(-4.0 * k, (1.0 - k) * -22.0, 0.0),
            (2, "rotation"): euler_deg_to_quat(14.0 * duck - 4.0 * k, 0.0, 0.0),
            (3, "rotation"): euler_deg_to_quat(10.0 * duck - 2.0 * k, 0.0, 0.0),
            (5, "rotation"): euler_deg_to_quat(8.0 * duck, 0.0, 0.0),
            (7, "rotation"): euler_deg_to_quat(-56.0 * k, 12.0 * k, -10.0 * (1.0 - k) - 4.0),
            (8, "rotation"): euler_deg_to_quat(-28.0 * k - 10.0, 0.0, 0.0),
            (11, "rotation"): euler_deg_to_quat(-56.0 * k, -12.0 * k, 10.0 * (1.0 - k) + 4.0),
            (12, "rotation"): euler_deg_to_quat(-28.0 * k - 10.0, 0.0, 0.0),
            (14, "rotation"): euler_deg_to_quat(-68.0 * k, 4.0 * k, 0.0),
            (15, "rotation"): euler_deg_to_quat(74.0 * k, 0.0, 0.0),
            (16, "rotation"): euler_deg_to_quat(-12.0 * k, 0.0, 0.0),
            (17, "rotation"): euler_deg_to_quat(-68.0 * k, -4.0 * k, 0.0),
            (18, "rotation"): euler_deg_to_quat(74.0 * k, 0.0, 0.0),
            (19, "rotation"): euler_deg_to_quat(-12.0 * k, 0.0, 0.0),
        }
    make_loop("veh_enter", 0.42, 8, eval_veh_enter)

    def eval_veh_drive_idle(ph, _u):
        br = math.sin(ph)
        return {
            (1, "translation"): (0.0, hip_y - 0.28 + br * 0.004, 0.0),
            (1, "rotation"): euler_deg_to_quat(-5.0, 0.0, 0.0),
            (2, "rotation"): euler_deg_to_quat(-4.0 + br * 0.8, 0.0, 0.0),
            (3, "rotation"): euler_deg_to_quat(-3.0 + br * 0.6, 0.0, 0.0),
            (5, "rotation"): euler_deg_to_quat(5.0, br * 1.5, 0.0),
            # Both hands resting naturally at 9-and-3 on the steering wheel
            (7, "rotation"): euler_deg_to_quat(-56.0, 14.0, -5.0),
            (8, "rotation"): euler_deg_to_quat(-28.0, 0.0, 0.0),
            (11, "rotation"): euler_deg_to_quat(-56.0, -14.0, 5.0),
            (12, "rotation"): euler_deg_to_quat(-28.0, 0.0, 0.0),
            # Seated thighs forward, shins bent cleanly down to pedals
            (14, "rotation"): euler_deg_to_quat(-70.0, 5.0, 0.0),
            (15, "rotation"): euler_deg_to_quat(74.0, 0.0, 0.0),
            (16, "rotation"): euler_deg_to_quat(-10.0, 0.0, 0.0),
            (17, "rotation"): euler_deg_to_quat(-70.0, -5.0, 0.0),
            (18, "rotation"): euler_deg_to_quat(74.0, 0.0, 0.0),
            (19, "rotation"): euler_deg_to_quat(-14.0, 0.0, 0.0),
        }
    make_loop("veh_drive_idle", 2.4, 8, eval_veh_drive_idle)

    def eval_veh_steer(turn_sign):
        # turn_sign = +1 for left turn (+X), -1 for right turn (-X)
        def ev(ph, _u):
            br = math.sin(ph) * 0.5
            return {
                (1, "translation"): (0.0, hip_y - 0.28, 0.0),
                (1, "rotation"): euler_deg_to_quat(-5.0, 0.0, -turn_sign * 2.5),
                (2, "rotation"): euler_deg_to_quat(-4.0, turn_sign * 4.0, -turn_sign * 2.5),
                (3, "rotation"): euler_deg_to_quat(-2.0, turn_sign * 6.0, -turn_sign * 2.0),
                (5, "rotation"): euler_deg_to_quat(5.0, turn_sign * 10.0, 0.0),
                # Left arm drops when steering left, raises when steering right
                (7, "rotation"): euler_deg_to_quat(-56.0 + turn_sign * 14.0 + br, 16.0 - turn_sign * 6.0, -6.0),
                (8, "rotation"): euler_deg_to_quat(-30.0 - turn_sign * 8.0, 0.0, 0.0),
                # Right arm raises across wheel when steering left, drops when steering right
                (11, "rotation"): euler_deg_to_quat(-56.0 - turn_sign * 14.0 - br, -16.0 - turn_sign * 6.0, 6.0),
                (12, "rotation"): euler_deg_to_quat(-30.0 + turn_sign * 8.0, 0.0, 0.0),
                (14, "rotation"): euler_deg_to_quat(-70.0, 5.0, 0.0),
                (15, "rotation"): euler_deg_to_quat(74.0, 0.0, 0.0),
                (16, "rotation"): euler_deg_to_quat(-10.0, 0.0, 0.0),
                (17, "rotation"): euler_deg_to_quat(-70.0, -5.0, 0.0),
                (18, "rotation"): euler_deg_to_quat(74.0, 0.0, 0.0),
                (19, "rotation"): euler_deg_to_quat(-14.0, 0.0, 0.0),
            }
        return ev
    make_loop("veh_steer_left", 1.2, 8, eval_veh_steer(1.0))
    make_loop("veh_steer_right", 1.2, 8, eval_veh_steer(-1.0))

    def eval_veh_exit(_ph, u):
        k = 1.0 - smoothstep(0.0, 1.0, u)
        duck = math.sin(u * math.pi)
        return {
            (1, "translation"): (0.0, hip_y - 0.28 * k, 0.0),
            (1, "rotation"): euler_deg_to_quat(-4.0 * k, (1.0 - k) * 26.0, 0.0),
            (2, "rotation"): euler_deg_to_quat(12.0 * duck - 4.0 * k, 0.0, 0.0),
            (3, "rotation"): euler_deg_to_quat(8.0 * duck, 0.0, 0.0),
            (5, "rotation"): euler_deg_to_quat(6.0 * duck, 0.0, 0.0),
            (7, "rotation"): euler_deg_to_quat(-50.0 * k, 10.0 * k, -6.0),
            (8, "rotation"): euler_deg_to_quat(-26.0 * k - 8.0, 0.0, 0.0),
            (11, "rotation"): euler_deg_to_quat(-50.0 * k, -10.0 * k, 6.0),
            (12, "rotation"): euler_deg_to_quat(-26.0 * k - 8.0, 0.0, 0.0),
            (14, "rotation"): euler_deg_to_quat(-68.0 * k, 5.0 * k, 0.0),
            (15, "rotation"): euler_deg_to_quat(74.0 * k, 0.0, 0.0),
            (17, "rotation"): euler_deg_to_quat(-68.0 * k, -5.0 * k, 0.0),
            (18, "rotation"): euler_deg_to_quat(74.0 * k, 0.0, 0.0),
        }
    make_loop("veh_exit", 0.36, 8, eval_veh_exit)

    def eval_moto_mount(_ph, u):
        k = smoothstep(0.0, 1.0, u)
        swing = math.sin(u * math.pi)
        return {
            (1, "translation"): (0.0, hip_y - 0.16 * k, 0.0),
            (2, "rotation"): euler_deg_to_quat(16.0 * k, 0.0, 0.0),
            (3, "rotation"): euler_deg_to_quat(10.0 * k, 0.0, 0.0),
            (5, "rotation"): euler_deg_to_quat(-16.0 * k, 0.0, 0.0),
            (7, "rotation"): euler_deg_to_quat(-56.0 * k, 6.0 * k, -12.0 * k - 4.0),
            (8, "rotation"): euler_deg_to_quat(-24.0 * k - 8.0, 0.0, 0.0),
            (11, "rotation"): euler_deg_to_quat(-56.0 * k, -6.0 * k, 12.0 * k + 4.0),
            (12, "rotation"): euler_deg_to_quat(-24.0 * k - 8.0, 0.0, 0.0),
            (14, "rotation"): euler_deg_to_quat(-52.0 * k, 16.0 * k, 10.0 * k),
            (15, "rotation"): euler_deg_to_quat(74.0 * k, 0.0, 0.0),
            (17, "rotation"): euler_deg_to_quat(-52.0 * k - 22.0 * swing, -16.0 * k - 18.0 * swing, -10.0 * k - 16.0 * swing),
            (18, "rotation"): euler_deg_to_quat(74.0 * k + 18.0 * swing, 0.0, 0.0),
        }
    make_loop("moto_mount", 0.34, 8, eval_moto_mount)

    def eval_moto_ride(ph, _u):
        vib = math.sin(ph) * 0.8
        return {
            (1, "translation"): (0.0, hip_y - 0.16 + vib * 0.003, 0.0),
            (2, "rotation"): euler_deg_to_quat(18.0 + vib, 0.0, 0.0),
            (3, "rotation"): euler_deg_to_quat(12.0, 0.0, 0.0),
            (5, "rotation"): euler_deg_to_quat(-22.0, 0.0, 0.0),
            # Forward sport-bike grip on clip-on handlebars
            (7, "rotation"): euler_deg_to_quat(-62.0, 8.0, -14.0),
            (8, "rotation"): euler_deg_to_quat(-22.0, 0.0, 0.0),
            (11, "rotation"): euler_deg_to_quat(-62.0, -8.0, 14.0),
            (12, "rotation"): euler_deg_to_quat(-22.0, 0.0, 0.0),
            # Straddled thighs hugging tank, feet tucked onto rearset footpegs
            (14, "rotation"): euler_deg_to_quat(-54.0, 16.0, 12.0),
            (15, "rotation"): euler_deg_to_quat(78.0, 0.0, 0.0),
            (16, "rotation"): euler_deg_to_quat(-16.0, 0.0, 0.0),
            (17, "rotation"): euler_deg_to_quat(-54.0, -16.0, -12.0),
            (18, "rotation"): euler_deg_to_quat(78.0, 0.0, 0.0),
            (19, "rotation"): euler_deg_to_quat(-16.0, 0.0, 0.0),
        }
    make_loop("moto_ride", 1.6, 8, eval_moto_ride)

    def eval_moto_dismount(_ph, u):
        k = 1.0 - smoothstep(0.0, 1.0, u)
        swing = math.sin(u * math.pi)
        return {
            (1, "translation"): (0.0, hip_y - 0.16 * k, 0.0),
            (2, "rotation"): euler_deg_to_quat(16.0 * k, 0.0, 0.0),
            (3, "rotation"): euler_deg_to_quat(10.0 * k, 0.0, 0.0),
            (5, "rotation"): euler_deg_to_quat(-16.0 * k, 0.0, 0.0),
            (7, "rotation"): euler_deg_to_quat(-52.0 * k, 0.0, -10.0 * k - 4.0),
            (8, "rotation"): euler_deg_to_quat(-22.0 * k - 8.0, 0.0, 0.0),
            (11, "rotation"): euler_deg_to_quat(-52.0 * k, 0.0, 10.0 * k + 4.0),
            (12, "rotation"): euler_deg_to_quat(-22.0 * k - 8.0, 0.0, 0.0),
            (14, "rotation"): euler_deg_to_quat(-52.0 * k, 14.0 * k, 10.0 * k),
            (15, "rotation"): euler_deg_to_quat(74.0 * k, 0.0, 0.0),
            (17, "rotation"): euler_deg_to_quat(-52.0 * k - 18.0 * swing, -14.0 * k - 16.0 * swing, -10.0 * k - 14.0 * swing),
            (18, "rotation"): euler_deg_to_quat(74.0 * k, 0.0, 0.0),
        }
    make_loop("moto_dismount", 0.30, 8, eval_moto_dismount)

    def eval_bike_mount(_ph, u):
        k = smoothstep(0.0, 1.0, u)
        swing = math.sin(u * math.pi)
        return {
            (1, "translation"): (0.0, hip_y - 0.12 * k, 0.0),
            (2, "rotation"): euler_deg_to_quat(12.0 * k, 0.0, 0.0),
            (3, "rotation"): euler_deg_to_quat(8.0 * k, 0.0, 0.0),
            (5, "rotation"): euler_deg_to_quat(-12.0 * k, 0.0, 0.0),
            (7, "rotation"): euler_deg_to_quat(-54.0 * k, 8.0 * k, -10.0 * k - 4.0),
            (8, "rotation"): euler_deg_to_quat(-18.0 * k - 8.0, 0.0, 0.0),
            (11, "rotation"): euler_deg_to_quat(-54.0 * k, -8.0 * k, 10.0 * k + 4.0),
            (12, "rotation"): euler_deg_to_quat(-18.0 * k - 8.0, 0.0, 0.0),
            (14, "rotation"): euler_deg_to_quat(-44.0 * k, 8.0 * k, 5.0 * k),
            (15, "rotation"): euler_deg_to_quat(56.0 * k, 0.0, 0.0),
            (17, "rotation"): euler_deg_to_quat(-44.0 * k - 20.0 * swing, -8.0 * k - 14.0 * swing, -5.0 * k - 12.0 * swing),
            (18, "rotation"): euler_deg_to_quat(56.0 * k, 0.0, 0.0),
        }
    make_loop("bike_mount", 0.30, 8, eval_bike_mount)

    def eval_bike_pedal(ph, _u):
        s = math.sin(ph)
        c = math.cos(ph)
        return {
            (1, "translation"): (0.0, hip_y - 0.12 + abs(c) * 0.012, 0.0),
            (1, "rotation"): euler_deg_to_quat(0.0, s * 4.0, s * 2.5),
            (2, "rotation"): euler_deg_to_quat(14.0, -s * 3.0, -s * 1.5),
            (3, "rotation"): euler_deg_to_quat(8.0, -s * 2.0, 0.0),
            (5, "rotation"): euler_deg_to_quat(-16.0, 0.0, 0.0),
            # Hands gripping bicycle riser handlebars
            (7, "rotation"): euler_deg_to_quat(-56.0, 8.0, -10.0),
            (8, "rotation"): euler_deg_to_quat(-18.0, 0.0, 0.0),
            (11, "rotation"): euler_deg_to_quat(-56.0, -8.0, 10.0),
            (12, "rotation"): euler_deg_to_quat(-18.0, 0.0, 0.0),
            # Smooth alternating crank-driven pedaling legs (left 180° opposite right)
            (14, "rotation"): euler_deg_to_quat(-46.0 - s * 22.0, 6.0, 4.0),
            (15, "rotation"): euler_deg_to_quat(58.0 + s * 26.0, 0.0, 0.0),
            (16, "rotation"): euler_deg_to_quat(-10.0 - c * 10.0, 0.0, 0.0),
            (17, "rotation"): euler_deg_to_quat(-46.0 + s * 22.0, -6.0, -4.0),
            (18, "rotation"): euler_deg_to_quat(58.0 - s * 26.0, 0.0, 0.0),
            (19, "rotation"): euler_deg_to_quat(-10.0 + c * 10.0, 0.0, 0.0),
        }
    make_loop("bike_pedal", 0.72, 12, eval_bike_pedal)

    def eval_bike_dismount(_ph, u):
        k = 1.0 - smoothstep(0.0, 1.0, u)
        swing = math.sin(u * math.pi)
        return {
            (1, "translation"): (0.0, hip_y - 0.12 * k, 0.0),
            (2, "rotation"): euler_deg_to_quat(12.0 * k, 0.0, 0.0),
            (3, "rotation"): euler_deg_to_quat(8.0 * k, 0.0, 0.0),
            (5, "rotation"): euler_deg_to_quat(-12.0 * k, 0.0, 0.0),
            (7, "rotation"): euler_deg_to_quat(-52.0 * k, 0.0, -8.0 * k - 4.0),
            (8, "rotation"): euler_deg_to_quat(-16.0 * k - 8.0, 0.0, 0.0),
            (11, "rotation"): euler_deg_to_quat(-52.0 * k, 0.0, 8.0 * k + 4.0),
            (12, "rotation"): euler_deg_to_quat(-16.0 * k - 8.0, 0.0, 0.0),
            (14, "rotation"): euler_deg_to_quat(-44.0 * k, 6.0 * k, 4.0 * k),
            (15, "rotation"): euler_deg_to_quat(56.0 * k, 0.0, 0.0),
            (17, "rotation"): euler_deg_to_quat(-44.0 * k - 16.0 * swing, -6.0 * k - 12.0 * swing, -4.0 * k - 10.0 * swing),
            (18, "rotation"): euler_deg_to_quat(56.0 * k, 0.0, 0.0),
        }
    make_loop("bike_dismount", 0.28, 8, eval_bike_dismount)

    # ==========================================================================
    # Phase 3.1 — Ambient NPC & Pedestrian Skeletal Animation Clips (14 clips)
    # ==========================================================================

    def eval_npc_stand_relaxed(ph, _u):
        s = math.sin(ph)
        c = math.cos(ph)
        return {
            (1, "translation"): (s * 0.014, hip_y - 0.008 + c * 0.004, 0.0),
            (1, "rotation"): euler_deg_to_quat(0.0, s * 2.5, s * 2.2),
            (2, "rotation"): euler_deg_to_quat(2.0 + s * 1.2, -s * 2.0, -s * 1.5),
            (3, "rotation"): euler_deg_to_quat(1.5, 0.0, 0.0),
            (5, "rotation"): euler_deg_to_quat(-1.5 + c * 2.0, s * 6.0, 0.0),
            (7, "rotation"): euler_deg_to_quat(4.0 + s * 2.0, 0.0, -5.0),
            (8, "rotation"): euler_deg_to_quat(-14.0, 0.0, 0.0),
            (11, "rotation"): euler_deg_to_quat(2.0 - s * 2.0, 0.0, 5.0),
            (12, "rotation"): euler_deg_to_quat(-18.0, 0.0, 0.0),
            (14, "rotation"): euler_deg_to_quat(-3.0, 3.0, 2.0),
            (15, "rotation"): euler_deg_to_quat(5.0, 0.0, 0.0),
            (17, "rotation"): euler_deg_to_quat(2.0, -3.0, -2.0),
            (18, "rotation"): euler_deg_to_quat(2.0, 0.0, 0.0),
        }
    make_loop("npc_stand_relaxed", 2.8, 12, eval_npc_stand_relaxed)

    def eval_npc_look_lr(ph, _u):
        # Smooth left-then-right head & shoulder traffic check before crossing road
        yaw = math.sin(ph) * 42.0
        chest_yaw = math.sin(ph) * 12.0
        return {
            (1, "translation"): (0.0, hip_y, 0.0),
            (2, "rotation"): euler_deg_to_quat(2.0, chest_yaw * 0.4, 0.0),
            (3, "rotation"): euler_deg_to_quat(2.0, chest_yaw * 0.6, 0.0),
            (4, "rotation"): euler_deg_to_quat(0.0, yaw * 0.35, 0.0),
            (5, "rotation"): euler_deg_to_quat(3.0, yaw * 0.65, 0.0),
            (7, "rotation"): euler_deg_to_quat(4.0, 0.0, -4.0),
            (8, "rotation"): euler_deg_to_quat(-14.0, 0.0, 0.0),
            (11, "rotation"): euler_deg_to_quat(4.0, 0.0, 4.0),
            (12, "rotation"): euler_deg_to_quat(-14.0, 0.0, 0.0),
        }
    make_loop("npc_look_lr", 2.4, 12, eval_npc_look_lr)

    def eval_npc_look_around(ph, _u):
        # Sightseeing / observing city landmarks with gentle head pitch & yaw
        s = math.sin(ph)
        c = math.cos(ph * 2.0)
        return {
            (1, "translation"): (0.0, hip_y + math.sin(ph * 2.0) * 0.004, 0.0),
            (2, "rotation"): euler_deg_to_quat(-2.0, s * 8.0, 0.0),
            (3, "rotation"): euler_deg_to_quat(-3.0, s * 10.0, 0.0),
            (4, "rotation"): euler_deg_to_quat(-4.0 - c * 4.0, s * 14.0, 0.0),
            (5, "rotation"): euler_deg_to_quat(-6.0 - c * 6.0, s * 22.0, s * 3.0),
            (7, "rotation"): euler_deg_to_quat(6.0, 0.0, -5.0),
            (8, "rotation"): euler_deg_to_quat(-16.0, 0.0, 0.0),
            (11, "rotation"): euler_deg_to_quat(6.0, 0.0, 5.0),
            (12, "rotation"): euler_deg_to_quat(-16.0, 0.0, 0.0),
        }
    make_loop("npc_look_around", 3.6, 12, eval_npc_look_around)

    def eval_npc_check_watch(_ph, u):
        # Raise left wrist briefly and look down at watch, then lower
        hold = math.sin(u * math.pi)
        k = smoothstep(0.0, 0.35, hold)
        return {
            (1, "translation"): (0.0, hip_y, 0.0),
            (2, "rotation"): euler_deg_to_quat(4.0 * k, -6.0 * k, 0.0),
            (3, "rotation"): euler_deg_to_quat(4.0 * k, -8.0 * k, 0.0),
            (5, "rotation"): euler_deg_to_quat(22.0 * k, -16.0 * k, 0.0),
            (7, "rotation"): euler_deg_to_quat(-42.0 * k, -18.0 * k, -12.0 * k - 4.0),
            (8, "rotation"): euler_deg_to_quat(-68.0 * k - 10.0, 0.0, 0.0),
            (11, "rotation"): euler_deg_to_quat(4.0, 0.0, 4.0),
            (12, "rotation"): euler_deg_to_quat(-12.0, 0.0, 0.0),
        }
    make_loop("npc_check_watch", 2.6, 12, eval_npc_check_watch)

    def eval_npc_phone_look(ph, _u):
        s = math.sin(ph)
        return {
            (1, "translation"): (0.0, hip_y - 0.005, 0.0),
            (2, "rotation"): euler_deg_to_quat(5.0, 0.0, 0.0),
            (3, "rotation"): euler_deg_to_quat(6.0, 0.0, 0.0),
            (4, "rotation"): euler_deg_to_quat(12.0, 0.0, 0.0),
            (5, "rotation"): euler_deg_to_quat(16.0 + s * 2.5, s * 3.0, 0.0),
            (7, "rotation"): euler_deg_to_quat(-24.0, -14.0, -8.0),
            (8, "rotation"): euler_deg_to_quat(-56.0, 0.0, 0.0),
            (11, "rotation"): euler_deg_to_quat(-34.0 + s * 2.0, 16.0, 10.0),
            (12, "rotation"): euler_deg_to_quat(-68.0 - s * 3.0, 0.0, 0.0),
        }
    make_loop("npc_phone_look", 2.8, 10, eval_npc_phone_look)

    def eval_npc_phone_call(ph, _u):
        s = math.sin(ph)
        c = math.cos(ph * 2.0)
        return {
            (1, "translation"): (s * 0.010, hip_y, 0.0),
            (2, "rotation"): euler_deg_to_quat(2.0, s * 4.0, 0.0),
            (3, "rotation"): euler_deg_to_quat(2.0, s * 5.0, 0.0),
            (5, "rotation"): euler_deg_to_quat(c * 5.0, s * 6.0, -4.0),
            (7, "rotation"): euler_deg_to_quat(-12.0 + s * 10.0, 0.0, -6.0),
            (8, "rotation"): euler_deg_to_quat(-28.0 - s * 12.0, 0.0, 0.0),
            # Right hand raised beside ear holding phone
            (11, "rotation"): euler_deg_to_quat(-74.0, 22.0, 18.0),
            (12, "rotation"): euler_deg_to_quat(-92.0, 0.0, 0.0),
        }
    make_loop("npc_phone_call", 2.6, 12, eval_npc_phone_call)

    def eval_npc_wait(ph, _u):
        s = math.sin(ph)
        return {
            (1, "translation"): (s * 0.016, hip_y - 0.006, 0.0),
            (1, "rotation"): euler_deg_to_quat(0.0, s * 3.0, s * 2.0),
            (2, "rotation"): euler_deg_to_quat(3.0, -s * 2.0, -s * 1.5),
            (5, "rotation"): euler_deg_to_quat(2.0, math.sin(ph * 0.5) * 14.0, 0.0),
            (7, "rotation"): euler_deg_to_quat(-18.0, -18.0, -8.0),
            (8, "rotation"): euler_deg_to_quat(-48.0, 0.0, 0.0),
            (11, "rotation"): euler_deg_to_quat(-18.0, 18.0, 8.0),
            (12, "rotation"): euler_deg_to_quat(-48.0, 0.0, 0.0),
            (14, "rotation"): euler_deg_to_quat(-2.0, 4.0, 2.0),
            (17, "rotation"): euler_deg_to_quat(2.0, -4.0, -2.0),
        }
    make_loop("npc_wait", 3.2, 12, eval_npc_wait)

    def eval_npc_talk(ph, _u):
        s = math.sin(ph)
        s2 = math.sin(ph * 2.0)
        return {
            (1, "translation"): (0.0, hip_y + abs(s) * 0.006, 0.0),
            (2, "rotation"): euler_deg_to_quat(3.0, s * 5.0, 0.0),
            (3, "rotation"): euler_deg_to_quat(2.0, s * 6.0, 0.0),
            (5, "rotation"): euler_deg_to_quat(s2 * 6.0, s * 8.0, s * 2.5),
            (7, "rotation"): euler_deg_to_quat(-26.0 - s * 14.0, -10.0, -10.0),
            (8, "rotation"): euler_deg_to_quat(-52.0 - s2 * 14.0, 0.0, 0.0),
            (11, "rotation"): euler_deg_to_quat(-24.0 + s * 14.0, 10.0, 10.0),
            (12, "rotation"): euler_deg_to_quat(-48.0 + s2 * 14.0, 0.0, 0.0),
        }
    make_loop("npc_talk", 2.2, 12, eval_npc_talk)

    def eval_npc_wave(ph, u):
        lift = smoothstep(0.0, 0.25, u) * (1.0 - smoothstep(0.75, 1.0, u))
        wag = math.sin(ph * 3.0) * 16.0 * lift
        return {
            (1, "translation"): (0.0, hip_y, 0.0),
            (2, "rotation"): euler_deg_to_quat(-2.0 * lift, -4.0 * lift, -3.0 * lift),
            (5, "rotation"): euler_deg_to_quat(-4.0 * lift, 4.0 * lift, 3.0 * lift),
            (7, "rotation"): euler_deg_to_quat(4.0, 0.0, -4.0),
            (8, "rotation"): euler_deg_to_quat(-12.0, 0.0, 0.0),
            # Right arm raised in friendly greeting wave
            (11, "rotation"): euler_deg_to_quat(-118.0 * lift, 10.0 * lift, 26.0 * lift + 4.0 + wag * 0.4),
            (12, "rotation"): euler_deg_to_quat(-42.0 * lift - 10.0, 0.0, wag),
        }
    make_loop("npc_wave", 1.5, 12, eval_npc_wave)

    def eval_npc_sit_idle(ph, _u):
        s = math.sin(ph)
        return {
            (1, "translation"): (0.0, hip_y - 0.36, -0.02),
            (2, "rotation"): euler_deg_to_quat(4.0 + s * 1.5, 0.0, 0.0),
            (3, "rotation"): euler_deg_to_quat(3.0, 0.0, 0.0),
            (5, "rotation"): euler_deg_to_quat(-2.0, s * 10.0, 0.0),
            (7, "rotation"): euler_deg_to_quat(-28.0, -8.0, -8.0),
            (8, "rotation"): euler_deg_to_quat(-42.0, 0.0, 0.0),
            (11, "rotation"): euler_deg_to_quat(-28.0, 8.0, 8.0),
            (12, "rotation"): euler_deg_to_quat(-42.0, 0.0, 0.0),
            (14, "rotation"): euler_deg_to_quat(-82.0, 4.0, 3.0),
            (15, "rotation"): euler_deg_to_quat(84.0, 0.0, 0.0),
            (16, "rotation"): euler_deg_to_quat(-2.0, 0.0, 0.0),
            (17, "rotation"): euler_deg_to_quat(-82.0, -4.0, -3.0),
            (18, "rotation"): euler_deg_to_quat(84.0, 0.0, 0.0),
            (19, "rotation"): euler_deg_to_quat(-2.0, 0.0, 0.0),
        }
    make_loop("npc_sit_idle", 3.0, 10, eval_npc_sit_idle)

    def eval_npc_stand_up(_ph, u):
        k = 1.0 - smoothstep(0.0, 1.0, u)
        lean = math.sin(u * math.pi) * 18.0
        return {
            (1, "translation"): (0.0, hip_y - 0.36 * k, -0.02 * k),
            (2, "rotation"): euler_deg_to_quat(4.0 * k + lean, 0.0, 0.0),
            (3, "rotation"): euler_deg_to_quat(3.0 * k + lean * 0.4, 0.0, 0.0),
            (5, "rotation"): euler_deg_to_quat(-lean * 0.5, 0.0, 0.0),
            (7, "rotation"): euler_deg_to_quat(-26.0 * k, 0.0, -6.0),
            (8, "rotation"): euler_deg_to_quat(-38.0 * k - 8.0, 0.0, 0.0),
            (11, "rotation"): euler_deg_to_quat(-26.0 * k, 0.0, 6.0),
            (12, "rotation"): euler_deg_to_quat(-38.0 * k - 8.0, 0.0, 0.0),
            (14, "rotation"): euler_deg_to_quat(-82.0 * k, 4.0 * k, 3.0 * k),
            (15, "rotation"): euler_deg_to_quat(84.0 * k, 0.0, 0.0),
            (17, "rotation"): euler_deg_to_quat(-82.0 * k, -4.0 * k, -3.0 * k),
            (18, "rotation"): euler_deg_to_quat(84.0 * k, 0.0, 0.0),
        }
    make_loop("npc_stand_up", 0.70, 10, eval_npc_stand_up)

    def eval_npc_stretch(_ph, u):
        k = math.sin(u * math.pi)
        return {
            (1, "translation"): (0.0, hip_y + 0.014 * k, 0.0),
            (2, "rotation"): euler_deg_to_quat(-10.0 * k, 0.0, 0.0),
            (3, "rotation"): euler_deg_to_quat(-8.0 * k, 0.0, 0.0),
            (5, "rotation"): euler_deg_to_quat(-12.0 * k, 0.0, 0.0),
            (7, "rotation"): euler_deg_to_quat(-122.0 * k, 0.0, -28.0 * k - 4.0),
            (8, "rotation"): euler_deg_to_quat(-26.0 * k - 8.0, 0.0, 0.0),
            (11, "rotation"): euler_deg_to_quat(-122.0 * k, 0.0, 28.0 * k + 4.0),
            (12, "rotation"): euler_deg_to_quat(-26.0 * k - 8.0, 0.0, 0.0),
        }
    make_loop("npc_stretch", 2.2, 12, eval_npc_stretch)

    def eval_npc_startled(_ph, u):
        k = math.sin(u * math.pi)
        return {
            (1, "translation"): (0.0, hip_y - 0.07 * k, -0.05 * k),
            (2, "rotation"): euler_deg_to_quat(-12.0 * k, 0.0, 0.0),
            (3, "rotation"): euler_deg_to_quat(-8.0 * k, 0.0, 0.0),
            (5, "rotation"): euler_deg_to_quat(8.0 * k, 0.0, 0.0),
            (7, "rotation"): euler_deg_to_quat(-68.0 * k, -10.0 * k, -16.0 * k - 4.0),
            (8, "rotation"): euler_deg_to_quat(-48.0 * k - 8.0, 0.0, 0.0),
            (11, "rotation"): euler_deg_to_quat(-68.0 * k, 10.0 * k, 16.0 * k + 4.0),
            (12, "rotation"): euler_deg_to_quat(-48.0 * k - 8.0, 0.0, 0.0),
            (14, "rotation"): euler_deg_to_quat(-16.0 * k, 0.0, 0.0),
            (15, "rotation"): euler_deg_to_quat(28.0 * k, 0.0, 0.0),
            (17, "rotation"): euler_deg_to_quat(12.0 * k, 0.0, 0.0),
            (18, "rotation"): euler_deg_to_quat(18.0 * k, 0.0, 0.0),
        }
    make_loop("npc_startled", 0.65, 10, eval_npc_startled)

    def eval_npc_sidestep(ph, _u):
        s = math.sin(ph)
        c = math.cos(ph)
        return {
            (1, "translation"): (s * 0.05, hip_y - 0.04 + abs(c) * 0.025, 0.0),
            (2, "rotation"): euler_deg_to_quat(6.0, 0.0, -s * 6.0),
            (5, "rotation"): euler_deg_to_quat(-4.0, s * 10.0, 0.0),
            (7, "rotation"): euler_deg_to_quat(-18.0, 0.0, -14.0),
            (8, "rotation"): euler_deg_to_quat(-32.0, 0.0, 0.0),
            (11, "rotation"): euler_deg_to_quat(-18.0, 0.0, 14.0),
            (12, "rotation"): euler_deg_to_quat(-32.0, 0.0, 0.0),
            (14, "rotation"): euler_deg_to_quat(-14.0, 0.0, max(0.0, s) * 24.0 + 4.0),
            (15, "rotation"): euler_deg_to_quat(22.0 + max(0.0, c) * 18.0, 0.0, 0.0),
            (17, "rotation"): euler_deg_to_quat(-14.0, 0.0, -max(0.0, -s) * 24.0 - 4.0),
            (18, "rotation"): euler_deg_to_quat(22.0 + max(0.0, -c) * 18.0, 0.0, 0.0),
        }
    make_loop("npc_sidestep", 0.60, 10, eval_npc_sidestep)

    return clips


# ==============================================================================
# Sculpted Humanoid Geometry & GLB Assembler
# ==============================================================================

def generate_character_glb(output_path, is_female=False):
    # Realistic human anatomical proportions (~1.77m Male, ~1.69m Female, soles flush at Y = 0.000m)
    scale = 0.955 if is_female else 1.000
    hip_y = 0.93 * scale
    spine_y = 1.08 * scale
    chest_y = 1.27 * scale
    neck_y = 1.44 * scale
    head_y = 1.54 * scale
    sh_y = 1.39 * scale
    sh_in_x = (0.082 if is_female else 0.095) * scale
    sh_out_x = (0.184 if is_female else 0.214) * scale
    # Subtle relaxed natural A-pose (~6 degrees outward from torso so arms never clip hips)
    elb_x = (0.214 if is_female else 0.244) * scale
    elb_y = 1.11 * scale
    wri_x = (0.232 if is_female else 0.260) * scale
    wri_y = 0.86 * scale
    hip_x = (0.096 if is_female else 0.100) * scale
    thigh_y = 0.89 * scale
    knee_y = 0.49 * scale
    ankle_y = 0.085 * scale

    bones = [
        ("Root",           -1, (0.0, 0.0, 0.0)),
        ("Hips",            0, (0.0, hip_y, 0.0)),
        ("Spine",           1, (0.0, spine_y, 0.0)),
        ("Chest",           2, (0.0, chest_y, 0.0)),
        ("Neck",            3, (0.0, neck_y, 0.0)),
        ("Head",            4, (0.0, head_y, 0.0)),
        ("LeftShoulder",    3, ( sh_in_x, sh_y, 0.0)),
        ("LeftUpperArm",    6, ( sh_out_x, sh_y, 0.0)),
        ("LeftForearm",     7, ( elb_x, elb_y, -0.014)),
        ("LeftHand",        8, ( wri_x, wri_y, 0.010)),
        ("RightShoulder",   3, (-sh_in_x, sh_y, 0.0)),
        ("RightUpperArm",  10, (-sh_out_x, sh_y, 0.0)),
        ("RightForearm",   11, (-elb_x, elb_y, -0.014)),
        ("RightHand",      12, (-wri_x, wri_y, 0.010)),
        ("LeftThigh",       1, ( hip_x, thigh_y, 0.0)),
        ("LeftShin",       14, ( hip_x, knee_y, 0.010)),
        ("LeftFoot",       15, ( hip_x, ankle_y, 0.0)),
        ("RightThigh",      1, (-hip_x, thigh_y, 0.0)),
        ("RightShin",      17, (-hip_x, knee_y, 0.010)),
        ("RightFoot",      18, (-hip_x, ankle_y, 0.0)),
    ]

    # Material indices (preserved exactly for CharacterRenderer customization slots):
    # 0: skin_face, 1: skin_body, 2: clothing_top, 3: clothing_bottom, 4: shoes, 5: hair
    p_head = PrimitiveBuilder("skin_head_neck", 0)
    p_hands = PrimitiveBuilder("skin_hands", 1)
    p_top = PrimitiveBuilder("clothing_top", 2)
    p_bottom = PrimitiveBuilder("clothing_bottom", 3)
    p_shoes = PrimitiveBuilder("shoes", 4)
    p_hair_fade = PrimitiveBuilder("hair_short_fade", 5)
    p_hair_wave = PrimitiveBuilder("hair_swept_wave", 5)
    p_hair_pony = PrimitiveBuilder("hair_ponytail", 5)

    # ------------------------------------------------------------------
    # 1. SCULPTED HUMAN HEAD, FACE, CHEEKBONES, JAW, NOSE, EARS & NECK
    # ------------------------------------------------------------------
    hw = (0.081 if is_female else 0.088) * scale
    hd = (0.094 if is_female else 0.100) * scale

    def head_shape(v_norm, _rx, _rz):
        def fn(ang, r_x, r_z):
            x = -math.sin(ang) * r_x
            z = -math.cos(ang) * r_z
            front = max(0.0, -math.cos(ang))
            # Sculpted nose bridge & tip
            nose_v = math.exp(-((v_norm - 0.525) / 0.044) ** 2)
            nose_ang = math.exp(-((ang - math.pi) / 0.21) ** 2)
            z += nose_v * nose_ang * (0.021 if is_female else 0.024) * scale
            # Brow ridge slightly proud
            brow_v = math.exp(-((v_norm - 0.39) / 0.030) ** 2)
            brow_ang = math.exp(-((ang - math.pi) / 0.62) ** 2)
            z += brow_v * brow_ang * (0.0055 if is_female else 0.0085) * scale
            # Gentle eye socket indentation
            eye_v = math.exp(-((v_norm - 0.445) / 0.024) ** 2)
            for sgn in (-1.0, 1.0):
                eye_ang = math.exp(-((ang - (math.pi + sgn * 0.42)) / 0.18) ** 2)
                z -= eye_v * eye_ang * 0.0065 * scale
            # Cheekbone fullness
            cheek_v = math.exp(-((v_norm - 0.54) / 0.045) ** 2)
            for sgn in (-1.0, 1.0):
                cheek_ang = math.exp(-((ang - (math.pi + sgn * 0.68)) / 0.28) ** 2)
                x += sgn * cheek_v * cheek_ang * 0.005 * scale
                z += cheek_v * cheek_ang * 0.005 * scale
            # Sculpted lip fullness
            lip_v = math.exp(-((v_norm - 0.63) / 0.022) ** 2)
            lip_ang = math.exp(-((ang - math.pi) / 0.26) ** 2)
            z += lip_v * lip_ang * (0.0095 if is_female else 0.0080) * scale
            # Chin & jawline taper (softer oval for female, firmer jaw for male)
            if v_norm > 0.60 and front > 0.15:
                chin_t = smoothstep(0.60, 0.77, v_norm)
                taper = 0.26 if is_female else 0.19
                x *= (1.0 - taper * chin_t * front)
                # Subtle chin forward projection
                chin_tip = math.exp(-((v_norm - 0.71) / 0.035) ** 2) * math.exp(-((ang - math.pi) / 0.30) ** 2)
                z += chin_tip * (0.006 if is_female else 0.009) * scale
            return (x, 0.0, z)
        return fn

    head_profile = [
        (-0.028, 0.68, 0.64, -0.008, 0.96, (3, 4, 0, 0), (0.65, 0.35, 0, 0)),
        ( 0.022, 0.55 if is_female else 0.59, 0.54 if is_female else 0.57, -0.006, 0.88, (4, 3, 0, 0), (0.85, 0.15, 0, 0)),
        ( 0.072, 0.53 if is_female else 0.57, 0.54 if is_female else 0.57, -0.002, 0.80, (4, 5, 0, 0), (0.55, 0.45, 0, 0)),
        # Crisp chin/jawline step forward from upper neck
        ( 0.094, 0.68 if is_female else 0.74, 0.78,  0.016, 0.73, (5, 4, 0, 0), (0.88, 0.12, 0, 0)),
        ( 0.128, 0.84 if is_female else 0.88, 0.90,  0.012, 0.64, (5, 0, 0, 0), (1.0,  0, 0, 0)),
        ( 0.166, 0.94, 0.96,  0.006, 0.54, (5, 0, 0, 0), (1.0,  0, 0, 0)),
        ( 0.200, 0.98, 0.98,  0.002, 0.45, (5, 0, 0, 0), (1.0,  0, 0, 0)),
        ( 0.236, 1.00, 1.00, -0.002, 0.35, (5, 0, 0, 0), (1.0,  0, 0, 0)),
        ( 0.274, 0.92, 0.94, -0.006, 0.22, (5, 0, 0, 0), (1.0,  0, 0, 0)),
        ( 0.304, 0.68, 0.72, -0.008, 0.11, (5, 0, 0, 0), (1.0,  0, 0, 0)),
        ( 0.322, 0.24, 0.28, -0.008, 0.02, (5, 0, 0, 0), (1.0,  0, 0, 0)),
    ]
    head_rings = []
    for dy, rxs, rzs, dz, vv, jts, wts in head_profile:
        head_rings.append({
            "center": (0.0, neck_y + dy * scale, dz * scale),
            "rx": hw * rxs,
            "rz": hd * rzs,
            "v": vv,
            "joints": jts,
            "weights": wts,
            "shape_fn": head_shape(vv, hw * rxs, hd * rzs),
        })
    p_head.add_loft(head_rings, radial_segments=24, cap_bottom=True, cap_top=True)

    # Sculpted Left & Right Ears — placed in p_hands (skin_body) so they use pure skin color with zero face-texture artifact!
    for sgn in (-1.0, 1.0):
        p_hands.add_ellipsoid(
            center=(sgn * hw * 0.96, neck_y + 0.190 * scale, -0.010 * scale),
            rx=0.013 * scale, ry=0.029 * scale, rz=0.018 * scale,
            joints=(5, 0, 0, 0), weights=(1.0, 0, 0, 0), segs=8, rings=6
        )

    # ------------------------------------------------------------------
    # 2. SCULPTED ANATOMICAL TORSO / TAILORED JACKET + SLEEVES
    # ------------------------------------------------------------------
    tw = (0.165 if is_female else 0.198) * scale
    td = (0.104 if is_female else 0.118) * scale
    waist_w = (0.122 if is_female else 0.158) * scale
    hip_hem_w = (0.172 if is_female else 0.174) * scale

    def torso_shape(v_norm, chest_bulge=0.0, back_curve=0.0):
        def fn(ang, rx, rz):
            s_a = -math.sin(ang)
            c_a = -math.cos(ang)
            x = math.copysign(abs(s_a) ** 0.92, s_a) * rx
            z = math.copysign(abs(c_a) ** 0.94, c_a) * rz
            if chest_bulge > 0.0:
                for side in (-1.0, 1.0):
                    pec_ang = math.exp(-((ang - (math.pi + side * 0.42)) / 0.34) ** 2)
                    z += pec_ang * chest_bulge * scale
            back = max(0.0, math.cos(ang))
            z += back * back_curve * scale
            return (x, 0.0, z)
        return fn

    # Jacket bottom hem sits cleanly outside pelvis (+0.010m clearance -> zero Z-fighting!)
    torso_rings = [
        {"center": (0.0, hip_y - 0.020 * scale, 0.000),      "rx": hip_hem_w * 1.07,"rz": td * 1.05, "v": 0.98, "joints": (1, 2, 0, 0), "weights": (0.85, 0.15, 0, 0),
         "shape_fn": torso_shape(0.98, 0.0, -0.004)},
        {"center": (0.0, hip_y + 0.055 * scale, 0.002),      "rx": hip_hem_w * 0.96,"rz": td * 0.97, "v": 0.84, "joints": (1, 2, 0, 0), "weights": (0.55, 0.45, 0, 0),
         "shape_fn": torso_shape(0.84, 0.0, 0.004)},
        {"center": (0.0, spine_y + 0.035 * scale, 0.004),    "rx": waist_w,         "rz": td * (0.86 if is_female else 0.90), "v": 0.67, "joints": (2, 1, 3, 0), "weights": (0.65, 0.20, 0.15, 0),
         "shape_fn": torso_shape(0.67, 0.0, 0.010 if is_female else 0.006)},
        {"center": (0.0, chest_y - 0.030 * scale, 0.008),    "rx": tw * (0.90 if is_female else 0.92), "rz": td * (1.08 if is_female else 1.03), "v": 0.48, "joints": (3, 2, 0, 0), "weights": (0.75, 0.25, 0, 0),
         "shape_fn": torso_shape(0.48, 0.024 if is_female else 0.012, -0.004)},
        {"center": (0.0, chest_y + 0.058 * scale, 0.008),    "rx": tw * 1.02,       "rz": td * (1.06 if is_female else 1.08), "v": 0.30, "joints": (3, 0, 0, 0), "weights": (1.0,  0, 0, 0),
         "shape_fn": torso_shape(0.30, 0.016 if is_female else 0.015, -0.008)},
        {"center": (0.0, sh_y + 0.006 * scale, -0.002),      "rx": tw * 1.01,       "rz": td * 0.88, "v": 0.14, "joints": (3, 4, 0, 0), "weights": (0.90, 0.10, 0, 0),
         "shape_fn": torso_shape(0.14, 0.0, -0.006)},
        {"center": (0.0, neck_y - 0.006 * scale, -0.005),    "rx": hw * 0.94,       "rz": hd * 0.80, "v": 0.04, "joints": (3, 4, 0, 0), "weights": (0.65, 0.35, 0, 0)},
        {"center": (0.0, neck_y + 0.032 * scale, -0.006),    "rx": hw * 0.78,       "rz": hd * 0.72, "v": 0.00, "joints": (4, 3, 0, 0), "weights": (0.65, 0.35, 0, 0)},
    ]
    p_top.add_loft(torso_rings, radial_segments=22, cap_bottom=True, cap_top=True)

    # Smooth Natural Deltoid Shoulders, Zipper-Free Woven Sleeves & Hands
    arm_r_sh = (0.047 if is_female else 0.058) * scale
    arm_r_bi = (0.043 if is_female else 0.053) * scale
    arm_r_elb = (0.038 if is_female else 0.046) * scale
    arm_r_fa = (0.036 if is_female else 0.044) * scale
    arm_r_wri = (0.030 if is_female else 0.036) * scale

    for side, j_sh, j_ua, j_fa, j_hd in ((1.0, 6, 7, 8, 9), (-1.0, 10, 11, 12, 13)):
        # Smooth deltoid blending naturally from trapezius into upper arm (no bumped shoulder pads)
        p_top.add_ellipsoid(
            center=(side * (sh_out_x - 0.018 * scale), sh_y - 0.020 * scale, 0.0),
            rx=arm_r_sh * 1.06, ry=arm_r_sh * 0.94, rz=arm_r_sh * 1.04,
            joints=(j_ua, 3, j_sh, 0), weights=(0.55, 0.30, 0.15, 0), segs=12, rings=8,
            u_offset=0.05, u_scale=0.25
        )
        # 6-ring sculpted sleeve mapped to pure twill UV band u in [0.05..0.30] (no front zipper!)
        arm_rings = [
            {"center": (side * wri_x, wri_y + 0.018 * scale,  0.008),  "rx": arm_r_wri * 1.05, "rz": arm_r_wri * 1.02, "v": 0.88, "joints": (j_fa, j_hd, 0, 0), "weights": (0.85, 0.15, 0, 0)},
            {"center": (side * (elb_x * 0.35 + wri_x * 0.65), elb_y * 0.35 + wri_y * 0.65, 0.001), "rx": (arm_r_fa + arm_r_wri) * 0.50, "rz": (arm_r_fa + arm_r_wri) * 0.49, "v": 0.74, "joints": (j_fa, 0, 0, 0), "weights": (1.0, 0, 0, 0)},
            {"center": (side * (elb_x * 0.75 + wri_x * 0.25), elb_y * 0.75 + wri_y * 0.25, -0.008), "rx": arm_r_fa, "rz": arm_r_fa * 1.02, "v": 0.60, "joints": (j_fa, j_ua, 0, 0), "weights": (0.85, 0.15, 0, 0)},
            {"center": (side * elb_x, elb_y, -0.014),                  "rx": arm_r_elb,        "rz": arm_r_elb * 1.02, "v": 0.48, "joints": (j_ua, j_fa, 0, 0), "weights": (0.50, 0.50, 0, 0)},
            {"center": (side * (sh_out_x * 0.5 + elb_x * 0.5), (sh_y + elb_y) * 0.5, -0.005), "rx": arm_r_bi, "rz": arm_r_bi * 1.05, "v": 0.28, "joints": (j_ua, 0, 0, 0), "weights": (1.0, 0, 0, 0)},
            {"center": (side * (sh_out_x - 0.006 * scale), sh_y - 0.018 * scale, 0.0), "rx": arm_r_sh, "rz": arm_r_sh * 1.02, "v": 0.12, "joints": (j_ua, j_sh, 3, 0), "weights": (0.70, 0.20, 0.10, 0)},
        ]
        p_top.add_loft(arm_rings, radial_segments=14, cap_bottom=True, cap_top=True, u_offset=0.05, u_scale=0.25)

        # Sculpted Human Hand (Wrist + Palm + Tapered Curled Fingers + Thumb)
        hand_rings = [
            {"center": (side * (wri_x - 0.008 * scale), wri_y - 0.152 * scale, 0.022), "rx": 0.010 * scale, "rz": 0.024 * scale, "v": 0.96, "joints": (j_hd, 0, 0, 0), "weights": (1.0, 0, 0, 0)},
            {"center": (side * (wri_x - 0.005 * scale), wri_y - 0.112 * scale, 0.024), "rx": 0.016 * scale, "rz": 0.036 * scale, "v": 0.65, "joints": (j_hd, 0, 0, 0), "weights": (1.0, 0, 0, 0)},
            {"center": (side * (wri_x - 0.001 * scale), wri_y - 0.052 * scale, 0.016), "rx": 0.021 * scale, "rz": 0.040 * scale, "v": 0.30, "joints": (j_hd, j_fa, 0, 0), "weights": (0.85, 0.15, 0, 0)},
            {"center": (side * wri_x,                   wri_y + 0.018 * scale, 0.008), "rx": arm_r_wri * 0.82,"rz": arm_r_wri * 0.84,"v": 0.02, "joints": (j_fa, j_hd, 0, 0), "weights": (0.65, 0.35, 0, 0)},
        ]
        p_hands.add_loft(hand_rings, radial_segments=12, cap_bottom=True, cap_top=True)
        # Sculpted Thumb pointing forward-inward
        p_hands.add_ellipsoid(
            center=(side * (wri_x - 0.016 * scale), wri_y - 0.066 * scale, 0.048 * scale),
            rx=0.011 * scale, ry=0.027 * scale, rz=0.013 * scale,
            joints=(j_hd, 0, 0, 0), weights=(1.0, 0, 0, 0), segs=8, rings=6
        )

    # ------------------------------------------------------------------
    # 3. SCULPTED PELVIS & CONTOURED TROUSERS / LEGS
    # ------------------------------------------------------------------
    # Pelvis tucks neatly inside jacket hem (no overlapping Z-fighting!)
    pelvis_rings = [
        {"center": (0.0, hip_y - 0.115 * scale, -0.004), "rx": hip_hem_w * 0.93, "rz": td * 0.92, "v": 0.24, "joints": (1, 14, 17, 0), "weights": (0.70, 0.15, 0.15, 0)},
        {"center": (0.0, hip_y - 0.032 * scale, -0.003), "rx": hip_hem_w * (1.00 if is_female else 0.98), "rz": td * (0.97 if is_female else 0.95), "v": 0.10, "joints": (1, 0, 0, 0), "weights": (1.0, 0, 0, 0)},
        {"center": (0.0, hip_y + 0.032 * scale,  0.000), "rx": hip_hem_w * 0.88, "rz": td * 0.86, "v": 0.00, "joints": (1, 2, 0, 0), "weights": (0.75, 0.25, 0, 0)},
    ]
    p_bottom.add_loft(pelvis_rings, radial_segments=20, cap_bottom=True, cap_top=True)

    thigh_r = (0.075 if is_female else 0.082) * scale
    knee_r = (0.053 if is_female else 0.059) * scale
    calf_r = (0.053 if is_female else 0.060) * scale
    ankle_r = (0.041 if is_female else 0.046) * scale

    for side, j_th, j_sh, j_ft in ((1.0, 14, 15, 16), (-1.0, 17, 18, 19)):
        lx = side * hip_x
        # 6-ring sculpted trouser leg (Ankle Hem -> Lower Shin -> Calf Muscle -> Knee -> Mid Thigh -> Upper Thigh)
        leg_rings = [
            {"center": (lx, ankle_y + 0.012 * scale, -0.004), "rx": ankle_r * 1.06, "rz": ankle_r * 1.12, "v": 0.98, "joints": (j_sh, j_ft, 0, 0), "weights": (0.80, 0.20, 0, 0)},
            {"center": (lx, 0.21 * scale, -0.008),            "rx": ankle_r * 1.12, "rz": ankle_r * 1.18, "v": 0.84, "joints": (j_sh, 0, 0, 0),    "weights": (1.0, 0, 0, 0)},
            {"center": (lx, 0.34 * scale, -0.014),            "rx": calf_r,         "rz": calf_r * 1.08,  "v": 0.68, "joints": (j_sh, 0, 0, 0),    "weights": (1.0, 0, 0, 0)},
            {"center": (lx, knee_y,        0.008),            "rx": knee_r,         "rz": knee_r * 1.04,  "v": 0.50, "joints": (j_th, j_sh, 0, 0), "weights": (0.50, 0.50, 0, 0)},
            {"center": (lx, 0.69 * scale,  0.005),            "rx": thigh_r * 0.90, "rz": thigh_r * 0.96, "v": 0.28, "joints": (j_th, 0, 0, 0),    "weights": (1.0, 0, 0, 0)},
            {"center": (lx, thigh_y + 0.01 * scale, -0.002),  "rx": thigh_r,        "rz": thigh_r * 1.02, "v": 0.06, "joints": (j_th, 1, 0, 0),    "weights": (0.68, 0.32, 0, 0)},
        ]
        p_bottom.add_loft(leg_rings, radial_segments=16, cap_bottom=True, cap_top=True)

        # ------------------------------------------------------------------
        # 4. SCULPTED ATHLETIC SNEAKERS (flat rubber sole flush at Y = 0.000m!)
        # ------------------------------------------------------------------
        shoe_w = (0.047 if is_female else 0.053) * scale

        def shoe_shape(toe_taper=0.14):
            def fn(ang, rx, rz):
                x = -math.sin(ang) * rx
                z = -math.cos(ang) * rz
                # Taper toe slightly at front (+Z) and broaden heel stably at back (-Z)
                front = max(0.0, -math.cos(ang))
                x *= (1.0 - toe_taper * front)
                return (x, 0.0, z)
            return fn

        shoe_rings = [
            {"center": (lx, 0.000,                   0.044 * scale), "rx": shoe_w * 0.96, "rz": 0.130 * scale, "v": 0.98, "joints": (j_ft, 0, 0, 0),    "weights": (1.0, 0, 0, 0),
             "shape_fn": shoe_shape(0.12)},
            {"center": (lx, 0.024 * scale,           0.048 * scale), "rx": shoe_w * 1.03, "rz": 0.134 * scale, "v": 0.76, "joints": (j_ft, 0, 0, 0),    "weights": (1.0, 0, 0, 0),
             "shape_fn": shoe_shape(0.14)},
            {"center": (lx, 0.050 * scale,           0.036 * scale), "rx": shoe_w * 0.90, "rz": 0.114 * scale, "v": 0.45, "joints": (j_ft, 0, 0, 0),    "weights": (1.0, 0, 0, 0),
             "shape_fn": shoe_shape(0.18)},
            {"center": (lx, 0.078 * scale,           0.008 * scale), "rx": ankle_r * 1.08,"rz": 0.074 * scale, "v": 0.18, "joints": (j_ft, j_sh, 0, 0), "weights": (0.75, 0.25, 0, 0)},
            {"center": (lx, ankle_y + 0.022 * scale, -0.004),        "rx": ankle_r * 0.96,"rz": ankle_r * 1.02,"v": 0.02, "joints": (j_sh, j_ft, 0, 0), "weights": (0.65, 0.35, 0, 0)},
        ]
        p_shoes.add_loft(shoe_rings, radial_segments=16, cap_bottom=True, cap_top=True)

    # ------------------------------------------------------------------
    # 5. THREE SCULPTED 3D HAIRSTYLE PRIMITIVES (skinned to Head bone 5)
    # ------------------------------------------------------------------
    def make_hair_cap_shape(back_drop, front_lift, side_flare, wave_amp=0.0):
        def fn(ang, rx, rz):
            x = -math.sin(ang) * rx * side_flare
            z = -math.cos(ang) * rz
            front = max(0.0, -math.cos(ang))
            back = max(0.0, math.cos(ang))
            y_off = front * front_lift - back * back_drop
            if wave_amp > 0.0:
                w = math.sin(ang * 5.0) * wave_amp
                x += -math.sin(ang) * w
                z += -math.cos(ang) * w
            return (x, y_off, z)
        return fn

    # Style 0: Short Modern Textured Fade (clean forehead hairline, textured crown)
    fade_rings = [
        {"center": (0.0, neck_y + 0.206 * scale, -0.016 * scale), "rx": hw * 1.03, "rz": hd * 1.02, "v": 0.90, "joints": (5, 0, 0, 0), "weights": (1.0, 0, 0, 0),
         "shape_fn": make_hair_cap_shape(0.048 * scale, 0.058 * scale, 1.00)},
        {"center": (0.0, neck_y + 0.256 * scale, -0.007 * scale), "rx": hw * 1.07, "rz": hd * 1.07, "v": 0.56, "joints": (5, 0, 0, 0), "weights": (1.0, 0, 0, 0),
         "shape_fn": make_hair_cap_shape(0.020 * scale, 0.018 * scale, 1.02, 0.002 * scale)},
        {"center": (0.0, neck_y + 0.305 * scale, -0.002 * scale), "rx": hw * 0.92, "rz": hd * 0.95, "v": 0.24, "joints": (5, 0, 0, 0), "weights": (1.0, 0, 0, 0),
         "shape_fn": make_hair_cap_shape(0.005 * scale, 0.005 * scale, 1.02, 0.002 * scale)},
        {"center": (0.0, neck_y + 0.338 * scale, -0.005 * scale), "rx": hw * 0.42, "rz": hd * 0.46, "v": 0.04, "joints": (5, 0, 0, 0), "weights": (1.0, 0, 0, 0)},
    ]
    p_hair_fade.add_loft(fade_rings, radial_segments=20, cap_bottom=True, cap_top=True)

    # Style 1: Layered Swept Wave / Medium Hair (fuller sides & back, open face)
    wave_rings = [
        {"center": (0.0, neck_y + 0.135 * scale, -0.028 * scale), "rx": hw * 1.14, "rz": hd * 1.06, "v": 0.96, "joints": (5, 4, 0, 0), "weights": (0.85, 0.15, 0, 0),
         "shape_fn": make_hair_cap_shape(0.048 * scale, 0.128 * scale, 1.04, 0.003 * scale)},
        {"center": (0.0, neck_y + 0.212 * scale, -0.016 * scale), "rx": hw * 1.17, "rz": hd * 1.12, "v": 0.64, "joints": (5, 0, 0, 0), "weights": (1.0, 0, 0, 0),
         "shape_fn": make_hair_cap_shape(0.022 * scale, 0.056 * scale, 1.05, 0.003 * scale)},
        {"center": (0.0, neck_y + 0.284 * scale, -0.003 * scale), "rx": hw * 1.10, "rz": hd * 1.10, "v": 0.32, "joints": (5, 0, 0, 0), "weights": (1.0, 0, 0, 0),
         "shape_fn": make_hair_cap_shape(0.008 * scale, 0.012 * scale, 1.02, 0.002 * scale)},
        {"center": (0.0, neck_y + 0.346 * scale, -0.005 * scale), "rx": hw * 0.56, "rz": hd * 0.60, "v": 0.05, "joints": (5, 0, 0, 0), "weights": (1.0, 0, 0, 0)},
    ]
    p_hair_wave.add_loft(wave_rings, radial_segments=20, cap_bottom=True, cap_top=True)

    # Style 2: Sleek Pulled-Back Cap + Sculpted High Ponytail
    p_hair_pony.add_loft(fade_rings, radial_segments=18, cap_bottom=True, cap_top=True)
    pony_rings = [
        {"center": (0.0, neck_y + 0.045 * scale, -0.158 * scale), "rx": 0.016 * scale, "rz": 0.018 * scale, "v": 0.98, "joints": (5, 3, 0, 0), "weights": (0.75, 0.25, 0, 0)},
        {"center": (0.0, neck_y + 0.125 * scale, -0.172 * scale), "rx": 0.042 * scale, "rz": 0.044 * scale, "v": 0.68, "joints": (5, 4, 0, 0), "weights": (0.85, 0.15, 0, 0)},
        {"center": (0.0, neck_y + 0.210 * scale, -0.156 * scale), "rx": 0.048 * scale, "rz": 0.050 * scale, "v": 0.36, "joints": (5, 0, 0, 0), "weights": (1.0, 0, 0, 0)},
        {"center": (0.0, neck_y + 0.262 * scale, -0.112 * scale), "rx": 0.032 * scale, "rz": 0.034 * scale, "v": 0.12, "joints": (5, 0, 0, 0), "weights": (1.0, 0, 0, 0)},
        {"center": (0.0, neck_y + 0.272 * scale, -0.088 * scale), "rx": 0.022 * scale, "rz": 0.024 * scale, "v": 0.02, "joints": (5, 0, 0, 0), "weights": (1.0, 0, 0, 0)},
    ]
    p_hair_pony.add_loft(pony_rings, radial_segments=14, cap_bottom=True, cap_top=True)

    # ==================================================================
    # Pack Binary Buffer, Accessors, Textures, Materials, Skin & Clips
    # ==================================================================
    bin_blob = bytearray()
    buffer_views = []
    accessors = []

    def append_bytes(data, target=None):
        while len(bin_blob) % 4 != 0:
            bin_blob.append(0)
        offset = len(bin_blob)
        bin_blob.extend(data)
        bv = {"buffer": 0, "byteOffset": offset, "byteLength": len(data)}
        if target is not None:
            bv["target"] = target
        bv_idx = len(buffer_views)
        buffer_views.append(bv)
        return bv_idx

    def add_accessor(bv_idx, comp_type, count, acc_type, min_v=None, max_v=None):
        acc = {
            "bufferView": bv_idx,
            "componentType": comp_type,
            "count": count,
            "type": acc_type,
        }
        if min_v is not None:
            acc["min"] = min_v
        if max_v is not None:
            acc["max"] = max_v
        idx = len(accessors)
        accessors.append(acc)
        return idx

    # Embed crisp PNG textures (512 face, 256 cloth/denim/hair/shoe, 128 normal)
    png_assets = [
        ("face_skin", make_face_skin_texture(is_female=is_female, size=512)),
        ("jacket_cloth", make_fabric_texture("jacket", size=256)),
        ("denim_cloth", make_fabric_texture("denim", size=256)),
        ("hair_strands", make_fabric_texture("hair", size=256)),
        ("shoe_upper", make_fabric_texture("shoe", size=256)),
        ("fabric_normal", make_fabric_normal_map(strength=0.90, size=128)),
    ]
    images = []
    textures = []
    for name, png_bytes in png_assets:
        bv_idx = append_bytes(png_bytes)
        images.append({"name": name, "bufferView": bv_idx, "mimeType": "image/png"})
        textures.append({"sampler": 0, "source": len(images) - 1})

    samplers = [{"magFilter": 9729, "minFilter": 9987, "wrapS": 10497, "wrapT": 10497}]

    materials = [
        {
            "name": "skin_face",
            "pbrMetallicRoughness": {
                "baseColorFactor": [1.0, 1.0, 1.0, 1.0],
                "baseColorTexture": {"index": 0},
                "metallicFactor": 0.0,
                "roughnessFactor": 0.60,
            },
        },
        {
            "name": "skin_body",
            "pbrMetallicRoughness": {
                "baseColorFactor": [1.0, 1.0, 1.0, 1.0],
                "metallicFactor": 0.0,
                "roughnessFactor": 0.62,
            },
        },
        {
            "name": "clothing_top",
            "pbrMetallicRoughness": {
                "baseColorFactor": [1.0, 1.0, 1.0, 1.0],
                "baseColorTexture": {"index": 1},
                "metallicFactor": 0.04,
                "roughnessFactor": 0.72,
            },
            "normalTexture": {"index": 5, "scale": 0.60},
        },
        {
            "name": "clothing_bottom",
            "pbrMetallicRoughness": {
                "baseColorFactor": [1.0, 1.0, 1.0, 1.0],
                "baseColorTexture": {"index": 2},
                "metallicFactor": 0.02,
                "roughnessFactor": 0.80,
            },
            "normalTexture": {"index": 5, "scale": 0.70},
        },
        {
            "name": "shoes",
            "pbrMetallicRoughness": {
                "baseColorFactor": [1.0, 1.0, 1.0, 1.0],
                "baseColorTexture": {"index": 4},
                "metallicFactor": 0.04,
                "roughnessFactor": 0.54,
            },
            "normalTexture": {"index": 5, "scale": 0.45},
        },
        {
            "name": "hair",
            "pbrMetallicRoughness": {
                "baseColorFactor": [1.0, 1.0, 1.0, 1.0],
                "baseColorTexture": {"index": 3},
                "metallicFactor": 0.03,
                "roughnessFactor": 0.46,
            },
            "normalTexture": {"index": 5, "scale": 0.50},
        },
    ]

    all_prims = [p_head, p_hands, p_top, p_bottom, p_shoes, p_hair_fade, p_hair_wave, p_hair_pony]
    gltf_primitives = []
    total_verts = 0
    total_tris = 0

    for pb in all_prims:
        n_v = len(pb.positions)
        assert n_v < 65535, f"Primitive {pb.name} exceeds uint16 vertex limit ({n_v})"
        for idx_val in pb.indices:
            assert 0 <= idx_val < n_v, f"Out-of-bounds index {idx_val} in {pb.name} (n_v={n_v})"
        total_verts += n_v
        total_tris += len(pb.indices) // 3

        pos_bytes = bytearray()
        min_p = [1e9, 1e9, 1e9]
        max_p = [-1e9, -1e9, -1e9]
        for x, y, z in pb.positions:
            pos_bytes.extend(struct.pack("<fff", x, y, z))
            min_p[0] = min(min_p[0], x); min_p[1] = min(min_p[1], y); min_p[2] = min(min_p[2], z)
            max_p[0] = max(max_p[0], x); max_p[1] = max(max_p[1], y); max_p[2] = max(max_p[2], z)

        norm_bytes = b"".join(struct.pack("<fff", *n) for n in pb.normals)
        uv_bytes = b"".join(struct.pack("<ff", *uv) for uv in pb.uvs)
        jnt_bytes = b"".join(struct.pack("<BBBB", *j) for j in pb.joints)
        wt_bytes = b"".join(struct.pack("<ffff", *w) for w in pb.weights)
        idx_bytes = b"".join(struct.pack("<H", i) for i in pb.indices)

        acc_pos = add_accessor(append_bytes(pos_bytes, 34962), 5126, n_v, "VEC3", min_p, max_p)
        acc_norm = add_accessor(append_bytes(norm_bytes, 34962), 5126, n_v, "VEC3")
        acc_uv = add_accessor(append_bytes(uv_bytes, 34962), 5126, n_v, "VEC2")
        acc_jnt = add_accessor(append_bytes(jnt_bytes, 34962), 5121, n_v, "VEC4")
        acc_wt = add_accessor(append_bytes(wt_bytes, 34962), 5126, n_v, "VEC4")
        acc_idx = add_accessor(append_bytes(idx_bytes, 34963), 5123, len(pb.indices), "SCALAR")

        gltf_primitives.append({
            "attributes": {
                "POSITION": acc_pos,
                "NORMAL": acc_norm,
                "TEXCOORD_0": acc_uv,
                "JOINTS_0": acc_jnt,
                "WEIGHTS_0": acc_wt,
            },
            "indices": acc_idx,
            "material": pb.material_idx,
            "extras": {"slotName": pb.name},
        })

    # Build Nodes: 0..19 are joints; node 20 is the skinned character mesh node
    nodes = []
    children_map = {i: [] for i in range(len(bones))}
    for idx, (_name, parent, _wpos) in enumerate(bones):
        if parent >= 0:
            children_map[parent].append(idx)

    for idx, (name, parent, wpos) in enumerate(bones):
        if parent >= 0:
            pw = bones[parent][2]
            rel = [wpos[0] - pw[0], wpos[1] - pw[1], wpos[2] - pw[2]]
        else:
            rel = [wpos[0], wpos[1], wpos[2]]
        node = {"name": name, "translation": rel, "rotation": [0.0, 0.0, 0.0, 1.0], "scale": [1.0, 1.0, 1.0]}
        if children_map[idx]:
            node["children"] = children_map[idx]
        nodes.append(node)

    mesh_node_idx = len(nodes)
    nodes.append({"name": "CharacterMesh", "mesh": 0, "skin": 0})

    # Inverse Bind Matrices (column-major 4x4 translation(-worldPos))
    ibm_bytes = bytearray()
    for _name, _parent, (wx, wy, wz) in bones:
        mat = [
            1.0, 0.0, 0.0, 0.0,
            0.0, 1.0, 0.0, 0.0,
            0.0, 0.0, 1.0, 0.0,
            -wx, -wy, -wz, 1.0,
        ]
        ibm_bytes.extend(struct.pack("<16f", *mat))
    acc_ibm = add_accessor(append_bytes(ibm_bytes), 5126, len(bones), "MAT4")

    skins = [{
        "name": "HumanoidSkeleton",
        "inverseBindMatrices": acc_ibm,
        "skeleton": 0,
        "joints": list(range(len(bones))),
    }]

    # Build Embedded Skeletal Animations
    raw_clips = build_animation_clips(hip_y)
    gltf_animations = []
    for clip_name, (times, tracks) in raw_clips.items():
        t_bytes = b"".join(struct.pack("<f", t) for t in times)
        acc_time = add_accessor(append_bytes(t_bytes), 5126, len(times), "SCALAR", [times[0]], [times[-1]])
        samplers_list = []
        channels_list = []
        for (joint_idx, path), vals in tracks.items():
            if path == "translation":
                v_bytes = b"".join(struct.pack("<fff", *v) for v in vals)
                acc_val = add_accessor(append_bytes(v_bytes), 5126, len(vals), "VEC3")
            else:
                v_bytes = b"".join(struct.pack("<ffff", *v) for v in vals)
                acc_val = add_accessor(append_bytes(v_bytes), 5126, len(vals), "VEC4")
            s_idx = len(samplers_list)
            samplers_list.append({"input": acc_time, "interpolation": "LINEAR", "output": acc_val})
            channels_list.append({"sampler": s_idx, "target": {"node": joint_idx, "path": path}})
        gltf_animations.append({"name": clip_name, "channels": channels_list, "samplers": samplers_list})

    while len(bin_blob) % 4 != 0:
        bin_blob.append(0)

    gltf_doc = {
        "asset": {
            "version": "2.0",
            "generator": "Project Infinity Original Sculpted Humanoid Generator v2.1-R1",
            "copyright": "Original Asset — Project Infinity: Open World",
        },
        "scene": 0,
        "scenes": [{"name": "CharacterScene", "nodes": [0, mesh_node_idx]}],
        "nodes": nodes,
        "meshes": [{"name": "HumanoidMesh", "primitives": gltf_primitives}],
        "skins": skins,
        "animations": gltf_animations,
        "materials": materials,
        "textures": textures,
        "images": images,
        "samplers": samplers,
        "accessors": accessors,
        "bufferViews": buffer_views,
        "buffers": [{"byteLength": len(bin_blob)}],
    }

    json_bytes = json.dumps(gltf_doc, separators=(",", ":")).encode("utf-8")
    while len(json_bytes) % 4 != 0:
        json_bytes += b" "

    total_length = 12 + 8 + len(json_bytes) + 8 + len(bin_blob)
    glb_header = struct.pack("<III", 0x46546C67, 2, total_length)
    json_chunk = struct.pack("<II", len(json_bytes), 0x4E4F534A) + json_bytes
    bin_chunk = struct.pack("<II", len(bin_blob), 0x004E4942) + bin_blob

    os.makedirs(os.path.dirname(output_path), exist_ok=True)
    with open(output_path, "wb") as f:
        f.write(glb_header)
        f.write(json_chunk)
        f.write(bin_chunk)

    print(
        f"Generated {output_path}: {total_length / 1024:.1f} KB | "
        f"{total_verts} verts | {total_tris} tris | {len(bones)} joints | "
        f"{len(gltf_animations)} animations | {len(images)} embedded PNGs"
    )


if __name__ == "__main__":
    generate_character_glb("app/src/main/assets/models/character_male.glb", is_female=False)
    generate_character_glb("app/src/main/assets/models/character_female.glb", is_female=True)
