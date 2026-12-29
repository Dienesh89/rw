package com.example.wallpaper

import android.graphics.Color
import org.json.JSONObject
import java.io.File
import java.util.Locale

/**
 * Normalized rectangle using viewport coordinates in [0.0, 1.0].
 */
data class IwallNormRect(
    val x: Float = 0.40f,
    val y: Float = 0.31f,
    val w: Float = 0.55f,
    val h: Float = 0.28f,
) {
    fun contains(nx: Float, ny: Float): Boolean =
        nx in x..(x + w) && ny in y..(y + h)

    fun toJson(): JSONObject = JSONObject().apply {
        put("x", x.toDouble())
        put("y", y.toDouble())
        put("w", w.toDouble())
        put("h", h.toDouble())
    }

    companion object {
        fun fromJson(obj: JSONObject?, fallback: IwallNormRect): IwallNormRect {
            if (obj == null) return fallback
            val x = obj.optDouble("x", fallback.x.toDouble()).toFloat().coerceIn(0f, 1f)
            val y = obj.optDouble("y", fallback.y.toDouble()).toFloat().coerceIn(0f, 1f)
            val w = obj.optDouble("w", fallback.w.toDouble()).toFloat().coerceIn(0.02f, 1f)
            val h = obj.optDouble("h", fallback.h.toDouble()).toFloat().coerceIn(0.02f, 1f)
            return IwallNormRect(x = x, y = y, w = w, h = h)
        }
    }
}

data class IwallNormPoint(
    val x: Float = 0.65f,
    val y: Float = 0.482f,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("x", x.toDouble())
        put("y", y.toDouble())
    }

    companion object {
        fun fromJson(obj: JSONObject?, fallback: IwallNormPoint): IwallNormPoint {
            if (obj == null) return fallback
            return IwallNormPoint(
                x = obj.optDouble("x", fallback.x.toDouble()).toFloat().coerceIn(0f, 1f),
                y = obj.optDouble("y", fallback.y.toDouble()).toFloat().coerceIn(0f, 1f),
            )
        }
    }
}

data class IwallLayers(
    val background: String = "bg.png",
    val foregroundOn: String? = null,
    val foregroundOff: String? = null,
    val foregroundMask: String? = null,
    val thumbnail: String? = null,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("background", background)
        if (!foregroundOn.isNullOrBlank()) put("foregroundOn", foregroundOn)
        if (!foregroundOff.isNullOrBlank()) put("foregroundOff", foregroundOff)
        if (!foregroundMask.isNullOrBlank()) put("foregroundMask", foregroundMask)
        if (!thumbnail.isNullOrBlank()) put("thumbnail", thumbnail)
    }

    companion object {
        fun fromJson(obj: JSONObject): IwallLayers {
            val bg = sanitizeAssetName(obj.optString("background", ""))
            require(bg.isNotEmpty()) { "manifest.json is missing layers.background" }
            return IwallLayers(
                background = bg,
                foregroundOn = sanitizeAssetName(obj.optString("foregroundOn", "")).ifEmpty { null },
                foregroundOff = sanitizeAssetName(obj.optString("foregroundOff", "")).ifEmpty { null },
                foregroundMask = sanitizeAssetName(obj.optString("foregroundMask", "")).ifEmpty { null },
                thumbnail = sanitizeAssetName(obj.optString("thumbnail", "")).ifEmpty { null },
            )
        }
    }
}

