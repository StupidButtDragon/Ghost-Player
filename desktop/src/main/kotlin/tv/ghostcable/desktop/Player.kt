package tv.ghostcable.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.imdtv.iptvtv.data.source.StreamRequest
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import uk.co.caprica.vlcj.factory.MediaPlayerFactory
import uk.co.caprica.vlcj.player.base.MediaPlayer
import uk.co.caprica.vlcj.player.base.MediaPlayerEventAdapter
import uk.co.caprica.vlcj.player.embedded.videosurface.CallbackVideoSurface
import uk.co.caprica.vlcj.player.embedded.videosurface.VideoSurfaceAdapters
import uk.co.caprica.vlcj.player.embedded.videosurface.callback.BufferFormat
import uk.co.caprica.vlcj.player.embedded.videosurface.callback.BufferFormatCallback
import java.io.File
import java.nio.ByteBuffer
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import javax.swing.SwingUtilities

data class Track(val id: Int, val name: String)
enum class PlayState { IDLE, LOADING, PLAYING, PAUSED, ENDED, FAILED }

/**
 * VLC's engine, drawing into the app's own window. Every VLC call runs on [work], one at a time: VLC may hang if called from its own events.
 * What the screen shows is written on the UI thread.
 */
class Player(volume: Int, hardware: Boolean) {
    var state by mutableStateOf(PlayState.IDLE); private set
    var position by mutableStateOf(0L); private set
    var length by mutableStateOf(0L); private set
    var volume by mutableStateOf(volume); private set
    var muted by mutableStateOf(false); private set
    var audio by mutableStateOf(emptyList<Track>()); private set
    var subtitles by mutableStateOf(emptyList<Track>()); private set
    var audioNow by mutableStateOf(-1); private set
    var subtitleNow by mutableStateOf(-1); private set
    /** Width over height as it should look: older channels are stored squeezed. */
    var aspect by mutableStateOf(16f / 9); private set
    var picture by mutableStateOf(""); private set
    /** Counts up with each picture, so the screen draws it. */
    var frame by mutableStateOf(0L); private set
    /** No VLC engine: nothing can play. */
    var broken by mutableStateOf<String?>(null); private set

