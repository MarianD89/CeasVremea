package ro.ceasvremea.app

import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Locale
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

/** Live observation from the nearest ANM weather station. */
data class Observation(
    val station: String,
    val distanceKm: Double,
    val updated: String?,
    val tempC: Double?,
    val humidity: Int?,
    val wind: String?,
    val pressure: String?,
    val sky: String?,
    val phenomenon: String?,
    val snow: String?,
)

data class Day(val dateMillis: Long, val code: Int, val max: Double, val min: Double, val precipProb: Int?)

data class Forecast(
    val code: Int?,
    val isDay: Boolean,
    val tempC: Double?,
    val apparentC: Double?,
    val humidity: Int?,
    val windKmh: Double?,
    val days: List<Day>,
)

data class Weather(val obs: Observation?, val forecast: Forecast?)

object WeatherApi {
    private const val ANM_URL = "https://www.meteoromania.ro/wp-json/meteoapi/v2/starea-vremii"

    private fun fmt(d: Double) = String.format(Locale.US, "%.4f", d)

    // ---------------- ANM ----------------

    fun fetchAnmRaw(): String = Net.get(ANM_URL)

    /** Nearest ANM station (max 80 km) to the given place. */
    fun parseAnm(raw: String, place: Place): Observation? {
        val features = JSONObject(raw).optJSONArray("features") ?: return null
        var best: Observation? = null
        for (i in 0 until features.length()) {
            val f = features.optJSONObject(i) ?: continue
            val coords = f.optJSONObject("geometry")?.optJSONArray("coordinates") ?: continue
            val x = coords.optString(0).toDoubleOrNull() ?: continue
            val y = coords.optString(1).toDoubleOrNull() ?: continue
            // Web Mercator (EPSG:3857) -> degrees
            val lon = x / 6378137.0 * 180.0 / PI
            val lat = (2 * atan(exp(y / 6378137.0)) - PI / 2) * 180.0 / PI
            val d = distanceKm(place.lat, place.lon, lat, lon)
            if (d > 80 || (best != null && d >= best.distanceKm)) continue
            val p = f.optJSONObject("properties") ?: continue
            best = Observation(
                station = titleCase(clean(p.optString("nume")) ?: "ANM"),
                distanceKm = d,
                updated = clean(p.optString("actualizat"))?.substringAfter("ora")?.trim()?.let { "ora $it" },
                tempC = clean(p.optString("tempe"))?.toDoubleOrNull(),
                humidity = if (p.has("umezeala")) p.optInt("umezeala", -1).takeIf { it in 0..100 } else null,
                wind = clean(p.optString("vant"))?.replace("directia :", "dinspre")?.replace("  ", " "),
                pressure = clean(p.optString("presiunetext")),
                sky = clean(p.optString("nebulozitate")),
                phenomenon = clean(p.optString("fenomen_e")),
                snow = clean(p.optString("zapada")),
            )
        }
        return best
    }

    private fun clean(s: String?): String? {
        val t = s?.replace("&nbsp;", " ")?.replace("\\/", "/")?.trim() ?: return null
        if (t.isEmpty() || t.equals("indisponibil", true) || t == "null") return null
        return t
    }

    private fun titleCase(s: String) = s.lowercase(Locale("ro")).split(' ', '-').joinToString(" ") { w ->
        w.replaceFirstChar { it.titlecase(Locale("ro")) }
    }

