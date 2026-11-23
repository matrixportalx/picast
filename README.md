# PiCast

Raspberry Pi 3B+ üzerindeki [pi-panel](https://github.com/) ile birlikte çalışan Android uygulaması.

## Ne yapar

- **Web'de video bulma:** Uygulama içindeki WebView'da siteyi açarsın. Sayfanın yüklediği
  `.m3u8` / `.mp4` adresleri yakalanır ve listede görünür. "Gönder" ile TV'de oynatılır.
- **Oturum bilgisi aktarımı:** Referer, User-Agent ve çerezler Pi'ye iletilir. Cloudflare ya da
  başka bir bot koruması olan sitelerde video dosyası doğrudan sunucudan çekilir.
- **YouTube araması ve oynatma** panelin arama motorunu kullanır.
- **Uzaktan kumanda:** oynat/duraklat, ileri-geri, ses.
- **Paylaşma:** Başka bir uygulamadan link paylaş, PiCast'e gönder.

## Kurulum

1. **GitHub Secrets** (Actions → Secrets):
   - `PI_CAST_KEYSTORE` — imza anahtarının base64 hâli
   - `PI_CAST_STORE_PASSWORD`, `PI_CAST_KEY_ALIAS`, `PI_CAST_KEY_PASSWORD`

   Anahtar yoksa Actions "release" imzasız APK üretir (kurulum ama test için).

2. APK: Actions sekmesinden indir (veya Releases → `app-release.apk`).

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

## Lisans

MIT
