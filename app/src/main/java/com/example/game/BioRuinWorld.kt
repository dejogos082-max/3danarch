package com.example.game

import com.example.data.BaseStructureEntity
import com.example.data.SurvivalSessionEntity
import com.example.engine.BloodDecal3D
import com.example.engine.BloodDecalShader
import com.example.engine.CameraMode
import com.example.engine.Color3
import com.example.engine.InteractiveGrassShader
import com.example.engine.MeshId
import com.example.engine.OmniLight3D
import com.example.engine.Particle3D
import com.example.engine.ShooterCameraRig3D
import com.example.engine.Signal
import com.example.engine.SpringDamper
import com.example.engine.ValleyTerrainMath
import com.example.engine.Vec3
import com.example.engine.WorldEnvironment3D
import java.util.UUID
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Godot-inspired SceneTree Tactical Zombie Shooter Simulation (1st & 3rd Person).
 * Features:
 * - Fully articulated human operator locomotion (Idle/Walk/Sprint/ADS/Recoil/Reload AnimationTree state)
 * - CameraRig3D with FPS & TPS + SpringArm3D collision avoidance
 * - RayCast3D automatic firing on zombie crosshair lock + headshot critical multiplier
 * - 3-weapon arsenal (M4 Assault Rifle, 12G Shotgun, 9mm Pistol) with ammo & reload
 * - Day/Dusk/Night/Dawn wave cycle, Base Building, Crafting, and Interactive Tactical Map Waypoints
 */
class BioRuinWorld {

    companion object {
        const val WORLD_HALF_SIZE = 54f
        const val DAY_CYCLE_SECONDS = 90f
        const val GRID_SNAP = 3.0f
        const val PLAYER_RADIUS = 0.56f

        // Exact 1:1 Native Root Motion speeds (m/s) & durations (s) measured directly from root FBX files!
        const val RM_WALK_SPEED = 1.04f          // FBX/Walk_forwards.fbx (1.30s, 1.36m)
        const val RM_JOG_SPEED = 6.02f           // FBX/Run_jog_forwards.fbx (0.87s, 5.22m)
        const val RM_SPRINT_SPEED = 8.95f        // FBX/Run_sprint.fbx (0.63s, 5.67m)
        const val RM_CROUCH_WALK_SPEED = 0.78f   // FBX/Walk_crouched_forwards.fbx (2.00s, 1.56m)
        const val RM_CROUCH_STRAFE_SPEED = 0.65f // Crouch_Strafe_Star_Take001_Offir.fbx (1.50s, 0.97m)
        const val RM_STAND_TO_WALK_SPEED = 0.58f // Stand_to_Walk_Take001_Offir.fbx (1.30s, 0.76m)
        const val RM_STAND_TO_WALK_DUR = 1.30f
        const val RM_WALK_DUR = 1.30f
        const val RM_JOG_DUR = 0.87f
        const val RM_SPRINT_DUR = 0.63f
        const val RM_CROUCH_WALK_DUR = 2.00f
        const val RM_CROUCH_STRAFE_DUR = 1.50f
        const val RM_LAND_DUR = 1.23f            // FBX/Jump_landing.fbx (1.23s)
        const val RM_ROLL_DUR = 1.43f            // FBX/Dodge_roll.fbx (1.43s, 2.10m)
        const val GROUND_TRACTION_GRIP = 1.10f   // +10% firmer foot-to-ground stride grip (zero skating, never stiff!)
        // Exact 13-point cumulative forward travel (meters) from FBX/Dodge_roll.fbx (0.00s -> 1.43s)
        val ROLL_CURVE_Z = floatArrayOf(
            0.00f, 0.43f, 0.70f, 1.00f, 1.31f, 1.63f, 1.87f,
            2.05f, 2.11f, 2.11f, 2.10f, 2.10f, 2.10f
        )
    }

    val onAutoSaveSignal = Signal<Pair<SurvivalSessionEntity, List<BaseStructureEntity>>>()
    val onGameOverSignal = Signal<GameHudState>()

    class ZombieNode(
        val id: Int,
        val kind: ZombieKind,
        var x: Float,
        var z: Float,
        var facingY: Float,
        var hp: Float,
        val maxHp: Float,
        var attackCooldown: Float = 0f,
        var hitFlash: Float = 0f,
        var animPhase: Float = Random.nextFloat() * 6.28f,
        var hitFlinch: Float = 0f,
        var hitZone: Int = 0, // 0=torso, 1=headshot, 2=left shoulder, 3=right shoulder
        var isDying: Boolean = false,
        var deathProgress: Float = 0f,
        var deathLingerTimer: Float = 0f,
        var deathStyle: Int = 0,
        var idleBlend: Float = 0f,
        var biteBlend: Float = 0f,
        var biteAnimTime: Float = 0f
    )

    class StructureNode(
        val uid: String,
        val type: StructureType,
        val x: Float,
        val z: Float,
        var rotationY: Float,
        var hp: Float,
        val maxHp: Float,
        var level: Int = 1,
        var fireCooldown: Float = 0f,
        var hitFlash: Float = 0f
    )

    class ResourceNode(
        val id: Int,
        val kind: ResourceKind,
        val x: Float,
        val z: Float,
        val amount: Int,
        val bobPhase: Float = Random.nextFloat() * 6.28f
    )

    class TracerNode(
        var x: Float,
        var y: Float,
        var z: Float,
        val vx: Float,
        var vy: Float,
        val vz: Float,
        val yawDeg: Float,
        var pitchDeg: Float,
        val fromTurret: Boolean,
        var life: Float,
        val gravity: Float = 9.8f
    )

    class StaticPropNode(
        val meshId: MeshId,
        val x: Float,
        val z: Float,
        val rotationY: Float,
        val scaleX: Float,
        val scaleY: Float,
        val scaleZ: Float,
        val collisionRadius: Float,
        val isBuilding: Boolean
    )

    val lock = Any()

    val camera = ShooterCameraRig3D()
    var environment = WorldEnvironment3D()
    var graphicsQuality: GraphicsQuality = GraphicsQuality.ULTRA
    var autoFireEnabled: Boolean = true
    var lookSensitivity: Float = 0.24f

    // Human Tactical Operator state & TLOU Skeleton3D AnimationTree parameters
    var playerX = 0f
    var playerY = 0f
    var playerZ = 0f
    var playerVx = 0f
    var playerVy = 0f
    var playerVz = 0f
    private var prevVx = 0f
    private var prevVz = 0f
    var bodyYawDeg = 0f
    var aimYawOffsetDeg = 0f
    var stridePhase = 0f
    var speedRatio = 0f        // 0 = idle, ~0.55 = walk/crouch, 1.0 = sprint
    var localMoveFwd = 0f      // -1..+1 for 8-way BlendSpace2D Foot IK
    var localMoveRight = 0f    // -1..+1 for 8-way BlendSpace2D Foot IK
    var isCrouching = false
        private set
    var crouchBlend = 0f

    enum class JumpPhase { NONE, TAKEOFF, AIR, LANDING }

    // Real 1:1 FBX Mocap Jump (3-phase: TakeOff -> Air -> Landing) & Camera-Aligned 1.43s Dodge Roll
    var isJumping = false
        private set
    var jumpPhase = JumpPhase.NONE
        private set
    var jumpPhaseTime = 0f
    private var jumpLaunched = false
    var jumpAnimTime = 0f
    var jumpBlend = 0f
    var landSquash = 0f
    var isRolling = false
        private set
    var rollAnimTime = 0f
    var rollBlend = 0f
    var rollInvulnTimer = 0f
    var rollCooldown = 0f
    private var rollDirX = 0f
    private var rollDirZ = 1f
    private var rollTargetYaw = 0f
    private val rollDuration = RM_ROLL_DUR
    private val rollStaminaCost = 24f

    // Real 1:1 FBX Mocap Locomotion Clocks & Native Root-Motion Drivers (KinemIQ + Offir!)
    var locoAnimTime = 0f
    var locoGait = 0f          // 0 = Idle, 1 = Walk (1.04m/s), 2 = Jog (6.02m/s), 3 = Sprint (8.95m/s)
    var crouchMoveBlend = 0f   // 0 = CrouchIdle, 1 = CrouchWalk (0.78m/s) / CrouchStrafe (0.65m/s)
    var standToWalkTime = 0f
    var standToWalkBlend = 0f
    var crouchStrafeBlend = 0f
    var hitFlinchTime = 0f
    var hitFlinchBlend = 0f
    var startLungeBlend = 0f
    var pivotCutBlend = 0f
    var hipWeightShift = 0f
    var footfallBumpY = 0f
    // TLOU Omnidirectional 360° Free + Combat Strafe Skeleton3D Layering Parameters
    var hipTurnOffsetDeg = 0f      // Pelvis/legs yaw offset for combat diagonals & lateral strafe
    var upperAimYawDeg = 0f        // Chest/torso target yaw offset relative to body root
    var headGlanceYawDeg = 0f      // Subtle TLOU head/neck glance toward camera or aim target
    var turnBankRollDeg = 0f       // Subtle athletic lateral bank during 360° turning curves
    var strideDirectionSign = 1f   // +1 = forward stepping, -1 = real backward stepping (combat backpedal)
    private var isBackpedaling = false
    private var wasIdleLastFrame = true

    var leanPitchDeg = 0f
    var leanRollDeg = 0f
    var breathTension = 0f
    var combatAlertBlend = 0f
    var weaponSwapProgress = 0f
    var backpackSwayX = 0f
    var backpackSwayY = 0f
    var turnPivotPulse = 0f
    var brakePlantBlend = 0f
    var headBobX = 0f
    var headBobY = 0f
    var playerHp = 120f
    var playerMaxHp = 120f
    var stamina = 100f
    var playerHitFlash = 0f
    var damageVignette = 0f

    // Framerate-independent Critically Damped Spring-Damper Solvers (60–120 FPS identical physics!)
    private val crouchSpring = SpringDamper(0f)
    private val jumpBlendSpring = SpringDamper(0f)
    private val locoGaitSpring = SpringDamper(0f)
    private val crouchMoveSpring = SpringDamper(0f)
    private val crouchStrafeSpring = SpringDamper(0f)
    private val startLungeSpring = SpringDamper(0f)
    private val pivotCutSpring = SpringDamper(0f)
    private val hipWeightSpring = SpringDamper(0f)
    private val hipTurnSpring = SpringDamper(0f)
    private val upperAimSpring = SpringDamper(0f)
    private val headGlanceSpring = SpringDamper(0f)
    private val turnBankSpring = SpringDamper(0f)
    private val leanPitchSpring = SpringDamper(0f)
    private val leanRollSpring = SpringDamper(0f)
    private val breathTensionSpring = SpringDamper(0f)
    private val combatAlertSpring = SpringDamper(0f)
    private val backpackSpringX = SpringDamper(0f)
    private val backpackSpringY = SpringDamper(0f)
    private val brakePlantSpring = SpringDamper(0f)
    private var recentCombatTimer = 0f
    private var pendingWeapon: WeaponType? = null
    private var weaponSwapDuration = 0.50f
    private val joyWorldVec = Vec3()

    // Pre-allocated zero-GC circular ring pool of 128 persistent wet blood pools & directional splatters
    val bloodDecals: Array<BloodDecal3D> = Array(BloodDecalShader.MAX_BLOOD_DECALS) { BloodDecal3D() }
    private var nextBloodDecalIdx = 0

    // Live FPS & Frame-Time telemetry (lock-free volatile)
    @Volatile var liveFps: Int = 60
        private set
    @Volatile var liveFrameTimeMs: Float = 16.6f
        private set

    fun reportRenderPerformance(fps: Float, frameMs: Float) {
        liveFps = round(fps).toInt().coerceIn(1, 240)
        liveFrameTimeMs = frameMs.coerceIn(1f, 200f)
    }

    // Pre-allocated zero-GC OmniLight3D pool (8 lights max)
    val activeLightPool: List<OmniLight3D> = List(8) { OmniLight3D() }
    // Pre-allocated zero-GC Interactive 3D Grass contact interactors (Player + up to 23 nearest Zombies)
    val grassInteractors: FloatArray = FloatArray(InteractiveGrassShader.MAX_INTERACTORS * 4)

    // Arsenal & Shooting state
    var activeWeapon = WeaponType.ASSAULT_RIFLE
    private val magAmmo = mutableMapOf(
        WeaponType.ASSAULT_RIFLE to WeaponType.ASSAULT_RIFLE.magSize,
        WeaponType.SHOTGUN to WeaponType.SHOTGUN.magSize,
        WeaponType.PISTOL to WeaponType.PISTOL.magSize
    )
    private val reserveAmmo = mutableMapOf(
        WeaponType.ASSAULT_RIFLE to WeaponType.ASSAULT_RIFLE.startReserve,
        WeaponType.SHOTGUN to WeaponType.SHOTGUN.startReserve,
        WeaponType.PISTOL to WeaponType.PISTOL.startReserve
    )
    var isAds = false
    var isManualFiring = false
        private set
    var fireCooldown = 0f
    var isReloading = false
    var reloadTimer = 0f
    var reloadDuration = 1.6f
    var weaponRecoilAnim = 0f
    var muzzleFlashTimer = 0f
    var muzzleFlashPos = Vec3()

    // RayCast3D crosshair lock & hitmarker state
    var targetLockedZombieId: Int? = null
    var targetLockedHeadshot: Boolean = false
    var hitMarkerAlpha: Float = 0f
    var hitMarkerHeadshot: Boolean = false

    // Survival resources & Crafting upgrades
    var ammoParts = 40
    var scrap = 40
    var concrete = 40
    var armorLevel = 0
    var weaponModLevel = 0
    var reloadLevel = 0
    var turretLevel = 0

    // Wave & Day/Night cycle
    var wave = 1
    var timeOfDay = 0.12f
    var currentPhase = DayPhase.DAY
    var zombiesKilled = 0
    var headshots = 0
    var survivedTime = 0f
    var isPaused = false
    var isGameOver = false

    // Input & Timers
    private var joyX = 0f
    private var joyY = 0f
    private var spawnAccumulator = 0f
    private var resourceSpawnAccumulator = 0f
    private var worldTime = 0f
    private var nextEntityId = 1
    private var bannerText: String? = null
    private var bannerDanger: Boolean = false
    private var bannerTimer: Float = 0f

    // Base Building
    var buildModeActive = false
    var selectedStructure = StructureType.BARRICADE_WALL
    var previewX = 0f
    var previewZ = 0f
    var previewValid = false

    // Interactive Tactical Map 3D Waypoint
    var waypointX: Float? = null
    var waypointZ: Float? = null

    val staticProps = mutableListOf<StaticPropNode>()
    val zombies = mutableListOf<ZombieNode>()
    val structures = mutableListOf<StructureNode>()
    val resources = mutableListOf<ResourceNode>()
    val tracers = mutableListOf<TracerNode>()
    val particles = mutableListOf<Particle3D>()

    init {
        buildTlouValleyLayout()
        resetNewRun()
    }

