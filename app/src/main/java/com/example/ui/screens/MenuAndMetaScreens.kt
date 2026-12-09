package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.BuildConfig
import com.example.R
import com.example.game.GraphicsQuality
import com.example.game.TargetFps
import com.example.ui.theme.AmberFloodlight
import com.example.ui.theme.AsphaltSurface
import com.example.ui.theme.BioCyan
import com.example.ui.theme.BioEmerald
import com.example.ui.theme.ConcreteSlate
import com.example.ui.theme.FogWhite
import com.example.ui.theme.NecroticCrimson
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.SteelBorder
import com.example.ui.theme.SteelCard
import com.example.viewmodel.GameViewModel

@Composable
fun MainMenuScreen(viewModel: GameViewModel) {
    val savedSession by viewModel.savedSession.collectAsStateWithLifecycle()
    val records by viewModel.records.collectAsStateWithLifecycle()

    Box(modifier = Modifier.fillMaxSize().background(ObsidianBg)) {
        Image(
            painter = painterResource(id = R.drawable.img_hero_ruincore_1796794653474),
            contentDescription = "Ruínas urbanas pós-apocalípticas BioRuin 3D",
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.horizontalGradient(
                        colors = listOf(
                            ObsidianBg.copy(alpha = 0.92f),
                            ObsidianBg.copy(alpha = 0.68f),
                            ObsidianBg.copy(alpha = 0.88f)
                        )
                    )
                )
        )

        // Widescreen 2-Column Landscape Main Menu
        Row(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .padding(horizontal = 24.dp, vertical = 18.dp),
            horizontalArrangement = Arrangement.spacedBy(24.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Left Column: Brand Identity + Local Save Status
            Column(
                modifier = Modifier.weight(0.55f).fillMaxHeight(),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = BioEmerald.copy(alpha = 0.16f),
                        border = BorderStroke(1.dp, BioEmerald.copy(alpha = 0.65f))
                    ) {
                        Text(
                            text = "VELIKAN FBX 1:1 PURO • ROOT MOTION NATIVO • ILUMINAÇÃO PBR ÚMIDA • TORRETA PBR • v${BuildConfig.VERSION_NAME}",
                            style = MaterialTheme.typography.labelSmall,
                            color = BioEmerald,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                        )
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Text("BIORUIN 3D", style = MaterialTheme.typography.displayLarge, color = FogWhite)
                    Text("TIRO E SOBREVIVÊNCIA EM 1ª & 3ª PESSOA", style = MaterialTheme.typography.labelLarge, color = AmberFloodlight)
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Controle um operador tático humano com animações realistas, fuzil M4, escopeta 12G e pistola 9mm. Fortifique abrigos de dia e sobreviva às hordas noturnas.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = ConcreteSlate
                    )
                }

                savedSession?.let { snap ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = AsphaltSurface.copy(alpha = 0.88f),
                        border = BorderStroke(1.dp, BioEmerald.copy(alpha = 0.55f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column {
                                Text("EXPEDIÇÃO SALVA NO DISPOSITIVO", style = MaterialTheme.typography.labelSmall, color = BioEmerald)
                                Text(
                                    "Onda ${snap.wave} • ${snap.zombiesKilled} Abates • ${snap.headshots} Headshots",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = FogWhite
                                )
                            }
                            Icon(Icons.Filled.Storage, contentDescription = null, tint = BioEmerald)
                        }
                    }
                }
            }

            // Right Column: Ergonomic Landscape Action Stack
            Column(
                modifier = Modifier.weight(0.45f),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (savedSession != null) {
                    Button(
                        onClick = { viewModel.continueExpedition() },
                        colors = ButtonDefaults.buttonColors(containerColor = BioEmerald, contentColor = ObsidianBg),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().height(54.dp).testTag("continue_run_button")
                    ) {
                        Icon(Icons.Filled.Restore, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("CONTINUAR SOBREVIVÊNCIA", style = MaterialTheme.typography.labelLarge)
                    }
                }

                Button(
                    onClick = { viewModel.startNewExpedition() },
                    colors = ButtonDefaults.buttonColors(containerColor = AmberFloodlight, contentColor = ObsidianBg),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().height(54.dp).testTag("new_run_button")
                ) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("NOVA EXPEDIÇÃO", style = MaterialTheme.typography.labelLarge)
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(
                        onClick = { viewModel.openRecords() },
                        border = BorderStroke(1.dp, SteelBorder),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f).height(50.dp).testTag("records_button")
                    ) {
                        Icon(Icons.Filled.EmojiEvents, contentDescription = null, tint = AmberFloodlight, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (records.isEmpty()) "RECORDES" else "REC. (${records.size})", style = MaterialTheme.typography.labelLarge, color = FogWhite)
                    }
                    OutlinedButton(
                        onClick = { viewModel.openSettings() },
                        border = BorderStroke(1.dp, SteelBorder),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f).height(50.dp).testTag("settings_button")
                    ) {
                        Icon(Icons.Filled.Settings, contentDescription = null, tint = BioCyan, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("AJUSTES", style = MaterialTheme.typography.labelLarge, color = FogWhite)
                    }
                }
            }
        }
    }
}

