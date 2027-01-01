# L-02 — Artımlı Hafıza Uzlaştırma: Aşama 1 Test Planı ve Aşama 2 Cursor Tasarımı

Tarih: 2027-01-01  
Kaynak main: b29cab67bea6dc2f7733fc1e8a0036aaf600378e  
Durum: Aşama 1 uygulama kapsamı onaylı; Aşama 2 tasarım incelemesinde, uygulama ve şema onayı yok.

## 1. Mevcut koddan doğrulananlar

Kaynak: `backend/cloudflare-worker/src/memory_retrieval.js`.

- Embedding modeli `@cf/baai/bge-m3`, vektör boyutu 1024.
- `MAX_INDEXED_MEMORIES = 500`; D1 sorgusu `updated_at DESC` sıralamasıyla 501 kayıt çeker. İlk 500 kayıt indekslenir; 501. kayıt yalnızca `corpusTruncated` sinyalini belirlemek içindir.
- `EMBEDDING_BATCH_SIZE = 16`.
- Her kullanıcı için sync metadata `memory_vector_sync` tablosundan `memory_id, content_hash, embedding_model, tenant_key` alanlarıyla okunur.
- Kod; içerik hash'i, embedding model kimliği ve tenant anahtarını ayrı ayrı karşılaştırır. Bunlardan biri değişirse yeniden embedding planlar.
- Tenant değişiminde önceki tenant anahtarından türetilen eski vector ID silinmeye çalışılır; yeni vector ID ve `user_key` metadata'sı yeni tenant ile yazılır.
- Vectorize upsert sonrasında D1 tekrar okunur. Silinmiş/tombstone'lu veya içeriği değişmiş kayıtların yeni vektörleri temizlenir; yalnız hâlâ güncel kayıtlar sync tablosunda işaretlenir.
- Arama anı uzlaştırma `syncUserMemories` üzerinden aktif kullanıcının arama akışında çalışır. Bu, tüm hesapları dolaşan arka plan Cron garantisi değildir.
- Mevcut fonksiyon `indexedCount`, `corpusCount`, `corpusTruncated` ve `freshVectors` döndürür. Kalıcı ölçüm geçmişi veya bütün kullanıcılar için oldest-unsynced metriği mevcut kodda kanıtlanmış değildir.

## 2. Ürün anlamı: 500 sınırı

“En güncel 500” şu anlama gelir:

1. Semantik aramada yalnızca D1'deki en son güncellenmiş 500 tombstone olmayan not indekslenir.
2. 500'den eski notlar D1'de tutulur; silinmiş sayılmaz. Ancak semantik aramada indeks dışında kalırlar.
3. `corpusTruncated` yalnızca iç metrik olarak kalamaz. Hafıza ekranında açıkça “Semantik arama en güncel 500 notu kapsıyor; daha eski notların saklandığı, ancak semantik aramada kullanılmadığı” belirtilmelidir.
4. Kullanıcıya bu durum, veri kaybı veya not silinmesi gibi gösterilmemelidir.

## 3. Aşama 1 — Şema eklemeden uygulama ve test planı

Kapsam: mevcut tablolar, mevcut kullanıcı bazlı arama anı uzlaştırma, içerik/model/tenant karşılaştırması, sınırlı batch ve geçici aggregate metrikler. Yeni tablo, migration, tüm kullanıcıları dolaşan Cron veya canlı D1/Vectorize testi yoktur.

### Test matrisi

