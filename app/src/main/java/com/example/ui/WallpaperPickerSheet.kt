package com.example.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Wallpaper
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.FileUpload
import androidx.compose.material.icons.outlined.MenuBook
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.R
import com.example.wallpaper.CachedCafeWeather
import com.example.wallpaper.InstalledIwallPack
import com.example.wallpaper.IwallExportTarget
import com.example.wallpaper.WallpaperConfig
import com.example.wallpaper.WallpaperPreviewView
import com.example.wallpaper.WallpaperScene

/**
 * Live wallpaper picker sheet showing real-time animated previews for built-in scenes
 * plus imported custom `.iwall` packs, along with Import, Export, Share, Delete, and Guide actions.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WallpaperPickerSheet(
    config: WallpaperConfig,
    cachedWeather: CachedCafeWeather,
    customPacks: List<InstalledIwallPack>,
    onSelectScene: (WallpaperScene) -> Unit,
    onSelectCustomPack: (InstalledIwallPack) -> Unit,
    onImportIwall: () -> Unit,
    onExportTarget: (IwallExportTarget) -> Unit,
    onShareTarget: (IwallExportTarget) -> Unit,
    onDeleteCustomPack: (InstalledIwallPack) -> Unit,
    onOpenGuide: () -> Unit,
    onInstallAuroraDemo: () -> Unit = {},
    onApplyWallpaper: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var packPendingDelete by remember { mutableStateOf<InstalledIwallPack?>(null) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
        contentColor = MaterialTheme.colorScheme.onSurface,
        scrimColor = MaterialTheme.colorScheme.background.copy(alpha = 0.36f),
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 22.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.picker_title),
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = stringResource(R.string.picker_subtitle),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("close_picker_button"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = stringResource(R.string.cd_close_settings),
                    )
                }
            }

            // Quick .iwall Import + Guide bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    onClick = onImportIwall,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("picker_import_iwall_button"),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.FileUpload,
                        contentDescription = stringResource(R.string.cd_import_iwall),
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp),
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
                        .testTag("picker_open_guide_button"),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.MenuBook,
                        contentDescription = stringResource(R.string.cd_open_guide),
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.action_iwall_guide),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            OutlinedButton(
                onClick = onInstallAuroraDemo,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("picker_try_aurora_demo_button"),
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.6f)),
            ) {
                Icon(
                    imageVector = Icons.Outlined.AutoAwesome,
                    contentDescription = stringResource(R.string.cd_install_aurora_demo),
                    tint = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.action_try_aurora_demo),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            // Built-in scenes
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    LiveWallpaperPreviewCard(
                        title = stringResource(R.string.scene_study_title),
                        subtitle = stringResource(R.string.scene_study_desc),
                        scene = WallpaperScene.STUDY_DEPTH,
                        customPackId = null,
                        selected = config.selectedScene == WallpaperScene.STUDY_DEPTH,
                        config = config,
                        cachedWeather = cachedWeather,
                        testTag = "picker_card_study_depth",
                        onClick = { onSelectScene(WallpaperScene.STUDY_DEPTH) },
                    )
                    SceneActionRow(
                        onExport = { onExportTarget(IwallExportTarget.StudyDepth) },
                        onShare = { onShareTarget(IwallExportTarget.StudyDepth) },
                        onDelete = null,
                        exportTag = "export_study_depth",
                        shareTag = "share_study_depth",
                    )
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    LiveWallpaperPreviewCard(
                        title = stringResource(R.string.scene_cafe_title),
                        subtitle = stringResource(R.string.scene_cafe_desc),
                        scene = WallpaperScene.RAINY_CAFE,
                        customPackId = null,
                        selected = config.selectedScene == WallpaperScene.RAINY_CAFE,
                        config = config,
                        cachedWeather = cachedWeather,
                        testTag = "picker_card_rainy_cafe",
                        onClick = { onSelectScene(WallpaperScene.RAINY_CAFE) },
                    )
                    SceneActionRow(
                        onExport = { onExportTarget(IwallExportTarget.RainyCafe) },
                        onShare = { onShareTarget(IwallExportTarget.RainyCafe) },
                        onDelete = null,
                        exportTag = "export_rainy_cafe",
                        shareTag = "share_rainy_cafe",
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            // Custom .iwall Packs section
            Text(
                text = stringResource(R.string.section_custom_packs).uppercase(),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
            )

            if (customPacks.isEmpty()) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.hint_custom_packs_empty),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            } else {
                val rows = customPacks.chunked(2)
                rows.forEach { rowPacks ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        rowPacks.forEach { pack ->
                            val isSelected = config.selectedScene == WallpaperScene.CUSTOM_IWALL &&
                                config.customPackId == pack.id
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                LiveWallpaperPreviewCard(
                                    title = pack.manifest.name,
                                    subtitle = stringResource(R.string.label_custom_pack_by, pack.manifest.author),
                                    scene = WallpaperScene.CUSTOM_IWALL,
                                    customPackId = pack.id,
                                    selected = isSelected,
                                    config = config,
                                    cachedWeather = cachedWeather,
                                    testTag = "picker_card_custom_${pack.id}",
                                    isV2Pack = pack.manifest.isV2,
                                    onClick = { onSelectCustomPack(pack) },
                                )
                                SceneActionRow(
                                    onExport = { onExportTarget(IwallExportTarget.CustomPack(pack)) },
                                    onShare = { onShareTarget(IwallExportTarget.CustomPack(pack)) },
                                    onDelete = { packPendingDelete = pack },
                                    exportTag = "export_custom_${pack.id}",
                                    shareTag = "share_custom_${pack.id}",
                                    deleteTag = "delete_custom_${pack.id}",
                                )
                            }
                        }
                        if (rowPacks.size == 1) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }

            Button(
                onClick = {
                    onDismiss()
                    onApplyWallpaper()
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("picker_apply_button"),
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
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.label_apply_live),
                    style = MaterialTheme.typography.titleMedium,
                )
            }
        }
    }

    val deleteTarget = packPendingDelete
    if (deleteTarget != null) {
        AlertDialog(
            onDismissRequest = { packPendingDelete = null },
            title = { Text(text = stringResource(R.string.confirm_delete_title)) },
            text = { Text(text = stringResource(R.string.confirm_delete_body, deleteTarget.manifest.name)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteCustomPack(deleteTarget)
                        packPendingDelete = null
                    },
                    modifier = Modifier.testTag("confirm_delete_pack_button"),
                ) {
                    Text(
                        text = stringResource(R.string.action_delete_pack),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { packPendingDelete = null }) {
                    Text(text = stringResource(R.string.action_cancel))
                }
            },
        )
    }
}

@Composable
private fun SceneActionRow(
    onExport: () -> Unit,
    onShare: () -> Unit,
    onDelete: (() -> Unit)?,
    exportTag: String,
    shareTag: String,
    deleteTag: String = "",
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(
            onClick = onExport,
            modifier = Modifier.testTag(exportTag),
        ) {
            Icon(
                imageVector = Icons.Outlined.FileDownload,
                contentDescription = stringResource(R.string.cd_export_iwall),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(19.dp),
            )
        }
        IconButton(
            onClick = onShare,
            modifier = Modifier.testTag(shareTag),
        ) {
            Icon(
                imageVector = Icons.Outlined.Share,
                contentDescription = stringResource(R.string.cd_share_iwall),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
        }
        if (onDelete != null) {
            IconButton(
                onClick = onDelete,
                modifier = Modifier.testTag(deleteTag),
            ) {
                Icon(
                    imageVector = Icons.Outlined.DeleteOutline,
                    contentDescription = stringResource(R.string.cd_delete_pack),
                    tint = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.size(19.dp),
                )
            }
        }
    }
}

@Composable
private fun LiveWallpaperPreviewCard(
    title: String,
    subtitle: String,
    scene: WallpaperScene,
    customPackId: String?,
    selected: Boolean,
    config: WallpaperConfig,
    cachedWeather: CachedCafeWeather,
    testTag: String,
    modifier: Modifier = Modifier,
    isV2Pack: Boolean = false,
    onClick: () -> Unit,
) {
    var viewRef by remember { mutableStateOf<WallpaperPreviewView?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            viewRef?.pauseRendering()
        }
    }
    LaunchedEffect(config, cachedWeather, viewRef) {
        viewRef?.updateConfig(config)
        viewRef?.updateWeather(cachedWeather)
    }

    Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(
            width = if (selected) 2.5.dp else 1.dp,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
        ),
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .clickable(onClick = onClick)
            .testTag(testTag),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(0.54f),
        ) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    WallpaperPreviewView(
                        context = ctx,
                        initialConfig = config,
                        overrideScene = scene,
                        overrideCustomPackId = customPackId,
                        initialWeather = cachedWeather,
                        interactive = false,
                    ).also { preview ->
                        viewRef = preview
                        preview.resumeRendering()
                    }
                },
                update = { preview ->
                    preview.updateConfig(config)
                    preview.updateWeather(cachedWeather)
                },
            )

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(92.dp)
                    .align(Alignment.BottomCenter)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color.Transparent, Color(0xD8040B1A)),
                        ),
                    ),
            )

            if (isV2Pack) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = Color(0xBB08142E),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.7f)),
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(10.dp),
                ) {
                    Text(
                        text = stringResource(R.string.badge_iwall_v2),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                    )
                }
            }

            if (selected) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(10.dp)
                        .size(28.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Filled.Check,
                            contentDescription = stringResource(R.string.cd_selected_wallpaper),
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.BottomStart)
                    .padding(horizontal = 12.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = Color(0xCCDDE8FF),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
