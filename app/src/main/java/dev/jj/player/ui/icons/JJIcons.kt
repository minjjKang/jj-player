// Material icon paths from AndroidX, licensed under Apache-2.0.
package dev.jj.player.ui.icons

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.materialIcon
import androidx.compose.material.icons.materialPath
import androidx.compose.ui.graphics.vector.ImageVector

val Icons.AutoMirrored.Filled.VolumeUp: ImageVector get() = autoMirroredFilledVolumeUp

private val autoMirroredFilledVolumeUp: ImageVector by lazy {
    materialIcon(name = "AutoMirrored.Filled.VolumeUp", autoMirror = true) {
        materialPath {
            moveTo(3.0f, 9.0f)
            verticalLineToRelative(6.0f)
            horizontalLineToRelative(4.0f)
            lineToRelative(5.0f, 5.0f)
            lineTo(12.0f, 4.0f)
            lineTo(7.0f, 9.0f)
            lineTo(3.0f, 9.0f)
            close()
            moveTo(16.5f, 12.0f)
            curveToRelative(0f, -1.77f, -1.02f, -3.29f, -2.5f, -4.03f)
            verticalLineToRelative(8.05f)
            curveToRelative(1.48f, -0.73f, 2.5f, -2.25f, 2.5f, -4.02f)
            close()
            moveTo(14.0f, 3.23f)
            verticalLineToRelative(2.06f)
            curveToRelative(2.89f, 0.86f, 5.0f, 3.54f, 5.0f, 6.71f)
            reflectiveCurveToRelative(-2.11f, 5.85f, -5.0f, 6.71f)
            verticalLineToRelative(2.06f)
            curveToRelative(4.01f, -0.91f, 7.0f, -4.49f, 7.0f, -8.77f)
            reflectiveCurveToRelative(-2.99f, -7.86f, -7.0f, -8.77f)
            close()
        }
    }
}

val Icons.AutoMirrored.Outlined.VolumeUp: ImageVector get() = autoMirroredOutlinedVolumeUp

private val autoMirroredOutlinedVolumeUp: ImageVector by lazy {
    materialIcon(name = "AutoMirrored.Outlined.VolumeUp", autoMirror = true) {
        materialPath {
            moveTo(3.0f, 9.0f)
            verticalLineToRelative(6.0f)
            horizontalLineToRelative(4.0f)
            lineToRelative(5.0f, 5.0f)
            lineTo(12.0f, 4.0f)
            lineTo(7.0f, 9.0f)
            lineTo(3.0f, 9.0f)
            close()
            moveTo(10.0f, 8.83f)
            verticalLineToRelative(6.34f)
            lineTo(7.83f, 13.0f)
            lineTo(5.0f, 13.0f)
            verticalLineToRelative(-2.0f)
            horizontalLineToRelative(2.83f)
            lineTo(10.0f, 8.83f)
            close()
            moveTo(16.5f, 12.0f)
            curveToRelative(0f, -1.77f, -1.02f, -3.29f, -2.5f, -4.03f)
            verticalLineToRelative(8.05f)
            curveToRelative(1.48f, -0.73f, 2.5f, -2.25f, 2.5f, -4.02f)
            close()
            moveTo(14.0f, 3.23f)
            verticalLineToRelative(2.06f)
            curveToRelative(2.89f, 0.86f, 5.0f, 3.54f, 5.0f, 6.71f)
            reflectiveCurveToRelative(-2.11f, 5.85f, -5.0f, 6.71f)
            verticalLineToRelative(2.06f)
            curveToRelative(4.01f, -0.91f, 7.0f, -4.49f, 7.0f, -8.77f)
            curveToRelative(0f, -4.28f, -2.99f, -7.86f, -7.0f, -8.77f)
            close()
        }
    }
}

val Icons.Filled.AspectRatio: ImageVector get() = filledAspectRatio

