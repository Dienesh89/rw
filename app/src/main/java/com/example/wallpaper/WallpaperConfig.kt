package com.example.wallpaper

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Calendar
import kotlin.math.floor
import kotlin.math.roundToInt

enum class WallpaperScene(val id: String) {
    STUDY_DEPTH("study_depth"),
    RAINY_CAFE("rainy_cafe"),
    CUSTOM_IWALL("custom_iwall");

    companion object {
        fun fromId(id: String?): WallpaperScene =
            entries.firstOrNull { it.id == id } ?: STUDY_DEPTH
    }
}

enum class ClockStyle(val id: String) {
    CLASSIC("classic"),
    STACKED("stacked"),
    MINIMAL("minimal");

    companion object {
        fun fromId(id: String?): ClockStyle =
            entries.firstOrNull { it.id == id } ?: CLASSIC
    }
}

enum class ClockVisibilityMode(val id: String) {
    SCROLL_OUT("scroll_out"),
    LOCKSCREEN_ONLY("lock_only"),
    ALWAYS("always");

    companion object {
        fun fromId(id: String?): ClockVisibilityMode =
            entries.firstOrNull { it.id == id } ?: SCROLL_OUT
    }
}

object ClockPageVisibility {
    const val MIN_HOME_PAGES = 2
    const val MAX_HOME_PAGES = 8
    const val DEFAULT_HOME_PAGES = 5
    const val HIDDEN_OFFSET = 1.18f

    /**
     * Converts raw Android WallpaperService offsets into a continuous 0-based page index
     * (0.0 = Page 1, 1.0 = Page 2, 2.0 = Page 3, ...).
     */
    fun continuousPageIndex(
        xOffset: Float,
        xOffsetStep: Float,
        fallbackPageCount: Int,
    ): Float {
        val safeOffset = xOffset.coerceIn(0f, 1f)
        val maxFallbackIdx = (fallbackPageCount.coerceAtLeast(1) - 1).toFloat()
        return if (xOffsetStep in 0.05f..1.0f) {
            (safeOffset / xOffsetStep).coerceIn(0f, 12f)
        } else {
            (safeOffset * maxFallbackIdx).coerceIn(0f, maxFallbackIdx)
        }
    }

    /**
     * Estimates total home pages reported by the launcher, or 0 if unavailable.
     */
    fun detectPageCountFromStep(xOffsetStep: Float): Int {
        if (xOffsetStep !in 0.05f..1.0f) return 0
        return ((1f / xOffsetStep).roundToInt() + 1).coerceIn(MIN_HOME_PAGES, MAX_HOME_PAGES)
    }

    /**
     * Returns signed clock hide factor for a continuous 0-based page index:
     *   0f     = fully visible behind the lamp
     *   > 0f   = slides off-screen to the left
     *   < 0f   = slides off-screen to the right
     */
    fun computeHomeHideFactor(
        continuousPageIndex: Float,
        visibleHomePages: Set<Int>,
    ): Float {
        if (visibleHomePages.isEmpty()) return HIDDEN_OFFSET

        val pos = continuousPageIndex.coerceAtLeast(0f)
        val lowIdx = floor(pos).toInt()
        val frac = (pos - lowIdx).coerceIn(0f, 1f)
        val lowPage = lowIdx + 1
        val highPage = lowIdx + 2

        val lowVisible = lowPage in visibleHomePages
        val highVisible = highPage in visibleHomePages

        return when {
            lowVisible && highVisible -> 0f
            !lowVisible && !highVisible -> HIDDEN_OFFSET
            lowVisible && !highVisible -> frac * HIDDEN_OFFSET
            else -> -(1f - frac) * HIDDEN_OFFSET
        }
    }

    fun parsePages(raw: String?): Set<Int> {
        if (raw == null) return setOf(1)
        if (raw.isBlank()) return emptySet()
        return raw.split(',')
            .mapNotNull { it.trim().toIntOrNull() }
            .filter { it in 1..MAX_HOME_PAGES }
            .toSortedSet()
    }

