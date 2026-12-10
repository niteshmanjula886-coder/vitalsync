package com.simats.vitalsync.data.sensor

import android.content.Context
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Compact weather snapshot captured for outdoor Cycling, Running, and Walking activities.
 */
data class ActivityWeatherSnapshot(
    val temperatureC: Double,
    val apparentTemperatureC: Double,
    val humidityPercent: Int,
    val windSpeedKmh: Double,
    val weatherCode: Int,
    val conditionLabel: String,
    val fetchedAtMs: Long,
    val latitude: Double,
    val longitude: Double
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("temperatureC", temperatureC)
        put("apparentTemperatureC", apparentTemperatureC)
        put("humidityPercent", humidityPercent)
        put("windSpeedKmh", windSpeedKmh)
        put("weatherCode", weatherCode)
        put("conditionLabel", conditionLabel)
        put("fetchedAtMs", fetchedAtMs)
        put("latitude", latitude)
        put("longitude", longitude)
    }

    companion object {
        fun fromJson(obj: JSONObject?): ActivityWeatherSnapshot? {
            if (obj == null || !obj.has("temperatureC")) return null
            return try {
                val temp = obj.getDouble("temperatureC")
                val code = obj.optInt("weatherCode", 0)
                ActivityWeatherSnapshot(
                    temperatureC = temp,
                    apparentTemperatureC = obj.optDouble("apparentTemperatureC", temp),
                    humidityPercent = obj.optInt("humidityPercent", 0).coerceIn(0, 100),
                    windSpeedKmh = obj.optDouble("windSpeedKmh", 0.0),
                    weatherCode = code,
                    conditionLabel = obj.optString("conditionLabel", "").ifBlank {
                        OpenMeteoWeatherService.wmoCodeToCondition(code)
                    },
                    fetchedAtMs = obj.optLong("fetchedAtMs", 0L),
                    latitude = obj.optDouble("latitude", 0.0),
                    longitude = obj.optDouble("longitude", 0.0)
                )
            } catch (_: Exception) {
                null
            }
        }

        fun fromJsonString(jsonStr: String?): ActivityWeatherSnapshot? {
            if (jsonStr.isNullOrBlank()) return null
            return try {
                fromJson(JSONObject(jsonStr))
            } catch (_: Exception) {
                null
            }
        }
    }
}

/**
 * Compact air quality snapshot (US AQI and PM2.5) captured for outdoor activities.
 */
data class ActivityAirQualitySnapshot(
    val usAqi: Int,
    val pm25: Double,
    val categoryLabel: String,
    val fetchedAtMs: Long,
    val latitude: Double,
    val longitude: Double
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("usAqi", usAqi)
        put("pm25", pm25)
        put("categoryLabel", categoryLabel)
        put("fetchedAtMs", fetchedAtMs)
        put("latitude", latitude)
        put("longitude", longitude)
    }

    companion object {
        fun fromJson(obj: JSONObject?): ActivityAirQualitySnapshot? {
            if (obj == null || (!obj.has("usAqi") && !obj.has("pm25"))) return null
            return try {
                val aqi = obj.optInt("usAqi", 0).coerceAtLeast(0)
                val pm25Val = obj.optDouble("pm25", 0.0).coerceAtLeast(0.0)
                ActivityAirQualitySnapshot(
                    usAqi = aqi,
                    pm25 = pm25Val,
                    categoryLabel = obj.optString("categoryLabel", "").ifBlank {
                        OpenMeteoWeatherService.aqiCategoryLabel(aqi)
                    },
                    fetchedAtMs = obj.optLong("fetchedAtMs", 0L),
                    latitude = obj.optDouble("latitude", 0.0),
                    longitude = obj.optDouble("longitude", 0.0)
                )
            } catch (_: Exception) {
                null
            }
        }

        fun fromJsonString(jsonStr: String?): ActivityAirQualitySnapshot? {
            if (jsonStr.isNullOrBlank()) return null
            return try {
                fromJson(JSONObject(jsonStr))
            } catch (_: Exception) {
                null
            }
        }
    }
}

/**
 * Zero-API-key Open-Meteo current weather fetcher with a 20-minute local SharedPreferences cache.
 */
object OpenMeteoWeatherService {

    const val CACHE_TTL_MS = 20L * 60L * 1000L
    const val CACHE_MAX_DISTANCE_METERS = 2500.0

