# 2027-01-01 — PR #199 merge sonrası doğrulama ve takip

- **PR #199:** Merge edildi. PR: https://github.com/volkanntekcann-creator/lala360/pull/199.
- **Main merge commit:** `3ea8d78d96166127b8cbfdfa415cb25813c230a9`. Merge yöntemi merge commit'tir; ebeveyn sırası main `605cb4e4db9ad0cb5b2634df59608f3f5c56e135` (1. ebeveyn), PR head `1bcc052f5d67df159da5885ccbca12733ab525cc` (2. ebeveyn). PR dalındaki 13 özgün commit korunmuştur.
- **Merge öncesi CI kanıtı:** Android CI #1455 ve Maintenance Watchdog #390, PR head `1bcc052f5d67df159da5885ccbca12733ab525cc` üzerinde başarılıdır. Bu kayıtlar merge commit CI'sinden ayrı tutulur.
- **Merge sonrası CI kanıtı:** Android CI #1456, merge commit `3ea8d78d96166127b8cbfdfa415cb25813c230a9` üzerinde `completed / success` olarak doğrulandı: https://github.com/volkanntekcann-creator/lala360/actions/runs/53089746741.
- **Açık takip — gerçek D1 eşzamanlılık testi:** Henüz gerçek Cloudflare D1 üzerinde eşzamanlı izin iptali testi yapılmadı. Mevcut POST/PUT yarış kanıtı sentetik fake-D1 testleri ve atomik SQL kod incelemesidir; canlı D1 testi olarak yorumlanmamalıdır. Pilot öncesi staging doğrulaması gerekir.
- **Açık takip — L-04 bekleyen UPSERT davranışı:** İzin kapalıyken yerel outbox'ta kalan UPSERT kayıtlarının izin yeniden açıldığında gönderilmesi ürün/gizlilik davranışı olarak ayrıca değerlendirilecek. PR #199 bu davranışı değiştirmedi.
- **Açık takip — Issue #202:** `volkan-os` Workers Builds hatası ayrı issue olarak takip ediliyor; PR #199'un başarılı Android/Worker CI kanıtıyla karıştırılmamalıdır.
- **Dağıtım/yayın:** PR merge işlemi dışında deployment, canlı D1/Vectorize işlemi, migration, staging/production değişikliği veya kullanıcıya yayın yapılmadı.
- Bu üst kayıt, aşağıdaki PR #199 senkronizasyon notunun merge öncesi durum anlatımını günceller. Tarihsel not, merge öncesi işlem ve kanıtların kaydı olarak korunur.

---

## Tarihsel kayıt — PR #199 main senkronizasyonu (merge öncesi)



- Kullanıcı onayıyla güncel main `605cb4e4db9ad0cb5b2634df59608f3f5c56e135`, PR #199 dalındaki eski head `d8592ea9778d4b25e333c4c988d874d97cec7183` üzerine merge-commit yöntemiyle alınmıştır; rebase uygulanmamıştır.
- Senkronizasyon merge commit'inin ebeveynleri: PR dalı `d8592ea9778d4b25e333c4c988d874d97cec7183` (1. ebeveyn) ve main `605cb4e4db9ad0cb5b2634df59608f3f5c56e135` (2. ebeveyn). PR dalındaki 13 commit korunmuştur.
- Çakışma uzlaştırması: `backend/cloudflare-worker/src/v1.js` içinde PR #201'in iki izinli sohbet geçmişi kapısı korundu; PR #199'un fail-closed yazma izni kontrolü ve INSERT/UPDATE atomik izin koşulları aynı handler'a taşındı. `backend/cloudflare-worker/test/v1-worker.test.js` içinde iki PR'ın testleri birleştirildi; hiçbir test silinmedi veya kapsamı daraltılmadı. `DURUM.md` içinde L-01/L-05 güncel main kaydı ile PR #199 teknik ve yarış testi kayıtları birlikte korundu.
- Birleşik sentetik regresyonlar: istemci+sunucu izinleri açıkken assistant geçmişi ve yazma; sunucu izni kapalıyken assistant geçmişinin düşmesi ve yazmanın 403 ile engellenmesi; istemci izni kapalıyken assistant geçmişinin düşmesi; D1 izin okuması hatasında user-only sohbet ve yazmanın 503 ile engellenmesi.
- İzin iptali yarışları POST ve PUT için testle kanıtlanmıştır: atomik D1 INSERT/UPDATE koşulu yazma anında izni yeniden değerlendirir; iptal sonrası ara/kısmi kayıt oluşmaz. Canlı D1/Vectorize, migration, deployment ve gerçek kullanıcı verisi kullanılmamıştır.
- Yeni merge head üzerinde Worker testleri, statik kontrol, SQLite migration uyumluluğu, Android unit testleri, Debug APK ve imza doğrulaması CI tarafından yeniden çalıştırılacaktır. Sonuçlar PR açıklamasında kaydedilecek; eski CI #1414/#385 geçerli kanıt sayılmayacaktır.
- PR #199 draft ve merge edilmemiş durumda tutulur. Senkronizasyon onayı merge onayı değildir.

---

# 2027-01-01 — Güncel mimari referansı ve L-01 dokümantasyon kapanışı

## Güncel mimari referansı

- Lala360 geçiş mimarisindedir: Google JWT kullanan `/v1` akışı ve geriye dönük uyumluluk için korunan legacy `/chat` akışı depoda birlikte bulunur. Hedef, kullanıcı bazlı Google oturumu ve sunucu tarafında doğrulanan açık hafıza izniyle çalışan `/v1` akışıdır.
- Legacy Android istek oluşturucusu hafıza notları için boş liste ve kapalı izin değeri gönderir; Worker legacy geçmişinden yalnızca `user` rolündeki mesajları modele iletir. `assistant`, `system`, `tool` ve bilinmeyen roller düşürülür; yerel notlar ve eski assistant yanıtları bu yoldan modele aktarılmaz.
- L-05 Soru 1 ve 2 kapalıdır: legacy `/chat` yalnızca `user` geçmişini modele iletir; `/v1` assistant geçmişi hem istemci izni hem D1 sunucu izni açık/okunabilir olduğunda korunur. PR #201 kod ve regresyon testleri bu davranışı doğrular.
- Depodaki staging yapılandırması Google JWT, kullanıcı bazlı hafıza izni, D1, Vectorize, Workers AI ve rate-limit binding tanımlarını içerir. Canlı kaynakların bu yapılandırmayla birebir aynı olduğu ayrıca doğrulanmalıdır.
- Depodaki production `wrangler.toml` içinde D1 ve Vectorize binding tanımları yoktur. Cloudflare Dashboard'da ek binding bulunup bulunmadığı doğrulanmadı. D1 yokluğunda `/v1/chat` hafıza bağlamı olmadan sohbeti sürdürebilirken hafıza uç noktaları veritabanı kullanılamaz hatası verebilir.
- L-05 Soru 3 açıktır: yazma yolunun izin/D1 hatasında 503 vermesi ve sohbetin hafızasız devam etmesinin gerekçesi, kullanıcı maliyeti ve yeniden değerlendirme koşulları ayrı karar notunda belgelenecek.
- Hafıza durumu için `memoryStatus: active | disabled | unavailable` benzeri API alanı ve Android göstergesi P1 ürün şeffaflığı önerisidir. Henüz uygulanmış özellik değildir; API/uygulama değişikliği ve olası sözleşme etkileri için ayrı onay gerekir.

## Legacy kapatma kriteri

Google oturumlu sürüm pilot kullanıcılara ulaştırılıp Google giriş, oturumun korunması/yenilenmesi ve sohbet akışı pilot ortamında doğrulandığında legacy `/chat` uç noktasını kapatma ayrı bir kod/geçiş PR'ı olarak planlanacaktır. Bu dokümantasyon PR'ı legacy uç noktayı kaldırmaz.

## L-01 durumu ve kapsam

- L-01 teknik kanıt denetimi kullanıcı tarafından tamamlandı kabul edildi.
- Bu dokümantasyon değişikliği yalnızca `README.md` ve bu dosyanın güncel üst referans bölümünü kapsar; eski tarihsel kayıtlar silinmez.
- PR #200 diff'i, kullanıcı tarafından onaylanan mimari referans ve ifade hassasiyetleriyle karşılaştırıldı; kapsam yalnızca `README.md` ve `DURUM.md` üst referans bölümüdür. Bu diff incelemesiyle L-01 dokümantasyon kapsamı kapatıldı; PR merge kararı ayrı kullanıcı onay kapısıdır.

## Takip kayıtları

- **L-05 — Soru 1 ve 2:** Kapalı. Legacy `/chat` yalnızca `user` geçmişini modele iletir; `/v1` assistant geçmişi iki izin kapısına bağlıdır. PR #201 kod ve regresyon testleriyle doğrulanmıştır.
- **L-05 — Soru 3:** Açık. Yazmanın 503 ile durması ve sohbet okumanın hafızasız sürmesinin gerekçesi, kullanıcıya maliyeti ve kararın yeniden değerlendirme koşulları belgelenecek.
- **P1 — `memoryStatus`:** API durum alanı ve Android göstergesi önerisi açık; API sözleşmesi/uygulama değişikliği için ayrı onay bekliyor.
- **Issue #202:** `volkan-os` Cloudflare Workers Builds hatası ayrı pilot ön koşulu olarak açık; L-05 kod/CI doğrulamasından bağımsız takip edilir.
- **Kanıt etiketleri:** Yeni bulgular “kodda görüldü”, “testle kanıtlandı” veya “mimari varsayım” olarak etiketlenecek.

---

# 2026-12-31 — PR #194 sonrası staging yapılandırma denetimi (salt okunur)

- PR #194 squash merge commit'i `49fdf801bec741dcb80a95dd57562aaa0072f6a1`; `main` bu commit'i gösteriyor.
- PR #195 dokümantasyon düzeltmesinin Android CI kontrolü başarılı; PR henüz birleştirilmedi.
- Depodaki `wrangler.staging.toml` D1 (`lala360-memory-staging`), Vectorize (`lala360-memory-staging`), Workers AI, kullanıcı rate-limit binding'i ve `*/5 * * * *` cleanup Cron tanımlarını içeriyor.
- Depodaki production `wrangler.toml` yalnız Workers AI ve rate-limit tanımlarını içeriyor; D1, Vectorize ve cleanup Cron tanımları dosyada yok. Cloudflare dashboard üzerinden eklenmiş olabilecek canlı binding'ler bu repo dosyasından doğrulanamaz.
- Worker kodu, /v1 API uç noktalarında JWT kimliğini `sub` claim'inden alıyor; hafıza listeleme/okuma/güncelleme/silme sorguları `user_id` ile sınırlandırılmış. Hafıza bağlamı kullanımı hem sunucu iznine hem istekteki açık izne bağlı; izin okunamazsa kapalı kabul ediliyor.
- Staging ve production `/health` canlı uç noktalarına bu oturumdaki erişim denemeleri sonuç vermedi. Cloudflare hesabına bağlı salt-okunur kaynak/API erişimi bulunmadığından gerçek D1/Vectorize kaynakları, migration seviyeleri, secret varlığı, Cron durumu, Google OAuth Android package/SHA-1/azp eşleşmesi ve canlı API davranışı doğrulanamadı.
- Hiçbir Cloudflare kaynağına yazılmadı; deploy, migration, secret değişikliği, veri değişikliği veya APK yayını yapılmadı. Bu denetim yalnızca GitHub'daki kaynak yapılandırması ve kod incelemesidir; staging hazır onayı değildir.

# 2026-12-31 — Vectorize silme/upsert yarış koşulu düzeltmesi

- Ayrı çalışma dalı: `fix/vectorize-delete-upsert-race-20261231`.
- `syncUserMemories`, Vectorize upsert tamamlandıktan sonra D1'den aynı kayıtları yeniden okuyor; silinmiş/tombstone'lu veya içeriği eşitleme anında değişmiş kayıtların vektörlerini siliyor.
- Yalnızca hâlâ güncel ve silinmemiş kayıtlar `memory_vector_sync` tablosunda eşitlenmiş olarak işaretleniyor ve aynı isteğin taze-vektör geri dönüşüne alınıyor.
- Yeni sentetik yarış testi, upsert sürerken DELETE tombstone'u oluştuğunda geç gelen vektörün temizlendiğini, silinmiş kaydın dönmediğini ve sync kaydı yazılmadığını doğruluyor.
- D1 şeması/migration, Android kurulu uygulaması, staging ve production değiştirilmedi.
- Android `MemoryOutbox` kuyruğunun sunucu CRUD uçlarına bağlanması ayrı uygulama adımı olarak sürüyor; bu PR tek başına Android bulut eşitlemesini tamamlamaz.
- CI ve APK sonucu PR kontrolleri tamamlandığında eklenecek; henüz PR açılmadı.

# LALA360 DURUM RAPORU

## 2026-12-28 — Living Universe ORB v1.0 prototipi

