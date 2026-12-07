"""Desktop app: a pywebview window (Edge WebView2) over the streaming engine.

UiServer serves the page in ui/ and a JSON API on 127.0.0.1. The page polls
get_state() a few times a second and calls the other Api methods for actions.
All device work runs on one asyncio loop in a background thread.
"""

from __future__ import annotations

import asyncio
import base64
import collections
import concurrent.futures
import ctypes
import hmac
import json
import logging
import os
import secrets
import sys
import threading
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from urllib.parse import urlsplit

from airtotv import __version__, prefs
from airtotv import ffmpeg as ff

log = logging.getLogger(__name__)

UI_DIR = Path(__file__).parent / "ui"
TITLE = "AirToTV"


class _LogBuffer(logging.Handler):
    """Keeps recent log lines for the app's activity panel."""

    def __init__(self, size: int = 400):
        super().__init__(level=logging.INFO)
        self.setFormatter(logging.Formatter("%(message)s"))
        self._lines: collections.deque = collections.deque(maxlen=size)
        self._seq = 0
        self._lock = threading.Lock()

    def emit(self, record: logging.LogRecord) -> None:
        try:
            text = self.format(record)
        except Exception:  # noqa: BLE001
            return
        with self._lock:
            self._seq += 1
            self._lines.append({"seq": self._seq, "level": record.levelname.lower(), "text": text, "t": record.created})

    def since(self, seq: int) -> list[dict]:
        with self._lock:
            return [line for line in self._lines if line["seq"] > seq]


def _target_state(t) -> str:
    return "blocked" if t.blocked else "needs_pairing" if t.needs_pairing else "ready"


def _device_json(d, via: str | None) -> dict:
    from airtotv import targets

    t = d.target(via)
    return {
        "id": d.id,
        "ids": [x.id for x in d.targets],
        "name": d.name,
        "model": d.model,
        "address": d.address,
        "kind": d.kind,
        "kind_label": targets.KIND_LABELS.get(d.kind, d.kind),
        "tv": d.kind != "airplay",  # Macs and speakers that happen to accept AirPlay go under "others"
        "via": t.protocol,
        "via_label": targets.PROTOCOL_LABELS[t.protocol],
        "protocols": [
            {"protocol": x.protocol, "label": targets.PROTOCOL_LABELS[x.protocol], "state": _target_state(x)}
            for x in d.targets
        ],
        "paired": t.paired,
        "needs_pairing": t.needs_pairing,
        "blocked": t.blocked,
        "note": t.note,
        "pairing": targets.pairing_style(t),
    }


