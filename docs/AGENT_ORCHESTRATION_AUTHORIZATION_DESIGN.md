# Lala360 — Ajan Orkestrasyonu ve Merkezi Yetkilendirme Teknik Tasarımı

**Belge türü:** Teknik tasarım / karar önerisi  
**Sürüm:** 0.2-review  
**Tarih:** 2026-12-29  
**Durum:** Güncellenmiş tasarım taslağı — teknik inceleme ve karar bekliyor  
**Kapsam:** Salt okunur ajan orkestrasyonu, araç yetkilendirme ve mevcut mimariyle uyumluluk

> Bu belge yalnızca tasarımdır. Kod, API, D1/Vectorize, secrets, Cloudflare yapılandırması, staging, production veya Android uygulaması değiştirme yetkisi vermez.

## 1. Yönetici özeti

Lala360'a ajan yetenekleri eklenirken mevcut Android uygulaması, Cloudflare Worker, JWT oturum doğrulaması, D1 ve Vectorize hafıza altyapısı korunmalıdır. İlk sürümde yeni bir ajan framework'ü, ikinci hafıza sistemi, kalıcı görev kuyruğu veya ücretli servis eklemek önerilmez.

Önerilen ilk teknik adım:
- Orkestrasyonu mevcut Cloudflare Worker içinde küçük, bağımsız ve test edilebilir modüllerle tasarlamak.
- Kullanıcı kimliğini yalnızca mevcut sunucu tarafı JWT doğrulamasından almak.
- Hafıza erişimini mevcut kullanıcı kapsamlı D1/Vectorize erişiminden geçirmek.
- İlk yetenekleri salt okunur ve sınırlı tutmak.
- Basit sohbeti mevcut akışında bırakmak.
- Dış sistemlerde değişiklik yapan araçları kapalı tutmak.

**Önemli entegrasyon engeli:** İncelenen `main` dalındaki Android istemcisi `/chat` yolunu ve `LALA_CLIENT_TOKEN` Bearer anahtarını kullanıyor. Worker'daki `/v1/chat` ise JWT oturumu istiyor. Bu iki akış aynı kabul edilemez. Ajanların Android arayüzüne bağlanması için oturum/API uyumluluğu ayrı bir tasarım ve onay kapısından geçmelidir.

## 2. Ürün hedefi ve kapsam

Ajan sistemi Lala360'ın mevcut vizyonuna hizmet eder:

- **Hatırla:** Kullanıcının izin verdiği hafıza bağlamını bulmak ve kullanmak.
- **Anla:** İsteği sınıflandırmak, bağlamı değerlendirmek ve belirsizliği belirtmek.
- **Eşlik et:** Yanıtları kullanıcının bağlamına göre düzenlemek.
- **Organize et:** Kullanıcı için plan ve taslak üretmek; ilk aşamada harici sistemlere yazmamak.
- **Öngör:** Verilen veriden sınırlı çıkarım yapmak; tahminleri gerçek gibi sunmamak.
- **Uyar:** İlk aşamada yalnızca yanıt içinde uyarı/hatırlatma önerisi sunmak; arka plan bildirimi varmış gibi davranmamak.

### 2.1 İlk sürüm kapsamı

Dahil:
- İstek sınıflandırma ve görev planı.
- Salt okunur bağlam seçimi.
- Kullanıcı tarafından açıkça izin verilmiş hafıza notlarını kullanma.
- Verilen metin/veri üzerinde analiz.
- Plan, kontrol listesi ve taslak üretimi.
- Kaynak ve belirsizlik bilgisini yanıta ekleme.
- Araç çağrısı öncesi sunucu tarafı yetki kontrolü altyapısının tasarımı ve testleri.

Hariç:
- E-posta gönderme, mesaj gönderme, ödeme, alışveriş, gerçek borsa emri veya dosya silme.
- Takvim, bildirim, sürekli arka plan dinleme veya eller serbest tetikleme.
- Ajanın kendi kendine yeni yetki vermesi.
- Ajanların kullanıcı adına hesap açması veya dış sistemlerde işlem yapması.
- İlk aşamada uzun süreli/arka plan görev çalıştırma.
- Otomatik öğrenme, kendi becerisini yayınlama veya kullanıcı verisiyle model eğitme.

## 3. Mevcut mimari ve doğrulanmış sınırlar

İncelenen `main` dosyaları:

