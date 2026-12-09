package com.example.engine

import android.content.Context
import android.opengl.Matrix
import kotlin.math.PI
import kotlin.math.sin

/**
 * Godot-Style 24-Bone GPU-Skinned AnimationTree for Zombie Soldiers (Walkers & Runners).
 * Drives the 15,614-triangle Zombie Soldier SKM2 mesh with:
 * - 4 REAL Motion-Capture FBX Clips extracted from animação_Zombie.fbx:
 *     1. zombie_idle.skan (idle breathing & erratic sway)
 *     2. zombie_walk.skan (shambling Walker gait with forward reaching arms)
 *     3. zombie_run.skan  (aggressive sprinting Runner lunge)
 *     4. zombie_bite.skan (vicious melee bite/claw lunge!)
 * - Smooth zero-GC Quaternion Crossfade Blending between Idle <-> Walk/Run <-> Bite!
 * - Enhanced procedural overlays: localized ballistic hit-flinch, violent headshot snap-back,
 *   and 2-stage TLOU physical collapse onto wet asphalt!
 */
class ZombieSkeleton24B(
    context: Context,
    val mesh: GpuSkinnedMesh,
    private val skinnedShader: SkinnedHeroShader
) {
    private val bindPos: FloatArray = mesh.bindPositions
    private val globalPoses = FloatArray(BONE_COUNT * 16)
    private val skinPalette = FloatArray(BONE_COUNT * 16)
    private val mRootWorld = FloatArray(16)
    private val mTmp = FloatArray(16)
    private val mFlinch = FloatArray(16)

    // Real FBX mocap clips loaded once at startup (total ~160 KB!)
    private val clipIdle = SkinnedAnimClip.loadFromAssets(context, "anims/zombie_idle.skan")
    private val clipWalk = SkinnedAnimClip.loadFromAssets(context, "anims/zombie_walk.skan")
    private val clipRun = SkinnedAnimClip.loadFromAssets(context, "anims/zombie_run.skan")
    private val clipBite = SkinnedAnimClip.loadFromAssets(context, "anims/zombie_bite.skan")

    // Zero-GC scratch pose buffers for multi-clip quaternion crossfade
    private val hipsBase = FloatArray(3)
    private val quatsBase = FloatArray(BONE_COUNT * 4)
    private val hipsAlt = FloatArray(3)
    private val quatsAlt = FloatArray(BONE_COUNT * 4)

    fun drawZombieSoldier(
        x: Float,
        z: Float,
        facingDeg: Float,
        animPhase: Float,
        isRunner: Boolean,
        scale: Float,
        idleBlend: Float,
        biteBlend: Float,
        biteAnimTime: Float,
        hitFlinch: Float,
        hitZone: Int,
        isDying: Boolean,
        deathProgress: Float,
        deathStyle: Int,
        hitFlash: Float
    ) {
        // 1. Root World Matrix + Multi-Stage TLOU Death Collapse onto wet asphalt
        var rootY = 0f
        var fallPitch = 0f
        var fallRoll = 0f

        if (isDying) {
            val dp = deathProgress.coerceIn(0f, 1f)
            if (deathStyle == 0) {
                val fallCurve = smoothstep((dp / 0.68f).coerceIn(0f, 1f))
                val settleBounce = if (dp > 0.64f) sin(((dp - 0.64f) / 0.36f) * PI.toFloat()) * 0.05f * (1f - dp) else 0f
                rootY = 0.14f * fallCurve + settleBounce
                fallPitch = -87f * fallCurve
                fallRoll = 12f * fallCurve
            } else {
                val kneelT = smoothstep((dp / 0.42f).coerceIn(0f, 1f))
                val flopT = smoothstep(((dp - 0.38f) / 0.48f).coerceIn(0f, 1f))
                rootY = lerp(0f, -0.34f * scale, kneelT * (1f - flopT)) + 0.13f * flopT
                fallPitch = lerp(16f * kneelT, 85f, flopT)
                fallRoll = -14f * flopT
            }
        }

        Matrix.setIdentityM(mRootWorld, 0)
        Matrix.translateM(mRootWorld, 0, x, rootY, z)
        Matrix.rotateM(mRootWorld, 0, facingDeg, 0f, 1f, 0f)
        if (fallPitch != 0f) Matrix.rotateM(mRootWorld, 0, fallPitch, 1f, 0f, 0f)
        if (fallRoll != 0f) Matrix.rotateM(mRootWorld, 0, fallRoll, 0f, 0f, 1f)
        if (scale != 1f) Matrix.scaleM(mRootWorld, 0, scale, scale, scale)

        // 2. Sample Real FBX Mocap Clips + Smooth Quaternion Crossfading (Idle <-> Walk/Run <-> Bite)
        val locoClip = if (isRunner) (clipRun ?: clipWalk) else (clipWalk ?: clipRun)
        if (locoClip != null) {
            // Convert zombie animPhase (radians) into smooth continuous clip seconds
            val timeSec = animPhase * (if (isRunner) 0.145f else 0.38f)
            locoClip.sample(timeSec, loop = true, outHipsDelta = hipsBase, outQuats = quatsBase)

            // Crossfade smoothly into Idle when zombie pauses/stalls
            val idleW = idleBlend.coerceIn(0f, 1f)
            if (idleW > 0.02f && clipIdle != null) {
                clipIdle.sample(animPhase * 0.42f, loop = true, outHipsDelta = hipsAlt, outQuats = quatsAlt)
                PoseBlender24B.blendQuatPoses(hipsBase, quatsBase, hipsAlt, quatsAlt, idleW, hipsBase, quatsBase)
            }

            // Crossfade smoothly into ferocious FBX Bite lunge when attacking player!
            val biteW = biteBlend.coerceIn(0f, 1f)
            if (biteW > 0.02f && clipBite != null) {
                clipBite.sample(biteAnimTime, loop = true, outHipsDelta = hipsAlt, outQuats = quatsAlt)
                PoseBlender24B.blendQuatPoses(hipsBase, quatsBase, hipsAlt, quatsAlt, biteW, hipsBase, quatsBase)
            }

            // Reconstruct full 24-bone global pose preserving 100% of Zombie Soldier's exact bone lengths!
            PoseBlender24B.buildGlobalPosesFromQuats(
                bindPos = bindPos,
                hipsDelta = hipsBase,
                quats = quatsBase,
                outGlobalPoses = globalPoses
            )

            // 3. Enhanced Procedural Combat Overlays on top of Real FBX Mocap:
            //    Localized ballistic hit-flinch (torso kick, shoulder twist, violent headshot snap-back!)
            if (hitFlinch > 0.01f) {
                val torsoPitch = if (hitZone == 1) -hitFlinch * 14f else -hitFlinch * 26f
                val torsoYaw = when (hitZone) {
                    2 -> -hitFlinch * 28f
                    3 -> hitFlinch * 28f
                    else -> 0f
                }
                val headPitch = if (hitZone == 1) -hitFlinch * 50f else -hitFlinch * 16f
                applyAdditiveBoneRotation(B_SPINE_MID, torsoPitch * 0.55f, torsoYaw * 0.55f, 0f)
                applyAdditiveBoneRotation(B_SPINE_CHEST, torsoPitch * 0.45f, torsoYaw * 0.45f, 0f)
                applyAdditiveBoneRotation(B_HEAD, headPitch, 0f, hitFlinch * 14f)
            }
        } else {
            for (i in 0 until BONE_COUNT) setBoneIdentity(i)
        }

        // 4. Bake 24-Bone Skinning Palette & Issue 1 Single Draw Call!
        bakeSkinPalette()

        val tintR = if (isRunner) 1.14f else 1.00f
        val tintG = if (isRunner) 0.84f else 1.00f
        val tintB = if (isRunner) 0.82f else 0.98f

        skinnedShader.drawZombieSoldierInstance(
            mesh = mesh,
            modelMatrix = mRootWorld,
            bonePalette24 = skinPalette,
            tintR = tintR,
            tintG = tintG,
            tintB = tintB,
            hitFlash = hitFlash
        )
    }

    private fun applyAdditiveBoneRotation(boneIdx: Int, pitchX: Float, yawY: Float, rollZ: Float) {
        val o = boneIdx * 16
        Matrix.setIdentityM(mFlinch, 0)
        if (yawY != 0f) Matrix.rotateM(mFlinch, 0, yawY, 0f, 1f, 0f)
        if (pitchX != 0f) Matrix.rotateM(mFlinch, 0, pitchX, 1f, 0f, 0f)
        if (rollZ != 0f) Matrix.rotateM(mFlinch, 0, rollZ, 0f, 0f, 1f)
        val px = globalPoses[o + 12]
        val py = globalPoses[o + 13]
        val pz = globalPoses[o + 14]
        globalPoses[o + 12] = 0f; globalPoses[o + 13] = 0f; globalPoses[o + 14] = 0f
        Matrix.multiplyMM(mTmp, 0, mFlinch, 0, globalPoses, o)
        System.arraycopy(mTmp, 0, globalPoses, o, 16)
        globalPoses[o + 12] = px
        globalPoses[o + 13] = py
        globalPoses[o + 14] = pz
    }

    private fun setBoneIdentity(boneIdx: Int) {
        val o = boneIdx * 16
        Matrix.setIdentityM(globalPoses, o)
        globalPoses[o + 12] = bindPos[boneIdx * 3]
        globalPoses[o + 13] = bindPos[boneIdx * 3 + 1]
        globalPoses[o + 14] = bindPos[boneIdx * 3 + 2]
    }

    private fun bakeSkinPalette() {
        for (i in 0 until BONE_COUNT) {
            val o = i * 16
            val bx = -bindPos[i * 3]
            val by = -bindPos[i * 3 + 1]
            val bz = -bindPos[i * 3 + 2]
            System.arraycopy(globalPoses, o, skinPalette, o, 16)
            skinPalette[o + 12] = globalPoses[o + 0] * bx + globalPoses[o + 4] * by + globalPoses[o + 8] * bz + globalPoses[o + 12]
            skinPalette[o + 13] = globalPoses[o + 1] * bx + globalPoses[o + 5] * by + globalPoses[o + 9] * bz + globalPoses[o + 13]
            skinPalette[o + 14] = globalPoses[o + 2] * bx + globalPoses[o + 6] * by + globalPoses[o + 10] * bz + globalPoses[o + 14]
            skinPalette[o + 15] = 1f
        }
    }

    private fun smoothstep(t: Float): Float {
        val c = t.coerceIn(0f, 1f)
        return c * c * (3f - 2f * c)
    }

    private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t

    companion object {
        const val BONE_COUNT = 24
        const val B_SPINE_MID = 3
        const val B_SPINE_CHEST = 4
        const val B_HEAD = 6
    }
}
