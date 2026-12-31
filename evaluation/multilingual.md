# Phase 4 multilingual checks

## What changed

The service embeds the original question with multilingual MiniLM. It normalizes known crop, stage, season and district names for filtering and recognizes local expressions for dry spells and soil tests. If the best similarity is below 0.75 or below the configured minimum, it can search once more, appending English farming terms found in the question. The result set with the higher peak score wins. The same minimum score applies to both passes. Unknown fields remain intact. There is no general translation API or separate index.

The generator sees the original question and context. For the 16 public summaries, [local Hindi and Marathi translations](../agroassist/src/main/resources/summary-translations.json) accompany exact English text matches only. A change in the underlying passage disables that translation until it is updated. Other passages use the existing model's multilingual generation. The source card always shows the original excerpt. No localized wording replaces an original source or becomes independent evidence.

For Hindi and Marathi, both the answer and explanation need Devanagari letters. The server checks numeric tokens and mentions of days and weeks against cited passages. These safeguards can reject valid paraphrases. They cannot distinguish the two languages, validate all spelled-out numbers or prove that a number applies to the stated action. The translations need review by native-speaking agricultural specialists before field use.

## Paired retrieval pilot

The [questions](multilingual-cases.json) correspond to the ten [English cases](cases.json). Each variant has seven answerable cases and three with missing information. The reference is the source ID plus the PDF page. The local test uses exact cosine search over 16 public summaries and a minimum score of 0.45. Direct search applies the original English filters to the submitted fields. The mixed variant uses English farm fields. The Hindi, Marathi and Romanized variants use localized fields.

| Input | Direct top 5 | Hybrid top 1 | Hybrid top 5 | Hybrid mean reciprocal rank | Searches for 10 cases | Live Atlas hybrid top 5 |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| English | 7/7 | 7/7 | 7/7 | 1.000 | 10 | Separate English test |
| Hindi | 0/7 | 7/7 | 7/7 | 1.000 | 12 | 7/7 |
| Marathi | 0/7 | 6/7 | 7/7 | 0.929 | 10 | 7/7 |
| Marathi-English | 7/7 | 6/7 | 7/7 | 0.929 | 10 | 7/7 |
| Romanized Marathi | 0/7 | 7/7 | 7/7 | 1.000 | 15 | 7/7 |

The zero direct scores reflect exact metadata mismatches. They do not isolate the quality of the embedding model. The glossary was developed on these examples, so these are regression checks. Use independent questions, new districts and spelling variants to measure generalization. On the three unsupported cases, two returned no local passage in each hybrid variant. The third had related trial evidence without the requested detail. Finding a page alone cannot establish that an answer is supported.

## Reproduce

With the existing MiniLM cache available, run from `agroassist/` in PowerShell. The first command needs no database or hosted model. For the second, export the same Atlas variables as the [English retrieval test](../knowledge-base/README.md#checking-english-retrieval). It checks only the 28 regional answerable cases against the real index. It performs no writes and calls no generator.

```powershell
.\mvnw.cmd "-Dtest=MultilingualRetrievalIT#compareSameQuestionsAndSourcePages" test
$env:AGROASSIST_MULTILINGUAL_ATLAS = 'true'
.\mvnw.cmd "-Dtest=MultilingualRetrievalIT#checkLiveIndexWithoutCallingGeneration" test
Remove-Item Env:AGROASSIST_MULTILINGUAL_ATLAS
```

## Compare generated answers

Use the [same review workflow](README.md) with a separate name per variant. Supported values are `en`, `hi`, `mr`, `mixed` and `roman`. Mixed and Romanized questions request Marathi responses. From the repository root, this example uses up to two hosted generation requests.

```powershell
.\.venv\Scripts\python.exe evaluation\evaluate.py run mr-example --provider groq --variant mr --limit 1
```

The comparison never sends private PDFs or farmer records. Reuse the same command to resume. Check the answer and explanation against the original evidence, including calendar dates versus elapsed intervals, location, units, missing conditions and unsupported details. A generation error or a withheld answer must be recorded separately from retrieval misses. Quota and availability still depend on the chosen provider.

### Generation observations

A smoke test used the rice nursery case, the public summaries and Groq's `openai/gpt-oss-120b`. During development a Marathi answer added unsupported timing, and a mixed answer confused a water depth with bed height. We tightened the prompt, added checks for quantities and time units, and supplied local translations. Subsequent Hindi and Marathi outputs cited ICAR page 175. The Romanized example also cited a later planting step. Wording and focus still vary. The mixed case encountered HTTP 400 and a withheld response on retry. These are observations from successive development runs, not a scored evaluation of answer quality.

On supported provider failures the app can show one translated public summary labelled as related reading. It requires an exact match and a strong retrieval score, keeps the source page, and marks the response `sourceOnly` and `needsMoreContext`. The comparison tool disables this path so provider failures remain visible in the results.
