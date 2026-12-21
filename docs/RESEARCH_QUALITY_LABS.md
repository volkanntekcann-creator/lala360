# Lala360 Araştırma ve Kalite Laboratuvarları — Envanter ve İşletim Standardı

Son doğrulama: 21 Aralık 2026  
Kapsam: Hafıza Laboratuvarı, Tasarım Laboratuvarı ve kurulması önerilen Davranış Laboratuvarı  
Belge türü: Salt dokümantasyon; uygulama ve veri altyapısında değişiklik yapmaz.

## 1. Amaç

Bu belge, Lala360'ın araştırma laboratuvarlarını tek bir kalite yaklaşımı altında tanımlar. Laboratuvarlar birbirinin yerine geçmez:

- Hafıza Laboratuvarı: Bilginin doğru edinilmesini, saklanmasını, bulunmasını, güncellenmesini ve unutulmasını ölçer.
- Tasarım Laboratuvarı: Ürünün anlaşılabilir, erişilebilir, tutarlı ve kullanılabilir olmasını ölçer.
- Davranış Laboratuvarı: Lala'nın hangi bağlamda konuşacağını, soru soracağını, uyaracağını veya sessiz kalacağını ölçer.
- Ortak Deney ve Kanıt Merkezi: Deney kimliğini, veri/kod sürümünü, ölçütleri, sonuçları ve kararları izlenebilir kılar.

Bu belge yeni bir laboratuvar uygulaması veya servis oluşturmaz. Önce mevcut varlıkları koruyup envanterler; sonraki uygulama işleri ayrı PR'larla yapılır.

## 2. Mevcut durumun doğrulanmış envanteri

### 2.1 Hafıza Laboratuvarı

Kaynak konum: `staging` dalı, `backend/memory-lab/`.

21 Aralık 2026 tarihinde incelenen `dataset.tr.json` sürüm 2 şu kapsamı içerir:

- 48 sentetik hafıza kaydı.
- 67 Türkçe retrieval sorgusu.
- 16 mutation senaryosu.
- Güncelleme, çelişki, silme ve sohbet geçmişinden silinmiş içeriğin sızması senaryoları.
- Etiketler model çıktısından üretilmez; sentetik veri üzerinde elle tanımlanmıştır.

Mevcut doğrulama/ölçüm bileşenleri:

- `validate_dataset.mjs`: veri kümesi şeması, benzersiz kimlikler, kategori ve referans tutarlılığı.
- `evaluate.mjs`: Recall@K, MRR ve nDCG@K hesapları.
- `evaluate_mutations.mjs`: güncelleme/silme ve yasaklı içeriğin geri gelmesi kontrolleri.
- `test_evaluators.mjs`: evaluator regresyon ve hatalı girdi testleri.
- `run_lab.mjs` ve `experiment_queue.mjs`: kontrol döngüsü ve deney kuyruğu.
- `run_embedding_benchmark.py`: sabit model revizyonuyla embedding kıyaslama çalıştırıcısı.
- Google Colab notebook'u: Android telefondan deney çalıştırmak için alternatif arayüz.

GitHub Actions tarafında main dalında bulunan `memory-lab-autonomy.yml` ve `memory-lab-model-experiments.yml` workflow'ları laboratuvar kaynak kodunu `staging` dalından checkout eder. Kalıcı deney durumu `memory-lab-state` dalında tutulur. Bu ayrım korunmalıdır: main dalındaki workflow tanımı, staging kaynak kodunun main'e taşındığı veya production'da çalıştığı anlamına gelmez.

Mevcut sınırlar ve kanıt boşlukları:

- Sentetik benchmark, gerçek kullanıcı hafızası doğruluğunun kanıtı değildir.
- 48/67/16 kapsamı başlangıç regresyon setidir; genişletme bağımsız etiketleme ve veri sızıntısı kontrolleriyle yapılmalıdır.
- Model sıralama başarısı; hafıza edinme, kimlik/erişim izolasyonu, silme semantiği veya gerçek Worker-D1 entegrasyonunun tamamını tek başına doğrulamaz.
- Staging Worker/Vectorize/D1 entegrasyonu ve production davranışı ayrı kanıtlarla değerlendirilmelidir.
- Model/lisans, sabit revision, maliyet, gecikme, RAM/VRAM ve ticari kullanım koşulları her deney kaydında tutulmalıdır.

### 2.2 Tasarım Laboratuvarı

