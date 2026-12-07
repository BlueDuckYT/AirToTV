"""Roku, through its External Control Protocol (HTTP on port 8060)."""

from __future__ import annotations

import asyncio
import logging
import xml.etree.ElementTree as ET
from urllib.parse import urlencode

from airtotv.targets import Target, TargetError
from airtotv.targets.ssdp import fetch

log = logging.getLogger(__name__)

PAIRING = None
PLAY_ON_ROKU = "15985"  # Roku's built-in channel that plays a media URL
NOTE = ("If nothing happens on the TV: on the Roku open Settings › System › Advanced system settings › "
        "Control by mobile apps › Network access, and choose Default or Permissive.")


def _base(location: str) -> str:
    return location if location.endswith("/") else location + "/"


def parse_device_info(xml_bytes: bytes) -> dict[str, str]:
    root = ET.fromstring(xml_bytes)
    return {child.tag: (child.text or "").strip() for child in root}


async def discover(ctx, timeout: float) -> list[Target]:
    descriptions = await ctx.ssdp(timeout)
    loop = asyncio.get_running_loop()
    targets = []
    for desc in descriptions:
        if "roku:ecp" not in desc.search_targets:
            continue
        base = _base(desc.location)
        try:
            info = parse_device_info(await loop.run_in_executor(None, fetch, base + "query/device-info"))
        except Exception as exc:  # noqa: BLE001
            log.debug("roku device-info failed for %s: %s", base, exc)
            info = {}
        name = info.get("user-device-name") or info.get("friendly-device-name") or info.get("default-device-name") or "Roku"
        targets.append(Target(
            id=f"roku:{info.get('serial-number') or desc.address}",
            protocol="roku",
            kind="roku",
            name=name,
            address=desc.address,
            model=info.get("model-name", "Roku"),
            manufacturer=info.get("vendor-name", "Roku"),
            stream="hls",
            note=NOTE,
            handle=base,
        ))
    return targets


class _Player:
    def __init__(self, base: str):
        self._base = base
        self._stopped = False

    async def _post(self, path: str) -> None:
        await asyncio.get_running_loop().run_in_executor(None, lambda: fetch(self._base + path, data=b"", method="POST"))

    async def _player_state(self) -> str | None:
        try:
            raw = await asyncio.get_running_loop().run_in_executor(None, fetch, self._base + "query/media-player")
            return ET.fromstring(raw).get("state")
        except Exception:  # noqa: BLE001
            return None

    async def play(self, url: str) -> None:
        query = urlencode({"t": "v", "u": url, "videoName": "AirToTV", "videoFormat": "hls", "k": "(null)"})
        try:
            await self._post(f"input/{PLAY_ON_ROKU}?{query}")
        except Exception as exc:
            raise TargetError(f"The Roku refused the request ({exc}). {NOTE}") from exc
        seen_playing = False
        while not self._stopped:
            await asyncio.sleep(2)
            state = await self._player_state()
            if state in ("play", "buffer", "startup", "pause"):
                seen_playing = True
            elif seen_playing and state in ("close", "stop", "finished", "none"):
                return

    async def stop(self) -> None:
        self._stopped = True
        try:
            await self._post("keypress/Home")
        except Exception as exc:  # noqa: BLE001
            log.debug("roku stop: %s", exc)

    async def close(self) -> None:
        pass


async def connect(ctx, target: Target) -> _Player:
    return _Player(target.handle)
