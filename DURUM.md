# Lala360 — Durum

## 2026-12-20 — Staging Google oturum anahtarı yapılandırıldı

- Cloudflare Dashboard üzerinden yalnızca `lala360-staging` Worker'ına `LALA_SESSION_SECRET` adlı güçlü, rastgele bir Worker secret eklendi; değer depoya, sohbete veya loglara yazılmadı.
- Secret kaydedildiğinde Cloudflare otomatik olarak yeni Worker sürümü oluşturdu: `c9f5eeb1`; dağıtım durumu `Ready`.
- Mevcut yapılandırma salt-okunur olarak doğrulandı: Workers AI binding `AI`, D1 binding `DB` → `lala360-memory-staging`; `GOOGLE_WEB_CLIENT_ID`, `LALA_SESSION_ISSUER=lala360` ve `LALA_SESSION_AUDIENCE=lala360-api` mevcut.
- Staging sağlık kontrolü başarılı: `GET /health` → HTTP 200, `ok: true`, servis `lala360-ai-gateway`, API v1.
- Token issuer Worker'ına dokunulmadı; `ADMIN_TOKEN` oluşturulmadı. Production uygulama Worker'ı, production D1, migration/şema ve canlı kullanıcı verileri değiştirilmedi.
- Google ile gerçek cihaz girişi, challenge/nonce, refresh rotation ve kalıcı hafıza uçtan uca testi henüz yapılmadı.
- Bu kayıt yalnızca staging yapılandırma/deployment durumunu belgelendirir; secret değeri içermez.

## 2026-12-19 — Staging D1 migration'ları uygulandı ve doğrulandı