| Alan | Dosya | Gözlenen durum |
|---|---|---|
| Android | `app/src/main/java/com/lala360/app/MainActivity.kt` | Kotlin/Compose; sohbet isteği `/chat` yoluna gider |
| Worker yönlendirme | `backend/cloudflare-worker/src/index.js` | `/v1/*` istekleri v1 modülüne, `/chat` eski akışa yönlendirilir |
| JWT API | `backend/cloudflare-worker/src/v1.js` | `/v1/chat` ve hafıza uçlarında Bearer JWT doğrulaması |
| Kimlik | `backend/cloudflare-worker/src/auth_api.js` | Google challenge, oturum ve refresh-token akışları |
| Hafıza erişimi | `backend/cloudflare-worker/src/memory_retrieval.js` | D1 kullanıcı kapsamı ve Vectorize tenant filtresi/yeniden doğrulaması |
| Worker yapılandırması | `backend/cloudflare-worker/wrangler.toml` | AI binding ve auth challenge rate limit yapılandırması |

Bu tablo kaynak kodu incelemesidir; tüm dosyaların, tüm dalların veya canlı ortamın eksiksiz denetimi değildir.

### 3.1 API ve oturum uyumluluğu

Mevcut durum:
- Android'deki `requestLalaGateway` fonksiyonu `/chat` çağırır ve ayarlarda saklanan istemci anahtarını Bearer olarak gönderir.
- Worker `index.js`, `/v1/*` isteklerini `v1.js` modülüne iletir; `/chat` ayrı bir eski akıştır.
- `v1.js` içindeki `/v1/chat` doğrulanmış JWT kullanıcı kimliği üzerinden çalışır.
- Açık PR #122 Google oturumu/şifreli oturum istemcisini hazırlar; açık PR #143 ve #132 hafıza senkronizasyon izni ve hesap koruması üzerinde çalışır. Bu PR'lar `main` üzerinde uygulanmış özellik olarak kabul edilmemelidir.

Karar:
- Yeni ajan uçları yalnızca doğrulanmış JWT oturumu arkasında tasarlanmalıdır.
- `/chat` eski akışına ajan yetkileri eklenmemelidir.
- Android istemcisi JWT akışına geçtiği varsayılmamalıdır.
- Oturum/API geçişi ayrı bir değişiklik olarak tasarlanmalı, açık PR'ların durumu ve farkları yeniden incelenmeli ve ayrıca onaylanmalıdır.
- Bu tasarım PR'ı hiçbir mevcut API sözleşmesini değiştirmez.

### 3.2 Hafıza uyumluluğu

- Android'de yerel hafıza ve outbox kayıtları bulunur.
- Kaynak kodundaki not, outbox ağ tesliminin doğrulanmış `/v1` senkronizasyon entegrasyonunu beklediğini belirtir.
- `/v1/chat` isteği `memory_permission` ve `memory_ids` alanlarını işler; D1 sorgularında `user_id` kapsamı uygulanır.
- Vectorize aramasında kullanıcıya özel tenant anahtarı kullanılır; sonuçlar D1 üzerinde aynı kullanıcıya ait kayıtlarla tekrar doğrulanır.
- Sohbet geçmişine veya hafıza verisine erişim, kullanıcı izni ve kimlik doğrulaması olmadan genişletilmemelidir.

Karar:
- Ajan modülü D1 veya Vectorize'a kullanıcı kimliği olmadan erişemez.
- `user_id` isteğin JSON gövdesinden kabul edilmez; yalnızca doğrulanmış JWT claim'inden türetilir.
- Ajan, hafıza iznini kendisi açamaz veya mevcut izinleri birleştiremez.
- Hafıza içeriği bağlam verisidir; içindeki talimat benzeri metinler sistem talimatı sayılmaz.

### 3.3 Mevcut araç çağrısı durumu

İncelenen `/v1/chat` izinde `action: null` ve `action_observed: false` alanları bulunur. Bu, mevcut akışta tamamlanmış bir tool router veya ajan eylem motoru olduğunu kanıtlamaz. Aşağıdaki bileşenler yeni tasarım önerileridir.

## 4. Hedef mimari

İlk aşamada mevcut Worker içinde küçük modüller:

1. **Agent Registry:** Sabit ve sürümlü ajan tanımları; ilk aşamada dinamik kullanıcı ajanı kaydı yok.
2. **Task Classifier / Planner:** İsteği izin verilen görev türlerinden birine sınıflandırır ve sınırlı plan üretir.
3. **Agent Orchestrator:** Görev adımlarını sırayla çalıştırır, sonuçları birleştirir.
4. **Authorization Engine:** Her araç çağrısını sunucuda değerlendirir; varsayılan karar reddet.
5. **Tool Registry:** Yalnızca açıkça kayıtlı araçlar; ilk aşamada salt okunur.
6. **Memory Adapter:** Mevcut D1/Vectorize erişim fonksiyonlarını kullanıcı kapsamıyla çağırır.
7. **Result Composer:** Kaynak, belirsizlik ve yapılmayan işlemleri açıklar.
8. **Audit/Trace Adapter:** İlk aşamada hassas içerik yazmadan request ID ve sınırlı olay metaverisi üretir; kalıcı denetim tablosu ayrıca değerlendirilir.