21 Aralık 2026 tarihinde main dalındaki Android Compose uygulaması incelendi. Mevcut tasarım uygulaması bağımsız bir `design-lab` klasörü veya ayrı bir tasarım test altyapısı olarak değil, uygulama kaynak kodunun içinde bulunuyor.

Doğrulanan mevcut unsurlar:

- `MainActivity.kt` içinde sistem temasını izleyen `isSystemInDarkTheme()` kullanımı.
- Material 3 açık/koyu renk şemaları.
- Cyan/mor marka vurguları ve `LalaOrb` bileşeni.
- Sohbet, Hafızam ve Ayarlar ekranlarında Material tema renklerinin kullanımı.
- Sohbet karşılama kartı, mesaj yüzeyleri, hafıza boş durumu ve alt gezinme bileşenleri.

Bunlar mevcut tasarım temelidir; yeniden tasarlanmamalı veya bu envanter PR'ında değiştirilmemelidir.

Henüz laboratuvar düzeyinde tek yerde doğrulanmayan alanlar:

- Tasarım tokenlarının tek kaynakta tanımlanması ve bileşen kataloğu.
- Ekran/akış envanteri ve görev bazlı kullanılabilirlik senaryoları.
- Küçük ekran, büyük yazı, ekran okuyucu ve kontrast testleri.
- Hareket azaltma, animasyon süreleri ve performans bütçeleri.
- Prototip ile Android uygulaması arasındaki görsel/etkileşim farkını ölçen regresyon seti.
- Gerçek kullanıcı görev testleri ve bulguların sürüm bazında takibi.

### 2.3 Davranış Laboratuvarı

Staging dalında davranış değerlendirmesinin önemli bir temeli doğrulandı; bu nedenle artık "henüz yok" olarak sınıflandırılmıyor. Mevcut yapı, bağımsız bir çalışan servis değil; sentetik vaka kümesi, deterministik scorer, regresyon testleri ve Worker trace adapter'ından oluşan eval katmanıdır.

Doğrulanan kaynaklar:

- staging:lab/eval/cases.json v1: 40 sentetik Türkçe çok turlu vaka; 9 kategori: fact_retrieval (5), multi_session (5), temporal (5), update_conflict (5), abstention (4), deletion (4), correction (4), privacy (4), behavior (4).
- staging:lab/eval/validate_dataset.mjs: 30–50 vaka sınırı, kategori kapsamı, benzersiz ID, referans hafıza kimliği, privacy ve deletion sözleşmelerini doğrular.
- staging:lab/eval/score.mjs: 100 puan üzerinden retrieval, davranış, cevap kısıtları, abstention, update/correction ve deletion/privacy bileşenleri; p95 gecikme ve maliyet kapıları.
- staging:lab/eval/score.test.mjs: 5 regresyon testi; tam puan, silme sızıntısı, gizlilik sızıntısı, maliyet/gecikme ve eksik/fazla trace kontrolleri.
- staging:backend/memory-lab/worker_adapter.mjs: sentetik kayıtları staging Worker'a ekleyip yalnız ID'leri sohbete gönderme, trace v2 doğrulama ve sentetik kayıtları temizleme akışı.
- staging:backend/memory-lab/worker_adapter.test.mjs: adapter için mock fetch tabanlı sözleşme/güvenlik testleri.

Kanıt sınırları:

- Adapter trace'inde action_observed false ve scoreable false olarak kaydediliyor; gerçek aksiyon/uyarı davranışı henüz puanlanamıyor.
- Adapter testleri mock Worker yanıtlarıyla çalışıyor. Bu testler gerçek staging D1/Vectorize E2E kanıtı değildir.
- lab/eval/README.md adapter'ın henüz eklenmediğini söylüyor; ancak backend/memory-lab/worker_adapter.mjs mevcut. Bu README açıklaması güncelliğini yitirmiştir.
- Staging'deki memory-lab-validation.yml eval validator ve scorer testlerini çalıştıracak şekilde tanımlı; ancak gözlenen Actions geçmişinde bu workflow'a ait doğrulanmış bir çalıştırma bulunmadı.
- Main'deki zamanlanmış Memory Lab kontrol workflow'u, staging kaynaklarını checkout eder ve retrieval/mutation sonuç dosyaları olmadan yalnızca veri kümesi doğrulamasını ve kontrol kuyruğunu günceller. Davranış eval testlerini çalıştırmaz.

Bu nedenle Davranış Laboratuvarı "temeli mevcut, gerçek ürün trace entegrasyonu ve CI kanıtı eksik" durumundadır. Uyarı doğruluğu, zamanlama, yanlış pozitif/negatif, kullanıcı iradesi, izin ve belirsizlik kapsamı korunur.

