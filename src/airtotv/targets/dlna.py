"""DLNA / UPnP media renderers: most Samsung, LG, Sony, Panasonic and Philips smart TVs."""

from __future__ import annotations

import asyncio
import logging
import re
from xml.sax.saxutils import escape

from airtotv.targets import Target, TargetError
from airtotv.targets.ssdp import fetch

log = logging.getLogger(__name__)

PAIRING = None
AVTRANSPORT = "urn:schemas-upnp-org:service:AVTransport:1"
RENDERER = "urn:schemas-upnp-org:device:MediaRenderer:1"
TV_MAKERS = ("samsung", "lg ", "lg electronics", "sony", "panasonic", "philips", "hisense", "tcl", "vizio",
             "sharp", "toshiba", "grundig", "loewe", "metz", "skyworth", "funai")


def kind_for(manufacturer: str, model: str) -> str:
    text = f"{manufacturer} {model}".lower() + " "
    return "smarttv" if any(maker in text for maker in TV_MAKERS) or " tv" in f" {text}" else "renderer"
TS_PROTOCOL_INFO = "http-get:*:video/mp2t:DLNA.ORG_OP=00;DLNA.ORG_CI=0;DLNA.ORG_FLAGS=01700000000000000000000000000000"


def didl(url: str, title: str = "AirToTV") -> str:
    return (
        '<DIDL-Lite xmlns="urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/" '
        'xmlns:dc="http://purl.org/dc/elements/1.1/" xmlns:upnp="urn:schemas-upnp-org:metadata-1-0/upnp/">'
        '<item id="airtotv" parentID="-1" restricted="1">'
        f"<dc:title>{escape(title)}</dc:title><upnp:class>object.item.videoItem</upnp:class>"
        f'<res protocolInfo="{TS_PROTOCOL_INFO}">{escape(url)}</res></item></DIDL-Lite>'
    )


def soap_envelope(action: str, args: dict[str, str]) -> bytes:
    body = "".join(f"<{k}>{escape(v)}</{k}>" for k, v in args.items())
    return (
        '<?xml version="1.0" encoding="utf-8"?>'
        '<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" '
        's:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/"><s:Body>'
        f'<u:{action} xmlns:u="{AVTRANSPORT}">{body}</u:{action}>'
        "</s:Body></s:Envelope>"
    ).encode("utf-8")


async def discover(ctx, timeout: float) -> list[Target]:
    targets = []
    for desc in await ctx.ssdp(timeout):
        control = desc.services.get(AVTRANSPORT)
        if not control or (RENDERER not in desc.search_targets and "MediaRenderer" not in desc.device_type):
            continue
        targets.append(Target(
            id=f"dlna:{desc.udn or desc.address}",
            protocol="dlna",
            kind=kind_for(desc.manufacturer, desc.model_name),
            name=desc.friendly_name or desc.model_name or "Smart TV",
            address=desc.address,
            model=" ".join(x for x in (desc.manufacturer, desc.model_name) if x),
            manufacturer=desc.manufacturer,
            stream="ts",
            handle=control,
        ))
    return targets


class _Player:
    def __init__(self, control_url: str, name: str):
        self._url = control_url
        self._name = name
        self._stopped = False

    async def _call(self, action: str, **args: str) -> bytes:
        payload = soap_envelope(action, {"InstanceID": "0", **args})
        headers = {"Content-Type": 'text/xml; charset="utf-8"', "SOAPACTION": f'"{AVTRANSPORT}#{action}"'}
        return await asyncio.get_running_loop().run_in_executor(
            None, lambda: fetch(self._url, timeout=6, data=payload, headers=headers, method="POST")
        )

    async def _state(self) -> str | None:
        try:
            raw = (await self._call("GetTransportInfo")).decode("utf-8", errors="replace")
            m = re.search(r"<CurrentTransportState>([^<]*)<", raw)
            return m.group(1) if m else None
        except Exception:  # noqa: BLE001
            return None

    async def play(self, url: str) -> None:
        try:
            await self._call("SetAVTransportURI", CurrentURI=url, CurrentURIMetaData=didl(url))
            await self._call("Play", Speed="1")
        except Exception as exc:
            raise TargetError(f"{self._name} refused the stream: {exc}") from exc
        seen_playing = False
        while not self._stopped:
            await asyncio.sleep(3)
            state = await self._state()
            if state in ("PLAYING", "TRANSITIONING", "PAUSED_PLAYBACK"):
                seen_playing = True
            elif seen_playing and state in ("STOPPED", "NO_MEDIA_PRESENT"):
                return

    async def stop(self) -> None:
        self._stopped = True
        try:
            await self._call("Stop")
        except Exception as exc:  # noqa: BLE001
            log.debug("dlna stop: %s", exc)

    async def close(self) -> None:
        pass


async def connect(ctx, target: Target) -> _Player:
    return _Player(target.handle, target.name)