    fun serializePages(pages: Set<Int>): String =
        pages.filter { it in 1..MAX_HOME_PAGES }
            .toSortedSet()
            .joinToString(",")
}

/**
 * Auto lamp schedule for Rainy Cafe Desk (default ON 6 PM / 18:00, OFF 6 AM / 06:00).
 * A manual tap overrides the schedule only until the next scheduled boundary crosses.
 */
object CafeLampSchedule {
    const val DEFAULT_ON_MINUTES = 18 * 60 // 6:00 PM
    const val DEFAULT_OFF_MINUTES = 6 * 60 // 6:00 AM

    fun isScheduledOn(nowMs: Long, onMinutes: Int, offMinutes: Int): Boolean {
        val cal = Calendar.getInstance().apply { timeInMillis = nowMs }
        val currentMinutes = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        val on = onMinutes.coerceIn(0, 1439)
        val off = offMinutes.coerceIn(0, 1439)
        if (on == off) return true
        return if (on < off) {
            currentMinutes in on until off
        } else {
            currentMinutes >= on || currentMinutes < off
        }
    }

    fun nextScheduledChangeMs(nowMs: Long, onMinutes: Int, offMinutes: Int): Long {
        val on = onMinutes.coerceIn(0, 1439)
        val off = offMinutes.coerceIn(0, 1439)
        val nextOn = nextOccurrenceMs(nowMs, on)
        val nextOff = nextOccurrenceMs(nowMs, off)
        return minOf(nextOn, nextOff)
    }

