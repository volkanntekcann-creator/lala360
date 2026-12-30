# Lala360 — 90 Günlük Ticari Başarı Doğrulama Planı

**Durum:** Plan / uygulama ve gerçek kullanıcı doğrulaması henüz başlamadı  
**Tarih:** 30 Aralık 2026  
**Ürün ilkesi:** Hatırla · Anla · Eşlik Et · Organize Et  
**Teknik temel:** Mevcut Android Kotlin + Jetpack Compose ve Cloudflare Worker + D1 mimarisi korunur.

## 1. Bu belgenin amacı

Lala360'ın 90 gün içinde ticari açıdan anlamlı bir probleme çözüm olup olmadığını, güvenli ve ölçülebilir bir pilotla doğrulamak. Özellik sayısını artırmak tek başına başarı ölçütü değildir.

Bu belge bir plan ve hipotez kaydıdır. Gerçek kullanıcı görüşmesi, test, kullanım, memnuniyet, ödeme veya gelir sonucu iddia etmez. Repo incelemesinde pilot telemetrisi, fiyat testi veya tamamlanmış kullanıcı araştırması kanıtı bulunmamıştır.

## 2. Şu an doğrulanabilen ürün tabanı

- Android uygulaması Kotlin + Jetpack Compose kullanır; mevcut paket kimliği `com.lala360.app`, ana dal yapılandırmasında `versionName=0.3.3` ve `versionCode=6` değerleri görülür.
- Mevcut uygulamada Sohbet, Hafızam ve Ayarlar sekmeleri vardır. Sohbet, yerel hafıza notları, Türkçe konuşma tanıma ve TTS mevcuttur.
- Kullanıcı cihazında sesli giriş ve TTS durdurma davranışları daha önce fiziksel olarak doğrulanmıştır; bu kanıt hava durumu, hesap açma veya bulut hafıza eşitlemesini kapsamaz.
- Yerel hafıza SharedPreferences üzerinde tutulur. Kullanıcı aktarım iznini açarsa mevcut legacy sohbet isteği en fazla 20 not ve en fazla 12 geçmiş mesajı Worker'a gönderebilir. İzin varsayılanı kapalıdır.
- Ana Android istemcisi hâlâ ortak `LALA_CLIENT_TOKEN` kullanan `POST /chat` yolunu çağırır. Token Android Keystore ile şifreli saklansa da dağıtılmış uygulamadan çıkarılabilecek ortak bir istemci sırrı, kullanıcı kimlik doğrulaması değildir.
- Worker'da Google oturum doğrulama ve kullanıcı kapsamlı `/v1` API altyapısı vardır; fakat mevcut ana Android istemcisi henüz bu oturum ve API akışına bağlanmamıştır.
- `/v1/chat` içindeki hafıza erişimi hâlâ istemciden gelen `memory_permission` Boolean değerine dayanır. Kullanıcıya bağlı sunucu izni bulunmadan bu değer yetki kaynağı sayılmamalıdır.
- Worker'daki hafıza silme akışı D1 tombstone yazıp Vectorize silmeyi dener; mevcut main kodunda başarısız Vectorize silme için kalıcı yeniden deneme kuyruğu yoktur.
- Repo içinde pilot analitiği/ürün olayları, ücretli dönüşüm ölçümü veya yayınlanmış gizlilik politikası kanıtı bulunmamıştır. Worker README, çok kullanıcılı yayın öncesinde kullanıcı bazlı kimlik doğrulama, kota/abuse koruması ve gizlilik politikası gerektiğini açıkça belirtir.
- Hatırlatıcılar, takvim, arka plan bildirimi, sürekli dinleme ve otomatik organizasyon henüz mevcut özellikler değildir. Pilot bunları varmış gibi pazarlamamalıdır.

## 3. Pilot öncesi zorunlu güvenlik kapıları

Aşağıdaki maddeler tamamlanmadan gerçek kişisel verilerle çok kullanıcılı pilot başlatılmaz:

1. **Kişi başına kimlik doğrulama:** Google oturumunun Android'de fiziksel cihazda doğrulanması; tüm hesap verilerinin doğrulanmış sunucu kimliğine bağlanması; ortak mobil token'ın pilot erişim yöntemi olmaktan çıkarılması.
2. **Sunucu otoritesinde hafıza izni:** D1'de kullanıcıya bağlı izin durumu ve sürümü; varsayılan kapalı; istemci Boolean'ı tek başına izin veremez; geri alma bir sonraki istekte etkili olur; kayıt yoksa/okunamıyorsa kapalı davranır.
3. **Silme güvenilirliği:** D1 silme tombstone'u ile Vectorize temizliğinin kalıcı kuyruk ve sınırlı yeniden denemelerle tamamlanması; silinen notun yeniden görünmemesi.
4. **Kullanıcı kontrolü:** Hafıza aktarımını açma/kapama, tek notu silme, sohbet geçmişini temizleme, hesap verisini silme ve veri dışa aktarma davranışları açıkça tanımlanır ve test edilir.
5. **Abuse ve maliyet koruması:** Kullanıcı bazlı hız sınırı, kota, sağlayıcı hata/kullanım ölçümü ve beklenmeyen maliyet için durdurma eşiği.
6. **Şeffaflık:** Pilot kapsamına uygun gizlilik bildirimi, hangi verinin nerede işlendiği, saklama/silme süresi, ses tanıma sağlayıcısı ve üçüncü taraflar açıklanır.
7. **Geri dönüş:** Pilot sürümü için güvenli sürüm yükseltme ve hata halinde geri dönüş planı; mevcut kurulu uygulama ve yerel veriler korunur.

### Açık teknik işler

- PR #172: Google oturum temeli ve Ayarlar entegrasyonu. CI ve Maintenance Watchdog geçmiş çalışmaları başarılıdır; staging yapılandırması ve fiziksel cihaz giriş testi hâlâ açık. PR taslak ve birleştirilmemiştir.
- PR #175: Sunucu otoritesinde hafıza izni için tasarım/uygulama planı dokümanı. Uygulama kodu veya migration içermez; taslak ve birleştirilmemiştir.
- PR #151: Vectorize silme için kalıcı yeniden deneme kuyruğu. D1 migration `0007` önerir; CI ve Watchdog geçmişte başarılıdır. PR taslak, birleştirilmemiştir.
- PR #170: PR #151 dalına bağlı staging trace allowlist düzeltmesi. Ana dala bağımsız alınabilecek bir değişiklik değildir; PR #151 ile birlikte incelenmelidir.
- PR #163: Outbox teslim davranışı testleri; eski/bağımlı bir tabanı hedefler. Tek başına ana dala alınmamalıdır.
- PR #174: Hava durumu özelliği. CI ve Watchdog başarılıdır; gerçek cihaz ve staging doğrulaması yoktur. İlk ticari pilotun güvenlik/temel değer doğrulamasına göre daha düşük önceliklidir.
- PR #173: Ayrı Worker CI iş akışı. Kontrolleri başarılıdır; faydalı bakım işi olsa da pilot güvenlik kapılarının önüne geçmez.
- PR #149 ve #167: Eski/çakışan Google oturum denemeleri; #172 tercih edilen temiz tabandır. #147 kapalıdır.

## 4. 90 günlük uygulama sırası

### Gün 1–14 — Güvenli pilot tabanı

- PR #172, #175 ve #151 kapsamlarını tek bir güvenlik sırasına bağla; birbirine çakışan D1 migration numaralarını önce uzlaştır.
- Android Google girişini staging üzerinde doğrula; ortak token'ı pilot erişimi için kullanma.
- Sunucu tarafı izin sözleşmesini uygula ve test et.
- Hafıza silme ve Vectorize temizliğinin kalıcılığını doğrula.
- Gizlilik bildirimi, kullanıcı kontrolü ve kota/abuse sınırlarını tamamla.
- Gerçek kullanıcı verisi kullanmadan sentetik testler ve güvenlik regresyonları çalıştır.

