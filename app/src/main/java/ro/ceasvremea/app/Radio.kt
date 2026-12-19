package ro.ceasvremea.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.media.MediaPlayer
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import org.json.JSONArray
import org.json.JSONObject

data class Station(val id: String, val name: String, val url: String, val tags: String)

/** Romanian stations from the free Radio Browser directory (plain-HTTP streams, which old Android plays best). */
object Stations {
    private val SERVERS = listOf(
        "http://de1.api.radio-browser.info",
        "http://de2.api.radio-browser.info",
        "http://fi1.api.radio-browser.info",
        "http://nl1.api.radio-browser.info",
    )

    fun load(prefs: Prefs): List<Station> {
        var raw: String? = null
        for (s in SERVERS) {
            raw = runCatching {
                Net.get("$s/json/stations/search?countrycode=RO&hidebroken=true&order=clickcount&reverse=true&limit=250")
            }.getOrNull()
            if (raw != null) break
        }
        if (raw != null) prefs.lastStations = raw else raw = prefs.lastStations
        return parse(raw ?: return emptyList())
    }

    fun cached(prefs: Prefs): List<Station> = prefs.lastStations?.let { runCatching { parse(it) }.getOrNull() } ?: emptyList()

    private fun parse(raw: String): List<Station> {
        val arr = JSONArray(raw)
        val seen = HashSet<String>()
        val out = ArrayList<Station>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val url = o.optString("url_resolved").ifBlank { o.optString("url") }
            val codec = o.optString("codec").uppercase()
            // MediaPlayer on old Android: http MP3/AAC streams, no HLS
            if (!url.startsWith("http://") || o.optInt("hls", 0) == 1) continue
            if (codec.isNotEmpty() && codec != "MP3" && !codec.startsWith("AAC")) continue
            val name = o.optString("name").trim()
            if (name.isEmpty() || !seen.add(name.lowercase())) continue
            out += Station(o.optString("stationuuid"), name, url, o.optString("tags"))
        }
        return out
    }

    fun toJson(s: Station): String =
        JSONObject().put("id", s.id).put("name", s.name).put("url", s.url).put("tags", s.tags).toString()

    fun fromJson(json: String?): Station? = runCatching {
        val o = JSONObject(json ?: return null)
        Station(o.getString("id"), o.getString("name"), o.getString("url"), o.optString("tags"))
    }.getOrNull()
}

/** Shared playback state for the screen. */
object RadioState {
    @Volatile var station: Station? = null
    @Volatile var playing = false
    @Volatile var buffering = false
    @Volatile var error: String? = null
    private val listeners = mutableSetOf<() -> Unit>()

    fun addListener(l: () -> Unit) = synchronized(listeners) { listeners += l }
    fun removeListener(l: () -> Unit) = synchronized(listeners) { listeners -= l }
    fun notifyChanged() {
        val copy = synchronized(listeners) { listeners.toList() }
        Handler(Looper.getMainLooper()).post { copy.forEach { it() } }
    }
}

/** Plays the stream in the background with a notification (works from Android 4.4). */
class RadioService : Service(), AudioManager.OnAudioFocusChangeListener {

    companion object {
        const val ACTION_PLAY = "ro.ceasvremea.PLAY"
        const val ACTION_STOP = "ro.ceasvremea.STOP"
        const val EXTRA_STATION = "station"
        private const val CHANNEL = "radio"
        private const val NOTIF_ID = 7

        fun play(context: Context, station: Station) {
            val i = Intent(context, RadioService::class.java).setAction(ACTION_PLAY)
                .putExtra(EXTRA_STATION, Stations.toJson(station))
            if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(i) else context.startService(i)
        }

        fun stop(context: Context) {
            context.startService(Intent(context, RadioService::class.java).setAction(ACTION_STOP))
        }
    }