class Backend:
    def __init__(self, verbose: bool = False):
        self.verbose = verbose
        self._lock = threading.RLock()
        self._prefs = prefs.load()
        self.on_theme = None  # called with "dark" or "light" when the setting changes
        saved = self._prefs.get("device")
        if saved and not str(saved).split(":", 1)[0] in ("airplay", "cast", "roku", "firetv", "dlna"):
            self._prefs["device"] = f"airplay:{saved}"  # settings from before other TV types existed
        self._logs = _LogBuffer()
        logging.getLogger("airtotv").addHandler(self._logs)
        logging.getLogger("airtotv").setLevel(logging.DEBUG if verbose else logging.INFO)

        self._loop = asyncio.new_event_loop()
        self._loop_thread = threading.Thread(target=self._loop.run_forever, name="airtotv-loop", daemon=True)
        self._loop_thread.start()

        from airtotv import targets

        self._ctx = targets.Context()
        self._devices: list = []
        self._scanning = False
        self._scan_error: str | None = None

        self._ffmpeg: str | None = None
        self._ffmpeg_error: str | None = None
        self._capture_method: str | None = None
        self._encoders: list[str] | None = None
        self._monitors: list[ff.Monitor] = []
        self._monitors_rev = 0
        self._monitors_loading = False
        self._audio_devices: list | None = None
        self._audio_error: str | None = None

        self._pairing: dict = {"state": "idle"}
        self._pin_future: concurrent.futures.Future | None = None
        self._pair_task: concurrent.futures.Future | None = None

        self._session = None
        self._last_snapshot: dict | None = None

    # ---- startup -------------------------------------------------------------------

    def boot(self) -> None:
        log.info("AirToTV %s starting", __version__)
        threading.Thread(target=self._probe_system, name="probe", daemon=True).start()
        threading.Thread(target=self._probe_audio, name="probe-audio", daemon=True).start()
        self.scan()

    def _probe_system(self) -> None:
        try:
            self._ffmpeg = ff.find_ffmpeg()
            log.info("FFmpeg found")
        except ff.FFmpegError as exc:
            self._ffmpeg_error = str(exc)
            log.error(str(exc))
            self._encoders = []
            return
        self._capture_method = ff.pick_capture(self._ffmpeg, "auto")
        self.refresh_monitors()
        working = [e for e in ff.ENCODER_NAMES if ff.encoder_works(self._ffmpeg, e)]
        self._encoders = working
        if working:
            log.info("Encoders ready: %s", ", ".join(e.upper() for e in working))
        else:
            log.error("No working H.264 encoder found")

    def _probe_audio(self) -> None:
        try:
            from airtotv.audio import list_loopback_devices

            devices = list_loopback_devices()
            self._audio_devices = [
                {"name": d.name, "label": d.name.replace(" [Loopback]", ""), "default": d.is_default}
                for d in devices
            ]
            default = next((d["label"] for d in self._audio_devices if d["default"]), None)
            log.info("Audio link ready%s", f": {default}" if default else "")
        except Exception as exc:  # noqa: BLE001
            self._audio_error = str(exc)
            self._audio_devices = []
            log.error("Audio capture unavailable: %s", exc)

    def refresh_monitors(self) -> None:
        if not self._ffmpeg or self._monitors_loading:
            return
        with self._lock:
            self._monitors_loading = True
        try:
            if self._capture_method == "ddagrab":
                monitors = ff.probe_monitors(self._ffmpeg)
            else:
                monitors = []
            with self._lock:
                self._monitors = monitors
                self._monitors_rev += 1
            log.info("Displays found: %d", len(monitors))
        finally:
            self._monitors_loading = False

    # ---- TVs -------------------------------------------------------------------------

    def _run(self, coro) -> concurrent.futures.Future:
        return asyncio.run_coroutine_threadsafe(coro, self._loop)

    def scan(self) -> None:
        with self._lock:
            if self._scanning:
                return
            self._scanning = True
            self._scan_error = None
        self._run(self._scan())

    async def _scan(self) -> None:
        from airtotv import targets

        try:
            log.info("Scanning the network for TVs")
            devices = await targets.discover(self._ctx, timeout=5)
            with self._lock:
                self._devices = devices
                if self._device(self._prefs.get("device")) is None:
                    tvs = [d for d in devices if d.kind != "airplay"]
                    if len(tvs) == 1:
                        self._prefs["device"] = tvs[0].id
                        self._save_prefs()
            tvs = [f"{d.name} ({targets.KIND_LABELS.get(d.kind, d.kind)})" for d in devices if d.kind != "airplay"]
            log.info("TVs found: %s", ", ".join(tvs) if tvs else "none")
        except Exception as exc:  # noqa: BLE001
            self._scan_error = str(exc)
            log.error("Scan failed: %s", exc)
        finally:
            self._scanning = False

    def _device(self, device_id: str | None):
        """The device with this id; any of its protocols' ids matches, as the best protocol can change."""
        if not device_id:
            return None
        with self._lock:
            return next((d for d in self._devices if device_id in {d.id, *(t.id for t in d.targets)}), None)

    def _via(self, device) -> str | None:
        saved = self._prefs.get("via")
        if not isinstance(saved, dict):
            return None
        for key in (device.id, *(t.id for t in device.targets)):
            protocol = saved.get(key)
            if protocol and any(t.protocol == protocol for t in device.targets):
                return protocol
        return None

    # ---- pairing -------------------------------------------------------------------

    def pair(self, device_id: str, protocol: str | None = None) -> dict:
        from airtotv import targets

        device = self._device(device_id)
        if device is None:
            return {"ok": False, "error": "That device is no longer on the network. Scan again."}
        if protocol:
            target = device.target(protocol)
        else:
            chosen = device.target(self._via(device))
            target = chosen if chosen.needs_pairing else next((t for t in device.targets if t.needs_pairing), chosen)
        style = targets.pairing_style(target)
        if style is None:
            return {"ok": False, "error": f"{target.name} needs no pairing over {targets.PROTOCOL_LABELS[target.protocol]}."}
        with self._lock:
            if self._pairing.get("state") in ("starting", "need_pin", "verifying", "confirm"):
                return {"ok": False, "error": "Already pairing."}
            self._pin_future = concurrent.futures.Future()
            self._pairing = {
                "state": "confirm" if style == "confirm" else "starting",
                "style": style,
                "device": target.name,
                "id": device.id,
                "protocol": target.protocol,
                "protocol_label": targets.PROTOCOL_LABELS[target.protocol],
                "note": target.note,
            }
            task = self._run(self._pair(target, self._pin_future))
            self._pair_task = task
        return {"ok": True}

    async def _pair(self, target, pin_future: concurrent.futures.Future) -> None:
        from airtotv import targets

        def read_pin() -> str:
            self._pairing["state"] = "need_pin"
            return pin_future.result(timeout=300)

        try:
            log.info("Pairing with %s over %s", target.name, targets.PROTOCOL_LABELS[target.protocol])
            await targets.pair(self._ctx, target, read_pin)
            self._pairing = {**self._pairing, "state": "done"}
            log.info("Paired with %s", target.name)
            await self._scan_after_pairing()
        except (concurrent.futures.CancelledError, asyncio.CancelledError):
            self._pairing = {"state": "idle"}
            log.info("Pairing cancelled")
        except Exception as exc:  # noqa: BLE001
            message = str(exc) or "Pairing failed. Check the code and try again."
            self._pairing = {**self._pairing, "state": "error", "error": message}
            log.error("Pairing failed: %s", message)

    async def _scan_after_pairing(self) -> None:
        with self._lock:
            self._scanning = True
        await self._scan()

    def submit_pin(self, pin: str) -> dict:
        pin = "".join(ch for ch in str(pin) if ch.isdigit())
        future = self._pin_future
        if not pin or future is None or future.done():
            return {"ok": False, "error": "Enter the code shown on the TV."}
        self._pairing = {**self._pairing, "state": "verifying"}
        future.set_result(pin)
        return {"ok": True}

    def cancel_pair(self) -> None:
        future = self._pin_future
        if future is not None and not future.done():
            future.cancel()
        task = self._pair_task
        if task is not None and not task.done() and self._pairing.get("style") == "confirm":
            task.cancel()  # a Fire TV waits on the TV's prompt, not on a PIN
        self._pairing = {"state": "idle"}

    # ---- streaming -----------------------------------------------------------------

    def start(self, settings: dict) -> dict:
        from airtotv import targets
        from airtotv.streamer import StreamSession

        self.save_settings(settings)
        with self._lock:
            if self._session is not None and not self._session.finished:
                return {"ok": False, "error": "Already streaming."}
            device = self._device(self._prefs.get("device"))
            if device is None:
                return {"ok": False, "error": "Choose a TV first."}
            if not self._ffmpeg:
                return {"ok": False, "error": self._ffmpeg_error or "FFmpeg is still loading."}
            target = device.target(self._via(device))
            label = targets.PROTOCOL_LABELS[target.protocol]
            if target.blocked:
                return {"ok": False, "error": f"{target.name} blocks {label} from this PC. {target.note}".strip()}
            if target.needs_pairing:
                return {"ok": False, "needs_pairing": True, "error": f"{target.name} needs pairing first."}
            try:
                stream_settings = prefs.to_settings(self._prefs)
            except ValueError as exc:
                return {"ok": False, "error": str(exc)}
            known = next((m for m in self._monitors if m.index == stream_settings.monitor), None)
            if known is not None:
                stream_settings.monitor_location = known.location  # saves probing it again
            if self._encoders is not None and stream_settings.encoder != "auto" \
                    and stream_settings.encoder not in self._encoders:
                stream_settings.encoder = "auto"
            session = StreamSession(stream_settings, target, self._ctx, self._ffmpeg, self.verbose)
            self._session = session
            self._last_snapshot = None
        log.info("Streaming to %s via %s", target.name, label)
        future = self._run(session.run())
        future.add_done_callback(lambda f: f.cancelled() or f.exception())  # errors live in session.error
        return {"ok": True}

    def stop(self) -> None:
        session = self._session
        if session is not None:
            session.request_stop()

    @property
    def theme(self) -> str:
        return "light" if self._prefs.get("theme") == "light" else "dark"

    def save_settings(self, settings: dict) -> None:
        if not isinstance(settings, dict):
            return
        with self._lock:
            old_theme = self.theme
            for key in prefs.DEFAULTS:
                if key in settings:
                    self._prefs[key] = settings[key]
            self._save_prefs()
        if self.theme != old_theme and self.on_theme:
            self.on_theme(self.theme)

    def _save_prefs(self) -> None:
        try:
            prefs.save(self._prefs)
        except OSError as exc:
            log.warning("Could not save settings: %s", exc)

    # ---- state for the page ----------------------------------------------------------

    def state(self, log_seq: int = 0) -> dict:
        session = self._session
        stream = session.snapshot() if session is not None else {"state": "idle"}
        with self._lock:
            devices = [_device_json(d, self._via(d)) for d in self._devices]
            return {
                "version": __version__,
                "system": {
                    "ffmpeg": bool(self._ffmpeg),
                    "ffmpeg_error": self._ffmpeg_error,
                    "capture": self._capture_method,
                    "encoders": self._encoders,
                    "audio_devices": self._audio_devices,
                    "audio_error": self._audio_error,
                },
                "devices": devices,
                "scanning": self._scanning,
                "scan_error": self._scan_error,
                "monitors_rev": self._monitors_rev,
                "monitors_loading": self._monitors_loading,
                "pairing": dict(self._pairing),
                "stream": stream,
                "prefs": dict(self._prefs),
                "logs": self._logs.since(int(log_seq or 0)),
            }

    def monitors(self) -> list[dict]:
        with self._lock:
            return [
                {
                    "index": m.index,
                    "width": m.width,
                    "height": m.height,
                    "thumb": "data:image/png;base64," + base64.b64encode(m.thumbnail_png).decode("ascii"),
                }
                for m in self._monitors
            ]

    def shutdown(self) -> None:
        session = self._session
        if session is not None and not session.finished:
            session.request_stop()
            for _ in range(80):
                if session.finished:
                    break
                threading.Event().wait(0.1)
        self.cancel_pair()
        self._loop.call_soon_threadsafe(self._loop.stop)


