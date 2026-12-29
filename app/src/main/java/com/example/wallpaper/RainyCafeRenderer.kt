package com.example.wallpaper

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.format.DateFormat
import androidx.core.content.res.ResourcesCompat
import com.example.R
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Shared renderer for the second wallpaper: "Rainy Cafe Desk".
 * Reuses StudyGlow's ClockStyle, ClockVisibilityMode, WallpaperConfig, ParallaxMotionController,
 * and LampAudioFeedback while keeping StudyGlow Depth completely untouched.
 *
 * Exact layer order (back to front):
 *  1. City (cafe_city with swaying tree mesh, outdoor daylight/sun/clouds/weather atmosphere)
 *  2. Clock (+ optional small city/temp/condition weather line) — placed BEHIND the lamp for true depth!
 *  3. Cafe night lights bloom + window rain and fog (wipeable fog/frost, glass drops, sill snow)
 *  4. Room (swaying indoor trailing plant mesh, lamp ON/OFF 300ms crossfade, blank board + text,
 *     daytime coffee mug ↔ nighttime water mug on the same ceramic mug, soft sunlight bloom)
 *  5. Visible daytime mug steam and optional desk cat
 *
 * Zero object allocations inside the draw loop!
 */
class RainyCafeRenderer(context: Context) {
    private val assets = RainyCafeAssets(context)
    private val weatherEffects = CafeWeatherEffects()
    private val outfitTypeface: Typeface =
        ResourcesCompat.getFont(context, R.font.outfit) ?: Typeface.DEFAULT_BOLD
    private val dateTypeface: Typeface =
        ResourcesCompat.getFont(context, R.font.plus_jakarta_sans) ?: Typeface.DEFAULT
    private val outfitBold: Typeface = Typeface.create(outfitTypeface, Typeface.BOLD)
    private val outfitNormal: Typeface = Typeface.create(outfitTypeface, Typeface.NORMAL)
    private val dateBold: Typeface = Typeface.create(dateTypeface, Typeface.BOLD)
    private val details = RainyCafeDetails(dateTypeface)

    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val roomPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val clockPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        textAlign = Paint.Align.CENTER
    }
    private val clockShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        textAlign = Paint.Align.CENTER
    }
    private val clockGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        textAlign = Paint.Align.CENTER
        style = Paint.Style.STROKE
    }
    private val datePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        typeface = dateBold
        textAlign = Paint.Align.CENTER
        letterSpacing = 0.20f
    }
    private val weatherTextPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        typeface = dateBold
        textAlign = Paint.Align.CENTER
        letterSpacing = 0.08f
    }
    private val dragHintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val lightningRoomPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    private val cityDstRect = RectF()
    private val lastFgRect = RectF(0f, 0f, 1f, 1f)
    private val windowClipRect = RectF()
    private val lastClockHitRect = RectF()
    private val clockBounds = Rect()
    private val dateObj = Date()

    // Pre-allocated higher-resolution meshes for silky zero-allocation wind animation of tree & indoor plant
    private val cityMeshCols = 18
    private val cityMeshRows = 24
    private val cityMeshVerts = FloatArray((cityMeshCols + 1) * (cityMeshRows + 1) * 2)

    private val roomMeshCols = 20
    private val roomMeshRows = 28
    private val roomMeshVerts = FloatArray((roomMeshCols + 1) * (roomMeshRows + 1) * 2)

    // Cached bulb glow shader & warm city color filter so draw loop allocates zero objects
    private var cachedBulbShaderW = -1f
    private var bulbShader: RadialGradient? = null
    private var cachedCityWarmth = -1f
    private var cachedCityDust = -1f
    private var cityWarmFilter: android.graphics.ColorMatrixColorFilter? = null
    private val cityColorMatrix = android.graphics.ColorMatrix()

    // Interactive clock dragging state
    private var isDraggingClock: Boolean = false
    private var lastClockCenterX: Float = 0f
    private var lastClockCenterY: Float = 0f

    // 300 ms lamp crossfade state
    private var targetLampOn: Boolean = true
    private var lampMix: Float = 1f
    private var lampFromMix: Float = 1f
    private var lampTransitionElapsed: Float = 0.30f
    private var lampTransitioning: Boolean = false

    // Smooth clock hide factor for home-screen page scroll-out
    private var smoothClockHideFactor: Float = 0f

    // Cached clock & weather strings (updated only when minute/values change)
    private var lastFormattedMinute = -1L
    private var lastFormat24h = false
    private var cachedHourText = "09"
    private var cachedMinText = "42"
    private var cachedTimeText = "09:42"
    private var cachedDateText = "MON · DEC 28"
    private val dateFormatter = SimpleDateFormat("EEE · MMM d", Locale.getDefault())

    private var lastWeatherTextKey = ""
    private var cachedWeatherLine = ""

    // Weather state snapped on first frame so wallpaper opens instantly on active weather
    private var weatherInitialized = false

    fun setLampState(on: Boolean, immediate: Boolean = false) {
        if (immediate) {
            targetLampOn = on
            lampMix = if (on) 1f else 0f
            lampTransitioning = false
            lampTransitionElapsed = LAMP_CROSSFADE_SEC
            return
        }
        if (on == targetLampOn && !lampTransitioning) return
        targetLampOn = on
        lampFromMix = lampMix
        lampTransitionElapsed = 0f
        lampTransitioning = true
    }

    fun isTargetLampOn(): Boolean = targetLampOn

    fun setDraggingClock(dragging: Boolean) {
        isDraggingClock = dragging
    }

    fun isClockHit(x: Float, y: Float): Boolean {
        if (lastClockHitRect.isEmpty) return false
        return lastClockHitRect.contains(x, y)
    }

    fun getClockNormalizedPosition(config: WallpaperConfig): Pair<Float, Float> =
        config.cafeClockXFraction to config.cafeClockYFraction

    fun screenToCafeClockFraction(screenX: Float, screenY: Float): Pair<Float, Float> {
        val w = lastFgRect.width().coerceAtLeast(1f)
        val h = lastFgRect.height().coerceAtLeast(1f)
        val nx = ((screenX - lastFgRect.left) / w)
            .coerceIn(WallpaperConfig.MIN_CAFE_CLOCK_X, WallpaperConfig.MAX_CAFE_CLOCK_X)
        val ny = ((screenY - lastFgRect.top) / h)
            .coerceIn(WallpaperConfig.MIN_CAFE_CLOCK_Y, WallpaperConfig.MAX_CAFE_CLOCK_Y)
        return nx to ny
    }

    fun wipeGlassAtScreenPoint(screenX: Float, screenY: Float) {
        val w = lastFgRect.width()
        val h = lastFgRect.height()
        if (w <= 1f || h <= 1f) return
        val nx = (screenX - lastFgRect.left) / w
        val ny = (screenY - lastFgRect.top) / h
        weatherEffects.wipeAtNormalized(nx, ny)
    }

    fun isLampHit(x: Float, y: Float): Boolean {
        val w = lastFgRect.width()
        val h = lastFgRect.height()
        if (w <= 1f || h <= 1f) return false
        val nx = (x - lastFgRect.left) / w
        val ny = (y - lastFgRect.top) / h
        val onDomeAndBulb = nx in 0.11f..0.53f && ny in 0.105f..0.275f
        val onRod = nx in 0.27f..0.37f && ny in 0.00f..0.12f
        return onDomeAndBulb || onRod
    }

    fun isBoardHit(x: Float, y: Float): Boolean {
        val w = lastFgRect.width()
        val h = lastFgRect.height()
        if (w <= 1f || h <= 1f) return false
        val nx = (x - lastFgRect.left) / w
        val ny = (y - lastFgRect.top) / h
        return nx in 0.025f..0.345f && ny in 0.285f..0.565f
    }

    fun isWindowGlassHit(x: Float, y: Float): Boolean {
        val w = lastFgRect.width()
        val h = lastFgRect.height()
        if (w <= 1f || h <= 1f) return false
        val nx = (x - lastFgRect.left) / w
        val ny = (y - lastFgRect.top) / h
        if (nx !in 0.415f..1.00f || ny !in 0.00f..0.795f) return false
        // Exclude lamp shade and mug/glass body so taps on lamp/mug don't count as wiping
        if (nx in 0.41f..0.53f && ny in 0.105f..0.275f) return false
        if (nx in 0.52f..0.85f && ny in 0.68f..0.80f) return false
        return true
    }

    fun stepAnimation(
        dtSeconds: Float,
        timeSeconds: Float,
        flickerIntensity: Float,
        targetClockHideFactor: Float,
        effectiveWeather: EffectiveWeatherState,
        sunlightMode: CafeSunlightMode = CafeSunlightMode.AUTO,
    ) {
        val dt = dtSeconds.coerceIn(0.001f, 0.05f)

        // Exact 300 ms smooth lamp ON/OFF crossfade
        if (lampTransitioning) {
            lampTransitionElapsed += dt
            val p = (lampTransitionElapsed / LAMP_CROSSFADE_SEC).coerceIn(0f, 1f)
            val eased = p * p * (3f - 2f * p)
            val targetMix = if (targetLampOn) 1f else 0f
            lampMix = lampFromMix + (targetMix - lampFromMix) * eased
            if (p >= 1f) {
                lampTransitioning = false
                lampMix = targetMix
            }
        } else if (targetLampOn) {
            val breathe = sin(timeSeconds * 1.4f) * 0.014f * flickerIntensity
            lampMix = (1f + breathe).coerceIn(0.94f, 1.0f)
        } else {
            lampMix = 0f
        }

        // Smooth home-screen scroll-out for clock
        val clampedTarget = targetClockHideFactor.coerceIn(-1.5f, 1.5f)
        val hideRate = 1f - exp(-dt * 13f).toFloat()
        smoothClockHideFactor += (clampedTarget - smoothClockHideFactor) * hideRate

        // Step weather crossfade, sunlight mode & particles
        if (!weatherInitialized) {
            weatherEffects.snapToWeather(effectiveWeather, sunlightMode)
            weatherInitialized = true
        } else {
            weatherEffects.step(dt, effectiveWeather, sunlightMode)
        }
    }

    fun draw(
        canvas: Canvas,
        width: Int,
        height: Int,
        config: WallpaperConfig,
        effectiveWeather: EffectiveWeatherState,
        batteryPercent: Int,
        isCharging: Boolean,
        parallaxX: Float,
        parallaxY: Float,
        timeSeconds: Float,
        density: Float,
    ) {
        if (width <= 0 || height <= 0) return
        val w = width.toFloat()
        val h = height.toFloat()

        // Gentle overscan guarantees zero bare edges on full tilt parallax
        val overscan = 0.08f + config.parallaxDepth * 0.045f
        val srcAspect = assets.roomOnBitmap.width.toFloat() / assets.roomOnBitmap.height.toFloat()
        val viewAspect = w / h

        val fgW: Float
        val fgH: Float
        if (viewAspect > srcAspect) {
            fgW = w * (1f + overscan)
            fgH = fgW / srcAspect
        } else {
            fgH = h * (1f + overscan)
            fgW = fgH * srcAspect
        }

        val fgAvailX = max(0f, (fgW - w) * 0.48f)
        val fgAvailY = max(0f, (fgH - h) * 0.46f)
        val maxShiftPx = min(w, h) * 0.026f * config.parallaxDepth

        val fgShiftX = (-parallaxX * maxShiftPx * 0.90f).coerceIn(-fgAvailX, fgAvailX)
        val fgShiftY = (-parallaxY * maxShiftPx * 0.62f).coerceIn(-fgAvailY, fgAvailY)
        val fgLeft = (w - fgW) * 0.5f + fgShiftX
        val fgTop = (h - fgH) * 0.5f + fgShiftY
        lastFgRect.set(fgLeft, fgTop, fgLeft + fgW, fgTop + fgH)

        // Position & scale cafe_city so the Cafe neon sign, street lamp, and swaying tree sit prominently in window
        val cityScale = 1.18f
        val cityW = fgW * cityScale
        val cityH = fgH * cityScale
        val cityShiftX = (parallaxX * maxShiftPx * 0.36f)
        val cityShiftY = (parallaxY * maxShiftPx * 0.25f)
        val rawCityLeft = fgLeft - fgW * 0.145f + cityShiftX
        val rawCityTop = fgTop - fgH * 0.145f + cityShiftY
        val cityLeft = rawCityLeft.coerceIn(w - cityW, 0f)
        val cityTop = rawCityTop.coerceIn(h - cityH, 0f)
        cityDstRect.set(cityLeft, cityTop, cityLeft + cityW, cityTop + cityH)

        // Exact window bounds for clipping outdoor & glass layers strictly outside the room
        windowClipRect.set(
            fgLeft + fgW * 0.402f,
            0f,
            w,
            min(h, fgTop + fgH * 0.800f),
        )

        val mix = lampMix.coerceIn(0f, 1f)
        val dayMix = weatherEffects.currentDayMix.coerceIn(0f, 1f)
        val nightMix = 1f - dayMix
        val windStrength = weatherEffects.currentWindStrength
        val summerWarmth = weatherEffects.currentSummerWarmth
        val dustMix = weatherEffects.currentDustMix.coerceIn(0f, 1f)

        // Safety backdrop
        canvas.drawColor(Color.rgb(8, 16, 40))

        // ==== LAYER 1: CITY (cafe_city with gently swaying outdoor tree mesh + sky/sun/clouds/weather) ====
        updateCityTreeMesh(cityDstRect, timeSeconds, windStrength)
        bitmapPaint.alpha = 255
        bitmapPaint.colorFilter = resolveCityWarmFilter(summerWarmth, dustMix)
        canvas.drawBitmapMesh(
            assets.cityBitmap,
            cityMeshCols,
            cityMeshRows,
            cityMeshVerts,
            0,
            null,
            0,
            bitmapPaint,
        )
        bitmapPaint.colorFilter = null

        canvas.save()
        canvas.clipRect(windowClipRect)
        weatherEffects.drawOutdoorAtmosphere(
            canvas = canvas,
            fgRect = lastFgRect,
            timeSeconds = timeSeconds,
            density = density,
        )

        // Brighten the Cafe neon sign, street lamp, glowing storefront windows & reflections at night!
        weatherEffects.drawCafeNightLights(
            canvas = canvas,
            cityDstRect = cityDstRect,
            timeSeconds = timeSeconds,
        )

        // ==== LAYER 2: CLOCK (+ optional small weather text) — STRICTLY BEHIND LAMP & FRAME FOR DEPTH! ====
        updateTimeCacheIfNeeded(config.use24Hour)
        val scrollAmount = abs(smoothClockHideFactor)
        val clockAlpha = (1f - scrollAmount * 1.45f).coerceIn(0f, 1f)
        if (clockAlpha > 0.01f) {
            val clockShiftX = -parallaxX * maxShiftPx * 0.24f - smoothClockHideFactor * w * 1.0f
            drawWindowClock(
                canvas = canvas,
                config = config,
                effectiveWeather = effectiveWeather,
                shiftX = clockShiftX,
                shiftY = -parallaxY * maxShiftPx * 0.18f,
                alphaScale = clockAlpha,
                lampMix = mix,
                dayMix = dayMix,
                density = density,
            )
        } else {
            lastClockHitRect.setEmpty()
        }

        // ==== LAYER 3: WINDOW RAIN AND FOG (wipeable fog/frost, glass drops, sill snow) ====
        weatherEffects.drawWindowGlassLayer(
            canvas = canvas,
            fgRect = lastFgRect,
            density = density,
        )
        canvas.restore()

        // ==== LAYER 4: ROOM (lamp ON/OFF 300ms crossfade + swaying indoor trailing plant mesh) ====
        updateRoomPlantMesh(lastFgRect, timeSeconds, windStrength)
        roomPaint.alpha = 255
        canvas.drawBitmapMesh(
            assets.roomOffBitmap,
            roomMeshCols,
            roomMeshRows,
            roomMeshVerts,
            0,
            null,
            0,
            roomPaint,
        )
        if (mix > 0.004f) {
            roomPaint.alpha = (mix * 255f).toInt().coerceIn(0, 255)
            canvas.drawBitmapMesh(
                assets.roomOnBitmap,
                roomMeshCols,
                roomMeshRows,
                roomMeshVerts,
                0,
                null,
                0,
                roomPaint,
            )
        }

        // Subtle warm daylight sunlight spill entering the room during daytime
        weatherEffects.drawIndoorSunlightOverlay(
            canvas = canvas,
            fgRect = lastFgRect,
            timeSeconds = timeSeconds,
        )

        // Subtle lightning ambient room glow during thunderstorm
        val lightningRoom = weatherEffects.lightningRoomAlpha
        if (lightningRoom > 0.008f) {
            lightningRoomPaint.color = Color.argb(
                (lightningRoom * 255f).toInt().coerceIn(0, 85),
                215,
                232,
                255,
            )
            canvas.drawRect(0f, 0f, w, h, lightningRoomPaint)
        }

        // Warm interior pendant bulb halo (richer & brighter at night for cozy ambience!)
        if (mix > 0.02f) {
            val bulbX = fgLeft + fgW * 0.317f
            val bulbY = fgTop + fgH * 0.236f
            val radius = fgW * (0.24f + nightMix * 0.06f)
            if (bulbShader == null || abs(cachedBulbShaderW - radius) > 2f) {
                cachedBulbShaderW = radius
                bulbShader = RadialGradient(
                    0f, 0f, radius,
                    intArrayOf(
                        Color.argb(122, 255, 226, 142),
                        Color.argb(42, 255, 182, 80),
                        Color.TRANSPARENT,
                    ),
                    floatArrayOf(0f, 0.45f, 1f),
                    Shader.TileMode.CLAMP,
                )
            }
            glowPaint.shader = bulbShader
            glowPaint.alpha = (mix * (180f + nightMix * 75f)).toInt().coerceIn(0, 255)
            canvas.save()
            canvas.translate(bulbX, bulbY)
            canvas.drawCircle(0f, 0f, radius, glowPaint)
            canvas.restore()
            glowPaint.shader = null
        }

        // Perspective chalkboard text + smiley on the blank wooden board
        details.drawBoardText(
            canvas = canvas,
            fgRect = lastFgRect,
            text = config.cafeBoardText,
            lampVisualMix = mix,
        )

        // ==== LAYER 4B: COZY HOT COFFEE MUG (rim shimmer + battery gauge + charging coaster ring) ====
        details.drawCoffeeMugAccents(
            canvas = canvas,
            fgRect = lastFgRect,
            batteryPercent = batteryPercent,
            isCharging = isCharging,
            lampVisualMix = mix,
            dayMix = dayMix,
            timeSeconds = timeSeconds,
            density = density,
        )

        // Front level gauge stays warm coffee amber across day & night
        details.drawMugBatteryGauge(
            canvas = canvas,
            fgRect = lastFgRect,
            batteryPercent = batteryPercent,
            isCharging = isCharging,
            lampVisualMix = mix,
            dayMix = dayMix,
            timeSeconds = timeSeconds,
            density = density,
        )

        // ==== LAYER 5: ALWAYS-VISIBLE RISING COFFEE STEAM AND OPTIONAL DESK CAT ====
        details.drawMugSteam(
            canvas = canvas,
            fgRect = lastFgRect,
            batteryPercent = batteryPercent,
            timeSeconds = timeSeconds,
            lampVisualMix = mix,
            dayMix = dayMix,
            density = density,
        )
        if (config.cafeShowCat) {
            details.drawDeskCat(
                canvas = canvas,
                fgRect = lastFgRect,
                isCharging = isCharging,
                lampVisualMix = mix,
                timeSeconds = timeSeconds,
                density = density,
            )
        }

        // Subtle drag guide box drawn ONLY while user is actively dragging the clock
        if (isDraggingClock && !lastClockHitRect.isEmpty) {
            dragHintPaint.color = Color.argb(165, 255, 240, 198)
            dragHintPaint.strokeWidth = 1.6f * density
            canvas.drawRoundRect(
                lastClockHitRect,
                14f * density,
                14f * density,
                dragHintPaint,
            )
        }
    }

    /**
     * Animates the outdoor tree canopies visibly in the breeze using zero-allocation mesh deformation.
     * Matches cafe_city.png precisely:
     *  - Upper left/center main tree branches extending right into the visible window (u=0.36..0.84, v=0.02..0.46)
     *  - Lower left tree edge (u=0.36..0.54, v=0.40..0.66)
     *  - Smaller leafy tree right of the street lamp (u=0.88..1.00, v=0.44..0.59)
     * Apartment buildings, "Cafe" neon sign, street lamp pole, and road stay strictly locked!
     */
    private fun updateCityTreeMesh(dst: RectF, timeSeconds: Float, windStrength: Float) {
        val left = dst.left
        val top = dst.top
        val cw = dst.width()
        val ch = dst.height()
        val amp = cw * 0.026f * windStrength.coerceIn(0.65f, 1.85f)

        var idx = 0
        for (r in 0..cityMeshRows) {
            val v = r.toFloat() / cityMeshRows
            val baseY = top + v * ch
            for (c in 0..cityMeshCols) {
                val u = c.toFloat() / cityMeshCols
                val baseX = left + u * cw

                // Strictly lock the right apartment towers, cafe facade, neon sign, lamp & road
                val inBuilding = (u >= 0.82f && v >= 0.25f) ||
                    (u >= 0.67f && v >= 0.34f) ||
                    (u >= 0.56f && v >= 0.44f) ||
                    (v >= 0.66f)

                val weight: Float = if (c == 0 || c == cityMeshCols || r == 0 || r == cityMeshRows) {
                    0f
                } else if (u >= 0.87f && v in 0.43f..0.59f) {
                    // Right foreground tree foliage next to street lamp
                    val uW = sin(((u - 0.87f) / 0.13f).coerceIn(0f, 1f) * Math.PI.toFloat())
                    val vW = sin(((v - 0.43f) / 0.16f).coerceIn(0f, 1f) * Math.PI.toFloat())
                    uW * vW * 0.72f
                } else if (inBuilding) {
                    0f
                } else {
                    // Main lush tree canopy visible through the window glass
                    val upperCanopy = if (u in 0.20f..0.85f && v in 0.02f..0.46f) {
                        val rightFade = 1f - ((u - 0.68f) / 0.18f).coerceIn(0f, 1f)
                        val botFade = 1f - ((v - 0.30f) / 0.16f).coerceIn(0f, 1f)
                        val topFade = (v / 0.06f).coerceIn(0f, 1f)
                        rightFade * botFade * topFade
                    } else {
                        0f
                    }
                    val midLeftCanopy = if (u in 0.20f..0.58f && v in 0.25f..0.64f) {
                        val rightFade = 1f - ((u - 0.44f) / 0.15f).coerceIn(0f, 1f)
                        val botFade = 1f - ((v - 0.50f) / 0.14f).coerceIn(0f, 1f)
                        rightFade * botFade * 0.88f
                    } else {
                        0f
                    }
                    max(upperCanopy, midLeftCanopy).coerceIn(0f, 1f)
                }

                val swayX: Float
                val swayY: Float
                if (weight > 0.01f) {
                    val wave1 = sin(timeSeconds * 1.45f + u * 5.2f + v * 3.8f)
                    val wave2 = sin(timeSeconds * 0.72f + v * 2.4f) * 0.48f
                    swayX = (wave1 + wave2) * amp * weight
                    swayY = sin(timeSeconds * 1.85f + u * 4.1f + 0.9f) * amp * 0.32f * weight
                } else {
                    swayX = 0f
                    swayY = 0f
                }

                cityMeshVerts[idx++] = baseX + swayX
                cityMeshVerts[idx++] = baseY + swayY
            }
        }
    }

    /**
     * Animates the indoor trailing vine plant visibly in the upper-left corner of cafe_on/off
     * while keeping the straight pendant lamp stem (u>=0.295), wooden board, window frame, and desk locked!
     */
    private fun updateRoomPlantMesh(dst: RectF, timeSeconds: Float, windStrength: Float) {
        val left = dst.left
        val top = dst.top
        val rw = dst.width()
        val rh = dst.height()
        val amp = rw * 0.022f * (0.75f + windStrength * 0.28f)

        var idx = 0
        for (r in 0..roomMeshRows) {
            val v = r.toFloat() / roomMeshRows
            val baseY = top + v * rh
            for (c in 0..roomMeshCols) {
                val u = c.toFloat() / roomMeshCols
                val baseX = left + u * rw

                val weight: Float = if (c == 0 || c == roomMeshCols || r == 0 || r == roomMeshRows) {
                    0f
                } else {
                    // Hanging trailing vine leaves below shelf (u=0.04..0.28, v=0.09..0.26)
                    val vineMask = if (u in 0.04f..0.28f && v in 0.09f..0.265f) {
                        val uW = sin(((u - 0.04f) / 0.24f).coerceIn(0f, 1f) * Math.PI.toFloat())
                        val topHang = ((v - 0.09f) / 0.07f).coerceIn(0f, 1f)
                        val botFade = 1f - ((v - 0.225f) / 0.04f).coerceIn(0f, 1f)
                        // Slightly softer amplitude where right leaves brush past the dark lamp shade
                        val lampGuard = if (u > 0.19f) 0.62f else 1.0f
                        uW * topHang * botFade * lampGuard
                    } else {
                        0f
                    }
                    // Upper potted plant foliage above shelf (u=0.01..0.25, v=0.01..0.095)
                    val topLeafMask = if (u in 0.01f..0.26f && v in 0.01f..0.095f) {
                        val uW = sin(((u - 0.01f) / 0.25f).coerceIn(0f, 1f) * Math.PI.toFloat())
                        val vW = sin(((v - 0.01f) / 0.085f).coerceIn(0f, 1f) * Math.PI.toFloat())
                        uW * vW * 0.90f
                    } else {
                        0f
                    }
                    max(vineMask, topLeafMask).coerceIn(0f, 1f)
                }

                val swayX: Float
                val swayY: Float
                if (weight > 0.01f) {
                    val phase = timeSeconds * 1.35f + v * 7.2f + u * 4.2f
                    val gust = sin(timeSeconds * 0.68f + u * 3.0f) * 0.35f
                    swayX = (sin(phase) + gust) * amp * weight
                    swayY = sin(phase * 1.45f + 1.1f) * amp * 0.30f * weight
                } else {
                    swayX = 0f
                    swayY = 0f
                }

                roomMeshVerts[idx++] = baseX + swayX
                roomMeshVerts[idx++] = baseY + swayY
            }
        }
    }

    private fun drawWindowClock(
        canvas: Canvas,
        config: WallpaperConfig,
        effectiveWeather: EffectiveWeatherState,
        shiftX: Float,
        shiftY: Float,
        alphaScale: Float,
        lampMix: Float,
        dayMix: Float,
        density: Float,
    ) {
        val alphaInt = (alphaScale * 255f).toInt().coerceIn(0, 255)
        val fgW = lastFgRect.width()
        val fgH = lastFgRect.height()

        // Default position sits cleanly behind the right edge of the pendant lamp dome for true depth!
        val centerX = lastFgRect.left + fgW * config.cafeClockXFraction + shiftX
        val clockY = lastFgRect.top + fgH * config.cafeClockYFraction + shiftY
        lastClockCenterX = centerX
        lastClockCenterY = clockY
        val scale = config.clockScale

        // Luminous gradient + blending palette tuned for unmistakable clarity in both Day & Night
        val topGradColor = Color.argb(
            alphaInt,
            (248 + dayMix * 7).toInt().coerceAtMost(255),
            (250 + dayMix * 3).toInt().coerceAtMost(255),
            (255 - lampMix * 10 * (1f - dayMix)).toInt().coerceAtLeast(238),
        )
        val midGradColor = Color.argb(
            (alphaScale * 242f).toInt().coerceIn(0, 255),
            (226 + lampMix * 26 * (1f - dayMix) + dayMix * 22).toInt().coerceAtMost(255),
            (236 + dayMix * 8 - lampMix * 10 * (1f - dayMix)).toInt().coerceIn(210, 255),
            (255 - lampMix * 56 * (1f - dayMix) - dayMix * 14).toInt().coerceAtLeast(185),
        )
        val botGradColor = Color.argb(
            (alphaScale * 222f).toInt().coerceIn(0, 255),
            (172 + lampMix * 78 * (1f - dayMix) + dayMix * 18).toInt().coerceAtMost(255),
            (208 - lampMix * 12 * (1f - dayMix) + dayMix * 20).toInt().coerceIn(170, 255),
            (252 - lampMix * 110 * (1f - dayMix) - dayMix * 8).toInt().coerceAtLeast(132),
        )

        val shadowColor = Color.argb(
            (alphaScale * (148f + dayMix * 36f)).toInt().coerceIn(0, 195),
            6,
            14,
            34,
        )
        val haloColor = Color.argb(
            (alphaScale * (96f + dayMix * 28f)).toInt().coerceIn(0, 130),
            10,
            18,
            40,
        )

        val hitPadX = 24f * density
        val hitPadY = 20f * density
        val bottomY: Float

        when (config.clockStyle) {
            ClockStyle.CLASSIC -> {
                val textSize = fgW * 0.168f * scale
                clockPaint.typeface = outfitBold
                clockPaint.textSize = textSize
                clockPaint.letterSpacing = -0.02f
                clockPaint.getTextBounds(cachedTimeText, 0, cachedTimeText.length, clockBounds)
                val baseline = clockY + clockBounds.height() * 0.38f

                // Soft dark halo outline + drop shadow guarantee clear legibility over sunlit sky or tree
                clockGlowPaint.typeface = outfitBold
                clockGlowPaint.textSize = textSize
                clockGlowPaint.letterSpacing = -0.02f
                clockGlowPaint.strokeWidth = 6f * density
                clockGlowPaint.color = haloColor
                canvas.drawText(cachedTimeText, centerX, baseline, clockGlowPaint)

                clockShadowPaint.set(clockPaint)
                clockShadowPaint.shader = null
                clockShadowPaint.color = shadowColor
                canvas.drawText(cachedTimeText, centerX, baseline + textSize * 0.045f, clockShadowPaint)

                clockPaint.shader = LinearGradient(
                    centerX - clockBounds.width() * 0.2f,
                    baseline - clockBounds.height() * 1.05f,
                    centerX + clockBounds.width() * 0.2f,
                    baseline + textSize * 0.08f,
                    intArrayOf(topGradColor, midGradColor, botGradColor),
                    floatArrayOf(0f, 0.56f, 1f),
                    Shader.TileMode.CLAMP,
                )
                canvas.drawText(cachedTimeText, centerX, baseline, clockPaint)
                clockPaint.shader = null

                val topBound = baseline - clockBounds.height()
                if (config.showDate) {
                    val dateSize = fgW * 0.027f * scale.coerceIn(0.85f, 1.15f)
                    datePaint.textSize = dateSize
                    datePaint.color = shadowColor
                    canvas.drawText(cachedDateText, centerX, topBound - dateSize * 0.85f + 1.5f * density, datePaint)
                    datePaint.color = Color.argb((alphaScale * 238f).toInt(), 246, 249, 255)
                    canvas.drawText(cachedDateText, centerX, topBound - dateSize * 0.85f, datePaint)
                }
                lastClockHitRect.set(
                    centerX - clockBounds.width() * 0.54f - hitPadX,
                    topBound - hitPadY - if (config.showDate) fgW * 0.04f else 0f,
                    centerX + clockBounds.width() * 0.54f + hitPadX,
                    baseline + hitPadY,
                )
                bottomY = baseline + fgH * 0.028f
            }

            ClockStyle.STACKED -> {
                val textSize = fgW * 0.188f * scale
                clockPaint.typeface = outfitBold
                clockPaint.textSize = textSize
                clockPaint.letterSpacing = 0.02f
                val lineH = textSize * 0.80f
                val topBase = clockY - lineH * 0.12f
                val botBase = topBase + lineH

                clockGlowPaint.typeface = outfitBold
                clockGlowPaint.textSize = textSize
                clockGlowPaint.letterSpacing = 0.02f
                clockGlowPaint.strokeWidth = 6f * density
                clockGlowPaint.color = haloColor
                canvas.drawText(cachedHourText, centerX, topBase, clockGlowPaint)
                canvas.drawText(cachedMinText, centerX, botBase, clockGlowPaint)

                clockShadowPaint.set(clockPaint)
                clockShadowPaint.shader = null
                clockShadowPaint.color = shadowColor
                canvas.drawText(cachedHourText, centerX, topBase + textSize * 0.042f, clockShadowPaint)
                canvas.drawText(cachedMinText, centerX, botBase + textSize * 0.042f, clockShadowPaint)

                clockPaint.shader = LinearGradient(
                    centerX,
                    topBase - textSize * 0.80f,
                    centerX,
                    botBase + textSize * 0.08f,
                    intArrayOf(topGradColor, midGradColor, botGradColor),
                    floatArrayOf(0f, 0.52f, 1f),
                    Shader.TileMode.CLAMP,
                )
                canvas.drawText(cachedHourText, centerX, topBase, clockPaint)
                canvas.drawText(cachedMinText, centerX, botBase, clockPaint)
                clockPaint.shader = null

                if (config.showDate) {
                    val dateSize = fgW * 0.026f * scale.coerceIn(0.85f, 1.15f)
                    datePaint.textSize = dateSize
                    datePaint.color = shadowColor
                    canvas.drawText(cachedDateText, centerX, topBase - textSize * 0.82f + 1.5f * density, datePaint)
                    datePaint.color = Color.argb((alphaScale * 234f).toInt(), 246, 249, 255)
                    canvas.drawText(cachedDateText, centerX, topBase - textSize * 0.82f, datePaint)
                }
                val halfW = textSize * 0.65f
                lastClockHitRect.set(
                    centerX - halfW - hitPadX,
                    topBase - textSize * 0.85f - hitPadY,
                    centerX + halfW + hitPadX,
                    botBase + hitPadY,
                )
                bottomY = botBase + fgH * 0.030f
            }

            ClockStyle.MINIMAL -> {
                val textSize = fgW * 0.156f * scale
                clockPaint.typeface = outfitNormal
                clockPaint.textSize = textSize
                clockPaint.letterSpacing = 0.06f
                clockPaint.getTextBounds(cachedTimeText, 0, cachedTimeText.length, clockBounds)
                val baseline = clockY + clockBounds.height() * 0.36f

                clockGlowPaint.typeface = outfitNormal
                clockGlowPaint.textSize = textSize
                clockGlowPaint.letterSpacing = 0.06f
                clockGlowPaint.strokeWidth = 5f * density
                clockGlowPaint.color = haloColor
                canvas.drawText(cachedTimeText, centerX, baseline, clockGlowPaint)

                clockShadowPaint.set(clockPaint)
                clockShadowPaint.shader = null
                clockShadowPaint.color = shadowColor
                canvas.drawText(cachedTimeText, centerX, baseline + textSize * 0.035f, clockShadowPaint)

                clockPaint.shader = LinearGradient(
                    centerX,
                    baseline - clockBounds.height(),
                    centerX,
                    baseline + textSize * 0.06f,
                    intArrayOf(topGradColor, midGradColor, botGradColor),
                    floatArrayOf(0f, 0.56f, 1f),
                    Shader.TileMode.CLAMP,
                )
                canvas.drawText(cachedTimeText, centerX, baseline, clockPaint)
                clockPaint.shader = null

                val topBound = baseline - clockBounds.height()
                if (config.showDate) {
                    val dateSize = fgW * 0.025f * scale.coerceIn(0.85f, 1.15f)
                    datePaint.textSize = dateSize
                    datePaint.color = shadowColor
                    canvas.drawText(cachedDateText, centerX, topBound - dateSize * 0.95f + 1.5f * density, datePaint)
                    datePaint.color = Color.argb((alphaScale * 228f).toInt(), 242, 246, 255)
                    canvas.drawText(cachedDateText, centerX, topBound - dateSize * 0.95f, datePaint)
                }
                lastClockHitRect.set(
                    centerX - clockBounds.width() * 0.54f - hitPadX,
                    topBound - hitPadY - if (config.showDate) fgW * 0.04f else 0f,
                    centerX + clockBounds.width() * 0.54f + hitPadX,
                    baseline + hitPadY,
                )
                bottomY = baseline + fgH * 0.026f
            }
        }

        // Small city, temperature, and condition text near the clock (with on/off switch)
        if (config.cafeShowWeatherText) {
            updateWeatherLineIfNeeded(effectiveWeather)
            if (cachedWeatherLine.isNotEmpty()) {
                val weatherSize = fgW * 0.024f * scale.coerceIn(0.88f, 1.15f)
                weatherTextPaint.textSize = weatherSize
                weatherTextPaint.color = shadowColor
                canvas.drawText(cachedWeatherLine, centerX, bottomY + weatherSize * 0.09f, weatherTextPaint)
                weatherTextPaint.color = Color.argb((alphaScale * 240f).toInt(), 246, 249, 255)
                canvas.drawText(cachedWeatherLine, centerX, bottomY, weatherTextPaint)
            }
        }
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

    private fun updateWeatherLineIfNeeded(state: EffectiveWeatherState) {
        val roundedTemp = state.temperatureC.toInt()
        val key = "${state.cityName}|$roundedTemp|${state.label}|${state.hasLiveTemp}"
        if (key == lastWeatherTextKey) return
        lastWeatherTextKey = key
        val tempPart = if (state.hasLiveTemp) "$roundedTemp°C" else "--°C"
        cachedWeatherLine = if (state.cityName.isNotBlank()) {
            "${state.cityName} · $tempPart · ${state.label}"
        } else {
            "$tempPart · ${state.label}"
        }
    }

    private fun resolveCityWarmFilter(
        summerWarmth: Float,
        dustMix: Float,
    ): android.graphics.ColorMatrixColorFilter? {
        val warm = max(summerWarmth, dustMix).coerceIn(0f, 1f)
        if (warm < 0.04f) return null
        if (cityWarmFilter == null || abs(cachedCityWarmth - warm) > 0.02f || abs(cachedCityDust - dustMix) > 0.02f) {
            cachedCityWarmth = warm
            cachedCityDust = dustMix
            val rScale = 1.0f + warm * 0.34f + dustMix * 0.14f
            val gScale = 1.0f + warm * 0.14f - dustMix * 0.02f
            val bScale = (1.0f - warm * 0.36f - dustMix * 0.16f).coerceAtLeast(0.45f)
            val rOff = warm * 26f + dustMix * 16f
            val gOff = warm * 12f
            val bOff = -warm * 14f - dustMix * 10f
            cityColorMatrix.set(
                floatArrayOf(
                    rScale, 0f, 0f, 0f, rOff,
                    0f, gScale, 0f, 0f, gOff,
                    0f, 0f, bScale, 0f, bOff,
                    0f, 0f, 0f, 1f, 0f,
                )
            )
            cityWarmFilter = android.graphics.ColorMatrixColorFilter(cityColorMatrix)
        }
        return cityWarmFilter
    }

    fun release() {
        weatherEffects.release()
        assets.release()
    }

    companion object {
        private const val LAMP_CROSSFADE_SEC = 0.30f // Exact 300 ms lamp ON/OFF crossfade
    }
}
