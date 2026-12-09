package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.game.CraftCategory
import com.example.game.CraftRecipeId
import com.example.game.GameHudState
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

@Composable
fun CraftingBenchOverlay(
    hud: GameHudState,
    onCraft: (CraftRecipeId) -> Unit,
    onDismiss: () -> Unit
) {
    var selectedCategory by remember { mutableStateOf(CraftCategory.GEAR) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBg.copy(alpha = 0.88f))
            .safeDrawingPadding()
            .padding(12.dp)
            .testTag("crafting_bench_overlay"),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = AsphaltSurface,
            border = BorderStroke(1.5.dp, BioCyan.copy(alpha = 0.55f)),
            modifier = Modifier.fillMaxSize()
        ) {
            Column(modifier = Modifier.fillMaxSize().padding(14.dp)) {
                // Compact Widescreen Header + Resource Badges on same row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("BANCADA DE CRAFTING TÁTICO", style = MaterialTheme.typography.titleLarge, color = FogWhite)
                        Text("Melhore armas, colete Kevlar, torres e fabrique munição", style = MaterialTheme.typography.labelSmall, color = ConcreteSlate)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        ResourceStockPill("PÓL", hud.ammoParts, BioEmerald)
                        ResourceStockPill("SUC", hud.scrap, ScrapCopper)
                        ResourceStockPill("CON", hud.concrete, FogWhite)
                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier.size(48.dp).testTag("close_crafting_button")
                        ) {
                            Icon(Icons.Filled.Close, contentDescription = "Fechar crafting", tint = FogWhite)
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                // Category Tabs
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CraftCategory.entries.forEach { cat ->
                        val active = cat == selectedCategory
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (active) BioCyan.copy(alpha = 0.22f) else SteelCard,
                            border = BorderStroke(1.dp, if (active) BioCyan else SteelBorder),
                            onClick = { selectedCategory = cat },
                            modifier = Modifier.weight(1f).height(40.dp).testTag("craft_tab_${cat.name.lowercase()}")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(cat.labelPt, style = MaterialTheme.typography.labelLarge, color = if (active) BioCyan else ConcreteSlate)
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                val recipes = CraftRecipeId.entries.filter { it.category == selectedCategory }
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.weight(1f)) {
                    items(recipes) { recipe ->
                        val lvl = when (recipe) {
                            CraftRecipeId.BALLISTIC_VEST -> hud.armorLevel
                            CraftRecipeId.WEAPON_MODS -> hud.weaponModLevel
                            CraftRecipeId.TACTICAL_RELOAD -> hud.reloadLevel
                            CraftRecipeId.TURRET_OVERCLOCK -> hud.turretLevel
                            else -> 0
                        }
                        val maxed = !recipe.isConsumable && lvl >= recipe.maxLevel
                        val (ca, cs, cc) = recipe.costForLevel(lvl)
                        val canAfford = !maxed && hud.ammoParts >= ca && hud.scrap >= cs && hud.concrete >= cc

                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = SteelCard,
                            border = BorderStroke(1.dp, if (canAfford) BioEmerald.copy(alpha = 0.55f) else SteelBorder)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(recipe.titlePt, style = MaterialTheme.typography.titleMedium, color = FogWhite)
                                        if (!recipe.isConsumable) {
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Text("NV.$lvl/${recipe.maxLevel}", style = MaterialTheme.typography.labelSmall, color = AmberFloodlight)
                                        }
                                    }
                                    Text(recipe.descriptionPt, style = MaterialTheme.typography.bodyMedium, color = ConcreteSlate)
                                    Spacer(modifier = Modifier.height(4.dp))
                                    if (!maxed) {
                                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                            if (ca > 0) CostTag("Pól $ca", hud.ammoParts >= ca, BioEmerald)
                                            if (cs > 0) CostTag("Suc $cs", hud.scrap >= cs, ScrapCopper)
                                            if (cc > 0) CostTag("Con $cc", hud.concrete >= cc, FogWhite)
                                        }
                                    } else {
                                        Text("NÍVEL MÁXIMO ATINGIDO", style = MaterialTheme.typography.labelSmall, color = BioEmerald)
                                    }
                                }

                                Spacer(modifier = Modifier.width(12.dp))

                                Button(
                                    onClick = { onCraft(recipe) },
                                    enabled = canAfford,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = BioEmerald,
                                        contentColor = ObsidianBg,
                                        disabledContainerColor = AsphaltSurface,
                                        disabledContentColor = ConcreteSlate
                                    ),
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.height(48.dp).testTag("craft_action_${recipe.name.lowercase()}")
                                ) {
                                    Icon(Icons.Filled.Build, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(if (recipe.isConsumable) "USAR" else "CRIAR", style = MaterialTheme.typography.labelLarge)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ResourceStockPill(label: String, value: Int, color: Color) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = SteelCard,
        border = BorderStroke(1.dp, SteelBorder)
    ) {
        Row(modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("$label ", style = MaterialTheme.typography.labelSmall, color = ConcreteSlate)
            Text("$value", style = MaterialTheme.typography.labelLarge, color = color)
        }
    }
}