**Kapı:** Kimlik, izin, hesap izolasyonu, silme ve geri alma testleri geçmeden pilot başlamaz.

### Gün 15–30 — Pilot protokolü ve ölçüm hazırlığı

- Tek bir başlangıç kullanıcı segmenti ve tek bir yüksek frekanslı problem seç; seçim kanıtlanana kadar hipotez olarak etiketle.
- Pilot davet/aydınlatma metni, açık rıza, destek ve hata bildirim akışını hazırla.
- Ölçüm sözlüğünü ve gizlilik dostu, içerik toplamayan olay listesini belirle.
- Sentetik kullanıcılarla aktivasyon, hafıza kullanımı, izin geri alma, silme, hata ve maliyet senaryolarını prova et.
- İlk sürümün gerçekten sunduğu işlevleri sınırla: sohbet, manuel hafıza, sesli giriş/yanıt. Henüz olmayan takvim ve otomatik hatırlatma vaat edilmez.

### Gün 31–60 — Kontrollü küçük pilot

- Güvenlik kapıları tamamlanırsa 5 gönüllüyle 30 günlük küçük pilot yürüt.
- Her katılımcı için açık katılım ve veri işleme izni al; katılmama/ayrılma seçeneği kolay olsun.
- Haftalık kullanım, tekrar eden problem, hafıza doğruluğu, güven, hata ve maliyet ölçülür.
- Ham sohbet metni, hafıza içeriği veya ses kaydı analitik olay olarak toplanmaz. Kullanıcı açıkça paylaşmadıkça yalnızca asgari olay ve toplu sayaçlar kullanılır.
- Gerçek kullanım ve geri bildirim sonuçları tarih, örneklem ve yöntemle kaydedilir; sentetik testler gerçek kullanıcı sonucu olarak raporlanmaz.

### Gün 61–75 — Değer ve ürün düzeltmesi

- Pilot sırasında tekrarlanan en önemli 1–2 kullanım sorununu seç.
- Başarısız/yanlış hafıza hatırlama örneklerini sentetik test setine ekle; gerçek içerikleri izinsiz test verisine dönüştürme.
- Kullanıcıların tekrar kullandığı akışlara odaklan; düşük değerli özellikleri ertele.
- Kullanım başına model maliyeti, aktif kullanıcı başına maliyet ve sağlayıcı hata oranını hesapla.

### Gün 76–90 — Ödeme isteği ve karar

- Fiyat hipotezlerini 99 TL / 149 TL / 199 TL aylık aralıklarında yön gösterici olarak test et; bunlar kesin fiyat veya onaylanmış tarife değildir.
- “Öderim” beyanını gerçek ödeme/abonelikten ayrı raporla.
- Gerçek ödeme ancak fiyat, iptal, iade ve ödeme sağlayıcısı akışı açıkça onaylandıktan sonra denenir.
- Sonuç: devam et / daralt ve yeniden dene / durdur kararı. Beş kişilik pilot istatistiksel pazar kanıtı değildir; yalnızca erken yön sinyalidir.

## 5. Ölçüm sözlüğü ve başarı eşikleri

Bu eşikler başlangıç hipotezidir; pilot öncesi sabitlenir, sonuç görüldükten sonra geriye dönük değiştirilmez.