| ID | Senaryo | Beklenen sonuç |
|---|---|---|
| S1 | İçerik hash'i, model ve tenant değişmemiş | Embedding çağrısı ve Vectorize upsert yapılmaz; mevcut sync kaydı korunur. |
| S2 | Yalnız içerik değişmiş | Yalnız değişen not yeniden embed edilir; hash güncellenir. |
| S3 | İçerik aynı, embedding model kimliği değişmiş | Not yeniden embed edilir; yeni model metadata'sı yazılır. |
| S4 | İçerik/model aynı, tenant anahtarı değişmiş | Eski tenant vector ID silinir; yeni tenant ID ve user_key ile upsert yapılır; çapraz hesap sonucu dönmez. |
| S5 | 501+ not var | updated_at DESC sırasındaki en yeni 500 indekslenir; corpusTruncated=true olur; eski kayıtlar D1'den silinmez. |
| S6 | 33 değişmiş not var | Embedding çağrıları 16 + 16 + 1 sınırında yapılır; daha büyük tek batch oluşmaz. |
| S7 | Tombstone bulunan not | Embedding girdisine girmez, Vectorize arama sonucuna dönmez ve sync metadata'sı yeniden oluşturulmaz. |
| S8 | Vectorize upsert sürerken not güncellenir | D1 post-upsert karşılaştırması eski vektörü temizler; eski içerik sync edilmiş sayılmaz. |
| S9 | Vectorize upsert sürerken DELETE/tombstone oluşur | Geç gelen vektör silinir; tombstone'lu not yanıt bağlamına dönmez. |
| S10 | Embedding veya upsert hata verir | Başarısız kayıt sync edilmiş olarak işaretlenmez; sonraki arama anı denemesi tekrar deneyebilir. |
| S11 | İki kullanıcı aynı memory ID benzeri değerlerle işlem yapar | D1 sorgusu, tenant vector ID ve Vectorize filter kullanıcı izolasyonunu korur. |
| S12 | Değişmemiş kayıtlar ve birkaç değişmiş kayıt karışık | Yalnız değişmiş/eksik/modeli farklı/tenant'i farklı kayıtlar embedding'e girer; sayaçlar doğru ayrıştırılır. |

### Aşama 1 ölçüm metrikleri

Yeni tablo olmadan, işlem sırasında hesaplanan aggregate değerler:

- `eligible_memory_count`: en yeni 500 içinde uzlaştırmaya aday not sayısı.
- `unsynced_count`: sync metadata'sı olmayan veya içerik/model/tenant eşleşmeyen kayıt sayısı.
- `oldest_unsynced_age_ms`: uzlaştırmaya aday en eski bekleyen kaydın yaşı.
- `content_hash_mismatch_count`, `embedding_model_mismatch_count`, `tenant_mismatch_count`.
- `embedding_batch_count`, `embedding_failure_count`, `vector_upsert_failure_count`.
- `stale_vector_cleanup_count`, `indexed_count`, `corpus_count`, `corpus_truncated`.

Metrikler not içeriği, başlık, memory ID, ham user ID veya tenant anahtarı içermemelidir. Kalıcı metrik geçmişi istenirse bu ayrı bir veri saklama/şema kararıdır. Aşama 1'de metrikler request/işlem kapsamlı olmalı; D1'e analitik satır yazılmamalıdır.

### Aşama 1 kabul kapıları

- S1–S12 sentetik D1/AI/Vectorize testleri geçmeli.
- 500/501 ve 16'lık batch sınırları açık regresyonlarla korunmalı.
- Hash, model ve tenant karşılaştırmaları birbirinden bağımsız test edilmeli.
- Tombstone ve post-upsert yarış testleri korunmalı.
- Kullanıcıya 500 sınırı görünür olmalı; eski notların saklandığı ve yalnız semantik indeks dışında kaldığı açıkça anlatılmalı.
- Yeni migration, yeni tablo, Cron veya production kaynağı değişikliği yapılmamalı.
- CI ve testler yeni head SHA üzerinde çalıştırılmalı; canlı kaynaklara yazılmamalı.

## 4. Aşama 2 — Tüm hesaplar için Cron cursor tasarımı

### Neden mevcut tablolar güvenli cursor alanı sunmuyor?

- `memory_vector_sync` satır tanesi kullanıcı-hafıza kaydıdır. Her satırın `memory_id`, hash, model ve tenant anlamı vardır. Sentetik/sentinel satır eklemek gerçek hafıza senkronizasyon metadata'sını kirletir ve mevcut sorgu varsayımlarına bağlanır.
- `memory_vector_cleanup` yalnızca tombstone'a bağlı silme işleri içindir; migration 0007 bileşik foreign key ile `memory_deletions` tablosuna bağlıdır. Global tarama cursor'ı burada tutulamaz.
- `memory_deletions` silme tombstone defteridir; scheduler state eklemek veri anlamını bozar.
- `memory_consent` kullanıcı başına izin kaydıdır; global scheduler imleci izin verisiyle karıştırılmamalıdır.
- Depoda doğrulanmış mevcut bir durable KV/queue binding'i bulunmadığı varsayılmamalı; canlı Dashboard envanteri ayrıca doğrulanmalıdır.

Sonuç: mevcut tablolarda cursor saklamayı önermiyorum. Sağlam, anlaşılır ve geriye uyumlu çözüm küçük, ayrı bir state tablosudur. Bu yalnızca tasarım önerisidir; migration onayı değildir.

### Önerilen minimal state tablosu

