"""A small in-memory HLS server.

FFmpeg uploads the playlist and segments here with HTTP PUT (only from this machine),
and the Apple TV downloads them with GET. Keeping everything in memory means nothing is
written to disk and there is no file locking between FFmpeg and the server on Windows.
"""

from __future__ import annotations

import collections
import logging
import threading
import time
from collections import OrderedDict
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import unquote, urlsplit

log = logging.getLogger(__name__)

PREFIX = "/live/"
PLAYLIST = "index.m3u8"
TS_STREAM = "stream.ts"  # the same video as one endless MPEG-TS stream, for DLNA TVs
DLNA_HEADERS = {
    "transferMode.dlna.org": "Streaming",
    "contentFeatures.dlna.org": "DLNA.ORG_OP=00;DLNA.ORG_CI=0;DLNA.ORG_FLAGS=01700000000000000000000000000000",
}

CONTENT_TYPES = {
    ".m3u8": "application/vnd.apple.mpegurl",
    ".ts": "video/mp2t",
    ".m4s": "video/iso.segment",
    ".mp4": "video/mp4",
    ".aac": "audio/aac",
}

LOOPBACK = {"127.0.0.1", "::1", "::ffff:127.0.0.1"}


def rewrite_playlist(text: str, start_offset: float) -> str:
    """Make segment URIs relative and tell the player where to start.

    EXT-X-START with a negative offset asks the player to start that many seconds
    behind the live edge, instead of the default of about three segments.
    """
    lines = text.splitlines()
    out: list[str] = []
    for line in lines:
        stripped = line.strip()
        if not stripped:
            continue
        if stripped.startswith("#EXT-X-START"):
            continue
        if not stripped.startswith("#"):
            stripped = stripped.rsplit("/", 1)[-1]
        out.append(stripped)
        if stripped == "#EXTM3U" and start_offset > 0:
            out.append(f"#EXT-X-START:TIME-OFFSET=-{start_offset:g},PRECISE=YES")
    return "\n".join(out) + "\n"


def segments_in(playlist: str) -> list[str]:
    return [line.strip().rsplit("/", 1)[-1] for line in playlist.splitlines() if line.strip() and not line.startswith("#")]


class HlsStore:
    def __init__(self, keep_segments: int = 12, start_offset: float = 2.0):
        self._lock = threading.Condition()
        self._segments: OrderedDict[str, bytes] = OrderedDict()
        self._playlist: str | None = None
        self.keep_segments = keep_segments
        self.start_offset = start_offset
        self.last_remote_fetch: float | None = None
        self.remote_clients: set[str] = set()
        self._uploads: collections.deque[tuple[float, int]] = collections.deque(maxlen=64)
        self._seq = 0
        self._order: collections.deque[tuple[int, str]] = collections.deque()
        self._closed = False

    def put(self, name: str, data: bytes) -> None:
        with self._lock:
            if name == PLAYLIST:
                self._playlist = data.decode("utf-8", errors="replace")
            else:
                self._uploads.append((time.monotonic(), len(data)))
                self._segments.pop(name, None)
                self._segments[name] = data
                self._seq += 1
                self._order.append((self._seq, name))
                while len(self._segments) > self.keep_segments:
                    self._segments.popitem(last=False)
                while self._order and self._order[0][1] not in self._segments:
                    self._order.popleft()
            self._lock.notify_all()

    def delete(self, name: str) -> None:
        # FFmpeg deletes old segments right after they leave the playlist. A player may
        # still be downloading one, so we keep it until it falls out of keep_segments.
        if name == PLAYLIST:
            with self._lock:
                self._playlist = None

    def get(self, name: str) -> bytes | None:
        with self._lock:
            if name == PLAYLIST:
                if self._playlist is None:
                    return None
                return rewrite_playlist(self._playlist, self.start_offset).encode("utf-8")
            return self._segments.get(name)

    def ready_segments(self) -> int:
        """How many segments the current playlist lists that we actually hold."""
        with self._lock:
            if self._playlist is None:
                return 0
            return sum(1 for seg in segments_in(self._playlist) if seg in self._segments)

    def wait_ready(self, min_segments: int, timeout: float, should_abort=lambda: False) -> bool:
        deadline = time.monotonic() + timeout
        with self._lock:
            while True:
                if self._playlist is not None and sum(
                    1 for seg in segments_in(self._playlist) if seg in self._segments
                ) >= min_segments:
                    return True
                remaining = deadline - time.monotonic()
                if remaining <= 0 or should_abort():
                    return False
                self._lock.wait(min(remaining, 0.25))

    def bitrate_bps(self, window: float = 6.0, now: float | None = None) -> float:
        """Average bits per second of segments uploaded during the last `window` seconds."""
        now = time.monotonic() if now is None else now
        with self._lock:
            recent = [(t, n) for t, n in self._uploads if t >= now - window]
            if not recent:
                return 0.0
            span = min(window, max(now - self._uploads[0][0], 1.0))
            return sum(n for _, n in recent) * 8 / span

    def next_segment(self, after: int | None, timeout: float) -> tuple[int, bytes] | None:
        """The first segment uploaded after sequence number `after` (None: the newest one).

        Waits up to `timeout` seconds for one to arrive; None on timeout or close.
        """
        deadline = time.monotonic() + timeout
        with self._lock:
            while not self._closed:
                live = [(seq, name) for seq, name in self._order if name in self._segments]
                if live:
                    if after is None:
                        seq, name = live[-1]
                        return seq, self._segments[name]
                    for seq, name in live:
                        if seq > after:
                            return seq, self._segments[name]
                remaining = deadline - time.monotonic()
                if remaining <= 0:
                    return None
                self._lock.wait(min(remaining, 0.5))
            return None

    def mark_remote(self, client: str) -> None:
        self.last_remote_fetch = time.monotonic()
        self.remote_clients.add(client)

    def close(self) -> None:
        with self._lock:
            self._closed = True
            self._lock.notify_all()

    def clear(self) -> None:
        with self._lock:
            self._segments.clear()
            self._order.clear()
            self._playlist = None


