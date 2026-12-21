# Hafıza Laboratuvarı — Gerekli Operasyonel Kontroller

Bu liste ürünün staging ve pilot güvenilirliği için gerekli altyapıyı tanımlar. Mevcut varlıklar kanıtlanmadan tamamlandı kabul edilmez.

## 1. Gözlemlenebilirlik

- Her API isteğine rastgele `request_id` ver; Android ve Worker loglarında aynı kimliği taşı.
- Loglarda içerik, transkript, hafıza metni, token, e-posta ve ham kişisel veri tutma. Kullanıcı kimliğini gerekiyorsa takma kimlik/HMAC ile ilişkilendir.
- Ölçümler: endpoint latency p50/p95, hata oranı, auth başarısızlığı, D1 hata/timeout, hafıza create/read/update/delete sayıları, refresh rotation başarısızlığı.
- Hafıza olay günlüğü: olay tipi, memory_id, zaman, sürüm ve aktör; içerik yerine mümkün olan en az metadata.
- Alarm: 5xx artışı, D1 hata artışı, auth anomali, rate-limit patlaması, deletion gate ihlali.
- Staging ve production log/metric alanları ayrı; production'a yalnız onaylı erişim.

## 2. Hata izleme

- Worker istisnaları ve Android crash'leri için hata izleme sağlayıcısı veya Cloudflare yerleşik log/analytics akışı seç.
- PII/secret redaction, retention ve erişim rolleri tanımlanmadan dış hata izleme servisine kullanıcı içeriği gönderme.
- Hataları sınıflandır: auth, network, D1, schema/version, retrieval, model provider, quota.
- Kullanıcıya gösterilen hata mesajı teknik ayrıntı veya secret sızdırmamalı.

## 3. Yedekleme ve geri yükleme

- D1 için otomatik yedekleme/export stratejisi, saklama süresi ve şifreleme/erişim modeli belirle.
- Yedekleme başarılı logu tek başına yeterli değil: izole staging veritabanına restore provası yap.
- İlk pilot öncesi en az bir başarılı restore provası ve bütünlük kontrolü zorunlu.
- Hedefler: pilot için RPO ≤ 24 saat, RTO ≤ 4 saat; gerçek servis gereksinimiyle yeniden onaylanmalı.
- Yedek dosyası production verisi içeriyorsa erişim, saklama ve silme politikası ayrı değerlendirilir.

## 4. Geri alma

- Worker sürümü için önceki doğrulanmış sürüme dönüş adımı belgeli ve prova edilmiş olmalı.
- D1 migration'ları mümkün olduğunca expand/contract biçiminde; eski Android sürümüyle uyumsuz yıkıcı değişiklik yok.
- Şema değişikliği için forward migration, veri uyumluluğu kontrolü ve geri dönüş/restore planı PR içinde yer almalı.
- Geri alma, silinmiş kullanıcı verisini yedekten tekrar görünür hale getirmemeli; tombstone/silme olayları restore sonrası da uygulanmalı.
- Production rollback/deploy yalnızca Volkan'ın açık onayıyla.

## 5. Sürüm ve API uyumluluğu

- API yanıtlarında açık sürüm ve hata sözleşmesi; geriye uyumlu eklemeler tercih edilmeli.
- Android istemcisi eski Worker yanıtlarını güvenli ele almalı; bilinmeyen alanları yok saymalı.
- Token issuer/audience, refresh rotation, token expiry ve cihaz saati sapması test edilmeli.
- Her istekte idempotency key veya eşdeğer tekrar güvenliği; mobil ağ kesintisinde çift kayıt oluşmamalı.
- Minimum desteklenen Android sürümü, target SDK ve sürüm yükseltme yolu belgeli olmalı.

## 6. Hız sınırlama ve abuse koruması

- Login challenge, refresh, hafıza yazma ve pahalı AI uç noktalarına kullanıcı/IP bazlı rate limit.
- Brute force, challenge replay, token reuse, request size ve burst testleri.
- Kullanıcı başına günlük/aylık AI bütçe sınırı; beklenmeyen maliyet artışında fail-closed veya kullanıcıya açık kota uyarısı.
- Rate limit yanıtı Retry-After ve kararlı hata kodu içermeli.

## 7. Test kapsamı

- Birim: memory normalization, deduplication, temporal ordering, update conflict, tombstone, deletion.
- Entegrasyon: Android → Worker → D1; auth, refresh, create/read/update/delete/export.
- Sözleşme: API schema, token claims, error codes, version compatibility, idempotency.
- Güvenlik: account isolation, authorization bypass, replay, injection, privacy leakage, deletion resurrection.
- Dayanıklılık: offline retry, duplicate request, timeout, D1 unavailable, provider unavailable, process death.
- Gerçek cihaz: Android 13+ izinler, background restrictions, app reinstall/update, token persistence.
- Eval: 40 sentetik vaka; aynı hakem; kategori skorları; maliyet ve latency.
- CI'da test raporları saklanmalı; test geçmediğinde PR merge edilmemeli.

## Mevcut doğrulama durumu

Bu belge gereksinim listesidir; listedeki sistemlerin kurulduğu veya test edildiği anlamına gelmez. Staging auth ve D1 migration doğrulaması `DURUM.md` içinde kayıtlıdır. Gerçek cihaz Google login, tam E2E, restore provası ve production gözlemlenebilirliği henüz kanıtlanmış kabul edilmez.
