# LALA360 DURUM RAPORU

Son güncelleme: 27 Aralık 2026 — PR #136 squash-merge edildi; açık PR'ların CI ve dal ayrışması yeniden denetlendi

## Proje durumu
- Android uygulamasının mevcut çalışan sürümü korunacak; hiçbir görev mevcut uygulamayı silme, sıfırlama veya yeniden kurma gerektirmeyecek.
- Ana geliştirme dalı: `main`.
- Bu dosya, repo ve PR durumunu takip etmek için doğrulanmış bilgilerle güncellenir.

## Tamamlananlar
- **PR #9 – Connect local saved memories to Lala AI:** 15 Aralık 2026 tarihinde birleştirildi.
- Yerel kullanıcı hafızası notlarının AI isteğine bağlam olarak eklenmesi ve Worker tarafında doğrulanması PR #9 kapsamında tamamlandı.
- Yerel hafıza notları cihazda tutulur; PR #9 tek başına bulut veritabanı veya otomatik hafıza çıkarımı getirmemiştir.
- **PR #16 – Lala360 çalışma kuralları ve durum raporu:** 19 Aralık 2026 tarihinde birleştirildi (squash merge).
  - Birleştirme commit'i: `96dc778673d6ec039ba4d1cddc2e3529390628fa`.
  - PR kapsamı yalnızca `DURUM.md` ve `LALA360_CALISMA_KURALLARI.md` dosyalarının eklenmesidir; uygulama kaynak koduna dokunulmamıştır.
  - Çalışma kuralları; mevcut uygulamayı koruma, teknik işi mümkün olduğunca kendin yürütme ve PR merge/veritabanı-hafıza değişikliği/yayın için kullanıcı onayı şartlarını içerir.

## Sürenler / açık PR'lar
- **PR #10 – PostgreSQL-backed persistent memory API:** Açık. FastAPI + PostgreSQL tabanlı kalıcı hafıza API'si ve Android bağlantısını öneriyor. PostgreSQL sunucusu/veritabanı kurulumu ve canlı dağıtım PR kapsamı dışında.
- **PR #13 – Cloudflare D1 persistent memory:** Açık taslak. D1 tabanlı alternatif kalıcı hafıza uygulamasını içeriyor; staging altyapısı ve uçtan uca doğrulama gerektiriyor.
- **PR #14 – Turkish memory benchmark and evaluator regression coverage:** Açık taslak. Türkçe hafıza benchmark'ı ve regresyon testleri; son commit için CI sonucu ayrıca doğrulanmalı.
- **PR #15 – Scheduled Lala360 maintenance watchdog:** Açık taslak. Salt okunur zamanlanmış kalite kontrolü; merge edilmedi ve dağıtım yapmıyor.
- **PR #21 – Local memory JSON backup and safe restore:** Birleştirildi; squash commit `68ed55484041aea27f5f89b82bd2e266f3e87855`.
- `feature/persistent-memory-backend` dalı mevcut.

