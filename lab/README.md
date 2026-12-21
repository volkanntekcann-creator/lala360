# Lala360 Hafıza Laboratuvarı

Bu dizin, mevcut `backend/memory-lab` benchmark motorunu tamamlayan insan kontrollü program, davranış eval'i, deney günlüğü ve pilot kapılarını içerir.

```text
lab/
  program.md
  DENEY_GUNLUGU.md
  ROADMAP.md
  PRIVACY_ANDROID_CHECKLIST.md
  PILOT_EXIT_CRITERIA.md
  OPERATIONS_REQUIREMENTS.md
  eval/
    README.md
    cases.json
    validate_dataset.mjs
    score.mjs
    score.test.mjs
```

- `program.md`: hedefler, öncelikler, bütçe, yasaklar ve durdurma koşulları. İnsan tarafından yönetilir.
- `eval/`: sabit sentetik hakem kümesi ve deterministik puanlayıcı.
- `DENEY_GUNLUGU.md`: deney kanıtları ve tut/geri al kararı.
- `ROADMAP.md`: güvenilirlik geliştirme sırası.
- `PRIVACY_ANDROID_CHECKLIST.md`: ses özelliği için mühendislik/uyum kontrol listesi.
- `PILOT_EXIT_CRITERIA.md`: beş kişilik pilotun başlatma ve çıkış kapıları.
- `OPERATIONS_REQUIREMENTS.md`: gözlemlenebilirlik, hata izleme, backup/restore, rollback, sürüm uyumluluğu, rate limit ve test kapsamı.

Mevcut embedding/retrieval deneyleri `backend/memory-lab` içinde kalır. Bu dizin onların yerine geçmez; retrieval skorunu davranış, silme, gizlilik, gecikme ve maliyet ölçümleriyle tamamlar.

Eval girdi biçimi ve çalıştırma sözleşmesi için `eval/README.md` dosyasına bak.
