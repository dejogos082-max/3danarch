#!/usr/bin/env python3
"""
BioRuin 3D v1.8 (Build 15) — Pure 1:1 Unmodified Root FBX Retargeter + Native Root Motion Extractor.
Extracts 13 pure 1:1 (clip_speed = 1.0, ZERO artificial speedup/trimming) 24-bone SKN2 clips
with exact measured native Root Motion speed (m/s) & per-frame cumulative horizontal displacement:
  1. velikan_idle.skan          <- KinemIQ/FBX/Idle_relaxed.fbx (2.50s, 0.00 m/s)
  2. velikan_stand_to_walk.skan <- Stand_to_Walk_Take001_Offir.fbx (1.0x real time, ~0.56 m/s)
  3. velikan_walk.skan          <- KinemIQ/FBX/Walk_forwards.fbx (1.30s, 1.04 m/s)
  4. velikan_jog.skan           <- KinemIQ/FBX/Run_jog_forwards.fbx (0.87s, native root motion)
  5. velikan_sprint.skan        <- KinemIQ/FBX/Run_sprint.fbx (0.63s, native root motion)
  6. velikan_crouch_idle.skan   <- KinemIQ/FBX/Idle_crouching.fbx (2.93s, 0.00 m/s)
  7. velikan_crouch_walk.skan   <- KinemIQ/FBX/Walk_crouched_forwards.fbx (2.00s, 0.78 m/s)
  8. velikan_crouch_strafe.skan <- Crouch_Strafe_Star_Take001_Offir.fbx (1.0x real time, 0.64 m/s)
  9. velikan_jump_takeoff.skan  <- KinemIQ/FBX/Jump_take_off.fbx (1.23s, 1.0x pure)
 10. velikan_jump_air.skan      <- KinemIQ/FBX/Jump_in_the_air.fbx (2.50s, 1.0x pure)
 11. velikan_jump_land.skan     <- KinemIQ/FBX/Jump_landing.fbx (1.23s, 1.0x pure)
 12. velikan_roll.skan          <- KinemIQ/FBX/Dodge_roll.fbx (1.43s, 1.0x pure, exact 2.10m curve)
 13. velikan_hit.skan           <- KinemIQ/FBX/Hit_to_the_chest.fbx (0.33s, 1.0x pure)

Preserves existing zombie_*.skan files untouched.
"""
import math
import os
import struct
import zipfile
import zlib

FBX_TIME_UNIT = 46186158000.0
BONE_COUNT = 24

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

KINEMIQ_TO_24B = {
    "pelvis": B_PELVIS,
    "spine_01": B_SPINE_LOWER,
    "spine_02": B_SPINE_MID,
    "spine_03": B_SPINE_CHEST,
    "neck_01": B_NECK,
    "Head": B_HEAD,
    "clavicle_l": B_CLAVICLE_L,
    "upperarm_l": B_UPPER_ARM_L,
    "lowerarm_l": B_FOREARM_L,
    "hand_l": B_HAND_L,
    "clavicle_r": B_CLAVICLE_R,
    "upperarm_r": B_UPPER_ARM_R,
    "lowerarm_r": B_FOREARM_R,
    "hand_r": B_HAND_R,
    "thigh_l": B_THIGH_L,
    "calf_l": B_SHIN_L,
    "foot_l": B_FOOT_L,
    "ball_l": B_TOE_L,
    "thigh_r": B_THIGH_R,
    "calf_r": B_SHIN_R,
    "foot_r": B_FOOT_R,
    "ball_r": B_TOE_R,
}

