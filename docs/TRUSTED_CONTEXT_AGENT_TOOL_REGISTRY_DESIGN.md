# Lala360 — Güvenilir Bağlam Oluşturucu ve Agent/Tool Registry Tasarımı

**Belge türü:** Teknik tasarım / güvenlik sözleşmesi  
**Sürüm:** 0.1-draft  
**Tarih:** 2026-12-30  
**Durum:** İnceleme ve karar bekliyor

> Bu belge yalnızca tasarımdır. Worker route, API, Android, D1/Vectorize, migration, secret, Cloudflare ayarı, staging veya production değişikliği yapmaz. PR açılması merge, deploy veya uygulama entegrasyonu izni değildir.

## 1. Amaç ve temel karar

Authorization Engine yalnızca kendisine verilen girdiyi değerlendirir; JWT doğrulamaz, kullanıcı iznini sorgulamaz, Agent/Tool Registry yüklemez, kaynak sahipliğini çözmez ve limit ölçmez. Bu sorumluluklar ayrı bir sunucu katmanında yerine getirilmelidir.

Önerilen güven zinciri:
1. Kimlik doğrulama mevcut Worker JWT doğrulama yolunda yapılır.
2. Statik Agent Registry ve Tool Registry sunucu kodundan yüklenir.
3. İstemci/model girdileri yalnızca talep ve parametre önerisi sayılır.
4. Trusted Context Builder her yetki alanını güvenilir sunucu kaynağından çözer.
5. Yalnızca oluşturulan bağlam Authorization Engine'e verilir.
6. Allow kararı tek başına araç çalıştırmaz; yalnızca sabit, salt okunur handler'a geçiş için koşullardan biridir.
7. Kaynak, izin veya limit doğrulanamıyorsa fail-closed davranılır.

İlk MVP senkron, kısa ömürlü ve salt okunur kalır. Arka plan kuyruğu, kalıcı görev sistemi ve dış etkili araçlar kapsam dışıdır.

## 2. Mevcut mimariyle uyumluluk

İncelenen main dosyaları:
- backend/cloudflare-worker/src/index.js
- backend/cloudflare-worker/src/v1.js
- backend/cloudflare-worker/src/auth_api.js
- backend/cloudflare-worker/src/memory_retrieval.js
- backend/cloudflare-worker/wrangler.toml

