package dev.jj.player.media

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import java.io.File

object UriResolver {

    private val deviceVolumes = setOf("internal", "external", "external_primary")

    fun isOnDeviceStorage(uri: Uri): Boolean {
        if (uri.scheme != "content") return uri.scheme == "file"
        return when (uri.authority) {
            "com.android.externalstorage.documents" -> true
            "media" -> uri.pathSegments.firstOrNull() in deviceVolumes
            else -> false
        }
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
