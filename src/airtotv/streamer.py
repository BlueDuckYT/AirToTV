"""Ties everything together: capture -> HLS server -> Apple TV."""

from __future__ import annotations

import asyncio
import ipaddress
import logging
import socket
import time

from airtotv.config import StreamSettings
from airtotv.hls_server import PLAYLIST, PREFIX, HlsServer, HlsStore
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

    def url(self, host: str) -> str:
        return f"http://{host}:{self.server.port}{PREFIX}{PLAYLIST}"

    async def start(self) -> None:
        self.server.start()
        self.pipeline.start()
        loop = asyncio.get_running_loop()
        need = 3
        ready = await loop.run_in_executor(
            None, self.store.wait_ready, need, 30, lambda: not self.pipeline.alive()
        )
        if not ready:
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


async def stream(settings: StreamSettings, device_query: str | None, ffmpeg_path: str, verbose: bool = False) -> None:
    from airtotv import appletv

    storage = await appletv.open_storage()
    print("Looking for Apple TVs...")
    host = device_query if looks_like_ip(device_query) else None
    devices = await appletv.scan(storage, host=host)
    device = appletv.select(devices, device_query)
    lan_ip = local_ip_for(device.address)
    print(f"Target: {device.name} ({device.address}); serving from {lan_ip}")

    capture = _Capture(settings, ffmpeg_path, verbose)
    session = None
    try:
        print("Starting capture...")
        await capture.start()
        url = capture.url(lan_ip)
        log.info("Stream URL: %s", url)

        session = await appletv.Session.connect(storage, device)
        print(f"Sending stream to {device.name}... (Ctrl+C to stop)")
        play = asyncio.create_task(session.play(url))
        started = time.monotonic()
        warned = False
        while True:
            done, _ = await asyncio.wait({play}, timeout=1)
            if done:
                play.result()  # raises if playback failed
                print("Playback was stopped on the Apple TV.")
                return
            capture.check()
            if not warned and capture.store.last_remote_fetch is None and time.monotonic() - started > 15:
                warned = True
                print(
                    "The Apple TV has not downloaded the stream yet. If the TV shows an error, allow "
                    f"inbound TCP port {capture.server.port} for Python in Windows Firewall (private networks)."
                )
    finally:
        if session is not None:
            await session.stop_playback()
            await session.close()
        capture.stop()
