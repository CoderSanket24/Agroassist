import tempfile
import unittest
import os
import sys
import types
from pathlib import Path
from unittest.mock import MagicMock, patch

from evaluate import HERE, load, prepare, report, review, run, save, settings, validate_cases, variant_cases
from scoring import MODES, markdown, rate, summarize, worksheet


class EvaluationTest(unittest.TestCase):
    def test_context_set_changes_only_district_in_first_pair_and_keeps_references(self):
        for variant in ("en", "hi", "mr", "mixed", "roman"):
            cases = variant_cases(variant, context_set=True)
            validate_cases(cases)
            western, coastal, mango, missing = cases
            self.assertEqual(western["question"], coastal["question"])
            self.assertEqual([k for k in western["context"]
                              if western["context"][k] != coastal["context"][k]], ["district"])
            self.assertEqual([c["page"] for c in cases], [168, 175, 177, None])
            self.assertFalse(missing["answerable"])
            self.assertEqual(mango["language"], variant if variant in ("hi", "en") else "mr")

    def test_variants_share_reference_pages_and_use_selected_language(self):
        for variant in ("hi", "mr", "mixed", "roman"):
            rows = variant_cases(variant)
            validate_cases(rows)
            for row, original in zip(rows, variant_cases("en"), strict=True):
                for field in ("id", "source", "page", "answerable", "reference"):
                    self.assertEqual(row[field], original[field])
                self.assertEqual(row["language"], "hi" if variant == "hi" else "mr")
                self.assertNotEqual(row["question"], original["question"])

    def setUp(self):
        cases = load(HERE / "cases.json")
        self.cases = [cases[0], cases[-1]]
        self.results = {}
        for case in self.cases:
            for mode in MODES:
                key = case["id"] + "." + mode
                citations = []
                if mode == "rag" and case["answerable"]:
                    citations = [{"sourceId": case["source"], "page": case["page"]}]
                self.results[key] = {"id": case["id"], "mode": mode, "answer": "test",
                                     "why": "test", "citations": citations, "needsMoreContext": True}
        self.rows = worksheet(self.cases, self.results, {})
        for key, row in self.rows.items():
            row.update(verdict="abstained" if key.startswith("missing") else "correct",
                       hallucination="no", unsupported="no", notes="test review")

    def score(self):
        return summarize(self.cases, self.results, self.rows)

    def test_search_rank_is_independent_of_citation_and_legacy_runs_have_no_trace(self):
        self.assertEqual(self.score()["retrieval_any"], rate(0, 0))
        result = self.results[self.cases[0]["id"] + ".rag"]
        result["retrieved"] = [{"sourceId": "other", "page": 1}, *result["citations"]]
        result["citations"] = []
        self.rows = worksheet(self.cases, self.results, self.rows)
        self.rows[self.cases[0]["id"] + ".rag"].update(
            verdict="abstained", unsupported="no", hallucination="no", notes="withheld")
        report = self.score()
        self.assertEqual(report["retrieval_first"], rate(0, 1))
        self.assertEqual(report["retrieval_any"], rate(1, 1))
        self.assertEqual(report["rag_expected_page"], rate(0, 1))

    def test_reference_pages_exist_and_ids_are_unique(self):
        cases = load(HERE / "cases.json")
        validate_cases(cases)
        with self.assertRaisesRegex(ValueError, "Duplicate"):
            validate_cases(cases + [cases[0]])
        with self.assertRaisesRegex(ValueError, "Unknown reference"):
            validate_cases([{**cases[0], "page": 10000}])

    def test_same_settings_can_resume_but_changed_model_or_case_set_cannot(self):
        config = settings({"GEMINI_API_KEY": "secret", "MONGODB_ATLAS_URI": "private"})
        self.assertNotIn("secret", str(config))
        self.assertNotIn("private", str(config))
        with tempfile.TemporaryDirectory() as temp:
            path = Path(temp) / "test"
            prepare(path, self.cases, config)
            prepare(path, self.cases, config)
            with self.assertRaises(ValueError):
                prepare(path, self.cases[:1], config)
            with self.assertRaises(ValueError):
                prepare(path, self.cases, {**config, "model": "changed"})

    def test_auto_selection_and_endpoint_validation(self):
        keys = {"GROQ_API_KEY": "test-groq", "GEMINI_API_KEY": "test-gemini"}
        config = settings(keys)
        self.assertEqual("groq", config["provider"])
        self.assertEqual("openai/gpt-oss-120b", config["model"])
        self.assertNotIn("test-groq", str(config))
        self.assertNotIn("test-gemini", str(config))
        self.assertEqual(settings({}), settings({**keys, "LLM_PROVIDER": "gemini"}))
        with self.assertRaisesRegex(ValueError, "official"):
            settings({**keys, "GROQ_API_BASE_URL": "https://example.test"})
        with self.assertRaisesRegex(ValueError, "model name"):
            settings({**keys, "GROQ_MODEL": "untrusted/provider/model"})

    def test_provider_labels_include_older_gemini_reports(self):
        config = dict(settings({}), startedAt="2026-01-01")
        del config["provider"]
        self.assertIn("Gemini with RAG", markdown(self.score(), config, self.cases, self.rows))
        groq = dict(settings({"LLM_PROVIDER": "groq"}), startedAt="2026-01-01")
        report_text = markdown(self.score(), groq, self.cases, self.rows)
        self.assertIn("Groq with RAG", report_text)
        self.assertNotIn("Gemini", report_text)

    @patch("builtins.print")
    @patch.dict(os.environ, {"GROQ_API_KEY": "test-groq", "GEMINI_API_KEY": "test-gemini"}, clear=True)
    @patch.dict(sys.modules, {"dotenv": types.SimpleNamespace(dotenv_values=lambda *_: {})})
    @patch("evaluate.subprocess.Popen")
    def test_resume_pins_one_provider_and_excludes_the_other_key(self, popen, _):
        popen.return_value.__enter__.return_value.wait.return_value = 1
        for provider, other in (("groq", "gemini"), ("gemini", "groq")):
            with self.subTest(provider=provider), tempfile.TemporaryDirectory() as temp:
                folder = Path(temp) / "pilot"
                prepare(folder, load(HERE / "cases.json")[:1], settings({"LLM_PROVIDER": provider}))
                with self.assertRaisesRegex(ValueError, "Inputs have changed"):
                    run(folder, 1, other)
                popen.assert_not_called()
                with self.assertRaisesRegex(ValueError, "interrupted"):
                    run(folder, 1)
                env = popen.call_args.kwargs["env"]
                self.assertEqual("test-" + provider, env[provider.upper() + "_API_KEY"])
                self.assertNotIn(other.upper() + "_API_KEY", env)
                popen.reset_mock()

    def test_abstentions_and_flags_have_different_denominators(self):
        self.rows["rice-nursery.llm"].update(verdict="incorrect", hallucination="yes", unsupported="yes")
        summary = self.score()
        self.assertEqual(rate(1, 1), summary["metrics"]["llm"]["incorrect_advisory"])
        self.assertEqual(rate(1, 2), summary["metrics"]["llm"]["hallucination"])
        self.assertEqual(rate(1, 2), summary["metrics"]["rag"]["answer_coverage"])
        self.assertEqual(rate(1, 1), summary["metrics"]["rag"]["abstained_when_unknown"])
        self.assertEqual(rate(1, 1), summary["rag_expected_page"])
        self.assertEqual({"both": 1, "rag_only": 1, "llm_only": 0, "neither": 0}, summary["outcomes"])

    def test_uncertain_and_unsupported_are_not_automatic_hallucinations(self):
        row = self.rows["rice-nursery.llm"]
        row.update(verdict="partial", hallucination="uncertain", unsupported="yes")
        metrics = self.score()["metrics"]["llm"]
        self.assertEqual(rate(0, 1), metrics["hallucination"])
        self.assertEqual(rate(1, 2), metrics["unsupported"])
        self.assertEqual(rate(1, 1), metrics["partial_advisory"])
        self.assertEqual(rate(1, 2), metrics["hallucination_uncertain"])

    def test_missing_failed_and_unreviewed_pairs_do_not_enter_rates(self):
        del self.results["rice-nursery.llm"]
        self.results["missing-log.rag"] = {"error": "HTTP 502"}
        self.rows["rice-nursery.rag"]["verdict"] = ""
        summary = self.score()
        self.assertEqual(0, summary["paired"])
        self.assertEqual(1, summary["counts"]["llm"]["missing"])
        self.assertEqual(1, summary["counts"]["rag"]["error"])
        self.assertEqual(1, summary["counts"]["rag"]["unreviewed"])
        self.assertIsNone(summary["metrics"]["llm"]["incorrect_advisory"]["percent"])
        text = markdown(summary, {**settings({}), "startedAt": "2026-01-01"}, self.cases, self.rows)
        self.assertIn("N/A (0/0)", text)
        self.assertIn("unreviewed", text)

    def test_retries_clear_only_stale_reviews(self):
        self.results["missing-log.rag"]["answer"] = "changed"
        with self.assertRaisesRegex(ValueError, "Stale"):
            self.score()
        refreshed = worksheet(self.cases, self.results, self.rows)
        self.assertEqual("", refreshed["missing-log.rag"]["verdict"])
        self.assertEqual("abstained", refreshed["missing-log.llm"]["verdict"])

    def test_invalid_labels_and_edited_answers_are_rejected(self):
        row = self.rows["rice-nursery.llm"]
        for field, invalid in (("notes", ""), ("verdict", "unknown"), ("hallucination", "yes"),
                               ("unsupported", ""), ("answer", "different answer")):
            with self.subTest(field=field):
                before = row[field]
                row[field] = invalid
                with self.assertRaises(ValueError):
                    self.score()
                row[field] = before

    def test_wrong_citation_is_not_a_page_hit(self):
        self.results["rice-nursery.rag"]["citations"][0]["page"] = 10
        self.rows = worksheet(self.cases, self.results, self.rows)
        self.rows["rice-nursery.rag"].update(verdict="partial", hallucination="no",
                                             unsupported="yes", notes="wrong page")
        self.assertEqual(rate(0, 1), self.score()["rag_expected_page"])

    def test_unanswerable_case_cannot_receive_credit_for_an_invented_answer(self):
        self.rows["missing-log.rag"]["verdict"] = "correct"
        with self.assertRaisesRegex(ValueError, "Missing-information"):
            self.score()

    @patch("builtins.print")
    @patch.dict(os.environ, {"GEMINI_API_KEY": "dummy", "MONGODB_ATLAS_URI": "private"}, clear=True)
    @patch.dict(sys.modules, {"dotenv": types.SimpleNamespace(dotenv_values=lambda *_: {})})
    @patch("evaluate.subprocess.Popen")
    def test_quota_interrupt_records_only_new_attempts_and_preserves_reviews(self, popen, _):
        with tempfile.TemporaryDirectory() as temp:
            folder = Path(temp) / "pilot"
            prepare(folder, load(HERE / "cases.json")[:1], settings({}))
            save(folder / "rice-nursery.llm.json", {"error": "previous failure"})
            save(folder / "rice-nursery.rag.json", {"error": "previous failure"})
            process = MagicMock()
            process.stdout = ["Comparison rice-nursery llm Gemini HTTP 429\n"]
            process.wait.return_value = 1
            def interrupted():
                save(folder / "rice-nursery.llm.json", {"error": "Gemini HTTP 429"})
                return process
            popen.return_value.__enter__.side_effect = interrupted
            with self.assertRaisesRegex(ValueError, "interrupted"):
                run(folder, 1)
            self.assertNotIn("MONGODB_ATLAS_URI", popen.call_args.kwargs["env"])
            self.assertEqual({"rice-nursery.llm": "Gemini HTTP 429"},
                             load(folder / "attempts.json")[0]["results"])
            self.assertEqual({}, load(folder / "reviews.json"))
            for mode in MODES:
                key = "rice-nursery." + mode
                save(folder / (key + ".json"), self.results[key])
            run(folder, 1)
            self.assertEqual(1, popen.call_count)

    @patch("builtins.print")
    def test_end_to_end_offline_report_keeps_labels_and_discloses_partial_pairs(self, _):
        with tempfile.TemporaryDirectory() as temp:
            folder = Path(temp) / "pilot"
            prepare(folder, self.cases, settings({}))
            for key, value in self.results.items():
                save(folder / (key + ".json"), value)
            review(folder)
            with self.assertRaisesRegex(ValueError, "Partial report"):
                report(folder)
            self.assertEqual(0, load(folder / "metrics.json")["paired"])
            save(folder / "reviews.json", self.rows)
            review(folder)
            report(folder)
            self.assertEqual(2, load(folder / "metrics.json")["paired"])
            self.assertIn("2 of 2 questions", (folder / "report.md").read_text(encoding="utf-8"))


if __name__ == "__main__":
    unittest.main()
