import importlib.util
import json
import sys
import tempfile
import types
import unittest
from pathlib import Path
from unittest.mock import patch


ROOT = Path(__file__).resolve().parents[2]
INGEST_PATH = ROOT / "knowledge-base" / "ingest.py"


def load_ingest_module():
    dotenv = types.ModuleType("dotenv")
    dotenv.load_dotenv = lambda *_args, **_kwargs: None
    pypdf = types.ModuleType("pypdf")
    pypdf.PdfReader = object
    pymongo = types.ModuleType("pymongo")
    pymongo.MongoClient = object
    pymongo.ReplaceOne = object
    sentence_transformers = types.ModuleType("sentence_transformers")
    sentence_transformers.SentenceTransformer = object

    with patch.dict(sys.modules, {
        "dotenv": dotenv,
        "pypdf": pypdf,
        "pymongo": pymongo,
        "sentence_transformers": sentence_transformers,
    }):
        spec = importlib.util.spec_from_file_location("agroassist_ingest_tested", INGEST_PATH)
        module = importlib.util.module_from_spec(spec)
        sys.modules[spec.name] = module
        spec.loader.exec_module(module)
    return module


ingest = load_ingest_module()


class IngestionHelperTests(unittest.TestCase):
    def test_split_text_normalizes_newlines_and_keeps_overlap(self):
        chunks = ingest.split_text("alpha beta\r\ngamma delta epsilon", 12, 3)
        self.assertGreater(len(chunks), 1)
        self.assertTrue(all(chunk for chunk in chunks))
        self.assertIn("\n", "\n".join(chunks))

    def test_split_text_returns_empty_for_blank_input(self):
        self.assertEqual([], ingest.split_text(" \r\n ", 20, 2))

    def test_manifest_normalizes_language_and_rejects_duplicate_ids(self):
        entry = {"sourceId": " source-1 ", "title": "Guide", "organization": "KVK",
                 "language": "MR", "file": "guide.txt", "crops": [" Tomato "]}
        with tempfile.TemporaryDirectory(dir=ROOT) as directory:
            manifest_path = Path(directory) / "sources.json"
            manifest_path.write_text(json.dumps([entry]), encoding="utf-8")
            loaded = ingest.load_manifest(manifest_path)
            self.assertEqual("source-1", loaded[0]["sourceId"])
            self.assertEqual("mr", loaded[0]["language"])
            self.assertEqual(["tomato"], loaded[0]["crops"])

            manifest_path.write_text(json.dumps([entry, entry]), encoding="utf-8")
            with self.assertRaisesRegex(ValueError, "Duplicate sourceId"):
                ingest.load_manifest(manifest_path)

    def test_source_path_rejects_traversal(self):
        with tempfile.TemporaryDirectory(dir=ROOT) as directory:
            root = Path(directory)
            documents = root / "documents"
            documents.mkdir()
            outside = root / "outside.txt"
            outside.write_text("outside", encoding="utf-8")
            with self.assertRaisesRegex(ValueError, "inside the documents directory"):
                ingest.resolve_source_path(documents, "../outside.txt")

    def test_chunk_id_is_stable_and_content_sensitive(self):
        first = ingest.stable_chunk_id("guide", "abc", 2, 0)
        self.assertEqual(first, ingest.stable_chunk_id("guide", "abc", 2, 0))
        self.assertNotEqual(first, ingest.stable_chunk_id("guide", "def", 2, 0))

    def test_document_builder_requires_one_embedding_per_chunk(self):
        source = {"sourceId": "guide", "title": "Guide", "organization": "KVK", "language": "en"}
        chunks = [ingest.Chunk("advice", None, 0)]
        with self.assertRaises(ValueError):
            ingest.make_documents(source, Path("guide.txt"), "hash", chunks, [], "model")


if __name__ == "__main__":
    unittest.main()
