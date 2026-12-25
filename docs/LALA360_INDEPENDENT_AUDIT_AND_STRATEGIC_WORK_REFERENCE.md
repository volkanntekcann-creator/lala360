# LALA360 — Birleştirilmiş Bağımsız Denetim ve Stratejik Çalışma Referansı

**Sürüm:** 1.0  
**Belge tarihi:** 25 Aralık 2026  
**Belge durumu:** İnceleme için Draft PR  
**Baz alınan main commit:** `39f1f7d3e0abbbe4e3b9f5d02742933a678951b3`  
**Kapsam:** Ürün stratejisi, Android istemci, Cloudflare Worker, kimlik doğrulama, hafıza, güvenlik, test, kullanıcı deneyimi ve ticari doğrulama.

> Bu belge üç bağımsız AI denetim raporunun ortak bulgularını, çelişkilerini ve 24–25 Aralık 2026 tarihli GitHub salt-okunur kontrollerini birleştirir. Bir denetim raporundaki iddia, kaynak kodu veya test kanıtıyla doğrulanmadıkça kesin gerçek sayılmaz. Bu belge tek başına güvenlik sertifikası, hukuki görüş veya üretime hazır olma onayı değildir.

---

## 1. Amaç ve kullanım

Bu belge Lala360 için ortak çalışma referansıdır. Bundan sonraki araştırma, teknik inceleme, test planı, risk değerlendirmesi ve ticari kararlar bu çerçeveyle karşılaştırılacaktır.

Hedef, raporları olduğu gibi uygulamak değil:
- doğrulanmış olguları varsayımlardan ayırmak,
- raporlar arasındaki çelişkileri görünür kılmak,
- mevcut mimari kararları korumak,
- işleri etki, risk, maliyet ve doğrulama kolaylığına göre sıralamak,
- her iddia için ölçülebilir kanıt istemektir.

Bu belge mevcut README, DURUM.md ve özel teknik denetim belgelerinin yerine geçmez. Onları birbirine bağlayan üst seviye referanstır.

## 2. Ürün vizyonu ve değişmez ilkeler

Lala360'ın ürün vizyonu:

**İnsanın hayatını daha bilinçli, güvenli, özgür ve verimli yönetmesine yardımcı olan koruyucu kişisel AI yoldaşı.**

Temel yetenekler: Hatırla, Anla, Eşlik Et, Organize Et, Öngör ve gerektiğinde Uyar.

Çalışma ilkeleri:
1. Kullanıcının karar yetkisi ve özgürlüğü korunur.
2. Hafıza aktarımı varsayılan olarak kapalıdır; açık kullanıcı izni gerekir.
3. Gerçekleştirilmeyen bir işlem tamamlanmış gibi gösterilmez.
4. Bir özelliğin depoda bulunması, Android uygulamasında çalıştığı anlamına gelmez.
5. Bir CI çalışmasının başarılı olması, test edilmeyen güvenlik özelliklerinin kanıtı değildir.
6. Mevcut çalışan Android/Kotlin/Compose ve Cloudflare mimarisi gerekçesiz yeniden yazılmaz.
7. Yeni özellikler, kullanıcı değeri, güvenlik, kalite veya ticari hedefle açık ilişkisi varsa öncelik kazanır.
8. Gerçek kullanıcı verisi sentetik testlerde kullanılmaz.
9. Ürün kapasitesi doğrulanmadan görev, hatırlatıcı, bildirim veya arka plan davranışı vaat edilmez.
10. Kullanıcıya ait veri ve izinler üzerinde şeffaflık, veri minimizasyonu ve kullanıcı kontrolü esas alınır.

## 3. Üç bağımsız denetimin sentezi

### 3.1. Ortak ve güçlü bulgular

Üç raporun ortaklaştığı temel sonuç, mevcut Android istemcisinin güvenli, çok kullanıcılı ve ticari ölçekte sunulabilecek nihai ürün olmadığı; buna karşılık mevcut kod tabanının korunarak aşamalı biçimde iyileştirilebileceğidir.

