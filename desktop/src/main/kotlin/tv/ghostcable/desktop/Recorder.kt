package tv.ghostcable.desktop

import androidx.compose.runtime.mutableStateMapOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import okhttp3.OkHttpClient
import org.imdtv.iptvtv.data.source.StreamRequest
import org.imdtv.iptvtv.recording.CaptureEnd
import org.imdtv.iptvtv.recording.StreamCapture
import org.imdtv.iptvtv.recording.recordingFileName
import org.imdtv.iptvtv.recording.uniqueName
import java.io.File
import java.io.FileOutputStream

/** [CUT]: saved, but not the whole programme. [MISSED]: the app or PC was off. */
enum class RecState { PLANNED, RUNNING, DONE, CUT, FAILED, MISSED }

/**
 * One recording, from plan to file. [links] are kept through [Vault], as an M3U's can hold the login; the first is tried first.
 * [past]: a programme that is over, fetched from the provider's catch-up as fast as it comes.
 */
@Serializable data class Recording(
    val id: String, val playlist: String, val channelId: String, val channel: String, val logo: String? = null, val title: String, val start: Long, val stop: Long,
    val links: List<String>, val past: Boolean = false, val state: RecState = RecState.PLANNED, val file: String? = null, val size: Long = 0, val note: String? = null,
)

