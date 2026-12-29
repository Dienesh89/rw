package com.example.wallpaper

import android.graphics.BlendMode
import android.graphics.Bitmap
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
import android.os.Build
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * Zero-allocation outdoor weather & wipeable window glass engine for Rainy Cafe Desk.
 * Supports smooth 2-second crossfade between weather states and wind-slanted particles.
 *
 * Effects strictly stay outside/on the window glass:
 *  - Clear: stars & moon at night, soft sun glow by day
 *  - Cloudy: drifting layered clouds, slightly dull light
 *  - Drizzle/Rain: weather-code intensity, rain streaks, glass drops, road ripples
 *  - Thunderstorm: heavy rain + gentle lightning (also returns ambient room flash alpha)
 *  - Fog: thick drifting mist banks
 *  - Dust: brown-orange haze, flying dust particles & leaves
 *  - Cold (<10°C) / Snow: snowflakes, snow buildup on sill/roofs/tree, wipeable corner frost
 */
class CafeWeatherEffects {
    // Smoothed weights for 2-second weather crossfade
    private var wClear = 0f
    private var wCloudy = 0f
    private var wRain = 1f
    private var wStorm = 0f
    private var wFog = 0f
    private var wDust = 0f
    private var wSnow = 0f
    private var smoothRainIntensity = 0.72f
    private var smoothDayMix = 0f // 0 = night, 1 = day
    private var smoothWindKmh = 14f
    private var smoothSunBright = 0.6f
    private var smoothSunHazy = 0.2f
    private var smoothSunMinimal = 0.2f
    private var smoothHeatMix = 0f // 0 = cool/mild, 1 = blazing hot summer (>=34C or Dust)

    val currentDayMix: Float get() = smoothDayMix
    val currentWindStrength: Float get() = (smoothWindKmh / 28f).coerceIn(0.35f, 1.85f)
    val currentDustMix: Float get() = wDust
    val currentSummerWarmth: Float
        get() = (smoothDayMix * max(smoothHeatMix, max(wDust * 0.98f, wClear * 0.58f * (1f - wSnow)))).coerceIn(0f, 1f)

    // Snow accumulation (0..1) builds slowly while snowing/cold
    private var snowAccumulation = 0f

    // Gentle lightning state
    private var lightningTimer = 6.5f
    private var lightningFlash = 0f
    var lightningRoomAlpha: Float = 0f
        private set

    // Wipeable window fog & corner frost masks (128x224 each — tiny ~112 KB buffers for 1-2GB RAM phones)
    private val maskW = 128
    private val maskH = 224
    private val fogMaskBitmap: Bitmap = Bitmap.createBitmap(maskW, maskH, Bitmap.Config.ARGB_8888)
    private val fogMaskCanvas = Canvas(fogMaskBitmap)
    private val frostMaskBitmap: Bitmap = Bitmap.createBitmap(maskW, maskH, Bitmap.Config.ARGB_8888)
    private val frostMaskCanvas = Canvas(frostMaskBitmap)
    private val wipeEraserPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val wipeClearXfer = PorterDuffXfermode(PorterDuff.Mode.DST_OUT)
    private val fogRegenPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val frostRegenPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fogDrawPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val fogSrcRect = Rect(0, 0, maskW, maskH)
    private var fogRegenAccum = 0f
    private var fogInitialized = false

    // Wiped-path tracking so fog returns smoothly after ~8 seconds
    private val wipeMax = 20
    private val wipeX = FloatArray(wipeMax)
    private val wipeY = FloatArray(wipeMax)
    private val wipeR = FloatArray(wipeMax)
    private val wipeAge = FloatArray(wipeMax) { 99f }
    private var wipeCursor = 0
    private var lastWipeMaskDirty = false

    // Reusable paints & buffers (zero allocations in draw loop!)
    private val fxPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val additivePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val cloudPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val tempRect = RectF()
    private val tempSrcRect = Rect()
    private val tempPath = Path()
    private var cachedGlowRadius = -1f
    private var moonGlowShader: RadialGradient? = null
    private var sunGlowShader: RadialGradient? = null
    private var sunCoreShader: RadialGradient? = null
    private var cachedLampGlowR = -1f
    private var lampCoreShader: RadialGradient? = null
    private var warmBloomShader: RadialGradient? = null

    // Pre-rendered painterly multi-puff cloud bitmaps (zero per-frame oval ugliness!)
    private val cloudBitmapCount = 4
    private val cloudBitmaps = arrayOfNulls<Bitmap>(cloudBitmapCount)
    private val cloudDayLightFilter = ColorMatrixColorFilter(
        floatArrayOf(
            1.02f, 0f, 0f, 0f, 18f,
            0f, 1.00f, 0f, 0f, 16f,
            0f, 0f, 1.02f, 0f, 18f,
            0f, 0f, 0f, 1f, 0f,
        ),
    )
    private val cloudHazyFilter = ColorMatrixColorFilter(
        floatArrayOf(
            1.05f, 0f, 0f, 0f, 22f,
            0f, 0.96f, 0f, 0f, 12f,
            0f, 0f, 0.84f, 0f, 0f,
            0f, 0f, 0f, 1f, 0f,
        ),
    )
    private val cloudStormFilter = ColorMatrixColorFilter(
        floatArrayOf(
            0.34f, 0f, 0f, 0f, 8f,
            0f, 0.39f, 0f, 0f, 12f,
            0f, 0f, 0.54f, 0f, 22f,
            0f, 0f, 0f, 1f, 0f,
        ),
    )
    private val cloudNightFilter = ColorMatrixColorFilter(
        floatArrayOf(
            0.46f, 0f, 0f, 0f, 10f,
            0f, 0.56f, 0f, 0f, 18f,
            0f, 0f, 0.84f, 0f, 34f,
            0f, 0f, 0f, 1f, 0f,
        ),
    )
    private val cloudSummerFilter = ColorMatrixColorFilter(
        floatArrayOf(
            1.12f, 0f, 0f, 0f, 26f,
            0f, 1.02f, 0f, 0f, 14f,
            0f, 0f, 0.82f, 0f, -6f,
            0f, 0f, 0f, 1f, 0f,
        ),
    )

    // Pre-rendered ultra-soft feathered fog bank bitmaps (zero hard oval edges!)
    private val fogBankCount = 3
    private val fogBankBitmaps = arrayOfNulls<Bitmap>(fogBankCount)
    private val fogBankPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val fogBankSrcRect = Rect()
    private val fogDayFilter = ColorMatrixColorFilter(
        floatArrayOf(
            0.96f, 0f, 0f, 0f, 22f,
            0f, 0.98f, 0f, 0f, 24f,
            0f, 0f, 1.00f, 0f, 26f,
            0f, 0f, 0f, 1f, 0f,
        ),
    )
    private val fogNightFilter = ColorMatrixColorFilter(
        floatArrayOf(
            0.52f, 0f, 0f, 0f, 10f,
            0f, 0.60f, 0f, 0f, 18f,
            0f, 0f, 0.78f, 0f, 34f,
            0f, 0f, 0f, 1f, 0f,
        ),
    )
    private val fogDustFilter = ColorMatrixColorFilter(
        floatArrayOf(
            1.18f, 0f, 0f, 0f, 32f,
            0f, 0.84f, 0f, 0f, 12f,
            0f, 0f, 0.44f, 0f, -8f,
            0f, 0f, 0f, 1f, 0f,
        ),
    )
    private val fogScrollOffsets = FloatArray(4) { it * 0.27f }

    // Pre-allocated particle pools
    private val starCount = 46
    private val starX = FloatArray(starCount)
    private val starY = FloatArray(starCount)
    private val starR = FloatArray(starCount)
    private val starPhase = FloatArray(starCount)

    private val rainCount = 96
    private val rainX = FloatArray(rainCount)
    private val rainY = FloatArray(rainCount)
    private val rainSpeed = FloatArray(rainCount)
    private val rainLen = FloatArray(rainCount)

    private val glassDropCount = 34
    private val dropX = FloatArray(glassDropCount)
    private val dropY = FloatArray(glassDropCount)
    private val dropR = FloatArray(glassDropCount)
    private val dropSpeed = FloatArray(glassDropCount)
    private val dropPhase = FloatArray(glassDropCount)

    private val rippleCount = 14
    private val ripX = FloatArray(rippleCount)
    private val ripY = FloatArray(rippleCount)
    private val ripPhase = FloatArray(rippleCount)
    private val ripSpeed = FloatArray(rippleCount)

    private val snowCount = 78
    private val snowX = FloatArray(snowCount)
    private val snowY = FloatArray(snowCount)
    private val snowR = FloatArray(snowCount)
    private val snowSpeed = FloatArray(snowCount)
    private val snowPhase = FloatArray(snowCount)

    private val dustCount = 92
    private val dustX = FloatArray(dustCount)
    private val dustY = FloatArray(dustCount)
    private val dustR = FloatArray(dustCount)
    private val dustSpeed = FloatArray(dustCount)
    private val dustPhase = FloatArray(dustCount)
    private val dustDepth = FloatArray(dustCount)

    private val leafCount = 16
    private val leafX = FloatArray(leafCount)
    private val leafY = FloatArray(leafCount)
    private val leafSpeed = FloatArray(leafCount)
    private val leafPhase = FloatArray(leafCount)
    private val leafSize = FloatArray(leafCount)

