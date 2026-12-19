package ro.ceasvremea.app

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.min
import kotlin.math.roundToInt

class MainActivity : Activity() {

    private val ro = Locale("ro", "RO")
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var prefs: Prefs

    private var weather: Weather? = null
    private var weatherTime: Long = 0
    private var weatherError = false

    // views
    private lateinit var root: FrameLayout
    private lateinit var tvPlace: TextView
    private lateinit var tvTime: TextView
    private lateinit var tvSec: TextView
    private lateinit var tvDate: TextView
    private lateinit var tvIcon: TextView
    private lateinit var tvTemp: TextView
    private lateinit var tvDesc: TextView
    private lateinit var tvDetails: TextView
    private lateinit var tvIce: TextView
    private lateinit var tvSource: TextView
    private lateinit var forecastRow: LinearLayout
    private lateinit var tvRadio: TextView
    private lateinit var btnRadio: TextView
    private lateinit var btnNight: TextView
    private lateinit var btnSettings: TextView
    private val allText = mutableListOf<TextView>()

    private var clockSp = 100f
    private var isNightShown: Boolean? = null

    private val radioListener: () -> Unit = { updateRadioBar() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        buildUi()
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
        // show cached data at once
        prefs.place?.let { place -> showWeather(parseCached(place), fromCache = true) }
        if (prefs.place == null) detectPlace(firstRun = true) else refreshWeather()
    }

    override fun onResume() {
        super.onResume()
        applyWindowFlags()
        RadioState.addListener(radioListener)
        updateRadioBar()
        tick.run()
        handler.postDelayed(weatherTimer, 15 * 60_000L)
    }

    override fun onPause() {
        super.onPause()
        RadioState.removeListener(radioListener)
        handler.removeCallbacks(tick)
        handler.removeCallbacks(weatherTimer)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
    }

    // ---------------- timers ----------------

    private val tick = object : Runnable {
        override fun run() {
            updateClock()
            val now = System.currentTimeMillis()
            handler.postDelayed(this, 1000 - now % 1000 + 5)
        }
    }

    private val weatherTimer = object : Runnable {
        override fun run() {
            refreshWeather()
            handler.postDelayed(this, 15 * 60_000L)
        }
    }

    // ---------------- UI ----------------

    private fun dp(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, resources.displayMetrics).roundToInt()

    private fun text(sizeSp: Float, bold: Boolean = false, thin: Boolean = false): TextView {
        val t = TextView(this)
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
        t.typeface = when {
            thin -> Typeface.create("sans-serif-thin", Typeface.NORMAL)
            bold -> Typeface.create("sans-serif", Typeface.BOLD)
            else -> Typeface.create("sans-serif-light", Typeface.NORMAL)
        }
        t.includeFontPadding = false
        allText += t
        return t
    }

    private fun button(label: String, onClick: () -> Unit): TextView {
        val b = text(clockSp * 0.16f + 8f)
        b.text = label
        b.setPadding(dp(14f), dp(6f), dp(14f), dp(6f))
        b.setOnClickListener { onClick() }
        return b
    }