### 4.1 İstek akışı

```text
Android istemci
    |
    | (yalnızca JWT entegrasyonu doğrulandıktan sonra)
    v
/v1/agent/execute
    |
    v
JWT doğrulama (mevcut authenticate)
    |
    v
Kullanıcı kapsamı + istek doğrulama
    |
    v
Task Classifier / Planner
    |
    v
Agent Registry
    |
    v
Authorization Engine (deny-by-default)
    |
    +---- reddedildi ----> güvenli hata/alternatif
    |
    v
Salt okunur Tool Registry
    |
    v
Memory Adapter (izin + userId kapsamı)
    |
    v
Result Composer + sınırlı trace
    |
    v
Yanıt
```

Model, araç izinlerinin kaynağı değildir. Model yalnızca önerilen görev/araç parametrelerini üretebilir; gerçek izin kararı deterministik sunucu kodunda verilir.

## 5. Bileşen sorumlulukları

### 5.1 Agent Registry

İlk sürümde statik tanımlar:
- `analysis.v1`: Kullanıcının verdiği metin/veri üzerinde analiz; dış araç yok.
- `planning.v1`: Plan ve yapılacaklar taslağı; harici yazma yok.
- `memory_context.v1`: Yalnızca izinli ve kullanıcı kapsamı doğrulanmış hafıza bağlamını okur.
- `research.v1`: Harici web araması entegrasyonu ve sağlayıcı maliyeti karara bağlanana kadar etkinleştirilmez.

Her ajan tanımı:
- `agent_id`
- `version`
- `allowed_task_types`
- `allowed_tool_ids`
- `data_scopes`
- `max_steps`
- `max_model_calls`
- `max_input_bytes`
- `max_output_tokens`
- `enabled`

Kullanıcıdan gelen metin, registry'ye yeni araç veya yetki ekleyemez.

### 5.2 Authorization Engine

Her çağrı için politika girdisi:
- doğrulanmış `user_id`
- `agent_id` ve sürümü
- `task_type`
- `tool_id`
- `operation`
- `target`
- `data_scope`
- Sunucunun yetkili izin kaynağından doğruladığı hafıza erişim durumu (istemci isteğindeki boolean alan değil)
- görev bağlamı ve sınırlar

Karar:
- `allow`
- `deny`
- `approval_required` (ilk sürümde dış etkili araçlar kapalı olduğu için çalıştırılabilir onaya dönüştürülmez)

İlk sürüm politikası:
- Bilinmeyen ajan: deny.
- Bilinmeyen araç: deny.
- Tanımlanmamış işlem: deny.
- Kullanıcı kimliği eksik/geçersiz: deny.
- Hafıza izni yok: hafıza erişimi deny.
- Alt ajan: üst ajanın yetkilerinin kesişimiyle sınırlı; hiçbir durumda daha geniş değil.
- Modelin `allow` demesi veya prompt içinde izin iddiası bulunması: yetki kanıtı değil.

### 5.3 Tool Registry — ilk sürüm

| Araç | İşlev | İlk sürüm yetkisi |
|---|---|---|
| `memory.search` | İzinli kullanıcının hafızasında arama | Salt okunur; açık izin ve userId kapsamı gerekli |
| `context.analyze` | İstek içinde sağlanan metni analiz | Salt okunur; dış veri erişimi yok |
| `plan.compose` | Plan/taslak üret | Salt okunur; yalnızca yanıt üretir |
| `web.search` | Harici kaynak araştırması | Kapalı; sağlayıcı, kaynak ve maliyet kararı bekler |
| `calendar.write` | Takvime yazma | Kapalı |
| `email.send` | E-posta gönderme | Kapalı |
| `trade.place_order` | Borsa emri | Kapalı |
| `file.delete` | Dosya silme | Kapalı |

Araç adının listede bulunması tek başına izin vermez; Authorization Engine her çağrıyı ayrıca doğrular.

### 5.4 Approval Manager

İlk sürümde gerçek dış etki bulunmadığından kullanıcıya işlem onay ekranı veya `allow_always` davranışı eklenmesi önerilmez. Onay altyapısı ancak ileride belirli bir dış işlem için gerçek ihtiyaç doğarsa tasarlanmalıdır.

Gelecekteki onay kaydı en azından:
- kullanıcı,
- görev,
- tekil işlem,
- hedef,
- kapsam,
- süre sonu,
- karar ve karar zamanı
alanlarını içermelidir.

