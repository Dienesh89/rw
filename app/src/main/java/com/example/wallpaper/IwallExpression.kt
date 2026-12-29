package com.example.wallpaper

import android.graphics.Color
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.round
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * Live runtime inputs exposed to `.iwall` v2 expressions, conditions, bindings, and shaders.
 */
data class IwallRuntimeContext(
    var timeSeconds: Float = 0f,
    var dtSeconds: Float = 0.016f,
    var width: Float = 1080f,
    var height: Float = 2400f,
    var parallaxX: Float = 0f,
    var parallaxY: Float = 0f,
    var shakeEnergy: Float = 0f,
    var scrollPage: Float = 0f,
    var unlockZoom: Float = 0f,
    var touchX: Float = 0.5f,
    var touchY: Float = 0.5f,
    var touchDown: Float = 0f,
    var touchVelX: Float = 0f,
    var touchVelY: Float = 0f,
    var battery: Float = 100f,
    var isCharging: Boolean = false,
    var hour: Float = 12f,
    var minute: Float = 0f,
    var second: Float = 0f,
    var dayFrac: Float = 0.5f,
    var isNight: Boolean = false,
    var isDawn: Boolean = false,
    var isDusk: Boolean = false,
    var isDay: Boolean = true,
    var isRaining: Boolean = false,
    var isSnowing: Boolean = false,
    var isThunderstorm: Boolean = false,
    var isFoggy: Boolean = false,
    var isCloudy: Boolean = false,
    var tempC: Float = 20f,
    var cityName: String = "",
    var weatherText: String = "Clear",
    var lampOn: Boolean = true,
    var lampIntensity: Float = 1f,
    var fps: Float = 60f,
    val numberVars: MutableMap<String, Float> = HashMap(),
    val stringVars: MutableMap<String, String> = HashMap(),
) {
    fun resolveNumber(name: String): Float {
        return when (name) {
            "t", "time" -> timeSeconds
            "dt" -> dtSeconds
            "w", "width" -> width
            "h", "height" -> height
            "aspect" -> if (height > 0f) width / height else 0.5f
            "px", "parallaxX", "tiltX" -> parallaxX
            "py", "parallaxY", "tiltY" -> parallaxY
            "shake", "shakeEnergy" -> shakeEnergy
            "scroll", "scrollPage", "page" -> scrollPage
            "unlock", "unlockZoom" -> unlockZoom
            "tx", "touchX" -> touchX
            "ty", "touchY" -> touchY
            "touchDown", "touchActive" -> touchDown
            "tvx", "touchVelX" -> touchVelX
            "tvy", "touchVelY" -> touchVelY
            "battery", "bat" -> battery
            "charging", "isCharging" -> if (isCharging) 1f else 0f
            "hour" -> hour
            "minute", "min" -> minute
            "second", "sec" -> second
            "dayFrac" -> dayFrac
            "isNight", "night" -> if (isNight) 1f else 0f
            "isDawn", "dawn" -> if (isDawn) 1f else 0f
            "isDusk", "dusk" -> if (isDusk) 1f else 0f
            "isDay", "day" -> if (isDay) 1f else 0f
            "isRain", "isRaining", "rain" -> if (isRaining) 1f else 0f
            "isSnow", "isSnowing", "snow" -> if (isSnowing) 1f else 0f
            "isStorm", "isThunderstorm", "storm" -> if (isThunderstorm) 1f else 0f
            "isFog", "isFoggy", "fog" -> if (isFoggy) 1f else 0f
            "isCloudy", "cloudy" -> if (isCloudy) 1f else 0f
            "temp", "tempC" -> tempC
            "lamp", "lampOn" -> if (lampOn) 1f else 0f
            "lampIntensity" -> lampIntensity
            "fps" -> fps
            "pi", "PI" -> PI.toFloat()
            "tau", "TAU" -> (PI * 2.0).toFloat()
            "true" -> 1f
            "false" -> 0f
            else -> {
                val stripped = name.removePrefix("var.").removePrefix("state.")
                numberVars[stripped] ?: numberVars[name] ?: 0f
            }
        }
    }

    fun resolveString(name: String): String {
        val stripped = name.removePrefix("var.").removePrefix("state.")
        stringVars[stripped]?.let { return it }
        stringVars[name]?.let { return it }
        return when (name) {
            "city" -> cityName
            "weather" -> weatherText
            else -> numberVars[stripped]?.let { formatSmartNumber(it) } ?: ""
        }
    }

    companion object {
        private fun formatSmartNumber(v: Float): String {
            return if (abs(v - round(v)) < 0.001f) round(v).toInt().toString()
            else String.format(java.util.Locale.US, "%.2f", v)
        }
    }
}