private val filledAspectRatio: ImageVector by lazy {
    materialIcon(name = "Filled.AspectRatio") {
        materialPath {
            moveTo(19.0f, 12.0f)
            horizontalLineToRelative(-2.0f)
            verticalLineToRelative(3.0f)
            horizontalLineToRelative(-3.0f)
            verticalLineToRelative(2f)
            horizontalLineToRelative(5.0f)
            verticalLineToRelative(-5.0f)
            close()
            moveTo(7.0f, 9.0f)
            horizontalLineToRelative(3.0f)
            lineTo(10.0f, 7.0f)
            lineTo(5.0f, 7.0f)
            verticalLineToRelative(5.0f)
            horizontalLineToRelative(2f)
            lineTo(7.0f, 9.0f)
            close()
            moveTo(21.0f, 3.0f)
            lineTo(3.0f, 3.0f)
            curveToRelative(-1.1f, 0f, -2.0f, 0.9f, -2.0f, 2f)
            verticalLineToRelative(14.0f)
            curveToRelative(0f, 1.1f, 0.9f, 2f, 2f, 2f)
            horizontalLineToRelative(18.0f)
            curveToRelative(1.1f, 0f, 2f, -0.9f, 2f, -2.0f)
            lineTo(23.0f, 5.0f)
            curveToRelative(0f, -1.1f, -0.9f, -2.0f, -2.0f, -2.0f)
            close()
            moveTo(21.0f, 19.01f)
            lineTo(3.0f, 19.01f)
            lineTo(3.0f, 4.99f)
            horizontalLineToRelative(18.0f)
            verticalLineToRelative(14.02f)
            close()
        }
    }
}

val Icons.Filled.Audiotrack: ImageVector get() = filledAudiotrack

private val filledAudiotrack: ImageVector by lazy {
    materialIcon(name = "Filled.Audiotrack") {
        materialPath {
            moveTo(12.0f, 3.0f)
            verticalLineToRelative(9.28f)
            curveToRelative(-0.47f, -0.17f, -0.97f, -0.28f, -1.5f, -0.28f)
            curveTo(8.01f, 12.0f, 6.0f, 14.01f, 6.0f, 16.5f)
            reflectiveCurveTo(8.01f, 21.0f, 10.5f, 21.0f)
            curveToRelative(2.31f, 0f, 4.2f, -1.75f, 4.45f, -4.0f)
            horizontalLineTo(15.0f)
            verticalLineTo(6.0f)
            horizontalLineToRelative(4.0f)
            verticalLineTo(3.0f)
            horizontalLineToRelative(-7.0f)
            close()
        }
    }
}

val Icons.Filled.BrightnessHigh: ImageVector get() = filledBrightnessHigh

private val filledBrightnessHigh: ImageVector by lazy {
    materialIcon(name = "Filled.BrightnessHigh") {
        materialPath {
            moveTo(20.0f, 8.69f)
            lineTo(20.0f, 4.0f)
            horizontalLineToRelative(-4.69f)
            lineTo(12.0f, 0.69f)
            lineTo(8.69f, 4.0f)
            lineTo(4.0f, 4.0f)
            verticalLineToRelative(4.69f)
            lineTo(0.69f, 12.0f)
            lineTo(4.0f, 15.31f)
            lineTo(4.0f, 20.0f)
            horizontalLineToRelative(4.69f)
            lineTo(12.0f, 23.31f)
            lineTo(15.31f, 20.0f)
            lineTo(20.0f, 20.0f)
            verticalLineToRelative(-4.69f)
            lineTo(23.31f, 12.0f)
            lineTo(20.0f, 8.69f)
            close()
            moveTo(12.0f, 18.0f)
            curveToRelative(-3.31f, 0f, -6.0f, -2.69f, -6.0f, -6.0f)
            reflectiveCurveToRelative(2.69f, -6.0f, 6.0f, -6.0f)
            reflectiveCurveToRelative(6.0f, 2.69f, 6.0f, 6.0f)
            reflectiveCurveToRelative(-2.69f, 6.0f, -6.0f, 6.0f)
            close()
            moveTo(12.0f, 8.0f)
            curveToRelative(-2.21f, 0f, -4.0f, 1.79f, -4.0f, 4.0f)
            reflectiveCurveToRelative(1.79f, 4.0f, 4.0f, 4.0f)
            reflectiveCurveToRelative(4.0f, -1.79f, 4.0f, -4.0f)
            reflectiveCurveToRelative(-1.79f, -4.0f, -4.0f, -4.0f)
            close()
        }
    }
}

val Icons.Filled.FastForward: ImageVector get() = filledFastForward

private val filledFastForward: ImageVector by lazy {
    materialIcon(name = "Filled.FastForward") {
        materialPath {
            moveTo(4.0f, 18.0f)
            lineToRelative(8.5f, -6.0f)
            lineTo(4.0f, 6.0f)
            verticalLineToRelative(12.0f)
            close()
            moveTo(13.0f, 6.0f)
            verticalLineToRelative(12.0f)
            lineToRelative(8.5f, -6.0f)
            lineTo(13.0f, 6.0f)
            close()
        }
    }
}

