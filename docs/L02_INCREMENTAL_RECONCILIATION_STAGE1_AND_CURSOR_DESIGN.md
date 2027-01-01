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

**Karar: Aşama 1, Vectorize Worker binding'inin `getByIds(ids)` işlemiyle D1'deki bilinen her adayın beklenen vektör varlığını doğrulamalı; eksik veya metadata'sı beklenen tenant/memory ile uyuşmayan vektör yeniden embed edilip upsert edilmelidir.**

Gerekçe ve sınırlar:

1. Cloudflare Vectorize Worker API'si, bilinen ID listesindeki vektörleri döndüren `getByIds(ids)` işlemini destekler. Bu, D1'den türetilen beklenen ID'lerin varlığını kontrol etmeye yeterlidir. Kaynak: https://developers.cloudflare.com/vectorize/reference/client-api/ (31 Aralık 2026 tarihli API referansı).
2. Her aday için beklenen vector ID, mevcut tenant-key + memory ID türetme kuralıyla hesaplanır. `getByIds` sonucu yalnız ID varlığıyla değil, `metadata.user_key` ve `metadata.memory_id` eşleşmesiyle de doğrulanır.
3. Doğrulama çağrıları sınırlı gruplar halinde yapılır; tasarım başlangıç grubu 16 ID'dir. Bu 16, Cloudflare'ın belgelenmiş maksimum API sınırı iddiası değildir; Worker yükünü sınırlayan uygulama politikasıdır.
4. Metadata eşleşse bile `getByIds` beklenen ID'yi döndürmezse kayıt eksik sayılır ve yeniden embed/upsert edilir. Getirme hatası “vektör eksik” diye yorumlanmaz; hata olarak sayılır ve o kaydın sync metadata'sı başarılı şekilde güncellenmiş sayılmaz.
5. Vectorize yazımları eventual-consistent olduğundan, yeni upsert hemen `getByIds` ile görünmeyebilir. Bu durumda gereksiz bir sonraki yeniden deneme oluşabilir; D1 post-upsert içerik/tombstone kontrolü korunmalıdır. “Upsert kabul edildi” ile “vektör sorguda görünür” aynı durum değildir.
6. `getByIds` yalnızca istenen ID'leri kontrol eder; D1'de karşılığı olmayan tüm orphan vektörleri envanterlemez. Aşama 1 garantisi, en güncel 500 içindeki D1-kaynaklı beklenen vektörlerin varlık doğrulamasıdır. Tüm indeksin orphan taraması ve sayfalı envanteri ayrı operasyonel tasarım/kanıt gerektirir.
7. Bu karar kodlama için teknik yöndür; bu belge tek başına Worker değişikliği, canlı Vectorize sorgusu veya deployment izni değildir. Aşama 1 kod PR'ı ayrıca hazırlanıp CI ile doğrulanacaktır.

## 3. Ürün anlamı: 500 sınırı

“En güncel 500” şu anlama gelir:

1. Semantik aramada yalnızca D1'deki en son güncellenmiş 500 tombstone olmayan not uzlaştırılır ve indeks kapsamına alınır.
2. 500'den eski notlar D1'de tutulur; silinmiş sayılmaz. Ancak semantik aramada indeks dışında kalırlar.
3. Hafıza ekranında her zaman görünen, chat trace'ine bağlı olmayan sabit açıklama kullanılmalıdır:

   **“Semantik arama en güncel 500 hafıza notunu kapsar. Daha eski notların silinmez; saklanmaya devam eder, ancak semantik aramada kullanılmaz.”**

4. Bu açıklama ekran açıldığı anda, henüz chat isteği yapılmamış olsa da görünür olmalıdır. Son chat yanıtının `trace.corpus_truncated` alanı ekranın bilgi kaynağı değildir.
5. Bu yaklaşım debug trace'i ürün API'si olarak kullanmaz ve API değişikliği gerektirmez. Yerel not sayısı 500'ü aşarsa yerel bir ek uyarı düşünülebilir; bu sayı sunucu indeks durumunun kesin göstergesi diye sunulamaz.
6. Dinamik ve kesin sunucu durumu ileride istenirse dar kapsamlı bir durum alanı/ucu ayrı tasarlanır ve API kapsamı için ayrıca onay alınır. `include_trace: true` bu amaçla kullanılmayacaktır.

