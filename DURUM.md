# Lala360 — Durum

## 2026-12-19 — Staging D1 migration yürütücüsü

- PR #27 ve PR #28 staging dalına birleştirildi.
- Cloudflare staging Worker: `lala360-staging`; bağlı D1: `lala360-memory-staging`.
- Staging D1 kimliği: `26305032-dcaf-45d0-9039-fab9081d4d72`.
- Salt-okunur incelemede mevcut `memories` tablosunun altı kolonlu legacy şeması doğrulandı; `0001_create_memories.sql` ile eşleşiyor.
- İnceleme sırasında `memories` tablosunda 0 kayıt vardı.
- D1 üzerinde Wrangler migration geçmişi/tablosu bulunmadı; henüz hiçbir migration uygulanmadı.
- Cloudflare Dashboard D1 arayüzünde migration dosyalarını uygulayan bir işlem bulunmadığından SQL Console üzerinden elle migration çalıştırılmayacak.
- `0002_create_auth_sessions.sql` ve `0003_upgrade_legacy_memories.sql` staging migration dizininde mevcut. 0003 mevcut hafıza kayıtlarını koruyarak birleşik `(user_id, id)` birincil anahtarına geçiş yapar.
- Bu PR, staging D1 migration'larını yalnızca özel işaretli staging push'unda Wrangler ile çalıştıracak bir GitHub Actions yürütücüsü ekler. Hedef Worker, D1 adı ve D1 UUID'si sabit doğrulanır; `CLOUDFLARE_API_TOKEN` yoksa işlem başlamadan güvenli biçimde durur.
- Android CI, staging hedefli PR'larda da çalışacak şekilde genişletilir.
- Workflow üretim Worker'ına veya üretim D1'ine deploy/migration komutu içermez.
- Migration uygulaması tamamlanana kadar staging D1 şeması değişmiş sayılmaz.

## Bilinen riskler

- GitHub Actions `CLOUDFLARE_API_TOKEN` secret'ının mevcut olduğu henüz doğrulanmadı. Eksikse workflow D1'e dokunmadan başarısız olur.
- Migration geçmişi yok; Wrangler ilk çalıştırmada kendi `d1_migrations` kayıt tablosunu oluşturup dosyaları sıralı uygular.
- 0003 migration'ı öncesinde doğrulanan legacy tablo yapısıyla uyumludur; beklenmeyen bir şema farkında workflow doğrulama/test aşamasında durdurulmalıdır.
- Production kaynaklarına işlem yapılmayacak.
