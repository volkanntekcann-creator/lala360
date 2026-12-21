# Ses Özelliği — Mahremiyet ve Android Uyum Kontrol Listesi

> Bu belge hukuki tavsiye değildir. Mühendislik tasarımı ve ürün güvenliği kontrol listesidir. KVKK ve elektronik haberleşme/iş hukuku gibi alanlarda yetkin hukuk danışmanı incelemesi gerekir.

Ses tetikleme özelliği; açık rıza, Android izinleri, arka plan çalışma sınırları ve veri yaşam döngüsü doğrulanana kadar ertelenmiştir. İlk pilot ses dinleme içermez.

## Amaç ve veri akışı

- [ ] Mikrofonun ne zaman aktif olduğu kullanıcıya görünür ve anlaşılır biçimde belirtiliyor.
- [ ] Varsayılan kapalı; açma işlemi ayrı, açık ve geri alınabilir kullanıcı eylemi.
- [ ] Sürekli ses kaydı yerine mümkün olan en düşük veri düzeyinde yerel ses etkinliği algılama değerlendirildi.
- [ ] Ham sesin cihaz dışına çıkması varsayılan olarak kapalı.
- [ ] STT/transkripsiyon gerekiyorsa hangi parçanın, hangi sağlayıcıya, hangi amaçla gittiği açıklanıyor.
- [ ] Ses kaydı, transkript, özet, embedding ve türetilmiş hafıza ayrı veri türleri olarak envantere alındı.
- [ ] Toplantıdaki diğer kişilerin verisi için bilgilendirme/rıza ve hukuki dayanak ayrıca değerlendirildi.
- [ ] Çocuklar, hassas veri, işyeri/özel alan ve üçüncü kişi konuşmaları için varsayılan koruma belirlendi.

## Açık rıza ve şeffaflık

- [ ] Amaç, kapsam, tetikleyici, alıcılar, saklama süresi ve kullanıcı hakları açık dilde açıklanıyor.
- [ ] İzin reddedildiğinde uygulamanın temel sohbet/hafıza özellikleri çalışmaya devam ediyor.
- [ ] Kullanıcı her an duraklatabiliyor ve özelliği tamamen kapatabiliyor.
- [ ] Mikrofon aktifken kalıcı ve görünür durum göstergesi var.
- [ ] Kayıt/transkript geçmişi ve silme işlemleri kullanıcı tarafından görülebiliyor.
- [ ] Rıza geri çekildiğinde yeni toplama derhal duruyor; ilişkili veriler için silme akışı tetikleniyor.
- [ ] Üçüncü kişilere ait konuşmaların saklanması için ürün ve hukuk değerlendirmesi tamamlandı.

## Android teknik kontrolleri

- [ ] `RECORD_AUDIO` yalnız özellik etkinleştirilirken isteniyor; gerekçe uygulama içinde açıklanıyor.
- [ ] Android sürümleri ve OEM davranışları için izin akışı gerçek cihazlarda test edildi.
- [ ] Arka plan mikrofon kullanımı Android foreground service ve ilgili tip/izin koşullarıyla uyumlu.
- [ ] Foreground service bildirimi ve kullanıcı tarafından durdurma yolu mevcut.
- [ ] Android 12+ mikrofon gizlilik göstergesi ve sistem mikrofon anahtarı davranışı test edildi.
- [ ] Android 14+ foreground service türü/izin kısıtları ve hedef SDK gereklilikleri doğrulandı.
- [ ] Pil optimizasyonu, Doze, process death, yeniden başlatma ve OEM arka plan kısıtları test edildi.
- [ ] Mikrofon izni kaldırılırsa veya sistem mikrofonu kapatırsa güvenli biçimde duruyor.
- [ ] Gizli/örtülü kayıt veya izin atlatma yok.

## Veri minimizasyonu ve güvenlik

- [ ] Ham ses saklanmıyor; saklama zorunluysa süre ve gerekçe sınırlı.
- [ ] Transkript ve hafıza için ayrı retention politikası var.
- [ ] Aktarım TLS ile; depolama şifrelemesi ve anahtar erişimi belgeli.
- [ ] Token/secret Android Keystore tabanlı güvenli depoda; loglarda yok.
- [ ] Kullanıcılar arası erişim izolasyonu test edildi.
- [ ] Loglarda ham ses, transkript, kişisel içerik veya bearer token bulunmuyor.
- [ ] Rate limit, abuse kontrolü ve maliyet limiti var.
- [ ] Export, silme, tombstone ve audit event akışları test edildi.
- [ ] Silme sonrası cache, embedding, arama indeksi, yedek ve türetilmiş özetlerin yaşam döngüsü tanımlı.

## KVKK / aktarım incelemesi

- [ ] Veri sorumlusu/veri işleyen rolleri belirlendi.
- [ ] İşleme amaçları ve hukuki dayanaklar hukuk danışmanıyla doğrulandı.
- [ ] Aydınlatma metni ve gerekiyorsa açık rıza metni hazırlandı.
- [ ] Yurt dışına aktarım yapılan sağlayıcılar, alt işleyenler ve bölgeler listelendi.
- [ ] KVKK m.9 kapsamındaki güncel aktarım mekanizması hukuk danışmanıyla doğrulandı.
- [ ] Saklama/imha politikası ve ilgili kişi başvuru akışı hazır.
- [ ] Veri ihlali müdahale ve bildirim planı hazır.
- [ ] Üçüncü kişilerin konuşmalarının işlenmesi için ayrı risk analizi tamamlandı.

## Yayın kapısı

Bu listedeki tüm kritik maddeler kanıtla kapatılmadan ses özelliği etkinleştirilmez. Hukuki değerlendirme tamamlanmadan “KVKK uyumlu” iddiası kullanılmaz.
