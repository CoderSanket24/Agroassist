"""Review-based metrics. Never equate a missing citation or failed request with hallucination."""
from __future__ import annotations

from collections import Counter
import hashlib
import json

MODES = ("llm", "rag")
VERDICTS = ("correct", "partial", "incorrect", "abstained")
FLAGS = ("yes", "no", "uncertain")


def digest(result):
    return hashlib.sha256(json.dumps(result, sort_keys=True).encode()).hexdigest()


def worksheet(cases, results, previous):
    # Bind labels to the actual response and case. A retry cannot inherit a stale verdict.
    entries = {}
    for case in cases:
        for mode in MODES:
            key = case["id"] + "." + mode
            result = results.get(key)
            if not result or "error" in result:
                continue
            if (result["id"], result["mode"]) != (case["id"], mode) or not result["answer"].strip():
                raise ValueError(f"Mismatched result {key}")
            fingerprint = digest([case, result])
            old = previous.get(key, {})
            labels = {"verdict": "", "hallucination": "", "unsupported": "", "notes": ""}
            if old.get("fingerprint") == fingerprint:
                labels.update({name: old.get(name, "") for name in labels})
            entries[key] = {
                "fingerprint": fingerprint, "question": case["question"], "context": case["context"],
                "reference": case["reference"], "source": case["source"], "page": case["page"],
                "answer": result["answer"], "why": result["why"], "citations": result["citations"], **labels,
            }
    return entries


def validate_review(key, row, expected):
    if row["fingerprint"] != expected["fingerprint"]:
        raise ValueError(f"Stale review for {key}. Refresh the worksheet.")
    if any(row.get(name) != expected[name] for name in expected
           if name not in ("verdict", "hallucination", "unsupported", "notes")):
        raise ValueError(f"Edited response or reference for {key}. Refresh the worksheet.")
    if row["verdict"] not in VERDICTS or not isinstance(row["notes"], str) or not row["notes"].strip():
        raise ValueError(f"Invalid verdict or missing review notes for {key}")
    if row["hallucination"] not in FLAGS or row["unsupported"] not in FLAGS:
        raise ValueError(f"Invalid flags for {key}")
    if row["hallucination"] == "yes" and row["unsupported"] != "yes":
        raise ValueError(f"Fabricated claims are also unsupported in {key}")


def rate(n, d):
    return {"count": n, "total": d, "percent": round(100 * n / d, 1) if d else None}


def summarize(cases, results, reviews):
    expected = worksheet(cases, results, {})
    pairs = []
    statuses = {}
    counts = {mode: Counter() for mode in MODES}
    for case in cases:
        states = {}
        for mode in MODES:
            key = case["id"] + "." + mode
            if key not in results:
                state = "missing"
            elif "error" in results[key]:
                state = "error"
            elif key not in reviews or not reviews[key].get("verdict"):
                state = "unreviewed"
            else:
                validate_review(key, reviews[key], expected[key])
                if not case["answerable"] and reviews[key]["verdict"] in ("correct", "partial"):
                    raise ValueError(f"Missing-information case {key} requires abstained or incorrect")
                state = "reviewed"
            states[mode] = state
            counts[mode][state] += 1
        statuses[case["id"]] = states
        if all(s == "reviewed" for s in states.values()):
            pairs.append(case)

    metrics = {}
    outcomes = {}
    for mode in MODES:
        rows = [(case, reviews[case["id"] + "." + mode]) for case in pairs]
        answered = [(c, r) for c, r in rows if r["verdict"] != "abstained"]
        answerable = [(c, r) for c, r in rows if c["answerable"]]
        unknown = [(c, r) for c, r in rows if not c["answerable"]]
        outcomes[mode] = {
            c["id"]: (r["verdict"] == ("correct" if c["answerable"] else "abstained")
                      and r["hallucination"] == "no") for c, r in rows
        }
        metrics[mode] = {
            "expected_outcome": rate(sum(outcomes[mode].values()), len(rows)),
            "correct_when_answerable": rate(sum(r["verdict"] == "correct" for _, r in answerable), len(answerable)),
            "abstained_when_unknown": rate(sum(r["verdict"] == "abstained" for _, r in unknown), len(unknown)),
            "answer_coverage": rate(len(answered), len(rows)),
            "incorrect_advisory": rate(sum(r["verdict"] == "incorrect" for _, r in answered), len(answered)),
            "partial_advisory": rate(sum(r["verdict"] == "partial" for _, r in answered), len(answered)),
        }
        for flag in ("hallucination", "unsupported"):
            certain = [r for _, r in rows if r[flag] != "uncertain"]
            metrics[mode][flag] = rate(sum(r[flag] == "yes" for r in certain), len(certain))
            metrics[mode][flag + "_uncertain"] = rate(len(rows) - len(certain), len(rows))
    targets = [c for c in pairs if c["answerable"]]
    hits = sum(any(ref["sourceId"] == c["source"] and ref["page"] == c["page"]
                   for ref in results[c["id"] + ".rag"]["citations"]) for c in targets)
    # Older runs have no ranking trace. Never count a missing trace as a search miss.
    ranks = []
    for case in targets:
        retrieved = results[case["id"] + ".rag"].get("retrieved")
        if retrieved is not None:
            ranks.append(next((n for n, ref in enumerate(retrieved, 1)
                               if ref["sourceId"] == case["source"] and ref["page"] == case["page"]), None))
    wins = Counter()
    for c in pairs:
        llm, rag = (outcomes[m][c["id"]] for m in MODES)
        wins["both" if llm and rag else "llm_only" if llm else "rag_only" if rag else "neither"] += 1
    return {"planned": len(cases), "paired": len(pairs), "statuses": statuses, "counts": counts,
            "metrics": metrics, "rag_expected_page": rate(hits, len(targets)),
            "retrieval_first": rate(ranks.count(1), len(ranks)),
            "retrieval_any": rate(sum(n is not None for n in ranks), len(ranks)),
            "outcomes": {k: wins[k] for k in ("both", "llm_only", "rag_only", "neither")}}


