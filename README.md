# Altlens

Android'de oyun altyazılarını İngilizceden Türkçeye anında çeviren kişisel uygulama.
Ekranın alt kısmını okur (OCR), çevirir ve oyunun üstünde gösterir. Okuma ve çeviri telefonda çalışır (Google ML Kit).

## Nasıl çalışır

1. Uygulamada "Türkçe çeviri modelini indir" butonuna bas (bir kere, internet gerekir, yaklaşık 30 MB).
2. "Ekran üstünde gösterme" iznini ver.
3. "Çeviriyi başlat" butonuna bas, ekran kaydı isteğini onayla, oyunu aç.
4. Oyunun altyazısı ekranın neresindeyse "Altyazı alanı" çubuğuyla o kısmı kapsayacak şekilde ayarla.

Sağ üstteki hapa dokunarak çeviriyi duraklatıp sürdürebilirsin.

## Süre ve "kaldığın yerden devam"

- Günlük süre varsayılan 60 dakikadır, uygulamadan değiştirilir (0 = sınırsız).
- Süre dolunca çeviri durur ama altyazılar okunup sıraya alınır (en fazla 50 satır).
- Süre her gün gece yarısı yenilenir. Çeviri açıksa otomatik devam eder, sıradaki satırlar çevrilip geçmişe yazılır ve bildirim gelir.

## Telefona kurulum (bilgisayarsız)

Bu depo GitHub'a yüklenince "APK derle" iş akışı kendiliğinden çalışır ve APK'yı
**Releases > Altlens son sürüm** altına koyar. Telefonun tarayıcısından `app-debug.apk` dosyasını indirip aç,
"bilinmeyen kaynaklardan yüklemeye izin ver" isteğini onayla.

## Bilmen gerekenler

- Android 8 ve üstü gerekir. Android 14'te ekran kaydı izni her başlatışta tekrar sorulur.
- Bazı oyunlar ekran görüntüsü almayı engeller (FLAG_SECURE). Onlarda ekran boş görünür ve çeviri çalışmaz.
- Altyazı fontu çok süslü ya da çok küçükse OCR hata yapabilir.
- Çeviri kalitesi çevrimdışı modelin seviyesindedir. Yazılı konuşmalar için genelde yeterlidir.
