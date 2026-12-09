#!/usr/bin/env python3
"""
Generates high-quality sculpted 3D Wavefront .obj landscape meshes for the BioRuin 3D
The Last of Us Pacific Northwest Overgrown Valley:
  1. terrain_grass_tile.obj : 12m x 12m subdivided tileable micro-relief grass terrain
  2. pine_tree.obj          : Multi-tiered organic Pacific Northwest Douglas Fir / Pine tree
  3. mossy_boulder.obj      : Sculpted irregular mossy granite valley rock outcrop
  4. valley_hill_ring.obj   : Continuous 360-degree rolling forested mountain/hill horizon ring
  5. fallen_log.obj         : Mossy fallen pine log cover prop
"""
import math
import os

OUT_DIR = os.path.join("app", "src", "main", "assets", "models")
os.makedirs(OUT_DIR, exist_ok=True)


def normalize(v):
    l = math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2])
    if l < 1e-8:
        return (0.0, 1.0, 0.0)
    return (v[0] / l, v[1] / l, v[2] / l)


def cross(a, b):
    return (
        a[1] * b[2] - a[2] * b[1],
        a[2] * b[0] - a[0] * b[2],
        a[0] * b[1] - a[1] * b[0],
    )


def sub(a, b):
    return (a[0] - b[0], a[1] - b[1], a[2] - b[2])


def write_obj(filename, verts, uvs, norms, faces):
    path = os.path.join(OUT_DIR, filename)
    with open(path, "w", encoding="utf-8") as f:
        f.write(f"# BioRuin 3D TLOU Valley Asset: {filename}\n")
        for x, y, z in verts:
            f.write(f"v {x:.5f} {y:.5f} {z:.5f}\n")
        for u, v in uvs:
            f.write(f"vt {u:.5f} {v:.5f}\n")
        for nx, ny, nz in norms:
            f.write(f"vn {nx:.5f} {ny:.5f} {nz:.5f}\n")
        for a, b, c in faces:
            f.write(f"f {a}/{a}/{a} {b}/{b}/{b} {c}/{c}/{c}\n")
    print(f"Wrote {path}: {len(verts)} verts, {len(faces)} tris")


def compute_smooth_normals(verts, faces):
    acc = [[0.0, 0.0, 0.0] for _ in verts]
    for i0, i1, i2 in faces:
        v0 = verts[i0 - 1]
        v1 = verts[i1 - 1]
        v2 = verts[i2 - 1]
        fn = cross(sub(v1, v0), sub(v2, v0))
        for idx in (i0 - 1, i1 - 1, i2 - 1):
            acc[idx][0] += fn[0]
            acc[idx][1] += fn[1]
            acc[idx][2] += fn[2]
    return [normalize(n) for n in acc]


def gen_terrain_grass_tile():
    """12m x 12m subdivided terrain tile with seamless periodic micro-relief (0 seams across tiles)."""
    size = 12.0
    half = size * 0.5
    divs = 16
    verts, uvs, faces = [], [], []
    two_pi = 2.0 * math.pi

    def height_at(u, v):
        # Periodic in [0,1] -> identical height & derivative at u=0/1 and v=0/1!
        h = (
            math.sin(u * two_pi) * math.cos(v * two_pi) * 0.016
            + math.sin((u * 2.0 + v) * two_pi) * 0.008
            + math.cos((u - v * 2.0) * two_pi) * 0.006
        )
        return h - 0.008  # Keep average slightly grounded under character soles

    for iz in range(divs + 1):
        v = iz / divs
        z = -half + v * size
        for ix in range(divs + 1):
            u = ix / divs
            x = -half + u * size
            y = height_at(u, v)
            verts.append((x, y, z))
            # Tile UV 2x2 across 12m tile -> crisp 6m texture repeat (combined with shader multi-scale!)
            uvs.append((u * 2.0, v * 2.0))

    row = divs + 1
    for iz in range(divs):
        for ix in range(divs):
            a = iz * row + ix + 1
            b = a + 1
            c = a + row
            d = c + 1
            # CCW winding facing +Y
            faces.append((a, c, b))
            faces.append((b, c, d))

    norms = compute_smooth_normals(verts, faces)
    write_obj("terrain_grass_tile.obj", verts, uvs, norms, faces)


