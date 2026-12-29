package com.example.wallpaper

import android.app.KeyguardManager
import android.app.WallpaperManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.service.wallpaper.WallpaperService
import android.view.Choreographer
import android.view.MotionEvent
import android.view.SurfaceHolder
import com.example.BoardEditActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * Native Android Live Wallpaper service for StudyGlow.
 * Reused seamlessly for both "StudyGlow Depth" and "Rainy Cafe Desk":
 * - Clean gyro parallax with zero ghosting & zero bare edges
 * - Smooth unlock & app-return zoom animation (StudyGlow Depth)
 * - Home screen scroll smoothly slides the depth clock out of view behind app icons
 * - Multi-path lamp toggle + battery/charging reactions + Open-Meteo weather (off draw loop!)
 * - Rainy Cafe: auto 6PM/6AM schedule with manual override, wipeable glass fog/frost, tap board dialog
 */
class StudyLiveWallpaperService : WallpaperService() {

    override fun onCreateEngine(): Engine = StudyWallpaperEngine()

    inner class StudyWallpaperEngine : Engine(), Choreographer.FrameCallback {
        private val preferences = WallpaperPreferences(applicationContext)
        private val weatherRepo = CafeWeatherRepository(applicationContext)
        private val renderer = StudyWallpaperRenderer(applicationContext)
        private val motion = ParallaxMotionController(applicationContext)
        private val feedback = LampAudioFeedback(applicationContext)
        private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        private val keyguardManager =
            applicationContext.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        private val mainHandler = Handler(Looper.getMainLooper())
        private val choreographer = Choreographer.getInstance()

        private var config: WallpaperConfig = preferences.readConfig()
        private var cachedWeather: CachedCafeWeather = weatherRepo.readCachedWeather()
        private var batteryPercent: Int = 100
        private var isCharging: Boolean = false

        private var visible = false
        private var hiddenAtMs = 0L
        private var isDeviceLocked = keyguardManager?.isKeyguardLocked ?: false
        private var lastKeyguardCheckMs = 0L

        private var surfaceWidth = 0
        private var surfaceHeight = 0
        private var lastFrameNanos = 0L
        private var startNanos = SystemClock.elapsedRealtimeNanos()
        private val density = resources.displayMetrics.density

        // Launcher scroll state (Page 1 = 0f, Page 2 = pageStep / 1f)
        private var launcherXOffset = 0f
        private var launcherXStep = 0f
        private var launcherZoom = 0f

        // Touch, drag-wipe & double-tap detection
        private var touchDownX = 0f
        private var touchDownY = 0f
        private var touchDownTime = 0L
        private var touchMovedPastSlop = false
        private var lastTapUpTime = 0L
        private var lastToggleWallMs = 0L

        private val periodicMaintenanceRunnable = object : Runnable {
            override fun run() {
                if (!visible) return
                syncCafeScheduleIfNeeded()
                refreshWeatherIfNeeded(force = false)
                mainHandler.postDelayed(this, MAINTENANCE_INTERVAL_MS)
            }
        }

        private val prefsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
            mainHandler.post {
                val updated = preferences.readConfig()
                val prevScene = config.selectedScene
                val prevCustomPack = config.customPackId
                val prevCity = "${config.cafeCityName}|${config.cafeLatitude}|${config.cafeLongitude}"
                val nextCity = "${updated.cafeCityName}|${updated.cafeLatitude}|${updated.cafeLongitude}"
                config = updated

                val effectiveLamp = CafeLampSchedule.resolveEffectiveLampOn(updated)
                if (prevScene != updated.selectedScene ||
                    (updated.selectedScene == WallpaperScene.CUSTOM_IWALL && prevCustomPack != updated.customPackId)
                ) {
                    renderer.setScene(updated.selectedScene, effectiveLamp, updated.customPackId)
                    if (updated.selectedScene == WallpaperScene.RAINY_CAFE) {
                        refreshWeatherIfNeeded(force = false)
                    }
                } else if (renderer.isTargetLampOn() != effectiveLamp) {
                    renderer.setLampState(effectiveLamp, immediate = false)
                }

                if (updated.selectedScene == WallpaperScene.RAINY_CAFE && prevCity != nextCity && updated.hasCafeLocation) {
                    refreshWeatherIfNeeded(force = true)
                }
            }
        }

