package com.example.engine

import android.opengl.Matrix
import com.example.game.WeaponType
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Godot-style Skeleton3D + AnimationTree + Analytic 2-Bone IK + Spring-Damper Biomechanics Renderer.
 * Engineered for 100% natural, weighty, *The Last of Us*-grade human and infected animation at 60–120 FPS
 * with ZERO per-frame heap allocations:
 *
 * 1. 15-Bone Articulated Tactical Operator:
 *    Pelvis -> LowerSpine -> UpperTorso -> Head (Look-At IK)
 *    + Left/Right Thigh -> Shin (Knee Pad) -> Articulated Boot (Heel-Strike to Toe-Off Ankle IK)
 *    + Right Arm -> Trigger Hand -> Active Firearm
 *    + Left Support Arm -> Analytic 2-Bone IK locked onto firearm foregrip & 3-stage tactical reload!
 * 2. 8-Way Directional Locomotion BlendSpace2D (Forward, Diagonal, Lateral Strafe, Backpedal)
 * 3. Tactical Crouch Stance solved organically by grounded 2-Bone Foot IK
 * 4. Inertia & Momentum (start-run lean, stop weight recovery, turn banking, turn-in-place pivot, tension breathing)
 * 5. FPS Viewmodel with angular Weapon Sway, crouch cant, and 3-stage reload hand choreography
 * 6. Reactive Zombie Physics: localized hit-flinch, violent headshot snap-back, and multi-stage floor collapse
 */