def gen_pine_tree():
    """Organic multi-tiered Pacific Northwest Douglas Fir / Pine tree (~8.6m tall)."""
    verts, uvs, faces = [], [], []

    def add_ring_mesh(ring_verts, ring_uvs, close_top=False, top_pt=None, top_uv=(0.5, 0.5)):
        base_idx = len(verts) + 1
        num_rings = len(ring_verts)
        seg = len(ring_verts[0])
        for r_idx in range(num_rings):
            for s in range(seg):
                verts.append(ring_verts[r_idx][s])
                uvs.append(ring_uvs[r_idx][s])
        for r_idx in range(num_rings - 1):
            for s in range(seg):
                sn = (s + 1) % seg
                a = base_idx + r_idx * seg + s
                b = base_idx + r_idx * seg + sn
                c = base_idx + (r_idx + 1) * seg + s
                d = base_idx + (r_idx + 1) * seg + sn
                faces.append((a, c, b))
                faces.append((b, c, d))
        if close_top and top_pt is not None:
            tip_idx = len(verts) + 1
            verts.append(top_pt)
            uvs.append(top_uv)
            top_ring = base_idx + (num_rings - 1) * seg
            for s in range(seg):
                sn = (s + 1) % seg
                faces.append((top_ring + s, tip_idx, top_ring + sn))

    # 1. Tapered pine trunk (with slight root flare)
    seg_t = 8
    trunk_levels = [
        (-0.20, 0.42, 0.0),
        (0.65, 0.28, 0.25),
        (2.40, 0.22, 0.65),
        (5.50, 0.13, 1.35),
        (7.90, 0.04, 1.90),
    ]
    t_rings, t_uvs = [], []
    for y, rad, v_coord in trunk_levels:
        rv, ru = [], []
        for s in range(seg_t):
            ang = (s / seg_t) * 2.0 * math.pi
            flare = 1.0 + (0.14 * math.sin(ang * 3.0) if y < 0.2 else 0.0)
            rv.append((math.cos(ang) * rad * flare, y, math.sin(ang) * rad * flare))
            ru.append((s / seg_t, v_coord))
        t_rings.append(rv)
        t_uvs.append(ru)
    add_ring_mesh(t_rings, t_uvs, close_top=True, top_pt=(0.0, 8.2, 0.0), top_uv=(0.5, 2.0))

    # 2. Five overlapping organic evergreen conifer bough tiers (drooping ribbed fronds!)
    tiers = [
        # (y_bottom, y_mid, y_top, rad_outer, rad_inner, phase)
        (1.65, 2.35, 3.65, 2.55, 0.72, 0.0),
        (2.85, 3.55, 4.85, 2.22, 0.58, 0.65),
        (4.05, 4.75, 5.95, 1.85, 0.46, 1.35),
        (5.25, 5.90, 7.00, 1.42, 0.34, 2.05),
        (6.35, 7.05, 8.75, 0.96, 0.16, 2.75),
    ]
    seg_f = 14
    for y0, ym, y1, r_out, r_in, phase in tiers:
        f_rings, f_uvs = [], []
        # Underside skirt tucked slightly inward so looking up looks dense & natural
        for ring_i, (ry, rbase, droop, vuv) in enumerate([
            (y0 + 0.18, r_out * 0.52, 0.0, 0.0),
            (y0, r_out, 0.22, 0.45),
            (ym, r_out * 0.68, 0.08, 0.85),
            (y1 - 0.12, r_in, 0.0, 1.30),
        ]):
            rv, ru = [], []
            for s in range(seg_f):
                ang = (s / seg_f) * 2.0 * math.pi + phase
                # Alternating branch tips create realistic conifer silhouette
                bough_wave = 1.0 + 0.22 * math.sin(s * math.pi) + 0.10 * math.cos(ang * 3.0 + phase)
                r = rbase * (bough_wave if ring_i in (1, 2) else 1.0)
                dy = -droop * (0.5 + 0.5 * math.sin(s * math.pi))
                rv.append((math.cos(ang) * r, ry + dy, math.sin(ang) * r))
                ru.append((s / seg_f * 2.5, vuv))
            f_rings.append(rv)
            f_uvs.append(ru)
        add_ring_mesh(f_rings, f_uvs, close_top=(y1 > 8.5), top_pt=(0.0, y1 + 0.28, 0.0), top_uv=(0.5, 1.6))

    norms = compute_smooth_normals(verts, faces)
    # Bias foliage normals slightly upward for lush, soft woodland skylight illumination
    biased = []
    for i, (nx, ny, nz) in enumerate(norms):
        if verts[i][1] > 1.3:
            biased.append(normalize((nx * 0.78, ny * 0.78 + 0.35, nz * 0.78)))
        else:
            biased.append((nx, ny, nz))
    write_obj("pine_tree.obj", verts, uvs, biased, faces)


