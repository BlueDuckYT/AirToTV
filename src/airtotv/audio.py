"""System audio capture (WASAPI loopback) and real-time pacing into FFmpeg.

WASAPI loopback only delivers data while something is playing. FFmpeg needs a steady
audio stream to keep sound in step with the picture, so a writer thread feeds FFmpeg at
exactly real-time speed and fills any gaps with silence.
"""

from __future__ import annotations

import logging
import threading
import time
from dataclasses import dataclass
from typing import Callable

from airtotv.ffmpeg import AudioFormat

log = logging.getLogger(__name__)


class AudioError(RuntimeError):
    pass


class AudioPacer:
    """Jitter buffer between the capture callback and the real-time writer.

    Starts playing out only once `target_ms` of audio is buffered, pads with silence on
    underrun, and drops the oldest audio if the buffer grows past `max_ms` (clock drift).
    """

    def __init__(self, fmt: AudioFormat, target_ms: int = 40, max_ms: int = 250):
        self.fmt = fmt
        self._lock = threading.Lock()
        self._buf = bytearray()
        self._primed = False
        self.target_bytes = self._ms_to_bytes(target_ms)
        self.max_bytes = self._ms_to_bytes(max_ms)
        self.underruns = 0
        self.dropped_bytes = 0

    def _ms_to_bytes(self, ms: int) -> int:
        return self.fmt.sample_rate * ms // 1000 * self.fmt.bytes_per_frame

    def feed(self, data: bytes) -> None:
        with self._lock:
            self._buf += data
            if len(self._buf) > self.max_bytes:
                # Keep target_bytes, dropping whole frames from the front.
                excess = len(self._buf) - self.target_bytes
                excess -= excess % self.fmt.bytes_per_frame
                del self._buf[:excess]
                self.dropped_bytes += excess

    def take(self, nbytes: int) -> bytes:
        with self._lock:
            if not self._primed:
                if len(self._buf) < self.target_bytes:
                    return bytes(nbytes)
                self._primed = True
            chunk = bytes(self._buf[:nbytes])
            del self._buf[:nbytes]
            if len(chunk) < nbytes:
                self._primed = False
                if chunk:
                    self.underruns += 1
                chunk += bytes(nbytes - len(chunk))
            return chunk

    @property
    def buffered_bytes(self) -> int:
        with self._lock:
            return len(self._buf)


class RealtimeWriter:
    """Pull from an AudioPacer and push to `sink` at the audio's own sample rate."""

    def __init__(
        self,
        pacer: AudioPacer,
        sink: Callable[[bytes], None],
        clock: Callable[[], float] = time.monotonic,
        sleep: Callable[[float], None] = time.sleep,
        chunk_ms: int = 10,
    ):
        self.pacer = pacer
        self.sink = sink
        self.clock = clock
        self.sleep = sleep
        self.chunk_frames = max(1, pacer.fmt.sample_rate * chunk_ms // 1000)
        self._stop = threading.Event()
        self._thread: threading.Thread | None = None
        self.error: BaseException | None = None
        self._start: float | None = None
        self.frames_written = 0

    def step(self) -> bool:
        """Write whatever is due. Returns True if anything was written."""
        now = self.clock()
        if self._start is None:
            self._start = now
        due = int((now - self._start) * self.pacer.fmt.sample_rate) + self.chunk_frames
        n = due - self.frames_written
        if n < self.chunk_frames:
            return False
        self.sink(self.pacer.take(n * self.pacer.fmt.bytes_per_frame))
        self.frames_written += n
        return True

    def _run(self) -> None:
        try:
            while not self._stop.is_set():
                if not self.step():
                    self.sleep(0.003)
        except (BrokenPipeError, OSError, ValueError) as exc:
            if not self._stop.is_set():
                self.error = exc
                log.debug("audio writer stopped: %s", exc)

    def start(self) -> None:
        self._thread = threading.Thread(target=self._run, name="audio-writer", daemon=True)
        self._thread.start()

    def stop(self) -> None:
        self._stop.set()
        if self._thread:
            self._thread.join(timeout=2)


@dataclass
class LoopbackDevice:
    index: int
    name: str
    sample_rate: int
    channels: int
    is_default: bool


def _pyaudio():
    try:
        import pyaudiowpatch  # type: ignore
    except ImportError as exc:  # pragma: no cover - depends on platform
        raise AudioError(
            "System audio capture needs PyAudioWPatch (Windows only): pip install PyAudioWPatch"
        ) from exc
    return pyaudiowpatch


def list_loopback_devices() -> list[LoopbackDevice]:
    pyaudio = _pyaudio()
    pa = pyaudio.PyAudio()
    try:
        try:
            wasapi = pa.get_host_api_info_by_type(pyaudio.paWASAPI)
        except OSError as exc:
            raise AudioError("WASAPI is not available on this system.") from exc
        default_out = pa.get_device_info_by_index(wasapi["defaultOutputDevice"])
        devices = []
        for info in pa.get_loopback_device_info_generator():
            devices.append(
                LoopbackDevice(
                    index=int(info["index"]),
                    name=str(info["name"]),
                    sample_rate=int(info["defaultSampleRate"]),
                    channels=int(info["maxInputChannels"]),
                    is_default=default_out["name"] in info["name"],
                )
            )
        return devices
    finally:
        pa.terminate()


def choose_device(devices: list[LoopbackDevice], wanted: str | None) -> LoopbackDevice:
    if not devices:
        raise AudioError("No audio output devices to capture from.")
    if wanted:
        needle = wanted.lower()
        for dev in devices:
            if needle in dev.name.lower():
                return dev
        names = "\n  ".join(d.name for d in devices)
        raise AudioError(f"No output device matches {wanted!r}. Available:\n  {names}")
    for dev in devices:
        if dev.is_default:
            return dev
    return devices[0]


class LoopbackCapture:
    """Capture what the speakers are playing, feeding it to an AudioPacer."""

    def __init__(self, device_name: str | None = None):
        self.device = choose_device(list_loopback_devices(), device_name)
        self.format = AudioFormat(self.device.sample_rate, self.device.channels)
        self.pacer = AudioPacer(self.format)
        self._pa = None
        self._stream = None

    def start(self) -> None:
        pyaudio = _pyaudio()
        self._pa = pyaudio.PyAudio()

        def callback(in_data, frame_count, time_info, status):
            if in_data:
                self.pacer.feed(in_data)
            return (None, pyaudio.paContinue)

        self._stream = self._pa.open(
            format=pyaudio.paInt16,
            channels=self.format.channels,
            rate=self.format.sample_rate,
            input=True,
            input_device_index=self.device.index,
            frames_per_buffer=self.format.sample_rate // 100,
            stream_callback=callback,
        )
        self._stream.start_stream()
        log.info("Capturing audio from %s (%d Hz, %d ch)", self.device.name, self.format.sample_rate, self.format.channels)

    def stop(self) -> None:
        if self._stream is not None:
            try:
                self._stream.stop_stream()
                self._stream.close()
            except OSError:
                pass
            self._stream = None
        if self._pa is not None:
            self._pa.terminate()
            self._pa = None
