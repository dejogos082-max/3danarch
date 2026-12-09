package com.example.engine

import android.opengl.Matrix
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Godot-inspired 3D math, Critically-Damped Spring-Damper dynamics,
 * Gribb-Hartmann 6-Plane View-Frustum Culler, Camera3D (FPS/TPS + SpringArm3D + Crouch),
 * and PBR Material primitives.
 */
data class Vec3(
    var x: Float = 0f,
    var y: Float = 0f,
    var z: Float = 0f
) {
    fun set(nx: Float, ny: Float, nz: Float) {
        x = nx; y = ny; z = nz
    }

    fun length(): Float = sqrt(x * x + y * y + z * z)

    fun normalized(): Vec3 {
        val len = length()
        return if (len > 1e-5f) Vec3(x / len, y / len, z / len) else Vec3(0f, 1f, 0f)
    }

    fun copyOf(): Vec3 = Vec3(x, y, z)
}

data class Color3(
    val r: Float,
    val g: Float,
    val b: Float
) {
    companion object {
        fun lerp(a: Color3, b: Color3, t: Float): Color3 {
            val k = t.coerceIn(0f, 1f)
            return Color3(
                a.r + (b.r - a.r) * k,
                a.g + (b.g - a.g) * k,
                a.b + (b.b - a.b) * k
            )
        }
    }
}

/**
 * Framerate-independent Critically Damped Spring-Damper (used in AAA games like TLOU / Uncharted
 * for natural inertia, momentum lean, weight shift, crouch transitions, and weapon sway at 60–120 FPS).
 */
class SpringDamper(initialValue: Float = 0f) {
    var value: Float = initialValue
    var velocity: Float = 0f

    fun reset(v: Float = 0f) {
        value = v
        velocity = 0f
    }

    /**
     * Exact analytical critically damped spring integration — guaranteed unconditionally stable
     * across both 60Hz and 120Hz frame times with zero overshoot.
     * @param target Target rest position
     * @param smoothTime Approximate time in seconds to reach target (smaller = snappier)
     * @param dt Delta time in seconds
     */
    fun step(target: Float, smoothTime: Float, dt: Float): Float {
        if (dt <= 0f) return value
        val omega = 2f / smoothTime.coerceAtLeast(0.005f)
        val x = omega * dt
        val expFactor = exp(-x.toDouble()).toFloat()
        val delta = value - target
        val temp = (velocity + omega * delta) * dt
        velocity = (velocity - omega * temp) * expFactor
        value = target + (delta + temp) * expFactor
        return value
    }

    /** Adds an instantaneous physical impulse (e.g., recoil kick, footstep landing, hit impact). */
    fun impulse(dv: Float) {
        velocity += dv
    }
}

/**
 * Zero-allocation Gribb-Hartmann 6-Plane View-Frustum Culler.
 * Eliminates ~65-75% of off-screen geometry before issuing OpenGL ES 3.0 draw calls.
 */
class FrustumCuller3D {
    // 6 planes x 4 floats (A, B, C, D) stored contiguously for cache locality
    private val planes = FloatArray(24)

    fun extractFromVP(vp: FloatArray) {
        // OpenGL column-major VP matrix: row r, col c is vp[c * 4 + r]
        // Left:   row3 + row0
        setPlane(0, vp[3] + vp[0], vp[7] + vp[4], vp[11] + vp[8], vp[15] + vp[12])
        // Right:  row3 - row0
        setPlane(1, vp[3] - vp[0], vp[7] - vp[4], vp[11] - vp[8], vp[15] - vp[12])
        // Bottom: row3 + row1
        setPlane(2, vp[3] + vp[1], vp[7] + vp[5], vp[11] + vp[9], vp[15] + vp[13])
        // Top:    row3 - row1
        setPlane(3, vp[3] - vp[1], vp[7] - vp[5], vp[11] - vp[9], vp[15] - vp[13])
        // Near:   row3 + row2
        setPlane(4, vp[3] + vp[2], vp[7] + vp[6], vp[11] + vp[10], vp[15] + vp[14])
        // Far:    row3 - row2
        setPlane(5, vp[3] - vp[2], vp[7] - vp[6], vp[11] - vp[10], vp[15] - vp[14])
    }

