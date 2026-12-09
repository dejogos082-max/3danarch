package com.example.ui.screens

import android.opengl.GLSurfaceView
import android.os.Build
import android.view.Surface
import android.view.SurfaceHolder
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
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
import androidx.compose.material.icons.filled.Brightness2
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material.icons.filled.WbTwilight
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import java.util.Locale
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.engine.BioRuinRenderer
import com.example.game.DayPhase
import com.example.game.GameHudState
import com.example.ui.components.BallisticCrosshair
import com.example.ui.components.BuildSelectorBar
import com.example.ui.components.CraftingBenchOverlay
import com.example.ui.components.FullInteractiveWorldMapOverlay
import com.example.ui.components.GameOverOverlay
import com.example.ui.components.InteractiveRadarMinimap
import com.example.ui.components.PauseOverlay
import com.example.ui.components.ShooterActionCluster
import com.example.ui.components.VirtualJoystick
import com.example.ui.components.WeaponQuickSwapDock
import com.example.ui.theme.AmberFloodlight
import com.example.ui.theme.BioCyan
import com.example.ui.theme.BioEmerald
import com.example.ui.theme.FogWhite
import com.example.ui.theme.NecroticCrimson
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.ScrapCopper
import com.example.ui.theme.SteelBorder
import com.example.ui.theme.SteelCard
import com.example.viewmodel.GameViewModel

