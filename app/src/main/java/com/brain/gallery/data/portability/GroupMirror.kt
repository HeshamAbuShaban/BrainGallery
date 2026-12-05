package com.brain.gallery.data.portability

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Mirrors the app's groups into a folder the user picked, through SAF.
 *
 * Copy only, by design: nothing on the phone is moved, renamed or deleted,
 * and every write stays inside the tree the user granted. The app's grouping
 * is a lens over your library; this is how you take the lens with you.
 */
@Singleton
class GroupMirror @Inject constructor(@ApplicationContext private val ctx: Context) {

    data class Child(val id: String, val name: String, val size: Long)

    private val resolver get() = ctx.contentResolver

    /** Kept across restarts so a long mirror survives leaving the app. */
    fun takeGrant(tree: Uri) = runCatching {
        resolver.takePersistableUriPermission(
            tree,
            android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or
                android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        )
    }

    fun children(tree: Uri, parent: Uri): List<Child> {
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(
            tree, DocumentsContract.getDocumentId(parent))
        val out = mutableListOf<Child>()
        runCatching {
            resolver.query(
                childrenUri,
                arrayOf(
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    DocumentsContract.Document.COLUMN_SIZE
                ),
                null, null, null
            )?.use { c ->
                while (c.moveToNext()) {
                    out += Child(
                        id = c.getString(0),
                        name = c.getString(1) ?: "",
                        size = if (c.isNull(2)) -1L else c.getLong(2)
                    )
                }
            }
        }
        return out
    }

    /** The existing folder with this name, or a new one. Null when unwritable. */
    fun ensureDir(tree: Uri, parent: Uri, name: String): Uri? {
        children(tree, parent).firstOrNull { it.name == name }?.let {
            return DocumentsContract.buildDocumentUriUsingTree(tree, it.id)
        }
        return runCatching {
            DocumentsContract.createDocument(
                resolver, parent, DocumentsContract.Document.MIME_TYPE_DIR, name)
        }.getOrNull()
    }

    fun createFile(tree: Uri, parent: Uri, mime: String, name: String): Uri? = runCatching {
        DocumentsContract.createDocument(resolver, parent, mime, name)
    }.getOrNull()

    fun copy(src: Uri, dest: Uri): Boolean = runCatching {
        val opened = resolver.openInputStream(src)?.use { input ->
            resolver.openOutputStream(dest)?.use { output ->
                input.copyTo(output)
                true
            }
        }
        opened == true
    }.getOrDefault(false)

    fun delete(dest: Uri) = runCatching {
        DocumentsContract.deleteDocument(resolver, dest)
    }

    fun mimeOf(fileName: String): String {
        val ext = fileName.substringAfterLast('.', "").lowercase()
        return android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
            ?: "application/octet-stream"
    }
}

/**
 * File and folder naming for a mirror, pure so it can be pinned.
 */
internal object MirrorNames {

    private val forbidden = charArrayOf('/', '\\', ':', '*', '?', '"', '<', '>', '|')

    /** A group title as a folder name: legal on every filesystem, never blank. */
    fun folder(title: String): String =
        title.trim().map { if (it in forbidden) '_' else it }.joinToString("")
            .trimEnd('.', ' ')
            .ifBlank { "Group" }
            .take(120)

    /**
     * The name to create for one clip, or null when the same file (name and
     * size) is already in the folder: a second mirror of an unchanged group
     * copies nothing.
     */
    fun unique(desired: String, existing: Map<String, Long>, size: Long): String? {
        val dot = desired.lastIndexOf('.')
        val base = if (dot > 0) desired.substring(0, dot) else desired
        val ext = if (dot > 0) desired.substring(dot) else ""
        var candidate = desired.ifBlank { "clip" }
        var n = 2
        while (true) {
            val known = existing[candidate]
            if (known == null) return candidate
            if (known == size && size > 0) return null
            candidate = "$base ($n)$ext"
            n++
        }
    }
}
