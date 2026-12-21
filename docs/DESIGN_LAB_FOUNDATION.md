# Lala360 Tasarım Laboratuvarı — Kurulum Temeli ve Deney Protokolü

Son doğrulama: 21 Aralık 2026
Durum: Tasarım Laboratuvarı'nın dokümantasyon temeli; uygulamadan bağımsız, henüz otomatik test altyapısı değildir.

## 1. Amaç ve sınırlar

Tasarım Laboratuvarı, Lala360'ın mevcut Android Compose arayüzünü koruyarak kullanılabilirlik, görsel tutarlılık, erişilebilirlik ve cihaz uyumluluğunu ölçmek için ortak bir çalışma yöntemi sağlar.

Bu ilk temel PR yalnızca dokümantasyondur. Android kaynak kodunu, tema değerlerini, bileşenleri, test bağımlılıklarını veya Gradle yapılandırmasını değiştirmez. Screenshot test sistemi, tasarım token dosyası ya da yeni bir uygulama ekranı oluşturmaz. Bunlar için ayrı teknik inceleme ve küçük PR gerekir.

Mevcut Adaptive Cosmic arayüzü başlangıç referansıdır. Laboratuvarın amacı tasarımı baştan yapmak değil; değişiklikleri ölçülebilir ve geri alınabilir hale getirmektir.

## 2. İncelenecek ekran ve görev envanteri

İlk kapsam mevcut üç ana ekrandır:

| Ekran | Temel kullanıcı görevi | Kritik kontroller |
|---|---|---|
| Sohbet | Lala'ya mesaj gönderme ve yanıtı okuma/dinleme | Mesaj hiyerarşisi, yazma alanı, gönderim durumu, klavye açıldığında görünürlük, uzun yanıt kaydırma |
| Hafızam | Hafıza kaydı ekleme, görme, düzenleme ve silme | Boş/dolu durum, form geri bildirimi, işlem hatasında veri korunması, uzun kayıtlar |
| Ayarlar | Uygulama tercihlerini ve bağlantı ayarlarını yönetme | Etiketlerin anlaşılması, hassas ayarların açık anlatımı, kaydetme/iptal davranışı |

Ortak kabuk:
- Üst alan ve Lala kimliği.
- Alt gezinme ve seçili/seçili olmayan durumlar.
- Kart, mesaj, form alanı, düğme ve durum göstergeleri.
- Sistem açık/koyu temasına uyum.

Her test, ekran görüntüsü yerine önce kullanıcı görevini ve beklenen sonucu tanımlar. Görsel kanıt bu görevi destekler; tek başına kullanılabilirlik kanıtı sayılmaz.

## 3. Tasarım sistemi envanteri

Aşağıdaki başlıklar laboratuvarda izlenecek tasarım token kategorileridir; mevcut kodda tek bir token kaynağı bulunduğu iddiası değildir.

| Token grubu | Kaydedilecek değerler | Kontrol |
|---|---|---|
| Renk | Arka plan, yüzey, metin, ikincil metin, vurgu, hata, başarı, sınır | Açık/koyu temada anlam ve kontrast |
| Tipografi | Stil, boyut, ağırlık, satır yüksekliği | Büyük yazı ve Türkçe karakterlerde taşma |
| Boşluk | Temel aralık ölçeği, ekran kenar boşluğu, kart iç boşluğu | Ekranlar arası ritim ve yoğunluk |
| Şekil | Kart, alan, düğme ve kapsül köşe yarıçapları | Bileşen tutarlılığı |
| Hareket | Süre, easing, tekrar, azaltılmış hareket davranışı | Gereksiz animasyon ve algılanan gecikme |
| Dokunma | Minimum hedef boyutu ve bileşenler arası mesafe | Yanlış dokunma ve erişilebilirlik |
| Katman | Yüzey, gölge, modal/overlay sırası | İçerik örtüşmesi ve okunabilirlik |