    private val cloudCount = 6
    private val cloudX = FloatArray(cloudCount)
    private val cloudY = FloatArray(cloudCount)
    private val cloudW = FloatArray(cloudCount)
    private val cloudH = FloatArray(cloudCount)
    private val cloudSpeed = FloatArray(cloudCount)
    private val cloudVariant = IntArray(cloudCount)
    private val cloudAlphaScale = FloatArray(cloudCount)

    init {
        val rng = Random(20261229)
        for (i in 0 until starCount) {
            starX[i] = 0.43f + rng.nextFloat() * 0.56f
            starY[i] = 0.02f + rng.nextFloat() * 0.42f
            starR[i] = 0.9f + rng.nextFloat() * 1.9f
            starPhase[i] = rng.nextFloat() * 6.28318f
        }
        for (i in 0 until rainCount) {
            rainX[i] = rng.nextFloat() * 1.25f + 0.30f
            rainY[i] = rng.nextFloat() * 0.85f
            rainSpeed[i] = 0.95f + rng.nextFloat() * 0.75f
            rainLen[i] = 0.028f + rng.nextFloat() * 0.042f
        }
        for (i in 0 until glassDropCount) {
            dropX[i] = 0.435f + rng.nextFloat() * 0.545f
            dropY[i] = rng.nextFloat() * 0.78f
            dropR[i] = 1.6f + rng.nextFloat() * 3.0f
            dropSpeed[i] = 0.025f + rng.nextFloat() * 0.075f
            dropPhase[i] = rng.nextFloat() * 6.28318f
        }
        for (i in 0 until rippleCount) {
            ripX[i] = 0.47f + rng.nextFloat() * 0.51f
            ripY[i] = 0.715f + rng.nextFloat() * 0.075f
            ripPhase[i] = rng.nextFloat()
            ripSpeed[i] = 0.65f + rng.nextFloat() * 0.55f
        }
        for (i in 0 until snowCount) {
            snowX[i] = 0.38f + rng.nextFloat() * 0.68f
            snowY[i] = rng.nextFloat() * 0.80f
            snowR[i] = 1.4f + rng.nextFloat() * 2.8f
            snowSpeed[i] = 0.08f + rng.nextFloat() * 0.11f
            snowPhase[i] = rng.nextFloat() * 6.28318f
        }
        for (i in 0 until dustCount) {
            dustX[i] = 0.36f + rng.nextFloat() * 0.72f
            dustY[i] = rng.nextFloat() * 0.79f
            val depth = rng.nextFloat()
            dustDepth[i] = depth
            dustR[i] = 1.1f + depth * 3.1f
            dustSpeed[i] = 0.08f + depth * 0.28f
            dustPhase[i] = rng.nextFloat() * 6.28318f
        }
        for (i in 0 until leafCount) {
            leafX[i] = 0.36f + rng.nextFloat() * 0.74f
            leafY[i] = 0.04f + rng.nextFloat() * 0.72f
            leafSpeed[i] = 0.14f + rng.nextFloat() * 0.20f
            leafPhase[i] = rng.nextFloat() * 6.28318f
            leafSize[i] = 4.2f + rng.nextFloat() * 4.4f
        }
        for (i in 0 until cloudCount) {
            cloudX[i] = 0.34f + i * 0.19f
            cloudY[i] = when (i % 3) {
                0 -> 0.03f
                1 -> 0.115f
                else -> 0.21f
            }
            cloudW[i] = 0.30f + (i % 3) * 0.075f
            cloudH[i] = 0.10f + (i % 2) * 0.035f
            cloudSpeed[i] = 0.009f + (i % 3) * 0.0045f
            cloudVariant[i] = i % cloudBitmapCount
            cloudAlphaScale[i] = 0.62f + (i % 3) * 0.16f
        }

        buildPainterlyCloudBitmaps()
        buildSoftFogBankBitmaps()
        resetFogMask()
    }

    /**
     * Generates soft, volumetric, multi-layered cloud bitmaps once during initialization.
     * Uses overlapping radial puffs, a softly shaded cloud base, and luminous sunlit crests
     * so clouds look natural and atmospheric instead of flat ovals.
     */
    private fun buildPainterlyCloudBitmaps() {
        val cw = 260
        val ch = 120
        val layouts = arrayOf(
            // (cxFrac, cyFrac, rxFrac, ryFrac, brightness)
            floatArrayOf(
                0.24f, 0.66f, 0.20f, 0.20f, 0.86f,
                0.46f, 0.64f, 0.26f, 0.22f, 0.84f,
                0.70f, 0.67f, 0.22f, 0.19f, 0.85f,
                0.34f, 0.48f, 0.18f, 0.24f, 0.96f,
                0.53f, 0.38f, 0.22f, 0.30f, 1.00f,
                0.68f, 0.50f, 0.16f, 0.21f, 0.95f,
            ),
            floatArrayOf(
                0.22f, 0.68f, 0.19f, 0.18f, 0.85f,
                0.50f, 0.67f, 0.30f, 0.20f, 0.83f,
                0.78f, 0.68f, 0.18f, 0.17f, 0.84f,
                0.30f, 0.53f, 0.15f, 0.20f, 0.95f,
                0.46f, 0.42f, 0.21f, 0.26f, 1.00f,
                0.65f, 0.46f, 0.18f, 0.24f, 0.97f,
            ),
            floatArrayOf(
                0.28f, 0.68f, 0.22f, 0.18f, 0.83f,
                0.56f, 0.65f, 0.26f, 0.21f, 0.84f,
                0.76f, 0.69f, 0.16f, 0.16f, 0.86f,
                0.40f, 0.52f, 0.19f, 0.23f, 0.98f,
                0.61f, 0.45f, 0.17f, 0.24f, 0.99f,
            ),
            floatArrayOf(
                0.20f, 0.68f, 0.16f, 0.16f, 0.86f,
                0.42f, 0.66f, 0.24f, 0.20f, 0.82f,
                0.68f, 0.66f, 0.24f, 0.19f, 0.84f,
                0.36f, 0.50f, 0.16f, 0.22f, 0.97f,
                0.50f, 0.36f, 0.20f, 0.27f, 1.00f,
                0.66f, 0.48f, 0.16f, 0.21f, 0.95f,
                0.79f, 0.58f, 0.12f, 0.16f, 0.92f,
            ),
        )
        val puffPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        val rect = RectF()
        for (v in 0 until cloudBitmapCount) {
            val bmp = Bitmap.createBitmap(cw, ch, Bitmap.Config.ARGB_8888)
            val c = Canvas(bmp)
            val data = layouts[v]
            // Pass 1: cool flat-ish underside volume shadow
            var idx = 0
            while (idx < data.size) {
                val px = data[idx] * cw
                val py = (data[idx + 1] + 0.08f) * ch
                val rx = data[idx + 2] * cw * 1.06f
                val ry = data[idx + 3] * ch * 0.88f
                c.save()
                c.translate(px, py)
                c.scale(1f, ry / rx)
                puffPaint.shader = RadialGradient(
                    0f, 0f, rx,
                    intArrayOf(
                        Color.argb(115, 138, 152, 178),
                        Color.argb(46, 138, 152, 178),
                        Color.TRANSPARENT,
                    ),
                    floatArrayOf(0f, 0.55f, 1f),
                    Shader.TileMode.CLAMP,
                )
                c.drawCircle(0f, 0f, rx, puffPaint)
                c.restore()
                idx += 5
            }
            // Pass 2: billowing soft sunlit mid & upper cloud puffs
            idx = 0
            while (idx < data.size) {
                val px = data[idx] * cw
                val py = data[idx + 1] * ch
                val rx = data[idx + 2] * cw
                val ry = data[idx + 3] * ch
                val bright = data[idx + 4]
                val cr = (228 + (bright - 0.82f) * 145f).toInt().coerceIn(210, 255)
                val cg = (232 + (bright - 0.82f) * 125f).toInt().coerceIn(214, 255)
                val cb = (242 + (bright - 0.82f) * 70f).toInt().coerceIn(226, 255)
                val centerA = (135 + (bright - 0.82f) * 280f).toInt().coerceIn(110, 205)
                c.save()
                c.translate(px, py)
                c.scale(1f, ry / rx)
                puffPaint.shader = RadialGradient(
                    -rx * 0.12f, -rx * 0.18f, rx,
                    intArrayOf(
                        Color.argb(centerA, cr, cg, cb),
                        Color.argb((centerA * 0.56f).toInt(), cr - 12, cg - 10, cb - 4),
                        Color.TRANSPARENT,
                    ),
                    floatArrayOf(0f, 0.52f, 1f),
                    Shader.TileMode.CLAMP,
                )
                c.drawCircle(0f, 0f, rx, puffPaint)
                c.restore()
                idx += 5
            }
            // Pass 3: subtle crisp soft crest rim on upper billowing puffs
            idx = 0
            while (idx < data.size) {
                val bright = data[idx + 4]
                if (bright >= 0.94f) {
                    val px = data[idx] * cw
                    val py = (data[idx + 1] - data[idx + 3] * 0.25f) * ch
                    val r = data[idx + 2] * cw * 0.65f
                    puffPaint.shader = RadialGradient(
                        px, py, r,
                        intArrayOf(
                            Color.argb(95, 255, 252, 246),
                            Color.TRANSPARENT,
                        ),
                        floatArrayOf(0f, 1f),
                        Shader.TileMode.CLAMP,
                    )
                    rect.set(px - r, py - r, px + r, py + r)
                    c.drawOval(rect, puffPaint)
                }
                idx += 5
            }
            puffPaint.shader = null
            cloudBitmaps[v] = bmp
        }
    }

