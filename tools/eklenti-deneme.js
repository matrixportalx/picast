// Video bulucu eklentisinin (app/src/main/assets/picast-eklenti/arkaplan.js) telefonsuz denemesi.
// Kullanim: node tools/eklenti-deneme.js app/src/main/assets/picast-eklenti/arkaplan.js
const fs = require("fs"), vm = require("vm");
const src = fs.readFileSync(process.argv[2], "utf8");
const sent = [], L = {};
const filters = {};
function ev(name){ return { addListener(fn){ L[name]=fn; } }; }
const browser = {
  runtime: { sendNativeMessage: (app, m) => { sent.push(m); return Promise.resolve(); }, onMessage: ev("msg") },
  webRequest: {
    onBeforeRequest: ev("req"), onBeforeSendHeaders: ev("hdr"), onHeadersReceived: ev("resp"), onErrorOccurred: ev("err"),
    filterResponseData(id){ const f = { out: [], write(d){ this.out.push(d); }, disconnect(){ this.disc = true; }, close(){ this.closed = true; } }; filters[id]=f; return f; },
  },
};
vm.runInNewContext(src, { browser, TextDecoder, URL, console });
const enc = s => new TextEncoder().encode(s).buffer;
function xhr(id, url, ct, chunks, headers){
  const d = { requestId:id, url, type:"xmlhttprequest", documentUrl:"https://oynatici.site/embed/1", frameId:3 };
  L.req(d); L.hdr({ ...d, requestHeaders: headers || [{name:"Referer",value:"https://oynatici.site/embed/1"},{name:"Cookie",value:"a=1"}] });
  L.resp({ ...d, responseHeaders:[{name:"Content-Type",value:ct}] });
  const f = filters[id];
  for (const c of chunks) f.ondata({ data: typeof c === "string" ? enc(c) : c });
  if (!f.disc) f.onstop();
  return f;
}
// 1: uzantili m3u8
L.hdr({ requestId:"1", url:"https://cdn.site/v/master.m3u8?t=1", type:"xmlhttprequest", documentUrl:"https://oynatici.site/e", requestHeaders:[{name:"User-Agent",value:"UA"},{name:"Cookie",value:"c=2"},{name:"X-Foo",value:"y"}] });
// 2: uzantisiz master liste, iki parca
xhr("2","https://cdn.site/mj/H3Oc","application/octet-stream",["#EXTM3U\n#EXT-X-STREAM-","INF:BANDWIDTH=1\nlow.m3u8\n"]);
// 3: ikili video parcasi -> suzgec ayrilmali, veri aynen gecmeli
const bin = new Uint8Array([0x47,0x40,0,0x10,0,0,0xb0]).buffer;
const f3 = xhr("3","https://cdn.site/seg/1","application/octet-stream",[bin]);
// 4: JSON icinde altyazi adresi
xhr("4","https://api.site/source","application/json",[`{"tracks":[{"file":"https:\\/\\/sub.site\\/a\\/tr.vtt","label":"Turkce"}]}`]);
// 5: dash content-type
xhr("5","https://cdn.site/manifest","application/dash+xml",["<MPD></MPD>"]);
// 6: sayfa ici mesaj
L.msg({type:"sub", url:"https://sub.site/en.srt", label:"English", lang:"en"}, {url:"https://oynatici.site/embed/1"});
L.msg({type:"video", url:"javascript:alert(1)"}, {url:"x"});
setTimeout(() => {
  console.log(JSON.stringify(sent, null, 1));
  console.log("seg suzgeci ayrildi:", !!f3.disc, "veri gecti:", f3.out.length === 1);
}, 10);
