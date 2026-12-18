# Türkçe Akıllı Hafıza Laboratuvarı

Bu klasör, Lala360'ın mevcut hafıza akışını değiştirmeden Türkçe retrieval modellerini ölçmek için bağımsız benchmark başlangıcıdır. İlk temel veri kümesi sentetiktir; gerçek kullanıcı verisi içermez.

## Depo ve mimari bağlamı

Bu çalışma dalı `staging` üzerinden açılmıştır. Staging şu anda Cloudflare Worker + D1 ile kullanıcı bazlı hafıza CRUD uç noktalarına sahiptir. Chat isteği ise Android istemcisinden en fazla 20 hafıza kaydını doğrudan alır; Worker tarafında embedding tabanlı retrieval veya reranker yoktur. Bu laboratuvar, mevcut API'yi değiştirmeden retrieval değerlendirmesi yapar.

## İlk model adayları

| Rol | Aday | Gerekçe |
|---|---|---|
| Türkçe embedding başlangıcı | `BILGEM-AI/Bilge-embedding-1B` | Türkçe odaklı; TR-TEB retrieval görevinde güçlü yayımlanmış sonuç |
| Multilingual embedding | `BAAI/bge-m3` | Çok dilli, retrieval odaklı kıyas adayı |
| Embedding alternatifi | `Qwen/Qwen3-Embedding-0.6B` | Instruction-aware, 0.6B parametreli çok dilli kıyas modeli |\n| Hafif kıyas modeli | `jinaai/jina-embeddings-v5-text-small` | Teknik kıyas; CC BY-NC 4.0 nedeniyle ticari kullanım için uygun değil |
| Reranker | `Qwen/Qwen3-Reranker-0.6B` | Embedding sonrası adayları yeniden sıralamak için bağımsız cross-encoder |

Model kartlarının benchmark sonuçları yalnızca ön bilgi kabul edilir. Lala360 kararı bu veri kümesindeki gerçek ölçümlerle verilir.

## Bilge-embedding-1B için uygulama notları

- Hugging Face model kartına göre model 1.3B parametre ve 2048 boyutlu embedding üretir.
- Model özel modelleme kodu kullandığı için `trust_remote_code=True` gerektirir.
- Model erişimi Bilge Community License koşullarının kabulünü gerektirir.
- Model kartında BF16 için 4 GB minimum, 8 GB önerilen GPU belleği belirtilir.\n- Hugging Face model erişimi için Bilge Community License şartlarının kabul edilmesi gerekir; lisans ve marka/atıf koşulları ürünleştirmeden önce ayrıca incelenmelidir.
- Modelin instruction/prompt kullanımını, sorgu ve belge tarafında tutarlı uygulamak gerekir.
- 8192 token sınırı vardır; model kartı contrastive eğitimde 2048 token kullanıldığını belirtir.
- Hugging Face Inference Providers üzerinde hazır dağıtılmış bir endpoint bulunmayabilir. Bu nedenle ilk gerçek ölçüm için erişimi kabul edilmiş bir GPU çalışma ortamı gerekir.

## Ölçüm

`dataset.tr.json` içindeki her retrieval case için modelin sıralı `ranked_memory_ids` çıktısını üret. Ardından:

```sh
node backend/memory-lab/evaluate.mjs --results results.json --k 5
```

Beklenen sonuç dosyası:

```json
{
  "R001": ["M001", "M005", "M002"],
  "R002": ["M014", "M002", "M006"]
}
```

Embedding çalıştırıcısı modelin sıraladığı adayları üretir; reranker çalıştırıcısı aynı aday kümesini kişisel hafıza talimatıyla yeniden sıralar. Değerlendirici Recall@K, MRR ve nDCG@K hesaplar. Model, embedding boyutu, quantization, donanım, batch size, gecikme ve çalışma maliyetini ayrıca sonuç raporuna kaydet.

## Güncelleme ve silme

`mutation_scenarios` bölümü retrieval skorundan ayrı bir doğruluk kapısıdır. Güncellenen kayıtta eski sürüm sonuçlara girmemeli; silinen kaydın kimliği retrieval indeksinden ve cevaplama bağlamından çıkarılmalıdır. Soft-delete tek başına yeterli değildir: silinen metin embedding cache, reranker cache, sohbet bağlamı ve loglarda tekrar kullanılmamalıdır.

## Güvenlik ve entegrasyon sınırı

Bu dal yalnızca benchmark dosyalarını ekler. Staging Worker, D1 şeması, Android uygulaması veya canlı dağıtım değiştirilmez. Model entegrasyonu ancak benchmark sonuçları, lisans koşulları, veri silme semantiği ve gecikme/maliyet eşiği doğrulandıktan sonra ayrı bir PR ile yapılmalıdır.
