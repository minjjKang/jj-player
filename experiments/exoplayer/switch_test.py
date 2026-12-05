"""Check the experimental player's controls and engine handoff on a connected device."""
import argparse
import re
import time

from compare import ACTIVITY, CLOCK, PACKAGES, presented, shell, video_layers


def wait_until(check, description, timeout=12):
    deadline = time.monotonic() + timeout
    while time.monotonic() < deadline:
        if check():
            return
        time.sleep(0.25)
    raise RuntimeError(description)


def open_video(package, uri, software=False):
    args = ["--ei", "decode_mode", "2"] if software else []
    marker = int(shell(CLOCK, "am", "start", "--grant-read-uri-permission", "-n", package + "/" + ACTIVITY,
                       "-a", "android.intent.action.VIEW", "-d", uri, "-t", "video/mp4",
                       "--ez", "from_start", "true", *args).splitlines()[0])
    wait_until(lambda: any(len(presented(layer, marker)) >= 8 for layer in video_layers(package)),
               "No moving video after opening the input", timeout=30)


def session_is(package, expected):
    dump = shell("dumpsys", "media_session").partition("package=" + package + "\n")[2]
    return "state=PlaybackState {state=" + expected + "(" in dump.split("package=", 1)[0]


def check_switch(automatic_uri, manual_uri):
    package = PACKAGES[1]
    shell("am", "force-stop", package)
    try:
        shell("input", "keyevent", "KEYCODE_WAKEUP")
        shell("wm", "dismiss-keyguard")
        open_video(package, automatic_uri)
        pid = shell("pidof", package)

        def decoder_starts():
            log = shell("logcat", "-d", "--pid=" + pid, "-s", "JJExoPlayback:I")
            return log.count("Primary video decoder:")

        first = decoder_starts()
        if first == 0:
            raise RuntimeError("The first input must use automatic ExoPlayer playback")
        for action, state in (("pause", "PAUSED"), ("play", "PLAYING")):
            shell("cmd", "media_session", "dispatch", action)
            wait_until(lambda: session_is(package, state), "Media session did not enter " + state)
        open_video(package, manual_uri, software=True)
        if not re.search(r"libvlc", shell("logcat", "-d", "--pid=" + pid, "-s", "VLC:V"), re.I):
            raise RuntimeError("No VLC runtime evidence after requesting software decoding")
        open_video(package, automatic_uri)
        wait_until(lambda: decoder_starts() > first, "Primary playback did not return to ExoPlayer")
    finally:
        shell("am", "force-stop", package)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("automatic_uri")
    parser.add_argument("manual_uri")
    args = parser.parse_args()
    check_switch(args.automatic_uri, args.manual_uri)
    print("Play/pause, VLC software playback and return to ExoPlayer passed.")