data class IwallInteraction(
    val lampHitBox: IwallNormRect = IwallNormRect(0.40f, 0.31f, 0.55f, 0.28f),
    val bulbPosition: IwallNormPoint = IwallNormPoint(0.65f, 0.482f),
    val lampTopY: Float = 0.362f,
    val tapToToggle: Boolean = true,
    val shakeToToggle: Boolean = true,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("lampHitBox", lampHitBox.toJson())
        put("bulbPosition", bulbPosition.toJson())
        put("lampTopY", lampTopY.toDouble())
        put("tapToToggle", tapToToggle)
        put("shakeToToggle", shakeToToggle)
    }

    companion object {
        fun fromJson(obj: JSONObject?): IwallInteraction {
            if (obj == null) return IwallInteraction()
            return IwallInteraction(
                lampHitBox = IwallNormRect.fromJson(obj.optJSONObject("lampHitBox"), IwallNormRect()),
                bulbPosition = IwallNormPoint.fromJson(obj.optJSONObject("bulbPosition"), IwallNormPoint()),
                lampTopY = obj.optDouble("lampTopY", 0.362).toFloat().coerceIn(0.05f, 0.90f),
                tapToToggle = obj.optBoolean("tapToToggle", true),
                shakeToToggle = obj.optBoolean("shakeToToggle", true),
            )
        }
    }
}

data class IwallLightCone(
    val enabled: Boolean = true,
    val spreadBottomLeft: Float = 0.18f,
    val spreadBottomRight: Float = 1.0f,
    val bottomY: Float = 0.82f,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("enabled", enabled)
        put("spreadBottomLeft", spreadBottomLeft.toDouble())
        put("spreadBottomRight", spreadBottomRight.toDouble())
        put("bottomY", bottomY.toDouble())
    }

    companion object {
        fun fromJson(obj: JSONObject?): IwallLightCone {
            if (obj == null) return IwallLightCone()
            return IwallLightCone(
                enabled = obj.optBoolean("enabled", true),
                spreadBottomLeft = obj.optDouble("spreadBottomLeft", 0.18).toFloat().coerceIn(-0.2f, 1.0f),
                spreadBottomRight = obj.optDouble("spreadBottomRight", 1.0).toFloat().coerceIn(0.0f, 1.2f),
                bottomY = obj.optDouble("bottomY", 0.82).toFloat().coerceIn(0.2f, 1.1f),
            )
        }
    }
}

data class IwallDustMotes(
    val enabled: Boolean = true,
    val color: String = "#FFEAA2",
    val count: Int = 24,
    val region: IwallNormRect = IwallNormRect(0.28f, 0.49f, 0.56f, 0.31f),
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("enabled", enabled)
        put("color", color)
        put("count", count)
        put("region", region.toJson())
    }

    companion object {
        fun fromJson(obj: JSONObject?): IwallDustMotes {
            if (obj == null) return IwallDustMotes()
            return IwallDustMotes(
                enabled = obj.optBoolean("enabled", true),
                color = normalizeHexColor(obj.optString("color", "#FFEAA2"), "#FFEAA2"),
                count = obj.optInt("count", 24).coerceIn(0, 64),
                region = IwallNormRect.fromJson(obj.optJSONObject("region"), IwallNormRect(0.28f, 0.49f, 0.56f, 0.31f)),
            )
        }
    }
}

data class IwallLighting(
    val backdropColor: String = "#042280",
    val glowColor: String = "#FFD676",
    val glowAccentColor: String = "#FFB248",
    val glowRadius: Float = 0.68f,
    val glowIntensity: Float = 0.15f,
    val lightCone: IwallLightCone = IwallLightCone(),
    val dustMotes: IwallDustMotes = IwallDustMotes(),
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("backdropColor", backdropColor)
        put("glowColor", glowColor)
        put("glowAccentColor", glowAccentColor)
        put("glowRadius", glowRadius.toDouble())
        put("glowIntensity", glowIntensity.toDouble())
        put("lightCone", lightCone.toJson())
        put("dustMotes", dustMotes.toJson())
    }

    companion object {
        fun fromJson(obj: JSONObject?): IwallLighting {
            if (obj == null) return IwallLighting()
            return IwallLighting(
                backdropColor = normalizeHexColor(obj.optString("backdropColor", "#042280"), "#042280"),
                glowColor = normalizeHexColor(obj.optString("glowColor", "#FFD676"), "#FFD676"),
                glowAccentColor = normalizeHexColor(obj.optString("glowAccentColor", "#FFB248"), "#FFB248"),
                glowRadius = obj.optDouble("glowRadius", 0.68).toFloat().coerceIn(0.1f, 1.5f),
                glowIntensity = obj.optDouble("glowIntensity", 0.15).toFloat().coerceIn(0f, 0.6f),
                lightCone = IwallLightCone.fromJson(obj.optJSONObject("lightCone")),
                dustMotes = IwallDustMotes.fromJson(obj.optJSONObject("dustMotes")),
            )
        }
    }
}

