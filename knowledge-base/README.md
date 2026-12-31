# Agricultural knowledge base

The [source manifest](sources.json) lists two locally supplied plant disease PDFs and four sets of English summaries linked to the original publications. Run the commands below from the repository root. Only use material you can store and serve.

| Source | Coverage | Material in the repository |
| --- | --- | --- |
| The Neotia University practical manual | Crop disease symptoms, including rice and tomato | Reviewed PDF page map |
| Bhumi Publishing, Plant Pathology and Disease Management | Disease prevention, greenhouse management and crop rotation | Reviewed PDF page map |
| ICAR Kharif Agro-Advisories for Farmers 2025 | Selected crops and districts in Maharashtra, including rice nurseries in Konkan | 10 summaries |
| ICAR-CRIDA Raigad contingency plan | Rice during delayed rains and dry spells | 3 summaries |
| KVK Nashik annual report 2014–15 | Historical comparison of onion irrigation methods in rabi | 1 summary |
| Government of India Soil Health Card FAQ | Using test results and collecting samples | 2 summaries |

Page numbers count from the first PDF page, including covers. Each summary links to the original PDF page. These selections cover specific questions and regions. Check the year, district and season before applying local guidance.

The initial embedding baseline is `sentence-transformers/paraphrase-multilingual-MiniLM-L12-v2`. Its model card reports 384-dimensional embeddings, support for 50 languages, and an Apache-2.0 license. It is selected as a multilingual baseline for Hindi, Marathi, and English, not as a validated final model. Ingestion and online query embeddings must use the exact same model and vector dimensions.

## Setup

1. Copy the root `.env.example` to `.env` and set `MONGODB_ATLAS_URI` plus the database and collection names. Do not commit `.env` or Atlas credentials.
2. Create a Python 3.10+ virtual environment and install this folder's requirements:

   ```powershell
   py -3 -m venv .venv
   .\.venv\Scripts\python.exe -m pip install -r knowledge-base\requirements.txt
   ```

3. Keep the existing `knowledge-base/sources.json`. For a full import, place the two matching PDF editions under `knowledge-base/documents/`. The four JSON files are already included. If you only have the JSON files, use the selective import below.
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

## Updating an existing Atlas collection

For a collection that already holds the original PDFs, refresh their page tags once. This requires matching local files and stored content hashes. The operation preserves text, IDs and vectors. The advisory service skips pages outside the review map, including covers and references.

```powershell
.\.venv\Scripts\python.exe knowledge-base\ingest.py --refresh-tags
```

To add only the 16 summaries to an existing or empty collection, select the four sources explicitly. This also works without either local PDF.

```powershell
$sources = @(
  '--source', 'icar-kharif-2025-maharashtra',
  '--source', 'crida-raigad-contingency',
  '--source', 'kvk-nashik-onion-trial',
  '--source', 'goi-soil-health-card'
)
.\.venv\Scripts\python.exe knowledge-base\ingest.py @sources --dry-run
.\.venv\Scripts\python.exe knowledge-base\ingest.py @sources
```

## Checking English retrieval

The [16 cases](../agroassist/src/test/resources/english-retrieval.csv) exercise the live Atlas index with all six sources. Thirteen check for the expected publication and page in the top five results. Three check for empty results when crop, season or district excludes the available sources. The test reads Atlas without calling a generation provider or recording farmer activity. It measures retrieval only, so it cannot establish answer accuracy.

Run once the index has caught up and the Spring application has cached the embedding model. Export `MONGODB_ATLAS_URI` in the shell. This standalone test reads process variables directly. Set `MONGODB_DATABASE`, `MONGODB_COLLECTION`, `MONGODB_VECTOR_INDEX` or `RAG_MODEL_CACHE_DIR` if using custom settings. The cache defaults to `agroassist/.cache/agroassist-embedding-model` and must contain one `model.onnx` and one `tokenizer.json`.

```powershell
Set-Location agroassist
.\mvnw.cmd "-Dtest=EnglishRetrievalIT" test
Set-Location ..
```

## Source manifest

Each entry requires `sourceId`, `title`, `organization`, `language`, and `file`. Optional fields are `url`, `crops`, `topics`, and `publishedDate`. Languages are `en`, `hi`, and `mr`. For scanned PDFs, run OCR before ingestion; this first version extracts selectable PDF text and does not perform OCR.

For reviewed PDFs, `reviewedHash` is the SHA-256 of that edition. Each `advisoryPages` key is a one-based PDF page. Its crop list overrides book-wide tags. An empty list allows general use, while omitting a page excludes it from advice. Review the mapping again whenever the PDF changes.

For summary files, provide an HTTPS publication URL and one JSON array of short passages. Each object needs `page`, `text`, `crops` and `topics`. Add `districts` and `season` when the guidance is local or seasonal. Each passage becomes one chunk with `metadata.summary` set to true and a page link.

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
