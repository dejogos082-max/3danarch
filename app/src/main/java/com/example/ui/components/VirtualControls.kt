package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Construction
import androidx.compose.material.icons.filled.FlashlightOn
import androidx.compose.material.icons.filled.GpsFixed
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.KeyboardDoubleArrowDown
import androidx.compose.material.icons.filled.KeyboardDoubleArrowUp
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.Whatshot
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.engine.CameraMode
import com.example.game.GameHudState
import com.example.game.StructureType
import com.example.game.WeaponType
import com.example.ui.theme.AmberFloodlight
import com.example.ui.theme.AsphaltSurface
import com.example.ui.theme.BioCyan
import com.example.ui.theme.BioEmerald
import com.example.ui.theme.ConcreteSlate
import com.example.ui.theme.FogWhite
import com.example.ui.theme.NecroticCrimson
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.ScrapCopper
import com.example.ui.theme.SteelBorder
import com.example.ui.theme.SteelCard
import kotlin.math.hypot

@Composable
fun VirtualJoystick(
    onMove: (Float, Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val outerSize = 126.dp
    val maxDragPx = with(LocalDensity.current) { 42.dp.toPx() }
    var knobOffset by remember { mutableStateOf(Offset.Zero) }
    var active by remember { mutableStateOf(false) }

    val knobFrac = hypot(knobOffset.x, knobOffset.y) / maxDragPx
    val sprintEngaged = active && knobFrac > 0.85f

    Box(
        modifier = modifier
            .size(outerSize)
            .testTag("virtual_joystick")
            .semantics { contentDescription = "Joystick virtual de movimento" }
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = { active = true },
                    onDragEnd = {
                        active = false
                        knobOffset = Offset.Zero
                        onMove(0f, 0f)
                    },
                    onDragCancel = {
                        active = false
                        knobOffset = Offset.Zero
                        onMove(0f, 0f)
                    },
                    onDrag = { change, dragAmount ->
                        change.consume()
                        val next = knobOffset + dragAmount
                        val dist = hypot(next.x, next.y)
                        val clamped = if (dist > maxDragPx && dist > 0f) {
                            Offset(next.x / dist * maxDragPx, next.y / dist * maxDragPx)
                        } else next
                        knobOffset = clamped
                        onMove(clamped.x / maxDragPx, clamped.y / maxDragPx)
                    }
                )
            },
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.size(outerSize)) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val outerR = size.minDimension * 0.46f

            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(ObsidianBg.copy(alpha = 0.45f), AsphaltSurface.copy(alpha = 0.72f)),
                    center = center,
                    radius = outerR
                ),
                radius = outerR,
                center = center
            )

            drawCircle(
                color = when {
                    sprintEngaged -> AmberFloodlight.copy(alpha = 0.88f)
                    active -> BioEmerald.copy(alpha = 0.85f)
                    else -> SteelBorder.copy(alpha = 0.8f)
                },
                radius = outerR,
                center = center,
                style = Stroke(width = if (active) 2.5.dp.toPx() else 1.5.dp.toPx())
            )

            val tickColor = ConcreteSlate.copy(alpha = 0.28f)
            drawLine(tickColor, Offset(center.x - outerR * 0.62f, center.y), Offset(center.x + outerR * 0.62f, center.y), 1.dp.toPx())
            drawLine(tickColor, Offset(center.x, center.y - outerR * 0.62f), Offset(center.x, center.y + outerR * 0.62f), 1.dp.toPx())

            val knobCenter = center + knobOffset
            if (active && hypot(knobOffset.x, knobOffset.y) > 4f) {
                drawLine(
                    color = if (sprintEngaged) AmberFloodlight.copy(alpha = 0.7f) else BioEmerald.copy(alpha = 0.6f),
                    start = center,
                    end = knobCenter,
                    strokeWidth = 3.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }

            val knobR = 22.dp.toPx()
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(if (sprintEngaged) AmberFloodlight else if (active) BioEmerald else ConcreteSlate, SteelCard),
                    center = knobCenter,
                    radius = knobR
                ),
                radius = knobR,
                center = knobCenter
            )
            drawCircle(
                color = if (active) FogWhite else SteelBorder,
                radius = knobR,
                center = knobCenter,
                style = Stroke(width = 1.8.dp.toPx())
            )
        }
    }
}

/**
 * Dynamic Center Ballistic Reticle:
 * - Contracts cleanly in ADS
 * - Turns crimson with auto-fire lock indicator on zombie RayCast3D alignment
 * - Displays crisp hitmarker X (Gold for Headshots, White/Red for body hits) & Reload progress arc
 */
