package com.example.wallpaper

import android.graphics.BlendMode
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.os.Build
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

enum class IwallVarType(val id: String) {
    BOOL("bool"),
    NUMBER("number"),
    STRING("string"),
    COLOR("color");

    companion object {
        fun fromId(raw: String?): IwallVarType =
            entries.firstOrNull { it.id.equals(raw?.trim(), ignoreCase = true) } ?: NUMBER
    }
}

data class IwallVariableSpec(
    val id: String,
    val label: String,
    val type: IwallVarType = IwallVarType.BOOL,
    val defaultBool: Boolean = false,
    val defaultNumber: Float = 0f,
    val defaultString: String = "",
    val min: Float = 0f,
    val max: Float = 1f,
    val step: Float = 0f,
    val options: List<String> = emptyList(),
    val persist: Boolean = true,
    val showInControls: Boolean = true,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("label", label)
        put("type", type.id)
        when (type) {
            IwallVarType.BOOL -> put("default", defaultBool)
            IwallVarType.NUMBER -> {
                put("default", defaultNumber.toDouble())
                put("min", min.toDouble())
                put("max", max.toDouble())
                if (step > 0f) put("step", step.toDouble())
            }
            IwallVarType.STRING, IwallVarType.COLOR -> put("default", defaultString)
        }
        if (options.isNotEmpty()) put("options", JSONArray(options))
        put("persist", persist)
        put("showInControls", showInControls)
    }

    companion object {
        fun fromJson(obj: JSONObject): IwallVariableSpec? {
            val id = obj.optString("id", "").trim().replace(Regex("[^a-zA-Z0-9_]"), "")
            if (id.isEmpty()) return null
            val rawType = obj.optString("type", "")
            val defObj = obj.opt("default")
            val type = if (rawType.isNotEmpty()) {
                IwallVarType.fromId(rawType)
            } else {
                when (defObj) {
                    is Boolean -> IwallVarType.BOOL
                    is Number -> IwallVarType.NUMBER
                    else -> IwallVarType.STRING
                }
            }
            val optionsArr = obj.optJSONArray("options")
            val options = buildList {
                if (optionsArr != null) {
                    for (i in 0 until optionsArr.length()) {
                        add(optionsArr.optString(i))
                    }
                }
            }
            return IwallVariableSpec(
                id = id,
                label = obj.optString("label", id).ifBlank { id },
                type = type,
                defaultBool = when (defObj) {
                    is Boolean -> defObj
                    is Number -> defObj.toDouble() != 0.0
                    is String -> defObj.equals("true", true) || defObj == "1"
                    else -> false
                },
                defaultNumber = (defObj as? Number)?.toFloat()
                    ?: obj.optDouble("default", 0.0).toFloat(),
                defaultString = defObj?.toString() ?: "",
                min = obj.optDouble("min", 0.0).toFloat(),
                max = obj.optDouble("max", 1.0).toFloat(),
                step = obj.optDouble("step", 0.0).toFloat(),
                options = options,
                persist = obj.optBoolean("persist", true),
                showInControls = obj.optBoolean("showInControls", true),
            )
        }
    }
}

data class IwallKeyframe(
    val t: Float,
    val value: Float = 0f,
    val colorHex: String? = null,
    val easing: String = "easeInOut",
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("t", t.toDouble())
        if (colorHex != null) put("value", colorHex) else put("value", value.toDouble())
        put("easing", easing)
    }

    companion object {
        fun fromJson(obj: JSONObject): IwallKeyframe {
            val t = obj.optDouble("t", 0.0).toFloat().coerceIn(0f, 1f)
            val rawVal = obj.opt("value")
            val hex = if (rawVal is String && rawVal.trim().startsWith("#")) rawVal.trim() else null
            val num = (rawVal as? Number)?.toFloat() ?: obj.optDouble("value", 0.0).toFloat()
            return IwallKeyframe(
                t = t,
                value = num,
                colorHex = hex,
                easing = obj.optString("easing", "easeInOut"),
            )
        }
    }
}

