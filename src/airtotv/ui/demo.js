"use strict";
/* Fake backend for designing the UI in a normal browser: open index.html?demo
   (add &theme=light for the light look, &rainbow for rainbow mode, &ready to skip the boot screen, &live to jump straight to a live stream, &pair for the PIN dialog, &fire for the Fire TV dialog). */
(() => {
  const q = new URLSearchParams(location.search);
  const t0 = Date.now();
  const since = () => (Date.now() - t0) / 1000;
  let seq = 0;
  const logs = [];
  const log = (text, level = "info") => logs.push({ seq: ++seq, level, text, t: Date.now() / 1000 });
  let prefs = { device: "airplay:AA:01", via: {}, monitor: 0, resolution: "1920x1080", fps: 30, bitrate_mbps: 8, encoder: "auto",
    audio: true, audio_device: null, volume: 50, audio_offset_ms: 0, start_offset: 2.0,
    theme: q.get("theme") === "light" ? "light" : "dark", rainbow: q.has("rainbow"), rainbow_found: q.has("rainbow") };
  const P = { airplay: "AirPlay", cast: "Chromecast", roku: "Roku", firetv: "Fire TV (ADB)", dlna: "DLNA" };
  const FIRE_NOTE = "On the Fire TV: Settings › My Fire TV › Developer options › ADB debugging: ON. Install VLC from the Appstore to play the stream.";
  const dev = (id, name, kind, kind_label, model, address, protos, tv = true) => ({
    id, ids: protos.map(([p]) => `${p}:${id.split(":").slice(1).join(":")}`), name, kind, kind_label, model, address, tv,
    _protos: protos,
  });
  const devices = [
    dev("airplay:AA:01", "Basement", "appletv", "Apple TV", "Apple TV 4K", "192.168.1.169", [["airplay", "ready", true]]),
    dev("roku:YN00AB", "Streaming Stick 4K", "roku", "Roku", "3820R2", "192.168.1.165", [["roku", "ready"], ["airplay", "needs_pairing"]]),
    dev("firetv:F1", "Bedroom Fire TV", "firetv", "Fire TV", "AFTKA", "192.168.1.172", [["firetv", "needs_pairing"]]),
    dev("cast:C1", "Kitchen TV", "googletv", "Google TV", "Chromecast with Google TV", "192.168.1.174", [["cast", "ready"], ["dlna", "ready"]]),
    dev("dlna:S1", "[TV] Samsung Q80", "smarttv", "Smart TV", "Samsung QE55Q80", "192.168.1.177", [["dlna", "ready"]]),
    dev("airplay:MB1", "Studio MacBook Air", "airplay", "AirPlay receiver", "Mac16,12", "192.168.1.160", [["airplay", "ready"]], false),
  ];
  function deviceJson(d) {
    const via = (prefs.via || {})[d.id] && d._protos.some(([p]) => p === prefs.via[d.id]) ? prefs.via[d.id] : d._protos[0][0];
    const [, state, paired] = d._protos.find(([p]) => p === via);
    const { _protos, ...rest } = d;
    return { ...rest, via, via_label: P[via], protocols: _protos.map(([p, st]) => ({ protocol: p, label: P[p], state: st })),
      paired: !!paired || (state === "ready" && via === "firetv"), needs_pairing: state === "needs_pairing", blocked: state === "blocked",
      note: via === "firetv" ? FIRE_NOTE : "", pairing: via === "airplay" ? "pin" : via === "firetv" ? "confirm" : null };
  }
  let stream = { state: "idle" }, streamT = 0;
  let pairing = { state: "idle" }, pairT = 0;
  const thumbs = [0, 1].map((i) => {
    const c = document.createElement("canvas"); c.width = 480; c.height = 270;
    const g = c.getContext("2d");
    // A pretend desktop: wallpaper, a video player window (display 1) or a slide deck (display 2), taskbar.
    const grd = g.createLinearGradient(0, 0, 480, 270);
    grd.addColorStop(0, i ? "#241a3d" : "#0b2f5c"); grd.addColorStop(1, i ? "#5b2a4e" : "#3b8fd9");
    g.fillStyle = grd; g.fillRect(0, 0, 480, 270);
    const win = (x, y, w, h) => {
      g.fillStyle = "rgba(0,0,0,.35)"; g.fillRect(x + 4, y + 6, w, h);
      g.fillStyle = "#1b1f2a"; g.fillRect(x, y, w, h);
      g.fillStyle = "#2a3040"; g.fillRect(x, y, w, 14);
      ["#ff5f57", "#febc2e", "#28c840"].forEach((col, k) => { g.fillStyle = col; g.beginPath(); g.arc(x + w - 30 + k * 10, y + 7, 3, 0, 7); g.fill(); });
    };
    if (!i) {
      win(56, 30, 330, 200);
      const sky = g.createLinearGradient(0, 44, 0, 214);
      sky.addColorStop(0, "#ff9a5a"); sky.addColorStop(0.55, "#f05d7b"); sky.addColorStop(1, "#3a1d5c");
      g.fillStyle = sky; g.fillRect(58, 44, 326, 170);
      g.fillStyle = "#ffd27a"; g.beginPath(); g.arc(250, 150, 26, 0, 7); g.fill();
      g.fillStyle = "#2a1640"; g.beginPath(); g.moveTo(58, 214); g.lineTo(120, 140); g.lineTo(170, 185); g.lineTo(240, 120); g.lineTo(320, 190); g.lineTo(384, 150); g.lineTo(384, 214); g.fill();
      g.fillStyle = "rgba(0,0,0,.55)"; g.fillRect(58, 214, 326, 16);
      g.fillStyle = "#46a0e8"; g.fillRect(66, 221, 140, 3); g.fillStyle = "rgba(255,255,255,.3)"; g.fillRect(206, 221, 170, 3);
    } else {
      win(70, 34, 340, 196);
      g.fillStyle = "#f4f6fb"; g.fillRect(72, 48, 336, 180);
      g.fillStyle = "#24304a"; g.fillRect(96, 70, 170, 12); g.fillStyle = "#9aa6bd"; g.fillRect(96, 90, 120, 6);
      [[300, 60], [330, 90], [360, 40]].forEach(([x, h], k) => { g.fillStyle = ["#46a0e8", "#7c5cff", "#f05d7b"][k]; g.fillRect(x, 200 - h, 22, h); });
      [0, 1, 2].forEach((k) => { g.fillStyle = "#c7cfdd"; g.fillRect(96, 120 + k * 22, 150 - k * 25, 6); });
    }
    g.fillStyle = "rgba(12,16,28,.85)"; g.fillRect(0, 252, 480, 18);
    [0, 1, 2, 3, 4].forEach((k) => { g.fillStyle = ["#46a0e8", "#e8e8e8", "#f0b429", "#28c840", "#7c5cff"][k]; g.fillRect(196 + k * 18, 256, 10, 10); });
    return c.toDataURL("image/png");
  });

  if (q.has("live")) { stream = { state: "streaming" }; streamT = Date.now() - 754000; }
  log("AirToTV 0.1.0 starting");

  function snapshot() {
    const el = (Date.now() - streamT) / 1000;
    if (stream.state === "starting" && el > 1.5) set("connecting", "Connecting to Basement");
    if (stream.state === "connecting" && el > 2.5) set("waiting", "Waiting for Basement to start playing");
    if (stream.state === "waiting" && el > 4) set("streaming", "Streaming to Basement");
    if (stream.state === "stopping" && el > 0.8) set("stopped", "Stopped");
    const live = stream.state === "streaming";
    return { ...stream, device: "Basement", protocol: "airplay", elapsed: live ? el : 0, fps: stream.state === "idle" ? null : 29.6 + Math.random() * 0.8,
      bitrate_kbps: 7600 + Math.random() * 900, dropped: 0, tv_connected: live, encoder: "nvenc", resolution: prefs.resolution };
  }
  function set(state, message) { stream = { state, message }; if (state !== "stopped") streamT = state === "streaming" ? Date.now() : streamT; log(message); }

  const api = {
    async ui_ready() {},
    async report_error(message) { console.warn("[demo] interface error:", message); },
    async get_state(logSeq) {
      const s = since();
      if (s > 0.6 && !logs.some((l) => l.text === "FFmpeg found")) log("FFmpeg found");
      if (s > 1.6 && !logs.some((l) => l.text.startsWith("Encoders"))) log("Encoders ready: NVENC, AMF, X264");
      if (s > 2.2 && !logs.some((l) => l.text.startsWith("Audio"))) log("Audio link ready: Headphones (High Definition Audio Device)");
      if (s > 2.8 && !logs.some((l) => l.text.startsWith("TVs found"))) log("TVs found: Basement (Apple TV), Streaming Stick 4K (Roku), Bedroom Fire TV (Fire TV), Kitchen TV (Google TV), [TV] Samsung Q80 (Smart TV)");
      if (pairing.state === "starting" && Date.now() - pairT > 1200) pairing = { ...pairing, state: "need_pin" };
      const done = (pairing.state === "verifying" && Date.now() - pairT > 1000) || (pairing.state === "confirm" && Date.now() - pairT > 6000);
      if (done) {
        const d = devices.find((x) => x.id === pairing.id);
        const proto = d._protos.find(([p]) => p === pairing.protocol);
        proto[1] = "ready"; proto[2] = true;
        pairing = { ...pairing, state: "done" };
      }
      return {
        version: "0.1.0",
        system: {
          ffmpeg: s > 0.6, ffmpeg_error: null, capture: "ddagrab",
          encoders: s > 1.6 ? ["nvenc", "amf", "x264"] : null,
          audio_devices: s > 2.2 ? [
            { name: "Headphones (High Definition Audio Device) [Loopback]", label: "Headphones (High Definition Audio Device)", default: true },
            { name: "XB273K V6 (NVIDIA High Definition Audio) [Loopback]", label: "XB273K V6 (NVIDIA High Definition Audio)", default: false },
          ] : null,
          audio_error: null,
        },
        devices: s > 2.8 ? devices.map(deviceJson) : [],
        scanning: s <= 2.8,
        scan_error: null,
        monitors_rev: s > 1.0 ? 1 : 0,
        monitors_loading: s <= 1.0,
        pairing,
        stream: snapshot(),
        prefs,
        logs: logs.filter((l) => l.seq > logSeq),
      };
    },
    async get_monitors() {
      return [{ index: 0, width: 3840, height: 2160, thumb: thumbs[0] }, { index: 1, width: 2560, height: 1440, thumb: thumbs[1] }];
    },
    async refresh_monitors() {},
    async scan() { log("Scanning the network for TVs"); },
    async pair(id, protocol) {
      const d = devices.find((x) => x.id === id);
      const proto = protocol || (d._protos.find(([, st]) => st === "needs_pairing") || d._protos[0])[0];
      const style = proto === "firetv" ? "confirm" : "pin";
      pairing = { state: style === "confirm" ? "confirm" : "starting", style, device: d.name, id, protocol: proto,
        protocol_label: P[proto], note: proto === "firetv" ? FIRE_NOTE : "" };
      pairT = Date.now(); return { ok: true };
    },
    async submit_pin(pin) { pairing = { ...pairing, state: pin === "0000" ? "error" : "verifying", error: "Wrong code." }; pairT = Date.now(); return { ok: true }; },
    async cancel_pair() { pairing = { state: "idle" }; },
    async start(p) { prefs = { ...p }; streamT = Date.now(); set("starting", "Starting screen capture"); return { ok: true }; },
    async stop() { streamT = Date.now(); set("stopping", "Stopping"); },
    async save_settings(p) { prefs = { ...p }; },
  };
  window.pywebview = { api };
  window.dispatchEvent(new Event("pywebviewready"));
  if (q.has("ready") || q.has("live") || q.has("pair") || q.has("fire")) setTimeout(() => document.getElementById("boot").click(), 50);
  if (q.has("pair")) setTimeout(() => window.openPair("roku:YN00AB", "airplay"), 3200);
  if (q.has("fire")) setTimeout(() => window.openPair("firetv:F1", "firetv"), 3200);
})();