val Icons.Filled.LockOpen: ImageVector get() = filledLockOpen

private val filledLockOpen: ImageVector by lazy {
    materialIcon(name = "Filled.LockOpen") {
        materialPath {
            moveTo(12.0f, 17.0f)
            curveToRelative(1.1f, 0f, 2f, -0.9f, 2f, -2.0f)
            reflectiveCurveToRelative(-0.9f, -2.0f, -2.0f, -2.0f)
            reflectiveCurveToRelative(-2.0f, 0.9f, -2.0f, 2f)
            reflectiveCurveToRelative(0.9f, 2f, 2f, 2f)
            close()
            moveTo(18.0f, 8.0f)
            horizontalLineToRelative(-1.0f)
            lineTo(17.0f, 6.0f)
            curveToRelative(0f, -2.76f, -2.24f, -5.0f, -5.0f, -5.0f)
            reflectiveCurveTo(7.0f, 3.24f, 7.0f, 6.0f)
            horizontalLineToRelative(1.9f)
            curveToRelative(0f, -1.71f, 1.39f, -3.1f, 3.1f, -3.1f)
            curveToRelative(1.71f, 0f, 3.1f, 1.39f, 3.1f, 3.1f)
            verticalLineToRelative(2f)
            lineTo(6.0f, 8.0f)
            curveToRelative(-1.1f, 0f, -2.0f, 0.9f, -2.0f, 2f)
            verticalLineToRelative(10.0f)
            curveToRelative(0f, 1.1f, 0.9f, 2f, 2f, 2f)
            horizontalLineToRelative(12.0f)
            curveToRelative(1.1f, 0f, 2f, -0.9f, 2f, -2.0f)
            lineTo(20.0f, 10.0f)
            curveToRelative(0f, -1.1f, -0.9f, -2.0f, -2.0f, -2.0f)
            close()
            moveTo(18.0f, 20.0f)
            lineTo(6.0f, 20.0f)
            lineTo(6.0f, 10.0f)
            horizontalLineToRelative(12.0f)
            verticalLineToRelative(10.0f)
            close()
        }
    }
}

val Icons.Filled.Pause: ImageVector get() = filledPause

private val filledPause: ImageVector by lazy {
    materialIcon(name = "Filled.Pause") {
        materialPath {
            moveTo(6.0f, 19.0f)
            horizontalLineToRelative(4.0f)
            lineTo(10.0f, 5.0f)
            lineTo(6.0f, 5.0f)
            verticalLineToRelative(14.0f)
            close()
            moveTo(14.0f, 5.0f)
            verticalLineToRelative(14.0f)
            horizontalLineToRelative(4.0f)
            lineTo(18.0f, 5.0f)
            horizontalLineToRelative(-4.0f)
            close()
        }
    }
}

val Icons.Filled.PhotoCamera: ImageVector get() = filledPhotoCamera

private val filledPhotoCamera: ImageVector by lazy {
    materialIcon(name = "Filled.PhotoCamera") {
        materialPath {
            moveTo(8.8f, 12.0f)
            arcToRelative(3.2f, 3.2f, 0f, true, true, 6.4f, 0f)
            arcToRelative(3.2f, 3.2f, 0f, true, true, -6.4f, 0f)
        }
        materialPath {
            moveTo(9.0f, 2.0f)
            lineTo(7.17f, 4.0f)
            lineTo(4.0f, 4.0f)
            curveToRelative(-1.1f, 0f, -2.0f, 0.9f, -2.0f, 2.0f)
            verticalLineToRelative(12.0f)
            curveToRelative(0f, 1.1f, 0.9f, 2.0f, 2.0f, 2.0f)
            horizontalLineToRelative(16.0f)
            curveToRelative(1.1f, 0f, 2.0f, -0.9f, 2.0f, -2.0f)
            lineTo(22.0f, 6.0f)
            curveToRelative(0f, -1.1f, -0.9f, -2.0f, -2.0f, -2.0f)
            horizontalLineToRelative(-3.17f)
            lineTo(15.0f, 2.0f)
            lineTo(9.0f, 2.0f)
            close()
            moveTo(12.0f, 17.0f)
            curveToRelative(-2.76f, 0f, -5.0f, -2.24f, -5.0f, -5.0f)
            reflectiveCurveToRelative(2.24f, -5.0f, 5.0f, -5.0f)
            reflectiveCurveToRelative(5.0f, 2.24f, 5.0f, 5.0f)
            reflectiveCurveToRelative(-2.24f, 5.0f, -5.0f, 5.0f)
            close()
        }
    }
}