    /**
     * Generates ultra-soft, wide, seamless feathered mist bank bitmaps once at init.
     * Every puff fades completely to 0% alpha well before the bitmap border so fog
     * looks silky and atmospheric with ZERO oval edges or pill outlines.
     */
    private fun buildSoftFogBankBitmaps() {
        val fw = 320
        val fh = 128
        val puffPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        val layouts = arrayOf(
            // (cxFrac, cyFrac, rxFrac, ryFrac, alpha)
            floatArrayOf(
                0.20f, 0.56f, 0.24f, 0.42f, 88f,
                0.42f, 0.48f, 0.28f, 0.46f, 108f,
                0.66f, 0.54f, 0.26f, 0.44f, 96f,
                0.82f, 0.58f, 0.20f, 0.38f, 76f,
                0.50f, 0.64f, 0.38f, 0.32f, 84f,
            ),
            floatArrayOf(
                0.18f, 0.52f, 0.22f, 0.40f, 78f,
                0.38f, 0.58f, 0.28f, 0.42f, 104f,
                0.58f, 0.44f, 0.25f, 0.44f, 92f,
                0.78f, 0.54f, 0.24f, 0.40f, 86f,
                0.48f, 0.62f, 0.42f, 0.34f, 72f,
            ),
            floatArrayOf(
                0.24f, 0.60f, 0.26f, 0.38f, 84f,
                0.50f, 0.50f, 0.32f, 0.46f, 114f,
                0.74f, 0.58f, 0.26f, 0.40f, 88f,
                0.34f, 0.44f, 0.20f, 0.36f, 68f,
                0.64f, 0.42f, 0.20f, 0.36f, 66f,
            ),
        )
        for (v in 0 until fogBankCount) {
            val bmp = Bitmap.createBitmap(fw, fh, Bitmap.Config.ARGB_8888)
            val c = Canvas(bmp)
            val data = layouts[v]
            var idx = 0
            while (idx < data.size) {
                val px = data[idx] * fw
                val py = data[idx + 1] * fh
                val rx = data[idx + 2] * fw
                val ry = data[idx + 3] * fh
                val a = data[idx + 4].toInt().coerceIn(0, 140)
                c.save()
                c.translate(px, py)
                c.scale(1f, ry / rx)
                puffPaint.shader = RadialGradient(
                    0f, 0f, rx,
                    intArrayOf(
                        Color.argb(a, 224, 232, 240),
                        Color.argb((a * 0.52f).toInt(), 218, 226, 236),
                        Color.argb((a * 0.14f).toInt(), 212, 222, 234),
                        Color.TRANSPARENT,
                    ),
                    floatArrayOf(0f, 0.38f, 0.72f, 1f),
                    Shader.TileMode.CLAMP,
                )
                c.drawCircle(0f, 0f, rx, puffPaint)
                c.restore()
                idx += 5
            }
            puffPaint.shader = null
            fogBankBitmaps[v] = bmp
        }
    }

    private fun resetFogMask() {
        fogMaskBitmap.eraseColor(Color.TRANSPARENT)
        // Base organic condensation gradient: denser along bottom sill & borders, lighter across center
        fogRegenPaint.shader = LinearGradient(
            0f, 0f, 0f, maskH.toFloat(),
            intArrayOf(
                Color.argb(196, 228, 238, 248),
                Color.argb(132, 224, 236, 248),
                Color.argb(164, 224, 236, 248),
                Color.argb(242, 232, 240, 248),
            ),
            floatArrayOf(0f, 0.36f, 0.74f, 1f),
            Shader.TileMode.CLAMP,
        )
        fogMaskCanvas.drawRect(0f, 0f, maskW.toFloat(), maskH.toFloat(), fogRegenPaint)
        // Soft mottled condensation patches around glass edges & corners
        val patches = floatArrayOf(
            0.08f, 0.12f, 0.38f, 75f,
            0.94f, 0.16f, 0.42f, 85f,
            0.16f, 0.88f, 0.48f, 110f,
            0.88f, 0.90f, 0.46f, 115f,
            0.52f, 0.84f, 0.42f, 92f,
        )
        var p = 0
        while (p < patches.size) {
            val px = patches[p] * maskW
            val py = patches[p + 1] * maskH
            val pr = patches[p + 2] * maskW
            val pa = patches[p + 3].toInt()
            fogRegenPaint.shader = RadialGradient(
                px, py, pr,
                Color.argb(pa, 232, 242, 252),
                Color.TRANSPARENT,
                Shader.TileMode.CLAMP,
            )
            fogMaskCanvas.drawCircle(px, py, pr, fogRegenPaint)
            p += 4
        }
        fogRegenPaint.shader = null
        resetFrostMask()
        fogInitialized = true
    }

    private fun resetFrostMask() {
        frostMaskBitmap.eraseColor(Color.TRANSPARENT)
        paintFrostBloomOnMask(maskW * 0.98f, maskH * 0.02f, maskW * 0.44f, 220)
        paintFrostBloomOnMask(maskW * 0.03f, maskH * 0.03f, maskW * 0.34f, 195)
        paintFrostBloomOnMask(maskW * 0.98f, maskH * 0.98f, maskW * 0.40f, 220)
    }

    private fun paintFrostBloomOnMask(cx: Float, cy: Float, radius: Float, alpha: Int) {
        frostRegenPaint.shader = RadialGradient(
            cx, cy, radius,
            Color.argb(alpha, 228, 242, 255),
            Color.TRANSPARENT,
            Shader.TileMode.CLAMP,
        )
        frostMaskCanvas.drawCircle(cx, cy, radius, frostRegenPaint)
        frostRegenPaint.shader = null
    }

    /** Records a finger tap or drag wipe in normalized room coordinates (0..1). */
    fun wipeAtNormalized(normX: Float, normY: Float, radiusNorm: Float = 0.095f) {
        if (normX < 0.40f || normY > 0.80f) return
        val mx = ((normX - 0.415f) / 0.585f).coerceIn(0f, 1f) * maskW
        val my = (normY / 0.795f).coerceIn(0f, 1f) * maskH
        val mr = radiusNorm * maskW * 1.55f

        // Soft radial feathered eraser brush so wiped streaks look like real wiped glass
        wipeEraserPaint.xfermode = wipeClearXfer
        wipeEraserPaint.shader = RadialGradient(
            mx, my, mr,
            intArrayOf(
                Color.argb(255, 0, 0, 0),
                Color.argb(210, 0, 0, 0),
                Color.TRANSPARENT,
            ),
            floatArrayOf(0f, 0.52f, 1f),
            Shader.TileMode.CLAMP,
        )
        fogMaskCanvas.drawCircle(mx, my, mr, wipeEraserPaint)
        frostMaskCanvas.drawCircle(mx, my, mr * 1.08f, wipeEraserPaint)
        wipeEraserPaint.shader = null
        wipeEraserPaint.xfermode = null

        wipeX[wipeCursor] = mx
        wipeY[wipeCursor] = my
        wipeR[wipeCursor] = mr
        wipeAge[wipeCursor] = 0f
        wipeCursor = (wipeCursor + 1) % wipeMax
        lastWipeMaskDirty = true
    }

    fun snapToWeather(state: EffectiveWeatherState, sunlightMode: CafeSunlightMode = CafeSunlightMode.AUTO) {
        wClear = if (state.kind == WeatherKind.CLEAR) 1f else 0f
        wCloudy = if (state.kind == WeatherKind.CLOUDY) 1f else 0f
        wRain = if (state.kind == WeatherKind.RAIN || state.kind == WeatherKind.DRIZZLE) 1f else 0f
        wStorm = if (state.kind == WeatherKind.STORM) 1f else 0f
        wFog = if (state.kind == WeatherKind.FOG) 1f else 0f
        wDust = if (state.kind == WeatherKind.DUST) 1f else 0f
        wSnow = if (state.kind == WeatherKind.SNOW) 1f else 0f
        smoothRainIntensity = state.rainIntensity
        smoothDayMix = if (state.isDay) 1f else 0f
        smoothWindKmh = state.windSpeedKmh
        val resolved = resolveEffectiveSunlight(state.kind, sunlightMode)
        smoothSunBright = if (resolved == CafeSunlightMode.BRIGHT) 1f else 0f
        smoothSunHazy = if (resolved == CafeSunlightMode.HAZY) 1f else 0f
        smoothSunMinimal = if (resolved == CafeSunlightMode.MINIMAL) 1f else 0f
        smoothHeatMix = computeTargetHeatMix(state)
    }

    private fun computeTargetHeatMix(state: EffectiveWeatherState): Float {
        if (state.kind == WeatherKind.SNOW || state.kind == WeatherKind.STORM || state.kind == WeatherKind.RAIN) {
            return 0f
        }
        val tempHeat = ((state.temperatureC - 24f) / 11f).coerceIn(0f, 1f)
        return when (state.kind) {
            WeatherKind.DUST -> max(0.88f, tempHeat)
            WeatherKind.CLEAR -> max(if (state.isDay) 0.45f else 0.1f, tempHeat)
            else -> tempHeat * 0.5f
        }
    }

