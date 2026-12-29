package com.example.wallpaper

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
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
import java.io.File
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
 * Dynamic 3-layer parallax & interactive lighting renderer for any imported `.iwall` package.
 * Follows the exact same polish pipeline as StudyWallpaperRenderer:
 * - Zero bare edges via overscan clamping
 * - Smooth unlock & app-return zoom animation
 * - Depth clock tucked behind foreground layers with scroll-out
 * - Tap/shake lamp toggle with incandescent ignition/cooling curve, optional light cone & dust motes
 */
class CustomIwallRenderer(
    context: Context,
    val pack: InstalledIwallPack,
) {
    private val manifest = pack.manifest
    val isV2: Boolean = manifest.sceneLayers.isNotEmpty() || manifest.formatVersion >= 2
    val sceneEngine: IwallSceneEngine? = if (manifest.sceneLayers.isNotEmpty()) {
        IwallSceneEngine(context, pack)
    } else null

    val diagnostics: List<String> get() = sceneEngine?.diagnostics ?: emptyList()

    private val backgroundBitmap: Bitmap
    private val foregroundOnBitmap: Bitmap?
    private val foregroundOffBitmap: Bitmap?
    private val dimmedOffColorFilter = ColorMatrixColorFilter(
        ColorMatrix(
            floatArrayOf(
                0.42f, 0f, 0f, 0f, -8f,
                0f, 0.44f, 0f, 0f, -4f,
                0f, 0f, 0.56f, 0f, 8f,
                0f, 0f, 0f, 1f, 0f,
            )
        )
    )

    private val outfitTypeface: Typeface = ResourcesCompat.getFont(context, R.font.outfit) ?: Typeface.DEFAULT_BOLD
    private val dateTypeface: Typeface = ResourcesCompat.getFont(context, R.font.plus_jakarta_sans) ?: Typeface.DEFAULT

    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val fgPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val clockPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
    private val clockShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
    private val datePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        typeface = Typeface.create(dateTypeface, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
        letterSpacing = 0.22f
    }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val conePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val motePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ripplePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

    private val backdropColorInt = parseIwallColor(manifest.lighting.backdropColor, Color.rgb(4, 34, 128))
    private val glowColorInt = parseIwallColor(manifest.lighting.glowColor, Color.rgb(255, 214, 118))
    private val glowAccentInt = parseIwallColor(manifest.lighting.glowAccentColor, Color.rgb(255, 178, 72))
    private val moteColorInt = parseIwallColor(manifest.lighting.dustMotes.color, Color.rgb(255, 234, 162))
    private val clockTopOn = parseIwallColor(manifest.clock.topColorOn, Color.rgb(255, 253, 246))
    private val clockBotOn = parseIwallColor(manifest.clock.bottomColorOn, Color.rgb(255, 218, 138))
    private val clockTopOff = parseIwallColor(manifest.clock.topColorOff, Color.rgb(232, 242, 255))
    private val clockBotOff = parseIwallColor(manifest.clock.bottomColorOff, Color.rgb(194, 220, 255))
    private val dateColorOn = parseIwallColor(manifest.clock.dateColorOn, Color.rgb(255, 239, 198))
    private val dateColorOff = parseIwallColor(manifest.clock.dateColorOff, Color.rgb(215, 232, 255))

    private var targetLampOn: Boolean = manifest.defaults.lampOn
    private var lampIntensity: Float = if (targetLampOn) 1f else 0f
    private var transitionActive: Boolean = false
    private var transitionElapsedSec: Float = 0f
    private var transitionFromIntensity: Float = lampIntensity
    private var toggleBurstProgress: Float = 1f

    private var unlockZoomProgress: Float = 1f
    private var unlockZoomDuration: Float = 0.68f
    private var smoothLauncherZoom: Float = 0f
    private var smoothClockHideFactor: Float = 0f

    private val lastFgRect = RectF(0f, 0f, 1f, 1f)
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

    private val dustMotes: List<DustMote>

    private val hasLegacyBg = manifest.layers.background.isNotBlank() && pack.backgroundFile.isFile

    init {
        backgroundBitmap = if (hasLegacyBg) {
            decodeScaledBitmap(pack.backgroundFile, maxDim = 1600)
                ?: Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888).apply { eraseColor(backdropColorInt) }
        } else {
            Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888).apply { eraseColor(backdropColorInt) }
        }
        bgSrcRect.set(0, 0, backgroundBitmap.width, backgroundBitmap.height)

        if (hasLegacyBg) {
            val maskBmp = pack.foregroundMaskFile?.takeIf { it.isFile }?.let { decodeScaledBitmap(it, maxDim = 1600) }
            val rawOn = pack.foregroundOnFile?.takeIf { it.isFile }?.let { decodeScaledBitmap(it, maxDim = 1600) }
            val rawOff = pack.foregroundOffFile?.takeIf { it.isFile }?.let { decodeScaledBitmap(it, maxDim = 1600) }

            foregroundOnBitmap = rawOn?.let { src ->
                if (maskBmp != null) {
                    createMaskedBitmap(src, maskBmp).also { if (it !== src) src.recycle() }
                } else {
                    src
                }
            }
            foregroundOffBitmap = rawOff?.let { src ->
                if (maskBmp != null) {
                    createMaskedBitmap(src, maskBmp).also { if (it !== src) src.recycle() }
                } else {
                    src
                }
            }
            maskBmp?.recycle()
        } else {
            foregroundOnBitmap = null
            foregroundOffBitmap = null
        }

        val fgRef = foregroundOnBitmap ?: foregroundOffBitmap ?: backgroundBitmap
        fgSrcRect.set(0, 0, fgRef.width, fgRef.height)

        val region = manifest.lighting.dustMotes.region
        val count = if (hasLegacyBg && manifest.lighting.dustMotes.enabled) manifest.lighting.dustMotes.count else 0
        dustMotes = List(count) { idx ->
            val rng = Random(idx * 917 + 42)
            DustMote(
                xFrac = region.x + rng.nextFloat() * region.w,
                yMin = region.y,
                ySpan = region.h.coerceAtLeast(0.05f),
                yFrac = region.y + rng.nextFloat() * region.h,
                radiusDp = 1.1f + rng.nextFloat() * 2.1f,
                speedY = 0.008f + rng.nextFloat() * 0.015f,
                driftPhase = rng.nextFloat() * 2f * PI.toFloat(),
                driftAmp = 0.006f + rng.nextFloat() * 0.018f,
                baseAlpha = 0.18f + rng.nextFloat() * 0.45f,
            )
        }
    }

    fun setLampState(on: Boolean, immediate: Boolean = false) {
        sceneEngine?.setLampState(on)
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

    fun isTargetLampOn(): Boolean = sceneEngine?.isTargetLampOn() ?: targetLampOn

    fun triggerUnlockZoom(durationSec: Float = 0.68f) {
        unlockZoomDuration = durationSec.coerceIn(0.35f, 1.2f)
        unlockZoomProgress = 0f
        sceneEngine?.triggerUnlockZoom(durationSec)
    }

    fun triggerWakeWarmup() {
        sceneEngine?.triggerWake()
        if (targetLampOn) {
            transitionFromIntensity = 0.28f
            transitionElapsedSec = 0f
            transitionActive = true
            toggleBurstProgress = 0.25f
        }
    }

    fun triggerShake() {
        sceneEngine?.triggerShake()
    }

    fun onTouchDown(normX: Float, normY: Float) {
        sceneEngine?.onTouchDown(normX, normY)
    }

    fun onTouchMove(normX: Float, normY: Float) {
        sceneEngine?.onTouchMove(normX, normY)
    }

    fun onTouchUp() {
        sceneEngine?.onTouchUp()
    }

    fun handleTap(normX: Float, normY: Float): Boolean =
        sceneEngine?.handleTap(normX, normY) ?: false

    fun handleDoubleTap(normX: Float, normY: Float): Boolean =
        sceneEngine?.handleDoubleTap(normX, normY) ?: false

    fun handleLongPress(normX: Float, normY: Float): Boolean =
        sceneEngine?.handleLongPress(normX, normY) ?: false

    fun handleSwipe(direction: String, normX: Float, normY: Float): Boolean =
        sceneEngine?.handleSwipe(direction, normX, normY) ?: false

    fun isLampHit(x: Float, y: Float): Boolean {
        if (!hasLegacyBg) return false
        if (!manifest.interaction.tapToToggle) return false
        val w = lastFgRect.width()
        val h = lastFgRect.height()
        if (w <= 1f || h <= 1f) return false
        val nx = (x - lastFgRect.left) / w
        val ny = (y - lastFgRect.top) / h
        return manifest.interaction.lampHitBox.contains(nx, ny)
    }

    fun stepAnimation(
        dtSeconds: Float,
        timeSeconds: Float,
        flickerIntensity: Float,
        targetLauncherZoom: Float,
        targetClockHideFactor: Float,
    ) {
        sceneEngine?.stepAnimation(dtSeconds, timeSeconds, targetLauncherZoom, targetClockHideFactor)
        if (!hasLegacyBg && sceneEngine != null) return

        val dt = dtSeconds.coerceIn(0.001f, 0.05f)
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

        val zoomRate = 1f - exp(-dt * 12f).toFloat()
        smoothLauncherZoom += (targetLauncherZoom.coerceIn(0f, 1f) - smoothLauncherZoom) * zoomRate

        val clampedTarget = targetClockHideFactor.coerceIn(-1.5f, 1.5f)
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
    ) {
        if (width <= 0 || height <= 0) return
        val engine = sceneEngine
        if (engine != null && !hasLegacyBg) {
            engine.draw(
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
        val w = width.toFloat()
        val h = height.toFloat()

        val baseOverscan = 0.11f + config.parallaxDepth * 0.065f
        val srcAspect = backgroundBitmap.width.toFloat() / backgroundBitmap.height.toFloat().coerceAtLeast(1f)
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

        val zoomEase = if (config.unlockZoomEnabled) 1f - easeOutQuint(unlockZoomProgress) else 0f
        val bgZoomScale = 1f + zoomEase * 0.075f + smoothLauncherZoom * 0.035f
        val fgZoomScale = 1f + zoomEase * 0.165f + smoothLauncherZoom * 0.090f
        val clockZoomScale = 1f - zoomEase * 0.08f - smoothLauncherZoom * 0.06f

        val bgW = baseW * bgZoomScale
        val bgH = baseH * bgZoomScale
        val fgW = baseW * fgZoomScale
        val fgH = baseH * fgZoomScale

        val bgAvailX = max(0f, (bgW - w) * 0.48f)
        val bgAvailY = max(0f, (bgH - h) * 0.46f)
        val fgAvailX = max(0f, (fgW - w) * 0.48f)
        val fgAvailY = max(0f, (fgH - h) * 0.46f)

        val maxShiftPx = min(w, h) * 0.038f * config.parallaxDepth
        val bgShiftX = (parallaxX * maxShiftPx * manifest.parallax.backgroundFactor).coerceIn(-bgAvailX, bgAvailX)
        val bgShiftY = (parallaxY * maxShiftPx * manifest.parallax.backgroundFactor * 0.74f).coerceIn(-bgAvailY, bgAvailY)
        val fgShiftX = (-parallaxX * maxShiftPx * manifest.parallax.foregroundFactor).coerceIn(-fgAvailX, fgAvailX)
        val fgShiftY = (-parallaxY * maxShiftPx * manifest.parallax.foregroundFactor * 0.65f).coerceIn(-fgAvailY, fgAvailY)
        val clockShiftX = -parallaxX * maxShiftPx * manifest.parallax.clockFactor
        val clockShiftY = -parallaxY * maxShiftPx * manifest.parallax.clockFactor * 0.65f

        val bgLeft = (w - bgW) * 0.5f + bgShiftX
        val bgTop = (h - bgH) * 0.5f + bgShiftY
        val fgLeft = (w - fgW) * 0.5f + fgShiftX
        val fgTop = (h - fgH) * 0.5f + fgShiftY
        lastFgRect.set(fgLeft, fgTop, fgLeft + fgW, fgTop + fgH)

        val intensity = lampIntensity.coerceIn(0f, 1.15f)
        val visualMix = intensity.coerceIn(0f, 1f)
        val overdrive = max(0f, intensity - 1f)

        // Safety backdrop fill
        canvas.drawColor(backdropColorInt)

        // Layer 0: Background
        dstRect.set(bgLeft, bgTop, bgLeft + bgW, bgTop + bgH)
        bitmapPaint.alpha = 255
        canvas.drawBitmap(backgroundBitmap, bgSrcRect, dstRect, bitmapPaint)

        // Ambient glow wash behind foreground
        val bulbXNorm = manifest.interaction.bulbPosition.x
        val bulbYNorm = manifest.interaction.bulbPosition.y
        val bgBulbX = bgLeft + bgW * bulbXNorm
        val bgBulbY = bgTop + bgH * (bulbYNorm + 0.04f)
        if (intensity > 0.01f && manifest.lighting.glowIntensity > 0.001f) {
            val wallGlowRadius = bgW * (manifest.lighting.glowRadius + overdrive * 0.18f)
            val wallAlpha = ((intensity * manifest.lighting.glowIntensity).coerceIn(0f, 0.35f) * 255).toInt()
            glowPaint.shader = RadialGradient(
                bgBulbX,
                bgBulbY,
                wallGlowRadius,
                intArrayOf(
                    applyAlpha(glowColorInt, wallAlpha),
                    applyAlpha(glowAccentInt, (wallAlpha * 0.36f).toInt()),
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

        // Layer 1: Depth Clock
        if (manifest.clock.enabled) {
            updateTimeCacheIfNeeded(config.use24Hour)
            val scrollAmount = abs(smoothClockHideFactor)
            val clockVisibility = ((1f - scrollAmount * 1.45f) * (1f - smoothLauncherZoom * 1.25f))
                .coerceIn(0f, 1f)
            if (clockVisibility > 0.01f) {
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
        }

        // Layer 2: Foreground On/Off
        val fgOn = foregroundOnBitmap
        val fgOff = foregroundOffBitmap
        when {
            fgOn != null && fgOff != null -> {
                fgPaint.colorFilter = null
                fgPaint.alpha = 255
                canvas.drawBitmap(fgOff, fgSrcRect, lastFgRect, fgPaint)
                if (visualMix > 0.004f) {
                    fgPaint.alpha = (visualMix * 255f).toInt().coerceIn(0, 255)
                    canvas.drawBitmap(fgOn, fgSrcRect, lastFgRect, fgPaint)
                }
            }
            fgOn != null -> {
                // Draw softly cooled/dimmed version when off, crossfading to full lit foreground
                fgPaint.colorFilter = dimmedOffColorFilter
                fgPaint.alpha = 255
                canvas.drawBitmap(fgOn, fgSrcRect, lastFgRect, fgPaint)
                fgPaint.colorFilter = null
                if (visualMix > 0.004f) {
                    fgPaint.alpha = (visualMix * 255f).toInt().coerceIn(0, 255)
                    canvas.drawBitmap(fgOn, fgSrcRect, lastFgRect, fgPaint)
                }
            }
            fgOff != null -> {
                fgPaint.colorFilter = null
                fgPaint.alpha = 255
                canvas.drawBitmap(fgOff, fgSrcRect, lastFgRect, fgPaint)
            }
        }

        // Layer 3: Light cone, bloom, dust motes & toggle burst
        val fgBulbX = lastFgRect.left + fgW * bulbXNorm
        val fgBulbY = lastFgRect.top + fgH * bulbYNorm
        if (intensity > 0.01f) {
            if (manifest.lighting.lightCone.enabled) {
                drawVolumetricLightCone(canvas, lastFgRect, fgBulbX, fgBulbY, intensity)
            }
            drawBulbCoreBloom(canvas, fgW, fgBulbX, fgBulbY, intensity, overdrive)
            if (config.dustMotesEnabled && dustMotes.isNotEmpty()) {
                drawDustMotes(canvas, lastFgRect, timeSeconds, visualMix, density, parallaxX)
            }
        }
        if (toggleBurstProgress < 1f) {
            drawToggleSwitchBurst(canvas, fgW, fgBulbX, fgBulbY, targetLampOn, toggleBurstProgress, density)
        }

        // Hybrid v1+v2 pack: overlay declared sceneLayers on top of legacy scene
        if (engine != null) {
            engine.draw(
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
                drawBackdrop = false,
            )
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
        val lampTopY = fgRefRect.top + fgRefRect.height() * manifest.interaction.lampTopY
        val desiredClockY = fgRefRect.top + fgRefRect.height() * config.clockHeightFraction + shiftY
        val clockY = min(desiredClockY, lampTopY + fgRefRect.height() * 0.04f)

        val topColor = applyAlpha(blendColor(clockTopOff, clockTopOn, lampBrightness), alphaInt)
        val bottomColor = applyAlpha(blendColor(clockBotOff, clockBotOn, lampBrightness), alphaInt)
        val scale = config.clockScale * manifest.clock.defaultScale * zoomScale * (1f + shakeEnergy * 0.012f)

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
                clockShadowPaint.color = Color.argb(((72 + lampBrightness * 22) * alphaScale).toInt(), 2, 18, 56)
                canvas.drawText(cachedTimeText, centerX, baseline + textSize * 0.032f, clockShadowPaint)

                clockPaint.shader = LinearGradient(
                    centerX, baseline - clockBounds.height(),
                    centerX + fgRefRect.width() * 0.14f, baseline + textSize * 0.05f,
                    topColor, bottomColor, Shader.TileMode.CLAMP,
                )
                canvas.drawText(cachedTimeText, centerX, baseline, clockPaint)
                clockPaint.shader = null

                if (config.showDate) {
                    val dateSize = fgRefRect.width() * 0.033f * config.clockScale.coerceIn(0.85f, 1.15f) * zoomScale
                    datePaint.textSize = dateSize
                    datePaint.color = applyAlpha(blendColor(dateColorOff, dateColorOn, lampBrightness), (alphaScale * 224f).toInt())
                    canvas.drawText(cachedDateText, centerX, baseline - clockBounds.height() - dateSize * 1.15f, datePaint)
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
                clockShadowPaint.color = Color.argb((64 * alphaScale).toInt(), 2, 18, 56)
                canvas.drawText(cachedHourText, centerX, topBaseline + textSize * 0.03f, clockShadowPaint)
                canvas.drawText(cachedMinText, centerX, bottomBaseline + textSize * 0.03f, clockShadowPaint)

                clockPaint.shader = LinearGradient(
                    centerX, topBaseline - textSize * 0.75f,
                    centerX, bottomBaseline + textSize * 0.08f,
                    topColor, bottomColor, Shader.TileMode.CLAMP,
                )
                canvas.drawText(cachedHourText, centerX, topBaseline, clockPaint)
                canvas.drawText(cachedMinText, centerX, bottomBaseline, clockPaint)
                clockPaint.shader = null

                if (config.showDate) {
                    val dateSize = fgRefRect.width() * 0.033f * config.clockScale.coerceIn(0.85f, 1.15f) * zoomScale
                    datePaint.textSize = dateSize
                    datePaint.color = applyAlpha(blendColor(dateColorOff, dateColorOn, lampBrightness), (alphaScale * 218f).toInt())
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
                    centerX, baseline - clockBounds.height(),
                    centerX, baseline,
                    applyAlpha(Color.WHITE, (alphaScale * 232f).toInt()),
                    applyAlpha(clockBotOn, (alphaScale * (170 + lampBrightness * 45)).toInt()),
                    Shader.TileMode.CLAMP,
                )
                canvas.drawText(cachedTimeText, centerX, baseline, clockPaint)
                clockPaint.shader = null

                if (config.showDate) {
                    val dateSize = fgRefRect.width() * 0.030f * config.clockScale.coerceIn(0.85f, 1.15f) * zoomScale
                    datePaint.textSize = dateSize
                    datePaint.color = applyAlpha(dateColorOff, (alphaScale * 185f).toInt())
                    canvas.drawText(cachedDateText, centerX, baseline - clockBounds.height() - dateSize * 1.2f, datePaint)
                }
            }
        }
    }

    private fun drawVolumetricLightCone(canvas: Canvas, dst: RectF, bulbX: Float, bulbY: Float, intensity: Float) {
        val w = dst.width()
        val h = dst.height()
        val cone = manifest.lighting.lightCone
        lightConePath.reset()
        lightConePath.moveTo(bulbX - w * 0.14f, bulbY - h * 0.008f)
        lightConePath.lineTo(bulbX + w * 0.14f, bulbY + h * 0.025f)
        lightConePath.lineTo(dst.left + w * cone.spreadBottomRight, dst.top + h * cone.bottomY)
        lightConePath.lineTo(dst.left + w * cone.spreadBottomLeft, dst.top + h * cone.bottomY)
        lightConePath.close()

        val topAlpha = (intensity * 28f).toInt().coerceIn(0, 42)
        val midAlpha = (intensity * 10f).toInt().coerceIn(0, 18)
        conePaint.shader = LinearGradient(
            bulbX, bulbY, bulbX - w * 0.05f, dst.top + h * cone.bottomY,
            intArrayOf(
                applyAlpha(glowColorInt, topAlpha),
                applyAlpha(glowAccentInt, midAlpha),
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
            bulbX, bulbY, bloomRadius,
            intArrayOf(
                applyAlpha(Color.WHITE, (coreAlpha * 0.78f).toInt()),
                applyAlpha(glowColorInt, (coreAlpha * 0.56f).toInt()),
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
            val cyNorm = mote.yFrac - ((timeSeconds * mote.speedY) % mote.ySpan)
            val wrappedY = if (cyNorm < mote.yMin) cyNorm + mote.ySpan else cyNorm
            val cxNorm = mote.xFrac + sin(timeSeconds * 0.85f + mote.driftPhase) * mote.driftAmp
            val verticalEnv = sin(((wrappedY - mote.yMin) / mote.ySpan).coerceIn(0f, 1f) * PI.toFloat())
            val twinkle = 0.65f + 0.35f * sin(timeSeconds * 2.8f + mote.driftPhase * 2f)
            val alpha = (mote.baseAlpha * verticalEnv * twinkle * brightness * 185f).toInt().coerceIn(0, 195)
            if (alpha < 6) continue

            val px = dst.left + cxNorm * w + parallaxX * 12f * density
            val py = dst.top + wrappedY * h
            motePaint.color = applyAlpha(moteColorInt, alpha)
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
        val radius = if (turningOn) baseWidth * (0.04f + eased * 0.28f) else baseWidth * (0.19f * (1f - eased) + 0.03f)
        val alpha = ((1f - progress).pow(1.6f) * if (turningOn) 200f else 110f).toInt().coerceIn(0, 255)
        ripplePaint.strokeWidth = (if (turningOn) 3.0f else 2.0f) * density * (1f - progress * 0.5f)
        ripplePaint.color = if (turningOn) applyAlpha(glowColorInt, alpha) else applyAlpha(clockTopOff, alpha)
        canvas.drawCircle(bulbX, bulbY, radius, ripplePaint)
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

    private fun updateTimeCacheIfNeeded(use24Hour: Boolean) {
        val nowMs = System.currentTimeMillis()
        val minuteBucket = nowMs / 60_000L
        if (minuteBucket == lastFormattedMinute && use24Hour == lastFormat24h) return
        lastFormattedMinute = minuteBucket
        lastFormat24h = use24Hour
        dateObj.time = nowMs
        cachedHourText = DateFormat.format(if (use24Hour) "HH" else "hh", dateObj).toString()
        cachedMinText = DateFormat.format("mm", dateObj).toString()
        cachedTimeText = "$cachedHourText:$cachedMinText"
        cachedDateText = dateFormatter.format(dateObj).uppercase(Locale.getDefault())
    }

    private fun decodeScaledBitmap(file: File, maxDim: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (max(bounds.outWidth / sample, bounds.outHeight / sample) > maxDim) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
            inScaled = false
        }
        return BitmapFactory.decodeFile(file.absolutePath, opts)
    }

    private fun createMaskedBitmap(source: Bitmap, mask: Bitmap): Bitmap {
        val scaledMask = if (mask.width != source.width || mask.height != source.height) {
            Bitmap.createScaledBitmap(mask, source.width, source.height, true)
        } else {
            mask
        }
        val result = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
        val c = Canvas(result)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        c.drawBitmap(source, 0f, 0f, p)
        p.xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
        c.drawBitmap(scaledMask, 0f, 0f, p)
        p.xfermode = null
        if (scaledMask !== mask) scaledMask.recycle()
        return result
    }

    private fun setAddBlend(paint: Paint) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) paint.blendMode = BlendMode.PLUS
        else paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.ADD)
    }

    private fun clearBlend(paint: Paint) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) paint.blendMode = null
        else paint.xfermode = null
    }

    private fun applyAlpha(color: Int, alpha: Int): Int =
        Color.argb(((Color.alpha(color) * alpha) / 255).coerceIn(0, 255), Color.red(color), Color.green(color), Color.blue(color))

    private fun blendColor(c1: Int, c2: Int, t: Float): Int {
        val f = t.coerceIn(0f, 1f)
        return Color.argb(
            (Color.alpha(c1) + (Color.alpha(c2) - Color.alpha(c1)) * f).toInt(),
            (Color.red(c1) + (Color.red(c2) - Color.red(c1)) * f).toInt(),
            (Color.green(c1) + (Color.green(c2) - Color.green(c1)) * f).toInt(),
            (Color.blue(c1) + (Color.blue(c2) - Color.blue(c1)) * f).toInt(),
        )
    }

    private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t
    private fun easeOutCubic(t: Float): Float = 1f - (1f - t.coerceIn(0f, 1f)).pow(3)
    private fun easeOutQuint(t: Float): Float = 1f - (1f - t.coerceIn(0f, 1f)).pow(5)
    private fun easeInCubic(t: Float): Float = t.coerceIn(0f, 1f).pow(3)
    private fun easeOutBack(t: Float): Float {
        val c1 = 1.70158f
        val x = t.coerceIn(0f, 1f) - 1f
        return 1f + (c1 + 1f) * x * x * x + c1 * x * x
    }

    fun release() {
        sceneEngine?.release()
        backgroundBitmap.recycle()
        foregroundOnBitmap?.recycle()
        foregroundOffBitmap?.recycle()
    }

    private data class DustMote(
        val xFrac: Float,
        val yMin: Float,
        val ySpan: Float,
        val yFrac: Float,
        val radiusDp: Float,
        val speedY: Float,
        val driftPhase: Float,
        val driftAmp: Float,
        val baseAlpha: Float,
    )
}
