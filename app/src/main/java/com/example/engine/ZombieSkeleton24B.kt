package com.example.engine

import android.opengl.Matrix
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Zero-Allocation 24-Bone GPU-Skinned Horde Animator for Auto-Rigged Zombie Soldiers (Walkers & Runners).
 * Drives the 15,614-triangle T-Pose Zombie Soldier SKM2 mesh with:
 * - Full 3-map original glTF PBR textures (Albedo + Normal Map + MetallicRoughness) in 1 single draw call/zombie!
 * - Asymmetric limping Walker shamble vs. aggressive hunched Runner sprint
 * - Menacing forward-reaching zombie arms converted smoothly from T-pose with bent elbows & clawed hands
 * - Localized ballistic hit-flinch (left/right shoulder twist, torso kick, violent headshot snap-back!)
 * - 2-Stage TLOU physical collapse onto wet asphalt (ballistic backward blast or kneel-and-faceplant)
 */
class ZombieSkeleton24B(
    val mesh: GpuSkinnedMesh,
    private val skinnedShader: SkinnedHeroShader
) {
    private val bindPos: FloatArray = mesh.bindPositions
    private val globalPoses = FloatArray(BONE_COUNT * 16)
    private val skinPalette = FloatArray(BONE_COUNT * 16)
    private val mRootWorld = FloatArray(16)
    private val mTmp = FloatArray(16)

    fun drawZombieSoldier(
        x: Float,
        z: Float,
        facingDeg: Float,
        animPhase: Float,
        isRunner: Boolean,
        scale: Float,
        hitFlinch: Float,
        hitZone: Int,
        isDying: Boolean,
        deathProgress: Float,
        deathStyle: Int,
        hitFlash: Float
    ) {
        val sSin = sin(animPhase)
        val sCos = cos(animPhase)
        val aliveFactor = if (isDying) (1f - (deathProgress * 2.4f).coerceIn(0f, 1f)) else 1f

        // 1. Root World Matrix + Multi-Stage TLOU Death Collapse onto wet asphalt
        var rootY = 0f
        var fallPitch = 0f
        var fallRoll = 0f
        var kneeBuckle = 0f

        if (isDying) {
            val dp = deathProgress.coerceIn(0f, 1f)
            if (deathStyle == 0) {
                // Ballistic backward blast (headshot / shotgun knockback + asphalt settle bounce)
                val fallCurve = smoothstep((dp / 0.68f).coerceIn(0f, 1f))
                val settleBounce = if (dp > 0.64f) sin(((dp - 0.64f) / 0.36f) * PI.toFloat()) * 0.05f * (1f - dp) else 0f
                rootY = 0.14f * fallCurve + settleBounce
                fallPitch = -87f * fallCurve
                fallRoll = 12f * fallCurve
                kneeBuckle = 36f * fallCurve
            } else {
                // Two-stage TLOU kneel-and-faceplant
                val kneelT = smoothstep((dp / 0.42f).coerceIn(0f, 1f))
                val flopT = smoothstep(((dp - 0.38f) / 0.48f).coerceIn(0f, 1f))
                rootY = lerp(0f, -0.34f * scale, kneelT * (1f - flopT)) + 0.13f * flopT
                fallPitch = lerp(16f * kneelT, 85f, flopT)
                fallRoll = -14f * flopT
                kneeBuckle = 78f * kneelT
            }
        }

        Matrix.setIdentityM(mRootWorld, 0)
        Matrix.translateM(mRootWorld, 0, x, rootY, z)
        Matrix.rotateM(mRootWorld, 0, facingDeg, 0f, 1f, 0f)
        if (fallPitch != 0f) Matrix.rotateM(mRootWorld, 0, fallPitch, 1f, 0f, 0f)
        if (fallRoll != 0f) Matrix.rotateM(mRootWorld, 0, fallRoll, 0f, 0f, 1f)
        if (scale != 1f) Matrix.scaleM(mRootWorld, 0, scale, scale, scale)

        // 2. Pelvis Kinematics (asymmetric shamble bounce / runner sprint drop)
        setBoneIdentity(B_ROOT)
        val bounce = abs(sSin) * (if (isRunner) 0.065f else 0.036f) * aliveFactor
        val basePelvisY = bindPos[B_PELVIS * 3 + 1]
        val pelvisY = basePelvisY - (if (isRunner) 0.065f else 0.025f) * aliveFactor + bounce
        val pelvisX = sCos * (if (isRunner) 0.035f else 0.048f) * aliveFactor
        val pelvisRoll = (sCos * (if (isRunner) 4.5f else 6.5f) + if (!isRunner) 3.5f else 0f) * aliveFactor
        val pelvisTwist = sSin * (if (isRunner) 11f else 7.5f) * aliveFactor

        Matrix.setIdentityM(mTmp, 0)
        Matrix.translateM(mTmp, 0, pelvisX, pelvisY, 0f)
        Matrix.rotateM(mTmp, 0, pelvisTwist, 0f, 1f, 0f)
        Matrix.rotateM(mTmp, 0, pelvisRoll, 0f, 0f, 1f)
        writeGlobalBone(B_PELVIS, mTmp)

        // 3. 3-Segment Spine (infected slouch + aggressive runner hunch + localized hit-flinch!)
        val torsoFlinchPitch = if (hitZone == 1) -hitFlinch * 15f else -hitFlinch * 28f
        val torsoFlinchYaw = when (hitZone) {
            2 -> -hitFlinch * 30f
            3 -> hitFlinch * 30f
            else -> 0f
        }
        val spinePitch = (if (isRunner) 26f else 15f) * aliveFactor + torsoFlinchPitch
        val spineYaw = -pelvisTwist * 0.65f + torsoFlinchYaw
        val spineRoll = (sCos * 7f + if (!isRunner) 6f else 0f) * aliveFactor

        setChildBoneEuler(B_SPINE_LOWER, B_PELVIS, spinePitch * 0.30f, spineYaw * 0.30f, spineRoll * 0.30f)
        setChildBoneEuler(B_SPINE_MID, B_SPINE_LOWER, spinePitch * 0.36f, spineYaw * 0.36f, spineRoll * 0.36f)
        setChildBoneEuler(B_SPINE_CHEST, B_SPINE_MID, spinePitch * 0.34f, spineYaw * 0.34f, spineRoll * 0.34f)
        setChildBoneEuler(B_BACKPACK, B_SPINE_CHEST, 0f, 0f, 0f)

        // 4. Neck & Helmeted Head (violent headshot snap-back + erratic infected tilt/twitch)
        val headSnapPitch = if (hitZone == 1) -hitFlinch * 54f else -hitFlinch * 18f
        val headPitch = (-spinePitch * 0.55f + headSnapPitch).coerceIn(-55f, 32f)
        val headRoll = (sSin * 12f + if (!isRunner) -9f else 0f) * aliveFactor + hitFlinch * 16f
        val headYaw = (sCos * 8f) * aliveFactor
        setChildBoneEuler(B_NECK, B_SPINE_CHEST, headPitch * 0.42f, headYaw * 0.42f, headRoll * 0.40f)
        setChildBoneEuler(B_HEAD, B_NECK, headPitch * 0.58f, headYaw * 0.58f, headRoll * 0.60f)

        // 5. Arms (smoothly lower T-pose ±X arms forward into menacing reaching/clawing zombie pose!)
        val splayDying = if (isDying) smoothstep(deathProgress) else 0f
        val reachBaseYaw = lerp(if (isRunner) 74f else 66f, 22f, splayDying)
        val reachBaseRoll = lerp(if (isRunner) 18f else 26f, 52f, splayDying)
        val armSwing = sSin * (if (isRunner) 24f else 13f) * aliveFactor
        val flinchBack = hitFlinch * 26f

        // Left Arm (+X in bind pose: negative Y-yaw swings forward +Z, negative Z-roll lowers -Y!)
        setChildBoneEuler(B_CLAVICLE_L, B_SPINE_CHEST, 0f, -8f * aliveFactor, -4f * aliveFactor)
        setChildBoneEuler(
            B_UPPER_ARM_L, B_CLAVICLE_L,
            pitchX = 0f,
            yawY = -(reachBaseYaw - flinchBack + armSwing * 0.45f),
            rollZ = -(reachBaseRoll - armSwing * 0.55f)
        )
        setChildBoneEuler(
            B_FOREARM_L, B_UPPER_ARM_L,
            pitchX = 0f,
            yawY = -(if (isRunner) 34f else 26f) * aliveFactor,
            rollZ = -10f * aliveFactor
        )
        setChildBoneEuler(B_HAND_L, B_FOREARM_L, 0f, -12f * aliveFactor, -16f * aliveFactor)

        // Right Arm (-X in bind pose: positive Y-yaw swings forward +Z, positive Z-roll lowers -Y!)
        setChildBoneEuler(B_CLAVICLE_R, B_SPINE_CHEST, 0f, 8f * aliveFactor, 4f * aliveFactor)
        setChildBoneEuler(
            B_UPPER_ARM_R, B_CLAVICLE_R,
            pitchX = 0f,
            yawY = (reachBaseYaw - flinchBack - armSwing * 0.45f),
            rollZ = (reachBaseRoll + armSwing * 0.55f)
        )
        setChildBoneEuler(
            B_FOREARM_R, B_UPPER_ARM_R,
            pitchX = 0f,
            yawY = (if (isRunner) 34f else 22f) * aliveFactor,
            rollZ = 10f * aliveFactor
        )
        setChildBoneEuler(B_HAND_R, B_FOREARM_R, 0f, 12f * aliveFactor, 16f * aliveFactor)

        // 6. Articulated Legs (Thigh -> Knee Flex -> Ankle Counter-Pitch -> Toe)
        val legAmp = (if (isRunner) 46f else 26f) * aliveFactor
        val leftThighPitch = -sSin * legAmp - (if (isRunner) 10f else 4f) * aliveFactor
        val leftKnee = (maxOf(0f, sCos) * (if (isRunner) 64f else 32f) + 10f) * aliveFactor + kneeBuckle * 0.72f
        val leftAnkle = -(leftThighPitch + leftKnee) * 0.65f

        setChildBoneEuler(B_THIGH_L, B_PELVIS, leftThighPitch, 0f, 2f * aliveFactor)
        setChildBoneEuler(B_SHIN_L, B_THIGH_L, leftKnee, 0f, 0f)
        setChildBoneEuler(B_FOOT_L, B_SHIN_L, leftAnkle, 0f, 0f)
        setChildBoneEuler(B_TOE_L, B_FOOT_L, -leftAnkle * 0.45f, 0f, 0f)

        // Right leg has subtle limp asymmetry on Walkers!
        val rightAmp = legAmp * (if (isRunner) 1.0f else 0.78f)
        val rightThighPitch = sSin * rightAmp - (if (isRunner) 10f else 3f) * aliveFactor
        val rightKnee = (maxOf(0f, -sCos) * (if (isRunner) 64f else 24f) + 10f) * aliveFactor + kneeBuckle * 0.65f
        val rightAnkle = -(rightThighPitch + rightKnee) * 0.65f

        setChildBoneEuler(B_THIGH_R, B_PELVIS, rightThighPitch, 0f, -2f * aliveFactor)
        setChildBoneEuler(B_SHIN_R, B_THIGH_R, rightKnee, 0f, 0f)
        setChildBoneEuler(B_FOOT_R, B_SHIN_R, rightAnkle, 0f, 0f)
        setChildBoneEuler(B_TOE_R, B_FOOT_R, -rightAnkle * 0.45f, 0f, 0f)

        // 7. Bake 24-Bone Skinning Palette & Issue 1 Single Draw Call!
        bakeSkinPalette()

        // Walkers: 100% faithful original weathered military camo; Runners: subtle blood-tinted aggressive hue!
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

    private fun setBoneIdentity(boneIdx: Int) {
        val o = boneIdx * 16
        Matrix.setIdentityM(globalPoses, o)
        globalPoses[o + 12] = bindPos[boneIdx * 3]
        globalPoses[o + 13] = bindPos[boneIdx * 3 + 1]
        globalPoses[o + 14] = bindPos[boneIdx * 3 + 2]
    }

    private fun writeGlobalBone(boneIdx: Int, m: FloatArray) {
        System.arraycopy(m, 0, globalPoses, boneIdx * 16, 16)
    }

    private fun setChildBoneEuler(boneIdx: Int, parentIdx: Int, pitchX: Float, yawY: Float, rollZ: Float) {
        val lx = bindPos[boneIdx * 3] - bindPos[parentIdx * 3]
        val ly = bindPos[boneIdx * 3 + 1] - bindPos[parentIdx * 3 + 1]
        val lz = bindPos[boneIdx * 3 + 2] - bindPos[parentIdx * 3 + 2]
        Matrix.setIdentityM(mTmp, 0)
        Matrix.translateM(mTmp, 0, lx, ly, lz)
        if (yawY != 0f) Matrix.rotateM(mTmp, 0, yawY, 0f, 1f, 0f)
        if (pitchX != 0f) Matrix.rotateM(mTmp, 0, pitchX, 1f, 0f, 0f)
        if (rollZ != 0f) Matrix.rotateM(mTmp, 0, rollZ, 0f, 0f, 1f)
        Matrix.multiplyMM(globalPoses, boneIdx * 16, globalPoses, parentIdx * 16, mTmp, 0)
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
        const val B_ROOT = 0
        const val B_PELVIS = 1
        const val B_SPINE_LOWER = 2
        const val B_SPINE_MID = 3
        const val B_SPINE_CHEST = 4
        const val B_NECK = 5
        const val B_HEAD = 6
        const val B_CLAVICLE_L = 7
        const val B_UPPER_ARM_L = 8
        const val B_FOREARM_L = 9
        const val B_HAND_L = 10
        const val B_CLAVICLE_R = 11
        const val B_UPPER_ARM_R = 12
        const val B_FOREARM_R = 13
        const val B_HAND_R = 14
        const val B_THIGH_L = 15
        const val B_SHIN_L = 16
        const val B_FOOT_L = 17
        const val B_TOE_L = 18
        const val B_THIGH_R = 19
        const val B_SHIN_R = 20
        const val B_FOOT_R = 21
        const val B_TOE_R = 22
        const val B_BACKPACK = 23
    }
}