    fun distanceKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6371.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2) * sin(dLon / 2)
        return 2 * r * kotlin.math.atan2(sqrt(a), sqrt(1 - a))
    }

    // ---------------- Open-Meteo forecast ----------------

    fun fetchForecastRaw(place: Place): String = Net.get(
        "https://api.open-meteo.com/v1/forecast?latitude=${fmt(place.lat)}&longitude=${fmt(place.lon)}" +
            "&current=temperature_2m,relative_humidity_2m,apparent_temperature,is_day,weather_code,wind_speed_10m" +
            "&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max" +
            "&timezone=auto&forecast_days=7"
    )

    fun parseForecast(raw: String): Forecast? {
        val o = JSONObject(raw)
        val cur = o.optJSONObject("current")
        val daily = o.optJSONObject("daily") ?: return null
        val times = daily.optJSONArray("time") ?: JSONArray()
        val codes = daily.optJSONArray("weather_code")
        val max = daily.optJSONArray("temperature_2m_max")
        val min = daily.optJSONArray("temperature_2m_min")
        val prob = daily.optJSONArray("precipitation_probability_max")
        val df = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val days = (0 until times.length()).mapNotNull { i ->
            val date = runCatching { df.parse(times.getString(i))?.time }.getOrNull() ?: return@mapNotNull null
            Day(
                dateMillis = date,
                code = codes?.optInt(i, 0) ?: 0,
                max = max?.optDouble(i, Double.NaN) ?: Double.NaN,
                min = min?.optDouble(i, Double.NaN) ?: Double.NaN,
                precipProb = prob?.let { if (it.isNull(i)) null else it.optInt(i) },
            )
        }
        return Forecast(
            code = cur?.let { if (it.has("weather_code")) it.optInt("weather_code") else null },
            isDay = (cur?.optInt("is_day", 1) ?: 1) == 1,
            tempC = cur?.optDouble("temperature_2m", Double.NaN)?.takeIf { !it.isNaN() },
            apparentC = cur?.optDouble("apparent_temperature", Double.NaN)?.takeIf { !it.isNaN() },
            humidity = cur?.optInt("relative_humidity_2m", -1)?.takeIf { it >= 0 },
            windKmh = cur?.optDouble("wind_speed_10m", Double.NaN)?.takeIf { !it.isNaN() },
            days = days,
        )
    }

    // ---------------- places ----------------

    fun searchPlaces(query: String): List<Place> {
        val q = URLEncoder.encode(query.trim(), "UTF-8")
        val raw = Net.get("https://geocoding-api.open-meteo.com/v1/search?name=$q&count=15&language=ro&format=json")
        val results = JSONObject(raw).optJSONArray("results") ?: return emptyList()
        val out = ArrayList<Place>()
        for (i in 0 until results.length()) {
            val r = results.optJSONObject(i) ?: continue
            val name = r.optString("name")
            val region = r.optString("admin1").takeIf { it.isNotBlank() }
            val country = r.optString("country_code")
            val label = listOfNotNull(name, region, if (country != "RO") r.optString("country") else null)
                .joinToString(", ")
            out += Place(label, r.optDouble("latitude"), r.optDouble("longitude"))
        }
        // Romanian places first
        return out.sortedBy { if (it.name.contains("România") || !it.name.contains(",") || it.name.split(",").size == 2) 0 else 1 }
    }

    /** Approximate location from the internet connection (for tablets without GPS). */
    fun placeFromIp(): Place? {
        val raw = Net.get("http://ip-api.com/json/?fields=status,city,lat,lon&lang=ro")
        val o = JSONObject(raw)
        if (o.optString("status") != "success") return null
        return Place(o.optString("city").ifBlank { "Locația mea" }, o.optDouble("lat"), o.optDouble("lon"))
    }

    // ---------------- presentation ----------------

    /** WMO weather code -> (emoji, Romanian text). Emoji chosen to exist on Android 4.4. */
    fun describe(code: Int?, isDay: Boolean): Pair<String, String> = when (code) {
        0 -> (if (isDay) "\u2600" else "\uD83C\uDF19") to "Senin"
        1 -> (if (isDay) "\u26C5" else "\uD83C\uDF19") to "Predominant senin"
        2 -> "\u26C5" to "Parțial noros"
        3 -> "\u2601" to "Înnorat"
        45, 48 -> "\uD83C\uDF01" to "Ceață"
        51, 53, 55 -> "\u2614" to "Burniță"
        56, 57 -> "\u2614" to "Burniță înghețată"
        61, 63 -> "\u2614" to "Ploaie"
        65 -> "\u2614" to "Ploaie puternică"
        66, 67 -> "\u2614" to "Ploaie înghețată"
        71, 73, 75, 77 -> "\u2744" to "Ninsoare"
        80, 81, 82 -> "\u2614" to "Averse de ploaie"
        85, 86 -> "\u2744" to "Averse de ninsoare"
        95, 96, 99 -> "\u26A1" to "Furtună"
        else -> "\u2601" to "—"
    }

    /** Black-ice risk: near-freezing and damp, freezing rain/fog, or frost + precipitation in the forecast. */
    fun iceRisk(w: Weather): Boolean {
        val t = w.obs?.tempC ?: w.forecast?.tempC ?: return false
        val hum = w.obs?.humidity ?: w.forecast?.humidity ?: 0
        val phen = (w.obs?.phenomenon ?: "").lowercase()
        if ("polei" in phen || "chiciur" in phen || "gheta" in phen) return true
        val code = w.forecast?.code
        if (code in listOf(56, 57, 66, 67)) return true
        if (t in -4.0..1.5 && hum >= 85) return true
        val today = w.forecast?.days?.firstOrNull()
        if (today != null && today.min <= 0.0 && (today.precipProb ?: 0) >= 50) return true
        return false
    }
}