    /**
     * Constructs a lush Pacific Northwest The Last of Us overgrown valley:
     * - Overgrown concrete ruins set naturally off the winding dirt trails
     * - Dense perimeter & meadow pine groves (Douglas firs)
     * - Mossy granite boulder outcrops & fallen pine logs for tactical cover
     * - Rusted overgrown vehicles along the old muddy valley road
     */
    private fun buildTlouValleyLayout() {
        staticProps.clear()

        fun clearOfCampAndTrails(px: Float, pz: Float, minPad: Float, allowNearTrail: Boolean = false): Boolean {
            if (hypot(px, pz) < 9.5f + minPad) return false
            if (hypot(px + 6f, pz - 6f) < 6.5f + minPad) return false
            if (hypot(px - 3.8f, pz - 5.5f) < 4.5f + minPad) return false
            if (!allowNearTrail && ValleyTerrainMath.trailMask(px, pz) > 0.34f) return false
            for (existing in staticProps) {
                if (hypot(existing.x - px, existing.z - pz) < existing.collisionRadius + minPad + 1.4f) return false
            }
            return true
        }

        // 1. Overgrown Concrete Ruins & Outpost Shells (TLOU Seattle/Jackson aesthetic)
        val ruins = listOf(
            Triple(-24f, -24f, 18f), Triple(25f, -23f, 102f),
            Triple(-25f, 24f, 194f), Triple(26f, 25f, 280f),
            Triple(-40f, -12f, 26f), Triple(41f, 14f, 205f),
            Triple(-16f, -40f, 82f), Triple(18f, 41f, 255f),
            Triple(-20f, 13f, 94f), Triple(21f, -14f, 8f)
        )
        ruins.forEachIndexed { idx, (bx, bz, rot) ->
            val sc = 0.88f + (idx % 3) * 0.14f
            staticProps.add(
                StaticPropNode(
                    meshId = MeshId.RUIN_BUILDING,
                    x = bx, z = bz, rotationY = rot,
                    scaleX = sc, scaleY = sc * (0.90f + (idx % 2) * 0.22f), scaleZ = sc,
                    collisionRadius = 2.55f * sc,
                    isBuilding = true
                )
            )
        }

        // 2. Rusted Overgrown Vehicles along the old valley trail
        val cars = listOf(
            Triple(-10.5f, -12f, 28f), Triple(11.5f, 13f, -52f),
            Triple(-22f, 4.5f, 84f), Triple(22.5f, -5.5f, -96f),
            Triple(6.5f, -26f, 16f), Triple(-8.5f, 28f, 168f)
        )
        cars.forEach { (cx, cz, rot) ->
            staticProps.add(
                StaticPropNode(
                    meshId = MeshId.WRECKED_CAR,
                    x = cx, z = cz, rotationY = rot,
                    scaleX = 1.0f, scaleY = 1.0f, scaleZ = 1.0f,
                    collisionRadius = 1.52f,
                    isBuilding = false
                )
            )
        }

        // 3. Mossy Granite Boulders & Natural Cover Outcrops
        val boulderCoords = listOf(
            Triple(10.5f, -7.5f, 1.15f), Triple(-13.5f, 14.5f, 1.32f),
            Triple(15.5f, 8.5f, 1.24f), Triple(-15.0f, -18.0f, 1.40f),
            Triple(28.5f, -9.5f, 1.55f), Triple(-29.5f, 10.5f, 1.48f),
            Triple(13.0f, 29.5f, 1.38f), Triple(-14.5f, -31.0f, 1.42f),
            Triple(34.0f, 28.0f, 1.65f), Triple(-34.5f, -29.0f, 1.60f),
            Triple(36.0f, -26.5f, 1.52f), Triple(-35.0f, 29.5f, 1.46f),
            Triple(-7.5f, 17.5f, 1.08f), Triple(8.5f, -19.5f, 1.18f),
            Triple(-31.0f, -6.0f, 1.36f), Triple(31.5f, 4.5f, 1.30f),
            Triple(4.0f, 35.5f, 1.44f), Triple(-4.5f, -36.5f, 1.40f)
        )
        boulderCoords.forEachIndexed { idx, (rx, rz, sc) ->
            if (clearOfCampAndTrails(rx, rz, 1.2f * sc, allowNearTrail = false)) {
                staticProps.add(
                    StaticPropNode(
                        meshId = MeshId.MOSSY_BOULDER,
                        x = rx, z = rz, rotationY = (idx * 53f) % 360f,
                        scaleX = sc, scaleY = sc * (0.82f + (idx % 3) * 0.14f), scaleZ = sc * 0.92f,
                        collisionRadius = 1.18f * sc,
                        isBuilding = false
                    )
                )
            }
        }

        // 4. Mossy Fallen Pine Logs (organic woodland waist-high cover)
        val logCoords = listOf(
            Triple(11.5f, 3.2f, 24f), Triple(-14.0f, -5.5f, 118f),
            Triple(-16.5f, 20.5f, 52f), Triple(17.5f, -21.0f, 146f),
            Triple(-28.0f, -15.5f, 75f), Triple(29.0f, 17.5f, 12f),
            Triple(9.5f, 21.5f, 162f), Triple(-11.0f, -24.5f, 38f)
        )
        logCoords.forEach { (lx, lz, rot) ->
            if (clearOfCampAndTrails(lx, lz, 1.1f, allowNearTrail = false)) {
                staticProps.add(
                    StaticPropNode(
                        meshId = MeshId.FALLEN_LOG,
                        x = lx, z = lz, rotationY = rot,
                        scaleX = 1.0f, scaleY = 1.0f, scaleZ = 1.0f,
                        collisionRadius = 1.10f,
                        isBuilding = false
                    )
                )
            }
        }

        // 5. Pacific Northwest Evergreen Pine Groves (mid-valley clusters + rich perimeter forest!)
        val detRng = Random(42077)
        // Perimeter ring forest framing the valley floor into the distant hills
        for (i in 0 until 34) {
            val angle = (i / 34f) * (2f * PI.toFloat()) + (detRng.nextFloat() - 0.5f) * 0.12f
            val dist = 41.5f + detRng.nextFloat() * 10.5f
            val tx = cos(angle) * dist
            val tz = sin(angle) * dist
            val sc = 0.95f + detRng.nextFloat() * 0.58f
            if (clearOfCampAndTrails(tx, tz, 0.85f * sc, allowNearTrail = false)) {
                staticProps.add(
                    StaticPropNode(
                        meshId = MeshId.PINE_TREE,
                        x = tx, z = tz, rotationY = detRng.nextFloat() * 360f,
                        scaleX = sc, scaleY = sc * (0.94f + detRng.nextFloat() * 0.24f), scaleZ = sc,
                        collisionRadius = 0.78f * sc,
                        isBuilding = false
                    )
                )
            }
        }
        // Interior woodland clusters framing clearings, trails, and overgrown ruins
        val interiorPines = listOf(
            Pair(-12.5f, 8.5f), Pair(-15.5f, 11.2f), Pair(-10.2f, 22.5f),
            Pair(13.5f, -12.5f), Pair(16.8f, -15.0f), Pair(12.2f, 18.8f),
            Pair(-18.5f, -9.2f), Pair(-21.2f, -13.0f), Pair(22.5f, 9.5f),
            Pair(25.2f, 12.8f), Pair(-29.5f, -1.5f), Pair(29.8f, -16.5f),
            Pair(-6.8f, -18.5f), Pair(7.2f, 24.5f), Pair(-23.0f, 33.5f),
            Pair(24.0f, -33.5f), Pair(-33.5f, 18.5f), Pair(34.5f, -14.0f),
            Pair(-17.0f, -32.0f), Pair(18.5f, 31.5f), Pair(-35.5f, -20.5f),
            Pair(35.0f, 21.5f), Pair(-9.2f, 34.5f), Pair(10.8f, -34.5f)
        )
        interiorPines.forEachIndexed { idx, (tx, tz) ->
            val sc = 0.86f + (idx % 4) * 0.16f
            if (clearOfCampAndTrails(tx, tz, 0.82f * sc, allowNearTrail = false)) {
                staticProps.add(
                    StaticPropNode(
                        meshId = MeshId.PINE_TREE,
                        x = tx, z = tz, rotationY = (idx * 67f) % 360f,
                        scaleX = sc, scaleY = sc * (0.95f + (idx % 3) * 0.12f), scaleZ = sc,
                        collisionRadius = 0.78f * sc,
                        isBuilding = false
                    )
                )
            }
        }
    }

    fun resetNewRun() = synchronized(lock) {
        playerX = 0f
        playerY = 0f
        playerZ = 0f
        playerVx = 0f
        playerVy = 0f
        playerVz = 0f
        prevVx = 0f
        prevVz = 0f
        camera.yawDeg = 0f
        camera.pitchDeg = -4f
        camera.mode = CameraMode.THIRD_PERSON
        bodyYawDeg = 0f
        aimYawOffsetDeg = 0f
        stridePhase = 0f
        speedRatio = 0f
        localMoveFwd = 0f
        localMoveRight = 0f
        isCrouching = false
        crouchBlend = 0f
        isJumping = false
        jumpPhase = JumpPhase.NONE
        jumpPhaseTime = 0f
        jumpLaunched = false
        jumpAnimTime = 0f
        jumpBlend = 0f
        landSquash = 0f
        isRolling = false
        rollAnimTime = 0f
        rollBlend = 0f
        rollInvulnTimer = 0f
        rollCooldown = 0f
        locoAnimTime = 0f
        locoGait = 0f
        crouchMoveBlend = 0f
        standToWalkTime = 0f
        standToWalkBlend = 0f
        crouchStrafeBlend = 0f
        hitFlinchTime = 0f
        hitFlinchBlend = 0f
        startLungeBlend = 0f
        pivotCutBlend = 0f
        hipWeightShift = 0f
        footfallBumpY = 0f
        hipTurnOffsetDeg = 0f
        upperAimYawDeg = 0f
        headGlanceYawDeg = 0f
        turnBankRollDeg = 0f
        strideDirectionSign = 1f
        isBackpedaling = false
        wasIdleLastFrame = true
        leanPitchDeg = 0f
        leanRollDeg = 0f
        breathTension = 0f
        combatAlertBlend = 0f
        weaponSwapProgress = 0f
        backpackSwayX = 0f
        backpackSwayY = 0f
        recentCombatTimer = 0f
        pendingWeapon = null
        turnPivotPulse = 0f
        crouchSpring.reset(0f)
        jumpBlendSpring.reset(0f)
        locoGaitSpring.reset(0f)
        crouchMoveSpring.reset(0f)
        crouchStrafeSpring.reset(0f)
        startLungeSpring.reset(0f)
        hipTurnSpring.reset(0f)
        upperAimSpring.reset(0f)
        headGlanceSpring.reset(0f)
        turnBankSpring.reset(0f)
        pivotCutSpring.reset(0f)
        hipWeightSpring.reset(0f)
        leanPitchSpring.reset(0f)
        leanRollSpring.reset(0f)
        breathTensionSpring.reset(0f)
        combatAlertSpring.reset(0f)
        backpackSpringX.reset(0f)
        backpackSpringY.reset(0f)

        armorLevel = 0
        weaponModLevel = 0
        reloadLevel = 0
        turretLevel = 0
        playerMaxHp = 120f
        playerHp = 120f
        stamina = 100f
        playerHitFlash = 0f
        damageVignette = 0f

        activeWeapon = WeaponType.ASSAULT_RIFLE
        WeaponType.entries.forEach { w ->
            magAmmo[w] = w.magSize
            reserveAmmo[w] = w.startReserve
        }
        isAds = false
        isManualFiring = false
        isReloading = false
        reloadTimer = 0f
        fireCooldown = 0f
        weaponRecoilAnim = 0f
        muzzleFlashTimer = 0f

        ammoParts = 42
        scrap = 42
        concrete = 42
        wave = 1
        timeOfDay = 0.12f
        currentPhase = DayPhase.DAY
        zombiesKilled = 0
        headshots = 0
        survivedTime = 0f
        isPaused = false
        isGameOver = false
        buildModeActive = false
        waypointX = null
        waypointZ = null

        zombies.clear()
        structures.clear()
        resources.clear()
        tracers.clear()
        particles.clear()
        clearBloodDecals()
        stridePhase = 0f
        brakePlantBlend = 0f
        brakePlantSpring.reset(0f)
        playerY = 0f
        playerVy = 0f
        isJumping = false
        jumpAnimTime = 0f
        jumpBlend = 0f
        jumpBlendSpring.reset(0f)
        landSquash = 0f
        isRolling = false
        rollAnimTime = 0f
        rollBlend = 0f
        rollInvulnTimer = 0f
        rollCooldown = 0f

        // Forward tactical safe bunker, floodlight, and solid matte sentry turret at the valley clearing!
        structures.add(
            StructureNode(
                uid = UUID.randomUUID().toString(),
                type = StructureType.SHELTER_BUNKER,
                x = -6f, z = 6f, rotationY = 135f,
                hp = StructureType.SHELTER_BUNKER.maxHp,
                maxHp = StructureType.SHELTER_BUNKER.maxHp
            )
        )
        structures.add(
            StructureNode(
                uid = UUID.randomUUID().toString(),
                type = StructureType.SOLAR_FLOODLIGHT,
                x = -3f, z = 9f, rotationY = 150f,
                hp = StructureType.SOLAR_FLOODLIGHT.maxHp,
                maxHp = StructureType.SOLAR_FLOODLIGHT.maxHp
            )
        )
        structures.add(
            StructureNode(
                uid = UUID.randomUUID().toString(),
                type = StructureType.PLASMA_TURRET,
                x = 3.8f, z = 5.5f, rotationY = 0f,
                hp = StructureType.PLASMA_TURRET.maxHp,
                maxHp = StructureType.PLASMA_TURRET.maxHp
            )
        )

        repeat(30) { spawnResourceNode() }
        // Place 2 initial infected down the avenue ahead so player sees immediate targets
        zombies.add(ZombieNode(nextEntityId++, ZombieKind.WALKER, 1.5f, 16f, 180f, ZombieKind.WALKER.maxHp, ZombieKind.WALKER.maxHp))
        zombies.add(ZombieNode(nextEntityId++, ZombieKind.WALKER, -3.5f, 21f, 180f, ZombieKind.WALKER.maxHp, ZombieKind.WALKER.maxHp))
        repeat(4) { spawnZombie(isNightHorde = false) }

        showBanner("DIA 1 • ARRASTE PARA MIRAR (TIRO AUTOMÁTICO ATIVO)", false, 4.5f)
        updateDayNightEnvironment()
    }

    fun restoreFromSnapshot(
        session: SurvivalSessionEntity,
        savedStructures: List<BaseStructureEntity>
    ) = synchronized(lock) {
        playerX = session.playerX.coerceIn(-WORLD_HALF_SIZE + 4f, WORLD_HALF_SIZE - 4f)
        playerZ = session.playerZ.coerceIn(-WORLD_HALF_SIZE + 4f, WORLD_HALF_SIZE - 4f)
        camera.yawDeg = session.cameraYaw
        bodyYawDeg = session.cameraYaw
        camera.mode = runCatching { CameraMode.valueOf(session.cameraMode) }.getOrDefault(CameraMode.THIRD_PERSON)

        armorLevel = session.armorLevel
        weaponModLevel = session.weaponModLevel
        reloadLevel = session.reloadLevel
        turretLevel = session.turretLevel
        playerMaxHp = 120f + armorLevel * 30f
        playerHp = session.hp.coerceIn(10f, playerMaxHp)
        stamina = 100f

        activeWeapon = runCatching { WeaponType.valueOf(session.activeWeapon) }.getOrDefault(WeaponType.ASSAULT_RIFLE)
        magAmmo[WeaponType.ASSAULT_RIFLE] = session.rifleMag
        reserveAmmo[WeaponType.ASSAULT_RIFLE] = session.rifleReserve
        magAmmo[WeaponType.SHOTGUN] = session.shotgunMag
        reserveAmmo[WeaponType.SHOTGUN] = session.shotgunReserve
        magAmmo[WeaponType.PISTOL] = session.pistolMag
        reserveAmmo[WeaponType.PISTOL] = session.pistolReserve

        ammoParts = session.ammoParts
        scrap = session.scrap
        concrete = session.concrete
        wave = session.wave.coerceAtLeast(1)
        timeOfDay = session.timeOfDay.coerceIn(0f, 0.99f)
        zombiesKilled = session.zombiesKilled
        headshots = session.headshots
        isPaused = false
        isGameOver = false
        buildModeActive = false
        isReloading = false

        zombies.clear()
        tracers.clear()
        particles.clear()
        clearBloodDecals()
        resources.clear()
        structures.clear()
        stridePhase = 0f
        brakePlantBlend = 0f
        brakePlantSpring.reset(0f)
        playerY = 0f
        playerVy = 0f
        isJumping = false
        jumpPhase = JumpPhase.NONE
        jumpPhaseTime = 0f
        jumpLaunched = false
        jumpAnimTime = 0f
        jumpBlend = 0f
        jumpBlendSpring.reset(0f)
        landSquash = 0f
        isRolling = false
        rollAnimTime = 0f
        rollBlend = 0f
        rollInvulnTimer = 0f
        rollCooldown = 0f
        locoAnimTime = 0f
        locoGait = 0f
        crouchMoveBlend = 0f
        standToWalkTime = 0f
        standToWalkBlend = 0f
        crouchStrafeBlend = 0f
        hitFlinchTime = 0f
        hitFlinchBlend = 0f
        startLungeBlend = 0f
        pivotCutBlend = 0f
        hipWeightShift = 0f
        footfallBumpY = 0f
        hipTurnOffsetDeg = 0f
        upperAimYawDeg = 0f
        headGlanceYawDeg = 0f
        turnBankRollDeg = 0f
        strideDirectionSign = 1f
        isBackpedaling = false
        wasIdleLastFrame = true
        locoGaitSpring.reset(0f)
        crouchMoveSpring.reset(0f)
        crouchStrafeSpring.reset(0f)
        startLungeSpring.reset(0f)
        pivotCutSpring.reset(0f)
        hipWeightSpring.reset(0f)
        hipTurnSpring.reset(0f)
        upperAimSpring.reset(0f)
        headGlanceSpring.reset(0f)
        turnBankSpring.reset(0f)

        savedStructures.forEach { e ->
            val stType = runCatching { StructureType.valueOf(e.type) }.getOrNull() ?: return@forEach
            structures.add(
                StructureNode(
                    uid = e.uid, type = stType,
                    x = e.posX, z = e.posZ, rotationY = e.rotationY,
                    hp = e.hp.coerceIn(1f, e.maxHp), maxHp = e.maxHp, level = e.level
                )
            )
        }
        repeat(28) { spawnResourceNode() }
        repeat(4 + wave) { spawnZombie(isNightHorde = currentPhase == DayPhase.NIGHT) }
        updateDayNightEnvironment()
        showBanner("EXPEDIÇÃO RETOMADA • ONDA $wave", false, 3.0f)
    }

    fun setJoystickInput(x: Float, y: Float) = synchronized(lock) {
        joyX = x.coerceIn(-1f, 1f)
        joyY = y.coerceIn(-1f, 1f)
    }

    fun rotateCamera(dx: Float, dy: Float) = synchronized(lock) {
        if (!isPaused && !isGameOver) {
            camera.rotateByDrag(dx, dy, lookSensitivity)
        }
    }

    fun toggleCameraMode() = synchronized(lock) {
        camera.mode = if (camera.mode == CameraMode.THIRD_PERSON) {
            CameraMode.FIRST_PERSON
        } else {
            CameraMode.THIRD_PERSON
        }
        showBanner("CÂMERA: ${camera.mode.shortLabelPt}", false, 1.8f)
    }

    fun toggleAds() = synchronized(lock) {
        isAds = !isAds
    }

    fun toggleCrouch(): Unit = synchronized(lock) {
        if (isRolling || isJumping) return
        isCrouching = !isCrouching
        // Physical impulse to survivor backpack when dropping into or rising from tactical crouch!
        backpackSpringY.impulse(if (isCrouching) -3.4f else 2.8f)
    }

    /** Triggers pure 1:1 3-phase KinemIQ Jump (Jump_take_off -> Jump_in_the_air -> Jump_landing)! */
    fun triggerJump(): Unit = synchronized(lock) {
        if (isPaused || isGameOver || isRolling || jumpPhase != JumpPhase.NONE || playerY > 0.03f) return
        isCrouching = false
        isJumping = true
        jumpPhase = JumpPhase.TAKEOFF
        jumpPhaseTime = 0f
        jumpAnimTime = 0f
        jumpLaunched = false
        backpackSpringY.impulse(2.4f)
    }

