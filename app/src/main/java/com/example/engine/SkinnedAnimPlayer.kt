package com.example.engine

import android.content.Context
import android.opengl.Matrix
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.sqrt

/**
 * Godot-Style AnimationPlayer & AnimationTree Binary Mocap Clip (.skan).
 * Stores 24-bone character-space unit quaternions & Hips displacement deltas extracted offline
 * from real Mixamo / Zombie FBX files for zero-GC 60–120 FPS playback and smooth pose crossfading!
 */
class SkinnedAnimClip(
    val boneCount: Int,
    val frameCount: Int,
    val fps: Float,
    val durationSec: Float,
    private val hipsDeltas: FloatArray, // frameCount * 3
    private val boneQuats: FloatArray,  // frameCount * boneCount * 4 (qx, qy, qz, qw)
    val nativeSpeedMps: Float = 0f,
    private val rootDists: FloatArray? = null // frameCount cumulative horizontal travel (meters)
) {
    /**
     * Samples the clip at [timeSec] with frame-to-frame shortest-path NLERP (zero heap allocations!).
     */
    fun sample(
        timeSec: Float,
        loop: Boolean,
        outHipsDelta: FloatArray,
        outQuats: FloatArray
    ) {
        if (frameCount <= 0) return
        val dur = durationSec.coerceAtLeast(0.01f)
        val t = if (loop) {
            var m = timeSec % dur
            if (m < 0f) m += dur
            m
        } else {
            timeSec.coerceIn(0f, dur)
        }

        val fPos = (t / dur) * (frameCount - 1)
        val f0 = floor(fPos).toInt().coerceIn(0, frameCount - 1)
        val f1 = if (f0 + 1 < frameCount) f0 + 1 else if (loop) 0 else frameCount - 1
        val alpha = (fPos - f0).coerceIn(0f, 1f)

        val h0 = f0 * 3
        val h1 = f1 * 3
        outHipsDelta[0] = hipsDeltas[h0] + (hipsDeltas[h1] - hipsDeltas[h0]) * alpha
        outHipsDelta[1] = hipsDeltas[h0 + 1] + (hipsDeltas[h1 + 1] - hipsDeltas[h0 + 1]) * alpha
        outHipsDelta[2] = hipsDeltas[h0 + 2] + (hipsDeltas[h1 + 2] - hipsDeltas[h0 + 2]) * alpha

        val qStride = boneCount * 4
        val b0Base = f0 * qStride
        val b1Base = f1 * qStride
        for (b in 0 until boneCount) {
            val o0 = b0Base + b * 4
            val o1 = b1Base + b * 4
            val dst = b * 4
            val x0 = boneQuats[o0]; val y0 = boneQuats[o0 + 1]; val z0 = boneQuats[o0 + 2]; val w0 = boneQuats[o0 + 3]
            var x1 = boneQuats[o1]; var y1 = boneQuats[o1 + 1]; var z1 = boneQuats[o1 + 2]; var w1 = boneQuats[o1 + 3]
            if (x0 * x1 + y0 * y1 + z0 * z1 + w0 * w1 < 0f) {
                x1 = -x1; y1 = -y1; z1 = -z1; w1 = -w1
            }
            val rx = x0 + (x1 - x0) * alpha
            val ry = y0 + (y1 - y0) * alpha
            val rz = z0 + (z1 - z0) * alpha
            val rw = w0 + (w1 - w0) * alpha
            val inv = 1f / sqrt(rx * rx + ry * ry + rz * rz + rw * rw).coerceAtLeast(1e-6f)
            outQuats[dst] = rx * inv
            outQuats[dst + 1] = ry * inv
            outQuats[dst + 2] = rz * inv
            outQuats[dst + 3] = rw * inv
        }
    }

    /**
     * Returns cumulative horizontal Root Motion distance (meters) at [timeSec] for non-looping
     * root-motion actions (e.g. Dodge_roll, Stand_to_Walk).
     */
    fun sampleRootDist(timeSec: Float): Float {
        val rd = rootDists ?: return 0f
        if (frameCount <= 1) return 0f
        val dur = durationSec.coerceAtLeast(0.01f)
        val t = timeSec.coerceIn(0f, dur)
        val fPos = (t / dur) * (frameCount - 1)
        val f0 = floor(fPos).toInt().coerceIn(0, frameCount - 1)
        val f1 = (f0 + 1).coerceAtMost(frameCount - 1)
        val alpha = (fPos - f0).coerceIn(0f, 1f)
        return rd[f0] + (rd[f1] - rd[f0]) * alpha
    }

    /**
     * Exact instantaneous horizontal Root Motion speed (m/s) between [prevTimeSec] and [nextTimeSec].
     */
    fun sampleRootDelta(prevTimeSec: Float, nextTimeSec: Float): Float {
        if (rootDists == null) return 0f
        return (sampleRootDist(nextTimeSec) - sampleRootDist(prevTimeSec)).coerceAtLeast(0f)
    }

    companion object {
        fun loadFromAssets(context: Context, assetPath: String): SkinnedAnimClip? {
            return try {
                val bytes = context.assets.open(assetPath).use { it.readBytes() }
                if (bytes.size < 20) return null
                val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
                val m0 = bb.get().toInt().toChar()
                val m1 = bb.get().toInt().toChar()
                val m2 = bb.get().toInt().toChar()
                val m3 = bb.get().toInt().toChar()
                val isV1 = (m0 == 'S' && m1 == 'K' && m2 == 'A' && m3 == 'N')
                val isV2 = (m0 == 'S' && m1 == 'K' && m2 == 'N' && m3 == '2')
                if (!isV1 && !isV2) return null
                val boneCount = bb.int
                val frameCount = bb.int
                val fps = bb.float
                val durationSec = bb.float
                val nativeSpeedMps = if (isV2) bb.float else 0f
                val hips = FloatArray(frameCount * 3)
                val rootDists = if (isV2) FloatArray(frameCount) else null
                val quats = FloatArray(frameCount * boneCount * 4)
                for (f in 0 until frameCount) {
                    val hOff = f * 3
                    hips[hOff] = bb.float
                    hips[hOff + 1] = bb.float
                    hips[hOff + 2] = bb.float
                    if (isV2 && rootDists != null) {
                        rootDists[f] = bb.float
                    }
                    val qOff = f * boneCount * 4
                    for (j in 0 until boneCount * 4) {
                        quats[qOff + j] = bb.float
                    }
                }
                SkinnedAnimClip(boneCount, frameCount, fps, durationSec, hips, quats, nativeSpeedMps, rootDists)
            } catch (_: Exception) {
                null
            }
        }
    }
}

