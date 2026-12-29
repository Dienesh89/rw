package com.example.wallpaper

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.atomic.AtomicBoolean

enum class WeatherKind(val id: String, val label: String) {
    CLEAR("clear", "Clear"),
    CLOUDY("cloudy", "Cloudy"),
    DRIZZLE("drizzle", "Drizzle"),
    RAIN("rain", "Rain"),
    STORM("storm", "Storm"),
    FOG("fog", "Fog"),
    DUST("dust", "Dust"),
    SNOW("snow", "Snow");

    companion object {
        fun fromId(id: String?): WeatherKind =
            entries.firstOrNull { it.id == id } ?: CLEAR
    }
}

enum class WeatherPreviewMode(val id: String, val label: String) {
    AUTO("auto", "Auto"),
    CLEAR("clear", "Clear"),
    SUMMER("summer", "Summer"),
    RAIN("rain", "Rain"),
    STORM("storm", "Storm"),
    FOG("fog", "Fog"),
    DUST("dust", "Dust"),
    SNOW("snow", "Snow");

    companion object {
        fun fromId(id: String?): WeatherPreviewMode =
            entries.firstOrNull { it.id == id } ?: AUTO
    }
}

enum class CafeSunlightMode(val id: String, val label: String) {
    AUTO("auto", "Auto"),
    BRIGHT("bright", "Bright Sun"),
    HAZY("hazy", "Hazy"),
    MINIMAL("minimal", "Minimal");

    companion object {
        fun fromId(id: String?): CafeSunlightMode =
            entries.firstOrNull { it.id == id } ?: AUTO
    }
}

enum class CafeTimePreview(val id: String, val label: String) {
    AUTO("auto", "Auto"),
    DAY("day", "Day"),
    NIGHT("night", "Night");

    companion object {
        fun fromId(id: String?): CafeTimePreview =
            entries.firstOrNull { it.id == id } ?: AUTO
    }
}

data class CitySearchResult(
    val name: String,
    val region: String,
    val country: String,
    val latitude: Double,
    val longitude: Double,
) {
    val displayName: String
        get() = buildString {
            append(name)
            if (region.isNotBlank() && !region.equals(name, ignoreCase = true)) {
                append(", ")
                append(region)
            }
            if (country.isNotBlank()) {
                append(", ")
                append(country)
            }
        }
}

data class CachedCafeWeather(
    val cityName: String = "",
    val temperatureC: Float = 20f,
    val weatherCode: Int = 0,
    val windSpeedKmh: Float = 6f,
    val isDay: Boolean = true,
    val dustUgM3: Float = 0f,
    val pm10UgM3: Float = 0f,
    val fetchedAtMs: Long = 0L,
) {
    val hasData: Boolean
        get() = fetchedAtMs > 0L

    val conditionKind: WeatherKind
        get() = CafeWeatherThresholds.resolveKind(
            weatherCode = weatherCode,
            temperatureC = temperatureC,
            windSpeedKmh = windSpeedKmh,
            dustUgM3 = dustUgM3,
            pm10UgM3 = pm10UgM3,
        )

    val isColdOrSnow: Boolean
        get() = temperatureC < CafeWeatherThresholds.COLD_TEMP_THRESHOLD_C ||
            CafeWeatherThresholds.isSnowCode(weatherCode)

    val rainIntensity: Float
        get() = CafeWeatherThresholds.rainIntensityForCode(weatherCode)

    val conditionLabel: String
        get() = when {
            conditionKind == WeatherKind.SNOW && !CafeWeatherThresholds.isSnowCode(weatherCode) -> "Cold"
            else -> conditionKind.label
        }
}

/**
 * Named weather & dust thresholds so they are easy to tune in one place.
 */
object CafeWeatherThresholds {
    const val REFRESH_INTERVAL_MS = 30L * 60L * 1000L // 30 minutes
    const val COLD_TEMP_THRESHOLD_C = 10.0f
    const val DUST_THRESHOLD_UG_M3 = 80.0f
    const val PM10_THRESHOLD_UG_M3 = 120.0f
    const val DRY_STRONG_WIND_KMH = 38.0f

    fun isPrecipitationCode(code: Int): Boolean =
        code in 51..67 || code in 71..77 || code in 80..86 || code in 95..99

    fun isSnowCode(code: Int): Boolean =
        code in 71..77 || code in 85..86 || code == 66 || code == 67

    fun isFogCode(code: Int): Boolean = code == 45 || code == 48

    fun isStormCode(code: Int): Boolean = code in 95..99

    fun isDrizzleCode(code: Int): Boolean = code in 51..57

    fun isRainCode(code: Int): Boolean = code in 61..65 || code in 80..82

