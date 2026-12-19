# Lala360 — Durum

## 2026-12-19 — Staging D1 migration hazırlığı

- PR #27, feature/d1-persistent-memory dalında birleştirildi.
- Cloudflare staging Worker'ın bağlı olduğu D1: lala360-memory-staging.
- Staging dalı, özellik geliştirme dalından bağımsız ilerlediği için migration dosyaları bu dala ayrı ve dar kapsamlı PR ile taşınıyor.
- 0001_create_memories.sql staging dalında mevcut; eski id birincil anahtarlı şemayı tanımlıyor.
- 0002_create_auth_sessions.sql ve 0003_upgrade_legacy_memories.sql bu dal için eklendi.
- 0003, mevcut hafıza satırlarını koruyarak (user_id, id) birleşik birincil anahtarına geçiş yapar.
- Migration testleri, indeksin güvenli biçimde yeniden oluşturulmasını ve veri silme komutlarının bulunmadığını kontrol eder.
- CI, staging D1 kimliğinin Cloudflare'ın UUID biçiminde olmasına rağmen eski 32 karakterli hex biçimini zorunlu tuttuğu için başarısız oldu; doğrulayıcı ve testler gerçek UUID biçimini kabul edecek şekilde düzeltildi.
- Düzeltme sonrası CI yeniden çalışıyor; başarı doğrulanmadan PR açılmayacak.
- Bu PR yalnızca migration/test/durum dosyalarını içerir; Worker kodunu, staging veya production kaynaklarını değiştirmez.
- Cloudflare D1 migration henüz uygulanmadı; migration sırası ve D1 migration geçmişi uygulama öncesi doğrulanacak.
- Production kaynaklarına işlem yapılmayacak.

## Bilinen riskler

- Staging D1 migration geçmişinin dashboard/CLI üzerinden doğrulanması gerekiyor.
- 0003 öncesinde gerçek legacy tablo kolonları doğrulanmalı; beklenmeyen kolon farkında migration uygulanmamalı.
- Google oturum yenileme tabloları 0002 ile hazırlanır; mevcut staging Worker token-issuer mimarisi ayrı bir bileşendir.
