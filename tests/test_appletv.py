from airtotv.appletv import PlaybackWatch


class Clock:
    def __init__(self):
        self.t = 0.0

    def __call__(self):
        return self.t


def test_500s_while_loading_are_not_the_end():
    clock = Clock()
    w = PlaybackWatch(start_timeout=30, clock=clock)
    for _ in range(10):
        clock.t += 1
        assert not w.ended("unavailable")
        assert not w.ended("idle")
    assert not w.ended("playing")
    assert w.started


def test_gives_up_if_never_starts():
    clock = Clock()
    w = PlaybackWatch(start_timeout=30, clock=clock)
    clock.t = 31
    assert w.ended("unavailable")
    assert not w.started


def test_ends_after_consecutive_misses_once_playing():
    w = PlaybackWatch(end_after=3)
    w.ended("playing")
    assert not w.ended("idle")
    assert not w.ended("unavailable")
    assert not w.ended("playing")  # a blip resets the count
    assert not w.ended("idle")
    assert not w.ended("idle")
    assert w.ended("idle")


import plistlib

import pytest

from airtotv.appletv import AppleTvError, QueueWatch, command_body, decode_event, queue_item


def test_command_body_nests_a_binary_plist():
    outer = plistlib.loads(command_body({"type": "setRate", "rate": 1.0}))
    assert plistlib.loads(outer["params"]["data"]) == {"type": "setRate", "rate": 1.0}


def test_decode_event_round_trip_and_junk():
    body = command_body({"type": "playbackState", "name": "playing"})
    assert decode_event(body) == {"type": "playbackState", "name": "playing"}
    assert decode_event(plistlib.dumps({"params": {"data": "not bytes"}}, fmt=plistlib.FMT_BINARY)) is None
    assert decode_event(b"not a plist") is None


def test_queue_item():
    item = queue_item("http://pc:7890/live/index.m3u8")
    assert item["mediaType"] == "file" and item["Content-Location"].endswith("index.m3u8")
    assert "Start-Position" not in item
    assert queue_item("http://x", 2.5)["Start-Position"] == {"value": 2500, "timescale": 1000, "flags": 1, "epoch": 0}


def test_queue_watch():
    clock = Clock()
    w = QueueWatch(start_timeout=30, clock=clock)
    assert not w.update("loading")
    clock.t = 10
    assert not w.timed_out()
    assert not w.update("playing")
    assert not w.update("paused")
    assert w.update("stopped")
    clock.t = 100
    assert not w.timed_out()  # already started


def test_queue_watch_stop_before_start_is_an_error():
    with pytest.raises(AppleTvError):
        QueueWatch().update("stopped")
    clock = Clock()
    w = QueueWatch(start_timeout=30, clock=clock)
    clock.t = 31
    assert w.timed_out()
