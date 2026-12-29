package com.example

import android.app.WallpaperManager
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.FileProvider
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.filled.Wallpaper
import androidx.compose.material.icons.outlined.Collections
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.ZoomIn
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.ui.BoardTextDialog
import com.example.ui.CitySyncDialog
import com.example.ui.IwallGuideSheet
import com.example.ui.WallpaperPickerSheet
import com.example.ui.WallpaperStudioSheet
import com.example.ui.theme.StudyGlowTheme
import com.example.wallpaper.CafeLampSchedule
import com.example.wallpaper.CafeWeatherRepository
import com.example.wallpaper.IwallExportTarget
import com.example.wallpaper.IwallImportResult
import com.example.wallpaper.IwallPackManager
import com.example.wallpaper.StudyLiveWallpaperService
import com.example.wallpaper.WallpaperPreferences
import com.example.wallpaper.WallpaperPreviewView
import com.example.wallpaper.WallpaperScene
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private lateinit var preferences: WallpaperPreferences
    private lateinit var weatherRepo: CafeWeatherRepository
    private lateinit var packManager: IwallPackManager
    private val pendingImportUri = MutableStateFlow<Uri?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }
        preferences = WallpaperPreferences(this)
        weatherRepo = CafeWeatherRepository(this)
        packManager = IwallPackManager(this)
        captureIncomingIwallIntent(intent)

        setContent {
            StudyGlowTheme {
                StudyGlowScreen(
                    preferences = preferences,
                    weatherRepo = weatherRepo,
                    packManager = packManager,
                    pendingImportUri = pendingImportUri,
                    onApplyLiveWallpaper = { launchLiveWallpaperPicker() },
                    onShareFile = { file, mimeType, chooserTitle ->
                        shareCacheFile(file, mimeType, chooserTitle)
                    },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        captureIncomingIwallIntent(intent)
    }

    private fun captureIncomingIwallIntent(incoming: Intent?) {
        if (incoming?.action == Intent.ACTION_VIEW || incoming?.action == Intent.ACTION_SEND) {
            @Suppress("DEPRECATION")
            val shared = incoming.getParcelableExtra<android.net.Uri>(Intent.EXTRA_STREAM)
            (incoming.data ?: shared)?.let { uri ->
                pendingImportUri.value = uri
            }
        }
    }

    private fun shareCacheFile(file: java.io.File, mimeType: String, title: String) {
        try {
            val uri = FileProvider.getUriForFile(this, "${packageName}.fileprovider", file)
            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                type = mimeType
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(sendIntent, title))
        } catch (_: Throwable) {
            Toast.makeText(this, getString(R.string.msg_share_failed), Toast.LENGTH_SHORT).show()
        }
    }

    override fun onDestroy() {
        weatherRepo.release()
        preferences.release()
        super.onDestroy()
    }

    private fun launchLiveWallpaperPicker() {
        val component = ComponentName(this, StudyLiveWallpaperService::class.java)
        val intent = Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER).apply {
            putExtra(WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT, component)
        }
        try {
            startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            try {
                startActivity(Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER))
            } catch (_: Throwable) {
                Toast.makeText(
                    this,
                    getString(R.string.wallpaper_not_supported),
                    Toast.LENGTH_SHORT,
                ).show()
            }
        }
    }
}

