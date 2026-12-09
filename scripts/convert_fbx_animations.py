#!/usr/bin/env python3
"""
Offline Binary FBX (v7400/v7700) Motion-Capture Retargeter -> BioRuin 3D 24-Bone .skan Clips.
Extracts real animation keyframes from:
  - animação_Jump.fbx    -> app/src/main/assets/anims/velikan_jump.skan
  - animação_Rolando.fbx -> app/src/main/assets/anims/velikan_roll.skan
  - animação_Zombie.fbx  -> app/src/main/assets/anims/zombie_{idle,walk,run,bite}.skan

Uses exact BindPose-invariant world-space delta retargeting:
  R_delta_world(t, b) = R_align * R_anim_world(t, b) * R_bind_world(b)^T * R_align^T
Guarantees zero coordinate distortion, exact bone length preservation, and hemisphere-continuous
unit quaternions ready for zero-GC 60-120 FPS NLERP/SLERP playback in Kotlin.
"""
import math
import os
import struct
import zlib

FBX_TIME_UNIT = 46186158000.0
BONE_COUNT = 24

# Our 24-bone canonical skeleton indices
B_ROOT        = 0
B_PELVIS      = 1
B_SPINE_LOWER = 2
B_SPINE_MID   = 3
B_SPINE_CHEST = 4
B_NECK        = 5
B_HEAD        = 6
B_CLAVICLE_L  = 7
B_UPPER_ARM_L = 8
B_FOREARM_L   = 9
B_HAND_L      = 10
B_CLAVICLE_R  = 11
B_UPPER_ARM_R = 12
B_FOREARM_R   = 13
B_HAND_R      = 14
B_THIGH_L     = 15
B_SHIN_L      = 16
B_FOOT_L      = 17
B_TOE_L       = 18
B_THIGH_R     = 19
B_SHIN_R      = 20
B_FOOT_R      = 21
B_TOE_R       = 22
B_BACKPACK    = 23

BONE_PARENT = [
    -1, 0, 1, 2, 3, 4, 5,
    4, 7, 8, 9,
    4, 11, 12, 13,
    1, 15, 16, 17,
    1, 19, 20, 21,
    4
]

MIXAMO_TO_24B = {
    "Hips": B_PELVIS,
    "Spine": B_SPINE_LOWER,
    "Spine1": B_SPINE_MID,
    "Spine2": B_SPINE_CHEST,
    "Neck": B_NECK,
    "Head": B_HEAD,
    "LeftShoulder": B_CLAVICLE_L,
    "LeftArm": B_UPPER_ARM_L,
    "LeftForeArm": B_FOREARM_L,
    "LeftHand": B_HAND_L,
    "RightShoulder": B_CLAVICLE_R,
    "RightArm": B_UPPER_ARM_R,
    "RightForeArm": B_FOREARM_R,
    "RightHand": B_HAND_R,
    "LeftUpLeg": B_THIGH_L,
    "LeftLeg": B_SHIN_L,
    "LeftFoot": B_FOOT_L,
    "LeftToeBase": B_TOE_L,
    "RightUpLeg": B_THIGH_R,
    "RightLeg": B_SHIN_R,
    "RightFoot": B_FOOT_R,
    "RightToeBase": B_TOE_R,
}


# --- 3x3 Matrix & Quaternion Math (row-major 3x3 as tuple of 9 floats) ---
def mat3_ident():
    return (1.0, 0.0, 0.0,
            0.0, 1.0, 0.0,
            0.0, 0.0, 1.0)

def mat3_mul(a, b):
    return (
        a[0]*b[0] + a[1]*b[3] + a[2]*b[6],
        a[0]*b[1] + a[1]*b[4] + a[2]*b[7],
        a[0]*b[2] + a[1]*b[5] + a[2]*b[8],
        a[3]*b[0] + a[4]*b[3] + a[5]*b[6],
        a[3]*b[1] + a[4]*b[4] + a[5]*b[7],
        a[3]*b[2] + a[4]*b[5] + a[5]*b[8],
        a[6]*b[0] + a[7]*b[3] + a[8]*b[6],
        a[6]*b[1] + a[7]*b[4] + a[8]*b[7],
        a[6]*b[2] + a[7]*b[5] + a[8]*b[8],
    )

