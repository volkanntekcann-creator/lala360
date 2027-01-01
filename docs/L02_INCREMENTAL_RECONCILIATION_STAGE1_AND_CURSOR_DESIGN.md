# L-02 — Artımlı Hafıza Uzlaştırma: Aşama 1 Test Planı ve Aşama 2 Cursor Tasarımı

Tarih: 2027-01-01  
Kaynak main: 0b3353386386cd0cfa1308a0e6c8d73b8500593a  
Durum: Aşama 1 mevcut şema ile uygulama tasarımı; kod PR'ı için kapsam sınırları belirlenmiştir. Aşama 2 tasarım önerisidir; tablo, migration, Cron ve canlı kaynak onayı yoktur.

## 1. Mevcut koddan doğrulananlar

Kaynak: `backend/cloudflare-worker/src/memory_retrieval.js`.

- Embedding modeli `@cf/baai/bge-m3`, vektör boyutu 1024.
- `MAX_INDEXED_MEMORIES = 500`; D1 sorgusu `updated_at DESC` sıralamasıyla 501 kayıt çeker. İlk 500 kayıt indekslenir; 501. kayıt yalnızca sınır aşımını belirlemek içindir.
- `EMBEDDING_BATCH_SIZE = 16`.
- Her kullanıcı için sync metadata `memory_vector_sync` tablosundan `memory_id, content_hash, embedding_model, tenant_key` alanlarıyla okunur.
- Kod içerik hash'i, embedding model kimliği ve tenant anahtarını ayrı ayrı karşılaştırır. Bunlardan biri değişirse yeniden embedding planlar.
- Tenant değişiminde önceki tenant anahtarından türetilen eski vector ID silinmeye çalışılır; yeni vector ID ve `user_key` metadata'sı yeni tenant ile yazılır.
- Vectorize upsert sonrasında D1 tekrar okunur. Silinmiş/tombstone'lu veya içeriği değişmiş kayıtların yeni vektörleri temizlenir; yalnız hâlâ güncel kayıtlar sync tablosunda işaretlenir.
- Arama anı uzlaştırma `syncUserMemories` üzerinden aktif kullanıcının arama akışında çalışır. Bu, tüm hesapları dolaşan arka plan Cron garantisi değildir.
- Mevcut fonksiyon `indexedCount`, `corpusCount`, `corpusTruncated` ve `freshVectors` döndürür. Kalıcı ölçüm geçmişi veya tüm kullanıcılar için oldest-unsynced metriği mevcut kodda kanıtlanmış değildir.
- Mevcut kod sync metadata eşleşmesini vektörün gerçekten var olduğunun kanıtı sayar. Vectorize içindeki beklenen vektörün kaybolduğu durum mevcut uygulamada tespit edilmez.
- Üretim `wrangler.toml` içinde Cron tanımı yoktur; staging yapılandırmasında beş dakikalık Cron tanımı vardır. Staging varlığı production Cron kanıtı değildir.

## 2. Eksik vektör kararı — Aşama 1 için çözüm

**Karar: Aşama 1, her kullanıcının sınırlı uzlaştırma partisi için Vectorize Worker binding'indeki `getByIds(ids)` işlemiyle D1'den türetilen beklenen vektörleri doğrular.** Bu, arama isteği içindeki mevcut `syncUserMemories` aşamasında çalışır; her kullanıcı için en fazla en güncel 500 uygun not kontrol edilir. Tam indeks taraması veya kullanıcılar arasında global envanter değildir.

### Kimlik, namespace ve doğrulama

1. Mevcut kimlik türetme kuralı korunur:
   - `tenantKey = HMAC-SHA256("lala360:vector-tenant:v1:" + userId, LALA_SESSION_SECRET)` (küçük harf hex).
   - `vectorId = SHA256("lala360:memory-vector:v1:" + tenantKey + ":" + memoryId)` (küçük harf hex).
   - Bu formül mevcut `hashUserId`, `hashText`, `vectorIdForMemory` koduyla aynıdır. ID, kullanıcı ve not kimliğine bağlıdır; ham kullanıcı kimliği vector ID içine yazılmaz.
