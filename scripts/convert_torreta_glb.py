#!/usr/bin/env python3
"""
Converts root torreta.glb (12,891 tris, Albedo PNG + Normal PNG) into:
  - app/src/main/assets/models/plasma_turret.obj (centered, grounded Y=0, barrel pointing +Z!)
  - app/src/main/assets/torreta/albedo.png       (100% original lossless PNG)
  - app/src/main/assets/torreta/normal.png       (100% original lossless PNG)
"""
import json
import math
import os
import struct


def mmul(a, b):
    out = [0.0] * 16
    for c in range(4):
        for r in range(4):
            out[c * 4 + r] = sum(a[k * 4 + r] * b[c * 4 + k] for k in range(4))
    return out


def read_accessor(gltf, bin_data, acc_idx):
    acc = gltf["accessors"][acc_idx]
    bv = gltf["bufferViews"][acc["bufferView"]]
    off = bv.get("byteOffset", 0) + acc.get("byteOffset", 0)
    count = acc["count"]
    ctype = acc["componentType"]
    atype = acc["type"]
    fmt_c = {5120: "b", 5121: "B", 5122: "h", 5123: "H", 5125: "I", 5126: "f"}[ctype]
    sz_c = {5120: 1, 5121: 1, 5122: 2, 5123: 2, 5125: 4, 5126: 4}[ctype]
    n_comp = {"SCALAR": 1, "VEC2": 2, "VEC3": 3, "VEC4": 4}[atype]
    stride = bv.get("byteStride", sz_c * n_comp)
    out = []
    for i in range(count):
        vals = struct.unpack_from(f"<{n_comp}{fmt_c}", bin_data, off + i * stride)
        out.append(vals[0] if n_comp == 1 else vals)
    return out


def main():
    with open("torreta.glb", "rb") as f:
        magic, ver, length = struct.unpack("<4sII", f.read(12))
        clen, ctype = struct.unpack("<I4s", f.read(8))
        gltf = json.loads(f.read(clen).decode("utf-8"))
        blen, btype = struct.unpack("<I4s", f.read(8))
        bin_data = f.read(blen)

    # Extract 100% lossless original PNG textures (img 0 = Albedo, img 1 = Normal)
    os.makedirs("app/src/main/assets/torreta", exist_ok=True)
    for idx, fname in ((0, "albedo.png"), (1, "normal.png")):
        img = gltf["images"][idx]
        bv = gltf["bufferViews"][img["bufferView"]]
        off = bv.get("byteOffset", 0)
        ln = bv["byteLength"]
        out_p = f"app/src/main/assets/torreta/{fname}"
        with open(out_p, "wb") as outf:
            outf.write(bin_data[off:off + ln])
        print(f"Extracted {out_p}: {ln:,} bytes")

    # Apply Sketchfab_model (node 0) * Mesh0 (node 4) hierarchy transform
    m = mmul(gltf["nodes"][0]["matrix"], gltf["nodes"][4]["matrix"])
    prim = gltf["meshes"][0]["primitives"][0]
    raw_pos = read_accessor(gltf, bin_data, prim["attributes"]["POSITION"])
    raw_nrm = read_accessor(gltf, bin_data, prim["attributes"]["NORMAL"])
    raw_uv = read_accessor(gltf, bin_data, prim["attributes"]["TEXCOORD_0"])
    indices = read_accessor(gltf, bin_data, prim["indices"])

    # Transform positions & normals
    t_pos = []
    t_nrm = []
    for (x, y, z), (nx, ny, nz) in zip(raw_pos, raw_nrm):
        px = m[0]*x + m[4]*y + m[8]*z + m[12]
        py = m[1]*x + m[5]*y + m[9]*z + m[13]
        pz = m[2]*x + m[6]*y + m[10]*z + m[14]
        t_pos.append((px, py, pz))

        rnx = m[0]*nx + m[4]*ny + m[8]*nz
        rny = m[1]*nx + m[5]*ny + m[9]*nz
        rnz = m[2]*nx + m[6]*ny + m[10]*nz
        nl = math.sqrt(rnx*rnx + rny*rny + rnz*rnz) or 1.0
        t_nrm.append((rnx/nl, rny/nl, rnz/nl))

    min_x = min(p[0] for p in t_pos); max_x = max(p[0] for p in t_pos)
    min_y = min(p[1] for p in t_pos); max_y = max(p[1] for p in t_pos)
    min_z = min(p[2] for p in t_pos); max_z = max(p[2] for p in t_pos)

    cx = 0.5 * (min_x + max_x)
    cz = 0.5 * (min_z + max_z)
    height = max_y - min_y
    # Scale turret to imposing 1.72m tall military sentry (proportional tripod ~2.4m wide!)
    scale = 1.72 / height

    # Verify winding determinant of transform m (det > 0 keeps CCW)
    det = (m[0]*(m[5]*m[10] - m[9]*m[6])
         - m[4]*(m[1]*m[10] - m[9]*m[2])
         + m[8]*(m[1]*m[6] - m[5]*m[2]))
    flip_winding = det < 0.0

    out_obj = "app/src/main/assets/models/plasma_turret.obj"
    os.makedirs(os.path.dirname(out_obj), exist_ok=True)
    with open(out_obj, "w", encoding="utf-8") as f:
        f.write("# BioRuin 3D Military Sentry Turret converted from torreta.glb\n")
        for (px, py, pz) in t_pos:
            f.write(f"v {(px - cx)*scale:.4f} {(py - min_y)*scale:.4f} {(pz - cz)*scale:.4f}\n")
        for (u, v) in raw_uv:
            # ObjMeshLoader flips V internally (1 - v), glTF UV already has V=0 at top -> write 1-v so loader's 1-(1-v)=v matches PNG top-left!
            f.write(f"vt {u:.5f} {1.0 - v:.5f}\n")
        for (nx, ny, nz) in t_nrm:
            f.write(f"vn {nx:.4f} {ny:.4f} {nz:.4f}\n")
        tri_count = len(indices) // 3
        for t in range(tri_count):
            i0 = indices[t*3] + 1
            i1 = indices[t*3 + 1] + 1
            i2 = indices[t*3 + 2] + 1
            if flip_winding:
                i1, i2 = i2, i1
            f.write(f"f {i0}/{i0}/{i0} {i1}/{i1}/{i1} {i2}/{i2}/{i2}\n")

    print(f"WROTE {out_obj}: {len(t_pos):,} verts, {tri_count:,} tris, scale={scale:.3f}, det={det:.4f}, size={os.path.getsize(out_obj):,} bytes")


if __name__ == "__main__":
    main()