class Api:
    """Methods the page can call: POST /api/<name> with a JSON list of arguments."""

    def __init__(self, backend: Backend):
        self._backend = backend

    def ui_ready(self):
        log.info("Interface online")

    def report_error(self, message):
        log.warning("Interface error: %s", str(message)[:500])

    def get_state(self, log_seq=0):
        return self._backend.state(log_seq)

    def get_monitors(self):
        return self._backend.monitors()

    def refresh_monitors(self):
        threading.Thread(target=self._backend.refresh_monitors, daemon=True).start()

    def scan(self):
        self._backend.scan()

    def pair(self, device_id, protocol=None):
        return self._backend.pair(device_id, protocol)

    def submit_pin(self, pin):
        return self._backend.submit_pin(pin)

    def cancel_pair(self):
        self._backend.cancel_pair()

    def start(self, settings):
        return self._backend.start(settings or {})

    def stop(self):
        self._backend.stop()

    def save_settings(self, settings):
        self._backend.save_settings(settings or {})


API_METHODS = {
    "ui_ready", "report_error", "get_state", "get_monitors", "refresh_monitors", "scan",
    "pair", "submit_pin", "cancel_pair", "start", "stop", "save_settings",
}
UI_TYPES = {".html": "text/html; charset=utf-8", ".css": "text/css; charset=utf-8",
            ".js": "text/javascript; charset=utf-8", ".png": "image/png", ".ico": "image/x-icon"}


