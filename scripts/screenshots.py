"""Render the showcase pictures in docs/screenshots from the UI's demo mode.

    .venv\\Scripts\\python scripts\\screenshots.py

Serves the repository, opens the demo UI in headless Microsoft Edge over the DevTools
protocol and captures each state in real time (1280x820, the app's window size, at 2x for
sharp images). Then it puts each one in a Windows window frame with the app icon
(docs/screenshots/framed) and makes a 1920x1080 banner (airtotv-hero.png), using
scripts/showcase.html.
"""

from __future__ import annotations

import asyncio
import base64
import functools
import http.server
import json
import os
import socket
import subprocess
import tempfile
import threading
from pathlib import Path

import aiohttp

ROOT = Path(__file__).resolve().parent.parent
OUT = ROOT / "docs" / "screenshots"
FRAMED = OUT / "framed"
EDGE = Path(os.environ.get("PROGRAMFILES(X86)", r"C:\Program Files (x86)")) / "Microsoft/Edge/Application/msedge.exe"
WIDTH, HEIGHT, SCALE = 1280, 820, 2

# name, demo query, seconds to wait after the page loads
SHOTS = [
    ("airtotv-0-boot", "", 1.6),
    ("airtotv-1-ready", "&ready", 5.5),
    ("airtotv-2-streaming", "&live", 5.5),
    ("airtotv-3-apple-tv-pin", "&pair", 5.0),
    ("airtotv-4-fire-tv-approve", "&fire", 4.6),
]
HERO_SHOT = "airtotv-2-streaming"
FRAME_PAD = 80  # background around the 1280x852 window (820 + the 32 px title bar)


def free_port() -> int:
    with socket.socket() as s:
        s.bind(("127.0.0.1", 0))
        return s.getsockname()[1]


class QuietHandler(http.server.SimpleHTTPRequestHandler):
    def log_message(self, *args):
        pass


async def cdp(ws, counter=[0], **msg):
    counter[0] += 1
    msg["id"] = counter[0]
    await ws.send_str(json.dumps(msg))
    async for frame in ws:
        data = json.loads(frame.data)
        if data.get("id") == counter[0]:
            if "error" in data:
                raise RuntimeError(data["error"])
            return data.get("result", {})
    raise RuntimeError("DevTools connection closed")


async def main() -> None:
    OUT.mkdir(parents=True, exist_ok=True)
    web_port, cdp_port = free_port(), free_port()
    server = http.server.ThreadingHTTPServer(("127.0.0.1", web_port), functools.partial(QuietHandler, directory=str(ROOT)))
    threading.Thread(target=server.serve_forever, daemon=True).start()
    profile = tempfile.mkdtemp(prefix="airtotv-shots-")
    edge = subprocess.Popen(
        [str(EDGE), "--headless=new", "--disable-gpu", "--hide-scrollbars", "--no-first-run",
         f"--remote-debugging-port={cdp_port}", f"--user-data-dir={profile}", "about:blank"],
        stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL,
    )
    try:
        async with aiohttp.ClientSession() as http_session:
            for _ in range(50):
                try:
                    async with http_session.get(f"http://127.0.0.1:{cdp_port}/json/list") as r:
                        pages = [p for p in await r.json() if p["type"] == "page"]
                        if pages:
                            break
                except aiohttp.ClientError:
                    pass
                await asyncio.sleep(0.2)
            async with http_session.ws_connect(pages[0]["webSocketDebuggerUrl"], max_msg_size=0) as ws:
                await cdp(ws, method="Page.enable")
                base = f"http://127.0.0.1:{web_port}"

                async def capture(url, wait, path, width=WIDTH, height=HEIGHT):
                    await cdp(ws, method="Emulation.setDeviceMetricsOverride",
                              params={"width": width, "height": height, "deviceScaleFactor": SCALE, "mobile": False})
                    await cdp(ws, method="Page.navigate", params={"url": url})
                    await asyncio.sleep(wait)
                    shot = await cdp(ws, method="Page.captureScreenshot", params={"format": "png"})
                    path.write_bytes(base64.b64decode(shot["data"]))
                    print(path.relative_to(ROOT))

                for name, query, wait in SHOTS:
                    await capture(f"{base}/src/airtotv/ui/index.html?demo{query}", wait, OUT / f"{name}.png")
                FRAMED.mkdir(exist_ok=True)
                for name, _, _ in SHOTS:
                    await capture(f"{base}/scripts/showcase.html?shot={name}", 0.8, FRAMED / f"{name}.png",
                                  1280 + 2 * FRAME_PAD, 852 + 2 * FRAME_PAD)
                await capture(f"{base}/scripts/showcase.html?shot={HERO_SHOT}&hero=1", 1.0, OUT / "airtotv-hero.png", 1920, 1080)
    finally:
        edge.terminate()
        server.shutdown()


if __name__ == "__main__":
    asyncio.run(main())
