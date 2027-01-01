# `memoryStatus` API sözleşmesi önerisi

- **Durum:** İncelemeye sunulan öneri; onaylanmış sözleşme veya uygulanmış özellik değildir.
- **Hazırlık tabanı:** `main` / `b29cab67bea6dc2f7733fc1e8a0036aaf600378e`.
- **Kapsam:** Yalnızca JWT doğrulamalı `POST /v1/chat` başarılı yanıtı. Legacy `POST /chat`, hafıza API'leri, Android UI, Worker kodu, veritabanı ve canlı ortam kapsam dışıdır.
- **Onay kapısı:** Bu belgeyi incelemek/merge etmek uygulama onayı değildir. Kod/API/Android değişikliği için ayrıca açık onay gerekir.

## 1. Önerilen en küçük yanıt sözleşmesi

Mevcut `/v1/chat` başarılı yanıtı `{ data: { reply, memory_source }, request_id }` biçimindedir. `data` içine yalnızca bir yeni alan — `memory_status` — eklenmesi önerilir. Mevcut `memory_source` alanı notun gerçekten modele verilip verilmediğini belirtmeye devam eder:

```json
{
  "data": {
    "reply": "Yanıt metni",
    "memory_source": "model",
    "memory_status": "active",
   },
  "request_id": "..."
}
```

- `memory_status`: `active | disabled | unavailable`
- Alan adları API'nin mevcut snake_case biçimini izler. Android tarafındaki model adı `memoryStatus` olabilir.
- Mevcut `memory_source` alanının anlamı sabitlenir: `model), en az bir doğrulanmış notun model girdisine eklendiğini; `none), hiçbir notun eklenmediğini belirtir. `disabled` ve `unavailable` durumlarında `memory_source=none) olmalıdır; `memory_source=model) yalnızca `active` ile birlikte dönebilir.
- Hafıza sayısı, kayıt kimliği, başlık, içerik, arama skoru, eşleşme metni veya kullanıcı kimliği dönülmez.

**Neden yeni boolean yok?** `active` izin kapılarının açık ve hafıza okuma yolunun kullanılabilir olduğunu anlatır; ilgili notun modele eklenip eklenmediğini mevcut `memory_source` zaten ayırt eder. Bu alanın `model/none` anlamı /v1 sözleşmesinde açıkça korunursa yeni boolean gereksizdir.

## 2. Durumların kesin anlamı ve öncelik sırası

| `memory_status` | Kesin anlam | Mevcut `memory_source` |
|---|---|---|
| `active` | İstek düzeyindeki istemci izni açık, sunucu izin kaydı geçerli biçimde açık ve hafıza okuma yolu bu yanıt için kullanılabilir. İlgili bir not bulunmuş olması şart değildir. | En az bir doğrulanmış not model girdisine eklendiyse `model`; aksi hâlde `none`. |
| `disabled` | İstemci izni `false`/eksik/geçersizdir veya sunucu izin kaydı yoktur ya da `enabled=0`'dır. Güvenli varsayılan kapalıdır. | Daima `none`. |
| `unavailable` | İzin/okuma durumu güvenilir biçimde belirlenememiştir: D1 yok/erişilemiyor, izin okuması hata veriyor veya `enabled` beklenen 0/1 dışında bozuk bir değerdir. Hafıza güvenle kullanılamaz. | Daima `false`. |

Değerlendirme sırası:

1. İstek `memory_permission` alanı tam olarak boolean `true` değilse `disabled` döndürülür. İstemci kapalıyken sunucu tarafındaki ayrıntılı izin durumu kullanıcıya açıklanmaz.
2. İstemci izni `true` ise sunucu izni okunur. Kayıt yok veya `enabled=0` ise `disabled`; `enabled=1` ise devam edilir.
3. Sunucu izni okunamıyorsa, D1 yapılandırılmamışsa veya değer bozuksa `unavailable` döndürülür.
4. İki izin açık olsa bile hafıza arama/okuma yolu güvenilir biçimde tamamlanamazsa ve güvenle kullanılabilecek doğrulanmış bir not yoksa `unavailable` döndürülür.
5. İzin ve okuma yolu sağlıklıysa `active` döndürülür. İlgili not bulunmaması `disabled) değildir; `active + memory_source=none) olarak temsil edilir.
6. En az bir doğrulanmış not gerçekten model girdisine eklendiyse `active + memory_source=model` döndürülür. Örneğin vektör araması hata verse de D1'den doğrulanmış ve güvenle kullanılabilir istemci-seçimli notlar modele eklenmişse bu yanıt için `active/model` doğrudur.

