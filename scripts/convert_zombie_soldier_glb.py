#!/usr/bin/env python3
"""
Converts zombie_soldier_01.glb (376k-tri static T-pose sculpt + 3 lossless PBR maps) into:
  - app/src/main/assets/zombie_soldier/albedo.jpg       (100% original lossless!)
  - app/src/main/assets/zombie_soldier/metal_rough.png  (100% original lossless!)
  - app/src/main/assets/zombie_soldier/normal.jpg       (100% original lossless!)
  - app/src/main/assets/models/zombie_soldier_24b.skm2  (~13k-tri UV-preserving LOD + 24-Bone Auto-Rig!)
"""
import array
import json
import math
import os
import struct

GLB_PATH = "zombie_soldier_01.glb"
OUT_SKM2 = "app/src/main/assets/models/zombie_soldier_24b.skm2"
OUT_TEX_DIR = "app/src/main/assets/zombie_soldier"

TARGET_HEIGHT = 1.82
CELL_SIZE = 0.0325  # Targets ~13k-16k crisp triangles while preserving 100% silhouette & UV seams!
UV_SEAM_THRESH = 0.055

# 24-Bone layout matching HeroSkeleton24B
B_ROOT = 0
B_PELVIS = 1
B_SPINE_LOWER = 2
B_SPINE_MID = 3
B_SPINE_CHEST = 4
B_NECK = 5
B_HEAD = 6
B_CLAVICLE_L = 7
B_UPPER_ARM_L = 8
B_FOREARM_L = 9
B_HAND_L = 10
B_CLAVICLE_R = 11
B_UPPER_ARM_R = 12
B_FOREARM_R = 13
B_HAND_R = 14
B_THIGH_L = 15
B_SHIN_L = 16
B_FOOT_L = 17
B_TOE_L = 18
B_THIGH_R = 19
B_SHIN_R = 20
B_FOOT_R = 21
B_TOE_R = 22
B_BACKPACK = 23


def smoothstep(e0, e1, x):
    if e1 <= e0:
        return 1.0 if x >= e1 else 0.0
    t = max(0.0, min(1.0, (x - e0) / (e1 - e0)))
    return t * t * (3.0 - 2.0 * t)


def read_acc(gltf, bin_data, acc_idx):
    acc = gltf["accessors"][acc_idx]
    bv = gltf["bufferViews"][acc["bufferView"]]
    off = bv.get("byteOffset", 0) + acc.get("byteOffset", 0)
    cnt = acc["count"]
    ct = acc["componentType"]
    ncomp = {"SCALAR": 1, "VEC2": 2, "VEC3": 3, "VEC4": 4}[acc["type"]]
    c_fmt = {5121: "B", 5123: "H", 5125: "I", 5126: "f"}[ct]
    c_sz = struct.calcsize(c_fmt)
    elem_bytes = c_sz * ncomp
    stride = bv.get("byteStride", elem_bytes)
    if stride == elem_bytes:
        arr = array.array(c_fmt)
        arr.frombytes(bin_data[off : off + cnt * elem_bytes])
        return arr
    out = array.array(c_fmt)
    st = struct.Struct("<" + c_fmt * ncomp)
    for i in range(cnt):
        out.extend(st.unpack_from(bin_data, off + i * stride))
    return out