@Composable
fun BallisticCrosshair(
    hud: GameHudState,
    modifier: Modifier = Modifier
) {
    Box(modifier = modifier.size(64.dp), contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.size(64.dp)) {
            val cx = size.width / 2f
            val cy = size.height / 2f
            val baseGapDp = if (hud.isAds) 5f else if (hud.activeWeapon == WeaponType.SHOTGUN) 15f else 10f
            val crouchTighten = if (hud.isCrouching) 0.76f else 1f
            val gap = (baseGapDp * crouchTighten).dp.toPx()
            val len = (if (hud.isAds) 7.dp else 9.dp).toPx()
            val retColor = when {
                hud.isHeadshotLocked -> AmberFloodlight
                hud.isTargetLocked -> NecroticCrimson
                hud.isAds -> BioEmerald
                else -> FogWhite.copy(alpha = 0.88f)
            }
            val stroke = 2.dp.toPx()

            // Center precision dot
            drawCircle(retColor, radius = 2.dp.toPx(), center = Offset(cx, cy))

            // 4 ballistic reticle ticks
            drawLine(retColor, Offset(cx - gap - len, cy), Offset(cx - gap, cy), stroke, StrokeCap.Round)
            drawLine(retColor, Offset(cx + gap, cy), Offset(cx + gap + len, cy), stroke, StrokeCap.Round)
            drawLine(retColor, Offset(cx, cy - gap - len), Offset(cx, cy - gap), stroke, StrokeCap.Round)
            drawLine(retColor, Offset(cx, cy + gap), Offset(cx, cy + gap + len), stroke, StrokeCap.Round)

            // Auto-fire target lock outer brackets
            if (hud.isTargetLocked) {
                drawCircle(
                    color = retColor.copy(alpha = 0.5f),
                    radius = gap + len + 4.dp.toPx(),
                    center = Offset(cx, cy),
                    style = Stroke(width = 1.5.dp.toPx())
                )
            }

            // Hitmarker X flash
            if (hud.hitMarkerAlpha > 0.04f) {
                val hmCol = (if (hud.hitMarkerHeadshot) AmberFloodlight else FogWhite).copy(alpha = hud.hitMarkerAlpha)
                val inner = 4.dp.toPx()
                val outer = 12.dp.toPx()
                val hmW = 2.4.dp.toPx()
                drawLine(hmCol, Offset(cx - outer, cy - outer), Offset(cx - inner, cy - inner), hmW, StrokeCap.Round)
                drawLine(hmCol, Offset(cx + inner, cy + inner), Offset(cx + outer, cy + outer), hmW, StrokeCap.Round)
                drawLine(hmCol, Offset(cx + outer, cy - outer), Offset(cx + inner, cy - inner), hmW, StrokeCap.Round)
                drawLine(hmCol, Offset(cx - inner, cy + inner), Offset(cx - outer, cy + outer), hmW, StrokeCap.Round)
            }

            // Reloading radial arc
            if (hud.isReloading) {
                drawArc(
                    color = AmberFloodlight,
                    startAngle = -90f,
                    sweepAngle = 360f * hud.reloadProgress,
                    useCenter = false,
                    style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round)
                )
            }
        }
    }
}

/**
 * Bottom-center landscape 3-weapon quick swap dock (M4 Rifle, 12G Shotgun, 9mm Pistol).
 */
@Composable
fun WeaponQuickSwapDock(
    hud: GameHudState,
    onSelectWeapon: (WeaponType) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.Bottom
    ) {
        WeaponType.entries.forEach { weapon ->
            val selected = hud.activeWeapon == weapon
            val mag = when (weapon) {
                WeaponType.ASSAULT_RIFLE -> hud.rifleMag
                WeaponType.SHOTGUN -> hud.shotgunMag
                WeaponType.PISTOL -> hud.pistolMag
            }
            val res = when (weapon) {
                WeaponType.ASSAULT_RIFLE -> hud.rifleReserve
                WeaponType.SHOTGUN -> hud.shotgunReserve
                WeaponType.PISTOL -> hud.pistolReserve
            }
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = if (selected) AmberFloodlight.copy(alpha = 0.24f) else ObsidianBg.copy(alpha = 0.78f),
                border = BorderStroke(
                    width = if (selected) 1.6.dp else 1.dp,
                    color = if (selected) AmberFloodlight else SteelBorder
                ),
                modifier = Modifier
                    .height(48.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable { onSelectWeapon(weapon) }
                    .testTag("weapon_slot_${weapon.name.lowercase()}")
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(
                        text = weapon.shortPt,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = if (selected) AmberFloodlight else FogWhite,
                        maxLines = 1
                    )
                    Text(
                        text = "$mag/$res",
                        style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.sp),
                        color = if (mag == 0) NecroticCrimson else if (selected) FogWhite else ConcreteSlate
                    )
                }
            }
        }
    }
}

