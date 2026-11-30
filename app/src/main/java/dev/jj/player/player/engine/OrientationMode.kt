package dev.jj.player.player.engine

enum class OrientationMode(val label: String) {
    AUTO_VIDEO("영상 자동"),
    SENSOR("기기"),
    LANDSCAPE("가로"),
    PORTRAIT("세로");

    fun next(): OrientationMode {
        val values = entries
        return values[(ordinal + 1) % values.size]
    }
}
