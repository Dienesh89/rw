package com.example.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Wallpaper
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.FileUpload
import androidx.compose.material.icons.outlined.FolderZip
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.MenuBook
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Vibration
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.wallpaper.CachedCafeWeather
import com.example.wallpaper.CafeWeatherRepository
import com.example.wallpaper.ClockPageVisibility
import com.example.wallpaper.ClockStyle
import com.example.wallpaper.ClockVisibilityMode
import com.example.wallpaper.InstalledIwallPack
import com.example.wallpaper.WallpaperConfig
import com.example.wallpaper.WallpaperScene
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun WallpaperStudioSheet(
    config: WallpaperConfig,
    detectedLauncherPages: Int,
    previewPageIndex: Float,
    onPreviewPageIndexChange: (Float) -> Unit,
    onConfigChange: ((WallpaperConfig) -> WallpaperConfig) -> Unit,
    onReset: () -> Unit,
    onApplyWallpaper: () -> Unit,
    onDismiss: () -> Unit,
    cachedWeather: CachedCafeWeather = CachedCafeWeather(),
    weatherRepo: CafeWeatherRepository? = null,
    onEditBoardClick: () -> Unit = {},
    onRefreshWeatherNow: () -> Unit = {},
    onImportIwall: () -> Unit = {},
    onExportActive: () -> Unit = {},
    onShareActive: () -> Unit = {},
    onOpenGuide: () -> Unit = {},
    activeCustomPack: InstalledIwallPack? = null,
    customDiagnostics: List<String> = emptyList(),
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
        contentColor = MaterialTheme.colorScheme.onSurface,
        scrimColor = MaterialTheme.colorScheme.background.copy(alpha = 0.28f),
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = stringResource(R.string.sheet_title),
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(
                        onClick = {
                            onPreviewPageIndexChange(0f)
                            onReset()
                        },
                        modifier = Modifier.testTag("reset_defaults_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.RestartAlt,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(text = stringResource(R.string.action_reset))
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("close_sheet_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = stringResource(R.string.cd_close_settings),
                        )
                    }
                }
            }

            // Rainy Cafe Desk & Weather settings (shown only when Rainy Cafe Desk is selected)
            if (config.selectedScene == WallpaperScene.RAINY_CAFE && weatherRepo != null) {
                CafeStudioSections(
                    config = config,
                    cachedWeather = cachedWeather,
                    weatherRepo = weatherRepo,
                    onConfigChange = onConfigChange,
                    onEditBoardClick = onEditBoardClick,
                    onRefreshWeatherNow = onRefreshWeatherNow,
                )
            }

            // Dynamic .iwall v2 pack variables, stats, and diagnostics
            if (config.selectedScene == WallpaperScene.CUSTOM_IWALL && activeCustomPack != null) {
                CustomPackStudioSection(
                    pack = activeCustomPack,
                    diagnostics = customDiagnostics,
                )
            }

            // Clock Section
            StudioSectionCard(
                title = stringResource(R.string.section_clock),
                icon = Icons.Outlined.Schedule,
            ) {
                Text(
                    text = stringResource(R.string.label_clock_style),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val styles = listOf(
                        ClockStyle.CLASSIC to R.string.style_bold,
                        ClockStyle.STACKED to R.string.style_stacked,
                        ClockStyle.MINIMAL to R.string.style_slim,
                    )
                    styles.forEach { (style, labelRes) ->
                        val selected = config.clockStyle == style
                        StudioChip(
                            label = stringResource(labelRes),
                            selected = selected,
                            testTag = "clock_style_${style.id}",
                            modifier = Modifier.weight(1f),
                            onClick = { onConfigChange { it.copy(clockStyle = style) } },
                        )
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = stringResource(R.string.label_clock_visibility),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val modes = listOf(
                        ClockVisibilityMode.SCROLL_OUT to R.string.vis_scroll_out,
                        ClockVisibilityMode.LOCKSCREEN_ONLY to R.string.vis_lock_only,
                        ClockVisibilityMode.ALWAYS to R.string.vis_always,
                    )
                    modes.forEach { (mode, labelRes) ->
                        StudioChip(
                            label = stringResource(labelRes),
                            selected = config.clockVisibilityMode == mode,
                            testTag = "clock_vis_${mode.id}",
                            modifier = Modifier.weight(1f),
                            onClick = { onConfigChange { it.copy(clockVisibilityMode = mode) } },
                        )
                    }
                }
                AnimatedVisibility(
                    visible = config.clockVisibilityMode == ClockVisibilityMode.SCROLL_OUT,
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut(),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = stringResource(R.string.hint_home_scroll),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        PageVisibilitySelectorPanel(
                        config = config,
                        detectedLauncherPages = detectedLauncherPages,
                        onToggleLockscreen = {
                            val nextLock = !config.showClockOnLockscreen
                            onConfigChange { it.copy(showClockOnLockscreen = nextLock) }
                            onPreviewPageIndexChange(-1f)
                        },
                        onToggleHomePage = { page ->
                            onConfigChange { current ->
                                val nextPages = current.visibleClockPages.toMutableSet()
                                if (!nextPages.add(page)) {
                                    nextPages.remove(page)
                                }
                                current.copy(visibleClockPages = nextPages)
                            }
                            onPreviewPageIndexChange((page - 1).toFloat())
                        },
                        onSelectAll = {
                            onConfigChange { current ->
                                current.copy(
                                    showClockOnLockscreen = true,
                                    visibleClockPages = (1..current.homePageCount).toSet(),
                                )
                            }
                        },
                        onSelectNone = {
                            onConfigChange { current ->
                                current.copy(
                                    showClockOnLockscreen = false,
                                    visibleClockPages = emptySet(),
                                )
                            }
                        },
                        onPageCountChange = { nextCount ->
                            val clamped = nextCount.coerceIn(
                                ClockPageVisibility.MIN_HOME_PAGES,
                                ClockPageVisibility.MAX_HOME_PAGES,
                            )
                            onConfigChange { current ->
                                current.copy(
                                    homePageCount = clamped,
                                    visibleClockPages = current.visibleClockPages.filter { it in 1..clamped }.toSet(),
                                )
                            }
                            if (previewPageIndex > (clamped - 1).toFloat()) {
                                onPreviewPageIndexChange((clamped - 1).toFloat())
                            }
                        },
                    )
                    }
                }

                Spacer(modifier = Modifier.height(4.dp))
                StudioSwitchRow(
                    label = stringResource(R.string.label_use_24h),
                    checked = config.use24Hour,
                    testTag = "toggle_24h",
                    onCheckedChange = { checked -> onConfigChange { it.copy(use24Hour = checked) } },
                )
                StudioSwitchRow(
                    label = stringResource(R.string.label_show_date),
                    checked = config.showDate,
                    testTag = "toggle_date",
                    onCheckedChange = { checked -> onConfigChange { it.copy(showDate = checked) } },
                )
                if (config.selectedScene == WallpaperScene.RAINY_CAFE) {
                    Text(
                        text = stringResource(R.string.hint_drag_clock),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.9f),
                    )
                    StudioSliderRow(
                        label = stringResource(R.string.label_clock_position),
                        valueText = "${(((config.cafeClockYFraction - WallpaperConfig.MIN_CAFE_CLOCK_Y) / (WallpaperConfig.MAX_CAFE_CLOCK_Y - WallpaperConfig.MIN_CAFE_CLOCK_Y)) * 100f).roundToInt()}%",
                        value = config.cafeClockYFraction,
                        range = WallpaperConfig.MIN_CAFE_CLOCK_Y..WallpaperConfig.MAX_CAFE_CLOCK_Y,
                        testTag = "slider_clock_height",
                        onValueChange = { v -> onConfigChange { it.copy(cafeClockYFraction = v) } },
                    )
                } else {
                    StudioSliderRow(
                        label = stringResource(R.string.label_clock_position),
                        valueText = "${(((config.clockHeightFraction - 0.22f) / 0.14f) * 100f).roundToInt()}%",
                        value = config.clockHeightFraction,
                        range = 0.22f..0.36f,
                        testTag = "slider_clock_height",
                        onValueChange = { v -> onConfigChange { it.copy(clockHeightFraction = v) } },
                    )
                }
                StudioSliderRow(
                    label = stringResource(R.string.label_clock_scale),
                    valueText = "${(config.clockScale * 100f).roundToInt()}%",
                    value = config.clockScale,
                    range = 0.75f..1.25f,
                    testTag = "slider_clock_scale",
                    onValueChange = { v -> onConfigChange { it.copy(clockScale = v) } },
                )
                val maxPreviewIdx = (config.homePageCount - 1).coerceAtLeast(1).toFloat()
                val previewLabel = when {
                    previewPageIndex < -0.5f -> stringResource(R.string.label_preview_lock)
                    abs(previewPageIndex - previewPageIndex.roundToInt()) < 0.08f -> stringResource(
                        R.string.label_preview_page_num,
                        previewPageIndex.roundToInt() + 1,
                    )
                    else -> {
                        val low = floor(previewPageIndex.coerceAtLeast(0f)).toInt() + 1
                        stringResource(R.string.label_preview_page_between, low, low + 1)
                    }
                }
                StudioSliderRow(
                    label = stringResource(R.string.label_preview_scroll),
                    valueText = previewLabel,
                    value = previewPageIndex.coerceIn(0f, maxPreviewIdx),
                    range = 0f..maxPreviewIdx,
                    testTag = "slider_preview_page",
                    onValueChange = onPreviewPageIndexChange,
                )
            }

            // Lighting Section
            StudioSectionCard(
                title = stringResource(R.string.section_lighting),
                icon = Icons.Outlined.AutoAwesome,
            ) {
                StudioSliderRow(
                    label = stringResource(R.string.label_flicker),
                    valueText = "${(config.flickerIntensity * 100f).roundToInt()}%",
                    value = config.flickerIntensity,
                    range = 0f..1f,
                    testTag = "slider_flicker",
                    onValueChange = { v -> onConfigChange { it.copy(flickerIntensity = v) } },
                )
                StudioSwitchRow(
                    label = stringResource(R.string.label_dust_motes),
                    checked = config.dustMotesEnabled,
                    testTag = "toggle_dust_motes",
                    onCheckedChange = { checked -> onConfigChange { it.copy(dustMotesEnabled = checked) } },
                )
                StudioSwitchRow(
                    label = stringResource(R.string.label_switch_sound),
                    checked = config.switchSoundEnabled,
                    testTag = "toggle_switch_sound",
                    onCheckedChange = { checked -> onConfigChange { it.copy(switchSoundEnabled = checked) } },
                )
                StudioSwitchRow(
                    label = stringResource(R.string.label_shake_toggle),
                    subtitle = stringResource(R.string.hint_shake_toggle),
                    checked = config.shakeToToggleEnabled,
                    testTag = "toggle_shake_lamp",
                    onCheckedChange = { checked -> onConfigChange { it.copy(shakeToToggleEnabled = checked) } },
                )
            }

            // Gyro, Scroll & Unlock Section
            StudioSectionCard(
                title = stringResource(R.string.section_motion),
                icon = Icons.Outlined.Vibration,
            ) {
                StudioSwitchRow(
                    label = stringResource(R.string.label_unlock_zoom),
                    checked = config.unlockZoomEnabled,
                    testTag = "toggle_unlock_zoom",
                    onCheckedChange = { checked -> onConfigChange { it.copy(unlockZoomEnabled = checked) } },
                )
                StudioSliderRow(
                    label = stringResource(R.string.label_parallax_depth),
                    valueText = "${(config.parallaxDepth * 100f).roundToInt()}%",
                    value = config.parallaxDepth,
                    range = 0f..1f,
                    testTag = "slider_parallax_depth",
                    onValueChange = { v -> onConfigChange { it.copy(parallaxDepth = v) } },
                )
                StudioSliderRow(
                    label = stringResource(R.string.label_shake_response),
                    valueText = "${(config.shakeBounce * 100f).roundToInt()}%",
                    value = config.shakeBounce,
                    range = 0f..1f,
                    testTag = "slider_shake_bounce",
                    onValueChange = { v -> onConfigChange { it.copy(shakeBounce = v) } },
                )
            }

            // Import & Export (.iwall) Section
            StudioSectionCard(
                title = stringResource(R.string.action_import_export_card),
                icon = Icons.Outlined.FolderZip,
            ) {
                Text(
                    text = stringResource(R.string.label_import_export_desc),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = onImportIwall,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("studio_import_iwall_button"),
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.FileUpload,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.action_import_iwall),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    OutlinedButton(
                        onClick = onOpenGuide,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("studio_open_guide_button"),
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.MenuBook,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.action_iwall_guide),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = onExportActive,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("studio_export_active_button"),
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.FileDownload,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.label_export_active),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    OutlinedButton(
                        onClick = onShareActive,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("studio_share_active_button"),
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Share,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.label_share_active),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            Button(
                onClick = {
                    onDismiss()
                    onApplyWallpaper()
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .testTag("sheet_apply_wallpaper_button"),
                shape = RoundedCornerShape(18.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                ),
            ) {
                Icon(
                    imageVector = Icons.Filled.Wallpaper,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = stringResource(R.string.label_apply_live),
                    style = MaterialTheme.typography.titleMedium,
                )
            }
        }
    }
}