/**
 * Sandboxed, compiled mathematical & boolean expression engine for `.iwall` v2.
 * Pure Kotlin AST evaluator — ZERO dynamic code execution, safe for lockscreen wallpapers.
 *
 * Supports:
 *  - Numbers, booleans (true/false), single/double-quoted strings (for == / !=)
 *  - Operators: + - * / % ^  < <= > >= == !=  && || !  ternary (cond ? a : b)
 *  - Functions: sin cos tan asin acos atan atan2 abs min max clamp lerp smoothstep
 *               floor ceil round sqrt pow exp log mod fract step noise sign rad deg
 *  - Live tokens: t, dt, px, py, tx, ty, touchDown, shake, scroll, unlock,
 *                 battery, charging, hour, minute, second, dayFrac,
 *                 isNight, isDawn, isDusk, isDay, isRain, isSnow, isStorm, isFog, isCloudy,
 *                 temp, lamp, lampIntensity, var.<name>, state.<name>, or bare <name>
 */
class IwallCompiledExpr private constructor(
    val source: String,
    private val node: Node,
) {
    fun evalNumber(ctx: IwallRuntimeContext, fallback: Float = 0f): Float {
        val raw = node.eval(ctx)
        val num = raw.asNumber()
        return if (num.isFinite()) num else fallback
    }

    fun evalBool(ctx: IwallRuntimeContext): Boolean = node.eval(ctx).asBool()

    private sealed class Value {
        data class Num(val v: Float) : Value()
        data class Str(val s: String) : Value()

        fun asNumber(): Float = when (this) {
            is Num -> v
            is Str -> s.toFloatOrNull() ?: if (s.equals("true", true)) 1f else 0f
        }

        fun asBool(): Boolean = when (this) {
            is Num -> abs(v) > 0.0001f
            is Str -> s.isNotEmpty() && !s.equals("false", true) && s != "0"
        }

        fun asString(): String = when (this) {
            is Num -> if (abs(v - round(v)) < 0.0001f) round(v).toInt().toString() else v.toString()
            is Str -> s
        }
    }

    private sealed interface Node {
        fun eval(ctx: IwallRuntimeContext): Value
    }

    private data class NumLit(val v: Float) : Node {
        private val boxed = Value.Num(v)
        override fun eval(ctx: IwallRuntimeContext): Value = boxed
    }

    private data class StrLit(val s: String) : Node {
        private val boxed = Value.Str(s)
        override fun eval(ctx: IwallRuntimeContext): Value = boxed
    }

    private data class VarRef(val name: String) : Node {
        override fun eval(ctx: IwallRuntimeContext): Value {
            val stripped = name.removePrefix("var.").removePrefix("state.")
            ctx.stringVars[stripped]?.let { return Value.Str(it) }
            if (name == "city" || name == "weather") return Value.Str(ctx.resolveString(name))
            return Value.Num(ctx.resolveNumber(name))
        }
    }

    private data class UnaryOp(val op: Char, val operand: Node) : Node {
        override fun eval(ctx: IwallRuntimeContext): Value {
            val r = operand.eval(ctx)
            return when (op) {
                '-' -> Value.Num(-r.asNumber())
                '+' -> Value.Num(r.asNumber())
                '!' -> Value.Num(if (r.asBool()) 0f else 1f)
                else -> r
            }
        }
    }

    private data class BinaryOp(val op: String, val left: Node, val right: Node) : Node {
        override fun eval(ctx: IwallRuntimeContext): Value {
            when (op) {
                "&&" -> return Value.Num(if (left.eval(ctx).asBool() && right.eval(ctx).asBool()) 1f else 0f)
                "||" -> return Value.Num(if (left.eval(ctx).asBool() || right.eval(ctx).asBool()) 1f else 0f)
            }
            val lv = left.eval(ctx)
            val rv = right.eval(ctx)
            if (op == "==" || op == "!=") {
                val eq = if (lv is Value.Str || rv is Value.Str) {
                    lv.asString().equals(rv.asString(), ignoreCase = true)
                } else {
                    abs(lv.asNumber() - rv.asNumber()) < 0.0005f
                }
                return Value.Num(if (if (op == "==") eq else !eq) 1f else 0f)
            }
            val a = lv.asNumber()
            val b = rv.asNumber()
            val res = when (op) {
                "+" -> a + b
                "-" -> a - b
                "*" -> a * b
                "/" -> if (abs(b) < 1e-6f) 0f else a / b
                "%" -> if (abs(b) < 1e-6f) 0f else a % b
                "^" -> a.pow(b)
                "<" -> if (a < b) 1f else 0f
                "<=" -> if (a <= b) 1f else 0f
                ">" -> if (a > b) 1f else 0f
                ">=" -> if (a >= b) 1f else 0f
                else -> 0f
            }
            return Value.Num(if (res.isFinite()) res else 0f)
        }
    }

    private data class TernaryOp(val cond: Node, val whenTrue: Node, val whenFalse: Node) : Node {
        override fun eval(ctx: IwallRuntimeContext): Value =
            if (cond.eval(ctx).asBool()) whenTrue.eval(ctx) else whenFalse.eval(ctx)
    }

    private data class FuncCall(val name: String, val args: List<Node>) : Node {
        override fun eval(ctx: IwallRuntimeContext): Value {
            fun a(i: Int, def: Float = 0f): Float = args.getOrNull(i)?.eval(ctx)?.asNumber() ?: def
            val res = when (name) {
                "sin" -> sin(a(0))
                "cos" -> cos(a(0))
                "tan" -> tan(a(0))
                "asin" -> asin(a(0).coerceIn(-1f, 1f))
                "acos" -> acos(a(0).coerceIn(-1f, 1f))
                "atan" -> atan(a(0))
                "atan2" -> atan2(a(0), a(1))
                "abs" -> abs(a(0))
                "floor" -> floor(a(0))
                "ceil" -> ceil(a(0))
                "round" -> round(a(0))
                "sqrt" -> sqrt(max(0f, a(0)))
                "exp" -> exp(a(0).coerceIn(-20f, 20f))
                "log", "ln" -> ln(max(1e-6f, a(0)))
                "sign" -> when {
                    a(0) > 0f -> 1f
                    a(0) < 0f -> -1f
                    else -> 0f
                }
                "rad" -> a(0) * (PI.toFloat() / 180f)
                "deg" -> a(0) * (180f / PI.toFloat())
                "fract" -> {
                    val v = a(0)
                    v - floor(v)
                }
                "min" -> min(a(0), a(1))
                "max" -> max(a(0), a(1))
                "pow" -> a(0).pow(a(1))
                "mod" -> {
                    val m = a(1, 1f)
                    if (abs(m) < 1e-6f) 0f else ((a(0) % m) + m) % m
                }
                "clamp" -> a(0).coerceIn(a(1, 0f), a(2, 1f))
                "lerp", "mix" -> a(0) + (a(1) - a(0)) * a(2)
                "step" -> if (a(1) < a(0)) 0f else 1f
                "smoothstep" -> {
                    val e0 = a(0)
                    val e1 = a(1, 1f)
                    val x = if (abs(e1 - e0) < 1e-6f) 0f else ((a(2) - e0) / (e1 - e0)).coerceIn(0f, 1f)
                    x * x * (3f - 2f * x)
                }
                "noise" -> valueNoise1D(a(0))
                "noise2" -> valueNoise2D(a(0), a(1))
                else -> a(0)
            }
            return Value.Num(if (res.isFinite()) res else 0f)
        }
    }

    companion object {
        private val CACHE = HashMap<String, IwallCompiledExpr>()

        fun compile(expr: String?): IwallCompiledExpr? {
            if (expr.isNullOrBlank()) return null
            val key = expr.trim()
            CACHE[key]?.let { return it }
            return try {
                val parser = Parser(key)
                val node = parser.parseExpression()
                val compiled = IwallCompiledExpr(key, node)
                if (CACHE.size < 512) {
                    CACHE[key] = compiled
                }
                compiled
            } catch (_: Throwable) {
                null
            }
        }

        private fun hash1(n: Float): Float {
            val s = sin(n * 127.1f + 311.7f) * 43758.545f
            return s - floor(s)
        }

        private fun valueNoise1D(x: Float): Float {
            val i = floor(x)
            val f = x - i
            val u = f * f * (3f - 2f * f)
            return hash1(i) * (1f - u) + hash1(i + 1f) * u
        }

        private fun valueNoise2D(x: Float, y: Float): Float {
            val ix = floor(x)
            val iy = floor(y)
            val fx = x - ix
            val fy = y - iy
            val ux = fx * fx * (3f - 2f * fx)
            val uy = fy * fy * (3f - 2f * fy)
            val a = hash1(ix + iy * 57f)
            val b = hash1(ix + 1f + iy * 57f)
            val c = hash1(ix + (iy + 1f) * 57f)
            val d = hash1(ix + 1f + (iy + 1f) * 57f)
            return (a * (1f - ux) + b * ux) * (1f - uy) + (c * (1f - ux) + d * ux) * uy
        }

        private class Parser(private val src: String) {
            private var pos = 0

            private fun skipWs() {
                while (pos < src.length && src[pos].isWhitespace()) pos++
            }

            private fun peek(): Char = if (pos < src.length) src[pos] else '\u0000'
            private fun match(s: String): Boolean {
                skipWs()
                if (src.startsWith(s, pos)) {
                    pos += s.length
                    return true
                }
                return false
            }

            fun parseExpression(): Node = parseTernary()

            private fun parseTernary(): Node {
                val cond = parseOr()
                return if (match("?")) {
                    val t = parseTernary()
                    if (!match(":")) throw IllegalArgumentException("Expected ':'")
                    val f = parseTernary()
                    TernaryOp(cond, t, f)
                } else {
                    cond
                }
            }

            private fun parseOr(): Node {
                var left = parseAnd()
                while (match("||") || match("or ")) {
                    left = BinaryOp("||", left, parseAnd())
                }
                return left
            }

            private fun parseAnd(): Node {
                var left = parseEquality()
                while (match("&&") || match("and ")) {
                    left = BinaryOp("&&", left, parseEquality())
                }
                return left
            }

            private fun parseEquality(): Node {
                var left = parseRelational()
                while (true) {
                    left = when {
                        match("==") -> BinaryOp("==", left, parseRelational())
                        match("!=") -> BinaryOp("!=", left, parseRelational())
                        else -> return left
                    }
                }
            }

            private fun parseRelational(): Node {
                var left = parseAddSub()
                while (true) {
                    left = when {
                        match("<=") -> BinaryOp("<=", left, parseAddSub())
                        match(">=") -> BinaryOp(">=", left, parseAddSub())
                        match("<") -> BinaryOp("<", left, parseAddSub())
                        match(">") -> BinaryOp(">", left, parseAddSub())
                        else -> return left
                    }
                }
            }

            private fun parseAddSub(): Node {
                var left = parseMulDiv()
                while (true) {
                    left = when {
                        match("+") -> BinaryOp("+", left, parseMulDiv())
                        match("-") -> BinaryOp("-", left, parseMulDiv())
                        else -> return left
                    }
                }
            }

            private fun parseMulDiv(): Node {
                var left = parsePow()
                while (true) {
                    left = when {
                        match("*") -> BinaryOp("*", left, parsePow())
                        match("/") -> BinaryOp("/", left, parsePow())
                        match("%") -> BinaryOp("%", left, parsePow())
                        else -> return left
                    }
                }
            }

            private fun parsePow(): Node {
                val base = parseUnary()
                return if (match("^")) BinaryOp("^", base, parsePow()) else base
            }

            private fun parseUnary(): Node {
                skipWs()
                return when {
                    match("!") -> UnaryOp('!', parseUnary())
                    match("-") -> UnaryOp('-', parseUnary())
                    match("+") -> UnaryOp('+', parseUnary())
                    else -> parsePrimary()
                }
            }

            private fun parsePrimary(): Node {
                skipWs()
                if (match("(")) {
                    val inner = parseExpression()
                    match(")")
                    return inner
                }
                val ch = peek()
                if (ch == '\'' || ch == '"') {
                    val quote = src[pos++]
                    val start = pos
                    while (pos < src.length && src[pos] != quote) pos++
                    val s = src.substring(start, pos)
                    if (pos < src.length) pos++
                    return StrLit(s)
                }
                if (ch.isDigit() || ch == '.') {
                    val start = pos
                    while (pos < src.length && (src[pos].isDigit() || src[pos] == '.')) pos++
                    val v = src.substring(start, pos).toFloatOrNull() ?: 0f
                    return NumLit(v)
                }
                if (ch.isLetter() || ch == '_') {
                    val start = pos
                    while (pos < src.length && (src[pos].isLetterOrDigit() || src[pos] == '_' || src[pos] == '.')) pos++
                    val ident = src.substring(start, pos)
                    skipWs()
                    if (match("(")) {
                        val args = ArrayList<Node>(3)
                        if (!match(")")) {
                            do {
                                args.add(parseExpression())
                            } while (match(","))
                            match(")")
                        }
                        return FuncCall(ident.lowercase(), args)
                    }
                    return VarRef(ident)
                }
                return NumLit(0f)
            }
        }
    }
}