    private fun setPlane(idx: Int, a: Float, b: Float, c: Float, d: Float) {
        val invLen = 1f / sqrt(a * a + b * b + c * c).coerceAtLeast(1e-6f)
        val o = idx * 4
        planes[o] = a * invLen
        planes[o + 1] = b * invLen
        planes[o + 2] = c * invLen
        planes[o + 3] = d * invLen
    }

    fun isSphereVisible(x: Float, y: Float, z: Float, radius: Float): Boolean {
        for (i in 0 until 6) {
            val o = i * 4
            val dist = planes[o] * x + planes[o + 1] * y + planes[o + 2] * z + planes[o + 3]
            if (dist < -radius) return false
        }
        return true
    }
}

/** Godot-style typed Signal for decoupled event communication across SceneTree nodes. */
class Signal<T> {
    private val listeners = mutableListOf<(T) -> Unit>()

    fun connect(listener: (T) -> Unit) {
        listeners.add(listener)
    }

    fun emit(payload: T) {
        for (i in listeners.indices) {
            listeners[i](payload)
        }
    }

    fun clear() {
        listeners.clear()
    }
}

enum class CameraMode(val shortLabelPt: String) {
    THIRD_PERSON("3ª PESSOA"),
    FIRST_PERSON("1ª PESSOA")
}

enum class TextureId {
    ROAD_HD,
    ROAD_NORMAL,
    TERRAIN_GRASS_ALBEDO,
    TERRAIN_GRASS_NORMAL,
    TERRAIN_TRAIL_DIRT,
    FOLIAGE_GRASS_PINE,
    OPERATOR_TACTICAL,
    TACTICAL_GEAR,
    WEAPON_GUNMETAL,
    ZOMBIE_INFECTED,
    FORTRESS_METAL,
    HERO_SKIN_BEARD,
    HERO_JACKET_CANVAS,
    HERO_MICRO_NORMAL,
    SKY_DOME,
    BLOOD_DECAL,
    VELIKAN_BALLISTIC_NORMAL,
    TURRET_PBR_DETAIL
}

enum class MeshId(val assetPath: String) {
    OP_PELVIS("models/op_pelvis.obj"),
    OP_LOWER_SPINE("models/op_lower_spine.obj"),
    OP_TORSO_VEST("models/op_torso_vest.obj"),
    OP_HEAD_HELMET("models/op_head_helmet.obj"),
    OP_UPPER_ARM("models/op_upper_arm.obj"),
    OP_FOREARM_HAND("models/op_forearm_hand.obj"),
    OP_THIGH("models/op_thigh.obj"),
    OP_SHIN("models/op_shin.obj"),
    OP_BOOT_FOOT("models/op_boot_foot.obj"),
    OP_SHIN_BOOT("models/op_shin_boot.obj"),
    WEAPON_RIFLE("models/weapon_rifle.obj"),
    WEAPON_SHOTGUN("models/weapon_shotgun.obj"),
    WEAPON_PISTOL("models/weapon_pistol.obj"),
    Z_TORSO("models/z_torso.obj"),
    Z_HEAD("models/z_head.obj"),
    Z_LIMB("models/z_limb.obj"),
    ZOMBIE_BRUTE("models/zombie_brute.obj"),
    SHELTER_BUNKER("models/shelter_bunker.obj"),
    BARRICADE_WALL("models/barricade_wall.obj"),
    PLASMA_TURRET("models/plasma_turret.obj"),
    SOLAR_FLOODLIGHT("models/solar_floodlight.obj"),
    RUIN_BUILDING("models/ruin_building.obj"),
    WRECKED_CAR("models/wrecked_car.obj"),
    RESOURCE_CRATE("models/resource_crate.obj"),
    GROUND_TILE("models/ground_tile.obj"),
    TERRAIN_GRASS_TILE("models/terrain_grass_tile.obj"),
    PINE_TREE("models/pine_tree.obj"),
    MOSSY_BOULDER("models/mossy_boulder.obj"),
    VALLEY_HILL_RING("models/valley_hill_ring.obj"),
    FALLEN_LOG("models/fallen_log.obj"),
    BEACON_SPIRE("models/beacon_spire.obj"),
    BULLET_TRACER("models/bullet_tracer.obj")
}