@Composable
private fun StudyGlowScreen(
    preferences: WallpaperPreferences,
    weatherRepo: CafeWeatherRepository,
    packManager: IwallPackManager,
    pendingImportUri: MutableStateFlow<Uri?>,
    onApplyLiveWallpaper: () -> Unit,
    onShareFile: (java.io.File, String, String) -> Unit,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val config by preferences.configFlow.collectAsState()
    val cachedWeather by weatherRepo.weatherFlow.collectAsState()
    val detectedLauncherPages by preferences.detectedPageCount.collectAsState()
    val customPacks by packManager.packsFlow.collectAsState()
    val incomingUri by pendingImportUri.collectAsState()

    val isCafe = config.selectedScene == WallpaperScene.RAINY_CAFE
    val isCustom = config.selectedScene == WallpaperScene.CUSTOM_IWALL
    val effectiveLampOn = CafeLampSchedule.resolveEffectiveLampOn(config)

    var showStudioSheet by remember { mutableStateOf(false) }
    var showPickerSheet by remember { mutableStateOf(false) }
    var showGuideSheet by remember { mutableStateOf(false) }
    var showBoardDialog by remember { mutableStateOf(false) }
    var showCityPromptDialog by remember {
        mutableStateOf(
            config.selectedScene == WallpaperScene.RAINY_CAFE && !config.hasCafeLocation,
        )
    }
    var pendingExportTarget by remember { mutableStateOf<IwallExportTarget?>(null) }
    var hasGyroSensor by remember { mutableStateOf(true) }
    var previewPageIndex by remember { mutableFloatStateOf(0f) }
    var previewRef by remember { mutableStateOf<WallpaperPreviewView?>(null) }

    fun activeExportTarget(): IwallExportTarget = when (config.selectedScene) {
        WallpaperScene.RAINY_CAFE -> IwallExportTarget.RainyCafe
        WallpaperScene.CUSTOM_IWALL -> {
            val pack = packManager.findPack(config.customPackId)
            if (pack != null) IwallExportTarget.CustomPack(pack) else IwallExportTarget.StudyDepth
        }
        WallpaperScene.STUDY_DEPTH -> IwallExportTarget.StudyDepth
    }

    fun handleImportUri(uri: Uri) {
        scope.launch {
            when (val result = packManager.importFromUri(uri)) {
                is IwallImportResult.Success -> {
                    previewRef?.renderer?.reloadCustomPackIfMatching(result.pack.id)
                    preferences.setCustomPack(
                        packId = result.pack.id,
                        initialLampOn = result.pack.manifest.defaults.lampOn,
                    )
                    Toast.makeText(
                        context,
                        context.getString(R.string.msg_iwall_imported, result.pack.manifest.name),
                        Toast.LENGTH_LONG,
                    ).show()
                }
                is IwallImportResult.Error -> {
                    Toast.makeText(context, result.message, Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    val installAuroraDemo: () -> Unit = {
        scope.launch {
            when (val result = packManager.installAuroraLabDemo()) {
                is IwallImportResult.Success -> {
                    previewRef?.renderer?.reloadCustomPackIfMatching(result.pack.id)
                    preferences.setCustomPack(
                        packId = result.pack.id,
                        initialLampOn = result.pack.manifest.defaults.lampOn,
                    )
                    showPickerSheet = false
                    Toast.makeText(
                        context,
                        context.getString(R.string.msg_aurora_installed, result.pack.manifest.name),
                        Toast.LENGTH_LONG,
                    ).show()
                }
                is IwallImportResult.Error -> {
                    Toast.makeText(context, result.message, Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            handleImportUri(uri)
        }
    }

    val exportIwallLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/octet-stream"),
    ) { uri ->
        val target = pendingExportTarget
        pendingExportTarget = null
        if (uri != null && target != null) {
            scope.launch {
                val res = packManager.exportToUri(target, uri)
                val msg = if (res.isSuccess) {
                    context.getString(R.string.msg_iwall_exported)
                } else {
                    res.exceptionOrNull()?.message ?: context.getString(R.string.msg_export_failed)
                }
                Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
            }
        }
    }

    val exportGuideLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/markdown"),
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val res = packManager.writeDocToUri(uri)
                val msg = if (res.isSuccess) {
                    context.getString(R.string.msg_iwall_guide_exported)
                } else {
                    res.exceptionOrNull()?.message ?: context.getString(R.string.msg_export_failed)
                }
                Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
            }
        }
    }

    val launchImportPicker = {
        importLauncher.launch(arrayOf("application/zip", "application/octet-stream", "application/x-iwall", "*/*"))
    }

    val launchExportTarget: (IwallExportTarget) -> Unit = { target ->
        pendingExportTarget = target
        exportIwallLauncher.launch(target.suggestedFileName)
    }

    val launchShareTarget: (IwallExportTarget) -> Unit = { target ->
        scope.launch {
            val res = packManager.exportToShareFile(target)
            res.onSuccess { file ->
                onShareFile(file, "application/octet-stream", context.getString(R.string.action_share_iwall))
            }.onFailure { err ->
                Toast.makeText(
                    context,
                    err.message ?: context.getString(R.string.msg_share_failed),
                    Toast.LENGTH_LONG,
                ).show()
            }
        }
    }

    LaunchedEffect(incomingUri) {
        val uri = incomingUri ?: return@LaunchedEffect
        pendingImportUri.value = null
        handleImportUri(uri)
    }

    DisposableEffect(lifecycleOwner, previewRef) {
        val view = previewRef
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    view?.resumeRendering()
                    if (config.selectedScene == WallpaperScene.RAINY_CAFE && config.hasCafeLocation) {
                        scope.launch {
                            weatherRepo.refreshWeatherIfNeeded(
                                cityName = config.cafeCityName,
                                latitude = config.cafeLatitude,
                                longitude = config.cafeLongitude,
                                force = false,
                            )
                        }
                    }
                }
                Lifecycle.Event.ON_PAUSE -> view?.pauseRendering()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            view?.resumeRendering()
        }
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            view?.pauseRendering()
        }
    }

    LaunchedEffect(config, previewRef) {
        previewRef?.updateConfig(config)
    }

    LaunchedEffect(cachedWeather, previewRef) {
        previewRef?.updateWeather(cachedWeather)
    }

    LaunchedEffect(previewPageIndex, previewRef) {
        previewRef?.setPreviewPageIndex(previewPageIndex)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        AndroidView(
            modifier = Modifier
                .fillMaxSize()
                .testTag("wallpaper_preview_surface"),
            factory = { ctx ->
                WallpaperPreviewView(
                    context = ctx,
                    initialConfig = config,
                    initialWeather = cachedWeather,
                    interactive = true,
                    onLampToggled = { isOn ->
                        when (preferences.readConfig().selectedScene) {
                            WallpaperScene.RAINY_CAFE -> preferences.setCafeLampManual(isOn)
                            WallpaperScene.CUSTOM_IWALL -> preferences.setCustomLampOn(isOn)
                            WallpaperScene.STUDY_DEPTH -> preferences.setLampOn(isOn)
                        }
                    },
                    onBoardTapped = { showBoardDialog = true },
                    onClockDragged = { xFrac, yFrac ->
                        preferences.setCafeClockPosition(xFrac, yFrac)
                    },
                    onSensorStatusChanged = { available -> hasGyroSensor = available },
                ).also { view ->
                    previewRef = view
                    view.setPreviewPageIndex(previewPageIndex)
                    view.resumeRendering()
                }
            },
            update = { view ->
                view.updateConfig(config)
                view.updateWeather(cachedWeather)
                view.setPreviewPageIndex(previewPageIndex)
            },
        )

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(110.dp)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(Color(0x6603194D), Color.Transparent),
                    ),
                )
                .align(Alignment.TopCenter),
        )

        // Top floating status pill + quick picker & zoom triggers
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 16.dp, vertical = 10.dp)
                .align(Alignment.TopCenter),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val dotColor by animateColorAsState(
                targetValue = if (effectiveLampOn) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
                },
                animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                label = "lamp_dot_color",
            )

            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.44f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.16f)),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(dotColor),
                    )
                    Text(
                        text = stringResource(
                            if (effectiveLampOn) R.string.status_lamp_on else R.string.status_lamp_off,
                        ),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "·",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = stringResource(
                            if (hasGyroSensor) R.string.sensor_live else R.string.sensor_fallback,
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.56f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .clip(CircleShape)
                        .clickable { showPickerSheet = true }
                        .testTag("open_picker_button"),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Collections,
                            contentDescription = stringResource(R.string.cd_open_picker),
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = stringResource(R.string.action_wallpapers),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }

                if (!isCafe) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.44f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.16f)),
                    ) {
                        IconButton(
                            onClick = { previewRef?.testUnlockZoom() },
                            modifier = Modifier.testTag("test_zoom_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.ZoomIn,
                                contentDescription = stringResource(R.string.action_test_shake),
                                tint = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(21.dp),
                            )
                        }
                    }
                }
            }
        }

        // Bottom hint + floating action dock
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 520.dp)
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.34f),
            ) {
                Text(
                    text = stringResource(
                        when {
                            isCafe -> R.string.hint_cafe_interactions
                            isCustom -> R.string.hint_custom_interactions
                            else -> R.string.hint_tap_lamp
                        },
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.90f),
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                )
            }

            Surface(
                shape = RoundedCornerShape(26.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.62f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.18f)),
                tonalElevation = 6.dp,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.78f),
                        modifier = Modifier.size(50.dp),
                    ) {
                        IconButton(
                            onClick = { showStudioSheet = true },
                            modifier = Modifier
                                .fillMaxSize()
                                .testTag("open_studio_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Tune,
                                contentDescription = stringResource(R.string.cd_open_settings),
                                tint = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    }

                    val toggleBg by animateColorAsState(
                        targetValue = if (effectiveLampOn) {
                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.90f)
                        } else {
                            MaterialTheme.colorScheme.primary
                        },
                        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                        label = "toggle_bg",
                    )
                    val toggleFg by animateColorAsState(
                        targetValue = if (effectiveLampOn) {
                            MaterialTheme.colorScheme.onSurface
                        } else {
                            MaterialTheme.colorScheme.onPrimary
                        },
                        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                        label = "toggle_fg",
                    )

                    Button(
                        onClick = {
                            val view = previewRef
                            if (view != null) {
                                view.toggleLampFromUi()
                            } else when (config.selectedScene) {
                                WallpaperScene.RAINY_CAFE -> preferences.setCafeLampManual(!effectiveLampOn)
                                WallpaperScene.CUSTOM_IWALL -> preferences.setCustomLampOn(!effectiveLampOn)
                                WallpaperScene.STUDY_DEPTH -> preferences.setLampOn(!effectiveLampOn)
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp)
                            .testTag("toggle_lamp_button"),
                        shape = RoundedCornerShape(18.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = toggleBg,
                            contentColor = toggleFg,
                        ),
                        contentPadding = PaddingValues(horizontal = 14.dp),
                    ) {
                        Icon(
                            imageVector = if (effectiveLampOn) Icons.Filled.Lightbulb else Icons.Outlined.Lightbulb,
                            contentDescription = stringResource(R.string.cd_lamp_toggle),
                            tint = if (effectiveLampOn) MaterialTheme.colorScheme.primary else toggleFg,
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(
                                if (effectiveLampOn) R.string.action_turn_off else R.string.action_turn_on,
                            ),
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    Button(
                        onClick = { onApplyLiveWallpaper() },
                        modifier = Modifier
                            .weight(1.15f)
                            .height(50.dp)
                            .testTag("set_wallpaper_button"),
                        shape = RoundedCornerShape(18.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        ),
                        contentPadding = PaddingValues(horizontal = 14.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Wallpaper,
                            contentDescription = stringResource(R.string.cd_set_wallpaper),
                            modifier = Modifier.size(19.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.action_set_wallpaper),
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }

    if (showPickerSheet) {
        WallpaperPickerSheet(
            config = config,
            cachedWeather = cachedWeather,
            customPacks = customPacks,
            onSelectScene = { scene ->
                preferences.setSelectedScene(scene)
                if (scene == WallpaperScene.RAINY_CAFE) {
                    if (config.hasCafeLocation) {
                        scope.launch {
                            weatherRepo.refreshWeatherIfNeeded(
                                cityName = config.cafeCityName,
                                latitude = config.cafeLatitude,
                                longitude = config.cafeLongitude,
                                force = false,
                            )
                        }
                    } else {
                        showPickerSheet = false
                        showCityPromptDialog = true
                    }
                }
            },
            onSelectCustomPack = { pack ->
                preferences.setCustomPack(pack.id, pack.manifest.defaults.lampOn)
            },
            onImportIwall = { launchImportPicker() },
            onExportTarget = { target -> launchExportTarget(target) },
            onShareTarget = { target -> launchShareTarget(target) },
            onDeleteCustomPack = { pack ->
                val wasActive = config.selectedScene == WallpaperScene.CUSTOM_IWALL && config.customPackId == pack.id
                packManager.deletePack(pack.id)
                previewRef?.renderer?.reloadCustomPackIfMatching(pack.id)
                if (wasActive) {
                    preferences.setSelectedScene(WallpaperScene.STUDY_DEPTH)
                }
                Toast.makeText(
                    context,
                    context.getString(R.string.msg_iwall_deleted, pack.manifest.name),
                    Toast.LENGTH_SHORT,
                ).show()
            },
            onOpenGuide = {
                showPickerSheet = false
                showGuideSheet = true
            },
            onInstallAuroraDemo = installAuroraDemo,
            onApplyWallpaper = onApplyLiveWallpaper,
            onDismiss = { showPickerSheet = false },
        )
    }

    if (showStudioSheet) {
        WallpaperStudioSheet(
            config = config,
            detectedLauncherPages = detectedLauncherPages,
            previewPageIndex = previewPageIndex,
            onPreviewPageIndexChange = { previewPageIndex = it },
            onConfigChange = { transform -> preferences.update(transform) },
            onReset = {
                preferences.resetDefaults()
                previewRef?.motion?.recenterBaseline()
            },
            onApplyWallpaper = onApplyLiveWallpaper,
            onDismiss = {
                showStudioSheet = false
                previewPageIndex = 0f
            },
            cachedWeather = cachedWeather,
            weatherRepo = weatherRepo,
            onEditBoardClick = {
                showStudioSheet = false
                showBoardDialog = true
            },
            onRefreshWeatherNow = {
                if (config.hasCafeLocation) {
                    scope.launch {
                        weatherRepo.refreshWeatherIfNeeded(
                            cityName = config.cafeCityName,
                            latitude = config.cafeLatitude,
                            longitude = config.cafeLongitude,
                            force = true,
                        )
                    }
                }
            },
            onImportIwall = { launchImportPicker() },
            onExportActive = { launchExportTarget(activeExportTarget()) },
            onShareActive = { launchShareTarget(activeExportTarget()) },
            onOpenGuide = {
                showStudioSheet = false
                showGuideSheet = true
            },
            activeCustomPack = if (isCustom) customPacks.firstOrNull { it.id == config.customPackId } else null,
            customDiagnostics = if (isCustom) previewRef?.renderer?.customDiagnostics() ?: emptyList() else emptyList(),
        )
    }

    if (showGuideSheet) {
        IwallGuideSheet(
            onCopyText = { label, text ->
                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                clipboard?.setPrimaryClip(ClipData.newPlainText(label, text))
                Toast.makeText(context, context.getString(R.string.msg_copied), Toast.LENGTH_SHORT).show()
            },
            onExportTemplate = { launchExportTarget(IwallExportTarget.StarterTemplate) },
            onExportGuideMd = { exportGuideLauncher.launch("IWALL_FORMAT_GUIDE.md") },
            onInstallAuroraDemo = installAuroraDemo,
            onDismiss = { showGuideSheet = false },
        )
    }

    if (showBoardDialog) {
        BoardTextDialog(
            initialText = config.cafeBoardText,
            onSave = { updated ->
                preferences.setCafeBoardText(updated)
                showBoardDialog = false
            },
            onDismiss = { showBoardDialog = false },
        )
    }

    if (showCityPromptDialog) {
        CitySyncDialog(
            initialCityName = config.cafeCityName,
            weatherRepo = weatherRepo,
            onCitySelected = { result ->
                preferences.setCafeCity(result.name, result.latitude, result.longitude)
                showCityPromptDialog = false
                scope.launch {
                    weatherRepo.refreshWeatherIfNeeded(
                        cityName = result.name,
                        latitude = result.latitude,
                        longitude = result.longitude,
                        force = true,
                    )
                }
            },
            onDismiss = { showCityPromptDialog = false },
        )
    }
}
