"use strict";
/* AirToTV front end. Polls the app's local API (get_state) and renders the HUD. */

const $ = (id) => document.getElementById(id);
const esc = (s) => String(s ?? "").replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[c]));
const ENCODERS = { nvenc: "NVIDIA NVENC", qsv: "Intel Quick Sync", amf: "AMD AMF", x264: "CPU (x264)" };
const RES_LABEL = { "1280x720": "720P", "1920x1080": "1080P", "2560x1440": "1440P", "3840x2160": "4K" };
const BUSY = new Set(["starting", "connecting", "waiting", "stopping"]);
const TV_ICON = '<svg viewBox="0 0 24 24"><rect x="3" y="4.5" width="18" height="12.5" rx="1.5"/><path d="M8.5 20.5h7M12 17v3.5"/></svg>';
const STICK_ICON = '<svg viewBox="0 0 24 24"><rect x="8.5" y="2.5" width="7" height="14" rx="1.5"/><path d="M12 16.5v5M10.5 6h3"/></svg>';
const ICONS = {
  appletv: '<svg viewBox="0 0 24 24"><rect x="3.5" y="8" width="17" height="8.5" rx="2.5"/><path d="M7 19.5h10"/><circle cx="12" cy="12.2" r="1.1"/></svg>',
  roku: STICK_ICON,
  firetv: STICK_ICON,
  chromecast: '<svg viewBox="0 0 24 24"><path d="M3 7V5.5A1.5 1.5 0 0 1 4.5 4h15A1.5 1.5 0 0 1 21 5.5v13a1.5 1.5 0 0 1-1.5 1.5H15"/><path d="M3 17a3 3 0 0 1 3 3M3 13.2a6.8 6.8 0 0 1 6.8 6.8M3 9.5A10.5 10.5 0 0 1 13.5 20"/></svg>',
  googletv: TV_ICON,
  smarttv: TV_ICON,
  renderer: '<svg viewBox="0 0 24 24"><rect x="3" y="6" width="18" height="12" rx="2"/><path d="M10 9.5v5l4.5-2.5z"/></svg>',
  airplay: '<svg viewBox="0 0 24 24"><rect x="5" y="5" width="14" height="9.5" rx="1"/><path d="M2.5 18.5h19"/></svg>',
};

let api = null;
let S = null;            // last state from the backend
let prefs = null;        // settings, owned by the page once loaded
let logSeq = 0;
let monitorsRev = -1;
let monitors = [];
const keys = {};         // last rendered keys, to skip unchanged DOM rebuilds
const hist = { fps: [], rate: [] };
let pair = { open: false, id: null, last: null, closeTimer: null };
let saveTimer = null;
let toastTimer = null;

/* ---------------- boot ---------------- */

let reported = 0;
function reportError(err) {
  if (!api || reported++ > 5) return;
  Promise.resolve(api.report_error(String((err && (err.stack || err.message)) || err))).catch(() => {});
}
window.addEventListener("error", (e) => reportError(e.error || e.message));
window.addEventListener("unhandledrejection", (e) => reportError(e.reason));

function start(backend) {
  if (api) return;
  api = backend;
  api.ui_ready().catch(() => {});
  buildTicks();
  bindControls();
  tickClock();
  setInterval(tickClock, 1000);
  setInterval(() => bootTick(S), 150);
  poll();
}
// The app serves this page with a per-launch token; calls go to POST /api/<name>.
function httpApi(token) {
  return new Proxy({}, {
    get: (_, name) => async (...args) => {
      const res = await fetch("/api/" + String(name), {
        method: "POST",
        headers: { "Content-Type": "application/json", "X-AirToTV-Token": token },
        body: JSON.stringify(args),
      });
      const data = await res.json();
      if (!res.ok || !data.ok) throw new Error(data.error || "HTTP " + res.status);
      return data.value;
    },
  });
}
const params = new URLSearchParams(location.search);
applyTheme(params.get("theme"));  // the app passes the saved look, so the boot screen starts in it
if (params.has("demo")) {
  // demo.js installs a fake window.pywebview.api and fires pywebviewready.
  window.addEventListener("pywebviewready", () => start(window.pywebview.api));
  const s = document.createElement("script");
  s.src = "demo.js";
  document.head.append(s);
} else if (params.get("token")) {
  start(httpApi(params.get("token")));
}

