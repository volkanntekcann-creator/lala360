# Lala360

Lala360, Android üzerinde çalışan Türkçe kişisel sohbet ve hafıza asistanının ilk AI destekli MVP sürümüdür.

## Bu sürümde bulunanlar

- Kotlin + Jetpack Compose Android uygulaması.
- Türkçe sohbet arayüzü.
- Android konuşma tanıma hizmetiyle Türkçe sesli mesaj girişi.
- Android Text-to-Speech ile Lala yanıtlarını otomatik seslendirme; kullanıcı sesli yanıtı kapatabilir.
- Sohbet geçmişinin ve kullanıcının eklediği hafıza notlarının cihazda saklanması.
- Hafıza notu ekleme, listeleme ve silme.
- Cloudflare Worker üzerinden gerçek üretken yapay zekâ bağlantısı.
- Cloudflare Workers AI kullanımı: bu Worker akışında OpenAI API anahtarı kullanılmaz.
- Bağlantı ayarlarının telefonda saklanması ve kaydedildiğinin ekranda gösterilmesi.
- Yanıt beklenirken gönderim düğmesinin kilitlenmesi ve durum göstergesi.
- Worker için otomatik Node.js testleri ve Android debug derlemesi.

## AI sağlayıcısı ve ücretsiz kullanım

Worker, Cloudflare Workers AI bağlamasını kullanır. Varsayılan model `@cf/meta/llama-3.1-8b-instruct-fp8-fast` olarak ayarlanmıştır. Cloudflare'ın yayımladığı ücretsiz Workers AI kotası günlük 10.000 Neuron'dur; model ve token uzunluğuna göre kaç yanıt alınabileceği değişir. Kota aşımında Free plan istekleri durdurabilir. Güncel koşullar: https://developers.cloudflare.com/workers-ai/platform/pricing/

## Cloudflare kurulumu

1. Cloudflare hesabında Workers AI hizmetini etkinleştir.
2. Worker'ı bu klasörün yapılandırmasıyla dağıt: `npx wrangler deploy --config backend/cloudflare-worker/wrangler.toml`.
3. Uygulamaya özel güçlü bir erişim anahtarı oluştur ve yalnızca Worker secret olarak kaydet: `npx wrangler secret put LALA_CLIENT_TOKEN --config backend/cloudflare-worker/wrangler.toml`.
4. Worker adresini ve aynı erişim anahtarını Android uygulamasındaki Ayarlar sekmesine gir.

OpenAI API anahtarı kullanılmaz ve Android uygulamasına herhangi bir sağlayıcı anahtarı gömülmez. `LALA_CLIENT_TOKEN` mobil uygulamaya girildiğinden, dağıtılmış APK'dan çıkarılabilir; bu nedenle bu MVP anahtarı gerçek çok kullanıcılı üretim kimlik doğrulaması yerine geçmez. Herkese açık yayın öncesinde kullanıcı bazlı kimlik doğrulama, kota/abuse koruması ve gizlilik politikası eklenmelidir.

## Derleme ve test

- Android: `gradle --no-daemon assembleDebug`
- Worker testleri: `node --test backend/cloudflare-worker/test/worker.test.js`

GitHub Actions, Android debug APK'sını derler, Worker testlerini çalıştırır ve APK'yı artifact olarak yayımlar.

## MVP sınırları

Bu sürümde sesli mesaj girişi ve yanıt seslendirmesi vardır. Konuşma tanıma, cihazda kullanılabilir Android konuşma tanıma hizmetine bağlıdır ve ses bu hizmetin sağlayıcısı tarafından işlenebilir; Lala360 sunucusuna ses dosyası gönderilmez, tanınan metin sohbet isteği olarak gönderilir. Sürekli arka plan dinleme, kulaklık üzerinden eller serbest tetikleme, arka plan bildirimleri, cihazlar arası bulut hafıza eşitlemesi, takvim entegrasyonu ve profesyonel Lala profilleri henüz yoktur. Hafıza notları bu sürümde yerel kalır ve AI isteğine otomatik gönderilmez. Bunlar sonraki geliştirme aşamalarıdır.


## PostgreSQL kalıcı hafıza (0.3.0 geliştirme dalı)

- `backend/memory-api`: FastAPI + PostgreSQL (psycopg) servisi.
- Tek `memories` tablosu: `id`, `user_id`, `content`, `type`, `created_at`, `updated_at`.
- Elle ekleme, listeleme, güncelleme ve kalıcı silme uçları.
- Android uygulamasında ayrı hafıza API adresi ve ayrı erişim anahtarı alanları.
- İlk bağlantıda cihazdaki eski notlar sunucuya taşınır; taşıma başarılı olmadan cihazdaki kopya silinmez.
- Otomatik hafıza çıkarma bu sürümde yoktur.

### Hafıza API dağıtımı

`backend/memory-api` dizinindeki README, Dockerfile ve `.env.example` dosyalarına bak. Dağıtım ortamında `DATABASE_URL`, `LALA_MEMORY_API_TOKEN` ve `LALA_MEMORY_USER_ID` ayarlanmalıdır. Android Ayarlar ekranına dağıtılmış API'nin HTTPS adresi ve ayrı API token'ı girilir. Bu depo değişikliği servisi kendi başına internete dağıtmaz; barındırma hesabı ve PostgreSQL veritabanı gerekir.
