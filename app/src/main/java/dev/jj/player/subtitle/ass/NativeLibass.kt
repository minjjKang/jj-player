package dev.jj.player.subtitle.ass

import android.graphics.Bitmap
import androidx.annotation.Keep

/** Called exclusively by the owning render worker, including destruction. */
@Keep
internal object NativeLibass {
    val available by lazy {
        try {
            System.loadLibrary("c++_shared")
            System.loadLibrary("vlc")
            System.loadLibrary("jj_libass")
            true
        } catch (error: UnsatisfiedLinkError) {
            android.util.Log.w("JJLibass", "Native ASS renderer unavailable", error)
            false
        }
    }

    external fun nativeCreate(config: String, font: String?, family: String?, directory: String?): Long
    external fun nativeAddFont(handle: Long, name: String, bytes: ByteArray)
    external fun nativeUpdateFonts(handle: Long)
    external fun nativeLoadMemoryTrack(handle: Long, bytes: ByteArray): Long
    external fun nativeCreateStreamingTrack(handle: Long, header: ByteArray): Long
    external fun nativeProcessChunk(handle: Long, track: Long, bytes: ByteArray, startMs: Long, durationMs: Long)
    external fun nativeFlushTrack(handle: Long, track: Long)
    external fun nativeFreeTrack(handle: Long, track: Long)
    external fun nativeSetFrameSize(handle: Long, width: Int, height: Int, storageWidth: Int, storageHeight: Int)
    external fun nativeRenderFrame(handle: Long, track: Long, timeMs: Long, target: Bitmap, holdsFrame: Boolean): Int
    external fun nativeDestroy(handle: Long)
}
