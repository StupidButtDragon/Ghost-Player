package org.imdtv.iptvtv.player

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.imdtv.iptvtv.MainActivity
import org.imdtv.iptvtv.R

/** What goes on as sound while the app isn't on screen. Main thread only. */
interface SoundHost {
    val title: String
    /** What's on, under the title. */ val line: String?
    /** A live channel: next and previous change the channel; anything else skips and seeks. */ val live: Boolean
    /** Something is loaded: false for good ends the sound. */ val loaded: Boolean
    val playing: Boolean
    val position: Long
    /** 0 = not known. */ val length: Long
    fun play(on: Boolean)
    fun step(dir: Int)
    fun seek(to: Long)
    /** Stopped from outside the app: opening it again goes on from here. */ fun stop()
}

/** Whether what plays goes on when the app leaves the screen. [closedPip]: its small window was closed with ✕, which means stop. */
internal fun keepsSound(phone: Boolean, setting: Boolean, chosen: Boolean, inPlayer: Boolean, playing: Boolean, leaving: Boolean, closedPip: Boolean): Boolean =
    phone && (setting || chosen) && inPlayer && playing && !leaving && !closedPip

/** Between the activity, which knows what plays, and [PlaybackService], which keeps it playing. */
object BackgroundSound {
    var host: SoundHost? = null; private set
    internal var service: PlaybackService? = null

    /** False: the system wouldn't have it, so the caller stops the stream instead. */
    fun begin(context: Context, h: SoundHost): Boolean {
        host = h
        val i = Intent(context, PlaybackService::class.java)
        return runCatching { if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(i) else context.startService(i) }
            .onFailure { Log.w("IptvSound", "not started: $it"); host = null }.isSuccess
    }

    /** The app is on screen again: it plays on there. A service still on its way sees there is no [host] and goes. */
    fun end() { host = null; service?.finish() }
}

/** Keeps the phone awake for what plays, with its buttons on the lock screen and in the notifications. */
class PlaybackService : Service() {
    private var scope: CoroutineScope? = null // while it runs
    private var lastStart = 0
    private var session: MediaSession? = null
    private var wake: PowerManager.WakeLock? = null
    private var wifi: WifiManager.WifiLock? = null
    private var focus: AudioFocusRequest? = null
    private var resumeOnFocus = false
    private var quietSince = 0L
    private var goneSince = 0L
    private var shown: Any? = null
    private val audio get() = getSystemService(AudioManager::class.java)
    private val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build()

    /** Headphones pulled out: not on over the loudspeaker. */
    private val unplugged = object : BroadcastReceiver() { override fun onReceive(c: Context, i: Intent) { resumeOnFocus = false; press { play(false) } } }