class _Handler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"
    server_version = "AirToTV"
    store: HlsStore  # set on the subclass made by HlsServer

    def log_message(self, fmt, *args):  # noqa: N802 - stdlib name
        log.debug("%s %s", self.client_address[0], fmt % args)

    def _name(self) -> str | None:
        path = unquote(urlsplit(self.path).path)
        if not path.startswith(PREFIX):
            return None
        name = path[len(PREFIX):]
        if not name or "/" in name or "\\" in name or name.startswith("."):
            return None
        return name

    def _reply(self, code: int, body: bytes = b"", content_type: str = "text/plain; charset=utf-8", head=False):
        self.send_response(code)
        self.send_header("Content-Type", content_type)
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Cache-Control", "no-cache, no-store")
        self.send_header("Access-Control-Allow-Origin", "*")
        self.end_headers()
        if body and not head:
            self.wfile.write(body)

    def _read_body(self) -> bytes:
        if "chunked" in self.headers.get("Transfer-Encoding", "").lower():
            parts = []
            while True:
                size_line = self.rfile.readline()
                if not size_line:
                    break
                size = int(size_line.split(b";", 1)[0].strip() or b"0", 16)
                if size == 0:
                    # Skip optional trailers up to the blank line.
                    while self.rfile.readline() not in (b"\r\n", b"\n", b""):
                        pass
                    break
                parts.append(self.rfile.read(size))
                self.rfile.readline()  # CRLF after each chunk
            return b"".join(parts)
        length = self.headers.get("Content-Length")
        if length is not None:
            return self.rfile.read(int(length))
        # No length and not chunked: the body runs until the client closes.
        self.close_connection = True
        return self.rfile.read()

    def _is_local(self) -> bool:
        return self.client_address[0] in LOOPBACK

    def do_PUT(self):  # noqa: N802
        if not self._is_local():
            self._reply(403, b"uploads are only accepted from this computer\n")
            return
        name = self._name()
        if name is None:
            self._reply(404, b"not found\n")
            return
        self.store.put(name, self._read_body())
        self._reply(201)

    do_POST = do_PUT  # noqa: N815

    def do_DELETE(self):  # noqa: N802
        if not self._is_local():
            self._reply(403)
            return
        name = self._name()
        if name is not None:
            self.store.delete(name)
        self._reply(200)

    def _serve(self, head: bool):
        path = urlsplit(self.path).path
        if path in ("/", ""):
            body = (
                f"AirToTV is running. Stream: {PREFIX}{PLAYLIST} "
                f"({self.store.ready_segments()} segments ready)\n"
            ).encode()
            self._reply(200, body, head=head)
            return
        name = self._name()
        if name == TS_STREAM:
            self._stream_ts(head)
            return
        data = self.store.get(name) if name else None
        if data is None:
            self._reply(404, b"not found\n", head=head)
            return
        if not self._is_local():
            self.store.mark_remote(self.client_address[0])
        ext = name[name.rfind("."):].lower() if "." in name else ""
        self._reply(200, data, CONTENT_TYPES.get(ext, "application/octet-stream"), head=head)

    def _stream_ts(self, head: bool) -> None:
        """Send segments back to back as they arrive, until the client or the stream goes away."""
        self.send_response(200)
        self.send_header("Content-Type", "video/mp2t")
        self.send_header("Cache-Control", "no-cache, no-store")
        self.send_header("Connection", "close")
        for key, value in DLNA_HEADERS.items():
            self.send_header(key, value)
        self.end_headers()
        self.close_connection = True
        if head:
            return
        seq = None
        try:
            while True:
                item = self.store.next_segment(seq, timeout=10)
                if item is None:
                    return
                seq, data = item
                self.wfile.write(data)
                self.wfile.flush()
                if not self._is_local():
                    self.store.mark_remote(self.client_address[0])
        except (BrokenPipeError, ConnectionResetError, ConnectionAbortedError, OSError):
            return

    def do_GET(self):  # noqa: N802
        self._serve(head=False)

    def do_HEAD(self):  # noqa: N802
        self._serve(head=True)


class HlsServer:
    def __init__(self, store: HlsStore, port: int, host: str = "0.0.0.0"):
        self.store = store
        handler = type("BoundHandler", (_Handler,), {"store": store})
        self._httpd = ThreadingHTTPServer((host, port), handler)
        self._httpd.daemon_threads = True
        self._thread: threading.Thread | None = None

    @property
    def port(self) -> int:
        return self._httpd.server_address[1]

    def start(self) -> None:
        self._thread = threading.Thread(target=self._httpd.serve_forever, name="hls-server", daemon=True)
        self._thread.start()

    def stop(self) -> None:
        self.store.close()
        self._httpd.shutdown()
        self._httpd.server_close()
        if self._thread:
            self._thread.join(timeout=5)

    def __enter__(self):
        self.start()
        return self

    def __exit__(self, *exc):
        self.stop()