data class IwallClockConfig(
    val enabled: Boolean = true,
    val defaultHeightFraction: Float = 0.295f,
    val defaultScale: Float = 1.0f,
    val topColorOn: String = "#FFFDF6",
    val bottomColorOn: String = "#FFDA8A",
    val topColorOff: String = "#E8F2FF",
    val bottomColorOff: String = "#C2DCFF",
    val dateColorOn: String = "#FFEFC6",
    val dateColorOff: String = "#D7E8FF",
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("enabled", enabled)
        put("defaultHeightFraction", defaultHeightFraction.toDouble())
        put("defaultScale", defaultScale.toDouble())
        put("topColorOn", topColorOn)
        put("bottomColorOn", bottomColorOn)
        put("topColorOff", topColorOff)
        put("bottomColorOff", bottomColorOff)
        put("dateColorOn", dateColorOn)
        put("dateColorOff", dateColorOff)
    }

    companion object {
        fun fromJson(obj: JSONObject?): IwallClockConfig {
            if (obj == null) return IwallClockConfig()
            return IwallClockConfig(
                enabled = obj.optBoolean("enabled", true),
                defaultHeightFraction = obj.optDouble("defaultHeightFraction", 0.295).toFloat().coerceIn(0.12f, 0.72f),
                defaultScale = obj.optDouble("defaultScale", 1.0).toFloat().coerceIn(0.65f, 1.4f),
                topColorOn = normalizeHexColor(obj.optString("topColorOn", "#FFFDF6"), "#FFFDF6"),
                bottomColorOn = normalizeHexColor(obj.optString("bottomColorOn", "#FFDA8A"), "#FFDA8A"),
                topColorOff = normalizeHexColor(obj.optString("topColorOff", "#E8F2FF"), "#E8F2FF"),
                bottomColorOff = normalizeHexColor(obj.optString("bottomColorOff", "#C2DCFF"), "#C2DCFF"),
                dateColorOn = normalizeHexColor(obj.optString("dateColorOn", "#FFEFC6"), "#FFEFC6"),
                dateColorOff = normalizeHexColor(obj.optString("dateColorOff", "#D7E8FF"), "#D7E8FF"),
            )
        }
    }
}

data class IwallParallaxConfig(
    val backgroundFactor: Float = 0.34f,
    val foregroundFactor: Float = 1.12f,
    val clockFactor: Float = 0.56f,
    val defaultDepth: Float = 0.72f,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("backgroundFactor", backgroundFactor.toDouble())
        put("foregroundFactor", foregroundFactor.toDouble())
        put("clockFactor", clockFactor.toDouble())
        put("defaultDepth", defaultDepth.toDouble())
    }

    companion object {
        fun fromJson(obj: JSONObject?): IwallParallaxConfig {
            if (obj == null) return IwallParallaxConfig()
            return IwallParallaxConfig(
                backgroundFactor = obj.optDouble("backgroundFactor", 0.34).toFloat().coerceIn(0f, 1.5f),
                foregroundFactor = obj.optDouble("foregroundFactor", 1.12).toFloat().coerceIn(0f, 2.0f),
                clockFactor = obj.optDouble("clockFactor", 0.56).toFloat().coerceIn(0f, 1.5f),
                defaultDepth = obj.optDouble("defaultDepth", 0.72).toFloat().coerceIn(0f, 1f),
            )
        }
    }
}