    /**
     * Triggers exact 1:1 KinemIQ Dodge Roll (1.43s, 2.10m native Root Motion curve) strictly in
     * the EXACT direction the camera is facing!
     */
    fun triggerRoll(): Unit = synchronized(lock) {
        if (isPaused || isGameOver || isRolling || jumpPhase != JumpPhase.NONE || playerY > 0.03f) return
        if (rollCooldown > 0f || stamina < rollStaminaCost) return

        stamina = max(0f, stamina - rollStaminaCost)
        isAds = false
        isCrouching = false
        if (isReloading) {
            isReloading = false
            reloadTimer = 0f
        }

        // ALWAYS roll straight forward along the camera's current horizontal facing direction!
        rollTargetYaw = camera.yawDeg
        val camRad = Math.toRadians(rollTargetYaw.toDouble())
        rollDirX = sin(camRad).toFloat()
        rollDirZ = cos(camRad).toFloat()
        bodyYawDeg = rollTargetYaw
        aimYawOffsetDeg = 0f
        hipTurnOffsetDeg = 0f
        upperAimYawDeg = 0f
        headGlanceYawDeg = 0f
        turnBankRollDeg = 0f
        strideDirectionSign = 1f
        isBackpedaling = false
        hipTurnSpring.reset(0f)
        upperAimSpring.reset(0f)
        headGlanceSpring.reset(0f)
        turnBankSpring.reset(0f)

        isRolling = true
        rollAnimTime = 0f
        rollBlend = 0.14f
        rollInvulnTimer = 0.85f
        rollCooldown = 1.62f
        backpackSpringY.impulse(-3.2f)
        camera.addShake(0.08f)
        spawnFootstepSplash(playerX, playerZ, 1.0f, 0f)
    }

    fun setManualFiring(firing: Boolean) = synchronized(lock) {
        isManualFiring = firing
    }

    fun selectWeapon(weapon: WeaponType): Unit = synchronized(lock) {
        if (activeWeapon == weapon && pendingWeapon == null) return
        if (pendingWeapon == weapon) return
        // Launch smooth TLOU animated holster/sling -> swap -> draw choreography!
        pendingWeapon = weapon
        weaponSwapProgress = 0.001f
        isReloading = false
        reloadTimer = 0f
        fireCooldown = 0.25f
        backpackSpringX.impulse(-1.8f)
    }

    fun triggerReload(): Unit = synchronized(lock) {
        if (isReloading || isGameOver) return
        val curMag = magAmmo[activeWeapon] ?: 0
        val curRes = reserveAmmo[activeWeapon] ?: 0
        if (curMag >= activeWeapon.magSize || curRes <= 0) return
        isReloading = true
        reloadDuration = (activeWeapon.reloadSeconds / (1f + reloadLevel * 0.14f)).coerceAtLeast(0.55f)
        reloadTimer = reloadDuration
    }

    fun setWaypoint(wx: Float?, wz: Float?) = synchronized(lock) {
        if (wx == null || wz == null) {
            waypointX = null; waypointZ = null
        } else {
            waypointX = wx.coerceIn(-WORLD_HALF_SIZE + 2f, WORLD_HALF_SIZE - 2f)
            waypointZ = wz.coerceIn(-WORLD_HALF_SIZE + 2f, WORLD_HALF_SIZE - 2f)
            showBanner("WAYPOINT 3D MARCADO NO SETOR", false, 2.0f)
        }
    }

    fun toggleBuildMode(structure: StructureType? = null) = synchronized(lock) {
        if (structure != null) {
            selectedStructure = structure
            buildModeActive = true
        } else {
            buildModeActive = !buildModeActive
        }
        updateBuildPreview()
    }

    fun selectStructure(structure: StructureType) = synchronized(lock) {
        selectedStructure = structure
        buildModeActive = true
        updateBuildPreview()
    }

    fun confirmBuildStructure(): Boolean = synchronized(lock) {
        if (!buildModeActive || isGameOver) return false
        updateBuildPreview()
        if (!previewValid) {
            showBanner("LOCAL BLOQUEADO OU RECURSOS INSUFICIENTES", true, 2.0f)
            return false
        }
        val st = selectedStructure
        ammoParts -= st.ammoPartsCost
        scrap -= st.scrapCost
        concrete -= st.concreteCost
        structures.add(
            StructureNode(
                uid = UUID.randomUUID().toString(),
                type = st,
                x = previewX,
                z = previewZ,
                rotationY = round(camera.yawDeg / 45f) * 45f,
                hp = st.maxHp,
                maxHp = st.maxHp
            )
        )
        spawnBurst(previewX, 0.8f, previewZ, Color3(0.96f, 0.65f, 0.14f), 14)
        camera.addShake(0.22f)
        showBanner("${st.titlePt.uppercase()} POSICIONADO!", false, 2.2f)
        emitAutoSave()
        return true
    }

    fun craftRecipe(recipe: CraftRecipeId): Boolean = synchronized(lock) {
        if (isGameOver) return false
        val currentLvl = when (recipe) {
            CraftRecipeId.BALLISTIC_VEST -> armorLevel
            CraftRecipeId.WEAPON_MODS -> weaponModLevel
            CraftRecipeId.TACTICAL_RELOAD -> reloadLevel
            CraftRecipeId.TURRET_OVERCLOCK -> turretLevel
            else -> 0
        }
        if (!recipe.isConsumable && currentLvl >= recipe.maxLevel) return false
        val (ca, cs, cc) = recipe.costForLevel(currentLvl)
        if (ammoParts < ca || scrap < cs || concrete < cc) return false

        ammoParts -= ca
        scrap -= cs
        concrete -= cc

        when (recipe) {
            CraftRecipeId.BALLISTIC_VEST -> {
                armorLevel++
                playerMaxHp = 120f + armorLevel * 30f
                playerHp = min(playerMaxHp, playerHp + 35f)
                showBanner("COLETE KEVLAR NV.$armorLevel EQUIPADO!", false, 2.4f)
            }
            CraftRecipeId.WEAPON_MODS -> {
                weaponModLevel++
                showBanner("MUNIÇÃO PERFURANTE NV.$weaponModLevel ATIVA!", false, 2.4f)
            }
            CraftRecipeId.TACTICAL_RELOAD -> {
                reloadLevel++
                showBanner("RECARGA & MOBILIDADE NV.$reloadLevel!", false, 2.4f)
            }
            CraftRecipeId.TURRET_OVERCLOCK -> {
                turretLevel++
                showBanner("TORRES AUTOMÁTICAS MK.II NV.$turretLevel!", false, 2.4f)
            }
            CraftRecipeId.CRAFT_AMMO_CRATE -> {
                reserveAmmo[WeaponType.ASSAULT_RIFLE] = (reserveAmmo[WeaponType.ASSAULT_RIFLE] ?: 0) + 90
                reserveAmmo[WeaponType.SHOTGUN] = (reserveAmmo[WeaponType.SHOTGUN] ?: 0) + 24
                reserveAmmo[WeaponType.PISTOL] = (reserveAmmo[WeaponType.PISTOL] ?: 0) + 60
                showBanner("MUNIÇÃO REABASTECIDA PARA TODAS AS ARMAS!", false, 2.4f)
            }
            CraftRecipeId.MEDKIT_TRAUMA -> {
                playerHp = min(playerMaxHp, playerHp + playerMaxHp * 0.70f)
                showBanner("KIT MÉDICO APLICADO • SAÚDE RESTAURADA", false, 2.2f)
            }
            CraftRecipeId.SHELTER_REPAIR_KIT -> {
                structures.forEach { it.hp = it.maxHp }
                showBanner("TODAS AS ESTRUTURAS DA BASE REPARADAS!", false, 2.4f)
            }
        }
        emitAutoSave()
        return true
    }

    /** Fixed-step Godot _physicsProcess(delta) executed on GL thread. */
    fun step(rawDt: Float, aspect: Float): Unit = synchronized(lock) {
        val dt = rawDt.coerceIn(0.001f, 0.05f)
        worldTime += dt

        if (bannerTimer > 0f) {
            bannerTimer -= dt
            if (bannerTimer <= 0f) bannerText = null
        }

        if (isPaused || isGameOver) {
            camera.update(
                playerX, playerZ, headBobX, headBobY, crouchBlend, isAds, dt, aspect,
                ::springArmRayFraction, playerY, rollBlend, footfallBumpY
            )
            return
        }

        survivedTime += dt
        if (fireCooldown > 0f) fireCooldown = max(0f, fireCooldown - dt)
        if (playerHitFlash > 0f) playerHitFlash = max(0f, playerHitFlash - dt * 3.5f)
        if (damageVignette > 0f) damageVignette = max(0f, damageVignette - dt * 2.2f)
        if (hitMarkerAlpha > 0f) hitMarkerAlpha = max(0f, hitMarkerAlpha - dt * 4.5f)
        if (muzzleFlashTimer > 0f) muzzleFlashTimer = max(0f, muzzleFlashTimer - dt)
        if (recentCombatTimer > 0f) recentCombatTimer = max(0f, recentCombatTimer - dt)
        weaponRecoilAnim *= exp((-14.5f * dt).toDouble()).toFloat()

        updateWeaponSwap(dt)
        updateReload(dt)
        updateDayNightCycle(dt)
        updateOperatorLocomotion(dt)
        updateResources()
        updateStructuresAndTurrets(dt)
        updateZombies(dt)
        updateTracers(dt)
        updateParticles(dt)
        updateBloodDecals(dt)

        // Update FPS/TPS Camera3D BEFORE crosshair RayCast3D so aiming is frame-accurate!
        camera.update(
            playerX, playerZ, headBobX, headBobY, crouchBlend, isAds, dt, aspect,
            ::springArmRayFraction, playerY, rollBlend, footfallBumpY
        )

        updateCrosshairRayCastAndAutoFire()
        if (buildModeActive) updateBuildPreview()

        val wx = waypointX
        val wz = waypointZ
        if (wx != null && wz != null && hypot(wx - playerX, wz - playerZ) < 2.8f) {
            waypointX = null
            waypointZ = null
            showBanner("SETOR DO WAYPOINT ALCANÇADO", false, 2.0f)
        }
    }

    private fun updateWeaponSwap(dt: Float) {
        if (weaponSwapProgress <= 0f) return
        val prev = weaponSwapProgress
        weaponSwapProgress += dt / weaponSwapDuration
        // Switch equipped firearm seamlessly at exact holster/backpack sling apex (0.50)!
        if (prev < 0.5f && weaponSwapProgress >= 0.5f) {
            pendingWeapon?.let {
                activeWeapon = it
                pendingWeapon = null
                backpackSpringY.impulse(2.2f)
            }
        }
        if (weaponSwapProgress >= 1f) {
            weaponSwapProgress = 0f
            pendingWeapon?.let {
                activeWeapon = it
                pendingWeapon = null
            }
        }
    }

    private fun updateReload(dt: Float) {
        if (!isReloading) return
        reloadTimer -= dt
        if (reloadTimer <= 0f) {
            isReloading = false
            reloadTimer = 0f
            val curMag = magAmmo[activeWeapon] ?: 0
            val curRes = reserveAmmo[activeWeapon] ?: 0
            val needed = activeWeapon.magSize - curMag
            val loaded = min(needed, curRes)
            magAmmo[activeWeapon] = curMag + loaded
            reserveAmmo[activeWeapon] = curRes - loaded
        }
    }