    private fun resolveEffectiveSunlight(kind: WeatherKind, mode: CafeSunlightMode): CafeSunlightMode =
        if (mode != CafeSunlightMode.AUTO) {
            mode
        } else {
            when (kind) {
                WeatherKind.CLEAR -> CafeSunlightMode.BRIGHT
                WeatherKind.FOG, WeatherKind.DUST -> CafeSunlightMode.HAZY
                else -> CafeSunlightMode.MINIMAL
            }
        }

    fun step(
        dtSeconds: Float,
        target: EffectiveWeatherState,
        sunlightMode: CafeSunlightMode = CafeSunlightMode.AUTO,
    ) {
        val dt = dtSeconds.coerceIn(0.001f, 0.05f)
        // Crossfade between weather states over ~2 seconds
        val crossRate = 1f - exp(-dt * 2.2f).toFloat()

        wClear += ((if (target.kind == WeatherKind.CLEAR) 1f else 0f) - wClear) * crossRate
        wCloudy += ((if (target.kind == WeatherKind.CLOUDY) 1f else 0f) - wCloudy) * crossRate
        val isRainLike = target.kind == WeatherKind.RAIN || target.kind == WeatherKind.DRIZZLE
        wRain += ((if (isRainLike) 1f else 0f) - wRain) * crossRate
        wStorm += ((if (target.kind == WeatherKind.STORM) 1f else 0f) - wStorm) * crossRate
        wFog += ((if (target.kind == WeatherKind.FOG) 1f else 0f) - wFog) * crossRate
        wDust += ((if (target.kind == WeatherKind.DUST) 1f else 0f) - wDust) * crossRate
        wSnow += ((if (target.kind == WeatherKind.SNOW) 1f else 0f) - wSnow) * crossRate

        smoothRainIntensity += (target.rainIntensity - smoothRainIntensity) * crossRate
        smoothDayMix += ((if (target.isDay) 1f else 0f) - smoothDayMix) * crossRate
        smoothWindKmh += (target.windSpeedKmh - smoothWindKmh) * crossRate

        val resolvedSun = resolveEffectiveSunlight(target.kind, sunlightMode)
        smoothSunBright += ((if (resolvedSun == CafeSunlightMode.BRIGHT) 1f else 0f) - smoothSunBright) * crossRate
        smoothSunHazy += ((if (resolvedSun == CafeSunlightMode.HAZY) 1f else 0f) - smoothSunHazy) * crossRate
        smoothSunMinimal += ((if (resolvedSun == CafeSunlightMode.MINIMAL) 1f else 0f) - smoothSunMinimal) * crossRate
        smoothHeatMix += (computeTargetHeatMix(target) - smoothHeatMix) * crossRate

        // Snow slowly builds on sill, roofs, and tree when snowing/cold
        val snowTarget = if (wSnow > 0.25f) 1f else 0f
        val snowRate = if (snowTarget > snowAccumulation) dt * 0.045f else dt * 0.14f
        snowAccumulation = if (snowTarget > snowAccumulation) {
            min(1f, snowAccumulation + snowRate)
        } else {
            max(0f, snowAccumulation - snowRate)
        }

        // Advance lightning during thunderstorm
        if (wStorm > 0.18f) {
            lightningTimer -= dt
            if (lightningTimer <= 0f) {
                lightningFlash = 1.0f
                lightningTimer = 4.2f + (abs(sin(wStorm * 19.3f + lightningFlash * 7.1f)) * 5.8f)
            }
        }
        if (lightningFlash > 0f) {
            lightningFlash = max(0f, lightningFlash - dt * 2.8f)
        }
        lightningRoomAlpha = lightningFlash * wStorm * 0.24f

        // Advance wiped fog recovery: fog gently returns after ~8 seconds!
        if (lastWipeMaskDirty) {
            fogRegenAccum += dt
            var anyActive = false
            for (i in 0 until wipeMax) {
                if (wipeAge[i] < 10f) {
                    wipeAge[i] += dt
                    anyActive = true
                }
            }
            // Start gently regrowing fog after ~1.5s, reaching full fog around ~8s
            if (fogRegenAccum >= 0.12f) {
                fogRegenAccum = 0f
                val healAlpha = 11 // ~8 sec full recovery at ~8.3 ticks/sec
                fogRegenPaint.color = Color.argb(healAlpha, 224, 236, 250)
                for (i in 0 until wipeMax) {
                    if (wipeAge[i] in 0.8f..9.5f) {
                        fogMaskCanvas.drawCircle(wipeX[i], wipeY[i], wipeR[i] * 1.15f, fogRegenPaint)
                    }
                }
                // Slowly re-frost wiped corners over the same ~8 second window
                if (wSnow > 0.1f) {
                    paintFrostBloomOnMask(maskW * 0.98f, maskH * 0.02f, maskW * 0.44f, 18)
                    paintFrostBloomOnMask(maskW * 0.03f, maskH * 0.03f, maskW * 0.34f, 14)
                    paintFrostBloomOnMask(maskW * 0.98f, maskH * 0.98f, maskW * 0.40f, 18)
                }
                if (!anyActive) {
                    resetFogMask()
                    lastWipeMaskDirty = false
                }
            }
        }

        // Step particles
        val windSlant = (smoothWindKmh / 40f).coerceIn(0f, 1.35f)

        val rainActive = max(wRain, wStorm)
        if (rainActive > 0.02f) {
            val activeSpeedBoost = 1f + wStorm * 0.45f
            for (i in 0 until rainCount) {
                rainY[i] += rainSpeed[i] * activeSpeedBoost * dt
                rainX[i] -= windSlant * 0.28f * dt
                if (rainY[i] > 0.82f || rainX[i] < 0.36f) {
                    rainY[i] = -0.04f - (i % 7) * 0.015f
                    rainX[i] = 0.42f + ((i * 73) % 100) / 100f * 0.72f
                }
            }
            for (i in 0 until glassDropCount) {
                val slip = 0.6f + 0.4f * sin(dropPhase[i] + dropY[i] * 14f)
                dropY[i] += dropSpeed[i] * (0.45f + rainActive * 0.9f) * slip * dt
                dropX[i] += sin(dropY[i] * 18f + dropPhase[i]) * 0.004f * dt
                if (dropY[i] > 0.80f) {
                    dropY[i] = -0.02f
                    dropX[i] = 0.435f + ((i * 59) % 100) / 100f * 0.545f
                }
            }
            for (i in 0 until rippleCount) {
                ripPhase[i] += ripSpeed[i] * dt
                if (ripPhase[i] > 1f) {
                    ripPhase[i] -= 1f
                    ripX[i] = 0.46f + ((i * 37 + (ripSpeed[i] * 100).toInt()) % 100) / 100f * 0.52f
                }
            }
        }

        if (wSnow > 0.02f) {
            for (i in 0 until snowCount) {
                snowPhase[i] += dt * 1.9f
                snowY[i] += snowSpeed[i] * dt
                snowX[i] += (sin(snowPhase[i]) * 0.022f - windSlant * 0.14f) * dt
                if (snowY[i] > 0.80f || snowX[i] < 0.38f) {
                    snowY[i] = -0.03f
                    snowX[i] = 0.42f + ((i * 41) % 100) / 100f * 0.66f
                }
            }
        }

        // Continuously scroll fog & hazy dust mist banks smoothly across the window
        if (wFog > 0.02f || wDust > 0.02f) {
            val mistSpeed = if (wDust > wFog) max(0.030f, windSlant * 0.075f) else 0.012f + windSlant * 0.018f
            for (i in fogScrollOffsets.indices) {
                fogScrollOffsets[i] = (fogScrollOffsets[i] + mistSpeed * (0.65f + i * 0.30f) * dt) % 1f
            }
        }

        // Advance swirling dust particles & tumbling dry leaves in BOTH Dust AND hot Summer daylight!
        val dustParticleActive = max(wDust, currentSummerWarmth * 0.72f)
        if (dustParticleActive > 0.02f) {
            val dustWind = if (wDust > 0.15f) max(0.65f, windSlant * 1.1f) else 0.22f + windSlant * 0.18f
            for (i in 0 until dustCount) {
                dustPhase[i] += dt * (1.8f + dustDepth[i] * 1.6f)
                dustX[i] -= dustSpeed[i] * dustWind * dt
                dustY[i] += sin(dustPhase[i]) * (0.018f + dustDepth[i] * 0.022f) * dt
                if (dustX[i] < 0.36f) {
                    dustX[i] = 1.05f
                    dustY[i] = ((i * 53 + (dustPhase[i] * 11f).toInt().and(0xFF)) % 78) / 100f
                }
                if (dustY[i] < 0.02f) dustY[i] = 0.76f
                if (dustY[i] > 0.78f) dustY[i] = 0.04f
            }
            if (wDust > 0.02f) {
                for (i in 0 until leafCount) {
                    leafPhase[i] += dt * (2.6f + (i % 3) * 0.6f)
                    leafX[i] -= leafSpeed[i] * max(0.7f, windSlant * 1.2f) * dt
                    leafY[i] += (0.042f + sin(leafPhase[i]) * 0.052f) * dt
                    if (leafX[i] < 0.36f || leafY[i] > 0.80f) {
                        leafX[i] = 1.05f
                        leafY[i] = ((i * 29) % 60) / 100f
                    }
                }
            }
        }

        // Gently drift clouds across sky in ALL weather (even subtle wisps on clear days!)
        val speedMult = 1f + windSlant * 0.75f
        for (i in 0 until cloudCount) {
            cloudX[i] -= cloudSpeed[i] * speedMult * dt
            if (cloudX[i] + cloudW[i] < 0.30f) {
                cloudX[i] = 1.04f
            }
        }
    }

