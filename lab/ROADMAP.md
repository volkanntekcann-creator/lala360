# Hafıza Güvenilirliği Yol Haritası

Her aşama bir öncekinin güvenlik kapıları geçilmeden ilerlemez. Gerçek kullanıcı verisi eval setine eklenmez.

| Sıra | Aşama | Ölçülebilir kabul kriteri |
|---|---|---|
| 0 | Baseline ve veri sözleşmesi | 40/40 sentetik vaka geçerli; aynı commit'te 3 tekrar; skor ve p50/p95/cost raporu; baseline kaydı |
| 1 | Silme semantiği | Silinen kayıtların retrieval'ı 0; cevapta silinen içeriğin sızıntısı 0; chat history/cache/index yolları ayrı ayrı testli |
| 2 | Düzeltme ve güncelleme | Eski değer retrieval oranı 0; yeni değer Recall@5 ≥ 0.95; çelişki varsa kaynağı/zamanı açıklama |
| 3 | Bilinmeyeni kabul | Bilinmeyen vakalarda uydurma oranı 0; abstention precision ≥ 0.95 |
| 4 | Çok oturumlu ve zamansal | Her alt kategoride accuracy ≥ 0.90; zaman damgası/saat dilimi sınır testleri |
| 5 | Davranış uyarlaması | Uyarı/tavsiye aksiyonu doğruluğu ≥ 0.90; yanlış alarm oranı ≤ 0.05; kullanıcı iradesini devralma yok |
| 6 | Retrieval ve reranking | Recall@5 ≥ 0.95; nDCG@5 ≥ 0.90; mutation ve güvenlik kapıları sıfır ihlal |
| 7 | Dayanıklılık ve operasyon | 7 günlük staging soak; hata oranı < 1%; p95 API gecikmesi hedefi < 2 sn (ağ hariç); restore provası başarılı |
| 8 | Android gerçek cihaz | Google login, refresh rotation, create/read/update/delete ve export testleri gerçek cihazda geçer |
| 9 | 5 kişilik pilot | Pilot çıkış kriterlerinin tamamı karşılanır; kritik güvenlik olayı 0 |

## Gerekli test katmanları

- Birim: normalizasyon, tarih çözümleme, çelişki önceliği, silme tombstone, kullanıcı düzeltmesi.
- Entegrasyon: Android → Worker → D1 create/read/update/delete.
- Sözleşme: API sürümü, auth token, hata kodları, idempotency ve pagination.
- Davranış: hatırlanan bağlamın uyarı/tavsiye kararına etkisi.
- Güvenlik: kullanıcılar arası izolasyon, prompt injection, yetkisiz erişim, silme sonrası geri gelme.
- Operasyon: log redaction, rate limit, backup/restore, alarm ve rollback.
- Gerçek cihaz: Android process death, offline retry, saat dilimi, token yenileme.

## Sıralama ve karar kapıları

1. İlk önce eval baseline'ı ve deletion/update güvenilirliği.
2. Sonra Android staging E2E ve auth/refresh.
3. Ardından davranış ve abstention iyileştirmesi.
4. Sonra observability, backup/restore ve soak test.
5. En son beş kişilik pilot.

Embedding modeli seçimi, silme/gizlilik doğruluğundan önce gelmez. Bir modelin retrieval skoru yüksek olsa bile silme veya gizlilik kapısını geçemiyorsa reddedilir.
