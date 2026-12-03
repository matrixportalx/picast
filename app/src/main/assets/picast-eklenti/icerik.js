"use strict";
// PiCast video bulucu (sayfa ici, her cercevede). Sayfanin kendi betiklerine dokunmaz:
// yalnizca DOM'u okur (yalitilmis dunyada calisir). Bulunanlar arka plan betigine gider.
(function () {
  if (window.__picastIcerik) return;
  window.__picastIcerik = 1;
  const seen = new Set();
  function post(m) {
    const k = m.type + "|" + m.url;
    if (m.url && seen.has(k)) return;
    if (m.url) seen.add(k);
    try { browser.runtime.sendMessage(m).catch(() => {}); } catch (e) {}
  }
  function abs(u) { try { return new URL(u, location.href).href; } catch (e) { return null; } }

  function scanTracks() {
    try {
      document.querySelectorAll("track[src]").forEach((tr) => {
        const k = (tr.kind || "subtitles").toLowerCase();
        const u = abs(tr.getAttribute("src"));
        if (u && (k === "subtitles" || k === "captions")) post({ type: "sub", url: u, label: tr.label || "", lang: tr.srclang || "" });
      });
    } catch (e) {}
  }

  function scanScripts() {
    try {
      document.querySelectorAll("script:not([src])").forEach((s) => {
        const t = s.textContent || "";
        if (t.length < 3000000 && /\.(?:vtt|srt|ass)/i.test(t)) {
          try { browser.runtime.sendMessage({ type: "scan", url: location.href, text: t }).catch(() => {}); } catch (e) {}
        }
      });
    } catch (e) {}
  }

  document.addEventListener("DOMContentLoaded", () => { scanTracks(); scanScripts(); });

  // Oynatici videoyu yukleyince: dogrudan adresi (blob: degilse) ve sonradan eklenen altyazilar
  document.addEventListener("loadedmetadata", (e) => {
    const v = e.target;
    if (v && v.currentSrc && v.currentSrc.indexOf("blob:") !== 0) {
      const u = abs(v.currentSrc);
      if (u) post({ type: "video", url: u });
    }
    scanTracks();
  }, true);
})();