## 3. Ortak deney kaydı standardı

Her deney aşağıdaki alanları içermelidir. İlk aşamada bu bir dokümantasyon standardıdır; yeni bir veritabanı veya şema değildir.

| Alan | Zorunluluk | Açıklama |
|---|---|---|
| experiment_id | Zorunlu | Değişmez, benzersiz deney kimliği |
| lab | Zorunlu | memory / design / behavior |
| title | Zorunlu | Kısa deney adı |
| hypothesis | Zorunlu | Sınanabilir hipotez |
| owner | Zorunlu | Sorumlu rol/kişi |
| source_commit | Zorunlu | Deney kodunun commit SHA'sı |
| dataset_or_fixture_version | Uygunsa zorunlu | Veri veya senaryo sürümü |
| environment | Zorunlu | local / CI / staging / production-read-only |
| method | Zorunlu | Tekrarlanabilir yöntem |
| metrics | Zorunlu | Önceden belirlenmiş başarı ölçütleri |
| result | Zorunlu | Sayısal sonuç ve/veya gözlem |
| artifacts | Varsa | Log, ekran görüntüsü, rapor veya benchmark çıktısı |
| limitations | Zorunlu | Kapsam dışı ve kanıtlanmamış noktalar |
| decision | Zorunlu | accept / reject / revise / inconclusive |
| reviewer | Zorunlu | Uygulayıcıdan bağımsız inceleyen |

Deney sonucu, veri kümesi ve kaynak commit'i olmadan tek başına raporlanamaz. Sonuçlar model veya UI seçimini otomatik olarak production'a taşımaz.

## 4. Laboratuvar kalite kapıları

### Hafıza

- Veri kümesi doğrulaması ve evaluator testleri geçmeli.
- Bilinmeyen/tekrarlı kimlikler reddedilmeli.
- Güncelleme ve silme sonrası eski içerik geri gelmemeli.
- Silinmiş içerik sohbet bağlamından, cache'ten ve retrieval indeksinden yeniden sunulmamalı.
- Model revision ve lisans koşulları kaydedilmeli.
- Retrieval metrikleri kategori bazında raporlanmalı; sentetik sonuçlar gerçek dünya iddiası olarak sunulmamalı.

### Tasarım

- Android Debug APK derlenmeli.
- Açık/koyu tema ve sistem teması geçişi kontrol edilmeli.
- Küçük ekran ve büyük yazı boyutunda taşma/kesilme olmamalı.
- Dokunma hedefleri, kontrast ve erişilebilirlik kontrol edilmeli.
- Ana kullanıcı görevleri test edilmeli.
- Görsel değişiklikler mevcut sohbet, hafıza ve ayar iş mantığını bozmamalı.

### Davranış

- Her senaryoda beklenen davranış ve yasaklı davranış açıkça tanımlanmalı.
- Gereksiz uyarı, kaçırılan uyarı ve yanlış kişiye/olaya bağlama ayrı ölçülmeli.
- Yüksek etkili uyarılar kanıt ve güven düzeyi olmadan gönderilmemeli.
- Kullanıcı izni olmadan kayıt, paylaşım veya dış işlem yapılmamalı.
- İnsan değerlendirmesi gerektiren vakalar otomatik puanlayıcıyla kesin doğru ilan edilmemeli.

## 5. Mimari ve veri güvenliği sınırları

- Laboratuvarlar üretim kullanıcı verisini varsayılan olarak kullanmaz; sentetik veya açıkça anonimleştirilmiş test verisi kullanır.
- Kişisel konuşma/metin, token, API anahtarı veya gizli bilgi test loglarına yazılmaz.
- Staging ve production kaynakları ayrıdır.
- Staging dalının tamamı main'e toplu birleştirilmez. Yalnızca incelenmiş, gerekli ve küçük değişiklikler ayrı PR'larla taşınabilir.
- D1/Worker şeması, Vectorize kaynağı, secret, dağıtım veya canlı veri üzerinde bu belge kapsamında işlem yapılmaz.
- Yeni veri modeli veya saklama yapısı gerekirse önce gerekçesi ve etkisi açıklanır; açık kullanıcı onayı alınır.

## 6. Önerilen uygulama sırası