def mat3_transpose(m):
    return (m[0], m[3], m[6], m[1], m[4], m[7], m[2], m[5], m[8])

def mat3_vec(m, v):
    return (
        m[0]*v[0] + m[1]*v[1] + m[2]*v[2],
        m[3]*v[0] + m[4]*v[1] + m[5]*v[2],
        m[6]*v[0] + m[7]*v[1] + m[8]*v[2],
    )

def rot_x(deg):
    r = math.radians(deg); c, s = math.cos(r), math.sin(r)
    return (1.0, 0.0, 0.0,  0.0, c, -s,  0.0, s, c)

def rot_y(deg):
    r = math.radians(deg); c, s = math.cos(r), math.sin(r)
    return (c, 0.0, s,  0.0, 1.0, 0.0,  -s, 0.0, c)

def rot_z(deg):
    r = math.radians(deg); c, s = math.cos(r), math.sin(r)
    return (c, -s, 0.0,  s, c, 0.0,  0.0, 0.0, 1.0)

def euler_xyz_to_mat3(rx, ry, rz):
    # FBX default rotation order eEulerXYZ: R = Rz * Ry * Rx
    return mat3_mul(rot_z(rz), mat3_mul(rot_y(ry), rot_x(rx)))

def mat3_orthonormalize(m):
    # Normalize columns (column 0, 1, 2) via Gram-Schmidt so scale is cleanly removed
    c0 = [m[0], m[3], m[6]]
    c1 = [m[1], m[4], m[7]]
    l0 = math.sqrt(sum(v*v for v in c0)) or 1.0
    c0 = [v/l0 for v in c0]
    d01 = c0[0]*c1[0] + c0[1]*c1[1] + c0[2]*c1[2]
    c1 = [c1[i] - d01*c0[i] for i in range(3)]
    l1 = math.sqrt(sum(v*v for v in c1)) or 1.0
    c1 = [v/l1 for v in c1]
    c2 = [
        c0[1]*c1[2] - c0[2]*c1[1],
        c0[2]*c1[0] - c0[0]*c1[2],
        c0[0]*c1[1] - c0[1]*c1[0],
    ]
    return (c0[0], c1[0], c2[0],
            c0[1], c1[1], c2[1],
            c0[2], c1[2], c2[2])

def mat3_to_quat(m):
    # Returns (qx, qy, qz, qw)
    tr = m[0] + m[4] + m[8]
    if tr > 0.0:
        s = math.sqrt(tr + 1.0) * 2.0
        qw = 0.25 * s
        qx = (m[7] - m[5]) / s
        qy = (m[2] - m[6]) / s
        qz = (m[3] - m[1]) / s
    elif m[0] > m[4] and m[0] > m[8]:
        s = math.sqrt(1.0 + m[0] - m[4] - m[8]) * 2.0
        qw = (m[7] - m[5]) / s
        qx = 0.25 * s
        qy = (m[1] + m[3]) / s
        qz = (m[2] + m[6]) / s
    elif m[4] > m[8]:
        s = math.sqrt(1.0 + m[4] - m[0] - m[8]) * 2.0
        qw = (m[2] - m[6]) / s
        qx = (m[1] + m[3]) / s
        qy = 0.25 * s
        qz = (m[5] + m[7]) / s
    else:
        s = math.sqrt(1.0 + m[8] - m[0] - m[4]) * 2.0
        qw = (m[3] - m[1]) / s
        qx = (m[2] + m[6]) / s
        qy = (m[5] + m[7]) / s
        qz = 0.25 * s
    ln = math.sqrt(qx*qx + qy*qy + qz*qz + qw*qw) or 1.0
    return (qx/ln, qy/ln, qz/ln, qw/ln)


