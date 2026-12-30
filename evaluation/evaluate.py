"""Run the opt-in English comparison and score reviewed answers."""
from __future__ import annotations

import argparse
import hashlib
import json
import os
import re
import subprocess
import sys
from datetime import datetime, timezone
from pathlib import Path

from scoring import MODES, markdown, summarize, worksheet

HERE = Path(__file__).resolve().parent
ROOT = HERE.parent
SPRING = ROOT / "agroassist"
RUNS = HERE / "runs"


def load(path):
    return json.loads(path.read_text(encoding="utf-8"))


def save(path, value):
    temp = path.with_suffix(path.suffix + ".tmp")
    temp.write_text(json.dumps(value, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    temp.replace(path)


def validate_cases(cases):
    sources = {s["sourceId"]: s for s in load(ROOT / "knowledge-base/sources.json")}
    seen = set()
    if not isinstance(cases, list) or not cases:
        raise ValueError("No cases")
    for case in cases:
        key = case["id"]
        if not re.fullmatch("[a-z0-9-]+", key) or key in seen:
            raise ValueError(f"Duplicate or invalid ID {key}")
        seen.add(key)
        if not case["question"].strip() or not case["reference"].strip() or type(case["answerable"]) is not bool:
            raise ValueError(f"{key} needs a question, reference and expected behaviour")
        if (set(case["context"]) != {"crop", "growthStage", "season", "district"}
                or any(v is not None and not isinstance(v, str) for v in case["context"].values())):
            raise ValueError(f"Invalid context in {key}")
        if case["source"] is None and not case["answerable"] and case["page"] is None:
            continue
        source = sources[case["source"]]
        if not source["file"].endswith(".json") or type(case["page"]) is not int:
            raise ValueError(f"Only public summary references with PDF pages are supported for {key}")
        rows = load(ROOT / "knowledge-base/documents" / source["file"])
        if not any(row["page"] == case["page"] for row in rows):
            raise ValueError(f"Unknown reference page in {key}")


def settings(env):
    result = {
        "model": env.get("GEMINI_MODEL", "gemini-3.6-flash"),
        "topK": int(env.get("RAG_TOP_K", "5")),
        "dimensions": int(env.get("RAG_VECTOR_DIMENSIONS", "384")),
        "minimumScore": float(env.get("RAG_MINIMUM_RELEVANCE_SCORE", "0.45")),
        "embedding": env.get("RAG_EMBEDDING_MODEL", "sentence-transformers/paraphrase-multilingual-MiniLM-L12-v2"),
        "retrieval": "local cosine over 16 public summaries",
    }
    if not re.fullmatch(r"[a-zA-Z0-9_.-]+", result["model"]) or not 0 <= result["minimumScore"] <= 1:
        raise ValueError("Check model name and relevance threshold")
    if result["dimensions"] != 384 or not 1 <= result["topK"] <= 500:
        raise ValueError("Check vector dimensions and top K")
    # Prevent accidental mixing after changing the benchmark, prompts or local knowledge files.
    files = [ROOT / "knowledge-base/sources.json", HERE / "cases.json"]
    files.extend(sorted((ROOT / "knowledge-base/documents").glob("*.json")))
    for tree, names in [("main", ["AdvisoryService", "AtlasVectorSearchService", "GeminiAnswerClient"]),
                        ("test", ["AdvisoryComparisonIT", "PublicSummarySearch", "CachedModel"])]:
        directory = SPRING / "src" / tree / "java/com/codersanket/agroassist/service"
        files.extend(directory / (name + ".java") for name in names)
    result["inputHash"] = hashlib.sha256(b"\0".join(
        f.read_text(encoding="utf-8").encode() for f in files)).hexdigest()
    return result


def prepare(folder, cases, config):
    if folder.exists():
        previous = load(folder / "settings.json")
        previous.pop("startedAt")
        if config != previous or load(folder / "cases.json") != cases:
            raise ValueError("Inputs have changed. Choose a new run name.")
        return
    folder.mkdir(parents=True)
    save(folder / "cases.json", cases)
    save(folder / "settings.json", {**config, "startedAt": datetime.now(timezone.utc).isoformat()})


def run(folder, limit):
    from dotenv import dotenv_values

    values = {k: v for k, v in dotenv_values(ROOT / ".env").items() if v and k.startswith(("RAG_", "GEMINI_"))}
    env = {**values, **{k: v for k, v in os.environ.items() if not k.startswith("MONGODB_")},
           "AGROASSIST_EVAL_RUN": folder.name}
    if not env.get("GEMINI_API_KEY"):
        raise ValueError("Missing GEMINI_API_KEY")
    endpoint = "https://generativelanguage.googleapis.com/v1beta/models"
    if env.get("GEMINI_API_BASE_URL", endpoint).rstrip("/") != endpoint:
        raise ValueError("Comparison supports the Google Gemini endpoint only")
    cases = load(HERE / "cases.json")
    validate_cases(cases)
    if limit is not None and not 1 <= limit <= len(cases):
        raise ValueError("Limit must be between 1 and the case count")
    cases = cases[:limit]
    prepare(folder, cases, settings(env))
    previous = read_results(folder, cases)
    if len(previous) == 2 * len(cases) and all("answer" in r for r in previous.values()):
        review(folder)
        return
    print(f"Comparing {len(cases)} questions. Completed answers will be reused.", flush=True)
    wrapper = "mvnw.cmd" if os.name == "nt" else "mvnw"
    command = [str(SPRING / wrapper), "-B", "-Dtest=AdvisoryComparisonIT", "test"]
    completed = set()
    # Print only benchmark messages. Provider errors and Maven output can contain connection details.
    with subprocess.Popen(command, cwd=SPRING, env=env, stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
                          text=True, errors="replace") as proc:
        for line in proc.stdout:
            if line.startswith("Comparison "):
                _, case_id, mode, _ = line.split(maxsplit=3)
                completed.add(case_id + "." + mode)
                print(line.rstrip(), flush=True)
        status = proc.wait()
    results = read_results(folder, cases)
    history = folder / "attempts.json"
    attempts = load(history) if history.exists() else []
    attempts.append({"finishedAt": datetime.now(timezone.utc).isoformat(),
                     "results": {key: data.get("error", "ok") for key, data in results.items()
                                 if key in completed}})
    save(history, attempts)
    review(folder)
    if status:
        raise ValueError("Run interrupted. Check quota, credentials, Java and local model cache. Resume with the same command.")
    if len(results) != len(cases) * 2 or any("error" in r for r in results.values()):
        raise ValueError("Some requests failed. Run again with the same name to retry only missing or failed results.")


def read_results(folder, cases):
    results = {}
    for case in cases:
        for mode in MODES:
            key = case["id"] + "." + mode
            path = folder / (key + ".json")
            if path.is_file():
                results[key] = load(path)
    return results


def review(folder):
    cases = load(folder / "cases.json")
    path = folder / "reviews.json"
    previous = load(path) if path.is_file() else {}
    rows = worksheet(cases, read_results(folder, cases), previous)
    save(path, rows)
    print(f"{len(rows)} responses available for review in {path}")


def report(folder):
    cases = load(folder / "cases.json")
    reviews = load(folder / "reviews.json")
    summary = summarize(cases, read_results(folder, cases), reviews)
    save(folder / "metrics.json", summary)
    output = markdown(summary, load(folder / "settings.json"), cases, reviews)
    (folder / "report.md").write_text(output, encoding="utf-8")
    print(f"{summary['paired']} of {summary['planned']} reviewed pairs. See {folder / 'report.md'}")
    if summary["paired"] != len(cases):
        raise ValueError("Partial report. Check the listed errors, missing responses and unreviewed cases.")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    actions = parser.add_subparsers(dest="action", required=True)
    collect = actions.add_parser("run", help="Compare Gemini and the advisory service using only public summaries")
    collect.add_argument("name")
    collect.add_argument("--limit", type=int, help="Use just the first N cases")
    actions.add_parser("review", help="Prepare the offline review worksheet").add_argument("name")
    actions.add_parser("report", help="Score matched reviewed cases offline").add_argument("name")
    args = parser.parse_args()
    if not re.fullmatch(r"[a-zA-Z0-9_-]{1,50}", args.name):
        parser.error("Use letters, digits, hyphens and underscores in a run name")
    folder = RUNS / args.name
    if args.action == "run":
        run(folder, args.limit)
    elif args.action == "review":
        review(folder)
    else:
        report(folder)


if __name__ == "__main__":
    try:
        main()
    except (ValueError, KeyError, OSError) as exc:
        sys.exit(str(exc))
