"""Loopback-only Chinese BGE encoder. Load local weights, never send player data upstream."""
from functools import lru_cache
import json
import os
import sys
from http.server import BaseHTTPRequestHandler, HTTPServer

os.environ["TOKENIZERS_PARALLELISM"] = "false"
os.environ.setdefault("VECLIB_MAXIMUM_THREADS", "4")
os.environ.setdefault("OPENBLAS_NUM_THREADS", "4")
import numpy as np
from tokenizers import Tokenizer
from safetensors.numpy import load_file

root = sys.argv[1]
tokenizer = Tokenizer.from_file(os.path.join(root, "tokenizer.json"))
tokenizer.enable_truncation(max_length=512)
tokenizer.no_padding()
weights = load_file(os.path.join(root, "model.safetensors"))


def linear(x, key):
    return x @ weights[key + ".weight"].T + weights[key + ".bias"]


def norm(x, key):
    centered = x - x.mean(axis=-1, keepdims=True)
    scaled = centered / np.sqrt((centered ** 2).mean(axis=-1, keepdims=True) + 1e-12)
    return scaled * weights[key + ".weight"] + weights[key + ".bias"]


def encode(text):
    # BGE-small-zh-v1.5: one unpadded sentence, four BERT blocks, CLS pooling.
    ids = tokenizer.encode(text).ids
    n = len(ids)
    x = norm(weights["embeddings.word_embeddings.weight"][ids]
             + weights["embeddings.position_embeddings.weight"][:n]
             + weights["embeddings.token_type_embeddings.weight"][0], "embeddings.LayerNorm")
    for i in range(4):
        prefix = f"encoder.layer.{i}."
        q, k, v = (linear(x, prefix + "attention.self." + part).reshape(n, 8, 64).transpose(1, 0, 2)
                   for part in ("query", "key", "value"))
        scores = q @ k.transpose(0, 2, 1) / 8
        exp = np.exp(scores - scores.max(axis=-1, keepdims=True))
        attention = (exp / exp.sum(axis=-1, keepdims=True) @ v).transpose(1, 0, 2).reshape(n, 512)
        x = norm(x + linear(attention, prefix + "attention.output.dense"), prefix + "attention.output.LayerNorm")
        h = linear(x, prefix + "intermediate.dense")
        # Tanh approximation to GELU for CPU inference.
        h = .5 * h * (1 + np.tanh(.79788456 * h * (1 + .044715 * h * h)))
        x = norm(x + linear(h, prefix + "output.dense"), prefix + "output.LayerNorm")
    return x / np.maximum(np.linalg.norm(x, axis=1, keepdims=True), 1e-12)


def embed(text):
    return encode(text)[0].tolist()


@lru_cache(maxsize=128)
def document(text):
    return encode(text)


def rerank(data):
    if not isinstance(data, dict):
        raise ValueError()
    query, docs = data.get("query"), data.get("documents")
    if not isinstance(query, str) or not query.strip() or len(query) > 512:
        raise ValueError()
    if not isinstance(docs, list) or not 1 <= len(docs) <= 12 or not all(
            isinstance(t, str) and 0 < len(t) <= 12000 for t in docs):
        raise ValueError()
    if data.get("top_n", len(docs)) != len(docs):
        raise ValueError()
    prefix = "为这个句子生成表示以用于检索相关文章："
    q = encode(prefix + query)
    tokens = q[len(tokenizer.encode(prefix).ids) - 1:-1]
    results = []
    for i, text in enumerate(docs):
        d = document(text)
        # Each query token chooses its closest contextual token in this candidate.
        cls = float(q[0] @ d[0])
        score = cls
        if len(tokens) and len(d) > 2:
            alignment = (tokens @ d[1:-1].T).max(axis=1).mean()
            score = 0.65 * cls + 0.35 * float(alignment)
        results.append({"index": i, "relevance_score": score})
    return {"results": results}


class Handler(BaseHTTPRequestHandler):
    def do_POST(self):
        if self.path not in ("/embed", "/rerank") or self.headers.get("Content-Type") != "application/json":
            return self.send_error(400)
        try:
            size = int(self.headers.get("Content-Length", "0"))
            if not 0 < size <= 1024 * 1024:
                raise ValueError()
            texts = json.loads(self.rfile.read(size))
            if self.path == "/rerank":
                result = rerank(texts)
            elif not isinstance(texts, list) or not 1 <= len(texts) <= 24 or not all(
                    isinstance(t, str) and 0 < len(t) <= 12000 for t in texts):
                raise ValueError()
            else:
                result = [embed(t) for t in texts]
        except (TypeError, ValueError):
            return self.send_error(400)
        payload = json.dumps(result, allow_nan=False).encode()
        self.send_response(200)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(payload)))
        self.end_headers()
        self.wfile.write(payload)

    def log_message(self, *args):
        pass


if __name__ == "__main__":
    if "--stdio" in sys.argv[2:]:
        for line in sys.stdin:
            request = json.loads(line)
            result = embed(request) if isinstance(request, str) else rerank(request)
            print(json.dumps(result, allow_nan=False), flush=True)
        sys.exit(0)
    server = HTTPServer(("127.0.0.1", 18166), Handler)
    print("BGE ready", flush=True)
    server.serve_forever()