    private fun nextOccurrenceMs(nowMs: Long, targetMinutes: Int): Long {
        val cal = Calendar.getInstance().apply {
            timeInMillis = nowMs
            set(Calendar.HOUR_OF_DAY, targetMinutes / 60)
            set(Calendar.MINUTE, targetMinutes % 60)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        if (cal.timeInMillis <= nowMs) {
            cal.add(Calendar.DAY_OF_YEAR, 1)
        }
        return cal.timeInMillis
    }

    fun resolveEffectiveLampOn(config: WallpaperConfig, nowMs: Long = System.currentTimeMillis()): Boolean {
        if (config.selectedScene == WallpaperScene.CUSTOM_IWALL) {
            return config.customLampOn
        }
        if (config.selectedScene != WallpaperScene.RAINY_CAFE) {
            return config.lampOn
        }
        if (config.cafeManualOverrideUntilMs > nowMs) {
            return config.cafeLampOn
        }
        if (!config.cafeAutoScheduleEnabled) {
            return config.cafeLampOn
        }
        return isScheduledOn(nowMs, config.cafeLampOnMinutes, config.cafeLampOffMinutes)
    }

    fun formatMinutes(minutes: Int, use24Hour: Boolean): String {
        val clamped = minutes.coerceIn(0, 1439)
        val hour24 = clamped / 60
        val min = clamped % 60
        return if (use24Hour) {
            String.format("%02d:%02d", hour24, min)
        } else {
            val amPm = if (hour24 < 12) "AM" else "PM"
            val hour12 = when {
                hour24 == 0 -> 12
                hour24 > 12 -> hour24 - 12
                else -> hour24
            }
            if (min == 0) "$hour12 $amPm" else String.format("%d:%02d %s", hour12, min, amPm)
        }
    }
}

data class WallpaperConfig(
    val selectedScene: WallpaperScene = WallpaperScene.STUDY_DEPTH,
    val lampOn: Boolean = true,
    val clockStyle: ClockStyle = ClockStyle.CLASSIC,
    val clockVisibilityMode: ClockVisibilityMode = ClockVisibilityMode.SCROLL_OUT,
    /** Whether the clock shows on Lock Screen when in Custom Pages mode. */
    val showClockOnLockscreen: Boolean = true,
    /** Total number of home screen pages shown in the page selector (2..8). */
    val homePageCount: Int = ClockPageVisibility.DEFAULT_HOME_PAGES,
    /** 1-based home screen page numbers where the clock is visible in Custom Pages mode. */
    val visibleClockPages: Set<Int> = setOf(1),
    val use24Hour: Boolean = false,
    val showDate: Boolean = true,
    /** Normalized vertical position fraction (0.22 = higher, 0.36 = tucked behind lamp). */
    val clockHeightFraction: Float = 0.295f,
    /** Scale multiplier around default lockscreen clock size. */
    val clockScale: Float = 1.0f,
    /** 0f = steady light, 0.42f = cozy live study flicker, 1f = vintage warm flicker. */
    val flickerIntensity: Float = 0.42f,
    val dustMotesEnabled: Boolean = true,
    val switchSoundEnabled: Boolean = true,
    /** Firm shake toggles lamp ON/OFF — great backup on lockscreens that block wallpaper taps! */
    val shakeToToggleEnabled: Boolean = true,
    /** 0f = static, 1f = strong depth separation on tilt. */
    val parallaxDepth: Float = 0.72f,
    /** 0f = gentle spring, 1f = lively bounce when shaken. */
    val shakeBounce: Float = 0.72f,
    /** Smooth zoom-in animation when unlocking lockscreen or returning from an app to Home. */
    val unlockZoomEnabled: Boolean = true,

    // Rainy Cafe Desk settings
    val cafeBoardText: String = DEFAULT_CAFE_BOARD_TEXT,
    val cafeAutoScheduleEnabled: Boolean = true,
    val cafeLampOnMinutes: Int = CafeLampSchedule.DEFAULT_ON_MINUTES,
    val cafeLampOffMinutes: Int = CafeLampSchedule.DEFAULT_OFF_MINUTES,
    val cafeLampOn: Boolean = true,
    val cafeManualOverrideUntilMs: Long = 0L,

    // Rainy Cafe Desk weather & sunlight settings
    val cafeCityName: String = "",
    val cafeLatitude: Double = Double.NaN,
    val cafeLongitude: Double = Double.NaN,
    val cafeShowWeatherText: Boolean = true,
    val cafeWeatherPreviewMode: WeatherPreviewMode = WeatherPreviewMode.AUTO,
    val cafeSunlightMode: CafeSunlightMode = CafeSunlightMode.AUTO,
    val cafeTimePreview: CafeTimePreview = CafeTimePreview.AUTO,
    /** Normalized clock center inside Rainy Cafe window (default tucked behind the pendant lamp!). */
    val cafeClockXFraction: Float = DEFAULT_CAFE_CLOCK_X,
    val cafeClockYFraction: Float = DEFAULT_CAFE_CLOCK_Y,
    /** Whether the sleeping/sitting desk cat is displayed in Rainy Cafe Desk. */
    val cafeShowCat: Boolean = true,

    // Custom imported .iwall pack selection
    val customPackId: String = "",
    val customLampOn: Boolean = true,
) {
    val hasCafeLocation: Boolean
        get() = cafeCityName.isNotBlank() && !cafeLatitude.isNaN() && !cafeLongitude.isNaN()

    companion object {
        const val DEFAULT_CAFE_BOARD_TEXT = "Good Vibes Only"
        const val MAX_CAFE_BOARD_CHARS = 40
        const val DEFAULT_CAFE_CLOCK_X = 0.56f
        const val DEFAULT_CAFE_CLOCK_Y = 0.215f
        const val MIN_CAFE_CLOCK_X = 0.41f
        const val MAX_CAFE_CLOCK_X = 0.90f
        const val MIN_CAFE_CLOCK_Y = 0.08f
        const val MAX_CAFE_CLOCK_Y = 0.68f
    }
}

class WallpaperPreferences(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _configFlow = MutableStateFlow(readConfig())
    val configFlow: StateFlow<WallpaperConfig> = _configFlow.asStateFlow()

    private val _detectedPageCount = MutableStateFlow(readDetectedLauncherPages())
    val detectedPageCount: StateFlow<Int> = _detectedPageCount.asStateFlow()

    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
        _configFlow.value = readConfig()
        _detectedPageCount.value = readDetectedLauncherPages()
    }

