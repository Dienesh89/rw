package com.example.ui

import android.content.SharedPreferences
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.wallpaper.InstalledIwallPack
import com.example.wallpaper.IwallVarType
import com.example.wallpaper.IwallVariableStore
import kotlin.math.roundToInt

/**
 * Dynamic Wallpaper Studio controls generated from any imported `.iwall` v2 pack's
 * manifest `variables`, stats, and runtime diagnostics. Changes persist immediately in
 * [IwallVariableStore] so both the live wallpaper service and app preview update in sync.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CustomPackStudioSection(
    pack: InstalledIwallPack,
    diagnostics: List<String>,
) {
    val context = LocalContext.current
    val manifest = pack.manifest
    val varStore = remember(pack.id, manifest) { IwallVariableStore(context, manifest) }
    var revision by remember(pack.id) { mutableIntStateOf(0) }

    DisposableEffect(varStore) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
            revision++
        }
        varStore.registerListener(listener)
        onDispose {
            varStore.unregisterListener(listener)
        }
    }

    // Read revision so UI re-reads SharedPreferences on external tap/shake updates
    val currentRev = revision
    val controllableVars = remember(manifest) {
        manifest.variables.filter { it.showInControls }
    }

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Header row + v1/v2 badge
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Tune,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = manifest.name.uppercase(),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = if (manifest.isV2) {
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)
                    } else {
                        MaterialTheme.colorScheme.surface
                    },
                    border = BorderStroke(
                        1.dp,
                        if (manifest.isV2) MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
                        else MaterialTheme.colorScheme.outlineVariant,
                    ),
                ) {
                    Text(
                        text = if (manifest.isV2) stringResource(R.string.badge_iwall_v2) else stringResource(R.string.badge_iwall_v1),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = if (manifest.isV2) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
            }

            if (manifest.description.isNotBlank()) {
                Text(
                    text = manifest.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            // Compact scene stats chips
            if (manifest.isV2) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    val statChips = buildList {
                        add(stringResource(R.string.stat_layers, manifest.sceneLayers.size))
                        val anims = manifest.totalAnimationCount
                        if (anims > 0) add(stringResource(R.string.stat_animations, anims))
                        val particles = manifest.totalParticleLayerCount
                        if (particles > 0) add(stringResource(R.string.stat_particles, particles))
                        val fx = manifest.totalEffectLayerCount
                        if (fx > 0) add(stringResource(R.string.stat_effects, fx))
                        val shaders = manifest.totalShaderLayerCount
                        if (shaders > 0) add(stringResource(R.string.stat_shaders, shaders))
                        if (manifest.interactions.isNotEmpty()) {
                            add(stringResource(R.string.stat_triggers, manifest.interactions.size))
                        }
                    }
                    statChips.forEach { label ->
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.7f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            )
                        }
                    }
                }
            }

            // Dynamic variable controls
            if (controllableVars.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    controllableVars.forEach { spec ->
                        when (spec.type) {
                            IwallVarType.BOOL -> {
                                val checked = remember(currentRev, spec.id) { varStore.getBool(spec.id) }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(
                                        text = spec.label,
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Switch(
                                        checked = checked,
                                        onCheckedChange = { next ->
                                            varStore.setBool(spec.id, next)
                                            revision++
                                        },
                                        modifier = Modifier.testTag("custom_var_bool_${spec.id}"),
                                        colors = SwitchDefaults.colors(
                                            checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                                            checkedTrackColor = MaterialTheme.colorScheme.primary,
                                            uncheckedThumbColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                            uncheckedTrackColor = MaterialTheme.colorScheme.surface,
                                        ),
                                    )
                                }
                            }
                            IwallVarType.NUMBER -> {
                                val num = remember(currentRev, spec.id) { varStore.getNumber(spec.id) }
                                val display = if (spec.step >= 1f) {
                                    num.roundToInt().toString()
                                } else {
                                    "%.1f".format(num)
                                }
                                Column(modifier = Modifier.fillMaxWidth()) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = spec.label,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        Text(
                                            text = display,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.primary,
                                        )
                                    }
                                    val steps = if (spec.step > 0f && spec.max > spec.min) {
                                        (((spec.max - spec.min) / spec.step).roundToInt() - 1).coerceIn(0, 100)
                                    } else 0
                                    Slider(
                                        value = num.coerceIn(spec.min, spec.max),
                                        onValueChange = { v ->
                                            val snapped = if (spec.step > 0f) {
                                                (((v - spec.min) / spec.step).roundToInt() * spec.step) + spec.min
                                            } else v
                                            varStore.setNumber(spec.id, snapped.coerceIn(spec.min, spec.max))
                                            revision++
                                        },
                                        valueRange = spec.min..spec.max,
                                        steps = if (steps in 1..40) steps else 0,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("custom_var_num_${spec.id}"),
                                        colors = SliderDefaults.colors(
                                            thumbColor = MaterialTheme.colorScheme.primary,
                                            activeTrackColor = MaterialTheme.colorScheme.primary,
                                            inactiveTrackColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f),
                                        ),
                                    )
                                }
                            }
                            IwallVarType.STRING, IwallVarType.COLOR -> {
                                if (spec.options.isNotEmpty()) {
                                    val currentVal = remember(currentRev, spec.id) { varStore.getString(spec.id) }
                                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(
                                            text = spec.label,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        FlowRow(
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalArrangement = Arrangement.spacedBy(4.dp),
                                        ) {
                                            spec.options.forEach { option ->
                                                val selected = option == currentVal
                                                FilterChip(
                                                    selected = selected,
                                                    onClick = {
                                                        varStore.setString(spec.id, option)
                                                        revision++
                                                    },
                                                    label = {
                                                        Text(
                                                            text = option.replaceFirstChar { it.uppercase() },
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis,
                                                        )
                                                    },
                                                    modifier = Modifier.testTag("custom_var_opt_${spec.id}_$option"),
                                                    colors = FilterChipDefaults.filterChipColors(
                                                        selectedContainerColor = MaterialTheme.colorScheme.primary,
                                                        selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                                                        containerColor = MaterialTheme.colorScheme.surface,
                                                        labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    ),
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Reset Scene State button (for any pack with variables)
            if (manifest.variables.isNotEmpty()) {
                OutlinedButton(
                    onClick = {
                        varStore.resetAll()
                        revision++
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("custom_reset_scene_vars_button"),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.RestartAlt,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(text = stringResource(R.string.action_reset_scene_state))
                }
            }

            // Optional diagnostics warning card
            if (diagnostics.isNotEmpty()) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.72f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Outlined.WarningAmber,
                                contentDescription = stringResource(R.string.cd_scene_diagnostics),
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.label_scene_diagnostics),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                            )
                        }
                        diagnostics.take(6).forEach { line ->
                            Text(
                                text = "• $line",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                            )
                        }
                    }
                }
            }
        }
    }
}
