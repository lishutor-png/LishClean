package com.example.scanner

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import java.io.File

/**
 * Persists user-granted SAF OpenDocumentTree permissions so LishClean can reliably read
 * hidden/dot folders (e.g., `.folder`), nested subfolders, SD cards, and restricted directories
 * even when raw java.io.File.listFiles() is blocked by Android Scoped Storage.
 */
object SafTreeStore {

    private const val PREFS_NAME = "lishclean_saf_trees"
    private const val KEY_PREFIX = "tree_"

    data class SafDocEntry(
        val documentUri: Uri,
        val name: String,
        val path: String,
        val isDirectory: Boolean,
        val sizeBytes: Long,
        val lastModified: Long
    )

    private fun normalizePath(path: String): String {
        return try {
            File(path).canonicalPath.trimEnd(File.separatorChar)
        } catch (_: Exception) {
            File(path).absolutePath.trimEnd(File.separatorChar)
        }
    }

    fun persistTreeUri(context: Context, treeUri: Uri, resolvedPath: String) {
        val resolver = context.contentResolver
        try {
            val rwFlags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            resolver.takePersistableUriPermission(treeUri, rwFlags)
        } catch (_: Exception) {
            try {
                resolver.takePersistableUriPermission(treeUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (_: Exception) {
                // Non-persistable grant still works for current session
            }
        }
        val normalized = normalizePath(resolvedPath)
        if (normalized.isNotEmpty()) {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString("$KEY_PREFIX$normalized", treeUri.toString())
                .apply()
        }
    }

    /**
     * Finds the closest matching persisted SAF tree (exact path or ancestor directory).
     * Returns Pair(treeRootPath, treeUri) or null.
     */
    fun findMatchingTree(context: Context, targetPath: String): Pair<String, Uri>? {
        val normalizedTarget = normalizePath(targetPath)
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val persistedUris = try {
            context.contentResolver.persistedUriPermissions
                .filter { it.isReadPermission }
                .map { it.uri.toString() }
                .toSet()
        } catch (_: Exception) {
            emptySet()
        }

        val candidates = mutableListOf<Pair<String, Uri>>()
        for ((key, value) in prefs.all) {
            if (!key.startsWith(KEY_PREFIX)) continue
            val rootPath = key.removePrefix(KEY_PREFIX)
            val uriStr = value as? String ?: continue
            val uri = try { Uri.parse(uriStr) } catch (_: Exception) { continue }
            if (persistedUris.isNotEmpty() && !persistedUris.contains(uriStr)) continue
            if (normalizedTarget == rootPath || normalizedTarget.startsWith("$rootPath${File.separator}")) {
                candidates.add(rootPath to uri)
            }
        }

        // Also check any persisted permissions that might not be in prefs (e.g. restored state)
        if (candidates.isEmpty()) {
            for (perm in try { context.contentResolver.persistedUriPermissions } catch (_: Exception) { emptyList() }) {
                if (!perm.isReadPermission) continue
                val mappedPath = StorageDetector.uriToPath(context, perm.uri) ?: continue
                val rootPath = normalizePath(mappedPath)
                if (normalizedTarget == rootPath || normalizedTarget.startsWith("$rootPath${File.separator}")) {
                    candidates.add(rootPath to perm.uri)
                }
            }
        }

        // Prefer deepest (most specific) ancestor
        return candidates.maxByOrNull { it.first.length }
    }

    fun hasSafAccessForPath(context: Context, targetPath: String): Boolean {
        return findMatchingTree(context, targetPath) != null
    }

    /**
     * Lists direct children of [dirPath] using DocumentsContract if covered by a granted SAF tree.
     * Returns null if no SAF tree matches or querying fails.
     */
    fun listChildrenViaSaf(context: Context, dirPath: String): List<SafDocEntry>? {
        val match = findMatchingTree(context, dirPath) ?: return null
        val (treeRootPath, treeUri) = match
        val normalizedDir = normalizePath(dirPath)
        val rootDocId = try {
            DocumentsContract.getTreeDocumentId(treeUri)
        } catch (_: Exception) {
            return null
        } ?: return null

        val targetDocId = resolveDocumentId(
            context = context,
            treeUri = treeUri,
            rootDocId = rootDocId,
            treeRootPath = treeRootPath,
            targetPath = normalizedDir
        ) ?: return null

        return queryChildDocuments(context, treeUri, targetDocId, normalizedDir)
    }

    private fun resolveDocumentId(
        context: Context,
        treeUri: Uri,
        rootDocId: String,
        treeRootPath: String,
        targetPath: String
    ): String? {
        if (targetPath == treeRootPath) return rootDocId
        if (!targetPath.startsWith("$treeRootPath${File.separator}")) return null

        val relative = targetPath.removePrefix("$treeRootPath${File.separator}")
        if (relative.isEmpty()) return rootDocId

        val segments = relative.split(File.separatorChar).filter { it.isNotEmpty() }
        var currentDocId = rootDocId
        var currentPath = treeRootPath

        for (segment in segments) {
            val children = queryChildDocuments(context, treeUri, currentDocId, currentPath) ?: return null
            val child = children.firstOrNull { it.name == segment && it.isDirectory }
                ?: children.firstOrNull { it.name.equals(segment, ignoreCase = true) && it.isDirectory }
                ?: return null
            currentDocId = try {
                DocumentsContract.getDocumentId(child.documentUri)
            } catch (_: Exception) {
                return null
            }
            currentPath = "$currentPath${File.separator}${child.name}"
        }
        return currentDocId
    }

    private fun queryChildDocuments(
        context: Context,
        treeUri: Uri,
        parentDocId: String,
        parentPath: String
    ): List<SafDocEntry>? {
        return try {
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
            val projection = arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
                DocumentsContract.Document.COLUMN_SIZE,
                DocumentsContract.Document.COLUMN_LAST_MODIFIED
            )

            val results = mutableListOf<SafDocEntry>()
            context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                val sizeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                val modIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)

                while (cursor.moveToNext()) {
                    if (idIdx < 0 || nameIdx < 0) continue
                    val docId = cursor.getString(idIdx) ?: continue
                    val name = cursor.getString(nameIdx) ?: continue
                    val mime = if (mimeIdx >= 0) cursor.getString(mimeIdx) else null
                    val size = if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) cursor.getLong(sizeIdx) else 0L
                    val modified = if (modIdx >= 0 && !cursor.isNull(modIdx)) cursor.getLong(modIdx) else 0L
                    val isDir = mime == DocumentsContract.Document.MIME_TYPE_DIR
                    val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                    results.add(
                        SafDocEntry(
                            documentUri = docUri,
                            name = name,
                            path = "$parentPath${File.separator}$name",
                            isDirectory = isDir,
                            sizeBytes = size,
                            lastModified = modified
                        )
                    )
                }
            } ?: return null
            results
        } catch (_: Exception) {
            null
        }
    }

    fun deleteDocument(context: Context, contentUriString: String): Boolean {
        return try {
            val uri = Uri.parse(contentUriString)
            DocumentsContract.deleteDocument(context.contentResolver, uri)
        } catch (_: Exception) {
            false
        }
    }
}
