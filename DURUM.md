# LALA360 DURUM RAPORU

Son güncelleme: 19 Aralık 2026 — PR #18 merged; D1 entegrasyon dalı oluşturuldu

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
- `feature/persistent-memory-backend` dalı mevcut.

## Yeni teknik plan (19 Aralık 2026)
- **PR #18 – Kalıcı hafıza mimari karar ve uygulama planı:** Açık; yalnızca `docs/PERSISTENT_MEMORY_DECISION_PLAN.md` ve `DURUM.md` dokümantasyonu. Mimari seçenekler, maliyet/işletim/ölçek/backup, auth/refresh, gizlilik/KVKK, ortak hata düzeltmeleri ve merge öncesi kapılar belgelendi. Head commit için GitHub Actions run görünmüyor; APK build dokümantasyon-only değişiklik için uygulanabilir değil.
- Kullanıcının ilettiği Claude bağımsız denetim özeti dikkate alındı. Ham Claude raporu bu çalışma alanında bulunmadığından, Claude'ye atfedilen ek bulgular kullanıcının aktardığı beş maddeyle sınırlı.
- PR #10 ve #13 açık; hiçbir mimari seçilmedi, DB oluşturulmadı, şema değiştirilmedi, PR merge edilmedi, staging/production dağıtımı yapılmadı.
- PR #17 ve #18 ikisi de `DURUM.md` değiştiriyor. PR #17 merge edilirse PR #18'in bu dosyası ana dala göre yeniden güncellenip kontroller tekrarlanmalı.
- Önerilen ortak düzeltmeler ayrı küçük PR'lar: PR-A form/yerel outbox güvenliği; PR-B UUID/idempotent aktarım; PR-D Android Keystore token storage. PR-C `default` owner fallback'ini yalnızca PR #10 seçilirse kaldırır. PR-E auth/refresh; PR-F encryption/audio retention; PR-G export/delete/audit.
- Kullanıcı Cloudflare Worker + D1 mimarisini (A) seçti. KVKK yurt dışı aktarım incelemesi genel yayın öncesi zorunlu kapıdır.

## Sıradaki görev
1. Kullanıcı A (Cloudflare Worker + D1) veya B (FastAPI + PostgreSQL) mimarisini seçsin; bu karar verilmeden backend'e özgü kod/şema değişikliği yok.
2. Seçimden sonra PR-A, PR-B ve PR-D'yi ayrı küçük PR'lar olarak hazırla; PR-B için mevcut id alanının yeterliliğini kontrol et, yeni şema gerekiyorsa önce açık onay al.
3. PR #10 seçilirse PR-C; her iki seçenekte gerçek auth ve refresh için PR-E.
4. Gizlilik, export/delete/audit ve ses veri saklama için PR-F/PR-G; KVKK hukuk/uyum incelemesi.
5. Merge öncesi legacy `/chat`, package/signature, güncel CI, Cloudflare preview ve gerçek DB staging kapılarını tamamla.
6. Kalıcı hafıza kararlı hale geldikten sonra ses tetikleme ve uyarı motoruna geç.

## Açık riskler / sorular
- PR #10 ve PR #13 farklı kalıcı hafıza altyapıları öneriyor. Tek mimari seçilmeden ikisini birden üretime almak veri tutarlılığı ve bakım karmaşası yaratabilir.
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
- Kalıcı hafıza yığını: Cloudflare Worker + D1 mi, FastAPI + PostgreSQL mi?
- Gerçek kullanıcı girişi: Google Credential Manager, Firebase email-link veya başka sağlayıcı mı?
- Şifreleme/anahtar yönetimi, ses saklama, veri dışa aktarma/silme ve log saklama politikası.
- PR #10 / PR #13 arasında kalıcı hafıza mimarisi seçimi ve buna bağlı veritabanı/hafıza modeli kararı.
- İlgili PR'ların birleştirilmesi.
- Herhangi bir staging/production dağıtımı veya kullanıcıya sürüm yayınlama.

