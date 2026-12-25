package org.imdtv.iptvtv.data.downloads

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import org.imdtv.iptvtv.data.db.AppDatabase
import org.imdtv.iptvtv.data.db.ProviderEntity
import org.imdtv.iptvtv.data.db.ProviderType
import org.imdtv.iptvtv.data.model.Kind
import org.imdtv.iptvtv.data.source.StreamRequest
import org.imdtv.iptvtv.recording.CaptureEnd
import org.imdtv.iptvtv.recording.RecordingStore
import org.imdtv.iptvtv.recording.StreamCapture
import java.io.IOException

/** Whether [url] can be saved: a file on the home network is at hand anyway. */
fun canDownload(url: String?): Boolean = !url.isNullOrBlank() && !url.startsWith("smb://") && !url.startsWith("/")

private val EXTENSIONS = setOf("mp4", "mkv", "avi", "ts", "m4v", "mov", "webm", "mpg", "mpeg", "wmv", "flv")
private fun path(url: String) = url.substringBefore('|').substringBefore('?')
private fun isHls(url: String) = path(url).endsWith(".m3u8", ignoreCase = true)

/** "‹name› S1E2 (12).mkv": safe on every drive, never the address, and [id] keeps it apart from any other. */
internal fun downloadFileName(d: DownloadEntity): String {
    val name = d.name.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), " ").replace(Regex("\\s+"), " ").trim(' ', '.')
        .let { n -> if (n.length <= 60) n else n.substring(0, if (n[59].isHighSurrogate()) 59 else 60) }.trim().ifEmpty { "Download" }
    val episode = if (d.season != null && d.number != null) " S${d.season}E${d.number}" else ""
    val ext = path(d.url).substringAfterLast('/').substringAfterLast('.', "").lowercase()
    return "$name$episode (${d.id}).${if (isHls(d.url)) "ts" else ext.takeIf { it in EXTENSIONS } ?: "mp4"}"
}

/**
 * Films and episodes saved to watch without the internet, one after the other ([DownloadWorker] calls [run]). A playlist allows so many
 * streams at a time: a download waits while they are being watched or recorded, and goes on from where it was.
 */