/**
 * Godot-Style AnimationTree Zero-GC Pose Blender & Quaternion Crossfade Engine.
 * Supports:
 * - Blending two 24-bone quaternion + hips poses cleanly with hemisphere-aligned NLERP
 * - Forward-kinematic reconstruction preserving 100% of any target skeleton's exact bind bone lengths
 * - Continuous frame-to-frame quaternion/position pose smoothing across ANY state transition
 *   (Idle <-> Walk <-> Sprint <-> Crouch <-> Jump <-> Roll) with zero snapping or teleportation!
 */
object PoseBlender24B {
    const val BONE_COUNT = 24

    val BONE_PARENT = intArrayOf(
        -1, 0, 1, 2, 3, 4, 5,
        4, 7, 8, 9,
        4, 11, 12, 13,
        1, 15, 16, 17,
        1, 19, 20, 21,
        4
    )

    fun blendQuatPoses(
        hipsA: FloatArray, quatsA: FloatArray,
        hipsB: FloatArray, quatsB: FloatArray,
        weightB: Float,
        outHips: FloatArray, outQuats: FloatArray
    ) {
        val w = weightB.coerceIn(0f, 1f)
        outHips[0] = hipsA[0] + (hipsB[0] - hipsA[0]) * w
        outHips[1] = hipsA[1] + (hipsB[1] - hipsA[1]) * w
        outHips[2] = hipsA[2] + (hipsB[2] - hipsA[2]) * w

        for (b in 0 until BONE_COUNT) {
            val o = b * 4
            val x0 = quatsA[o]; val y0 = quatsA[o + 1]; val z0 = quatsA[o + 2]; val w0 = quatsA[o + 3]
            var x1 = quatsB[o]; var y1 = quatsB[o + 1]; var z1 = quatsB[o + 2]; var w1 = quatsB[o + 3]
            if (x0 * x1 + y0 * y1 + z0 * z1 + w0 * w1 < 0f) {
                x1 = -x1; y1 = -y1; z1 = -z1; w1 = -w1
            }
            val rx = x0 + (x1 - x0) * w
            val ry = y0 + (y1 - y0) * w
            val rz = z0 + (z1 - z0) * w
            val rw = w0 + (w1 - w0) * w
            val inv = 1f / sqrt(rx * rx + ry * ry + rz * rz + rw * rw).coerceAtLeast(1e-6f)
            outQuats[o] = rx * inv
            outQuats[o + 1] = ry * inv
            outQuats[o + 2] = rz * inv
            outQuats[o + 3] = rw * inv
        }
    }

