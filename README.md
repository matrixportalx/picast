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

2. APK: Actions sekmesinden indir.

3. Uygulamada **⚙ → Pi adresi** gir (ör. `10.36.232.241`, port `8080`) → **Kaydet**.

4. **Kodu TV'de göster** → TV ekranındaki 4 haneli kodu gir → **Eşleştir**.

## Güvenlik

- Anahtar (token) telefonun özel deposunda, Pi'de yalnızca SHA-256 özeti olarak tutulur.
- Panel yalnızca `http(s)` adreslerini açabilir; dosya sistemine erişemez.
- İstekler `Referer` / `Cookie` gibi başlıklar açısından doğrulanır (satır sonu reddi).

## Lisans

MIT