## 4. Aşama 1 — Şema eklemeden uygulama ve test planı

Kapsam: mevcut tablolar, mevcut kullanıcı bazlı arama anı uzlaştırma, hash/model/tenant karşılaştırması, Vectorize `getByIds` ile beklenen vektör varlığı kontrolü, 16'lık sınırlı embedding batch'leri, geçici aggregate metrikler ve sentetik regresyonlar.

Kapsam dışı: yeni tablo, migration, Cron, kalıcı metrik geçmişi, tüm indeks orphan envanteri, production/staging D1 veya Vectorize üzerinde yazma ve deployment.

### Metrik tanımları

Aşağıdaki test tablosundaki sayaçlar **hafıza kaydı adedidir**, API çağrısı veya embedding batch adedi değildir:

- **E (embedding):** Uzlaştırma için embedding modeline gönderilen hafıza kaydı adedi. Sorgu cümlesinin embedding'i bu sayaçta sayılmaz; ayrı `query_embedding_count` olmalıdır.
- **U (upsert):** Vectorize upsert isteğine eklenen hafıza vektörü adedi.
- **D (delete):** Eski tenant veya post-upsert stale temizliği için `deleteByIds` işlemine gönderilen vector ID adedi. Başarısız deneme de D içinde sayılır; başarı ve hata ayrı sayaçlarda tutulur.
- **Err (hata):** Başarısız embedding batch'i, getByIds doğrulama işlemi, upsert veya delete işlemi adedi. Hata sınıfı ayrıca etiketlenir.
- **Skip (atlanan):** O denemede bilerek indekslenmeyen aday kayıt adedi. Sebepler: mevcut vektör doğrulandı, 500 sınırının dışında kaldı, izin/tombstone/hesap filtresinden geçti veya post-upsert yarış kontrolünde stale bulundu. Sebep sayaçları ayrı tutulur.
- Ek sayaçlar: `candidate_count`, `vector_present_count`, `vector_missing_count`, `embedding_batch_count`, `upsert_success_count`, `delete_success_count`, `delete_failure_count`, `stale_after_upsert_count`, `consent_skipped_count`.
- `user_id`, memory ID, başlık, içerik, tenant anahtarı veya bunlardan türetilen kişisel tanımlayıcılar aggregate metriklere yazılmaz. Kalıcı metrik geçmişi bu aşamanın parçası değildir.

### 12 senaryolu test matrisi

