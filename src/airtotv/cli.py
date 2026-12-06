"""Command-line interface: airtotv scan | pair | stream | preview | audio-devices | doctor."""

from __future__ import annotations

import argparse
import asyncio
import logging
import sys

from airtotv import __version__
from airtotv.config import DEFAULT_PORT, ENCODERS, StreamSettings, parse_resolution


def _add_stream_options(p: argparse.ArgumentParser) -> None:
    g = p.add_argument_group("video")
    g.add_argument("--monitor", type=int, default=0, help="monitor index to capture, 0 = primary (default 0)")
    g.add_argument("--fps", type=int, default=30, help="frames per second (default 30)")
    g.add_argument("--resolution", default="1920x1080", help="output size, e.g. 1280x720 (default 1920x1080)")
    g.add_argument("--bitrate", default="8M", help="video bitrate, e.g. 6M (default 8M)")
    g.add_argument("--encoder", choices=ENCODERS, default="auto", help="H.264 encoder (default: first that works)")
    g.add_argument("--capture", choices=("auto", "ddagrab", "gdigrab"), default="auto",
                   help="screen capture method (default: ddagrab when available)")
    a = p.add_argument_group("audio")
    a.add_argument("--no-audio", action="store_true", help="do not send system audio")
    a.add_argument("--audio-device", help="output device to capture (part of its name); default: the default device")
    a.add_argument("--audio-offset", type=int, default=0, metavar="MS",
                   help="delay audio by this many milliseconds (negative = earlier) to fix lip sync")
    a.add_argument("--audio-bitrate", default="160k", help="AAC bitrate (default 160k)")
    n = p.add_argument_group("streaming")
    n.add_argument("--port", type=int, default=DEFAULT_PORT, help=f"HTTP port the Apple TV pulls from (default {DEFAULT_PORT})")
    n.add_argument("--segment", type=int, default=1, help="HLS segment length in seconds (default 1)")
    n.add_argument("--start-offset", type=float, default=2.0,
                   help="seconds behind live the TV starts playing; lower = less delay, more stutter (default 2)")
    p.add_argument("--ffmpeg", help="path to ffmpeg.exe (default: search PATH)")


def _settings(args) -> StreamSettings:
    width, height = parse_resolution(args.resolution)
    s = StreamSettings(
        monitor=args.monitor,
        fps=args.fps,
        width=width,
        height=height,
        video_bitrate=args.bitrate,
        audio_bitrate=args.audio_bitrate,
        encoder=args.encoder,
        capture=args.capture,
        audio=not args.no_audio,
        audio_device=args.audio_device,
        audio_offset_ms=args.audio_offset,
        segment_seconds=args.segment,
        start_offset=args.start_offset,
        port=args.port,
    )
    s.validate()
    return s


async def _cmd_scan(args) -> int:
    from airtotv import appletv

    storage = await appletv.open_storage()
    devices = await appletv.scan(storage, timeout=args.timeout)
    if not devices:
        print("No AirPlay devices found.")
        return 1
    for d in devices:
        kind = "Apple TV" if d.is_apple_tv else "other AirPlay device"
        state = "paired" if d.paired else f"pairing: {d.pairing.name.lower()}"
        print(f"{d.name}\n  {kind}, {d.model}\n  address {d.address}, id {d.identifier}, {state}")
    return 0


async def _cmd_pair(args) -> int:
    from airtotv import appletv
    from airtotv.streamer import looks_like_ip

    storage = await appletv.open_storage()
    host = args.device if looks_like_ip(args.device) else None
    device = appletv.select(await appletv.scan(storage, host=host), args.device)
    print(f"Pairing with {device.name}. A PIN should appear on the TV.")

    def read_pin() -> str:
        while True:
            pin = input("PIN shown on the TV: ").strip()
            if pin.isdigit():
                return pin
            print("Enter the digits only.")

    await appletv.pair(storage, device, read_pin)
    print(f"Paired with {device.name}. You can now run: airtotv stream")
    return 0


async def _cmd_stream(args) -> int:
    from airtotv import ffmpeg, streamer

    settings = _settings(args)
    await streamer.stream(settings, args.device, ffmpeg.find_ffmpeg(args.ffmpeg), args.verbose)
    return 0


async def _cmd_preview(args) -> int:
    from airtotv import ffmpeg, streamer

    settings = _settings(args)
    await streamer.preview(settings, ffmpeg.find_ffmpeg(args.ffmpeg), args.verbose)
    return 0


