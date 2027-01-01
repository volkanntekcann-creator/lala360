# memoryStatus API sözleşmesi önerisi

- **Durum:** İncelemeye sunulan öneri; uygulanmış özellik veya onaylanmış sözleşme değildir.
- **Hazırlık tabanı:** main / b29cab67bea6dc2f7733fc1e8a0036aaf600378e.
- **Kapsam:** Yalnızca JWT doğrulamalı POST /v1/chat başarılı yanıtı. Legacy /chat, Android UI, Worker kodu, şema, migration ve canlı ortam kapsam dışıdır.
- **Onay kapısı:** Bu öneriyi incelemek veya dokümantasyon PR'ını merge etmek uygulama onayı değildir. Uygulama için ayrıca açık onay gerekir.

## 1. Önerilen en küçük sözleşme

Mevcut başarılı yanıt { data: { reply, memory_source }, request_id } biçimindedir. Yalnızca bir yeni alan eklenmesi önerilir: memory_status.

~~~json
{
  "data": {
    "reply": "Yanıt metni",
    "memory_source": "model",
    "memory_status": "active"
  },
  "request_id": "..."
}
~~~

Yeni alanın değerleri: active | disabled | unavailable.

**Yeni memory_used boolean'ı eklenmemelidir.** Mevcut memory_source alanı /v1 için şu anlamı korur:
- model: En az bir doğrulanmış hafıza notu gerçekten model girdisine eklendi.
- none: Hiçbir hafıza notu modele eklenmedi.

Böylece active + memory_source=model “izin açık ve not kullanıldı”; active + memory_source=none “izin açık ama bu yanıtta kullanılabilir/ilgili not bulunmadı” anlamına gelir. disabled ve unavailable durumlarında memory_source daima none olur. İkinci bir boolean veya ayrıntılı hata/kaynak alanları gereksizdir.

## 2. Durumların kesin anlamı

| Durum | Kesin anlam | memory_source |
|---|---|---|
| active | İstemci izni açık, sunucu izin kaydı geçerli biçimde açık ve hafıza okuma/arama yolu bu yanıt için kullanılabilir. İlgili not bulunması şart değildir. | Not gerçekten modele eklendiyse model; aksi hâlde none. |
| disabled | İstemci izni false/eksik/geçersizdir veya sunucu izin kaydı yoktur ya da enabled=0'dır. Güvenli varsayılan kapalıdır. | none |
| unavailable | İzin/okuma durumu güvenilir biçimde belirlenememiştir: D1 yok/erişilemiyor, izin okuması hata veriyor veya enabled değeri bozuk/geçersizdir. Hafıza güvenle kullanılamaz. | none |

Önerilen öncelik:

1. İstek memory_permission alanı tam olarak boolean true değilse disabled. İstemci kapalıyken sunucu tarafındaki ayrıntı kullanıcıya açıklanmaz.
2. İstemci izni true ise sunucu izni okunur. Kayıt yok veya enabled=0 ise disabled; enabled=1 ise devam edilir.
3. D1 yoksa, izin okuması hata verirse veya enabled 0/1 dışında bir değerse unavailable.
4. İki izin açık ve hafıza okuma yolu sağlıklıysa active.
5. Active iken ilgili not bulunmaması disabled değildir; memory_source=none ile ifade edilir.
6. En az bir doğrulanmış not model girdisine eklenmişse active + memory_source=model döner. Vektör araması hata verse bile D1'den doğrulanmış fallback not gerçekten kullanılmışsa bu durum active/model olabilir.

**Mevcut kod farkı:** v1.js içindeki handleChat D1 izin okuma hatasını serverConsentEnabled=false yapıyor; bozuk enabled değeri de === 1 kontrolünden geçmediği için disabled gibi ele alınıyor. Öneri, istemci izni açıkken bu iki durumu unavailable olarak ayırır. Bu mevcut davranış değil, uygulama sırasında gereken değişikliktir.

## 3. disabled kaynağı: tek ve tarafsız eşleme

Aşağıdakilerin hepsi disabled olarak gösterilmelidir:
- Kullanıcı uygulamada hafıza aktarımını kapattı.
- İstek memory_permission alanı false, eksik veya geçersiz.
- Sunucu izin kaydı yok veya enabled=0.

