package com.example.wallpaper

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Canvas
import android.os.BatteryManager
import android.os.Build
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs

/**
 * Interactive preview view used inside MainActivity and the Wallpaper Picker cards.
 * Shares StudyWallpaperRenderer & ParallaxMotionController with StudyLiveWallpaperService.
 */
class WallpaperPreviewView(
    context: Context,
    initialConfig: WallpaperConfig,
    private val overrideScene: WallpaperScene? = null,
    private val overrideCustomPackId: String? = null,
    private val initialWeather: CachedCafeWeather = CachedCafeWeather(),
    private val interactive: Boolean = true,
    private val onLampToggled: (Boolean) -> Unit = {},
    private val onBoardTapped: () -> Unit = {},
    private val onClockDragged: (Float, Float) -> Unit = { _, _ -> },
    private val onSensorStatusChanged: (Boolean) -> Unit = {},
) : View(context) {

    val renderer = StudyWallpaperRenderer(context)
    val motion = ParallaxMotionController(context)
    private val feedback = LampAudioFeedback(context)

    private var config: WallpaperConfig = initialConfig
    private var cachedWeather: CachedCafeWeather = initialWeather
    private var batteryPercent: Int = 82
    private var isCharging: Boolean = false

    /** -1f = Lock screen preview, 0f..N-1 = continuous home screen page index (0f = Page 1). */
    private var previewPageIndex: Float = 0f
    private var running = false
    private var startNanos = SystemClock.elapsedRealtimeNanos()
    private var lastFrameNanos = 0L

    private var downX = 0f
    private var downY = 0f
    private var downTime = 0L
    private var isDragging = false
    private var isDraggingClock = false
    private var pendingLampTap = false
    private var pendingClockDragFromLamp = false
    private var clockDragGrabDx = 0f
    private var clockDragGrabDy = 0f
    private var lastPreviewTapMs = 0L
    private var batteryRegistered = false

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            updateBatteryFromIntent(intent)
        }
    }

    init {
        val scene = overrideScene ?: initialConfig.selectedScene
        val packId = overrideCustomPackId ?: initialConfig.customPackId
        val effectiveLamp = CafeLampSchedule.resolveEffectiveLampOn(
            initialConfig.copy(selectedScene = scene, customPackId = packId),
        )
        renderer.setScene(scene, effectiveLamp, packId)
        renderer.setLampState(effectiveLamp, immediate = true)
        isClickable = interactive
        isFocusable = interactive
        contentDescription = context.getString(com.example.R.string.cd_preview_canvas)
        if (interactive) {
            motion.onShakeToggleDetected = {
                post {
                    val active = overrideScene ?: config.selectedScene
                    if (active == WallpaperScene.CUSTOM_IWALL && renderer.isCustomV2Active()) {
                        renderer.customShake()
                    }
                    if (config.shakeToToggleEnabled) {
                        toggleLampFromUi()
                    }
                }
            }
        }
        registerBatteryReceiver()
    }

    private fun registerBatteryReceiver() {
        if (batteryRegistered) return
        try {
            val filter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
            val sticky = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.applicationContext.registerReceiver(batteryReceiver, filter, Context.RECEIVER_EXPORTED)
            } else {
                context.applicationContext.registerReceiver(batteryReceiver, filter)
            }
            updateBatteryFromIntent(sticky)
            batteryRegistered = true
        } catch (_: Throwable) {
        }
    }

    private fun unregisterBatteryReceiver() {
        if (!batteryRegistered) return
        try {
            context.applicationContext.unregisterReceiver(batteryReceiver)
        } catch (_: Throwable) {
        }
        batteryRegistered = false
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

    fun updateConfig(newConfig: WallpaperConfig) {
        val activeScene = overrideScene ?: newConfig.selectedScene
        val prevScene = overrideScene ?: config.selectedScene
        val activePackId = overrideCustomPackId ?: newConfig.customPackId
        val prevPackId = overrideCustomPackId ?: config.customPackId
        val prevLamp = CafeLampSchedule.resolveEffectiveLampOn(
            config.copy(selectedScene = prevScene, customPackId = prevPackId),
        )
        val nextLamp = CafeLampSchedule.resolveEffectiveLampOn(
            newConfig.copy(selectedScene = activeScene, customPackId = activePackId),
        )
        config = newConfig

        if (prevScene != activeScene || (activeScene == WallpaperScene.CUSTOM_IWALL && prevPackId != activePackId)) {
            renderer.setScene(activeScene, nextLamp, activePackId)
        } else if (prevLamp != nextLamp && renderer.isTargetLampOn() != nextLamp) {
            renderer.setLampState(nextLamp, immediate = false)
            if (interactive) {
                feedback.triggerToggleFeedback(nextLamp, newConfig.switchSoundEnabled)
                motion.injectShakeImpulse(
                    impulseX = if (nextLamp) 0.24f else -0.20f,
                    impulseY = 0.26f,
                    energy = 0.35f,
                )
            }
        }
        invalidate()
    }

    fun updateWeather(weather: CachedCafeWeather) {
        cachedWeather = weather
        invalidate()
    }

    fun setPreviewPageIndex(pageIndex: Float) {
        val maxIdx = (config.homePageCount - 1).coerceAtLeast(1).toFloat()
        previewPageIndex = pageIndex.coerceIn(-1f, maxIdx)
    }

    private fun computePreviewClockHideFactor(): Float {
        val isLockPreview = previewPageIndex < -0.5f
        if (isLockPreview) {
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
                continuousPageIndex = previewPageIndex,
                visibleHomePages = config.visibleClockPages,
            )
        }
    }

    fun toggleLampFromUi() {
        val activeScene = overrideScene ?: config.selectedScene
        val next = !renderer.isTargetLampOn()
        renderer.setLampState(next, immediate = false)
        config = when (activeScene) {
            WallpaperScene.RAINY_CAFE -> config.copy(cafeLampOn = next)
            WallpaperScene.CUSTOM_IWALL -> config.copy(customLampOn = next)
            WallpaperScene.STUDY_DEPTH -> config.copy(lampOn = next)
        }
        feedback.triggerToggleFeedback(next, config.switchSoundEnabled)
        motion.injectShakeImpulse(
            impulseX = if (next) 0.24f else -0.20f,
            impulseY = 0.26f,
            energy = 0.38f,
        )
        onLampToggled(next)
    }

    fun testUnlockZoom() {
        renderer.triggerUnlockZoom(durationSec = 0.72f)
        feedback.triggerToggleFeedback(renderer.isTargetLampOn(), playSound = false)
    }

    fun resumeRendering() {
        if (running) return
        running = true
        registerBatteryReceiver()
        startNanos = SystemClock.elapsedRealtimeNanos()
        lastFrameNanos = 0L
        if (interactive) {
            motion.start()
            onSensorStatusChanged(motion.hasHardwareSensor)
        }
        postInvalidateOnAnimation()
    }

    fun pauseRendering() {
        running = false
        motion.stop()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!interactive) return false
        val activeScene = overrideScene ?: config.selectedScene
        val density = resources.displayMetrics.density
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                downTime = SystemClock.uptimeMillis()
                isDragging = false
                isDraggingClock = false
                pendingLampTap = false
                pendingClockDragFromLamp = false
                if (activeScene == WallpaperScene.RAINY_CAFE) {
                    val hitLamp = renderer.isLampHit(event.x, event.y)
                    val hitClock = renderer.isClockHit(event.x, event.y)
                    if (hitLamp) {
                        // Lamp is in the foreground layer: a tap MUST toggle the lamp even when
                        // the clock sits behind it! If the user drags away, smoothly switch to clock drag.
                        pendingLampTap = true
                        if (hitClock) {
                            pendingClockDragFromLamp = true
                            val cur = config
                            val w = width.coerceAtLeast(1).toFloat()
                            val h = height.coerceAtLeast(1).toFloat()
                            val frac = renderer.screenToCafeClockFraction(event.x, event.y)
                            if (frac != null) {
                                clockDragGrabDx = (cur.cafeClockXFraction - frac.first) * w
                                clockDragGrabDy = (cur.cafeClockYFraction - frac.second) * h
                            } else {
                                clockDragGrabDx = 0f
                                clockDragGrabDy = 0f
                            }
                        }
                        return true
                    }
                    if (hitClock) {
                        isDraggingClock = true
                        renderer.setDraggingClock(true)
                        val cur = config
                        val w = width.coerceAtLeast(1).toFloat()
                        val h = height.coerceAtLeast(1).toFloat()
                        val frac = renderer.screenToCafeClockFraction(event.x, event.y)
                        if (frac != null) {
                            clockDragGrabDx = (cur.cafeClockXFraction - frac.first) * w
                            clockDragGrabDy = (cur.cafeClockYFraction - frac.second) * h
                        } else {
                            clockDragGrabDx = 0f
                            clockDragGrabDy = 0f
                        }
                        invalidate()
                        return true
                    }
                    if (renderer.isWindowGlassHit(event.x, event.y)) {
                        renderer.wipeGlassAt(event.x, event.y)
                    }
                }
                if (activeScene == WallpaperScene.CUSTOM_IWALL && renderer.isCustomV2Active()) {
                    val nx = if (width > 0) (event.x / width).coerceIn(0f, 1f) else 0.5f
                    val ny = if (height > 0) (event.y / height).coerceIn(0f, 1f) else 0.5f
                    renderer.customTouchDown(nx, ny)
                    return true
                }
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = event.x - downX
                val dy = event.y - downY
                if (pendingClockDragFromLamp && (abs(dx) > 12f * density || abs(dy) > 12f * density)) {
                    pendingLampTap = false
                    pendingClockDragFromLamp = false
                    isDraggingClock = true
                    renderer.setDraggingClock(true)
                }
                if (isDraggingClock && activeScene == WallpaperScene.RAINY_CAFE) {
                    val target = renderer.screenToCafeClockFraction(
                        event.x + clockDragGrabDx,
                        event.y + clockDragGrabDy,
                    )
                    if (target != null) {
                        config = config.copy(
                            cafeClockXFraction = target.first,
                            cafeClockYFraction = target.second,
                        )
                        invalidate()
                    }
                    return true
                }
                if (pendingLampTap) {
                    return true
                }
                if (activeScene == WallpaperScene.RAINY_CAFE && renderer.isWindowGlassHit(event.x, event.y)) {
                    renderer.wipeGlassAt(event.x, event.y)
                    isDragging = true
                    return true
                }
                if (activeScene == WallpaperScene.CUSTOM_IWALL && renderer.isCustomV2Active()) {
                    val nx = if (width > 0) (event.x / width).coerceIn(0f, 1f) else 0.5f
                    val ny = if (height > 0) (event.y / height).coerceIn(0f, 1f) else 0.5f
                    renderer.customTouchMove(nx, ny)
                }
                if (abs(dx) > 10f * density || abs(dy) > 10f * density) {
                    isDragging = true
                    if (width > 0 && height > 0) {
                        val normX = (dx / (width * 0.45f)).coerceIn(-1f, 1f)
                        val normY = (dy / (height * 0.45f)).coerceIn(-1f, 1f)
                        motion.setManualDragOffset(normX, normY)
                    }
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val wasPendingLampTap = pendingLampTap
                pendingLampTap = false
                pendingClockDragFromLamp = false
                if (activeScene == WallpaperScene.CUSTOM_IWALL && renderer.isCustomV2Active()) {
                    renderer.customTouchUp()
                }
                if (isDraggingClock) {
                    isDraggingClock = false
                    renderer.setDraggingClock(false)
                    onClockDragged(config.cafeClockXFraction, config.cafeClockYFraction)
                    invalidate()
                    return true
                }
                val dx = event.x - downX
                val dy = event.y - downY
                val swipeMin = 70f * density
                if (isDragging) {
                    motion.clearManualDragOffset()
                    isDragging = false
                    if (event.actionMasked == MotionEvent.ACTION_UP &&
                        activeScene == WallpaperScene.CUSTOM_IWALL &&
                        renderer.isCustomV2Active()
                    ) {
                        val nx = if (width > 0) (event.x / width).coerceIn(0f, 1f) else 0.5f
                        val ny = if (height > 0) (event.y / height).coerceIn(0f, 1f) else 0.5f
                        if (abs(dx) > swipeMin && abs(dx) > abs(dy) * 1.4f) {
                            renderer.customSwipe(if (dx > 0f) "right" else "left", nx, ny)
                        } else if (abs(dy) > swipeMin && abs(dy) > abs(dx) * 1.4f) {
                            renderer.customSwipe(if (dy > 0f) "down" else "up", nx, ny)
                        }
                    }
                } else if (event.actionMasked == MotionEvent.ACTION_UP) {
                    val elapsed = SystemClock.uptimeMillis() - downTime
                    if (elapsed < 520L) {
                        if (activeScene == WallpaperScene.CUSTOM_IWALL && renderer.isCustomV2Active()) {
                            val nx = if (width > 0) (event.x / width).coerceIn(0f, 1f) else 0.5f
                            val ny = if (height > 0) (event.y / height).coerceIn(0f, 1f) else 0.5f
                            val now = SystemClock.uptimeMillis()
                            val isDoubleTap = (now - lastPreviewTapMs) < 380L
                            lastPreviewTapMs = now
                            if (isDoubleTap) {
                                renderer.customDoubleTap(nx, ny)
                            } else {
                                renderer.customTap(nx, ny)
                            }
                            performClick()
                        } else if (activeScene == WallpaperScene.RAINY_CAFE) {
                            when {
                                wasPendingLampTap || renderer.isLampHit(event.x, event.y) -> {
                                    toggleLampFromUi()
                                    performClick()
                                }
                                renderer.isBoardHit(event.x, event.y) -> {
                                    onBoardTapped()
                                    performClick()
                                }
                                renderer.isWindowGlassHit(event.x, event.y) -> {
                                    renderer.wipeGlassAt(event.x, event.y)
                                    performClick()
                                }
                            }
                        } else if (renderer.isLampHit(event.x, event.y)) {
                            toggleLampFromUi()
                            performClick()
                        }
                    }
                }
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun performClick(): Boolean = super.performClick()

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val nowNanos = SystemClock.elapsedRealtimeNanos()
        val dt = if (lastFrameNanos == 0L) {
            0.016f
        } else {
            ((nowNanos - lastFrameNanos) * 1e-9f).coerceIn(0.001f, 0.05f)
        }
        lastFrameNanos = nowNanos
        val timeSec = ((nowNanos - startNanos) * 1e-9f).coerceAtLeast(0f)

        val activeScene = overrideScene ?: config.selectedScene
        if (interactive) {
            motion.step(dt, timeSec, config.shakeBounce)
        }
        val effectiveWeather = if (activeScene == WallpaperScene.RAINY_CAFE ||
            (activeScene == WallpaperScene.CUSTOM_IWALL && renderer.isCustomV2Active())
        ) {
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
            targetLauncherZoom = 0f,
            targetClockHideFactor = computePreviewClockHideFactor(),
            effectiveWeather = effectiveWeather,
            sunlightMode = config.cafeSunlightMode,
        )

        renderer.draw(
            canvas = canvas,
            width = width,
            height = height,
            config = config.copy(customPackId = overrideCustomPackId ?: config.customPackId),
            parallaxX = if (interactive) motion.offsetX else 0f,
            parallaxY = if (interactive) motion.offsetY else 0f,
            shakeEnergy = if (interactive) motion.currentShakeEnergy() else 0f,
            timeSeconds = timeSec,
            density = resources.displayMetrics.density,
            effectiveWeather = effectiveWeather,
            batteryPercent = batteryPercent,
            isCharging = isCharging,
            overrideScene = activeScene,
        )

        if (running) {
            postInvalidateOnAnimation()
        }
    }

    override fun onDetachedFromWindow() {
        pauseRendering()
        unregisterBatteryReceiver()
        motion.onShakeToggleDetected = null
        renderer.release()
        super.onDetachedFromWindow()
    }
}
