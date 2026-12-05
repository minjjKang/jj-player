"""Compare two isolated JJ Player debug packages on a connected Android device."""
import argparse
import json
from pathlib import Path
import re
import shlex
import subprocess
import time

CLOCK = "/data/local/tmp/jj-exo-ab-clock"
ACTIVITY = "dev.jj.player.player.ui.PlayerActivity"
PACKAGES = ("dev.jj.player.vlcab", "dev.jj.player.exoexperiment")


def shell(*args):
    return subprocess.check_output(
        ["adb", "shell", shlex.join(str(arg) for arg in args)],
        text=True, encoding="utf-8", errors="replace", timeout=20,
    ).strip()


def thermal():
    return int(re.search(r"Thermal Status: (\d+)", shell("dumpsys", "thermalservice"))[1])


def session_position(package):
    sessions = shell("dumpsys", "media_session")
    active = sessions.split("package=" + package + "\n", 1)[1].split("package=", 1)[0]
    match = re.search(r"state=PlaybackState \{state=PLAYING\(3\), position=(\d+)", active)
    if not match:
        raise RuntimeError("Expected an active playing test session")
    return int(match[1])


def process_ticks(stat):
    fields = stat.rsplit(")", 1)[1].split()
    return int(fields[11]) + int(fields[12])


def sample_cpu(package, pid, codecs):
    stamp = int(shell(CLOCK))
    app = process_ticks(shell("run-as", package, "cat", f"/proc/{pid}/stat"))
    services = shell("cat", *(f"/proc/{p}/stat" for p in codecs)).splitlines() if codecs else []
    return stamp, app, sum(process_ticks(stat) for stat in services)


def video_layers(package):
    return [layer for layer in re.findall(r"\{([^{}]*?SurfaceView\[[^\]]+\](?:@\d+)?\(BLAST\)#\d+)\b",
                                           shell("dumpsys", "SurfaceFlinger", "--list"))
            if f"[{package}/" in layer]


def presented(layer, start):
    timestamps = set()
    for row in shell("dumpsys", "SurfaceFlinger", "--latency", layer).splitlines()[1:]:
        fields = row.split()
        if len(fields) == 3 and fields[1].isdigit():
            actual = int(fields[1])
            if start < actual < 2**63 - 1:
                timestamps.add(actual)
    return timestamps


def run(package, uri):
    shell("am", "force-stop", package)
    initial_temp = thermal()
    codecs = {}
    for line in shell("ps", "-A", "-o", "PID,NAME").splitlines()[1:]:
        service_pid, name = line.split(None, 1)
        if name in ("media.swcodec", "media.codec") or "android.hardware.media.c2" in name:
            codecs[service_pid] = name
    shell("input", "keyevent", "KEYCODE_WAKEUP")
    shell("wm", "dismiss-keyguard")
    start = int(shell(CLOCK, "am", "start", "--grant-read-uri-permission", "-n", package + "/" + ACTIVITY,
                      "-a", "android.intent.action.VIEW", "-d", uri, "-t", "video/mp4",
                      "--ez", "from_start", "true").splitlines()[0])
    layers = {}
    pid = None
    first_cpu = last_cpu = seek = stable_start = None
    while seek is None or now < seek + 6_500_000_000:
        now = int(shell(CLOCK))
        if now - start > 30_000_000_000:
            raise RuntimeError("Timed out waiting for video output")
        if stable_start is None:
            for layer in video_layers(package):
                layers.setdefault(layer, set())
        for layer, frames in layers.items():
            frames.update(presented(layer, start))
        if stable_start is None and any(len(frames) >= 5 for frames in layers.values()):
            video = max(layers.values(), key=len)
            stable_start = sorted(video)[4] + 1_000_000_000
        if first_cpu is None and stable_start is not None and now >= stable_start:
            pid = shell("pidof", package)
            first_cpu = sample_cpu(package, pid, codecs)
        if seek is None and stable_start is not None and now >= stable_start + 5_000_000_000:
            last_cpu = sample_cpu(package, pid, codecs)
            before = session_position(package)
            seek = int(shell(CLOCK, "cmd", "media_session", "dispatch", "fast-forward").splitlines()[0])
        time.sleep(0.22)

    after = session_position(package)
    decoder = None
    if package == PACKAGES[1]:
        logs = shell("logcat", "-d", "--pid=" + pid, "-s", "JJExoPlayback:I")
        decoder = re.findall(r"Primary video decoder: (\S+)", logs)[-1]
    if not 13_000 <= after - before <= 21_000:
        raise RuntimeError(f"Unconfirmed +10s seek: session positions {before}, {after}")
    final_temp = thermal()
    hz = int(shell("getconf", "CLK_TCK"))
    meminfo = shell("dumpsys", "meminfo", package)
    pss = int(re.search(r"TOTAL PSS:\s*([\d,]+)", meminfo)[1].replace(",", ""))
    layer, frames = max(layers.items(), key=lambda entry: len(entry[1]))
    frames = sorted(frames)
    if len(frames) < 100:
        raise RuntimeError(f"Too few presented frames ({len(frames)}) on {layer}")
    gaps = [(b - a) / 1e6 for a, b in zip(frames, frames[1:]) if seek - 100e6 < b < seek + 4e9]
    stable = [t for t in frames if stable_start <= t < stable_start + 5e9]
    def cpu_percent(index):
        return round((last_cpu[index] - first_cpu[index]) * 1e11 /
                     (hz * (last_cpu[0] - first_cpu[0])), 1)

    return dict(package=package, start_ns=start, seek_ns=seek,
                fifth_ms=round((frames[4] - start) / 1e6, 1), seek_gap_ms=round(max(gaps), 1),
                fps=len(stable) / 5, cpu_pct=cpu_percent(1), codec_cpu_pct=cpu_percent(2),
                codec_services=list(codecs.values()),
                pss_mib=round(pss / 1024, 1), thermal=[initial_temp, final_temp], decoder=decoder,
                before_ms=before, after_ms=after, presented_ns=frames)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("output", type=Path)
    parser.add_argument("uri", nargs="+", help="local MediaStore video URI, clip length at least 30s")
    parser.add_argument("--pairs", type=int, default=3)
    args = parser.parse_args()
    with args.output.open("x", encoding="utf-8") as output:
        for iteration in range(args.pairs):
            for i, uri in enumerate(args.uri):
                order = PACKAGES if (iteration + i) % 2 == 0 else PACKAGES[::-1]
                for package in order:
                    try:
                        row = dict(pair=iteration + 1, uri=uri, **run(package, uri))
                        print(json.dumps(row), file=output, flush=True)
                        print({k: v for k, v in row.items() if k != "presented_ns"}, flush=True)
                    finally:
                        shell("am", "force-stop", package)
