#!/usr/bin/env python3
"""
Independent glTF 2.0 / GLB validator and CPU software rasterizer for Project Infinity (Phase 2.1-R1).
Validates every header, accessor, index range, triangle edge length, normal, UV, joint, weight,
inverse bind matrix, and animation clip, and optionally renders orthographic PNG diagnostic sheets
for visual inspection of static, bind-pose, and CPU-skinned animation states.
"""

import json
import math
import os
import struct
import sys
import zlib


def decode_png_rgba(png_bytes):
    """Minimal pure-Python RGBA8 PNG decoder (for textures produced by our pipeline)."""
    assert png_bytes[:8] == b"\x89PNG\r\n\x1a\n", "Invalid PNG signature"
    pos = 8
    width = height = 0
    idat = bytearray()
    while pos < len(png_bytes):
        length = struct.unpack(">I", png_bytes[pos : pos + 4])[0]
        tag = png_bytes[pos + 4 : pos + 8]
        data = png_bytes[pos + 8 : pos + 8 + length]
        pos += 12 + length
        if tag == b"IHDR":
            width, height, bit_depth, color_type, _, _, _ = struct.unpack(">IIBBBBB", data)
            assert bit_depth == 8 and color_type == 6, f"Expected RGBA8 PNG, got {bit_depth}/{color_type}"
        elif tag == b"IDAT":
            idat.extend(data)
        elif tag == b"IEND":
            break
    raw = zlib.decompress(bytes(idat))
    out = bytearray(width * height * 4)
    stride = width * 4
    for y in range(height):
        flt = raw[y * (stride + 1)]
        assert flt == 0, f"Unexpected PNG filter {flt}"
        src = y * (stride + 1) + 1
        out[y * stride : (y + 1) * stride] = raw[src : src + stride]
    return width, height, out


def encode_png_rgba(width, height, rgba):
    def chunk(tag, data):
        crc = zlib.crc32(tag + data) & 0xFFFFFFFF
        return struct.pack(">I", len(data)) + tag + data + struct.pack(">I", crc)

    raw = bytearray()
    stride = width * 4
    for y in range(height):
        raw.append(0)
        raw.extend(rgba[y * stride : (y + 1) * stride])
    ihdr = struct.pack(">IIBBBBB", width, height, 8, 6, 0, 0, 0)
    idat = zlib.compress(bytes(raw), level=6)
    return b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", ihdr) + chunk(b"IDAT", idat) + chunk(b"IEND", b"")


def parse_glb(path):
    with open(path, "rb") as f:
        data = f.read()
    magic, version, total_len = struct.unpack_from("<III", data, 0)
    assert magic == 0x46546C67, f"Bad magic in {path}"
    assert version == 2, f"Bad version {version}"
    assert total_len == len(data), f"Length mismatch {total_len} != {len(data)}"

    pos = 12
    json_doc = None
    bin_blob = None
    while pos + 8 <= total_len:
        clen, ctype = struct.unpack_from("<II", data, pos)
        cdata = data[pos + 8 : pos + 8 + clen]
        pos += 8 + clen
        if ctype == 0x4E4F534A:
            json_doc = json.loads(cdata.decode("utf-8"))
        elif ctype == 0x004E4942:
            bin_blob = cdata
    assert json_doc is not None and bin_blob is not None
    return json_doc, bin_blob


def read_accessor(doc, bin_blob, acc_idx):
    acc = doc["accessors"][acc_idx]
    bv = doc["bufferViews"][acc["bufferView"]]
    offset = bv.get("byteOffset", 0) + acc.get("byteOffset", 0)
    count = acc["count"]
    ctype = acc["componentType"]
    atype = acc["type"]
    ncomp = {"SCALAR": 1, "VEC2": 2, "VEC3": 3, "VEC4": 4, "MAT4": 16}[atype]
    fmt_char, csize = {5121: ("B", 1), 5123: ("H", 2), 5125: ("I", 4), 5126: ("f", 4)}[ctype]
    stride = bv.get("byteStride", ncomp * csize)
    out = []
    for i in range(count):
        base = offset + i * stride
        vals = struct.unpack_from("<" + fmt_char * ncomp, bin_blob, base)
        out.append(vals[0] if ncomp == 1 else vals)
    return out


