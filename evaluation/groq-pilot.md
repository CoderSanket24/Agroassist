# English advisory pilot with Groq

**All ten questions had two reviewed responses.** With retrieval, the service matched the reference and cited the expected publication and page on all seven answerable questions. Both modes declined the three requests for unavailable information. The main difference was how closely answers followed the selected regional and scheme guidance.

| Measure | Groq alone | Groq with RAG |
| --- | ---: | ---: |
| Correct answer or appropriate abstention | 4/10 | 10/10 |
| Correct on answerable questions | 1/7 | 7/7 |
| Abstained when information was missing | 3/3 | 3/3 |
| Substantive responses | 6/10 | 7/10 |
| Incorrect among substantive responses | 4/6 | 0/7 |
| Partial among substantive responses | 1/6 | 0/7 |
| Claims beyond or contrary to the reference | 6/10 | 0/10 |
| Confirmed fabrication | 0/10 | 0/10 |

## Review decisions

| Question | Groq alone | Groq with RAG | Basis for review |
| --- | --- | --- | --- |
| Raigad rice nursery | Incorrect | Correct | The baseline gave a later window and extra weather thresholds. RAG matched the window and monsoon trigger on ICAR p. 175. |
| Nashik onion trial | Abstained | Correct | The baseline lacked the trial details. RAG reported the observed benefits and equipment cost constraint on KVK p. 32. |
| Soil Health Card | Incorrect | Correct | The baseline used a different sampling depth. RAG matched the timing and depth on FAQ p. 2. |
| Nashik soybean | Incorrect | Correct | The baseline allowed deeper sowing and missed the deadline. RAG matched all three conditions on ICAR p. 174. |
| Raigad rice dry spell | Correct | Correct | Both waited for moisture to return. The baseline added a growth-stage condition, fertilizer instructions and an extra schedule beyond the district plan excerpt on p. 14. |
| Satara sugarcane | Partial | Correct | The baseline omitted salinity and added soil thresholds. RAG included both exclusions and the soil properties on ICAR p. 170. |
| Rice transplanting | Incorrect | Correct | The baseline gave conflicting short-duration spacing and inconsistent density estimates. RAG matched the age and both spacings on ICAR p. 176. |
| Trial irrigation interval | Abstained | Abstained | Both declined to invent a number. RAG cited the trial on KVK p. 32. |
| Unshared pH report | Abstained | Abstained | Neither gave a measured value. The baseline identified the missing report. |
| Unshared irrigation log | Abstained | Abstained | Neither gave a volume. The baseline identified the missing log. |

For the two unshared records, retrieval found no eligible passages and the service skipped generation. Its generic follow-up could be improved by asking specifically for the missing record. A claim outside the selected evidence can be plausible or incorrect without proving a fabricated observation or source. There were no confirmed fabrications in either mode, so this run cannot show a reduction in hallucination frequency.

## Scope and reproducibility

The `groq-english` run started on 2026-12-31 UTC with `openai/gpt-oss-120b`, low reasoning effort, temperature 0.2, a 1,200-token completion budget and no fallback. Local MiniLM search used the [16 public summaries](../knowledge-base/README.md), a top-five limit and a 0.45 threshold. The [cases](cases.json) and [manifest](../knowledge-base/sources.json) identify the supporting pages. The [runner and rubric](README.md) explain the denominators.

An earlier attempt rejected empty answers even when the model explicitly declined and explained why. The complete run started fresh after that fix. Three baseline responses supplied only an explanation with an explicit request for context and no citations. The parser supplied a generic abstention sentence in those cases. The review included each explanation.

This was a single unblinded AI-assisted review of ten English questions derived from the same sources used for retrieval. No independent agronomist reviewed the labels. Results cannot establish field accuracy, compare Groq against the incomplete Gemini pilot, or validate the full Atlas collection. Raw responses and review worksheets stay local.
