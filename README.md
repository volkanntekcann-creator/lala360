# Lala360

Lala360, Android üzerinde çalışan; sohbet, kişisel hafıza ve ilerleyen sürümlerde sesli etkileşimi bir araya getirmeyi hedefleyen yapay zekâ yol arkadaşıdır.

## MVP — ücretsiz çevrimdışı geliştirme sürümü

- Kotlin + Jetpack Compose tabanlı Android uygulaması.
- Türkçe sohbet arayüzü ve yerel, kural tabanlı test yanıt motoru.
- Sohbet geçmişi Android uygulama alanında kalıcı olarak saklanır.
- Kullanıcı hafıza notu ekleyebilir ve silebilir; notlar cihazda saklanır.
- Sohbet, hafızadaki kelimelerle basit eşleştirme yapabilir.
- İnternet izni veya API anahtarı gerekmez.

## Önemli sınırlar

Bu sürüm gerçek bir üretken yapay zekâ değildir. Yanıt motoru yalnızca arayüzü, yerel saklamayı ve temel akışı ücretsiz test etmek içindir. OpenAI API entegrasyonu sonraki aşamada güvenli bir sunucu üzerinden yapılmalıdır; API anahtarı Android uygulamasına gömülmemelidir.

Bu MVP'de henüz ses tanıma, sesli yanıt, arka plan hatırlatıcıları, bulut eşitleme, şifreli yedekleme veya OpenAI bağlantısı bulunmaz. Yerel veriler uygulama verileri temizlendiğinde silinir.

## Derleme

GitHub Actions, `main` dalına push veya pull request geldiğinde `assembleDebug` çalıştırır ve debug APK'yı workflow artifact olarak yayımlar.