Ayrı disabled_reason veya kaynak enum'u önerilmez. Sunucu izin kaydının bulunmaması, kullanıcının uygulamada özellikle kapattığını kanıtlamaz; kullanıcıya “sen kapattın” demek yanlış yönlendirebilir. Tek ve tarafsız mesaj daha güvenlidir.

İstemci izni kapalıysa disabled önceliklidir; arka plandaki sunucu hatası kullanıcıya gösterilmez. İstemci açıkken sunucu izni okunamıyorsa unavailable gösterilir.

## 4. D1 hatası ve 503 yazma hatası

- **Sohbet okuma yolu:** İstemci izni açıkken D1 izin okuması hata verirse veya izin değeri bozuksa önerilen yanıt HTTP 200 + memory_status=unavailable + memory_source=none olur. Hafıza modele eklenmez; izin verilen user geçmişiyle sohbet sürer.
- **Hafıza POST/PUT:** L-05 kararı aynen kalır. Açıkça kapalı/eksik izin 403 MEMORY_CONSENT_REQUIRED; bozuk izin veya D1 izin okuma/yazma hatası 503 MEMORY_CONSENT_UNAVAILABLE ile reddedilir.
- **İki yol karıştırılmamalı:** Bir hafıza yazma isteğinin 503 dönmesi, tek başına sonraki sohbet yanıtının unavailable olmasını gerektirmez. Sohbet sırasında izin/okuma yolu sağlıklıysa active olabilir. D1 arızası sürüyorsa sohbet 200 ile hafızasız devam eder ve unavailable döner.
- **Mevcut hata boşluğu:** İstemci memory_ids gönderdiğinde D1 kayıt sorgusu handleChat içinde yakalanmadan hata verebilir. Uygulama aşamasında bu hata yakalanmalı, hafıza bağlamı atılmalı ve sohbetin 200 ile sürmesi sağlanmalıdır. Henüz uygulanmış/test edilmiş değildir.

## 5. /v1/chat ve legacy /chat kapsamı

- memory_status yalnızca JWT doğrulamalı POST /v1/chat başarılı yanıtının data nesnesine eklenir.
- Legacy POST /chat hafıza kullanmaz; mevcut yanıt biçimi ve memory_source=none davranışı korunur. Legacy yanıta memory_status eklenmez.
- Legacy yanıtta alan bulunmaması hata değildir. Eski Android istemci /chat kullanmaya devam eder; mevcut davranış değişmez.
- /v1 kullanan yeni Android sürümünde alan eksik veya bilinmeyen değerdeyse unknown / “durum bildirilemedi” kabul edilir; active veya disabled varsayılmaz.

## 6. Geriye uyumluluk kanıtı

Mevcut AuthenticatedGatewayClient.chat data.reply ve data.memory_source alanlarını okuyor. GoogleSessionClient.kt içindeki unwrapGatewayResponse data nesnesini alıyor; ek alanları reddeden tam-şema kontrolü görünmüyor. Bu olumlu bir kod incelemesi bulgusudur, eski APK davranışının tek başına kanıtı değildir.

Uygulama PR'ından önce ikisi de gerekir:
1. Kod incelemesi: unwrapGatewayResponse ve legacy parser'ların bilinmeyen alanları reddetmediği doğrulanır.
2. Otomatik regresyon testi: Yanıta memory_status eklendiğinde eski parser aynı reply ve memory_source değerlerini üretir. Yeni parser alan eksik/bilinmeyen enum değerinde unknown durumuna düşer.

Ardından Android unit testleri ve tam CI/APK derlemesi gerekir. Fiziksel cihaz uyumluluk testi mevcut kurulu uygulamayı silmeden/yeniden kurmadan yapılabilir; bu öneri cihaz testi yapılmış anlamına gelmez.

## 7. Kullanıcıya gösterilecek tek cümleler

Teknik HTTP kodu, D1, SQL, JWT veya MEMORY_CONSENT_UNAVAILABLE kullanıcıya gösterilmez.

