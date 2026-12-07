"""Every kind of TV AirToTV can stream to, behind one interface.

Each driver module (airplay, cast, roku, firetv, dlna) provides:

    async discover(ctx, timeout) -> list[Target]
    async connect(ctx, target) -> Player          # Player.play(url) / stop() / close()
    async pair(ctx, target, read_pin) -> None     # only if the protocol needs pairing
    PAIRING = "pin" | "confirm" | None            # how pairing works, for the UI

A physical device can show up through several protocols (a Roku speaks both Roku ECP and
AirPlay; many TVs speak Cast and DLNA). group_targets() folds those into one Device whose
protocols are ordered best-first; the user can still pick another.
"""

from __future__ import annotations

import asyncio
import importlib
import logging
import os
from dataclasses import dataclass, field
from pathlib import Path
from typing import Any, Protocol

log = logging.getLogger(__name__)

PROTOCOLS = ("airplay", "cast", "roku", "firetv", "dlna")

PROTOCOL_LABELS = {
    "airplay": "AirPlay",
    "cast": "Chromecast",
    "roku": "Roku",
    "firetv": "Fire TV (ADB)",
    "dlna": "DLNA",
}

KIND_LABELS = {
    "appletv": "Apple TV",
    "chromecast": "Chromecast",
    "googletv": "Google TV",
    "roku": "Roku",
    "firetv": "Fire TV",
    "smarttv": "Smart TV",
    "renderer": "Media player",
    "airplay": "AirPlay receiver",
}


class TargetError(RuntimeError):
    pass


@dataclass
class Target:
    """One way of reaching one device."""

    id: str
    protocol: str
    kind: str
    name: str
    address: str
    model: str = ""
    manufacturer: str = ""
    stream: str = "hls"  # "hls": playlist URL; "ts": one continuous MPEG-TS stream
    needs_pairing: bool = False
    paired: bool = False
    blocked: bool = False
    note: str = ""
    handle: Any = field(default=None, repr=False, compare=False)


class Player(Protocol):
    async def play(self, url: str) -> None: ...  # returns when playback ends on the device

    async def stop(self) -> None: ...

    async def close(self) -> None: ...


def rank(t: Target) -> int:
    """Lower is better when one device offers several protocols."""
    if t.protocol == "airplay" and t.kind == "appletv":
        return 0
    return {"cast": 1, "roku": 2, "firetv": 3, "airplay": 4, "dlna": 5}.get(t.protocol, 9)


@dataclass
class Device:
    id: str
    targets: list[Target]

    @property
    def primary(self) -> Target:
        return self.targets[0]

    @property
    def name(self) -> str:
        return self.primary.name

    @property
    def address(self) -> str:
        return self.primary.address

    @property
    def kind(self) -> str:
        kinds = [t.kind for t in self.targets]
        for k in ("appletv", "firetv", "roku", "googletv", "chromecast", "smarttv", "renderer"):
            if k in kinds:
                return k
        return self.primary.kind

    @property
    def model(self) -> str:
        return next((t.model for t in self.targets if t.model), "")

    def target(self, protocol: str | None) -> Target:
        for t in self.targets:
            if t.protocol == protocol:
                return t
        return self.primary


def group_targets(targets: list[Target]) -> list[Device]:
    by_address: dict[str, list[Target]] = {}
    for t in targets:
        by_address.setdefault(t.address, []).append(t)
    devices = []
    for group in by_address.values():
        group.sort(key=rank)
        # Prefer a friendly name over a model-number name.
        devices.append(Device(id=group[0].id, targets=group))
    devices.sort(key=lambda d: (rank(d.primary), d.name.lower()))
    return devices


def select(devices: list[Device], wanted: str | None) -> Device:
    """Pick a device by name, id or IP address; or the only one if there is just one."""
    if wanted:
        needle = wanted.lower()
        exact = [d for d in devices if needle in (d.name.lower(), d.address, *(t.id.lower() for t in d.targets))]
        if len(exact) == 1:
            return exact[0]
        partial = [d for d in devices if needle in d.name.lower()]
        if len(partial) == 1:
            return partial[0]
        if exact or partial:
            names = ", ".join(d.name for d in exact or partial)
            raise TargetError(f"{wanted!r} matches several devices ({names}); use the IP address.")
        raise TargetError(f"No device matches {wanted!r}. Run `airtotv scan` to see what was found.")
    if len(devices) == 1:
        return devices[0]
    if not devices:
        raise TargetError(
            "No TVs found. Check that the TV is on and on the same network as this PC, and that "
            "Windows Firewall allows Python on private networks."
        )
    names = ", ".join(d.name for d in devices)
    raise TargetError(f"Several devices found ({names}); choose one with --device.")


class Context:
    """State shared by the drivers: stored credentials, keys and a per-scan SSDP cache."""

    def __init__(self, data_dir: Path | None = None):
        base = os.environ.get("APPDATA") or str(Path.home())
        self.data_dir = data_dir or Path(base) / "AirToTV"
        self.data_dir.mkdir(parents=True, exist_ok=True)
        self._pyatv_storage = None
        self._ssdp_task: asyncio.Task | None = None

    async def pyatv_storage(self):
        if self._pyatv_storage is None:
            from pyatv.storage.file_storage import FileStorage

            self._pyatv_storage = FileStorage.default_storage(asyncio.get_running_loop())
            await self._pyatv_storage.load()
        return self._pyatv_storage

    async def ssdp(self, timeout: float):
        """One SSDP search per scan, shared by the Roku, Fire TV and DLNA drivers."""
        from airtotv.targets import ssdp

        if self._ssdp_task is None:
            self._ssdp_task = asyncio.ensure_future(ssdp.search_and_describe(timeout))
        return await self._ssdp_task

    def new_scan(self) -> None:
        self._ssdp_task = None


def driver(protocol: str):
    if protocol not in PROTOCOLS:
        raise TargetError(f"Unknown protocol {protocol!r}")
    return importlib.import_module(f"airtotv.targets.{protocol}")


async def discover(ctx: Context, timeout: float = 5, protocols=PROTOCOLS) -> list[Device]:
    ctx.new_scan()

    async def one(protocol: str) -> list[Target]:
        try:
            return await driver(protocol).discover(ctx, timeout)
        except Exception as exc:  # noqa: BLE001 - one broken protocol must not hide the others
            log.warning("%s discovery failed: %s", PROTOCOL_LABELS[protocol], exc)
            return []

    results = await asyncio.gather(*(one(p) for p in protocols))
    return group_targets([t for found in results for t in found])


async def connect(ctx: Context, target: Target) -> Player:
    return await driver(target.protocol).connect(ctx, target)


def pairing_style(target: Target) -> str | None:
    return getattr(driver(target.protocol), "PAIRING", None)


async def pair(ctx: Context, target: Target, read_pin) -> None:
    mod = driver(target.protocol)
    if not hasattr(mod, "pair"):
        raise TargetError(f"{PROTOCOL_LABELS[target.protocol]} devices don't need pairing.")
    await mod.pair(ctx, target, read_pin)
