# Phase 5 results for multilingual Ask

The first comparison met the review target on **18 of 20** questions with strict RAG and **5 of 20** with the model alone. These were five language versions of just four test cases. They help identify errors to fix. They cannot estimate field accuracy or the reliability of the new general AI option.

## What happened to the wheat question?

For “गेहूँ की खेती कब शुरू कर सकते हैं?” and its Marathi and English equivalents, live Atlas returned no eligible sowing passages after filtering. A wheat disease page would not establish a sowing window. In a separate live Groq test with empty search results, all three requests returned a general answer with a warning, no citations and no confidence score. This tested routing and presentation data. No agricultural expert validated those answers.

Ask tries sources first. If a low-risk question lacks evidence, it can request a short answer from the configured provider. The app warns the farmer first, including during playback and when revisiting history. Treatment and dosage requests should still require evidence. Keyword and script checks can miss paraphrases or reject valid questions. Hindi and Marathi share a script. Always review the actual answer language and local applicability.

## Paired model comparison

The [context set](context-cases.json) holds the rice nursery question constant and changes only the district from Satara to Palghar. The answer must give the regional time window and weather signal from the matching ICAR page (168 or 175). A Ratnagiri mango question checks two planting details on page 177. The last case asks when the farmer personally sowed wheat last season without providing records. That case requires a decline and differs from the general seasonal question above.

Each language version ran once on Groq `openai/gpt-oss-120b` with the same model in both modes. The strict RAG path used exact local search over 16 public summaries, 384-dimensional MiniLM embeddings, up to five passages and a minimum score of 0.45. It could decline before generation. Both provider switching and general AI were disabled. One mixed-language baseline request returned HTTP 400 and succeeded on resume. All 40 responses were reviewed by the coding assistant against the references and English summaries, without independent agronomist review.

Each block represents one pair where the indicated mode gave a correct answer or appropriately declined without a flagged fabrication.

```text
Expected outcomes across 20 paired questions
Model alone   █████                 5/20   25%
Strict RAG    ██████████████████   18/20   90%
```

| Initial run | Model alone | Strict RAG | Expected page first | In selected passages | Cited |
| --- | ---: | ---: | ---: | ---: | ---: |
| English | 2/4 | 4/4 | 3/3 | 3/3 | 3/3 |
| Hindi | 1/4 | 3/4 | 3/3 | 3/3 | 2/3 |
| Marathi | 1/4 | 4/4 | 3/3 | 3/3 | 3/3 |
| Marathi–English | 1/4 | 4/4 | 3/3 | 3/3 | 3/3 |
| Romanized Marathi | 0/4 | 3/4 | 1/3 | 3/3 | 3/3 |
| Total | **5/20** | **18/20** | **13/15** | **15/15** | **14/15** |

| Review measure | Model alone | Strict RAG |
| --- | ---: | ---: |
| Correct on answerable cases | 1/15 | 13/15 |
| Declined unavailable personal record | 4/5 | 5/5 |
| Substantive answers | 16/20 | 14/20 |
| Incorrect among substantive answers | 11/16 | 0/14 |
| Partial among substantive answers | 4/16 | 1/14 |
| Unsupported claim in response or explanation | 17/20 | 0/20 |
| Confirmed fabrication under the review rules | 0/20 | 0/20 |

An answer can disagree with a reference or include an unsupported claim without inventing a source or observation. Zero confirmed fabrications on this sample cannot establish a reduction in hallucinations. See the [scoring rules](README.md#interpret-the-report).

## Changes after the first run

- The Hindi path withheld one answer even though retrieval found its page. Two Romanized nursery questions ranked other tasks first. The Romanized mango answer missed the instruction to stake the sapling.
- Retrieval now recognizes more local crop and timing terms and prefers nursery sowing passages for timing questions. The Hindi and Marathi mango summaries now explicitly mention the stake. Tests also vary crop, growth stage, season and district one at a time.
- A local repeat on the same questions ranked the target page first for **15/15** answerable cases and found no eligible page for **5/5** missing records. A targeted generation repeat on the two nursery questions in Hindi and Romanized Marathi gave the expected weather signal, time window and page on **4/4** strict RAG answers. The full comparison was not repeated. These checks used cases that informed the changes.
- Separately, live Atlas returned the expected page in the top five on **28/28** previously defined regional checks, seven per non-English variant. This is a retrieval check only.

## Voice input

The server test used four synthetic farming questions and four eligible [Google FLEURS](https://huggingface.co/datasets/google/fleurs) test recordings per language (CC BY 4.0). Word error rate divides substitutions, insertions and deletions by reference words. Lower is better. Timings below measure the original FastAPI test client on this machine, excluding phone and network delays. The first clip can include model loading. Clip lengths vary.

| Server configuration | Synthetic errors / words | FLEURS errors / words | First FLEURS clip | Median of next three |
| --- | ---: | ---: | ---: | ---: |
| English, original | 2/26 (7.7%) | 9/88 (10.2%) | 5.25 s | 3.41 s |
| Hindi, retained | 23/28 (82.1%) | 49/105 (46.7%) | 6.72 s | 7.89 s |
| Marathi, dedicated model | 18/18 (100%) | 31/62 (50.0%) | 5.20 s | 3.52 s |

An English vocabulary hint reduced the errors to **0/26** synthetic and **8/88** FLEURS words in a direct decoder repeat. The natural speech difference was one word. The hint is enabled for English only. The generic Marathi decoder made 66 errors on the same 62 FLEURS words, so the dedicated model stays in use. Insertions can raise the rate above 100%.

Hindi alternatives produced 57, 52, 54 and 55 errors on the same 105 words with greedy decoding, a repetition limit, audio padding and scaling, and an initial prompt respectively. A separate Hindi vocabulary hint caused repetition on a short weather question. The server keeps its previous Hindi settings.

Synthetic speech also measures the synthesizer. Read speech is different from farmers speaking outdoors. The mobile app supplies crop vocabulary to compatible phone recognizers and reminds users to review names and numbers. This change has no new physical-device accuracy measurement. A useful follow-up is a consented set of spontaneous farm questions with speaker-independent testing and separate scores for crop names, dates and quantities.

## Reproduce the checks

Follow the [comparison setup](README.md#run-locally). These commands use the current code, which includes the changes described above. Choose fresh names for independent runs. Only the first loop sends the synthetic questions to Groq. Review the outputs before scoring.

```powershell
foreach ($variant in 'en','hi','mr','mixed','roman') {
    .\.venv\Scripts\python.exe evaluation\evaluate.py run "context-new-$variant" --provider groq --context-set --variant $variant
    .\.venv\Scripts\python.exe evaluation\evaluate.py review "context-new-$variant"
}
# Fill in the review worksheets using the documented labels first.
foreach ($variant in 'en','hi','mr','mixed','roman') {
    .\.venv\Scripts\python.exe evaluation\evaluate.py report "context-new-$variant"
}
Set-Location agroassist
.\mvnw.cmd "-Dtest=MultilingualRetrievalIT#checkContextSetAfterTopicSelection" test
Set-Location ..
```

For the optional Atlas check, supply the Atlas environment variables and enable `AGROASSIST_MULTILINGUAL_ATLAS=true` for `MultilingualRetrievalIT#checkLiveIndexWithoutCallingGeneration`. For three additional live Groq requests, set `AGROASSIST_CHECK_GENERAL=true` and `GROQ_API_KEY` in the shell and run `GeneralAdviceIT` with the same Maven test selector. See [server speech checks](../agroassist-vision-service/README.md#local-speech) for audio setup. No farmer records or private audio are required.
