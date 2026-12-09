package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.LocationOff
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.engine.ValleyTerrainMath
import com.example.game.GameHudState
import com.example.game.MapDotKind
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
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Enhanced Corner Interactive Tactical Radar Minimap:
 * - Always live with Operator position AND real-time Camera FOV viewing cone
 * - 1-tap expands into full Widescreen Interactive Tactical World Map
 */
@Composable
fun InteractiveRadarMinimap(
    hud: GameHudState,
    onExpand: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = ObsidianBg.copy(alpha = 0.84f),
        border = BorderStroke(1.5.dp, BioEmerald.copy(alpha = 0.58f)),
        modifier = modifier
            .size(106.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onExpand)
            .testTag("interactive_minimap")
            .semantics { contentDescription = "Abrir mapa tático interativo" }
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            Canvas(modifier = Modifier.fillMaxSize().padding(6.dp)) {
                val half = hud.worldHalfSize
                fun toCanvas(wx: Float, wz: Float): Offset {
                    val nx = ((wx + half) / (half * 2f)).coerceIn(0f, 1f)
                    val nz = ((wz + half) / (half * 2f)).coerceIn(0f, 1f)
                    return Offset(nx * size.width, nz * size.height)
                }

                // Subtle TLOU valley terrain backdrop & winding dirt trails
                drawRect(Color(0xFF102017).copy(alpha = 0.72f), Offset.Zero, size)
                val trailCol = Color(0xFF5A4E3C).copy(alpha = 0.55f)
                val mainTrailPath = Path()
                val crossTrailPath = Path()
                for (step in 0..24) {
                    val t = -half + (step / 24f) * (half * 2f)
                    val pMain = toCanvas(ValleyTerrainMath.mainTrailX(t), t)
                    val pCross = toCanvas(t, ValleyTerrainMath.crossTrailZ(t))
                    if (step == 0) {
                        mainTrailPath.moveTo(pMain.x, pMain.y)
                        crossTrailPath.moveTo(pCross.x, pCross.y)
                    } else {
                        mainTrailPath.lineTo(pMain.x, pMain.y)
                        crossTrailPath.lineTo(pCross.x, pCross.y)
                    }
                }
                drawPath(mainTrailPath, trailCol, style = Stroke(width = 3.2f))
                drawPath(crossTrailPath, trailCol, style = Stroke(width = 2.6f))

                // Sector grid
                val gridCol = SteelBorder.copy(alpha = 0.35f)
                for (i in 1..3) {
                    val f = i / 4f
                    drawLine(gridCol, Offset(size.width * f, 0f), Offset(size.width * f, size.height), 1f)
                    drawLine(gridCol, Offset(0f, size.height * f), Offset(size.width, size.height * f), 1f)
                }

                // Real-time Camera FOV Viewing Cone (reacts to Combat / Alert / Stealth / Relaxed posture!) + Crouch Stealth Ring
                val pp = toCanvas(hud.playerX, hud.playerZ)
                val fovConeColor = when {
                    hud.isAds || hud.isTargetLocked -> NecroticCrimson.copy(alpha = 0.34f)
                    hud.isCrouching -> BioCyan.copy(alpha = 0.32f)
                    hud.combatAlertBlend > 0.55f -> AmberFloodlight.copy(alpha = 0.30f)
                    else -> BioEmerald.copy(alpha = 0.26f)
                }
                drawCameraFovCone(pp, hud.cameraYawDeg, coneLen = 22.dp.toPx(), color = fovConeColor)
                if (hud.isCrouching) {
                    drawCircle(BioCyan.copy(alpha = 0.65f), 8.5f, pp, style = Stroke(width = 1.4f))
                }

                hud.mapDots.forEach { dot ->
                    val p = toCanvas(dot.x, dot.z)
                    when (dot.kind) {
                        MapDotKind.RUIN -> drawRect(ConcreteSlate.copy(alpha = 0.42f), Offset(p.x - 2.5f, p.y - 2.5f), Size(5f, 5f))
                        MapDotKind.TREE -> drawCircle(Color(0xFF2D6A42).copy(alpha = 0.55f), 2.1f, p)
                        MapDotKind.BOULDER -> drawCircle(Color(0xFF7B857B).copy(alpha = 0.48f), 1.8f, p)
                        MapDotKind.RESOURCE_AMMO -> drawCircle(BioEmerald.copy(alpha = 0.7f), 1.8f, p)
                        MapDotKind.RESOURCE_SCRAP -> drawCircle(ScrapCopper.copy(alpha = 0.7f), 1.8f, p)
                        MapDotKind.RESOURCE_CONCRETE -> drawCircle(FogWhite.copy(alpha = 0.55f), 1.6f, p)
                        MapDotKind.WALL -> drawRect(AmberFloodlight.copy(alpha = 0.75f), Offset(p.x - 2f, p.y - 2f), Size(4f, 4f))
                        MapDotKind.SHELTER -> drawCircle(AmberFloodlight, 3.8f, p)
                        MapDotKind.TURRET -> drawCircle(BioCyan, 3.0f, p)
                        MapDotKind.FLOODLIGHT -> drawCircle(Color(0xFFFFE082), 2.5f, p)
                        MapDotKind.ZOMBIE -> drawCircle(NecroticCrimson.copy(alpha = 0.88f), 2.2f, p)
                        MapDotKind.BRUTE -> drawCircle(NecroticCrimson, 3.6f, p)
                        MapDotKind.BLOOD_ZONE -> drawCircle(Color(0xFF7A0D14).copy(alpha = 0.45f), 2.8f, p)
                        MapDotKind.PLAYER -> {
                            drawCircle(BioEmerald, 4.0f, p)
                            drawCircle(FogWhite, 1.8f, p)
                        }
                    }
                }

                val wx = hud.waypointX
                val wz = hud.waypointZ
                if (wx != null && wz != null) {
                    val wp = toCanvas(wx, wz)
                    drawLine(BioCyan.copy(alpha = 0.6f), pp, wp, 1.5f)
                    drawCircle(BioCyan, 5.0f, wp, style = Stroke(width = 2f))
                    drawCircle(FogWhite, 1.8f, wp)
                }
            }

            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(4.dp)
                    .size(20.dp)
                    .clip(RoundedCornerShape(5.dp))
                    .background(AsphaltSurface.copy(alpha = 0.92f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Filled.OpenInFull, contentDescription = "Expandir mapa", tint = BioEmerald, modifier = Modifier.size(12.dp))
            }
        }
    }
}

