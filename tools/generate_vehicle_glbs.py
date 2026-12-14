#!/usr/bin/env python3
"""
Project Infinity: Open World — Original glTF 2.0 (.glb) 3D Vehicle Asset Generator (Phase 2.3).

Generates 8 distinct, 100% original, legally owned, spec-compliant binary glTF 2.0 (.glb)
vehicle models into `app/src/main/assets/models/vehicles/`:
  1. vehicle_sports_car.glb        (Veloce Apex GT)
  2. vehicle_luxury_sedan.glb      (Aurelia Sovereign)
  3. vehicle_compact_hatchback.glb (Kova Pulse)
  4. vehicle_suv.glb               (Titan Ridge X)
  5. vehicle_pickup_truck.glb      (Bramwell Hauler)
  6. vehicle_delivery_van.glb      (Metro Cargo V8)
  7. vehicle_motorcycle.glb        (Strada Volt 900)
  8. vehicle_bicycle.glb           (Veloce Trail 21)

Features:
- Curved multi-station lofted vehicle bodywork (never crude boxes), wheel arches, bumpers,
  windshield & cabin glass, side mirrors, door handles, interior seats, dashboard, exhausts,
  fictional license plates, separate hinged driver door (`door_fl`), rotatable steering wheel
  (`steering_wheel`) or handlebars (`handlebars`), bicycle crank/pedals (`crank_pedals`),
  emissive light clusters (`lights_head`, `lights_brake`, `lights_reverse`, `lights_ind_left`,
  `lights_ind_right`), separate reusable centered wheel (`wheel_tire` + `wheel_rim`), and
  lightweight distant `lod1_proxy` silhouette.
- Embedded procedural RGBA8 PNG textures (metallic paint microflake, tire tread & sidewall,
  dashboard/plate detail).
- Strictly validated UNSIGNED_SHORT indices, finite unit normals, and clean UVs.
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


def make_paint_texture(size=128):
    """Subtle metallic flake neutral white base texture (tinted at runtime by vehicle paint)."""
    buf = bytearray(size * size * 4)
    for y in range(size):
        for x in range(size):
            # Deterministic subtle metallic micro-grain & panel sheen
            h = ((x * 73856093) ^ (y * 19349663)) & 0xFF
            flake = 238 + (h % 16)
            seam = 0
            if x == 0 or y == 0:
                seam = -14
            v = clamp255(flake + seam)
            i = (y * size + x) * 4
            buf[i] = v
            buf[i + 1] = v
            buf[i + 2] = clamp255(v + 2)
            buf[i + 3] = 255
    return encode_png_rgba(size, size, buf)


def make_tire_texture(size=128):
    """Dark rubber tread blocks and subtle sidewall branding ring."""
    buf = bytearray(size * size * 4)
    for y in range(size):
        v = y / float(size - 1)
        for x in range(size):
            u = x / float(size - 1)
            chevron = math.sin((u * 14.0 + abs(v - 0.5) * 6.0) * math.pi * 2.0)
            groove = -14 if chevron > 0.35 else 0
            rib = 10 if (0.18 < v < 0.24 or 0.76 < v < 0.82) else 0
            base = clamp255(44 + groove + rib)
            i = (y * size + x) * 4
            buf[i] = base
            buf[i + 1] = base
            buf[i + 2] = clamp255(base + 3)
            buf[i + 3] = 255
    return encode_png_rgba(size, size, buf)


def make_trim_plate_texture(plate_seed=1, size=128):
    """Dark automotive trim, carbon mesh & subtle grille vents."""
    buf = bytearray(size * size * 4)
    for y in range(size):
        for x in range(size):
            mesh = ((x // 4 + y // 4) % 2) * 14
            stripe = 18 if (y % 12 < 3) else 0
            val = clamp255(168 + mesh + stripe + (plate_seed % 7))
            i = (y * size + x) * 4
            buf[i] = val
            buf[i + 1] = val
            buf[i + 2] = clamp255(val + 4)
            buf[i + 3] = 255
    return encode_png_rgba(size, size, buf)


# ==============================================================================
# Mesh Builder Helpers (Curved Lofts, Tapered Tubes, Chamfered Shells, Wheels)
# ==============================================================================

class MeshBuf:
    def __init__(self):
        self.pos = []   # flat x,y,z
        self.norm = []  # flat nx,ny,nz
        self.uv = []    # flat u,v
        self.idx = []   # flat i0,i1,i2

    def vertex_count(self):
        return len(self.pos) // 3

    def add_vert(self, x, y, z, nx, ny, nz, u, v):
        l = math.sqrt(nx * nx + ny * ny + nz * nz)
        if l > 1e-6:
            nx, ny, nz = nx / l, ny / l, nz / l
        else:
            nx, ny, nz = 0.0, 1.0, 0.0
        idx = self.vertex_count()
        self.pos.extend((float(x), float(y), float(z)))
        self.norm.extend((float(nx), float(ny), float(nz)))
        self.uv.extend((float(u), float(v)))
        return idx

    def add_tri(self, a, b, c):
        self.idx.extend((a, b, c))

    def add_quad(self, a, b, c, d):
        self.idx.extend((a, b, c, a, c, d))

    def add_flat_quad(self, p0, p1, p2, p3, uv_scale=(1.0, 1.0)):
        ux, uy, uz = p1[0] - p0[0], p1[1] - p0[1], p1[2] - p0[2]
        vx, vy, vz = p3[0] - p0[0], p3[1] - p0[1], p3[2] - p0[2]
        nx = uy * vz - uz * vy
        ny = uz * vx - ux * vz
        nz = ux * vy - uy * vx
        a = self.add_vert(p0[0], p0[1], p0[2], nx, ny, nz, 0.0, 0.0)
        b = self.add_vert(p1[0], p1[1], p1[2], nx, ny, nz, uv_scale[0], 0.0)
        c = self.add_vert(p2[0], p2[1], p2[2], nx, ny, nz, uv_scale[0], uv_scale[1])
        d = self.add_vert(p3[0], p3[1], p3[2], nx, ny, nz, 0.0, uv_scale[1])
        self.add_quad(a, b, c, d)

    def add_box(self, cx, cy, cz, sx, sy, sz, rot_x=0.0, rot_y=0.0, rot_z=0.0):
        hx, hy, hz = sx * 0.5, sy * 0.5, sz * 0.5
        corners = [
            (-hx, -hy, -hz), (hx, -hy, -hz), (hx, hy, -hz), (-hx, hy, -hz),
            (-hx, -hy,  hz), (hx, -hy,  hz), (hx, hy,  hz), (-hx, hy,  hz),
        ]
        rx, ry, rz = math.radians(rot_x), math.radians(rot_y), math.radians(rot_z)
        crx, srx = math.cos(rx), math.sin(rx)
        cry, sry = math.cos(ry), math.sin(ry)
        crz, srz = math.cos(rz), math.sin(rz)

        def xform(pt):
            x, y, z = pt
            # X rot
            y, z = y * crx - z * srx, y * srx + z * crx
            # Z rot
            x, y = x * crz - y * srz, x * srz + y * crz
            # Y rot
            x, z = x * cry + z * sry, -x * sry + z * cry
            return (x + cx, y + cy, z + cz)

        p = [xform(c) for c in corners]
        faces = [
            (4, 5, 6, 7),  # +Z
            (1, 0, 3, 2),  # -Z
            (5, 1, 2, 6),  # +X
            (0, 4, 7, 3),  # -X
            (7, 6, 2, 3),  # +Y
            (0, 1, 5, 4),  # -Y
        ]
        for f in faces:
            self.add_flat_quad(p[f[0]], p[f[1]], p[f[2]], p[f[3]])

    def add_curved_loft(self, stations, radial_steps=16):
        """
        Builds a smooth, curved, automotive-sculpted 3D fuselage from longitudinal cross-section
        stations: each station is (z, y_bottom, y_top, half_width, top_taper, roundness).
        Creates closed rounded front/rear endcaps and smooth shaded side/hood/roof curvature.
        """
        rings = []
        n_st = len(stations)
        for si, (z, y0, y1, hw, top_taper, roundness) in enumerate(stations):
            ring = []
            cy = 0.5 * (y0 + y1)
            hy = max(0.02, 0.5 * (y1 - y0))
            for ri in range(radial_steps):
                theta = (2.0 * math.pi * ri) / radial_steps
                ct = math.cos(theta)
                st = math.sin(theta)
                # Superellipse cross-section for sleek curved fenders, beltline & tumbled-in cabin
                p = roundness
                sx = math.copysign(abs(ct) ** p, ct)
                sy = math.copysign(abs(st) ** p, st)
                # Taper width smoothly toward top (greenhouse / tumblehome)
                top_factor = max(0.0, sy)
                w_local = hw * (1.0 - (1.0 - top_taper) * (top_factor ** 1.3))
                px = sx * w_local
                py = cy + sy * hy
                # Outward smooth normal
                nx = ct / max(0.15, w_local)
                ny = st / max(0.15, hy)
                nz = 0.0
                if si == 0:
                    nz = -0.35
                elif si == n_st - 1:
                    nz = 0.35
                u = ri / float(radial_steps)
                v = si / float(max(1, n_st - 1))
                ring.append(self.add_vert(px, py, z, nx, ny, nz, u, v))
            rings.append(ring)

        for si in range(n_st - 1):
            r0 = rings[si]
            r1 = rings[si + 1]
            for ri in range(radial_steps):
                rn = (ri + 1) % radial_steps
                # Winding: outward facing (+Z forward)
                self.add_quad(r0[ri], r0[rn], r1[rn], r1[ri])

        # Cap back (si = 0, facing -Z)
        z0, y0a, y1a = stations[0][0], stations[0][1], stations[0][2]
        c_back = self.add_vert(0.0, 0.5 * (y0a + y1a), z0 - 0.02, 0.0, 0.0, -1.0, 0.5, 0.5)
        for ri in range(radial_steps):
            rn = (ri + 1) % radial_steps
            self.add_tri(c_back, rings[0][rn], rings[0][ri])

        # Cap front (si = -1, facing +Z)
        z1, y0b, y1b = stations[-1][0], stations[-1][1], stations[-1][2]
        c_front = self.add_vert(0.0, 0.5 * (y0b + y1b), z1 + 0.02, 0.0, 0.0, 1.0, 0.5, 0.5)
        for ri in range(radial_steps):
            rn = (ri + 1) % radial_steps
            self.add_tri(c_front, rings[-1][ri], rings[-1][rn])

    def add_cylinder(self, p0, p1, r0, r1=None, segs=12, cap=True):
        """Arbitrary 3D cylinder / tapered tube from p0 to p1."""
        if r1 is None:
            r1 = r0
        dx, dy, dz = p1[0] - p0[0], p1[1] - p0[1], p1[2] - p0[2]
        length = math.sqrt(dx * dx + dy * dy + dz * dz)
        if length < 1e-5:
            return
        ax, ay, az = dx / length, dy / length, dz / length
        # Pick perpendicular basis (u, v)
        if abs(ay) < 0.9:
            ref = (0.0, 1.0, 0.0)
        else:
            ref = (1.0, 0.0, 0.0)
        ux = ref[1] * az - ref[2] * ay
        uy = ref[2] * ax - ref[0] * az
        uz = ref[0] * ay - ref[1] * ax
        ul = math.sqrt(ux * ux + uy * uy + uz * uz)
        ux, uy, uz = ux / ul, uy / ul, uz / ul
        vx = ay * uz - az * uy
        vy = az * ux - ax * uz
        vz = ax * uy - ay * ux

        ring0, ring1 = [], []
        for i in range(segs):
            th = (2.0 * math.pi * i) / segs
            ct, st = math.cos(th), math.sin(th)
            nx = ux * ct + vx * st
            ny = uy * ct + vy * st
            nz = uz * ct + vz * st
            ring0.append(self.add_vert(
                p0[0] + nx * r0, p0[1] + ny * r0, p0[2] + nz * r0,
                nx, ny, nz, i / float(segs), 0.0
            ))
            ring1.append(self.add_vert(
                p1[0] + nx * r1, p1[1] + ny * r1, p1[2] + nz * r1,
                nx, ny, nz, i / float(segs), 1.0
            ))
        for i in range(segs):
            inext = (i + 1) % segs
            self.add_quad(ring0[i], ring1[i], ring1[inext], ring0[inext])

        if cap:
            c0 = self.add_vert(p0[0], p0[1], p0[2], -ax, -ay, -az, 0.5, 0.5)
            c1 = self.add_vert(p1[0], p1[1], p1[2], ax, ay, az, 0.5, 0.5)
            for i in range(segs):
                inext = (i + 1) % segs
                self.add_tri(c0, ring0[inext], ring0[i])
                self.add_tri(c1, ring1[i], ring1[inext])

    def add_torus_wheel_tire(self, outer_r, rim_r, width, segs=20, profile_segs=10):
        """Centered wheel tire with axle along X axis, rounded tread & sidewalls."""
        mid_r = 0.5 * (outer_r + rim_r)
        tube_r = 0.5 * (outer_r - rim_r)
        half_w = width * 0.5
        rings = []
        for i in range(segs):
            phi = (2.0 * math.pi * i) / segs
            cp, sp = math.cos(phi), math.sin(phi)
            ring = []
            for j in range(profile_segs):
                th = (2.0 * math.pi * j) / profile_segs
                ct, st = math.cos(th), math.sin(th)
                # Slightly flattened tread profile for realistic automotive tire contact patch
                rad = mid_r + tube_r * math.copysign(abs(ct) ** 0.72, ct)
                x = half_w * math.copysign(abs(st) ** 0.75, st)
                y = rad * cp
                z = rad * sp
                nx = st
                ny = ct * cp
                nz = ct * sp
                ring.append(self.add_vert(x, y, z, nx, ny, nz, i / float(segs), j / float(profile_segs)))
            rings.append(ring)
        for i in range(segs):
            inext = (i + 1) % segs
            for j in range(profile_segs):
                jnext = (j + 1) % profile_segs
                self.add_quad(rings[i][j], rings[inext][j], rings[inext][jnext], rings[i][jnext])

    def add_wheel_rim(self, rim_r, width, spokes=5, thin_bicycle=False):
        """Centered alloy wheel rim, hub, and multi-spoke spider (axle along X)."""
        hw = width * 0.42
        # Outer rim barrel
        self.add_cylinder((-hw, 0, 0), (hw, 0, 0), rim_r, rim_r, segs=16, cap=False)
        # Center hub
        hub_r = rim_r * (0.14 if thin_bicycle else 0.28)
        self.add_cylinder((-hw * 1.05, 0, 0), (hw * 1.05, 0, 0), hub_r, hub_r, segs=12, cap=True)
        # Spokes
        spoke_r = rim_r * (0.018 if thin_bicycle else 0.085)
        for k in range(spokes):
            ang = (2.0 * math.pi * k) / spokes
            cy, cz = math.cos(ang), math.sin(ang)
            r_in = hub_r * 0.8
            r_out = rim_r * 0.96
            self.add_cylinder(
                (hw * 0.25, cy * r_in, cz * r_in),
                (hw * 0.48, cy * r_out, cz * r_out),
                spoke_r, spoke_r * 0.75, segs=6, cap=True
            )
            self.add_cylinder(
                (-hw * 0.25, cy * r_in, cz * r_in),
                (-hw * 0.48, cy * r_out, cz * r_out),
                spoke_r, spoke_r * 0.75, segs=6, cap=True
            )

    def add_steering_wheel(self, radius=0.17):
        """Centered 3-spoke steering wheel in XY plane (hub along Z)."""
        segs = 16
        tube_r = 0.018
        for i in range(segs):
            a0 = (2.0 * math.pi * i) / segs
            a1 = (2.0 * math.pi * ((i + 1) % segs)) / segs
            p0 = (math.cos(a0) * radius, math.sin(a0) * radius, 0.0)
            p1 = (math.cos(a1) * radius, math.sin(a1) * radius, 0.0)
            self.add_cylinder(p0, p1, tube_r, tube_r, segs=6, cap=False)
        # Hub & 3 spokes
        self.add_cylinder((0, 0, -0.04), (0, 0, 0.03), 0.048, 0.042, segs=10, cap=True)
        for ang_deg in (-160.0, -20.0, -90.0):
            a = math.radians(ang_deg)
            self.add_cylinder((0, 0, 0), (math.cos(a) * radius, math.sin(a) * radius, 0), 0.015, 0.012, segs=6, cap=True)


# ==============================================================================
# 4-Wheel Car / SUV / Truck / Van Parametric Sculptors
# ==============================================================================

def build_four_wheel_vehicle(spec):
    """
    Constructs a richly detailed, curved 4-wheel vehicle from an architectural spec dictionary.
    Returns dict[slotName -> (MeshBuf, materialIndex)].
    """
    body = MeshBuf()
    glass = MeshBuf()
    trim = MeshBuf()
    interior_dash = MeshBuf()
    interior_gauges = MeshBuf()
    interior_seats = MeshBuf()
    interior_mirror = MeshBuf()
    chrome_trim = MeshBuf()
    door_fl = MeshBuf()
    steer = MeshBuf()
    headlights = MeshBuf()
    brakelights = MeshBuf()
    revlights = MeshBuf()
    ind_l = MeshBuf()
    ind_r = MeshBuf()
    tire = MeshBuf()
    rim = MeshBuf()
    lod1 = MeshBuf()

    # 1. Sculpted Curved Lower Body + Greenhouse (Lofted Cross Sections)
    body.add_curved_loft(spec["lower_stations"], radial_steps=18)
    if spec.get("cabin_stations"):
        body.add_curved_loft(spec["cabin_stations"], radial_steps=16)

    # Optional rear spoiler (sports car)
    if spec.get("spoiler"):
        sp_z, sp_y, sp_w = spec["spoiler"]
        body.add_box(0.0, sp_y, sp_z, sp_w, 0.055, 0.24, rot_x=-8.0)
        trim.add_box(-sp_w * 0.34, sp_y - 0.09, sp_z + 0.02, 0.06, 0.18, 0.14)
        trim.add_box( sp_w * 0.34, sp_y - 0.09, sp_z + 0.02, 0.06, 0.18, 0.14)

    # Optional SUV roof rails
    if spec.get("roof_rails"):
        z0, z1, ry, rw = spec["roof_rails"]
        for side in (-1.0, 1.0):
            trim.add_cylinder((side * rw, ry, z0), (side * rw, ry, z1), 0.026, 0.026, segs=8)
            trim.add_cylinder((side * rw, ry - 0.06, z0 + 0.15), (side * rw, ry, z0 + 0.15), 0.02, 0.02, segs=6)
            trim.add_cylinder((side * rw, ry - 0.06, z1 - 0.15), (side * rw, ry, z1 - 0.15), 0.02, 0.02, segs=6)

    # Optional Pickup Truck open cargo bed walls + recessed bed liner
    if spec.get("pickup_bed"):
        bz0, bz1, by0, by1, bw = spec["pickup_bed"]
        # Bed floor
        trim.add_box(0.0, by0 + 0.04, 0.5 * (bz0 + bz1), bw * 1.82, 0.08, bz1 - bz0)
        # Left & right sculpted bed side rails
        body.add_box(-bw * 0.92, 0.5 * (by0 + by1), 0.5 * (bz0 + bz1), 0.14, by1 - by0, bz1 - bz0)
        body.add_box( bw * 0.92, 0.5 * (by0 + by1), 0.5 * (bz0 + bz1), 0.14, by1 - by0, bz1 - bz0)
        # Tailgate
        body.add_box(0.0, 0.5 * (by0 + by1), bz0 + 0.06, bw * 1.92, by1 - by0, 0.12)

    # 2. Front & Rear Sculpted Bumpers, Grille, Exhausts, License Plates
    hw = spec["half_width"]
    z_front = spec["z_front"]
    z_rear = spec["z_rear"]
    y_bump = spec["y_bumper"]

    # Front bumper & radiator grille
    trim.add_box(0.0, y_bump, z_front + 0.02, hw * 1.88, 0.24, 0.22)
    trim.add_box(0.0, y_bump + 0.18, z_front + 0.01, hw * 1.12, 0.22, 0.10)
    # Brushed chrome horizontal grille slats & badge bar
    chrome_trim.add_box(0.0, y_bump + 0.22, z_front + 0.065, hw * 1.04, 0.024, 0.024)
    chrome_trim.add_box(0.0, y_bump + 0.15, z_front + 0.065, hw * 0.98, 0.022, 0.024)
    # Rear bumper & diffuser
    trim.add_box(0.0, y_bump, z_rear - 0.02, hw * 1.88, 0.24, 0.22)
    # Chrome exhaust tailpipe(s)
    for ex_x in spec.get("exhaust_x", [-0.42, 0.42]):
        chrome_trim.add_cylinder((ex_x, y_bump - 0.06, z_rear + 0.12), (ex_x, y_bump - 0.06, z_rear - 0.14), 0.048, 0.052, segs=10)
    # Front & Rear fictional license plates
    chrome_trim.add_box(0.0, y_bump + 0.02, z_front + 0.135, 0.44, 0.12, 0.02)
    chrome_trim.add_box(0.0, y_bump + 0.14, z_rear - 0.11, 0.44, 0.12, 0.02)

    # 3. Windshield, Side Windows & Rear Window (curved glass greenhouse)
    cab_z0, cab_z1 = spec["cab_z0"], spec["cab_z1"]
    belt_y, roof_y = spec["belt_y"], spec["roof_y"]
    cab_hw_bot = hw * 0.88
    cab_hw_top = hw * spec["cab_top_taper"]

    # Angled Windshield (front of cabin)
    ws_z_bot = cab_z1 + spec["ws_rake"]
    ws_z_top = cab_z1 - 0.08
    glass.add_flat_quad(
        (-cab_hw_bot * 0.90, belt_y + 0.02, ws_z_bot),
        ( cab_hw_bot * 0.90, belt_y + 0.02, ws_z_bot),
        ( cab_hw_top * 0.86, roof_y - 0.04, ws_z_top),
        (-cab_hw_top * 0.86, roof_y - 0.04, ws_z_top),
    )
    # Rear Window
    rw_z_bot = cab_z0 - spec["rw_rake"]
    rw_z_top = cab_z0 + 0.08
    glass.add_flat_quad(
        ( cab_hw_bot * 0.88, belt_y + 0.02, rw_z_bot),
        (-cab_hw_bot * 0.88, belt_y + 0.02, rw_z_bot),
        (-cab_hw_top * 0.84, roof_y - 0.04, rw_z_top),
        ( cab_hw_top * 0.84, roof_y - 0.04, rw_z_top),
    )
    # Left & Right Side Windows
    for side in (-1.0, 1.0):
        x_b = side * (cab_hw_bot + 0.015)
        x_t = side * (cab_hw_top + 0.015)
        if side > 0:
            glass.add_flat_quad(
                (x_b, belt_y + 0.03, rw_z_bot + 0.14),
                (x_b, belt_y + 0.03, ws_z_bot - 0.12),
                (x_t, roof_y - 0.05, ws_z_top - 0.05),
                (x_t, roof_y - 0.05, rw_z_top + 0.05),
            )
        else:
            glass.add_flat_quad(
                (x_b, belt_y + 0.03, ws_z_bot - 0.12),
                (x_b, belt_y + 0.03, rw_z_bot + 0.14),
                (x_t, roof_y - 0.05, rw_z_top + 0.05),
                (x_t, roof_y - 0.05, ws_z_top - 0.05),
            )

    # 4. Side Mirrors & Passenger Door Handle
    mirror_z = ws_z_bot - 0.20
    for side in (-1.0, 1.0):
        trim.add_box(side * (hw + 0.08), belt_y + 0.08, mirror_z, 0.16, 0.10, 0.12)
        trim.add_box(side * (hw - 0.01), belt_y + 0.05, mirror_z, 0.10, 0.04, 0.05)
        chrome_trim.add_box(side * (hw + 0.08), belt_y + 0.08, mirror_z - 0.062, 0.13, 0.075, 0.01)
    # Right-side door handle(s)
    chrome_trim.add_box(-hw - 0.015, belt_y - 0.10, 0.5 * (cab_z0 + cab_z1) + 0.10, 0.04, 0.035, 0.15)
    if not spec.get("two_door", False):
        chrome_trim.add_box(-hw - 0.015, belt_y - 0.10, cab_z0 + 0.35, 0.04, 0.035, 0.15)

    # 5. Detailed Optimized Cockpit Interior (Phase 2.4 — culled automatically on distant vehicles!)
    dash_z = ws_z_bot - 0.20
    # Upper sculpted dashboard deck + passenger glovebox bolster + A-pillar inner trim
    interior_dash.add_box(0.0, belt_y - 0.09, dash_z, hw * 1.62, 0.18, 0.40)
    interior_dash.add_box(0.0, belt_y - 0.22, dash_z + 0.04, hw * 1.54, 0.14, 0.26)
    # Hooded instrument binnacle cowl on driver side (+X)
    interior_dash.add_box(hw * 0.44, belt_y + 0.03, dash_z - 0.06, 0.42, 0.13, 0.26)
    # Steering column shroud + turn stalk
    interior_dash.add_cylinder((hw * 0.44, belt_y - 0.08, dash_z + 0.04), (hw * 0.44, belt_y - 0.10, dash_z - 0.24), 0.048, 0.044, segs=8)
    # Center console tunnel, infotainment bezel & gear shifter
    console_len = max(0.55, (cab_z1 - cab_z0) * 0.62)
    console_z = 0.5 * (cab_z0 + cab_z1) + 0.05
    interior_dash.add_box(0.0, belt_y - 0.27, console_z, 0.26, 0.24, console_len)
    interior_dash.add_box(0.0, belt_y - 0.02, dash_z - 0.12, 0.24, 0.14, 0.04, rot_x=-14.0)
    chrome_trim.add_cylinder((0.0, belt_y - 0.16, console_z + 0.14), (0.0, belt_y - 0.04, console_z + 0.11), 0.014, 0.026, segs=8)
    # Interior door trim armrests
    for side in (-1.0, 1.0):
        interior_dash.add_box(side * (hw * 0.84), belt_y - 0.18, console_z, 0.07, 0.22, console_len * 0.92)

    # Illuminated instrument cluster gauge face & twin tachometer/speedometer dials + center screen
    interior_gauges.add_box(hw * 0.44, belt_y + 0.015, dash_z - 0.185, 0.34, 0.088, 0.015, rot_x=-12.0)
    interior_gauges.add_box(0.0, belt_y - 0.02, dash_z - 0.142, 0.20, 0.105, 0.012, rot_x=-14.0)

    # Windshield-mounted rearview mirror + stalk
    interior_mirror.add_cylinder((0.0, roof_y - 0.05, ws_z_top + 0.06), (0.0, roof_y - 0.14, ws_z_top + 0.04), 0.012, 0.012, segs=6)
    interior_mirror.add_box(0.0, roof_y - 0.15, ws_z_top + 0.03, 0.22, 0.065, 0.028)

    # Contoured Driver & Passenger Bucket Seats (with side bolsters & sculpted headrests)
    seat_z = spec["seat_z"]
    seat_y = spec["seat_y"]
    for side in (-1.0, 1.0):
        sx = side * hw * 0.44
        # Base cushion + left/right thigh bolsters
        interior_seats.add_box(sx, seat_y, seat_z + 0.06, 0.46, 0.12, 0.46)
        interior_seats.add_box(sx - 0.21, seat_y + 0.05, seat_z + 0.06, 0.08, 0.09, 0.44)
        interior_seats.add_box(sx + 0.21, seat_y + 0.05, seat_z + 0.06, 0.08, 0.09, 0.44)
        # Recline backrest + shoulder bolsters
        interior_seats.add_box(sx, seat_y + 0.30, seat_z - 0.16, 0.44, 0.50, 0.11, rot_x=-14.0)
        interior_seats.add_box(sx - 0.20, seat_y + 0.29, seat_z - 0.13, 0.07, 0.44, 0.11, rot_x=-14.0)
        interior_seats.add_box(sx + 0.20, seat_y + 0.29, seat_z - 0.13, 0.07, 0.44, 0.11, rot_x=-14.0)
        # Headrest + dual posts
        interior_seats.add_box(sx, seat_y + 0.62, seat_z - 0.22, 0.22, 0.16, 0.09)
        chrome_trim.add_cylinder((sx - 0.05, seat_y + 0.52, seat_z - 0.21), (sx - 0.05, seat_y + 0.58, seat_z - 0.22), 0.008, 0.008, segs=6)
        chrome_trim.add_cylinder((sx + 0.05, seat_y + 0.52, seat_z - 0.21), (sx + 0.05, seat_y + 0.58, seat_z - 0.22), 0.008, 0.008, segs=6)
    # Rear passenger bench for 4-door sedans, hatchbacks & SUVs
    if not spec.get("two_door", False) and not spec.get("pickup_bed"):
        rear_z = cab_z0 + 0.38
        interior_seats.add_box(0.0, seat_y + 0.02, rear_z, hw * 1.44, 0.14, 0.44)
        interior_seats.add_box(0.0, seat_y + 0.32, rear_z - 0.20, hw * 1.42, 0.48, 0.12, rot_x=-12.0)

    # 6. Separate Hinged Driver-Side Door (`door_fl`) centered at its front A-pillar hinge!
    # Rendered at (hinge_x, hinge_y, hinge_z) so rotating around Y opens outward cleanly.
    door_len = spec["door_len"]
    door_h = belt_y - (y_bump - 0.06)
    door_fl.add_box(0.0, 0.0, -door_len * 0.5, 0.08, door_h, door_len)
    # Door handle on exterior face (+X)
    door_fl.add_box(0.05, door_h * 0.34, -door_len * 0.72, 0.04, 0.036, 0.15)
    # Window frame pillar accent
    door_fl.add_box(0.0, door_h * 0.52, -door_len * 0.5, 0.05, 0.04, door_len * 0.92)

    # 7. Rotatable Steering Wheel (`steering_wheel`) centered at steering column pivot
    steer.add_steering_wheel(radius=0.175)

    # 8. Headlights, Brake/Tail Lights, Reverse Lights, Turn Indicators
    hl_y = spec["hl_y"]
    tl_y = spec["tl_y"]
    hl_x = hw * 0.68
    tl_x = hw * 0.70

    # Headlights (+Z front)
    headlights.add_box(-hl_x, hl_y, z_front - 0.03, 0.34, 0.13, 0.12)
    headlights.add_box( hl_x, hl_y, z_front - 0.03, 0.34, 0.13, 0.12)

    # Tail / Brake Lights (-Z rear)
    brakelights.add_box(-tl_x, tl_y, z_rear + 0.03, 0.38, 0.13, 0.12)
    brakelights.add_box( tl_x, tl_y, z_rear + 0.03, 0.38, 0.13, 0.12)
    # High-mount 3rd brake light
    brakelights.add_box(0.0, roof_y - 0.06, rw_z_top, 0.32, 0.045, 0.05)

    # Reverse Lights
    revlights.add_box(-tl_x * 0.62, tl_y - 0.06, z_rear + 0.02, 0.14, 0.06, 0.10)
    revlights.add_box( tl_x * 0.62, tl_y - 0.06, z_rear + 0.02, 0.14, 0.06, 0.10)

    # Left (+X) & Right (-X) Turn / Hazard Indicators
    ind_l.add_box( hl_x + 0.18, hl_y - 0.02, z_front - 0.06, 0.10, 0.09, 0.12)
    ind_l.add_box( tl_x + 0.18, tl_y - 0.02, z_rear + 0.05,  0.10, 0.09, 0.12)
    ind_r.add_box(-hl_x - 0.18, hl_y - 0.02, z_front - 0.06, 0.10, 0.09, 0.12)
    ind_r.add_box(-tl_x - 0.18, tl_y - 0.02, z_rear + 0.05,  0.10, 0.09, 0.12)

    # 9. Reusable Centered Wheel (`wheel_tire` + `wheel_rim`)
    w_r = spec["wheel_radius"]
    w_w = spec["wheel_width"]
    tire.add_torus_wheel_tire(outer_r=w_r, rim_r=w_r * 0.64, width=w_w, segs=20, profile_segs=10)
    rim.add_wheel_rim(rim_r=w_r * 0.64, width=w_w, spokes=spec.get("spokes", 5), thin_bicycle=False)

    # 10. Lightweight LOD1 Silhouette for Distant Parked Vehicles (> 95m)
    lod1.add_curved_loft(spec["lower_stations"][::2] + [spec["lower_stations"][-1]], radial_steps=8)
    if spec.get("cabin_stations"):
        lod1.add_curved_loft([spec["cabin_stations"][0], spec["cabin_stations"][-1]], radial_steps=8)

    return [
        ("body_paint", body, 0),
        ("glass", glass, 1),
        ("trim_interior", trim, 2),
        ("interior_dash", interior_dash, 2),
        ("interior_gauges", interior_gauges, 3),
        ("interior_seats", interior_seats, 2),
        ("interior_mirror", interior_mirror, 8),
        ("chrome_trim", chrome_trim, 8),
        ("door_fl", door_fl, 0),
        ("steering_wheel", steer, 2),
        ("lights_head", headlights, 3),
        ("lights_brake", brakelights, 4),
        ("lights_reverse", revlights, 5),
        ("lights_ind_left", ind_l, 6),
        ("lights_ind_right", ind_r, 6),
        ("wheel_tire", tire, 7),
        ("wheel_rim", rim, 8),
        ("lod1_proxy", lod1, 0),
    ]


# ==============================================================================
# Motorcycle Sculptor (Strada Volt 900)
# ==============================================================================

def build_motorcycle():
    body = MeshBuf()
    glass = MeshBuf()
    trim = MeshBuf()
    bars = MeshBuf()
    headlights = MeshBuf()
    brakelights = MeshBuf()
    ind_l = MeshBuf()
    ind_r = MeshBuf()
    tire = MeshBuf()
    rim = MeshBuf()
    lod1 = MeshBuf()

    # Sculpted teardrop fuel tank & streamlined tail cowl (paintable)
    tank_stations = [
        (-0.88, 0.72, 0.88, 0.14, 0.65, 0.75),  # tail tip
        (-0.52, 0.68, 0.86, 0.17, 0.72, 0.72),  # tail cowl
        (-0.18, 0.66, 0.80, 0.15, 0.78, 0.75),  # rider seat waist
        ( 0.12, 0.72, 1.02, 0.22, 0.68, 0.70),  # tank belly
        ( 0.42, 0.74, 1.04, 0.21, 0.62, 0.72),  # front tank crest
        ( 0.62, 0.70, 0.90, 0.14, 0.65, 0.78),  # tank neck
    ]
    body.add_curved_loft(tank_stations, radial_steps=14)
    # Front sport fender & belly pan
    body.add_box(0.0, 0.42, 0.08, 0.28, 0.16, 0.68)
    # Tinted wind deflector screen
    glass.add_box(0.0, 1.08, 0.56, 0.30, 0.24, 0.04, rot_x=32.0)

    # Tubular steel trellis frame, V-twin engine block, cooling fins, rear swingarm, dual exhausts, contoured seat
    trim.add_box(0.0, 0.52, 0.08, 0.32, 0.34, 0.44)  # engine crankcase
    trim.add_cylinder((0.0, 0.58, 0.14), (0.0, 0.76, 0.28), 0.11, 0.10, segs=10)  # front cylinder
    trim.add_cylinder((0.0, 0.58, 0.02), (0.0, 0.76, -0.10), 0.11, 0.10, segs=10) # rear cylinder
    # Frame spars
    for side in (-1.0, 1.0):
        trim.add_cylinder((side * 0.14, 0.84, 0.50), (side * 0.13, 0.50, -0.16), 0.025, 0.025, segs=8)
        # Rear swingarm & twin shock
        trim.add_cylinder((side * 0.12, 0.44, -0.16), (side * 0.12, 0.34, -0.74), 0.030, 0.024, segs=8)
        trim.add_cylinder((side * 0.11, 0.70, -0.36), (side * 0.11, 0.38, -0.68), 0.028, 0.028, segs=8)
        # Dual chrome exhaust mufflers
        trim.add_cylinder((side * 0.18, 0.40, 0.22), (side * 0.20, 0.44, -0.78), 0.032, 0.054, segs=10)
        # Footpegs
        trim.add_cylinder((side * 0.16, 0.34, -0.14), (side * 0.29, 0.34, -0.14), 0.018, 0.018, segs=6)
    # Contoured leather rider saddle
    trim.add_box(0.0, 0.79, -0.26, 0.28, 0.09, 0.52, rot_x=6.0)
    # Rear plate bracket
    trim.add_box(0.0, 0.62, -0.92, 0.18, 0.13, 0.02, rot_x=22.0)

    # Steerable Handlebars & Telescopic Front Fork (`handlebars`) centered at steering head (0, 0.88, 0.52)
    for side in (-1.0, 1.0):
        # Telescopic fork legs angled downward to front axle
        bars.add_cylinder((side * 0.11, 0.10, 0.0), (side * 0.11, -0.54, 0.24), 0.028, 0.024, segs=8)
        # Clip-on / sport handlebars + grips
        bars.add_cylinder((0.0, 0.12, -0.02), (side * 0.38, 0.16, -0.10), 0.018, 0.022, segs=8)
        # Bar-end mirrors
        bars.add_box(side * 0.36, 0.24, -0.06, 0.10, 0.06, 0.03)
    # Triple clamp & instrument dial
    bars.add_box(0.0, 0.10, 0.0, 0.26, 0.05, 0.09)
    bars.add_box(0.0, 0.16, 0.06, 0.16, 0.06, 0.08)

    # Headlight, Taillight, Indicators
    headlights.add_box(0.0, 0.86, 0.66, 0.20, 0.14, 0.10)
    brakelights.add_box(0.0, 0.80, -0.90, 0.18, 0.07, 0.06)
    ind_l.add_box( 0.18, 0.82, 0.58, 0.06, 0.05, 0.06)
    ind_l.add_box( 0.15, 0.76, -0.88, 0.06, 0.05, 0.06)
    ind_r.add_box(-0.18, 0.82, 0.58, 0.06, 0.05, 0.06)
    ind_r.add_box(-0.15, 0.76, -0.88, 0.06, 0.05, 0.06)

    # Sport motorcycle wheel (r = 0.33m, width = 0.16m)
    tire.add_torus_wheel_tire(outer_r=0.33, rim_r=0.22, width=0.16, segs=20, profile_segs=10)
    rim.add_wheel_rim(rim_r=0.22, width=0.15, spokes=5, thin_bicycle=False)

    lod1.add_curved_loft([tank_stations[0], tank_stations[3], tank_stations[-1]], radial_steps=8)
    lod1.add_box(0.0, 0.52, 0.05, 0.34, 0.42, 1.35)

    # Illuminated sport handlebar gauge screen
    gauges = MeshBuf()
    gauges.add_box(0.0, 1.05, 0.53, 0.13, 0.048, 0.02, rot_x=-28.0)

    return [
        ("body_paint", body, 0),
        ("glass", glass, 1),
        ("trim_interior", trim, 2),
        ("interior_gauges", gauges, 3),
        ("handlebars", bars, 2),
        ("lights_head", headlights, 3),
        ("lights_brake", brakelights, 4),
        ("lights_ind_left", ind_l, 6),
        ("lights_ind_right", ind_r, 6),
        ("wheel_tire", tire, 7),
        ("wheel_rim", rim, 8),
        ("lod1_proxy", lod1, 0),
    ]


# ==============================================================================
# Bicycle Sculptor (Veloce Trail 21)
# ==============================================================================

def build_bicycle():
    body = MeshBuf()
    trim = MeshBuf()
    bars = MeshBuf()
    crank = MeshBuf()
    headlights = MeshBuf()
    brakelights = MeshBuf()
    tire = MeshBuf()
    rim = MeshBuf()
    lod1 = MeshBuf()

    # Classic diamond tubular bicycle frame (paintable)
    # Key nodes: rear axle (0, 0.35, -0.58), bottom bracket (0, 0.32, -0.06),
    # seat cluster (0, 0.82, -0.22), head tube bottom (0, 0.72, 0.42), head tube top (0, 0.88, 0.38)
    r_tube = 0.022
    body.add_cylinder((0, 0.82, -0.22), (0, 0.86, 0.38), r_tube, r_tube, segs=8)      # top tube
    body.add_cylinder((0, 0.32, -0.06), (0, 0.74, 0.41), r_tube * 1.15, r_tube, segs=8) # down tube
    body.add_cylinder((0, 0.32, -0.06), (0, 0.86, -0.23), r_tube, r_tube, segs=8)      # seat tube
    body.add_cylinder((0, 0.72, 0.42), (0, 0.90, 0.37), r_tube * 1.25, r_tube * 1.25, segs=8) # head tube
    for side in (-1.0, 1.0):
        # Chainstays & seatstays to rear axle
        body.add_cylinder((side * 0.03, 0.32, -0.06), (side * 0.06, 0.35, -0.58), 0.014, 0.012, segs=6)
        body.add_cylinder((side * 0.02, 0.80, -0.22), (side * 0.06, 0.35, -0.58), 0.013, 0.011, segs=6)

    # Seatpost, ergonomic saddle, chainring, chain guard & rear sprocket
    trim.add_cylinder((0, 0.84, -0.22), (0, 0.97, -0.26), 0.016, 0.016, segs=8)
    trim.add_box(0.0, 0.99, -0.27, 0.16, 0.05, 0.28)  # saddle
    # Chain & chainstay drivetrain
    trim.add_cylinder((-0.05, 0.39, -0.06), (-0.05, 0.39, -0.58), 0.012, 0.012, segs=6)
    trim.add_cylinder((-0.05, 0.26, -0.06), (-0.05, 0.31, -0.58), 0.012, 0.012, segs=6)
    trim.add_cylinder((-0.06, 0.35, -0.58), (-0.04, 0.35, -0.58), 0.055, 0.055, segs=12) # rear cassette

    # Steerable front fork & curved riser handlebars (`handlebars`) centered at head tube (0, 0.88, 0.38)
    for side in (-1.0, 1.0):
        bars.add_cylinder((side * 0.05, -0.14, 0.04), (side * 0.06, -0.53, 0.19), 0.016, 0.013, segs=8)
        bars.add_cylinder((0.0, 0.14, 0.02), (side * 0.33, 0.16, -0.06), 0.014, 0.018, segs=8)
    bars.add_cylinder((0, 0.0, 0), (0, 0.14, 0.02), 0.017, 0.017, segs=8) # stem

    # Rotating Crankset, Chainring & Left/Right Pedals (`crank_pedals`) centered at bottom bracket (0, 0.32, -0.06)
    crank.add_cylinder((-0.06, 0, 0), (-0.04, 0, 0), 0.095, 0.095, segs=14) # chainring
    crank.add_cylinder((-0.06, 0, 0), (-0.07, 0.16, 0.0), 0.014, 0.012, segs=6)  # right crank up
    crank.add_cylinder(( 0.06, 0, 0), ( 0.07, -0.16, 0.0), 0.014, 0.012, segs=6) # left crank down
    crank.add_box(-0.12,  0.16, 0.0, 0.09, 0.025, 0.08) # right pedal
    crank.add_box( 0.12, -0.16, 0.0, 0.09, 0.025, 0.08) # left pedal

    # Front LED light & rear reflector
    headlights.add_box(0.0, 0.96, 0.44, 0.07, 0.06, 0.08)
    brakelights.add_box(0.0, 0.92, -0.36, 0.06, 0.05, 0.04)

    # Tall slim spoked bicycle wheel (r = 0.35m, width = 0.06m)
    tire.add_torus_wheel_tire(outer_r=0.35, rim_r=0.305, width=0.06, segs=22, profile_segs=8)
    rim.add_wheel_rim(rim_r=0.305, width=0.055, spokes=10, thin_bicycle=True)

    lod1.add_box(0.0, 0.62, 0.0, 0.24, 0.62, 1.35)

    return [
        ("body_paint", body, 0),
        ("trim_interior", trim, 2),
        ("handlebars", bars, 2),
        ("crank_pedals", crank, 8),
        ("lights_head", headlights, 3),
        ("lights_brake", brakelights, 4),
        ("wheel_tire", tire, 7),
        ("wheel_rim", rim, 8),
        ("lod1_proxy", lod1, 0),
    ]


# ==============================================================================
# 6 Distinct Four-Wheel Vehicle Architectural Specs
# ==============================================================================

FOUR_WHEEL_SPECS = {
    # 1. Sports Car — Veloce Apex GT (low, wide, sleek fastback + spoiler)
    "vehicle_sports_car": {
        "half_width": 0.96, "z_front": 2.18, "z_rear": -2.14,
        "y_bumper": 0.34, "belt_y": 0.80, "roof_y": 1.24,
        "cab_z0": -1.10, "cab_z1": 0.56, "cab_top_taper": 0.72,
        "ws_rake": 0.55, "rw_rake": 0.48, "two_door": True,
        "door_len": 1.18, "seat_z": -0.22, "seat_y": 0.42,
        "hl_y": 0.58, "tl_y": 0.68, "wheel_radius": 0.34, "wheel_width": 0.26, "spokes": 6,
        "exhaust_x": [-0.46, -0.32, 0.32, 0.46],
        "spoiler": (-1.94, 1.00, 1.72),
        "lower_stations": [
            (-2.14, 0.32, 0.82, 0.86, 0.88, 0.62),
            (-1.68, 0.24, 0.88, 0.96, 0.90, 0.55),
            (-0.90, 0.22, 0.85, 0.96, 0.92, 0.52),
            ( 0.60, 0.22, 0.82, 0.96, 0.90, 0.52),
            ( 1.56, 0.24, 0.72, 0.94, 0.84, 0.58),
            ( 2.18, 0.26, 0.56, 0.82, 0.78, 0.68),
        ],
        "cabin_stations": [
            (-1.54, 0.78, 0.92, 0.80, 0.76, 0.68),
            (-0.96, 0.78, 1.23, 0.83, 0.72, 0.62),
            ( 0.38, 0.78, 1.24, 0.83, 0.72, 0.62),
            ( 1.08, 0.76, 0.84, 0.82, 0.80, 0.72),
        ],
    },
    # 2. Luxury Sedan — Aurelia Sovereign (long sculpted executive saloon)
    "vehicle_luxury_sedan": {
        "half_width": 0.94, "z_front": 2.34, "z_rear": -2.28,
        "y_bumper": 0.38, "belt_y": 0.90, "roof_y": 1.44,
        "cab_z0": -1.16, "cab_z1": 0.68, "cab_top_taper": 0.76,
        "ws_rake": 0.46, "rw_rake": 0.42, "two_door": False,
        "door_len": 1.04, "seat_z": -0.05, "seat_y": 0.50,
        "hl_y": 0.68, "tl_y": 0.78, "wheel_radius": 0.35, "wheel_width": 0.24, "spokes": 7,
        "exhaust_x": [-0.52, 0.52],
        "lower_stations": [
            (-2.28, 0.36, 0.92, 0.86, 0.90, 0.56),
            (-1.72, 0.28, 0.94, 0.94, 0.92, 0.48),
            (-0.60, 0.26, 0.92, 0.94, 0.94, 0.46),
            ( 0.86, 0.26, 0.92, 0.94, 0.92, 0.46),
            ( 1.82, 0.28, 0.84, 0.91, 0.86, 0.54),
            ( 2.34, 0.32, 0.68, 0.82, 0.80, 0.64),
        ],
        "cabin_stations": [
            (-1.52, 0.88, 1.02, 0.82, 0.78, 0.60),
            (-1.02, 0.88, 1.42, 0.84, 0.76, 0.54),
            ( 0.56, 0.88, 1.44, 0.84, 0.76, 0.54),
            ( 1.12, 0.86, 0.94, 0.84, 0.82, 0.66),
        ],
    },
    # 3. Compact Hatchback — Kova Pulse (nimble city hatchback)
    "vehicle_compact_hatchback": {
        "half_width": 0.86, "z_front": 1.82, "z_rear": -1.78,
        "y_bumper": 0.36, "belt_y": 0.88, "roof_y": 1.46,
        "cab_z0": -1.36, "cab_z1": 0.58, "cab_top_taper": 0.78,
        "ws_rake": 0.42, "rw_rake": 0.24, "two_door": False,
        "door_len": 0.94, "seat_z": -0.06, "seat_y": 0.48,
        "hl_y": 0.66, "tl_y": 0.78, "wheel_radius": 0.32, "wheel_width": 0.21, "spokes": 5,
        "exhaust_x": [-0.38],
        "lower_stations": [
            (-1.78, 0.34, 0.92, 0.80, 0.92, 0.54),
            (-1.32, 0.26, 0.90, 0.86, 0.93, 0.48),
            ( 0.68, 0.26, 0.88, 0.86, 0.92, 0.48),
            ( 1.40, 0.28, 0.80, 0.83, 0.86, 0.56),
            ( 1.82, 0.32, 0.64, 0.74, 0.80, 0.68),
        ],
        "cabin_stations": [
            (-1.60, 0.86, 1.24, 0.76, 0.80, 0.56),
            (-1.26, 0.86, 1.46, 0.78, 0.78, 0.52),
            ( 0.48, 0.86, 1.45, 0.78, 0.78, 0.52),
            ( 0.98, 0.84, 0.92, 0.78, 0.82, 0.64),
        ],
    },
    # 4. SUV — Titan Ridge X (high-clearance rugged 4x4 + roof rails)
    "vehicle_suv": {
        "half_width": 1.00, "z_front": 2.30, "z_rear": -2.26,
        "y_bumper": 0.48, "belt_y": 1.12, "roof_y": 1.82,
        "cab_z0": -1.84, "cab_z1": 0.72, "cab_top_taper": 0.84,
        "ws_rake": 0.36, "rw_rake": 0.20, "two_door": False,
        "door_len": 1.08, "seat_z": 0.04, "seat_y": 0.72,
        "hl_y": 0.88, "tl_y": 0.96, "wheel_radius": 0.42, "wheel_width": 0.28, "spokes": 6,
        "exhaust_x": [-0.56, 0.56],
        "roof_rails": (-1.70, 0.55, 1.88, 0.66),
        "lower_stations": [
            (-2.26, 0.44, 1.14, 0.94, 0.94, 0.48),
            (-1.72, 0.38, 1.14, 1.00, 0.95, 0.42),
            ( 0.96, 0.38, 1.14, 1.00, 0.95, 0.42),
            ( 1.88, 0.40, 1.08, 0.97, 0.90, 0.48),
            ( 2.30, 0.44, 0.92, 0.90, 0.86, 0.56),
        ],
        "cabin_stations": [
            (-2.06, 1.08, 1.72, 0.90, 0.85, 0.48),
            (-1.72, 1.08, 1.82, 0.92, 0.84, 0.44),
            ( 0.66, 1.08, 1.82, 0.92, 0.84, 0.44),
            ( 1.08, 1.06, 1.16, 0.92, 0.88, 0.54),
        ],
    },
    # 5. Pickup Truck — Bramwell Hauler (crew cab + open rear cargo bed)
    "vehicle_pickup_truck": {
        "half_width": 1.02, "z_front": 2.54, "z_rear": -2.50,
        "y_bumper": 0.50, "belt_y": 1.16, "roof_y": 1.86,
        "cab_z0": -0.44, "cab_z1": 0.92, "cab_top_taper": 0.84,
        "ws_rake": 0.36, "rw_rake": 0.08, "two_door": False,
        "door_len": 1.08, "seat_z": 0.24, "seat_y": 0.76,
        "hl_y": 0.92, "tl_y": 0.96, "wheel_radius": 0.44, "wheel_width": 0.29, "spokes": 6,
        "exhaust_x": [-0.62],
        "pickup_bed": (-2.44, -0.50, 0.68, 1.16, 0.98),
        "lower_stations": [
            (-2.50, 0.46, 0.72, 0.94, 0.96, 0.46),
            (-0.56, 0.40, 0.74, 1.00, 0.96, 0.44),
            (-0.46, 0.40, 1.18, 1.02, 0.95, 0.42),
            ( 1.18, 0.40, 1.18, 1.02, 0.95, 0.42),
            ( 2.10, 0.42, 1.12, 0.98, 0.90, 0.48),
            ( 2.54, 0.46, 0.96, 0.92, 0.86, 0.54),
        ],
        "cabin_stations": [
            (-0.50, 1.12, 1.84, 0.92, 0.85, 0.46),
            (-0.36, 1.12, 1.86, 0.94, 0.84, 0.44),
            ( 0.84, 1.12, 1.86, 0.94, 0.84, 0.44),
            ( 1.28, 1.10, 1.20, 0.94, 0.88, 0.54),
        ],
    },
    # 6. Delivery Van — Metro Cargo V8 (high-roof commercial van)
    "vehicle_delivery_van": {
        "half_width": 1.02, "z_front": 2.46, "z_rear": -2.52,
        "y_bumper": 0.42, "belt_y": 1.24, "roof_y": 2.24,
        "cab_z0": -2.26, "cab_z1": 1.24, "cab_top_taper": 0.88,
        "ws_rake": 0.48, "rw_rake": 0.08, "two_door": True,
        "door_len": 1.06, "seat_z": 0.78, "seat_y": 0.82,
        "hl_y": 0.80, "tl_y": 1.04, "wheel_radius": 0.39, "wheel_width": 0.26, "spokes": 5,
        "exhaust_x": [-0.58],
        "lower_stations": [
            (-2.52, 0.40, 1.26, 0.98, 0.97, 0.40),
            (-1.90, 0.34, 1.26, 1.02, 0.98, 0.36),
            ( 1.38, 0.34, 1.24, 1.02, 0.96, 0.38),
            ( 2.06, 0.36, 1.12, 0.98, 0.90, 0.48),
            ( 2.46, 0.40, 0.92, 0.92, 0.86, 0.58),
        ],
        "cabin_stations": [
            (-2.46, 1.20, 2.20, 0.96, 0.90, 0.40),
            (-2.12, 1.20, 2.24, 0.98, 0.88, 0.38),
            ( 1.16, 1.20, 2.22, 0.96, 0.88, 0.42),
            ( 1.72, 1.16, 1.26, 0.94, 0.90, 0.54),
        ],
    },
}


# ==============================================================================
# Spec-Compliant GLB 2.0 Exporter
# ==============================================================================

def export_glb(output_path, prim_entries, plate_seed=1):
    """
    Packs all named primitives, PBR materials, and embedded RGBA8 PNG textures
    into a single spec-compliant glTF 2.0 binary (.glb) file.
    """
    paint_png = make_paint_texture()
    tire_png = make_tire_texture()
    trim_png = make_trim_plate_texture(plate_seed)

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

    # Embed 3 PNG images
    img_bvs = [
        append_bytes(paint_png),
        append_bytes(tire_png),
        append_bytes(trim_png),
    ]
    images = [
        {"name": "vehicle_paint", "mimeType": "image/png", "bufferView": img_bvs[0]},
        {"name": "vehicle_tire",  "mimeType": "image/png", "bufferView": img_bvs[1]},
        {"name": "vehicle_trim",  "mimeType": "image/png", "bufferView": img_bvs[2]},
    ]
    textures = [
        {"source": 0},
        {"source": 1},
        {"source": 2},
    ]

    # 9 Reusable PBR Materials (indexed 0..8)
    materials = [
        # 0: Body Paint (glossy metallic clearcoat, runtime tinted)
        {"name": "body_paint", "pbrMetallicRoughness": {"baseColorFactor": [1.0, 1.0, 1.0, 1.0], "baseColorTexture": {"index": 0}, "metallicFactor": 0.45, "roughnessFactor": 0.22}},
        # 1: Tinted Automotive Glass
        {"name": "glass", "pbrMetallicRoughness": {"baseColorFactor": [0.10, 0.16, 0.24, 0.92], "metallicFactor": 0.25, "roughnessFactor": 0.08}},
        # 2: Trim / Bumpers / Seats / Dashboard / Frame
        {"name": "trim_interior", "pbrMetallicRoughness": {"baseColorFactor": [0.22, 0.24, 0.27, 1.0], "baseColorTexture": {"index": 2}, "metallicFactor": 0.18, "roughnessFactor": 0.62}},
        # 3: Headlights (emissive modulated at runtime)
        {"name": "lights_head", "pbrMetallicRoughness": {"baseColorFactor": [0.95, 0.96, 0.88, 1.0], "metallicFactor": 0.1, "roughnessFactor": 0.12}, "emissiveFactor": [0.15, 0.15, 0.12]},
        # 4: Brake / Tail Lights
        {"name": "lights_brake", "pbrMetallicRoughness": {"baseColorFactor": [0.82, 0.10, 0.10, 1.0], "metallicFactor": 0.1, "roughnessFactor": 0.18}, "emissiveFactor": [0.12, 0.01, 0.01]},
        # 5: Reverse Lights
        {"name": "lights_reverse", "pbrMetallicRoughness": {"baseColorFactor": [0.92, 0.94, 0.96, 1.0], "metallicFactor": 0.1, "roughnessFactor": 0.15}},
        # 6: Turn / Hazard Indicators
        {"name": "lights_indicator", "pbrMetallicRoughness": {"baseColorFactor": [0.96, 0.62, 0.08, 1.0], "metallicFactor": 0.1, "roughnessFactor": 0.20}},
        # 7: Tire Rubber
        {"name": "wheel_tire", "pbrMetallicRoughness": {"baseColorFactor": [0.18, 0.18, 0.20, 1.0], "baseColorTexture": {"index": 1}, "metallicFactor": 0.04, "roughnessFactor": 0.86}},
        # 8: Alloy Wheel Rim (runtime tinted by rim finish)
        {"name": "wheel_rim", "pbrMetallicRoughness": {"baseColorFactor": [0.84, 0.86, 0.90, 1.0], "metallicFactor": 0.78, "roughnessFactor": 0.24}},
    ]

    gltf_prims = []
    for slot_name, mesh_buf, mat_idx in prim_entries:
        vcount = mesh_buf.vertex_count()
        if vcount == 0 or len(mesh_buf.idx) == 0:
            continue
        assert vcount < 65535, f"Slot {slot_name} exceeds uint16 vertex limit ({vcount})"

        # Compute exact min/max for POSITION
        xs = mesh_buf.pos[0::3]
        ys = mesh_buf.pos[1::3]
        zs = mesh_buf.pos[2::3]
        p_min = [min(xs), min(ys), min(zs)]
        p_max = [max(xs), max(ys), max(zs)]

        pos_bv = append_bytes(struct.pack(f"<{len(mesh_buf.pos)}f", *mesh_buf.pos), target=34962)
        pos_acc = len(accessors)
        accessors.append({
            "bufferView": pos_bv, "componentType": 5126, "count": vcount,
            "type": "VEC3", "min": p_min, "max": p_max
        })

        nrm_bv = append_bytes(struct.pack(f"<{len(mesh_buf.norm)}f", *mesh_buf.norm), target=34962)
        nrm_acc = len(accessors)
        accessors.append({
            "bufferView": nrm_bv, "componentType": 5126, "count": vcount, "type": "VEC3"
        })

        uv_bv = append_bytes(struct.pack(f"<{len(mesh_buf.uv)}f", *mesh_buf.uv), target=34962)
        uv_acc = len(accessors)
        accessors.append({
            "bufferView": uv_bv, "componentType": 5126, "count": vcount, "type": "VEC2"
        })

        idx_bv = append_bytes(struct.pack(f"<{len(mesh_buf.idx)}H", *mesh_buf.idx), target=34963)
        idx_acc = len(accessors)
        accessors.append({
            "bufferView": idx_bv, "componentType": 5123, "count": len(mesh_buf.idx), "type": "SCALAR"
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
            "generator": "Project Infinity Vehicle GLB Generator (Phase 2.4)"
        },
        "scene": 0,
        "scenes": [{"nodes": [0]}],
        "nodes": [{"name": os.path.splitext(os.path.basename(output_path))[0], "mesh": 0}],
        "meshes": [{"name": "vehicle_mesh", "primitives": gltf_prims}],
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
    out_dir = os.path.join("app", "src", "main", "assets", "models", "vehicles")
    os.makedirs(out_dir, exist_ok=True)

    seed = 1
    for name, spec in FOUR_WHEEL_SPECS.items():
        prims = build_four_wheel_vehicle(spec)
        path = os.path.join(out_dir, f"{name}.glb")
        export_glb(path, prims, plate_seed=seed)
        seed += 1
        print(f"Generated {path} ({os.path.getsize(path):,} bytes)")

    moto_path = os.path.join(out_dir, "vehicle_motorcycle.glb")
    export_glb(moto_path, build_motorcycle(), plate_seed=7)
    print(f"Generated {moto_path} ({os.path.getsize(moto_path):,} bytes)")

    bike_path = os.path.join(out_dir, "vehicle_bicycle.glb")
    export_glb(bike_path, build_bicycle(), plate_seed=8)
    print(f"Generated {bike_path} ({os.path.getsize(bike_path):,} bytes)")


if __name__ == "__main__":
    main()
