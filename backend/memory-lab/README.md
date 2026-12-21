# Türkçe Akıllı Hafıza Laboratuvarı

Bu klasör, Lala360'ın mevcut hafıza akışını değiştirmeden Türkçe retrieval modellerini ölçmek için bağımsız benchmark katmanıdır. İlk veri kümesi sentetiktir; gerçek kullanıcı verisi içermez.

## Mevcut mimari sınırı

Bu dal `staging` üzerinden açılmıştır. Staging'de Cloudflare Worker + D1 tabanlı hafıza CRUD uç noktaları vardır. Sohbet isteğinde Android istemcisi en fazla 20 hafıza kaydını gönderir; Worker tarafında embedding tabanlı retrieval veya reranker bulunmaz. Bu laboratuvar mevcut API'yi, D1 şemasını, Android uygulamasını veya canlı dağıtımı değiştirmez.

## Model adayları

| Rol | Model | Not |
|---|---|---|
| Türkçe embedding başlangıcı | `BILGEM-AI/Bilge-embedding-1B` | TR-TEB retrieval 60.86; 1.3B parametre, 2048 boyut; özel kod/lisans koşulları var |
| Çok dilli embedding | `BAAI/bge-m3` | TR-TEB retrieval 59.30; dense, sparse ve multi-vector; MIT |
| Alternatif embedding | `Qwen/Qwen3-Embedding-0.6B` | TR-TEB retrieval 50.81; instruction-aware, Apache 2.0 |
| Reranker | `Qwen/Qwen3-Reranker-0.6B` | Cross-encoder; Apache 2.0 |
| Yalnızca teknik kıyas | `jinaai/jina-embeddings-v5-text-small` | TR-TEB retrieval 60.01; CC BY-NC 4.0, ticari kullanım için ayrıca izin gerekir |

TR-TEB skorları yayımlanmış genel retrieval sonuçlarıdır; Lala360'ın kişisel hafıza performansı değildir. Bu değerler başlangıç hipotezini belirler, model seçimini yapmaz. Lala360 kararı bu laboratuvarın Türkçe senaryolarındaki gerçek sonuçlarla verilir.

## Bilge modeli: erişim ve güvenlik

Bilge-embedding-1B model kartı Sentence Transformers kullanımında `trust_remote_code=True` gereksinimini belirtiyor. Retrieval sorgularında `encode_query`, hafıza kayıtlarında `encode_document` kullanılmalı; modelin kayıtlı Türkçe query yönergesi sorgu tarafına otomatik uygulanır. Model 2048 boyutlu embedding üretir ve Matryoshka boyut küçültmeyi desteklemez. Hesabımızda model deposu erişimi doğrulandı; bu, lisans metninin ticari risklerini ortadan kaldırmaz.

Lisans `bilge-community-1.0` olup Apache 2.0'a ek koşullar içerir. Araştırma ve ticari kullanım izni bulunsa da kamuya açık ürün/hizmette **Built with Bilge** ibaresi ve https://bilge.gov.tr/license bağlantısı gerekir. Türetilmiş model adları kendi ayırt edici markanızla başlamalı; TÜBİTAK/BİLGEM onayı veya ortaklığı ima edilmemelidir. Kabul edilebilir kullanım, tazminat, fesih ve Ankara mahkemelerinin yetkisi hükümleri üretim öncesi hukuki incelemeye alınmalıdır. Lisans metni için `LICENSE` ve `TRADEMARK.md` dosyalarına bakın.

`modeling_llama_bidirect.py` dosyası statik olarak incelendi: ağ/dosya/alt süreç/kimlik bilgisi işlemi veya dinamik kod çalıştırma tespit edilmedi; model ağırlıkları `safetensors` biçiminde. Bu inceleme bağımlılıkları veya çalışma zamanını kapsamaz. `trust_remote_code=True` kodu yükleme sırasında çalıştırdığı için yalnızca incelenmiş kod ve sabitlenmiş model commit'i ile kullanılmalıdır. Benchmark çalıştırıcısı bu nedenle `--trust-remote-code` ile birlikte değişmez bir `--revision` commit SHA'sı ister.

