# AirToTV

Streams a Windows desktop and system audio to an Apple TV: FFmpeg captures and encodes to HLS,
an in-memory HTTP server serves it, and pyatv tells the Apple TV to play the URL. See README.md.

- Python 3.11+, package in `src/airtotv`, tests in `tests/` (`python -m pytest`).
- Keep pure logic (FFmpeg command building, HLS store, audio pacing) free of hardware and
  network dependencies so it stays unit-testable; import pyaudiowpatch and pyatv lazily
  or only in `audio.py` / `appletv.py`.
- Keep README.md's option table in sync with `cli.py`.
