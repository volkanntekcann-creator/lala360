# Lala360 Kalıcı Hafıza Mimarisi — PR #10 / PR #13 Teknik Denetim

Tarih: 19 Aralık 2026  
Kapsam: GitHub PR kaynak kodu, testler, workflow logları, Android entegrasyonu ve yapılandırmaların salt okunur incelemesi.  
Sınır: Kod birleştirilmedi; veritabanı oluşturulmadı/değiştirilmedi; Cloudflare/Railway dağıtımı yapılmadı; mevcut uygulamaya dokunulmadı.

## Yönetici özeti

PR #10 (FastAPI + PostgreSQL) daha küçük ve mevcut sohbet Worker'ından ayrık bir hafıza servisi öneriyor. Ancak kimlik doğrulaması tek, uzun ömürlü Bearer token ve deployment başına tek kullanıcı varsayımına dayanıyor. PR #13 (Cloudflare Worker + D1) doğrulanmış HS256 JWT'nin `sub` claim'ini veri sahibi olarak kullanıyor; kaynak kodunda daha güçlü kullanıcı izolasyonu var. Buna karşılık PR #13 daha geniş kapsamlı bir API sözleşmesi değişikliği yapıyor, gerçek oturum/kimlik sağlayıcısı sunmuyor, token yenilemeyi çözmüyor ve üretim Worker yapılandırmasında D1 veritabanı kimliğini placeholder bırakıyor.

**Bu aşamada iki PR'dan hiçbiri birleştirilmeye veya üretime dağıtılmaya hazır değil.** PR #13 güvenlik modelinin yönü daha doğru; PR #10 ise mevcut uygulama/Worker mimarisini daha az sarsıyor. Nihai seçimden önce her iki PR'ın ana dala güncellenmesi ve eksik entegrasyonların kapatılması gerekiyor.

Her iki PR da yalnızca elle eklenen notların CRUD işlemlerini sağlıyor. Otomatik hafıza çıkarımı, anlamsal arama, önem/eskime yönetimi veya sunucu tarafında sohbet başına ilgili hafıza getirme yok. Android istemcisi notları getirip sohbet isteğine kendisi ekliyor; bu nedenle bunlar henüz tam bir “kalıcı hafıza motoru” değil, kalıcı not depolama API'leri.

## PR #10 — FastAPI + PostgreSQL

PR: https://github.com/volkanntekcann-creator/lala360/pull/10  
Head: `2ec3c2f36eadddd646f4949cadb48105c572fe99`  
Ana dosyalar:
- `backend/memory-api/app/main.py`
- `backend/memory-api/test_memory_api.py`
- `app/src/main/java/com/lala360/app/MainActivity.kt`
- `backend/memory-api/requirements.txt`
- `.github/workflows/android.yml`

### Kaynak konumları

- `backend/memory-api/app/main.py:67-108`: tek owner varsayılanı, startup `create_all()` ve Bearer doğrulaması; `:115-148`: owner filtreli CRUD.
- `backend/memory-api/test_memory_api.py:53-62`: iki owner izolasyon testi; `:73-93`: PostgreSQL round-trip testi.
- `app/src/main/java/com/lala360/app/MainActivity.kt:86-101`: yerel not aktarımı ve yerel anahtarın kaldırılması; `:145-171`: remote-only ekleme/silme.

### Olumlu bulgular

- SQLAlchemy sorguları parametreli ORM ifadeleri kullanıyor; SQL injection açısından doğrudan string birleştirme görülmedi.
- `authorize()` Bearer token'ı `hmac.compare_digest` ile karşılaştırıyor.
- Listeleme, güncelleme ve silme sorguları `user_id` koşuluyla sınırlandırılmış.
- Android yerel notları önce uzaktan okuyor, eksik notları tek tek gönderiyor, ardından uzaktan listeyi yeniden çekiyor. Bütün adımlar başarılı olmadan SharedPreferences içindeki yerel `MEMORY` anahtarını silmiyor. Bir ağ hatasında yerel notlar korunuyor.
- CI, PostgreSQL 16 servisi üzerinde round-trip testi de çalıştırıyor.

### Riskler ve eksikler

