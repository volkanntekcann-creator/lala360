# Lala360 Kalıcı Hafıza — Mimari Karar ve Uygulama Planı

Tarih: 19 Aralık 2026  
Durum: Mimari A kullanıcı tarafından seçildi; kod/şema/staging/dağıtım onay kapıları yürürlükte.  
İnceleme girdileri: PR #10/#13 kaynak kodu ve CI kayıtları; kullanıcının ilettiği Claude bağımsız denetim özeti. Claude raporunun ham dosyası bu çalışma alanında bulunmadığından, Claude'ye atfedilen ek bulgular kullanıcının aktardığı beş maddeyle sınırlıdır.


## 0. Kullanıcı tarafından onaylanan bağlayıcı kararlar ve yürütme planı

Tarih: 19 Aralık 2026. Bu bölüm, aşağıdaki eski taslak önerilerle çelişen yerlerde önceliklidir.

### Mimari ve PR sırası
- Seçilen mimari: **Cloudflare Worker + D1 (A)**. FastAPI + PostgreSQL (PR #10) seçilmedi; PR #10 ana dala alınmayacak.
- PR #13 ana dala birleştirilmeyecek. Yalnızca kaynak kodu denetiminden geçen D1 bileşenleri yeni entegrasyon dalına seçilerek aktarılacak.
- PR-C (FastAPI `default` owner fallback) kapsam dışıdır.
- Entegrasyon dalı: `feature/d1-persistent-memory`, güncel `main` üzerinden oluşturulacak. PR-A, PR-B, PR-D ve PR-E bu dalı hedefleyen ayrı PR'lardır. Her PR sırayla açılır; bir önceki incelenip entegrasyon dalına birleştirilmeden sonraki başlatılmaz. Sonunda tek bir bütünleşik PR `main` hedefine açılır.
- PR-A: form kaybını önleme ve kalıcı yerel pending/outbox.
- PR-B: UUID tabanlı kimlik ve idempotent aktarım. Var olan D1 primary key yeterli değilse migration/şema taslağı kullanıcıya sunulup açık onay alınmadan uygulanmaz.
- PR-D: Android Keystore ile token/secret şifreli saklama; eski plaintext değerler şifreli yazma ve read-back doğrulanmadan silinmez.
- PR-E: **ilk sürümde yalnızca gerçek Google girişi**. Android Credential Manager ile Google ID token alınır; Worker tarafı imza, issuer, audience ve expiry doğrulamasını yapar; kullanıcı kimliği yalnızca doğrulanmış provider subject'inden türetilir. Firebase ve e-posta bağlantısı sonraki aşamadır.
- PR #13 içindeki `user-a` / `user-b` test token issuer yalnızca testte kalır; üretim koduna, release artefact'ına veya üretim Worker'ına taşınmaz.

### Worker ve ortam ayrımı
- Mevcut üretim Worker'ı değiştirilmez. Yeni sürüm yalnızca ayrı bir staging Worker adı ve ayrı staging binding'leriyle hazırlanır.
- Staging Worker/D1 kaynağı oluşturma, migration uygulama ve dağıtım ayrı kullanıcı onayı gerektirir. Bu belge bunları yetkilendirmez.
- Üretim Worker'ına yönelik deploy, route/binding/secret değişikliği bu iş akışının kapsamı dışındadır.

### İmza anahtarı planı — henüz işlem yapılmayacak
- Önce mevcut CI APK'sının debug mı release mi imzalı olduğu kanıtlanır: Gradle build variant/signingConfig, CI workflow komutları ve APK `apksigner verify --print-certs` çıktısı birlikte incelenir. CI imzasının telefondaki kurulu uygulamayla aynı olduğu ayrıca cihazdaki sertifika SHA-256 özetiyle karşılaştırılmadan söylenemez.
- Güncellenebilir APK için öneri: tek, sabit **release keystore**; aynı applicationId için tüm sürümlerde aynı sertifika. Debug anahtarı yayın imzası olarak kullanılmaz.
- Anahtar üretimi bu görevde yapılmayacak. Önce kullanıcıya algoritma/alias, saklama ve kurtarma planı sunulur; açık onay alınır.
- Saklama planı: keystore dosyası şifreli çevrimdışı birincil kopya + iki ayrı güvenli konumda şifreli yedek; parolalar ayrı bir parola kasasında; erişim sınırlı; SHA-256 sertifika özeti ve kurtarma talimatı çevrimdışı kayıtlı. Keystore ve parolası aynı yerde tutulmaz. Anahtar kaybı halinde aynı package name için güncelleme imzası kaybedilebilir; yeni anahtar üretmek eski uygulamanın üzerine güncelleme garantisi vermez.

### Yerel hafıza taşıma kabul matrisi
- Mevcut telefondaki uygulama kaldırılmaz, verisi temizlenmez ve üzerine imza eşleşmesi kanıtlanmamış APK kurulmaz.
- Önce mevcut yerel hafıza için mümkün olan salt okunur export/backup alınır; test kopyasıyla taşıma denenir. Export yolu mevcut uygulama sürümünde yoksa cihaz verisine erişim yöntemi ve güvenli kopya üretimi ayrıca doğrulanır; veri çıkarımı mümkün değilse bu kapı başarısız/engelli olarak raporlanır.
- Önce/sonra kayıt sayısı, UUID/kimlik, başlık, içerik, oluşturulma zamanı, Türkçe karakter/emoji, boş alanlar ve silinmiş kayıt sınırı karşılaştırılır.
- Aynı başlık/içerikte farklı iki not ayrı kayıt olarak korunur; aktarım tekrarı duplicate üretmez; ağ/işlem kesintisi sonrası devam eder.
- Eski uygulama ve yerel veri her test boyunca korunur. Gerçek telefonda doğrulama yapılana kadar emülatör/mock testi cihaz taşıma kanıtı sayılmaz.

### Geri alma planı
- **PR-A:** Kod geri alınırsa yerel pending/outbox kayıtları silinmez; eski UI'ya dönüşte kayıtlar yerel depoda korunur. Geri alma öncesi pending kayıtlar export edilir; ağ onayı gelmeyen kayıtlar otomatik temizlenmez.
- **PR-B:** UUID/idempotency alanları korunur; eski istemci davranışına geçişte kayıtlar silinmez veya yeniden kimliklendirilmez. Geri alma, duplicate üretmeyecek şekilde önceki API yoluna kontrollü dönüş ve snapshot ile yapılır.
- **PR-D:** Şifreli okuma başarısızsa eski plaintext alanı silinmez; çift-okuma/geri dönüş penceresi korunur. Keystore sorunu veri silme sebebi yapılmaz; yeniden giriş gerektiren token'lar yeniden doğrulanır.
- **PR-E:** Google auth kademeli açılır; mevcut oturum/token yolu, yeni akış doğrulanana kadar staging'de korunur. Geri alma sırasında refresh/session kayıtları ve kullanıcı verisi silinmez; backend eski istemci sözleşmesini desteklemeye devam eder. Token iptali ancak geri alma ve oturum etkisi test edildikten sonra yapılır.
- **Staging/Worker:** Staging sürümünde başarısızlıkta önceki staging Worker sürümüne dönülür; D1 verisi için restore öncesi bağımsız export alınır. Destructive restore yapılmadan önce veri farkı incelenir. Üretim Worker'ı hiçbir aşamada rollback hedefi veya test alanı değildir.
- **APK:** Önceki sürüme dönüş yalnız aynı release sertifikasıyla ve veri silmeden denenir. Uygulamayı kaldırma/clear-data yoluyla rollback yasaktır. İmza uyumsuzluğu varsa güncelleme durdurulur; yan yana test uygulaması/backup tabanlı alternatif plan sunulur.

### İlk sürüm ve yayın kapıları
- İlk sürümden önce PR-A, PR-B, PR-D, PR-E, backup/restore provası ve mevcut telefondaki yerel hafıza taşıma testi tamamlanmalıdır.
- Genel kullanıcı yayını öncesi PR-G (veri export/delete/audit) ve KVKK metinleri/hukuk incelemesi zorunludur.
- Kullanıcı/tenant başına ayrı uygulama katmanı şifreleme anahtarı ilk sürüm kapsamından ertelenmiştir; bu, sağlayıcı at-rest encryption ve TLS gerekliliklerini ortadan kaldırmaz.
- PR merge, DB/migration/şema, staging kaynağı, dağıtım, imza anahtarı üretimi ve kullanıcıya yayın için ayrı onay kapıları korunur.

### Genişletilmiş test matrisi
| Alan | Testler | Kabul ölçütü |
|---|---|---|
| PR-A form/outbox | 2xx, 4xx/5xx, timeout, DNS, offline, force-stop, process restart | Başarısızlıkta metin/pending kayıt korunur; başarılı read-back sonrası synced |
| PR-B idempotency | Aynı UUID/payload 10 tekrar; aynı UUID/farklı payload; commit sonrası response loss; iki kullanıcı | Tek kayıt; farklı payload conflict; tenant izolasyonu |
| PR-D Keystore | Ciphertext at rest; plaintext scan; migration interruption; API 26+ restart; Keystore invalidation | Plaintext yalnız güvenli migration tamamlanana kadar; hata veri silmez |
| PR-E Google | Geçersiz imza, iss/aud/exp, nonce/state, yanlış client ID, replay, refresh rotation/reuse, revoke, A/B izolasyonu, rate limit | Sadece doğrulanmış Google subject kimlik olur; test issuer production'da yok |
| İmza | Gradle variant, CI APK cert, release cert SHA-256, cihazdaki kurulu APK cert SHA-256 | Debug/release durumu kanıtlı; yerinde update yalnız digest eşleşirse |
| Yerel hafıza | Önce/sonra count + content hash; Türkçe/emoji; duplicate title; restart; interrupted transfer | Hiçbir kayıt kaybolmaz/değişmez; tekrar aktarım idempotent |
| D1 staging/backup | Migration, CRUD, restart persistence, A/B isolation, export, ayrı hedefe restore provası | Gerçek D1'de doğrulanır; mock tek başına yeterli değil; backup integrity raporu |
| Legacy chat | Eski `/chat` contract ve yeni versioned route | Eski APK sözleşmesi bozulmaz |
| Rollback | Her PR için revert + veri koruma provası | Rollback veri silmeden ve kullanıcıyı kilitlemeden tamamlanır |


## 1. Karar özeti

- PR #10 (FastAPI + PostgreSQL) ve PR #13 (Cloudflare Worker + D1) üretime hazır değildir.
- PR #13'ün doğrulanmış JWT `sub` alanından kullanıcı sahipliği üretmesi, çok kullanıcılı ürün için PR #10'un tek deployment/tek owner + statik token yaklaşımından daha güçlüdür.
- Bununla birlikte PR #13, ana projede tarif edilen FastAPI + PostgreSQL yığınından Cloudflare D1'e geçiş anlamına gelir. Bu, yalnızca bir veritabanı implementasyonu değil, ürünün işletim ve veri yerleşimi mimarisi kararıdır.
- **Öneri:** Düşük maliyetli MVP ve mevcut Cloudflare sohbet altyapısıyla operasyonel sadelik için Cloudflare Worker + D1'i koşullu olarak tercih edilen seçenek yap; ancak kullanıcı girişi, token yaşam döngüsü, Türkiye/KVKK veri aktarımı, dışa aktarma/silme, şifreleme ve gerçek staging doğrulamaları tamamlanmadan seçimi kesinleştirme. FastAPI + PostgreSQL, taşınabilirlik, Python ekosistemi ve daha esnek veri işleme ihtiyacı baskın hale gelirse tercih edilebilir.
- Mimari A kullanıcı tarafından seçilmiştir. Bu belge DB oluşturmaz, şema değiştirmez, staging kaynağı oluşturmaz veya dağıtım yapmaz.

## 2. Yığın kararı: Cloudflare D1 mi, FastAPI + PostgreSQL mi?

### 2.1 Mevcut mimari farkı

- Mevcut sohbet gateway'i Cloudflare Worker üzerinde çalışıyor.
- PR #10, hafıza için ayrıca FastAPI servisi ve PostgreSQL veritabanı ekliyor. Böylece Cloudflare sohbet katmanı + ayrı API + PostgreSQL işletimi oluşuyor.
- PR #13, sohbet ve hafıza API'sini Cloudflare Worker'da, kalıcı kayıtları D1'de birleştirmeyi hedefliyor. Uygulama ve veri katmanı aynı sağlayıcı ekosisteminde kalıyor.
- PR #10 kaynak kodu: `backend/memory-api/app/main.py:68-108` (tek owner yapılandırması, uygulama başlangıcı ve token kontrolü); `:115-148` (CRUD).
- PR #13 kaynak kodu: `backend/cloudflare-worker/src/index.js:51-101` (JWT doğrulama); `:135-198` (D1 CRUD); migration: `backend/cloudflare-worker/migrations/0001_create_memories.sql:1-12`.

### 2.2 Maliyet karşılaştırması

Fiyatlar 19 Aralık 2026 tarihinde görülen kamuya açık liste fiyatlarıdır; gerçek kullanım faturası değildir. AI çıkarım maliyeti, e-posta teslimatı, alan adı, vergi, kur, yedek kopya ve beklenmeyen trafik ayrıca hesaplanmalıdır.

| Başlık | Cloudflare Worker + D1 | FastAPI + PostgreSQL (Railway örneği) |
|---|---|---|
| Başlangıç tabanı | Workers Paid planı aylık 5 USD taban ücretle başlar. | Railway Hobby aylık 5 USD minimum kullanım; ücret servis kaynaklarına göre artar. |
| Dahil kullanım | Workers Paid: ayda 10 milyon request ve 30 milyon CPU-ms dahil. D1 Paid: 25 milyar row-read, 50 milyon row-write ve 5 GB storage dahil. | Railway Hobby 5 USD kullanım kredisi içerir; API servisi ve PostgreSQL ayrı kaynak tüketir. |
| Ücretsiz geliştirme | Workers Free: 100.000 request/gün; D1 Free: 5 milyon row-read/gün, 100.000 row-write/gün, hesap genelinde 5 GB. | Railway Free: 1 USD aylık kullanım kredisi; servisler istek üzerine uyanır. Üretim sürekliliği için bu plana güvenilmemeli. |
| Maliyet davranışı | Düşük trafikte çok ucuz olabilir; D1 row read/write ve Worker CPU kullanımı izlenmeli. | Sürekli çalışan iki servis nedeniyle düşük trafikte bile taban maliyet daha yüksek olabilir. |
| Fiyat kaynağı | Cloudflare Workers ve D1 resmi fiyat sayfaları. | Railway resmi fiyat sayfası. |

Kaynaklar:
- Cloudflare D1: https://developers.cloudflare.com/d1/platform/pricing/
- Cloudflare Workers: https://developers.cloudflare.com/workers/platform/pricing/
- Railway: https://railway.com/pricing

**Maliyet sonucu:** Bugünkü MVP ve düşük trafik varsayımıyla Cloudflare daha ucuz ve daha öngörülebilir başlangıç noktasıdır. Fakat aylık toplam maliyet için gerçek kullanıcı sayısı, sohbet sayısı, hafıza sorgusu ve ses işleme hacmiyle yük testi yapılmalıdır. Kesin TL/USD toplamı şu an bilinmiyor.

### 2.3 İşletim ve bakım

**Cloudflare tek yığın**
- Bir sağlayıcı hesabı, Worker dağıtım hattı, D1 bağlaması ve secret yönetimi.
- Sunucu işletim sistemi, Python API process'i, PostgreSQL bağlantı havuzu ve ayrı API deploy'u yönetilmez.
- Mevcut sohbet gateway'iyle aynı runtime ve gözlemleme ekosistemi kullanılır.
- Dezavantaj: Cloudflare runtime/API sınırlarına ve D1'in SQLite uyumluluğuna bağlanma; Python kütüphaneleri veya ağır veri/ML işlemleri gerektiğinde ek servis ihtiyacı.

**Cloudflare + FastAPI/PostgreSQL iki yığın**
- Python/FastAPI geliştirme esnekliği, SQLAlchemy/Alembic/PostgreSQL ekosistemi, gelişmiş sorgu ve ileride PostgreSQL eklentileri için daha geniş alan.
- API servisi, DB, deploy, secret, log, health check, network, backup ve sürüm uyumluluğu ayrı yönetilir.
- Cloudflare sohbet katmanı ile ayrı API/DB arasında iki sağlayıcıya yayılan hata ayıklama ve güvenlik sorumluluğu doğar.
- İki sistem arasındaki ağ çağrısı ve servis arızaları ek hata noktası oluşturur.

### 2.4 Ölçeklenme

- Workers, istek bazlı yatay çalışma modeline sahiptir; D1 sorgu ve yazma ücretleri/limitleri ayrı izlenir. D1 read replication ve veri konumu seçenekleri mevcuttur.
- PostgreSQL, ilişkisel veri, transaction, indeks, join, raporlama ve daha karmaşık veri modelinde daha esnek bir temel sunar. Yük arttıkça connection pooling, kaynak büyütme, HA ve bakım kararları gerekir.
- D1 küçük/orta ölçekli kullanıcı hafızası CRUD'u için güçlü adaydır. Çok yoğun eşzamanlı yazma, ağır analitik, vektör arama veya karmaşık sorgu ihtiyacı doğarsa yeniden değerlendirilmelidir.
- Her iki seçenekte de gerçek ölçek kapasitesi yalnızca ürün dokümanıyla değil, Lala360 veri modeli ve temsilî yük testiyle doğrulanmalıdır.

### 2.5 Yedekleme ve geri yükleme

**D1**
- Cloudflare Time Travel, Workers Free planında son 7 gün; Paid planında son 30 gün için dakika bazında geri yükleme sunar.
- Restore işlemi veritabanını yerinde geri sarar ve sonradan yazılmış verileri kaybettirebilir; bu nedenle önce bağımsız export ve restore provası gerekir.
- Daha uzun saklama için D1 export'unun R2 gibi ayrı bir hedefe aktarılması değerlendirilmelidir.
- Kaynak: https://developers.cloudflare.com/d1/reference/time-travel/

**Railway PostgreSQL**
- Railway backup dokümanında günlük, haftalık ve aylık planlar; sırasıyla 6, 27 ve 89 gün saklama anlatılır. Ancak varsayılan otomatik programlar Pro/Enterprise yeni DB'leri için açık gelir; diğer planlarda kullanıcı etkinleştirmelidir.
- PostgreSQL PITR ve HA ayrıca etkinleştirilir. Railway, yedeklerin restore edilmesini ve ayrı servise kopyalanmasını destekler.
- Kaynak: https://docs.railway.com/volumes/backups ve https://docs.railway.com/databases

**Önemli:** Her iki altyapıda da yedekleme özelliğinin varlığı tek başına veri kurtarma garantisi değildir. Düzenli export, başka bir konuma kopya, geri yükleme tatbikatı, RPO/RTO hedefleri ve silme taleplerinin yedeklerde nasıl sona ereceği belgelenmelidir.

### 2.6 Veri konumu ve KVKK etkisi

- Cloudflare D1 jurisdiction seçenekleri EU, US ve FedRAMP'tır; Türkiye bölgesi seçeneği görünmüyor. Location hint seçeneklerinde de Türkiye/Orta Doğu bölgesi bulunmuyor.
- D1 için EU jurisdiction seçmek, veritabanının EU bölgesinde kalmasını sağlayabilir; ancak Workers'ın dünyanın başka yerlerinden erişmesini tek başına engellemez. Veri aktarımı ve erişim konumu ayrıca değerlendirilmelidir.
- Kişisel verilerin yurt dışına aktarımı KVKK m.9 kapsamındaki uygun güvence mekanizmalarına göre ele alınmalıdır. Standart sözleşme seçeneğinde imzadan itibaren beş iş günü içinde Kuruma bildirim yükümlülüğü vardır.
- Cloudflare'ın veri lokasyonu ve KVKK aktarım gereklilikleri hukuk/uyum incelemesi olmadan “KVKK uyumlu” diye nitelenemez.
- Kaynaklar: https://developers.cloudflare.com/d1/configuration/data-location/ ve https://www.kvkk.gov.tr/Icerik/2053/Yurtdisina-Aktarim

## 3. Gerçek kullanıcı girişi ve oturum mimarisi

PR #13 token issuer'ı yalnızca `user-a` ve `user-b` test subject'lerini kabul ediyor. Bu üretim kimlik doğrulaması değildir. Kaynak: `backend/cloudflare-worker/token-issuer/src/index.js` (test subject allowlist'i ve admin token ile token üretimi); PR #13 açıklaması da issuer'ın staging/test amaçlı olduğunu belirtiyor.

### 3.1 Seçenekler

| Seçenek | Avantaj | Dezavantaj / risk | Değerlendirme |
|---|---|---|---|
| Google ile giriş (Android Credential Manager + OIDC) | Android'de tanıdık ve hızlı; parola tutma zorunluluğu yok; doğrulanmış Google ID token backend'de doğrulanabilir. | Google hesabına bağımlılık; e-posta/Google dışı kullanıcılar için alternatif gerekir; OAuth client ID/audience ve imza anahtarı rotasyonu doğru yönetilmeli. | İlk sürümde en düşük sürtünmeli seçenek. |
| E-posta magic link (Firebase Authentication) | Parolasız; e-posta sahipliğini doğrular; Google hesabı gerektirmez. | Firebase Auth ve e-posta teslimatı bağımlılığı; Android deep link/HTTPS ayarı ve Dynamic Links sonrası güncel SDK akışı gerekir. | Google kullanmak istemeyenler için iyi alternatif. |
| Kendi e-posta OTP/magic-link servisi (Worker veya FastAPI) | Sağlayıcı kontrolü; mevcut yığına entegre edilebilir. | E-posta gönderim servisi, abuse/rate limit, token hash, süre, replay ve hesap kurtarma sorumluluğu bize geçer. | İlk sürüm için gereksiz operasyon yükü. |
| Harici Auth sağlayıcısı (ör. Clerk/Supabase Auth) | Hazır kullanıcı yönetimi, sosyal giriş ve token yaşam döngüsü. | Yeni sağlayıcı, ücret/limit, veri işleyen sözleşmesi, kullanıcı ve token bağımlılığı. | Ancak Google+e-posta çözümü yetmezse değerlendirilmeli. |

Kaynaklar:
- Android Credential Manager: https://developer.android.com/identity/sign-in/credential-manager
- Google ID token doğrulama: https://developers.google.com/identity/sign-in/android/backend-auth
- Firebase Android e-posta bağlantısı: https://firebase.google.com/docs/auth/android/email-link-auth

**Önerilen ürün akışı (karar değil):** Google ile giriş + isteğe bağlı e-posta bağlantısı. Google ID token veya Firebase ID token, HTTPS ile backend'e gönderilir; backend imza, issuer, audience, expiry ve provider subject kontrolünü yapar. Kullanıcı kimliği yalnızca doğrulanmış provider subject'inden türetilir. İstemciden gelen `user_id` asla sahiplik kaynağı olmaz.

### 3.2 Access / refresh token akışı

1. Kullanıcı Google/Firebase üzerinden giriş yapar.
2. Android, provider ID token'ını HTTPS ile Lala360 auth endpoint'ine gönderir.
3. Backend provider token'ını doğrular ve Lala360 kullanıcı kaydını bulur/oluşturur.
4. Backend kısa ömürlü access token (ör. 5–15 dakika) ve uzun ömürlü, rastgele/opaque refresh token verir.
5. Android access token'ı isteklere ekler. Refresh token yalnızca Android Keystore ile korunan şifreli depoda tutulur.
6. Access token süresi dolunca Android refresh endpoint'ine gider. Backend refresh token'ın hash'ini doğrular, eski token'ı tüketir ve yeni refresh token üretir (rotation).
7. Eski refresh token tekrar kullanılırsa token family/reuse detection tetiklenir ve ilgili oturum iptal edilir.
8. Çıkışta oturum refresh token'ı iptal edilir. “Tüm cihazlardan çıkış” kullanıcıya açık seçenek olur.

**Güvenlik şartları:** Refresh token DB'de ham olarak tutulmaz, yalnızca hash'i saklanır; tek kullanımlık rotation; cihaz/oturum bazlı iptal; brute-force/rate limit; token loglama yasağı. JWT doğrulaması algoritma allowlist'iyle yapılır. PR #13'teki HS256 prototipi üretim kimlik sağlayıcısı yerine geçmez.

Bu akış için `users` ve `sessions/refresh_tokens` gibi kalıcı yapılar gerekebilir. Bunlar DB/hafıza şeması değişikliği sayılır; kullanıcı onayı olmadan tasarlanmış migrasyon uygulanmayacak.

## 4. Gizlilik ve veri güvenliği

Hafıza metni, kişi ilişkileri, takvimler, konuşma dökümleri ve ses kayıtları hassas bağlam içerebilir. Lala360 varsayılan olarak veri minimizasyonu ilkesini izlemeli.

### 4.1 Sunucu tarafında şifreleme

- TLS 1.2+ (tercihen TLS 1.3) tüm cihaz/API ve servis/DB iletişiminde zorunlu.
- D1 dokümanına göre depolanan nesneler AES-256-GCM ile otomatik şifrelenir; anahtarları Cloudflare yönetir. Bu disk-at-rest şifrelemesidir; uygulama yetkileriyle okuma yapan bir servise karşı tek başına koruma değildir.
- PostgreSQL/Railway tarafında seçilecek hosting'in disk encryption, key management ve yedekleme şifrelemesi sözleşme/dokümanları ayrıca doğrulanmalı; şu an Lala360 hesabı ve gerçek DB olmadığı için bu kanıtlanmadı.
- Ek koruma için hafıza içeriğinde uygulama katmanı envelope encryption değerlendirilmeli: kullanıcı/tenant başına DEK, KMS/secret store ile sarılmış DEK, AES-GCM şifreli içerik, key version ve kontrollü rotasyon. Anahtarları aynı DB'de düz metin saklamak şifrelemeyi anlamsızlaştırır.
- Uygulama katmanı şifrelemesi arama ve AI retrieval tasarımını etkiler; önce tehdit modeli ve anahtar kurtarma kararı gerekir. Şema/anahtar yönetimi kararı kullanıcı onayı olmadan uygulanmaz.

Cloudflare güvenlik belgesi: https://developers.cloudflare.com/d1/reference/data-security/

### 4.2 Ses verisi için varsayılan

- Ham ses kaydı varsayılan olarak kalıcı saklanmamalı.
- Ses tetikleme/uyarı motorunda mümkün olduğunca cihaz üzerinde algılama; sunucuya yalnızca kullanıcının açıkça izin verdiği kısa metin/olay özeti gönderilmeli.
- Ham ses veya transkript tutulacaksa açık amaç, süre, kullanıcı kontrolü, şifreleme ve silme politikası olmalı.
- Bildirim/uyarı için gereken minimum veri tutulmalı; gereksiz konuşma parçaları ve üçüncü kişilerin verileri otomatik hafızaya yazılmamalı.

### 4.3 Kullanıcı veri hakları: dışa aktarma ve silme

Ürün gereksinimi olarak:
- Kullanıcı sohbet, hafıza notları, ses/transkript (varsa), ekler, profil ve oturumlarını dışa aktarabilmeli. Makinece okunabilir JSON; uygun olduğunda medya dosyalarıyla paket.
- Kullanıcı tekil hafızayı, sohbet geçmişini veya hesabın tamamını silebilmeli.
- Hesap silme akışı yakın zamanda yeniden doğrulama ister; aktif oturumları iptal eder; kullanıcıya silme kapsamı ve yasal istisnalar gösterilir.
- Silme işlemi ana DB, arama indeksi/embedding, cache, object storage, loglarda kullanıcıyla ilişkilendirilebilir içerik ve alt işleyenlerde kapsanmalı.
- Yedeklerdeki kayıtlar aktif sistemden hemen silinmiş görünse bile yedek saklama süresi sonunda yok edilmeli; bu pencere kullanıcıya açıklanmalı. Yasal zorunlulukla saklanan kayıtlar ayrıştırılmalı.
- Silme talepleri ve sonuçları, içerik taşımayan denetim kaydıyla izlenmeli.

KVKK m.12 veri güvenliği yükümlülükleri ve silme/yok etme yönetmeliği uyarınca teknik/idari tedbir, işlem kaydı ve saklama-imha politikası gerekir. Bu belge hukuki uygunluk görüşü değildir; veri sorumlusu/işleyen rolleri, aydınlatma metni, hukuki sebep, saklama süreleri ve yurt dışı aktarım hukuk danışmanıyla doğrulanmalıdır.

Kaynaklar:
- https://www.kvkk.gov.tr/Icerik/2040/Veri-Guvenligine-Iliskin-Yukumlulukler
- https://www.kvkk.gov.tr/Icerik/5441/KISISEL-VERILERIN-SILINMESI-YOK-EDILMESI-VEYA-ANONIM-HALE-GETIRILMESI-HAKKINDA-YONETMELIK

### 4.4 Android token koruması

İncelenen PR #10 ve #13 Android kodlarında token'lar SharedPreferences'a düz metin yazılıyor:
- PR #10: `MainActivity.kt:53` sabit; `:83` okuma; `:139-143` kayıt.
- PR #13: `MainActivity.kt:48` sabit; `:78` okuma; `:134-138` kayıt.

Düzeltme:
- Android Keystore'da dışarı aktarılamayan AES anahtarı oluştur.
- Access/refresh token ve mevcut gateway/memory secret'larını AES-GCM ile şifrele; SharedPreferences yalnızca ciphertext + IV tutmalı.
- Eski düz metin ayarlarını ilk başarılı açılışta güvenli biçimde taşı; şifreli yazma ve geri okuma doğrulanmadan eski alanı silme.
- Keystore anahtarı üretilemez/bozulursa sessiz veri kaybı yerine kullanıcıdan yeniden giriş iste.
- Android Keystore dokümanı: https://developer.android.com/privacy-and-security/keystore

## 5. Mimari karardan bağımsız ortak düzeltmeler — ayrı küçük PR'lar

Bu işler seçilen backend branch'ine uygulanır. PR #10 ve #13'te aynı Android hataları ayrı ayrı görülüyor; iki alternatifin de üretime paralel taşınması önerilmiyor. Bir backend seçildikten sonra yalnızca o entegrasyon branch'inde uygulanmalı.

### PR-A — Hafıza ekleme formunu ve yerel yedeği güvenli hale getir

**Bulgu:** PR #10 `app/src/main/java/com/lala360/app/MainActivity.kt:519-520`; PR #13 aynı dosya `:514-515`. `onAdd()` asenkron ağ çağrısını başlatır başlatmaz form alanları temizleniyor. API başarısız olursa kullanıcının girdiği not ekranda/formda kaybolabilir. Üst seviye `onAdd` callback'leri PR #10 `:146-158`, PR #13 `:141-153` aralığında hata durumunu yalnızca status metniyle bildiriyor.

**Düzeltme:** Kaydetme callback'i sonucu UI'ya döndürmeli. Sunucu onayı gelene kadar form alanlarını temizleme. Ayrıca notu UUID'li bir yerel pending/outbox kaydı olarak kalıcı yaz; ağ yoksa kullanıcı notu yerel olarak görebilsin ve tekrar deneyebilsin. Sunucu başarılı cevap ve remote read-back doğrulaması gelince pending kaydı synced durumuna geçir. Silme de önce sunucu onayı veya açıkça belirtilen pending-delete durumuyla yönetilsin.

**Risk:** Yerel ve remote kopya durumlarının senkronizasyonu; yinelenen kayıt; UI'da pending/synced ayrımı.

**Test kanıtı / kabul ölçütü:**
- API 500, timeout, DNS hatası ve offline durumda form metni korunur.
- Uygulama zorla kapatılıp açıldığında pending not kaybolmaz.
- Aynı not tekrar denenince duplicate oluşmaz.
- 2xx + remote read-back sonrası form temizlenir ve pending kaydı synced olur.
- Compose UI testi + repository/unit testi + Android debug APK build.

### PR-B — UUID kimlik ve idempotent hafıza aktarımı

**Bulgu:** Her iki Android aktarım kodu `:91-98` (PR #10) ve `:86-93` (PR #13) title/detail eşitliğine göre eksik kayıt arıyor; create isteği `:createRemoteMemory()` fonksiyonunda istemci kimliğini taşımıyor. PR #13 D1 tablosunda `id` primary key mevcut (`0001_create_memories.sql:1-12`), fakat istemciden gelen kararlı kimlik kullanılmıyor. PR #10 modelde id alanı var, fakat mevcut create sözleşmesi client idempotency garantisini kanıtlamıyor.

**Düzeltme:** Yerel not ilk oluşturulduğunda UUID üret; bu UUID'yi local ve remote kayıtta aynen kullan. API create işlemi aynı id ile tekrar geldiğinde ikinci kayıt açmamalı; aynı payload için aynı kaydı döndürmeli, farklı payload ile aynı id gelirse conflict vermeli. Migration, aynı UUID ile tekrar denenebilir ve tamamlanma checkpoint'i tutmalı. Title/detail eşitliğini kayıt kimliği olarak kullanma.

**Şema kapısı:** Var olan primary key yeterliyse yeni kolon ekleme. Ayrı idempotency tablosu/kolonu gerekirse önce SQL migration taslağını kullanıcıya sun ve onay bekle.

**Test kanıtı / kabul ölçütü:**
- Aynı create isteğini 10 kez tekrarla: tek kayıt, aynı id.
- İstek DB commit sonrası yanıt kaybederse retry duplicate üretmez.
- İki ayrı ama aynı başlık/içerikteki not iki ayrı UUID ile korunur.
- Aktarımın her adımında process kill/network drop simülasyonu; yeniden açılışta güvenli devam.
- Backend unit/integration testi; seçilen DB üzerinde gerçek round-trip testi; Android repository testi.

### PR-C — PR #10 tek-owner varsayılanını kaldır (yalnızca PR #10 seçilirse)

**Bulgu:** `backend/memory-api/app/main.py:68-70` içinde `owner_id = user_id or os.getenv("LALA_MEMORY_USER_ID", "default")`. Ortam değişkeni yoksa sistem sessizce `default` kullanıyor.

**Düzeltme:** Gerçek auth ve doğrulanmış kullanıcı kimliği yoksa servis fail-closed başlamalı veya istekleri reddetmeli. `default` fallback kaldırılmalı; her istek doğrulanmış kimlikten owner almalı. Statik tek token ile çok kullanıcıyı ayırma iddiası yapılmamalı.

**Risk:** Deployment env eksikse servis başlamaz; bu kasıtlı güvenli davranıştır. Mevcut tek kullanıcı verisi için owner geçişi gerekiyorsa ayrıca planlanmalı.

**Test kanıtı / kabul ölçütü:**
- `LALA_MEMORY_USER_ID` eksikken app startup/auth testi fail-closed.
- A token'ı B verisini listeleyemez, okuyamaz, güncelleyemez, silemez.
- İstek gövdesine başka user_id koymak sahipliği değiştiremez.
- PostgreSQL gerçek entegrasyon testi.
- PR #13 seçilirse bu PR açılmaz; orada `sub` sahipliği ve gerçek auth tamamlanır.

### PR-D — Android token'larını Keystore tabanlı şifreli depoya taşı

**Bulgu:** PR #10 ve #13 token'ları SharedPreferences düz metin alanlarına yazıyor (yukarıdaki satır referansları).

**Düzeltme:** Android Keystore AES-GCM; ciphertext + IV; eski düz metin değerlerinin kontrollü migration'ı. Yalnız memory token değil, gateway/client token ve refresh token dahil tüm secret'lar kapsanmalı.

**Risk:** Keystore anahtarı kaybolması/bozulması durumunda tekrar giriş gereksinimi; eski ayarların migration'ında yanlışlıkla silinmesi.

**Test kanıtı / kabul ölçütü:**
- SharedPreferences içeriğinde token plaintext bulunmuyor.
- Eski sürümden güncellemede token okunup şifreleniyor, geri okunabiliyor.
- Migration kesilirse eski değer korunuyor.
- Uygulama yeniden başlatma ve Android API 26+ cihaz/emülatör testi.
- APK build ve mevcut package/signing uyumluluk kontrolü.

## 6. Kimlik, gizlilik ve üretim gereksinimleri — mimari seçildikten sonra ayrı PR'lar

### PR-E — Gerçek kimlik sağlayıcısı ve refresh token yaşam döngüsü
- Seçilen Google Credential Manager / Firebase email-link akışını uygula.
- Backend provider token'ını doğrulasın; client-supplied user_id kabul edilmesin.
- Kısa ömürlü access token, dönen refresh token, refresh reuse detection, cihaz/oturum iptali ve tüm oturumları kapatma.
- Refresh token hash'i DB'de saklanmalı; token plaintext loglanmamalı.
- Testler: geçersiz imza/aud/iss/exp, token replay, rotation, revoke, kullanıcı A/B izolasyonu, rate limit.
- Gerekli session/user şeması değişikliği için önce kullanıcı onayı.

### PR-F — Hafıza ve ses için veri koruma
- D1/Railway at-rest encryption sağlayıcı kanıtı; TLS; secrets yönetimi.
- Tehdit modeline göre uygulama katmanı envelope encryption.
- Ham sesin varsayılan saklanmaması; açık izin ve retention.
- Testler: plaintext DB/log/backup taraması; key rotation; unauthorized access denial; secret scanning.
- Encryption/key metadata alanları gerekiyorsa önce şema taslağı ve onay.

### PR-G — Kullanıcı veri dışa aktarma/silme ve güvenlik denetim kayıtları
- Kullanıcının verisini JSON olarak dışa aktarma; medya varsa paketleme.
- Tekil not, sohbet ve hesap silme; cascade kapsamı; alt işleyenler; backup retention açıklaması.
- Yetkisiz erişim kayıtları: zaman, request_id, actor/user, endpoint, sonuç, IP risk sinyali. Token ve hafıza/ses içeriği loglanmaz.
- Log erişimi kısıtlı, retention süresi tanımlı ve logların kendisi de kişisel veri yönünden değerlendirilmiş olmalı.
- Testler: export completeness; delete cascade; başka kullanıcı export/delete denemeleri; silme audit event'i; backup expiry davranışı.
- Veri silme ve audit tabloları şema gerektirirse ön onay.

## 7. Birleştirme ve dağıtım öncesi zorunlu kapılar

Bu kapıların hepsi seçilen mimaride tamamlanmadan PR merge veya kullanıcıya yayın önerilmez.

1. **Güncel head Cloudflare preview:** PR'ın en son commit'ine ait başarılı preview URL/build kaydı. Eski commit preview sonucu kabul edilmez.
2. **Ana dala güncelleme sonrası CI:** Branch main ile güncellenir; tüm backend, Android unit/UI, migration ve APK build testleri güncel head üzerinde yeşil olmalı.
3. **Eski `/chat` uyumluluğu:** Yeni Worker hem eski APK'nın beklediği `/chat` rotasını ve eski response shape'i hem de yeni versioned API'yi desteklemeli. Legacy contract test'i yazılmalı. Eski APK ile gerçek cihaz smoke testi.
4. **Paket adı ve imza:** Production applicationId mevcut `com.lala360.app` kalmalı; versionCode mevcut sürümden büyük olmalı; imza SHA-256 certificate digest mevcut kurulu uygulamayla aynı olmalı. Yeni APK kurulu uygulamanın üzerine update olarak yüklenmeli; uninstall/clear data yasak. Cihazdaki yerel chat ve memory verileri update öncesi/sonrası karşılaştırılmalı.
5. **Gerçek D1 staging:** Gerçek staging D1'de migration apply, schema inspect, CRUD persistence, restart sonrası persistence ve iki kullanıcı izolasyon testi. Mock test tek başına yeterli değil.
6. **Gerçek PostgreSQL staging (yalnız PR #10 seçilirse):** Alembic migration, iki kullanıcı izolasyonu, backup/restore tatbikatı ve TLS bağlantısı.
7. **Veri kurtarma:** Export al, restore provası yap, RPO/RTO ve backup retention'ı belgele.
8. **Güvenlik:** JWT/refresh lifecycle, secret rotation, rate limit, log redaction, access audit, delete/export testleri.
9. **KVKK:** Veri sorumlusu/işleyen rolleri, amaç/hukuki sebep, saklama-imha politikası, aydınlatma metni, yurt dışı aktarım mekanizması ve alt işleyen sözleşmeleri incelensin.
10. **Kullanıcı onayı:** Mimari seçimi, DB/şema, PR merge, staging/prod deployment ve uygulama yayını için ayrı açık onay.

### Mevcut kanıt / mevcut olmayan kanıt

- PR #10 head `2ec3c2f36eadddd646f4949cadb48105c572fe99`: GitHub Actions run #49553056416 başarılı; 4 Python testi, 20 Worker testi, Android debug APK build/imza doğrulaması.
- PR #13 head `fd22d874c297874d893e3f8aac488dc6c014099d`: GitHub Actions run #50318058182 başarılı; 29 Worker/token issuer testi, staging static config guard, Android debug APK build/imza doğrulaması.
- Bu CI sonuçları gerçek Cloudflare preview, gerçek D1, staging token issuance, Android fiziksel cihaz testi veya kurulu APK sertifika eşleşmesini kanıtlamaz.
- PR #13 CI'daki D1 mock'u `backend/cloudflare-worker/test/worker.test.js:49`; kullanıcı izolasyonu testi `:247-273`.
- PR #10 testte iki owner izolasyonu `backend/memory-api/test_memory_api.py:53-62`; PostgreSQL round-trip testi `:73-93`.
- PR #13 APK paketi `app/build.gradle.kts:12-16` içinde `com.lala360.app.installtest`; mevcut uygulamanın üzerine güncelleme kanıtı değildir.

## 8. Önerilen PR sırası

Aşağıdaki sıra, her PR'ın tek küçük ve gözden geçirilebilir kapsamda tutulması içindir. Bu belge aşamasında kod PR'ı açılmamıştır.

| Sıra | PR | Bağımlılık | Risk | Test/kanıt kapısı |
|---:|---|---|---|---|
| 0 | Bu mimari karar ve uygulama planı dokümantasyonu | Yok | Düşük | Dosya kapsamı kontrolü; dokümantasyon CI |
| 1 | PR-A: not kaybını önleme + yerel pending/outbox | Seçilen backend branch'i | Orta | Offline/500/timeout/force-stop UI+repository testleri |
| 2 | PR-B: UUID + idempotent create/migration | PR-A | Orta-yüksek; duplicate/loss | Tekrarlı POST, response loss, crash/retry, gerçek DB testleri |
| 3 | PR-D: Android Keystore token storage | PR-A/PR-B sırası sonrası | Orta | Plaintext scan, upgrade migration, API 26+ cihaz testi |
| 4 | PR-E: Google login + refresh lifecycle | PR-D ve auth kararı | Yüksek; auth/session schema | Google token verification, rotation/replay/revoke, A/B isolation |
| 5 | PR-F: server-side encryption + audio retention | Separate decision | High | Ciphertext, key rotation, log/backup scan |
| 6 | PR-F: server-side encryption + audio retention | Şifreleme tehdit modeli ve key provider kararı | Yüksek; key loss/restore | Ciphertext, key rotation, log/backup scan |
| 7 | PR-G: export/delete/audit | Veri yaşam döngüsü ve retention kararı | Yüksek; silme geri döndürülemez | Export completeness, delete cascade, access audit |
| 8 | API legacy compatibility + package/signing release gate | Seçilen backend; PR #13 için zorunlu | Çok yüksek; eski uygulamayı bozma | Legacy /chat contract, installed APK update, cert digest |
| 9 | Staging integration & migration proof | Önceki PR'lar; açık staging onayı | Çok yüksek; gerçek veri/ortam | Gerçek D1 veya PostgreSQL, migration, A/B isolation, preview + CI |
| 10 | Production release | Tüm kapılar + ayrı kullanıcı onayı | Çok yüksek | Rollback/backup, APK update, monitoring, explicit release approval |

**PR kapsam kuralı:** PR-A, PR-B, PR-D ve PR-E ayrı PR'lardır ve sırayla açılır. Önceki PR entegrasyon dalına alınmadan sonraki başlatılmaz. PR-C kapsam dışıdır. PR #13 main'e merge edilmez; yalnızca doğrulanmış bileşenleri yeni dala aktarılır.

## 9. Bilinmeyenler

- Ana proje mimari dokümanının tam repo yolu ve sürümü bu denetimde doğrulanamadı; FastAPI + PostgreSQL ana mimari bilgisi kullanıcı tarafından aktarıldı. Repo'daki kanonik mimari dokümanıyla bu taslak karşılaştırılmalı.
- Kullanıcının mevcut telefonda kurulu APK'sının SHA-256 signing certificate digest'i ve CI release keystore digest'i bu oturumda karşılaştırılamadı.
- Cloudflare hesabındaki gerçek D1 kaynakları, jurisdiction, staging/prod binding ve preview deployment URL'leri doğrulanmadı.
- Railway hesabı, gerçek PostgreSQL planı, bölgesi, yedek ayarları ve servis kullanım maliyeti doğrulanmadı.
- Gerçek aylık Lala360 maliyeti için trafik/AI/ses kullanım tahmini yok.
- Cloudflare D1 verilerinin seçilecek jurisdiction ve alt işleyenlerle birlikte KVKK m.9 açısından hangi hukuki mekanizmayla aktarılacağı hukuk danışmanı tarafından doğrulanmalı.
- Claude denetiminin ham raporu bu çalışma alanında yok; Claude'ye atfedilen ek bulgular kullanıcı mesajında verilen beş maddeyle sınırlı.
- PR #17 de `DURUM.md` dosyasını değiştiren açık bir dokümantasyon PR'ıdır. PR #17 merge edilirse PR #18'in `DURUM.md` değişikliği ana dala göre yeniden güncellenmeli ve CI/mergeability tekrar kontrol edilmelidir.
- Gerçek D1 ve PostgreSQL staging testleri henüz yapılmadı.
- Gerçek Google/Firebase proje yapılandırması, OAuth client ID'leri, e-posta teslimat sağlayıcısı ve secret yönetimi henüz seçilmedi.

## 10. Mimari karar kaydı

Mimari kararı verilmiştir: **A — Cloudflare Worker + D1**. Aşağıdaki B seçeneği yalnızca karşılaştırma kaydıdır; uygulama hedefi değildir.

**A — Cloudflare Worker + D1**
- Artı: mevcut sohbet gateway'iyle aynı sağlayıcı; düşük başlangıç maliyeti; az operasyon yükü; D1 Time Travel.
- Eksi: Cloudflare bağımlılığı; D1/SQLite sınırları; Türkiye veri lokasyonu yok; KVKK yurt dışı aktarım incelemesi; Python backend esnekliğinin azalması.

**B — FastAPI + PostgreSQL**
- Artı: ana proje mimarisiyle tutarlılık; Python ekosistemi; PostgreSQL taşınabilirliği ve esnek veri işleme.
- Eksi: ayrı API + DB işletimi; iki sağlayıcı/yığın; daha fazla maliyet, izleme, secret ve backup yönetimi.

**Karar:** Kullanıcı A seçeneğini seçti. KVKK yurt dışı aktarımı yayın öncesi hukuk incelemesi gerektirir; bu risk mimari kararın kaydıdır ve yayın kapısı olarak kalır.
