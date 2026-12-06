#!/usr/bin/env python3
"""Real-device live-scrubbing and exact double-tap KPI benchmark for JJ Player.

Runs the 12-case JJScrubBench matrix (3 test videos x gesture/seekbar x fwd/bwd)
over ADB using debug-only ``JJScrubBench`` logcat telemetry, computes the
standard ``SCRUB_SCORE`` / ``EFF_SCORE`` / ``LIVE_SCORE`` KPIs, and optionally
verifies KPI regression gates and exact double-tap accuracy.
"""

from __future__ import annotations

import argparse
import json
import os
import re
import shutil
import statistics
import subprocess
import sys
import tempfile
import time
import xml.etree.ElementTree as ET
from pathlib import Path
from typing import Any

REPO_ROOT = Path(__file__).resolve().parent.parent
TOOLS_ROOT = REPO_ROOT / ".tools"
LOCK_PATH = Path(tempfile.gettempdir()) / "jj_scrub_adb_bench.lock"
PACKAGE_NAME = "dev.jj.player"
PLAYER_ACTIVITY = f"{PACKAGE_NAME}/.player.ui.PlayerActivity"

# Standard test videos placed in /sdcard/Movies/ on the benchmark device.
VIDEOS: list[tuple[str, str, int, int]] = [
    ("AV1-360p", "file:///sdcard/Movies/jj-seek-lab-01a236-av1.mp4", 100_000, 15_000),
    ("H264-360p", "file:///sdcard/Movies/jj-seek-lab-01a236-h264.mp4", 100_000, 15_000),
    ("4K-H264-150s", "file:///sdcard/Movies/jj-4k-150s.mp4", 150_000, 15_000),
]

# Reference landscape layout (Galaxy Tab S9+, 2800x1752).
REF_WIDTH = 2800
REF_HEIGHT = 1752
REF_GESTURE_Y = 876
REF_SEEKBAR_Y = 1590
REF_X_LEFT = 500
REF_X_RIGHT = 2250
SWIPE_MS = 1500

# Regression gate thresholds (see docs/benchmark-kpi.md).
MAX_SCRUB_SCORE = 60.0
MAX_LIVE_SCORE = 58.0
MIN_DISTINCT_FRAMES = 10


def resolve_adb() -> str:
    """Locate adb from .tools, ANDROID_HOME, or PATH."""
    exe = "adb.exe" if os.name == "nt" else "adb"
    candidates = [
        TOOLS_ROOT / "android-sdk" / "platform-tools" / exe,
    ]
    android_home = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT")
    if android_home:
        candidates.append(Path(android_home) / "platform-tools" / exe)
    for path in candidates:
        if path.is_file():
            return str(path)
    found = shutil.which("adb")
    if found:
        return found
    sys.stderr.write("Could not locate adb in .tools, ANDROID_HOME, or PATH.\n")
    sys.exit(1)


def run_cmd(
    cmd: list[str],
    *,
    cwd: Path | None = None,
    env: dict[str, str] | None = None,
    timeout: float | None = None,
    check: bool = True,
) -> subprocess.CompletedProcess[str]:
    try:
        proc = subprocess.run(
            cmd,
            cwd=str(cwd) if cwd else None,
            env=env,
            capture_output=True,
            text=True,
            encoding="utf-8",
            errors="replace",
            timeout=timeout,
        )
    except subprocess.TimeoutExpired as exc:
        if check:
            sys.stderr.write(f"Command timed out after {timeout}s: {cmd}\n")
            sys.exit(1)
        return subprocess.CompletedProcess(cmd, -1, exc.stdout or "", f"TIMEOUT ({timeout}s)")

    if check and proc.returncode != 0:
        sys.stderr.write(
            f"Command failed ({proc.returncode}): {cmd}\n{proc.stdout}\n{proc.stderr}\n"
        )
        sys.exit(proc.returncode)
    return proc


