"""Apple TV discovery, pairing and playback, using pyatv.

Pairing credentials are stored by pyatv in ~/.pyatv.conf, so pairing is a one-time step.
"""

from __future__ import annotations

import asyncio
import logging
import time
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


class PlaybackWatch:
    """Decides, from successive /playback-info polls, whether AirPlay playback has ended.

    Each poll is "playing" (the reply has a duration), "idle" (a reply without one) or
    "unavailable" (HTTP 500). tvOS answers 500 while its player is still loading a URL, so
    before playback starts both idle and unavailable just mean "not yet", up to start_timeout.
    Once playing, a few polls in a row without playback mean it was stopped on the TV.
    """

    def __init__(self, start_timeout: float = 30.0, end_after: int = 3, clock=time.monotonic):
        self.start_timeout = start_timeout
        self.end_after = end_after
        self._clock = clock
        self._t0 = clock()
        self.started = False
        self._misses = 0

    def ended(self, status: str) -> bool:
        if status == "playing":
            self.started, self._misses = True, 0
            return False
        if not self.started:
            return self._clock() - self._t0 > self.start_timeout
        self._misses += 1
        return self._misses >= self.end_after


async def _wait_for_media_to_end(player) -> None:
    """Replacement for pyatv's AirPlayPlayer._wait_for_media_to_end that tolerates tvOS's
    HTTP 500 replies to /playback-info while a stream is still loading (pyatv aborts on the first)."""
    from pyatv.support.http import decode_bplist_from_body

    watch = PlaybackWatch()
    while True:
        try:
            resp = await player.rtsp.connection.get("/playback-info")
        except atv_errors.HttpError as exc:
            log.debug("playback-info: %s", exc)
            status = "unavailable"
        except (RuntimeError, atv_errors.ConnectionLostError):
            log.debug("AirPlay connection closed; assuming playback stopped")
            return
        else:
            info = decode_bplist_from_body(resp) if resp.body else {}
            if "error" in info:
                err = info["error"]
                raise atv_errors.PlaybackError(
                    f"got error {err.get('code', 'unknown')} ({err.get('domain', 'unknown domain')}) when playing video"
                )
            status = "playing" if "duration" in info else "idle"
        if watch.ended(status):
            if not watch.started:
                raise AppleTvError(
                    f"The Apple TV accepted the stream but never started playing it ({watch.start_timeout:.0f} s). "
                    "tvOS 26 has a known bug that stops AirPlay video URLs from non-Apple apps from playing "
                    "(pyatv issue #2906); until Apple or pyatv fixes it, stream to another device."
                )
            return
        await asyncio.sleep(1)


# ---- tvOS 18+ URL playback: queue the URL over a remote-control stream ---------------------
#
# tvOS 18 and later accept AirPlay's POST /play but never play the URL, answering every
# GET /playback-info with HTTP 500 (pyatv issue #2906). What works instead (as in
# node-appletv-remote, verified on tvOS 26.6): after the usual AirPlay 2 SETUP and RECORD,
# SETUP a type-130 remote-control stream and send plist commands as POST /command on the same
# encrypted connection: insertPlayQueueItem, setProperty(actionAtItemEnd), setRate(1). The TV
# then pushes playbackState events (loading, playing, paused, stopped) on the event channel.

REMOTE_CONTROL_STREAM = 130
REMOTE_CONTROL_CLIENT_TYPE = "A6B27562-B43A-4F2D-B75F-82391E250194"
BPLIST = "application/x-apple-binary-plist"


def command_body(command: dict) -> bytes:
    """A /command request body: the command is a binary plist nested in {params: {data: ...}}."""
    import plistlib

    inner = plistlib.dumps(command, fmt=plistlib.FMT_BINARY)
    return plistlib.dumps({"params": {"data": inner}}, fmt=plistlib.FMT_BINARY)


def decode_event(body: bytes) -> dict | None:
    """The command dict inside an event-channel message, or None if it carries none."""
    import plistlib

    try:
        outer = plistlib.loads(body)
        data = outer.get("params", {}).get("data") if isinstance(outer, dict) else None
        if not isinstance(data, (bytes, bytearray)):
            return None
        inner = plistlib.loads(bytes(data))
        return inner if isinstance(inner, dict) else None
    except Exception:  # noqa: BLE001 - not a plist we understand
        return None


def queue_item(url: str, position: float = 0.0) -> dict:
    import uuid

    item = {"uuid": str(uuid.uuid4()).upper(), "mediaType": "file", "Content-Location": url}
    if position:
        # tvOS reads the start as a CMTime; Start-Position-Seconds is ignored.
        item["Start-Position"] = {"value": int(round(position * 1000)), "timescale": 1000, "flags": 1, "epoch": 0}
    return item


class QueueWatch:
    """Turns pushed playbackState names into "has playback ended?" decisions."""

    def __init__(self, start_timeout: float = 30.0, clock=time.monotonic):
        self.start_timeout = start_timeout
        self._clock = clock
        self._t0 = clock()
        self.started = False
        self.state = "loading"

    def update(self, name: str) -> bool:
        """Record a pushed state; True once playback has ended."""
        self.state = name
        if name in ("playing", "paused"):
            self.started = True
            return False
        if name == "stopped":
            if not self.started:
                raise AppleTvError("The Apple TV stopped the stream before it started playing.")
            return True
        return False

    def timed_out(self) -> bool:
        return not self.started and self._clock() - self._t0 > self.start_timeout