```sql
CREATE TABLE memory_reconcile_state (
  state_key TEXT PRIMARY KEY,
  last_user_id TEXT,
  lease_token TEXT,
  lease_until TEXT,
  updated_at TEXT NOT NULL
);
```

- Tek bir sabit state_key (ör. `global`) kullanılır.
- `last_user_id` round-robin kullanıcı cursor'ıdır.
- `lease_token` ve `lease_until` aynı Cron işinin eşzamanlı çalışmasını engellemek içindir.
- Tabloya kullanıcı içeriği, not ID'si veya kişisel veri yazılmaz.
- Bu tablo mevcut uygulama tablolarına eklenir; eski kayıtları dönüştürmez veya silmez. Eski uygulama kodu tabloyu okumadığı için additive migration geriye uyumludur. Cron kodu migration doğrulanmadan etkinleştirilmemelidir.

### Adil dolaşım algoritması

1. Cron kısa süreli lease alır; geçerli lease varsa ikinci worker çıkış yapar.
2. Cursor'dan sonra gelen kullanıcılar `SELECT DISTINCT user_id FROM memories WHERE user_id > ? ORDER BY user_id LIMIT ?` ile seçilir.
3. Sayfa boşsa cursor null'a sarılır ve bir sonraki döngü ilk kullanıcıdan devam eder.
4. Her kullanıcı için Aşama 1'deki en güncel 500 notluk uzlaştırma çalışır; 500'den eski notlar indeks dışı kalır.
5. Her kullanıcı denemesi tamamlandıktan sonra cursor ilerletilir. Bir kullanıcı hatası bütün kullanıcıların ilerlemesini durdurmamalıdır; başarısız kullanıcı sonraki tam turda yeniden denenir ve hata aggregate metriğe yansır.
6. Worker beklenmedik biçimde kesilirse son tamamlanmış cursor'dan devam edilir. Tekrar işleme güvenlidir; hash/model/tenant eşleşmesi gereksiz embedding'i önler.
7. Lease süresi dolarsa başka Cron devralabilir. Cursor güncellemesi lease token koşuluyla yapılmalıdır.
8. Kullanıcı sayısı, tur süresi ve oldest-unsynced-age ölçülmeden “her kullanıcı X dakikada kesin uzlaştırılır” garantisi verilmez.

### Aşama 2 için gereken ek kanıt

- Çok sayıda sentetik kullanıcıda cursor sayfalarının tüm kullanıcıları dolaştığı ve ilk sayfaya kilitlenmediği kanıtlanmalı.
- Sayfa sınırında kullanıcı eklenmesi/silinmesi, Cron kesilmesi, lease süresinin dolması ve eşzamanlı Cron test edilmeli.
- Sürekli hata veren tek hesabın diğer hesapları süresiz aç bırakmadığı kanıtlanmalı.
- Cursor turunun en yeni 500 sıralamasını değiştirmediği ve hesap izolasyonunu koruduğu kanıtlanmalı.
- Production Cron ve binding'ler canlı Dashboard'da salt okunur doğrulanmalı. Staging sonucu production kanıtı sayılamaz.

### Vectorize orphan vektör sınırı

Vectorize arama sonuçları, indeksin tüm kayıtlarını sayfalı biçimde envanterlemekle aynı şey değildir. Kodda query/upsert/deleteByIds/describe kullanımı görülür; tam vektör envanter API'si doğrulanmadan “bütün orphan vektörler bulunur ve temizlenir” garantisi verilemez. Aşama 1 yalnız D1'de bilinen kullanıcı/hafıza kimlikleriyle ilişkilendirilebilen stale vektörleri test eder. D1 karşılığı bulunmayan, ancak Vectorize içinde kalan tüm olası kayıtların eksiksiz taraması ayrı sağlayıcı yeteneği ve tasarım kanıtı gerektirir; bilinmeyen vektörlere toplu silme uygulanmaz.

## 5. Pilot engeli ve onay sınırı

- Depodaki production Wrangler yapılandırmasında Cron tanımı yoktur. Production Cron yokluğu pilot engeli olarak kaydedilir.
- Staging Cron'un bulunması, production Cron'un varlığını veya production uzlaştırmasını kanıtlamaz.
- Aşama 1 onayı yeni tablo/migration veya Cron izni değildir.
- Aşama 2 cursor tablosu ve Cron uygulaması henüz onaylanmamıştır. Migration gerekçesi, tam SQL, geriye uyumluluk ve rollback etkisi ayrı onaya sunulacaktır.
- Hiçbir staging/production D1 veya Vectorize kaynağına bu tasarım çalışması kapsamında yazılmamıştır.