def gen_mossy_boulder():
    """Organic irregular mossy granite boulder (~2.1m wide, ~1.35m high, flat grounded base)."""
    lat_steps = 8
    lon_steps = 12
    verts, uvs, faces = [], [], []

    def displace(nx, ny, nz):
        n1 = math.sin(nx * 2.9 + 0.4) * math.cos(nz * 2.7 - 0.5) * 0.18
        n2 = math.sin((nx - nz) * 4.3 + ny * 3.1) * 0.09
        rx = 1.15 * (1.0 + n1 + n2)
        ry = 0.88 * (1.0 + n1 * 0.7 - n2 * 0.5)
        rz = 1.02 * (1.0 - n1 * 0.8 + n2)
        px = nx * rx
        py = ny * ry + 0.52
        pz = nz * rz
        # Ground the underside cleanly below y=0
        if py < -0.14:
            py = -0.14
        return (px, py, pz)

    # Top pole
    verts.append(displace(0.0, 1.0, 0.0))
    uvs.append((0.5, 0.0))
    for ilat in range(1, lat_steps):
        phi = (ilat / lat_steps) * math.pi
        sp, cp = math.sin(phi), math.cos(phi)
        for ilon in range(lon_steps):
            theta = (ilon / lon_steps) * 2.0 * math.pi
            nx, ny, nz = sp * math.cos(theta), cp, sp * math.sin(theta)
            verts.append(displace(nx, ny, nz))
            uvs.append((ilon / lon_steps * 2.0, ilat / lat_steps * 2.0))
    # Bottom pole
    verts.append(displace(0.0, -1.0, 0.0))
    uvs.append((0.5, 2.0))

    top_idx = 1
    bot_idx = len(verts)
    for ilon in range(lon_steps):
        nlon = (ilon + 1) % lon_steps
        faces.append((top_idx, 2 + nlon, 2 + ilon))
    for ilat in range(lat_steps - 2):
        r0 = 2 + ilat * lon_steps
        r1 = r0 + lon_steps
        for ilon in range(lon_steps):
            nlon = (ilon + 1) % lon_steps
            a, b = r0 + ilon, r0 + nlon
            c, d = r1 + ilon, r1 + nlon
            faces.append((a, b, c))
            faces.append((b, d, c))
    last_ring = 2 + (lat_steps - 2) * lon_steps
    for ilon in range(lon_steps):
        nlon = (ilon + 1) % lon_steps
        faces.append((last_ring + ilon, last_ring + nlon, bot_idx))

    norms = compute_smooth_normals(verts, faces)
    write_obj("mossy_boulder.obj", verts, uvs, norms, faces)


