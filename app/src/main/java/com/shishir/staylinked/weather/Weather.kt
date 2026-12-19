package com.shishir.staylinked.weather

import com.google.gson.JsonParser
import com.shishir.staylinked.data.model.WeatherPrefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

data class WeatherSnapshot(
    val tempC: Double,
    val feelsLike: Double,
    val precipProbMax: Int,
    val windKph: Double,
    val uvMax: Double,
    val condition: String,
    val ok: Boolean = true
)

object WeatherClient {
    private val http = OkHttpClient.Builder()
        .callTimeout(12, TimeUnit.SECONDS).build()

    suspend fun fetch(prefs: WeatherPrefs): WeatherSnapshot? = withContext(Dispatchers.IO) {
        try {
            if (prefs.provider == "owm" && prefs.owmKey.isNotBlank()) fetchOwm(prefs)
            else fetchOpenMeteo(prefs)
        } catch (e: Exception) { null }
    }

    private fun get(url: String): String {
        http.newCall(Request.Builder().url(url).build()).execute().use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code}")
            return resp.body?.string() ?: ""
        }
    }

    private fun fetchOpenMeteo(p: WeatherPrefs): WeatherSnapshot {
        val url = "https://api.open-meteo.com/v1/forecast?latitude=${p.lat}&longitude=${p.lon}" +
            "&current=temperature_2m,apparent_temperature,weather_code,wind_speed_10m" +
            "&hourly=precipitation_probability,uv_index&forecast_days=1&timezone=auto"
        val j = JsonParser.parseString(get(url)).asJsonObject
        val cur = j.getAsJsonObject("current")
        val hourly = j.getAsJsonObject("hourly")
        val probs = hourly.getAsJsonArray("precipitation_probability")
        val uvs = hourly.getAsJsonArray("uv_index")
        var maxProb = 0; var maxUv = 0.0
        for (i in 0 until probs.size()) {
            if (!probs[i].isJsonNull) maxProb = maxOf(maxProb, probs[i].asInt)
        }
        for (i in 0 until uvs.size()) {
            if (!uvs[i].isJsonNull) maxUv = maxOf(maxUv, uvs[i].asDouble)
        }
        val code = cur.get("weather_code").asInt
        return WeatherSnapshot(
            tempC = cur.get("temperature_2m").asDouble,
            feelsLike = cur.get("apparent_temperature").asDouble,
            precipProbMax = maxProb,
            windKph = cur.get("wind_speed_10m").asDouble,
            uvMax = maxUv,
            condition = codeText(code)
        )
    }

    private fun fetchOwm(p: WeatherPrefs): WeatherSnapshot {
        val url = "https://api.openweathermap.org/data/2.5/forecast?lat=${p.lat}&lon=${p.lon}" +
            "&appid=${p.owmKey}&units=metric&cnt=8"
        val j = JsonParser.parseString(get(url)).asJsonObject
        val list = j.getAsJsonArray("list")
        var maxProb = 0.0; var maxWind = 0.0; var temp = 25.0; var feels = 25.0; var cond = "Clear"
        for (i in 0 until list.size()) {
            val e = list[i].asJsonObject
            val main = e.getAsJsonObject("main")
            if (i == 0) {
                temp = main.get("temp").asDouble
                feels = main.get("feels_like").asDouble
                cond = e.getAsJsonArray("weather")[0].asJsonObject.get("main").asString
            }
            if (e.has("pop")) maxProb = maxOf(maxProb, e.get("pop").asDouble * 100)
            val wind = e.getAsJsonObject("wind")
            if (wind.has("speed")) maxWind = maxOf(maxWind, wind.get("speed").asDouble * 3.6)
        }
        return WeatherSnapshot(temp, feels, maxProb.toInt(), maxWind, 6.0, cond)
    }

    private fun codeText(code: Int): String = when (code) {
        0 -> "Clear sky"; 1, 2 -> "Partly cloudy"; 3 -> "Overcast"
        45, 48 -> "Fog"; 51, 53, 55, 56, 57 -> "Drizzle"
        61, 63, 65, 66, 67 -> "Rain"; 71, 73, 75, 77 -> "Snow"
        80, 81, 82 -> "Rain showers"; 85, 86 -> "Snow showers"
        95, 96, 99 -> "Thunderstorm"; else -> "Unknown"
    }

    suspend fun searchCity(query: String): List<Pair<String, Pair<Double, Double>>> = withContext(Dispatchers.IO) {
        try {
            val url = "https://geocoding-api.open-meteo.com/v1/search?name=${java.net.URLEncoder.encode(query, "UTF-8")}&count=6&language=en&format=json"
            val j = JsonParser.parseString(get(url)).asJsonObject
            if (!j.has("results")) return@withContext emptyList()
            j.getAsJsonArray("results").map { el ->
                val o = el.asJsonObject
                val name = o.get("name").asString +
                    (if (o.has("admin1")) ", " + o.get("admin1").asString else "") +
                    (if (o.has("country")) ", " + o.get("country").asString else "")
                name to (o.get("latitude").asDouble to o.get("longitude").asDouble)
            }
        } catch (e: Exception) { emptyList() }
    }
}

object WeatherAdvisor {
    /** Personalized, rule-based tips shown before leaving home. */
    fun tips(w: WeatherSnapshot, rules: Map<String, Boolean>): List<String> {
        val tips = mutableListOf<String>()
        fun on(k: String) = rules[k] ?: true
        if (on("umbrella") && (w.precipProbMax >= 40 || w.condition.contains("Rain", true) || w.condition.contains("Drizzle", true)))
            tips.add("Take an umbrella — ${w.precipProbMax}% chance of rain today.")
        if (on("storm") && w.condition.contains("Thunderstorm", true))
            tips.add("Thunderstorms expected — avoid open areas and carry a raincoat.")
        if (on("heat") && (w.feelsLike >= 33 || w.tempC >= 34))
            tips.add("It feels like ${w.feelsLike.toInt()}°C — carry water and wear something light.")
        if (on("cold") && w.tempC <= 15)
            tips.add("Only ${w.tempC.toInt()}°C outside — take a jacket or sweater.")
        if (on("uv") && w.uvMax >= 7)
            tips.add("High UV today (${w.uvMax.toInt()}) — sunscreen or a cap is a good idea.")
        if (on("wind") && w.windKph >= 30)
            tips.add("Strong wind (${w.windKph.toInt()} km/h) — a compact umbrella may flip; prefer a raincoat.")
        return tips
    }
}