data class IwallAnimationSpec(
    val id: String = "",
    /** keyframes | wave | flicker | spin | scroll | orbit | parallax_bind | spring | expression */
    val type: String = "wave",
    /** x | y | width | height | scale | scaleX | scaleY | rotation | skewX | skewY | opacity | blur | glow | tint | phase | trimStart | trimEnd | angle */
    val property: String = "y",
    val duration: Float = 2f,
    val delay: Float = 0f,
    val repeat: Int = -1,
    val direction: String = "normal", // normal | reverse | alternate
    val mode: String = "add", // add | set | multiply
    val keyframes: List<IwallKeyframe> = emptyList(),
    // Wave / spin / flicker
    val wave: String = "sin", // sin | cos | triangle | sawtooth | square | noise | pulse
    val center: Float = 0f,
    val amplitude: Float = 0.02f,
    val frequency: Float = 0.5f,
    val phase: Float = 0f,
    val speed: Float = 1f,
    // Orbit
    val cx: Float = 0.5f,
    val cy: Float = 0.5f,
    val rx: Float = 0.15f,
    val ry: Float = 0.08f,
    val orientToPath: Boolean = false,
    // Parallax / variable binding
    val source: String = "parallaxX", // parallaxX | parallaxY | shake | scroll | unlock | touchX | touchY | battery | hour | var.<id>
    val inMin: Float = -1f,
    val inMax: Float = 1f,
    val outMin: Float = -0.05f,
    val outMax: Float = 0.05f,
    val clamp: Boolean = true,
    // Spring physics
    val stiffness: Float = 14f,
    val damping: Float = 0.72f,
    // Expression
    val expr: String? = null,
    // Condition gating
    val whenExpr: String? = null,
) {
    val compiledExpr: IwallCompiledExpr? = IwallCompiledExpr.compile(expr)
    val compiledWhen: IwallCompiledExpr? = IwallCompiledExpr.compile(whenExpr)

    fun toJson(): JSONObject = JSONObject().apply {
        if (id.isNotEmpty()) put("id", id)
        put("type", type)
        put("property", property)
        if (mode != "add") put("mode", mode)
        when (type) {
            "keyframes" -> {
                put("duration", duration.toDouble())
                if (delay != 0f) put("delay", delay.toDouble())
                put("repeat", repeat)
                put("direction", direction)
                put("keyframes", JSONArray().apply { keyframes.forEach { put(it.toJson()) } })
            }
            "wave", "oscillate" -> {
                put("wave", wave)
                put("center", center.toDouble())
                put("amplitude", amplitude.toDouble())
                put("frequency", frequency.toDouble())
                put("phase", phase.toDouble())
            }
            "spin", "scroll" -> {
                put("speed", speed.toDouble())
                if (phase != 0f) put("phase", phase.toDouble())
            }
            "flicker" -> {
                put("amplitude", amplitude.toDouble())
                put("frequency", frequency.toDouble())
            }
            "orbit" -> {
                put("cx", cx.toDouble())
                put("cy", cy.toDouble())
                put("rx", rx.toDouble())
                put("ry", ry.toDouble())
                put("speed", speed.toDouble())
                put("phase", phase.toDouble())
                put("orientToPath", orientToPath)
            }
            "parallax_bind", "bind" -> {
                put("source", source)
                put("inMin", inMin.toDouble())
                put("inMax", inMax.toDouble())
                put("outMin", outMin.toDouble())
                put("outMax", outMax.toDouble())
                put("clamp", clamp)
            }
            "spring" -> {
                put("source", source)
                put("amplitude", amplitude.toDouble())
                put("stiffness", stiffness.toDouble())
                put("damping", damping.toDouble())
            }
            "expression", "expr" -> {
                if (expr != null) put("expr", expr)
            }
        }
        if (!whenExpr.isNullOrBlank()) put("when", whenExpr)
    }

    companion object {
        fun fromJson(obj: JSONObject): IwallAnimationSpec {
            val kfArr = obj.optJSONArray("keyframes")
            val kfs = buildList {
                if (kfArr != null) {
                    for (i in 0 until kfArr.length()) {
                        kfArr.optJSONObject(i)?.let { add(IwallKeyframe.fromJson(it)) }
                    }
                }
            }.sortedBy { it.t }
            val type = obj.optString("type", if (kfs.isNotEmpty()) "keyframes" else "wave").lowercase(Locale.ROOT)
            val defaultMode = if (type in listOf("keyframes", "expression", "expr", "parallax_bind", "bind", "orbit")) "set" else "add"
            return IwallAnimationSpec(
                id = obj.optString("id", ""),
                type = type,
                property = obj.optString("property", "y"),
                duration = obj.optDouble("duration", 2.0).toFloat().coerceAtLeast(0.05f),
                delay = obj.optDouble("delay", 0.0).toFloat().coerceAtLeast(0f),
                repeat = obj.optInt("repeat", -1),
                direction = obj.optString("direction", "normal").lowercase(Locale.ROOT),
                mode = obj.optString("mode", defaultMode).lowercase(Locale.ROOT),
                keyframes = kfs,
                wave = obj.optString("wave", "sin").lowercase(Locale.ROOT),
                center = obj.optDouble("center", 0.0).toFloat(),
                amplitude = obj.optDouble("amplitude", 0.02).toFloat(),
                frequency = obj.optDouble("frequency", 0.5).toFloat(),
                phase = obj.optDouble("phase", 0.0).toFloat(),
                speed = obj.optDouble("speed", 1.0).toFloat(),
                cx = obj.optDouble("cx", 0.5).toFloat(),
                cy = obj.optDouble("cy", 0.5).toFloat(),
                rx = obj.optDouble("rx", 0.15).toFloat(),
                ry = obj.optDouble("ry", 0.08).toFloat(),
                orientToPath = obj.optBoolean("orientToPath", false),
                source = obj.optString("source", "parallaxX"),
                inMin = obj.optDouble("inMin", -1.0).toFloat(),
                inMax = obj.optDouble("inMax", 1.0).toFloat(),
                outMin = obj.optDouble("outMin", -0.05).toFloat(),
                outMax = obj.optDouble("outMax", 0.05).toFloat(),
                clamp = obj.optBoolean("clamp", true),
                stiffness = obj.optDouble("stiffness", 14.0).toFloat().coerceIn(1f, 80f),
                damping = obj.optDouble("damping", 0.72).toFloat().coerceIn(0.08f, 0.99f),
                expr = obj.optString("expr", "").ifBlank { null },
                whenExpr = obj.optString("when", "").ifBlank { null },
            )
        }
    }
}

data class IwallGradientStop(
    val pos: Float,
    val color: String,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("pos", pos.toDouble())
        put("color", color)
    }

    companion object {
        fun fromJson(obj: JSONObject): IwallGradientStop = IwallGradientStop(
            pos = obj.optDouble("pos", 0.0).toFloat().coerceIn(0f, 1f),
            color = normalizeHexColor(obj.optString("color", "#FFFFFF"), "#FFFFFF"),
        )
    }
}

data class IwallGradientSpec(
    val type: String = "linear", // linear | radial | sweep
    val angle: Float = 90f,
    val cx: Float = 0.5f,
    val cy: Float = 0.5f,
    val radius: Float = 0.7f,
    val stops: List<IwallGradientStop> = listOf(
        IwallGradientStop(0f, "#0B1638"),
        IwallGradientStop(1f, "#1D3C8F"),
    ),
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("type", type)
        put("angle", angle.toDouble())
        put("cx", cx.toDouble())
        put("cy", cy.toDouble())
        put("radius", radius.toDouble())
        put("stops", JSONArray().apply { stops.forEach { put(it.toJson()) } })
    }

    companion object {
        fun fromJson(obj: JSONObject?): IwallGradientSpec {
            if (obj == null) return IwallGradientSpec()
            val stopsArr = obj.optJSONArray("stops")
            val parsedStops = buildList {
                if (stopsArr != null) {
                    for (i in 0 until stopsArr.length()) {
                        val el = stopsArr.opt(i)
                        when (el) {
                            is JSONObject -> add(IwallGradientStop.fromJson(el))
                            is String -> {
                                val t = if (stopsArr.length() > 1) i.toFloat() / (stopsArr.length() - 1) else 0f
                                add(IwallGradientStop(t, normalizeHexColor(el, "#FFFFFF")))
                            }
                        }
                    }
                }
            }
            return IwallGradientSpec(
                type = obj.optString("type", "linear").lowercase(Locale.ROOT),
                angle = obj.optDouble("angle", 90.0).toFloat(),
                cx = obj.optDouble("cx", 0.5).toFloat(),
                cy = obj.optDouble("cy", 0.5).toFloat(),
                radius = obj.optDouble("radius", 0.7).toFloat().coerceAtLeast(0.05f),
                stops = if (parsedStops.size >= 2) parsedStops else IwallGradientSpec().stops,
            )
        }
    }
}

