"""Apple TV discovery, pairing and playback, using pyatv.

Pairing credentials are stored by pyatv in ~/.pyatv.conf, so pairing is a one-time step.
"""

from __future__ import annotations

import asyncio
import logging
from dataclasses import dataclass

import pyatv
from pyatv import exceptions as atv_errors
from pyatv.const import OperatingSystem, PairingRequirement, Protocol
from pyatv.interface import BaseConfig
from pyatv.storage.file_storage import FileStorage

log = logging.getLogger(__name__)


class AppleTvError(RuntimeError):
    pass


@dataclass
class Device:
    config: BaseConfig
    name: str
    address: str
    identifier: str
    model: str
    is_apple_tv: bool
    pairing: PairingRequirement
    paired: bool


async def open_storage() -> FileStorage:
    storage = FileStorage.default_storage(asyncio.get_running_loop())
    await storage.load()
    return storage


def _describe(conf: BaseConfig) -> Device | None:
    service = conf.get_service(Protocol.AirPlay)
    if service is None:
        return None
    info = conf.device_info
    return Device(
        config=conf,
        name=conf.name,
        address=str(conf.address),
        identifier=str(conf.identifier),
        model=getattr(info, "model_str", None) or str(info.model),
        is_apple_tv=info.operating_system == OperatingSystem.TvOS,
        pairing=service.pairing,
        paired=bool(service.credentials),
    )


async def scan(storage: FileStorage, timeout: float = 5, host: str | None = None) -> list[Device]:
    loop = asyncio.get_running_loop()
    hosts = [host] if host else None
    configs = await pyatv.scan(loop, timeout=timeout, hosts=hosts, storage=storage)
    devices = [d for d in (_describe(c) for c in configs) if d is not None]
    devices.sort(key=lambda d: (not d.is_apple_tv, d.name.lower()))
    return devices


def select(devices: list[Device], wanted: str | None) -> Device:
    """Pick a device by name, identifier or IP; or the only Apple TV if there is just one."""
    if wanted:
        needle = wanted.lower()
        exact = [d for d in devices if needle in (d.name.lower(), d.identifier.lower(), d.address)]
        if len(exact) == 1:
            return exact[0]
        partial = [d for d in devices if needle in d.name.lower()]
        if len(partial) == 1:
            return partial[0]
        if exact or partial:
            names = ", ".join(d.name for d in exact or partial)
            raise AppleTvError(f"{wanted!r} matches several devices ({names}); use the identifier or IP address.")
        raise AppleTvError(f"No AirPlay device matches {wanted!r}. Run `airtotv scan` to see what was found.")
    apple_tvs = [d for d in devices if d.is_apple_tv]
    if len(apple_tvs) == 1:
        return apple_tvs[0]
    if not apple_tvs:
        raise AppleTvError(
            "No Apple TV found. Check that it is on, on the same network as this PC, and that "
            "Windows Firewall allows Python on private networks. You can also pass --device <IP>."
        )
    names = ", ".join(d.name for d in apple_tvs)
    raise AppleTvError(f"Several Apple TVs found ({names}); choose one with --device.")


async def pair(storage: FileStorage, device: Device, read_pin) -> None:
    """Pair over AirPlay. The Apple TV shows a PIN; read_pin() returns what the user typed."""
    if device.pairing == PairingRequirement.Disabled:
        raise AppleTvError(_access_hint(device))
    pairing = await pyatv.pair(device.config, Protocol.AirPlay, asyncio.get_running_loop(), storage=storage)
    try:
        await pairing.begin()
        if pairing.device_provides_pin:
            pin = await asyncio.get_running_loop().run_in_executor(None, read_pin)
            pairing.pin(int(pin))
        await pairing.finish()
        if not pairing.has_paired:
            raise AppleTvError("Pairing did not complete. Check the PIN and try again.")
    finally:
        await pairing.close()
    await storage.save()


def _access_hint(device: Device) -> str:
    return (
        f"{device.name} does not accept AirPlay from this PC. On the Apple TV open "
        "Settings > AirPlay and HomeKit > Allow Access and choose 'Everyone' or "
        "'Anyone on the Same Network', then try again."
    )


class Session:
    """An open connection to an Apple TV, used to start and stop playback."""

    def __init__(self, atv):
        self._atv = atv

    @classmethod
    async def connect(cls, storage: FileStorage, device: Device) -> "Session":
        if device.pairing == PairingRequirement.Disabled:
            raise AppleTvError(_access_hint(device))
        if not device.paired:
            if device.pairing == PairingRequirement.Mandatory:
                raise AppleTvError(f"{device.name} needs pairing first: run `airtotv pair --device \"{device.name}\"`.")
            log.warning("%s is not paired. If playback fails, run `airtotv pair` first.", device.name)
        try:
            atv = await pyatv.connect(device.config, asyncio.get_running_loop(), storage=storage)
        except atv_errors.AuthenticationError as exc:
            raise AppleTvError(
                f"{device.name} rejected the stored credentials. Run `airtotv pair` again."
            ) from exc
        return cls(atv)

    async def play(self, url: str) -> None:
        """Start playing `url`. Returns when playback ends on the Apple TV."""
        try:
            await self._atv.stream.play_url(url)
        except atv_errors.NotSupportedError as exc:
            raise AppleTvError("This device does not support playing video URLs over AirPlay.") from exc

    async def stop_playback(self) -> None:
        try:
            await asyncio.wait_for(self._atv.remote_control.stop(), timeout=3)
        except Exception as exc:  # noqa: BLE001 - best effort; not every device exposes remote control
            log.debug("could not send stop: %s", exc)

    async def close(self) -> None:
        pending = self._atv.close()
        if pending:
            await asyncio.wait(pending, timeout=3)