    private fun buildUi() {
        val dm = resources.displayMetrics
        val wDp = dm.widthPixels / dm.density
        val hDp = dm.heightPixels / dm.density
        val land = wDp > hDp
        clockSp = if (land) min(wDp * 0.16f, hDp * 0.32f) else min(wDp * 0.27f, hDp * 0.15f)
        clockSp = clockSp / dm.scaledDensity * dm.density // keep size independent of the font-size setting
        allText.clear()

        root = FrameLayout(this)
        val content = LinearLayout(this)
        content.orientation = LinearLayout.VERTICAL
        content.setPadding(dp(20f), dp(12f), dp(20f), dp(12f))
        root.addView(content, FrameLayout.LayoutParams(-1, -1))

        // top bar
        val top = LinearLayout(this)
        top.orientation = LinearLayout.HORIZONTAL
        top.gravity = Gravity.CENTER_VERTICAL
        tvPlace = text(clockSp * 0.13f + 6f)
        tvPlace.setSingleLine()
        top.addView(tvPlace, LinearLayout.LayoutParams(0, -2, 1f))
        btnRadio = button("\uD83D\uDCFB") { showRadioDialog() }
        btnNight = button("\u263E") { cycleNightMode() }
        btnSettings = button("\u2699") { Dialogs.settings(this, prefs) { onSettingsChanged(it) } }
        top.addView(btnRadio); top.addView(btnNight); top.addView(btnSettings)
        content.addView(top, LinearLayout.LayoutParams(-1, -2))

        // main area
        val main = LinearLayout(this)
        main.orientation = if (land) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
        main.gravity = Gravity.CENTER
        content.addView(main, LinearLayout.LayoutParams(-1, 0, 1f))

        val clockCol = LinearLayout(this)
        clockCol.orientation = LinearLayout.VERTICAL
        clockCol.gravity = Gravity.CENTER
        val timeRow = LinearLayout(this)
        timeRow.orientation = LinearLayout.HORIZONTAL
        timeRow.gravity = Gravity.BOTTOM
        tvTime = text(clockSp, thin = true)
        tvSec = text(clockSp * 0.28f, thin = true)
        tvSec.setPadding(dp(4f), 0, 0, (clockSp * 0.12f).toInt())
        timeRow.addView(tvTime)
        timeRow.addView(tvSec)
        clockCol.addView(timeRow)
        tvDate = text(clockSp * 0.17f + 4f)
        tvDate.setPadding(0, dp(6f), 0, 0)
        clockCol.addView(tvDate)

        val weatherCol = LinearLayout(this)
        weatherCol.orientation = LinearLayout.VERTICAL
        weatherCol.gravity = Gravity.CENTER
        val nowRow = LinearLayout(this)
        nowRow.orientation = LinearLayout.HORIZONTAL
        nowRow.gravity = Gravity.CENTER_VERTICAL
        tvIcon = text(clockSp * 0.5f)
        tvTemp = text(clockSp * 0.62f, thin = true)
        tvTemp.setPadding(dp(8f), 0, 0, 0)
        nowRow.addView(tvIcon)
        nowRow.addView(tvTemp)
        weatherCol.addView(nowRow)
        tvDesc = text(clockSp * 0.16f + 4f, bold = true)
        tvDesc.gravity = Gravity.CENTER
        weatherCol.addView(tvDesc)
        tvDetails = text(clockSp * 0.11f + 5f)
        tvDetails.gravity = Gravity.CENTER
        tvDetails.setLineSpacing(0f, 1.15f)
        tvDetails.setPadding(0, dp(6f), 0, 0)
        weatherCol.addView(tvDetails)
        tvIce = text(clockSp * 0.12f + 5f, bold = true)
        tvIce.gravity = Gravity.CENTER
        tvIce.setPadding(dp(10f), dp(4f), dp(10f), dp(4f))
        tvIce.visibility = View.GONE
        val iceLp = LinearLayout.LayoutParams(-2, -2)
        iceLp.topMargin = dp(8f)
        weatherCol.addView(tvIce, iceLp)

        if (land) {
            main.addView(clockCol, LinearLayout.LayoutParams(0, -1, 3f))
            main.addView(weatherCol, LinearLayout.LayoutParams(0, -1, 2f))
        } else {
            main.addView(clockCol, LinearLayout.LayoutParams(-1, 0, 1f))
            main.addView(weatherCol, LinearLayout.LayoutParams(-1, 0, 1f))
        }

        // forecast
        forecastRow = LinearLayout(this)
        forecastRow.orientation = LinearLayout.HORIZONTAL
        val fLp = LinearLayout.LayoutParams(-1, -2)
        fLp.topMargin = dp(8f)
        content.addView(forecastRow, fLp)

        // bottom: radio + source
        val bottom = LinearLayout(this)
        bottom.orientation = LinearLayout.HORIZONTAL
        bottom.gravity = Gravity.CENTER_VERTICAL
        tvRadio = text(clockSp * 0.12f + 5f, bold = true)
        tvRadio.setSingleLine()
        tvRadio.setPadding(0, dp(8f), dp(8f), dp(2f))
        tvRadio.setOnClickListener { onRadioBarClick() }
        bottom.addView(tvRadio, LinearLayout.LayoutParams(0, -2, 1f))
        tvSource = text(clockSp * 0.08f + 5f)
        tvSource.gravity = Gravity.END
        bottom.addView(tvSource)
        content.addView(bottom, LinearLayout.LayoutParams(-1, -2))

        setContentView(root)
        isNightShown = null
        updateClock()
    }