/**
 * Rich easing curve library shared by keyframes, transitions, and triggers.
 */
object IwallEasing {
    fun apply(name: String, rawT: Float): Float {
        val t = rawT.coerceIn(0f, 1f)
        return when (name.lowercase()) {
            "linear" -> t
            "easein", "easeinquad" -> t * t
            "easeout", "easeoutquad" -> 1f - (1f - t) * (1f - t)
            "easeinout", "easeinoutquad" -> if (t < 0.5f) 2f * t * t else 1f - (-2f * t + 2f).pow(2) / 2f
            "easeincubic" -> t * t * t
            "easeoutcubic" -> 1f - (1f - t).pow(3)
            "easeinoutcubic" -> if (t < 0.5f) 4f * t * t * t else 1f - (-2f * t + 2f).pow(3) / 2f
            "easeoutquint" -> 1f - (1f - t).pow(5)
            "easeinsine" -> 1f - cos((t * PI.toFloat()) / 2f)
            "easeoutsine" -> sin((t * PI.toFloat()) / 2f)
            "easeinoutsine" -> -(cos(PI.toFloat() * t) - 1f) / 2f
            "easeoutback" -> {
                val c1 = 1.70158f
                val x = t - 1f
                1f + (c1 + 1f) * x * x * x + c1 * x * x
            }
            "easeinback" -> {
                val c1 = 1.70158f
                (c1 + 1f) * t * t * t - c1 * t * t
            }
            "easeoutelastic" -> when {
                t == 0f -> 0f
                t == 1f -> 1f
                else -> 2f.pow(-10f * t) * sin((t * 10f - 0.75f) * ((2f * PI.toFloat()) / 3f)) + 1f
            }
            "easeoutbounce" -> {
                val n1 = 7.5625f
                val d1 = 2.75f
                var x = t
                when {
                    x < 1f / d1 -> n1 * x * x
                    x < 2f / d1 -> { x -= 1.5f / d1; n1 * x * x + 0.75f }
                    x < 2.5f / d1 -> { x -= 2.25f / d1; n1 * x * x + 0.9375f }
                    else -> { x -= 2.625f / d1; n1 * x * x + 0.984375f }
                }
            }
            "step" -> if (t < 1f) 0f else 1f
            else -> t
        }
    }

    fun blendColor(c1: Int, c2: Int, t: Float): Int {
        val f = t.coerceIn(0f, 1f)
        return Color.argb(
            (Color.alpha(c1) + (Color.alpha(c2) - Color.alpha(c1)) * f).toInt(),
            (Color.red(c1) + (Color.red(c2) - Color.red(c1)) * f).toInt(),
            (Color.green(c1) + (Color.green(c2) - Color.green(c1)) * f).toInt(),
            (Color.blue(c1) + (Color.blue(c2) - Color.blue(c1)) * f).toInt(),
        )
    }

    fun applyAlpha(color: Int, alpha01: Float): Int {
        val a = (Color.alpha(color) * alpha01.coerceIn(0f, 1f)).toInt().coerceIn(0, 255)
        return Color.argb(a, Color.red(color), Color.green(color), Color.blue(color))
    }
}
