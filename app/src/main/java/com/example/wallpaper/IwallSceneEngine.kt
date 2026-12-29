package com.example.wallpaper

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.DashPathEffect
import android.graphics.ImageDecoder
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Animatable
import android.graphics.drawable.Drawable
import android.media.AudioAttributes
import android.media.SoundPool
import android.os.Build
import android.text.format.DateFormat
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.PathParser
import com.example.R
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Shared variable state store backed by SharedPreferences per `.iwall` pack ID so changes
 * made from the live wallpaper, preview touch, or Studio Sheet stay perfectly in sync!
 */
class IwallVariableStore(context: Context, private val manifest: IwallManifest) {
    private val prefs: SharedPreferences = context.applicationContext
        .getSharedPreferences("iwall_vars_${sanitizePackId(manifest.id)}", Context.MODE_PRIVATE)

    val specsById: Map<String, IwallVariableSpec> = manifest.variables.associateBy { it.id }

    fun registerListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        prefs.registerOnSharedPreferenceChangeListener(listener)
    }

    fun unregisterListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        prefs.unregisterOnSharedPreferenceChangeListener(listener)
    }

    fun getBool(id: String): Boolean {
        val spec = specsById[id] ?: return prefs.getBoolean(id, false)
        return prefs.getBoolean(id, spec.defaultBool)
    }

    fun setBool(id: String, value: Boolean) {
        prefs.edit().putBoolean(id, value).apply()
    }

    fun getNumber(id: String): Float {
        val spec = specsById[id] ?: return prefs.getFloat(id, 0f)
        return prefs.getFloat(id, spec.defaultNumber)
    }

    fun setNumber(id: String, value: Float) {
        val spec = specsById[id]
        val clamped = if (spec != null) value.coerceIn(spec.min, spec.max) else value
        prefs.edit().putFloat(id, clamped).apply()
    }

    fun getString(id: String): String {
        val spec = specsById[id] ?: return prefs.getString(id, "") ?: ""
        return prefs.getString(id, spec.defaultString) ?: spec.defaultString
    }

    fun setString(id: String, value: String) {
        prefs.edit().putString(id, value).apply()
    }

    fun resetAll() {
        prefs.edit().clear().apply()
    }

    fun syncIntoContext(ctx: IwallRuntimeContext) {
        for (spec in manifest.variables) {
            when (spec.type) {
                IwallVarType.BOOL -> {
                    val b = getBool(spec.id)
                    ctx.numberVars[spec.id] = if (b) 1f else 0f
                    ctx.stringVars.remove(spec.id)
                }
                IwallVarType.NUMBER -> {
                    ctx.numberVars[spec.id] = getNumber(spec.id)
                    ctx.stringVars.remove(spec.id)
                }
                IwallVarType.STRING, IwallVarType.COLOR -> {
                    val s = getString(spec.id)
                    ctx.stringVars[spec.id] = s
                    val idx = spec.options.indexOf(s)
                    ctx.numberVars[spec.id] = if (idx >= 0) idx.toFloat() else (s.toFloatOrNull() ?: 0f)
                }
            }
        }
    }
}

/**
 * Full open-freedom `.iwall` v2 scene graph runtime engine.
 * Renders arbitrary animated layers, custom fonts, spritesheets, GIF/WebP animations,
 * frame sequences, SVG vector paths, particles, procedural effects, GPU AGSL shaders,
 * live widgets, analog/digital clocks, spring physics, expressions, and multi-trigger interactions.
 */