    init {
        prefs.registerOnSharedPreferenceChangeListener(listener)
    }

    fun release() {
        prefs.unregisterOnSharedPreferenceChangeListener(listener)
    }

    fun readDetectedLauncherPages(): Int =
        prefs.getInt(KEY_DETECTED_LAUNCHER_PAGES, 0)
            .let { if (it in ClockPageVisibility.MIN_HOME_PAGES..ClockPageVisibility.MAX_HOME_PAGES) it else 0 }

    fun setDetectedLauncherPages(count: Int) {
        val valid = count.coerceIn(ClockPageVisibility.MIN_HOME_PAGES, ClockPageVisibility.MAX_HOME_PAGES)
        if (count >= ClockPageVisibility.MIN_HOME_PAGES && readDetectedLauncherPages() != valid) {
            prefs.edit().putInt(KEY_DETECTED_LAUNCHER_PAGES, valid).apply()
            _detectedPageCount.value = valid
        }
    }

    fun readConfig(): WallpaperConfig {
        val latStr = prefs.getString(KEY_CAFE_LAT, null)
        val lonStr = prefs.getString(KEY_CAFE_LON, null)
        return WallpaperConfig(
            selectedScene = WallpaperScene.fromId(
                prefs.getString(KEY_SELECTED_SCENE, WallpaperScene.STUDY_DEPTH.id)
            ),
            lampOn = prefs.getBoolean(KEY_LAMP_ON, true),
            clockStyle = ClockStyle.fromId(prefs.getString(KEY_CLOCK_STYLE, ClockStyle.CLASSIC.id)),
            clockVisibilityMode = ClockVisibilityMode.fromId(
                prefs.getString(KEY_CLOCK_VISIBILITY, ClockVisibilityMode.SCROLL_OUT.id)
            ),
            showClockOnLockscreen = prefs.getBoolean(KEY_SHOW_LOCKSCREEN_CLOCK, true),
            homePageCount = prefs.getInt(KEY_HOME_PAGE_COUNT, ClockPageVisibility.DEFAULT_HOME_PAGES)
                .coerceIn(ClockPageVisibility.MIN_HOME_PAGES, ClockPageVisibility.MAX_HOME_PAGES),
            visibleClockPages = ClockPageVisibility.parsePages(
                prefs.getString(KEY_VISIBLE_CLOCK_PAGES, null)
            ),
            use24Hour = prefs.getBoolean(KEY_USE_24H, false),
            showDate = prefs.getBoolean(KEY_SHOW_DATE, true),
            clockHeightFraction = prefs.getFloat(KEY_CLOCK_HEIGHT, 0.295f).coerceIn(0.22f, 0.36f),
            clockScale = prefs.getFloat(KEY_CLOCK_SCALE, 1.0f).coerceIn(0.75f, 1.25f),
            flickerIntensity = prefs.getFloat(KEY_FLICKER, 0.42f).coerceIn(0f, 1f),
            dustMotesEnabled = prefs.getBoolean(KEY_DUST_MOTES, true),
            switchSoundEnabled = prefs.getBoolean(KEY_SWITCH_SOUND, true),
            shakeToToggleEnabled = prefs.getBoolean(KEY_SHAKE_TOGGLE, true),
            parallaxDepth = prefs.getFloat(KEY_PARALLAX_DEPTH, 0.72f).coerceIn(0f, 1f),
            shakeBounce = prefs.getFloat(KEY_SHAKE_BOUNCE, 0.72f).coerceIn(0f, 1f),
            unlockZoomEnabled = prefs.getBoolean(KEY_UNLOCK_ZOOM, true),
            cafeBoardText = (prefs.getString(KEY_CAFE_BOARD_TEXT, WallpaperConfig.DEFAULT_CAFE_BOARD_TEXT)
                ?: WallpaperConfig.DEFAULT_CAFE_BOARD_TEXT)
                .take(WallpaperConfig.MAX_CAFE_BOARD_CHARS),
            cafeAutoScheduleEnabled = prefs.getBoolean(KEY_CAFE_AUTO_SCHEDULE, true),
            cafeLampOnMinutes = prefs.getInt(KEY_CAFE_LAMP_ON_MIN, CafeLampSchedule.DEFAULT_ON_MINUTES)
                .coerceIn(0, 1439),
            cafeLampOffMinutes = prefs.getInt(KEY_CAFE_LAMP_OFF_MIN, CafeLampSchedule.DEFAULT_OFF_MINUTES)
                .coerceIn(0, 1439),
            cafeLampOn = prefs.getBoolean(KEY_CAFE_LAMP_ON, true),
            cafeManualOverrideUntilMs = prefs.getLong(KEY_CAFE_OVERRIDE_UNTIL, 0L),
            cafeCityName = prefs.getString(KEY_CAFE_CITY_NAME, "") ?: "",
            cafeLatitude = latStr?.toDoubleOrNull() ?: Double.NaN,
            cafeLongitude = lonStr?.toDoubleOrNull() ?: Double.NaN,
            cafeShowWeatherText = prefs.getBoolean(KEY_CAFE_SHOW_WEATHER_TEXT, true),
            cafeWeatherPreviewMode = WeatherPreviewMode.fromId(
                prefs.getString(KEY_CAFE_WEATHER_PREVIEW, WeatherPreviewMode.AUTO.id)
            ),
            cafeSunlightMode = CafeSunlightMode.fromId(
                prefs.getString(KEY_CAFE_SUNLIGHT_MODE, CafeSunlightMode.AUTO.id)
            ),
            cafeTimePreview = CafeTimePreview.fromId(
                prefs.getString(KEY_CAFE_TIME_PREVIEW, CafeTimePreview.AUTO.id)
            ),
            cafeClockXFraction = prefs.getFloat(KEY_CAFE_CLOCK_X, WallpaperConfig.DEFAULT_CAFE_CLOCK_X)
                .coerceIn(WallpaperConfig.MIN_CAFE_CLOCK_X, WallpaperConfig.MAX_CAFE_CLOCK_X),
            cafeClockYFraction = prefs.getFloat(KEY_CAFE_CLOCK_Y, WallpaperConfig.DEFAULT_CAFE_CLOCK_Y)
                .coerceIn(WallpaperConfig.MIN_CAFE_CLOCK_Y, WallpaperConfig.MAX_CAFE_CLOCK_Y),
            cafeShowCat = prefs.getBoolean(KEY_CAFE_SHOW_CAT, true),
            customPackId = prefs.getString(KEY_CUSTOM_PACK_ID, "") ?: "",
            customLampOn = prefs.getBoolean(KEY_CUSTOM_LAMP_ON, true),
        )
    }

