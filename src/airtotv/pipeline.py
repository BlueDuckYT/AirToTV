"""Runs FFmpeg (screen capture + encoding) and feeds it system audio."""

from __future__ import annotations

import collections
import logging
import subprocess
import threading

from airtotv import ffmpeg as ff
from airtotv.config import StreamSettings

log = logging.getLogger(__name__)


class CapturePipeline:
    def __init__(self, settings: StreamSettings, ffmpeg_path: str, upload_base: str, verbose: bool = False):
        self.settings = settings
        self.ffmpeg_path = ffmpeg_path
        self.upload_base = upload_base
        self.verbose = verbose
        self.encoder: str | None = None
        self.capture: str | None = None
        self._proc: subprocess.Popen | None = None
        self._audio = None
        self._writer = None
        self._stderr_tail: collections.deque[str] = collections.deque(maxlen=40)
        self._stderr_thread: threading.Thread | None = None
        self._progress_thread: threading.Thread | None = None
        # Latest block of FFmpeg's -progress output: frame, fps, drop_frames, speed, ...
        self.progress: dict[str, str] = {}

    def start(self) -> None:
        s = self.settings
        self.capture = ff.pick_capture(self.ffmpeg_path, s.capture)
        self.encoder = ff.pick_encoder(self.ffmpeg_path, s.encoder)
        if self.capture == "gdigrab" and s.monitor != 0:
            log.warning("gdigrab captures the whole desktop; --monitor is ignored.")
        if self.capture == "ddagrab" and s.monitor_location is None:
            s.monitor_location = ff.locate_monitor(self.ffmpeg_path, s.monitor)
        log.info("Video: %s capture, %s encoder, %dx%d @ %d fps, %s",
                 self.capture, self.encoder, s.width, s.height, s.fps, s.video_bitrate)

        audio_format = None
        if s.audio:
            from airtotv.audio import LoopbackCapture

            self._audio = LoopbackCapture(s.audio_device)
            audio_format = self._audio.format

        cmd = ff.build_command(
            self.ffmpeg_path, s, self.encoder, self.capture, audio_format, self.upload_base,
            loglevel="info" if self.verbose else "warning", progress=True,
        )
        log.debug("FFmpeg command: %s", subprocess.list2cmdline(cmd))
        self._proc = subprocess.Popen(
            cmd,
            stdin=subprocess.PIPE if audio_format else subprocess.DEVNULL,
            stdout=subprocess.PIPE,
            stderr=subprocess.PIPE,
            creationflags=getattr(subprocess, "CREATE_NO_WINDOW", 0),
        )
        self._stderr_thread = threading.Thread(target=self._pump_stderr, name="ffmpeg-log", daemon=True)
        self._stderr_thread.start()
        self._progress_thread = threading.Thread(target=self._pump_progress, name="ffmpeg-progress", daemon=True)
        self._progress_thread.start()

        if self._audio is not None:
            from airtotv.audio import RealtimeWriter

            stdin = self._proc.stdin

            def sink(data: bytes) -> None:
                stdin.write(data)  # buffered writer: always writes everything
                stdin.flush()

            self._audio.start()
            self._writer = RealtimeWriter(self._audio.pacer, sink)
            self._writer.start()

    def _pump_stderr(self) -> None:
        assert self._proc and self._proc.stderr
        for raw in iter(self._proc.stderr.readline, b""):
            line = raw.decode("utf-8", errors="replace").rstrip()
            if not line:
                continue
            self._stderr_tail.append(line)
            log.log(logging.INFO if self.verbose else logging.DEBUG, "ffmpeg: %s", line)

    def _pump_progress(self) -> None:
        assert self._proc and self._proc.stdout
        block: dict[str, str] = {}
        for raw in iter(self._proc.stdout.readline, b""):
            key, sep, value = raw.decode("utf-8", errors="replace").strip().partition("=")
            if not sep:
                continue
            block[key] = value.strip()
            if key == "progress":
                self.progress = block
                block = {}

    def alive(self) -> bool:
        return self._proc is not None and self._proc.poll() is None

    def failure_details(self) -> str:
        code = self._proc.returncode if self._proc else None
        tail = "\n".join(self._stderr_tail) or "(no output)"
        return f"FFmpeg exited with code {code}. Last output:\n{tail}"

    def stop(self) -> None:
        if self._writer is not None:
            self._writer.stop()
            self._writer = None
        if self._audio is not None:
            self._audio.stop()
            self._audio = None
        if self._proc is not None:
            if self._proc.stdin:
                try:
                    self._proc.stdin.close()
                except OSError:
                    pass
            if self._proc.poll() is None:
                self._proc.terminate()
                try:
                    self._proc.wait(timeout=5)
                except subprocess.TimeoutExpired:
                    self._proc.kill()
                    self._proc.wait()
            for thread in (self._stderr_thread, self._progress_thread):
                if thread:
                    thread.join(timeout=2)