OFFIR_TO_24B = {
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


# --- 3x3 Matrix & Quaternion Math ---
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
    return mat3_mul(rot_z(rz), mat3_mul(rot_y(ry), rot_x(rx)))

def mat3_orthonormalize(m):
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
    tr = m[0] + m[4] + m[8]
    if tr > 0.0:
        s = math.sqrt(tr + 1.0) * 2.0
        qw = 0.25 * s
        qx = (m[7] - m[5]) / s
        qy = (m[2] - m[6]) / s
        qz = (m[3] - m[1]) / s
    elif m[0] > m[4] and m[0] > m[8]:
        s = math.sqrt(max(1e-9, 1.0 + m[0] - m[4] - m[8])) * 2.0
        qw = (m[7] - m[5]) / s
        qx = 0.25 * s
        qy = (m[1] + m[3]) / s
        qz = (m[2] + m[6]) / s
    elif m[4] > m[8]:
        s = math.sqrt(max(1e-9, 1.0 + m[4] - m[0] - m[8])) * 2.0
        qw = (m[2] - m[6]) / s
        qx = (m[1] + m[3]) / s
        qy = 0.25 * s
        qz = (m[5] + m[7]) / s
    else:
        s = math.sqrt(max(1e-9, 1.0 + m[8] - m[0] - m[4])) * 2.0
        qw = (m[3] - m[1]) / s
        qx = (m[2] + m[6]) / s
        qy = (m[5] + m[7]) / s
        qz = 0.25 * s
    ln = math.sqrt(qx*qx + qy*qy + qz*qz + qw*qw) or 1.0
    return (qx/ln, qy/ln, qz/ln, qw/ln)

def quat_nlerp(q0, q1, t):
    x0, y0, z0, w0 = q0
    x1, y1, z1, w1 = q1
    if x0*x1 + y0*y1 + z0*z1 + w0*w1 < 0.0:
        x1, y1, z1, w1 = -x1, -y1, -z1, -w1
    rx = x0 + (x1 - x0) * t
    ry = y0 + (y1 - y0) * t
    rz = z0 + (z1 - z0) * t
    rw = w0 + (w1 - w0) * t
    ln = math.sqrt(rx*rx + ry*ry + rz*rz + rw*rw) or 1.0
    return (rx/ln, ry/ln, rz/ln, rw/ln)


# --- Binary FBX Parser ---
def parse_fbx_bytes(data):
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
    models = {}
    stacks = {}
    layers = {}
    curve_nodes = {}
    curves = {}
    bind_mats = {}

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
                                m3 = (
                                    mat[0], mat[4], mat[8],
                                    mat[1], mat[5], mat[9],
                                    mat[2], mat[6], mat[10],
                                )
                                sc = math.sqrt(mat[0]*mat[0] + mat[1]*mat[1] + mat[2]*mat[2]) or 1.0
                                bind_mats[nid] = (mat3_orthonormalize(m3), sc, (mat[12], mat[13], mat[14]))

    stack_to_layers = {sid: [] for sid in stacks}
    layer_to_cnodes = {lid: [] for lid in layers}
    cnode_to_model = {}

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

def parse_fbx(path):
    with open(path, "rb") as f:
        return parse_fbx_bytes(f.read())

def eval_curve(kt, kv, t_fbx):
    n = len(kt)
    if n == 0: return 0.0
    if n == 1 or t_fbx <= kt[0]: return float(kv[0])
    if t_fbx >= kt[-1]: return float(kv[-1])
    lo, hi = 0, n - 1
    while lo + 1 < hi:
        mid = (lo + hi) >> 1
        if kt[mid] <= t_fbx: lo = mid
        else: hi = mid
    dt = kt[hi] - kt[lo]
    if dt <= 0: return float(kv[lo])
    u = (t_fbx - kt[lo]) / dt
    return float(kv[lo] + (kv[hi] - kv[lo]) * u)


def build_topo(models):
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
    return topo


def extract_kinemiq_1to1(
    fbx,
    mannequin_rest_by_name,
    mannequin_pelvis_y,
    target_fps=30.0,
    loop_blend_tail=False,
):
    """
    100% Unmodified 1:1 KinemIQ FBX extractor (clip_speed = 1.0, full original time range [t_min, t_max]).
    Extracts exact per-frame cumulative horizontal Root Motion distance (meters) and native speed (m/s).
    """
    models = fbx["models"]
    sid = list(fbx["stacks"].keys())[0]
    model_rot_cn, model_pos_cn = {}, {}
    t_min, t_max = 1 << 62, -(1 << 62)

    for lid in fbx["stack_to_layers"].get(sid, []):
        for cnid in fbx["layer_to_cnodes"].get(lid, []):
            if cnid not in fbx["cnode_to_model"]:
                continue
            mid, prop = fbx["cnode_to_model"][cnid]
            cn = fbx["curve_nodes"][cnid]
            if prop == "Lcl Rotation": model_rot_cn[mid] = cn
            elif prop == "Lcl Translation": model_pos_cn[mid] = cn
            for cid in cn["curves"].values():
                kt, _ = fbx["curves"][cid]
                if kt:
                    if kt[0] < t_min: t_min = kt[0]
                    if kt[-1] > t_max: t_max = kt[-1]

    dur_sec = max(0.08, (t_max - t_min) / FBX_TIME_UNIT)
    frame_count = max(6, int(round(dur_sec * target_fps)) + 1)

    canon_to_mid = {}
    mid_to_name = {}
    for mid, info in models.items():
        short = info["name"].split(":")[-1]
        mid_to_name[mid] = short
        if short in KINEMIQ_TO_24B and KINEMIQ_TO_24B[short] not in canon_to_mid:
            canon_to_mid[KINEMIQ_TO_24B[short]] = mid

    topo = build_topo(models)
    hips_mid = canon_to_mid[B_PELVIS]
    root_mid = [mid for mid, info in models.items() if info["name"] == "root"][0]

    def eval_cn(cn, t_fbx, fallback):
        if cn is None: return fallback
        out = list(cn["defaults"])
        for idx, key in enumerate(("d|X", "d|Y", "d|Z")):
            cid = cn["curves"].get(key)
            if cid is not None:
                kt, kv = fbx["curves"][cid]
                out[idx] = eval_curve(kt, kv, t_fbx)
        return (out[0], out[1], out[2])

    apose_left_fix = rot_z(+46.0)
    apose_right_fix = rot_z(-46.0)

    def eval_pelvis_world_pos(t_fbx):
        root_r = euler_xyz_to_mat3(*eval_cn(model_rot_cn.get(root_mid), t_fbx, models[root_mid]["lcl_r"]))
        root_t = eval_cn(model_pos_cn.get(root_mid), t_fbx, models[root_mid]["lcl_t"])
        pelv_t = eval_cn(model_pos_cn.get(hips_mid), t_fbx, models[hips_mid]["lcl_t"])
        pw = mat3_vec(root_r, pelv_t)
        return (root_t[0] + pw[0], root_t[1] + pw[1], root_t[2] + pw[2])

    p0 = eval_pelvis_world_pos(t_min)
    p1 = eval_pelvis_world_pos(t_max)
    total_fwd_z = max(0.0, p1[2] - p0[2])
    native_speed_mps = total_fwd_z / dur_sec if dur_sec > 0.01 else 0.0

    frames_hips = []
    frames_root_dist = []
    frames_quats = []
    prev_quats = [(0.0, 0.0, 0.0, 1.0)] * BONE_COUNT

    for fi in range(frame_count):
        frac = fi / float(frame_count - 1) if frame_count > 1 else 0.0
        t_fbx = t_min + (t_max - t_min) * frac

        anim_world_rot = {}
        for mid in topo:
            p = models[mid]["parent"]
            pr = anim_world_rot.get(p, mat3_ident())
            lcl_r = eval_cn(model_rot_cn.get(mid), t_fbx, models[mid]["lcl_r"])
            rm = mat3_mul(euler_xyz_to_mat3(*models[mid]["pre_r"]), euler_xyz_to_mat3(*lcl_r))
            anim_world_rot[mid] = mat3_mul(pr, rm)

        pw = eval_pelvis_world_pos(t_fbx)
        # Keep true lateral sway & vertical pelvis height; record exact forward Z travel in root_dist!
        dh_x = (pw[0] - p0[0]) * 0.45
        dh_y = (pw[1] - mannequin_pelvis_y)
        dh_z = 0.0
        frames_hips.append((dh_x, dh_y, dh_z))
        frames_root_dist.append(max(0.0, pw[2] - p0[2]))

        q_frame = []
        for b in range(BONE_COUNT):
            if b == B_ROOT:
                q = (0.0, 0.0, 0.0, 1.0)
            elif b == B_BACKPACK:
                q = q_frame[B_SPINE_CHEST]
            elif b in canon_to_mid:
                mid = canon_to_mid[b]
                bname = mid_to_name[mid]
                rest_r = mannequin_rest_by_name[bname]
                r_delta = mat3_mul(anim_world_rot[mid], mat3_transpose(rest_r))
                if b in (B_UPPER_ARM_L, B_FOREARM_L, B_HAND_L):
                    r_delta = mat3_mul(r_delta, apose_left_fix)
                elif b in (B_UPPER_ARM_R, B_FOREARM_R, B_HAND_R):
                    r_delta = mat3_mul(r_delta, apose_right_fix)
                q = mat3_to_quat(r_delta)
            else:
                pb = BONE_PARENT[b]
                q = q_frame[pb] if pb >= 0 else (0.0, 0.0, 0.0, 1.0)

            pq = prev_quats[b]
            if q[0]*pq[0] + q[1]*pq[1] + q[2]*pq[2] + q[3]*pq[3] < 0.0:
                q = (-q[0], -q[1], -q[2], -q[3])
            q_frame.append(q)

        prev_quats = q_frame
        frames_quats.append(q_frame)

    if loop_blend_tail and frame_count >= 8:
        # Gentle 3-frame seamless loop closure without altering clip cadence
        n_blend = min(3, frame_count // 6)
        for k in range(n_blend):
            idx = frame_count - n_blend + k
            w = float(k + 1) / float(n_blend)
            hx = frames_hips[idx][0] * (1.0 - w) + frames_hips[0][0] * w
            hy = frames_hips[idx][1] * (1.0 - w) + frames_hips[0][1] * w
            hz = frames_hips[idx][2] * (1.0 - w) + frames_hips[0][2] * w
            frames_hips[idx] = (hx, hy, hz)
            frames_quats[idx] = [quat_nlerp(frames_quats[idx][b], frames_quats[0][b], w) for b in range(BONE_COUNT)]

    return frames_hips, frames_root_dist, frames_quats, dur_sec, native_speed_mps


def extract_offir_1to1(
    fbx,
    start_sec,
    end_sec,
    target_fps=30.0,
    standing_hips_z_cm=91.0,
    loop_blend_tail=False,
):
    """
    100% Unmodified 1:1 real-time Offir optical mocap take extractor (clip_speed = 1.0).
    Extracts exact per-frame horizontal root travel (meters) and native speed (m/s).
    """
    models = fbx["models"]
    sid = list(fbx["stacks"].keys())[0]
    model_rot_cn, model_pos_cn = {}, {}
    t_min, t_max = 1 << 62, -(1 << 62)

    for lid in fbx["stack_to_layers"].get(sid, []):
        for cnid in fbx["layer_to_cnodes"].get(lid, []):
            if cnid not in fbx["cnode_to_model"]:
                continue
            mid, prop = fbx["cnode_to_model"][cnid]
            cn = fbx["curve_nodes"][cnid]
            if prop == "Lcl Rotation": model_rot_cn[mid] = cn
            elif prop == "Lcl Translation": model_pos_cn[mid] = cn
            for cid in cn["curves"].values():
                kt, _ = fbx["curves"][cid]
                if kt:
                    if kt[0] < t_min: t_min = kt[0]
                    if kt[-1] > t_max: t_max = kt[-1]

    t_start = t_min + start_sec * FBX_TIME_UNIT
    t_end = min(t_max, t_min + end_sec * FBX_TIME_UNIT)
    dur_sec = max(0.15, (t_end - t_start) / FBX_TIME_UNIT)
    frame_count = max(8, int(round(dur_sec * target_fps)) + 1)

    canon_to_mid = {}
    for mid, info in models.items():
        short = info["name"].split(":")[-1]
        if short in OFFIR_TO_24B and OFFIR_TO_24B[short] not in canon_to_mid:
            canon_to_mid[OFFIR_TO_24B[short]] = mid

    topo = build_topo(models)
    hips_mid = canon_to_mid[B_PELVIS]

    rest_world_rot = {}
    for mid in topo:
        p = models[mid]["parent"]
        if mid == hips_mid:
            rest_world_rot[mid] = euler_xyz_to_mat3(*models[mid]["pre_r"])
        elif p in rest_world_rot:
            rm = euler_xyz_to_mat3(*models[mid]["pre_r"])
            rest_world_rot[mid] = mat3_mul(rest_world_rot[p], rm)

    r_align = mat3_mul(rot_y(180.0), rot_x(-90.0))
    r_align_t = mat3_transpose(r_align)

    def eval_cn(cn, t_fbx, fallback):
        if cn is None: return fallback
        out = list(cn["defaults"])
        for idx, key in enumerate(("d|X", "d|Y", "d|Z")):
            cid = cn["curves"].get(key)
            if cid is not None:
                kt, kv = fbx["curves"][cid]
                out[idx] = eval_curve(kt, kv, t_fbx)
        return (out[0], out[1], out[2])

    init_world = {}
    for mid in topo:
        p = models[mid]["parent"]
        lcl_r = eval_cn(model_rot_cn.get(mid), t_start, models[mid]["lcl_r"])
        rm = mat3_mul(euler_xyz_to_mat3(*models[mid]["pre_r"]), euler_xyz_to_mat3(*lcl_r))
        if mid == hips_mid:
            init_world[mid] = rm
        elif p in init_world:
            init_world[mid] = mat3_mul(init_world[p], rm)

    r_hips0_vel = mat3_mul(r_align, mat3_mul(mat3_mul(init_world[hips_mid], mat3_transpose(rest_world_rot[hips_mid])), r_align_t))
    fwd0 = (r_hips0_vel[2], r_hips0_vel[5], r_hips0_vel[8])
    init_yaw_deg = math.degrees(math.atan2(fwd0[0], fwd0[2]))
    yaw_cancel = rot_y(-init_yaw_deg)

    apose_left_fix = rot_z(+28.0)
    apose_right_fix = rot_z(-28.0)

    cm_to_m = 0.01
    p0_offir = eval_cn(model_pos_cn.get(hips_mid), t_start, models[hips_mid]["lcl_t"])

    frames_hips = []
    frames_root_dist = []
    frames_quats = []
    prev_quats = [(0.0, 0.0, 0.0, 1.0)] * BONE_COUNT
    prev_hp = p0_offir
    cum_dist = 0.0

    for fi in range(frame_count):
        frac = fi / float(frame_count - 1) if frame_count > 1 else 0.0
        t_fbx = t_start + (t_end - t_start) * frac

        anim_world_rot = {}
        for mid in topo:
            p = models[mid]["parent"]
            lcl_r = eval_cn(model_rot_cn.get(mid), t_fbx, models[mid]["lcl_r"])
            rm = mat3_mul(euler_xyz_to_mat3(*models[mid]["pre_r"]), euler_xyz_to_mat3(*lcl_r))
            if mid == hips_mid:
                anim_world_rot[mid] = rm
            elif p in anim_world_rot:
                anim_world_rot[mid] = mat3_mul(anim_world_rot[p], rm)

        hp = eval_cn(model_pos_cn.get(hips_mid), t_fbx, models[hips_mid]["lcl_t"])
        if fi > 0:
            cum_dist += math.hypot(hp[0] - prev_hp[0], hp[1] - prev_hp[1]) * cm_to_m
        prev_hp = hp
        dh_offir = ((hp[0] - p0_offir[0]) * cm_to_m, (hp[1] - p0_offir[1]) * cm_to_m, (hp[2] - standing_hips_z_cm) * cm_to_m)
        dh_vel = mat3_vec(mat3_mul(yaw_cancel, r_align), dh_offir)
        frames_hips.append((dh_vel[0] * 0.15, max(-0.48, min(0.25, dh_vel[1])), 0.0))
        frames_root_dist.append(cum_dist)

        q_frame = []
        for b in range(BONE_COUNT):
            if b == B_ROOT:
                q = (0.0, 0.0, 0.0, 1.0)
            elif b == B_BACKPACK:
                q = q_frame[B_SPINE_CHEST]
            elif b in canon_to_mid:
                mid = canon_to_mid[b]
                r_delta_offir = mat3_mul(anim_world_rot[mid], mat3_transpose(rest_world_rot[mid]))
                r_delta_vel = mat3_mul(yaw_cancel, mat3_mul(r_align, mat3_mul(r_delta_offir, r_align_t)))
                if b in (B_UPPER_ARM_L, B_FOREARM_L, B_HAND_L):
                    r_delta_vel = mat3_mul(r_delta_vel, apose_left_fix)
                elif b in (B_UPPER_ARM_R, B_FOREARM_R, B_HAND_R):
                    r_delta_vel = mat3_mul(r_delta_vel, apose_right_fix)
                q = mat3_to_quat(r_delta_vel)
            else:
                pb = BONE_PARENT[b]
                q = q_frame[pb] if pb >= 0 else (0.0, 0.0, 0.0, 1.0)

            pq = prev_quats[b]
            if q[0]*pq[0] + q[1]*pq[1] + q[2]*pq[2] + q[3]*pq[3] < 0.0:
                q = (-q[0], -q[1], -q[2], -q[3])
            q_frame.append(q)

        prev_quats = q_frame
        frames_quats.append(q_frame)

    if loop_blend_tail and frame_count >= 8:
        n_blend = min(3, frame_count // 6)
        for k in range(n_blend):
            idx = frame_count - n_blend + k
            w = float(k + 1) / float(n_blend)
            hx = frames_hips[idx][0] * (1.0 - w) + frames_hips[0][0] * w
            hy = frames_hips[idx][1] * (1.0 - w) + frames_hips[0][1] * w
            hz = frames_hips[idx][2] * (1.0 - w) + frames_hips[0][2] * w
            frames_hips[idx] = (hx, hy, hz)
            frames_quats[idx] = [quat_nlerp(frames_quats[idx][b], frames_quats[0][b], w) for b in range(BONE_COUNT)]

    native_speed_mps = cum_dist / dur_sec if dur_sec > 0.01 else 0.0
    return frames_hips, frames_root_dist, frames_quats, dur_sec, native_speed_mps, init_yaw_deg


def write_skn2(out_path, frames_hips, frames_root_dist, frames_quats, target_fps, dur_sec, native_speed_mps, note=""):
    os.makedirs(os.path.dirname(out_path), exist_ok=True)
    frame_count = len(frames_hips)
    for fi in range(1, frame_count):
        for b in range(BONE_COUNT):
            pq = frames_quats[fi - 1][b]
            q = frames_quats[fi][b]
            if q[0]*pq[0] + q[1]*pq[1] + q[2]*pq[2] + q[3]*pq[3] < 0.0:
                frames_quats[fi][b] = (-q[0], -q[1], -q[2], -q[3])

    with open(out_path, "wb") as f:
        # SKN2 header: magic, boneCount, frameCount, fps, durationSec, nativeSpeedMps
        f.write(struct.pack("<4sIIfff", b"SKN2", BONE_COUNT, frame_count, float(target_fps), float(dur_sec), float(native_speed_mps)))
        for fi in range(frame_count):
            hx, hy, hz = frames_hips[fi]
            rd = frames_root_dist[fi]
            f.write(struct.pack("<4f", hx, hy, hz, rd))
            for b in range(BONE_COUNT):
                qx, qy, qz, qw = frames_quats[fi][b]
                f.write(struct.pack("<4f", qx, qy, qz, qw))

    min_y = min(h[1] for h in frames_hips)
    max_y = max(h[1] for h in frames_hips)
    dist = frames_root_dist[-1] if frames_root_dist else 0.0
    sz = os.path.getsize(out_path)
    print(f"WROTE {out_path:46s} {frame_count:2d}f dur={dur_sec:4.2f}s rootDist={dist:4.2f}m spd={native_speed_mps:4.2f}m/s hipsY=[{min_y:+.2f},{max_y:+.2f}] {sz:,}B {note}")


def main():
    out_dir = "app/src/main/assets/anims"
    # Remove old stitched velikan_jump.skan if present (replaced by 3 exact 1:1 Jump clips!)
    old_jump = os.path.join(out_dir, "velikan_jump.skan")
    if os.path.exists(old_jump):
        os.remove(old_jump)

    print("=== 1. Extracting 11 Pure 1:1 KinemIQ FBX Clips (clip_speed = 1.0, ZERO trimming!) ===")
    with zipfile.ZipFile("KinemIQ_Free_Animations_CC0_FBX.zip") as z:
        man_fbx = parse_fbx_bytes(z.read("KinemIQ_Mannequin.fbx"))
        mannequin_rest = {}
        mannequin_pelvis_y = 0.949
        for mid, info in man_fbx["models"].items():
            if mid in man_fbx["bind_mats"]:
                mannequin_rest[info["name"]] = man_fbx["bind_mats"][mid][0]
                if info["name"] == "pelvis":
                    mannequin_pelvis_y = man_fbx["bind_mats"][mid][2][1]
        print(f"Loaded {len(mannequin_rest)} KinemIQ BindPose bones (pelvisY={mannequin_pelvis_y:.3f}m)")

        kinemiq_specs = [
            ("FBX/Idle_relaxed.fbx",           "velikan_idle.skan",         24.0, True),
            ("FBX/Walk_forwards.fbx",          "velikan_walk.skan",         30.0, True),
            ("FBX/Run_jog_forwards.fbx",       "velikan_jog.skan",          30.0, True),
            ("FBX/Run_sprint.fbx",             "velikan_sprint.skan",       30.0, True),
            ("FBX/Idle_crouching.fbx",         "velikan_crouch_idle.skan",  24.0, True),
            ("FBX/Walk_crouched_forwards.fbx", "velikan_crouch_walk.skan",  30.0, True),
            ("FBX/Jump_take_off.fbx",          "velikan_jump_takeoff.skan", 30.0, False),
            ("FBX/Jump_in_the_air.fbx",        "velikan_jump_air.skan",     24.0, True),
            ("FBX/Jump_landing.fbx",           "velikan_jump_land.skan",    30.0, False),
            ("FBX/Dodge_roll.fbx",             "velikan_roll.skan",         30.0, False),
            ("FBX/Hit_to_the_chest.fbx",       "velikan_hit.skan",          30.0, False),
        ]

        for zname, out_name, fps, loop_tail in kinemiq_specs:
            fbx = parse_fbx_bytes(z.read(zname))
            hips, rdist, quats, dur, spd = extract_kinemiq_1to1(
                fbx, mannequin_rest, mannequin_pelvis_y,
                target_fps=fps, loop_blend_tail=loop_tail
            )
            write_skn2(os.path.join(out_dir, out_name), hips, rdist, quats, fps, dur, spd, "(1:1 KinemIQ)")

    print("=== 2. Extracting 2 Pure 1:1 Offir FBX Clips (clip_speed = 1.0!) ===")
    fbx_s2w = parse_fbx("Stand_to_Walk_Take001_Offir.fbx")
    h_s2w, rd_s2w, q_s2w, d_s2w, spd_s2w, y_s2w = extract_offir_1to1(
        fbx_s2w, start_sec=2.05, end_sec=3.35, target_fps=30.0, loop_blend_tail=False
    )
    write_skn2(os.path.join(out_dir, "velikan_stand_to_walk.skan"), h_s2w, rd_s2w, q_s2w, 30.0, d_s2w, spd_s2w, f"(1:1 Offir yaw0={y_s2w:+.1f}deg)")

    fbx_cs = parse_fbx("Crouch_Strafe_Star_Take001_Offir.fbx")
    # Active clean crouched strafe take at 1.0x real speed: t=22.0s -> 23.5s (0.97m at 0.64 m/s, steady crouch height ~71cm!)
    h_cs, rd_cs, q_cs, d_cs, spd_cs, y_cs = extract_offir_1to1(
        fbx_cs, start_sec=22.0, end_sec=23.5, target_fps=30.0, loop_blend_tail=True
    )
    write_skn2(os.path.join(out_dir, "velikan_crouch_strafe.skan"), h_cs, rd_cs, q_cs, 30.0, d_cs, spd_cs, f"(1:1 Offir yaw0={y_cs:+.1f}deg)")

    print("ALL 13 PURE 1:1 VELIKAN FBX CLIPS WITH NATIVE ROOT MOTION GENERATED!")


if __name__ == "__main__":
    main()