val Icons.Filled.PictureInPictureAlt: ImageVector get() = filledPictureInPictureAlt

private val filledPictureInPictureAlt: ImageVector by lazy {
    materialIcon(name = "Filled.PictureInPictureAlt") {
        materialPath {
            moveTo(19.0f, 11.0f)
            horizontalLineToRelative(-8.0f)
            verticalLineToRelative(6.0f)
            horizontalLineToRelative(8.0f)
            verticalLineToRelative(-6.0f)
            close()
            moveTo(23.0f, 19.0f)
            lineTo(23.0f, 4.98f)
            curveTo(23.0f, 3.88f, 22.1f, 3.0f, 21.0f, 3.0f)
            lineTo(3.0f, 3.0f)
            curveToRelative(-1.1f, 0f, -2.0f, 0.88f, -2.0f, 1.98f)
            lineTo(1f, 19.0f)
            curveToRelative(0f, 1.1f, 0.9f, 2f, 2f, 2f)
            horizontalLineToRelative(18.0f)
            curveToRelative(1.1f, 0f, 2f, -0.9f, 2f, -2.0f)
            close()
            moveTo(21.0f, 19.02f)
            lineTo(3.0f, 19.02f)
            lineTo(3.0f, 4.97f)
            horizontalLineToRelative(18.0f)
            verticalLineToRelative(14.05f)
            close()
        }
    }
}

val Icons.Filled.ScreenRotation: ImageVector get() = filledScreenRotation

private val filledScreenRotation: ImageVector by lazy {
    materialIcon(name = "Filled.ScreenRotation") {
        materialPath {
            moveTo(16.48f, 2.52f)
            curveToRelative(3.27f, 1.55f, 5.61f, 4.72f, 5.97f, 8.48f)
            horizontalLineToRelative(1.5f)
            curveTo(23.44f, 4.84f, 18.29f, 0f, 12.0f, 0f)
            lineToRelative(-0.66f, 0.03f)
            lineToRelative(3.81f, 3.81f)
            lineToRelative(1.33f, -1.32f)
            close()
            moveTo(10.23f, 1.75f)
            curveToRelative(-0.59f, -0.59f, -1.54f, -0.59f, -2.12f, 0f)
            lineTo(1.75f, 8.11f)
            curveToRelative(-0.59f, 0.59f, -0.59f, 1.54f, 0f, 2.12f)
            lineToRelative(12.02f, 12.02f)
            curveToRelative(0.59f, 0.59f, 1.54f, 0.59f, 2.12f, 0f)
            lineToRelative(6.36f, -6.36f)
            curveToRelative(0.59f, -0.59f, 0.59f, -1.54f, 0f, -2.12f)
            lineTo(10.23f, 1.75f)
            close()
            moveTo(14.83f, 21.19f)
            lineTo(2.81f, 9.17f)
            lineToRelative(6.36f, -6.36f)
            lineToRelative(12.02f, 12.02f)
            lineToRelative(-6.36f, 6.36f)
            close()
            moveTo(7.52f, 21.48f)
            curveTo(4.25f, 19.94f, 1.91f, 16.76f, 1.55f, 13.0f)
            lineTo(0.05f, 13.0f)
            curveTo(0.56f, 19.16f, 5.71f, 24.0f, 12.0f, 24.0f)
            lineToRelative(0.66f, -0.03f)
            lineToRelative(-3.81f, -3.81f)
            lineToRelative(-1.33f, 1.32f)
            close()
        }
    }
}

val Icons.Filled.SkipNext: ImageVector get() = filledSkipNext

private val filledSkipNext: ImageVector by lazy {
    materialIcon(name = "Filled.SkipNext") {
        materialPath {
            moveTo(6.0f, 18.0f)
            lineToRelative(8.5f, -6.0f)
            lineTo(6.0f, 6.0f)
            verticalLineToRelative(12.0f)
            close()
            moveTo(16.0f, 6.0f)
            verticalLineToRelative(12.0f)
            horizontalLineToRelative(2f)
            verticalLineTo(6.0f)
            horizontalLineToRelative(-2.0f)
            close()
        }
    }
}

val Icons.Filled.SkipPrevious: ImageVector get() = filledSkipPrevious

