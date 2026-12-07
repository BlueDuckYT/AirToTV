"""Amazon Fire TV, through Android's network debugging (ADB).

Fire TV has no open protocol for "play this URL", so AirToTV connects over ADB and opens
the stream in a video player on the TV (VLC from the Amazon Appstore, if installed).
One-time setup on the Fire TV: Settings › My Fire TV › Developer options › ADB debugging
(if Developer options is missing: Settings › My Fire TV › About, click the device name 7 times).
The first connection shows "Allow USB debugging?" on the TV: tick "Always allow" and choose OK.
"""

from __future__ import annotations

import asyncio
import json
import logging
import shlex

from airtotv.targets import Target, TargetError

log = logging.getLogger(__name__)

PAIRING = "confirm"
VLC = "org.videolan.vlc"
SETUP = ("On the Fire TV: Settings › My Fire TV › Developer options › ADB debugging: ON. "
         "Install VLC from the Appstore to play the stream.")


def _is_fire_tv(desc) -> bool:
    maker = desc.manufacturer.lower()
    model = (desc.model_name or "").upper()
    return "amazon" in maker or model.startswith("AFT")


def _paired_file(ctx):
    return ctx.data_dir / "firetv_paired.json"


def _paired_hosts(ctx) -> set[str]:
    try:
        return set(json.loads(_paired_file(ctx).read_text()))
    except (OSError, ValueError):
        return set()


def _remember(ctx, host: str) -> None:
    hosts = _paired_hosts(ctx) | {host}
    _paired_file(ctx).write_text(json.dumps(sorted(hosts)))


async def discover(ctx, timeout: float) -> list[Target]:
    paired = _paired_hosts(ctx)
    targets = {}
    for desc in await ctx.ssdp(timeout):
        if not _is_fire_tv(desc):
            continue
        targets[desc.address] = Target(
            id=f"firetv:{desc.udn or desc.address}",
            protocol="firetv",
            kind="firetv",
            name=desc.friendly_name or "Fire TV",
            address=desc.address,
            model=desc.model_name or "Fire TV",
            manufacturer="Amazon",
            stream="hls",
            needs_pairing=desc.address not in paired,
            paired=desc.address in paired,
            note=SETUP,
        )
    return list(targets.values())


def _signer(ctx):
    from adb_shell.auth.keygen import keygen
    from adb_shell.auth.sign_pythonrsa import PythonRSASigner

    key = ctx.data_dir / "adbkey"
    if not key.exists():
        keygen(str(key))
    return PythonRSASigner(key.with_suffix(".pub").read_text(), key.read_text())


def _connect_blocking(ctx, host: str, auth_timeout: float):
    from adb_shell.adb_device import AdbDeviceTcp

    device = AdbDeviceTcp(host, 5555, default_transport_timeout_s=9.0)
    try:
        device.connect(rsa_keys=[_signer(ctx)], auth_timeout_s=auth_timeout)
    except ConnectionRefusedError as exc:
        raise TargetError(f"The Fire TV refused the connection. {SETUP}") from exc
    except OSError as exc:
        raise TargetError(f"Could not reach the Fire TV ({exc}). {SETUP}") from exc
    except Exception as exc:  # noqa: BLE001 - adb_shell raises its own exception types
        raise TargetError(f"The Fire TV did not allow the connection ({exc}). Accept the prompt on the TV.") from exc
    return device


async def pair(ctx, target: Target, read_pin) -> None:
    """Connect once; the TV asks the user to allow this PC. Nothing to type here."""
    loop = asyncio.get_running_loop()
    device = await loop.run_in_executor(None, _connect_blocking, ctx, target.address, 90.0)
    await loop.run_in_executor(None, device.close)
    _remember(ctx, target.address)


class _Player:
    def __init__(self, ctx, device, host: str):
        self._ctx = ctx
        self._device = device
        self._host = host
        self._package: str | None = None
        self._stopped = False

    async def _shell(self, command: str) -> str:
        return await asyncio.get_running_loop().run_in_executor(
            None, lambda: self._device.shell(command, read_timeout_s=10) or ""
        )

    async def _focused(self) -> str:
        return await self._shell("dumpsys window | grep -E 'mCurrentFocus|mFocusedApp'")

    async def play(self, url: str) -> None:
        has_vlc = VLC in await self._shell(f"pm list packages {VLC}")
        base = f"am start -a android.intent.action.VIEW -d {shlex.quote(url)} -t application/vnd.apple.mpegurl"
        out = await self._shell(base + (f" -p {VLC}" if has_vlc else ""))
        if "Error" in out or "unable to resolve" in out.lower():
            raise TargetError(
                "The Fire TV has no player for the stream. Install VLC from the Amazon Appstore on the Fire TV."
            )
        self._package = VLC if has_vlc else None
        seen = False
        misses = 0
        while not self._stopped:
            await asyncio.sleep(3)
            if not self._package:
                continue  # unknown player: can't tell when it closes
            focus = await self._focused()
            if self._package in focus:
                seen, misses = True, 0
            elif seen:
                misses += 1
                if misses >= 2:
                    return

    async def stop(self) -> None:
        self._stopped = True
        try:
            if self._package:
                await self._shell(f"am force-stop {self._package}")
            else:
                await self._shell("input keyevent 4")
        except Exception as exc:  # noqa: BLE001
            log.debug("fire tv stop: %s", exc)

    async def close(self) -> None:
        await asyncio.get_running_loop().run_in_executor(None, self._device.close)


async def connect(ctx, target: Target) -> _Player:
    device = await asyncio.get_running_loop().run_in_executor(None, _connect_blocking, ctx, target.address, 15.0)
    _remember(ctx, target.address)
    return _Player(ctx, device, target.address)
