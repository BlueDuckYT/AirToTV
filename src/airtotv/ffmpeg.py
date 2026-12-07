"""Locating FFmpeg, probing what it can do, and building the capture command."""

from __future__ import annotations

import glob
import logging
import os
import re
import shutil
import subprocess
import sys
from dataclasses import dataclass
from functools import lru_cache

from airtotv.config import StreamSettings, bitrate_to_bits

log = logging.getLogger(__name__)

# Our name -> FFmpeg encoder name, in auto-detection order (hardware first).
ENCODER_NAMES = {
    "nvenc": "h264_nvenc",
    "qsv": "h264_qsv",
    "amf": "h264_amf",
    "x264": "libx264",
}

_CREATE_NO_WINDOW = getattr(subprocess, "CREATE_NO_WINDOW", 0)


class FFmpegError(RuntimeError):
    pass


@dataclass(frozen=True)
class AudioFormat:
    """Raw PCM fed to FFmpeg on stdin: signed 16-bit little-endian, interleaved."""

    sample_rate: int
    channels: int

    @property
    def bytes_per_frame(self) -> int:
        return 2 * self.channels


def find_ffmpeg(explicit: str | None = None) -> str:
    candidates: list[str] = []
    if explicit:
        candidates.append(explicit)
    if os.environ.get("AIRTOTV_FFMPEG"):
        candidates.append(os.environ["AIRTOTV_FFMPEG"])
    if getattr(sys, "frozen", False):
        # The installed app ships its own FFmpeg in {app}\ffmpeg, next to AirToTV.exe.
        candidates.append(os.path.join(os.path.dirname(sys.executable), "ffmpeg", "ffmpeg.exe"))
    found = shutil.which("ffmpeg")
    if found:
        candidates.append(found)
    local = os.environ.get("LOCALAPPDATA")
    if local:
        # winget puts a link here, but shells opened before the install don't see it on PATH.
        candidates.append(os.path.join(local, "Microsoft", "WinGet", "Links", "ffmpeg.exe"))
        candidates.extend(
            sorted(
                glob.glob(
                    os.path.join(local, "Microsoft", "WinGet", "Packages", "Gyan.FFmpeg*", "*", "bin", "ffmpeg.exe")
                ),
                reverse=True,
            )
        )
    for candidate in candidates:
        if candidate and os.path.isfile(candidate):
            return candidate
    raise FFmpegError(
        "FFmpeg was not found. Install it with `winget install Gyan.FFmpeg`, "
        "or point AIRTOTV_FFMPEG / --ffmpeg at ffmpeg.exe."
    )


def _run(ffmpeg: str, args: list[str], timeout: float = 20) -> subprocess.CompletedProcess:
    return subprocess.run(
        [ffmpeg, "-hide_banner", *args],
        capture_output=True,
        text=True,
        timeout=timeout,
        creationflags=_CREATE_NO_WINDOW,
    )


@lru_cache(maxsize=None)
def has_filter(ffmpeg: str, name: str) -> bool:
    result = _run(ffmpeg, ["-filters"])
    return any(len(parts) > 1 and parts[1] == name for parts in (line.split() for line in result.stdout.splitlines()))


@lru_cache(maxsize=None)
def encoder_works(ffmpeg: str, encoder: str) -> bool:
    """Actually encode a few frames: an encoder can be compiled in but have no GPU behind it.

    Uses the same options as streaming, so an option the driver or build doesn't support
    fails here and auto-detection moves on to the next encoder.
    """
    ffmpeg_name = ENCODER_NAMES[encoder]
    try:
        result = _run(
            ffmpeg,
            [
                "-loglevel", "error",
                "-f", "lavfi", "-i", "color=c=black:s=1280x720:r=30",
                "-frames:v", "5",
                "-vf", "format=yuv420p" if encoder == "x264" else "format=nv12",
                *encoder_args(encoder, "4M"),
                "-f", "null", "-",
            ],
        )
    except subprocess.TimeoutExpired:
        return False
    if result.returncode != 0:
        log.debug("encoder %s failed probe: %s", ffmpeg_name, result.stderr.strip())
    return result.returncode == 0


def pick_encoder(ffmpeg: str, requested: str) -> str:
    if requested != "auto":
        if not encoder_works(ffmpeg, requested):
            raise FFmpegError(f"The {requested} encoder ({ENCODER_NAMES[requested]}) does not work on this machine.")
        return requested
    for encoder in ENCODER_NAMES:
        if encoder_works(ffmpeg, encoder):
            return encoder
    raise FFmpegError("No working H.264 encoder found in this FFmpeg build.")


def pick_capture(ffmpeg: str, requested: str) -> str:
    if requested == "gdigrab":
        return "gdigrab"
    if has_filter(ffmpeg, "ddagrab"):
        return "ddagrab"
    if requested == "ddagrab":
        raise FFmpegError("This FFmpeg build has no ddagrab filter (needs FFmpeg 6.0+ with D3D11).")
    return "gdigrab"