# --- Binary FBX Parser ---
def parse_fbx(path):
    with open(path, "rb") as f:
        data = f.read()
    ver = struct.unpack_from("<I", data, 23)[0]
    is64 = ver >= 7500
    hdr_fmt, hdr_sz = ("<QQQB", 25) if is64 else ("<IIIB", 13)

    def read_prop(p):
        t = chr(data[p]); p += 1
        if t == 'Y': return struct.unpack_from("<h", data, p)[0], p + 2
        if t == 'C': return data[p], p + 1
        if t == 'I': return struct.unpack_from("<i", data, p)[0], p + 4
        if t == 'F': return struct.unpack_from("<f", data, p)[0], p + 4
        if t == 'D': return struct.unpack_from("<d", data, p)[0], p + 8
        if t == 'L': return struct.unpack_from("<q", data, p)[0], p + 8
        if t in ('S', 'R'):
            ln = struct.unpack_from("<I", data, p)[0]; p += 4
            val = data[p:p+ln]
            return (val.decode("latin1", "ignore") if t == 'S' else val), p + ln
        if t in ('f','d','l','i','b'):
            alen, enc, clen = struct.unpack_from("<III", data, p); p += 12
            raw = data[p:p+clen]; p += clen
            if enc == 1: raw = zlib.decompress(raw)
            fmt = {'f':'f','d':'d','l':'q','i':'i','b':'B'}[t]
            sz = {'f':4,'d':8,'l':8,'i':4,'b':1}[t]
            return struct.unpack(f"<{alen}{fmt}", raw[:alen*sz]), p
        raise ValueError(f"Unknown prop type {t}")

    def parse_nodes(p, limit):
        nodes = []
        while p < limit:
            end_off, nprops, plen, nlen = struct.unpack_from(hdr_fmt, data, p)
            if end_off == 0:
                break
            p += hdr_sz
            name = data[p:p+nlen].decode("latin1", "ignore")
            p += nlen
            props_end = p + plen
            props = []
            cp = p
            for _ in range(nprops):
                v, cp = read_prop(cp)
                props.append(v)
            children = parse_nodes(props_end, end_off) if props_end < end_off else []
            nodes.append((name, props, children))
            p = end_off
        return nodes

    top = parse_nodes(27, len(data))
    models = {}       # id -> dict(name, lcl_t, lcl_r, pre_r, post_r, parent)
    stacks = {}       # id -> name
    layers = {}       # id -> name
    curve_nodes = {}  # id -> dict(name, defaults)
    curves = {}       # id -> dict(times, values)
    bind_mats = {}    # model_id -> 3x3 global rot (orthonormalized), scale, pos

    for n, pr, ch in top:
        if n == "Objects":
            for cn, cp, cc in ch:
                if cn == "Model":
                    mid = cp[0]
                    mname = cp[1].split("\x00")[0]
                    info = {
                        "name": mname,
                        "lcl_t": (0.0, 0.0, 0.0),
                        "lcl_r": (0.0, 0.0, 0.0),
                        "pre_r": (0.0, 0.0, 0.0),
                        "post_r": (0.0, 0.0, 0.0),
                        "parent": None,
                    }
                    for pn, pp, pc in cc:
                        if pn == "Properties70":
                            for qn, qp, _ in pc:
                                if qn == "P" and len(qp) >= 7:
                                    k = qp[0]
                                    if k == "Lcl Translation": info["lcl_t"] = (float(qp[4]), float(qp[5]), float(qp[6]))
                                    elif k == "Lcl Rotation": info["lcl_r"] = (float(qp[4]), float(qp[5]), float(qp[6]))
                                    elif k == "PreRotation": info["pre_r"] = (float(qp[4]), float(qp[5]), float(qp[6]))
                                    elif k == "PostRotation": info["post_r"] = (float(qp[4]), float(qp[5]), float(qp[6]))
                    models[mid] = info
                elif cn == "AnimationStack":
                    stacks[cp[0]] = cp[1].split("\x00")[0]
                elif cn == "AnimationLayer":
                    layers[cp[0]] = cp[1].split("\x00")[0]
                elif cn == "AnimationCurveNode":
                    cid = cp[0]
                    cname = cp[1].split("\x00")[0]
                    defs = [0.0, 0.0, 0.0]
                    for pn, pp, pc in cc:
                        if pn == "Properties70":
                            for qn, qp, _ in pc:
                                if qn == "P" and len(qp) >= 5:
                                    if qp[0] == "d|X": defs[0] = float(qp[4])
                                    elif qp[0] == "d|Y": defs[1] = float(qp[4])
                                    elif qp[0] == "d|Z": defs[2] = float(qp[4])
                    curve_nodes[cid] = {"name": cname, "defaults": defs, "curves": {}}
                elif cn == "AnimationCurve":
                    cid = cp[0]
                    kt, kv = (), ()
                    for qn, qp, _ in cc:
                        if qn == "KeyTime" and qp: kt = qp[0]
                        elif qn == "KeyValueFloat" and qp: kv = qp[0]
                    curves[cid] = (kt, kv)
                elif cn == "Pose" and len(cp) >= 3 and cp[2] == "BindPose":
                    for qn, qp, qc in cc:
                        if qn == "PoseNode":
                            nid = None; mat = None
                            for rn, rp, _ in qc:
                                if rn == "Node": nid = rp[0]
                                elif rn == "Matrix": mat = rp[0]
                            if nid is not None and mat is not None and len(mat) == 16 and nid not in bind_mats:
                                # FBX PoseNode matrix is row-major translation in [12..14], so columns are mat[0..2], mat[4..6], mat[8..10]
                                # Wait: in FBX column-vector convention, X-axis is mat[0..2], Y-axis is mat[4..6], Z-axis is mat[8..10]!
                                # Row-major 3x3 with columns c0=mat[0..2], c1=mat[4..6], c2=mat[8..10]:
                                m3 = (
                                    mat[0], mat[4], mat[8],
                                    mat[1], mat[5], mat[9],
                                    mat[2], mat[6], mat[10],
                                )
                                sc = math.sqrt(mat[0]*mat[0] + mat[1]*mat[1] + mat[2]*mat[2]) or 1.0
                                bind_mats[nid] = (mat3_orthonormalize(m3), sc, (mat[12], mat[13], mat[14]))

    # Resolve Connections
    stack_to_layers = {sid: [] for sid in stacks}
    layer_to_cnodes = {lid: [] for lid in layers}
    cnode_to_model = {}  # cnode_id -> (model_id, prop_name)

    for n, pr, ch in top:
        if n == "Connections":
            for cn, cp, _ in ch:
                if cn != "C" or len(cp) < 3:
                    continue
                ctype, child_id, parent_id = cp[0], cp[1], cp[2]
                if ctype == "OO":
                    if child_id in models and parent_id in models:
                        models[child_id]["parent"] = parent_id
                    elif child_id in layers and parent_id in stacks:
                        stack_to_layers[parent_id].append(child_id)
                    elif child_id in curve_nodes and parent_id in layers:
                        layer_to_cnodes[parent_id].append(child_id)
                elif ctype == "OP" and len(cp) >= 4:
                    prop = cp[3]
                    if child_id in curves and parent_id in curve_nodes:
                        curve_nodes[parent_id]["curves"][prop] = child_id
                    elif child_id in curve_nodes and parent_id in models:
                        cnode_to_model[child_id] = (parent_id, prop)

    return {
        "models": models,
        "stacks": stacks,
        "stack_to_layers": stack_to_layers,
        "layer_to_cnodes": layer_to_cnodes,
        "curve_nodes": curve_nodes,
        "curves": curves,
        "cnode_to_model": cnode_to_model,
        "bind_mats": bind_mats,
    }


