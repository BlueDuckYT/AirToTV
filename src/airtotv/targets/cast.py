"""Google Cast: Chromecast, Google TV, Android TV, and TVs with Chromecast built-in."""

from __future__ import annotations

import asyncio
import logging

from airtotv.targets import Target, TargetError

log = logging.getLogger(__name__)

PAIRING = None
HLS_TYPE = "application/vnd.apple.mpegurl"


def _kind(info) -> str:
    model = (info.model_name or "").lower()
    maker = (info.manufacturer or "").lower()
    if "google tv" in model or "chromecast hd" in model:
        return "googletv"
    if maker in ("", "google inc.", "google") or "chromecast" in model:
        return "chromecast"
    return "smarttv"


async def discover(ctx, timeout: float) -> list[Target]:
    import pychromecast
    from pychromecast import discovery

    def run():
        infos, browser = pychromecast.discover_chromecasts(timeout=timeout)
        discovery.stop_discovery(browser)
        return infos

    infos = await asyncio.get_running_loop().run_in_executor(None, run)
    targets = []
    for info in infos:
        if info.cast_type not in (None, "cast"):  # skip speakers ("audio") and speaker groups
            continue
        targets.append(Target(
            id=f"cast:{info.uuid}",
            protocol="cast",
            kind=_kind(info),
            name=info.friendly_name or info.model_name or "Chromecast",
            address=str(info.host),
            model=info.model_name or "",
            manufacturer=info.manufacturer or "",
            stream="hls",
            handle=info,
        ))
    return targets


class _Player:
    def __init__(self, cast):
        self._cast = cast
        self._stopped = False

    async def play(self, url: str) -> None:
        loop = asyncio.get_running_loop()
        mc = self._cast.media_controller

        def start():
            mc.play_media(url, HLS_TYPE, stream_type="LIVE", title="AirToTV")
            mc.block_until_active(timeout=20)

        await loop.run_in_executor(None, start)
        app_id = self._cast.app_id
        seen_playing = False
        while not self._stopped:
            await asyncio.sleep(1)
            state = mc.status.player_state if mc.status else None
            if state in ("PLAYING", "BUFFERING", "PAUSED"):
                seen_playing = True
            if self._cast.app_id != app_id:
                return  # someone opened another app on the TV
            if seen_playing and state == "IDLE":
                idle = getattr(mc.status, "idle_reason", None)
                if idle == "ERROR":
                    raise TargetError("The Chromecast could not play the stream.")
                return

    async def stop(self) -> None:
        self._stopped = True

        def run():
            try:
                self._cast.media_controller.stop()
                self._cast.quit_app()
            except Exception as exc:  # noqa: BLE001
                log.debug("cast stop: %s", exc)

        await asyncio.get_running_loop().run_in_executor(None, run)

    async def close(self) -> None:
        await asyncio.get_running_loop().run_in_executor(None, lambda: self._cast.disconnect(timeout=3))


async def connect(ctx, target: Target) -> _Player:
    import pychromecast

    info = target.handle

    def run():
        cast = pychromecast.get_chromecast_from_host(
            (str(info.host), info.port, info.uuid, info.model_name, info.friendly_name), tries=2, timeout=10
        )
        cast.wait(timeout=10)
        return cast

    try:
        cast = await asyncio.get_running_loop().run_in_executor(None, run)
    except Exception as exc:
        raise TargetError(f"Could not connect to {target.name}: {exc}") from exc
    return _Player(cast)