1. **Tek kullanıcı ve statik token:** `create_app()` içindeki `owner_id`, `LALA_MEMORY_USER_ID` yapılandırmasına bağlı; değer yoksa sessizce `default` kullanılıyor. Token kullanıcı kimliği taşımıyor. Aynı deployment/token'ı kullanan bütün istemciler aynı kullanıcı olarak görülür. Çok kullanıcılı ürün için uygun değil.
2. **Token yaşam döngüsü:** Token için son kullanma, yenileme, kullanıcı bazlı iptal veya kapsamlandırma yok. Token sızarsa sunucu tarafında değiştirilene kadar erişim devam eder.
3. **Şema yönetimi:** Uygulama açılışında `Base.metadata.create_all()` çağrılıyor. İlk tabloyu oluşturmak için yeterli; mevcut tabloya gelecek kolon/index değişikliklerini sürümlü ve kontrollü biçimde uygulayan Alembic benzeri migration sistemi değil.
4. **Yerel veri aktarımı:** Normal ağ kesintisinde yerel kopya korunuyor; ancak aktarım için sunucu tarafında idempotency anahtarı veya kalıcı migration kaydı yok. Eşit title/detail içeren iki ayrı yerel not, ara kesinti halinde tek uzaktaki kayıtla eşleştirilip ikinci kopyanın kaybolmasına yol açabilir. Tam eşleşmeye dayalı deduplikasyon semantik olarak güvenilir bir kayıt kimliği değildir.
5. **Çevrimdışı davranış ve form kaybı:** API yapılandırılmamışken yeni not ekleme engelleniyor; silme callback'i ise yine remote API çağırıyor. Ayrıca MemoryScreen, `onAdd()` çağrısından hemen sonra form alanlarını temizleyip diyaloğu kapatıyor (`MainActivity.kt:519-520`). API yoksa veya istek başarısızsa yeni not yerel diske de yazılmıyor; kullanıcının girdiği metin formdan kayboluyor. Yerel hafıza verisi ekranda görünse bile çevrimdışı CRUD korunmuyor.
6. **Android token saklama:** Hafıza token'ı SharedPreferences içine düz metin olarak yazılıyor; Android Keystore tabanlı şifreli saklama görünmüyor.
7. **Kurulum imzası:** `applicationId` mevcut `com.lala360.app` ile aynı ve versionCode 3. Bu, ancak mevcut kurulu APK'nın imza sertifikasıyla aynı sertifika kullanılırsa yerinde güncelleme olur. CI'daki `apksigner verify` yalnızca APK imzasının geçerli olduğunu kanıtlar; telefondaki kurulu APK ile sertifika eşleşmesini kanıtlamaz. Önceki imza uyuşmazlığı nedeniyle yerinde güncelleme uyumluluğu doğrulanmış değil.
8. **Hafıza kapsamı:** Android sohbet isteğine en fazla 20 not ekliyor. API tüm notları döndürse bile sohbet bağlamında yalnızca ilk 20 not var; anlamsal seçim yok.
9. **Üretim işletimi:** PostgreSQL yedekleme/geri yükleme, otomatik yedek doğrulaması, izleme, rate limit ve secret rotation prosedürü PR'da kanıtlanmıyor. Railway/hosting ve DB kaynakları kurulmamış.

### İzolasyon testi

`test_auth_and_user_isolation()` aynı test veritabanını kullanan iki FastAPI uygulamasıyla farklı `user_id` değerlerini test ediyor; outsider'ın liste sonucu boş. Ancak gerçek mimari tek owner/deployment olduğu için bu, kullanıcı kimliğinin token'dan türetildiğini kanıtlamıyor. Test outsider'ın bilinen bir kayıt kimliğiyle PUT/DELETE denemesini ayrıca kapsamıyor.

## PR #13 — Cloudflare Worker + D1

PR: https://github.com/volkanntekcann-creator/lala360/pull/13  
Head: `fd22d874c297874d893e3f8aac488dc6c014099d`  
Ana dosyalar:
- `backend/cloudflare-worker/src/index.js`
- `backend/cloudflare-worker/migrations/0001_create_memories.sql`
- `backend/cloudflare-worker/test/worker.test.js`
- `backend/cloudflare-worker/token-issuer/src/index.js`
- `backend/cloudflare-worker/test/token-issuer.test.js`
- `backend/cloudflare-worker/wrangler.toml`
- `backend/cloudflare-worker/wrangler.staging.toml`
- `app/src/main/java/com/lala360/app/MainActivity.kt`
- `app/build.gradle.kts`

### Kaynak konumları