data class IwallDefaults(
    val lampOn: Boolean = true,
    val clockStyle: String = ClockStyle.CLASSIC.id,
    val flickerIntensity: Float = 0.42f,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("lampOn", lampOn)
        put("clockStyle", clockStyle)
        put("flickerIntensity", flickerIntensity.toDouble())
    }

    companion object {
        fun fromJson(obj: JSONObject?): IwallDefaults {
            if (obj == null) return IwallDefaults()
            val style = ClockStyle.fromId(obj.optString("clockStyle", ClockStyle.CLASSIC.id)).id
            return IwallDefaults(
                lampOn = obj.optBoolean("lampOn", true),
                clockStyle = style,
                flickerIntensity = obj.optDouble("flickerIntensity", 0.42).toFloat().coerceIn(0f, 1f),
            )
        }
    }
}

/**
 * Declarative v1 manifest schema for custom `.iwall` interactive wallpaper packages.
 * A `.iwall` file is a standard ZIP archive containing `manifest.json` + PNG/JPG/WebP assets.
 * Zero executable code is allowed.
 */
data class IwallManifest(
    val format: String = FORMAT_ID,
    val formatVersion: Int = CURRENT_VERSION,
    val id: String,
    val name: String,
    val author: String = "Community",
    val description: String = "",
    val layers: IwallLayers = IwallLayers(background = ""),
    val interaction: IwallInteraction = IwallInteraction(),
    val lighting: IwallLighting = IwallLighting(),
    val clock: IwallClockConfig = IwallClockConfig(),
    val parallax: IwallParallaxConfig = IwallParallaxConfig(),
    val defaults: IwallDefaults = IwallDefaults(),
    // v2 open scene engine fields
    val backdropColor: String = "#060B1E",
    val variables: List<IwallVariableSpec> = emptyList(),
    val sceneLayers: List<IwallLayerSpec> = emptyList(),
    val interactions: List<IwallInteractionRule> = emptyList(),
    val fonts: List<String> = emptyList(),
    val audio: List<String> = emptyList(),
    val useUnlockZoom: Boolean = true,
    val useGyroParallax: Boolean = true,
) {
    val isV2: Boolean
        get() = formatVersion >= 2 ||
            sceneLayers.isNotEmpty() ||
            variables.isNotEmpty() ||
            interactions.isNotEmpty()

    val totalAnimationCount: Int
        get() = countAnimationsRecursive(sceneLayers)

    val totalParticleLayerCount: Int
        get() = countTypeRecursive(sceneLayers, "particles")

    val totalShaderLayerCount: Int
        get() = countTypeRecursive(sceneLayers, "agsl_shader")

    val totalEffectLayerCount: Int
        get() = countTypeRecursive(sceneLayers, "effect")

    fun collectAllAssetPaths(): Set<String> = buildSet {
        if (layers.background.isNotBlank()) add(layers.background)
        layers.foregroundOn?.takeIf { it.isNotBlank() }?.let(::add)
        layers.foregroundOff?.takeIf { it.isNotBlank() }?.let(::add)
        layers.foregroundMask?.takeIf { it.isNotBlank() }?.let(::add)
        layers.thumbnail?.takeIf { it.isNotBlank() }?.let(::add)
        fonts.filter { it.isNotBlank() }.forEach(::add)
        audio.filter { it.isNotBlank() }.forEach(::add)
        sceneLayers.forEach { it.collectAssetPaths(this) }
        interactions.forEach { rule ->
            rule.actions.forEach { act ->
                act.sound?.takeIf { it.isNotBlank() }?.let(::add)
            }
        }
    }

    fun toPrettyJson(): String = JSONObject().apply {
        put("format", format)
        put("formatVersion", formatVersion)
        put("id", id)
        put("name", name)
        put("author", author)
        put("description", description)
        // Always write every field: the parser accepts them for both v1 and v2
        if (layers.background.isNotBlank() || !layers.thumbnail.isNullOrBlank()) put("layers", layers.toJson())
        put("interaction", interaction.toJson())
        put("lighting", lighting.toJson())
        put("clock", clock.toJson())
        put("parallax", parallax.toJson())
        put("defaults", defaults.toJson())
        put("backdropColor", backdropColor)
        put("useUnlockZoom", useUnlockZoom)
        put("useGyroParallax", useGyroParallax)
        if (fonts.isNotEmpty()) put("fonts", org.json.JSONArray(fonts))
        if (audio.isNotEmpty()) put("audio", org.json.JSONArray(audio))
        if (variables.isNotEmpty()) {
            put("variables", org.json.JSONArray().apply { variables.forEach { put(it.toJson()) } })
        }
        if (sceneLayers.isNotEmpty()) {
            put("sceneLayers", org.json.JSONArray().apply { sceneLayers.forEach { put(it.toJson()) } })
        }
        if (interactions.isNotEmpty()) {
            put("interactions", org.json.JSONArray().apply { interactions.forEach { put(it.toJson()) } })
        }
    }.toString(2)

    companion object {
        const val FORMAT_ID = "iwall"
        const val CURRENT_VERSION = 2
        const val MANIFEST_FILENAME = "manifest.json"
        const val FILE_EXTENSION = "iwall"
        const val MAX_NAME_LEN = 48
        const val MAX_AUTHOR_LEN = 40
        const val MAX_DESC_LEN = 200

        private fun countAnimationsRecursive(list: List<IwallLayerSpec>): Int =
            list.sumOf { it.animations.size + countAnimationsRecursive(it.children) }

        private fun countTypeRecursive(list: List<IwallLayerSpec>, type: String): Int =
            list.sumOf { (if (it.type == type) 1 else 0) + countTypeRecursive(it.children, type) }

        fun fromJsonString(raw: String): IwallManifest {
            val obj = JSONObject(raw)
            val format = obj.optString("format", "").trim().lowercase(Locale.ROOT)
            require(format == FORMAT_ID) {
                "Invalid .iwall manifest: \"format\" must be \"$FORMAT_ID\""
            }
            val version = obj.optInt("formatVersion", -1)
            require(version in 1..CURRENT_VERSION) {
                "Unsupported .iwall formatVersion: $version (supported: 1..$CURRENT_VERSION)"
            }
            val name = obj.optString("name", "").trim().take(MAX_NAME_LEN)
            require(name.isNotEmpty()) { "manifest.json is missing \"name\"" }

            val rawId = obj.optString("id", "").trim()
            val safeId = sanitizePackId(rawId.ifEmpty { name })

            val varsArr = obj.optJSONArray("variables")
            val variables = buildList {
                if (varsArr != null) {
                    for (i in 0 until varsArr.length()) {
                        varsArr.optJSONObject(i)?.let { IwallVariableSpec.fromJson(it)?.let(::add) }
                    }
                }
            }

            // Support either "sceneLayers" array OR "layers" array (if author puts v2 array directly in "layers")
            val sceneLayersArr = obj.optJSONArray("sceneLayers") ?: obj.optJSONArray("layers")
            val sceneLayers = buildList {
                if (sceneLayersArr != null) {
                    for (i in 0 until sceneLayersArr.length()) {
                        sceneLayersArr.optJSONObject(i)?.let { add(IwallLayerSpec.fromJson(it, i)) }
                    }
                }
            }

            val rulesArr = obj.optJSONArray("interactions")
            val interactions = buildList {
                if (rulesArr != null) {
                    for (i in 0 until rulesArr.length()) {
                        rulesArr.optJSONObject(i)?.let { add(IwallInteractionRule.fromJson(it, i)) }
                    }
                }
            }

            val fontsArr = obj.optJSONArray("fonts")
            val fonts = buildList {
                if (fontsArr != null) {
                    for (i in 0 until fontsArr.length()) {
                        val p = sanitizeRelativePath(fontsArr.optString(i))
                        if (p.isNotEmpty()) add(p)
                    }
                }
            }

            val audioArr = obj.optJSONArray("audio")
            val audio = buildList {
                if (audioArr != null) {
                    for (i in 0 until audioArr.length()) {
                        val p = sanitizeRelativePath(audioArr.optString(i))
                        if (p.isNotEmpty()) add(p)
                    }
                }
            }

            val layersObj = obj.optJSONObject("layers")
            val layers = when {
                layersObj != null && layersObj.optString("background", "").isNotBlank() -> {
                    IwallLayers(
                        background = sanitizeRelativePath(layersObj.optString("background", "")),
                        foregroundOn = sanitizeRelativePath(layersObj.optString("foregroundOn", "")).ifEmpty { null },
                        foregroundOff = sanitizeRelativePath(layersObj.optString("foregroundOff", "")).ifEmpty { null },
                        foregroundMask = sanitizeRelativePath(layersObj.optString("foregroundMask", "")).ifEmpty { null },
                        thumbnail = sanitizeRelativePath(layersObj.optString("thumbnail", "")).ifEmpty { null },
                    )
                }
                sceneLayers.isNotEmpty() -> IwallLayers(
                    background = "",
                    thumbnail = sanitizeRelativePath(layersObj?.optString("thumbnail", "") ?: "").ifEmpty { null },
                )
                else -> throw IllegalArgumentException(
                    "manifest.json must define either \"layers.background\" (v1) or a non-empty \"sceneLayers\" array (v2)."
                )
            }

            val lighting = IwallLighting.fromJson(obj.optJSONObject("lighting"))
            val backdrop = normalizeHexColor(
                obj.optString("backdropColor", lighting.backdropColor),
                lighting.backdropColor,
            )

            return IwallManifest(
                format = FORMAT_ID,
                formatVersion = version,
                id = safeId,
                name = name,
                author = obj.optString("author", "Community").trim().take(MAX_AUTHOR_LEN).ifEmpty { "Community" },
                description = obj.optString("description", "").trim().take(MAX_DESC_LEN),
                layers = layers,
                interaction = IwallInteraction.fromJson(obj.optJSONObject("interaction")),
                lighting = lighting,
                clock = IwallClockConfig.fromJson(obj.optJSONObject("clock")),
                parallax = IwallParallaxConfig.fromJson(obj.optJSONObject("parallax")),
                defaults = IwallDefaults.fromJson(obj.optJSONObject("defaults")),
                backdropColor = backdrop,
                variables = variables,
                sceneLayers = sceneLayers,
                interactions = interactions,
                fonts = fonts,
                audio = audio,
                useUnlockZoom = obj.optBoolean("useUnlockZoom", true),
                useGyroParallax = obj.optBoolean("useGyroParallax", true),
            )
        }

        fun buildStudyDepthManifest(): IwallManifest = IwallManifest(
            formatVersion = 1,
            id = "studyglow_depth",
            name = "StudyGlow Depth",
            author = "Interactive Wallpapers",
            description = "Cobalt desk lamp, flickering warm bulb, dust motes, and depth clock behind the lamp.",
            layers = IwallLayers(
                background = "bg.png",
                foregroundOn = "fg_on.png",
                foregroundOff = "fg_off.png",
                foregroundMask = "fg_mask.png",
            ),
            interaction = IwallInteraction(
                lampHitBox = IwallNormRect(0.40f, 0.31f, 0.55f, 0.28f),
                bulbPosition = IwallNormPoint(0.650f, 0.482f),
                lampTopY = 0.362f,
                tapToToggle = true,
                shakeToToggle = true,
            ),
            lighting = IwallLighting(
                backdropColor = "#042280",
                glowColor = "#FFD676",
                glowAccentColor = "#FFB248",
                glowRadius = 0.68f,
                glowIntensity = 0.15f,
                lightCone = IwallLightCone(
                    enabled = true,
                    spreadBottomLeft = 0.18f,
                    spreadBottomRight = 1.0f,
                    bottomY = 0.82f,
                ),
                dustMotes = IwallDustMotes(
                    enabled = true,
                    color = "#FFEAA2",
                    count = 24,
                    region = IwallNormRect(0.28f, 0.49f, 0.56f, 0.31f),
                ),
            ),
        )

        fun buildRainyCafeManifest(): IwallManifest = IwallManifest(
            formatVersion = 1,
            id = "rainy_cafe_desk",
            name = "Rainy Cafe Desk",
            author = "Interactive Wallpapers",
            description = "Cozy cafe window overlooking city lights with lamp-on and lamp-off room layers.",
            layers = IwallLayers(
                background = "bg.png",
                foregroundOn = "fg_on.png",
                foregroundOff = "fg_off.png",
            ),
            interaction = IwallInteraction(
                lampHitBox = IwallNormRect(0.46f, 0.06f, 0.30f, 0.24f),
                bulbPosition = IwallNormPoint(0.61f, 0.22f),
                lampTopY = 0.18f,
                tapToToggle = true,
                shakeToToggle = true,
            ),
            lighting = IwallLighting(
                backdropColor = "#0A1428",
                glowColor = "#FFCE7B",
                glowAccentColor = "#FF9E42",
                glowRadius = 0.52f,
                glowIntensity = 0.12f,
                lightCone = IwallLightCone(
                    enabled = true,
                    spreadBottomLeft = 0.30f,
                    spreadBottomRight = 0.92f,
                    bottomY = 0.72f,
                ),
                dustMotes = IwallDustMotes(
                    enabled = true,
                    color = "#FFE8B0",
                    count = 16,
                    region = IwallNormRect(0.38f, 0.24f, 0.48f, 0.38f),
                ),
            ),
            clock = IwallClockConfig(
                enabled = true,
                defaultHeightFraction = 0.23f,
                defaultScale = 0.92f,
            ),
        )
    }
}

