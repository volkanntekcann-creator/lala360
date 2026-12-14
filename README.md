# Lala360

Lala360, Android üzerinde çalışan; sesli etkileşim, kişisel hafıza ve hatırlatmaları bir araya getirmeyi hedefleyen yapay zekâ yol arkadaşıdır.

## MVP 0.1 — Unutmayan Lala

İlk sürümün odağı Türkçe sohbet ve kullanıcının açık onayıyla yönetilen kişisel hafızadır. Kapsam; kişi ve ilişki bilgileri, olaylar ve tarihler, görevler ve hatırlatmalar, arama, düzeltme ve silme akışlarıdır.

## Teknik başlangıç

- Android: Kotlin + Jetpack Compose
- İlk arayüz: Sohbet ve Hafızam
- CI: GitHub Actions ile debug APK derleme denemesi
- Kullanıcı kontrolü: sürekli mikrofon dinlemesi yok; ses girişi kullanıcı tarafından başlatılır
- Gizlilik: API anahtarları mobil uygulamaya gömülmez; kişisel veri saklama ve silme akışları ayrıca uygulanır

## Mevcut sınırlamalar

Mevcut ekranlar ilk arayüz iskeletidir. Henüz gerçek yapay zekâ servisi, kalıcı yerel/veritabanı hafızası, ses tanıma, sesli yanıt veya hatırlatma zamanlayıcısı bağlı değildir. APK'nın derlendiği de henüz doğrulanmamıştır.
