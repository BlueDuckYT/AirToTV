# AirToTV

Stream your Windows desktop **and system audio** to a TV over your home network: Apple TV, Chromecast and Google TV, Roku, Amazon Fire TV, and most smart TVs (DLNA).

```
Windows desktop ──ddagrab──┐
                           ├─ FFmpeg (H.264 + AAC) ─PUT─► in-memory HLS server ◄─GET── TV
System audio ─WASAPI loop──┘                                  ▲
                                                              │ "play this URL"
                                         AirPlay · Cast · Roku ECP · ADB · UPnP AVTransport
```

1. **Screen**: FFmpeg's `ddagrab` filter (Desktop Duplication API) captures a monitor. If your FFmpeg doesn't have it, the slower `gdigrab` is used.
2. **Audio**: whatever your speakers are playing is captured with WASAPI loopback (PyAudioWPatch) and piped into FFmpeg at a steady real-time rate, with silence filled in when nothing is playing.
3. **Encoding**: H.264 on your GPU when possible (NVENC, Quick Sync or AMF; falls back to x264) and AAC audio, cut into 1-second HLS segments.
4. **Serving**: FFmpeg uploads the segments to a small HTTP server inside AirToTV, kept in memory. Smart TVs that can't play HLS get the same video as one continuous MPEG-TS stream.
5. **TV**: AirToTV tells the TV to play the stream URL, using whatever protocol that TV speaks.

## Supported devices

