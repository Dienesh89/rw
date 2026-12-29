package com.example.wallpaper

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Build
import android.text.format.DateFormat
import androidx.core.content.res.ResourcesCompat
import com.example.R
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

/**
 * Shared 3-layer live depth wallpaper renderer used by both
 * StudyLiveWallpaperService (Android home/lock screen) and the Compose preview.
 *
 * Layer 0: Clean empty royal blue study backdrop (NO objects baked in => ZERO ghosting!)
 * Layer 1: Outfit depth clock & date tucked behind lamp dome (slides out cleanly on home scroll!)
 * Layer 2: Exact alpha-masked foreground lamp, books & pencil cup (true 3D parallax + unlock zoom)
 * Overlay: Soft warm light cone, incandescent switch ignition/decay, dust motes & toggle burst
 */
class StudyWallpaperRenderer(context: Context) {
    private val appContext = context.applicationContext
    private val resources = context.resources

    private var cafeRenderer: RainyCafeRenderer? = null
    private var customRenderer: CustomIwallRenderer? = null
    private var customPackManager: IwallPackManager? = null
    private var loadedCustomPackId: String = ""
    private var activeScene: WallpaperScene = WallpaperScene.STUDY_DEPTH

    private val cleanBackgroundBitmap: Bitmap
    private val foregroundOnBitmap: Bitmap
    private val foregroundOffBitmap: Bitmap

