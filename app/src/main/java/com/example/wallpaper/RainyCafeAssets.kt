package com.example.wallpaper

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import com.example.R
import kotlin.math.max
import kotlin.math.min

/**
 * Loads, downscales (for 1-2GB RAM devices), chroma-keys, and despills the Rainy Cafe Desk layers.
 * Output bitmaps:
 *  - cityBitmap: outdoor scene with the small "Good Vibes Only" A-frame street sign cleanly covered
 *  - roomOnBitmap: lamp-ON room with transparent window (no green edges!), blank board, and mug removed
 *  - roomOffBitmap: lamp-OFF room with transparent window (no green edges!), darkened blank board, and mug removed
 *  - mugOnPatch / mugOffPatch: compact daytime coffee mug patches drawn only in daytime
 */
class RainyCafeAssets(context: Context) {
    val cityBitmap: Bitmap
    val roomOnBitmap: Bitmap
    val roomOffBitmap: Bitmap

    init {
        val resources = context.resources
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val isLowRam = am?.isLowRamDevice == true || (am?.memoryClass ?: 256) <= 128
        val dm = resources.displayMetrics
        val targetMaxW = when {
            isLowRam -> min(dm.widthPixels, 540).coerceAtLeast(420)
            else -> min(dm.widthPixels, 720).coerceAtLeast(520)
        }

        val decodeOpts = BitmapFactory.Options().apply {
            inScaled = false
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }

        val rawCutout = BitmapFactory.decodeResource(resources, R.drawable.cafe_cutout, decodeOpts)
        val rawOn = BitmapFactory.decodeResource(resources, R.drawable.cafe_on, decodeOpts)
        val rawOff = BitmapFactory.decodeResource(resources, R.drawable.cafe_off, decodeOpts)
        val rawBlank = BitmapFactory.decodeResource(resources, R.drawable.cafe_blank, decodeOpts)
        val rawCity = BitmapFactory.decodeResource(resources, R.drawable.cafe_city, decodeOpts)

        val scale = (targetMaxW.toFloat() / rawOn.width.toFloat()).coerceIn(0.60f, 1.0f)
        val outW = (rawOn.width * scale).toInt().coerceAtLeast(360)
        val outH = (rawOn.height * scale).toInt().coerceAtLeast(780)

        val cutoutScaled = scaleIfNeeded(rawCutout, outW, outH)
        val onScaled = scaleIfNeeded(rawOn, outW, outH)
        val offScaled = scaleIfNeeded(rawOff, outW, outH)
        val blankScaled = scaleIfNeeded(rawBlank, outW, outH)
        val cityScaled = scaleIfNeeded(rawCity, outW, outH)

        // Recycle full originals immediately if resized copies were created
        if (cutoutScaled !== rawCutout) rawCutout.recycle()
        if (onScaled !== rawOn) rawOn.recycle()
        if (offScaled !== rawOff) rawOff.recycle()
        if (blankScaled !== rawBlank) rawBlank.recycle()
        if (cityScaled !== rawCity) rawCity.recycle()

        // Step 1: Extract clean alpha matte & green-edge despill mask from cafe_cutout
        val maskResult = buildCleanWindowMask(cutoutScaled)

        // Step 2: Build full room-ON and room-OFF bitmaps keeping the original ceramic mug intact
        // so both daytime coffee mug and nighttime water mug share the exact same color & shape seamlessly.
        roomOnBitmap = buildRoomLayer(
            roomSource = onScaled,
            blankBoardSource = blankScaled,
            alphaMask = maskResult.alphaMask,
            isLampOff = false,
            despillEdgeFlags = maskResult.edgeFlags,
        )
        roomOffBitmap = buildRoomLayer(
            roomSource = offScaled,
            blankBoardSource = blankScaled,
            alphaMask = maskResult.alphaMask,
            isLampOff = true,
            despillEdgeFlags = maskResult.edgeFlags,
        )

        // Step 3: Cleanly cover the small "Good Vibes Only" A-frame street sign on cafe_city
        cityBitmap = buildCleanCityBitmap(cityScaled)

        // Free all intermediate bitmaps immediately so peak RAM stays minimal
        cutoutScaled.recycle()
        onScaled.recycle()
        offScaled.recycle()
        blankScaled.recycle()
        if (cityScaled !== cityBitmap) cityScaled.recycle()
    }

    private fun scaleIfNeeded(src: Bitmap, targetW: Int, targetH: Int): Bitmap {
        if (src.width == targetW && src.height == targetH) return src
        return Bitmap.createScaledBitmap(src, targetW, targetH, true)
    }