    private const val PREFS_NAME = "vitalsync_weather_cache"
    private const val KEY_LAST_SNAPSHOT = "last_weather_snapshot"
    private const val KEY_LAST_AQI_SNAPSHOT = "last_air_quality_snapshot"
    private const val USER_AGENT = "VitalSync/1.0 (Android; com.simats.vitalsync)"

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .build()
    }

    fun getCachedWeather(context: Context): ActivityWeatherSnapshot? {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return ActivityWeatherSnapshot.fromJsonString(prefs.getString(KEY_LAST_SNAPSHOT, null))
    }

    private fun saveCachedWeather(context: Context, snapshot: ActivityWeatherSnapshot) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putString(KEY_LAST_SNAPSHOT, snapshot.toJson().toString()).apply()
    }

    fun getCachedAirQuality(context: Context): ActivityAirQualitySnapshot? {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return ActivityAirQualitySnapshot.fromJsonString(prefs.getString(KEY_LAST_AQI_SNAPSHOT, null))
    }

    private fun saveCachedAirQuality(context: Context, snapshot: ActivityAirQualitySnapshot) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putString(KEY_LAST_AQI_SNAPSHOT, snapshot.toJson().toString()).apply()
    }

    /**
     * Fetches current weather for [lat], [lon], returning cached data when within TTL + proximity,
     * or falling back to cached data (or null) when offline/failing.
     */
    suspend fun fetchCurrentWeather(
        context: Context,
        lat: Double,
        lon: Double
    ): ActivityWeatherSnapshot? = withContext(Dispatchers.IO) {
        if (!lat.isFinite() || !lon.isFinite()) return@withContext getCachedWeather(context)

        val cached = getCachedWeather(context)
        if (cached != null && isCacheValid(cached, lat, lon)) {
            return@withContext cached
        }

        val url = String.format(
            Locale.US,
            "https://api.open-meteo.com/v1/forecast?latitude=%.5f&longitude=%.5f&current=temperature_2m,relative_humidity_2m,apparent_temperature,weather_code,wind_speed_10m&wind_speed_unit=kmh&timezone=auto",
            lat,
            lon
        )

        return@withContext try {
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", USER_AGENT)
                .get()
                .build()

            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return@withContext cached
                }
                val body = response.body?.string() ?: return@withContext cached
                val parsed = parseOpenMeteoResponse(body, lat, lon)
                if (parsed != null) {
                    saveCachedWeather(context, parsed)
                    parsed
                } else {
                    cached
                }
            }
        } catch (_: Exception) {
            cached
        }
    }

    fun isCacheValid(
        snapshot: ActivityWeatherSnapshot,
        lat: Double,
        lon: Double,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        val ageMs = nowMs - snapshot.fetchedAtMs
        if (ageMs < 0L || ageMs >= CACHE_TTL_MS) return false
        return haversineMeters(snapshot.latitude, snapshot.longitude, lat, lon) <= CACHE_MAX_DISTANCE_METERS
    }

    fun isAirQualityCacheValid(
        snapshot: ActivityAirQualitySnapshot,
        lat: Double,
        lon: Double,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        val ageMs = nowMs - snapshot.fetchedAtMs
        if (ageMs < 0L || ageMs >= CACHE_TTL_MS) return false
        return haversineMeters(snapshot.latitude, snapshot.longitude, lat, lon) <= CACHE_MAX_DISTANCE_METERS
    }

    /**
     * Fetches current US AQI and PM2.5 from Open-Meteo's free Air Quality API for [lat], [lon],
     * respecting the 20-minute TTL + 2.5km proximity cache and degrading cleanly when offline.
     */
    suspend fun fetchCurrentAirQuality(
        context: Context,
        lat: Double,
        lon: Double
    ): ActivityAirQualitySnapshot? = withContext(Dispatchers.IO) {
        if (!lat.isFinite() || !lon.isFinite()) return@withContext getCachedAirQuality(context)

        val cached = getCachedAirQuality(context)
        if (cached != null && isAirQualityCacheValid(cached, lat, lon)) {
            return@withContext cached
        }

        val url = String.format(
            Locale.US,
            "https://air-quality-api.open-meteo.com/v1/air-quality?latitude=%.5f&longitude=%.5f&current=us_aqi,pm2_5&timezone=auto",
            lat,
            lon
        )

        return@withContext try {
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", USER_AGENT)
                .get()
                .build()

            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return@withContext cached
                }
                val body = response.body?.string() ?: return@withContext cached
                val parsed = parseOpenMeteoAirQualityResponse(body, lat, lon)
                if (parsed != null) {
                    saveCachedAirQuality(context, parsed)
                    parsed
                } else {
                    cached
                }
            }
        } catch (_: Exception) {
            cached
        }
    }

    fun parseOpenMeteoAirQualityResponse(
        responseBody: String,
        lat: Double,
        lon: Double,
        nowMs: Long = System.currentTimeMillis()
    ): ActivityAirQualitySnapshot? {
        return try {
            val root = JsonParser.parseString(responseBody).asJsonObject
            val current = root.getAsJsonObject("current") ?: return null
            val aqiEl = current.get("us_aqi")
            val pm25El = current.get("pm2_5")
            if ((aqiEl == null || aqiEl.isJsonNull) && (pm25El == null || pm25El.isJsonNull)) {
                return null
            }
            val aqi = if (aqiEl != null && !aqiEl.isJsonNull) aqiEl.asInt.coerceAtLeast(0) else 0
            val pm25 = if (pm25El != null && !pm25El.isJsonNull) pm25El.asDouble.coerceAtLeast(0.0) else 0.0
            ActivityAirQualitySnapshot(
                usAqi = aqi,
                pm25 = pm25,
                categoryLabel = aqiCategoryLabel(aqi),
                fetchedAtMs = nowMs,
                latitude = lat,
                longitude = lon
            )
        } catch (_: Exception) {
            null
        }
    }

    fun aqiCategoryLabel(usAqi: Int): String = when {
        usAqi <= 50 -> "Good"
        usAqi <= 100 -> "Moderate"
        usAqi <= 150 -> "Sensitive"
        usAqi <= 200 -> "Unhealthy"
        usAqi <= 300 -> "Very Unhealthy"
        else -> "Hazardous"
    }

    fun parseOpenMeteoResponse(
        responseBody: String,
        lat: Double,
        lon: Double,
        nowMs: Long = System.currentTimeMillis()
    ): ActivityWeatherSnapshot? {
        return try {
            val root = JsonParser.parseString(responseBody).asJsonObject
            val current = root.getAsJsonObject("current") ?: return null
            val tempEl = current.get("temperature_2m") ?: return null
            if (tempEl.isJsonNull) return null
            val temp = tempEl.asDouble
            val apparentEl = current.get("apparent_temperature")
            val apparent = if (apparentEl != null && !apparentEl.isJsonNull) apparentEl.asDouble else temp
            val humidityEl = current.get("relative_humidity_2m")
            val humidity = if (humidityEl != null && !humidityEl.isJsonNull) humidityEl.asInt.coerceIn(0, 100) else 0
            val windEl = current.get("wind_speed_10m")
            val wind = if (windEl != null && !windEl.isJsonNull) windEl.asDouble else 0.0
            val codeEl = current.get("weather_code")
            val code = if (codeEl != null && !codeEl.isJsonNull) codeEl.asInt else 0
            ActivityWeatherSnapshot(
                temperatureC = temp,
                apparentTemperatureC = apparent,
                humidityPercent = humidity,
                windSpeedKmh = wind,
                weatherCode = code,
                conditionLabel = wmoCodeToCondition(code),
                fetchedAtMs = nowMs,
                latitude = lat,
                longitude = lon
            )
        } catch (_: Exception) {
            null
        }
    }

    fun wmoCodeToCondition(code: Int): String = when (code) {
        0 -> "Clear"
        1 -> "Mainly Clear"
        2 -> "Partly Cloudy"
        3 -> "Overcast"
        45, 48 -> "Fog"
        51, 53, 55, 56, 57 -> "Drizzle"
        61, 63, 65, 66, 67 -> "Rain"
        71, 73, 75, 77 -> "Snow"
        80, 81, 82 -> "Showers"
        85, 86 -> "Snow Showers"
        95, 96, 99 -> "Thunderstorm"
        else -> "Fair"
    }

    internal fun haversineMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6371000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2.0) * sin(dLat / 2.0) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
            sin(dLon / 2.0) * sin(dLon / 2.0)
        val c = 2.0 * atan2(sqrt(a), sqrt(1.0 - a))
        return r * c
    }
}