    /**
     * Reconstructs exact 24-bone column-major 4x4 global pose matrices from character-space
     * unit quaternions + hips delta, preserving 100.0% of [bindPos] segment lengths!
     */
    fun buildGlobalPosesFromQuats(
        bindPos: FloatArray,
        hipsDelta: FloatArray,
        quats: FloatArray,
        outGlobalPoses: FloatArray,
        extraPelvisY: Float = 0f
    ) {
        // B0: ROOT = identity
        Matrix.setIdentityM(outGlobalPoses, 0)
        outGlobalPoses[12] = bindPos[0]
        outGlobalPoses[13] = bindPos[1]
        outGlobalPoses[14] = bindPos[2]

        // B1: PELVIS
        quatToMat4(quats, 1 * 4, outGlobalPoses, 1 * 16)
        outGlobalPoses[16 + 12] = bindPos[3] + hipsDelta[0]
        outGlobalPoses[16 + 13] = (bindPos[4] + hipsDelta[1] + extraPelvisY).coerceAtLeast(0.18f)
        outGlobalPoses[16 + 14] = bindPos[5] + hipsDelta[2]

        // B2..B23 in topological order
        for (b in 2 until BONE_COUNT) {
            val p = BONE_PARENT[b]
            val pOff = p * 16
            val bOff = b * 16
            val lx = bindPos[b * 3] - bindPos[p * 3]
            val ly = bindPos[b * 3 + 1] - bindPos[p * 3 + 1]
            val lz = bindPos[b * 3 + 2] - bindPos[p * 3 + 2]

            quatToMat4(quats, b * 4, outGlobalPoses, bOff)
            // Exact forward kinematics: pos[b] = pos[p] + Rot[p] * (bindPos[b] - bindPos[p])
            outGlobalPoses[bOff + 12] = outGlobalPoses[pOff + 0] * lx + outGlobalPoses[pOff + 4] * ly + outGlobalPoses[pOff + 8] * lz + outGlobalPoses[pOff + 12]
            outGlobalPoses[bOff + 13] = outGlobalPoses[pOff + 1] * lx + outGlobalPoses[pOff + 5] * ly + outGlobalPoses[pOff + 9] * lz + outGlobalPoses[pOff + 13]
            outGlobalPoses[bOff + 14] = outGlobalPoses[pOff + 2] * lx + outGlobalPoses[pOff + 6] * ly + outGlobalPoses[pOff + 10] * lz + outGlobalPoses[pOff + 14]
        }
    }

    /**
     * Smoothly blends two 24-bone 4x4 global pose matrix arrays via per-bone quaternion NLERP + position lerp!
     */
    fun blendMatrixPoses(
        poseA: FloatArray,
        poseB: FloatArray,
        weightB: Float,
        outPose: FloatArray,
        scratchQ: FloatArray
    ) {
        val w = weightB.coerceIn(0f, 1f)
        if (w <= 0.0005f) {
            if (outPose !== poseA) System.arraycopy(poseA, 0, outPose, 0, BONE_COUNT * 16)
            return
        }
        if (w >= 0.9995f) {
            if (outPose !== poseB) System.arraycopy(poseB, 0, outPose, 0, BONE_COUNT * 16)
            return
        }
        for (b in 0 until BONE_COUNT) {
            val o = b * 16
            mat4ToQuat(poseA, o, scratchQ, 0)
            mat4ToQuat(poseB, o, scratchQ, 4)
            val x0 = scratchQ[0]; val y0 = scratchQ[1]; val z0 = scratchQ[2]; val w0 = scratchQ[3]
            var x1 = scratchQ[4]; var y1 = scratchQ[5]; var z1 = scratchQ[6]; var w1 = scratchQ[7]
            if (x0 * x1 + y0 * y1 + z0 * z1 + w0 * w1 < 0f) {
                x1 = -x1; y1 = -y1; z1 = -z1; w1 = -w1
            }
            val rx = x0 + (x1 - x0) * w
            val ry = y0 + (y1 - y0) * w
            val rz = z0 + (z1 - z0) * w
            val rw = w0 + (w1 - w0) * w
            val inv = 1f / sqrt(rx * rx + ry * ry + rz * rz + rw * rw).coerceAtLeast(1e-6f)
            scratchQ[0] = rx * inv; scratchQ[1] = ry * inv; scratchQ[2] = rz * inv; scratchQ[3] = rw * inv
            quatToMat4(scratchQ, 0, outPose, o)
            outPose[o + 12] = poseA[o + 12] + (poseB[o + 12] - poseA[o + 12]) * w
            outPose[o + 13] = poseA[o + 13] + (poseB[o + 13] - poseA[o + 13]) * w
            outPose[o + 14] = poseA[o + 14] + (poseB[o + 14] - poseA[o + 14]) * w
            outPose[o + 15] = 1f
        }
    }