    /**
     * Draws outdoor tint, sky bodies (moon/stars/sun), clouds, falling rain/snow/dust,
     * road ripples, lightning flash, and snow buildup on roofs & tree.
     * Caller should clip canvas to the window area beforehand.
     */
    fun drawOutdoorAtmosphere(
        canvas: Canvas,
        fgRect: RectF,
        timeSeconds: Float,
        density: Float,
    ) {
        val left = fgRect.left
        val top = fgRect.top
        val w = fgRect.width()
        val h = fgRect.height()

        // 1. Day/night + Summer/Hot outdoor sky transformation
        val warmth = currentSummerWarmth
        if (smoothDayMix > 0.02f) {
            // Luminous warm summer sky gradient: golden-cyan zenith → bright creamy amber horizon
            val skyAlpha = (smoothDayMix * (148f + smoothSunBright * 26f + warmth * 22f - wStorm * 88f)).toInt().coerceIn(0, 195)
            if (skyAlpha > 0) {
                val topR = (118f + warmth * 116f).toInt().coerceIn(0, 255)
                val topG = (182f + warmth * 12f).toInt().coerceIn(0, 255)
                val topB = (242f - warmth * 110f).toInt().coerceIn(0, 255)

                val midR = (206f + warmth * 46f).toInt().coerceIn(0, 255)
                val midG = (224f - warmth * 14f).toInt().coerceIn(0, 255)
                val midB = (238f - warmth * 102f).toInt().coerceIn(0, 255)

                val botR = 255
                val botG = (226f - warmth * 34f).toInt().coerceIn(0, 255)
                val botB = (184f - warmth * 82f).toInt().coerceIn(0, 255)

                fxPaint.shader = LinearGradient(
                    left + w * 0.70f, top,
                    left + w * 0.70f, top + h * 0.80f,
                    intArrayOf(
                        Color.argb(skyAlpha, topR, topG, topB),
                        Color.argb((skyAlpha * 0.86f).toInt(), midR, midG, midB),
                        Color.argb((skyAlpha * 0.68f).toInt(), botR, botG, botB),
                    ),
                    floatArrayOf(0f, 0.52f, 1f),
                    Shader.TileMode.CLAMP,
                )
                canvas.drawRect(left + w * 0.39f, top, left + w, top + h * 0.80f, fxPaint)
                fxPaint.shader = null
            }
            // Extra warm golden veil for hot summer sun & hazy mode
            val goldenVeil = max(smoothSunHazy * 0.68f, warmth * 0.54f)
            if (goldenVeil > 0.02f) {
                val veilA = (smoothDayMix * goldenVeil * 88f).toInt().coerceIn(0, 96)
                canvas.drawColor(Color.argb(veilA, 255, 198, 118))
            }
        } else {
            // Keep night moody yet NOT too dark so street lamps & Cafe neon stay luminous!
            val nightDim = (26f * (1f - smoothDayMix)).toInt().coerceIn(0, 32)
            if (nightDim > 0) {
                canvas.drawColor(Color.argb(nightDim, 4, 12, 38))
            }
        }

        // Cloudy slightly dull cool veil
        if (wCloudy > 0.02f) {
            canvas.drawColor(Color.argb((wCloudy * 46f).toInt().coerceIn(0, 56), 68, 84, 112))
        }
        // Storm dark dramatic mood
        if (wStorm > 0.02f) {
            canvas.drawColor(Color.argb((wStorm * 78f).toInt().coerceIn(0, 88), 14, 20, 44))
        }
        // Hot dusty ochre-amber atmospheric gradient (richer & warmer than flat brown!)
        if (wDust > 0.02f) {
            val topA = (wDust * 138f).toInt().coerceIn(0, 152)
            val botA = (wDust * 168f).toInt().coerceIn(0, 182)
            fxPaint.shader = LinearGradient(
                left + w * 0.70f, top,
                left + w * 0.70f, top + h * 0.80f,
                intArrayOf(
                    Color.argb(topA, 212, 146, 68),
                    Color.argb((botA * 0.90f).toInt(), 228, 162, 82),
                    Color.argb(botA, 196, 126, 54),
                ),
                floatArrayOf(0f, 0.56f, 1f),
                Shader.TileMode.CLAMP,
            )
            canvas.drawRect(left + w * 0.39f, top, left + w, top + h * 0.80f, fxPaint)
            fxPaint.shader = null
        }

        // 2. Sky bodies: stars & moon at night OR real sun + corona + rays by day!
        val nightAlpha = (1f - smoothDayMix) * wClear
        if (nightAlpha > 0.02f) {
            // Twinkling stars
            for (i in 0 until starCount) {
                val twinkle = 0.55f + 0.45f * sin(timeSeconds * 2.1f + starPhase[i])
                val a = (nightAlpha * twinkle * 235f).toInt().coerceIn(0, 245)
                fxPaint.shader = null
                fxPaint.color = Color.argb(a, 240, 246, 255)
                canvas.drawCircle(left + w * starX[i], top + h * starY[i], starR[i] * density * 0.72f, fxPaint)
            }
            // Soft crescent moon upper right
            val mx = left + w * 0.855f
            val my = top + h * 0.145f
            val mr = w * 0.052f
            val glowR = mr * 2.9f
            if (moonGlowShader == null || abs(cachedGlowRadius - glowR) > 2f) {
                cachedGlowRadius = glowR
                moonGlowShader = RadialGradient(
                    0f, 0f, glowR,
                    Color.argb(115, 218, 232, 255),
                    Color.TRANSPARENT,
                    Shader.TileMode.CLAMP,
                )
            }
            fxPaint.shader = moonGlowShader
            fxPaint.alpha = (nightAlpha * 235f).toInt().coerceIn(0, 255)
            canvas.save()
            canvas.translate(mx, my)
            canvas.drawCircle(0f, 0f, glowR, fxPaint)
            canvas.restore()
            fxPaint.shader = null
            fxPaint.color = Color.argb((nightAlpha * 242f).toInt(), 248, 248, 234)
            canvas.drawCircle(mx, my, mr, fxPaint)
            fxPaint.color = Color.argb((nightAlpha * 238f).toInt(), 18, 36, 92)
            canvas.drawCircle(mx + mr * 0.34f, my - mr * 0.16f, mr * 0.86f, fxPaint)
        }

        // Daytime Sun — serene moon-style luminous orb with layered atmospheric glow & bloom
        if (smoothDayMix > 0.02f) {
            val sx = left + w * 0.845f
            val sy = top + h * 0.140f
            val sunVis = smoothDayMix * (1f - wStorm * 0.68f)

            if (sunVis > 0.02f) {
                val breathe = 0.96f + 0.04f * sin(timeSeconds * 0.85f)
                val discR = w * (0.048f + smoothSunBright * 0.009f + smoothSunHazy * 0.006f - smoothSunMinimal * 0.005f)
                val outerBloomR = discR * (4.6f + smoothSunBright * 1.1f + smoothSunHazy * 1.9f - smoothSunMinimal * 0.8f) * breathe
                val innerBloomR = discR * (2.25f + smoothSunBright * 0.35f + smoothSunHazy * 0.55f)

                val outerIntensity = (smoothSunBright * 1.0f + smoothSunHazy * 0.82f + smoothSunMinimal * 0.42f).coerceIn(0f, 1.1f)
                val discAlpha = (sunVis * (244f * smoothSunBright + 178f * smoothSunHazy + 138f * smoothSunMinimal)).toInt().coerceIn(0, 250)

                // 1. Wide soft golden atmospheric bloom (smooth exponential falloff, zero hard edges)
                val outerA = (sunVis * outerIntensity * 118f).toInt().coerceIn(0, 145)
                val midA = (sunVis * outerIntensity * 58f).toInt().coerceIn(0, 82)
                sunGlowShader = RadialGradient(
                    sx, sy, outerBloomR,
                    intArrayOf(
                        Color.argb(outerA, 255, 240, 186),
                        Color.argb(midA, 255, 214, 134),
                        Color.argb((midA * 0.25f).toInt(), 255, 196, 112),
                        Color.TRANSPARENT,
                    ),
                    floatArrayOf(0f, 0.28f, 0.62f, 1f),
                    Shader.TileMode.CLAMP,
                )
                fxPaint.shader = sunGlowShader
                fxPaint.alpha = 255
                canvas.drawCircle(sx, sy, outerBloomR, fxPaint)

                // 2. Tighter additive lens-bloom halo right around the sun disc (just like a glowing moon!)
                setAddBlend(additivePaint)
                sunCoreShader = RadialGradient(
                    sx, sy, innerBloomR,
                    intArrayOf(
                        Color.argb((sunVis * outerIntensity * 145f).toInt().coerceIn(0, 175), 255, 248, 210),
                        Color.argb((sunVis * outerIntensity * 66f).toInt().coerceIn(0, 90), 255, 224, 148),
                        Color.TRANSPARENT,
                    ),
                    floatArrayOf(0f, 0.45f, 1f),
                    Shader.TileMode.CLAMP,
                )
                additivePaint.shader = sunCoreShader
                additivePaint.alpha = 255
                canvas.drawCircle(sx, sy, innerBloomR, additivePaint)
                additivePaint.shader = null
                clearBlend(additivePaint)

                // 3. Soft feathered glowing sun disc edge (smooth transition into bloom, never flat/clipped)
                fxPaint.shader = RadialGradient(
                    sx, sy, discR * 1.18f,
                    intArrayOf(
                        Color.argb(discAlpha, 255, 254, 240),
                        Color.argb((discAlpha * 0.96f).toInt(), 255, 244, 200),
                        Color.argb((discAlpha * 0.42f).toInt(), 255, 226, 152),
                        Color.TRANSPARENT,
                    ),
                    floatArrayOf(0f, 0.68f, 0.88f, 1f),
                    Shader.TileMode.CLAMP,
                )
                fxPaint.alpha = 255
                canvas.drawCircle(sx, sy, discR * 1.18f, fxPaint)
                fxPaint.shader = null
            }
        }

        // 3. Soft layered painterly clouds (replacing old flat ovals!)
        val cloudVis = max(
            wClear * (0.28f + 0.24f * smoothDayMix),
            max(wCloudy, max(wRain * 0.82f, wStorm * 0.94f)),
        ).coerceIn(0f, 1f)
        if (cloudVis > 0.02f) {
            cloudPaint.colorFilter = when {
                wStorm > 0.45f -> cloudStormFilter
                smoothDayMix > 0.5f && (smoothSunHazy > 0.45f || wDust > 0.35f) -> cloudHazyFilter
                smoothDayMix > 0.5f && warmth > 0.35f -> cloudSummerFilter
                smoothDayMix > 0.5f -> cloudDayLightFilter
                else -> cloudNightFilter
            }
            for (i in 0 until cloudCount) {
                val bmp = cloudBitmaps[cloudVariant[i]] ?: continue
                val cx = left + w * cloudX[i]
                val cy = top + h * cloudY[i]
                val cw = w * cloudW[i]
                val ch = h * cloudH[i]
                val a = (cloudVis * cloudAlphaScale[i] * (if (smoothDayMix > 0.5f) 215f else 155f)).toInt().coerceIn(0, 235)
                if (a < 8) continue
                cloudPaint.alpha = a
                tempSrcRect.set(0, 0, bmp.width, bmp.height)
                tempRect.set(cx, cy, cx + cw, cy + ch)
                canvas.drawBitmap(bmp, tempSrcRect, tempRect, cloudPaint)
            }
            cloudPaint.colorFilter = null
        }

        // 4. Snow buildup on distant roofs & tree canopy
        if (snowAccumulation > 0.02f) {
            val sa = (snowAccumulation * 195f).toInt().coerceIn(0, 210)
            fxPaint.shader = null
            fxPaint.color = Color.argb(sa, 232, 240, 252)
            // Cafe awning snow cap
            tempRect.set(left + w * 0.635f, top + h * 0.618f, left + w * 0.99f, top + h * (0.625f + snowAccumulation * 0.012f))
            canvas.drawRoundRect(tempRect, 4f * density, 4f * density, fxPaint)
            // Mid building roofline snow caps
            tempRect.set(left + w * 0.86f, top + h * 0.342f, left + w * 1.0f, top + h * (0.348f + snowAccumulation * 0.010f))
            canvas.drawRoundRect(tempRect, 3f * density, 3f * density, fxPaint)
            tempRect.set(left + w * 0.73f, top + h * 0.422f, left + w * 0.87f, top + h * (0.428f + snowAccumulation * 0.008f))
            canvas.drawRoundRect(tempRect, 3f * density, 3f * density, fxPaint)
            // Soft snow dusting on tree leaves on upper-left of window
            val treeAlpha = (snowAccumulation * 120f).toInt().coerceIn(0, 140)
            fxPaint.color = Color.argb(treeAlpha, 230, 240, 255)
            for (i in 0..5) {
                val tx = left + w * (0.435f + i * 0.036f)
                val ty = top + h * (0.20f + (i % 3) * 0.075f)
                canvas.drawCircle(tx, ty, w * (0.022f + snowAccumulation * 0.012f), fxPaint)
            }
        }

        // 5. Outdoor rain streaks + road ripples
        val rainVis = max(wRain * smoothRainIntensity.coerceAtLeast(0.28f), wStorm)
        if (rainVis > 0.02f) {
            val windSlant = (smoothWindKmh / 40f).coerceIn(0f, 1.35f)
            val slantPx = w * 0.024f * windSlant
            val activeCount = (rainCount * (0.35f + rainVis * 0.65f)).toInt().coerceIn(18, rainCount)
            strokePaint.color = Color.argb((rainVis * 128f).toInt().coerceIn(0, 148), 205, 224, 255)
            strokePaint.strokeWidth = (1.0f + wStorm * 0.55f) * density
            for (i in 0 until activeCount) {
                val x1 = left + w * rainX[i]
                val y1 = top + h * rainY[i]
                val lenY = h * rainLen[i] * (0.85f + wStorm * 0.4f)
                canvas.drawLine(x1, y1, x1 - slantPx, y1 + lenY, strokePaint)
            }

            // Road ripples near bottom of window
            strokePaint.strokeWidth = 1.0f * density
            for (i in 0 until rippleCount) {
                val p = ripPhase[i]
                val a = ((1f - p) * rainVis * 145f).toInt().coerceIn(0, 165)
                if (a < 8) continue
                strokePaint.color = Color.argb(a, 255, 214, 152)
                val rx = left + w * ripX[i]
                val ry = top + h * ripY[i]
                val radX = (3f + p * 18f) * density
                val radY = (1f + p * 4.5f) * density
                tempRect.set(rx - radX, ry - radY, rx + radX, ry + radY)
                canvas.drawOval(tempRect, strokePaint)
            }
        }

        // 6. Snowflakes
        if (wSnow > 0.02f) {
            fxPaint.shader = null
            for (i in 0 until snowCount) {
                val a = (wSnow * (145f + (i % 4) * 24f)).toInt().coerceIn(0, 235)
                fxPaint.color = Color.argb(a, 240, 246, 255)
                val sx = left + w * snowX[i]
                val sy = top + h * snowY[i]
                canvas.drawCircle(sx, sy, snowR[i] * density * 0.8f, fxPaint)
            }
        }

        // 7. Volumetric multi-layered feathered fog (ground-hugging gradient + scrolling mist banks!)
        if (wFog > 0.02f) {
            // 7a. Atmospheric distance mist gradient (dense creamy near street, fading up softly)
            val lowA = (wFog * (186f - (1f - smoothDayMix) * 28f)).toInt().coerceIn(0, 205)
            val midA = (wFog * (112f - (1f - smoothDayMix) * 18f)).toInt().coerceIn(0, 140)
            val topA = (wFog * 52f).toInt().coerceIn(0, 68)
            val mistR = (176 + smoothDayMix * 56).toInt().coerceIn(0, 255)
            val mistG = (190 + smoothDayMix * 48).toInt().coerceIn(0, 255)
            val mistB = (210 + smoothDayMix * 32).toInt().coerceIn(0, 255)
            fxPaint.shader = LinearGradient(
                left + w * 0.70f, top,
                left + w * 0.70f, top + h * 0.80f,
                intArrayOf(
                    Color.argb(topA, mistR, mistG, mistB),
                    Color.argb(midA, mistR, mistG, mistB),
                    Color.argb(lowA, mistR, mistG, mistB),
                ),
                floatArrayOf(0f, 0.48f, 1f),
                Shader.TileMode.CLAMP,
            )
            canvas.drawRect(left + w * 0.39f, top, left + w, top + h * 0.80f, fxPaint)
            fxPaint.shader = null

            // 7b. Soft golden street-lamp scatter bloom glowing inside the night fog
            if (smoothDayMix < 0.65f) {
                val fogLampA = (wFog * (1f - smoothDayMix) * 108f).toInt().coerceIn(0, 125)
                val flx = left + w * 0.855f
                val fly = top + h * 0.435f
                val flr = w * 0.30f
                setAddBlend(additivePaint)
                additivePaint.shader = RadialGradient(
                    flx, fly, flr,
                    intArrayOf(
                        Color.argb(fogLampA, 255, 212, 134),
                        Color.argb((fogLampA * 0.36f).toInt(), 255, 178, 92),
                        Color.TRANSPARENT,
                    ),
                    floatArrayOf(0f, 0.44f, 1f),
                    Shader.TileMode.CLAMP,
                )
                additivePaint.alpha = 255
                canvas.drawCircle(flx, fly, flr, additivePaint)
                additivePaint.shader = null
                clearBlend(additivePaint)
            }

            // 7c. 4 seamlessly scrolling, ultra-soft feathered mist banks (zero hard ovals!)
            fogBankPaint.colorFilter = if (smoothDayMix > 0.45f) fogDayFilter else fogNightFilter
            for (i in 0 until 4) {
                val bmp = fogBankBitmaps[i % fogBankCount] ?: continue
                fogBankSrcRect.set(0, 0, bmp.width, bmp.height)
                val bandW = w * (0.95f + (i % 2) * 0.25f)
                val bandH = h * (0.24f + (i % 3) * 0.055f)
                val bandY = top + h * (0.14f + i * 0.165f) + sin(timeSeconds * (0.28f + i * 0.08f) + i) * h * 0.015f
                val baseX = left + w * 0.32f - fogScrollOffsets[i] * bandW
                val alpha = (wFog * (120f + i * 22f)).toInt().coerceIn(0, 215)
                fogBankPaint.alpha = alpha
                tempRect.set(baseX, bandY, baseX + bandW, bandY + bandH)
                canvas.drawBitmap(bmp, fogBankSrcRect, tempRect, fogBankPaint)
                tempRect.set(baseX + bandW * 0.72f, bandY, baseX + bandW * 1.72f, bandY + bandH)
                canvas.drawBitmap(bmp, fogBankSrcRect, tempRect, fogBankPaint)
            }
            fogBankPaint.colorFilter = null
        }

        // 7d. Volumetric golden diagonal sun shafts & subtle rising summer heat shimmer!
        val beamStrength = smoothDayMix * (1f - wStorm * 0.85f - wFog * 0.65f) *
            max(warmth * 0.92f, max(smoothSunBright * 0.70f, wDust * 0.85f))
        if (beamStrength > 0.05f) {
            setAddBlend(additivePaint)
            val sx = left + w * 0.845f
            val sy = top + h * 0.125f
            val pulse = 0.88f + 0.12f * sin(timeSeconds * 0.65f)
            val shaftAlpha = (beamStrength * pulse * 52f).toInt().coerceIn(0, 68)
            val rayEnds = floatArrayOf(0.40f, 0.56f, 0.74f)
            val rayWidths = floatArrayOf(0.11f, 0.14f, 0.10f)
            for (r in 0..2) {
                val ex = left + w * rayEnds[r]
                val ey = top + h * 0.80f
                val halfW = w * rayWidths[r]
                tempPath.reset()
                tempPath.moveTo(sx - halfW * 0.25f, sy)
                tempPath.lineTo(sx + halfW * 0.35f, sy)
                tempPath.lineTo(ex + halfW, ey)
                tempPath.lineTo(ex - halfW * 0.65f, ey)
                tempPath.close()
                additivePaint.shader = LinearGradient(
                    sx, sy, ex, ey,
                    intArrayOf(
                        Color.argb(shaftAlpha, 255, 224, 146),
                        Color.argb((shaftAlpha * 0.55f).toInt(), 255, 198, 108),
                        Color.TRANSPARENT,
                    ),
                    floatArrayOf(0f, 0.52f, 1f),
                    Shader.TileMode.CLAMP,
                )
                additivePaint.alpha = 255
                canvas.drawPath(tempPath, additivePaint)
            }
            additivePaint.shader = null
            clearBlend(additivePaint)
        }

        // Subtle rising horizon heat shimmer waves on hot summer / dust days
        val heatShimmer = max(wDust * 0.85f, smoothDayMix * smoothHeatMix * (1f - wRain - wSnow))
        if (heatShimmer > 0.18f) {
            fxPaint.shader = null
            for (i in 0..2) {
                val rise = (timeSeconds * 0.18f + i * 0.33f) % 1f
                val env = sin(rise * PI.toFloat())
                val a = (heatShimmer * env * 36f).toInt().coerceIn(0, 44)
                val hy = top + h * (0.76f - rise * 0.34f)
                val sway = sin(timeSeconds * 2.1f + i * 1.9f) * w * 0.03f
                fxPaint.shader = LinearGradient(
                    left + w * 0.42f, hy - h * 0.05f,
                    left + w * 0.42f, hy + h * 0.05f,
                    intArrayOf(Color.TRANSPARENT, Color.argb(a, 255, 214, 138), Color.TRANSPARENT),
                    floatArrayOf(0f, 0.5f, 1f),
                    Shader.TileMode.CLAMP,
                )
                canvas.drawRect(left + w * 0.38f + sway, hy - h * 0.05f, left + w * 1.02f + sway, hy + h * 0.05f, fxPaint)
            }
            fxPaint.shader = null
        }

        // 8. Layered hazy dust clouds, luminous swirling dust particles & curved dry leaves
        val dustVis = max(wDust, warmth * 0.68f * (1f - wRain - wStorm - wSnow))
        if (dustVis > 0.02f) {
            // 8a. Drifting warm sandy dust haze sheets (in Dust weather)
            if (wDust > 0.04f) {
                fogBankPaint.colorFilter = fogDustFilter
                for (i in 0 until 3) {
                    val bmp = fogBankBitmaps[i % fogBankCount] ?: continue
                    fogBankSrcRect.set(0, 0, bmp.width, bmp.height)
                    val bandW = w * 1.10f
                    val bandH = h * (0.28f + i * 0.05f)
                    val bandY = top + h * (0.22f + i * 0.19f)
                    val baseX = left + w * 0.34f - fogScrollOffsets[i] * bandW
                    fogBankPaint.alpha = (wDust * (92f + i * 24f)).toInt().coerceIn(0, 155)
                    tempRect.set(baseX, bandY, baseX + bandW, bandY + bandH)
                    canvas.drawBitmap(bmp, fogBankSrcRect, tempRect, fogBankPaint)
                    tempRect.set(baseX + bandW * 0.68f, bandY, baseX + bandW * 1.68f, bandY + bandH)
                    canvas.drawBitmap(bmp, fogBankSrcRect, tempRect, fogBankPaint)
                }
                fogBankPaint.colorFilter = null
            }

            // 8b. Luminous floating golden dust motes (halo + bright warm cream core!)
            fxPaint.shader = null
            val activeCount = if (wDust > 0.25f) dustCount else (dustCount * 0.62f).toInt()
            for (i in 0 until activeCount) {
                val dx = left + w * dustX[i]
                val dy = top + h * dustY[i]
                val depth = dustDepth[i]
                val twinkle = 0.65f + 0.35f * sin(timeSeconds * 2.4f + dustPhase[i])
                val baseA = (dustVis * twinkle * (115f + depth * 115f) * (if (wDust > 0.25f) 1.0f else 0.72f))
                    .toInt()
                    .coerceIn(0, 225)
                if (baseA < 8) continue
                val r = dustR[i] * density * (0.72f + if (wDust > 0.25f) 0.32f else 0.08f)
                // Soft golden outer halo
                fxPaint.color = Color.argb((baseA * 0.32f).toInt(), 255, 198, 108)
                canvas.drawCircle(dx, dy, r * 2.25f, fxPaint)
                // Crisp sunlit warm speck core
                fxPaint.color = Color.argb(baseA, 255, 236, 178)
                canvas.drawCircle(dx, dy, r * 0.85f, fxPaint)
            }

            // 8c. Sun-baked tumbling curved dry leaves in windy dust
            if (wDust > 0.02f) {
                for (i in 0 until leafCount) {
                    val lx = left + w * leafX[i]
                    val ly = top + h * leafY[i]
                    val ls = leafSize[i] * density
                    canvas.save()
                    canvas.translate(lx, ly)
                    canvas.rotate((leafPhase[i] * 57.3f) % 360f)
                    tempPath.reset()
                    tempPath.moveTo(-ls, 0f)
                    tempPath.quadTo(0f, -ls * 0.72f, ls, 0f)
                    tempPath.quadTo(0f, ls * 0.72f, -ls, 0f)
                    tempPath.close()
                    fxPaint.color = Color.argb(
                        (wDust * 218f).toInt().coerceIn(0, 230),
                        if (i % 2 == 0) 182 else 148,
                        if (i % 2 == 0) 104 else 76,
                        36,
                    )
                    canvas.drawPath(tempPath, fxPaint)
                    canvas.restore()
                }
            }
        }

        // 9. Gentle lightning flash outside
        if (lightningFlash > 0.02f && wStorm > 0.1f) {
            val la = (lightningFlash * wStorm * 138f).toInt().coerceIn(0, 165)
            canvas.drawColor(Color.argb(la, 228, 238, 255))
        }
    }