    private val work = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "vlc").apply { isDaemon = true } }
    private var factory: MediaPlayerFactory? = null
    private var player: uk.co.caprica.vlcj.player.embedded.EmbeddedMediaPlayer? = null
    private var onEnd: () -> Unit = {}
    private var request: StreamRequest? = null
    /** Other links to the same thing, tried when the first gives no picture. */
    private var others = emptyList<StreamRequest>()
    private var before = 0L
    private var live = false
    private var tries = 0
    /** Grows with each play and stop: late news about an earlier stream is dropped. */
    @Volatile private var turn = 0L
    /** The turn VLC is really on: its events and pictures belong to it. */
    @Volatile private var opened = 0L
    private val lock = Any()
    private var image: Image? = null
    private var bytes = ByteArray(0)
    @Volatile var frames = 0L; private set

    private fun ui(f: () -> Unit) = SwingUtilities.invokeLater(f)
    private fun ui(of: Long, f: () -> Unit) = SwingUtilities.invokeLater { if (of == turn) f() }

    init {
        work.execute {
            try {
                System.getProperty("compose.application.resources.dir")?.let { File(it, "vlc") }?.takeIf { File(it, "libvlc.dll").exists() }?.let { dir ->
                    uk.co.caprica.vlcj.binding.support.runtime.RuntimeUtil.getLibVlcLibraryName().let { com.sun.jna.NativeLibrary.addSearchPath(it, dir.path) }
                    com.sun.jna.NativeLibrary.addSearchPath(uk.co.caprica.vlcj.binding.support.runtime.RuntimeUtil.getLibVlcCoreLibraryName(), dir.path)
                    // libvlc.dll needs libvlccore.dll, which Windows wouldn't look for here.
                    com.sun.jna.NativeLibrary.getInstance(uk.co.caprica.vlcj.binding.support.runtime.RuntimeUtil.getLibVlcCoreLibraryName())
                }
                val f = MediaPlayerFactory(null as uk.co.caprica.vlcj.factory.discovery.NativeDiscovery?, "--no-video-title-show", "--no-osd", "--no-stats", "--no-snapshot-preview", "--quiet",
                    "--network-caching=1500", if (hardware) "--avcodec-hw=any" else "--avcodec-hw=none")
                factory = f
                player = f.mediaPlayers().newEmbeddedMediaPlayer().also { p ->
                    p.videoSurface().set(CallbackVideoSurface(Format(), ::draw, true, VideoSurfaceAdapters.getVideoSurfaceAdapter()))
                    p.events().addMediaPlayerEventListener(Events())
                }
                log("VLC ${f.application().version()}")
                work.scheduleWithFixedDelay({ runCatching(::watch) }, 500, 500, TimeUnit.MILLISECONDS)
            } catch (e: Throwable) { log("VLC did not start: $e"); ui { broken = "The video engine didn't start. Installing the app again usually fixes this." } }
        }
    }

    /** Plays [r] from [from] ms; a live stream that stops is opened again. [ended] is called when a film or episode is over. */
    fun play(r: StreamRequest, live: Boolean, from: Long = 0, others: List<StreamRequest> = emptyList(), ended: () -> Unit = {}) {
        val t = ++turn
        state = PlayState.LOADING; position = from; length = 0; audio = emptyList(); subtitles = emptyList(); picture = ""
        onEnd = ended
        clear()
        work.execute { if (t == turn) { request = r; this.others = others; before = frames; this.live = live; tries = 0; opened = t; open(r, from) } }
    }

    private fun open(r: StreamRequest, from: Long) {
        val options = buildList {
            r.headers["User-Agent"]?.let { add(":http-user-agent=$it") }
            r.headers["Referer"]?.let { add(":http-referrer=$it") }
            add(":http-reconnect")
            if (from > 0) add(":start-time=${from / 1000.0}")
        }
        player?.media()?.play(r.url, *options.toTypedArray())
        player?.audio()?.setVolume(volume)
    }

    fun stop() { turn++; state = PlayState.IDLE; onEnd = {}; clear(); work.execute { request = null; player?.controls()?.stop() } }
    fun toggle() { if (state == PlayState.FAILED || state == PlayState.ENDED) return retry(); work.execute { player?.controls()?.pause() } }
    fun retry() { val t = turn; val at = if (state == PlayState.ENDED) 0 else position; state = PlayState.LOADING; work.execute { if (t == turn) { tries = 0; request?.let { open(it, if (live) 0 else at) } } } }
    fun seek(ms: Long) { val to = ms.coerceIn(0, (length - 2000).coerceAtLeast(0)); position = to; work.execute { player?.controls()?.setTime(to) } }
    fun changeVolume(v: Int) { volume = v.coerceIn(0, 100); muted = false; work.execute { player?.audio()?.isMute = false; player?.audio()?.setVolume(volume) } }
    fun mute() { muted = !muted; val m = muted; work.execute { player?.audio()?.isMute = m } }
    fun chooseAudio(id: Int) { audioNow = id; work.execute { player?.audio()?.setTrack(id) } }
    fun chooseSubtitle(id: Int) { subtitleNow = id; work.execute { player?.subpictures()?.setTrack(id) } }
    fun close() { turn++; work.execute { runCatching { player?.controls()?.stop(); player?.release(); factory?.release() } }; work.shutdown(); work.awaitTermination(3, TimeUnit.SECONDS) }

    /** Twice a second: the place, the tracks, and the sound level, which VLC only takes once sound has started. */
    private fun watch() {
        val p = player ?: return; val t = turn
        if (!p.status().isPlaying) return
        val at = p.status().time(); val len = p.status().length()
        if (!muted && p.audio().volume() != volume) p.audio().setVolume(volume)
        fun list(l: List<uk.co.caprica.vlcj.player.base.TrackDescription>) = l.map { Track(it.id(), it.description()) }
        val a = list(p.audio().trackDescriptions()).filter { it.id >= 0 }; val s = list(p.subpictures().trackDescriptions()).filter { it.id >= 0 }
        val an = p.audio().track(); val sn = p.subpictures().track()
        val v = p.media().info()?.videoTracks()?.firstOrNull()
        ui(t) {
            position = at; length = if (live) 0 else len; audio = a; subtitles = s; audioNow = an; subtitleNow = sn
            if (v != null && v.width() > 0 && v.height() > 0) {
                val pixel = if (v.sampleAspectRatio() > 0 && v.sampleAspectRatioBase() > 0) v.sampleAspectRatio().toFloat() / v.sampleAspectRatioBase() else 1f
                aspect = (v.width() * pixel / v.height()).coerceIn(.4f, 4f); picture = "${v.width()}×${v.height()}"
            }
        }
    }

    private inner class Events : MediaPlayerEventAdapter() {
        override fun playing(m: MediaPlayer) { val t = opened; ui(t) { state = PlayState.PLAYING } }
        override fun paused(m: MediaPlayer) { val t = opened; ui(t) { state = PlayState.PAUSED } }
        override fun finished(m: MediaPlayer) { val t = opened; work.execute { if (t == turn) over(false) } }
        override fun error(m: MediaPlayer) { val t = opened; work.execute { if (t == turn) over(true) } }
    }

    /** A stream stopped: live ones are opened again, 5 times over about half a minute, as providers drop them now and then. */
    private fun over(failed: Boolean) {
        others.firstOrNull()?.takeIf { frames == before }?.let { n -> others = others.drop(1); request = n; open(n, 0); return }
        val r = request ?: return; val t = turn
        if (!live && !failed) { ui(t) { state = PlayState.ENDED; onEnd() }; return }
        if (tries >= if (live) 5 else 1) { log("Stream gave up: ${safeUrl(r.url)}"); ui(t) { state = PlayState.FAILED }; return }
        tries++
        ui(t) { state = PlayState.LOADING; }
        val seen = frames; val from = if (live) 0 else position
        work.schedule({ if (t == turn) open(r, from) }, minOf(tries * 2L, 8), TimeUnit.SECONDS)
        // It ran for a while after opening again: the next drop gets its own tries.
        work.schedule({ if (t == turn && frames > seen + 500) tries = 0 }, 60, TimeUnit.SECONDS)
    }

    /** The size VLC should hand over: the picture's own, at most 1440 lines, which keeps 4K smooth. */
    private class Format : BufferFormatCallback {
        override fun getBufferFormat(w: Int, h: Int): BufferFormat {
            val k = minOf(1.0, 2560.0 / w, 1440.0 / h)
            val x = (w * k).toInt() and 1.inv(); val y = (h * k).toInt() and 1.inv()
            return BufferFormat("RV32", x, y, intArrayOf(x * 4), intArrayOf(y))
        }
        override fun allocatedBuffers(b: Array<out ByteBuffer>) {}
    }

    private fun draw(m: MediaPlayer, b: Array<out ByteBuffer>, f: BufferFormat) {
        val n = f.width * f.height * 4
        val t = opened
        synchronized(lock) {
            if (bytes.size != n) bytes = ByteArray(n)
            b[0].rewind(); b[0].get(bytes, 0, n)
            val new = Image.makeRaster(ImageInfo(f.width, f.height, ColorType.BGRA_8888, ColorAlphaType.OPAQUE), bytes, f.width * 4)
            if (t != turn) { new.close(); return }
            image?.close(); image = new
        }
        frames++
        ui(t) { frame++ }
    }
    private fun clear() { synchronized(lock) { image?.close(); image = null }; frame++ }
    /** Draws the latest picture with [f]; nothing yet = not called. */
    fun withImage(f: (Image) -> Unit) = synchronized(lock) { image?.let(f) }
}
