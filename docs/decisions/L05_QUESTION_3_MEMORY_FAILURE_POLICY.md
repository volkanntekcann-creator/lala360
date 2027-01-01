# L-05 Soru 3 — Hafıza yazma hatası ve hafızasız sohbet karar kaydı

- **Kayıt tarihi:** 2027-01-01
- **Durum:** Ürün/mimari kararı belgelendi; uygulama davranışının kapsamı aşağıdaki kanıt etiketleriyle sınırlıdır.
- **Karar tabanı:** `main` commit `af3f04f70dd68573215706609f3c70fa2604e53c`
- **İlgili değişiklikler:** [PR #199](https://github.com/volkanntekcann-creator/lala360/pull/199), [PR #201](https://github.com/volkanntekcann-creator/lala360/pull/201)

## Karar

Hafıza yazma işlemi, izin durumunun bozuk olması veya gerekli D1 izin okumasının başarısız olması nedeniyle izin doğrulanamadığında **503 Service Unavailable ile durur**. İzin kaydının açıkça bulunmaması ya da kapalı olması ise ayrı bir ret durumudur ve mevcut sözleşmede **403** döndürür; 503 ile karıştırılmamalıdır. Bu hata koşullarında sohbet endpoint'i güvenli biçimde hafızasız devam eder: kullanıcı geçmişi korunabilir; izin koşulu sağlanmayan assistant geçmişi ve hafıza notları modele aktarılmaz.

Bu karar, yazma işlemini sessizce başarılı göstermemeyi ve hafıza katmanındaki belirsizliği sohbetin tamamını kullanılamaz hâle getirmeden sınırlandırmayı amaçlar.

## Gerekçe

- **Tutarlılık:** İzin durumu veya D1 erişimi doğrulanamıyorsa yazmaya devam etmek, yarım/çelişkili hafıza üretme ve istemci ile sunucu durumlarının ayrışması riskini doğurur. Bu nedenle yazma fail-closed davranır.
- **Sohbetin bağımsız değeri:** Hafıza kullanılamasa bile kullanıcının o anki mesajı ve izin verilen kullanıcı geçmişi üzerinden sohbetin değer üretmesi mümkündür. Hafıza altyapısı arızası, temel sohbet işlevini gereksiz yere kesmemelidir.
- **Güven sınırı:** Hafıza yazma yetkisi ve assistant geçmişinin modele aktarılması ayrı ayrı izin kapılarına bağlıdır. İzin belirsizliği hafıza kullanımını kapatır; kullanıcı mesajlarıyla sınırlı sohbet devam edebilir.

## Kullanıcı maliyeti ve şeffaflık açığı

Kullanıcı, hafıza yazımı başarısız olduğunda konuşmanın devam etmesini “Lala hatırladı” veya “not kaydedildi” şeklinde algılayabilir. Sonradan ilgili bilginin hatırlanmaması, **sessiz hafıza kaybı** hissi ve güven kaybı yaratabilir.

Önerilen giderim, sohbet yanıtında hafıza durumunu açıkça gösterecek bir `memoryStatus` sözleşmesi (ör. `active`, `disabled`, `unavailable`) ve buna bağlı Android arayüz göstergesidir. **Bu giderim henüz uygulanmadı.** Mevcut API'nin böyle bir alan döndürdüğü veya Android'in bu durumu gösterdiği iddia edilmemelidir. Bu karar kaydı tek başına `memoryStatus` API'sini onaylamaz.

## Kanıt ve iddia etiketleri

| İfade / davranış | Kanıt etiketi | Kapsam ve sınır |
|---|---|---|
| D1 izin kaydı okunamazsa sohbet 200 ile devam eder ve yalnızca izinli user geçmişi modele aktarılır. | **Testle kanıtlandı — sentetik** | PR #199 birleşik Worker regresyonu; fake-D1 izin okuma hatası enjekte edilir. Gerçek Cloudflare D1 arızası testi değildir. |
| Aynı D1 izin okuma hatasında hafıza POST işlemi 503 `MEMORY_CONSENT_UNAVAILABLE` döndürür ve kayıt oluşmaz. | **Testle kanıtlandı — sentetik** | PR #199 birleşik Worker regresyonu; fake-D1 hata enjeksiyonu. |
| İzin açıkça kapalı/eksikse yazma 403 ile; izin değeri bozuksa veya D1 izin okuması başarısızsa 503 ile fail-closed reddedilir. Atomik INSERT/UPDATE koşulları yazma anında izni yeniden kontrol eder. | **Testle kanıtlandı — sentetik + kod incelemesi** | PR #199 POST/PUT izin ve yarış regresyonları; fake-D1 interleaving. Gerçek D1 eşzamanlılık testi yapılmış değildir. |
| Sunucu izin okuması başarısız olduğunda assistant geçmişi düşürülür; user geçmişiyle sohbet devam eder. | **Testle kanıtlandı — sentetik** | PR #199 birleşik regresyonları ve PR #201 geçmiş/izin regresyonları. |
| Yazmanın durdurulması, tutarsız/yarım hafıza riskini azaltır; hafızasız sohbetin sürmesi temel sohbet değerini korur. | **Tasarım kararı / gerekçe** | Test sonucu değil; ürün ve güvenlik tercihidir. |
| Sessiz hafıza kaybı algısı kullanıcı güvenini zedeleyebilir. | **Ürün riski — henüz kullanıcı araştırmasıyla ölçülmedi** | Nitel risk değerlendirmesidir; nicel kullanıcı araştırması sonucu değildir. |
| `memoryStatus` ile kullanıcıya görünür durum sunulması gerekir. | **Öneri — uygulanmadı ve onaylanmadı** | Ayrı P1 API sözleşmesi ve Android uygulama kararı gerekir. |

### İlgili test ve değişiklik kayıtları

- [PR #199 — sunucu hafıza izni, fail-closed yazma ve yarış testleri](https://github.com/volkanntekcann-creator/lala360/pull/199)
  - D1 izin okuma hatasında sohbetin user-only sürmesi ve yazmanın 503 ile engellenmesi.
  - POST/PUT için sentetik izin iptali yarışları; atomik D1 koşulları.
  - PR #199 CI: Android CI run [#1455](https://github.com/volkanntekcann-creator/lala360/actions/runs/53089227681) başarılı; bu CI gerçek Cloudflare D1 testi değildir.
- [PR #201 — sohbet geçmişi izin kapıları](https://github.com/volkanntekcann-creator/lala360/pull/201)
  - İstemci/sunucu izin koşullarına göre assistant geçmişinin filtrelenmesi ve user geçmişiyle sohbetin sürmesi.
  - PR #201, PR #199 ile birleştirilmiş kod/test kapsamına temel olan önceki değişikliktir; PR #199 birleşik testleri güncel main davranışının kanıtıdır.

## CI tetikleyicisi hakkında kayıt

`.github/workflows/android.yml` dosyasının karar tabanındaki sürümünde `push` tetikleyicisi `main` ve `feature/**` dallarını kapsar; `pull_request` tetikleyicisi de bu dalları kapsar. Bu workflow'da `paths` / `paths-ignore` filtresi yoktur. Dolayısıyla dokümantasyon değişikliği de ilgili push/PR event'inde Android CI kapsamındadır.

Bununla birlikte PR #203 squash merge commit'i `af3f04f70dd68573215706609f3c70fa2604e53c` için merge sonrası `push` event run'ı sorgulandığında kayıt görünmemiştir. Bu nedenle **push tetikleyicisinin tanımlı olması, o merge commit için CI'nın çalıştığının kanıtı değildir**. “Main her zaman CI ile doğrulanır” iddiası, her main push için gözlemlenebilir başarılı run kanıtı ve workflow tetikleme/koruma kuralları ayrıca denetlenmeden kullanılmamalıdır.

Bu kayıt, yalnızca workflow YAML'ındaki tetikleyici tanımını ve o commit için gözlenen run yokluğunu belirtir; GitHub event teslimatının neden run üretmediği hakkında kesin neden ileri sürmez.

## Gözden geçirme koşulu

Aşağıdaki koşullardan biri gerçekleşirse karar yeniden açılmalıdır:

1. Hafıza, ürünün temel/ana vaadi hâline gelir ve hafızasız sohbet artık yeterli bir hizmet seviyesi sayılmazsa.
2. Kullanıcı araştırması, hafızasız devam etmenin kullanıcılarca kabul edilemez bulunduğunu veya sessiz hafıza kaybı algısının önemli güven/görev tamamlama sorunu yarattığını gösterirse.
3. Yeni teknik kanıt, hafıza yazma hatasında güvenli ve tutarlı alternatif bir davranışın mümkün olduğunu gösterirse.

Gözden geçirme, yazmayı sessizce başarılı saymak anlamına gelmez; hata ve izin durumunun kullanıcıya nasıl bildirileceği ayrıca değerlendirilmelidir.

## Kapsam dışı ve onay sınırı

- Bu belge `memoryStatus` alanının isimlerini, enum değerlerini, HTTP hata eşlemesini, geriye dönük uyumluluğunu veya Android UI davranışını **onaylamaz**.
- `memoryStatus` ayrı bir P1 kapısıdır: önce API sözleşmesi önerisi hazırlanıp incelenir; uygulama veya sözleşme değişikliği için ayrıca açık onay alınır.
- Bu belge kod, veritabanı şeması, migration, D1/Vectorize kaynağı, Worker yapılandırması, Android uygulaması veya yayın değişikliği yapmaz.
- Gerçek Cloudflare D1 üzerinde hata enjeksiyonu/eşzamanlılık testi yapılmış gibi yorumlanmamalıdır.