    fun isCloudyCode(code: Int): Boolean = code in 1..3

    fun rainIntensityForCode(code: Int): Float = when (code) {
        51, 56 -> 0.25f
        53, 55, 57 -> 0.42f
        61, 80 -> 0.55f
        63, 81 -> 0.78f
        65, 82 -> 1.0f
        95, 96, 99 -> 1.0f
        else -> 0f
    }

    fun resolveKind(
        weatherCode: Int,
        temperatureC: Float,
        windSpeedKmh: Float,
        dustUgM3: Float,
        pm10UgM3: Float,
    ): WeatherKind {
        // Snow replaces rain when weather code is snow OR temperature is below 10°C with precipitation/cold
        if (isSnowCode(weatherCode)) return WeatherKind.SNOW
        if (isStormCode(weatherCode)) return WeatherKind.STORM
        if (isRainCode(weatherCode)) {
            return if (temperatureC < COLD_TEMP_THRESHOLD_C) WeatherKind.SNOW else WeatherKind.RAIN
        }
        if (isDrizzleCode(weatherCode)) {
            return if (temperatureC < COLD_TEMP_THRESHOLD_C) WeatherKind.SNOW else WeatherKind.DRIZZLE
        }
        // High dust/PM10 or dry weather with strong wind triggers dust haze
        if (dustUgM3 >= DUST_THRESHOLD_UG_M3 || pm10UgM3 >= PM10_THRESHOLD_UG_M3) {
            return WeatherKind.DUST
        }
        if (!isPrecipitationCode(weatherCode) && !isFogCode(weatherCode) && windSpeedKmh >= DRY_STRONG_WIND_KMH) {
            return WeatherKind.DUST
        }
        if (isFogCode(weatherCode)) return WeatherKind.FOG
        if (temperatureC < COLD_TEMP_THRESHOLD_C) return WeatherKind.SNOW
        if (isCloudyCode(weatherCode)) return WeatherKind.CLOUDY
        return WeatherKind.CLEAR
    }

    fun resolveEffectiveWeather(
        cached: CachedCafeWeather,
        previewMode: WeatherPreviewMode,
        cityFallbackName: String,
        timePreview: CafeTimePreview = CafeTimePreview.AUTO,
    ): EffectiveWeatherState {
        val city = cached.cityName.ifBlank { cityFallbackName }
        val resolvedIsDay: (Boolean) -> Boolean = { naturalDay ->
            when (timePreview) {
                CafeTimePreview.DAY -> true
                CafeTimePreview.NIGHT -> false
                CafeTimePreview.AUTO -> naturalDay
            }
        }
        if (previewMode != WeatherPreviewMode.AUTO) {
            val isDay = resolvedIsDay(cached.isDay)
            return when (previewMode) {
                WeatherPreviewMode.CLEAR -> EffectiveWeatherState(
                    kind = WeatherKind.CLEAR,
                    label = "Clear",
                    cityName = city,
                    temperatureC = if (cached.hasData) cached.temperatureC.coerceAtLeast(24f) else 26f,
                    windSpeedKmh = 8f,
                    rainIntensity = 0f,
                    isDay = isDay,
                    isCold = false,
                )
                WeatherPreviewMode.SUMMER -> EffectiveWeatherState(
                    kind = WeatherKind.CLEAR,
                    label = "Hot Summer",
                    cityName = city,
                    temperatureC = if (cached.hasData) cached.temperatureC.coerceAtLeast(35f) else 37f,
                    windSpeedKmh = 18f,
                    rainIntensity = 0f,
                    isDay = resolvedIsDay(true),
                    isCold = false,
                )
                WeatherPreviewMode.RAIN -> EffectiveWeatherState(
                    kind = WeatherKind.RAIN,
                    label = "Rain",
                    cityName = city,
                    temperatureC = if (cached.hasData) cached.temperatureC.coerceAtLeast(12f) else 15f,
                    windSpeedKmh = 18f,
                    rainIntensity = 0.78f,
                    isDay = isDay,
                    isCold = false,
                )
                WeatherPreviewMode.STORM -> EffectiveWeatherState(
                    kind = WeatherKind.STORM,
                    label = "Storm",
                    cityName = city,
                    temperatureC = if (cached.hasData) cached.temperatureC.coerceAtLeast(11f) else 14f,
                    windSpeedKmh = 36f,
                    rainIntensity = 1.0f,
                    isDay = resolvedIsDay(false),
                    isCold = false,
                )
                WeatherPreviewMode.FOG -> EffectiveWeatherState(
                    kind = WeatherKind.FOG,
                    label = "Fog",
                    cityName = city,
                    temperatureC = if (cached.hasData) cached.temperatureC else 11f,
                    windSpeedKmh = 4f,
                    rainIntensity = 0f,
                    isDay = isDay,
                    isCold = false,
                )
                WeatherPreviewMode.DUST -> EffectiveWeatherState(
                    kind = WeatherKind.DUST,
                    label = "Dust",
                    cityName = city,
                    temperatureC = if (cached.hasData) cached.temperatureC.coerceAtLeast(24f) else 31f,
                    windSpeedKmh = 44f,
                    rainIntensity = 0f,
                    isDay = resolvedIsDay(true),
                    isCold = false,
                )
                WeatherPreviewMode.SNOW -> EffectiveWeatherState(
                    kind = WeatherKind.SNOW,
                    label = "Snow",
                    cityName = city,
                    temperatureC = -1f,
                    windSpeedKmh = 14f,
                    rainIntensity = 0f,
                    isDay = isDay,
                    isCold = true,
                )
                WeatherPreviewMode.AUTO -> error("unreachable")
            }
        }

        if (!cached.hasData) {
            return EffectiveWeatherState(
                kind = WeatherKind.RAIN,
                label = "Rain",
                cityName = city,
                temperatureC = 16f,
                windSpeedKmh = 14f,
                rainIntensity = 0.72f,
                isDay = resolvedIsDay(isLocalDaytime()),
                isCold = false,
                hasLiveTemp = false,
            )
        }

        val kind = cached.conditionKind
        return EffectiveWeatherState(
            kind = kind,
            label = cached.conditionLabel,
            cityName = city,
            temperatureC = cached.temperatureC,
            windSpeedKmh = cached.windSpeedKmh,
            rainIntensity = when (kind) {
                WeatherKind.SNOW -> 0f
                WeatherKind.STORM -> 1.0f
                WeatherKind.RAIN -> cached.rainIntensity.coerceAtLeast(0.55f)
                WeatherKind.DRIZZLE -> cached.rainIntensity.coerceIn(0.22f, 0.45f)
                else -> 0f
            },
            isDay = resolvedIsDay(cached.isDay),
            isCold = cached.isColdOrSnow,
            hasLiveTemp = true,
        )
    }

