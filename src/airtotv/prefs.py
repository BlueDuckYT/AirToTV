"""The desktop app's saved settings (%APPDATA%\\AirToTV\\settings.json)."""

from __future__ import annotations

import json
import logging
import os
from pathlib import Path

from airtotv.config import StreamSettings, parse_resolution

log = logging.getLogger(__name__)

DEFAULTS: dict = {
    "device": None,
    "via": {},  # device id -> protocol the user picked, when a TV offers several
    "monitor": 0,
    "resolution": "1920x1080",
    "fps": 30,
    "bitrate_mbps": 8,
    "encoder": "auto",
    "audio": True,
    "audio_device": None,
    "audio_offset_ms": 0,
    "volume": 50,
    "start_offset": 2.0,
    "theme": "dark",  # the app's look: "dark" or "light"
    "rainbow": False,  # colours cycling round the rainbow (Interface > Rainbow)
    "rainbow_found": False,  # the Rainbow switch shows once found: click the logo 5 times
}


def path() -> Path:
    base = os.environ.get("APPDATA") or str(Path.home())
    return Path(base) / "AirToTV" / "settings.json"


def load(file: Path | None = None) -> dict:
    file = file or path()
    prefs = dict(DEFAULTS)
    try:
        saved = json.loads(file.read_text(encoding="utf-8"))
        if isinstance(saved, dict):
            prefs.update({k: v for k, v in saved.items() if k in DEFAULTS})
    except FileNotFoundError:
        pass
    except (OSError, ValueError) as exc:
        log.warning("Ignoring unreadable settings file %s: %s", file, exc)
    return prefs


def save(prefs: dict, file: Path | None = None) -> None:
    file = file or path()
    file.parent.mkdir(parents=True, exist_ok=True)
    clean = {k: prefs.get(k, v) for k, v in DEFAULTS.items()}
    tmp = file.with_suffix(".tmp")
    tmp.write_text(json.dumps(clean, indent=2), encoding="utf-8")
    os.replace(tmp, file)


def to_settings(prefs: dict) -> StreamSettings:
    """Turn the app's settings into StreamSettings, raising ValueError if any are invalid."""
    width, height = parse_resolution(str(prefs.get("resolution", DEFAULTS["resolution"])))
    mbps = float(prefs.get("bitrate_mbps", DEFAULTS["bitrate_mbps"]))
    settings = StreamSettings(
        monitor=int(prefs.get("monitor", 0)),
        fps=int(prefs.get("fps", 30)),
        width=width,
        height=height,
        video_bitrate=f"{mbps:g}M",
        encoder=str(prefs.get("encoder", "auto")),
        audio=bool(prefs.get("audio", True)),
        audio_device=prefs.get("audio_device") or None,
        audio_offset_ms=int(prefs.get("audio_offset_ms", 0)),
        audio_volume=int(prefs.get("volume", DEFAULTS["volume"])),
        start_offset=float(prefs.get("start_offset", 2.0)),
    )
    settings.validate()
    return settings