def eval_curve(kt, kv, t_fbx):
    n = len(kt)
    if n == 0:
        return 0.0
    if n == 1 or t_fbx <= kt[0]:
        return float(kv[0])
    if t_fbx >= kt[-1]:
        return float(kv[-1])
    # Binary search
    lo, hi = 0, n - 1
    while lo + 1 < hi:
        mid = (lo + hi) >> 1
        if kt[mid] <= t_fbx:
            lo = mid
        else:
            hi = mid
    dt = kt[hi] - kt[lo]
    if dt <= 0:
        return float(kv[lo])
    u = (t_fbx - kt[lo]) / dt
    return float(kv[lo] + (kv[hi] - kv[lo]) * u)


def extract_clip(
    fbx,
    stack_substring,
    out_path,
    align_rot,
    target_fps=30.0,
    is_velikan_apose=False,
    strip_root_xz=True,
    y_scale_override=None,
    clip_speed=1.0,
    trim_start_frac=0.0,
    trim_end_frac=1.0,
    root_yaw_fix_deg=0.0,
    bind_yaw_fix_deg=0.0,
):
    models = fbx["models"]
    bind_mats = fbx["bind_mats"]

    # Pick matching AnimationStack (prefer stack with curves!)
    chosen_sid = None
    best_curves = -1
    for sid, sname in fbx["stacks"].items():
        if stack_substring and stack_substring.lower() not in sname.lower():
            continue
        cnt = 0
        for lid in fbx["stack_to_layers"].get(sid, []):
            cnt += len(fbx["layer_to_cnodes"].get(lid, []))
        if cnt > best_curves:
            best_curves = cnt
            chosen_sid = sid
    if chosen_sid is None:
        raise RuntimeError(f"Stack '{stack_substring}' not found in {fbx['stacks']}")

    # Gather per-model rotation & translation curve nodes for this stack
    model_rot_cn = {}
    model_pos_cn = {}
    t_min = 1 << 62
    t_max = -(1 << 62)

    for lid in fbx["stack_to_layers"].get(chosen_sid, []):
        for cnid in fbx["layer_to_cnodes"].get(lid, []):
            if cnid not in fbx["cnode_to_model"]:
                continue
            mid, prop = fbx["cnode_to_model"][cnid]
            cn = fbx["curve_nodes"][cnid]
            if prop == "Lcl Rotation":
                model_rot_cn[mid] = cn
            elif prop == "Lcl Translation":
                model_pos_cn[mid] = cn
            for cid in cn["curves"].values():
                kt, _ = fbx["curves"][cid]
                if kt:
                    if kt[0] < t_min: t_min = kt[0]
                    if kt[-1] > t_max: t_max = kt[-1]

    raw_dur = (t_max - t_min) / FBX_TIME_UNIT
    t_start = t_min + int((t_max - t_min) * trim_start_frac)
    t_end = t_min + int((t_max - t_min) * trim_end_frac)
    dur_sec = max(0.1, ((t_end - t_start) / FBX_TIME_UNIT) / clip_speed)
    frame_count = max(8, int(round(dur_sec * target_fps)) + 1)

    # Map canonical 24 bones -> FBX model IDs
    canon_to_mid = {}
    for mid, info in models.items():
        short = info["name"].split(":")[-1]
        if short in MIXAMO_TO_24B and MIXAMO_TO_24B[short] not in canon_to_mid:
            canon_to_mid[MIXAMO_TO_24B[short]] = mid

    # Compute topological evaluation order of all models
    visited = set()
    topo = []
    def dfs(mid):
        if mid in visited or mid not in models:
            return
        p = models[mid]["parent"]
        if p is not None:
            dfs(p)
        visited.add(mid)
        topo.append(mid)
    for mid in models:
        dfs(mid)

    hips_mid = canon_to_mid[B_PELVIS]
    bind_fix_mat = rot_y(bind_yaw_fix_deg)

    # Compute rest-pose global rotation for every model
    rest_world_rot = {}
    for mid in topo:
        if mid in bind_mats:
            rest_world_rot[mid] = mat3_mul(bind_fix_mat, bind_mats[mid][0])
        else:
            p = models[mid]["parent"]
            pr = rest_world_rot.get(p, mat3_ident())
            rm = mat3_mul(euler_xyz_to_mat3(*models[mid]["pre_r"]),
                          euler_xyz_to_mat3(*models[mid]["lcl_r"]))
            rest_world_rot[mid] = mat3_mul(pr, rm)

    # Determine scale factor to meters from Hips height
    hips_lcl_y = abs(models[hips_mid]["lcl_t"][1])
    if y_scale_override is not None:
        hips_pos_scale = y_scale_override
    elif hips_lcl_y > 0.01:
        hips_pos_scale = 0.972 / hips_lcl_y
    elif hips_mid in bind_mats:
        by = abs(bind_mats[hips_mid][2][1])
        hips_pos_scale = (0.972 / by) if by > 0.01 else 0.01
    else:
        hips_pos_scale = 0.01

    align_t = mat3_transpose(align_rot)
    yaw_fix_mat = rot_y(root_yaw_fix_deg)
    apose_left_fix = rot_z(+46.0)
    apose_right_fix = rot_z(-46.0)

    def eval_cn(cn, t_fbx, fallback):
        if cn is None:
            return fallback
        out = list(cn["defaults"])
        for idx, key in enumerate(("d|X", "d|Y", "d|Z")):
            cid = cn["curves"].get(key)
            if cid is not None:
                kt, kv = fbx["curves"][cid]
                out[idx] = eval_curve(kt, kv, t_fbx)
        return (out[0], out[1], out[2])

    t0_hips = eval_cn(model_pos_cn.get(hips_mid), t_start, models[hips_mid]["lcl_t"])

    frames_hips = []
    frames_quats = []
    prev_quats = [(0.0, 0.0, 0.0, 1.0)] * BONE_COUNT

    for fi in range(frame_count):
        frac = fi / float(frame_count - 1) if frame_count > 1 else 0.0
        t_fbx = t_start + (t_end - t_start) * frac

        # Evaluate world rotation for every model at t_fbx
        anim_world_rot = {}
        for mid in topo:
            p = models[mid]["parent"]
            pr = anim_world_rot.get(p, mat3_ident())
            lcl_r = eval_cn(model_rot_cn.get(mid), t_fbx, models[mid]["lcl_r"])
            rm = mat3_mul(euler_xyz_to_mat3(*models[mid]["pre_r"]), euler_xyz_to_mat3(*lcl_r))
            anim_world_rot[mid] = mat3_mul(pr, rm)

        # Hips translation delta in character space (meters)
        hp = eval_cn(model_pos_cn.get(hips_mid), t_fbx, models[hips_mid]["lcl_t"])
        dh_lcl = (
            (hp[0] - t0_hips[0]) * hips_pos_scale,
            (hp[1] - t0_hips[1]) * hips_pos_scale,
            (hp[2] - t0_hips[2]) * hips_pos_scale,
        )
        dh_w = mat3_vec(mat3_mul(yaw_fix_mat, align_rot), dh_lcl)
        if strip_root_xz:
            dh_char = (dh_w[0] * 0.35, dh_w[1], 0.0)
        else:
            dh_char = dh_w
        frames_hips.append(dh_char)

        # Retarget all 24 canonical bones
        q_frame = []
        for b in range(BONE_COUNT):
            if b == B_ROOT:
                q = (0.0, 0.0, 0.0, 1.0)
            elif b == B_BACKPACK:
                q = q_frame[B_SPINE_CHEST]
            elif b in canon_to_mid:
                mid = canon_to_mid[b]
                r_delta_fbx = mat3_mul(anim_world_rot[mid], mat3_transpose(rest_world_rot[mid]))
                r_delta_char = mat3_mul(yaw_fix_mat, mat3_mul(align_rot, mat3_mul(r_delta_fbx, align_t)))
                if is_velikan_apose:
                    if b in (B_UPPER_ARM_L, B_FOREARM_L, B_HAND_L):
                        r_delta_char = mat3_mul(r_delta_char, apose_left_fix)
                    elif b in (B_UPPER_ARM_R, B_FOREARM_R, B_HAND_R):
                        r_delta_char = mat3_mul(r_delta_char, apose_right_fix)
                q = mat3_to_quat(r_delta_char)
            else:
                pb = BONE_PARENT[b]
                q = q_frame[pb] if pb >= 0 else (0.0, 0.0, 0.0, 1.0)

            pq = prev_quats[b]
            if q[0]*pq[0] + q[1]*pq[1] + q[2]*pq[2] + q[3]*pq[3] < 0.0:
                q = (-q[0], -q[1], -q[2], -q[3])
            q_frame.append(q)

        prev_quats = q_frame
        frames_quats.append(q_frame)

    os.makedirs(os.path.dirname(out_path), exist_ok=True)
    with open(out_path, "wb") as f:
        f.write(struct.pack("<4sIIff", b"SKAN", BONE_COUNT, frame_count, float(target_fps), float(dur_sec)))
        for fi in range(frame_count):
            hx, hy, hz = frames_hips[fi]
            f.write(struct.pack("<3f", hx, hy, hz))
            for b in range(BONE_COUNT):
                qx, qy, qz, qw = frames_quats[fi][b]
                f.write(struct.pack("<4f", qx, qy, qz, qw))

    min_y = min(h[1] for h in frames_hips)
    max_y = max(h[1] for h in frames_hips)
    sz = os.path.getsize(out_path)
    print(f"WROTE {out_path}: {frame_count} frames, dur={dur_sec:.2f}s (raw {raw_dur:.2f}s), hipsY=[{min_y:+.2f}m, {max_y:+.2f}m], {sz:,} bytes")


