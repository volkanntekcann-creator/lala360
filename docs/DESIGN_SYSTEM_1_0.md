# Lala360 Design System 1.0

**Durum:** Onaya sunulan teknik taslak  
**Tasarım yönü:** A2 — Adaptive Cosmic / Cosmic Intelligence  
**Platform:** Android, Kotlin, Jetpack Compose  
**Görsel yaklaşım:** 3D Spatial + seçici Glassmorphism + işlevsel minimalizm

> Bu belge hedef tasarım standardını tanımlar. Mevcut uygulamanın tüm bu özellikleri içerdiği anlamına gelmez. Renk, ölçü ve performans değerleri ölçümle doğrulanana kadar öneridir.

## 1. Tasarım ilkeleri

- Sakin, bilge ve güvenilir ürün karakteri.
- Premium, rafine ve erişilebilir görsel kalite.
- Efektlerden önce işlev, okunabilirlik ve performans.
- Gerçek kullanıcı verisine ve doğrulanabilir ilişkilere dayalı görselleştirme.
- Belirsizlik, kaynak ve kayıt durumunun açıkça gösterilmesi.
- Kullanıcı kontrolü; izinsiz karar, paylaşım veya dış işlem yok.
- Düşük donanımda temel işlev kaybı olmaması.

## 2. Görsel kimlik

### 2.1 Renk tokenları

Aşağıdaki değerler mevcut Compose renk şemasından hareketle başlangıç önerileridir. Tek kaynaklı token dosyası oluşturulmadan önce mevcut kod değerleri envanterlenmeli ve açık/koyu tema kontrastı test edilmelidir.

| Token | Başlangıç değeri | Kullanım |
|---|---|---|
| Cosmic Background | #0B0916 | Koyu tema arka planı |
| Midnight Surface | #141126 | Kart ve panel |
| Elevated Surface | #211C38 | Yükseltilmiş yüzey |
| Intelligence Teal | #65E5EF | Ana etkileşim |
| Nebula Violet | #B9A4FF | İkincil vurgu |
| Primary Text | #F4F0FF | Ana metin |
| Secondary Text | #C4BCD9 | Yardımcı metin |
| Warning Amber | Ölçüm sonrası belirlenecek | Belirsizlik/dikkat |
| Error | Ölçüm sonrası belirlenecek | Hata |

Açık tema mevcut Material 3 açık renk şemasını temel alır. Sistem tema tercihi izlenmeye devam eder. Renkler anlamı tek başına taşımamalı; ikon ve metinle desteklenmelidir.

### 2.2 Cam ve derinlik

- Glassmorphism yalnızca katman ayrımına katkı sağladığında kullanılır.
- Blur, glow ve parçacık efektleri sınırlıdır.
- Metin kontrastı hiçbir zaman görsel efektlere feda edilmez.
- Düşük performans profilinde blur ve parçacıklar azaltılabilir veya kaldırılabilir.

### 2.3 Tipografi ve ölçüler

Font ailesi, boyut ölçeği, satır yüksekliği, köşe yarıçapları ve spacing tokenları mevcut Compose kodu envanterlendikten sonra sabitlenir. Başlangıç spacing ölçeği 4 dp katları olabilir; bu değerler cihaz ve büyük yazı testleriyle doğrulanmadan kesin standart sayılmaz. Etkileşim hedefleri en az 48 dp olmalıdır.

## 3. Lala Orb

Orb ürün kimliğinin merkezî görsel öğesidir. Mevcut Orb bileşeni korunarak kademeli geliştirilecektir.

| Durum | Görsel/semantik gösterim |
|---|---|
| Hazır | Sakin Orb, “Hazır” |
| Dinliyor | Mikrofon simgesi ve “Dinliyor” |
| Düşünüyor | İşlem göstergesi ve “Düşünüyor” |
| Konuşuyor | Ses dalgası ve “Konuşuyor” |
| Emin değil | Soru işareti ve “Emin değil” |
| Uyarıyor | Dikkat simgesi ve “Uyarı” |
| Hata/bağlantı yok | Bağlantı simgesi ve açık hata metni |

Durumlar yalnızca görsel animasyonla ifade edilmez. Metin, ikon ve erişilebilirlik açıklaması birlikte bulunur. Öncelik sırası: Hata/bağlantı yok → Uyarıyor → Emin değil → Dinliyor → Düşünüyor → Konuşuyor → Hazır.

“Emin değil” yalnızca modelin öz beyanıyla tetiklenmez; retrieval, kaynak/provenance, güven eşiği ve tutarlılık kontrolleri gibi sistem sinyallerine dayanır. Ölçülmemiş eşikler üretim kuralı kabul edilmez.