async function poll() {
  try {
    // A reply can get lost in the bridge; never let one stuck call freeze the page.
    const s = await Promise.race([api.get_state(logSeq), new Promise((resolve) => setTimeout(resolve, 3000, null))]);
    if (!s) return;
    S = s;
    if (!prefs) {
      prefs = { ...s.prefs };
      applyPrefs();
    }
    render(s);
  } catch (err) {
    console.error(err);
    reportError(err);
  } finally {
    setTimeout(poll, 450);
  }
}

function buildTicks() {
  let html = "";
  for (let i = 0; i < 120; i++) {
    const a = (i * 3 * Math.PI) / 180;
    const major = i % 10 === 0;
    const r1 = major ? 179 : 186, r2 = 194;
    const p = (r) => [(200 + r * Math.cos(a)).toFixed(1), (200 + r * Math.sin(a)).toFixed(1)];
    const [x1, y1] = p(r1), [x2, y2] = p(r2);
    html += `<line x1="${x1}" y1="${y1}" x2="${x2}" y2="${y2}"${major ? ' class="major"' : ""}/>`;
  }
  $("ticks").innerHTML = html;
}

function tickClock() {
  const d = new Date();
  $("clockTime").textContent = d.toLocaleTimeString("en-GB", { hour12: false });
  $("clockDate").textContent = d.toLocaleDateString("en-GB", { weekday: "short", day: "2-digit", month: "short", year: "numeric" })
    .replace(/,/g, "").toUpperCase();
}

const tvs = (s) => s.devices.filter((d) => d.tv);
const isSelected = (d) => !!prefs && (d.id === prefs.device || (d.ids || []).includes(prefs.device));
const selectedDevice = (s) => s.devices.find(isSelected);
const shortName = (label) => String(label || "").split(" (")[0];

const bootChecks = [
  { label: "INITIALIZING CORE", get: (s) => "v" + s.version },
  { label: "LOCATING FFMPEG", get: (s) => (s.system.ffmpeg ? "ONLINE" : s.system.ffmpeg_error ? { err: "NOT FOUND" } : null) },
  { label: "SCREEN CAPTURE", get: (s) => (s.system.ffmpeg_error ? { err: "OFFLINE" } : s.monitors_rev > 0
      ? (s.system.capture === "ddagrab" ? "DESKTOP DUPLICATION" : "GDI FALLBACK") : null) },
  { label: "VIDEO ENCODERS", get: (s) => (s.system.encoders == null ? null : s.system.encoders.length
      ? s.system.encoders.map((e) => e.toUpperCase()).join(" · ") : { err: "NONE" }) },
  { label: "AUDIO LOOPBACK", get: (s) => (s.system.audio_devices == null ? null : s.system.audio_error ? { warn: "UNAVAILABLE" }
      : shortName((s.system.audio_devices.find((d) => d.default) || { label: "READY" }).label).toUpperCase()) },
  { label: "NETWORK SCAN", get: (s) => {
      if (s.scanning && !s.devices.length) return null;
      const n = tvs(s).length;
      return n ? `${n} TV${n > 1 ? "S" : ""} IN RANGE` : { warn: "NO TARGETS" };
    } },
];
let bootIdx = 0, bootFinal = false, bootWarn = false;

function bootTick(s) {
  if (bootFinal) return;
  const ol = $("bootLines");
  const now = performance.now();
  while (bootIdx < bootChecks.length) {
    const check = bootChecks[bootIdx];
    let li = ol.children[bootIdx];
    if (!li) {
      li = document.createElement("li");
      li.innerHTML = `<span class="lbl">${check.label}</span><span class="fill"></span><span class="val wait">STANDBY</span>`;
      li.dataset.t = now;
      ol.append(li);
    }
    const age = now - Number(li.dataset.t);
    const r = s ? check.get(s) : null;
    if ((r != null && age > 260) || age > 12000) {
      const val = li.querySelector(".val");
      if (r == null) { val.className = "val warn"; val.textContent = "TIMEOUT"; bootWarn = true; }
      else if (typeof r === "object") {
        val.className = "val " + (r.err ? "err" : "warn");
        val.textContent = r.err || r.warn;
        bootWarn = true;
      } else { val.className = "val"; val.textContent = r; }
      bootIdx++;
      continue;
    }
    break;
  }
  if (bootIdx >= bootChecks.length) {
    bootFinal = true;
    const li = document.createElement("li");
    li.className = "final";
    li.textContent = bootWarn ? "SYSTEMS ONLINE — CHECK WARNINGS" : "ALL SYSTEMS NOMINAL";
    ol.append(li);
    setTimeout(endBoot, 1000);
  }
}
function endBoot() { $("boot").classList.add("gone"); bootFinal = true; }
$("boot").addEventListener("click", endBoot);