def main():
    print("Parsing animação_Jump.fbx ...")
    fbx_jump = parse_fbx("animação_Jump.fbx")
    extract_clip(
        fbx_jump, "mixamo", "app/src/main/assets/anims/velikan_jump.skan",
        align_rot=mat3_ident(), target_fps=30.0, is_velikan_apose=True,
        strip_root_xz=True, clip_speed=1.75, trim_start_frac=0.14, trim_end_frac=0.86,
        root_yaw_fix_deg=0.0
    )

    print("Parsing animação_Rolando.fbx ...")
    fbx_roll = parse_fbx("animação_Rolando.fbx")
    # Mixamo Roll clip starts rotated 180 deg around Y (facing -Z) -> pre-multiply RotY(180) so roll tumbles FORWARD (+Z)!
    extract_clip(
        fbx_roll, "mixamo", "app/src/main/assets/anims/velikan_roll.skan",
        align_rot=mat3_ident(), target_fps=30.0, is_velikan_apose=True,
        strip_root_xz=True, clip_speed=2.10, trim_start_frac=0.08, trim_end_frac=0.86,
        root_yaw_fix_deg=180.0
    )

    print("Parsing animação_Zombie.fbx ...")
    fbx_zombie = parse_fbx("animação_Zombie.fbx")
    # Zombie BindPose has Hips rotated +90 deg around Y while anim curves face +Z -> remove +90Y from BindPose!
    z_align = mat3_ident()
    extract_clip(fbx_zombie, "ZombieIdle", "app/src/main/assets/anims/zombie_idle.skan",
                 align_rot=z_align, target_fps=24.0, is_velikan_apose=False, strip_root_xz=True, clip_speed=1.0, bind_yaw_fix_deg=-90.0)
    extract_clip(fbx_zombie, "ZombieWalk", "app/src/main/assets/anims/zombie_walk.skan",
                 align_rot=z_align, target_fps=30.0, is_velikan_apose=False, strip_root_xz=True, clip_speed=1.0, bind_yaw_fix_deg=-90.0)
    extract_clip(fbx_zombie, "ZombieRun", "app/src/main/assets/anims/zombie_run.skan",
                 align_rot=z_align, target_fps=30.0, is_velikan_apose=False, strip_root_xz=True, clip_speed=1.15, bind_yaw_fix_deg=-90.0)
    extract_clip(fbx_zombie, "ZombieBite", "app/src/main/assets/anims/zombie_bite.skan",
                 align_rot=z_align, target_fps=30.0, is_velikan_apose=False, strip_root_xz=True, clip_speed=1.20, bind_yaw_fix_deg=-90.0)
    print("ALL 6 FBX MOCAP CLIPS EXTRACTED SUCCESSFULLY!")


if __name__ == "__main__":
    main()
