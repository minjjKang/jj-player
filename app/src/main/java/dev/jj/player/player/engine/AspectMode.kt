package dev.jj.player.player.engine

enum class AspectMode(val label: String) {
    FIT("비율 유지"),
    FILL("자르기"),
    STRETCH("늘리기");

    fun next(): AspectMode {
        val values = entries
        return values[(ordinal + 1) % values.size]
    }

    companion object {
        fun fromNameOrDefault(name: String?): AspectMode {
            return entries.firstOrNull { it.name == name } ?: FIT
        }
    }
}