    /**
     * Draws glass condensation fog (lighter on hot summer/dust days, richer in Fog/Rain weather),
     * wipeable frost corners (when cold or snowing), sliding raindrop beads, and sill snow.
     */
    fun drawWindowGlassLayer(
        canvas: Canvas,
        fgRect: RectF,
        density: Float,
    ) {
        val left = fgRect.left
        val top = fgRect.top
        val w = fgRect.width()
        val h = fgRect.height()

        // 1. Wipeable organic condensation fog mask (suppressed in hot dry summer/dust so sun shines crisp!)
        if (fogInitialized) {
            val summerReduction = currentSummerWarmth * 0.72f
            val baseFog = (38f + smoothDayMix * 12f) * (1f - summerReduction)
            val fogAlpha = (baseFog + wFog * 128f + wRain * 22f).toInt().coerceIn(0, 192)
            if (fogAlpha > 6) {
                fogDrawPaint.alpha = fogAlpha
                tempRect.set(left + w * 0.415f, top, left + w, top + h * 0.795f)
                canvas.drawBitmap(fogMaskBitmap, fogSrcRect, tempRect, fogDrawPaint)
            }
        }

        // 2. Wipeable frost on glass corners during cold / snow
        if (wSnow > 0.08f) {
            fogDrawPaint.alpha = (wSnow * 180f).toInt().coerceIn(0, 195)
            tempRect.set(left + w * 0.415f, top, left + w, top + h * 0.795f)
            canvas.drawBitmap(frostMaskBitmap, fogSrcRect, tempRect, fogDrawPaint)
        }

        // 3. Sliding water drops on the window glass during drizzle/rain/storm
        val rainVis = max(wRain * smoothRainIntensity.coerceAtLeast(0.28f), wStorm)
        if (rainVis > 0.03f) {
            for (i in 0 until glassDropCount) {
                val dx = left + w * dropX[i]
                val dy = top + h * dropY[i]
                val r = dropR[i] * density * 0.78f
                val a = (rainVis * 185f).toInt().coerceIn(0, 200)
                // Soft vertical trail
                strokePaint.color = Color.argb((a * 0.35f).toInt(), 210, 232, 255)
                strokePaint.strokeWidth = r * 0.6f
                canvas.drawLine(dx, dy - r * 7.5f, dx, dy, strokePaint)
                // Glass bead
                fxPaint.shader = null
                fxPaint.color = Color.argb(a, 224, 240, 255)
                canvas.drawCircle(dx, dy, r, fxPaint)
                fxPaint.color = Color.argb((a * 0.85f).toInt(), 255, 255, 255)
                canvas.drawCircle(dx - r * 0.28f, dy - r * 0.28f, r * 0.32f, fxPaint)
            }
        }

        // 4. Snow resting slowly along the window sill right behind the mug
        if (snowAccumulation > 0.02f) {
            val sillAlpha = (snowAccumulation * 225f).toInt().coerceIn(0, 235)
            fxPaint.shader = null
            fxPaint.color = Color.argb(sillAlpha, 238, 245, 255)
            val sillH = h * (0.008f + snowAccumulation * 0.015f)
            tempRect.set(left + w * 0.415f, top + h * 0.787f - sillH, left + w * 1.005f, top + h * 0.794f)
            canvas.drawRoundRect(tempRect, sillH * 0.6f, sillH * 0.6f, fxPaint)
        }
    }