def resolve_device(adb_bin: str, requested: str | None) -> str:
    if requested:
        return requested
    env_serial = os.environ.get("JJ_BENCH_SERIAL")
    if env_serial:
        return env_serial
    out = run_cmd([adb_bin, "devices"], timeout=10).stdout
    serials = []
    for line in out.splitlines()[1:]:
        parts = line.strip().split()
        if len(parts) >= 2 and parts[1] == "device":
            serials.append(parts[0])
    if len(serials) == 1:
        return serials[0]
    if not serials:
        sys.stderr.write("No online ADB device detected. Connect a device or pass --serial.\n")
    else:
        sys.stderr.write(
            f"Multiple ADB devices connected ({', '.join(serials)}). Pass --serial or set JJ_BENCH_SERIAL.\n"
        )
    sys.exit(1)


class AdbClient:
    def __init__(self, adb_bin: str, serial: str, timeout: float = 20.0) -> None:
        self.adb_bin = adb_bin
        self.serial = serial
        self.timeout = timeout

    def run(self, *args: str, check: bool = False, timeout: float | None = None) -> str:
        proc = run_cmd(
            [self.adb_bin, "-s", self.serial, *args],
            timeout=timeout if timeout is not None else self.timeout,
            check=check,
        )
        return proc.stdout

    def shell(self, command: str, *, check: bool = False, timeout: float | None = None) -> str:
        return self.run("shell", command, check=check, timeout=timeout)


def detect_layout(adb: AdbClient) -> dict[str, int]:
    """Scale reference touch coordinates to the connected device's landscape dimensions."""
    out = adb.shell("wm size", timeout=8)
    matches = re.findall(r"(\d+)x(\d+)", out)
    if matches:
        a, b = int(matches[-1][0]), int(matches[-1][1])
        width, height = max(a, b), min(a, b)
    else:
        width, height = REF_WIDTH, REF_HEIGHT
    return {
        "width": width,
        "height": height,
        "gesture_y": round(height * REF_GESTURE_Y / REF_HEIGHT),
        "seekbar_y": round(height * REF_SEEKBAR_Y / REF_HEIGHT),
        "x_left": round(width * REF_X_LEFT / REF_WIDTH),
        "x_right": round(width * REF_X_RIGHT / REF_WIDTH),
        "tap_left_x": round(width * 500 / REF_WIDTH),
        "tap_center_x": round(width * 1400 / REF_WIDTH),
        "tap_right_x": round(width * 2300 / REF_WIDTH),
    }


def verify_required_videos(adb: AdbClient, uris: list[str]) -> list[str]:
    """Return any file:// test video paths that are missing on the target device."""
    missing: list[str] = []
    seen: set[str] = set()
    for uri in uris:
        if not uri.startswith("file://") or uri in seen:
            continue
        seen.add(uri)
        path = uri[len("file://") :]
        out = adb.shell(f'[ -f "{path}" ] && echo OK || echo MISSING', timeout=6).strip()
        if out != "OK":
            missing.append(path)
    return missing


def build_apk(repo_dir: Path) -> Path:
    env = os.environ.copy()
    if (TOOLS_ROOT / "jdk").is_dir():
        env["JAVA_HOME"] = str(TOOLS_ROOT / "jdk")
    if (TOOLS_ROOT / "android-sdk").is_dir():
        env["ANDROID_HOME"] = str(TOOLS_ROOT / "android-sdk")
    if (TOOLS_ROOT / "gradle-cache").is_dir():
        env["GRADLE_USER_HOME"] = str(TOOLS_ROOT / "gradle-cache")
    gradlew = repo_dir / ("gradlew.bat" if os.name == "nt" else "gradlew")
    cmd = [
        str(gradlew),
        "-p",
        str(repo_dir),
        ":app:testDebugUnitTest",
        ":app:assembleDebug",
        "--console=plain",
        "--no-daemon",
    ]
    proc = subprocess.run(
        cmd,
        cwd=str(repo_dir),
        env=env,
        capture_output=True,
        text=True,
        encoding="utf-8",
        errors="replace",
    )
    if proc.returncode != 0:
        sys.stderr.write(proc.stdout[-4000:] + "\n" + proc.stderr[-2000:] + "\n")
        sys.exit(proc.returncode)
    return repo_dir / "app" / "build" / "outputs" / "apk" / "debug" / "app-debug.apk"