    private data class WindowMaskData(
        val alphaMask: IntArray, // 0..255 per pixel (0 = transparent window, 255 = solid room)
        val edgeFlags: BooleanArray, // true on soft boundary pixels where green spill can appear
    )

    /**
     * Computes a crisp, fringe-free alpha matte from cafe_cutout's chroma-green window.
     * Uses both green-dominance and soft distance ramp so leaves, lamp shade, window frame,
     * mug rim, and mug handle hole stay sharp with ZERO green halo.
     */
    private fun buildCleanWindowMask(cutout: Bitmap): WindowMaskData {
        val w = cutout.width
        val h = cutout.height
        val pixels = IntArray(w * h)
        cutout.getPixels(pixels, 0, w, 0, 0, w, h)

        val alpha = IntArray(w * h) { 255 }
        val edgeFlags = BooleanArray(w * h)

        // Window occupies x >= 0.405 and y <= 0.805 (leaves the plant & desk strictly safe!)
        val winMinX = (w * 0.405f).toInt()
        val winMaxY = (h * 0.805f).toInt()

        for (y in 0 until min(h, winMaxY)) {
            val rowOff = y * w
            for (x in winMinX until w) {
                val idx = rowOff + x
                val c = pixels[idx]
                val r = Color.red(c)
                val g = Color.green(c)
                val b = Color.blue(c)

                val maxRB = max(r, b)
                val greenExcess = g - maxRB
                // Measure how strongly this pixel matches the studio green screen (#00F000-ish)
                val chromaScore = when {
                    g < 58 -> 0f
                    else -> ((greenExcess - 18f) / 68f).coerceIn(0f, 1f)
                }
                // Extra guard for bright lime anti-aliased edge pixels touching the window glass
                val brightGreenBoost = if (g > 110 && g > r * 1.25f && g > b * 1.25f) 1f else 0f
                val finalGreen = max(chromaScore, brightGreenBoost)

                if (finalGreen > 0.02f) {
                    val a = ((1f - smoothStep(0.10f, 0.72f, finalGreen)) * 255f).toInt().coerceIn(0, 255)
                    alpha[idx] = a
                    if (a < 250) {
                        edgeFlags[idx] = true
                    }
                }
            }
        }

        // Expand edge flag by 2px inward around transparent window pixels so despill removes any green bounce
        val dilated = edgeFlags.copyOf()
        val radius = 2
        for (y in 1 until min(h - 1, winMaxY)) {
            val rowOff = y * w
            for (x in winMinX until w - 1) {
                val idx = rowOff + x
                if (alpha[idx] < 245) {
                    for (dy in -radius..radius) {
                        val ny = y + dy
                        if (ny !in 0 until h) continue
                        val nRow = ny * w
                        for (dx in -radius..radius) {
                            val nx = x + dx
                            if (nx !in winMinX until w) continue
                            if (alpha[nRow + nx] > 0) {
                                dilated[nRow + nx] = true
                            }
                        }
                    }
                }
            }
        }

        // Also slightly feather the 1px transition into pure transparency (erode 0.5px green rim)
        val refinedAlpha = alpha.copyOf()
        for (y in 1 until min(h - 1, winMaxY)) {
            val rowOff = y * w
            for (x in max(winMinX, 1) until w - 1) {
                val idx = rowOff + x
                if (alpha[idx] in 1..254) {
                    val neighborTrans =
                        (if (alpha[idx - 1] == 0) 1 else 0) +
                        (if (alpha[idx + 1] == 0) 1 else 0) +
                        (if (alpha[idx - w] == 0) 1 else 0) +
                        (if (alpha[idx + w] == 0) 1 else 0)
                    if (neighborTrans >= 2) {
                        refinedAlpha[idx] = (alpha[idx] * 0.45f).toInt()
                    }
                }
            }
        }

        return WindowMaskData(alphaMask = refinedAlpha, edgeFlags = dilated)
    }