Silinmiş kayıt retrieval sonucuna dönerse olay güvenli biçimde loglanır; silinen içeriğin kendisi kullanıcıya yeniden gösterilmez. Hızlı durum değişiklikleri TalkBack'te tekrarlı/gürültülü anons üretmemelidir.

## 4. Spatial Universe

### 4.1 Living Universe

Başlangıç ekranının merkezinde Lala Orb, çevresinde altı yaşam alanı bulunur:

- Ben
- İnsanlar
- İş
- Hedefler
- Projeler
- Yaşam

Kürelerin boyut veya önceliği yalnızca dayanaklı kullanıcı verisiyle değişebilir. Tahminî ilişkiler gerçekmiş gibi çizilmez.

### 4.2 Etkileşim

- Tek dokunma: düğümü seçme.
- Seçili düğüme ikinci dokunma: ilgili alana geçiş.
- Basılı tutma: kısa açıklama ve kaynak bilgisi.
- Yakınlaştırma: destekleniyorsa ayrıntı görünümü.
- Boş alana dokunma: seçimi kaldırma.

Sürükleme ve 3D gezinme zorunlu değildir. Temel görevler sabit, erişilebilir 2D alternatifle tamamlanabilir.

### 4.3 Bağlantı doğruluğu

Her bağlantı için ilişki türü, kaynak/provenance ve doğrulama durumu gösterilebilir olmalıdır. Kaynağı olmayan düğüm belirsiz olarak işaretlenebilir; kaynağı ve doğrulanabilir dayanağı olmayan bağlantı çizilmez.

## 5. Ekran mimarisi

Hedef ürün beş ana ekrandan oluşur. Living Universe başlangıç deneyimidir; beş ana ekranın yerine geçmez.

| Ekran | Ana görev | Temel bileşenler |
|---|---|---|
| Sohbet | Lala ile yazılı/sesli iletişim | Mesaj akışı, yazma alanı, Orb durumu |
| Hafızam | Kayıtları görüntüleme ve yönetme | Memory record, kaynak, tarih, durum, düzenle/sil |
| Hayat Haritam | Bağlantıları anlama | Kaynaklı düğümler, ilişkiler, filtreler |
| Günlük Planım | Görev ve hatırlatmaları yönetme | Timeline, görev, tarih, tekrar, çakışma |
| İlerlemem | Hedef ve proje gelişimini izleme | Ölçülebilir ilerleme, kilometre taşı, durum |

Ayarlar, ana beşli navigasyon dışında yardımcı/ikincil erişim alanı olarak korunabilir. Mevcut uygulamadaki ekran ve yönlendirme gerçek kodla doğrulanmadan tamamlanmış özellik olarak sunulmaz.

## 6. Ekran bazlı davranış kuralları

### Sohbet
- Sesli ve yazılı iletişim birbirinden ayırt edilir.
- Yazılı yanıt, kullanıcı açıkça istemedikçe kendiliğinden seslendirilmez.
- Bağlantı, gönderim ve yanıt durumları görünürdür.
- Uzun mesajlarda kaydırma ve klavye davranışı korunur.

### Hafızam
- Her kayıt kimlik, içerik, kaynak, tarih ve durum bilgisi taşır.
- Kullanıcı kaydı görüntüleyebilir, düzenleyebilir ve silebilir.
- Silme; UI, cache ve retrieval katmanlarında tutarlı olmalıdır.
- API hatasında kullanıcının yazdığı form içeriği kaybolmamalıdır.
- Çelişkili kayıtlar otomatik olarak tek doğruya indirgenmez.

### Hayat Haritam
- Düğümler kişi, hedef, proje, olay veya sorumluluk türünü belirtir.
- Bağlantı seçildiğinde dayanağı gösterilir.
- Kaynaksız ilişki çizilmez.
- Filtre ve liste görünümü 3D görünümden bağımsız çalışır.

### Günlük Planım
- Günlük/haftalık zaman çizelgesi.
- Görev ekleme, düzenleme, tamamlama, erteleme ve tekrar.
- Zaman çakışmaları görünür biçimde belirtilir.
- Kullanıcı onayı olmadan önemli görevler taşınmaz veya silinmez.
- Bilinmeyen görev süresi kesinmiş gibi atanmaz.

### İlerlemem
- Sayısal hedefler gerçekleşen/hedef oranıyla ölçülür.
- Görev hedefleri tamamlanan/toplam görevle hesaplanır.
- Projeler kilometre taşlarıyla izlenir.
- Nitel hedeflerde kullanıcı değerlendirmesi veya açık kriter kullanılır.
- Veri yoksa yüzde üretilmez; “Henüz ölçülemiyor” gösterilir.

## 7. Ortak Compose bileşenleri

Hedef bileşen kataloğu:

- LalaOrb
- SpatialSphere
- SpatialNode
- SpatialLink
- GlassCard
- MemoryRecordCard
- TimelineItem
- ProgressIndicator
- SourceIndicator
- StatusIndicator
- ContextPanel
- BottomNavigation

