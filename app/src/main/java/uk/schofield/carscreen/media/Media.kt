package uk.schofield.carscreen.media

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.browse.MediaBrowser
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import androidx.core.app.NotificationManagerCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import uk.schofield.carscreen.R
import uk.schofield.carscreen.radio.Radio

/** The three things Car Screen can play. Radio is built in; the other two are controlled in their own apps. */
enum class MediaService(val title: String, val tile: String, val icon: Int, val pkg: String?) {
    MUSIC("Apple Music", "Music", R.drawable.icon_music, "com.apple.android.music"),
    RADIO("Radio", "Radio", R.drawable.icon_radio, null),
    AUDIBLE("Audible", "Audible", R.drawable.icon_audible, "com.audible.application"),
}

/** What one of the other apps says it is playing. */
data class MediaInfo(val playing: Boolean, val title: String?, val subtitle: String?, val art: Bitmap?)

/**
 * Android only lets an app see and control what others are playing if it has "notification access".
 * That is all this service is for: Car Screen doesn't read any notifications.
 */
class MediaAccessService : NotificationListenerService() {
    override fun onListenerConnected() { Media.refresh(this) }
}

object Media {
    private val main = Handler(Looper.getMainLooper())
    private var app: Context? = null
    private var listening = false
    private val controllers = mutableMapOf<MediaService, MediaController>()
    private val callbacks = mutableMapOf<MediaService, MediaController.Callback>()
    private val wasPlaying = mutableMapOf<MediaService, Boolean>()
    /** Waiting to see whether a service starts after play was pressed. */
    private val checks = mutableMapOf<MediaService, Runnable>()

    private val _apps = MutableStateFlow<Map<MediaService, MediaInfo>>(emptyMap())
    val apps: StateFlow<Map<MediaService, MediaInfo>> = _apps
    private val _access = MutableStateFlow(false)
    /** True once "notification access" has been allowed. */
    val access: StateFlow<Boolean> = _access
    private val _notes = MutableStateFlow<Map<MediaService, String>>(emptyMap())
    /** A short message for a service's pop-out, such as why it wouldn't start. */
    val notes: StateFlow<Map<MediaService, String>> = _notes
    private val _library = MutableStateFlow<String?>(null)
    /** Result of asking the apps whether they'd share their library with Car Screen. */
    val library: StateFlow<String?> = _library

    private val sessionsChanged = MediaSessionManager.OnActiveSessionsChangedListener { take(it ?: emptyList()) }

    /** Check the permission and pick up whatever is playing. Safe to call as often as needed. */
    fun refresh(context: Context) {
        val ctx = context.applicationContext
        app = ctx
        val allowed = NotificationManagerCompat.getEnabledListenerPackages(ctx).contains(ctx.packageName)
        _access.value = allowed
        if (!allowed) {
            listening = false
            take(emptyList())
            return
        }
        try {
            val manager = ctx.getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
            val me = ComponentName(ctx, MediaAccessService::class.java)
            if (!listening) {
                manager.addOnActiveSessionsChangedListener(sessionsChanged, me, main)
                listening = true
            }
            take(manager.getActiveSessions(me))
        } catch (_: SecurityException) {
            // Allowed a moment ago but not active yet: onListenerConnected calls this again.
        }
    }

    private fun take(sessions: List<MediaController>) {
        for (s in MediaService.entries) {
            val pkg = s.pkg ?: continue
            val mine = sessions.filter { it.packageName == pkg }
            val best = mine.firstOrNull { isPlaying(it.playbackState) } ?: mine.firstOrNull()
            val old = controllers[s]
            if (best != null && old != null && best.sessionToken == old.sessionToken) { publish(s); continue }
            callbacks.remove(s)?.let { cb -> try { old?.unregisterCallback(cb) } catch (_: Exception) {} }
            if (best == null) controllers.remove(s) else {
                val cb = object : MediaController.Callback() {
                    override fun onPlaybackStateChanged(state: PlaybackState?) { publish(s) }
                    override fun onMetadataChanged(metadata: MediaMetadata?) { publish(s) }
                }
                best.registerCallback(cb, main)
                controllers[s] = best
                callbacks[s] = cb
            }
            publish(s)
        }
    }

