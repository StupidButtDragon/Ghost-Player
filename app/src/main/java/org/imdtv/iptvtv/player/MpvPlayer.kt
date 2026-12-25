package org.imdtv.iptvtv.player

import android.content.Context
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.TrackGroup
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import dev.jdtech.mpv.MPVLib
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** A stream for [MpvPlayer]. [lengthMs]: cut there (catch-up), 0 = its own length. [bufferMs]: loaded before it plays, 0 = the default. */
internal class MpvRequest(
    val url: String, val headers: Map<String, String> = emptyMap(), val live: Boolean = false, val startMs: Long = 0, val lengthMs: Long = 0,
    val bufferMs: Int = 0, var audioDelayMs: Int = 0, var subtitleDelayMs: Int = 0, val subtitles: List<Subtitle> = emptyList(),
) {
    class Subtitle(val url: String, val label: String?, val language: String?)
}

/**
 * libmpv (FFmpeg) as a Media3 [Player], so the same views, controls and menus work with either engine. Main thread only; every
 * call into libmpv is made on a thread of its own, as one can wait for the network.
 */
@OptIn(UnstableApi::class)
internal class MpvPlayer(private val context: Context, private val core: MpvCore = LibMpv) : SimpleBasePlayer(Looper.getMainLooper()) {
    private val main = Handler(Looper.getMainLooper())
    private val thread = HandlerThread("mpv").apply { start() }
    private val worker = Handler(thread.looper)

    private var request: MpvRequest? = null
    private var uid = Any()
    private var playWhenReady = true
    private var stopped = true
    private var error: PlaybackException? = null
    private var ended = false
    /** The first picture or sound is out; false again while a seek is under way. */
    private var running = false
    private var stalled = false // paused by libmpv to fill its buffer
    private var firstFrame = false
    private var seekTo: Long? = null // shown as the position until libmpv has got there
    private var params: TrackSelectionParameters = TrackSelectionParameters.getDefaults(context)
    private var volume = 1f
    private var speed = 1f
    private var tracks: Tracks = Tracks.EMPTY
    private var size = VideoSize.UNKNOWN
    private val problems = ArrayDeque<String>()

    /** Observed properties' last values, written by libmpv's thread. */
    private val props = ConcurrentHashMap<String, Any>()
    /** libmpv has begun on this request: an end told before that is the last stream's. */
    private var begun = false
    @Volatile private var timedAt = 0L // when time-pos last came
    private fun number(name: String): Double? = (props[name] as? Number)?.toDouble()

    private val events = object : MpvCore.Events {
        override fun event(id: Int) { val of = uid; main.post { if (of === uid) onEvent(id) } }
        override fun property(name: String, value: Any?) {
            if (value == null) props.remove(name) else props[name] = value
            if (name == "time-pos") timedAt = SystemClock.elapsedRealtime()
            if (name == "idle-active" && value == true) closing.getAndSet(null)?.countDown()
            if (name in SHOWN) main.post { if (request != null) onProperty(name) }
        }
        override fun problem(text: String) { main.post { problems.addLast(text); if (problems.size > 12) problems.removeFirst() } }
    }

    init {
        call {
            core.create(context, OPTIONS + deviceOptions(context), OBSERVED, events)
            Log.i(TAG, "libmpv started")
        }
    }

    /** Runs [f] on libmpv's thread, in order. */
    private fun call(f: () -> Unit) { worker.post { runCatching(f).onFailure { Log.w(TAG, "libmpv: $it") } } }

