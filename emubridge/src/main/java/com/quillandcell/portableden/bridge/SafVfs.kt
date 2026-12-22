package com.quillandcell.portableden.bridge

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.util.Log
import java.util.concurrent.ConcurrentHashMap

/**
 * Called from native code (any core thread) through JNI to serve virtual paths
 * "/saf/<folderId>/<relative path>" out of the player's folders (Storage Access Framework).
 *
 * Resolution walks the tree one directory at a time, matching names
 * case-insensitively (the console's own file system does too).
 * Directory listings are cached per session; [clearCache] after a rescan.
 */
object SafVfs {
    private const val TAG = "SafVfs"
    private lateinit var resolver: ContentResolver
    /** Debug builds only: file paths and document ids are the user's private data, never logged in release. */
    @Volatile private var verbose = false
    private val trees = ConcurrentHashMap<Long, Uri>()                       // folderId -> tree URI
    private val listings = ConcurrentHashMap<String, Map<String, Child>>()   // "tree|dirDocId" -> lower name -> child

    private val singles = ConcurrentHashMap<String, Pair<String, Uri>>()

    private data class Child(val name: String, val docId: String, val isDir: Boolean, val size: Long)

    fun init(context: Context) {
        resolver = context.applicationContext.contentResolver
        verbose = context.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0
    }

    fun registerFolder(folderId: Long, treeUri: Uri) { trees[folderId] = treeUri }

    /** One file opened on its own (no folder access): "/saf/f<gameId>/<name>". */
    fun registerFile(gameId: Long, name: String, uri: Uri): String {
        singles["f$gameId"] = name to uri
        return "/saf/f$gameId/$name"
    }

    fun folderPath(folderId: Long, relativePath: String) = "/saf/$folderId/$relativePath"
    fun clearCache() = listings.clear()

    // ---- JNI entry points (signatures are looked up by name in jni_vfs.cpp) ----------

    @JvmStatic
    fun openFd(path: String, write: Boolean): Int {
        if (write) return -1   // never write into the user's game folders
        single(path)?.let { (_, uri) ->
            return runCatching { resolver.openFileDescriptor(uri, "r")?.detachFd() }.getOrNull() ?: -1
        }
        val (tree, child) = resolve(path) ?: return -1
        if (child.isDir) return -1
        return try {
            val uri = DocumentsContract.buildDocumentUriUsingTree(tree, child.docId)
            resolver.openFileDescriptor(uri, "r")?.detachFd() ?: -1   // native side now owns it
        } catch (e: Exception) {
            if (verbose) Log.w(TAG, "open failed: $path", e) else Log.w(TAG, "open failed: ${e.javaClass.simpleName}")
            -1
        }
    }

    /** [size, isDir(0/1)] or null if missing. */
    @JvmStatic
    fun stat(path: String): LongArray? {
        singleRoot(path)?.let { return longArrayOf(0, 1) }
        single(path)?.let { (_, uri) ->
            val size = runCatching { resolver.openFileDescriptor(uri, "r")?.use { it.statSize } }.getOrNull() ?: return null
            return longArrayOf(size, 0)
        }
        val (_, child) = resolve(path) ?: return null
        return longArrayOf(child.size, if (child.isDir) 1 else 0)
    }

    /** Entries of a folder as "d<name>" / "f<name>", or null if it isn't one. */
    @JvmStatic
    fun list(path: String): Array<String>? {
        singleRoot(path)?.let { return arrayOf("f" + it.first) }
        val (tree, dir) = resolve(path) ?: return null
        if (!dir.isDir) return null
        return list(tree, dir.docId)?.values?.map { (if (it.isDir) "d" else "f") + it.name }?.toTypedArray()
    }

    private fun parts(path: String) = path.removePrefix("/saf/").split('/').filter { it.isNotEmpty() && it != "." }
    private fun singleRoot(path: String) = parts(path).singleOrNull()?.let { singles[it] }
    private fun single(path: String) = parts(path).takeIf { it.size == 2 }?.let { p -> singles[p[0]]?.takeIf { it.first == p[1] } }

    // ---- resolution --------------------------------------------------------------------

    private fun resolve(path: String): Pair<Uri, Child>? {
        if (!path.startsWith("/saf/")) return null
        val all = parts(path)
        if (".." in all) return null
        val tree = all.firstOrNull()?.toLongOrNull()?.let { trees[it] } ?: return null
        val segments = all.drop(1)
        var dir = Child("", DocumentsContract.getTreeDocumentId(tree), isDir = true, size = 0)
        if (segments.isEmpty()) return tree to dir
        for (name in segments) {
            if (!dir.isDir) return null
            dir = list(tree, dir.docId)?.get(name.lowercase()) ?: return null
        }
        return tree to dir
    }

    /** Child listing of one directory, or null if it couldn't be read (never cached, so a retry can succeed). */
    private fun list(tree: Uri, dirDocId: String): Map<String, Child>? {
        val key = "$tree|$dirDocId"
        listings[key]?.let { return it }
        val out = HashMap<String, Child>()
        val uri = DocumentsContract.buildChildDocumentsUriUsingTree(tree, dirDocId)
        val cols = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME,
            Document.COLUMN_MIME_TYPE, Document.COLUMN_SIZE)
        val ok = try {
            resolver.query(uri, cols, null, null, null)?.use { c ->
                while (c.moveToNext()) {
                    val name = c.getString(1) ?: continue
                    val isDir = c.getString(2) == Document.MIME_TYPE_DIR
                    out.putIfAbsent(name.lowercase(), Child(name, c.getString(0), isDir, if (c.isNull(3)) 0 else c.getLong(3)))
                }
                true
            } ?: false
        } catch (e: Exception) {
            if (verbose) Log.w(TAG, "list failed for $dirDocId", e) else Log.w(TAG, "list failed: ${e.javaClass.simpleName}")
            false
        }
        if (!ok) return null
        listings[key] = out
        return out
    }
}
