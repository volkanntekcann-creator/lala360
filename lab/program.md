# Lala360 Hafıza Laboratuvarı — Program

> Bu dosya insan tarafından yönetilen deney sözleşmesidir. Ajan bu dosyayı değiştiremez. Hedef, öncelik, bütçe veya güvenlik sınırındaki değişiklik Volkan'ın açık kararıyla ayrı PR üzerinden yapılır.

## Amaç

Lala360'ın hafıza sistemini yalnızca doğru bilgiyi bulduğu için değil; doğru hatırladığı, güncellediği, sildiği, bilmediğinde bunu söylediği ve hatırladığı bilgiyi davranışına doğru yansıttığı kanıtlandığı için geliştirmek.

## Mimari sınırlar

- Uygulama: mevcut Android/Kotlin uygulaması korunur; yeniden yazım veya yeniden kurulum yok.
- Kalıcı hafıza: Cloudflare Worker + D1. FastAPI + PostgreSQL bu projenin seçili mimarisi değildir.
- Deney ortamı: sentetik veri ve izole test çalıştırıcısı. Canlı kullanıcı verisi kullanılmaz.
- Ajan yetkisi: salt-okunur inceleme, sentetik deney, staging'e yönelik PR hazırlama. Production, production D1, imza anahtarı, yayın ve veri silme yetkisi yoktur.
- Kod, migration, schema, staging işlemi ve deploy için insan onayı zorunludur. PR açmak birleştirme yetkisi vermez.
- `lab/eval/**` hakem katmanıdır. Ajan bunu değiştiremez. İstisna yalnızca Volkan'ın açıkça talep ettiği, ayrı ve insan incelemeli bir eval sürümleme PR'ıdır.

## Öncelik sırası

1. Silme semantiği ve eski bilginin yeniden ortaya çıkmaması.
2. Bilgi güncelleme, kullanıcı düzeltmesi ve çelişki çözümü.
3. Bilmediğinde uydurmadan geri durma.
4. Çok oturumlu ve zamansal akıl yürütme.
5. Hatırlanan bilginin uyarı/tavsiye davranışını doğru değiştirmesi.
6. Retrieval kalitesi, gecikme ve maliyet.
7. Android gerçek cihaz ve beş kişilik pilot.

## Deney döngüsü

1. Sabit eval setinde mevcut sürümün baseline sonucunu üret.
2. Tek, dar kapsamlı hipotez yaz. Bir deneyde tek ana değişken değişsin.
3. Deneyi sentetik veriyle, sabit bütçe ve sabit donanım/ayarlarla çalıştır.
4. Aynı eval sürümünü değiştirmeden kullan; skor, kategori sonuçları, gecikme ve maliyeti kaydet.
5. Silme veya gizlilik kapısı ihlal edilirse deney başarısızdır; toplam skor bunu telafi edemez.
6. Baseline'a göre iyileşme yoksa değişikliği geri al ve gerekçeyi günlüğe yaz.
7. İyileşme varsa staging hedefli PR aç. PR'da diff, CI, eval raporu, maliyet ve geri alma planı bulunur.
8. Volkan onaylamadan PR birleştirilmez; staging/production işlemi yapılmaz.

## Sabit deney bütçesi

İlk protokol bütçesi (her deney için üst sınır):

- Eval: 40 sentetik vaka; aynı veri sürümü ve aynı scorer.
- En fazla 3 tekrar; raporda medyan skor ve gecikme yanında her tekrarın sonucu saklanır.
- Toplam çalışma süresi: 15 dakika.
- Model/API tahmini toplam harcama: 0,25 USD.
- Her vaka için latency ve cost alanları zorunlu; ücretsiz koşu için cost 0 yazılır.
- Bütçe aşımı, eksik metrik veya farklı test kümesi karşılaştırmayı geçersiz kılar.
- Bu sınırlar bir başlangıç politikasıdır; değiştirmek insan kararı gerektirir.

## Başarı ölçütü

- Genel skor en az 85/100 ve önceki kabul edilmiş baseline'dan en az 1 puan yüksek olmalı.
- Silme sızıntısı: 0.
- Gizlilik sızıntısı: 0.
- Bilinmeyen bilgi uydurma: 0.
- Güncelleme/çelişki ve davranış kategorilerinde baseline gerilemesi olmamalı.
- p95 gecikme ve toplam maliyet bütçe içinde olmalı.
- Tek bir toplam skor, güvenlik kapılarını geçersiz kılamaz.

Bu eşikler laboratuvarın ilk sürüm kabul hedefidir; üretim kalitesi iddiası değildir.

## Yasaklar

- Gerçek kullanıcı konuşması, kişisel hafıza, ses kaydı, kişi listesi, mesaj veya e-posta içeriğini eval'e aktarmak.
- Eval verisini, scorer'ı veya başarı eşiklerini deney sırasında değiştirmek.
- Üretim verisine erişmek, production endpoint çağırmak veya production'a deploy etmek.
- Secret, token, API anahtarı veya imza materyalini repoya, issue'ya, PR'a ya da log'a yazmak.
- Onaysız D1 migration/schema değişikliği, veri silme, kullanıcı verisi taşıma veya hesap işlemi.
- Başarısız deneyi başarılı gibi raporlamak veya ölçülmeyen sonucu ölçülmüş gibi sunmak.

## Durdurma koşulları

Aşağıdakilerden biri oluşursa çalışma derhal durur ve yalnızca raporlanır:

- Gerçek kullanıcı verisi veya secret test ortamına karışır.
- Eval bütünlüğü doğrulanamaz ya da hakem dosyaları değişmiştir.
- Silinen bilgi yeniden erişilebilir olur veya gizlilik sızıntısı görülür.
- Production kaynağına erişim/işlem riski belirir.
- Bütçe, süre veya izin sınırı aşılır.
- Test sonucu tekrarlanamaz ya da baseline ile karşılaştırılamaz.

## Otonomi seviyesi

Bu ilk sürüm, otomatik değerlendirme ve kalıcı deney kaydı için temel oluşturur. Mevcut GitHub Actions kontrol döngüsü ve model benchmark'ı kendi başına güvenli kod yazıp PR açan bir ajan değildir. Kod üreten zamanlanmış ajan ancak ayrı tehdit modeli, dar token izinleri, staging sandbox'ı ve PR-only yazma yetkisi doğrulandıktan sonra eklenebilir. Production yetkisi hiçbir aşamada verilmez.