def _event_channel_class():
    from pyatv.protocols.airplay.channels import EventChannel
    from pyatv.support.http import HttpResponse

    class WatchingEventChannel(EventChannel):
        """pyatv's event channel, which only acknowledges messages, plus a queue of their contents."""

        def __init__(self, *args, **kwargs):
            super().__init__(*args, **kwargs)
            self.events: asyncio.Queue = asyncio.Queue()

        def handle_received(self) -> None:
            while self.buffer:
                try:
                    request, _, self.buffer = self.parse_request(self.buffer)
                    if request is None:
                        break
                    headers = {"Content-Length": "0", "Audio-Latency": "0"}
                    for key in ("Server", "CSeq"):
                        if key in request.headers:
                            headers[key] = request.headers[key]
                    self.send(self.format_response(
                        HttpResponse(request.protocol, request.version, 200, "OK", headers, b"")
                    ))
                    body = request.body if isinstance(request.body, bytes) else str(request.body or "").encode()
                    event = decode_event(body) if body else None
                    if event is not None:
                        log.debug("AirPlay event: %s", event)
                        self.events.put_nowait(event)
                except Exception:  # noqa: BLE001
                    log.exception("Failed to handle message on event channel")

        def connection_lost(self, exc) -> None:
            super().connection_lost(exc)
            self.events.put_nowait({"type": "_closed"})

    return WatchingEventChannel


async def _send_command(rtsp, stream_id, session_id: str, command: dict):
    cseq = rtsp.cseq
    rtsp.cseq += 1
    return await rtsp.connection.send_and_receive(
        "POST",
        "/command",
        protocol="HTTP/1.1",
        user_agent="AirPlay/550.10",
        content_type=BPLIST,
        headers={
            "CSeq": cseq,
            "DACP-ID": rtsp.dacp_id,
            "Active-Remote": rtsp.active_remote,
            "Client-Instance": rtsp.dacp_id,
            "X-Apple-ProtocolVersion": "1",
            "X-Apple-Session-ID": session_id,
            "X-Apple-StreamID": str(stream_id),
        },
        body=command_body(command),
    )


async def _queue_url(stream, timing_port: int, url: str, position: float) -> asyncio.Queue:
    """Start playback of `url` on an AirPlayV2 stream protocol; returns its event queue."""
    import uuid

    from pyatv.support.http import decode_bplist_from_body

    await stream._setup_base(timing_port)
    await stream.start_feedback()
    await stream.rtsp.record()
    resp = await stream.rtsp.setup(body={"streams": [{
        "type": REMOTE_CONTROL_STREAM,
        "controlType": 1,
        "channelID": str(uuid.uuid4()).upper(),
        "clientUUID": str(uuid.uuid4()).upper(),
        "clientTypeUUID": REMOTE_CONTROL_CLIENT_TYPE,
    }]})
    streams = decode_bplist_from_body(resp).get("streams") or [{}]
    stream_id = streams[0].get("streamID")
    if stream_id is None:
        raise AppleTvError("The Apple TV did not open a remote-control stream for playback.")
    session_id = str(uuid.uuid4()).upper()
    log.debug("AirPlay remote-control stream %s", stream_id)
    for command in (
        {"type": "insertPlayQueueItem", "item": queue_item(url, position)},
        {"type": "setProperty", "property": "actionAtItemEnd", "value": 1},
        {"type": "setRate", "rate": 1.0},
    ):
        await _send_command(stream.rtsp, stream_id, session_id, command)
    channel = stream.event_channel.get_protocol() if stream.event_channel else None
    events = getattr(channel, "events", None)
    if events is None:
        raise AppleTvError("AirPlay event channel is not being watched.")
    return events


async def _wait_for_events(events: asyncio.Queue, watch: QueueWatch) -> None:
    from pyatv import exceptions

    while True:
        try:
            event = await asyncio.wait_for(events.get(), timeout=1.0)
        except asyncio.TimeoutError:
            if watch.timed_out():
                raise AppleTvError(
                    f"The Apple TV queued the stream but did not start playing it within {watch.start_timeout:.0f} "
                    "seconds. Check that it can reach this PC on the stream's port."
                ) from None
            continue
        kind = event.get("type")
        if kind == "_closed":
            log.debug("AirPlay event channel closed; assuming playback stopped")
            return
        if kind == "error":
            err = event.get("error") or event
            raise exceptions.PlaybackError(f"Playback error {err.get('code', '?')} ({err.get('domain', '?')})")
        if kind == "playbackState" and isinstance(event.get("name"), str):
            log.debug("Apple TV playback state: %s", event["name"])
            if watch.update(event["name"]):
                return


async def _play_url(player, url: str, position: float = 0) -> None:
    """Replacement for pyatv's AirPlayPlayer.play_url on AirPlay 2 receivers."""
    from pyatv.protocols.airplay.player import timing_server
    from pyatv.protocols.raop.protocols.airplayv2 import AirPlayV2

    if not isinstance(player.stream_protocol, AirPlayV2):
        return await _original_play_url(player, url, position)
    async with timing_server(player.rtsp) as server:
        events = await _queue_url(player.stream_protocol, server.port, url, position)
        await _wait_for_events(events, QueueWatch())


_patched = False
_original_play_url = None


def _patch_pyatv() -> None:
    global _patched, _original_play_url
    if _patched:
        return
    try:
        from pyatv.protocols.airplay.player import AirPlayPlayer
        from pyatv.protocols.raop.protocols import airplayv2
    except ImportError:  # pyatv moved things around; fall back to its own behaviour
        log.debug("could not patch pyatv's AirPlay player")
        return
    _original_play_url = AirPlayPlayer.play_url
    AirPlayPlayer.play_url = _play_url
    AirPlayPlayer._wait_for_media_to_end = _wait_for_media_to_end  # AirPlay 1 receivers
    airplayv2.EventChannel = _event_channel_class()  # used by AirPlayV2._setup_base
    _patched = True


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
        _patch_pyatv()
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