@Composable
fun GameScreen(viewModel: GameViewModel) {
    val hud by viewModel.hudState.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val showMap by viewModel.showInteractiveMap.collectAsStateWithLifecycle()
    val showCraft by viewModel.showCraftingBench.collectAsStateWithLifecycle()
    val showPause by viewModel.showPauseMenu.collectAsStateWithLifecycle()

    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val glView = remember {
        GLSurfaceView(context).apply {
            setEGLContextClientVersion(3)
            preserveEGLContextOnPause = true
            setRenderer(BioRuinRenderer(context, viewModel.world))
            renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
            holder.addCallback(object : SurfaceHolder.Callback {
                override fun surfaceCreated(holder: SurfaceHolder) {
                    applySurfaceFrameRate(holder.surface, viewModel.settings.value.targetFps.hz.toFloat())
                }
                override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
                    applySurfaceFrameRate(holder.surface, viewModel.settings.value.targetFps.hz.toFloat())
                }
                override fun surfaceDestroyed(holder: SurfaceHolder) = Unit
            })
        }
    }

    LaunchedEffect(settings.targetFps) {
        val surface = glView.holder?.surface
        if (surface != null && surface.isValid) {
            applySurfaceFrameRate(surface, settings.targetFps.hz.toFloat())
        }
    }

    DisposableEffect(lifecycleOwner, glView) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> glView.onResume()
                Lifecycle.Event.ON_PAUSE -> glView.onPause()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            glView.onPause()
        }
    }

    BackHandler {
        when {
            showMap -> viewModel.openInteractiveMap(false)
            showCraft -> viewModel.openCraftingBench(false)
            hud.buildModeActive -> viewModel.cancelBuild()
            hud.isGameOver -> viewModel.returnToMenu(saveCurrent = false)
            else -> viewModel.setPaused(!showPause)
        }
    }

    Box(modifier = Modifier.fillMaxSize().background(ObsidianBg)) {
        // 1. Full-Bleed Landscape OpenGL ES 3.0 3D Viewport
        AndroidView(
            factory = { glView },
            modifier = Modifier.fillMaxSize()
        )

        // 2. Invisible Right-Half Camera Aim Touchpad (drag anywhere on open right half to rotate 360° camera!)
        Box(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .fillMaxWidth(0.62f)
                .fillMaxHeight()
                .testTag("camera_aim_touchpad")
                .pointerInput(Unit) {
                    detectDragGestures { change, dragAmount ->
                        change.consume()
                        viewModel.rotateCamera(dragAmount.x, dragAmount.y)
                    }
                }
        )

        // 3. Subtle Red Damage Vignette Flash
        if (hud.damageVignetteAlpha > 0.03f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.radialGradient(
                            colors = listOf(
                                Color.Transparent,
                                NecroticCrimson.copy(alpha = hud.damageVignetteAlpha * 0.42f)
                            )
                        )
                    )
            )
        }

        // 4. Center Ballistic Reticle + Auto-Fire Lock + Hitmarker
        if (!showMap && !showCraft && !showPause && !hud.isGameOver) {
            BallisticCrosshair(
                hud = hud,
                modifier = Modifier.align(Alignment.Center)
            )
        }

        // 5. Safe-Area Landscape Tactical HUD Overlay
        Box(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            // TOP-LEFT: Wave, Day/Night Phase, HP, Stamina & Survival Resources
            TopLeftShooterHud(
                hud = hud,
                showDayTimer = settings.showDayTimer,
                modifier = Modifier.align(Alignment.TopStart)
            )

            // TOP-CENTER: Dynamic Event & Cycle Banner
            AnimatedVisibility(
                visible = hud.alertBanner != null,
                enter = slideInVertically(animationSpec = spring()) { -it } + fadeIn(),
                exit = slideOutVertically { -it } + fadeOut(),
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 4.dp)
            ) {
                hud.alertBanner?.let { msg ->
                    val borderCol = if (hud.isAlertDanger) NecroticCrimson else BioEmerald
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = ObsidianBg.copy(alpha = 0.88f),
                        border = BorderStroke(1.5.dp, borderCol)
                    ) {
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.labelLarge,
                            color = if (hud.isAlertDanger) NecroticCrimson else BioEmerald,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                }
            }

            // TOP-RIGHT: Horde Counter + Pause + Live Interactive Radar Minimap (with Camera FOV Cone)
            Row(
                modifier = Modifier.align(Alignment.TopEnd),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.Top
            ) {
                Column(
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (settings.showFpsCounter) {
                            val fpsColor = when {
                                hud.currentFps >= 55 -> BioEmerald
                                hud.currentFps >= 40 -> AmberFloodlight
                                else -> NecroticCrimson
                            }
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = ObsidianBg.copy(alpha = 0.82f),
                                border = BorderStroke(1.dp, fpsColor.copy(alpha = 0.65f)),
                                modifier = Modifier.testTag("live_fps_counter")
                            ) {
                                Text(
                                    text = "${hud.currentFps} FPS • ${String.format(Locale.US, "%.1f", hud.frameTimeMs)}ms",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                    color = fpsColor,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
                                )
                            }
                        }

                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = ObsidianBg.copy(alpha = 0.78f),
                            border = BorderStroke(1.dp, if (hud.zombiesAlive > 12) NecroticCrimson else SteelBorder)
                        ) {
                            Text(
                                text = "HORDA ${hud.zombiesAlive}",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (hud.zombiesAlive > 12) NecroticCrimson else FogWhite,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
                            )
                        }
                        Surface(
                            shape = CircleShape,
                            color = ObsidianBg.copy(alpha = 0.80f),
                            border = BorderStroke(1.dp, SteelBorder),
                            modifier = Modifier.size(48.dp)
                        ) {
                            IconButton(
                                onClick = { viewModel.setPaused(true) },
                                modifier = Modifier.fillMaxSize().testTag("pause_button")
                            ) {
                                Icon(Icons.Filled.Pause, contentDescription = "Pausar expedição", tint = FogWhite)
                            }
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (hud.isRollInvuln || hud.isRolling) {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = BioCyan.copy(alpha = 0.30f),
                                border = BorderStroke(1.dp, BioCyan)
                            ) {
                                Text(
                                    text = if (hud.isRollInvuln) "ESQUIVA" else "ROLANDO",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                                    color = BioCyan,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                                )
                            }
                        } else if (hud.isJumping) {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = AmberFloodlight.copy(alpha = 0.24f),
                                border = BorderStroke(1.dp, AmberFloodlight)
                            ) {
                                Text(
                                    text = "SALTO",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                                    color = AmberFloodlight,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                                )
                            }
                        } else if (hud.isCrouching) {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = BioCyan.copy(alpha = 0.24f),
                                border = BorderStroke(1.dp, BioCyan)
                            ) {
                                Text(
                                    text = "AGACHADO",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                                    color = BioCyan,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                                )
                            }
                        }
                        if (settings.autoFire) {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = if (hud.isTargetLocked) NecroticCrimson.copy(alpha = 0.35f) else ObsidianBg.copy(alpha = 0.72f),
                                border = BorderStroke(1.dp, if (hud.isTargetLocked) NecroticCrimson else BioEmerald.copy(alpha = 0.55f))
                            ) {
                                Text(
                                    text = if (hud.isTargetLocked) "ALVO TRAVADO" else "TIRO AUTO ON",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                                    color = if (hud.isTargetLocked) NecroticCrimson else BioEmerald,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                                )
                            }
                        }
                    }
                }

                InteractiveRadarMinimap(
                    hud = hud,
                    onExpand = { viewModel.openInteractiveMap(true) }
                )
            }

            // BOTTOM-LEFT: Virtual Analog Movement & Sprint Joystick
            VirtualJoystick(
                onMove = { x, y -> viewModel.setJoystick(x, y) },
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(bottom = 4.dp, start = 4.dp)
            )

            // BOTTOM-CENTER: 3-Weapon Quick-Swap Dock OR Build Selector Bar
            if (hud.buildModeActive) {
                BuildSelectorBar(
                    hud = hud,
                    onSelect = { viewModel.selectStructure(it) },
                    onConfirm = { viewModel.confirmBuild() },
                    onCancel = { viewModel.cancelBuild() },
                    modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 4.dp)
                )
            } else {
                WeaponQuickSwapDock(
                    hud = hud,
                    onSelectWeapon = { viewModel.selectWeapon(it) },
                    modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 4.dp)
                )
            }

            // BOTTOM-RIGHT: 1st/3rd Person + Roll + Jump + Crouch + ADS + Reload + Fire + Build/Craft Cluster
            ShooterActionCluster(
                hud = hud,
                hapticsEnabled = settings.hapticFeedback,
                onToggleCamera = { viewModel.toggleCameraMode() },
                onToggleAds = { viewModel.toggleAds() },
                onToggleCrouch = { viewModel.toggleCrouch() },
                onJump = { viewModel.triggerJump() },
                onRoll = { viewModel.triggerRoll() },
                onReload = { viewModel.triggerReload() },
                onManualFireChange = { viewModel.setManualFiring(it) },
                onToggleBuild = { viewModel.toggleBuildMode() },
                onOpenCraft = { viewModel.openCraftingBench(true) },
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(bottom = 4.dp, end = 4.dp)
            )
        }

        // Overlays
        if (showMap) {
            FullInteractiveWorldMapOverlay(
                hud = hud,
                onSetWaypoint = { x, z -> viewModel.setMapWaypoint(x, z) },
                onDismiss = { viewModel.openInteractiveMap(false) }
            )
        }
        if (showCraft) {
            CraftingBenchOverlay(
                hud = hud,
                onCraft = { viewModel.craftRecipe(it) },
                onDismiss = { viewModel.openCraftingBench(false) }
            )
        }
        if (showPause && !hud.isGameOver) {
            PauseOverlay(
                hud = hud,
                onResume = { viewModel.setPaused(false) },
                onSaveAndExit = { viewModel.returnToMenu(saveCurrent = true) }
            )
        }
        if (hud.isGameOver) {
            GameOverOverlay(
                hud = hud,
                onRetry = { viewModel.startNewExpedition() },
                onReturnMenu = { viewModel.returnToMenu(saveCurrent = false) }
            )
        }
    }
}