**Önemli mevcut kod farkı:** `handleChat` şu anda D1 izin okuma hatasını `serverConsentEnabled=false` yaparak `disabled` gibi ele alıyor; bozuk `enabled` değeri de `=== 1` kontrolünden geçmediği için aynı şekilde kapalıya düşüyor. Bu öneride bunlar, istemci izni açıkken `unavailable` olarak ayrıştırılmalıdır. Bu, mevcut davranışın belgelendiği iddiası değil, önerilen sözleşmenin uygulanması için gereken davranış değişikliğidir.

## 3. `disabled` kaynağının kullanıcıya gösterimi

Aşağıdaki üç durum aynı API değerine eşlenir:

- Kullanıcı uygulamada hafıza aktarımını kapatmıştır.
- İstek `memory_permission` alanı kapalı, eksik veya geçersizdir.
- Sunucu izin kaydı yoktur veya `enabled=0)'dır.

Hepsi `disabled` olur. Ayrı `disabled_reason`, kaynak enum'u veya kullanıcıya “sen kapattın” diyen bir alan önerilmez. İstemci ve sunucu izinleri iki ayrı kapı olduğundan, yalnızca sunucuda izin kaydının bulunmaması kullanıcının uygulamada özellikle kapattığını kanıtlamaz. Tek ve tarafsız eşleme yanlış yönlendirme riskini azaltır.

İstemci izni kapalıysa durum önceliği `disabled)'dır; arka planda D1 hatası görülmüş olsa bile kullanıcıya altyapı arızası gösterilmez. İstemci açıkken sunucu izni okunamıyorsa `unavailable)'dır.

## 4. D1 hatası, bozuk izin ve 503 yazma hatası

- **Sohbet okuma yolu:** İstemci izni açıkken D1 izin okuması hata verirse veya izin değeri bozuksa önerilen sonuç `HTTP 200` sohbet yanıtı + `memory_status=unavailable` + `memory_source=none`'dir. Model girdisine hafıza notu eklenmez; izin verilen kullanıcı geçmişiyle sohbet devam eder.
- **Hafıza POST/PUT yazma yolu:** Mevcut L-05 kararı değişmez. Açıkça kapalı/eksik izin `403 MEMORY_CONSENT_REQUIRED`; bozuk izin veya D1 izin okuma/yazma hatası `503 MEMORY_CONSENT_UNAVAILABLE` ile reddedilir. Bunlar hafıza yazma isteğinin hata yanıtlarıdır; sohbet yanıtı değildir.
- **İki yol birbirine karıştırılmamalı:** Bir hafıza POST/PUT isteğinin 503 dönmesi tek başına sonraki sohbet yanıtının `unavailable` olmasını gerektirmez. Sohbet isteği sırasında izin/okuma yolu sağlıklıysa durum `active) olabilir; yalnızca o yanıtta hafıza kullanılamıyorsa `unavailable) olur. Tersine, D1 arızası sohbet sırasında da sürüyorsa sohbet 200 ile hafızasız devam eder ve `unavailable) döndürür.
- **Kodda kapatılması gereken hata boşluğu:** İstemci tarafından gönderilmiş `memory_ids` için D1 kayıt sorgusu şu anda `handleChat` içinde yakalanmadan hata verebilir. Uygulama aşamasında bu hata da yakalanmalı, hafıza bağlamı atılmalı ve sohbetin 200 ile devam etmesi sağlanmalıdır. Bu davranış henüz test edilmiş/uygulanmış değildir.

## 5. Kapsam: `/v1/chat` ve legacy `/chat`

- Yeni alanlar yalnızca JWT doğrulamalı `POST /v1/chat` başarılı yanıtının `data` nesnesine eklenir.
- Legacy `POST /chat` hafıza kullanmaz; mevcut yanıt biçimi ve `memory_source=none` davranışı korunur. Legacy yanıta `memory_status` eklenmez; çünkü orada durum “hafıza kapalı mı, kullanılamıyor mu?” değil, bu endpoint'in hafıza özelliği sunmamasıdır.
- Legacy istemcinin yanıtında alan bulunmaması hata değildir ve yeni bir durum gibi yorumlanmamalıdır. Eski Android istemci `/chat` kullanmaya devam eder; mevcut sohbet davranışı değişmez.
- Gelecekteki Android sürümü `/v1/chat` kullanırken alanı yalnızca bu endpoint'in başarılı yanıtında okur. Alan yoksa veya bilinmeyen değer gelirse güvenli geriye uyum davranışı `unknown`/“durum bildirilemedi” olmalı; bunu `active` veya `disabled` varsaymamalıdır.

## 6. Geriye uyumluluk kanıtı

Mevcut Android `AuthenticatedGatewayClient.chat`, `data.reply` ve `data.memory_source` alanlarını okuyor; JSON nesnesinde yalnızca bu iki alanın bulunmasını zorunlu kılan bir tam-şema kontrolü görünmüyor. Bu kod incelemesi, ilave alanın tek başına mevcut parser'ı kırmayacağına dair olumlu işarettir; **eski APK davranışının kanıtı değildir**.

Uygulama PR'ından önce iki kanıt birlikte istenmelidir:

1. **Kod incelemesi:** `unwrapGatewayResponse` ve eski/legacy parser'ların bilinmeyen alanları reddetmediği, zorunlu alanları aynı şekilde okuduğu doğrulanır.
2. **Otomatik regresyon testi:** Mevcut `reply` ve `memory_source` alanlarına ``memory_status` eklendiğinde eski parser'ın aynı yanıt metnini ve kaynak bilgisini ürettiği test edilir. Alan yokken ve bilinmeyen enum değeri varken yeni parser'ın güvenli `unknown` durumuna düştüğü de test edilir.