def mat4_mul(a, b):
    # Column-major 4x4 multiply
    out = [0.0] * 16
    for col in range(4):
        b0, b1, b2, b3 = b[col * 4 : col * 4 + 4]
        o = col * 4
        out[o + 0] = a[0] * b0 + a[4] * b1 + a[8] * b2 + a[12] * b3
        out[o + 1] = a[1] * b0 + a[5] * b1 + a[9] * b2 + a[13] * b3
        out[o + 2] = a[2] * b0 + a[6] * b1 + a[10] * b2 + a[14] * b3
        out[o + 3] = a[3] * b0 + a[7] * b1 + a[11] * b2 + a[15] * b3
    return out


def trs_to_mat4(t, r, s):
    qx, qy, qz, qw = r
    xx, yy, zz = qx * qx, qy * qy, qz * qz
    xy, xz, yz = qx * qy, qx * qz, qy * qz
    wx, wy, wz = qw * qx, qw * qy, qw * qz
    return [
        (1.0 - 2.0 * (yy + zz)) * s[0], (2.0 * (xy + wz)) * s[0], (2.0 * (xz - wy)) * s[0], 0.0,
        (2.0 * (xy - wz)) * s[1], (1.0 - 2.0 * (xx + zz)) * s[1], (2.0 * (yz + wx)) * s[1], 0.0,
        (2.0 * (xz + wy)) * s[2], (2.0 * (yz - wx)) * s[2], (1.0 - 2.0 * (xx + yy)) * s[2], 0.0,
        t[0], t[1], t[2], 1.0,
    ]


def evaluate_skin_matrices(doc, bin_blob, clip_name=None, frac=0.0):
    nodes = doc["nodes"]
    n_nodes = len(nodes)
    t_arr = [list(n.get("translation", [0.0, 0.0, 0.0])) for n in nodes]
    r_arr = [list(n.get("rotation", [0.0, 0.0, 0.0, 1.0])) for n in nodes]
    s_arr = [list(n.get("scale", [1.0, 1.0, 1.0])) for n in nodes]

    if clip_name is not None:
        clip = next(a for a in doc["animations"] if a["name"] == clip_name)
        for ch in clip["channels"]:
            target = ch["target"]["node"]
            path = ch["target"]["path"]
            samp = clip["samplers"][ch["sampler"]]
            times = read_accessor(doc, bin_blob, samp["input"])
            vals = read_accessor(doc, bin_blob, samp["output"])
            t = frac * times[-1]
            k = 0
            while k + 1 < len(times) - 1 and times[k + 1] <= t:
                k += 1
            k1 = min(k + 1, len(times) - 1)
            span = max(1e-6, times[k1] - times[k])
            u = max(0.0, min(1.0, (t - times[k]) / span)) if k1 != k else 0.0
            a, b = vals[k], vals[k1]
            if path == "translation":
                t_arr[target] = [a[i] + (b[i] - a[i]) * u for i in range(3)]
            elif path == "scale":
                s_arr[target] = [a[i] + (b[i] - a[i]) * u for i in range(3)]
            elif path == "rotation":
                dot = sum(a[i] * b[i] for i in range(4))
                if dot < 0:
                    b = tuple(-x for x in b)
                q = [a[i] + (b[i] - a[i]) * u for i in range(4)]
                ql = math.sqrt(sum(x * x for x in q))
                r_arr[target] = [x / ql for x in q]

    parent_of = [-1] * n_nodes
    for idx, n in enumerate(nodes):
        for c in n.get("children", []):
            parent_of[c] = idx

    globals_m = [None] * n_nodes

    def get_global(idx):
        if globals_m[idx] is not None:
            return globals_m[idx]
        loc = trs_to_mat4(t_arr[idx], r_arr[idx], s_arr[idx])
        p = parent_of[idx]
        g = loc if p < 0 else mat4_mul(get_global(p), loc)
        globals_m[idx] = g
        return g

    for i in range(n_nodes):
        get_global(i)

    skin = doc["skins"][0]
    ibms = read_accessor(doc, bin_blob, skin["inverseBindMatrices"])
    skin_mats = []
    for j, j_node in enumerate(skin["joints"]):
        skin_mats.append(mat4_mul(globals_m[j_node], list(ibms[j])))
    return skin_mats


def skin_pos_norm(pos, norm, jts, wts, skin_mats):
    px, py, pz = pos
    nx, ny, nz = norm
    sx = sy = sz = 0.0
    snx = sny = snz = 0.0
    for k in range(4):
        w = wts[k]
        if w <= 0.0:
            continue
        m = skin_mats[jts[k]]
        sx += w * (m[0] * px + m[4] * py + m[8] * pz + m[12])
        sy += w * (m[1] * px + m[5] * py + m[9] * pz + m[13])
        sz += w * (m[2] * px + m[6] * py + m[10] * pz + m[14])
        snx += w * (m[0] * nx + m[4] * ny + m[8] * nz)
        sny += w * (m[1] * nx + m[5] * ny + m[9] * nz)
        snz += w * (m[2] * nx + m[6] * ny + m[10] * nz)
    nl = math.sqrt(snx * snx + sny * sny + snz * snz)
    if nl > 1e-6:
        snx /= nl; sny /= nl; snz /= nl
    return (sx, sy, sz), (snx, sny, snz)