/**
 * Landscape Right-Side Shooter Control Cluster:
 * - 1st / 3rd Person Camera Toggle
 * - ADS Aim button, Reload button, Manual Hold-to-Fire button
 * - Compact Build Shelter & Crafting Bench buttons
 */
@Composable
fun ShooterActionCluster(
    hud: GameHudState,
    hapticsEnabled: Boolean,
    onToggleCamera: () -> Unit,
    onToggleAds: () -> Unit,
    onToggleCrouch: () -> Unit,
    onJump: () -> Unit,
    onRoll: () -> Unit,
    onReload: () -> Unit,
    onManualFireChange: (Boolean) -> Unit,
    onToggleBuild: () -> Unit,
    onOpenCraft: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.End,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        // Row 1 — Utility strip: 1st/3rd Person toggle + Craft + Build
        Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = if (hud.cameraMode == CameraMode.FIRST_PERSON) BioCyan.copy(alpha = 0.28f) else ObsidianBg.copy(alpha = 0.80f),
                border = BorderStroke(1.5.dp, BioCyan),
                modifier = Modifier
                    .height(48.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .clickable {
                        if (hapticsEnabled) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onToggleCamera()
                    }
                    .testTag("camera_mode_button")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Filled.Videocam, contentDescription = "Alternar 1ª ou 3ª pessoa", tint = BioCyan, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        text = if (hud.cameraMode == CameraMode.FIRST_PERSON) "1ª PESSOA" else "3ª PESSOA",
                        style = MaterialTheme.typography.labelSmall,
                        color = FogWhite
                    )
                }
            }

            TacticalRoundButton(
                label = "CRAFT",
                icon = Icons.Filled.Build,
                accent = BioCyan,
                isActive = false,
                sizeDp = 48,
                testTag = "craft_button",
                onClick = onOpenCraft
            )
            TacticalRoundButton(
                label = "ABRIGO",
                icon = Icons.Filled.Construction,
                accent = AmberFloodlight,
                isActive = hud.buildModeActive,
                sizeDp = 48,
                testTag = "build_mode_button",
                onClick = onToggleBuild
            )
        }

        // Row 2 — Mobility & Dodge strip: Tactical Roll (camera-forward i-frames) + Crisp Jump + Crouch
        Row(
            horizontalArrangement = Arrangement.spacedBy(7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val rollAccent = when {
                hud.isRollInvuln || hud.isRolling -> BioCyan
                hud.canRoll -> BioCyan
                else -> ConcreteSlate
            }
            TacticalRoundButton(
                label = if (hud.isRolling) "ESQUIV." else "ROLAR",
                icon = Icons.Filled.Sync,
                accent = rollAccent,
                isActive = hud.isRolling || hud.isRollInvuln,
                sizeDp = 50,
                testTag = "roll_button",
                onClick = {
                    if (hapticsEnabled) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    onRoll()
                }
            )
            TacticalRoundButton(
                label = "PULAR",
                icon = Icons.Filled.KeyboardDoubleArrowUp,
                accent = AmberFloodlight,
                isActive = hud.isJumping,
                sizeDp = 50,
                testTag = "jump_button",
                onClick = {
                    if (hapticsEnabled) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onJump()
                }
            )
            TacticalRoundButton(
                label = if (hud.isCrouching) "EM PÉ" else "AGACH.",
                icon = Icons.Filled.KeyboardDoubleArrowDown,
                accent = BioEmerald,
                isActive = hud.isCrouching,
                sizeDp = 50,
                testTag = "crouch_button",
                onClick = {
                    if (hapticsEnabled) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onToggleCrouch()
                }
            )
        }

        // Row 3 — Core Combat strip: Reload + ADS Aim + Hold-to-Fire Trigger
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.Bottom
        ) {
            TacticalRoundButton(
                label = if (hud.isReloading) "..." else "RECAR.",
                icon = Icons.Filled.Refresh,
                accent = AmberFloodlight,
                isActive = hud.isReloading,
                sizeDp = 52,
                testTag = "reload_button",
                onClick = {
                    if (hapticsEnabled) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onReload()
                }
            )
            TacticalRoundButton(
                label = "MIRAR",
                icon = Icons.Filled.CenterFocusStrong,
                accent = BioEmerald,
                isActive = hud.isAds,
                sizeDp = 58,
                testTag = "ads_button",
                onClick = {
                    if (hapticsEnabled) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onToggleAds()
                }
            )

            // Hold-to-fire manual trigger button (supplements automatic zombie-lock firing)
            var pressing by remember { mutableStateOf(false) }
            Box(
                modifier = Modifier
                    .size(72.dp)
                    .clip(CircleShape)
                    .background(
                        if (pressing || hud.isTargetLocked) NecroticCrimson.copy(alpha = 0.36f)
                        else ObsidianBg.copy(alpha = 0.80f)
                    )
                    .border(2.2.dp, if (pressing || hud.isTargetLocked) NecroticCrimson else AmberFloodlight, CircleShape)
                    .testTag("fire_button")
                    .semantics { contentDescription = "Atirar" }
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onPress = {
                                pressing = true
                                onManualFireChange(true)
                                tryAwaitRelease()
                                pressing = false
                                onManualFireChange(false)
                            }
                        )
                    },
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        imageVector = Icons.Filled.Whatshot,
                        contentDescription = null,
                        tint = if (pressing || hud.isTargetLocked) NecroticCrimson else AmberFloodlight,
                        modifier = Modifier.size(26.dp)
                    )
                    Text(
                        text = "ATIRAR",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                        color = FogWhite
                    )
                }
            }
        }
    }
}