2. Mevcut Worker kodunda Vectorize `namespace` alanı kullanılmıyor; upsert, query ve delete varsayılan namespace üzerinde çalışıyor. Aşama 1 yeni namespace eklemeyecek. Hesap ayrımı deterministic vector ID, `metadata.user_key` ve query filtresiyle korunur.
3. D1 adayları `memory_id` bazında 16'lık gruplara ayrılır; her grup için `env.MEMORY_INDEX.getByIds(expectedVectorIds)` çağrılır. 500 aday için en fazla 32 getirme çağrısı gerekir. 16, belgelenmiş API üst sınırı değil, uygulama yük sınırıdır.
4. Her dönen vektörde hem beklenen ID hem metadata doğrulanır:
   - `user_key` = mevcut kullanıcının `tenantKey` değeri,
   - `memory_id` = D1 satırının `id` değeri,
   - `embedding_model` = `@cf/baai/bge-m3`,
   - `content_hash` = D1 içerik alanının SHA-256 hash'i.
   Mevcut vektör metadata'sında yalnız `user_key` ve `memory_id` vardır. Aşama 1 upsert metadata'sına `embedding_model` ve `content_hash` ekleyecek; içerik veya başlık metadata'ya taşınmayacaktır.
5. Vektör ID bulunamazsa veya bu dört metadata alanından biri beklenen değerle uyuşmazsa kayıt doğrulanmış sayılmaz. İçerik hash'i/model/tenant D1 sync kaydından da değişmişse doğrudan yeniden embed/upsert yapılır. Tenant değişiminde eski tenant ID'si için mevcut delete davranışı korunur.
6. `getByIds` çağrısı hata verirse o çağrının kapsadığı hiçbir ID “eksik vektör” sayılmaz. `vector_lookup_error_count` ve `Err` birer başarısız API çağrısı kadar artar; `vector_missing_count` artmaz; o gruptaki kayıtlar embed/upsert edilmez ve D1 sync metadata'sı başarılıymış gibi güncellenmez. Sonraki arama isteği yeniden dener.
7. Cloudflare, upsert ve delete mutasyonlarının asenkron olduğunu ve vektörlerin genellikle birkaç saniye sonra görünür/silinmiş olduğunu belgeliyor. Uygulama için **60 saniyelik geçici görünürlük koruma penceresi** önerilir: D1 sync metadata'sı beklenen hash/model/tenant ile eşleşiyor ve `updated_at` son 60 saniye içindeyse, getByIds'te bulunmayan veya eski metadata döndüren vektör `visibility_pending` sayılır; yeniden embedding yapılmaz. 60 saniye sonrasında hâlâ yok/uyumsuzsa eksik/bozuk kabul edilip yeniden embed edilir. D1 içerik hash'i veya model/tenant değişmişse bu bekleme uygulanmaz. 60 saniye Cloudflare SLA'sı değildir; sentetik gecikme testleri ve ölçülen gecikmeye göre Aşama 1 kod PR'ında kesinleştirilecek uygulama eşiğidir.
8. `getByIds` yalnızca verilen ID'leri getirir; D1 karşılığı olmayan orphan vektörleri bulamaz. Bu yöntem orphan envanteri değildir ve öyle raporlanmayacaktır.
9. Kaynak: Cloudflare Vectorize API, `getByIds` işleminin belirtilen ID'lerdeki vektörleri values ve metadata ile döndürdüğünü; upsert/delete işlemlerinin asenkron olduğunu ve tipik olarak birkaç saniye sürdüğünü belirtir: https://developers.cloudflare.com/vectorize/reference/client-api/.
10. Bu karar kodlama yönüdür; bu belge Worker değişikliği, canlı Vectorize sorgusu veya deployment izni değildir.

## 3. Ürün anlamı: 500 sınırı

“En güncel 500” şu anlama gelir:

1. Semantik aramada yalnızca D1'deki en son güncellenmiş 500 tombstone olmayan not uzlaştırılır ve indeks kapsamına alınır.
2. 500'den eski notlar D1'de tutulur; silinmiş sayılmaz. Ancak semantik aramada indeks dışında kalırlar.
3. Hafıza ekranında her zaman görünen, chat trace'ine bağlı olmayan sabit açıklama kullanılmalıdır:

   **“Semantik arama en güncel 500 hafıza notunu kapsar. Daha eski notlar silinmez; saklanmaya devam eder, ancak semantik aramada kullanılmaz.”**