private val filledSkipPrevious: ImageVector by lazy {
    materialIcon(name = "Filled.SkipPrevious") {
        materialPath {
            moveTo(6.0f, 6.0f)
            horizontalLineToRelative(2f)
            verticalLineToRelative(12.0f)
            lineTo(6.0f, 18.0f)
            close()
            moveTo(9.5f, 12.0f)
            lineToRelative(8.5f, 6.0f)
            lineTo(18.0f, 6.0f)
            close()
        }
    }
}

val Icons.Filled.Subtitles: ImageVector get() = filledSubtitles

private val filledSubtitles: ImageVector by lazy {
    materialIcon(name = "Filled.Subtitles") {
        materialPath {
            moveTo(20.0f, 4.0f)
            lineTo(4.0f, 4.0f)
            curveToRelative(-1.1f, 0f, -2.0f, 0.9f, -2.0f, 2f)
            verticalLineToRelative(12.0f)
            curveToRelative(0f, 1.1f, 0.9f, 2f, 2f, 2f)
            horizontalLineToRelative(16.0f)
            curveToRelative(1.1f, 0f, 2f, -0.9f, 2f, -2.0f)
            lineTo(22.0f, 6.0f)
            curveToRelative(0f, -1.1f, -0.9f, -2.0f, -2.0f, -2.0f)
            close()
            moveTo(4.0f, 12.0f)
            horizontalLineToRelative(4.0f)
            verticalLineToRelative(2f)
            lineTo(4.0f, 14.0f)
            verticalLineToRelative(-2.0f)
            close()
            moveTo(14.0f, 18.0f)
            lineTo(4.0f, 18.0f)
            verticalLineToRelative(-2.0f)
            horizontalLineToRelative(10.0f)
            verticalLineToRelative(2f)
            close()
            moveTo(20.0f, 18.0f)
            horizontalLineToRelative(-4.0f)
            verticalLineToRelative(-2.0f)
            horizontalLineToRelative(4.0f)
            verticalLineToRelative(2f)
            close()
            moveTo(20.0f, 14.0f)
            lineTo(10.0f, 14.0f)
            verticalLineToRelative(-2.0f)
            horizontalLineToRelative(10.0f)
            verticalLineToRelative(2f)
            close()
        }
    }
}

val Icons.Filled.ZoomIn: ImageVector get() = filledZoomIn

private val filledZoomIn: ImageVector by lazy {
    materialIcon(name = "Filled.ZoomIn") {
        materialPath {
            moveTo(15.5f, 14.0f)
            horizontalLineToRelative(-0.79f)
            lineToRelative(-0.28f, -0.27f)
            curveTo(15.41f, 12.59f, 16.0f, 11.11f, 16.0f, 9.5f)
            curveTo(16.0f, 5.91f, 13.09f, 3.0f, 9.5f, 3.0f)
            reflectiveCurveTo(3.0f, 5.91f, 3.0f, 9.5f)
            reflectiveCurveTo(5.91f, 16.0f, 9.5f, 16.0f)
            curveToRelative(1.61f, 0f, 3.09f, -0.59f, 4.23f, -1.57f)
            lineToRelative(0.27f, 0.28f)
            verticalLineToRelative(0.79f)
            lineToRelative(5.0f, 4.99f)
            lineTo(20.49f, 19.0f)
            lineToRelative(-4.99f, -5.0f)
            close()
            moveTo(9.5f, 14.0f)
            curveTo(7.01f, 14.0f, 5.0f, 11.99f, 5.0f, 9.5f)
            reflectiveCurveTo(7.01f, 5.0f, 9.5f, 5.0f)
            reflectiveCurveTo(14.0f, 7.01f, 14.0f, 9.5f)
            reflectiveCurveTo(11.99f, 14.0f, 9.5f, 14.0f)
            close()
        }
        materialPath {
            moveTo(12.0f, 10.0f)
            horizontalLineToRelative(-2.0f)
            verticalLineToRelative(2f)
            horizontalLineTo(9.0f)
            verticalLineToRelative(-2.0f)
            horizontalLineTo(7.0f)
            verticalLineTo(9.0f)
            horizontalLineToRelative(2f)
            verticalLineTo(7.0f)
            horizontalLineToRelative(1f)
            verticalLineToRelative(2f)
            horizontalLineToRelative(2f)
            verticalLineToRelative(1f)
            close()
        }
    }
}

val Icons.Outlined.FolderOpen: ImageVector get() = outlinedFolderOpen