/* ---------------- controls ---------------- */

function queueSave() {
  clearTimeout(saveTimer);
  saveTimer = setTimeout(() => api.save_settings(prefs), 300);
}

function setFill(input) {
  const p = ((input.value - input.min) / (input.max - input.min)) * 100;
  input.style.setProperty("--p", p + "%");
}

function applyTheme(theme) {
  const light = theme === "light";
  document.documentElement.dataset.theme = light ? "light" : "dark";
  document.querySelectorAll(".logo img, .boot-logo").forEach((img) => (img.src = light ? "logo-light.png" : "logo.png"));
}

function applyRainbow(on) {
  if (on) document.documentElement.dataset.rainbow = "";
  else delete document.documentElement.dataset.rainbow;
  spreadRainbow();
}

// Starts each panel part-way round the colour wheel by where it sits, so the colours sweep
// across the window from left to right (a little downwards too) rather than all changing at once.
function spreadRainbow() {
  if (!("rainbow" in document.documentElement.dataset)) return;
  const period = parseFloat(getComputedStyle(document.documentElement).getPropertyValue("--rgb-period")) || 14;
  const spread = 0.8;  // how much of the colour wheel shows across the window at once
  const span = innerWidth + innerHeight / 2;
  document.querySelectorAll(".hud, .topbar, .backdrop").forEach((el) => {
    const r = el.getBoundingClientRect();
    const pos = (r.left + r.width / 2 + (r.top + r.height / 2) / 2) / span;
    el.style.setProperty("--rgb-delay", `${(-(1 - pos) * spread * period).toFixed(2)}s`);
  });
}
addEventListener("resize", spreadRainbow);

function applyPrefs() {
  applyTheme(prefs.theme);
  $("lightOn").checked = prefs.theme === "light";
  applyRainbow(!!prefs.rainbow);
  $("rainbowOn").checked = !!prefs.rainbow;
  $("rainbowRow").hidden = !prefs.rainbow_found;
  document.querySelectorAll(".seg").forEach((seg) => {
    const v = String(prefs[seg.dataset.pref]);
    seg.querySelectorAll("button").forEach((b) => b.classList.toggle("on", b.dataset.v === v));
  });
  $("bitrate").value = prefs.bitrate_mbps;
  $("audioOn").checked = !!prefs.audio;
  $("audioOffset").value = prefs.audio_offset_ms;
  $("volume").value = prefs.volume ?? 50;
  $("startOffset").value = prefs.start_offset;
  updateOutputs();
}

function updateOutputs() {
  ["bitrate", "volume", "audioOffset", "startOffset"].forEach((id) => setFill($(id)));
  $("volumeOut").textContent = `${prefs.volume ?? 50}%`;
  $("bitrateOut").textContent = `${prefs.bitrate_mbps} Mb/s`;
  const off = Number(prefs.audio_offset_ms);
  $("offsetOut").textContent = off === 0 ? "0 ms" : `${off > 0 ? "+" : ""}${off} ms`;
  $("bufferOut").textContent = `${Number(prefs.start_offset).toFixed(1)} s`;
  $("videoMeta").textContent = `${RES_LABEL[prefs.resolution] || prefs.resolution} · ${prefs.fps}`;
  document.querySelectorAll("#audioDevice, #volume, #audioOffset").forEach((el) => el.closest(".field").classList.toggle("off", !prefs.audio));
}