- GitHub Actions repository secret `CLOUDFLARE_API_TOKEN` eklendi; secret adı GitHub Actions sayfasında mevcut olarak doğrulandı. Secret değeri okunmadı veya loglanmadı.
- Migration workflow run ID `50487928277`, ikinci denemede (attempt #2) başarıyla tamamlandı.
- Başarılı workflow adımları: staging hedefi/kimlik bilgisi preflight kontrolü, pending migration listesi, migration apply ve pending migration kalmadığının doğrulanması.
- Yalnızca staging D1 `lala360-memory-staging` (ID: `26305032-dcaf-45d0-9039-fab9081d4d72`) hedeflendi.
- Cloudflare D1 Studio üzerinden salt-okunur doğrulamada toplam beş tablo görüldü: `memories`, `auth_login_challenges`, `auth_refresh_tokens`, `d1_migrations` ve `sqlite_sequence`.
- `memories` kolonları: `user_id`, `id`, `content`, `type`, `created_at`, `updated_at`. Birleşik primary key `(user_id, id)` olarak ERD'de doğrulandı.
- `auth_login_challenges` ve `auth_refresh_tokens` tabloları mevcut.
- `d1_migrations` tablosunda aşağıdaki üç migration uygulanmış olarak listeleniyor:
  - `0001_create_memories.sql`
  - `0002_create_auth_sessions.sql`
  - `0003_upgrade_legacy_memories.sql`
- Cloudflare doğrulaması salt-okunur yapıldı; SQL Console'da sorgu veya yazma işlemi çalıştırılmadı.
- Production Worker veya production D1'e girilmedi; production kaynaklarına dokunulmadı.
- Bu güncelleme yalnızca durum dokümantasyonudur; uygulama kodu, veritabanı şeması veya migration dosyaları değiştirilmedi.

## 2026-12-19 — Staging migration API token'ı iptal edildi

- Cloudflare API token `Lala360-Staging-D1-Migration` (ID: `4e2f61f595ff86375c874c01cf29e2fe`) kullanıcı onayıyla iptal edildi.
- Token, hesap genelinde Developer Platform → D1 → Edit yetkisine sahipti; token listesinde yalnızca bu token bulunduğu ve işlem sonrasında listenin boş olduğu doğrulandı.
- Token'ın son kullanım bilgisi `Never` idi.
- Yalnızca bu API token'ı iptal edildi. Başka token, Worker, D1 veritabanı, GitHub secret veya production kaynağı değiştirilmedi.
- GitHub Actions repository secret `CLOUDFLARE_API_TOKEN` henüz kaldırılmadı. Secret içindeki değer okunmadı; iptal edilen token'a ait eski değer artık geçersizdir. Secret'ın kaldırılması ayrı bir güvenlik temizliği adımı olarak bekliyor.
- Gelecekte yeni staging migration çalıştırılması gerekirse, gereken süreyle sınırlı ve mümkün olan en dar yetkili yeni bir token oluşturulmalı; eski token yeniden etkinleştirilemez.

## Önceki işlem kaydı

- PR #27, #28, #29, #30 ve #31 staging dalına birleştirildi.
- PR #29 merge commit: `b412d8388f715b75226bccf8bc01085fc727ee14`.
- PR #30 merge commit: `3935f0db213db604655faa5643d695ffce5346b8`.
- PR #31 merge commit: `f2246ee7b0ff65b9836cd7793081ea88bf6b42d7`.
- Cloudflare staging Worker: `lala360-staging`; bağlı D1: `lala360-memory-staging`.
- PR #29 ile staging D1 migration'larını Wrangler üzerinden çalıştıran, yalnızca doğrulanmış staging Worker/D1 kimliğini kullanan GitHub Actions workflow'u eklendi.
- İlk workflow denemesi, GitHub Actions secret eksik olduğu için güvenli biçimde durdu; hiçbir D1 işlemi yapılmadı.
- Secret eklendikten sonra aynı workflow'un ikinci denemesi başarıyla tamamlandı ve üç migration uygulandı.

## Bilinen riskler ve takip

- GitHub Actions'ta `CLOUDFLARE_API_TOKEN` secret adı hâlâ kayıtlı; içindeki token iptal edildiği için geçersizdir. Secret'ı kaldırma işlemi henüz yapılmadı.
- Migration workflow'u staging hedefiyle sınırlandırılmıştır; production kaynaklarına işlem yapılmayacak.
- Migration uygulaması doğrulandı; sonraki teknik adım uygulama/backend entegrasyon testleri ve gerçek kullanıcı hafıza kayıt/geri çağırma akışının staging üzerinde doğrulanmasıdır.


## 2026-12-19 — Hafıza laboratuvarı staging entegrasyonu tamamlandı

- PR #33, kullanıcı onayı sonrasında squash yöntemiyle `staging` dalına birleştirildi.
- Birleştirme commit'i: `ec7f7d2b124623c9d303284d77e3e4e393620201`.
- PR öncesi CI kontrolleri başarılıydı: Android CI, Memory Lab Validation ve Maintenance Watchdog.
- Android JVM testleri geçti; debug APK oluşturuldu ve imza doğrulaması yapıldı.
- Laboratuvar; 36 sentetik hafıza kaydı, 37 retrieval sorgusu ve 4 mutation senaryosu içeriyor.
- Staging D1 migration dosyaları ve migration runner korundu; bu entegrasyon sırasında migration çalıştırılmadı.
- Staging veya production Worker deploy'u yapılmadı; production kaynaklarına dokunulmadı.
- PR #14 eski kaynak PR olarak ayrıca açık bırakıldı; PR #33'ün birleştirilmesi PR #14'ü otomatik kapatmadı.

## 2026-12-19 — Hafıza laboratuvarı dokümantasyon düzeltmesi birleştirildi

- PR #34, kullanıcı onayı sonrasında squash yöntemiyle `staging` dalına birleştirildi.
- Birleştirme commit'i: `39b3e5a8a8f4bc82488ca87d309ef375811e5c99`.
- Android CI yeniden denemede başarılı oldu: Android JVM unit testleri geçti, debug APK oluşturuldu ve imza doğrulandı.
- Memory Lab Validation ve Maintenance Watchdog kontrolleri de başarılı tamamlandı.
- PR #34 yalnızca `DURUM.md` ve `backend/memory-lab/README.md` dokümantasyonunu değiştirdi; uygulama kodu, veritabanı şeması, migration, Worker deploy'u veya production kaynağı değiştirilmedi.


## 2026-12-19 — Bilge-embedding-1B erişim, lisans ve statik güvenlik incelemesi

- Hugging Face hesabıyla BILGEM-AI/Bilge-embedding-1B deposuna erişim doğrulandı; model dosyaları ve Files and versions görünümü açıldı. Dosyalar indirilmedi.
- README.md, LICENSE, TRADEMARK.md ve modeling_llama_bidirect.py dosyaları tarayıcı üzerinden salt-okunur incelendi; model kodu çalıştırılmadı.
- Lisansın bilge-community-1.0 olduğu, Apache 2.0'a ek şartlar içerdiği kaydedildi. Kamuya açık ürünlerde “Built with Bilge” bildirimi, marka/adlandırma sınırlamaları, kabul edilebilir kullanım, tazminat ve Ankara yetkisi hükümleri üretim öncesi değerlendirme gerektiriyor.
- Statik Python kaynak incelemesinde ağ, dosya sistemi, alt süreç, kimlik bilgisi erişimi, dinamik kod çalıştırma veya güvensiz serileştirme göstergesi bulunmadı. Bu sonuç bağımlılıkları ve çalışma zamanı güvenliğini kapsamaz.
- feature/bilge-benchmark-hardening dalında benchmark çalıştırıcısı, trust_remote_code etkinleştirildiğinde değişmez --revision commit SHA'sını zorunlu kılacak şekilde güncellendi.
- GPU ölçümleri için CUDA senkronizasyonu, model yükleme süresi, doküman throughput'u, tepe CUDA bellek kullanımı ve model revizyonu metaverisi eklendi.
- README'ye lisans/güvenlik uyarıları ve HF_TOKEN'ın yalnızca ortam secret'ı olarak sağlanması kuralı eklendi.
- Henüz model indirilmedi, benchmark çalıştırılmadı, GPU sağlayıcısı seçilmedi veya ücretli kaynak kullanılmadı. GitHub secret oluşturulmadı.
- Staging, production Worker, D1, Android uygulaması ve canlı veriler değiştirilmedi.


## 2026-12-19 — Bilge benchmark güvenliği ve Colab çalışma arayüzü

- PR #36 kullanıcı onayı sonrasında squash yöntemiyle birleştirildi. Birleştirme commit'i: 51bf6a30f2637e97cbbbafc3587e08faace47dbf.
- PR #36 ile Bilge için immutable model revision zorunluluğu, senkronize CUDA zamanlaması, model yükleme süresi, doküman throughput'u, GPU bellek ölçümü ve lisans/güvenlik dokümantasyonu eklendi.
- Memory Lab Validation ve Android CI başarılı. Maintenance Watchdog'daki Android unit test bağımlılık indirmesi Maven Central HTTP 429 nedeniyle kesildi; hafıza laboratuvarı doğrulamaları bu job'da başarıyla tamamlandı.
- Bilge model API'sinden güncel sabit revision SHA doğrulandı: fe80faa4a8fbf0844916e9e6933da7984f9ec229. Notebook çalışma anında model revision bilgisini API'den alıp çalıştırıcıya geçirir.
- backend/memory-lab/Hafiza_Laboratuvari_Turkce_Retrieval.ipynb eklendi. Android telefondan Google Colab ile açılacak şekilde tasarlandı; BGE-M3, Qwen3-Embedding-0.6B ve Bilge-embedding-1B deneylerini aynı veri kümesiyle yürütür; Recall@5, MRR ve nDCG@5 üretir ve sonuçları ZIP olarak indirir.
- Notebook henüz PR dalındadır; GitHub Actions doğrulaması ve notebook JSON/Python hücre kontrolleri PR sürecinde yapılacaktır.
- Colab ücretsiz GPU erişimi garanti edilmez. Ücretli GPU/compute başlatılmadı. Bilge token'ı yalnızca notebook'ta maskeli girişle runtime ortamına verilir; repo secret'ı veya dosyası olarak kaydedilmez.
- Hiçbir model ağırlığı henüz indirilmedi ve gerçek model benchmark sonucu henüz üretilmedi. Production Worker, D1, Android uygulaması veya canlı veri değişmedi.


## 2026-12-19 — Colab laboratuvarı staging'e alındı

- PR #37 kullanıcı onayıyla squash yöntemiyle birleştirildi. Birleştirme commit'i: fe7ccb845a46845e39e829d19bd8890ccd44b6d4.
- Android Colab notebook'u artık staging dalında kalıcıdır. README'deki Colab açılış bağlantısı staging notebook'una yönlendirildi.
- PR #37 CI sonuçları: Memory Lab Validation başarılı; Android CI başarılı (Android unit testleri, debug APK derlemesi ve imza doğrulaması); Maintenance Watchdog başarılı.
- Notebook varsayılan olarak Bilge modelini kapalı tutar; ilk deneme token gerektirmeyen BGE-M3 ve Qwen3-Embedding-0.6B ile yapılabilir. Bilge isteğe bağlıdır ve Hugging Face Read token gerektirir.
- Laboratuvar kodu/arayüzü ve CI doğrulaması hazırdır. Ancak model ağırlıkları Colab'da henüz indirilmedi, üç model üzerinde gerçek inference/benchmark çalıştırılmadı ve ölçüm sonuçları üretilmedi. Bu nedenle model karşılaştırma aşaması henüz tamamlanmış değildir.
- Ücretli GPU/compute kullanılmadı. Production Worker, D1, Android uygulaması ve canlı kullanıcı verileri değiştirilmedi.


## 2026-12-19 — Hafıza Laboratuvarı ilk model karşılaştırması

- Colab üzerinden 36 sentetik hafıza kaydı ve 37 retrieval sorgusuyla Qwen3-Embedding-0.6B ve BGE-M3 karşılaştırıldı.
- Qwen3-Embedding-0.6B: Recall@5 1.0000, MRR 1.0000, nDCG@5 1.0000.
- BGE-M3: Recall@5 1.0000, MRR 0.9865, nDCG@5 0.9900.
- BGE-M3 temporal kategorisi: MRR 0.875, nDCG@5 0.908. Bu kategori yalnızca 4 sorgu içerdiğinden örneklem sınırlıdır.
- CPU sorgu gecikmesi: Qwen ortalama 72.05 ms / p50 70.54 ms; BGE-M3 ortalama 123.40 ms / p50 124.51 ms. CPU RAM karşılaştırması henüz tamamlanmadı.
- Geçici model kararı: Qwen birinci aday, BGE-M3 kontrol modeli. Nihai model seçimi yapılmadı.
- Sonraki deney için temporal, güncelleme/çelişki, kişi/olay ayrımı ve dolaylı Türkçe sorguların kapsamı genişletilecek; tekrarlı gecikme ve RAM ölçümleri eklenecek.
- Bu karşılaştırma sentetik veriyle sınırlıdır; üretim doğruluğu veya gerçek kullanıcı davranışı hakkında iddia oluşturmaz.
- Uygulama kodu, Worker, D1, production veya canlı kullanıcı verileri değiştirilmedi.


## 2026-12-19 — Staging Google oturum API hazırlığı

- `feature/staging-google-session-api` dalı güncel `staging` üzerinden açıldı.
- Staging Worker'a `/v1/auth/challenge`, `/v1/auth/google`, `/v1/auth/refresh` ve `/v1/auth/logout` uçlarını sağlayan Google ID token doğrulama ve oturum yönetimi modülü eklendi.
- Google ID token imzası JWKS üzerinden doğrulanır; issuer, audience, nonce, süre ve tek kullanımlık challenge kontrolleri uygulanır.
- Refresh token'lar D1'e yalnızca SHA-256 özetiyle kaydedilir; yenilemede döndürülür ve tekrar kullanımında token ailesi iptal edilir.
- Auth API için testler eklendi. Staging deploy doğrulaması, Google OAuth Web Client ID tanımlanmadan dağıtımı engelleyecek şekilde sıkılaştırıldı.
- D1 şemasına yeni migration eklenmedi ve migration çalıştırılmadı. Mevcut staging auth tabloları kullanılır.
- Cloudflare Worker deploy edilmedi; production Worker ve canlı kullanıcı verilerine dokunulmadı.
- Google OAuth Web Client ID henüz yapılandırılmadı. Bu nedenle staging deploy validator'ı bilerek başarısız olur; gerçek değer Google Cloud Console'dan alındıktan sonra konfigürasyona eklenmelidir.
- Android CI, son kod commit'i için çalıştırılıyor. CI tamamlanmadan PR açılmayacak.


## 2026-12-19 — Google oturum API CI testi düzeltmesi

- İlk CI run `50526678436`, Worker test aşamasında başarısız oldu: 39 testten 38'i geçti.
- Tek başarısız test, Google OAuth Web Client ID placeholder durumunda deploy doğrulayıcısının başarılı olmasını bekliyordu. Bu beklenti güvenlik kuralıyla çelişiyordu; doğrulayıcı gerçek Client ID yokken dağıtımı durdurmalıdır.
- `backend/cloudflare-worker/test/deploy-config.test.js` testi, deploy'un Client ID tanımlanana kadar engellenmesini bekleyecek şekilde düzeltildi.
- Düzeltme commit'i: `9f88e9205cb805ea6ae212363a238da964fe6368`.
- Yeni CI run `50526808648` başlatıldı; son kontrol anında kuyruktaydı. Android unit testleri, APK derlemesi ve imza doğrulaması henüz çalışmadı.
- PR açılmadı. Worker deploy edilmedi; D1 migration çalıştırılmadı; production kaynaklarına dokunulmadı.

- CI job yeniden denemesinde Cloudflare Worker ve staging deploy guard testleri başarılı tamamlandı; ancak aynı sırada dalın yeni commit alması nedeniyle Android build aşamasına geçilmeden job iptal edildi. Son dal HEAD'i için tam CI yeniden tetiklenmelidir.

## 2026-12-19 — Google oturum API birleştirme ve refresh atomikliği incelemesi

- PR #42, staging dalına GitHub tarafından birleştirildi. Merge commit: f0080a8117f391b51b49dbe5e4365722609728c4.
- Bağımsız kod incelemesinde refresh akışında eski token'ın iptali ile yeni token'ın eklenmesinin ayrı D1 işlemleri olduğu; ikinci işlem veya access-token imzası başarısız olursa kullanıcının oturumsuz kalabileceği belirlendi.
- Bu hata için fix/atomic-refresh-rotation dalında düzeltme hazırlandı: access token veritabanı değişikliğinden önce imzalanıyor; eski token güncellemesi ve yeni token eklemesi tek D1 batch transaction içinde yürütülüyor.
- Fake D1 testine işlem hatasında rollback doğrulaması eklendi. PR ve CI sonucu henüz bekleniyor.
- Bu düzeltme D1 şemasını/migration'ları değiştirmez; Worker deploy edilmedi ve production kaynaklarına dokunulmadı.


## 2026-12-19 — Android Google oturum entegrasyonu (PR hazırlığı)

- `feature/android-google-session` dalında mevcut uygulama akışını koruyarak Android Credential Manager üzerinden Google ID token alma akışı eklendi.
- Giriş öncesi staging auth API'den tek kullanımlık challenge/nonce alınır; nonce Google ID token isteğine bağlanır ve token `/v1/auth/google` ile backend'e gönderilir.
- Access ve refresh token'ları Android Keystore'da tutulan AES-256-GCM anahtarıyla şifrelenerek ayrı bir SharedPreferences kasasında saklanır. Mevcut sohbet, hafıza ve manuel bağlantı ayarları silinmedi.
- Access token süresi dolmadan 60 saniye önce refresh token rotasyonu yapılır; yenilenen oturum güvenli kasaya tekrar yazılır. Çıkışta backend logout çağrısı ve yerel oturum temizliği uygulanır.
- AI Gateway ve hafıza istekleri mevcut Google oturumunu kullanacak şekilde bağlandı; manuel JWT alanları geriye dönük uyumluluk için korundu.
- Google OAuth Web Client ID, Gradle `GOOGLE_WEB_CLIENT_ID` özelliği üzerinden derlemeye verilir. Gerçek değer henüz yapılandırılmadığından gerçek Google hesabıyla uçtan uca giriş testi henüz yapılamaz.
- Access token yenileme güvenlik penceresi için JVM birim testleri eklendi.
- Oturum, giriş yapılan Worker adresine kriptografik kasada bağlanır; Worker adresi değişirse refresh token yeni adrese gönderilmez. Manuel JWT ayarları da korunur.
- İlk CI denemesinde yalnızca yeni süre sınırı testinin eşitlik beklentisi hatalıydı; test düzeltildi. Son dal HEAD'i için Android CI başarılı tamamlandı (run: 50529005165).
- Worker testleri ve staging deploy guard kontrolleri başarılı; Android JVM unit testleri başarılı; debug APK derlendi ve APK imzası doğrulandı.
- Gerçek Google hesabıyla uçtan uca test için Google Cloud Console'dan alınmış OAuth Web Client ID gereklidir; henüz sağlanmadığı için uygulamadaki Google giriş düğmesi güvenli biçimde devre dışıdır.
- Worker deploy edilmedi; D1 şeması/migration'ları değiştirilmedi; production ve canlı kullanıcı verilerine dokunulmadı.


## 2026-12-19 — Google OAuth derleme özelliği dokümantasyon düzeltmesi

- PR #44 birleştirmesi sonrası Android derleme dosyası ile backend README arasında Google OAuth Web Client ID Gradle özelliği adının farklı olduğu tespit edildi.
- README, gerçek Android kaynak koduyla uyumlu `GOOGLE_WEB_CLIENT_ID` özelliğini ve `-PGOOGLE_WEB_CLIENT_ID=<client-id>` kullanımını gösterecek şekilde düzeltildi.
- Bu değişiklik yalnızca dokümantasyondur; OAuth Client ID eklenmedi, secret veya token kullanılmadı.
- Google Cloud/Worker deploy'u, D1 veya production kaynaklarında değişiklik yapılmadı.
- CI doğrulaması PR sürecinde yapılacaktır.


## 2026-12-19 — Google OAuth Web Client ID yapılandırıldı (staging hazırlığı)

- Kullanıcının Google Cloud Console'da oluşturduğu Web application OAuth Client ID, Android Gradle yapılandırmasında varsayılan `GOOGLE_WEB_CLIENT_ID` değeri ve yalnızca staging Worker yapılandırmasında tanımlandı.
- OAuth Client ID public istemci tanımlayıcısıdır; Client Secret veya başka bir özel anahtar depoya eklenmedi.
- Staging deploy doğrulama testi, gerçek Client ID ve mevcut staging D1 hedefiyle başarılı preflight bekleyecek şekilde güncellendi. Bu test yalnızca yerel yapılandırma doğrulamasıdır; Worker dağıtımı yapmaz.
- Android uygulama kimliği `com.lala360.app.installtest` olarak korundu; çalışan uygulamanın paket kimliği değiştirilmedi.
- CI tetikleme dalı: `feature/google-oauth-client-id-staging`; Worker deploy'u için ayrıca onay gerekir.
- Bu değişiklik staging yapılandırması içindir. Cloudflare Worker deploy'u, production ayarı, D1 şeması/migration'ı ve kullanıcı verileri değiştirilmedi.


## 2026-12-20 — PR #14 güncel staging ile güvenli karşılaştırma

- PR #14 (`feature/turkish-memory-lab`) açık durumdadır; GitHub karşılaştırması staging dalının PR dalından 77 commit ileride ve PR dalının staging'den 40 commit ileride olduğunu gösterir. GitHub birleştirilebilirlik durumu `dirty` olduğundan PR doğrudan birleştirilmedi.
- PR #14'ün 20 değişen dosyası ve dosya yamaları incelendi. Bazı dosyalar staging ile aynı; farklı olan dosyaların içerikleri ise staging'de daha sonraki geliştirmelerle evrilmiş durumdadır. Özellikle `MainActivity.kt` içindeki kalıcı sohbet bağlam sınırı, güncel token yenileme ve oturum entegrasyonuyla birlikte staging'de korunmaktadır. `ChatContextPolicy.kt` ve birim testleri de staging ile aynıdır.
- Hafıza laboratuvarı veri kümesi, evaluator'lar, benchmark çalıştırıcıları ve README staging'de mevcuttur; PR #14'teki eski içerikler güncel sürümlerin üzerine yazılmadı. Bu nedenle PR #14'ten toplu cherry-pick/merge yapılması gereksiz ve risklidir.
- Güncel staging HEAD `a19836df7495bf902ea3a5912781beecae037271` için Android CI run `50593452586` başarılıdır: Cloudflare Worker/staging guard testleri, Android JVM birim testleri, debug APK derlemesi ve APK imza doğrulaması geçti. Aynı commit için Cloudflare staging Worker build check de başarılıdır.
- Bu incelemede uygulama kodu, D1 şeması, migration, production Worker veya production verisi değiştirilmedi. PR #14 açık bırakıldı; otomatik kapatılmadı veya birleştirilmedi.
- Gerçek Google hesabıyla Android cihaz oturumu, refresh/revoke ve silinmiş hafızanın sohbet geçmişinden geri çağrılamaması uçtan uca cihaz testi henüz doğrulanmadı. CI başarısı bu cihaz testlerinin yerine geçmez.


## 2026-12-21 — Kalıcı hafıza silme koruması (uygulama çalışması)

- Kullanıcı, hesap kapsamlı kalıcı silme kaydı için D1 şema değişikliğini ve uygulama geliştirmesini açıkça onayladı.
- Tasarım: `memory_deletions` tablosu yalnızca `user_id`, `memory_id` ve `deleted_at` tutar; hafıza metnini saklamaz. Composite primary key hesap izolasyonunu sağlar.
- Worker değişikliği: silme işaretini yazma ve hafıza içeriğini silme tek D1 batch işleminde yürütülür; tekrar silme idempotent olur; silinmiş kimlikle yeniden oluşturma reddedilir.
- Sohbet bağlamı değişikliği: istemciden gelen hafıza metinleri güvenilir kaynak kabul edilmez. Worker, istemcinin gönderdiği kimlikleri doğrulanmış JWT kullanıcısına göre D1'den çözer ve yalnızca mevcut/silinmemiş kayıtları modele aktarır.
- Migration dosyası hazırlandı ancak hiçbir D1 veritabanında çalıştırılmadı. Staging/production Worker deploy edilmedi.
- CI ve APK doğrulaması bu değişiklik dalında henüz bekleniyor; PR açılmadan önce push tabanlı CI sonucu incelenecek.


- Android entegrasyonu: sohbet isteği artık hafıza metnini değil yalnızca hafıza kimliklerini gönderir. Worker bu kimlikleri oturum sahibine göre doğrular.
- Android silme akışı: tombstone ve sohbet bağlam sınırı tek SharedPreferences commit'iyle silme isteğinden önce kalıcılaştırılır; kayıt UI/AI bağlamından anında çıkarılır. Başarısız silmede tombstone korunur ve sonraki uygulama açılışında/bağlantı senkronizasyonunda yeniden denenir.
- Tombstone anahtarı sunucu adresi ve sabit Google kullanıcı kimliğine göre ayrıştırılır; manuel token kullanımında token parmak izi kullanılır. Hesaplar arası işaret aktarımı yapılmaz.
- Eski yerel notlar otomatik olarak sunucuya yüklenmez; yerel kayıtta korunur. Ayrı ve açık onaylı içe aktarma arayüzü sonraki aşamadır.
- Worker, sohbet sırasında istemciden gelen serbest hafıza metinlerini artık kullanmaz. Android ve Worker birlikte güncellenmelidir.

- Başlangıç noktası: PR #56 staging'e 38548cc6e872a83daca067b4e4aab373b022eca2 merge commit'iyle alınmıştı; bu dal söz konusu staging HEAD'inden oluşturuldu.

- Ağ geri geldiğinde tombstone yeniden denemesi yalnızca açılış senkronizasyonunda kalmayacak; her yeni sohbet isteğinden önce de bekleyen silmeler denenir. Silme doğrulanana kadar ilgili kimlik AI bağlamından çıkarılmış kalır.
- Kimlik çakışması durumunda POST işlemi `INSERT OR IGNORE` ve silme defteri kontrolüyle güvenli 409 sonucu verir; silinmiş kimlikle yeniden oluşturma engellenir.

- Tombstone hesap anahtarı, hafıza API adresi boş bırakılmış eski yerel modda da gateway adresiyle tutarlı biçimde hesaplanır; token yenileme/manuel oturum farkları dikkate alınır.


## 2026-12-21 — Staging kalıcı hafıza silme dağıtım otomasyonu (hazırlık)

- PR #58 staging'e birleştirildi; hesap kapsamlı silme tombstone kodu ve `0004_memory_deletions.sql` staging kaynak ağacında mevcut.
- `.github/workflows/staging-memory-deletion-rollout.yml` eklendi. İş akışı yalnızca `workflow_dispatch` ile, yalnızca `staging` dalında ve `confirm_staging=true` açık kullanıcı onayıyla çalışır.
- İş akışı önce Worker testlerini ve staging deploy yapılandırma doğrulamasını yürütür; ardından yalnızca `lala360-memory-staging` D1 migration'larını uygular, migration durumunu yeniden listeler ve yalnızca `lala360-staging` API Worker'ını dağıtır. Token issuer ve production kaynakları kapsam dışıdır.
- Cloudflare hesabına herhangi bir istek gönderilmedi; migration uygulanmadı ve Worker dağıtılmadı.
- Önemli önkoşul: GitHub Actions `CLOUDFLARE_API_TOKEN` secret'ı hâlâ 2026-12-19'da iptal edilen eski token değerini içeriyor. Secret değeri okunmadı. İş akışını çalıştırmadan önce bu secret, yalnızca staging D1 ve Worker dağıtımı için gereken en dar Cloudflare izinlerine sahip yeni bir token ile değiştirilmelidir.
- Yeni iş akışı PR CI'sinde doğrulanmalıdır. Bu otomasyonun eklenmesi Cloudflare tarafında işlem yetkisi veya otomatik dağıtım başlatmaz.


## 2026-12-21 — Sunucu taraflı anlamsal hafıza araması (PR #59, geliştirme)

- PR #59, staging HEAD 89fc5a8541b9db4f43d0addf415107ea2118c0a9 üzerine kuruludur; #58'in hesap kapsamlı silme tombstone koruması korunmuştur.
- Workers AI BGE-M3 dense embedding + Vectorize tabanlı server-side retrieval ekleniyor. D1 tek doğruluk kaynağıdır; Vectorize adayları yalnızca doğrulanmış JWT kullanıcısı ve memory_deletions defteriyle yeniden doğrulandıktan sonra modele verilir.
- Vectorize tenant filtresi, sunucu sırrıyla türetilen HMAC-SHA-256 anahtarı kullanır. Vektör kimlikleri tenant kapsamlı opak kimliklerdir. Hafıza silme ve secret rotasyonu için vektör temizliği eklenmiştir.
- D1 migration sırası: mevcut 0004_memory_deletions.sql sonrasında 0005_create_memory_vector_sync.sql. Staging Vectorize index adı lala360-memory-staging; 1024 boyut, cosine metric ve user_key string metadata index gerektirir.
- Memory Lab Worker adapter sentetik kayıtları izole staging test hesabına yazar, sohbete yalnızca memory_ids gönderir, trace v2 ile gerçek retrieved_memory_ids değerlerini kaydeder ve her vaka sonunda kayıtları tombstone ile temizler. Vectorize yoksa yalnızca D1 tarafından doğrulanmış context baseline'ı raporlanır; gerçek retrieval gibi puanlanmaz.
- PR #59 henüz birleştirilmedi. Cloudflare Vectorize kaynağı oluşturulmadı, 0005 migration uygulanmadı, staging veya production Worker dağıtılmadı. Bu PR CI'si tamamlanmadan merge adımı istenmeyecek.
- PR #61'in manuel rollout iş akışı ayrı kalır; Cloudflare token secret'ı yenilenmeden ve Vectorize index ayrıca provision edilmeden çalıştırılmamalıdır.