    private var player: MediaPlayer? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private val handler = Handler(Looper.getMainLooper())
    private var retries = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PLAY -> {
                val st = Stations.fromJson(intent.getStringExtra(EXTRA_STATION))
                if (st != null) {
                    startForeground(NOTIF_ID, buildNotification(st.name))
                    retries = 0
                    start(st)
                } else {
                    stopEverything()
                }
            }
            ACTION_STOP -> stopEverything()
            else -> stopEverything()
        }
        return START_NOT_STICKY
    }

    private fun start(st: Station) {
        releasePlayer()
        Prefs(this).lastStation = Stations.toJson(st)
        RadioState.station = st
        RadioState.playing = false
        RadioState.buffering = true
        RadioState.error = null
        RadioState.notifyChanged()

        @Suppress("DEPRECATION")
        (getSystemService(Context.AUDIO_SERVICE) as AudioManager)
            .requestAudioFocus(this, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN)

        if (wifiLock == null) {
            @Suppress("DEPRECATION")
            wifiLock = (applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager)
                .createWifiLock(WifiManager.WIFI_MODE_FULL, "ceasvremea:radio")
        }
        runCatching { if (wifiLock?.isHeld == false) wifiLock?.acquire() }

        val mp = MediaPlayer()
        player = mp
        try {
            @Suppress("DEPRECATION")
            mp.setAudioStreamType(AudioManager.STREAM_MUSIC)
            mp.setWakeMode(applicationContext, PowerManager.PARTIAL_WAKE_LOCK)
            mp.setDataSource(st.url)
            mp.setOnPreparedListener {
                it.start()
                RadioState.playing = true
                RadioState.buffering = false
                RadioState.notifyChanged()
            }
            mp.setOnErrorListener { _, _, _ ->
                onStreamError(st)
                true
            }
            mp.setOnCompletionListener { onStreamError(st) } // live streams shouldn't end
            mp.prepareAsync()
        } catch (e: Exception) {
            onStreamError(st)
        }
    }

    private fun onStreamError(st: Station) {
        releasePlayer()
        if (retries < 2) {
            retries++
            RadioState.buffering = true
            RadioState.notifyChanged()
            handler.postDelayed({ if (RadioState.station?.id == st.id) start(st) }, 3000)
        } else {
            RadioState.playing = false
            RadioState.buffering = false
            RadioState.error = "Postul nu poate fi redat"
            RadioState.notifyChanged()
        }
    }

    private fun releasePlayer() {
        handler.removeCallbacksAndMessages(null)
        player?.let { runCatching { it.reset(); it.release() } }
        player = null
    }

    private fun stopEverything() {
        releasePlayer()
        runCatching { if (wifiLock?.isHeld == true) wifiLock?.release() }
        @Suppress("DEPRECATION")
        (getSystemService(Context.AUDIO_SERVICE) as AudioManager).abandonAudioFocus(this)
        RadioState.playing = false
        RadioState.buffering = false
        RadioState.notifyChanged()
        @Suppress("DEPRECATION")
        stopForeground(true)
        stopSelf()
    }

    override fun onAudioFocusChange(focusChange: Int) {
        when (focusChange) {
            AudioManager.AUDIOFOCUS_LOSS -> stopEverything()
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> player?.let { if (it.isPlaying) it.setVolume(0f, 0f) }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> player?.setVolume(0.3f, 0.3f)
            AudioManager.AUDIOFOCUS_GAIN -> player?.setVolume(1f, 1f)
        }
    }

    override fun onDestroy() {
        releasePlayer()
        runCatching { if (wifiLock?.isHeld == true) wifiLock?.release() }
        RadioState.playing = false
        RadioState.buffering = false
        RadioState.notifyChanged()
        super.onDestroy()
    }

    private fun buildNotification(title: String): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 23) PendingIntent.FLAG_IMMUTABLE else 0),
        )
        val stop = PendingIntent.getService(
            this, 1, Intent(this, RadioService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 23) PendingIntent.FLAG_IMMUTABLE else 0),
        )
        val builder = if (Build.VERSION.SDK_INT >= 26) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "Radio", NotificationManager.IMPORTANCE_LOW))
            Notification.Builder(this, CHANNEL)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        @Suppress("DEPRECATION")
        return builder
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(title)
            .setContentText("Ceas Vremea – radio")
            .setContentIntent(open)
            .setOngoing(true)
            .addAction(android.R.drawable.ic_media_pause, "Oprește", stop)
            .build()
    }
}
