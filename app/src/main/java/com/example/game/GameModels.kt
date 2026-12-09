package com.example.game

import com.example.engine.CameraMode
import com.example.engine.MeshId

enum class DayPhase(val labelPt: String) {
    DAY("DIA • COLETA"),
    DUSK("ENTARDECER • ALERTA"),
    NIGHT("NOITE • HORDA"),
    DAWN("AMANHECER • SEGURO")
}

enum class WeaponType(
    val titlePt: String,
    val shortPt: String,
    val meshId: MeshId,
    val magSize: Int,
    val startReserve: Int,
    val fireInterval: Float,
    val damagePerPellet: Float,
    val pellets: Int,
    val spreadDeg: Float,
    val range: Float,
    val recoilPitch: Float,
    val reloadSeconds: Float
) {
    ASSAULT_RIFLE(
        titlePt = "Fuzil M4 Tático",
        shortPt = "FUZIL M4",
        meshId = MeshId.WEAPON_RIFLE,
        magSize = 30,
        startReserve = 120,
        fireInterval = 0.115f,
        damagePerPellet = 26f,
        pellets = 1,
        spreadDeg = 1.6f,
        range = 42f,
        recoilPitch = 1.1f,
        reloadSeconds = 1.65f
    ),
    SHOTGUN(
        titlePt = "Escopeta 12G",
        shortPt = "ESCOPETA",
        meshId = MeshId.WEAPON_SHOTGUN,
        magSize = 8,
        startReserve = 40,
        fireInterval = 0.70f,
        damagePerPellet = 19f,
        pellets = 6,
        spreadDeg = 5.5f,
        range = 20f,
        recoilPitch = 3.1f,
        reloadSeconds = 2.05f
    ),
    PISTOL(
        titlePt = "Pistola 9mm",
        shortPt = "PISTOLA",
        meshId = MeshId.WEAPON_PISTOL,
        magSize = 15,
        startReserve = 150,
        fireInterval = 0.22f,
        damagePerPellet = 21f,
        pellets = 1,
        spreadDeg = 1.2f,
        range = 30f,
        recoilPitch = 0.82f,
        reloadSeconds = 1.10f
    )
}

enum class ResourceKind(val labelPt: String) {
    AMMO_PARTS("Pólvora"),
    SCRAP("Sucata"),
    CONCRETE("Concreto")
}

enum class ZombieKind(
    val maxHp: Float,
    val speed: Float,
    val damage: Float,
    val radius: Float,
    val ammoPartsReward: Int,
    val scrapReward: Int,
    val isRunner: Boolean = false,
    val isBrute: Boolean = false
) {
    WALKER(58f, 2.7f, 10f, 0.58f, 7, 4),
    RUNNER(44f, 4.7f, 12f, 0.54f, 9, 5, isRunner = true),
    BRUTE(190f, 2.2f, 24f, 1.05f, 22, 16, isBrute = true)
}

enum class StructureType(
    val titlePt: String,
    val shortPt: String,
    val descriptionPt: String,
    val meshId: MeshId,
    val ammoPartsCost: Int,
    val scrapCost: Int,
    val concreteCost: Int,
    val maxHp: Float,
    val radius: Float
) {
    BARRICADE_WALL(
        titlePt = "Muralha Reforçada",
        shortPt = "Muralha",
        descriptionPt = "Barricada de concreto e aço para conter hordas.",
        meshId = MeshId.BARRICADE_WALL,
        ammoPartsCost = 4,
        scrapCost = 10,
        concreteCost = 14,
        maxHp = 240f,
        radius = 1.45f
    ),
    SHELTER_BUNKER(
        titlePt = "Abrigo Bunker",
        shortPt = "Abrigo",
        descriptionPt = "Bunker seguro iluminado que recupera HP próximo.",
        meshId = MeshId.SHELTER_BUNKER,
        ammoPartsCost = 12,
        scrapCost = 22,
        concreteCost = 28,
        maxHp = 450f,
        radius = 2.25f
    ),
    PLASMA_TURRET(
        titlePt = "Torre Automática",
        shortPt = "Torre",
        descriptionPt = "Dispara rajadas automáticas em zumbis no perímetro.",
        meshId = MeshId.PLASMA_TURRET,
        ammoPartsCost = 14,
        scrapCost = 26,
        concreteCost = 12,
        maxHp = 200f,
        radius = 1.25f
    ),
    SOLAR_FLOODLIGHT(
        titlePt = "Holofote Solar",
        shortPt = "Holofote",
        descriptionPt = "Ilumina as ruas à noite e desacelera infectados.",
        meshId = MeshId.SOLAR_FLOODLIGHT,
        ammoPartsCost = 6,
        scrapCost = 14,
        concreteCost = 8,
        maxHp = 150f,
        radius = 0.95f
    )
}