4. Bu açıklama ekran açıldığı anda, henüz chat isteği yapılmamış olsa da görünür olmalıdır. Son chat yanıtının `trace.corpus_truncated` alanı ekranın bilgi kaynağı değildir.
5. Bu yaklaşım debug trace'i ürün API'si olarak kullanmaz ve API değişikliği gerektirmez. Yerel not sayısı 500'ü aşarsa yerel bir ek uyarı düşünülebilir; bu sayı sunucu indeks durumunun kesin göstergesi diye sunulamaz.
6. Dinamik ve kesin sunucu durumu ileride istenirse dar kapsamlı bir durum alanı/ucu ayrı tasarlanır ve API kapsamı için ayrıca onay alınır. `include_trace: true` bu amaçla kullanılmayacaktır.

## 4. Aşama 1 — Şema eklemeden uygulama ve test planı

Kapsam: mevcut tablolar, mevcut kullanıcı bazlı arama anı uzlaştırma, hash/model/tenant karşılaştırması, Vectorize `getByIds` ile beklenen vektör varlığı kontrolü, 16'lık sınırlı embedding batch'leri, geçici aggregate metrikler ve sentetik regresyonlar.

Kapsam dışı: yeni tablo, migration, Cron, kalıcı metrik geçmişi, tüm indeks orphan envanteri, production/staging D1 veya Vectorize üzerinde yazma ve deployment.

### Metrik tanımları

Aşağıdaki test tablosundaki E/U/D/Skip sayaçları **hafıza kaydı adedidir**; Err başarısız API/işlem adedidir:

- **E (embedding):** Uzlaştırma için embedding modeline gönderilen hafıza kaydı adedi. Sorgu cümlesinin embedding'i bu sayaçta sayılmaz; ayrı `query_embedding_count` tutulur.
- **U (upsert):** Vectorize upsert isteğine eklenen hafıza vektörü adedi.
- **D (delete):** Eski tenant veya post-upsert stale temizliği için `deleteByIds` işlemine gönderilen vector ID adedi. Başarısız deneme de D içinde sayılır; başarı/hata ayrı tutulur.
- **Err (hata):** Başarısız API/işlem adedi. `getByIds` hatası bir çağrı, embedding batch hatası bir batch, upsert/delete hatası ilgili başarısız çağrı olarak sayılır.
- **Skip (atlanan):** O denemede bilerek indekslenmeyen veya güvenli biçimde ertelenen aday kayıt adedi. Sebep sayaçları ayrı tutulur.
- Ek sayaçlar: `candidate_count`, `vector_present_count`, `vector_missing_count`, `vector_metadata_mismatch_count`, `vector_lookup_error_count`, `vector_visibility_pending_count`, `embedding_batch_count`, `upsert_success_count`, `delete_success_count`, `delete_failure_count`, `stale_after_upsert_count`, `consent_skipped_count`.
- `getByIds` hatasında çağrı hata sayılır, fakat o çağrının adayları için `vector_missing_count=0` kalır; adaylar `lookup_error_deferred_count` ile ayrı gösterilir. 60 saniyelik görünürlük penceresindeki kayıtlar `vector_visibility_pending_count` ile sayılır.
- `user_id`, memory ID, başlık, içerik, tenant anahtarı veya bunlardan türetilen kişisel tanımlayıcılar aggregate log/telemetriye eklenmez. Cursor tablosundaki `last_user_id` ve `cycle_max_user_id` yalnız tarama konumudur; içerik veya kullanıcı bazlı metrik geçmişi değildir.

### 13 senaryolu test matrisi

Önceki 12 senaryo korunmuştur. Metadata doğrulaması S6 içinde dört ayrı sentetik uyumsuz metadata fixture'ıyla genişletilmiş; ayrıca `getByIds` hata/eksik ayrımını kanıtlamak için S13 eklenmiştir. Böylece mevcut kabul listesi artık 13 senaryodur.