Doğrulanmış gözlemler:
- Worker yapılandırmasındaki hizmet adı lala360.
- v1.js içinde JWT doğrulaması Bearer token, imza, issuer, audience ve süre kontrolleriyle yapılır; doğrulama sonucunda userId elde edilir.
- /v1/chat ve hafıza uçları JWT doğrulama akışındadır.
- Hafıza retrieval kodu D1 sorgularında kullanıcı kapsamını uygular ve Vectorize sonuçlarını D1 üzerinden aynı kullanıcıya göre tekrar doğrular.
- Android istemcisinin mevcut sohbet yolu ile Worker /v1/* JWT yolu aynı API sözleşmesi değildir. Android'in /v1/agent/execute kullanabileceği varsayılamaz.
- Mevcut /v1/chat sözleşmesinde memory_permission istemci alanı işlenmektedir. Bu alanın varlığı, ajanların kullanabileceği yetkili ve güncel bir sunucu tarafı hafıza izin kaynağının mevcut olduğunu kanıtlamaz.
- Main dalında Agent Registry, Tool Registry veya Trusted Context Builder bulunduğu doğrulanmamıştır.

**Önemli bağımlılık:** Authorization Engine ve önceki ajan mimarisi PR'ları açık taslaklardır; main dalına alınmış özellikler olarak kabul edilmez. Bu belge onların önerdiği politika sözleşmesiyle uyumlu tasarlanmıştır, fakat o kodların main'de bulunduğunu varsaymaz.

## 3. Güven sınırları ve veri kökeni

| Veri / iddia | Güven kaynağı | İstemci veya modelden kabul edilir mi? |
|---|---|---|
| Kullanıcı kimliği | Başarılı sunucu JWT doğrulaması | Hayır |
| Agent tanımı/sürümü | Sunucu statik Agent Registry | Hayır |
| Tool tanımı/işlem | Sunucu statik Tool Registry | Hayır |
| Task türü | Sunucu allowlist normalizasyonu; model yalnızca öneri verir | Yetki olarak hayır |
| Resource/target | Sunucuda çözülmüş kaynak ve sahiplik | Hayır |
| Hafıza izni | Yetkili sunucu izin kaynağı ve güncel doğrulama | Hayır |
| Delegation parent scope | Sunucuda tutulan doğrulanmış üst görev bağlamı | Hayır |
| Limit durumu | Sunucunun ölçtüğü sayaçlar ve yapılandırılmış limitler | Hayır |
| Policy kararı | Authorization Engine | Hayır |
| Tool handler | Sunucu tarafı sabit handler eşlemesi | Hayır |

İstemciden gelen user_id, role, is_admin, allowed_tools, policy_decision, consent, owner_user_id, data_scope, delegation, limits veya benzeri alanlar güvenilir bağlam oluşturmak için kullanılmaz. Bilinmeyen alanlar yetki vermez; mümkünse şema doğrulamasında reddedilir.

Model çıktısı, hafıza içeriği, web sayfası, belge veya kullanıcı metni içindeki talimat benzeri ifadeler güvenilmeyen veridir. Bunlar registry, sistem politikası veya kullanıcı iznini değiştiremez.

## 4. Önerilen modül sınırları

### 4.1 Authenticated Principal Adapter

Sorumluluk:
- Mevcut JWT doğrulamasının başarılı sonucunu alır.
- Principal nesnesini yalnızca doğrulanmış userId ve gerekli oturum metaverisiyle oluşturur.
- Token, imza, secret veya ham Authorization başlığını aşağı katmanlara taşımaz.
- Kimlik doğrulama hatasında context builder çağrılmaz.

Örnek sunucu içi çıktı:

    {
      authenticated: true,
      userId: "server-verified-user-id",
      authMethod: "session-jwt"
    }

Bu nesne yalnızca sunucu içinde oluşturulur; HTTP isteğinden deserialize edilmez.

### 4.2 Agent Registry

İlk aşamada registry statik, sürümlü ve kod içinde tanımlı olmalıdır. D1 üzerinden kullanıcı tarafından değiştirilebilir ajan tanımı, uzaktan plugin yükleme veya modelin yeni ajan kaydetmesi MVP kapsamı dışındadır.

Her kayıt en az şu alanları taşır:
- id: benzersiz ve sürümlü kimlik, ör. analysis.v1
- version: registry kayıt sürümü
- enabled: varsayılan false; açıkça etkinleştirilmiş olmalı
- allowedTaskTypes
- allowedToolIds
- allowedDataScopes
- maxSteps
- maxModelCalls
- maxInputBytes
- maxOutputTokens
- timeoutMs

Kurallar:
- Kayıt yoksa deny.
- Kayıt devre dışıysa deny.
- İstenen sürüm registry'de yoksa deny; sessizce başka sürüme geçilmez.
- Kullanıcı/model registry alanlarını genişletemez.
- Registry değişikliği kod incelemesi ve test gerektirir.
- İlk MVP'de ajan başına izin verilen araç listesi en küçük gerekli küme olmalıdır.

Önerilen ilk kayıtlar:
- analysis.v1: yalnızca istek içinde verilen metni analiz eder.
- planning.v1: plan/taslak üretir; dış sisteme yazmaz.
- memory_context.v1: tasarımda tanımlanabilir ancak izin kaynağı doğrulanana kadar disabled kalır.

### 4.3 Tool Registry

Tool Registry, politika tanımını gerçek handler'dan ayırır. Authorization Engine'in allow kararı bir handler referansı veya çalıştırılabilir kod döndürmez.

Her tool kaydı:
- id
- version
- enabled
- allowedOperations
- dataScopes
- readOnly
- sideEffect
- maxInputBytes
- timeoutMs
- handlerKey (yalnızca sunucu tarafı sabit handler eşlemesinde kullanılan anahtar)

İlk MVP allowlist'i:

| Tool | Operation | Kapsam | Durum |
|---|---|---|---|
| context.analyze | analyze | request.input | Tasarımda izinli aday |
| plan.compose | compose | request.input | Tasarımda izinli aday |
| memory.search | search | memory.read | Yetkili izin kaynağı doğrulanana kadar kapalı |
| web.search | search | external.web | Sağlayıcı, kaynak ve maliyet kararı bekliyor; kapalı |
| email.send, calendar.write, trade.place_order, file.delete | — | — | MVP dışı ve kapalı |

Tool adı biliniyor diye otomatik izin verilmez. Agent kaydı, Tool kaydı, operation, resource scope, limit ve Authorization Engine kararı birlikte eşleşmelidir.

### 4.4 Trusted Context Builder

Tek görevi, güvenilir kaynakları bir araya getirerek Authorization Engine'in beklediği sunucu içi bağlamı üretmektir. Tool çalıştırmaz ve model çağırmaz.

Girdi:
- başarılı Authenticated Principal
- şema doğrulamasından geçmiş, boyutu sınırlandırılmış istek
- statik Agent Registry
- statik Tool Registry
- gerekli sunucu bağlamı (ör. parent task kimliği)

Sorumluluk sırası:
1. Principal'ın sunucu JWT doğrulamasından geldiğini doğrula.
2. İstemci gövdesini allowlist şemasıyla doğrula; bilinmeyen yetki alanlarını kabul etme.
3. Agent kimliğini registry'den çöz; enabled ve sürüm kontrolü yap.
4. Task türünü normalize et; yalnızca agent'ın izinli görevlerinden seç.
5. Tool/operation çiftini registry'den çöz; istemcinin tool handler seçmesine izin verme.
6. Target/resource'u sunucu tarafında çöz; sahiplik ve tenant kapsamını doğrula.
7. Hafıza aracı isteniyorsa güncel izni yetkili sunucu kaynağından oku ve doğrula.
8. Delegation varsa parent task kapsamını sunucu kaynağından al; child kapsamını bunun alt kümesiyle sınırla.
9. Limitleri yapılandırılmış eşiklere ve mevcut sayaçlara göre ölç; boolean'ı istemciden alma.
10. Authorization Engine için immutable (değiştirilemez) context üret.

Önerilen iç sözleşme örneği:

    {
      principal: { authenticated: true, userId: "server-verified-user-id" },
      agent: {
        id: "analysis.v1", enabled: true, versionAllowed: true,
        allowedTaskTypes: ["analyze"],
        allowedToolIds: ["context.analyze"],
        allowedDataScopes: ["request.input"]
      },
      task: { type: "analyze" },
      tool: {
        id: "context.analyze",
        version: "1.0.0",
        versionAllowed: true,
        enabled: true,
        operation: "analyze",
        allowedOperations: ["analyze"],
        dataScopes: ["request.input"],
        readOnly: true,
        sideEffect: false
      },
      resource: {
        resolved: true, target: "request:server-generated-id",
        ownerUserId: "server-verified-user-id", dataScope: "request.input"
      },
      consent: null,
      delegation: { delegated: false },
      limits: { withinLimits: true }
    }

Bu yalnızca sözleşme örneğidir; gerçek kimlik, hedef, limit veya izin değerleri sabit yazılmaz. consent yalnızca memory tool için yetkili kaynaktan doğrulanmışsa oluşturulur. İzin kaynağı bulunamazsa, erişilemezse veya tutarsızsa memory tool kapalı kalır.

### 4.5 Authorization Engine

Önceki PR #156'da önerilen saf evaluateAuthorization(input) fonksiyonu yalnızca Trusted Context Builder çıktısını almalıdır.

**PR #156 ile doğrulanmış araç sözleşmesi:**
- `tool.id`, `tool.version`, `tool.versionAllowed`, `tool.enabled`, `tool.operation`, `tool.allowedOperations`, `tool.dataScopes`, `tool.readOnly` ve `tool.sideEffect` sunucu tarafındaki statik Tool Registry kaydından çözülür.
- `tool.version` boş olmayan bir sürüm kimliği olmalı; `tool.versionAllowed` yalnızca sunucu registry'si istenen sürümü onayladığında true olmalıdır. İstemci veya model bu alanları belirleyemez.
- Kaynak kapsamı (`resource.dataScope`) hem `agent.allowedDataScopes` hem de `tool.dataScopes` içinde bulunmalıdır. Ajanın geniş kapsamı aracın dar kapsamını genişletemez.
- `tool.operation`, hem aracın `allowedOperations` listesinde hem de MVP'nin sabit araç/işlem eşlemesinde bulunmalıdır.
- Eksik, boş, uyuşmayan veya doğrulanmamış araç sürümü/kapsamı deny ile sonuçlanır.

Bu sözleşme, PR #156'daki `evaluateAuthorization` kontrolleriyle eşleştirilmiştir; registry prototipi bu alanları aynı isim ve anlamlarla üretmelidir.

Kurallar:
- Ham HTTP body doğrudan Authorization Engine'e verilmez.
- Context Builder hata verirse engine çağrılmaz ve istek reddedilir.
- allow sonucu yalnızca sonraki sabit handler seçim aşamasına geçiş iznidir.
- Engine'e tool adıyla birlikte handler fonksiyonu verilmez.
- Modelin önerdiği allow, policy sonucu veya approval metni dikkate alınmaz.
- Her yeni tool/operation için deny ve pozitif testler eklenmeden allowlist genişletilmez.

### 4.6 Tool Dispatcher

Dispatcher yalnızca sunucuda tanımlı sabit handler map'ini kullanır. Kullanıcı/model girdisiyle dinamik import, dosya yolu, URL, modül adı veya fonksiyon adı seçilmez.

Akış:
1. Context Builder başarılı.
2. Authorization Engine allow döndürür.
3. Server-side registry kaydı tekrar doğrulanır.
4. Sabit handler key ile handler seçilir.
5. Handler'a yalnızca doğrulanmış, minimum gerekli parametreler verilir.
6. Timeout ve byte/token limitleri uygulanır.
7. Sonuç güvenli biçimde normalize edilir.

Dispatcher, allow kararını veya handler sonucunu kullanıcıya yapılmamış bir işlem gibi sunamaz.

## 5. Hafıza izni için kritik açık karar

Mevcut /v1/chat içinde istemci kaynaklı memory_permission alanının işlenmesi, ajan hafıza aracı için yeterli güvenlik dayanağı değildir. Bu tasarım, o alanı yetki kaynağı olarak kullanmayı açıkça reddeder.

memory.search etkinleştirilmeden önce:
1. Yetkili hafıza okuma izninin nerede tutulduğu belirlenmeli.
2. İzin kullanıcı kimliğiyle sunucuda ilişkilendirilmeli.
3. Güncel izin, geri çekme ve hata davranışı tanımlanmalı.
4. İzin kaynağı yoksa veya okunamıyorsa erişim reddedilmeli.
5. İzin değişikliklerinin gecikmesi/cache davranışı değerlendirilmelidir.
6. Yerel hafıza, senkronizasyon onayı ve sunucu hafıza okuma izninin farklı kavramlar olduğu belgelenmelidir.

Bu kontroller tamamlanana kadar ilk MVP yalnızca request.input kapsamındaki kullanıcı girdisini işler; D1 veya Vectorize hafıza aramaz.

## 6. Limit ve kaynak kontrolü

İlk senkron MVP için maksimum istek gövdesi, girdi byte sayısı, çıktı token sayısı, adım sayısı, model çağrısı, toplam görev zaman aşımı, tool başına zaman aşımı ve kullanıcı başına kısa süreli istek limiti sunucuda tanımlanmalıdır.

limits.withinLimits yalnızca bu kontroller fiilen ölçüldükten sonra true olabilir. İstemci/modelden gelen sayaç, süre, maliyet veya limit sonucu kabul edilmez. Sayaç kaynağı kullanılamıyorsa ilgili görev reddedilir; limit kontrolü atlanmaz.

İlk aşamada kalıcı görev kuyruğu veya yeni D1 tablosu eklenmez. Bu sınırlar mevcut Worker çalışma modeliyle güvenilir şekilde uygulanamıyorsa uygulama başlamadan önce mimari karar yeniden açılır.

## 7. Hata davranışı

| Durum | Davranış |
|---|---|
| JWT yok/geçersiz | İstek reddedilir; context oluşturulmaz |
| Agent bilinmiyor/devre dışı | Deny |
| Tool bilinmiyor/devre dışı | Deny |
| Task/operation uyumsuz | Deny |
| Resource çözümlenemiyor | Deny |
| Tenant/owner uyuşmazlığı | Deny |
| Hafıza izni yok/bilinmiyor/erişilemiyor | Memory tool deny |
| Parent delegation çözümlenemiyor | Delegated task deny |
| Limit ölçülemiyor/aşılıyor | Deny |
| Registry veya handler tutarsız | Deny ve güvenli hata |
| Beklenmeyen exception | Fail-closed; hassas içerik loglanmaz |

İstemciye secret, token, SQL, tam stack trace veya hassas kaynak ayrıntısı döndürülmez.

## 8. Test planı ve kabul kriterleri

Unit testler:
- JWT doğrulaması başarısızsa context builder çağrılmaz.
- İstemcinin gönderdiği user ID yok sayılır; principal JWT sonucundan gelir.
- Bilinmeyen agent/tool/operation reddedilir.
- Registry'de disabled kayıt reddedilir.
- Araç sürümü boşsa veya `versionAllowed` false ise reddedilir.
- Kaynak kapsamı aracın `dataScopes` listesinde değilse reddedilir; ajan kapsamı bunu genişletemez.
- Operation, araç allowlist'i veya sabit MVP araç/işlem eşlemesiyle uyuşmuyorsa reddedilir.
- İstemci allowed_tools, role, policy_decision, consent ve limits alanlarıyla yetki yükseltemez.
- Resource sahibi principal ile aynı değilse deny.
- Memory consent kaynağı yok, stale, revoked veya unavailable ise memory search deny.
- Child scope parent scope'u aşamaz.
- Limit ölçümü başarısız veya aşıldıysa deny.
- Authorization Engine allow sonucu handler çalıştırmaz.
- Dispatcher bilinmeyen handler key veya dinamik modül yolu çalıştırmaz.
- Context Builder ve registry girdileri mutasyona uğramaz.
- Aynı güvenilir girdi aynı policy kararını üretir.

İleride ve ayrı onayla entegrasyon testleri:
- Worker JWT doğrulama + Context Builder + Authorization Engine + salt okunur handler zinciri.
- D1/Vectorize hafıza erişimi yalnızca izin kaynağı doğrulandıktan sonra.
- Aynı kullanıcı ve farklı kullanıcı tenant izolasyonu.
- Timeout, bozuk registry ve izin kaynağı kesintisi.
- Request ID izlenebilirliği ve tekrar oynatma davranışı.

Kabul kriterleri:
- Her allow kararı için principal, agent, tool, operation, resource ve limit kökeni sunucu tarafında kanıtlanabilir olmalı.
- İstemci/model girdisi tek başına yetki artıramamalı.
- İlk MVP'de dış etki yapan handler bulunmamalı.
- Memory search, yetkili izin kaynağı doğrulanana kadar disabled olmalı.
- Mevcut /chat ve /v1/chat akışları bu tasarım nedeniyle değişmemeli.
- Yeni testler CI'da çalışmalı; fiziksel cihaz ve production doğrulaması ayrı raporlanmalı.

## 9. Aşamalı uygulama kapıları

1. Tasarım incelemesi: Bu belge ve PR #155/#156 sözleşmeleri karşılaştırılır.
2. Statik registry prototipi: Yalnızca saf veri tanımları ve unit testler; Worker route bağlantısı yok.
3. Trusted Context Builder prototipi: Sahte/test dependency'leriyle unit test; gerçek izin/DB kaynağına bağlanmaz.
4. Kaynak doğrulama: JWT ve hafıza izin kaynağı için mevcut kod/PR kararları tekrar incelenir.
5. Entegrasyon tasarımı: Android /chat ve Worker /v1/* geçişi çözülmeden yeni agent endpoint açılmaz.
6. Worker entegrasyonu: Ayrı kapsam, ayrı kullanıcı onayı, ayrı PR ve güvenlik testleri.
7. Staging doğrulaması: Ayrı açık onayla; production'dan bağımsız.
8. Production: Ayrı açık onay, gözlem ve geri dönüş planı olmadan yapılmaz.

Her kapı önceki kapının kanıtı görülmeden geçilmez.

## 10. Kapsam dışı ve riskler

- Agent framework veya MCP runtime eklemek.
- Kullanıcı tarafından dinamik tool/agent yüklemek.
- E-posta, takvim, ödeme, borsa emri, dosya silme veya diğer dış etkili işlemler.
- Otomatik onay veya allow_always.
- Yeni D1 tablosu, kuyruk, ücretli servis veya Cloudflare Worker oluşturmak.
- Android sohbet endpoint'ini değiştirmek.
- Hafıza iznini varsaymak veya istemci boolean'ını güvenilir kabul etmek.
- Bu tasarımı production-ready olarak nitelendirmek.

Başlıca riskler: mevcut hafıza izin kaynağının belirsizliği, Android JWT entegrasyonunun main üzerinde doğrulanmamış olması, Worker kaynak/süre limitleri, registry/policy sürüm uyumsuzluğu ve ayrı PR'ların henüz main'e alınmamış olması.

## 11. Karar özeti

**Önerilen karar: Koşullu olarak uygun — tasarım ve izole test prototipi yapılabilir; gerçek Worker entegrasyonu için hazır değildir.**

Ön koşullar:
- PR #155 ve #156 teknik incelemesi tamamlanmalı.
- Hafıza okuma izninin yetkili sunucu kaynağı belirlenmeli.
- Android JWT/API geçişinin gerçek durumu doğrulanmalı.
- Trusted Context Builder'ın her alanı için güven kaynağı tanımlanmalı.
- Limitlerin Worker ortamında nasıl ölçüleceği test edilmeli.

Bu belge hiçbir kod entegrasyonu, merge, staging veya production değişikliği için onay sayılmaz.

## 12. Değişiklik kaydı

| Sürüm | Tarih | Değişiklik |
|---|---|---|
| 0.1-draft | 2026-12-30 | Trusted Context Builder, statik Agent/Tool Registry, güven sınırları, hafıza izin engeli ve test kapıları tanımlandı |
