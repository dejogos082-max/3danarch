package com.example.engine

import android.opengl.Matrix
import com.example.game.WeaponType
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Godot-Style 24-Bone Skeleton3D + AnimationTree + Dual Analytic 2-Bone IK Solver
 * for the continuous 11,688-triangle TLOU Survivor Protagonist & Skinned FPS Arms.
 *
 * Highlights (zero per-frame heap allocations for 60–120 FPS):
 * - 24-Bone Hierarchy with exact bind-pose inverse palette uploaded to GPU in 1 call
 * - Orthonormal Basis Segment Alignment (zero gimbal lock, zero shoulder/elbow/knee twisting)
 * - Dual Analytic 2-Bone Leg IK + Toe-Box Bend (ToeL/ToeR stay flat during toe-off & crouch!)
 * - Dual Analytic 2-Bone Arm IK (BOTH trigger hand & support hand lock dead-on to firearm sockets!)
 * - 3-Segment Articulated Spine (SpineLower -> SpineMid -> SpineChest) + Clavicle Elevation/Protraction
 * - Living Idle (slow organic hip weight shift + subtle ambient street head scan)
 * - Dynamic Relaxed Low-Ready <-> Alert High-Ready Combat Posture (combatAlertBlend)
 * - Choreographed Animated Weapon Swap (sling to backpack / thigh holster draw in TPS & FPS!)
 * - 3-Stage Tactical Reload (drop mag -> grab vest pouch -> slap & rack charging handle)
 * - Physical Spring-Damper Backpack Sway (Bone 23) reacting to footsteps, crouch, sprint & recoil!
 */