| ID | Sentetik senaryo | Beklenen sonuç | E / U / D / Err / Skip |
|---|---|---|---|
| S1 | Hash, model ve tenant aynı; `getByIds` beklenen ID ve metadata'yı buluyor | Yeniden embedding/upsert yok; sync metadata korunur. | 0 / 0 / 0 / 0 / 1 |
| S2 | Yalnız içerik hash'i değişmiş | Yeni içerik embed edilir ve mevcut tenant vector ID upsert edilir. | 1 / 1 / 0 / 0 / 0 |
| S3 | Yalnız embedding model kimliği değişmiş | Yeni model ile yeniden embed/upsert yapılır; model metadata'sı güncellenir. | 1 / 1 / 0 / 0 / 0 |
| S4 | Yalnız tenant değişmiş; eski tenant vektörü silinebilir | Eski tenant ID için delete, yeni tenant ID için embed/upsert; çapraz tenant sonucu dönmez. | 1 / 1 / 1 / 0 / 0 |
| S5 | Hash + model + tenant aynı kayıtta birlikte değişmiş | Üç uyumsuzluk tek kayıt için tek embed/upsert'e birleşir; eski tenant vektörü silinir. | 1 / 1 / 1 / 0 / 0 |
| S6 | Beş fixture; D1 sync `updated_at` değeri 60 saniyelik koruma penceresinden eski: bir beklenen vektör yok; dört vektör sırasıyla `user_key`, `memory_id`, `embedding_model` veya `content_hash` metadata'sında uyumsuz | Beş kayıt da doğrulanmaz; her biri yeniden embed/upsert edilir. | 5 / 5 / 0 / 0 / 0 |
| S7 | Tenant değişmiş; eski tenant vektörünü silme işlemi hata veriyor | Yeni tenant'a upsert yapılmaz; işlem başarıyla indekslenmiş sayılmaz; hata metriği artar ve sonraki arama denemesi yeniden dener. | 1 / 0 / 1 / 1 / 1 |
| S8 | 501 uygun not var; en yeni 500'ün beklenen vektörleri eksik | Yalnız en yeni 500 embed/upsert edilir; 501. not D1'de kalır ve indeks dışı sayılır. | 500 / 500 / 0 / 0 / 1 |
| S9 | 33 değişmiş/eksik not var | Embedding batch dağılımı 16 + 16 + 1 olur; hiçbir batch 16'yı aşmaz. | 33 / 33 / 0 / 0 / 0 |
| S10 | Arama anı uzlaştırmada embedding batch hatası | Retrieval başarısızlığı chat isteğini düşürmez. D1 ile doğrulanmış istemci hafıza ID'leri varsa `server_verified` bağlamı kullanılır; yoksa hafıza notu eklenmez. Ham/başka hesaba ait vector sonucu kullanılmaz. | 1 / 0 / 0 / 1 / 1 |
| S11 | Upsert sürerken tombstone/DELETE commit olur | Post-upsert D1 kontrolü geç gelen vektörü siler; sync metadata yazılmaz ve not retrieval'a girmez. | 1 / 1 / 1 / 0 / 1 |
| S12 | Aynı kullanıcıda 1 değişmiş, 1 değişmemiş-vektörü-var, 1 metadata-eşleşiyor-ama-vektörü-yok kayıt (eksik vektörün sync `updated_at` değeri 60 saniyeden eski); ayrıca başka kullanıcıya ait benzer fixture | Yalnız değişmiş ve süresi geçmiş eksik iki kayıt embed/upsert edilir; değişmemiş kayıt atlanır; diğer kullanıcı fixture'ı sorguya, sayaca veya bağlama girmez. | 2 / 2 / 0 / 0 / 1 |
| S13 | Tek `getByIds` çağrısındaki 16 ID için Vectorize hata döndürüyor | 16 kayıt eksik sayılmaz; embedding/upsert yapılmaz; sync metadata korunur ve sonraki arama isteği yeniden dener. Chat fallback'i devam eder; bir API hatası sayılır. | 0 / 0 / 0 / 1 / 16 |

S7'de E=1 mevcut kodun embedding'i eski tenant delete işleminden önce yapması nedeniyle beklenen mevcut davranıştır. Uygulama PR'ı bu sırayı değiştirmeyi önerirse test sayacı ve maliyet davranışı ayrıca revize edilmelidir; eski tenant delete başarısızken yeni tenant upsert'e izin verilmez.

S10 için test yalnız retrieval fonksiyonunu değil, `v1.js` chat entegrasyonunu da kapsamalıdır: retrieval error → chat devam eder; yalnız D1 ile doğrulanmış istemci seçimleri varsa kullanılır, aksi halde hafıza bağlamı boş kalır. Bu davranış, retrieval hatasını kullanıcı yanıtı içinde ham hata veya doğrulanmamış vektör olarak göstermemelidir.

### Aşama 1 kabul kapıları