    private fun updateOperatorLocomotion(dt: Float) {
        if (rollCooldown > 0f) rollCooldown = max(0f, rollCooldown - dt)
        if (rollInvulnTimer > 0f) rollInvulnTimer = max(0f, rollInvulnTimer - dt)
        if (landSquash > 0.005f) landSquash *= exp((-10.5f * dt).toDouble()).toFloat() else landSquash = 0f
        if (abs(footfallBumpY) > 0.0005f) footfallBumpY *= exp((-15f * dt).toDouble()).toFloat() else footfallBumpY = 0f

        // Real KinemIQ Hit-to-Chest Flinch mocap timer (0.32s duration)
        if (hitFlinchBlend > 0.001f || hitFlinchTime > 0f) {
            hitFlinchTime += dt
            val hitDur = 0.34f
            if (hitFlinchTime >= hitDur) {
                hitFlinchTime = 0f
                hitFlinchBlend = 0f
            } else {
                val frac = (hitFlinchTime / hitDur).coerceIn(0f, 1f)
                hitFlinchBlend = when {
                    frac < 0.18f -> frac / 0.18f
                    frac > 0.65f -> (1f - frac) / 0.35f
                    else -> 1f
                }
            }
        }

        camera.joystickToWorldXZ(joyX, joyY, joyWorldVec)
        val wx = joyWorldVec.x
        val wz = joyWorldVec.z
        val inputMag = hypot(wx, wz).coerceAtMost(1f)

        // Smooth critically damped crouch posture transition
        crouchBlend = crouchSpring.step(if (isCrouching && jumpPhase == JumpPhase.NONE && !isRolling) 1f else 0f, 0.14f, dt)

        // Exact Native Root-Motion Gait Selection (NO Warzone tactical sprint, ZERO artificial speed-up!)
        val wantsSprint = inputMag > 0.86f && !isAds && !isCrouching && !isRolling && stamina > 6f
        if (wantsSprint && jumpPhase == JumpPhase.NONE) {
            stamina = max(0f, stamina - dt * 15f)
        } else if (!isRolling) {
            stamina = min(100f, stamina + dt * (if (isCrouching) 26f else 22f))
        }

        val dirX = if (inputMag > 0.06f) wx / inputMag else 0f
        val dirZ = if (inputMag > 0.06f) wz / inputMag else 0f
        val hasMoveInput = inputMag > 0.08f
        val inputMoveYawDeg = if (hasMoveInput) {
            Math.toDegrees(atan2(dirX.toDouble(), dirZ.toDouble())).toFloat()
        } else {
            bodyYawDeg
        }

        // Dual-Mode TLOU Locomotion Selector:
        // - Free Exploration: 360° full-body rotation toward travel direction
        // - Combat / ADS / Firing: camera-locked upper body + 8-way omnidirectional strafe & real backpedal
        val isCombatStrafeMode = isAds || isManualFiring || recentCombatTimer > 0.35f

        // Compute relative travel angle against camera when in Combat/ADS Strafe Mode (with anti-flicker hysteresis!)
        val camMoveRelDeg = if (hasMoveInput) wrapAngleDeg(inputMoveYawDeg - camera.yawDeg) else 0f
        if (isCombatStrafeMode && hasMoveInput && !isRolling) {
            val absRel = abs(camMoveRelDeg)
            isBackpedaling = if (isBackpedaling) absRel > 88f else absRel > 108f
        } else {
            isBackpedaling = false
        }
        val targetStrideSign = if (isCombatStrafeMode && isBackpedaling) -1f else 1f
        strideDirectionSign = targetStrideSign

        // Natural TLOU speed weighting during ADS/combat backpedal & lateral strafe (never sprinting backward!)
        val combatDirSpeedScale = if (isCombatStrafeMode && hasMoveInput) {
            val absRel = abs(camMoveRelDeg)
            when {
                isBackpedaling -> 0.84f
                absRel > 55f -> 0.91f
                else -> 1.0f
            }
        } else {
            1.0f
        }

        // Compute target Standing Gait matched to KinemIQ native Root Motion clips:
        // 0 = Idle, 1 = Walk (1.04 m/s), 2 = Jog (6.02 m/s), 3 = Sprint (8.95 m/s)
        val prevSpeed = hypot(playerVx, playerVz)
        val targetGait = when {
            isRolling || isCrouching -> 0f
            !hasMoveInput -> {
                // While braking to a stop, keep gait proportional to remaining speed so feet finish stepping instead of sliding in Idle!
                (prevSpeed / RM_WALK_SPEED).coerceIn(0f, 1.35f)
            }
            isAds -> 1.0f
            isCombatStrafeMode && isBackpedaling -> (0.85f + inputMag * 0.45f).coerceIn(0.65f, 1.25f)
            inputMag <= 0.52f -> ((inputMag - 0.08f) / 0.44f).coerceIn(0.45f, 1.0f)
            inputMag <= 0.86f -> 1.0f + ((inputMag - 0.52f) / 0.34f).coerceIn(0f, 1f)
            wantsSprint && !isCombatStrafeMode -> 2.0f + ((inputMag - 0.86f) / 0.14f).coerceIn(0f, 1f)
            else -> 2.0f
        }
        locoGait = locoGaitSpring.step(
            target = targetGait,
            smoothTime = if (!hasMoveInput) 0.095f else 0.15f,
            dt = dt
        ).coerceIn(0f, 3f)

        val targetCrouchMove = when {
            isRolling || !isCrouching -> 0f
            hasMoveInput -> 1f
            else -> (prevSpeed / RM_CROUCH_WALK_SPEED).coerceIn(0f, 0.8f)
        }
        crouchMoveBlend = crouchMoveSpring.step(targetCrouchMove, if (!hasMoveInput) 0.10f else 0.13f, dt).coerceIn(0f, 1f)

        // Trigger exact 1:1 Offir Stand-to-Walk departure smoothly when accelerating forward from idle (not on 180° pivot or backpedal!)
        val startTurnErr = abs(wrapAngleDeg(inputMoveYawDeg - bodyYawDeg))
        val isStandingStart = !isCrouching && jumpPhase == JumpPhase.NONE && !isRolling &&
            hasMoveInput && !isBackpedaling && startTurnErr < 55f
        if (wasIdleLastFrame && isStandingStart) {
            standToWalkTime = 0.001f
        }
        wasIdleLastFrame = !hasMoveInput && prevSpeed < 0.18f

        if (standToWalkTime > 0f) {
            standToWalkTime += dt
            if (standToWalkTime >= RM_STAND_TO_WALK_DUR || isCrouching || jumpPhase != JumpPhase.NONE ||
                isRolling || !hasMoveInput || isBackpedaling || locoGait > 1.65f
            ) {
                standToWalkTime = 0f
                standToWalkBlend = max(0f, standToWalkBlend - dt * 7f)
            } else {
                val f = (standToWalkTime / RM_STAND_TO_WALK_DUR).coerceIn(0f, 1f)
                standToWalkBlend = when {
                    f < 0.14f -> f / 0.14f
                    f > 0.68f -> (1f - f) / 0.32f
                    else -> 1f
                } * (1f - crouchBlend)
            }
        } else {
            standToWalkBlend = max(0f, standToWalkBlend - dt * 7f)
        }

        // Exact Stride-Length & Cycle-Duration Matching across Walk <-> Jog <-> Sprint!
        // Computing ground speed directly from (blendedStride / blendedCycleDur) eliminates mid-blend skating completely!
        val walkStride = RM_WALK_SPEED * RM_WALK_DUR             // 1.352 m
        val jogStride = RM_JOG_SPEED * RM_JOG_DUR                // 5.237 m
        val sprintStride = RM_SPRINT_SPEED * RM_SPRINT_DUR       // 5.639 m
        val crouchWalkStride = RM_CROUCH_WALK_SPEED * RM_CROUCH_WALK_DUR       // 1.560 m
        val crouchStrafeStride = RM_CROUCH_STRAFE_SPEED * RM_CROUCH_STRAFE_DUR // 0.975 m

        val standCycleDur: Float
        val standStrideMeters: Float
        when {
            locoGait <= 1f -> {
                standCycleDur = RM_WALK_DUR
                standStrideMeters = walkStride
            }
            locoGait <= 2f -> {
                val t = (locoGait - 1f).coerceIn(0f, 1f)
                val s = t * t * (3f - 2f * t)
                standCycleDur = RM_WALK_DUR + (RM_JOG_DUR - RM_WALK_DUR) * s
                standStrideMeters = walkStride + (jogStride - walkStride) * s
            }
            else -> {
                val t = (locoGait - 2f).coerceIn(0f, 1f)
                val s = t * t * (3f - 2f * t)
                standCycleDur = RM_JOG_DUR + (RM_SPRINT_DUR - RM_JOG_DUR) * s
                standStrideMeters = jogStride + (sprintStride - jogStride) * s
            }
        }
        val crouchCycleDur = RM_CROUCH_WALK_DUR + (RM_CROUCH_STRAFE_DUR - RM_CROUCH_WALK_DUR) * crouchStrafeBlend
        val crouchStrideMeters = crouchWalkStride + (crouchStrafeStride - crouchWalkStride) * crouchStrafeBlend
        val activeCycleDur = (standCycleDur * (1f - crouchBlend) + crouchCycleDur * crouchBlend).coerceAtLeast(0.55f)
        val activeStrideMeters = (standStrideMeters * (1f - crouchBlend) + crouchStrideMeters * crouchBlend).coerceAtLeast(0.85f)

        val standRmSpeed = if (locoGait <= 1f) {
            (standStrideMeters / standCycleDur) * locoGait
        } else {
            standStrideMeters / standCycleDur
        }
        val standSpeedWithStart = standRmSpeed + (RM_STAND_TO_WALK_SPEED - standRmSpeed) * (standToWalkBlend * 0.55f)
        val crouchRmSpeed = (crouchStrideMeters / crouchCycleDur) * crouchMoveBlend
        // During a sharp 180° turnaround in free mode, briefly absorb linear speed (~18%) so the pivot feels planted, never icy!
        val pivotSpeedFactor = if (!isCombatStrafeMode && hasMoveInput && startTurnErr > 115f) 0.80f else 1.0f
        val targetSpeed = (standSpeedWithStart * (1f - crouchBlend) + crouchRmSpeed * crouchBlend) *
            combatDirSpeedScale * pivotSpeedFactor

        // === PURE 1:1 3-PHASE JUMP STATE MACHINE (Jump_take_off -> Jump_in_the_air -> Jump_landing) ===
        when (jumpPhase) {
            JumpPhase.TAKEOFF -> {
                jumpPhaseTime += dt
                jumpAnimTime = jumpPhaseTime
                if (!jumpLaunched && jumpPhaseTime >= 0.09f) {
                    jumpLaunched = true
                    playerVy = 5.45f
                    spawnFootstepSplash(playerX, playerZ, 0.85f, 0f)
                }
                if (jumpLaunched) {
                    playerVy -= 15.8f * dt
                    playerY = max(0f, playerY + playerVy * dt)
                }
                if (jumpPhaseTime >= 0.22f) {
                    jumpPhase = JumpPhase.AIR
                    jumpPhaseTime = 0f
                }
            }
            JumpPhase.AIR -> {
                jumpPhaseTime += dt
                jumpAnimTime = jumpPhaseTime
                playerVy -= 15.8f * dt
                playerY += playerVy * dt
                if (playerY <= 0f) {
                    playerY = 0f
                    playerVy = 0f
                    jumpPhase = JumpPhase.LANDING
                    jumpPhaseTime = 0f
                    landSquash = 0.55f
                    footfallBumpY = -0.055f
                    backpackSpringY.impulse(-2.2f)
                    camera.addShake(0.07f)
                    spawnFootstepSplash(playerX, playerZ, 0.92f, 0f)
                }
            }
            JumpPhase.LANDING -> {
                jumpPhaseTime += dt
                jumpAnimTime = jumpPhaseTime
                val canExitToMove = jumpPhaseTime >= 0.44f && inputMag > 0.20f
                if (jumpPhaseTime >= RM_LAND_DUR || canExitToMove) {
                    jumpPhase = JumpPhase.NONE
                    jumpPhaseTime = 0f
                    isJumping = false
                }
            }
            JumpPhase.NONE -> {
                if (playerY > 0f) {
                    playerVy -= 15.8f * dt
                    playerY = max(0f, playerY + playerVy * dt)
                }
                isJumping = false
            }
        }
        jumpBlend = jumpBlendSpring.step(
            target = if (jumpPhase != JumpPhase.NONE) 1f else 0f,
            smoothTime = if (jumpPhase != JumpPhase.NONE) 0.055f else 0.11f,
            dt = dt
        ).coerceIn(0f, 1f)

        // === PURE 1:1 CAMERA-FORWARD DODGE ROLL (Exact 1.43s & 2.10m Root Motion curve from Dodge_roll.fbx!) ===
        prevVx = playerVx
        prevVz = playerVz
        if (isRolling) {
            val prevRollT = rollAnimTime
            rollAnimTime += dt
            val frac = (rollAnimTime / rollDuration).coerceIn(0f, 1f)
            rollBlend = when {
                frac < 0.09f -> (frac / 0.09f).coerceIn(0f, 1f)
                frac > 0.86f -> ((1f - frac) / 0.14f).coerceIn(0f, 1f)
                else -> 1f
            }
            val distDelta = (sampleDodgeRollRootDist(rollAnimTime) - sampleDodgeRollRootDist(prevRollT)).coerceAtLeast(0f)
            val rollInstSpeed = distDelta / dt.coerceAtLeast(0.004f)
            playerVx = rollDirX * rollInstSpeed
            playerVz = rollDirZ * rollInstSpeed
            // Strictly keep bodyYawDeg locked to camera-forward rollTargetYaw throughout the 1.43s roll!
            bodyYawDeg = rollTargetYaw
            if (rollAnimTime >= rollDuration) {
                isRolling = false
                rollAnimTime = 0f
                rollBlend = 0f
                playerVx = 0f
                playerVz = 0f
                spawnFootstepSplash(playerX, playerZ, 0.70f, 0f)
            }
        } else {
            rollBlend = max(0f, rollBlend - dt * 9f)
            val airControl = if (jumpPhase == JumpPhase.AIR) 0.32f else 1.0f
            val landingDamp = if (jumpPhase == JumpPhase.LANDING && jumpPhaseTime < 0.30f) 0.25f else 1.0f
            // +10% firmer TLOU ground traction: crisper braking & responsive starts without stiff robotic snapping!
            val baseRate = if (hasMoveInput) 11.5f else 18.5f
            val accelAlpha = 1f - exp((-baseRate * airControl * dt).toDouble()).toFloat()
            val desiredSpeed = if (hasMoveInput) targetSpeed * landingDamp else 0f
            playerVx += (dirX * desiredSpeed - playerVx) * accelAlpha
            playerVz += (dirZ * desiredSpeed - playerVz) * accelAlpha
            // Clean low-speed ground settle so the capsule never creeps or slides after stopping
            if (!hasMoveInput && jumpPhase == JumpPhase.NONE && hypot(playerVx, playerVz) < 0.14f) {
                playerVx = 0f
                playerVz = 0f
            }
        }

        val actualSpeed = hypot(playerVx, playerVz)
        speedRatio = (actualSpeed / RM_SPRINT_SPEED).coerceIn(0f, 1f)

        // === DUAL-MODE TLOU BODY ROTATION (360° FREE TRAVEL vs. COMBAT/ADS OMNIDIRECTIONAL STRAFE) ===
        val prevBodyYaw = bodyYawDeg
        if (!isRolling) {
            if (isCombatStrafeMode) {
                // Combat / ADS Strafe Mode: body root & weapon stay cleanly locked toward camera crosshair!
                val alignRate = if (isAds) 14.5f else 12.0f
                val alignAlpha = 1f - exp((-alignRate * dt).toDouble()).toFloat()
                bodyYawDeg = lerpAngleDeg(bodyYawDeg, camera.yawDeg, alignAlpha)
            } else if (hasMoveInput || actualSpeed > 0.22f) {
                // Free Exploration Mode: rotate full body 360° smoothly toward actual travel direction!
                val travelYaw = if (hasMoveInput) {
                    inputMoveYawDeg
                } else {
                    Math.toDegrees(atan2(playerVx.toDouble(), playerVz.toDouble())).toFloat()
                }
                val turnErrAbs = abs(wrapAngleDeg(travelYaw - bodyYawDeg))
                val turnRate = when {
                    turnErrAbs > 120f -> 13.5f // Snappy TLOU 180° turnaround pivot
                    locoGait <= 1.25f -> 11.2f // Agile walking pivot
                    else -> 8.8f               // Weighted athletic curve during jog/sprint
                }
                val turnAlpha = 1f - exp((-turnRate * dt).toDouble()).toFloat()
                bodyYawDeg = lerpAngleDeg(bodyYawDeg, travelYaw, turnAlpha)
            } else {
                // Idle in Free Mode: only pivot naturally if camera sweeps far around (> 55°)
                val idleDiff = wrapAngleDeg(camera.yawDeg - bodyYawDeg)
                if (abs(idleDiff) > 55f) {
                    val pivotAlpha = 1f - exp((-7.5f * dt).toDouble()).toFloat()
                    bodyYawDeg = lerpAngleDeg(bodyYawDeg, camera.yawDeg, pivotAlpha)
                }
            }
            turnPivotPulse = 0f
        }

        // Compute angular turning velocity for subtle TLOU athletic banking lean during 360° curves
        val bodyYawDelta = wrapAngleDeg(bodyYawDeg - prevBodyYaw)
        val bodyYawVelDeg = bodyYawDelta / dt.coerceAtLeast(0.004f)

        // Project velocity onto Body-Local Forward/Right axes (after updated bodyYawDeg)
        val bodyRad = Math.toRadians(bodyYawDeg.toDouble())
        val bFwdX = sin(bodyRad).toFloat()
        val bFwdZ = cos(bodyRad).toFloat()
        val bRgtX = -bFwdZ
        val bRgtZ = bFwdX

        val fwdVel = playerVx * bFwdX + playerVz * bFwdZ
        val rgtVel = playerVx * bRgtX + playerVz * bRgtZ
        val normScale = max(actualSpeed, 0.75f)
        localMoveFwd = (fwdVel / normScale).coerceIn(-1f, 1f)
        localMoveRight = (rgtVel / normScale).coerceIn(-1f, 1f)

        // Blend smoothly into real 1:1 Offir Crouch Strafe when moving laterally in crouch!
        val wantsCrouchStrafe = crouchBlend > 0.25f && actualSpeed > 0.16f && abs(localMoveRight) > 0.36f
        crouchStrafeBlend = crouchStrafeSpring.step(if (wantsCrouchStrafe) 1f else 0f, 0.12f, dt).coerceIn(0f, 1f)

        // Compute 8-Way Pelvis/Hip Twist & Torso Counter-Rotation for Combat Strafe + Free 360° Head Glance!
        val camRelativeToBody = wrapAngleDeg(camera.yawDeg - bodyYawDeg)
        aimYawOffsetDeg = if (isRolling) 0f else camRelativeToBody

        val targetHipTurnDeg: Float
        val targetUpperAimDeg: Float
        val targetHeadGlanceDeg: Float
        val targetTurnBankDeg: Float

        if (isRolling) {
            targetHipTurnDeg = 0f
            targetUpperAimDeg = 0f
            targetHeadGlanceDeg = 0f
            targetTurnBankDeg = 0f
        } else if (isCombatStrafeMode) {
            // Combat/ADS Mode: Orient Pelvis & Legs along diagonal/lateral/backward travel vector,
            // while spine & chest counter-rotate cleanly onto the camera crosshair!
            val activeMoveYaw = if (actualSpeed > 0.18f) {
                Math.toDegrees(atan2(playerVx.toDouble(), playerVz.toDouble())).toFloat()
            } else if (hasMoveInput) {
                inputMoveYawDeg
            } else {
                bodyYawDeg
            }
            val moveRelBody = if (actualSpeed > 0.14f || hasMoveInput) {
                wrapAngleDeg(activeMoveYaw - bodyYawDeg)
            } else {
                0f
            }
            val rawHipAngle = if (isBackpedaling) {
                // Backward & backward-diagonals: legs step backward along -Z, so hips align to (moveRel - 180°)
                wrapAngleDeg(moveRelBody - 180f).coerceIn(-54f, 54f)
            } else {
                // Forward, forward-diagonals & pure lateral strafe: hips angle smoothly toward travel vector
                moveRelBody.coerceIn(-54f, 54f)
            }
            // When crouched lateral strafe uses native Offir CrouchStrafe clip, soften hip twist proportionally
            val crouchStrafeScale = 1f - crouchStrafeBlend * 0.65f
            val moveWeight = (actualSpeed / 0.45f).coerceIn(0f, 1f)
            targetHipTurnDeg = rawHipAngle * crouchStrafeScale * moveWeight
            targetUpperAimDeg = camRelativeToBody.coerceIn(-48f, 48f)
            targetHeadGlanceDeg = camRelativeToBody.coerceIn(-54f, 54f)
            // Subtle counterbalance shoulder lean while strafing laterally in combat
            targetTurnBankDeg = (-localMoveRight * 3.5f * moveWeight).coerceIn(-4.5f, 4.5f)
        } else {
            // Free 360° Exploration Mode: Hips & chest face travel direction cleanly; head glances subtly toward camera
            targetHipTurnDeg = 0f
            targetUpperAimDeg = 0f
            targetHeadGlanceDeg = if (abs(camRelativeToBody) < 115f) {
                (camRelativeToBody * 0.42f).coerceIn(-30f, 30f)
            } else {
                0f // Running back toward camera: look naturally forward along travel path!
            }
            // Athletic TLOU curved-run banking lean proportional to turn rate & speed
            targetTurnBankDeg = (-bodyYawVelDeg * 0.032f * speedRatio).coerceIn(-6.5f, 6.5f)
        }

        hipTurnOffsetDeg = hipTurnSpring.step(targetHipTurnDeg, 0.095f, dt).coerceIn(-56f, 56f)
        upperAimYawDeg = upperAimSpring.step(targetUpperAimDeg, 0.085f, dt).coerceIn(-52f, 52f)
        headGlanceYawDeg = headGlanceSpring.step(targetHeadGlanceDeg, 0.14f, dt).coerceIn(-56f, 56f)
        turnBankRollDeg = turnBankSpring.step(targetTurnBankDeg, 0.13f, dt).coerceIn(-7.5f, 7.5f)

        // Subtle camera/backpack inertia signals
        val invDt = 1f / dt.coerceAtLeast(0.004f)
        val ax = (playerVx - prevVx) * invDt
        val az = (playerVz - prevVz) * invDt
        val accelFwd = (ax * bFwdX + az * bFwdZ).coerceIn(-18f, 18f)
        val accelRgt = (ax * bRgtX + az * bRgtZ).coerceIn(-18f, 18f)

        leanPitchDeg = leanPitchSpring.step((accelFwd * 0.55f).coerceIn(-8f, 10f), 0.14f, dt)
        leanRollDeg = leanRollSpring.step((-accelRgt * 0.55f).coerceIn(-10f, 10f), 0.14f, dt)
        pivotCutBlend = 0f
        startLungeBlend = 0f
        val isBrakingNow = !hasMoveInput && actualSpeed > 0.35f && jumpPhase == JumpPhase.NONE && !isRolling
        brakePlantBlend = brakePlantSpring.step(if (isBrakingNow) 1f else 0f, 0.08f, dt).coerceIn(0f, 1f)

        // Move player root with obstacle collision resolution BEFORE measuring exact ground travel distance!
        val prevPlayerX = playerX
        val prevPlayerZ = playerZ
        val nextX = (playerX + playerVx * dt).coerceIn(-WORLD_HALF_SIZE + 2f, WORLD_HALF_SIZE - 2f)
        val nextZ = (playerZ + playerVz * dt).coerceIn(-WORLD_HALF_SIZE + 2f, WORLD_HALF_SIZE - 2f)
        // Solid physical collision against valley obstacles, turrets, bunkers, and walls!
        val resolved = resolveObstacleCollision(nextX, nextZ, PLAYER_RADIUS, collideWalls = true)
        playerX = resolved.first
        playerZ = resolved.second

        // === DISTANCE-DRIVEN LOCOMOTION CLOCK (+10% FIRMER GROUND TRACTION • ANTI-SLIDE • SAFE CAP <= 1.12x) ===
        val movedDist = hypot(playerX - prevPlayerX, playerZ - prevPlayerZ)
        val movedSpeed = movedDist / dt.coerceAtLeast(0.004f)
        val dirMag = hypot(localMoveFwd, localMoveRight).coerceAtLeast(0.001f)
        val nf = localMoveFwd / dirMag
        val nr = localMoveRight / dirMag

        val grounded = jumpPhase == JumpPhase.NONE && !isRolling && playerY <= 0.02f
        val prevHalfStep = kotlin.math.floor(stridePhase / PI.toFloat()).toInt()

        // If blocked against a building/wall/turret (movedSpeed near 0), damp locomotion cleanly to Idle!
        if (grounded && hasMoveInput && movedSpeed < 0.08f) {
            locoGait = max(0f, locoGait - dt * 6.5f)
            crouchMoveBlend = max(0f, crouchMoveBlend - dt * 6.5f)
        }

        if (grounded && movedSpeed > 0.08f && (locoGait > 0.04f || crouchMoveBlend > 0.04f)) {
            // Exact ground-distance stride lock with +10% firmer traction (GROUND_TRACTION_GRIP = 1.10f)
            // Strictly bounded by [0.22x .. 1.12x] native FBX clip speed so feet NEVER over-accelerate!
            val distCycleDelta = (movedDist * GROUND_TRACTION_GRIP) / activeStrideMeters
            val minNativeDelta = (dt * 0.22f) / activeCycleDur
            val maxNativeDelta = (dt * 1.12f) / activeCycleDur
            val cycleMag = distCycleDelta.coerceIn(minNativeDelta, maxNativeDelta)
            locoAnimTime += cycleMag * strideDirectionSign
            stridePhase += cycleMag * (2f * PI.toFloat())
            val bobAmp = (1f - camera.adsBlend * 0.72f) * (1f - crouchBlend * 0.45f)
            headBobX = -sin(stridePhase) * 0.022f * speedRatio * bobAmp
            headBobY = abs(sin(stridePhase)) * 0.036f * speedRatio * bobAmp
        } else {
            val bobDecay = exp((-10.5f * dt).toDouble()).toFloat()
            headBobX *= bobDecay
            headBobY *= bobDecay
        }

        // Asymmetric Pelvic Weight Transfer
        val targetHipWeight = if (grounded && speedRatio > 0.06f) {
            (-sin(stridePhase) * 0.85f - localMoveRight * 0.26f).coerceIn(-1.1f, 1.1f)
        } else if (brakePlantBlend > 0.08f) {
            0.46f * brakePlantBlend
        } else {
            sin(worldTime * 0.85f) * 0.22f * (1f - camera.adsBlend * 0.75f)
        }
        hipWeightShift = hipWeightSpring.step(targetHipWeight, 0.09f, dt)

        // Exact heel-strike footstep splash & weight impulse!
        val newHalfStep = kotlin.math.floor(stridePhase / PI.toFloat()).toInt()
        if (grounded && newHalfStep != prevHalfStep && (movedDist > 0.0012f || turnPivotPulse > 0.16f)) {
            val isLeftStrike = (newHalfStep and 1) != 0
            val sideSgn = if (isLeftStrike) 1f else -1f
            val fwdReach = if (movedDist > 0.0012f) 0.28f * nf else 0.06f
            val sideOffset = sideSgn * 0.118f - (if (movedDist > 0.0012f) 0.19f * nr else 0f)
            val strikeX = playerX + bFwdX * fwdReach - bRgtX * sideOffset
            val strikeZ = playerZ + bFwdZ * fwdReach - bRgtZ * sideOffset
            backpackSpringY.impulse(-0.68f - speedRatio * 1.15f)
            footfallBumpY = -(0.020f + speedRatio * 0.022f) * (1f - crouchBlend * 0.65f)
            spawnFootstepSplash(strikeX, strikeZ, max(speedRatio, turnPivotPulse * 0.35f), crouchBlend)
        }

        // Combat Breathing Tension (elevates naturally when zombies close in, during night, or low HP!)
        var closestZombieDist = 30f
        for (i in 0 until zombies.size) {
            val z = zombies[i]
            if (z.isDying) continue
            val d = hypot(z.x - playerX, z.z - playerZ)
            if (d < closestZombieDist) closestZombieDist = d
        }
        val proximityTension = ((14f - closestZombieDist) / 14f).coerceIn(0f, 1f)
        val hpTension = (1f - (playerHp / playerMaxHp)).coerceIn(0f, 1f)
        val nightTension = if (currentPhase == DayPhase.NIGHT) 0.35f else 0f
        val targetTension = max(proximityTension, max(hpTension * 0.85f, nightTension)).coerceIn(0f, 1f)
        breathTension = breathTensionSpring.step(targetTension, 0.45f, dt)

        // TLOU Relaxed Low-Ready <-> High-Ready Combat Alert Posture Blending!
        val targetAlert = when {
            isAds || isManualFiring || recentCombatTimer > 0f || targetLockedZombieId != null -> 1f
            closestZombieDist < 16f -> ((16f - closestZombieDist) / 7f).coerceIn(0.35f, 1f)
            currentPhase == DayPhase.NIGHT -> 0.45f
            else -> 0f
        }
        combatAlertBlend = combatAlertSpring.step(targetAlert, 0.22f, dt)

        // Physical Secondary Motion on Velikan's Tactical Pouches (2D Critically Damped Spring-Damper!)
        val targetPackX = (-accelRgt * 0.045f - camera.lookDeltaYaw * 0.0022f - sin(stridePhase) * 0.14f * speedRatio)
            .coerceIn(-0.85f, 0.85f)
        val targetPackY = (abs(sin(stridePhase)) * 0.28f * speedRatio - accelFwd * 0.032f - brakePlantBlend * 0.22f)
            .coerceIn(-0.85f, 0.85f)
        backpackSwayX = backpackSpringX.step(targetPackX, 0.16f, dt)
        backpackSwayY = backpackSpringY.step(targetPackY, 0.14f, dt)

        // Safe shelter passive healing
        for (i in 0 until structures.size) {
            val s = structures[i]
            if (s.type == StructureType.SHELTER_BUNKER && hypot(s.x - playerX, s.z - playerZ) < 6.8f) {
                if (playerHp < playerMaxHp) {
                    playerHp = min(playerMaxHp, playerHp + dt * 7.5f)
                }
                break
            }
        }
    }