    private val outfitTypeface: Typeface
    private val dateTypeface: Typeface

    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val fgPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val clockPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
    private val clockShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
    private val datePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val conePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val motePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ripplePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }

    // Physical incandescent lamp toggle animation state
    private var targetLampOn: Boolean = true
    private var lampIntensity: Float = 1f
    private var transitionActive: Boolean = false
    private var transitionElapsedSec: Float = 0f
    private var transitionFromIntensity: Float = 1f
    private var toggleBurstProgress: Float = 1f

    // Cinematic unlock / return-to-home zoom animation state
    private var unlockZoomProgress: Float = 1f // 0 = zoomed in, 1 = settled
    private var unlockZoomDuration: Float = 0.68f
    private var smoothLauncherZoom: Float = 0f // Android 11+ Engine.onZoomChanged (0 = home, 1 = app)

    // Smoothly interpolated home-screen clock hide progress (0 = visible, 1 = slid completely off-screen)
    private var smoothClockHideFactor: Float = 0f
    // Brief cinematic vanishing scroll animation when unlocking directly onto Page 2+
    private var unlockVanishActive: Boolean = false
    private var unlockVanishElapsedSec: Float = 0f

    // Cached layout geometry for accurate tap hit testing
    private val lastFgRect = RectF(0f, 0f, 1f, 1f)

    // Reusable buffers to minimize per-frame allocations
    private val bgSrcRect = Rect()
    private val fgSrcRect = Rect()
    private val dstRect = RectF()
    private val dateObj = Date()
    private val clockBounds = Rect()
    private val lightConePath = Path()

    private var lastFormattedMinute = -1L
    private var lastFormat24h = false
    private var cachedHourText = "09"
    private var cachedMinText = "42"
    private var cachedTimeText = "09:42"
    private var cachedDateText = "MON · DEC 28"
    private val dateFormatter = SimpleDateFormat("EEE · MMM d", Locale.getDefault())

    private val dustMotes = List(24) { idx ->
        val rng = Random(idx * 917 + 13)
        DustMote(
            xFrac = 0.28f + rng.nextFloat() * 0.56f,
            yFrac = 0.49f + rng.nextFloat() * 0.31f,
            radiusDp = 1.1f + rng.nextFloat() * 2.2f,
            speedY = 0.008f + rng.nextFloat() * 0.016f,
            driftPhase = rng.nextFloat() * 2f * PI.toFloat(),
            driftAmp = 0.008f + rng.nextFloat() * 0.020f,
            baseAlpha = 0.18f + rng.nextFloat() * 0.48f,
        )
    }

    init {
        val opts = BitmapFactory.Options().apply {
            inScaled = false
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        cleanBackgroundBitmap = BitmapFactory.decodeResource(resources, R.drawable.study_clean_bg, opts)
        val lampOnFull = BitmapFactory.decodeResource(resources, R.drawable.study_lamp_on, opts)
        val lampOffFull = BitmapFactory.decodeResource(resources, R.drawable.study_lamp_off, opts)
        val maskBitmap = BitmapFactory.decodeResource(resources, R.drawable.study_depth_mask, opts)

        foregroundOnBitmap = createMaskedForeground(lampOnFull, maskBitmap)
        foregroundOffBitmap = createMaskedForeground(lampOffFull, maskBitmap)

        // Immediately recycle unmasked originals to keep RAM footprint super lean!
        lampOnFull.recycle()
        lampOffFull.recycle()
        maskBitmap.recycle()

        bgSrcRect.set(0, 0, cleanBackgroundBitmap.width, cleanBackgroundBitmap.height)
        fgSrcRect.set(0, 0, foregroundOnBitmap.width, foregroundOnBitmap.height)

        outfitTypeface = ResourcesCompat.getFont(context, R.font.outfit) ?: Typeface.DEFAULT_BOLD
        dateTypeface = ResourcesCompat.getFont(context, R.font.plus_jakarta_sans) ?: Typeface.DEFAULT

        datePaint.typeface = Typeface.create(dateTypeface, Typeface.BOLD)
        datePaint.textAlign = Paint.Align.CENTER
        datePaint.letterSpacing = 0.22f
    }

    fun setScene(scene: WallpaperScene, lampOnForScene: Boolean, customPackId: String = "") {
        val changed = activeScene != scene || (scene == WallpaperScene.CUSTOM_IWALL && loadedCustomPackId != customPackId)
        activeScene = scene
        when (scene) {
            WallpaperScene.RAINY_CAFE -> {
                val cafe = getOrCreateCafeRenderer()
                if (changed) {
                    cafe.setLampState(lampOnForScene, immediate = true)
                }
            }
            WallpaperScene.CUSTOM_IWALL -> {
                val custom = getOrCreateCustomRenderer(customPackId)
                if (custom != null) {
                    if (changed) custom.setLampState(lampOnForScene, immediate = true)
                } else {
                    // Fallback gracefully if custom pack was removed
                    activeScene = WallpaperScene.STUDY_DEPTH
                    targetLampOn = lampOnForScene
                    lampIntensity = if (lampOnForScene) 1f else 0f
                }
            }
            WallpaperScene.STUDY_DEPTH -> if (changed) {
                targetLampOn = lampOnForScene
                lampIntensity = if (lampOnForScene) 1f else 0f
                transitionActive = false
                toggleBurstProgress = 1f
            }
        }
    }

    private fun getOrCreateCafeRenderer(): RainyCafeRenderer {
        val existing = cafeRenderer
        if (existing != null) return existing
        return RainyCafeRenderer(appContext).also {
            cafeRenderer = it
            it.setLampState(targetLampOn, immediate = true)
        }
    }

    private var loadedCustomStamp = 0L

    private fun getOrCreateCustomRenderer(packId: String): CustomIwallRenderer? {
        if (packId.isBlank()) return null
        val existing = customRenderer
        val stamp = java.io.File(
            appContext.filesDir, "${IwallPackManager.PACKS_DIR_NAME}/${sanitizePackId(packId)}/${IwallManifest.MANIFEST_FILENAME}",
        ).lastModified()
        if (existing != null && loadedCustomPackId == packId && loadedCustomStamp == stamp) return existing
        val manager = customPackManager ?: IwallPackManager(appContext).also { customPackManager = it }
        val pack = manager.findPack(packId) ?: return null
        existing?.release()
        return CustomIwallRenderer(appContext, pack).also {
            customRenderer = it
            loadedCustomPackId = packId
            loadedCustomStamp = stamp
            it.setLampState(targetLampOn, immediate = true)
        }
    }

    fun reloadCustomPackIfMatching(packId: String) {
        if (loadedCustomPackId == packId) {
            customRenderer?.release()
            customRenderer = null
            loadedCustomPackId = ""
        }
    }

    fun isCustomV2Active(): Boolean =
        activeScene == WallpaperScene.CUSTOM_IWALL && (customRenderer?.isV2 == true)

    fun customTouchDown(normX: Float, normY: Float) {
        if (activeScene == WallpaperScene.CUSTOM_IWALL) customRenderer?.onTouchDown(normX, normY)
    }

    fun customTouchMove(normX: Float, normY: Float) {
        if (activeScene == WallpaperScene.CUSTOM_IWALL) customRenderer?.onTouchMove(normX, normY)
    }

    fun customTouchUp() {
        if (activeScene == WallpaperScene.CUSTOM_IWALL) customRenderer?.onTouchUp()
    }

    fun customTap(normX: Float, normY: Float): Boolean =
        if (activeScene == WallpaperScene.CUSTOM_IWALL) customRenderer?.handleTap(normX, normY) == true else false

    fun customDoubleTap(normX: Float, normY: Float): Boolean =
        if (activeScene == WallpaperScene.CUSTOM_IWALL) customRenderer?.handleDoubleTap(normX, normY) == true else false

    fun customSwipe(direction: String, normX: Float, normY: Float): Boolean =
        if (activeScene == WallpaperScene.CUSTOM_IWALL) customRenderer?.handleSwipe(direction, normX, normY) == true else false

    fun customShake() {
        if (activeScene == WallpaperScene.CUSTOM_IWALL) customRenderer?.triggerShake()
    }

    fun customDiagnostics(): List<String> = customRenderer?.diagnostics ?: emptyList()

    fun setLampState(on: Boolean, immediate: Boolean = false) {
        if (activeScene == WallpaperScene.RAINY_CAFE) {
            getOrCreateCafeRenderer().setLampState(on, immediate)
            targetLampOn = on
            return
        }
        if (activeScene == WallpaperScene.CUSTOM_IWALL) {
            customRenderer?.setLampState(on, immediate)
            targetLampOn = on
            return
        }
        if (immediate) {
            targetLampOn = on
            lampIntensity = if (on) 1f else 0f
            transitionActive = false
            toggleBurstProgress = 1f
            return
        }
        if (on == targetLampOn && !transitionActive) return
        targetLampOn = on
        transitionFromIntensity = lampIntensity
        transitionElapsedSec = 0f
        transitionActive = true
        toggleBurstProgress = 0f
    }

    fun isTargetLampOn(): Boolean = when (activeScene) {
        WallpaperScene.RAINY_CAFE -> cafeRenderer?.isTargetLampOn() ?: targetLampOn
        WallpaperScene.CUSTOM_IWALL -> customRenderer?.isTargetLampOn() ?: targetLampOn
        WallpaperScene.STUDY_DEPTH -> targetLampOn
    }

    /** Triggers the silky flagship zoom-in settle animation (unlock or return from app to Home). */
    fun triggerUnlockZoom(durationSec: Float = 0.68f) {
        unlockZoomDuration = durationSec.coerceIn(0.35f, 1.2f)
        unlockZoomProgress = 0f
        customRenderer?.triggerUnlockZoom(durationSec)
    }

    /** Soft wake-up glow when the screen turns on while the lamp is lit. */
    fun triggerWakeWarmup() {
        if (activeScene == WallpaperScene.RAINY_CAFE) return
        if (activeScene == WallpaperScene.CUSTOM_IWALL) {
            customRenderer?.triggerWakeWarmup()
            return
        }
        if (targetLampOn) {
            transitionFromIntensity = 0.28f
            transitionElapsedSec = 0f
            transitionActive = true
            toggleBurstProgress = 0.25f
        }
    }

    /** Plays a crisp vanishing scroll-off animation when unlocking straight onto Home Page 2+. */
    fun triggerUnlockVanishScroll() {
        smoothClockHideFactor = 0f
        unlockVanishActive = true
        unlockVanishElapsedSec = 0f
    }

    /** Returns true if screen coordinate (x, y) taps the desk lamp shade, bulb, or upper arm. */
    fun isLampHit(x: Float, y: Float): Boolean {
        if (activeScene == WallpaperScene.RAINY_CAFE) {
            return cafeRenderer?.isLampHit(x, y) ?: false
        }
        if (activeScene == WallpaperScene.CUSTOM_IWALL) {
            return customRenderer?.isLampHit(x, y) ?: false
        }
        val w = lastFgRect.width()
        val h = lastFgRect.height()
        if (w <= 1f || h <= 1f) return false

        val nx = (x - lastFgRect.left) / w
        val ny = (y - lastFgRect.top) / h

        // Generous ergonomic tap target covering lamp shade, bulb, cord, and articulated arm
        val inShadeAndBulb = nx in 0.40f..0.95f && ny in 0.31f..0.59f
        val inUpperArm = nx in 0.68f..1.00f && ny in 0.48f..0.80f
        return inShadeAndBulb || inUpperArm
    }

    fun isBoardHit(x: Float, y: Float): Boolean {
        if (activeScene != WallpaperScene.RAINY_CAFE) return false
        return cafeRenderer?.isBoardHit(x, y) ?: false
    }

    fun isWindowGlassHit(x: Float, y: Float): Boolean {
        if (activeScene != WallpaperScene.RAINY_CAFE) return false
        return cafeRenderer?.isWindowGlassHit(x, y) ?: false
    }

    fun isClockHit(x: Float, y: Float): Boolean {
        if (activeScene != WallpaperScene.RAINY_CAFE) return false
        return cafeRenderer?.isClockHit(x, y) ?: false
    }

    fun setDraggingClock(dragging: Boolean) {
        cafeRenderer?.setDraggingClock(dragging)
    }

    fun screenToCafeClockFraction(x: Float, y: Float): Pair<Float, Float>? {
        if (activeScene != WallpaperScene.RAINY_CAFE) return null
        return cafeRenderer?.screenToCafeClockFraction(x, y)
    }

    fun wipeGlassAt(x: Float, y: Float) {
        if (activeScene != WallpaperScene.RAINY_CAFE) return
        cafeRenderer?.wipeGlassAtScreenPoint(x, y)
    }

    fun stepAnimation(
        dtSeconds: Float,
        timeSeconds: Float,
        flickerIntensity: Float,
        targetLauncherZoom: Float,
        targetClockHideFactor: Float,
        effectiveWeather: EffectiveWeatherState? = null,
        sunlightMode: CafeSunlightMode = CafeSunlightMode.AUTO,
    ) {
        val dt = dtSeconds.coerceIn(0.001f, 0.05f)
        if (activeScene == WallpaperScene.RAINY_CAFE) {
            val weather = effectiveWeather ?: CafeWeatherThresholds.resolveEffectiveWeather(
                cached = CachedCafeWeather(),
                previewMode = WeatherPreviewMode.AUTO,
                cityFallbackName = "",
            )
            getOrCreateCafeRenderer().stepAnimation(
                dtSeconds = dt,
                timeSeconds = timeSeconds,
                flickerIntensity = flickerIntensity,
                targetClockHideFactor = targetClockHideFactor,
                effectiveWeather = weather,
                sunlightMode = sunlightMode,
            )
            return
        }
        if (activeScene == WallpaperScene.CUSTOM_IWALL) {
            customRenderer?.stepAnimation(
                dtSeconds = dt,
                timeSeconds = timeSeconds,
                flickerIntensity = flickerIntensity,
                targetLauncherZoom = targetLauncherZoom,
                targetClockHideFactor = targetClockHideFactor,
            )
            return
        }

        // Advance physical incandescent switch ignition / cooling curve
        if (transitionActive) {
            transitionElapsedSec += dt
            if (targetLampOn) {
                val t = transitionElapsedSec
                lampIntensity = when {
                    t < 0.045f -> lerp(transitionFromIntensity, 0.78f, easeOutCubic(t / 0.045f))
                    t < 0.095f -> lerp(0.78f, 0.46f, sin(((t - 0.045f) / 0.05f) * PI.toFloat()))
                    t < 0.24f -> lerp(0.46f, 1.12f, easeOutBack((t - 0.095f) / 0.145f))
                    t < 0.52f -> lerp(1.12f, 1.0f, easeOutCubic((t - 0.24f) / 0.28f))
                    else -> {
                        transitionActive = false
                        1.0f
                    }
                }
            } else {
                val t = transitionElapsedSec
                lampIntensity = when {
                    t < 0.075f -> lerp(transitionFromIntensity, 0.34f, easeInCubic(t / 0.075f))
                    t < 0.56f -> {
                        val p = (t - 0.075f) / 0.485f
                        0.34f * exp(-p * 4.4f).toFloat() * (1f - p * 0.25f)
                    }
                    else -> {
                        transitionActive = false
                        0f
                    }
                }
            }
        } else {
            lampIntensity = if (targetLampOn) {
                computeOrganicFlicker(timeSeconds, flickerIntensity)
            } else {
                0f
            }
        }

        if (toggleBurstProgress < 1f) {
            toggleBurstProgress = (toggleBurstProgress + dt * 2.15f).coerceAtMost(1f)
        }

        if (unlockZoomProgress < 1f) {
            unlockZoomProgress = (unlockZoomProgress + dt / unlockZoomDuration).coerceAtMost(1f)
        }

        // Smoothly follow launcher app-open/drawer zoom and home-screen clock scroll-out
        val zoomRate = 1f - exp(-dt * 12f).toFloat()
        smoothLauncherZoom += (targetLauncherZoom.coerceIn(0f, 1f) - smoothLauncherZoom) * zoomRate

        if (unlockVanishActive) {
            unlockVanishElapsedSec += dt
            val holdSec = 0.12f
            val scrollSec = 0.46f
            val target = targetClockHideFactor.coerceIn(-1.35f, 1.35f)
            if (abs(target) < 0.05f) {
                // User swiped onto a clock-visible page during the vanish — cancel and keep clock visible!
                unlockVanishActive = false
            } else if (unlockVanishElapsedSec < holdSec) {
                smoothClockHideFactor = 0f
            } else {
                val p = ((unlockVanishElapsedSec - holdSec) / scrollSec).coerceIn(0f, 1f)
                // Smooth ease-in-out cubic glide completely off-screen
                val eased = if (p < 0.5f) 4f * p * p * p else 1f - (-2f * p + 2f).pow(3) / 2f
                smoothClockHideFactor = lerp(0f, target, eased)
                if (p >= 1f) {
                    unlockVanishActive = false
                }
            }
        } else {
            val clampedTarget = targetClockHideFactor.coerceIn(-1.5f, 1.5f)
            // When switching between off-screen left and off-screen right while invisible (alpha = 0),
            // snap instantaneously so the clock never flashes across the middle of the screen.
            if (abs(smoothClockHideFactor) >= 0.72f &&
                abs(clampedTarget) >= 0.72f &&
                (smoothClockHideFactor * clampedTarget) < 0f
            ) {
                smoothClockHideFactor = clampedTarget
            } else {
                val hideRate = 1f - exp(-dt * 13f).toFloat()
                smoothClockHideFactor += (clampedTarget - smoothClockHideFactor) * hideRate
            }
        }
    }

    private fun computeOrganicFlicker(t: Float, intensity: Float): Float {
        if (intensity <= 0.001f) return 1.0f
        val slowBreath = sin(t * 1.9f) * 0.016f + sin(t * 3.1f + 0.7f) * 0.011f
        val microJitter = sin(t * 13.7f) * sin(t * 7.3f + 1.4f) * 0.020f
        val rareDipWave = sin(t * 0.83f + 0.3f) * sin(t * 1.47f)
        val dip = if (rareDipWave > 0.82f) -(rareDipWave - 0.82f) * 0.48f else 0f
        val delta = (slowBreath + microJitter + dip) * (0.38f + intensity * 1.35f)
        return (1.0f + delta).coerceIn(0.78f, 1.07f)
    }

    fun draw(
        canvas: Canvas,
        width: Int,
        height: Int,
        config: WallpaperConfig,
        parallaxX: Float,
        parallaxY: Float,
        shakeEnergy: Float,
        timeSeconds: Float,
        density: Float,
        effectiveWeather: EffectiveWeatherState? = null,
        batteryPercent: Int = 100,
        isCharging: Boolean = false,
        overrideScene: WallpaperScene? = null,
    ) {
        if (width <= 0 || height <= 0) return
        val sceneToDraw = overrideScene ?: config.selectedScene
        if (sceneToDraw == WallpaperScene.RAINY_CAFE) {
            activeScene = WallpaperScene.RAINY_CAFE
            val weather = effectiveWeather ?: CafeWeatherThresholds.resolveEffectiveWeather(
                cached = CachedCafeWeather(),
                previewMode = config.cafeWeatherPreviewMode,
                cityFallbackName = config.cafeCityName,
            )
            getOrCreateCafeRenderer().draw(
                canvas = canvas,
                width = width,
                height = height,
                config = config,
                effectiveWeather = weather,
                batteryPercent = batteryPercent,
                isCharging = isCharging,
                parallaxX = parallaxX,
                parallaxY = parallaxY,
                timeSeconds = timeSeconds,
                density = density,
            )
            return
        }
        if (sceneToDraw == WallpaperScene.CUSTOM_IWALL) {
            val custom = getOrCreateCustomRenderer(config.customPackId)
            if (custom != null) {
                activeScene = WallpaperScene.CUSTOM_IWALL
                custom.draw(
                    canvas = canvas,
                    width = width,
                    height = height,
                    config = config,
                    parallaxX = parallaxX,
                    parallaxY = parallaxY,
                    shakeEnergy = shakeEnergy,
                    timeSeconds = timeSeconds,
                    density = density,
                    effectiveWeather = effectiveWeather,
                    batteryPercent = batteryPercent,
                    isCharging = isCharging,
                )
                return
            }
        }
        activeScene = WallpaperScene.STUDY_DEPTH
        val w = width.toFloat()
        val h = height.toFloat()

        // Generous overscan guarantees zero bare edges even on full tilt + unlock zoom
        val baseOverscan = 0.11f + config.parallaxDepth * 0.065f
        val srcAspect = foregroundOnBitmap.width.toFloat() / foregroundOnBitmap.height.toFloat()
        val viewAspect = w / h

        val baseW: Float
        val baseH: Float
        if (viewAspect > srcAspect) {
            baseW = w * (1f + baseOverscan)
            baseH = baseW / srcAspect
        } else {
            baseH = h * (1f + baseOverscan)
            baseW = baseH * srcAspect
        }

        // Compute silky unlock/app-return zoom multipliers (distinct per depth plane!)
        val zoomEase = if (config.unlockZoomEnabled) 1f - easeOutQuint(unlockZoomProgress) else 0f
        val bgZoomScale = 1f + zoomEase * 0.075f + smoothLauncherZoom * 0.035f
        val fgZoomScale = 1f + zoomEase * 0.165f + smoothLauncherZoom * 0.090f
        val clockZoomScale = 1f - zoomEase * 0.08f - smoothLauncherZoom * 0.06f

        val bgW = baseW * bgZoomScale
        val bgH = baseH * bgZoomScale
        val fgW = baseW * fgZoomScale
        val fgH = baseH * fgZoomScale

        // Strictly clamp shifts inside overscan margin so edges NEVER show!
        val bgAvailX = max(0f, (bgW - w) * 0.48f)
        val bgAvailY = max(0f, (bgH - h) * 0.46f)
        val fgAvailX = max(0f, (fgW - w) * 0.48f)
        val fgAvailY = max(0f, (fgH - h) * 0.46f)

        val maxShiftPx = min(w, h) * 0.038f * config.parallaxDepth
        val bgShiftX = (parallaxX * maxShiftPx * 0.34f).coerceIn(-bgAvailX, bgAvailX)
        val bgShiftY = (parallaxY * maxShiftPx * 0.25f).coerceIn(-bgAvailY, bgAvailY)
        val fgShiftX = (-parallaxX * maxShiftPx * 1.12f).coerceIn(-fgAvailX, fgAvailX)
        val fgShiftY = (-parallaxY * maxShiftPx * 0.72f).coerceIn(-fgAvailY, fgAvailY)
        val clockShiftX = -parallaxX * maxShiftPx * 0.56f
        val clockShiftY = -parallaxY * maxShiftPx * 0.36f

        val bgLeft = (w - bgW) * 0.5f + bgShiftX
        val bgTop = (h - bgH) * 0.5f + bgShiftY
        val fgLeft = (w - fgW) * 0.5f + fgShiftX
        val fgTop = (h - fgH) * 0.5f + fgShiftY

        lastFgRect.set(fgLeft, fgTop, fgLeft + fgW, fgTop + fgH)

        val intensity = lampIntensity.coerceIn(0f, 1.15f)
        val visualMix = intensity.coerceIn(0f, 1f)
        val overdrive = max(0f, intensity - 1f)

        // Safety royal cobalt backdrop
        canvas.drawColor(Color.rgb(4, 34, 128))

        // ==== LAYER 0: CLEAN EMPTY STUDY BACKGROUND (zero baked-in books/cup/lamp!) ====
        dstRect.set(bgLeft, bgTop, bgLeft + bgW, bgTop + bgH)
        bitmapPaint.alpha = 255
        canvas.drawBitmap(cleanBackgroundBitmap, bgSrcRect, dstRect, bitmapPaint)

        // Subtle warm ambient wall wash behind the lamp when lit (soft, NOT a bright white circle!)
        val bgBulbX = bgLeft + bgW * BULB_NORM_X
        val bgBulbY = bgTop + bgH * (BULB_NORM_Y + 0.04f)
        if (intensity > 0.01f) {
            val wallGlowRadius = bgW * (0.68f + overdrive * 0.18f)
            val wallAlpha = ((intensity * 0.15f).coerceIn(0f, 0.22f) * 255).toInt()
            glowPaint.shader = RadialGradient(
                bgBulbX,
                bgBulbY,
                wallGlowRadius,
                intArrayOf(
                    Color.argb(wallAlpha, 255, 214, 118),
                    Color.argb((wallAlpha * 0.35f).toInt(), 255, 178, 72),
                    Color.TRANSPARENT,
                ),
                floatArrayOf(0f, 0.45f, 1f),
                Shader.TileMode.CLAMP,
            )
            setAddBlend(glowPaint)
            canvas.drawCircle(bgBulbX, bgBulbY, wallGlowRadius, glowPaint)
            clearBlend(glowPaint)
            glowPaint.shader = null
        }

        // ==== LAYER 1: Depth Clock (scrolls & fades smoothly out when scrolling Home!) ====
        updateTimeCacheIfNeeded(config.use24Hour)
        val scrollAmount = abs(smoothClockHideFactor)
        val clockVisibility = ((1f - scrollAmount * 1.45f) * (1f - smoothLauncherZoom * 1.25f))
            .coerceIn(0f, 1f)
        if (clockVisibility > 0.01f) {
            // Smooth horizontal scroll-off (signed so scrolling right pushes clock left cleanly!)
            val scrollSlideX = -smoothClockHideFactor * w * 1.18f
            val scrollLiftY = -scrollAmount * h * 0.10f
            drawDepthClock(
                canvas = canvas,
                width = w,
                fgRefRect = lastFgRect,
                config = config,
                shiftX = clockShiftX + scrollSlideX,
                shiftY = clockShiftY + scrollLiftY,
                lampBrightness = visualMix,
                alphaScale = clockVisibility,
                zoomScale = clockZoomScale,
                shakeEnergy = shakeEnergy,
            )
        }

        // ==== LAYER 2: Masked Foreground Study Desk + Lamp + Books + Pencil Cup ====
        fgPaint.alpha = 255
        canvas.drawBitmap(foregroundOffBitmap, fgSrcRect, lastFgRect, fgPaint)
        if (visualMix > 0.004f) {
            fgPaint.alpha = (visualMix * 255f).toInt().coerceIn(0, 255)
            canvas.drawBitmap(foregroundOnBitmap, fgSrcRect, lastFgRect, fgPaint)
        }

        val fgBulbX = lastFgRect.left + fgW * BULB_NORM_X
        val fgBulbY = lastFgRect.top + fgH * BULB_NORM_Y

        // ==== LAYER 3: Subtle Volumetric Light Cone, Bulb Glow, Dust Motes & Switch Burst ====
        if (intensity > 0.01f) {
            drawVolumetricLightCone(canvas, lastFgRect, fgBulbX, fgBulbY, intensity)
            drawBulbCoreBloom(canvas, fgW, fgBulbX, fgBulbY, intensity, overdrive)
            if (config.dustMotesEnabled) {
                drawDustMotes(canvas, lastFgRect, timeSeconds, visualMix, density, parallaxX)
            }
        }

        if (toggleBurstProgress < 1f) {
            drawToggleSwitchBurst(canvas, fgW, fgBulbX, fgBulbY, targetLampOn, toggleBurstProgress, density)
        }
    }

    private fun drawDepthClock(
        canvas: Canvas,
        width: Float,
        fgRefRect: RectF,
        config: WallpaperConfig,
        shiftX: Float,
        shiftY: Float,
        lampBrightness: Float,
        alphaScale: Float,
        zoomScale: Float,
        shakeEnergy: Float,
    ) {
        val alphaInt = (alphaScale * 255f).toInt().coerceIn(0, 255)
        val centerX = width * 0.5f + shiftX
        val lampTopY = fgRefRect.top + fgRefRect.height() * LAMP_TOP_NORM_Y
        val desiredClockY = fgRefRect.top + fgRefRect.height() * config.clockHeightFraction + shiftY
        val clockY = min(desiredClockY, lampTopY + fgRefRect.height() * 0.025f)

        val topColor = applyAlpha(
            blendColor(Color.rgb(232, 242, 255), Color.rgb(255, 253, 246), lampBrightness),
            alphaInt,
        )
        val bottomColor = applyAlpha(
            blendColor(Color.argb(215, 194, 220, 255), Color.argb(242, 255, 218, 138), lampBrightness),
            alphaInt,
        )
        val scale = config.clockScale * zoomScale * (1f + shakeEnergy * 0.012f)

        when (config.clockStyle) {
            ClockStyle.CLASSIC -> {
                val textSize = fgRefRect.width() * 0.295f * scale
                clockPaint.typeface = Typeface.create(outfitTypeface, Typeface.BOLD)
                clockPaint.textSize = textSize
                clockPaint.textAlign = Paint.Align.CENTER
                clockPaint.letterSpacing = -0.02f
                clockPaint.getTextBounds(cachedTimeText, 0, cachedTimeText.length, clockBounds)
                val baseline = clockY + clockBounds.height() * 0.38f

                clockShadowPaint.set(clockPaint)
                clockShadowPaint.shader = null
                clockShadowPaint.color = Color.argb(((68 + lampBrightness * 24) * alphaScale).toInt(), 2, 22, 84)
                canvas.drawText(cachedTimeText, centerX, baseline + textSize * 0.032f, clockShadowPaint)

                clockPaint.shader = LinearGradient(
                    centerX,
                    baseline - clockBounds.height(),
                    centerX + fgRefRect.width() * 0.14f,
                    baseline + textSize * 0.05f,
                    topColor,
                    bottomColor,
                    Shader.TileMode.CLAMP,
                )
                canvas.drawText(cachedTimeText, centerX, baseline, clockPaint)
                clockPaint.shader = null

                if (config.showDate) {
                    val dateSize = fgRefRect.width() * 0.033f * config.clockScale.coerceIn(0.85f, 1.15f) * zoomScale
                    datePaint.textSize = dateSize
                    datePaint.color = applyAlpha(
                        blendColor(Color.rgb(215, 232, 255), Color.rgb(255, 239, 198), lampBrightness),
                        (alphaScale * 224f).toInt(),
                    )
                    val dateY = baseline - clockBounds.height() - dateSize * 1.15f
                    canvas.drawText(cachedDateText, centerX, dateY, datePaint)
                }
            }

            ClockStyle.STACKED -> {
                val textSize = fgRefRect.width() * 0.325f * scale
                clockPaint.typeface = Typeface.create(outfitTypeface, Typeface.BOLD)
                clockPaint.textSize = textSize
                clockPaint.textAlign = Paint.Align.CENTER
                clockPaint.letterSpacing = 0.02f
                val lineHeight = textSize * 0.80f
                val topBaseline = clockY - lineHeight * 0.15f
                val bottomBaseline = topBaseline + lineHeight

                clockShadowPaint.set(clockPaint)
                clockShadowPaint.shader = null
                clockShadowPaint.color = Color.argb((62 * alphaScale).toInt(), 2, 22, 84)
                canvas.drawText(cachedHourText, centerX, topBaseline + textSize * 0.03f, clockShadowPaint)
                canvas.drawText(cachedMinText, centerX, bottomBaseline + textSize * 0.03f, clockShadowPaint)

                clockPaint.shader = LinearGradient(
                    centerX,
                    topBaseline - textSize * 0.75f,
                    centerX,
                    bottomBaseline + textSize * 0.08f,
                    topColor,
                    bottomColor,
                    Shader.TileMode.CLAMP,
                )
                canvas.drawText(cachedHourText, centerX, topBaseline, clockPaint)
                canvas.drawText(cachedMinText, centerX, bottomBaseline, clockPaint)
                clockPaint.shader = null

                if (config.showDate) {
                    val dateSize = fgRefRect.width() * 0.033f * config.clockScale.coerceIn(0.85f, 1.15f) * zoomScale
                    datePaint.textSize = dateSize
                    datePaint.color = applyAlpha(
                        blendColor(Color.rgb(215, 232, 255), Color.rgb(255, 239, 198), lampBrightness),
                        (alphaScale * 218f).toInt(),
                    )
                    canvas.drawText(cachedDateText, centerX, topBaseline - textSize * 0.86f, datePaint)
                }
            }

            ClockStyle.MINIMAL -> {
                val textSize = fgRefRect.width() * 0.28f * scale
                clockPaint.typeface = Typeface.create(outfitTypeface, Typeface.NORMAL)
                clockPaint.textSize = textSize
                clockPaint.textAlign = Paint.Align.CENTER
                clockPaint.letterSpacing = 0.06f
                clockPaint.getTextBounds(cachedTimeText, 0, cachedTimeText.length, clockBounds)
                val baseline = clockY + clockBounds.height() * 0.36f

                clockPaint.shader = LinearGradient(
                    centerX,
                    baseline - clockBounds.height(),
                    centerX,
                    baseline,
                    applyAlpha(Color.WHITE, (alphaScale * 232f).toInt()),
                    applyAlpha(Color.rgb(255, 238, 196), (alphaScale * (170 + lampBrightness * 45)).toInt()),
                    Shader.TileMode.CLAMP,
                )
                canvas.drawText(cachedTimeText, centerX, baseline, clockPaint)
                clockPaint.shader = null

                if (config.showDate) {
                    val dateSize = fgRefRect.width() * 0.030f * config.clockScale.coerceIn(0.85f, 1.15f) * zoomScale
                    datePaint.textSize = dateSize
                    datePaint.color = applyAlpha(Color.rgb(224, 238, 255), (alphaScale * 185f).toInt())
                    val dateY = baseline - clockBounds.height() - dateSize * 1.2f
                    canvas.drawText(cachedDateText, centerX, dateY, datePaint)
                }
            }
        }
    }

    private fun drawVolumetricLightCone(
        canvas: Canvas,
        dst: RectF,
        bulbX: Float,
        bulbY: Float,
        intensity: Float,
    ) {
        val w = dst.width()
        val h = dst.height()

        lightConePath.reset()
        lightConePath.moveTo(bulbX - w * 0.14f, bulbY - h * 0.008f)
        lightConePath.lineTo(bulbX + w * 0.14f, bulbY + h * 0.025f)
        lightConePath.lineTo(dst.left + w * 1.00f, dst.top + h * 0.82f)
        lightConePath.lineTo(dst.left + w * 0.18f, dst.top + h * 0.82f)
        lightConePath.close()

        // Refined subtle amber beam (no harsh blown-out white triangle)
        val topAlpha = (intensity * 26f).toInt().coerceIn(0, 38)
        val midAlpha = (intensity * 10f).toInt().coerceIn(0, 16)
        conePaint.shader = LinearGradient(
            bulbX,
            bulbY,
            bulbX - w * 0.05f,
            dst.top + h * 0.80f,
            intArrayOf(
                Color.argb(topAlpha, 255, 224, 134),
                Color.argb(midAlpha, 255, 190, 82),
                Color.TRANSPARENT,
            ),
            floatArrayOf(0f, 0.45f, 1f),
            Shader.TileMode.CLAMP,
        )
        setAddBlend(conePaint)
        canvas.drawPath(lightConePath, conePaint)
        clearBlend(conePaint)
        conePaint.shader = null
    }

    private fun drawBulbCoreBloom(
        canvas: Canvas,
        baseWidth: Float,
        bulbX: Float,
        bulbY: Float,
        intensity: Float,
        overdrive: Float,
    ) {
        val bloomRadius = baseWidth * (0.12f + intensity * 0.06f + overdrive * 0.10f)
        val coreAlpha = ((0.14f * intensity + overdrive * 0.34f).coerceIn(0f, 0.50f) * 255).toInt()
        glowPaint.shader = RadialGradient(
            bulbX,
            bulbY,
            bloomRadius,
            intArrayOf(
                Color.argb(coreAlpha, 255, 244, 190),
                Color.argb((coreAlpha * 0.48f).toInt(), 255, 196, 86),
                Color.TRANSPARENT,
            ),
            floatArrayOf(0f, 0.38f, 1f),
            Shader.TileMode.CLAMP,
        )
        setAddBlend(glowPaint)
        canvas.drawCircle(bulbX, bulbY, bloomRadius, glowPaint)
        clearBlend(glowPaint)
        glowPaint.shader = null
    }

    private fun drawDustMotes(
        canvas: Canvas,
        dst: RectF,
        timeSeconds: Float,
        brightness: Float,
        density: Float,
        parallaxX: Float,
    ) {
        val w = dst.width()
        val h = dst.height()
        for (mote in dustMotes) {
            val cyNorm = mote.yFrac - ((timeSeconds * mote.speedY) % 0.31f)
            val wrappedY = if (cyNorm < 0.49f) cyNorm + 0.31f else cyNorm
            val cxNorm = mote.xFrac + sin(timeSeconds * 0.85f + mote.driftPhase) * mote.driftAmp
            val verticalEnv = sin(((wrappedY - 0.49f) / 0.31f).coerceIn(0f, 1f) * PI.toFloat())
            val twinkle = 0.65f + 0.35f * sin(timeSeconds * 2.8f + mote.driftPhase * 2f)
            val alpha = (mote.baseAlpha * verticalEnv * twinkle * brightness * 185f).toInt().coerceIn(0, 195)
            if (alpha < 6) continue

            val px = dst.left + cxNorm * w + parallaxX * 12f * density
            val py = dst.top + wrappedY * h
            motePaint.color = Color.argb(alpha, 255, 234, 162)
            canvas.drawCircle(px, py, mote.radiusDp * density, motePaint)
        }
    }

    private fun drawToggleSwitchBurst(
        canvas: Canvas,
        baseWidth: Float,
        bulbX: Float,
        bulbY: Float,
        turningOn: Boolean,
        progress: Float,
        density: Float,
    ) {
        val eased = easeOutCubic(progress)
        val radius = if (turningOn) {
            baseWidth * (0.04f + eased * 0.28f)
        } else {
            baseWidth * (0.19f * (1f - eased) + 0.03f)
        }
        val alpha = ((1f - progress).pow(1.6f) * if (turningOn) 200f else 110f).toInt().coerceIn(0, 255)
        ripplePaint.strokeWidth = (if (turningOn) 3.0f else 2.0f) * density * (1f - progress * 0.5f)
        ripplePaint.color = if (turningOn) {
            Color.argb(alpha, 255, 230, 142)
        } else {
            Color.argb(alpha, 175, 212, 255)
        }
        canvas.drawCircle(bulbX, bulbY, radius, ripplePaint)
    }

    private fun updateTimeCacheIfNeeded(use24Hour: Boolean) {
        val nowMs = System.currentTimeMillis()
        val minuteBucket = nowMs / 60_000L
        if (minuteBucket == lastFormattedMinute && use24Hour == lastFormat24h) return

        lastFormattedMinute = minuteBucket
        lastFormat24h = use24Hour
        dateObj.time = nowMs

        val hourPattern = if (use24Hour) "HH" else "hh"
        cachedHourText = DateFormat.format(hourPattern, dateObj).toString()
        cachedMinText = DateFormat.format("mm", dateObj).toString()
        cachedTimeText = "$cachedHourText:$cachedMinText"
        cachedDateText = dateFormatter.format(dateObj).uppercase(Locale.getDefault())
    }

    private fun createMaskedForeground(source: Bitmap, mask: Bitmap): Bitmap {
        val result = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
        val c = Canvas(result)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        c.drawBitmap(source, 0f, 0f, p)
        p.xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
        c.drawBitmap(mask, 0f, 0f, p)
        p.xfermode = null
        return result
    }

    private fun setAddBlend(paint: Paint) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            paint.blendMode = BlendMode.PLUS
        } else {
            paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.ADD)
        }
    }

    private fun clearBlend(paint: Paint) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            paint.blendMode = null
        } else {
            paint.xfermode = null
        }
    }

    private fun applyAlpha(color: Int, alpha: Int): Int {
        val combined = ((Color.alpha(color) * alpha) / 255).coerceIn(0, 255)
        return Color.argb(combined, Color.red(color), Color.green(color), Color.blue(color))
    }

    private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t

    private fun easeOutCubic(t: Float): Float {
        val inv = 1f - t.coerceIn(0f, 1f)
        return 1f - inv * inv * inv
    }

    private fun easeOutQuint(t: Float): Float {
        val inv = 1f - t.coerceIn(0f, 1f)
        return 1f - inv * inv * inv * inv * inv
    }

    private fun easeInCubic(t: Float): Float {
        val c = t.coerceIn(0f, 1f)
        return c * c * c
    }

    private fun easeOutBack(t: Float): Float {
        val c1 = 1.70158f
        val c3 = c1 + 1f
        val x = t.coerceIn(0f, 1f) - 1f
        return 1f + c3 * x * x * x + c1 * x * x
    }

    private fun blendColor(c1: Int, c2: Int, t: Float): Int {
        val f = t.coerceIn(0f, 1f)
        val a = (Color.alpha(c1) + (Color.alpha(c2) - Color.alpha(c1)) * f).toInt()
        val r = (Color.red(c1) + (Color.red(c2) - Color.red(c1)) * f).toInt()
        val g = (Color.green(c1) + (Color.green(c2) - Color.green(c1)) * f).toInt()
        val b = (Color.blue(c1) + (Color.blue(c2) - Color.blue(c1)) * f).toInt()
        return Color.argb(a, r, g, b)
    }

    fun release() {
        cafeRenderer?.release()
        cafeRenderer = null
        customRenderer?.release()
        customRenderer = null
        cleanBackgroundBitmap.recycle()
        foregroundOnBitmap.recycle()
        foregroundOffBitmap.recycle()
    }

    private data class DustMote(
        val xFrac: Float,
        val yFrac: Float,
        val radiusDp: Float,
        val speedY: Float,
        val driftPhase: Float,
        val driftAmp: Float,
        val baseAlpha: Float,
    )

    companion object {
        const val BULB_NORM_X = 0.650f
        const val BULB_NORM_Y = 0.482f
        const val LAMP_TOP_NORM_Y = 0.362f
    }
}
