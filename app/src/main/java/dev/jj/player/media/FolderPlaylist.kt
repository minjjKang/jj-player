package dev.jj.player.media

import android.net.Uri
import java.io.File

data class PlaylistItem(
    val uri: Uri,
    val title: String
)

data class FolderPlaylist(
    val items: List<PlaylistItem>,
    val currentIndex: Int
) {
    val hasPrevious: Boolean get() = currentIndex > 0
    val hasNext: Boolean get() = currentIndex in 0 until items.lastIndex

    fun previous(): FolderPlaylist? {
        if (!hasPrevious) return null
        return copy(currentIndex = currentIndex - 1)
    }

    fun next(): FolderPlaylist? {
        if (!hasNext) return null
        return copy(currentIndex = currentIndex + 1)
    }

    fun current(): PlaylistItem? = items.getOrNull(currentIndex)

    companion object {
        val videoExtensions = setOf(
            "mp4", "mkv", "avi", "ts", "m2ts", "mts", "webm", "mov", "wmv", "flv", "m4v", "3gp", "mpg", "mpeg", "vob"
        )

        fun fromLocalFile(currentFile: File): FolderPlaylist? {
            val parent = currentFile.parentFile ?: return null
            if (!parent.isDirectory) return null
            val files = parent.listFiles()
                ?.filter { it.isFile && it.extension.lowercase() in videoExtensions }
                ?.sortedWith { a, b -> naturalCompare(a.name, b.name) }
                ?: return null
            if (files.isEmpty()) return null

            val currentCanonical = runCatching { currentFile.canonicalPath }.getOrDefault(currentFile.absolutePath)
            val idx = files.indexOfFirst {
                val c = runCatching { it.canonicalPath }.getOrDefault(it.absolutePath)
                c == currentCanonical
            }
            if (idx < 0) return null

            return FolderPlaylist(
                items = files.map { PlaylistItem(Uri.fromFile(it), it.name) },
                currentIndex = idx
            )
        }

        fun fromIntentList(
            uris: List<Uri>,
            titles: List<String>,
            currentUri: Uri
        ): FolderPlaylist? {
            if (uris.isEmpty()) return null
            val items = uris.mapIndexed { idx, uri ->
                val title = titles.getOrNull(idx)?.takeIf { it.isNotBlank() }
                    ?: uri.lastPathSegment
                    ?: uri.toString()
                PlaylistItem(uri, title)
            }
            val currentStr = currentUri.toString()
            val idx = items.indexOfFirst { it.uri.toString() == currentStr }.coerceAtLeast(0)
            return FolderPlaylist(items = items, currentIndex = idx)
        }

        fun naturalCompare(a: String, b: String): Int {
            var i = 0
            var j = 0
            while (i < a.length && j < b.length) {
                val ca = a[i]
                val cb = b[j]
                if (ca.isDigit() && cb.isDigit()) {
                    var iEnd = i
                    while (iEnd < a.length && a[iEnd].isDigit()) iEnd++
                    var jEnd = j
                    while (jEnd < b.length && b[jEnd].isDigit()) jEnd++

                    val numA = a.substring(i, iEnd).trimStart('0')
                    val numB = b.substring(j, jEnd).trimStart('0')
                    if (numA.length != numB.length) return numA.length.compareTo(numB.length)
                    val cmp = numA.compareTo(numB)
                    if (cmp != 0) return cmp
                    // Tie-breaker: more leading zeros comes first (01 < 1)
                    val lenCmp = (jEnd - j).compareTo(iEnd - i)
                    if (lenCmp != 0) return lenCmp
                    i = iEnd
                    j = jEnd
                } else {
                    val cmp = ca.lowercaseChar().compareTo(cb.lowercaseChar())
                    if (cmp != 0) return cmp
                    i++
                    j++
                }
            }
            return a.length.compareTo(b.length)
        }
    }
}