Bunlara ek olarak Android unit testleri ve tam CI/APK derlemesi gerekir. Fiziksel cihaz testi, eski kurulu uygulamayı silmeden/yeniden kurmadan ayrı bir güncelleme-uyumluluk kontrolü olarak yapılabilir; bu sözleşme önerisi cihaz testi yapılmış sayılmaz.

## 7. Kullanıcıya gösterilecek tek cümleler

Teknik HTTP kodu, D1, SQL, JWT, `MEMORY_CONSENT_UNAVAILABLE` veya sağlayıcı hata ayrıntıları kullanıcıya gösterilmez.

| Durum | Kullanıcıya gösterilecek tek cümle |
|---|---|
| `active` + `memory_source=model` | “Bu yanıtta kayıtlı hafıza notların kullanıldı.” |
| `active`  | “Hafıza iznin açık; bu soruyla ilgili kullanılabilir bir kayıtlı not bulunmadı.” |
| `disabled` | “Hafıza izni etkin olmadığı için bu yanıtta kayıtlı notların kullanılmadı.” |
| `unavailable` | “Hafıza şu anda doğrulanamadığı için bu yanıtta kayıtlı notların kullanılmadı.” |
| Alan eksik/bilinmeyen değer | “Bu yanıt için hafıza durumu bildirilemedi.” |

Mesajlar yanıt balonuna bağlı küçük bir durum satırı/badge olarak gösterilebilir. `memory_source` ile karıştırılmamalıdır: mevcut `memory_source` yanıt metninin hafıza kaynağı/provenans bilgisidir; `memory_status` izin ve hafıza kullanılabilirliği, `memory_source` ise bu yanıtta gerçek kullanım bilgisidir.

## 8. Gizlilik ve bilgi minimizasyonu