class HumanoidAnimator(
    private val meshLoader: ObjMeshLoader,
    private val textures: TextureAtlasManager,
    private val shader: PbrShaderProgram
) {
    // Pre-allocated bone transform matrices (zero GC at 120 FPS!)
    private val mRoot = FloatArray(16)
    private val mPelvis = FloatArray(16)
    private val mLowerSpine = FloatArray(16)
    private val mTorso = FloatArray(16)
    private val mHead = FloatArray(16)
    private val mUpperR = FloatArray(16)
    private val mLowerR = FloatArray(16)
    private val mUpperL = FloatArray(16)
    private val mLowerL = FloatArray(16)
    private val mWeapon = FloatArray(16)
    private val mThighL = FloatArray(16)
    private val mShinL = FloatArray(16)
    private val mBootL = FloatArray(16)
    private val mThighR = FloatArray(16)
    private val mShinR = FloatArray(16)
    private val mBootR = FloatArray(16)
    private val mTmp = FloatArray(16)
    private val mvp = FloatArray(16)

    // Reusable IK solver output arrays (hipPitchDeg, hipRollDeg, kneePitchDeg)
    private val legIkOut = FloatArray(3)
    // Reusable Arm IK solver output (shPitchDeg, shYawDeg, elbowPitchDeg)
    private val armIkOut = FloatArray(3)

    private val matUniform = StandardMaterial3D(
        texture = TextureId.OPERATOR_TACTICAL,
        albedoTint = Color3(0.96f, 0.98f, 0.94f),
        metallic = 0.14f,
        roughness = 0.64f,
        bumpStrength = 0.50f
    )
    private val matArmorHelmet = StandardMaterial3D(
        texture = TextureId.OPERATOR_TACTICAL,
        albedoTint = Color3(0.82f, 0.88f, 0.80f),
        metallic = 0.34f,
        roughness = 0.42f,
        bumpStrength = 0.42f
    )
    // Uses our new Nano Banana leather boots, knee pads & carbon-knuckle gloves texture!
    private val matTacticalGear = StandardMaterial3D(
        texture = TextureId.TACTICAL_GEAR,
        albedoTint = Color3(0.95f, 0.94f, 0.92f),
        metallic = 0.22f,
        roughness = 0.48f,
        bumpStrength = 0.62f
    )
    private val matWeapon = StandardMaterial3D(
        texture = TextureId.WEAPON_GUNMETAL,
        albedoTint = Color3(0.96f, 0.98f, 1.0f),
        metallic = 0.84f,
        roughness = 0.26f,
        bumpStrength = 0.48f
    )

    fun drawTacticalOperatorTPS(
        x: Float,
        z: Float,
        bodyYawDeg: Float,
        aimYawOffsetDeg: Float,   // Difference between camera yaw and lower-body yaw (upper body leads turn!)
        aimPitchDeg: Float,
        localMoveFwd: Float,      // -1 (backpedal) .. +1 (forward sprint)
        localMoveRight: Float,    // -1 (strafe left) .. +1 (strafe right)
        speedRatio: Float,        // 0 = idle, ~0.55 = walk/crouch, 1.0 = sprint
        stridePhase: Float,
        idleTime: Float,
        crouchBlend: Float,       // 0 = standing, 1 = deep tactical TLOU crouch
        leanPitchDeg: Float,      // Spring-damper forward/back inertia lean
        leanRollDeg: Float,       // Spring-damper banking/strafe lean
        breathTension: Float,     // 0 = calm, 1 = adrenalized combat breathing
        adsBlend: Float,
        recoilKick: Float,
        reloadProgress: Float,    // 0 = idle, 0..1 = 3-stage tactical reload
        turnPivotPulse: Float,    // 0..1 subtle foot-lift when pivoting in place
        hitFlash: Float,
        weapon: WeaponType,
        vpMatrix: FloatArray
    ) {
        val opTex = textures.getTextureId(TextureId.OPERATOR_TACTICAL)
        val gearTex = textures.getTextureId(TextureId.TACTICAL_GEAR)
        val wpTex = textures.getTextureId(TextureId.WEAPON_GUNMETAL)

        val moveAmt = speedRatio.coerceIn(0f, 1f)
        val sprintAmt = ((speedRatio - 0.65f) / 0.35f).coerceIn(0f, 1f) * (1f - crouchBlend * 0.85f)

        // 1. Organic Biomechanical Breathing (faster & deeper under horde threat, TLOU style)
        val breathFreq = 2.0f + breathTension * 2.4f
        val breathAmp = (0.011f + breathTension * 0.014f) * (1f - moveAmt * 0.45f)
        val breathWave = sin(idleTime * breathFreq)
        val breathY = breathWave * breathAmp

        // 2. Pelvis height, double-frequency stride bounce, lateral weight shift & crouch drop
        val strideSin = sin(stridePhase)
        val strideCos = cos(stridePhase)
        // Pelvis rises at mid-stance (when support leg is straightest) and dips at double-support contact
        val pelvisBounce = abs(strideSin) * (0.055f * moveAmt * (1f - crouchBlend * 0.55f))
        val pelvisDropCrouch = crouchBlend * 0.31f
        val pelvisHeight = (0.91f - pelvisDropCrouch - sprintAmt * 0.045f + pelvisBounce + breathY).coerceAtLeast(0.50f)

        val lateralWeightShift = strideCos * (0.032f * moveAmt + 0.012f * turnPivotPulse)
        val pelvisRoll = strideCos * (3.6f * moveAmt) + leanRollDeg * 0.35f
        val pelvisTwist = strideSin * (8.5f * moveAmt * (1f - crouchBlend * 0.35f)) +
            localMoveRight * (-12f * moveAmt)

        // Root placed at ground (x, 0, z) rotated by bodyYawDeg so Foot IK works cleanly in body-local space!
        Matrix.setIdentityM(mRoot, 0)
        Matrix.translateM(mRoot, 0, x, 0f, z)
        Matrix.rotateM(mRoot, 0, bodyYawDeg, 0f, 1f, 0f)

        // PELVIS (elevated to pelvisHeight with weight shift)
        Matrix.setIdentityM(mTmp, 0)
        Matrix.translateM(mTmp, 0, lateralWeightShift, pelvisHeight, -crouchBlend * 0.05f)
        Matrix.rotateM(mTmp, 0, pelvisTwist, 0f, 1f, 0f)
        Matrix.rotateM(mTmp, 0, pelvisRoll, 0f, 0f, 1f)
        Matrix.rotateM(mTmp, 0, crouchBlend * 8f + leanPitchDeg * 0.25f, 1f, 0f, 0f)
        Matrix.multiplyMM(mPelvis, 0, mRoot, 0, mTmp, 0)
        drawPart(MeshId.OP_PELVIS, opTex, matUniform, mPelvis, vpMatrix, hitFlash)

        // =========================================================================
        // 3. ANALYTIC 2-BONE FOOT IK FOR LEFT & RIGHT LEGS (ZERO FOOT SLIDING!)
        // =========================================================================
        drawIkLeg(
            isLeft = true,
            hipLocalX = 0.115f + crouchBlend * 0.035f,
            pelvisHeight = pelvisHeight,
            phase = stridePhase,
            localMoveFwd = localMoveFwd,
            localMoveRight = localMoveRight,
            moveAmt = moveAmt,
            sprintAmt = sprintAmt,
            crouchBlend = crouchBlend,
            turnPivotPulse = turnPivotPulse,
            opTex = opTex,
            gearTex = gearTex,
            hitFlash = hitFlash,
            vpMatrix = vpMatrix
        )
        drawIkLeg(
            isLeft = false,
            hipLocalX = -(0.115f + crouchBlend * 0.035f),
            pelvisHeight = pelvisHeight,
            phase = stridePhase + PI.toFloat(),
            localMoveFwd = localMoveFwd,
            localMoveRight = localMoveRight,
            moveAmt = moveAmt,
            sprintAmt = sprintAmt,
            crouchBlend = crouchBlend,
            turnPivotPulse = turnPivotPulse,
            opTex = opTex,
            gearTex = gearTex,
            hitFlash = hitFlash,
            vpMatrix = vpMatrix
        )

        // =========================================================================
        // 4. TWO-SEGMENT ARTICULATED SPINE (LOWER LUMBAR + UPPER CHEST/VEST)
        // =========================================================================
        // Natural combat weaver stance + upper-body camera aim lead + inertia lean + crouch hunch
        val combatStanceTwist = 14f * (1f - adsBlend * 0.25f) + aimYawOffsetDeg.coerceIn(-48f, 48f)
        val totalSpineTwist = -pelvisTwist * 0.72f + combatStanceTwist
        val totalSpinePitch = 4f + crouchBlend * 22f + sprintAmt * 12f + leanPitchDeg * 0.75f -
            adsBlend * 3.5f - recoilKick * 6.5f + breathWave * (0.9f + breathTension * 1.4f)
        val totalSpineRoll = leanRollDeg * 0.65f - strideCos * 2.2f * moveAmt

        // LOWER SPINE (42% of flex/twist — bends naturally at waist with utility belt!)
        Matrix.setIdentityM(mTmp, 0)
        Matrix.translateM(mTmp, 0, 0f, 0.055f, 0f)
        Matrix.rotateM(mTmp, 0, totalSpineTwist * 0.42f, 0f, 1f, 0f)
        Matrix.rotateM(mTmp, 0, totalSpinePitch * 0.45f, 1f, 0f, 0f)
        Matrix.rotateM(mTmp, 0, totalSpineRoll * 0.45f, 0f, 0f, 1f)
        Matrix.multiplyMM(mLowerSpine, 0, mPelvis, 0, mTmp, 0)
        drawPart(MeshId.OP_LOWER_SPINE, gearTex, matTacticalGear, mLowerSpine, vpMatrix, hitFlash)

        // UPPER TORSO + BALLISTIC PLATE CARRIER + BACKPACK (58% of flex/twist)
        Matrix.setIdentityM(mTmp, 0)
        Matrix.translateM(mTmp, 0, 0f, 0.145f, 0f)
        Matrix.rotateM(mTmp, 0, totalSpineTwist * 0.58f, 0f, 1f, 0f)
        Matrix.rotateM(mTmp, 0, totalSpinePitch * 0.55f, 1f, 0f, 0f)
        Matrix.rotateM(mTmp, 0, totalSpineRoll * 0.55f, 0f, 0f, 1f)
        Matrix.multiplyMM(mTorso, 0, mLowerSpine, 0, mTmp, 0)
        drawPart(MeshId.OP_TORSO_VEST, opTex, matUniform, mTorso, vpMatrix, hitFlash)

        // HEAD + COMBAT HELMET (Look-At IK tracks camera yaw & pitch cleanly despite torso crouch/hunch!)
        val headCounterYaw = -combatStanceTwist * 0.72f + (aimYawOffsetDeg * 0.35f).coerceIn(-25f, 25f)
        val headPitch = (-aimPitchDeg * 0.80f - totalSpinePitch * 0.78f + recoilKick * 2.5f).coerceIn(-38f, 32f)
        val headRoll = -totalSpineRoll * 0.65f + adsBlend * 9f // Subtle cheek-weld tilt toward rifle optic in ADS!
        Matrix.setIdentityM(mTmp, 0)
        Matrix.translateM(mTmp, 0, 0f, 0.515f, 0.015f)
        Matrix.rotateM(mTmp, 0, headCounterYaw, 0f, 1f, 0f)
        Matrix.rotateM(mTmp, 0, headPitch, 1f, 0f, 0f)
        Matrix.rotateM(mTmp, 0, headRoll, 0f, 0f, 1f)
        Matrix.multiplyMM(mHead, 0, mTorso, 0, mTmp, 0)
        drawPart(MeshId.OP_HEAD_HELMET, opTex, matArmorHelmet, mHead, vpMatrix, hitFlash)

        // =========================================================================
        // 5. RIGHT TRIGGER ARM + SOCKETED FIREARM + 3-STAGE RELOAD CHOREOGRAPHY
        // =========================================================================
        val reloadStage = evaluateReloadCurves(reloadProgress)
        val reloadRoll = reloadStage * 30f
        val reloadPitch = reloadStage * 22f
        val breathArmBob = breathWave * (1.1f + breathTension * 1.4f) * (1f - adsBlend * 0.65f)
        val strideArmSway = strideSin * (4.2f * moveAmt * (1f - adsBlend * 0.6f))
        val sprintLowReady = sprintAmt * (1f - adsBlend) * 24f

        val armAimPitch = -aimPitchDeg * 0.85f - 62f - totalSpinePitch * 0.65f - adsBlend * 14f -
            recoilKick * 12f + sprintLowReady + breathArmBob

        // RIGHT UPPER ARM (Clavicle/Shoulder)
        Matrix.setIdentityM(mTmp, 0)
        Matrix.translateM(mTmp, 0, -0.225f, 0.455f, 0.025f)
        Matrix.rotateM(mTmp, 0, armAimPitch + strideArmSway, 1f, 0f, 0f)
        Matrix.rotateM(mTmp, 0, -10f - adsBlend * 9f + sprintLowReady * 0.6f, 0f, 1f, 0f)
        Matrix.rotateM(mTmp, 0, 8f + adsBlend * 6f, 0f, 0f, 1f)
        Matrix.multiplyMM(mUpperR, 0, mTorso, 0, mTmp, 0)
        drawPart(MeshId.OP_UPPER_ARM, opTex, matUniform, mUpperR, vpMatrix, hitFlash)

        // RIGHT FOREARM & GLOVED TRIGGER HAND
        Matrix.setIdentityM(mTmp, 0)
        Matrix.translateM(mTmp, 0, 0f, -0.29f, 0f)
        Matrix.rotateM(mTmp, 0, -34f - adsBlend * 12f - recoilKick * 15f + reloadPitch * 0.6f, 1f, 0f, 0f)
        Matrix.rotateM(mTmp, 0, 12f, 0f, 1f, 0f)
        Matrix.multiplyMM(mLowerR, 0, mUpperR, 0, mTmp, 0)
        drawPart(MeshId.OP_FOREARM_HAND, gearTex, matTacticalGear, mLowerR, vpMatrix, hitFlash)

        // FIREARM SOCKETED TO RIGHT HAND
        Matrix.setIdentityM(mTmp, 0)
        Matrix.translateM(mTmp, 0, 0.03f, -0.27f, 0.04f - recoilKick * 0.085f)
        Matrix.rotateM(mTmp, 0, 92f + recoilKick * 13f - reloadPitch, 1f, 0f, 0f)
        Matrix.rotateM(mTmp, 0, -10f + sprintLowReady * 0.55f, 0f, 1f, 0f)
        Matrix.rotateM(mTmp, 0, reloadRoll, 0f, 0f, 1f)
        Matrix.multiplyMM(mWeapon, 0, mLowerR, 0, mTmp, 0)
        drawPart(weapon.meshId, wpTex, matWeapon, mWeapon, vpMatrix, 0f)

        // =========================================================================
        // 6. ANALYTIC 2-BONE IK FOR LEFT SUPPORT ARM (LOCKED ON WEAPON HANDGUARD!)
        // =========================================================================
        // Target in Torso-local coordinates: firearm foregrip during combat, or chest mag pouch during reload!
        val gripFwd = when (weapon) {
            WeaponType.ASSAULT_RIFLE -> 0.52f
            WeaponType.SHOTGUN -> 0.50f
            WeaponType.PISTOL -> 0.34f
        }
        val baseGripX = -0.04f - adsBlend * 0.05f
        val baseGripY = (0.37f + sin(Math.toRadians(aimPitchDeg.toDouble())).toFloat() * 0.24f - sprintLowReady * 0.006f)
            .coerceIn(0.14f, 0.62f)
        val baseGripZ = gripFwd - recoilKick * 0.065f - adsBlend * 0.05f

        // 3-Stage Reload IK Target Choreography (0..0.32 drop mag -> 0.32..0.72 grab chest pouch -> 0.72..1.0 slap & bolt rack)
        val targetX: Float
        val targetY: Float
        val targetZ: Float
        if (reloadProgress <= 0.001f) {
            targetX = baseGripX
            targetY = baseGripY
            targetZ = baseGripZ
        } else if (reloadProgress < 0.35f) {
            val t = smoothstep(reloadProgress / 0.35f)
            targetX = lerp(baseGripX, 0.02f, t)
            targetY = lerp(baseGripY, 0.22f, t)
            targetZ = lerp(baseGripZ, 0.28f, t)
        } else if (reloadProgress < 0.72f) {
            val t = smoothstep((reloadProgress - 0.35f) / 0.37f)
            // Reach down to chest vest mag pouch, then drive fresh mag UP into receiver!
            val pouchArc = sin(t * PI.toFloat())
            targetX = lerp(0.02f, 0.14f, pouchArc)
            targetY = lerp(0.22f, 0.34f, t) - pouchArc * 0.14f
            targetZ = lerp(0.28f, 0.34f, t) - pouchArc * 0.15f
        } else {
            val t = smoothstep((reloadProgress - 0.72f) / 0.28f)
            // Pull back bolt/charging handle then return cleanly to foregrip
            val boltPull = sin(t * PI.toFloat())
            targetX = lerp(0.01f, baseGripX, t)
            targetY = lerp(0.36f, baseGripY, t) + boltPull * 0.03f
            targetZ = lerp(0.34f, baseGripZ, t) - boltPull * 0.11f
        }

        // Solve Left Shoulder -> Elbow -> Wrist 2-Bone IK (shoulder anchor at +0.225, +0.455, +0.03 in torso space)
        solveTwoBoneArmIK(
            dx = targetX - 0.225f,
            dy = targetY - 0.455f,
            dz = targetZ - 0.03f,
            upperLen = 0.29f,
            lowerLen = 0.28f,
            outAngles = armIkOut
        )
        Matrix.setIdentityM(mTmp, 0)
        Matrix.translateM(mTmp, 0, 0.225f, 0.455f, 0.03f)
        Matrix.rotateM(mTmp, 0, armIkOut[1], 0f, 1f, 0f)
        Matrix.rotateM(mTmp, 0, armIkOut[0], 1f, 0f, 0f)
        Matrix.rotateM(mTmp, 0, -14f, 0f, 0f, 1f) // natural elbow tuck
        Matrix.multiplyMM(mUpperL, 0, mTorso, 0, mTmp, 0)
        drawPart(MeshId.OP_UPPER_ARM, opTex, matUniform, mUpperL, vpMatrix, hitFlash)

        Matrix.setIdentityM(mTmp, 0)
        Matrix.translateM(mTmp, 0, 0f, -0.29f, 0f)
        Matrix.rotateM(mTmp, 0, armIkOut[2], 1f, 0f, 0f)
        Matrix.multiplyMM(mLowerL, 0, mUpperL, 0, mTmp, 0)
        drawPart(MeshId.OP_FOREARM_HAND, gearTex, matTacticalGear, mLowerL, vpMatrix, hitFlash)
    }

    /**
     * Solves and draws one full 3-segment leg (Thigh -> Shin+KneePad -> Articulated Boot)
     * via Analytic 2-Bone Foot IK with 8-way directional stride, grounded stance, and heel-to-toe ankle roll.
     */
    private fun drawIkLeg(
        isLeft: Boolean,
        hipLocalX: Float,
        pelvisHeight: Float,
        phase: Float,
        localMoveFwd: Float,
        localMoveRight: Float,
        moveAmt: Float,
        sprintAmt: Float,
        crouchBlend: Float,
        turnPivotPulse: Float,
        opTex: Int,
        gearTex: Int,
        hitFlash: Float,
        vpMatrix: FloatArray
    ) {
        // Normalize phase into [0, 2*PI) where [0, PI) = SWING (foot in air), [PI, 2*PI) = STANCE (planted on road)
        val twoPi = (2.0 * PI).toFloat()
        var p = phase % twoPi
        if (p < 0f) p += twoPi
        val inSwing = p < PI.toFloat()

        // Base combat stance offset (left foot slightly forward in weaver stance, wider when crouched!)
        val stanceZ = (if (isLeft) 0.11f else -0.10f) * (1f + crouchBlend * 0.75f)
        val stanceX = hipLocalX * (1.06f + crouchBlend * 0.25f)

        // Stride horizontal amplitude scaled by speed & crouch
        val strideLen = (0.34f + sprintAmt * 0.24f) * (1f - crouchBlend * 0.32f)
        val strafeLen = 0.24f * (1f - crouchBlend * 0.22f)
        val liftHeight = (0.11f + sprintAmt * 0.13f) * (1f - crouchBlend * 0.35f) * moveAmt +
            (if (isLeft) turnPivotPulse * 0.08f else 0f)

        val cycleProgress: Float // -1 (rear toe-off) .. +1 (front heel-strike)
        val footLiftY: Float
        val anklePitchDeg: Float

        if (moveAmt < 0.04f && turnPivotPulse < 0.05f) {
            // Planted combat idle / deep tactical crouch (rear heel slightly lifted when crouching!)
            cycleProgress = 0f
            footLiftY = 0f
            anklePitchDeg = if (!isLeft && crouchBlend > 0.15f) crouchBlend * 22f else 0f
        } else if (inSwing) {
            // SWING PHASE: foot sweeps smoothly forward along velocity vector in natural parabolic arc
            val u = p / PI.toFloat() // 0..1
            val s = smoothstep(u)
            cycleProgress = -1f + 2f * s
            footLiftY = sin(u * PI.toFloat()) * liftHeight
            // Dorsiflexion before heel-strike at end of swing, plantarflexion at push-off start
            anklePitchDeg = lerp(24f, -17f, s) * moveAmt
        } else {
            // STANCE PHASE: foot planted firmly on asphalt, translating linearly backward (zero sliding!)
            val u = (p - PI.toFloat()) / PI.toFloat() // 0..1
            cycleProgress = 1f - 2f * u
            footLiftY = 0f
            // Heel-strike (-15°) -> Flat mid-stance (0°) -> Toe-off push (+24°)
            anklePitchDeg = if (u < 0.22f) {
                lerp(-15f, 0f, u / 0.22f) * moveAmt
            } else if (u < 0.72f) {
                0f
            } else {
                lerp(0f, 24f, (u - 0.72f) / 0.28f) * moveAmt
            }
        }

        // Foot ankle target position in Body-Root space (y = 0.105 puts boot lugged outsole flush on road Y=0!)
        val footX = stanceX + cycleProgress * localMoveRight * strafeLen
        val footY = 0.105f + footLiftY
        val footZ = stanceZ + cycleProgress * localMoveFwd * strideLen

        // Hip joint in Body-Root space
        val hipY = pelvisHeight - 0.045f
        val hipZ = -crouchBlend * 0.05f

        // Solve Analytic 2-Bone IK from Hip -> Ankle (L1=0.42 Thigh, L2=0.39 Shin)
        solveTwoBoneLegIK(
            dx = footX - hipLocalX,
            dy = footY - hipY,
            dz = footZ - hipZ,
            thighLen = 0.42f,
            shinLen = 0.39f,
            outAngles = legIkOut
        )

        val hipPitch = legIkOut[0]
        val hipRoll = legIkOut[1]
        val kneeFlex = legIkOut[2] // positive X bends shin backward naturally!

        val thighM = if (isLeft) mThighL else mThighR
        val shinM = if (isLeft) mShinL else mShinR
        val bootM = if (isLeft) mBootL else mBootR

        // THIGH
        Matrix.setIdentityM(mTmp, 0)
        Matrix.translateM(mTmp, 0, hipLocalX, hipY, hipZ)
        Matrix.rotateM(mTmp, 0, hipRoll, 0f, 0f, 1f)
        Matrix.rotateM(mTmp, 0, hipPitch, 1f, 0f, 0f)
        Matrix.multiplyMM(thighM, 0, mRoot, 0, mTmp, 0)
        drawPart(MeshId.OP_THIGH, opTex, matUniform, thighM, vpMatrix, hitFlash)

        // SHIN + BALLISTIC KNEE PAD
        Matrix.setIdentityM(mTmp, 0)
        Matrix.translateM(mTmp, 0, 0f, -0.42f, 0f)
        Matrix.rotateM(mTmp, 0, kneeFlex, 1f, 0f, 0f)
        Matrix.multiplyMM(shinM, 0, thighM, 0, mTmp, 0)
        drawPart(MeshId.OP_SHIN, gearTex, matTacticalGear, shinM, vpMatrix, hitFlash)

        // ARTICULATED TACTICAL BOOT (counter-rotates shin pitch to stay flat on road + adds heel/toe roll!)
        val keepWorldLevelPitch = -(hipPitch + kneeFlex) + anklePitchDeg
        Matrix.setIdentityM(mTmp, 0)
        Matrix.translateM(mTmp, 0, 0f, -0.39f, 0f)
        Matrix.rotateM(mTmp, 0, keepWorldLevelPitch, 1f, 0f, 0f)
        Matrix.rotateM(mTmp, 0, -hipRoll, 0f, 0f, 1f)
        Matrix.multiplyMM(bootM, 0, shinM, 0, mTmp, 0)
        drawPart(MeshId.OP_BOOT_FOOT, gearTex, matTacticalGear, bootM, vpMatrix, hitFlash)
    }

    /**
     * Exact Law-of-Cosines 2-Bone Leg IK Solver (zero allocations).
     * Coordinate system: +Y up, +Z forward, legs extend downward along -Y;
     * positive X-rotation swings leg BACKWARD (so hip flexion forward = negative X, knee bend backward = positive X).
     */
    private fun solveTwoBoneLegIK(
        dx: Float, dy: Float, dz: Float,
        thighLen: Float, shinLen: Float,
        outAngles: FloatArray
    ) {
        val dist = sqrt(dx * dx + dy * dy + dz * dz).coerceIn(0.18f, thighLen + shinLen - 0.008f)
        val cosKnee = ((thighLen * thighLen + shinLen * shinLen - dist * dist) / (2f * thighLen * shinLen))
            .coerceIn(-0.995f, 0.995f)
        val kneeInteriorRad = acos(cosKnee)
        val kneeFlexDeg = ((PI.toFloat() - kneeInteriorRad) * RAD_TO_DEG).coerceIn(4f, 138f)

        val cosAlpha = ((thighLen * thighLen + dist * dist - shinLen * shinLen) / (2f * thighLen * dist))
            .coerceIn(-0.995f, 0.995f)
        val alphaDeg = acos(cosAlpha) * RAD_TO_DEG

        // Angle from straight down (-Y) toward +Z forward
        val targetPitchDeg = atan2(dz, -dy) * RAD_TO_DEG
        // Forward swing is negative X-rotation in our right-handed OpenGL frame
        val hipPitchDeg = -(targetPitchDeg + alphaDeg)
        val hipRollDeg = (atan2(dx, -dy) * RAD_TO_DEG).coerceIn(-28f, 28f)

        outAngles[0] = hipPitchDeg
        outAngles[1] = hipRollDeg
        outAngles[2] = kneeFlexDeg
    }

    /**
     * Exact Law-of-Cosines 2-Bone Support-Arm IK Solver for Left Hand -> Firearm Foregrip / Mag Pouch.
     */
    private fun solveTwoBoneArmIK(
        dx: Float, dy: Float, dz: Float,
        upperLen: Float, lowerLen: Float,
        outAngles: FloatArray
    ) {
        val dist = sqrt(dx * dx + dy * dy + dz * dz).coerceIn(0.14f, upperLen + lowerLen - 0.008f)
        val cosElbow = ((upperLen * upperLen + lowerLen * lowerLen - dist * dist) / (2f * upperLen * lowerLen))
            .coerceIn(-0.995f, 0.995f)
        // Human elbow bends FORWARD/UPWARD (negative X rotation from hanging -Y)
        val elbowBendDeg = -((PI.toFloat() - acos(cosElbow)) * RAD_TO_DEG).coerceIn(8f, 135f)

        val cosAlpha = ((upperLen * upperLen + dist * dist - lowerLen * lowerLen) / (2f * upperLen * dist))
            .coerceIn(-0.995f, 0.995f)
        val alphaDeg = acos(cosAlpha) * RAD_TO_DEG

        val horiz = sqrt(dx * dx + dz * dz).coerceAtLeast(0.001f)
        val yawDeg = atan2(dx, dz) * RAD_TO_DEG
        val pitchFromDown = atan2(horiz, -dy) * RAD_TO_DEG
        val shoulderPitchDeg = -(pitchFromDown - alphaDeg)

        outAngles[0] = shoulderPitchDeg
        outAngles[1] = yawDeg
        outAngles[2] = elbowBendDeg
    }

    /**
     * Renders realistic 1st-Person (FPS) Viewmodel with camera-turn Weapon Sway,
     * tactical crouch cant, tension breathing, stride figure-8 bob, and 3-stage reload choreography!
     */
    fun drawFpsViewmodel(
        weapon: WeaponType,
        speedRatio: Float,
        stridePhase: Float,
        idleTime: Float,
        crouchBlend: Float,
        breathTension: Float,
        lookDeltaYaw: Float,
        lookDeltaPitch: Float,
        adsBlend: Float,
        recoilKick: Float,
        reloadProgress: Float,
        fpsProjMatrix: FloatArray
    ) {
        val gearTex = textures.getTextureId(TextureId.TACTICAL_GEAR)
        val wpTex = textures.getTextureId(TextureId.WEAPON_GUNMETAL)

        // Realistic figure-8 stride bob (tighter in ADS and crouch)
        val bobScale = (1f - adsBlend * 0.76f) * (1f - crouchBlend * 0.30f)
        val bobX = cos(stridePhase) * 0.019f * speedRatio * bobScale
        val bobY = abs(sin(stridePhase)) * 0.017f * speedRatio * bobScale

        // Organic tension breathing sway
        val breathFreq = 2.0f + breathTension * 2.2f
        val swayY = sin(idleTime * breathFreq) * (0.0045f + breathTension * 0.004f) * (1f - adsBlend * 0.65f)
        val swayX = cos(idleTime * breathFreq * 0.5f) * 0.0025f * (1f - adsBlend * 0.65f)

        // Camera-turn Weapon Inertia Lag (weapon trails smoothly behind rapid drags like TLOU/COD!)
        val turnLagScale = 1f - adsBlend * 0.62f
        val lagX = (-lookDeltaYaw * 0.00028f * turnLagScale).coerceIn(-0.045f, 0.045f)
        val lagY = (-lookDeltaPitch * 0.00024f * turnLagScale).coerceIn(-0.035f, 0.035f)
        val lagRoll = (lookDeltaYaw * 0.045f * turnLagScale).coerceIn(-8f, 8f)

        val reloadCurve = evaluateReloadCurves(reloadProgress)
        // Subtle bolt-rack jolt during stage 3 of reload
        val boltJolt = if (reloadProgress > 0.72f) sin(((reloadProgress - 0.72f) / 0.28f) * PI.toFloat()) else 0f

        val hipX = 0.205f - crouchBlend * 0.025f
        val hipY = -0.205f + crouchBlend * 0.015f
        val hipZ = -0.435f
        val adsX = 0.0f
        val adsY = if (weapon == WeaponType.PISTOL) -0.112f else -0.132f
        val adsZ = -0.335f

        val wx = lerp(hipX, adsX, adsBlend) + bobX + swayX + lagX
        val wy = lerp(hipY, adsY, adsBlend) - bobY + swayY + lagY - reloadCurve * 0.11f
        val wz = lerp(hipZ, adsZ, adsBlend) + recoilKick * 0.075f + boltJolt * 0.025f

        val crouchCantRoll = crouchBlend * 9.5f * (1f - adsBlend * 0.8f)

        Matrix.setIdentityM(mWeapon, 0)
        Matrix.translateM(mWeapon, 0, wx, wy, wz)
        Matrix.rotateM(mWeapon, 0, 180f, 0f, 1f, 0f)
        Matrix.rotateM(mWeapon, 0, -recoilKick * 9.5f - reloadCurve * 18f, 1f, 0f, 0f)
        Matrix.rotateM(mWeapon, 0, reloadCurve * 36f + crouchCantRoll + lagRoll, 0f, 0f, 1f)
        drawPartViewSpace(weapon.meshId, wpTex, matWeapon, mWeapon, fpsProjMatrix)

        // Right gloved forearm holding pistol grip (uses crisp Nano Banana glove/gear texture!)
        Matrix.setIdentityM(mTmp, 0)
        Matrix.translateM(mTmp, 0, -0.02f, -0.08f, -0.02f)
        Matrix.rotateM(mTmp, 0, -78f, 1f, 0f, 0f)
        Matrix.rotateM(mTmp, 0, 14f, 0f, 0f, 1f)
        Matrix.multiplyMM(mLowerR, 0, mWeapon, 0, mTmp, 0)
        drawPartViewSpace(MeshId.OP_FOREARM_HAND, gearTex, matTacticalGear, mLowerR, fpsProjMatrix)

        // Left gloved support forearm: 3-stage reload motion (drop mag -> slap new mag -> rack charging handle!)
        val foreZ = if (weapon == WeaponType.PISTOL) 0.05f else 0.34f
        var lOffX = 0.06f
        var lOffY = -0.07f
        var lOffZ = foreZ
        if (reloadProgress > 0.001f) {
            when {
                reloadProgress < 0.35f -> {
                    val t = smoothstep(reloadProgress / 0.35f)
                    lOffX += t * 0.06f; lOffY -= t * 0.18f; lOffZ -= t * 0.14f
                }
                reloadProgress < 0.72f -> {
                    val t = smoothstep((reloadProgress - 0.35f) / 0.37f)
                    val dip = sin(t * PI.toFloat())
                    lOffX += (1f - t) * 0.06f
                    lOffY -= (1f - t) * 0.18f + dip * 0.08f
                    lOffZ -= (1f - t * 0.5f) * 0.14f
                }
                else -> {
                    val t = smoothstep((reloadProgress - 0.72f) / 0.28f)
                    val rack = sin(t * PI.toFloat())
                    lOffY += rack * 0.04f
                    lOffZ -= rack * 0.16f
                }
            }
        }
        Matrix.setIdentityM(mTmp, 0)
        Matrix.translateM(mTmp, 0, lOffX, lOffY, lOffZ)
        Matrix.rotateM(mTmp, 0, -70f, 1f, 0f, 0f)
        Matrix.rotateM(mTmp, 0, -28f, 0f, 0f, 1f)
        Matrix.multiplyMM(mLowerL, 0, mWeapon, 0, mTmp, 0)
        drawPartViewSpace(MeshId.OP_FOREARM_HAND, gearTex, matTacticalGear, mLowerL, fpsProjMatrix)
    }

    /**
     * TLOU-Style Articulated Zombie Renderer with:
     * - Asymmetrical shambling/sprinting gait
     * - Localized ballistic hit-flinch (torso twist on shoulder hit, violent cranial snap-back on headshot!)
     * - Realistic 3-phase physical collapse/fall animation onto the wet asphalt road before despawning!
     */
    fun drawArticulatedZombie(
        x: Float,
        z: Float,
        facingDeg: Float,
        animPhase: Float,
        isRunner: Boolean,
        scale: Float,
        hitFlinch: Float,       // 0..1 ballistic stagger impulse
        hitZone: Int,           // 0 = center torso, 1 = headshot, 2 = left shoulder, 3 = right shoulder
        isDying: Boolean,
        deathProgress: Float,   // 0..1 collapse onto asphalt
        deathStyle: Int,        // 0 = ballistic backward fall (headshot/shotgun), 1 = kneel-and-faceplant
        hitFlash: Float,
        material: StandardMaterial3D,
        vpMatrix: FloatArray
    ) {
        val tex = textures.getTextureId(material.texture)
        val sSin = sin(animPhase)
        val sCos = cos(animPhase)
        val aliveFactor = if (isDying) (1f - (deathProgress * 2.5f).coerceIn(0f, 1f)) else 1f
        val bounce = abs(sSin) * (if (isRunner) 0.085f else 0.045f) * aliveFactor
        val legAmp = (if (isRunner) 42f else 24f) * aliveFactor

        // Compute realistic multi-stage fall transform when dying!
        var rootY = 0.78f * scale + bounce
        var fallPitch = 0f
        var fallRoll = 0f
        var kneeBuckle = 0f

        if (isDying) {
            val dp = deathProgress.coerceIn(0f, 1f)
            if (deathStyle == 0) {
                // Ballistic backward collapse (violent initial whip -> floor impact with subtle bounce settle)
                val fallCurve = smoothstep((dp / 0.68f).coerceIn(0f, 1f))
                val floorBounce = if (dp > 0.64f) sin(((dp - 0.64f) / 0.36f) * PI.toFloat()) * 0.055f * (1f - dp) else 0f
                rootY = lerp(0.78f * scale, 0.14f * scale, fallCurve) + floorBounce
                fallPitch = -88f * fallCurve
                fallRoll = 14f * fallCurve
                kneeBuckle = 35f * fallCurve
            } else {
                // Two-stage TLOU kneel-and-collapse (0..0.40 drop to knees -> 0.40..0.85 pitch forward onto asphalt)
                val kneelT = smoothstep((dp / 0.40f).coerceIn(0f, 1f))
                val flopT = smoothstep(((dp - 0.38f) / 0.48f).coerceIn(0f, 1f))
                rootY = lerp(0.78f * scale, 0.42f * scale, kneelT)
                rootY = lerp(rootY, 0.13f * scale, flopT)
                fallPitch = lerp(18f * kneelT, 86f, flopT)
                fallRoll = -16f * flopT
                kneeBuckle = 78f * kneelT
            }
        }

        // Localized hit-flinch angles
        val torsoFlinchPitch = if (hitZone == 1) -hitFlinch * 14f else -hitFlinch * 26f
        val torsoFlinchYaw = when (hitZone) {
            2 -> -hitFlinch * 28f
            3 -> hitFlinch * 28f
            else -> 0f
        }
        val headSnapPitch = if (hitZone == 1) -hitFlinch * 50f else -hitFlinch * 18f

        Matrix.setIdentityM(mRoot, 0)
        Matrix.translateM(mRoot, 0, x, rootY, z)
        Matrix.rotateM(mRoot, 0, facingDeg, 0f, 1f, 0f)
        if (fallPitch != 0f) Matrix.rotateM(mRoot, 0, fallPitch, 1f, 0f, 0f)
        if (fallRoll != 0f) Matrix.rotateM(mRoot, 0, fallRoll, 0f, 0f, 1f)
        if (scale != 1f) Matrix.scaleM(mRoot, 0, scale, scale, scale)

        // TORSO (asymmetrical shambling sway + localized hit flinch)
        val asymTilt = if (isRunner) 24f else 14f
        Matrix.setIdentityM(mTmp, 0)
        Matrix.rotateM(mTmp, 0, asymTilt * aliveFactor + torsoFlinchPitch, 1f, 0f, 0f)
        Matrix.rotateM(mTmp, 0, torsoFlinchYaw, 0f, 1f, 0f)
        Matrix.rotateM(mTmp, 0, (sCos * 7.5f + if (!isRunner) 5f else 0f) * aliveFactor, 0f, 0f, 1f)
        Matrix.multiplyMM(mTorso, 0, mRoot, 0, mTmp, 0)
        drawPart(MeshId.Z_TORSO, tex, material, mTorso, vpMatrix, hitFlash)

        // HEAD (violent headshot snap-back + erratic infected twitch)
        Matrix.setIdentityM(mTmp, 0)
        Matrix.translateM(mTmp, 0, 0f, 0.52f, 0.04f)
        Matrix.rotateM(mTmp, 0, headSnapPitch, 1f, 0f, 0f)
        Matrix.rotateM(mTmp, 0, sSin * 11f * aliveFactor + hitFlinch * 14f, 0f, 0f, 1f)
        Matrix.multiplyMM(mHead, 0, mTorso, 0, mTmp, 0)
        drawPart(MeshId.Z_HEAD, tex, material, mHead, vpMatrix, hitFlash)

        // ARMS (reaching forward when alive, flung wide when shot/collapsing)
        val armSplay = if (isDying) deathProgress * 46f else hitFlinch * 24f
        Matrix.setIdentityM(mTmp, 0)
        Matrix.translateM(mTmp, 0, 0.25f, 0.44f, 0.04f)
        Matrix.rotateM(mTmp, 0, (-76f + sSin * 18f) * aliveFactor - hitFlinch * 18f, 1f, 0f, 0f)
        Matrix.rotateM(mTmp, 0, -armSplay, 0f, 0f, 1f)
        Matrix.multiplyMM(mUpperL, 0, mTorso, 0, mTmp, 0)
        drawPart(MeshId.Z_LIMB, tex, material, mUpperL, vpMatrix, hitFlash)

        Matrix.setIdentityM(mTmp, 0)
        Matrix.translateM(mTmp, 0, -0.25f, 0.44f, 0.04f)
        Matrix.rotateM(mTmp, 0, (-70f - sSin * 18f) * aliveFactor - hitFlinch * 18f, 1f, 0f, 0f)
        Matrix.rotateM(mTmp, 0, armSplay, 0f, 0f, 1f)
        Matrix.multiplyMM(mUpperR, 0, mTorso, 0, mTmp, 0)
        drawPart(MeshId.Z_LIMB, tex, material, mUpperR, vpMatrix, hitFlash)

        // LEGS (with asymmetrical limp on walkers & knee buckle during death collapse!)
        Matrix.setIdentityM(mTmp, 0)
        Matrix.translateM(mTmp, 0, 0.12f, 0.02f, 0f)
        Matrix.rotateM(mTmp, 0, -sSin * legAmp + kneeBuckle * 0.65f, 1f, 0f, 0f)
        Matrix.scaleM(mTmp, 0, 1.05f, 1.85f, 1.05f)
        Matrix.multiplyMM(mThighL, 0, mRoot, 0, mTmp, 0)
        drawPart(MeshId.Z_LIMB, tex, material, mThighL, vpMatrix, hitFlash)

        Matrix.setIdentityM(mTmp, 0)
        Matrix.translateM(mTmp, 0, -0.12f, 0.02f, 0f)
        Matrix.rotateM(mTmp, 0, sSin * legAmp * (if (isRunner) 1f else 0.78f) + kneeBuckle * 0.55f, 1f, 0f, 0f)
        Matrix.scaleM(mTmp, 0, 1.05f, 1.85f, 1.05f)
        Matrix.multiplyMM(mThighR, 0, mRoot, 0, mTmp, 0)
        drawPart(MeshId.Z_LIMB, tex, material, mThighR, vpMatrix, hitFlash)
    }

    private fun evaluateReloadCurves(progress: Float): Float {
        if (progress <= 0f || progress >= 1f) return 0f
        // Smooth attack & settle envelope for weapon cant during 3-stage reload
        return when {
            progress < 0.16f -> smoothstep(progress / 0.16f)
            progress < 0.82f -> 1f
            else -> 1f - smoothstep((progress - 0.82f) / 0.18f)
        }
    }

    private fun smoothstep(t: Float): Float {
        val c = t.coerceIn(0f, 1f)
        return c * c * (3f - 2f * c)
    }

    private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t

    private fun drawPart(
        meshId: MeshId,
        texId: Int,
        mat: StandardMaterial3D,
        model: FloatArray,
        vpMatrix: FloatArray,
        hitFlash: Float
    ) {
        Matrix.multiplyMM(mvp, 0, vpMatrix, 0, model, 0)
        shader.drawMesh(meshLoader.getMesh(meshId), texId, mat, model, mvp, hitFlash)
    }

    private fun drawPartViewSpace(
        meshId: MeshId,
        texId: Int,
        mat: StandardMaterial3D,
        viewModel: FloatArray,
        projMatrix: FloatArray
    ) {
        Matrix.multiplyMM(mvp, 0, projMatrix, 0, viewModel, 0)
        shader.drawMesh(meshLoader.getMesh(meshId), texId, mat, viewModel, mvp, 0f)
    }

    companion object {
        private const val RAD_TO_DEG = (180.0 / PI).toFloat()
    }
}
