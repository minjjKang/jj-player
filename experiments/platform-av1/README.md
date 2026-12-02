# Android platform exact-seek probe

This standalone diagnostic APK opens a local file or granted content URI in a
SurfaceView with Android MediaPlayer and the media audio output. A positive
initial position triggers `seekTo(ms, SEEK_CLOSEST)` after preparation.
A right-side double tap seeks to the current player position plus 10 seconds.
The log tag `PlatformSeekProbe` reports the requested position and the completion
callback. Confirm the first visible picture with the numbered companion.

The main JJ project does not include this Gradle project. The probe uses the
platform-selected decoder. Determine the active codec from Android media metrics
or system logs. This probe does not implement JJ's subtitle renderer, track
preferences, A/V delay controls, background service, decoder settings or VLC
fallback. Its cold-start timing also omits JJ initialization. Its results can
characterize the platform seek path, but cannot qualify a production build.

## Build and run

From the repository root, with JDK 17 and Android SDK 36 configured:

```powershell
.\gradlew.bat -p experiments/platform-av1 assembleDebug lintDebug
$apk = (Get-ChildItem experiments/platform-av1/build/outputs/apk/debug/*.apk).FullName
adb install -r -g $apk
adb shell am force-stop dev.jj.seekprobe
adb shell am start -a android.intent.action.VIEW -n dev.jj.seekprobe/.SeekActivity -d file:///sdcard/Download/jj-av1-pts.mp4 --ei position 34350
adb logcat -s PlatformSeekProbe:I
```

For the in-play run, change the initial position to zero. Use the protocol's
injection and presentation clocks. For cold resume at 34.350 s, the Android 16
source indicates that a frame below the target should be suppressed. The next
24 fps frame is at 34.375 s. Actual first visible PTS and audio continuity
require device verification.
[Android MediaPlayer](https://developer.android.com/reference/android/media/MediaPlayer#SEEK_CLOSEST),
[NuPlayer source](https://android.googlesource.com/platform/frameworks/av/+/android-16.0.0_r1/media/libmediaplayerservice/nuplayer/GenericSource.cpp).

## Independent host experiment

Run the reference-slot pruning experiment with the local FFmpeg executable:

```powershell
python scripts/av1_preroll_experiment.py $ffmpeg $media 30 34.350
python scripts/av1_preroll_experiment.py $ffmpeg $media 10 17
```

The first time argument must be an exact sync PTS. The script inspects one
single-layer constant-rate AV1 video stream, tracks the last writers of the
eight reference slots, and retains their transitive dependencies conservatively
at whole-packet granularity. It compares the timestamps and raw decoded-frame
SHA-256 hashes of the original and pruned video starting with the frame covering
the target. Temporary video-only files are deleted on exit.

| Input and target | Preroll packets removed | Coded pictures removed | Matching output frames |
| --- | ---: | ---: | ---: |
| Original 10-bit at 34.350 s | 45/104 | 0/106 | 241 |
| Numbered companion at 34.350 s | 0/104 | 0/104 | 241 |
| Original 10-bit at 17.000 s | 72/168 | 0/170 | 240 |
| Numbered companion at 17.000 s | 0/168 | 0/168 | 240 |

The original's removable packets display existing reference pictures. This
coarse pruning algorithm does not save any coded-picture decodes on these
trials. A packet can contain multiple coded frames and declare references that
its tiles never use. These results do not bound finer-grained algorithms.