def validate_model(path):
    doc, bin_blob = parse_glb(path)
    skin = doc["skins"][0]
    j_count = len(skin["joints"])
    prims = doc["meshes"][0]["primitives"]

    min_x = min_y = min_z = 1e9
    max_x = max_y = max_z = -1e9
    max_static_edge = 0.0
    total_tris = 0

    parsed_prims = []
    for pr in prims:
        slot = pr.get("extras", {}).get("slotName", "unknown")
        pos = read_accessor(doc, bin_blob, pr["attributes"]["POSITION"])
        nrm = read_accessor(doc, bin_blob, pr["attributes"]["NORMAL"])
        uvs = read_accessor(doc, bin_blob, pr["attributes"]["TEXCOORD_0"])
        jts = read_accessor(doc, bin_blob, pr["attributes"]["JOINTS_0"])
        wts = read_accessor(doc, bin_blob, pr["attributes"]["WEIGHTS_0"])
        idx = read_accessor(doc, bin_blob, pr["indices"])
        nv = len(pos)
        assert len(idx) % 3 == 0
        for ii in idx:
            assert 0 <= ii < nv, f"{slot}: index {ii} out of range 0..{nv-1}"
        for p, n, j, w in zip(pos, nrm, jts, wts):
            for c in p + n + w:
                assert math.isfinite(c), f"{slot}: non-finite float"
            nl = math.sqrt(n[0]**2 + n[1]**2 + n[2]**2)
            assert 0.9 <= nl <= 1.1, f"{slot}: unnormalized normal {nl}"
            for ji in j:
                assert 0 <= ji < j_count, f"{slot}: bad joint {ji}"
            ws = sum(w)
            assert abs(ws - 1.0) < 1e-3, f"{slot}: weight sum {ws}"
            min_x = min(min_x, p[0]); max_x = max(max_x, p[0])
            min_y = min(min_y, p[1]); max_y = max(max_y, p[1])
            min_z = min(min_z, p[2]); max_z = max(max_z, p[2])
        for t in range(0, len(idx), 3):
            a, b, c = pos[idx[t]], pos[idx[t + 1]], pos[idx[t + 2]]
            for u, v in ((a, b), (b, c), (c, a)):
                e = math.dist(u, v)
                if e > max_static_edge:
                    max_static_edge = e
        total_tris += len(idx) // 3
        parsed_prims.append((slot, pr["material"], pos, nrm, uvs, jts, wts, idx))

    # Stage B: Bind-pose exact identity check
    bind_mats = evaluate_skin_matrices(doc, bin_blob, clip_name=None)
    max_bind_err = 0.0
    for slot, _mat, pos, nrm, _uvs, jts, wts, _idx in parsed_prims:
        for p, n, j, w in zip(pos, nrm, jts, wts):
            sp, _ = skin_pos_norm(p, n, j, w, bind_mats)
            err = math.dist(p, sp)
            if err > max_bind_err:
                max_bind_err = err
    assert max_bind_err < 1e-4, f"Bind pose mismatch: {max_bind_err}"

    # Stage C: CPU reference skinning across ALL animation clips
    max_anim_edge = 0.0
    for anim in doc["animations"]:
        aname = anim["name"]
        for frac in (0.0, 0.25, 0.5, 0.75):
            sm = evaluate_skin_matrices(doc, bin_blob, clip_name=aname, frac=frac)
            for slot, _mat, pos, nrm, _uvs, jts, wts, idx in parsed_prims:
                spos = [skin_pos_norm(p, n, j, w, sm)[0] for p, n, j, w in zip(pos, nrm, jts, wts)]
                for t in range(0, len(idx), 3):
                    a, b, c = spos[idx[t]], spos[idx[t + 1]], spos[idx[t + 2]]
                    for u, v in ((a, b), (b, c), (c, a)):
                        e = math.dist(u, v)
                        if e > max_anim_edge:
                            max_anim_edge = e
    assert max_anim_edge < 0.40, f"Animated stretched triangle detected: {max_anim_edge:.3f}m"

    print(
        f"[PASS] {os.path.basename(path)}: {total_tris} tris | "
        f"bounds X[{min_x:.2f},{max_x:.2f}] Y[{min_y:.3f},{max_y:.2f}] Z[{min_z:.2f},{max_z:.2f}] | "
        f"maxStaticEdge={max_static_edge:.3f}m | bindErr={max_bind_err:.6f}m | "
        f"maxAnimEdge={max_anim_edge:.3f}m ({len(doc['animations'])} clips)"
    )
    return doc, bin_blob, parsed_prims