/** Records while the app is open. [change] edits the saved list; called, like everything here, on the UI thread. */
class Recorder(
    private val scope: CoroutineScope, private val http: OkHttpClient, private val list: () -> List<Recording>, private val change: ((List<Recording>) -> List<Recording>) -> Unit,
    private val folder: () -> File, private val request: (Recording, String) -> StreamRequest,
    private val retryMs: Long = 15_000, private val clock: () -> Long = System::currentTimeMillis,
) {
    private val jobs = HashMap<String, Job>()
    private val stopped = HashSet<String>()
    /** Bytes saved so far, by recording. */
    val sizes = mutableStateMapOf<String, Long>()
    val running: List<Recording> get() = list().filter { it.state == RecState.RUNNING }

    private fun update(id: String, f: (Recording) -> Recording) = change { l -> l.map { if (it.id == id) f(it) else it } }

    /** After a start: what was recording when the app or PC went off is cut short, and goes on in a new file if the programme still runs. */
    fun recover() {
        val now = clock()
        change { l -> l.flatMap { r ->
            if (r.state != RecState.RUNNING) return@flatMap listOf(r)
            val size = r.file?.let(::File)?.length() ?: 0
            val old = r.copy(state = if (size > 0) RecState.CUT else RecState.FAILED, size = size, note = "The app was closed while it recorded.")
            if (r.stop > now + 60_000 || r.past) listOf(old, r.copy(id = newId(), state = RecState.PLANNED, file = null, size = 0, start = if (r.past) r.start else now)) else listOf(old)
        } }
    }

    /** Starts what is due. Called every few seconds. */
    fun tick() {
        val now = clock()
        for (r in list()) if (r.state == RecState.PLANNED && r.id !in jobs) when {
            !r.past && r.stop <= now -> update(r.id) { it.copy(state = RecState.MISSED, note = "The app was closed at the time.") }
            r.past || r.start <= now -> start(r)
        }
    }

    private fun start(r: Recording) {
        update(r.id) { it.copy(state = RecState.RUNNING) }
        jobs[r.id] = scope.launch {
            var file: File? = null; var note: String? = null; var whole = false
            try {
                file = withContext(Dispatchers.IO) { val dir = folder().apply { mkdirs() }; File(dir, uniqueName(recordingFileName(r.channel, r.title, r.start)) { File(dir, it).exists() }).apply { createNewFile() } }
                update(r.id) { it.copy(file = file.path) }
                val end = save(r, file)
                whole = end == CaptureEnd.Finished
                note = when (end) {
                    CaptureEnd.Finished -> null
                    CaptureEnd.StorageFull -> "The disk is full."
                    is CaptureEnd.WriteError -> "The file couldn't be written."
                    is CaptureEnd.Unsupported -> "This channel's kind of stream can't be recorded."
                    is CaptureEnd.Refused -> "The provider refused the recording" + (end.code?.let { " ($it)" } ?: "") + ". It may allow only one stream at a time, or no longer have the programme."
                    else -> "The channel stopped sending."
                }
            } catch (e: CancellationException) { whole = r.id in stopped; note = if (whole) null else "The app was closed while it recorded." }
            catch (e: Exception) { log("Recording failed: ${e.javaClass.simpleName}"); note = "The folder for recordings can't be used." }
            val size = file?.length() ?: 0
            if (size == 0L) file?.delete()
            update(r.id) { it.copy(state = if (size == 0L) RecState.FAILED else if (whole) RecState.DONE else RecState.CUT, size = size, file = file?.path?.takeIf { size > 0 }, note = note ?: if (size == 0L) "Nothing arrived." else null) }
            sizes.remove(r.id); stopped.remove(r.id); jobs.remove(r.id)
        }
    }

    /** Live: goes on until the end time, however often the stream drops or is refused. */
    private suspend fun save(r: Recording, file: File): CaptureEnd = FileOutputStream(file).use { out ->
        val capture = StreamCapture(http, clock); var before = 0L
        suspend fun once(link: String): CaptureEnd {
            val end = capture.capture(request(r, Vault.open(link)), out, if (r.past) Long.MAX_VALUE else r.stop, { file.usableSpace }, wholeFile = r.past) { n -> scope.launch { if (r.id in jobs) sizes[r.id] = before + n } }
            before = file.length(); return end
        }
        var end: CaptureEnd = CaptureEnd.Refused(null)
        if (r.past) { for (l in r.links) { end = once(l); if (end !is CaptureEnd.Refused) break }; return@use end }
        while (clock() < r.stop) {
            end = once(r.links.first())
            if (end !is CaptureEnd.Refused && end != CaptureEnd.StreamLost) return@use end
            delay(minOf(retryMs, (r.stop - clock()).coerceAtLeast(1)))
        }
        // It dropped near the end but there is a file: that's the programme.
        if (end == CaptureEnd.StreamLost) CaptureEnd.Finished else end
    }

    /** Ends it now and keeps what's saved; one not begun is taken off the list. */
    fun stop(id: String) { val j = jobs[id]; if (j != null) { stopped += id; j.cancel() } else change { l -> l.filterNot { it.id == id && it.state == RecState.PLANNED } } }
    /** Takes it off the list, its file too. */
    fun delete(id: String) {
        if (id in jobs) return
        list().find { it.id == id }?.file?.let { f -> if (!File(f).delete() && File(f).exists()) { log("A recording's file is in use"); return } }
        change { l -> l.filterNot { it.id == id } }
    }
    /** The app is closing: what's saved stays, marked as cut short by [recover] next time. */
    fun close() { jobs.values.toList().forEach { it.cancel() } }

    companion object { fun newId() = java.util.UUID.randomUUID().toString().take(12) }
}

/** Keeps Windows from sleeping while something records, and the screen on while something plays. */
object Awake {
    private val thread by lazy { java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "awake").apply { isDaemon = true } } }
    private var last = 0
    fun keep(working: Boolean, watching: Boolean) {
        val want = if (watching) 3 else if (working) 1 else 0 // ES_SYSTEM_REQUIRED 1, ES_DISPLAY_REQUIRED 2
        if (!WINDOWS || want == last) return
        last = want
        // Windows ties the request to the thread that made it.
        thread.execute { runCatching { com.sun.jna.platform.win32.Kernel32.INSTANCE.SetThreadExecutionState(0x80000000.toInt() or want) }.onFailure { log("Stay awake: $it") } }
    }
}
