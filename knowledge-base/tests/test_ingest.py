import importlib.util
import json
import sys
import tempfile
import types
import unittest
from pathlib import Path
from unittest.mock import Mock, patch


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

    with patch.dict(sys.modules, {
        "dotenv": dotenv,
        "pypdf": pypdf,
        "pymongo": pymongo,
    }):
        spec = importlib.util.spec_from_file_location("agroassist_ingest_tested", INGEST_PATH)
        module = importlib.util.module_from_spec(spec)
        sys.modules[spec.name] = module
        spec.loader.exec_module(module)
    return module


ingest = load_ingest_module()


class IngestionHelperTests(unittest.TestCase):
    def test_reviewed_pdf_pages_preserve_chunks_but_limit_crop_tags(self):
        source = next(s for s in ingest.load_manifest(ingest.DEFAULT_MANIFEST)
                      if s["sourceId"] == "neotia-field-horticultural-crop-disease-management-i")
        self.assertEqual(["rice"], ingest.page_tags(source, 10)["crops"])
        self.assertEqual(["tomato"], ingest.page_tags(source, 28)["crops"])
        self.assertEqual({"crops": [], "advisoryEligible": False}, ingest.page_tags(source, 4))
        with self.assertRaisesRegex(ValueError, "PDF changed"):
            ingest.check_review(source, "another edition", {10})
        with self.assertRaisesRegex(ValueError, "missing"):
            ingest.check_review(source, source["reviewedHash"], {10})

    def test_refresh_only_changes_page_tags_for_matching_edition(self):
        source = {"sourceId": "manual", "reviewedHash": "digest", "advisoryPages": {"10": ["rice"]}}
        collection = Mock()
        collection.distinct.return_value = [1, 10]
        collection.bulk_write.return_value = types.SimpleNamespace(modified_count=1, matched_count=3)
        update = Mock(side_effect=lambda query, operation: (query, operation))
        with patch.dict(sys.modules, {"pymongo": types.SimpleNamespace(UpdateMany=update)}):
            ingest.refresh_tags(collection, source, "digest")
        query = {"metadata.sourceId": "manual", "metadata.contentHash": "digest"}
        collection.distinct.assert_called_once_with("metadata.page", query)
        writes = collection.bulk_write.call_args.args[0]
        self.assertCountEqual(writes, [
            ({**query, "metadata.page": 1},
             {"$set": {"metadata.crops": [], "metadata.advisoryEligible": False}}),
            ({**query, "metadata.page": 10},
             {"$set": {"metadata.crops": ["rice"], "metadata.advisoryEligible": True}}),
        ])
        collection.delete_many.assert_not_called()

    def test_refresh_does_not_write_if_reviewed_pages_are_missing(self):
        source = {"sourceId": "manual", "reviewedHash": "digest", "advisoryPages": {"10": ["rice"]}}
        collection = Mock()
        collection.distinct.return_value = [1]
        with self.assertRaisesRegex(ValueError, "missing"):
            ingest.refresh_tags(collection, source, "digest")
        collection.bulk_write.assert_not_called()

    def test_summary_citation_and_tags_are_specific_to_the_page(self):
        sources = ingest.load_manifest(ingest.DEFAULT_MANIFEST)
        source = next(s for s in sources if s["sourceId"] == "icar-kharif-2025-maharashtra")
        path = ingest.DEFAULT_DOCUMENTS_DIR / source["file"]
        digest, rows = ingest.extract_source(path, 900, 120)
        docs = ingest.make_documents(source, path, digest, rows, [[1.0]] * len(rows), "model")
        self.assertEqual(len(rows), len(set(d["_id"] for d in docs)))
        rice = next(d for d in docs if d["metadata"]["page"] == 176)
        self.assertTrue(rice["metadata"]["url"].endswith("#page=176"))
        self.assertTrue(rice["metadata"]["summary"])
        self.assertEqual(["rice"], rice["metadata"]["crops"])
        self.assertIn("raigad", rice["metadata"]["districts"])
        self.assertNotIn("pune", rice["metadata"]["districts"])
        self.assertEqual("kharif", rice["metadata"]["season"])

    def test_summaries_reject_lost_provenance_or_invalid_scope(self):
        row = {"text": "A summary", "page": 1, "crops": ["rice"], "topics": ["sowing"]}
        with tempfile.TemporaryDirectory(dir=ROOT) as directory:
            path = Path(directory) / "review.json"
            for invalid in ({"page": 0}, {"page": True}, {"districts": "Pune"}, {"season": "unknown"},
                            {"topics": []}, {"text": " "}, {"text": "x" * 31}):
                with self.subTest(invalid=invalid), self.assertRaises(ValueError):
                    path.write_text(json.dumps([{**row, **invalid}]), encoding="utf-8")
                    ingest.extract_source(path, 30, 5)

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
