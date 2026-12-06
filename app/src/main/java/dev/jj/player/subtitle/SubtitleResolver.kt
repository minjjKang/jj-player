package dev.jj.player.subtitle

import dev.jj.player.media.trackLanguages
import java.io.File

object SubtitleResolver {

    internal val defaultLanguages = listOf("ko", "kor", "kr", "en", "eng")
    val supportedExtensions = listOf("ass", "ssa", "smi", "sami", "srt", "vtt", "sub", "idx", "sup")

    fun findMatchingSubtitles(
        videoFile: File,
        preferredLangs: List<String> = defaultLanguages,
        preferTagged: Boolean = false
    ): List<File> {
        val parent = videoFile.parentFile ?: return emptyList()
        if (!parent.isDirectory) return emptyList()

        val stem = videoFile.nameWithoutExtension
        if (stem.isBlank()) return emptyList()

        val subFolderNamesLower = setOf("subs", "subtitles")
        val searchDirs = buildList {
            add(parent)
            parent.listFiles()
                ?.filter { it.isDirectory && it.name.lowercase() in subFolderNamesLower }
                ?.forEach { add(it) }
        }

        return searchDirs.flatMap { dir ->
            dir.listFiles().orEmpty().filter(File::isFile).mapNotNull { file ->
                rank(file.name, stem, preferredLangs, preferTagged, dir != parent)?.let { it to file }
            }
        }.sortedBy { it.first }.map { it.second }.distinctBy { it.canonicalPath }
    }

    fun findMatchingSubtitles(videoFile: File, language: String): List<File> {
        if (language !in trackLanguages) return findMatchingSubtitles(videoFile)
        return findMatchingSubtitles(videoFile, aliases(language), preferTagged = true)
    }

    fun matchesLanguage(displayName: String, language: String): Boolean {
        if (language !in trackLanguages) return false
        val tags = displayName.substringBeforeLast('.').lowercase().split('.', '_', '-').drop(1)
        return tags.any { it in aliases(language) }
    }

    internal fun aliases(language: String): List<String> =
        listOf(language, java.util.Locale.forLanguageTag(language).isO3Language) + when (language) {
            "ko" -> listOf("kr")
            "de" -> listOf("ger")
            "fr" -> listOf("fre")
            "zh" -> listOf("chi")
            else -> emptyList()
        }

    private fun extractMatchingLangTag(fileStem: String, videoStem: String, allowLooseInSubDir: Boolean): String? {
        if (fileStem.equals(videoStem, ignoreCase = true)) return ""
        if (fileStem.startsWith("$videoStem.", ignoreCase = true)) {
            return fileStem.substring(videoStem.length + 1).lowercase()
        }
        if (fileStem.startsWith("${videoStem}_", ignoreCase = true)) {
            return fileStem.substring(videoStem.length + 1).lowercase()
        }
        if (allowLooseInSubDir && fileStem.contains(videoStem, ignoreCase = true)) {
            return fileStem.lowercase()
        }
        return null
    }

    private fun rankLanguage(langTag: String, preferredLangs: List<String>, preferTagged: Boolean): Int {
        if (langTag.isEmpty()) return if (preferTagged) preferredLangs.size + 1 else 0
        preferredLangs.forEachIndexed { idx, pref ->
            if (langTag == pref.lowercase() || langTag.startsWith("${pref.lowercase()}.")) {
                return idx + 1
            }
        }
        return preferredLangs.size + 2
    }

    internal data class Rank(val language: Int, val extension: Int, val name: String) : Comparable<Rank> {
        override fun compareTo(other: Rank) = compareValuesBy(this, other, Rank::language, Rank::extension, Rank::name)
    }

    internal fun rank(
        name: String, stem: String, languages: List<String>, preferTagged: Boolean, loose: Boolean = false
    ): Rank? {
        val ext = supportedExtensions.indexOf(name.substringAfterLast('.', "").lowercase())
        if (ext < 0) return null
        val tag = extractMatchingLangTag(name.substringBeforeLast('.'), stem, loose) ?: return null
        return Rank(rankLanguage(tag, languages, preferTagged), ext, name)
    }
}