| Device | How AirToTV talks to it | One-time setup |
|---|---|---|
| Apple TV | AirPlay ([pyatv](https://pyatv.dev)) | Pair once: a PIN appears on the TV |
| Chromecast, Google TV, Android TV, TVs with Chromecast built-in | Google Cast | None |
| Roku (sticks and Roku TVs) | Roku External Control Protocol | Roku: **Settings → System → Advanced system settings → Control by mobile apps → Network access**: *Default* or *Permissive* |
| Amazon Fire TV and Fire TV Stick | Android debugging (ADB) over the network, opening the stream in VLC | Fire TV: **Settings → My Fire TV → Developer options → ADB debugging**: on (if Developer options is missing, open **About** and click the device name 7 times). Install **VLC** from the Appstore. The first connection asks you to allow this PC on the TV |
| Samsung, LG, Sony, Panasonic, Philips and other smart TVs | DLNA / UPnP media renderer | None; the TV's DLNA or "screen sharing" setting may need to be on |

Many devices speak more than one protocol (a Roku also accepts AirPlay; many TVs speak Cast and DLNA). AirToTV shows each device once and picks the best protocol; you can choose another in the app or with `--via`.

## Latency

Expect about **2–4 seconds** of delay. The TV plays the stream with its own video player, which buffers a little. That's fine for videos, slides, photos and watching along, but not for games or fast mouse work.

True low-latency AirPlay screen mirroring (what an iPhone or Mac does) uses Apple's FairPlay encryption, which only Apple's own software is licensed to use, and Cast mirroring needs Chrome's own encoder. That's why AirToTV streams video instead of mirroring.

`--start-offset` controls how far behind live the TV starts playing (Apple TV and other HLS players). Lowering it cuts the delay, but playback stutters more on a weak Wi-Fi connection.

## Requirements

- Windows 10 or 11
- A supported TV on the same network
- To run from source: Python 3.11+ and FFmpeg 6.0+ (the setup script installs both with winget)

## Install

Run `AirToTV-Setup-<version>.exe`. It includes everything, FFmpeg too, and adds AirToTV to the Start menu. To build it yourself, see *Building the installer* below.

## Setup from source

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

The TV downloads the stream from this PC on TCP port **7890**. The first time you stream, Windows asks whether to let Python through the firewall: allow it. If you missed that prompt, run this once in an administrator PowerShell:

```powershell
New-NetFirewallRule -DisplayName "AirToTV" -Direction Inbound -Protocol TCP -LocalPort 7890 -Action Allow -Profile Private
```

If Windows lists your home Wi-Fi as a **Public** network, either switch it to Private (**Settings → Network & internet → Wi-Fi → your network → Private network**) or use `-Profile Any` in the rule above.

## The app

```powershell
.\.venv\Scripts\airtotv gui
```

opens the desktop app: pick a TV and a display, adjust quality and audio, and press **ENGAGE**. Devices that need pairing show a **PAIR** button. **Interface → Light mode** switches the app to a light look. The app remembers your settings in `%APPDATA%\AirToTV\settings.json`.

## Command line

Find your TVs:

```powershell
.\.venv\Scripts\airtotv scan
```

Pair once, if the TV needs it (Apple TV: type the PIN shown on the TV; Fire TV: allow this PC on the TV):

```powershell
.\.venv\Scripts\airtotv pair --device "Basement"
```

Start streaming. Press Ctrl+C to stop:

```powershell
.\.venv\Scripts\airtotv stream --device "Basement"
```

`--device` takes a name, part of a name, or an IP address; you can leave it out when only one TV is found. Add `--via roku` (or `airplay`, `cast`, `firetv`, `dlna`) to choose the protocol.

### Options for `stream`

| Option | Default | What it does |
|---|---|---|
| `--device NAME` | the only TV found | TV name or IP address |
| `--via PROTOCOL` | best available | `airplay`, `cast`, `roku`, `firetv` or `dlna` |
| `--monitor N` | `0` | Which monitor to capture, counted across all graphics cards (0 = the first, usually the primary) |
| `--resolution WxH` | `1920x1080` | Output size. The picture is scaled to fit, with black bars if the shape differs |
| `--fps N` | `30` | Frame rate. 60 works on a wired network and a GPU encoder |
| `--bitrate` | `8M` | Video bitrate. Lower it (e.g. `5M`) on Wi-Fi if playback stutters |
| `--encoder` | `auto` | `nvenc`, `qsv`, `amf` or `x264` |
| `--capture` | `auto` | `ddagrab` or `gdigrab` |
| `--no-audio` | off | Video only |
| `--audio-device NAME` | default output | Capture a different output device (see `airtotv audio-devices`) |
| `--volume PCT` | `50` | Audio level sent to the TV, as a percent of what the PC plays. Windows captures sound before its volume slider, so 100 is full strength |
| `--audio-offset MS` | `0` | Shift audio later (positive) or earlier (negative) to fix lip sync |
| `--audio-bitrate` | `160k` | AAC bitrate |
| `--segment S` | `1` | HLS segment length in seconds |
| `--start-offset S` | `2` | Seconds behind live the TV starts playing |
| `--port N` | `7890` | HTTP port the TV downloads from |
| `--ffmpeg PATH` | search PATH | Path to `ffmpeg.exe` |
| `-v` | off | Detailed logs, including FFmpeg's |

### Test without a TV

```powershell
.\.venv\Scripts\airtotv preview
```

captures and serves the stream without a TV, and prints a URL you can open in VLC, Safari or QuickTime (on any device on your network) to check the picture and sound.

## Troubleshooting

- **A TV isn't found**: make sure the PC and TV are on the same network and subnet, and that the firewall allows Python. Guest networks and "AP isolation" block discovery. Pass the IP directly: `--device 192.168.1.50`.
- **"needs pairing first" / credentials rejected**: run `airtotv pair` again. Apple TV credentials are kept by pyatv in `%USERPROFILE%\.pyatv.conf`; the Fire TV key is in `%APPDATA%\AirToTV\adbkey`.
- **The TV shows a spinner, then an error**: the TV can't reach the PC on port 7890. See *Windows Firewall* above. `-v` logs every request.
- **Apple TV on tvOS 18 or later**: these versions accept AirPlay's classic "play this URL" request but never play it ([pyatv #2906](https://github.com/postlund/pyatv/issues/2906)). AirToTV queues the stream over AirPlay 2's remote-control channel instead (a stream-control channel newer tvOS still honours), so this works without any setting.
- **Roku: nothing happens**: turn on *Control by mobile apps* (see *Supported devices*).
- **Fire TV: "refused the connection"**: ADB debugging is off, or the Fire TV was restarted and needs a moment. "No player for the stream": install VLC on the Fire TV.
- **No sound**: check `airtotv audio-devices` and that the sound you expect plays on the default output device (marked `*`).
- **Black screen**: some protected video (Netflix in Edge, for example) blocks screen capture. Try `--capture gdigrab`.

## Development

```powershell
.\.venv\Scripts\python -m pytest
```

### Building the installer

```powershell
powershell -ExecutionPolicy Bypass -File scripts\build.ps1
```

produces `dist\AirToTV-Setup-<version>.exe`: one download that installs the app (`AirToTV.exe`), the command line (`airtotv-cli.exe`) and its own FFmpeg, with no Python needed on the user's PC. It needs [Inno Setup 6](https://jrsoftware.org/isinfo.php) (`winget install JRSoftware.InnoSetup`). FFmpeg's "essentials" build is downloaded from gyan.dev and checked against its SHA-256, or pass `-FFmpeg C:\path\to\ffmpeg.exe`. The version comes from `src/airtotv/__init__.py`.

The installer installs for the current user without an administrator prompt; choosing "all users" also adds a firewall rule for port 7890. It's unsigned, so Windows SmartScreen warns about it until it's signed with a code-signing certificate or gains reputation.

Open `src/airtotv/ui/index.html?demo` through any local web server to work on the app's interface with a fake backend (`&theme=light` shows the light look, `&ready` skips the boot screen; `&live`, `&pair` and `&fire` jump to those states). `.venv\Scripts\python scripts\screenshots.py` renders the showcase pictures in `docs/screenshots` from it with headless Microsoft Edge: the bare screenshots, the same in a window frame (`framed/`) and a 1920x1080 banner (`airtotv-hero.png`, laid out in `scripts/showcase.html`). The app icon is drawn in `packaging/icon.svg`; `scripts\make_icon.py` turns it into `src/airtotv/ui/logo.ico` and a 512 px PNG in `docs/icons`, and renders the light mode's logo from `packaging/icon-light.svg` (the other SVGs there are the variants it was picked from).

| File | What's in it |
|---|---|
| `src/airtotv/cli.py` | Command-line interface |
| `src/airtotv/gui.py` | Desktop app: pywebview window, local API, backend state |
| `src/airtotv/ui/` | The app's interface (HTML, CSS, JS) and a demo backend |
| `src/airtotv/prefs.py` | The app's saved settings |
| `src/airtotv/streamer.py` | Starts the capture, waits for the first segments, starts playback on the TV |
| `src/airtotv/pipeline.py` | Runs FFmpeg and feeds it audio |
| `src/airtotv/ffmpeg.py` | Finds FFmpeg, probes encoders and monitors, builds the FFmpeg command |
| `src/airtotv/audio.py` | WASAPI loopback capture, jitter buffer, real-time writer |
| `src/airtotv/hls_server.py` | In-memory HLS server (PUT from FFmpeg, GET from the TV) and the MPEG-TS stream |
| `src/airtotv/targets/` | One driver per protocol (`airplay`, `cast`, `roku`, `firetv`, `dlna`), SSDP discovery, device grouping |
| `src/airtotv/appletv.py` | pyatv wrapper used by the AirPlay driver |
| `packaging/`, `scripts/build.ps1` | PyInstaller spec and Inno Setup script for the installer |