class IwallSceneEngine(
    context: Context,
    val pack: InstalledIwallPack,
) {
    private val appContext = context.applicationContext
    private val manifest = pack.manifest
    private val varStore = IwallVariableStore(appContext, manifest)
    private val runtimeCtx = IwallRuntimeContext()
    private val burstManager = IwallBurstManager()

    private val defaultTitleFont: Typeface = ResourcesCompat.getFont(appContext, R.font.outfit) ?: Typeface.DEFAULT_BOLD
    private val defaultBodyFont: Typeface = ResourcesCompat.getFont(appContext, R.font.plus_jakarta_sans) ?: Typeface.DEFAULT

    private val bitmapCache = HashMap<String, Bitmap>()
    private val animatedDrawableCache = HashMap<String, Drawable>()
    private val fontCache = HashMap<String, Typeface>()
    private val pathCache = HashMap<String, Path>()
    private val effectStates = HashMap<String, IwallEffectsState>()
    private val particleEmitters = HashMap<String, IwallParticleEmitter>()
    private val shaderStates = HashMap<String, IwallAgslShaderState>()
    private val layerOpacitySmooth = HashMap<String, Float>()
    private val springStates = HashMap<String, SpringState>()
    private val layerBoundsCache = HashMap<String, RectF>()

    private var soundPool: SoundPool? = null
    private val soundIds = HashMap<String, Int>()

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
    private val srcRect = Rect()
    private val dstRect = RectF()
    private val tmpRect = RectF()
    private val dateObj = Date()
    private val cal = Calendar.getInstance()
    private val dayFmt = SimpleDateFormat("EEEE", Locale.getDefault())
    private val dayShortFmt = SimpleDateFormat("EEE", Locale.getDefault())
    private val monthFmt = SimpleDateFormat("MMMM", Locale.getDefault())
    private val monthShortFmt = SimpleDateFormat("MMM", Locale.getDefault())
    private val dateFmt = SimpleDateFormat("EEE · MMM d", Locale.getDefault())
    private val textBounds = Rect()

    private val backdropInt = parseHexColorSafe(manifest.backdropColor, Color.rgb(6, 11, 30))
    private val sortedRootLayers = manifest.sceneLayers.sortedBy { it.zIndex }

    private var unlockZoomProgress = 1f
    private var unlockZoomDuration = 0.68f
    private var smoothLauncherZoom = 0f
    private var smoothClockHide = 0f
    private var targetLampOn = manifest.defaults.lampOn
    private var lampIntensity = if (targetLampOn) 1f else 0f
    private var lastChargingState: Boolean? = null
    private var fpsAccumSec = 0f
    private var fpsFrames = 0

    // Diagnostics for creators testing shaders or assets
    val diagnostics: MutableList<String> = ArrayList()

    // Callback so host can sync lamp toggle or play haptics
    var onLampToggleRequested: (() -> Unit)? = null
    var onHapticRequested: ((String) -> Unit)? = null
    var soundEnabled: Boolean = true

    init {
        initAudio()
        preloadLayers(sortedRootLayers)
        varStore.syncIntoContext(runtimeCtx)
    }

    private fun initAudio() {
        val allSounds = buildSet {
            addAll(manifest.audio)
            manifest.interactions.forEach { r ->
                r.actions.forEach { a -> a.sound?.takeIf { it.isNotBlank() }?.let(::add) }
            }
        }
        if (allSounds.isEmpty()) return
        try {
            val pool = SoundPool.Builder()
                .setMaxStreams(4)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                .build()
            soundPool = pool
            allSounds.forEach { path ->
                val f = pack.resolveAsset(path) ?: return@forEach
                try {
                    val id = pool.load(f.absolutePath, 1)
                    if (id != 0) soundIds[path] = id
                } catch (_: Throwable) {
                }
            }
        } catch (_: Throwable) {
        }
    }

    private fun preloadLayers(layers: List<IwallLayerSpec>) {
        for (layer in layers) {
            when (layer.type) {
                "image", "spritesheet" -> {
                    layer.src?.let { loadBitmap(it) }
                    layer.mask?.let { loadBitmap(it) }
                }
                "animated_image" -> {
                    layer.src?.let { loadAnimatedDrawable(it) }
                }
                "frame_sequence" -> {
                    layer.sprite?.frames?.forEach { loadBitmap(it) }
                }
                "text", "clock" -> {
                    layer.text?.font?.let { loadFont(it) }
                }
                "shape" -> {
                    layer.shape?.pathData?.let { pd ->
                        try {
                            PathParser.createPathFromPathData(pd)?.let { pathCache[layer.id] = it }
                        } catch (_: Throwable) {
                            diagnostics.add("Layer '${layer.id}': invalid SVG pathData")
                        }
                    }
                }
                "particles" -> {
                    val pSpec = layer.particles ?: IwallParticleSpec()
                    val spriteBmp = pSpec.src?.let { loadBitmap(it) }
                    particleEmitters[layer.id] = IwallParticleEmitter(pSpec, spriteBmp)
                }
                "effect" -> {
                    val eSpec = layer.effect ?: IwallEffectSpec()
                    effectStates[layer.id] = IwallEffectsState(layer.id, eSpec)
                }
                "agsl_shader" -> {
                    val shSpec = layer.shader ?: IwallShaderSpec()
                    val code = shSpec.source ?: shSpec.src?.let { pack.resolveAsset(it)?.readText(Charsets.UTF_8) }
                    val st = IwallAgslShaderState(shSpec, code)
                    st.compileError?.let { err -> diagnostics.add("Shader '${layer.id}': $err") }
                    shaderStates[layer.id] = st
                }
                "group" -> preloadLayers(layer.children.sortedBy { it.zIndex })
            }
        }
    }

    fun setLampState(on: Boolean) {
        targetLampOn = on
    }

    fun isTargetLampOn(): Boolean = targetLampOn

    fun triggerUnlockZoom(durationSec: Float = 0.68f) {
        unlockZoomDuration = durationSec.coerceIn(0.35f, 1.2f)
        unlockZoomProgress = 0f
        dispatchEvent("unlock", 0.5f, 0.5f)
    }

    fun triggerWake() {
        dispatchEvent("wake", 0.5f, 0.5f)
    }

    fun triggerShake() {
        dispatchEvent("shake", 0.5f, 0.5f)
    }

    fun onTouchDown(normX: Float, normY: Float) {
        runtimeCtx.touchX = normX.coerceIn(0f, 1f)
        runtimeCtx.touchY = normY.coerceIn(0f, 1f)
        runtimeCtx.touchDown = 1f
        dispatchEvent("touch_anywhere", normX, normY)
        // Wipe fog layers immediately if touch matches
        effectStates.values.forEach {
            if (it.spec.type == "wipeable_fog" && it.spec.reactToTouch) {
                it.wipeAt(normX, normY, 0.09f)
            }
        }
    }

    fun onTouchMove(normX: Float, normY: Float) {
        val nx = normX.coerceIn(0f, 1f)
        val ny = normY.coerceIn(0f, 1f)
        runtimeCtx.touchVelX = (nx - runtimeCtx.touchX) * 60f
        runtimeCtx.touchVelY = (ny - runtimeCtx.touchY) * 60f
        runtimeCtx.touchX = nx
        runtimeCtx.touchY = ny
        runtimeCtx.touchDown = 1f
        effectStates.values.forEach {
            if (it.spec.type == "wipeable_fog" && it.spec.reactToTouch) {
                it.wipeAt(nx, ny, 0.09f)
            }
        }
    }

    fun onTouchUp() {
        runtimeCtx.touchDown = 0f
        runtimeCtx.touchVelX = 0f
        runtimeCtx.touchVelY = 0f
    }

    fun handleTap(normX: Float, normY: Float): Boolean = dispatchEvent("tap", normX, normY)
    fun handleDoubleTap(normX: Float, normY: Float): Boolean = dispatchEvent("double_tap", normX, normY)
    fun handleLongPress(normX: Float, normY: Float): Boolean = dispatchEvent("long_press", normX, normY)
    fun handleSwipe(direction: String, normX: Float, normY: Float): Boolean =
        dispatchEvent("swipe_$direction", normX, normY)

    fun resetVariables() {
        varStore.resetAll()
        varStore.syncIntoContext(runtimeCtx)
    }

    fun stepAnimation(
        dtSeconds: Float,
        timeSeconds: Float,
        targetLauncherZoom: Float,
        targetClockHideFactor: Float,
    ) {
        val dt = dtSeconds.coerceIn(0.001f, 0.05f)
        runtimeCtx.dtSeconds = dt
        runtimeCtx.timeSeconds = timeSeconds
        if (unlockZoomProgress < 1f) {
            unlockZoomProgress = (unlockZoomProgress + dt / unlockZoomDuration).coerceAtMost(1f)
        }
        val zoomRate = 1f - exp(-dt * 12f).toFloat()
        smoothLauncherZoom += (targetLauncherZoom.coerceIn(0f, 1f) - smoothLauncherZoom) * zoomRate
        val hideRate = 1f - exp(-dt * 13f).toFloat()
        smoothClockHide += (targetClockHideFactor.coerceIn(-1.5f, 1.5f) - smoothClockHide) * hideRate

        val targetLamp = if (targetLampOn) 1f else 0f
        lampIntensity += (targetLamp - lampIntensity) * (1f - exp(-dt * 8f).toFloat())
        runtimeCtx.lampOn = targetLampOn
        runtimeCtx.lampIntensity = lampIntensity

        fpsAccumSec += dt
        fpsFrames++
        if (fpsAccumSec >= 0.5f) {
            runtimeCtx.fps = (fpsFrames / fpsAccumSec).coerceIn(1f, 144f)
            fpsAccumSec = 0f
            fpsFrames = 0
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
        effectiveWeather: EffectiveWeatherState?,
        batteryPercent: Int,
        isCharging: Boolean,
        drawBackdrop: Boolean = true,
    ) {
        if (width <= 0 || height <= 0) return
        val w = width.toFloat()
        val h = height.toFloat()
        soundEnabled = config.switchSoundEnabled

        // Populate live runtime context
        updateClockAndEnvironment(w, h, parallaxX, parallaxY, shakeEnergy, timeSeconds, effectiveWeather, batteryPercent, isCharging)
        varStore.syncIntoContext(runtimeCtx)

        // Charging edge triggers
        if (lastChargingState != null && lastChargingState != isCharging) {
            dispatchEvent(if (isCharging) "charging_start" else "charging_end", 0.5f, 0.5f)
        }
        lastChargingState = isCharging

        // Backdrop (skipped when composited over a legacy v1 scene)
        if (drawBackdrop) {
            canvas.drawColor(backdropInt)
        }

        val rootBounds = RectF(0f, 0f, w, h)
        val zoomEase = if (config.unlockZoomEnabled && manifest.useUnlockZoom) {
            1f - (1f - unlockZoomProgress).let { it * it * it * it * it }
        } else 0f

        val rootScale = 1f + zoomEase * 0.04f + smoothLauncherZoom * 0.02f
        val saveRoot = canvas.save()
        if (rootScale != 1f) {
            canvas.scale(rootScale, rootScale, w * 0.5f, h * 0.5f)
        }

        for (layer in sortedRootLayers) {
            renderLayer(
                canvas = canvas,
                layer = layer,
                parentBounds = rootBounds,
                parentAlpha = 1f,
                config = config,
                density = density,
            )
        }

        // Interactive tap burst particles
        burstManager.stepAndDraw(canvas, w, h, runtimeCtx.dtSeconds, density)

        canvas.restoreToCount(saveRoot)
    }

    private fun updateClockAndEnvironment(
        w: Float, h: Float,
        parallaxX: Float, parallaxY: Float,
        shakeEnergy: Float, timeSeconds: Float,
        weather: EffectiveWeatherState?,
        batteryPercent: Int, isCharging: Boolean,
    ) {
        dateObj.time = System.currentTimeMillis()
        cal.time = dateObj
        val hr24 = cal.get(Calendar.HOUR_OF_DAY)
        val min = cal.get(Calendar.MINUTE)
        val sec = cal.get(Calendar.SECOND)
        val ms = cal.get(Calendar.MILLISECOND)
        val hrFloat = hr24 + min / 60f + sec / 3600f

        runtimeCtx.width = w
        runtimeCtx.height = h
        runtimeCtx.timeSeconds = timeSeconds
        runtimeCtx.parallaxX = if (manifest.useGyroParallax) parallaxX else 0f
        runtimeCtx.parallaxY = if (manifest.useGyroParallax) parallaxY else 0f
        runtimeCtx.shakeEnergy = shakeEnergy
        runtimeCtx.scrollPage = smoothClockHide
        runtimeCtx.unlockZoom = 1f - unlockZoomProgress
        runtimeCtx.battery = batteryPercent.toFloat()
        runtimeCtx.isCharging = isCharging
        runtimeCtx.hour = hrFloat
        runtimeCtx.minute = min.toFloat()
        runtimeCtx.second = sec + ms / 1000f
        runtimeCtx.dayFrac = hrFloat / 24f
        runtimeCtx.isNight = hr24 >= 20 || hr24 < 6
        runtimeCtx.isDawn = hr24 in 5..7
        runtimeCtx.isDusk = hr24 in 17..19
        runtimeCtx.isDay = hr24 in 6..19

        if (weather != null) {
            runtimeCtx.isRaining = weather.kind == WeatherKind.RAIN || weather.kind == WeatherKind.DRIZZLE || weather.kind == WeatherKind.STORM
            runtimeCtx.isSnowing = weather.kind == WeatherKind.SNOW
            runtimeCtx.isThunderstorm = weather.kind == WeatherKind.STORM
            runtimeCtx.isFoggy = weather.kind == WeatherKind.FOG
            runtimeCtx.isCloudy = weather.kind == WeatherKind.CLOUDY
            runtimeCtx.tempC = weather.temperatureC
            runtimeCtx.cityName = weather.cityName
            runtimeCtx.weatherText = weather.label
        }
    }

    private fun renderLayer(
        canvas: Canvas,
        layer: IwallLayerSpec,
        parentBounds: RectF,
        parentAlpha: Float,
        config: WallpaperConfig,
        density: Float,
    ) {
        // Evaluate condition with smooth crossfade
        val conditionTrue = layer.compiledWhen?.evalBool(runtimeCtx) ?: true
        val prevFade = layerOpacitySmooth[layer.id] ?: if (conditionTrue) 1f else 0f
        val targetFade = if (conditionTrue) 1f else 0f
        val fadeRate = if (layer.fadeDuration <= 0.01f) 1f else (runtimeCtx.dtSeconds / layer.fadeDuration).coerceIn(0f, 1f)
        val curFade = if (abs(targetFade - prevFade) < 0.005f) targetFade
        else prevFade + (targetFade - prevFade) * min(1f, fadeRate * 2.5f)
        layerOpacitySmooth[layer.id] = curFade
        if (curFade <= 0.005f) return

        // Evaluate all property animations on this layer
        var lx = layer.x
        var ly = layer.y
        var lw = layer.width
        var lh = layer.height
        var sx = layer.scaleX
        var sy = layer.scaleY
        var rot = layer.rotation
        var op = layer.opacity
        var angleExtra = 0f
        var frameOffset = 0f
        var tintOverride: Int? = null

        for (anim in layer.animations) {
            if (anim.compiledWhen?.evalBool(runtimeCtx) == false) continue
            val v = evalAnimationNumber(layer.id, anim, runtimeCtx)
            when (anim.property.lowercase(Locale.ROOT)) {
                "x" -> lx = combineProp(lx, v, anim.mode)
                "y" -> ly = combineProp(ly, v, anim.mode)
                "width", "w" -> lw = combineProp(lw, v, anim.mode)
                "height", "h" -> lh = combineProp(lh, v, anim.mode)
                "scale" -> {
                    sx = combineProp(sx, v, anim.mode)
                    sy = combineProp(sy, v, anim.mode)
                }
                "scalex", "sx" -> sx = combineProp(sx, v, anim.mode)
                "scaley", "sy" -> sy = combineProp(sy, v, anim.mode)
                "rotation", "rot" -> rot = combineProp(rot, v, anim.mode)
                "opacity", "alpha" -> op = combineProp(op, v, anim.mode)
                "angle" -> angleExtra = combineProp(angleExtra, v, anim.mode)
                "frameoffset", "frame" -> frameOffset = combineProp(frameOffset, v, anim.mode)
                "tint" -> tintOverride = evalAnimationColor(anim, runtimeCtx)
            }
        }

        val lampMul = if (layer.respectLamp) runtimeCtx.lampIntensity else 1f
        val finalAlpha = (op * parentAlpha * curFade * lampMul).coerceIn(0f, 1f)
        if (finalAlpha <= 0.005f) return

        val pw = parentBounds.width()
        val ph = parentBounds.height()
        val maxShift = min(pw, ph) * 0.042f * config.parallaxDepth
        val pxShift = runtimeCtx.parallaxX * maxShift * layer.parallaxX
        val pyShift = runtimeCtx.parallaxY * maxShift * layer.parallaxY
        val scrollShift = -runtimeCtx.scrollPage * pw * layer.scrollFactor

        val drawW = pw * lw
        val drawH = ph * lh
        val cx = parentBounds.left + pw * lx + pxShift + scrollShift
        val cy = parentBounds.top + ph * ly + pyShift
        val left = cx - drawW * layer.anchorX
        val top = cy - drawH * layer.anchorY
        val layerRect = RectF(left, top, left + drawW, top + drawH)
        layerBoundsCache[layer.id] = RectF(layerRect)

        val save = canvas.save()
        if (rot != 0f || sx != 1f || sy != 1f) {
            canvas.translate(cx, cy)
            if (rot != 0f) canvas.rotate(rot)
            if (sx != 1f || sy != 1f) canvas.scale(sx, sy)
            canvas.translate(-cx, -cy)
        }

        when (layer.type) {
            "group" -> {
                for (child in layer.children.sortedBy { it.zIndex }) {
                    renderLayer(canvas, child, layerRect, finalAlpha, config, density)
                }
            }
            "image" -> drawImageLayer(canvas, layer, layerRect, finalAlpha, tintOverride)
            "animated_image" -> drawAnimatedImageLayer(canvas, layer, layerRect, finalAlpha)
            "spritesheet" -> drawSpriteSheetLayer(canvas, layer, layerRect, finalAlpha, frameOffset)
            "frame_sequence" -> drawFrameSequenceLayer(canvas, layer, layerRect, finalAlpha, frameOffset)
            "gradient" -> {
                val gSpec = layer.gradient ?: IwallGradientSpec()
                paint.shader = buildIwallGradientShader(gSpec, layerRect, angleExtra, finalAlpha)
                if (layer.blendMode != "normal") applyIwallBlendMode(paint, layer.blendMode)
                canvas.drawRect(layerRect, paint)
                if (layer.blendMode != "normal") clearIwallBlendMode(paint)
                paint.shader = null
            }
            "shape" -> drawShapeLayer(canvas, layer, layerRect, finalAlpha, angleExtra, density)
            "text" -> drawTextLayer(canvas, layer, layerRect, finalAlpha, config, density)
            "clock" -> drawClockLayer(canvas, layer, layerRect, finalAlpha, config, density)
            "particles" -> particleEmitters[layer.id]?.stepAndDraw(canvas, layerRect, runtimeCtx, density, finalAlpha, layer.blendMode)
            "effect" -> effectStates[layer.id]?.draw(canvas, layerRect, runtimeCtx, density, finalAlpha, layer.blendMode)
            "agsl_shader" -> shaderStates[layer.id]?.draw(canvas, layerRect, runtimeCtx, finalAlpha, layer.blendMode)
        }

        canvas.restoreToCount(save)
    }

    private fun drawImageLayer(canvas: Canvas, layer: IwallLayerSpec, rect: RectF, alpha: Float, tintOverride: Int?) {
        val bmp = layer.src?.let { bitmapCache[it] ?: loadBitmap(it) } ?: return
        paint.alpha = (alpha * 255f).toInt().coerceIn(0, 255)
        paint.colorFilter = buildColorFilter(layer, tintOverride)
        if (layer.blendMode != "normal") applyIwallBlendMode(paint, layer.blendMode)

        val fitted = computeFitRect(bmp.width.toFloat(), bmp.height.toFloat(), rect, layer.fit)
        srcRect.set(0, 0, bmp.width, bmp.height)
        canvas.drawBitmap(bmp, srcRect, fitted, paint)

        if (layer.blendMode != "normal") clearIwallBlendMode(paint)
        paint.colorFilter = null
        paint.alpha = 255
    }

    private fun drawAnimatedImageLayer(canvas: Canvas, layer: IwallLayerSpec, rect: RectF, alpha: Float) {
        val drawable = layer.src?.let { animatedDrawableCache[it] ?: loadAnimatedDrawable(it) }
        if (drawable == null) {
            drawImageLayer(canvas, layer, rect, alpha, null)
            return
        }
        drawable.setBounds(rect.left.toInt(), rect.top.toInt(), rect.right.toInt(), rect.bottom.toInt())
        drawable.alpha = (alpha * 255f).toInt().coerceIn(0, 255)
        if (drawable is Animatable && !drawable.isRunning) {
            drawable.start()
        }
        drawable.draw(canvas)
    }

    private fun drawSpriteSheetLayer(canvas: Canvas, layer: IwallLayerSpec, rect: RectF, alpha: Float, frameOffset: Float) {
        val bmp = layer.src?.let { bitmapCache[it] ?: loadBitmap(it) } ?: return
        val sp = layer.sprite ?: IwallSpriteSpec()
        val total = sp.frameCount.coerceIn(1, sp.cols * sp.rows)
        val idx = resolveSpriteFrameIndex(total, sp.fps, sp.loop, sp.startFrame + frameOffset.roundToInt())
        val col = idx % sp.cols
        val row = (idx / sp.cols).coerceIn(0, sp.rows - 1)
        val fw = bmp.width / sp.cols
        val fh = bmp.height / sp.rows
        srcRect.set(col * fw, row * fh, (col + 1) * fw, (row + 1) * fh)
        val fitted = computeFitRect(fw.toFloat(), fh.toFloat(), rect, layer.fit)
        paint.alpha = (alpha * 255f).toInt().coerceIn(0, 255)
        paint.colorFilter = buildColorFilter(layer, null)
        if (layer.blendMode != "normal") applyIwallBlendMode(paint, layer.blendMode)
        canvas.drawBitmap(bmp, srcRect, fitted, paint)
        if (layer.blendMode != "normal") clearIwallBlendMode(paint)
        paint.colorFilter = null
        paint.alpha = 255
    }

    private fun drawFrameSequenceLayer(canvas: Canvas, layer: IwallLayerSpec, rect: RectF, alpha: Float, frameOffset: Float) {
        val sp = layer.sprite ?: return
        if (sp.frames.isEmpty()) return
        val idx = resolveSpriteFrameIndex(sp.frames.size, sp.fps, sp.loop, sp.startFrame + frameOffset.roundToInt())
        val bmp = bitmapCache[sp.frames[idx]] ?: loadBitmap(sp.frames[idx]) ?: return
        srcRect.set(0, 0, bmp.width, bmp.height)
        val fitted = computeFitRect(bmp.width.toFloat(), bmp.height.toFloat(), rect, layer.fit)
        paint.alpha = (alpha * 255f).toInt().coerceIn(0, 255)
        if (layer.blendMode != "normal") applyIwallBlendMode(paint, layer.blendMode)
        canvas.drawBitmap(bmp, srcRect, fitted, paint)
        if (layer.blendMode != "normal") clearIwallBlendMode(paint)
        paint.alpha = 255
    }

    private fun resolveSpriteFrameIndex(count: Int, fps: Float, loop: String, offset: Int): Int {
        if (count <= 1) return 0
        val raw = (runtimeCtx.timeSeconds * fps).toInt() + offset
        return when (loop) {
            "pingpong" -> {
                val period = (count - 1) * 2
                val m = ((raw % period) + period) % period
                if (m < count) m else period - m
            }
            "once" -> raw.coerceIn(0, count - 1)
            else -> ((raw % count) + count) % count
        }
    }

    private fun drawShapeLayer(
        canvas: Canvas,
        layer: IwallLayerSpec,
        rect: RectF,
        alpha: Float,
        angleExtra: Float,
        density: Float,
    ) {
        val sp = layer.shape ?: return
        val fillCol = sp.fillColor?.let { parseHexColorSafe(it) }
        val strokeCol = sp.strokeColor?.let { parseHexColorSafe(it) }
        if (layer.blendMode != "normal") {
            applyIwallBlendMode(paint, layer.blendMode)
            applyIwallBlendMode(strokePaint, layer.blendMode)
        }

        if (sp.gradient != null) {
            paint.shader = buildIwallGradientShader(sp.gradient, rect, angleExtra, alpha)
            paint.style = Paint.Style.FILL
        } else if (fillCol != null) {
            paint.shader = null
            paint.style = Paint.Style.FILL
            paint.color = IwallEasing.applyAlpha(fillCol, alpha)
        }
        val hasFill = sp.gradient != null || fillCol != null

        val hasStroke = strokeCol != null && sp.strokeWidthDp > 0f
        if (hasStroke) {
            strokePaint.color = IwallEasing.applyAlpha(strokeCol!!, alpha)
            strokePaint.strokeWidth = sp.strokeWidthDp * density
            strokePaint.pathEffect = if (sp.dashLengthDp > 0f) {
                DashPathEffect(
                    floatArrayOf(sp.dashLengthDp * density, max(2f, sp.dashGapDp * density)),
                    runtimeCtx.timeSeconds * 16f * density,
                )
            } else null
        }

        val cx = rect.centerX()
        val cy = rect.centerY()
        val rx = rect.width() * 0.5f
        val ry = rect.height() * 0.5f

        when (sp.kind) {
            "circle" -> {
                val r = min(rx, ry)
                if (hasFill) canvas.drawCircle(cx, cy, r, paint)
                if (hasStroke) canvas.drawCircle(cx, cy, r, strokePaint)
            }
            "oval" -> {
                if (hasFill) canvas.drawOval(rect, paint)
                if (hasStroke) canvas.drawOval(rect, strokePaint)
            }
            "rect" -> {
                if (hasFill) canvas.drawRect(rect, paint)
                if (hasStroke) canvas.drawRect(rect, strokePaint)
            }
            "roundrect" -> {
                val cr = min(rect.width(), rect.height()) * sp.cornerRadius
                if (hasFill) canvas.drawRoundRect(rect, cr, cr, paint)
                if (hasStroke) canvas.drawRoundRect(rect, cr, cr, strokePaint)
            }
            "line" -> {
                if (hasStroke) canvas.drawLine(rect.left, rect.top, rect.right, rect.bottom, strokePaint)
            }
            "arc" -> {
                if (hasFill) canvas.drawArc(rect, sp.startAngle + angleExtra, sp.sweepAngle, true, paint)
                if (hasStroke) canvas.drawArc(rect, sp.startAngle + angleExtra, sp.sweepAngle, false, strokePaint)
            }
            "polygon", "star" -> {
                val path = Path()
                val isStar = sp.kind == "star"
                val verts = if (isStar) sp.points * 2 else sp.points
                val inner = min(rx, ry) * sp.innerRatio
                for (i in 0 until verts) {
                    val a = (i.toFloat() / verts) * 2f * PI.toFloat() - PI.toFloat() * 0.5f
                    val radX = if (isStar && i % 2 == 1) inner else rx
                    val radY = if (isStar && i % 2 == 1) inner else ry
                    val px = cx + cos(a) * radX
                    val py = cy + sin(a) * radY
                    if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
                }
                path.close()
                if (hasFill) canvas.drawPath(path, paint)
                if (hasStroke) canvas.drawPath(path, strokePaint)
            }
            "path" -> {
                val basePath = pathCache[layer.id] ?: return
                val bounds = RectF()
                basePath.computeBounds(bounds, true)
                val bw = bounds.width().coerceAtLeast(1f)
                val bh = bounds.height().coerceAtLeast(1f)
                val matrix = android.graphics.Matrix().apply {
                    postTranslate(-bounds.left, -bounds.top)
                    postScale(rect.width() / bw, rect.height() / bh)
                    postTranslate(rect.left, rect.top)
                }
                val scaled = Path(basePath).apply { transform(matrix) }
                if (hasFill) canvas.drawPath(scaled, paint)
                if (hasStroke) canvas.drawPath(scaled, strokePaint)
            }
        }

        paint.shader = null
        strokePaint.pathEffect = null
        if (layer.blendMode != "normal") {
            clearIwallBlendMode(paint)
            clearIwallBlendMode(strokePaint)
        }
    }

    private fun drawTextLayer(
        canvas: Canvas,
        layer: IwallLayerSpec,
        rect: RectF,
        alpha: Float,
        config: WallpaperConfig,
        density: Float,
    ) {
        val ts = layer.text ?: return
        val rendered = expandTokens(ts.text, config.use24Hour).let { if (ts.uppercase) it.uppercase(Locale.getDefault()) else it }
        val font = ts.font?.let { fontCache[it] ?: loadFont(it) } ?: defaultBodyFont
        textPaint.typeface = Typeface.create(font, if (ts.bold) Typeface.BOLD else Typeface.NORMAL)
        textPaint.textSize = rect.width() * ts.sizeFraction
        textPaint.letterSpacing = ts.letterSpacing
        textPaint.textAlign = when (ts.align) {
            "left" -> Paint.Align.LEFT
            "right" -> Paint.Align.RIGHT
            else -> Paint.Align.CENTER
        }
        val anchorX = when (ts.align) {
            "left" -> rect.left
            "right" -> rect.right
            else -> rect.centerX()
        }
        textPaint.getTextBounds(rendered, 0, rendered.length, textBounds)
        val baseline = rect.centerY() + textBounds.height() * 0.36f

        if (ts.shadowRadiusDp > 0f) {
            textPaint.setShadowLayer(
                ts.shadowRadiusDp * density,
                0f, 2f * density,
                IwallEasing.applyAlpha(parseHexColorSafe(ts.shadowColor), alpha),
            )
        } else {
            textPaint.clearShadowLayer()
        }

        if (!ts.strokeColor.isNullOrBlank() && ts.strokeWidthDp > 0f) {
            textPaint.style = Paint.Style.STROKE
            textPaint.strokeWidth = ts.strokeWidthDp * density
            textPaint.shader = null
            textPaint.color = IwallEasing.applyAlpha(parseHexColorSafe(ts.strokeColor), alpha)
            canvas.drawText(rendered, anchorX, baseline, textPaint)
        }

        textPaint.style = Paint.Style.FILL
        val cTop = IwallEasing.applyAlpha(parseHexColorSafe(ts.color), alpha)
        if (!ts.colorBottom.isNullOrBlank()) {
            val cBot = IwallEasing.applyAlpha(parseHexColorSafe(ts.colorBottom), alpha)
            textPaint.shader = LinearGradient(
                anchorX, baseline - textBounds.height(),
                anchorX, baseline,
                cTop, cBot, Shader.TileMode.CLAMP,
            )
        } else {
            textPaint.shader = null
            textPaint.color = cTop
        }
        canvas.drawText(rendered, anchorX, baseline, textPaint)
        textPaint.shader = null
        textPaint.clearShadowLayer()
    }

    private fun drawClockLayer(
        canvas: Canvas,
        layer: IwallLayerSpec,
        rect: RectF,
        alpha: Float,
        config: WallpaperConfig,
        density: Float,
    ) {
        val ts = layer.text ?: IwallTextSpec()
        val style = ts.clockStyle ?: config.clockStyle.id
        if (style == "analog") {
            drawAnalogClock(canvas, rect, ts, alpha, density)
            return
        }
        val hourPat = if (config.use24Hour) "HH" else "hh"
        val hh = DateFormat.format(hourPat, dateObj).toString()
        val mm = DateFormat.format("mm", dateObj).toString()
        val font = ts.font?.let { fontCache[it] ?: loadFont(it) } ?: defaultTitleFont
        textPaint.typeface = Typeface.create(font, if (style == "minimal") Typeface.NORMAL else Typeface.BOLD)
        textPaint.textAlign = Paint.Align.CENTER
        val cTop = IwallEasing.applyAlpha(parseHexColorSafe(ts.color), alpha)
        val cBot = IwallEasing.applyAlpha(parseHexColorSafe(ts.colorBottom ?: ts.color), alpha * 0.90f)
        val sizeScale = config.clockScale

        if (style == "stacked") {
            val sz = rect.width() * 0.30f * sizeScale
            textPaint.textSize = sz
            textPaint.letterSpacing = 0.02f
            val lh = sz * 0.80f
            val y1 = rect.centerY() - lh * 0.14f
            val y2 = y1 + lh
            textPaint.shader = LinearGradient(rect.centerX(), y1 - sz * 0.7f, rect.centerX(), y2, cTop, cBot, Shader.TileMode.CLAMP)
            canvas.drawText(hh, rect.centerX(), y1, textPaint)
            canvas.drawText(mm, rect.centerX(), y2, textPaint)
        } else {
            val text = "$hh:$mm"
            val sz = rect.width() * (if (style == "minimal") 0.25f else 0.28f) * sizeScale
            textPaint.textSize = sz
            textPaint.letterSpacing = if (style == "minimal") 0.06f else -0.02f
            textPaint.getTextBounds(text, 0, text.length, textBounds)
            val base = rect.centerY() + textBounds.height() * 0.36f
            textPaint.shader = LinearGradient(rect.centerX(), base - textBounds.height(), rect.centerX(), base, cTop, cBot, Shader.TileMode.CLAMP)
            canvas.drawText(text, rect.centerX(), base, textPaint)
        }
        textPaint.shader = null
    }

    private fun drawAnalogClock(canvas: Canvas, rect: RectF, ts: IwallTextSpec, alpha: Float, density: Float) {
        val cx = rect.centerX()
        val cy = rect.centerY()
        val r = min(rect.width(), rect.height()) * 0.44f
        val mainCol = IwallEasing.applyAlpha(parseHexColorSafe(ts.color), alpha)
        val accentCol = IwallEasing.applyAlpha(parseHexColorSafe(ts.colorBottom ?: "#FFD676"), alpha)

        // Dial ring
        strokePaint.color = IwallEasing.applyAlpha(mainCol, alpha * 0.65f)
        strokePaint.strokeWidth = 2.4f * density
        canvas.drawCircle(cx, cy, r, strokePaint)

        // Tick marks
        for (i in 0 until 12) {
            val a = i * (PI.toFloat() / 6f) - PI.toFloat() * 0.5f
            val inner = if (i % 3 == 0) r * 0.80f else r * 0.88f
            strokePaint.strokeWidth = if (i % 3 == 0) 2.6f * density else 1.4f * density
            canvas.drawLine(cx + cos(a) * inner, cy + sin(a) * inner, cx + cos(a) * r * 0.96f, cy + sin(a) * r * 0.96f, strokePaint)
        }

        // Hour hand
        val hAng = ((runtimeCtx.hour % 12f) / 12f) * 2f * PI.toFloat() - PI.toFloat() * 0.5f
        strokePaint.color = mainCol
        strokePaint.strokeWidth = 4.6f * density
        strokePaint.strokeCap = Paint.Cap.ROUND
        canvas.drawLine(cx, cy, cx + cos(hAng) * r * 0.50f, cy + sin(hAng) * r * 0.50f, strokePaint)

        // Minute hand
        val mAng = ((runtimeCtx.minute + runtimeCtx.second / 60f) / 60f) * 2f * PI.toFloat() - PI.toFloat() * 0.5f
        strokePaint.strokeWidth = 3.2f * density
        canvas.drawLine(cx, cy, cx + cos(mAng) * r * 0.72f, cy + sin(mAng) * r * 0.72f, strokePaint)

        // Second hand
        if (ts.showSeconds) {
            val sAng = (runtimeCtx.second / 60f) * 2f * PI.toFloat() - PI.toFloat() * 0.5f
            strokePaint.color = accentCol
            strokePaint.strokeWidth = 1.6f * density
            canvas.drawLine(cx, cy, cx + cos(sAng) * r * 0.82f, cy + sin(sAng) * r * 0.82f, strokePaint)
        }
        paint.shader = null
        paint.style = Paint.Style.FILL
        paint.color = accentCol
        canvas.drawCircle(cx, cy, 4.5f * density, paint)
    }

    private fun evalAnimationNumber(layerId: String, anim: IwallAnimationSpec, ctx: IwallRuntimeContext): Float {
        val t = (ctx.timeSeconds - anim.delay).coerceAtLeast(0f)
        return when (anim.type) {
            "wave", "oscillate" -> {
                val ph = t * anim.frequency + anim.phase
                val w = when (anim.wave) {
                    "cos" -> cos(ph * 2f * PI.toFloat())
                    "triangle" -> {
                        val f = ph - floor(ph)
                        if (f < 0.5f) f * 4f - 1f else 3f - f * 4f
                    }
                    "sawtooth" -> (ph - floor(ph)) * 2f - 1f
                    "square" -> if ((ph - floor(ph)) < 0.5f) 1f else -1f
                    "pulse" -> abs(sin(ph * PI.toFloat()))
                    else -> sin(ph * 2f * PI.toFloat())
                }
                anim.center + w * anim.amplitude
            }
            "spin", "scroll" -> t * anim.speed + anim.phase
            "flicker" -> {
                val s = sin(t * 1.9f) * 0.4f + sin(t * 13.7f) * sin(t * 7.3f + 1.4f) * 0.6f
                s * anim.amplitude
            }
            "orbit" -> {
                val ang = t * anim.speed + anim.phase
                when (anim.property.lowercase(Locale.ROOT)) {
                    "x" -> anim.cx + cos(ang) * anim.rx
                    "y" -> anim.cy + sin(ang) * anim.ry
                    "rotation", "rot" -> if (anim.orientToPath) Math.toDegrees(ang.toDouble()).toFloat() + 90f else 0f
                    else -> 0f
                }
            }
            "parallax_bind", "bind" -> {
                val raw = ctx.resolveNumber(anim.source)
                val span = (anim.inMax - anim.inMin).takeIf { abs(it) > 1e-6f } ?: 1f
                var frac = (raw - anim.inMin) / span
                if (anim.clamp) frac = frac.coerceIn(0f, 1f)
                anim.outMin + (anim.outMax - anim.outMin) * frac
            }
            "spring" -> {
                val key = "${layerId}_${anim.id}_${anim.property}"
                val state = springStates.getOrPut(key) { SpringState() }
                val target = ctx.resolveNumber(anim.source) * anim.amplitude
                val accel = (target - state.pos) * anim.stiffness
                state.vel = (state.vel + accel * ctx.dtSeconds) * anim.damping
                state.pos += state.vel * ctx.dtSeconds
                state.pos
            }
            "expression", "expr" -> anim.compiledExpr?.evalNumber(ctx, 0f) ?: 0f
            "keyframes" -> evalKeyframes(anim, t)
            else -> 0f
        }
    }

    private fun evalKeyframes(anim: IwallAnimationSpec, t: Float): Float {
        val kfs = anim.keyframes
        if (kfs.isEmpty()) return 0f
        if (kfs.size == 1) return kfs[0].value
        val dur = anim.duration.coerceAtLeast(0.05f)
        val cycleFloat = t / dur
        val cycleIdx = floor(cycleFloat).toInt()
        if (anim.repeat >= 0 && cycleIdx >= anim.repeat) {
            return if (anim.direction == "reverse") kfs.first().value else kfs.last().value
        }
        var p = cycleFloat - cycleIdx
        if (anim.direction == "reverse" || (anim.direction == "alternate" && cycleIdx % 2 == 1)) {
            p = 1f - p
        }
        val prev = kfs.lastOrNull { it.t <= p } ?: kfs.first()
        val next = kfs.firstOrNull { it.t >= p } ?: kfs.last()
        val span = (next.t - prev.t)
        if (span <= 1e-5f) return prev.value
        val local = IwallEasing.apply(next.easing, (p - prev.t) / span)
        return prev.value + (next.value - prev.value) * local
    }

    private fun evalAnimationColor(anim: IwallAnimationSpec, ctx: IwallRuntimeContext): Int? {
        val kfs = anim.keyframes
        if (kfs.isEmpty()) return null
        val t = (ctx.timeSeconds - anim.delay).coerceAtLeast(0f)
        val dur = anim.duration.coerceAtLeast(0.05f)
        var p = (t / dur) % 1f
        if (anim.direction == "alternate" && (floor(t / dur).toInt() % 2 == 1)) p = 1f - p
        val prev = kfs.lastOrNull { it.t <= p } ?: kfs.first()
        val next = kfs.firstOrNull { it.t >= p } ?: kfs.last()
        val c1 = parseHexColorSafe(prev.colorHex, Color.WHITE)
        val c2 = parseHexColorSafe(next.colorHex, Color.WHITE)
        val span = next.t - prev.t
        if (span <= 1e-5f) return c1
        val local = IwallEasing.apply(next.easing, (p - prev.t) / span)
        return IwallEasing.blendColor(c1, c2, local)
    }

    private fun dispatchEvent(trigger: String, normX: Float, normY: Float): Boolean {
        var matched = false
        for (rule in manifest.interactions) {
            if (rule.trigger != trigger) continue
            if (rule.compiledWhen?.evalBool(runtimeCtx) == false) continue
            val hit = when {
                rule.hitBox != null -> rule.hitBox.contains(normX, normY)
                rule.circleX != null && rule.circleY != null && rule.circleR != null -> {
                    val dx = normX - rule.circleX
                    val dy = normY - rule.circleY
                    sqrt(dx * dx + dy * dy) <= rule.circleR
                }
                rule.layerId != null -> {
                    val r = layerBoundsCache[rule.layerId]
                    r != null && r.contains(normX * runtimeCtx.width, normY * runtimeCtx.height)
                }
                else -> true
            }
            if (!hit) continue
            matched = true
            rule.actions.forEach { executeAction(it, normX, normY) }
        }
        return matched
    }

    private fun executeAction(action: IwallActionSpec, normX: Float, normY: Float) {
        when (action.type) {
            "toggle_var" -> {
                if (action.target.isNotEmpty()) {
                    varStore.setBool(action.target, !varStore.getBool(action.target))
                }
            }
            "set_var" -> {
                val spec = varStore.specsById[action.target]
                if (spec != null && action.value != null) {
                    when (spec.type) {
                        IwallVarType.BOOL -> varStore.setBool(spec.id, action.value.equals("true", true) || action.value == "1")
                        IwallVarType.NUMBER -> {
                            val num = IwallCompiledExpr.compile(action.value)?.evalNumber(runtimeCtx, action.value.toFloatOrNull() ?: 0f)
                                ?: action.value.toFloatOrNull() ?: 0f
                            varStore.setNumber(spec.id, num)
                        }
                        IwallVarType.STRING, IwallVarType.COLOR -> varStore.setString(spec.id, action.value)
                    }
                }
            }
            "cycle_var" -> {
                val spec = varStore.specsById[action.target]
                val opts = if (action.values.isNotEmpty()) action.values else spec?.options.orEmpty()
                if (opts.isNotEmpty()) {
                    val cur = varStore.getString(action.target)
                    val nextIdx = (opts.indexOf(cur) + 1) % opts.size
                    varStore.setString(action.target, opts[nextIdx])
                }
            }
            "increment_var" -> {
                val cur = varStore.getNumber(action.target)
                var next = cur + action.amount
                if (action.wrap) {
                    if (next > action.max) next = action.min
                    if (next < action.min) next = action.max
                } else {
                    next = next.coerceIn(action.min, action.max)
                }
                varStore.setNumber(action.target, next)
            }
            "toggle_lamp" -> onLampToggleRequested?.invoke()
            "spawn_ripple" -> {
                val col = parseHexColorSafe(action.color, Color.WHITE)
                effectStates.values.filter { it.spec.type == "ripples" }.forEach {
                    it.triggerRipple(normX, normY, col)
                }
            }
            "spawn_burst" -> {
                val col = parseHexColorSafe(action.color, Color.WHITE)
                burstManager.spawnBurst(normX, normY, col, action.count)
                particleEmitters.values.forEach { it.injectBurst(normX, normY, 0.35f) }
            }
            "play_sound" -> {
                if (soundEnabled && !action.sound.isNullOrBlank()) {
                    soundIds[action.sound]?.let { id ->
                        soundPool?.play(id, 0.85f, 0.85f, 1, 0, 1f)
                    }
                }
            }
            "haptic" -> onHapticRequested?.invoke(action.haptic)
            "reset_vars" -> resetVariables()
        }
        varStore.syncIntoContext(runtimeCtx)
    }

    private fun expandTokens(template: String, use24h: Boolean): String {
        if (!template.contains('{')) return template
        var out = template
        val hh = DateFormat.format(if (use24h) "HH" else "hh", dateObj).toString()
        val hh24 = DateFormat.format("HH", dateObj).toString()
        val mm = DateFormat.format("mm", dateObj).toString()
        val ss = DateFormat.format("ss", dateObj).toString()
        val ampm = DateFormat.format("a", dateObj).toString()
        out = out.replace("{time}", "$hh:$mm")
            .replace("{time24}", "$hh24:$mm")
            .replace("{hour}", hh)
            .replace("{hour24}", hh24)
            .replace("{minute}", mm)
            .replace("{second}", ss)
            .replace("{ampm}", ampm)
            .replace("{date}", dateFmt.format(dateObj))
            .replace("{day}", dayFmt.format(dateObj))
            .replace("{dayShort}", dayShortFmt.format(dateObj))
            .replace("{month}", monthFmt.format(dateObj))
            .replace("{monthShort}", monthShortFmt.format(dateObj))
            .replace("{year}", cal.get(Calendar.YEAR).toString())
            .replace("{battery}", "${runtimeCtx.battery.roundToInt()}%")
            .replace("{batteryNum}", runtimeCtx.battery.roundToInt().toString())
            .replace("{charging}", if (runtimeCtx.isCharging) "Charging" else "Battery")
            .replace("{weather}", runtimeCtx.weatherText)
            .replace("{temp}", "${runtimeCtx.tempC.roundToInt()}°")
            .replace("{city}", runtimeCtx.cityName.ifBlank { "Local" })
            .replace("{fps}", "${runtimeCtx.fps.roundToInt()} FPS")
            .replace("{lamp}", if (runtimeCtx.lampOn) "ON" else "OFF")

        for (spec in manifest.variables) {
            val token = "{var.${spec.id}}"
            if (out.contains(token)) {
                val rep = when (spec.type) {
                    IwallVarType.BOOL -> if (varStore.getBool(spec.id)) "ON" else "OFF"
                    IwallVarType.NUMBER -> {
                        val v = varStore.getNumber(spec.id)
                        if (abs(v - v.roundToInt()) < 0.01f) v.roundToInt().toString()
                        else String.format(Locale.US, "%.1f", v)
                    }
                    IwallVarType.STRING, IwallVarType.COLOR -> varStore.getString(spec.id)
                }
                out = out.replace(token, rep)
            }
        }
        return out
    }

    private fun computeFitRect(srcW: Float, srcH: Float, dst: RectF, fit: String): RectF {
        if (fit == "stretch" || fit == "exact") return dst
        val sAspect = srcW / srcH.coerceAtLeast(1f)
        val dAspect = dst.width() / dst.height().coerceAtLeast(1f)
        return when (fit) {
            "contain" -> {
                if (sAspect > dAspect) {
                    val h = dst.width() / sAspect
                    val top = dst.centerY() - h * 0.5f
                    RectF(dst.left, top, dst.right, top + h)
                } else {
                    val w = dst.height() * sAspect
                    val left = dst.centerX() - w * 0.5f
                    RectF(left, dst.top, left + w, dst.bottom)
                }
            }
            else -> { // cover
                if (sAspect > dAspect) {
                    val w = dst.height() * sAspect
                    val left = dst.centerX() - w * 0.5f
                    RectF(left, dst.top, left + w, dst.bottom)
                } else {
                    val h = dst.width() / sAspect
                    val top = dst.centerY() - h * 0.5f
                    RectF(dst.left, top, dst.right, top + h)
                }
            }
        }
    }

    private fun buildColorFilter(layer: IwallLayerSpec, tintOverride: Int?): ColorMatrixColorFilter? {
        val tintCol = tintOverride ?: layer.tint?.let { parseHexColorSafe(it) }
        if (layer.brightness == 1f && layer.contrast == 1f && layer.saturation == 1f && tintCol == null) {
            return null
        }
        val m = ColorMatrix()
        if (layer.saturation != 1f) {
            m.setSaturation(layer.saturation)
        }
        if (layer.contrast != 1f || layer.brightness != 1f) {
            val c = layer.contrast
            val b = (layer.brightness - 1f) * 255f
            val t = (-0.5f * c + 0.5f) * 255f + b
            m.postConcat(
                ColorMatrix(
                    floatArrayOf(
                        c, 0f, 0f, 0f, t,
                        0f, c, 0f, 0f, t,
                        0f, 0f, c, 0f, t,
                        0f, 0f, 0f, 1f, 0f,
                    )
                )
            )
        }
        if (tintCol != null) {
            val tr = Color.red(tintCol) / 255f
            val tg = Color.green(tintCol) / 255f
            val tb = Color.blue(tintCol) / 255f
            m.postConcat(
                ColorMatrix(
                    floatArrayOf(
                        tr, 0f, 0f, 0f, 0f,
                        0f, tg, 0f, 0f, 0f,
                        0f, 0f, tb, 0f, 0f,
                        0f, 0f, 0f, 1f, 0f,
                    )
                )
            )
        }
        return ColorMatrixColorFilter(m)
    }

    private fun loadBitmap(relativePath: String): Bitmap? {
        bitmapCache[relativePath]?.let { return it }
        val file = pack.resolveAsset(relativePath) ?: return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (max(bounds.outWidth / sample, bounds.outHeight / sample) > 1600) {
            sample *= 2
        }
        val bmp = BitmapFactory.decodeFile(
            file.absolutePath,
            BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
                inScaled = false
            }
        ) ?: return null
        bitmapCache[relativePath] = bmp
        return bmp
    }

    private fun loadAnimatedDrawable(relativePath: String): Drawable? {
        animatedDrawableCache[relativePath]?.let { return it }
        val file = pack.resolveAsset(relativePath) ?: return null
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try {
                val src = ImageDecoder.createSource(file)
                val drawable = ImageDecoder.decodeDrawable(src)
                if (drawable is Animatable) drawable.start()
                animatedDrawableCache[relativePath] = drawable
                drawable
            } catch (_: Throwable) {
                null
            }
        } else {
            null
        }
    }

    private fun loadFont(relativePath: String): Typeface? {
        fontCache[relativePath]?.let { return it }
        val file = pack.resolveAsset(relativePath) ?: return null
        return try {
            val tf = Typeface.createFromFile(file)
            fontCache[relativePath] = tf
            tf
        } catch (_: Throwable) {
            null
        }
    }

    private fun combineProp(base: Float, value: Float, mode: String): Float = when (mode) {
        "set" -> value
        "multiply", "mul" -> base * value
        else -> base + value
    }

    fun release() {
        soundPool?.release()
        soundPool = null
        effectStates.values.forEach { it.release() }
        effectStates.clear()
        bitmapCache.values.forEach { if (!it.isRecycled) it.recycle() }
        bitmapCache.clear()
        animatedDrawableCache.clear()
    }

    private class SpringState(var pos: Float = 0f, var vel: Float = 0f)
}
