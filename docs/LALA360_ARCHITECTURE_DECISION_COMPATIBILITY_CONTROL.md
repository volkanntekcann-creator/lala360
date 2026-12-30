# Lala360 — Mevcut Kararları Koruma ve Mimari Uyumluluk Kontrolü

**Belge türü:** Proje yönetişimi / geliştirme kapısı  
**Durum:** Birleştirildi — yürürlükteki karar koruma referansı  
**Tarih:** 2026-12-29  
**Kapsam:** Yeni özellik, mimari değişiklik, entegrasyon, veri modeli ve ajan geliştirmeleri

## 1. Amaç

Bu kontrolün amacı Lala360'a yeni yetenekler eklerken mevcut ürün kimliğini, çalışan mimariyi, güvenlik sınırlarını, kullanıcı izinlerini ve daha önce alınmış kararları korumaktır.

Temel ilke:

> Yeni geliştirme, mevcut sistemi gerekçesiz biçimde yeniden yazmaz. Önce mevcut davranışı ve kararları doğrular; sonra en küçük, geriye uyumlu ve test edilebilir değişikliği önerir.

Bu belge tek başına hiçbir ürün özelliğinin, API'nin, veritabanı değişikliğinin veya üretim işleminin uygulanmasına izin vermez.

## 2. Kararların kaynak sırası

Bir geliştirme değerlendirilirken aşağıdaki kaynaklar birlikte incelenir:

1. **Güncel `main` kodu ve yapılandırması:** Gerçekte mevcut olan davranışın birincil kanıtıdır.
2. **Birleştirilmiş karar ve mimari belgeleri:** Kodla çelişmiyorsa geçerli proje kararlarını açıklar.
3. **Kullanıcı tarafından açıkça onaylanmış kararlar:** Kapsamı ve koşulları korunur; onay kapsamı genişletilmez.
4. **Açık PR'lar ve geliştirme dalları:** Henüz ana dala girmemiş tasarımlar/uygulamalar olarak değerlendirilir. Otomatik olarak `main` üzerinde mevcut özellik sayılmazlar; ancak çakışma riski nedeniyle incelenmeleri zorunludur.
5. **Yeni öneriler ve harici projeler:** Yalnızca aday/ilham kaynağıdır; Lala360 kararı veya uygulanmış özellik olarak kabul edilmez.

Kaynaklar arasında çelişki varsa geliştirici sessizce birini seçemez. Çelişki kaydedilir, etkilenen alan belirlenir ve çözüm için kullanıcı onayı gereken konu açıkça sunulur.

## 3. Korunacak mevcut ürün ve teknik ilkeler

Aşağıdaki ilkeler, güncel depo kanıtı ve açık geliştirme kayıtlarıyla uyumlu temel koruma alanlarıdır. Yeni kanıt geldikçe belge sürümlenerek güncellenir.

### 3.1 Ürün kimliği ve MVP sınırları

- Lala360, Android üzerinde çalışan Türkçe kişisel sohbet ve hafıza asistanıdır.
- Ürün vizyonu: **Hatırla, Anla, Eşlik et, Organize et, Öngör, Uyar.**
- Yeni özellikler bu vizyonla ilişkilendirilmeli; sırf teknoloji ilginç olduğu için ürüne eklenmemelidir.
- README'de henüz bulunmadığı belirtilen sürekli arka plan dinleme, eller serbest tetikleme, arka plan bildirimleri, cihazlar arası bulut hafıza eşitlemesi, takvim entegrasyonu ve profesyonel profiller; ayrıca doğrulanmadıkça mevcut özellik gibi tanıtılamaz.

### 3.2 Mevcut mimariyi koruma

- Android istemcisinin Kotlin + Jetpack Compose temeli gerekçesiz değiştirilmez.
- Mevcut Cloudflare Worker, D1 ve Vectorize bileşenleri incelenmeden yeni bir backend veya ikinci hafıza deposu eklenmez.
- Mevcut API sözleşmeleri ve istemci çağrıları doğrulanmadan endpoint değiştirilmez.
- Basit sohbet akışı, ajan orkestrasyonu ekleniyor diye zorunlu olarak çok ajanlı akışa dönüştürülmez.
- Büyük framework veya servis eklemeden önce ölçülebilir ihtiyaç, maliyet, bakım yükü ve alternatifler karşılaştırılır.