class UiServer:
    """Serves the page and its API on 127.0.0.1 only.

    API calls need the per-launch token in an X-AirToTV-Token header. A custom header
    can't be sent cross-origin without a CORS preflight, which this server never
    approves, so other web pages open in a browser can't drive the app.
    """

    def __init__(self, api: Api):
        self.token = secrets.token_urlsafe(24)
        server = self

        class Handler(BaseHTTPRequestHandler):
            protocol_version = "HTTP/1.1"

            def log_message(self, fmt, *args):  # noqa: N802
                pass

            def _send(self, code: int, body: bytes, content_type: str) -> None:
                self.send_response(code)
                self.send_header("Content-Type", content_type)
                self.send_header("Content-Length", str(len(body)))
                self.send_header("Cache-Control", "no-store")
                self.end_headers()
                self.wfile.write(body)

            def do_GET(self):  # noqa: N802
                name = urlsplit(self.path).path.lstrip("/") or "index.html"
                path = (UI_DIR / name).resolve()
                if path.parent != UI_DIR.resolve() or path.suffix not in UI_TYPES or not path.is_file():
                    self._send(404, b"not found", "text/plain")
                    return
                self._send(200, path.read_bytes(), UI_TYPES[path.suffix])

            def do_POST(self):  # noqa: N802
                length = int(self.headers.get("Content-Length") or 0)
                raw = self.rfile.read(length) if length else b"[]"
                path = urlsplit(self.path).path
                if not hmac.compare_digest(self.headers.get("X-AirToTV-Token", ""), server.token):
                    self._send(403, b"{}", "application/json")
                    return
                name = path.removeprefix("/api/")
                if not path.startswith("/api/") or name not in API_METHODS:
                    self._send(404, b"{}", "application/json")
                    return
                try:
                    args = json.loads(raw or b"[]")
                    result = getattr(api, name)(*(args if isinstance(args, list) else [args]))
                    body = json.dumps({"ok": True, "value": result}).encode()
                except Exception as exc:  # noqa: BLE001
                    log.exception("API call %s failed", name)
                    body = json.dumps({"ok": False, "error": str(exc)}).encode()
                self._send(200, body, "application/json")

        self._httpd = ThreadingHTTPServer(("127.0.0.1", 0), Handler)
        self._httpd.daemon_threads = True
        threading.Thread(target=self._httpd.serve_forever, name="ui-server", daemon=True).start()

    @property
    def url(self) -> str:
        return f"http://127.0.0.1:{self._httpd.server_address[1]}/index.html?token={self.token}"

    def stop(self) -> None:
        self._httpd.shutdown()
        self._httpd.server_close()


