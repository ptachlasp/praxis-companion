package com.ptachlasp.praxis.companion

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile

/** The vault folder the user picked, through Android's folder access. */
class Vault(private val context: Context, private val uri: Uri) {
    private val root: DocumentFile? = DocumentFile.fromTreeUri(context, uri)

    val name: String get() = root?.name ?: "vault"
    val ok: Boolean get() = root?.canRead() == true

    /** A file at a vault path ("Folder/Note.md"). */
    fun find(path: String): DocumentFile? {
        var dir = root ?: return null
        val parts = path.split('/').filter { it.isNotEmpty() }
        for ((i, part) in parts.withIndex()) {
            val next = dir.findFile(part) ?: return null
            if (i == parts.lastIndex) return next
            if (!next.isDirectory) return null
            dir = next
        }
        return null
    }

    fun read(path: String): String? = find(path)?.let { read(it) }

    fun read(file: DocumentFile): String? = try {
        context.contentResolver.openInputStream(file.uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
    } catch (e: Exception) {
        null
    }

    fun write(file: DocumentFile, text: String): Boolean = try {
        context.contentResolver.openOutputStream(file.uri, "wt")?.use { it.write(text.toByteArray(Charsets.UTF_8)) } != null
    } catch (e: Exception) {
        false
    }

    /** A folder at a vault path ("Praxis/inbox"), made if needed. */
    fun folder(path: String): DocumentFile? {
        var dir = root ?: return null
        for (part in path.split('/').filter { it.isNotEmpty() }) {
            dir = dir.findFile(part)?.takeIf { it.isDirectory } ?: dir.createDirectory(part) ?: return null
        }
        return dir
    }

    /** Writes a new file in a folder (made if needed). */
    fun create(folder: String, fileName: String, text: String): Boolean {
        val dir = folder(folder) ?: return false
        // octet-stream so the provider keeps the name as given (no ".txt" added).
        val file = dir.createFile("application/octet-stream", fileName) ?: return false
        return write(file, text)
    }

    /** Writes a file, replacing one of the same name (for the app's own files only). */
    fun put(folder: String, fileName: String, text: String): Boolean {
        val dir = folder(folder) ?: return false
        val file = dir.findFile(fileName) ?: dir.createFile("application/octet-stream", fileName) ?: return false
        return write(file, text)
    }

    fun delete(path: String): Boolean = find(path)?.delete() == true

    companion object {
        fun of(context: Context): Vault? = Store(context).vaultUri?.let { Vault(context, it) }?.takeIf { it.ok }
    }
}