    /** Plays [r], once [after] (the last stream's connection closing) is done: accounts allow few connections. */
    fun load(r: MpvRequest, after: Thread? = null) {
        // The rest stays: libmpv only tells of a change, and the next film may be the same size or length ([refresh]).
        props.remove("time-pos"); props.remove("eof-reached")
        request = r
        uid = Any()
        stopped = false; error = null; ended = false; running = false; stalled = false; begun = false
        seekTo = r.startMs
        tracks = Tracks.EMPTY; size = VideoSize.UNKNOWN; speed = 1f
        problems.clear()
        params = params.buildUpon().clearOverrides().build() // the last stream's tracks
        val pause = !playWhenReady; val text = captionStyle(context) + textSettings(params)
        call {
            after?.join(CLOSE_MS)
            core.command("change-list", "http-header-fields", "clr", "")
            for ((k, v) in r.headers) if (!k.equals("User-Agent", true)) core.command("change-list", "http-header-fields", "append", "$k: $v")
            core.set("user-agent", r.headers.entries.find { it.key.equals("User-Agent", true) }?.value ?: System.getProperty("http.agent") ?: "Android")
            core.set("start", if (r.startMs > 0) seconds(r.startMs) else "none")
            core.set("length", if (r.lengthMs > 0) seconds(r.lengthMs - r.startMs) else "none")
            core.set("cache-pause-initial", if (r.bufferMs > 0) "yes" else "no")
            core.set("cache-pause-wait", seconds(maxOf(r.bufferMs, 1_000).toLong()))
            core.set("demuxer-readahead-secs", if (r.bufferMs > 0 || !r.live) "${maxOf(r.bufferMs / 1000, 30)}" else "10")
            core.set("audio-delay", seconds(r.audioDelayMs.toLong()))
            core.set("sub-delay", seconds(r.subtitleDelayMs.toLong()))
            core.set("speed", "1")
            text.forEach { (k, v) -> core.set(k, v) }
            core.set("pause", if (pause) "yes" else "no")
            core.command("loadfile", r.url, "replace")
        }
        invalidateState()
    }

    /** Lets the stream go; the thread returned ends once its connection is closed (or after a moment). */
    fun unload(): Thread? {
        if (request == null) return null
        request = null; stopped = true; uid = Any()
        tracks = Tracks.EMPTY; size = VideoSize.UNKNOWN; error = null
        val done = CountDownLatch(1)
        call { closing.set(done); if (props["idle-active"] == true) done.countDown(); core.command("stop") }
        invalidateState()
        return Thread({ done.await(CLOSE_MS, TimeUnit.MILLISECONDS) }, "mpv-close").apply { isDaemon = true; start() }
    }
    private val closing = java.util.concurrent.atomic.AtomicReference<CountDownLatch?>()

    fun setSubtitleDelay(ms: Int) { request?.subtitleDelayMs = ms; call { core.set("sub-delay", seconds(ms.toLong())) } }
    fun setAudioDelay(ms: Int) { request?.audioDelayMs = ms; call { core.set("audio-delay", seconds(ms.toLong())) } }

    private fun onEvent(id: Int) {
        if (request == null) return
        when (id) {
            MPVLib.MPV_EVENT_START_FILE -> begun = true
            MPVLib.MPV_EVENT_FILE_LOADED -> {
                problems.clear()
                refresh()
                request?.subtitles?.forEach { s -> call { core.command("sub-add", s.url, "auto", s.label.orEmpty(), s.language.orEmpty()) } }
            }
            MPVLib.MPV_EVENT_PLAYBACK_RESTART -> {
                seekTo = seekTo?.takeIf { timedAt < SystemClock.elapsedRealtime() - 500 } // the new time may come just after
                if (seekTo != null) main.postDelayed({ if (running) seekTo = null }, 300)
                running = true; ended = props["eof-reached"] == true && request?.live != true && !cutShort(); refresh(); showFrame()
                val of = uid; main.postDelayed({ if (of === uid) pictureKnown() }, 300)
            }
            MPVLib.MPV_EVENT_VIDEO_RECONFIG -> if (running) showFrame()
            // A stream that ended by itself is told apart by eof-reached (keep-open); this is one that couldn't be opened or broke off.
            MPVLib.MPV_EVENT_END_FILE -> { val of = uid; if (begun) main.postDelayed({ if (of === uid && props["idle-active"] == true) broke() }, 150) }
        }
        invalidateState()
    }

    private fun onProperty(name: String) {
        when (name) {
            "idle-active" -> { if (props[name] == true && !stopped && running) broke(); return }
            "eof-reached" -> if (props[name] == true && running) { if (request?.live == true || cutShort()) return broke() else ended = true } else ended = false
            "video-params/gamma" -> if (running) pictureKnown()
            else -> refresh()
        }
        invalidateState()
    }