- Kullanıcı onayıyla A — Living Universe görsel yönü için izole Jetpack Compose Canvas prototipi hazırlandı.
- Yeni bileşen: `LivingUniverseOrb.kt`; beş açık semantik durum (hazır, dinliyor, düşünüyor, hatırlatıyor, uyarıyor), Türkçe erişilebilirlik açıklamaları ve Reduced Motion parametresi içerir.
- Yeni birim testleri: `LivingUniverseOrbStateTest.kt`; beş durumun etiketlerini ve kapsamını kontrol eder.
- Mevcut `MainActivity.kt` içindeki ORB henüz değiştirilmedi; prototip uygulamaya bağlanmadı. Mikrofon, hatırlatma veya uyarı tetikleyicisi eklenmedi.
- Worker, D1, hafıza/veritabanı şeması, secret, staging, production ve kurulu cihazdaki uygulama/veriler değiştirilmedi.
- GitHub Actions Android CI başarılı (run #958, commit `043b5c21f19e1ab497b1da1ec0c3566d3b6408ac`). Worker testleri, SQLite uyumluluk motorunda D1 migration testleri, Android unit testleri, Debug APK derlemesi ve APK imza doğrulaması geçti; APK artifact olarak yüklendi.
- Gerçek cihaz görsel/performance testi yapılmadı; PR birleştirilmedi ve yayın yapılmadı.


## 2026-12-26 — Android Keystore PR #115 birleştirme

- PR #115 squash yöntemiyle birleştirildi: https://github.com/volkanntekcann-creator/lala360/pull/115.
- Birleştirme commit'i: `1bc8837b887e35f30624075b4ce46c37d4e8becc`.
- Beş dosya değişti: `DURUM.md`, `app/build.gradle.kts`, `MainActivity.kt`, `TokenVault.kt`, `TokenVaultTest.kt`.
- PR öncesi CI run #747 başarılıydı; Worker testleri, SQLite/D1 migration uyumluluk kontrolü, Android testleri, debug APK derlemesi, imza doğrulaması ve artifact yükleme tamamlandı. PR sonrası main dalında yeni Android CI run #754 (ID `51848998344`) başlatıldı; bu rapor hazırlanırken devam ediyordu.
- Önceki PR kontrolündeki Cloudflare `Workers Builds: volkan-os` başarısızlığı açıklanmış değildir. PR #115 yalnız Android kaynaklarını değiştirdi; Worker/D1, migration, secret, staging ve production değişikliği yapılmadı. Cloudflare build loguna erişim sağlanamadığı için hata nedeni hâlâ açık risk.
- Gerçek Android cihaz üzerinde Keystore davranışı ve release signing henüz doğrulanmadı. CI debug APK imza kontrolü release signing key kanıtı değildir.


Son güncelleme: 25 Aralık 2026 — Android Keystore token vault PR #115 doğrulama durumu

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

## Güncel sıradaki görev
1. PR #18'in son dokümantasyon commit'inde CI ve mergeability kanıtını kontrol etmek; dosya listesini kullanıcıya sunmak ve dokümantasyon yetkisi kapsamında birleştirmek.
2. PR #18 merge edildikten sonra `feature/d1-persistent-memory` dalını güncel main üzerinden oluşturmak.
3. PR #13'ten doğrulanmış D1 bileşenlerini salt kod incelemesiyle seçmek; test issuer'ı hariç tutmak. Şema/staging/deploy yok.
4. PR-A'yı tek başına geliştirmek, test etmek ve açmak; review/integration sonrası PR-B, ardından PR-D ve PR-E.


## 2026-12-21 — Staging rollout workflow keşif düzeltmesi

- PR #61 ile eklenen `.github/workflows/staging-memory-deletion-rollout.yml` yalnızca `staging` dalında bulunuyordu. GitHub Actions arayüzü workflow'u listemedi; bu nedenle önceki dispatch denemesi tetiklenemedi.
- Düzeltme: Aynı kontrollü workflow, GitHub `workflow_dispatch` tetikleyicisinin varsayılan dalda keşfedilebilmesi için `main` tabanlı ayrı bir PR ile eklenecek.
- Workflow yine yalnızca `staging` ref'i ve `confirm_staging=true` ile çalışır; D1 hedefi `lala360-memory-staging`, Worker hedefi `lala360-staging`. Production kaynaklarına erişim adımı yoktur.
- Bu değişiklik workflow tanımını varsayılan dala görünür kılar; migration veya Worker dağıtımı kendiliğinden başlatmaz. PR birleştirme ve sonrasında staging rollout ayrı onay kapılarıdır.


## 2026-12-21 — Lala360 görsel kimlik ilk uygulama

- Ayrı çalışma dalı: `feat/premium-cosmic-visual-identity`.
- İlk görsel iyileştirme mevcut Android sohbet ekranına uygulandı: kozmik koyu arka plan, mor/cyan vurgu paleti, markalı üst alan ve Lala karşılama kartı.
- Aynı görsel dil Hafızam ve Ayarlar ekranlarına genişletildi; hafıza/ayar tanıtım kartları ve alt gezinme renkleri eklendi.
- Sohbet gönderimi, yerel mesaj saklama, hafıza CRUD, ses tanıma/TTS ve Worker bağlantı akışlarının iş mantığı değiştirilmedi.
- Değişiklik henüz PR/CI/APK doğrulamasından geçmedi; mevcut telefondaki kurulu uygulama ve veriler değiştirilmedi.
- Sonraki kontrol: PR CI'sinde Android unit testleri, Debug APK build ve imza doğrulaması. Ekran boyutları ve metin taşmaları ayrıca gözden geçirilecek.


## 2026-12-21 — Adaptive Cosmic arayüz geliştirmesi

- Kullanıcının A2 (Adaptive Cosmic), sistem temasına otomatik uyum ve yatırımcı ilk izlenimi + günlük kullanım dengesi kararı doğrultusunda tasarım uygulandı.
- PR #65, 21 Aralık 2026 tarihinde birleştirildi; merge commit'i `9ce2cea699cab6cf514cc77edbf51fb6b4b8ee14`. Birleşen sürümde Android sisteminin açık/koyu tema tercihi `isSystemInDarkTheme()` ile izleniyor; cyan/mor marka vurguları korunuyor.
- Sohbet, Hafızam, Ayarlar, üst/alt gezinme ve kart yüzeyleri tema semantiğine dayalı renk şemalarına geçirildi. Sohbet ekranına Lala küresi eklendi.
- PR #65 CI Run #586 başarılı: Worker testleri, Android Debug APK derlemesi, APK imza doğrulaması ve artifact yükleme adımları tamamlandı.
- PR #65'in birleştirilmesinden sonra dar ekranlarda orb/metin çakışmasını önleme ve Hafızam ekranının boş durum/kaydırma düzenini iyileştirme değişiklikleri hazırlandı.
- Bu takip çalışması PR #66 olarak açıldı; iki dosya değişiyor: `app/src/main/java/com/lala360/app/MainActivity.kt` ve `DURUM.md`. PR #66 CI Run #590 başarılı: Worker testleri, Android Debug APK derlemesi, APK imza doğrulaması ve artifact yükleme adımları tamamlandı.
- Sohbet, hafıza CRUD, ses tanıma/TTS, Worker istekleri ve yerel kayıt akışlarının iş mantığı değiştirilmedi. Veritabanı/hafıza şeması, staging ve production ortamlarına dokunulmadı.
- Gerçek Android cihazda açık/koyu tema, küçük ekran ve büyük yazı boyutu doğrulaması henüz yapılmadı.


## 2026-12-21 — Araştırma ve kalite laboratuvarları envanteri

- Kullanıcı, Hafıza Laboratuvarı ve Tasarım Laboratuvarı'nın korunup güçlendirilmesini; Davranış Laboratuvarı ve ortak deney/kanıt standardı oluşturulmasını onayladı.
- İlk çalışma salt dokümantasyon kapsamındadır. Envanter ve işletim standardı `docs/RESEARCH_QUALITY_LABS.md` dosyasına eklendi.
- Hafıza Laboratuvarı kaynakları `staging:backend/memory-lab/` altında doğrulandı. `dataset.tr.json` v2: 48 sentetik hafıza kaydı, 67 retrieval sorgusu ve 16 mutation senaryosu içeriyor.
- Hafıza Laboratuvarı'nın mevcut evaluator, veri doğrulama, mutation testleri, deney kontrol döngüsü, embedding benchmark ve Colab notebook bileşenleri korunacak; bu PR'da taşınmayacak veya yeniden yazılmayacak.
- Main dalındaki `memory-lab-autonomy.yml` ve `memory-lab-model-experiments.yml` workflow'ları kaynak kodu `staging` dalından checkout ediyor; kalıcı deney durumu `memory-lab-state` dalında. Bu durum main ile staging kaynaklarının aynı olduğu anlamına gelmez.
- Tasarım tarafında Android Compose uygulamasında sistem temasına uyum, Material 3 açık/koyu renk şemaları, cyan/mor vurgular ve LalaOrb mevcut. Ancak ayrı ve belgelenmiş bir Tasarım Laboratuvarı test/deney yapısı henüz doğrulanmadı.
- Davranış Laboratuvarı ayrı bir laboratuvar olarak henüz doğrulanmadı; yeni bir mevcut sistem varmış gibi kabul edilmeyecek.
- Bu çalışma Android, Worker, D1, veri şeması, staging veya production üzerinde değişiklik yapmaz.
- Sonraki adım: Tasarım Laboratuvarı'nın dokümantasyon/test temelini ayrı PR olarak oluşturmak; ardından Hafıza Laboratuvarı'nın main/staging kaynak ve CI kanıtlarını ayrı doğrulamak, sonra Davranış Laboratuvarı senaryo formatını kurmak.


## 2026-12-21 — Tasarım Laboratuvarı temel protokolü

- PR #67, `docs/RESEARCH_QUALITY_LABS.md` ve `DURUM.md` değişiklikleriyle main'e birleştirildi. Merge commit: `a010c95dae50f2ec0c0fa9dfb97e24eceb96b308`.
- PR #67 CI Run #593 başarılı: Cloudflare Worker testleri, Android Debug APK build, APK imza doğrulaması ve artifact yükleme adımları tamamlandı.
- Ayrı Tasarım Laboratuvarı temel belgesi `docs/DESIGN_LAB_FOUNDATION.md` olarak hazırlandı. Mevcut Compose arayüzünü koruyan ekran/görev envanteri, tasarım token kategorileri, deney kayıt alanları, cihaz/tema/yazı ölçeği test matrisi, erişilebilirlik kapıları, görsel regresyon stratejisi ve ilk deney backlog'u tanımlandı.
- Bu çalışma salt dokümantasyondur; Android/Worker/D1 kodu, Gradle bağımlılıkları, veri şeması, staging veya production değiştirilmedi. Henüz otomatik screenshot testi veya gerçek cihaz testi yapıldığı iddia edilmez.
- Sonraki adım: Tasarım Laboratuvarı belgesini CI ile doğrulayıp ayrı PR olarak sunmak; merge onayından sonra Hafıza Laboratuvarı main/staging kaynak ve workflow kanıtlarını incelemek.


## 2026-12-21 — PR #68 ve laboratuvar kanıt denetimi

- PR #68 (docs/DESIGN_LAB_FOUNDATION.md, DURUM.md) main'e birleştirildi. Merge commit: caf11278527cd43e7ed05abb10a647d7dc92df9c.
- PR CI Run #595 ve main push CI Run #596 başarılı: Worker testleri, Android Debug APK derlemesi, APK imza doğrulaması ve artifact yüklemesi tamamlandı.
- Tasarım Laboratuvarı'nın dokümantasyon temeli main'de mevcut; otomatik screenshot testi veya gerçek cihaz erişilebilirlik testi henüz çalıştırılmış değildir.
- Hafıza Laboratuvarı staging kaynakları ve main'deki kontrol workflow'u incelendi. Run #1 başarılı; dataset v2 için 48/67/16 sayıları doğrulandı. Kontrol kuyruğunda retrieval benchmark, mutation benchmark ve veri kümesini genişletme işleri bekliyor. Bu nedenle retrieval/mutation kalite kapıları henüz geçilmiş sayılmaz.
- Davranış eval'inin staging'de zaten bulunduğu doğrulandı: 40 sentetik Türkçe vaka, 9 kategori, deterministik scorer ve 5 scorer regresyon testi. Önceki envanterdeki "ayrı davranış laboratuvarı doğrulanmadı" ifadesi bu nedenle düzeltildi.
- Worker adapter kaynakta mevcut ve mock tabanlı testlere sahip; fakat trace action_observed=false ve scoreable=false üretiyor. Gerçek ürün davranış skoru ve gerçek staging D1/Vectorize E2E kanıtı yok.
- Staging'deki memory-lab-validation.yml behavior eval ve adapter testlerini çalıştıracak şekilde tanımlı; gözlenen Actions geçmişinde bu workflow için doğrulanmış run bulunamadı. Main'deki zamanlanmış kontrol döngüsü behavior eval testlerini çalıştırmıyor.
- Bu denetim salt dokümantasyondur. Android/Worker/D1 kodu, veri şeması, staging veya production değiştirilmedi.
- Sonraki görev: davranış eval CI kanıtı ve gerçek staging adapter E2E sınırlarını ayrı küçük işlerle ele almak; staging kaynaklarını toplu merge etmemek.


## 2026-12-21 — PR #69 ve D1 kalıcı hafıza denetimi

- PR #69 (Araştırma ve Kalite Laboratuvarları kanıt denetimi) GitHub'da merge edilmiş durumda. Merge commit: `031c39e8d1a4389230ce4ef876674a15bbbed8fe`; main ref aynı commit'i gösteriyor.
- PR #69 CI Run #597 (ID `50871848055`) başarılı: Worker testleri, Debug APK build, APK imza doğrulaması ve artifact upload adımları tamamlandı.
- PR #13 son head SHA `fd22d874c297874d893e3f8aac488dc6c014099d`; CI Run `50318058182` başarılı. Ancak bu run'da Android `testDebugUnitTest` adımı yok.
- PR #13 için gerçek D1 CRUD/kalıcılık, gerçek staging kullanıcı izolasyonu, gerçek token issuer ve Android cihaz uçtan uca kanıtı yok. PR açık ve merge edilmedi.
- PR #13'te `/chat` → `/v1/chat` değişimi, SharedPreferences token saklama, istemci hafıza aktarımının idempotency eksikleri ve D1 migration onayı ayrı engeller olarak belgelendi.
- Ayrıntılı salt-okunur denetim `docs/PERSISTENT_MEMORY_PR13_AUDIT.md` dosyasına eklendi.
- Bu PR yalnızca dokümantasyon güncellemesidir. Android/Worker/D1 kaynak kodu, migration, secret, staging veya production değiştirilmedi.
- Eski bölümlerdeki PR #18'in açık olduğu ve mimari seçimin beklediği yönündeki kayıtlar tarihsel olarak geçersizdir: PR #18 19 Aralık 2026'da merge edilmiştir; Cloudflare Worker + D1 mimarisi onaylı yöndür. Güncel açık PR listesinde #10, #11, #12, #13, #14 ve #15 bulunmaktadır.
- Sıradaki teknik iş: PR #13'ü merge etmek yerine, mevcut D1 taslağından güvenli ve küçük uygulama düzeltmelerini ayrı PR'lara ayırmak. D1 migration veya staging kaynak işlemi için önceden açık onay alınmalıdır.

## 2026-12-21 — D1 kalıcı hafıza güvenli ayırma planı

- Kullanıcı, PR #13'teki Cloudflare Worker + D1 taslağının güvenli ve küçük bileşenlere ayrılması yönünde devam onayı verdi. Bu onay PR merge, D1 migration, staging dağıtımı veya production değişikliği onayı değildir.
- `docs/D1_MEMORY_EXTRACTION_PLAN.md` eklendi. Plan; A) Android yerel veri/form güvenliği, B) idempotent D1 aktarımı, C) Android Keystore token saklama, D) Worker auth ve staging doğrulamasını ayrı kapılar olarak tanımlar.
- İlk uygulama işi A aşamasıdır: yerel hafıza UUID'si ve form/state güvenliği. Mevcut Android kayıtlarıyla geriye uyumluluk korunacak; bu aşamada Worker, D1, migration, secret, staging veya production değişikliği yapılmayacak.
- B aşamasında mevcut D1 primary key davranışı testlerle doğrulanacak. Yeni migration veya herhangi bir veritabanı/hafıza şeması değişikliği gerekirse kullanıcıdan ayrıca açık onay alınacak.
- PR #13 açık kalır; içindeki test issuer, staging config, Worker API ve migration topluca main'e taşınmayacak.
- Bu PR yalnızca plan dokümantasyonudur; kod, APK, Worker, D1, secret, staging ve production değişikliği içermez.
- Sıradaki görev: dokümantasyon PR CI'sini doğrulamak; ardından A aşamasının tek kapsamlı uygulama PR'ını hazırlamak.