@Composable
private fun CostTag(text: String, ok: Boolean, color: Color) {
    Text(text = text, style = MaterialTheme.typography.labelMedium, color = if (ok) color else NecroticCrimson)
}

@Composable
fun PauseOverlay(
    hud: GameHudState,
    onResume: () -> Unit,
    onSaveAndExit: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBg.copy(alpha = 0.82f))
            .safeDrawingPadding()
            .testTag("pause_overlay"),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = AsphaltSurface,
            border = BorderStroke(1.5.dp, AmberFloodlight.copy(alpha = 0.65f)),
            modifier = Modifier.widthIn(max = 460.dp).fillMaxWidth(0.65f)
        ) {
            Column(modifier = Modifier.padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("EXPEDIÇÃO PAUSADA", style = MaterialTheme.typography.headlineMedium, color = FogWhite)
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    "Onda ${hud.wave} • ${hud.zombiesKilled} Abates (${hud.headshots} HS) • ${hud.structuresCount} Estruturas",
                    style = MaterialTheme.typography.bodyMedium,
                    color = ConcreteSlate
                )
                Spacer(modifier = Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(
                        onClick = onResume,
                        colors = ButtonDefaults.buttonColors(containerColor = BioEmerald, contentColor = ObsidianBg),
                        modifier = Modifier.weight(1f).height(50.dp).testTag("resume_button")
                    ) {
                        Icon(Icons.Filled.PlayArrow, contentDescription = null)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("RETOMAR", style = MaterialTheme.typography.labelLarge)
                    }
                    OutlinedButton(
                        onClick = onSaveAndExit,
                        border = BorderStroke(1.dp, AmberFloodlight),
                        modifier = Modifier.weight(1f).height(50.dp).testTag("save_exit_button")
                    ) {
                        Icon(Icons.Filled.Save, contentDescription = null, tint = AmberFloodlight)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("SALVAR E SAIR", style = MaterialTheme.typography.labelLarge, color = AmberFloodlight)
                    }
                }
            }
        }
    }
}

@Composable
fun GameOverOverlay(
    hud: GameHudState,
    onRetry: () -> Unit,
    onReturnMenu: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBg.copy(alpha = 0.88f))
            .safeDrawingPadding()
            .testTag("gameover_overlay"),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = AsphaltSurface,
            border = BorderStroke(1.5.dp, NecroticCrimson),
            modifier = Modifier.widthIn(max = 500.dp).fillMaxWidth(0.72f)
        ) {
            Column(modifier = Modifier.padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("OPERADOR ABATIDO", style = MaterialTheme.typography.headlineMedium, color = NecroticCrimson)
                Text("Registro salvo no Diário de Recordes local", style = MaterialTheme.typography.bodyMedium, color = ConcreteSlate)
                Spacer(modifier = Modifier.height(14.dp))

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatSummaryTile("ONDA", "${hud.wave}", AmberFloodlight, Modifier.weight(1f))
                    StatSummaryTile("ABATES", "${hud.zombiesKilled}", NecroticCrimson, Modifier.weight(1f))
                    StatSummaryTile("HEADSHOTS", "${hud.headshots}", BioEmerald, Modifier.weight(1f))
                }

                Spacer(modifier = Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(
                        onClick = onRetry,
                        colors = ButtonDefaults.buttonColors(containerColor = AmberFloodlight, contentColor = ObsidianBg),
                        modifier = Modifier.weight(1f).height(50.dp).testTag("retry_button")
                    ) {
                        Icon(Icons.Filled.Refresh, contentDescription = null)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("REINICIAR", style = MaterialTheme.typography.labelLarge)
                    }
                    OutlinedButton(
                        onClick = onReturnMenu,
                        border = BorderStroke(1.dp, SteelBorder),
                        modifier = Modifier.weight(1f).height(50.dp).testTag("gameover_menu_button")
                    ) {
                        Text("MENU PRINCIPAL", style = MaterialTheme.typography.labelLarge, color = FogWhite)
                    }
                }
            }
        }
    }
}

@Composable
private fun StatSummaryTile(label: String, value: String, accent: Color, modifier: Modifier = Modifier) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = SteelCard,
        border = BorderStroke(1.dp, SteelBorder),
        modifier = modifier
    ) {
        Column(modifier = Modifier.padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = ConcreteSlate)
            Text(value, style = MaterialTheme.typography.titleLarge, color = accent)
        }
    }
}
