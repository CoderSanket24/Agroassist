# Initial API contracts

These contracts establish service boundaries for the rebuild. Registration, login, the authenticated farmer profile endpoints, the advisory endpoint, disease detection, weather forecasts, and the farmer dashboard are implemented against these shapes.

## Shared conventions

- Public base path: `/api/v1`
- JSON uses camelCase field names and UUID strings for identifiers.
- Error responses use Spring's standard problem response shape with a stable error code and human-readable message.
- Authenticated routes use `Authorization: Bearer <token>`.
- The mobile client calls Spring Boot. FastAPI endpoints are internal and may use a different path.

## Authentication and profile

### `POST /api/v1/auth/register`

Request:

```json
{
  "name": "Farmer name",
  "phone": "+919876543210",
  "password": "user supplied password",
  "district": "Nashik",
  "preferredLanguage": "mr"
}
```

Response (`201 Created`):

```json
{
  "farmerId": "uuid",
  "name": "Farmer name",
  "accessToken": "token",
  "tokenType": "Bearer",
  "preferredLanguage": "mr"
}
```

### `POST /api/v1/auth/login`

Accepts `phone`, `password` and optional `preferredLanguage` (`en`, `hi`, `mr`). A successful sign-in saves an explicit choice. Omitting it preserves the account preference. Returns the registration token/user shape, including the resulting language.

### `GET /api/v1/farmers/me` and `PATCH /api/v1/farmers/me`

Read or update the authenticated farmer's name, district, preferred language, and optional farming context (such as crops grown). Never use a client-supplied farmer ID to authorize access to a profile.

## Advisory

### `POST /api/v1/advisories`

Requires a bearer token. The optional `language` field selects the response (`en`, `hi` or `mr`, default `en`). Questions can mix languages. Known localized farm fields are normalized only for retrieval. The server embeds the question with the supplied crop and growth stage using the ingestion model. Atlas filters by crop where provided. Soil test and Soil Health Card queries use the soil-testing topic across crops. The service excludes ineligible PDF pages, checks seasonal and district restrictions against supplied context, and selects up to `RAG_TOP_K` passages. It reserves drought contingency summaries for related questions.

For questions about cultivation timing, the server can infer one clearly named crop when the crop field is empty. For nursery timing it prefers passages tagged for both nursery and sowing. It excludes unrelated plant pathology passages for cultivation timing.

Check `generalAi` before displaying an answer. Older saved responses without this field default to false.

| Result | Response and display |
| --- | --- |
| Cited answer | `generalAi: false`. Show the explanation and citations. Confidence averages the similarity of distinct cited passages. A partial answer can set `needsMoreContext: true`. |
| General AI | `generalAi: true`, `sourceOnly: false`, `needsMoreContext: true`, `citations: []`. Spring omits the null `confidence`. Display and speak the localized warning in `whyThisAdvice` **before** the answer. |
| Withheld answer | `generalAi: false`, `needsMoreContext: true`, no citations and a zero score. Show the explanation and request for details. |

Only Ask can request a general answer. It needs either no eligible passage or an explicit request for more context from the grounded model with no references. The model receives a fresh prompt with the question and farm context. Input and output checks screen for higher-risk topics such as treatments and dosages. Invalid source IDs, rejected cited quantities and retrieval failures do not initiate general generation. Hindi and Marathi use Devanagari checks, which cannot distinguish the two languages by themselves.

If a general answer passes the other checks but contains digits or exceeds 650 characters, Ask makes one fresh request for a shorter, qualitative answer. It sends the original question and context again and discards the rejected wording. The same checks apply on the second attempt. Refusals, restricted topics, citations and provider errors do not trigger this retry. A withheld general answer and a temporary provider problem have separate localized messages. Provider failover remains independent of this retry.

If a provider request fails, Hindi and Marathi can show a related translated public summary with `sourceOnly: true`, `needsMoreContext: true` and the original citation. This requires a matching translation and a first passage score of at least 0.75. It is presented as reading material. A rejected generated answer with invalid citations or unsupported quantities cannot trigger this fallback.

For both advisory and disease responses, `summary: true` identifies a paraphrase in `excerpt` and `url` links to the original PDF page. Otherwise the excerpt contains source text with normalized formatting. Locally supplied sources may omit the URL.

Request:

```json
{
  "question": "My tomato leaves have spots. What should I check?",
  "language": "en",
  "context": {
    "crop": "tomato",
    "growthStage": "flowering",
    "season": "kharif",
    "district": "Nashik"
  }
}
```

Response (`200 OK`):

```json
{
  "advisoryId": "uuid",
  "answer": "...",
  "language": "en",
  "confidence": {
    "score": 0.82,
    "level": "high",
    "basis": "Average similarity of the cited passages. This measures retrieval relevance, not the chance the advice is correct."
  },
  "whyThisAdvice": "...",
  "citations": [
    {
      "sourceId": "source-id",
      "title": "Document title",
      "organization": "ICAR",
      "url": "https://example.org/document.pdf#page=12",
      "page": 12,
      "excerpt": "Summary of the supporting passage",
      "summary": true
    }
  ],
  "sourceOnly": false,
  "generalAi": false,
  "needsMoreContext": false
}
```

Voice queries use the same `question` field after the farmer reviews and submits the transcript.

## Optional local speech

Both endpoints require a bearer token and return `Cache-Control: no-store`. Neither creates a history entry or triggers retrieval. The language must be `en`, `hi` or `mr`.

- `POST /api/v1/speech/transcribe` accepts multipart fields `language` and `audio` (one WAV or M4A audio track, at most 2 MiB and 30 seconds). Returns JSON with `text` and `language`. Oversize, unsupported and silent inputs return 413, 415 and 422 respectively. A missing or busy recognizer returns 503.
- `POST /api/v1/speech/synthesize` accepts JSON with `language` and nonblank `text` up to 2,000 characters. Returns `audio/wav`. The app requests long answers in smaller chunks. A missing voice returns 503.

