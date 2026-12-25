package org.imdtv.iptvtv.recording

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.InternalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.imdtv.iptvtv.data.source.StreamRequest
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/** How a capture ended. Stopping is coroutine cancellation (the file is flushed first). */
sealed interface CaptureEnd {
    /** The deadline was reached. */
    data object Finished : CaptureEnd
    /** No data for the retry window after data had flowed, or the HLS stream ended. */
    data object StreamLost : CaptureEnd
    /** The first request failed or closed before any data. */
    data class Refused(val code: Int?) : CaptureEnd
    data object StorageFull : CaptureEnd
    data class WriteError(val message: String) : CaptureEnd
    data class Unsupported(val why: String) : CaptureEnd
    /** Resuming a download: the server can only send it from the start. */
    data object CantResume : CaptureEnd
    /** The channel's address couldn't be had (a Stalker portal's link). */
    data class NoLink(val message: String?) : CaptureEnd
}

/**
 * Saves a live stream as received: MPEG-TS bodies are copied, HLS media playlists are polled and their segments appended
 * in order; sound that comes in a playlist of its own is put in with the picture ([TsAudioJoiner]). No other remux. Never logs the URL or headers (they can hold the login).
 */
class StreamCapture(
    private val http: OkHttpClient,
    private val clock: () -> Long = System::currentTimeMillis,
    private val sleep: suspend (Long) -> Unit = { delay(it) },
    private val retryForMs: Long = 60_000,
) {
    private class Ended(val end: CaptureEnd) : Exception()

    /** [wholeFile]: a recording of the past (catch-up): the end of the stream is the end, and a drop reconnects from the byte it
     *  reached (an HTTP range) instead of the live edge. [from]: bytes already saved by an earlier run (resuming).
     *  [onOpen]: what the server says it is sending: its type, and the whole file's length. */
    suspend fun capture(req: StreamRequest, out: OutputStream, deadline: Long, freeBytes: () -> Long?, wholeFile: Boolean = false, from: Long = 0,
                        onOpen: (type: String?, total: Long?) -> Unit = { _, _ -> }, onBytes: (Long) -> Unit): CaptureEnd = capture(req, out, { deadline }, freeBytes, wholeFile, from, onOpen, onBytes)

    /** [deadline] is asked each time: it moves when another recording joins ([SharedCapture]). */
    suspend fun capture(req: StreamRequest, out: OutputStream, deadline: () -> Long, freeBytes: () -> Long?, wholeFile: Boolean = false, from: Long = 0,
                        onOpen: (type: String?, total: Long?) -> Unit = { _, _ -> }, onBytes: (Long) -> Unit): CaptureEnd =
        withContext(Dispatchers.IO) {
            if (req.url.substringBefore('?').endsWith(".mpd", ignoreCase = true)) return@withContext CaptureEnd.Unsupported("DASH")
            val w = CaptureWriter(out, freeBytes, onBytes)
            var hls: HttpUrl? = null // the media playlist, once known
            var sound: Sound? = null // its sound, when that has a playlist of its own
            val seq = Seq() // outlives a failed poll, so segments already written are not appended again
            var failingSince: Long? = null
            var backoff = 1_000L
            try {
                while (true) {
                    currentCoroutineContext().ensureActive()
                    if (clock() >= deadline()) return@withContext CaptureEnd.Finished
                    try {
                        val before = w.total
                        val playlist = hls
                        if (playlist == null) {
                            val at = from + w.total
                            val parsed = fetch(req, req.url.toHttpUrl(), range = if (wholeFile && at > 0) at else null) { r ->
                                if (!r.isSuccessful) throw if (w.total == 0L && from == 0L) Ended(CaptureEnd.Refused(r.code)) else IOException("HTTP ${r.code}")
                                // Asked to go on from a byte but sent from the start: appending would repeat the programme.
                                if (wholeFile && at > 0 && r.code != 206) throw Ended(CaptureEnd.CantResume)
                                onOpen(r.header("Content-Type"), r.body!!.contentLength().takeIf { it >= 0 }?.let { it + if (r.code == 206) at else 0 })
                                val body = r.body!!.source()
                                body.request(16)
                                if (body.buffer.snapshot().utf8().removePrefix("\uFEFF").startsWith("#EXTM3U")) {
                                    parseHls(body.readUtf8(), r.request.url)?.let { it to r.request.url }
                                } else {
                                    copy(body.inputStream(), w, deadline)
                                    if (wholeFile) throw Ended(if (w.total == 0L && from == 0L) CaptureEnd.Refused(null) else CaptureEnd.Finished)
                                    if (clock() < deadline()) {
                                        if (w.total == 0L) throw Ended(CaptureEnd.Refused(null))
                                        throw IOException("stream closed")
                                    }
                                    null
                                }
                            }
                            when (val p = parsed?.first) {
                                is Hls.Master -> p.variants.maxBy { it.bandwidth }.let { v -> hls = v.url
                                    if (v.sound == null) sound = null else sound?.let { it.url = v.sound; it.shift = null } ?: run { sound = Sound(v.sound, w) } }
                                is Hls.Media -> { hls = parsed.second; appendMedia(p, req, w, seq, deadline, wholeFile, null) }
                                null -> Unit
                            }
                        } else {
                            val media = fetch(req, playlist) { r ->
                                if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
                                parseHls(r.body!!.string(), r.request.url) as? Hls.Media ?: throw IOException("not a media playlist")
                            }
                            appendMedia(media, req, w, seq, deadline, wholeFile, sound)
                            if (clock() < deadline()) sleep((media.targetSec * 500L).coerceIn(1_000, 6_000))
                        }
                        if (w.total > before) { failingSince = null; backoff = 1_000 }
                    } catch (e: IOException) {
                        // Nothing yet: a recording's first minute may fall in a short gap in the connection; a download has its own retries.
                        val nothing = w.total == 0L && from == 0L
                        if (nothing && wholeFile) return@withContext CaptureEnd.Refused(null)
                        hls = null // the media/token URL may have expired: retry from the original URL
                        val since = failingSince ?: clock().also { failingSince = it }
                        if (clock() - since >= retryForMs) return@withContext if (nothing) CaptureEnd.Refused(null) else CaptureEnd.StreamLost
                        Log.i(TAG, "stream dropped, retrying: ${e.message}")
                        sleep(backoff); backoff = (backoff * 2).coerceAtMost(10_000)
                    }
                }
                @Suppress("UNREACHABLE_CODE") CaptureEnd.Finished
            } catch (e: Ended) {
                e.end
            } catch (e: WriteFailed) {
                e.end
            } finally {
                runCatching { sound?.joiner?.finish() }
                runCatching { out.flush() }
            }
        }

    private class Seq(var last: Long = -1L)

    private class Sound(var url: HttpUrl, w: CaptureWriter) {
        val joiner = TsAudioJoiner { b, from, n -> w.write(if (from == 0) b else b.copyOfRange(from, from + n), n) }
        /** The sound's number less the picture's: 0, unless the two playlists count from different places. */
        var shift: Long? = null
        /** The picture's segment whose sound isn't listed yet, and how often it was looked for. */
        var waitingFor = -1L
        var waited = 0
        var told = false
    }

    /** The sound for segment [n] of [m] from [list]: its address, null = none, or [LATER] = not listed yet. */
    private fun soundFor(n: Long, m: Hls.Media, list: Hls.Media, s: Sound): Any? {
        val shift = s.shift ?: run {
            val apart = list.firstSeq >= m.firstSeq + m.segments.size || list.firstSeq + list.segments.size <= m.firstSeq
            (if (apart) list.firstSeq + list.segments.size - m.firstSeq - m.segments.size else 0L).also { s.shift = it }
        }
        val i = n + shift - list.firstSeq
        if (i < list.segments.size) return if (i >= 0) list.segments[i.toInt()] else null
        if (list.ended) return null
        if (s.waitingFor != n) { s.waitingFor = n; s.waited = 0 }
        return if (s.waited++ < SOUND_LOOKS) LATER else null
    }

    /** Appends the segments after [seq]; updates it after each segment written. */
    private suspend fun appendMedia(m: Hls.Media, req: StreamRequest, w: CaptureWriter, seq: Seq, deadline: () -> Long, wholeFile: Boolean, sound: Sound?) {
        m.unsupported?.let { throw Ended(CaptureEnd.Unsupported(it)) }
        val newest = m.firstSeq + m.segments.size - 1
        // The encoder restarted (sequence went backwards): take the new numbering from its start.
        if (seq.last > newest) { seq.last = m.firstSeq - 1; sound?.shift = null }
        if (seq.last >= newest && !m.ended) return // nothing new
        val sounds = sound?.let { s -> fetch(req, s.url) { r ->
            if (!r.isSuccessful) throw IOException("sound: HTTP ${r.code}")
            parseHls(r.body!!.string(), r.request.url) as? Hls.Media ?: throw IOException("sound: not a media playlist")
        } }
        m.segments.forEachIndexed { i, url ->
            val n = m.firstSeq + i
            if (n <= seq.last) return@forEachIndexed
            if (clock() >= deadline()) return
            if (sound != null && sounds != null) {
                val of = soundFor(n, m, sounds, sound)
                if (of === LATER) return // with the next look at the playlists
                val bytes = (of as HttpUrl?)?.let { u -> fetch(req, u) { r -> if (r.isSuccessful) r.body!!.source().let { b -> if (b.request(SOUND_MAX + 1)) null else b.readByteArray() } else null } }
                if (!sound.joiner.startSegment(n, bytes, i in m.breaks) && !sound.told) { sound.told = true; Log.w(TAG, "no sound for a segment: ${sounds.unsupported ?: if (bytes == null) "not there" else "unknown format"}") }
            }
            fetch(req, url) { r ->
                if (r.isSuccessful) { if (sound != null) try { copy(r.body!!.byteStream(), sound.joiner) } finally { sound.joiner.endSegment() } else copy(r.body!!.byteStream(), w) { Long.MAX_VALUE } }
                else Log.i(TAG, "segment skipped: HTTP ${r.code}") // gone already: skip it rather than stall
            }
            seq.last = n
        }
        if (m.ended) throw Ended(if (w.total == 0L) CaptureEnd.Refused(null) else if (wholeFile) CaptureEnd.Finished else CaptureEnd.StreamLost)
    }

    private fun copy(input: InputStream, j: TsAudioJoiner) {
        val buf = ByteArray(64 * 1024)
        while (true) { val n = input.read(buf); if (n < 0) return; j.video(buf, 0, n) }
    }

    private fun copy(input: InputStream, w: CaptureWriter, deadline: () -> Long) {
        val buf = ByteArray(64 * 1024)
        while (clock() < deadline()) {
            val n = input.read(buf)
            if (n < 0) return
            w.write(buf, n)
        }
    }

    @OptIn(InternalCoroutinesApi::class)
    /** Runs [use] on the response; a stop (cancellation) cancels the call so a blocked read returns at once. */
    private suspend fun <T> fetch(req: StreamRequest, url: HttpUrl, range: Long? = null, use: (Response) -> T): T {
        val call: Call = http.newCall(Request.Builder().url(url).apply {
            req.headers.forEach { (k, v) -> header(k, v) }
            range?.let { header("Range", "bytes=$it-") }
        }.build())
        val handle = currentCoroutineContext()[Job]?.invokeOnCompletion(onCancelling = true) { call.cancel() }
        try {
            return call.execute().use(use)
        } catch (e: IOException) {
            currentCoroutineContext().ensureActive() // cancelled: surface as cancellation, not a stream drop
            throw e
        } finally {
            handle?.dispose()
        }
    }

}