| ID | Sentetik senaryo | Beklenen sonuç | E / U / D / Err / Skip |
|---|---|---|---|
| S1 | Hash, model ve tenant aynı; `getByIds` beklenen ID ve metadata'yı buluyor | Yeniden embedding/upsert yok; sync metadata korunur. | 0 / 0 / 0 / 0 / 1 |
| S2 | Yalnız içerik hash'i değişmiş | Yeni içerik embed edilir ve mevcut tenant vector ID upsert edilir. | 1 / 1 / 0 / 0 / 0 |
| S3 | Yalnız embedding model kimliği değişmiş | Yeni model ile yeniden embed/upsert yapılır; model metadata'sı güncellenir. | 1 / 1 / 0 / 0 / 0 |
| S4 | Yalnız tenant değişmiş; eski tenant vektörü silinebilir | Eski tenant ID için delete, yeni tenant ID için embed/upsert; çapraz tenant sonucu dönmez. | 1 / 1 / 1 / 0 / 0 |
| S5 | Hash + model + tenant aynı kayıtta birlikte değişmiş | Üç uyumsuzluk tek kayıt için tek embed/upsert'e birleşir; eski tenant vektörü silinir. | 1 / 1 / 1 / 0 / 0 |
| S6 | Sync metadata eşleşiyor ancak `getByIds` beklenen vector ID'yi bulamıyor | Eksik vektör saptanır; yeniden embed/upsert yapılır ve sync kaydı doğrulamadan sonra güncellenir. | 1 / 1 / 0 / 0 / 0 |
| S7 | Tenant değişmiş; eski tenant vektörünü silme işlemi hata veriyor | Yeni tenant'a upsert yapılmaz; işlem başarıyla indekslenmiş sayılmaz; hata metriği artar ve sonraki arama denemesi yeniden dener. | 1 / 0 / 1 / 1 / 1 |
| S8 | 501 uygun not var; en yeni 500'ün beklenen vektörleri eksik | Yalnız en yeni 500 embed/upsert edilir; 501. not D1'de kalır ve indeks dışı sayılır. | 500 / 500 / 0 / 0 / 1 |
| S9 | 33 değişmiş/eksik not var | Embedding batch dağılımı 16 + 16 + 1 olur; hiçbir batch 16'yı aşmaz. | 33 / 33 / 0 / 0 / 0 |
| S10 | Arama anı uzlaştırma sırasında embedding/upsert/getByIds hatası | Retrieval başarısızlığı chat isteğini düşürmez. D1 ile doğrulanmış istemci hafıza ID'leri varsa `server_verified` bağlamı kullanılır; yoksa hafıza notu eklenmez. Ham/başka hesaba ait vector sonucu kullanılmaz. | 1 / 0 / 0 / 1 / 1 |
| S11 | Upsert sürerken tombstone/DELETE commit olur | Post-upsert D1 kontrolü geç gelen vektörü siler; sync metadata yazılmaz ve not retrieval'a girmez. | 1 / 1 / 1 / 0 / 1 |
| S12 | Aynı kullanıcıda 1 değişmiş, 1 değişmemiş-vektörü-var, 1 metadata-eşleşiyor-ama-vektörü-yok kayıt; ayrıca başka kullanıcıya ait benzer fixture | Yalnız değişmiş ve eksik iki kayıt embed/upsert edilir; değişmemiş kayıt atlanır; diğer kullanıcı fixture'ı sorguya, sayaca veya bağlama girmez. | 2 / 2 / 0 / 0 / 1 |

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