private val outlinedFolderOpen: ImageVector by lazy {
    materialIcon(name = "Outlined.FolderOpen") {
        materialPath {
            moveTo(20.0f, 6.0f)
            horizontalLineToRelative(-8.0f)
            lineToRelative(-2.0f, -2.0f)
            lineTo(4.0f, 4.0f)
            curveToRelative(-1.1f, 0f, -1.99f, 0.9f, -1.99f, 2f)
            lineTo(2f, 18.0f)
            curveToRelative(0f, 1.1f, 0.9f, 2f, 2f, 2f)
            horizontalLineToRelative(16.0f)
            curveToRelative(1.1f, 0f, 2f, -0.9f, 2f, -2.0f)
            lineTo(22.0f, 8.0f)
            curveToRelative(0f, -1.1f, -0.9f, -2.0f, -2.0f, -2.0f)
            close()
            moveTo(20.0f, 18.0f)
            lineTo(4.0f, 18.0f)
            lineTo(4.0f, 8.0f)
            horizontalLineToRelative(16.0f)
            verticalLineToRelative(10.0f)
            close()
        }
    }
}

val Icons.Outlined.Memory: ImageVector get() = outlinedMemory

private val outlinedMemory: ImageVector by lazy {
    materialIcon(name = "Outlined.Memory") {
        materialPath {
            moveTo(15.0f, 9.0f)
            lineTo(9.0f, 9.0f)
            verticalLineToRelative(6.0f)
            horizontalLineToRelative(6.0f)
            lineTo(15.0f, 9.0f)
            close()
            moveTo(13.0f, 13.0f)
            horizontalLineToRelative(-2.0f)
            verticalLineToRelative(-2.0f)
            horizontalLineToRelative(2f)
            verticalLineToRelative(2f)
            close()
            moveTo(21.0f, 11.0f)
            lineTo(21.0f, 9.0f)
            horizontalLineToRelative(-2.0f)
            lineTo(19.0f, 7.0f)
            curveToRelative(0f, -1.1f, -0.9f, -2.0f, -2.0f, -2.0f)
            horizontalLineToRelative(-2.0f)
            lineTo(15.0f, 3.0f)
            horizontalLineToRelative(-2.0f)
            verticalLineToRelative(2f)
            horizontalLineToRelative(-2.0f)
            lineTo(11.0f, 3.0f)
            lineTo(9.0f, 3.0f)
            verticalLineToRelative(2f)
            lineTo(7.0f, 5.0f)
            curveToRelative(-1.1f, 0f, -2.0f, 0.9f, -2.0f, 2f)
            verticalLineToRelative(2f)
            lineTo(3.0f, 9.0f)
            verticalLineToRelative(2f)
            horizontalLineToRelative(2f)
            verticalLineToRelative(2f)
            lineTo(3.0f, 13.0f)
            verticalLineToRelative(2f)
            horizontalLineToRelative(2f)
            verticalLineToRelative(2f)
            curveToRelative(0f, 1.1f, 0.9f, 2f, 2f, 2f)
            horizontalLineToRelative(2f)
            verticalLineToRelative(2f)
            horizontalLineToRelative(2f)
            verticalLineToRelative(-2.0f)
            horizontalLineToRelative(2f)
            verticalLineToRelative(2f)
            horizontalLineToRelative(2f)
            verticalLineToRelative(-2.0f)
            horizontalLineToRelative(2f)
            curveToRelative(1.1f, 0f, 2f, -0.9f, 2f, -2.0f)
            verticalLineToRelative(-2.0f)
            horizontalLineToRelative(2f)
            verticalLineToRelative(-2.0f)
            horizontalLineToRelative(-2.0f)
            verticalLineToRelative(-2.0f)
            horizontalLineToRelative(2f)
            close()
            moveTo(17.0f, 17.0f)
            lineTo(7.0f, 17.0f)
            lineTo(7.0f, 7.0f)
            horizontalLineToRelative(10.0f)
            verticalLineToRelative(10.0f)
            close()
        }
    }
}

val Icons.Outlined.PlayCircle: ImageVector get() = outlinedPlayCircle

