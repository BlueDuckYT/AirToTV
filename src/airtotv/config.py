"""Settings shared by the capture pipeline and the CLI."""

from __future__ import annotations

import re
from dataclasses import dataclass

DEFAULT_PORT = 7890

ENCODERS = ("auto", "nvenc", "qsv", "amf", "x264")


@dataclass
class StreamSettings:
    # Monitors are numbered across every graphics card: the first card's, then the next card's...
    monitor: int = 0
    # Where that monitor is for ddagrab: (graphics adapter, output on that adapter).
    # None: the capture pipeline looks it up before it starts.
    monitor_location: tuple[int, int] | None = None
    fps: int = 30
    width: int = 1920
    height: int = 1080
    video_bitrate: str = "8M"
    audio_bitrate: str = "160k"
    encoder: str = "auto"
    capture: str = "auto"  # auto | ddagrab | gdigrab
    audio: bool = True
    audio_device: str | None = None
    audio_offset_ms: int = 0
    # Percent of the captured level sent to the TV. Loopback audio is captured before
    # Windows' volume slider, so at 100 it plays on the TV at full strength.
    audio_volume: int = 100
    segment_seconds: int = 1
    playlist_size: int = 6
    # How far behind the live edge the Apple TV starts playing, in seconds.
    start_offset: float = 2.0
    port: int = DEFAULT_PORT

    def validate(self) -> None:
        if self.fps < 1 or self.fps > 120:
            raise ValueError("fps must be between 1 and 120")
        if self.width < 160 or self.height < 120:
            raise ValueError("resolution is too small")
        if self.width % 2 or self.height % 2:
            raise ValueError("width and height must be even numbers")
        if self.encoder not in ENCODERS:
            raise ValueError(f"encoder must be one of {', '.join(ENCODERS)}")
        if self.capture not in ("auto", "ddagrab", "gdigrab"):
            raise ValueError("capture must be auto, ddagrab or gdigrab")
        if not 0 <= self.audio_volume <= 100:
            raise ValueError("audio volume must be between 0 and 100 percent")
        if self.segment_seconds < 1:
            raise ValueError("segment length must be at least 1 second")
        if self.playlist_size < 3:
            raise ValueError("playlist size must be at least 3 segments")
        if not re.fullmatch(r"\d+(\.\d+)?[kKmM]?", self.video_bitrate):
            raise ValueError("video bitrate must look like 8M or 6000k")
        if not re.fullmatch(r"\d+(\.\d+)?[kKmM]?", self.audio_bitrate):
            raise ValueError("audio bitrate must look like 160k")


def parse_resolution(text: str) -> tuple[int, int]:
    match = re.fullmatch(r"\s*(\d+)\s*[xX:]\s*(\d+)\s*", text)
    if not match:
        raise ValueError(f"resolution must look like 1920x1080, got {text!r}")
    return int(match.group(1)), int(match.group(2))


def bitrate_to_bits(text: str) -> int:
    """Convert '8M' / '6000k' / '128000' to bits per second."""
    text = text.strip()
    scale = 1
    if text[-1] in "kK":
        scale, text = 1_000, text[:-1]
    elif text[-1] in "mM":
        scale, text = 1_000_000, text[:-1]
    return int(float(text) * scale)
