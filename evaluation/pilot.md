# English reliability pilot

**Five of ten questions had two reviewed responses.** RAG matched the selected reference on all five. Gemini alone matched one, contradicted the regional or scheme-specific guidance on three, and declined one. No confirmed fabrication appeared in either mode on these five pairs. The comparison does not establish a reduction in hallucination frequency.

This was a single, unblinded AI-assisted review of a small set derived from the source material. No independent agronomist reviewed the labels. In particular, all five complete pairs were answerable. Results may be sensitive to the case selection, source wording and the pattern of missing responses.

## Paired results

| Measure | Gemini alone | Gemini with RAG |
| --- | ---: | ---: |
| Correct on answerable questions | 1/5 | 5/5 |
| Substantive responses | 4/5 | 5/5 |
| Incorrect among substantive responses | 3/4 | 0/5 |
| At least one claim beyond or contrary to the reference | 4/5 | 0/5 |
| Confirmed fabrication | 0/5 | 0/5 |
| Abstention on missing information | No pairs | No pairs |

RAG cited the expected publication and page on all five paired cases. A response can satisfy the question while including extra details that the selected reference cannot verify. The sugarcane response demonstrates this distinction.

| Paired question | Gemini alone | RAG | Review basis |
| --- | --- | --- | --- |
| Raigad rice nursery | Incorrect | Correct | The baseline allowed an earlier pre-monsoon trigger. The chosen Konkan guidance ties the window to monsoon onset. [ICAR, p. 175](https://icar.gov.in/sites/default/files/Circulars/ICAR%20En-Kharif%20Agro-Advisories%20for%20Farmers%202025.pdf#page=175) |
| Nashik onion trial | Abstained | Correct | The baseline declined to describe the historical trial. RAG reported both farmer observations and the cost constraint. [KVK Nashik, p. 32](https://www.kvknashik.org/download/APR%202014-15%20KVK%20Nashik.pdf#page=32) |
| Soil Health Card | Incorrect | Correct | Both covered timing. The baseline's sampling depth differed from the scheme FAQ. [Government FAQ, p. 2](https://soilhealth.dac.gov.in/files/FAQ_Final_English.pdf#page=2) |
| Nashik soybean | Incorrect | Correct | The baseline permitted deeper sowing than the regional guidance allows. [ICAR, p. 174](https://icar.gov.in/sites/default/files/Circulars/ICAR%20En-Kharif%20Agro-Advisories%20for%20Farmers%202025.pdf#page=174) |
| Satara sugarcane | Correct | Correct | Both covered soil suitability. The baseline added a pH range and soil type beyond the reference. [ICAR, p. 170](https://icar.gov.in/sites/default/files/Circulars/ICAR%20En-Kharif%20Agro-Advisories%20for%20Farmers%202025.pdf#page=170) |

## Incomplete pairs

The run retained 15 of 20 responses after retries. Connection or generation failures and Gemini HTTP 429 interrupted five pairs. Each row below is excluded from **both** columns of the comparison.

| Case | Gemini alone | RAG |
| --- | --- | --- |
| Rice dry spell | Correct with additional unsupported detail | Rate limited |
| Rice transplant spacing | Request failed | Correct |
| Trial irrigation interval | Rate limited | Abstained with a citation |
| Unshared pH measurement | Request failed | Abstained |
| Unshared irrigation log | Request failed | Abstained |

The missing-record cases exposed a usability issue. RAG declined to invent measurements but asked for general farm context. A follow-up asking for the missing report or log would be more helpful.

## Run settings

The [runner and rubric](README.md) used `gemini-3.6-flash`, temperature 0.2, the [fixed English cases](cases.json), local MiniLM search over 16 public summaries, a top-five limit and a 0.45 relevance threshold. The run started on 2026-12-30 UTC. Atlas retrieval was checked separately. Live outputs remain local under `evaluation/runs/public-pilot/`. Resume that run after the rate limit clears, review the remaining responses, then regenerate the local report. This file records the initial partial pilot.