    /**
     * Brightens the exterior Cafe neon sign, street lamp lantern, glowing storefront windows,
     * distant apartment lights, and wet-road golden reflections at night using additive bloom!
     */
    fun drawCafeNightLights(
        canvas: Canvas,
        cityDstRect: RectF,
        timeSeconds: Float,
    ) {
        val nightFactor = (1f - smoothDayMix).coerceIn(0f, 1f)
        if (nightFactor < 0.04f) return

        val cw = cityDstRect.width()
        val ch = cityDstRect.height()
        val cl = cityDstRect.left
        val ct = cityDstRect.top

        val glowR = cw * 0.14f
        if (warmBloomShader == null || abs(cachedLampGlowR - glowR) > 2f) {
            cachedLampGlowR = glowR
            warmBloomShader = RadialGradient(
                0f, 0f, glowR,
                intArrayOf(
                    Color.argb(145, 255, 206, 108),
                    Color.argb(65, 255, 162, 62),
                    Color.TRANSPARENT,
                ),
                floatArrayOf(0f, 0.42f, 1f),
                Shader.TileMode.CLAMP,
            )
            lampCoreShader = RadialGradient(
                0f, 0f, glowR * 0.55f,
                intArrayOf(
                    Color.argb(215, 255, 244, 196),
                    Color.argb(95, 255, 198, 92),
                    Color.TRANSPARENT,
                ),
                floatArrayOf(0f, 0.45f, 1f),
                Shader.TileMode.CLAMP,
            )
        }

        setAddBlend(additivePaint)

        // Subtle lively warm pulse on the neon "Cafe" sign & street lamp
        val neonPulse = 0.90f + 0.10f * sin(timeSeconds * 1.9f)
        val lampPulse = 0.94f + 0.06f * sin(timeSeconds * 2.6f + 1.1f)

        // 1. Foreground street lamp lantern bright golden core + wide halo (city ~0.855, 0.485)
        drawRadialGlow(
            canvas,
            cl + cw * 0.855f,
            ct + ch * 0.485f,
            glowR * 1.25f,
            warmBloomShader,
            (nightFactor * lampPulse * 235f).toInt().coerceIn(0, 255),
        )
        drawRadialGlow(
            canvas,
            cl + cw * 0.855f,
            ct + ch * 0.485f,
            glowR * 0.58f,
            lampCoreShader,
            (nightFactor * lampPulse * 230f).toInt().coerceIn(0, 255),
        )

        // 2. "Cafe" glowing neon sign bloom (city ~0.785, 0.598)
        drawRadialGlow(
            canvas,
            cl + cw * 0.770f,
            ct + ch * 0.600f,
            glowR * 0.98f,
            warmBloomShader,
            (nightFactor * neonPulse * 195f).toInt().coerceIn(0, 255),
        )
        drawRadialGlow(
            canvas,
            cl + cw * 0.835f,
            ct + ch * 0.602f,
            glowR * 0.86f,
            warmBloomShader,
            (nightFactor * neonPulse * 175f).toInt().coerceIn(0, 255),
        )

        // 3. Cafe glowing storefront windows (warm golden inviting interior!)
        drawRadialGlow(
            canvas,
            cl + cw * 0.825f,
            ct + ch * 0.735f,
            glowR * 1.35f,
            warmBloomShader,
            (nightFactor * 185f).toInt().coerceIn(0, 255),
        )
        drawRadialGlow(
            canvas,
            cl + cw * 0.930f,
            ct + ch * 0.735f,
            glowR * 1.15f,
            warmBloomShader,
            (nightFactor * 170f).toInt().coerceIn(0, 255),
        )

        // 4. Distant apartment lit windows & far street lamps
        drawRadialGlow(
            canvas,
            cl + cw * 0.945f,
            ct + ch * 0.355f,
            glowR * 0.72f,
            warmBloomShader,
            (nightFactor * 145f).toInt().coerceIn(0, 255),
        )
        drawRadialGlow(
            canvas,
            cl + cw * 0.815f,
            ct + ch * 0.435f,
            glowR * 0.52f,
            warmBloomShader,
            (nightFactor * 135f).toInt().coerceIn(0, 255),
        )
        drawRadialGlow(
            canvas,
            cl + cw * 0.545f,
            ct + ch * 0.724f,
            glowR * 0.55f,
            warmBloomShader,
            (nightFactor * 155f).toInt().coerceIn(0, 255),
        )

        // 5. Warm shimmering wet road golden reflection right under the cafe
        drawRadialGlow(
            canvas,
            cl + cw * 0.88f,
            ct + ch * 0.84f,
            glowR * 1.4f,
            warmBloomShader,
            (nightFactor * 120f).toInt().coerceIn(0, 255),
        )

        additivePaint.shader = null
        clearBlend(additivePaint)
    }