    private fun spawnFootstepSplash(wx: Float, wz: Float, speed: Float, crouch: Float) {
        if (particles.size > 290) return
        val count = if (crouch > 0.5f) 2 else if (speed > 0.72f) 6 else 3
        val intensity = (0.45f + speed * 0.85f) * (1f - crouch * 0.45f)
        repeat(count) { idx ->
            val a = Random.nextFloat() * (2f * PI.toFloat())
            val sp = (0.55f + Random.nextFloat() * 1.35f) * intensity
            val isWater = idx % 2 == 0
            particles.add(
                Particle3D(
                    position = Vec3(wx + (Random.nextFloat() - 0.5f) * 0.08f, 0.04f, wz + (Random.nextFloat() - 0.5f) * 0.08f),
                    velocity = Vec3(cos(a) * sp, (0.75f + Random.nextFloat() * 1.15f) * intensity, sin(a) * sp),
                    color = if (isWater) Color3(0.72f, 0.78f, 0.86f) else Color3(0.46f, 0.44f, 0.41f),
                    life = 0.22f + Random.nextFloat() * 0.18f,
                    maxLife = 0.40f,
                    size = if (isWater) 0.038f + Random.nextFloat() * 0.025f else 0.065f + Random.nextFloat() * 0.04f,
                    gravity = if (isWater) 8.5f else 3.2f
                )
            )
        }
    }

    /** Godot RayCast3D crosshair acquisition + automatic firing on zombies. */
    private fun updateCrosshairRayCastAndAutoFire() {
        val hit = castAimRay(activeWeapon.range)
        val lockedZombie = hit?.zombie
        if (hit != null && lockedZombie != null) {
            targetLockedZombieId = lockedZombie.id
            targetLockedHeadshot = hit.isHeadshot
        } else {
            targetLockedZombieId = null
            targetLockedHeadshot = false
        }

        val shouldFire = isManualFiring || (autoFireEnabled && lockedZombie != null && !buildModeActive)
        if (!shouldFire || isReloading || isRolling || weaponSwapProgress > 0.001f || fireCooldown > 0f) return

        val curMag = magAmmo[activeWeapon] ?: 0
        if (curMag <= 0) {
            triggerReload()
            return
        }

        fireActiveWeapon()
    }

    private data class RayHit(
        val zombie: ZombieNode?,
        val distance: Float,
        val hitPos: Vec3,
        val isHeadshot: Boolean,
        val hitWallOrCar: Boolean = false,
        val rayDirX: Float = 0f,
        val rayDirY: Float = 0f,
        val rayDirZ: Float = 1f
    )

    private fun castAimRay(maxRange: Float, spreadYawDeg: Float = 0f, spreadPitchDeg: Float = 0f): RayHit? {
        val origin = camera.eye
        val dir = if (spreadYawDeg == 0f && spreadPitchDeg == 0f) {
            camera.forwardDir
        } else {
            val yRad = Math.toRadians((camera.yawDeg + camera.recoilYaw + spreadYawDeg).toDouble())
            val pRad = Math.toRadians((camera.pitchDeg + camera.recoilPitch + spreadPitchDeg).toDouble())
            val cp = cos(pRad).toFloat()
            Vec3(sin(yRad).toFloat() * cp, sin(pRad).toFloat(), cos(yRad).toFloat() * cp)
        }

        // First find closest wall/building/car occlusion distance so bullets impact concrete/steel realistically!
        var maxDist = maxRange
        var wallHitDist: Float? = null
        for (prop in staticProps) {
            val t = raySphereXZ(origin.x, origin.z, dir.x, dir.z, prop.x, prop.z, prop.collisionRadius)
            if (t != null && t > 0.5f && t < maxDist) {
                val hy = origin.y + dir.y * t
                val maxPropY = if (prop.isBuilding) 8.5f else 1.55f
                if (hy in 0.05f..maxPropY) {
                    maxDist = t
                    wallHitDist = t
                }
            }
        }

        var bestHit: RayHit? = null
        for (i in 0 until zombies.size) {
            val z = zombies[i]
            if (z.isDying) continue
            val toX = z.x - origin.x
            val toZ = z.z - origin.z
            val proj = toX * dir.x + toZ * dir.z
            if (proj <= 0.35f || proj > maxDist) continue

            val hitX = origin.x + dir.x * proj
            val hitY = origin.y + dir.y * proj
            val hitZ = origin.z + dir.z * proj

            val horizErr = hypot(hitX - z.x, hitZ - z.z)
            val hitRad = z.kind.radius + (if (isAds) 0.14f else 0.24f)
            val maxH = if (z.kind.isBrute) 2.25f else 1.85f
            if (horizErr <= hitRad && hitY in 0.05f..maxH) {
                val headMinY = if (z.kind.isBrute) 1.55f else 1.32f
                val isHead = hitY >= headMinY
                if (bestHit == null || proj < bestHit.distance) {
                    bestHit = RayHit(z, proj, Vec3(hitX, hitY, hitZ), isHead, false, dir.x, dir.y, dir.z)
                }
            }
        }
        if (bestHit != null) return bestHit
        if (wallHitDist != null) {
            return RayHit(
                zombie = null,
                distance = wallHitDist,
                hitPos = Vec3(
                    origin.x + dir.x * wallHitDist,
                    (origin.y + dir.y * wallHitDist).coerceAtLeast(0.08f),
                    origin.z + dir.z * wallHitDist
                ),
                isHeadshot = false,
                hitWallOrCar = true,
                rayDirX = dir.x,
                rayDirY = dir.y,
                rayDirZ = dir.z
            )
        }
        return null
    }

    private fun fireActiveWeapon() {
        val w = activeWeapon
        val curMag = (magAmmo[w] ?: 0) - 1
        magAmmo[w] = max(0, curMag)
        fireCooldown = w.fireInterval
        weaponRecoilAnim = 1.0f
        recentCombatTimer = 3.2f
        backpackSpringY.impulse(if (w == WeaponType.SHOTGUN) 3.6f else 1.5f)
        muzzleFlashTimer = 0.055f

        val muzzleX = playerX + camera.forwardDir.x * 0.85f + camera.rightDir.x * 0.18f
        val muzzleY = (1.46f - crouchBlend * 0.44f) + camera.forwardDir.y * 0.45f
        val muzzleZ = playerZ + camera.forwardDir.z * 0.85f + camera.rightDir.z * 0.18f
        muzzleFlashPos.set(muzzleX, muzzleY, muzzleZ)

        // Eject physical brass shell casing / red 12G shotgun hull from weapon breech!
        ejectShellCasing(w, muzzleX - camera.forwardDir.x * 0.42f, muzzleY, muzzleZ - camera.forwardDir.z * 0.42f)

        val dmgMult = 1f + weaponModLevel * 0.20f
        // Tactical crouch stabilizes aim spread by 38%!
        val spreadScale = (if (isAds) 0.42f else 1.0f) * (1f - crouchBlend * 0.38f)
        var anyHit = false
        var anyHead = false

        repeat(w.pellets) {
            val sy = (Random.nextFloat() * 2f - 1f) * w.spreadDeg * spreadScale
            val sp = (Random.nextFloat() * 2f - 1f) * w.spreadDeg * spreadScale
            val hit = castAimRay(w.range, sy, sp)

            val endX: Float
            val endY: Float
            val endZ: Float
            val targetZ = hit?.zombie
            if (hit != null && targetZ != null) {
                anyHit = true
                if (hit.isHeadshot) anyHead = true
                val crit = if (hit.isHeadshot) 1.75f else 1.0f
                val dmg = w.damagePerPellet * dmgMult * crit
                targetZ.hp -= dmg
                targetZ.hitFlash = 1f

                // Compute localized anatomical hit zone (headshot vs left shoulder vs right shoulder vs center torso)
                val zRad = Math.toRadians(targetZ.facingY.toDouble())
                val zRightX = -cos(zRad).toFloat()
                val zRightZ = sin(zRad).toFloat()
                val lateralHit = (hit.hitPos.x - targetZ.x) * zRightX + (hit.hitPos.z - targetZ.z) * zRightZ
                targetZ.hitZone = when {
                    hit.isHeadshot -> 1
                    lateralHit < -0.14f -> 2
                    lateralHit > 0.14f -> 3
                    else -> 0
                }
                targetZ.hitFlinch = if (hit.isHeadshot || w == WeaponType.SHOTGUN) 1.0f else 0.82f

                // Heavy ballistic momentum knockback along actual shot vector (stronger at close range!)
                val closeRangeBoost = (1.35f - (hit.distance / 28f)).coerceIn(0.85f, 1.45f)
                val kb = when {
                    w == WeaponType.SHOTGUN -> 0.56f * closeRangeBoost
                    hit.isHeadshot -> 0.32f * closeRangeBoost
                    else -> 0.19f * closeRangeBoost
                }
                val resolvedKb = resolveObstacleCollision(
                    targetZ.x + hit.rayDirX * kb,
                    targetZ.z + hit.rayDirZ * kb,
                    targetZ.kind.radius,
                    collideWalls = true
                )
                targetZ.x = resolvedKb.first
                targetZ.z = resolvedKb.second

                endX = hit.hitPos.x
                endY = hit.hitPos.y
                endZ = hit.hitPos.z

                val isFatal = targetZ.hp <= 0f && !targetZ.isDying
                // Heavy realistic directional arterial blood jet + exit mist + asphalt splatters!
                spawnArterialBloodSpray(
                    hitX = endX,
                    hitY = endY,
                    hitZ = endZ,
                    dirX = hit.rayDirX,
                    dirY = hit.rayDirY,
                    dirZ = hit.rayDirZ,
                    isHeadshot = hit.isHeadshot,
                    isShotgun = w == WeaponType.SHOTGUN,
                    isKill = isFatal
                )

                if (isFatal) {
                    if (hit.isHeadshot) headshots++
                    triggerZombieDeathCollapse(
                        z = targetZ,
                        ballisticKnockback = hit.isHeadshot || w == WeaponType.SHOTGUN,
                        shotDirX = hit.rayDirX,
                        shotDirZ = hit.rayDirZ
                    )
                }
            } else if (hit != null && hit.hitWallOrCar) {
                endX = hit.hitPos.x
                endY = hit.hitPos.y
                endZ = hit.hitPos.z
                // Concrete/steel ballistic ricochet sparks & debris!
                spawnImpactSparks(endX, endY, endZ, -hit.rayDirX, -hit.rayDirZ)
            } else {
                endX = muzzleX + camera.forwardDir.x * w.range
                endY = (muzzleY + camera.forwardDir.y * w.range).coerceAtLeast(0.05f)
                endZ = muzzleZ + camera.forwardDir.z * w.range
            }

            // Spawn high-velocity ballistic 3D bullet tracer with real gravity drop!
            val dx = endX - muzzleX
            val dy = endY - muzzleY
            val dz = endZ - muzzleZ
            val len = sqrt(dx * dx + dy * dy + dz * dz).coerceAtLeast(0.5f)
            val spd = when (w) {
                WeaponType.ASSAULT_RIFLE -> 86f
                WeaponType.SHOTGUN -> 64f
                WeaponType.PISTOL -> 72f
            }
            tracers.add(
                TracerNode(
                    x = muzzleX + (dx / len) * 0.55f,
                    y = muzzleY + (dy / len) * 0.55f,
                    z = muzzleZ + (dz / len) * 0.55f,
                    vx = (dx / len) * spd,
                    vy = (dy / len) * spd,
                    vz = (dz / len) * spd,
                    yawDeg = Math.toDegrees(atan2(dx.toDouble(), dz.toDouble())).toFloat(),
                    pitchDeg = -Math.toDegrees(atan2(dy.toDouble(), hypot(dx, dz).toDouble())).toFloat(),
                    fromTurret = false,
                    life = (len / spd).coerceIn(0.035f, 0.42f),
                    gravity = 9.8f
                )
            )
        }

        if (anyHit) {
            hitMarkerAlpha = 1.0f
            hitMarkerHeadshot = anyHead
        }

        // Camera recoil kick + subtle horizontal sway
        val adsRec = if (isAds) 0.65f else 1.0f
        camera.addRecoil(w.recoilPitch * adsRec, (Random.nextFloat() * 2f - 1f) * 0.45f * adsRec)
        camera.addShake(if (w == WeaponType.SHOTGUN) 0.28f else 0.085f)

        // Auto-reload if magazine empty
        if (curMag <= 0 && (reserveAmmo[w] ?: 0) > 0) {
            triggerReload()
        }
    }