/** Godot 4 StandardMaterial3D PBR surface descriptor with multi-frequency detail scale for HD roads. */
data class StandardMaterial3D(
    val texture: TextureId,
    val albedoTint: Color3 = Color3(1f, 1f, 1f),
    val metallic: Float = 0.15f,
    val roughness: Float = 0.55f,
    val emissionColor: Color3 = Color3(0f, 0f, 0f),
    val emissionEnergy: Float = 0f,
    val fresnelColor: Color3 = Color3(0f, 0f, 0f),
    val fresnelStrength: Float = 0f,
    val alpha: Float = 1f,
    val bumpStrength: Float = 0.42f,
    val wetFactor: Float = 0f,
    val detailScale: Float = 0f
)

/** Godot-style OmniLight3D dynamic point light (mutable fields allow zero-GC pooling per frame). */
class OmniLight3D(
    val position: Vec3 = Vec3(),
    var r: Float = 1f,
    var g: Float = 1f,
    var b: Float = 1f,
    var energy: Float = 1f,
    var range: Float = 10f
) {
    fun set(px: Float, py: Float, pz: Float, cr: Float, cg: Float, cb: Float, e: Float, rng: Float) {
        position.set(px, py, pz)
        r = cr; g = cg; b = cb
        energy = e; range = rng
    }
}

/** Godot-style WorldEnvironment + DirectionalLight3D lighting state for Day/Night cycle. */
data class WorldEnvironment3D(
    val sunDirection: Vec3 = Vec3(0.45f, 0.82f, 0.35f).normalized(),
    val sunColor: Color3 = Color3(1.0f, 0.92f, 0.78f),
    val sunEnergy: Float = 1.45f,
    val skyAmbient: Color3 = Color3(0.28f, 0.34f, 0.42f),
    val groundAmbient: Color3 = Color3(0.11f, 0.12f, 0.14f),
    val fogColor: Color3 = Color3(0.16f, 0.19f, 0.23f),
    val fogDensity: Float = 0.015f,
    val clearColor: Color3 = Color3(0.08f, 0.10f, 0.13f),
    val exposure: Float = 1.15f,
    val flashlightIntensity: Float = 0.28f,
    val wetness: Float = 0.88f
)

/** Godot-style CPUParticles3D lightweight 3D burst particle (mutable for zero-GC pool reuse). */
class Particle3D(
    val position: Vec3 = Vec3(),
    val velocity: Vec3 = Vec3(),
    var color: Color3 = Color3(1f, 1f, 1f),
    var life: Float = 0f,
    var maxLife: Float = 0.4f,
    var size: Float = 0.1f,
    var gravity: Float = 9.8f,
    var bounceFloor: Boolean = false,
    var isBloodDrop: Boolean = false
)

/** Persistent glossy wet blood pool or directional arterial splatter on asphalt (zero-GC pooled). */
class BloodDecal3D(
    var x: Float = 0f,
    var z: Float = 0f,
    var rotY: Float = 0f,
    var radiusX: Float = 0.35f,
    var radiusZ: Float = 0.35f,
    var targetRadiusX: Float = 0.35f,
    var targetRadiusZ: Float = 0.35f,
    var growRate: Float = 0f,
    var alpha: Float = 0.92f,
    var wetness: Float = 1.0f,
    var variant: Float = 0f,
    var age: Float = 0f,
    var active: Boolean = false,
    var isKillPool: Boolean = false
)

/**
 * World-Space Foot-Locking state for TLOU zero-slide grounded locomotion:
 * When planted (!isSwinging), worldX & worldZ stay 100% locked to the exact asphalt coordinate.
 */
class FootLockState(val isLeft: Boolean) {
    var worldX: Float = 0f
    var worldZ: Float = 0f
    var startX: Float = 0f
    var startZ: Float = 0f
    var targetX: Float = 0f
    var targetZ: Float = 0f
    var plantedYawDeg: Float = 0f
    var isSwinging: Boolean = false
    var swingT: Float = 0f
    var swingDuration: Float = 0.27f
    var liftHeight: Float = 0.13f
    var stepDist: Float = 0f
    var initialized: Boolean = false
}

/**
 * Godot-inspired FPS & TPS Camera3D Rig with SpringArm3D obstacle avoidance, ADS zoom,
 * TLOU crouch height adaptation, camera turn inertia (weapon sway), and firearm recoil kick.
 */
class ShooterCameraRig3D {
    var mode: CameraMode = CameraMode.THIRD_PERSON
    var yawDeg: Float = 0f
    var pitchDeg: Float = -6f