@Composable
private fun TopLeftShooterHud(
    hud: GameHudState,
    showDayTimer: Boolean,
    modifier: Modifier = Modifier
) {
    val phaseAccent = when (hud.dayPhase) {
        DayPhase.DAY -> AmberFloodlight
        DayPhase.DUSK -> ScrapCopper
        DayPhase.NIGHT -> BioCyan
        DayPhase.DAWN -> BioEmerald
    }
    val phaseIcon = when (hud.dayPhase) {
        DayPhase.DAY -> Icons.Filled.WbSunny
        DayPhase.DUSK -> Icons.Filled.WbTwilight
        DayPhase.NIGHT -> Icons.Filled.Brightness2
        DayPhase.DAWN -> Icons.Filled.WbTwilight
    }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = ObsidianBg.copy(alpha = 0.80f),
        border = BorderStroke(1.dp, SteelBorder),
        modifier = modifier.width(214.dp)
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(phaseIcon, contentDescription = hud.dayPhase.labelPt, tint = phaseAccent, modifier = Modifier.size(15.dp))
                    Spacer(modifier = Modifier.width(5.dp))
                    Text("ONDA ${hud.wave}", style = MaterialTheme.typography.labelLarge, color = FogWhite)
                }
                Text(hud.dayPhase.labelPt.substringBefore(" •"), style = MaterialTheme.typography.labelSmall, color = phaseAccent)
            }

            if (showDayTimer) {
                Spacer(modifier = Modifier.height(3.dp))
                LinearProgressIndicator(
                    progress = { hud.timeOfDay.coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)),
                    color = phaseAccent,
                    trackColor = SteelCard
                )
            }

            Spacer(modifier = Modifier.height(6.dp))

            val hpFrac = (hud.hp / hud.maxHp.coerceAtLeast(1f)).coerceIn(0f, 1f)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "HP ${hud.hp.toInt()}/${hud.maxHp.toInt()}",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (hpFrac < 0.35f) NecroticCrimson else FogWhite
                    )
                    if (hud.inSafeZone) {
                        Spacer(modifier = Modifier.width(5.dp))
                        Icon(Icons.Filled.Shield, contentDescription = "Zona segura", tint = BioEmerald, modifier = Modifier.size(13.dp))
                    }
                }
                Text("ABATES ${hud.zombiesKilled}", style = MaterialTheme.typography.labelSmall, color = AmberFloodlight)
            }
            Spacer(modifier = Modifier.height(2.dp))
            LinearProgressIndicator(
                progress = { hpFrac },
                modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)),
                color = if (hpFrac < 0.35f) NecroticCrimson else BioEmerald,
                trackColor = SteelCard
            )
            Spacer(modifier = Modifier.height(3.dp))
            LinearProgressIndicator(
                progress = { (hud.stamina / 100f).coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)),
                color = BioCyan,
                trackColor = SteelCard
            )

            Spacer(modifier = Modifier.height(6.dp))

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                HudMiniResource("PÓL", hud.ammoParts, BioEmerald)
                HudMiniResource("SUC", hud.scrap, ScrapCopper)
                HudMiniResource("CON", hud.concrete, FogWhite)
            }
        }
    }
}

@Composable
private fun HudMiniResource(tag: String, value: Int, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(modifier = Modifier.size(6.dp).clip(CircleShape).background(color))
        Spacer(modifier = Modifier.width(3.dp))
        Text("$tag $value", style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp), color = color)
    }
}

/** Explicitly requests 60Hz or 120Hz via the official Android Frame Rate API (unlocks 120 FPS on Android 15+). */
private fun applySurfaceFrameRate(surface: Surface, targetHz: Float) {
    if (!surface.isValid) return
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        surface.setFrameRate(
            targetHz,
            Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE,
            Surface.CHANGE_FRAME_RATE_ALWAYS
        )
    } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        surface.setFrameRate(targetHz, Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE)
    }
}
