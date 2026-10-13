from __future__ import annotations

import argparse
import hashlib
import json
import logging
import os
import re
from dataclasses import dataclass
from datetime import datetime, timezone
from pathlib import Path
from typing import Any

from dotenv import load_dotenv
from pypdf import PdfReader
from pymongo import MongoClient, ReplaceOne
from sentence_transformers import SentenceTransformer


ROOT = Path(__file__).resolve().parents[1]
KNOWLEDGE_BASE = Path(__file__).resolve().parent
DEFAULT_MANIFEST = KNOWLEDGE_BASE / "sources.json"
DEFAULT_DOCUMENTS_DIR = KNOWLEDGE_BASE / "documents"
LANGUAGES = {"en", "hi", "mr"}
LOG = logging.getLogger("agroassist.knowledge_ingestion")


@dataclass(frozen=True)
class Chunk:
    text: str
    page: int | None
    index: int


def parse_args() -> argparse.Namespace:
    parser = argparse.ArgumentParser(description="Ingest agricultural source documents into Atlas Vector Search.")
    parser.add_argument("--manifest", type=Path, default=DEFAULT_MANIFEST,
                        help="JSON source manifest (default: knowledge-base/sources.json)")
    parser.add_argument("--documents-dir", type=Path, default=DEFAULT_DOCUMENTS_DIR,
                        help="Directory containing manifest source files")
    parser.add_argument("--dry-run", action="store_true",
                        help="Validate inputs and report chunk counts without loading models or connecting to Atlas")
    return parser.parse_args()


def load_settings() -> dict[str, Any]:
    load_dotenv(ROOT / ".env")
    settings = {
        "mongo_uri": os.getenv("MONGODB_ATLAS_URI", "").strip(),
        "database": os.getenv("MONGODB_DATABASE", "agroassist").strip(),
        "collection": os.getenv("MONGODB_COLLECTION", "rag_chunks").strip(),
        "model": os.getenv(
            "RAG_EMBEDDING_MODEL",
            "sentence-transformers/paraphrase-multilingual-MiniLM-L12-v2",
        ).strip(),
        "dimensions": int(os.getenv("RAG_VECTOR_DIMENSIONS", "384")),
        "chunk_size": int(os.getenv("RAG_CHUNK_SIZE", "900")),
        "chunk_overlap": int(os.getenv("RAG_CHUNK_OVERLAP", "120")),
        "batch_size": int(os.getenv("RAG_EMBED_BATCH_SIZE", "32")),
        "index_name": os.getenv("MONGODB_VECTOR_INDEX", "agroassist_vector_index").strip(),
    }
    if settings["chunk_size"] <= 0:
        raise ValueError("RAG_CHUNK_SIZE must be greater than zero")
    if settings["chunk_overlap"] < 0 or settings["chunk_overlap"] >= settings["chunk_size"]:
        raise ValueError("RAG_CHUNK_OVERLAP must be at least zero and smaller than RAG_CHUNK_SIZE")
    if settings["dimensions"] <= 0 or settings["batch_size"] <= 0:
        raise ValueError("RAG_VECTOR_DIMENSIONS and RAG_EMBED_BATCH_SIZE must be greater than zero")
    return settings


