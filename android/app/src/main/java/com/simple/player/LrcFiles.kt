package com.simple.player

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract

/** .lrc files beside the songs, reached through folders the owner has allowed */
object LrcFiles {
    private const val AUTHORITY = "com.android.externalstorage.documents"

    fun tree(c: Context, path: String, write: Boolean): Uri? = c.contentResolver.persistedUriPermissions.firstOrNull {
        it.uri.authority == AUTHORITY && it.isReadPermission && (!write || it.isWritePermission) &&
            treeCovers(DocumentsContract.getTreeDocumentId(it.uri), lrcPath(path))
    }?.uri

    fun allow(c: Context, tree: Uri) {
        c.contentResolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
    }

    fun read(c: Context, path: String): String? {
        val tree = tree(c, path, false) ?: return null
        return runCatching {
            c.contentResolver.openInputStream(DocumentsContract.buildDocumentUriUsingTree(tree, lrcPath(path)))!!.bufferedReader().use { it.readText() }
        }.getOrNull()
    }

    fun write(c: Context, path: String, text: String) {
        val resolver = c.contentResolver
        val tree = checkNotNull(tree(c, path, true)) { "No access to the song's folder" }
        val id = lrcPath(path)
        var file = DocumentsContract.buildDocumentUriUsingTree(tree, id)
        val exists = runCatching {
            resolver.query(file, arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID), null, null, null)!!.use { it.count > 0 }
        }.getOrDefault(false)
        if (!exists) {
            val slash = id.lastIndexOf('/')
            val folder = if (slash >= 0) id.substring(0, slash) else id.substringBefore(':') + ":"
            val name = id.substring(maxOf(slash, id.indexOf(':')) + 1)
            file = DocumentsContract.createDocument(resolver, DocumentsContract.buildDocumentUriUsingTree(tree, folder), "application/octet-stream", name)
                ?: error("Could not create the file")
        }
        resolver.openOutputStream(file, "wt")!!.use { it.write(text.toByteArray()) }
    }
}