def acquire_device_lock(timeout_s: float = 300.0) -> int:
    deadline = time.time() + timeout_s
    while True:
        try:
            fd = os.open(str(LOCK_PATH), os.O_CREAT | os.O_EXCL | os.O_RDWR)
            os.write(fd, str(os.getpid()).encode("ascii"))
            return fd
        except FileExistsError:
            try:
                if time.time() - LOCK_PATH.stat().st_mtime > 360:
                    LOCK_PATH.unlink(missing_ok=True)
                    continue
            except OSError:
                pass
            if time.time() >= deadline:
                raise TimeoutError("Timed out waiting for ADB device lock")
            time.sleep(0.5)


def release_device_lock(fd: int) -> None:
    try:
        os.close(fd)
    except OSError:
        pass
    try:
        LOCK_PATH.unlink(missing_ok=True)
    except OSError:
        pass


def install_apk(adb: AdbClient, apk: Path) -> None:
    out = adb.run("install", "-r", str(apk), check=True, timeout=60)
    if "Success" not in out:
        sys.stderr.write(f"APK install failed: {out}\n")
        sys.exit(1)


def parse_events(log_text: str):
    begins: list[int] = []
    inputs: list[tuple[int, int]] = []
    live_frames: list[tuple[int, int]] = []
    preview_frames: list[tuple[int, int]] = []
    ends: list[tuple[int, int]] = []
    resumes: list[tuple[int, int]] = []
    for line in log_text.splitlines():
        if "JJScrubBench" not in line:
            continue
        m = re.search(r"begin t=(\d+)", line)
        if m:
            begins.append(int(m.group(1)))
            continue
        m = re.search(r"input target=(\d+) t=(\d+)", line)
        if m:
            inputs.append((int(m.group(2)), int(m.group(1))))
            continue
        m = re.search(r"frame pts=(-?\d+) t=(\d+)", line)
        if m:
            live_frames.append((int(m.group(2)), int(m.group(1))))
            continue
        m = re.search(r"preview pts=(-?\d+) w=(\d+) h=(\d+) t=(\d+)", line)
        if m:
            w, h = int(m.group(2)), int(m.group(3))
            if w >= 320 and h >= 180:
                preview_frames.append((int(m.group(4)), int(m.group(1))))
            continue
        m = re.search(r"end target=(\d+) t=(\d+)", line)
        if m:
            ends.append((int(m.group(2)), int(m.group(1))))
            continue
        m = re.search(r"resumed pts=(-?\d+) t=(\d+)", line)
        if m:
            resumes.append((int(m.group(2)), int(m.group(1))))
            continue
    return begins, inputs, live_frames, preview_frames, ends, resumes


def compute_stream_metrics(
    t_start: int,
    t_end: int,
    inputs: list[tuple[int, int]],
    frames: list[tuple[int, int]],
) -> dict[str, Any]:
    in_drag = [(t, pts) for (t, pts) in frames if t_start <= t <= t_end + 80]
    if not in_drag:
        return {
            "count": 0,
            "distinct": 0,
            "first_ms": 1500.0,
            "med_gap_ms": 1500.0,
            "max_freeze_ms": 1500.0,
            "visual_lag_ms": 1500.0,
            "fps": 0.0,
            "score": 1500.0,
        }

    first_ms = max(0.0, float(in_drag[0][0] - t_start))
    distinct_events = [in_drag[0]]
    for ev in in_drag[1:]:
        if abs(ev[1] - distinct_events[-1][1]) >= 15:
            distinct_events.append(ev)

    distinct_count = len(distinct_events)
    if distinct_count >= 2:
        gaps = [
            float(distinct_events[i][0] - distinct_events[i - 1][0])
            for i in range(1, distinct_count)
        ]
        trailing = max(0.0, float(t_end - distinct_events[-1][0]))
        med_gap = statistics.median(gaps)
        max_freeze = max(max(gaps), first_ms, trailing)
        span_s = max(0.05, (distinct_events[-1][0] - distinct_events[0][0]) / 1000.0)
        fps = (distinct_count - 1) / span_s
    else:
        med_gap = 1200.0
        max_freeze = max(first_ms, max(0.0, float(t_end - distinct_events[0][0])), 1200.0)
        fps = 0.0

    lags: list[float] = []
    if len(inputs) >= 2:
        t_in0, p_in0 = inputs[0]
        t_in1, p_in1 = inputs[-1]
        in_span_pts = p_in1 - p_in0
        in_span_t = max(1, t_in1 - t_in0)
        for tf, pts_f in distinct_events:
            if abs(in_span_pts) > 500:
                frac = (pts_f - p_in0) / float(in_span_pts)
                if -0.15 <= frac <= 1.15:
                    t_at_pts = t_in0 + frac * in_span_t
                    lag = tf - t_at_pts
                    lags.append(max(0.0, lag) if lag >= 0 else min(80.0, abs(lag) * 0.5))

    visual_lag = statistics.median(lags) if lags else med_gap
    shortfall_penalty = max(0, MIN_DISTINCT_FRAMES - distinct_count) * 40.0

    score = (
        0.25 * first_ms
        + 0.35 * visual_lag
        + 0.25 * med_gap
        + 0.15 * max_freeze
        + shortfall_penalty
    )
    return {
        "count": len(in_drag),
        "distinct": distinct_count,
        "first_ms": round(first_ms, 1),
        "med_gap_ms": round(med_gap, 1),
        "max_freeze_ms": round(max_freeze, 1),
        "visual_lag_ms": round(visual_lag, 1),
        "fps": round(fps, 1),
        "score": round(score, 1),
    }