data class IwallParticleSpec(
    val preset: String = "dust", // rain|snow|dust|fireflies|sparkles|stars|shooting_stars|embers|smoke|steam|bubbles|petals|leaves|confetti|matrix|bokeh|ash|hearts|custom
    val shape: String = "auto", // auto|circle|streak|ellipse|star|petal|snowflake|ring|image
    val src: String? = null, // optional custom sprite PNG
    val count: Int = 40,
    val region: IwallNormRect = IwallNormRect(0f, 0f, 1f, 1f),
    val colors: List<String> = listOf("#FFEAA2"),
    val sizeMin: Float = 1.5f,
    val sizeMax: Float = 4.0f,
    val speedX: Float = 0f,
    val speedY: Float = -0.04f,
    val spreadX: Float = 0.02f,
    val spreadY: Float = 0.02f,
    val gravityX: Float = 0f,
    val gravityY: Float = 0f,
    val wind: Float = 0f,
    val swayAmp: Float = 0.015f,
    val swayFreq: Float = 1.2f,
    val spinSpeed: Float = 0f,
    val twinkle: Boolean = true,
    val alphaMin: Float = 0.25f,
    val alphaMax: Float = 0.85f,
    val reactToGyro: Boolean = true,
    val touchMode: String = "none", // none|repel|attract|burst
    val touchRadius: Float = 0.16f,
    val shakeBurst: Boolean = true,
    val seed: Int = 42,
    val depthParallax: Float = 0.5f,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("preset", preset)
        if (shape != "auto") put("shape", shape)
        if (!src.isNullOrBlank()) put("src", src)
        put("count", count)
        put("region", region.toJson())
        put("colors", JSONArray(colors))
        put("sizeMin", sizeMin.toDouble())
        put("sizeMax", sizeMax.toDouble())
        put("speedX", speedX.toDouble())
        put("speedY", speedY.toDouble())
        put("spreadX", spreadX.toDouble())
        put("spreadY", spreadY.toDouble())
        put("gravityX", gravityX.toDouble())
        put("gravityY", gravityY.toDouble())
        put("wind", wind.toDouble())
        put("swayAmp", swayAmp.toDouble())
        put("swayFreq", swayFreq.toDouble())
        put("spinSpeed", spinSpeed.toDouble())
        put("twinkle", twinkle)
        put("alphaMin", alphaMin.toDouble())
        put("alphaMax", alphaMax.toDouble())
        put("reactToGyro", reactToGyro)
        put("touchMode", touchMode)
        put("touchRadius", touchRadius.toDouble())
        put("shakeBurst", shakeBurst)
        put("seed", seed)
        put("depthParallax", depthParallax.toDouble())
    }

    companion object {
        fun fromJson(obj: JSONObject?): IwallParticleSpec {
            if (obj == null) return IwallParticleSpec()
            val preset = obj.optString("preset", "dust").lowercase(Locale.ROOT)
            val defaults = presetDefaults(preset)
            val colorsArr = obj.optJSONArray("colors")
            val singleColor = obj.optString("color", "")
            val colors = buildList {
                if (colorsArr != null && colorsArr.length() > 0) {
                    for (i in 0 until colorsArr.length()) {
                        add(normalizeHexColor(colorsArr.optString(i), "#FFFFFF"))
                    }
                } else if (singleColor.isNotBlank()) {
                    add(normalizeHexColor(singleColor, "#FFFFFF"))
                } else {
                    addAll(defaults.colors)
                }
            }
            return IwallParticleSpec(
                preset = preset,
                shape = obj.optString("shape", defaults.shape).lowercase(Locale.ROOT),
                src = sanitizeRelativePath(obj.optString("src", "")).ifEmpty { null },
                count = obj.optInt("count", defaults.count).coerceIn(1, 400),
                region = IwallNormRect.fromJson(obj.optJSONObject("region"), defaults.region),
                colors = colors,
                sizeMin = obj.optDouble("sizeMin", defaults.sizeMin.toDouble()).toFloat().coerceIn(0.4f, 64f),
                sizeMax = obj.optDouble("sizeMax", defaults.sizeMax.toDouble()).toFloat().coerceIn(0.5f, 80f),
                speedX = obj.optDouble("speedX", defaults.speedX.toDouble()).toFloat(),
                speedY = obj.optDouble("speedY", defaults.speedY.toDouble()).toFloat(),
                spreadX = obj.optDouble("spreadX", defaults.spreadX.toDouble()).toFloat(),
                spreadY = obj.optDouble("spreadY", defaults.spreadY.toDouble()).toFloat(),
                gravityX = obj.optDouble("gravityX", defaults.gravityX.toDouble()).toFloat(),
                gravityY = obj.optDouble("gravityY", defaults.gravityY.toDouble()).toFloat(),
                wind = obj.optDouble("wind", defaults.wind.toDouble()).toFloat(),
                swayAmp = obj.optDouble("swayAmp", defaults.swayAmp.toDouble()).toFloat(),
                swayFreq = obj.optDouble("swayFreq", defaults.swayFreq.toDouble()).toFloat(),
                spinSpeed = obj.optDouble("spinSpeed", defaults.spinSpeed.toDouble()).toFloat(),
                twinkle = obj.optBoolean("twinkle", defaults.twinkle),
                alphaMin = obj.optDouble("alphaMin", defaults.alphaMin.toDouble()).toFloat().coerceIn(0f, 1f),
                alphaMax = obj.optDouble("alphaMax", defaults.alphaMax.toDouble()).toFloat().coerceIn(0f, 1f),
                reactToGyro = obj.optBoolean("reactToGyro", defaults.reactToGyro),
                touchMode = obj.optString("touchMode", defaults.touchMode).lowercase(Locale.ROOT),
                touchRadius = obj.optDouble("touchRadius", defaults.touchRadius.toDouble()).toFloat().coerceIn(0.04f, 0.6f),
                shakeBurst = obj.optBoolean("shakeBurst", defaults.shakeBurst),
                seed = obj.optInt("seed", 42),
                depthParallax = obj.optDouble("depthParallax", defaults.depthParallax.toDouble()).toFloat(),
            )
        }

        private fun presetDefaults(preset: String): IwallParticleSpec = when (preset) {
            "rain" -> IwallParticleSpec(
                preset = "rain", shape = "streak", count = 90,
                colors = listOf("#B8DCFF", "#88B8F0"),
                sizeMin = 1.1f, sizeMax = 2.0f, speedX = -0.10f, speedY = 1.15f,
                spreadX = 0.04f, spreadY = 0.32f, swayAmp = 0f, twinkle = false,
                alphaMin = 0.20f, alphaMax = 0.58f,
            )
            "snow" -> IwallParticleSpec(
                preset = "snow", shape = "snowflake", count = 75,
                colors = listOf("#FFFFFF", "#DCEEFF"),
                sizeMin = 1.8f, sizeMax = 5.0f, speedX = 0.01f, speedY = 0.14f,
                spreadX = 0.02f, spreadY = 0.06f, swayAmp = 0.03f, swayFreq = 1.1f,
                spinSpeed = 28f, twinkle = false, alphaMin = 0.35f, alphaMax = 0.9f,
            )
            "fireflies" -> IwallParticleSpec(
                preset = "fireflies", shape = "circle", count = 28,
                colors = listOf("#FFE878", "#9EFF8C", "#FFD25A"),
                sizeMin = 1.8f, sizeMax = 3.8f, speedY = -0.01f, spreadX = 0.025f, spreadY = 0.025f,
                swayAmp = 0.04f, swayFreq = 0.8f, twinkle = true, alphaMin = 0.2f, alphaMax = 0.95f,
                touchMode = "attract",
            )
            "sparkles", "stars" -> IwallParticleSpec(
                preset = preset, shape = "star", count = 55,
                colors = listOf("#FFFFFF", "#FFF2C4", "#C8E4FF"),
                sizeMin = 1.2f, sizeMax = 4.2f, speedY = 0f, spreadX = 0.002f, spreadY = 0.002f,
                swayAmp = 0f, twinkle = true, alphaMin = 0.2f, alphaMax = 0.95f,
            )
            "embers" -> IwallParticleSpec(
                preset = "embers", shape = "circle", count = 48,
                colors = listOf("#FF9A3C", "#FF542E", "#FFE066"),
                sizeMin = 1.4f, sizeMax = 3.8f, speedY = -0.22f, spreadX = 0.06f, spreadY = 0.10f,
                swayAmp = 0.035f, swayFreq = 2.4f, twinkle = true, alphaMin = 0.35f, alphaMax = 0.95f,
            )
            "smoke", "steam" -> IwallParticleSpec(
                preset = preset, shape = "circle", count = 24,
                colors = listOf("#DCE6F5", "#B8C8DF"),
                sizeMin = 12f, sizeMax = 34f, speedY = -0.065f, spreadX = 0.02f, spreadY = 0.02f,
                swayAmp = 0.03f, swayFreq = 0.9f, twinkle = false, alphaMin = 0.05f, alphaMax = 0.18f,
            )
            "bubbles" -> IwallParticleSpec(
                preset = "bubbles", shape = "ring", count = 28,
                colors = listOf("#BCEEFF", "#E2F8FF", "#B5D8FF"),
                sizeMin = 4f, sizeMax = 14f, speedY = -0.08f, spreadX = 0.02f, spreadY = 0.03f,
                swayAmp = 0.035f, swayFreq = 1.3f, twinkle = false, alphaMin = 0.25f, alphaMax = 0.65f,
                touchMode = "repel",
            )
            "petals" -> IwallParticleSpec(
                preset = "petals", shape = "petal", count = 34,
                colors = listOf("#FFB7D5", "#FFD4E5", "#FF92B8"),
                sizeMin = 4f, sizeMax = 8.5f, speedX = 0.04f, speedY = 0.11f,
                spreadX = 0.03f, spreadY = 0.04f, swayAmp = 0.045f, swayFreq = 1.4f,
                spinSpeed = 58f, twinkle = false, alphaMin = 0.55f, alphaMax = 0.92f,
                touchMode = "repel",
            )
            "leaves" -> IwallParticleSpec(
                preset = "leaves", shape = "petal", count = 26,
                colors = listOf("#E87A35", "#D14933", "#F4B942"),
                sizeMin = 5f, sizeMax = 11f, speedX = 0.05f, speedY = 0.12f,
                swayAmp = 0.055f, swayFreq = 1.2f, spinSpeed = 75f, twinkle = false,
                alphaMin = 0.6f, alphaMax = 0.95f, touchMode = "repel",
            )
            "confetti" -> IwallParticleSpec(
                preset = "confetti", shape = "ellipse", count = 48,
                colors = listOf("#FF5F7E", "#FFD93D", "#6BCB77", "#4D96FF", "#C77DFF"),
                sizeMin = 3f, sizeMax = 7f, speedY = 0.16f, spreadX = 0.05f, spreadY = 0.08f,
                swayAmp = 0.04f, swayFreq = 2.0f, spinSpeed = 140f, twinkle = false,
                alphaMin = 0.7f, alphaMax = 1.0f,
            )
            "bokeh" -> IwallParticleSpec(
                preset = "bokeh", shape = "circle", count = 18,
                colors = listOf("#FFD89B", "#FF9CEE", "#9CEBFF", "#FFF4C2"),
                sizeMin = 18f, sizeMax = 48f, speedY = -0.012f, spreadX = 0.012f, spreadY = 0.012f,
                swayAmp = 0.02f, swayFreq = 0.45f, twinkle = true, alphaMin = 0.05f, alphaMax = 0.18f,
            )
            else -> IwallParticleSpec()
        }
    }
}

