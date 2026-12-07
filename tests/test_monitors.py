"""Finding monitors across several graphics cards, with FFmpeg replaced by a fake."""

import subprocess

import pytest

from airtotv import ffmpeg as ff


def fake_ffmpeg(cards):
    """cards: per DXGI adapter, a list of monitor sizes, or None for a card that can't capture."""

    def run(cmd, **_):
        adapter = int(cmd[cmd.index("-init_hw_device") + 1].rsplit(":", 1)[1])
        output = int(cmd[cmd.index("-filter_complex") + 1].split("output_idx=")[1].split(":")[0])
        if adapter >= len(cards):  # FFmpeg falls back to the default card without saying so
            return subprocess.CompletedProcess(cmd, 0, b"png", b"Opened dxgi output 0 with dimensions 1x1")
        if cards[adapter] is None:
            return subprocess.CompletedProcess(cmd, 171, b"", b"Using device 1414:008c (Microsoft Basic Render Driver).\nDevice creation failed")
        if output >= len(cards[adapter]):
            return subprocess.CompletedProcess(cmd, 1, b"", b"Using device x\nFailed to enumerate DXGI output")
        w, h = cards[adapter][output]
        return subprocess.CompletedProcess(cmd, 0, b"png", f"Using device x\nOpened dxgi output {output} with dimensions {w}x{h}".encode())

    return run


def test_monitors_on_two_cards_are_numbered_in_card_order(monkeypatch):
    monkeypatch.setattr(ff.subprocess, "run", fake_ffmpeg([[(3840, 2160)], [(2560, 1440), (1920, 1080)], None]))
    found = [(m.index, m.width, m.height, m.location) for m in ff.probe_monitors("ffmpeg")]
    assert found == [(0, 3840, 2160, (0, 0)), (1, 2560, 1440, (1, 0)), (2, 1920, 1080, (1, 1))]


def test_cards_without_monitors_are_skipped(monkeypatch):
    monkeypatch.setattr(ff.subprocess, "run", fake_ffmpeg([[], None, [(1920, 1080)]]))
    assert [m.location for m in ff.probe_monitors("ffmpeg")] == [(2, 0)]


def test_locate_monitor(monkeypatch):
    monkeypatch.setattr(ff.subprocess, "run", fake_ffmpeg([[(3840, 2160)], [(2560, 1440)]]))
    assert ff.locate_monitor("ffmpeg", 1) == (1, 0)
    with pytest.raises(ff.FFmpegError, match="sees 2 monitors"):
        ff.locate_monitor("ffmpeg", 2)