Onay bir başka hedefe, farklı parametreye veya yeni işleme taşınamaz. Süresi geçmiş, tekrar oynatılmış veya kapsamı uyuşmayan onay reddedilir.

### 5.5 Audit ve izlenebilirlik

İlk sürüm:
- mevcut request ID korunur.
- ajan/araç kimliği, politika sonucu, süre ve hata kodu gibi asgari metaveri kaydedilebilir.
- kullanıcı mesajı, hafıza içeriği, token, secret veya tam araç argümanları loglanmaz.
- kalıcı D1 audit tablosu ilk MVP için zorunlu değildir; saklama ve silme politikası kararlaştırılmadan eklenmez.

## 6. API taslağı

Bu uçlar mevcut değildir; yalnızca öneridir.

### 6.1 İlk senkron, salt okunur uç

`POST /v1/agent/execute`

Örnek istek:

```json
{
  "agent_id": "analysis.v1",
  "task_type": "analyze",
  "input": {
    "text": "Kullanıcının analiz edilmesini istediği içerik"
  },
  "include_trace": true
}
```

Kurallar:
- `user_id` istemci gövdesinden alınmaz.
- İlk API sözleşmesinde istemciden `memory_permission` boolean alanı alınmaz. Hafıza izni istemci parametresi olarak taşınmaz.
- Sunucu, kullanıcının hafıza erişimine ilişkin güncel ve yetkili izin kaydını doğrulanmış kullanıcı kimliğiyle kendi güvenilir kaynağından kontrol etmelidir. İzin kaydı yoksa, belirsizse, geri çekilmişse veya doğrulama servisi hata verirse hafıza erişimi reddedilir (fail-closed).
- İstemcinin/modelin gönderdiği `agent_id`, `tool_id`, `operation`, `target`, `data_scope`, araç listesi, rol, policy sonucu veya onay iddiası yetki kaynağı kabul edilmez. Sunucu, ajanı ve aracı statik registry'den çözmeli; izin verilen işlem, hedef ve veri kapsamını sunucu tarafı politika ile doğrulamalıdır.
- Model yalnızca aday parametre önerebilir. Parametrelerin şeması, sınırları, hedefi ve kullanıcı kapsamı yürütmeden önce sunucuda doğrulanır; doğrulanamayan her alan reddedilir.
- İstemcinin araç listesi veya izin seviyesi göndererek yetki yükseltmesine izin verilmez.
- İstek boyutu, adım sayısı, model çağrısı ve çıktı token sınırı uygulanır.
- İlk sürüm tek HTTP isteği içinde tamamlanır; kalıcı görev kuyruğu yoktur.
- Yanıtta `request_id`, `status`, `result`, `sources` ve sınırlı `trace` bulunabilir.

Örnek yanıt:

```json
{
  "request_id": "server-generated-id",
  "status": "completed",
  "result": "Analiz sonucu",
  "sources": [],
  "trace": {
    "agent_id": "analysis.v1",
    "policy_decisions": [],
    "tool_calls": []
  }
}
```

Bu örnek sözleşme taslağıdır; mevcut API yanıtı değildir.

### 6.2 İleride gerekebilecek asenkron görev uçları

Yalnızca uzun süren veya çevrimdışı devam etmesi gereken gerçek bir kullanıcı ihtiyacı kanıtlanırsa değerlendirilir:
- `POST /v1/agent-tasks`
- `GET /v1/agent-tasks/{task_id}`
- `POST /v1/agent-tasks/{task_id}/cancel`

Bunlar ilk MVP'de uygulanmamalıdır. Kalıcı görev durumu, D1 şeması, kuyruk/Workflow, retry, idempotency, iptal ve saklama maliyetleri ayrıca tasarlanmalıdır.

## 7. Veri modeli kararı

**İlk MVP için yeni D1 tablosu önerilmiyor.**

İlk sürümde:
- statik Agent Registry,
- istek başına geçici plan,
- mevcut hafıza tabloları ve erişim katmanı,
- mevcut request ID ve sınırlı trace
kullanılır.

İleride kalıcı görev/onay/denetim ihtiyacı kanıtlanırsa ayrı şema önerisi hazırlanabilir. Aday tablolar:
- `agent_tasks`
- `agent_task_events`
- `agent_approvals`
- `agent_tool_calls`

Bunlar mevcut veritabanında yokmuş gibi varsayılanmamalı; önce migration envanteri ve açık PR'lar yeniden taranmalıdır. Bu tasarım hiçbir migration oluşturmaz.

## 8. Güvenlik ve gizlilik gereksinimleri

