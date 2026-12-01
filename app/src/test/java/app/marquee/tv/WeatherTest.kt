package app.marquee.tv

import app.marquee.tv.net.Http
import app.marquee.tv.weather.Sky
import app.marquee.tv.weather.WeatherRepo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

/** The backup forecast (MET Norway), used when Open-Meteo is down. */
class WeatherTest {
    private fun hour(time: String, temp: Double, symbol: String, rain: Double = 0.0) =
        """{"time":"$time","data":{"instant":{"details":{"air_temperature":$temp,"wind_speed":5.0}},"next_1_hours":{"summary":{"symbol_code":"$symbol"},"details":{"precipitation_amount":$rain}}}}"""

    @Test fun backupForecastReadsAsMarquees() {
        val json = """{"geometry":{"coordinates":[-73.95,40.65,14]},"properties":{"timeseries":[
            ${hour("2026-12-01T17:00:00Z", 4.0, "partlycloudy_day")}, ${hour("2026-12-01T18:00:00Z", 5.0, "fair_day")},
            ${hour("2026-12-01T19:00:00Z", 6.4, "cloudy")}, ${hour("2026-12-01T20:00:00Z", 6.0, "lightrain", 0.6)},
            ${hour("2026-12-01T21:00:00Z", 5.0, "heavyrainandthunder", 4.0)}, ${hour("2026-12-01T22:00:00Z", 3.0, "lightsnowshowers_night", 0.3)},
            ${hour("2026-12-01T23:00:00Z", 1.0, "clearsky_night")}, ${hour("2026-12-02T12:00:00Z", -6.0, "fog")},
            {"time":"2026-12-03T00:00:00Z","data":{"instant":{"details":{}}}}]}}"""
        val w = WeatherRepo.fromMetNorway(Http.json.parseToJsonElement(json), fahrenheit = true, now = Instant.parse("2026-12-01T18:20:00Z"), zone = ZoneId.of("America/New_York"))!!
        // 1:20 PM in New York: the 1 PM hour is "now" (5°C = 41°F); today runs to 6 PM local, so tomorrow's -6° is not today's low.
        assertEquals(listOf(41, 44, 34), listOf(w.temp, w.high, w.low))
        assertEquals(listOf(Sky.PARTLY, true, "Mostly clear"), listOf(w.sky, w.isDay, w.summary))
        assertEquals(listOf("2 PM", "3 PM", "4 PM", "5 PM", "6 PM"), w.hourly.map { it.label })
        assertEquals(listOf(Sky.CLOUDY, Sky.RAIN, Sky.STORM, Sky.SNOW, Sky.CLEAR), w.hourly.map { it.sky })
        assertEquals(70, w.precipNextHours)
        assertEquals(18.0, w.windKph, 0.01)
        assertEquals(14.0, w.elevationM!!, 0.01)
        // In Celsius, and an answer with no hours in it is no forecast.
        assertEquals(5, WeatherRepo.fromMetNorway(Http.json.parseToJsonElement(json), false, Instant.parse("2026-12-01T18:20:00Z"), ZoneId.of("UTC"))!!.temp)
        assertNull(WeatherRepo.fromMetNorway(Http.json.parseToJsonElement("""{"properties":{"timeseries":[]}}"""), true))
    }
}
