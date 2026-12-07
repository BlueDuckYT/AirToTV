"""Ties everything together: capture -> HLS server -> Apple TV."""

from __future__ import annotations

import asyncio
import ipaddress
import logging
import socket
import threading
import time
from typing import Callable

from airtotv.config import StreamSettings
from airtotv.hls_server import PLAYLIST, PREFIX, TS_STREAM, HlsServer, HlsStore
from airtotv.pipeline import CapturePipeline

log = logging.getLogger(__name__)


class StreamError(RuntimeError):
    pass


def local_ip_for(remote: str) -> str:
    """The address of the network interface this PC uses to reach `remote`."""
    sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    try:
        sock.connect((remote, 7000))  # UDP connect sends nothing; it only picks a route.
        return sock.getsockname()[0]
    finally:
        sock.close()


def default_lan_ip() -> str:
    try:
        return local_ip_for("192.168.0.1")
    except OSError:
        return "127.0.0.1"


def looks_like_ip(text: str | None) -> bool:
    if not text:
        return False
    try:
        ipaddress.ip_address(text)
        return True
    except ValueError:
        return False


class _Capture:
    """HLS server + FFmpeg pipeline, started and stopped together."""

    def __init__(self, settings: StreamSettings, ffmpeg_path: str, verbose: bool):
        self.settings = settings
        self.store = HlsStore(keep_segments=settings.playlist_size + 6, start_offset=settings.start_offset)
        self.server = HlsServer(self.store, settings.port)
        self.pipeline = CapturePipeline(
            settings, ffmpeg_path, f"http://127.0.0.1:{self.server.port}{PREFIX.rstrip('/')}", verbose
        )

    def url(self, host: str, stream: str = "hls") -> str:
        name = TS_STREAM if stream == "ts" else PLAYLIST
        return f"http://{host}:{self.server.port}{PREFIX}{name}"

    async def start(self, should_abort: Callable[[], bool] = lambda: False) -> bool:
        """Start, and wait for the first segments. False if should_abort() asked us to give up."""
        self.server.start()
        self.pipeline.start()
        loop = asyncio.get_running_loop()
        ready = await loop.run_in_executor(
            None, self.store.wait_ready, 3, 30, lambda: not self.pipeline.alive() or should_abort()
        )
        if ready:
            return True
        if should_abort():
            return False
        if not self.pipeline.alive():
            raise StreamError(self.pipeline.failure_details())
        raise StreamError("FFmpeg started but produced no video within 30 seconds.\n" + self.pipeline.failure_details())

    def check(self) -> None:
        if not self.pipeline.alive():
            raise StreamError(self.pipeline.failure_details())

    def stop(self) -> None:
        self.pipeline.stop()
        self.server.stop()


async def preview(settings: StreamSettings, ffmpeg_path: str, verbose: bool = False) -> None:
    """Run only the capture side and print the stream URL, for testing in a player."""
    capture = _Capture(settings, ffmpeg_path, verbose)
    try:
        print("Starting capture...")
        await capture.start()
        print("Stream is live. Open one of these in VLC, Safari or QuickTime:")
        print(f"  {capture.url('127.0.0.1')}")
        print(f"  {capture.url(default_lan_ip())}")
        print("Press Ctrl+C to stop.")
        while True:
            await asyncio.sleep(1)
            capture.check()
    finally:
        capture.stop()


def _num(value: str | None) -> float | None:
    try:
        return float(value) if value not in (None, "", "N/A") else None
    except ValueError:
        return None


