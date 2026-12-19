package ro.ceasvremea.app

import android.content.Context
import android.content.SharedPreferences

data class Place(val name: String, val lat: Double, val lon: Double)

/** All settings in one place. */
class Prefs(context: Context) {
    private val p: SharedPreferences = context.applicationContext.getSharedPreferences("ceas", Context.MODE_PRIVATE)

    var place: Place?
        get() {
            val name = p.getString("place_name", null) ?: return null
            return Place(name, p.getFloat("place_lat", 0f).toDouble(), p.getFloat("place_lon", 0f).toDouble())
        }
        set(v) {
            p.edit().apply {
                if (v == null) {
                    remove("place_name")
                } else {
                    putString("place_name", v.name)
                    putFloat("place_lat", v.lat.toFloat())
                    putFloat("place_lon", v.lon.toFloat())
                }
            }.apply()
        }

    /** "auto", "day", "night" */
    var nightMode: String
        get() = p.getString("night_mode", "auto") ?: "auto"
        set(v) = p.edit().putString("night_mode", v).apply()

    var nightStart: Int
        get() = p.getInt("night_start", 22)
        set(v) = p.edit().putInt("night_start", v).apply()

    var nightEnd: Int
        get() = p.getInt("night_end", 7)
        set(v) = p.edit().putInt("night_end", v).apply()

    var startOnBoot: Boolean
        get() = p.getBoolean("start_on_boot", false)
        set(v) = p.edit().putBoolean("start_on_boot", v).apply()

    var keepScreenOn: Boolean
        get() = p.getBoolean("keep_screen_on", true)
        set(v) = p.edit().putBoolean("keep_screen_on", v).apply()

    var showSeconds: Boolean
        get() = p.getBoolean("show_seconds", true)
        set(v) = p.edit().putBoolean("show_seconds", v).apply()

    var lastAnm: String?
        get() = p.getString("cache_anm", null)
        set(v) = p.edit().putString("cache_anm", v).apply()

    var lastForecast: String?
        get() = p.getString("cache_forecast", null)
        set(v) = p.edit().putString("cache_forecast", v).apply()

    var lastStations: String?
        get() = p.getString("cache_stations", null)
        set(v) = p.edit().putString("cache_stations", v).apply()

    var favorites: Set<String>
        get() = p.getStringSet("favorites", emptySet())?.toSet() ?: emptySet()
        set(v) = p.edit().putStringSet("favorites", v).apply()

    var lastStation: String?
        get() = p.getString("last_station", null)
        set(v) = p.edit().putString("last_station", v).apply()
}
