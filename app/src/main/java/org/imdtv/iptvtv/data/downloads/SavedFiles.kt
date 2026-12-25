package org.imdtv.iptvtv.data.downloads

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.system.Os
import android.webkit.MimeTypeMap
import org.imdtv.iptvtv.recording.FileStore
import org.imdtv.iptvtv.recording.RecStorage
import org.imdtv.iptvtv.recording.RecordingStore
import org.imdtv.iptvtv.recording.usbDirs
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream

/** A folder the user picked in Android's own picker: its files are content:// addresses, not paths. */
internal fun picked(location: String) = location.startsWith("content://")

/** The files behind [DownloadEntity.location]: a path, or a content:// address in a folder the user picked. Call off the main thread. */
class SavedFiles(private val context: Context?) {
    /** The file's size; 0 = there is none, or its drive is out. */
    fun length(location: String): Long = if (!picked(location)) File(location).length() else runCatching {
        context!!.contentResolver.query(Uri.parse(location), arrayOf(OpenableColumns.SIZE), null, null, null)?.use { if (it.moveToFirst() && !it.isNull(0)) it.getLong(0) else null }
    }.getOrNull() ?: 0

    fun exists(location: String): Boolean = if (!picked(location)) File(location).exists() else runCatching {
        context!!.contentResolver.query(Uri.parse(location), arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID), null, null, null)?.use { it.moveToFirst() }
    }.getOrNull() == true

    /** [append]: goes on at its end. */
    fun open(location: String, append: Boolean): OutputStream = if (!picked(location)) FileOutputStream(File(location), append)
        else try { context!!.contentResolver.openOutputStream(Uri.parse(location), if (append) "wa" else "wt") ?: throw IOException("no stream") }
        catch (e: Exception) { throw e as? IOException ?: IOException(e) } // SecurityException, IllegalArgumentException: the folder isn't ours any more

    fun delete(location: String) { if (!picked(location)) File(location).delete() else runCatching { DocumentsContract.deleteDocument(context!!.contentResolver, Uri.parse(location)) } }

    /** Room left where the file is; null = can't tell. */
    fun free(location: String): Long? = if (!picked(location)) generateSequence(File(location).parentFile) { it.parentFile }.firstOrNull { it.exists() }?.usableSpace
        else runCatching { context!!.contentResolver.openFileDescriptor(Uri.parse(location), "r")?.use { Os.fstatvfs(it.fileDescriptor).run { f_bavail * f_frsize } } }.getOrNull()

    /** In the app's own part of this device, which has to keep some room for everything else. */
    fun own(location: String): Boolean = context != null && !picked(location) && location.startsWith(context.filesDir.path)
}

/** New files in a folder picked in Android's own picker ([tree]). */
class PickedStore(private val context: Context, private val tree: Uri) : RecordingStore {
    override val kind = RecStorage.USB
    override fun create(fileName: String): Pair<String, OutputStream> {
        val r = context.contentResolver
        val type = MimeTypeMap.getSingleton().getMimeTypeFromExtension(fileName.substringAfterLast('.')) ?: "application/octet-stream"
        val made = try { DocumentsContract.createDocument(r, DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree)), type, fileName) } catch (e: Exception) { throw IOException(e) }
            ?: throw IOException("not made")
        return made.toString() to SavedFiles(context).open(made.toString(), append = false)
    }
    override fun delete(location: String) = SavedFiles(context).delete(location)
    override fun writeInfo(location: String, text: String) = Unit
    override fun freeBytes(): Long? = null
}

/** Settings' downloadTo: null = as recordings are (a USB drive if they go there), else [HERE], a drive's folder, or a picked folder's content:// address. */
const val HERE = "here"

/** The drives plugged in and memory cards: each one's folder for downloads. */
fun downloadDrives(context: Context): List<File> = usbDirs(context).map { File(it.parentFile, "Downloads") }

/** The picked folder can still be written to: the permission goes when the folder, or its drive's address, does. */
fun stillPicked(context: Context, tree: String): Boolean = context.contentResolver.persistedUriPermissions.any { it.uri.toString() == tree && it.isWritePermission } &&
    runCatching { Uri.parse(tree).let { t -> context.contentResolver.query(DocumentsContract.buildDocumentUriUsingTree(t, DocumentsContract.getTreeDocumentId(t)), arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID), null, null, null)?.use { it.moveToFirst() } } }.getOrNull() == true

/** Keeps the right to write in [tree] after a restart. That of the folder before it stays too: what was saved there still has to play. */
fun keepPicked(context: Context, tree: Uri) =
    context.contentResolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)

/** Writes a small file there and takes it away again: a read-only card, a cloud folder or a full drive is told of at once, not when a film is downloading. */
internal fun canWrite(store: RecordingStore): Boolean = runCatching {
    val (at, out) = store.create("ghost-cable-test.tmp")
    try { out.use { it.write(ByteArray(4096)); it.flush() } } finally { store.delete(at) }
}.isSuccess

/** [tree], just picked, for downloads from now on; false = it can't be written to. */
fun acceptPicked(context: Context, tree: Uri): Boolean {
    val had = context.contentResolver.persistedUriPermissions.any { it.uri == tree }
    val ok = runCatching { keepPicked(context, tree) }.isSuccess && canWrite(PickedStore(context, tree))
    if (!ok && !had) runCatching { context.contentResolver.releasePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
    return ok
}

/** Where a new download goes; null = the drive is out, or the folder gone. */
fun downloadStore(context: Context, to: String?, asRecordings: File?): RecordingStore? {
    val here = FileStore(RecStorage.INTERNAL, File(context.filesDir, "downloads"))
    return when {
        to == null -> asRecordings?.let { FileStore(RecStorage.USB, File(it.parentFile, "Downloads")) } ?: here
        to == HERE -> here
        picked(to) -> if (stillPicked(context, to)) PickedStore(context, Uri.parse(to)) else null
        else -> downloadDrives(context).find { it.path == to }?.let { FileStore(RecStorage.USB, it) }
    }
}

/** A picked folder's name: "Films" of "primary:Movies/Films", or null at the top of a drive. */
internal fun pickedName(treeId: String): String? = treeId.substringAfter(':', treeId).trimEnd('/').substringAfterLast('/').ifEmpty { null }?.let { if (it == "downloads") "Downloads" else it } // the phone's own Download folder