private val outlinedPlayCircle: ImageVector by lazy {
    materialIcon(name = "Outlined.PlayCircle") {
        materialPath {
            moveTo(12.0f, 2f)
            curveTo(6.48f, 2f, 2f, 6.48f, 2f, 12.0f)
            reflectiveCurveToRelative(4.48f, 10.0f, 10.0f, 10.0f)
            reflectiveCurveToRelative(10.0f, -4.48f, 10.0f, -10.0f)
            reflectiveCurveTo(17.52f, 2f, 12.0f, 2f)
            close()
            moveTo(12.0f, 20.0f)
            curveToRelative(-4.41f, 0f, -8.0f, -3.59f, -8.0f, -8.0f)
            reflectiveCurveToRelative(3.59f, -8.0f, 8.0f, -8.0f)
            reflectiveCurveToRelative(8.0f, 3.59f, 8.0f, 8.0f)
            reflectiveCurveTo(16.41f, 20.0f, 12.0f, 20.0f)
            close()
            moveTo(9.5f, 16.5f)
            lineToRelative(7.0f, -4.5f)
            lineToRelative(-7.0f, -4.5f)
            verticalLineTo(16.5f)
            close()
        }
    }
}

val Icons.Outlined.Subtitles: ImageVector get() = outlinedSubtitles

private val outlinedSubtitles: ImageVector by lazy {
    materialIcon(name = "Outlined.Subtitles") {
        materialPath {
            moveTo(20.0f, 4.0f)
            lineTo(4.0f, 4.0f)
            curveToRelative(-1.1f, 0f, -2.0f, 0.9f, -2.0f, 2f)
            verticalLineToRelative(12.0f)
            curveToRelative(0f, 1.1f, 0.9f, 2f, 2f, 2f)
            horizontalLineToRelative(16.0f)
            curveToRelative(1.1f, 0f, 2f, -0.9f, 2f, -2.0f)
            lineTo(22.0f, 6.0f)
            curveToRelative(0f, -1.1f, -0.9f, -2.0f, -2.0f, -2.0f)
            close()
            moveTo(20.0f, 18.0f)
            lineTo(4.0f, 18.0f)
            lineTo(4.0f, 6.0f)
            horizontalLineToRelative(16.0f)
            verticalLineToRelative(12.0f)
            close()
            moveTo(6.0f, 10.0f)
            horizontalLineToRelative(2f)
            verticalLineToRelative(2f)
            lineTo(6.0f, 12.0f)
            close()
            moveTo(6.0f, 14.0f)
            horizontalLineToRelative(8.0f)
            verticalLineToRelative(2f)
            lineTo(6.0f, 16.0f)
            close()
            moveTo(16.0f, 14.0f)
            horizontalLineToRelative(2f)
            verticalLineToRelative(2f)
            horizontalLineToRelative(-2.0f)
            close()
            moveTo(10.0f, 10.0f)
            horizontalLineToRelative(8.0f)
            verticalLineToRelative(2f)
            horizontalLineToRelative(-8.0f)
            close()
        }
    }
}

val Icons.Outlined.TouchApp: ImageVector get() = outlinedTouchApp

private val outlinedTouchApp: ImageVector by lazy {
    materialIcon(name = "Outlined.TouchApp") {
        materialPath {
            moveTo(18.19f, 12.44f)
            lineToRelative(-3.24f, -1.62f)
            curveToRelative(1.29f, -1.0f, 2.12f, -2.56f, 2.12f, -4.32f)
            curveToRelative(0f, -3.03f, -2.47f, -5.5f, -5.5f, -5.5f)
            reflectiveCurveToRelative(-5.5f, 2.47f, -5.5f, 5.5f)
            curveToRelative(0f, 2.13f, 1.22f, 3.98f, 3.0f, 4.89f)
            verticalLineToRelative(3.26f)
            curveToRelative(-2.15f, -0.46f, -2.02f, -0.44f, -2.26f, -0.44f)
            curveToRelative(-0.53f, 0f, -1.03f, 0.21f, -1.41f, 0.59f)
            lineTo(4.0f, 16.22f)
            lineToRelative(5.09f, 5.09f)
            curveTo(9.52f, 21.75f, 10.12f, 22.0f, 10.74f, 22.0f)
            horizontalLineToRelative(6.3f)
            curveToRelative(0.98f, 0f, 1.81f, -0.7f, 1.97f, -1.67f)
            lineToRelative(0.8f, -4.71f)
            curveTo(20.03f, 14.32f, 19.38f, 13.04f, 18.19f, 12.44f)
            close()
            moveTo(17.84f, 15.29f)
            lineTo(17.04f, 20.0f)
            horizontalLineToRelative(-6.3f)
            curveToRelative(-0.09f, 0f, -0.17f, -0.04f, -0.24f, -0.1f)
            lineToRelative(-3.68f, -3.68f)
            lineToRelative(4.25f, 0.89f)
            verticalLineTo(6.5f)
            curveToRelative(0f, -0.28f, 0.22f, -0.5f, 0.5f, -0.5f)
            curveToRelative(0.28f, 0f, 0.5f, 0.22f, 0.5f, 0.5f)
            verticalLineToRelative(6.0f)
            horizontalLineToRelative(1.76f)
            lineToRelative(3.46f, 1.73f)
            curveTo(17.69f, 14.43f, 17.91f, 14.86f, 17.84f, 15.29f)
            close()
            moveTo(8.07f, 6.5f)
            curveToRelative(0f, -1.93f, 1.57f, -3.5f, 3.5f, -3.5f)
            reflectiveCurveToRelative(3.5f, 1.57f, 3.5f, 3.5f)
            curveToRelative(0f, 0.95f, -0.38f, 1.81f, -1.0f, 2.44f)
            verticalLineTo(6.5f)
            curveToRelative(0f, -1.38f, -1.12f, -2.5f, -2.5f, -2.5f)
            curveToRelative(-1.38f, 0f, -2.5f, 1.12f, -2.5f, 2.5f)
            verticalLineToRelative(2.44f)
            curveTo(8.45f, 8.31f, 8.07f, 7.45f, 8.07f, 6.5f)
            close()
        }
    }
}