    private fun ejectShellCasing(weapon: WeaponType, ex: Float, ey: Float, ez: Float) {
        if (particles.size > 320) return
        val sideSpd = 1.6f + Random.nextFloat() * 1.1f
        val backSpd = -0.35f - Random.nextFloat() * 0.55f
        val isShotgun = weapon == WeaponType.SHOTGUN
        particles.add(
            Particle3D(
                position = Vec3(ex + camera.rightDir.x * 0.16f, ey, ez + camera.rightDir.z * 0.16f),
                velocity = Vec3(
                    playerVx + camera.rightDir.x * sideSpd + camera.forwardDir.x * backSpd,
                    1.65f + Random.nextFloat() * 0.9f,
                    playerVz + camera.rightDir.z * sideSpd + camera.forwardDir.z * backSpd
                ),
                color = if (isShotgun) Color3(0.76f, 0.12f, 0.10f) else Color3(0.95f, 0.78f, 0.30f),
                life = 0.85f + Random.nextFloat() * 0.35f,
                maxLife = 1.20f,
                size = if (isShotgun) 0.048f else 0.032f,
                gravity = 13.5f,
                bounceFloor = true,
                isBloodDrop = false
            )
        )
    }

    private fun spawnImpactSparks(x: Float, y: Float, z: Float, normalX: Float, normalZ: Float) {
        if (particles.size > 310) return
        repeat(7) { idx ->
            val spreadX = (Random.nextFloat() * 2f - 1f) * 2.2f
            val spreadZ = (Random.nextFloat() * 2f - 1f) * 2.2f
            val isSpark = idx < 4
            particles.add(
                Particle3D(
                    position = Vec3(x, y, z),
                    velocity = Vec3(
                        normalX * (2.5f + Random.nextFloat() * 3.5f) + spreadX,
                        1.4f + Random.nextFloat() * 2.8f,
                        normalZ * (2.5f + Random.nextFloat() * 3.5f) + spreadZ
                    ),
                    color = if (isSpark) Color3(1.0f, 0.78f, 0.28f) else Color3(0.55f, 0.54f, 0.50f),
                    life = if (isSpark) 0.22f + Random.nextFloat() * 0.14f else 0.38f + Random.nextFloat() * 0.20f,
                    maxLife = 0.55f,
                    size = if (isSpark) 0.042f else 0.095f,
                    gravity = if (isSpark) 11.5f else 3.2f,
                    bounceFloor = isSpark
                )
            )
        }
    }

    /**
     * Heavy Realistic Multi-Layer Arterial Blood System:
     * 1. High-velocity directional exit-wound arterial droplets pulled by gravity
     * 2. Fine dark-crimson aerosol impact mist
     * 3. Brutal headshot arterial geyser & close-range shotgun spray cone
     * 4. Instant elongated wet blood splatters projected onto asphalt behind target
     */
    private fun spawnArterialBloodSpray(
        hitX: Float,
        hitY: Float,
        hitZ: Float,
        dirX: Float,
        dirY: Float,
        dirZ: Float,
        isHeadshot: Boolean,
        isShotgun: Boolean,
        isKill: Boolean
    ) {
        val dropCount = when {
            isHeadshot && isKill -> 28
            isHeadshot -> 20
            isShotgun -> 10 // multiplied by 6 pellets -> up to 60 total!
            isKill -> 22
            else -> 13
        }
        val mistCount = when {
            isHeadshot -> 7
            isShotgun -> 3
            else -> 4
        }

        // 1. Directional High-Velocity Gravity-Pulled Arterial Spray Jet!
        val canSpawnDrops = (340 - particles.size).coerceAtLeast(0)
        val actualDrops = min(dropCount, canSpawnDrops)
        repeat(actualDrops) { idx ->
            val isBackSpray = idx < (actualDrops * 0.78f).toInt()
            val cone = if (isHeadshot) 0.58f else if (isShotgun) 0.65f else 0.42f
            val jetSpd = if (isBackSpray) {
                (3.8f + Random.nextFloat() * (if (isHeadshot) 5.8f else 4.2f))
            } else {
                // Entry blowback micro-spray back toward shooter
                -(1.2f + Random.nextFloat() * 2.2f)
            }
            val vx = dirX * jetSpd + (Random.nextFloat() * 2f - 1f) * cone * 3.8f
            val vy = dirY * jetSpd * 0.6f + (if (isHeadshot) 2.2f else 0.9f) + Random.nextFloat() * (if (isHeadshot) 3.4f else 2.2f)
            val vz = dirZ * jetSpd + (Random.nextFloat() * 2f - 1f) * cone * 3.8f

            // Authentic biological arterial/venous crimson spectrum (never neon!)
            val shadeRoll = Random.nextFloat()
            val bloodCol = when {
                shadeRoll < 0.38f -> Color3(0.42f, 0.018f, 0.022f) // deep dark venous
                shadeRoll < 0.80f -> Color3(0.68f, 0.032f, 0.030f) // rich arterial crimson
                else -> Color3(0.24f, 0.010f, 0.014f)              // coagulated dark clot droplet
            }
            particles.add(
                Particle3D(
                    position = Vec3(
                        hitX + (Random.nextFloat() - 0.5f) * 0.14f,
                        hitY + (Random.nextFloat() - 0.5f) * 0.14f,
                        hitZ + (Random.nextFloat() - 0.5f) * 0.14f
                    ),
                    velocity = Vec3(vx, vy, vz),
                    color = bloodCol,
                    life = 0.45f + Random.nextFloat() * 0.42f,
                    maxLife = 0.88f,
                    size = 0.042f + Random.nextFloat() * (if (isHeadshot) 0.078f else 0.058f),
                    gravity = 11.8f + Random.nextFloat() * 3.2f,
                    bounceFloor = false,
                    isBloodDrop = true
                )
            )
        }

        // 2. Fine Dark-Crimson Aerosol Impact Mist
        val canSpawnMist = (348 - particles.size).coerceAtLeast(0)
        repeat(min(mistCount, canSpawnMist)) {
            val sp = 0.9f + Random.nextFloat() * 1.8f
            particles.add(
                Particle3D(
                    position = Vec3(hitX, hitY, hitZ),
                    velocity = Vec3(
                        dirX * sp + (Random.nextFloat() - 0.5f) * 1.4f,
                        0.45f + Random.nextFloat() * 0.95f,
                        dirZ * sp + (Random.nextFloat() - 0.5f) * 1.4f
                    ),
                    color = Color3(0.48f, 0.025f, 0.028f),
                    life = 0.24f + Random.nextFloat() * 0.18f,
                    maxLife = 0.44f,
                    size = 0.14f + Random.nextFloat() * 0.10f,
                    gravity = 2.4f,
                    bounceFloor = false,
                    isBloodDrop = false
                )
            )
        }

        // 3. Project instant directional wet blood splatters onto the asphalt behind the wound!
        val shotYawRad = atan2(dirX.toDouble(), dirZ.toDouble()).toFloat()
        val splatterCount = when {
            isHeadshot -> 2
            isShotgun -> if (Random.nextFloat() < 0.55f) 1 else 0
            isKill -> 2
            else -> 1
        }
        repeat(splatterCount) { idx ->
            val throwDist = (0.75f + Random.nextFloat() * 1.55f) * (if (isHeadshot) 1.35f else 1.0f) + idx * 0.55f
            val sideJitter = (Random.nextFloat() * 2f - 1f) * 0.45f
            val sx = hitX + dirX * throwDist - dirZ * sideJitter
            val sz = hitZ + dirZ * throwDist + dirX * sideJitter
            val radW = 0.36f + Random.nextFloat() * 0.36f
            val radL = radW * (1.35f + Random.nextFloat() * 0.65f) // elongated along bullet exit vector!
            addBloodDecal(
                x = sx,
                z = sz,
                rotY = shotYawRad + (Random.nextFloat() - 0.5f) * 0.35f,
                startRadX = radW * 0.65f,
                startRadZ = radL * 0.65f,
                targetRadX = radW,
                targetRadZ = radL,
                growRate = 1.6f,
                alpha = 0.86f + Random.nextFloat() * 0.12f,
                isKillPool = false
            )
        }
    }

    private fun addBloodDecal(
        x: Float,
        z: Float,
        rotY: Float,
        startRadX: Float,
        startRadZ: Float,
        targetRadX: Float,
        targetRadZ: Float,
        growRate: Float,
        alpha: Float,
        isKillPool: Boolean
    ) {
        val d = bloodDecals[nextBloodDecalIdx]
        nextBloodDecalIdx = (nextBloodDecalIdx + 1) % bloodDecals.size
        d.x = x.coerceIn(-WORLD_HALF_SIZE + 1f, WORLD_HALF_SIZE - 1f)
        d.z = z.coerceIn(-WORLD_HALF_SIZE + 1f, WORLD_HALF_SIZE - 1f)
        d.rotY = rotY
        d.radiusX = startRadX
        d.radiusZ = startRadZ
        d.targetRadiusX = targetRadX
        d.targetRadiusZ = targetRadZ
        d.growRate = growRate
        d.alpha = alpha
        d.wetness = 1.0f
        d.variant = Random.nextFloat()
        d.age = 0f
        d.active = true
        d.isKillPool = isKillPool
    }

    private fun clearBloodDecals() {
        for (i in bloodDecals.indices) {
            bloodDecals[i].active = false
        }
        nextBloodDecalIdx = 0
    }

    private fun updateBloodDecals(dt: Float) {
        for (i in bloodDecals.indices) {
            val d = bloodDecals[i]
            if (!d.active) continue
            d.age += dt
            if (d.radiusX < d.targetRadiusX) {
                d.radiusX = min(d.targetRadiusX, d.radiusX + d.growRate * dt)
            }
            if (d.radiusZ < d.targetRadiusZ) {
                d.radiusZ = min(d.targetRadiusZ, d.radiusZ + d.growRate * dt)
            }
            // Fresh blood stays glossy wet for a long time on rain-slicked asphalt
            d.wetness = (1.0f - (d.age / 65f) * 0.35f).coerceIn(0.62f, 1.0f)
            if (d.age > 95f) {
                d.alpha = max(0f, d.alpha - dt * 0.08f)
                if (d.alpha <= 0.01f) d.active = false
            }
        }
    }

    private fun springArmRayFraction(startX: Float, startZ: Float, endX: Float, endZ: Float): Float {
        val dx = endX - startX
        val dz = endZ - startZ
        val len = hypot(dx, dz)
        if (len < 0.05f) return 1f
        val dirX = dx / len
        val dirZ = dz / len
        var best = 1f
        for (prop in staticProps) {
            if (!prop.isBuilding && prop.meshId != MeshId.MOSSY_BOULDER) continue
            val t = raySphereXZ(startX, startZ, dirX, dirZ, prop.x, prop.z, prop.collisionRadius + 0.45f)
            if (t != null && t > 0f && t < len) {
                best = min(best, (t - 0.25f) / len)
            }
        }
        for (st in structures) {
            if (st.type == StructureType.SOLAR_FLOODLIGHT) continue
            val t = raySphereXZ(startX, startZ, dirX, dirZ, st.x, st.z, st.type.radius + 0.30f)
            if (t != null && t > 0f && t < len) {
                best = min(best, (t - 0.20f) / len)
            }
        }
        return best.coerceIn(0.28f, 1f)
    }

    private fun raySphereXZ(ox: Float, oz: Float, dx: Float, dz: Float, cx: Float, cz: Float, r: Float): Float? {
        val fx = ox - cx
        val fz = oz - cz
        val a = dx * dx + dz * dz
        if (a < 1e-6f) return null
        val b = 2f * (fx * dx + fz * dz)
        val c = fx * fx + fz * fz - r * r
        val disc = b * b - 4f * a * c
        if (disc < 0f) return null
        val t = (-b - sqrt(disc)) / (2f * a)
        return if (t >= 0f) t else null
    }

    private fun updateDayNightCycle(dt: Float) {
        val prevPhase = currentPhase
        timeOfDay += dt / DAY_CYCLE_SECONDS
        if (timeOfDay >= 1f) {
            timeOfDay -= 1f
            wave++
            ammoParts += 18 + wave * 4
            scrap += 16 + wave * 4
            concrete += 14 + wave * 3
            reserveAmmo[WeaponType.ASSAULT_RIFLE] = (reserveAmmo[WeaponType.ASSAULT_RIFLE] ?: 0) + 45
            reserveAmmo[WeaponType.SHOTGUN] = (reserveAmmo[WeaponType.SHOTGUN] ?: 0) + 12
            showBanner("AMANHECEU! ONDA $wave (+MUNIÇÃO E RECURSOS)", false, 4.0f)
            emitAutoSave()
        }

        currentPhase = when {
            timeOfDay < 0.48f -> DayPhase.DAY
            timeOfDay < 0.60f -> DayPhase.DUSK
            timeOfDay < 0.90f -> DayPhase.NIGHT
            else -> DayPhase.DAWN
        }

        if (prevPhase != currentPhase) {
            when (currentPhase) {
                DayPhase.DUSK -> showBanner("ENTARDECER • HORDA SE APROXIMANDO! FORTIFIQUE", true, 4.2f)
                DayPhase.NIGHT -> {
                    showBanner("NOITE DA ONDA $wave • LANTERNA TÁTICA ATIVADA!", true, 4.5f)
                    camera.addShake(0.30f)
                    val burstCount = (4 + wave * 2).coerceAtMost(11)
                    repeat(burstCount) { spawnZombie(isNightHorde = true) }
                }
                DayPhase.DAWN -> showBanner("AMANHECER • HORDA ENFRAQUECENDO", false, 3.0f)
                DayPhase.DAY -> Unit
            }
        }

        val maxZombies = when (currentPhase) {
            DayPhase.DAY -> 7 + wave
            DayPhase.DUSK -> 11 + wave * 2
            DayPhase.NIGHT -> (18 + wave * 4).coerceAtMost(36)
            DayPhase.DAWN -> 8 + wave
        }
        val spawnInterval = when (currentPhase) {
            DayPhase.DAY -> 5.2f
            DayPhase.DUSK -> 3.0f
            DayPhase.NIGHT -> max(1.1f, 2.5f - wave * 0.16f)
            DayPhase.DAWN -> 4.5f
        }
        spawnAccumulator += dt
        if (spawnAccumulator >= spawnInterval) {
            spawnAccumulator = 0f
            if (zombies.size < maxZombies) {
                spawnZombie(isNightHorde = currentPhase == DayPhase.NIGHT)
            }
        }

        resourceSpawnAccumulator += dt
        if (resourceSpawnAccumulator >= 2.4f) {
            resourceSpawnAccumulator = 0f
            if (resources.size < 34) spawnResourceNode()
        }

        updateDayNightEnvironment()
    }

    private fun updateDayNightEnvironment() {
        // Cinematic The Last of Us Pacific Northwest Overgrown Valley Lighting (Damp Woodland Day, Golden Dusk, Misty Night)
        val dayEnv = WorldEnvironment3D(
            sunDirection = Vec3(0.46f, 0.78f, 0.42f).normalized(),
            sunColor = Color3(1.0f, 0.93f, 0.80f),
            sunEnergy = 2.05f,
            skyAmbient = Color3(0.34f, 0.41f, 0.44f),
            groundAmbient = Color3(0.11f, 0.16f, 0.10f),
            fogColor = Color3(0.24f, 0.29f, 0.28f),
            fogDensity = 0.0135f,
            clearColor = Color3(0.14f, 0.18f, 0.18f),
            exposure = 1.24f,
            flashlightIntensity = 0.22f,
            wetness = 0.88f
        )
        val duskEnv = WorldEnvironment3D(
            sunDirection = Vec3(0.84f, 0.28f, 0.32f).normalized(),
            sunColor = Color3(1.0f, 0.56f, 0.26f),
            sunEnergy = 1.65f,
            skyAmbient = Color3(0.27f, 0.21f, 0.23f),
            groundAmbient = Color3(0.08f, 0.09f, 0.07f),
            fogColor = Color3(0.21f, 0.16f, 0.15f),
            fogDensity = 0.0165f,
            clearColor = Color3(0.11f, 0.09f, 0.09f),
            exposure = 1.18f,
            flashlightIntensity = 0.95f,
            wetness = 0.92f
        )
        val nightEnv = WorldEnvironment3D(
            sunDirection = Vec3(-0.38f, 0.68f, -0.45f).normalized(),
            sunColor = Color3(0.38f, 0.58f, 0.88f),
            sunEnergy = 0.72f,
            skyAmbient = Color3(0.09f, 0.15f, 0.21f),
            groundAmbient = Color3(0.03f, 0.06f, 0.05f),
            fogColor = Color3(0.05f, 0.09f, 0.12f),
            fogDensity = 0.022f,
            clearColor = Color3(0.03f, 0.05f, 0.08f),
            exposure = 1.16f,
            flashlightIntensity = 1.70f,
            wetness = 0.94f
        )
        val dawnEnv = WorldEnvironment3D(
            sunDirection = Vec3(-0.74f, 0.38f, 0.36f).normalized(),
            sunColor = Color3(0.98f, 0.78f, 0.58f),
            sunEnergy = 1.48f,
            skyAmbient = Color3(0.27f, 0.32f, 0.35f),
            groundAmbient = Color3(0.09f, 0.13f, 0.10f),
            fogColor = Color3(0.19f, 0.23f, 0.23f),
            fogDensity = 0.0155f,
            clearColor = Color3(0.10f, 0.13f, 0.14f),
            exposure = 1.20f,
            flashlightIntensity = 0.55f,
            wetness = 0.90f
        )

        environment = when {
            timeOfDay < 0.42f -> dayEnv
            timeOfDay < 0.54f -> lerpEnv(dayEnv, duskEnv, (timeOfDay - 0.42f) / 0.12f)
            timeOfDay < 0.65f -> lerpEnv(duskEnv, nightEnv, (timeOfDay - 0.54f) / 0.11f)
            timeOfDay < 0.86f -> nightEnv
            timeOfDay < 0.95f -> lerpEnv(nightEnv, dawnEnv, (timeOfDay - 0.86f) / 0.09f)
            else -> lerpEnv(dawnEnv, dayEnv, (timeOfDay - 0.95f) / 0.05f)
        }
    }