    /**
     * Framerate-independent exponential AnimationTree pose smoother (zero popping across ANY transition!).
     */
    fun smoothPoseExponential(
        smoothedPose: FloatArray,
        targetPose: FloatArray,
        dt: Float,
        blendTimeSec: Float,
        scratchQ: FloatArray
    ) {
        val alpha = if (blendTimeSec <= 0.001f) 1f else {
            (1f - exp((-dt.coerceIn(0.001f, 0.06f) / blendTimeSec).toDouble()).toFloat()).coerceIn(0f, 1f)
        }
        blendMatrixPoses(smoothedPose, targetPose, alpha, smoothedPose, scratchQ)
    }

    fun quatToMat4(q: FloatArray, qOff: Int, m: FloatArray, mOff: Int) {
        val x = q[qOff]; val y = q[qOff + 1]; val z = q[qOff + 2]; val w = q[qOff + 3]
        val xx = x * x; val yy = y * y; val zz = z * z
        val xy = x * y; val xz = x * z; val yz = y * z
        val wx = w * x; val wy = w * y; val wz = w * z

        // OpenGL column-major 4x4 matrix
        m[mOff + 0] = 1f - 2f * (yy + zz)
        m[mOff + 1] = 2f * (xy + wz)
        m[mOff + 2] = 2f * (xz - wy)
        m[mOff + 3] = 0f

        m[mOff + 4] = 2f * (xy - wz)
        m[mOff + 5] = 1f - 2f * (xx + zz)
        m[mOff + 6] = 2f * (yz + wx)
        m[mOff + 7] = 0f

        m[mOff + 8] = 2f * (xz + wy)
        m[mOff + 9] = 2f * (yz - wx)
        m[mOff + 10] = 1f - 2f * (xx + yy)
        m[mOff + 11] = 0f

        m[mOff + 15] = 1f
    }

    fun mat4ToQuat(m: FloatArray, mOff: Int, q: FloatArray, qOff: Int) {
        // Column-major 4x4: r0c0=m[0], r0c1=m[4], r0c2=m[8], r1c0=m[1], r1c1=m[5], r1c2=m[9], r2c0=m[2], r2c1=m[6], r2c2=m[10]
        val m00 = m[mOff + 0]; val m01 = m[mOff + 4]; val m02 = m[mOff + 8]
        val m10 = m[mOff + 1]; val m11 = m[mOff + 5]; val m12 = m[mOff + 9]
        val m20 = m[mOff + 2]; val m21 = m[mOff + 6]; val m22 = m[mOff + 10]
        val tr = m00 + m11 + m22
        val qx: Float; val qy: Float; val qz: Float; val qw: Float
        if (tr > 0f) {
            val s = sqrt(tr + 1f) * 2f
            qw = 0.25f * s
            qx = (m21 - m12) / s
            qy = (m02 - m20) / s
            qz = (m10 - m01) / s
        } else if (m00 > m11 && m00 > m22) {
            val s = sqrt((1f + m00 - m11 - m22).coerceAtLeast(1e-6f)) * 2f
            qw = (m21 - m12) / s
            qx = 0.25f * s
            qy = (m01 + m10) / s
            qz = (m02 + m20) / s
        } else if (m11 > m22) {
            val s = sqrt((1f + m11 - m00 - m22).coerceAtLeast(1e-6f)) * 2f
            qw = (m02 - m20) / s
            qx = (m01 + m10) / s
            qy = 0.25f * s
            qz = (m12 + m21) / s
        } else {
            val s = sqrt((1f + m22 - m00 - m11).coerceAtLeast(1e-6f)) * 2f
            qw = (m10 - m01) / s
            qx = (m02 + m20) / s
            qy = (m12 + m21) / s
            qz = 0.25f * s
        }
        val inv = 1f / sqrt(qx * qx + qy * qy + qz * qz + qw * qw).coerceAtLeast(1e-6f)
        q[qOff] = qx * inv
        q[qOff + 1] = qy * inv
        q[qOff + 2] = qz * inv
        q[qOff + 3] = qw * inv
    }
}