    fun setSelectedScene(scene: WallpaperScene) {
        prefs.edit().putString(KEY_SELECTED_SCENE, scene.id).apply()
        _configFlow.value = _configFlow.value.copy(selectedScene = scene)
    }

    fun setLampOn(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_LAMP_ON, enabled).apply()
        _configFlow.value = _configFlow.value.copy(lampOn = enabled)
    }

    fun setCustomPack(packId: String, initialLampOn: Boolean? = null) {
        val cleanId = sanitizePackId(packId)
        val lamp = initialLampOn ?: _configFlow.value.customLampOn
        prefs.edit()
            .putString(KEY_SELECTED_SCENE, WallpaperScene.CUSTOM_IWALL.id)
            .putString(KEY_CUSTOM_PACK_ID, cleanId)
            .putBoolean(KEY_CUSTOM_LAMP_ON, lamp)
            .apply()
        _configFlow.value = _configFlow.value.copy(
            selectedScene = WallpaperScene.CUSTOM_IWALL,
            customPackId = cleanId,
            customLampOn = lamp,
        )
    }

    fun setCustomLampOn(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_CUSTOM_LAMP_ON, enabled).apply()
        _configFlow.value = _configFlow.value.copy(customLampOn = enabled)
    }

    fun setCafeLampManual(enabled: Boolean, nowMs: Long = System.currentTimeMillis()) {
        val current = readConfig()
        val until = if (current.cafeAutoScheduleEnabled) {
            CafeLampSchedule.nextScheduledChangeMs(
                nowMs = nowMs,
                onMinutes = current.cafeLampOnMinutes,
                offMinutes = current.cafeLampOffMinutes,
            )
        } else {
            0L
        }
        prefs.edit()
            .putBoolean(KEY_CAFE_LAMP_ON, enabled)
            .putLong(KEY_CAFE_OVERRIDE_UNTIL, until)
            .apply()
        _configFlow.value = _configFlow.value.copy(
            cafeLampOn = enabled,
            cafeManualOverrideUntilMs = until,
        )
    }

    fun setCafeBoardText(text: String) {
        val clean = text.replace("\n", " ").trim().take(WallpaperConfig.MAX_CAFE_BOARD_CHARS)
        prefs.edit().putString(KEY_CAFE_BOARD_TEXT, clean).apply()
        _configFlow.value = _configFlow.value.copy(cafeBoardText = clean)
    }

    fun setCafeCity(name: String, latitude: Double, longitude: Double) {
        prefs.edit()
            .putString(KEY_CAFE_CITY_NAME, name.trim())
            .putString(KEY_CAFE_LAT, if (latitude.isNaN()) null else latitude.toString())
            .putString(KEY_CAFE_LON, if (longitude.isNaN()) null else longitude.toString())
            .apply()
        _configFlow.value = _configFlow.value.copy(
            cafeCityName = name.trim(),
            cafeLatitude = latitude,
            cafeLongitude = longitude,
        )
    }

    fun setCafeClockPosition(xFraction: Float, yFraction: Float) {
        val cx = xFraction.coerceIn(WallpaperConfig.MIN_CAFE_CLOCK_X, WallpaperConfig.MAX_CAFE_CLOCK_X)
        val cy = yFraction.coerceIn(WallpaperConfig.MIN_CAFE_CLOCK_Y, WallpaperConfig.MAX_CAFE_CLOCK_Y)
        prefs.edit()
            .putFloat(KEY_CAFE_CLOCK_X, cx)
            .putFloat(KEY_CAFE_CLOCK_Y, cy)
            .apply()
        _configFlow.value = _configFlow.value.copy(
            cafeClockXFraction = cx,
            cafeClockYFraction = cy,
        )
    }

    fun clearExpiredCafeOverride(nowMs: Long = System.currentTimeMillis()) {
        val current = readConfig()
        if (current.cafeManualOverrideUntilMs in 1..nowMs) {
            prefs.edit().putLong(KEY_CAFE_OVERRIDE_UNTIL, 0L).apply()
            _configFlow.value = _configFlow.value.copy(cafeManualOverrideUntilMs = 0L)
        }
    }

    fun update(transform: (WallpaperConfig) -> WallpaperConfig) {
        val next = transform(readConfig())
        val safePageCount = next.homePageCount
            .coerceIn(ClockPageVisibility.MIN_HOME_PAGES, ClockPageVisibility.MAX_HOME_PAGES)
        val safePages = next.visibleClockPages.filter { it in 1..safePageCount }.toSortedSet()
        val safeBoardText = next.cafeBoardText.take(WallpaperConfig.MAX_CAFE_BOARD_CHARS)
        val normalized = next.copy(
            homePageCount = safePageCount,
            visibleClockPages = safePages,
            cafeBoardText = safeBoardText,
            cafeLampOnMinutes = next.cafeLampOnMinutes.coerceIn(0, 1439),
            cafeLampOffMinutes = next.cafeLampOffMinutes.coerceIn(0, 1439),
            cafeClockXFraction = next.cafeClockXFraction.coerceIn(
                WallpaperConfig.MIN_CAFE_CLOCK_X,
                WallpaperConfig.MAX_CAFE_CLOCK_X,
            ),
            cafeClockYFraction = next.cafeClockYFraction.coerceIn(
                WallpaperConfig.MIN_CAFE_CLOCK_Y,
                WallpaperConfig.MAX_CAFE_CLOCK_Y,
            ),
        )
        prefs.edit()
            .putString(KEY_SELECTED_SCENE, normalized.selectedScene.id)
            .putBoolean(KEY_LAMP_ON, normalized.lampOn)
            .putString(KEY_CLOCK_STYLE, normalized.clockStyle.id)
            .putString(KEY_CLOCK_VISIBILITY, normalized.clockVisibilityMode.id)
            .putBoolean(KEY_SHOW_LOCKSCREEN_CLOCK, normalized.showClockOnLockscreen)
            .putInt(KEY_HOME_PAGE_COUNT, normalized.homePageCount)
            .putString(KEY_VISIBLE_CLOCK_PAGES, ClockPageVisibility.serializePages(normalized.visibleClockPages))
            .putBoolean(KEY_USE_24H, normalized.use24Hour)
            .putBoolean(KEY_SHOW_DATE, normalized.showDate)
            .putFloat(KEY_CLOCK_HEIGHT, normalized.clockHeightFraction)
            .putFloat(KEY_CLOCK_SCALE, normalized.clockScale)
            .putFloat(KEY_FLICKER, normalized.flickerIntensity)
            .putBoolean(KEY_DUST_MOTES, normalized.dustMotesEnabled)
            .putBoolean(KEY_SWITCH_SOUND, normalized.switchSoundEnabled)
            .putBoolean(KEY_SHAKE_TOGGLE, normalized.shakeToToggleEnabled)
            .putFloat(KEY_PARALLAX_DEPTH, normalized.parallaxDepth)
            .putFloat(KEY_SHAKE_BOUNCE, normalized.shakeBounce)
            .putBoolean(KEY_UNLOCK_ZOOM, normalized.unlockZoomEnabled)
            .putString(KEY_CAFE_BOARD_TEXT, normalized.cafeBoardText)
            .putBoolean(KEY_CAFE_AUTO_SCHEDULE, normalized.cafeAutoScheduleEnabled)
            .putInt(KEY_CAFE_LAMP_ON_MIN, normalized.cafeLampOnMinutes)
            .putInt(KEY_CAFE_LAMP_OFF_MIN, normalized.cafeLampOffMinutes)
            .putBoolean(KEY_CAFE_LAMP_ON, normalized.cafeLampOn)
            .putLong(KEY_CAFE_OVERRIDE_UNTIL, normalized.cafeManualOverrideUntilMs)
            .putString(KEY_CAFE_CITY_NAME, normalized.cafeCityName)
            .putString(KEY_CAFE_LAT, if (normalized.cafeLatitude.isNaN()) null else normalized.cafeLatitude.toString())
            .putString(KEY_CAFE_LON, if (normalized.cafeLongitude.isNaN()) null else normalized.cafeLongitude.toString())
            .putBoolean(KEY_CAFE_SHOW_WEATHER_TEXT, normalized.cafeShowWeatherText)
            .putString(KEY_CAFE_WEATHER_PREVIEW, normalized.cafeWeatherPreviewMode.id)
            .putString(KEY_CAFE_SUNLIGHT_MODE, normalized.cafeSunlightMode.id)
            .putString(KEY_CAFE_TIME_PREVIEW, normalized.cafeTimePreview.id)
            .putFloat(KEY_CAFE_CLOCK_X, normalized.cafeClockXFraction)
            .putFloat(KEY_CAFE_CLOCK_Y, normalized.cafeClockYFraction)
            .putBoolean(KEY_CAFE_SHOW_CAT, normalized.cafeShowCat)
            .putString(KEY_CUSTOM_PACK_ID, normalized.customPackId)
            .putBoolean(KEY_CUSTOM_LAMP_ON, normalized.customLampOn)
            .apply()
        _configFlow.value = normalized
    }

    fun resetDefaults() {
        val current = readConfig()
        val defaults = WallpaperConfig(
            selectedScene = current.selectedScene,
            lampOn = current.lampOn,
            cafeLampOn = current.cafeLampOn,
            cafeCityName = current.cafeCityName,
            cafeLatitude = current.cafeLatitude,
            cafeLongitude = current.cafeLongitude,
            customPackId = current.customPackId,
            customLampOn = current.customLampOn,
        )
        update { defaults }
    }

    companion object {
        const val PREFS_NAME = "studyglow_wallpaper_prefs"
        private const val KEY_SELECTED_SCENE = "selected_scene"
        private const val KEY_LAMP_ON = "lamp_on"
        private const val KEY_CLOCK_STYLE = "clock_style"
        private const val KEY_CLOCK_VISIBILITY = "clock_visibility_mode"
        private const val KEY_SHOW_LOCKSCREEN_CLOCK = "show_lockscreen_clock"
        private const val KEY_HOME_PAGE_COUNT = "home_page_count"
        private const val KEY_VISIBLE_CLOCK_PAGES = "visible_clock_pages"
        private const val KEY_DETECTED_LAUNCHER_PAGES = "detected_launcher_pages"
        private const val KEY_USE_24H = "use_24h"
        private const val KEY_SHOW_DATE = "show_date"
        private const val KEY_CLOCK_HEIGHT = "clock_height"
        private const val KEY_CLOCK_SCALE = "clock_scale"
        private const val KEY_FLICKER = "flicker_intensity"
        private const val KEY_DUST_MOTES = "dust_motes"
        private const val KEY_SWITCH_SOUND = "switch_sound"
        private const val KEY_SHAKE_TOGGLE = "shake_to_toggle"
        private const val KEY_PARALLAX_DEPTH = "parallax_depth"
        private const val KEY_SHAKE_BOUNCE = "shake_bounce"
        private const val KEY_UNLOCK_ZOOM = "unlock_zoom"

        private const val KEY_CAFE_BOARD_TEXT = "cafe_board_text"
        private const val KEY_CAFE_AUTO_SCHEDULE = "cafe_auto_schedule"
        private const val KEY_CAFE_LAMP_ON_MIN = "cafe_lamp_on_min"
        private const val KEY_CAFE_LAMP_OFF_MIN = "cafe_lamp_off_min"
        private const val KEY_CAFE_LAMP_ON = "cafe_lamp_on"
        private const val KEY_CAFE_OVERRIDE_UNTIL = "cafe_manual_override_until"
        private const val KEY_CAFE_CITY_NAME = "cafe_city_name"
        private const val KEY_CAFE_LAT = "cafe_lat"
        private const val KEY_CAFE_LON = "cafe_lon"
        private const val KEY_CAFE_SHOW_WEATHER_TEXT = "cafe_show_weather_text"
        private const val KEY_CAFE_WEATHER_PREVIEW = "cafe_weather_preview"
        private const val KEY_CAFE_SUNLIGHT_MODE = "cafe_sunlight_mode"
        private const val KEY_CAFE_TIME_PREVIEW = "cafe_time_preview"
        private const val KEY_CAFE_CLOCK_X = "cafe_clock_x"
        private const val KEY_CAFE_CLOCK_Y = "cafe_clock_y"
        private const val KEY_CAFE_SHOW_CAT = "cafe_show_cat"
        private const val KEY_CUSTOM_PACK_ID = "custom_pack_id"
        private const val KEY_CUSTOM_LAMP_ON = "custom_lamp_on"
    }
}