## Onaylanan uygulama kararı ve yetki sınırları
- Mimari: Cloudflare Worker + D1. PR #10 (FastAPI/PostgreSQL) reddedildi; PR #13 main'e merge edilmeyecek, yalnız doğrulanmış bileşenleri aktarılacak.
- PR #17 birleştirildi: `04c9838dd99190280247a31a1a52b90f67a41327`.
- PR #18 bu kararı ve yürütme kapılarını belgeleyen dokümantasyon PR'ıdır.
- Kod dalı: `feature/d1-persistent-memory`, güncel main tabanlı. PR-A, PR-B, PR-D, PR-E ayrı ve sıralı; bir önceki incelenip entegrasyon dalına alınmadan sonraki açılmaz.
- PR-E: ilk sürümde yalnız Google Credential Manager; backend ID token doğrulaması yapar. `user-a/user-b` test issuer üretim koduna taşınmaz. Firebase/e-posta girişi sonraki aşamadır.
- PR-C kapsam dışı. Per-user ayrı encryption key ertelendi. İlk sürüm öncesi PR-A/B/D/E + backup/restore provası + yerel hafıza taşıma testi gerekir. Genel yayın öncesi PR-G + KVKK metinleri gerekir.
- Üretim Worker'ına dokunulmaz; yeni sürüm ayrı staging Worker'da çalışır. Staging kaynağı, migration, dağıtım ve her şema değişikliği için ayrı açık onay gerekir.
- APK imzası debug/release olarak kanıtlanacak. Sabit release keystore önerisi ve iki konumlu şifreli yedekleme planı hazırlanacak; kullanıcı onayı olmadan anahtar üretilmeyecek.
- Her PR, staging ve APK için geri alma planı ve mevcut telefondaki yerel hafızanın kayıpsız taşınma testi zorunludur.

## Güncel yürütme durumu
1. PR #18 squash merge edildi; commit `3162ea74eaaabf2aa8a3e906cb28542379b79c22`.
2. `feature/d1-persistent-memory` dalı güncel `main` üzerinden oluşturuldu.
3. PR #13 denetiminde D1 CRUD kodu ve kullanıcı-scope sorguları bulundu; ancak migration şema değişikliğidir ve ayrı onay olmadan aktarılmayacak.
4. PR #13'ün API'si legacy `/chat` sözleşmesini kaldırıyor, Android test APK'sı `com.lala360.app.installtest` paketini kullanıyor ve create endpoint'i istemci UUID'sini kabul etmeyip sunucuda yeni UUID üretiyor. Bu nedenle PR #13 doğrudan taşınmayacak.
5. Test issuer üretim koduna taşınmayacak. Staging/production kaynakları, migration ve dağıtım yapılmadı.
6. Sıradaki teknik iş PR-A: form kaybını önleme ve yerel pending/outbox. Önce mevcut main uygulama sözleşmesi korunarak küçük kapsamlı uygulanacak.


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
- Yeni dalın CI/APK sonucu henüz bilinmiyor. PR açılmayacak; tüm testler ve debug APK build/signature verification başarılı olana kadar bekleniyor.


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
- **PR-B1 çalışma dalı:** `feature/b1-d1-idempotent-api`; entegrasyon hedefi `feature/d1-persistent-memory`. Henüz PR açılmadı.
- B1 kapsamı: JWT doğrulamalı `/v1/memories` API'si; kullanıcı kimliği yalnız doğrulanmış JWT `sub` claim'inden alınır; UUID biçim doğrulaması; idempotent create; aynı kullanıcı + UUID + farklı içerikte 409; GET/PUT/DELETE sorguları kullanıcı kapsamlı; legacy `/chat` rotası ayrı ve korunmuş.
- Şema önerisi kullanıcı tarafından onaylandı, ancak migration henüz hiçbir D1 veritabanında çalıştırılmadı: `PRIMARY KEY (user_id, id)`, `content` en fazla 10.000 Unicode code point, `type` en fazla 64 Unicode code point. API UUID biçimini doğrular.
- Migration ve açıkça yıkıcı rollback SQL dosyaları yalnız kaynak koduna eklendi; staging/production D1 kaynakları oluşturulmadı, migration uygulanmadı, secret yazılmadı ve deployment yapılmadı.
- B1 yerel/CI testleri in-memory D1 test double ve test sürecinde imzalanan JWT'lerle çalışır; canlı Cloudflare kaynağı kullanmaz. Eşzamanlı tekrar testi gerçek D1 concurrency kanıtı değildir; bütünleşik staging testi ayrı onay kapısında kalır.
- Sıradaki sıra: B1 test/CI ve PR → D (Keystore) → E (Google auth/session) → B2 (Android sync) → bütünleşik staging testi. Release keystore ve Google OAuth istemcisi hazırlığı planlanacak; anahtar üretimi, OAuth konsol değişikliği, staging kaynağı, migration ve deployment için mevcut onay verilmiş değildir.
