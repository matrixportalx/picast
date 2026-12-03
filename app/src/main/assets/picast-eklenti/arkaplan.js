"use strict";
// PiCast video bulucu (arka plan).
//
// WebView surumundeki sayfa kancasinin (fetch/XHR) yerine Firefox'un webRequest API'si:
//  1. Adres uzantisi (.m3u8/.mpd/.mp4, .vtt/.srt/.ass): istek gonderilirken, butun cercevelerde.
//  2. Icerik: uzantisiz XHR/fetch yanitlarinin ilk parcasi okunur; "#EXTM3U" ile basliyorsa HLS,
//     WEBVTT/SRT ise altyazi. JSON/metin yanitlarinda oynatici ayarlarindaki altyazi adresleri aranir.
//     Ikili veri (video parcalari) gorulunce suzgec hemen ayrilir, yanit oldugu gibi akar.
// Pi'ye gidecek basliklar (Referer, Origin, User-Agent, Cookie) istegin GERCEKTE gonderdigi
// basliklardan alinir; bolumlenmis (siteler arasi yalitilmis) cerezler de dogru gelir.
// Bulunanlar yalnizca uygulamaya (sendNativeMessage) gider, baska hicbir yere degil.

const APP = "picast";
const MAX_TEXT = 2000000;

function send(msg) {
  try { browser.runtime.sendNativeMessage(APP, msg).catch(() => {}); } catch (e) {}
}

function pathOf(u) {
  return u.toLowerCase().split("#")[0].split("?")[0];
}

function kindFromUrl(u) {
  if (!/^https?:/i.test(u)) return null;
  const p = pathOf(u);
  if (p.endsWith(".m3u8") || p.includes(".m3u8/")) return "hls";
  if (p.endsWith(".mpd")) return "dash";
  if (p.endsWith(".mp4") || p.endsWith(".webm") || p.endsWith(".mkv")) return "mp4";
  return null;
}

function isSubUrl(u) {
  if (!/^https?:/i.test(u)) return false;
  const p = pathOf(u);
  return p.endsWith(".vtt") || p.endsWith(".srt") || p.endsWith(".ass") || p.endsWith(".ssa");
}

const WANT = ["referer", "origin", "user-agent", "cookie"];
function pickHeaders(list) {
  const h = {};
  for (const x of list || []) {
    const n = (x.name || "").toLowerCase();
    if (WANT.includes(n) && typeof x.value === "string") h[n] = x.value;
  }
  return h;
}

// Istegi yapan cercevenin (iframe dahil) adresi; Referer gelmezse yerine kullanilir.
function pageOf(d) {
  return d.documentUrl || d.originUrl || "";
}