/**
 * Full-Screen Widescreen Landscape Interactive Tactical World Map:
 * - Left pane (68%): Zoomable (1x..3x), pannable interactive open-world radar with live Camera FOV Cone & 1-tap 3D Waypoint
 * - Right pane (32%): Header, live telemetry, interactive layer filter chips, waypoint distance, and legend
 */
@Composable
fun FullInteractiveWorldMapOverlay(
    hud: GameHudState,
    onSetWaypoint: (Float?, Float?) -> Unit,
    onDismiss: () -> Unit
) {
    var zoom by remember { mutableFloatStateOf(1.20f) }
    var panOffset by remember { mutableStateOf(Offset.Zero) }
    var showResources by remember { mutableStateOf(true) }
    var showBase by remember { mutableStateOf(true) }
    var showThreats by remember { mutableStateOf(true) }
    var showRuins by remember { mutableStateOf(true) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBg.copy(alpha = 0.90f))
            .safeDrawingPadding()
            .padding(12.dp)
            .testTag("full_interactive_map_overlay")
    ) {
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = AsphaltSurface,
            border = BorderStroke(1.5.dp, BioEmerald.copy(alpha = 0.55f)),
            modifier = Modifier.fillMaxSize()
        ) {
            Row(modifier = Modifier.fillMaxSize().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                // LEFT: Large Zoomable & Pannable Interactive Tactical Map Canvas
                Box(
                    modifier = Modifier
                        .weight(0.68f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(14.dp))
                        .background(ObsidianBg)
                        .border(1.dp, SteelBorder, RoundedCornerShape(14.dp))
                ) {
                    Canvas(
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("interactive_map_canvas")
                            .pointerInput(hud.worldHalfSize) {
                                detectTransformGestures { _, pan, gestureZoom, _ ->
                                    zoom = (zoom * gestureZoom).coerceIn(1.0f, 3.0f)
                                    val maxPan = size.height * 0.48f * (zoom - 0.8f)
                                    panOffset = Offset(
                                        (panOffset.x + pan.x).coerceIn(-maxPan, maxPan),
                                        (panOffset.y + pan.y).coerceIn(-maxPan, maxPan)
                                    )
                                }
                            }
                            .pointerInput(zoom, panOffset, hud.worldHalfSize) {
                                detectTapGestures { tap ->
                                    val mapSpan = minOf(size.width, size.height) * 0.90f * zoom
                                    val originX = size.width / 2f + panOffset.x
                                    val originY = size.height / 2f + panOffset.y
                                    val nx = (tap.x - originX) / (mapSpan * 0.5f)
                                    val nz = (tap.y - originY) / (mapSpan * 0.5f)
                                    val wx = (nx * hud.worldHalfSize).coerceIn(-hud.worldHalfSize + 2f, hud.worldHalfSize - 2f)
                                    val wz = (nz * hud.worldHalfSize).coerceIn(-hud.worldHalfSize + 2f, hud.worldHalfSize - 2f)
                                    onSetWaypoint(wx, wz)
                                }
                            }
                    ) {
                        val mapSpan = minOf(size.width, size.height) * 0.90f * zoom
                        val halfSpan = mapSpan * 0.5f
                        val cx = size.width / 2f + panOffset.x
                        val cy = size.height / 2f + panOffset.y
                        val worldHalf = hud.worldHalfSize

                        fun worldToScreen(wx: Float, wz: Float): Offset {
                            return Offset(cx + (wx / worldHalf) * halfSpan, cy + (wz / worldHalf) * halfSpan)
                        }

                        // Enhanced TLOU Valley topographic terrain surface + elevation contour rings + winding dirt trails
                        drawRect(Color(0xFF102218).copy(alpha = 0.86f), Offset(cx - halfSpan, cy - halfSpan), Size(mapSpan, mapSpan))
                        val contourCol = BioEmerald.copy(alpha = 0.10f)
                        for (ring in 1..4) {
                            val r = halfSpan * (0.28f + ring * 0.17f)
                            drawCircle(contourCol, r, Offset(cx, cy), style = Stroke(width = 1.dp.toPx()))
                        }
                        val fullTrailCol = Color(0xFF6B5B44).copy(alpha = 0.52f)
                        val fullMainPath = Path()
                        val fullCrossPath = Path()
                        for (step in 0..36) {
                            val t = -worldHalf + (step / 36f) * (worldHalf * 2f)
                            val pM = worldToScreen(ValleyTerrainMath.mainTrailX(t), t)
                            val pC = worldToScreen(t, ValleyTerrainMath.crossTrailZ(t))
                            if (step == 0) {
                                fullMainPath.moveTo(pM.x, pM.y)
                                fullCrossPath.moveTo(pC.x, pC.y)
                            } else {
                                fullMainPath.lineTo(pM.x, pM.y)
                                fullCrossPath.lineTo(pC.x, pC.y)
                            }
                        }
                        drawPath(fullMainPath, fullTrailCol, style = Stroke(width = 7.dp.toPx() * zoom.coerceAtMost(1.8f)))
                        drawPath(fullCrossPath, fullTrailCol, style = Stroke(width = 5.5.dp.toPx() * zoom.coerceAtMost(1.8f)))

                        drawRect(BioEmerald.copy(alpha = 0.50f), Offset(cx - halfSpan, cy - halfSpan), Size(mapSpan, mapSpan), style = Stroke(2.dp.toPx()))

                        val gridCol = SteelBorder.copy(alpha = 0.34f)
                        for (i in -3..3) {
                            val frac = i / 4f
                            val gx = cx + frac * halfSpan
                            val gy = cy + frac * halfSpan
                            drawLine(gridCol, Offset(gx, cy - halfSpan), Offset(gx, cy + halfSpan), 1f)
                            drawLine(gridCol, Offset(cx - halfSpan, gy), Offset(cx + halfSpan, gy), 1f)
                        }

                        // Real-time Camera FOV Cone (posture-reactive!) + Tactical Crouch Stealth Acoustic Ring
                        val playerScreen = worldToScreen(hud.playerX, hud.playerZ)
                        val fovConeColor = when {
                            hud.isAds || hud.isTargetLocked -> NecroticCrimson.copy(alpha = 0.30f)
                            hud.isCrouching -> BioCyan.copy(alpha = 0.28f)
                            hud.combatAlertBlend > 0.55f -> AmberFloodlight.copy(alpha = 0.26f)
                            else -> BioEmerald.copy(alpha = 0.24f)
                        }
                        drawCameraFovCone(playerScreen, hud.cameraYawDeg, coneLen = 44.dp.toPx() * zoom.coerceAtMost(1.8f), color = fovConeColor)
                        if (hud.isCrouching) {
                            val stealthR = (4.5f / worldHalf) * halfSpan
                            drawCircle(BioCyan.copy(alpha = 0.14f), stealthR, playerScreen)
                            drawCircle(BioCyan.copy(alpha = 0.72f), stealthR, playerScreen, style = Stroke(1.4.dp.toPx()))
                        }

                        hud.mapDots.forEach { dot ->
                            val pt = worldToScreen(dot.x, dot.z)
                            when (dot.kind) {
                                MapDotKind.RUIN -> if (showRuins) {
                                    val s = (dot.radius / worldHalf) * halfSpan * 1.6f
                                    drawRect(ConcreteSlate.copy(alpha = 0.38f), Offset(pt.x - s, pt.y - s), Size(s * 2f, s * 2f))
                                    drawRect(ConcreteSlate.copy(alpha = 0.72f), Offset(pt.x - s, pt.y - s), Size(s * 2f, s * 2f), style = Stroke(1.dp.toPx()))
                                }
                                MapDotKind.TREE -> if (showRuins) {
                                    val r = ((dot.radius / worldHalf) * halfSpan * 1.45f).coerceAtLeast(3.dp.toPx())
                                    drawCircle(Color(0xFF28693E).copy(alpha = 0.45f), r, pt)
                                    drawCircle(Color(0xFF4AA868).copy(alpha = 0.55f), r * 0.45f, pt)
                                }
                                MapDotKind.BOULDER -> if (showRuins) {
                                    val r = ((dot.radius / worldHalf) * halfSpan * 1.15f).coerceAtLeast(2.5.dp.toPx())
                                    drawCircle(Color(0xFF7D897E).copy(alpha = 0.55f), r, pt)
                                }
                                MapDotKind.RESOURCE_AMMO -> if (showResources) drawCircle(BioEmerald.copy(alpha = 0.88f), 4f * zoom.coerceAtMost(1.5f), pt)
                                MapDotKind.RESOURCE_SCRAP -> if (showResources) drawCircle(ScrapCopper.copy(alpha = 0.88f), 4f * zoom.coerceAtMost(1.5f), pt)
                                MapDotKind.RESOURCE_CONCRETE -> if (showResources) drawCircle(FogWhite.copy(alpha = 0.75f), 3.6f * zoom.coerceAtMost(1.5f), pt)
                                MapDotKind.SHELTER -> if (showBase) {
                                    val safeR = (6.8f / worldHalf) * halfSpan
                                    drawCircle(AmberFloodlight.copy(alpha = 0.14f), safeR, pt)
                                    drawCircle(AmberFloodlight.copy(alpha = 0.55f), safeR, pt, style = Stroke(1.2.dp.toPx()))
                                    drawCircle(AmberFloodlight, 6.5.dp.toPx(), pt)
                                }
                                MapDotKind.TURRET -> if (showBase) drawCircle(BioCyan, 5.dp.toPx(), pt)
                                MapDotKind.WALL -> if (showBase) drawRect(AmberFloodlight.copy(alpha = 0.85f), Offset(pt.x - 4.dp.toPx(), pt.y - 4.dp.toPx()), Size(8.dp.toPx(), 8.dp.toPx()))
                                MapDotKind.FLOODLIGHT -> if (showBase) {
                                    drawCircle(Color(0xFFFFE082).copy(alpha = 0.22f), (9.5f / worldHalf) * halfSpan, pt)
                                    drawCircle(Color(0xFFFFE082), 4.5.dp.toPx(), pt)
                                }
                                MapDotKind.ZOMBIE -> if (showThreats) drawCircle(NecroticCrimson, 4.dp.toPx(), pt)
                                MapDotKind.BRUTE -> if (showThreats) {
                                    drawCircle(NecroticCrimson.copy(alpha = 0.3f), 9.dp.toPx(), pt)
                                    drawCircle(NecroticCrimson, 6.dp.toPx(), pt)
                                }
                                MapDotKind.BLOOD_ZONE -> if (showThreats) {
                                    drawCircle(Color(0xFF8A0E18).copy(alpha = 0.32f), (dot.radius / worldHalf) * halfSpan * 1.4f + 2.dp.toPx(), pt)
                                }
                                MapDotKind.PLAYER -> {
                                    drawCircle(BioEmerald, 6.5.dp.toPx(), pt)
                                    drawCircle(FogWhite, 2.8.dp.toPx(), pt)
                                }
                            }
                        }

                        val wx = hud.waypointX
                        val wz = hud.waypointZ
                        if (wx != null && wz != null) {
                            val wp = worldToScreen(wx, wz)
                            drawLine(BioCyan.copy(alpha = 0.72f), playerScreen, wp, 2.dp.toPx())
                            drawCircle(BioCyan.copy(alpha = 0.25f), 13.dp.toPx(), wp)
                            drawCircle(BioCyan, 8.5.dp.toPx(), wp, style = Stroke(2.dp.toPx()))
                            drawCircle(FogWhite, 3.dp.toPx(), wp)
                        }
                    }

                    // Zoom & Center Controls
                    Column(
                        modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        MapControlIconButton(Icons.Filled.Add, "Aumentar zoom", "map_zoom_in") { zoom = (zoom + 0.35f).coerceAtMost(3.0f) }
                        MapControlIconButton(Icons.Filled.Remove, "Diminuir zoom", "map_zoom_out") { zoom = (zoom - 0.35f).coerceAtLeast(1.0f) }
                        MapControlIconButton(Icons.Filled.MyLocation, "Centralizar", "map_center") { panOffset = Offset.Zero; zoom = 1.25f }
                        if (hud.waypointX != null) {
                            MapControlIconButton(Icons.Filled.LocationOff, "Limpar Waypoint", "map_clear_wp") { onSetWaypoint(null, null) }
                        }
                    }
                }

                // RIGHT: Widescreen Tactical Sidebar (Header, Filters, Telemetry, Legend)
                Column(
                    modifier = Modifier.weight(0.32f).fillMaxHeight(),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("MAPA TÁTICO", style = MaterialTheme.typography.titleLarge, color = FogWhite)
                            IconButton(
                                onClick = onDismiss,
                                modifier = Modifier.size(48.dp).testTag("close_map_button")
                            ) {
                                Icon(Icons.Filled.Close, contentDescription = "Fechar mapa", tint = FogWhite)
                            }
                        }

                        val wpInfo = if (hud.waypointX != null && hud.waypointZ != null) {
                            val d = hypot(hud.waypointX - hud.playerX, hud.waypointZ - hud.playerZ).roundToInt()
                            "Waypoint 3D ativo a ${d}m"
                        } else {
                            "Toque no mapa para marcar Waypoint 3D"
                        }
                        Text(wpInfo, style = MaterialTheme.typography.bodyMedium, color = BioCyan)

                        Spacer(modifier = Modifier.height(8.dp))

                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = SteelCard,
                            border = BorderStroke(1.dp, SteelBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Text("TELEMETRIA DO SETOR", style = MaterialTheme.typography.labelSmall, color = AmberFloodlight)
                                Spacer(modifier = Modifier.height(3.dp))
                                Text("POS X:${hud.playerX.roundToInt()}  Z:${hud.playerZ.roundToInt()}", style = MaterialTheme.typography.labelMedium, color = FogWhite)
                                Text("HORDA: ${hud.zombiesAlive} • BASE: ${hud.structuresCount}", style = MaterialTheme.typography.labelSmall, color = ConcreteSlate)
                                val postureColor = when {
                                    hud.isAds || hud.isTargetLocked -> NecroticCrimson
                                    hud.isCrouching -> BioCyan
                                    hud.combatAlertBlend > 0.55f -> AmberFloodlight
                                    else -> BioEmerald
                                }
                                Text(
                                    text = "POSTURA: ${hud.tacticalPostureLabelPt()}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = postureColor
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(10.dp))
                        Text("FILTROS DE CAMADA", style = MaterialTheme.typography.labelSmall, color = ConcreteSlate)
                        Spacer(modifier = Modifier.height(4.dp))

                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            MapFilterToggle("Base", showBase, AmberFloodlight, "filter_base") { showBase = !showBase }
                            MapFilterToggle("Hordas", showThreats, NecroticCrimson, "filter_threats") { showThreats = !showThreats }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            MapFilterToggle("Loot", showResources, BioEmerald, "filter_resources") { showResources = !showResources }
                            MapFilterToggle("Ruínas", showRuins, ConcreteSlate, "filter_ruins") { showRuins = !showRuins }
                        }
                    }

                    // Legend footer
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            LegendDot("Operador", BioEmerald)
                            LegendDot("Abrigo", AmberFloodlight)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            LegendDot("Torre/WP", BioCyan)
                            LegendDot("Zumbis", NecroticCrimson)
                        }
                    }
                }
            }
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawCameraFovCone(
    origin: Offset,
    yawDeg: Float,
    coneLen: Float,
    color: Color
) {
    // In our world, yaw=0 points toward +Z (down on map), yaw=+90 points toward +X (right on map)
    val leftRad = Math.toRadians((yawDeg - 28f).toDouble())
    val rightRad = Math.toRadians((yawDeg + 28f).toDouble())
    val p1 = Offset(origin.x + sin(leftRad).toFloat() * coneLen, origin.y + cos(leftRad).toFloat() * coneLen)
    val p2 = Offset(origin.x + sin(rightRad).toFloat() * coneLen, origin.y + cos(rightRad).toFloat() * coneLen)
    val path = Path().apply {
        moveTo(origin.x, origin.y)
        lineTo(p1.x, p1.y)
        lineTo(p2.x, p2.y)
        close()
    }
    drawPath(path = path, color = color)
}

@Composable
private fun MapFilterToggle(
    label: String,
    selected: Boolean,
    accent: Color,
    tag: String,
    onClick: () -> Unit
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label, style = MaterialTheme.typography.labelSmall) },
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = accent.copy(alpha = 0.22f),
            selectedLabelColor = accent,
            containerColor = SteelCard,
            labelColor = ConcreteSlate
        ),
        border = FilterChipDefaults.filterChipBorder(
            enabled = true,
            selected = selected,
            borderColor = SteelBorder,
            selectedBorderColor = accent
        ),
        modifier = Modifier.testTag(tag)
    )
}

@Composable
private fun MapControlIconButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    cd: String,
    tag: String,
    onClick: () -> Unit
) {
    Surface(
        shape = CircleShape,
        color = AsphaltSurface.copy(alpha = 0.92f),
        border = BorderStroke(1.dp, SteelBorder),
        modifier = Modifier
            .size(44.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick)
            .testTag(tag)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = cd, tint = FogWhite, modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
private fun LegendDot(label: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(color))
        Spacer(modifier = Modifier.width(4.dp))
        Text(label, style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp), color = ConcreteSlate)
    }
}
