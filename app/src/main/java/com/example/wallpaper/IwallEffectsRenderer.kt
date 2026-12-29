package com.example.wallpaper

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.graphics.SweepGradient
import android.os.Build
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

/**
 * Procedural Canvas effects, AGSL hardware shader host (API 33+), wipeable condensation fog,
 * animated gradients, shooting stars, aurora, god rays, lightning, waves, ripples, fire,
 * scanlines, film grain, matrix rain, and analog clock rendering for `.iwall` v2 wallpapers.
 */
class IwallEffectsState(
    val id: String,
    val spec: IwallEffectSpec,
) {
    private val rng = Random(spec.seed)
    private val colorsInt = spec.colors.map { parseHexColorSafe(it, Color.WHITE) }.ifEmpty { listOf(Color.WHITE) }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
    private val path = Path()
    private val erasePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
        style = Paint.Style.FILL
    }

    // Wipeable fog buffer
    private var fogBitmap: Bitmap? = null
    private var fogCanvas: Canvas? = null
    private var lastRefogTime = 0f

    // Lightning state
    private var nextLightningAt = 3.5f + rng.nextFloat() * 5f
    private var lightningAlpha = 0f
    private val lightningPts = ArrayList<Pair<Float, Float>>()

    // Shooting star state
    private var meteorTimer = 2.0f + rng.nextFloat() * 4.5f
    private var meteorActive = false
    private var meteorProgress = 0f
    private var meteorStartX = 0.2f
    private var meteorStartY = 0.1f

    // Starfield points
    private val stars = List(spec.count.coerceIn(10, 180)) { i ->
        val sr = Random(spec.seed * 521 + i * 37)
        StarPoint(
            x = sr.nextFloat(),
            y = sr.nextFloat(),
            sizeDp = 0.6f + sr.nextFloat() * 2.1f,
            phase = sr.nextFloat() * 2f * PI.toFloat(),
            speed = 0.8f + sr.nextFloat() * 2.4f,
            depth = 0.3f + sr.nextFloat() * 0.9f,
            color = colorsInt[i % colorsInt.size],
        )
    }

    // Matrix columns
    private val matrixCols = List(spec.count.coerceIn(8, 48)) { i ->
        val mr = Random(spec.seed * 193 + i * 53)
        MatrixCol(
            xFrac = (i.toFloat() + 0.5f) / spec.count.coerceIn(8, 48),
            yFrac = mr.nextFloat(),
            speed = 0.14f + mr.nextFloat() * 0.28f,
            length = 8 + mr.nextInt(14),
            seed = mr.nextInt(9999),
        )
    }

    // Ambient ripples
    private val ripples = ArrayList<ActiveRipple>(8)

    fun triggerRipple(normX: Float, normY: Float, colorInt: Int? = null) {
        if (ripples.size >= 10) ripples.removeAt(0)
        ripples.add(
            ActiveRipple(
                x = normX,
                y = normY,
                progress = 0f,
                color = colorInt ?: colorsInt.first(),
            )
        )
    }

    fun wipeAt(normX: Float, normY: Float, radiusFrac: Float = 0.09f) {
        val bmp = fogBitmap ?: return
        val c = fogCanvas ?: return
        val cx = normX * bmp.width
        val cy = normY * bmp.height
        val r = radiusFrac * max(bmp.width, bmp.height)
        c.drawCircle(cx, cy, r, erasePaint)
    }

    fun draw(
        canvas: Canvas,
        bounds: RectF,
        ctx: IwallRuntimeContext,
        density: Float,
        alphaScale: Float,
        blendMode: String,
    ) {
        val effectiveAlpha = (spec.intensity * alphaScale).coerceIn(0f, 1.5f)
        if (effectiveAlpha <= 0.005f || bounds.width() <= 1f || bounds.height() <= 1f) return
        val useBlend = blendMode != "normal"
        if (useBlend) {
            applyIwallBlendMode(paint, blendMode)
            applyIwallBlendMode(strokePaint, blendMode)
        }

        when (spec.type) {
            "radial_glow", "bloom" -> drawRadialGlow(canvas, bounds, ctx, effectiveAlpha)
            "light_cone" -> drawLightCone(canvas, bounds, ctx, effectiveAlpha)
            "god_rays" -> drawGodRays(canvas, bounds, ctx, effectiveAlpha)
            "aurora" -> drawAurora(canvas, bounds, ctx, effectiveAlpha)
            "clouds", "fog" -> drawClouds(canvas, bounds, ctx, effectiveAlpha)
            "lightning" -> drawLightning(canvas, bounds, ctx, density, effectiveAlpha)
            "ripples" -> drawRipples(canvas, bounds, ctx, density, effectiveAlpha)
            "waves" -> drawWaves(canvas, bounds, ctx, effectiveAlpha)
            "lens_flare" -> drawLensFlare(canvas, bounds, ctx, effectiveAlpha)
            "vignette" -> drawVignette(canvas, bounds, effectiveAlpha)
            "film_grain" -> drawFilmGrain(canvas, bounds, ctx, effectiveAlpha)
            "scanlines" -> drawScanlines(canvas, bounds, ctx, density, effectiveAlpha)
            "wipeable_fog" -> drawWipeableFog(canvas, bounds, ctx, effectiveAlpha)
            "color_wash" -> {
                paint.shader = null
                paint.color = IwallEasing.applyAlpha(colorsInt.first(), effectiveAlpha.coerceIn(0f, 1f))
                canvas.drawRect(bounds, paint)
            }
            "starfield" -> drawStarfield(canvas, bounds, ctx, density, effectiveAlpha)
            "fire", "candle" -> drawFire(canvas, bounds, ctx, effectiveAlpha)
            "matrix" -> drawMatrixRain(canvas, bounds, ctx, density, effectiveAlpha)
            else -> drawRadialGlow(canvas, bounds, ctx, effectiveAlpha)
        }

        paint.shader = null
        strokePaint.shader = null
        if (useBlend) {
            clearIwallBlendMode(paint)
            clearIwallBlendMode(strokePaint)
        }
    }

    private fun drawRadialGlow(canvas: Canvas, bounds: RectF, ctx: IwallRuntimeContext, alpha: Float) {
        val pulse = 1f + sin(ctx.timeSeconds * spec.speed * 1.4f + spec.seed) * 0.08f
        val cx = bounds.centerX()
        val cy = bounds.centerY()
        val r = max(bounds.width(), bounds.height()) * spec.radius * pulse
        val c0 = colorsInt[0]
        val c1 = colorsInt.getOrElse(1) { c0 }
        paint.shader = RadialGradient(
            cx, cy, r.coerceAtLeast(4f),
            intArrayOf(
                IwallEasing.applyAlpha(c0, (alpha * 0.72f).coerceIn(0f, 1f)),
                IwallEasing.applyAlpha(c1, (alpha * 0.28f).coerceIn(0f, 1f)),
                Color.TRANSPARENT,
            ),
            floatArrayOf(0f, 0.45f, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawCircle(cx, cy, r, paint)
    }

    private fun drawLightCone(canvas: Canvas, bounds: RectF, ctx: IwallRuntimeContext, alpha: Float) {
        val w = bounds.width()
        val h = bounds.height()
        val topX = bounds.centerX()
        val topY = bounds.top
        val flicker = 0.92f + 0.08f * sin(ctx.timeSeconds * 7.3f) * sin(ctx.timeSeconds * 2.1f)
        val a = (alpha * flicker * 0.34f).coerceIn(0f, 0.85f)
        path.reset()
        path.moveTo(topX - w * 0.08f, topY)
        path.lineTo(topX + w * 0.08f, topY)
        path.lineTo(bounds.left + w * spec.spreadRight, bounds.top + h * spec.bottomY)
        path.lineTo(bounds.left + w * spec.spreadLeft, bounds.top + h * spec.bottomY)
        path.close()
        val c0 = colorsInt[0]
        val c1 = colorsInt.getOrElse(1) { c0 }
        paint.shader = LinearGradient(
            topX, topY, topX, bounds.top + h * spec.bottomY,
            intArrayOf(
                IwallEasing.applyAlpha(c0, a),
                IwallEasing.applyAlpha(c1, a * 0.38f),
                Color.TRANSPARENT,
            ),
            floatArrayOf(0f, 0.5f, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawPath(path, paint)
    }

    private fun drawGodRays(canvas: Canvas, bounds: RectF, ctx: IwallRuntimeContext, alpha: Float) {
        val rayCount = spec.count.coerceIn(3, 16)
        val originX = bounds.left + bounds.width() * 0.5f + ctx.parallaxX * bounds.width() * 0.05f
        val originY = bounds.top - bounds.height() * 0.08f
        val len = max(bounds.width(), bounds.height()) * 1.45f
        val c0 = colorsInt[0]
        for (i in 0 until rayCount) {
            val baseAngle = (i.toFloat() / rayCount) * 110f - 55f + spec.angle
            val sway = sin(ctx.timeSeconds * spec.speed * 0.35f + i * 1.7f) * 8f
            val deg = baseAngle + sway
            val halfW = 5f + (i % 3) * 3.5f
            val a1 = ((deg - halfW) + 90f) * (PI.toFloat() / 180f)
            val a2 = ((deg + halfW) + 90f) * (PI.toFloat() / 180f)
            path.reset()
            path.moveTo(originX, originY)
            path.lineTo(originX + cos(a1) * len, originY + sin(a1) * len)
            path.lineTo(originX + cos(a2) * len, originY + sin(a2) * len)
            path.close()
            val rayAlpha = (alpha * (0.06f + 0.08f * abs(sin(ctx.timeSeconds * 0.5f + i * 1.3f)))).coerceIn(0f, 0.45f)
            paint.shader = LinearGradient(
                originX, originY,
                originX + cos((a1 + a2) * 0.5f) * len * 0.85f,
                originY + sin((a1 + a2) * 0.5f) * len * 0.85f,
                intArrayOf(IwallEasing.applyAlpha(c0, rayAlpha), Color.TRANSPARENT),
                null,
                Shader.TileMode.CLAMP,
            )
            canvas.drawPath(path, paint)
        }
    }

    private fun drawAurora(canvas: Canvas, bounds: RectF, ctx: IwallRuntimeContext, alpha: Float) {
        val bands = spec.count.coerceIn(2, 6)
        val w = bounds.width()
        val h = bounds.height()
        val steps = 26
        val t = ctx.timeSeconds * spec.speed * 0.55f
        for (b in 0 until bands) {
            val baseY = bounds.top + h * (0.16f + b * 0.09f)
            val bandH = h * (0.18f + (b % 2) * 0.06f)
            val c = colorsInt[b % colorsInt.size]
            path.reset()
            for (s in 0..steps) {
                val frac = s.toFloat() / steps
                val px = bounds.left + frac * w
                val wave = sin(frac * PI.toFloat() * (2.2f + b * 0.4f) + t + b * 1.3f) * h * spec.amplitude +
                    sin(frac * PI.toFloat() * 4.5f - t * 0.7f + b) * h * spec.amplitude * 0.42f
                val py = baseY + wave
                if (s == 0) path.moveTo(px, py) else path.lineTo(px, py)
            }
            for (s in steps downTo 0) {
                val frac = s.toFloat() / steps
                val px = bounds.left + frac * w
                val wave = sin(frac * PI.toFloat() * (2.2f + b * 0.4f) + t + b * 1.3f) * h * spec.amplitude +
                    sin(frac * PI.toFloat() * 4.5f - t * 0.7f + b) * h * spec.amplitude * 0.42f
                val env = sin(frac * PI.toFloat()).pow(0.8f)
                path.lineTo(px, baseY + wave + bandH * (0.55f + 0.45f * env))
            }
            path.close()
            val bandAlpha = (alpha * (0.20f + 0.12f * sin(t * 0.9f + b))).coerceIn(0f, 0.55f)
            paint.shader = LinearGradient(
                0f, baseY - h * 0.08f, 0f, baseY + bandH,
                intArrayOf(
                    Color.TRANSPARENT,
                    IwallEasing.applyAlpha(c, bandAlpha),
                    IwallEasing.applyAlpha(c, bandAlpha * 0.45f),
                    Color.TRANSPARENT,
                ),
                floatArrayOf(0f, 0.35f, 0.72f, 1f),
                Shader.TileMode.CLAMP,
            )
            canvas.drawPath(path, paint)
        }
    }

    private fun drawClouds(canvas: Canvas, bounds: RectF, ctx: IwallRuntimeContext, alpha: Float) {
        val count = spec.count.coerceIn(3, 14)
        val w = bounds.width()
        val h = bounds.height()
        val c = colorsInt[0]
        for (i in 0 until count) {
            val cr = Random(spec.seed * 313 + i * 71)
            val baseX = cr.nextFloat()
            val yFrac = cr.nextFloat()
            val spd = (0.012f + cr.nextFloat() * 0.024f) * spec.speed
            val cx = bounds.left + (((baseX + ctx.timeSeconds * spd) % 1.4f) - 0.2f) * w +
                ctx.parallaxX * 18f * (0.4f + (i % 3) * 0.3f)
            val cy = bounds.top + yFrac * h
            val rx = w * (0.28f + cr.nextFloat() * 0.32f) * spec.radius.coerceIn(0.4f, 1.5f)
            val puffAlpha = (alpha * (0.09f + cr.nextFloat() * 0.12f)).coerceIn(0f, 0.42f)
            paint.shader = RadialGradient(
                cx, cy, rx,
                intArrayOf(IwallEasing.applyAlpha(c, puffAlpha), Color.TRANSPARENT),
                floatArrayOf(0.15f, 1f),
                Shader.TileMode.CLAMP,
            )
            canvas.drawCircle(cx, cy, rx, paint)
        }
    }

    private fun drawLightning(canvas: Canvas, bounds: RectF, ctx: IwallRuntimeContext, density: Float, alpha: Float) {
        val t = ctx.timeSeconds
        if (t >= nextLightningAt) {
            lightningAlpha = 1f
            nextLightningAt = t + (3.2f + rng.nextFloat() * 6.5f) / spec.speed.coerceAtLeast(0.25f)
            lightningPts.clear()
            var x = 0.2f + rng.nextFloat() * 0.6f
            var y = 0f
            lightningPts.add(x to y)
            val segs = 9
            for (s in 1..segs) {
                x += (rng.nextFloat() - 0.5f) * 0.12f
                y = s.toFloat() / segs * 0.68f
                lightningPts.add(x.coerceIn(0.05f, 0.95f) to y)
            }
        }
        if (lightningAlpha <= 0.01f) return
        lightningAlpha = max(0f, lightningAlpha - ctx.dtSeconds * 3.2f)
        val c = colorsInt[0]
        // Sky flash
        paint.shader = null
        paint.color = IwallEasing.applyAlpha(c, lightningAlpha * 0.24f * alpha)
        canvas.drawRect(bounds, paint)
        // Bolt path
        if (lightningPts.size >= 2) {
            path.reset()
            path.moveTo(bounds.left + lightningPts[0].first * bounds.width(), bounds.top + lightningPts[0].second * bounds.height())
            for (i in 1 until lightningPts.size) {
                path.lineTo(bounds.left + lightningPts[i].first * bounds.width(), bounds.top + lightningPts[i].second * bounds.height())
            }
            strokePaint.color = IwallEasing.applyAlpha(c, lightningAlpha * 0.5f * alpha)
            strokePaint.strokeWidth = 7f * density
            canvas.drawPath(path, strokePaint)
            strokePaint.color = IwallEasing.applyAlpha(Color.WHITE, lightningAlpha * alpha)
            strokePaint.strokeWidth = 2.4f * density
            canvas.drawPath(path, strokePaint)
        }
    }

    private fun drawRipples(canvas: Canvas, bounds: RectF, ctx: IwallRuntimeContext, density: Float, alpha: Float) {
        val dt = ctx.dtSeconds.coerceIn(0.001f, 0.05f)
        // Ambient occasional ripple
        if (ripples.size < 2 && rng.nextFloat() < dt * 0.7f * spec.speed) {
            triggerRipple(rng.nextFloat(), rng.nextFloat(), colorsInt[rng.nextInt(colorsInt.size)])
        }
        val it = ripples.iterator()
        while (it.hasNext()) {
            val rp = it.next()
            rp.progress += dt * 0.85f * spec.speed
            if (rp.progress >= 1f) {
                it.remove()
                continue
            }
            val eased = 1f - (1f - rp.progress).pow(3)
            val rad = min(bounds.width(), bounds.height()) * spec.radius * 0.45f * eased
            val a = (1f - rp.progress).pow(1.4f) * alpha * 0.72f
            strokePaint.color = IwallEasing.applyAlpha(rp.color, a)
            strokePaint.strokeWidth = (2.8f * (1f - rp.progress * 0.6f)) * density
            canvas.drawCircle(
                bounds.left + rp.x * bounds.width(),
                bounds.top + rp.y * bounds.height(),
                rad,
                strokePaint,
            )
        }
    }

    private fun drawWaves(canvas: Canvas, bounds: RectF, ctx: IwallRuntimeContext, alpha: Float) {
        val layers = spec.count.coerceIn(1, 6)
        val w = bounds.width()
        val h = bounds.height()
        val steps = 36
        for (l in 0 until layers) {
            val baseY = bounds.top + h * (0.62f + l * 0.075f)
            val c = colorsInt[l % colorsInt.size]
            val spd = spec.speed * (0.9f + l * 0.35f) * (if (l % 2 == 0) 1f else -1f)
            path.reset()
            path.moveTo(bounds.left, bounds.bottom)
            for (s in 0..steps) {
                val frac = s.toFloat() / steps
                val px = bounds.left + frac * w
                val wy = sin(frac * PI.toFloat() * 2f * spec.frequency + ctx.timeSeconds * spd + l * 1.4f) *
                    h * spec.amplitude
                path.lineTo(px, baseY + wy)
            }
            path.lineTo(bounds.right, bounds.bottom)
            path.close()
            paint.shader = LinearGradient(
                0f, baseY - h * spec.amplitude, 0f, bounds.bottom,
                intArrayOf(
                    IwallEasing.applyAlpha(c, (alpha * (0.42f + l * 0.10f)).coerceIn(0f, 0.92f)),
                    IwallEasing.applyAlpha(c, (alpha * 0.85f).coerceIn(0f, 0.98f)),
                ),
                null,
                Shader.TileMode.CLAMP,
            )
            canvas.drawPath(path, paint)
        }
    }

    private fun drawLensFlare(canvas: Canvas, bounds: RectF, ctx: IwallRuntimeContext, alpha: Float) {
        val sunX = bounds.left + bounds.width() * (0.28f + ctx.parallaxX * 0.18f)
        val sunY = bounds.top + bounds.height() * (0.22f + ctx.parallaxY * 0.14f)
        val cx = bounds.centerX()
        val cy = bounds.centerY()
        val vx = cx - sunX
        val vy = cy - sunY
        val orbs = spec.count.coerceIn(3, 8)
        for (i in 1..orbs) {
            val k = -0.3f + i * 0.42f
            val ox = cx + vx * k
            val oy = cy + vy * k
            val r = min(bounds.width(), bounds.height()) * (0.03f + (i % 3) * 0.035f)
            val c = colorsInt[i % colorsInt.size]
            paint.shader = RadialGradient(
                ox, oy, r,
                intArrayOf(IwallEasing.applyAlpha(c, alpha * 0.16f), Color.TRANSPARENT),
                null,
                Shader.TileMode.CLAMP,
            )
            canvas.drawCircle(ox, oy, r, paint)
        }
    }

    private fun drawVignette(canvas: Canvas, bounds: RectF, alpha: Float) {
        val c = colorsInt.firstOrNull() ?: Color.BLACK
        val r = max(bounds.width(), bounds.height()) * 0.78f
        paint.shader = RadialGradient(
            bounds.centerX(), bounds.centerY(), r,
            intArrayOf(Color.TRANSPARENT, IwallEasing.applyAlpha(c, (alpha * 0.78f).coerceIn(0f, 0.95f))),
            floatArrayOf(0.45f, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawRect(bounds, paint)
    }

    private fun drawFilmGrain(canvas: Canvas, bounds: RectF, ctx: IwallRuntimeContext, alpha: Float) {
        val dotCount = spec.count.coerceIn(20, 140)
        val frameSeed = (ctx.timeSeconds * 18f).toInt()
        val gr = Random(spec.seed + frameSeed * 31)
        paint.shader = null
        val a = (alpha * 0.09f).coerceIn(0f, 0.25f)
        for (i in 0 until dotCount) {
            val px = bounds.left + gr.nextFloat() * bounds.width()
            val py = bounds.top + gr.nextFloat() * bounds.height()
            paint.color = IwallEasing.applyAlpha(if (gr.nextBoolean()) Color.WHITE else Color.BLACK, a)
            canvas.drawRect(px, py, px + 2.5f, py + 2.5f, paint)
        }
    }

    private fun drawScanlines(canvas: Canvas, bounds: RectF, ctx: IwallRuntimeContext, density: Float, alpha: Float) {
        val step = max(4f, 4f * density)
        paint.shader = null
        paint.color = IwallEasing.applyAlpha(colorsInt.first(), (alpha * 0.14f).coerceIn(0f, 0.45f))
        var y = bounds.top
        while (y < bounds.bottom) {
            canvas.drawRect(bounds.left, y, bounds.right, y + max(1f, density), paint)
            y += step
        }
        // Moving CRT refresh bar
        val barY = bounds.top + ((ctx.timeSeconds * 0.18f * spec.speed) % 1f) * bounds.height()
        val barH = bounds.height() * 0.08f
        paint.shader = LinearGradient(
            0f, barY, 0f, barY + barH,
            intArrayOf(Color.TRANSPARENT, IwallEasing.applyAlpha(colorsInt.first(), alpha * 0.10f), Color.TRANSPARENT),
            null, Shader.TileMode.CLAMP,
        )
        canvas.drawRect(bounds.left, barY, bounds.right, barY + barH, paint)
    }

    private fun drawWipeableFog(canvas: Canvas, bounds: RectF, ctx: IwallRuntimeContext, alpha: Float) {
        val bw = 180
        val bh = 360
        if (fogBitmap == null) {
            val bmp = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
            val c = Canvas(bmp)
            c.drawColor(IwallEasing.applyAlpha(colorsInt.first(), 165f / 255f))
            fogBitmap = bmp
            fogCanvas = c
            lastRefogTime = ctx.timeSeconds
        }
        // Gently refog over time
        if (ctx.timeSeconds - lastRefogTime > 0.25f) {
            val dt = (ctx.timeSeconds - lastRefogTime).coerceAtMost(1f)
            lastRefogTime = ctx.timeSeconds
            val addAlpha = ((dt / spec.refogSeconds) * 180f).toInt().coerceIn(0, 6)
            if (addAlpha > 0) {
                val base = colorsInt.first()
                fogCanvas?.drawColor(Color.argb(addAlpha, Color.red(base), Color.green(base), Color.blue(base)))
            }
        }
        if (spec.reactToTouch && ctx.touchDown > 0.5f) {
            wipeAt(ctx.touchX, ctx.touchY, 0.095f)
        }
        val bmp = fogBitmap ?: return
        paint.shader = null
        paint.alpha = (alpha.coerceIn(0f, 1f) * 255f).toInt()
        canvas.drawBitmap(bmp, null, bounds, paint)
        paint.alpha = 255
    }

    private fun drawStarfield(canvas: Canvas, bounds: RectF, ctx: IwallRuntimeContext, density: Float, alpha: Float) {
        val w = bounds.width()
        val h = bounds.height()
        paint.shader = null
        for (s in stars) {
            val twinkle = 0.38f + 0.62f * sin(ctx.timeSeconds * s.speed * spec.speed + s.phase)
            val px = bounds.left + s.x * w + ctx.parallaxX * 16f * density * s.depth
            val py = bounds.top + s.y * h + ctx.parallaxY * 12f * density * s.depth
            val r = s.sizeDp * density
            paint.color = IwallEasing.applyAlpha(s.color, (alpha * twinkle).coerceIn(0f, 1f))
            canvas.drawCircle(px, py, r, paint)
        }
        // Occasional shooting star
        val dt = ctx.dtSeconds.coerceIn(0.001f, 0.05f)
        if (!meteorActive) {
            meteorTimer -= dt * spec.speed
            if (meteorTimer <= 0f) {
                meteorActive = true
                meteorProgress = 0f
                meteorStartX = 0.08f + rng.nextFloat() * 0.65f
                meteorStartY = 0.06f + rng.nextFloat() * 0.32f
            }
        } else {
            meteorProgress += dt * 1.45f * spec.speed
            if (meteorProgress >= 1f) {
                meteorActive = false
                meteorTimer = 3.5f + rng.nextFloat() * 6f
            } else {
                val headX = bounds.left + (meteorStartX + meteorProgress * 0.38f) * w
                val headY = bounds.top + (meteorStartY + meteorProgress * 0.19f) * h
                val tailX = headX - w * 0.14f
                val tailY = headY - h * 0.07f
                val a = sin(meteorProgress * PI.toFloat()) * alpha
                strokePaint.strokeWidth = 2.2f * density
                strokePaint.shader = LinearGradient(
                    headX, headY, tailX, tailY,
                    intArrayOf(IwallEasing.applyAlpha(Color.WHITE, a), Color.TRANSPARENT),
                    null, Shader.TileMode.CLAMP,
                )
                canvas.drawLine(headX, headY, tailX, tailY, strokePaint)
            }
        }
    }

    private fun drawFire(canvas: Canvas, bounds: RectF, ctx: IwallRuntimeContext, alpha: Float) {
        val cx = bounds.centerX()
        val bottomY = bounds.bottom
        val w = bounds.width() * 0.55f
        val h = bounds.height()
        val t = ctx.timeSeconds * spec.speed * 4.5f
        val sway = sin(t) * w * 0.12f + sin(t * 2.3f) * w * 0.06f
        val flick = 0.90f + 0.10f * sin(t * 3.1f)
        for (i in 0 until 3) {
            val scale = 1f - i * 0.25f
            val col = colorsInt[i % colorsInt.size]
            path.reset()
            path.moveTo(cx, bottomY - h * scale * flick)
            path.cubicTo(
                cx + w * scale + sway, bottomY - h * 0.52f * scale,
                cx + w * 0.85f * scale, bottomY,
                cx, bottomY,
            )
            path.cubicTo(
                cx - w * 0.85f * scale, bottomY,
                cx - w * scale + sway, bottomY - h * 0.52f * scale,
                cx, bottomY - h * scale * flick,
            )
            path.close()
            paint.shader = null
            paint.color = IwallEasing.applyAlpha(col, (alpha * (0.45f + i * 0.22f)).coerceIn(0f, 1f))
            canvas.drawPath(path, paint)
        }
    }

    private fun drawMatrixRain(canvas: Canvas, bounds: RectF, ctx: IwallRuntimeContext, density: Float, alpha: Float) {
        val charH = max(14f, 13f * density)
        textPaint.textSize = charH * 0.88f
        textPaint.textAlign = Paint.Align.CENTER
        val charset = spec.charset
        val cBase = colorsInt.first()
        for (col in matrixCols) {
            val headY = (col.yFrac + ctx.timeSeconds * col.speed * spec.speed) % 1.35f - 0.15f
            val px = bounds.left + col.xFrac * bounds.width()
            for (k in 0 until col.length) {
                val py = bounds.top + headY * bounds.height() - k * charH
                if (py < bounds.top - charH || py > bounds.bottom + charH) continue
                val fade = (1f - k.toFloat() / col.length).pow(1.4f)
                val chIdx = abs(col.seed + k * 7 + (ctx.timeSeconds * 8f).toInt()) % charset.length
                textPaint.color = if (k == 0) {
                    IwallEasing.applyAlpha(Color.WHITE, alpha)
                } else {
                    IwallEasing.applyAlpha(cBase, fade * alpha * 0.85f)
                }
                canvas.drawText(charset[chIdx].toString(), px, py, textPaint)
            }
        }
    }

    fun release() {
        fogBitmap?.recycle()
        fogBitmap = null
        fogCanvas = null
    }

    private data class StarPoint(
        val x: Float, val y: Float, val sizeDp: Float,
        val phase: Float, val speed: Float, val depth: Float, val color: Int,
    )

    private data class MatrixCol(
        val xFrac: Float, val yFrac: Float, val speed: Float, val length: Int, val seed: Int,
    )

    private class ActiveRipple(var x: Float, var y: Float, var progress: Float, val color: Int)
}

/**
 * Hardware GPU AGSL Fragment Shader host (Android 13+ / API 33+) with graceful gradient fallback
 * on older devices or if a creator's shader fails to compile.
 */
class IwallAgslShaderState(
    val spec: IwallShaderSpec,
    sourceText: String?,
) {
    private val fallback1 = parseHexColorSafe(spec.fallbackColor, Color.rgb(11, 22, 56))
    private val fallback2 = parseHexColorSafe(spec.fallbackColor2, Color.rgb(42, 31, 92))
    private val colorsInt = spec.colors.map { parseHexColorSafe(it, Color.WHITE) }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var runtimeShader: Any? = null
    var compileError: String? = null
        private set

    init {
        if (!sourceText.isNullOrBlank() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            try {
                runtimeShader = RuntimeShader(sourceText)
            } catch (t: Throwable) {
                compileError = t.message ?: "AGSL compile error"
                runtimeShader = null
            }
        }
    }

    fun draw(canvas: Canvas, bounds: RectF, ctx: IwallRuntimeContext, alpha: Float, blendMode: String) {
        if (alpha <= 0.005f) return
        val useBlend = blendMode != "normal"
        if (useBlend) applyIwallBlendMode(paint, blendMode)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && runtimeShader is RuntimeShader) {
            val sh = runtimeShader as RuntimeShader
            try { sh.setFloatUniform("iResolution", bounds.width().coerceAtLeast(1f), bounds.height().coerceAtLeast(1f)) } catch (_: Throwable) {}
            try { sh.setFloatUniform("iTime", ctx.timeSeconds) } catch (_: Throwable) {}
            try { sh.setFloatUniform("iParallax", ctx.parallaxX, ctx.parallaxY) } catch (_: Throwable) {}
            try { sh.setFloatUniform("iTouch", ctx.touchX, ctx.touchY) } catch (_: Throwable) {}
            try { sh.setFloatUniform("iTouchActive", ctx.touchDown) } catch (_: Throwable) {}
            try { sh.setFloatUniform("iShake", ctx.shakeEnergy) } catch (_: Throwable) {}
            try { sh.setFloatUniform("iBattery", ctx.battery / 100f) } catch (_: Throwable) {}
            try { sh.setFloatUniform("iCharging", if (ctx.isCharging) 1f else 0f) } catch (_: Throwable) {}
            try { sh.setFloatUniform("iHour", ctx.hour / 24f) } catch (_: Throwable) {}
            try { sh.setFloatUniform("iRain", if (ctx.isRaining) 1f else 0f) } catch (_: Throwable) {}
            try { sh.setFloatUniform("iLamp", ctx.lampIntensity) } catch (_: Throwable) {}
            try { sh.setFloatUniform("iScroll", ctx.scrollPage) } catch (_: Throwable) {}
            colorsInt.take(4).forEachIndexed { idx, col ->
                try {
                    sh.setColorUniform("iColor$idx", col)
                } catch (_: Throwable) {}
            }
            spec.uniforms.forEach { (k, v) ->
                try { sh.setFloatUniform(k, v) } catch (_: Throwable) {}
            }
            paint.shader = sh
            paint.alpha = (alpha.coerceIn(0f, 1f) * 255f).toInt()
            canvas.drawRect(bounds, paint)
            paint.shader = null
            paint.alpha = 255
        } else {
            // Smooth animated gradient fallback for API < 33 or compile error
            val drift = sin(ctx.timeSeconds * 0.45f) * bounds.height() * 0.14f
            paint.shader = LinearGradient(
                bounds.left, bounds.top + drift,
                bounds.right, bounds.bottom - drift,
                intArrayOf(
                    IwallEasing.applyAlpha(fallback1, alpha),
                    IwallEasing.applyAlpha(fallback2, alpha),
                ),
                null,
                Shader.TileMode.CLAMP,
            )
            canvas.drawRect(bounds, paint)
            paint.shader = null
        }

        if (useBlend) clearIwallBlendMode(paint)
    }
}

fun buildIwallGradientShader(
    spec: IwallGradientSpec,
    bounds: RectF,
    angleOffset: Float = 0f,
    alphaScale: Float = 1f,
): Shader {
    val stops = spec.stops.sortedBy { it.pos }
    val cols = stops.map { IwallEasing.applyAlpha(parseHexColorSafe(it.color), alphaScale) }.toIntArray()
    val pos = stops.map { it.pos }.toFloatArray()
    return when (spec.type) {
        "radial" -> RadialGradient(
            bounds.left + bounds.width() * spec.cx,
            bounds.top + bounds.height() * spec.cy,
            (max(bounds.width(), bounds.height()) * spec.radius).coerceAtLeast(4f),
            cols, pos, Shader.TileMode.CLAMP,
        )
        "sweep" -> SweepGradient(
            bounds.left + bounds.width() * spec.cx,
            bounds.top + bounds.height() * spec.cy,
            cols, pos,
        )
        else -> {
            val rad = (spec.angle + angleOffset) * (PI.toFloat() / 180f)
            val cx = bounds.centerX()
            val cy = bounds.centerY()
            val half = max(bounds.width(), bounds.height()) * 0.55f
            val dx = cos(rad) * half
            val dy = sin(rad) * half
            LinearGradient(cx - dx, cy - dy, cx + dx, cy + dy, cols, pos, Shader.TileMode.CLAMP)
        }
    }
}