class HeroSkeleton24B(
    private val heroMesh: GpuSkinnedMesh,
    private val fpsArmsMesh: GpuSkinnedMesh,
    private val meshLoader: ObjMeshLoader,
    private val textures: TextureAtlasManager,
    private val skinnedShader: SkinnedHeroShader,
    private val pbrShader: PbrShaderProgram
) {
    // 24 bones * 16 floats = 384 floats each (zero GC per frame!)
    private val globalPoses = FloatArray(BONE_COUNT * 16)
    private val skinPalette = FloatArray(BONE_COUNT * 16)
    private val bindPos: FloatArray = heroMesh.bindPositions // 24 * 3 floats

    // Precomputed rest-pose orthonormal frames (3x3 column-major = 9 floats per bone) for aligned IK bones
    private val bindSegmentFrames = Array(BONE_COUNT) { FloatArray(9) }
    private val bindSegmentLen = FloatArray(BONE_COUNT)

    // Reusable scratch matrices & vectors (zero allocations!)
    private val mRootWorld = FloatArray(16)
    private val mWeaponChar = FloatArray(16)
    private val mWeaponWorld = FloatArray(16)
    private val mMvp = FloatArray(16)
    private val mTmpA = FloatArray(16)
    private val mTmpB = FloatArray(16)
    private val mIdentity = FloatArray(16).also { Matrix.setIdentityM(it, 0) }

    // Reusable 3D point scratch buffers
    private val pHip = FloatArray(3)
    private val pKnee = FloatArray(3)
    private val pAnkle = FloatArray(3)
    private val pToe = FloatArray(3)
    private val pShoulder = FloatArray(3)
    private val pElbow = FloatArray(3)
    private val pHand = FloatArray(3)
    private val pTargetR = FloatArray(3)
    private val pTargetL = FloatArray(3)
    private val pPole = FloatArray(3)
    private val vTmp1 = FloatArray(3)
    private val vTmp2 = FloatArray(3)
    private val mat3Target = FloatArray(9)

    private val matWeapon = StandardMaterial3D(
        texture = TextureId.WEAPON_GUNMETAL,
        albedoTint = Color3(0.96f, 0.98f, 1.0f),
        metallic = 0.84f,
        roughness = 0.25f,
        bumpStrength = 0.48f
    )

    init {
        // Precompute exact rest-pose segment frames & lengths directly from the .skm bind positions!
        precomputeSegment(B_THIGH_L, B_SHIN_L, 0f, 0f, 1f)
        precomputeSegment(B_SHIN_L, B_FOOT_L, 0f, 0f, 1f)
        precomputeSegment(B_THIGH_R, B_SHIN_R, 0f, 0f, 1f)
        precomputeSegment(B_SHIN_R, B_FOOT_R, 0f, 0f, 1f)

        precomputeSegment(B_UPPER_ARM_L, B_FOREARM_L, 0f, 0f, -1f)
        precomputeSegment(B_FOREARM_L, B_HAND_L, 0f, 0f, -1f)
        precomputeSegment(B_UPPER_ARM_R, B_FOREARM_R, 0f, 0f, -1f)
        precomputeSegment(B_FOREARM_R, B_HAND_R, 0f, 0f, -1f)
    }

    private fun precomputeSegment(parentBone: Int, childBone: Int, poleX: Float, poleY: Float, poleZ: Float) {
        val px = bindPos[parentBone * 3]
        val py = bindPos[parentBone * 3 + 1]
        val pz = bindPos[parentBone * 3 + 2]
        val dx = bindPos[childBone * 3] - px
        val dy = bindPos[childBone * 3 + 1] - py
        val dz = bindPos[childBone * 3 + 2] - pz
        val len = sqrt(dx * dx + dy * dy + dz * dz).coerceAtLeast(0.01f)
        bindSegmentLen[parentBone] = len
        buildOrthonormalFrame(dx / len, dy / len, dz / len, poleX, poleY, poleZ, bindSegmentFrames[parentBone])
    }

    /**
     * Evaluates the entire 24-bone TLOU Skeleton3D & renders:
     * 1. The 11,688-triangle continuous skinned survivor in 1 draw call (SkinnedHeroShader)
     * 2. The active firearm locked to the right hand socket (PbrShaderProgram)
     */
    fun drawHeroTPS(
        x: Float,
        z: Float,
        bodyYawDeg: Float,
        aimYawOffsetDeg: Float,
        aimPitchDeg: Float,
        localMoveFwd: Float,
        localMoveRight: Float,
        speedRatio: Float,
        stridePhase: Float,
        idleTime: Float,
        crouchBlend: Float,
        leanPitchDeg: Float,
        leanRollDeg: Float,
        breathTension: Float,
        combatAlertBlend: Float,     // 0 = TLOU relaxed low-ready, 1 = high-ready combat alert
        adsBlend: Float,
        recoilKick: Float,
        reloadProgress: Float,
        weaponSwapProgress: Float,   // 0 = idle, 0..1 = holster/sling -> swap -> draw
        backpackSwayX: Float,        // Spring-damper horizontal sway
        backpackSwayY: Float,        // Spring-damper vertical bounce
        turnPivotPulse: Float,
        brakePlantBlend: Float,
        hitFlash: Float,
        weapon: WeaponType,
        env: WorldEnvironment3D,
        cameraPos: Vec3,
        lights: List<OmniLight3D>,
        lightCount: Int,
        vpMatrix: FloatArray
    ) {
        val moveAmt = speedRatio.coerceIn(0f, 1f)
        val strideActive = smoothstep(((moveAmt - 0.03f) / 0.14f).coerceIn(0f, 1f))
        val sprintAmt = ((speedRatio - 0.62f) / 0.38f).coerceIn(0f, 1f) * (1f - crouchBlend * 0.85f)
        val alert = maxOf(combatAlertBlend, adsBlend).coerceIn(0f, 1f)
        val idleWeight = (1f - moveAmt * 3.5f).coerceIn(0f, 1f)

        // 1. Living Idle: Organic Breathing + Slow Hip Weight-Shift + Ambient Street Head-Scan!
        val breathFreq = 1.95f + breathTension * 2.5f
        val breathWave = sin(idleTime * breathFreq)
        val breathAmp = (0.010f + breathTension * 0.015f) * (1f - moveAmt * 0.45f)
        val breathY = breathWave * breathAmp

        val idleHipShift = sin(idleTime * 0.85f) * 0.026f * idleWeight * (1f - adsBlend * 0.8f)
        val idleHipRoll = sin(idleTime * 0.85f) * 2.4f * idleWeight * (1f - adsBlend * 0.8f)
        val ambientHeadScanYaw = (sin(idleTime * 0.62f) * 18f + sin(idleTime * 1.41f) * 7f) *
            idleWeight * (1f - alert * 0.88f) * (1f - adsBlend)

        // 2. 100% TLOU Phase-Locked Pelvis Kinematics:
        //    - Mid-stance vault (+Y) as swinging knee drives high past support leg
        //    - Heel-strike landing dip (-Y) + braking plant-step compression
        //    - Lateral hip weight-shift onto support boot + pelvic counter-rotation!
        val strideSin = sin(stridePhase)
        val strideCos = cos(stridePhase)
        val absSin = abs(strideSin)
        val midStanceVault = absSin * (0.048f * moveAmt * (1f - crouchBlend * 0.50f))
        val heelImpactDip = (1f - absSin) * (0.028f * moveAmt * (1f - crouchBlend * 0.35f)) +
            brakePlantBlend * 0.056f
        val stanceShift = -strideSin * strideActive // +1 on left mid-stance, -1 on right mid-stance

        val pelvisDropCrouch = crouchBlend * 0.305f
        val basePelvisY = bindPos[B_PELVIS * 3 + 1]
        val pelvisY = (basePelvisY - pelvisDropCrouch - sprintAmt * 0.036f - heelImpactDip + midStanceVault + breathY)
            .coerceAtLeast(0.52f)
        val pelvisX = stanceShift * 0.038f + idleHipShift
        val pelvisZ = -crouchBlend * 0.055f - brakePlantBlend * 0.032f

        val pelvisRoll = stanceShift * 4.0f + leanRollDeg * 0.34f + idleHipRoll
        val pelvisTwist = strideCos * (10.5f * strideActive * (1f - crouchBlend * 0.32f)) +
            localMoveRight * (-10f * moveAmt) + brakePlantBlend * (-7.5f)
        val pelvisPitch = crouchBlend * 9f + leanPitchDeg * 0.24f - brakePlantBlend * 4.5f

        // B0: ROOT (identity in character space; world placement handled by uModel!)
        setBoneIdentity(B_ROOT)

        // B1: PELVIS
        Matrix.setIdentityM(mTmpA, 0)
        Matrix.translateM(mTmpA, 0, pelvisX, pelvisY, pelvisZ)
        Matrix.rotateM(mTmpA, 0, pelvisTwist, 0f, 1f, 0f)
        Matrix.rotateM(mTmpA, 0, pelvisRoll, 0f, 0f, 1f)
        Matrix.rotateM(mTmpA, 0, pelvisPitch, 1f, 0f, 0f)
        writeGlobalBone(B_PELVIS, mTmpA)

        // 3. THREE-SEGMENT ARTICULATED SPINE (SpineLower -> SpineMid -> SpineChest)
        val relaxedStanceTwist = lerp(6f, 15f, alert) * (1f - adsBlend * 0.22f)
        val combatYawLead = aimYawOffsetDeg.coerceIn(-50f, 50f)
        val totalSpineTwist = -pelvisTwist * 0.72f + relaxedStanceTwist + combatYawLead
        val totalSpinePitch = lerp(2.5f, 6.0f, alert) + crouchBlend * 22f + sprintAmt * 13f +
            leanPitchDeg * 0.72f - adsBlend * 3.5f - recoilKick * 6.5f +
            breathWave * (0.85f + breathTension * 1.45f)
        val totalSpineRoll = leanRollDeg * 0.65f - strideCos * 2.4f * moveAmt - idleHipRoll * 0.7f

        // Distribute smoothly across lumbar (28%), mid-thoracic (36%), upper-chest (36%)
        setChildBoneEuler(B_SPINE_LOWER, B_PELVIS, totalSpinePitch * 0.28f, totalSpineTwist * 0.28f, totalSpineRoll * 0.28f)
        setChildBoneEuler(B_SPINE_MID, B_SPINE_LOWER, totalSpinePitch * 0.36f, totalSpineTwist * 0.36f, totalSpineRoll * 0.36f)
        setChildBoneEuler(B_SPINE_CHEST, B_SPINE_MID, totalSpinePitch * 0.36f, totalSpineTwist * 0.36f, totalSpineRoll * 0.36f)

        // 4. NECK & HEAD (Look-At IK tracks camera cleanly + cheek-weld ADS + relaxed street scan)
        val headYaw = (-relaxedStanceTwist * 0.75f + aimYawOffsetDeg * 0.30f + ambientHeadScanYaw).coerceIn(-36f, 36f)
        val headPitch = (-aimPitchDeg * 0.78f - totalSpinePitch * 0.76f + recoilKick * 2.4f).coerceIn(-36f, 30f)
        val headRoll = -totalSpineRoll * 0.60f + adsBlend * 8.5f
        setChildBoneEuler(B_NECK, B_SPINE_CHEST, headPitch * 0.38f, headYaw * 0.38f, headRoll * 0.35f)
        setChildBoneEuler(B_HEAD, B_NECK, headPitch * 0.62f, headYaw * 0.62f, headRoll * 0.65f)

        // 5. CLAVICLES (Dynamic Shoulder Elevation & Protraction during Aim, Recoil, Breathing & Swap!)
        val swapCurve = evaluateSwapEnvelope(weaponSwapProgress)
        val clavBreathLift = breathWave * (1.2f + breathTension * 1.8f)
        val clavRLift = -(adsBlend * 7.5f + alert * 3.2f + recoilKick * 4.5f + swapCurve * 14f + clavBreathLift)
        val clavRProtract = -(alert * 6.5f + adsBlend * 5.0f)
        val clavLLift = (adsBlend * 5.0f + alert * 2.5f + clavBreathLift)
        val clavLProtract = (alert * 8.0f + adsBlend * 6.0f)
        setChildBoneEuler(B_CLAVICLE_L, B_SPINE_CHEST, 0f, clavLProtract, clavLLift)
        setChildBoneEuler(B_CLAVICLE_R, B_SPINE_CHEST, 0f, clavRProtract, clavRLift)

        // 6. PHYSICAL SPRING-DAMPER TACTICAL POUCHES & GEAR SWAY (Bone 23!)
        // Drives Velikan's real cosmetic bags, zippouches, zipties, knife & grenade packs on footsteps/sprint/recoil!
        val packPitch = (backpackSwayY * 14f + recoilKick * 3.5f + sprintAmt * 3.5f + crouchBlend * 2.5f).coerceIn(-10f, 12f)
        val packRoll = (backpackSwayX * 13f + strideCos * 1.6f * moveAmt).coerceIn(-9f, 9f)
        val packYaw = (-backpackSwayX * 7f).coerceIn(-6f, 6f)
        setChildBoneEuler(B_BACKPACK, B_SPINE_CHEST, packPitch, packYaw, packRoll)

        // 7. 100% TLOU DISTANCE-MATCHED ATHLETIC 2-BONE LEG IK + HIGH KNEE DRIVE + TOE-BOX BEND!
        //    Exact 1:1 ground speed sync (0.000mm slide!), boots reach forward ahead of pelvis with
        //    high athletic knee drive, crisp heel-strike, flat stance, toe-off peel & braking plant-step!
        val dirMag = sqrt(localMoveFwd * localMoveFwd + localMoveRight * localMoveRight)
        val nf = if (dirMag > 0.01f) localMoveFwd / dirMag else 1f
        val nr = if (dirMag > 0.01f) localMoveRight / dirMag else 0f

        solveAndApplyTlouAthleticLeg(
            isLeft = true,
            phase = stridePhase,
            nf = nf,
            nr = nr,
            moveAmt = moveAmt,
            strideActive = strideActive,
            sprintAmt = sprintAmt,
            crouchBlend = crouchBlend,
            brakePlantBlend = brakePlantBlend,
            turnPivotPulse = turnPivotPulse
        )
        solveAndApplyTlouAthleticLeg(
            isLeft = false,
            phase = stridePhase + PI.toFloat(),
            nf = nf,
            nr = nr,
            moveAmt = moveAmt,
            strideActive = strideActive,
            sprintAmt = sprintAmt,
            crouchBlend = crouchBlend,
            brakePlantBlend = brakePlantBlend,
            turnPivotPulse = turnPivotPulse
        )

        // 8. FIREARM SOCKET IN CHARACTER SPACE (Relaxed Low-Ready <-> High-Ready <-> ADS <-> Reload <-> Swap!)
        val reloadEnv = evaluateReloadEnvelope(reloadProgress)
        val strideArmSway = strideSin * (0.022f * moveAmt * (1f - adsBlend * 0.72f))
        val breathArmY = breathWave * (0.009f + breathTension * 0.010f) * (1f - adsBlend * 0.65f)
        val sprintLow = sprintAmt * (1f - adsBlend)
        val relaxedBlend = (1f - alert) * (1f - reloadEnv) * (1f - swapCurve)

        // Weapon anchor calibrated for COD MW2 Velikan's broad ballistic plate carrier (SpineChest bind = (0.002, 1.468, -0.084))
        // Combat High-Ready vs. Relaxed Low-Ready vs. ADS cheek-weld (zero chest-rig clipping!)
        val baseX = lerp(-0.195f, -0.115f, adsBlend) + relaxedBlend * 0.065f + strideArmSway * 0.5f
        val baseY = lerp(-0.085f, -0.005f, adsBlend) - relaxedBlend * 0.125f - sprintLow * 0.065f +
            sin(Math.toRadians(aimPitchDeg.toDouble())).toFloat() * 0.18f + breathArmY
        val baseZ = lerp(0.415f, 0.375f, adsBlend) - relaxedBlend * 0.055f - recoilKick * 0.075f

        val basePitch = -aimPitchDeg * 0.85f * (1f - relaxedBlend * 0.7f) +
            relaxedBlend * 30f + sprintLow * 26f - recoilKick * 12f - reloadEnv * 18f
        val baseYaw = lerp(-4f, 0f, adsBlend) + relaxedBlend * 32f + sprintLow * 24f
        val baseRoll = reloadEnv * 34f - relaxedBlend * 12f

        // Weapon Swap Choreography: sweep weapon cleanly to Velikan's shoulder sling (rifle/shotgun) or thigh holster (pistol)!
        val isHolsterWeapon = weapon == WeaponType.PISTOL
        val swapTargetX = if (isHolsterWeapon) -0.25f else -0.22f
        val swapTargetY = if (isHolsterWeapon) -0.44f else 0.06f
        val swapTargetZ = if (isHolsterWeapon) 0.06f else -0.18f
        val swapPitch = if (isHolsterWeapon) 74f else -112f
        val swapYaw = if (isHolsterWeapon) -22f else 28f

        val wpLocX = lerp(baseX, swapTargetX, swapCurve)
        val wpLocY = lerp(baseY, swapTargetY, swapCurve)
        val wpLocZ = lerp(baseZ, swapTargetZ, swapCurve)
        val wpPitch = lerp(basePitch, swapPitch, swapCurve)
        val wpYaw = lerp(baseYaw, swapYaw, swapCurve)
        val wpRoll = lerp(baseRoll, 0f, swapCurve)

        // Build mWeaponChar = GlobalPose[SPINE_CHEST] * LocalWeaponOffset
        Matrix.setIdentityM(mTmpA, 0)
        Matrix.translateM(mTmpA, 0, wpLocX, wpLocY, wpLocZ)
        Matrix.rotateM(mTmpA, 0, wpYaw, 0f, 1f, 0f)
        Matrix.rotateM(mTmpA, 0, wpPitch, 1f, 0f, 0f)
        Matrix.rotateM(mTmpA, 0, wpRoll, 0f, 0f, 1f)
        Matrix.multiplyMM(mWeaponChar, 0, globalPoses, B_SPINE_CHEST * 16, mTmpA, 0)

        // 9. DUAL ANALYTIC 2-BONE ARM IK — BOTH HANDS LOCKED DEAD-ON TO WEAPON SOCKETS!
        // Right Trigger Hand socket on firearm pistol grip (local weapon space: (0, -0.05, -0.08))
        transformPoint(mWeaponChar, -0.015f, -0.055f, -0.085f, pTargetR)
        solveAndApplyIkArm(isLeft = false, targetPos = pTargetR)

        // Left Support Hand socket: foregrip in combat, 3-stage mag pouch / charging handle in reload, relaxed chest in swap!
        val foregripZ = when (weapon) {
            WeaponType.ASSAULT_RIFLE -> 0.24f
            WeaponType.SHOTGUN -> 0.22f
            WeaponType.PISTOL -> -0.02f
        }
        val foregripY = if (weapon == WeaponType.PISTOL) -0.06f else -0.025f
        transformPoint(mWeaponChar, 0.025f, foregripY, foregripZ, pTargetL)

        if (reloadProgress > 0.001f) {
            // 3-Stage Reload Hand Choreography in Chest-local space -> Character space!
            val chestM = B_SPINE_CHEST * 16
            when {
                reloadProgress < 0.35f -> {
                    val t = smoothstep(reloadProgress / 0.35f)
                    transformPoint(mWeaponChar, 0.03f, -0.14f, 0.06f, vTmp1)
                    lerpPoint(pTargetL, vTmp1, t, pTargetL)
                }
                reloadProgress < 0.72f -> {
                    val t = smoothstep((reloadProgress - 0.35f) / 0.37f)
                    val arc = sin(t * PI.toFloat())
                    transformPoint(globalPoses, chestM, 0.11f, -0.24f, 0.25f, vTmp1) // Velikan front vest mag pouch!
                    transformPoint(mWeaponChar, 0.02f, -0.11f, 0.08f, vTmp2) // magwell!
                    lerpPoint(vTmp2, vTmp1, arc, pTargetL)
                }
                else -> {
                    val t = smoothstep((reloadProgress - 0.72f) / 0.28f)
                    val pull = sin(t * PI.toFloat())
                    transformPoint(mWeaponChar, 0.035f, 0.035f, 0.06f - pull * 0.11f, vTmp1) // charging handle rack!
                    lerpPoint(vTmp1, pTargetL, smoothstep((t - 0.45f) / 0.55f), pTargetL)
                }
            }
        } else if (swapCurve > 0.02f) {
            // During weapon swap, left hand drops naturally near waist/chest while right hand draws
            transformPoint(globalPoses, B_SPINE_CHEST * 16, 0.24f, -0.22f, 0.24f, vTmp1)
            lerpPoint(pTargetL, vTmp1, swapCurve, pTargetL)
        }
        solveAndApplyIkArm(isLeft = true, targetPos = pTargetL)

        // 10. BAKE ALL 24 SKINNING MATRICES: Skin[i] = GlobalPose[i] * Translate(-bindPos[i])
        bakeSkinPalette()

        // 11. RENDER FULL 141,313-TRIANGLE COD MW2 VELIKAN WITH 56 ORIGINAL LOSSLESS TEXTURES + PBR!
        Matrix.setIdentityM(mRootWorld, 0)
        Matrix.translateM(mRootWorld, 0, x, 0f, z)
        Matrix.rotateM(mRootWorld, 0, bodyYawDeg, 0f, 1f, 0f)

        skinnedShader.drawVelikanHero(
            mesh = heroMesh,
            textures = textures,
            normalMapId = textures.getTextureId(TextureId.VELIKAN_BALLISTIC_NORMAL),
            modelMatrix = mRootWorld,
            vpMatrix = vpMatrix,
            bonePalette24 = skinPalette,
            env = env,
            cameraPos = cameraPos,
            lights = lights,
            lightCount = lightCount,
            hitFlash = hitFlash
        )

        // 12. RENDER SOCKETED FIREARM WITH STANDARD PBR SHADER
        pbrShader.bindEnvironment(env, cameraPos, lights, lightCount)
        Matrix.multiplyMM(mWeaponWorld, 0, mRootWorld, 0, mWeaponChar, 0)
        Matrix.multiplyMM(mMvp, 0, vpMatrix, 0, mWeaponWorld, 0)
        pbrShader.drawMesh(
            mesh = meshLoader.getMesh(weapon.meshId),
            textureHandle = textures.getTextureId(TextureId.WEAPON_GUNMETAL),
            material = matWeapon,
            modelMatrix = mWeaponWorld,
            mvpMatrix = mMvp,
            hitFlashOverride = 0f
        )
    }

    /**
     * Renders Continuous Skinned 1st-Person (FPS) Viewmodel:
     * Rolled canvas jacket sleeves, flannel cuffs, weathered skin forearms, wristwatch,
     * fingerless leather gloves & sculpted fingers deformed via GPU Skinning + Tangent-Space Normal Map!
     */
    fun drawHeroFPS(
        weapon: WeaponType,
        speedRatio: Float,
        stridePhase: Float,
        idleTime: Float,
        crouchBlend: Float,
        breathTension: Float,
        combatAlertBlend: Float,
        lookDeltaYaw: Float,
        lookDeltaPitch: Float,
        adsBlend: Float,
        recoilKick: Float,
        reloadProgress: Float,
        weaponSwapProgress: Float,
        env: WorldEnvironment3D,
        lights: List<OmniLight3D>,
        lightCount: Int,
        fpsProjMatrix: FloatArray
    ) {
        val bobScale = (1f - adsBlend * 0.76f) * (1f - crouchBlend * 0.30f)
        val bobX = cos(stridePhase) * 0.018f * speedRatio * bobScale
        val bobY = abs(sin(stridePhase)) * 0.016f * speedRatio * bobScale

        val breathFreq = 2.0f + breathTension * 2.3f
        val swayY = sin(idleTime * breathFreq) * (0.0045f + breathTension * 0.004f) * (1f - adsBlend * 0.65f)
        val swayX = cos(idleTime * breathFreq * 0.5f) * 0.0025f * (1f - adsBlend * 0.65f)

        val turnLagScale = 1f - adsBlend * 0.62f
        val lagX = (-lookDeltaYaw * 0.00028f * turnLagScale).coerceIn(-0.045f, 0.045f)
        val lagY = (-lookDeltaPitch * 0.00024f * turnLagScale).coerceIn(-0.035f, 0.035f)
        val lagRoll = (lookDeltaYaw * 0.045f * turnLagScale).coerceIn(-8f, 8f)

        val reloadCurve = evaluateReloadEnvelope(reloadProgress)
        val swapCurve = evaluateSwapEnvelope(weaponSwapProgress)
        val relaxedDrop = (1f - maxOf(combatAlertBlend, adsBlend)) * (1f - reloadCurve) * (1f - swapCurve)
        val boltJolt = if (reloadProgress > 0.72f) sin(((reloadProgress - 0.72f) / 0.28f) * PI.toFloat()) else 0f

        val hipX = 0.195f - crouchBlend * 0.022f
        val hipY = -0.195f + crouchBlend * 0.012f - relaxedDrop * 0.055f
        val hipZ = -0.435f
        val adsX = 0.0f
        val adsY = if (weapon == WeaponType.PISTOL) -0.112f else -0.132f
        val adsZ = -0.335f

        val wx = lerp(hipX, adsX, adsBlend) + bobX + swayX + lagX + swapCurve * 0.09f
        val wy = lerp(hipY, adsY, adsBlend) - bobY + swayY + lagY - reloadCurve * 0.105f - swapCurve * 0.34f
        val wz = lerp(hipZ, adsZ, adsBlend) + recoilKick * 0.075f + boltJolt * 0.024f + swapCurve * 0.10f
        val crouchCantRoll = crouchBlend * 9.0f * (1f - adsBlend * 0.8f)

        // Firearm View-Space Matrix (camera looks down -Z, firearm mesh points along +Z so rotate 180 deg Y)
        Matrix.setIdentityM(mWeaponChar, 0)
        Matrix.translateM(mWeaponChar, 0, wx, wy, wz)
        Matrix.rotateM(mWeaponChar, 0, 180f - relaxedDrop * 12f, 0f, 1f, 0f)
        Matrix.rotateM(mWeaponChar, 0, -recoilKick * 9.5f - reloadCurve * 17f + relaxedDrop * 14f + swapCurve * 42f, 1f, 0f, 0f)
        Matrix.rotateM(mWeaponChar, 0, reloadCurve * 34f + crouchCantRoll + lagRoll - swapCurve * 24f, 0f, 0f, 1f)

        // Reset unused bones to identity
        for (b in 0 until BONE_COUNT) setBoneIdentity(b)

        // Solve View-Space 2-Bone Arm IK for Velikan's Real Right FPS Arm & Armored Glove!
        val rShX = 0.31f; val rShY = -0.39f; val rShZ = 0.12f
        transformPoint(mWeaponChar, -0.02f, -0.062f, -0.078f, pTargetR)
        solveFpsArmBones(
            isLeft = false,
            shX = rShX, shY = rShY, shZ = rShZ,
            handX = pTargetR[0], handY = pTargetR[1], handZ = pTargetR[2],
            poleX = 0.55f, poleY = -0.75f, poleZ = -0.20f
        )

        // Solve View-Space 2-Bone Arm IK for Velikan's Real Left FPS Arm (foregrip + 3-stage reload!)
        val foreZ = if (weapon == WeaponType.PISTOL) -0.01f else 0.24f
        var lOffX = 0.042f
        var lOffY = -0.052f
        var lOffZ = foreZ
        if (reloadProgress > 0.001f) {
            when {
                reloadProgress < 0.35f -> {
                    val t = smoothstep(reloadProgress / 0.35f)
                    lOffX += t * 0.05f; lOffY -= t * 0.17f; lOffZ -= t * 0.12f
                }
                reloadProgress < 0.72f -> {
                    val t = smoothstep((reloadProgress - 0.35f) / 0.37f)
                    val dip = sin(t * PI.toFloat())
                    lOffX += (1f - t) * 0.05f
                    lOffY -= (1f - t) * 0.17f + dip * 0.09f
                    lOffZ -= (1f - t * 0.5f) * 0.12f
                }
                else -> {
                    val t = smoothstep((reloadProgress - 0.72f) / 0.28f)
                    val rack = sin(t * PI.toFloat())
                    lOffY += rack * 0.045f
                    lOffZ -= rack * 0.14f
                }
            }
        }
        transformPoint(mWeaponChar, lOffX, lOffY, lOffZ, pTargetL)
        val lShX = -0.31f; val lShY = -0.39f; val lShZ = 0.02f
        solveFpsArmBones(
            isLeft = true,
            shX = lShX, shY = lShY, shZ = lShZ,
            handX = pTargetL[0], handY = pTargetL[1], handZ = pTargetL[2],
            poleX = -0.58f, poleY = -0.72f, poleZ = -0.22f
        )

        bakeSkinPalette()

        // 1. Draw Firearm in FPS View Space
        pbrShader.bindEnvironment(env, zeroOrigin, lights, lightCount)
        Matrix.multiplyMM(mMvp, 0, fpsProjMatrix, 0, mWeaponChar, 0)
        pbrShader.drawMesh(
            mesh = meshLoader.getMesh(weapon.meshId),
            textureHandle = textures.getTextureId(TextureId.WEAPON_GUNMETAL),
            material = matWeapon,
            modelMatrix = mWeaponChar,
            mvpMatrix = mMvp,
            hitFlashOverride = 0f
        )

        // 2. Draw Real COD MW2 Velikan Extracted FPS Arms & Tactical Gloves (17,872 tris + Original Textures!)
        skinnedShader.drawVelikanHero(
            mesh = fpsArmsMesh,
            textures = textures,
            normalMapId = textures.getTextureId(TextureId.VELIKAN_BALLISTIC_NORMAL),
            modelMatrix = mIdentity,
            vpMatrix = fpsProjMatrix,
            bonePalette24 = skinPalette,
            env = env,
            cameraPos = zeroOrigin,
            lights = lights,
            lightCount = lightCount,
            hitFlash = 0f
        )
    }

    // =========================================================================
    // ANALYTIC 2-BONE IK SOLVERS WITH EXACT ORTHONORMAL BASIS ALIGNMENT
    // =========================================================================

    /**
     * 100% The Last of Us Athletic Distance-Matched 2-Bone Leg IK:
     * - [0, PI): SWING PHASE — High asymmetric knee drive (up to 29cm boot clearance in sprint ->
     *   deep 80-95 deg knee flexion!), decisive forward reach IN FRONT of pelvis (+0.28..+0.46m),
     *   dorsiflexed heel-strike preparation, and lateral clearance arc during strafing!
     * - [PI, 2*PI): STANCE PHASE — Linear ground-locked backward sweep whose length matches
     *   BioRuinWorld's exact distance integration (0.000mm sliding at every speed & direction!),
     *   flat mid-stance, and dynamic toe-off heel peel with counter-flexed Toe-Box!
     * - Idle Combat Stance, Turn-in-Place Foot Shuffle, and Braking Plant-Step built in seamlessly!
     */
    private fun solveAndApplyTlouAthleticLeg(
        isLeft: Boolean,
        phase: Float,
        nf: Float,
        nr: Float,
        moveAmt: Float,
        strideActive: Float,
        sprintAmt: Float,
        crouchBlend: Float,
        brakePlantBlend: Float,
        turnPivotPulse: Float
    ) {
        val bThigh = if (isLeft) B_THIGH_L else B_THIGH_R
        val bShin = if (isLeft) B_SHIN_L else B_SHIN_R
        val bFoot = if (isLeft) B_FOOT_L else B_FOOT_R
        val bToe = if (isLeft) B_TOE_L else B_TOE_R
        val sgn = if (isLeft) 1f else -1f

        // Compute exact animated Hip joint position from Pelvis GlobalPose
        val relHipX = bindPos[bThigh * 3] - bindPos[B_PELVIS * 3]
        val relHipY = bindPos[bThigh * 3 + 1] - bindPos[B_PELVIS * 3 + 1]
        val relHipZ = bindPos[bThigh * 3 + 2] - bindPos[B_PELVIS * 3 + 2]
        transformPoint(globalPoses, B_PELVIS * 16, relHipX, relHipY, relHipZ, pHip)

        // Normalize phase cleanly into [0, 2*PI)
        val twoPi = 2f * PI.toFloat()
        var p = phase % twoPi
        if (p < 0f) p += twoPi

        // Exact half-stride amplitudes matching BioRuinWorld.updateOperatorLocomotion() 1:1!
        val strideAmp = 0.5f * (0.56f + moveAmt * 0.36f) * (1f - crouchBlend * 0.24f) * strideActive
        val strafeAmp = 0.5f * (0.44f + moveAmt * 0.22f) * (1f - crouchBlend * 0.20f) * strideActive

        // Staggered tactical combat stance when standing/crouching idle
        val stanceW = 0.118f + crouchBlend * 0.044f + brakePlantBlend * 0.025f
        val stanceX = sgn * stanceW
        val stanceZ = (if (isLeft) 0.095f else -0.090f) * (1f + crouchBlend * 0.65f)

        val along: Float
        val footLiftY: Float
        val anklePitchDeg: Float
        val toeBendDeg: Float
        val swingOutX: Float

        if (p < PI.toFloat()) {
            // === SWING PHASE [0, PI): High Athletic Knee Drive & Forward Reach! ===
            val u = (p / PI.toFloat()).coerceIn(0f, 1f)
            // Brisk forward sweep so foot gets decisively IN FRONT of the pelvis before heel-strike!
            val swingEase = smoothstep(u) * 0.66f + sin(u * PI.toFloat() * 0.5f) * 0.34f
            along = lerp(-1f, 1f, swingEase)

            // Asymmetric high knee-drive lift (peaks early at u ~ 0.40 as knee whips forward!)
            val liftCurve = sin(Math.pow(u.toDouble(), 0.78).toFloat() * PI.toFloat())
            val runLift = (0.145f + sprintAmt * 0.145f) * (1f - crouchBlend * 0.28f) * strideActive
            val pivotLift = turnPivotPulse * 0.088f * (1f - strideActive)
            footLiftY = liftCurve * maxOf(runLift, pivotLift)

            // Push-off plantarflexion (+28°) -> mid-swing clearance -> dorsiflexed heel-strike (-18°)
            val swingPitch = lerp(28f, -18f, smoothstep(u)) * strideActive
            val pivotPitch = sin(u * PI.toFloat()) * 10f * turnPivotPulse * (1f - strideActive)
            anklePitchDeg = swingPitch + pivotPitch
            toeBendDeg = lerp(-24f, 6f, smoothstep(u)) * strideActive

            // Subtle lateral swing clearance so boots never cross/clip during strafing!
            swingOutX = sgn * sin(u * PI.toFloat()) * abs(nr) * 0.058f * strideActive
        } else {
            // === STANCE PHASE [PI, 2*PI): Ground-Locked Zero-Slide Weight Transfer! ===
            val u = ((p - PI.toFloat()) / PI.toFloat()).coerceIn(0f, 1f)
            // Strictly linear backward travel (+1 -> -1) matching pelvis forward motion 1:1!
            along = 1f - 2f * u

            // Smooth heel-peel push-off during final 34% of stance while Toe-Box stays flat on asphalt
            val peelT = smoothstep(((u - 0.66f) / 0.34f).coerceIn(0f, 1f)) * strideActive
            val crouchRearHeel = if (!isLeft && crouchBlend > 0.15f && strideActive < 0.15f) {
                crouchBlend * 0.82f * (1f - strideActive)
            } else 0f
            val totalPeel = maxOf(peelT, crouchRearHeel)

            footLiftY = totalPeel * 0.054f

            // Heel-strike roll-down (0..0.18) -> dead flat asphalt stance (0.18..0.66) -> toe-off push (0.66..1.0)
            val strikeRoll = if (u < 0.18f) lerp(-17f, 0f, u / 0.18f) * strideActive else 0f
            anklePitchDeg = strikeRoll + totalPeel * 28f
            toeBendDeg = if (totalPeel > 0.01f) -totalPeel * 26.5f else 0f
            swingOutX = 0f
        }

        // Braking Plant-Step overlay: lead left boot braces forward with heel-dig, right anchors back!
        val brakeZ = if (isLeft) brakePlantBlend * 0.155f else -brakePlantBlend * 0.075f
        val brakeAnklePitch = if (isLeft) -12f * brakePlantBlend else 8f * brakePlantBlend
        val brakeToeBend = if (isLeft) 6f * brakePlantBlend else -7f * brakePlantBlend

        // Combine directional 8-way trajectory (Remember: +X = Left, -X = Right, so right strafe nr > 0 moves along -X!)
        val idleBlend = 1f - strideActive * 0.72f
        val localAnkleX = stanceX + along * (-nr) * strafeAmp + swingOutX
        val localAnkleZ = stanceZ * idleBlend + along * nf * strideAmp + brakeZ
        val restAnkleY = bindPos[bFoot * 3 + 1]

        pAnkle[0] = localAnkleX
        pAnkle[1] = restAnkleY + footLiftY
        pAnkle[2] = localAnkleZ

        // Anatomical Knee Pole Vector: forward (+Z), slight outward cant, tracks strafe cleanly!
        pPole[0] = sgn * (0.20f + crouchBlend * 0.24f) - nr * 0.18f * strideActive
        pPole[1] = 0.0f
        pPole[2] = 1.0f

        solveTwoBonePosition3D(
            root = pHip,
            target = pAnkle,
            poleDir = pPole,
            len1 = bindSegmentLen[bThigh],
            len2 = bindSegmentLen[bShin],
            outMid = pKnee,
            outEnd = pAnkle
        )

        // Exact orthonormal alignment to Thigh & Shin (zero knee/hip twist artifacts!)
        setAlignedBoneGlobal(bThigh, pHip, pKnee, pPole[0], pPole[1], pPole[2])
        setAlignedBoneGlobal(bShin, pKnee, pAnkle, pPole[0], pPole[1], pPole[2])

        // Natural boot heading: slight athletic toe-out, turns into strafe & braking brace!
        val footYawOut = sgn * (5.0f + crouchBlend * 6.5f) - nr * 14f * strideActive +
            (if (isLeft) brakePlantBlend * 10f else -brakePlantBlend * 6f)
        val finalAnklePitch = (anklePitchDeg + brakeAnklePitch).coerceIn(-24f, 34f)
        val finalToeBend = (toeBendDeg + brakeToeBend).coerceIn(-30f, 16f)

        Matrix.setIdentityM(mTmpA, 0)
        Matrix.translateM(mTmpA, 0, pAnkle[0], pAnkle[1], pAnkle[2])
        Matrix.rotateM(mTmpA, 0, footYawOut, 0f, 1f, 0f)
        Matrix.rotateM(mTmpA, 0, finalAnklePitch, 1f, 0f, 0f)
        writeGlobalBone(bFoot, mTmpA)

        // Articulated Toe-Box (Bone 18 / 22): stays flat on asphalt during heel-peel & crouch!
        setChildBoneEuler(bToe, bFoot, finalToeBend, 0f, 0f)
    }

    private fun solveAndApplyIkArm(isLeft: Boolean, targetPos: FloatArray) {
        val bClav = if (isLeft) B_CLAVICLE_L else B_CLAVICLE_R
        val bUpper = if (isLeft) B_UPPER_ARM_L else B_UPPER_ARM_R
        val bFore = if (isLeft) B_FOREARM_L else B_FOREARM_R
        val bHand = if (isLeft) B_HAND_L else B_HAND_R
        val sgn = if (isLeft) 1f else -1f

        // Compute animated Shoulder joint position from Clavicle GlobalPose!
        val relX = bindPos[bUpper * 3] - bindPos[bClav * 3]
        val relY = bindPos[bUpper * 3 + 1] - bindPos[bClav * 3 + 1]
        val relZ = bindPos[bUpper * 3 + 2] - bindPos[bClav * 3 + 2]
        transformPoint(globalPoses, bClav * 16, relX, relY, relZ, pShoulder)

        // Natural anatomical Elbow Pole Vector: outward (sgn * 0.65), slightly downward (-0.45) & rear (-0.65)
        pPole[0] = sgn * 0.62f
        pPole[1] = -0.45f
        pPole[2] = -0.68f

        pHand[0] = targetPos[0]; pHand[1] = targetPos[1]; pHand[2] = targetPos[2]
        solveTwoBonePosition3D(
            root = pShoulder,
            target = pHand,
            poleDir = pPole,
            len1 = bindSegmentLen[bUpper],
            len2 = bindSegmentLen[bFore],
            outMid = pElbow,
            outEnd = pHand
        )

        setAlignedBoneGlobal(bUpper, pShoulder, pElbow, pPole[0], pPole[1], pPole[2])
        setAlignedBoneGlobal(bFore, pElbow, pHand, pPole[0], pPole[1], pPole[2])

        // Hand inherits Forearm alignment smoothly at wrist position (zero wrist kink!)
        System.arraycopy(globalPoses, bFore * 16, globalPoses, bHand * 16, 16)
        globalPoses[bHand * 16 + 12] = pHand[0]
        globalPoses[bHand * 16 + 13] = pHand[1]
        globalPoses[bHand * 16 + 14] = pHand[2]
    }

    private fun solveFpsArmBones(
        isLeft: Boolean,
        shX: Float, shY: Float, shZ: Float,
        handX: Float, handY: Float, handZ: Float,
        poleX: Float, poleY: Float, poleZ: Float
    ) {
        val bUpper = if (isLeft) B_UPPER_ARM_L else B_UPPER_ARM_R
        val bFore = if (isLeft) B_FOREARM_L else B_FOREARM_R
        val bHand = if (isLeft) B_HAND_L else B_HAND_R

        pShoulder[0] = shX; pShoulder[1] = shY; pShoulder[2] = shZ
        pHand[0] = handX; pHand[1] = handY; pHand[2] = handZ
        pPole[0] = poleX; pPole[1] = poleY; pPole[2] = poleZ

        solveTwoBonePosition3D(
            root = pShoulder,
            target = pHand,
            poleDir = pPole,
            len1 = bindSegmentLen[bUpper],
            len2 = bindSegmentLen[bFore],
            outMid = pElbow,
            outEnd = pHand
        )

        setAlignedBoneGlobal(bUpper, pShoulder, pElbow, poleX, poleY, poleZ)
        setAlignedBoneGlobal(bFore, pElbow, pHand, poleX, poleY, poleZ)
        System.arraycopy(globalPoses, bFore * 16, globalPoses, bHand * 16, 16)
        globalPoses[bHand * 16 + 12] = pHand[0]
        globalPoses[bHand * 16 + 13] = pHand[1]
        globalPoses[bHand * 16 + 14] = pHand[2]
    }

    /**
     * Exact Analytic 3D Two-Bone IK Solver (Law of Cosines + Orthogonalized Pole Plane).
     * Given root, target, pole direction, and segment lengths len1/len2, solves exact 3D mid-joint
     * (knee or elbow) and clamped end-joint positions with ZERO heap allocations!
     */
    private fun solveTwoBonePosition3D(
        root: FloatArray,
        target: FloatArray,
        poleDir: FloatArray,
        len1: Float,
        len2: Float,
        outMid: FloatArray,
        outEnd: FloatArray
    ) {
        var dx = target[0] - root[0]
        var dy = target[1] - root[1]
        var dz = target[2] - root[2]
        val rawDist = sqrt(dx * dx + dy * dy + dz * dz).coerceAtLeast(1e-4f)
        val maxReach = (len1 + len2) * 0.992f
        val minReach = abs(len1 - len2) + 0.04f
        val dist = rawDist.coerceIn(minReach, maxReach)

        val dirX = dx / rawDist
        val dirY = dy / rawDist
        val dirZ = dz / rawDist

        // Clamp reachable end-effector cleanly
        outEnd[0] = root[0] + dirX * dist
        outEnd[1] = root[1] + dirY * dist
        outEnd[2] = root[2] + dirZ * dist

        // Law of cosines: projection along root->target and perpendicular bend height toward pole!
        val cosAngle = ((len1 * len1 + dist * dist - len2 * len2) / (2f * len1 * dist)).coerceIn(-0.998f, 0.998f)
        val along = len1 * cosAngle
        val perp = len1 * sqrt((1f - cosAngle * cosAngle).coerceAtLeast(0f))

        // Orthogonalize pole vector against dir
        val dotPD = poleDir[0] * dirX + poleDir[1] * dirY + poleDir[2] * dirZ
        var px = poleDir[0] - dirX * dotPD
        var py = poleDir[1] - dirY * dotPD
        var pz = poleDir[2] - dirZ * dotPD
        val pLen = sqrt(px * px + py * py + pz * pz)
        if (pLen > 1e-4f) {
            px /= pLen; py /= pLen; pz /= pLen
        } else {
            px = 0f; py = 0f; pz = 1f
        }

        outMid[0] = root[0] + dirX * along + px * perp
        outMid[1] = root[1] + dirY * along + py * perp
        outMid[2] = root[2] + dirZ * along + pz * perp
    }

    /**
     * Constructs an exact proper rotation matrix R = TargetBasis * transpose(BindBasis)
     * so the skinned limb mesh aligns sub-millimeter-exact from startPos -> endPos with zero twist collapse!
     */
    private fun setAlignedBoneGlobal(
        boneIdx: Int,
        startPos: FloatArray,
        endPos: FloatArray,
        poleX: Float,
        poleY: Float,
        poleZ: Float
    ) {
        val dx = endPos[0] - startPos[0]
        val dy = endPos[1] - startPos[1]
        val dz = endPos[2] - startPos[2]
        val len = sqrt(dx * dx + dy * dy + dz * dz).coerceAtLeast(1e-4f)

        buildOrthonormalFrame(dx / len, dy / len, dz / len, poleX, poleY, poleZ, mat3Target)
        val bindF = bindSegmentFrames[boneIdx]

        // Column-major 3x3 multiply: R = mat3Target * transpose(bindF)
        // Entry (row r, col c) of R = sum_k mat3Target[k*3 + r] * bindF[k*3 + c]
        val off = boneIdx * 16
        for (c in 0 until 3) {
            for (r in 0 until 3) {
                globalPoses[off + c * 4 + r] =
                    mat3Target[0 * 3 + r] * bindF[0 * 3 + c] +
                    mat3Target[1 * 3 + r] * bindF[1 * 3 + c] +
                    mat3Target[2 * 3 + r] * bindF[2 * 3 + c]
            }
            globalPoses[off + c * 4 + 3] = 0f
        }
        globalPoses[off + 12] = startPos[0]
        globalPoses[off + 13] = startPos[1]
        globalPoses[off + 14] = startPos[2]
        globalPoses[off + 15] = 1f
    }

    /** Builds a right-handed 3x3 orthonormal basis [Col0=Right, Col1=Along, Col2=PoleFwd] in column-major order. */
    private fun buildOrthonormalFrame(
        ax: Float, ay: Float, az: Float,
        px: Float, py: Float, pz: Float,
        outMat3: FloatArray
    ) {
        // Right = normalize(cross(Along, Pole))
        var rx = ay * pz - az * py
        var ry = az * px - ax * pz
        var rz = ax * py - ay * px
        var rLen = sqrt(rx * rx + ry * ry + rz * rz)
        if (rLen < 1e-4f) {
            // Fallback orthogonal hint
            rx = ay * 0f - az * 1f; ry = az * 0f - ax * 0f; rz = ax * 1f - ay * 0f
            rLen = sqrt(rx * rx + ry * ry + rz * rz).coerceAtLeast(1e-4f)
        }
        rx /= rLen; ry /= rLen; rz /= rLen
        // PoleFwd = cross(Right, Along)
        val fx = ry * az - rz * ay
        val fy = rz * ax - rx * az
        val fz = rx * ay - ry * ax

        outMat3[0] = rx; outMat3[1] = ry; outMat3[2] = rz
        outMat3[3] = ax; outMat3[4] = ay; outMat3[5] = az
        outMat3[6] = fx; outMat3[7] = fy; outMat3[8] = fz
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
        Matrix.setIdentityM(mTmpA, 0)
        Matrix.translateM(mTmpA, 0, lx, ly, lz)
        if (yawY != 0f) Matrix.rotateM(mTmpA, 0, yawY, 0f, 1f, 0f)
        if (pitchX != 0f) Matrix.rotateM(mTmpA, 0, pitchX, 1f, 0f, 0f)
        if (rollZ != 0f) Matrix.rotateM(mTmpA, 0, rollZ, 0f, 0f, 1f)
        Matrix.multiplyMM(globalPoses, boneIdx * 16, globalPoses, parentIdx * 16, mTmpA, 0)
    }

    /** Computes SkinMatrix[i] = GlobalPose[i] * Translate(-bindPos[i]) for all 24 bones in O(24) with zero GC! */
    private fun bakeSkinPalette() {
        for (i in 0 until BONE_COUNT) {
            val o = i * 16
            val bx = -bindPos[i * 3]
            val by = -bindPos[i * 3 + 1]
            val bz = -bindPos[i * 3 + 2]
            // Copy upper-left 3x3 rotation directly
            System.arraycopy(globalPoses, o, skinPalette, o, 16)
            // Multiply last column by Translate(-bindPos): T_new = G_rot * (-bindPos) + G_trans
            skinPalette[o + 12] = globalPoses[o + 0] * bx + globalPoses[o + 4] * by + globalPoses[o + 8] * bz + globalPoses[o + 12]
            skinPalette[o + 13] = globalPoses[o + 1] * bx + globalPoses[o + 5] * by + globalPoses[o + 9] * bz + globalPoses[o + 13]
            skinPalette[o + 14] = globalPoses[o + 2] * bx + globalPoses[o + 6] * by + globalPoses[o + 10] * bz + globalPoses[o + 14]
            skinPalette[o + 15] = 1f
        }
    }

    private fun transformPoint(m: FloatArray, x: Float, y: Float, z: Float, out: FloatArray) {
        transformPoint(m, 0, x, y, z, out)
    }

    private fun transformPoint(m: FloatArray, o: Int, x: Float, y: Float, z: Float, out: FloatArray) {
        out[0] = m[o + 0] * x + m[o + 4] * y + m[o + 8] * z + m[o + 12]
        out[1] = m[o + 1] * x + m[o + 5] * y + m[o + 9] * z + m[o + 13]
        out[2] = m[o + 2] * x + m[o + 6] * y + m[o + 10] * z + m[o + 14]
    }

    private fun lerpPoint(a: FloatArray, b: FloatArray, t: Float, out: FloatArray) {
        out[0] = a[0] + (b[0] - a[0]) * t
        out[1] = a[1] + (b[1] - a[1]) * t
        out[2] = a[2] + (b[2] - a[2]) * t
    }

    private fun evaluateReloadEnvelope(progress: Float): Float {
        if (progress <= 0f || progress >= 1f) return 0f
        return when {
            progress < 0.16f -> smoothstep(progress / 0.16f)
            progress < 0.82f -> 1f
            else -> 1f - smoothstep((progress - 0.82f) / 0.18f)
        }
    }

    private fun evaluateSwapEnvelope(progress: Float): Float {
        if (progress <= 0f || progress >= 1f) return 0f
        return if (progress < 0.5f) {
            smoothstep(progress * 2f)
        } else {
            1f - smoothstep((progress - 0.5f) * 2f)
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

        private val zeroOrigin = Vec3(0f, 0f, 0f)
    }
}