def load_manifest(path: Path) -> list[dict[str, Any]]:
    try:
        manifest = json.loads(path.read_text(encoding="utf-8"))
    except FileNotFoundError as exc:
        raise ValueError(f"Manifest not found: {path}. Copy sources.example.json to sources.json first.") from exc
    except json.JSONDecodeError as exc:
        raise ValueError(f"Manifest is not valid JSON ({path}:{exc.lineno}:{exc.colno}): {exc.msg}") from exc

    if not isinstance(manifest, list) or not manifest:
        raise ValueError("Manifest must be a non-empty JSON array")

    required = ("sourceId", "title", "organization", "language", "file")
    seen_source_ids: set[str] = set()
    for index, entry in enumerate(manifest):
        if not isinstance(entry, dict):
            raise ValueError(f"Manifest entry {index + 1} must be an object")
        missing = [field for field in required if not isinstance(entry.get(field), str) or not entry[field].strip()]
        if missing:
            raise ValueError(f"Manifest entry {index + 1} is missing required fields: {', '.join(missing)}")
        source_id = entry["sourceId"].strip()
        if source_id in seen_source_ids:
            raise ValueError(f"Duplicate sourceId in manifest: {source_id}")
        seen_source_ids.add(source_id)
        entry["sourceId"] = source_id
        entry["language"] = entry["language"].strip().lower()
        if entry["language"] not in LANGUAGES:
            raise ValueError(f"Unsupported language for {source_id}: use en, hi, or mr")
        for list_field in ("crops", "topics"):
            values = entry.get(list_field, [])
            if not isinstance(values, list) or any(not isinstance(value, str) for value in values):
                raise ValueError(f"{list_field} for {source_id} must be an array of strings")
            entry[list_field] = [value.strip().lower() for value in values if value.strip()]
        entry["file"] = entry["file"].strip()
    return manifest


def resolve_source_path(documents_dir: Path, source_file: str) -> Path:
    base = documents_dir.resolve()
    resolved = (base / source_file).resolve()
    if not resolved.is_relative_to(base):
        raise ValueError(f"Source file must be inside the documents directory: {source_file}")
    if not resolved.is_file():
        raise ValueError(f"Source document does not exist: {resolved}")
    if resolved.suffix.lower() not in {".pdf", ".txt", ".md"}:
        raise ValueError(f"Unsupported source file type for {resolved.name}; use PDF, TXT, or Markdown")
    return resolved


def split_text(text: str, chunk_size: int, overlap: int) -> list[str]:
    normalized = re.sub(r"\r\n?", "\n", text).strip()
    if not normalized:
        return []

    chunks: list[str] = []
    start = 0
    while start < len(normalized):
        hard_end = min(start + chunk_size, len(normalized))
        end = hard_end
        if hard_end < len(normalized):
            whitespace_boundary = max(normalized.rfind("\n", start, hard_end), normalized.rfind(" ", start, hard_end))
            if whitespace_boundary > start + chunk_size // 2:
                end = whitespace_boundary

        value = normalized[start:end].strip()
        if value:
            chunks.append(value)
        if end >= len(normalized):
            break
        start = max(start + 1, end - overlap)
    return chunks


def extract_source(path: Path, chunk_size: int, overlap: int) -> tuple[str, list[Chunk]]:
    content_hash = hashlib.sha256(path.read_bytes()).hexdigest()
    chunks: list[Chunk] = []
    next_index = 0

    if path.suffix.lower() == ".pdf":
        reader = PdfReader(str(path))
        for page_number, page in enumerate(reader.pages, start=1):
            for value in split_text(page.extract_text() or "", chunk_size, overlap):
                chunks.append(Chunk(value, page_number, next_index))
                next_index += 1
    else:
        text = path.read_text(encoding="utf-8-sig")
        for value in split_text(text, chunk_size, overlap):
            chunks.append(Chunk(value, None, next_index))
            next_index += 1

    if not chunks:
        raise ValueError(f"No selectable text was extracted from {path.name}; OCR scanned PDFs before ingestion")
    return content_hash, chunks


def stable_chunk_id(source_id: str, content_hash: str, page: int | None, chunk_index: int) -> str:
    stable_input = f"{source_id}\0{content_hash}\0{page or 0}\0{chunk_index}"
    return hashlib.sha256(stable_input.encode("utf-8")).hexdigest()


