package app.marquee.tv.weather

import app.marquee.tv.net.Http
import app.marquee.tv.net.arr
import app.marquee.tv.net.dbl
import app.marquee.tv.net.get
import app.marquee.tv.net.int
import app.marquee.tv.net.str
import app.marquee.tv.net.urlEncode
import java.time.LocalDateTime

enum class Sky { CLEAR, PARTLY, CLOUDY, FOG, RAIN, SNOW, STORM }

data class HourForecast(val label: String, val temp: Int, val sky: Sky)

data class Weather(
    val temp: Int,
    val high: Int,
    val low: Int,
    val sky: Sky,
    val isDay: Boolean,
    val summary: String,
    val hourly: List<HourForecast>,
    val precipNextHours: Int, // max precipitation probability over the next 6 hours
    val windKph: Double = 0.0,
    val sunrise: java.time.LocalTime? = null,
    val sunset: java.time.LocalTime? = null,
    val elevationM: Double? = null,
)

data class Place(val name: String, val region: String, val lat: Double, val lon: Double, val state: String = "")

/**
 * Open-Meteo: free, no key, no tracking. When it is down or overloaded (it answers "The service is overloaded" at
 * times), the forecast comes from MET Norway instead (api.met.no: also free and keyless, worldwide), and failing
 * that from Open-Meteo's last answer if it is under three hours old. So the weather card is only ever empty when
 * the TV has had no connection for hours.
 */
object WeatherRepo {
    suspend fun forecast(lat: Double, lon: Double, fahrenheit: Boolean): Weather =
        runCatching { openMeteo(lat, lon, fahrenheit, staleMinutes = 0) }
            .recoverCatching { metNorway(lat, lon, fahrenheit) }
            .recoverCatching { openMeteo(lat, lon, fahrenheit, staleMinutes = 180) }
            .getOrThrow()

    private suspend fun metNorway(lat: Double, lon: Double, fahrenheit: Boolean): Weather {
        // MET Norway asks for an honest client name and positions to at most four decimals.
        val url = "https://api.met.no/weatherapi/locationforecast/2.0/compact?lat=${"%.4f".format(java.util.Locale.US, lat)}&lon=${"%.4f".format(java.util.Locale.US, lon)}"
        return fromMetNorway(Http.get(url, mapOf("User-Agent" to "Marquee TV launcher (weather)"), cacheMinutes = 30), fahrenheit)
            ?: error("No forecast in MET Norway's answer")
    }

    /** MET Norway's forecast as Marquee's: pure, so it's tested. Times are shown in [zone], the TV's own. */
    fun fromMetNorway(j: kotlinx.serialization.json.JsonElement, fahrenheit: Boolean, now: java.time.Instant = java.time.Instant.now(), zone: java.time.ZoneId = java.time.ZoneId.systemDefault()): Weather? {
        class Hour(val at: java.time.Instant, val temp: Double, val symbol: String, val rain: Double, val wind: Double)
        val hours = j["properties"]["timeseries"].arr.mapNotNull { e ->
            val at = e["time"].str?.let { runCatching { java.time.Instant.parse(it) }.getOrNull() } ?: return@mapNotNull null
            val d = e["data"]
            val next = d["next_1_hours"] ?: d["next_6_hours"] ?: return@mapNotNull null
            Hour(at, d["instant"]["details"]["air_temperature"].dbl ?: return@mapNotNull null, next["summary"]["symbol_code"].str ?: "cloudy",
                next["details"]["precipitation_amount"].dbl ?: 0.0, d["instant"]["details"]["wind_speed"].dbl ?: 0.0)
        }
        if (hours.isEmpty()) return null
        fun deg(c: Double) = Math.round(if (fahrenheit) c * 9 / 5 + 32 else c).toInt()
        fun sky(symbol: String): Sky = symbol.substringBefore('_').let { s ->
            when {
                "thunder" in s -> Sky.STORM
                "snow" in s || "sleet" in s -> Sky.SNOW
                "rain" in s || "drizzle" in s -> Sky.RAIN
                s == "fog" -> Sky.FOG
                s == "clearsky" -> Sky.CLEAR
                s == "fair" || s == "partlycloudy" -> Sky.PARTLY
                else -> Sky.CLOUDY
            }
        }
        val at = hours.indexOfLast { !it.at.isAfter(now) }.coerceAtLeast(0)
        val cur = hours[at]
        val local = now.atZone(zone)
        val day = hours.filter { it.at.atZone(zone).toLocalDate() == local.toLocalDate() }.ifEmpty { hours.take(24) }
        val what = cur.symbol.substringBefore('_')
        return Weather(
            temp = deg(cur.temp), high = deg(maxOf(cur.temp, day.maxOf { it.temp })), low = deg(minOf(cur.temp, day.minOf { it.temp })),
            sky = sky(cur.symbol),
            isDay = when { cur.symbol.endsWith("_day") -> true; cur.symbol.endsWith("_night") -> false; else -> local.hour in 7..17 },
            summary = when (sky(cur.symbol)) {
                Sky.CLEAR -> "Clear"; Sky.PARTLY -> if (what == "fair") "Mostly clear" else "Partly cloudy"; Sky.CLOUDY -> "Overcast"; Sky.FOG -> "Fog"
                Sky.RAIN -> if ("heavy" in what) "Heavy rain" else if ("showers" in what) "Showers" else "Rain"
                Sky.SNOW -> if ("sleet" in what) "Sleet" else "Snow"; Sky.STORM -> "Thunderstorms"
            },
            hourly = hours.drop(at + 1).take(5).map { h ->
                val hr = h.at.atZone(zone).hour
                HourForecast(when { hr == 0 -> "12 AM"; hr < 12 -> "$hr AM"; hr == 12 -> "12 PM"; else -> "${hr - 12} PM" }, deg(h.temp), sky(h.symbol))
            },
            // This service gives amounts, not chances: rain or snow due in the next six hours counts as likely.
            precipNextHours = if (hours.drop(at).take(6).any { it.rain >= 0.2 }) 70 else 0,
            windKph = cur.wind * 3.6,
            elevationM = j["geometry"]["coordinates"][2].dbl,
        )
    }