class Downloads(
    private val db: AppDatabase, http: OkHttpClient,
    /** Sees to it that [run] is called. */ private val start: suspend () -> Unit,
    /** Where new files go; null = its drive is out, or the folder gone. */ private val folder: suspend () -> RecordingStore?,
    /** What to ask the server for; null = the address couldn't be had. */ private val link: suspend (ProviderEntity, String) -> StreamRequest?,
    /** The playlist's stream limit; null = it doesn't say. */ private val limit: suspend (ProviderEntity) -> Int?,
    /** Its streams in use for anything else, now or once what is just starting has started. */ private val inUse: (ProviderEntity, starting: Boolean) -> Int,
    private val capture: StreamCapture = StreamCapture(http), private val pollMs: Long = 500,
    private val files: SavedFiles = SavedFiles(null),
) {
    private val dao = db.downloadDao()
    val list: Flow<List<DownloadEntity>> = dao.observe()

    private val _holding = MutableStateFlow(false)
    /** The next one waits for a stream to be free. */
    val holding: StateFlow<Boolean> = _holding
    private val way = MutableStateFlow(0)

    /** Something is about to play: the download lets go of its connection now, and sees whether there is room for both. */
    fun makeWay() { way.value++ }

    /** Adds what isn't there yet; one that failed or was paused goes on. */
    suspend fun add(rows: List<DownloadEntity>) {
        rows.filter { canDownload(it.url) }.forEach { d ->
            val old = dao.find(d.providerId, d.kind, d.itemId, d.episode)
            if (old == null) dao.insert(d) else if (old.status == DownloadStatus.FAILED || old.status == DownloadStatus.PAUSED || old.status == DownloadStatus.DONE && !there(old)) {
                if (old.status == DownloadStatus.DONE) dao.setBytes(old.id, 0, null)
                dao.setStatus(old.id, DownloadStatus.WAITING)
            }
        }
        start()
    }

    suspend fun pause(id: Long) = dao.setStatus(id, DownloadStatus.PAUSED)
    suspend fun resume(id: Long) { dao.setStatus(id, DownloadStatus.WAITING); start() }
    suspend fun delete(id: Long) {
        val d = dao.get(id) ?: return
        dao.delete(id) // first: the runner stops when it goes
        withContext(Dispatchers.IO) { d.location?.let(files::delete) }
    }

    private suspend fun there(d: DownloadEntity) = withContext(Dispatchers.IO) { d.location?.let { files.length(it) > 0 } == true }

    /** The file of a finished download; null = there is none (or its drive is out). */
    suspend fun fileOf(providerId: Long, kind: Kind, itemId: Long, episode: String): String? =
        dao.find(providerId, kind, itemId, episode)?.takeIf { it.status == DownloadStatus.DONE && there(it) }?.location
    suspend fun ofTitle(providerId: Long, kind: Kind, itemId: Long) = dao.ofTitle(providerId, kind, itemId)

    /** Downloads all that is waiting. [onProgress]: what is being saved now. */
    suspend fun run(onProgress: suspend (DownloadEntity) -> Unit = {}) {
        while (true) one(dao.next() ?: return, onProgress)
    }

    private enum class Stop { ASKED, BUSY }

    private suspend fun one(d: DownloadEntity, onProgress: suspend (DownloadEntity) -> Unit) {
        val p = db.providerDao().get(d.providerId) ?: return dao.finish(d.id, DownloadStatus.FAILED, DownloadFault.REFUSED)
        // A media server at home takes any number; a playlist that doesn't say is taken to allow one.
        val most = if (p.type.mediaServer || p.type == ProviderType.STREMIO) Int.MAX_VALUE else runCatchingIo { limit(p) } ?: 1
        fun busy(starting: Boolean = false) = inUse(p, starting) >= most
        if (busy()) {
            dao.setStatus(d.id, DownloadStatus.WAITING)
            _holding.value = true
            try { while (busy()) { delay(pollMs); if (dao.get(d.id)?.status != DownloadStatus.WAITING) return } } finally { _holding.value = false }
            delay(pollMs) // the server needs a moment to see the other one gone
        }
        dao.setStatus(d.id, DownloadStatus.RUNNING)
        val row = dao.get(d.id) ?: return
        val stopped = coroutineScope {
            val job = async { save(row, p, onProgress) }
            var why: Stop? = null
            val watch = launch {
                var before = way.value
                while (true) {
                    if (dao.get(d.id)?.status != DownloadStatus.RUNNING) { why = Stop.ASKED; break }
                    val now = way.value
                    if (busy(starting = now != before)) { why = Stop.BUSY; break }
                    before = now
                    // In small steps: whoever presses Play shouldn't wait.
                    var waited = 0L
                    while (waited < pollMs && way.value == before) { delay(WAY_MS); waited += WAY_MS }
                }
                job.cancel()
            }
            val end = try { job.await() } catch (e: CancellationException) { if (why == null) throw e; null } finally { watch.cancel() }
            if (end != null) finish(d.id, end.fault)
            why
        }
        if (stopped == Stop.BUSY) { dao.backToWaiting(d.id); delay(SETTLE_MS) } // until what made way has started
    }

    private fun faultOf(end: CaptureEnd) = when (end) {
        CaptureEnd.Finished -> null
        CaptureEnd.StorageFull -> DownloadFault.SPACE
        is CaptureEnd.WriteError -> DownloadFault.WRITE
        is CaptureEnd.Refused, is CaptureEnd.NoLink -> DownloadFault.REFUSED
        is CaptureEnd.Unsupported -> DownloadFault.UNSUPPORTED
        CaptureEnd.StreamLost, CaptureEnd.CantResume -> DownloadFault.LOST
    }

    private suspend fun finish(id: Long, fault: DownloadFault?) {
        if (fault != null) Log.i(TAG, "download $id: $fault")
        dao.finish(id, if (fault == null) DownloadStatus.DONE else DownloadStatus.FAILED, fault)
    }

    /** The file [d] goes on in, or a new one; null = where downloads go can't be reached. */
    private suspend fun fileFor(d: DownloadEntity): String? {
        d.location?.let { if (files.exists(it)) return it }
        val (path, out) = (folder() ?: return null).create(downloadFileName(d))
        out.close()
        dao.setLocation(d.id, path)
        return path
    }

    /** What went wrong; null = it is all there. */
    private suspend fun save(d: DownloadEntity, p: ProviderEntity, onProgress: suspend (DownloadEntity) -> Unit): Ended = withContext(Dispatchers.IO) {
        val req = runCatchingIo { link(p, d.url) } ?: return@withContext Ended(DownloadFault.REFUSED)
        val file = try { fileFor(d) } catch (e: IOException) { Log.i(TAG, "download ${d.id}: no file: $e"); return@withContext Ended(DownloadFault.WRITE) } ?: return@withContext Ended(DownloadFault.PLACE)
        Ended(faultOf(fill(d, file, req, onProgress)))
    }
    private class Ended(val fault: DownloadFault?)

    private suspend fun fill(d: DownloadEntity, file: String, req: StreamRequest, onProgress: suspend (DownloadEntity) -> Unit): CaptureEnd {
        // A playlist of pieces can't be gone on with from a byte: it starts again.
        var from = if (isHls(d.url)) 0 else files.length(file)
        var total = d.total?.takeIf { from > 0 }
        if (total != null && from >= total) return CaptureEnd.Finished
        val keep = if (files.own(file)) KEEP_FREE else 0
        val free = { files.free(file)?.let { (it - keep).coerceAtLeast(0) } }
        while (true) {
            var page = false; var big = false; var bytes = from
            onProgress(d.copy(status = DownloadStatus.RUNNING, bytes = bytes, total = total))
            val end = coroutineScope {
                val say = launch { while (true) { delay(SAY_MS); dao.setBytes(d.id, bytes, total); onProgress(d.copy(status = DownloadStatus.RUNNING, bytes = bytes, total = total)) } }
                try {
                    files.open(file, append = from > 0).use { out ->
                        capture.capture(req, out, Long.MAX_VALUE, { if (big || page) 0 else free() }, wholeFile = true, from = from, onOpen = { type, length ->
                            page = type?.startsWith("text/html", ignoreCase = true) == true // "too many connections", said politely
                            if (length != null && type?.contains("mpegurl", ignoreCase = true) != true) { total = length; big = free()?.let { it < length - from } == true }
                        }) { bytes = from + it }
                    }
                } catch (e: IOException) { CaptureEnd.WriteError(e.message.orEmpty()) }
                finally { say.cancel(); kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) { if (dao.get(d.id) == null) files.delete(file) else dao.setBytes(d.id, files.length(file), total) } }
            }
            if (page) { files.delete(file); dao.setBytes(d.id, 0, null); return CaptureEnd.Refused(null) }
            // This server only sends files from their start.
            if (end == CaptureEnd.CantResume && from > 0) { from = 0; total = null; continue }
            if (end == CaptureEnd.Finished) { total?.let { if (files.length(file) < it) return CaptureEnd.StreamLost }; onProgress(d.copy(status = DownloadStatus.DONE, bytes = files.length(file), total = files.length(file))); dao.setBytes(d.id, files.length(file), files.length(file)) }
            return end
        }
    }

    private inline fun <T> runCatchingIo(what: () -> T?): T? = try { what() } catch (e: Exception) { if (e is CancellationException) throw e; null }

    private companion object {
        const val TAG = "IptvDownload"
        const val SAY_MS = 1_500L
        const val WAY_MS = 50L
        const val SETTLE_MS = 2_000L
        const val KEEP_FREE = 500L shl 20
    }
}