def encoder_args(encoder: str, bitrate: str) -> list[str]:
    bits = bitrate_to_bits(bitrate)
    rate, buf = str(bits), str(bits * 2)
    common = ["-b:v", rate, "-maxrate", rate, "-bufsize", buf, "-profile:v", "high", "-bf", "0"]
    if encoder == "nvenc":
        return ["-c:v", "h264_nvenc", "-preset", "p4", "-tune", "ll", "-rc", "cbr", "-forced-idr", "1", *common]
    if encoder == "qsv":
        return ["-c:v", "h264_qsv", "-preset", "veryfast", *common]
    if encoder == "amf":
        return ["-c:v", "h264_amf", "-usage", "lowlatency", "-quality", "speed", "-rc", "cbr", *common]
    if encoder == "x264":
        return [
            "-c:v", "libx264", "-preset", "veryfast", "-tune", "zerolatency",
            "-sc_threshold", "0", "-level:v", "4.2", *common,
        ]
    raise ValueError(f"unknown encoder {encoder}")


def build_command(
    ffmpeg: str,
    settings: StreamSettings,
    encoder: str,
    capture: str,
    audio: AudioFormat | None,
    upload_base: str,
    loglevel: str = "warning",
    progress: bool = False,
) -> list[str]:
    """Build the FFmpeg command line.

    upload_base is where FFmpeg PUTs the HLS playlist and segments, for example
    http://127.0.0.1:7890/live. Uploading to our own server (instead of writing files)
    avoids Windows file-locking races between FFmpeg and the web server.
    """
    s = settings
    cmd = [ffmpeg, "-hide_banner", "-loglevel", loglevel, "-nostdin"]
    if progress:
        # key=value stats once a second on stdout (fps, dropped frames, speed...).
        cmd += ["-progress", "pipe:1", "-stats_period", "1"]

    if capture == "ddagrab":
        source = f"ddagrab=output_idx={s.monitor}:framerate={s.fps}:draw_mouse=1,hwdownload,format=bgra"
        cmd += ["-f", "lavfi", "-i", source]
    else:
        cmd += ["-f", "gdigrab", "-framerate", str(s.fps), "-draw_mouse", "1", "-i", "desktop"]

    if audio:
        if s.audio_offset_ms:
            cmd += ["-itsoffset", f"{s.audio_offset_ms / 1000:.3f}"]
        cmd += ["-f", "s16le", "-ar", str(audio.sample_rate), "-ac", str(audio.channels), "-i", "pipe:0"]

    cmd += ["-map", "0:v:0"]
    if audio:
        cmd += ["-map", "1:a:0"]

    pix_fmt = "yuv420p" if encoder == "x264" else "nv12"
    w, h = s.width, s.height
    cmd += [
        "-vf",
        f"scale={w}:{h}:force_original_aspect_ratio=decrease:flags=bicubic,"
        f"pad={w}:{h}:(ow-iw)/2:(oh-ih)/2,setsar=1,format={pix_fmt}",
        "-r", str(s.fps),
    ]

    gop = s.fps * s.segment_seconds
    cmd += encoder_args(encoder, s.video_bitrate)
    cmd += ["-g", str(gop), "-keyint_min", str(gop), "-force_key_frames", f"expr:gte(t,n_forced*{s.segment_seconds})"]

    if audio:
        if s.audio_volume != 100:
            cmd += ["-af", f"volume={s.audio_volume / 100:.2f}"]
        cmd += ["-c:a", "aac", "-b:a", s.audio_bitrate, "-ar", "48000", "-ac", "2"]

    cmd += [
        "-f", "hls",
        "-hls_time", str(s.segment_seconds),
        "-hls_list_size", str(s.playlist_size),
        "-hls_flags", "delete_segments+independent_segments",
        "-method", "PUT",
        "-hls_segment_filename", f"{upload_base}/seg%06d.ts",
        f"{upload_base}/index.m3u8",
    ]
    return cmd


@dataclass
class Monitor:
    index: int
    width: int
    height: int
    thumbnail_png: bytes


def probe_monitors(ffmpeg: str, limit: int = 8, thumb_width: int = 480) -> list[Monitor]:
    """Grab one frame from each monitor, in the order ddagrab numbers them."""
    monitors: list[Monitor] = []
    for idx in range(limit):
        try:
            result = subprocess.run(
                [
                    ffmpeg, "-hide_banner", "-loglevel", "info",
                    "-f", "lavfi", "-i", f"ddagrab=output_idx={idx}:framerate=10,hwdownload,format=bgra",
                    "-frames:v", "1", "-vf", f"scale={thumb_width}:-2",
                    "-f", "image2pipe", "-c:v", "png", "pipe:1",
                ],
                capture_output=True,
                timeout=15,
                creationflags=_CREATE_NO_WINDOW,
            )
        except subprocess.TimeoutExpired:
            break
        if result.returncode != 0 or not result.stdout:
            break
        size = re.search(rb"bgra, (\d+)x(\d+)", result.stderr)
        width, height = (int(size.group(1)), int(size.group(2))) if size else (0, 0)
        monitors.append(Monitor(idx, width, height, result.stdout))
    return monitors
