"""Make the app icon from packaging/icon.svg.

    .venv\\Scripts\\python scripts\\make_icon.py

Writes src/airtotv/ui/logo.ico (16 to 256 px; used for the window, the .exe files and the
installer), src/airtotv/ui/logo.png (the logo in the app's header and boot screen),
src/airtotv/ui/logo-light.png (the same in light mode, from packaging/icon-light.svg) and
docs/icons/airtotv-icon-512.png (for the website). Each size is rendered
straight from the SVG by headless Microsoft Edge, so small sizes stay sharp.
"""

from __future__ import annotations

import asyncio
import base64
import struct
import subprocess
import tempfile

import aiohttp

from screenshots import EDGE, ROOT, cdp, free_port

SVG = ROOT / "packaging" / "icon.svg"
LIGHT_SVG = ROOT / "packaging" / "icon-light.svg"
ICO = ROOT / "src" / "airtotv" / "ui" / "logo.ico"
UI_PNG = ROOT / "src" / "airtotv" / "ui" / "logo.png"
UI_LIGHT_PNG = ROOT / "src" / "airtotv" / "ui" / "logo-light.png"
PNG = ROOT / "docs" / "icons" / "airtotv-icon-512.png"
ICO_SIZES = [16, 20, 24, 32, 40, 48, 64, 128, 256]


def build_ico(images: dict[int, bytes]) -> bytes:
    """An .ico file holding PNG images (Windows Vista and later read these at every size)."""
    sizes = sorted(images)
    header = struct.pack("<HHH", 0, 1, len(sizes))
    offset = len(header) + 16 * len(sizes)
    entries, data = b"", b""
    for size in sizes:
        png = images[size]
        dim = 0 if size >= 256 else size  # 0 means 256
        entries += struct.pack("<BBBBHHII", dim, dim, 0, 0, 1, 32, len(png), offset + len(data))
        data += png
    return header + entries + data


async def render(sizes: list[int], svg=SVG) -> dict[int, bytes]:
    port = free_port()
    edge = subprocess.Popen(
        [str(EDGE), "--headless=new", "--disable-gpu", "--hide-scrollbars", "--no-first-run",
         f"--remote-debugging-port={port}", f"--user-data-dir={tempfile.mkdtemp(prefix='airtotv-icon-')}", "about:blank"],
        stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL,
    )
    out: dict[int, bytes] = {}
    try:
        async with aiohttp.ClientSession() as http:
            for _ in range(50):
                try:
                    async with http.get(f"http://127.0.0.1:{port}/json/list") as r:
                        pages = [p for p in await r.json() if p["type"] == "page"]
                        if pages:
                            break
                except aiohttp.ClientError:
                    pass
                await asyncio.sleep(0.2)
            async with http.ws_connect(pages[0]["webSocketDebuggerUrl"], max_msg_size=0) as ws:
                await cdp(ws, method="Page.enable")
                await cdp(ws, method="Emulation.setDefaultBackgroundColorOverride", params={"color": {"r": 0, "g": 0, "b": 0, "a": 0}})
                for size in sizes:
                    await cdp(ws, method="Emulation.setDeviceMetricsOverride",
                              params={"width": size, "height": size, "deviceScaleFactor": 1, "mobile": False})
                    await cdp(ws, method="Page.navigate", params={"url": svg.as_uri()})
                    await asyncio.sleep(0.4)
                    shot = await cdp(ws, method="Page.captureScreenshot", params={"format": "png"})
                    out[size] = base64.b64decode(shot["data"])
    finally:
        edge.terminate()
    return out


def main() -> None:
    images = asyncio.run(render(ICO_SIZES + [512]))
    PNG.parent.mkdir(parents=True, exist_ok=True)
    PNG.write_bytes(images.pop(512))
    UI_PNG.write_bytes(images[256])
    UI_LIGHT_PNG.write_bytes(asyncio.run(render([256], LIGHT_SVG))[256])
    ICO.write_bytes(build_ico(images))
    print(f"{ICO.relative_to(ROOT)} ({', '.join(map(str, ICO_SIZES))} px)")
    print(UI_PNG.relative_to(ROOT))
    print(UI_LIGHT_PNG.relative_to(ROOT))
    print(PNG.relative_to(ROOT))


if __name__ == "__main__":
    main()
