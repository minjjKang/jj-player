"""Offline AV1 dependency-pruning experiment for local constant-frame-rate MP4.

Pass an exact sync point and a later absolute seek target, in seconds. The
experiment starts at that sync point and compares decoded pixels and PTS from
the frame covering the target through the end of the comparison window.
Requires FFmpeg with trace_headers, noise, an AV1 decoder and framehash.
"""

import argparse
from dataclasses import dataclass, field
from fractions import Fraction
from pathlib import Path
import re
import subprocess
import tempfile


@dataclass
class Packet:
    pts: int
    pictures: list[dict[str, int]] = field(default_factory=list)


def parse_trace(trace):
    packets = []
    for line in trace.splitlines():
        if "trace_headers @" not in line:
            continue
        packet = re.search(r"Packet: .*?pts (-?\d+),", line)
        if packet:
            packets.append(Packet(int(packet[1])))
            continue
        entry = re.search(r"\] \d+\s+(\S+)\s+[01]+ = (\d+)$", line)
        if not entry:
            continue
        name, value = entry[1], int(entry[2])
        # Keep this small proof restricted to single-layer, explicit-index
        # streams without metadata OBUs, frame-ID invalidation or switches.
        if ((name == "obu_type" and value not in {1, 2, 3, 4, 6}) or
                (name in {"frame_id_numbers_present_flag", "obu_extension_flag",
                          "frame_refs_short_signaling", "reduced_still_picture_header"} and value)):
            raise ValueError(f"Unsupported AV1 header {name}={value}")
        if name == "obu_type" and value == 1 and len(packets) > 1:
            raise ValueError("Sequence changes inside the preroll window")
        if not packets:
            continue
        pictures = packets[-1].pictures
        if name == "show_existing_frame":
            pictures.append({})
        if pictures:
            pictures[-1][name] = value
    if not packets or not all(p.pictures for p in packets):
        raise ValueError("Expected picture headers in every packet")
    return packets


def prune(packets):
    # Each slot points to the last packet that wrote it. Preserve the entire
    # slot state at the boundary, even slots the target frame never reads.
    slots = [None] * 8
    key_slots = [False] * 8
    dependencies = []
    for index, packet in enumerate(packets):
        reads = set()
        for picture in packet.pictures:
            if picture["show_existing_frame"]:
                refs = [picture["frame_to_show_map_idx"]]
                if key_slots[refs[0]]:
                    raise ValueError("Showing an existing keyframe can refresh all reference slots")
                refresh = 0
            elif index == 0 and picture["frame_type"] == 0 and picture["show_frame"]:
                refs = []
                refresh = 255
            elif picture["frame_type"] == 1:
                refs = [picture[f"ref_frame_idx[{i}]"] for i in range(7)]
                refresh = picture["refresh_frame_flags"]
            else:
                raise ValueError("Expected one shown keyframe followed by inter frames")
            for slot in refs:
                if slots[slot] is None:
                    raise ValueError("Uninitialized reference slot")
                if slots[slot] != index:
                    reads.add(slots[slot])
            for slot in range(8):
                if refresh & (1 << slot):
                    slots[slot] = index
                    key_slots[slot] = picture["frame_type"] == 0
        dependencies.append(reads)

    keep = {0, *slots}
    for index in reversed(range(len(packets))):
        if index in keep:
            keep.update(dependencies[index])
    return [i for i in range(len(packets)) if i not in keep]


def hashes(output):
    timebase = Fraction(re.search(r"#tb 0: (\d+/\d+)", output)[1])
    rows = []
    for line in output.splitlines():
        if line.startswith("0,"):
            _, _, pts, _, size, digest = line.split(",")
            rows.append((int(pts) * timebase, int(size), digest.strip()))
    return rows


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("ffmpeg")
    parser.add_argument("media", type=Path)
    parser.add_argument("sync", type=Fraction)
    parser.add_argument("target", type=Fraction)
    parser.add_argument("--window", type=int, default=10)
    args = parser.parse_args()
    offset = args.target - args.sync
    if args.sync < 0 or offset <= 0 or args.window < 1 or not args.media.is_file():
        parser.error("Expected a local file, 0 <= sync < target and a positive window")

    def run(*options, verbose=False):
        return subprocess.run(
            [args.ffmpeg, "-nostdin", "-hide_banner", "-v", "info" if verbose else "error", *options],
            capture_output=True, text=True, errors="replace", check=True,
        )

    with tempfile.TemporaryDirectory() as tmp:
        original = str(Path(tmp) / "original.mp4")
        reduced = str(Path(tmp) / "reduced.mp4")
        run("-ss", str(float(args.sync)), "-i", str(args.media), "-t", str(float(offset + args.window)),
            "-map", "0:v:0", "-c", "copy", original)
        packet_log = run("-i", original, "-map", "0:v:0", "-c", "copy", "-f", "framehash", "-").stdout
        if "#codec_id 0: av1" not in packet_log:
            raise ValueError("Expected AV1 video")
        rows = hashes(packet_log)
        if len(rows) < 2 or rows[0][0] != 0:
            raise ValueError("Segment must start on the requested sync frame")
        # An input-side seek can silently round down to an earlier keyframe.
        # Verify the first retained packet against the original container PTS.
        source_log = run("-i", str(args.media), "-map", "0:v:0", "-t", str(float(args.sync + 1)),
                         "-c", "copy", "-f", "framehash", "-").stdout
        if (args.sync, *rows[0][1:]) not in hashes(source_log):
            raise ValueError("First packet does not match the source packet at the requested sync PTS")
        step = rows[1][0] - rows[0][0]
        if step <= 0 or any(row[0] != i * step for i, row in enumerate(rows)):
            raise ValueError("Experiment requires ordered, constant-rate display packets")
        landing = (offset // step) * step
        prefix = sum(row[0] < landing for row in rows)
        if not 0 < prefix < len(rows):
            raise ValueError("Seek outside segment")
        trace = run("-i", original, "-map", "0:v:0", "-c", "copy", "-frames:v", str(prefix),
                    "-bsf:v", "trace_headers", "-f", "null", "-", verbose=True)
        packets = parse_trace(trace.stderr)
        if len(packets) != prefix:
            raise ValueError("Packet trace length differs from demux result")
        drop = prune(packets)
        # FFmpeg's noise filter can discard specified packet numbers without
        # modifying the bytes in surviving packets.
        expression = "+".join(f"eq(n,{i})" for i in drop) or "0"
        run("-i", original, "-map", "0:v:0", "-c", "copy", "-bsf:v",
            f"noise=drop='{expression}'", reduced)

        def decode(path):
            result = run("-xerror", "-err_detect", "explode", "-i", path, "-map", "0:v:0",
                         "-fps_mode", "passthrough", "-f", "framehash", "-")
            return [row for row in hashes(result.stdout) if row[0] >= landing]

        reference = decode(original)
        actual = decode(reduced)
        if not reference or reference[0][0] != landing or actual != reference:
            raise ValueError("Decoded target or subsequent frames differ in PTS, size or SHA-256")
        coded = [sum(not pic["show_existing_frame"] for pic in pkt.pictures) for pkt in packets]
        print(f"Pruned {len(drop)}/{prefix} preroll packets and "
              f"{sum(coded[i] for i in drop)}/{sum(coded)} coded pictures. "
              f"Matched {len(reference)} decoded frames from {float(args.sync + landing):.6f}s.")


if __name__ == "__main__":
    main()