Token kaynağı oluşturulacaksa önce mevcut Compose renk ve ölçüleri çıkarılmalı, tekrar eden değerler belirlenmeli ve eşdeğerlik tablosu hazırlanmalıdır. Bu envanter tamamlanmadan toplu renk/ölçü refaktörü yapılmamalıdır.

## 4. Deney protokolü

Her tasarım deneyi ortak deney kaydı standardını kullanır ve aşağıdaki ek alanları içerir:

- screen_or_flow: ekran veya kullanıcı akışı.
- device_profile: ekran boyutu, çözünürlük/yoğunluk ve Android sürümü.
- font_scale: sistem yazı ölçeği.
- theme_mode: light / dark / system.
- start_state: boş, normal, uzun içerik, hata veya yükleniyor.
- task: kullanıcıdan istenen somut görev.
- expected_outcome: gözlemlenebilir başarı koşulu.
- observed_issue: taşma, belirsizlik, erişilebilirlik sorunu veya görev hatası.
- evidence: izinli ekran görüntüsü, video, test sonucu veya gözlem notu.
- severity: blocker / high / medium / low.
- decision: accept / reject / revise / inconclusive.

Bir deneyin karşılaştırılabilir olması için cihaz profili, yazı ölçeği, tema ve başlangıç durumu sabitlenmelidir. Farklı cihazlarda alınan ekran görüntüleri piksel piksel aynı olma beklentisiyle kıyaslanmamalıdır.

## 5. İlk test matrisi

| Boyut | Asgari senaryolar | Başarı koşulu |
|---|---|---|
| Tema | Sistem açık, sistem koyu, uygulama açıkken sistem temasını değiştirme | Metin ve kontrol durumları okunabilir; ekran yeniden açılmadan tema güncellenir |
| Ekran | Dar telefon, standart telefon, yatay yönelim (destekleniyorsa) | Kritik kontroller erişilebilir; içerik kesilmez |
| Yazı ölçeği | Varsayılan ve büyük yazı | Başlık, mesaj, form ve düğme metinleri taşmaz veya örtüşmez |
| İçerik | Boş durum, normal içerik, uzun mesaj/kayıt | Kaydırma ve eylemler kullanılabilir kalır |
| Klavye | Sohbette ve hafıza formunda klavye aç/kapat | Yazma alanı ve gönder/kaydet eylemi erişilebilir kalır |
| Erişilebilirlik | TalkBack odak sırası, içerik açıklamaları, dokunma hedefleri | Ana görevler ekran okuyucuyla tamamlanabilir |
| Kontrast | Metin, ikon, seçili gezinme, hata/başarı durumu | WCAG 2.2 AA hedefleri referans alınır; istisnalar kaydedilir |
| Durum | Yükleniyor, başarı, hata, çevrimdışı/bağlantı yok | Durum metinle anlaşılır; hata kullanıcı verisini kaybettirmez |

Bu matris henüz çalıştırılmış test sonucu değildir. Her satır için cihaz/OS bilgisi ve kanıt eklendiğinde tamamlandı sayılır.

## 6. Görsel regresyon ve otomasyon stratejisi

Aşamalı yaklaşım:

1. Manuel temel görüntü seti: Sohbet, Hafızam ve Ayarlar ekranlarının açık/koyu tema referansları.
2. Sabit cihaz profili: aynı emülatör/cihaz, Android sürümü, yazı ölçeği, dil ve sistem ayarları.
3. Kararlı durum: animasyonlar tamamlandıktan, klavye ve geçici bildirimler kapandıktan sonra kanıt alma.
4. Görsel inceleme: piksel farkı tek başına hata kararı değildir; font rasterizasyonu ve sistem çubukları gibi beklenen farklar ayrıştırılır.
5. Otomasyon seçimi: Compose UI testleri ve screenshot test kütüphanesi ancak mevcut Gradle/CI uyumluluğu incelendikten sonra ayrı PR ile eklenir.
6. CI kapısı: unit/UI testleri ve Debug APK build başarılı olmalı; görsel farklar açıklanmış ve onaylanmış olmalıdır.

