package dev.jj.player.subtitle

import android.content.Context
import android.graphics.Typeface
import android.net.Uri
import java.io.File
import java.nio.ByteBuffer
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

object SubtitleFont {
    private val keyPattern = Regex("[0-9a-f]{64}")
    private const val maxBytes = 32 * 1024 * 1024

    fun file(filesDir: File, key: String): File? {
        if (!keyPattern.matches(key)) return null
        return File(filesDir, "subtitle-fonts/$key/font.ttf").takeIf { it.isFile }
    }

    fun importFont(context: Context, uri: Uri): Pair<String, String> {
        val temp = File.createTempFile("subtitle-font", ".tmp", context.cacheDir)
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            requireNotNull(context.contentResolver.openInputStream(uri)).use { input ->
                temp.outputStream().use { output ->
                    val buffer = ByteArray(8192)
                    var total = 0
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        require(total <= maxBytes)
                        digest.update(buffer, 0, count)
                        output.write(buffer, 0, count)
                    }
                }
            }
            requireNotNull(Typeface.Builder(temp).build())
            val family = requireNotNull(readFamily(temp.readBytes()))
            val key = digest.digest().joinToString("") { "%02x".format(it) }
            val directory = File(context.filesDir, "subtitle-fonts/$key")
            check(directory.isDirectory || directory.mkdirs())
            Files.move(temp.toPath(), File(directory, "font.ttf").toPath(), StandardCopyOption.ATOMIC_MOVE)
            return key to family
        } finally {
            temp.delete()
        }
    }

    // ASS needs the font's internal family name, which may differ from the filename.
    internal fun readFamily(bytes: ByteArray): String? {
        val data = ByteBuffer.wrap(bytes)
        fun u16(offset: Int) = data.getShort(offset).toInt() and 0xffff
        if (bytes.size < 12 || data.getInt(0) !in listOf(0x00010000, 0x4f54544f)) return null
        val tables = u16(4)
        if (12 + tables * 16 > bytes.size) return null
        val entry = (0 until tables).map { 12 + it * 16 }.firstOrNull { data.getInt(it) == 0x6e616d65 } ?: return null
        val start = data.getInt(entry + 8)
        val length = data.getInt(entry + 12)
        if (start < 0 || length < 6 || start > bytes.size - length) return null
        val count = u16(start + 2)
        val strings = u16(start + 4)
        if (6 + count * 12 > length) return null
        for (i in 0 until count) {
            val record = start + 6 + i * 12
            if (u16(record) !in listOf(0, 3) || u16(record + 6) != 1) continue
            val size = u16(record + 8)
            val offset = strings + u16(record + 10)
            if (offset + size > length) continue
            val name = String(bytes, start + offset, size, Charsets.UTF_16BE).trim()
            if (validFamily(name)) return name
        }
        return null
    }

    fun validFamily(name: String) = name.isNotBlank() && name.length <= 128 &&
        name.none { it.isISOControl() || it == ',' }
}