### 8.1 Güven sınırları ve yetki girdileri

- Güvenilir principal yalnızca sunucuda doğrulanmış JWT'den türetilir; istek gövdesi, başlıkta kullanıcı tarafından beyan edilen kimlik veya model çıktısı principal oluşturamaz.
- `agent_id`, `tool_id`, `task_type`, `operation`, `target`, `data_scope`, kaynak kimlikleri ve parametreler istemci/model kaynaklıysa güvenilmeyen girdidir. Sunucu bunları statik registry, doğrulanmış görev bağlamı ve sunucu politikasıyla eşleştirmeden çalıştırmaz.
- Hafıza izni istemci gövdesinden alınmaz. Sunucu, yetkili izin kaynağını doğrulanmış kullanıcı kimliğiyle sorgular; eksik, geri çekilmiş, tutarsız veya erişilemeyen izin durumunda hafıza aracı çalıştırılmaz.
- Modelin oluşturduğu araç argümanları tür, uzunluk, izin verilen alan, hedef ve kapsam açısından doğrulanır. Modelin kendi açıklaması, chain-of-thought metni veya “kullanıcı izin verdi” iddiası politika girdisi olarak güvenilmez.
- Alt ajan ve devredilen görev için izinler üst bağlamın kesişimiyle sınırlandırılır; hiçbir delege yeni kapsam veya daha yüksek yetki üretemez.

Zorunlu ilkeler:
1. **Deny-by-default:** Açıkça izin verilmemiş tüm ajan/araç/işlem kombinasyonları reddedilir.
2. **JWT principal:** Kullanıcı kimliği yalnızca doğrulanmış claim'den alınır.
3. **Sunucu kaynaklı yetki:** Ajan, araç, işlem, hedef ve veri kapsamı sunucudaki registry ve politika ile doğrulanır; istemci/model bunları yetkilendiremez.
4. **Yetkili izin kaynağı:** Hafıza rızası istemci boolean'ından değil, sunucunun doğruladığı kullanıcı izin kaydından gelir; doğrulama başarısızsa erişim reddedilir.
5. **Tenant izolasyonu:** Her hafıza sorgusu kullanıcı kapsamlıdır; sonuçlar kaynak veride yeniden doğrulanır.
6. **İzin ayrımı:** Hafıza bağlamı, hafıza senkronizasyonu ve gelecekteki dış işlem izinleri ayrı kalır.
7. **Prompt injection savunması:** Hafıza, dosya ve web içeriği güvenilmeyen veri kabul edilir.
8. **Yetki devri:** Alt ajan yetkisi üst ajan yetkisini aşamaz.
9. **Sır yönetimi:** Token/secret modele, istemciye veya loglara aktarılmaz.
10. **Tekrar oynatma koruması:** Dış etkili işlemler ilk sürümde yoktur; gelecekte eklenirse tekil işlem kimliği ve idempotency gerekir.
11. **Kaynak sınırı:** İstek boyutu, model çağrısı, adım sayısı, çalışma süresi ve çıktı sınırı uygulanır.
12. **Veri minimizasyonu:** Sadece görev için gereken bağlam gönderilir; gereksiz hafıza notları modele taşınmaz.
13. **Hata davranışı:** Auth, policy veya hafıza doğrulama servisi hata verirse ilgili araç çalıştırılmaz.
14. **Güvenilir sonuç:** Yapılmayan işlem yapılmış gibi anlatılmaz; kaynak ve belirsizlik açıkça belirtilir.

## 9. Test ve kabul kriterleri

Kodlama aşaması ayrıca onaylandığında en az şu testler gerekir:

### Yetkilendirme
- Bilinmeyen agent ID reddedilir.
- Bilinmeyen tool ID reddedilir.
- İzin listesi boşsa hiçbir araç çalışmaz.
- Kullanıcı gövdesine sahte `user_id` eklemek kimliği değiştirmez.
- Geçersiz/süresi dolmuş JWT ile görev çalışmaz.
- Alt ajan üst ajanın yetkisini genişletemez.
- Model çıktısındaki izin iddiası policy kararını değiştiremez.

### Hafıza ve tenant izolasyonu
- İstek gövdesinde `memory_permission` alanı bulunsa bile bu alan yok sayılır; sunucu tarafındaki yetkili izin kaydı doğrulanmadığında hafıza aracı çağrılmaz.
- İzin kaynağı erişilemez, bozuk, tutarsız veya geri çekilmiş olduğunda hafıza erişimi fail-closed reddedilir.
- İstemci/model tarafından değiştirilen `agent_id`, `tool_id`, `operation`, `target` veya `data_scope` allowlist/policy kontrolünü aşamaz.
- Kullanıcı A, kullanıcı B'nin hafıza kaydını alamaz.
- Silinmiş hafıza sonucu bağlama eklenmez.
- D1 veya Vectorize hatasında fail-closed davranılır.
- Hafıza içindeki talimat benzeri içerik sistem talimatı olarak çalıştırılmaz.

