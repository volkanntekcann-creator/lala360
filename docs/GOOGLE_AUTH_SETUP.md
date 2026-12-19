# Google kimlik doğrulama ve Lala360 oturumu

Bu belge PR-E'nin uygulama sözleşmesini ve henüz yapılmamış kurulum adımlarını tanımlar.

## Akış

1. Android, `POST /v1/auth/challenge` çağrısıyla 5 dakika geçerli, tek kullanımlık nonce alır.
2. Android Credential Manager üzerinden Google ID Token ister ve nonce'u Google isteğine ekler.
3. Android, challenge kimliği ve Google ID Token'ı `POST /v1/auth/google` ile Worker'a yollar.
4. Worker Google JWKS anahtarıyla RS256 imzasını; issuer, audience, azp, subject, zaman ve nonce claim'lerini doğrular.
5. Worker, challenge'ın tek kullanımlık tüketimini D1 üzerinde koşullu günceller ve Lala360 oturumunu oluşturur.
6. Worker 10 dakika geçerli HS256 access token ve 30 gün geçerli rastgele refresh token döndürür.
7. Android iki token'ı ayrı bir Android Keystore AES-256/GCM anahtarıyla şifreleyerek saklar.
8. `POST /v1/auth/refresh` refresh token'ı döndürür. Önceki token tekrar kullanılırsa aynı ailedeki bütün refresh token'lar iptal edilir.
9. `POST /v1/auth/logout` ilgili oturum ailesini iptal eder.

Google ID Token yalnızca giriş isteğinde kullanılır; uygulama depolamasına yazılmaz. Refresh token'ın ham değeri D1'e yazılmaz, yalnız SHA-256 özeti tutulur.

## Worker yapılandırması

Aşağıdaki değerler dağıtım ortamında secret/variable olarak sağlanmalıdır; bu PR hiçbir değer oluşturmaz veya dağıtmaz.

- `GOOGLE_WEB_CLIENT_ID`: Google Cloud Console'da oluşturulmuş Web application OAuth Client ID.
- `LALA_SESSION_SECRET`: En az 32 byte entropili rastgele HMAC secret; Cloudflare Worker secret olarak saklanmalı.
- `LALA_SESSION_ISSUER`: `lala360`.
- `LALA_SESSION_AUDIENCE`: `lala360-api`.
- `DB`: Migration uygulanmış D1 binding.

## Android yapılandırması

Derleme sırasında `LALA360_GOOGLE_WEB_CLIENT_ID` Gradle property verilmelidir. Bu, Google Web application Client ID'dir; gizli anahtar değildir. Google Cloud Console'da ayrıca Android OAuth istemcisi, gerçek uygulama package name ve imza sertifikası SHA-1 ile yapılandırılmalıdır. CI debug imzası, kullanıcıya yayınlanacak release imzasının yerine geçmez.

Property verilmezse Google giriş düğmesi devre dışı kalır. Boş değerle derleme güvenli geliştirme varsayılanıdır.

## D1 migration

`backend/cloudflare-worker/migrations/0002_create_auth_sessions.sql` yalnızca migration taslağıdır. Önce staging D1 kaynağı ve migration çalıştırma onayı alınmalıdır. Bu PR migration'ı çalıştırmaz.

## Henüz doğrulanmayanlar

- Gerçek Google Cloud OAuth istemcisi ve gerçek Android imza parmak iziyle cihaz testi.
- Staging D1 üzerinde migration ve uçtan uca oturum testi.
- Refresh token eşzamanlı yenileme/replay davranışının gerçek D1 üzerinde entegrasyon testi.
- Eski `/chat` gateway token'ının kaldırılması; bu PR-B2 kapsamında değildir.