async def _cmd_audio_devices(args) -> int:
    from airtotv.audio import list_loopback_devices

    for d in list_loopback_devices():
        mark = "*" if d.is_default else " "
        print(f"{mark} {d.name}  ({d.sample_rate} Hz, {d.channels} ch)")
    print("* = default output device")
    return 0


async def _cmd_doctor(args) -> int:
    from airtotv import ffmpeg

    ok = True
    try:
        path = ffmpeg.find_ffmpeg(args.ffmpeg)
        print(f"[ok]   FFmpeg: {path}")
    except ffmpeg.FFmpegError as exc:
        print(f"[fail] {exc}")
        return 1
    if ffmpeg.has_filter(path, "ddagrab"):
        print("[ok]   ddagrab screen capture (Desktop Duplication)")
    else:
        print("[warn] no ddagrab; falling back to gdigrab (slower). Update FFmpeg to 6.0+.")
    working = [e for e in ffmpeg.ENCODER_NAMES if ffmpeg.encoder_works(path, e)]
    for e in ffmpeg.ENCODER_NAMES:
        print(f"[{'ok' if e in working else '--'}]   encoder {e} ({ffmpeg.ENCODER_NAMES[e]})")
    if not working:
        ok = False
    try:
        from airtotv.audio import choose_device, list_loopback_devices

        dev = choose_device(list_loopback_devices(), None)
        print(f"[ok]   audio loopback: {dev.name} ({dev.sample_rate} Hz, {dev.channels} ch)")
    except Exception as exc:  # noqa: BLE001
        print(f"[fail] audio: {exc}")
        ok = False
    try:
        from importlib.metadata import PackageNotFoundError, version

        print(f"[ok]   pyatv {version('pyatv')}")
    except PackageNotFoundError:
        print("[fail] pyatv is not installed")
        ok = False
    return 0 if ok else 1


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(prog="airtotv", description="Stream your Windows desktop and audio to an Apple TV.")
    parser.add_argument("--version", action="version", version=f"airtotv {__version__}")
    parser.add_argument("-v", "--verbose", action="store_true", help="show detailed logs, including FFmpeg's")
    sub = parser.add_subparsers(dest="command", required=True)

    p = sub.add_parser("scan", help="list Apple TVs and other AirPlay devices on the network")
    p.add_argument("--timeout", type=float, default=5, help="seconds to search (default 5)")
    p.set_defaults(func=_cmd_scan)

    p = sub.add_parser("pair", help="pair with an Apple TV (one time; enter the PIN shown on the TV)")
    p.add_argument("--device", help="Apple TV name, identifier or IP (default: the only Apple TV found)")
    p.set_defaults(func=_cmd_pair)

    p = sub.add_parser("stream", help="stream the screen and system audio to an Apple TV")
    p.add_argument("--device", help="Apple TV name, identifier or IP (default: the only Apple TV found)")
    _add_stream_options(p)
    p.set_defaults(func=_cmd_stream)

    p = sub.add_parser("preview", help="capture and serve the stream without an Apple TV, to test in VLC/Safari")
    _add_stream_options(p)
    p.set_defaults(func=_cmd_preview)

    p = sub.add_parser("audio-devices", help="list output devices whose audio can be captured")
    p.set_defaults(func=_cmd_audio_devices)

    p = sub.add_parser("doctor", help="check FFmpeg, encoders, audio capture and pyatv")
    p.add_argument("--ffmpeg", help="path to ffmpeg.exe")
    p.set_defaults(func=_cmd_doctor)
    return parser


def main(argv: list[str] | None = None) -> int:
    for stream in (sys.stdout, sys.stderr):
        if hasattr(stream, "reconfigure"):
            stream.reconfigure(errors="replace")  # device names can contain characters the console lacks
    args = build_parser().parse_args(argv)
    logging.basicConfig(
        level=logging.DEBUG if args.verbose else logging.WARNING,
        format="%(asctime)s %(levelname)-7s %(name)s: %(message)s",
        datefmt="%H:%M:%S",
    )
    if not args.verbose:
        logging.getLogger("airtotv").setLevel(logging.INFO)
    try:
        return asyncio.run(args.func(args))
    except KeyboardInterrupt:
        print("\nStopped.")
        return 0
    except ValueError as exc:
        print(f"error: {exc}", file=sys.stderr)
        return 2
    except RuntimeError as exc:  # our own *Error classes all derive from RuntimeError
        print(f"error: {exc}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    raise SystemExit(main())