- `backend/cloudflare-worker/src/index.js:51-101`: JWT doğrulama; `:135-198`: D1 hafıza CRUD ve kullanıcı filtreleri; `:153`: 100 kayıt sınırı; `:201-245`: sohbet bağlamı; `:248-288`: API yönlendirmesi.
- `backend/cloudflare-worker/migrations/0001_create_memories.sql:1-11`: D1 tablo ve indeks migration'ı.
- `backend/cloudflare-worker/test/worker.test.js:49-97`: gerçek D1 yerine kullanılan mock; `:247-273`: kullanıcılar arası izolasyon testi.
- `backend/cloudflare-worker/token-issuer/src/index.js:1`: test subject allowlist'i; `:61-148`: admin doğrulama ve token üretimi.
- `backend/cloudflare-worker/wrangler.toml:8-11`: production config'teki D1 placeholder; `scripts/validate-staging-config.mjs:25-53`: yalnızca UUID biçimi kontrolü.
- `app/build.gradle.kts:12-16`: ayrı test applicationId/version; `MainActivity.kt:86-101`: local migration; `:189-220`: `/v1/chat` ve response envelope.

### Olumlu bulgular

- `authenticate()` HS256 imzasını Web Crypto ile doğruluyor; `iss`, `aud`, `iat`, `nbf`, `exp` ve maksimum token ömrü denetleniyor.
- D1 sahibi yalnızca doğrulanmış JWT `sub` claim'inden alınıyor; istek gövdesi/query içindeki `user_id` dikkate alınmıyor.
- SELECT, INSERT, UPDATE ve DELETE sorguları parametreli `bind()` kullanıyor ve kullanıcı kimliğiyle sınırlandırılıyor.
- Migration dosyası tablo ve `(user_id, created_at DESC)` indeksini tanımlıyor.
- Worker testlerinde kullanıcı A'nın kullanıcı B'nin notlarını listeleyememesi, güncelleyememesi ve silememesi kontrol ediliyor.
- Token issuer ayrı Worker olarak tasarlanmış; admin token, HMAC secret ve rate-limit binding yoksa fail-closed davranıyor.

### Riskler ve eksikler

1. **Gerçek kullanıcı kimlik doğrulaması yok:** Token issuer yalnızca `user-a` ve `user-b` değerlerini kabul ediyor. Bunlar test kimlikleri; gerçek hesap, giriş, kullanıcı doğrulama veya hesap kurtarma akışı yok. Issuer tek bir `ADMIN_TOKEN` ile korunan test amaçlı token üreticisi.
2. **Token yenileme/iptal yok:** Varsayılan TTL 900 saniye. Android token'ı ayarlara kaydediyor ama otomatik yenileme veya refresh akışı yok. 15 dakika sonra token süresi dolduğunda kullanıcı elle yeni token almak zorunda kalır. JWT stateless olduğundan tek token'ı iptal etme mekanizması da yok.
3. **HS256 ortak sır:** API Worker token doğrulamak için imza sırrını da taşıyor. API Worker sırları ele geçirilirse token üretme kabiliyeti de elde edilir. Daha ileri üretim mimarisinde doğrulayıcıda yalnızca açık anahtar tutan asimetrik imza değerlendirilebilir.
4. **Üretim wrangler yapılandırması hazır değil:** PR'daki `backend/cloudflare-worker/wrangler.toml` dosyası D1 `database_id` alanını `REPLACE_WITH_CLOUDFLARE_D1_DATABASE_ID` bırakıyor. Bu dosya varsayılan Worker config'i. PR açıklaması staging kaynaklarının kurulmadığını söylüyor; static validator staging UUID biçimini kontrol ediyor, gerçek D1 kaynağının varlığını veya erişilebilirliğini doğrulamıyor. Merge sonrası varsayılan config ile deploy denemesi güvenli/çalışır kabul edilemez.
5. **Canlı API sözleşmesi kırılıyor:** Worker artık eski `/chat` rotasını sunmuyor; `/v1/chat` ve `{data:{reply}, request_id}` envelope kullanıyor. Eski APK `/chat` ve düz `reply` bekliyor. Bu Worker üretime yeni kodla dağıtılırsa eski APK sohbeti bozulur. Geriye uyumlu geçiş veya eşzamanlı istemci/Worker yayın planı şart.
6. **Test APK'sı mevcut uygulamaya güncelleme değil:** `app/build.gradle.kts` applicationId'yi `com.lala360.app.installtest` yapıyor. Mevcut uygulamanın verisini paylaşmaz; ayrı uygulama olarak kurulur. Eski uygulama korunur ama yerel hafıza ve ayarların yeni test uygulamasına otomatik aktarımı yok.
7. **D1 gerçek entegrasyon testi yok:** Worker testleri `fakeD1()` isimli JavaScript mock'u kullanıyor. CI gerçek Cloudflare D1 üzerinde migration uygulamıyor, SQL'i D1 motorunda çalıştırmıyor, staging CRUD/persistence testi yapmıyor.
8. **Liste sınırı:** `GET /v1/memories` en fazla 100 kayıt döndürüyor; pagination/cursor yok. Android de en fazla 20 notu sohbet bağlamına ekliyor. 100'den fazla notta eski kayıtlar UI'da görünmez; migration deduplikasyonu da ilk 100 kayda bakarak karar verir.
9. **Rate limit kapsamı:** Rate limiter token issuer'da ve IP bazlı; API'nin chat/memory endpoint'lerinde kullanıcı bazlı kota/rate limit yok. Issuer rate limiter'ın Cloudflare lokasyonları arasında global kesin kota olmadığı PR açıklamasında da belirtiliyor.
10. **Android token saklama:** JWT SharedPreferences içinde düz metin tutuluyor; otomatik yenileme ve güvenli token deposu yok.
13. **Çevrimdışı form kaybı:** `MemoryScreen` `onAdd()` çağrısından sonra alanları anında temizliyor (`MainActivity.kt:514-515`). API bağlantısı yoksa veya POST başarısızsa not yerel kayda alınmadığı için kullanıcının yazdığı içerik formdan kayboluyor.
11. **Migration/backup:** SQL migration dosyası var; fakat staging D1 üzerinde migration'ın uygulanması, yedek/export ve geri yükleme denemesi kanıtlanmadı.
12. **Chat hafızayı D1'den çekmiyor:** `handleChat()` D1 sorgusu yapmıyor; Android'in gönderdiği `memories` dizisini kullanıyor. Kalıcı depolama ile sohbet için sunucu tarafında retrieval birbirine bağlanmış değil.

