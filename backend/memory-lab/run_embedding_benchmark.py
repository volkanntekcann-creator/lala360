#!/usr/bin/env python3
"""Run a dense-retrieval benchmark over the Turkish Lala360 memory dataset.

Install: pip install -r backend/memory-lab/requirements.txt
Example (use an immutable Hugging Face commit SHA for --revision):
  python backend/memory-lab/run_embedding_benchmark.py \
    --model BILGEM-AI/Bilge-embedding-1B --revision <commit-sha> \
    --trust-remote-code --top-k 5

The script writes:
  results/<model-slug>.json          (compatible with evaluate.mjs)
  results/<model-slug>.metadata.json (model, revision, latency and runtime details)
"""
from __future__ import annotations

import argparse
import json
import re
import statistics
import time
from pathlib import Path

import sentence_transformers
import torch
from sentence_transformers import SentenceTransformer

ROOT = Path(__file__).resolve().parent
DATASET_PATH = ROOT / "dataset.tr.json"
RESULTS_DIR = ROOT / "results"


def slug(value: str) -> str:
    return re.sub(r"[^a-zA-Z0-9._-]+", "-", value).strip("-").lower()


def sync_device(device: str) -> None:
    """Wait for queued accelerator work before recording elapsed time."""
    if device == "cuda":
        torch.cuda.synchronize()


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--model", default="BILGEM-AI/Bilge-embedding-1B")
    parser.add_argument("--revision", default=None,
                        help="Immutable Hugging Face commit SHA; required with --trust-remote-code.")
    parser.add_argument("--top-k", type=int, default=5)
    parser.add_argument("--device", default="auto", choices=["auto", "cuda", "cpu"])
    parser.add_argument("--batch-size", type=int, default=16)
    parser.add_argument("--trust-remote-code", action="store_true",
                        help="Executes reviewed repository code; requires an immutable --revision.")
    args = parser.parse_args()

    if args.top_k < 1 or args.batch_size < 1:
        parser.error("--top-k and --batch-size must be positive")
    if args.trust_remote_code and not args.revision:
        parser.error("--revision (an immutable commit SHA) is required with --trust-remote-code")
    if args.model == "BILGEM-AI/Bilge-embedding-1B" and not args.trust_remote_code:
        parser.error(
            "The SentenceTransformers Bilge path requires reviewed remote code; "
            "pass --trust-remote-code and an immutable --revision."
        )

    dataset = json.loads(DATASET_PATH.read_text(encoding="utf-8"))
    facts = dataset["memory_facts"]
    cases = dataset["retrieval_cases"]
    device = args.device
    if device == "auto":
        device = "cuda" if torch.cuda.is_available() else "cpu"
    if device == "cuda" and not torch.cuda.is_available():
        raise RuntimeError("CUDA requested but no CUDA GPU is available.")

    model_kwargs = {"trust_remote_code": args.trust_remote_code}
    if device == "cuda" and torch.cuda.is_bf16_supported():
        model_kwargs["dtype"] = torch.bfloat16

    if device == "cuda":
        torch.cuda.reset_peak_memory_stats()

    print(f"Loading {args.model} on {device} ...", flush=True)
    load_start = time.perf_counter()
    model = SentenceTransformer(
        args.model,
        revision=args.revision,
        device=device,
        model_kwargs=model_kwargs,
    )
    sync_device(device)
    model_load_seconds = time.perf_counter() - load_start

    documents = [item["content"] for item in facts]
    queries = [item["query"] for item in cases]

    # Use task-aware methods so model-defined query/document prompts are respected.
    doc_start = time.perf_counter()
    doc_vectors = model.encode_document(
        documents,
        batch_size=args.batch_size,
        convert_to_tensor=True,
        normalize_embeddings=True,
        show_progress_bar=True,
    )
    sync_device(device)
    document_seconds = time.perf_counter() - doc_start

    query_latencies = []
    ranked_results = {}
    for case, query in zip(cases, queries):
        start = time.perf_counter()
        query_vector = model.encode_query(
            query,
            convert_to_tensor=True,
            normalize_embeddings=True,
            show_progress_bar=False,
        )
        sync_device(device)
        query_latencies.append((time.perf_counter() - start) * 1000)
        scores = torch.matmul(doc_vectors, query_vector)
        top_indices = torch.topk(scores, k=min(args.top_k, len(facts))).indices.tolist()
        ranked_results[case["id"]] = [facts[index]["id"] for index in top_indices]

    RESULTS_DIR.mkdir(parents=True, exist_ok=True)
    model_slug = slug(args.model)
    results_path = RESULTS_DIR / f"{model_slug}.json"
    metadata_path = RESULTS_DIR / f"{model_slug}.metadata.json"
    results_path.write_text(
        json.dumps(ranked_results, ensure_ascii=False, indent=2) + "\n",
        encoding="utf-8",
    )

    metadata = {
        "model": args.model,
        "revision": args.revision,
        "dataset_version": dataset["version"],
        "retrieval_cases": len(cases),
        "memory_facts": len(facts),
        "top_k": args.top_k,
        "batch_size": args.batch_size,
        "device": device,
        "gpu_name": torch.cuda.get_device_name(0) if device == "cuda" else None,
        "torch_version": torch.__version__,
        "sentence_transformers_version": sentence_transformers.__version__,
        "embedding_dimension": int(doc_vectors.shape[-1]),
        "model_load_seconds": round(model_load_seconds, 4),
        "document_encoding_seconds": round(document_seconds, 4),
        "document_embeddings_per_second": round(len(documents) / document_seconds, 2)
        if document_seconds > 0 else None,
        "query_latency_ms": {
            "mean": round(statistics.mean(query_latencies), 2),
            "p50": round(statistics.median(query_latencies), 2),
            "max": round(max(query_latencies), 2),
        },
        "peak_cuda_memory_mb": round(torch.cuda.max_memory_allocated() / (1024 ** 2), 2)
        if device == "cuda" else None,
        "trust_remote_code": args.trust_remote_code,
        "note": (
            "Inference timings exclude model download and evaluator runtime. "
            "GPU timings synchronize the CUDA device. Results are not production claims."
        ),
    }
    metadata_path.write_text(
        json.dumps(metadata, ensure_ascii=False, indent=2) + "\n",
        encoding="utf-8",
    )
    print(f"Rankings: {results_path}")
    print(f"Metadata: {metadata_path}")
    print("Next: node backend/memory-lab/evaluate.mjs --results "
          f"{results_path} --k {args.top_k}")


if __name__ == "__main__":
    main()