| Durum | Kullanıcı mesajı |
|---|---|
| active + memory_source=model | “Bu yanıtta kayıtlı hafıza notların kullanıldı.” |
| active + memory_source=none | “Hafıza iznin açık; bu soruyla ilgili kullanılabilir bir kayıtlı not bulunmadı.” |
| disabled | “Hafıza izni etkin olmadığı için bu yanıtta kayıtlı notların kullanılmadı.” |
| unavailable | “Hafıza şu anda doğrulanamadığı için bu yanıtta kayıtlı notların kullanılmadı.” |
| Alan eksik/bilinmeyen değer | “Bu yanıt için hafıza durumu bildirilemedi.” |

Mesaj, yanıt balonuna bağlı tek satırlık durum göstergesi olabilir. memory_source mevcut yanıtın hafıza provenansını, memory_status ise izin ve hafıza kullanılabilirliğini belirtir.

## 8. Gizlilik

- Hafıza sayısı, içerik, başlık, ID, arama skoru, Vectorize sonucu, başka kullanıcı bilgisi veya D1 hata ayrıntısı dönülmez.
- request_id ve Cache-Control: no-store mevcut davranışını korur.
- include_trace verisi kullanıcıya dönük durum alanının yerine kullanılmaz; yeni alan trace'e hafıza içeriği/kimliği eklemez.
- Alan yalnızca oturum sahibi kullanıcının kendi sohbet yanıtında üretilir.

## 9. Uygulama PR'ı için sentetik testler ve kabul ölçütleri

1. İstemci izni false, eksik veya boolean dışı: disabled/none; hafıza modele eklenmez.
2. Sunucu izin kaydı yok veya enabled=0: disabled/none.
3. İstemci true + sunucu enabled=1 + not gerçekten modele eklendi: active/model.
4. İki izin açık, retrieval başarılı ama eşleşme yok: active/none.
5. İstemci true iken D1 izin okuması hatası: sohbet 200, unavailable/none, user-only geçmiş.
6. İstemci true iken bozuk enabled: sohbet 200, unavailable/none.
7. Seçilmiş memory_ids D1 sorgusu hata veriyor: hata yakalanır, sohbet 200, unavailable/none, user-only geçmiş.
8. Vector retrieval hatası ve doğrulanmış fallback yok: unavailable/none; sohbet sürer.
9. Retrieval yapılandırılmamış (ör. Vectorize/embedding yolu yok) ve doğrulanmış D1 fallback da yok: unavailable/none; sistem ilgili not bulunmadığını iddia etmez.
10. Vector retrieval hatası ama doğrulanmış D1 fallback modele eklendi: active/model.
11. Yazma uçları mevcut 403/503 sözleşmesini korur.
12. Legacy /chat yanıt biçimi değişmez, memory_status eklenmez ve hafıza kullanılmaz.
13. Yanıt hafıza içeriği/ID/sayı/kullanıcı kimliği sızdırmaz.
14. Eski parser yeni alanı yok sayar; yeni parser eksik/bilinmeyen değeri unknown kabul eder.

Kabul ölçütleri:
- Her başarılı /v1/chat yanıtında memory_status bulunur.
- memory_source=model yalnızca doğrulanmış not gerçekten modele eklendiyse döner.
- disabled/unavailable durumlarında hafıza modele eklenmez ve sohbet izin verilen kullanıcı geçmişiyle sürer.
- Hafıza okuma/izin arızası geçerli sohbeti 500/503'e düşürmez; sohbet 200 ile devam eder.
- Yazma 403/503 davranışı ve legacy sözleşmesi değişmez.
- Sentetik testler, Android unit testleri, CI ve Debug APK imza doğrulaması geçer. Gerçek D1 hata enjeksiyonu ayrıca staging onayı gerektirir.

## 10. Onay sınırı

Tercih: yalnızca yeni memory_status alanını /v1/chat başarılı yanıtına eklemek; mevcut memory_source model/none anlamını korumak. disabled_reason, hafıza sayısı veya arıza kodu alanları önerilmez.

Bu öneri kod değişikliği yetkisi vermez. Uygulama için ayrıca açık onay alınır; onay öncesinde Worker, Android, API, şema, migration, D1/Vectorize veya canlı ortam değiştirilmez.