def run_drag_once(
    adb: AdbClient,
    layout: dict[str, int],
    uri: str,
    start_pos_ms: int,
    mode: str,
    direction: str,
) -> dict[str, Any] | None:
    adb.shell("input keyevent KEYCODE_WAKEUP")
    adb.shell(f"am force-stop {PACKAGE_NAME}")
    adb.run("logcat", "-c")
    adb.shell(
        f"am start -W -a android.intent.action.VIEW -d {uri} -t video/mp4 "
        f"--ei position {start_pos_ms} {PLAYER_ACTIVITY}"
    )

    deadline = time.time() + 4.0
    while time.time() < deadline:
        lg = adb.run("logcat", "-d", "-s", "JJExoPlayback:I")
        if "Primary video decoder:" in lg:
            break
        time.sleep(0.15)
    time.sleep(1.0)

    y = layout["seekbar_y"] if mode == "seekbar" else layout["gesture_y"]
    x1, x2 = (
        (layout["x_left"], layout["x_right"])
        if direction == "fwd"
        else (layout["x_right"], layout["x_left"])
    )

    adb.run("logcat", "-c")
    adb.shell(f"input touchscreen swipe {x1} {y} {x2} {y} {SWIPE_MS}")
    time.sleep(0.45)

    log = adb.run("logcat", "-d", "-s", "JJScrubBench:D", "JJExoPlayback:I")
    begins, inputs, live_frames, preview_frames, ends, resumes = parse_events(log)
    if not begins or not inputs:
        return None

    t_start = inputs[0][0]
    t_end = ends[-1][0] if ends else inputs[-1][0]
    end_target = ends[-1][1] if ends else inputs[-1][1]

    live = compute_stream_metrics(t_start, t_end, inputs, live_frames)
    merged_frames = sorted(live_frames + preview_frames, key=lambda x: x[0])
    effective = compute_stream_metrics(t_start, t_end, inputs, merged_frames)

    if resumes and ends:
        resume_ms = max(0.0, float(resumes[0][0] - ends[-1][0]))
        final_err_ms = abs(resumes[0][1] - end_target)
    else:
        resume_ms = 500.0
        final_err_ms = 0.0

    err_penalty = max(0.0, (final_err_ms - 6500.0) / 50.0)
    combined = 0.60 * effective["score"] + 0.40 * live["score"] + 0.10 * resume_ms + err_penalty

    return {
        "ok": True,
        "inputs": len(inputs),
        "live": live,
        "effective": effective,
        "resume_ms": round(resume_ms, 1),
        "final_err_ms": round(final_err_ms, 1),
        "combined_score": round(combined, 1),
    }


def run_drag(
    adb: AdbClient,
    layout: dict[str, int],
    uri: str,
    start_pos_ms: int,
    mode: str,
    direction: str,
) -> dict[str, Any]:
    for _ in range(2):
        res = run_drag_once(adb, layout, uri, start_pos_ms, mode, direction)
        if res is not None:
            return res
    return {
        "ok": False,
        "error": "No scrub events captured after retry",
        "live": {"score": 1500.0, "distinct": 0},
        "effective": {"score": 1500.0, "distinct": 0},
        "resume_ms": 1500.0,
        "final_err_ms": 15000.0,
        "combined_score": 1500.0,
    }