val Icons.Outlined.Tune: ImageVector get() = outlinedTune

private val outlinedTune: ImageVector by lazy {
    materialIcon(name = "Outlined.Tune") {
        materialPath {
            moveTo(3.0f, 17.0f)
            verticalLineToRelative(2f)
            horizontalLineToRelative(6.0f)
            verticalLineToRelative(-2.0f)
            lineTo(3.0f, 17.0f)
            close()
            moveTo(3.0f, 5.0f)
            verticalLineToRelative(2f)
            horizontalLineToRelative(10.0f)
            lineTo(13.0f, 5.0f)
            lineTo(3.0f, 5.0f)
            close()
            moveTo(13.0f, 21.0f)
            verticalLineToRelative(-2.0f)
            horizontalLineToRelative(8.0f)
            verticalLineToRelative(-2.0f)
            horizontalLineToRelative(-8.0f)
            verticalLineToRelative(-2.0f)
            horizontalLineToRelative(-2.0f)
            verticalLineToRelative(6.0f)
            horizontalLineToRelative(2f)
            close()
            moveTo(7.0f, 9.0f)
            verticalLineToRelative(2f)
            lineTo(3.0f, 11.0f)
            verticalLineToRelative(2f)
            horizontalLineToRelative(4.0f)
            verticalLineToRelative(2f)
            horizontalLineToRelative(2f)
            lineTo(9.0f, 9.0f)
            lineTo(7.0f, 9.0f)
            close()
            moveTo(21.0f, 13.0f)
            verticalLineToRelative(-2.0f)
            lineTo(11.0f, 11.0f)
            verticalLineToRelative(2f)
            horizontalLineToRelative(10.0f)
            close()
            moveTo(15.0f, 9.0f)
            horizontalLineToRelative(2f)
            lineTo(17.0f, 7.0f)
            horizontalLineToRelative(4.0f)
            lineTo(21.0f, 5.0f)
            horizontalLineToRelative(-4.0f)
            lineTo(17.0f, 3.0f)
            horizontalLineToRelative(-2.0f)
            verticalLineToRelative(6.0f)
            close()
        }
    }
}

val Icons.Outlined.Wifi: ImageVector get() = outlinedWifi

private val outlinedWifi: ImageVector by lazy {
    materialIcon(name = "Outlined.Wifi") {
        materialPath {
            moveTo(1f, 9.0f)
            lineToRelative(2f, 2f)
            curveToRelative(4.97f, -4.97f, 13.03f, -4.97f, 18.0f, 0f)
            lineToRelative(2f, -2.0f)
            curveTo(16.93f, 2.93f, 7.08f, 2.93f, 1f, 9.0f)
            close()
            moveTo(9.0f, 17.0f)
            lineToRelative(3.0f, 3.0f)
            lineToRelative(3.0f, -3.0f)
            curveToRelative(-1.65f, -1.66f, -4.34f, -1.66f, -6.0f, 0f)
            close()
            moveTo(5.0f, 13.0f)
            lineToRelative(2f, 2f)
            curveToRelative(2.76f, -2.76f, 7.24f, -2.76f, 10.0f, 0f)
            lineToRelative(2f, -2.0f)
            curveTo(15.14f, 9.14f, 8.87f, 9.14f, 5.0f, 13.0f)
            close()
        }
    }
}
