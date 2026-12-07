import http.client

import pytest

from airtotv.hls_server import HlsServer, HlsStore, rewrite_playlist, segments_in

PLAYLIST = """#EXTM3U
#EXT-X-VERSION:3
#EXT-X-TARGETDURATION:1
#EXT-X-MEDIA-SEQUENCE:4
#EXTINF:1.000000,
http://127.0.0.1:7890/live/seg000004.ts
#EXTINF:1.000000,
seg000005.ts
#EXTINF:1.000000,
seg000006.ts
"""


def test_rewrite_makes_uris_relative_and_adds_start():
    out = rewrite_playlist(PLAYLIST, 2.0)
    lines = out.splitlines()
    assert lines[0] == "#EXTM3U"
    assert lines[1] == "#EXT-X-START:TIME-OFFSET=-2,PRECISE=YES"
    assert "seg000004.ts" in lines
    assert not any("127.0.0.1" in line for line in lines)


def test_rewrite_without_offset_adds_nothing():
    assert "#EXT-X-START" not in rewrite_playlist(PLAYLIST, 0)


def test_segments_in():
    assert segments_in(PLAYLIST) == ["seg000004.ts", "seg000005.ts", "seg000006.ts"]


def test_store_ready_and_pruning():
    store = HlsStore(keep_segments=3)
    store.put("index.m3u8", PLAYLIST.encode())
    assert store.ready_segments() == 0
    for n in range(1, 7):
        store.put(f"seg{n:06d}.ts", b"x")
    assert store.ready_segments() == 3
    assert store.get("seg000001.ts") is None  # pruned
    assert store.get("seg000006.ts") == b"x"
    assert store.wait_ready(3, timeout=0.1)
    assert not HlsStore().wait_ready(1, timeout=0.05)


@pytest.fixture
def server():
    store = HlsStore(start_offset=1.5)
    srv = HlsServer(store, port=0, host="127.0.0.1")
    srv.start()
    yield srv
    srv.stop()


def _conn(server):
    return http.client.HTTPConnection("127.0.0.1", server.port, timeout=5)


def test_put_with_length_then_get(server):
    c = _conn(server)
    c.request("PUT", "/live/seg000004.ts", body=b"abc", headers={"Content-Length": "3"})
    assert c.getresponse().read() == b""
    c.request("GET", "/live/seg000004.ts")
    r = c.getresponse()
    assert r.status == 200
    assert r.getheader("Content-Type") == "video/mp2t"
    assert r.read() == b"abc"


def test_chunked_put_like_ffmpeg(server):
    c = _conn(server)
    c.putrequest("PUT", "/live/index.m3u8")
    c.putheader("Transfer-Encoding", "chunked")
    c.endheaders()
    data = PLAYLIST.encode()
    for part in (data[:20], data[20:]):
        c.send(f"{len(part):x}\r\n".encode() + part + b"\r\n")
    c.send(b"0\r\n\r\n")
    r = c.getresponse()
    r.read()
    assert r.status == 201

    c.request("GET", "/live/index.m3u8")
    r = c.getresponse()
    body = r.read().decode()
    assert r.getheader("Content-Type") == "application/vnd.apple.mpegurl"
    assert "#EXT-X-START:TIME-OFFSET=-1.5,PRECISE=YES" in body
    assert "seg000006.ts" in body


def test_missing_and_bad_paths(server):
    c = _conn(server)
    for path in ("/live/nope.ts", "/live/../secret", "/elsewhere"):
        c.request("GET", path)
        r = c.getresponse()
        r.read()
        assert r.status == 404


def test_head_and_status_page(server):
    c = _conn(server)
    c.request("HEAD", "/")
    r = c.getresponse()
    r.read()
    assert r.status == 200
    c.request("GET", "/")
    assert b"AirToTV is running" in c.getresponse().read()


def test_delete_keeps_segment_for_slow_players(server):
    c = _conn(server)
    c.request("PUT", "/live/seg000001.ts", body=b"z")
    c.getresponse().read()
    c.request("DELETE", "/live/seg000001.ts")
    c.getresponse().read()
    c.request("GET", "/live/seg000001.ts")
    assert c.getresponse().read() == b"z"


def test_next_segment_follows_upload_order():
    store = HlsStore(keep_segments=3)
    assert store.next_segment(None, timeout=0.05) is None
    for n in range(1, 5):
        store.put(f"seg{n:06d}.ts", bytes([n]))
    seq, data = store.next_segment(None, timeout=0.05)
    assert data == b"\x04"  # a new viewer starts at the newest segment
    first = store.next_segment(0, timeout=0.05)
    assert first[1] == b"\x02"  # seg 1 was pruned, so the oldest kept one comes first
    assert store.next_segment(seq, timeout=0.05) is None
    store.close()
    assert store.next_segment(seq, timeout=5) is None  # returns at once when closed


def test_stream_ts_sends_segments_back_to_back(server):
    server.store.put("seg000001.ts", b"AAAA")
    c = _conn(server)
    c.request("GET", "/live/stream.ts")
    r = c.getresponse()
    assert r.status == 200
    assert r.getheader("Content-Type") == "video/mp2t"
    assert r.getheader("transferMode.dlna.org") == "Streaming"
    assert r.read(4) == b"AAAA"
    server.store.put("seg000002.ts", b"BBBB")
    assert r.read(4) == b"BBBB"
    c.close()
