package dev.jj.player.subtitle

import java.io.File

object SubtitleResolver {

    val supportedExtensions = listOf("ass", "ssa", "smi", "sami", "srt", "vtt", "sub", "idx", "sup")

    fun findMatchingSubtitles(
        videoFile: File,
        preferredLangs: List<String> = listOf("ko", "kor", "kr", "en", "eng"),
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

        val candidates = mutableListOf<Candidate>()
        for (dir in searchDirs) {
            val files = dir.listFiles() ?: continue
            for (file in files) {
                if (!file.isFile) continue
                val ext = file.extension.lowercase()
                if (ext !in supportedExtensions) continue

                val langTag = extractMatchingLangTag(file.nameWithoutExtension, stem, dir != parent)
                if (langTag != null) {
                    candidates += Candidate(
                        file = file,
                        langRank = rankLanguage(langTag, preferredLangs, preferTagged),
                        extRank = supportedExtensions.indexOf(ext)
                    )
                }
            }
        }

        return candidates
            .sortedWith(compareBy<Candidate> { it.langRank }.thenBy { it.extRank }.thenBy { it.file.name })
            .map { it.file }
            .distinctBy { it.canonicalPath }
    }

    fun findMatchingSubtitles(videoFile: File, language: String): List<File> {
        if (language !in dev.jj.player.player.engine.VlcOptionsBuilder.trackLanguages) return findMatchingSubtitles(videoFile)
        return findMatchingSubtitles(videoFile, aliases(language), preferTagged = true)
    }

    fun matchesLanguage(displayName: String, language: String): Boolean {
        if (language !in dev.jj.player.player.engine.VlcOptionsBuilder.trackLanguages) return false
        val tags = displayName.substringBeforeLast('.').lowercase().split('.', '_', '-').drop(1)
        return tags.any { it in aliases(language) }
    }

    private fun aliases(language: String): List<String> =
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

    private data class Candidate(
        val file: File,
        val langRank: Int,
        val extRank: Int
    )
}
