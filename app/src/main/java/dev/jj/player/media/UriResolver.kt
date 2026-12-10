package dev.jj.player.media

import android.app.Activity
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.provider.Settings
import java.io.File

internal fun hasAllFilesPermission(): Boolean =
    Build.VERSION.SDK_INT < Build.VERSION_CODES.R || Environment.isExternalStorageManager()

internal fun Activity.openAllFilesPermissionSettings() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        val intent = Intent(
            Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
            Uri.parse("package:$packageName")
        )
        runCatching { startActivity(intent) }.onFailure {
            startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
        }
    }
}

object UriResolver {

    private val docIdPrefixRegex = Regex("^[A-Za-z0-9._-]+:")
    private val fileExtensionRegex = Regex(".+\\.[A-Za-z0-9]{2,5}$")

    fun resolveFileName(context: Context, uri: Uri, fallbackTitle: String? = null): String {
        val displayName = if (uri.scheme.equals("content", ignoreCase = true)) {
            queryDisplayName(context, uri) ?: resolveLocalFile(context, uri)?.name
        } else {
            null
        }
        return resolveFileNameFromParts(
            scheme = uri.scheme,
            path = uri.path,
            lastPathSegment = uri.lastPathSegment,
            displayName = displayName,
            fallbackTitle = fallbackTitle,
            rawUri = uri.toString()
        )
    }

    fun fallbackFileName(uri: Uri?, fallbackTitle: String? = null): String {
        if (uri == null) return sanitizeTitle(fallbackTitle).orEmpty()
        return resolveFileNameFromParts(
            scheme = uri.scheme,
            path = uri.path,
            lastPathSegment = uri.lastPathSegment,
            displayName = null,
            fallbackTitle = fallbackTitle,
            rawUri = uri.toString()
        )
    }

    internal fun resolveFileNameFromParts(
        scheme: String?,
        path: String?,
        lastPathSegment: String?,
        displayName: String?,
        fallbackTitle: String?,
        rawUri: String
    ): String {
        stripPath(displayName)?.let { return it }

        if (scheme.equals("file", ignoreCase = true)) {
            stripPath(path)?.let { return it }
        }

        val uriCandidate = if (scheme.equals("content", ignoreCase = true)) {
            stripContentPrefixAndPath(lastPathSegment)
        } else {
            stripPath(lastPathSegment)
        }

        if (uriCandidate != null && fileExtensionRegex.matches(uriCandidate)) {
            return uriCandidate
        }

        sanitizeTitle(fallbackTitle)?.let { return it }
        uriCandidate?.let { return it }
        return rawUri
    }

    private fun sanitizeTitle(raw: String?): String? {
        val trimmed = raw?.trim()?.takeIf { it.isNotBlank() } ?: return null
        val cleaned = if (trimmed.contains('/') || trimmed.contains('\\') ||
            trimmed.startsWith("primary:", ignoreCase = true) ||
            trimmed.startsWith("raw:", ignoreCase = true) ||
            trimmed.startsWith("home:", ignoreCase = true)
        ) {
            stripContentPrefixAndPath(trimmed)
        } else {
            trimmed
        }
        return cleaned?.takeIf { it.isNotBlank() }
    }

    private fun stripContentPrefixAndPath(value: String?): String? {
        val trimmed = value?.trim()?.takeIf { it.isNotBlank() } ?: return null
        val withoutPrefix = docIdPrefixRegex.replaceFirst(trimmed, "")
        return stripPath(withoutPrefix)
    }

    private fun stripPath(value: String?): String? {
        val trimmed = value?.trim()?.trimEnd('/', '\\')?.takeIf { it.isNotBlank() } ?: return null
        val name = trimmed.substringAfterLast('/').substringAfterLast('\\').trim()
        return name.takeIf { it.isNotBlank() }
    }

    private fun queryDisplayName(context: Context, uri: Uri): String? {
        val projection = arrayOf(OpenableColumns.DISPLAY_NAME)
        return runCatching {
            context.contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val colIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (colIdx >= 0) cursor.getString(colIdx)?.takeIf { it.isNotBlank() } else null
                } else {
                    null
                }
            }
        }.getOrNull()
    }

    fun resolveLocalFile(context: Context, uri: Uri): File? {
        if (uri.scheme.equals("file", ignoreCase = true)) {
            val path = uri.path ?: return null
            val file = File(path)
            return file.takeIf { it.exists() }
        }

        if (!uri.scheme.equals("content", ignoreCase = true)) return null

        if (DocumentsContract.isDocumentUri(context, uri)) {
            resolveDocumentUri(context, uri)?.let { return it }
        }

        return queryDataColumn(context, uri, null, null)
    }

    private fun resolveDocumentUri(context: Context, uri: Uri): File? {
        val docId = runCatching { DocumentsContract.getDocumentId(uri) }.getOrNull() ?: return null
        return when (uri.authority) {
            "com.android.externalstorage.documents" -> {
                val parts = docId.split(":", limit = 2)
                if (parts.size != 2) return null
                val type = parts[0]
                val relativePath = parts[1]
                val base = if (type.equals("primary", ignoreCase = true)) {
                    @Suppress("DEPRECATION")
                    Environment.getExternalStorageDirectory()
                } else {
                    File("/storage/$type")
                }
                File(base, relativePath).takeIf { it.exists() }
            }

            "com.android.providers.downloads.documents" -> {
                if (docId.startsWith("raw:", ignoreCase = true)) {
                    return File(docId.removePrefix("raw:")).takeIf { it.exists() }
                }
                val numericId = docId.toLongOrNull() ?: return null
                val contentUri = ContentUris.withAppendedId(
                    Uri.parse("content://downloads/public_downloads"),
                    numericId
                )
                queryDataColumn(context, contentUri, null, null)
            }

            "com.android.providers.media.documents" -> {
                val parts = docId.split(":", limit = 2)
                if (parts.size != 2) return null
                val contentUri = when (parts[0]) {
                    "video" -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                    "audio" -> MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
                    "image" -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI
                    else -> MediaStore.Files.getContentUri("external")
                }
                queryDataColumn(context, contentUri, "_id=?", arrayOf(parts[1]))
            }

            else -> null
        }
    }

    private fun queryDataColumn(
        context: Context,
        uri: Uri,
        selection: String?,
        selectionArgs: Array<String>?
    ): File? {
        val projection = arrayOf(MediaStore.MediaColumns.DATA)
        return runCatching {
            context.contentResolver.query(uri, projection, selection, selectionArgs, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val colIdx = cursor.getColumnIndex(MediaStore.MediaColumns.DATA)
                    if (colIdx >= 0) {
                        val path = cursor.getString(colIdx)
                        if (!path.isNullOrBlank()) {
                            return File(path).takeIf { it.exists() }
                        }
                    }
                }
                null
            }
        }.getOrNull()
    }
}