data class IwallEffectSpec(
    /** light_cone|radial_glow|god_rays|aurora|clouds|lightning|ripples|waves|lens_flare|vignette|film_grain|scanlines|wipeable_fog|color_wash|starfield|fire|matrix */
    val type: String = "radial_glow",
    val colors: List<String> = listOf("#FFD676", "#FFB248"),
    val intensity: Float = 0.65f,
    val speed: Float = 1f,
    val count: Int = 5,
    val radius: Float = 0.45f,
    val spreadLeft: Float = 0.15f,
    val spreadRight: Float = 0.85f,
    val bottomY: Float = 0.85f,
    val frequency: Float = 1f,
    val amplitude: Float = 0.06f,
    val angle: Float = 0f,
    val seed: Int = 11,
    val charset: String = "01アイウエオカキクケコ∑∆Ω",
    val refogSeconds: Float = 18f,
    val reactToTouch: Boolean = true,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("type", type)
        put("colors", JSONArray(colors))
        put("intensity", intensity.toDouble())
        put("speed", speed.toDouble())
        put("count", count)
        put("radius", radius.toDouble())
        put("spreadLeft", spreadLeft.toDouble())
        put("spreadRight", spreadRight.toDouble())
        put("bottomY", bottomY.toDouble())
        put("frequency", frequency.toDouble())
        put("amplitude", amplitude.toDouble())
        put("angle", angle.toDouble())
        put("seed", seed)
        if (type == "matrix") put("charset", charset)
        if (type == "wipeable_fog") put("refogSeconds", refogSeconds.toDouble())
        put("reactToTouch", reactToTouch)
    }

    companion object {
        fun fromJson(obj: JSONObject?): IwallEffectSpec {
            if (obj == null) return IwallEffectSpec()
            val arr = obj.optJSONArray("colors")
            val single = obj.optString("color", "")
            val colors = buildList {
                if (arr != null && arr.length() > 0) {
                    for (i in 0 until arr.length()) {
                        add(normalizeHexColor(arr.optString(i), "#FFFFFF"))
                    }
                } else if (single.isNotBlank()) {
                    add(normalizeHexColor(single, "#FFFFFF"))
                } else {
                    add("#FFD676")
                    add("#FFB248")
                }
            }
            return IwallEffectSpec(
                type = obj.optString("type", "radial_glow").lowercase(Locale.ROOT),
                colors = colors,
                intensity = obj.optDouble("intensity", 0.65).toFloat().coerceIn(0f, 1.5f),
                speed = obj.optDouble("speed", 1.0).toFloat().coerceIn(0f, 8f),
                count = obj.optInt("count", 5).coerceIn(1, 200),
                radius = obj.optDouble("radius", 0.45).toFloat().coerceIn(0.02f, 2.5f),
                spreadLeft = obj.optDouble("spreadLeft", 0.15).toFloat(),
                spreadRight = obj.optDouble("spreadRight", 0.85).toFloat(),
                bottomY = obj.optDouble("bottomY", 0.85).toFloat(),
                frequency = obj.optDouble("frequency", 1.0).toFloat().coerceIn(0.05f, 12f),
                amplitude = obj.optDouble("amplitude", 0.06).toFloat(),
                angle = obj.optDouble("angle", 0.0).toFloat(),
                seed = obj.optInt("seed", 11),
                charset = obj.optString("charset", "01アイウエオカキクケコ∑∆Ω").ifEmpty { "01" },
                refogSeconds = obj.optDouble("refogSeconds", 18.0).toFloat().coerceIn(3f, 120f),
                reactToTouch = obj.optBoolean("reactToTouch", true),
            )
        }
    }
}