- S1–S12 sentetik D1/AI/Vectorize testleri geçmeli; her senaryoda E/U/D/Err/Skip sayaçları tam eşleşmeli.
- 500/501 ve 16'lık batch sınırları açık regresyonlarla korunmalı.
- Hash, model ve tenant karşılaştırmaları bağımsız ve birlikte değişim senaryosuyla test edilmeli.
- Metadata eşleşmesi tek başına yeterli kabul edilmemeli; `getByIds` eksik vektörü tespit etmeli.
- Tombstone ve post-upsert yarış testleri korunmalı.
- Arama anı retrieval hatasında chat fallback davranışı entegrasyon testiyle kanıtlanmalı.
- Hafıza ekranında 500 sınırı için yukarıdaki sabit açıklama görünür olmalı; trace veya chat isteğine bağımlı olmamalı.
- Yeni migration, yeni tablo, Cron veya production kaynağı değişikliği yapılmamalı.
- CI ve APK/Worker testleri yeni head SHA üzerinde çalıştırılmalı; canlı kaynaklara yazılmamalı.

## 5. Aşama 2 — Tüm hesaplar için Cron cursor tasarımı

Aşama 2 yalnız tasarımdır. Aşağıdaki tablo/alanlar öneridir; migration, Cron, binding veya canlı kaynak değişikliği için onay değildir.

### Neden mevcut tablolar güvenli cursor alanı sunmuyor?

- `memory_vector_sync` satır tanesi kullanıcı-hafıza kaydıdır; global scheduler cursor'ı buraya yazılmamalıdır.
- `memory_vector_cleanup` tombstone'a bağlı silme işleri içindir; global tarama cursor'ı değildir.
- `memory_deletions` silme tombstone defteridir; scheduler state eklemek veri anlamını bozar.
- `memory_consent` kullanıcı başına izin kaydıdır; scheduler cursor'ı izin verisiyle karıştırılmamalıdır.
- Bu nedenle global scheduler durumu ayrı bir state kaydında tutulmalıdır.

### Önerilen state kaydı