### İzolasyon testi

`test/worker.test.js` içinde `one user's JWT cannot list, read, update, or delete another user's memory` testi var. Kullanıcı B'nin listesi boş; B'nin A'ya ait kayıt kimliğiyle PUT/DELETE istekleri 404 dönüyor. Ancak testin veritabanı `fakeD1()` mock'u; gerçek D1 üzerinde aynı senaryo çalıştırılmadı. Ayrıca ayrı bir GET-by-ID endpoint'i bulunmadığı için doğrudan GET-by-ID erişim testi yok.

## Test ve CI kanıtları

### PR #10

- Head commit: `2ec3c2f36eadddd646f4949cadb48105c572fe99`
- GitHub Actions PR run #96: https://github.com/volkanntekcann-creator/lala360/actions/runs/49553056416
- Durum: completed / success.
- FastAPI testleri: **4 passed**, 1 uyarı. Workflow PostgreSQL 16 servisi başlatıyor; `test_postgresql_roundtrip_when_configured` için `LALA_TEST_DATABASE_URL` veriliyor.
- Cloudflare Worker testleri: **20 test**, 0 skipped; workflow başarılı.
- Android debug APK build ve APK imza doğrulaması başarılı; v2 imza doğrulaması true.
- Bu CI gerçek hosting dağıtımı, kurulu telefondaki sertifika eşleşmesi veya Android cihaz testi değildir.

### PR #13

- Head commit: `fd22d874c297874d893e3f8aac488dc6c014099d`
- GitHub Actions PR run #184: https://github.com/volkanntekcann-creator/lala360/actions/runs/50318058182
- Durum: completed / success.
- Worker + token issuer + staging static validation: **29 test**, 0 skipped; workflow başarılı.
- Android debug APK build ve APK imza doğrulaması başarılı; v2 imza doğrulaması true.
- CI, gerçek D1 migration/CRUD, canlı token issuer, Cloudflare rate limit, gerçek Android cihaz ve eski APK ile geriye uyumluluk testi yapmıyor.

### Dağıtım sinyalleri

Her iki PR'da Cloudflare botunun eski commit'ler için preview build failed / not deployed yorumu var. PR #10 yorumu commit `80c06c0`, PR #13 yorumu `fd6a714` için. Bunlar güncel PR head commit'leri değil; güncel head için Cloudflare preview sonucu doğrulanamadı. GitHub Actions'ın yeşil olması Cloudflare preview deploy'unun başarılı olduğu anlamına gelmez.

