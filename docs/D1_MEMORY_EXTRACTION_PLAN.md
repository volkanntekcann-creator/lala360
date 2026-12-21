# D1 Kalıcı Hafıza — Güvenli Bileşen Ayırma Planı

## Amaç

PR #13'teki Cloudflare Worker + D1 taslağını tek seferde ana dala taşımadan, her biri bağımsız incelenebilir ve test edilebilir küçük değişikliklere ayırmak. Mevcut Android uygulaması, yerel hafıza kayıtları ve production Worker korunur.

## Kaynak durumu

- Mimari yön: Cloudflare Worker + D1 (önceden onaylanmış).
- Kaynak PR: #13, açık ve main'e birleştirilmedi.
- PR #13 head: `fd22d874c297874d893e3f8aac488dc6c014099d`.
- PR #13 içindeki API, JWT issuer, staging konfigürasyonu, D1 migration ve Android istemci değişiklikleri tek bütün olarak kabul edilmeyecek.
- PR #13'ün CI sonucu tek başına canlı D1, staging issuer veya Android uçtan uca doğrulaması değildir.

## Sıralı ayırma

### A — Android yerel veri güvenliği (şema değişikliği yok)
- Hafıza formu, ağ isteği başarılı olmadan temizlenmemeli.
- Başarısız kayıt/silme durumunda kullanıcı girdisi ve yerel kayıt korunmalı.
- Yerel hafıza nesnelerine kalıcı istemci UUID'si eklenmesi, eski JSON kayıtlarıyla geriye uyumlu okunmalı.
- Bu aşama D1'e bağlanmaz ve mevcut hafıza verisini taşımaz.
- Test: eski JSON fixture okuma, yeni kimlik üretimi, serialize/deserialize round-trip, başarısız API çağrısında form/state korunumu.

### B — Idempotent D1 aktarımı (şema kapısı)
- İstemci tarafından üretilen sabit UUID, tekrar denemelerde aynı hafıza kimliği olarak kullanılmalı.
- Worker create işlemi aynı kullanıcı + aynı id için tekrar çağrıldığında ikinci kayıt üretmemeli; farklı kullanıcıların aynı ID alanı birbirine karışmamalı.
- Mevcut D1 tablosunun birincil anahtar ve kullanıcı sahipliği davranışı incelenmeli.
- Şema/migration gerekmiyorsa bunu testlerle kanıtla. Gerekirse migration önerisini ayrı sun ve açık kullanıcı onayı bekle.
- Test: aynı istek tekrarı, yanıt kaybı sonrası retry, iki kullanıcı aynı ID, içerik uyuşmazlığı, yetkisiz okuma/silme.

### C — Android güvenli token saklama
- Token'lar SharedPreferences içinde düz metin saklanmamalı.
- Android Keystore tabanlı koruma ve mevcut ayarların kayıpsız geçişi tasarlanmalı.
- Geri dönüş ve bozuk/erişilemeyen anahtar senaryosu test edilmeli.
- Bu değişiklik ayrı PR olmalı.

### D — Worker auth ve staging doğrulaması
- JWT issuer yalnız staging'de kalmalı; test kullanıcıları üretim koduna taşınmamalı.
- Issuer secret, rate limit, audience/issuer, TTL ve kullanıcı kimliği doğrulanmalı.
- Staging Worker/D1 provisioning ve deploy, kod PR'ından ayrı açık onay kapısıdır.
- Gerçek D1 CRUD, kullanıcı izolasyonu ve Android uçtan uca testleri başarılı olmadan üretim uygunluğu iddia edilmemeli.

## Değişmez güvenlik sınırları

- Production Worker, D1 ve mevcut kurulu uygulama değiştirilmez.
- Mevcut yerel hafıza verisi silinmez, sıfırlanmaz veya otomatik temizlenmez.
- Yeni D1 migration, tablo/indeks/kolon değişikliği ve veri taşıma için açık kullanıcı onayı gerekir.
- Staging kaynakları PR #13'ten topluca main'e taşınmaz.
- Her PR tek küçük kapsam taşır; PR merge öncesi tam dosya listesi ve test kanıtı sunulur, merge için ayrı onay beklenir.
- Test APK'sı kullanıcıya/başkalarına dağıtılmaz; yayın ayrıca onay gerektirir.

## İlk uygulama işi

A aşaması: Android yerel hafıza kimlik ve form/state güvenliği. Bu işte backend, Worker, D1, migration, secret, staging veya production değişikliği yapılmayacak.