    private fun applyWindowFlags() {
        if (prefs.keepScreenOn) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        hideSystemBars()
    }

    @Suppress("DEPRECATION")
    private fun hideSystemBars() {
        window.decorView.systemUiVisibility = (
            View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
            )
    }

    // ---------------- clock & night mode ----------------

    private fun isNight(): Boolean = when (prefs.nightMode) {
        "night" -> true
        "day" -> false
        else -> {
            val h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
            val s = prefs.nightStart
            val e = prefs.nightEnd
            if (s == e) false else if (s < e) h in s until e else h >= s || h < e
        }
    }

    private fun updateClock() {
        val now = Date()
        tvTime.text = SimpleDateFormat("HH:mm", ro).format(now)
        tvSec.text = if (prefs.showSeconds) SimpleDateFormat(":ss", ro).format(now) else ""
        tvDate.text = SimpleDateFormat("EEEE, d MMMM yyyy", ro).format(now).replaceFirstChar { it.titlecase(ro) }
        val night = isNight()
        if (night != isNightShown) applyTheme(night)
        btnNight.text = when (prefs.nightMode) {
            "night" -> "\u263E"
            "day" -> "\u2600"
            else -> "A\u263E"
        }
    }

    private fun applyTheme(night: Boolean) {
        isNightShown = night
        val lp = window.attributes
        lp.screenBrightness = if (night) 0.03f else WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        window.attributes = lp
        if (night) {
            root.setBackgroundColor(Color.BLACK)
            for (t in allText) {
                t.setTextColor(0xFFB71C1C.toInt())
                t.setShadowLayer(0f, 0f, 0f, 0)
            }
        } else {
            root.setBackgroundDrawable(backgroundFor(weather))
            for (t in allText) {
                t.setTextColor(Color.WHITE)
                t.setShadowLayer(6f, 0f, 2f, 0x66000000)
            }
        }
        styleIce(night)
        showForecast()
    }

    private fun styleIce(night: Boolean) {
        val bg = GradientDrawable()
        bg.cornerRadius = dp(14f).toFloat()
        bg.setColor(if (night) 0x33B71C1C else 0xCCE65100.toInt())
        tvIce.setBackgroundDrawable(bg)
    }

    @Suppress("DEPRECATION")
    private fun cycleNightMode() {
        prefs.nightMode = when (prefs.nightMode) {
            "auto" -> "night"
            "night" -> "day"
            else -> "auto"
        }
        val msg = when (prefs.nightMode) {
            "night" -> "Mod noapte: pornit"
            "day" -> "Mod noapte: oprit"
            else -> "Mod noapte: automat (${prefs.nightStart}:00 – ${prefs.nightEnd}:00)"
        }
        android.widget.Toast.makeText(this, msg, android.widget.Toast.LENGTH_SHORT).show()
        updateClock()
    }