## Karşılaştırma

| Boyut | PR #10 — PostgreSQL | PR #13 — D1 |
|---|---|---|
| Veri sahibi | Deployment env `LALA_MEMORY_USER_ID` | Doğrulanmış JWT `sub` |
| Kimlik doğrulama | Tek statik Bearer token | HS256 JWT, issuer/audience/expiry kontrolü |
| Kullanıcı izolasyonu | Tek kullanıcı deployment; multi-user değil | Kodda kullanıcı bazlı; mock D1 testi var |
| DB testi | CI PostgreSQL round-trip | Mock D1; gerçek D1 testi yok |
| Migration | Startup `create_all()`; sürümlü migration yok | SQL migration dosyası; gerçek D1'e uygulanmadı |
| Yerel aktarım | API başarıyla doğrulanana kadar yerel kopya tutuluyor; idempotency eksik | Aynı yaklaşım; GET 100 kayıtla sınırlı |
| Chat uyumluluğu | Eski Worker `/chat` sözleşmesi korunuyor | `/v1/chat` ve yeni envelope; eski APK uyumsuz |
| Android paket | Mevcut package adı; imza eşleşmesi bilinmiyor | `.installtest` ayrı package; mevcut veriyi taşımaz |
| Token yaşam döngüsü | Süresiz statik token | 900 sn varsayılan JWT; refresh yok |
| Operasyon | Ayrı PostgreSQL + API hosting gerekir | Cloudflare Worker + D1; staging kaynakları doğrulanmadı |
| CI | 4 Python + 20 Worker test; APK build | 29 Node test + static guard; APK build |
| Üretim hazır oluşu | Hayır | Hayır |

## Bilinmeyenler / henüz doğrulanamayanlar

- PR #10 PostgreSQL hosting hesabı, gerçek DB, TLS ingress, yedekleme/restore ve token rotation kurulumu.
- PR #10 CI APK sertifikasının kullanıcının cihazındaki kurulu APK sertifikasıyla aynı olup olmadığı.
- PR #13 staging D1 UUID'sinin gerçek Cloudflare hesabında mevcut ve API Worker'a bağlı olup olmadığı.
- PR #13 staging issuer/API Worker secrets, Cloudflare Access, gerçek rate limit ve token issuance davranışı.
- PR #13 gerçek D1 üzerinde migration, CRUD, veri kalıcılığı ve iki kullanıcı izolasyonu.
- Her iki PR'da Android cihaz üzerinde ilk kurulum, mevcut veriyi koruma, ağ kesintisi ve uygulama yeniden başlatma testleri.
- İki altyapının gerçek aylık maliyeti: kullanım hacmi, saklama, AI çağrıları, DB/hosting planı ve egress/limit bilgileri olmadan güvenilir rakam verilemez.
- Her iki branch de mevcut main'den geride: PR #10 main'den 3 commit, PR #13 2 commit geride. GitHub PR metadata'sı son kontrolde ikisi için de `mergeable=true` gösteriyor; yine de main güncellemeleri sonrası son CI/entegrasyon doğrulaması yapılmadan merge kararı verilmemeli.

## Teknik kanaat ve önerilen karar sırası

1. PR #13'ün kullanıcı kimliği/izolasyon modeli, Lala360'ın çok kullanıcılı uzun vadeli ürünü için PR #10'dan daha doğru temel.
2. Buna rağmen PR #13 şu an üretime hazır değil: gerçek auth/refresh, D1 kaynak/migration doğrulaması, eski `/chat` uyumluluğu, production wrangler config ve Android veri taşıma planı çözülmeli.
3. PR #10 daha az kırıcı bir geçiş sunuyor; fakat tek statik token + tek owner yaklaşımı kalıcı ürün mimarisi olarak kabul edilmemeli. Geçici tek kullanıcılı prototip olarak değerlendirilebilir.
4. Her iki PR'ın mevcut haliyle merge edilmesini önermiyorum. Önce ürünün kimlik doğrulama ve kullanıcı sahipliği modeli kararlaştırılmalı; ardından tek backend seçilip tek küçük PR halinde düzeltmeler yapılmalı.
5. Kullanıcı onayı olmadan hiçbir DB şeması, migration, merge veya dağıtım işlemi yapılmayacak.

**Bu rapor kaynak kodu ve GitHub CI kayıtlarının denetimidir; canlı sistem üzerinde penetrasyon testi veya staging/production doğrulaması değildir.**
