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

    pix_fmt = "yuv420p" if encoder == "x264" else "nv12"
    w, h = s.width, s.height
    fit = (
        f"scale={w}:{h}:force_original_aspect_ratio=decrease:flags=bicubic,"
        f"pad={w}:{h}:(ow-iw)/2:(oh-ih)/2,setsar=1,format={pix_fmt}"
    )

    if capture == "ddagrab":
        # ddagrab only sees the monitors of the graphics card it runs on, so it gets the
        # monitor's own card. It has to be a -filter_complex graph: a lavfi input ignores
        # -filter_hw_device, and the fitting filters then join the same graph.
        adapter, output = s.monitor_location or (0, s.monitor)
        # FFmpeg also hands a lone D3D11 device to the encoder, and NVENC or AMF refuse one on
        # the other card (the capture card isn't always the encoding card). With two devices of
        # a kind it hands over neither, so the encoder opens its own as it does without ddagrab.
        cmd += ["-init_hw_device", f"d3d11va=spare:{adapter}"]
        cmd += _ddagrab_args(adapter, output, s.fps, fit, draw_mouse=True)
        video, audio_input = "[v]", 0
    else:
        cmd += ["-f", "gdigrab", "-framerate", str(s.fps), "-draw_mouse", "1", "-i", "desktop"]
        video, audio_input = "0:v:0", 1

    if audio:
        if s.audio_offset_ms:
            cmd += ["-itsoffset", f"{s.audio_offset_ms / 1000:.3f}"]
        cmd += ["-f", "s16le", "-ar", str(audio.sample_rate), "-ac", str(audio.channels), "-i", "pipe:0"]

    cmd += ["-map", video]
    if audio:
        cmd += ["-map", f"{audio_input}:a:0"]

    if capture != "ddagrab":
        cmd += ["-vf", fit]
    cmd += ["-r", str(s.fps)]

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


def _ddagrab_args(adapter: int, output: int, fps: int, filters: str, draw_mouse: bool) -> list[str]:
    """Capture one monitor with ddagrab, on the graphics adapter it is connected to."""
    graph = (
        f"ddagrab=output_idx={output}:framerate={fps}:draw_mouse={int(draw_mouse)},"
        f"hwdownload,format=bgra,{filters}[v]"
    )
    return ["-init_hw_device", f"d3d11va=dda:{adapter}", "-filter_hw_device", "dda", "-filter_complex", graph]


@dataclass
class Monitor:
    index: int  # the number shown to the user, counted across every graphics card
    width: int
    height: int
    thumbnail_png: bytes
    adapter: int = 0  # the graphics card (DXGI adapter) the monitor is connected to
    output: int = 0  # the monitor's number on that card

    @property
    def location(self) -> tuple[int, int]:
        return self.adapter, self.output


@dataclass(frozen=True)
class GrabResult:
    adapter_found: bool  # FFmpeg found a graphics card with that number
    ok: bool  # and captured a frame from the monitor
    width: int = 0
    height: int = 0


def parse_grab(returncode: int, stdout: bytes, stderr: bytes) -> GrabResult:
    """Read what one probing run of FFmpeg (at -loglevel verbose) found.

    Asked for a graphics card that doesn't exist, FFmpeg quietly uses the default one, so
    a card is only real when FFmpeg says which device it is using.
    """
    found = b"Using device" in stderr
    size = re.search(rb"Opened dxgi output \d+ with dimensions (\d+)x(\d+)", stderr)
    width, height = (int(size.group(1)), int(size.group(2))) if size else (0, 0)
    return GrabResult(found, found and returncode == 0 and bool(stdout), width, height)


MAX_ADAPTERS = 8


def probe_monitors(ffmpeg: str, limit: int = 8, thumb_width: int = 480, stop_after: int | None = None) -> list[Monitor]:
    """Grab one frame from each monitor of each graphics card.

    A PC with two cards (say an NVIDIA card and the processor's own graphics) can have
    monitors on both, and ddagrab only sees the card it runs on. Cards are tried in DXGI
    order, so the first card's monitors keep the numbers ddagrab gives them.
    stop_after: stop once the monitor with this number is found.
    """
    monitors: list[Monitor] = []
    for adapter in range(MAX_ADAPTERS):
        for output in range(limit):
            cmd = [
                ffmpeg, "-hide_banner", "-loglevel", "verbose",
                *_ddagrab_args(adapter, output, 10, f"scale={thumb_width}:-2", draw_mouse=True),
                "-map", "[v]", "-frames:v", "1", "-f", "image2pipe", "-c:v", "png", "pipe:1",
            ]
            try:
                result = subprocess.run(cmd, capture_output=True, timeout=15, creationflags=_CREATE_NO_WINDOW)
            except subprocess.TimeoutExpired:
                break
            grab = parse_grab(result.returncode, result.stdout, result.stderr)
            if not grab.adapter_found:
                if output == 0 and b"Device creation failed" not in result.stderr:
                    return monitors  # no card with this number: none after it either
                break  # a card that can't capture (such as Microsoft's software renderer)
            if not grab.ok:
                break  # no more monitors on this card
            monitors.append(Monitor(len(monitors), grab.width, grab.height, result.stdout, adapter, output))
            if stop_after is not None and len(monitors) > stop_after:
                return monitors
    return monitors


def locate_monitor(ffmpeg: str, index: int) -> tuple[int, int]:
    """(graphics adapter, output) of the monitor with this number."""
    monitors = probe_monitors(ffmpeg, thumb_width=64, stop_after=index)
    if index >= len(monitors):
        found = f"{len(monitors)} monitor{'s' if len(monitors) != 1 else ''}"
        raise FFmpegError(f"Monitor {index} not found: screen capture sees {found} (numbered from 0).")
    return monitors[index].location