data class IwallShaderSpec(
    val source: String? = null,
    val src: String? = null,
    val fallbackColor: String = "#0B1638",
    val fallbackColor2: String = "#2A1F5C",
    val colors: List<String> = emptyList(),
    val uniforms: Map<String, Float> = emptyMap(),
) {
    fun toJson(): JSONObject = JSONObject().apply {
        if (!source.isNullOrBlank()) put("source", source)
        if (!src.isNullOrBlank()) put("src", src)
        put("fallbackColor", fallbackColor)
        put("fallbackColor2", fallbackColor2)
        if (colors.isNotEmpty()) put("colors", JSONArray(colors))
        if (uniforms.isNotEmpty()) {
            put("uniforms", JSONObject().apply {
                uniforms.forEach { (k, v) -> put(k, v.toDouble()) }
            })
        }
    }

    companion object {
        fun fromJson(obj: JSONObject?): IwallShaderSpec {
            if (obj == null) return IwallShaderSpec()
            val cArr = obj.optJSONArray("colors")
            val colors = buildList {
                if (cArr != null) {
                    for (i in 0 until cArr.length()) {
                        add(normalizeHexColor(cArr.optString(i), "#FFFFFF"))
                    }
                }
            }
            val uObj = obj.optJSONObject("uniforms")
            val uniforms = buildMap {
                if (uObj != null) {
                    val keys = uObj.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        put(k, uObj.optDouble(k, 0.0).toFloat())
                    }
                }
            }
            return IwallShaderSpec(
                source = obj.optString("source", "").ifBlank { null },
                src = sanitizeRelativePath(obj.optString("src", "")).ifEmpty { null },
                fallbackColor = normalizeHexColor(obj.optString("fallbackColor", "#0B1638"), "#0B1638"),
                fallbackColor2 = normalizeHexColor(obj.optString("fallbackColor2", "#2A1F5C"), "#2A1F5C"),
                colors = colors,
                uniforms = uniforms,
            )
        }
    }
}

data class IwallShapeSpec(
    /** circle|oval|rect|roundRect|line|arc|polygon|star|path */
    val kind: String = "circle",
    val pathData: String? = null,
    val fillColor: String? = "#FFD676",
    val strokeColor: String? = null,
    val strokeWidthDp: Float = 2f,
    val cornerRadius: Float = 0.04f,
    val points: Int = 5,
    val innerRatio: Float = 0.45f,
    val startAngle: Float = 0f,
    val sweepAngle: Float = 270f,
    val dashLengthDp: Float = 0f,
    val dashGapDp: Float = 0f,
    val glowRadiusDp: Float = 0f,
    val gradient: IwallGradientSpec? = null,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("kind", kind)
        if (!pathData.isNullOrBlank()) put("pathData", pathData)
        if (!fillColor.isNullOrBlank()) put("fillColor", fillColor)
        if (!strokeColor.isNullOrBlank()) put("strokeColor", strokeColor)
        put("strokeWidthDp", strokeWidthDp.toDouble())
        put("cornerRadius", cornerRadius.toDouble())
        put("points", points)
        put("innerRatio", innerRatio.toDouble())
        put("startAngle", startAngle.toDouble())
        put("sweepAngle", sweepAngle.toDouble())
        if (dashLengthDp > 0f) put("dashLengthDp", dashLengthDp.toDouble())
        if (dashGapDp > 0f) put("dashGapDp", dashGapDp.toDouble())
        if (glowRadiusDp > 0f) put("glowRadiusDp", glowRadiusDp.toDouble())
        if (gradient != null) put("gradient", gradient.toJson())
    }

    companion object {
        fun fromJson(obj: JSONObject?): IwallShapeSpec {
            if (obj == null) return IwallShapeSpec()
            val gradObj = obj.optJSONObject("gradient")
            val fillRaw = if (obj.has("fillColor") && obj.isNull("fillColor")) null
            else obj.optString("fillColor", if (gradObj != null) "" else "#FFD676").ifBlank { null }
            return IwallShapeSpec(
                kind = obj.optString("kind", "circle").lowercase(Locale.ROOT),
                pathData = obj.optString("pathData", "").ifBlank { null },
                fillColor = fillRaw?.let { normalizeHexColor(it, "#FFD676") },
                strokeColor = obj.optString("strokeColor", "").ifBlank { null }
                    ?.let { normalizeHexColor(it, "#FFFFFF") },
                strokeWidthDp = obj.optDouble("strokeWidthDp", 2.0).toFloat().coerceIn(0f, 40f),
                cornerRadius = obj.optDouble("cornerRadius", 0.04).toFloat().coerceIn(0f, 0.5f),
                points = obj.optInt("points", 5).coerceIn(3, 24),
                innerRatio = obj.optDouble("innerRatio", 0.45).toFloat().coerceIn(0.1f, 0.95f),
                startAngle = obj.optDouble("startAngle", 0.0).toFloat(),
                sweepAngle = obj.optDouble("sweepAngle", 270.0).toFloat(),
                dashLengthDp = obj.optDouble("dashLengthDp", 0.0).toFloat().coerceAtLeast(0f),
                dashGapDp = obj.optDouble("dashGapDp", 0.0).toFloat().coerceAtLeast(0f),
                glowRadiusDp = obj.optDouble("glowRadiusDp", 0.0).toFloat().coerceIn(0f, 48f),
                gradient = gradObj?.let { IwallGradientSpec.fromJson(it) },
            )
        }
    }
}