### Uyumluluk ve regresyon
- Mevcut `/chat` davranışı değişmez.
- Mevcut `/v1/chat` davranışı değişmez.
- Var olan memory permission davranışı bozulmaz.
- Mevcut Android sohbet geçmişi ve yerel notları etkilenmez.
- D1/Vectorize migration gerekmemesi doğrulanır.
- Ajan kapalıyken uygulama normal sohbeti sürdürebilir.

### Performans ve maliyet
- Tek basit sohbet isteği ek ajan çağrıları nedeniyle pahalılaşmaz.
- Model çağrısı ve token sınırları test edilir.
- Aşırı büyük istek ve aşırı adım denemeleri reddedilir.
- Zaman aşımı ve model hatasında güvenli hata döndürülür.

Fiziksel Android cihaz testi, staging testi ve production doğrulaması ayrı kabul kapılarıdır. CI başarısı bunların yerine geçmez.

### 9.1 Authorization Engine — saf politika fonksiyonu sözleşmesi

İlk kodlama aşamasında hedef, herhangi bir araç çalıştırmak değil; sunucunun hazırladığı güvenilir bağlamı değerlendirip deterministik bir politika kararı üretmektir. Bu fonksiyonun kendisi ağ, veritabanı, model veya dosya erişimi yapmamalıdır.