def _parse_mmss(label: str) -> int | None:
    m = re.match(r"^(\d{2}):(\d{2})$", label)
    if not m:
        return None
    return int(m.group(1)) * 60 + int(m.group(2))


def _dump_ui_times(adb: AdbClient) -> list[str]:
    proc = run_cmd(
        [adb.adb_bin, "-s", adb.serial, "shell", "uiautomator", "dump", "/sdcard/uidump.xml"],
        timeout=7,
        check=False,
    )
    if proc.returncode != 0:
        adb.shell("pkill -f uiautomator", timeout=4)
        return []
    xml_text = adb.shell("cat /sdcard/uidump.xml", timeout=5)
    try:
        root = ET.fromstring(xml_text)
    except ET.ParseError:
        return []
    return [
        text
        for node in root.iter("node")
        if (text := node.attrib.get("text", "")) and re.match(r"^\d{2}:\d{2}$", text)
    ]


def verify_double_tap(adb: AdbClient, layout: dict[str, int]) -> dict[str, Any]:
    """Verify exact paused double-tap chaining on 4K 6s-GOP video and zero error logs."""
    uri = VIDEOS[2][1]  # 4K-H264-150s (6s GOP)
    y = layout["gesture_y"]
    cx, rx, lx = layout["tap_center_x"], layout["tap_right_x"], layout["tap_left_x"]

    adb.shell("pkill -f uiautomator", timeout=4)
    adb.shell(f"am force-stop {PACKAGE_NAME}")
    time.sleep(0.4)
    adb.run("logcat", "-c")
    adb.shell(f"am start -W -a android.intent.action.VIEW -d {uri} -t video/mp4 {PLAYER_ACTIVITY}")
    time.sleep(2.4)

    # Pause cleanly via center double-tap, then single tap to show timestamp overlay.
    adb.shell(f"input tap {cx} {y}; input tap {cx} {y}", timeout=8)
    time.sleep(0.5)
    adb.shell(f"input tap {cx} {y}", timeout=6)
    time.sleep(0.4)
    t0_list = _dump_ui_times(adb)

    # 4 rapid right taps (+3x skip interval), then read paused timestamp.
    adb.shell(
        f"input tap {rx} {y}; input tap {rx} {y}; input tap {rx} {y}; input tap {rx} {y}",
        timeout=10,
    )
    time.sleep(0.8)
    t1_list = _dump_ui_times(adb)
    if not t1_list:
        adb.shell(f"input tap {cx} {y}", timeout=6)
        time.sleep(0.4)
        t1_list = _dump_ui_times(adb)

    # 2 rapid left taps (-1x skip interval), then read paused timestamp.
    adb.shell(f"input tap {lx} {y}; input tap {lx} {y}", timeout=8)
    time.sleep(0.8)
    t2_list = _dump_ui_times(adb)
    if not t2_list:
        adb.shell(f"input tap {cx} {y}", timeout=6)
        time.sleep(0.4)
        t2_list = _dump_ui_times(adb)

    errors = adb.run(
        "logcat",
        "-d",
        "-s",
        "JJExoPlayback:W",
        "ExoPlayerImplInternal:E",
        "AndroidRuntime:E",
        "MediaCodec:E",
    ).strip()
    adb.shell(f"am force-stop {PACKAGE_NAME}")

    s0 = _parse_mmss(t0_list[0]) if t0_list else None
    s1 = _parse_mmss(t1_list[0]) if t1_list else None
    s2 = _parse_mmss(t2_list[0]) if t2_list else None

    fwd_delta = (s1 - s0) if (s0 is not None and s1 is not None) else None
    bwd_delta = (s1 - s2) if (s1 is not None and s2 is not None) else None
    ratio_ok = (
        fwd_delta is not None
        and bwd_delta is not None
        and bwd_delta > 0
        and abs(fwd_delta - 3 * bwd_delta) <= 1
    )
    ok = ratio_ok and not errors
    return {
        "ok": ok,
        "t0": t0_list[0] if t0_list else None,
        "t1": t1_list[0] if t1_list else None,
        "t2": t2_list[0] if t2_list else None,
        "fwd_delta_s": fwd_delta,
        "bwd_delta_s": bwd_delta,
        "errors": errors,
    }