    private fun lerpEnv(a: WorldEnvironment3D, b: WorldEnvironment3D, t: Float): WorldEnvironment3D {
        val k = t.coerceIn(0f, 1f)
        val dir = Vec3(
            a.sunDirection.x + (b.sunDirection.x - a.sunDirection.x) * k,
            a.sunDirection.y + (b.sunDirection.y - a.sunDirection.y) * k,
            a.sunDirection.z + (b.sunDirection.z - a.sunDirection.z) * k
        ).normalized()
        return WorldEnvironment3D(
            sunDirection = dir,
            sunColor = Color3.lerp(a.sunColor, b.sunColor, k),
            sunEnergy = a.sunEnergy + (b.sunEnergy - a.sunEnergy) * k,
            skyAmbient = Color3.lerp(a.skyAmbient, b.skyAmbient, k),
            groundAmbient = Color3.lerp(a.groundAmbient, b.groundAmbient, k),
            fogColor = Color3.lerp(a.fogColor, b.fogColor, k),
            fogDensity = a.fogDensity + (b.fogDensity - a.fogDensity) * k,
            clearColor = Color3.lerp(a.clearColor, b.clearColor, k),
            exposure = a.exposure + (b.exposure - a.exposure) * k,
            flashlightIntensity = a.flashlightIntensity + (b.flashlightIntensity - a.flashlightIntensity) * k,
            wetness = a.wetness + (b.wetness - a.wetness) * k
        )
    }

    private fun updateResources() {
        val iter = resources.iterator()
        while (iter.hasNext()) {
            val res = iter.next()
            if (hypot(res.x - playerX, res.z - playerZ) < 2.25f) {
                when (res.kind) {
                    ResourceKind.AMMO_PARTS -> {
                        ammoParts += res.amount
                        reserveAmmo[WeaponType.ASSAULT_RIFLE] = (reserveAmmo[WeaponType.ASSAULT_RIFLE] ?: 0) + 12
                        reserveAmmo[WeaponType.SHOTGUN] = (reserveAmmo[WeaponType.SHOTGUN] ?: 0) + 3
                        reserveAmmo[WeaponType.PISTOL] = (reserveAmmo[WeaponType.PISTOL] ?: 0) + 10
                    }
                    ResourceKind.SCRAP -> scrap += res.amount
                    ResourceKind.CONCRETE -> concrete += res.amount
                }
                val col = when (res.kind) {
                    ResourceKind.AMMO_PARTS -> Color3(0.12f, 0.94f, 0.62f)
                    ResourceKind.SCRAP -> Color3(0.94f, 0.56f, 0.22f)
                    ResourceKind.CONCRETE -> Color3(0.78f, 0.82f, 0.88f)
                }
                spawnBurst(res.x, 0.55f, res.z, col, 6)
                iter.remove()
            }
        }
    }

    private fun updateStructuresAndTurrets(dt: Float) {
        val sIter = structures.iterator()
        while (sIter.hasNext()) {
            val st = sIter.next()
            if (st.hitFlash > 0f) st.hitFlash = max(0f, st.hitFlash - dt * 4f)
            if (st.hp <= 0f) {
                spawnBurst(st.x, 1.0f, st.z, Color3(0.95f, 0.35f, 0.15f), 16)
                camera.addShake(0.35f)
                showBanner("${st.type.titlePt.uppercase()} DESTRUÍDO!", true, 2.5f)
                sIter.remove()
                continue
            }
            if (st.type == StructureType.PLASMA_TURRET) {
                if (st.fireCooldown > 0f) st.fireCooldown -= dt
                var target: ZombieNode? = null
                var bestDist = 18.5f
                for (z in zombies) {
                    if (z.isDying) continue
                    val d = hypot(z.x - st.x, z.z - st.z)
                    if (d < bestDist) {
                        bestDist = d
                        target = z
                    }
                }
                if (target != null) {
                    val dx = target.x - st.x
                    val dz = target.z - st.z
                    val aimDeg = Math.toDegrees(atan2(dx.toDouble(), dz.toDouble())).toFloat()
                    st.rotationY = lerpAngleDeg(st.rotationY, aimDeg, 1f - exp((-11f * dt).toDouble()).toFloat())
                    if (st.fireCooldown <= 0f) {
                        val inv = 1f / bestDist.coerceAtLeast(0.01f)
                        val dmg = 24f * (1f + turretLevel * 0.25f)
                        target.hp -= dmg
                        target.hitFlash = 1f
                        target.hitFlinch = 0.72f
                        target.hitZone = 0
                        val muzzleX = st.x + dx * inv * 1.15f
                        val muzzleZ = st.z + dz * inv * 1.15f
                        tracers.add(
                            TracerNode(
                                x = muzzleX, y = 1.24f, z = muzzleZ,
                                vx = dx * inv * 60f, vy = 0f, vz = dz * inv * 60f,
                                yawDeg = aimDeg, pitchDeg = 0f,
                                fromTurret = true,
                                life = (bestDist / 60f).coerceIn(0.05f, 0.35f),
                                gravity = 0f
                            )
                        )
                        spawnBurst(muzzleX, 1.24f, muzzleZ, Color3(0.32f, 0.90f, 1.0f), 3)
                        spawnArterialBloodSpray(
                            hitX = target.x, hitY = 1.15f, hitZ = target.z,
                            dirX = dx * inv, dirY = 0f, dirZ = dz * inv,
                            isHeadshot = false, isShotgun = false, isKill = target.hp <= 0f
                        )
                        if (target.hp <= 0f && !target.isDying) {
                            triggerZombieDeathCollapse(target, ballisticKnockback = false, shotDirX = dx * inv, shotDirZ = dz * inv)
                        }
                        st.fireCooldown = max(0.30f, 0.68f / (1f + turretLevel * 0.22f))
                    }
                } else {
                    // Slow autonomous radar sentry sweep when perimeter is clear
                    st.rotationY = (st.rotationY + dt * 22f) % 360f
                }
            }
        }
    }

    private fun triggerZombieDeathCollapse(
        z: ZombieNode,
        ballisticKnockback: Boolean,
        shotDirX: Float = 0f,
        shotDirZ: Float = 0f
    ) {
        z.isDying = true
        z.deathProgress = 0f
        z.deathLingerTimer = 2.2f
        z.deathStyle = if (ballisticKnockback) 0 else 1

        // Spawn expanding glossy wet blood pool underneath the dying zombie!
        val poolOffsetX = shotDirX * 0.42f
        val poolOffsetZ = shotDirZ * 0.42f
        val targetRad = if (z.kind.isBrute) 1.75f else (1.08f + Random.nextFloat() * 0.44f)
        addBloodDecal(
            x = z.x + poolOffsetX,
            z = z.z + poolOffsetZ,
            rotY = Random.nextFloat() * (2f * PI.toFloat()),
            startRadX = 0.24f,
            startRadZ = 0.24f,
            targetRadX = targetRad,
            targetRadZ = targetRad * (0.90f + Random.nextFloat() * 0.25f),
            growRate = 0.34f,
            alpha = 0.96f,
            isKillPool = true
        )
        // Secondary satellite blood pool from torso/head landing
        addBloodDecal(
            x = z.x + poolOffsetX * 1.9f + (Random.nextFloat() - 0.5f) * 0.45f,
            z = z.z + poolOffsetZ * 1.9f + (Random.nextFloat() - 0.5f) * 0.45f,
            rotY = Random.nextFloat() * (2f * PI.toFloat()),
            startRadX = 0.20f,
            startRadZ = 0.20f,
            targetRadX = targetRad * 0.68f,
            targetRadZ = targetRad * 0.78f,
            growRate = 0.42f,
            alpha = 0.90f,
            isKillPool = false
        )
        onZombieKilled(z)
    }

    private fun updateZombies(dt: Float) {
        val armorMitigation = (1f - armorLevel * 0.12f).coerceAtLeast(0.4f)
        val nightSpeedBoost = if (currentPhase == DayPhase.NIGHT) 1.18f else 0.92f
        val flinchDecay = exp((-6.5f * dt).toDouble()).toFloat()

        val iter = zombies.iterator()
        while (iter.hasNext()) {
            val z = iter.next()
            if (z.hitFlash > 0f) z.hitFlash = max(0f, z.hitFlash - dt * 4f)
            if (z.hitFlinch > 0.01f) z.hitFlinch *= flinchDecay else z.hitFlinch = 0f

            // Multi-stage TLOU physical collapse animation onto asphalt before cleanup!
            if (z.isDying) {
                if (z.deathProgress < 1f) {
                    z.deathProgress = min(1f, z.deathProgress + dt * 1.35f)
                } else {
                    z.deathLingerTimer -= dt
                    if (z.deathLingerTimer <= 0f) {
                        iter.remove()
                    }
                }
                continue
            }

            // Stagger briefly slows zombie gait when taking gunfire hits
            val staggerSlow = 1f - z.hitFlinch * 0.62f
            z.animPhase += dt * (4.4f + z.kind.speed * 0.85f) * staggerSlow
            if (z.attackCooldown > 0f) z.attackCooldown -= dt

            var targetX = playerX
            var targetZ = playerZ
            var targetStruct: StructureNode? = null
            val distPlayer = hypot(playerX - z.x, playerZ - z.z)

            // Tactical crouch slightly reduces zombie aggro pull compared to nearby noisy structures!
            val stealthFactor = if (isCrouching) 1.22f else 0.80f
            var bestStructDist = distPlayer * stealthFactor
            for (i in 0 until structures.size) {
                val s = structures[i]
                val ds = hypot(s.x - z.x, s.z - z.z)
                if (ds < bestStructDist && ds < 14f) {
                    bestStructDist = ds
                    targetStruct = s
                    targetX = s.x
                    targetZ = s.z
                }
            }

            var lightSlow = 1f
            if (currentPhase == DayPhase.NIGHT || currentPhase == DayPhase.DUSK) {
                for (i in 0 until structures.size) {
                    val s = structures[i]
                    if (s.type == StructureType.SOLAR_FLOODLIGHT && hypot(s.x - z.x, s.z - z.z) < 9.5f) {
                        lightSlow = 0.74f
                        break
                    }
                }
            }

            val dx = targetX - z.x
            val dz = targetZ - z.z
            val dist = hypot(dx, dz).coerceAtLeast(0.01f)
            val spd = z.kind.speed * nightSpeedBoost * lightSlow * staggerSlow

            var dirX = dx / dist
            var dirZ = dz / dist
            for (i in 0 until staticProps.size) {
                val prop = staticProps[i]
                val pdx = z.x - prop.x
                val pdz = z.z - prop.z
                val pd = hypot(pdx, pdz)
                val avoid = prop.collisionRadius + z.kind.radius + 0.85f
                if (pd < avoid && pd > 0.01f) {
                    val push = (avoid - pd) / avoid
                    dirX += (pdx / pd) * push * 2.2f
                    dirZ += (pdz / pd) * push * 2.2f
                }
            }
            // Also steer around solid turrets & non-target structures so zombies don't snag on turret bases!
            for (i in 0 until structures.size) {
                val st = structures[i]
                if (st === targetStruct) continue
                val sdx = z.x - st.x
                val sdz = z.z - st.z
                val sd = hypot(sdx, sdz)
                val avoid = st.type.radius + z.kind.radius + 0.70f
                if (sd < avoid && sd > 0.01f) {
                    val push = (avoid - sd) / avoid
                    dirX += (sdx / sd) * push * 2.4f
                    dirZ += (sdz / sd) * push * 2.4f
                }
            }
            val dLen = hypot(dirX, dirZ).coerceAtLeast(0.01f)
            dirX /= dLen
            dirZ /= dLen

            z.facingY = lerpAngleDeg(
                z.facingY,
                Math.toDegrees(atan2(dirX.toDouble(), dirZ.toDouble())).toFloat(),
                1f - exp((-9f * dt).toDouble()).toFloat()
            )
            val stopDist = if (targetStruct != null) targetStruct.type.radius + z.kind.radius else PLAYER_RADIUS + z.kind.radius + 0.15f
            val animBlendAlpha = 1f - exp((-7.5f * dt).toDouble()).toFloat()

            if (dist > stopDist) {
                val prevZx = z.x
                val prevZz = z.z
                val nx = z.x + dirX * spd * dt
                val nz = z.z + dirZ * spd * dt
                val resolved = resolveObstacleCollision(nx, nz, z.kind.radius, collideWalls = true)
                z.x = resolved.first
                z.z = resolved.second
                val zMoved = hypot(z.x - prevZx, z.z - prevZz)
                val isStuckOrFarIdle = zMoved < 0.004f
                z.idleBlend += ((if (isStuckOrFarIdle) 1f else 0f) - z.idleBlend) * animBlendAlpha
                z.biteBlend += (0f - z.biteBlend) * animBlendAlpha
            } else {
                // Close melee range -> smooth blend into real Zombie Bite mocap animation!
                z.idleBlend += (0f - z.idleBlend) * animBlendAlpha
                z.biteBlend += (1f - z.biteBlend) * animBlendAlpha
                z.biteAnimTime += dt * 1.45f
                if (z.attackCooldown <= 0f) {
                    if (targetStruct != null) {
                        targetStruct.hp -= z.kind.damage
                        targetStruct.hitFlash = 1f
                        z.attackCooldown = 1.05f
                    } else if (rollInvulnTimer > 0f) {
                        // Tactical Dodge Roll i-frames! Zombie lunges & misses cleanly!
                        z.attackCooldown = 0.72f
                    } else {
                        playerHp -= z.kind.damage * armorMitigation
                        playerHitFlash = 1f
                        hitFlinchTime = 0.001f
                        hitFlinchBlend = 0.45f
                        damageVignette = 1f
                        camera.addShake(0.36f)
                        z.attackCooldown = 0.95f
                        if (playerHp <= 0f) {
                            playerHp = 0f
                            isGameOver = true
                            onGameOverSignal.emit(snapshotHud())
                            return
                        }
                    }
                }
            }
        }
    }

    private fun onZombieKilled(z: ZombieNode) {
        zombiesKilled++
        ammoParts += z.kind.ammoPartsReward
        scrap += z.kind.scrapReward
        // Brutal final arterial blood burst upon death collapse!
        spawnBurst(z.x, 0.85f, z.z, Color3(0.55f, 0.025f, 0.028f), 16)
        if (Random.nextFloat() < 0.36f) {
            resources.add(
                ResourceNode(
                    id = nextEntityId++,
                    kind = when (Random.nextInt(3)) {
                        0 -> ResourceKind.AMMO_PARTS
                        1 -> ResourceKind.SCRAP
                        else -> ResourceKind.CONCRETE
                    },
                    x = z.x, z = z.z, amount = 6 + wave
                )
            )
        }
    }

    private fun updateTracers(dt: Float) {
        val iter = tracers.iterator()
        while (iter.hasNext()) {
            val t = iter.next()
            if (t.gravity > 0f) {
                t.vy -= t.gravity * dt
                t.pitchDeg = -Math.toDegrees(atan2(t.vy.toDouble(), hypot(t.vx, t.vz).toDouble())).toFloat()
            }
            t.x += t.vx * dt
            t.y += t.vy * dt
            t.z += t.vz * dt
            t.life -= dt
            if (t.life <= 0f || t.y <= 0.03f) iter.remove()
        }
    }

    private fun updateParticles(dt: Float) {
        val iter = particles.iterator()
        while (iter.hasNext()) {
            val pt = iter.next()
            pt.life -= dt
            if (pt.life <= 0f) {
                iter.remove()
                continue
            }
            pt.position.x += pt.velocity.x * dt
            pt.position.z += pt.velocity.z * dt
            val nextY = pt.position.y + pt.velocity.y * dt
            if (nextY <= 0.035f) {
                if (pt.bounceFloor && abs(pt.velocity.y) > 0.7f) {
                    // Brass shell casings & hot ricochet sparks bounce crisply on wet asphalt!
                    pt.position.y = 0.04f
                    pt.velocity.y = -pt.velocity.y * 0.42f
                    pt.velocity.x *= 0.68f
                    pt.velocity.z *= 0.68f
                } else {
                    if (pt.isBloodDrop && abs(pt.velocity.y) > 1.8f && Random.nextFloat() < 0.24f) {
                        // Flying arterial droplet paints a satellite micro-splatter right where it hits asphalt!
                        val r = 0.16f + Random.nextFloat() * 0.22f
                        addBloodDecal(
                            x = pt.position.x,
                            z = pt.position.z,
                            rotY = Random.nextFloat() * (2f * PI.toFloat()),
                            startRadX = r * 0.8f,
                            startRadZ = r * 0.8f,
                            targetRadX = r,
                            targetRadZ = r * (0.95f + Random.nextFloat() * 0.35f),
                            growRate = 1.2f,
                            alpha = 0.82f,
                            isKillPool = false
                        )
                    }
                    pt.position.y = 0.035f
                    pt.velocity.x *= 0.2f
                    pt.velocity.y = 0f
                    pt.velocity.z *= 0.2f
                    if (pt.isBloodDrop) {
                        pt.life = min(pt.life, 0.06f)
                    }
                }
            } else {
                pt.position.y = nextY
                pt.velocity.y -= pt.gravity * dt
            }
        }
    }