function bindControls() {
  document.querySelectorAll(".seg").forEach((seg) => seg.addEventListener("click", (e) => {
    const b = e.target.closest("button");
    if (!b || !prefs) return;
    const key = seg.dataset.pref;
    prefs[key] = key === "fps" ? Number(b.dataset.v) : b.dataset.v;
    applyPrefs();
    queueSave();
  }));
  const range = (id, key, cast = Number) => $(id).addEventListener("input", (e) => {
    if (!prefs) return;
    prefs[key] = cast(e.target.value);
    updateOutputs();
    queueSave();
  });
  range("bitrate", "bitrate_mbps");
  range("volume", "volume");
  range("audioOffset", "audio_offset_ms");
  range("startOffset", "start_offset");
  $("encoder").addEventListener("change", (e) => { prefs.encoder = e.target.value; queueSave(); });
  $("audioDevice").addEventListener("change", (e) => { prefs.audio_device = e.target.value || null; queueSave(); });
  $("audioOn").addEventListener("change", (e) => { prefs.audio = e.target.checked; updateOutputs(); queueSave(); });
  $("lightOn").addEventListener("change", (e) => { prefs.theme = e.target.checked ? "light" : "dark"; applyTheme(prefs.theme); spreadRainbow(); queueSave(); });
  $("rainbowOn").addEventListener("change", (e) => { prefs.rainbow = e.target.checked; applyRainbow(prefs.rainbow); queueSave(); });
  // The secret: five quick clicks on the logo turn rainbow mode on (or off), and the first time
  // also reveals its switch under Interface.
  let logoClicks = [];
  document.querySelector(".logo").addEventListener("click", () => {
    const now = Date.now();
    logoClicks = [...logoClicks.filter((t) => now - t < 2000), now];
    if (logoClicks.length < 5) return;
    logoClicks = [];
    const first = !prefs.rainbow_found;
    prefs.rainbow_found = true;
    prefs.rainbow = first || !prefs.rainbow;
    applyRainbow(prefs.rainbow);
    $("rainbowOn").checked = prefs.rainbow;
    $("rainbowRow").hidden = false;
    toast(first ? "Rainbow mode unlocked. Its switch is under Interface." : `Rainbow mode ${prefs.rainbow ? "on" : "off"}.`);
    queueSave();
  });

  $("scanBtn").addEventListener("click", () => api.scan());
  $("monRefresh").addEventListener("click", () => api.refresh_monitors());
  $("monitors").addEventListener("click", (e) => {
    const m = e.target.closest(".mon[data-i]");
    if (!m) return;
    prefs.monitor = Number(m.dataset.i);
    renderMonitors(true);
    queueSave();
  });
  $("devices").addEventListener("click", (e) => {
    const pairBtn = e.target.closest("[data-pair]");
    const viaBtn = e.target.closest("[data-via]");
    const row = e.target.closest(".device");
    if (!row || !prefs || isActive()) return;
    let changed = false;
    if (prefs.device !== row.dataset.id) { prefs.device = row.dataset.id; changed = true; }
    if (viaBtn) {
      prefs.via = { ...(prefs.via || {}), [row.dataset.id]: viaBtn.dataset.via };
      changed = true;
    }
    if (changed) { queueSave(); renderDevices(S, true); }
    if (pairBtn) openPair(pairBtn.dataset.pair, pairBtn.dataset.proto);
  });
  $("goBtn").addEventListener("click", onGo);

  const pins = [...document.querySelectorAll("#pin input")];
  pins.forEach((input, i) => {
    input.addEventListener("input", () => {
      input.value = input.value.replace(/\D/g, "").slice(-1);
      if (input.value && i < pins.length - 1) pins[i + 1].focus();
      if (pins.every((p) => p.value)) submitPin();
    });
    input.addEventListener("keydown", (e) => {
      if (e.key === "Backspace" && !input.value && i > 0) pins[i - 1].focus();
      if (e.key === "Enter") submitPin();
      if (e.key === "Escape") closePair(true);
    });
    input.addEventListener("paste", (e) => {
      const digits = (e.clipboardData.getData("text") || "").replace(/\D/g, "").slice(0, pins.length);
      if (!digits) return;
      e.preventDefault();
      pins.forEach((p, j) => (p.value = digits[j] || ""));
      if (digits.length === pins.length) submitPin(); else pins[digits.length].focus();
    });
  });
  $("pairCancel").addEventListener("click", () => closePair(true));
  $("pairSubmit").addEventListener("click", () => {
    if (S && S.pairing.state === "error") openPair(pair.id, pair.protocol); else submitPin();
  });
}

