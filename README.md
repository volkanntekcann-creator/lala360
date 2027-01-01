# Lala360

## Güncel mimari ve çalışma durumu (2027-01-01)

Lala360 şu anda geçiş mimarisindedir: depoda Google JWT kullanan `/v1` API akışı ile geriye dönük uyumluluk için korunan `/chat` legacy akışı birlikte bulunur. Hedef mimari, kullanıcı bazlı Google oturumu ve sunucu tarafında doğrulanan açık hafıza izniyle çalışan `/v1` akışıdır. Legacy uç nokta bu dokümantasyon değişikliğinde kaldırılmamıştır.

| Alan | Depodaki kanıtlanmış durum | Canlı ortam notu |
| --- | --- | --- |
| Android / legacy `/chat` | Legacy istek oluşturucusu hafıza notları için boş liste ve kapalı izin değeri gönderir. Worker legacy geçmişinden yalnızca `user` rolündeki mesajları modele iletir; `assistant`, `system`, `tool` ve bilinmeyen roller düşürülür. Yerel hafıza notları ve eski assistant yanıtları bu yoldan modele aktarılmaz. | PR #201 kod ve regresyon testleri bu davranışı doğrular; canlı Worker deployment eşleşmesi ayrıca doğrulanmalıdır. |
| `/v1` kimlik doğrulama ve hafıza | Google JWT kimliği ve kullanıcı bazlı sunucu hafıza izni denetlenir. Hafıza yazma işlemleri açık izin gerektirir; izin okunamaması güvenli biçimde hata/kapalı davranışına yönelir. | Gerçek üretim binding ve secret durumu ayrıca doğrulanmalıdır. |
| Staging | Depodaki staging yapılandırması Google JWT, kullanıcı bazlı hafıza izni, D1, Vectorize, Workers AI ve rate-limit binding tanımlarını içerir. | Canlı kaynakların bu yapılandırmayla birebir aynı olduğu ayrıca doğrulanmalıdır; repo yapılandırması canlı kurulum kanıtı değildir. |
| Production | Depodaki production `wrangler.toml` içinde D1 ve Vectorize binding tanımları yoktur. | Cloudflare Dashboard'da ayrıca tanımlanmış binding bulunup bulunmadığı doğrulanmadı. D1 yoksa `/v1/chat` hafıza bağlamı olmadan sohbeti sürdürebilir; hafıza uç noktaları veritabanı kullanılamaz hatası verebilir. |

**Legacy kapatma kriteri:** Google oturumlu sürüm pilot kullanıcılara ulaştırılıp Google giriş, oturumun korunması/yenilenmesi ve sohbet akışı pilot ortamında doğrulandığında legacy `/chat` uç noktasını kapatma ayrı bir kod ve geçiş PR'ı olarak planla. Bu doküman PR'ı legacy uç noktayı kapatmaz.

**Açık ürün şeffaflığı riski (P1):** Sunucu D1 erişimi olmadığı için sohbet hafızasız sürdüğünde kullanıcıya görünür durum bildirimi henüz uygulanmış değildir. `memoryStatus: active | disabled | unavailable` benzeri API alanı ve Android göstergesi P1 önerisidir; API/uygulama değişikliği ayrı onay gerektirir.

**Hata davranışı notu (L-05 Soru 3 açık):** Hafıza yazma isteği izin/D1 kontrolü başarısız olduğunda 503 ile durabilirken sohbet okuma yolu hafızayı devre dışı bırakıp yanıt üretebilir. Yazmada kısmi kayıt riskini önlemek için fail-closed davranışın gerekçesi, okumanın hafızasız devam etmesinin kullanıcıya maliyeti ve bu kararın hangi koşullarda yeniden değerlendirileceği ayrı bir karar notunda belgelenecektir.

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

Bu sürümde sesli mesaj girişi ve yanıt seslendirmesi vardır. Konuşma tanıma, cihazda kullanılabilir Android konuşma tanıma hizmetine bağlıdır ve ses bu hizmetin sağlayıcısı tarafından işlenebilir; Lala360 sunucusuna ses dosyası gönderilmez, tanınan metin sohbet isteği olarak gönderilir. Sürekli arka plan dinleme, kulaklık üzerinden eller serbest tetikleme, arka plan bildirimleri, cihazlar arası bulut hafıza eşitlemesi, takvim entegrasyonu ve profesyonel Lala profilleri henüz yoktur. Hafıza notları varsayılan olarak yalnızca cihazda kalır ve AI isteğine gönderilmez. Kullanıcı Ayarlar bölümünden açıkça izin verirse notlar yanıt üretimi için sunucuya aktarılabilir; Android istemcisi bir isteğe en fazla 20 hafıza notu ekler ve Worker da modele iletilecek notları en fazla 20 kayıtla sınırlar. İzin kapatıldığında istemci, hafıza notlarıyla üretilmiş veya kaynağı bilinmeyen eski asistan yanıtlarını sonraki sunucu geçmişinden çıkarır; daha önce sunucuya gönderilmiş veriler geriye dönük olarak geri çekilemez.