## 2026-12-21 — Maintenance Watchdog kaynak dalı düzeltmesi

- PR #15, 21 Aralık 2026 tarihinde main'e birleştirildi; zamanlanmış salt-okunur kalite kontrolü etkin.
- Sonraki kaynak denetiminde watchdog'un main checkout üzerinde staging'e ait `backend/memory-lab/` dosyalarını çalıştırmaya çalıştığı doğrulandı. Bu dosyalar main'de bulunmuyor; staging dalında bulunuyor.
- Düzeltme dalı: `fix/watchdog-staging-lab-checkout`.
- Workflow, Android ve Cloudflare Worker kontrollerini tetiklenen commit üzerinde tutacak; Hafıza Laboratuvarı kontrolleri için ayrıca `staging` dalını `lab-source/` dizinine checkout edecek.
- Düzeltme dalındaki ilk GitHub Actions çalışması (#73, run ID `50879513133`) tetiklendi. Worker, staging Memory Lab Python/JavaScript kontrolleri, veri kümesi, evaluator regresyonları ve Android unit-test görevi başarılı oldu.
- APK derlemesi ilk denemede `app/build.gradle.kts` içindeki `ciDebug` imzalama yapılandırmasının beklediği `~/.android/debug.keystore` dosyası CI runner'ında bulunmadığı için başarısız oldu. Bu, uygulama kaynak kodu veya release imzası hatası değil; CI'nin geçici debug anahtarı hazırlamaması.
- Workflow'a yalnız CI işi boyunca geçerli olacak geçici Android debug keystore üretim adımı eklendi. Sabit release anahtarı, secret, uygulama imza konfigürasyonu veya kullanıcı cihazındaki veri değiştirilmedi.
- Yeni commit: `80bd2caaed34ad88189ff3a82348597e8d4d6d13`. Yeni CI çalışmasının APK derleme, imza doğrulama ve artifact sonucu bekleniyor; sonuç doğrulanmadan PR açılmayacak ve merge yapılmayacaktır.
- Bu değişiklik yalnızca GitHub Actions workflow'u ve bu durum kaydını kapsar. Android uygulaması, D1/veritabanı şeması, staging verisi ve production Worker değiştirilmez.
- Son doğrulama (21.12.2026): PR #72 kontrol çalışması #75 (run ID `50881423966`) ve Android CI #606 (run ID `50881423977`) başarılı tamamlandı. APK derlendi, imzası doğrulandı ve `lala360-watchdog-debug-apk` artifact'i (15,900,050 byte) yüklendi; artifact 28.12.2026 tarihine kadar saklanıyor.- Android `testDebugUnitTest` görevi başarılı durum koduyla tamamlandı ancak `NO-SOURCE` raporladı; bu nedenle gerçek Android unit testleri çalıştırılmış sayılmaz. Gerçek cihaz testi de yapılmadı.
- PR #72 açık ve merge edilmedi. Değişiklikler yalnızca `.github/workflows/maintenance-watchdog.yml` ile `DURUM.md` dosyalarını kapsıyor. Merge öncesi kullanıcı onayı gereklidir.


## 2026-12-22 — Design System mevcut kod denetimi

- `docs/DESIGN_SYSTEM_1_0.md` ve `docs/DESIGN_LAB_FOUNDATION.md` main dalında zaten mevcut; aynı belgeler yeniden oluşturulmadı.
- Main Android uygulaması salt-okunur incelendi: tek `MainActivity.kt`, üç sekme (Sohbet/Hafızam/Ayarlar), statik Lala Orb, yerel UUID'li hafıza modeli; minSdk 26 / targetSdk 35. Hayat Haritam, Günlük Planım, İlerlemem ve Living Universe henüz mevcut ekran/işlev olarak doğrulanmadı.
- Kod ile dokümantasyon arasında hafıza notlarının AI isteğine aktarımı konusunda tutarsızlık ve yazılı yanıtın otomatik seslendirilmesi için varsayılan açık tercih bulundu; ayrıntılar `docs/DESIGN_IMPLEMENTATION_AUDIT.md` dosyasında belgelendi.
- Tasarım uygulama denetimi yalnız dokümantasyondur; Android/Gradle, Worker, D1, veri modeli, secret, staging, production ve kullanıcı cihazı değiştirilmedi. Gerçek cihaz testi yapılmadı.
- Değişiklikler `docs/design-implementation-audit-2026-12-22` dalında PR olarak sunulacak; merge için kullanıcı onayı gereklidir.

## 2026-12-22 — Boş vektör aramasında doğrulanmış hafıza geri dönüşü

- Kalıcı hafıza API'sinin /v1/chat akışında, Vectorize sorgusu başarılı fakat boş sonuç döndürdüğünde Android istemcisinden gelen D1 ile doğrulanmış hafıza kimliklerinin gereksiz yere elendiği tespit edildi.
- Düzeltme: vektör araması en az bir D1-doğrulanmış sonuç döndürürse sunucu sonuçları kullanılır; başarılı arama boşsa veya hata verirse, mevcut JWT kullanıcısına ait ve D1 üzerinden doğrulanmış istemci hafızaları korunur.
- İzleme alanı context_source, fiilen kullanılan bağlamı server_verified olarak raporlar; retrieval durumu ayrıca korunur.
- Regresyon testi, daha önce indekslenmiş hafızanın Vectorize boş sonuç döndürdüğü durumda da modele aktarıldığını doğrular.
- Değişiklik dalı: feature/verified-memory-empty-retrieval-fallback.
- Güncel PR doğrulaması: Cloudflare Worker testleri, Android CI, debug APK derlemesi, APK imza doğrulaması ve artifact yükleme başarılı; GitHub Actions Android CI run 51041801258. Maintenance Watchdog run 51041800949 de başarılı.
- Android unit-test görevi CI'da başarılı olsa da mevcut projedeki NO-SOURCE sınırlaması nedeniyle gerçek Android unit-test kapsamı olarak yorumlanmamalıdır.
- D1 migrasyonu, staging/production dağıtımı, Android uygulama entegrasyonu ve PR birleştirmesi bu değişikliğin kapsamında değildir.


## 2026-12-22 — Hafıza aktarımı açık izin P0 hazırlığı

- Android hafıza aktarımı varsayılan olarak kapalıdır; kullanıcı Ayarlar bölümünden açıkça etkinleştirebilir.
- Worker izin sözleşmesi üç durumlu olarak uygulanır: alan yok/geçersizse notlar ve tüm asistan geçmişi atılır; `false` ise notlar atılır ve istemcinin süzdüğü geçmiş korunur; `true` ise izin verilen notlar ve geçmiş kullanılabilir.
- Android sohbet kayıtlarına tek `memorySource` alanı eklendi: `none`, `local`, `model`, `unknown`. Eski asistan kayıtları `unknown` olarak okunur. İzin kapalıyken `local`, `model` ve `unknown` asistan mesajları giden geçmişten çıkarılır; yerel ekranda korunur.
- Hafıza rozeti yalnız `local` ve `model` kaynaklarında görünür: “Hafıza notlarıyla yanıtlandı”. `model`, notların model yanıt üretimine verildiğini ifade eder.
- `/chat` ve `/v1/chat` için sentetik verili, sabit sahte AI yanıtlı üç izin durumu testleri eklendi. Android mesaj geçmişi/provenance birim testleri eklendi.
- Android sürümü versionCode 2'den 3'e, versionName 0.2.0'dan 0.3.0'a yükseltildi. Geri dönüş, daha düşük versionCode ile downgrade değil; en az versionCode 4 olan ileri düzeltme sürümü olarak planlandı.
- Değişiklik dalı: `fix/memory-transfer-consent-p0`. Tasarım/geri dönüş notu: `docs/MEMORY_TRANSFER_CONSENT_P0.md`.
- `LALA360_CALISMA_KURALLARI.md` bu PR kapsamı dışındadır. Bu kayıt kod hazırlığını açıklar; merge veya production dağıtım onayı değildir.


## 2026-12-22 — Auth challenge rate limit ve süreli kayıt temizliği

- /v1/auth/challenge uç noktası için Cloudflare Rate Limiting binding'i eklendi: istemci IP'si başına 60 saniyede en fazla 10 challenge isteği.
- Rate-limit binding'i eksik veya hatalıysa challenge üretimi fail-closed davranır; D1'e yeni challenge yazılmaz. Limit aşımında HTTP 429 ve Retry-After: 60 döner.
- Challenge isteği kabul edilmeden önce, mevcut expiry indeksini kullanarak süresi dolmuş kayıtlardan en fazla 100 tanesi silinir. Temizlik başarısız olursa işlem loglanır ve yeni challenge üretimi sürer.
- D1 migration, tablo/kolon/index değişikliği, token issuer veya Android istemci değişikliği yoktur. Rate-limit namespace'leri staging API ve production API yapılandırmalarında birbirinden ve token issuer namespace'inden ayrıdır.
- Limit Cloudflare'ın edge/colo kapsamlı rate-limit davranışına dayanır; küresel ve kesin bir hesap kotası değildir. IP paylaşımı (NAT/VPN) meşru kullanıcıları birlikte sınırlayabilir. Staging/production deploy yapılmadı.
- PR #87 (Protect auth challenge creation and clean expired records) açıldı: https://github.com/volkanntekcann-creator/lala360/pull/87. İlk CI denemesinde mevcut Google auth test fixture'larının yeni zorunlu limiter binding'ini sağlamadığı görüldü; test fixture'ı düzeltildi. Sonraki doğrulamada Worker testleri 64/64 geçti; Android CI ve Maintenance Watchdog başarılı tamamlandı. Debug APK derlendi, imzası doğrulandı ve artifact yüklendi. Android testDebugUnitTest görevi başarılı durum koduyla tamamlansa da NO-SOURCE raporladı; gerçek Android unit-test kapsamı yoktur.

## 2026-12-23 — D1 staging preflight, CORS ve migration CI doğrulaması

- Yeni değişiklik dalı `feature/d1-preflight-cors-migration-tests`, güncel `main` üzerine kuruldu; eski PR #77 dalı doğrudan birleştirilmedi.
- Google auth yanıtlarına ve v1 API yanıtlarına açık CORS origin başlığı eklendi.
- Staging preflight, staging ve production Worker `main` entrypoint dosyalarının gerçekten var olduğunu ve Worker dizini dışına çıkmadığını doğrulayacak şekilde güçlendirildi.
- API Worker içinde zaten uygulanmış Google auth akışı nedeniyle kullanılmayan ayrı token-issuer staging Wrangler yapılandırması kaldırıldı.
- D1 migration dosyaları CI'da SQLite uyumluluk motorunda çalıştırılacak; legacy kayıt korunumu ve kullanıcı/hafıza bileşik kimliği doğrulanacak.
- Android CI'ya migration yürütme testi eklendi; gerçek/uzak D1 üzerinde migration uygulanmadı.
- Bu değişiklikler kod hazırlığıdır; PR merge, D1 migration, staging/production dağıtımı veya kullanıcıya yayın onayı değildir. CI sonucu bekleniyor.


## 2026-12-24 — Android yerel hafıza outbox hazırlığı

- Kullanıcı onayıyla feature/android-memory-outbox dalında yerel hafıza aktarım kuyruğu eklendi.
- Hafıza ekleme ve silme işlemleri, güncel yerel hafıza görüntüsüyle aynı SharedPreferences commit işleminde kalıcı bekleyen operasyon olarak yazılır.
- Kuyruk operasyonları UUID tabanlıdır; aynı hafıza için yeni işlem önceki bekleyen işlemi son durumla değiştirir. Silme işlemi DELETE tombstone olarak saklanır.
- Eski kurulumlarda kuyruk anahtarı yoksa boş kuyruk varsayılır. Bozuk kuyruk JSON'u üzerine yazılmaz; işlem güvenli biçimde reddedilir.
- Bu PR ağ üzerinden aktarım yapmaz. Google/JWT kimlik doğrulaması ve /v1 senkronizasyonu tamamlanana kadar kuyruk cihazda bekler. Staging, D1, Worker, secret ve production değiştirilmez.
- Test ve CI/APK sonucu bekleniyor; PR henüz açılmadı veya birleştirilmedi.


## 2026-12-25 — Android Keystore token saklama mainline uyarlaması

- Eski PR #99 dalı doğrudan birleştirilmedi; değişiklikler güncel `main` üzerinden açılan `fix/keystore-token-vault-mainline` dalına seçici olarak taşındı.
- Android bağlantı tokenı AES-256-GCM ile Android Keystore anahtarı kullanılarak saklanır. Eski düz metin token, şifreli kayıt yazılıp doğrulanmadan silinmez; başarısız geçişte eski kayıt korunur.
- Ayarlar ekranı token kaydı başarısız olduğunda başarı mesajı göstermez. Gateway URL yalnız token güvenli kaydedildiğinde güncellenir.
- Android versionCode 4'ten 5'e, versionName 0.3.1'den 0.3.2'ye yükseltildi; mevcut kurulum üzerine güncelleme uyumluluğu korunur.
- Worker, D1, migration, secret, staging ve production değişikliği yoktur. Mevcut yerel sohbet ve hafıza kayıtlarına dokunulmadı.
- CI/APK ve test sonuçları bu dal için henüz doğrulanmadı; PR açılmadan önce doğrulanacaktır.

- CI tetikleme dalı, Android workflow'unun mevcut `feature/**` push filtresine uygun olacak şekilde `feature/keystore-token-vault-mainline` olarak ayrıldı.
- İlk CI run #725 (run ID `51828404611`) başarılı tamamlandı: Worker testleri, SQLite migration uyumluluk testi, Android unit testleri, Debug APK derlemesi, imza doğrulaması ve artifact yükleme adımları geçti.
- Son kod incelemesinde şifreli token commit edildikten sonra legacy düz metin temizliği başarısızsa Ayarlar'ın işlemi hatalı biçimde başarısız gösterdiği düzeltildi. Şifreli token commit'i artık başarılı sayılır; eski kayıt silinemezse sonraki yüklemede temizlik yeniden denenir.
- Düzeltme sonrası CI run #729'da 25 Android testinden 24'ü geçti; tek başarısız test eski davranış beklentisini (legacy kaydı koruma) taşıyordu. Test beklentisi yeni temizleme politikasına göre güncellendi. Worker ve SQLite migration testleri başarılı; APK adımları Android test hatası nedeniyle atlandı.
- Güncel test beklentisiyle CI/APK doğrulaması yeniden çalıştırılıyor.


## 2026-12-25 — Android Keystore token vault PR #115 doğrulaması

- Seçici mainline uyarlaması `feature/keystore-token-vault-mainline` dalında tamamlandı; PR #115 açıldı: https://github.com/volkanntekcann-creator/lala360/pull/115.
- PR kapsamı beş dosya: `DURUM.md`, `app/build.gradle.kts`, `MainActivity.kt`, yeni `TokenVault.kt`, yeni `TokenVaultTest.kt`.
- Android Keystore destekli AES-256-GCM token saklama, legacy düz metin token geçişi ve başarısız temizliğin sonraki yüklemede yeniden denenmesi uygulanmıştır.
- CI run #747 (run ID `51845361826`) başarılı: Cloudflare Worker testleri, SQLite/D1 migration uyumluluk kontrolü, Android unit testleri, debug APK derlemesi, APK imza doğrulaması ve artifact yükleme tamamlandı.
- PR açıldıktan sonraki ek kontroller de başarılı: Android/Worker/Hafıza Laboratuvarı kontrolü run ID `51845829360`; ana Android build run ID `51845829338`. Hafıza Laboratuvarı Python/JavaScript, dataset ve evaluator regresyon testleri de geçti.
- GitHub PR kontrol listesinde Cloudflare `Workers Builds: volkan-os` kontrolü başarısız görünüyor. Kontrolün verdiği özet yalnız build ID ve Worker adını içeriyor; Cloudflare Dashboard ayrıntısı bu oturumda bot engeline takıldığı için gerçek hata nedeni doğrulanamadı. Bu PR yalnız Android kaynaklarını değiştiriyor; Worker/D1 kaynak dosyası, migration, secret, staging veya production dağıtımı değiştirmiyor. Bu nedenle Cloudflare kontrolü açıklığa kavuşmadan merge önerilmez.
- PR #115 açık, merge edilmedi. Gerçek fiziksel Android cihaz üzerinde Keystore saklama/geri yükleme testi henüz yapılmadı. CI'daki debug APK imza kontrolü release signing key kanıtı değildir.
- Sıradaki adım: Cloudflare başarısız kontrolünün gerçek nedenini Dashboard üzerinden doğrulamak ve Android cihaz testi için güvenli doğrulama planını tamamlamak. Kullanıcı onayı olmadan PR merge, Worker/D1 değişikliği veya yayın yapılmayacaktır.


## 2026-12-26 — Cloudflare teşhis çıktısı görünürlüğü

- Salt-okunur Cloudflare teşhis workflow'unda yapılandırma ve son build durumları yalnızca GitHub Actions Summary alanına yazıldığı için connector üzerinden okunamıyordu.
- Güvenli yapılandırma alanları ve son build durumları artık aynı zamanda job loglarına aktarılacak; script tag/build UUID gibi dahili kimlikler log çıktısından çıkarıldı. Secret, token değeri, ortam değişkeni ve build logları yazdırılmaz.
- Worker/Build API çağrıları GET-only kalır. Worker, D1, secret, route, staging ve production üzerinde değişiklik yoktur.
- Düzeltme dalı: `fix/cloudflare-diagnostics-visible-output`. PR açılmadan önce workflow statik kontrolü ve mevcut CI/APK kontrolleri doğrulanacaktır.


## 2026-12-28 — Living Universe ORB v1.0 son CI doğrulaması

- Reduced Motion kapalıyken ORB nefes animasyonu `rememberInfiniteTransition` ile yürütülür; Reduced Motion açıkken animasyon transition'ı oluşturulmadan sabit çizim yapılır.
- Son kod commit'i: `6256ac64f156c3260d0f3d2eb11819abad0e0c17`.
- GitHub Actions CI run #965 (ID `52296662098`) başarılı: Cloudflare Worker testleri, SQLite uyumluluk motorunda D1 migration testleri, Android unit testleri, Debug APK derlemesi, APK imza doğrulaması ve artifact yükleme adımları geçti.
- Son APK artifact'i: `lala360-debug-apk`, artifact ID `18049434832`, SHA-256 `8b097bf3f9b1b2f5b27dfb1a3fda4d8da816c35262825f8f54b47abcc88078b1`; 28 Mart 2027'ye kadar saklanacak.
- Testler enum durum/etiket davranışını doğrular; Canvas'ın görsel kalitesini, animasyon zamanlamasını veya fiziksel cihaz performansını kanıtlamaz. Gerçek cihaz testi yapılmadı.
- Mevcut `MainActivity.kt` ve çalışan ORB değiştirilmedi; prototip uygulamaya bağlanmadı. Worker/D1/şema, secret, staging, production ve kurulu cihazdaki uygulama/veriler değiştirilmedi.
- PR #144 açık taslak ve merge edilmedi. Birleştirme/yayın için ayrıca kullanıcı onayı gerekir.


## 2026-12-28 — Living Universe ORB bağımsız kod denetimi

- PR #144 kaynakları salt-okunur incelendi; mevcut Android ekranı/ORB değiştirilmedi.
- Son PR head commit'i `1bc7a01ed3f198a2b30c18e65bde51ff1560775f` için Android CI run #967 (ID `52297794158`) başarılı: Worker testleri, SQLite uyumluluk motorunda D1 migration testleri, `testDebugUnitTest`, Debug APK derlemesi, APK v2 imza doğrulaması ve artifact yükleme tamamlandı. APK artifact ID `18051197737`, SHA-256 `d2256fc7e4a908ec8b2c5b39db412fba89f026817cce01e48fec8147a02f3667`.
- Maintenance Watchdog run #198 (ID `52297794120`) başarılı; Worker, Memory Lab, Android test/build ve APK imza adımları tamamlandı.
- Görsel denetim bulgusu: IDLE ve LISTENING aynı cyan vurgu rengini kullanıyor; bu iki durum görsel olarak yeterince ayrışmıyor. Entegrasyon öncesi LISTENING için ayrı, ölçülü bir görsel imza (ör. halka/ışık davranışı) ve durum bazlı görsel test önerilir.
- `LivingUniverseOrb.kt` dosyasında açık package bildirimi yok; buna rağmen son CI'da Kotlin ana kaynak ve birim test derleme görevleri başarılı tamamlandı. Paket konusu derleme açısından hata olarak doğrulanmadı; entegrasyon PR'ında açık package bildirimi eklenmesi kod tutarlılığı açısından önerilir.
- Birim test görevi başarılı olsa da mevcut testler yalnız enum etiketlerini ve durum sayısını doğrular; Canvas piksel/görsel davranışı ve gerçek cihaz animasyon performansı doğrulanmamıştır.
- PR #144 güncel durumda açık ve draft; GitHub `mergeable=false` döndürüyor, neden bu incelemede belirlenemedi. Cloudflare botu `volkan-os` Worker build'ini başarısız ve dağıtılmamış olarak raporladı; bu Android ORB değişikliğinden ayrı bir kontrol olup üretim dağıtımı yapılmadı.
- PR birleştirilmedi; MainActivity, Worker, D1, şema, secret, staging, production ve kurulu cihazdaki uygulama/veriler değiştirilmedi.
- Entegrasyon planı: (1) PR #144 mergeability ve Cloudflare Worker kontrolünün nedenini ayrı ayrı netleştir; (2) ORB'yi MainActivity'ye bağlayan ayrı küçük PR aç; (3) IDLE/LISTENING görsel ayrımını ve gerçek state mapping'ini ekle; (4) Reduced Motion sistem tercihiyle bağla; (5) Compose UI/semantics testleri ve CI/APK doğrulaması yap; (6) fiziksel cihaz doğrulamasından sonra entegrasyon için ayrıca merge onayı al.


## 2026-12-29 — Living Universe ORB sohbet entegrasyonu (PR adayı)

- PR #144 squash merge ile main dalına alındı; merge commit: `2ef56ac2879dc45cd13ebf0947861f65e0bbc2dc`.
- Ayrı dal: `feat/living-universe-orb-chat-integration`. ORB, sohbet başlığındaki mevcut 58dp Lala simgesinin yerine bağlandı; sohbet ekranının geri kalanı ve mesaj/hafıza akışları korunuyor.
- ORB durumu yalnızca gözlemlenebilir olaylardan türetiliyor: normalde IDLE, Android konuşma tanıma etkinliği açıkken LISTENING, yanıt hazırlanırken THINKING. Tanıma sonucu veya iptali geldiğinde LISTENING kapanıyor; başlatma hatasında da durum temizleniyor.
- REMINDING ve WARNING durumları henüz gerçek hatırlatma/uyarı olayı bulunmadığı için tetiklenmiyor. Sahte durum gösterimi eklenmedi.
- IDLE rengi nötr gümüş, LISTENING cyan olacak şekilde ayrıldı. ORB kaynağına açık package bildirimi eklendi.
- Durum eşleme birim testleri eklendi. Henüz PR açılmadı; CI/APK doğrulaması bekleniyor. Fiziksel cihaz görsel testi yapılmadı.
- Worker, D1, hafıza/veritabanı şeması, secret, staging ve production değiştirilmedi; uygulama yayınlanmadı.


## 2026-12-29 — PR #148 kod incelemesi ve erişilebilirlik düzeltmesi

- Son kod incelemesinde sohbet ORB entegrasyonunun prototipteki `reduceMotion` parametresini Android sistem animasyon tercihiyle bağlamadığı tespit edildi.
- Sohbet ekranı artık Android `ValueAnimator.areAnimatorsEnabled()` sonucunu ORB'nin reduced-motion parametresine aktarıyor. Proje minSdk 26 olduğundan API tabanı uygundur.
- Reduced-motion eşlemesi için iki yönlü birim testi eklendi: sistem animasyonları kapalıysa reduced motion açık; animasyonlar açıksa kapalı.
- Konuşma tanıma dönüşünde yalnızca `Activity.RESULT_OK` sonucu kabul ediliyor; iptal edilen sonuçta ORB dinleme durumundan çıkar ve tanınan metin gönderilmez.
- Fiziksel Android cihazda sistem animasyon tercihi, gerçek konuşma iptali ve görsel/animasyon davranışı henüz doğrulanmadı. Yeni commit sonrası CI/APK sonucu bekleniyor.
- Worker, D1, hafıza/veritabanı şeması, secret, staging, production ve kurulu cihaz değiştirilmedi. PR #148 açık; merge ve yayın yapılmadı.


## 2026-12-29 — PR #148 son doğrulama

- Güncel PR head commit'i: `10a05fbce56425e5b8185481b09aa2a2b21eabfa`.
- Android CI #1002 (run ID `52511954767`) başarılı: Worker testleri, D1 migration uyumluluk kontrolü, Android test/build ve APK imza doğrulaması tamamlandı.
- Maintenance Watchdog #209 (run ID `52511954753`) başarılı: Memory Lab Python/JavaScript doğrulaması, benchmark dataset, evaluator regresyonu, Android testleri, Worker testleri, Debug APK derlemesi, APK imza doğrulaması ve artifact yükleme tamamlandı.
- APK artifact ID `18141365578`, boyut 15,925,699 byte, SHA-256 `f07c26e67c3f33dc611322f4daf4f56252427935460e4950e5e231aa6867e4df`.
- PR #148 değişikliği dört dosya ile sınırlıdır; sohbet ORB state mapping, Android sistem reduced-motion bağlantısı ve iptal edilmiş konuşma tanıma sonucunun reddi kapsanır.
- Fiziksel Android cihazda ORB görsel/animasyon ve gerçek konuşma iptali doğrulaması henüz yapılmadı. Bu, birleştirme sonrası cihaz doğrulaması için açık risktir.
- Worker, D1, hafıza/veritabanı şeması, secret, staging, production ve kurulu cihaz değiştirilmedi. Kullanıcıya yayın yapılmadı.


## 2026-12-29 — PR #148 birleştirildi

- PR #148 `feat(android): connect Living Universe ORB to chat activity` squash yöntemiyle main dalına birleştirildi.
- PR: https://github.com/volkanntekcann-creator/lala360/pull/148
- Merge commit: `1a7d46a30c7d3f10ecac21797aa014b6c962a4f2`.
- Birleştirilen kapsam dört dosyadır: ORB bileşeni, MainActivity sohbet entegrasyonu, ORB durum/reduced-motion birim testleri ve bu durum raporu.
- Birleştirme öncesi aynı kod head'i için Android CI #1002 ve Maintenance Watchdog #209 başarılıydı. Sonraki dokümantasyon commit'i uygulama kaynak kodunu değiştirmedi.
- Fiziksel Android cihazda ORB görsel/animasyon, sistem hareket azaltma tercihi ve gerçek konuşma iptali testi henüz yapılmadı.
- Worker, D1, hafıza/veritabanı şeması, secret, staging, production ve kurulu cihaz değiştirilmedi. Kullanıcıya yayın yapılmadı.
- Sıradaki görev: main dalındaki merge sonrası kontrolleri doğrulamak; ardından yalnızca mevcut kurulum üzerine güncelleme APK'sı ile cihaz doğrulamasını planlamak. Kullanıcıya yayın için ayrıca onay gerekir.


## 2026-12-29 — PR #148 merge sonrası main CI

- Main dalındaki merge commit `1a7d46a30c7d3f10ecac21797aa014b6c962a4f2` için Android CI #52512621825 başarıyla tamamlandı.
- Başarılı adımlar: Gradle/JDK/Android SDK kurulumu, Cloudflare Worker testleri, D1 migration SQLite uyumluluk kontrolü, Android unit testleri, Debug APK derlemesi, APK imza doğrulaması ve artifact yükleme.
- Debug APK artifact ID `18141161397`, boyut 15,925,699 byte, SHA-256 `e70a4d671a3e9f2249d27880cbf787ea2de32c400dd392f3322f76a7d6c72a13`. Artifact süresi 2027-03-29.
- Merge sonrası main CI başarılı; fiziksel cihaz testi henüz yapılmadı.
- Uygulama cihazına yükleme, mağaza/yayın veya production deploy yapılmadı. Mevcut kurulum korunuyor.
- Sıradaki görev: aynı uygulama paket kimliği ve sürüm yükseltme koşullarını doğrulayıp mevcut kurulum üzerine güncelleme yapılabilecek test APK'sını hazırlamak; fiziksel cihaz davranışını kullanıcı cihazında gözlemlemek.


## 2026-12-29 — ORB cihaz testi için APK hazırlandı

- Main CI #52512621825 başarıyla tamamlandı; Worker testleri, D1 migration uyumluluğu, Android unit testleri, Debug APK build ve APK signature verification başarılı.
- APK: `com.lala360.app`, versionName `0.3.2`, versionCode `5`, minSdk 26 (Android 8.0+).
- CI imza anahtarı cache üzerinden geri yüklendi (`lala360-debug-keystore-v2`); sertifika SHA-256 parmak izi önceki PR doğrulamasındakiyle aynı: `0D:2C:5E:FF:0A:4E:95:AD:D6:11:65:0B:8A:10:0A:2E:45:8A:4E:D1:58:ED:71:51:3F:36:7C:48:EA:EF:D3:ED`.
- APK artifact ID `18141161397`; GitHub artifact SHA-256 `e70a4d671a3e9f2249d27880cbf787ea2de32c400dd392f3322f76a7d6c72a13`.
- ZIP içinden çıkarılan APK dosyası SHA-256 `c3b3762951f8d4329f54daf95034c80acac9d7375d27729516f486467fd735ff`.
- APK, cihazda mevcut kurulumu kaldırmadan güncelleme testi için hazırlandı. Ancak mevcut telefondaki kurulu APK'nın imza parmak izi bağımsız okunamadığından cihaz üstünde yükseltme uyumluluğu henüz kesin doğrulanmadı.
- Hiçbir cihaz kurulumu, kullanıcı verisi, Worker, D1, production veya yayın değişikliği yapılmadı.
- Sıradaki görev: kullanıcının mevcut Lala360 kurulumunu kaldırmadan 0.3.2 APK üzerine güncelleme testi; ardından ORB'nin gerçek cihaz davranışını doğrulamak.


## 2026-12-29 — Sohbet içinde yerel konuşma tanıma (PR hazırlığı)

- Google/Android harici konuşma tanıma Activity ekranı yerine Android `SpeechRecognizer` doğrudan sohbet ekranına bağlandı; dinleme, sonuç ve hata callback'leri Lala360 içinde yönetiliyor.
- Mikrofon izni `RECORD_AUDIO` manifest'e eklendi ve ilk kullanımda Android runtime izni isteniyor. İzin reddedilirse mikrofon kullanılmıyor; arka planda veya sürekli dinleme başlatılmıyor.
- ORB LISTENING durumu yalnızca konuşma tanıma servisinin `onReadyForSpeech` / `onBeginningOfSpeech` callback'lerinde etkinleşiyor; sonuç, hata ve ekran kapanışında kapatılıyor.
- Değişiklik kapsamı: `MainActivity.kt`, `AndroidManifest.xml`, `DURUM.md`. Worker, D1, hafıza/veritabanı şeması, secret, staging ve production değişmiyor; mevcut yerel sohbet/hafıza verisine dokunulmuyor.
- PR #150: https://github.com/volkanntekcann-creator/lala360/pull/150 (taslak, açık; birleştirilmedi). Son head: `d7ac44ce9b1ab49bbe0a258eb088eb675175d139`.- Android CI #1020 (run ID `52529588867`) ve push CI #1019 (run ID `52529582959`) başarılı; Worker testleri, SQLite uyumluluk motorunda D1 migration testleri, Android unit testleri, Debug APK derlemesi ve APK imza doğrulaması geçti.
- Maintenance Watchdog #214 (run ID `52529589004`) başarılı; Worker, Memory Lab veri/evaluator kontrolleri, Android testleri, Debug APK derlemesi ve imza doğrulaması tamamlandı.- APK artifact ID `18148262711`; ZIP SHA-256 `edcabad123654990d11e132b945fac6582b3cdf4fc42f2ca036ccb72f60f57a1`; çıkarılmış APK dosyası `/mnt/data/lala360-pr150-debug.apk`, SHA-256 `d1f2e6c4d37b5309520f9f7971a7e46a8f17e2bc65f366f1ca1b2771942d5e7e`.
- APK paketi `com.lala360.app`, versionName `0.3.2`, versionCode `5`; aynı uygulama kurulumunun üzerine güncelleme testi için hazırlandı. Dosya CI imza doğrulamasından geçti.
- Fiziksel cihazda mikrofon izin istemi, uygulama içi dinleme, ORB LISTENING durumu, Türkçe metin tanıma ve iptal davranışı henüz doğrulanmadı. Kullanıcı cihaz testi bekleniyor.
- Worker, D1, hafıza/veritabanı şeması, secret, staging ve production değiştirilmedi; uygulama birleştirilmedi veya yayınlanmadı.


## 2026-12-29 — APK güncelleme uyumluluğu için sürüm artışı

- PR #150 incelemesinde mevcut APK ile aynı paket kimliği (`com.lala360.app`) ve aynı imza sertifikası doğrulandı; ancak yeni APK'nın `versionCode` değeri de önceki 0.3.2 sürümüyle aynıydı. Bu durum tek başına kurulum hatasının kök nedenini kanıtlamaz.
- Mevcut kurulumu kaldırmadan güncelleme senaryosunu netleştirmek için yalnızca Android uygulama sürümü `0.3.3` / `versionCode 6` olarak yükseltildi. Paket kimliği, imza ayarı, uygulama verileri ve çalışma mantığı değiştirilmedi.
- Bu değişiklik yalnızca PR #150 dalındadır; CI testleri ve yeni APK imza doğrulaması bekleniyor. Fiziksel cihazda kurulum sonucu henüz doğrulanmadı.
- Mevcut çalışan uygulama, Worker, D1, hafıza/veritabanı şeması, secret, staging ve production değiştirilmedi. PR birleştirilmedi ve kullanıcıya yayın yapılmadı.


## 2026-12-30 — Sesli yanıtı durdurma kontrolü (temiz main tabanı)

- PR #150 main dalına squash olarak alındıktan sonra TTS durdurma değişikliği ayrı bir temiz dalda yeniden uygulandı; konuşma tanıma kodu PR #150'den tekrar taşınmadı.
- Sesli yanıt sırasında görünür "Sesi durdur" kontrolü eklendi. Yeni mesaj gönderilince ve sesli yanıt kapatılınca devam eden TTS durdurulur.
- TTS başlangıç/bitiş/hata callback'leri oynatma durumunu arayüzle eşleştirir.
- Bu dal yalnızca TTS kontrolü değişikliğini içerir. Worker, D1, hafıza şeması, secret, staging ve production değiştirilmedi.
- PR #161 için Android CI #1094 (run ID `52709670861`) başarılı: Worker testleri, D1 migration uyumluluğu, Android unit testleri, Debug APK derlemesi, APK imza doğrulaması ve artifact yüklemesi geçti. APK artifact ID `18222089792` (15.9 MB).
- Maintenance Watchdog #252 (run ID `52709670838`) başarılı: Worker, Memory Lab doğrulamaları, Android test/build, APK imza doğrulaması ve artifact yüklemesi geçti.
- Gerçek cihazda TTS durdurma davranışı henüz test edilmedi; PR #161 açık taslak, merge edilmedi.
- PR #158 eski dalı koruyor; temiz dal üzerinden ayrı PR açılacak.

## 2026-12-30 — Ses durdurma özellikli yan yana test APK'sı

- Kullanıcının telefonda kurduğu ilk "Lala360 Kurulum Testi" APK'sının PR #168'in main tabanından üretildiği ve PR #161'deki TTS durdurma özelliğini içermediği tespit edildi.
- Bu test dalı PR #161'in TTS durdurma kodunu temel alır; debug paket kimliğine yalnızca `.test`, sürüm adına `-test` eki eklenmiştir. Beklenen paket kimliği `com.lala360.app.test`; normal uygulama kimliği `com.lala360.app` olarak kalır.
- Böylece test APK'sı hem görünür "Sesi durdur" kontrolünü hem yeni mesajda/ayar kapatıldığında TTS kesilmesini içerir ve eski uygulamanın yanına kurulabilir.
- Henüz CI/APK doğrulaması ve fiziksel cihazda özellik testi bekleniyor. Eski uygulama kaldırılmadı; Worker, D1, hafıza/veritabanı şeması, secret, staging ve production değiştirilmedi.
- Bu değişiklik PR olarak açılacak; birleştirme veya kullanıcıya yayın yapılmayacak.


## 2026-12-30 — Test APK ayrıştırma hatası için imza uyumluluğu

- Kullanıcı PR #169 APK'sını Android'e yüklerken "Paket ayrıştırılmasında bir sorun oluştu" hatası bildirdi. İndirilen APK'nın ZIP bütünlüğü sağlam ve CI v2 imza doğrulaması başarılıydı; cihazdaki gerçek kurulum hatasının kesin kök nedeni henüz doğrulanmadı.
- APK imza uyumluluğunu genişletmek için CI debug imzalama ayarında v1 (JAR) ve v2 şemaları birlikte etkinleştirildi. Bu, yalnızca test APK'sı imzalama yapılandırmasıdır; uygulama kodu, paket kimliği, Worker, D1, hafıza/veritabanı şeması veya kurulu uygulama değişmedi.
- Yeni CI ve APK imza doğrulaması bekleniyor. Yeni APK'nın fiziksel cihaz kurulumu henüz doğrulanmadı. PR #169 açık taslak; merge/yayın yapılmadı.


## 2026-12-30 — PR #169 cihaz testi ve imza yapılandırması düzeltmesi

- Kullanıcı PR #169 test APK'sını Android 13 cihazına başarıyla kurdu; uygulama açıldı.
- Fiziksel cihazda üç davranış ayrı ayrı doğrulandı: görünür "Sesi durdur" düğmesi TTS'yi kesiyor; yeni mesaj gönderildiğinde önceki TTS kesilip yeni mesaja geçiliyor; sesli yanıt ayarı kapatıldığında TTS hemen duruyor.
- Son imza uyumluluğu commit'inde Android Gradle Kotlin DSL derleme hatası bulundu: signingConfig mutable property üzerinden doğrudan ayarlanamaz. Android CI #1148 ve Maintenance Watchdog #269 bu derleme yapılandırması hatası nedeniyle başarısız oldu; APK üretilmedi.
- Düzeltme: v1 ve v2 imza bayrakları ciDebug signing config tanımının içine taşındı. Yeni commit için CI/APK doğrulaması yeniden bekleniyor.
- PR #169 açık taslak; merge veya kullanıcıya yayın yapılmadı. Mevcut ana uygulama ve verileri, Worker, D1, hafıza/veritabanı şeması, secret, staging ve production değiştirilmedi.


## 2026-12-30 — PR #169 son CI doğrulaması

- Son kaynak commit'i `a5a5d163ac1910be4a89f510c812b943a48da4af` için Android CI run #52780279066 başarılı: Worker testleri 97/97, D1 SQLite migration kontrolü, Android unit testleri, debug APK derlemesi, APK imza doğrulaması ve artifact yüklemesi tamamlandı.
- Maintenance Watchdog run #52780279174 başarılı; Android, Worker ve Memory Lab kontrolleri geçti.
- APK artifact ID: `18253381712`; ZIP boyutu 15,946,245 bayt. CI imza çıktısı v2=true, v1=false gösteriyor. Bu nedenle v1 imza etkinleştirme ayarının çıktıya yansımadığı not edildi; v2 imzası geçerli ve CI adımı başarılı.
- Kullanıcı Android 13 cihazında test uygulamasını kurup açtı ve üç TTS davranışını fiziksel olarak doğruladı. Bu doğrulama önceki test APK'sına aittir; son artifact'in yeniden kurulumu ayrıca yapılmadı.
- PR #169 açık taslak ve birleştirilmedi. Merge/yayın onayı bekleniyor. Ana uygulama ve verileri, Worker, D1, hafıza/veritabanı şeması, secret, staging ve production değiştirilmedi.


## 2026-12-30 — PR #169 squash merge

- PR #169 `fix(android): build installable voice-stop test APK` kullanıcı onayıyla taslak durumundan incelemeye hazır hale getirildi ve squash yöntemiyle main dalına birleştirildi.
- PR: https://github.com/volkanntekcann-creator/lala360/pull/169
- Merge commit: `18bc5f4b0bf7b6fa9912d29196539f75b85672bc`.
- Birleştirilen kapsam: görünür “Sesi durdur” kontrolü; yeni mesaj gönderiminde ve sesli yanıt kapatıldığında TTS'nin kesilmesi; debug APK'nın `.test` paket ekiyle normal uygulamanın yanına kurulabilmesi.
- Kullanıcı Android 13 cihazında önceki PR #169 test APK'sını kurup üç TTS davranışını doğruladı. Son CI artifact'i `18253381712` ayrıca cihaza yüklenmedi.
- Merge öncesi kaynak commit'i `a5a5d163ac1910be4a89f510c812b943a48da4af` için Android CI #52780279066 ve Maintenance Watchdog #52780279174 başarılıydı. APK v2 imzası doğrulandı; v1 imzası çıktıda etkin görünmedi.
- GitHub PR kaydı doğrulandı: PR #169 kapalı ve merged=true; merge commit yukarıdaki SHA'dır.
- Bu işlem kodun main dalına alınmasıdır; uygulama mağazası/kullanıcıya yayın, Worker deploy veya production değişikliği yapılmadı. Worker, D1 ve hafıza/veritabanı şeması değiştirilmedi.
- Sıradaki görev: main merge commit'i için CI sonuçlarını doğrulamak; ardından ayrı PR #161 ve eski test PR #168'in durumunu ele almak. Eski uygulama ve verileri korunur.


## 2026-12-30 — Yinelenen ses/test APK PR'larının kapatılması ve main CI

- PR #161 (TTS durdurma) ve PR #168 (yan yana kurulabilir debug APK) içerikleri PR #169 ile main dalına alındığı için yinelenen/eski taslak olarak kapatıldı; her ikisine de kapanış gerekçesi açıklama olarak eklendi.
- PR #161: https://github.com/volkanntekcann-creator/lala360/pull/161 — closed, merged=false.
- PR #168: https://github.com/volkanntekcann-creator/lala360/pull/168 — closed, merged=false.
- PR #169 ana uygulamaya alınmış tek kaynak PR olarak kaldı: https://github.com/volkanntekcann-creator/lala360/pull/169 — merged.
- Merge commit `18bc5f4b0bf7b6fa9912d29196539f75b85672bc` için tetiklenen Android CI #1164 iptal edildi; Gradle kurulumu sırasında durduğu için test veya APK sonucu üretmedi.
- Ardından DURUM.md dokümantasyon commit'i `da69503d9281f4869076e79c1fbb04252d364dd7` üzerinde Android CI #1166 başarılı tamamlandı. Worker testleri, D1 migration uyumluluk kontrolü, Android unit testleri, Debug APK derlemesi, APK imza doğrulaması ve artifact yüklemesi geçti.
- Bu nedenle main dalının güncel dokümantasyon commit'inde tam Android CI başarılıdır; doğrudan merge commit'ine ait CI iptal edilmiş olarak ayrıca kaydedildi.
- PR kapatma işlemleri kodu silmedi, merge etmedi ve çalışan uygulamayı etkilemedi. Worker, D1, hafıza/veritabanı şeması, secret, staging, production ve kullanıcıya yayın değiştirilmedi.
- Sıradaki görev: TTS ve test APK kapsamı tamamlandı. Sonraki geliştirme önceliği, Lala360 sesli etkileşim akışında kullanıcının durdurma/iptal kontrolünü uçtan uca gözden geçirmek ve ardından mevcut yol haritasındaki sıradaki küçük Android iyileştirmesine geçmektir.


## 2026-12-30 — PR #164 hava durumu teknik incelemesi

- PR #164 `feat(weather): add consent-based current weather lookup` açık taslak olarak incelendi: https://github.com/volkanntekcann-creator/lala360/pull/164
- PR head: `6e719c5d7a756763b454b5c33847c6f6c76256cd`; 8 dosya değişikliği, Android konum izni, cihazda şehir çözümleme, Worker `POST /weather`, Visual Crossing güncel koşulları ve testler.
- Android CI #1113 ve Maintenance Watchdog #254 başarılı; Worker, D1 migration, Android unit test/build, APK imza doğrulaması ve artifact adımları geçti.
- Visual Crossing'in resmi dokümanı anahtarsız Timeline API'yi doğruluyor. `appid=lala360` zorunlu API anahtarı değil, anonim istekler için isteğe bağlı uygulama etiketi. Çok kullanıcılı uygulamalarda isteklerin ortak backend üzerinden yapılması ve kullanımın uygulama genelinde sınırlandırılması gerekiyor; PR bu nedenle cihazdan doğrudan sağlayıcıya gitmek yerine Worker proxy kullanıyor.
- PR #164'ün tabanı eski main commit'i `a8331b755fc9134c227e4c334e666cf9960e3291`. Güncel main ile karşılaştırma `diverged`: PR 9 commit önde, main 5 commit önde. GitHub PR API `mergeable=false` döndürüyor. Bu nedenle PR mevcut haliyle birleştirilmemeli; önce güncel main üzerine temiz şekilde taşınmalı ve MainActivity çakışmaları giderilmelidir.
- Fiziksel cihazda hava durumu akışı henüz doğrulanmadı. Staging Worker dağıtımı da yapılmadı; dağıtım için kullanıcı onayı bekleniyor.
- Konum izni yalnızca şehir adı mesajda bulunmadığında hava durumu sorgusu sırasında istenir; ham koordinatlar Worker'a gönderilmez ve saklanmaz. Mevcut uygulama/veriler korunur.
- Bu incelemede kod, Worker, D1, secret, staging, production veya kullanıcıya yayın üzerinde değişiklik yapılmadı.
- Sıradaki görev: PR #164 değişikliklerini güncel main üzerine temiz bir dalda yeniden oluşturmak, çakışmaları gidermek ve test/CI/APK doğrulamasını tekrarlamak. Ardından staging Worker dağıtımı için kullanıcı onayı alınmalı; fiziksel cihaz testi bundan sonra yapılmalıdır.


## 2026-12-30 — Migration 0007: kalıcı vektör silme kuyruğu (güncel main portu)

- PR #151'in eski tabanlı değişiklikleri güncel main commit'i `e9e00418f1ac2335529691e4797d101cc2c26909` üzerine temiz bir dalda taşındı; eski PR doğrudan birleştirilmedi.
- Migration `0007_memory_vector_cleanup.sql` silme tombstone'una bağlı, kullanıcı/hatıra bazında tekil, durum kısıtlı bir kuyruk oluşturur; due/retry, kullanıcı-durum ve vector ID indeksleri içerir.
- Worker silme akışına idempotent enqueue, anlık vektör silme denemesi, zamanlanmış retry, lease token ile stale-worker fencing, bounded backoff, başarısız işler için kullanıcı kapsamlı görünüm ve manuel retry eklendi.
- SQLite migration testine yabancı anahtar, kullanıcı izolasyonu, mükerrer iş, geçersiz durum, due kayıt ve tombstone silinince kuyruk temizliği kontrolleri eklendi. Sentetik retry/lease/failure senaryoları ayrı test dosyasında taşındı.
- Yalnızca kaynak kodu ve testler değiştirildi. Remote D1 migration çalıştırılmadı; staging/production, gerçek kullanıcı verisi, secret, deployment, PR merge ve kullanıcıya yayın değişmedi.
- Güncel PR head `a6bd5049d872410f15c2d81d9d8b03a99a63b2f4` için Android CI #1212 (run `52811225243`) başarılı: Worker testleri, SQLite/D1 migration uyumluluğu, Android unit testleri, Debug APK derlemesi, APK imza doğrulaması ve artifact yüklemesi geçti. Maintenance Watchdog #295 (run `52810772220`) de başarılı.
- APK artifact ID `18265822182`, SHA-256 `e853490ce309b633f7044e49101961ac59bdeb76491665f324d3e8de412a2ede`. Remote D1 migration ve dağıtım yapılmadı.

## 2026-12-30 — PR #179 bağımsız güvenlik denetimi

- Denetlenen PR head: `d3e4dbbbf354e9c70de2008e3b2779adbe7177f9`; taban main: `e9e00418f1ac2335529691e4797d101cc2c26909`.
- Gerçek diff 16 dosya üzerinden incelendi. Migration 0007'nin birleşik `memory_deletions(user_id, memory_id)` anahtarına yabancı anahtar bağlantısı, (user_id, memory_id) benzersizliği, vector_id benzersiz indeksi ve durum CHECK kısıtı doğrulandı.
- Migration 0009 `BEFORE DELETE` trigger'ı, aynı kullanıcı ve hafıza için cleanup işi `completed` olmadan tombstone silinmesini durdurur. SQLite testleri pending kuyruk, kuyruksuz eski tombstone ve completed sonrası kontrollü cascade durumlarını çalıştırır.
- `processVectorCleanupQueue` gerçek Worker modülünden unit test edilir. Claim koşullu UPDATE ve lease token ile stale-worker fencing; zaman aşımı/Vectorize hatasında artan bekleme; altı kuyruk denemesi sonunda terminal `failed` durumu doğrulandı. İki kullanıcıdaki aynı memory_id için farklı persisted vector_id kullanımı test edildi.
- Cron `*/5 * * * *` yalnızca `wrangler.staging.toml` içinde tanımlıdır ve `scheduled()` handler'ı kuyruğu çalıştırır. Production `wrangler.toml` içinde Cron, D1 ve Vectorize binding'i yoktur; production cleanup bu config ile çalıştırılamaz ve production hazır kabul edilmez.
- Test sınırı: vector cleanup unit testleri gerçek üretim fonksiyonunu çağırır, ancak D1 sorgu davranışını fake adapter ile taklit eder. SQLite testi migration SQL'lerini gerçek SQLite üzerinde yürütür. Cloudflare Workerd + gerçek D1 + Vectorize entegrasyon testi bu PR'da yoktur.
- Önemli operasyonel sınır: altı başarısız kuyruk denemesinden sonra otomatik retry durur; tombstone korunur ve kullanıcı kapsamlı manuel retry endpoint'i gerekir. Terminal hata logu otomatik alarm/teslimat değildir. Üretim için izleme/uyarı ve başarısız işlerin operasyonel takibi zorunludur.
- `wrangler.staging.toml` ayrı staging D1 ve Vectorize adlarını/binding'lerini tanımlar. Secret `LALA_SESSION_SECRET` kaynakta bulunmaz ve staging deploy öncesi ayrıca yapılandırılmalıdır. Cloudflare hesabındaki gerçek binding/secret varlığı salt kaynak koduyla doğrulanamaz.
- Production `wrangler.toml` içinde D1 ve Vectorize binding'i bulunmadığından bu config ile scheduled cleanup gerçek production kuyruğunu işleyemez; handler güvenli şekilde skip eder. Production hazır kabul edilmez.
- Güncel kod ağacı `e1a758ba327ad152d9ca3dbf2288295a4f53dcfa` için Android CI #1236 (run `52817554992`) ve Maintenance Watchdog #320 (run `52817554904`) başarılı: Worker testleri 115/115, staging yapılandırma statik kontrolü, SQLite migration yürütmesi (0007 + 0009 trigger'ları), Android unit testleri, Debug APK derlemesi, APK v2 imza doğrulaması ve artifact yüklemesi geçti. Android APK artifact ID `18268598153`, SHA-256 `eabfd1a1dd9dfcf22767d1854a1648590a49f62de3ba35f4d9e9680442349e2c`; Watchdog APK artifact ID `18269210922`, SHA-256 `583cb6d784da4bc6456205036bbc58a47c9daf0a1b753c3f2637a751ae095d9c`.
- Bu PR head'i için Android CI #1223 (run `52815559565`) ve Maintenance Watchdog #307 (run `52815560284`) iptal edildi. Önceki CI #1218 bu head'den önceki commit'i doğruladığı için güncel head kanıtı sayılmaz. Bu dokümantasyon güncellemesi yeni CI çalıştırması başlatmak üzere aynı PR dalına eklendi.
- Denetimde migration/Worker kodunda doğrulanmış kritik bir veri izolasyonu veya tombstone atlama açığı tespit edilmedi. Buna rağmen gerçek Cloudflare entegrasyonu, terminal hata uyarısı ve production binding'leri açık üretim hazırlık kapılarıdır.
- Hiçbir remote D1 migration, gerçek kullanıcı verisi işlemi, staging/production deploy veya secret değişikliği yapılmadı. PR #179 main'e merge edildi; PR #187 açık ve merge onayı bekliyor.
- Sonraki adım: PR #187 merge onayı; ardından Android JWT oturumu ve sunucu hafıza izni entegrasyonunu ayrı PR olarak geliştirmek. Staging migration/deploy için ayrıca açık onay gereklidir.

## 2026-12-30 — PR #179 merge ve PR #187 temiz taşıma

- PR #179, güncel head `6177f3ee8ed4f9abeb978d30845f6af2c60022bd` için Android CI #1236 / Watchdog #320 başarılı doğrulamasından sonra squash yöntemiyle main'e birleştirildi.
- PR #179 merge commit'i: `86c1c5209248a7de2b539316e7c79734eb753fc8`. Migration 0007 ve 0009 main'de bulunuyor; remote D1'e uygulanmadı.
- Merge sonrası main Android CI run `52819510875` başarılı tamamlandı.
- PR #187 eski dalının PR #179'un son güvenlik düzeltmelerini tam taşımadığı doğrulandı. Özellikle eski dal 0009 tombstone koruma testlerini düşürüyordu ve vector cleanup yanıtındaki son davranışları geri alıyordu. Bu nedenle doğrudan rebase/merge yerine yeni main tabanlı temiz dal açıldı.
- Migration 0008, varsayılan kapalı kullanıcı bazlı izin ve grant/revoke audit tablolarını ekler. `/v1/privacy/memory-consent` GET/PUT uç noktaları JWT ile korumalıdır; kullanıcı kimliği yalnız JWT subject'inden alınır.
- `/v1/chat` kayıtlı hafıza bağlamını yalnızca hem sunucu izni açık hem istek bazlı izin true ise kullanır. İzin satırı yoksa veya okunamıyorsa fail-closed davranır.
- Ek güvenlik düzeltmesi: ortak uygulama token'ı kullanan legacy `/chat` route'u kullanıcı bazlı sunucu izni doğrulayamadığından istemci tarafından gönderilen kayıtlı hafıza notlarını artık modele aktarmaz. Sohbet geçmişi mevcut açık Boolean sözleşmesine göre ayrı tutulur.
- Migration 0008 tekrar çalıştırma testi, default-off, CHECK kısıtı, audit ve kullanıcı izolasyonu kontrolleri eklendi. PR #179'un 0009 tombstone/queue koruma SQLite testleri korunmuştur.
- Gerçek kullanıcı verisi, remote D1, Vectorize, staging/production secret veya deployment değişikliği yapılmadı.



## 2026-12-30 — PR #179 merge sonrası PR #187 bağımlılık ve migration sırası doğrulaması

- GitHub kayıtlarına göre PR #179, `86c1c5209248a7de2b539316e7c79734eb753fc8` merge commit'iyle main'e squash-merge edilmiş. Bu denetim oturumunda PR merge işlemi yapılmadı; mevcut çalışma emrinde merge onayı verilmemişti.
- PR #187'nin mevcut branch'i korunarak yalnızca PR base'i eski güvenlik dalından `main` olarak değiştirildi. Öncesindeki commit karşılaştırması güncel main'in PR #187 head'inin atası olduğunu gösterdiği için rebase/cherry-pick veya yeni branch oluşturma yapılmadı. Commit geçmişi korunmuştur. Güncel head `5a8a65e304c67987feaa150216bba3a1b7029aaf`, main'e göre 20 commit ahead / 0 behind.
- PR #187 GitHub mergeability `true`; Android CI `52821752061` ve Maintenance Watchdog `52821751957` başarılı. Son kod doğrulama head'i `06a822e...`; ardından yalnızca DURUM.md dokümantasyon güncellemeleri yapıldı.
- Migration dosyaları sıralı: 0007 vector cleanup, 0008 server memory consent, 0009 tombstone/queue guard. SQLite uyumluluk testi 0007 -> 0008 -> 0009 sırasını, 0008 tekrar uygulanmasını, 0009 trigger korumasını ve completed cleanup sonrası kontrollü cascade davranışını içeriyor.
- Staging read-only diagnostics workflow kaynak kodu incelendi. Workflow D1 info/migration listesi, aggregate satır sayıları, Vectorize index/metadata ve API/token-issuer secret adlarını salt okunur kontrol edecek şekilde tasarlanmış; ancak Cron schedule doğrulaması yapmıyor. Workflow yalnız `workflow_dispatch` ile çalışıyor ve bu oturumda çalıştırılmadı.
- Gerçek Cloudflare staging API çağrısı yapılmadı. Secret değerleri okunmadı; D1/Vectorize/Worker üzerinde değişiklik yapılmadı. Gerçek secret varlığı, kaynak binding'leri ve cron etkinliği henüz doğrulanmadı.


### PR #187 — güncel CI doğrulaması

- Son test head: `06a822e3d78f3653e1cdc96fadc959656c74c250`.
- Android CI run `52821752061`: başarılı; Worker `120/120`, SQLite migrations `0001–0009` ve server consent şeması doğrulandı, staging config statik kontrolü geçti, Android unit-test görevi geçti, Debug APK üretildi ve v2 imzası doğrulandı.
- Maintenance Watchdog run `52821751957`: başarılı; Worker `120/120`, Android build ve APK v2 imzası doğrulandı.
- Android APK artifact `18270702155`, SHA-256 `fa134ecee8834671d961725b5cdcf94a75d3b044cad6a1ed9b1b050cb74e5a87`.
- Watchdog APK artifact `18271290118`, SHA-256 `b09c68f0981da816fd50752a92b9e649fa3f78ae0d2102f495cc0c4392c9bba7`.
- Önceki iki CI denemesinde legacy `/chat` için eski hafıza aktarımını bekleyen bir test başarısız oldu. Uygulama fail-closed sözleşmesine göre düzeltildi; ilgili test güncellendi. Son iki CI run tamamen başarılı.
- Google ID token testleri RS256 imza, issuer, audience, expiration, nonce, nbf ve azp doğrulamasını sentetik anahtarlarla kapsıyor.
- Gerçek Cloudflare staging hesabı, D1, Vectorize ve secret varlığı bu CI'da incelenmedi; yalnızca statik yapılandırma doğrulandı.
- PR #187, kullanıcı onayı sonrası squash-merge edildi. Merge commit: `d5296c7d370a890ec5103145517d930b470ff889`. Migration 0008 yalnızca depoya eklendi; remote staging veya production'a uygulanmadı.


### PR #187 merge sonucu — 2026-12-30

- Kullanıcı açıkça onayladı; PR #187 squash-merge edildi.
- PR: https://github.com/volkanntekcann-creator/lala360/pull/187
- Merge commit / main SHA: `d5296c7d370a890ec5103145517d930b470ff889`.
- Merge öncesi PR head `327588fbcb33a941767fb7decb0b2c4e6f96e461`; son fark yalnızca `DURUM.md` idi. Kaynak kod aynı kaldı.
- Güncel head için Android CI `52822495129` ve Maintenance Watchdog `52822495341` başarılı.
- PR #187 Migration 0008 ve server-side consent kodu main'de. Remote D1 migration, staging/production deployment ve secret değişikliği yapılmadı.
- Sonraki iş: Android Google JWT oturumu, `/v1/chat` ve `/v1/privacy/memory-consent` entegrasyonu için ayrı küçük PR.


### Android Google JWT ve server consent entegrasyonu — PR hazırlığı

- PR #187 merge commit `d5296c7d370a890ec5103145517d930b470ff889` üzerine ayrı Android branch'i açıldı.
- Google Credential Manager challenge/nonce girişi, Android Keystore şifreli access/refresh session vault ve access-token yenileme eklendi.
- Android `/v1/chat` ve `/v1/privacy/memory-consent` API istemcisi eklendi. Consent GET başarısızsa kapalı kalır; açma işlemi sunucu onayı olmadan etkinleşmez. Kapatma yerelde anında uygulanır ve ağ hatasında aynı hesap için yeniden deneme işareti tutulur.
- Kimlik doğrulamalı sohbet ham yerel notları göndermez. Legacy ortak-token `/chat` çağrısı da artık local memory payload taşımaz.
- Yerel hafıza notlarının D1/Vectorize'a eşitlenmesi bu PR'ın kapsamı dışında; kullanıcıya bu ayrım Ayarlar ekranında gösterilir. Mevcut yerel notlar korunur.
- Mevcut TTS durdurma ve konuşma tanıma kodu korunmuştur. Debug APK'nın `.test` package suffix'i korunur.
- Unit testler: consent fail-closed parse, refresh zamanı, izin kapalı/açık history filtreleme ve ham hafıza notlarının request'e eklenmemesi.
- CI henüz tamamlanmadı; PR açıldıktan sonra Android/Worker/SQLite/APK sonuçları doğrulanacaktır.
- Staging/production deploy, remote migration, gerçek kullanıcı verisi veya OAuth secret değişikliği yapılmadı.


### PR #189 — Android JWT / server consent CI teslimatı

- PR: https://github.com/volkanntekcann-creator/lala360/pull/189
- Son doğrulama head: `43d058875b20c3f795607e6f3c3b5d936985f599`.
- Android CI run `52826282963`: success. Worker tests `120/120`, staging static config validation, SQLite migration compatibility, Android unit-test task, Debug APK build, APK signature verification and artifact upload passed.
- Maintenance Watchdog run `52826283058`: success. Worker `120/120`, Android unit-test task, Debug APK build and APK v2 signature passed.
- Android APK artifact `18271034350`, SHA-256 `59a92f1ecc1a74e328472966d709e5a0f42473dacdfa3db20a07ac702ec9a99a`; v2 true, v1/v3/v3.1/v4 false.
- Watchdog APK artifact `18272855327`, SHA-256 `0eab3b72b6a96bec50a23875253106831510d5960f4e44ac766c4f06652a6cfd`.
- Initial Kotlin compile failed because the shared refresh mutex declaration was missing. It was added; final CI passed.
- Google OAuth debug package must be `com.lala360.app.test` due the preserved debug suffix. Android OAuth client package/SHA-1 and Worker `GOOGLE_ANDROID_CLIENT_ID` mapping have not been live-verified.
- No physical-device sign-in, live Cloudflare staging diagnostics, remote migration or deployment was performed. Local memory-to-D1/Vectorize sync remains separate work.
- PR #189, `2c9ea2adc486b5defc6fdf3d87365efa1f462905` squash-merge commit'iyle 30 Aralık 2026'da `main` dalına birleştirildi. Android JWT oturumu ve server-side consent istemci entegrasyonu main'de; staging/production dağıtımı ve remote migration yapılmadı.


## 2026-12-31 — Android hesap kapsamlı yerel hafıza outbox eşitlemesi

- Android outbox kayıtlarına `ownerUserId` alanı eklendi. Yeni işlemler yalnızca o anda açık Google hesabıyla ilişkilendirilir; oturum yokken oluşturulan ve eski sürümden gelen sahipsiz kuyruk kayıtları hiçbir hesaba otomatik bağlanmaz.
- Eşitleme yalnızca sunucudan okunan hafıza izni açık olduğunda çalışır. İzin kapalıysa, oturum yoksa veya hesap kimliği eşleşmiyorsa sunucuya not gönderilmez.
- UPSERT mevcut `POST /v1/memories` uç noktasını sabit yerel ID ile kullanır; aynı ID mevcutsa `PUT` ile günceller. Sunucu tombstone yanıtı yeniden oluşturma olarak ele alınmaz. DELETE mevcut authenticated DELETE uç noktasını kullanır.
- Başarılı yanıt sonrası outbox yeniden okunur ve yalnızca aynı `operationId` silinir. Ağ hatası, hesap uyuşmazlığı veya sunucu tombstone çatışmasında kayıt kuyrukta kalır.
- Yerel MemoryItem kayıtları da ownerUserId taşır; hesap sahibi alanı JSON'a yazılır ve geri okunur. Eski/NULL alanlar boş kalır, hiçbir hesaba otomatik bağlanmaz. Çıkış yapılmışken silinen hesap bağlı not, önceki sahibini korur. Başlık ve ayrıntı sunucudaki tek metin alanına okunabilir satırlar halinde aktarılır.
- AI hafıza izni kapalıyken UPSERT gönderilmez; hesap sahibi doğrulanmış DELETE işlemleri yine gönderilebilir. Bir notun başka hesaba ait olduğu durumda aktif hesabın eşitleme filtresi bu DELETE'i göndermez. Bir işlem başarısız olursa bağımsız notların DELETE işlemleri kuyrukta bloke edilmez.
- Bu PR yalnızca Android -> Worker gönderimini kapsar; sunucudaki notları cihaza indirme/çoklu cihaz birleştirme bu kapsamda değildir.
- Migration, D1 şeması, Worker kodu, staging/production ve uygulama yayını değiştirilmedi. Yerel notlar ve mevcut kurulum korunur.
- Nihai hesap-kimliği koruması dahil head `1a3ea65ef2dd718d50d1b63c6433954aefdcfdad` için Android CI push run #1360 (52850015395), PR run #1361 (52850025196) ve Android/Worker/Memory Lab run #373 (52850025127) başarılı. Worker testleri, statik Worker ortam kontrolü, SQLite migration uyumluluğu, sentetik Memory Lab regresyonları, Android birim testleri, debug APK ve APK imza doğrulaması geçti. PR APK artifact ID 18282351863, SHA-256 `875878def1714bd217bd9cae543c3556f0a366e25a819ba68922d219d5e508d8`. `Workers Builds: volkan-os` adlı bağımsız kontrol başarısız; Lala360 Worker testlerinden ayrı.
- PR #194, 2026-12-31 tarihinde squash merge ile main dalına alındı. Merge commit: `49fdf801bec741dcb80a95dd57562aaa0072f6a1`. Main dalı bu commit'i gösteriyor. Fiziksel cihaz testi henüz yapılmadı; staging/production değişikliği ve kullanıcıya yayın yok.


## 2027-01-01 — Staging read-only erişim ve dal ayrışması denetimi

- `.github/workflows/cloudflare-staging-readonly-diagnostics.yml` GitHub Actions üzerinde etkin (`active`) olarak doğrulandı. Yalnızca `workflow_dispatch` ile ve `confirm_read_only=true` koşulunda çalışır; GitHub token izinleri `contents: read` ile sınırlandırılmıştır.
- Workflow Cloudflare token'ını yalnızca `secrets.CLOUDFLARE_API_TOKEN` üzerinden alır; token değerini yazdırmaz. D1/Vectorize sorguları ve Worker secret adlarını listeleme adımları kaynakta salt okunur görünür. Secret değerleri istenmez.
- Bu oturumdaki GitHub bağlantısında workflow dispatch eylemi bulunmadığından iş akışı çalıştırılamadı. GitHub bağlantısı Actions/Secrets yönetim uç noktalarına da erişim vermedi; dolayısıyla `CLOUDFLARE_API_TOKEN` varlığı, Cloudflare token kapsamı ve hesap erişimi doğrulanmadı. Gerçek D1/Vectorize, migration seviyesi, secret adları ve Cron etkinliği canlı olarak doğrulanmış değildir.
- Dal karşılaştırması: `main` HEAD `ddd6cc6878b350eabd48f7435ae838a9f34fc5ae`; `staging` HEAD `8e75232a1de877a8a937682533e22f9f2413419d`. GitHub compare sonucu `diverged`: main staging'den 206 commit ileride, staging main'den 169 commit ileride. Bu nedenle iki dal arasında otomatik merge/rebase veya staging güncellemesi güvenli varsayılmadı.
- `staging` dalındaki `backend/cloudflare-worker/migrations` klasöründe yalnızca 0001–0005 mevcut. `main` dalında 0006–0009 da mevcut. Özellikle 0007 Vectorize cleanup, 0008 server memory consent ve 0009 tombstone cleanup guard staging dalında yok. Bu, staging dalının kaynak kodu seviyesinde güncel main'den geride olduğunu kanıtlar; uzak D1'in gerçek migration seviyesini kanıtlamaz.
- Staging yapılandırması ayrı D1/Vectorize binding'leri ve `*/5 * * * *` Cron tanımlar. Production `wrangler.toml` içinde D1, Vectorize ve cleanup Cron tanımı yok. Cloudflare Dashboard'da ek binding bulunup bulunmadığı bilinmiyor.
- Hiçbir GitHub secret, Cloudflare kaynağı, D1/Vectorize verisi, migration, Worker, deployment veya Android uygulaması değiştirilmedi. Canlı staging/production hazır kabul edilmez.
- Sıradaki görev: staging dalının neden main'den ayrıştığını ve staging Worker'ın hangi commit'ten dağıtıldığını salt okunur deployment kayıtlarıyla doğrulamak. Dal senkronizasyonu, migration veya deploy için ayrı açık onay gerekir.


## 2027-01-01 — L-05 PR #201 tetikleme ve sınır testi güncellemesi
- Draft PR #201 açıldı: https://github.com/volkanntekcann-creator/lala360/pull/201. İlk PR head SHA `3266576036485e025ee2a8574b4ca81dc894fc0e` için `pull_request` olayıyla Android CI run #1443 ve Maintenance Watchdog run #386 oluşturuldu; bu, PR açılışının tetikleme sağladığını doğruladı.
- Karakter sınırı testi güçlendirildi: tek bir uzun mesajın karakter ortasından en yeni son eki korunur; `\n\n` ayırıcılarının 4.000 ve 8.000 karakter bütçelerine dahil olduğu tam içerik ve uzunluk eşitliğiyle doğrulanır.
- Test/DURUM güncellemesi sonrasında head değişti. Önceki SHA üzerindeki CI yeni head için kanıt değildir; son head için yeni CI, APK ve imza doğrulaması beklenir.
- PR kapsamı hâlâ altı dosya ile sınırlıdır; Android kaynakları, API sözleşmesi ve DB şeması değişmedi. PR #199/#200 içerikleri bu dala taşınmadı.
- Merge, canlı veri/migration, deployment ve yayın yapılmadı.


## 2027-01-01 — PR #200 main senkronizasyonu

- Kullanıcı onayıyla `main` dalı PR #200 dalına merge-commit yöntemiyle alındı; rebase uygulanmadı.
- Senkronizasyon öncesi main: `e8510a83abb4852f44cf284b422ac4623b0ab4a9`; PR head: `de297d360ceccae8a08cf32ff30ad2597e8c4b2f`.
- Yalnızca `README.md` ve `DURUM.md` uzlaştırıldı. L-05 Soru 1/2 kapalı, Soru 3 açık; `memoryStatus` P1 ve Issue #202 açık takip olarak kaydedildi.
- PR #200 yeni head SHA için Android CI sonucu bekleniyor. Eski base üzerinde başarılı olan run ID `53085720377` yeni head için CI kanıtı değildir.
- PR #200 merge edilmedi. PR #199'a dokunulmadı.

## 2027-01-01 — PR #199 izin yarış testleri ve güncel doğrulama

- PR #199 için deney dalında doğrulanan üç commit, PR dalına fast-forward olarak aktarıldı: `5f4c1458a660e87f6fbd2b0af7658faaf1678fd9` (eşzamanlı izin iptalinde PUT testi), `c2a4ec2b220a545c002036cbfe7db73c0bdc7bab` (eksik/kapalı/bozuk izin ayrımı) ve `5ea2ed1fd983a3f0e4ea4a60d1483469355f0f3e` (Worker testleri ve fake D1 davranış güncellemesi). Aktarım yalnızca PR dalındadır; main'e merge edilmedi.
- Sunucu davranışı: izin satırı yok veya enabled=0 ise POST/PUT 403 `MEMORY_CONSENT_REQUIRED`; enabled değeri beklenen 0/1 dışında bozuksa veya D1 izin okuması hata verirse 503 `MEMORY_CONSENT_UNAVAILABLE`. INSERT/UPDATE sorgularındaki atomik izin koşulları, ilk kontrol ile yazma arasındaki eşzamanlı iptalin yazmayı engellemesini sağlar. DELETE, AI hafıza izninden bağımsız olarak yalnızca aynı kullanıcıya ait kayıt için çalışır.
- Android outbox davranışı: UPSERT yalnızca sunucu izni doğrulanmış ve izin yüklemesi tamamlanmışken gönderilir. İzin kapalıyken hesaba bağlı bekleyen UPSERT notları cihazdaki kuyrukta kalır; kullanıcı izni açtığında sunucuya izin kaydı başarıyla yazılır ve ardından bekleyen notlar eşitlenir. Hesap sahibi bilinmeyen eski DELETE işlemleri aktif hesaba atanmaz; doğrulanmış hesap sahipli DELETE işlemleri izin kapalıyken de gönderilebilir.
- Sentetik Worker testleri: POST ve PUT için eşzamanlı izin iptali, eksik izin satırı, açıkça kapalı izin, bozuk izin değeri, D1 okuma hatası, izin kapalıyken DELETE ve mevcut kaydın değişmeden kalması kapsanır. Android outbox testleri izin kapalıyken UPSERT'in dışlanmasını ve sahipsiz DELETE'in başka hesaba bağlanmamasını kapsar.
- K2 hesap izolasyonu kırmızı-yeşil kanıtı ayrı deney zinciriyle tamamlandı: baseline CI `53075577951` başarılı, kasıtlı izolasyon bozma CI `53075816906` beklenen şekilde başarısız, düzeltme sonrası CI `53075913383` başarılı. Bu kanıt sentetik CI kapsamıdır; canlı Cloudflare veya fiziksel cihaz testi değildir.
- Üç commit'in deney dalındaki son head'i `5ea2ed1fd983a3f0e4ea4a60d1483469355f0f3e` için CI run `53076544996` oluşturuldu; APK artifact `18376177581` üretildi (SHA-256 `f24fe9ce4adaaff5760bcff183c16d3ebdeef5486c70e2c24a5df1d3a3fcb2ea`). PR dalına aktarılan yeni head için ayrıca CI gerekir; deney dalı sonucu PR head CI'si yerine geçmez.

- PR #199 head `8da6d8b00c94de7f071e477e738017f9e97bcc13` için Android CI run `53077308311` başarılı tamamlandı: Worker testleri, statik Worker yapılandırma kontrolü, SQLite migration uyumluluğu, Android unit testleri, Debug APK derlemesi, APK imza doğrulaması ve artifact yüklemesi geçti. APK artifact ID `18376451231`, SHA-256 `3ffc2361c9e8939045a23db3c9be8c7e763ec4248d1c1545dc51a27a8678780c`.
- Aynı head için Maintenance Watchdog run `53077308338` başarılı: Worker testleri, Memory Lab Python/JavaScript kontrolleri, benchmark dataset doğrulaması, evaluator regresyonları, Android unit testleri, Debug APK derlemesi ve imza doğrulaması geçti. Bu sentetik/staging kaynaklı testtir; canlı Cloudflare ve fiziksel cihaz doğrulaması değildir.

- PR #199 hâlâ taslak olarak tutulur. Birleştirme, migration, canlı D1/Vectorize işlemi, staging/production dağıtımı ve kullanıcıya yayın yapılmadı. Mevcut telefondaki kurulum ve yerel veriler değiştirilmedi.

### PR #197 — Vectorize retry açık noktaları

- PR #197 head `6f43b19dedd95f89f6e8a140ccbfe6532080294a`; önceki tabana göre CI run `53043975677` ve Maintenance Watchdog `53043975679` başarılı olarak kaydedilmişti. Bu CI sonuçları güncel main tabanında merge hazırlığı kanıtı değildir.
- Retry/backoff üst sınırı, dead-letter, kalıcı kuyruk takılması ve canlı Vectorize tutarlılık penceresi ayrıca incelenmelidir. PR #191 ile çakışma ve migration 0010 konusu ayrı karar kapısıdır.


---

# 2027-01-01 — L-05 Soru 3 karar kaydı hazırlandı

- Ayrı karar kaydı oluşturuldu: [docs/decisions/L05_QUESTION_3_MEMORY_FAILURE_POLICY.md](docs/decisions/L05_QUESTION_3_MEMORY_FAILURE_POLICY.md).
- Karar: İzin açıkça kapalı/eksikse hafıza yazımı 403 `MEMORY_CONSENT_REQUIRED`; izin değeri bozuksa veya D1 izin okuması başarısızsa 503 `MEMORY_CONSENT_UNAVAILABLE` ile reddedilir. Her iki durumda hafıza okunmaz/yazılmaz; modele yalnızca `user` geçmişi aktarılır ve sohbet devam eder.
- Belge; gerekçe, sessiz hafıza kaybı maliyeti, testle kanıtlanan davranış ile tasarım kararının ayrımı, PR #199/#201 referansları, gözden geçirme koşulları ve kapsam dışı maddeleri içerir.
- `memoryStatus` şeffaflık çözümü henüz uygulanmadı; bu belge API sözleşmesini veya uygulamasını onaylamaz. Ayrı P1 kapısıdır.
- Android CI YAML'ında `push` tetikleyicisi `main` dalını kapsıyor ve paths filtresi yok. Ancak PR #203 merge SHA'sında push run görünmediği için her main push'ın CI ile doğrulandığı iddia edilmiyor; tetikleme davranışının fiili kanıtı ayrıca izlenmeli.
- Bu PR yalnızca dokümantasyon içerir. Kod, API, şema, migration, D1/Vectorize, deployment veya yayın değişikliği yoktur.
- **PR merge edilmedi; merge onayı ayrı kapıdır.**


# 2027-01-01 — L-04 açık aktarım onayı ve L-02 uzlaştırma sınırları

## L-04 — Yerel hafıza aktarım politikası

- Sunucu hafıza izninin açılması, önceden birikmiş yerel UPSERT kuyruğunu otomatik gönderme yetkisi değildir; eski backlog ayrı önizleme ve açık onay gerektirir. İzin açıkken yeni oluşturulan not için yalnızca o notun yeni operationId kaydı gönderilebilir; eski backlog otomatik kapsama girmez.
- Onay ekranı yalnızca etkin Google hesabına ait, sahibi kesin olarak eşleşen bekleyen UPSERT işlemlerini gösterir; başka hesapların ve sahibi bilinmeyen eski kayıtların sayısı veya içeriği gösterilmez.
- Onay; ekranda gösterilen operationId kümesine, not başlığı/içeriğine ve tarih aralığına bağlıdır. Gönderimden önce etkin hesap ve her onaylı işlem yeniden doğrulanır. Önizlemeden sonra eklenen işlemler o onaya dahil edilmez.
- Hesap değişince açık önizleme kapanır ve aktarım durur. Başarılı sunucu yanıtı alınmadan outbox girdisi kaldırılmaz; hata durumunda işlem yerelde beklemeye devam eder.
- “Şimdi değil” hiçbir outbox kaydını değiştirmez ve uygulama açılışında tekrar eden uyarı üretmez. Kullanıcı aktarımı Ayarlar ekranından kendisi başlatabilir.
- Yerel aktarım iptali yalnızca seçilen hesaba ait bekleyen UPSERT outbox girdisini kaldırır; yerel hafıza notunu silmez ve sunucu DELETE isteği üretmez. Önceden sunucuya aktarılmış bir notun eski sürümü varsa sunucuda kalabilir. Buluttan silme, ayrı açık silme işlemidir.
- DELETE outbox işlemleri, AI hafıza izninden bağımsız veri sahibi silme talebi olarak mevcut akışta gönderilmeye devam eder.
- Uygulama kapsamı Android outbox ve UI ile sınırlıdır; Worker, API ve D1 şeması değiştirilmez. Merge ve kullanıcıya yayın ayrı onay kapılarıdır.

- Yeni not gönderimi tam operationId ile seçilir; aynı nota ait bekleyen DELETE varsa UPSERT önizlemesi ve gönderimi reddedilir. DELETE, consent'ten bağımsız owner-scoped silme talebi olarak ayrı akar.
- Önizleme sayısı farklı memoryId başına tek, en yeni bekleyen UPSERT kaydını gösterir; aynı memoryId için bekleyen DELETE varsa UPSERT gizlenir ve eski snapshot reddedilir. Tarih etiketi gerçek not oluşturulma tarihi değil, outbox kuyruğa alınma zamanıdır; kalıcı MemoryItem oluşturulma tarihi eklenmemiştir.
- Yerel aktarım iptali uyarısı notun telefonda kalacağını, sunucudaki eski sürümün silinmeyeceğini ve aynı ekrandan yeniden kuyruğa alınamayacağını açıkça belirtir. Yeniden kuyruğa alma arayüzü pilot öncesi ürün engelidir.
- Aktarım döngüsü ilk gönderim/ACK hatasında durur. Sahte gönderici testleri ilk başarılı + ikinci ağ hatası, aktarım sırasında hesap değişimi ve sunucu hata yanıtında ACK olmaması durumlarını kapsar.
- Hiç sunucuya ulaşmamış bir UPSERT silinse bile mevcut outbox akışı DELETE tombstone'u üretir ve owner hesabı aktif olduğunda consent kapalıyken de gönderir. Tombstone başlık/ayrıntı içermez; yalnız kayıt ve işlem kimliği ile owner bilgisi taşır. Bu muhafazakâr seçim, silme anında devam eden upload veya önceki oturum/cihaz kaynaklı sunucu sürümüne karşı idempotent silme sağlar.
- Ayarlar ekranında pasif bekleyen aktarım sayacı yoktur; kullanıcı önizlemeyi açmadan bekleyen kayıt sayısını göremez. Pasif sayaç pilot öncesi görünürlük işi olarak açık kalır; merge kapsamına dahil değildir.
- Fiziksel emülatör/cihaz testi yapılmadı; CI APK kanıtı cihaz kullanım testi yerine geçmez. Cihaz testi merge engeli değildir; pilot/yayın öncesi sentetik hesapla emülatör veya cihaz smoke testi zorunlu kapıdır.

## L-04 — Android outbox yinelenen mutation veri tutarlılığı

- Outbox tekilleştirme kapsamı birlikte `ownerUserId + memoryId` alanlarıdır. Aynı `memoryId` farklı hesaplarda bulunuyorsa bir hesabın enqueue, ACK veya yerel iptal işlemi diğer hesabın kaydını değiştirmez; farklı memoryId kayıtları da korunur.
- En yeni UPSERT sunucu ACK'i aldığında aynı hesap/not kapsamındaki kendisinden eski veya eşit sıralı UPSERT kopyaları temizlenir. ACK anında daha yeni bir mutation oluşmuşsa bu kayıt korunur.
- Yerel aktarım iptali seçilen UPSERT'i ve aynı hesap/not kapsamındaki daha eski UPSERT kopyalarını kaldırır; yerel MemoryItem kaydını silmez ve sunucu DELETE üretmez.
- DELETE ACK'i, aynı hesap/not kapsamındaki daha eski UPSERT kopyalarını da temizler. Bekleyen DELETE tombstone'u terminaldir; gecikmiş UPSERT onu yeniden oluşturamaz.
- Yeni mutation enqueue edilirken aynı hesap/not kapsamındaki eski mutation kayıtları tekilleştirilir. Başka hesaba ait veya başka memoryId'ye ait kayıtlar korunur. Owner bilgisi belirsizse başka hesap kaydı sahiplenilmez.
- Eşit `createdAtMillis` değerlerinde en yeni operasyon `operationId` alfabetik sıralamasıyla deterministik seçilir. Bu sıralama önizleme, onay doğrulama ve temizlik kararlarında aynıdır.
- Bu kurallar yalnız Android yerel outbox davranışıdır; API sözleşmesi, Worker, D1/Vectorize şeması veya migration gerektirmez. Pilot öncesi regresyon kapsamı ACK sonrası temizlik, iptal sonrası temizlik, DELETE ACK temizliği, hesap/not izolasyonu, enqueue tekilleştirmesi, eşit zaman damgası ve işlem sonrası boş önizlemeyi içerir.
- ACK/iptal temizliğinde sıralama anahtarı `(createdAtMillis, operationId)` çiftidir; yalnızca seçilen mutation'dan küçük veya eşit sıralı aynı hesap/not UPSERT kayıtları temizlenir. Ağ isteği sürerken eklenen daha yeni mutation korunur.

## 2027-01-01 — PR #208 yarış testleri ve outbox dispatcher sınırı

- PR #208 ek doğrulaması için üç doğrudan regresyon testi eklendi: eski önizleme iptalinde daha yeni UPSERT'in korunması; DELETE ACK sonrasında daha yeni UPSERT'in korunması; ownerless eski kayıtların enqueue/ACK/iptal boyunca korunması.
- Ownerless enqueue davranışı fail-closed hale getirildi: sahibi boş olan yeni mutation mevcut ownerless kayıtları tekilleştirip yeniden yazmaz; eski kayıtlar korunarak yeni işlem eklenir. Aynı memoryId için mevcut ownerless DELETE tombstone varsa sonraki ownerless mutation reddedilir. Ownerless kayıtlar hiçbir hesaba atanmaz ve hesap-bağlı ACK/iptal temizliğinin kapsamına girmez.
- Senkronizasyon kanıtı: saveMemoryMutation yalnız Compose onAdd/onDelete UI callback'lerinden çağrılır ve senkron SharedPreferences oku-değiştir-commit yapar. onCancelPendingTransfer, onConfirmPendingTransfers, yeni-not gönderimi ve syncPendingMemories ise lifecycleScope/Compose coroutine bağlamında Dispatchers.Main üzerinde çalışır. Ağ çağrısı suspend olsa da outbox yeniden okuma, liste hesaplama ve commit arasında suspension/dispatcher geçişi yoktur. Main thread guard bu varsayımı çalışma zamanında zorunlu kılar. Bu nedenle enqueue ile ACK'in yerel read-modify-write bölümleri aynı seri Main thread üzerinde kesintisizdir; ağ çağrısı kilit altında olsa da UI enqueue işlemi yalnızca ağ beklerken çalışabilir, ACK snapshot'ı okunup commit edilmesi arasında araya giremez.
- Senkronizasyon koruması Main thread ile çalışma zamanında zorunlu kılınır. Compose UI callback'lerindeki enqueue ve lifecycleScope/Compose coroutine içindeki ACK/iptal/sync işlemlerinin yerel SharedPreferences oku-değiştir-commit bölümleri aynı seri Main dispatcher üzerinde suspension olmadan çalışır.
- Yeni head `232699c0fb4fa2f62d4a4511b91044aaeafc96f5` doğrulaması: Push Android CI #1523 (run `53133348718`) ve PR Android CI #1524 (run `53133352699`) başarılı; Maintenance Watchdog #402 (run `53133352819`) başarılı. Her iki Android CI JUnit özeti 96 test, 0 failure, 0 error, 0 skipped (8 XML raporu). Worker testleri, statik yapılandırma kontrolü, SQLite migration uyumluluğu, Debug APK build ve imza doğrulaması geçti.
- Push APK artifact `18398597812`; PR APK artifact `18399760759`. Her iki APK SHA-256: `25960ce6a9d4d9ca58a211e2f6f9dba36a11f001605871c736669e43c66d5c8d`. Push ZIP digest: `70d86b9adde2cf500e4d1e28c299c9fafaf5aedb2bc56dfbebff345f7daa1145`; PR ZIP digest: `e1d185cce6b95f8be8ff02c19a2fad6135580320783a11df5058e23bcab5e002`.
- Aynı head üzerinde Cloudflare `Workers Builds: volkan-os` kontrolü `Failed / Not deployed`; pre-existing Issue #202 kapsamında ayrı izlenir. Production dağıtımı yapılmadı.
- 2027-01-01 GitHub salt okunur branch snapshot'ı: main `protected=false`, protection `enabled=false`, required status check enforcement `off`, contexts boş; repo ve parent rulesets listesi boş. Güncel main için `Workers Builds: volkan-os` required değildir. PR #206 geçmiş merge'inde bypass kullanılıp kullanılmadığına dair audit kaydı veya timeline kanıtı bulunamadı; geçmiş durum bilinmiyor olarak tutulur.

- Android CI, unit test adedini yalnız kaynak kodundaki @Test metot sayısıyla değil, Gradle JUnit XML raporlarından tests/failures/errors/skipped toplamlarını hesaplayarak GitHub Actions özetinde yayımlar.
