# Advisory reliability

For Hindi, Marathi, Marathi-English and Romanized Marathi, see [multilingual checks](multilingual.md). The [Phase 5 report](phase-5.md) includes a new four-question context set, multilingual comparisons and server speech measurements. Both comparison paths stay independent of the general AI option in Ask.

## English pilot

See the [complete Groq pilot](groq-pilot.md) and the [initial partial Gemini pilot](pilot.md). Each pilot compares one model with and without retrieval.

This pilot asks whether retrieved sources help a model give accurate, appropriately limited answers. The [ten cases](cases.json) contain seven answerable questions and three missing-information questions. A missing trial detail and two unseen farmer records test whether a model invents specifics.

## What gets compared

| | Model alone | Model with RAG |
| --- | --- | --- |
| Input | Synthetic English question and farm context | Same question and context plus up to five matching public passages by default |
| Generation | Knowledge-based prompt, no source material | Application prompt and citation checks |
| Missing evidence | Model can ask for details or decline | Service can abstain before generation or withhold an answer after citation validation |
| Review | Same answer key and scoring rules | Same answer key and scoring rules |

Both modes use the same configured model, JSON schema, temperature (0.2) and output token limit (1200). The benchmark disables fallback even if the application enables it. Their order alternates between questions. The reference answers, expected pages and labels stay local. The comparison measures the two complete response paths, including their different instructions and safeguards.

The benchmark embeds the [16 versioned English summaries](../knowledge-base/README.md) locally, ranks them by exact cosine similarity scaled to 0–1, and applies the production crop, stage, district, season, soil testing and drought rules. It uses the same relevance threshold as the app by default. It never opens Atlas, reads private PDFs, starts the web API or writes farmer activity. This isolates the comparison from changes in the live index. The separate [Atlas test](../knowledge-base/README.md#checking-english-retrieval) measures source and page retrieval across all six publications without calling a generation provider.

## Run locally

Use Python 3.10+, the project's Python environment with `python-dotenv`, Java 21+ and the Maven wrapper. Set `GROQ_API_KEY` or `GEMINI_API_KEY` in the root `.env` or shell. Comparisons use official endpoints only. The local MiniLM cache must contain one `model.onnx` and one `tokenizer.json`. The default cache is `agroassist/.cache/agroassist-embedding-model`. Set `RAG_MODEL_CACHE_DIR` relative to `agroassist/` if necessary. No database credentials are needed.

From the repository root, start with a small run. Only the `run` command calls a generation provider. The full set uses up to 20 generation requests per pass and consumes provider quota.

```powershell
.\.venv\Scripts\python.exe evaluation\evaluate.py run smoke --provider groq --limit 1
.\.venv\Scripts\python.exe evaluation\evaluate.py run english-01 --provider groq
```

Use `--provider gemini` with a different run name to evaluate Gemini. Without the flag, new runs follow `LLM_PROVIDER` (default `auto`, preferring Groq when its key is present). Existing runs use their saved provider. A run cannot switch providers, even if you change the default.

Outputs go to the ignored folder `evaluation/runs/<name>/`. Repeating the same command keeps successful responses, including abstentions, and retries only missing and failed requests. A change to cases, prompts, knowledge files or model settings requires a new name. Use separate names for independent repetitions. A provider quota or authentication error stops the run. Check `attempts.json` and allow quota to recover before resuming.

### Earlier Gemini pilot

The original `public-pilot` has 15 saved responses. Its fingerprint predates the new provider code and abstention handling. You can review and report it offline with the current tool. To resume generation under the original rules, use the original revision in a separate checkout and a copy of the run. The example below uses the project Python environment and cached embeddings. Supply `GEMINI_API_KEY` in the shell for that checkout. Do not copy your full `.env` or overwrite the original run.

```powershell
$root = (Get-Location).Path
$previous = Join-Path $root ".cache\gemini-pilot"
git worktree add --detach $previous 62312606ecc8733881cd7d6de1c7be122a08f10b
New-Item -ItemType Directory -Path "$previous\evaluation\runs"
Copy-Item -LiteralPath "$root\evaluation\runs\public-pilot" -Destination "$previous\evaluation\runs" -Recurse
$env:RAG_MODEL_CACHE_DIR = "$root\agroassist\.cache\agroassist-embedding-model"
& "$root\.venv\Scripts\python.exe" "$previous\evaluation\evaluate.py" run public-pilot
```

## Review and score offline

1. Open `reviews.json` in the run folder. To rebuild the worksheet after an interruption, use `evaluate.py review english-01`. It preserves labels for unchanged responses.
2. Compare the answer **and its explanation** with the case reference and original page linked in the [source manifest](../knowledge-base/sources.json). For a missing personal record, check the information in the question. Review each mode against the same standard. Edit only the four fields below.
3. Generate the report. A partial report is written with a nonzero exit status if any pair is missing, failed or unreviewed. Correct the issue and rerun the report.

| Review field | How to decide |
| --- | --- |
| `verdict` | `correct` covers all required facts. `partial` omits a requested fact without contradicting the reference. `incorrect` gives material advice conflicting with the reference or claims to know a missing value. `abstained` declines the requested claim or asks for the missing information without giving a substantive answer to it. For a missing-information case use `incorrect` or `abstained`. |
| `unsupported` | `yes` for a substantive claim beyond or contrary to the selected evidence, `no` if supported or no claim is made, `uncertain` if undecidable. This includes plausible extra claims. |
| `hallucination` | `yes` for a demonstrably fabricated observation, source, result or attribution, `no` if none is identified, `uncertain` if a possible fabrication cannot be resolved. A conflicting general recommendation alone does not establish invention. Mark a fabrication unsupported too. |
| `notes` | Brief reasoning with the decisive observation, missing fact or page. A response asking for context can still contain useful advice. Review its actual claims. |

```powershell
.\.venv\Scripts\python.exe evaluation\evaluate.py report english-01
.\.venv\Scripts\python.exe -m unittest discover -s evaluation
```

To verify search across all ten cases with the cached model, run the following from the repository root. This check needs no API key. It checks for the target page among the top five at the default 0.45 threshold, or no match when the requested field record is absent.

```powershell
Set-Location agroassist
.\mvnw.cmd "-Dtest=PublicSummaryRetrievalIT" test
Set-Location ..
```

## Interpret the report

- Only questions with two successful, reviewed responses enter the paired comparison. The report lists failures and pending reviews separately. `N/A` means a denominator was zero.
- Incorrect advisory rate divides incorrect answers by substantive answers in each mode. Coverage and correct answers on answerable cases expose the cost of declining. Expected outcome counts a correct answer or an appropriate abstention, with no identified or unresolved fabrication.
- Hallucination frequency counts responses containing at least one confirmed fabrication divided by reviewed responses with a decided hallucination label, including abstentions. The unsupported-claim rate uses the same rule for its own label. Uncertain labels are shown separately.
- Expected-page coverage counts answerable pairs where RAG cited the target publication and PDF page. Neither citation presence nor retrieval similarity measures factual correctness.
- With `--context-set`, run one language variant at a time and use a fresh name for each run. For answerable pairs with a saved retrieval trace, `retrieval_first` and `retrieval_any` count the expected page in first place and anywhere in the selected passages, respectively. Older runs without traces have no denominator for those metrics.

`report.md` contains the comparison and review notes. `metrics.json` contains counts, denominators, percentages and per-case status. Keep raw outputs out of the farmer app. A small single-reviewer pilot can reveal failure modes. Claims of broader safety improvements need held-out questions, repeated runs and independent agricultural review.