internal class WriteFailed(val end: CaptureEnd) : Exception()

/** One recording's file: checks the free space and tells a full disk from other write errors. */
internal class CaptureWriter(private val out: OutputStream, private val freeBytes: () -> Long?, private val onBytes: (Long) -> Unit) {
    var total = 0L
        private set
    private var checkedBlock = -1L

    fun write(buf: ByteArray, n: Int) {
        val block = total / SPACE_CHECK
        if (block != checkedBlock) {
            checkedBlock = block
            freeBytes()?.let { if (it < MIN_FREE) { Log.w(TAG, "stopping: only $it bytes free"); throw WriteFailed(CaptureEnd.StorageFull) } }
        }
        try {
            out.write(buf, 0, n)
        } catch (e: WriteFailed) {
            throw e
        } catch (e: Exception) { // smbj reports a refused write as a RuntimeException (SMBApiException), not an IOException
            val m = e.message.orEmpty()
            Log.w(TAG, "write failed: $e")
            throw WriteFailed(if (listOf("ENOSPC", "No space", "DISK_FULL", "QUOTA_EXCEEDED").any { it in m }) CaptureEnd.StorageFull
                else CaptureEnd.WriteError(m.ifEmpty { "write error" }))
        }
        val before = total
        total += n
        if (total / MIB != before / MIB) {
            try { out.flush() } catch (e: IOException) { throw WriteFailed(CaptureEnd.WriteError(e.message ?: "write error")) }
            onBytes(total)
        }
    }
}

private const val TAG = "IptvRecord"
private val LATER = Any()
/** Sound listed later than its picture is waited for this many times, about half a segment each. */
private const val SOUND_LOOKS = 4
private const val SOUND_MAX = 16L shl 20
private const val MIB = 1L shl 20
private const val SPACE_CHECK = 32 * MIB
private const val MIN_FREE = 64 * MIB
