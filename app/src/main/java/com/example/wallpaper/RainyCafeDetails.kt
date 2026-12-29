package com.example.wallpaper

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/**
 * Zero-allocation foreground details for Rainy Cafe Desk:
 *  1. Perspective-mapped editable chalkboard text (auto-wrap, auto-fit, max 40 chars) + smiley
 *  2. Cute desk cat between books and mug (sits & blinks normally; curls up sleeping with "Zzz" while charging)
 *  3. Soft rising mug steam scaled by battery % (stops below 15%)
 *  4. Small coffee level gauge on the mug front scaled by battery %
 */
class RainyCafeDetails(chalkTypeface: Typeface) {
    // Chalkboard rendering (perspective matrix avoids allocations inside draw loop)
    private val boardSrcPts = floatArrayOf(0f, 0f, BOARD_CANVAS_W, 0f, BOARD_CANVAS_W, BOARD_CANVAS_H, 0f, BOARD_CANVAS_H)
    private val boardDstPts = FloatArray(8)
    private val boardMatrix = Matrix()

    private var cachedRawText: String? = null
    private val cachedLines = ArrayList<String>(6)
    private var cachedTextSize = 26f
    private var cachedLineHeight = 32f
    private var cachedStartY = 60f

    private val chalkPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        typeface = Typeface.create(chalkTypeface, Typeface.NORMAL)
        textAlign = Paint.Align.CENTER
    }
    private val smileyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val smileyDotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val smileyArcRect = RectF()

    // Layered coffee steam wisp & puff paints (always clearly readable day or night!)
    private val steamWispCount = 4
    private val steamWispPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val steamPuffPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val steamPath = Path()

    // Clear nighttime glass of water paints & paths
    private val glassFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val glassStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val glassPath = Path()
    private val waterPath = Path()
    private val glassRect = RectF()

    // Coffee level gauge paints
    private val gaugeBgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val gaugeFillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val gaugeStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val gaugeRect = RectF()

    // Cute cat paints & reusable path/rect
    private val catFurPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val catShadePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val catAccentPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val catLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val catZzzPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(chalkTypeface, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
    }
    private val catPath = Path()
    private val catRect = RectF()

    fun drawBoardText(
        canvas: Canvas,
        fgRect: RectF,
        text: String,
        lampVisualMix: Float,
    ) {
        val cleanText = text.trim().ifBlank { WallpaperConfig.DEFAULT_CAFE_BOARD_TEXT }
            .take(WallpaperConfig.MAX_CAFE_BOARD_CHARS)
        if (cleanText != cachedRawText) {
            layoutBoardText(cleanText)
            cachedRawText = cleanText
        }

        val left = fgRect.left
        val top = fgRect.top
        val w = fgRect.width()
        val h = fgRect.height()

        // Map virtual board canvas onto exact wooden frame inner corners
        boardDstPts[0] = left + w * RainyCafeAssets.BOARD_TL_X
        boardDstPts[1] = top + h * RainyCafeAssets.BOARD_TL_Y
        boardDstPts[2] = left + w * RainyCafeAssets.BOARD_TR_X
        boardDstPts[3] = top + h * RainyCafeAssets.BOARD_TR_Y
        boardDstPts[4] = left + w * RainyCafeAssets.BOARD_BR_X
        boardDstPts[5] = top + h * RainyCafeAssets.BOARD_BR_Y
        boardDstPts[6] = left + w * RainyCafeAssets.BOARD_BL_X
        boardDstPts[7] = top + h * RainyCafeAssets.BOARD_BL_Y
        boardMatrix.setPolyToPoly(boardSrcPts, 0, boardDstPts, 0, 4)

        val chalkR = (158f + lampVisualMix * 92f).toInt().coerceIn(0, 255)
        val chalkG = (176f + lampVisualMix * 44f).toInt().coerceIn(0, 255)
        val chalkB = (212f - lampVisualMix * 16f).toInt().coerceIn(0, 255)
        val chalkColor = Color.argb(238, chalkR, chalkG, chalkB)

        canvas.save()
        canvas.concat(boardMatrix)

        chalkPaint.textSize = cachedTextSize
        chalkPaint.color = chalkColor
        var y = cachedStartY
        for (i in 0 until cachedLines.size) {
            canvas.drawText(cachedLines[i], BOARD_CANVAS_W * 0.5f, y, chalkPaint)
            y += cachedLineHeight
        }

        // Draw cute smiley right below the text
        val smileyCenterY = (y + cachedLineHeight * 0.30f).coerceAtMost(BOARD_CANVAS_H - 42f)
        val sr = 24f
        val scx = BOARD_CANVAS_W * 0.5f
        smileyDotPaint.color = chalkColor
        canvas.drawCircle(scx - sr * 0.42f, smileyCenterY - sr * 0.42f, 3.6f, smileyDotPaint)
        canvas.drawCircle(scx + sr * 0.42f, smileyCenterY - sr * 0.42f, 3.6f, smileyDotPaint)
        smileyPaint.color = chalkColor
        smileyPaint.strokeWidth = 3.8f
        smileyArcRect.set(scx - sr, smileyCenterY - sr * 0.72f, scx + sr, smileyCenterY + sr * 0.58f)
        canvas.drawArc(smileyArcRect, 20f, 140f, false, smileyPaint)

        canvas.restore()
    }

    private fun layoutBoardText(text: String) {
        cachedLines.clear()
        val maxWidth = BOARD_CANVAS_W * 0.78f
        val maxTextAreaH = BOARD_CANVAS_H * 0.58f
        val words = text.split(' ').filter { it.isNotEmpty() }

        var chosenSize = 36f
        val minSize = 15f
        while (chosenSize >= minSize) {
            chalkPaint.textSize = chosenSize
            cachedLines.clear()
            var line = ""
            for (word in words) {
                val candidate = if (line.isEmpty()) word else "$line $word"
                if (chalkPaint.measureText(candidate) <= maxWidth) {
                    line = candidate
                } else {
                    if (line.isNotEmpty()) cachedLines.add(line)
                    // Break overly long single word safely
                    if (chalkPaint.measureText(word) > maxWidth) {
                        var chunk = ""
                        for (ch in word) {
                            val test = chunk + ch
                            if (chalkPaint.measureText(test) <= maxWidth || chunk.isEmpty()) {
                                chunk = test
                            } else {
                                cachedLines.add(chunk)
                                chunk = ch.toString()
                            }
                        }
                        line = chunk
                    } else {
                        line = word
                    }
                }
            }
            if (line.isNotEmpty()) cachedLines.add(line)

            val lineH = chosenSize * 1.18f
            val totalH = cachedLines.size * lineH
            if (totalH <= maxTextAreaH && cachedLines.size <= 5) {
                cachedTextSize = chosenSize
                cachedLineHeight = lineH
                val blockWithSmiley = totalH + 62f
                cachedStartY = ((BOARD_CANVAS_H - blockWithSmiley) * 0.5f + chosenSize * 0.85f)
                    .coerceAtLeast(chosenSize + 18f)
                return
            }
            chosenSize -= 2f
        }

        cachedTextSize = minSize
        cachedLineHeight = minSize * 1.18f
        cachedStartY = 48f
    }

    /**
     * Small level gauge on the mug front that drops smoothly with battery %.
     * Shows warm amber coffee in daytime and cool crystal water blue at night on the same mug.
     */
    fun drawMugBatteryGauge(
        canvas: Canvas,
        fgRect: RectF,
        batteryPercent: Int,
        isCharging: Boolean,
        lampVisualMix: Float,
        dayMix: Float,
        timeSeconds: Float,
        density: Float,
    ) {
        val left = fgRect.left
        val top = fgRect.top
        val w = fgRect.width()
        val h = fgRect.height()

        val pct = batteryPercent.coerceIn(0, 100) / 100f
        val barW = w * 0.145f
        val barH = max(5f * density, h * 0.0085f)
        val barLeft = left + w * 0.580f
        val barTop = top + h * 0.802f
        val corner = barH * 0.5f

        gaugeRect.set(barLeft, barTop, barLeft + barW, barTop + barH)
        gaugeBgPaint.color = Color.argb(155, 18, 20, 24)
        canvas.drawRoundRect(gaugeRect, corner, corner, gaugeBgPaint)

        val fillW = (barW - 2f * density) * pct
        if (fillW > 1f) {
            val fillColor = when {
                isCharging -> Color.rgb(122, 232, 168)
                batteryPercent < 15 -> Color.rgb(238, 106, 94)
                batteryPercent < 35 -> Color.rgb(244, 178, 86)
                else -> {
                    val coffeeR = (198 + lampVisualMix * 52).toInt().coerceAtMost(255)
                    val coffeeG = (142 + lampVisualMix * 56).toInt().coerceAtMost(255)
                    val coffeeB = (78 + lampVisualMix * 30).toInt().coerceAtMost(255)
                    Color.rgb(coffeeR, coffeeG, coffeeB)
                }
            }
            val pulse = if (isCharging) (0.78f + 0.22f * sin(timeSeconds * 4.2f)) else 1f
            gaugeFillPaint.color = Color.argb(
                (230f * pulse).toInt().coerceIn(0, 255),
                Color.red(fillColor),
                Color.green(fillColor),
                Color.blue(fillColor),
            )
            gaugeRect.set(
                barLeft + density,
                barTop + density,
                barLeft + density + fillW,
                barTop + barH - density,
            )
            canvas.drawRoundRect(gaugeRect, corner * 0.8f, corner * 0.8f, gaugeFillPaint)
        }

        gaugeStrokePaint.strokeWidth = 1.0f * density
        gaugeStrokePaint.color = Color.argb(
            125,
            (200 + 55 * dayMix).toInt().coerceAtMost(255),
            (226 + 2 * dayMix).toInt().coerceAtMost(255),
            (250 - 66 * dayMix).toInt().coerceAtLeast(180),
        )
        gaugeRect.set(barLeft, barTop, barLeft + barW, barTop + barH)
        canvas.drawRoundRect(gaugeRect, corner, corner, gaugeStrokePaint)
    }

    /**
     * Clearly visible, cozy curling steam wisps & soft vapor puffs rising from the coffee mug.
     * Visible in BOTH daytime and nighttime (never hidden behind dayMix cutoff), scaling gently
     * with battery level so low battery feels dimmer while normal charge steams invitingly.
     */
    fun drawMugSteam(
        canvas: Canvas,
        fgRect: RectF,
        batteryPercent: Int,
        timeSeconds: Float,
        lampVisualMix: Float,
        dayMix: Float,
        density: Float,
    ) {
        if (batteryPercent < 5) return
        val batteryFactor = ((batteryPercent - 5f) / 95f).coerceIn(0.45f, 1.0f)
        val timeOfDayBoost = 0.86f + dayMix * 0.14f
        val strength = batteryFactor * timeOfDayBoost

        val left = fgRect.left
        val top = fgRect.top
        val w = fgRect.width()
        val h = fgRect.height()

        val rimX = left + w * 0.651f
        val rimY = top + h * 0.696f
        val riseH = h * (0.095f + batteryFactor * 0.072f)

        // Subtle warm-tinted ivory steam reads cleanly against blue rain, bright sky, amber dust & thick fog
        val baseR = (250 + lampVisualMix * 5).toInt().coerceAtMost(255)
        val baseG = (244 + lampVisualMix * 5).toInt().coerceAtMost(255)
        val baseB = (238 - lampVisualMix * 14).toInt().coerceAtLeast(214)

        // 1. Soft rising translucent vapor puffs floating gently off the rim
        for (i in 0..4) {
            val cycle = (timeSeconds * (0.28f + i * 0.04f) + i * 0.21f) % 1f
            val env = sin(cycle * PI.toFloat())
            val puffAlpha = (env * strength * 76f).toInt().coerceIn(0, 88)
            if (puffAlpha < 5) continue
            val driftX = (i - 2) * w * 0.022f + sin(timeSeconds * 1.1f + i * 1.6f) * w * 0.018f
            val px = rimX + driftX
            val py = rimY - cycle * riseH * 0.92f
            val rx = w * (0.024f + cycle * 0.032f)
            val ry = h * (0.014f + cycle * 0.020f)
            steamPuffPaint.color = Color.argb(puffAlpha, baseR, baseG, baseB)
            glassRect.set(px - rx, py - ry, px + rx, py + ry)
            canvas.drawOval(glassRect, steamPuffPaint)
        }

        // 2. Four graceful curling ribbons with soft vapor halo + crisp luminous inner core
        for (i in 0 until steamWispCount) {
            val cycle = (timeSeconds * (0.31f + i * 0.045f) + i * 0.26f) % 1f
            val env = sin(cycle * PI.toFloat())
            val coreAlpha = (env * strength * (222f - i * 16f)).toInt().coerceIn(0, 232)
            val haloAlpha = (coreAlpha * 0.44f).toInt().coerceIn(0, 108)
            if (coreAlpha < 8) continue

            val offsetX = (i - 1.5f) * w * 0.034f
            val startX = rimX + offsetX
            val startY = rimY + h * 0.004f - cycle * riseH * 0.14f
            val curH = riseH * (0.64f + cycle * 0.48f)
            val sway1 = sin(timeSeconds * 1.55f + i * 2.0f) * w * 0.026f
            val sway2 = cos(timeSeconds * 1.20f + i * 1.65f) * w * 0.030f

            steamPath.reset()
            steamPath.moveTo(startX, startY)
            steamPath.cubicTo(
                startX + sway1,
                startY - curH * 0.34f,
                startX - sway2,
                startY - curH * 0.68f,
                startX + sway1 * 0.9f,
                startY - curH,
            )
            // Soft outer feathered vapor plume
            steamWispPaint.strokeWidth = (10.5f - i * 1.0f) * density
            steamWispPaint.color = Color.argb(haloAlpha, baseR, baseG, baseB)
            canvas.drawPath(steamPath, steamWispPaint)
            // Subtle warm shadow offset on bright sky/fog so white steam never washes out
            if (dayMix > 0.25f) {
                steamWispPaint.strokeWidth = (5.2f - i * 0.5f) * density
                steamWispPaint.color = Color.argb((coreAlpha * 0.18f * dayMix).toInt(), 92, 74, 56)
                canvas.save()
                canvas.translate(1.2f * density, 1.0f * density)
                canvas.drawPath(steamPath, steamWispPaint)
                canvas.restore()
            }
            // Crisp inner curling wisp
            steamWispPaint.strokeWidth = (3.8f - i * 0.4f) * density
            steamWispPaint.color = Color.argb(coreAlpha, baseR, baseG, baseB)
            canvas.drawPath(steamPath, steamWispPaint)
        }
    }

    /**
     * Cozy hot-coffee rim sheen and pulsing mint charging arc along the cork coaster.
     */
    fun drawCoffeeMugAccents(
        canvas: Canvas,
        fgRect: RectF,
        batteryPercent: Int,
        isCharging: Boolean,
        lampVisualMix: Float,
        dayMix: Float,
        timeSeconds: Float,
        density: Float,
    ) {
        val left = fgRect.left
        val top = fgRect.top
        val w = fgRect.width()
        val h = fgRect.height()

        val cx = left + w * 0.651f
        val rimY = top + h * 0.703f
        val openRx = w * 0.118f
        val openRy = h * 0.0068f

        // Subtle warm coffee shimmer on the rim opening matching the cozy lamp light
        val shimmer = 0.85f + 0.15f * sin(timeSeconds * 1.9f)
        glassRect.set(cx - openRx * 0.96f, rimY - openRy * 1.05f, cx + openRx * 0.96f, rimY + openRy * 1.05f)
        glassStrokePaint.strokeWidth = 1.4f * density
        glassStrokePaint.color = Color.argb(
            (shimmer * (92f + lampVisualMix * 56f + dayMix * 28f)).toInt().coerceIn(0, 185),
            (224 + lampVisualMix * 30).toInt().coerceAtMost(255),
            (196 + lampVisualMix * 28).toInt().coerceAtMost(255),
            (158 + lampVisualMix * 20).toInt().coerceAtMost(230),
        )
        canvas.drawArc(glassRect, 14f, 152f, false, glassStrokePaint)

        // Subtle pulsing mint ring along the coaster if charging
        if (isCharging && batteryPercent >= 0) {
            val pulse = 0.6f + 0.4f * sin(timeSeconds * 4.0f)
            glassStrokePaint.strokeWidth = 1.8f * density
            glassStrokePaint.color = Color.argb((pulse * 195f).toInt(), 126, 236, 178)
            glassRect.set(
                left + w * 0.525f,
                top + h * 0.808f,
                left + w * 0.778f,
                top + h * 0.826f,
            )
            canvas.drawArc(glassRect, 0f, 180f, false, glassStrokePaint)
        }
    }

    /**
     * Cute cat sitting on the desk between the books and mug.
     *  - Normal: sits upright, gentle breathing, swaying tail, periodic blinking
     *  - Charging: curls up sleeping with closed eyes and floating "Zzz"
     */
    fun drawDeskCat(
        canvas: Canvas,
        fgRect: RectF,
        isCharging: Boolean,
        lampVisualMix: Float,
        timeSeconds: Float,
        density: Float,
    ) {
        val left = fgRect.left
        val top = fgRect.top
        val w = fgRect.width()
        val h = fgRect.height()

        // Grounded cleanly on the wooden desk surface right between the books and mug coaster
        val cx = left + w * 0.468f
        val baseY = top + h * 0.818f
        val unit = w * 0.044f

        val furR = (176 + lampVisualMix * 48).toInt().coerceIn(0, 255)
        val furG = (138 + lampVisualMix * 36).toInt().coerceIn(0, 255)
        val furB = (108 + lampVisualMix * 10).toInt().coerceIn(0, 255)
        val furColor = Color.rgb(furR, furG, furB)
        val shadeColor = Color.rgb((furR * 0.72f).toInt(), (furG * 0.68f).toInt(), (furB * 0.66f).toInt())
        val creamColor = Color.rgb(
            (225 + lampVisualMix * 26).toInt().coerceAtMost(255),
            (210 + lampVisualMix * 22).toInt().coerceAtMost(255),
            (196 + lampVisualMix * 16).toInt().coerceAtMost(255),
        )
        val lineColor = Color.rgb(52, 34, 24)

        // Contact shadow on desk
        catShadePaint.color = Color.argb(115, 18, 10, 6)
        catRect.set(cx - unit * 1.45f, baseY - unit * 0.22f, cx + unit * 1.45f, baseY + unit * 0.20f)
        canvas.drawOval(catRect, catShadePaint)

        catFurPaint.color = furColor
        catAccentPaint.color = creamColor
        catLinePaint.color = lineColor
        catLinePaint.strokeWidth = max(1.3f, 1.5f * density)

        val breath = sin(timeSeconds * if (isCharging) 1.5f else 2.2f) * unit * 0.045f

        if (isCharging) {
            // ==== SLEEPING CURLED-UP CAT ====
            // Curled body oval
            catRect.set(cx - unit * 1.25f, baseY - unit * 0.92f - breath, cx + unit * 1.25f, baseY + unit * 0.08f)
            canvas.drawOval(catRect, catFurPaint)

            // Cozy tail wrapped around front
            catLinePaint.color = shadeColor
            catLinePaint.strokeWidth = unit * 0.26f
            catRect.set(cx - unit * 1.12f, baseY - unit * 0.56f, cx + unit * 1.10f, baseY + unit * 0.10f)
            canvas.drawArc(catRect, 12f, 148f, false, catLinePaint)

            // Head tucked gently to the left side
            val hx = cx - unit * 0.62f
            val hy = baseY - unit * 0.44f - breath * 0.7f
            val hr = unit * 0.54f
            canvas.drawCircle(hx, hy, hr, catFurPaint)

            // Soft ears
            drawCatEar(canvas, hx - hr * 0.62f, hy - hr * 0.52f, hx - hr * 0.92f, hy - hr * 1.22f, hx - hr * 0.12f, hy - hr * 0.85f)
            drawCatEar(canvas, hx + hr * 0.14f, hy - hr * 0.82f, hx + hr * 0.52f, hy - hr * 1.26f, hx + hr * 0.74f, hy - hr * 0.50f)

            // Closed peaceful curved eyes
            catLinePaint.color = lineColor
            catLinePaint.strokeWidth = max(1.2f, 1.35f * density)
            catRect.set(hx - hr * 0.50f, hy - hr * 0.06f, hx - hr * 0.12f, hy + hr * 0.22f)
            canvas.drawArc(catRect, 15f, 150f, false, catLinePaint)
            catRect.set(hx + hr * 0.08f, hy - hr * 0.06f, hx + hr * 0.46f, hy + hr * 0.22f)
            canvas.drawArc(catRect, 15f, 150f, false, catLinePaint)

            // Cute tiny pink nose
            catAccentPaint.color = Color.rgb(228, 146, 142)
            canvas.drawCircle(hx - hr * 0.02f, hy + hr * 0.26f, hr * 0.11f, catAccentPaint)

            // Soft floating "Zzz"
            for (i in 0..2) {
                val p = (timeSeconds * 0.48f + i * 0.33f) % 1f
                val env = sin(p * PI.toFloat())
                val a = (env * 230f).toInt().coerceIn(0, 240)
                if (a < 10) continue
                catZzzPaint.color = Color.argb(a, 255, 240, 200)
                catZzzPaint.textSize = unit * (0.46f + p * 0.36f)
                val zx = hx + unit * (0.18f + p * 0.92f) + sin(p * 6f) * unit * 0.10f
                val zy = hy - unit * (0.72f + p * 1.45f)
                canvas.drawText(if (i % 2 == 0) "z" else "Z", zx, zy, catZzzPaint)
            }
        } else {
            // ==== SITTING & BLINKING CAT ====
            // Swaying tail behind right side
            val tailSway = sin(timeSeconds * 2.1f) * unit * 0.28f
            catLinePaint.color = shadeColor
            catLinePaint.strokeWidth = unit * 0.24f
            catPath.reset()
            catPath.moveTo(cx + unit * 0.62f, baseY - unit * 0.20f)
            catPath.quadTo(
                cx + unit * 1.38f + tailSway,
                baseY - unit * 0.58f,
                cx + unit * 1.15f + tailSway * 1.3f,
                baseY - unit * 1.32f,
            )
            canvas.drawPath(catPath, catLinePaint)

            // Seated plump body
            catRect.set(cx - unit * 0.78f, baseY - unit * 1.46f - breath, cx + unit * 0.78f, baseY + unit * 0.06f)
            canvas.drawOval(catRect, catFurPaint)

            // Cream belly chest patch
            catRect.set(cx - unit * 0.38f, baseY - unit * 1.18f - breath, cx + unit * 0.38f, baseY - unit * 0.16f)
            canvas.drawOval(catRect, catAccentPaint)

            // Tiny front paws
            catRect.set(cx - unit * 0.44f, baseY - unit * 0.22f, cx - unit * 0.08f, baseY + unit * 0.08f)
            canvas.drawOval(catRect, catAccentPaint)
            catRect.set(cx + unit * 0.08f, baseY - unit * 0.22f, cx + unit * 0.44f, baseY + unit * 0.08f)
            canvas.drawOval(catRect, catAccentPaint)

            // Head
            val hx = cx
            val hy = baseY - unit * 1.66f - breath * 1.1f
            val hr = unit * 0.64f
            canvas.drawCircle(hx, hy, hr, catFurPaint)

            // Ears
            drawCatEar(canvas, hx - hr * 0.74f, hy - hr * 0.44f, hx - hr * 0.90f, hy - hr * 1.32f, hx - hr * 0.16f, hy - hr * 0.82f)
            drawCatEar(canvas, hx + hr * 0.16f, hy - hr * 0.82f, hx + hr * 0.90f, hy - hr * 1.32f, hx + hr * 0.74f, hy - hr * 0.44f)

            // Periodic natural blinking every ~3.8 seconds
            val blinkPhase = timeSeconds % 3.8f
            val isBlinking = blinkPhase > 3.62f || (blinkPhase > 3.44f && blinkPhase < 3.52f)
            if (isBlinking) {
                catLinePaint.color = lineColor
                catLinePaint.strokeWidth = max(1.3f, 1.4f * density)
                canvas.drawLine(hx - hr * 0.46f, hy - hr * 0.04f, hx - hr * 0.14f, hy - hr * 0.04f, catLinePaint)
                canvas.drawLine(hx + hr * 0.14f, hy - hr * 0.04f, hx + hr * 0.46f, hy - hr * 0.04f, catLinePaint)
            } else {
                catLinePaint.color = lineColor
                catAccentPaint.color = lineColor
                canvas.drawCircle(hx - hr * 0.32f, hy - hr * 0.04f, hr * 0.13f, catAccentPaint)
                canvas.drawCircle(hx + hr * 0.32f, hy - hr * 0.04f, hr * 0.13f, catAccentPaint)
                // Tiny eye highlights
                catAccentPaint.color = Color.WHITE
                canvas.drawCircle(hx - hr * 0.36f, hy - hr * 0.08f, hr * 0.05f, catAccentPaint)
                canvas.drawCircle(hx + hr * 0.28f, hy - hr * 0.08f, hr * 0.05f, catAccentPaint)
            }

            // Cute tiny nose & mouth
            catAccentPaint.color = Color.rgb(228, 146, 142)
            canvas.drawCircle(hx, hy + hr * 0.20f, hr * 0.09f, catAccentPaint)
            catLinePaint.color = lineColor
            catLinePaint.strokeWidth = max(1.0f, 1.15f * density)
            catRect.set(hx - hr * 0.20f, hy + hr * 0.18f, hx, hy + hr * 0.36f)
            canvas.drawArc(catRect, 0f, 160f, false, catLinePaint)
            catRect.set(hx, hy + hr * 0.18f, hx + hr * 0.20f, hy + hr * 0.36f)
            canvas.drawArc(catRect, 20f, 160f, false, catLinePaint)
        }
    }

    private fun drawCatEar(canvas: Canvas, x1: Float, y1: Float, x2: Float, y2: Float, x3: Float, y3: Float) {
        catPath.reset()
        catPath.moveTo(x1, y1)
        catPath.lineTo(x2, y2)
        catPath.lineTo(x3, y3)
        catPath.close()
        canvas.drawPath(catPath, catFurPaint)

        // Tiny warm inner ear triangle
        val ix1 = x1 + (x2 - x1) * 0.22f + (x3 - x1) * 0.15f
        val iy1 = y1 + (y2 - y1) * 0.22f + (y3 - y1) * 0.15f
        val ix2 = x2 + (x1 - x2) * 0.20f + (x3 - x2) * 0.20f
        val iy2 = y2 + (y1 - y2) * 0.20f + (y3 - y2) * 0.20f
        val ix3 = x3 + (x2 - x3) * 0.22f + (x1 - x3) * 0.15f
        val iy3 = y3 + (y2 - y3) * 0.22f + (y1 - y3) * 0.15f
        catPath.reset()
        catPath.moveTo(ix1, iy1)
        catPath.lineTo(ix2, iy2)
        catPath.lineTo(ix3, iy3)
        catPath.close()
        catAccentPaint.color = Color.rgb(226, 158, 152)
        canvas.drawPath(catPath, catAccentPaint)
    }

    companion object {
        private const val BOARD_CANVAS_W = 240f
        private const val BOARD_CANVAS_H = 340f
    }
}