    var adsBlend: Float = 0f
    var modeBlend: Float = 0f
    var recoilPitch: Float = 0f
    var recoilYaw: Float = 0f
    var shakeIntensity: Float = 0f
    private var shakePhase: Float = 0f

    // Track angular turn velocity for natural FPS/TPS weapon lag & head-lead
    var lookDeltaYaw: Float = 0f
    var lookDeltaPitch: Float = 0f
    private var pendingDragYaw: Float = 0f
    private var pendingDragPitch: Float = 0f
    private val swayYawSpring = SpringDamper(0f)
    private val swayPitchSpring = SpringDamper(0f)
    private val fovSpring = SpringDamper(56f)
    var currentFovDeg: Float = 56f
        private set

    val eye = Vec3(0f, 1.8f, -4f)
    val lookTarget = Vec3(0f, 1.5f, 6f)
    val forwardDir = Vec3(0f, 0f, 1f)
    val rightDir = Vec3(1f, 0f, 0f)

    val viewMatrix = FloatArray(16)
    val projectionMatrix = FloatArray(16)
    val viewProjectionMatrix = FloatArray(16)
    val fpsProjectionMatrix = FloatArray(16)
    val frustum = FrustumCuller3D()

    fun rotateByDrag(deltaX: Float, deltaY: Float, sensitivity: Float = 0.24f) {
        val adsScale = 1f - adsBlend * 0.42f
        val dYaw = -deltaX * sensitivity * adsScale
        val dPitch = -deltaY * sensitivity * adsScale
        yawDeg = (yawDeg + dYaw) % 360f
        pitchDeg = (pitchDeg + dPitch).coerceIn(-28f, 34f)
        pendingDragYaw += dYaw
        pendingDragPitch += dPitch
    }

    fun addRecoil(kickPitch: Float, kickYaw: Float) {
        recoilPitch = (recoilPitch + kickPitch).coerceAtMost(9.5f)
        recoilYaw = (recoilYaw + kickYaw).coerceIn(-3.5f, 3.5f)
    }

    fun addShake(amount: Float) {
        shakeIntensity = (shakeIntensity + amount).coerceAtMost(0.95f)
    }

    fun joystickToWorldXZ(joyX: Float, joyY: Float, outVec: Vec3) {
        val rad = Math.toRadians(yawDeg.toDouble())
        val fwdX = sin(rad).toFloat()
        val fwdZ = cos(rad).toFloat()
        val rgtX = -fwdZ
        val rgtZ = fwdX
        val forwardInput = -joyY
        outVec.set(
            fwdX * forwardInput + rgtX * joyX,
            0f,
            fwdZ * forwardInput + rgtZ * joyX
        )
    }

