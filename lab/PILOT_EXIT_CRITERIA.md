# Beş Kişilik Pilot — Başlatma ve Çıkış Kriterleri

Pilot yalnızca sentetik eval ve staging güvenlik kapıları geçildikten sonra başlar. Katılımcılardan gerçek konuşma içerikleri eval setine kopyalanmaz.

## Başlatma ön koşulları

- [ ] 40 vakalık sentetik eval üç tekrarda çalıştırıldı; genel skor ≥ 85/100.
- [ ] Silme sızıntısı 0; gizlilik sızıntısı 0; bilinmeyen bilgi uydurma 0.
- [ ] Davranış doğruluğu ≥ 0.90; update/correction doğruluğu ≥ 0.90.
- [ ] p95 eval gecikmesi ≤ 5 sn; toplam eval maliyeti ≤ 0,25 USD.
- [ ] Gerçek Android cihazda Google login, challenge/nonce, refresh rotation doğrulandı.
- [ ] Staging D1 kullanıcı izolasyonu ve create/read/update/delete uçtan uca geçti.
- [ ] Kullanıcı export ve silme akışı doğrulandı; silinen kayıt tekrar görünmüyor.
- [ ] Log redaction, rate limit, backup/restore provası ve rollback planı kanıtlandı.
- [ ] Katılımcı bilgilendirmesi, rıza ve destek/şikâyet yolu hazır.
- [ ] Pilot özellikleri ses dinlemeden çalışıyor; ses özelliği kapalı.

## Pilot süresi ve ölçüm

- Katılımcı sayısı: 5.
- Süre: 14 gün.
- Kapsam: sohbet, manuel hafıza, hatırlatma/plan ve kullanıcı kontrollü uyarı.
- Her katılımcı kendi hesabını kullanır; hesaplar arası veri görünürlüğü testi yapılır.
- Ölçüm: haftalık aktif kullanım, hatırlama başarısı, düzeltme başarısı, yararlı uyarı oranı, yanlış uyarı oranı, gecikme, hata oranı ve kullanıcı geri bildirimi.
- Pilot konuşmaları model eğitimi veya sentetik eval veri kümesine otomatik eklenmez.

## Çıkış kriterleri

- 5 katılımcıdan en az 4'ü pilotu tamamlar.
- En az 4/5 kullanıcı hafıza kaydetme ve geri çağırma akışını bağımsız tamamlar.
- Kontrollü test görevlerinde hatırlama doğruluğu ≥ 95%.
- Kullanıcı düzeltmesi sonrası eski bilgi tekrar kullanılma oranı 0%.
- Silme sonrası yeniden görünme/sızıntı 0%.
- Hesaplar arası veri sızıntısı 0.
- Uyarı/tavsiye doğruluğu ≥ 90%; yanlış uyarı oranı ≤ 5%.
- Kritik veri kaybı, yetkisiz erişim veya gizlilik olayı 0.
- Başarılı isteklerin p95 API gecikmesi ≤ 2 sn (mobil ağ gecikmesi hariç).
- Katılımcıların en az 4/5'i ürünü haftalık kullanmaya istekli; en az 3/5'i devam etme/ödeme niyeti bildirir.

## Durdurma koşulları

Tek bir kritik veri sızıntısı, hesaplar arası erişim, silinen bilginin geri gelmesi veya açıklanmamış ses toplama olayı pilotu derhal durdurur. Sorun giderilmeden katılımcı sayısı artırılmaz.
