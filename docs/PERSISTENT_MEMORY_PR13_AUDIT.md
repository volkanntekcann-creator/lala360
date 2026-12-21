# PR #13 — Cloudflare D1 Kalıcı Hafıza Teknik Denetimi

Tarih: 21 Aralık 2026
İncelenen PR head: `fd22d874c297874d893e3f8aac488dc6c014099d`
Kapsam: Salt kod incelemesi ve CI kanıtı. Hiçbir kaynak kodu, D1 kaynağı, migration, secret veya dağıtım değiştirilmedi.

## Karar özeti

PR #13, Cloudflare Worker + D1 yönü için incelenmeye değer bir prototip temelidir; mevcut haliyle merge veya staging dağıtımı için hazır kabul edilmemelidir. CI başarısı yalnızca otomatik test/build kapsamını gösterir; gerçek D1, kimlik sağlayıcısı ve Android cihaz uçtan uca doğrulaması değildir.

## CI kanıtı

- Workflow: Android CI
- Run: [50318058182](https://github.com/volkanntekcann-creator/lala360/actions/runs/50318058182)
- Head SHA: `fd22d874c297874d893e3f8aac488dc6c014099d`
- Sonuç: success
- Başarılı adımlar: Cloudflare Worker ve staging statik kontrolleri, Gradle wrapper üretimi, Debug APK derlemesi, APK imza doğrulaması ve artifact yükleme.
- Bu run'da Android `testDebugUnitTest` adımı bulunmuyor. Dolayısıyla JVM testleri bu CI sonucu ile kanıtlanmış değildir.

## Doğrulanan güçlü taraflar

- D1 sorgularında kullanıcı sahipliği doğrulanmış JWT `sub` claim'inden türetiliyor; istemci `user_id` alanı sahiplik kaynağı olarak kullanılmıyor.
- JWT issuer/audience, süre ve imza doğrulaması için Worker testleri bulunuyor.
- CRUD ve iki kullanıcı arasında erişim izolasyonu için mock D1 testleri bulunuyor.
- API Worker ile test token issuer ayrı tutulmuş; test issuer kullanıcıları `user-a` ve `user-b` allowlist'iyle sınırlı.
- Staging konfigürasyonu ve statik deployment guard testleri eklenmiş.
- PR açıklaması, staging/production deployment yapılmadığını belirtiyor.

## Merge öncesi engeller

1. **Gerçek D1 kanıtı yok:** CRUD ve kullanıcı izolasyonu testleri fake/mock D1 üzerinde. Gerçek staging D1 üzerinde migration, CRUD, restart sonrası kalıcılık, iki kullanıcı izolasyonu ve silme doğrulanmadı.
2. **Kimlik doğrulama üretim çözümü değil:** Token issuer, test amacıyla iki sabit subject üretir. Google Credential Manager ID token doğrulaması veya gerçek kullanıcı kimliği akışı bu PR ile tamamlanmış değildir. Test issuer production'a taşınmamalıdır.
3. **Eski API uyumluluğu:** Android istek yolu `/chat` yerine `/v1/chat` olarak değişiyor. Mevcut production Worker'ın eski endpoint'i sunduğu kurulumlarda geriye uyumluluk riski var. Geçiş/adapter veya kontrollü sürümleme planı ve contract testi gerekir.
4. **Token saklama:** Android API token'ı `SharedPreferences` içinde tutuluyor. Üretim öncesi Android Keystore tabanlı güvenli saklama ve token yenileme/iptal davranışı ayrı bir PR'da ele alınmalı.
5. **Yerel hafıza aktarımı:** Aktarım başlatma/yeniden deneme ve yinelenen kayıt senaryoları için istemci tarafında kalıcı UUID + idempotency garantisi gösterilmemiş. Aynı title/detail karşılaştırması tek başına güvenilir kimlik değildir. Ağ yanıtı kaybolması ve aynı içerikli iki ayrı not senaryoları test edilmeli.
6. **Silme/ekleme UI güvenliği:** Ağ hatası, uygulamanın kapanması ve tekrar deneme sırasında kullanıcının girdiği notun kaybolmaması ve silme sonucunun doğru yansıtılması cihaz testleriyle doğrulanmalı.
7. **Şema onayı:** PR'da `backend/cloudflare-worker/migrations/0001_create_memories.sql` var. Bu D1 şema değişikliğidir; ayrı açık kullanıcı onayı olmadan uygulanamaz.
8. **CI kapsamı:** PR head için başarılı run mevcut olsa da `testDebugUnitTest` adımı yok. Android JVM testleri ve gerçek API sözleşme testleri eklenip başarılı CI kanıtı alınmalı.

## Dosya kapsamı

PR #13 toplam 19 dosya değiştiriyor: Android CI workflow'u, Android Gradle/Manifest/MainActivity, Worker API ve testleri, D1 migration, staging konfigürasyonları, token issuer ve dokümantasyon. Bu geniş kapsam tek seferde merge edilmemeli; doğrulanmış bileşenler küçük PR'lara ayrılmalı.

## Önerilen ayrıştırma sırası

- A: Android hafıza ekleme/silme akışında hata güvenliği ve kayıp önleme.
- B: Yerel hafıza UUID'si ve idempotent aktarım; yeni D1 alanı/indeksi gerekiyorsa önce şema önerisi ve kullanıcı onayı.
- C: Android Keystore token saklama ve token yaşam döngüsü.
- D: Eski `/chat` sözleşmesi ile `/v1/chat` geçiş uyumluluğu.
- E: Gerçek kimlik sağlayıcısı ve server-side token doğrulama.
- Ayrı onay kapısı: D1 migration, staging D1 oluşturma/uygulama, staging Worker deployment.

Her uygulama PR'ı kendi testlerini, CI/APK derlemesini ve geri alma planını taşımalıdır. Production Worker ve mevcut kurulu uygulama değiştirilmemelidir.

## Nihai durum

PR #13 açık ve merge edilmemiştir. Bu denetim PR'ı merge etmez, D1 oluşturmaz, migration çalıştırmaz, secret eklemez ve deployment başlatmaz.