data class IwallTextSpec(
    val text: String = "{time}",
    val font: String? = null, // bundled .ttf / .otf relative path
    val sizeFraction: Float = 0.06f,
    val color: String = "#FFFFFF",
    val colorBottom: String? = null,
    val strokeColor: String? = null,
    val strokeWidthDp: Float = 0f,
    val shadowColor: String = "#66000000",
    val shadowRadiusDp: Float = 0f,
    val align: String = "center", // left|center|right
    val bold: Boolean = false,
    val letterSpacing: Float = 0.02f,
    val uppercase: Boolean = false,
    val clockStyle: String? = null, // classic|stacked|minimal|analog
    val showSeconds: Boolean = true,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("text", text)
        if (!font.isNullOrBlank()) put("font", font)
        put("sizeFraction", sizeFraction.toDouble())
        put("color", color)
        if (!colorBottom.isNullOrBlank()) put("colorBottom", colorBottom)
        if (!strokeColor.isNullOrBlank()) put("strokeColor", strokeColor)
        if (strokeWidthDp > 0f) put("strokeWidthDp", strokeWidthDp.toDouble())
        put("shadowColor", shadowColor)
        if (shadowRadiusDp > 0f) put("shadowRadiusDp", shadowRadiusDp.toDouble())
        put("align", align)
        put("bold", bold)
        put("letterSpacing", letterSpacing.toDouble())
        put("uppercase", uppercase)
        if (!clockStyle.isNullOrBlank()) put("clockStyle", clockStyle)
        put("showSeconds", showSeconds)
    }

    companion object {
        fun fromJson(obj: JSONObject?): IwallTextSpec {
            if (obj == null) return IwallTextSpec()
            return IwallTextSpec(
                text = obj.optString("text", "{time}"),
                font = sanitizeRelativePath(obj.optString("font", "")).ifEmpty { null },
                sizeFraction = obj.optDouble("sizeFraction", 0.06).toFloat().coerceIn(0.012f, 0.45f),
                color = normalizeHexColor(obj.optString("color", "#FFFFFF"), "#FFFFFF"),
                colorBottom = obj.optString("colorBottom", "").ifBlank { null }
                    ?.let { normalizeHexColor(it, "#FFFFFF") },
                strokeColor = obj.optString("strokeColor", "").ifBlank { null }
                    ?.let { normalizeHexColor(it, "#000000") },
                strokeWidthDp = obj.optDouble("strokeWidthDp", 0.0).toFloat().coerceIn(0f, 16f),
                shadowColor = normalizeHexColor(obj.optString("shadowColor", "#66000000"), "#66000000"),
                shadowRadiusDp = obj.optDouble("shadowRadiusDp", 0.0).toFloat().coerceIn(0f, 24f),
                align = obj.optString("align", "center").lowercase(Locale.ROOT),
                bold = obj.optBoolean("bold", false),
                letterSpacing = obj.optDouble("letterSpacing", 0.02).toFloat().coerceIn(-0.15f, 0.8f),
                uppercase = obj.optBoolean("uppercase", false),
                clockStyle = obj.optString("clockStyle", "").ifBlank { null }?.lowercase(Locale.ROOT),
                showSeconds = obj.optBoolean("showSeconds", true),
            )
        }
    }
}

data class IwallSpriteSpec(
    val cols: Int = 1,
    val rows: Int = 1,
    val frameCount: Int = 1,
    val fps: Float = 12f,
    val loop: String = "loop", // loop|pingpong|once
    val startFrame: Int = 0,
    val frames: List<String> = emptyList(),
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("cols", cols)
        put("rows", rows)
        put("frameCount", frameCount)
        put("fps", fps.toDouble())
        put("loop", loop)
        if (startFrame != 0) put("startFrame", startFrame)
        if (frames.isNotEmpty()) put("frames", JSONArray(frames))
    }

    companion object {
        fun fromJson(obj: JSONObject?): IwallSpriteSpec {
            if (obj == null) return IwallSpriteSpec()
            val fArr = obj.optJSONArray("frames")
            val frames = buildList {
                if (fArr != null) {
                    for (i in 0 until fArr.length()) {
                        val cleaned = sanitizeRelativePath(fArr.optString(i))
                        if (cleaned.isNotEmpty()) add(cleaned)
                    }
                }
            }
            val cols = obj.optInt("cols", 1).coerceIn(1, 64)
            val rows = obj.optInt("rows", 1).coerceIn(1, 64)
            val defaultCount = if (frames.isNotEmpty()) frames.size else cols * rows
            return IwallSpriteSpec(
                cols = cols,
                rows = rows,
                frameCount = obj.optInt("frameCount", defaultCount).coerceIn(1, 512),
                fps = obj.optDouble("fps", 12.0).toFloat().coerceIn(0.5f, 60f),
                loop = obj.optString("loop", "loop").lowercase(Locale.ROOT),
                startFrame = obj.optInt("startFrame", 0).coerceAtLeast(0),
                frames = frames,
            )
        }
    }
}

/**
 * Universal layer node in an `.iwall` v2 scene graph.
 * Supports images, animated GIF/WebP, sprite sheets, frame sequences, gradients, vector/SVG shapes,
 * dynamic text & custom TTF/OTF fonts, clocks (digital & analog), multi-emitter particles,
 * procedural effects, GPU AGSL shaders, and recursive groups!
 */