@Composable
private fun TacticalRoundButton(
    label: String,
    icon: ImageVector,
    accent: Color,
    isActive: Boolean,
    sizeDp: Int,
    testTag: String,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(sizeDp.dp)
            .clip(CircleShape)
            .background(if (isActive) accent.copy(alpha = 0.26f) else ObsidianBg.copy(alpha = 0.78f))
            .border(1.8.dp, if (isActive) accent else accent.copy(alpha = 0.68f), CircleShape)
            .clickable(onClick = onClick)
            .testTag(testTag),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = accent,
                modifier = Modifier.size((sizeDp * 0.38f).dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.sp),
                color = FogWhite,
                maxLines = 1
            )
        }
    }
}

@Composable
fun BuildSelectorBar(
    hud: GameHudState,
    onSelect: (StructureType) -> Unit,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(
        visible = hud.buildModeActive,
        enter = slideInVertically { it / 2 } + fadeIn(),
        exit = slideOutVertically { it / 2 } + fadeOut(),
        modifier = modifier
    ) {
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = AsphaltSurface.copy(alpha = 0.94f),
            border = BorderStroke(1.dp, AmberFloodlight.copy(alpha = 0.75f))
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                StructureType.entries.forEach { st ->
                    val selected = hud.selectedStructure == st
                    val affordable = hud.ammoParts >= st.ammoPartsCost && hud.scrap >= st.scrapCost && hud.concrete >= st.concreteCost
                    val icon = when (st) {
                        StructureType.BARRICADE_WALL -> Icons.Filled.Shield
                        StructureType.SHELTER_BUNKER -> Icons.Filled.Home
                        StructureType.PLASMA_TURRET -> Icons.Filled.GpsFixed
                        StructureType.SOLAR_FLOODLIGHT -> Icons.Filled.FlashlightOn
                    }
                    Column(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (selected) AmberFloodlight.copy(alpha = 0.22f) else SteelCard.copy(alpha = 0.75f))
                            .border(1.dp, if (selected) AmberFloodlight else SteelBorder, RoundedCornerShape(8.dp))
                            .clickable { onSelect(st) }
                            .padding(horizontal = 7.dp, vertical = 4.dp)
                            .testTag("build_select_${st.name.lowercase()}"),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(icon, contentDescription = st.shortPt, tint = if (selected) AmberFloodlight else if (affordable) FogWhite else ConcreteSlate, modifier = Modifier.size(16.dp))
                        Text(st.shortPt, style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp), color = if (selected) AmberFloodlight else FogWhite, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${st.ammoPartsCost}/${st.scrapCost}/${st.concreteCost}", style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.sp), color = if (affordable) BioEmerald else NecroticCrimson)
                    }
                }

                Surface(
                    shape = RoundedCornerShape(9.dp),
                    color = if (hud.canPlacePreview) BioEmerald else SteelCard,
                    modifier = Modifier
                        .height(48.dp)
                        .clip(RoundedCornerShape(9.dp))
                        .clickable(enabled = hud.canPlacePreview, onClick = onConfirm)
                        .testTag("build_confirm_button")
                ) {
                    Row(modifier = Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Check, contentDescription = "Posicionar", tint = if (hud.canPlacePreview) ObsidianBg else ConcreteSlate, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(if (hud.canPlacePreview) "OK" else "BLOQ", style = MaterialTheme.typography.labelLarge, color = if (hud.canPlacePreview) ObsidianBg else ConcreteSlate)
                    }
                }

                Surface(
                    shape = RoundedCornerShape(9.dp),
                    color = SteelCard,
                    border = BorderStroke(1.dp, SteelBorder),
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(9.dp))
                        .clickable(onClick = onCancel)
                        .testTag("build_cancel_button")
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(Icons.Filled.Close, contentDescription = "Cancelar construção", tint = ScrapCopper, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    }
}