@Composable
private fun StudioChip(
    label: String,
    selected: Boolean,
    testTag: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        modifier = modifier.testTag(testTag),
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = MaterialTheme.colorScheme.primary,
            selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
            labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
        ),
        border = FilterChipDefaults.filterChipBorder(
            enabled = true,
            selected = selected,
            borderColor = MaterialTheme.colorScheme.outlineVariant,
            selectedBorderColor = MaterialTheme.colorScheme.primary,
        ),
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PageVisibilitySelectorPanel(
    config: WallpaperConfig,
    detectedLauncherPages: Int,
    onToggleLockscreen: () -> Unit,
    onToggleHomePage: (Int) -> Unit,
    onSelectAll: () -> Unit,
    onSelectNone: () -> Unit,
    onPageCountChange: (Int) -> Unit,
) {
    val lockLabel = stringResource(R.string.label_page_lock)
    val selectedParts = buildList {
        if (config.showClockOnLockscreen) add(lockLabel)
        config.visibleClockPages.sorted().forEach { page ->
            add("P$page")
        }
    }
    val summaryText = if (selectedParts.isEmpty()) {
        stringResource(R.string.label_summary_hidden)
    } else {
        stringResource(R.string.label_summary_shown, selectedParts.joinToString(", "))
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.65f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.label_select_pages),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = summaryText,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (selectedParts.isEmpty()) {
                            MaterialTheme.colorScheme.tertiary
                        } else {
                            MaterialTheme.colorScheme.primary
                        },
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(
                        onClick = onSelectAll,
                        modifier = Modifier.testTag("pages_select_all_button"),
                    ) {
                        Text(
                            text = stringResource(R.string.label_all_pages),
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                    TextButton(
                        onClick = onSelectNone,
                        modifier = Modifier.testTag("pages_select_none_button"),
                    ) {
                        Text(
                            text = stringResource(R.string.label_clear_pages),
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                }
            }

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                FilterChip(
                    selected = config.showClockOnLockscreen,
                    onClick = onToggleLockscreen,
                    label = {
                        Text(
                            text = stringResource(R.string.label_page_lock),
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = if (config.showClockOnLockscreen) {
                                Icons.Filled.Lock
                            } else {
                                Icons.Outlined.LockOpen
                            },
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                    },
                    modifier = Modifier.testTag("page_chip_lock"),
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.primary,
                        selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                        selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimary,
                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                        labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        iconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    ),
                    border = FilterChipDefaults.filterChipBorder(
                        enabled = true,
                        selected = config.showClockOnLockscreen,
                        borderColor = MaterialTheme.colorScheme.outlineVariant,
                        selectedBorderColor = MaterialTheme.colorScheme.primary,
                    ),
                )

                for (page in 1..config.homePageCount) {
                    val isSelected = page in config.visibleClockPages
                    FilterChip(
                        selected = isSelected,
                        onClick = { onToggleHomePage(page) },
                        label = {
                            Text(
                                text = stringResource(R.string.label_page_short, page),
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 1,
                            )
                        },
                        leadingIcon = if (isSelected) {
                            {
                                Icon(
                                    imageVector = Icons.Filled.Check,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        } else {
                            null
                        },
                        modifier = Modifier.testTag("page_chip_$page"),
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primary,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                            selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimary,
                            containerColor = MaterialTheme.colorScheme.surfaceVariant,
                            labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        ),
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = true,
                            selected = isSelected,
                            borderColor = MaterialTheme.colorScheme.outlineVariant,
                            selectedBorderColor = MaterialTheme.colorScheme.primary,
                        ),
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.label_home_pages_count, config.homePageCount),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (detectedLauncherPages >= ClockPageVisibility.MIN_HOME_PAGES) {
                        Text(
                            text = stringResource(R.string.label_detected_pages, detectedLauncherPages),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.9f),
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = { onPageCountChange(config.homePageCount - 1) },
                        enabled = config.homePageCount > ClockPageVisibility.MIN_HOME_PAGES,
                        modifier = Modifier.testTag("pages_count_minus_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Remove,
                            contentDescription = stringResource(R.string.cd_decrease_pages),
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    Text(
                        text = config.homePageCount.toString(),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(horizontal = 4.dp),
                    )
                    IconButton(
                        onClick = { onPageCountChange(config.homePageCount + 1) },
                        enabled = config.homePageCount < ClockPageVisibility.MAX_HOME_PAGES,
                        modifier = Modifier.testTag("pages_count_plus_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Add,
                            contentDescription = stringResource(R.string.cd_increase_pages),
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StudioSectionCard(
    title: String,
    icon: ImageVector,
    content: @Composable () -> Unit,
) {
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
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(bottom = 2.dp),
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = title.uppercase(),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            content()
        }
    }
}

@Composable
private fun StudioSwitchRow(
    label: String,
    checked: Boolean,
    testTag: String,
    subtitle: String? = null,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag),
            colors = SwitchDefaults.colors(
                checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                checkedTrackColor = MaterialTheme.colorScheme.primary,
                uncheckedThumbColor = MaterialTheme.colorScheme.onSurfaceVariant,
                uncheckedTrackColor = MaterialTheme.colorScheme.surface,
            ),
        )
    }
}

@Composable
private fun StudioSliderRow(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    testTag: String,
    onValueChange: (Float) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = valueText,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = range,
            modifier = Modifier
                .fillMaxWidth()
                .testTag(testTag),
            colors = SliderDefaults.colors(
                thumbColor = MaterialTheme.colorScheme.primary,
                activeTrackColor = MaterialTheme.colorScheme.primary,
                inactiveTrackColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f),
            ),
        )
    }
}
