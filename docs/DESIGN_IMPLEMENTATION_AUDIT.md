# Lala360 Tasarım Uygulama Denetimi

**Tarih:** 22 Aralık 2026  
**Durum:** Salt-okunur kaynak incelemesine dayalı teknik denetim  
**Kapsam:** `main` dalındaki Android Compose uygulaması, mevcut tasarım belgeleri ve README  
**Amaç:** `docs/DESIGN_SYSTEM_1_0.md` hedeflerini mevcut uygulamayla karşılaştırmak. Bu belge kod değişikliği veya tamamlanmış özellik iddiası değildir.

## 1. İncelenen kaynaklar

- `docs/DESIGN_SYSTEM_1_0.md`
- `docs/DESIGN_LAB_FOUNDATION.md`
- `DURUM.md`
- `README.md`
- `app/build.gradle.kts`
- `app/src/main/AndroidManifest.xml`
- `app/src/main/java/com/lala360/app/MainActivity.kt`
- `app/src/main/java/com/lala360/app/MemoryItem.kt`

İnceleme GitHub `main` dalındaki dosyaların okunmasıyla yapıldı. Bu çalışma Android cihazda çalıştırma, APK kurma veya gerçek cihaz testi değildir.

## 2. Mevcut uygulamanın doğrulanmış tablosu

| Alan | Kaynakta görülen durum | Kanıt / sınır |
|---|---|---|
| Android yapılandırması | Kotlin + Jetpack Compose; namespace/applicationId `com.lala360.app`; compileSdk 35; minSdk 26; targetSdk 35 | `app/build.gradle.kts` |
| Uygulama kabuğu | Tek `MainActivity.kt` içinde ana uygulama, ekranlar, tema ve yardımcı işlevler | `MainActivity.kt` |
| Ana sekmeler | Sohbet, Hafızam, Ayarlar | `Tab { Chat, Memory, Settings }` ve üç NavigationBarItem |
| Sohbet | Metin, Android konuşma tanıma, TTS ve Worker isteği | `ChatScreen`, `requestLalaGateway` |
| Hafıza | Yerel SharedPreferences tabanlı kayıt; ekleme, listeleme ve silme | `MemoryItem.kt`, `MemoryScreen` |
| Hafıza kimliği | Yerel kayıt modelinde UUID tabanlı `id` mevcut | Bu, kaynak/provenance veya sunucu tarafı kalıcı kimlik kanıtı değildir |
| Tema | `isSystemInDarkTheme()` ile sistem açık/koyu tema seçimi; Material 3 renk şemaları | `LalaApp` |
| Lala Orb | Gradient ve radial gradient kullanan statik görsel Composable | `LalaOrb`; gerçek sistem durum makinesi olduğu doğrulanmadı |
| 3D sahne | İncelenen `app/build.gradle.kts` içinde ayrı 3D renderer bağımlılığı görünmüyor | Bu dosya kapsamındaki gözlem; başka modül/harici entegrasyon iddiası yok |
| Hayat Haritam | Mevcut ana navigasyonda veya incelenen ana aktivitede ayrı ekran yok | Hedef tasarım, mevcut özellik değil |
| Günlük Planım | Mevcut ana navigasyonda veya incelenen ana aktivitede ayrı ekran yok | Hedef tasarım, mevcut özellik değil |
| İlerlemem | Mevcut ana navigasyonda veya incelenen ana aktivitede ayrı ekran yok | Hedef tasarım, mevcut özellik değil |

## 3. Tasarım sistemi ile mevcut uygulama arasındaki fark

| Design System 1.0 hedefi | Mevcut durum | Değerlendirme |
|---|---|---|
| Beş ana ekran | Üç sekme: Sohbet, Hafızam, Ayarlar | Navigasyon ve ekran mimarisi genişletilmeli |
| Living Universe başlangıç deneyimi | Sohbet başlangıç ekranı; altı yaşam küresi yok | Henüz uygulanmadı |
| Durumları olan Lala Orb | Statik Orb görseli | Sistem olaylarına bağlı durum modeli gerekli |
| Memory Galaxy | Liste/kart tabanlı yerel hafıza | Kaynak, tarih, güven ve durum alanları UI/modelde görünmüyor |
| Hafıza düzenleme | Ekleme ve silme akışı gözlendi; düzenleme akışı görünmüyor | Düzenleme tasarlanmalı |
| Kaynaklı Life Map | Ayrı grafik/harita ekranı yok | Henüz uygulanmadı |
| Günlük zaman çizelgesi | Görev/takvim ekranı yok | Henüz uygulanmadı |
| İlerleme görselleştirmesi | Hedef/proje ilerleme ekranı yok | Henüz uygulanmadı |
| Ortak token/bileşen sistemi | Tema renkleri mevcut; tekil token kataloğu ve ayrıştırılmış bileşen modülleri doğrulanmadı | Önce envanter ve küçük refaktör |
| 3D + 2D fallback | İncelenen uygulama modülünde renderer/fallback mimarisi doğrulanmadı | Motor seçimi ve prototip sonraki aşama |
| Erişilebilirlik kalite kapıları | Tasarım laboratuvarı belgesinde tarifli; bu denetimde gerçek cihaz/TalkBack sonucu yok | Test edilmeden tamamlandı denemez |