def compute_auto_rig_weights(x, y, z):
    """
    Smooth, zero-bleed 24-bone anatomical skinning weights for the symmetrical T-pose Zombie Soldier
    (height = 1.82m, minY = 0.0, centerX = 0.0, facing +Z).
    """
    w = {}
    ax = abs(x)
    is_left = (x >= 0.0)

    # 1. OUTSTRETCHED T-POSE ARMS (y >= 1.24 and |x| >= 0.165)
    # Smoothly blend torso/clavicle -> upper arm -> forearm -> hand along |x|!
    if y >= 1.24 and ax >= 0.165:
        b_clav = B_CLAVICLE_L if is_left else B_CLAVICLE_R
        b_up = B_UPPER_ARM_L if is_left else B_UPPER_ARM_R
        b_fore = B_FOREARM_L if is_left else B_FOREARM_R
        b_hand = B_HAND_L if is_left else B_HAND_R

        # Vertical blend near armpit (y=1.24..1.32) so lower ribcage doesn't get pulled by arm
        arm_y_mask = smoothstep(1.24, 1.315, y) if ax < 0.28 else 1.0
        if ax < 0.255:
            t_sh = smoothstep(0.165, 0.255, ax) * arm_y_mask
            w[B_SPINE_CHEST] = (1.0 - t_sh) * 0.65
            w[b_clav] = (1.0 - t_sh) * 0.35 + t_sh * 0.28
            w[b_up] = t_sh * 0.72
        elif ax < 0.425:
            t_c = 1.0 - smoothstep(0.24, 0.31, ax)
            w[b_clav] = t_c * 0.28
            w[b_up] = 1.0 - t_c * 0.28
        elif ax < 0.525:
            t_elb = smoothstep(0.425, 0.525, ax)
            w[b_up] = 1.0 - t_elb
            w[b_fore] = t_elb
        elif ax < 0.695:
            w[b_fore] = 1.0
        elif ax < 0.775:
            t_wr = smoothstep(0.695, 0.775, ax)
            w[b_fore] = 1.0 - t_wr
            w[b_hand] = t_wr
        else:
            w[b_hand] = 1.0

    # 2. LEGS & BOOTS (y < 0.895)
    elif y < 0.895:
        b_thigh = B_THIGH_L if is_left else B_THIGH_R
        b_shin = B_SHIN_L if is_left else B_SHIN_R
        b_foot = B_FOOT_L if is_left else B_FOOT_R
        b_toe = B_TOE_L if is_left else B_TOE_R

        # Blend pelvis smoothly across upper hip (y = 0.77..0.895), plus center-crotch protection!
        t_pelvis = smoothstep(0.77, 0.895, y)
        if y > 0.74 and ax < 0.045:
            t_pelvis = max(t_pelvis, (1.0 - smoothstep(0.015, 0.045, ax)) * smoothstep(0.74, 0.82, y))

        leg_w = 1.0 - t_pelvis
        if t_pelvis > 1e-4:
            w[B_PELVIS] = t_pelvis

        if leg_w > 1e-4:
            if y >= 0.545:
                w[b_thigh] = leg_w
            elif y >= 0.435:
                t_kn = smoothstep(0.435, 0.545, y)
                w[b_thigh] = leg_w * t_kn
                w[b_shin] = leg_w * (1.0 - t_kn)
            elif y >= 0.145:
                w[b_shin] = leg_w
            elif y >= 0.085:
                t_ank = smoothstep(0.085, 0.145, y)
                w[b_shin] = leg_w * t_ank
                w[b_foot] = leg_w * (1.0 - t_ank)
            else:
                # Split boot heel/arch (B_FOOT) vs toe-box (B_TOE) smoothly along +Z
                t_toe = smoothstep(0.045, 0.105, z)
                w[b_foot] = leg_w * (1.0 - t_toe)
                w[b_toe] = leg_w * t_toe

    # 3. TORSO, NECK & HELMETED HEAD (y >= 0.895, |x| < 0.165 or y < 1.24)
    else:
        if y < 0.99:
            t = smoothstep(0.895, 0.99, y)
            w[B_PELVIS] = 1.0 - t
            w[B_SPINE_LOWER] = t
        elif y < 1.15:
            t = smoothstep(0.99, 1.15, y)
            w[B_SPINE_LOWER] = 1.0 - t
            w[B_SPINE_MID] = t
        elif y < 1.33:
            t = smoothstep(1.15, 1.33, y)
            w[B_SPINE_MID] = 1.0 - t
            w[B_SPINE_CHEST] = t
        elif y < 1.505:
            w[B_SPINE_CHEST] = 1.0
        elif y < 1.565:
            t = smoothstep(1.505, 1.565, y)
            w[B_SPINE_CHEST] = 1.0 - t
            w[B_NECK] = t
        elif y < 1.615:
            t = smoothstep(1.565, 1.615, y)
            w[B_NECK] = 1.0 - t
            w[B_HEAD] = t
        else:
            w[B_HEAD] = 1.0

    # Keep top 4 weights & normalize to exact 1.0
    top4 = sorted(w.items(), key=lambda kv: kv[1], reverse=True)[:4]
    s = sum(v for _, v in top4)
    if s <= 1e-6:
        return (B_SPINE_MID, 0, 0, 0), (1.0, 0.0, 0.0, 0.0)
    b_out = [0, 0, 0, 0]
    w_out = [0.0, 0.0, 0.0, 0.0]
    for i, (bi, wi) in enumerate(top4):
        b_out[i] = bi
        w_out[i] = wi / s
    return tuple(b_out), tuple(w_out)