def render_diagnostic_sheet(doc, bin_blob, parsed_prims, out_png, is_female=False):
    """Renders 4 orthographic views side-by-side: Front, 3/4, Side, Close-up Face + CPU-skinned Run."""
    # Decode embedded PNG textures
    imgs = []
    for img in doc["images"]:
        bv = doc["bufferViews"][img["bufferView"]]
        off = bv.get("byteOffset", 0)
        png_bytes = bin_blob[off : off + bv["byteLength"]]
        imgs.append(decode_png_rgba(png_bytes))

    # Realistic default customization palette
    skin_rgb = (0.91, 0.75, 0.62)
    top_rgb = (0.18, 0.34, 0.56) if not is_female else (0.58, 0.22, 0.30)
    bot_rgb = (0.15, 0.19, 0.27)
    shoe_rgb = (0.92, 0.93, 0.95)
    hair_rgb = (0.18, 0.12, 0.09)

    active_hair = "hair_ponytail" if is_female else "hair_short_fade"

    panel_w, panel_h = 220, 340
    panels = [
        ("front", 0.0, 0.90, 2.05, None, 0.0),
        ("three_quarter", 36.0, 0.90, 2.05, "idle", 0.25),
        ("side", 88.0, 0.90, 2.05, None, 0.0),
        ("face", 10.0, 1.54 if is_female else 1.61, 0.44, None, 0.0),
        ("run_3q", 42.0, 0.88, 2.10, "run", 0.25),
    ]
    W = panel_w * len(panels)
    H = panel_h
    fb = bytearray(W * H * 4)
    # Neutral dark-slate studio background gradient
    for y in range(H):
        t = y / float(H - 1)
        bg_r = int(28 + (1.0 - t) * 28)
        bg_g = int(34 + (1.0 - t) * 32)
        bg_b = int(46 + (1.0 - t) * 38)
        for x in range(W):
            i = (y * W + x) * 4
            fb[i] = bg_r; fb[i + 1] = bg_g; fb[i + 2] = bg_b; fb[i + 3] = 255

    light_dir = (0.45, 0.65, 0.61)
    ll = math.sqrt(sum(c * c for c in light_dir))
    light_dir = tuple(c / ll for c in light_dir)

    for p_idx, (_label, yaw_deg, cy, view_h, clip_name, frac) in enumerate(panels):
        ox0 = p_idx * panel_w
        zbuf = [-1e9] * (panel_w * panel_h)
        yaw = math.radians(yaw_deg)
        cyaw, syaw = math.cos(yaw), math.sin(yaw)
        sm = evaluate_skin_matrices(doc, bin_blob, clip_name=clip_name, frac=frac) if clip_name else None
        scale_px = panel_h / view_h

        for slot, mat_idx, pos, nrm, uvs, jts, wts, idx in parsed_prims:
            if slot.startswith("hair_") and slot != active_hair:
                continue
            mat_tex_idx = {0: 0, 1: -1, 2: 1, 3: 2, 4: 4, 5: 3}[mat_idx]
            tex = imgs[mat_tex_idx] if mat_tex_idx >= 0 else None
            tint = {0: skin_rgb, 1: skin_rgb, 2: top_rgb, 3: bot_rgb, 4: shoe_rgb, 5: hair_rgb}[mat_idx]

            # Transform vertices
            v_screen = []
            v_norm = []
            for p, n, j, w in zip(pos, nrm, jts, wts):
                if sm is not None:
                    p, n = skin_pos_norm(p, n, j, w, sm)
                rx = p[0] * cyaw + p[2] * syaw
                ry = p[1]
                rz = -p[0] * syaw + p[2] * cyaw
                rnx = n[0] * cyaw + n[2] * syaw
                rny = n[1]
                rnz = -n[0] * syaw + n[2] * cyaw
                sx = panel_w * 0.5 + rx * scale_px
                sy = panel_h * 0.5 - (ry - cy) * scale_px
                v_screen.append((sx, sy, rz))
                v_norm.append((rnx, rny, rnz))

            for t in range(0, len(idx), 3):
                i0, i1, i2 = idx[t], idx[t + 1], idx[t + 2]
                x0, y0, z0 = v_screen[i0]
                x1, y1, z1 = v_screen[i1]
                x2, y2, z2 = v_screen[i2]
                # Backface cull in screen space (Y is flipped so front CCW has area < 0)
                area = (x1 - x0) * (y2 - y0) - (y1 - y0) * (x2 - x0)
                if area >= -1e-5:
                    continue
                inv_a = 1.0 / area
                minx = max(0, int(math.floor(min(x0, x1, x2))))
                maxx = min(panel_w - 1, int(math.ceil(max(x0, x1, x2))))
                miny = max(0, int(math.floor(min(y0, y1, y2))))
                maxy = min(panel_h - 1, int(math.ceil(max(y0, y1, y2))))
                n0, n1, n2 = v_norm[i0], v_norm[i1], v_norm[i2]
                u0, u1, u2 = uvs[i0], uvs[i1], uvs[i2]

                for py in range(miny, maxy + 1):
                    py_c = py + 0.5
                    for px in range(minx, maxx + 1):
                        px_c = px + 0.5
                        w0 = ((x1 - px_c) * (y2 - py_c) - (y1 - py_c) * (x2 - px_c)) * inv_a
                        w1 = ((x2 - px_c) * (y0 - py_c) - (y2 - py_c) * (x0 - px_c)) * inv_a
                        w2 = 1.0 - w0 - w1
                        if w0 < 0.0 or w1 < 0.0 or w2 < 0.0:
                            continue
                        z = w0 * z0 + w1 * z1 + w2 * z2
                        zi = py * panel_w + px
                        if z <= zbuf[zi]:
                            continue
                        zbuf[zi] = z

                        nx = w0 * n0[0] + w1 * n1[0] + w2 * n2[0]
                        ny = w0 * n0[1] + w1 * n1[1] + w2 * n2[1]
                        nz = w0 * n0[2] + w1 * n1[2] + w2 * n2[2]
                        nl = math.sqrt(nx * nx + ny * ny + nz * nz) + 1e-6
                        nx /= nl; ny /= nl; nz /= nl

                        u = (w0 * u0[0] + w1 * u1[0] + w2 * u2[0]) % 1.0
                        v = (w0 * u0[1] + w1 * u1[1] + w2 * u2[1]) % 1.0

                        if tex is not None:
                            tw, th, tbuf = tex
                            tx = min(tw - 1, max(0, int(u * (tw - 1))))
                            ty = min(th - 1, max(0, int(v * (th - 1))))
                            ti = (ty * tw + tx) * 4
                            tr, tg, tb, ta = tbuf[ti] / 255.0, tbuf[ti + 1] / 255.0, tbuf[ti + 2] / 255.0, tbuf[ti + 3] / 255.0
                            if mat_idx == 0:
                                # Face shader: alpha blends between untinted feature (eyes) and skin-tinted face
                                r = tr * (1.0 - ta) + (tr * tint[0]) * ta
                                g = tg * (1.0 - ta) + (tg * tint[1]) * ta
                                b = tb * (1.0 - ta) + (tb * tint[2]) * ta
                            else:
                                r, g, b = tr * tint[0], tg * tint[1], tb * tint[2]
                        else:
                            r, g, b = tint

                        ndotl = max(0.0, nx * light_dir[0] + ny * light_dir[1] + nz * light_dir[2])
                        fill = max(0.0, nx * -0.5 + ny * 0.2 + nz * 0.5) * 0.30
                        rim = (1.0 - max(0.0, nz)) ** 2 * 0.16
                        lit = 0.34 + ndotl * 0.72 + fill + rim
                        fi = (py * W + (ox0 + px)) * 4
                        fb[fi] = min(255, int(r * lit * 255.0))
                        fb[fi + 1] = min(255, int(g * lit * 255.0))
                        fb[fi + 2] = min(255, int(b * lit * 255.0))
                        fb[fi + 3] = 255

    with open(out_png, "wb") as f:
        f.write(encode_png_rgba(W, H, fb))
    print(f"Rendered diagnostic sheet: {out_png} ({W}x{H})")


if __name__ == "__main__":
    render = "--render" in sys.argv
    m_doc, m_bin, m_prims = validate_model("app/src/main/assets/models/character_male.glb")
    f_doc, f_bin, f_prims = validate_model("app/src/main/assets/models/character_female.glb")
    if render:
        render_diagnostic_sheet(m_doc, m_bin, m_prims, "tools/_diag_male.png", is_female=False)
        render_diagnostic_sheet(f_doc, f_bin, f_prims, "tools/_diag_female.png", is_female=True)