Gerçek kullanıcı mesajları, kişisel hafıza kayıtları, token veya API anahtarları screenshot kanıtına alınmaz. Testler sentetik içerikle yürütülür.

## 7. Erişilebilirlik kalite kapıları

- Metin ve ikon anlamı yalnızca renkle aktarılmamalı.
- Etkileşimli öğelerin erişilebilir adı ve rolü olmalı.
- TalkBack odak sırası görsel/işlevsel sırayla uyumlu olmalı.
- Büyük yazı ölçeğinde içerik yeniden akmalı; kritik düğmeler kaybolmamalı.
- Dokunma hedefleri Android erişilebilirlik rehberine göre kontrol edilmeli.
- Metin kontrastı için WCAG 2.2 AA hedefi kullanılmalı; büyük metin ve ikon kontrolleri ayrı değerlendirilmelidir.
- Hareket hassasiyeti olan kullanıcılar için gereksiz hareketten kaçınılmalı; azaltılmış hareket tercihi varsa saygı gösterilmelidir.

## 8. Değişiklik ve geri alma kuralları

- Bir deney tek bir hipotezi sınamalıdır.
- Görsel düzenleme, sohbet/hafıza/ayar iş mantığını değiştirmemelidir.
- Bir PR mümkün olduğunca tek ekran veya tek ortak bileşen grubuyla sınırlı olmalıdır.
- Önce/sonra kanıtları aynı cihaz profiliyle alınmalıdır.
- Başarısız deney mevcut davranışa geri döndürülebilmelidir.
- Mevcut uygulama, yerel hafıza ve kullanıcı ayarları silinemez veya sıfırlanamaz.
- Yeni test bağımlılığı veya Gradle değişikliği ayrı teknik gerekçeyle sunulmalıdır.
- Kullanıcıya yayın veya production dağıtımı bu laboratuvar PR'larının kapsamı değildir.

## 9. İlk deney backlog'u

| Kimlik | Hipotez | Ölçüm | Öncelik |
|---|---|---|---|
| DESIGN-001 | Büyük yazı ölçeğinde üç ana ekranın görevleri kesintisiz tamamlanabilir | Taşma/örtüşme sayısı ve görev tamamlama | P0 |
| DESIGN-002 | Açık/koyu tema geçişi tüm temel bileşenlerde anlamı korur | Kontrast ve tema tutarsızlığı bulguları | P0 |
| DESIGN-003 | Sohbet klavyesi açıldığında yazma ve gönderme akışı görünür kalır | Görev başarısı ve görünür kontrol sayısı | P0 |
| DESIGN-004 | Hafızam boş/dolu/hata durumları birbirinden anlaşılır | Durum tanıma ve işlem sonucu | P1 |
| DESIGN-005 | TalkBack ile ana gezinme ve kayıt görevleri tamamlanabilir | Başarılı görev sayısı ve odak hataları | P1 |
| DESIGN-006 | Ortak bileşenlerde tekrar eden renk/boşluk değerleri azaltılabilir | Token eşleşme oranı ve görsel regresyon | P2 |

Bu backlog test sonucu değil, ilk deney önerileridir.

## 10. Tamamlanma tanımı

Bir tasarım iyileştirmesi ancak:
- Hipotez ve başarı ölçütü önceden yazılmışsa,
- Referans cihaz/tema/yazı ölçeği kayıtlıysa,
- İlgili görev senaryoları çalıştırılmışsa,
- Açık/koyu tema ve erişilebilirlik etkileri incelenmişse,
- CI ve Debug APK başarılıysa,
- Önce/sonra kanıtı ile sınırlamalar kaydedilmişse,
- Bağımsız gözden geçirme tamamlanmışsa
kabul edilir.

## 11. Kapsam dışı

Bu belge yeni UI kodu, token refaktörü, screenshot test bağımlılığı, cihaz testi, veri modeli, Worker/D1 değişikliği veya dağıtım içermez. Bunların her biri ayrı küçük PR ve kendi doğrulama kanıtını gerektirir.
