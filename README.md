# PiCast

Raspberry Pi 3B+ üzerindeki [pi-panel](https://github.com/matrixportalx/pi-panel) (private) ile birlikte çalışan Android uygulaması.

## Ne yapar

- **Web'de video bulma:** Web sekmesi Firefox motoruyla (Mozilla GeckoView) çalışır. Sayfanın yüklediği
  `.m3u8` / `.mpd` / `.mp4` adresleri — uzantısız HLS listeleri dahil — uygulamaya gömülü bir eklenti
  (`app/src/main/assets/picast-eklenti`) ile yakalanır ve listede görünür. "TV'ye" ile TV'de oynatılır.
- **Oturum bilgisi aktarımı:** Video isteğinin gerçekte gönderdiği Referer, Origin, User-Agent ve çerezler
  Pi'ye iletilir. Cloudflare ya da başka bir bot koruması olan sitelerde video dosyası doğrudan sunucudan çekilir.
- **Altyazı yakalama:** Sayfanın yüklediği `.vtt` / `.srt` / `.ass` dosyaları, `<track>` etiketleri ve
  oynatıcı ayarlarındaki altyazı adresleri yakalanır, videoyla birlikte Pi'ye gönderilir.
  Türkçe olan TV'de otomatik seçilir (pi-panel'in `subs` desteği gerekir).
- **Reklam ve zararlı site koruması:** uBlock Origin (ilk açılışta Mozilla eklenti deposundan kurulur) ve
  reklam/pop-under alan adı listesi (gömülü, ⚙'den StevenBlack listesiyle güncellenebilir). Açılır pencereler,
  dosya indirmeleri ve sayfanın kendiliğinden başka siteye yönlenmesi engellenir.
- **Favori sayfalar:** Web sekmesinde ☆ ile sayfa kaydedilir; favoriler Web sekmesinin açılışında ve
  Kitaplık'ta listelenir. Yalnızca `http`/`https` adresleri kabul edilir, adres ve başlık dışında bir şey
  (çerez, oturum) saklanmaz. Site simgesi dışarıdan çekilmez, sayfanın zaten yüklediği simge kullanılır.
- **YouTube araması ve oynatma** panelin arama motorunu kullanır.
- **Uzaktan kumanda:** oynat/duraklat, ileri-geri, ses.
- **Paylaşma:** Başka bir uygulamadan link paylaş, PiCast'e gönder.

## Kurulum

1. **GitHub Secrets** (Actions → Secrets):
   - `PI_CAST_KEYSTORE` — imza anahtarının base64 hâli
   - `PI_CAST_STORE_PASSWORD`, `PI_CAST_KEY_ALIAS`, `PI_CAST_KEY_PASSWORD`

   Anahtar yoksa Actions "release" imzasız APK üretir (kurulum ama test için).

2. APK: Releases → `app-release.apk` (yeni sürüm için `v*` etiketi push edilir).

3. Uygulamada **⚙ → Cihazı ara** (Pi otomatik bulunur) ya da IP'yi elle gir → **Kaydet**.

4. **Kodu TV'de göster** → TV ekranındaki 4 haneli kodu gir → **Eşleştir**.

### Notlar

- Uygulama yerel ağdaki **düz HTTP** sunucuya bağlanır; bu yüzden
  `usesCleartextTraffic` açıktır. İnternet trafiği için geçerli değildir.
- **Cihazı ara** iki yöntemi aynı anda dener: SSDP (UPnP) ve yerel ağ taraması.
  VPN (ör. RethinkDNS) multicast'i engelliyorsa tarama yöntemi devreye girer.
  VPN kullanıyorsan ağın "özel IP'leri yönlendirme" ayarını açman gerekebilir.
- Aynı imzayla imzalı APK'lar üst üste kurulabilir; farklı imzalı sürüm
  (örn. başka bir araçla yeniden imzalanmış) kurulumda "çakışma" hatası verir —
  eski sürümü önce kaldır.

## Güvenlik

- Anahtar (token) telefonun özel deposunda, Pi'de yalnızca SHA-256 özeti olarak tutulur.
- Panel yalnızca `http(s)` adreslerini açabilir; dosya sistemine erişemez.
- İstekler `Referer` / `Cookie` gibi başlıklar açısından doğrulanır (satır sonu reddi).

## Mahremiyet

- Web sekmesi Google'ın Android System WebView'ı yerine Mozilla GeckoView kullanır. Telemetri ve çökme
  raporu kurulmaz, Safe Browsing kapalıdır (adresler Google'a sorulmaz), Firefox'un Standart izleyici
  koruması ve siteler arası çerez yalıtımı açıktır. GeckoView'ın Google Play Hizmetleri'ne bağlı parçası
  (`play-services-fido`, giriş anahtarları için) derlemeden çıkarılmıştır.
- Web sekmesinin bağlandığı yerler: açtığın siteler, Mozilla (uBlock Origin kurulumu/güncellemesi,
  Firefox'un izleyici listeleri) ve uBlock Origin'in filtre listesi sunucuları.
- Telemetri, çökme raporlayıcı, reklam ya da Google Play Hizmetleri yoktur; fontlar uygulamanın içindedir.
- Geçmiş, abonelikler ve favoriler yalnızca telefonda tutulur, yedeklemeye de girmez (`allowBackup=false`).
- YouTube özellikleri doğası gereği YouTube sunucularıyla konuşur.

## Lisans

Copyright (C) 2026 matrixportalx

Bu program özgür yazılımdır: Free Software Foundation tarafından yayımlanan
GNU Genel Kamu Lisansı'nın (GPL) 3. sürümü ya da (tercihinize göre) daha sonraki
bir sürümü koşulları altında yeniden dağıtabilir ve/veya değiştirebilirsiniz.
Hiçbir garantisi yoktur. Ayrıntılar için [LICENSE](LICENSE) dosyasına bakın.