    private fun drawRadialGlow(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        radius: Float,
        shader: RadialGradient?,
        alpha: Int,
    ) {
        if (shader == null || alpha < 6 || cachedLampGlowR <= 1f) return
        val baseR = if (shader === lampCoreShader) cachedLampGlowR * 0.55f else cachedLampGlowR
        val scale = radius / baseR
        additivePaint.shader = shader
        additivePaint.alpha = alpha
        canvas.save()
        canvas.translate(cx, cy)
        canvas.scale(scale, scale)
        canvas.drawCircle(0f, 0f, baseR, additivePaint)
        canvas.restore()
    }

    /**
     * Gentle sunlight spill entering the cafe room during daytime (varies by Bright / Hazy / Minimal).
     */
    fun drawIndoorSunlightOverlay(
        canvas: Canvas,
        fgRect: RectF,
        timeSeconds: Float,
    ) {
        if (smoothDayMix < 0.03f) return
        val strength = smoothDayMix * (1f - wStorm * 0.72f) *
            (smoothSunBright * 1.0f + smoothSunHazy * 0.72f + smoothSunMinimal * 0.32f)
        if (strength < 0.03f) return

        val left = fgRect.left
        val top = fgRect.top
        val w = fgRect.width()
        val h = fgRect.height()

        setAddBlend(additivePaint)
        val pulse = 0.94f + 0.06f * sin(timeSeconds * 0.55f)
        val glowCx = left + w * 0.88f
        val glowCy = top + h * 0.16f
        val glowRadius = max(w, h) * 0.78f
        val warmth = currentSummerWarmth
        val centerA = (strength * pulse * (48f + warmth * 34f)).toInt().coerceIn(0, 88)
        additivePaint.shader = RadialGradient(
            glowCx, glowCy, glowRadius,
            intArrayOf(
                Color.argb(centerA, 255, (236 - warmth * 20).toInt(), (186 - warmth * 56).toInt()),
                Color.argb((centerA * 0.52f).toInt(), 255, (214 - warmth * 24).toInt(), (142 - warmth * 48).toInt()),
                Color.TRANSPARENT,
            ),
            floatArrayOf(0f, 0.50f, 1f),
            Shader.TileMode.CLAMP,
        )
        additivePaint.alpha = 255
        canvas.drawCircle(glowCx, glowCy, glowRadius, additivePaint)
        additivePaint.shader = null
        clearBlend(additivePaint)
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

    fun release() {
        fogMaskBitmap.recycle()
        frostMaskBitmap.recycle()
        for (i in cloudBitmaps.indices) {
            cloudBitmaps[i]?.recycle()
            cloudBitmaps[i] = null
        }
        for (i in fogBankBitmaps.indices) {
            fogBankBitmaps[i]?.recycle()
            fogBankBitmaps[i] = null
        }
    }
}