data class IwallLayerSpec(
    val id: String,
    /** image|animated_image|spritesheet|frame_sequence|gradient|shape|text|clock|particles|effect|agsl_shader|group */
    val type: String = "image",
    val src: String? = null,
    val mask: String? = null,
    val zIndex: Int = 0,
    val fit: String = "cover", // cover|contain|stretch|tile|exact
    val blendMode: String = "normal", // normal|add|screen|multiply|overlay|darken|lighten|soft_light|hard_light|color_dodge|color_burn
    val x: Float = 0.5f,
    val y: Float = 0.5f,
    val width: Float = 1f,
    val height: Float = 1f,
    val anchorX: Float = 0.5f,
    val anchorY: Float = 0.5f,
    val scaleX: Float = 1f,
    val scaleY: Float = 1f,
    val rotation: Float = 0f,
    val opacity: Float = 1f,
    val parallaxX: Float = 0f,
    val parallaxY: Float = 0f,
    val scrollFactor: Float = 0f,
    val tint: String? = null,
    val brightness: Float = 1f,
    val contrast: Float = 1f,
    val saturation: Float = 1f,
    val whenExpr: String? = null,
    val fadeDuration: Float = 0.35f,
    val respectLamp: Boolean = false,
    val animations: List<IwallAnimationSpec> = emptyList(),
    val sprite: IwallSpriteSpec? = null,
    val gradient: IwallGradientSpec? = null,
    val shape: IwallShapeSpec? = null,
    val text: IwallTextSpec? = null,
    val particles: IwallParticleSpec? = null,
    val effect: IwallEffectSpec? = null,
    val shader: IwallShaderSpec? = null,
    val children: List<IwallLayerSpec> = emptyList(),
) {
    val compiledWhen: IwallCompiledExpr? = IwallCompiledExpr.compile(whenExpr)

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("type", type)
        if (!src.isNullOrBlank()) put("src", src)
        if (!mask.isNullOrBlank()) put("mask", mask)
        put("zIndex", zIndex)
        if (fit != "cover") put("fit", fit)
        if (blendMode != "normal") put("blendMode", blendMode)
        put("x", x.toDouble())
        put("y", y.toDouble())
        put("width", width.toDouble())
        put("height", height.toDouble())
        if (anchorX != 0.5f) put("anchorX", anchorX.toDouble())
        if (anchorY != 0.5f) put("anchorY", anchorY.toDouble())
        if (scaleX != 1f) put("scaleX", scaleX.toDouble())
        if (scaleY != 1f) put("scaleY", scaleY.toDouble())
        if (rotation != 0f) put("rotation", rotation.toDouble())
        if (opacity != 1f) put("opacity", opacity.toDouble())
        if (parallaxX != 0f) put("parallaxX", parallaxX.toDouble())
        if (parallaxY != 0f) put("parallaxY", parallaxY.toDouble())
        if (scrollFactor != 0f) put("scrollFactor", scrollFactor.toDouble())
        if (!tint.isNullOrBlank()) put("tint", tint)
        if (brightness != 1f) put("brightness", brightness.toDouble())
        if (contrast != 1f) put("contrast", contrast.toDouble())
        if (saturation != 1f) put("saturation", saturation.toDouble())
        if (!whenExpr.isNullOrBlank()) put("when", whenExpr)
        if (fadeDuration != 0.35f) put("fadeDuration", fadeDuration.toDouble())
        if (respectLamp) put("respectLamp", true)
        if (animations.isNotEmpty()) {
            put("animations", JSONArray().apply { animations.forEach { put(it.toJson()) } })
        }
        sprite?.let { put("sprite", it.toJson()) }
        gradient?.let { put("gradient", it.toJson()) }
        shape?.let { put("shape", it.toJson()) }
        text?.let { put("text", it.toJson()) }
        particles?.let { put("particles", it.toJson()) }
        effect?.let { put("effect", it.toJson()) }
        shader?.let { put("shader", it.toJson()) }
        if (children.isNotEmpty()) {
            put("children", JSONArray().apply { children.forEach { put(it.toJson()) } })
        }
    }

    fun collectAssetPaths(out: MutableSet<String>) {
        src?.takeIf { it.isNotBlank() }?.let(out::add)
        mask?.takeIf { it.isNotBlank() }?.let(out::add)
        sprite?.frames?.forEach { if (it.isNotBlank()) out.add(it) }
        text?.font?.takeIf { it.isNotBlank() }?.let(out::add)
        particles?.src?.takeIf { it.isNotBlank() }?.let(out::add)
        shader?.src?.takeIf { it.isNotBlank() }?.let(out::add)
        children.forEach { it.collectAssetPaths(out) }
    }

    companion object {
        fun fromJson(obj: JSONObject, fallbackIdx: Int = 0): IwallLayerSpec {
            val id = obj.optString("id", "layer_$fallbackIdx").ifBlank { "layer_$fallbackIdx" }
            val animArr = obj.optJSONArray("animations")
            val animations = buildList {
                if (animArr != null) {
                    for (i in 0 until animArr.length()) {
                        animArr.optJSONObject(i)?.let { add(IwallAnimationSpec.fromJson(it)) }
                    }
                }
            }
            val childArr = obj.optJSONArray("children")
            val children = buildList {
                if (childArr != null) {
                    for (i in 0 until childArr.length()) {
                        childArr.optJSONObject(i)?.let { add(fromJson(it, i)) }
                    }
                }
            }
            val scaleUniform = obj.optDouble("scale", 1.0).toFloat()
            val parallaxUniform = obj.optDouble("parallax", 0.0).toFloat()
            val rawType = obj.optString("type", "image").lowercase(Locale.ROOT)
            return IwallLayerSpec(
                id = id,
                type = rawType,
                src = sanitizeRelativePath(obj.optString("src", "")).ifEmpty { null },
                mask = sanitizeRelativePath(obj.optString("mask", "")).ifEmpty { null },
                zIndex = obj.optInt("zIndex", fallbackIdx),
                fit = obj.optString("fit", "cover").lowercase(Locale.ROOT),
                blendMode = obj.optString("blendMode", "normal").lowercase(Locale.ROOT),
                x = obj.optDouble("x", 0.5).toFloat(),
                y = obj.optDouble("y", 0.5).toFloat(),
                width = obj.optDouble("width", 1.0).toFloat().coerceAtLeast(0.01f),
                height = obj.optDouble("height", 1.0).toFloat().coerceAtLeast(0.01f),
                anchorX = obj.optDouble("anchorX", 0.5).toFloat(),
                anchorY = obj.optDouble("anchorY", 0.5).toFloat(),
                scaleX = obj.optDouble("scaleX", scaleUniform.toDouble()).toFloat(),
                scaleY = obj.optDouble("scaleY", scaleUniform.toDouble()).toFloat(),
                rotation = obj.optDouble("rotation", 0.0).toFloat(),
                opacity = obj.optDouble("opacity", 1.0).toFloat().coerceIn(0f, 1f),
                parallaxX = obj.optDouble("parallaxX", parallaxUniform.toDouble()).toFloat(),
                parallaxY = obj.optDouble("parallaxY", (parallaxUniform * 0.72f).toDouble()).toFloat(),
                scrollFactor = obj.optDouble("scrollFactor", 0.0).toFloat(),
                tint = obj.optString("tint", "").ifBlank { null }?.let { normalizeHexColor(it, "#FFFFFF") },
                brightness = obj.optDouble("brightness", 1.0).toFloat().coerceIn(0f, 3f),
                contrast = obj.optDouble("contrast", 1.0).toFloat().coerceIn(0f, 3f),
                saturation = obj.optDouble("saturation", 1.0).toFloat().coerceIn(0f, 3f),
                whenExpr = obj.optString("when", "").ifBlank { null },
                fadeDuration = obj.optDouble("fadeDuration", 0.35).toFloat().coerceIn(0f, 5f),
                respectLamp = obj.optBoolean("respectLamp", false),
                animations = animations,
                sprite = obj.optJSONObject("sprite")?.let { IwallSpriteSpec.fromJson(it) },
                gradient = obj.optJSONObject("gradient")?.let { IwallGradientSpec.fromJson(it) },
                shape = obj.optJSONObject("shape")?.let { IwallShapeSpec.fromJson(it) },
                text = obj.optJSONObject("text")?.let { IwallTextSpec.fromJson(it) },
                particles = obj.optJSONObject("particles")?.let { IwallParticleSpec.fromJson(it) },
                effect = obj.optJSONObject("effect")?.let { IwallEffectSpec.fromJson(it) },
                shader = obj.optJSONObject("shader")?.let { IwallShaderSpec.fromJson(it) },
                children = children,
            )
        }
    }
}

