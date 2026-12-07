import pytest

from airtotv.config import StreamSettings, bitrate_to_bits, parse_resolution
from airtotv.ffmpeg import AudioFormat, build_command, encoder_args

BASE = "http://127.0.0.1:7890/live"


def _value(cmd, flag):
    return cmd[cmd.index(flag) + 1]


def test_ddagrab_nvenc_with_audio():
    s = StreamSettings(fps=60, monitor=1, audio_offset_ms=-120)
    cmd = build_command("ffmpeg", s, "nvenc", "ddagrab", AudioFormat(48000, 2), BASE)
    graph = _value(cmd, "-filter_complex")
    assert graph.startswith("ddagrab=output_idx=1:framerate=60")
    assert graph.endswith("format=nv12[v]")  # the fitting filters share the graph: no -vf
    assert "-vf" not in cmd
    devices = [cmd[i + 1] for i, a in enumerate(cmd) if a == "-init_hw_device"]
    assert devices == ["d3d11va=spare:0", "d3d11va=dda:0"]  # two, so the encoder gets neither
    assert _value(cmd, "-filter_hw_device") == "dda"
    assert _value(cmd, "-c:v") == "h264_nvenc"
    assert _value(cmd, "-g") == "60"
    assert _value(cmd, "-itsoffset") == "-0.120"
    assert cmd[cmd.index("pipe:0") - 1] == "-i"
    assert _value(cmd, "-map") == "[v]"
    assert "0:a:0" in cmd  # the audio pipe is the only input
    assert _value(cmd, "-hls_segment_filename") == f"{BASE}/seg%06d.ts"
    assert cmd[-1] == f"{BASE}/index.m3u8"
    assert "-af" not in cmd  # full volume needs no filter


def test_ddagrab_monitor_on_second_graphics_card():
    s = StreamSettings(monitor=1, monitor_location=(1, 0))
    cmd = build_command("ffmpeg", s, "nvenc", "ddagrab", None, BASE)
    assert "d3d11va=dda:1" in cmd
    assert _value(cmd, "-filter_complex").startswith("ddagrab=output_idx=0:")


def test_audio_volume_filter_and_validation():
    s = StreamSettings(audio_volume=50)
    cmd = build_command("ffmpeg", s, "x264", "ddagrab", AudioFormat(48000, 2), BASE)
    assert _value(cmd, "-af") == "volume=0.50"
    assert cmd.index("-af") < cmd.index("-c:a")
    assert "-af" not in build_command("ffmpeg", s, "x264", "ddagrab", None, BASE)  # no audio, no filter
    with pytest.raises(ValueError):
        StreamSettings(audio_volume=150).validate()


def test_gdigrab_x264_without_audio():
    s = StreamSettings(width=1280, height=720)
    cmd = build_command("ffmpeg", s, "x264", "gdigrab", None, BASE)
    assert _value(cmd, "-f") == "gdigrab"
    assert "pipe:0" not in cmd
    assert "1:a:0" not in cmd
    assert "-c:a" not in cmd
    assert "scale=1280:720" in _value(cmd, "-vf")
    assert "format=yuv420p" in _value(cmd, "-vf")


@pytest.mark.parametrize("encoder", ["nvenc", "qsv", "amf", "x264"])
def test_encoder_args_are_cbr_without_bframes(encoder):
    args = encoder_args(encoder, "6M")
    assert _value(args, "-b:v") == "6000000"
    assert _value(args, "-bufsize") == "12000000"
    assert _value(args, "-bf") == "0"


def test_parsing_and_validation():
    assert parse_resolution("1280x720") == (1280, 720)
    assert bitrate_to_bits("6000k") == 6_000_000
    with pytest.raises(ValueError):
        parse_resolution("big")
    with pytest.raises(ValueError):
        StreamSettings(width=1281).validate()
    with pytest.raises(ValueError):
        StreamSettings(video_bitrate="fast").validate()
    StreamSettings().validate()
