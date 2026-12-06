# AirToTV

Stream your Windows desktop **and system audio** to an Apple TV over your home network.

```
Windows desktop ──ddagrab──┐
                           ├─ FFmpeg (H.264 + AAC) ─PUT─► in-memory HLS server ◄─GET── Apple TV
System audio ─WASAPI loop──┘                                  ▲
                                                              │ "play this URL" (AirPlay, via pyatv)
```

1. **Screen**: FFmpeg's `ddagrab` filter (Desktop Duplication API) captures a monitor. If your FFmpeg doesn't have it, the slower `gdigrab` is used.
2. **Audio**: whatever your speakers are playing is captured with WASAPI loopback (PyAudioWPatch) and piped into FFmpeg at a steady real-time rate, with silence filled in when nothing is playing.
3. **Encoding**: H.264 on your GPU when possible (NVENC, Quick Sync or AMF; falls back to x264) and AAC audio, cut into 1-second HLS segments.
4. **Serving**: FFmpeg uploads the segments to a small HTTP server inside AirToTV, kept in memory.
5. **Apple TV**: AirToTV pairs with the Apple TV over AirPlay ([pyatv](https://pyatv.dev)) and tells it to play the stream URL.

## Latency

Expect about **2–4 seconds** of delay. The Apple TV plays the stream with its own video player (HLS), which buffers a little. That's fine for videos, slides, photos and watching along, but not for games or fast mouse work.

True low-latency AirPlay screen mirroring (what an iPhone or Mac does) uses Apple's FairPlay encryption, which only Apple's own software is licensed to use. That's why AirToTV streams video instead of mirroring.

`--start-offset` controls how far behind live the Apple TV starts playing. Lowering it (e.g. `--start-offset 1`) cuts the delay, but playback stutters more on a weak Wi-Fi connection.

## Requirements

- Windows 10 or 11
- An Apple TV (tvOS 15 or newer recommended) on the same network
- Python 3.11+ and FFmpeg 6.0+ (the setup script installs both with winget)

## Setup

```powershell
powershell -ExecutionPolicy Bypass -File scripts\setup.ps1
```

This installs Python 3.12 and FFmpeg if they're missing, then creates `.venv` with AirToTV installed. After that:

```powershell
.\.venv\Scripts\airtotv doctor
```

checks FFmpeg, the screen capture method, which GPU encoders work, audio capture and pyatv.

### Apple TV settings

On the Apple TV open **Settings → AirPlay and HomeKit → Allow Access** and choose **Everyone** or **Anyone on the Same Network**.

### Windows Firewall

The Apple TV downloads the stream from this PC on TCP port **7890**. The first time you stream, Windows asks whether to let Python through the firewall: allow it on **private networks**. If you missed that prompt, run this once in an administrator PowerShell:

```powershell
New-NetFirewallRule -DisplayName "AirToTV" -Direction Inbound -Protocol TCP -LocalPort 7890 -Action Allow -Profile Private
```

## Usage

Find your Apple TV:

```powershell
.\.venv\Scripts\airtotv scan
```

Pair with it (one time). A PIN appears on the TV; type it in:

```powershell
.\.venv\Scripts\airtotv pair
```

Start streaming. Press Ctrl+C to stop:

```powershell
.\.venv\Scripts\airtotv stream
```

If you have more than one Apple TV, add `--device "Living Room"` (a name, identifier or IP address) to `pair` and `stream`.

### Useful options for `stream`

| Option | Default | What it does |
|---|---|---|
| `--monitor N` | `0` | Which monitor to capture (0 = primary) |
| `--resolution WxH` | `1920x1080` | Output size. The picture is scaled to fit, with black bars if the shape differs |
| `--fps N` | `30` | Frame rate. 60 works on a wired network and a GPU encoder |
| `--bitrate` | `8M` | Video bitrate. Lower it (e.g. `5M`) on Wi-Fi if playback stutters |
| `--encoder` | `auto` | `nvenc`, `qsv`, `amf` or `x264` |
| `--no-audio` | off | Video only |
| `--audio-device NAME` | default output | Capture a different output device (see `airtotv audio-devices`) |
| `--audio-offset MS` | `0` | Shift audio later (positive) or earlier (negative) to fix lip sync |
| `--start-offset S` | `2` | Seconds behind live the TV starts playing |
| `--port N` | `7890` | HTTP port the Apple TV downloads from |
| `-v` | off | Detailed logs, including FFmpeg's |

### Test without an Apple TV

```powershell
.\.venv\Scripts\airtotv preview
```

captures and serves the stream without an Apple TV, and prints a URL you can open in VLC, Safari or QuickTime (on any device on your network) to check the picture and sound.

## Troubleshooting

- **"No Apple TV found"**: make sure the PC and Apple TV are on the same network and subnet, and that the firewall allows Python. Pass the IP directly: `--device 192.168.1.50`.
- **"needs pairing first" / credentials rejected**: run `airtotv pair` again. Credentials are kept by pyatv in `%USERPROFILE%\.pyatv.conf`.
- **The TV shows a spinner, then an error**: the Apple TV can't reach the PC on port 7890. See *Windows Firewall* above. `-v` logs every request.
- **No sound**: check `airtotv audio-devices` and that the sound you expect plays on the default output device (marked `*`).
- **Black screen**: some protected video (Netflix in Edge, for example) blocks screen capture. Try `--capture gdigrab`.

## Development

```powershell
.\.venv\Scripts\python -m pytest
```

| File | What's in it |
|---|---|
| `src/airtotv/cli.py` | Command-line interface |
| `src/airtotv/streamer.py` | Starts the capture, waits for the first segments, starts Apple TV playback |
| `src/airtotv/pipeline.py` | Runs FFmpeg and feeds it audio |
| `src/airtotv/ffmpeg.py` | Finds FFmpeg, probes encoders, builds the FFmpeg command |
| `src/airtotv/audio.py` | WASAPI loopback capture, jitter buffer, real-time writer |
| `src/airtotv/hls_server.py` | In-memory HLS server (PUT from FFmpeg, GET from the Apple TV) |
| `src/airtotv/appletv.py` | Discovery, pairing and playback through pyatv |