def _style_window(theme: str = "dark") -> None:
    """Title bar in the app's colours and its icon (Windows 11). Best effort: purely cosmetic."""
    if sys.platform != "win32":
        return
    try:
        user32, dwm = ctypes.windll.user32, ctypes.windll.dwmapi
        hwnd = user32.FindWindowW(None, TITLE)
        if not hwnd:
            return
        # 20: dark mode, 35: caption colour, 36: caption text (COLORREF is BGR)
        colours = ((20, 0), (35, 0x00FDF8F4), (36, 0x0046281B)) if theme == "light" else (  # #F4F8FD / #1B2846
            (20, 1), (35, 0x00271108), (36, 0x00FFE3C8))  # #081127 / #C8E3FF
        for attribute, value in colours:
            v = ctypes.c_int(value)
            dwm.DwmSetWindowAttribute(hwnd, attribute, ctypes.byref(v), ctypes.sizeof(v))
        icon_path = UI_DIR / "logo.ico"
        if icon_path.exists():
            user32.LoadImageW.restype = ctypes.c_void_p
            for which, size in ((1, 256), (0, 32)):  # ICON_BIG, ICON_SMALL
                icon = user32.LoadImageW(None, str(icon_path), 1, size, size, 0x10)  # IMAGE_ICON, LR_LOADFROMFILE
                if icon:
                    user32.SendMessageW(hwnd, 0x80, which, ctypes.c_void_p(icon))  # WM_SETICON
    except Exception as exc:  # noqa: BLE001
        log.debug("window styling skipped: %s", exc)


def main(verbose: bool = False) -> int:
    if sys.stderr is not None:
        logging.basicConfig(level=logging.WARNING, format="%(asctime)s %(levelname)s %(name)s: %(message)s")
    try:
        import webview
    except ImportError:
        print("The desktop app needs pywebview: pip install pywebview", file=sys.stderr)
        return 1
    if sys.platform == "win32":
        try:  # own taskbar entry and icon instead of Python's
            ctypes.windll.shell32.SetCurrentProcessExplicitAppUserModelID("AirToTV.App")
        except Exception:  # noqa: BLE001
            pass

    backend = Backend(verbose=verbose)
    ui = UiServer(Api(backend))
    url = f"{ui.url}&theme={backend.theme}"  # so the page starts in the right look, before its first poll
    if os.environ.get("AIRTOTV_PRINT_URL"):  # for testing the page in a browser
        print(url, flush=True)
    window = webview.create_window(
        TITLE,
        url=url,
        width=1280,
        height=820,
        min_size=(1060, 700),
        background_color="#EDF3FA" if backend.theme == "light" else "#050B1A",
    )
    backend.on_theme = _style_window
    window.events.shown += lambda *_: _style_window(backend.theme)
    window.events.closing += lambda *_: backend.shutdown()
    backend.boot()
    webview.start(debug=verbose)
    backend.shutdown()
    ui.stop()
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