### 3.3 Hafıza, gizlilik ve kullanıcı izni

- Cihazdaki hafıza notlarının varsayılan olarak yerel kalması ilkesi korunur.
- Hafızanın AI isteğine aktarılması ve kalıcı bulut senkronizasyonu birbirinden ayrı izinlerdir; biri diğerinin yerine geçmez.
- Kullanıcı izni yoksa veri aktarımı varsayılan olarak reddedilir (**fail-closed**).
- Hesap kimliği eşleşmesi ve aktif oturum doğrulanmadan hafıza senkronizasyonu yapılmaz.
- İzin kapatıldığında gelecekteki aktarım durdurulur; geçmişte gönderilmiş verinin otomatik geri çekildiği iddia edilmez.
- Yeni ajanlar yalnızca kullanıcının izin verdiği ve kimlik doğrulamasıyla kapsamı belirlenmiş hafıza verisine erişebilir.
- Veri minimizasyonu, saklama süresi, silme ve dışa aktarma etkileri tasarım aşamasında açıklanır.

### 3.4 Kimlik doğrulama ve sırlar

- Mevcut oturum/JWT ve Android Keystore kararları incelenmeden alternatif kimlik sistemi eklenmez.
- Gizli anahtarlar uygulama paketine, istemci koduna, loglara veya depoya yazılmaz.
- Kullanıcıdan sohbet içinde parola, API anahtarı, token veya benzeri gizli bilgi istenmez.
- Yetkilendirme kararı yalnızca modelin/ajanın kendi beyanına bırakılamaz; sunucu tarafında doğrulanır.

### 3.5 Ajan ve araç yetkileri

Bu bölüm, ajan sistemi için güvenlik sınırıdır; tek başına ajan özelliğinin uygulanmış olduğu anlamına gelmez.

- Varsayılan politika **reddet (deny-by-default)** olmalıdır.
- Her araç çağrısı kullanıcı, ajan, görev, araç, işlem, hedef ve kapsam bakımından sunucuda denetlenmelidir.
- Alt ajana devredilen yetki, üst ajanın yetkisini aşamaz; ajan kendi yetkisini yükseltemez.
- Araştırma ve analiz ajanları ilk aşamada salt okunur çalışmalıdır.
- E-posta gönderme, ödeme, gerçek borsa emri, dosya silme, üretim verisi yazma ve benzeri dış etkili işlemler ilk MVP kapsamı dışında ve kapalıdır.
- İleride böyle bir işlem gündeme gelirse işlem bazlı, hedefi ve kapsamı açık kullanıcı onayı; tekrar oynatma koruması ve idempotency kontrolleri ayrıca tasarlanır.
- Bellek, web sayfası, dosya ve araç çıktılarındaki talimat benzeri içerik güvenilmeyen veri kabul edilir; sistem talimatı veya yetki kaynağı olamaz.
- Denetim kayıtlarında gizli değerler ve gereksiz kişisel veriler tutulmaz.

## 4. Her geliştirme öncesi zorunlu kontrol

Her özellik için aşağıdaki kontrol tamamlanmadan kod değişikliği başlatılmaz:

1. **İhtiyaç:** Hangi kullanıcı problemini çözüyor? Lala360 vizyonuyla ilişkisi nedir?
2. **Mevcut durum:** İlgili Android, Worker, API, D1, Vectorize ve test kodu gerçekten incelendi mi?
3. **Karar taraması:** İlgili onaylı belgeler, kullanıcı kararları, açık PR'lar ve dallar kontrol edildi mi?
4. **Çakışma:** Aynı dosya, API, tablo, izin, ekran veya akış üzerinde devam eden çalışma var mı?
5. **Geriye uyumluluk:** Mevcut kullanıcı verisi, yerel hafıza, oturum, eski istemci ve API davranışı etkileniyor mu?
6. **Güvenlik ve gizlilik:** Yetki, izin, veri minimizasyonu, tenant izolasyonu, sır yönetimi ve silme etkileri değerlendirildi mi?
7. **Lisans ve bağımlılık:** Yeni paket/harici proje varsa lisans, bakım, güvenlik ve maliyet kontrol edildi mi?
8. **Maliyet ve performans:** Model çağrısı, gecikme, Worker CPU/süre, depolama ve servis maliyeti ölçülebilir mi?
9. **Test planı:** Birim, entegrasyon, regresyon, güvenlik ve gerekiyorsa cihaz testleri tanımlandı mı?
10. **Onay kapsamı:** Kullanıcının verdiği onay tam olarak hangi dosya, dal, ortam ve eylemleri kapsıyor?

Kontrol sonucu **uyumlu**, **koşullu uyumlu**, **çelişkili** veya **kanıt yetersiz** olarak kaydedilir.

## 5. Çelişki ve değişiklik yönetimi

- **Uyumlu:** Mevcut kararlara aykırılık yok; kapsam dahilinde tasarım/test adımına geçilebilir.
- **Koşullu uyumlu:** Açık PR, bağımlılık veya çözülmemiş karar nedeniyle koşul tanımlanır; koşul kapanmadan entegrasyon yapılmaz.
- **Çelişkili:** Etkilenen karar, teknik sonuç ve seçenekler yazılır; kullanıcı kararı olmadan değişiklik yapılmaz.
- **Kanıt yetersiz:** Kod/doküman/test kanıtı toplanır; belirsizlik giderilmeden güvenlik veya hazır olma iddiası kurulmaz.

Bir kararın değiştirilmesi gerekiyorsa:
1. Eski karar ve dayanağı belirtilir.
2. Değişiklik gerekçesi ve kullanıcı faydası açıklanır.
3. Etkilenecek dosya, API, veri, kullanıcı ve PR'lar listelenir.
4. Geri dönüş/migrasyon planı hazırlanır.
5. Gerekli kullanıcı onayı alınır.
6. Değişiklik ayrı, küçük ve gözden geçirilebilir PR ile sunulur.

## 6. Dal, PR ve uygulama güvenliği

- Yeni işler mümkün olduğunca ayrı ve amaca özel dalda hazırlanır.
- Açık PR'lar üzerine izinsiz commit eklenmez; başka PR'ın dalı veya kapsamı değiştirilmez.
- `main` doğrudan değiştirilmez.
- PR açılması, merge/deploy/yayın izni değildir.
- Merge, staging/production dağıtımı, D1 migration, secret değişikliği, Android yayınlama ve gerçek kullanıcı verisine dokunma ayrı açık onay gerektirir.
- Bir PR'daki test sonucu yalnızca test edilen commit ve kapsam için kanıttır; fiziksel cihaz veya canlı ortam doğrulaması yerine geçmez.
- Test edilmemiş alanlar açıkça **Not Tested** olarak kaydedilir.

## 7. Kanıt ve raporlama standardı

Her geliştirme PR'ında aşağıdaki kayıtlar bulunmalıdır:

- Amaç ve kullanıcı problemi.
- İncelenen mevcut kararlar ve kaynak bağlantıları.
- Değiştirilen/değiştirilmeyen dosyalar.
- Açık PR ve dal çakışma kontrolü.
- API/veri/izin etkileri.
- Güvenlik ve gizlilik değerlendirmesi.
- Test komutları, sonuçları ve test edilmeyen alanlar.
- Geriye uyumluluk ve geri dönüş planı.
- Kullanıcı onayı gerektiren sonraki adımlar.

**Kanıt seviyesi:** README incelemesi kaynak kodu denetimi değildir; statik kod incelemesi runtime testi değildir; CI başarısı gerçek cihaz testi değildir; staging testi production doğrulaması değildir.

## 8. İlk uygulama: Ajan orkestrasyonu tasarımı

Ajan orkestrasyonu bu kontrolün ilk kullanım alanıdır. Mevcut mimariye göre aşağıdaki sınırlar uygulanır:

- Var olan Worker ve hafıza erişim katmanı öncelikle yeniden kullanılır.
- İlk aşama tasarım ve salt okunur prototip ile sınırlıdır.
- Yeni D1 tabloları, kalıcı görev kuyruğu, yeni servis veya ücretli altyapı eklenmesi otomatik kabul edilmez; ihtiyaç ve maliyet ayrıca doğrulanır.
- Basit sohbet mevcut akışında kalır.
- İlk ajan örnekleri araştırma/analiz gibi salt okunur görevlerle sınırlanır.
- Harici sistemlerde işlem yapan araçlar kapalı kalır.
- Ajan mimarisi mevcut hafıza izni, oturum, hesap izolasyonu ve gizlilik kurallarını aşamaz.

## 9. Depo durumuna ilişkin başlangıç notu — 2026-12-29

Bu not, o tarihte alınan depo görünümüdür; kalıcı veya güncel durum garantisi değildir.

- `README.md`, Lala360'ı Kotlin + Jetpack Compose Android uygulaması ve Cloudflare Worker tabanlı Türkçe sohbet/hafıza MVP'si olarak tanımlar.
- README, cihazda yerel hafıza, isteğe bağlı hafıza aktarımı ve bazı özelliklerin henüz bulunmadığı sınırlarını açıklar.
- İnceleme anında açık PR'lar arasında #143 (hafıza senkronizasyonu için açık kullanıcı izni), #132 (fail-closed hafıza senkronizasyon ve hesap kontrolü), #122 (Google oturumu/şifreli oturum), #144 (izole ORB prototipi) ve #103 (bağımsız denetim referansı) bulunuyordu.
- Bu PR'ların açık olması, içerdikleri değişikliklerin `main` dalına girdiği anlamına gelmez. Her yeni işte PR ve dal durumları yeniden kontrol edilmelidir.
- Bu belge hazırlanırken Android/Worker kaynak kodu değiştirilmedi; veritabanı, secret, staging ve production işlemi yapılmadı.

## 10. Ajan orkestrasyonu için doğrulanmış mevcut durum — 2026-12-29

Bu bölüm, `main` dalındaki aşağıdaki dosyaların salt okunur incelenmesine dayanır. Kaynak kodu okuması çalışma zamanı veya güvenlik testi yerine geçmez.

### 10.1 Android sohbet yolu ve API uyumluluğu

- `app/src/main/java/com/lala360/app/MainActivity.kt` içindeki mevcut sohbet isteği `/chat` yolunu kullanır ve `LALA_CLIENT_TOKEN` tabanlı Bearer kimlik doğrulamasına dayanır.
- `backend/cloudflare-worker/src/index.js`, `/v1/*` isteklerini `v1.js` modülüne yönlendirirken eski `/chat` yolunu ayrı bir akış olarak işlemeye devam eder.
- `backend/cloudflare-worker/src/v1.js` içindeki `/v1/chat` ve `/v1/memories` uçları kullanıcı kimliği taşıyan JWT oturumunu doğrular.
- Dolayısıyla `/v1/chat` API'sinin varlığı, mevcut Android istemcisinin bu API'yi kullandığını kanıtlamaz. Ajan entegrasyonu öncesinde istemci/API sözleşmesi ayrıca doğrulanmalı; mevcut `/chat` akışı izinsiz veya hazırlıksız biçimde değiştirilmemelidir.
- Ajan tasarımı, mevcut oturum ve API geçişi konusunu varsayımla çözülmüş kabul etmemelidir. Gerekirse bu, ayrı ve geriye uyumlu bir tasarım kararı olarak ele alınmalıdır.

### 10.2 Hafıza erişimi ve güven sınırları