    /** Playing, or loading in order to play. */
    private fun isPlaying(state: PlaybackState?): Boolean = when (state?.state) {
        PlaybackState.STATE_PLAYING, PlaybackState.STATE_BUFFERING, PlaybackState.STATE_FAST_FORWARDING,
        PlaybackState.STATE_REWINDING, PlaybackState.STATE_SKIPPING_TO_NEXT,
        PlaybackState.STATE_SKIPPING_TO_PREVIOUS -> true
        else -> false
    }

    private fun publish(s: MediaService) {
        val c = controllers[s]
        if (c == null) {
            wasPlaying[s] = false
            if (_apps.value.containsKey(s)) _apps.value = _apps.value - s
            return
        }
        val playing = isPlaying(c.playbackState)
        val m = c.metadata
        val title = m?.text(MediaMetadata.METADATA_KEY_TITLE) ?: m?.text(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
        val more = listOfNotNull(
            m?.text(MediaMetadata.METADATA_KEY_ARTIST) ?: m?.text(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE),
            m?.text(MediaMetadata.METADATA_KEY_ALBUM),
        ).distinct().filter { it != title }
        val art = m?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: m?.getBitmap(MediaMetadata.METADATA_KEY_ART)
            ?: m?.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
        _apps.value = _apps.value + (s to MediaInfo(playing, title, more.joinToString(" · ").ifEmpty { null }, art))
        val before = wasPlaying[s] ?: false
        wasPlaying[s] = playing
        if (playing) {
            note(s, null)
            checks.remove(s)?.let { main.removeCallbacks(it) }
        }
        // Only one at a time, even when it was started from the app itself.
        if (playing && !before) { Radio.stop(); pauseApps(except = s) }
    }

    private fun MediaMetadata.text(key: String): String? = getText(key)?.toString()?.trim()?.ifEmpty { null }

    private fun note(s: MediaService, text: String?) {
        _notes.value = if (text == null) _notes.value - s else _notes.value + (s to text)
    }

    /** Pause Apple Music and Audible, apart from [except]. */
    fun pauseApps(except: MediaService? = null) {
        controllers.forEach { (s, c) -> if (s != except && isPlaying(c.playbackState)) c.transportControls.pause() }
    }

    fun playPause(context: Context, s: MediaService) {
        val c = controllers[s]
        when {
            c == null -> wake(context.applicationContext, s)
            isPlaying(c.playbackState) -> c.transportControls.pause()
            else -> {
                note(s, null)
                c.transportControls.play()
                checkStarted(s)
            }
        }
    }

    /** Next or previous track; for Audible, 30 seconds forward or back. */
    fun skip(s: MediaService, forward: Boolean) {
        val c = controllers[s] ?: return
        val controls = c.transportControls
        if (s != MediaService.AUDIBLE) {
            if (forward) controls.skipToNext() else controls.skipToPrevious()
            return
        }
        val state = c.playbackState ?: return
        val can = state.actions
        when {
            can and PlaybackState.ACTION_SEEK_TO != 0L -> {
                var at = state.position
                if (state.state == PlaybackState.STATE_PLAYING && state.lastPositionUpdateTime > 0) {
                    at += ((SystemClock.elapsedRealtime() - state.lastPositionUpdateTime) * state.playbackSpeed).toLong()
                }
                val length = c.metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L
                var to = (at + if (forward) JUMP_MS else -JUMP_MS).coerceAtLeast(0L)
                if (length > 0) to = to.coerceAtMost(length)
                controls.seekTo(to)
            }
            forward && can and PlaybackState.ACTION_FAST_FORWARD != 0L -> controls.fastForward()
            !forward && can and PlaybackState.ACTION_REWIND != 0L -> controls.rewind()
            else -> note(s, "Audible isn't allowing 30-second skips from here.")
        }
    }

    // ---------------- Starting an app that isn't running yet ----------------

    private fun libraryService(context: Context, s: MediaService): ComponentName? {
        val intent = Intent("android.media.browse.MediaBrowserService").setPackage(s.pkg)
        val info = context.packageManager.queryIntentServices(intent, 0).firstOrNull()?.serviceInfo ?: return null
        return ComponentName(info.packageName, info.name)
    }

    fun installed(context: Context, s: MediaService): Boolean =
        s.pkg == null || context.packageManager.getLaunchIntentForPackage(s.pkg) != null

    private fun wake(context: Context, s: MediaService) {
        if (!installed(context, s)) { note(s, "${s.title} isn't installed on this tablet."); return }
        val service = libraryService(context, s)
        if (service == null) { note(s, openFirst(s)); return }
        note(s, "Starting ${s.title}…")
        var browser: MediaBrowser? = null
        try {
            browser = MediaBrowser(context, service, object : MediaBrowser.ConnectionCallback() {
                override fun onConnected() {
                    try {
                        browser?.let { MediaController(context, it.sessionToken).transportControls.play() }
                    } catch (_: Exception) { note(s, openFirst(s)) }
                }
                override fun onConnectionFailed() { note(s, openFirst(s)) }
            }, null)
            browser.connect()
        } catch (_: Exception) { note(s, openFirst(s)) }
        main.postDelayed({ try { browser?.disconnect() } catch (_: Exception) {} }, 12_000)
        checkStarted(s)
    }

    private fun checkStarted(s: MediaService) {
        checks.remove(s)?.let { main.removeCallbacks(it) }
        val check = Runnable { if (_apps.value[s]?.playing != true) note(s, openFirst(s)) }
        checks[s] = check
        main.postDelayed(check, 8_000)
    }

    private fun openFirst(s: MediaService) = "${s.title} didn't start. Tap Open full app and press play there."

    /** Ask each app whether it would share its library, so playlists and books could be listed here one day. */
    fun checkLibraries(context: Context) {
        val ctx = context.applicationContext
        val results = linkedMapOf<MediaService, String>()
        val targets = MediaService.entries.filter { it.pkg != null }
        fun show() { _library.value = targets.joinToString("  ·  ") { "${it.title}: ${results[it] ?: "asking…"}" } }
        show()
        for (s in targets) {
            val service = if (installed(ctx, s)) libraryService(ctx, s) else null
            if (service == null) { results[s] = if (installed(ctx, s)) "not shared" else "not installed"; show(); continue }
            var browser: MediaBrowser? = null
            fun done(text: String) { if (s !in results) { results[s] = text; show() } }
            try {
                browser = MediaBrowser(ctx, service, object : MediaBrowser.ConnectionCallback() {
                    override fun onConnected() {
                        val b = browser ?: return
                        try {
                            b.subscribe(b.root, object : MediaBrowser.SubscriptionCallback() {
                                override fun onChildrenLoaded(parentId: String, children: MutableList<MediaBrowser.MediaItem>) {
                                    done(if (children.isEmpty()) "not shared" else "shared (" + children.take(6).joinToString { it.description.title ?: "?" } + ")")
                                }
                                override fun onError(parentId: String) { done("not shared") }
                            })
                        } catch (_: Exception) { done("not shared") }
                    }
                    override fun onConnectionFailed() { done("not shared") }
                }, null)
                browser.connect()
            } catch (_: Exception) { done("not shared") }
            main.postDelayed({
                done("no answer")
                try { browser?.disconnect() } catch (_: Exception) {}
            }, 10_000)
        }
    }

    private const val JUMP_MS = 30_000L
}