## Weather

### `GET /api/v1/weather/forecast?latitude=...&longitude=...&crop=tomato&growthStage=flowering`

Requires a bearer token. Latitude and longitude are required and must be within `[-90, 90]` and `[-180, 180]`; invalid coordinates return `400 Bad Request`. `crop` and `growthStage` are optional context fields. The English response includes current conditions, OpenWeatherMap's five-day forecast at three-hour intervals, and rule-based farming tips based on the next 24 hours. Weather tips are provider-derived and are kept separate from RAG citations. The server reads `OPENWEATHER_API_KEY`; it never returns the key to the client. The route returns `503 Service Unavailable` if the key is missing or the provider cannot be reached.

Example response (`200 OK`):

```json
{
  "location": {
    "name": "Nashik",
    "country": "IN",
    "latitude": 20.0,
    "longitude": 73.78
  },
  "current": {
    "observedAtUtc": "2026-10-19T10:00:00Z",
    "temperatureC": 27.4,
    "feelsLikeC": 28.1,
    "humidityPercent": 62,
    "condition": "Clouds",
    "description": "scattered clouds",
    "weatherCode": 802,
    "windSpeedMetersPerSecond": 2.1
  },
  "forecast": [
    {
      "timeUtc": "2026-10-19T12:00:00Z",
      "temperatureC": 28.0,
      "humidityPercent": 59,
      "condition": "Clouds",
      "description": "broken clouds",
      "weatherCode": 803,
      "windSpeedMetersPerSecond": 2.5,
      "rainfallMm": 0.0
    }
  ],
  "farmingTips": [
    "No major weather-related action is indicated for tomato at flowering by this forecast. Continue checking local field conditions."
  ],
  "fetchedAtUtc": "2026-10-19T10:02:15Z",
  "source": "OpenWeatherMap"
}
```

## Disease detection

### `POST /api/v1/disease/detections`

Requires a bearer token. Send `multipart/form-data` with `image` (required, JPEG/PNG/WebP, up to 10 MB), `crop` (required), and optional `growthStage`, `season`, `district` and `language` (`en`, `hi` or `mr`, default `en`). The supported crop list is returned in the validation error for an unsupported crop. The service accepts `maize` as `corn`, `bell pepper` as `pepper`, and `chili` as `chilli`.

Spring Boot forwards the validated image to the local FastAPI YOLO service. Disease-management advice is generated in the requested language by the existing RAG advisory flow only when the image prediction is confident enough. The detection is still returned when Atlas or the selected model is unavailable or the knowledge base lacks supporting evidence.

Example detected response (`200 OK`):

```json
{
  "detectionId": "uuid",
  "status": "detected",
  "crop": "tomato",
  "disease": {
    "classLabel": "Tomato___Early_blight",
    "name": "Early Blight",
    "confidence": 0.91,
    "healthy": false
  },
  "message": "The image is most consistent with Early Blight in tomato.",
  "adviceStatus": "available",
  "adviceMessage": "Review the cited passages and confirm the symptoms in the field before taking action.",
  "advice": {
    "advisoryId": "uuid",
    "answer": "...",
    "language": "en",
    "confidence": {
      "score": 0.82,
      "level": "high",
      "basis": "Average similarity of the cited passages. This measures retrieval relevance, not the chance the advice is correct."
    },
    "whyThisAdvice": "...",
    "citations": [
      {
        "sourceId": "source-id",
        "title": "Disease guide",
        "organization": "Agricultural university",
        "page": 28,
        "excerpt": "Relevant supporting passage",
        "summary": false
      }
    ],
    "sourceOnly": false,
    "generalAi": false,
    "needsMoreContext": false
  }
}
```

`status` is `detected`, `healthy`, or `not_detected`. Because Spring omits null JSON fields, `disease` and `advice` are absent for `not_detected`; for `healthy`, the healthy `disease` prediction is present and `advice` is absent. Both statuses use `adviceStatus: "not_applicable"`. If disease confidence is below `DISEASE_ADVICE_MIN_CONFIDENCE` (default `0.55`), the prediction is returned but advice is withheld (`adviceStatus: "low_confidence"`). If evidence is insufficient, `adviceStatus` is `insufficient_evidence`; a translated reading passage has status `source_only`. Otherwise a dependency failure gives `unavailable`.

Detection confidence describes the vision model prediction; it is distinct from advisory evidence confidence. The disease endpoint returns a per-request ID but does not persist detection history yet. The FastAPI service also exposes `GET /health` and internal `POST /predict`; mobile clients should call Spring Boot only.

## Dashboard

### `GET /api/v1/dashboard`

Returns the authenticated farmer's profile summary, persisted counts for advisory, weather, and disease activity, and the ten most recent activity summaries. Events are recorded only after a successful response from the corresponding feature. The activity feed stores no uploaded image, coordinates, original question text, or model-generated answer.
Activity `type` values are `advisory`, `weather`, and `diseaseDetection`.

Example response (`200 OK`):

```json
{
  "farmerId": "uuid",
  "farmerName": "Farmer name",
  "district": "Nashik",
  "preferredLanguage": "en",
  "activitySummary": {
    "advisoryCount": 3,
    "weatherCheckCount": 2,
    "diseaseDetectionCount": 1,
    "totalActivityCount": 6
  },
  "recentActivities": [
    {
      "activityId": "uuid",
      "type": "weather",
      "title": "Weather check",
      "summary": "Forecast for Nashik: Clouds, 27°C · tomato",
      "createdAt": "2026-10-20T10:02:15Z"
    }
  ]
}
```
