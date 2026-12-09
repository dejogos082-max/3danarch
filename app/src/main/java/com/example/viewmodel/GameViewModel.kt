package com.example.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.BioRuinDatabase
import com.example.data.GameRepository
import com.example.data.SurvivalRecordEntity
import com.example.data.SurvivalSessionEntity
import com.example.game.BioRuinWorld
import com.example.game.CraftRecipeId
import com.example.game.GameHudState
import com.example.game.GameSettings
import com.example.game.GraphicsQuality
import com.example.game.StructureType
import com.example.game.TargetFps
import com.example.game.WeaponType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

enum class AppScreen {
    MENU,
    PLAYING,
    RECORDS,
    SETTINGS
}

class GameViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = GameRepository(BioRuinDatabase.getInstance(application))
    val world = BioRuinWorld()

    private val _screen = MutableStateFlow(AppScreen.MENU)
    val screen: StateFlow<AppScreen> = _screen.asStateFlow()

    private val _hudState = MutableStateFlow(world.snapshotHud())
    val hudState: StateFlow<GameHudState> = _hudState.asStateFlow()

    private val _settings = MutableStateFlow(GameSettings())
    val settings: StateFlow<GameSettings> = _settings.asStateFlow()

    private val _maxDisplayHz = MutableStateFlow(60)
    val maxDisplayHz: StateFlow<Int> = _maxDisplayHz.asStateFlow()

    private val _showInteractiveMap = MutableStateFlow(false)
    val showInteractiveMap: StateFlow<Boolean> = _showInteractiveMap.asStateFlow()

    private val _showCraftingBench = MutableStateFlow(false)
    val showCraftingBench: StateFlow<Boolean> = _showCraftingBench.asStateFlow()

    private val _showPauseMenu = MutableStateFlow(false)
    val showPauseMenu: StateFlow<Boolean> = _showPauseMenu.asStateFlow()

    val savedSession: StateFlow<SurvivalSessionEntity?> = repository.activeSession
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val records: StateFlow<List<SurvivalRecordEntity>> = repository.records
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private var gameOverRecorded = false

    init {
        world.onAutoSaveSignal.connect { (session, structs) ->
            viewModelScope.launch(Dispatchers.IO) {
                repository.saveSnapshot(session, structs)
            }
        }
        world.onGameOverSignal.connect { finalState ->
            if (!gameOverRecorded) {
                gameOverRecorded = true
                viewModelScope.launch(Dispatchers.IO) {
                    repository.addRecord(
                        SurvivalRecordEntity(
                            waveReached = finalState.wave,
                            headshots = finalState.headshots,
                            zombiesEliminated = finalState.zombiesKilled,
                            structuresBuilt = finalState.structuresCount,
                            survivedMinutes = (finalState.survivedSeconds / 60).coerceAtLeast(1)
                        )
                    )
                    repository.clearActiveRun()
                }
            }
        }

        // Smooth 20 Hz HUD & Reticle telemetry polling
        viewModelScope.launch {
            while (isActive) {
                if (_screen.value == AppScreen.PLAYING) {
                    _hudState.value = world.snapshotHud()
                }
                delay(50L)
            }
        }
    }

    fun startNewExpedition() {
        gameOverRecorded = false
        _showInteractiveMap.value = false
        _showCraftingBench.value = false
        _showPauseMenu.value = false
        world.resetNewRun()
        applySettingsToWorld()
        world.emitAutoSave()
        _hudState.value = world.snapshotHud()
        _screen.value = AppScreen.PLAYING
    }

    fun continueExpedition() {
        viewModelScope.launch(Dispatchers.IO) {
            val snap = repository.loadSnapshot()
            if (snap != null) {
                gameOverRecorded = false
                world.restoreFromSnapshot(snap.first, snap.second)
                applySettingsToWorld()
                _hudState.value = world.snapshotHud()
                _showInteractiveMap.value = false
                _showCraftingBench.value = false
                _showPauseMenu.value = false
                _screen.value = AppScreen.PLAYING
            } else {
                startNewExpedition()
            }
        }
    }

    fun openRecords() {
        _screen.value = AppScreen.RECORDS
    }

    fun openSettings() {
        _screen.value = AppScreen.SETTINGS
    }

    fun returnToMenu(saveCurrent: Boolean = false) {
        if (saveCurrent && !world.isGameOver) {
            world.emitAutoSave()
        }
        world.isPaused = true
        world.setJoystickInput(0f, 0f)
        world.setManualFiring(false)
        _showInteractiveMap.value = false
        _showCraftingBench.value = false
        _showPauseMenu.value = false
        _screen.value = AppScreen.MENU
    }

    fun setJoystick(x: Float, y: Float) {
        world.setJoystickInput(x, y)
    }

    fun rotateCamera(dx: Float, dy: Float) {
        world.rotateCamera(dx, dy)
    }

    fun toggleCameraMode() {
        world.toggleCameraMode()
        _hudState.value = world.snapshotHud()
    }

    fun toggleAds() {
        world.toggleAds()
        _hudState.value = world.snapshotHud()
    }

    fun toggleCrouch() {
        world.toggleCrouch()
        _hudState.value = world.snapshotHud()
    }

    fun triggerJump() {
        world.triggerJump()
        _hudState.value = world.snapshotHud()
    }

    fun triggerRoll() {
        world.triggerRoll()
        _hudState.value = world.snapshotHud()
    }

    fun setManualFiring(firing: Boolean) {
        world.setManualFiring(firing)
    }

    fun selectWeapon(weapon: WeaponType) {
        world.selectWeapon(weapon)
        _hudState.value = world.snapshotHud()
    }

    fun triggerReload() {
        world.triggerReload()
        _hudState.value = world.snapshotHud()
    }

    fun toggleBuildMode() {
        world.toggleBuildMode()
        _hudState.value = world.snapshotHud()
    }

    fun selectStructure(type: StructureType) {
        world.selectStructure(type)
        _hudState.value = world.snapshotHud()
    }

    fun confirmBuild(): Boolean {
        val ok = world.confirmBuildStructure()
        _hudState.value = world.snapshotHud()
        return ok
    }

    fun cancelBuild() {
        if (world.buildModeActive) {
            world.toggleBuildMode()
            _hudState.value = world.snapshotHud()
        }
    }

    fun openInteractiveMap(open: Boolean) {
        _showInteractiveMap.value = open
        if (open) {
            _showCraftingBench.value = false
            world.setManualFiring(false)
            _hudState.value = world.snapshotHud()
        }
    }

    fun setMapWaypoint(wx: Float?, wz: Float?) {
        world.setWaypoint(wx, wz)
        _hudState.value = world.snapshotHud()
    }

    fun openCraftingBench(open: Boolean) {
        _showCraftingBench.value = open
        world.isPaused = open || _showPauseMenu.value
        if (open) {
            _showInteractiveMap.value = false
            world.setManualFiring(false)
            _hudState.value = world.snapshotHud()
        }
    }

    fun craftRecipe(recipe: CraftRecipeId): Boolean {
        val ok = world.craftRecipe(recipe)
        _hudState.value = world.snapshotHud()
        return ok
    }

    fun setPaused(paused: Boolean) {
        _showPauseMenu.value = paused
        world.isPaused = paused || _showCraftingBench.value
        world.setManualFiring(false)
        if (paused && !world.isGameOver) {
            world.emitAutoSave()
        }
    }

    fun updateQuality(quality: GraphicsQuality) {
        _settings.value = _settings.value.copy(quality = quality)
        applySettingsToWorld()
    }

    fun updateTargetFps(targetFps: TargetFps) {
        _settings.value = _settings.value.copy(targetFps = targetFps)
    }

    fun toggleFpsCounter(enabled: Boolean) {
        _settings.value = _settings.value.copy(showFpsCounter = enabled)
    }

    fun setDeviceMaxRefreshRate(hz: Int) {
        _maxDisplayHz.value = hz.coerceAtLeast(60)
    }

    fun toggleAutoFire(enabled: Boolean) {
        _settings.value = _settings.value.copy(autoFire = enabled)
        applySettingsToWorld()
    }

    fun toggleDayTimer(enabled: Boolean) {
        _settings.value = _settings.value.copy(showDayTimer = enabled)
    }

    fun toggleHaptics(enabled: Boolean) {
        _settings.value = _settings.value.copy(hapticFeedback = enabled)
    }

    private fun applySettingsToWorld() {
        val s = _settings.value
        world.graphicsQuality = s.quality
        world.autoFireEnabled = s.autoFire
        world.lookSensitivity = s.lookSensitivity
    }
}