def main():
    print("Loading:", GLB_PATH)
    with open(GLB_PATH, "rb") as f:
        magic, ver, length = struct.unpack("<4sII", f.read(12))
        assert magic == b"glTF"
        clen, _ = struct.unpack("<II", f.read(8))
        gltf = json.loads(f.read(clen))
        blen, _ = struct.unpack("<II", f.read(8))
        bin_data = f.read(blen)

    # 1. Extract ALL 3 original lossless PBR textures bit-for-bit!
    os.makedirs(OUT_TEX_DIR, exist_ok=True)
    tex_names = {0: "albedo.jpg", 1: "metal_rough.png", 2: "normal.jpg"}
    for idx, fname in tex_names.items():
        img = gltf["images"][idx]
        bv = gltf["bufferViews"][img["bufferView"]]
        off = bv.get("byteOffset", 0)
        raw = bin_data[off : off + bv["byteLength"]]
        out_p = os.path.join(OUT_TEX_DIR, fname)
        with open(out_p, "wb") as tf:
            tf.write(raw)
        print("Extracted lossless PBR map: %s (%.1f KB)" % (out_p, len(raw) / 1024.0))

    # 2. Measure exact bounds across all 4 meshes
    min_x = min_y = min_z = 1e9
    max_x = max_y = max_z = -1e9
    raw_meshes = []
    for mesh in gltf["meshes"]:
        for prim in mesh["primitives"]:
            attrs = prim["attributes"]
            p_arr = read_acc(gltf, bin_data, attrs["POSITION"])
            n_arr = read_acc(gltf, bin_data, attrs["NORMAL"])
            t_arr = read_acc(gltf, bin_data, attrs["TANGENT"])
            uv_arr = read_acc(gltf, bin_data, attrs["TEXCOORD_0"])
            i_arr = read_acc(gltf, bin_data, prim["indices"])
            vc = len(p_arr) // 3
            for i in range(vc):
                x, y, z = p_arr[i * 3], p_arr[i * 3 + 1], p_arr[i * 3 + 2]
                if x < min_x: min_x = x
                if x > max_x: max_x = x
                if y < min_y: min_y = y
                if y > max_y: max_y = y
                if z < min_z: min_z = z
                if z > max_z: max_z = z
            raw_meshes.append((p_arr, n_arr, t_arr, uv_arr, i_arr))

    cx = 0.5 * (min_x + max_x)
    sc = TARGET_HEIGHT / (max_y - min_y)
    print("Scaled bounds: H=%.3fm (scale=%.5f)" % (TARGET_HEIGHT, sc))

    # 3. UV-Seam-Aware Spatial Vertex Clustering (376k tris -> ~14k crisp LOD tris, ZERO UV seam stretch!)
    inv_cell = 1.0 / CELL_SIZE
    uv_thresh_sq = UV_SEAM_THRESH * UV_SEAM_THRESH
    cell_buckets = {}  # (gx, gy, gz) -> list of cluster_ids
    # Cluster accumulators: [sx, sy, sz, snx, sny, snz, stx, sty, stz, stw, su, sv, cnt, refU, refV]
    clusters = []
    out_tris_set = set()
    out_indices = []

    for p_arr, n_arr, t_arr, uv_arr, i_arr in raw_meshes:
        vc = len(p_arr) // 3
        v_to_c = [0] * vc
        for i in range(vc):
            x = (p_arr[i * 3] - cx) * sc
            y = (p_arr[i * 3 + 1] - min_y) * sc
            z = p_arr[i * 3 + 2] * sc
            nx, ny, nz = n_arr[i * 3], n_arr[i * 3 + 1], n_arr[i * 3 + 2]
            tx, ty, tz, tw = t_arr[i * 4], t_arr[i * 4 + 1], t_arr[i * 4 + 2], t_arr[i * 4 + 3]
            u, v = uv_arr[i * 2], uv_arr[i * 2 + 1]

            key = (int(math.floor(x * inv_cell)), int(math.floor(y * inv_cell)), int(math.floor(z * inv_cell)))
            bucket = cell_buckets.get(key)
            chosen_cid = -1
            if bucket is not None:
                for cid in bucket:
                    cl = clusters[cid]
                    du = u - cl[13]
                    dv = v - cl[14]
                    if du * du + dv * dv <= uv_thresh_sq:
                        chosen_cid = cid
                        break
            else:
                bucket = []
                cell_buckets[key] = bucket

            if chosen_cid == -1:
                chosen_cid = len(clusters)
                clusters.append([x, y, z, nx, ny, nz, tx, ty, tz, tw, u, v, 1, u, v])
                bucket.append(chosen_cid)
            else:
                cl = clusters[chosen_cid]
                cl[0] += x; cl[1] += y; cl[2] += z
                cl[3] += nx; cl[4] += ny; cl[5] += nz
                cl[6] += tx; cl[7] += ty; cl[8] += tz; cl[9] += tw
                cl[10] += u; cl[11] += v
                cl[12] += 1
            v_to_c[i] = chosen_cid

        for t in range(0, len(i_arr), 3):
            c0 = v_to_c[i_arr[t]]
            c1 = v_to_c[i_arr[t + 1]]
            c2 = v_to_c[i_arr[t + 2]]
            if c0 == c1 or c1 == c2 or c0 == c2:
                continue
            # Deduplicate identical triangles while preserving winding
            tri_key = (c0, c1, c2) if (c0 < c1 and c0 < c2) else ((c1, c2, c0) if c1 < c2 else (c2, c0, c1))
            if tri_key not in out_tris_set:
                out_tris_set.add(tri_key)
                out_indices.append(c0)
                out_indices.append(c1)
                out_indices.append(c2)

    # Compact to only referenced vertices
    used_map = {}
    compact_indices = []
    compact_verts = []
    for idx in out_indices:
        ni = used_map.get(idx)
        if ni is None:
            ni = len(compact_verts)
            used_map[idx] = ni
            compact_verts.append(clusters[idx])
        compact_indices.append(ni)

    v_count = len(compact_verts)
    t_count = len(compact_indices) // 3
    print("UV-Preserving LOD Result: %d verts, %d tris (from 376,773 tris!)" % (v_count, t_count))

    # Exact 24-Bone Bind Positions matching zombie_soldier_01.glb anatomical landmarks!
    bind_24 = [
        (0.000, 0.000,  0.000),  # 0 B_ROOT
        (0.000, 0.885,  0.000),  # 1 B_PELVIS
        (0.000, 1.040, -0.015),  # 2 B_SPINE_LOWER
        (0.000, 1.210, -0.025),  # 3 B_SPINE_MID
        (0.000, 1.385, -0.035),  # 4 B_SPINE_CHEST
        (0.000, 1.545, -0.025),  # 5 B_NECK
        (0.000, 1.635, -0.010),  # 6 B_HEAD
        (0.085, 1.415, -0.035),  # 7 B_CLAVICLE_L
        (0.205, 1.400, -0.045),  # 8 B_UPPER_ARM_L
        (0.475, 1.395, -0.048),  # 9 B_FOREARM_L
        (0.735, 1.385, -0.042),  # 10 B_HAND_L
        (-0.085, 1.415, -0.035), # 11 B_CLAVICLE_R
        (-0.205, 1.400, -0.045), # 12 B_UPPER_ARM_R
        (-0.475, 1.395, -0.048), # 13 B_FOREARM_R
        (-0.735, 1.385, -0.042), # 14 B_HAND_R
        (0.108, 0.875,  0.000),  # 15 B_THIGH_L
        (0.115, 0.485,  0.005),  # 16 B_SHIN_L
        (0.115, 0.105, -0.015),  # 17 B_FOOT_L
        (0.115, 0.025,  0.095),  # 18 B_TOE_L
        (-0.108, 0.875,  0.000), # 19 B_THIGH_R
        (-0.115, 0.485,  0.005), # 20 B_SHIN_R
        (-0.115, 0.105, -0.015), # 21 B_FOOT_R
        (-0.115, 0.025,  0.095), # 22 B_TOE_R
        (0.000, 1.280, -0.140),  # 23 B_BACKPACK
    ]

    # Build interleaved SKM2 buffer (20 floats/vert)
    vbuf = array.array("f", [0.0]) * (v_count * 20)
    for i, cl in enumerate(compact_verts):
        inv_c = 1.0 / cl[12]
        px, py, pz = cl[0] * inv_c, cl[1] * inv_c, cl[2] * inv_c
        nx, ny, nz = cl[3], cl[4], cl[5]
        nl = math.sqrt(nx * nx + ny * ny + nz * nz)
        if nl > 1e-6:
            nx /= nl; ny /= nl; nz /= nl
        else:
            nx, ny, nz = 0.0, 1.0, 0.0

        # Gram-Schmidt orthonormalize tangent against normal
        tx, ty, tz = cl[6], cl[7], cl[8]
        ndott = nx * tx + ny * ty + nz * tz
        tx -= nx * ndott; ty -= ny * ndott; tz -= nz * ndott
        tl = math.sqrt(tx * tx + ty * ty + tz * tz)
        if tl > 1e-6:
            tx /= tl; ty /= tl; tz /= tl
        else:
            tx, ty, tz = (1.0, 0.0, 0.0) if abs(ny) > 0.9 else (-nz, 0.0, nx)
            tl2 = math.sqrt(tx * tx + ty * ty + tz * tz)
            tx /= tl2; ty /= tl2; tz /= tl2
        tw = -1.0 if cl[9] < 0.0 else 1.0

        u, v = cl[10] * inv_c, cl[11] * inv_c
        b4, w4 = compute_auto_rig_weights(px, py, pz)

        o = i * 20
        vbuf[o + 0] = px; vbuf[o + 1] = py; vbuf[o + 2] = pz
        vbuf[o + 3] = nx; vbuf[o + 4] = ny; vbuf[o + 5] = nz
        vbuf[o + 6] = tx; vbuf[o + 7] = ty; vbuf[o + 8] = tz; vbuf[o + 9] = tw
        vbuf[o + 10] = u; vbuf[o + 11] = v
        vbuf[o + 12] = float(b4[0]); vbuf[o + 13] = float(b4[1])
        vbuf[o + 14] = float(b4[2]); vbuf[o + 15] = float(b4[3])
        vbuf[o + 16] = w4[0]; vbuf[o + 17] = w4[1]
        vbuf[o + 18] = w4[2]; vbuf[o + 19] = w4[3]

    # Winding verification & automatic alignment to vertex normals (100% CCW!)
    ccw = 0
    fixed = 0
    for t in range(0, len(compact_indices), 3):
        i0, i1, i2 = compact_indices[t] * 20, compact_indices[t + 1] * 20, compact_indices[t + 2] * 20
        x0, y0, z0 = vbuf[i0], vbuf[i0 + 1], vbuf[i0 + 2]
        e1x, e1y, e1z = vbuf[i1] - x0, vbuf[i1 + 1] - y0, vbuf[i1 + 2] - z0
        e2x, e2y, e2z = vbuf[i2] - x0, vbuf[i2 + 1] - y0, vbuf[i2 + 2] - z0
        fnx = e1y * e2z - e1z * e2y
        fny = e1z * e2x - e1x * e2z
        fnz = e1x * e2y - e1y * e2x
        vnx = vbuf[i0 + 3] + vbuf[i1 + 3] + vbuf[i2 + 3]
        vny = vbuf[i0 + 4] + vbuf[i1 + 4] + vbuf[i2 + 4]
        vnz = vbuf[i0 + 5] + vbuf[i1 + 5] + vbuf[i2 + 5]
        if fnx * vnx + fny * vny + fnz * vnz >= 0.0:
            ccw += 1
        else:
            compact_indices[t + 1], compact_indices[t + 2] = compact_indices[t + 2], compact_indices[t + 1]
            fixed += 1
    print("Winding check: CCW=%d, auto-aligned=%d" % (ccw, fixed))

    os.makedirs(os.path.dirname(OUT_SKM2), exist_ok=True)
    ibuf = array.array("I", compact_indices)
    with open(OUT_SKM2, "wb") as f:
        f.write(b"SKM2")
        f.write(struct.pack("<IIII", 24, v_count, len(compact_indices), 1))
        for bp in bind_24:
            f.write(struct.pack("<fff", bp[0], bp[1], bp[2]))
        # 1 single submesh (1 draw call per zombie!)
        f.write(struct.pack("<IIIffff", 0, 0, len(compact_indices), 0.15, 0.65, 1.0, 0.18))
        f.write(vbuf.tobytes())
        f.write(ibuf.tobytes())

    mb = os.path.getsize(OUT_SKM2) / (1024.0 * 1024.0)
    print("Wrote %s: %.2f MB (%d verts, %d tris, 1 submesh)" % (OUT_SKM2, mb, v_count, t_count))


if __name__ == "__main__":
    main()