Önerilen additive tablo (nihai migration SQL'i değil):

```sql
CREATE TABLE memory_reconcile_state (
  state_key TEXT PRIMARY KEY,
  cycle_id TEXT,
  cycle_max_user_id TEXT,
  last_user_id TEXT,
  lease_token TEXT,
  lease_until TEXT,
  lease_heartbeat_at TEXT,
  cycle_started_at TEXT,
  users_scanned INTEGER NOT NULL DEFAULT 0,
  users_succeeded INTEGER NOT NULL DEFAULT 0,
  users_failed INTEGER NOT NULL DEFAULT 0,
  last_cycle_completed_at TEXT,
  updated_at TEXT NOT NULL
);
```

- Tek state key: `global`.
- `cycle_id` her yeni tarama turunda benzersizdir.
- `cycle_max_user_id` tur başında sabitlenir; aynı turda üst sınır değişmez.
- `last_user_id` BINARY leksikografik sıralama ile ilerler; sorgu ve karşılaştırma aynı collation kullanır.
- Lease alanları aynı worker çalışmasının sahibi ve süresini tutar.
- Tur sayaçları ve son tamamlanan tur zamanı gözlemlenebilirlik içindir.
- Kullanıcı hafıza içeriği, memory ID veya ham hata metni bu tabloda tutulmaz.

### Tur başlangıcı ve sabit üst sınır

1. Lease alındıktan sonra yeni tur başlatılacaksa, o anda `memory_consent.enabled = 1` olan ve en az bir tombstone olmayan hafıza kaydı bulunan kullanıcıların en büyük `user_id` değeri `cycle_max_user_id` olarak yakalanır.
2. Tur boyunca sayfa sorgusu yalnızca `last_user_id < user_id <= cycle_max_user_id` aralığını tarar. Kullanıcı kimliği sıralaması BINARY collation ile tutarlı olmalıdır.
3. `cycle_max_user_id` sonradan gelen kullanıcılarla büyütülmez. Üst sınırdan büyük yeni kullanıcılar bir sonraki tura kalır.
4. Tur başladıktan sonra eklenen ve ID'si mevcut cursor ile üst sınır arasında kalan kullanıcı, cursor henüz o ID'yi geçmediyse bu tura dahil olabilir. Cursor gerisinde kalan yeni kullanıcı bir sonraki tura kalır. Bu davranış tasarımda açıkça kabul edilir.
5. Cursor üst sınıra ulaşıp başka uygun kullanıcı kalmadığında tur tamamlanır; `last_cycle_completed_at` yazılır ve sonraki tur için cursor sıfırlanır.

### Consent ve kullanıcı yaşam döngüsü

- Sayfa seçimi yalnızca `memory_consent.enabled = 1` hesaplarıyla join yapar.
- Her kullanıcı işlenmeden hemen önce izin D1'den yeniden okunur. İzin kaydı eksik, bozuk veya kapalıysa o kullanıcıya senkronizasyon yapılmaz; skip sayılır ve cursor ilerler.
- Sayfaya alındıktan sonra kullanıcı silinmişse veya artık uygun hafıza kaydı yoksa kullanıcı başarılı/işlenecek kayıt yok şeklinde tamamlanır; cursor kilitlenmez.
- Kullanıcı başka bir hesapla karıştırılmaz; her sync çağrısı tek bir user ID ve o kullanıcıdan türetilen tenant ile çalışır.

### Atomik lease, TTL, yenileme ve fencing

1. State satırı migration ile önceden oluşturulur. Lease alma tek atomik koşullu D1 UPDATE/UPSERT işlemidir: lease boş veya süresi dolmuşsa yeni benzersiz `lease_token` yazılır; etkilenen satır sayısı 1 değilse worker çıkar.
2. Başlangıç TTL'si için geçici tasarım değeri 120 saniye, heartbeat 30 saniyedir. Bunlar üretim ayarı değildir; sentetik yük testleri ve ölçülen p99 kullanıcı işleme süresine göre kod PR'ında kesinleştirilmelidir.
3. Lease yenileme yalnız aynı `lease_token` ve henüz dolmamış lease koşuluyla yapılır. Eski token lease'i yenileyemez.
4. Her cursor ilerletme ve tur tamamlama yazımı `WHERE lease_token = ? AND lease_until > now` koşuluyla atomik yapılır. Etkilenen satır sayısı 1 değilse lease kaybedilmiştir.
5. Lease kaybeden eski worker yeni kullanıcı işlemeye başlamaz ve cursor ilerletemez. O sırada devam eden harici Vectorize isteği anında geri alınamayabilir; post-upsert D1/tombstone kontrolü ve idempotent sync güvenlik ağı olarak korunur.
6. Testler aynı anda iki lease isteği, lease TTL dolumu, heartbeat, eski token yenileme denemesi ve eski worker'ın cursor update girişimini kapsamalıdır.

### Hata, retry ve kapasite politikası

- Bir kullanıcı için tur başına en fazla bir sync denemesi yapılır.
- Başarılı, izin nedeniyle atlanan veya hatayla biten her kullanıcıdan sonra cursor ilerletilir; hata tüm turu durdurmaz.
- Hata alan kullanıcı aynı tur içinde tekrar denenmez. Yeniden deneme, bir sonraki tam tarama turunda yapılır; retry aralığı “bir tam tur”dur ve gerçek süre kullanıcı sayısı/işlem süresine bağlı olarak ölçülür.
- Böylece sürekli hata veren tek hesap cursor'ı kilitlemez veya diğer hesapların kapasitesini tüketmez. `users_failed` tur sayacında görünür; hata veren hesap diğer hesaplar taranırken bir sonraki turu bekler.
- Per-user kalıcı backoff/dead-letter defteri bu minimal tasarımda yoktur. Hesap başına hata geçmişi veya artan backoff istenirse ayrı tablo ve ayrı şema onayı gerekir; ham hata metni saklanmaz.
- Lease kaybı, worker çökmesi veya tur yarıda kalması durumunda son lease-fenced cursor'dan devam edilir. Tekrar işleme hash/model/tenant/vector-presence kontrolüyle idempotent olmalıdır.

### Tur kimliği ve ölçüm

Her tur için en az şu değerler tutulur:

- `cycle_id`
- `cycle_max_user_id`
- `users_scanned`
- `users_succeeded`
- `users_failed`
- `cycle_started_at`
- `last_cycle_completed_at`
- `lease_heartbeat_at`

Tur tamamlanma koşulu ve sayaçların transaction sınırı testle kanıtlanmalıdır. Kullanıcı kimlikleri, içerik veya ham hata ayrıntısı metriklere eklenmemelidir.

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