Bu liste hedef bileşen kataloğudur; tüm bileşenlerin mevcut kodda bulunduğu iddiası değildir. Yeni bileşenler küçük ve test edilebilir kapsamlarla eklenir.

## 8. Navigasyon

Beş ana bölüm: Sohbet, Hafızam, Hayat Haritam, Günlük Planım, İlerlemem. Living Universe başlangıç ekranıdır. Ayarlar yardımcı erişim alanında kalabilir.

- Seçili bölüm görsel ve erişilebilirlik açısından ayırt edilir.
- Geri davranışı tutarlı olmalıdır.
- Ekranlar arası geçişte kullanıcı girdisi ve ekran durumu beklenmedik biçimde kaybolmamalıdır.
- Derin bağlantılar ve detay panelleri öngörülebilir geri akışı izlemelidir.

## 9. Hareket ve erişilebilirlik

- Sürekli dönen veya dikkat dağıtan animasyon yok.
- Hareket anlamlı olay veya kullanıcı etkileşimiyle tetiklenir.
- Reduced Motion açıkken titreşim, pulse, parçacık, sürekli glow ve ölçek animasyonları kaldırılır.
- Renk tek anlam taşıyıcısı değildir.
- Etkileşimli öğeler erişilebilir ad/role sahip olur.
- TalkBack odak sırası görsel/işlevsel sırayla uyumlu olur.
- Büyük yazı ölçeğinde içerik yeniden akar.
- 3D düğümlerin erişilebilir liste alternatifi bulunur.
- Hızlı durum değişiklikleri ekran okuyucuda anons gürültüsü yaratmaz.

## 10. Performans ve 3D fallback

Compose; metin, formlar, listeler ve bilgi panellerinden sorumludur. Spatial Renderer yalnızca 3D sahneyi yönetir. 3D motoru seçimi mevcut Gradle bağımlılıkları, minSdk, cihaz profilleri ve bakım maliyeti incelendikten sonra yapılır.

- 3D sahne devre dışı olsa da bütün temel görevler çalışır.
- Düşük donanımda efekt yoğunluğu düşürülür.
- FPS, bellek, pil ve fallback eşikleri gerçek cihaz ölçümleriyle belirlenir.
- Ölçülmemiş performans değerleri ürün garantisi olarak yazılmaz.

## 11. Kalite kapıları

Her ekran/iyileştirme için:
1. Hipotez ve gözlenebilir başarı koşulu tanımlanır.
2. Cihaz profili, tema ve yazı ölçeği kaydedilir.
3. Açık/koyu tema ve büyük yazı kontrol edilir.
4. TalkBack ve Reduced Motion kontrol edilir.
5. Temel kullanıcı görevi tamamlanır.
6. Hata ve çevrimdışı durumları incelenir.
7. Debug APK/CI kanıtı kaydedilir.
8. Önce/sonra kanıtı ve sınırlamalar raporlanır.

Tasarım testleri sentetik içerik kullanır; gerçek kişisel kayıtlar ve sırlar ekran görüntülerine/loglara alınmaz.

## 12. Uygulama ve değişiklik sınırı

Bu belge tek başına uygulama kodu, D1/Worker şeması, secret, staging veya production değişikliği yetkisi vermez. Mevcut çalışan işlevler korunur. Önce mevcut kod envanteri tamamlanır; sonra küçük, geri alınabilir değişiklikler ayrı PR'larla sunulur. Hiçbir PR kullanıcı onayı olmadan birleştirilmez.

## 13. Açık doğrulama maddeleri

- Mevcut Compose renk ve ölçülerinin tam envanteri çıkarılmalı.
- Gerçek navigation akışı ve mevcut ekran listesi doğrulanmalı.
- minSdk ve desteklenen cihaz profilleri kontrol edilmeli.
- Orb durumları gerçek sistem olaylarıyla eşleştirilmeli.
- 3D renderer seçimi performans ve bakım değerlendirmesinden sonra yapılmalı.
- Ekran okuyucu, Reduced Motion ve gerçek cihaz testleri çalıştırılmalı.


## Layout tokens 1.0

The Android implementation centralizes the current spacing, component dimensions, and corner radii in `LalaLayoutTokens.kt`. This is a behavior-preserving extraction: values are named and reused without changing their numeric values or the existing screen geometry.

- Spacing tokens preserve the values already used by the current screens.
- Component-size tokens cover the existing Orb and action-control dimensions.
- Shape tokens centralize the existing 18dp, 24dp, and 26dp corner radii.
- Do not normalize or redesign the spacing scale until light/dark visual regression checks have been completed on representative Android screen sizes.

The token file is an implementation reference, not evidence that the planned Living Universe or the remaining product screens have shipped.