data class InstalledIwallPack(
    val manifest: IwallManifest,
    val directory: File,
) {
    val id: String get() = manifest.id
    val backgroundFile: File get() = File(directory, manifest.layers.background)
    val foregroundOnFile: File? get() = manifest.layers.foregroundOn?.let { File(directory, it) }
    val foregroundOffFile: File? get() = manifest.layers.foregroundOff?.let { File(directory, it) }
    val foregroundMaskFile: File? get() = manifest.layers.foregroundMask?.let { File(directory, it) }
    val thumbnailFile: File? get() = manifest.layers.thumbnail?.let { File(directory, it) }

    fun resolveAsset(relativePath: String?): File? {
        if (relativePath.isNullOrBlank()) return null
        val safe = sanitizeRelativePath(relativePath)
        if (safe.isEmpty()) return null
        val candidate = File(directory, safe)
        return try {
            val root = directory.canonicalPath + File.separator
            if (candidate.canonicalPath.startsWith(root) && candidate.isFile) candidate else null
        } catch (_: Throwable) {
            null
        }
    }
}

fun sanitizePackId(raw: String): String {
    val cleaned = raw.lowercase(Locale.ROOT)
        .replace(Regex("[^a-z0-9_]+"), "_")
        .trim('_')
        .take(40)
    return cleaned.ifEmpty { "custom_pack" }
}

