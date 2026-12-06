from airtotv.audio import AudioPacer, LoopbackDevice, RealtimeWriter, choose_device
from airtotv.ffmpeg import AudioFormat

import pytest

FMT = AudioFormat(48000, 2)  # 4 bytes per frame, 192 bytes per ms


def test_pacer_outputs_silence_until_primed():
    pacer = AudioPacer(FMT, target_ms=40)
    pacer.feed(b"\x01" * 192 * 10)  # 10 ms, below target
    assert pacer.take(192) == bytes(192)
    pacer.feed(b"\x01" * 192 * 40)
    assert pacer.take(192) == b"\x01" * 192


def test_pacer_pads_on_underrun_and_reprimes():
    pacer = AudioPacer(FMT, target_ms=10)
    pacer.feed(b"\x02" * 192 * 10)
    out = pacer.take(192 * 15)
    assert out[: 192 * 10] == b"\x02" * 192 * 10
    assert out[192 * 10 :] == bytes(192 * 5)
    assert pacer.underruns == 1
    pacer.feed(b"\x02" * 192 * 5)  # not enough to re-prime
    assert pacer.take(192) == bytes(192)


def test_pacer_drops_oldest_when_too_far_behind():
    pacer = AudioPacer(FMT, target_ms=40, max_ms=100)
    pacer.feed(b"\x00" * 192 * 90 + b"\x03" * 192 * 20)  # 110 ms
    assert pacer.buffered_bytes == 192 * 40
    assert pacer.buffered_bytes % FMT.bytes_per_frame == 0
    kept = pacer.take(192 * 40)  # the newest 40 ms: 20 ms of 0x00 then 20 ms of 0x03
    assert kept[:192] == bytes(192)
    assert kept[-192:] == b"\x03" * 192


def test_writer_keeps_real_time_pace():
    now = [0.0]
    written = []
    pacer = AudioPacer(FMT)
    writer = RealtimeWriter(pacer, written.append, clock=lambda: now[0], sleep=lambda s: None)
    for _ in range(100):  # one second in 10 ms steps
        writer.step()
        now[0] += 0.01
    writer.step()
    total_frames = sum(len(b) for b in written) // FMT.bytes_per_frame
    # One second of audio plus the 10 ms lead the writer keeps.
    assert abs(total_frames - 48000 - 480) <= 480


def _dev(name, default=False):
    return LoopbackDevice(index=1, name=name, sample_rate=48000, channels=2, is_default=default)


def test_choose_device():
    devices = [_dev("Speakers (Realtek) [Loopback]", default=True), _dev("LG TV (NVIDIA) [Loopback]")]
    assert choose_device(devices, None).name.startswith("Speakers")
    assert choose_device(devices, "lg tv").name.startswith("LG")
    with pytest.raises(Exception):
        choose_device(devices, "headphones")