enum class CraftCategory(val labelPt: String) {
    GEAR("Armas & Colete"),
    BASE_TECH("Base & Defesa"),
    SUPPLIES("Munição & Meds")
}

enum class CraftRecipeId(
    val titlePt: String,
    val descriptionPt: String,
    val category: CraftCategory,
    val baseAmmoParts: Int,
    val baseScrap: Int,
    val baseConcrete: Int,
    val maxLevel: Int,
    val isConsumable: Boolean = false
) {
    BALLISTIC_VEST(
        titlePt = "Colete Balístico Kevlar",
        descriptionPt = "+30 HP Máximo e reduz dano de infectados em 12% por nível.",
        category = CraftCategory.GEAR,
        baseAmmoParts = 10,
        baseScrap = 18,
        baseConcrete = 10,
        maxLevel = 5
    ),
    WEAPON_MODS(
        titlePt = "Cano & Munição Perfurante",
        descriptionPt = "+20% de dano em Fuzil, Escopeta e Pistola por nível.",
        category = CraftCategory.GEAR,
        baseAmmoParts = 20,
        baseScrap = 18,
        baseConcrete = 6,
        maxLevel = 5
    ),
    TACTICAL_RELOAD(
        titlePt = "Recarga & Mobilidade Tática",
        descriptionPt = "+14% velocidade de recarga e +8% velocidade de corrida.",
        category = CraftCategory.GEAR,
        baseAmmoParts = 14,
        baseScrap = 16,
        baseConcrete = 8,
        maxLevel = 5
    ),
    TURRET_OVERCLOCK(
        titlePt = "Torres Automáticas Mk.II",
        descriptionPt = "+25% dano e cadência em todas as Torres da base.",
        category = CraftCategory.BASE_TECH,
        baseAmmoParts = 14,
        baseScrap = 26,
        baseConcrete = 16,
        maxLevel = 5
    ),
    CRAFT_AMMO_CRATE(
        titlePt = "Caixa de Munição Completa",
        descriptionPt = "Recarrega reserva: +90 Fuzil, +24 Escopeta e +60 Pistola.",
        category = CraftCategory.SUPPLIES,
        baseAmmoParts = 18,
        baseScrap = 10,
        baseConcrete = 0,
        maxLevel = 99,
        isConsumable = true
    ),
    MEDKIT_TRAUMA(
        titlePt = "Kit Médico de Combate",
        descriptionPt = "Restaura imediatamente +70% da saúde do operador.",
        category = CraftCategory.SUPPLIES,
        baseAmmoParts = 12,
        baseScrap = 8,
        baseConcrete = 0,
        maxLevel = 99,
        isConsumable = true
    ),
    SHELTER_REPAIR_KIT(
        titlePt = "Kit Reparo Estrutural",
        descriptionPt = "Restaura 100% da integridade de todos os abrigos, muralhas e torres.",
        category = CraftCategory.BASE_TECH,
        baseAmmoParts = 6,
        baseScrap = 18,
        baseConcrete = 18,
        maxLevel = 99,
        isConsumable = true
    );

    fun costForLevel(currentLevel: Int): Triple<Int, Int, Int> {
        val mult = if (isConsumable) 1f else 1f + currentLevel * 0.55f
        return Triple(
            (baseAmmoParts * mult).toInt(),
            (baseScrap * mult).toInt(),
            (baseConcrete * mult).toInt()
        )
    }
}

enum class MapDotKind {
    PLAYER,
    SHELTER,
    TURRET,
    WALL,
    FLOODLIGHT,
    ZOMBIE,
    BRUTE,
    RESOURCE_AMMO,
    RESOURCE_SCRAP,
    RESOURCE_CONCRETE,
    RUIN,
    TREE,
    BOULDER,
    BLOOD_ZONE
}

data class MapEntityDot(
    val x: Float,
    val z: Float,
    val kind: MapDotKind,
    val radius: Float = 1f
)

enum class TargetFps(val hz: Int, val labelPt: String) {
    FPS_60(60, "60 FPS (Base Estável)"),
    FPS_120(120, "120 FPS (Ultra Fluidez)")
}