- Alanlar kullanıcıya yalnızca hafızanın izin/kullanım durumunu açıklar.
- Hafıza sayısı, içerik, başlık, ID, arama skoru, Vectorize sonucu, başka kullanıcıya ait bilgi veya D1 hata ayrıntısı dönülmez.
- `request_id` mevcut sözleşmedeki gibi kalır; kullanıcıya gösterilmesi gerekmez.
- Alanlar `Cache-Control: no-store` mevcut davranışını değiştirmez.
- `include_trace=true` içindeki mevcut izleme verileri kullanıcıya dönük durum alanı yerine kullanılamaz; yeni alanlar trace'e hafıza içeriği/kimliği eklememelidir.
- Alan yalnızca oturum sahibi kullanıcının kendi sohbet yanıtında üretilir; başka kullanıcı veya hesap durumunu sorgulayan bir endpoint oluşturulmaz.

## 9. Sentetik test matrisi ve kabul ölçütleri

Uygulama PR'ında en az şu testler istenir:

1. İstemci izni `false): `disabled/none`; model girdisinde hafıza yok.
2. İstemci izni eksik veya boolean dışı: `disabled/false); fail-closed.
3. Sunucu izin satırı yok: `disabled/false); varsayılan kapalı.
4. Sunucu `enabled=0): `disabled/none`.
5. İstemci izni açık, sunucu `enabled=1), ilgili kayıt başarıyla bulunup modele eklenmiş: `active/model`.
6. İki izin açık, retrieval başarıyla tamamlanmış ama ilgili not bulunamamış: `active/none`.
7. İstemci izni açıkken D1 izin okuması hata veriyor: sohbet `200), `unavailable/false), user-only geçmiş; model girdisinde hafıza yok.
8. İstemci izni açıkken sunucu `enabled` değeri bozuk: sohbet `200), `unavailable/false), hafıza yok.
9. D1 seçili hafıza sorgusu hata veriyor: uygulama PR'ında hata yakalanır; sohbet `200), `unavailable/false), user-only geçmiş.
10. Vector retrieval hata veriyor ve doğrulanmış fallback not yok: `unavailable/false); sohbet devam eder.
11. Vector retrieval hata veriyor ancak D1'den doğrulanmış fallback not modele ekleniyor: `active/true).
12. Hafıza POST/PUT izni kapalı/eksik: mevcut `403 MEMORY_CONSENT_REQUIRED) sözleşmesi değişmez.
13. Hafıza POST/PUT bozuk izin/D1 hatası: mevcut `503 MEMORY_CONSENT_UNAVAILABLE) sözleşmesi değişmez.
14. Legacy `/chat`: mevcut yanıt biçimi korunur; yeni alan eklenmez; hafıza kullanılmaz.
15. Yanıt JSON'unda hafıza içeriği, ID, sayı veya kullanıcı kimliği bulunmadığı doğrulanır.
16. Eski parser yeni alanları yok sayar; yeni parser alan eksik/bilinmeyen enum'u `unknown) kabul eder.

**Kabul ölçütleri:**

- Her başarılı `/v1/chat` yanıtında iki alan da bulunur ve yukarıdaki invariant'lara uyar.
- `memory_source=model` yalnızca modele gerçekten eklenmiş doğrulanmış not varsa döner.
- `disabled) ve `unavailable) durumlarında modele hafıza notu eklenmez; izin verilen kullanıcı geçmişiyle sohbet sürer.
- Hafıza okuma/izin altyapısı arızası, geçerli sohbet isteğini gereksiz yere 500/503'e düşürmez; sohbet 200 ile devam eder.
- Yazma endpoint'inin mevcut 403/503 sözleşmesi değişmez.
- Legacy sözleşmesi ve eski Android davranışı kırılmaz.
- Sentetik testler, Android unit testleri, CI ve Debug APK imza doğrulaması geçer. Gerçek D1 hata enjeksiyonu ayrıca staging onayı ve gerçek ortam testi gerektirir.

## 10. Açık kararlar ve uygulama sınırı

Bu önerideki tercih: **`memory_status` tek yeni alanı, yalnızca `/v1/chat` başarılı yanıtına eklemek.** Daha ayrıntılı `disabled_reason`, hafıza sayısı veya arıza kodu alanları önerilmez.

İnceleme sırasında bu eşleme veya mesajlar değiştirilirse karar kaydına işlenmelidir. Onay verilse bile bu belge tek başına kod değişikliği yetkisi vermez. Uygulama için ayrıca açık onay alınır; onay öncesinde Worker, Android, API, şema, migration, D1/Vectorize veya canlı ortam değiştirilmez.