def evaluate_kpi_gate(summary: dict[str, Any]) -> list[str]:
    failures: list[str] = []
    if summary["SCRUB_SCORE"] > MAX_SCRUB_SCORE:
        failures.append(
            f"SCRUB_SCORE {summary['SCRUB_SCORE']} exceeds gate {MAX_SCRUB_SCORE}"
        )
    if summary["LIVE_SCORE"] > MAX_LIVE_SCORE:
        failures.append(f"LIVE_SCORE {summary['LIVE_SCORE']} exceeds gate {MAX_LIVE_SCORE}")
    for case in summary["cases"]:
        if not case.get("ok"):
            failures.append(f"{case['case']}: capture failed")
        elif case["live"].get("distinct", 0) < MIN_DISTINCT_FRAMES:
            failures.append(
                f"{case['case']}: live distinct frames {case['live']['distinct']} < {MIN_DISTINCT_FRAMES}"
            )
    dt = summary.get("double_tap")
    if dt is not None and not dt.get("ok"):
        failures.append(
            f"double-tap check failed (t0={dt.get('t0')}, t1={dt.get('t1')}, t2={dt.get('t2')}, errors={bool(dt.get('errors'))})"
        )
    return failures


def parse_args(argv: list[str]) -> argparse.Namespace:
    parser = argparse.ArgumentParser(
        description="Run JJ Player real-device live-scrubbing and double-tap KPI benchmarks."
    )
    parser.add_argument(
        "--serial",
        help="Target ADB device serial (defaults to JJ_BENCH_SERIAL or sole connected device).",
    )
    parser.add_argument(
        "--skip-build",
        action="store_true",
        help="Skip Gradle build and APK install; benchmark the already-installed debug APK.",
    )
    parser.add_argument(
        "--mode",
        choices=("all", "gesture", "seekbar"),
        default="all",
        help="Restrict scrub cases to gesture swipe, seekbar drag, or both (default: all).",
    )
    parser.add_argument(
        "--case",
        help="Run only cases whose name contains this substring (e.g. '4K-H264').",
    )
    parser.add_argument(
        "--verify-double-tap",
        action="store_true",
        help="Also run the paused 4K 6s-GOP exact double-tap chaining and error-log check.",
    )
    parser.add_argument(
        "--check-kpi",
        action="store_true",
        help="Exit with code 2 if any KPI regression gate fails.",
    )
    parser.add_argument(
        "--json",
        action="store_true",
        help="Print the full JSON summary to stdout after the table.",
    )
    parser.add_argument(
        "--output",
        type=Path,
        help="Write the JSON summary to the given file path.",
    )
    parser.add_argument(
        "--timeout",
        type=float,
        default=20.0,
        help="Default per-ADB-command timeout in seconds (default: 20).",
    )
    return parser.parse_args(argv)