function isActive() {
  const st = S && S.stream ? S.stream.state : "idle";
  return st === "streaming" || BUSY.has(st);
}

async function onGo() {
  if (!S || !prefs) return;
  if (isActive()) { api.stop(); return; }
  const r = await api.start(prefs);
  if (r && r.ok) { hist.fps = []; hist.rate = []; return; }
  if (r && r.needs_pairing) { const d = selectedDevice(S); openPair(d ? d.id : prefs.device, d && d.via); }
  else toast((r && r.error) || "Could not start.", "err");
}

/* ---------------- pairing ---------------- */

async function openPair(id, protocol) {
  clearTimeout(pair.closeTimer);
  const r = await api.pair(id, protocol || null);
  if (!r.ok) { toast(r.error, "err"); return; }
  pair = { open: true, id, protocol, last: null, closeTimer: null };
  document.querySelectorAll("#pin input").forEach((p) => (p.value = ""));
  $("pairModal").hidden = false;
}

function closePair(cancel) {
  if (cancel) api.cancel_pair();
  pair.open = false;
  $("pairModal").hidden = true;
}

function submitPin() {
  const pin = [...document.querySelectorAll("#pin input")].map((p) => p.value).join("");
  if (pin.length < 4) return;
  api.submit_pin(pin);
}

function renderPair(p) {
  if (!pair.open) return;
  const modal = $("pairModal");
  const pins = [...document.querySelectorAll("#pin input")];
  const changed = p.state !== pair.last;
  pair.last = p.state;
  const name = esc(p.device || "the TV");
  const confirmStyle = p.style === "confirm";
  let title = "", sub = "", inputs = false, button = "AUTHORIZE", buttonOn = false;
  modal.classList.toggle("busy", p.state === "starting" || p.state === "verifying" || p.state === "confirm");
  modal.classList.toggle("confirm", confirmStyle);
  $("pin").hidden = confirmStyle;
  modal.classList.toggle("ok", p.state === "done");
  modal.classList.toggle("bad", p.state === "error");
  $("pairError").hidden = p.state !== "error";
  switch (p.state) {
    case "starting": title = "REQUESTING ACCESS"; sub = `Asking <b>${name}</b> for a pairing code…`; break;
    case "confirm":
      title = "APPROVE ON TV";
      sub = `On <b>${name}</b>, tick <b>Always allow from this computer</b> and choose <b>OK</b>.`
        + (p.note ? `<small class="modal-note">${esc(p.note)}</small>` : "");
      button = "WAITING"; break;
    case "need_pin": title = "AUTHENTICATION REQUIRED"; sub = `Enter the code shown on <b>${name}</b>.`; inputs = true; buttonOn = true; break;
    case "verifying": title = "VERIFYING"; sub = "Checking the code…"; break;
    case "done":
      title = "ACCESS GRANTED"; sub = `<b>${name}</b> is paired.`;
      if (changed) pair.closeTimer = setTimeout(() => { closePair(false); toast(`Paired with ${p.device}.`); }, 1100);
      break;
    case "error":
      title = "ACCESS DENIED"; sub = confirmStyle ? "The TV did not allow this PC." : "Pairing did not complete.";
      $("pairError").textContent = p.error || "";
      button = "RETRY"; buttonOn = true;
      break;
    default:
      closePair(false);
      return;
  }
  $("pairTitle").textContent = title;
  $("pairSub").innerHTML = sub;
  pins.forEach((i) => (i.disabled = !inputs));
  $("pairSubmit").textContent = button;
  $("pairSubmit").disabled = !buttonOn;
  if (changed && p.state === "need_pin") {
    pins.forEach((i) => (i.value = ""));
    setTimeout(() => pins[0].focus(), 50);
  }
}

/* ---------------- render ---------------- */

function render(s) {
  $("version").textContent = "// v" + s.version;
  renderChips(s);
  renderDevices(s);
  renderLogs(s.logs);
  if (s.monitors_rev !== monitorsRev) {
    monitorsRev = s.monitors_rev;
    api.get_monitors().then((list) => { monitors = list || []; renderMonitors(true); });
  } else {
    renderMonitors(false);
  }
  renderSelects(s);
  renderStream(s);
  renderPair(s.pairing);
}