/**
 * Allows clean nested relative paths (e.g., "images/bg.png", "frames/f01.png", "fonts/title.ttf")
 * while strictly blocking path traversal (".."), leading slashes, hidden dotfiles, and invalid chars.
 */
fun sanitizeRelativePath(raw: String): String {
    val normalized = raw.trim().replace('\\', '/').trimStart('/')
    if (normalized.isEmpty()) return ""
    val segments = normalized.split('/').filter { it.isNotEmpty() && it != "." }
    if (segments.isEmpty()) return ""
    val cleanedSegments = ArrayList<String>(segments.size)
    for (seg in segments) {
        if (seg == ".." || seg.contains("..") || seg.startsWith('.')) return ""
        val safe = seg.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        if (safe.isBlank() || safe.startsWith('.')) return ""
        cleanedSegments.add(safe)
    }
    return cleanedSegments.joinToString("/")
}

fun sanitizeAssetName(raw: String): String = sanitizeRelativePath(raw).substringAfterLast('/')

fun normalizeHexColor(raw: String?, fallback: String): String {
    val candidate = raw?.trim().orEmpty()
    return try {
        Color.parseColor(candidate)
        if (candidate.startsWith('#')) candidate.uppercase(Locale.ROOT) else "#${candidate.uppercase(Locale.ROOT)}"
    } catch (_: IllegalArgumentException) {
        fallback
    }
}

fun parseIwallColor(hex: String, fallback: Int): Int = try {
    Color.parseColor(hex)
} catch (_: IllegalArgumentException) {
    fallback
}