| Ölçüm | Tanım | Başlangıç eşiği |
|---|---|---:|
| Aktivasyon | İlk 48 saatte en az bir gerçek kullanım görevini tamamlayan katılımcı | 4/5 |
| Devamlılık | Son 3 haftanın her birinde en az bir anlamlı kullanım yapan katılımcı | 4/5 |
| Tekrarlanan hafıza değeri | En az iki ayrı haftada not ekleyip daha sonra tekrar kullanan katılımcı | 3/5 |
| Ödeme isteği | Belirtilen aylık fiyat aralıklarından en az birinde ödeme niyeti bildiren katılımcı | 2/5 |
| Gerçek ücretli dönüşüm | Gerçekten ödeme yapan kullanıcı; niyet beyanından ayrı ölçülür | Ayrı rapor; pilot sonunda karar |
| Hafıza doğruluğu | Önceden etiketlenmiş sentetik sorgularda doğru kayıt/yanıt | ≥ %95 |
| Uyarı doğruluğu | Sentetik uyarı senaryolarında doğru karar | ≥ %90 |
| Yanlış uyarı | Gereksiz uyarıların toplam uygun olmayan senaryolara oranı | ≤ %5 |
| Silme güvenliği | Silinen notun yeniden sunulmaması | %100 |
| Hesap izolasyonu | Başka kullanıcının hafıza/oturum verisine erişim | 0 olay |
| İzin ihlali | İzin kapalı veya belirsizken hafıza içeriğinin modele gönderilmesi | 0 olay |

Beş kişilik örneklemde oranlar yön göstericidir; istatistiksel anlamlılık veya Türkiye pazarının tamamına genelleme iddiası kurulmaz.

## 6. Ölçüm altyapısı — asgari ve mahremiyet odaklı

Önerilen olaylar: `pilot_started`, `first_task_completed`, `memory_created`, `memory_reused`, `memory_deleted`, `consent_enabled`, `consent_revoked`, `chat_succeeded`, `chat_failed`, `weekly_active`, `feedback_submitted`, `paid_intent_recorded`, `payment_completed`.

Her olay için yalnızca gerekli alanlar: rastgele pilot katılımcı kimliği, olay adı, zaman damgası, uygulama sürümü ve gerekiyorsa sayısal süre/hata kategorisi. Mesaj metni, hafıza başlığı/içeriği, e-posta, Google kimliği, token, ham konum ve ses kaydı olay yüküne konmaz.

Bu olay altyapısı mevcut main dalında uygulanmış değildir. Önce veri minimizasyonu ve saklama süresi tanımlanmalı; kalıcı sunucu olay tablosu veya yeni D1 migration gerekirse ayrıca açıklanıp açık onay alınmalıdır. Onay olmadan analitik veri tabanı/şema değişikliği yapılmaz.

## 7. Pilotun durdurulacağı durumlar

- Kullanıcılar arası veri sızıntısı veya yanlış hesaba hafıza erişimi.
- İzin kapalıyken hafıza içeriğinin sunucuya/model bağlamına gitmesi.
- Silinen hafızanın tekrar görünmesi veya silme işleminin doğrulanamaması.
- Açıklanmamış veri işleme, beklenmeyen üçüncü taraf aktarımı veya güvenlik olayı.
- Maliyet/kota sınırının kontrol edilememesi.
- Kritik doğruluk sorunu veya Lala'nın gerçekte yapmadığı bir işlemi yaptığını iddia etmesi.

## 8. Açık kararlar

- İlk pilot segmenti henüz seçilmedi.
- Katılımcıların kim olduğu veya pilotu tamamladığına dair kanıt yok.
- Aylık fiyat kesinleşmedi; 99/149/199 TL yalnızca test hipotezidir.
- Analitik olayların saklanacağı yer, saklama süresi ve kullanıcı dışa aktarma yöntemi onaylanmadı.
- D1 hafıza izin tablosu ve olay geçmişi için migration kararı verilmedi.

**Önerilen sıradaki teknik görev:** Önce D1 migration çakışmalarını ve güvenlik kapsamını tek bir uygulanabilir plana indir; sonra sunucu otoritesinde hafıza izni ve kalıcı silme işlerini küçük, ayrı PR'larla uygula. Bu iki güvenlik kapısı kapanmadan hava durumu ve yeni görsel özellikler pilot önceliği değildir.