def make_documents(
    source: dict[str, Any],
    source_path: Path,
    content_hash: str,
    chunks: list[Chunk],
    embeddings: list[list[float]],
    model_name: str,
) -> list[dict[str, Any]]:
    ingested_at = datetime.now(timezone.utc)
    documents = []
    for chunk, embedding in zip(chunks, embeddings, strict=True):
        metadata = {
            "sourceId": source["sourceId"],
            "title": source["title"].strip(),
            "organization": source["organization"].strip(),
            "url": source.get("url"),
            "language": source["language"],
            "crops": source.get("crops", []),
            "topics": source.get("topics", []),
            "publishedDate": source.get("publishedDate"),
            "documentName": source_path.name,
            "page": chunk.page,
            "chunkIndex": chunk.index,
            "contentHash": content_hash,
            "embeddingModel": model_name,
            "ingestedAt": ingested_at,
        }
        documents.append({
            "_id": stable_chunk_id(source["sourceId"], content_hash, chunk.page, chunk.index),
            "text": chunk.text,
            "embedding": embedding,
            "metadata": metadata,
        })
    return documents


def main() -> int:
    logging.basicConfig(level=logging.INFO, format="%(levelname)s %(message)s")
    args = parse_args()
    settings = load_settings()
    manifest = load_manifest(args.manifest)
    documents_dir = args.documents_dir.resolve()

    prepared_sources = []
    for source in manifest:
        path = resolve_source_path(documents_dir, source["file"])
        content_hash, chunks = extract_source(path, settings["chunk_size"], settings["chunk_overlap"])
        prepared_sources.append((source, path, content_hash, chunks))
        LOG.info("Prepared %s: %d chunks (%s)", source["sourceId"], len(chunks), path.name)

    if args.dry_run:
        LOG.info("Dry run complete: %d source(s), %d chunk(s); no model or Atlas connection used",
                 len(prepared_sources), sum(len(item[3]) for item in prepared_sources))
        return 0

    if not settings["mongo_uri"]:
        raise ValueError("MONGODB_ATLAS_URI is not set; add it to the root .env file or process environment")

    LOG.info("Loading embedding model %s", settings["model"])
    model = SentenceTransformer(settings["model"])
    actual_dimensions = model.get_sentence_embedding_dimension()
    if actual_dimensions != settings["dimensions"]:
        raise ValueError(
            f"Embedding model returns {actual_dimensions} dimensions but RAG_VECTOR_DIMENSIONS is "
            f"{settings['dimensions']}; keep ingestion, Atlas index, and query model aligned"
        )

    with MongoClient(settings["mongo_uri"], serverSelectionTimeoutMS=10000) as client:
        client.admin.command("ping")
        collection = client[settings["database"]][settings["collection"]]
        for source, path, content_hash, chunks in prepared_sources:
            texts = [chunk.text for chunk in chunks]
            encoded = model.encode(
                texts,
                batch_size=settings["batch_size"],
                normalize_embeddings=True,
                show_progress_bar=True,
                convert_to_numpy=True,
            )
            vectors = encoded.astype("float32").tolist()
            docs = make_documents(source, path, content_hash, chunks, vectors, settings["model"])
            for offset in range(0, len(docs), settings["batch_size"]):
                batch = docs[offset:offset + settings["batch_size"]]
                collection.bulk_write(
                    [ReplaceOne({"_id": document["_id"]}, document, upsert=True) for document in batch],
                    ordered=False,
                )
            removed = collection.delete_many({
                "metadata.sourceId": source["sourceId"],
                "metadata.contentHash": {"$ne": content_hash},
            }).deleted_count
            LOG.info("Upserted %d chunks for %s; removed %d stale chunks",
                     len(docs), source["sourceId"], removed)

    LOG.info("Ingestion complete: %d source(s), %d chunk(s)",
             len(prepared_sources), sum(len(item[3]) for item in prepared_sources))
    return 0


if __name__ == "__main__":
    try:
        raise SystemExit(main())
    except (ValueError, OSError) as error:
        LOG.error("Ingestion stopped: %s", error)
        raise SystemExit(2) from error
