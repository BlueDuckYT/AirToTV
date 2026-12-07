"""AirPlay: Apple TV, plus third-party receivers (some Rokus, Samsung/LG TVs, Macs)."""

from __future__ import annotations

from airtotv import appletv
from airtotv.targets import Target

PAIRING = "pin"


def _target(d: appletv.Device) -> Target:
    from pyatv.const import PairingRequirement

    blocked = d.pairing == PairingRequirement.Disabled
    return Target(
        id=f"airplay:{d.identifier}",
        protocol="airplay",
        kind="appletv" if d.is_apple_tv else "airplay",
        name=d.name,
        address=d.address,
        model=d.model,
        manufacturer="Apple" if d.is_apple_tv else "",
        stream="hls",
        needs_pairing=d.pairing == PairingRequirement.Mandatory and not d.paired,
        paired=d.paired,
        blocked=blocked,
        note=(
            "On the Apple TV: Settings › AirPlay and HomeKit › Allow Access › Anyone on the Same Network."
            if blocked else ""
        ),
        handle=d,
    )


async def discover(ctx, timeout: float) -> list[Target]:
    devices = await appletv.scan(await ctx.pyatv_storage(), timeout=timeout)
    return [_target(d) for d in devices]


async def pair(ctx, target: Target, read_pin) -> None:
    await appletv.pair(await ctx.pyatv_storage(), target.handle, read_pin)


class _Player:
    def __init__(self, session: appletv.Session):
        self._session = session

    async def play(self, url: str) -> None:
        await self._session.play(url)

    async def stop(self) -> None:
        await self._session.stop_playback()

    async def close(self) -> None:
        await self._session.close()


async def connect(ctx, target: Target) -> _Player:
    return _Player(await appletv.Session.connect(await ctx.pyatv_storage(), target.handle))