    /** Sky-like gradient that follows the weather and time of day. */
    private fun backgroundFor(w: Weather?): GradientDrawable {
        val f = w?.forecast
        val code = f?.code ?: 2
        val day = f?.isDay ?: (Calendar.getInstance().get(Calendar.HOUR_OF_DAY) in 7..18)
        val month = Calendar.getInstance().get(Calendar.MONTH)
        val winter = month == 11 || month <= 1
        val colors = when {
            !day -> intArrayOf(0xFF0B1230.toInt(), 0xFF1B2A55.toInt())
            code in listOf(95, 96, 99) -> intArrayOf(0xFF263238.toInt(), 0xFF455A64.toInt())
            code in 71..77 || code in 85..86 -> intArrayOf(0xFF607D8B.toInt(), 0xFFB0BEC5.toInt())
            code in 51..67 || code in 80..82 -> intArrayOf(0xFF37474F.toInt(), 0xFF5D7380.toInt())
            code == 45 || code == 48 -> intArrayOf(0xFF6E7B85.toInt(), 0xFF9AA5AD.toInt())
            code == 3 -> intArrayOf(0xFF4E6375.toInt(), 0xFF7B93A6.toInt())
            winter -> intArrayOf(0xFF1E5A99.toInt(), 0xFF6FA8DC.toInt())
            else -> intArrayOf(0xFF1565C0.toInt(), 0xFF42A5F5.toInt())
        }
        return GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, colors)
    }

    // ---------------- weather ----------------

    private fun parseCached(place: Place): Weather? {
        val obs = prefs.lastAnm?.let { runCatching { WeatherApi.parseAnm(it, place) }.getOrNull() }
        val fc = prefs.lastForecast?.let { runCatching { WeatherApi.parseForecast(it) }.getOrNull() }
        return if (obs == null && fc == null) null else Weather(obs, fc)
    }

    private fun refreshWeather() {
        val place = prefs.place ?: return
        App.io.execute {
            val anmRaw = runCatching { WeatherApi.fetchAnmRaw() }.getOrNull()
            val fcRaw = runCatching { WeatherApi.fetchForecastRaw(place) }.getOrNull()
            if (anmRaw != null) prefs.lastAnm = anmRaw
            if (fcRaw != null) prefs.lastForecast = fcRaw
            val w = parseCached(place)
            val failed = anmRaw == null && fcRaw == null
            handler.post {
                weatherError = failed
                if (!failed) weatherTime = System.currentTimeMillis()
                showWeather(w, fromCache = failed)
            }
        }
    }

    private fun fmtTemp(t: Double?): String = t?.let { "${it.roundToInt()}°" } ?: "—"

    private fun showWeather(w: Weather?, fromCache: Boolean) {
        weather = w
        val place = prefs.place
        tvPlace.text = place?.name ?: "Alege localitatea din ⚙"
        val obs = w?.obs
        val fc = w?.forecast
        val (emoji, wmoText) = WeatherApi.describe(fc?.code, fc?.isDay ?: true)
        tvIcon.text = if (w == null) "" else emoji
        tvTemp.text = fmtTemp(obs?.tempC ?: fc?.tempC)
        val anmText = (obs?.phenomenon ?: obs?.sky)?.replaceFirstChar { it.titlecase(ro) }
        tvDesc.text = anmText ?: (if (fc != null) wmoText else "")

        val lines = ArrayList<String>()
        fc?.apparentC?.let { lines += "Se resimte ca ${fmtTemp(it)}" }
        (obs?.humidity ?: fc?.humidity)?.let { lines += "Umiditate $it%" }
        val wind = obs?.wind ?: fc?.windKmh?.let { "${it.roundToInt()} km/h" }
        wind?.let { lines += "Vânt $it" }
        obs?.pressure?.let { lines += "Presiune $it" }
        obs?.snow?.let { lines += "Zăpadă: $it" }
        tvDetails.text = lines.joinToString("\n")

        val ice = w != null && WeatherApi.iceRisk(w)
        tvIce.text = "\u26A0 Risc de polei"
        tvIce.visibility = if (ice) View.VISIBLE else View.GONE

        tvSource.text = when {
            obs != null -> "ANM ${obs.station} · ${obs.updated ?: ""}" + if (fromCache && weatherError) " · offline" else ""
            fc != null -> "Open-Meteo" + if (fromCache && weatherError) " · offline" else ""
            weatherError -> "Fără conexiune la internet"
            else -> ""
        }
        if (isNightShown == false) root.setBackgroundDrawable(backgroundFor(w))
        showForecast()
    }

    private fun showForecast() {
        forecastRow.removeAllViews()
        val days = weather?.forecast?.days ?: return
        val night = isNightShown == true
        val df = SimpleDateFormat("EEE", ro)
        days.take(7).forEachIndexed { i, d ->
            val cell = LinearLayout(this)
            cell.orientation = LinearLayout.VERTICAL
            cell.gravity = Gravity.CENTER_HORIZONTAL
            cell.setPadding(dp(2f), dp(6f), dp(2f), dp(6f))
            val bg = GradientDrawable()
            bg.cornerRadius = dp(12f).toFloat()
            bg.setColor(if (night) 0x00000000 else 0x26FFFFFF)
            cell.setBackgroundDrawable(bg)

            val name = if (i == 0) "Azi" else df.format(Date(d.dateMillis)).trimEnd('.').replaceFirstChar { it.titlecase(ro) }
            val size = clockSp * 0.1f + 5f
            val color = if (night) 0xFFB71C1C.toInt() else Color.WHITE
            fun add(t: String, sp: Float, bold: Boolean = false) {
                val tv = TextView(this)
                tv.text = t
                tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
                tv.setTextColor(color)
                tv.gravity = Gravity.CENTER
                if (bold) tv.setTypeface(tv.typeface, Typeface.BOLD)
                if (!night) tv.setShadowLayer(4f, 0f, 1f, 0x55000000)
                cell.addView(tv)
            }
            add(name, size, bold = true)
            add(WeatherApi.describe(d.code, true).first, size * 1.5f)
            add("${fmtTemp(d.max)} / ${fmtTemp(d.min)}", size)
            d.precipProb?.takeIf { it > 0 }?.let { add("\u2614 $it%", size * 0.85f) }
            val lp = LinearLayout.LayoutParams(0, -2, 1f)
            lp.leftMargin = dp(3f); lp.rightMargin = dp(3f)
            forecastRow.addView(cell, lp)
        }
    }

    // ---------------- place ----------------

    private fun detectPlace(firstRun: Boolean) {
        App.io.execute {
            var place: Place? = null
            // 1) device location, if available and permitted
            runCatching {
                val granted = Build.VERSION.SDK_INT < 23 ||
                    checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
                if (granted) {
                    val lm = getSystemService(LOCATION_SERVICE) as LocationManager
                    val loc = lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
                        ?: lm.getLastKnownLocation(LocationManager.GPS_PROVIDER)
                    if (loc != null) place = Place("Locația mea", loc.latitude, loc.longitude)
                }
            }
            // 2) from the internet connection
            if (place == null) place = runCatching { WeatherApi.placeFromIp() }.getOrNull()
            // 3) fallback
            if (place == null && firstRun) place = Place("București", 44.4268, 26.1025)
            handler.post {
                place?.let {
                    prefs.place = it
                    refreshWeather()
                    if (!firstRun) android.widget.Toast.makeText(this, "Localitate: ${it.name}", android.widget.Toast.LENGTH_SHORT).show()
                }
                tvPlace.text = prefs.place?.name ?: "Alege localitatea din ⚙"
            }
        }
    }

    private fun onSettingsChanged(change: Dialogs.Change) {
        when (change) {
            Dialogs.Change.PLACE -> {
                prefs.lastForecast = null
                weather = null
                showWeather(null, fromCache = false)
                refreshWeather()
            }
            Dialogs.Change.DETECT -> detectPlace(firstRun = false)
            Dialogs.Change.DISPLAY -> {
                applyWindowFlags()
                isNightShown = null
                updateClock()
            }
        }
    }

    // ---------------- radio ----------------

    private fun showRadioDialog() = Dialogs.radio(this, prefs)

    private fun onRadioBarClick() {
        if (RadioState.playing || RadioState.buffering) {
            RadioService.stop(this)
        } else {
            val last = RadioState.station ?: Stations.fromJson(prefs.lastStation)
            if (last != null) RadioService.play(this, last) else showRadioDialog()
        }
    }

    private fun updateRadioBar() {
        val st = RadioState.station ?: Stations.fromJson(prefs.lastStation)
        tvRadio.text = when {
            st == null -> "\uD83D\uDCFB Radio — atinge pentru a alege un post"
            RadioState.buffering -> "\uD83D\uDCFB ${st.name} · se conectează…   \u25A0"
            RadioState.playing -> "\uD83D\uDCFB ${st.name}   \u25A0 Oprește"
            RadioState.error != null -> "\uD83D\uDCFB ${st.name} · ${RadioState.error}   \u25B6"
            else -> "\uD83D\uDCFB ${st.name}   \u25B6 Pornește"
        }
    }
}