// --- icerik denetimi
function classify(t) {
  if (!t || t.slice(0, 7) !== "#EXTM3U") return null;
  return t.indexOf("#EXT-X-STREAM-INF") >= 0 ? "hls-master" : "hls";
}
function isSubText(t) {
  if (!t) return false;
  const h = t.slice(0, 200).replace(/^\uFEFF/, "");
  return h.indexOf("WEBVTT") === 0 || /^\s*\d+\s*\r?\n\d\d:\d\d:\d\d[,.]\d+\s*-->/.test(h) ||
    h.indexOf("[Script Info]") === 0;
}
// Oynatici ayarlarindaki altyazi adresleri: tracks:[{file:"...tr.vtt", label:"Turkce"}]
const SUBRX = /["']((?:https?:)?(?:\\?\/)[^"'\s<>]*?\.(?:vtt|srt|ass)(?:\?[^"'\s<>]*)?)["']/gi;
const LABRX = /["']?(?:label|title|srclang|language|lang)["']?\s*[:=]\s*["']([^"']{1,40})["']/i;
function abs(u, base) { try { return new URL(u, base).href; } catch (e) { return null; } }
function scanText(t, base, page) {
  if (!t || t.length > 3000000 || !/\.(?:vtt|srt|ass)/i.test(t)) return;
  SUBRX.lastIndex = 0;
  let m, n = 0;
  while ((m = SUBRX.exec(t)) && n++ < 30) {
    const near = t.slice(Math.max(0, m.index - 200), m.index + m[0].length + 200);
    const lm = LABRX.exec(near.slice(near.indexOf(m[0]) + m[0].length)) || LABRX.exec(near);
    const u = abs(String(m[1]).replace(/\\\//g, "/"), base);
    if (u && /^https?:/.test(u)) send({ type: "sub", url: u, label: lm ? lm[1] : "", lang: "", page: page });
  }
}

// istek kimligi -> { headers, ct, page }
const pending = new Map();

function looksBinary(bytes) {
  const n = Math.min(bytes.length, 64);
  for (let i = 0; i < n; i++) {
    const b = bytes[i];
    if (b === 0 || (b < 9) || (b > 13 && b < 32 && b !== 27)) return true;
  }
  return false;
}

function watchBody(d) {
  let filter;
  try { filter = browser.webRequest.filterResponseData(d.requestId); } catch (e) { pending.delete(d.requestId); return; }
  const dec = new TextDecoder("utf-8");
  let text = "";
  let first = true;
  let done = false;
  const finish = () => {
    if (done) return;
    done = true;
    const info = pending.get(d.requestId) || {};
    pending.delete(d.requestId);
    try {
      const ct = (info.ct || "").toLowerCase();
      const k = classify(text);
      if (k) send({ type: "media", url: d.url, kind: k, page: info.page || pageOf(d), headers: info.headers || {} });
      else if (ct.indexOf("mpegurl") >= 0) send({ type: "media", url: d.url, kind: "hls", page: info.page || pageOf(d), headers: info.headers || {} });
      else if (isSubText(text)) send({ type: "sub", url: d.url, label: "", lang: "", page: info.page || pageOf(d) });
      else scanText(text, d.url, info.page || pageOf(d));
    } catch (e) {}
  };
  filter.ondata = (e) => {
    try {
      if (!done) {
        const bytes = new Uint8Array(e.data);
        if (first) {
          first = false;
          const ct = ((pending.get(d.requestId) || {}).ct || "").toLowerCase();
          const skip = /^(image|video|audio|font)\//.test(ct) || ct.indexOf("javascript") >= 0 ||
            ct.indexOf("css") >= 0 || ct.indexOf("html") >= 0 || looksBinary(bytes);
          if (skip) {
            done = true;
            pending.delete(d.requestId);
            filter.write(e.data);
            filter.disconnect();
            return;
          }
        }
        if (text.length < MAX_TEXT) text += dec.decode(bytes, { stream: true });
        else { finish(); filter.write(e.data); filter.disconnect(); return; }
      }
    } catch (err) {}
    filter.write(e.data);
  };
  filter.onstop = () => { finish(); try { filter.close(); } catch (e) {} };
  filter.onerror = () => { done = true; pending.delete(d.requestId); };
}

// 1. Istek baslarken: uzantisiz XHR/fetch yanitlarini izlemeye al
browser.webRequest.onBeforeRequest.addListener((d) => {
  if (d.type !== "xmlhttprequest") return;
  if (kindFromUrl(d.url) || isSubUrl(d.url)) return;
  if (!/^https?:/i.test(d.url)) return;
  pending.set(d.requestId, { page: pageOf(d) });
  watchBody(d);
}, { urls: ["<all_urls>"] }, ["blocking"]);

// 2. Basliklar gonderilirken: uzantisi belli olanlar hemen bildirilir
browser.webRequest.onBeforeSendHeaders.addListener((d) => {
  const h = pickHeaders(d.requestHeaders);
  const k = kindFromUrl(d.url);
  if (k) {
    send({ type: "media", url: d.url, kind: k, page: pageOf(d), headers: h });
    return;
  }
  if (isSubUrl(d.url)) {
    send({ type: "sub", url: d.url, label: "", lang: "", page: pageOf(d) });
    return;
  }
  const p = pending.get(d.requestId);
  if (p) p.headers = h;
}, { urls: ["<all_urls>"] }, ["requestHeaders"]);

// 3. Yanit basliklari: icerik turu (DASH adresi uzantisiz olabilir)
browser.webRequest.onHeadersReceived.addListener((d) => {
  let ct = "";
  for (const x of d.responseHeaders || []) if ((x.name || "").toLowerCase() === "content-type") ct = x.value || "";
  const p = pending.get(d.requestId);
  if (p) p.ct = ct;
  if (ct.toLowerCase().indexOf("dash+xml") >= 0 && !kindFromUrl(d.url)) {
    send({ type: "media", url: d.url, kind: "dash", page: pageOf(d), headers: (p && p.headers) || {} });
  }
}, { urls: ["<all_urls>"] }, ["responseHeaders"]);

const forget = (d) => { pending.delete(d.requestId); };
browser.webRequest.onErrorOccurred.addListener(forget, { urls: ["<all_urls>"] });

// 4. Sayfa icinden gelenler (track etiketleri, video.currentSrc, gomulu betiklerdeki altyazilar)
browser.runtime.onMessage.addListener((m, sender) => {
  if (!m || typeof m.url !== "string" || !/^https?:/i.test(m.url)) return;
  const page = (sender && sender.url) || "";
  if (m.type === "sub") send({ type: "sub", url: m.url, label: String(m.label || "").slice(0, 60), lang: String(m.lang || "").slice(0, 10), page: page });
  else if (m.type === "video") send({ type: "media", url: m.url, kind: kindFromUrl(m.url) || "video", page: page, headers: {} });
  else if (m.type === "scan" && typeof m.text === "string") scanText(m.text, page, page);
});