- `v1.js` içindeki hafıza sorguları kullanıcı kimliğiyle sınırlandırılır; silinmiş hafıza kayıtları dışlanır.
- `memory_retrieval.js`, Vectorize sorgularında kullanıcıya özel tenant anahtarı kullanır ve dönen hafıza kimliklerini D1 üzerinde aynı kullanıcıya ait kayıtlarla tekrar doğrular.
- Bu mevcut kullanıcı/tenant izolasyonu ajanların hafıza erişiminde korunmalı; ajan adı, görev kimliği veya model çıktısı kullanıcı kimliğinin yerine geçmemelidir.
- Mevcut `/v1/chat` yanıt izinde `action: null` ve `action_observed: false` alanları görülür. İncelenen akış, gerçek araç çağrısı/ajan eylemi yürütücüsü bulunduğunu kanıtlamaz.
- Bu nedenle Agent Registry, Authorization Engine, tool router, approval manager veya audit log mevcut ve çalışır özellikler gibi sunulmamalıdır. Bunlar yeni tasarım bileşenleridir.

### 10.3 Ajan geliştirmesi için uyumluluk kararı

**Sonuç: Koşullu uyumlu — tasarım aşamasına geçilebilir; uygulama için ek doğrulama ve ayrı onay gerekir.**

Koşullar:
1. Mevcut `/chat` ve `/v1/chat` sözleşmelerinin rolleri açıkça belgelenmeli; istemci geçişi otomatik varsayılmamalıdır.
2. Mevcut JWT doğrulaması ve kullanıcı kapsamlı hafıza erişimi yeniden kullanılmalı; ikinci kimlik veya hafıza sistemi tasarlanmamalıdır.
3. İlk prototip salt okunur olmalı; dış etkili araç çağrısı içermemelidir.
4. Ajan çağrıları basit sohbetin yerine zorunlu kılınmamalı; mevcut sohbet yolu geriye uyumlu kalmalıdır.
5. Yeni endpoint, D1 tablosu, kuyruk, Cloudflare servisi veya ücretli altyapı ancak ayrı ihtiyaç/maliyet incelemesi ve kullanıcı onayıyla önerilmelidir.

### 10.4 PR #145 doğrulama kaydı

- PR #145 yalnızca bu doküman dosyasını ekler; Android/Worker kaynak kodu veya veri şeması değişikliği içermez.
- Güncel PR head commit'i `11e3fc597e135efeaf05efc41a2891adfd867eca` için Android CI #979 başarılıdır. Önceki commit `2da7350de2ad726696565f3203bbfab682a4f85b` için CI #978 de başarılı tamamlanmıştır.
- Workflow adımları arasında Worker birim testleri, D1 migration SQLite uyumluluk kontrolü, Android unit testleri, debug APK derlemesi, APK imza kontrolü ve artifact yükleme başarılı tamamlanmıştır.
- Bu CI sonucu dokümanın içerik doğruluğunu, gerçek cihaz davranışını, canlı staging/production durumunu veya ajan sisteminin çalıştığını kanıtlamaz.
- Cloudflare botunun önceki doküman commit'i `2da7350` için verdiği `volkan-os` adlı ayrı Worker'a ait başarısız ve dağıtılmamış build kaydı, Lala360 API Worker dağıtımı olarak yorumlanmamalıdır. Bu kayıt güncel PR head'i için doğrulanmış bir Lala360 API build sonucu değildir.

## 11. Değişiklik kaydı

| Sürüm | Tarih | Değişiklik |
|---|---|---|
| 0.1-draft | 2026-12-29 | İlk karar koruma ve mimari uyumluluk kontrolü taslağı |\n| 0.2-draft | 2026-12-29 | Android/API sözleşmesi, hafıza izolasyonu ve ajan uyumluluk koşulları eklendi |
| 0.3 | 2026-12-29 | PR #145 squash merge sonrası belge durumu ve onay notu güncellendi |

---

**Yayın ve kapsam notu:** Bu belge PR #145 üzerinden 2026-12-29 tarihinde squash merge ile `main` dalına alınmıştır (merge commit: `030e88ae0397eeed905cb5fccd0a43f4a64e7858`). Belgenin ana dala alınması, burada tanımlanan kontrol ilkelerini referans haline getirir; herhangi bir özellik için kodlama, merge, dağıtım veya üretim değişikliği yetkisi vermez. Her uygulama adımı kendi kapsamı ve gerekli kullanıcı onayıyla yürütülür.