    private fun isLocalDaytime(): Boolean {
        val hour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
        return hour in 6..17
    }
}

data class EffectiveWeatherState(
    val kind: WeatherKind,
    val label: String,
    val cityName: String,
    val temperatureC: Float,
    val windSpeedKmh: Float,
    val rainIntensity: Float,
    val isDay: Boolean,
    val isCold: Boolean,
    val hasLiveTemp: Boolean = true,
)

/**
 * Lightweight Open-Meteo client (zero API keys, zero location permissions).
 * Caches results in SharedPreferences for offline use and never runs inside draw loops.
 */
class CafeWeatherRepository(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _weatherFlow = MutableStateFlow(readCachedWeather())
    val weatherFlow: StateFlow<CachedCafeWeather> = _weatherFlow.asStateFlow()

    private val refreshInFlight = AtomicBoolean(false)

    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
        _weatherFlow.value = readCachedWeather()
    }

    init {
        prefs.registerOnSharedPreferenceChangeListener(listener)
    }

    fun release() {
        prefs.unregisterOnSharedPreferenceChangeListener(listener)
    }

    fun readCachedWeather(): CachedCafeWeather = CachedCafeWeather(
        cityName = prefs.getString(KEY_CITY_NAME, "") ?: "",
        temperatureC = prefs.getFloat(KEY_TEMP_C, 20f),
        weatherCode = prefs.getInt(KEY_WEATHER_CODE, 0),
        windSpeedKmh = prefs.getFloat(KEY_WIND_KMH, 6f),
        isDay = prefs.getBoolean(KEY_IS_DAY, true),
        dustUgM3 = prefs.getFloat(KEY_DUST, 0f),
        pm10UgM3 = prefs.getFloat(KEY_PM10, 0f),
        fetchedAtMs = prefs.getLong(KEY_FETCHED_AT_MS, 0L),
    )

    fun isStale(nowMs: Long = System.currentTimeMillis()): Boolean {
        val fetched = prefs.getLong(KEY_FETCHED_AT_MS, 0L)
        if (fetched <= 0L) return true
        return (nowMs - fetched) >= CafeWeatherThresholds.REFRESH_INTERVAL_MS
    }

    suspend fun searchCity(query: String): Result<List<CitySearchResult>> = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.length < 2) return@withContext Result.success(emptyList())
        try {
            val encoded = URLEncoder.encode(trimmed, "UTF-8")
            val url = "https://geocoding-api.open-meteo.com/v1/search?name=$encoded&count=5&language=en&format=json"
            val body = httpGet(url)
            val json = JSONObject(body)
            val arr = json.optJSONArray("results") ?: return@withContext Result.success(emptyList())
            val results = ArrayList<CitySearchResult>(arr.length())
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                results.add(
                    CitySearchResult(
                        name = obj.optString("name", trimmed),
                        region = obj.optString("admin1", ""),
                        country = obj.optString("country", ""),
                        latitude = obj.optDouble("latitude", Double.NaN),
                        longitude = obj.optDouble("longitude", Double.NaN),
                    )
                )
            }
            Result.success(results.filter { !it.latitude.isNaN() && !it.longitude.isNaN() })
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }

    suspend fun refreshWeatherIfNeeded(
        cityName: String,
        latitude: Double,
        longitude: Double,
        force: Boolean = false,
    ): Boolean {
        if (cityName.isBlank() || latitude.isNaN() || longitude.isNaN()) return false
        if (!force && !isStale()) return false
        if (!refreshInFlight.compareAndSet(false, true)) return false

        return try {
            withContext(Dispatchers.IO) {
                val forecastUrl = "https://api.open-meteo.com/v1/forecast" +
                    "?latitude=$latitude&longitude=$longitude" +
                    "&current=temperature_2m,weather_code,wind_speed_10m,is_day" +
                    "&timezone=auto"
                val forecastJson = JSONObject(httpGet(forecastUrl))
                val current = forecastJson.optJSONObject("current") ?: return@withContext false

                val tempC = current.optDouble("temperature_2m", 20.0).toFloat()
                val weatherCode = current.optInt("weather_code", 0)
                val windKmh = current.optDouble("wind_speed_10m", 0.0).toFloat()
                val isDay = current.optInt("is_day", 1) == 1

                var dust = 0f
                var pm10 = 0f
                try {
                    val aqUrl = "https://air-quality-api.open-meteo.com/v1/air-quality" +
                        "?latitude=$latitude&longitude=$longitude&current=dust,pm10"
                    val aqJson = JSONObject(httpGet(aqUrl))
                    val aqCurrent = aqJson.optJSONObject("current")
                    if (aqCurrent != null) {
                        dust = aqCurrent.optDouble("dust", 0.0).toFloat()
                        pm10 = aqCurrent.optDouble("pm10", 0.0).toFloat()
                    }
                } catch (_: Throwable) {
                    // Air quality call is optional fallback; preserve main forecast
                    val existing = readCachedWeather()
                    dust = existing.dustUgM3
                    pm10 = existing.pm10UgM3
                }

                val now = System.currentTimeMillis()
                val updated = CachedCafeWeather(
                    cityName = cityName,
                    temperatureC = tempC,
                    weatherCode = weatherCode,
                    windSpeedKmh = windKmh,
                    isDay = isDay,
                    dustUgM3 = dust,
                    pm10UgM3 = pm10,
                    fetchedAtMs = now,
                )
                saveCachedWeather(updated)
                true
            }
        } catch (_: Throwable) {
            false
        } finally {
            refreshInFlight.set(false)
        }
    }

    private fun saveCachedWeather(weather: CachedCafeWeather) {
        prefs.edit()
            .putString(KEY_CITY_NAME, weather.cityName)
            .putFloat(KEY_TEMP_C, weather.temperatureC)
            .putInt(KEY_WEATHER_CODE, weather.weatherCode)
            .putFloat(KEY_WIND_KMH, weather.windSpeedKmh)
            .putBoolean(KEY_IS_DAY, weather.isDay)
            .putFloat(KEY_DUST, weather.dustUgM3)
            .putFloat(KEY_PM10, weather.pm10UgM3)
            .putLong(KEY_FETCHED_AT_MS, weather.fetchedAtMs)
            .apply()
        _weatherFlow.value = weather
    }

    private fun httpGet(urlString: String): String {
        val conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 8000
            readTimeout = 8000
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "StudyGlow-RainyCafe/1.0")
        }
        return try {
            val code = conn.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("HTTP $code")
            }
            BufferedReader(InputStreamReader(conn.inputStream)).use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    companion object {
        const val PREFS_NAME = "studyglow_cafe_weather_cache"
        private const val KEY_CITY_NAME = "city_name"
        private const val KEY_TEMP_C = "temp_c"
        private const val KEY_WEATHER_CODE = "weather_code"
        private const val KEY_WIND_KMH = "wind_kmh"
        private const val KEY_IS_DAY = "is_day"
        private const val KEY_DUST = "dust"
        private const val KEY_PM10 = "pm10"
        private const val KEY_FETCHED_AT_MS = "fetched_at_ms"
    }
}