    private suspend fun openMeteo(lat: Double, lon: Double, fahrenheit: Boolean, staleMinutes: Int): Weather {
        val unit = if (fahrenheit) "fahrenheit" else "celsius"
        val url = "https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon" +
            "&current=temperature_2m,weather_code,is_day,wind_speed_10m&hourly=temperature_2m,weather_code,precipitation_probability" +
            "&daily=temperature_2m_max,temperature_2m_min,sunrise,sunset&forecast_days=2&timezone=auto&temperature_unit=$unit"
        val j = Http.get(url, cacheMinutes = 15, staleMinutes = staleMinutes)
        val cur = j["current"]
        val code = cur["weather_code"].int ?: 0
        val isDay = (cur["is_day"].int ?: 1) == 1
        val times = j["hourly"]["time"].arr.mapNotNull { it.str }
        val temps = j["hourly"]["temperature_2m"].arr.map { it.dbl ?: 0.0 }
        val codes = j["hourly"]["weather_code"].arr.map { it.int ?: 0 }
        val pops = j["hourly"]["precipitation_probability"].arr.map { it.int ?: 0 }
        val now = LocalDateTime.now().withMinute(0).withSecond(0).withNano(0)
        val start = times.indexOfFirst { runCatching { !LocalDateTime.parse(it).isBefore(now) }.getOrDefault(false) }.coerceAtLeast(0)
        val hourly = (start + 1..minOf(start + 5, times.lastIndex)).map { i ->
            val t = LocalDateTime.parse(times[i])
            val h = t.hour
            val label = when { h == 0 -> "12 AM"; h < 12 -> "$h AM"; h == 12 -> "12 PM"; else -> "${h - 12} PM" }
            HourForecast(label, temps[i].toInt(), skyFor(codes[i]))
        }
        val sky = skyFor(code)
        return Weather(
            temp = (cur["temperature_2m"].dbl ?: 0.0).toInt(),
            high = (j["daily"]["temperature_2m_max"][0].dbl ?: 0.0).toInt(),
            low = (j["daily"]["temperature_2m_min"][0].dbl ?: 0.0).toInt(),
            sky = sky,
            isDay = isDay,
            summary = describe(code),
            hourly = hourly,
            precipNextHours = pops.drop(start).take(6).maxOrNull() ?: 0,
            windKph = cur["wind_speed_10m"].dbl ?: 0.0,
            elevationM = j["elevation"].dbl,
            sunrise = j["daily"]["sunrise"][0].str?.let { runCatching { LocalDateTime.parse(it).toLocalTime() }.getOrNull() },
            sunset = j["daily"]["sunset"][0].str?.let { runCatching { LocalDateTime.parse(it).toLocalTime() }.getOrNull() },
        )
    }

    suspend fun searchPlaces(query: String): List<Place> {
        val j = Http.get("https://geocoding-api.open-meteo.com/v1/search?name=${query.urlEncode()}&count=8&language=en&format=json")
        return j["results"].arr.map {
            Place(
                name = it["name"].str ?: "",
                region = listOfNotNull(it["admin1"].str, it["country_code"].str).joinToString(", "),
                lat = it["latitude"].dbl ?: 0.0,
                lon = it["longitude"].dbl ?: 0.0,
                state = it["admin1"].str ?: "",
            )
        }
    }

    fun skyFor(code: Int): Sky = when (code) {
        0 -> Sky.CLEAR
        1, 2 -> Sky.PARTLY
        3 -> Sky.CLOUDY
        45, 48 -> Sky.FOG
        in 51..67, in 80..82 -> Sky.RAIN
        in 71..77, 85, 86 -> Sky.SNOW
        in 95..99 -> Sky.STORM
        else -> Sky.CLOUDY
    }

    private fun describe(code: Int): String = when (code) {
        0 -> "Clear"
        1 -> "Mostly clear"
        2 -> "Partly cloudy"
        3 -> "Overcast"
        45, 48 -> "Fog"
        51, 53, 55 -> "Drizzle"
        56, 57 -> "Freezing drizzle"
        61, 63 -> "Rain"
        65 -> "Heavy rain"
        66, 67 -> "Freezing rain"
        71, 73 -> "Snow"
        75 -> "Heavy snow"
        77 -> "Snow grains"
        80, 81, 82 -> "Showers"
        85, 86 -> "Snow showers"
        95 -> "Thunderstorms"
        96, 99 -> "Storms with hail"
        else -> "Cloudy"
    }
}