class StreamSession:
    """One streaming run to one TV (any protocol), stoppable from any thread.

    state goes: starting -> connecting -> waiting -> streaming -> stopping -> stopped,
    or ends in error.
    """

    def __init__(
        self,
        settings: StreamSettings,
        target,
        ctx,
        ffmpeg_path: str,
        verbose: bool = False,
        on_change: Callable[["StreamSession"], None] | None = None,
    ):
        self.settings = settings
        self.target = target
        self.ctx = ctx
        self.ffmpeg_path = ffmpeg_path
        self.verbose = verbose
        self.on_change = on_change
        self.state = "starting"
        self.message = ""
        self.hint: str | None = None
        self.error: str | None = None
        self.url: str | None = None
        self._stop = threading.Event()
        self._capture: _Capture | None = None
        self._streaming_since: float | None = None

    @property
    def finished(self) -> bool:
        return self.state in ("stopped", "error")

    def request_stop(self) -> None:
        self._stop.set()

    def _set(self, state: str, message: str) -> None:
        self.state, self.message = state, message
        if state == "error":
            log.error(message)
        else:
            log.info(message)
        if self.on_change:
            self.on_change(self)

    def snapshot(self) -> dict:
        snap = {
            "state": self.state,
            "message": self.message,
            "hint": self.hint,
            "error": self.error,
            "device": self.target.name,
            "protocol": self.target.protocol,
            "elapsed": 0.0,
            "fps": None,
            "bitrate_kbps": None,
            "dropped": None,
            "speed": None,
            "tv_connected": False,
            "encoder": None,
            "capture": None,
            "resolution": f"{self.settings.width}x{self.settings.height}",
            "url": self.url,
        }
        if self._streaming_since is not None and not self.finished:
            snap["elapsed"] = time.monotonic() - self._streaming_since
        cap = self._capture
        if cap is not None and not self.finished:
            progress = cap.pipeline.progress
            snap["fps"] = _num(progress.get("fps"))
            snap["dropped"] = _num(progress.get("drop_frames"))
            speed = progress.get("speed", "").rstrip("x")
            snap["speed"] = _num(speed)
            snap["bitrate_kbps"] = round(cap.store.bitrate_bps() / 1000)
            last = cap.store.last_remote_fetch
            snap["tv_connected"] = last is not None and time.monotonic() - last < 5
            snap["encoder"] = cap.pipeline.encoder
            snap["capture"] = cap.pipeline.capture
        return snap

    async def run(self) -> None:
        from airtotv import targets

        name = self.target.name
        player = None
        play: asyncio.Task | None = None
        try:
            lan_ip = local_ip_for(self.target.address)
            self._capture = capture = _Capture(self.settings, self.ffmpeg_path, self.verbose)
            self._set("starting", "Starting screen capture")
            if not await capture.start(self._stop.is_set):
                self._set("stopping", "Stopping")
                return
            self.url = capture.url(lan_ip, self.target.stream)
            log.info("Stream URL: %s", self.url)

            self._set("connecting", f"Connecting to {name}")
            player = await targets.connect(self.ctx, self.target)
            play = asyncio.create_task(player.play(self.url))
            self._set("waiting", f"Waiting for {name} to start playing")
            asked = time.monotonic()
            while True:
                done, _ = await asyncio.wait({play}, timeout=0.5)
                if done:
                    play.result()  # raises if playback failed
                    self._set("stopping", f"Playback was stopped on {name}")
                    return
                if self._stop.is_set():
                    self._set("stopping", "Stopping")
                    return
                capture.check()
                fetched = capture.store.last_remote_fetch is not None
                if self.state == "waiting" and fetched:
                    self._streaming_since = time.monotonic()
                    self._set("streaming", f"Streaming to {name}")
                if not fetched and self.hint is None and time.monotonic() - asked > 15:
                    self.hint = (
                        f"{name} has not downloaded the stream yet. If the TV shows an error, allow "
                        f"inbound TCP port {capture.server.port} for Python in Windows Firewall (private networks)."
                    )
                    log.warning(self.hint)
        except asyncio.CancelledError:
            self.state = "stopping"
            raise
        except Exception as exc:
            self.error = str(exc) or exc.__class__.__name__
            self._set("error", self.error)
            if isinstance(exc, RuntimeError):
                raise
            raise StreamError(self.error) from exc
        finally:
            if play is not None and not play.done():
                play.cancel()
                await asyncio.gather(play, return_exceptions=True)
            if player is not None:
                for step in (player.stop, player.close):
                    try:
                        await asyncio.wait_for(step(), timeout=5)
                    except Exception as exc:  # noqa: BLE001 - cleanup is best effort
                        log.debug("player cleanup: %s", exc)
            if self._capture is not None:
                await asyncio.get_running_loop().run_in_executor(None, self._capture.stop)
            if self.state == "stopping":
                self._set("stopped", "Stopped")


async def stream(
    settings: StreamSettings, device_query: str | None, ffmpeg_path: str, verbose: bool = False, via: str | None = None
) -> None:
    from airtotv import targets

    ctx = targets.Context()
    print("Looking for TVs...")
    device = targets.select(await targets.discover(ctx), device_query)
    target = device.target(via)
    if target.blocked:
        raise StreamError(f"{target.name} blocks this PC. {target.note}")
    if target.needs_pairing:
        raise StreamError(f"{target.name} needs pairing first: airtotv pair --device \"{target.name}\"")
    label = targets.PROTOCOL_LABELS[target.protocol]
    print(f"Target: {target.name} ({target.address}) via {label}. Press Ctrl+C to stop.")
    await StreamSession(settings, target, ctx, ffmpeg_path, verbose).run()
