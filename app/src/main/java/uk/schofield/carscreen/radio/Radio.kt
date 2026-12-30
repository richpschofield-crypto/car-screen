package uk.schofield.carscreen.radio

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** A favourite station, found by name in the free Radio Browser directory. */
data class Station(
    val id: String,
    val label: String,
    val searchName: String,
    val exclude: List<String> = emptyList(),
    /** A word the listing's name must have, for stations with sister versions elsewhere. */
    val mustHave: String? = null,
) {
    /** Whether a listing in the directory is this station rather than a sister one. */
    fun matches(listing: String): Boolean {
        val n = listing.lowercase()
        return exclude.none { it in n } && (mustHave == null || mustHave in n)
    }
}

val Favourites = listOf(
    Station("jackie", "Radio Jackie", "Radio Jackie"),
    Station("dragon", "Dragon Radio", "Dragon Radio", exclude = listOf("north")),
    Station("abs90s", "Absolute 90s", "Absolute Radio 90s"),
    // Listed as both "Nation Radio Wales" and "nation radio - Wales".
    Station("nation", "Nation Radio", "Nation Radio", exclude = listOf("north", "west", "international"), mustHave = "wales"),
)

enum class RadioStatus { OFF, FINDING, BUFFERING, PLAYING, RECONNECTING, NOT_FOUND }

data class RadioState(val station: Station? = null, val status: RadioStatus = RadioStatus.OFF)

/**
 * Plays internet radio through the tablet's headphone jack (into the car's AUX).
 * It doesn't duck or pause for other apps, so Google Maps can't talk it down.
 */
object Radio {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val main = Handler(Looper.getMainLooper())
    private var player: ExoPlayer? = null
    private val _state = MutableStateFlow(RadioState())
    val state: StateFlow<RadioState> = _state
    private val streamCache = mutableMapOf<String, String>()
    /** Other streams for the same station to try if one won't play. */
    private val candidates = mutableMapOf<String, List<String>>()
    private val failures = mutableMapOf<String, Int>()

    fun toggle(context: Context, station: Station) {
        if (_state.value.station?.id == station.id) stop() else {
            // Only one thing plays at a time.
            uk.schofield.carscreen.media.Media.pauseApps()
            context.getSharedPreferences("car_screen", Context.MODE_PRIVATE).edit().putString("lastStation", station.id).apply()
            play(context.applicationContext, station)
        }
    }

    /** The station that was on last, so play carries on with it. */
    fun last(context: Context): Station {
        val id = context.getSharedPreferences("car_screen", Context.MODE_PRIVATE).getString("lastStation", null)
        return Favourites.firstOrNull { it.id == id } ?: Favourites.first()
    }

    fun stop() {
        main.removeCallbacksAndMessages(null)
        failures.clear()
        player?.stop()
        _state.value = RadioState()
    }

    private fun play(context: Context, station: Station, refresh: Boolean = false) {
        main.removeCallbacksAndMessages(null)
        player?.stop()
        _state.value = RadioState(station, RadioStatus.FINDING)
        scope.launch {
            val url = (if (refresh) null else streamCache[station.id] ?: savedUrl(context, station))
                ?: nextCandidate(station)
            if (_state.value.station?.id != station.id) return@launch
            if (url == null) {
                _state.value = RadioState(station, RadioStatus.NOT_FOUND)
                // Probably no signal: keep trying.
                main.postDelayed({ if (_state.value.station?.id == station.id) play(context, station, refresh = true) }, 10_000)
                return@launch
            }
            streamCache[station.id] = url
            saveUrl(context, station, url)
            val p = playerFor(context)
            p.setMediaItem(MediaItem.fromUri(url))
            p.prepare()
            p.playWhenReady = true
            _state.value = RadioState(station, RadioStatus.BUFFERING)
        }
    }

    /** The next stream to try: works through every listing for the station, then looks them up afresh. */
    private suspend fun nextCandidate(station: Station): String? {
        var list = candidates[station.id]
        val n = failures[station.id] ?: 0
        if (list == null || n >= list.size) {
            list = withContext(Dispatchers.IO) { findStreams(station) }
            candidates[station.id] = list
            failures[station.id] = 0
            return list.firstOrNull()
        }
        return list[n]
    }

    private fun playerFor(context: Context): ExoPlayer {
        player?.let { return it }
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(15_000, 60_000, 2_500, 5_000)
            .build()
        val p = ExoPlayer.Builder(context).setLoadControl(loadControl).build()
        p.setAudioAttributes(
            AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(),
            /* handleAudioFocus = */ false,
        )
        p.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                val s = _state.value.station ?: return
                when (playbackState) {
                    Player.STATE_READY -> _state.value = RadioState(s, RadioStatus.PLAYING)
                    Player.STATE_BUFFERING -> _state.value = RadioState(s, RadioStatus.BUFFERING)
                    else -> {}
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                val s = _state.value.station ?: return
                _state.value = RadioState(s, RadioStatus.RECONNECTING)
                failures[s.id] = (failures[s.id] ?: 0) + 1
                streamCache.remove(s.id)
                // Lost signal or the stream moved: look it up again and carry on.
                main.postDelayed({ if (_state.value.station?.id == s.id) play(context, s, refresh = true) }, 2_000)
            }
        })
        player = p
        return p
    }

    private fun savedUrl(context: Context, station: Station): String? =
        context.getSharedPreferences("car_screen", Context.MODE_PRIVATE).getString("radio_${station.id}", null)

    private fun saveUrl(context: Context, station: Station, url: String) {
        context.getSharedPreferences("car_screen", Context.MODE_PRIVATE).edit().putString("radio_${station.id}", url).apply()
    }

    /** Ask Radio Browser for the station's working streams, best first. */
    private fun findStreams(station: Station): List<String> {
        val hosts = listOf("de1.api.radio-browser.info", "de2.api.radio-browser.info", "fi1.api.radio-browser.info")
        val name = URLEncoder.encode(station.searchName, "UTF-8")
        for (host in hosts) {
            try {
                val conn = URL("https://$host/json/stations/search?name=$name&countrycode=GB&hidebroken=true&order=votes&reverse=true&limit=100")
                    .openConnection() as HttpURLConnection
                conn.connectTimeout = 8_000
                conn.readTimeout = 10_000
                conn.setRequestProperty("User-Agent", "CarScreen/1")
                val text = try { conn.inputStream.bufferedReader().use { it.readText() } } finally { conn.disconnect() }
                val arr = JSONArray(text)
                val found = ArrayList<Pair<Int, String>>()
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    if (!station.matches(o.optString("name"))) continue
                    if (o.optInt("lastcheckok", 1) != 1) continue
                    val url = o.optString("url_resolved").ifEmpty { o.optString("url") }
                    if (url.isEmpty()) continue
                    // Prefer secure, well-voted, standard-quality streams (very high bitrates drop out on mobile data).
                    val kbps = o.optInt("bitrate")
                    var score = o.optInt("votes")
                    if (url.startsWith("https")) score += 50
                    if (kbps in 48..192) score += 30
                    found.add(score to url)
                }
                if (found.isNotEmpty()) return found.sortedByDescending { it.first }.map { it.second }.distinct()
            } catch (_: Exception) {
                // Try the next directory server.
            }
        }
        return emptyList()
    }
}
