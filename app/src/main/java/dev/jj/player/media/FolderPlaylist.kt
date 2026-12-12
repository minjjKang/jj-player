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

        fun fromLocalFile(
            currentFile: File,
            children: Array<File>? = currentFile.parentFile?.listFiles()
        ): FolderPlaylist? {
            val parent = currentFile.parentFile ?: return null
            val items = children?.mapNotNull { file ->
                val name = file.name
                if (name.substringAfterLast('.', "").lowercase() !in videoExtensions || !file.isFile) {
                    return@mapNotNull null
                }
                PlaylistItem(Uri.fromFile(file), name)
            }?.sortedWith { a, b -> naturalCompare(a.title, b.title) } ?: return null
            if (items.isEmpty()) return null

            // The listing normally contains the requested name. Only resolve paths for aliases.
            val currentName = currentFile.name
            var idx = items.indexOfFirst { it.title == currentName }
            if (idx < 0) {
                val target = currentFile.canonicalPathOrAbsolute()
                idx = items.indexOfFirst { File(parent, it.title).canonicalPathOrAbsolute() == target }
                if (idx < 0) return null
            }
            return FolderPlaylist(items = items, currentIndex = idx)
        }

        private fun File.canonicalPathOrAbsolute() = runCatching { canonicalPath }.getOrDefault(absolutePath)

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

                    var numA = i
                    while (numA < iEnd && a[numA] == '0') numA++
                    var numB = j
                    while (numB < jEnd && b[numB] == '0') numB++
                    val length = (iEnd - numA).compareTo(jEnd - numB)
                    if (length != 0) return length
                    while (numA < iEnd) {
                        val cmp = a[numA++].compareTo(b[numB++])
                        if (cmp != 0) return cmp
                    }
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