Önerilen additive tablo (nihai migration SQL'i değil; yalnızca tasarım örneği):

```sql
CREATE TABLE memory_reconcile_state (
  state_key TEXT PRIMARY KEY,
  cycle_id TEXT,
  cycle_max_user_id TEXT,
  last_user_id TEXT,
  cycle_started_at TEXT,
  cycle_completed_at TEXT,
  lease_token TEXT,
  lease_until TEXT,
  lease_heartbeat_at TEXT,
  users_scanned INTEGER NOT NULL DEFAULT 0,
  users_succeeded INTEGER NOT NULL DEFAULT 0,
  users_failed INTEGER NOT NULL DEFAULT 0,
  users_skipped INTEGER NOT NULL DEFAULT 0,
  last_cycle_completed_at TEXT,
  updated_at TEXT NOT NULL
);
```

- Tek state key: `global`.
- `cycle_id` her tur için benzersizdir. `cycle_completed_at IS NULL` turu aktif, dolu olması tamamlanmış turu belirtir.
- `cycle_max_user_id` tur başında sabitlenir; aynı turda üst sınır değişmez.
- `last_user_id` BINARY leksikografik sıralamayla ilerler; seçim ve karşılaştırma aynı collation kullanır.
- Lease alanları worker sahipliğini ve zaman sınırını tutar. Bütün zamanlar sabit biçimli UTC ISO-8601 metni olmalıdır; metinsel karşılaştırma bu biçime dayanır.
- `users_scanned = users_succeeded + users_failed + users_skipped` olmalıdır. Bu sayaçlar yalnız lease-fenced cursor update içinde birlikte değiştirilir.
- Kullanıcı hafıza içeriği, memory ID veya ham hata metni bu tabloda tutulmaz. `last_user_id` ve `cycle_max_user_id` yalnız cursor sınırlarıdır.
- Tablo, alanlar ve SQL örnekleri Aşama 2 tasarımıdır; migration onayı değildir.

### Tur başlangıcı ve uygulanabilir seçim sorguları

Lease sahibi worker, yeni tur başlatırken aşağıdaki sorguyla o anda izinli ve en az bir tombstone olmayan notu bulunan kullanıcıların üst sınırını yakalar:

```sql
SELECT MAX(mc.user_id COLLATE BINARY) AS cycle_max_user_id
FROM memory_consent mc
WHERE mc.enabled = 1
  AND EXISTS (
    SELECT 1
    FROM memories m
    WHERE m.user_id = mc.user_id
      AND NOT EXISTS (
        SELECT 1
        FROM memory_deletions d
        WHERE d.user_id = m.user_id
          AND d.memory_id = m.id
      )
  );
```

Her sayfa için consent koşulu sorgunun içindedir; yalnızca `enabled=1` hesaplar seçilir:

```sql
SELECT mc.user_id
FROM memory_consent mc
WHERE mc.enabled = 1
  AND (? IS NULL OR mc.user_id COLLATE BINARY > ?)
  AND mc.user_id COLLATE BINARY <= ?
  AND EXISTS (
    SELECT 1
    FROM memories m
    WHERE m.user_id = mc.user_id
      AND NOT EXISTS (
        SELECT 1
        FROM memory_deletions d
        WHERE d.user_id = m.user_id
          AND d.memory_id = m.id
      )
  )
ORDER BY mc.user_id COLLATE BINARY ASC
LIMIT ?;
```

Parametreler sırasıyla `last_user_id` (ilk sayfada NULL), `last_user_id`, sabit `cycle_max_user_id`, `PAGE_SIZE` şeklindedir. Sorgu yalnız user ID döndürür; kullanıcı hafızaları mevcut `syncUserMemories` fonksiyonuna tek tek verilir.

1. Lease alındıktan sonra `cycle_completed_at` doluysa yeni `cycle_id`, yeni `cycle_max_user_id`, NULL değerli `last_user_id`, sıfırlanmış sayaçlar ve yeni `cycle_started_at` ile tur başlatılır. Bu state update'i de lease token ve süresiyle fenced olmalıdır.

Yeni tur state'i için koşullu update örneği:

```sql
UPDATE memory_reconcile_state
SET cycle_id = ?,
    cycle_max_user_id = ?,
    last_user_id = NULL,
    cycle_started_at = ?,
    cycle_completed_at = NULL,
    users_scanned = 0,
    users_succeeded = 0,
    users_failed = 0,
    users_skipped = 0,
    updated_at = ?
WHERE state_key = 'global'
  AND lease_token = ?
  AND lease_until > ?
  AND (cycle_id IS NULL OR cycle_completed_at IS NOT NULL);
```

Bu update `meta.changes = 1` değilse worker yeni tur başlatamaz; cycle max sorgusu ile state yazımı arasındaki lease kaybı eski worker'ı durdurur.
2. `cycle_max_user_id` NULL ise o anda uygun kullanıcı yoktur; tur boş olarak tamamlanır.
3. Tur boyunca sayfa sorgusu yalnız `last_user_id < user_id <= cycle_max_user_id` aralığını tarar. Kullanıcı kimliği sıralaması BINARY collation ile tutarlı olmalıdır.
4. `cycle_max_user_id` sonradan gelen kullanıcılarla büyütülmez. Üst sınırdan büyük yeni kullanıcılar bir sonraki tura kalır.
5. Tur başladıktan sonra eklenen ve ID'si mevcut cursor ile üst sınır arasında kalan kullanıcı, cursor henüz o ID'yi geçmediyse bu tura dahil olabilir. Cursor gerisinde kalan yeni kullanıcı bir sonraki tura kalır.
6. Sayfa sorgusu boş döndüğünde tur tamamlanır; `cycle_completed_at` ve `last_cycle_completed_at` yazılır. Yeni tur bir sonraki scheduler çalışmasında başlar. Boş sayfa sorgusuyla tamamlama arasında eklenen kullanıcı bir sonraki turda yakalanır.

### Consent ve kullanıcı yaşam döngüsü

- Consent, sayfa seçim SQL'inde `memory_consent.enabled = 1` koşuluyla filtrelenir.
- Her kullanıcı işlenmeden hemen önce consent D1'den yeniden okunur. İzin kaydı eksik, bozuk veya kapalıysa o kullanıcıya senkronizasyon yapılmaz; `users_skipped` artırılır ve cursor ilerler.
- Sayfaya alındıktan sonra kullanıcı silinmişse veya artık uygun hafıza kaydı yoksa kullanıcı skip olarak tamamlanır; cursor kilitlenmez.
- Her sync çağrısı tek bir user ID ve o kullanıcıdan türetilen tenant ile çalışır. Başka kullanıcıya ait kayıtlar sayfaya veya sync fonksiyonuna taşınmaz.

### Atomik lease, TTL, heartbeat ve fencing SQL'i

Başlangıç tasarım parametreleri: **TTL 120 saniye**, **heartbeat 30 saniye**. Bunlar production ayarı değildir; p99 kullanıcı işleme süresi ve gerçek worker süresi sentetik yük altında ölçülerek Aşama 2 uygulamasında kesinleştirilmelidir.

Lease alma tek atomik D1 UPSERT'tir. `lease_token` her denemede yeni UUID, `lease_until` UTC now + 120 saniye, heartbeat ve updated alanları aynı now değeridir:

```sql
INSERT INTO memory_reconcile_state
  (state_key, lease_token, lease_until, lease_heartbeat_at, updated_at)
VALUES
  ('global', ?, ?, ?, ?)
ON CONFLICT(state_key) DO UPDATE SET
  lease_token = excluded.lease_token,
  lease_until = excluded.lease_until,
  lease_heartbeat_at = excluded.lease_heartbeat_at,
  updated_at = excluded.updated_at
WHERE memory_reconcile_state.lease_until IS NULL
   OR memory_reconcile_state.lease_until <= ?;
```

D1 sonucu `meta.changes = 1` değilse worker lease alamamıştır ve çıkar. Süresi dolmamış lease başka worker tarafından ele geçirilemez.

Heartbeat her 30 saniyede bir, yalnız aynı token ve henüz geçerli lease ile yenilenir:

```sql
UPDATE memory_reconcile_state
SET lease_until = ?, lease_heartbeat_at = ?, updated_at = ?
WHERE state_key = 'global'
  AND lease_token = ?
  AND lease_until > ?;
```

Her kullanıcı tamamlandıktan sonra cursor ve sayaçlar tek atomik işlemde ilerler:

```sql
UPDATE memory_reconcile_state
SET last_user_id = ?,
    users_scanned = users_scanned + 1,
    users_succeeded = users_succeeded + ?,
    users_failed = users_failed + ?,
    users_skipped = users_skipped + ?,
    updated_at = ?
WHERE state_key = 'global'
  AND cycle_id = ?
  AND lease_token = ?
  AND lease_until > ?
  AND (last_user_id IS NULL OR last_user_id COLLATE BINARY < ?);
```

Son parametre aynı kullanıcı ID'sidir; bu koşul cursor'ın geriye yazılmasını da engeller. Başarı/hata/skip parametreleri her kullanıcı için toplamda tam olarak 1 olmalıdır. `meta.changes != 1` ise worker lease/cycle sahipliğini kaybetmiştir; yeni kullanıcı işlemez ve sayaç/cursor yazmayı bırakır.

Sayfa sorgusu boş döndüğünde tamamlanma yazımı da fenced olur:

```sql
UPDATE memory_reconcile_state
SET cycle_completed_at = ?,
    last_cycle_completed_at = ?,
    updated_at = ?
WHERE state_key = 'global'
  AND cycle_id = ?
  AND lease_token = ?
  AND lease_until > ?;
```

1. Cursor ilerletme, tur sayaçları, tur başlatma, heartbeat ve tamamlanma yazımlarının tamamı hem `lease_token` hem `lease_until > now` koşulunu taşır. Yeni worker lease'i devralırsa eski token hiçbir state yazımını geçiremez.
2. Lease kaybeden eski worker bir sonraki kullanıcıya başlamaz. O sırada devam eden harici Vectorize isteği anında geri alınamayabilir; D1 post-upsert tombstone/içerik kontrolü ve idempotent sync korunur.
3. Lease kaybedildikten sonra biten harici işlem eski worker tarafından sayaçlara yazılamaz. Son cursor noktasından yeni worker tekrar işleyebilir; vektör varlığı/hash/model/tenant kontrolü gereksiz yazımı önlemelidir.
4. TTL/heartbeat ölçümleri worker p99 süresine göre ayarlanır. Heartbeat 30 saniyede bir; lease 120 saniyede dolar. Worker süresi TTL'yi aşabilecekse batch küçültülür veya heartbeat güvenli şekilde sıklaştırılır; lease süresini körlemesine büyütmek çözüm kabul edilmez.
5. Testler eşzamanlı iki lease isteği, lease TTL dolumu, heartbeat, eski token yenileme, lease kaybı sonrası eski cursor/sayaç update girişimi ve aynı anda tur tamamlama girişimini kapsar.

### Hata, cursor ilerleme, retry ve sürekli hata politikası

- Bir kullanıcı için tur başına en fazla bir sync denemesi yapılır.
- Başarılı sync sonrası `users_succeeded` artırılır; izin/uygunluk nedeniyle işlem yapılmayan kullanıcıda `users_skipped` artırılır; beklenmeyen sync hatasında `users_failed` artırılır. Her üç durumda da lease hâlâ geçerliyse cursor o kullanıcının ID'sine ilerler.
- Kullanıcı hatası tüm turu durdurmaz. Aynı kullanıcı aynı tur içinde yeniden denenmez; yeniden deneme bir sonraki tam tarama turunda yapılır.
- Sürekli hata veren hesap her yeni turda bir kez yeniden denenir; diğer hesapların taranmasını bloke etmez. Bu minimal tasarımda per-user kalıcı backoff veya dead-letter yoktur; otomatik olarak sonsuza dek atlanmaz. Operasyonel izleme toplam `users_failed` ve başarısızlık oranını izler. Kalıcı hata geçmişi, eşik tabanlı susturma veya per-user backoff istenirse ayrı şema/ürün kararı gerekir.
- Worker çökmesi veya lease kaybı sonrası son fenced cursor'dan devam edilir. Cursor update gerçekleşmeden önce işlem tamamlandıysa kullanıcı yeniden işlenebilir; sync idempotent olmalıdır.
- Lease kaybeden worker'ın cursor veya tur metriği update'i `changes=0` ile reddedilir. Bu nedenle eski worker yeni tur metriklerini bozmaz.

### Tur kimliği, sayaçlar ve tamamlanma tanımı

Her tur için aşağıdaki alanlar tutulur:

- Kimlik/sınır: `cycle_id`, `cycle_max_user_id`, `last_user_id`.
- Sayaçlar: `users_scanned`, `users_succeeded`, `users_failed`, `users_skipped`.
- Zamanlar: `cycle_started_at`, `cycle_completed_at`, `last_cycle_completed_at`, `lease_heartbeat_at`, `updated_at`.
- Lease: `lease_token`, `lease_until`.

Tur, sabit üst sınır dahilinde sayfa sorgusu artık uygun kullanıcı döndürmediğinde ve lease-fenced tamamlanma update'i tek satırı değiştirdiğinde tamamlanmış sayılır. `users_scanned = users_succeeded + users_failed + users_skipped` eşitliği tamamlanmada doğrulanır. Sonuç sayaçları tamamlanmış tur boyunca korunur; sonraki tur başlatılırken sıfırlanır. Cursor user ID değerleri log veya aggregate analitik olaylarına kopyalanmaz.

### Aşama 2 kabul kanıtı

- Çok sayıda sentetik kullanıcıda cursor tüm uygun kullanıcıları dolaşır ve ilk sayfaya kilitlenmez.
- `cycle_max_user_id` tur ortasında değişmez; sınır üstündeki yeni kullanıcı sonraki tura kalır.
- Consent sayfa sorgusunda filtrelenir ve kullanıcı işlenmeden önce yeniden doğrulanır.
- Kullanıcı eklenmesi/silinmesi, izin kapatılması, Cron kesilmesi, lease süresi dolması ve eşzamanlı Cron test edilir.
- Lease kaybeden eski worker cursor ilerletemez.
- Hata veren kullanıcı cursor'ı durdurmaz; sonraki tam turda yeniden denenir.
- Tur sayaçları ve son tamamlanma zamanı doğru ve tutarlı olur.
- Production Cron ve binding'ler canlı Dashboard'da salt okunur doğrulanır. Staging sonucu production kanıtı sayılamaz.

## 6. Pilot engeli ve onay sınırı

- Production Wrangler yapılandırmasında Cron tanımı yoktur. Production Cron yokluğu pilot engelidir.
- Staging Cron'un bulunması, production Cron'un varlığını veya production uzlaştırmasını kanıtlamaz.
- Aşama 1 uygulama PR'ı bu test planı, `getByIds` eksik vektör kararı ve 500 sınırı sabit UI metniyle sınırlı tutulmalıdır.
- Aşama 1 onayı yeni tablo/migration veya Cron izni değildir.
- Aşama 2 cursor tablosu ve Cron uygulaması henüz onaylanmamıştır. Migration gerekçesi, tam SQL, geriye uyumluluk ve rollback etkisi ayrı onaya sunulacaktır.
- Hiçbir staging/production D1 veya Vectorize kaynağına bu tasarım çalışması kapsamında yazılmamıştır.
