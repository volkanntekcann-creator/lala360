# Hafıza Laboratuvarı — Deney Günlüğü

Bu günlük append-only tutulur. Ajan önceki kayıtları yeniden yazmaz; yeni deney için yeni bölüm ekler. Başarısız deneyler de kaydedilir. Skor üretilmediyse alan `Ölçülmedi` kalır.

## Deney kaydı şablonu

### EXP-YYYYMMDD-NNN — Kısa başlık

- Tarih / çalıştırma kimliği:
- Kod commit'i:
- Eval sürümü ve SHA-256:
- Hipotez:
- Değiştirilen tek ana değişken:
- Sabit tutulan koşullar:
- Bütçe: süre / model / donanım / tahmini maliyet sınırı
- Sonuç: genel skor / retrieval / davranış / güncelleme / abstention / güvenlik
- Silme sızıntısı:
- Gizlilik sızıntısı:
- Hallucination:
- Gecikme: p50 / p95
- Maliyet: toplam / vaka başı
- CI ve rapor bağlantıları:
- Karar: TUT / GERİ AL / GEÇERSİZ
- Gerekçe:
- PR:
- İnsan kararı:

---

## Başlangıç durumu

### EXP-BASELINE — İlk 40 vakalık davranış eval'i

- Tarih: Henüz çalıştırılmadı.
- Hipotez: Yok; bu bir baseline ölçümüdür.
- Eval: `lab/eval/cases.json` v1.
- Sonuç: Ölçülmedi.
- Karar: Baseline raporu gelene kadar hiçbir optimizasyon kabul edilmez.
- Not: Mevcut retrieval benchmark sonuçları bu davranış eval'inin baseline'ı yerine geçmez.