    /** The tracks and the size, once they are this stream's and no longer the last one's. */
    private fun refresh() {
        if (!begun) return
        tracks = parseTracks(props["track-list"] as? String)
        // Before the first picture libmpv gives the size of its empty window.
        if (running) size = VideoSize(number("dwidth")?.toInt() ?: 0, number("dheight")?.toInt() ?: 0).takeIf { it.width > 0 && it.height > 0 } ?: VideoSize.UNKNOWN
        stalled = running && props["paused-for-cache"] == true
    }
    private fun pictureKnown() { if (size.width > 0) onPicture(size.width, props["video-params/gamma"] in HDR) }

    /** A film whose connection was lost for good also "ends": not near its real end, it is loaded again from there instead. */
    private fun cutShort(): Boolean {
        val at = number("time-pos") ?: return false
        val length = number("duration")?.takeIf { it > 0 && request?.lengthMs == 0L } ?: return false
        return at < length - maxOf(30.0, length * .05)
    }

    private fun broke() {
        if (error != null || stopped) return
        error = mpvError(problems.toList(), running)
        Log.w(TAG, "libmpv: ${error?.errorCodeName}: ${problems.joinToString(" / ") { hideLinks(it) }}")
        running = false; seekTo = position()
        invalidateState()
    }

    /** Views keep a black cover on until told of a picture. */
    private fun showFrame() {
        if (surface == null || !tracks.containsType(C.TRACK_TYPE_VIDEO) || !running) return
        firstFrame = true; invalidateState(); firstFrame = false
    }

    private fun position(): Long {
        seekTo?.let { return it }
        val at = ((number("time-pos") ?: return 0L) * 1000).toLong().coerceAtLeast(0)
        // libmpv tells the time with each picture; in between it is worked out, but never far.
        val on = running && playWhenReady && !stalled && !ended && error == null
        return if (on) at + ((SystemClock.elapsedRealtime() - timedAt).coerceIn(0, 500) * speed).toLong() else at
    }
    private fun bufferedMs(): Long = ((number("demuxer-cache-duration") ?: 0.0) * 1000).toLong().coerceAtLeast(0)
    private val positionNow = PositionSupplier { position() }
    private val bufferedNow = PositionSupplier { position() + bufferedMs() }
    private val aheadNow = PositionSupplier { bufferedMs() }

    override fun getState(): State {
        val b = State.Builder().setAvailableCommands(COMMANDS).setPlayWhenReady(playWhenReady, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
            .setPlaybackParameters(PlaybackParameters(speed)).setVolume(volume).setTrackSelectionParameters(params).setVideoSize(size).setNewlyRenderedFirstFrame(firstFrame)
        val r = request ?: return b.setPlaybackState(Player.STATE_IDLE).build()
        val length = if (r.live) null else r.lengthMs.takeIf { it > 0 } ?: number("duration")?.takeIf { begun }?.takeIf { it > 0 }?.let { (it * 1000).toLong() }
        val item = MediaItemData.Builder(uid).setMediaItem(MediaItem.fromUri(r.url)).setTracks(tracks).setIsSeekable(!r.live && begun && props["seekable"] == true)
            .setIsDynamic(r.live).setDurationUs(length?.let { it * 1000 } ?: C.TIME_UNSET).build()
        val state = when { stopped || error != null -> Player.STATE_IDLE; ended -> Player.STATE_ENDED; running && !stalled -> Player.STATE_READY; else -> Player.STATE_BUFFERING }
        return b.setPlaylist(listOf(item)).setCurrentMediaItemIndex(0).setContentPositionMs(positionNow).setContentBufferedPositionMs(bufferedNow)
            .setTotalBufferedDurationMs(aheadNow).setPlaybackState(state).setPlayerError(error).setIsLoading(state == Player.STATE_BUFFERING).build()
    }

    private val done: ListenableFuture<*> get() = Futures.immediateVoidFuture()

    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
        this.playWhenReady = playWhenReady
        call { core.set("pause", if (playWhenReady) "no" else "yes") }
        return done
    }