    private fun spawnBurst(x: Float, y: Float, z: Float, color: Color3, count: Int) {
        if (particles.size > 315) return
        repeat(count) {
            val a = Random.nextFloat() * (2f * PI.toFloat())
            val sp = 1.4f + Random.nextFloat() * 3.8f
            particles.add(
                Particle3D(
                    position = Vec3(x, y, z),
                    velocity = Vec3(cos(a) * sp, 1.8f + Random.nextFloat() * 3.2f, sin(a) * sp),
                    color = color,
                    life = 0.35f + Random.nextFloat() * 0.25f,
                    maxLife = 0.6f,
                    size = 0.085f + Random.nextFloat() * 0.085f,
                    gravity = 10.5f
                )
            )
        }
    }

    private fun updateBuildPreview() {
        val rad = Math.toRadians(camera.yawDeg.toDouble())
        val rawX = playerX + sin(rad).toFloat() * 4.4f
        val rawZ = playerZ + cos(rad).toFloat() * 4.4f
        previewX = (round(rawX / GRID_SNAP) * GRID_SNAP).coerceIn(-WORLD_HALF_SIZE + 4f, WORLD_HALF_SIZE - 4f)
        previewZ = (round(rawZ / GRID_SNAP) * GRID_SNAP).coerceIn(-WORLD_HALF_SIZE + 4f, WORLD_HALF_SIZE - 4f)

        val st = selectedStructure
        val hasResources = ammoParts >= st.ammoPartsCost && scrap >= st.scrapCost && concrete >= st.concreteCost
        var blocked = false
        for (prop in staticProps) {
            if (hypot(prop.x - previewX, prop.z - previewZ) < prop.collisionRadius + st.radius + 0.4f) {
                blocked = true; break
            }
        }
        if (!blocked) {
            for (existing in structures) {
                if (hypot(existing.x - previewX, existing.z - previewZ) < existing.type.radius + st.radius + 0.25f) {
                    blocked = true; break
                }
            }
        }
        previewValid = hasResources && !blocked
    }

    private fun spawnResourceNode() {
        repeat(8) {
            val rx = (Random.nextFloat() * 2f - 1f) * (WORLD_HALF_SIZE - 6f)
            val rz = (Random.nextFloat() * 2f - 1f) * (WORLD_HALF_SIZE - 6f)
            if (isPositionClearOfProps(rx, rz, 1.3f)) {
                val roll = Random.nextFloat()
                val kind = when {
                    roll < 0.44f -> ResourceKind.AMMO_PARTS
                    roll < 0.74f -> ResourceKind.SCRAP
                    else -> ResourceKind.CONCRETE
                }
                resources.add(
                    ResourceNode(
                        id = nextEntityId++, kind = kind,
                        x = rx, z = rz,
                        amount = 6 + Random.nextInt(5) + wave
                    )
                )
                return
            }
        }
    }

    private fun spawnZombie(isNightHorde: Boolean) {
        val angle = Random.nextFloat() * (2f * PI.toFloat())
        val dist = if (isNightHorde) 20f + Random.nextFloat() * 14f else 24f + Random.nextFloat() * 18f
        val zx = (playerX + cos(angle) * dist).coerceIn(-WORLD_HALF_SIZE + 3f, WORLD_HALF_SIZE - 3f)
        val zz = (playerZ + sin(angle) * dist).coerceIn(-WORLD_HALF_SIZE + 3f, WORLD_HALF_SIZE - 3f)
        if (!isPositionClearOfProps(zx, zz, 1.4f)) return

        val roll = Random.nextFloat()
        val kind = when {
            wave >= 2 && isNightHorde && roll < (0.14f + wave * 0.03f).coerceAtMost(0.30f) -> ZombieKind.BRUTE
            isNightHorde && roll < 0.50f -> ZombieKind.RUNNER
            else -> ZombieKind.WALKER
        }
        val hpScale = 1f + (wave - 1) * 0.20f
        zombies.add(
            ZombieNode(
                id = nextEntityId++, kind = kind,
                x = zx, z = zz, facingY = 0f,
                hp = kind.maxHp * hpScale, maxHp = kind.maxHp * hpScale
            )
        )
    }

    private fun isPositionClearOfProps(x: Float, z: Float, rad: Float): Boolean {
        for (p in staticProps) {
            if (hypot(p.x - x, p.z - z) < p.collisionRadius + rad) return false
        }
        return true
    }

    private fun resolveObstacleCollision(x: Float, z: Float, radius: Float, collideWalls: Boolean): Pair<Float, Float> {
        var rx = x
        var rz = z
        // 2-pass smooth radial relaxation prevents snagging between adjacent turrets, boulders, and ruins
        repeat(2) {
            for (p in staticProps) {
                val dx = rx - p.x
                val dz = rz - p.z
                val d = hypot(dx, dz)
                val minD = p.collisionRadius + radius
                if (d < minD && d > 0.001f) {
                    val push = minD - d
                    rx += (dx / d) * push
                    rz += (dz / d) * push
                }
            }
            if (collideWalls) {
                for (s in structures) {
                    val dx = rx - s.x
                    val dz = rz - s.z
                    val d = hypot(dx, dz)
                    val minD = s.type.radius + radius
                    if (d < minD && d > 0.001f) {
                        val push = minD - d
                        rx += (dx / d) * push
                        rz += (dz / d) * push
                    }
                }
            }
        }
        return rx to rz
    }

    /** Zero-allocation Interactive 3D Grass contact interactor packer (Player + nearest 23 Zombies). */
    fun fillGrassInteractors(): Int {
        var count = 0
        // Slot 0: Operator Velikan (wider bend swath when crouching or rolling through tall grass!)
        val playerRad = 1.15f + crouchBlend * 0.28f + rollBlend * 0.45f
        val playerStr = (1.08f + rollBlend * 0.35f) * (1f - (playerY * 0.65f).coerceIn(0f, 0.85f))
        grassInteractors[0] = playerX
        grassInteractors[1] = playerZ
        grassInteractors[2] = playerRad
        grassInteractors[3] = playerStr
        count++

        // Slots 1..23: Active nearby zombies parting & flattening grass as they stalk the player
        val maxDistSq = 28f * 28f
        for (i in 0 until zombies.size) {
            if (count >= InteractiveGrassShader.MAX_INTERACTORS) break
            val z = zombies[i]
            val dx = z.x - playerX
            val dz = z.z - playerZ
            if (dx * dx + dz * dz > maxDistSq) continue
            val o = count * 4
            grassInteractors[o] = z.x
            grassInteractors[o + 1] = z.z
            grassInteractors[o + 2] = z.kind.radius + (if (z.isDying) 0.95f else 0.68f)
            grassInteractors[o + 3] = if (z.kind.isBrute) 1.38f else if (z.isDying) 1.15f else 1.0f
            count++
        }
        return count
    }

    /** Zero-allocation Dynamic OmniLight3D pool filler for 60–120 FPS rendering. */
    fun fillActiveLights(): Int {
        val maxLights = when (graphicsQuality) {
            GraphicsQuality.ULTRA -> 8
            GraphicsQuality.HIGH -> 6
            GraphicsQuality.BALANCED -> 4
        }
        var count = 0
        val nightBoost = if (currentPhase == DayPhase.NIGHT) 1.75f else if (currentPhase == DayPhase.DUSK) 1.25f else 0.55f

        // 1. Dynamic Muzzle Flash light when firing!
        if (muzzleFlashTimer > 0f && count < maxLights) {
            activeLightPool[count++].set(
                muzzleFlashPos.x, muzzleFlashPos.y, muzzleFlashPos.z,
                1.0f, 0.78f, 0.35f, 6.5f, 12.5f
            )
        }

        // 2. Tactical Rifle Headlamp / Flashlight beam projected ahead of operator
        if (count < maxLights) {
            val beamX = playerX + camera.forwardDir.x * 5.2f
            val beamZ = playerZ + camera.forwardDir.z * 5.2f
            activeLightPool[count++].set(
                beamX, 1.65f - crouchBlend * 0.40f, beamZ,
                0.96f, 0.98f, 1.0f, 3.2f * nightBoost, 14.5f
            )
        }

        // 3. Active Waypoint Beacon light
        val wx = waypointX
        val wz = waypointZ
        if (wx != null && wz != null && count < maxLights) {
            activeLightPool[count++].set(wx, 2.2f, wz, 0.22f, 0.80f, 1.0f, 2.8f, 10f)
        }

        // 4. Nearby Solar Floodlights & Safe Shelters (in-place nearest selection, zero list allocation!)
        for (i in 0 until structures.size) {
            if (count >= maxLights) break
            val st = structures[i]
            val distSq = (st.x - playerX) * (st.x - playerX) + (st.z - playerZ) * (st.z - playerZ)
            if (distSq > 36f * 36f) continue
            if (st.type == StructureType.SOLAR_FLOODLIGHT) {
                activeLightPool[count++].set(st.x, 3.1f, st.z, 1.0f, 0.88f, 0.60f, 4.5f * nightBoost, 17.0f)
            } else if (st.type == StructureType.SHELTER_BUNKER) {
                activeLightPool[count++].set(st.x, 2.2f, st.z, 1.0f, 0.68f, 0.25f, 3.2f * nightBoost, 14.0f)
            }
        }
        return count
    }

    fun emitAutoSave() {
        val session = SurvivalSessionEntity(
            id = 1,
            wave = wave,
            timeOfDay = timeOfDay,
            playerX = playerX,
            playerZ = playerZ,
            cameraYaw = camera.yawDeg,
            cameraMode = camera.mode.name,
            hp = playerHp,
            maxHp = playerMaxHp,
            activeWeapon = activeWeapon.name,
            rifleMag = magAmmo[WeaponType.ASSAULT_RIFLE] ?: 30,
            rifleReserve = reserveAmmo[WeaponType.ASSAULT_RIFLE] ?: 90,
            shotgunMag = magAmmo[WeaponType.SHOTGUN] ?: 8,
            shotgunReserve = reserveAmmo[WeaponType.SHOTGUN] ?: 24,
            pistolMag = magAmmo[WeaponType.PISTOL] ?: 15,
            pistolReserve = reserveAmmo[WeaponType.PISTOL] ?: 90,
            ammoParts = ammoParts,
            scrap = scrap,
            concrete = concrete,
            zombiesKilled = zombiesKilled,
            headshots = headshots,
            armorLevel = armorLevel,
            weaponModLevel = weaponModLevel,
            reloadLevel = reloadLevel,
            turretLevel = turretLevel
        )
        val structList = structures.map {
            BaseStructureEntity(
                uid = it.uid, type = it.type.name,
                posX = it.x, posZ = it.z, rotationY = it.rotationY,
                hp = it.hp, maxHp = it.maxHp, level = it.level
            )
        }
        onAutoSaveSignal.emit(session to structList)
    }

    fun snapshotHud(): GameHudState = synchronized(lock) {
        val dots = ArrayList<MapEntityDot>(staticProps.size + structures.size + zombies.size + resources.size + 2)
        for (p in staticProps) {
            when {
                p.isBuilding -> dots.add(MapEntityDot(p.x, p.z, MapDotKind.RUIN, p.collisionRadius))
                p.meshId == MeshId.PINE_TREE -> dots.add(MapEntityDot(p.x, p.z, MapDotKind.TREE, p.collisionRadius))
                p.meshId == MeshId.MOSSY_BOULDER -> dots.add(MapEntityDot(p.x, p.z, MapDotKind.BOULDER, p.collisionRadius))
            }
        }
        for (r in resources) {
            val k = when (r.kind) {
                ResourceKind.AMMO_PARTS -> MapDotKind.RESOURCE_AMMO
                ResourceKind.SCRAP -> MapDotKind.RESOURCE_SCRAP
                ResourceKind.CONCRETE -> MapDotKind.RESOURCE_CONCRETE
            }
            dots.add(MapEntityDot(r.x, r.z, k, 0.7f))
        }
        for (s in structures) {
            val k = when (s.type) {
                StructureType.SHELTER_BUNKER -> MapDotKind.SHELTER
                StructureType.PLASMA_TURRET -> MapDotKind.TURRET
                StructureType.BARRICADE_WALL -> MapDotKind.WALL
                StructureType.SOLAR_FLOODLIGHT -> MapDotKind.FLOODLIGHT
            }
            dots.add(MapEntityDot(s.x, s.z, k, s.type.radius))
        }
        var bloodDotsAdded = 0
        for (i in bloodDecals.indices) {
            val d = bloodDecals[i]
            if (d.active && d.isKillPool && d.age < 60f && bloodDotsAdded < 18) {
                dots.add(MapEntityDot(d.x, d.z, MapDotKind.BLOOD_ZONE, d.radiusX))
                bloodDotsAdded++
            }
        }
        var aliveZombies = 0
        for (z in zombies) {
            if (z.isDying) continue
            aliveZombies++
            dots.add(MapEntityDot(z.x, z.z, if (z.kind.isBrute) MapDotKind.BRUTE else MapDotKind.ZOMBIE, z.kind.radius))
        }
        dots.add(MapEntityDot(playerX, playerZ, MapDotKind.PLAYER, 1f))

        var inSafe = false
        for (s in structures) {
            if (s.type == StructureType.SHELTER_BUNKER && hypot(s.x - playerX, s.z - playerZ) < 6.8f) {
                inSafe = true; break
            }
        }

        val reloadFrac = if (isReloading && reloadDuration > 0f) {
            (1f - reloadTimer / reloadDuration).coerceIn(0f, 1f)
        } else 0f

        GameHudState(
            wave = wave,
            dayPhase = currentPhase,
            timeOfDay = timeOfDay,
            hp = playerHp,
            maxHp = playerMaxHp,
            stamina = stamina,
            isCrouching = isCrouching,
            isJumping = isJumping,
            isRolling = isRolling,
            isRollInvuln = rollInvulnTimer > 0f,
            canRoll = !isRolling && !isJumping && playerY <= 0.03f && rollCooldown <= 0f && stamina >= rollStaminaCost,
            combatAlertBlend = combatAlertBlend,
            isSwappingWeapon = weaponSwapProgress > 0.001f,
            currentFps = liveFps,
            frameTimeMs = liveFrameTimeMs,
            cameraMode = camera.mode,
            cameraYawDeg = camera.yawDeg,
            activeWeapon = activeWeapon,
            rifleMag = magAmmo[WeaponType.ASSAULT_RIFLE] ?: 0,
            rifleReserve = reserveAmmo[WeaponType.ASSAULT_RIFLE] ?: 0,
            shotgunMag = magAmmo[WeaponType.SHOTGUN] ?: 0,
            shotgunReserve = reserveAmmo[WeaponType.SHOTGUN] ?: 0,
            pistolMag = magAmmo[WeaponType.PISTOL] ?: 0,
            pistolReserve = reserveAmmo[WeaponType.PISTOL] ?: 0,
            isReloading = isReloading,
            reloadProgress = reloadFrac,
            isAds = isAds,
            isTargetLocked = targetLockedZombieId != null,
            isHeadshotLocked = targetLockedHeadshot,
            hitMarkerAlpha = hitMarkerAlpha,
            hitMarkerHeadshot = hitMarkerHeadshot,
            damageVignetteAlpha = damageVignette,
            ammoParts = ammoParts,
            scrap = scrap,
            concrete = concrete,
            zombiesAlive = aliveZombies,
            zombiesKilled = zombiesKilled,
            headshots = headshots,
            structuresCount = structures.size,
            inSafeZone = inSafe,
            buildModeActive = buildModeActive,
            selectedStructure = selectedStructure,
            canPlacePreview = previewValid,
            armorLevel = armorLevel,
            weaponModLevel = weaponModLevel,
            reloadLevel = reloadLevel,
            turretLevel = turretLevel,
            playerX = playerX,
            playerZ = playerZ,
            waypointX = waypointX,
            waypointZ = waypointZ,
            worldHalfSize = WORLD_HALF_SIZE,
            mapDots = dots,
            alertBanner = bannerText,
            isAlertDanger = bannerDanger,
            isGameOver = isGameOver,
            survivedSeconds = survivedTime.toInt()
        )
    }

    fun getWorldTime(): Float = worldTime

    /** Continuous 0 (Day) -> 1 (Night) atmospheric blend factor for the seamless 360° Sky Dome. */
    fun getNightFactor(): Float = when {
        timeOfDay < 0.44f -> 0f
        timeOfDay < 0.65f -> ((timeOfDay - 0.44f) / 0.21f).coerceIn(0f, 1f)
        timeOfDay < 0.86f -> 1f
        timeOfDay < 0.98f -> (1f - (timeOfDay - 0.86f) / 0.12f).coerceIn(0f, 1f)
        else -> 0f
    }

    private fun showBanner(msg: String, danger: Boolean, duration: Float) {
        bannerText = msg
        bannerDanger = danger
        bannerTimer = duration
    }

    private fun hypot(dx: Float, dz: Float): Float = sqrt(dx * dx + dz * dz)

    private fun wrapAngleDeg(deg: Float): Float {
        var a = deg % 360f
        if (a > 180f) a -= 360f
        if (a < -180f) a += 360f
        return a
    }

    /** Evaluates the exact measured cumulative Z travel (meters) of KinemIQ Dodge_roll.fbx (1.43s, 2.10m). */
    private fun sampleDodgeRollRootDist(timeSec: Float): Float {
        val frac = (timeSec / RM_ROLL_DUR).coerceIn(0f, 1f)
        val fPos = frac * (ROLL_CURVE_Z.size - 1)
        val i0 = kotlin.math.floor(fPos).toInt().coerceIn(0, ROLL_CURVE_Z.size - 1)
        val i1 = (i0 + 1).coerceAtMost(ROLL_CURVE_Z.size - 1)
        val a = fPos - i0
        return ROLL_CURVE_Z[i0] + (ROLL_CURVE_Z[i1] - ROLL_CURVE_Z[i0]) * a
    }

    private fun lerpAngleDeg(from: Float, to: Float, t: Float): Float {
        var diff = (to - from) % 360f
        if (diff > 180f) diff -= 360f
        if (diff < -180f) diff += 360f
        return from + diff * t
    }
}