Ortak bulgular:
- Eski Android sohbet akışında ortak statik bearer token kullanımı önemli bir güvenlik riskidir.
- Backend'de geliştirilen kullanıcı bazlı auth ve hafıza altyapısı ile mevcut Android istemcisi arasında entegrasyon boşluğu vardır.
- Hafıza izni, mesaj geçmişi, silme, güncelleme, kullanıcı izolasyonu ve retrieval birlikte test edilmelidir.
- Birim testleri ve yeşil CI, gerçek uçtan uca güvenlik ve ürün davranışını tek başına kanıtlamaz.
- Gerçek ürün yetenekleri ile kullanıcıya verilen vaatler eşleşmelidir.
- Fiyat, kullanıcı edinme maliyeti, devamlılık ve ödeme isteği doğrulanmadan ticari başarı iddia edilemez.
- Sıfırdan yazım yerine mevcut mimariyi koruyan küçük, test edilebilir değişiklikler tercih edilmelidir.

### 3.2. Raporlardan doğrudan alınmayan veya düzeltilen öneriler

Aşağıdaki noktalar otomatik karar olarak kabul edilmez:
- Google Sign-In tek olası kimlik doğrulama yöntemi değildir. Mevcut Google challenge/session API'si, hesap kurtarma, token yenileme/iptal ve sağlayıcı bağımlılığıyla birlikte değerlendirilir.
- Android Keystore, cihazdaki token saklamasını güçlendirir; ortak token mimarisini kullanıcı bazlı auth'a dönüştürmez.
- İki cihazlı senkronizasyon testi, tek hesapta kimlik doğrulama, veri sahipliği, izin ve silme güvenliği kanıtlandıktan sonra anlamlıdır.
- 50–100 kişilik beta, A/B fiyat testi veya kullanıcı görüşmesi otomatik olarak onaylanmış değildir.
- Tasarım/3D yatırımları ve yeni modüller güvenlik ve temel ürün doğruluğunun önüne geçirilmez.
- Denetim raporlarındaki 0–100 puanlar, ölçüm metodolojisi ve ham kanıtları bulunmadıkça nesnel performans metriği olarak kullanılmaz.
- Raporlarda yer alan maliyet ve gelir tabloları senaryo varsayımlarıdır; net kâr tahmini değildir.

### 3.3. Kanıt sınıfları

Her bulgu aşağıdaki sınıflardan biriyle raporlanır:
- **Doğrulandı:** İlgili kod, GitHub kaydı, test çıktısı veya kullanıcı cihazı sonucu doğrudan incelendi.
- **Kısmen doğrulandı:** Kod veya test altyapısı mevcut; ancak gerçek çalışma akışı kanıtlanmadı.
- **Varsayım/öneri:** Makul teknik veya ticari hipotez; test edilmedi.
- **Doğrulanamadı:** Erişim veya kanıt eksikliği nedeniyle hüküm verilemedi.
- **Tarihsel:** Önceki bir tarihte doğruydu; güncel durum için yeniden kontrol gerekir.

## 4. Teknik durum — 25 Aralık 2026 tarihli fotoğraf

### 4.1. Main dalı

Bu belge hazırlanırken GitHub API üzerinden `main` dalı şu commit'e işaret ediyordu:

`39f1f7d3e0abbbe4e3b9f5d02742933a678951b3`

Commit mesajı: `fix: escape shell summary values in Cloudflare diagnostics (#101)`.

Bu, 25 Aralık 2026 tarihli inceleme fotoğrafıdır; sonraki değişiklikler bu belgeyi otomatik olarak güncellemez.

### 4.2. Android ve ortak token

PR #99'un başlığı `feat(android): secure client token with Android Keystore`; PR 25 Aralık incelemesinde açık ve Draft olmayan durumdaydı.

PR açıklamasına göre:
- `TokenVault.kt` ile AES-256-GCM ve Android Keystore tabanlı token saklama eklendi.
- `MainActivity.kt` içindeki token okuma/yazma noktaları TokenVault üzerinden geçirildi.
- Legacy düz metin token, şifreli kopya doğrulanmadan silinmiyor.
- Yeni token ayrı pending anahtara yazılıp doğrulandıktan sonra etkinleştiriliyor.
- Android sürüm bilgisi 0.3.2 / versionCode 5 olarak güncellendi.
- PR açıklaması gerçek cihaz/Keystore doğrulamasının CI kapsamına dahil olmadığını belirtiyor.