    private val onFocus = AudioManager.OnAudioFocusChangeListener { change ->
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS -> { resumeOnFocus = false; press { play(false) } }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> if (BackgroundSound.host?.playing == true) { resumeOnFocus = true; press { play(false) } } // a call
            AudioManager.AUDIOFOCUS_GAIN -> if (resumeOnFocus) { resumeOnFocus = false; press { play(true) } }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun begin() {
        BackgroundSound.service = this
        resumeOnFocus = false; quietSince = 0; goneSince = 0; shown = null
        session = MediaSession(this, "GhostCableTV").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() = resume()
                override fun onPause() { resumeOnFocus = false; press { play(false) } }
                override fun onStop() = stopHere()
                override fun onSkipToNext() = press { step(1) }
                override fun onSkipToPrevious() = press { step(-1) }
                override fun onFastForward() = press { step(1) }
                override fun onRewind() = press { step(-1) }
                override fun onSeekTo(pos: Long) = press { seek(pos) }
                override fun onCustomAction(action: String, extras: Bundle?) { act(action) }
            })
            setSessionActivity(open())
        }
        val f = IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(unplugged, f, RECEIVER_NOT_EXPORTED) else registerReceiver(unplugged, f)
        session?.isActive = true
        hold()
        if (!askFocus()) press { play(false) } // in a call
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main).apply { launch { while (true) { look(); delay(1_000) } } }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // startForegroundService needs this within seconds, even when the app is already back on screen.
        lastStart = startId
        foreground()
        if (BackgroundSound.host == null) finish()
        else if (scope == null) begin()
        else intent?.action?.let(::act)
        return START_NOT_STICKY
    }

    /** Once a second: what plays may have ended, changed or been stopped (the sleep timer) by itself. */
    private fun look() {
        val h = BackgroundSound.host ?: return finish()
        val now = SystemClock.elapsedRealtime()
        goneSince = if (h.loaded) 0 else if (goneSince == 0L) now else goneSince // between two channels there is nothing for a moment
        if (goneSince > 0 && now - goneSince > GONE_MS) return finish()
        quietSince = if (h.playing) 0 else if (quietSince == 0L) now else quietSince
        if (quietSince > 0 && now - quietSince > QUIET_MS) return stopHere()
        show()
    }

    private fun act(action: String) { when (action) {
        PLAY -> resume()
        PAUSE -> { resumeOnFocus = false; press { play(false) } }
        BACK -> press { step(-1) }
        ON -> press { step(1) }
        STOP -> stopHere()
    } }

    private fun resume() { if (askFocus()) press { play(true) } }

    private fun press(what: SoundHost.() -> Unit) { BackgroundSound.host?.what(); if (BackgroundSound.host != null) show() }

    private fun stopHere() { BackgroundSound.run { host?.stop(); end() }; finish() }

    /** Swiped out of Recents: that closes the app, sound and all. */
    override fun onTaskRemoved(rootIntent: Intent?) = stopHere()

    internal fun finish() {
        if (scope != null) runCatching { unregisterReceiver(unplugged) }
        scope?.cancel(); scope = null
        wake?.let { if (it.isHeld) it.release() }; wake = null
        wifi?.let { if (it.isHeld) it.release() }; wifi = null
        if (Build.VERSION.SDK_INT >= 26) focus?.let { audio.abandonAudioFocusRequest(it) } else @Suppress("DEPRECATION") audio.abandonAudioFocus(onFocus)
        session?.run { isActive = false; release() }; session = null
        if (BackgroundSound.service === this) BackgroundSound.service = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf(lastStart) // not one asked for again since
    }

    override fun onDestroy() { super.onDestroy(); if (scope != null) finish() }

    private fun askFocus(): Boolean = (if (Build.VERSION.SDK_INT >= 26) audio.requestAudioFocus(focus ?: AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN).setAudioAttributes(attributes).setOnAudioFocusChangeListener(onFocus).build().also { focus = it })
        else @Suppress("DEPRECATION") audio.requestAudioFocus(onFocus, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN)) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED

    private fun hold() {
        wake = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "imdtv:sound").apply { setReferenceCounted(false); acquire() }
        @Suppress("DEPRECATION") // low latency (its follower) counts only with the screen on
        wifi = runCatching { applicationContext.getSystemService(WifiManager::class.java).createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "imdtv:sound").apply { acquire() } }.getOrNull()
    }

    private fun open() = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java).setAction(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE)

    private fun action(name: String, icon: Int, label: Int) = Notification.Action.Builder(Icon.createWithResource(this, icon), getString(label).trimStart { !it.isLetterOrDigit() },
        PendingIntent.getService(this, 0, Intent(this, PlaybackService::class.java).setAction(name), PendingIntent.FLAG_IMMUTABLE)).build()

    /** The session and the notification, only when something in them changed (the position runs on by itself). */
    private fun show() {
        val h = BackgroundSound.host ?: return
        val drift = (h.position - SystemClock.elapsedRealtime() * if (h.playing) 1 else 0) / 3_000
        val state = listOf(h.title, h.line, h.live, h.playing, h.length, if (h.live) 0L else drift)
        if (state == shown) return
        shown = state
        session?.setMetadata(MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, h.title).putString(MediaMetadata.METADATA_KEY_ARTIST, h.line ?: getString(R.string.app_name))
            .putLong(MediaMetadata.METADATA_KEY_DURATION, if (h.live || h.length <= 0) -1 else h.length).build())
        var can = PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_STOP
        can = can or if (h.live) PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS else PlaybackState.ACTION_REWIND or PlaybackState.ACTION_FAST_FORWARD or if (h.length > 0) PlaybackState.ACTION_SEEK_TO else 0L
        session?.setPlaybackState(PlaybackState.Builder().setActions(can)
            .setState(if (h.playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED, if (h.live) PlaybackState.PLAYBACK_POSITION_UNKNOWN else h.position, if (h.playing) 1f else 0f)
            .apply {
                // Android 13's own player draws its buttons from here: one that skips has no place of its own there.
                if (!h.live) { addCustomAction(BACK, getString(R.string.phone_skip_back), R.drawable.ic_ph_rewind); addCustomAction(ON, getString(R.string.phone_skip_on), R.drawable.ic_ph_forward) }
                addCustomAction(STOP, getString(R.string.sound_stop), R.drawable.ic_ph_close)
            }.build())
        foreground()
    }

    private fun foreground() {
        val h = BackgroundSound.host
        if (Build.VERSION.SDK_INT >= 26) getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.sound_title), NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false); lockscreenVisibility = Notification.VISIBILITY_PUBLIC })
        @Suppress("DEPRECATION") val n = (if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CHANNEL) else Notification.Builder(this)).setSmallIcon(R.drawable.ic_tab_live)
            .setContentTitle(h?.title ?: getString(R.string.app_name)).setContentText(h?.line).setContentIntent(open()).setVisibility(Notification.VISIBILITY_PUBLIC).setShowWhen(false).setOngoing(true)
            .addAction(action(BACK, if (h?.live != false) R.drawable.ic_ph_prev else R.drawable.ic_ph_rewind, if (h?.live != false) R.string.phone_prev_channel else R.string.phone_skip_back))
            .addAction(if (h?.playing != false) action(PAUSE, R.drawable.ic_ph_pause, R.string.phone_pause) else action(PLAY, R.drawable.ic_ph_play, R.string.vod_btn_play))
            .addAction(action(ON, if (h?.live != false) R.drawable.ic_ph_next else R.drawable.ic_ph_forward, if (h?.live != false) R.string.phone_next_channel else R.string.phone_skip_on))
            .addAction(action(STOP, R.drawable.ic_ph_close, R.string.sound_stop))
            .setStyle(Notification.MediaStyle().setMediaSession(session?.sessionToken).setShowActionsInCompactView(0, 1, 2)).build()
        runCatching { if (Build.VERSION.SDK_INT >= 29) startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK) else startForeground(ID, n) }.onFailure { Log.w("IptvSound", "no notification: $it") }
    }

    internal companion object {
        const val PLAY = "play"; const val PAUSE = "pause"; const val BACK = "back"; const val ON = "on"; const val STOP = "stop"
        private const val CHANNEL = "sound"
        private const val ID = 5 // 1 recordings, 2 playlists, 3 new episodes, 4 downloads
        const val GONE_MS = 6_000L
        /** Paused this long, the stream is let go: the provider counts it. */ const val QUIET_MS = 10 * 60_000L
    }
}
