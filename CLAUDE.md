# AirToTV

Streams a Windows desktop and system audio to a TV: FFmpeg captures and encodes to HLS, an
in-memory HTTP server serves it, and a protocol driver tells the TV to play the URL. Drivers in
`src/airtotv/targets/`: AirPlay (pyatv), Google Cast (pychromecast), Roku ECP, Fire TV (adb-shell
+ VLC) and DLNA. The desktop app (`gui.py` + `ui/`) is a pywebview window over a token-protected
local HTTP API. See README.md.

- Python 3.11+, package in `src/airtotv`, tests in `tests/` (`python -m pytest`).
- Keep pure logic (FFmpeg command building, HLS store, audio pacing, SSDP/SOAP parsing, device
  grouping) free of hardware and network dependencies so it stays unit-testable; import
  pyaudiowpatch, pyatv, pychromecast and adb_shell lazily, inside the module that needs them.
- Every driver module provides `discover`, `connect` (returns a player with `play/stop/close`),
  optional `pair`, and `PAIRING` ("pin", "confirm" or None). Register new ones in `targets.PROTOCOLS`.
- Keep README.md's option table in sync with `cli.py`.
- UI changes can be previewed in a browser with `ui/index.html?demo` (fake backend in `ui/demo.js`);
  keep demo.js's state shape in step with `gui.Backend.state()`.