function setHTML(el, key, html) {
  if (keys[key] === html) return;
  keys[key] = html;
  el.innerHTML = html;
}

function renderChips(s) {
  const sys = s.system;
  const st = s.stream.state;
  const n = tvs(s).length;
  const chip = (cls, label, val) => `<div class="chip"><span class="dot ${cls}"></span>${label} <b>${esc(val)}</b></div>`;
  const enc = sys.encoders;
  const chosen = prefs && prefs.encoder !== "auto" && enc && enc.includes(prefs.encoder) ? prefs.encoder : enc && enc[0];
  setHTML($("chips"), "chips", [
    chip(sys.ffmpeg ? "ok" : sys.ffmpeg_error ? "err" : "wait", "FFMPEG", sys.ffmpeg ? "ONLINE" : sys.ffmpeg_error ? "MISSING" : "…"),
    chip(enc == null ? "wait" : enc.length ? "ok" : "err", "ENCODER", enc == null ? "…" : chosen ? chosen.toUpperCase() : "NONE"),
    chip(sys.audio_devices == null ? "wait" : sys.audio_error ? "err" : prefs && !prefs.audio ? "warn" : "ok", "AUDIO",
      sys.audio_devices == null ? "…" : sys.audio_error ? "OFFLINE" : prefs && !prefs.audio ? "MUTED" : "LINKED"),
    chip(s.scanning ? "wait ok" : n ? "ok" : "warn", "NETWORK", s.scanning ? "SCANNING" : `${n} TARGET${n === 1 ? "" : "S"}`),
    chip(st === "streaming" ? "ok" : BUSY.has(st) ? "wait ok" : st === "error" ? "err" : "", "RELAY",
      st === "streaming" ? "LIVE" : BUSY.has(st) ? st.toUpperCase() : st === "error" ? "FAULT" : "IDLE"),
  ].join(""));
}

function renderDevices(s, force) {
  if (!s || !prefs) return;
  $("radar").classList.toggle("on", s.scanning);
  $("scanBtn").classList.toggle("spinning", s.scanning);
  const main = s.devices.filter((d) => d.tv);
  const others = s.devices.filter((d) => !d.tv);
  $("targetsMeta").textContent = s.scanning ? "SCANNING" : `${main.length} FOUND`;
  const row = (d) => {
    const sel = isSelected(d);
    const tag = d.blocked ? '<span class="tag bad">BLOCKED</span>'
      : d.needs_pairing ? `<button class="tag pair" data-pair="${esc(d.id)}" data-proto="${esc(d.via)}">PAIR</button>`
      : `<span class="tag ok">${d.paired ? "PAIRED" : "READY"}</span>`;
    const vias = sel && d.protocols.length > 1
      ? `<div class="vias">${d.protocols.map((p) => `<button class="via${p.protocol === d.via ? " on" : ""}${p.state !== "ready" ? " " + p.state : ""}"
          data-via="${esc(p.protocol)}" title="${esc(p.state === "ready" ? "Stream over " + p.label : p.label + ": " + p.state.replace("_", " "))}">${esc(p.label.toUpperCase())}</button>`).join("")}</div>`
      : "";
    const via = d.via_label.startsWith(d.kind_label) ? "" : "VIA " + d.via_label;  // skip "ROKU · VIA ROKU"
    const meta = [d.kind_label, d.tv ? via : d.model, d.address].filter(Boolean);
    return `<div class="device${sel ? " selected" : ""}${d.tv ? "" : " other"}" data-id="${esc(d.id)}">
      <div class="device-icon">${ICONS[d.kind] || TV_ICON}</div>
      <div style="min-width:0"><div class="device-name">${esc(d.name)}</div>
        <div class="device-meta">${esc(meta.join(" · ").toUpperCase())}</div>
        ${sel ? '<div class="device-lock">◆ TARGET LOCKED</div>' : ""}${vias}</div>
      ${tag}</div>`;
  };
  let html;
  if (!s.devices.length) {
    html = s.scanning ? '<div class="empty">SCANNING NETWORK…</div>'
      : `<div class="empty">NO TARGETS IN RANGE<small>${esc(s.scan_error || "Make sure the TV is on and connected to the same network as this PC.")}</small></div>`;
  } else {
    html = main.map(row).join("") || '<div class="empty">NO TVS FOUND</div>';
    if (others.length) html += '<div class="group-label">OTHER AIRPLAY DEVICES</div>' + others.map(row).join("");
  }
  if (force) keys.devices = null;
  setHTML($("devices"), "devices", html);
}