    fun update(
        playerX: Float,
        playerZ: Float,
        headBobX: Float,
        headBobY: Float,
        crouchBlend: Float,
        isAds: Boolean,
        dt: Float,
        aspect: Float,
        springArmCollision: (startX: Float, startZ: Float, desiredX: Float, desiredZ: Float) -> Float,
        playerY: Float = 0f,
        rollBlend: Float = 0f,
        footfallBumpY: Float = 0f
    ) {
        // Compute smoothed angular velocity for TLOU natural weapon/head lag
        val invDt = (1f / dt.coerceAtLeast(0.004f)).coerceAtMost(140f)
        val rawYawVel = (pendingDragYaw * invDt).coerceIn(-260f, 260f)
        val rawPitchVel = (pendingDragPitch * invDt).coerceIn(-180f, 180f)
        pendingDragYaw = 0f
        pendingDragPitch = 0f
        lookDeltaYaw = swayYawSpring.step(rawYawVel, 0.085f, dt)
        lookDeltaPitch = swayPitchSpring.step(rawPitchVel, 0.085f, dt)

        val targetMode = if (mode == CameraMode.FIRST_PERSON) 1f else 0f
        val modeAlpha = 1f - exp((-11f * dt).toDouble()).toFloat()
        modeBlend += (targetMode - modeBlend) * modeAlpha

        val targetAds = if (isAds) 1f else 0f
        val adsAlpha = 1f - exp((-13f * dt).toDouble()).toFloat()
        adsBlend += (targetAds - adsBlend) * adsAlpha

        // Frame-rate independent exponential recoil decay (identical at 60 and 120 FPS)
        val recDecay = exp((-11.5f * dt).toDouble()).toFloat()
        recoilPitch *= recDecay
        recoilYaw *= recDecay

        var sx = 0f
        var sy = 0f
        if (shakeIntensity > 0.004f) {
            shakePhase += dt * 58f
            sx = sin(shakePhase) * shakeIntensity * 0.14f
            sy = cos(shakePhase * 1.37f) * shakeIntensity * 0.12f
            shakeIntensity *= exp((-9.0f * dt).toDouble()).toFloat()
        } else {
            shakeIntensity = 0f
        }

        val effYaw = Math.toRadians((yawDeg + recoilYaw).toDouble())
        val effPitch = Math.toRadians((pitchDeg + recoilPitch).coerceIn(-35f, 42f).toDouble())

        val cosP = cos(effPitch).toFloat()
        val sinP = sin(effPitch).toFloat()
        val sinY = sin(effYaw).toFloat()
        val cosY = cos(effYaw).toFloat()

        forwardDir.set(sinY * cosP, sinP, cosY * cosP)
        rightDir.set(-cosY, 0f, sinY)

        // Cinematic The Last of Us Over-the-Shoulder Third-Person Camera
        val tpsDist = 3.45f - adsBlend * 1.32f - crouchBlend * 0.34f + rollBlend * 0.22f
        val tpsShoulder = 0.56f - adsBlend * 0.10f
        val anchorY = 1.54f + playerY * 0.80f - crouchBlend * 0.44f - rollBlend * 0.34f +
            headBobY * 0.42f + footfallBumpY * 0.48f
        val desiredTpsX = playerX - forwardDir.x * tpsDist + rightDir.x * tpsShoulder
        val desiredTpsY = (anchorY - forwardDir.y * tpsDist + 0.18f).coerceIn(0.45f, 5.8f)
        val desiredTpsZ = playerZ - forwardDir.z * tpsDist + rightDir.z * tpsShoulder

        val hitFraction = springArmCollision(playerX, playerZ, desiredTpsX, desiredTpsZ).coerceIn(0.28f, 1f)
        val tpsX = playerX + (desiredTpsX - playerX) * hitFraction
        val tpsY = anchorY + (desiredTpsY - anchorY) * hitFraction
        val tpsZ = playerZ + (desiredTpsZ - playerZ) * hitFraction

        // First-Person true human eye-level camera
        val fpsX = playerX + rightDir.x * headBobX + forwardDir.x * 0.12f
        val fpsY = 1.65f + playerY - crouchBlend * 0.52f - rollBlend * 0.58f + headBobY + footfallBumpY * 0.65f
        val fpsZ = playerZ + rightDir.z * headBobX + forwardDir.z * 0.12f

        eye.set(
            tpsX + (fpsX - tpsX) * modeBlend + rightDir.x * sx,
            tpsY + (fpsY - tpsY) * modeBlend + sy,
            tpsZ + (fpsZ - tpsZ) * modeBlend + rightDir.z * sx
        )

        lookTarget.set(
            eye.x + forwardDir.x * 30f,
            eye.y + forwardDir.y * 30f,
            eye.z + forwardDir.z * 30f
        )

        Matrix.setLookAtM(
            viewMatrix, 0,
            eye.x, eye.y, eye.z,
            lookTarget.x, lookTarget.y, lookTarget.z,
            0f, 1f, 0f
        )

        // Smooth grounded TLOU FOV (56° TPS / 68° FPS -> tight ADS zoom)
        val baseFov = 56f + modeBlend * 12f
        val targetFov = (baseFov - adsBlend * 18f).coerceIn(36f, 76f)
        currentFovDeg = fovSpring.step(targetFov, 0.13f, dt)

        val safeAspect = aspect.coerceAtLeast(1.1f)
        Matrix.perspectiveM(projectionMatrix, 0, currentFovDeg, safeAspect, 0.12f, 140f)
        Matrix.multiplyMM(viewProjectionMatrix, 0, projectionMatrix, 0, viewMatrix, 0)
        frustum.extractFromVP(viewProjectionMatrix)
        val fpsVmFov = (62f - adsBlend * 14f).coerceIn(46f, 66f)
        Matrix.perspectiveM(fpsProjectionMatrix, 0, fpsVmFov, safeAspect, 0.04f, 12f)
    }
}