**Güvenlik yorumu:** Keystore, token'ın cihazda saklanmasını iyileştirir. Tüm istemciler aynı statik bearer token'ı paylaşıyorsa, ortak token'ın uygulama çalışırken kötüye kullanılması riskini tek başına ortadan kaldırmaz. Kullanıcı bazlı oturum ve iptal edilebilir kimlik bilgileri gereklidir.

### 4.3. Backend auth ve kalıcı hafıza

Önceki salt-okunur incelemelerde Worker tarafında aşağıdaki bileşenler görülmüştür:
- `/v1/auth/challenge`
- `/v1/auth/google`
- `/v1/auth/refresh`
- `/v1/auth/logout`
- JWT doğrulama
- Kullanıcıya bağlı D1 hafıza işlemleri
- Silme işaretleri/tombstone yaklaşımı
- Vectorize retrieval

Bunların kodda bulunması Android istemcisinin bunları kullandığını veya üretimde güvenli biçimde çalıştığını kanıtlamaz. İstemci entegrasyonu ve gerçek staging/production davranışı ayrı doğrulama kapılarıdır.

### 4.4. Açık PR'ların 25 Aralık görünümü

| PR | Başlık/kapsam | O anki durum | Önemli not |
|---|---|---|---|
| [#99](https://github.com/volkanntekcann-creator/lala360/pull/99) | Android Keystore token saklama | Open, non-draft | `MainActivity.kt` ve `app/build.gradle.kts` değiştiriyor. |
| [#102](https://github.com/volkanntekcann-creator/lala360/pull/102) | Silinmiş hafıza ve stale-vector guard testleri | Open, Draft | `v1-worker.test.js` değiştiriyor. |
| [#13](https://github.com/volkanntekcann-creator/lala360/pull/13) | Cloudflare D1 persistent memory | Open, Draft | Android, Worker, migration ve CI dosyalarında geniş kapsamlı değişiklikler içeriyor. |

**Dosya çakışması bulgusu:** PR #99 ve PR #13 aynı iki Android dosyasını değiştiriyor: `app/build.gradle.kts` ve `app/src/main/java/com/lala360/app/MainActivity.kt`. Bu nedenle ikisi sırayla ve diff karşılaştırması yapılmadan birleştirilmemelidir.

PR #102'nin gözlenen değişiklik listesi yalnızca `backend/cloudflare-worker/test/v1-worker.test.js` dosyasını içeriyordu. PR #13'ün gözlenen Worker test değişikliği `test/worker.test.js` dosyasındaydı. Dosya düzeyinde doğrudan çakışma görünmemesi, davranışsal bağımlılık bulunmadığını kanıtlamaz.

PR #13 ayrıca Android ve Worker kapsamını geniş biçimde değiştiriyor. Bu PR topluca merge edilmek yerine mevcut onaylı mimari ve daha önce hazırlanmış D1 ayırma planına göre küçük, bağımsız parçalara ayrılarak incelenmelidir.

### 4.5. CI kanıtları

25 Aralık incelemesinde aşağıdaki workflow çalışmaları başarılı görünüyordu:
- [Maintenance Watchdog — 25 Aralık](https://github.com/volkanntekcann-creator/lala360/actions/runs/51770759757)
- [Memory Lab Autonomous Control Cycle — 25 Aralık](https://github.com/volkanntekcann-creator/lala360/actions/runs/51759249773)
- [Android CI — PR #102](https://github.com/volkanntekcann-creator/lala360/actions/runs/51633205150)
- [Maintenance Watchdog — PR #102](https://github.com/volkanntekcann-creator/lala360/actions/runs/51633205155)

Bu sonuçlar yalnızca ilgili workflow adımlarının başarılı olduğunu gösterir. Android cihaz davranışı, gerçek kullanıcılar arası izolasyon, production veri güvenliği veya bütün uçtan uca senaryoların geçtiği şeklinde yorumlanamaz.

## 5. Hafıza izni ve veri güvenliği sözleşmesi

Aşağıdaki kararlar önceki kullanıcı onayıyla kabul edilmiş proje kurallarıdır ve yeni bir karar alınmadıkça korunur.

### 5.1. İzin davranışı

Tek kaynak alanı: `memorySource`. Android isteğinde izin bilgisi `memory_permission` alanıyla taşınır.

- Alan eksik/geçersiz: Worker hafıza notlarını ve assistant geçmişini modele göndermez.
- `false`: Hafıza notları gönderilmez; istemcinin filtrelediği temiz mesaj geçmişi kullanılabilir.
- `true`: İzin verilen hafıza notları ve uygun geçmiş kullanılabilir.

İzin kapalıyken hafızaya dayalı eski assistant mesajları sonraki giden geçmişten filtrelenmelidir. Eski/unknown kaynaklı assistant mesajları da izin kapalıyken dışarıda bırakılır.

### 5.2. Kaynak rozeti

Tam metin: **Hafıza notlarıyla yanıtlandı**

Rozet yalnızca hafıza notları gerçekten modele gönderildiğinde gösterilir. Model'e not gönderilmediyse kaynak `none` olmalıdır. Modelin kendi yanıtında hafızadan yararlandığını iddia etmesi tek başına rozet gerekçesi değildir.

### 5.3. Silme ve opt-out açıklaması

İzin kapatmak daha önce sunucuya gönderilmiş verileri otomatik olarak silmez. Kullanıcıya bu ayrım açıkça anlatılmalıdır.

Silme testleri en azından şu noktaları kapsamalıdır:
- D1 kaydının silinmesi veya tombstone ile geçersiz kılınması,
- Vectorize sonucunun D1 doğrulamasını aşamaması,
- Silinmiş notun sonraki retrieval'da geri dönmemesi,
- Offline outbox tekrarlarının idempotent olması,
- Kullanıcılar arası veri erişiminin engellenmesi.

## 6. Önceliklendirilmiş çalışma planı

### P0 — Güvenli temel ve bağımlılıkların çözülmesi

**P0.1 — PR bağımlılık ve çakışma haritası**
- Sorumlu: AI çalışma ortağı
- Çıktı: PR #99, #102 ve #13 için güncel branch/head/base SHA, değişen dosyalar, CI durumu, bağımlılık ve güvenli işlem sırası.
- Durum: İlk dosya düzeyi inceleme yapıldı; tam diff ve güncel mergeability incelemesi bekliyor.
- Doğrulama: GitHub PR metadata, commit karşılaştırması ve dosya diff'leri.
- Sınır: Merge yapılmaz.

**P0.2 — Android auth geçiş tasarımı**
- Sorumlu: AI çalışma ortağı
- Çıktı: Eski ortak token ve `/chat` akışından kullanıcı bazlı session sistemine geçiş planı.
- Durum: Bekliyor.
- Doğrulama: API sözleşmesi, challenge, token doğrulama, refresh, logout, iptal, hesap değişimi ve legacy migration test senaryoları.

**P0.3 — Hafıza izin ve silme doğrulaması**
- Sorumlu: AI çalışma ortağı
- Çıktı: İzin, history filtering, update/delete, source badge ve tombstone test matrisi.
- Durum: Test ilkeleri tanımlı; güncel uçtan uca kanıt bekliyor.
- Doğrulama: Sentetik veriyle test; yetkisiz hafıza aktarımı ve silme sonrası retrieval sızıntısı sıfır.

### P1 — Operasyonel güvenilirlik

**P1.1 — D1/Vectorize tutarlılığı**
- Sorumlu: AI çalışma ortağı
- Çıktı: D1 otoritesi, tombstone ve vektör indeks davranışı için test ve gözlem planı.
- Doğrulama: Silinen/erişimi kaldırılan kaydın modele dönmemesi.

**P1.2 — Rate limiting ve abuse koruması**
- Sorumlu: AI çalışma ortağı
- Çıktı: Kullanıcı bazlı kota, IP tabanlı sınırlar, 429 davranışı, retry ve maliyet koruma değerlendirmesi.
- Doğrulama: Sınır aşımı ve meşru kullanıcı etkisi testleri. Edge/colo kapsamlı limitler küresel hesap kotası gibi sunulmaz.

**P1.3 — Entegrasyon ve regresyon testleri**
- Sorumlu: AI çalışma ortağı
- Çıktı: Android–Worker–D1 akışları için sentetik test paketi ve CI kapıları.
- Doğrulama: Testlerin gerçekten çalıştığı ve başarısız testin merge'i engellediği kanıtı.

**P1.4 — Veri akışı ve hukuki hazırlık**
- Sorumlu: AI çalışma ortağı; hukuki değerlendirme için yetkin uzman
- Çıktı: Veri envanteri, işleme amaçları, saklama/silme süreleri, üçüncü taraf aktarım ve aydınlatma taslağı.
- Doğrulama: Teknik akışla belge tutarlılığı ve yayın öncesi uzman incelemesi.
- Not: Açık rıza her veri işleme faaliyeti için otomatik ve tek hukuki dayanak olarak varsayılmaz.

### P2 — Ticari doğrulama

**P2.1 — Problem ve rakip araştırması**
- Sorumlu: AI çalışma ortağı
- Çıktı: İlk hedef segment, gerçek problemler, mevcut alternatifler, kamuya açık yorumlar ve rakip fiyatları.
- Doğrulama: Kaynaklı araştırma; gerçek kullanıcı görüşmesi, telefon araması veya yüz yüze ziyaret kullanılmaz.

**P2.2 — Fiyat ve maliyet modeli**
- Sorumlu: AI çalışma ortağı
- Çıktı: Kullanım senaryosu bazında model, Workers AI, D1/Vectorize, ödeme, vergi, destek ve operasyon maliyetleri.
- Doğrulama: Açık varsayımlar, duyarlılık analizi ve CAC/churn belirsizlikleri.

**P2.3 — Pilot hazırlığı**
- Sorumlu: AI çalışma ortağı; karar sahibi kullanıcı
- Çıktı: Güvenlik, ürün kapasitesi, destek, ölçüm ve geri dönüş koşulları belirlenmiş pilot planı.
- Doğrulama: Ön koşullar ve ayrı kullanıcı onayı.

## 7. Kabul kriterleri

Aşağıdakiler hedef kabul kriterleridir; gerçekleşmiş sonuç değildir.

| Alan | Hedef |
|---|---|
| Hafıza izni | Yetkisiz hafıza aktarımı: 0 |
| Silme | Silme sonrası retrieval sızıntısı: 0 |
| Veri izolasyonu | Kullanıcılar arası yetkisiz erişim: 0 |
| İşlem doğruluğu | Gerçekleşmemiş işlem için başarı iddiası: 0 |
| Token yaşam döngüsü | Refresh, logout, iptal ve hesap değişimi testleri geçmeli |
| Tekrar deneme | Yinelenen kayıt/operasyon: 0 |
| Hatırlatma | Planlama, zamanlama ve teslimat ayrı ayrı kanıtlanmalı |
| Sentetik retrieval benchmark | Recall hedefi en az %95 |
| Sentetik uyarı benchmark | Doğruluk hedefi en az %90 |
| Yanlış uyarı | Hedef en fazla %5 |

Her test kaydı şu alanları taşır: Test ID, App version, Preconditions, Input, Expected result, Actual result, PASS/FAIL ve Error. Test çalıştırılmadan PASS denmez.

## 8. Ticari varsayımlar ve finansal disiplin

99–149 TL/ay aralığı doğrulanmış fiyat değil, araştırılacak hipotezdir.

Gelir senaryoları net kâr olarak sunulmaz. Model maliyetinin yanında ödeme komisyonu, vergi, iade, destek, CAC, churn, kullanım yoğunluğu ve operasyon giderleri dikkate alınır.

Reklam veya kişisel veri satışı, Lala360'ın gizlilik değer önerisiyle uyumsuz olduğu için önerilen gelir modelleri arasında değildir.

## 9. Yönetim, onay ve çalışma sınırları

AI çalışma ortağı aşağıdaki işleri bağımsız yürütebilir:
- salt-okunur repo ve doküman incelemesi,
- kamuya açık pazar ve rakip araştırması,
- test tasarımı ve sentetik test hazırlığı,
- risk/maliyet analizi,
- dokümantasyon ve taslak PR hazırlığı.

Açık onay gerektiren işlemler:
- para harcama ve ücretli abonelik,
- PR merge,
- üretim kodu veya kritik mimari değişikliği,
- production deploy,
- D1/Vectorize şema veya kritik veri değişikliği,
- secret/signing key işlemleri,
- uygulama yayınlama,
- geri alınması zor işlemler.

### 9.1. Kullanıcı görüşmesi kapısı — çözülmemiş yönetişim konusu

Önceki VOLKAN OS kuralında, ilk beş gerçek kullanıcı görüşmesi tamamlanmadan Lala360 ürün geliştirme veya production dağıtımı yapılmaması yönünde bir kapı tanımlanmıştır. Kullanıcı daha sonra telefonla, yüz yüze veya doğrudan görüşme yapmayı istemediğini; pazar doğrulamasının internet araştırması ve kamuya açık verilerle yürütülmesini istediğini belirtmiştir.

Bu iki karar arasında açık bir yönetişim çelişkisi vardır. Kullanıcı bu kapıyı açıkça değiştirmedikçe:
- salt-okunur inceleme,
- dokümantasyon,
- araştırma,
- sentetik test tasarımı

devam edebilir; yeni ürün kodu geliştirme ve production dağıtımı başlatılmaz. Bu konu kullanıcı kararıyla güncellenmelidir.

## 10. Haftalık raporlama standardı

Her haftalık rapor şu başlıkları içerir:
1. Tamamlanan işler
2. Ölçülebilir sonuçlar ve kanıt
3. Açık işler ve gecikme nedenleri
4. Yeni fırsatlar
5. Riskler ve gerekli kararlar
6. Önümüzdeki haftanın en önemli üç önceliği

Her görev için sorumlu, beklenen çıktı, durum ve doğrulama yöntemi belirtilir.

Durumlar:
- **Tamamlandı:** Kanıt mevcut.
- **Devam ediyor:** İşlem başladı ve ilerleme kanıtı var.
- **Bekliyor:** Henüz başlamadı.
- **Engellendi:** Yetki, erişim veya bağımlılık eksik.
- **Doğrulanamadı:** İddia mevcut, yeterli kanıt yok.
- **Tarihsel:** Önceki tarihli durum; güncel doğrulama gerekli.

## 11. İlgili mevcut proje belgeleri

Bu referans aşağıdaki belgelerle birlikte okunmalıdır:
- `DURUM.md` — kronolojik proje ve PR kaydı.
- `docs/PERSISTENT_MEMORY_PR13_AUDIT.md` — PR #13 salt-okunur denetimi.
- `docs/PERSISTENT_MEMORY_DECISION_PLAN.md` — kalıcı hafıza karar planı.
- `docs/D1_MEMORY_EXTRACTION_PLAN.md` — D1 taslağını güvenli bileşenlere ayırma planı.
- `docs/MEMORY_TRANSFER_CONSENT_P0.md` — hafıza aktarım izni P0 sözleşmesi.
- `docs/PERSISTENT_MEMORY_ARCHITECTURE_AUDIT.md` — kalıcı hafıza mimarisi denetimi.
- `docs/RESEARCH_QUALITY_LABS.md` — araştırma ve kalite laboratuvarları.
- `docs/DESIGN_SYSTEM_1_0.md` ve `docs/DESIGN_IMPLEMENTATION_AUDIT.md` — tasarım sistemi ve uygulama denetimi.

## 12. Değişiklik yönetimi ve ana karar

Bu belge yaşayan referanstır. Yeni denetimler, PR'lar veya test sonuçları geldiğinde:
- iddialar mevcut kaynaklarla karşılaştırılır,
- doğrulanmış bilgiler güncellenir,
- çelişkiler ve çözülmemiş kararlar açıkça işaretlenir,
- onaylı mimari kararlar gerekçesiz değiştirilmez,
- yeni işler etki, aciliyet, maliyet, süre ve başarı olasılığına göre sıralanır.

**Ana karar:** Lala360 sıfırdan yazılmayacaktır. Mevcut Android ve Cloudflare temeli korunacaktır. Öncelik, kullanıcı bazlı kimlik doğrulama, hafıza izni/silme güvenliği, Android–backend entegrasyonu ve bunları kanıtlayan testlerdir. Ticari genişleme ve yeni özellikler bu temelin üzerine kurulacaktır.

**Bu belgeyi onaylayan kullanıcı, bu belgeyi çalışma referansı olarak kabul eder; bu onay PR merge, production deploy, D1/Vectorize değişikliği veya ürün kodu değişikliği onayı anlamına gelmez.**
