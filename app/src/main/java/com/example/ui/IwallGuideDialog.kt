package com.example.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Animation
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.FolderZip
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.wallpaper.IwallDocumentation

/**
 * In-app documentation sheet explaining the `.iwall` v2 Open Animation & Scene Engine
 * (12 layer types, 8 animation types, particles, FX, GPU AGSL shaders, expressions, audio & fonts).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun IwallGuideSheet(
    onCopyText: (label: String, text: String) -> Unit,
    onExportTemplate: () -> Unit,
    onExportGuideMd: () -> Unit,
    onInstallAuroraDemo: () -> Unit = {},
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var selectedTab by remember { mutableIntStateOf(0) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.98f),
        contentColor = MaterialTheme.colorScheme.onSurface,
        scrimColor = MaterialTheme.colorScheme.background.copy(alpha = 0.42f),
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 22.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.guide_title),
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = stringResource(R.string.guide_subtitle),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("close_guide_button"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = stringResource(R.string.cd_close_settings),
                    )
                }
            }

            // Tab pills
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val tabs = listOf(
                    Triple(0, R.string.guide_tab_overview, Icons.Outlined.FolderZip),
                    Triple(1, R.string.guide_tab_human, Icons.Outlined.Layers),
                    Triple(2, R.string.guide_tab_animate, Icons.Outlined.Animation),
                    Triple(3, R.string.guide_tab_ai, Icons.Outlined.AutoAwesome),
                    Triple(4, R.string.guide_tab_json, Icons.Outlined.Code),
                )
                tabs.forEach { (idx, labelRes, icon) ->
                    val selected = selectedTab == idx
                    FilterChip(
                        selected = selected,
                        onClick = { selectedTab = idx },
                        label = { Text(text = stringResource(labelRes)) },
                        leadingIcon = {
                            Icon(
                                imageVector = icon,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                        },
                        modifier = Modifier.testTag("guide_tab_$idx"),
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primary,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                            selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimary,
                            containerColor = MaterialTheme.colorScheme.surfaceVariant,
                            labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            iconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        ),
                    )
                }
            }

            // Scrollable tab content
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 240.dp, max = 380.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                when (selectedTab) {
                    0 -> GuideFormatTab()
                    1 -> GuideLayersFxTab()
                    2 -> GuideAnimateExprTab()
                    3 -> GuideAiTab(
                        onCopyPrompt = {
                            onCopyText("v2 AI Prompt", IwallDocumentation.AI_MANIFEST_PROMPT)
                        },
                    )
                    4 -> GuideJsonTab(
                        onCopyJson = {
                            onCopyText("v2 JSON Template", IwallDocumentation.STARTER_MANIFEST_JSON)
                        },
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            // Action buttons: try demo, export starter template .iwall, export full .md guide
            Button(
                onClick = {
                    onDismiss()
                    onInstallAuroraDemo()
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .testTag("guide_try_aurora_button"),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                ),
            ) {
                Icon(
                    imageVector = Icons.Outlined.AutoAwesome,
                    contentDescription = stringResource(R.string.cd_install_aurora_demo),
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.action_try_aurora_demo),
                    style = MaterialTheme.typography.labelLarge,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = onExportTemplate,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("guide_export_template_button"),
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Download,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.action_export_iwall),
                        style = MaterialTheme.typography.labelLarge,
                    )
                }

                OutlinedButton(
                    onClick = onExportGuideMd,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("guide_export_md_button"),
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Description,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.action_export_guide),
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            }
        }
    }
}

@Composable
private fun GuideFormatTab() {
    GuideInfoCard(
        title = "Open .iwall v2 Engine",
        body = "Create animated, interactive live wallpapers with arbitrary layer graphs, keyframes, expressions, particles, GPU AGSL shaders, GIF/WebP, sprite sheets, custom fonts, and SFX — 100% backwards-compatible with v1 packs.",
    )
    GuideCodeBox(
        title = "Archive Layout (Nested Folders Supported)",
        code = """
my_scene.iwall  (ZIP archive)
├── manifest.json   # Required (v1 or v2)
├── images/         # PNG, JPG, WebP, animated GIF/WebP
├── frames/         # Frame sequences & sprite sheets
├── fonts/          # Custom .ttf / .otf fonts
├── audio/          # .wav / .mp3 / .ogg sound effects
└── shaders/        # GPU AGSL .agsl shaders (API 33+)
        """.trimIndent(),
    )
    GuideInfoCard(
        title = "Limits & Safety",
        body = "• Max 256 files, 40 MB per file, 150 MB unpacked\n• Strictly data-only (no .dex/.jar/.so/.apk/.sh/.js)\n• Nested folders allowed; .. and dotfiles blocked",
    )
}

@Composable
private fun GuideLayersFxTab() {
    GuideInfoCard(
        title = "12 Layer Types (Nestable in group.children)",
        body = "• image, animated_image (GIF/WebP), spritesheet, frame_sequence\n" +
            "• gradient (linear, radial, sweep), shape (incl. SVG pathData)\n" +
            "• text (live tokens & custom fonts), clock (classic, stacked, minimal, analog)\n" +
            "• particles, effect, agsl_shader, group",
    )
    GuideInfoCard(
        title = "19 Particle Presets (Up to 400 each)",
        body = "rain, snow, dust, fireflies, sparks, embers, petals, leaves, bubbles, stars, confetti, smoke, ash, hearts, matrix, drips, sakura, fireworks, custom (with gyro tilt & touch repel/attract).",
    )
    GuideInfoCard(
        title = "17 Procedural Effects & Blend Modes",
        body = "FX: radial_glow, bloom, light_cone, god_rays, aurora, clouds, fog, lightning, ripples, waves, lens_flare, vignette, film_grain, scanlines, wipeable_fog, color_wash, starfield, fire, candle, matrix.\n" +
            "Blend: normal, add, screen, multiply, overlay, lighten, darken, xor.",
    )
}

@Composable
private fun GuideAnimateExprTab() {
    GuideInfoCard(
        title = "8 Animation Types & Spring Physics",
        body = "• keyframes (multi-stop with linear, easeIn/Out/InOut, Quad/Cubic/Quint/Sine/Back/Elastic/Bounce, step)\n" +
            "• wave/oscillate (sin, cos, tri, saw, square)\n" +
            "• spin/scroll, flicker, orbit, parallax_bind/bind, spring, expression/expr",
    )
    GuideInfoCard(
        title = "Live Expressions & Custom Variables",
        body = "Inputs: time, dt, w, h, parallaxX/Y, shake, scroll, unlockZoom, touchX/Y/Down, battery, charging, hour/minute/second, dayFrac, isNight/Dawn/Dusk/Day, isRaining/Snowing/Thunderstorm/Foggy/Cloudy, tempC, lampOn/Intensity, fps, var.<id>.\n" +
            "Functions: sin, cos, tan, asin, acos, atan, atan2, abs, floor, ceil, round, sqrt, pow, exp, log, ln, sign, rad, deg, fract, min, max, mod, clamp, lerp, mix, step, smoothstep, noise, noise2.",
    )
    GuideInfoCard(
        title = "Interactive Triggers & Actions",
        body = "Triggers: tap, double_tap, long_press, swipe_left/right/up/down, shake, charging_start/end, unlock, wake.\n" +
            "Actions: toggle_var, cycle_var, set_var, increment_var, toggle_lamp, spawn_ripple, spawn_burst, play_audio, haptic, reset_vars.",
    )
    GuideCodeBox(
        title = "AGSL Shader Auto-Uniforms (Android 13+)",
        code = "iResolution, iTime, iParallax, iTouch, iTouchActive, iShake,\niBattery, iCharging, iHour, iRain, iLamp, iScroll, iColor0..3",
    )
}

@Composable
private fun GuideAiTab(onCopyPrompt: () -> Unit) {
    GuideInfoCard(
        title = "Build Any Animated Wallpaper with AI",
        body = "Paste this v2 specification prompt into an LLM with your scene description, or let it generate manifest.json + custom AGSL shaders + assets into a ZIP renamed to .iwall.",
    )
    GuideCodeBox(
        title = "Copy-Paste v2 AI Prompt",
        code = IwallDocumentation.AI_MANIFEST_PROMPT,
    )
    OutlinedButton(
        onClick = onCopyPrompt,
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .testTag("guide_copy_ai_prompt_button"),
        shape = RoundedCornerShape(14.dp),
    ) {
        Icon(
            imageVector = Icons.Outlined.ContentCopy,
            contentDescription = null,
            modifier = Modifier.size(16.dp),
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(text = stringResource(R.string.action_copy_ai_prompt))
    }
    GuideCodeBox(
        title = "Package via Terminal",
        code = "zip -r my_scene.iwall manifest.json images/ shaders/ fonts/ audio/",
    )
}

@Composable
private fun GuideJsonTab(onCopyJson: () -> Unit) {
    GuideCodeBox(
        title = "Aurora Lab v2 Starter manifest.json",
        code = IwallDocumentation.STARTER_MANIFEST_JSON,
    )
    OutlinedButton(
        onClick = onCopyJson,
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .testTag("guide_copy_json_button"),
        shape = RoundedCornerShape(14.dp),
    ) {
        Icon(
            imageVector = Icons.Outlined.ContentCopy,
            contentDescription = null,
            modifier = Modifier.size(16.dp),
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(text = stringResource(R.string.action_copy_json))
    }
}

@Composable
private fun GuideInfoCard(title: String, body: String) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = body,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.90f),
                lineHeight = 19.sp,
            )
        }
    }
}

@Composable
private fun GuideCodeBox(title: String, code: String) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.background.copy(alpha = 0.85f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
            )
            Text(
                text = code,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                lineHeight = 16.sp,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.92f),
                modifier = Modifier.horizontalScroll(rememberScrollState()),
            )
        }
    }
}