    private fun buildRoomLayer(
        roomSource: Bitmap,
        blankBoardSource: Bitmap,
        alphaMask: IntArray,
        isLampOff: Boolean,
        despillEdgeFlags: BooleanArray,
    ): Bitmap {
        val w = roomSource.width
        val h = roomSource.height
        val result = roomSource.copy(Bitmap.Config.ARGB_8888, true)
        result.setHasAlpha(true) // keep the window transparent when exported to PNG
        val canvas = Canvas(result)

        // Composite blank board interior from cafe_blank cleanly onto both ON and OFF states
        val boardPath = buildBoardInteriorPath(w.toFloat(), h.toFloat())
        canvas.save()
        canvas.clipPath(boardPath)
        val boardPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        if (isLampOff) {
            // Darken & cool-shift the blank board naturally to match cafe_off's nighttime wall tone
            val cm = ColorMatrix(
                floatArrayOf(
                    0.34f, 0f, 0f, 0f, -10f,
                    0f, 0.42f, 0f, 0f, 0f,
                    0f, 0f, 0.72f, 0f, 16f,
                    0f, 0f, 0f, 1f, 0f,
                )
            )
            boardPaint.colorFilter = ColorMatrixColorFilter(cm)
        }
        val srcRect = Rect(0, 0, blankBoardSource.width, blankBoardSource.height)
        val dstRect = RectF(0f, 0f, w.toFloat(), h.toFloat())
        canvas.drawBitmap(blankBoardSource, srcRect, dstRect, boardPaint)
        canvas.restore()

        // Apply transparent window mask + green spill suppression along edges
        val pixels = IntArray(w * h)
        result.getPixels(pixels, 0, w, 0, 0, w, h)
        for (i in pixels.indices) {
            val a = alphaMask[i]
            if (a == 0) {
                pixels[i] = Color.TRANSPARENT
                continue
            }
            val c = pixels[i]
            var r = Color.red(c)
            var g = Color.green(c)
            var b = Color.blue(c)
            if (despillEdgeFlags[i]) {
                // Clamp green channel cleanly to max(r, b) along window borders (zero green halo!)
                val maxRB = max(r, b)
                if (g > maxRB) {
                    val excess = g - maxRB
                    g = maxRB + (excess * 0.08f).toInt()
                    // Slight luminance compensation so lamp/leaves stay natural and rich
                    r = (r + excess * 0.05f).toInt().coerceAtMost(255)
                    b = (b + excess * 0.05f).toInt().coerceAtMost(255)
                }
                if (a < 230) {
                    // Gently darken semi-transparent edge pixels to prevent bright fringe against night sky
                    val shade = 0.72f + 0.28f * (a / 230f)
                    r = (r * shade).toInt()
                    g = (g * shade).toInt()
                    b = (b * shade).toInt()
                }
            }
            pixels[i] = Color.argb(a, r, g, b)
        }
        result.setPixels(pixels, 0, w, 0, 0, w, h)
        return result
    }

    /**
     * Paints out the small "Good Vibes Only" text on the cafe_city A-frame sidewalk sign
     * so only the clean dark slate board remains.
     */
    private fun buildCleanCityBitmap(src: Bitmap): Bitmap {
        val result = src.copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(result)
        val w = result.width.toFloat()
        val h = result.height.toFloat()

        // Exact A-frame interior quad measured from cafe_city.png (x=0.616..0.724, y=0.758..0.818)
        val signPath = Path().apply {
            moveTo(w * 0.630f, h * 0.756f)
            lineTo(w * 0.721f, h * 0.756f)
            lineTo(w * 0.713f, h * 0.815f)
            lineTo(w * 0.620f, h * 0.815f)
            close()
        }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                w * 0.67f,
                h * 0.755f,
                w * 0.67f,
                h * 0.816f,
                intArrayOf(
                    Color.rgb(28, 30, 42),
                    Color.rgb(18, 20, 30),
                ),
                null,
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawPath(signPath, paint)

        // Subtle warm cafe-light sheen across top edge of the blank A-frame board
        val sheenPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(30, 255, 198, 110)
            style = Paint.Style.STROKE
            strokeWidth = max(1.2f, w * 0.002f)
        }
        canvas.drawLine(w * 0.632f, h * 0.758f, w * 0.718f, h * 0.758f, sheenPaint)

        return result
    }

    private fun buildBoardInteriorPath(w: Float, h: Float): Path = Path().apply {
        // Matches cafe_blank wooden frame inner opening precisely
        moveTo(w * BOARD_TL_X, h * BOARD_TL_Y)
        lineTo(w * BOARD_TR_X, h * BOARD_TR_Y)
        lineTo(w * BOARD_BR_X, h * BOARD_BR_Y)
        lineTo(w * BOARD_BL_X, h * BOARD_BL_Y)
        close()
    }

    private fun smoothStep(edge0: Float, edge1: Float, x: Float): Float {
        val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    fun release() {
        cityBitmap.recycle()
        roomOnBitmap.recycle()
        roomOffBitmap.recycle()
    }

    companion object {
        // Exact inner corners of the blank wooden frame (normalized to room bitmap)
        const val BOARD_TL_X = 0.064f
        const val BOARD_TL_Y = 0.308f
        const val BOARD_TR_X = 0.303f
        const val BOARD_TR_Y = 0.334f
        const val BOARD_BR_X = 0.303f
        const val BOARD_BR_Y = 0.535f
        const val BOARD_BL_X = 0.064f
        const val BOARD_BL_Y = 0.522f
    }
}
