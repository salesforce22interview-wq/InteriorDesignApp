#!/usr/bin/env python3
"""Join the emulator screen recordings and burn in the walkthrough captions.

Inputs (all in the output folder):
  segments.txt   one line per recording segment: "<index> <start epoch ms>"
  seg<N>.mp4     screen recordings pulled from the emulator
  timeline.tsv   one line per caption: "<epoch ms>\t<caption>"

Output:
  walkthrough.mp4 with captions burned in (subtitles.srt is kept for reference)
"""
import subprocess
import sys
from pathlib import Path


def probe_duration(path: Path) -> float:
    out = subprocess.check_output(
        ["ffprobe", "-v", "error", "-show_entries", "format=duration", "-of", "csv=p=0", str(path)]
    )
    return float(out.decode().strip())


def load_segments(out: Path):
    segments = []  # (start_ms, file, duration_s)
    for line in (out / "segments.txt").read_text().splitlines():
        parts = line.split()
        if len(parts) != 2:
            continue
        index, start = parts
        path = out / f"seg{index}.mp4"
        if not path.exists() or path.stat().st_size == 0:
            continue
        try:
            segments.append((int(start), path, probe_duration(path)))
        except (subprocess.CalledProcessError, ValueError):
            print(f"skipping unreadable segment {path.name}")
    return segments


def load_captions(out: Path):
    captions = []  # (epoch ms, text)
    timeline = out / "timeline.tsv"
    if not timeline.exists():
        return captions
    for line in timeline.read_text().splitlines():
        if "\t" not in line:
            continue
        ts, text = line.split("\t", 1)
        captions.append((int(ts), text.strip()))
    return captions


def to_video_seconds(ms: int, segments) -> float:
    """Map a wall-clock time to a position in the concatenated video."""
    offset = 0.0
    for i, (start, _, duration) in enumerate(segments):
        next_start = segments[i + 1][0] if i + 1 < len(segments) else float("inf")
        if ms < next_start:
            return offset + min(max(0.0, (ms - start) / 1000.0), duration)
        offset += duration
    return offset


def srt_time(seconds: float) -> str:
    total_ms = int(round(seconds * 1000))
    h, rem = divmod(total_ms, 3_600_000)
    m, rem = divmod(rem, 60_000)
    s, ms = divmod(rem, 1000)
    return f"{h:02d}:{m:02d}:{s:02d},{ms:03d}"


def main(out_dir: str) -> None:
    out = Path(out_dir)
    segments = load_segments(out)
    captions = load_captions(out)
    if not segments:
        sys.exit("no screen recordings found")

    # Concatenate the segments (same encoder settings, so stream copy works).
    (out / "concat.txt").write_text("".join(f"file '{p.name}'\n" for _, p, _ in segments))
    subprocess.run(
        ["ffmpeg", "-y", "-loglevel", "error", "-f", "concat", "-safe", "0", "-i", "concat.txt",
         "-c", "copy", "recording.mp4"],
        cwd=out, check=True,
    )

    total = sum(duration for _, _, duration in segments)
    times = [to_video_seconds(ms, segments) for ms, _ in captions]
    cues = []
    for i, (_, text) in enumerate(captions):
        start = times[i]
        end = times[i + 1] if i + 1 < len(captions) else total
        end = min(end, start + 6.0)  # a caption stays on screen at most 6 s
        if end - start >= 0.5:
            cues.append((start, end, text))

    srt = "".join(
        f"{n}\n{srt_time(start)} --> {srt_time(end)}\n{text}\n\n"
        for n, (start, end, text) in enumerate(cues, start=1)
    )
    (out / "subtitles.srt").write_text(srt)

    subprocess.run(
        ["ffmpeg", "-y", "-loglevel", "error", "-i", "recording.mp4",
         "-vf", "subtitles=subtitles.srt:force_style='FontSize=20,Alignment=2,BorderStyle=4,"
                "BackColour=&H99000000,Outline=0,MarginV=90'",
         "-c:v", "libx264", "-preset", "veryfast", "-crf", "23", "-pix_fmt", "yuv420p",
         "-movflags", "+faststart", "walkthrough.mp4"],
        cwd=out, check=True,
    )
    print(f"built {out / 'walkthrough.mp4'} with {len(cues)} captions from {len(segments)} segments")


if __name__ == "__main__":
    main(sys.argv[1] if len(sys.argv) > 1 else "out")