enum class GraphicsQuality(val labelPt: String) {
    ULTRA("Ultra (8 Luzes + Asfalto HD)"),
    HIGH("Alta (6 Luzes)"),
    BALANCED("Equilibrada (4 Luzes)")
}

data class GameSettings(
    val quality: GraphicsQuality = GraphicsQuality.ULTRA,
    val targetFps: TargetFps = TargetFps.FPS_120,
    val showFpsCounter: Boolean = true,
    val autoFire: Boolean = true,
    val showDayTimer: Boolean = true,
    val hapticFeedback: Boolean = true,
    val lookSensitivity: Float = 0.24f
)

data class GameHudState(
    val wave: Int = 1,
    val dayPhase: DayPhase = DayPhase.DAY,
    val timeOfDay: Float = 0.14f,
    val hp: Float = 120f,
    val maxHp: Float = 120f,
    val stamina: Float = 100f,
    val isCrouching: Boolean = false,
    val isJumping: Boolean = false,
    val isRolling: Boolean = false,
    val isRollInvuln: Boolean = false,
    val canRoll: Boolean = true,
    val combatAlertBlend: Float = 0f,
    val isSwappingWeapon: Boolean = false,
    val currentFps: Int = 60,
    val frameTimeMs: Float = 16.6f,
    val cameraMode: CameraMode = CameraMode.THIRD_PERSON,
    val cameraYawDeg: Float = 0f,
    val activeWeapon: WeaponType = WeaponType.ASSAULT_RIFLE,
    val rifleMag: Int = WeaponType.ASSAULT_RIFLE.magSize,
    val rifleReserve: Int = WeaponType.ASSAULT_RIFLE.startReserve,
    val shotgunMag: Int = WeaponType.SHOTGUN.magSize,
    val shotgunReserve: Int = WeaponType.SHOTGUN.startReserve,
    val pistolMag: Int = WeaponType.PISTOL.magSize,
    val pistolReserve: Int = WeaponType.PISTOL.startReserve,
    val isReloading: Boolean = false,
    val reloadProgress: Float = 0f,
    val isAds: Boolean = false,
    val isTargetLocked: Boolean = false,
    val isHeadshotLocked: Boolean = false,
    val hitMarkerAlpha: Float = 0f,
    val hitMarkerHeadshot: Boolean = false,
    val damageVignetteAlpha: Float = 0f,
    val ammoParts: Int = 36,
    val scrap: Int = 36,
    val concrete: Int = 36,
    val zombiesAlive: Int = 0,
    val zombiesKilled: Int = 0,
    val headshots: Int = 0,
    val structuresCount: Int = 0,
    val inSafeZone: Boolean = false,
    val buildModeActive: Boolean = false,
    val selectedStructure: StructureType = StructureType.BARRICADE_WALL,
    val canPlacePreview: Boolean = false,
    val armorLevel: Int = 0,
    val weaponModLevel: Int = 0,
    val reloadLevel: Int = 0,
    val turretLevel: Int = 0,
    val playerX: Float = 0f,
    val playerZ: Float = 0f,
    val waypointX: Float? = null,
    val waypointZ: Float? = null,
    val worldHalfSize: Float = 54f,
    val mapDots: List<MapEntityDot> = emptyList(),
    val alertBanner: String? = null,
    val isAlertDanger: Boolean = false,
    val isGameOver: Boolean = false,
    val survivedSeconds: Int = 0
) {
    fun currentMag(): Int = when (activeWeapon) {
        WeaponType.ASSAULT_RIFLE -> rifleMag
        WeaponType.SHOTGUN -> shotgunMag
        WeaponType.PISTOL -> pistolMag
    }

    fun currentReserve(): Int = when (activeWeapon) {
        WeaponType.ASSAULT_RIFLE -> rifleReserve
        WeaponType.SHOTGUN -> shotgunReserve
        WeaponType.PISTOL -> pistolReserve
    }

    fun tacticalPostureLabelPt(): String = when {
        isRollInvuln -> "ESQUIVA TÁTICA (INVULNERÁVEL)"
        isRolling -> "ROLANDO (ESQUIVA)"
        isJumping -> "SALTO TÁTICO (NO AR)"
        isAds || isTargetLocked -> "COMBATE (MIRA ATIVA)"
        isCrouching -> "FURTIVA (AGACHADO)"
        combatAlertBlend > 0.55f -> "ALERTA (HORDA PRÓXIMA)"
        else -> "RELAXADA (EXPLORAÇÃO)"
    }
}
