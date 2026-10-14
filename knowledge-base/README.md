# Agricultural knowledge base

This folder contains a repeatable ingestion utility for the advisory RAG corpus. Put source documents in `knowledge-base/documents/`, describe them in a manifest based on [`sources.example.json`](sources.example.json), and run the ingestion command below. Source documents are not included; add only material you are allowed to store and serve.

The initial embedding baseline is `sentence-transformers/paraphrase-multilingual-MiniLM-L12-v2`. Its model card reports 384-dimensional embeddings, support for 50 languages, and an Apache-2.0 license. It is selected as a multilingual baseline for Hindi, Marathi, and English, not as a validated final model. Ingestion and online query embeddings must use the exact same model and vector dimensions.

## Setup

1. Copy the root `.env.example` to `.env` and set `MONGODB_ATLAS_URI` plus the database and collection names. Do not commit `.env` or Atlas credentials.
2. Create a Python 3.10+ virtual environment and install this folder's requirements:

   ```powershell
   py -3 -m venv .venv
   .\.venv\Scripts\python.exe -m pip install -r knowledge-base\requirements.txt
   ```

3. Copy `knowledge-base/sources.example.json` to `knowledge-base/sources.json`, replace the sample metadata with real sources, then add the referenced files under `knowledge-base/documents/`.
4. Create an Atlas **Vector Search** index named `agroassist_vector_index` for the target collection. In the Atlas index editor, select Vector Search and paste the `fields` array from [`vector-search-index.json`](vector-search-index.json). Confirm its status is Ready before querying it. Atlas index definitions need the embedding path/dimension/similarity and any metadata fields used for filtering ([MongoDB index documentation](https://www.mongodb.com/docs/atlas/atlas-vector-search/vector-search-type/)).
5. Preview the manifest and chunk counts without connecting to Atlas or loading the model:

   ```powershell
   .\.venv\Scripts\python.exe knowledge-base\ingest.py --dry-run
   ```

6. Ingest or refresh the manifest's documents:

   ```powershell
   .\.venv\Scripts\python.exe knowledge-base\ingest.py
   ```

The first real ingestion downloads the embedding model to the local Hugging Face cache. Subsequent runs reuse that cache. Each source is identified by its `sourceId`; unchanged sources are safe to ingest repeatedly, and replaced source content is cleaned up after the new chunks are written.

The Spring Boot advisory API uses this same model through its ONNX export. It derives the default ONNX and tokenizer URLs from `RAG_EMBEDDING_MODEL`; set `RAG_ONNX_MODEL_URI` or `RAG_TOKENIZER_URI` only when using nonstandard artifact URLs, and set `RAG_MODEL_CACHE_DIR` to change the local cache location. Keep the model and 384-dimensional vector setting aligned across ingestion, the service, and the Atlas index.

## Source manifest

Each entry requires `sourceId`, `title`, `organization`, `language`, and `file`. Optional fields are `url`, `crops`, `topics`, and `publishedDate`. Languages are `en`, `hi`, and `mr`. For scanned PDFs, run OCR before ingestion; this first version extracts selectable PDF text and does not perform OCR.

## Stored document shape

```json
{
  "_id": "stable source/content/page/chunk hash",
  "text": "Text chunk used as retrieval context",
  "embedding": [0.012, -0.034],
  "metadata": {
    "sourceId": "icar-tomato-disease-guide-2026",
    "title": "Tomato disease management guide",
    "organization": "ICAR",
    "url": "https://example.org/source",
    "language": "en",
    "crops": ["tomato"],
    "topics": ["disease-management"],
    "publishedDate": "2026-01-01",
    "documentName": "tomato-disease-guide.pdf",
    "page": 4,
    "chunkIndex": 0,
    "contentHash": "sha256"
  }
}
```
