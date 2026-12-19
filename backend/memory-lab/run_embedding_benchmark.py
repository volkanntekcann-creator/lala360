#!/usr/bin/env python3
"""Dense retrieval benchmark with repeated query latency and process memory telemetry."""
from __future__ import annotations

import argparse
import json
import re
import statistics
import threading
import time
from pathlib import Path

import psutil
import sentence_transformers
import torch
from sentence_transformers import SentenceTransformer

ROOT = Path(__file__).resolve().parent
DATASET_PATH = ROOT / "dataset.tr.json"
RESULTS_DIR = ROOT / "results"


def slug(value: str) -> str:
    return re.sub(r"[^a-zA-Z0-9._-]+", "-", value).strip("-").lower()


def sync_device(device: str) -> None:
    if device == "cuda":
        torch.cuda.synchronize()


def percentile(values: list[float], fraction: float) -> float:
    ordered = sorted(values)
    if not ordered:
        return 0.0
    index = min(len(ordered) - 1, max(0, round((len(ordered) - 1) * fraction)))
    return ordered[index]


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--model", default="BILGEM-AI/Bilge-embedding-1B")
    parser.add_argument("--revision", default=None, help="Immutable Hugging Face commit SHA; required with --trust-remote-code.")
    parser.add_argument("--top-k", type=int, default=5)
    parser.add_argument("--device", default="auto", choices=["auto", "cuda", "cpu"])
    parser.add_argument("--batch-size", type=int, default=16)
    parser.add_argument("--latency-repeats", type=int, default=5, help="Measured encode_query repetitions per query.")
    parser.add_argument("--warmup-repeats", type=int, default=2, help="Unmeasured warm-up repetitions per query.")
    parser.add_argument("--trust-remote-code", action="store_true")
    args = parser.parse_args()

    if args.top_k < 1 or args.batch_size < 1 or args.latency_repeats < 1 or args.warmup_repeats < 0:
        parser.error("top-k, batch-size and latency-repeats must be positive; warmup-repeats cannot be negative")
    if args.trust_remote_code and not args.revision:
        parser.error("--revision (an immutable commit SHA) is required with --trust-remote-code")
    if args.model == "BILGEM-AI/Bilge-embedding-1B" and not args.trust_remote_code:
        parser.error("Bilge requires reviewed remote code and a pinned revision.")

    dataset = json.loads(DATASET_PATH.read_text(encoding="utf-8"))
    facts, cases = dataset["memory_facts"], dataset["retrieval_cases"]
    device = args.device
    if device == "auto":
        device = "cuda" if torch.cuda.is_available() else "cpu"
    if device == "cuda" and not torch.cuda.is_available():
        raise RuntimeError("CUDA requested but no CUDA GPU is available.")

    process = psutil.Process()
    rss_before_load = process.memory_info().rss
    peak_rss = [rss_before_load]
    stop_sampler = threading.Event()

    def sample_rss() -> None:
        while not stop_sampler.is_set():
            try:
                peak_rss[0] = max(peak_rss[0], process.memory_info().rss)
            except psutil.Error:
                pass
            stop_sampler.wait(0.05)

    sampler = threading.Thread(target=sample_rss, daemon=True)
    sampler.start()

    model_kwargs = {"trust_remote_code": args.trust_remote_code}
    if device == "cuda" and torch.cuda.is_bf16_supported():
        model_kwargs["dtype"] = torch.bfloat16
    if device == "cuda":
        torch.cuda.reset_peak_memory_stats()

    print(f"Loading {args.model} on {device} ...", flush=True)
    load_start = time.perf_counter()
    model = SentenceTransformer(args.model, revision=args.revision, device=device, model_kwargs=model_kwargs)
    sync_device(device)
    model_load_seconds = time.perf_counter() - load_start
    rss_after_load = process.memory_info().rss

    documents = [item["content"] for item in facts]
    doc_start = time.perf_counter()
    doc_vectors = model.encode_document(documents, batch_size=args.batch_size, convert_to_tensor=True,
        normalize_embeddings=True, show_progress_bar=True)
    sync_device(device)
    document_seconds = time.perf_counter() - doc_start
    rss_after_document_encoding = process.memory_info().rss

    query_latencies = []
    ranked_results = {}
    for case in cases:
        query = case["query"]
        for _ in range(args.warmup_repeats):
            _ = model.encode_query(query, convert_to_tensor=True, normalize_embeddings=True, show_progress_bar=False)
        sync_device(device)
        samples = []
        first_vector = None
        for repeat in range(args.latency_repeats):
            start = time.perf_counter()
            query_vector = model.encode_query(query, convert_to_tensor=True, normalize_embeddings=True, show_progress_bar=False)
            sync_device(device)
            samples.append((time.perf_counter() - start) * 1000)
            if first_vector is None:
                first_vector = query_vector
        query_latencies.extend(samples)
        scores = torch.matmul(doc_vectors, first_vector)
        top_indices = torch.topk(scores, k=min(args.top_k, len(facts))).indices.tolist()
        ranked_results[case["id"]] = [facts[index]["id"] for index in top_indices]

    stop_sampler.set()
    sampler.join()
    peak_rss[0] = max(peak_rss[0], process.memory_info().rss)

    RESULTS_DIR.mkdir(parents=True, exist_ok=True)
    model_slug = slug(args.model)
    results_path = RESULTS_DIR / f"{model_slug}.json"
    metadata_path = RESULTS_DIR / f"{model_slug}.metadata.json"
    results_path.write_text(json.dumps(ranked_results, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")

    metadata = {
        "model": args.model, "revision": args.revision, "dataset_version": dataset["version"],
        "retrieval_cases": len(cases), "memory_facts": len(facts), "top_k": args.top_k,
        "batch_size": args.batch_size, "latency_repeats_per_query": args.latency_repeats,
        "warmup_repeats_per_query": args.warmup_repeats, "device": device,
        "gpu_name": torch.cuda.get_device_name(0) if device == "cuda" else None,
        "torch_version": torch.__version__, "sentence_transformers_version": sentence_transformers.__version__,
        "embedding_dimension": int(doc_vectors.shape[-1]), "model_load_seconds": round(model_load_seconds, 4),
        "document_encoding_seconds": round(document_seconds, 4),
        "document_embeddings_per_second": round(len(documents) / document_seconds, 2) if document_seconds > 0 else None,
        "query_latency_ms": {
            "sample_count": len(query_latencies), "mean": round(statistics.mean(query_latencies), 2),
            "p50": round(statistics.median(query_latencies), 2), "p95": round(percentile(query_latencies, 0.95), 2),
            "max": round(max(query_latencies), 2),
        },
        "process_rss_mb": {
            "before_model_load": round(rss_before_load / (1024 ** 2), 2),
            "after_model_load": round(rss_after_load / (1024 ** 2), 2),
            "after_document_encoding": round(rss_after_document_encoding / (1024 ** 2), 2),
            "peak_sampled": round(peak_rss[0] / (1024 ** 2), 2),
            "peak_incremental_over_start": round((peak_rss[0] - rss_before_load) / (1024 ** 2), 2),
            "sampling_interval_ms": 50,
            "note": "Process RSS includes Python, libraries, model and tensors; it is not model-only memory."
        },
        "peak_cuda_memory_mb": round(torch.cuda.max_memory_allocated() / (1024 ** 2), 2) if device == "cuda" else None,
        "trust_remote_code": args.trust_remote_code,
        "note": "Inference timings exclude model download and evaluator runtime. GPU timings synchronize CUDA. Repeated latency is per-query encode_query; RSS is sampled process memory. Not production claims."
    }
    metadata_path.write_text(json.dumps(metadata, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(f"Rankings: {results_path}")
    print(f"Metadata: {metadata_path}")
    print("Next: node backend/memory-lab/evaluate.mjs --results " + f"{results_path} --k {args.top_k}")


if __name__ == "__main__":
    main()