    override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int): ListenableFuture<*> {
        val to = if (positionMs == C.TIME_UNSET) 0 else positionMs.coerceAtLeast(0)
        if (request == null || request?.live == true) return done
        if (running && props["seekable"] != true) return done
        seekTo = to; ended = false
        if (error != null || stopped) return done // starts there when it is loaded again
        if (running) call { core.command("seek", seconds(to), "absolute") } else request?.let { load(it.at(to)) }
        running = false
        return done
    }
    private fun MpvRequest.at(ms: Long) = MpvRequest(url, headers, live, ms, lengthMs, bufferMs, audioDelayMs, subtitleDelayMs, subtitles)

    /** After an error or a stop: loads the stream again, a film where it was. */
    override fun handlePrepare(): ListenableFuture<*> {
        val r = request
        if (r != null && (error != null || stopped)) load(if (r.live) r else r.at(position()))
        return done
    }

    override fun handleStop(): ListenableFuture<*> {
        if (!stopped) { seekTo = position(); stopped = true; running = false; call { core.command("stop") } }
        error = null
        return done
    }

    /** The one instance stays for the app's life (the library can't have a second); only the stream goes. */
    override fun handleRelease(): ListenableFuture<*> { unload(); bind(null); return done }

    override fun handleSetVolume(volume: Float): ListenableFuture<*> {
        this.volume = volume
        call { core.set("volume", "${(volume * 100).toInt()}") }
        return done
    }

    override fun handleSetPlaybackParameters(playbackParameters: PlaybackParameters): ListenableFuture<*> {
        speed = playbackParameters.speed
        call { core.set("speed", "${playbackParameters.speed}") }
        return done
    }

    override fun handleSetTrackSelectionParameters(trackSelectionParameters: TrackSelectionParameters): ListenableFuture<*> {
        val old = textSettings(params)
        params = trackSelectionParameters
        val new = textSettings(params).filter { old[it.key] != it.value }
        if (new.isNotEmpty()) call { new.forEach { (k, v) -> core.set(k, v) } }
        return done
    }

    /** The font first: libmpv takes it when it opens the subtitle track. */
    private fun textSettings(p: TrackSelectionParameters): Map<String, String> {
        val picked = p.overrides.values.firstOrNull { it.type == C.TRACK_TYPE_TEXT }?.mediaTrackGroup?.getFormat(0)?.language?.takeIf { it != C.LANGUAGE_UNDETERMINED }
        val font = subtitleFont(picked ?: p.preferredTextLanguages.firstOrNull() ?: java.util.Locale.getDefault().language)
        val dir = font?.let { fontDir(it.second) }
        return mapOf("sub-fonts-dir" to dir.orEmpty(), "sub-font" to (font?.first?.takeIf { dir != null } ?: "sans-serif")) + trackSettings(p)
    }

    /** A folder with just the device's own font whose file starts with [file]; null if it has none. */
    private fun fontDir(file: String): String? = runCatching {
        val dir = java.io.File(context.filesDir, "mpv/$file")
        if (dir.list().isNullOrEmpty()) {
            val font = java.io.File("/system/fonts").listFiles { f -> f.name.startsWith("$file-") }.orEmpty().let { all -> all.firstOrNull { "Regular" in it.name } ?: all.firstOrNull { "VF" in it.name } } ?: return null
            dir.mkdirs()
            android.system.Os.symlink(font.path, java.io.File(dir, font.name).path)
        }
        dir.path
    }.getOrNull()

    // ---- The picture: libmpv draws on the view's own surface while it exists.

    private var view: SurfaceHolder? = null
    private var surface: Surface? = null
    private val holderEvents = object : SurfaceHolder.Callback {
        override fun surfaceCreated(holder: SurfaceHolder) { if (holder === view) draw(holder.surface) }
        override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) { if (holder === view) call { core.set("android-surface-size", "${width}x$height") } }
        override fun surfaceDestroyed(holder: SurfaceHolder) { if (holder === view) draw(null) }
    }

    override fun handleSetVideoOutput(videoOutput: Any): ListenableFuture<*> {
        when (videoOutput) {
            is SurfaceView -> bind(videoOutput.holder)
            is SurfaceHolder -> bind(videoOutput)
            is Surface -> { bind(null); draw(videoOutput) }
        }
        return done
    }

    override fun handleClearVideoOutput(videoOutput: Any?): ListenableFuture<*> {
        val holder = (videoOutput as? SurfaceView)?.holder ?: videoOutput
        if (holder == null || holder === view || holder === surface) bind(null)
        return done
    }

    private fun bind(holder: SurfaceHolder?) {
        if (holder != null && holder === view) return
        view?.removeCallback(holderEvents)
        view = holder
        draw(holder?.surface?.takeIf { it.isValid })
        holder?.addCallback(holderEvents)
        holder?.surfaceFrame?.takeIf { surface != null && it.width() > 0 }?.let { f -> call { core.set("android-surface-size", "${f.width()}x${f.height()}") } }
    }

    private fun draw(new: Surface?) {
        if (new === surface) return
        val had = surface != null
        surface = new
        if (had) {
            // The surface dies when this returns: libmpv must have let go of it by then.
            val gone = CountDownLatch(1)
            call { try { core.set("vo", "null"); core.set("force-window", "no"); core.detach() } finally { gone.countDown() } }
            if (!gone.await(2, TimeUnit.SECONDS)) Log.w(TAG, "libmpv is slow to leave its surface")
        }
        if (new != null) {
            call { core.attach(new); core.set("force-window", "yes"); core.set("vo", "gpu") }
            main.postDelayed({ if (surface === new) showFrame() }, 400) // paused, no picture is announced
        }
    }

    /** Main thread: the picture's width and whether it is HDR, once known. */
    var onPicture: (width: Int, hdr: Boolean) -> Unit = { _, _ -> }
    /** The surface drawn on, 0 = none. */
    val surfaceWidth: Int get() = view?.surfaceFrame?.width() ?: 0

    /** For Stats for geeks. */
    fun stats(): List<String> {
        fun mbit(bits: Double) = "%.1f Mbit/s".format(java.util.Locale.ROOT, bits / 1_000_000)
        return listOfNotNull(
            "Player libmpv",
            size.takeIf { it.width > 0 }?.let { "Video ${it.width}x${it.height} ${props["video-codec"] ?: ""}" + number("container-fps")?.let { r -> " %.2f fps".format(java.util.Locale.ROOT, r) }.orEmpty() },
            number("video-bitrate")?.takeIf { it > 0 }?.let { "Video bitrate ${mbit(it)}" },
            size.takeIf { it.width > 0 }?.let { "Video decoder ${(props["hwdec-current"] as? String)?.takeIf { d -> d != "no" && d.isNotEmpty() } ?: "software"}" },
            number("frame-drop-count")?.let { "Frames dropped ${it.toInt()}" },
            props["audio-codec-name"]?.let { "Audio $it " + number("audio-params/channel-count")?.let { n -> "${n.toInt()} ch" }.orEmpty() },
            "Buffer %.1f s".format(java.util.Locale.ROOT, bufferedMs() / 1000.0),
            number("cache-speed")?.let { "Connection ${mbit(it * 8)}" },
        )
    }

    internal companion object {
        const val TAG = "IptvPlayer"
        const val CLOSE_MS = 1_500L
        private val HDR = setOf<Any?>("pq", "hlg")

        private val COMMANDS = Player.Commands.Builder().addAll(Player.COMMAND_PLAY_PAUSE, Player.COMMAND_PREPARE, Player.COMMAND_STOP,
            Player.COMMAND_SEEK_TO_DEFAULT_POSITION, Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM, Player.COMMAND_SEEK_BACK, Player.COMMAND_SEEK_FORWARD,
            Player.COMMAND_SET_SPEED_AND_PITCH, Player.COMMAND_GET_CURRENT_MEDIA_ITEM, Player.COMMAND_GET_TIMELINE, Player.COMMAND_GET_VOLUME, Player.COMMAND_SET_VOLUME,
            Player.COMMAND_SET_VIDEO_SURFACE, Player.COMMAND_GET_TRACKS, Player.COMMAND_SET_TRACK_SELECTION_PARAMETERS, Player.COMMAND_RELEASE).build()

        private val OPTIONS = mapOf(
            "config" to "yes", "load-scripts" to "no", "ytdl" to "no", "osc" to "no", "osd-level" to "0", "input-default-bindings" to "no", "terminal" to "no",
            "idle" to "yes", "force-window" to "no", "keep-open" to "always", "keep-open-pause" to "no", "msg-level" to "all=warn",
            "vo" to "null", "gpu-context" to "android", "opengl-es" to "yes", "profile" to "fast",
            // The box's own decoder first; what it can't do is decoded in software.
            "hwdec" to "mediacodec,mediacodec-copy", "hwdec-codecs" to "h264,hevc,mpeg4,mpeg2video,vp8,vp9,av1", "ao" to "audiotrack,opensles",
            // The view already has the picture's shape (or the one chosen in the menu).
            "keepaspect" to "no",
            "cache" to "yes", "network-timeout" to "20", "stream-lavf-o" to "reconnect=1,reconnect_streamed=1,reconnect_delay_max=4",
            // Only the language asked for, or a track marked forced: as with ExoPlayer.
            "subs-fallback" to "no", "subs-with-matching-audio" to "yes", "sub-auto" to "no",
        )

        /** The memory it may use, and a font: libmpv has none of its own on Android, and would show no text subtitles. */
        private fun deviceOptions(context: Context): Map<String, String> {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager
            val ram = android.app.ActivityManager.MemoryInfo().also(am::getMemoryInfo).totalMem
            val ahead = if (am.isLowRamDevice || ram < 1_600L shl 20) 24 else if (ram < 3_200L shl 20) 48 else 96
            val dir = java.io.File(context.filesDir, "mpv").apply { mkdirs() }
            val font = java.io.File(dir, "subfont.ttf")
            if (!font.exists()) runCatching { java.io.File("/system/fonts/Roboto-Regular.ttf").copyTo(font) }.onFailure { Log.w(TAG, "no font for libmpv's subtitles: $it") }
            return mapOf("config-dir" to dir.path, "demuxer-max-bytes" to "${ahead}MiB", "demuxer-max-back-bytes" to "${ahead / 3}MiB")
        }

        /** The TV's own caption settings (size, colours), which ExoPlayer's subtitles follow by themselves. */
        internal fun captionStyle(context: Context): Map<String, String> {
            val cm = (context.getSystemService(Context.CAPTIONING_SERVICE) as? android.view.accessibility.CaptioningManager)?.takeIf { it.isEnabled }
            val s = cm?.userStyle
            fun hex(c: Int) = "#%08X".format(java.util.Locale.ROOT, c)
            val back = if (s?.hasBackgroundColor() == true) s.backgroundColor else 0
            return mapOf("sub-scale" to "${cm?.fontScale ?: 1f}", "sub-color" to hex(if (s?.hasForegroundColor() == true) s.foregroundColor else -1),
                "sub-back-color" to hex(back), "sub-border-style" to if (back ushr 24 > 0) "background-box" else "outline-and-shadow")
        }

        private val SHOWN = setOf("idle-active", "eof-reached", "paused-for-cache", "track-list", "dwidth", "dheight", "duration", "seekable", "video-params/gamma")
        private val OBSERVED = mapOf(
            "idle-active" to MPVLib.MPV_FORMAT_FLAG, "eof-reached" to MPVLib.MPV_FORMAT_FLAG, "paused-for-cache" to MPVLib.MPV_FORMAT_FLAG, "seekable" to MPVLib.MPV_FORMAT_FLAG,
            "track-list" to MPVLib.MPV_FORMAT_STRING, "dwidth" to MPVLib.MPV_FORMAT_INT64, "dheight" to MPVLib.MPV_FORMAT_INT64,
            "duration" to MPVLib.MPV_FORMAT_DOUBLE, "time-pos" to MPVLib.MPV_FORMAT_DOUBLE, "demuxer-cache-duration" to MPVLib.MPV_FORMAT_DOUBLE,
            "container-fps" to MPVLib.MPV_FORMAT_DOUBLE, "video-bitrate" to MPVLib.MPV_FORMAT_DOUBLE, "cache-speed" to MPVLib.MPV_FORMAT_DOUBLE,
            "frame-drop-count" to MPVLib.MPV_FORMAT_INT64, "audio-params/channel-count" to MPVLib.MPV_FORMAT_INT64,
            "video-params/gamma" to MPVLib.MPV_FORMAT_STRING, "video-codec" to MPVLib.MPV_FORMAT_STRING, "audio-codec-name" to MPVLib.MPV_FORMAT_STRING, "hwdec-current" to MPVLib.MPV_FORMAT_STRING,
        )

        internal fun seconds(ms: Long): String = "%.3f".format(java.util.Locale.ROOT, ms / 1000.0)

        /** Logs may be sent for support: links hold the playlist's login. */
        internal fun hideLinks(s: String) = s.replace(Regex("""[a-zA-Z][a-zA-Z0-9+.-]*://\S+"""), "<link>")

        /** The font for a subtitle [language] whose letters aren't in Roboto: its name, and how its file in Android starts. libmpv finds none by itself. */
        internal fun subtitleFont(language: String): Pair<String, String>? = when (language.substringBefore('-')) {
            "ar", "fa", "ur" -> "Noto Naskh Arabic" to "NotoNaskhArabic"
            "he", "iw" -> "Noto Sans Hebrew" to "NotoSansHebrew"
            "th" -> "Noto Sans Thai" to "NotoSansThai"
            "hi", "mr", "ne" -> "Noto Sans Devanagari" to "NotoSansDevanagari"
            "ja" -> "Noto Sans CJK JP" to "NotoSansCJK"
            "ko" -> "Noto Sans CJK KR" to "NotoSansCJK"
            "zh" -> "Noto Sans CJK SC" to "NotoSansCJK"
            else -> null
        }

        /** libmpv's track settings for the player's: a track picked by hand, one kind off, or the languages asked for. */
        internal fun trackSettings(p: TrackSelectionParameters): Map<String, String> {
            fun pick(type: Int) = when {
                type in p.disabledTrackTypes -> "no"
                else -> p.overrides.values.firstOrNull { it.type == type && it.trackIndices.isNotEmpty() }?.mediaTrackGroup?.id?.substringAfter(':') ?: "auto"
            }
            return mapOf("slang" to p.preferredTextLanguages.joinToString(","), "alang" to p.preferredAudioLanguages.joinToString(","),
                "aid" to pick(C.TRACK_TYPE_AUDIO), "sid" to pick(C.TRACK_TYPE_TEXT))
        }

        /** libmpv's track-list (JSON) as Media3's tracks; a group's id is "audio:2", libmpv's own number after the colon. */
        internal fun parseTracks(json: String?): Tracks {
            val list = runCatching { Json.parseToJsonElement(json.orEmpty()).jsonArray }.getOrNull() ?: return Tracks.EMPTY
            return Tracks(list.mapNotNull { e ->
                val t: JsonObject = e.jsonObject
                fun text(k: String) = t[k]?.jsonPrimitive?.contentOrNull?.takeIf(String::isNotBlank)
                fun int(k: String) = t[k]?.jsonPrimitive?.intOrNull?.takeIf { it > 0 } ?: Format.NO_VALUE
                fun yes(k: String) = t[k]?.jsonPrimitive?.booleanOrNull == true
                val type = when (text("type")) { "video" -> if (yes("albumart") || yes("image")) return@mapNotNull null else "video"; "audio" -> "audio"; "sub" -> "text"; else -> return@mapNotNull null }
                val f = Format.Builder().setId(text("id")).setSampleMimeType("$type/${text("codec") ?: "unknown"}").setLanguage(text("lang")).setLabel(text("title"))
                    .setWidth(int("demux-w")).setHeight(int("demux-h")).setChannelCount(int("demux-channel-count")).setSampleRate(int("demux-samplerate"))
                    .setFrameRate(t["demux-fps"]?.jsonPrimitive?.doubleOrNull?.toFloat()?.takeIf { it > 0 } ?: Format.NO_VALUE.toFloat())
                    .setSelectionFlags((if (yes("default")) C.SELECTION_FLAG_DEFAULT else 0) or if (yes("forced")) C.SELECTION_FLAG_FORCED else 0).build()
                Tracks.Group(TrackGroup("$type:${text("id")}", f), false, intArrayOf(C.FORMAT_HANDLED), booleanArrayOf(yes("selected")))
            })
        }

        /** What went wrong, from libmpv's own words, as the errors the rest of the app knows. */
        internal fun mpvError(said: List<String>, played: Boolean): PlaybackException {
            val all = said.joinToString("\n")
            fun has(vararg s: String) = s.any { all.contains(it, ignoreCase = true) }
            return when {
                Regex("""HTTP error [45]\d\d|Server returned [45]""").containsMatchIn(all) -> PlaybackException("libmpv: refused by the server", null, PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS)
                has("Failed to resolve", "Connection refused", "Network is unreachable", "timed out", "No route to host") ->
                    PlaybackException("libmpv: no connection", java.net.ConnectException("libmpv"), PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED)
                played -> PlaybackException("libmpv: the stream ended", null, PlaybackException.ERROR_CODE_IO_UNSPECIFIED)
                else -> PlaybackException("libmpv: can't play this", null, PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED)
            }
        }
    }
}