def main(argv: list[str] | None = None) -> int:
    args = parse_args(sys.argv[1:] if argv is None else argv)
    adb_bin = resolve_adb()
    serial = resolve_device(adb_bin, args.serial)
    adb = AdbClient(adb_bin, serial, timeout=args.timeout)

    apk: Path | None = None
    if not args.skip_build:
        apk = build_apk(REPO_ROOT)

    modes = ("gesture", "seekbar") if args.mode == "all" else (args.mode,)
    planned: list[tuple[str, str, int, int, str, str]] = []
    for name, uri, dur_ms, start_pos in VIDEOS:
        for mode in modes:
            for direction in ("fwd", "bwd"):
                case_name = f"{name}/{mode}/{direction}"
                if args.case and args.case.lower() not in case_name.lower():
                    continue
                pos = start_pos if direction == "fwd" else dur_ms - 15_000
                planned.append((case_name, uri, dur_ms, pos, mode, direction))

    if not planned and not args.verify_double_tap:
        sys.stderr.write("No benchmark cases matched the provided filters.\n")
        return 1

    lock_fd = acquire_device_lock()
    results: list[dict[str, Any]] = []
    double_tap_result: dict[str, Any] | None = None
    try:
        model = adb.shell("getprop ro.product.model", timeout=6).strip() or "unknown"
        layout = detect_layout(adb)
        print(
            f"Target device: {serial} ({model}, {layout['width']}x{layout['height']})",
            flush=True,
        )
        required_uris = [uri for _, uri, _, _, _, _ in planned]
        if args.verify_double_tap:
            required_uris.append(VIDEOS[2][1])
        missing = verify_required_videos(adb, required_uris)
        if missing:
            sys.stderr.write(
                f"Missing required benchmark videos on {serial} ({model}):\n- "
                + "\n- ".join(missing)
                + "\nPush the standard test videos to /sdcard/Movies/ or pass --serial for a prepared device.\n"
            )
            return 1
        if apk is not None:
            install_apk(adb, apk)
            # Warm once after fresh install so ART class verification does not skew case #1.
            adb.shell("input keyevent KEYCODE_WAKEUP; wm dismiss-keyguard")
            adb.shell(
                f"am start -W -a android.intent.action.VIEW -d {VIDEOS[0][1]} -t video/mp4 "
                f"--ei position 15000 {PLAYER_ACTIVITY}"
            )
            time.sleep(2.0)
            adb.shell(f"am force-stop {PACKAGE_NAME}")

        adb.shell("input keyevent KEYCODE_WAKEUP; wm dismiss-keyguard")
        for case_name, uri, _dur_ms, pos, mode, direction in planned:
            r = run_drag(adb, layout, uri, pos, mode, direction)
            r["case"] = case_name
            results.append(r)
            eff = r["effective"]
            lv = r["live"]
            print(
                f"{case_name:28s} | effScore={eff['score']:6.1f} "
                f"(1st={eff.get('first_ms', 0):5.1f} lag={eff.get('visual_lag_ms', 0):5.1f} "
                f"gap={eff.get('med_gap_ms', 0):5.1f} frz={eff.get('max_freeze_ms', 0):5.1f} "
                f"n={eff.get('distinct', 0):2d}) "
                f"| liveScore={lv['score']:6.1f} (n={lv.get('distinct', 0):2d}) "
                f"| res={r['resume_ms']:5.1f}ms | comb={r['combined_score']:6.1f}",
                flush=True,
            )

        if args.verify_double_tap:
            double_tap_result = verify_double_tap(adb, layout)
            status = "PASS" if double_tap_result["ok"] else "FAIL"
            print(
                f"\nDOUBLE_TAP [{status}]: t0={double_tap_result['t0']} -> "
                f"t1={double_tap_result['t1']} (+{double_tap_result['fwd_delta_s']}s) -> "
                f"t2={double_tap_result['t2']} (-{double_tap_result['bwd_delta_s']}s) "
                f"| errors={'none' if not double_tap_result['errors'] else 'FOUND'}",
                flush=True,
            )

        adb.shell(f"am force-stop {PACKAGE_NAME}")
    finally:
        release_device_lock(lock_fd)

    if results:
        avg_combined = round(sum(r["combined_score"] for r in results) / len(results), 2)
        avg_eff = round(sum(r["effective"]["score"] for r in results) / len(results), 2)
        avg_live = round(sum(r["live"]["score"] for r in results) / len(results), 2)
    else:
        avg_combined = avg_eff = avg_live = 0.0

    summary: dict[str, Any] = {
        "device": serial,
        "SCRUB_SCORE": avg_combined,
        "EFF_SCORE": avg_eff,
        "LIVE_SCORE": avg_live,
        "cases": results,
    }
    if double_tap_result is not None:
        summary["double_tap"] = double_tap_result

    if results:
        print(f"\nSUMMARY: SCRUB_SCORE={avg_combined} EFF_SCORE={avg_eff} LIVE_SCORE={avg_live}")
    if args.output:
        args.output.parent.mkdir(parents=True, exist_ok=True)
        args.output.write_text(json.dumps(summary, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
    if args.json:
        print(json.dumps(summary, ensure_ascii=False))

    if args.check_kpi:
        failures = evaluate_kpi_gate(summary)
        if failures:
            sys.stderr.write("KPI GATE FAILED:\n- " + "\n- ".join(failures) + "\n")
            return 2
        print("KPI GATE PASSED.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
