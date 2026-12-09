package com.example.engine

import android.content.Context
import android.opengl.Matrix
import com.example.game.WeaponType
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Godot-Style 24-Bone Skeleton3D + 2-Layer AnimationTree + Real 11-Clip FBX Mocap Player
 * + Exact Two-Handed Firearm Grip & Wrist Alignment Solver for COD MW2 Velikan.
 *
 * v1.9 TLOU Real Mocap Rebuild:
 * - Layer 1 (Base Full-Body Mocap): Drives all 24 bones directly from 11 real retargeted FBX clips
 *   (KinemIQ CC0 + Offir Stand_to_Walk & Crouch_Strafe) with phase-locked quaternion NLERP:
 *   Idle, Stand-to-Walk, Walk, Jog, Sprint, Crouch Idle, Crouch Walk, Crouch Strafe, Jump (0.57s),
 *   Camera-Forward Dodge Roll (0.63s), and Chest Hit Flinch (0.32s).
 * - Layer 2 (TLOU Upper-Body Aim & Exact Firearm Grip): Layers natural spine aim-tracking,
 *   measured .obj pistol-grip & foregrip sockets, 2-bone arm IK, and dedicated wrist/palm alignment
 *   so both gloved hands hold Rifle, Shotgun, and Pistol cleanly in both 3rd-Person and 1st-Person!
 */