1. Bu envanteri ve kalite standardını gözden geçirip sabitlemek.
2. Tasarım Laboratuvarı için ayrı, dokümantasyon ve test odaklı temel PR hazırlamak; mevcut Compose ekranlarını değiştirmemek.
3. Hafıza Laboratuvarı için main/staging kaynak ayrımını ve CI kanıtlarını ayrı raporlamak; staging kaynaklarını toplu merge etmemek.
4. Davranış Laboratuvarı senaryo formatını ayrı PR ile oluşturmak.
5. Ortak deney raporlamasını, mevcut dosya ve workflow'larla uyumlu en küçük kapsamda eklemek.
6. Ancak bu kapılar geçildikten sonra laboratuvarların ölçtüğü iyileştirmeleri ürün koduna ayrı PR'larla taşımak.

## 7. Bu PR'ın kapsamı

Bu PR yalnızca araştırma/kalite laboratuvarlarının envanterini ve ortak işletim standardını ekler.

Dahil değildir:
- Android uygulama kodu değişikliği.
- Worker veya D1 kodu/şeması değişikliği.
- Staging/production dağıtımı.
- Veri taşıma veya silme.
- Laboratuvar kaynaklarının dal değiştirmesi veya toplu birleştirilmesi.
- Tasarımın yeniden uygulanması.

## 8. Kaynaklar

- `staging:backend/memory-lab/README.md`
- `staging:backend/memory-lab/dataset.tr.json`
- `staging:backend/memory-lab/validate_dataset.mjs`
- `staging:backend/memory-lab/evaluate.mjs`
- `staging:backend/memory-lab/evaluate_mutations.mjs`
- `staging:backend/memory-lab/test_evaluators.mjs`
- `staging:backend/memory-lab/run_lab.mjs`
- `main:.github/workflows/memory-lab-autonomy.yml`
- `main:.github/workflows/memory-lab-model-experiments.yml`
- `main:app/src/main/java/com/lala360/app/MainActivity.kt`


## 9. 21 Aralık 2026 — Laboratuvar kaynak ve otomasyon kanıtı ek notu

### Hafıza Laboratuvarı otomasyon sonucu

Main dalındaki .github/workflows/memory-lab-autonomy.yml aktif ve staging kaynağını checkout ediyor. 21 Aralık 2026 tarihli ilk zamanlanmış kontrol döngüsü Run #1 başarılı tamamlandı: https://github.com/volkanntekcann-creator/lala360/actions/runs/50764081258.

- Validate and run one lab control cycle ve Persist state on the dedicated branch işleri başarılı.
- Veri kümesi v2 sayıları state kaydında 48 hafıza kaydı, 67 retrieval sorgusu ve 16 mutation senaryosu olarak doğrulanmış.
- Bu döngüde retrieval sonuç dosyası ve mutation sonuç dosyası bulunmadığı için retrieval ve mutation özeti null.
- Kalıcı kuyrukta üç bekleyen iş var: retrieval benchmark çalıştırma, mutation benchmark çalıştırma ve retrieval kümesini en az 100 sorguya genişletme.
- Main'deki model benchmark workflow'u aktif; gözlenen Actions geçmişinde henüz çalıştırma kanıtı bulunamadı.

Bu sonuç "kontrol döngüsü çalıştı" kanıtıdır; "model benchmark tamamlandı" veya "silme güvenliği geçti" kanıtı değildir.

### Branch ve CI ayrımı

- Hafıza benchmark kaynakları staging:backend/memory-lab/ altında.
- Davranış eval kaynakları staging:lab/eval/ altında.
- Ana daldaki zamanlanmış kontrol workflow'u staging kaynaklarını kullanır ve state'i memory-lab-state dalına yazar.
- Staging'deki memory-lab-validation.yml, behavior eval validator ve adapter testlerini çalıştıracak biçimde tanımlanmış; ancak gözlenen Actions kayıtlarında bu workflow için başarılı bir run doğrulanmamıştır.
- Bu nedenle staging kaynaklarını main'e topluca taşımak yerine, her bileşen ayrı incelenmeli ve ayrı PR ile aktarılmalıdır.

### Sonraki kalite işleri

1. Davranış eval README'sindeki adapter durumu açıklamasını kaynakla tutarlı hale getirmek.
2. Gerçek staging Worker/D1 üzerinde yalnız sentetik hesapla kontrollü adapter E2E testi ve cleanup doğrulaması yapmak; staging erişimi/işlemi için ayrı onay kapısını korumak.
3. Worker trace sözleşmesine yapılandırılmış aksiyon gözlemi eklenmeden behavior score üretmemek.
4. Eval validator/scorer/adapter testlerinin CI'da gerçekten çalıştığını run kanıtıyla göstermek.
5. Retrieval ve mutation benchmark sonuçlarını ayrı raporlamak; eksik kanıtı başarı gibi sunmamak.