        private val weatherPrefsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
            mainHandler.post {
                cachedWeather = weatherRepo.readCachedWeather()
            }
        }

        private val sharedPrefs: SharedPreferences =
            applicationContext.getSharedPreferences(WallpaperPreferences.PREFS_NAME, MODE_PRIVATE)
        private val weatherSharedPrefs: SharedPreferences =
            applicationContext.getSharedPreferences(CafeWeatherRepository.PREFS_NAME, MODE_PRIVATE)

        private val systemReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                when (intent?.action) {
                    Intent.ACTION_SCREEN_OFF -> {
                        isDeviceLocked = true
                    }
                    Intent.ACTION_SCREEN_ON -> {
                        val lockedNow = keyguardManager?.isKeyguardLocked ?: true
                        isDeviceLocked = lockedNow
                        if (lockedNow) {
                            renderer.triggerWakeWarmup()
                        }
                    }
                    Intent.ACTION_USER_PRESENT -> {
                        handleUnlockedTransition()
                    }
                    Intent.ACTION_BATTERY_CHANGED -> {
                        updateBatteryFromIntent(intent)
                    }
                    Intent.ACTION_TIME_TICK -> {
                        syncCafeScheduleIfNeeded()
                    }
                }
            }
        }

        private fun updateBatteryFromIntent(intent: Intent?) {
            if (intent == null) return
            val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
            if (level >= 0 && scale > 0) {
                batteryPercent = ((level * 100f) / scale.toFloat()).toInt().coerceIn(0, 100)
            }
            val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
            val plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)
            isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                status == BatteryManager.BATTERY_STATUS_FULL ||
                plugged != 0
        }

        private fun refreshKeyguardState(force: Boolean = false) {
            val now = SystemClock.uptimeMillis()
            if (!force && (now - lastKeyguardCheckMs) < 80L) return
            lastKeyguardCheckMs = now
            val lockedNow = keyguardManager?.isKeyguardLocked ?: false
            if (isDeviceLocked && !lockedNow) {
                handleUnlockedTransition()
            } else {
                isDeviceLocked = lockedNow
            }
        }

        private fun handleUnlockedTransition() {
            val wasLocked = isDeviceLocked
            isDeviceLocked = false
            if (wasLocked) {
                if (config.selectedScene != WallpaperScene.RAINY_CAFE && config.unlockZoomEnabled) {
                    renderer.triggerUnlockZoom(durationSec = 0.72f)
                }
                val lockHadClock = when (config.clockVisibilityMode) {
                    ClockVisibilityMode.ALWAYS,
                    ClockVisibilityMode.LOCKSCREEN_ONLY -> true
                    ClockVisibilityMode.SCROLL_OUT -> config.showClockOnLockscreen
                }
                val homeHideTarget = computeTargetClockHideFactor()
                if (lockHadClock && abs(homeHideTarget) > 0.12f) {
                    renderer.triggerUnlockVanishScroll()
                }
            }
        }

        private fun syncCafeScheduleIfNeeded() {
            if (config.selectedScene != WallpaperScene.RAINY_CAFE) return
            preferences.clearExpiredCafeOverride()
            config = preferences.readConfig()
            val shouldBeOn = CafeLampSchedule.resolveEffectiveLampOn(config)
            if (renderer.isTargetLampOn() != shouldBeOn) {
                renderer.setLampState(shouldBeOn, immediate = false)
            }
        }

        private fun refreshWeatherIfNeeded(force: Boolean) {
            if (config.selectedScene != WallpaperScene.RAINY_CAFE) return
            if (!config.hasCafeLocation) return
            if (!force && !weatherRepo.isStale()) return
            serviceScope.launch {
                val ok = weatherRepo.refreshWeatherIfNeeded(
                    cityName = config.cafeCityName,
                    latitude = config.cafeLatitude,
                    longitude = config.cafeLongitude,
                    force = force,
                )
                if (ok) {
                    cachedWeather = weatherRepo.readCachedWeather()
                }
            }
        }

        init {
            val initialLamp = CafeLampSchedule.resolveEffectiveLampOn(config)
            renderer.setScene(config.selectedScene, initialLamp, config.customPackId)
            renderer.setLampState(initialLamp, immediate = true)
            setTouchEventsEnabled(true)
            setOffsetNotificationsEnabled(true)
            sharedPrefs.registerOnSharedPreferenceChangeListener(prefsListener)
            weatherSharedPrefs.registerOnSharedPreferenceChangeListener(weatherPrefsListener)

            motion.onShakeToggleDetected = {
                mainHandler.post {
                    if (config.selectedScene == WallpaperScene.CUSTOM_IWALL && renderer.isCustomV2Active()) {
                        renderer.customShake()
                    }
                    if (config.shakeToToggleEnabled) {
                        toggleLampWithFeedback()
                    }
                }
            }

            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_USER_PRESENT)
                addAction(Intent.ACTION_BATTERY_CHANGED)
                addAction(Intent.ACTION_TIME_TICK)
            }
            val stickyBattery = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                applicationContext.registerReceiver(systemReceiver, filter, Context.RECEIVER_EXPORTED)
            } else {
                applicationContext.registerReceiver(systemReceiver, filter)
            }
            updateBatteryFromIntent(stickyBattery)
        }

        override fun onSurfaceCreated(holder: SurfaceHolder) {
            super.onSurfaceCreated(holder)
            val frame = holder.surfaceFrame
            surfaceWidth = frame.width()
            surfaceHeight = frame.height()
            drawSingleFrame(elapsedSeconds())
        }

        override fun onSurfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            super.onSurfaceChanged(holder, format, width, height)
            surfaceWidth = width
            surfaceHeight = height
            drawSingleFrame(elapsedSeconds())
        }

        override fun onOffsetsChanged(
            xOffset: Float,
            yOffset: Float,
            xOffsetStep: Float,
            yOffsetStep: Float,
            xPixelOffset: Int,
            yPixelOffset: Int,
        ) {
            super.onOffsetsChanged(xOffset, yOffset, xOffsetStep, yOffsetStep, xPixelOffset, yPixelOffset)
            launcherXOffset = xOffset.coerceIn(0f, 1f)
            launcherXStep = xOffsetStep
            val detectedPages = ClockPageVisibility.detectPageCountFromStep(xOffsetStep)
            if (detectedPages >= ClockPageVisibility.MIN_HOME_PAGES) {
                preferences.setDetectedLauncherPages(detectedPages)
            }
            refreshKeyguardState(force = true)
        }

        override fun onZoomChanged(zoom: Float) {
            super.onZoomChanged(zoom)
            launcherZoom = zoom.coerceIn(0f, 1f)
        }

        override fun onVisibilityChanged(visible: Boolean) {
            val nowMs = SystemClock.uptimeMillis()
            val wasHiddenLong = hiddenAtMs > 0L && (nowMs - hiddenAtMs) > 120L
            this.visible = visible

            if (visible) {
                refreshKeyguardState(force = true)
                config = preferences.readConfig()
                cachedWeather = weatherRepo.readCachedWeather()
                val effectiveLamp = CafeLampSchedule.resolveEffectiveLampOn(config)
                renderer.setScene(config.selectedScene, effectiveLamp, config.customPackId)
                if (renderer.isTargetLampOn() != effectiveLamp) {
                    renderer.setLampState(effectiveLamp, immediate = true)
                }
                if (wasHiddenLong && config.selectedScene != WallpaperScene.RAINY_CAFE && config.unlockZoomEnabled) {
                    renderer.triggerUnlockZoom(durationSec = 0.65f)
                }
                refreshWeatherIfNeeded(force = false)
                startNanos = SystemClock.elapsedRealtimeNanos()
                lastFrameNanos = 0L
                motion.start()
                mainHandler.removeCallbacks(periodicMaintenanceRunnable)
                mainHandler.postDelayed(periodicMaintenanceRunnable, MAINTENANCE_INTERVAL_MS)
                choreographer.postFrameCallback(this)
            } else {
                hiddenAtMs = nowMs
                choreographer.removeFrameCallback(this)
                mainHandler.removeCallbacks(periodicMaintenanceRunnable)
                motion.stop()
            }
        }

        override fun onCommand(
            action: String?,
            x: Int,
            y: Int,
            z: Int,
            extras: Bundle?,
            resultRequested: Boolean,
        ): Bundle? {
            if (action == WallpaperManager.COMMAND_TAP ||
                action == WallpaperManager.COMMAND_SECONDARY_TAP
            ) {
                val fx = x.toFloat()
                val fy = y.toFloat()
                if (config.selectedScene == WallpaperScene.RAINY_CAFE) {
                    if (renderer.isLampHit(fx, fy)) {
                        mainHandler.post { toggleLampWithFeedback() }
                    } else if (renderer.isBoardHit(fx, fy)) {
                        mainHandler.post { openBoardEditor() }
                    } else if (renderer.isWindowGlassHit(fx, fy)) {
                        renderer.wipeGlassAt(fx, fy)
                    }
                } else if (config.selectedScene == WallpaperScene.CUSTOM_IWALL && renderer.isCustomV2Active()) {
                    val nx = if (surfaceWidth > 0) (fx / surfaceWidth).coerceIn(0f, 1f) else 0.5f
                    val ny = if (surfaceHeight > 0) (fy / surfaceHeight).coerceIn(0f, 1f) else 0.5f
                    val now = SystemClock.uptimeMillis()
                    val isDoubleTap = (now - lastTapUpTime) < 380L
                    lastTapUpTime = now
                    mainHandler.post {
                        renderer.customTouchDown(nx, ny)
                        if (isDoubleTap) {
                            renderer.customDoubleTap(nx, ny)
                        } else {
                            renderer.customTap(nx, ny)
                        }
                        renderer.customTouchUp()
                    }
                } else {
                    val hitLamp = renderer.isLampHit(fx, fy)
                    val now = SystemClock.uptimeMillis()
                    val isDoubleTap = (now - lastTapUpTime) < 380L
                    lastTapUpTime = now
                    if (hitLamp || (isDeviceLocked && isDoubleTap)) {
                        mainHandler.post { toggleLampWithFeedback() }
                    }
                }
            }
            return super.onCommand(action, x, y, z, extras, resultRequested)
        }

        override fun onTouchEvent(event: MotionEvent) {
            super.onTouchEvent(event)
            val isCustomV2 = config.selectedScene == WallpaperScene.CUSTOM_IWALL && renderer.isCustomV2Active()
            val nx = if (surfaceWidth > 0) (event.x / surfaceWidth).coerceIn(0f, 1f) else 0.5f
            val ny = if (surfaceHeight > 0) (event.y / surfaceHeight).coerceIn(0f, 1f) else 0.5f
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    touchDownX = event.x
                    touchDownY = event.y
                    touchDownTime = SystemClock.uptimeMillis()
                    touchMovedPastSlop = false
                    if (isCustomV2) {
                        renderer.customTouchDown(nx, ny)
                    } else if (config.selectedScene == WallpaperScene.RAINY_CAFE &&
                        renderer.isWindowGlassHit(event.x, event.y)
                    ) {
                        renderer.wipeGlassAt(event.x, event.y)
                    }
                }
                MotionEvent.ACTION_MOVE -> {
                    if (isCustomV2) {
                        renderer.customTouchMove(nx, ny)
                    } else if (config.selectedScene == WallpaperScene.RAINY_CAFE &&
                        renderer.isWindowGlassHit(event.x, event.y)
                    ) {
                        renderer.wipeGlassAt(event.x, event.y)
                    }
                    val slop = 28f * density
                    if (abs(event.x - touchDownX) > slop || abs(event.y - touchDownY) > slop) {
                        touchMovedPastSlop = true
                    }
                }
                MotionEvent.ACTION_UP -> {
                    val now = SystemClock.uptimeMillis()
                    val elapsed = now - touchDownTime
                    val dx = event.x - touchDownX
                    val dy = event.y - touchDownY
                    val adx = abs(dx)
                    val ady = abs(dy)
                    val slop = 44f * density

                    if (isCustomV2) {
                        renderer.customTouchUp()
                        val swipeMin = 72f * density
                        if (adx > swipeMin && adx > ady * 1.4f) {
                            renderer.customSwipe(if (dx > 0f) "right" else "left", nx, ny)
                        } else if (ady > swipeMin && ady > adx * 1.4f) {
                            renderer.customSwipe(if (dy > 0f) "down" else "up", nx, ny)
                        } else if (!touchMovedPastSlop && elapsed < 600L && adx < slop && ady < slop) {
                            val isDoubleTap = (now - lastTapUpTime) < 380L
                            lastTapUpTime = now
                            if (isDoubleTap) {
                                renderer.customDoubleTap(nx, ny)
                            } else {
                                renderer.customTap(nx, ny)
                            }
                        }
                    } else if (!touchMovedPastSlop && elapsed < 600L && adx < slop && ady < slop) {
                        if (config.selectedScene == WallpaperScene.RAINY_CAFE) {
                            when {
                                renderer.isLampHit(event.x, event.y) -> toggleLampWithFeedback()
                                renderer.isBoardHit(event.x, event.y) -> openBoardEditor()
                                renderer.isWindowGlassHit(event.x, event.y) -> renderer.wipeGlassAt(event.x, event.y)
                            }
                        } else {
                            val hitLamp = renderer.isLampHit(event.x, event.y)
                            val isDoubleTap = (now - lastTapUpTime) < 380L
                            lastTapUpTime = now
                            if (hitLamp || (isDeviceLocked && isDoubleTap)) {
                                toggleLampWithFeedback()
                            }
                        }
                    }
                }
                MotionEvent.ACTION_CANCEL -> {
                    if (isCustomV2) renderer.customTouchUp()
                }
            }
        }

        private fun openBoardEditor() {
            if (isDeviceLocked) return
            try {
                val intent = Intent(applicationContext, BoardEditActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                }
                applicationContext.startActivity(intent)
            } catch (_: Throwable) {
                // Safe ignore if restricted by system
            }
        }

        private fun toggleLampWithFeedback() {
            val now = SystemClock.uptimeMillis()
            if (now - lastToggleWallMs < 260L) return
            lastToggleWallMs = now

            val nextOn = !renderer.isTargetLampOn()
            renderer.setLampState(nextOn, immediate = false)
            when (config.selectedScene) {
                WallpaperScene.RAINY_CAFE -> {
                    preferences.setCafeLampManual(nextOn)
                    config = preferences.readConfig()
                }
                WallpaperScene.CUSTOM_IWALL -> {
                    config = config.copy(customLampOn = nextOn)
                    preferences.setCustomLampOn(nextOn)
                }
                WallpaperScene.STUDY_DEPTH -> {
                    config = config.copy(lampOn = nextOn)
                    preferences.setLampOn(nextOn)
                }
            }
            feedback.triggerToggleFeedback(nextOn, config.switchSoundEnabled)
            motion.injectShakeImpulse(
                impulseX = if (nextOn) 0.22f else -0.18f,
                impulseY = 0.24f,
                energy = 0.35f,
            )
        }

        private fun currentContinuousPageIndex(): Float =
            ClockPageVisibility.continuousPageIndex(
                xOffset = launcherXOffset,
                xOffsetStep = launcherXStep,
                fallbackPageCount = config.homePageCount,
            )

        private fun computeTargetClockHideFactor(): Float {
            if (isDeviceLocked) {
                return when (config.clockVisibilityMode) {
                    ClockVisibilityMode.ALWAYS,
                    ClockVisibilityMode.LOCKSCREEN_ONLY -> 0f
                    ClockVisibilityMode.SCROLL_OUT -> if (config.showClockOnLockscreen) 0f else ClockPageVisibility.HIDDEN_OFFSET
                }
            }

            return when (config.clockVisibilityMode) {
                ClockVisibilityMode.ALWAYS -> 0f
                ClockVisibilityMode.LOCKSCREEN_ONLY -> ClockPageVisibility.HIDDEN_OFFSET
                ClockVisibilityMode.SCROLL_OUT -> ClockPageVisibility.computeHomeHideFactor(
                    continuousPageIndex = currentContinuousPageIndex(),
                    visibleHomePages = config.visibleClockPages,
                )
            }
        }

        override fun doFrame(frameTimeNanos: Long) {
            if (!visible) return
            refreshKeyguardState(force = false)
            val dt = if (lastFrameNanos == 0L) {
                0.016f
            } else {
                ((frameTimeNanos - lastFrameNanos) * 1e-9f).coerceIn(0.001f, 0.05f)
            }
            lastFrameNanos = frameTimeNanos

            val timeSec = elapsedSeconds()
            motion.step(dt, timeSec, config.shakeBounce)

            val effectiveWeather = if (config.selectedScene == WallpaperScene.RAINY_CAFE) {
                CafeWeatherThresholds.resolveEffectiveWeather(
                    cached = cachedWeather,
                    previewMode = config.cafeWeatherPreviewMode,
                    cityFallbackName = config.cafeCityName,
                    timePreview = config.cafeTimePreview,
                )
            } else {
                null
            }

            renderer.stepAnimation(
                dtSeconds = dt,
                timeSeconds = timeSec,
                flickerIntensity = config.flickerIntensity,
                targetLauncherZoom = launcherZoom,
                targetClockHideFactor = computeTargetClockHideFactor(),
                effectiveWeather = effectiveWeather,
                sunlightMode = config.cafeSunlightMode,
            )
            drawSingleFrame(timeSec, effectiveWeather)

            choreographer.postFrameCallback(this)
        }

        private fun drawSingleFrame(
            timeSeconds: Float,
            precomputedWeather: EffectiveWeatherState? = null,
        ) {
            if (surfaceWidth <= 0 || surfaceHeight <= 0) return
            val holder = surfaceHolder
            var canvas = try {
                holder.lockHardwareCanvas()
            } catch (_: Throwable) {
                null
            }
            if (canvas == null) {
                canvas = try {
                    holder.lockCanvas()
                } catch (_: Throwable) {
                    null
                }
            }
            if (canvas != null) {
                try {
                    val effectiveWeather = precomputedWeather ?: if (config.selectedScene == WallpaperScene.RAINY_CAFE) {
                        CafeWeatherThresholds.resolveEffectiveWeather(
                            cached = cachedWeather,
                            previewMode = config.cafeWeatherPreviewMode,
                            cityFallbackName = config.cafeCityName,
                            timePreview = config.cafeTimePreview,
                        )
                    } else {
                        null
                    }
                    renderer.draw(
                        canvas = canvas,
                        width = surfaceWidth,
                        height = surfaceHeight,
                        config = config,
                        parallaxX = motion.offsetX,
                        parallaxY = motion.offsetY,
                        shakeEnergy = motion.currentShakeEnergy(),
                        timeSeconds = timeSeconds,
                        density = density,
                        effectiveWeather = effectiveWeather,
                        batteryPercent = batteryPercent,
                        isCharging = isCharging,
                    )
                } finally {
                    try {
                        holder.unlockCanvasAndPost(canvas)
                    } catch (_: Throwable) {
                    }
                }
            }
        }

        private fun elapsedSeconds(): Float =
            ((SystemClock.elapsedRealtimeNanos() - startNanos) * 1e-9f).coerceAtLeast(0f)

        override fun onDestroy() {
            visible = false
            choreographer.removeFrameCallback(this)
            mainHandler.removeCallbacks(periodicMaintenanceRunnable)
            serviceScope.cancel()
            motion.stop()
            motion.onShakeToggleDetected = null
            sharedPrefs.unregisterOnSharedPreferenceChangeListener(prefsListener)
            weatherSharedPrefs.unregisterOnSharedPreferenceChangeListener(weatherPrefsListener)
            try {
                applicationContext.unregisterReceiver(systemReceiver)
            } catch (_: Throwable) {
            }
            weatherRepo.release()
            preferences.release()
            renderer.release()
            super.onDestroy()
        }
    }

    companion object {
        private const val MAINTENANCE_INTERVAL_MS = 60_000L // Check schedule every minute; weather checks 30-min staleness
    }
}