@Composable
fun RecordsScreen(viewModel: GameViewModel) {
    val records by viewModel.records.collectAsStateWithLifecycle()
    BackHandler { viewModel.returnToMenu(saveCurrent = false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBg)
            .safeDrawingPadding()
            .padding(16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(
                onClick = { viewModel.returnToMenu(saveCurrent = false) },
                modifier = Modifier.size(48.dp).testTag("records_back_button")
            ) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Voltar", tint = FogWhite)
            }
            Spacer(modifier = Modifier.width(6.dp))
            Text("DIÁRIO DE RECORDES (LOCAL)", style = MaterialTheme.typography.headlineMedium, color = FogWhite)
        }

        Spacer(modifier = Modifier.height(10.dp))

        if (records.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = AsphaltSurface,
                    border = BorderStroke(1.dp, SteelBorder)
                ) {
                    Column(modifier = Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Filled.EmojiEvents, contentDescription = null, tint = AmberFloodlight, modifier = Modifier.size(38.dp))
                        Spacer(modifier = Modifier.height(8.dp))
                        Text("Nenhuma expedição encerrada ainda", style = MaterialTheme.typography.titleMedium, color = FogWhite)
                        Text("Seus recordes de ondas, abates e headshots são salvos localmente.", style = MaterialTheme.typography.bodyMedium, color = ConcreteSlate)
                    }
                }
            }
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                itemsIndexed(records) { idx, rec ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = AsphaltSurface,
                        border = BorderStroke(1.dp, if (idx == 0) AmberFloodlight else SteelBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column {
                                Text("#${idx + 1} • ONDA ${rec.waveReached}", style = MaterialTheme.typography.titleMedium, color = if (idx == 0) AmberFloodlight else FogWhite)
                                Text("${rec.headshots} Headshots • ${rec.structuresBuilt} estruturas • ${rec.survivedMinutes} min", style = MaterialTheme.typography.bodyMedium, color = ConcreteSlate)
                            }
                            Text("${rec.zombiesEliminated} ABATES", style = MaterialTheme.typography.labelLarge, color = NecroticCrimson)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SettingsScreen(viewModel: GameViewModel) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val maxDisplayHz by viewModel.maxDisplayHz.collectAsStateWithLifecycle()
    BackHandler { viewModel.returnToMenu(saveCurrent = false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBg)
            .safeDrawingPadding()
            .padding(16.dp)
            .verticalScroll(rememberScrollState())
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(
                onClick = { viewModel.returnToMenu(saveCurrent = false) },
                modifier = Modifier.size(48.dp).testTag("settings_back_button")
            ) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Voltar", tint = FogWhite)
            }
            Spacer(modifier = Modifier.width(6.dp))
            Text("AJUSTES GRÁFICOS, 120 FPS E CONTROLES", style = MaterialTheme.typography.headlineMedium, color = FogWhite)
        }

        Spacer(modifier = Modifier.height(12.dp))

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = AsphaltSurface,
                border = BorderStroke(1.dp, SteelBorder),
                modifier = Modifier.weight(1f)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("META DE FPS", style = MaterialTheme.typography.titleMedium, color = BioCyan)
                        Text("TELA: ATÉ ${maxDisplayHz}Hz", style = MaterialTheme.typography.labelSmall, color = BioEmerald)
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TargetFps.entries.forEach { target ->
                            val active = settings.targetFps == target
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = if (active) BioCyan.copy(alpha = 0.22f) else SteelCard,
                                border = BorderStroke(1.dp, if (active) BioCyan else SteelBorder),
                                onClick = { viewModel.updateTargetFps(target) },
                                modifier = Modifier.weight(1f).height(48.dp).testTag("fps_target_${target.hz}")
                            ) {
                                Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 8.dp)) {
                                    Text(
                                        text = "${target.hz} FPS",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = if (active) BioCyan else FogWhite
                                    )
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(4.dp))
                    Text("QUALIDADE PBR & RUA HD", style = MaterialTheme.typography.titleMedium, color = AmberFloodlight)
                    GraphicsQuality.entries.forEach { q ->
                        val active = settings.quality == q
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (active) BioEmerald.copy(alpha = 0.2f) else SteelCard,
                            border = BorderStroke(1.dp, if (active) BioEmerald else SteelBorder),
                            onClick = { viewModel.updateQuality(q) },
                            modifier = Modifier.fillMaxWidth().height(48.dp).testTag("quality_${q.name.lowercase()}")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(q.labelPt, style = MaterialTheme.typography.bodyMedium, color = if (active) BioEmerald else FogWhite)
                                if (active) Text("ATIVO", style = MaterialTheme.typography.labelSmall, color = BioEmerald)
                            }
                        }
                    }
                }
            }

            Surface(
                shape = RoundedCornerShape(14.dp),
                color = AsphaltSurface,
                border = BorderStroke(1.dp, SteelBorder),
                modifier = Modifier.weight(1f)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SettingToggleRow(
                        title = "Contador de FPS ao Vivo no HUD",
                        subtitle = "Exibe taxa de quadros real e frame-time em ms",
                        checked = settings.showFpsCounter,
                        tag = "toggle_fps_counter",
                        onCheckedChange = { viewModel.toggleFpsCounter(it) }
                    )
                    SettingToggleRow(
                        title = "Tiro Automático ao Mirar",
                        subtitle = "Dispara automaticamente quando a retícula trava no zumbi",
                        checked = settings.autoFire,
                        tag = "toggle_autofire",
                        onCheckedChange = { viewModel.toggleAutoFire(it) }
                    )
                    SettingToggleRow(
                        title = "Barra de Ciclo Dia/Noite",
                        subtitle = "Mostra progresso contínuo até o anoitecer",
                        checked = settings.showDayTimer,
                        tag = "toggle_day_timer",
                        onCheckedChange = { viewModel.toggleDayTimer(it) }
                    )
                    SettingToggleRow(
                        title = "Feedback Tátil",
                        subtitle = "Vibração nos controles táticos",
                        checked = settings.hapticFeedback,
                        tag = "toggle_haptics",
                        onCheckedChange = { viewModel.toggleHaptics(it) }
                    )
                    Text(
                        text = "Godot AnimationTree • Velikan FBX 1:1 Puro + Root Motion Nativo (KinemIQ + Offir) • Iluminação & Asfalto Úmido PBR • Torreta 3D PBR (v${BuildConfig.VERSION_NAME} / Build ${BuildConfig.VERSION_CODE})",
                        style = MaterialTheme.typography.labelSmall,
                        color = BioCyan
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    tag: String,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = FogWhite)
            Text(subtitle, style = MaterialTheme.typography.labelSmall, color = ConcreteSlate)
        }
        Spacer(modifier = Modifier.width(8.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = ObsidianBg,
                checkedTrackColor = BioEmerald,
                uncheckedThumbColor = ConcreteSlate,
                uncheckedTrackColor = SteelCard
            ),
            modifier = Modifier.testTag(tag)
        )
    }
}