## 4. Öncelikli tutarsızlıklar ve riskler

### 4.1 Hafıza aktarımı hakkında dokümantasyon tutarsızlığı

`MainActivity.kt` içinde Worker isteği oluşturulurken `memories` listesinden en fazla 20 kayıt JSON isteğine ekleniyor. `MemoryScreen` de notların telefonda saklandığını ve AI yanıtı için en fazla 20 notun gönderildiğini açıklıyor. Buna karşılık `README.md` içinde hafıza notlarının AI isteğine otomatik gönderilmediği yazıyor.

Bu üç ifade birbiriyle uyumlu değil. Gerçek davranışın kodda görünen aktarım olduğu; README metninin güncellenmesi gerektiği veya aktarım davranışının ayrıca ürün kararıyla değiştirilmesi gerektiği doğrulanmalı. Bu denetim aktarım davranışını değiştirmez.

### 4.2 Yazılı yanıtın otomatik seslendirilmesi

`ChatScreen` içinde `voiceReplies` varsayılanı `true` olarak başlatılıyor. Bu, yazılı yanıtların da otomatik seslendirilmesine yol açabilecek mevcut davranıştır. Kullanıcının yazılı/sesli yanıt tercihi açık ve kalıcı bir ayar olmalı; varsayılan davranış ürün kararıyla netleştirilmeden tasarım tamamlandı sayılmamalıdır.

### 4.3 Hafıza modelinin kapsamı

Mevcut `MemoryItem` modeli `id`, `title` ve `detail` alanlarını içeriyor. Design System 1.0'da hedeflenen kaynak/provenance, tarih, güven ve kayıt durumu bu modelde görünmüyor. Bu alanları eklemek kalıcı hafıza veri modelini etkileyebilir; bu nedenle yalnız UI çalışması içinde sessizce şema değişikliği yapılmamalı, ayrı tasarım ve açık onay kapısı kullanılmalıdır.

## 5. Önerilen uygulama sırası

1. **Mevcut davranışların netleştirilmesi:** Hafıza aktarım açıklaması ve otomatik seslendirme tercihi arasındaki tutarsızlıkları ele al.
2. **Compose tasarım temeli:** Mevcut renkleri ve ölçüleri envanterle; token kaynağını mevcut görünümü bozmadan oluştur.
3. **Navigasyon kabuğu:** Beş ekranın navigasyon ve durum koruma tasarımını hazırla; işlevi olmayan ekranları tamamlanmış gibi göstermeden prototiple.
4. **Living Universe 2D işlev prototipi:** Orb ve altı yaşam alanının yerleşimini, erişilebilir 2D alternatifle doğrula.
5. **Hafızam görsel geliştirmesi:** Mevcut CRUD davranışını koru; kaynak/tarih/güven alanlarını ancak veri modeli kararı onaylandıktan sonra bağla.
6. **Hayat Haritam, Günlük Planım ve İlerlemem:** Önce sentetik veriyle UI prototipleri; gerçek veri bağlantıları ayrı kapsam ve testlerle.
7. **3D renderer kararı:** Mevcut cihaz profili, minSdk 26, bellek/pil ölçümü ve bakım maliyeti üzerinden küçük prototip karşılaştırması yap.
8. **Kalite kapıları:** Açık/koyu tema, dar ekran, büyük yazı, TalkBack, Reduced Motion ve düşük donanım fallback testlerini kanıtla.

## 6. Değişiklik sınırı

Bu denetim yalnızca dokümantasyondur. Android kaynak kodu, Gradle bağımlılıkları, Worker, D1, veri modeli, secret, staging, production veya kullanıcı cihazındaki veriler değiştirilmemiştir. Gerçek cihaz testi veya yeni APK üretimi yapılmamıştır.

Herhangi bir PR birleştirilmeden önce değişen dosyaların tam listesi kullanıcıya sunulmalı ve açık `tamam` onayı beklenmelidir.
