package ro.ceasvremea.app

import android.app.Activity
import android.app.AlertDialog
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import kotlin.math.roundToInt

@Suppress("DEPRECATION")
object Dialogs {

    enum class Change { PLACE, DETECT, DISPLAY }

    private const val THEME = AlertDialog.THEME_HOLO_DARK
    private val main = Handler(Looper.getMainLooper())

    private fun Activity.dp(v: Float) =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, resources.displayMetrics).roundToInt()

    private fun Activity.label(text: String, sizeSp: Float = 16f): TextView {
        val t = TextView(this)
        t.text = text
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
        t.setPadding(0, dp(12f), 0, dp(4f))
        return t
    }

    // ---------------- settings ----------------

    fun settings(activity: Activity, prefs: Prefs, onChange: (Change) -> Unit) {
        val a = activity
        val box = LinearLayout(a)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(a.dp(20f), a.dp(8f), a.dp(20f), a.dp(8f))

        // place
        box.addView(a.label("Localitate: ${prefs.place?.name ?: "nealeasă"}", 17f))
        val placeRow = LinearLayout(a)
        placeRow.orientation = LinearLayout.HORIZONTAL
        val btnSearch = Button(a); btnSearch.text = "Caută localitatea"
        val btnDetect = Button(a); btnDetect.text = "Detectează automat"
        placeRow.addView(btnSearch, LinearLayout.LayoutParams(0, -2, 1f))
        placeRow.addView(btnDetect, LinearLayout.LayoutParams(0, -2, 1f))
        box.addView(placeRow)

        // night mode
        box.addView(a.label("Mod noapte (ecran negru, cifre roșii, luminozitate minimă)", 16f))
        val group = RadioGroup(a)
        val rAuto = RadioButton(a); rAuto.text = "Automat, după oră"; rAuto.id = View.generateViewId()
        val rNight = RadioButton(a); rNight.text = "Mereu noapte"; rNight.id = View.generateViewId()
        val rDay = RadioButton(a); rDay.text = "Niciodată"; rDay.id = View.generateViewId()
        group.addView(rAuto); group.addView(rNight); group.addView(rDay)
        when (prefs.nightMode) {
            "night" -> rNight.isChecked = true
            "day" -> rDay.isChecked = true
            else -> rAuto.isChecked = true
        }
        box.addView(group)

        val hours = (0..23).map { String.format("%02d:00", it) }
        val hoursRow = LinearLayout(a)
        hoursRow.orientation = LinearLayout.HORIZONTAL
        val tFrom = TextView(a); tFrom.text = "De la "
        val spFrom = Spinner(a)
        spFrom.adapter = ArrayAdapter(a, android.R.layout.simple_spinner_dropdown_item, hours)
        spFrom.setSelection(prefs.nightStart)
        val tTo = TextView(a); tTo.text = "  până la "
        val spTo = Spinner(a)
        spTo.adapter = ArrayAdapter(a, android.R.layout.simple_spinner_dropdown_item, hours)
        spTo.setSelection(prefs.nightEnd)
        hoursRow.addView(tFrom); hoursRow.addView(spFrom); hoursRow.addView(tTo); hoursRow.addView(spTo)
        box.addView(hoursRow)

        // other
        box.addView(a.label("Afișare", 16f))
        val cbSec = CheckBox(a); cbSec.text = "Afișează secundele"; cbSec.isChecked = prefs.showSeconds
        val cbOn = CheckBox(a); cbOn.text = "Ecranul rămâne mereu aprins"; cbOn.isChecked = prefs.keepScreenOn
        val cbBoot = CheckBox(a); cbBoot.text = "Pornește singură când pornește tableta"; cbBoot.isChecked = prefs.startOnBoot
        box.addView(cbSec); box.addView(cbOn); box.addView(cbBoot)

        val info = a.label(
            "Vremea: stațiile ANM (meteoromania.ro), prognoza: Open-Meteo. Radio: radio-browser.info.",
            12f,
        )
        box.addView(info)

        val scroll = ScrollView(a)
        scroll.addView(box)

        val dialog = AlertDialog.Builder(a, THEME)
            .setTitle("Setări")
            .setView(scroll)
            .setPositiveButton("Salvează") { _, _ ->
                prefs.nightMode = when (group.checkedRadioButtonId) {
                    rNight.id -> "night"
                    rDay.id -> "day"
                    else -> "auto"
                }
                prefs.nightStart = spFrom.selectedItemPosition
                prefs.nightEnd = spTo.selectedItemPosition
                prefs.showSeconds = cbSec.isChecked
                prefs.keepScreenOn = cbOn.isChecked
                prefs.startOnBoot = cbBoot.isChecked
                onChange(Change.DISPLAY)
            }
            .setNegativeButton("Închide", null)
            .create()

        btnSearch.setOnClickListener {
            dialog.dismiss()
            searchPlace(a, prefs) { onChange(Change.PLACE) }
        }
        btnDetect.setOnClickListener {
            dialog.dismiss()
            onChange(Change.DETECT)
        }
        dialog.show()
    }

    // ---------------- place search ----------------

    fun searchPlace(a: Activity, prefs: Prefs, onPicked: () -> Unit) {
        val box = LinearLayout(a)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(a.dp(16f), a.dp(8f), a.dp(16f), 0)
        val row = LinearLayout(a)
        row.orientation = LinearLayout.HORIZONTAL
        val input = EditText(a)
        input.hint = "ex: Pitești, Cluj, Mioveni"
        input.setSingleLine()
        input.imeOptions = EditorInfo.IME_ACTION_SEARCH
        val go = Button(a); go.text = "Caută"
        row.addView(input, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(go)
        box.addView(row)
        val status = TextView(a)
        status.setPadding(0, a.dp(6f), 0, a.dp(6f))
        box.addView(status)
        val list = ListView(a)
        box.addView(list, LinearLayout.LayoutParams(-1, a.dp(280f)))

        val dialog = AlertDialog.Builder(a, THEME)
            .setTitle("Alege localitatea")
            .setView(box)
            .setNegativeButton("Anulează", null)
            .create()

        var results: List<Place> = emptyList()
        fun search() {
            val q = input.text.toString().trim()
            if (q.length < 2) return
            status.text = "Se caută…"
            App.io.execute {
                val r = runCatching { WeatherApi.searchPlaces(q) }
                main.post {
                    results = r.getOrDefault(emptyList())
                    status.text = when {
                        r.isFailure -> "Nu am putut căuta (verifică internetul)."
                        results.isEmpty() -> "Nicio localitate găsită."
                        else -> "Atinge localitatea dorită:"
                    }
                    list.adapter = ArrayAdapter(a, android.R.layout.simple_list_item_1, results.map { it.name })
                }
            }
        }
        go.setOnClickListener { search() }
        input.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) { search(); true } else false
        }
        list.onItemClickListener = AdapterView.OnItemClickListener { _, _, pos, _ ->
            results.getOrNull(pos)?.let {
                prefs.place = it
                dialog.dismiss()
                onPicked()
            }
        }
        dialog.show()
    }

    // ---------------- radio ----------------

    fun radio(a: Activity, prefs: Prefs) {
        val box = LinearLayout(a)
        box.orientation = LinearLayout.VERTICAL
        val hint = TextView(a)
        hint.text = "Atinge un post ca să pornească. Ține apăsat ca să-l pui la favorite (★)."
        hint.setPadding(a.dp(16f), a.dp(8f), a.dp(16f), a.dp(8f))
        box.addView(hint)
        val list = ListView(a)
        box.addView(list, LinearLayout.LayoutParams(-1, a.dp(340f)))

        var stations: List<Station> = emptyList()
        fun ordered(all: List<Station>): List<Station> {
            val fav = prefs.favorites
            return all.filter { it.id in fav } + all.filter { it.id !in fav }
        }
        fun render() {
            val fav = prefs.favorites
            val playingId = RadioState.station?.id
            val labels = stations.map { s ->
                (if (s.id in fav) "★ " else "") + s.name + (if (s.id == playingId && RadioState.playing) "   ▶" else "")
            }
            list.adapter = ArrayAdapter(a, android.R.layout.simple_list_item_1, labels)
        }

        val dialog = AlertDialog.Builder(a, THEME)
            .setTitle("Radio")
            .setView(box)
            .setNeutralButton("Oprește") { _, _ -> RadioService.stop(a) }
            .setNegativeButton("Închide", null)
            .create()

        list.onItemClickListener = AdapterView.OnItemClickListener { _, _, pos, _ ->
            stations.getOrNull(pos)?.let {
                RadioService.play(a, it)
                dialog.dismiss()
            }
        }
        list.onItemLongClickListener = AdapterView.OnItemLongClickListener { _, _, pos, _ ->
            stations.getOrNull(pos)?.let { s ->
                val fav = prefs.favorites.toMutableSet()
                if (!fav.add(s.id)) fav.remove(s.id)
                prefs.favorites = fav
                Toast.makeText(a, if (s.id in fav) "Adăugat la favorite" else "Scos de la favorite", Toast.LENGTH_SHORT).show()
                stations = ordered(stations)
                render()
            }
            true
        }

        stations = ordered(Stations.cached(prefs))
        if (stations.isEmpty()) hint.text = "Se încarcă posturile…"
        render()
        dialog.show()

        App.io.execute {
            val fresh = runCatching { Stations.load(prefs) }.getOrDefault(emptyList())
            main.post {
                if (fresh.isNotEmpty()) {
                    stations = ordered(fresh)
                    hint.text = "Atinge un post ca să pornească. Ține apăsat ca să-l pui la favorite (★)."
                    render()
                } else if (stations.isEmpty()) {
                    hint.text = "Nu am putut încărca posturile. Verifică internetul."
                }
            }
        }
    }
}