def gen_valley_hill_ring():
    """Continuous 360-degree rolling forested hills surrounding the playable -60..+60m valley."""
    seg_ang = 72
    rings = [
        # (radius, base_height, amp_factor, v_uv)
        (58.0, -0.35, 0.00, 0.0),
        (68.0, 2.8, 0.35, 1.5),
        (82.0, 10.5, 0.85, 3.5),
        (98.0, 19.5, 1.00, 6.0),
        (118.0, 12.0, 0.60, 8.5),
        (134.0, -3.5, 0.00, 10.5),
    ]
    verts, uvs, faces = [], [], []
    for r_idx, (rad, bh, amp, v_uv) in enumerate(rings):
        for s in range(seg_ang):
            ang = (s / seg_ang) * 2.0 * math.pi
            ridge = (
                math.sin(ang * 3.0 + 0.5) * 4.8
                + math.cos(ang * 5.0 - 1.1) * 3.2
                + math.sin(ang * 9.0 + 2.3) * 1.6
                + math.cos(ang * 13.0) * 0.9
            )
            r_jitter = rad + (math.sin(ang * 4.0) * 3.5 if r_idx in (1, 2, 3) else 0.0)
            y = bh + ridge * amp
            x = math.cos(ang) * r_jitter
            z = math.sin(ang) * r_jitter
            verts.append((x, y, z))
            uvs.append((s / seg_ang * 18.0, v_uv))

    for r_idx in range(len(rings) - 1):
        for s in range(seg_ang):
            sn = (s + 1) % seg_ang
            a = r_idx * seg_ang + s + 1
            b = r_idx * seg_ang + sn + 1
            c = (r_idx + 1) * seg_ang + s + 1
            d = (r_idx + 1) * seg_ang + sn + 1
            # Inward/upward facing CCW triangles visible from inside the valley!
            faces.append((a, b, c))
            faces.append((b, d, c))

    norms = compute_smooth_normals(verts, faces)
    write_obj("valley_hill_ring.obj", verts, uvs, norms, faces)


def gen_fallen_log():
    """Moss-covered fallen pine trunk lying horizontally (~4.2m long)."""
    seg_len = 8
    seg_rad = 10
    verts, uvs, faces = [], [], []
    length = 4.2
    for il in range(seg_len + 1):
        t = il / seg_len
        x = (t - 0.5) * length
        rad = (0.36 - t * 0.11) + (0.09 if t < 0.14 else 0.0)
        bend_z = math.sin(t * math.pi) * 0.16
        for ir in range(seg_rad):
            ang = (ir / seg_rad) * 2.0 * math.pi
            bump = 1.0 + 0.08 * math.sin(ang * 3.0 + t * 8.0)
            y = rad * bump * math.sin(ang) + rad * 0.65
            z = bend_z + rad * bump * math.cos(ang)
            verts.append((x, y, z))
            uvs.append((t * 2.5, ir / seg_rad))

    for il in range(seg_len):
        for ir in range(seg_rad):
            irn = (ir + 1) % seg_rad
            a = il * seg_rad + ir + 1
            b = il * seg_rad + irn + 1
            c = (il + 1) * seg_rad + ir + 1
            d = (il + 1) * seg_rad + irn + 1
            faces.append((a, c, b))
            faces.append((b, c, d))

    # End caps
    left_c = len(verts) + 1
    verts.append((-length * 0.5, 0.25, 0.0))
    uvs.append((0.5, 0.5))
    for ir in range(seg_rad):
        irn = (ir + 1) % seg_rad
        faces.append((left_c, 1 + ir, 1 + irn))

    right_c = len(verts) + 1
    verts.append((length * 0.5, 0.18, 0.0))
    uvs.append((0.5, 0.5))
    end_ring = seg_len * seg_rad + 1
    for ir in range(seg_rad):
        irn = (ir + 1) % seg_rad
        faces.append((right_c, end_ring + irn, end_ring + ir))

    norms = compute_smooth_normals(verts, faces)
    write_obj("fallen_log.obj", verts, uvs, norms, faces)


if __name__ == "__main__":
    gen_terrain_grass_tile()
    gen_pine_tree()
    gen_mossy_boulder()
    gen_valley_hill_ring()
    gen_fallen_log()
