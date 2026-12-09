package com.example

import android.os.Build
import android.os.Bundle
import android.view.Display
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.game.TargetFps
import com.example.ui.screens.GameScreen
import com.example.ui.screens.MainMenuScreen
import com.example.ui.screens.RecordsScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.BioRuinTheme
import com.example.viewmodel.AppScreen
import com.example.viewmodel.GameViewModel
import kotlin.math.abs
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {

    private var detectedMaxHz: Int = 60

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        detectedMaxHz = queryMaxDisplayRefreshRate()
        applyWindowRefreshRate(TargetFps.FPS_120)

        setContent {
            BioRuinTheme {
                val vm: GameViewModel = viewModel()
                val currentScreen by vm.screen.collectAsStateWithLifecycle()
                val settings by vm.settings.collectAsStateWithLifecycle()

                LaunchedEffect(detectedMaxHz) {
                    vm.setDeviceMaxRefreshRate(detectedMaxHz)
                }
                LaunchedEffect(settings.targetFps) {
                    applyWindowRefreshRate(settings.targetFps)
                }

                when (currentScreen) {
                    AppScreen.MENU -> MainMenuScreen(viewModel = vm)
                    AppScreen.PLAYING -> GameScreen(viewModel = vm)
                    AppScreen.RECORDS -> RecordsScreen(viewModel = vm)
                    AppScreen.SETTINGS -> SettingsScreen(viewModel = vm)
                }
            }
        }
    }

    private fun getCurrentDisplay(): Display? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            display
        } else {
            @Suppress("DEPRECATION")
            windowManager.defaultDisplay
        }
    }

    private fun queryMaxDisplayRefreshRate(): Int {
        val d = getCurrentDisplay() ?: return 60
        val modes = d.supportedModes ?: return 60
        var best = 60f
        for (m in modes) {
            if (m.refreshRate > best) best = m.refreshRate
        }
        return best.roundToInt().coerceAtLeast(60)
    }

    /**
     * Unlocks native 60Hz / 90Hz / 120Hz display mode at the Android Window level
     * (paired with Surface.setFrameRate on the OpenGL Surface in GameScreen for Android 15+ 120 FPS).
     */
    private fun applyWindowRefreshRate(target: TargetFps) {
        val d = getCurrentDisplay() ?: return
        val modes = d.supportedModes ?: return
        val cur = d.mode
        val desiredHz = target.hz.toFloat()

        // Prefer matching native physical resolution with refresh rate closest to target (60 or 120Hz)
        val sameResModes = modes.filter {
            it.physicalWidth == cur.physicalWidth && it.physicalHeight == cur.physicalHeight
        }
        val candidates = if (sameResModes.isNotEmpty()) sameResModes else modes.toList()
        val chosen = if (target == TargetFps.FPS_120) {
            candidates.maxByOrNull { it.refreshRate }
        } else {
            candidates.minByOrNull { abs(it.refreshRate - desiredHz) }
        } ?: return

        val attrs = window.attributes
        if (attrs.preferredDisplayModeId != chosen.modeId) {
            attrs.preferredDisplayModeId = chosen.modeId
            window.attributes = attrs
        }
    }
}
