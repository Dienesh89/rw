package com.example.wallpaper

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Multi-preset, physics-driven particle emitter for `.iwall` v2 wallpapers.
 * Supports: rain, snow, dust, fireflies, sparkles, stars, embers, smoke, steam,
 * bubbles, petals, leaves, confetti, bokeh, ash, custom sprites, gyro gravity tilt,
 * touch repel/attract, and shake bursts!
 */
class IwallParticleEmitter(
    val spec: IwallParticleSpec,
    private val spriteBitmap: Bitmap? = null,
) {
    private val rng = Random(spec.seed)
    private val colorsInt = spec.colors.map { parseHexColorSafe(it, Color.WHITE) }.ifEmpty { listOf(Color.WHITE) }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val path = Path()
    private val spriteSrc = spriteBitmap?.let { Rect(0, 0, it.width, it.height) }
    private val spriteDst = RectF()
    private val particles: Array<Particle>

    private val resolvedShape: String = when {
        spriteBitmap != null -> "image"
        spec.shape != "auto" -> spec.shape
        spec.preset == "rain" -> "streak"
        spec.preset == "snow" -> "snowflake"
        spec.preset == "petals" || spec.preset == "leaves" -> "petal"
        spec.preset == "bubbles" -> "ring"
        spec.preset == "sparkles" || spec.preset == "stars" -> "star"
        spec.preset == "confetti" -> "ellipse"
        else -> "circle"
    }

    init {
        val reg = spec.region
        particles = Array(spec.count) { i ->
            val pRng = Random(spec.seed * 733 + i * 197 + 7)
            Particle(
                x = reg.x + pRng.nextFloat() * reg.w,
                y = reg.y + pRng.nextFloat() * reg.h,
                vx = spec.speedX + (pRng.nextFloat() * 2f - 1f) * spec.spreadX,
                vy = spec.speedY + (pRng.nextFloat() * 2f - 1f) * spec.spreadY,
                sizeDp = lerp(spec.sizeMin, spec.sizeMax, pRng.nextFloat()),
                phase = pRng.nextFloat() * 2f * PI.toFloat(),
                angle = pRng.nextFloat() * 360f,
                spin = spec.spinSpeed * (if (pRng.nextBoolean()) 1f else -1f) * (0.5f + pRng.nextFloat() * 0.9f),
                alpha = lerp(spec.alphaMin, spec.alphaMax, pRng.nextFloat()),
                color = colorsInt[i % colorsInt.size],
                depth = 0.45f + pRng.nextFloat() * 0.85f,
            )
        }
    }

    fun injectBurst(normX: Float, normY: Float, strength: Float = 0.35f) {
        val maxR = max(0.18f, spec.touchRadius * 1.4f)
        for (p in particles) {
            val dx = p.x - normX
            val dy = p.y - normY
            val dist = sqrt(dx * dx + dy * dy).coerceAtLeast(0.015f)
            if (dist < maxR) {
                val force = (1f - dist / maxR) * strength
                p.impulseX += (dx / dist) * force
                p.impulseY += (dy / dist) * force
            }
        }
    }

    fun stepAndDraw(
        canvas: Canvas,
        bounds: RectF,
        ctx: IwallRuntimeContext,
        density: Float,
        alphaScale: Float,
        blendMode: String,
    ) {
        if (alphaScale <= 0.005f || bounds.width() <= 1f || bounds.height() <= 1f) return
        val dt = ctx.dtSeconds.coerceIn(0.001f, 0.05f)
        val reg = spec.region
        val left = reg.x
        val right = reg.x + reg.w
        val top = reg.y
        val bottom = reg.y + reg.h
        val pad = 0.06f

        val gyroX = if (spec.reactToGyro) ctx.parallaxX * 0.08f else 0f
        val gyroY = if (spec.reactToGyro) ctx.parallaxY * 0.03f else 0f
        val windX = spec.wind + gyroX
        val touchActive = ctx.touchDown > 0.5f && spec.touchMode != "none"

        val drawPaint = if (resolvedShape == "streak" || resolvedShape == "ring") strokePaint else paint
        if (blendMode != "normal") {
            applyIwallBlendMode(drawPaint, blendMode)
        }

        val w = bounds.width()
        val h = bounds.height()
        val isStaticStars = (spec.preset == "stars" || spec.preset == "sparkles") &&
            spec.speedX == 0f && spec.speedY == 0f && spec.spreadX <= 0.005f && spec.spreadY <= 0.005f

        for (p in particles) {
            // Update physics
            if (!isStaticStars) {
                val sway = if (spec.swayAmp > 0f) {
                    sin(ctx.timeSeconds * spec.swayFreq + p.phase) * spec.swayAmp
                } else 0f
                val dxMove = (p.vx + windX + spec.gravityX * dt + p.impulseX) * p.depth + sway * 0.35f
                val dyMove = (p.vy + gyroY + spec.gravityY * dt + p.impulseY) * p.depth

                p.x += dxMove * dt
                p.y += dyMove * dt

                // Damping of touch/shake impulses
                p.impulseX *= (1f - dt * 3.2f).coerceAtLeast(0f)
                p.impulseY *= (1f - dt * 3.2f).coerceAtLeast(0f)

                if (spec.shakeBurst && ctx.shakeEnergy > 0.25f) {
                    p.impulseX += (rng.nextFloat() * 2f - 1f) * ctx.shakeEnergy * 0.14f * dt
                    p.impulseY += (rng.nextFloat() * 2f - 1f) * ctx.shakeEnergy * 0.14f * dt
                }

                // Touch interaction
                if (touchActive) {
                    val tx = p.x - ctx.touchX
                    val ty = p.y - ctx.touchY
                    val d = sqrt(tx * tx + ty * ty).coerceAtLeast(0.01f)
                    if (d < spec.touchRadius) {
                        val f = (1f - d / spec.touchRadius) * 0.65f * dt
                        when (spec.touchMode) {
                            "repel" -> {
                                p.impulseX += (tx / d) * f
                                p.impulseY += (ty / d) * f
                            }
                            "attract" -> {
                                p.impulseX -= (tx / d) * f
                                p.impulseY -= (ty / d) * f
                            }
                        }
                    }
                }

                // Wrap smoothly inside spawn region
                if (p.y > bottom + pad) {
                    p.y = top - pad * 0.6f
                    p.x = left + rng.nextFloat() * reg.w
                } else if (p.y < top - pad) {
                    p.y = bottom + pad * 0.6f
                    p.x = left + rng.nextFloat() * reg.w
                }
                if (p.x > right + pad) {
                    p.x = left - pad * 0.5f
                } else if (p.x < left - pad) {
                    p.x = right + pad * 0.5f
                }
            }

            p.angle += p.spin * dt

            val twinkle = if (spec.twinkle) {
                0.55f + 0.45f * sin(ctx.timeSeconds * 2.4f + p.phase * 2.1f)
            } else 1f
            val finalAlpha = (p.alpha * twinkle * alphaScale).coerceIn(0f, 1f)
            if (finalAlpha < 0.015f) continue

            val px = bounds.left + p.x * w + ctx.parallaxX * 14f * density * spec.depthParallax * p.depth
            val py = bounds.top + p.y * h + ctx.parallaxY * 10f * density * spec.depthParallax * p.depth
            val radius = p.sizeDp * density * (0.72f + p.depth * 0.45f)
            val color = IwallEasing.applyAlpha(p.color, finalAlpha)

            when (resolvedShape) {
                "streak" -> {
                    strokePaint.color = color
                    strokePaint.strokeWidth = max(1f, radius * 0.72f)
                    strokePaint.strokeCap = Paint.Cap.ROUND
                    val len = radius * 11f
                    val dx = (p.vx + windX) * len * 0.38f
                    val dy = max(radius * 5f, p.vy * len * 0.38f)
                    canvas.drawLine(px, py, px + dx, py + dy, strokePaint)
                }
                "ring" -> {
                    strokePaint.color = color
                    strokePaint.strokeWidth = max(1.2f, radius * 0.14f)
                    canvas.drawCircle(px, py, radius, strokePaint)
                    // Specular highlight dot
                    paint.color = IwallEasing.applyAlpha(Color.WHITE, finalAlpha * 0.65f)
                    canvas.drawCircle(px - radius * 0.32f, py - radius * 0.32f, radius * 0.18f, paint)
                }
                "ellipse" -> {
                    paint.color = color
                    canvas.save()
                    canvas.translate(px, py)
                    canvas.rotate(p.angle)
                    spriteDst.set(-radius * 1.1f, -radius * 0.55f, radius * 1.1f, radius * 0.55f)
                    canvas.drawOval(spriteDst, paint)
                    canvas.restore()
                }
                "petal" -> {
                    paint.color = color
                    canvas.save()
                    canvas.translate(px, py)
                    canvas.rotate(p.angle)
                    path.reset()
                    path.moveTo(0f, -radius * 1.3f)
                    path.cubicTo(radius * 1.1f, -radius * 0.5f, radius * 0.9f, radius * 0.9f, 0f, radius * 1.2f)
                    path.cubicTo(-radius * 0.9f, radius * 0.9f, -radius * 1.1f, -radius * 0.5f, 0f, -radius * 1.3f)
                    path.close()
                    canvas.drawPath(path, paint)
                    canvas.restore()
                }
                "star" -> {
                    paint.color = color
                    drawFourPointStar(canvas, px, py, radius * 1.35f, p.angle, paint)
                }
                "snowflake" -> {
                    paint.color = color
                    canvas.drawCircle(px, py, radius * 0.68f, paint)
                    if (radius > 3.2f * density) {
                        strokePaint.color = IwallEasing.applyAlpha(p.color, finalAlpha * 0.72f)
                        strokePaint.strokeWidth = max(1f, radius * 0.18f)
                        canvas.save()
                        canvas.translate(px, py)
                        canvas.rotate(p.angle)
                        for (k in 0 until 3) {
                            val ang = k * (PI.toFloat() / 3f)
                            val cx = cos(ang) * radius * 1.2f
                            val cy = sin(ang) * radius * 1.2f
                            canvas.drawLine(-cx, -cy, cx, cy, strokePaint)
                        }
                        canvas.restore()
                    }
                }
                "image" -> {
                    val bmp = spriteBitmap ?: continue
                    val src = spriteSrc ?: continue
                    paint.color = Color.WHITE
                    paint.alpha = (finalAlpha * 255f).toInt().coerceIn(0, 255)
                    canvas.save()
                    canvas.translate(px, py)
                    canvas.rotate(p.angle)
                    spriteDst.set(-radius, -radius, radius, radius)
                    canvas.drawBitmap(bmp, src, spriteDst, paint)
                    canvas.restore()
                }
                else -> {
                    paint.color = color
                    if (spec.preset == "fireflies" || spec.preset == "embers") {
                        // Soft halo
                        paint.color = IwallEasing.applyAlpha(p.color, finalAlpha * 0.28f)
                        canvas.drawCircle(px, py, radius * 2.5f, paint)
                        paint.color = IwallEasing.applyAlpha(Color.WHITE, finalAlpha * 0.9f)
                        canvas.drawCircle(px, py, radius * 0.62f, paint)
                    } else {
                        canvas.drawCircle(px, py, radius, paint)
                    }
                }
            }
        }

        if (blendMode != "normal") {
            clearIwallBlendMode(drawPaint)
        }
    }

    private fun drawFourPointStar(canvas: Canvas, cx: Float, cy: Float, r: Float, angle: Float, p: Paint) {
        val inner = r * 0.28f
        canvas.save()
        canvas.translate(cx, cy)
        canvas.rotate(angle)
        path.reset()
        for (i in 0 until 8) {
            val rad = if (i % 2 == 0) r else inner
            val a = i * (PI.toFloat() / 4f)
            val x = cos(a) * rad
            val y = sin(a) * rad
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        canvas.drawPath(path, p)
        canvas.restore()
    }

    private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t

    private class Particle(
        var x: Float,
        var y: Float,
        val vx: Float,
        val vy: Float,
        val sizeDp: Float,
        val phase: Float,
        var angle: Float,
        val spin: Float,
        val alpha: Float,
        val color: Int,
        val depth: Float,
        var impulseX: Float = 0f,
        var impulseY: Float = 0f,
    )
}

/**
 * Transient interactive burst particles spawned on user taps/triggers anywhere in `.iwall` v2!
 */
class IwallBurstManager {
    private val bursts = ArrayList<BurstParticle>(96)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rng = Random(System.nanoTime())

    fun spawnBurst(normX: Float, normY: Float, colorInt: Int, count: Int = 18) {
        val clamped = count.coerceIn(4, 60)
        for (i in 0 until clamped) {
            if (bursts.size >= MAX_PARTICLES) bursts.removeAt(0)
            val angle = (i.toFloat() / clamped) * 2f * PI.toFloat() + (rng.nextFloat() - 0.5f) * 0.4f
            val speed = 0.09f + rng.nextFloat() * 0.24f
            bursts.add(
                BurstParticle(
                    x = normX,
                    y = normY,
                    vx = cos(angle) * speed,
                    vy = sin(angle) * speed * 0.85f - 0.05f,
                    life = 0f,
                    maxLife = 0.45f + rng.nextFloat() * 0.55f,
                    sizeDp = 2.0f + rng.nextFloat() * 3.8f,
                    color = colorInt,
                )
            )
        }
    }

    fun stepAndDraw(canvas: Canvas, width: Float, height: Float, dt: Float, density: Float) {
        if (bursts.isEmpty()) return
        val step = dt.coerceIn(0.001f, 0.05f)
        val it = bursts.iterator()
        while (it.hasNext()) {
            val b = it.next()
            b.life += step
            if (b.life >= b.maxLife) {
                it.remove()
                continue
            }
            b.x += b.vx * step
            b.y += b.vy * step
            b.vy += 0.28f * step
            val p = b.life / b.maxLife
            val alpha = (1f - p) * (1f - p)
            paint.color = IwallEasing.applyAlpha(b.color, alpha)
            canvas.drawCircle(b.x * width, b.y * height, b.sizeDp * density * (1f - p * 0.45f), paint)
        }
    }

    private class BurstParticle(
        var x: Float,
        var y: Float,
        var vx: Float,
        var vy: Float,
        var life: Float,
        val maxLife: Float,
        val sizeDp: Float,
        val color: Int,
    )

    companion object {
        private const val MAX_PARTICLES = 180
    }
}