data class IwallActionSpec(
    /** toggle_var|set_var|cycle_var|increment_var|toggle_lamp|spawn_ripple|spawn_burst|play_sound|haptic|reset_vars */
    val type: String = "toggle_lamp",
    val target: String = "",
    val value: String? = null,
    val values: List<String> = emptyList(),
    val amount: Float = 1f,
    val min: Float = 0f,
    val max: Float = 100f,
    val wrap: Boolean = true,
    val color: String = "#FFD676",
    val count: Int = 18,
    val sound: String? = null,
    val haptic: String = "light",
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("type", type)
        if (target.isNotEmpty()) put("target", target)
        if (value != null) put("value", value)
        if (values.isNotEmpty()) put("values", JSONArray(values))
        if (type == "increment_var") {
            put("amount", amount.toDouble())
            put("min", min.toDouble())
            put("max", max.toDouble())
            put("wrap", wrap)
        }
        if (type == "spawn_ripple" || type == "spawn_burst") {
            put("color", color)
            put("count", count)
        }
        if (!sound.isNullOrBlank()) put("sound", sound)
        if (type == "haptic") put("haptic", haptic)
    }

    companion object {
        fun fromJson(obj: JSONObject): IwallActionSpec {
            val vArr = obj.optJSONArray("values")
            val values = buildList {
                if (vArr != null) {
                    for (i in 0 until vArr.length()) {
                        add(vArr.optString(i))
                    }
                }
            }
            return IwallActionSpec(
                type = obj.optString("type", "toggle_lamp").lowercase(Locale.ROOT),
                target = obj.optString("target", ""),
                value = if (obj.has("value") && !obj.isNull("value")) obj.opt("value")?.toString() else null,
                values = values,
                amount = obj.optDouble("amount", 1.0).toFloat(),
                min = obj.optDouble("min", 0.0).toFloat(),
                max = obj.optDouble("max", 100.0).toFloat(),
                wrap = obj.optBoolean("wrap", true),
                color = normalizeHexColor(obj.optString("color", "#FFD676"), "#FFD676"),
                count = obj.optInt("count", 18).coerceIn(4, 80),
                sound = sanitizeRelativePath(obj.optString("sound", "")).ifEmpty { null },
                haptic = obj.optString("haptic", "light").lowercase(Locale.ROOT),
            )
        }
    }
}

data class IwallInteractionRule(
    val id: String = "",
    /** tap|double_tap|long_press|swipe_left|swipe_right|swipe_up|swipe_down|shake|unlock|wake|charging_start|charging_end|touch_anywhere */
    val trigger: String = "tap",
    /** Optional hit rect normalized 0..1 */
    val hitBox: IwallNormRect? = null,
    /** Optional hit circle normalized (cx, cy, r) */
    val circleX: Float? = null,
    val circleY: Float? = null,
    val circleR: Float? = null,
    val layerId: String? = null,
    val whenExpr: String? = null,
    val actions: List<IwallActionSpec> = emptyList(),
) {
    val compiledWhen: IwallCompiledExpr? = IwallCompiledExpr.compile(whenExpr)

    fun toJson(): JSONObject = JSONObject().apply {
        if (id.isNotEmpty()) put("id", id)
        put("trigger", trigger)
        hitBox?.let { put("hitBox", it.toJson()) }
        if (circleX != null && circleY != null && circleR != null) {
            put("hitCircle", JSONObject().apply {
                put("x", circleX.toDouble())
                put("y", circleY.toDouble())
                put("r", circleR.toDouble())
            })
        }
        if (!layerId.isNullOrBlank()) put("layerId", layerId)
        if (!whenExpr.isNullOrBlank()) put("when", whenExpr)
        put("actions", JSONArray().apply { actions.forEach { put(it.toJson()) } })
    }

    companion object {
        fun fromJson(obj: JSONObject, idx: Int = 0): IwallInteractionRule {
            val circle = obj.optJSONObject("hitCircle")
            val actsArr = obj.optJSONArray("actions")
            val actions = buildList {
                if (actsArr != null) {
                    for (i in 0 until actsArr.length()) {
                        actsArr.optJSONObject(i)?.let { add(IwallActionSpec.fromJson(it)) }
                    }
                }
            }
            return IwallInteractionRule(
                id = obj.optString("id", "rule_$idx"),
                trigger = obj.optString("trigger", "tap").lowercase(Locale.ROOT),
                hitBox = obj.optJSONObject("hitBox")?.let { IwallNormRect.fromJson(it, IwallNormRect()) },
                circleX = circle?.optDouble("x", 0.5)?.toFloat(),
                circleY = circle?.optDouble("y", 0.5)?.toFloat(),
                circleR = circle?.optDouble("r", 0.12)?.toFloat(),
                layerId = obj.optString("layerId", "").ifBlank { null },
                whenExpr = obj.optString("when", "").ifBlank { null },
                actions = actions,
            )
        }
    }
}

fun applyIwallBlendMode(paint: Paint, mode: String) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        paint.xfermode = null
        paint.blendMode = when (mode.lowercase(Locale.ROOT)) {
            "add", "plus" -> BlendMode.PLUS
            "screen" -> BlendMode.SCREEN
            "multiply" -> BlendMode.MULTIPLY
            "overlay" -> BlendMode.OVERLAY
            "darken" -> BlendMode.DARKEN
            "lighten" -> BlendMode.LIGHTEN
            "soft_light", "softlight" -> BlendMode.SOFT_LIGHT
            "hard_light", "hardlight" -> BlendMode.HARD_LIGHT
            "color_dodge", "dodge" -> BlendMode.COLOR_DODGE
            "color_burn", "burn" -> BlendMode.COLOR_BURN
            "src_in" -> BlendMode.SRC_IN
            "dst_in" -> BlendMode.DST_IN
            else -> null
        }
    } else {
        paint.xfermode = when (mode.lowercase(Locale.ROOT)) {
            "add", "plus" -> PorterDuffXfermode(PorterDuff.Mode.ADD)
            "screen" -> PorterDuffXfermode(PorterDuff.Mode.SCREEN)
            "multiply" -> PorterDuffXfermode(PorterDuff.Mode.MULTIPLY)
            "overlay" -> PorterDuffXfermode(PorterDuff.Mode.OVERLAY)
            "darken" -> PorterDuffXfermode(PorterDuff.Mode.DARKEN)
            "lighten" -> PorterDuffXfermode(PorterDuff.Mode.LIGHTEN)
            "src_in" -> PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
            "dst_in" -> PorterDuffXfermode(PorterDuff.Mode.DST_IN)
            else -> null
        }
    }
}

fun clearIwallBlendMode(paint: Paint) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        paint.blendMode = null
    }
    paint.xfermode = null
}

fun parseHexColorSafe(hex: String?, fallback: Int = Color.WHITE): Int {
    if (hex.isNullOrBlank()) return fallback
    return try {
        Color.parseColor(hex.trim())
    } catch (_: IllegalArgumentException) {
        fallback
    }
}