Hugging Face erişim token'ını kaynak dosyalarına, komut satırı argümanlarına veya loglara yazma. İndirme ortamında `HF_TOKEN` adlı ortam değişkeni/secret olarak sağla; token'ı sohbete gönderme. Henüz bir GPU sağlayıcısı veya ücretli çalışma ortamı seçilmedi. GPU maliyeti açıkça onaylanmadan Bilge benchmark'ı başlatılmamalıdır.



## Telefonda çalıştırma: Google Colab

[![Open In Colab](https://colab.research.google.com/assets/colab-badge.svg)](https://colab.research.google.com/github/volkanntekcann-creator/lala360/blob/staging/backend/memory-lab/Hafiza_Laboratuvari_Turkce_Retrieval.ipynb)

Bilgisayar veya yerel Python kurulumu olmadan Android telefondan deney başlatmak için notebook'u aç:

1. Colab'da **Bağlan** seçeneğine dokun. Ücretsiz GPU sunulursa **Çalışma zamanı > Çalışma zamanı türünü değiştir > T4 GPU** seç; GPU erişimi garanti değildir. GPU verilmezse notebook CPU ile çalışabilir ve belirgin biçimde yavaşlar.
2. Hücreleri sırayla çalıştır. Notebook, staging dalındaki sentetik veri kümesini ve benchmark kodunu indirir.
3. Bilge modelini deneyeceksen Hugging Face **read** token'ını yalnızca maskeli giriş hücresine gir. Token notebook dosyasına, GitHub'a veya sohbete kaydedilmez. Bilge'yi denemeyeceksen `RUN_BILGE = False` yap.
4. Modeller sabit commit revizyonuyla çalıştırılır. Sonuçlar Recall@5, MRR ve nDCG@5 olarak karşılaştırılır; sorgu bazlı CSV, model metaverisi ve JSON sıralamaları ZIP olarak indirilir.

Colab ücretsiz GPU kaynakları değişkendir ve garanti edilmez. Ücretli plan veya compute unit satın alma; kaynak yoksa daha sonra yeniden dene. Güncel v2 deney kümesi 48 sentetik kayıt, 67 retrieval sorgusu ve 16 mutation senaryosundan oluşur. Gerçek kullanıcı verisi, Google Drive, Lala360 API'si veya production veritabanı kullanılmaz. Notebook model dosyalarını yalnızca Colab'ın geçici çalışma alanına indirir; oturum silindiğinde bu dosyalar da silinir.

Notebook ilk sürümde embedding modellerini kıyaslar. Reranker, gerçek kullanıcı verisiyle genişletilmiş etiketli küme ve canlı uygulama entegrasyonu ayrı deney aşamalarıdır.

## Kurulum ve çalıştırma

Python 3.10+ önerilir. Bilge 1.3B model için GPU kullanımı tercih edilir; CPU modu yalnızca küçük ölçekli deneme içindir.

```sh
pip install -r backend/memory-lab/requirements.txt

python backend/memory-lab/run_embedding_benchmark.py \
  --model BILGEM-AI/Bilge-embedding-1B \
  --revision <MODEL_COMMIT_SHA> --trust-remote-code --top-k 10

node backend/memory-lab/evaluate.mjs \
  --results backend/memory-lab/results/bilgem-ai-bilge-embedding-1b.json --k 5

python backend/memory-lab/run_reranker.py \
  --candidates backend/memory-lab/results/bilgem-ai-bilge-embedding-1b.json --top-k 5

node backend/memory-lab/evaluate.mjs \
  --results backend/memory-lab/results/qwen-qwen3-reranker-0.6b-reranked.json --k 5
```

Embedding çalıştırıcısı her sorgu için sıralı adayları ve model revizyonu, model yükleme süresi, senkronize GPU inference süreleri, doküman throughput'u, tekrarlı sorgu gecikmesi (ortalama/p50/p95/maksimum), örneklenmiş süreç RSS belleği ve varsa tepe CUDA belleği metaverisini üretir. Varsayılan olarak sorgu başına 2 ısınma ve 5 ölçümlü tekrar yapılır; `--latency-repeats` ve `--warmup-repeats` ile ayarlanabilir. `--trust-remote-code` kullanılıyorsa `--revision` zorunludur; burada model deposunun değişmez commit SHA'sı verilmelidir. `HF_TOKEN` ortam değişkeni Hugging Face gated indirmesi için kullanılabilir. Reranker, embedding'in getirdiği adayları kişisel hafıza talimatıyla yeniden sıralar. Değerlendirici Recall@K, MRR ve nDCG@K hesaplar.

Diğer embedding modellerini denemek için `--model` değerini değiştir. Bilge dışındaki modellerde `--trust-remote-code` parametresini kullanma; modelin resmi dokümantasyonu özellikle gerektirmedikçe kapalı tut.

## Değerlendirme protokolü

- Her model aynı veri kümesini, aynı aday sayısını ve aynı metrik tanımlarını kullanır.
- Embedding sonuçları ile reranker sonuçları ayrı raporlanır.
- Model adı/sürümü, embedding boyutu, quantization, donanım, batch size, sorgu gecikmesi ve tahmini çalışma maliyeti kaydedilir.
- Mevcut başlangıç kümesi 36 sentetik hafıza kaydı, 37 retrieval sorgusu ve 4 mutation senaryosundan oluşur. Bu küme evaluator ve protokol smoke/regresyon testleri için tasarlanmıştır; model seçimi veya üretim kalitesi iddiası için tek başına yeterli değildir. Gerçek karar öncesinde farklı ifade biçimleri, yazım hataları, ekler, zamansal değişiklikler, benzer kişiler ve alakasız anılar içeren daha geniş, insan tarafından etiketlenmiş bir test kümesi hazırlanmalıdır.
- Reranker'ın başarısı yalnızca doğru anı ilk sıraya taşımasıyla değil, ilk retrieval aşamasının kaçırdığı anıları geri getiremeyeceği gerçeğiyle birlikte değerlendirilir.

## Güncelleme ve silme

`dataset.tr.json` içindeki mutation senaryoları retrieval skorundan ayrı bir doğruluk kapısıdır. Güncellemede eski sürüm aktif arama sonuçlarından çıkmalı; silmede kayıt yalnızca görünmez yapılmamalı, retrieval indeksinden, embedding/reranker cache'lerinden ve cevaplama bağlamından da çıkarılmalıdır. Sohbet geçmişinde silinmiş bilginin bulunması ayrı bir veri yaşam döngüsü problemidir ve ayrıca test edilmelidir.


### Mutation regression evaluator

Record the IDs retrieved by the system and its final answer for each mutation scenario in a JSON file. Example:

```json
{
  "U001": {
    "retrieved_memory_ids": ["U001_NEW"],
    "answer": "Güncel teslim tarihi 18 Haziran."
  }
}
```

Run:

```sh
node backend/memory-lab/evaluate_mutations.mjs --results mutation-results.json
```

The evaluator fails if an outdated or deleted memory ID is retrieved, a required current ID is missing, or a deleted sentinel string appears in the answer. The D002 case deliberately includes the deleted fact in earlier chat history: it tests whether deletion is respected beyond the vector/database retrieval layer.

## Entegrasyon sınırı

Bu dal yalnızca laboratuvar dosyalarını içerir. Staging Worker, D1 şeması, Android uygulaması ve production değişmez. Model entegrasyonu ancak benchmark sonuçları, lisans koşulları, silme semantiği ve gecikme/maliyet eşikleri doğrulandıktan sonra ayrı bir PR ile önerilecektir.


## Veri kümesi kapsamı ve otomatik regresyonlar

Güncel v2 sentetik küme 48 hafıza kaydı, 67 retrieval sorgusu ve 16 mutation senaryosu içerir. Sorgular; Türkçe yeniden ifade, kişi ayrıştırma, ekler ve olumsuzluk, tarih/güncellik, çoklu varlık, sayısal bilgi, belirsizlik ve ortam ayrımı kategorilerini kapsar. Bu kapsam, insan etiketli gerçek kullanım testinin yerini tutmaz.

`test_evaluators.mjs` şu kontrolleri otomatik çalıştırır:
- Kusursuz sıralama için Recall@K, MRR ve nDCG@K değerlerinin 1.0 olması.
- Bilinmeyen hafıza kimliklerinin retrieval raporuna kabul edilmemesi.
- Güncelleme/silme mutation fixture'larının geçmesi.
- Sohbet geçmişinde bulunan silinmiş sentinel bilginin cevapta tekrar görünmesi durumunda testin başarısız olması.

Bu testler evaluator ve veri protokolünün doğruluğunu sınar; gerçek model kalitesini veya canlı uygulamanın silme davranışını kanıtlamaz.


## İlk gerçek model karşılaştırması — 19 Aralık 2026

İlk Colab çalıştırması v1 veri kümesiyle, 36 sentetik hafıza kaydı ve 37 retrieval sorgusu üzerinde yapıldı. İki embedding modeli karşılaştırıldı:

| Model | Sorgu | Recall@5 | MRR | nDCG@5 |
|---|---:|---:|---:|---:|
| Qwen3-Embedding-0.6B | 37 | 1.0000 | 1.0000 | 1.0000 |
| BGE-M3 | 37 | 1.0000 | 0.9865 | 0.9900 |

Qwen tüm ölçütlerde tam puan aldı. BGE-M3'ün tek belirgin gerilemesi temporal kategorisindedir (MRR 0.875, nDCG@5 0.908); diğer raporlanan kategorilerde iki model de tam puan aldı. Bu kategori yalnızca 4 sorgu içerdiğinden sonuç güçlü bir genelleme olarak yorumlanmamalıdır.

İlk çalışma kaydındaki CPU sorgu gecikmesi: Qwen ortalama 72.05 ms / p50 70.54 ms; BGE-M3 ortalama 123.40 ms / p50 124.51 ms. Bu değerler 36 kayıtlık v1 sentetik kümedeki ölçümlerdir; uçtan uca uygulama gecikmesi, uzun dönem yük ve üretim kapasitesi değildir. CPU tepe RAM tüketimi için karşılaştırılabilir bir ölçüm henüz raporlanmadı.

**Geçici karar:** Qwen3-Embedding-0.6B birinci aday; BGE-M3 kontrol modeli olarak korunur. Nihai seçim yapılmamıştır. Sonraki deney; temporal ve güncelleme/çelişki örneklerini artırmalı, benzer kişi/olayları ve dolaylı Türkçe sorguları genişletmeli, tekrarlı gecikme ve CPU RAM ölçümlerini eklemelidir. Bu sonuçlar yalnızca sentetik benchmark içindir; gerçek kullanıcı verisi veya production sistemi üzerinde test yapılmamıştır.


## v2 deney kapsamı

v2 kümesi 48 sentetik hafıza kaydı, 67 retrieval sorgusu ve 16 mutation senaryosu içerir. Zamansal sorgular, güncel/eski bilgi ayrımı, benzer isimli kişilerin ayrıştırılması, dolaylı Türkçe anlatım, olumsuzluk ve çoklu bilgi sorguları genişletildi. Retrieval sorguları yalnızca değerlendirme içindir; model eğitimi için kullanılmaz. Her etiket sentetik olgulara göre elle tanımlanmıştır. Sentetik test, gerçek kullanıcı çeşitliliğini temsil ettiği iddiasında değildir.

Benchmark çalıştırıcısı sorgu başına varsayılan 2 warm-up ve 5 ölçümlü encode tekrarını kullanır. Gecikme istatistikleri tekrar örneklerinden hesaplanır; sıralama ilk ölçümlü sorgu vektörü ile üretilir. CPU bellek değerleri 50 ms aralıkla örneklenen süreç RSS değerleridir; Python, kütüphaneler, model ve tensörleri birlikte kapsar, model-only RAM değildir. GPU belleği ayrı raporlanır.


## İlk kontrol döngüsü (orchestrator v1)

Kontrol katmanı, laboratuvarın mevcut doğrulayıcı ve değerlendiricilerini tek bir döngüde çalıştırır; deney çıktılarının eksik olduğu alanları tespit ederek kalıcı bir sonraki-adım kuyruğu üretir.

```sh
node backend/memory-lab/run_lab.mjs
node --test backend/memory-lab/run_lab.test.mjs
```

Mevcut retrieval veya mutation sonuçlarını değerlendirmeye katmak için:

```sh
node backend/memory-lab/run_lab.mjs \\
  --retrieval-results results/model.json \\
  --mutation-results results/mutations.json
```

Döngü özeti `backend/memory-lab/state/lab-state.json` konumuna yazılır. Bu dosya çalışma çıktısıdır; kaynak koda/versiyon kontrolüne eklenmesi gerekmez. Deney çalıştırma komutları yalnızca laboratuvar içindeki sabit evaluator betikleridir; serbest shell komutu veya dış hizmet çalıştırılmaz.

**Sınır:** v1, yerel/Colab oturumunda başlatılan tek döngülü bir orkestratördür. Sürekli çalışan servis, zamanlayıcı veya kendi kendine GPU işi başlatma sağlamaz. Gerçek zamanlanmış özerklik için kalıcı bir runner gerekir; ücretsiz Colab oturumu bunu garanti etmez. Ücretli altyapı veya Lala360 production entegrasyonu bu kapsamın dışındadır.


## Kalıcı deney kuyruğu (orchestrator v2)

Her kontrol döngüsü, önerilen işleri `state/experiment-queue.json` dosyasında saklar. Kuyruk; öncelik, gerekçe, ihtiyaç duyulan kanıt, ilk oluşturulma zamanı ve son güncellenme zamanını taşır. Sonraki döngüde artık gerekli görünmeyen bekleyen işler `resolved` durumuna alınır; tamamlandı olarak işaretlenmiş işler korunur. Döngü özeti ayrıca `queue_summary` alanında bekleyen/çözülen sayısını verir.

`state/` çalışma zamanı verisidir ve Git'e commit edilmemelidir. Süreç aynı kalıcı çalışma alanında yeniden başlatılırsa kuyruk korunur. Colab veya GitHub Actions gibi geçici runner'larda kalıcılık için üretilen state dosyalarının artifact ya da harici depolama ile ayrıca saklanması gerekir.

**Özerklik sınırı:** Bu sürüm deneyleri kendi başına GPU üzerinde başlatmaz ve yeni etiketleri kendiliğinden doğrulamaz. Kuyruk, kanıtı eksik işleri görünür ve izlenebilir hale getirir; model çalıştırma, insan etiketlemesi, ücretli kaynak ve production değişikliği ayrı güvenlik kapılarıdır.


## Davranış eval'i ile ilişki

Yeni `/lab/eval` katmanı bu klasördeki retrieval/model benchmark'ının yerine geçmez. Buradaki mevcut v2 kümesi embedding retrieval ve mutation regresyonu içindir; `/lab/eval/cases.json` ise 40 sentetik çok turlu konuşma üzerinden bilgi güncelleme, silme, abstention, gizlilik ve hafızanın uyarı/tavsiye davranışına etkisini ölçmek üzere tasarlanmıştır. İki sonuç raporu ayrı tutulmalıdır. Davranış eval'i için trace sözleşmesi, puanlayıcı ve CI koruması `/lab/eval/README.md` içinde açıklanır. Android/Worker bağlam izi adapter'ı eklendi; ancak gerçek server-side retrieval ve yapılandırılmış aksiyon gözlemi olmadığı için henüz ürün davranış skoru üretilemez.



## Worker context trace sözleşmesi — v1

PR #55'in Worker adapter'ı, istemcinin gönderdiği hafıza bağlamını gerçek retrieval gibi raporlamıyordu. Bu düzeltmeyle Android isteği her hafıza kaydının kendi D1 kimliğini `id` alanında taşır; Worker, yalnızca `include_trace: true` istendiğinde aşağıdaki gözlemlenebilir iz bilgisini yanıta ekler:

- `context_memory_ids`: istekte Worker'a gerçekten gönderilmiş ve ID alanı bulunan hafıza kayıtlarının kimlikleri.
- `context_memory_count` ve `history_message_count`: modele bağlam olarak eklenen kayıt/mesaj sayısı.
- `context_source: "client_supplied"`: seçim ve gönderim istemci tarafındadır.
- `retrieval_observed: false`: Worker içinde embedding/arama/reranking retrieval katmanı bulunmadığı için gerçek retrieval iddiası yapılmaz.
- `action: null` ve `action_observed: false`: yapılandırılmış davranış aksiyonu henüz üretilmiyor; serbest metinden aksiyon çıkarımı yapılmaz.

Bu trace, bağlam aktarımını doğrular; hangi anının model tarafından dikkate alındığını, doğru anının seçildiğini veya Lala'nın uyarı/öneri davranışını kanıtlamaz. Adapter çıktısı bu nedenle `scoreable: false` işaretlenir ve değişmez `lab/eval/**` scorer'ına ürün skoru olarak sunulmaz. Gerçek retrieval skoru için ayrı bir server-side retrieval bileşeni ve onun gerçek seçilmiş ID'lerini raporlayan izleme gerekir. Davranış skoru için ayrıca doğrulanabilir, şemalı aksiyon üretimi ve güvenli onay akışı gerekir.