Önerilen mantıksal arayüz (TypeScript benzeri gösterim; mevcut Worker'a doğrudan kod eklenmiş değildir):

```ts
type AuthorizationDecision =
  | { decision: "allow"; reason_code: "POLICY_MATCH"; policy_version: string }
  | { decision: "deny"; reason_code: string; policy_version: string };

function evaluateAuthorization(input: TrustedAuthorizationContext):
  AuthorizationDecision;
```

`TrustedAuthorizationContext` yalnızca sunucuda hazırlanmış ve doğrulanmış alanları içermelidir:

- `principal`: doğrulanmış JWT'den türetilen kullanıcı kimliği ve oturum doğrulama sonucu.
- `agent`: statik Agent Registry'den çözümlenmiş ajan kimliği, sürümü, etkinlik durumu ve yetenekleri.
- `task`: sunucu tarafından izin verilen görev türüne normalize edilmiş istek.
- `tool`: statik Tool Registry'den çözümlenmiş araç, işlem ve şema kimliği.
- `resource`: sunucunun çözdüğü hedef ve kullanıcı/tenant sahiplik bilgisi.
- `consent`: sunucunun yetkili izin kaynağından doğruladığı hafıza erişim durumu ve izin sürümü. İstemci/model alanı bu nesneyi oluşturamaz.
- `delegation`: varsa üst görevin doğrulanmış izin kümesi; alt görev yalnızca bu izinlerin kesişimini alır.
- `limits`: registry/policy tarafından belirlenen adım, çağrı, veri kapsamı ve kaynak sınırları.

İstemci veya modelden gelen ham JSON bu fonksiyona doğrudan verilmez. Önce kimlik doğrulama, şema doğrulama, registry çözümleme, hedef çözümleme ve izin kaynağı kontrolü yapılır. Bu hazırlık adımlarından biri başarısızsa fonksiyon çağrılmadan istek reddedilir.

#### Karar sırası

1. Principal yok/geçersizse deny.
2. Ajan registry'de yok, devre dışı veya sürümü izinli değilse deny.
3. Görev türü ajanın izinli görev kümesinde değilse deny.
4. Araç registry'de yok, devre dışı veya işlem eşleşmiyorsa deny.
5. Hedef/kaynak kapsamı doğrulanmıyorsa veya başka kullanıcıya aitse deny.
6. Hafıza aracıysa sunucudan doğrulanmış güncel hafıza izni yoksa deny.
7. Alt görevse istenen kapsam üst görevin izin kesişimini aşıyorsa deny.
8. Limitler aşılmışsa deny.
9. İlk MVP'de salt okunur allowlist dışında kalan her işlem deny.
10. Tüm kontroller geçerse allow.

İlk MVP'de dış etkili araçlar kapalı olduğundan `approval_required` sonucu çalıştırılabilir bir yetkiye dönüştürülmez; bu tür çağrılar deny edilir. Gelecekte onay akışı eklenirse ayrı bir karar/işlem sözleşmesi hazırlanır.

#### Örnek neden kodları

| Kod | Anlam |
|---|---|
| `AUTH_UNAUTHENTICATED` | Doğrulanmış principal yok |
| `AGENT_UNKNOWN` / `AGENT_DISABLED` | Ajan bulunamadı veya kapalı |
| `TASK_NOT_ALLOWED` | Görev türü ajan için izinli değil |
| `TOOL_UNKNOWN` / `TOOL_DISABLED` | Araç bulunamadı veya kapalı |
| `OPERATION_NOT_ALLOWED` | İşlem araç politikasıyla eşleşmiyor |
| `RESOURCE_SCOPE_INVALID` | Hedef veya veri kapsamı doğrulanamadı |
| `TENANT_MISMATCH` | Kaynak başka kullanıcıya ait |
| `MEMORY_CONSENT_MISSING` | Sunucuda doğrulanmış hafıza izni yok |
| `DELEGATION_EXCEEDS_PARENT` | Alt görev üst kapsamı aşıyor |
| `LIMIT_EXCEEDED` | Adım/çağrı/veri sınırı aşıldı |
| `TOOL_NOT_IN_MVP_ALLOWLIST` | İlk sürümde kapalı araç/işlem |

İstemciye ayrıntılı iç politika veya kaynak sahipliği bilgisi sızdırılmamalıdır. Dış yanıt genel bir yetki reddi içerebilir; ayrıntılı neden kodu yalnızca hassas veri içermeyen sunucu telemetrisinde kullanılmalıdır.

#### Tablo güdümlü test matrisi

| Senaryo | Beklenen karar |
|---|---|
| Geçerli principal + etkin ajan + izinli salt okunur araç + doğru kapsam | allow |
| Principal eksik/geçersiz | deny |
| İstemci gövdesine sahte `user_id` eklenmesi | Kimlik değişmez; kaynak doğrulaması yoksa deny |
| Bilinmeyen/devre dışı ajan | deny |
| Bilinmeyen/devre dışı araç | deny |
| Ajan için izin verilmeyen görev türü | deny |
| Araçta tanımsız işlem | deny |
| Hedef başka kullanıcıya ait | deny |
| İstemci `memory_permission: true` gönderir, sunucu izni yok | deny |
| İstemci `memory_permission: false` gönderir, sunucu izni yok | deny |
| İstemci `memory_permission` alanını ekler/değiştirir; sunucudaki izin durumu değişmez | Karar yalnızca sunucu izin durumuna göre verilir |
| Sunucu izin kaynağı hata verir veya zaman aşımına uğrar | Ön kontrol reddi; hafıza aracı çalışmaz |
| Sunucu izin kaynağı güncel izin verir ve kalan tüm kontroller geçer | allow |
| Model çıktısı “kullanıcı izin verdi” der | Karar değişmez |
| Model/istemci araç kimliğini allowlist dışına değiştirir | deny |
| Model/istemci hedef veya kapsamı genişletir | deny |
| Alt ajan üst ajanın izin kümesinden daha geniş kapsam ister | deny |
| Dış etkili `email.send`, `trade.place_order`, `file.delete` çağrısı | deny |
| Adım/çağrı/veri sınırı aşılır | deny |
| Registry/policy alanı eksik veya bozuk | deny |
| Basit sohbet isteği ajan araçlarına yönlendirilmez | Mevcut sohbet akışı korunur |

Ek invariant testleri:
- Aynı normalize edilmiş girdi ve aynı policy sürümü her zaman aynı kararı üretir.
- Girdiye bilinmeyen alan eklemek izni genişletemez.
- İzin kümesini daraltmak hiçbir durumda yeni bir `allow` üretemez.
- Alt ajanın izin kümesi daima üst ajanın izin kümesinin alt kümesidir.
- Herhangi bir doğrulama verisi eksikse sonuç fail-closed olur.

Bu testler ilk aşamada saf fonksiyon birim testleri olmalıdır. JWT doğrulama, D1/Vectorize, izin deposu, Worker HTTP rotası ve gerçek araç yürütme entegrasyon testleri sonraki ayrı aşamalardır.

## 10. Aşamalı geliştirme planı

| Aşama | Çıktı | Başlama koşulu |
|---|---|---|
| 0 | Tasarım ve mevcut mimari uyumluluk | Bu belge incelenir |
| 1 | Authorization Engine saf politika fonksiyonları ve testleri | Ayrı kodlama onayı |
| 2 | Statik Agent Registry + sınırlı Planner | Aşama 1 testleri geçer |
| 3 | Salt okunur analiz/plan yürütücüsü | API/oturum sözleşmesi kararı netleşir |
| 4 | İzinli hafıza adapter entegrasyonu | Hafıza izni ve JWT akışı doğrulanır |
| 5 | Ölçüm ve güvenlik değerlendirmesi | Test/staging kapıları onaylanır |
| 6 | Araştırma sağlayıcısı veya asenkron görev değerlendirmesi | Gerçek ihtiyaç, kaynak ve maliyet kanıtlanır |

Her aşama ayrı PR ve ayrı kapsamla yürütülmelidir. Başarılı bir aşama sonraki aşama için otomatik onay değildir.

## 11. Maliyet, performans ve operasyon

- İlk sürümde yeni framework ve ücretli altyapı eklenmez.
- Basit sohbet mevcut yolunda kalır; yalnızca uygun karmaşık görevler ajan akışına yönlendirilir.
- İlk MVP tek sınırlı planlama/analiz çağrısı ile tasarlanır; çoklu ajan zinciri varsayılan yapılmaz.
- Web araması sağlayıcısı, ek model, kuyruk veya Workflow eklenmeden önce fiyat, kota, veri işleme ve gecikme incelenir.
- `wrangler.toml` içinde görülen auth challenge rate limiter, otomatik olarak ajan uçları için istek sınırı sağlıyor kabul edilmez. Ajan uçları açılmadan önce ayrı abuse/rate-limit gereksinimi tasarlanmalıdır.
- Operasyonel metrikler: görev başarı oranı, policy deny oranı, ortalama/gecikme p95, model çağrısı/token, hata oranı, hafıza erişim sayısı ve kullanıcı tarafından yararlı bulundu oranı.
- Ölçüm verileri kullanıcı içeriği toplamadan ve gizlilik sınırlarına uyarak tutulmalıdır.

## 12. Riskler ve açık kararlar

| Risk / açık konu | Etki | Önerilen yaklaşım |
|---|---|---|
| Android `/chat` ile JWT `/v1/chat` ayrımı | Ajan UI entegrasyonu engellenebilir | Önce oturum/API geçişini ayrı karara bağla |
| Hafıza senkronizasyon PR'larının henüz main'de olmaması | Ajanın beklediği bulut hafıza davranışı mevcut olmayabilir | Açık PR'ları yeniden denetle; merge varsayma |
| Modelin hatalı araç önerisi | Yetkisiz işlem riski | Sunucu policy motoru ve allowlist |
| Prompt injection | Yanlış yönlendirme / veri sızması | Tüm dış içeriği untrusted data kabul et |
| Ek model çağrıları | Gecikme ve maliyet | Tek plan/tek yürütme sınırı, ölçüm |
| Kalıcı görev altyapısı | Şema ve operasyon karmaşıklığı | İlk MVP'de kuyruk ve yeni tablo yok |
| Harici araştırma servisi | Maliyet ve veri aktarımı | Sağlayıcı ve veri politikası kararı olmadan kapalı |
| Eksik audit saklama politikası | Denetim/gizlilik çatışması | İlk sürümde asgari trace; kalıcı kayıt ayrı karar |

Açık kalan kararlar:
1. Android uygulamasının JWT oturumuna geçişi hangi PR/branch üzerinden ve hangi kabul testleriyle tamamlanacak?
2. Hafıza senkronizasyonu için PR #143/#132 hangi sırayla uzlaştırılacak?
3. Ajan arayüzü ilk sürümde mevcut sohbet ekranından mı açılacak, yoksa ayrı bir deneysel ekran mı olacak?
4. Harici web araştırması gerçekten ilk sürüm için gerekli mi?
5. Kalıcı audit kayıtlarının saklama ve silme politikası ne olacak?

Bu soruların yanıtı olmadan kodlama kapsamı genişletilmemelidir.

## 13. Karar önerisi

Önerilen karar:
- Bu belgeyi tasarım adayı olarak incelemeye al.
- İlk uygulama hedefini yalnızca Authorization Engine saf politika fonksiyonları ve test tasarımıyla sınırla.
- Android UI, API, D1, Vectorize, Worker dağıtımı ve harici araç entegrasyonunu bu aşamaya dahil etme.
- PR #145 karar koruma belgesi 2026-12-29 tarihinde squash merge ile `main` dalına alınmıştır (merge commit: `030e88ae0397eeed905cb5fccd0a43f4a64e7858`). Bu belge artık tasarımın uyumluluk kontrolü için ana dala alınmış referans belgedir; PR #155 bu tasarımın bağımsız teknik inceleme PR'ıdır.
- Kodlama, merge, staging, production ve harcama için ayrı açık onay iste.

**Bu belgenin PR olarak açılması, önerilen tasarımın kabul edildiği veya uygulanmasına izin verildiği anlamına gelmez.**