function renderLogs(lines) {
  if (!lines || !lines.length) return;
  const log = $("log");
  const atBottom = log.scrollHeight - log.scrollTop - log.clientHeight < 30;
  for (const line of lines) {
    logSeq = Math.max(logSeq, line.seq);
    const t = new Date(line.t * 1000).toLocaleTimeString("en-GB", { hour12: false });
    const div = document.createElement("div");
    div.className = line.level;
    div.innerHTML = `<time>${t}</time><span>${esc(line.text.split("\n")[0])}</span>`;
    log.append(div);
  }
  while (log.children.length > 300) log.firstChild.remove();
  if (atBottom) log.scrollTop = log.scrollHeight;
}

function renderMonitors(force) {
  if (!S || !prefs) return;
  const box = $("monitors");
  $("monRefresh").classList.toggle("spinning", S.monitors_loading);
  let html;
  if (S.system.capture === "gdigrab") {
    html = '<div class="mon whole on">ENTIRE DESKTOP<br><small style="color:var(--dim)">GDI CAPTURE</small></div>';
  } else if (!monitors.length) {
    html = `<div class="empty">${S.monitors_loading || S.monitors_rev === 0 ? "SCANNING DISPLAYS…" : "NO DISPLAYS DETECTED"}</div>`;
  } else {
    if (!monitors.some((m) => m.index === prefs.monitor)) prefs.monitor = monitors[0].index;
    html = monitors.map((m) => `<button class="mon${m.index === prefs.monitor ? " on" : ""}" data-i="${m.index}">
      <span class="mon-pic"><img src="${m.thumb}" alt=""></span><div class="ml"><b>DISPLAY ${m.index + 1}</b><span>${m.width}×${m.height}</span></div></button>`).join("");
  }
  if (force) keys.monitors = null;
  setHTML(box, "monitors", html);
}

function renderSelects(s) {
  if (!prefs) return;
  const enc = s.system.encoders;
  const encKey = JSON.stringify(enc) + prefs.encoder;
  if (keys.enc !== encKey) {
    keys.enc = encKey;
    const auto = enc && enc.length ? `Auto · ${ENCODERS[enc[0]]}` : "Auto";
    const opts = [`<option value="auto">${esc(auto)}</option>`]
      .concat((enc || []).map((e) => `<option value="${e}">${esc(ENCODERS[e] || e)}</option>`));
    $("encoder").innerHTML = opts.join("");
    $("encoder").value = enc && (prefs.encoder === "auto" || enc.includes(prefs.encoder)) ? prefs.encoder : "auto";
  }
  const devs = s.system.audio_devices;
  const audKey = JSON.stringify(devs) + prefs.audio_device;
  if (keys.aud !== audKey) {
    keys.aud = audKey;
    const def = (devs || []).find((d) => d.default);
    const opts = [`<option value="">System default${def ? " · " + esc(shortName(def.label)) : ""}</option>`]
      .concat((devs || []).map((d) => `<option value="${esc(d.name)}">${esc(d.label)}</option>`));
    $("audioDevice").innerHTML = opts.join("");
    $("audioDevice").value = prefs.audio_device || "";
  }
}

function fmtTime(sec) {
  sec = Math.max(0, Math.floor(sec || 0));
  const p = (n) => String(n).padStart(2, "0");
  return `${p(Math.floor(sec / 3600))}:${p(Math.floor((sec % 3600) / 60))}:${p(sec % 60)}`;
}

function spark(id, values) {
  if (values.length < 2) { $(id).setAttribute("points", ""); return; }
  const max = Math.max(...values, 1) * 1.15;
  const pts = values.map((v, i) => `${((i / (values.length - 1)) * 100).toFixed(1)},${(23 - (v / max) * 20).toFixed(1)}`);
  $(id).setAttribute("points", pts.join(" "));
}