## Yeni teknik plan (19 Aralık 2026)
- **PR #18 – Kalıcı hafıza mimari karar ve uygulama planı:** Birleştirildi (squash); karar ve uygulama kapıları `docs/PERSISTENT_MEMORY_DECISION_PLAN.md` içinde.
- Kullanıcının ilettiği Claude bağımsız denetim özeti dikkate alındı. Ham Claude raporu bu çalışma alanında bulunmadığından, Claude'ye atfedilen ek bulgular kullanıcının aktardığı beş maddeyle sınırlı.
- PR #10 (FastAPI/PostgreSQL) reddedildi. PR #13 (Cloudflare D1) main'e birleştirilmeyecek; yalnız doğrulanmış parçalar seçilerek aktarılıyor. D1 kaynağı oluşturulmadı, migration uygulanmadı, staging/production dağıtımı yapılmadı.
- PR #17 ve #18 dokümantasyon PR'ları olarak birleştirildi; bu eski çakışma riski artık geçerli değil.
- Ortak düzeltme sırası: PR-A yerel outbox (#19, tamamlandı) → PR-B1 Worker idempotent API (#20, tamamlandı) → PR-F yerel JSON yedekleme/geri yükleme (#21, tamamlandı) → PR-D Android Keystore → PR-E Google auth/session → PR-B2 Android sync. PR-C kapsam dışı.
- Kullanıcı Cloudflare Worker + D1 mimarisini (A) seçti. KVKK yurt dışı aktarım incelemesi genel yayın öncesi zorunlu kapıdır.

## Sıradaki görev
1. PR-A (#19) ve PR-B1 (#20) tamamlandı.
2. PR-F yerel JSON hafıza yedeği ve güvenli birleştirme ile geri yükleme geliştiriliyor.
3. PR-F tamamlandıktan sonra PR-D Android Keystore.
4. PR-D'den sonra PR-E Google Credential Manager, ID token doğrulama ve Lala360 access/refresh token yaşam döngüsü.
5. PR-E'den sonra PR-B2 Android sync; ardından ayrı onayla bütünleşik staging testi.
6. Release signing/OAuth konfigürasyonu ve backup/restore provası release öncesi zorunlu.
7. Kalıcı hafıza kararlı hale geldikten sonra ses tetikleme ve uyarı motoruna geç.

## Açık riskler / sorular
- Mimari kararı Cloudflare Worker + D1 olarak verildi; PR #10 kullanılmayacak, PR #13 yalnız doğrulanmış bileşenler için referans.
- PR #10'da `LALA_MEMORY_USER_ID` tanımsızsa `default` kullanıcı fallback'i var (`backend/memory-api/app/main.py:68-70`).
- PR #10/#13 Android hafıza formu API sonucu beklenmeden temizleniyor (PR #10 `MainActivity.kt:519-520`; PR #13 `:514-515`); API hatasında not kaybolabilir.
- Her iki PR'da istemci token'ları SharedPreferences düz metin tutuluyor (PR #10 `MainActivity.kt:83,139-143`; PR #13 `:78,134-138`).
- Yerel->uzak aktarım title/detail eşleşmesine dayanıyor; istemci UUID'si ve idempotent retry garantisi kanıtlanmadı.
- Cloudflare D1 jurisdiction seçeneklerinde Türkiye yok; KVKK yurt dışı aktarım mekanizması hukuk/uyum incelemesi gerektirir.
- PR #13 için staging ortamı, token issuer, D1 kaynakları ve Android uçtan uca testleri doğrulanmadan canlı kullanım uygun değil.
- PR #14'teki küçük/sentetik benchmark sonuçları üretim doğruluğu kanıtı değildir; gerçek kullanıcı verisi kullanılmadan, gizlilik korumalı daha geniş testlerle doğrulanmalıdır.
- PR #15'in zamanlanmış workflow'u yalnızca kalite kontrolü yapar; kodu kendiliğinden düzeltmez veya dağıtmaz.
- PR #16 dokümantasyon-only değişiklikti; Android/APK derlemesi gerektirmiyordu. PR açıldıktan sonra GitHub API'sinde check run/workflow run görünmediği için CI sonucu doğrulanamadı.

## Onay bekleyenler
- PR-B1/PR-E için onaylanan D1 şeması ve auth tabloları ayrı migration kapılarından geçecek; migration uygulaması henüz onaylı değil.
- Gerçek kullanıcı girişi: Google Credential Manager seçildi; backend Google ID token doğrulayıp Lala360 oturum token'ı üretecek.
- Şifreleme/anahtar yönetimi, ses saklama, veri dışa aktarma/silme ve log saklama politikası.
- Google OAuth istemci kimlikleri ve release signing anahtarı PR-E öncesi hazırlanacak; anahtar üretimi ve Google Cloud değişiklikleri henüz yapılmadı.
- İlgili PR'ların birleştirilmesi.
- Herhangi bir staging/production dağıtımı veya kullanıcıya sürüm yayınlama.

## Onaylanan uygulama kararı ve yetki sınırları
- Mimari: Cloudflare Worker + D1. PR #10 (FastAPI/PostgreSQL) reddedildi; PR #13 main'e merge edilmeyecek, yalnız doğrulanmış bileşenleri aktarılacak.
- PR #17 birleştirildi: `04c9838dd99190280247a31a1a52b90f67a41327`.
- PR #18 bu kararı ve yürütme kapılarını belgeleyen dokümantasyon PR'ıdır.
- Kod dalı: `feature/d1-persistent-memory`, güncel main tabanlı. PR-A, PR-B1, PR-F, PR-D, PR-E ve PR-B2 ayrı ve sıralı; bir önceki incelenip entegrasyon dalına alınmadan sonraki açılmaz.
- PR-E: ilk sürümde yalnız Google Credential Manager; backend ID token doğrulaması yapar. `user-a/user-b` test issuer üretim koduna taşınmaz. Firebase/e-posta girişi sonraki aşamadır.
- PR-C kapsam dışı. Per-user ayrı encryption key ertelendi. İlk sürüm öncesi PR-A/B1/F/D/E/B2 + backup/restore provası + yerel hafıza taşıma testi gerekir. Genel yayın öncesi PR-G + KVKK metinleri gerekir.
- Üretim Worker'ına dokunulmaz; yeni sürüm ayrı staging Worker'da çalışır. Staging kaynağı, migration, dağıtım ve her şema değişikliği için ayrı açık onay gerekir.
- APK imzası debug/release olarak kanıtlanacak. Sabit release keystore önerisi ve iki konumlu şifreli yedekleme planı hazırlanacak; kullanıcı onayı olmadan anahtar üretilmeyecek.
- Her PR, staging ve APK için geri alma planı ve mevcut telefondaki yerel hafızanın kayıpsız taşınma testi zorunludur.

## Güncel yürütme durumu
1. PR #18 squash merge edildi; commit `3162ea74eaaabf2aa8a3e906cb28542379b79c22`.
2. `feature/d1-persistent-memory` dalı güncel `main` üzerinden oluşturuldu.
3. PR #13 denetiminde D1 CRUD kodu ve kullanıcı-scope sorguları bulundu; ancak migration şema değişikliğidir ve ayrı onay olmadan aktarılmayacak.
4. PR #13'ün API'si legacy `/chat` sözleşmesini kaldırıyor, Android test APK'sı `com.lala360.app.installtest` paketini kullanıyor ve create endpoint'i istemci UUID'sini kabul etmeyip sunucuda yeni UUID üretiyor. Bu nedenle PR #13 doğrudan taşınmayacak.
5. Test issuer üretim koduna taşınmayacak. Staging/production kaynakları, migration ve dağıtım yapılmadı.
6. PR-A (#19) ve PR-B1 (#20) squash-merge edildi. PR-F, PR #21 olarak `feature/d1-persistent-memory` hedefine açıldı; birleştirme kullanıcı onayı bekliyor.


## PR-A doğrulama güncellemesi (19 Aralık 2026)
- İlk PR-A dalı `feature/pr-a-memory-outbox` üzerinde GitHub Actions #255 başarısız oldu. Gerçek hata: `MainActivity.kt:322` satırında `pendingMemories` kapsamda değildi; bağlı `id/it` referansları çözümlenemedi. JUnit ve APK adımları bu nedenle çalışmadı.
- Entegrasyon dalının PR-A öncesi dosya durumuna dönüşü reset/force-push ile yapılmadı. PR-A değişikliklerinin tersini uygulayan altı normal, ileri yönlü commit oluşturuldu; commit geçmişi korunuyor. Örnek ters değişiklik commitleri: `ad3ab1fe` (MainActivity), `c4131b18` (Gradle), `5c7ab7f6` (workflow), `e81908a8` (DURUM), `1659f437` (outbox), `48ee6f59` (test). Bunlar `git revert` komutuyla üretilmiş standart revert commitleri değil, GitHub Contents API üzerinden dosyalara ters içerik yazan normal commitlerdir. Force-push veya geçmiş yeniden yazma yapılmadı.
- Entegrasyon dalının `main` ile ağaç karşılaştırmasında yalnızca `DURUM.md` farklıdır; PR-A kod dosyaları entegrasyon dalının mevcut dosya ağacında yoktur.
- Temiz PR-A çalışma dalı `feature/pr-a-memory-outbox-clean`, entegrasyon dalının güncel ucundan oluşturuldu. Böylece eski PR-A dalındaki ayrışmış commit geçmişi yeni PR kapsamına taşınmayacak.
- Form davranışı düzeltildi: SharedPreferences `commit()` başarılı olduğunda hafıza + outbox aynı işlemde kalıcı yazılır; ardından form alanları temizlenir ve diyalog kapanır. Ana Hafızam listesi yeni kaydı “Sunucuya aktarılmayı bekliyor” etiketiyle gösterir. Commit başarısızsa form metni korunur.
- Outbox en fazla 500 kayıt tutar. Sınır dolduğunda yeni kayıt reddedilir; mevcut kuyruk değiştirilmez ve form girdisi korunur.
- Kuyruk için sürümlü, UTF-8/Base64 URL güvenli serileştirme eklendi. Uygulama yeniden açıldığında kayıtlar SharedPreferences içinden geri yüklenir. Bozuk satır diğer geçerli satırları düşürmez; aynı UUID tekrar eklenmez.
- Test kapsamı 8 JUnit testi: Türkçe/emoji, aynı UUID, 500 kayıt sınırı, serialize/deserialize ile yeniden başlatma geri yükleme, bozuk satır izolasyonu, hedefli ACK, bilinmeyen ACK ve mevcut listenin mutasyona uğramaması.
- `.github/workflows/android.yml` değişikliği yalnızca `gradle --no-daemon testDebugUnitTest` adımını Worker testinden sonra ve APK derlemesinden önce ekler. Başka workflow satırı değiştirilmedi.
- Tarihsel not: ilk PR-A çalışma dalında CI sonucu bilinmiyordu. Daha sonra temiz PR-A dalı `feature/pr-a-memory-outbox-clean` üzerinde CI #277 başarıyla tamamlandı ve PR #19 açılıp squash-merge edildi.


## PR-A kuyruk sınırı ve form koruması (19 Aralık 2026)
- CI #269 başarısız oldu. Worker testleri 20/20 geçti; Android unit test adımı Kotlin derlemesinde durdu. Hatalar: MainActivity'de eksik `loadPendingMemories`, eski `MemoryItem` modelinde UUID alanının bulunmaması ve `MemoryOutbox.kt` içinde ikinci/çakışan `MemoryItem` tanımı. Bu hatalar giderildi.
- Hafıza modeline UUID eklendi; eski JSON kayıtları yüklenirken UUID yoksa geriye uyumlu kimlik atanıyor. Sonraki kalıcı yazmada UUID de saklanıyor.
- Kuyruk modeli mevcut uygulamanın `MemoryItem` sınıfını ikinci kez tanımlamıyor; `PendingMemory` üzerinden çalışıyor.
- Kuyruk 500 kayıtla sınırlı. Dolu olduğunda yeni kayıt reddediliyor; SharedPreferences'a yeni içerik yazılmıyor.
- Kullanıcıya kayıt penceresinde açık hata uyarısı gösteriliyor: bekleyen kuyruk dolu veya yerel yazma başarısız. Başlık ve ayrıntı alanları korunuyor; form kapanmıyor. Başarılı kalıcı yazmada alanlar temizleniyor ve pencere kapanıyor.
- Hafıza listesinde outbox içindeki UUID ile eşleşen notlara “Sunucuya aktarılmayı bekliyor” etiketi ekleniyor.
- İki yeni JUnit testi eklendi: kuyruk doluyken kayıt reddi + hata durumu + taslak metninin korunması; başarılı kayıtta taslağın temizlenmesi. Toplam test sayısı 10.
- Gerçek Compose UI/cihaz testi henüz yapılmadı; uyarı ve taslak davranışı ortak saf Kotlin karar fonksiyonu üzerinden birim testle doğrulanıyor, UI bağlantısı kod incelemesiyle doğrulandı.
- Eski `feature/pr-a-memory-outbox` dalına dokunulmadı ve silinmedi.
- CI sonucu bekleniyor. PR açılmayacak.


## PR-A / PR-B1 güncel ilerleme (19 Aralık 2026)

- **PR #19 — PR-A yerel hafıza outbox:** Kullanıcı onayıyla `feature/d1-persistent-memory` hedefine squash-merge edildi. Squash commit: `f9475bccb124a48d7adafe9a53ba8dbae4cff717`.
- PR-A'nın CI doğrulaması: Worker testleri 20/20, Android unit testleri 10, debug APK derlemesi ve APK imza doğrulaması başarılı. İmza debug imzasıdır; release anahtarı doğrulaması değildir. Gerçek cihaz/Compose UI testi hâlâ açık.
- **PR-B1 PR #20:** https://github.com/volkanntekcann-creator/lala360/pull/20 — squash-merge edildi. Merge commit: `b90bc952f535c48b68741f468fcc16fdc0416763`.
- B1 kapsamı: JWT doğrulamalı `/v1/memories` API'si; kullanıcı kimliği yalnız doğrulanmış JWT `sub` claim'inden alınır; UUID biçim doğrulaması; idempotent create; aynı kullanıcı + UUID + farklı içerikte 409; GET/PUT/DELETE sorguları kullanıcı kapsamlı; legacy `/chat` rotası ayrı ve korunmuş.
- Şema önerisi kullanıcı tarafından onaylandı, ancak migration henüz hiçbir D1 veritabanında çalıştırılmadı: `PRIMARY KEY (user_id, id)`, `content` en fazla 10.000 Unicode code point, `type` en fazla 64 Unicode code point. API UUID biçimini doğrular.
- İleri migration `backend/cloudflare-worker/migrations/0001_create_memories.sql` içinde; yıkıcı rollback taslağı `backend/cloudflare-worker/rollback/0001_create_memories.down.sql` konumunda, D1 migration keşif klasörünün dışında. Staging/production D1 kaynakları oluşturulmadı, migration uygulanmadı, secret yazılmadı ve deployment yapılmadı.
- B1 CI #301: Worker testleri 29/29, Android unit testleri 10/10, debug APK build ve APK signature verification başarılı. PR #20 kullanıcı onayıyla birleştirildi. Worker testleri in-memory D1 test double ve test sürecinde imzalanan JWT'lerle çalışır; canlı Cloudflare kaynağı kullanmaz. Eşzamanlı tekrar testi gerçek D1 concurrency kanıtı değildir; bütünleşik staging testi ayrı onay kapısında kalır.
- Sıra güncellemesi: PR-A (#19) ve PR-B1 (#20) tamamlandı; PR-F yerel yedekleme/geri yükleme geliştirmesi sürüyor. Sonrasında D (Keystore) → E (Google auth/session) → B2 (Android sync) → ayrı onayla bütünleşik staging testi. Release keystore, OAuth konsol değişikliği, staging kaynağı, migration ve deployment için mevcut onay verilmiş değildir.


### PR #20 ek inceleme notları (19 Aralık 2026)
- Wrangler varsayılan migration keşif deseni `migrations/*.sql`; bu klasördeki her eşleşen SQL dosyası migration olarak keşfedilir. `*.down.sql` için otomatik rollback semantiği yoktur. Bu nedenle rollback taslağı `backend/cloudflare-worker/rollback/` klasörüne taşındı.
- PR #20'nin `.github/workflows/android.yml` diff'i yalnızca Worker test komutunu tek dosyadan `test/*.test.js` glob'una genişletir; yeni `memory_api.test.js` CI'da çalışsın diye. Android build/signing satırları değişmedi; `app/build.gradle.kts` hedef dala göre değişmedi.
- CI run 297 (head öncesi, PR-B1 test commit'i) cache `lala360-debug-keystore-v2` için hit aldı ve SHA-256 sertifika parmak izi `0D:2C:5E:FF:0A:4E:95:AD:D6:11:65:0B:8A:10:0A:2E:45:8A:4E:D1:58:ED:71:51:3F:36:7C:48:EA:EF:D3:ED` olarak yazdırıldı. PR-A run 277'de de aynı cache hit ve aynı fingerprint görüldü. Bu debug cache'i kalıcı release anahtarı değildir; cache kaybolursa yeni debug anahtarı üretilebilir.
- CI artefact PR-A run 277: `lala360-debug-apk`, artifact ID `17297715038`; PR-B1 run 297: artifact ID `17298361734`. Kullanıcının telefondaki kurulumunun hangi artefact'tan geldiği uzaktan tespit edilemez; cihazdaki kurulu imza ile karşılaştırılmalı. Aynı applicationId + aynı imza + uygun versionCode ise APK mevcut uygulamanın üzerine veri korunarak kurulabilir; imza farklıysa Android güncellemeyi reddeder. Uygulama kaldırılmayacak.
- Yerel hafıza `SharedPreferences` içinde `saved_memories` ve `pending_memory_outbox` anahtarlarında tutuluyor; manifest `allowBackup=false`. Henüz uygulama içi dışa aktarma/geri yükleme özelliği yok. Release öncesi SAF tabanlı JSON export/import (kayıt UUID'leri, içerik/tür, tarih ve pending outbox; token/secret hariç), doğrulama ve birleştirme/çakışma raporu eklenmeli. Bu özellik olmadan imza uyuşmazlığı halinde kaldırma/yeniden kurma yapılmayacak.


## PR-F — Yerel hafıza JSON yedekleme ve geri yükleme (19 Aralık 2026)
- Çalışma dalı: `feature/f-memory-backup-restore` → hedef `feature/d1-persistent-memory`.
- Android Storage Access Framework kullanılır; uygulama depolama izni istemez.
- Yedek biçimi `lala360-memory-backup`, `schemaVersion: 1`; yalnızca hafıza UUID/başlık/ayrıntı ve bekleyen outbox kayıtları/oluşturulma zamanı içerir.
- Sohbet geçmişi, gateway adresi, istemci token'ı, API anahtarı ve diğer kimlik bilgileri yedeğe dahil edilmez.
- Dosya boyutu en fazla 5 MB ve hafıza kaydı sayısı en fazla 10.000; UUID, alan, tarih, sürüm, tekrar ve outbox-hafıza eşleşmesi doğrulanır. Hem dışa aktarma hem içe aktarma birleştirme sonrası kayıt sayısı sınırı aşılırsa reddedilir; mevcut hafıza değiştirilmez.
- İçe aktarma mevcut kayıtları silmez/değiştirmez: yeni UUID eklenir, aynı UUID ve aynı içerik tekrar sayılır, aynı UUID farklı içerik çakışma olarak raporlanır ve yerel kayıt korunur. Outbox 500 kayıt sınırını aşamaz.
- Hafıza ve outbox tek SharedPreferences `commit()` işlemiyle yazılır; yazma başarısızsa Compose durumu değiştirilmez.
- Otomatik yedekleme, bulut senkronizasyonu, sohbet geçmişi yedeği veya silinen kayıtları uzlaştırma bu PR'ın kapsamında değildir.
- **PR #21:** https://github.com/volkanntekcann-creator/lala360/pull/21 — kullanıcı onayıyla squash-merge edildi; commit `68ed55484041aea27f5f89b82bd2e266f3e87855`.
- CI run #311 başarılı: Worker testleri 29/29; Android unit test görevi başarılı; debug APK derlemesi, APK imza doğrulaması ve artifact yüklemesi başarılı.
- Ek incelemede dışa aktarma ve birleştirme tarafında 10.000 kayıt üst sınırının da uygulanması gerektiği tespit edildi; kod ve regresyon testi eklendi.
- CI #316 güncel head için başarılı: Worker testleri, Android unit testleri, debug APK derlemesi, imza doğrulaması ve artifact yüklemesi. Gerçek cihazda dosya seçici/Compose etkileşim testi henüz yapılmadı; ayrıca doğrulanmalı.


## PR-D — Android Keystore token saklama (19 Aralık 2026)
- Çalışma dalı: `feature/d-keystore-token-storage` → hedef `feature/d1-persistent-memory`.
- Gateway istemci token'ı artık Android Keystore'da tutulan AES-256/GCM anahtarıyla şifrelenerek SharedPreferences'a yazılır; anahtarın kendisi Android Keystore dışına çıkmaz.
- Eski düz metin `client_token` değeri, ilk açılışta şifreli alana taşınır; şifreli yazma ve eski alanı silme tek `commit()` ile yapılır. Yazma başarısızsa eski değer korunur.
- Şifreli kayıt çözülemezse eski düz metin değere geri dönülmez; kullanıcıdan bağlantı anahtarını yeniden girmesi istenir. Mevcut ağ adresi ve hafıza verileri değiştirilmez.
- Token yedek JSON'una eklenmez. Bu çalışma yalnız cihazdaki mevcut gateway anahtarının saklanmasını sertleştirir; PR-E'deki kullanıcı oturumu/access-refresh token mimarisinin yerine geçmez.
- Saf Kotlin TokenVault birim testleri; legacy migration, başarısız commit, şifreli okuma, kayıt ve fallback engelini kapsar.
- Gerçek Android Keystore cihaz testi ve cihazdaki eski token'ın gerçek migration testi henüz yapılmadı; CI derlemesi/birim testleri bunun yerine geçmez.


## PR-E — Google kimlik doğrulama ve Lala360 oturumu (19 Aralık 2026)
- PR-D (#22) kullanıcı onayıyla squash-merge edildi: `b5c34326ab4d6059f931ea2e0ca4362fa4106eb7`. Birleştirme sonrası CI #324 başarılı: Worker testleri, Android unit testleri, debug APK derlemesi, APK imza doğrulaması ve artifact yüklemesi geçti.
- PR-E çalışma dalı: `feature/e-google-auth-session` → `feature/d1-persistent-memory`.
- Android tarafında Credential Manager + Google ID Token akışı eklendi. Google ID Token yalnızca giriş sırasında sunucuya gönderilir; kalıcı depolanmaz.
- Android'de Lala360 access/refresh token çifti, ayrı bir Android Keystore AES-256/GCM anahtarıyla şifrelenerek SharedPreferences'a yazılır. Oturum verisi yedek JSON'una eklenmez. Çıkışta sunucu oturumu iptal edilmeye çalışılır ve yerel oturum temizlenir.
- Google Web Client ID, `LALA360_GOOGLE_WEB_CLIENT_ID` Gradle property üzerinden BuildConfig'e alınır. Değer boşsa Google giriş düğmesi devre dışıdır; OAuth istemci kaydı veya kimlik bilgisi bu PR içinde oluşturulmaz.
- Worker uçları: `POST /v1/auth/challenge`, `POST /v1/auth/google`, `POST /v1/auth/refresh`, `POST /v1/auth/logout`. Google JWKS ile RS256 imza; issuer, audience/azp, subject, iat, exp ve tek kullanımlık nonce doğrulaması yapılır.
- Lala360 access token HS256 ile imzalanır ve 10 dakika geçerlidir. Refresh token 48 rastgele byte; veritabanında yalnız SHA-256 özeti tutulur, 30 gün geçerlidir ve her yenilemede döndürülür. Önceki refresh token'ın tekrar kullanımı aynı oturum ailesini iptal eder.
- D1 migration taslağı: `backend/cloudflare-worker/migrations/0002_create_auth_sessions.sql`. İki tablo: `auth_login_challenges` (tek kullanımlık nonce ve 5 dakika TTL) ve `auth_refresh_tokens` (hash, aile, kullanıcı, süre ve iptal/rotasyon alanları).
- Migration yalnızca dosya olarak eklendi. Hiçbir D1 veritabanında uygulanmadı; staging kaynağı, secret, Google Cloud OAuth kaydı veya deployment oluşturulmadı.
- Worker testleri Google imza doğrulama, yanlış audience/nonce, challenge tekrar kullanımı, refresh rotasyonu, token replay ile aile iptali, logout, eksik yapılandırma ve hatalı istekleri kapsar. Android session vault testleri şifreli round-trip, yazma hatasında eski oturumu koruma ve temizlemeyi kapsar.
- Henüz yapılmayanlar: Google OAuth Web Client ID konfigürasyonu; gerçek Google hesabıyla cihaz testi; D1 migration uygulaması; staging uçtan uca doğrulama. Sohbet/hafıza istekleri eski gateway token'ını kullanmaya devam eder; PR-B2 bunları Lala360 access token'a geçirecek.

- İlk PR-E CI denemesi (#347 / run 50480296430): Worker testleri başarılı; Android unit test derlemesi Google ID 1.2.1 kütüphanesinin Kotlin metadata 2.4.0 kullanması, projedeki Kotlin 2.0.21 ile uyumsuz olması nedeniyle başarısız oldu. Proje Kotlin sürümünü yükseltmek yerine uyumluluk için Google ID bağımlılığı 1.1.1'e sabitlendi. Yeni CI sonucu bekleniyor.

- İkinci CI denemesinde Worker testleri 37/37 geçti ve Kotlin derlemesi tamamlandı. Android unit testindeki tek hata, test FakeCipher'ının gerçek şifreleme yapmayıp test verisini açık metin tutmasından kaynaklandı; üretim vault kodunda hata yok. FakeCipher Base64 kodlamalı test çiftine çevrildi; yeni CI bekleniyor.

- Güncel PR-E CI: run #359 (push, `50480561668`) ve run #360 (pull_request, `50480563008`) başarılı. Worker testleri 37/37; Android unit test görevi başarılı; debug APK derlemesi, APK imza doğrulaması ve artifact yüklemesi başarılı.
- CI derlemesinde mevcut Material icon ve Divider API'leri için deprecation uyarıları görüldü; hata değiller ve bu PR'ın kapsamı dışında bırakıldı.
- Süreç notu: migration dosyası oluşturulurken bir GitHub Contents API çağrısında branch parametresi atlandığı için taslak dosya kısa süreliğine default branch'e commit edildi (`aa8a395905551547a4f3bd19b78552be8f395b0d)); hata fark edilince dosya bir sonraki commit'te kaldırıldı (`bcd0a621318ae2fb51f7f2531cea04b566a9b51d)). Default branch'in son ağaç durumunda bu dosya yoktur; D1 migration uygulanmadı, kaynak veya deployment oluşturulmadı. Bu, PR dışı commit süreci hatası olarak kayda geçirildi.


## PR-B2 — Android kalıcı hafıza senkronizasyonu (19 Aralık 2026)
- Çalışma dalı: `feature/b2-android-memory-sync` → hedef `feature/d1-persistent-memory`.
- Android senkronizasyonu PR-E ile üretilen Lala360 access token'ını kullanır; Google ID token'ı hafıza API'sine gönderilmez. Eski gateway client token'ı bu akışta kullanılmaz.
- Yerel bekleyen outbox kayıtları UUID ile `POST /v1/memories` uç noktasına gönderilir. Kayıt yalnızca sunucunun 2xx yanıtı ve döndürdüğü UUID doğrulandıktan sonra kuyruktan çıkarılır. 409 çakışmasında kayıt yerelde beklemeye devam eder.
- Senkronizasyon sonrasında `GET /v1/memories` ile sunucu kayıtları alınır. Yeni UUID'ler yerel listeye eklenir; aynı UUID farklı içerikteyse yerel kayıt korunur ve çakışma sayılır.
- 401 yanıtında refresh token ile oturum bir kez yenilenir; yeni oturum Android Keystore kasasına yazılmadan tekrar istek yapılmaz. Yenileme veya ağ isteği başarısız olursa yerel outbox korunur.
- Senkronizasyon Google oturumu yüklendiğinde ve yeni yerel hafıza kaydı eklendiğinde tetiklenir. Oturum yoksa ağ senkronizasyonu başlamaz.
- Hafıza içeriği sunucuya JSON metni olarak `content` alanında (title/detail), `type=manual` ile gönderilir. Sunucu API şeması değiştirilmedi.
- Silme tombstone/uzlaştırma bu PR kapsamına alınmadı; bu nedenle mevcut yerel silme işlemi daha önce sunucuya aktarılmış bir kaydı uzaktan silmez. Bu davranış ayrı bir tasarım kararı gerektirir.
- Gerçek Google hesabı, canlı D1, Cloudflare secret'ları, staging ve cihaz testi yapılmadı. Migration uygulanmadı, kaynak/secret/deployment oluşturulmadı ve telefondaki kurulum değiştirilmedi.
- CI/APK doğrulaması PR açıldıktan sonra yapılacak; sonuç burada güncellenecek.

- İlk tam CI doğrulaması, head `29ba461cdd45c10f3d76a20411a101cb93cf4e72` üzerinde GitHub Actions run #371 (ID `50481659128`) ile tamamlandı: Worker testleri başarılı, Android unit testleri başarılı, debug APK derlemesi başarılı, APK imza doğrulaması başarılı ve artifact yüklemesi başarılı. Bu sonuç PR açılmadan önce alınmıştır.


## Staging hazırlığı — 19 Aralık 2026

- Kullanıcı yalnız staging ortamında ayrı D1 oluşturulması, `0001` ve `0002` migration'larının uygulanması, staging Worker dağıtımı ve staging secret yapılandırılması için açık onay verdi.
- Bu oturumda Cloudflare hesabına işlem yapabilen yetkili bir connector bulunmadı; Cloudflare kaynakları oluşturulmadı, migration uygulanmadı, secret yazılmadı ve deployment yapılmadı.
- `backend/cloudflare-worker/wrangler.toml` mevcut durumda yalnız varsayılan Worker/AI binding tanımını içeriyor; `env.staging` yapılandırması ve D1 binding henüz yok.
- Staging için gerekli değişkenler: `DB` D1 binding; `AI` Workers AI binding; `GOOGLE_WEB_CLIENT_ID`, `LALA_SESSION_ISSUER`, `LALA_SESSION_AUDIENCE`; secret olarak `LALA_SESSION_SECRET` ve legacy `LALA_CLIENT_TOKEN`.
- `docs/STAGING_DEPLOYMENT_RUNBOOK.md` staging kaynaklarının ayrıştırılması, migration sırası, secret adları, OAuth/Android eşleşmesi, dağıtım ve geri alma kontrollerini belgeler. Gerçek D1 kimliği Cloudflare tarafından kaynak oluşturulunca atanacağından config'e uydurma ID yazılmadı.
- CI #374 (push, run ID `50482444827`) ilk denemede Maven Central HTTP 429 nedeniyle başarısız oldu; ikinci deneme (attempt 2) 19 Aralık 2026 tarihinde başarılı tamamlandı. Worker testleri, Android unit testleri, debug APK derlemesi, APK imza doğrulaması ve artifact yüklemesi geçti.
- PR-B2 merge commit: `fcc5b17cbdd64d910198138cf7fc946e701fd402`. Gerçek D1/Google/Android cihaz bütünleşik testi yapılmadı.
- Sonraki adım: staging runbook PR'ı için CI doğrulaması; Cloudflare yetkili bağlantısı sağlandığında yalnız staging kaynaklarının oluşturulması ve uygulanması. Üretim ortamına dokunulmayacak.

- PR #25 açıldıktan sonra dokümantasyon değişiklikleri incelendi: secret listesi iki gerçek Worker secret'ı (LALA_CLIENT_TOKEN, LALA_SESSION_SECRET) olacak şekilde düzeltildi; Google Web Client ID ve session issuer/audience non-secret staging vars olarak tanımlandı. PR #25 CI sonucu ayrıca doğrulanacak.


## Doğrulanmış güncel durum — 19 Aralık 2026 (PR #25 sonrası)

- PR #19, #20, #21, #22, #23, #24 ve #25 birleştirilmiştir. Güncel entegrasyon dalı: `feature/d1-persistent-memory`; PR #25 merge commit'i: `eec468b25320a1039b9c77e864c3fc71abc119bb`.
- PR #24 ile Android yerel outbox senkronizasyonu eklendi. PR #25 ile staging dağıtım runbook'u eklendi. Eski bölümlerde PR-F/PR-D/PR-E/PR-B2 için görünen “sıradaki görev” ve “onay bekliyor” ifadeleri tarihsel kayıttır; tamamlanmış PR'ları açık iş olarak yorumlamayın.
- **Staging hâlâ kurulmadı.** Kullanıcının staging-only onayı mevcut olmakla birlikte, bu çalışma oturumunda Cloudflare hesabında D1/Worker oluşturma, secret yazma veya deployment yapma yetkili bağlantısı bulunmuyor. Plugin kataloğunda Cloudflare Workers/D1 sağlayıcısı da bulunamadı. Bu nedenle D1 kaynakları oluşturulmadı, migration 0001/0002 uygulanmadı, secret yazılmadı ve Worker dağıtılmadı. Üretime dokunulmadı.
- Staging için gerekli sıradaki teknik bağımlılık Cloudflare hesabına yetkili bağlantıdır. Erişim sağlandığında mevcut staging onayı kapsamında yalnız staging kaynakları ele alınacak; üretim işlemi için ayrı onay gerekecektir.
- PR #24 sonrası CI #374 ilk denemede Maven Central HTTP 429 nedeniyle başarısız oldu; failed-job retry attempt 2 başarılı tamamlandı. PR #25 push CI run ID `50482887793` başarılı; PR event CI run ID `50482889905` Maven Central HTTP 429 nedeniyle başarısız oldu. Bu iki sonuç birbirine karıştırılmamalıdır.
- PR #25 runbook'u staging Worker `lala360-staging`, D1 `lala360-staging`, binding `DB`, Workers AI binding `AI`, non-secret vars ve iki staging secret'ını tanımlar. D1 ID, gerçek kaynak oluşturulmadan belirlenemez; placeholder bilerek korunmuştur.
- Android CI debug sertifika SHA-256 parmak izini yazdırıyordu; Google Android OAuth kurulumu için gerekli SHA-1 görünmüyordu. Bu PR'da CI çıktısına SHA-1 de eklenecektir. Bu yalnızca debug sertifika bilgisidir; release signing key değildir.
- PR #22 Keystore token kasası ve PR #23 Google oturum yaşam döngüsü CI'da doğrulanmıştır; gerçek cihaz Keystore migrasyonu, Google OAuth konfigürasyonu ve canlı staging uçtan uca testi henüz yapılmamıştır.
- PR #24 senkronizasyonunda sunucudan silme/tombstone uzlaştırması kapsam dışıdır; yerel silme daha önce sunucuya aktarılmış kaydı uzaktan silmez. Bu davranış ayrı tasarım kararı gerektirir.
- Kullanıcının staging onayı D1 şema/migration uygulaması ve staging dağıtımı için geçerlidir; üretim kaynakları, üretim secret'ları, üretim OAuth veya kullanıcıya yayın için geçerli değildir.


## Staging D1 schema compatibility — 19 Aralık 2026

- Cloudflare erişimi yeniden bağlandı; hesap ve kaynaklar salt okunur olarak doğrulandı. Üretim Worker'ı `lala360` üzerinde değişiklik yapılmadı.
- Mevcut staging Worker: `lala360-staging`, adresi `https://lala360-staging.volkann-tekcann.workers.dev`; kaynak GitHub `staging` dalı ve `backend/cloudflare-worker/wrangler.staging.toml` yapılandırması.
- Worker'ın `DB` binding'i yalnız `lala360-memory-staging` D1 veritabanına bağlıdır (ID: `26305032-dcaf-45d0-9039-fab9081d4d72`). Bu hesapta yalnız bu D1 veritabanı listelenmiştir.
- Salt okunur D1 incelemesi: uygulama tabloları yalnızca `memories`; eski şema `id TEXT PRIMARY KEY` kullanıyor ve güncel API'nin beklediği `PRIMARY KEY (user_id, id)` ile uyumlu değil. `memories` satır sayısı 0. `auth_login_challenges` ve `auth_refresh_tokens` tabloları henüz yok.
- Mevcut staging Worker'da `AI_MODEL`, `LALA_SESSION_ISSUER`, `LALA_SESSION_AUDIENCE`, `LALA_SESSION_SECRET` mevcut. `LALA_CLIENT_TOKEN` ve `GOOGLE_WEB_CLIENT_ID` mevcut değil; secret değerleri görüntülenmedi veya kaydedilmedi.
- Kullanıcı 19 Aralık 2026 tarihinde yalnız `lala360-memory-staging` içindeki eski `memories` tablosunu veri koruyarak `(user_id, id)` bileşik anahtarına yükselten `0003` migration'ına açık onay verdi. Bu onay production için geçerli değildir.
- PR #27 adayı: `0003_upgrade_legacy_memories.sql` tabloyu yeniden adlandırır, aynı kayıtları yeni kısıtlı şemaya kopyalar, eski tabloyu kopyalama sonrasında kaldırır ve kullanıcı/tarih indeksini yeniden kurar. `DELETE` veya `TRUNCATE` kullanılmaz. CI için migration güvenlik regresyon testleri eklendi.
- Migration henüz Cloudflare'a uygulanmadı; PR açılmadan önce CI ve APK doğrulaması bekleniyor. `0001` ve `0002` migration'larının da staging'e sıralı uygulanması, migration geçmişi ve tablo şeması kontrol edildikten sonra yapılacak. Google OAuth Client ID ve legacy client token yapılandırması hâlâ eksik.
- Sıradaki adım: PR #27 CI başarılı olursa tam değişen dosya listesi ve CI sonucu kullanıcıya sunulacak; kullanıcı onayı gelmeden merge yapılmayacak. Merge sonrası yalnız staging D1 migration'ları ve Worker hazırlığı devam edecek.

## 2026-12-26 — PR-B3a: D1 kalıcı hafıza silme defteri

- Çalışma dalı: `feature/b3-d1-memory-deletion-ledger`; hedef dal `feature/d1-persistent-memory`.
- PR-B2'nin açık bıraktığı uzak silme eksikliği için hesap kapsamlı `memory_deletions` defteri eklendi. Defter yalnız `user_id`, `memory_id` ve `deleted_at` tutar; silinen notun metni saklanmaz.
- `DELETE /v1/memories/:id` işlemi D1 batch içinde önce silme işaretini kaydeder, ardından içerik satırını siler. Tekrar DELETE idempotenttir.
- GET ve PUT silinmiş kayıtları dışlar; POST aynı kullanıcı/UUID için silinmiş kaydı yeniden oluşturmaya çalışırsa HTTP 409 `MEMORY_DELETED` döner. Aynı UUID başka hesapta bağımsız kullanılabilir.
- Migration `0004_memory_deletions.sql` eklendi. SQLite uyumluluk testi migration sırasını, idempotent silmeyi, yeniden oluşturma engelini ve hesap izolasyonunu kontrol eder. Worker testleri sentetik D1 taklidiyle çalışır.
- Bu PR yalnız entegrasyon dalındaki kod ve migration hazırlığıdır. Gerçek staging/production D1 migration'ı uygulanmadı; Worker dağıtımı, secret veya canlı veri değişikliği yapılmadı.
- CI run #772 (ID `51852047608`, commit `7b0182db798d86ba1a02e5b28ddfb3f317e83fea`) başarıyla tamamlandı: Worker testleri (45 test), SQLite migration/silme defteri kontrolleri, Android unit testleri, debug APK derlemesi, APK imza doğrulaması ve artifact yüklemesi başarılı. APK artifact ID `17874416138` (`lala360-debug-apk`); SHA-256 `643da37318d14fb079fb598b48316a39affc7df69c2a2ac80cf4d548b5a16666`.
- Bu CI yalnız entegrasyon kodunu doğrular; gerçek D1 migration'ı, staging/production Worker dağıtımı ve canlı veri değişikliği yapılmadı.
- Sonraki küçük iş: Android outbox'a DELETE operasyonunu eklemek, oturumla `DELETE /v1/memories/:id` göndermek ve sunucu onayı gelene kadar tombstone'u cihazda korumak. Bu PR Android senkronizasyonunu henüz değiştirmez.

## 2026-12-26 — PR-B3b: Android kalıcı silme outbox'ı

- Çalışma dalı: `feature/b3b-android-delete-outbox` → hedef `feature/d1-persistent-memory`.
- Android outbox işlemleri `UPSERT` ve `DELETE` olarak türlendirildi. Eski `LALA_OUTBOX_V1` satırları geriye dönük olarak `UPSERT` kabul edilir; yeni kayıtlar V2 biçiminde yazılır.
- Yerel silme, içeriksiz tombstone'u aynı SharedPreferences commit'i içinde hafızanın kaldırılmasıyla birlikte kuyruğa alır. Kuyruk doluysa yerel silme reddedilir; sunucudaki eski kaydın sahipsiz kalmasına izin verilmez.
- Senkronizasyon, Lala360 access token ile `DELETE /v1/memories/{id}` çağırır. Yalnızca 2xx yanıtı tombstone'u onaylar; 401'de mevcut güvenli session refresh akışı kullanılır, diğer hatalarda işlem başarısız olur ve kuyruk cihazda kalır.
- GET birleştirmesi, aynı eşitleme paketindeki DELETE UUID'lerini filtreler; gecikmiş sunucu listesi silinen notu geri getiremez. Ana ekrandaki onaylama, yalnızca sunucudan dönen aynı outbox işlem snapshot'ını kaldırır; aynı UUID için daha sonra eklenmiş yeni işlem korunur.
- JSON yedekleme DELETE tombstone'larını içerik taşımadan saklar. Eski yedeklerde operation alanı bulunmadığında kayıtlar UPSERT olarak yorumlanır.
- Sentetik testler: V1 uyumluluğu, V2 round-trip, aynı UUID'de DELETE'in UPSERT'i geçersiz kılması, snapshot yarış koşulu, DELETE auth/401 retry, başarısız silmede tombstone koruma, gecikmiş GET ile resurrection engeli ve yedek uyumluluğu.
- Bu PR yalnız Android kodu/testi ve durum belgesidir. D1 migration, Worker dağıtımı, Cloudflare secret veya canlı veri değişikliği yapılmaz.
- CI/APK doğrulaması PR öncesinde çalıştırılacak; merge için ayrı kullanıcı onayı beklenecektir.


## PR #123 merge doğrulaması — 26 Aralık 2026

- PR #123 (`feat(memory): add Android delete outbox`) kullanıcı onayıyla `feature/d1-persistent-memory` dalına squash-merge edildi. Merge commit: `4e9bfc45005fbe9073872e842006d043f5ea6adc`.
- PR öncesi GitHub Actions Android CI başarılı: Worker testleri, SQLite D1 migration/silme defteri kontrolleri, Android unit testleri, debug APK derlemesi, APK imza doğrulaması ve artifact yüklemesi geçti.
- Cloudflare check'i ayrı `volkan-os` Worker'ı için başarısız oldu ve `Not deployed` olarak raporlandı; Lala360 Worker dağıtımı yapılmadı. Branch protection endpoint'i entegrasyon erişimi nedeniyle okunamadı; GitHub merge API PR'ı kabul etti.
- PR #123 ile Android outbox `UPSERT`/`DELETE` işlemlerini, geriye uyumlu V1/V2 serileştirmeyi, authenticated DELETE senkronizasyonunu, tombstone korumasını ve backup/restore uyumluluğunu kapsar.
- D1 migration uygulanmadı; staging/production Worker dağıtımı, secret değişikliği veya telefondaki kurulu uygulamaya müdahale yapılmadı.
- Sonraki teknik iş: kalıcı hafıza akışında staging öncesi bütünleşik doğrulama ve kalan güvenlik/yarış koşulu kontrollerini ele almak. Staging migration ve dağıtım ayrı onay kapısında kalır.

## 2026-12-27 — PR #134: Worker oturum iddiaları fail-closed regresyonları

- PR #134: https://github.com/volkanntekcann-creator/lala360/pull/134 — kullanıcı onayıyla squash-merge edildi.
- Merge commit: `61ccf6f760dbca2bff95eff2a8a2b030d81e6f31`.
- Çalışma dalı: `test/session-claims-fail-closed` → `feature/d1-persistent-memory`.
- Yalnız test dosyası ve bu durum belgesi değişti. Test-only regresyonlar; süresi dolmuş token, yanlış issuer, yanlış audience, gelecekte etkinleşecek `nbf`, izin verilenden uzun token ömrü ve eksik session secret yapılandırmasını kapsar. Eksik yapılandırmada API'nin 503 `AUTH_NOT_CONFIGURED` döndürdüğü ve DB erişimi yapmadığı doğrulanır.
- GitHub Actions CI run #52034560303 başarılı tamamlandı: Worker testleri, SQLite migration/silme defteri kontrolleri, Android unit testleri, debug APK derlemesi, APK imza doğrulaması ve artifact yüklemesi geçti.
- PR #134 üretim auth kodunu, D1 şemasını veya migration dosyalarını, canlı D1 verisini, secret'ları, deployment'ı ya da Android uygulama kaynak kodunu değiştirmedi. Canlı staging/production doğrulaması ve cihaz testi bu PR kapsamında yapılmadı.

## 2026-12-27 — Açık PR'ların CI ve dal durumu denetimi

- PR #128 CI run #850 (ID `52032917502`) başarılıdır. Worker testleri, D1/SQLite migration ve silme defteri kontrolleri, Android unit testleri, debug APK derlemesi, APK imza doğrulaması ve artifact yüklemesi geçti.
- PR #130 CI run #854 (ID `52033853623`) başarılıdır. Legacy `0003` migration'ının mevcut satırları ve Unicode içeriği koruması, bileşik `(user_id, id)` anahtarı ve hesaplar arası UUID izolasyonu test kapsamındadır.
- PR #131 CI run #858 (ID `52034269417`) başarılıdır. Silinmiş hafızanın GET/PUT/POST retry ile geri gelmemesi, tekrar DELETE idempotansı ve hesaplar arası tombstone izolasyonu test edilmiştir.
- Üç CI çalıştırmasının tüm build adımları başarılıdır: Worker, SQLite, Android unit testleri, debug APK, imza doğrulaması ve artifact upload.
- Bu üç PR hâlâ açıktır ve birleştirilmemiştir. 27 Aralık 2026 denetiminde PR #128 taban dalın 2 commit gerisinde/1 commit ilerisinde; PR #130 ve #131 ise 2 commit gerisinde/2 commit ilerisindedir. Üçünün ortak merge-base'i `a12f1063584e4c6b9937b5c6a43910ea449a486e`; güncel taban ucu PR #136 merge commit'i `73916f184d390eddbbafdd16235aa202b79258bd)'dir.
- GitHub bu denetimde üç PR için de `mergeable=false` bildirdi. Bu nedenle doğrudan merge yapılmayacak; önce ayrı dallar güncel tabana taşınmalı, değişiklikler ve CI yeniden doğrulanmalıdır.
- PR #131'in önceki durum notundaki “CI henüz çalıştırılmadı” ifadesi güncel değildir; run #858 başarılıdır. PR #130 açıklamasındaki “tam CI sonucu henüz doğrulanmadı” ifadesi de run #854 ile geçersiz kalmıştır.
- Bu denetim salt okunurdur; D1 migration, Worker deployment, secret değişikliği veya cihaz işlemi yapılmamıştır.


## PR #125 ve PR #126 merge doğrulaması — 27 Aralık 2026

- PR #125 (`docs: record Android delete outbox merge`) kullanıcı onayıyla `feature/d1-persistent-memory` dalına squash-merge edildi. Merge commit: `9b4af04337b06faffac139ddd81f130e81e05074`.
- PR #126 (`test(memory): cover Android delete sync contract`) kullanıcı onayıyla aynı dala squash-merge edildi. Merge commit: `a12f1063584e4c6b9937b5c6a43910ea449a486e`.
- PR #126, Android DELETE akışında authenticated endpoint/access token kullanımını, 401 sonrası session refresh/retry davranışını, başarısız DELETE durumunda tombstone'un outbox'ta korunmasını ve gecikmiş GET yanıtının silinmiş kaydı geri getirmemesini doğrulayan dört regresyon testi ekler.
- PR #126 CI run #51992508959 ve tekrar run #51992530767 başarılı tamamlandı. Worker testleri, D1 migration/deletion-ledger SQLite kontrolleri, Android unit testleri, debug APK build, APK signature verification ve artifact upload adımları başarılıdır.
- Bu iki PR kapsamında canlı D1 migration'ı uygulanmadı; Cloudflare Worker deploy edilmedi; secret veya production ayarı değiştirilmedi; telefondaki kurulu uygulamaya müdahale edilmedi.
- PR #126 kapsamı test-only'dir; Android üretim kodu değiştirilmemiştir. Gerçek cihazda DELETE senkronizasyon testi ayrıca doğrulanmalıdır.


## PR #130 — Legacy D1 migration koruma testi (yeniden tabanlandı, 27 Aralık 2026)

- Eski PR #130 dalı güncel tabanın gerisinde kaldığı için değişiklikler yeni bir dalda, PR #139 merge commit'i `aaa53fcbb778327a1216367ea8cc9759a7111e79` üzerinden yeniden hazırlandı.
- Yalnızca `backend/cloudflare-worker/test/migrations_sqlite_test.py` dosyasına test eklendi. Test, eski tekil-ID şemasındaki iki hesabın kayıtlarını (Türkçe/emoji dahil) `0003_upgrade_legacy_memories.sql` ile taşır; tüm alanların korunduğunu, eski tablonun kaldırıldığını, bileşik `(user_id, id)` anahtarını ve hesaplar arası aynı UUID kullanımını doğrular.
- Bu çalışma test-only'dir. Migration dosyası, canlı D1 verisi, Worker kodu/dağıtımı, secret'lar ve Android uygulama kaynakları değiştirilmez.
- Yeni PR CI'si Worker testleri, SQLite migration/silme defteri kontrolleri, Android unit testleri, debug APK derlemesi, APK imza doğrulaması ve artifact yüklemesi için çalıştırılacaktır. CI tamamlanmadan merge talep edilmeyecektir.
- Eski PR #130 açık kalır; yeni PR ve CI doğrulaması tamamlandıktan sonra eski PR'ın kapatılması ayrıca değerlendirilecektir.


## 2026-12-27 — PR #141: tombstone yeniden canlanma ve hesap izolasyonu testleri

- PR #131'in test değişiklikleri, PR #140 merge commit'i `cf57bfbf42087232f1ab95fe838ecb7c321987ba` taban alınarak yeni ve güncel bir dalda yeniden hazırlandı.
- `backend/cloudflare-worker/test/memory_api.test.js` içine sentetik Worker/D1 regresyonları eklendi: silinen not GET ile görünmez; PUT ile değiştirilemez; aynı kullanıcıda POST retry ile yeniden oluşturulamaz (409 `MEMORY_DELETED`); tekrar DELETE ilk tombstone zamanını korur.
- Ayrı hesap izolasyonu testi, user-b hesabındaki tombstone'un user-a hesabının aynı UUID'yi oluşturmasını engellemediğini doğrular.
- Değişiklik test-only'dir. Worker üretim kodu, migration/şema, canlı D1, secret, deployment ve Android uygulama kaynakları değiştirilmedi.
- CI run #858 eski PR #131 dalında daha önce başarılıydı; bu yenilenmiş dal için tam Worker/SQLite/Android/APK CI sonucu ayrıca doğrulanacaktır.
- Eski PR #131 açık kalır; yeni PR ve doğrulama tamamlandıktan sonra kapatılması ayrıca değerlendirilecektir.
- PR #140, kullanıcı onayıyla squash-merge edildi: `cf57bfbf42087232f1ab95fe838ecb7c321987ba`. PR #140 CI run #905 başarılıdır.


## 2026-12-27 — PR #140/#141 merge sonrası durum güncellemesi

- PR #140 legacy D1 migration koruma regresyon testi kullanıcı onayıyla squash-merge edildi. Merge commit: `cf57bfbf42087232f1ab95fe838ecb7c321987ba`. CI run #905 (ID `52051907662`) başarılıdır: Worker testleri, D1/SQLite migration kontrolleri, Android unit testleri, debug APK derlemesi, APK imza doğrulaması ve artifact yüklemesi geçti.
- PR #141 tombstone yeniden canlanma ve hesap izolasyonu regresyon testleri kullanıcı onayıyla squash-merge edildi. Merge commit: `57fbafcb80f982901889df3972a9b68d7950f9f2`. CI run #923 (ID `52128332325`) başarılıdır: Worker testleri, D1/SQLite migration ve silme defteri kontrolleri, Android unit testleri, debug APK derlemesi, APK imza doğrulaması ve artifact yüklemesi geçti.
- PR #140 yalnız `backend/cloudflare-worker/test/migrations_sqlite_test.py` ve `DURUM.md` dosyalarını; PR #141 yalnız `backend/cloudflare-worker/test/memory_api.test.js` ve `DURUM.md` dosyalarını değiştirdi. Her iki PR test/dokümantasyon kapsamındadır.
- Eski PR #130, PR #140 ile; eski PR #131, PR #141 ile aynı test değişikliklerini taşıyan, güncel tabanın gerisinde kalmış PR'lardı. PR #128'in dokümantasyon içeriği de mevcut #125/#126 merge kaydıyla örtüşüyordu. Kullanıcı onayıyla 27 Aralık 2026 tarihinde PR #128, #130 ve #131 kapatıldı; hiçbiri merge edilmedi.
- Canlı D1 migration uygulanmadı; staging/production Worker dağıtımı, secret değişikliği, canlı veri değişikliği veya cihazdaki uygulamaya müdahale yapılmadı.
- PR #128, #130 ve #131 kullanıcı onayıyla kapatıldı; kapatma işlemleri kod, dal veya canlı ortam değişikliği yapmadı.
- Sıradaki teknik adım: staging öncesi bütünleşik doğrulama kapsamını ele almak.


## 2026-12-27 — Android hafıza senkronizasyonu açık izin kapısı

- Çalışma dalı: `feature/memory-sync-consent-integration` → hedef `feature/d1-persistent-memory`.
- Kalıcı hafıza senkronizasyonu, sohbet yanıtlarında hafıza notlarını kullanma izninden ayrı bir kullanıcı iznine bağlandı. Yeni kurulumlarda izin varsayılan olarak kapalıdır.
- Senkronizasyon yalnızca oturum açık, kullanıcı açıkça izin vermiş ve yerel hesap bağı etkin Lala360 oturumunun kullanıcı kimliğiyle birebir eşleşiyorsa çalışır. Hesap kimliği karşılaştırması büyük/küçük harfe duyarlıdır; farklı hesap için otomatik aktarım yapılmaz.
- İzin ve hesap bağı SharedPreferences içinde saklanır. İzin kapatıldığında hesap bağı korunur; başka hesaba otomatik yeniden bağlama yapılmaz. Daha önce sunucuya gönderilmiş kayıtlar bu anahtarla silinmez.
- Her HTTP isteğinden önce izin ve hesap bağı yeniden kontrol edilir. Devam eden senkronizasyon sırasında izin kapatılırsa sonraki istek ve 401 yenileme tekrarı durdurulur; onaylanmamış outbox işlemleri cihazda kalır.
- Ayarlar ekranına ayrı senkronizasyon izni anahtarı ve hesap uyuşmazlığı uyarısı eklendi. Yerel not ekleme/silme ve yedekleme davranışı izin kapalıyken de cihaz üzerinde sürer. Bu anahtar yalnız kalıcı hesap senkronizasyonunu yönetir; sohbet yanıtlarında hafıza bağlamı kullanımı ayrı bir izin kapsamıdır.
- Sentetik birim testleri: oturum/izin/hesap bağı fail-closed kararları, boş kimlikler, büyük-küçük harf uyuşmazlığı ve aktarım ortasında iznin kapatılması.
- Bu PR yalnız Android uygulama/test kodu ve `DURUM.md` değiştirir. Worker üretim kodu, D1 şeması/migration, canlı veri, secret, Cloudflare deployment ve cihazdaki kurulu uygulama değiştirilmez.
- `main` ile kalıcı hafıza entegrasyon dalı arasında 128 commit gerilik ve 35 commit ilerilik bulunduğundan, ilgisiz 128 commit bu dala topluca taşınmadı. Bu PR izole biçimde kalıcı hafıza entegrasyon dalını hedefler; `main` ile nihai uzlaştırma ayrı bir görevdir.
- PR öncesi CI/APK sonucu henüz doğrulanmadı; merge için ayrı kullanıcı onayı beklenecektir.