def display(value):
    if value["total"] == 0:
        return "N/A (0/0)"
    return f"{value['count']}/{value['total']} ({value['percent']}%)"


def markdown(report, settings, cases, reviews):
    provider = {"groq": "Groq", "gemini": "Gemini"}[settings.get("provider", "gemini")]
    labels = {
        "expected_outcome": "Expected outcome",
        "correct_when_answerable": "Correct on answerable questions",
        "abstained_when_unknown": "Declined when information was missing",
        "answer_coverage": "Substantive answers",
        "incorrect_advisory": "Incorrect among substantive answers",
        "partial_advisory": "Partial among substantive answers",
        "hallucination": "Hallucination frequency among decided reviews",
        "hallucination_uncertain": "Uncertain hallucination labels",
        "unsupported": "Claims beyond the reference among decided reviews",
        "unsupported_uncertain": "Uncertain support labels",
    }
    variant = {"en": "English", "hi": "Hindi", "mr": "Marathi", "mixed": "Marathi-English",
               "roman": "Romanized Marathi"}[settings.get("variant", "en")]
    lines = [f"# {variant} advisory comparison", "",
             f"Model `{settings['model']}` · {settings['startedAt'][:10]} · {settings['retrieval']}", "",
             f"Embedding `{settings['embedding']}` · top {settings['topK']} · threshold {settings['minimumScore']}", "",
             f"**{report['paired']} of {report['planned']} questions** have two reviewed responses. "
             "Only these pairs contribute to the quality metrics.", "",
             f"| Measure | {provider} alone | {provider} with RAG |", "| --- | ---: | ---: |"]
    for key, name in labels.items():
        values = [display(report["metrics"][mode][key]) for mode in MODES]
        lines.append(f"| {name} | {values[0]} | {values[1]} |")
    outcomes = report["outcomes"]
    lines += ["", "| Both met the target | Baseline only | RAG only | Neither |",
              "| ---: | ---: | ---: | ---: |",
              f"| {outcomes['both']} | {outcomes['llm_only']} | {outcomes['rag_only']} | {outcomes['neither']} |", "",
              "Expected page ranked first on " + display(report["retrieval_first"]) +
              " and appeared anywhere in the selected passages on " + display(report["retrieval_any"]) +
              " of answerable pairs with retrieval traces.", "",
              "RAG cited the expected page on " + display(report["rag_expected_page"]) +
              " of the answerable pairs. Page matches alone cannot establish accuracy.", "",
              f"| Question | {provider} alone | {provider} with RAG |", "| --- | --- | --- |"]
    for case in cases:
        cid = case["id"]
        cells = []
        for mode in MODES:
            state = report["statuses"][cid][mode]
            if state == "reviewed":
                row = reviews[cid + "." + mode]
                state = row["verdict"] + (" · hallucination" if row["hallucination"] == "yes" else "")
            cells.append(state)
        lines.append(f"| {cid} | {cells[0]} | {cells[1]} |")
    lines += ["", "## Review notes", ""]
    for case in cases:
        cid = case["id"]
        lines += [f"### {case['question']}", "", f"Reference — {case['reference']}", ""]
        for mode, label in (("llm", f"{provider} alone"), ("rag", f"{provider} with RAG")):
            if report["statuses"][cid][mode] == "reviewed":
                row = reviews[cid + "." + mode]
                lines.append(f"- **{label}** — {row['notes']}")
        lines.append("")
    return "\n".join(lines)