class HeroSkeleton24B(
    context: Context,
    private val heroMesh: GpuSkinnedMesh,
    private val fpsArmsMesh: GpuSkinnedMesh,
    private val meshLoader: ObjMeshLoader,
    private val textures: TextureAtlasManager,
    private val skinnedShader: SkinnedHeroShader,
    private val pbrShader: PbrShaderProgram
) {
    // 24 bones * 16 floats = 384 floats each (zero GC per frame!)
    private val globalPoses = FloatArray(BONE_COUNT * 16)
    private val upperLayerPoses = FloatArray(BONE_COUNT * 16)
    private val smoothedPoses = FloatArray(BONE_COUNT * 16)
    private val skinPalette = FloatArray(BONE_COUNT * 16)
    private var hasSmoothedPose = false
    private val bindPos: FloatArray = heroMesh.bindPositions // 24 * 3 floats

    // All 11 Real FBX Mocap Clips (KinemIQ CC0 + Offir Stand-to-Walk & Crouch Strafe!)
    private val clipIdle = SkinnedAnimClip.loadFromAssets(context, "anims/velikan_idle.skan")
    private val clipStandToWalk = SkinnedAnimClip.loadFromAssets(context, "anims/velikan_stand_to_walk.skan")
    private val clipWalk = SkinnedAnimClip.loadFromAssets(context, "anims/velikan_walk.skan")
    private val clipJog = SkinnedAnimClip.loadFromAssets(context, "anims/velikan_jog.skan")
    private val clipSprint = SkinnedAnimClip.loadFromAssets(context, "anims/velikan_sprint.skan")
    private val clipCrouchIdle = SkinnedAnimClip.loadFromAssets(context, "anims/velikan_crouch_idle.skan")
    private val clipCrouchWalk = SkinnedAnimClip.loadFromAssets(context, "anims/velikan_crouch_walk.skan")
    private val clipCrouchStrafe = SkinnedAnimClip.loadFromAssets(context, "anims/velikan_crouch_strafe.skan")
    private val clipJump = SkinnedAnimClip.loadFromAssets(context, "anims/velikan_jump.skan")
    private val clipRoll = SkinnedAnimClip.loadFromAssets(context, "anims/velikan_roll.skan")
    private val clipHit = SkinnedAnimClip.loadFromAssets(context, "anims/velikan_hit.skan")

    // Zero-GC quaternion & hips scratch buffers for multi-clip AnimationTree blending
    private val standHips = FloatArray(3)
    private val standQuats = FloatArray(BONE_COUNT * 4)
    private val crouchHips = FloatArray(3)
    private val crouchQuats = FloatArray(BONE_COUNT * 4)
    private val tmpHipsA = FloatArray(3)
    private val tmpQuatsA = FloatArray(BONE_COUNT * 4)
    private val tmpHipsB = FloatArray(3)
    private val tmpQuatsB = FloatArray(BONE_COUNT * 4)
    private val finalHips = FloatArray(3)
    private val finalQuats = FloatArray(BONE_COUNT * 4)
    private val blendScratchQ = FloatArray(8)
    private val mRollHandWeapon = FloatArray(16)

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
    private val mHandTarget = FloatArray(16)
    private val mIdentity = FloatArray(16).also { Matrix.setIdentityM(it, 0) }

    // Reusable 3D point scratch buffers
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
        metallic = 0.86f,
        roughness = 0.24f,
        bumpStrength = 0.50f,
        wetFactor = 0.45f
    )

    init {
        // Precompute exact rest-pose arm segment frames & lengths directly from Velikan's .skm2 bind pose!
        precomputeSegment(B_UPPER_ARM_L, B_FOREARM_L, 0f, 0f, -1f)
        precomputeSegment(B_FOREARM_L, B_HAND_L, 0f, 0f, -1f)
        precomputeSegment(B_UPPER_ARM_R, B_FOREARM_R, 0f, 0f, -1f)
        precomputeSegment(B_FOREARM_R, B_HAND_R, 0f, 0f, -1f)
        // Also precompute hand bind frames using the exact forearm-to-hand direction so wrist orientation aligns cleanly!
        System.arraycopy(bindSegmentFrames[B_FOREARM_L], 0, bindSegmentFrames[B_HAND_L], 0, 9)
        System.arraycopy(bindSegmentFrames[B_FOREARM_R], 0, bindSegmentFrames[B_HAND_R], 0, 9)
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
     * Evaluates the full 2-Layer Godot AnimationTree (11 real FBX mocap clips + TLOU Upper-Body Aim
     * & Exact Two-Handed Weapon Grip) and renders Velikan + active firearm in Third-Person.
     */
    fun drawHeroTPS(
        x: Float,
        y: Float,
        z: Float,
        dt: Float,
        bodyYawDeg: Float,
        aimYawOffsetDeg: Float,
        aimPitchDeg: Float,
        localMoveFwd: Float,
        localMoveRight: Float,
        speedRatio: Float,
        stridePhase: Float,
        locoAnimTime: Float,
        idleTime: Float,
        crouchBlend: Float,
        crouchStrafeBlend: Float,
        standToWalkTime: Float,
        standToWalkBlend: Float,
        hitFlinchTime: Float,
        hitFlinchBlend: Float,
        leanPitchDeg: Float,
        leanRollDeg: Float,
        breathTension: Float,
        combatAlertBlend: Float,
        adsBlend: Float,
        recoilKick: Float,
        reloadProgress: Float,
        weaponSwapProgress: Float,
        backpackSwayX: Float,
        backpackSwayY: Float,
        jumpBlend: Float,
        jumpAnimTime: Float,
        rollBlend: Float,
        rollAnimTime: Float,
        landSquash: Float,
        hitFlash: Float,
        weapon: WeaponType,
        env: WorldEnvironment3D,
        cameraPos: Vec3,
        lights: List<OmniLight3D>,
        lightCount: Int,
        vpMatrix: FloatArray
    ) {
        val moveAmt = speedRatio.coerceIn(0f, 1f)
        val crouchW = smoothstep(crouchBlend.coerceIn(0f, 1f))
        val jumpW = smoothstep(jumpBlend.coerceIn(0f, 1f))
        val rollW = smoothstep(rollBlend.coerceIn(0f, 1f))
        val hitW = smoothstep(hitFlinchBlend.coerceIn(0f, 1f))
        val stwW = smoothstep(standToWalkBlend.coerceIn(0f, 1f))
        val alert = maxOf(combatAlertBlend, adsBlend).coerceIn(0f, 1f)

        // =====================================================================
        // LAYER 1: FULL-BODY REAL FBX MOCAP ANIMATIONTREE (KinemIQ + Offir!)
        // =====================================================================
        // Normalized gait phase [0, 1) keeps Walk, Jog, Sprint & CrouchWalk 100% foot-phase locked!
        var cycleFrac = locoAnimTime % 1f
        if (cycleFrac < 0f) cycleFrac += 1f

        // 1A. Standing Locomotion BlendSpace1D: Idle -> Walk -> Jog -> Sprint (+ Offir Stand-to-Walk!)
        sampleOrIdentity(clipIdle, idleTime, loop = true, standHips, standQuats)

        if (moveAmt > 0.015f) {
            val walkClip = clipWalk ?: clipIdle
            val jogClip = clipJog ?: walkClip
            val sprintClip = clipSprint ?: jogClip

            if (moveAmt < 0.42f) {
                val w = smoothstep((moveAmt / 0.42f).coerceIn(0f, 1f))
                sampleNormalized(walkClip, cycleFrac, tmpHipsA, tmpQuatsA)
                PoseBlender24B.blendQuatPoses(standHips, standQuats, tmpHipsA, tmpQuatsA, w, standHips, standQuats)
            } else if (moveAmt < 0.76f) {
                val w = smoothstep(((moveAmt - 0.42f) / 0.34f).coerceIn(0f, 1f))
                sampleNormalized(walkClip, cycleFrac, tmpHipsA, tmpQuatsA)
                sampleNormalized(jogClip, cycleFrac, tmpHipsB, tmpQuatsB)
                PoseBlender24B.blendQuatPoses(tmpHipsA, tmpQuatsA, tmpHipsB, tmpQuatsB, w, standHips, standQuats)
            } else {
                val w = smoothstep(((moveAmt - 0.76f) / 0.24f).coerceIn(0f, 1f))
                sampleNormalized(jogClip, cycleFrac, tmpHipsA, tmpQuatsA)
                sampleNormalized(sprintClip, cycleFrac, tmpHipsB, tmpQuatsB)
                PoseBlender24B.blendQuatPoses(tmpHipsA, tmpQuatsA, tmpHipsB, tmpQuatsB, w, standHips, standQuats)
            }
        }

        // Layer Offir Stand_to_Walk initiation smoothly when pushing off from idle!
        if (stwW > 0.01f && clipStandToWalk != null) {
            clipStandToWalk.sample(standToWalkTime, loop = false, tmpHipsA, tmpQuatsA)
            PoseBlender24B.blendQuatPoses(standHips, standQuats, tmpHipsA, tmpQuatsA, stwW * 0.78f, standHips, standQuats)
        }

        // 1B. Crouched Locomotion BlendSpace: CrouchIdle <-> CrouchWalk <-> Offir CrouchStrafe!
        if (crouchW > 0.005f) {
            sampleOrIdentity(clipCrouchIdle, idleTime, loop = true, crouchHips, crouchQuats)
            val crouchMoveW = smoothstep((moveAmt / 0.28f).coerceIn(0f, 1f))
            if (crouchMoveW > 0.01f) {
                sampleNormalized(clipCrouchWalk ?: clipCrouchIdle, cycleFrac, tmpHipsA, tmpQuatsA)
                val strafeW = smoothstep(crouchStrafeBlend.coerceIn(0f, 1f))
                if (strafeW > 0.01f && clipCrouchStrafe != null) {
                    sampleNormalized(clipCrouchStrafe, cycleFrac, tmpHipsB, tmpQuatsB)
                    PoseBlender24B.blendQuatPoses(tmpHipsA, tmpQuatsA, tmpHipsB, tmpQuatsB, strafeW, tmpHipsA, tmpQuatsA)
                }
                PoseBlender24B.blendQuatPoses(crouchHips, crouchQuats, tmpHipsA, tmpQuatsA, crouchMoveW, crouchHips, crouchQuats)
            }
            PoseBlender24B.blendQuatPoses(standHips, standQuats, crouchHips, crouchQuats, crouchW, finalHips, finalQuats)
        } else {
            System.arraycopy(standHips, 0, finalHips, 0, 3)
            System.arraycopy(standQuats, 0, finalQuats, 0, BONE_COUNT * 4)
        }

        // 1C. Chest Hit Flinch (KinemIQ Hit_to_the_chest.fbx)
        if (hitW > 0.01f && clipHit != null) {
            clipHit.sample(hitFlinchTime, loop = false, tmpHipsA, tmpQuatsA)
            PoseBlender24B.blendQuatPoses(finalHips, finalQuats, tmpHipsA, tmpQuatsA, hitW * 0.70f, finalHips, finalQuats)
        }

        // 1D. Crisp 3-Phase Jump (KinemIQ Jump_take_off + Jump_in_the_air + Jump_landing, 0.57s!)
        if (jumpW > 0.005f && clipJump != null) {
            clipJump.sample(jumpAnimTime, loop = false, tmpHipsA, tmpQuatsA)
            PoseBlender24B.blendQuatPoses(finalHips, finalQuats, tmpHipsA, tmpQuatsA, jumpW, finalHips, finalQuats)
        }

        // 1E. Camera-Forward Dodge Roll (KinemIQ Dodge_roll, 0.63s, verified +Z forward!)
        if (rollW > 0.005f && clipRoll != null) {
            clipRoll.sample(rollAnimTime, loop = false, tmpHipsA, tmpQuatsA)
            PoseBlender24B.blendQuatPoses(finalHips, finalQuats, tmpHipsA, tmpQuatsA, rollW, finalHips, finalQuats)
        }

        // Reconstruct all 24 global bone matrices from the blended FBX mocap quaternions!
        val landCompressionY = -landSquash * 0.095f * (1f - rollW) * (1f - jumpW)
        PoseBlender24B.buildGlobalPosesFromQuats(
            bindPos = bindPos,
            hipsDelta = finalHips,
            quats = finalQuats,
            outGlobalPoses = globalPoses,
            extraPelvisY = landCompressionY
        )

        // Exact Ground-Contact Foot-Sole Clamp (keeps boots touching asphalt cleanly with zero floor sinking!)
        val groundClampW = (1f - rollW) * (1f - jumpW)
        if (groundClampW > 0.01f) {
            val minFootY = min(
                min(globalPoses[B_FOOT_L * 16 + 13], globalPoses[B_FOOT_R * 16 + 13]),
                min(globalPoses[B_TOE_L * 16 + 13], globalPoses[B_TOE_R * 16 + 13])
            )
            val targetMinY = 0.045f
            val liftY = (targetMinY - minFootY).coerceIn(-0.08f, 0.24f) * groundClampW
            if (abs(liftY) > 0.001f) {
                for (b in 1 until BONE_COUNT) {
                    globalPoses[b * 16 + 13] += liftY
                }
            }
        }

        // =====================================================================
        // LAYER 2: TLOU UPPER-BODY AIM TRACKING + EXACT TWO-HANDED WEAPON GRIP!
        // =====================================================================
        // Copy Layer-1 mocap into upperLayerPoses so pelvis & legs stay 100% pure FBX mocap!
        System.arraycopy(globalPoses, 0, upperLayerPoses, 0, BONE_COUNT * 16)

        val breathFreq = 1.95f + breathTension * 2.4f
        val breathWave = sin(idleTime * breathFreq)
        val idleWeight = (1f - moveAmt * 3.2f).coerceIn(0f, 1f)
        val sprintAmt = ((speedRatio - 0.56f) / 0.44f).coerceIn(0f, 1f) * (1f - crouchW * 0.85f)
        val reloadEnv = evaluateReloadEnvelope(reloadProgress)
        val swapCurve = evaluateSwapEnvelope(weaponSwapProgress)
        val relaxedBlend = (1f - alert) * (1f - reloadEnv) * (1f - swapCurve)

        // Smooth TLOU Upper-Body Aiming over Mocap Pelvis (rebuilds B_SPINE_LOWER..B_HEAD & CLAVICLES cleanly!)
        val stanceTwist = lerp(8f, 16f, alert) * (1f - adsBlend * 0.20f)
        val combatYawLead = aimYawOffsetDeg.coerceIn(-48f, 48f)
        val totalSpineTwist = stanceTwist + combatYawLead
        val totalSpinePitch = lerp(3.5f, 6.5f, alert) + crouchW * 18f + sprintAmt * 11f +
            leanPitchDeg * 0.55f - adsBlend * 3.5f - recoilKick * 5.8f +
            breathWave * (0.75f + breathTension * 1.25f) + hitW * -14f
        val totalSpineRoll = leanRollDeg * 0.50f - adsBlend * 2.5f

        setChildBoneEulerOn(upperLayerPoses, B_SPINE_LOWER, B_PELVIS, totalSpinePitch * 0.24f, totalSpineTwist * 0.24f, totalSpineRoll * 0.24f)
        setChildBoneEulerOn(upperLayerPoses, B_SPINE_MID, B_SPINE_LOWER, totalSpinePitch * 0.36f, totalSpineTwist * 0.36f, totalSpineRoll * 0.36f)
        setChildBoneEulerOn(upperLayerPoses, B_SPINE_CHEST, B_SPINE_MID, totalSpinePitch * 0.40f, totalSpineTwist * 0.40f, totalSpineRoll * 0.40f)

        val ambientScanYaw = sin(idleTime * 0.62f) * 14f * idleWeight * (1f - alert * 0.88f) * (1f - adsBlend)
        val headYaw = (-stanceTwist * 0.72f + aimYawOffsetDeg * 0.34f + ambientScanYaw).coerceIn(-38f, 38f)
        val headPitch = (-aimPitchDeg * 0.78f - totalSpinePitch * 0.74f + recoilKick * 2.2f).coerceIn(-36f, 28f)
        val headRoll = -totalSpineRoll * 0.60f + adsBlend * 7.5f
        setChildBoneEulerOn(upperLayerPoses, B_NECK, B_SPINE_CHEST, headPitch * 0.38f, headYaw * 0.38f, headRoll * 0.35f)
        setChildBoneEulerOn(upperLayerPoses, B_HEAD, B_NECK, headPitch * 0.62f, headYaw * 0.62f, headRoll * 0.65f)

        val clavBreath = breathWave * (1.1f + breathTension * 1.6f)
        val clavRLift = -(adsBlend * 7.0f + alert * 3.5f + recoilKick * 4.2f + swapCurve * 13f + clavBreath)
        val clavRProtract = -(alert * 7.0f + adsBlend * 5.5f)
        val clavLLift = (adsBlend * 4.5f + alert * 2.5f + clavBreath)
        val clavLProtract = (alert * 8.5f + adsBlend * 6.5f)
        setChildBoneEulerOn(upperLayerPoses, B_CLAVICLE_L, B_SPINE_CHEST, 0f, clavLProtract, clavLLift)
        setChildBoneEulerOn(upperLayerPoses, B_CLAVICLE_R, B_SPINE_CHEST, 0f, clavRProtract, clavRLift)

        val packPitch = (backpackSwayY * 13f + recoilKick * 3.2f + sprintAmt * 3.5f + crouchW * 2.5f).coerceIn(-12f, 14f)
        val packRoll = (backpackSwayX * 12f + cos(stridePhase) * 1.8f * moveAmt).coerceIn(-11f, 11f)
        val packYaw = (-backpackSwayX * 6.5f).coerceIn(-7f, 7f)
        setChildBoneEulerOn(upperLayerPoses, B_BACKPACK, B_SPINE_CHEST, packPitch, packYaw, packRoll)

        // Exact TLOU Firearm Anchor relative to Chest (Low-Ready <-> High-Ready <-> ADS <-> Reload/Swap)
        val strideArmSway = sin(stridePhase) * (0.018f * moveAmt * (1f - adsBlend * 0.72f))
        val breathArmY = breathWave * (0.008f + breathTension * 0.009f) * (1f - adsBlend * 0.65f)
        val sprintLow = sprintAmt * (1f - adsBlend)

        val isPistol = weapon == WeaponType.PISTOL
        val armedX = lerp(if (isPistol) -0.145f else -0.178f, -0.105f, adsBlend) + relaxedBlend * 0.055f + strideArmSway * 0.45f
        val armedY = lerp(if (isPistol) -0.055f else -0.072f, 0.002f, adsBlend) - relaxedBlend * 0.115f - sprintLow * 0.058f +
            sin(Math.toRadians(aimPitchDeg.toDouble())).toFloat() * 0.17f + breathArmY
        val armedZ = lerp(if (isPistol) 0.430f else 0.395f, if (isPistol) 0.415f else 0.355f, adsBlend) -
            relaxedBlend * 0.050f - recoilKick * 0.068f

        val armedPitch = -aimPitchDeg * 0.85f * (1f - relaxedBlend * 0.68f) +
            relaxedBlend * 26f + sprintLow * 22f - recoilKick * 11f - reloadEnv * 16f
        val armedYaw = lerp(if (isPistol) -2f else -5f, 0f, adsBlend) + relaxedBlend * 28f + sprintLow * 22f
        val armedRoll = reloadEnv * 32f - relaxedBlend * 10f

        val swapTargetX = if (isPistol) -0.24f else -0.21f
        val swapTargetY = if (isPistol) -0.42f else 0.06f
        val swapTargetZ = if (isPistol) 0.06f else -0.17f
        val swapPitch = if (isPistol) 72f else -110f
        val swapYaw = if (isPistol) -20f else 26f

        val wpLocX = lerp(armedX, swapTargetX, swapCurve)
        val wpLocY = lerp(armedY, swapTargetY, swapCurve)
        val wpLocZ = lerp(armedZ, swapTargetZ, swapCurve)
        val wpPitch = lerp(armedPitch, swapPitch, swapCurve)
        val wpYaw = lerp(armedYaw, swapYaw, swapCurve)
        val wpRoll = lerp(armedRoll, 0f, swapCurve)

        // Compute Firearm Matrix in Character Space from Upper-Layer Chest
        Matrix.setIdentityM(mTmpA, 0)
        Matrix.translateM(mTmpA, 0, wpLocX, wpLocY, wpLocZ)
        Matrix.rotateM(mTmpA, 0, wpYaw, 0f, 1f, 0f)
        Matrix.rotateM(mTmpA, 0, wpPitch, 1f, 0f, 0f)
        Matrix.rotateM(mTmpA, 0, wpRoll, 0f, 0f, 1f)
        Matrix.multiplyMM(mWeaponChar, 0, upperLayerPoses, B_SPINE_CHEST * 16, mTmpA, 0)

        // EXACT CALIBRATED TWO-HANDED FIREARM SOCKETS (matched to measured .obj weapon bounds!)
        val rGripX: Float; val rGripY: Float; val rGripZ: Float
        val lGripX: Float; val lGripY: Float; val lGripZ: Float
        when (weapon) {
            WeaponType.ASSAULT_RIFLE -> {
                // weapon_rifle.obj: Z=[-0.31, +0.82], pistol grip @ (0, -0.075, -0.095), handguard @ (0, -0.020, +0.270)
                rGripX = -0.008f; rGripY = -0.072f; rGripZ = -0.095f
                lGripX = 0.012f; lGripY = -0.022f; lGripZ = 0.265f
            }
            WeaponType.SHOTGUN -> {
                // weapon_shotgun.obj: Z=[-0.335, +0.79], stock grip @ (0, -0.055, -0.115), pump @ (0, -0.025, +0.265)
                rGripX = -0.008f; rGripY = -0.054f; rGripZ = -0.115f
                lGripX = 0.012f; lGripY = -0.026f; lGripZ = 0.260f
            }
            WeaponType.PISTOL -> {
                // weapon_pistol.obj: Z=[-0.031, +0.28], grip @ (0, -0.068, +0.005), support wrap @ (+0.016, -0.070, +0.036)
                rGripX = -0.006f; rGripY = -0.066f; rGripZ = 0.005f
                lGripX = 0.018f; lGripY = -0.070f; lGripZ = 0.036f
            }
        }

        // Solve Right Trigger Arm IK + Wrist/Palm Grip Alignment onto Pistol Grip!
        transformPoint(mWeaponChar, rGripX, rGripY, rGripZ, pTargetR)
        solveAndApplyIkArmWithGrip(
            poses = upperLayerPoses,
            isLeft = false,
            targetPos = pTargetR,
            weaponMat = mWeaponChar,
            gripAlignWeight = 1f - swapCurve * 0.5f
        )

        // Solve Left Support Arm IK (Foregrip / Pump / Pistol Cup / 3-Stage Reload / Swap Drop) + Palm Alignment!
        transformPoint(mWeaponChar, lGripX, lGripY, lGripZ, pTargetL)
        var leftGripAlignW = 1f
        if (reloadProgress > 0.001f) {
            leftGripAlignW = 0.25f
            val chestM = B_SPINE_CHEST * 16
            when {
                reloadProgress < 0.35f -> {
                    val t = smoothstep(reloadProgress / 0.35f)
                    transformPoint(mWeaponChar, 0.028f, -0.14f, 0.055f, vTmp1)
                    lerpPoint(pTargetL, vTmp1, t, pTargetL)
                }
                reloadProgress < 0.72f -> {
                    val t = smoothstep((reloadProgress - 0.35f) / 0.37f)
                    val arc = sin(t * PI.toFloat())
                    transformPoint(upperLayerPoses, chestM, 0.11f, -0.24f, 0.25f, vTmp1)
                    transformPoint(mWeaponChar, 0.02f, -0.11f, 0.075f, vTmp2)
                    lerpPoint(vTmp2, vTmp1, arc, pTargetL)
                }
                else -> {
                    val t = smoothstep((reloadProgress - 0.72f) / 0.28f)
                    val pull = sin(t * PI.toFloat())
                    transformPoint(mWeaponChar, 0.035f, 0.035f, 0.055f - pull * 0.11f, vTmp1)
                    lerpPoint(vTmp1, pTargetL, smoothstep((t - 0.45f) / 0.55f), pTargetL)
                }
            }
        } else if (swapCurve > 0.02f) {
            leftGripAlignW = 1f - swapCurve
            transformPoint(upperLayerPoses, B_SPINE_CHEST * 16, 0.24f, -0.22f, 0.24f, vTmp1)
            lerpPoint(pTargetL, vTmp1, swapCurve, pTargetL)
        }
        solveAndApplyIkArmWithGrip(
            poses = upperLayerPoses,
            isLeft = true,
            targetPos = pTargetL,
            weaponMat = mWeaponChar,
            gripAlignWeight = leftGripAlignW
        )

        // Blend Layer 2 (Upper-Body Aim & Weapon Grip: Spine..Arms..Backpack) cleanly over Layer 1 Mocap!
        // During Roll, upperGripWeight -> 0 so Velikan performs the pure full-body KinemIQ Dodge Roll!
        // During Jump, upperGripWeight = 0.62 so Velikan keeps both hands gripping the firearm naturally in mid-air!
        val upperGripWeight = ((1f - rollW) * (1f - jumpW * 0.38f) * (1f - hitW * 0.45f)).coerceIn(0f, 1f)
        if (upperGripWeight > 0.005f) {
            blendUpperBodyBones(
                dstPose = globalPoses,
                upperPose = upperLayerPoses,
                spineWeight = upperGripWeight * 0.88f,
                armWeight = upperGripWeight
            )
        }

        // Continuous Godot-Style AnimationTree Quaternion Pose Smoother (zero pop on ANY state transition!)
        if (!hasSmoothedPose) {
            System.arraycopy(globalPoses, 0, smoothedPoses, 0, BONE_COUNT * 16)
            hasSmoothedPose = true
        } else {
            val blendSec = when {
                rollW > 0.05f -> 0.032f
                jumpW > 0.05f -> 0.038f
                hitW > 0.05f -> 0.036f
                moveAmt > 0.5f -> 0.054f
                else -> 0.078f
            }
            PoseBlender24B.smoothPoseExponential(smoothedPoses, globalPoses, dt, blendSec, blendScratchQ)
        }

        // Bake all 24 Skinning Matrices from Smoothed Pose: Skin[i] = SmoothedPose[i] * Translate(-bindPos[i])
        bakeSkinPaletteFrom(smoothedPoses)

        // Render Full 141,313-Triangle COD MW2 Velikan with 56 Original Textures + Wet Rain PBR!
        Matrix.setIdentityM(mRootWorld, 0)
        Matrix.translateM(mRootWorld, 0, x, y, z)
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

        // Render Socketed Firearm (locked tightly to Velikan's smoothed chest/hand sockets!)
        pbrShader.bindEnvironment(env, cameraPos, lights, lightCount)
        Matrix.setIdentityM(mTmpA, 0)
        Matrix.translateM(mTmpA, 0, wpLocX, wpLocY, wpLocZ)
        Matrix.rotateM(mTmpA, 0, wpYaw, 0f, 1f, 0f)
        Matrix.rotateM(mTmpA, 0, wpPitch, 1f, 0f, 0f)
        Matrix.rotateM(mTmpA, 0, wpRoll, 0f, 0f, 1f)
        Matrix.multiplyMM(mWeaponChar, 0, smoothedPoses, B_SPINE_CHEST * 16, mTmpA, 0)

        if (rollW > 0.02f) {
            // During Dodge Roll, firearm follows the smoothed right hand cleanly!
            Matrix.setIdentityM(mTmpA, 0)
            Matrix.translateM(mTmpA, 0, 0.0f, 0.04f, 0.085f)
            Matrix.rotateM(mTmpA, 0, -22f, 1f, 0f, 0f)
            Matrix.multiplyMM(mRollHandWeapon, 0, smoothedPoses, B_HAND_R * 16, mTmpA, 0)
            for (k in 0 until 16) {
                mWeaponChar[k] = mWeaponChar[k] + (mRollHandWeapon[k] - mWeaponChar[k]) * rollW
            }
        }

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
     * Renders Continuous Skinned 1st-Person (FPS) Viewmodel with calibrated two-handed weapon grip
     * & wrist alignment (no Warzone tactical sprint!).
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
        val reloadCurve = evaluateReloadEnvelope(reloadProgress)
        val swapCurve = evaluateSwapEnvelope(weaponSwapProgress)

        val bobScale = (1f - adsBlend * 0.76f) * (1f - crouchBlend * 0.30f)
        val bobX = cos(stridePhase) * 0.017f * speedRatio * bobScale
        val bobY = abs(sin(stridePhase)) * 0.015f * speedRatio * bobScale

        val breathFreq = 2.0f + breathTension * 2.2f
        val swayY = sin(idleTime * breathFreq) * (0.0045f + breathTension * 0.004f) * (1f - adsBlend * 0.65f)
        val swayX = cos(idleTime * breathFreq * 0.5f) * 0.0025f * (1f - adsBlend * 0.65f)

        val turnLagScale = 1f - adsBlend * 0.62f
        val lagX = (-lookDeltaYaw * 0.00028f * turnLagScale).coerceIn(-0.045f, 0.045f)
        val lagY = (-lookDeltaPitch * 0.00024f * turnLagScale).coerceIn(-0.035f, 0.035f)
        val lagRoll = (lookDeltaYaw * 0.042f * turnLagScale).coerceIn(-7.5f, 7.5f)

        val relaxedDrop = (1f - maxOf(combatAlertBlend, adsBlend)) * (1f - reloadCurve) * (1f - swapCurve)
        val boltJolt = if (reloadProgress > 0.72f) sin(((reloadProgress - 0.72f) / 0.28f) * PI.toFloat()) else 0f

        val hipX = 0.195f - crouchBlend * 0.022f
        val hipY = -0.195f + crouchBlend * 0.012f - relaxedDrop * 0.052f
        val hipZ = -0.435f
        val adsX = 0.0f
        val adsY = if (weapon == WeaponType.PISTOL) -0.112f else -0.132f
        val adsZ = -0.335f

        val wx = lerp(hipX, adsX, adsBlend) + bobX + swayX + lagX + swapCurve * 0.09f
        val wy = lerp(hipY, adsY, adsBlend) - bobY + swayY + lagY - reloadCurve * 0.105f - swapCurve * 0.34f
        val wz = lerp(hipZ, adsZ, adsBlend) + recoilKick * 0.072f + boltJolt * 0.024f + swapCurve * 0.10f
        val crouchCantRoll = crouchBlend * 8.5f * (1f - adsBlend * 0.8f)

        val fpsYaw = 180f - relaxedDrop * 11f
        val fpsPitch = -recoilKick * 9.2f - reloadCurve * 17f + relaxedDrop * 13f + swapCurve * 42f
        val fpsRoll = reloadCurve * 34f + crouchCantRoll + lagRoll - swapCurve * 24f

        Matrix.setIdentityM(mWeaponChar, 0)
        Matrix.translateM(mWeaponChar, 0, wx, wy, wz)
        Matrix.rotateM(mWeaponChar, 0, fpsYaw, 0f, 1f, 0f)
        Matrix.rotateM(mWeaponChar, 0, fpsPitch, 1f, 0f, 0f)
        Matrix.rotateM(mWeaponChar, 0, fpsRoll, 0f, 0f, 1f)

        for (b in 0 until BONE_COUNT) setBoneIdentity(b)

        // Calibrated Per-Weapon FPS Grip Sockets matched to .obj bounds!
        val rGripX: Float; val rGripY: Float; val rGripZ: Float
        var lOffX: Float; var lOffY: Float; var lOffZ: Float
        when (weapon) {
            WeaponType.ASSAULT_RIFLE -> {
                rGripX = -0.012f; rGripY = -0.072f; rGripZ = -0.092f
                lOffX = 0.032f; lOffY = -0.036f; lOffZ = 0.260f
            }
            WeaponType.SHOTGUN -> {
                rGripX = -0.012f; rGripY = -0.056f; rGripZ = -0.110f
                lOffX = 0.032f; lOffY = -0.038f; lOffZ = 0.255f
            }
            WeaponType.PISTOL -> {
                rGripX = -0.010f; rGripY = -0.068f; rGripZ = 0.005f
                lOffX = 0.024f; lOffY = -0.072f; lOffZ = 0.034f
            }
        }

        // Right FPS Trigger Arm & Armored Glove aligned onto Pistol Grip!
        val rShX = 0.31f; val rShY = -0.39f; val rShZ = 0.12f
        transformPoint(mWeaponChar, rGripX, rGripY, rGripZ, pTargetR)
        solveFpsArmBones(
            isLeft = false,
            shX = rShX, shY = rShY, shZ = rShZ,
            handX = pTargetR[0], handY = pTargetR[1], handZ = pTargetR[2],
            poleX = 0.55f, poleY = -0.75f, poleZ = -0.20f,
            weaponMat = mWeaponChar,
            gripAlignW = 0.78f
        )

        // Left FPS Support Arm (Foregrip / Pump / Pistol Support / Reload Choreography)
        var leftAlignW = 0.78f
        if (reloadProgress > 0.001f) {
            leftAlignW = 0.20f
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
            poleX = -0.58f, poleY = -0.72f, poleZ = -0.22f,
            weaponMat = mWeaponChar,
            gripAlignW = leftAlignW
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

        // 2. Draw Real COD MW2 Velikan Extracted FPS Arms & Tactical Gloves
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
    // MOCAP SAMPLING & UPPER-BODY LAYER BLENDING HELPERS
    // =========================================================================

    private fun sampleOrIdentity(
        clip: SkinnedAnimClip?,
        timeSec: Float,
        loop: Boolean,
        outHips: FloatArray,
        outQuats: FloatArray
    ) {
        if (clip != null) {
            clip.sample(timeSec, loop, outHips, outQuats)
        } else {
            outHips[0] = 0f; outHips[1] = 0f; outHips[2] = 0f
            for (b in 0 until BONE_COUNT) {
                val o = b * 4
                outQuats[o] = 0f; outQuats[o + 1] = 0f; outQuats[o + 2] = 0f; outQuats[o + 3] = 1f
            }
        }
    }

    private fun sampleNormalized(
        clip: SkinnedAnimClip?,
        cycleFrac: Float,
        outHips: FloatArray,
        outQuats: FloatArray
    ) {
        if (clip != null) {
            clip.sample(cycleFrac * clip.durationSec, loop = true, outHips, outQuats)
        } else {
            sampleOrIdentity(null, 0f, true, outHips, outQuats)
        }
    }

    /**
     * Blends Layer-2 Upper-Body Aiming & Two-Handed Weapon Grip bones over Layer-1 Full-Body Mocap
     * using shortest-path quaternion NLERP per bone (legs & pelvis stay 100% pure FBX mocap!).
     */
    private fun blendUpperBodyBones(
        dstPose: FloatArray,
        upperPose: FloatArray,
        spineWeight: Float,
        armWeight: Float
    ) {
        blendSingleBone(dstPose, upperPose, B_SPINE_LOWER, spineWeight * 0.72f)
        blendSingleBone(dstPose, upperPose, B_SPINE_MID, spineWeight * 0.88f)
        blendSingleBone(dstPose, upperPose, B_SPINE_CHEST, spineWeight)
        blendSingleBone(dstPose, upperPose, B_NECK, spineWeight)
        blendSingleBone(dstPose, upperPose, B_HEAD, spineWeight)
        blendSingleBone(dstPose, upperPose, B_BACKPACK, spineWeight)

        blendSingleBone(dstPose, upperPose, B_CLAVICLE_L, armWeight)
        blendSingleBone(dstPose, upperPose, B_UPPER_ARM_L, armWeight)
        blendSingleBone(dstPose, upperPose, B_FOREARM_L, armWeight)
        blendSingleBone(dstPose, upperPose, B_HAND_L, armWeight)

        blendSingleBone(dstPose, upperPose, B_CLAVICLE_R, armWeight)
        blendSingleBone(dstPose, upperPose, B_UPPER_ARM_R, armWeight)
        blendSingleBone(dstPose, upperPose, B_FOREARM_R, armWeight)
        blendSingleBone(dstPose, upperPose, B_HAND_R, armWeight)
    }

    private fun blendSingleBone(dstPose: FloatArray, srcPose: FloatArray, boneIdx: Int, w: Float) {
        val alpha = w.coerceIn(0f, 1f)
        if (alpha <= 0.001f) return
        val o = boneIdx * 16
        if (alpha >= 0.999f) {
            System.arraycopy(srcPose, o, dstPose, o, 16)
            return
        }
        PoseBlender24B.mat4ToQuat(dstPose, o, blendScratchQ, 0)
        PoseBlender24B.mat4ToQuat(srcPose, o, blendScratchQ, 4)
        val x0 = blendScratchQ[0]; val y0 = blendScratchQ[1]; val z0 = blendScratchQ[2]; val w0 = blendScratchQ[3]
        var x1 = blendScratchQ[4]; var y1 = blendScratchQ[5]; var z1 = blendScratchQ[6]; var w1 = blendScratchQ[7]
        if (x0 * x1 + y0 * y1 + z0 * z1 + w0 * w1 < 0f) {
            x1 = -x1; y1 = -y1; z1 = -z1; w1 = -w1
        }
        val rx = x0 + (x1 - x0) * alpha
        val ry = y0 + (y1 - y0) * alpha
        val rz = z0 + (z1 - z0) * alpha
        val rw = w0 + (w1 - w0) * alpha
        val inv = 1f / sqrt(rx * rx + ry * ry + rz * rz + rw * rw).coerceAtLeast(1e-6f)
        blendScratchQ[0] = rx * inv; blendScratchQ[1] = ry * inv; blendScratchQ[2] = rz * inv; blendScratchQ[3] = rw * inv
        PoseBlender24B.quatToMat4(blendScratchQ, 0, dstPose, o)
        dstPose[o + 12] = dstPose[o + 12] + (srcPose[o + 12] - dstPose[o + 12]) * alpha
        dstPose[o + 13] = dstPose[o + 13] + (srcPose[o + 13] - dstPose[o + 13]) * alpha
        dstPose[o + 14] = dstPose[o + 14] + (srcPose[o + 14] - dstPose[o + 14]) * alpha
        dstPose[o + 15] = 1f
    }

    // =========================================================================
    // ANALYTIC 2-BONE ARM IK + CALIBRATED WRIST / PALM WEAPON GRIP ALIGNMENT
    // =========================================================================

    private fun solveAndApplyIkArmWithGrip(
        poses: FloatArray,
        isLeft: Boolean,
        targetPos: FloatArray,
        weaponMat: FloatArray,
        gripAlignWeight: Float
    ) {
        val bClav = if (isLeft) B_CLAVICLE_L else B_CLAVICLE_R
        val bUpper = if (isLeft) B_UPPER_ARM_L else B_UPPER_ARM_R
        val bFore = if (isLeft) B_FOREARM_L else B_FOREARM_R
        val bHand = if (isLeft) B_HAND_L else B_HAND_R
        val sgn = if (isLeft) 1f else -1f

        val relX = bindPos[bUpper * 3] - bindPos[bClav * 3]
        val relY = bindPos[bUpper * 3 + 1] - bindPos[bClav * 3 + 1]
        val relZ = bindPos[bUpper * 3 + 2] - bindPos[bClav * 3 + 2]
        transformPoint(poses, bClav * 16, relX, relY, relZ, pShoulder)

        // Anatomical tactical elbow tuck: right elbow tucked slightly inward/down, left elbow supports under barrel!
        pPole[0] = if (isLeft) 0.56f else -0.58f
        pPole[1] = if (isLeft) -0.58f else -0.52f
        pPole[2] = -0.62f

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

        setAlignedBoneGlobalOn(poses, bUpper, pShoulder, pElbow, pPole[0], pPole[1], pPole[2])
        setAlignedBoneGlobalOn(poses, bFore, pElbow, pHand, pPole[0], pPole[1], pPole[2])

        // Start Hand at Forearm basis, then smoothly orient Wrist & Palm cleanly onto the firearm's barrel/grip axes!
        System.arraycopy(poses, bFore * 16, poses, bHand * 16, 16)
        poses[bHand * 16 + 12] = pHand[0]
        poses[bHand * 16 + 13] = pHand[1]
        poses[bHand * 16 + 14] = pHand[2]

        alignHandWristToWeapon(
            poses = poses,
            bHand = bHand,
            isLeft = isLeft,
            wristPos = pHand,
            weaponMat = weaponMat,
            alignWeight = (gripAlignWeight * 0.78f).coerceIn(0f, 0.85f)
        )
    }

    private fun solveFpsArmBones(
        isLeft: Boolean,
        shX: Float, shY: Float, shZ: Float,
        handX: Float, handY: Float, handZ: Float,
        poleX: Float, poleY: Float, poleZ: Float,
        weaponMat: FloatArray,
        gripAlignW: Float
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

        setAlignedBoneGlobalOn(globalPoses, bUpper, pShoulder, pElbow, poleX, poleY, poleZ)
        setAlignedBoneGlobalOn(globalPoses, bFore, pElbow, pHand, poleX, poleY, poleZ)
        System.arraycopy(globalPoses, bFore * 16, globalPoses, bHand * 16, 16)
        globalPoses[bHand * 16 + 12] = pHand[0]
        globalPoses[bHand * 16 + 13] = pHand[1]
        globalPoses[bHand * 16 + 14] = pHand[2]

        alignHandWristToWeapon(
            poses = globalPoses,
            bHand = bHand,
            isLeft = isLeft,
            wristPos = pHand,
            weaponMat = weaponMat,
            alignWeight = gripAlignW
        )
    }

    /**
     * Rotates the hand/wrist bone (B_HAND_R or B_HAND_L) smoothly onto the weapon's barrel (+Z)
     * and up (+Y) basis so the right palm wraps the pistol grip cleanly and the left palm cups
     * underneath the handguard/pump with zero awkward wrist bending!
     */
    private fun alignHandWristToWeapon(
        poses: FloatArray,
        bHand: Int,
        isLeft: Boolean,
        wristPos: FloatArray,
        weaponMat: FloatArray,
        alignWeight: Float
    ) {
        if (alignWeight <= 0.01f) return
        // Extract Weapon World Basis: X=Right, Y=Up, Z=Barrel Forward
        val wxX = weaponMat[0]; val wxY = weaponMat[1]; val wxZ = weaponMat[2]
        val wyX = weaponMat[4]; val wyY = weaponMat[5]; val wyZ = weaponMat[6]
        val wzX = weaponMat[8]; val wzY = weaponMat[9]; val wzZ = weaponMat[10]

        // Target finger-pointing direction (along barrel, slightly angled inward for ergonomic rifle/pistol grip)
        val alongX: Float; val alongY: Float; val alongZ: Float
        val poleX: Float; val poleY: Float; val poleZ: Float
        if (!isLeft) {
            // Right Trigger Hand: fingers wrap around pistol grip pointing along barrel (+Z) & slight down (-0.18 Y)
            val dx = wzX * 0.96f - wyX * 0.22f + wxX * 0.14f
            val dy = wzY * 0.96f - wyY * 0.22f + wxY * 0.14f
            val dz = wzZ * 0.96f - wyZ * 0.22f + wxZ * 0.14f
            val inv = 1f / sqrt(dx * dx + dy * dy + dz * dz).coerceAtLeast(1e-5f)
            alongX = dx * inv; alongY = dy * inv; alongZ = dz * inv
            // Pole points outward-down (-X, -Y) so thumb sits naturally on top of receiver/grip!
            poleX = -wxX * 0.75f - wyX * 0.65f
            poleY = -wxY * 0.75f - wyY * 0.65f
            poleZ = -wxZ * 0.75f - wyZ * 0.65f
        } else {
            // Left Support Hand: palm cradles beneath handguard/pump (+Z barrel, angled slightly across +X & upward +Y)
            val dx = wzX * 0.82f - wxX * 0.50f + wyX * 0.26f
            val dy = wzY * 0.82f - wxY * 0.50f + wyY * 0.26f
            val dz = wzZ * 0.82f - wxZ * 0.50f + wyZ * 0.26f
            val inv = 1f / sqrt(dx * dx + dy * dy + dz * dz).coerceAtLeast(1e-5f)
            alongX = dx * inv; alongY = dy * inv; alongZ = dz * inv
            // Pole points downward-left so palm opens upward to support the forend!
            poleX = wxX * 0.55f - wyX * 0.84f
            poleY = wxY * 0.55f - wyY * 0.84f
            poleZ = wxZ * 0.55f - wyZ * 0.84f
        }

        buildOrthonormalFrame(alongX, alongY, alongZ, poleX, poleY, poleZ, mat3Target)
        val bindF = bindSegmentFrames[bHand]
        for (c in 0 until 3) {
            for (r in 0 until 3) {
                mHandTarget[c * 4 + r] =
                    mat3Target[0 * 3 + r] * bindF[0 * 3 + c] +
                    mat3Target[1 * 3 + r] * bindF[1 * 3 + c] +
                    mat3Target[2 * 3 + r] * bindF[2 * 3 + c]
            }
            mHandTarget[c * 4 + 3] = 0f
        }
        mHandTarget[12] = wristPos[0]
        mHandTarget[13] = wristPos[1]
        mHandTarget[14] = wristPos[2]
        mHandTarget[15] = 1f

        // Smoothly NLERP hand rotation from Forearm alignment -> Weapon Grip alignment (zero wrist twist!)
        val o = bHand * 16
        PoseBlender24B.mat4ToQuat(poses, o, blendScratchQ, 0)
        PoseBlender24B.mat4ToQuat(mHandTarget, 0, blendScratchQ, 4)
        val x0 = blendScratchQ[0]; val y0 = blendScratchQ[1]; val z0 = blendScratchQ[2]; val w0 = blendScratchQ[3]
        var x1 = blendScratchQ[4]; var y1 = blendScratchQ[5]; var z1 = blendScratchQ[6]; var w1 = blendScratchQ[7]
        if (x0 * x1 + y0 * y1 + z0 * z1 + w0 * w1 < 0f) {
            x1 = -x1; y1 = -y1; z1 = -z1; w1 = -w1
        }
        val rx = x0 + (x1 - x0) * alignWeight
        val ry = y0 + (y1 - y0) * alignWeight
        val rz = z0 + (z1 - z0) * alignWeight
        val rw = w0 + (w1 - w0) * alignWeight
        val inv = 1f / sqrt(rx * rx + ry * ry + rz * rz + rw * rw).coerceAtLeast(1e-6f)
        blendScratchQ[0] = rx * inv; blendScratchQ[1] = ry * inv; blendScratchQ[2] = rz * inv; blendScratchQ[3] = rw * inv
        PoseBlender24B.quatToMat4(blendScratchQ, 0, poses, o)
        poses[o + 12] = wristPos[0]
        poses[o + 13] = wristPos[1]
        poses[o + 14] = wristPos[2]
        poses[o + 15] = 1f
    }

    private fun solveTwoBonePosition3D(
        root: FloatArray,
        target: FloatArray,
        poleDir: FloatArray,
        len1: Float,
        len2: Float,
        outMid: FloatArray,
        outEnd: FloatArray
    ) {
        val dx = target[0] - root[0]
        val dy = target[1] - root[1]
        val dz = target[2] - root[2]
        val rawDist = sqrt(dx * dx + dy * dy + dz * dz).coerceAtLeast(1e-4f)
        val maxReach = (len1 + len2) * 0.992f
        val minReach = abs(len1 - len2) + 0.04f
        val dist = rawDist.coerceIn(minReach, maxReach)

        val dirX = dx / rawDist
        val dirY = dy / rawDist
        val dirZ = dz / rawDist

        outEnd[0] = root[0] + dirX * dist
        outEnd[1] = root[1] + dirY * dist
        outEnd[2] = root[2] + dirZ * dist

        val cosAngle = ((len1 * len1 + dist * dist - len2 * len2) / (2f * len1 * dist)).coerceIn(-0.998f, 0.998f)
        val along = len1 * cosAngle
        val perp = len1 * sqrt((1f - cosAngle * cosAngle).coerceAtLeast(0f))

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

    private fun setAlignedBoneGlobalOn(
        poses: FloatArray,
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

        val off = boneIdx * 16
        for (c in 0 until 3) {
            for (r in 0 until 3) {
                poses[off + c * 4 + r] =
                    mat3Target[0 * 3 + r] * bindF[0 * 3 + c] +
                    mat3Target[1 * 3 + r] * bindF[1 * 3 + c] +
                    mat3Target[2 * 3 + r] * bindF[2 * 3 + c]
            }
            poses[off + c * 4 + 3] = 0f
        }
        poses[off + 12] = startPos[0]
        poses[off + 13] = startPos[1]
        poses[off + 14] = startPos[2]
        poses[off + 15] = 1f
    }

    private fun buildOrthonormalFrame(
        ax: Float, ay: Float, az: Float,
        px: Float, py: Float, pz: Float,
        outMat3: FloatArray
    ) {
        var rx = ay * pz - az * py
        var ry = az * px - ax * pz
        var rz = ax * py - ay * px
        var rLen = sqrt(rx * rx + ry * ry + rz * rz)
        if (rLen < 1e-4f) {
            rx = ay * 0f - az * 1f; ry = az * 0f - ax * 0f; rz = ax * 1f - ay * 0f
            rLen = sqrt(rx * rx + ry * ry + rz * rz).coerceAtLeast(1e-4f)
        }
        rx /= rLen; ry /= rLen; rz /= rLen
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

    private fun setChildBoneEulerOn(
        poses: FloatArray,
        boneIdx: Int,
        parentIdx: Int,
        pitchX: Float,
        yawY: Float,
        rollZ: Float
    ) {
        val lx = bindPos[boneIdx * 3] - bindPos[parentIdx * 3]
        val ly = bindPos[boneIdx * 3 + 1] - bindPos[parentIdx * 3 + 1]
        val lz = bindPos[boneIdx * 3 + 2] - bindPos[parentIdx * 3 + 2]
        Matrix.setIdentityM(mTmpA, 0)
        Matrix.translateM(mTmpA, 0, lx, ly, lz)
        if (yawY != 0f) Matrix.rotateM(mTmpA, 0, yawY, 0f, 1f, 0f)
        if (pitchX != 0f) Matrix.rotateM(mTmpA, 0, pitchX, 1f, 0f, 0f)
        if (rollZ != 0f) Matrix.rotateM(mTmpA, 0, rollZ, 0f, 0f, 1f)
        Matrix.multiplyMM(poses, boneIdx * 16, poses, parentIdx * 16, mTmpA, 0)
    }

    private fun bakeSkinPalette() = bakeSkinPaletteFrom(globalPoses)

    private fun bakeSkinPaletteFrom(srcPoses: FloatArray) {
        for (i in 0 until BONE_COUNT) {
            val o = i * 16
            val bx = -bindPos[i * 3]
            val by = -bindPos[i * 3 + 1]
            val bz = -bindPos[i * 3 + 2]
            System.arraycopy(srcPoses, o, skinPalette, o, 16)
            skinPalette[o + 12] = srcPoses[o + 0] * bx + srcPoses[o + 4] * by + srcPoses[o + 8] * bz + srcPoses[o + 12]
            skinPalette[o + 13] = srcPoses[o + 1] * bx + srcPoses[o + 5] * by + srcPoses[o + 9] * bz + srcPoses[o + 13]
            skinPalette[o + 14] = srcPoses[o + 2] * bx + srcPoses[o + 6] * by + srcPoses[o + 10] * bz + srcPoses[o + 14]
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