function renderStream(s) {
  const st = s.stream || { state: "idle" };
  const device = selectedDevice(s);
  const live = st.state === "streaming";
  const busy = BUSY.has(st.state);
  const mode = st.state === "error" ? "error" : live ? "live" : busy ? "busy" : device ? "ready" : "idle";
  $("reactor").dataset.mode = mode;

  const go = $("goBtn");
  go.disabled = st.state === "stopping" || (!live && !busy && (!device || !s.system.ffmpeg));
  $("goLabel").textContent = live ? "DISENGAGE" : st.state === "stopping" ? "STOPPING" : busy ? "ABORT" : st.state === "error" ? "RETRY" : "ENGAGE";

  const LINES = { starting: "INITIALIZING CAPTURE", connecting: "ESTABLISHING LINK", waiting: "HANDSHAKE", streaming: "LIVE", stopping: "DISENGAGING", error: "LINK FAILURE" };
  const line = LINES[st.state] || (device ? "STANDING BY" : "NO TARGET");
  const statusLine = $("statusLine");
  statusLine.textContent = line;
  statusLine.className = "status-line" + (live ? " live" : st.state === "error" ? " err" : "");

  let sub;
  if (st.state === "error") sub = String(st.error || "Something went wrong.").split("\n")[0].slice(0, 220);
  else if (live) sub = `Relaying your screen${prefs && prefs.audio ? " and sound" : ""} to ${st.device}.`;
  else if (st.state === "waiting" && device && device.note) sub = `${st.message}… ${device.note}`;
  else if (busy) sub = (st.message || "") + "…";
  else if (st.state === "stopped") sub = `${st.message}. Ready when you are.`;
  else if (device && device.blocked) sub = `${device.name} blocks ${device.via_label}. ${device.note || ""}`.trim();
  else if (device && device.needs_pairing) sub = `${device.name} needs to be paired once over ${device.via_label}. Press PAIR or ENGAGE.`;
  else if (device) sub = `Ready to relay your screen to ${device.name} via ${device.via_label}.`;
  else sub = s.scanning ? "Scanning the network for TVs…" : "Select a target to begin.";
  $("statusSub").textContent = sub;
  const hint = (live || busy) && st.hint;
  $("statusHint").hidden = !hint;
  if (hint) $("statusHint").textContent = st.hint;

  // telemetry
  const active = live || busy;
  $("tUptime").textContent = fmtTime(live ? st.elapsed : 0);
  $("tFps").textContent = active && st.fps != null ? st.fps.toFixed(1) : "--";
  $("tRate").textContent = active && st.bitrate_kbps ? (st.bitrate_kbps / 1000).toFixed(1) : "--";
  $("tDrop").textContent = active && st.dropped != null ? String(Math.round(st.dropped)) : "--";
  const link = $("tLink");
  link.classList.toggle("on", !!(active && st.tv_connected));
  link.querySelector("span").textContent = active && st.tv_connected ? "ONLINE" : active ? "WAITING" : "OFFLINE";
  if (active && st.fps != null) {
    hist.fps.push(st.fps); hist.rate.push((st.bitrate_kbps || 0) / 1000);
    if (hist.fps.length > 80) { hist.fps.shift(); hist.rate.shift(); }
  }
  spark("sFps", hist.fps);
  spark("sRate", hist.rate);

  // annotations
  $("anTarget").textContent = device ? device.name : st.device || "NONE";
  $("anSignal").textContent = live ? (st.tv_connected ? "LOCKED" : "SEARCHING") : busy ? "ACQUIRING"
    : device ? (device.blocked ? "BLOCKED" : device.needs_pairing ? "UNPAIRED" : "STANDBY") : "--";
  const enc = s.system.encoders;
  const encName = active && st.encoder ? st.encoder : prefs && prefs.encoder !== "auto" ? prefs.encoder : enc && enc[0];
  $("anEncoder").textContent = encName ? `${encName} · ${RES_LABEL[prefs && prefs.resolution] || ""}` : "--";
  $("anDelay").textContent = prefs ? `≈ ${(Number(prefs.start_offset) + 1.2).toFixed(1)} S` : "--";

  $("config").classList.toggle("locked", active);
}

function toast(text, kind) {
  const el = $("toast");
  el.textContent = text;
  el.className = "toast" + (kind ? " " + kind : "");
  el.hidden = false;
  clearTimeout(toastTimer);
  toastTimer = setTimeout(() => (el.hidden = true), 5000);
}
